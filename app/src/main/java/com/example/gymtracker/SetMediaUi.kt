package com.example.gymtracker

import androidx.compose.ui.res.pluralStringResource
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val thumbnailSlots = Semaphore(2)

@Composable
private fun mediaFileVersion(file: File): Pair<Long, Long> {
    val store = SetMediaStore.get(LocalContext.current)
    val revision by store.contentRevision.collectAsState()
    return remember(file.path, revision) { file.lastModified() to file.length() }
}

private suspend fun mediaThumbnail(file: File, video: Boolean): Bitmap? = withContext(Dispatchers.IO) {
    thumbnailSlots.withPermit {
        try {
            if (video) {
                if (Build.VERSION.SDK_INT < 27) return@withPermit null
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.path)
                    retriever.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 512, 512)
                } finally { retriever.release() }
            } else {
                decodeSetPhoto(file, 512)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        catch (_: OutOfMemoryError) { null }
    }
}

@Composable
internal fun SetMediaLibraryDialog(
    owner: String,
    exercises: List<Exercise>,
    records: List<Record>,
    favorites: Map<Int, Boolean>,
    onToggleFavorite: (Int) -> Unit,
    onDismiss: () -> Unit,
    target: Record? = null,
    driveActions: DriveMediaActions = rememberDriveMediaActions(owner)
) {
    val context = LocalContext.current
    val store = remember { SetMediaStore.get(context) }
    val libraries by store.entries.collectAsState()
    val scope = rememberCoroutineScope()
    val driveStates by DriveMediaBackup.states.collectAsState()
    val driveState = driveStates[owner] ?: DriveMediaBackup.state(context, owner)
    var busy by remember { mutableStateOf(false) }
    var loaded by remember(owner) { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf("Tous") }
    var exportPhotosOnly by rememberSaveable { mutableStateOf(true) }
    var showBackupOptions by remember { mutableStateOf(false) }
    var showBackupMenu by remember { mutableStateOf(false) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<SetMedia?>(null) }
    var deleting by remember { mutableStateOf<SetMedia?>(null) }
    var showPhysique by rememberSaveable { mutableStateOf(false) }
    val physiqueCount = rememberPhysiquePhotoCount(owner)
    val all = libraries[owner].orEmpty()
    fun currentRecord(item: SetMedia) = records.firstOrNull(item::matches)
    fun resolved(item: SetMedia): SetMedia {
        val record = currentRecord(item) ?: return item
        val exercise = exercises.firstOrNull { it.id == record.exerciseId } ?: return item
        return item.copy(exercise = exercise, record = record, favoriteAtBackup = favorites[record.id] == true)
    }
    fun task(block: suspend () -> String) {
        busy = true
        message = null
        scope.launch {
            try { message = block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                CrashReporting.recordNonFatal(context, "Médias de série", e)
                message = userMessage(e, tr("L’opération a échoué. Réessaie."))
            }
            finally { busy = false }
        }
    }
    LaunchedEffect(owner, reload) {
        loaded = false
        loadError = false
        try {
            store.load(owner); loaded = true
            runCatchingCancellable { DriveMediaBackup.scheduleRecovery(context, owner) }
        }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { loadError = true; message = tr("Impossible d’ouvrir la médiathèque. Réessaie.") }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && target != null) {
            val exercise = exercises.firstOrNull { it.id == target.exerciseId }
            if (exercise != null) task {
                store.add(owner, exercise, target, uri)
                tr("Média ajouté sur ce téléphone.")
            }
        }
    }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            // Resolve mutable Compose state on the UI thread before background I/O.
            val snapshots = all.associate { it.id to resolved(it) }
            task {
                val count = store.export(owner, uri, exportPhotosOnly) { snapshots[it.id] ?: it }
                tr("%s média(s) exporté(s). Si tu as choisi un cloud, vérifie la fin de l’envoi dans son application.", count)
            }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) task {
            val previousIds = all.map { it.id }.toSet()
            val count = store.restore(owner, uri)
            store.entries.value[owner].orEmpty().filter { it.id !in previousIds && it.favoriteAtBackup }.forEach { item ->
                currentRecord(item)?.let { if (favorites[it.id] != true) onToggleFavorite(it.id) }
            }
            tr("%s média(s) ajouté(s). Les doublons ont été ignorés.", count)
        }
    }
    val shown = all.filter { item ->
        if (target != null) item.matches(target)
        else (!favoritesOnly || currentRecord(item)?.let { favorites[it.id] } == true) &&
            (kind == "Tous" || (kind == "Vidéos") == item.isVideo)
    }.sortedByDescending { it.addedAt }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = DarkBg, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                MediaPageHeader(
                    title = if (target == null) tr("Mes médias") else tr("Médias de la série"),
                    subtitle = if (target == null) tr("%s · sur cet appareil", mediaCount(all.size)) else tr("Photos et vidéos associées"),
                    enabled = !busy,
                    onDismiss = onDismiss,
                    actions = {
                        if (target == null) Box {
                            MediaRoundButton(Icons.Default.MoreHoriz, tr("Sauvegardes"), enabled = !busy,
                                tint = NeonBlue, onClick = { showBackupMenu = true })
                            DropdownMenu(expanded = showBackupMenu, onDismissRequest = { showBackupMenu = false },
                                modifier = Modifier.width(260.dp).background(CardBg)) {
                                DropdownMenuItem(
                                    text = { Text(if (driveActions.authorizing) tr("Autorisation Google…") else if (driveState.running) tr("Synchronisation en cours…") else tr("Sauvegarder")) },
                                    leadingIcon = { Icon(Icons.Default.CloudUpload, null, tint = NeonBlue) },
                                    enabled = loaded && all.isNotEmpty() && !busy && driveActions.available && !driveActions.authorizing && !driveState.running,
                                    onClick = { showBackupMenu = false; driveActions.authorize(driveState.automatic, true) })
                                DropdownMenuItem(
                                    text = { Text(tr("Réimporter"), color = if (loaded) TextWhite else TextDarkGray) },
                                    leadingIcon = { Icon(Icons.Default.Restore, null, tint = NeonBlue) },
                                    enabled = loaded && !busy && driveActions.available && !driveActions.authorizing && !driveState.running,
                                    onClick = { showBackupMenu = false; driveActions.recover() })
                                HorizontalDivider(color = CardBgElevated, modifier = Modifier.padding(horizontal = 16.dp))
                                DropdownMenuItem(
                                    text = { Text(tr("Réimporter un fichier")) },
                                    leadingIcon = { Icon(Icons.Default.FolderOpen, null, tint = TextGray) },
                                    enabled = loaded && !busy,
                                    onClick = { showBackupMenu = false; showRestoreConfirm = true })
                                DropdownMenuItem(
                                    text = { Text(tr("Exporter un fichier")) },
                                    leadingIcon = { Icon(Icons.Default.SaveAlt, null, tint = TextGray) },
                                    enabled = loaded && all.isNotEmpty() && !busy,
                                    onClick = { showBackupMenu = false; showBackupOptions = true })
                                Text(if (driveActions.available) tr("Réimporter retrouve automatiquement tes médias manquants sur Google Drive. Tu peux aussi réimporter ou exporter un fichier.")
                                    else tr("Connecte ton compte Google à Track pour sauvegarder sur Drive, ou exporte un fichier."),
                                    color = TextGray, fontSize = 12.sp, lineHeight = 18.sp,
                                    modifier = Modifier.padding(16.dp))
                            }
                        }
                    }
                )
                if (target != null) DriveMediaBackupCard(owner, Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp), actions = driveActions)
                if (busy || (!loaded && !loadError)) LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    color = NeonBlue, trackColor = CardBgElevated)
                message?.let { text ->
                    MediaStatusBanner(text, onDismiss = { message = null })
                }
                if (loadError) TextButton(onClick = { reload++ }, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(tr("Réessayer"), color = NeonBlue)
                }
                if (target != null) {
                    SeriesMediaPage(
                        exercise = exercises.firstOrNull { it.id == target.exerciseId },
                        record = target,
                        media = shown,
                        loaded = loaded,
                        enabled = !busy,
                        favorite = favorites[target.id] == true,
                        onToggleFavorite = { onToggleFavorite(target.id) },
                        fileFor = { store.file(owner, it) },
                        onOpen = { selected = resolved(it) },
                        onDelete = { deleting = it },
                        onAdd = {
                            try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                            catch (_: Exception) { message = tr("Le sélecteur de médias n’est pas disponible.") }
                        },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    MediaLibraryPage(
                        backupCard = { DriveMediaBackupCard(owner, actions = driveActions) },
                        physiqueCard = { PhysiquePhotosEntryCard(physiqueCount, enabled = !busy, onClick = { showPhysique = true }) },
                        media = shown,
                        emptyLibrary = all.isEmpty(),
                        loaded = loaded,
                        enabled = !busy,
                        kind = kind,
                        onKindChange = { kind = it },
                        favoritesOnly = favoritesOnly,
                        onFavoritesChange = { favoritesOnly = it },
                        resolve = { resolved(it) },
                        fileFor = { store.file(owner, it) },
                        isFavorite = { item -> currentRecord(item)?.let { favorites[it.id] } == true },
                        isLinked = { currentRecord(it) != null },
                        onOpen = { selected = resolved(it) },
                        onFavorite = { item -> currentRecord(item)?.let { onToggleFavorite(it.id) } },
                        onDelete = { deleting = it },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
    if (showBackupOptions) AlertDialog(onDismissRequest = { showBackupOptions = false }, containerColor = CardBg,
        title = { Text(tr("Exporter mes médias")) },
        text = { Column {
            Text(tr("Enregistre une copie sur ton Drive personnel ou dans un dossier. Elle inclut les médias et les détails des séries.\n\nLes copies locales sont effacées si tu désinstalles Track : pense à les sauvegarder."), color = TextGray)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = exportPhotosOnly, onCheckedChange = { exportPhotosOnly = it },
                    colors = CheckboxDefaults.colors(checkedColor = NeonBlue, checkmarkColor = DarkBg, uncheckedColor = TextGray))
                Text(tr("Photos uniquement"))
            }
        } },
        confirmButton = { TextButton(onClick = {
            showBackupOptions = false
            if (exportPhotosOnly && all.none { !it.isVideo }) message = tr("Aucune photo à sauvegarder. Décoche « Photos uniquement » pour inclure les vidéos.")
            else try { backup.launch("Track-medias-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())}.zip") }
            catch (_: Exception) { message = tr("Le sélecteur de destination n’est pas disponible.") }
        }) { Text(tr("Choisir la destination")) } }, dismissButton = { TextButton(onClick = { showBackupOptions = false }) { Text(tr("Annuler")) } })
    if (showRestoreConfirm) AlertDialog(onDismissRequest = { showRestoreConfirm = false }, containerColor = CardBg,
        title = { Text(tr("Réimporter une sauvegarde Track")) },
        text = { Text(tr("Les médias sont ajoutés au compte actuellement ouvert, sans remplacer tes données. Restaure d’abord tes exercices et séries avec la sauvegarde habituelle. Les favoris inclus sont réappliqués aux séries retrouvées. Les médias dont la série est absente restent consultables avec les informations sauvegardées.")) },
        confirmButton = { TextButton(onClick = {
            showRestoreConfirm = false
            try { restore.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }
            catch (_: Exception) { message = tr("Le sélecteur de fichiers n’est pas disponible.") }
        }) { Text(tr("Choisir un fichier")) } }, dismissButton = { TextButton(onClick = { showRestoreConfirm = false }) { Text(tr("Annuler")) } })
    deleting?.let { item ->
        AlertDialog(onDismissRequest = { deleting = null }, containerColor = CardBg, title = { Text(tr("Retirer ce média ?")) },
            text = { Text(tr("Seule la copie dans Track sera supprimée. Le fichier d’origine et tes sauvegardes restent conservés.")) },
            confirmButton = { TextButton(onClick = {
                deleting = null
                task { store.remove(owner, item); tr("Média retiré.") }
            }) { Text(tr("Supprimer"), color = NeonRed) } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Annuler")) } })
    }
    selected?.let { item -> MediaViewer(item, store.file(owner, item)) { selected = null } }
    if (showPhysique && target == null) PhysiquePhotosDialog(owner, driveActions) { showPhysique = false }
}

@Composable
private fun mediaCount(count: Int) = pluralStringResource(R.plurals.media_count, count, count)

@Composable
internal fun MediaRoundButton(icon: ImageVector, label: String, enabled: Boolean = true,
                             tint: Color = TextGray, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled,
        modifier = Modifier.size(44.dp).background(CardBg, CircleShape)) {
        Icon(icon, label, tint = if (enabled) tint else TextDarkGray, modifier = Modifier.size(21.dp))
    }
}

@Composable
internal fun MediaPageHeader(title: String, subtitle: String, enabled: Boolean, onDismiss: () -> Unit,
                            actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        MediaRoundButton(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour"), enabled, tint = TextWhite, onClick = onDismiss)
        Column(Modifier.weight(1f)) {
            Text(title, color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp, lineHeight = 27.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = TextGray, fontSize = 11.sp, lineHeight = 16.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        actions()
    }
}

@Composable
internal fun MediaStatusBanner(text: String, onDismiss: () -> Unit) {
    Surface(color = NeonBlue.copy(alpha = 0.09f), shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)) {
        Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Info, null, tint = NeonBlue, modifier = Modifier.size(18.dp))
            Text(text, color = TextWhite, fontSize = 12.sp, lineHeight = 18.sp,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, tr("Masquer le message"), tint = TextGray, modifier = Modifier.size(16.dp)) }
        }
    }
}

@Composable
private fun MediaLibraryPage(
    backupCard: @Composable () -> Unit,
    physiqueCard: @Composable () -> Unit,
    media: List<SetMedia>, emptyLibrary: Boolean, loaded: Boolean, enabled: Boolean,
    kind: String, onKindChange: (String) -> Unit, favoritesOnly: Boolean, onFavoritesChange: (Boolean) -> Unit,
    resolve: (SetMedia) -> SetMedia, fileFor: (SetMedia) -> File,
    isFavorite: (SetMedia) -> Boolean, isLinked: (SetMedia) -> Boolean,
    onOpen: (SetMedia) -> Unit, onFavorite: (SetMedia) -> Unit, onDelete: (SetMedia) -> Unit,
    modifier: Modifier = Modifier
) {
    val minCardWidth = if (LocalDensity.current.fontScale > 1.3f) 220.dp else 148.dp
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(CardBg).padding(4.dp)) {
                listOf(trKey("Tous"), trKey("Photos"), trKey("Vidéos")).forEach { label ->
                    val active = kind == label
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (active) CardBgElevated else Color.Transparent)
                        .selectable(selected = active, enabled = enabled, role = Role.Tab, onClick = { onKindChange(label) })
                        .padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                        Text(tr(label), color = if (active) TextWhite else TextGray, fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                    }
                }
            }
            IconToggleButton(checked = favoritesOnly, onCheckedChange = onFavoritesChange, enabled = enabled,
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (favoritesOnly) NeonRed.copy(alpha = 0.13f) else CardBg)) {
                Icon(if (favoritesOnly) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    tr("Séries favorites"), tint = if (favoritesOnly) NeonRed else TextGray, modifier = Modifier.size(21.dp))
            }
        }
        LazyVerticalGrid(columns = GridCells.Adaptive(minCardWidth),
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("media-library-grid"),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 28.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "physique") { physiqueCard() }
            item(span = { GridItemSpan(maxLineSpan) }, key = "backup") { backupCard() }
            item(span = { GridItemSpan(maxLineSpan) }, key = "section") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (favoritesOnly) tr("Séries favorites") else tr("Récents"),
                        color = if (favoritesOnly) NeonRed else TextWhite, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(mediaCount(media.size), color = TextGray, fontSize = 11.sp)
                }
            }
            if (loaded && media.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                MediaEmptyState(
                    icon = if (favoritesOnly) Icons.Default.FavoriteBorder else Icons.Default.PhotoLibrary,
                    title = if (emptyLibrary) tr("Ta médiathèque est vide") else tr("Aucun média pour ces filtres."),
                    description = if (emptyLibrary) tr("Ouvre une série et touche « Média » pour ajouter tes premières photos et vidéos.")
                        else tr("Essaie un autre filtre pour retrouver tes photos et vidéos."),
                    modifier = Modifier.heightIn(min = 240.dp))
            }
            gridItems(media, key = { it.id }) { item ->
                MediaLibraryCard(resolve(item), fileFor(item), isFavorite(item), isLinked(item), enabled,
                    onOpen = { onOpen(item) }, onFavorite = { onFavorite(item) }, onDelete = { onDelete(item) })
            }
        }
    }
}

@Composable
private fun SeriesMediaPage(
    exercise: Exercise?, record: Record, media: List<SetMedia>, loaded: Boolean, enabled: Boolean,
    favorite: Boolean, onToggleFavorite: () -> Unit, fileFor: (SetMedia) -> File,
    onOpen: (SetMedia) -> Unit, onDelete: (SetMedia) -> Unit, onAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 20.dp)) {
            item {
                Surface(color = CardBg, shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.12f))) {
                    Column(Modifier.fillMaxWidth().padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("TA SÉRIE"), color = NeonBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                                Spacer(Modifier.height(6.dp))
                                Text(exercise?.name ?: tr("Série enregistrée"), color = TextWhite, fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            MediaFavoriteButton(favorite, enabled, onToggleFavorite)
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Charge"), color = TextGray, fontSize = 11.sp)
                                Text(exercise?.let { formatWeightDisplay(it, record) } ?: "${formatKgNumber(record.weight)} kg",
                                    color = TextWhite, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Column {
                                Text(tr("Répétitions"), color = TextGray, fontSize = 11.sp)
                                Text("${record.reps}", color = NeonBlue, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(SimpleDateFormat("dd MMM yyyy · HH:mm", uiLocale()).format(Date(record.date)), color = TextGray, fontSize = 12.sp)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Photos et vidéos"), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text(mediaCount(media.size), color = TextGray, fontSize = 12.sp)
                }
            }
            if (loaded && media.isEmpty()) item {
                MediaEmptyState(Icons.Default.AddPhotoAlternate, tr("Aucun média pour cette série"),
                    tr("Ajoute une photo ou une vidéo depuis ta galerie."), Modifier.fillMaxWidth().padding(vertical = 30.dp))
            }
            items(media, key = { it.id }) { item ->
                SeriesMediaTile(item, fileFor(item), enabled, onOpen = { onOpen(item) }, onDelete = { onDelete(item) })
            }
        }
        Column(Modifier.fillMaxWidth().background(DarkBg).padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Button(onClick = onAdd, enabled = loaded && enabled && exercise != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = DarkBg,
                    disabledContainerColor = CardBgElevated, disabledContentColor = TextDarkGray)) {
                Icon(Icons.Default.AddPhotoAlternate, null, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(tr("Ajouter une photo ou vidéo"), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Spacer(Modifier.height(8.dp))
            Text(tr("Depuis ta galerie · 512 Mo max. par fichier"), color = TextDarkGray, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun MediaEmptyState(icon: ImageVector, title: String, description: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(76.dp).background(NeonBlue.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
            .border(1.dp, NeonBlue.copy(alpha = 0.14f), RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = NeonBlue, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(title, color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(description, color = TextGray, fontSize = 13.sp, lineHeight = 20.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun MediaFavoriteButton(favorite: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconToggleButton(checked = favorite, onCheckedChange = { onClick() }, enabled = enabled,
        modifier = Modifier.size(40.dp).background(if (favorite) NeonRed.copy(alpha = 0.12f) else Color.Transparent, CircleShape)) {
        Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            if (favorite) tr("Retirer la série des favoris") else tr("Ajouter la série aux favoris"),
            tint = if (!enabled) TextDarkGray else if (favorite) NeonRed else TextGray, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun MediaOverflowMenu(enabled: Boolean, onDelete: () -> Unit, onPreview: (() -> Unit)? = null) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.MoreHoriz, tr("Options du média"), tint = TextGray, modifier = Modifier.size(22.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.background(CardBg)) {
            if (onPreview != null) DropdownMenuItem(
                text = { Text(tr("Ouvrir le média"), color = TextWhite) },
                leadingIcon = { Icon(Icons.Default.OpenInFull, null, tint = NeonBlue) },
                onClick = { expanded = false; onPreview() })
            DropdownMenuItem(text = { Text(tr("Retirer le média"), color = NeonRed) },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = NeonRed) },
                onClick = { expanded = false; onDelete() })
        }
    }
}

@Composable
private fun MediaLibraryCard(item: SetMedia, file: File, favorite: Boolean, linked: Boolean, enabled: Boolean,
                             onOpen: () -> Unit, onFavorite: () -> Unit, onDelete: () -> Unit) {
    val fileVersion = mediaFileVersion(file)
    val thumbnail by produceState<Bitmap?>(null, file.path, fileVersion) { value = mediaThumbnail(file, item.isVideo) }
    val date = remember(item.record.date) { SimpleDateFormat("dd MMM yyyy · HH:mm", uiLocale()).format(Date(item.record.date)) }
    Surface(color = CardBg, shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.055f)),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(enabled = enabled, onClick = onOpen)) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(0.9f).background(CardBgElevated), contentAlignment = Alignment.Center) {
                thumbnail?.let { Image(it.asImageBitmap(), tr("Ouvrir le média de %s", item.exercise.name),
                    Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Box(Modifier.fillMaxWidth().height(76.dp).align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.4f), Color.Transparent))))
                Row(Modifier.fillMaxWidth().align(Alignment.TopStart).padding(7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Surface(color = DarkBg.copy(alpha = 0.7f), shape = RoundedCornerShape(8.dp)) {
                        Icon(if (item.isVideo) Icons.Default.Videocam else Icons.Default.Photo,
                            if (item.isVideo) tr("Vidéo") else tr("Photo"), tint = TextWhite,
                            modifier = Modifier.padding(7.dp).size(14.dp))
                    }
                    Box(Modifier.background(DarkBg.copy(alpha = 0.7f), CircleShape)) {
                        MediaFavoriteButton(favorite, linked && enabled, onFavorite)
                    }
                }
                if (item.isVideo || thumbnail == null) {
                    Box(Modifier.size(44.dp).background(DarkBg.copy(alpha = 0.7f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(if (item.isVideo) Icons.Default.PlayArrow else Icons.Default.Photo,
                            tr("Ouvrir le média"), tint = TextWhite, modifier = Modifier.size(26.dp))
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp)) {
                Text(item.exercise.name, color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(tr("%s × %s rép.", formatWeightDisplay(item.exercise, item.record), item.record.reps), color = NeonBlue,
                    fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 6.dp))
                Text(date, color = TextGray, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 7.dp))
                if (!item.record.note.isNullOrBlank()) Text(item.record.note, color = TextGray, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (!linked) tr("Série absente") else categoryLabel(item.exercise.category), color = TextDarkGray, fontSize = 10.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    MediaOverflowMenu(enabled, onDelete, onOpen)
                }
            }
        }
    }
}

@Composable
private fun SeriesMediaTile(item: SetMedia, file: File, enabled: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val fileVersion = mediaFileVersion(file)
    val thumbnail by produceState<Bitmap?>(null, file.path, fileVersion) { value = mediaThumbnail(file, item.isVideo) }
    Box(Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(20.dp))
        .background(CardBg).clickable(enabled = enabled, onClick = onOpen), contentAlignment = Alignment.Center) {
        thumbnail?.let { Image(it.asImageBitmap(), tr("Ouvrir le média de %s", item.exercise.name), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent, Color.Black.copy(alpha = 0.35f)))))
        if (item.isVideo || thumbnail == null) {
            Box(Modifier.size(58.dp).background(DarkBg.copy(alpha = 0.65f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (item.isVideo) Icons.Default.PlayArrow else Icons.Default.Photo, tr("Ouvrir le média"), tint = TextWhite, modifier = Modifier.size(30.dp))
            }
        }
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = DarkBg.copy(alpha = 0.75f), shape = RoundedCornerShape(8.dp)) {
                Text(if (item.isVideo) tr("VIDÉO") else tr("PHOTO"), color = TextWhite, fontSize = 10.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.background(DarkBg.copy(alpha = 0.75f), CircleShape)) { MediaOverflowMenu(enabled, onDelete, onOpen) }
        }
        Icon(Icons.Default.OpenInFull, null, tint = TextWhite.copy(alpha = 0.8f),
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).size(18.dp))
    }
}

@Composable
private fun MediaViewer(item: SetMedia, file: File, onDismiss: () -> Unit) {
    val fileVersion = mediaFileVersion(file)
    var failure by remember(file.path, fileVersion) { mutableStateOf(false) }
    var videoView by remember(file.path, fileVersion) { mutableStateOf<VideoView?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, fileVersion) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) videoView?.pause()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); videoView?.stopPlayback() }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = DarkBg, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                MediaPageHeader(item.exercise.name,
                    tr("%s × %s rép.", formatWeightDisplay(item.exercise, item.record), item.record.reps),
                    enabled = true, onDismiss = onDismiss, actions = {})
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (failure) Text(tr("Média indisponible ou format non pris en charge sur ce téléphone."), color = TextGray)
                    else if (item.isVideo) {
                        key(fileVersion) {
                        AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                            VideoView(context).apply {
                                videoView = this
                                setMediaController(MediaController(context).also { it.setAnchorView(this) })
                                setOnErrorListener { _, _, _ -> failure = true; true }
                                setOnPreparedListener { start() }
                                setVideoPath(file.path)
                            }
                        })
                        }
                    } else {
                        val bitmap by produceState<Bitmap?>(null, file.path, fileVersion) {
                            value = decodeSetPhoto(file)
                            if (value == null) failure = true
                        }
                        bitmap?.let { Image(it.asImageBitmap(), tr("Photo de %s", item.exercise.name), Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)) {
                    Text(SimpleDateFormat("dd MMM yyyy · HH:mm", uiLocale()).format(Date(item.record.date)),
                        color = TextGray, fontSize = 12.sp)
                    if (!item.record.note.isNullOrBlank()) Text(item.record.note, color = TextWhite, fontSize = 13.sp,
                        lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}
