package app.bedtimemode.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.bedtimemode.BuildConfig
import app.bedtimemode.ReturnTest
import app.bedtimemode.ReturnTest.Stage

/** Debug builds: runs [ReturnTest] and shows, case by case, whether it went as it should. */
@Composable
internal fun DebugReturnTest() {
    if (!BuildConfig.DEBUG) return
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.bodySmall
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = cs.tertiaryContainer, contentColor = cs.onTertiaryContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Test what comes back (debug build)", style = MaterialTheme.typography.titleSmall)
            when (ReturnTest.stage) {
                Stage.IDLE, Stage.DONE -> {
                    for (r in ReturnTest.results) {
                        val mark = if (r.got == null) "–" else if (r.ok) "✓" else "✗"
                        Text(
                            "$mark ${r.case.what}: ${r.got?.words ?: r.note}" +
                                if (r.got != null && !r.ok) " (expected: ${r.case.expected.words})" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (r.got != null && !r.ok) FontWeight.Bold else null,
                        )
                    }
                    ReturnTest.refreshed?.let { (back, of) ->
                        Text(
                            if (of == 0) "– Refreshed by their app while hidden: not tested, none was hidden"
                            else "• Refreshed by their app while hidden: $back of $of came back themselves",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    ReturnTest.problem?.let { Text(it, style = small, fontWeight = FontWeight.Bold) }
                    Text(
                        "Turns bedtime on for about 20 seconds with 11 test notifications, then shows which came back. " +
                            "Your own notifications are hidden meanwhile and return at the end.",
                        style = small,
                    )
                    FilledTonalButton(onClick = { ReturnTest.start(ctx) }) {
                        Text(if (ReturnTest.stage == Stage.DONE) "Run it again" else "Start the test")
                    }
                }
                Stage.HIDING -> Text("Hiding 11 test notifications…")
                Stage.TAP -> {
                    Text("Now pull down the notification shade and tap \"Test: tap me\".", fontWeight = FontWeight.Bold)
                    FilledTonalButton(onClick = { ReturnTest.finish(ctx) }) { Text("Go on without tapping") }
                }
                Stage.ENDING -> Text("Bedtime is off again. Checking what comes back (8 seconds)…")
            }
        }
    }
}
