package app.bedtimemode.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.bedtimemode.Bedtime
import app.bedtimemode.Prefs
import app.bedtimemode.Setup

/** Full-screen settings page of the Fancy look; same cards as Classic. */
@Composable
internal fun FancySettings(s: UiState, p: Prefs, onApps: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val changed: () -> Unit = { Bedtime.sync(ctx, "settings") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = F.bg, contentColor = F.text) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 14.dp)) {
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                val left: @Composable () -> Unit = {
                    if (!setupOk(s)) PermissionsCard(s, ctx)
                    LookCard(s, p, fancy = true, onClassic = onDismiss)
                    SectionCard("Schedule") {
                        SwitchRow("Turn on automatically", "Uses your bedtime and wake-up times", s.scheduleEnabled) {
                            p.scheduleEnabled = it; p.clearOverride(); changed()
                        }
                        WhileChargingRow(s, p, changed)
                        EndOnAlarmRow(s, p, changed)
                        TextButton(onClick = { Setup.requestAddTile(ctx) }) { Text("Add to Quick Settings") }
                    }
                    SoundCard(s, p, ctx, changed)
                    ScreenCard(s, p, ctx)
                }
                val right: @Composable () -> Unit = {
                    HideCard(s, p, ctx, changed, onApps)
                    NoticeCard(s, p, changed)
                    if (setupOk(s)) PermissionsCard(s, ctx)
                    AboutCard()
                }
                // Room under the last card in every column so it clears the gesture bar.
                val end: @Composable () -> Unit = { Spacer(Modifier.height(48.dp)) }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val gap = Arrangement.spacedBy(12.dp)
                    if (maxWidth >= 600.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = gap) { left(); end() }
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = gap) { right(); end() }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = gap) {
                            left(); right(); end()
                        }
                    }
                }
            }
        }
    }
}
