package com.example.gymtracker

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Explique dans l'app les deux calculs de Track (voir docs/estimation-1rm.md) :
 * la performance des records et le 1RM estimé du score de progression et de l'analyse PC.
 */
@Composable
internal fun EstimationMethodsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text(tr("Comment Track calcule"), color = TextWhite, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MethodSection(
                    tr("Performance (records, médailles, objectifs)"),
                    tr("Formule d'Epley : charge × (1 + répétitions ÷ 30), quel que soit le nombre de répétitions. Ainsi, un exercice fait uniquement en séries longues a quand même un record. En mode pro, le RIR ou le RPE noté s'ajoute aux répétitions faites (4 au plus, sans dépasser 12 au total) : 100 kg × 5 à RIR 2 compte comme 100 kg × 7.")
                )
                MethodSection(
                    tr("1RM estimé (score de progression, analyse PC)"),
                    tr("Même formule, mais seulement de 1 à 12 répétitions : au-delà, l'estimation est trop imprécise. Un record de 15 répétitions ou plus n'entre donc pas dans le score de progression. En mode pro, le RIR ou le RPE compte de la même façon.")
                )
                MethodSection(
                    tr("Exercices au poids du corps"),
                    tr("Charge = poids du corps enregistré dans la série + lest. Sans poids du corps enregistré, la performance ne compte que le lest et la série n'a pas de 1RM estimé. Renseigne ton poids dans le profil pour que tes séries soient comparables.")
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Fermer"), color = NeonPurple) } }
    )
}

@Composable
private fun MethodSection(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(body, color = TextGray, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
