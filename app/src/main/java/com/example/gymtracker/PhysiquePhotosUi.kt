package com.example.gymtracker

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date

private fun physiqueDate(time: Long, style: Int = DateFormat.LONG): String =
    DateFormat.getDateInstance(style, uiLocale()).format(Date(time))

private fun physiqueTime(time: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT, uiLocale()).format(Date(time))

private fun physiqueMonth(time: Long): String =
    SimpleDateFormat("LLLL yyyy", uiLocale()).format(Date(time)).replaceFirstChar { it.titlecase(uiLocale()) }

private fun photoCount(count: Int) = trPlural(count, "%s photo", "%s photos")

/** Carte d'entrée de l'espace « Photos de physique », affichée dans « Mes médias ». */
@Composable
internal fun PhysiquePhotosEntryCard(count: Int?, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = NeonPurple.copy(alpha = 0.10f), shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, NeonPurple.copy(alpha = 0.22f)),
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(enabled = enabled, onClick = onClick)
            .testTag("physique-photos-entry")) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).background(NeonPurple.copy(alpha = 0.16f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Accessibility, null, tint = NeonPurple, modifier = Modifier.size(24.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(tr("Photos de physique"), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(if (count != null && count > 0) tr("%s · suis ton évolution", photoCount(count))
                    else tr("Suis l’évolution de ton physique, photo après photo."),
                    color = TextGray, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 3.dp))
            }
            Icon(Icons.Default.ChevronRight, tr("Ouvrir les photos de physique"), tint = NeonPurple)
        }
    }
}

/**
 * Espace dédié aux photos de physique : import (galerie, appareil photo), grille ou liste,
 * suppression. La sauvegarde passe par le Google Drive de l'utilisateur ([driveActions]).
 */
@Composable
internal fun PhysiquePhotosDialog(owner: String, driveActions: DriveMediaActions, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val store = remember { PhysiquePhotoStore.get(context) }
    val all by store.entries.collectAsState()
    val photos = store.visible(all[owner].orEmpty())
    val scope = rememberCoroutineScope()
    val driveStates by DriveMediaBackup.states.collectAsState()
    val drive = driveStates[owner] ?: DriveMediaBackup.state(context, owner)
    val driveOn = driveActions.available && drive.connected
    var loaded by remember(owner) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var gridMode by rememberSaveable { mutableStateOf(true) }
    var viewing by remember { mutableStateOf<PhysiquePhoto?>(null) }
    var deleting by remember { mutableStateOf<PhysiquePhoto?>(null) }
    var capturePath by rememberSaveable { mutableStateOf<String?>(null) }

    /** Envoi ou suppression à reporter sur Drive : seulement si la sauvegarde automatique est active. */
    fun scheduleDrive() { runCatchingCancellable { DriveMediaBackup.scheduleIfEnabled(context, owner) } }

    fun import(uris: List<android.net.Uri>, captured: Boolean = false, cleanup: File? = null) {
        if (uris.isEmpty()) return
        busy = true
        message = null
        scope.launch {
            var added = 0
            try {
                uris.forEach { store.add(owner, it, captured); added++ }
                message = if (driveOn && drive.automatic) trPlural(added, "%s photo ajoutée. Envoi vers Google Drive…", "%s photos ajoutées. Envoi vers Google Drive…")
                    else trPlural(added, "%s photo ajoutée sur ce téléphone.", "%s photos ajoutées sur ce téléphone.")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                CrashReporting.recordNonFatal(context, "Photos de physique", e)
                message = userMessage(e, tr("L’import a échoué. Réessaie."))
            } finally {
                busy = false
                cleanup?.delete()
            }
            if (added > 0) scheduleDrive()
        }
    }

    LaunchedEffect(owner) {
        try { store.load(owner); loaded = true }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = tr("Impossible d’ouvrir tes photos de physique. Réessaie.") }
    }
    LaunchedEffect(driveActions.error) { driveActions.error?.let { message = it } }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris -> import(uris) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val file = capturePath?.let(::File)
        capturePath = null
        if (saved && file != null && file.length() > 0) import(listOf(android.net.Uri.fromFile(file)), captured = true, cleanup = file)
        else file?.delete()
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = DarkBg, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                MediaPageHeader(
                    title = tr("Photos de physique"),
                    subtitle = when {
                        driveOn && drive.running -> tr("%s · synchronisation Google Drive…", photoCount(photos.size))
                        driveOn -> tr("%s · sauvegardées sur ton Google Drive", photoCount(photos.size))
                        else -> tr("%s · sur cet appareil uniquement", photoCount(photos.size))
                    },
                    enabled = !busy,
                    onDismiss = onDismiss,
                    actions = {
                        MediaRoundButton(if (gridMode) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                            if (gridMode) tr("Afficher en liste") else tr("Afficher en grille"),
                            tint = NeonPurple, onClick = { gridMode = !gridMode })
                        if (driveOn) MediaRoundButton(Icons.Default.CloudSync, tr("Sauvegarder sur Google Drive"),
                            enabled = !busy && !drive.running && !driveActions.authorizing,
                            tint = NeonPurple, onClick = { driveActions.authorize(drive.automatic, true) })
                    }
                )
                if (busy || !loaded || (driveOn && drive.running)) LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    color = NeonPurple, trackColor = CardBgElevated)
                message?.let { MediaStatusBanner(it, onDismiss = { message = null; driveActions.clearError() }) }
                PhysiquePhotoGallery(
                    photos = photos, loaded = loaded, gridMode = gridMode, driveOn = driveOn, enabled = !busy,
                    fileFor = { store.file(owner, it) },
                    onOpen = { viewing = it }, onDelete = { deleting = it },
                    modifier = Modifier.weight(1f))
                Column(Modifier.fillMaxWidth().background(DarkBg).padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = {
                            try { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            catch (_: Exception) { message = tr("Le sélecteur de photos n’est pas disponible.") }
                        }, enabled = loaded && !busy, shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonPurple, contentColor = DarkBg,
                                disabledContainerColor = CardBgElevated, disabledContentColor = TextDarkGray)) {
                            Icon(Icons.Default.PhotoLibrary, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Galerie"), fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                        }
                        OutlinedButton(onClick = {
                            try {
                                val file = store.newCaptureFile()
                                capturePath = file.path
                                camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
                            } catch (_: Exception) { capturePath = null; message = tr("L’appareil photo n’est pas disponible.") }
                        }, enabled = loaded && !busy, shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                            border = BorderStroke(1.dp, NeonPurple.copy(alpha = if (loaded && !busy) 0.6f else 0.2f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonPurple, disabledContentColor = TextDarkGray)) {
                            Icon(Icons.Default.PhotoCamera, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Appareil photo"), fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    when {
                        driveOn -> Text(drive.message.ifBlank { tr("Visibles uniquement par toi · sauvegardées sur ton Google Drive") },
                            color = TextDarkGray, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        driveActions.available -> TextButton(onClick = { driveActions.authorize(true, false) },
                            enabled = !driveActions.authorizing) {
                            Icon(Icons.Default.AddToDrive, null, tint = NeonPurple, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Sauvegarder mes photos sur Google Drive"), color = NeonPurple, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        else -> Text(tr("Connecte-toi à Track pour sauvegarder tes photos sur ton Google Drive."),
                            color = TextDarkGray, fontSize = 11.sp)
                    }
                }
            }
        }
    }
    deleting?.let { photo ->
        AlertDialog(onDismissRequest = { deleting = null }, containerColor = CardBg,
            title = { Text(tr("Supprimer cette photo ?")) },
            text = { Text(when {
                driveOn && drive.automatic -> tr("La photo du %s sera supprimée de ce téléphone et mise à la corbeille de ton Google Drive.", physiqueDate(photo.takenAt))
                // Sauvegarde automatique coupée : la copie Drive ne part à la corbeille qu'à la prochaine sauvegarde.
                driveOn -> tr("La photo du %s sera supprimée de ce téléphone. Sa copie Google Drive sera mise à la corbeille à ta prochaine sauvegarde.", physiqueDate(photo.takenAt))
                else -> tr("La photo du %s sera supprimée de ce téléphone.", physiqueDate(photo.takenAt))
            }) },
            confirmButton = { TextButton(onClick = {
                deleting = null
                if (viewing?.id == photo.id) viewing = null
                busy = true
                scope.launch {
                    try { store.remove(owner, photo); message = tr("Photo supprimée.") }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { message = userMessage(e, tr("La suppression a échoué. Réessaie.")) }
                    finally { busy = false }
                    scheduleDrive()
                }
            }) { Text(tr("Supprimer"), color = NeonRed) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Annuler")) } })
    }
    viewing?.let { photo -> PhysiquePhotoViewer(photo, store.file(owner, photo), onDelete = { deleting = photo }) { viewing = null } }
}

@Composable
private fun PhysiquePhotoGallery(
    photos: List<PhysiquePhoto>, loaded: Boolean, gridMode: Boolean, driveOn: Boolean, enabled: Boolean,
    fileFor: (PhysiquePhoto) -> File, onOpen: (PhysiquePhoto) -> Unit, onDelete: (PhysiquePhoto) -> Unit,
    modifier: Modifier = Modifier
) {
    // Regroupées par mois, de la plus récente à la plus ancienne (photos déjà triées).
    val months = remember(photos) { photos.groupBy { physiqueMonth(it.takenAt) }.toList() }
    LazyVerticalGrid(columns = if (gridMode) GridCells.Adaptive(108.dp) else GridCells.Fixed(1),
        modifier = modifier.fillMaxWidth().testTag("physique-photos-grid"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(if (gridMode) 10.dp else 12.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp)) {
        if (loaded && photos.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
            MediaEmptyState(Icons.Default.Accessibility, tr("Aucune photo de physique"),
                tr("Prends une photo ou importe-la depuis ta galerie pour suivre ton évolution. La date de chaque photo est conservée."),
                Modifier.heightIn(min = 280.dp))
        }
        months.forEach { (month, items) ->
            item(span = { GridItemSpan(maxLineSpan) }, key = "month-$month") {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(month, color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(photoCount(items.size), color = TextGray, fontSize = 11.sp)
                }
            }
            gridItems(items, key = { it.id }) { photo ->
                if (gridMode) PhysiquePhotoTile(photo, fileFor(photo), enabled) { onOpen(photo) }
                else PhysiquePhotoRow(photo, fileFor(photo), driveOn, enabled, onOpen = { onOpen(photo) }, onDelete = { onDelete(photo) })
            }
        }
    }
}

@Composable
private fun physiqueThumbnail(file: File): Bitmap? {
    val thumbnail by produceState<Bitmap?>(null, file.path, file.lastModified()) { value = decodeSetPhoto(file, 512) }
    return thumbnail
}

@Composable
private fun PhysiquePhotoTile(photo: PhysiquePhoto, file: File, enabled: Boolean, onOpen: () -> Unit) {
    val thumbnail = physiqueThumbnail(file)
    val date = physiqueDate(photo.takenAt, DateFormat.MEDIUM)
    Box(Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(16.dp)).background(CardBg)
        .clickable(enabled = enabled, onClick = onOpen), contentAlignment = Alignment.Center) {
        thumbnail?.let { Image(it.asImageBitmap(), tr("Photo de physique du %s", date), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(Icons.Default.Photo, null, tint = TextDarkGray, modifier = Modifier.size(28.dp))
        Box(Modifier.fillMaxWidth().height(56.dp).align(Alignment.BottomCenter)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
        Surface(color = DarkBg.copy(alpha = 0.78f), shape = RoundedCornerShape(8.dp),
            modifier = Modifier.align(Alignment.BottomStart).padding(7.dp)) {
            Text(date, color = TextWhite, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun PhysiquePhotoRow(photo: PhysiquePhoto, file: File, driveOn: Boolean, enabled: Boolean,
                             onOpen: () -> Unit, onDelete: () -> Unit) {
    val thumbnail = physiqueThumbnail(file)
    Surface(color = CardBg, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.055f)),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(enabled = enabled, onClick = onOpen)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(84.dp).height(112.dp).clip(RoundedCornerShape(12.dp)).background(CardBgElevated),
                contentAlignment = Alignment.Center) {
                thumbnail?.let { Image(it.asImageBitmap(), tr("Photo de physique du %s", physiqueDate(photo.takenAt)),
                    Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ?: Icon(Icons.Default.Photo, null, tint = TextDarkGray)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(physiqueDate(photo.takenAt, DateFormat.FULL).replaceFirstChar { it.titlecase(uiLocale()) },
                    color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold, lineHeight = 21.sp)
                Text(physiqueTime(photo.takenAt), color = NeonPurple, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 4.dp))
                Text(if (photo.takenAtFromImport) tr("Date d’import") else tr("Date de prise de vue"),
                    color = TextGray, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                if (driveOn) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Icon(if (photo.uploaded) Icons.Default.CloudDone else Icons.Default.CloudUpload, null,
                        tint = if (photo.uploaded) NeonGreen else TextGray, modifier = Modifier.size(14.dp))
                    Text(if (photo.uploaded) tr("Sur Google Drive") else tr("En attente d’envoi"), color = TextGray, fontSize = 11.sp,
                        modifier = Modifier.padding(start = 5.dp))
                }
            }
            IconButton(onClick = onDelete, enabled = enabled) {
                Icon(Icons.Default.DeleteOutline, tr("Supprimer la photo"), tint = if (enabled) NeonRed else TextDarkGray)
            }
        }
    }
}

@Composable
private fun PhysiquePhotoViewer(photo: PhysiquePhoto, file: File, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var failure by remember(file.path) { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = DarkBg, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                MediaPageHeader(physiqueDate(photo.takenAt).replaceFirstChar { it.titlecase(uiLocale()) },
                    if (photo.takenAtFromImport) tr("Importée à %s", physiqueTime(photo.takenAt))
                    else tr("Prise à %s", physiqueTime(photo.takenAt)),
                    enabled = true, onDismiss = onDismiss, actions = {
                        MediaRoundButton(Icons.Default.DeleteOutline, tr("Supprimer la photo"), tint = NeonRed, onClick = onDelete)
                    })
                Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
                    if (failure) Text(tr("Photo indisponible sur ce téléphone."), color = TextGray)
                    else {
                        val bitmap by produceState<Bitmap?>(null, file.path) {
                            value = decodeSetPhoto(file)
                            if (value == null) failure = true
                        }
                        bitmap?.let { Image(it.asImageBitmap(), tr("Photo de physique du %s", physiqueDate(photo.takenAt)),
                            Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                            ?: CircularProgressIndicator(color = NeonPurple)
                    }
                }
            }
        }
    }
}

/** Nombre de photos de physique d'un compte (chargé depuis le téléphone), pour la carte d'entrée. */
@Composable
internal fun rememberPhysiquePhotoCount(owner: String): Int? {
    val context = LocalContext.current
    val store = remember { PhysiquePhotoStore.get(context) }
    val all by store.entries.collectAsState()
    LaunchedEffect(owner) { runCatchingCancellable { store.load(owner) } }
    return all[owner]?.let { list -> list.count { !it.pendingDeletion } }
}
