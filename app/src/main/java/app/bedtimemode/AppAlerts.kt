package app.bedtimemode

/**
 * What a notification from an allowed app ("Apps that can still notify") does during bedtime while
 * the phone is muted. It always shows in the shade; this is only about sound and vibration.
 */
enum class AppAlert(val label: String) {
    /** As before 1.5: shows quietly. */
    SILENT("Silent"),

    /** A short vibration (none while the ring mode is Silent). */
    VIBRATE("Vibrate"),

    /** Your phone's notification sound, with vibration following the ring mode (see [Chime]). */
    SOUND("Sound"),
}

/** Pure rules for [AppAlert] (unit-tested in AppAlertsTest). */
object AppAlerts {
    /** Stored as "package=MODE" entries; a package without one is [AppAlert.SILENT]. */
    fun parse(entries: Set<String>): Map<String, AppAlert> = entries.mapNotNull { e ->
        val i = e.lastIndexOf('=')
        if (i <= 0) return@mapNotNull null
        val mode = runCatching { AppAlert.valueOf(e.substring(i + 1)) }.getOrNull() ?: return@mapNotNull null
        e.substring(0, i) to mode
    }.toMap()

    /** [default] (a missing entry) isn't stored; null stores every entry. */
    fun toEntries(alerts: Map<String, AppAlert>, default: AppAlert? = AppAlert.SILENT): Set<String> =
        alerts.filterValues { it != default }.map { (key, mode) -> "$key=${mode.name}" }.toSet()

    /** Android's "group alert behaviour" values (Notification.GROUP_ALERT_*). */
    const val GROUP_ALERT_ALL = 0
    const val GROUP_ALERT_SUMMARY = 1
    const val GROUP_ALERT_CHILDREN = 2

    /** Android's "default" channel importance: the lowest that normally makes a sound. */
    const val IMPORTANCE_DEFAULT = 3

    /** What the listener knows about a notification that was just posted. */
    data class Posted(
        val ongoing: Boolean,
        val callOrAlarm: Boolean,
        /** Its channel's importance, or null if unknown. */
        val importance: Int?,
        val isSummary: Boolean,
        val inGroup: Boolean,
        val groupAlert: Int,
        /** The app asked for "alert only once" (e.g. a progress or edited notification). */
        val onlyAlertOnce: Boolean,
        /** This notification (same key) already alerted during this bedtime. */
        val alertedBefore: Boolean,
    )

    /**
     * Whether it would have made a sound or vibration without Do Not Disturb, as far as can be told:
     * the same checks Android does (silent channels, ongoing notifications, "alert once" updates,
     * which part of a bundle alerts). Calls and alarms are left to their own settings.
     */
    fun wouldAlert(n: Posted): Boolean = when {
        n.ongoing || n.callOrAlarm -> false
        n.importance != null && n.importance < IMPORTANCE_DEFAULT -> false
        n.isSummary && n.groupAlert == GROUP_ALERT_CHILDREN -> false
        !n.isSummary && n.inGroup && n.groupAlert == GROUP_ALERT_SUMMARY -> false
        n.onlyAlertOnce && n.alertedBefore -> false
        else -> true
    }

    /**
     * Why Do Not Disturb let a notification through, as far as the listener can tell, for the event
     * log. [category]: Notification.category ("alarm", "reminder"…); [overridesDnd]: its channel may
     * override Do Not Disturb (the phone's DND exceptions, "apps that can interrupt");
     * [alarmSound]: its channel plays as an alarm.
     */
    fun breakthroughReason(category: String?, overridesDnd: Boolean, alarmSound: Boolean): String = when {
        overridesDnd -> "it may override do not disturb (on the phone's dnd exceptions)"
        alarmSound || category == "alarm" -> "it counts as an alarm"
        category == "reminder" -> "reminders are allowed"
        category == "event" -> "calendar events are allowed"
        category == "msg" -> "messages are allowed"
        category == "call" -> "calls are allowed"
        else -> "reason unknown"
    }
}
