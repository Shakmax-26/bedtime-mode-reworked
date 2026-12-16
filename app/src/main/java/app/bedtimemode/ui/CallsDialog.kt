package app.bedtimemode.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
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
import app.bedtimemode.CallsFrom
import app.bedtimemode.Callers
import app.bedtimemode.ChosenContact
import app.bedtimemode.Dnd
import app.bedtimemode.Prefs

private fun CallsFrom.hint() = when (this) {
    CallsFrom.NOBODY -> "No calls ring (repeat callers still can, if that's on)"
    CallsFrom.STARRED -> "Contacts you starred in your Contacts app"
    CallsFrom.CHOSEN -> "Only the people you pick here"
    CallsFrom.CONTACTS -> "Anyone saved in your contacts"
}

/** "Calls from": whose calls ring through while bedtime mutes the phone. */
@Composable
fun CallsDialog(prefs: Prefs, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var from by remember { mutableStateOf(prefs.callsFrom) }
    var chosen by remember { mutableStateOf(prefs.chosenContacts) }
    var hasPermission by remember { mutableStateOf(Callers.hasContactsPermission(ctx)) }
    var denials by remember { mutableIntStateOf(0) }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasPermission = ok
        if (!ok) denials++
    }

    fun select(f: CallsFrom) {
        from = f
        prefs.callsFrom = f
        Dnd.refreshRule(ctx)
        if (f.needsContacts && !hasPermission) askPermission.launch(Manifest.permission.READ_CONTACTS)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Calls from", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
                Text(
                    "Whose calls still ring while bedtime mutes the phone. Works for phone calls and " +
                        "for calling apps like WhatsApp (matched by name there).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                for (f in CallsFrom.entries) {
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = from == f, role = Role.RadioButton, onClick = { select(f) })
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = from == f, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(f.label, style = MaterialTheme.typography.bodyLarge)
                            Text(f.hint(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (from.needsContacts && !hasPermission) {
                    ContactsAccessNote("to see who is calling", denials) { askPermission.launch(Manifest.permission.READ_CONTACTS) }
                }

                if (from == CallsFrom.CHOSEN) {
                    ChosenContactsSection(chosen) { chosen = it; prefs.chosenContacts = it }
                }
            }
        }
    }
}

/** "This needs access to your contacts" with a button (App info after a refusal). */
@Composable
internal fun ContactsAccessNote(why: String, denials: Int, ask: () -> Unit) {
    val ctx = LocalContext.current
    Text(
        "This needs access to your contacts, $why. Nothing leaves the phone.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(top = 8.dp),
    )
    FilledTonalButton(
        onClick = {
            // Asked and refused before: Android won't ask again, so open the app's settings.
            if (denials > 0) {
                ctx.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)),
                )
            } else {
                ask()
            }
        },
        modifier = Modifier.padding(top = 4.dp),
    ) { Text("Allow access to contacts") }
}

/**
 * The "Chosen contacts" list with Remove buttons and "Add contact" (the phone's contact picker).
 * [note]: a line under the heading; [below]: extra settings shown under each person.
 */
@Composable
internal fun ChosenContactsSection(
    chosen: List<ChosenContact>,
    note: String? = null,
    below: (@Composable (ChosenContact) -> Unit)? = null,
    onChange: (List<ChosenContact>) -> Unit,
) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val c = r.data?.data?.let { readPicked(ctx, it) } ?: return@rememberLauncherForActivityResult
        if (chosen.none { Callers.sameNumber(it.number, c.number) }) onChange(chosen + c)
    }
    Text("Chosen contacts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
    if (note != null && chosen.isNotEmpty()) {
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (chosen.isEmpty()) {
        Text(
            "Nobody yet. Add the people who must always be able to reach you.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    for (c in chosen) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.bodyLarge)
                Text(c.number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { onChange(chosen - c) }) { Text("Remove") }
        }
        below?.invoke(c)
    }
    FilledTonalButton(
        onClick = { pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) },
        modifier = Modifier.padding(top = 8.dp),
    ) { Text("Add contact") }
}

/** The picked phone number. The pick itself grants reading it, no Contacts permission needed. */
private fun readPicked(ctx: Context, uri: Uri): ChosenContact? = runCatching {
    ctx.contentResolver.query(
        uri,
        arrayOf(
            ContactsContract.Contacts.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.Contacts.LOOKUP_KEY,
        ),
        null, null, null,
    )?.use { c ->
        if (!c.moveToFirst()) return@use null
        val number = c.getString(1)?.trim().orEmpty()
        if (number.isEmpty()) return@use null
        ChosenContact(name = c.getString(0)?.trim().takeUnless { it.isNullOrEmpty() } ?: number, number = number, lookup = c.getString(2))
    }
}.getOrNull()
