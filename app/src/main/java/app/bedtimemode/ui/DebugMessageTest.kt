package app.bedtimemode.ui

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.bedtimemode.BuildConfig
import app.bedtimemode.LostCopies
import app.bedtimemode.Prefs

/**
 * Debug builds only (Settings → About): post a fake message from this phone, no computer needed.
 * It goes through DebugNotifyReceiver (debug source set) and shows as "Test messages (debug)".
 */
@Composable
internal fun DebugMessageTest() {
    if (!BuildConfig.DEBUG) return
    val ctx = LocalContext.current
    val first = remember { Prefs(ctx).let { it.messagesChosen.firstOrNull() ?: it.chosenContacts.firstOrNull() } }
    var sender by remember { mutableStateOf(first?.name ?: "Mom") }
    var number by remember { mutableStateOf(first?.number ?: "") }
    var group by remember { mutableStateOf("") }
    val cs = MaterialTheme.colorScheme
    // Everything in the card uses the card's own text colour (dark on the light card of the
    // Classic look), not the screen's, which can be light and unreadable on it.
    val ink = cs.onTertiaryContainer
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = ink, unfocusedTextColor = ink, cursorColor = ink,
        focusedBorderColor = ink, unfocusedBorderColor = ink.copy(alpha = 0.6f),
        focusedLabelColor = ink, unfocusedLabelColor = ink.copy(alpha = 0.75f),
    )
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = cs.tertiaryContainer, contentColor = ink)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Test messages (debug build)", style = MaterialTheme.typography.titleSmall)
            Text(
                "Posts a fake message that bedtime checks like a real one. Turn bedtime on first, and make " +
                    "sure \"Test messages (debug)\" is on in Messages from.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(sender, { sender = it }, label = { Text("Sender name") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(number, { number = it }, label = { Text("Sender number (optional)") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(group, { group = it }, label = { Text("Group name (empty = one-to-one)") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { post(ctx, sender, number, group, 0) }) { Text("Post now") }
                OutlinedButton(
                    onClick = { post(ctx, sender, number, group, 10_000) },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ink),
                    border = BorderStroke(1.dp, ink.copy(alpha = 0.6f)),
                ) { Text("In 10 s") }
            }
            Text(
                "\"In 10 s\": lock the phone after tapping, to hear whether the sound plays.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(
                onClick = {
                    LostCopies.postSample(ctx.applicationContext, sender.trim().ifEmpty { "Mom" })
                    Toast.makeText(ctx, "Posted a sample morning copy", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ink),
                border = BorderStroke(1.dp, ink.copy(alpha = 0.6f)),
            ) { Text("Sample morning copy") }
            Text(
                "Shows how a copy of a notification an app removed overnight looks (WhatsApp's icon if " +
                    "WhatsApp is installed). Works with bedtime on or off.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun post(ctx: Context, sender: String, number: String, group: String, delayMs: Long) {
    val app = ctx.applicationContext
    val i = Intent().setClassName(app, "app.bedtimemode.DebugNotifyReceiver")
        .putExtra("kind", if (group.isBlank()) "direct" else "group")
        .putExtra("sender", sender.trim().ifEmpty { "Mom" })
        .putExtra("number", number.trim())
        .putExtra("text", "Test message at ${java.time.LocalTime.now().withNano(0)}")
    if (group.isNotBlank()) i.putExtra("group", group.trim()).putExtra("bundle", true)
    Handler(Looper.getMainLooper()).postDelayed({ app.sendBroadcast(i) }, delayMs)
    Toast.makeText(app, if (delayMs == 0L) "Posted" else "Posting in ${delayMs / 1000} s", Toast.LENGTH_SHORT).show()
}
