package com.example.gymtracker

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.launch

// Onglet « Amis » de l'écran Records : code ami, demandes, liste d'amis et records des amis.
// Aucun champ de texte libre n'est envoyé à qui que ce soit (seul le code ami est saisi).

@Composable
internal fun FriendsTab(vm: GymViewModel) {
    val friends = vm.friends
    val uid by friends.uid.collectAsState()
    val profile by friends.profile.collectAsState()
    val loaded by friends.loaded.collectAsState()
    val busy by friends.busy.collectAsState()
    val banned by friends.banned.collectAsState()
    val message by friends.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val googleSignIn = rememberGoogleAccountSignIn()
    val signInScope = rememberCoroutineScope()
    var viewing by remember { mutableStateOf<SocialPerson?>(null) }
    var reporting by remember { mutableStateOf<SocialPerson?>(null) }
    var removing by remember { mutableStateOf<SocialPerson?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    var confirmNewCode by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); friends.consumeMessage() }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            uid == null -> FriendsMessage(Icons.Rounded.Lock, tr("Connecte-toi avec Google"),
                tr("La fonction Amis a besoin d'un compte Google. En mode invité, tes données restent sur ce téléphone."),
                actionLabel = tr("Se connecter"),
                onAction = {
                    // Même connexion que le bouton « Se connecter » du profil (les données invité sont gardées).
                    signInScope.launch {
                        when (val outcome = googleSignIn.signIn()) {
                            is GoogleSignInOutcome.SignedIn -> vm.loginUser(LoginRequest.Google(outcome.idToken, outcome.email))
                            GoogleSignInOutcome.Cancelled -> Unit
                            is GoogleSignInOutcome.Failed -> snackbar.showSnackbar(outcome.message)
                        }
                    }
                })
            banned -> FriendsMessage(Icons.Rounded.Block, tr("Fonction Amis indisponible"),
                tr("Ce compte a été exclu de la fonction Amis après des signalements. Tes séances et tes records ne sont pas touchés."))
            !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = NeonPurple) }
            profile == null -> FriendsIntro(busy, onEnable = friends::enable)
            else -> FriendsContent(
                profile = profile!!,
                busy = busy,
                onCopy = { code -> copyFriendCode(context, code) },
                onShareCode = { code -> shareFriendCode(context, code) },
                onNewCode = { confirmNewCode = true },
                onSharing = friends::setSharing,
                onAdd = { showAdd = true },
                onAccept = { friends.respond(it, true) },
                onDecline = { friends.respond(it, false) },
                onCancel = friends::remove,
                onOpen = { viewing = it },
                onReport = { reporting = it },
                onDisable = { confirmDisable = true },
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp)) { data ->
            Snackbar(snackbarData = data, containerColor = CardBgElevated, contentColor = TextWhite)
        }
    }

    if (showAdd) AddFriendDialog(onDismiss = { showAdd = false }, onSend = { code -> showAdd = false; friends.sendRequest(code) })
    viewing?.let { person ->
        FriendRecordsScreen(friends, person, onBack = { viewing = null },
            onReport = { reporting = person }, onRemove = { removing = person })
    }
    reporting?.let { person ->
        ReportDialog(person, onDismiss = { reporting = null }) { reason, block ->
            reporting = null
            if (block) viewing = null
            friends.report(person, reason, block)
        }
    }
    removing?.let { person ->
        ConfirmDialog(
            title = tr("Retirer %s ?", censored(person.pseudo)),
            text = tr("Vous ne verrez plus les records l'un de l'autre. Vous pourrez redevenir amis avec un code ami."),
            confirm = tr("Retirer"),
            onDismiss = { removing = null },
        ) { removing = null; viewing = null; friends.remove(person) }
    }
    if (confirmDisable) ConfirmDialog(
        title = tr("Désactiver la fonction Amis ?"),
        text = tr("Ton code ami, ta liste d'amis, tes demandes et tes records partagés seront effacés. Tes séances ne sont pas touchées."),
        confirm = tr("Désactiver"),
        onDismiss = { confirmDisable = false },
    ) { confirmDisable = false; friends.disable() }
    if (confirmNewCode) ConfirmDialog(
        title = tr("Créer un nouveau code ?"),
        text = tr("L'ancien code ne fonctionnera plus. Tes amis actuels restent tes amis."),
        confirm = tr("Nouveau code"),
        onDismiss = { confirmNewCode = false },
    ) { confirmNewCode = false; friends.regenerateCode() }
}

@Composable
private fun censored(text: String): String {
    val context = LocalContext.current
    return remember(text) { SocialModeration.displayName(context, text, SOCIAL_PSEUDO_LENGTH) }
}

private fun copyFriendCode(context: Context, code: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(tr("Code ami Track"), formatFriendCode(code)))
}

private fun shareFriendCode(context: Context, code: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, tr("Ajoute-moi en ami sur Track avec mon code : %s", formatFriendCode(code)))
    }
    runCatching { context.startActivity(Intent.createChooser(intent, tr("Partager mon code ami"))) }
}

@Composable
private fun FriendsMessage(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).background(NeonPurple.copy(alpha = 0.08f), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = NeonPurple, modifier = Modifier.size(30.dp))
        }
        Text(title, color = TextWhite, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp))
        Text(description, color = TextGray, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (actionLabel != null) {
            Button(
                onClick = onAction,
                modifier = Modifier.padding(top = 24.dp).heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonPurple, contentColor = DarkBg)
            ) { Text(actionLabel, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun FriendsIntro(busy: Boolean, onEnable: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
        item {
            FriendsMessage(Icons.Rounded.Group, tr("Compare tes records avec tes amis"),
                tr("Ajoute des amis avec un code, puis consulte leurs meilleures séries. Personne ne peut te trouver sans ton code."))
            FriendsCard {
                listOf(
                    tr("Seuls ton pseudo et tes meilleurs records (exercice, charge, répétitions, date) sont partagés, et seulement si tu l'actives."),
                    tr("Jamais de notes, de photos, de vidéos, de poids de corps ni de messages."),
                    tr("Les insultes et menaces sont masquées par des @, et tu peux signaler ou bloquer un profil."),
                ).forEach { line ->
                    Row(Modifier.padding(vertical = 6.dp)) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = NeonGreen, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                        Text(line, color = TextGray, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Button(onClick = onEnable, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonPurple, contentColor = DarkBg), shape = RoundedCornerShape(16.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = DarkBg, strokeWidth = 2.dp)
                else Text(tr("Activer les amis"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun FriendsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = CardBg, shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.06f)),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

@Composable
private fun FriendsContent(
    profile: SocialProfile,
    busy: Boolean,
    onCopy: (String) -> Unit,
    onShareCode: (String) -> Unit,
    onNewCode: () -> Unit,
    onSharing: (Boolean) -> Unit,
    onAdd: () -> Unit,
    onAccept: (SocialPerson) -> Unit,
    onDecline: (SocialPerson) -> Unit,
    onCancel: (SocialPerson) -> Unit,
    onOpen: (SocialPerson) -> Unit,
    onReport: (SocialPerson) -> Unit,
    onDisable: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "code") {
            FriendsCard {
                Text(tr("Ton code ami"), color = TextGray, fontSize = 12.sp)
                Text(formatFriendCode(profile.code), color = TextWhite, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, modifier = Modifier.padding(top = 6.dp))
                Text(tr("Donne-le seulement aux personnes que tu connais."), color = TextDarkGray, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onCopy(profile.code) }, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Copier"), fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { onShareCode(profile.code) }, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Rounded.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Partager"), fontSize = 12.sp)
                    }
                    IconButton(onClick = onNewCode, enabled = !busy) {
                        Icon(Icons.Rounded.Refresh, tr("Créer un nouveau code"), tint = TextGray)
                    }
                }
            }
        }
        item(key = "sharing") {
            FriendsCard {
                Row(Modifier.fillMaxWidth().toggleable(profile.sharing, enabled = !busy, role = Role.Switch, onValueChange = onSharing),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(tr("Partager mes records"), color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (profile.sharing) tr("Tes amis voient ta meilleure série de chaque exercice.")
                            else tr("Désactivé : tes amis ne voient pas tes records."), color = TextGray, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 3.dp))
                    }
                    Switch(checked = profile.sharing, onCheckedChange = null, enabled = !busy,
                        colors = SwitchDefaults.colors(checkedTrackColor = NeonPurple))
                }
            }
        }
        item(key = "add") {
            Button(onClick = onAdd, enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonPurple, contentColor = DarkBg), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Rounded.PersonAdd, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(tr("Ajouter un ami"), fontWeight = FontWeight.SemiBold)
            }
        }
        if (profile.incoming.isNotEmpty()) {
            item(key = "incoming-title") { RecordsSectionHeading(tr("Demandes reçues"), "${profile.incoming.size}", Modifier.padding(top = 8.dp)) }
            items(profile.incoming, key = { "in-${it.uid}" }) { person ->
                PersonRow(person, subtitle = tr("Veut devenir ton ami")) {
                    IconButton(onClick = { onAccept(person) }, enabled = !busy) { Icon(Icons.Rounded.Check, tr("Accepter"), tint = NeonGreen) }
                    IconButton(onClick = { onDecline(person) }, enabled = !busy) { Icon(Icons.Rounded.Close, tr("Refuser"), tint = TextGray) }
                    IconButton(onClick = { onReport(person) }, enabled = !busy) { Icon(Icons.Rounded.Flag, tr("Signaler"), tint = NeonRed.copy(alpha = 0.8f)) }
                }
            }
        }
        if (profile.outgoing.isNotEmpty()) {
            item(key = "outgoing-title") { RecordsSectionHeading(tr("Demandes envoyées"), "${profile.outgoing.size}", Modifier.padding(top = 8.dp)) }
            items(profile.outgoing, key = { "out-${it.uid}" }) { person ->
                PersonRow(person, subtitle = tr("En attente")) {
                    TextButton(onClick = { onCancel(person) }, enabled = !busy) { Text(tr("Annuler"), color = TextGray) }
                }
            }
        }
        item(key = "friends-title") {
            RecordsSectionHeading(tr("Amis"), "${profile.friends.size}/$SOCIAL_MAX_FRIENDS", Modifier.padding(top = 8.dp))
        }
        if (profile.friends.isEmpty()) item(key = "no-friends") {
            Text(tr("Aucun ami pour l'instant. Partage ton code ou ajoute celui d'un ami."), color = TextGray, fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 8.dp))
        }
        items(profile.friends, key = { "friend-${it.uid}" }) { person ->
            PersonRow(person, subtitle = tr("Voir ses records"), onClick = { onOpen(person) }) {
                Icon(Icons.Rounded.ChevronRight, null, tint = TextDarkGray)
            }
        }
        item(key = "disable") {
            TextButton(onClick = onDisable, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                Text(tr("Désactiver la fonction Amis"), color = NeonRed.copy(alpha = 0.8f), fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun PersonRow(person: SocialPerson, subtitle: String, onClick: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit) {
    val name = censored(person.pseudo).ifBlank { tr("Athlète") }
    Surface(color = CardBg, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, TextWhite.copy(alpha = 0.06f)),
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            FriendAvatar(name)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(name, color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = TextGray, fontSize = 11.sp)
            }
            actions()
        }
    }
}

/** Avatar dessiné (initiale et couleur) : aucune photo n'est échangée. */
@Composable
private fun FriendAvatar(name: String, size: Int = 40) {
    val palette = listOf(NeonPurple, NeonBlue, NeonGreen, NeonOrange, Color(0xFFF43F5E), Color(0xFF14B8A6))
    val color = palette[Math.floorMod(name.hashCode(), palette.size)]
    Box(Modifier.size(size.dp).background(color.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
        Text(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = color, fontWeight = FontWeight.Bold,
            fontSize = (size * 0.42f).sp)
    }
}

@Composable
private fun AddFriendDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    val example = formatFriendCode("XXXXXXXXXX")
    val digits = code.count { it != '-' }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text(tr("Ajouter un ami"), color = TextWhite) },
        text = {
            Column {
                Text(tr("Saisis le code ami qu'il t'a donné. Il recevra une demande à accepter."), color = TextGray, fontSize = 13.sp)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = cleanFriendCodeInput(it) },
                    singleLine = true,
                    placeholder = { Text(example, color = TextDarkGray, fontFamily = FontFamily.Monospace) },
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, color = TextWhite),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonPurple, unfocusedBorderColor = CardBgElevated),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(code) }, enabled = digits >= 10) { Text(tr("Envoyer la demande"), color = NeonPurple) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler"), color = TextGray) } },
    )
}

@Composable
private fun ReportDialog(person: SocialPerson, onDismiss: () -> Unit, onReport: (ReportReason, Boolean) -> Unit) {
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var block by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text(tr("Signaler %s", censored(person.pseudo)), color = TextWhite) },
        text = {
            Column {
                Text(tr("Le signalement est envoyé à l'équipe Track avec le pseudo et les noms d'exercices publiés par ce profil."),
                    color = TextGray, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                ReportReason.entries.forEach { option ->
                    Row(Modifier.fillMaxWidth().selectable(reason == option, role = Role.RadioButton, onClick = { reason = option })
                        .padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = reason == option, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = NeonPurple))
                        Text(tr(option.label), color = TextWhite, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().toggleable(block, role = Role.Checkbox, onValueChange = { block = it }).padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = block, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = NeonPurple))
                    Text(tr("Bloquer et retirer ce profil"), color = TextWhite, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { reason?.let { onReport(it, block) } }, enabled = reason != null) {
                Text(tr("Signaler"), color = NeonRed)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler"), color = TextGray) } },
    )
}

@Composable
private fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text(title, color = TextWhite) },
        text = { Text(text, color = TextGray) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = NeonRed) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler"), color = TextGray) } },
    )
}

/** Records d'un ami, présentés comme « Mes records ». Lecture seule. */
@Composable
private fun FriendRecordsScreen(
    friends: FriendsController,
    person: SocialPerson,
    onBack: () -> Unit,
    onReport: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    var state by remember(person.uid) { mutableStateOf<Result<FriendShare?>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(person.uid, attempt) {
        state = null
        state = friends.loadShare(person.uid).map { share ->
            share?.copy(
                pseudo = SocialModeration.displayName(context, share.pseudo, SOCIAL_PSEUDO_LENGTH),
                records = share.records.map { it.copy(name = SocialModeration.displayName(context, it.name, SOCIAL_NAME_LENGTH),
                    category = it.category.take(SOCIAL_NAME_LENGTH)) },
            )
        }
    }
    val artwork = rememberDashboardArtwork(includeLogo = false)
    val share = state?.getOrNull()
    val name = (share?.pseudo?.takeIf { it.isNotBlank() } ?: censored(person.pseudo)).ifBlank { tr("Athlète") }
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = DarkBg) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Retour"), tint = TextWhite) }
                    FriendAvatar(name, size = 36)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(name, color = TextWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (share != null && share.updatedAt > 0) Text(
                            tr("Mis à jour le %s", SimpleDateFormat("dd MMMM yyyy", uiLocale()).format(Date(share.updatedAt))),
                            color = TextGray, fontSize = 11.sp)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, tr("Plus d'options"), tint = TextGray) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = CardBgElevated) {
                            DropdownMenuItem(text = { Text(tr("Signaler ce profil"), color = TextWhite) },
                                leadingIcon = { Icon(Icons.Rounded.Flag, null, tint = NeonRed) },
                                onClick = { menu = false; onReport() })
                            DropdownMenuItem(text = { Text(tr("Retirer de mes amis"), color = TextWhite) },
                                leadingIcon = { Icon(Icons.Rounded.PersonRemove, null, tint = TextGray) },
                                onClick = { menu = false; onRemove() })
                        }
                    }
                }
                HorizontalDivider(color = TextWhite.copy(alpha = 0.06f))
                val current = state
                when {
                    current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = NeonPurple) }
                    current.isFailure -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        RecordsEmptyState(tr("Chargement impossible"), tr("Vérifie ta connexion et réessaie."))
                        TextButton(onClick = { attempt++ }) { Text(tr("Réessayer"), color = NeonPurple) }
                    }
                    share == null -> RecordsEmptyState(tr("Records non partagés"), tr("%s ne partage pas ses records pour le moment.", name))
                    share.records.isEmpty() -> RecordsEmptyState(tr("Aucun record"), tr("%s n'a pas encore de record enregistré.", name))
                    else -> {
                        val groups = remember(share) { groupFriendRecords(share.records) }
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                            item { Text(pluralStringResourceSafe(share.records.size), color = TextGray, fontSize = 12.sp,
                                modifier = Modifier.padding(start = 24.dp, top = 20.dp, bottom = 4.dp)) }
                            groups.forEach { (categoryName, list) ->
                                val category = CATEGORIES.find { it.name == categoryName }
                                item(key = "group-$categoryName") {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp, bottom = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(6.dp).background(category?.color ?: TextGray, CircleShape))
                                        Text(if (category != null) categoryLabel(categoryName) else tr("Autres"), color = TextWhite,
                                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 9.dp))
                                        Text("${list.size}", color = TextDarkGray, fontSize = 12.sp)
                                    }
                                }
                                items(list.size, key = { "pr-$categoryName-$it" }) { index ->
                                    val record = list[index]
                                    val exercise = record.asExercise()
                                    val pr = record.asRecord()
                                    PersonalRecordCard(exercise, pr, formatWeightDisplay(exercise, pr), getRelativeTime(pr.date),
                                        favorite = false, icon = artwork[(category ?: CATEGORIES.first()).iconRes], onClick = {})
                                    Spacer(Modifier.height(12.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun pluralStringResourceSafe(count: Int): String =
    androidx.compose.ui.res.pluralStringResource(R.plurals.records_by_muscle_group, count, count)
