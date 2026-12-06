package com.example.gymtracker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDate get() = DateTimeFormatter.ofPattern("dd/MM", uiLocale())
private val longDate get() = DateTimeFormatter.ofPattern("d MMMM yyyy", uiLocale())

internal fun LocalDate.legalShortDate(): String = format(shortDate)
internal fun LocalDate.legalLongDate(): String = format(longDate)

@Composable
private fun LegalLinks(onError: (String) -> Unit) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Conditions d’utilisation", color = NeonBlue, fontSize = 12.sp, textDecoration = TextDecoration.Underline,
            modifier = Modifier.clickableLink { openTrackWebPage(context, TRACK_TERMS_URL, onError) })
        Text("Confidentialité", color = NeonBlue, fontSize = 12.sp, textDecoration = TextDecoration.Underline,
            modifier = Modifier.clickableLink { openTrackWebPage(context, TRACK_PRIVACY_URL, onError) })
    }
}

private fun Modifier.clickableLink(onClick: () -> Unit): Modifier =
    clickable(onClick = onClick).padding(vertical = 8.dp)

/** Bandeau non bloquant : nouvelles conditions à venir (ou en vigueur mais non confirmées hors ligne). */
@Composable
internal fun LegalNoticeBanner(
    notice: LegalStatus.Notice,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var error by remember { mutableStateOf<String?>(null) }
    val effective = notice.published.effectiveAt
    val title = when {
        effective == null || notice.inForce -> "Nouvelles conditions d’utilisation en vigueur"
        else -> "Nouvelles conditions le ${effective.legalShortDate()}"
    }
    Surface(
        color = CardBgElevated, shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.35f)), modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Gavel, null, tint = NeonBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(title, color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Masquer", tint = TextGray, modifier = Modifier.size(18.dp)) }
            }
            Text(
                when {
                    effective != null && !notice.inForce ->
                        "Version ${notice.published.terms}. Tu peux les lire et les accepter dès maintenant ; " +
                            "elles te seront demandées le ${effective.legalLongDate()}."
                    // En vigueur mais non confirmé en ligne (hors ligne) : l'accord est déjà attendu.
                    effective != null -> "Version ${notice.published.terms}, en vigueur depuis le ${effective.legalLongDate()}. Lis-les et accepte-les."
                    else -> "Version ${notice.published.terms}. Lis-les et accepte-les."
                },
                color = TextGray, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(end = 10.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                LegalLinks { error = it }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onAccept) { Text("J’accepte", color = NeonBlue, fontWeight = FontWeight.Bold) }
            }
            error?.let { Text(it, color = NeonRed, fontSize = 11.sp) }
        }
    }
}

/** Rappel après un refus : l'utilisateur garde l'accès à ses données pour les exporter ou supprimer son compte. */
@Composable
internal fun LegalRefusedBanner(isRealAccount: Boolean, onReview: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = CardBgElevated, shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.45f)), modifier = modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (isRealAccount) "Conditions refusées : exporte tes données puis supprime ton compte (Profil)."
                else "Conditions refusées : tes données restent sur ce téléphone.",
                color = TextWhite, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onReview) { Text("Revoir", color = NeonOrange, fontWeight = FontWeight.Bold) }
        }
    }
}

/** Écran bloquant : les nouvelles conditions sont en vigueur et n'ont pas encore été acceptées. */
@Composable
internal fun LegalAcceptanceScreen(
    published: PublishedLegalVersion,
    isRealAccount: Boolean,
    accepting: Boolean,
    onAccept: () -> Unit,
    onRefuse: () -> Unit
) {
    var error by remember { mutableStateOf<String?>(null) }
    var confirmRefusal by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(DarkBg, Color(0xFF0F172A))))) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).systemBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(Icons.Rounded.Gavel, null, tint = NeonBlue, modifier = Modifier.size(36.dp))
            Text("Nos conditions ont changé", color = TextWhite, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                buildString {
                    append("Conditions d’utilisation v${published.terms}, politique de confidentialité v${published.privacy}")
                    published.effectiveAt?.let { append(", en vigueur depuis le ${it.legalLongDate()}") }
                    append(". Pour continuer à utiliser Track, lis-les et accepte-les.")
                },
                color = TextGray, fontSize = 14.sp, lineHeight = 20.sp
            )
            if (published.summary.isNotEmpty()) {
                Surface(color = CardBg, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Ce qui change", color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        published.summary.forEach { item ->
                            Row {
                                Text("•", color = NeonBlue, fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp))
                                Text(item, color = TextGray, fontSize = 13.sp, lineHeight = 19.sp)
                            }
                        }
                    }
                }
            }
            LegalLinks { error = it }
            error?.let { Text(it, color = NeonRed, fontSize = 12.sp) }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onAccept, enabled = !accepting,
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue),
                shape = RoundedCornerShape(18.dp)
            ) {
                if (accepting) CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(22.dp))
                else Text("J’accepte", color = Color.Black, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { confirmRefusal = true }, enabled = !accepting,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
            ) { Text("Refuser", color = TextGray) }
        }
    }
    if (confirmRefusal) {
        AlertDialog(
            onDismissRequest = { confirmRefusal = false },
            title = { Text("Refuser les nouvelles conditions") },
            text = {
                Text(
                    if (isRealAccount) {
                        "Sans ton accord, tu ne peux plus utiliser Track avec ce compte. Tu gardes l’accès à tes données " +
                            "le temps de les exporter (Profil → Paramètres → Exporter mes données), puis de supprimer ton " +
                            "compte (Profil → Supprimer mon compte). Tu peux aussi revenir sur ta décision et accepter."
                    } else {
                        "Sans ton accord, tu ne peux plus utiliser Track. Tes données restent sur ce téléphone : tu peux " +
                            "encore les consulter, puis désinstaller l’application pour les effacer. Tu peux aussi revenir " +
                            "sur ta décision et accepter."
                    },
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmRefusal = false; onRefuse() }) { Text("Accéder à mes données") }
            },
            dismissButton = { TextButton(onClick = { confirmRefusal = false }) { Text("Revenir") } }
        )
    }
}
