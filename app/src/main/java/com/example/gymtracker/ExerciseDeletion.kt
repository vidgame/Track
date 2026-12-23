package com.example.gymtracker

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Normalizer
import java.util.Locale

/*
 * Supprimer un exercice supprime toutes ses séries, sur tous les appareils synchronisés : la fenêtre
 * dit combien, et un long historique demande de taper le nom. Mêmes règles sur le site
 * (web/src/domain/deletion.ts).
 */

/** Au-delà de ce nombre de séries, il faut taper le nom de l'exercice. */
internal const val MAX_SETS_WITHOUT_NAME = 30

internal fun needsNameToDelete(sets: Int): Boolean = sets > MAX_SETS_WITHOUT_NAME

/** Ce qui va être perdu : « Squat : 214 séries seront supprimées définitivement. » */
internal fun deletionLoss(name: String, sets: Int): String = tr(
    "%s : %s",
    name,
    if (sets == 0) tr("aucune série enregistrée, aucun historique ne sera perdu.")
    else trPlural(sets, "%s série sera supprimée définitivement.", "%s séries seront supprimées définitivement.")
)

private val accents = Regex("\\p{M}+")
private val curlyApostrophes = Regex("[’‘]")
private val spaces = Regex("[\\s\\u00A0]+")

/** La casse, les accents, les espaces en trop et l'apostrophe courbe des claviers ne comptent pas. */
private fun comparableName(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
    .replace(accents, "").replace(curlyApostrophes, "'").replace(spaces, " ").trim().lowercase(Locale.ROOT)

internal fun isTypedName(typed: String, name: String): Boolean = comparableName(typed) == comparableName(name)

@Composable
internal fun DeleteExerciseDialog(name: String, sets: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    if (!needsNameToDelete(sets)) {
        DeleteConfirmationDialog(tr("Supprimer l'exercice ?"), deletionLoss(name, sets), onConfirm, onDismiss)
        return
    }
    var typed by rememberSaveable { mutableStateOf("") }
    val matches = isTypedName(typed, name)
    val shape = RoundedCornerShape(28.dp)
    // Pas une AlertDialog : son bouton resterait caché derrière le clavier.
    KeyboardAwareDialog(onDismissRequest = onDismiss) { compact ->
        Box(modifier = Modifier.fillMaxWidth().clip(shape).background(Brush.verticalGradient(listOf(CardBgElevated, CardBg))).border(1.dp, Color.White.copy(alpha = 0.1f), shape)) {
            Column(modifier = if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
                Column(modifier = (if (compact) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())).padding(start = 24.dp, top = 24.dp, end = 24.dp)) {
                    Text(tr("Supprimer l'exercice ?"), color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(deletionLoss(name, sets), color = TextGray)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(tr("Pour confirmer, tape le nom de l’exercice."), color = TextWhite, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        label = { Text(tr("Nom de l’exercice")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (matches) onConfirm() else defaultKeyboardAction(ImeAction.Done) }),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = DarkBg, unfocusedContainerColor = DarkBg, focusedContainerColor = DarkBg, focusedLabelColor = NeonBlue, unfocusedLabelColor = TextGray)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(tr("Annuler"), color = TextGray) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = onConfirm, enabled = matches, colors = ButtonDefaults.buttonColors(containerColor = NeonRed, disabledContainerColor = NeonRed.copy(alpha = 0.25f))) {
                        Text(tr("Supprimer"), color = if (matches) TextWhite else TextGray)
                    }
                }
            }
        }
    }
}
