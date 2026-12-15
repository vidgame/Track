package com.example.gymtracker

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

private const val ANALYSIS_PREFS = "track_analysis"
private const val PREVIEW_RAW_CHARS = 4_000

private fun analysisPrefs(context: Context) = context.getSharedPreferences(ANALYSIS_PREFS, Context.MODE_PRIVATE)

/** Dernière analyse du compte [owner] sur cet appareil. */
private fun lastAnalysis(context: Context, owner: String): AnalysisChoice? =
    AnalysisChoice.fromJson(analysisPrefs(context).getString("last_$owner", null))

private fun rememberAnalysis(context: Context, owner: String, choice: AnalysisChoice) =
    analysisPrefs(context).edit().putString("last_$owner", choice.copy(at = System.currentTimeMillis()).toJson()).apply()

private fun isInstalled(context: Context, assistant: AnalysisAssistant): Boolean =
    assistant.packageName?.let { context.packageManager.getLaunchIntentForPackage(it) != null } ?: true

private fun copyPrompt(context: Context, prompt: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(tr("Demande d'analyse Track"), prompt))
}

/** Écrit l'export dans un dossier qui lui est propre, pour garder un nom de fichier lisible. */
private fun writeShareFile(context: Context, name: String, text: String): File {
    val directory = File(File(context.cacheDir, "analysis-exports"), UUID.randomUUID().toString())
    check(directory.isDirectory || directory.mkdirs()) { tr("Fichier inaccessible.") }
    return File(directory, name).apply { writeText(text, Charsets.UTF_8) }
}

private fun sizeLabel(bytes: Int): String = when {
    bytes < 1024 -> tr("%s o", bytes)
    bytes < 1024 * 1024 -> tr("%s Ko", (bytes + 1023) / 1024)
    else -> tr("%s Mo", String.format(java.util.Locale.ROOT, "%.1f", bytes / 1048576.0))
}

private fun daysAgoLabel(at: Long): String {
    val days = ((System.currentTimeMillis() - at) / 86_400_000L).coerceAtLeast(0)
    return when (days) {
        0L -> tr("aujourd'hui")
        1L -> tr("hier")
        else -> tr("il y a %s jours", days)
    }
}

/**
 * Analyse de l'historique par une IA. [exercise] restreint l'export à cet exercice (ouvert
 * depuis sa fiche) ; sinon l'export couvre tout le compte (ouvert depuis le profil).
 */
@Composable
internal fun TrackAnalysisDialog(vm: GymViewModel, exercise: Exercise? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = vm.mediaAccountOwner
    val assistants = remember { AnalysisAssistant.entries.filter { isInstalled(context, it) } }
    val last = remember(owner) {
        lastAnalysis(context, owner)?.takeIf { exercise == null || it.exerciseId == exercise.id }
    }
    var preset by remember { mutableStateOf(last?.preset ?: AnalysisPreset.Review) }
    var question by remember { mutableStateOf(if (last?.preset == AnalysisPreset.Custom) last.question else "") }
    var period by remember { mutableStateOf(last?.period ?: if (exercise == null) AnalysisPeriod.ThreeMonths else AnalysisPeriod.All) }
    var assistant by remember {
        mutableStateOf(last?.assistant?.takeIf { it in assistants } ?: assistants.first())
    }
    var source by remember { mutableStateOf<AnalysisSource?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var showDetails by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun action(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            message = null
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.localizedMessage ?: tr("Export impossible. Réessaie.") }
            finally { busy = false }
        }
    }

    LaunchedEffect(owner) {
        try { source = vm.analysisSource() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { message = e.localizedMessage ?: tr("Export impossible. Réessaie.") }
    }
    val data = remember(source, period) {
        source?.let { buildAnalysisData(it, period, exercise?.id, Instant.now(), ZoneId.systemDefault()) }
    }
    val prompt = analysisPrompt(preset, question, exercise?.name)
    val document = remember(data, prompt) { if (data != null && prompt != null) analysisDocument(data, prompt) else null }

    /** Prépare l'export de [choice] avec des données relues, pour ne jamais partager un état périmé. */
    suspend fun prepare(choice: AnalysisChoice): Triple<String, String, String> {
        val fresh = vm.analysisSource()
        val scoped = choice.exerciseId?.let { id ->
            fresh.exercises.firstOrNull { it.id == id } ?: error(tr("Cet exercice n'existe plus. Choisis une autre analyse."))
        }
        val text = withContext(Dispatchers.Default) {
            val built = buildAnalysisData(fresh, choice.period, scoped?.id, Instant.now(), ZoneId.systemDefault())
            val ask = analysisPrompt(choice.preset, choice.question, scoped?.name) ?: error(tr("Écris ta question."))
            ask to analysisDocument(built, ask)
        }
        check(vm.mediaAccountOwner == owner) { tr("Le compte a changé. Recommence l'export.") }
        return Triple(text.first, text.second, analysisFileName(LocalDate.now(), scoped?.name))
    }

    fun send(choice: AnalysisChoice) = action {
        val (ask, text, name) = prepare(choice)
        val file = withContext(Dispatchers.IO) { writeShareFile(context, name, text) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        // Certaines apps ignorent le texte qui accompagne un fichier : la demande reste à coller.
        copyPrompt(context, ask)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, ask)
            putExtra(Intent.EXTRA_TITLE, name)
            clipData = ClipData.newRawUri(name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val target = choice.assistant.packageName
        try {
            if (target == null) throw ActivityNotFoundException()
            context.startActivity(Intent(intent).setPackage(target))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent.createChooser(intent, tr("Partager les données Track")))
        }
        rememberAnalysis(context, owner, choice)
        message = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) null
        else tr("Demande copiée : colle-la dans le chat si elle n'apparaît pas.")
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val pending = pendingSave
        pendingSave = null
        if (uri != null && pending != null) action {
            check(vm.mediaAccountOwner == owner) { tr("Le compte a changé. Recommence l'export.") }
            withContext(Dispatchers.IO) {
                val output = context.contentResolver.openOutputStream(uri) ?: error(tr("Fichier inaccessible."))
                output.bufferedWriter(Charsets.UTF_8).use { it.write(pending.second) }
            }
            copyPrompt(context, pending.first)
            message = tr("Fichier enregistré. Joins-le dans le chat avec +, puis colle la demande copiée.")
        }
    }

    fun current() = AnalysisChoice(preset, period, assistant, question.trim(), exercise?.id)
    val canSend = !busy && pendingSave == null && source != null && prompt != null

    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.9f
    Dialog(onDismissRequest = { if (!busy) onBack() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(0.94f).heightIn(max = maxHeight),
            shape = RoundedCornerShape(30.dp),
            border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.08f)),
            color = CardBg,
            contentColor = TextWhite
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconButton(onClick = onBack, enabled = !busy,
                        modifier = Modifier.size(44.dp).background(CardBgElevated, CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, if (exercise == null) tr("Retour au profil") else tr("Retour à l'exercice"),
                            tint = TextWhite, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(tr("Analyse avec une IA"), color = TextWhite, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        exercise?.let { Text(it.name, color = TextGray, fontSize = 12.sp, maxLines = 1) }
                    }
                }

                last?.let { previous ->
                    Spacer(Modifier.height(18.dp))
                    Surface(onClick = { send(previous) }, enabled = !busy && source != null && pendingSave == null,
                        color = NeonBlue.copy(alpha = 0.1f), shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.25f))) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Replay, null, tint = NeonBlue, modifier = Modifier.size(22.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(tr("Relancer ma dernière analyse"), color = TextWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                val scopeName = if (exercise == null) previous.exerciseId?.let { id -> source?.exercises?.firstOrNull { it.id == id }?.name } else null
                                Text(listOfNotNull("${previous.preset.emoji} ${tr(previous.preset.label)}", scopeName, tr(previous.period.label),
                                    previous.assistant.label, daysAgoLabel(previous.at)).joinToString(" · "),
                                    color = TextGray, fontSize = 11.sp, lineHeight = 15.sp)
                            }
                            Icon(Icons.Rounded.ChevronRight, null, tint = TextGray)
                        }
                    }
                }

                SectionTitle(tr("Que veux-tu savoir ?"))
                AnalysisPreset.entries.forEach { option ->
                    val selected = option == preset
                    Surface(onClick = { preset = option }, enabled = !busy,
                        color = if (selected) NeonBlue.copy(alpha = 0.12f) else CardBgElevated.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, if (selected) NeonBlue.copy(alpha = 0.4f) else TextWhite.copy(alpha = 0.04f)),
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(option.emoji, fontSize = 16.sp)
                            Text(tr(option.label), color = if (selected) TextWhite else TextGray, fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f).padding(start = 10.dp))
                            if (selected) Icon(Icons.Rounded.CheckCircle, null, tint = NeonBlue, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (preset == AnalysisPreset.Custom) {
                    OutlinedTextField(
                        value = question, onValueChange = { question = it.take(1_000) },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        placeholder = { Text(tr("Ex. : pourquoi mon squat n'avance plus ?"), fontSize = 13.sp) },
                        minLines = 2, maxLines = 5, enabled = !busy, shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonBlue, unfocusedBorderColor = TextWhite.copy(alpha = 0.12f),
                            focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, cursorColor = NeonBlue)
                    )
                }

                SectionTitle(tr("Période"))
                ChipRow(AnalysisPeriod.entries, period, { tr(it.label) }, !busy) { period = it }

                if (assistants.size > 1) {
                    SectionTitle(tr("Envoyer à"))
                    ChipRow(assistants, assistant, { it.label }, !busy) { assistant = it }
                }

                Spacer(Modifier.height(16.dp))
                Surface(color = CardBgElevated.copy(alpha = 0.5f), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Description, null, tint = NeonBlue, modifier = Modifier.size(18.dp))
                            Text(
                                when {
                                    data == null -> tr("Préparation…")
                                    else -> listOf(
                                        trPlural(data.stats.sessions, "%s séance", "%s séances"),
                                        trPlural(data.stats.exercises, "%s exercice", "%s exercices"),
                                        trPlural(data.stats.sets, "%s série", "%s séries"),
                                        trPlural(data.stats.goals, "%s objectif", "%s objectifs")
                                    ).joinToString(" · ") + (document?.let { " · " + sizeLabel(it.toByteArray(Charsets.UTF_8).size) } ?: "")
                                },
                                color = TextWhite, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f).padding(start = 10.dp)
                            )
                        }
                        if (data?.stats?.sets == 0) Text(tr("Aucune série sur cette période : choisis une période plus longue."),
                            color = NeonOrange, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp))
                        Row(Modifier.padding(top = 4.dp)) {
                            TextButton(onClick = { showPreview = true }, enabled = document != null, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text(tr("Voir le contenu"), color = NeonBlue, fontSize = 12.sp)
                            }
                            TextButton(onClick = { showDetails = !showDetails }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text(if (showDetails) tr("Masquer les détails") else tr("Quelles données sont partagées ?"), color = TextGray, fontSize = 12.sp)
                            }
                        }
                        if (showDetails) {
                            Text(tr("Un résumé chiffré (séances, records, volume, objectifs) puis le détail des séries de la période : charges, répétitions, notes et favoris. Sans photos, vidéos ni identifiants de compte.\n\nL'activité Santé Connect appartient à cet appareil, quel que soit le compte Track ouvert. Le fichier est un instantané : refais un export pour actualiser l'analyse."),
                                color = TextGray, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }

                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp), color = NeonBlue, trackColor = CardBgElevated)
                message?.let { Text(it, color = TextWhite, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 14.dp)) }

                Spacer(Modifier.height(20.dp))
                Button(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = DarkBg),
                    enabled = canSend,
                    onClick = { send(current()) }
                ) {
                    Icon(Icons.Rounded.IosShare, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        when {
                            busy -> tr("Préparation…")
                            assistant.brand == null -> tr("Partager le fichier")
                            else -> tr("Envoyer à %s", assistant.label)
                        }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.12f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextWhite),
                    enabled = canSend,
                    onClick = { action {
                        val choice = current()
                        val (ask, text, name) = prepare(choice)
                        pendingSave = ask to text
                        try { save.launch(name) } catch (e: Exception) { pendingSave = null; throw e }
                        rememberAnalysis(context, owner, choice)
                    } }
                ) {
                    Icon(Icons.Rounded.FileDownload, null, tint = TextGray, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Enregistrer le fichier"), fontSize = 13.sp)
                }
                Text(
                    if (assistants.size == 1) tr("Aucune app d'IA détectée : choisis-la dans le menu de partage, ou joins le fichier enregistré avec + dans ton chat.")
                    else tr("La demande est aussi copiée : si elle n'apparaît pas dans le chat, colle-la."),
                    color = TextGray, fontSize = 11.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
                )
            }
        }
    }

    if (showPreview) document?.let { AnalysisPreviewDialog(it) { showPreview = false } }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = TextGray, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, enabled: Boolean, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected, onClick = { onSelect(option) }, enabled = enabled,
                label = { Text(label(option), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                shape = RoundedCornerShape(12.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = NeonBlue.copy(alpha = 0.14f), selectedLabelColor = NeonBlue,
                    containerColor = CardBgElevated.copy(alpha = 0.5f), labelColor = TextGray
                ),
                border = FilterChipDefaults.filterChipBorder(enabled = enabled, selected = option == selected,
                    borderColor = TextWhite.copy(alpha = 0.06f), selectedBorderColor = NeonBlue.copy(alpha = 0.35f))
            )
        }
    }
}

/** Contenu du fichier tel que l'IA le recevra ; les données brutes sont tronquées pour rester fluides. */
@Composable
private fun AnalysisPreviewDialog(document: String, onDismiss: () -> Unit) {
    val shown = remember(document) {
        val cut = document.indexOf("```json").coerceAtLeast(0) + PREVIEW_RAW_CHARS
        if (document.length <= cut) document
        else document.take(cut) + "\n…\n" + tr("(aperçu tronqué : le fichier contient toutes les séries de la période)")
    }
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.85f
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(0.96f).heightIn(max = maxHeight),
            shape = RoundedCornerShape(24.dp), color = CardBg, contentColor = TextWhite
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Contenu du fichier"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, tr("Fermer"), tint = TextWhite) }
                }
                SelectionContainer(Modifier.weight(1f, fill = false)) {
                    Text(shown, color = TextGray, fontSize = 11.sp, lineHeight = 15.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.verticalScroll(rememberScrollState()))
                }
            }
        }
    }
}
