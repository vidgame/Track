package com.example.gymtracker

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// These components only render the profile and settings. State and actions stay in ProfileDialog.
@Composable
internal fun ProfileOverview(
    displayName: String,
    isRealAccount: Boolean,
    avatar: Bitmap?,
    imageLoading: Boolean,
    isAutoSync: Boolean,
    syncStatus: SyncStatus,
    bodyweightKg: Float,
    version: String,
    onPhoto: () -> Unit,
    onEditName: () -> Unit,
    onBodyweight: () -> Unit,
    onAnalysis: () -> Unit,
    onMedia: () -> Unit,
    onRewind: () -> Unit,
    onSettings: () -> Unit,
    onLogout: () -> Unit,
    onLogin: () -> Unit,
    onDismiss: () -> Unit,
    onDeleteAccount: () -> Unit = {}
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("MON PROFIL"), color = TextGray, fontSize = 11.sp, letterSpacing = 1.8.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Close, tr("Fermer le profil"), tint = TextGray, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(108.dp).border(1.dp, NeonBlue.copy(alpha = 0.35f), CircleShape)
                    .padding(6.dp).clip(CircleShape).background(CardBgElevated)
                    .clickable(enabled = !imageLoading, onClick = onPhoto),
                contentAlignment = Alignment.Center
            ) {
                if (avatar != null) {
                    Image(avatar.asImageBitmap(), tr("Photo de profil"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Icon(if (isRealAccount) Icons.Rounded.Person else Icons.Rounded.PersonOff,
                        tr("Changer la photo de profil"), tint = if (isRealAccount) NeonBlue else TextGray,
                        modifier = Modifier.size(44.dp))
                }
            }
            IconButton(
                onClick = onPhoto,
                modifier = Modifier.align(Alignment.BottomEnd).size(40.dp)
                    .background(NeonBlue, CircleShape).border(3.dp, CardBg, CircleShape)
            ) {
                Icon(Icons.Rounded.Edit, tr("Modifier la photo de profil"), tint = DarkBg, modifier = Modifier.size(16.dp))
            }
        }
        if (imageLoading) {
            CircularProgressIndicator(Modifier.padding(top = 8.dp).size(20.dp), color = NeonBlue, strokeWidth = 2.dp)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (isRealAccount) Spacer(Modifier.width(40.dp))
            Text(displayName, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                lineHeight = 26.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            if (isRealAccount) {
                IconButton(onClick = onEditName, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Edit, tr("Edit Pseudo"), tint = TextGray, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (isRealAccount) {
            val dotColor = when {
                !isAutoSync -> NeonRed
                syncStatus.isUpToDate -> NeonGreen
                syncStatus.isError -> NeonRed
                else -> NeonOrange
            }
            Row(
                Modifier.padding(top = 6.dp).background(dotColor.copy(alpha = 0.08f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(Modifier.size(6.dp).background(dotColor, CircleShape))
                Text(if (!isAutoSync) tr("Sauvegarde désactivée") else tr("Cloud : %s", syncStatus.label()),
                    color = if (!isAutoSync) NeonRed else TextGray, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(24.dp))
        ProfilePanel {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Poids du corps"), color = TextGray, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(if (bodyweightKg > 0f) tr("%s kg", formatKgNumber(bodyweightKg)) else tr("Non défini"),
                        color = TextWhite, fontSize = if (bodyweightKg > 0f) 24.sp else 19.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = onBodyweight, colors = ButtonDefaults.textButtonColors(contentColor = NeonBlue)) {
                    Text(tr("Modifier"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Rounded.Edit, null, Modifier.size(15.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Surface(
            onClick = onAnalysis,
            color = NeonBlue.copy(alpha = 0.10f),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.18f))
        ) {
            ProfileActionContent(tr("Analyser avec une IA"), Icons.Rounded.Insights, NeonBlue)
        }
        Spacer(Modifier.height(12.dp))
        ProfilePanel {
            ProfileActionRow(tr("Mes rewinds"), Icons.Rounded.AutoAwesome, NeonBlue, onRewind)
            ProfileRowDivider()
            ProfileActionRow(tr("Mes médias"), Icons.Rounded.PhotoLibrary, NeonBlue, onMedia)
            ProfileRowDivider()
            ProfileActionRow(tr("Paramètres"), Icons.Rounded.Settings, NeonBlue, onSettings)
        }
        Spacer(Modifier.height(16.dp))
        if (isRealAccount) {
            TextButton(onClick = onLogout, modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = NeonRed)) {
                Icon(Icons.Rounded.Logout, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Se déconnecter"), fontSize = 13.sp)
            }
            TextButton(onClick = onDeleteAccount, modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = TextGray)) {
                Icon(Icons.Rounded.DeleteForever, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Supprimer mon compte"), fontSize = 12.sp)
            }
        } else {
            Button(onClick = onLogin, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = DarkBg),
                shape = RoundedCornerShape(16.dp)) {
                Text(tr("Se connecter"), fontWeight = FontWeight.SemiBold)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Version %s", version), color = TextDarkGray, fontSize = 10.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text(tr("Fermer"), color = TextGray, fontSize = 12.sp) }
        }
    }
}

@Composable
internal fun ProfileSettings(
    isRealAccount: Boolean,
    driveOwner: String?,
    isAutoSync: Boolean,
    lastBackup: String,
    canExport: Boolean,
    isAdmin: Boolean,
    onBack: () -> Unit,
    onNotifications: () -> Unit,
    onToggleSync: (Boolean) -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    /** null : aucune copie à récupérer, la ligne n'est pas affichée. */
    onRestoreCopies: (() -> Unit)?,
    onExport: () -> Unit,
    onAdminModeration: () -> Unit,
    exportBusy: Boolean = false
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)
                .background(CardBgElevated.copy(alpha = 0.6f), CircleShape)) {
                Icon(Icons.Rounded.ArrowBack, tr("Retour"), tint = TextWhite, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(tr("Paramètres"), color = TextWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(tr("Préférences de l’application"), color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
            }
        }
        Spacer(Modifier.height(28.dp))
        ProfilePanel {
            ProfileActionRow(tr("Notification"), Icons.Rounded.Notifications, NeonBlue, onNotifications)
        }
        Spacer(Modifier.height(24.dp))
        Text(tr("LANGUE"), color = TextGray, fontSize = 10.sp, letterSpacing = 1.5.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        LanguageSetting()
        Spacer(Modifier.height(24.dp))
        Text(tr("CLOUD ET DONNÉES"), color = TextGray, fontSize = 10.sp, letterSpacing = 1.5.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        if (isRealAccount) {
            ProfilePanel {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Sauvegarde auto"), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(tr("Dernière: %s", lastBackup), color = TextGray, fontSize = 11.sp, lineHeight = 16.sp,
                            modifier = Modifier.padding(top = 5.dp))
                    }
                    Switch(checked = isAutoSync, onCheckedChange = onToggleSync,
                        colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue,
                            checkedTrackColor = NeonBlue.copy(alpha = 0.25f), checkedBorderColor = Color.Transparent,
                            uncheckedThumbColor = TextGray, uncheckedTrackColor = DarkBg,
                            uncheckedBorderColor = TextDarkGray))
                }
                ProfileRowDivider()
                ProfileActionRow(tr("Sauvegarder maintenant"), Icons.Rounded.CloudUpload, NeonBlue, onBackup, navigation = false)
                ProfileRowDivider()
                ProfileActionRow(tr("Récupérer du cloud"), Icons.Rounded.CloudDownload, NeonOrange, onRestore, navigation = false)
                if (onRestoreCopies != null) {
                    ProfileRowDivider()
                    ProfileActionRow(tr("Récupérer une ancienne copie"), Icons.Rounded.Restore, NeonOrange, onRestoreCopies, navigation = false)
                }
                if (canExport) {
                    ProfileRowDivider()
                    ProfileActionRow(if (exportBusy) tr("Export en cours…") else tr("Exporter mes données"),
                        Icons.Rounded.FileDownload, NeonGreen, onExport, navigation = false, enabled = !exportBusy)
                }
            }
            if (driveOwner != null) {
                Spacer(Modifier.height(16.dp))
                DriveMediaBackupCard(driveOwner)
            }
            if (isAdmin) {
                Spacer(Modifier.height(24.dp))
                ProfilePanel {
                    ProfileActionRow(tr("Modération Amis"), Icons.Rounded.AdminPanelSettings, NeonOrange, onAdminModeration)
                }
            }
        } else {
            Text(tr("Connectez-vous pour accéder aux paramètres Cloud et de synchronisation."), color = TextGray,
                fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text(tr("CONFIDENTIALITÉ"), color = TextGray, fontSize = 10.sp, letterSpacing = 1.5.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        CrashReportsSetting()
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ProfilePanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = CardBgElevated.copy(alpha = 0.38f), shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.06f)), modifier = Modifier.fillMaxWidth()) {
        Column(content = content)
    }
}

@Composable
private fun ProfileActionRow(
    label: String, icon: ImageVector, accent: Color, onClick: () -> Unit,
    navigation: Boolean = true, enabled: Boolean = true
) {
    Surface(onClick = onClick, enabled = enabled, color = Color.Transparent) {
        ProfileActionContent(label, icon, accent, navigation)
    }
}

@Composable
private fun ProfileActionContent(label: String, icon: ImageVector, accent: Color, navigation: Boolean = true) {
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).background(accent.copy(alpha = 0.10f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Text(label, color = TextWhite, fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f))
        if (navigation) Icon(Icons.Rounded.ChevronRight, null, tint = TextDarkGray, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ProfileRowDivider() {
    HorizontalDivider(Modifier.padding(start = 62.dp, end = 16.dp), color = TextWhite.copy(alpha = 0.055f))
}

/**
 * Langue de l'interface. En bêta : l'anglais est la première traduction, d'autres langues
 * suivront (ajouter une entrée à [AppLanguage]). L'activité est recréée pour que les textes
 * fournis par Android (pluriels, sélecteurs de date) suivent aussi le choix.
 */
@Composable
private fun LanguageSetting() {
    val context = LocalContext.current
    val current = AppLanguageState.current
    ProfilePanel {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Translate, null, tint = NeonBlue, modifier = Modifier.size(20.dp))
                Text(tr("Langue de l’application"), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                BetaBadge()
            }
            Text(tr("La traduction est en bêta : certains textes peuvent encore évoluer. D’autres langues arriveront bientôt."),
                color = TextGray, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 5.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { language ->
                    val selected = language == current
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (!selected) {
                                AppLanguageState.set(context.appPrefs(), language)
                                context.findActivity()?.recreate()
                            }
                        },
                        label = { Text(language.nativeName) },
                        leadingIcon = if (selected) {
                            { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = DarkBg, labelColor = TextGray,
                            selectedContainerColor = NeonBlue.copy(alpha = 0.18f), selectedLabelColor = TextWhite,
                            selectedLeadingIconColor = NeonBlue
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun BetaBadge() {
    Text(tr("BÊTA"), color = NeonOrange, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
        modifier = Modifier.background(NeonOrange.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp))
}

/** Accord pour les rapports de plantage (Crashlytics), désactivé par défaut. */
@Composable
private fun CrashReportsSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { enabled = withContext(Dispatchers.IO) { CrashReporting.isEnabled(context) } }
    val scope = rememberCoroutineScope()
    ProfilePanel {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(tr("Envoyer les rapports de plantage"), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(tr("Aide à corriger les bugs. Contient l’erreur et le modèle du téléphone, jamais tes séances ni tes notes."),
                    color = TextGray, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 5.dp))
            }
            Switch(checked = enabled == true, enabled = enabled != null,
                onCheckedChange = { checked ->
                    enabled = checked
                    scope.launch(Dispatchers.IO) { CrashReporting.setEnabled(context, checked) }
                },
                colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue,
                    checkedTrackColor = NeonBlue.copy(alpha = 0.25f), checkedBorderColor = Color.Transparent,
                    uncheckedThumbColor = TextGray, uncheckedTrackColor = DarkBg,
                    uncheckedBorderColor = TextDarkGray))
        }
    }
}
