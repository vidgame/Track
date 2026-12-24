package com.example.gymtracker

import kotlinx.coroutines.tasks.await
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private fun estimateSmoothedExerciseProgressPercent(
    exercise: Exercise,
    records: List<Record>,
    nowMs: Long = System.currentTimeMillis()
): Float? {
    val windowStart = nowMs - (30L * 24 * 60 * 60 * 1000)
    val recentRecords = records
        .filter { it.exerciseId == exercise.id && it.date >= windowStart }
        .sortedBy { it.date }

    if (recentRecords.size < 2) return null

    val firstDate = recentRecords.first().date
    val lastDate = recentRecords.last().date
    val xValues = if (firstDate == lastDate) {
        recentRecords.indices.map { it.toDouble() }
    } else {
        recentRecords.map { (it.date - firstDate).toDouble() / (24 * 60 * 60 * 1000.0) }
    }
    if (xValues.distinct().size < 2) return null

    val yValues = recentRecords.map { calculatePerformance(exercise, it).toDouble() }
    if (yValues.any { !it.isFinite() }) return null

    val xMean = xValues.average()
    val yMean = yValues.average()
    val numerator = xValues.indices.sumOf { index ->
        (xValues[index] - xMean) * (yValues[index] - yMean)
    }
    val denominator = xValues.sumOf { value ->
        val delta = value - xMean
        delta * delta
    }
    if (denominator <= 0.0) return null

    val slope = numerator / denominator
    val intercept = yMean - (slope * xMean)
    val predictedStart = intercept + (slope * xValues.first())
    val predictedEnd = intercept + (slope * xValues.last())
    val baseline = when {
        predictedStart > 0.0 -> predictedStart
        yValues.first() > 0.0 -> yValues.first()
        else -> return null
    }

    val percent = ((predictedEnd - predictedStart) / baseline) * 100.0
    return percent.takeIf { it.isFinite() }?.toFloat()
}

// --- VIEWMODEL ---
class GymViewModel internal constructor(
    private val dao: WorkoutDao,
    private val sharedPrefs: SharedPreferences,
    private val installedVersion: String,
    private val checkUpdatesOnStart: Boolean = true,
    private val mediaContext: Context? = null,
    // Injectés pour les tests JVM ; en production, Firebase Auth et Firestore.
    private val auth: AuthSession = FirebaseAuthSession,
    cloudStore: CloudStore? = null
) : ViewModel() {
    // One Room query per table, shared by every screen and derived state: a write no
    // longer re-runs a full "SELECT * FROM records" for each collector.
    val allExercises = dao.getAllExercises().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)
    val allRecords = dao.getAllRecords().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    internal val progressionScore = combine(allExercises, allRecords) { exercises, records ->
        calculateProgressionScore(exercises, records)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Lazily, ProgressionScore(0, emptyList()))

    val categoryProgress = combine(allExercises, allRecords) { exercises, records -> calculateCategoryProgress(exercises, records) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())
    val exerciseRecords = combine(allExercises, allRecords) { exercises, records ->
        val byExercise = records.groupBy { it.exerciseId }
        exercises.map { exo ->
            val exoRecords = byExercise[exo.id].orEmpty()
            val best = exoRecords.maxByOrNull { calculatePerformance(exo, it) }
            Triple(exo, best, exoRecords.size)
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** Fonction Amis (FriendsData.kt) : créée au premier usage, jamais dans les tests JVM. */
    internal val friends by lazy { FriendsController(viewModelScope, exerciseRecords, sharedPrefs, mediaContext) }
    /** Compte Google actif pour la fonction Amis ; null en mode invité. */
    internal val socialUid: String? get() = if (isRealAccount) auth.currentUid else null

    private val _goals = mutableStateOf<List<Goal>>(emptyList())
    val goals: State<List<Goal>> = _goals
    /** The stored goals could not be parsed: block uploads and goal edits until a restore. */
    private var goalsUnreadable = false

    private val _favorites = mutableStateMapOf<Int, Boolean>()
    val favorites: Map<Int, Boolean> get() = _favorites

    private val _isLoggedIn = mutableStateOf(sharedPrefs.getBoolean("is_logged_in", false))
    val isLoggedIn: State<Boolean> = _isLoggedIn
    val userEmail: String? get() = sharedPrefs.getString("user_email", null)
    val isRealAccount: Boolean get() = accountDataReady && _isLoggedIn.value && !userEmail.isNullOrBlank() && userEmail != GUEST_EMAIL &&
        auth.currentUid == accountOwner && accountOwner != GUEST_ACCOUNT

    private val _isAutoSync = mutableStateOf(sharedPrefs.getBoolean("auto_sync", true))
    val isAutoSync: State<Boolean> = _isAutoSync
    /** Date de la dernière sauvegarde, ou « Jamais » (clé traduite à l'affichage avec tr()). */
    private val _lastBackupDate = mutableStateOf(sharedPrefs.getString("last_backup", null) ?: trKey("Jamais"))
    val lastBackupDate: State<String> = _lastBackupDate
    private val _syncState = mutableStateOf<SyncStatus>(if (sharedPrefs.getBoolean("auto_sync", true)) SyncStatus.NotChecked else SyncStatus.Disabled)
    internal val syncState: State<SyncStatus> = _syncState
    private val _bodyweightKg = mutableStateOf(sharedPrefs.getFloat("bodyweight_kg", 0f))
    val bodyweightKg: State<Float> = _bodyweightKg
    private val _updateGateState = mutableStateOf<AppUpdateGateState>(AppUpdateGateState.None)
    val updateGateState: State<AppUpdateGateState> = _updateGateState
    private val _isCheckingUpdate = mutableStateOf(true)
    val isCheckingUpdate: State<Boolean> = _isCheckingUpdate
    private val pendingLoginSyncs = mutableIntStateOf(0)
    internal val isCheckingLoginSync: Boolean get() = pendingLoginSyncs.intValue > 0

    private val syncMutex = Mutex()
    private val dataMutex = Mutex()
    private val isRestoring = AtomicBoolean(false)
    private var accountOwner = GUEST_ACCOUNT
    internal var mediaAccountOwner by mutableStateOf(GUEST_ACCOUNT)
        private set
    private var accountDataReady = true
    private val _sessionReady = mutableStateOf(false)
    val sessionReady: State<Boolean> = _sessionReady
    private val _syncConflict = mutableStateOf<String?>(null)
    val syncConflict: State<String?> = _syncConflict
    private val _syncConflictMessage = mutableStateOf<String?>(null)
    val syncConflictMessage: State<String?> = _syncConflictMessage
    /** Contenu des deux versions, pour choisir en connaissance de cause. */
    private val _syncConflictContents = mutableStateOf<SyncConflictContents?>(null)
    internal val syncConflictContents: State<SyncConflictContents?> = _syncConflictContents
    private val _localWriteFailure = mutableStateOf<String?>(null)
    val localWriteFailure: State<String?> = _localWriteFailure
    private var retryLocalAction: (() -> Job)? = null

    init {
        initializeSession()
        if (checkUpdatesOnStart) checkForAppUpdate() else _isCheckingUpdate.value = false
    }

    fun initializeSession() = viewModelScope.launch {
            try {
                dataMutex.withLock {
                    val legacyOwner = sharedPrefs.getString("user_uid", null)?.takeIf { it.isNotBlank() }
                        ?: auth.currentUid ?: GUEST_ACCOUNT
                    if (dao.accountValue("owner") == null) dao.putAccountState(AccountState("owner", legacyOwner))
                    dao.accountValue("pending_preferences")?.let {
                        applyAccountPreferences(sharedPrefs, it)
                        dao.removeAccountState("pending_preferences")
                    }
                    val authUid = auth.currentUid
                    if (userEmail != GUEST_EMAIL && authUid == null) _isLoggedIn.value = false
                    val target = if (_isLoggedIn.value && userEmail != GUEST_EMAIL) authUid ?: GUEST_ACCOUNT else GUEST_ACCOUNT
                    activateAccount(target)
                    if (target != GUEST_ACCOUNT) {
                        sharedPrefs.edit {
                            putString("user_uid", target)
                            putString("user_email", auth.currentEmail ?: userEmail)
                        }
                    } else {
                        auth.signOut()
                    }
                }
                _sessionReady.value = accountDataReady
                if (isRealAccount && _isAutoSync.value) syncOnLogin()
                cleanupLocalFiles()
            } catch (e: Exception) {
                _syncState.value = SyncStatus.Error(SyncStatus.ErrorStep.OpenData, userMessage(e, tr("Redémarre l’application.")))
            }
    }

    /** Removes orphaned profile pictures and expired exports/updates left in the cache. */
    private fun cleanupLocalFiles() {
        val context = mediaContext ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val referenced = dataMutex.withLock {
                    buildSet {
                        sharedPrefs.getString("local_pfp_path", null)?.let { add(File(it).name) }
                        dao.valuesReferencingProfilePictures().forEach { value ->
                            PROFILE_PICTURE_NAME.findAll(value).forEach { add(it.value) }
                        }
                    }
                }
                cleanupLocalCaches(context.filesDir, context.cacheDir, referenced, System.currentTimeMillis())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("GymTracker", "Nettoyage des fichiers locaux impossible", e)
            }
        }
    }

    private suspend fun activateAccount(owner: String) {
        accountDataReady = false
        dismissLocalWriteFailure()
        dao.switchAccount(owner, captureAccountPreferences(sharedPrefs))?.let {
            applyAccountPreferences(sharedPrefs, it)
            dao.removeAccountState("pending_preferences")
        }
        accountOwner = owner
        mediaAccountOwner = owner
        _goals.value = emptyList()
        loadGoals()
        _favorites.clear()
        sharedPrefs.all.forEach { (key, value) ->
            if (key.startsWith("fav_") && value == true) key.removePrefix("fav_").toIntOrNull()?.let { _favorites[it] = true }
        }
        _bodyweightKg.value = sharedPrefs.getFloat("bodyweight_kg", 0f)
        _isAutoSync.value = sharedPrefs.getBoolean("auto_sync", true)
        _lastBackupDate.value = sharedPrefs.getString("last_backup", null) ?: trKey("Jamais")
        _syncConflict.value = null
        accountDataReady = true
    }

    fun toggleAutoSync(enabled: Boolean) {
        _isAutoSync.value = enabled
        sharedPrefs.edit { putBoolean("auto_sync", enabled) }
        if (enabled) { _syncState.value = SyncStatus.NotChecked; if (isRealAccount) triggerSync() } else { _syncState.value = SyncStatus.Disabled }
    }

    fun updateBodyweightKg(newWeight: Float) {
        if (!_sessionReady.value || !accountDataReady) return
        if (!newWeight.isFinite() || newWeight < 0f) return
        val clean = newWeight
        if (clean == _bodyweightKg.value) return
        _bodyweightKg.value = clean
        sharedPrefs.edit { putFloat("bodyweight_kg", clean) }
        maybeAutoSync()
    }

    fun checkForAppUpdate() = viewModelScope.launch {
        _isCheckingUpdate.value = true
        try {
            val currentVersion = normalizeAppVersionLabel(installedVersion)
            // Dernière release publiée du dépôt GitHub de l'app (lecture anonyme, dépôt public).
            val release = withTimeoutOrNull(10_000L) {
                withContext(Dispatchers.IO) { GitHubReleasesClient(BuildConfig.UPDATE_GITHUB_REPO).latestRelease() }
            } ?: run {
                rememberInstalledAppVersion(currentVersion)
                _updateGateState.value = AppUpdateGateState.None
                return@launch
            }
            val info = release.toAppUpdateInfo() ?: return@launch
            val isMandatory = release.mandatory

            maybeQueueInstalledWhatsNew(currentVersion, info)
            val needsUpdate = compareAppVersionLabels(currentVersion, info.targetVersion) < 0
            _updateGateState.value = when {
                // Never lock users out with a release that cannot be installed.
                needsUpdate && isMandatory && isUsableUpdateUrl(info.downloadUrl) -> AppUpdateGateState.Mandatory(info)
                needsUpdate && isMandatory -> AppUpdateGateState.Recommended(info)
                needsUpdate && shouldShowRecommendedUpdate(info.targetVersion, info.recommendedReminderDays) -> AppUpdateGateState.Recommended(info)
                else -> AppUpdateGateState.None
            }
        } catch (_: Exception) {
            _updateGateState.value = AppUpdateGateState.None
        } finally {
            _isCheckingUpdate.value = false
        }
    }

    fun acknowledgeRecommendedUpdate(version: String) {
        sharedPrefs.edit {
            putString(UPDATE_PREFS_KEY_LAST_VERSION, version)
            putLong(UPDATE_PREFS_KEY_LAST_SHOWN_AT, System.currentTimeMillis())
        }
    }

    private fun maybeQueueInstalledWhatsNew(currentVersion: String, info: AppUpdateInfo) {
        val previousVersion = sharedPrefs.getString(UPDATE_PREFS_KEY_LAST_APP_VERSION, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let(::normalizeAppVersionLabel)
        val normalizedCurrentVersion = normalizeAppVersionLabel(currentVersion)
        val normalizedTargetVersion = normalizeAppVersionLabel(info.targetVersion)

        val wasUpdated = previousVersion != null &&
            compareAppVersionLabels(normalizedCurrentVersion, previousVersion) > 0
        val currentPendingVersion = sharedPrefs.getString(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_VERSION, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let(::normalizeAppVersionLabel)
        val lastShownVersion = sharedPrefs.getString(UPDATE_PREFS_KEY_LAST_WHATS_NEW_VERSION, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let(::normalizeAppVersionLabel)

        val shouldQueueWhatsNew = info.whatsNew.isNotBlank() &&
            normalizedTargetVersion == normalizedCurrentVersion &&
            currentPendingVersion != normalizedCurrentVersion &&
            lastShownVersion != normalizedCurrentVersion &&
            (wasUpdated || previousVersion == null)

        if (shouldQueueWhatsNew) {
            sharedPrefs.edit {
                putString(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_VERSION, normalizedCurrentVersion)
                putString(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_TEXT, info.whatsNew.trim())
            }
        }

        rememberInstalledAppVersion(normalizedCurrentVersion)
    }

    private fun rememberInstalledAppVersion(currentVersion: String) {
        sharedPrefs.edit {
            putString(UPDATE_PREFS_KEY_LAST_APP_VERSION, normalizeAppVersionLabel(currentVersion))
        }
    }

    private fun shouldShowRecommendedUpdate(version: String, reminderDays: Int): Boolean {
        val storedVersion = sharedPrefs.getString(UPDATE_PREFS_KEY_LAST_VERSION, null)
        val lastShownAt = sharedPrefs.getLong(UPDATE_PREFS_KEY_LAST_SHOWN_AT, 0L)
        if (storedVersion != version) return true
        val intervalMs = reminderDays.coerceAtLeast(1) * 24L * 60L * 60L * 1000L
        return System.currentTimeMillis() - lastShownAt >= intervalMs
    }
    fun toggleFavorite(recordId: Int) {
        val newState = !(_favorites[recordId] ?: false)
        _favorites[recordId] = newState
        sharedPrefs.edit { putBoolean("fav_$recordId", newState) }
        maybeAutoSync()
    }

    internal fun loginUser(request: LoginRequest) {
        if (!_sessionReady.value) return
        _sessionReady.value = false
        if (request !is LoginRequest.Google) {
            val detached = detachFriends()
            viewModelScope.launch {
                try {
                    dataMutex.withLock {
                        auth.signOut()
                        activateAccount(GUEST_ACCOUNT)
                        sharedPrefs.edit { putBoolean("is_logged_in", true); putString("user_email", GUEST_EMAIL); remove("user_uid") }
                        _isLoggedIn.value = true
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { _syncState.value = SyncStatus.Error(SyncStatus.ErrorStep.OpenAccount, userMessage(e, tr("Réessaie."))) }
                finally {
                    _sessionReady.value = accountDataReady
                    reattachFriends(detached)
                }
            }
            return
        }
        _syncState.value = SyncStatus.SigningIn
        viewModelScope.launch {
            var switching = false
            try {
                val (uid, accountEmail) = auth.signInWithGoogle(request.idToken)
                dataMutex.withLock {
                    switching = true
                    activateAccount(uid)
                    sharedPrefs.edit {
                        putBoolean("is_logged_in", true)
                        putString("user_uid", uid)
                        putString("user_email", accountEmail ?: request.email)
                    }
                    _isLoggedIn.value = true
                }
                if (_isAutoSync.value) syncOnLogin()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Échec de la connexion Google elle-même (réseau, compte refusé) : rien n'a changé ici.
                // Un invité qui tentait de se connecter (profil, onglet Amis) reste donc en invité au
                // lieu d'être renvoyé à l'écran de connexion. Échec pendant le changement de profil :
                // retour à l'écran de connexion, comme avant.
                if (switching) _isLoggedIn.value = false
                _syncState.value = SyncStatus.Error(SyncStatus.ErrorStep.SignIn, userMessage(e, tr("Réessaie.")))
            } finally { _sessionReady.value = accountDataReady }
        }
    }

    /**
     * Détache la fonction Amis avant de changer de profil local : sinon le pseudo du profil suivant
     * (lu dans les préférences, échangées par activateAccount) serait synchronisé vers le compte
     * Google encore connecté. Rendu : l'uid détaché, à rattacher si le changement échoue.
     */
    private fun detachFriends(): String? {
        if (mediaContext == null) return null
        return friends.uid.value.also { friends.attach(null) }
    }

    private fun reattachFriends(uid: String?) {
        if (uid != null && mediaContext != null && socialUid == uid) friends.attach(uid)
    }

    fun logout() {
        _sessionReady.value = false
        val detached = detachFriends()
        viewModelScope.launch {
            try {
                dataMutex.withLock {
                    activateAccount(GUEST_ACCOUNT)
                    auth.signOut()
                    sharedPrefs.edit { remove("is_logged_in"); remove("user_uid"); remove("user_email") }
                    _isLoggedIn.value = false
                    _syncState.value = SyncStatus.Disabled
                }
            } catch (e: Exception) {
                _syncState.value = SyncStatus.Error(SyncStatus.ErrorStep.SignOut, userMessage(e, tr("Réessaie.")))
            } finally {
                _sessionReady.value = accountDataReady
                reattachFriends(detached)
            }
        }
    }

    /**
     * Deletes the account: all its Firestore documents, its local data (archives, restore
     * copies, media, Drive settings, cloud cache), then the Firebase Auth account.
     * Files already sent to Google Drive stay in the user's Drive (stated in the dialog).
     */
    fun deleteAccount(googleIdToken: String?, onFinished: (Result<Unit>) -> Unit) {
        val user = FirebaseAuth.getInstance().currentUser
        val uid = accountDeletionTarget(isRealAccount, user?.uid, accountOwner)
        if (user == null || uid == null) {
            onFinished(Result.failure(IllegalStateException(tr("Connecte-toi au compte à supprimer."))))
            return
        }
        autoSyncJob?.cancel()
        _sessionReady.value = false
        viewModelScope.launch {
            val result = runCatchingCancellable {
                // Connexion rafraîchie avant d'effacer quoi que ce soit : le delete() final du compte
                // Firebase exige une connexion récente. Sans jeton, on tente quand même (ancien comportement).
                if (googleIdToken != null) try {
                    user.reauthenticate(GoogleAuthProvider.getCredential(googleIdToken, null)).await()
                } catch (e: com.google.firebase.auth.FirebaseAuthException) {
                    throw IllegalStateException(
                        if (e.errorCode == "ERROR_USER_MISMATCH") tr("Le compte Google du téléphone n'est pas celui de ce profil. Rien n'a été supprimé.")
                        else tr("Vérification du compte impossible. Rien n'a été supprimé."), e)
                }
                check(FirebaseAuth.getInstance().currentUser?.uid == uid) { tr("Le compte a changé. Rien n'a été supprimé.") }
                // Amis : profil, code et records partagés effacés d'abord, en plusieurs lots. Un échec
                // arrête la suppression (sauvegardes et compte intacts), mais les lots déjà passés
                // (amitiés, demandes) restent effacés : le message ne prétend pas le contraire.
                if (mediaContext != null) try {
                    friends.leaveBeforeAccountDeletion(uid)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw IllegalStateException(tr("Impossible d'effacer toutes tes données Amis. Ton compte et tes sauvegardes n'ont pas été supprimés : réessaie."), e)
                }
                syncMutex.withLock {
                    // withTimeout lèverait une CancellationException, relancée par runCatchingCancellable.
                    withTimeoutOrNull(120_000L) { cloudBackups.deleteAccountData(uid) }
                        ?: throw java.net.SocketTimeoutException(tr("Suppression trop longue"))
                    dataMutex.withLock {
                        activateAccount(GUEST_ACCOUNT)
                        dao.removeAccountArchives(listOf("workouts:$uid", "preferences:$uid", "$SYNC_BASE_PREFIX$uid"))
                        sharedPrefs.edit { remove("is_logged_in"); remove("user_uid"); remove("user_email") }
                        _isLoggedIn.value = false
                        _syncState.value = SyncStatus.Disabled
                    }
                }
                cloudCache?.let { withContext(Dispatchers.IO) { it.clear(uid) } }
                mediaContext?.let { context ->
                    SetMediaStore.get(context).deleteOwner(uid)
                    // Copie locale des photos de physique. Celles de Google Drive restent, comme les autres médias.
                    PhysiquePhotoStore.get(context).deleteOwnerPhotos(uid)
                    DriveMediaBackup.forgetAccount(context, uid)
                    // users/{uid}.legal_acceptance est parti avec le document ; on oublie aussi la copie locale.
                    forgetLegalAcceptance(context, uid)
                }
                try {
                    FirebaseAuth.getInstance().currentUser?.takeIf { it.uid == uid }?.delete()?.await()
                } catch (e: com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException) {
                    FirebaseAuth.getInstance().signOut()
                    throw IllegalStateException(tr("Tes données ont été supprimées. Pour supprimer aussi le compte de connexion, reconnecte-toi puis recommence."), e)
                }
                FirebaseAuth.getInstance().signOut()
            }
            _sessionReady.value = accountDataReady
            // Amis détachés avant la suite de la suppression : si elle échoue alors que le compte
            // est toujours connecté, on les rattache (GymApp ne le refait pas, socialUid n'a pas changé).
            if (result.isFailure && mediaContext != null) friends.attach(socialUid)
            onFinished(result.map { })
        }
    }

    private val cloudBackups: CloudStore by lazy { cloudStore ?: CloudBackupStore(Firebase.firestore) }
    private val cloudCache by lazy { mediaContext?.let { CloudReadCache(java.io.File(it.noBackupFilesDir, "cloud-cache")) } }

    /**
     * Lit la sauvegarde cloud. Si le document racine n'a pas bougé depuis la dernière
     * synchronisation, la copie locale de la sauvegarde évite de relire toutes les lignes.
     */
    private suspend fun readCloud(uid: String): CloudBackup {
        // First access resolves noBackupFilesDir (disk): keep it off the main thread too.
        val cache = withContext(Dispatchers.IO) { cloudCache }
        if (cache != null) {
            val root = cloudBackups.readRoot(uid)
            withContext(Dispatchers.IO) { cache.read(uid, root) }?.let { return it }
        }
        val (root, backup) = cloudBackups.readWithRoot(uid)
        // The cache is a file: never touch the disk from the main thread.
        cache?.let { withContext(Dispatchers.IO) { it.write(uid, root, backup) } }
        return backup
    }

    private var autoSyncJob: Job? = null

    internal suspend fun dataExport(): String = dataMutex.withLock {
        localExportSnapshot().put("schemaVersion", 1).toString(2)
    }

    /** Données d'un export d'analyse, lues ensemble pour former un instantané cohérent du compte. */
    internal suspend fun analysisSource(): AnalysisSource = dataMutex.withLock {
        check(accountDataReady && _sessionReady.value) { tr("Attends la fin du chargement du compte.") }
        val (exercises, records) = dao.analysisSnapshot()
        AnalysisSource(
            exercises, records, _goals.value, _favorites.filterValues { it }.keys.toSet(), _bodyweightKg.value,
            org.json.JSONArray(sharedPrefs.getString("steps_history", "[]") ?: "[]")
        )
    }

    internal suspend fun rewindWorkouts(owner: String): Pair<List<Exercise>, List<Record>> = dataMutex.withLock {
        check(accountDataReady && _sessionReady.value && accountOwner == owner) { tr("Le compte a changé. Réessaie.") }
        dao.analysisSnapshot()
    }

    // Caller holds dataMutex, so the JSON belongs to one consistent local account snapshot.
    private suspend fun localExportSnapshot(): JSONObject {
        check(accountDataReady && _sessionReady.value) { tr("Attends la fin du chargement du compte.") }
        val (exercises, records) = dao.analysisSnapshot()
        val activity = org.json.JSONArray(sharedPrefs.getString("steps_history", "[]") ?: "[]")
        return org.json.JSONObject(WorkoutSnapshot(exercises, records, _goals.value).toJson())
            .put("exportedAt", java.time.Instant.now().toString())
            .put("timezone", java.time.ZoneId.systemDefault().id)
            .put("activityScope", "device")
            .put("weightUnit", "kg")
            .put("recordDateUnit", "Unix milliseconds")
            .put("currentBodyweightKg", _bodyweightKg.value)
            .put("favoriteRecordIds", org.json.JSONArray(_favorites.filterValues { it }.keys.toList()))
            .put("dailyActivity", activity)
    }

    private fun maybeAutoSync() {
        if (!_isAutoSync.value || isRestoring.get()) return
        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            delay(3_000L)
            triggerSync()
        }
    }

    private suspend fun getLocalSnapshot(): WorkoutSnapshot {
        val snapshot = WorkoutSnapshot(dao.exerciseSnapshot(), dao.recordSnapshot(), _goals.value, _bodyweightKg.value)
        // Favorites only exist for real accounts' cloud backups; orphaned IDs are never published.
        return snapshot.copy(favoriteRecordIds = snapshot.existingFavorites(_favorites.filterValues { it }.keys))
    }

    fun syncOnLogin() {
        // Register before launching: sessionReady can become true before cloud recovery starts.
        pendingLoginSyncs.intValue++
        viewModelScope.launch {
            try { triggerSync()?.join() }
            finally { pendingLoginSyncs.intValue-- }
        }
    }
    fun dismissSyncConflict() { _syncConflict.value = null; _syncConflictMessage.value = null; _syncConflictContents.value = null }

    fun dismissLocalWriteFailure() { _localWriteFailure.value = null; retryLocalAction = null }

    fun retryLocalWrite(): Job? {
        val action = retryLocalAction
        dismissLocalWriteFailure()
        return action?.invoke()
    }

    fun triggerSync(overwriteRevision: String? = null): Job? {
        if (!isRealAccount) return null
        val uid = auth.currentUid ?: return null
        return viewModelScope.launch {
            syncMutex.withLock sync@ {
                if (accountOwner != uid || !isRealAccount) return@sync
                _syncState.value = SyncStatus.Syncing
                val readsBefore = cloudBackups.documentReads()
                try {
                    val remote = withTimeout(15_000L) { readCloud(uid) }
                    val previousFingerprint = sharedPrefs.getString("sync_fingerprint", null)
                    val local = dataMutex.withLock {
                        if (accountOwner != uid || !isRealAccount) return@sync
                        val current = getLocalSnapshot()
                        val adopted = cloudFavoritesToAdopt(current, remote.snapshot, previousFingerprint)
                        if (adopted.isEmpty()) current else {
                            adopted.forEach { _favorites[it] = true }
                            sharedPrefs.edit { adopted.forEach { putBoolean("fav_$it", true) } }
                            getLocalSnapshot()
                        }
                    }
                    val fingerprint = local.fingerprint()
                    val baseline = sharedPrefs.getString("sync_baseline", null)
                    when (decideSync(local, remote, baseline, previousFingerprint, overwriteRevision)) {
                        SyncDecision.UP_TO_DATE -> rememberCloudSync(remote.revision, fingerprint, local)
                        SyncDecision.DOWNLOAD -> restoreFromCloudInternal(remote, uid, fingerprint)
                        SyncDecision.UPLOAD -> {
                            if (goalsUnreadable) {
                                // Never publish a snapshot without the goals that could not be read.
                                _syncState.value = SyncStatus.UnreadableGoals
                                return@sync
                            }
                            // Choix de l'utilisateur : la sauvegarde cloud remplacée est d'abord copiée sur le téléphone.
                            // Si la copie échoue, rien n'est envoyé.
                            if (overwriteRevision != null) dataMutex.withLock {
                                if (accountOwner != uid || !isRealAccount) return@sync
                                dao.keepReplacedCloud(uid, remote.snapshot)
                            }
                            val published = try {
                                withTimeout(60_000L) { cloudBackups.publish(uid, local, remote) }
                            } catch (e: Exception) {
                                cloudCache?.let { withContext(Dispatchers.IO) { it.clear(uid) } }
                                throw e
                            }
                            cloudCache?.let { cache ->
                                withContext(Dispatchers.IO) {
                                    cache.write(uid, published.root, CloudBackup(
                                        snapshot = local, revision = published.revision,
                                        legacyFingerprint = remote.legacyFingerprint, requiresLegacyReview = false,
                                        legacyFingerprintV2 = remote.legacyFingerprintV2, activeBackupId = published.root.activeBackupId
                                    ))
                                }
                            }
                            val revision = published.revision
                            if (accountOwner == uid && isRealAccount) rememberCloudSync(revision, fingerprint, local)
                            // Reclamation must never turn a confirmed upload into a timeout.
                            viewModelScope.launch {
                                kotlinx.coroutines.withTimeoutOrNull(15_000L) { cloudBackups.reclaimRetiredBackups(uid) }
                            }
                        }
                        SyncDecision.CONFLICT -> {
                            // Modifications des deux côtés : fusion ligne à ligne si possible (#15).
                            _syncConflictMessage.value = null
                            if (!remote.requiresLegacyReview && overwriteRevision == null &&
                                mergeWithCloud(uid, local, remote, previousFingerprint)) return@sync
                            _syncState.value = SyncStatus.ChoiceRequired(legacyBackup = remote.requiresLegacyReview)
                            _syncConflictMessage.value = if (remote.requiresLegacyReview) {
                                tr("Les sauvegardes de l'ancienne et de la nouvelle version sont différentes. L'ancienne sauvegarde contient %s exercices, %s séries et %s objectifs. Choisis la version à conserver et utilise la version récente sur tes appareils. Les données remplacées restent sauvegardées.",
                                    remote.snapshot.exercises.size, remote.snapshot.records.size, remote.snapshot.goals.size)
                            } else if (remote.snapshot.currentBodyweightKg != null && remote.snapshot.currentBodyweightKg != local.currentBodyweightKg) {
                                tr("Poids du corps différents : téléphone %s kg, cloud %s kg. Choisis la version à conserver pour tes données et ton profil.", formatKgNumber(local.currentBodyweightKg ?: 0f), formatKgNumber(remote.snapshot.currentBodyweightKg))
                            } else _syncConflictMessage.value
                            _syncConflictContents.value = SyncConflictContents(local.summary(), remote.snapshot.summary())
                            _syncConflict.value = remote.revision
                        }
                    }
                } catch (_: TimeoutCancellationException) {
                    if (accountOwner == uid) _syncState.value = SyncStatus.SlowConnection
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    CrashReporting.recordNonFatal(mediaContext, "Synchronisation", e)
                    if (accountOwner == uid) _syncState.value = SyncStatus.Error(SyncStatus.ErrorStep.Sync, userMessage(e, tr("Réessaie plus tard.")))
                } finally {
                    if (BuildConfig.DEBUG) {
                        android.util.Log.d("TrackSync", "Synchronisation : ${cloudBackups.documentReads() - readsBefore} document(s) Firestore lus")
                    }
                }
            }
        }
    }

    /**
     * [synced] est l'état commun au téléphone et au cloud : il sert de base à la prochaine
     * fusion si les deux côtés changent entre-temps (#15).
     */
    private suspend fun rememberCloudSync(revision: String, fingerprint: String, synced: WorkoutSnapshot) {
        try { dao.putAccountState(AccountState("$SYNC_BASE_PREFIX$accountOwner", synced.toJson())) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { dao.removeAccountState("$SYNC_BASE_PREFIX$accountOwner") } // sans base : pas de fusion, un choix sera demandé
        val date = SimpleDateFormat(tr("dd/MM/yyyy 'à' HH:mm"), uiLocale()).format(Date())
        sharedPrefs.edit {
            putString("sync_baseline", revision); putString("sync_fingerprint", fingerprint); putString("last_backup", date)
        }
        _lastBackupDate.value = date
        _syncState.value = SyncStatus.UpToDate
        _syncConflict.value = null
    }

    /**
     * Fusionne les modifications du téléphone et du cloud depuis la dernière synchronisation.
     * Renvoie false si la fusion est impossible (pas de base fiable, même ligne modifiée des deux
     * côtés…) : l'utilisateur choisit alors comme avant. Les données du téléphone sont d'abord
     * copiées (before_restore), puis remplacées par le résultat, qui est ensuite publié.
     */
    private suspend fun mergeWithCloud(uid: String, local: WorkoutSnapshot, remote: CloudBackup, previousFingerprint: String?): Boolean {
        if (goalsUnreadable || previousFingerprint == null) return false
        val base = dao.accountValue("$SYNC_BASE_PREFIX$uid")
            ?.let { raw -> runCatchingCancellable { WorkoutSnapshot.fromJson(raw) }.getOrNull() }
            ?.takeIf { it.fingerprint() == previousFingerprint } ?: return false
        val result = mergeSnapshots(base, local, remote.snapshot)
        if (result !is SnapshotMergeResult.Merged) {
            _syncConflictMessage.value = (result as SnapshotMergeResult.Conflict).reason +
                tr(" Choisis la version à conserver : l'autre reste sauvegardée.")
            return false
        }
        val previousRecords = local.records
        val applied = dataMutex.withLock {
            // Une série enregistrée pendant la fusion : on recommence plutôt que de l'écraser.
            if (accountOwner != uid || !isRealAccount || getLocalSnapshot().fingerprint() != local.fingerprint()) return@withLock false
            applySnapshotLocked(result.snapshot)
            true
        }
        if (!applied) { triggerSync(); return true }
        // Les médias suivent leurs séries renumérotées ou rattachées à un autre exercice.
        mediaContext?.let { context ->
            val mergedById = result.snapshot.records.associateBy { it.id }
            previousRecords.forEach { before ->
                val after = mergedById[result.renumberedRecords[before.id] ?: before.id] ?: return@forEach
                if (after.id != before.id || after.exerciseId != before.exerciseId) {
                    SetMediaStore.get(context).updateRecord(uid, before, after)
                }
            }
        }
        val merged = dataMutex.withLock { getLocalSnapshot() }
        val published = try {
            withTimeout(60_000L) { cloudBackups.publish(uid, merged, remote) }
        } catch (e: CloudChangedException) {
            // Un autre appareil a publié entre-temps : la prochaine synchronisation refusionne.
            maybeAutoSync()
            _syncState.value = SyncStatus.MergePending
            return true
        }
        if (accountOwner == uid && isRealAccount) {
            rememberCloudSync(published.revision, merged.fingerprint(), merged)
            _syncState.value = SyncStatus.Merged
        }
        return true
    }

    /** Remplace les données du compte par [snapshot] (copie before_restore gardée). Appelant : dataMutex. */
    private suspend fun applySnapshotLocked(snapshot: WorkoutSnapshot, automatic: Boolean = true) {
        snapshot.validate()
        isRestoring.set(true)
        _sessionReady.value = false
        try {
            val preferences = JSONObject(captureAccountPreferences(sharedPrefs))
                .withRestoredBodyweight(snapshot)
                .put("goals_data", goalsJson(snapshot.goals))
            // Copie d'une ancienne sauvegarde cloud, sans favoris : ceux du téléphone ne restent que sur les mêmes
            // séries, jamais sur une autre série qui porte le même identifiant.
            val favorites = snapshot.favoriteRecordIds
                ?: preservedFavoriteIds(dao.recordSnapshot(), snapshot.records, _favorites.filterValues { it }.keys)
            preferences.keys().asSequence().filter { it.startsWith("fav_") }.toList().forEach(preferences::remove)
            favorites.forEach { preferences.put("fav_$it", true) }
            accountDataReady = false
            dao.putAccountState(AccountState("current_preferences", captureAccountPreferences(sharedPrefs)))
            dao.restoreWorkoutData(snapshot.exercises, snapshot.records, preferences.toString(), automatic)
            applyAccountPreferences(sharedPrefs, preferences.toString())
            dao.removeAccountState("pending_preferences")
            activateAccount(accountOwner)
        } finally {
            isRestoring.set(false)
            _sessionReady.value = accountDataReady
        }
    }

    fun restoreFromCloud() {
        if (!isRealAccount) return
        val uid = auth.currentUid ?: return
        viewModelScope.launch {
            syncMutex.withLock {
                if (accountOwner != uid || !isRealAccount) return@withLock
                try {
                    _syncState.value = SyncStatus.Restoring
                    val localFingerprint = dataMutex.withLock {
                        if (accountOwner != uid || !isRealAccount) return@launch
                        getLocalSnapshot().fingerprint()
                    }
                    restoreFromCloudInternal(withTimeout(15_000L) { readCloud(uid) }, uid, localFingerprint, automatic = false)
                } catch (_: TimeoutCancellationException) { _syncState.value = SyncStatus.SlowConnection }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    CrashReporting.recordNonFatal(mediaContext, "Récupération du cloud", e)
                    _syncState.value = SyncStatus.Error(SyncStatus.ErrorStep.Restore, userMessage(e, tr("Réessaie plus tard.")))
                }
            }
        }
    }

    /** Copies que le compte ouvert peut récupérer (RestoreCopies.kt). */
    internal suspend fun restoreCopies(): List<RestoreCopy> = dataMutex.withLock {
        if (isRealAccount) dao.restoreCopiesOf(accountOwner) else emptyList()
    }

    /**
     * Remet une copie sur le téléphone. Les données actuelles sont copiées avant : ce choix peut lui aussi
     * être annulé. Le cloud suit à la prochaine synchronisation.
     */
    internal fun restoreCopy(at: Long, onFinished: (Result<Unit>) -> Unit) {
        val uid = auth.currentUid?.takeIf { isRealAccount }
        viewModelScope.launch {
            val result = runCatchingCancellable {
                syncMutex.withLock {
                    dataMutex.withLock {
                        check(uid != null && accountOwner == uid && isRealAccount) { tr("Le compte a changé. Réessaie.") }
                        check(dao.restoreCopiesOf(uid).any { it.at == at }) { tr("Cette copie n'existe plus.") }
                        applySnapshotLocked(dao.readRestoreCopy(at), automatic = false)
                    }
                    _syncState.value = SyncStatus.NotChecked
                    dismissSyncConflict()
                }
            }
            result.onSuccess { maybeAutoSync() }
                .onFailure {
                    CrashReporting.recordNonFatal(mediaContext, "Récupération d'une copie", it)
                    // Coupée pendant l'écriture : l'écran de chargement propose alors « Réessayer ».
                    if (!accountDataReady) _syncState.value = SyncStatus.Error(SyncStatus.ErrorStep.Restore, userMessage(it, tr("Réessaie plus tard.")))
                }
            onFinished(result)
        }
    }

    private suspend fun restoreFromCloudInternal(remote: CloudBackup, uid: String, expectedFingerprint: String? = null, automatic: Boolean = true) = dataMutex.withLock {
        if (accountOwner != uid || !isRealAccount) return@withLock
        if (expectedFingerprint != null && getLocalSnapshot().fingerprint() != expectedFingerprint) {
            // A set was saved during the download: reevaluate rather than overwrite it.
            triggerSync()
            return@withLock
        }
        remote.snapshot.validate()
        // A missing legacy backup is not evidence of an intentional deletion.
        if (remote.snapshot.isEmpty && remote.revision.startsWith("legacy:") && !getLocalSnapshot().isEmpty) {
            _syncState.value = SyncStatus.CloudEmpty
            return@withLock
        }
        isRestoring.set(true)
        _sessionReady.value = false
        try {
            val preferences = JSONObject(captureAccountPreferences(sharedPrefs))
                .withRestoredBodyweight(remote.snapshot)
                .put("goals_data", goalsJson(remote.snapshot.goals))
                .put("sync_baseline", remote.revision)
                .put("sync_fingerprint", remote.snapshot.fingerprint())
            // Favorites reference record IDs: keep only those whose set is still the same
            // (same ID, exercise and date), never transfer them to an unrelated set.
            val keptFavorites = restoredFavoriteIds(dao.recordSnapshot(), remote.snapshot,
                _favorites.filterValues { it }.keys, sharedPrefs.getString("sync_fingerprint", null))
            preferences.keys().asSequence().filter { it.startsWith("fav_") }.toList().forEach(preferences::remove)
            keptFavorites.forEach { preferences.put("fav_$it", true) }
            accountDataReady = false
            dao.putAccountState(AccountState("current_preferences", captureAccountPreferences(sharedPrefs)))
            dao.restoreWorkoutData(remote.snapshot.exercises, remote.snapshot.records, preferences.toString(), automatic)
            applyAccountPreferences(sharedPrefs, preferences.toString())
            dao.removeAccountState("pending_preferences")
            activateAccount(accountOwner)
            getLocalSnapshot().let { rememberCloudSync(remote.revision, it.fingerprint(), it) }
        } finally {
            isRestoring.set(false)
            _sessionReady.value = accountDataReady
        }
    }

    fun addExercise(
        name: String, category: String, isBodyweight: Boolean, bodyweightKg: Float,
        onResult: (Result<Exercise>) -> Unit = {}
    ): Job {
        val owner = accountOwner
        return viewModelScope.launch {
            val result = try {
                val exercise = dataMutex.withLock {
                    check(accountDataReady && accountOwner == owner) { tr("Le compte a changé. Réessaie.") }
                    require(name.isNotBlank() && bodyweightKg.isFinite() && bodyweightKg >= 0f) { tr("Les informations de l'exercice sont invalides.") }
                    val exercise = Exercise(name = name.trim(), category = category, isBodyweight = isBodyweight, bodyweightKg = bodyweightKg)
                    val id = dao.insertExercise(exercise)
                    exercise.copy(id = id.toInt())
                }
                Result.success(exercise)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("GymTracker", "Impossible d'enregistrer l'exercice", e)
                Result.failure(e)
            }
            onResult(result)
            if (result.isSuccess) maybeAutoSync()
        }
    }
    fun editExercise(oldExercise: Exercise, newName: String, newCategory: String, isBodyweight: Boolean, bodyweightKg: Float) = localWrite(tr("la modification de cet exercice")) {
        if (newName.isBlank() || !bodyweightKg.isFinite() || bodyweightKg < 0f) return@localWrite
        dao.updateExercise(oldExercise.copy(name = newName.trim(), category = newCategory, isBodyweight = isBodyweight, bodyweightKg = bodyweightKg))
    }
    fun deleteExercise(exercise: Exercise) = localWrite(tr("la suppression de cet exercice")) {
        val records = dao.getRecordsForExercise(exercise.id).first()
        dao.deleteExerciseWithRecords(exercise)
        records.forEach { removeFavorite(it.id) }
        if (!goalsUnreadable) saveGoalsLocked(_goals.value.map { if (it.linkedExerciseId == exercise.id) it.copy(linkedExerciseId = null, autoValidate = false) else it })
    }
    fun addRecord(record: Record): Job {
        var savedRecord: Record? = null
        return localWrite(tr("l'enregistrement de cette série")) {
            if (!validRecord(record)) return@localWrite
            // If finalizing objectives fails AFTER the insert committed, retry
            // the finalization without inserting the same set a second time.
            val saved = savedRecord ?: record.copy(id = dao.insertRecord(record).toInt()).also { savedRecord = it }
            checkGoalsForAutoValidation(saved)
        }
    }
    fun updateRecord(record: Record): Job {
        var previous: Record? = null
        return localWrite(tr("la modification de cette série")) {
            if (!validRecord(record)) return@localWrite
            val original = previous ?: dao.getRecordById(record.id)?.also { previous = it } ?: return@localWrite
            dao.updateRecord(record)
            mediaContext?.let { SetMediaStore.get(it).updateRecord(accountOwner, original, record) }
            checkGoalsForAutoValidation(record)
        }
    }
    fun deleteRecord(record: Record) = localWrite(tr("la suppression de cette série")) {
        dao.deleteRecord(record)
        removeFavorite(record.id)
    }

    private fun removeFavorite(recordId: Int) {
        _favorites.remove(recordId)
        sharedPrefs.edit { remove("fav_$recordId") }
    }

    // Lest négatif (assistance) admis au poids du corps seulement, comme dans l'historique et le format cloud.
    private suspend fun validRecord(record: Record): Boolean {
        if (!record.weight.isFinite() || !record.bodyweightKg.isFinite() || record.bodyweightKg < 0f ||
            record.reps !in 1..MAX_REPS ||
            (record.rir != null && record.rir !in 0..MAX_RIR) || (record.rpe != null && !isValidRpe(record.rpe)) ||
            (record.rir != null && record.rpe != null)) return false
        val exercise = dao.getExerciseById(record.exerciseId) ?: return false
        return record.weight >= 0f || exercise.isBodyweight
    }

    private fun localWrite(operation: String, owner: String = accountOwner, block: suspend () -> Unit): Job {
        return viewModelScope.launch {
            try {
                val executed = dataMutex.withLock {
                    if (!accountDataReady || accountOwner != owner) return@withLock false
                    block()
                    true
                }
                if (executed) maybeAutoSync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("GymTracker", "Échec : $operation", e)
                if (accountDataReady && accountOwner == owner) {
                    _localWriteFailure.value = tr("Impossible de terminer %s. Vérifie l'espace disponible, puis réessaie.", operation)
                    retryLocalAction = { localWrite(operation, owner, block) }
                }
            }
        }
    }
    fun getRecords(exoId: Int) = dao.getRecordsForExercise(exoId)

    private fun goalWrite(operation: String, block: suspend () -> Unit): Job = localWrite(operation) {
        check(!goalsUnreadable) { tr("Objectifs illisibles : récupère la sauvegarde cloud avant de les modifier.") }
        block()
    }

    fun addGoal(name: String, target: Float, targetReps: Int, linkedExoId: Int?, autoValidate: Boolean, exactMatch: Boolean) {
        if (name.isBlank() || !target.isFinite() || target < 0f || targetReps <= 0) return
        goalWrite(tr("l'ajout de cet objectif")) { addGoalLocked(name, target, targetReps, linkedExoId, autoValidate, exactMatch) }
    }

    private suspend fun addGoalLocked(name: String, target: Float, targetReps: Int, linkedExoId: Int?, autoValidate: Boolean, exactMatch: Boolean) {
        val newGoal = Goal(
            UUID.randomUUID().toString(),
            name,
            target,
            targetReps = targetReps.coerceAtLeast(1),
            linkedExerciseId = linkedExoId,
            autoValidate = autoValidate,
            exactMatch = exactMatch
        )
        val currentList = _goals.value.toMutableList(); currentList.add(newGoal)
        if (linkedExoId != null && autoValidate) {
            // Under dataMutex: the history read and the save see the same account.
            val exo = dao.getExerciseById(linkedExoId)
            if (exo != null && dao.getRecordsForExercise(linkedExoId).first().any { recordMatchesGoal(newGoal, exo, it) }) {
                currentList[currentList.lastIndex] = newGoal.copy(isCompleted = true)
            }
        }
        saveGoalsLocked(currentList)
    }
    fun updateGoal(goalId: String, name: String, target: Float, targetReps: Int, linkedExoId: Int?, autoValidate: Boolean, exactMatch: Boolean) {
        if (name.isBlank() || !target.isFinite() || target < 0f || targetReps <= 0) return
        goalWrite(tr("la modification de cet objectif")) { updateGoalLocked(goalId, name, target, targetReps, linkedExoId, autoValidate, exactMatch) }
    }

    private suspend fun updateGoalLocked(goalId: String, name: String, target: Float, targetReps: Int, linkedExoId: Int?, autoValidate: Boolean, exactMatch: Boolean) {
        val currentList = _goals.value.toMutableList()
        val index = currentList.indexOfFirst { it.id == goalId }
        if (index == -1) return

        val existingGoal = currentList[index]
        val updatedGoal = existingGoal.copy(
            name = name,
            targetWeight = target,
            targetReps = targetReps.coerceAtLeast(1),
            linkedExerciseId = linkedExoId,
            autoValidate = autoValidate,
            exactMatch = exactMatch
        )

        currentList[index] = if (updatedGoal.autoValidate && updatedGoal.linkedExerciseId != null) {
            val exo = dao.getExerciseById(updatedGoal.linkedExerciseId)
            if (exo == null) updatedGoal else updatedGoal.copy(isCompleted =
                dao.getRecordsForExercise(updatedGoal.linkedExerciseId).first().any { recordMatchesGoal(updatedGoal, exo, it) })
        } else updatedGoal
        saveGoalsLocked(currentList)
    }
    fun deleteGoal(goal: Goal) = goalWrite(tr("la suppression de cet objectif")) {
        saveGoalsLocked(_goals.value.filterNot { it.id == goal.id })
    }
    fun toggleGoalCompletion(goal: Goal) = goalWrite(tr("la mise à jour de cet objectif")) {
        setGoalCompletionLocked(goal.id, !goal.isCompleted)
    }
    private suspend fun checkGoalsForAutoValidation(record: Record) {
            val exo = dao.getExerciseById(record.exerciseId) ?: return
            _goals.value.filter { !it.isCompleted && it.autoValidate && it.linkedExerciseId == record.exerciseId }.forEach { goal ->
                if (recordMatchesGoal(goal, exo, record)) {
                    setGoalCompletionLocked(goal.id, true)
                }
            }
    }

    // Caller holds dataMutex (localWrite); maybeAutoSync runs after the lock is released.
    private fun setGoalCompletionLocked(goalId: String, completed: Boolean) {
        if (goalsUnreadable) return
        val currentList = _goals.value.toMutableList()
        val index = currentList.indexOfFirst { it.id == goalId }
        if (index != -1 && currentList[index].isCompleted != completed) {
            currentList[index] = currentList[index].copy(isCompleted = completed)
            saveGoalsLocked(currentList)
        }
    }

    private fun saveGoalsLocked(list: List<Goal>) {
        check(!goalsUnreadable) { tr("Objectifs illisibles.") }
        check(sharedPrefs.edit().putString("goals_data", goalsJson(list)).commit()) { tr("Écriture des objectifs impossible.") }
        _goals.value = list
    }

    private fun goalsJson(list: List<Goal>): String {
        val jsonArray = JSONArray()
        list.forEach {
            goal ->
            val obj = JSONObject()
            obj.put("id", goal.id)
            obj.put("name", goal.name)
            obj.put("targetWeight", goal.targetWeight)
            obj.put("targetReps", goal.targetReps)
            obj.put("completed", goal.isCompleted)
            obj.put("autoValidate", goal.autoValidate)
            obj.put("exactMatch", goal.exactMatch)
            goal.linkedExerciseId?.let { obj.put("linkedExoId", it) }
            jsonArray.put(obj)
        }
        return jsonArray.toString()
    }
    private fun loadGoals() {
        goalsUnreadable = false
        val jsonStr = sharedPrefs.getString("goals_data", null) ?: return
        try {
            _goals.value = parseGoals(jsonStr)
        } catch (e: Exception) {
            // An empty list here would be uploaded as "no goals" and delete them in the cloud.
            android.util.Log.e("GymTracker", "Objectifs illisibles", e)
            goalsUnreadable = true
            sharedPrefs.edit { putString("goals_data_unreadable_copy", jsonStr) }
            _syncState.value = SyncStatus.UnreadableGoals
        }
    }
    private fun calculateCategoryProgress(exercises: List<Exercise>, records: List<Record>): Map<String, Int?> {
        val progressMap = mutableMapOf<String, Int?>()
        val byExercise = records.groupBy { it.exerciseId }
        CATEGORIES.forEach { category ->
            val exos = exercises.filter { it.category == category.name }
            if (exos.isEmpty()) { progressMap[category.name] = null; return@forEach }
            val percents = mutableListOf<Float>()
            exos.forEach { exo ->
                estimateSmoothedExerciseProgressPercent(exo, byExercise[exo.id].orEmpty())?.let { percent ->
                    if (percent.isFinite()) percents.add(percent)
                }
            }
            progressMap[category.name] = if (percents.isEmpty()) null else percents.average().roundToInt()
        }
        return progressMap
    }
}
