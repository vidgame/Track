package com.example.gymtracker

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class DataExportAction(
    val busy: Boolean, val launch: () -> Unit, val message: String?, val dismissMessage: () -> Unit
)
private data class PendingDataExport(val owner: String, val json: String)

/** Keeps the document picker independent from the ChatGPT sharing flow. */
@Composable
internal fun rememberDataExportAction(vm: GymViewModel): DataExportAction {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PendingDataExport?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val snapshot = pending
        pending = null
        if (uri != null && snapshot != null) {
            busy = true
            scope.launch {
                try {
                    check(vm.mediaAccountOwner == snapshot.owner) { tr("Le compte a changé. Recommence l’export.") }
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri) ?: error(tr("Fichier inaccessible."))
                        output.bufferedWriter(Charsets.UTF_8).use { it.write(snapshot.json) }
                    }
                    message = tr("Tes données ont été enregistrées dans le fichier JSON.")
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { message = e.localizedMessage ?: tr("Impossible d’enregistrer le fichier. Réessaie.") }
                finally { busy = false }
            }
        } else if (uri != null) {
            message = tr("L’export a été interrompu. Recommence l’enregistrement du fichier.")
        }
    }
    return DataExportAction(busy = busy || pending != null, message = message, dismissMessage = { message = null }, launch = {
        if (!busy && pending == null) {
            busy = true
            scope.launch {
                try {
                    val owner = vm.mediaAccountOwner
                    val json = withContext(Dispatchers.IO) { vm.dataExport() }
                    check(vm.mediaAccountOwner == owner) { tr("Le compte a changé. Recommence l’export.") }
                    pending = PendingDataExport(owner, json)
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
                    save.launch(tr("track-donnees-%s.json", date))
                } catch (e: CancellationException) { pending = null; throw e }
                catch (e: Exception) {
                    pending = null
                    message = e.localizedMessage ?: tr("Impossible de préparer l’export. Réessaie.")
                } finally { busy = false }
            }
        }
    })
}

@Composable
internal fun DataExportFeedback(action: DataExportAction) {
    action.message?.let { text ->
        AlertDialog(
            onDismissRequest = action.dismissMessage,
            title = { Text(tr("Export des données"), color = TextWhite) },
            text = { Text(text, color = TextGray) },
            containerColor = CardBg,
            confirmButton = { TextButton(onClick = action.dismissMessage) { Text("OK", color = NeonBlue) } }
        )
    }
}
