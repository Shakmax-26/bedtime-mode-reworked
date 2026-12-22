package app.bedtimemode.ui

import app.bedtimemode.Format
import android.app.TimePickerDialog
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.bedtimemode.Alarms
import app.bedtimemode.AppAlert
import app.bedtimemode.Bedtime
import app.bedtimemode.BedtimeListenerService
import app.bedtimemode.CallsFrom
import app.bedtimemode.Callers
import app.bedtimemode.ChosenContact
import app.bedtimemode.History
import app.bedtimemode.Messages
import app.bedtimemode.MessagesFrom
import app.bedtimemode.Prefs
import app.bedtimemode.SessionRecord
import app.bedtimemode.Setup
import app.bedtimemode.SetupState
import app.bedtimemode.Status
import java.time.DayOfWeek
import kotlinx.coroutines.delay

/** Everything both looks show, read from [Prefs] and the system in one go. */
internal data class UiState(
    val status: Status,
    val setup: SetupState,
    val listenerConnected: Boolean,
    val scheduleEnabled: Boolean,
    val startMinute: Int,
    val endMinute: Int,
    val days: Set<DayOfWeek>,
    val useDnd: Boolean,
    val callsFrom: CallsFrom,
    val callsFromPicked: Boolean,
    val repeatCallers: Boolean,
    val chosenContacts: List<ChosenContact>,
    val contactsPermission: Boolean,
    val messagesFrom: MessagesFrom,
    val messagesFromPicked: Boolean,
    val messagesChosenCount: Int,
    val allowedGroupCount: Int,
    val messagesInUse: Boolean,
    val messageAlert: AppAlert,
    val whileCharging: Boolean,
    val endOnAlarm: Boolean,
    val nextAlarm: Long?,
    val greyOnSchedule: Boolean,
    val greyOnManual: Boolean,
    val hideExisting: Boolean,
    val hideSystem: Boolean,
    val bringBackOpened: Boolean,
    val showStatusNotification: Boolean,
    val showHiddenCount: Boolean,
    val allowedCount: Int,
    val heldApps: Map<String, Int>,
    val history: List<SessionRecord>,
)

internal fun readState(ctx: Context, p: Prefs): UiState {
    Format.refresh(ctx)
    return readStateNow(ctx, p)
}

private fun readStateNow(ctx: Context, p: Prefs) = UiState(
    status = Bedtime.evaluate(p),
    setup = Setup.state(ctx),
    listenerConnected = BedtimeListenerService.isConnected,
    scheduleEnabled = p.scheduleEnabled,
    startMinute = p.startMinute,
    endMinute = p.endMinute,
    days = p.days,
    useDnd = p.useDnd,
    callsFrom = p.callsFrom,
    callsFromPicked = p.callsFromPicked,
    repeatCallers = p.repeatCallers,
    chosenContacts = p.chosenContacts,
    contactsPermission = Callers.hasContactsPermission(ctx),
    messagesFrom = p.messagesFrom,
    messagesFromPicked = p.messagesFromPicked,
    messagesChosenCount = p.messagesChosen.size,
    allowedGroupCount = p.allowedGroups.size,
    messagesInUse = Messages.inUse(p),
    messageAlert = p.messageAlert,
    whileCharging = p.whileCharging,
    endOnAlarm = p.endOnAlarm,
    nextAlarm = Alarms.nextUserAlarm(ctx),
    greyOnSchedule = p.greyOnSchedule,
    greyOnManual = p.greyOnManual,
    hideExisting = p.hideExisting,
    hideSystem = p.hideSystem,
    bringBackOpened = p.bringBackOpened,
    showStatusNotification = p.showStatusNotification,
    showHiddenCount = p.showHiddenCount,
    allowedCount = p.allowedPackages.size,
    heldApps = History.appCounts(p.heldKeys),
    history = History.read(p),
)

internal fun appLabel(ctx: Context, pkg: String): String = when (pkg) {
    "com.android.shell" -> "Test (adb)"
    else -> runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}

internal fun appsSummary(ctx: Context, apps: Map<String, Int>): String =
    apps.entries.joinToString(" · ") { "${appLabel(ctx, it.key)} ${it.value}" }


/** Live [UiState]: re-read on any pref change, on resume (after a sync) and every 30 s. */
@Composable
internal fun rememberUiState(prefs: Prefs): UiState {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> tick++ }
        prefs.sp.registerOnSharedPreferenceChangeListener(l)
        onDispose { prefs.sp.unregisterOnSharedPreferenceChangeListener(l) }
    }
    LifecycleResumeEffect(Unit) {
        Bedtime.sync(ctx, "app-resume")
        tick++
        onPauseOrDispose { }
    }
    // Refresh the clock every 30 s, only while the app is on the screen.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(30_000); tick++
            }
        }
    }
    return remember(tick) { readState(ctx, prefs) }
}


internal fun pickTime(ctx: Context, current: Int, onPicked: (Int) -> Unit) {
    TimePickerDialog(ctx, { _, h, m -> onPicked(h * 60 + m) }, current / 60, current % 60, android.text.format.DateFormat.is24HourFormat(ctx)).show()
}
