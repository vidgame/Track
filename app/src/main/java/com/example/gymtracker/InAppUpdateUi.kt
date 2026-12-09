package com.example.gymtracker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.*

@Composable
internal fun MandatoryUpdateScreen(info: AppUpdateInfo) {
    val context = LocalContext.current
    val downloadState = InAppUpdateInstaller.state
    BackHandler(enabled = true) { }
    Box(Modifier.fillMaxSize().background(DarkBg).safeDrawingPadding().padding(18.dp), contentAlignment = Alignment.Center) {
        UpdatePresentation(
            version = info.targetVersion,
            title = info.title.ifBlank { tr("Mets Track à jour.") },
            subtitle = tr("Installe la dernière version pour continuer à utiliser l’app."),
            notes = info.message,
            currentVersion = context.installedAppVersionCompat(),
            primaryLabel = when (downloadState.phase) {
                InAppUpdatePhase.Downloading -> tr("Téléchargement en cours…")
                InAppUpdatePhase.Installing -> tr("Installer la mise à jour")
                InAppUpdatePhase.Failed -> tr("Réessayer la mise à jour")
                else -> tr("Mettre à jour Track")
            },
            primaryEnabled = info.downloadUrl.isNotBlank() && downloadState.phase != InAppUpdatePhase.Downloading,
            onPrimary = {
                if (downloadState.phase == InAppUpdatePhase.Installing) InAppUpdateInstaller.retryInstall(context)
                else InAppUpdateInstaller.start(context, info)
            },
            status = {
                if (info.downloadUrl.isBlank()) Text(tr("La mise à jour est momentanément indisponible. Réessaie plus tard."),
                    color = NeonOrange, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp))
                if (downloadState.phase != InAppUpdatePhase.Idle) InAppUpdateStatusCard(
                    modifier = Modifier.fillMaxWidth(), onPrimaryAction = null, onDismiss = null)
            }
        )
    }
}

@Composable
internal fun RecommendedUpdateDialog(info: AppUpdateInfo, onUpdate: () -> Unit, onLater: () -> Unit) {
    val context = LocalContext.current
    val downloadState = InAppUpdateInstaller.state
    UpdateAnnouncementDialog(
        version = info.targetVersion,
        title = info.title.ifBlank { tr("Une nouvelle version de Track.") },
        subtitle = tr("Une nouvelle version est disponible. Découvre les dernières améliorations de ton app."),
        notes = info.message,
        currentVersion = context.installedAppVersionCompat(),
        primaryLabel = if (downloadState.phase == InAppUpdatePhase.Downloading) tr("Téléchargement en cours…") else tr("Mettre à jour Track"),
        onPrimary = onUpdate, onDismiss = onLater, secondaryLabel = tr("Plus tard"),
        primaryEnabled = info.downloadUrl.isNotBlank() && downloadState.phase != InAppUpdatePhase.Downloading,
        status = {
            if (info.downloadUrl.isBlank()) Text(tr("La mise à jour est momentanément indisponible."), color = NeonOrange, fontSize = 12.sp)
            if (downloadState.phase == InAppUpdatePhase.Downloading || downloadState.phase == InAppUpdatePhase.Installing) {
                InAppUpdateStatusCard(modifier = Modifier.fillMaxWidth(),
                    onPrimaryAction = if (downloadState.phase == InAppUpdatePhase.Installing) ({ InAppUpdateInstaller.retryInstall(context) }) else null,
                    onDismiss = null)
            }
        }
    )
}

@Composable
internal fun WhatsNewDialog(version: String, content: String, onDismiss: () -> Unit) {
    UpdateAnnouncementDialog(
        version = version, installed = true,
        title = tr("Du nouveau dans Track."),
        subtitle = tr("Ta mise à jour est installée. Voici ce qui change pour tes prochaines séances."),
        notes = content, primaryLabel = tr("C’est parti"), onPrimary = onDismiss, onDismiss = onDismiss
    )
}

@Composable
internal fun InAppUpdateStatusCard(
    modifier: Modifier = Modifier,
    onPrimaryAction: (() -> Unit)?,
    onDismiss: (() -> Unit)?
) {
    val state = InAppUpdateInstaller.state
    if (state.phase == InAppUpdatePhase.Idle) return

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = CardBgElevated),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                when (state.phase) {
                    InAppUpdatePhase.Downloading -> tr("Téléchargement %s", state.targetVersion)
                    InAppUpdatePhase.Installing -> tr("Installation %s", state.targetVersion)
                    InAppUpdatePhase.Failed -> tr("Mise à jour interrompue")
                    InAppUpdatePhase.Idle -> ""
                },
                color = TextWhite,
                fontWeight = FontWeight.Bold
            )
            Text(state.message, color = TextGray, fontSize = 12.sp)
            when (state.phase) {
                InAppUpdatePhase.Downloading -> {
                    if (state.progress != null) {
                        LinearProgressIndicator(
                            progress = state.progress.coerceIn(0f, 1f),
                            modifier = Modifier.fillMaxWidth(),
                            color = NeonBlue,
                            trackColor = DarkBg
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = NeonBlue,
                            trackColor = DarkBg
                        )
                    }
                    Text(
                        if (state.totalBytes > 0L) {
                            "${formatUpdateBytes(state.downloadedBytes)} / ${formatUpdateBytes(state.totalBytes)}"
                        } else {
                            formatUpdateBytes(state.downloadedBytes)
                        },
                        color = TextGray,
                        fontSize = 11.sp
                    )
                }
                InAppUpdatePhase.Installing,
                InAppUpdatePhase.Failed -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onPrimaryAction != null) {
                            Button(
                                onClick = onPrimaryAction,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (state.phase == InAppUpdatePhase.Failed) NeonOrange else NeonBlue
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(
                                    if (state.phase == InAppUpdatePhase.Failed) tr("Réessayer") else tr("Installer"),
                                    color = Color.Black,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (onDismiss != null && state.phase != InAppUpdatePhase.Downloading) {
                            TextButton(onClick = onDismiss) { Text(tr("Fermer"), color = TextGray) }
                        }
                    }
                }
                InAppUpdatePhase.Idle -> Unit
            }
        }
    }
}

private fun formatUpdateBytes(bytes: Long): String {
    if (bytes < 1024) return tr("%s o", bytes)
    val kb = bytes / 1024f
    if (kb < 1024f) return String.format(Locale.US, tr("%.1f Ko"), kb)
    val mb = kb / 1024f
    return String.format(Locale.US, tr("%.1f Mo"), mb)
}
