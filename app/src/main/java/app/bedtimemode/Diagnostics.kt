package app.bedtimemode

import android.content.Context
import android.net.Uri
import android.os.Build
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The "Save diagnostic log" file: phone, settings, permissions, recent nights and the
 * [EventLog]. Times, app names and notification keys only, never message text. Saved through
 * the system's file picker, so no storage permission is needed.
 */
object Diagnostics {

    fun fileName(): String = "bedtime-rwplus-log-${LocalDate.now()}.txt"

    fun report(ctx: Context): String {
        val p = Prefs(ctx)
        val st = Bedtime.evaluate(p)
        val setup = Setup.state(ctx)
        return buildString {
            appendLine("Bedtime RW+ ${Updater.currentVersion} (${ctx.packageName})")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.DISPLAY}")
            appendLine("Now: ${Format.logDayTime(System.currentTimeMillis())}, ${java.time.ZoneId.systemDefault()}")
            appendLine()
            appendLine("== Status ==")
            appendLine("active=${st.active} waitingForCharger=${st.waiting} manual=${st.manual} endsAt=${st.endsAt?.let(::fmt)} nextStart=${st.nextStartAt?.let(::fmt)}")
            appendLine("held now=${p.heldKeys.size} waiting to come back=${p.pendingReturnKeys.size} listener connected=${BedtimeListenerService.isConnected}")
            appendLine()
            appendLine("== Settings ==")
            appendLine("schedule=${p.scheduleEnabled} ${Format.logMinute(p.startMinute)}-${Format.logMinute(p.endMinute)} days=${p.days.sorted().joinToString(",") { it.name.take(3) }}")
            appendLine("mute=${p.useDnd} callsFrom=${p.callsFrom} chosen=${p.chosenContacts.size} contactsPerm=${Callers.hasContactsPermission(ctx)} repeatCallers=${p.repeatCallers} endOnAlarm=${p.endOnAlarm} whileCharging=${p.whileCharging} charger=${Power.connected(ctx)} greyOnSchedule=${p.greyOnSchedule} greyOnManual=${p.greyOnManual} greyTile=${p.greyScreenOn}")
            appendLine("hideExisting=${p.hideExisting} hideSystem=${p.hideSystem} bringBackOpened=${p.bringBackOpened} statusNotice=${p.showStatusNotification} allowedApps=${p.allowedPackages.sorted().map { "$it:${(p.allowedAppAlerts[it] ?: AppAlert.SILENT).name.lowercase()}" }}")
            // Messages from: counts and app names only (no contact or group names).
            appendLine(
                "messagesFrom=${p.messagesFrom} chosen=${p.messagesChosen.size} alert=${p.messageAlert} " +
                    "perPerson=${p.messageContactAlerts.values.groupingBy { it.name.lowercase() }.eachCount()} " +
                    "smsApp=${Messages.defaultSmsApp(ctx)} appsOff=${p.messageAppsOff.sorted()} appsAdded=${p.messageAppsExtra.sorted()} " +
                    "allowedGroups=${p.allowedGroups.groupingBy { it.pkg }.eachCount()} seenGroups=${p.seenGroups.size}",
            )
            appendLine("override=${p.overrideMode} until=${fmt(p.overrideUntil)}")
            appendLine()
            appendLine("== Permissions ==")
            appendLine("listener=${setup.listener} dnd=${setup.dnd} exactAlarm=${setup.exactAlarm} battery=${setup.battery} notifications=${setup.postNotifications} usageAccess=${setup.usageAccess} fullScreenCalls=${setup.fullScreenCalls}")
            appendLine()
            appendLine("== Do Not Disturb ==")
            appendLine(Dnd.describe(ctx))
            appendLine()
            appendLine("== Last nights ==")
            for (r in History.read(p).take(14)) {
                append("${Format.logDayTime(r.start)} -> ${Format.logDayTime(r.end)}: ${r.held} hidden, ${r.returned} back")
                if (r.missing.isNotEmpty()) append(", not back: ${r.missing.joinToString(" ")}")
                appendLine()
            }
            appendLine()
            // An update clears an app's notifications, hidden ones too (see Causes).
            appendLine("== Last update of apps with notifications ==")
            val apps = History.read(p).flatMapTo(sortedSetOf()) { it.apps.keys } + p.heldKeys.map(History::pkgOf) + Messages.listedApps(ctx, p)
            appendLine(apps.mapNotNull { a -> Causes.lastUpdated(ctx, a)?.let { a to it } }.sortedByDescending { it.second }.joinToString("\n") { (a, t) -> "$a ${updated.format(Instant.ofEpochMilli(t))}" })
            appendLine()
            appendLine("== Events (last 2 weeks) ==")
            appendLine(EventLog.tail(ctx, Int.MAX_VALUE))
        }
    }

    private val updated = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

    /** Writes the report to [uri] (from the system's "save as" picker). */
    fun save(ctx: Context, uri: Uri): Boolean = runCatching {
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(report(ctx).toByteArray()) }
    }.isSuccess

    private fun fmt(ms: Long): String = when (ms) {
        0L -> "-"
        Bedtime.FOREVER -> "forever"
        else -> Format.logDayTime(ms)
    }
}
