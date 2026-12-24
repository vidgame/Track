package com.example.gymtracker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

private fun setsLabel(count: Int) = trPlural(count, "%s série", "%s séries")

private fun DataSummary.label(): String = listOfNotNull(
    trPlural(exercises, "%s exercice", "%s exercices"),
    setsLabel(records),
    trPlural(goals, "%s objectif", "%s objectifs").takeIf { goals > 0 }
).joinToString(" · ") { it.replace(' ', '\u00A0') } // Le nombre reste avec son mot.

/**
 * Le téléphone et le cloud diffèrent et ne peuvent pas être fusionnés. L'utilisateur compare les deux versions,
 * choisit celle à garder, puis confirme : un seul appui ne remplace jamais rien.
 */
@Composable
internal fun SyncConflictDialog(
    revision: String, message: String?, contents: SyncConflictContents?,
    onKeepPhone: () -> Unit, onKeepCloud: () -> Unit, onLater: () -> Unit
) {
    var keepPhone by rememberSaveable(revision) { mutableStateOf<Boolean?>(null) }
    when (keepPhone) {
        null -> AlertDialog(
            onDismissRequest = onLater,
            containerColor = CardBg,
            title = { Text(tr("Quelle version garder ?"), color = TextWhite) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(message ?: tr("Le téléphone et le cloud contiennent des données différentes. Choisis la version à conserver."), color = TextGray)
                    VersionCard(tr("CE TÉLÉPHONE"), contents?.phone, "keep-phone") { keepPhone = true }
                    VersionCard(tr("CLOUD"), contents?.cloud, "keep-cloud") { keepPhone = false }
                }
            },
            confirmButton = { TextButton(onClick = onLater) { Text(tr("Plus tard"), color = TextGray) } }
        )
        true -> ReplaceConfirmation(
            title = tr("Remplacer le cloud ?"),
            text = (contents?.let {
                tr("Contenu actuel du cloud : %s. Il sera remplacé par celui de ce téléphone : %s.", it.cloud.label(), it.phone.label())
            } ?: tr("Les données du cloud seront remplacées par celles de ce téléphone.")) + "\n\n" +
                tr("Tes autres appareils recevront aussi cette version. Une copie du cloud actuel sera gardée sur ce téléphone : tu pourras la récupérer dans Profil > Paramètres."),
            action = tr("Remplacer le cloud"), onConfirm = onKeepPhone, onCancel = { keepPhone = null }
        )
        false -> ReplaceConfirmation(
            title = tr("Remplacer les données du téléphone ?"),
            text = (contents?.let {
                tr("Contenu actuel de ce téléphone : %s. Il sera remplacé par celui du cloud : %s.", it.phone.label(), it.cloud.label())
            } ?: tr("Les données de ce téléphone seront remplacées par celles du cloud.")) + "\n\n" +
                tr("Une copie des données actuelles sera gardée sur ce téléphone : tu pourras la récupérer dans Profil > Paramètres."),
            action = tr("Remplacer le téléphone"), onConfirm = onKeepCloud, onCancel = { keepPhone = null }
        )
    }
}

@Composable
private fun VersionCard(title: String, summary: DataSummary?, tag: String, onKeep: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardBgElevated).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(title, color = TextGray, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold)
        summary?.let {
            Text(it.label(), color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            it.lastRecordAt?.let { at ->
                Text(tr("Dernière série : %s", DateFormat.getDateInstance(DateFormat.LONG, uiLocale()).format(Date(at))), color = TextGray, fontSize = 13.sp)
            }
        }
        OutlinedButton(onClick = onKeep, modifier = Modifier.align(Alignment.End).testTag(tag)) { Text(tr("Garder celle-ci"), color = NeonBlue) }
    }
}

@Composable
private fun ReplaceConfirmation(title: String, text: String, action: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = CardBg,
        icon = { Icon(Icons.Rounded.Warning, null, tint = NeonOrange) },
        title = { Text(title, color = TextWhite) },
        text = { Text(text, color = TextGray, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            Button(onClick = onConfirm, modifier = Modifier.testTag("confirm-replace"),
                colors = ButtonDefaults.buttonColors(containerColor = NeonOrange, contentColor = DarkBg)) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(tr("Annuler"), color = TextGray) } }
    )
}

/** Copies gardées avant un remplacement. Récupérer l'une d'elles demande aussi une confirmation. */
@Composable
internal fun RestoreCopiesDialog(copies: List<RestoreCopy>, onRestore: (Long) -> Unit, onDismiss: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    val chosen = copies.firstOrNull { it.at == selected }
    fun date(at: Long) = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, uiLocale()).format(Date(at))
    if (chosen != null) {
        ReplaceConfirmation(
            title = tr("Récupérer cette copie ?"),
            text = tr("Les données de ce téléphone seront remplacées par la copie du %s : %s. Le cloud et tes autres appareils suivront à la prochaine synchronisation.", date(chosen.at), chosen.contents.label()) +
                "\n\n" + tr("Les données actuelles seront copiées avant : tu pourras revenir en arrière."),
            action = tr("Récupérer"), onConfirm = { onRestore(chosen.at) }, onCancel = { selected = null }
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text(tr("Anciennes copies"), color = TextWhite) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                copies.forEachIndexed { index, copy ->
                    if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = TextDarkGray)
                    Text(date(copy.at), color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(when (copy.origin) {
                        RestoreCopyOrigin.CLOUD -> tr("Cloud remplacé par le téléphone")
                        RestoreCopyOrigin.PHONE -> tr("Téléphone, avant un remplacement")
                        RestoreCopyOrigin.AUTOMATIC -> tr("Téléphone, avant une synchronisation")
                    }, color = TextGray, fontSize = 13.sp)
                    Text(copy.contents.label(), color = TextGray, fontSize = 13.sp)
                    TextButton(onClick = { selected = copy.at }, modifier = Modifier.align(Alignment.End)) { Text(tr("Récupérer"), color = NeonOrange) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Fermer"), color = TextGray) } }
    )
}
