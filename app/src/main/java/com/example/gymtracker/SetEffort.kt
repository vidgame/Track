package com.example.gymtracker

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit

/**
 * Effort d'une série en mode pro : RIR (répétitions en réserve) ou RPE (effort perçu),
 * jamais les deux. RPE 10 = aucune répétition en réserve, donc RIR = 10 − RPE.
 */
internal enum class EffortScale { RIR, RPE }

internal const val MAX_RIR = 10
internal const val MIN_RPE = 1f
internal const val MAX_RPE = 10f

/** RPE de 1 à 10 par pas de 0,5 (8 ; 8,5 ; 9…). */
internal fun isValidRpe(value: Float): Boolean =
    value.isFinite() && value in MIN_RPE..MAX_RPE && (value * 2f) % 1f == 0f

internal fun parseRpe(input: String): Float? =
    input.trim().replace(',', '.').toFloatOrNull()?.takeIf(::isValidRpe)

/** RPE sans décimale inutile : « 8 », « 8.5 » (« 8,5 » en français). */
internal fun formatRpe(value: Float): String =
    if (value % 1f == 0f) value.toInt().toString()
    else String.format(uiLocale(), "%.1f", value)

/** Libellé court de l'effort enregistré (« RIR 2 », « RPE 8,5 »), null sans saisie. */
internal fun Record.effortLabel(): String? = when {
    rir != null -> tr("RIR %s", rir)
    rpe != null -> tr("RPE %s", formatRpe(rpe))
    else -> null
}

/**
 * Préférences locales (jamais synchronisées) : mode pro et échelle choisie.
 * Retenues pour ne pas les rechoisir à chaque série.
 */
internal object EffortPreferences {
    private const val PRO_MODE = "set_effort_pro_mode"
    private const val SCALE = "set_effort_scale"

    fun proMode(context: Context): Boolean = context.appPrefs().getBoolean(PRO_MODE, false)
    fun setProMode(context: Context, enabled: Boolean) = context.appPrefs().edit { putBoolean(PRO_MODE, enabled) }

    fun scale(context: Context): EffortScale =
        context.appPrefs().getString(SCALE, null)?.let { saved -> EffortScale.entries.firstOrNull { it.name == saved } }
            ?: EffortScale.RIR
    fun setScale(context: Context, scale: EffortScale) = context.appPrefs().edit { putString(SCALE, scale.name) }
}

/** RIR ou RPE saisi pour une série (les deux null : rien de noté). */
internal data class SetEffort(val rir: Int? = null, val rpe: Float? = null)

/** Valeur saisie en mode pro : vide = rien de noté ; null = saisie invalide. */
internal fun parseSetEffort(scale: EffortScale, input: String): SetEffort? {
    val text = input.trim()
    if (text.isEmpty()) return SetEffort()
    return when (scale) {
        EffortScale.RIR -> text.toIntOrNull()?.takeIf { it in 0..MAX_RIR }?.let { SetEffort(rir = it) }
        EffortScale.RPE -> parseRpe(text)?.let { SetEffort(rpe = it) }
    }
}

/** Interrupteur « Mode pro » (avec ⓘ) puis, s'il est actif, le choix RIR / RPE et sa valeur. */
@Composable
internal fun SetEffortSection(
    proMode: Boolean,
    onProModeChange: (Boolean) -> Unit,
    scale: EffortScale,
    onScaleChange: (EffortScale) -> Unit,
    input: String,
    onInputChange: (String) -> Unit,
    isError: Boolean,
    onShowInfo: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Mode pro"), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            IconButton(onClick = onShowInfo, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Info, tr("À propos du RIR et du RPE"), tint = TextGray, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.weight(1f))
            Switch(
                checked = proMode,
                onCheckedChange = onProModeChange,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = NeonBlue, uncheckedThumbColor = TextGray, uncheckedTrackColor = DarkBg)
            )
        }
        if (!proMode) return@Column
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EffortScale.entries.forEach { option ->
                FilterChip(
                    selected = scale == option,
                    onClick = { onScaleChange(option) },
                    label = { Text(option.name, fontWeight = FontWeight.Bold) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = DarkBg, labelColor = TextGray,
                        selectedContainerColor = NeonBlue.copy(alpha = 0.18f), selectedLabelColor = NeonBlue
                    )
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        val isRir = scale == EffortScale.RIR
        OutlinedTextField(
            value = input,
            onValueChange = { raw ->
                onInputChange(
                    if (isRir) raw.filter(Char::isDigit).take(2)
                    else raw.filter { it.isDigit() || it == ',' || it == '.' }.take(4)
                )
            },
            label = { Text(if (isRir) tr("RIR (facultatif)") else tr("RPE (facultatif)")) },
            supportingText = {
                Text(
                    when {
                        isError && isRir -> tr("Le RIR doit être un nombre entier entre 0 et 10.")
                        isError -> tr("Le RPE doit être entre 1 et 10, par pas de 0,5.")
                        isRir -> tr("Répétitions encore possibles avant l'échec. Laisse vide si tu ne le notes pas.")
                        else -> tr("Effort ressenti sur 10, demi-points acceptés (9,5). 10 = échec. Laisse vide si tu ne le notes pas.")
                    },
                    color = if (isError) NeonRed else TextGray
                )
            },
            isError = isError,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = if (isRir) KeyboardType.Number else KeyboardType.Decimal),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = DarkBg, unfocusedContainerColor = DarkBg, focusedContainerColor = DarkBg, focusedLabelColor = NeonBlue, unfocusedLabelColor = TextGray)
        )
    }
}

/** Explications du RIR / RPE et mise en garde, derrière l'icône ⓘ du mode pro. */
@Composable
internal fun SetEffortInfoDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text(tr("Mode pro : RIR et RPE"), color = TextWhite, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    tr("Note l'effort de ta série avec l'une des deux échelles :\n• RIR : répétitions que tu aurais encore pu faire (RIR 2 = il en restait 2).\n• RPE : effort ressenti sur 10 (RPE 10 = plus aucune répétition possible, RPE 8 = il en restait 2)."),
                    color = TextGray, fontSize = 14.sp, lineHeight = 19.sp
                )
                Text(
                    tr("Ta marge est ajoutée aux répétitions faites pour la performance et le 1RM estimé : 100 kg × 5 à RIR 2 compte comme 100 kg × 7. Au-delà de 4 répétitions en réserve (RPE inférieur à 6), seules 4 sont comptées."),
                    color = TextGray, fontSize = 14.sp, lineHeight = 19.sp
                )
                Text(
                    tr("⚠️ Évaluer sa marge est difficile : on se trompe facilement d'une ou deux répétitions, surtout loin de l'échec, et une mauvaise estimation fausse tes records et ton 1RM estimé. Ce mode est fait pour les pratiquants expérimentés qui connaissent bien leurs limites. Si tu débutes, reste en mode normal."),
                    color = TextWhite, fontSize = 14.sp, lineHeight = 19.sp
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Compris"), color = NeonBlue) } }
    )
}
