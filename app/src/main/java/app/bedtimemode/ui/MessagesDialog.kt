package app.bedtimemode.ui

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.bedtimemode.Callers
import app.bedtimemode.CallsFrom
import app.bedtimemode.Dnd
import app.bedtimemode.Format
import app.bedtimemode.MessageRules
import app.bedtimemode.Messages
import app.bedtimemode.MessagesFrom
import app.bedtimemode.Prefs
import app.bedtimemode.RecentChecks

private fun MessagesFrom.hint(calls: CallsFrom) = when (this) {
    MessagesFrom.NOBODY -> "Messages stay hidden (allowed group chats still come through)"
    MessagesFrom.STARRED -> "Contacts you starred in your Contacts app"
    MessagesFrom.CHOSEN -> "Only the people you pick here"
    MessagesFrom.CONTACTS -> "Anyone saved in your contacts"
    MessagesFrom.SAME_AS_CALLS -> "The same people as Calls from (now: ${calls.label.lowercase()})"
}

/** The app's name, or "Test messages" for this app's own debug test notifications. */
internal fun messagingAppLabel(ctx: Context, pkg: String): String =
    if (pkg == ctx.packageName) "Test messages (debug)" else appLabel(ctx, pkg)

/**
 * "Messages from": whose messages still show (and make a sound) during bedtime, in which apps,
 * and which group chats. See [Messages].
 */
@Composable
fun MessagesDialog(prefs: Prefs, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val calls = remember { prefs.callsFrom }
    var from by remember { mutableStateOf(prefs.messagesFrom) }
    var chosen by remember { mutableStateOf(prefs.messagesChosen) }
    var alerts by remember { mutableStateOf(prefs.messageContactAlerts) }
    // Someone without their own choice follows Settings → Sound → Allowed messages.
    val general = remember { prefs.messageAlert }
    var hasPermission by remember { mutableStateOf(Callers.hasContactsPermission(ctx)) }
    var denials by remember { mutableIntStateOf(0) }
    var off by remember { mutableStateOf(prefs.messageAppsOff) }
    var extra by remember { mutableStateOf(prefs.messageAppsExtra) }
    var groupsTick by remember { mutableIntStateOf(0) }
    var groupsFor by remember { mutableStateOf<String?>(null) }
    var addApp by remember { mutableStateOf(false) }
    val apps = remember(extra) { Messages.listedApps(ctx, prefs) }
    val sms = remember { Messages.defaultSmsApp(ctx) }
    val groups = remember(groupsTick) { prefs.allowedGroups }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasPermission = ok
        if (!ok) denials++
    }

    fun select(f: MessagesFrom) {
        from = f
        prefs.messagesFrom = f
        Dnd.refreshRule(ctx)
        if (MessageRules.effective(f, calls).needsContacts && !hasPermission) askPermission.launch(Manifest.permission.READ_CONTACTS)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Messages from", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
                Text(
                    "Whose messages still show in the notification shade while bedtime hides everything " +
                        "else, silently, with a vibration or with a sound. Works for your SMS app and the " +
                        "messaging apps below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                for (f in MessagesFrom.entries) {
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = from == f, role = Role.RadioButton, onClick = { select(f) })
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = from == f, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(f.label, style = MaterialTheme.typography.bodyLarge)
                            Text(f.hint(calls), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (MessageRules.effective(from, calls).needsContacts && !hasPermission) {
                    ContactsAccessNote("to see who wrote", denials) { askPermission.launch(Manifest.permission.READ_CONTACTS) }
                }
                if (from == MessagesFrom.CHOSEN) {
                    ChosenContactsSection(
                        chosen,
                        note = "For each person: what their messages do while the phone is muted.",
                        below = { c ->
                            AlertChoice(alerts[c.number] ?: general, start = 0.dp) { mode ->
                                alerts = alerts + (c.number to mode)
                                prefs.messageContactAlerts = alerts
                            }
                        },
                    ) { list ->
                        chosen = list
                        prefs.messagesChosen = list
                        // Forget the choice of anyone removed.
                        val kept = alerts.filterKeys { n -> list.any { it.number == n } }
                        if (kept != alerts) { alerts = kept; prefs.messageContactAlerts = kept }
                    }
                }
                if (from == MessagesFrom.SAME_AS_CALLS && calls == CallsFrom.CHOSEN) {
                    Hint("Uses the ${prefs.chosenContacts.size} people chosen in Calls from.")
                }
                Hint(
                    "Telegram and some other apps only tell the sender's name, not their number. There, " +
                        "someone who uses the same name as one of your contacts could get through.",
                )

                Heading("Apps")
                Hint("Messages from these apps are checked. Turn an app off to keep all its messages hidden.")
                for (pkg in apps) {
                    val allowedHere = groups.count { it.pkg == pkg }
                    val sub = listOfNotNull(
                        "Your SMS app".takeIf { pkg == sms },
                        (if (allowedHere == 1) "1 group allowed" else "$allowedHere groups allowed").takeIf { allowedHere > 0 },
                    ).joinToString(" · ")
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(messagingAppLabel(ctx, pkg), style = MaterialTheme.typography.bodyLarge)
                            if (sub.isNotEmpty()) {
                                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        TextButton(onClick = { groupsFor = pkg }) { Text("Groups") }
                        Switch(checked = pkg !in off, onCheckedChange = { on ->
                            off = if (on) off - pkg else off + pkg
                            prefs.messageAppsOff = off
                        })
                    }
                }
                FilledTonalButton(onClick = { addApp = true }, modifier = Modifier.padding(top = 4.dp)) { Text("Add another app") }

                Heading("Group chats")
                Hint(
                    "Group chats stay hidden, even when an allowed contact writes in them, unless you allow " +
                        "the group. Tap Groups next to an app.",
                )

                RecentChecksSection()
            }
        }
    }

    if (addApp) {
        AppPickerDialog(
            title = "Add a messaging app",
            explanation = "Pick other apps whose messages should be checked too. Works best with apps that " +
                "show chats as conversations (like most messaging apps); anything else stays hidden.",
            selected = extra,
            onToggle = { pkg ->
                extra = if (pkg in extra) extra - pkg else extra + pkg
                prefs.messageAppsExtra = extra
            },
            onDismiss = { addApp = false },
            exclude = apps.toSet() - extra,
        )
    }
    groupsFor?.let { pkg ->
        MessageGroupsDialog(prefs, pkg, onDismiss = { groupsFor = null; groupsTick++; Dnd.refreshRule(ctx) })
    }
}

@Composable
internal fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
}

@Composable
internal fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

/** What the apps reported for the last messages checked during bedtime, and what happened. */
@Composable
private fun RecentChecksSection() {
    val ctx = LocalContext.current
    var entries by remember { mutableStateOf(RecentChecks.list()) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 20.dp)) {
        Text("Recent checks", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = { entries = RecentChecks.list() }) { Text("Refresh") }
    }
    Hint(
        "The last messages checked during bedtime: what their app told about them and what happened. " +
            "Only on this phone, no message text, cleared when the app restarts.",
    )
    if (entries.isEmpty()) Hint("Nothing checked yet. Messages are checked while bedtime is on.")
    for (e in entries) {
        val kind = when (e.group) {
            true -> "group \"${e.groupName ?: "no name"}\""
            false -> "one-to-one"
            null -> "not a conversation"
        }
        fun yes(b: Boolean) = if (b) "yes" else "no"
        val outcome = when (e.verdict) {
            MessageRules.Verdict.SHOW -> "Shown: ${e.reason}"
            MessageRules.Verdict.HOLD -> "Hidden: ${e.reason}"
            MessageRules.Verdict.WATCH -> "Hidden for now, checked again every 2 minutes: ${e.reason}"
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text("${Format.time(e.time)} · ${messagingAppLabel(ctx, e.pkg)} · $kind", style = MaterialTheme.typography.bodyMedium)
            Text(
                "From: ${e.sender ?: "unknown"} · number: ${yes(e.hasNumber)} · contact link: ${yes(e.hasContactLink)} · " +
                    "chat ID: ${yes(e.hasChatId)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                outcome,
                style = MaterialTheme.typography.bodySmall,
                color = if (e.verdict == MessageRules.Verdict.SHOW) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
