package com.example.gymtracker

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun TrackAnalysisDialog(vm: GymViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = vm.mediaAccountOwner
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var showDetails by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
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
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val data = pendingExport
        pendingExport = null
        if (uri != null && data != null) action {
            check(vm.mediaAccountOwner == owner) { tr("Le compte a changé. Recommence l'export.") }
            withContext(Dispatchers.IO) {
                val output = context.contentResolver.openOutputStream(uri) ?: error(tr("Fichier inaccessible."))
                output.bufferedWriter(Charsets.UTF_8).use { it.write(data) }
            }
            message = tr("Fichier enregistré. Joins-le à ton message dans ChatGPT.")
        }
    }
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.85f
    Dialog(onDismissRequest = { if (!busy) onBack() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(0.94f).heightIn(max = maxHeight),
            shape = RoundedCornerShape(30.dp),
            border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.08f)),
            color = CardBg,
            contentColor = TextWhite
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconButton(onClick = onBack, enabled = !busy,
                        modifier = Modifier.size(44.dp).background(CardBgElevated, CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Retour au profil"), tint = TextWhite, modifier = Modifier.size(20.dp))
                    }
                    Text(tr("Analyse avec ChatGPT"), color = TextWhite, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(28.dp))
                Box(Modifier.size(52.dp).background(NeonBlue.copy(alpha = 0.12f), RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Analytics, null, tint = NeonBlue, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.height(18.dp))
                Text(tr("Analyse ta progression"), color = TextWhite, fontSize = 25.sp,
                    lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(tr("Partage ton historique pour analyser tes entraînements et ton évolution vers tes objectifs."),
                    color = TextGray, fontSize = 13.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(22.dp))
                Surface(onClick = { showDetails = !showDetails }, color = CardBgElevated.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, null, tint = NeonBlue, modifier = Modifier.size(18.dp))
                        Text(tr("Quelles données sont partagées ?"), color = TextWhite, fontSize = 12.sp,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                        Icon(if (showDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            if (showDetails) tr("Masquer les détails") else tr("Afficher les détails"), tint = TextGray, modifier = Modifier.size(18.dp))
                    }
                }
                if (showDetails) {
                    Text(tr("Exercices, séries, notes, objectifs, favoris, poids du corps et activité disponible. Sans photos, vidéos ni identifiants de compte.\n\nL'activité Santé Connect appartient à cet appareil, quel que soit le compte Track ouvert. Le fichier reflète les données de ce téléphone. Refais un export pour actualiser l'analyse."),
                        color = TextGray, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 12.dp))
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp), color = NeonBlue, trackColor = CardBgElevated)
                message?.let { Text(it, color = TextWhite, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp)) }
                Spacer(Modifier.height(24.dp))
                Button(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlue, contentColor = DarkBg),
                    enabled = !busy && pendingExport == null,
                    onClick = { action {
                        val data = vm.analysisExport()
                        val file = withContext(Dispatchers.IO) {
                            val directory = File(context.cacheDir, "analysis-exports").apply { mkdirs() }
                            File.createTempFile("track-", ".txt", directory).apply { writeText(data, Charsets.UTF_8) }
                        }
                        check(vm.mediaAccountOwner == owner) { tr("Le compte a changé. Recommence l'export.") }
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_TEXT, tr("Analyse mes entraînements Track à partir du fichier joint : progression par exercice, régularité et évolution vers mes objectifs. Distingue les séries des séances et précise les limites des données."))
                            clipData = ClipData.newRawUri(tr("Données Track"), uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, tr("Partager les données Track")))
                    } }
                ) {
                    Icon(Icons.Rounded.IosShare, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(if (busy) tr("Préparation…") else tr("Partager avec ChatGPT"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.12f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextWhite),
                    enabled = !busy && pendingExport == null,
                    onClick = { action {
                        pendingExport = vm.analysisExport()
                        try { save.launch(tr("track-entrainements.txt")) }
                        catch (e: Exception) { pendingExport = null; throw e }
                    } }
                ) {
                    Icon(Icons.Rounded.FileDownload, null, tint = TextGray, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Enregistrer le fichier"), fontSize = 13.sp)
                }
                Text(tr("Choisis ChatGPT dans le menu de partage, ou joins le fichier enregistré avec + dans ton chat."),
                    color = TextGray, fontSize = 11.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            }
        }
    }
}
