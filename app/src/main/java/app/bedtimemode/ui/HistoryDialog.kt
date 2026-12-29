package app.bedtimemode.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.bedtimemode.Causes
import app.bedtimemode.Format
import app.bedtimemode.HeldItem
import app.bedtimemode.HeldLog
import app.bedtimemode.History
import app.bedtimemode.LostCopies
import app.bedtimemode.SessionRecord

/** One finished session: times, counts, apps. Tap for the per-app breakdown. */
@Composable
internal fun SessionRow(ctx: Context, r: SessionRecord, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp)) {
        Text("${Format.dayTime(r.start)} → ${Format.dayTime(r.end)}", style = MaterialTheme.typography.bodyLarge)
        Text("${r.held} hidden${backText(r)}", style = MaterialTheme.typography.bodyMedium)
        if (r.apps.isNotEmpty()) {
            Text(
                appsSummary(ctx, r.apps),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

/** " · 28 back · 8 as copies", or nothing if nothing was hidden. */
internal fun backText(r: SessionRecord): String {
    if (r.held == 0) return ""
    val copies = r.outcomes.values.count { it == LostCopies.COPIED }
    return " · ${r.returned} back" + when (copies) {
        0 -> ""
        1 -> " · 1 as a copy"
        else -> " · $copies as copies"
    }
}

/** Full list of finished sessions (up to the 30 that History keeps). */
@Composable
fun HistoryDialog(history: List<SessionRecord>, onSession: (SessionRecord) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("All sessions", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                Text(
                    "Your last ${history.size} bedtime sessions, newest first. Tap one to see which apps were hidden.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(Modifier.padding(top = 8.dp)) {
                    items(history) { r ->
                        SessionRow(ctx, r, onClick = { onSession(r) })
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** Per-app breakdown of one session. Tap an app to open it. */
@Composable
fun SessionDetailDialog(r: SessionRecord, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    // What the held log remembers about the ones that never came back.
    val logged = remember(r) {
        if (r.missing.isEmpty()) emptyMap() else HeldLog.read(ctx).filter { it.key.isNotEmpty() }.associateBy { it.key }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("${Format.dayTime(r.start)} → ${Format.dayTime(r.end)}") },
        text = {
            Column {
                Text(
                    "${r.held} hidden${backText(r)}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                if (r.apps.isEmpty()) Text("Nothing was hidden in this session.")
                LazyColumn {
                    items(r.apps.entries.sortedByDescending { it.value }.toList()) { (pkg, n) ->
                        Row(Modifier.fillMaxWidth().clickable { openApp(ctx, pkg) }.padding(vertical = 10.dp)) {
                            Text(appLabel(ctx, pkg), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text("$n", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (r.missing.isNotEmpty()) {
                        item {
                            Text(
                                "Removed while hidden (${r.missing.size})",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                            Text(
                                "These were removed before bedtime ended. That happens when their app is opened, updated or " +
                                    "closed by the phone, and some apps remove one themselves. Android can't show the " +
                                    "original again then, so you get a copy instead.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        items(r.missing) { key -> MissingRow(ctx, key, logged[key], r.outcomes[key], r.causes[key]) }
                    }
                }
            }
        },
    )
}

@Composable
private fun MissingRow(ctx: Context, key: String, item: HeldItem?, outcome: String?, cause: Causes.Cause?) {
    val pkg = item?.pkg ?: History.pkgOf(key)
    val app = appLabel(ctx, pkg)
    Column(Modifier.fillMaxWidth().clickable { openApp(ctx, pkg) }.padding(vertical = 8.dp)) {
        Text(app, style = MaterialTheme.typography.labelLarge)
        val line = listOfNotNull(item?.title?.ifBlank { null }, item?.text?.ifBlank { null }).joinToString(": ")
        if (line.isNotEmpty()) {
            Text(line, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        causeText(cause, app)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        outcomeText(outcome, app)?.let { (text, copied) ->
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** What made it go, as far as the phone can tell (see [Causes]). */
internal fun causeText(cause: Causes.Cause?, app: String): String? = when (cause?.why) {
    null -> null
    Causes.Why.OPENED -> "$app was opened at ${Format.time(cause.at)}, while this was hidden"
    Causes.Why.UPDATED -> "$app was updated at ${Format.time(cause.at)}. Android clears an app's notifications then"
    Causes.Why.CLOSED -> "$app was closed by force at ${Format.time(cause.at)}. Android clears an app's notifications then"
    Causes.Why.UNKNOWN -> "Reason unknown: $app wasn't opened on this phone, updated or closed by force"
}

/** What became of a notification that didn't come back, in words; and whether it was copied. */
internal fun outcomeText(outcome: String?, app: String): Pair<String, Boolean>? = when (outcome) {
    LostCopies.COPIED -> "A copy was put back" to true
    LostCopies.Skip.STATUS.name -> "No copy: a status notice that was over" to false
    LostCopies.Skip.OPENED.name -> "No copy: you opened $app after it arrived" to false
    LostCopies.Skip.BACK.name -> "No copy: the same one is back" to false
    LostCopies.Skip.DUPLICATE.name -> "No copy: same as another copy" to false
    LostCopies.Skip.SUMMARY_OR_MEDIA.name -> "No copy: a group header or music player" to false
    else -> null
}

private fun openApp(ctx: Context, pkg: String) {
    ctx.packageManager.getLaunchIntentForPackage(pkg)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
