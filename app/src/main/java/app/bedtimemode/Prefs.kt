package app.bedtimemode

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.time.DayOfWeek

enum class OverrideMode { NONE, ON, OFF }

/** All persisted state. Plain SharedPreferences: small, synchronous, readable from any component. */
class Prefs(context: Context) {
    internal val app: Context = context.applicationContext
    val sp: SharedPreferences =
        app.getSharedPreferences("bedtime", Context.MODE_PRIVATE)

    // --- Schedule ---
    var scheduleEnabled: Boolean
        get() = sp.getBoolean("schedule_enabled", true)
        set(v) = sp.edit { putBoolean("schedule_enabled", v) }

    /** Minutes after midnight. */
    var startMinute: Int
        get() = sp.getInt("start_minute", 23 * 60)
        set(v) = sp.edit { putInt("start_minute", v) }

    var endMinute: Int
        get() = sp.getInt("end_minute", 7 * 60)
        set(v) = sp.edit { putInt("end_minute", v) }

    /** Days on which a bedtime session STARTS. */
    var days: Set<DayOfWeek>
        get() = sp.getStringSet("days", null)?.mapNotNull { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }?.toSet()
            ?: DayOfWeek.entries.toSet()
        set(v) = sp.edit { putStringSet("days", v.map { it.name }.toSet()) }

    /** The schedule only runs while the phone is on the charger (see [Power]). */
    var whileCharging: Boolean
        get() = sp.getBoolean("while_charging", false)
        set(v) = sp.edit { putBoolean("while_charging", v) }

    // --- Options ---
    var useDnd: Boolean
        get() = sp.getBoolean("use_dnd", true)
        set(v) = sp.edit { putBoolean("use_dnd", v) }

    /**
     * Whose calls ring through while muted. Before 1.4 one switch, "allow_calls", meant starred
     * contacts + repeat callers: until the new settings are saved, they follow it, so an update
     * changes nothing.
     */
    var callsFrom: CallsFrom
        get() = sp.getString("calls_from", null)?.let { runCatching { CallsFrom.valueOf(it) }.getOrNull() }
            ?: if (legacyAllowCalls) CallsFrom.STARRED else CallsFrom.NOBODY
        set(v) = sp.edit { putString("calls_from", v.name) }

    /** Anyone who calls twice within 20 minutes rings through (see [RepeatCalls]). */
    var repeatCallers: Boolean
        get() = sp.getBoolean("repeat_callers", legacyAllowCalls)
        set(v) = sp.edit { putBoolean("repeat_callers", v) }

    /** [callsFrom] was picked in the new "Calls from" screen (not just carried over). */
    val callsFromPicked get() = sp.contains("calls_from")

    private val legacyAllowCalls get() = sp.getBoolean("allow_calls", true)

    /** Contacts picked for [CallsFrom.CHOSEN]. */
    var chosenContacts: List<ChosenContact>
        get() = ChosenContact.listFrom(sp.getString("chosen_contacts", null))
        set(v) = sp.edit { putString("chosen_contacts", ChosenContact.listToJson(v)) }

    // --- Messages from (see [Messages]) ---
    /** Whose messages still show during bedtime. Nobody until picked, so an update changes nothing. */
    var messagesFrom: MessagesFrom
        get() = sp.getString("messages_from", null)?.let { runCatching { MessagesFrom.valueOf(it) }.getOrNull() }
            ?: MessagesFrom.NOBODY
        set(v) = sp.edit { putString("messages_from", v.name) }

    /** [messagesFrom] was picked in the "Messages from" screen. */
    val messagesFromPicked get() = sp.contains("messages_from")

    /** Contacts picked for [MessagesFrom.CHOSEN] (separate from the calls list). */
    var messagesChosen: List<ChosenContact>
        get() = ChosenContact.listFrom(sp.getString("messages_chosen", null))
        set(v) = sp.edit { putString("messages_chosen", ChosenContact.listToJson(v)) }

    /** Listed messaging apps the user switched off. */
    var messageAppsOff: Set<String>
        get() = sp.getStringSet("message_apps_off", emptySet())!!.toSet()
        set(v) = sp.edit { putStringSet("message_apps_off", v) }

    /** Other apps the user added to the messaging apps. */
    var messageAppsExtra: Set<String>
        get() = sp.getStringSet("message_apps_extra", emptySet())!!.toSet()
        set(v) = sp.edit { putStringSet("message_apps_extra", v) }

    /** Group chats that may come through. */
    var allowedGroups: List<AllowedGroup>
        get() = AllowedGroup.listFrom(sp.getString("allowed_groups", null))
        set(v) = sp.edit { putString("allowed_groups", AllowedGroup.listToJson(v)) }

    /** Group chats seen in notifications (name + chat ID only), for the group picker. */
    var seenGroups: List<SeenGroup>
        get() = SeenGroup.listFrom(sp.getString("seen_groups", null))
        set(v) = sp.edit { putString("seen_groups", SeenGroup.listToJson(v)) }

    /**
     * What an allowed message does while muted (see [Chime]), for everyone allowed except chosen
     * contacts with their own choice ([messageContactAlerts]). Sound until changed; carried over
     * from the old "Play sound for allowed messages" switch (off = Silent).
     */
    var messageAlert: AppAlert
        get() = sp.getString("message_alert", null)?.let { runCatching { AppAlert.valueOf(it) }.getOrNull() }
            ?: if (sp.getBoolean("message_sound", true)) AppAlert.SOUND else AppAlert.SILENT
        set(v) = sp.edit { putString("message_alert", v.name) }

    /**
     * Silent / Vibrate / Sound per person in [messagesChosen], by their stored number. Someone
     * without an entry follows [messageAlert].
     */
    var messageContactAlerts: Map<String, AppAlert>
        get() = AppAlerts.parse(sp.getStringSet("message_contact_alerts", emptySet())!!)
        set(v) = sp.edit { putStringSet("message_contact_alerts", AppAlerts.toEntries(v, default = null)) }

    /** Muting is lifted until then to play the sound of an allowed message (see [Chime]). */
    var chimeUntil: Long
        get() = sp.getLong("chime_until", 0L)
        set(v) = sp.edit { putLong("chime_until", v) }

    /** End the session as soon as an alarm starts ringing (any clock app). */
    var endOnAlarm: Boolean
        get() = sp.getBoolean("end_on_alarm", false)
        set(v) = sp.edit { putBoolean("end_on_alarm", v) }

    /** Black & white screen during sessions started by the schedule. */
    var greyOnSchedule: Boolean
        get() = sp.getBoolean("grey_on_schedule", false)
        set(v) = sp.edit { putBoolean("grey_on_schedule", v) }

    /** Black & white screen when bedtime is turned on by hand (tile / app / notification). */
    var greyOnManual: Boolean
        get() = sp.getBoolean("grey_on_manual", false)
        set(v) = sp.edit { putBoolean("grey_on_manual", v) }

    /** Also hide notifications already in the shade when bedtime starts. */
    var hideExisting: Boolean
        get() = sp.getBoolean("hide_existing", true)
        set(v) = sp.edit { putBoolean("hide_existing", v) }

    /**
     * A notification its app took back while it was hidden comes back as a copy even if that app
     * was opened meanwhile (see [LostCopies]). Off: opening the app counts as having read it.
     */
    var bringBackOpened: Boolean
        get() = sp.getBoolean("bring_back_opened", true)
        set(v) = sp.edit { putBoolean("bring_back_opened", v) }

    /** Also hide notifications from Android itself and background system services. */
    var hideSystem: Boolean
        get() = sp.getBoolean("hide_system", true)
        set(v) = sp.edit { putBoolean("hide_system", v) }

    /** Show the ongoing "Bedtime is on" notification while active. */
    var showStatusNotification: Boolean
        get() = sp.getBoolean("show_status_notification", true)
        set(v) = sp.edit { putBoolean("show_status_notification", v) }

    /** Add "· N hidden" to the status notification. Off by default (ColorOS 16 didn't show it). */
    var showHiddenCount: Boolean
        get() = sp.getBoolean("show_hidden_count", false)
        set(v) = sp.edit { putBoolean("show_hidden_count", v) }

    var allowedPackages: Set<String>
        get() = sp.getStringSet("allowed_packages", emptySet())!!.toSet()
        set(v) = sp.edit { putStringSet("allowed_packages", v) }

    /** Sound or vibration per allowed app while muted (see [AppAlert]); missing = Silent. */
    var allowedAppAlerts: Map<String, AppAlert>
        get() = AppAlerts.parse(sp.getStringSet("allowed_app_alerts", emptySet())!!)
        set(v) = sp.edit { putStringSet("allowed_app_alerts", AppAlerts.toEntries(v)) }

    // --- Manual override ---
    var overrideMode: OverrideMode
        get() = runCatching { OverrideMode.valueOf(sp.getString("override_mode", "NONE")!!) }.getOrDefault(OverrideMode.NONE)
        set(v) = sp.edit { putString("override_mode", v.name) }

    var overrideUntil: Long
        get() = sp.getLong("override_until", 0L)
        set(v) = sp.edit { putLong("override_until", v) }

    fun setOverride(mode: OverrideMode, until: Long) = sp.edit {
        putString("override_mode", mode.name)
        putLong("override_until", until)
    }

    fun clearOverride() = setOverride(OverrideMode.NONE, 0L)

    // --- Runtime bookkeeping ---
    /** Whether the engine last applied the "active" state (used to detect transitions). */
    var appliedActive: Boolean
        get() = sp.getBoolean("applied_active", false)
        set(v) = sp.edit { putBoolean("applied_active", v) }

    var sessionStartedAt: Long
        get() = sp.getLong("session_started_at", 0L)
        set(v) = sp.edit { putLong("session_started_at", v) }

    var sessionEndsAt: Long
        get() = sp.getLong("session_ends_at", 0L)
        set(v) = sp.edit { putLong("session_ends_at", v) }

    /** End of the scheduled window in which the current charging session began. */
    var chargingUntil: Long
        get() = sp.getLong("charging_until", 0L)
        set(v) = sp.edit { putLong("charging_until", v) }

    /** A ringing alarm keeps scheduled charging bedtime off until this window ends. */
    var alarmSuppressedUntil: Long
        get() = sp.getLong("alarm_suppressed_until", 0L)
        set(v) = sp.edit { putLong("alarm_suppressed_until", v) }

    /** Keys of notifications snoozed in the current session (unique, so re-holds don't double count). */
    var heldKeys: Set<String>
        get() = sp.getStringSet("held_keys", emptySet())!!.toSet()
        set(v) = sp.edit { putStringSet("held_keys", v) }

    /**
     * "Only while charging": a night interrupted by unplugging continues as the same night in
     * [History] when the charger is back. [nightEndsAt] is set only during such a break.
     */
    var nightStartedAt: Long
        get() = sp.getLong("night_started_at", 0L)
        set(v) = sp.edit { putLong("night_started_at", v) }

    var nightEndsAt: Long
        get() = sp.getLong("night_ends_at", 0L)
        set(v) = sp.edit { putLong("night_ends_at", v) }

    /** Everything hidden so far tonight, before the current session. */
    var nightKeys: Set<String>
        get() = sp.getStringSet("night_keys", emptySet())!!.toSet()
        set(v) = sp.edit { putStringSet("night_keys", v) }

    /** Keys held in the last finished session that haven't come back to the shade yet. */
    var pendingReturnKeys: Set<String>
        get() = sp.getStringSet("pending_return_keys", emptySet())!!.toSet()
        set(v) = sp.edit { putStringSet("pending_return_keys", v) }

    /** Apps updated or closed by force while they had hidden notifications (see [Causes]): the last time. */
    var appResets: Map<String, Causes.Cause>
        get() = sp.getStringSet("app_resets", emptySet())!!
            .mapNotNull { e -> Causes.Cause.parse(e.substringAfter('|'))?.let { e.substringBefore('|') to it } }.toMap()
        set(v) = sp.edit { putStringSet("app_resets", v.map { "${it.key}|${it.value}" }.toSet()) }

    /** JSON array of finished sessions, newest first. See [History]. */
    var historyJson: String
        get() = sp.getString("history", "[]")!!
        set(v) = sp.edit { putString("history", v) }

    /** Main screen look: false = classic Material cards, true = "fancy" dial + tiles. */
    var fancyUi: Boolean
        get() = sp.getBoolean("fancy_ui", false)
        set(v) = sp.edit { putBoolean("fancy_ui", v) }

    /** Accent colour id for the Fancy look (see ui/Fancy.kt `Accents`); null = default (blue). */
    var fancyAccent: String?
        get() = sp.getString("fancy_accent", null)
        set(v) = sp.edit { putString("fancy_accent", v) }

    // --- Onboarding / updates ---
    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) = sp.edit { putBoolean("onboarding_done", v) }

    /** "Not now" on the usage-access pop-up (shown to users who set up before 1.4.1). */
    var usageAskLaterAt: Long
        get() = sp.getLong("usage_ask_later_at", 0L)
        set(v) = sp.edit { putLong("usage_ask_later_at", v) }

    var lastUpdateCheck: Long
        get() = sp.getLong("last_update_check", 0L)
        set(v) = sp.edit { putLong("last_update_check", v) }

    var availableUpdateJson: String?
        get() = sp.getString("available_update", null)
        set(v) = sp.edit { putString("available_update", v) }

    /** "Later" on the update pop-up: which version, and when (it stays quiet for a week). */
    var updateLaterVersion: String?
        get() = sp.getString("update_later_version", null)
        set(v) = sp.edit { putString("update_later_version", v) }

    var updateLaterAt: Long
        get() = sp.getLong("update_later_at", 0L)
        set(v) = sp.edit { putLong("update_later_at", v) }

    var notifiedVersion: String?
        get() = sp.getString("notified_version", null)
        set(v) = sp.edit { putString("notified_version", v) }

    var notifiedAt: Long
        get() = sp.getLong("notified_at", 0L)
        set(v) = sp.edit { putLong("notified_at", v) }

    var zenRuleId: String?
        get() = sp.getString("zen_rule_id", null)
        set(v) = sp.edit { putString("zen_rule_id", v) }

    // --- Calls (see [RepeatCalls]) ---
    /** JSON object: caller id -> time of their last call, kept for [RepeatCalls.WINDOW_MS]. */
    var recentCallsJson: String?
        get() = sp.getString("recent_calls", null)
        set(v) = sp.edit { putString("recent_calls", v) }

    /** Key of the repeat call currently ringing through (muting lifted), if any. */
    var ringThroughKey: String?
        get() = sp.getString("ring_through_key", null)
        set(v) = sp.edit { putString("ring_through_key", v) }

    var ringThroughUntil: Long
        get() = sp.getLong("ring_through_until", 0L)
        set(v) = sp.edit { putLong("ring_through_until", v) }

    // --- Grey screen tile (independent of bedtime) ---
    /** The user wants the grey screen on (from the tile). The system rule is the actual state. */
    var greyScreenOn: Boolean
        get() = sp.getBoolean("grey_screen_on", false)
        set(v) = sp.edit { putBoolean("grey_screen_on", v) }

    var greyRuleId: String?
        get() = sp.getString("grey_rule_id", null)
        set(v) = sp.edit { putString("grey_rule_id", v) }
}
