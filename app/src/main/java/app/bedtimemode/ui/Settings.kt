package app.bedtimemode.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.bedtimemode.Alarms
import app.bedtimemode.Bedtime
import app.bedtimemode.BedtimeListenerService
import app.bedtimemode.CallsFrom
import app.bedtimemode.Dnd
import app.bedtimemode.Format
import app.bedtimemode.MessageRules
import app.bedtimemode.MessagesFrom
import app.bedtimemode.Prefs
import app.bedtimemode.Setup

/*
 * Settings shared by the Classic and Fancy looks, grouped by topic with short, plain wording.
 * Any new setting goes here so both looks get it.
 */

internal fun setupOk(s: UiState) =
    s.setup.let { it.listener && it.dnd && it.exactAlarm && it.battery && it.postNotifications && (it.usageAccess || s.bringBackOpened) } &&
        s.listenerConnected && (s.setup.fullScreenCalls || !callsRing(s))

/** Some calls may ring through bedtime, so the call screen should be allowed to show. */
private fun callsRing(s: UiState) = s.callsFrom != CallsFrom.NOBODY || s.repeatCallers

/** A titled card that groups related settings. */
@Composable
internal fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** A setting with a switch. The whole row is tappable. */
@Composable
internal fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A setting that opens something, with its current value on the right. */
@Composable
private fun LinkRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text("$value  ›", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun LookCard(s: UiState, p: Prefs, fancy: Boolean, onClassic: () -> Unit = {}) {
    SectionCard("Look") {
        SwitchRow("Fancy look", null, fancy) {
            p.fancyUi = it
            if (!it) onClassic()
        }
        if (fancy) {
            Text("Colour", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
            AccentPicker(selected = LocalAccent.current.id) { p.fancyAccent = it }
        }
    }
}

/** Sound, What to hide, and the "Bedtime is on" notice. */
@Composable
internal fun SettingsSections(s: UiState, p: Prefs, ctx: Context, changed: () -> Unit, onApps: () -> Unit) {
    SoundCard(s, p, ctx, changed)
    ScreenCard(s, p, ctx)
    HideCard(s, p, ctx, changed, onApps)
    NoticeCard(s, p, changed)
}

@Composable
internal fun SoundCard(s: UiState, p: Prefs, ctx: Context, changed: () -> Unit) {
    SectionCard("Sound") {
        SwitchRow("Mute sounds and vibration", "Alarms still ring", s.useDnd) {
            p.useDnd = it; changed()
        }
        var showCalls by remember { mutableStateOf(false) }
        LinkRow("Calls from", callsSummary(s)) { showCalls = true }
        // Not for a value carried over from the old "Let calls through" switch: no nagging after an update.
        if (s.callsFromPicked && s.callsFrom.needsContacts && !s.contactsPermission) {
            Text(
                "Needs access to Contacts. Tap Calls from to allow it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        SwitchRow("Repeat callers", "Anyone who calls twice within 20 minutes", s.repeatCallers) {
            p.repeatCallers = it; Dnd.refreshRule(ctx); changed()
        }
        var showMessages by remember { mutableStateOf(false) }
        LinkRow("Messages from", messagesSummary(s)) { showMessages = true }
        if (s.messagesFromPicked && MessageRules.effective(s.messagesFrom, s.callsFrom).needsContacts && !s.contactsPermission) {
            Text(
                "Needs access to Contacts. Tap Messages from to allow it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        // Silent / Vibrate / Sound for allowed messages (chosen contacts can each have their own).
        Column(Modifier.padding(top = 6.dp)) {
            Text("Allowed messages", style = MaterialTheme.typography.bodyLarge)
            Text(
                "What they do while the phone is muted. Sound is your notification sound. " +
                    "People in Messages from → Chosen contacts can each have their own.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            AlertChoice(s.messageAlert, start = 0.dp) { p.messageAlert = it; changed() }
        }
        if (showCalls) CallsDialog(p, onDismiss = { showCalls = false; changed() })
        if (showMessages) MessagesDialog(p, onDismiss = { showMessages = false; Dnd.refreshRule(ctx); changed() })
    }
}

internal fun callsSummary(s: UiState): String = when (s.callsFrom) {
    CallsFrom.CHOSEN -> "Chosen (${s.chosenContacts.size})"
    else -> s.callsFrom.label
}

internal fun messagesSummary(s: UiState): String {
    val who = when (s.messagesFrom) {
        MessagesFrom.CHOSEN -> "Chosen (${s.messagesChosenCount})"
        else -> s.messagesFrom.label
    }
    return when (s.allowedGroupCount) {
        0 -> who
        1 -> "$who + 1 group"
        else -> "$who + ${s.allowedGroupCount} groups"
    }
}

/** Ends bedtime when any alarm starts ringing; the wake-up time stays as the latest end. */
@Composable
internal fun EndOnAlarmRow(s: UiState, p: Prefs, changed: () -> Unit) {
    val sub = when {
        !s.endOnAlarm -> "Otherwise it ends at wake-up time"
        s.nextAlarm != null -> "Next alarm: ${Format.dayTime(s.nextAlarm)}"
        else -> "No alarm set, so it ends at wake-up time"
    }
    SwitchRow("End when an alarm rings", sub, s.endOnAlarm) {
        p.endOnAlarm = it; changed()
    }
}

/**
 * "Only while charging" (from Bedtime Mode Reworked 1.5): the schedule only runs on the charger;
 * turning bedtime on by hand doesn't need it.
 */
@Composable
internal fun WhileChargingRow(s: UiState, p: Prefs, changed: () -> Unit) {
    val sub = if (!s.scheduleEnabled) {
        "Needs \"Turn on automatically\": then plugging in during your bedtime hours starts it, unplugging ends it"
    } else {
        "Starts when you plug in during your bedtime hours and runs until you unplug, even past wake-up time. " +
            "Unplugging for less than 10 seconds doesn't count"
    }
    SwitchRow("Only while charging", sub, s.whileCharging) {
        // A manual on/off made for one mode would never end in the other one.
        p.whileCharging = it; p.clearOverride(); changed()
    }
}

/** Black & white screen, separately for scheduled nights and for turning it on by hand. */
@Composable
internal fun ScreenCard(s: UiState, p: Prefs, ctx: Context) {
    if (!Dnd.greySupported) return
    SectionCard("Black & white screen") {
        SwitchRow("At scheduled bedtime", "When the schedule turns bedtime on", s.greyOnSchedule) {
            p.greyOnSchedule = it; Dnd.refreshRule(ctx)
        }
        SwitchRow("When turned on by hand", "From Quick Settings or this app", s.greyOnManual) {
            p.greyOnManual = it; Dnd.refreshRule(ctx)
        }
        LinkRow("Grey screen tile", "Add") { Setup.requestAddGreyTile(ctx) }
        Text(
            "A separate Quick Settings tile for black & white anytime, even without bedtime. " +
                "It doesn't mute or hide anything, and Do Not Disturb stays off.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun HideCard(s: UiState, p: Prefs, ctx: Context, changed: () -> Unit, onApps: () -> Unit) {
    SectionCard("What to hide") {
        SwitchRow("Hide what's already there", "When bedtime starts", s.hideExisting) {
            p.hideExisting = it; changed()
        }
        SwitchRow("Hide system notifications", "Like USB, hotspot, battery", s.hideSystem) {
            p.hideSystem = it
            if (!it) BedtimeListenerService.releaseSystem(ctx)
            changed()
        }
        SwitchRow(
            "Always bring everything back",
            if (s.bringBackOpened) "Also from apps you opened during bedtime, so nothing gets lost"
            else "Messages from apps you opened during bedtime count as read and may not come back",
            s.bringBackOpened,
        ) { p.bringBackOpened = it; changed() }
        LinkRow("Apps that can still notify", if (s.allowedCount == 0) "None" else "${s.allowedCount}", onApps)
    }
}

@Composable
internal fun NoticeCard(s: UiState, p: Prefs, changed: () -> Unit) {
    SectionCard("\"Bedtime is on\" notice") {
        SwitchRow("Show the notice", "In the notification shade, with a Turn off button", s.showStatusNotification) {
            p.showStatusNotification = it; changed()
        }
        if (s.showStatusNotification) {
            SwitchRow("Show how many are hidden", null, s.showHiddenCount) {
                p.showHiddenCount = it; changed()
            }
        }
    }
}

/** Compact "All set" when everything is granted; a list with Fix buttons when something is missing. */
@Composable
internal fun PermissionsCard(s: UiState, ctx: Context) {
    val su = s.setup
    if (setupOk(s)) {
        SectionCard("Permissions") {
            Text("✓ All set", style = MaterialTheme.typography.bodyLarge)
            Text(
                "OPPO / OnePlus: also allow background activity in App info → Battery usage.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { Setup.openAppDetails(ctx) }) { Text("Open App info") }
        }
        return
    }
    SectionCard("Permissions needed") {
        PermissionRow("Notification access", "To hide notifications", su.listener) { Setup.openListenerSettings(ctx) }
        if (su.listener && !s.listenerConnected) {
            Text(
                "Access is on but not working yet. Turn it off and on again, or restart the phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        PermissionRow("Do Not Disturb access", "To mute sounds", su.dnd) { Setup.openDndSettings(ctx) }
        PermissionRow("Alarms & reminders", "To start and stop on time", su.exactAlarm) { Setup.openExactAlarmSettings(ctx) }
        PermissionRow("Notifications", "For the \"Bedtime is on\" notice", su.postNotifications) { Setup.openAppNotificationSettings(ctx) }
        PermissionRow("No battery limits", "So it keeps running at night", su.battery) { Setup.requestBatteryExemption(ctx) }
        // When everything comes back it only adds the reason to History, so it isn't asked for.
        if (!s.bringBackOpened || su.usageAccess) {
            val why = if (s.bringBackOpened) "So History can say why an app removed a notification" else "So messages you already read don't come back"
            PermissionRow("Usage access", why, su.usageAccess) { Setup.openUsageAccessSettings(ctx) }
        }
        if (callsRing(s)) {
            PermissionRow("Full-screen calls", "So allowed calls show the call screen on a locked phone", su.fullScreenCalls) {
                Setup.openFullScreenCallSettings(ctx)
            }
        }
        TextButton(onClick = { Setup.openAppDetails(ctx) }) { Text("Open App info") }
    }
}

@Composable
private fun PermissionRow(title: String, subtitle: String, ok: Boolean, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text((if (ok) "✓ " else "✗ ") + title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!ok) FilledTonalButton(onClick = onFix) { Text("Fix") }
    }
}
