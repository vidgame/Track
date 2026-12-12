package com.example.gymtracker

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.firebase.Firebase
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.*

@Composable
fun GymApp(vm: GymViewModel, timerScreenRequests: StateFlow<Int>, pedometerScreenRequests: StateFlow<Int>) {
    val ready by vm.sessionReady
    val checkingUpdate by vm.isCheckingUpdate
    // Local data is shown as soon as the session is open. The update check and the cloud
    // sync continue in the background; only startup prompts wait for them.
    val startupChecksDone = startupChecksComplete(ready, checkingUpdate, vm.isCheckingLoginSync)
    // Application en fin de vie : l'écran de migration vers Track passe avant tout le reste,
    // à chaque lancement. « Continuer » laisse accéder aux données pour les sauvegarder.
    var showDeprecation by rememberSaveable { mutableStateOf(APP_DEPRECATED) }
    if (showDeprecation) {
        AppDeprecationScreen(onContinue = { showDeprecation = false })
        return
    }
    if (!ready) {
        DriveMediaBackupBinding(null, showRecoveryPrompt = false)
        Box(Modifier.fillMaxSize().background(DarkBg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = NeonBlue)
                Text(vm.syncState.value.label(),
                    color = TextGray, modifier = Modifier.padding(24.dp))
                if (vm.syncState.value.isError) {
                    TextButton(onClick = { vm.initializeSession() }) { Text(tr("Réessayer")) }
                }
            }
        }
        return
    }
    LocalWriteFailureDialog(vm)
    vm.syncConflict.value?.let { revision ->
        AlertDialog(
            onDismissRequest = vm::dismissSyncConflict,
            title = { Text(tr("Sauvegardes différentes")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(vm.syncConflictMessage.value ?: tr("Le téléphone et le cloud contiennent des données différentes. Choisis la version à conserver. Une copie des données remplacées sera conservée."))
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { vm.dismissSyncConflict(); vm.triggerSync(revision) }) {
                        Text(tr("Remplacer le cloud par le téléphone"))
                    }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { vm.dismissSyncConflict(); vm.restoreFromCloud() }) {
                        Text(tr("Remplacer le téléphone par le cloud"))
                    }
                }
            },
            confirmButton = { TextButton(onClick = vm::dismissSyncConflict) { Text(tr("Plus tard")) } }
        )
    }
    val isLoggedIn by vm.isLoggedIn
    val timerRemaining = TimerManager.timerRemaining.intValue
    val timerTotal = TimerManager.timerTotal.intValue
    val isTimerRunning = TimerManager.isTimerRunning.value
    val context = LocalContext.current
    val timerScreenRequest by timerScreenRequests.collectAsState()
    val pedometerScreenRequest by pedometerScreenRequests.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs = remember(context) { context.appPrefs() }
    val updateState by vm.updateGateState
    val inAppUpdateState = InAppUpdateInstaller.state
    var showRecommendedUpdate by remember { mutableStateOf(false) }
    var installedWhatsNew by remember { mutableStateOf<InstalledWhatsNew?>(null) }
    var whatsNewChecked by remember { mutableStateOf(false) }
    var homeSearchMode by remember { mutableStateOf(false) }
    var recordsSearchMode by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val legal = remember(context) { LegalAcceptanceController(context.applicationContext, { Firebase.firestore }) }
    val legalOwner = if (vm.isRealAccount) vm.mediaAccountOwner else GUEST_ACCOUNT
    val currentLegalOwner by rememberUpdatedState(legalOwner)
    val currentIsLoggedIn by rememberUpdatedState(vm.isLoggedIn.value)

    LaunchedEffect(updateState) {
        showRecommendedUpdate = updateState is AppUpdateGateState.Recommended
    }

    LaunchedEffect(context) {
        installedWhatsNew = context.readInstalledWhatsNew()
        whatsNewChecked = true
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                installedWhatsNew = context.readInstalledWhatsNew()
                // Site relu au plus une fois par jour ; sinon seule la date d'entrée en vigueur est réévaluée.
                if (currentIsLoggedIn) scope.launch { legal.refresh(currentLegalOwner) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    when (val state = updateState) {
        is AppUpdateGateState.Mandatory -> {
            DriveMediaBackupBinding(if (vm.isRealAccount) vm.mediaAccountOwner else null, showRecoveryPrompt = false)
            MandatoryUpdateScreen(state.info)
            return
        }
        else -> Unit
    }

    if (!isLoggedIn) {
        DriveMediaBackupBinding(null, showRecoveryPrompt = false)
        LoginScreen(onLogin = { request ->
            legal.recordLoginAcceptance(guest = request == LoginRequest.Guest)
            vm.loginUser(request)
        })
    } else {
        LaunchedEffect(legalOwner) { legal.refresh(legalOwner) }
        val legalStatus by legal.status
        // Refus : l'utilisateur garde l'accès à ses données pour les exporter ou supprimer son compte.
        var legalRefused by rememberSaveable(legalOwner) { mutableStateOf(false) }
        var legalAccepting by remember { mutableStateOf(false) }
        val acceptLegal: () -> Unit = {
            legalAccepting = true
            scope.launch {
                try { legal.accept(legalOwner) } finally { legalAccepting = false; legalRefused = false }
            }
        }
        val requiredLegal = legalStatus as? LegalStatus.Required
        if (requiredLegal != null && !legalRefused) {
            DriveMediaBackupBinding(null, showRecoveryPrompt = false)
            LegalAcceptanceScreen(
                published = requiredLegal.published,
                isRealAccount = vm.isRealAccount,
                accepting = legalAccepting,
                onAccept = acceptLegal,
                onRefuse = { legalRefused = true }
            )
            return
        }
        var currentScreen by rememberSaveable { mutableStateOf(if (timerScreenRequest > 0) MainTab.Timer else MainTab.Home) }
        // Retour depuis Records ou Minuteur : on revient à l'accueil au lieu de quitter l'app.
        BackHandler(enabled = currentScreen != MainTab.Home) { currentScreen = MainTab.Home }

        LaunchedEffect(timerScreenRequest) {
            if (timerScreenRequest > 0) currentScreen = MainTab.Timer
        }

        LaunchedEffect(pedometerScreenRequest) {
            if (pedometerScreenRequest > 0) currentScreen = MainTab.Performance
        }

        LaunchedEffect(currentScreen) {
            if (currentScreen != MainTab.Home) homeSearchMode = false
            if (currentScreen != MainTab.Performance) recordsSearchMode = false
        }

        Scaffold(
            bottomBar = {
                if (!(currentScreen == MainTab.Home && homeSearchMode) && !(currentScreen == MainTab.Performance && recordsSearchMode)) {
                    GymBottomBar(currentScreen) { currentScreen = it }
                }
            },
            containerColor = DarkBg
        ) { padding ->
            Box(modifier = Modifier.padding(padding).fillMaxSize()) {
                val legalNotice = legalStatus as? LegalStatus.Notice
                val dismissedNotice by legal.noticeDismissed
                // Les bandeaux poussent l'écran vers le bas au lieu de le recouvrir : le bouton
                // Profil (export, suppression du compte) doit rester accessible après un refus.
                Column(Modifier.fillMaxSize()) {
                    if (APP_DEPRECATED) {
                        AppDeprecationBanner(
                            onShowDetails = { showDeprecation = true },
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)
                        )
                    }
                    if (requiredLegal != null && legalRefused) {
                        LegalRefusedBanner(
                            isRealAccount = vm.isRealAccount,
                            onReview = { legalRefused = false },
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)
                        )
                    } else if (legalNotice != null && dismissedNotice != legal.noticeKey(legalNotice)) {
                        LegalNoticeBanner(
                            notice = legalNotice,
                            onAccept = acceptLegal,
                            onDismiss = { legal.dismissNotice(legalNotice) },
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)
                        )
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (currentScreen) {
                            MainTab.Home -> DashboardScreen(vm, onSearchModeChanged = { homeSearchMode = it })
                            MainTab.Performance -> PerformanceScreen(
                                vm,
                                onSearchModeChanged = { recordsSearchMode = it },
                                openPedometerScreenRequest = pedometerScreenRequest
                            )
                            MainTab.Timer -> TimerScreen()
                        }
                    }
                }

                if (vm.isCheckingLoginSync) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                            .semantics { contentDescription = tr("Synchronisation en cours") },
                        color = NeonBlue, trackColor = DarkBg
                    )
                }

                DraggableTimerBubble(
                    currentScreen = currentScreen,
                    timerRemaining = timerRemaining,
                    timerTotal = timerTotal,
                    isTimerRunning = isTimerRunning,
                    prefs = prefs,
                    onOpenTimer = { currentScreen = MainTab.Timer }
                )

                androidx.compose.animation.AnimatedVisibility(
                    visible = inAppUpdateState.phase != InAppUpdatePhase.Idle,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                ) {
                    InAppUpdateStatusCard(
                        modifier = Modifier.fillMaxWidth(),
                        onPrimaryAction = {
                            InAppUpdateInstaller.retryInstall(context)
                        },
                        onDismiss = {
                            if (inAppUpdateState.phase != InAppUpdatePhase.Downloading) {
                                InAppUpdateInstaller.clear()
                            }
                        }
                    )
                }
            }
        }

        val rewind = rememberMonthlyRewindLaunch(vm)
        val owner = vm.mediaAccountOwner
        val driveStates by DriveMediaBackup.states.collectAsState()
        // Reading the stored state parses JSON preferences: never during composition.
        val storedDriveState by produceState<DriveMediaState?>(null, owner) {
            value = withContext(Dispatchers.IO) { DriveMediaBackup.state(context, owner) }
        }
        val drivePending = if (vm.isRealAccount) (driveStates[owner] ?: storedDriveState)?.pendingRecovery.orEmpty() else emptyList()
        var handledDrive by remember(owner) { mutableStateOf<List<DriveMediaArchive>>(emptyList()) }
        var activePrompt by rememberSaveable(owner) { mutableStateOf<StartupPrompt?>(null) }
        val pendingPrompts = buildSet {
            if (installedWhatsNew != null) add(StartupPrompt.WhatsNew)
            if (showRecommendedUpdate && updateState is AppUpdateGateState.Recommended) add(StartupPrompt.RecommendedUpdate)
            if (rewind.summary != null || rewind.error) add(StartupPrompt.Rewind)
            if (drivePending.isNotEmpty() && drivePending != handledDrive) add(StartupPrompt.DriveRecovery)
        }
        val prompt = nextStartupPrompt(activePrompt, pendingPrompts, whatsNewChecked && rewind.ready && startupChecksDone)
        SideEffect { activePrompt = prompt }
        val canShowStartupPrompt = vm.syncConflict.value == null && vm.localWriteFailure.value == null
        DriveMediaBackupBinding(if (vm.isRealAccount) owner else null,
            showRecoveryPrompt = canShowStartupPrompt && prompt == StartupPrompt.DriveRecovery,
            onRecoveryPromptHandled = { handledDrive = drivePending })
        if (canShowStartupPrompt && prompt == StartupPrompt.Rewind) MonthlyRewindLaunch(rewind)

        if (canShowStartupPrompt && prompt == StartupPrompt.RecommendedUpdate) {
            (updateState as? AppUpdateGateState.Recommended)?.let { recommended ->
                RecommendedUpdateDialog(
                    info = recommended.info,
                    onUpdate = {
                        InAppUpdateInstaller.start(context, recommended.info)
                        vm.acknowledgeRecommendedUpdate(recommended.info.targetVersion)
                        showRecommendedUpdate = false
                    },
                    onLater = {
                        vm.acknowledgeRecommendedUpdate(recommended.info.targetVersion)
                        showRecommendedUpdate = false
                    }
                )
            }
        }

        if (canShowStartupPrompt && prompt == StartupPrompt.WhatsNew) installedWhatsNew?.let { whatsNew ->
            WhatsNewDialog(
                version = whatsNew.version,
                content = whatsNew.content,
                onDismiss = {
                    context.acknowledgeInstalledWhatsNew(whatsNew.version)
                    installedWhatsNew = null
                }
            )
        }
    }
}
