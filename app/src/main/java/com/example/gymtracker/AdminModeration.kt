package com.example.gymtracker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date

// Outil admin : modération de la fonction Amis. Les règles Firestore réservent la lecture des
// signalements, leur statut et les exclusions (social_bans) aux administrateurs.

private const val ADMIN_EMAILS_DOC = "app_config/admins"

/** Un signalement de social_reports. */
internal data class SocialReport(
    val id: String,
    val reporter: String,
    val reported: String,
    val reason: String,
    val at: Long,
    val status: String,
    val pseudo: String,
    val names: List<String>,
)

/** Signalements regroupés par compte signalé, le plus signalé d'abord. */
internal data class ReportedAccount(val uid: String, val reports: List<SocialReport>, val banned: Boolean) {
    val pseudo get() = reports.maxBy { it.at }.pseudo
    val names get() = reports.flatMap { it.names }.distinct()
    val lastAt get() = reports.maxOf { it.at }
}

internal fun parseSocialReport(id: String, data: Map<String, Any?>): SocialReport? {
    val reporter = data["reporter"] as? String ?: return null
    val reported = data["reported"] as? String ?: return null
    return SocialReport(
        id = id,
        reporter = reporter,
        reported = reported,
        reason = data["reason"] as? String ?: "other",
        at = millis(data["at"]),
        status = data["status"] as? String ?: "open",
        pseudo = (data["pseudo"] as? String).orEmpty().take(SOCIAL_PSEUDO_LENGTH),
        names = (data["names"] as? List<*>)?.filterIsInstance<String>()?.map { it.take(SOCIAL_NAME_LENGTH) }.orEmpty(),
    )
}

internal fun groupReports(reports: List<SocialReport>, banned: Set<String>): List<ReportedAccount> =
    reports.groupBy { it.reported }
        .map { (uid, list) -> ReportedAccount(uid, list.sortedByDescending { it.at }, uid in banned) }
        .sortedWith(compareByDescending<ReportedAccount> { it.reports.size }.thenByDescending { it.lastAt })

internal fun reportReasonLabel(key: String): String =
    ReportReason.entries.firstOrNull { it.key == key }?.label?.let { tr(it) } ?: key

/**
 * L'outil admin publiait autrefois les releases avec un jeton GitHub enregistré sur le téléphone.
 * La publication a été retirée de l'app : on efface ce jeton et sa clé de chiffrement.
 */
internal fun forgetAdminGithubToken(context: android.content.Context) {
    runCatching {
        val prefs = context.getSharedPreferences("admin_github_prefs", android.content.Context.MODE_PRIVATE)
        if (prefs.all.isNotEmpty()) prefs.edit().clear().commit()
        context.deleteSharedPreferences("admin_github_prefs")
    }
    runCatching {
        java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("track_admin_github_v1")
    }
}

object AdminAccess {
    /** Vrai seulement si les règles déployées reconnaîtront ce compte comme administrateur. */
    suspend fun isAdminEmail(email: String): Boolean {
        val user = FirebaseAuth.getInstance().currentUser ?: return false
        if (email.isBlank() || user.isAnonymous || !user.isEmailVerified || user.email != email) return false
        val snapshot = Firebase.firestore.document(ADMIN_EMAILS_DOC).get(Source.SERVER).await()
        val emails = (snapshot.get("emails") as? List<*>)?.filterIsInstance<String>().orEmpty()
        return email in emails
    }
}

internal object AdminModeration {
    private val db get() = Firebase.firestore

    /** Signalements ouverts (open) ou déjà traités (reviewed, actioned), avec l'état d'exclusion. */
    suspend fun load(open: Boolean): List<ReportedAccount> {
        val statuses = if (open) listOf("open") else listOf("reviewed", "actioned")
        val reports = db.collection("social_reports").whereIn("status", statuses).limit(300)
            .get(Source.SERVER).await().documents.mapNotNull { d -> d.data?.let { parseSocialReport(d.id, it) } }
        val banned = db.collection("social_bans").get(Source.SERVER).await().documents.map { it.id }.toSet()
        return groupReports(reports, banned)
    }

    /** Classe les signalements sans suite. */
    suspend fun dismiss(account: ReportedAccount) {
        val batch = db.batch()
        account.reports.filter { it.status == "open" }.forEach {
            batch.update(db.document("social_reports/${it.id}"), "status", "reviewed")
        }
        batch.commit().await()
    }

    /**
     * Exclut le compte de la fonction Amis : il ne peut plus envoyer ni accepter de demande,
     * publier ou lire des records ; ses records publiés sont retirés tout de suite.
     */
    suspend fun ban(account: ReportedAccount, reason: String) {
        val admin = FirebaseAuth.getInstance().currentUser?.uid ?: error(tr("Connecte-toi d'abord."))
        val batch = db.batch()
        batch.set(db.document("social_bans/${account.uid}"),
            mapOf("at" to FieldValue.serverTimestamp(), "reason" to reason, "by" to admin))
        batch.delete(db.document("pr_shares/${account.uid}"))
        account.reports.filter { it.status == "open" }.forEach {
            batch.update(db.document("social_reports/${it.id}"), "status", "actioned")
        }
        batch.commit().await()
    }

    suspend fun unban(account: ReportedAccount) {
        db.document("social_bans/${account.uid}").delete().await()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminModerationScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showOpen by remember { mutableStateOf(true) }
    var accounts by remember { mutableStateOf<List<ReportedAccount>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var banning by remember { mutableStateOf<ReportedAccount?>(null) }

    LaunchedEffect(showOpen, reload) {
        accounts = null
        error = null
        runCatchingCancellable { AdminModeration.load(showOpen) }
            .onSuccess { accounts = it }
            .onFailure { error = tr("Chargement impossible : %s", it.localizedMessage ?: tr("erreur inconnue")) }
    }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            runCatchingCancellable { block() }
                .onSuccess { reload++ }
                .onFailure { error = tr("Action refusée : %s", it.localizedMessage ?: tr("erreur inconnue")) }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Retour"), tint = TextWhite) }
            Text(tr("Modération Amis"), color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            IconButton(onClick = { reload++ }, enabled = !busy) { Icon(Icons.Rounded.Refresh, tr("Actualiser"), tint = TextGray) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
            FilterChip(selected = showOpen, onClick = { showOpen = true }, label = { Text(tr("À traiter")) })
            FilterChip(selected = !showOpen, onClick = { showOpen = false }, label = { Text(tr("Traités")) })
        }
        error?.let { Text(it, color = NeonRed, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp)) }
        when (val list = accounts) {
            null -> if (error == null) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = NeonPurple)
            }
            else -> if (list.isEmpty()) {
                Text(if (showOpen) tr("Aucun signalement à traiter.") else tr("Aucun signalement traité."),
                    color = TextGray, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp))
            } else LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                items(list, key = { it.uid }) { account ->
                    ReportedAccountCard(
                        account = account,
                        pseudo = SocialModeration.displayName(context, account.pseudo, SOCIAL_PSEUDO_LENGTH),
                        names = account.names.take(30).map { SocialModeration.displayName(context, it, SOCIAL_NAME_LENGTH) },
                        open = showOpen,
                        busy = busy,
                        onDismiss = { run { AdminModeration.dismiss(account) } },
                        onBan = { banning = account },
                        onUnban = { run { AdminModeration.unban(account) } },
                    )
                }
            }
        }
    }

    banning?.let { account ->
        AlertDialog(
            onDismissRequest = { banning = null },
            containerColor = CardBgElevated,
            title = { Text(tr("Exclure ce compte ?"), color = TextWhite) },
            text = {
                Text(tr("Il ne pourra plus envoyer ni accepter de demande, ni partager ou voir des records. Ses records publiés sont retirés. Tu pourras le réintégrer plus tard."),
                    color = TextGray)
            },
            confirmButton = {
                TextButton(onClick = {
                    banning = null
                    val reason = account.reports.groupingBy { it.reason }.eachCount().maxBy { it.value }.key
                    run { AdminModeration.ban(account, reason) }
                }) { Text(tr("Exclure"), color = NeonRed) }
            },
            dismissButton = { TextButton(onClick = { banning = null }) { Text(tr("Annuler"), color = TextGray) } },
        )
    }
}

@Composable
private fun ReportedAccountCard(
    account: ReportedAccount,
    pseudo: String,
    names: List<String>,
    open: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onBan: () -> Unit,
    onUnban: () -> Unit,
) {
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault()) }
    Surface(color = CardBgElevated, shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, if (account.banned) NeonRed.copy(alpha = 0.4f) else TextWhite.copy(alpha = 0.06f))) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(pseudo.ifBlank { tr("Sans pseudo") }, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    modifier = Modifier.weight(1f))
                if (account.banned) Badge(tr("Exclu"), NeonRed)
                Badge(tr("%s signalement(s)", account.reports.size), NeonOrange)
            }
            Text(account.uid, color = TextDarkGray, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            account.reports.forEach { report ->
                Text("${reportReasonLabel(report.reason)} · ${dateFormat.format(Date(report.at))}",
                    color = TextGray, fontSize = 13.sp)
            }
            if (names.isNotEmpty()) {
                Text(tr("Noms d'exercices publiés"), color = TextWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(names.joinToString(" · "), color = TextGray, fontSize = 12.sp, lineHeight = 17.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (open) OutlinedButton(onClick = onDismiss, enabled = !busy, border = BorderStroke(1.dp, TextDarkGray)) {
                    Text(tr("Classer sans suite"), color = TextGray)
                }
                if (account.banned) OutlinedButton(onClick = onUnban, enabled = !busy, border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.5f))) {
                    Text(tr("Réintégrer"), color = NeonGreen)
                } else Button(onClick = onBan, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = NeonRed)) {
                    Text(tr("Exclure"), color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun Badge(label: String, color: Color) {
    Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
}
