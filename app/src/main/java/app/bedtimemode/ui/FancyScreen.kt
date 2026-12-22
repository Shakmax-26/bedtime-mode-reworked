package app.bedtimemode.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bedtimemode.Bedtime
import app.bedtimemode.BedtimeListenerService
import app.bedtimemode.Dnd
import app.bedtimemode.Format
import app.bedtimemode.Prefs
import app.bedtimemode.R
import app.bedtimemode.SessionRecord
import app.bedtimemode.Setup
import java.time.DayOfWeek
import java.util.Locale

/*
 * Fancy look: main screen and its tiles. The dial lives in FancyDial.kt, colours in
 * FancyTheme.kt, the settings page in FancySettings.kt.
 */

@Composable
fun FancyScreen(showUpdate: Boolean = false, onUpdateShown: () -> Unit = {}) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val s = rememberUiState(prefs)
    var showApps by remember { mutableStateOf(false) }
    var showHeld by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var sessionDetail by remember { mutableStateOf<SessionRecord?>(null) }
    val changed: () -> Unit = { Bedtime.sync(ctx, "settings") }
    // A manual on/off ("Turn off for tonight") stays, moved onto the new times.
    val scheduleChanged: () -> Unit = { Bedtime.scheduleChanged(prefs); changed() }

    val setupOk = setupOk(s)

    Surface(Modifier.fillMaxSize(), color = F.bg, contentColor = F.text) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth >= 600.dp
            val header: @Composable () -> Unit = {
                Row(
                    Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.launcher_name), fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = { showSettings = true },
                        colors = IconButtonDefaults.iconButtonColors(containerColor = F.surface, contentColor = F.muted),
                    ) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
                }
                // First thing on screen, so a half-finished setup is never missed.
                if (!setupOk) SetupNeededTile { showSettings = true }
            }
            val hero: @Composable () -> Unit = {
                HeroTile(s, prefs, onToggle = { Bedtime.toggle(ctx) }, onPauseTonight = { Bedtime.stopNow(ctx) }, onCommit = scheduleChanged)
            }
            val schedule: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TimeTile("Bedtime", s.startMinute, Modifier.weight(1f)) {
                        pickTime(ctx, s.startMinute) { m -> prefs.startMinute = m; scheduleChanged() }
                    }
                    TimeTile("Wake up", s.endMinute, Modifier.weight(1f)) {
                        pickTime(ctx, s.endMinute) { m -> prefs.endMinute = m; scheduleChanged() }
                    }
                }
                DaysTile(s.days) { d ->
                    prefs.days = if (d in s.days) s.days - d else s.days + d; scheduleChanged()
                }
            }
            val rest: @Composable () -> Unit = {
                val updateShown = UpdatePrompt(forceCheck = showUpdate, onShown = onUpdateShown)
                UsageAccessPrompt(blocked = updateShown)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HeldTile(s, ctx, Modifier.weight(1f)) { showHeld = true }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ToggleTile("Mute sounds", s.useDnd) { prefs.useDnd = it; changed() }
                        ToggleTile("Repeat callers", s.repeatCallers) { prefs.repeatCallers = it; Dnd.refreshRule(ctx); changed() }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToggleTile("Hide system", s.hideSystem, Modifier.weight(1f)) {
                        prefs.hideSystem = it
                        if (!it) BedtimeListenerService.releaseSystem(ctx)
                        changed()
                    }
                    ToggleTile("Hide what's there", s.hideExisting, Modifier.weight(1f)) { prefs.hideExisting = it; changed() }
                }
                HistoryTile(s, onSession = { sessionDetail = it }, onShowAll = { showHistory = true })
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    InfoTile(
                        "Can still notify",
                        if (s.allowedCount == 0) "None" else "${s.allowedCount} app${if (s.allowedCount == 1) "" else "s"}",
                        Modifier.weight(1f),
                    ) { showApps = true }
                    InfoTile("Everything hidden", "Open log", Modifier.weight(1f)) { showHeld = true }
                }
                Text(
                    "Hidden notifications come back to the shade as soon as bedtime ends or you turn it off.",
                    fontSize = 12.sp, color = F.muted, modifier = Modifier.padding(horizontal = 4.dp),
                )
                Spacer(Modifier.height(24.dp))
            }

            val gap = Arrangement.spacedBy(12.dp)
            if (wide) {
                Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = gap) {
                        header(); hero(); schedule()
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 68.dp), verticalArrangement = gap) {
                        rest()
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                    verticalArrangement = gap,
                ) {
                    header(); hero(); schedule(); rest()
                }
            }
        }
    }

    if (showSettings) FancySettings(s, prefs, onApps = { showApps = true }) { showSettings = false }
    if (showHeld) HeldLogDialog(onDismiss = { showHeld = false })
    if (showHistory) HistoryDialog(s.history, onSession = { sessionDetail = it }, onDismiss = { showHistory = false })
    sessionDetail?.let { SessionDetailDialog(it, onDismiss = { sessionDetail = null }) }
    if (showApps) AllowedAppsDialog(prefs, onDismiss = { showApps = false; changed() })
}


// ---------- Tiles ----------


@Composable
internal fun Tile(
    modifier: Modifier = Modifier,
    radius: Int = 28,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(radius.dp)
    Surface(
        modifier = modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = F.surface,
        contentColor = F.text,
    ) { content() }
}

@Composable
internal fun Label(text: String) = Text(text, fontSize = 13.sp, color = F.muted)

@Composable
private fun TimeTile(label: String, minute: Int, modifier: Modifier, onClick: () -> Unit) {
    Tile(modifier, onClick = onClick) {
        Column(Modifier.heightIn(min = 108.dp).padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Label(label)
            Spacer(Modifier.height(16.dp))
            BigTime(Format.minute(minute), 34.sp)
        }
    }
}

@Composable
private fun DaysTile(days: Set<DayOfWeek>, onToggle: (DayOfWeek) -> Unit) {
    Tile {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Starts on")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in DayOfWeek.entries) {
                    val on = d in days
                    Box(
                        Modifier.weight(1f).height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (on) F.accent else F.raised)
                            .clickable { onToggle(d) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            d.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()),
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            color = if (on) F.onAccent else F.muted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeldTile(s: UiState, ctx: Context, modifier: Modifier, onClick: () -> Unit) {
    val n = s.heldApps.values.sum()
    Tile(modifier, onClick = onClick) {
        Column(Modifier.height(172.dp).padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Label("Held right now")
            Column {
                Text("$n", fontSize = 54.sp, fontWeight = FontWeight.Bold, color = F.accent, lineHeight = 56.sp)
                Text(
                    if (n == 0) (if (s.status.active) "Nothing yet" else "Bedtime is off") else appsSummary(ctx, s.heldApps),
                    fontSize = 13.sp, color = F.muted, maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun ToggleTile(label: String, checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Tile(modifier, onClick = { onChange(!checked) }) {
        Row(
            Modifier.height(80.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun InfoTile(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    Tile(modifier, onClick = onClick) {
        Column(Modifier.height(108.dp).padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Label(label)
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SetupNeededTile(onClick: () -> Unit) {
    Tile(onClick = onClick) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Setup needed", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = F.error)
            Text("Some permissions are missing, so bedtime may not work. Tap to fix.", fontSize = 13.sp, color = F.muted)
        }
    }
}

@Composable
private fun HistoryTile(s: UiState, onSession: (SessionRecord) -> Unit, onShowAll: () -> Unit) {
    Tile {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Last nights", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
            if (s.history.isEmpty()) {
                Text(
                    "No finished sessions yet. After each bedtime you'll see here what was hidden and what came back.",
                    fontSize = 13.sp, color = F.muted,
                )
            }
            for (r in s.history.take(3)) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onSession(r) }
                        .heightIn(min = 60.dp).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(F.raised),
                        contentAlignment = Alignment.Center,
                    ) { Text("${r.held}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = F.accent) }
                    Column(Modifier.weight(1f)) {
                        Text("${Format.dayTime(r.start)} → ${Format.dayTime(r.end)}", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(
                            when {
                                r.held == 0 -> "nothing hidden"
                                r.returned >= r.held -> "all back in the shade"
                                else -> "${r.returned} of ${r.held} back in the shade"
                            },
                            fontSize = 13.sp, color = F.muted,
                        )
                    }
                    Text("›", fontSize = 22.sp, color = F.muted)
                }
            }
            if (s.history.size > 3) {
                Button(
                    onClick = onShowAll,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = F.raised, contentColor = F.accent),
                ) { Text("Show all (${s.history.size})", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}
