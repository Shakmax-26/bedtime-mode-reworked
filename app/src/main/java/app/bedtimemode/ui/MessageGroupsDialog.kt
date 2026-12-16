package app.bedtimemode.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import app.bedtimemode.AllowedGroup
import app.bedtimemode.Format
import app.bedtimemode.GroupMode
import app.bedtimemode.MessageRules
import app.bedtimemode.MessagesFrom
import app.bedtimemode.Prefs
import app.bedtimemode.SeenGroup

private fun GroupMode.hint() = when (this) {
    GroupMode.EVERYONE -> "Every message in this group shows, with a sound"
    GroupMode.ALLOWED_CONTACTS -> "Only when someone allowed in Messages from writes. Checked every 2 minutes, " +
        "so their message can take up to 2 minutes to show"
}

/** The same group: by chat ID, or by name when neither has an ID. */
private fun AllowedGroup.isSeen(s: SeenGroup) =
    pkg == s.pkg && if (id != null) id == s.id else s.id == null && name.equals(s.name, ignoreCase = true)

/**
 * Allowed group chats for one messaging app. Android can't list an app's groups, so the list is
 * built from group chats that have sent a notification to this phone (kept on the phone: name and
 * chat ID only), plus groups typed in by name.
 */
@Composable
fun MessageGroupsDialog(prefs: Prefs, pkg: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val label = remember { messagingAppLabel(ctx, pkg) }
    var groups by remember { mutableStateOf(prefs.allowedGroups) }
    val seen = remember { prefs.seenGroups.filter { it.pkg == pkg } }
    val nobody = remember { MessageRules.effective(prefs.messagesFrom, prefs.callsFrom) == MessagesFrom.NOBODY }
    var typed by remember { mutableStateOf("") }

    fun save(list: List<AllowedGroup>) {
        groups = list
        prefs.allowedGroups = list
    }

    val mine = groups.filter { it.pkg == pkg }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Groups in $label", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
                Hint(
                    "Group chats stay hidden during bedtime, even when an allowed contact writes in them. " +
                        "Allow a group here to let it through.",
                )
                Hint(
                    "A group appears in the list below after it has sent a notification to this phone " +
                        "(with bedtime on or off). Muted groups don't send notifications, so they can't come through.",
                )

                Heading("Allowed groups")
                if (mine.isEmpty()) Hint("None yet.")
                for (g in mine) {
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(g.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        if (g.id != null) "Recognised by its chat, even after a rename" else "Typed in: recognised by its name",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { save(groups - g) }) { Text("Remove") }
                            }
                            for (m in GroupMode.entries) {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .selectable(selected = g.mode == m, role = Role.RadioButton, onClick = {
                                            save(groups.map { if (it == g) it.copy(mode = m) else it })
                                        })
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = g.mode == m, onClick = null)
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text(m.label, style = MaterialTheme.typography.bodyMedium)
                                        Text(m.hint(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            if (g.mode == GroupMode.ALLOWED_CONTACTS && nobody) {
                                Text(
                                    "Messages from is set to Nobody, so nobody counts as an allowed contact here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }

                Heading("Groups seen on this phone")
                val available = seen.filter { s -> mine.none { it.isSeen(s) } }
                when {
                    seen.isEmpty() -> Hint("No groups seen yet. Once a group chat in $label sends a notification, it appears here.")
                    available.isEmpty() -> Hint("All seen groups are allowed.")
                }
                for (s in available) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Last seen ${Format.dayTime(s.seenAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { save(groups + AllowedGroup(pkg, s.name, s.id, GroupMode.EVERYONE)) }) { Text("Allow") }
                    }
                }

                Heading("Type a group name")
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text("Group name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FilledTonalButton(
                    enabled = typed.isNotBlank() && mine.none { it.id == null && it.name.equals(typed.trim(), ignoreCase = true) },
                    onClick = {
                        save(groups + AllowedGroup(pkg, typed.trim(), null, GroupMode.EVERYONE))
                        typed = ""
                    },
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text("Add") }
                Hint(
                    "Use the exact name as $label shows it. A group picked from the list above keeps working " +
                        "after it's renamed; a typed name doesn't.",
                )
            }
        }
    }
}
