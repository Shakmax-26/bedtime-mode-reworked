package app.bedtimemode.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.bedtimemode.Bedtime
import app.bedtimemode.Format
import app.bedtimemode.History
import app.bedtimemode.Prefs
import app.bedtimemode.SessionRecord
import app.bedtimemode.Setup
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/* Classic look: Material cards. Shared settings cards are in Settings.kt. */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(showUpdate: Boolean = false, onUpdateShown: () -> Unit = {}) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var showApps by remember { mutableStateOf(false) }
    var showHeld by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var sessionDetail by remember { mutableStateOf<SessionRecord?>(null) }

    val s = rememberUiState(prefs)
    val changed: () -> Unit = { Bedtime.sync(ctx, "settings") }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(androidx.compose.ui.res.stringResource(app.bedtimemode.R.string.launcher_name)) },
            actions = { TextButton(onClick = { prefs.fancyUi = true }) { Text("Fancy look") } },
        )
    }) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            val status: @Composable () -> Unit = {
                // First thing on screen, so a half-finished setup is never missed.
                if (!setupOk(s)) PermissionsCard(s, ctx)
                val updateShown = UpdatePrompt(forceCheck = showUpdate, onShown = onUpdateShown)
                UsageAccessPrompt(blocked = updateShown)
                StatusCard(s, ctx, onToggle = { Bedtime.toggle(ctx) })
                HistoryCard(s, ctx, onShowHeld = { showHeld = true }, onShowAll = { showHistory = true }, onSession = { sessionDetail = it })
            }
            val settings: @Composable () -> Unit = {
                ScheduleCard(s, ctx, prefs, changed)
                SettingsSections(s, prefs, ctx, changed, onApps = { showApps = true })
                LookCard(s, prefs, fancy = false)
                if (setupOk(s)) PermissionsCard(s, ctx)
                AboutCard()
                Text(
                    "Hidden notifications come back to the shade as soon as bedtime ends or you turn it off.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
            }
            if (maxWidth >= 600.dp) {
                // Landscape / unfolded: two independently scrolling columns.
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { status() }
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { settings() }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    status()
                    settings()
                }
            }
        }
    }

    if (showHeld) HeldLogDialog(onDismiss = { showHeld = false })
    if (showHistory) HistoryDialog(s.history, onSession = { sessionDetail = it }, onDismiss = { showHistory = false })
    sessionDetail?.let { SessionDetailDialog(it, onDismiss = { sessionDetail = null }) }
    if (showApps) AllowedAppsDialog(prefs, onDismiss = { showApps = false; changed() })
}

@Composable
private fun StatusCard(s: UiState, ctx: Context, onToggle: () -> Unit) {
    val st = s.status
    val colors = if (st.active) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    } else CardDefaults.cardColors()
    Card(Modifier.fillMaxWidth(), colors = colors) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (st.active) "Bedtime is on" else "Bedtime is off",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            val detail = when {
                st.active && st.endsAt == Bedtime.FOREVER && !st.manual ->
                    "Stays on until you unplug the charger · ${s.heldApps.values.sum()} hidden so far"
                st.active && st.endsAt == Bedtime.FOREVER ->
                    "Turned on manually — stays on until you turn it off · ${s.heldApps.values.sum()} hidden so far"
                st.active && st.endsAt != null ->
                    "Notifications hidden until ${Format.time(st.endsAt)} · ${s.heldApps.values.sum()} hidden so far"
                st.waiting -> "Waiting for the charger. Plug in to start bedtime."
                st.nextStartAt != null ->
                    (if (st.manual) "Paused. " else "") + "Next bedtime: ${Format.dayTime(st.nextStartAt)}"
                else -> "No upcoming bedtime scheduled"
            }
            Text(detail, style = MaterialTheme.typography.bodyMedium)
            if (st.active && s.heldApps.isNotEmpty()) {
                Text(appsSummary(ctx, s.heldApps), style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onToggle) { Text(if (st.active) "Turn off" else "Turn on now") }
                if (st.waiting) TextButton(onClick = { Bedtime.stopNow(ctx) }) { Text("Turn off for tonight") }
                else TextButton(onClick = { Setup.requestAddTile(ctx) }) { Text("Add Quick Settings tile") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleCard(s: UiState, ctx: Context, p: Prefs, settingsChanged: () -> Unit) {
    // A manual on/off ("Turn off for tonight") stays, moved onto the new times; switching the
    // schedule itself on or off starts fresh.
    val changed = { Bedtime.scheduleChanged(p); settingsChanged() }
    SectionCard("Schedule") {
        SwitchRow("Turn on automatically", null, s.scheduleEnabled) { p.scheduleEnabled = it; p.clearOverride(); settingsChanged() }
        Row(Modifier.fillMaxWidth()) {
            TimeField("Starts", s.startMinute, Modifier.weight(1f)) { pickTime(ctx, s.startMinute) { m -> p.startMinute = m; changed() } }
            TimeField("Ends", s.endMinute, Modifier.weight(1f)) { pickTime(ctx, s.endMinute) { m -> p.endMinute = m; changed() } }
        }
        Text("Starts on", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (d in DayOfWeek.entries) {
                FilterChip(
                    selected = d in s.days,
                    onClick = { p.days = if (d in s.days) s.days - d else s.days + d; changed() },
                    label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
                    leadingIcon = if (d in s.days) {
                        { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, null) }
                    } else null,
                )
            }
        }
        WhileChargingRow(s, p, settingsChanged)
        EndOnAlarmRow(s, p, settingsChanged)
    }
}

@Composable
private fun TimeField(label: String, minute: Int, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BigTime(Format.minute(minute), MaterialTheme.typography.displaySmall.fontSize, weight = FontWeight.Normal)
    }
}

@Composable
private fun HistoryCard(
    s: UiState,
    ctx: Context,
    onShowHeld: () -> Unit,
    onShowAll: () -> Unit,
    onSession: (SessionRecord) -> Unit,
) {
    SectionCard("History") {
        FilledTonalButton(onClick = onShowHeld) { Text("See everything that was hidden") }
        if (s.history.isEmpty()) {
            Text(
                "No finished sessions yet. After each bedtime you'll see here what was hidden and what came back.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for (r in s.history.take(HISTORY_PREVIEW)) SessionRow(ctx, r, onClick = { onSession(r) })
        if (s.history.size > HISTORY_PREVIEW) {
            TextButton(onClick = onShowAll) { Text("Show all (${s.history.size})") }
        }
    }
}

private const val HISTORY_PREVIEW = 3
