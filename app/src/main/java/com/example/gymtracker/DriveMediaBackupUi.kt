package com.example.gymtracker

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Requeue pending automatic exports on app opening; Android handles background/network retries. */
@Composable
internal fun DriveMediaBackupBinding(
    owner: String?, showRecoveryPrompt: Boolean = true, onRecoveryPromptHandled: () -> Unit = {}
) {
    val context = LocalContext.current.applicationContext
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val states by DriveMediaBackup.states.collectAsState()
    val pending = owner?.let { (states[it] ?: DriveMediaBackup.state(context, it)).pendingRecovery }.orEmpty()
    var deferred by remember(owner) { mutableStateOf<List<DriveMediaArchive>>(emptyList()) }
    var confirming by remember(owner) { mutableStateOf(false) }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    if (showRecoveryPrompt && owner != null && pending.isNotEmpty() && pending != deferred && lifecycle.isAtLeast(Lifecycle.State.RESUMED)) {
        val count = pending.map { it.mediaId }.distinct().size
        AlertDialog(
            onDismissRequest = { if (!confirming) { deferred = pending; error = null; onRecoveryPromptHandled() } },
            title = { Text(tr("Réimporter depuis Google Drive ?")) },
            text = { Text(error ?: tr("Track a détecté %s média(s) dans son dossier Google Drive qui manquent dans l’app. Veux-tu les réimporter automatiquement ? Les médias déjà présents seront conservés.", count)) },
            confirmButton = {
                TextButton(enabled = !confirming, onClick = {
                    confirming = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { DriveMediaBackup.approveRecovery(context, owner, pending) }
                            error = null
                            onRecoveryPromptHandled()
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = tr("Impossible de lancer la réimportation. Réessaie.") }
                        finally { confirming = false }
                    }
                }) { Text(if (confirming) tr("Planification…") else tr("Réimporter")) }
            },
            dismissButton = { TextButton(enabled = !confirming, onClick = { deferred = pending; error = null; onRecoveryPromptHandled() }) { Text(tr("Plus tard")) } }
        )
    }
    LaunchedEffect(owner, lifecycle) {
        if (lifecycle.isAtLeast(Lifecycle.State.RESUMED)) deferred = emptyList()
        withContext(Dispatchers.IO) {
            try {
                DriveMediaBackup.cancelOtherAccounts(context, owner)
                if (owner != null && lifecycle.isAtLeast(Lifecycle.State.RESUMED)) {
                    val state = DriveMediaBackup.state(context, owner)
                    if (state.connected && state.automatic) DriveMediaBackup.scheduleIfEnabled(context, owner)
                    else DriveMediaBackup.scheduleRecovery(context, owner)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* The visible Drive button can retry scheduling. */ }
        }
    }
}

internal data class DriveMediaActions(
    val available: Boolean,
    val authorizing: Boolean,
    val error: String?,
    val authorize: (automatic: Boolean, manual: Boolean) -> Unit,
    val clearError: () -> Unit,
    val recover: () -> Unit
)

@Composable
internal fun rememberDriveMediaActions(owner: String): DriveMediaActions {
    val context = LocalContext.current
    val user = FirebaseAuth.getInstance().currentUser
    val signedIn = user?.uid == owner && owner != GUEST_ACCOUNT && !user?.email.isNullOrBlank()
    val client = remember(context) { Identity.getAuthorizationClient(context) }
    var authorizing by remember(owner) { mutableStateOf(false) }
    var requestedAutomatic by rememberSaveable(owner) { mutableStateOf(false) }
    var requestedManual by rememberSaveable(owner) { mutableStateOf(true) }
    var requestedRecovery by rememberSaveable(owner) { mutableStateOf(false) }
    var error by remember(owner) { mutableStateOf<String?>(null) }

    fun complete(result: AuthorizationResult) {
        authorizing = false
        try {
            check(FirebaseAuth.getInstance().currentUser?.uid == owner) { tr("Le compte a changé. Réessaie.") }
            check(!result.accessToken.isNullOrBlank() && !result.hasResolution()) { tr("Autorisation Google Drive incomplète. Réessaie.") }
            check(result.toGoogleSignInAccount()?.email?.equals(user?.email, ignoreCase = true) != false) { tr("Utilise le même compte Google que Track.") }
            if (requestedRecovery) DriveMediaBackup.requestRecovery(context, owner)
            else DriveMediaBackup.connect(context, owner, requestedAutomatic, manual = requestedManual)
            error = null
        } catch (e: Exception) { error = e.localizedMessage ?: tr("Impossible de connecter Google Drive.") }
    }

    val authorization = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        authorizing = false
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            try { complete(client.getAuthorizationResultFromIntent(result.data!!)) }
            catch (_: Exception) { error = tr("Autorisation Google Drive refusée ou incomplète. Réessaie.") }
        } else error = tr("Connexion à Google Drive annulée.")
    }

    fun authorize(automatic: Boolean, manual: Boolean = true, recovery: Boolean = false) {
        val email = user?.email ?: return
        if (!signedIn || authorizing) return
        requestedAutomatic = automatic
        requestedManual = manual
        requestedRecovery = recovery
        authorizing = true
        error = null
        client.authorize(DriveMediaBackup.request(email))
            .addOnSuccessListener { result ->
                // An account switch while Google's window was open must not change the new account.
                if (FirebaseAuth.getInstance().currentUser?.uid != owner) { authorizing = false; return@addOnSuccessListener }
                if (result.hasResolution()) {
                    val pending = result.pendingIntent
                    if (pending == null) { authorizing = false; error = tr("Autorisation Google Drive indisponible.") }
                    else try { authorization.launch(IntentSenderRequest.Builder(pending.intentSender).build()) }
                    catch (_: Exception) { authorizing = false; error = tr("Impossible d’ouvrir l’autorisation Google Drive.") }
                } else complete(result)
            }
            .addOnFailureListener {
                authorizing = false
                error = tr("Impossible de connecter Google Drive. Vérifie ta connexion et réessaie.")
            }
    }

    return DriveMediaActions(signedIn, authorizing, error,
        { automatic, manual -> authorize(automatic, manual) }, { error = null },
        { authorize(automatic = false, manual = false, recovery = true) })
}

@Composable
internal fun DriveMediaBackupCard(
    owner: String, modifier: Modifier = Modifier,
    actions: DriveMediaActions = rememberDriveMediaActions(owner)
) {
    val context = LocalContext.current
    val states by DriveMediaBackup.states.collectAsState()
    val state = states[owner] ?: DriveMediaBackup.state(context, owner)
    val signedIn = actions.available
    val authorizing = actions.authorizing
    val error = actions.error
    var expanded by rememberSaveable(owner) { mutableStateOf(false) }
    val detail = error ?: if (!signedIn) tr("Connecte ton compte Google à Track pour utiliser Drive.")
        else if (state.message.contains("API Google Drive") || state.message.contains("Google Drive API")) tr("Google Drive est indisponible pour le moment. Tu peux exporter une copie depuis le menu de sauvegarde.")
        else state.message.ifBlank { if (state.automatic) tr("Sauvegarde automatique activée") else tr("Conserve une copie de tes photos et vidéos.") }
    val needsAttention = !state.automatic || !state.connected
    val statusColor = if (needsAttention) NeonOrange else NeonBlue
    val backupStatus = when {
        !state.automatic -> tr("Sauvegarde automatique désactivée")
        !state.connected -> tr("Accès Google Drive à renouveler")
        else -> tr("Sauvegarde automatique activée")
    }
    Surface(modifier = modifier.fillMaxWidth(), color = CardBg, shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, if (needsAttention) NeonOrange.copy(alpha = 0.45f) else TextWhite.copy(alpha = 0.07f))) {
        Column(Modifier.animateContentSize()) {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(40.dp).background(statusColor.copy(alpha = 0.10f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(if (needsAttention) Icons.Default.CloudOff else Icons.Default.CloudUpload, null,
                        tint = statusColor, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(tr("Google Drive"), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(backupStatus, color = statusColor, fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp, lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 3.dp))
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    if (expanded) tr("Masquer les options Drive") else tr("Afficher les options Drive"),
                    tint = TextGray, modifier = Modifier.size(20.dp))
            }
            if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                color = NeonBlue, trackColor = CardBgElevated)
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                if (state.automatic) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(tr("Sauvegarde automatique"), color = TextWhite, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            Text(tr("Après chaque ajout de média"), color = TextGray, fontSize = 11.sp)
                        }
                        Switch(checked = true, enabled = signedIn && !authorizing,
                            onCheckedChange = { enabled ->
                                if (!enabled) { DriveMediaBackup.disableAutomatic(context, owner); actions.clearError() }
                            }, colors = SwitchDefaults.colors(checkedThumbColor = DarkBg, checkedTrackColor = NeonBlue))
                    }
                } else {
                    Text(tr("Tes prochains médias ne seront pas sauvegardés automatiquement sur Drive."),
                        color = TextWhite, fontSize = 12.sp, lineHeight = 18.sp,
                        modifier = Modifier.fillMaxWidth().background(NeonOrange.copy(alpha = 0.09f), RoundedCornerShape(12.dp)).padding(12.dp))
                }
                if (needsAttention) {
                    Button(onClick = { actions.authorize(true, false) }, enabled = signedIn && !authorizing,
                        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = DarkBg,
                            disabledContainerColor = CardBgElevated, disabledContentColor = TextGray)) {
                        Text(if (authorizing) tr("Autorisation Google…") else if (state.automatic) tr("Réautoriser Google Drive")
                            else tr("Activer la sauvegarde automatique"), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
                if (error != null || state.running || !signedIn || (state.connected && state.message.isNotBlank())) {
                    Text(detail, color = if (error != null) NeonRed else TextGray, fontSize = 11.sp, lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 8.dp))
                }
            }
            if (expanded) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                HorizontalDivider(color = TextWhite.copy(alpha = 0.06f), modifier = Modifier.padding(bottom = 12.dp))
                Text(tr("À l’ouverture, Track recherche les médias manquants dans son dossier Drive et te demande confirmation avant de les réimporter. Les fichiers déjà présents sont conservés."),
                    color = TextGray, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(tr("Sauvegarder les vidéos"), color = TextWhite, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        Text(tr("Inclure les vidéos dans les sauvegardes Drive"), color = TextGray, fontSize = 11.sp)
                    }
                    Switch(checked = state.includeVideos, enabled = signedIn,
                        onCheckedChange = { DriveMediaBackup.setIncludeVideos(context, owner, it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = DarkBg, checkedTrackColor = NeonBlue,
                            uncheckedThumbColor = TextGray, uncheckedTrackColor = CardBgElevated, uncheckedBorderColor = TextDarkGray))
                }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(tr("Utiliser les données mobiles"), color = TextWhite, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        Text(tr("Désactivé : réseau non facturé, sans VPN"), color = TextGray, fontSize = 11.sp)
                    }
                    Switch(checked = state.allowMobileData, enabled = signedIn,
                        onCheckedChange = { DriveMediaBackup.setAllowMobileData(context, owner, it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = DarkBg, checkedTrackColor = NeonBlue,
                            uncheckedThumbColor = TextGray, uncheckedTrackColor = CardBgElevated, uncheckedBorderColor = TextDarkGray))
                }
                Text(detail, color = if (error != null) NeonRed else TextGray, fontSize = 11.sp, lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
