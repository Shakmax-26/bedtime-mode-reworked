package app.bedtimemode

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Hides notifications during bedtime by snoozing them until the session ends. Android itself
 * re-posts snoozed notifications when the snooze expires, so they all come back to the shade
 * in the morning with their original actions intact.
 *
 * After a session the listener also checks that everything really came back, and retries the
 * ones that didn't (see [releasePending]).
 */
class BedtimeListenerService : NotificationListenerService() {

    companion object {
        @Volatile
        private var instance: BedtimeListenerService? = null

        val isConnected get() = instance != null

        fun component(ctx: Context) = ComponentName(ctx, BedtimeListenerService::class.java)

        /**
         * Bring everything in [Prefs.pendingReturnKeys] back now, then run [whenBack] as soon as
         * it is all in the shade (see [Returns.canLift]). If the listener isn't connected, they
         * come back as soon as it reconnects, and [whenBack] runs after [Returns.LIFT_MAX_MS].
         */
        fun releasePending(ctx: Context, whenBack: (() -> Unit)? = null) {
            val svc = instance
            if (svc != null) {
                svc.release(attempt = 1)
                whenBack?.let { svc.awaitReturn(SystemClock.uptimeMillis(), 0L, it) }
            } else {
                EventLog.log(ctx, "release: listener not connected, will retry on reconnect")
                runCatching { requestRebind(component(ctx)) }
                whenBack?.let { Handler(Looper.getMainLooper()).postDelayed(it, Returns.LIFT_MAX_MS) }
            }
        }

        /** How often [awaitReturn] looks whether the released notifications are back. */
        private const val RETURN_POLL_MS = 50L

        /** After "hide system notifications" is switched off mid-session, release those now. */
        fun releaseSystem(ctx: Context) {
            val svc = instance ?: return
            val keys = Prefs(ctx).heldKeys.filter { svc.isSystemSource(History.pkgOf(it)) }
            svc.resnooze(keys, "system notifications")
        }

        /** Hold everything currently in the shade (called on session start / resync). */
        fun holdAll(ctx: Context) {
            val svc = instance
            if (svc != null) {
                svc.holdActive()
            } else {
                EventLog.log(ctx, "hold: listener not connected; requesting rebind")
                runCatching { requestRebind(component(ctx)) }
            }
        }

        /** Delay between a release and checking that everything came back. */
        private const val VERIFY_DELAY_MS = 15_000L

        /** The first check comes sooner, so copies of the ones that can't come back do too. */
        private const val FIRST_CHECK_MS = 4_000L
        private const val MAX_ATTEMPTS = 3

        /**
         * Snooze timer that brings hidden notifications back. Was 1 s; now practically instant
         * (Android may still take ~0.2 s to show them, while it lets its assistant sort them).
         */
        private const val FAST_RETURN_MS = 50L

        /** Debug builds: puts a hidden test notification back in the shade during bedtime ([ReturnTest]). */
        fun showForTest(keys: Collection<String>) {
            instance?.resnooze(keys, "test notifications")
        }

        /** Debug builds: which notifications Android has hidden now ([ReturnTest]). */
        fun hiddenForTest(): Set<String> = instance?.snoozedKeys().orEmpty()

        /** Channel of debug-only test notifications (see DebugNotifyReceiver). */
        const val DEBUG_TEST_CHANNEL = "debug_test"
    }

    private val handler by lazy { Handler(mainLooper) }

    // ---------- Lifecycle ----------

    override fun onListenerConnected() {
        instance = this
        getSystemService(AudioManager::class.java).run {
            alarmPlaying = activePlaybackConfigurations.any { it.isRingingAlarm() }
            registerAudioPlaybackCallback(playbackCallback, handler)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                stopModeListener()
                val svc = this@BedtimeListenerService
                val l = AudioManager.OnModeChangedListener { mode ->
                    RepeatCalls.onAudioModeChanged(svc, mode) { runCatching { svc.activeNotifications.toList() }.getOrDefault(emptyList()) }
                }
                addOnModeChangedListener(mainExecutor, l)
                modeListener = l
            }
        }
        EventLog.log(this, "listener connected")
        val p = Prefs(this)
        Power.watch(this, p.whileCharging)
        Causes.watch(this)
        when {
            Bedtime.evaluate(p).active != p.appliedActive -> Bedtime.sync(this, "listener-connected")
            p.appliedActive -> holdActive()
            p.pendingReturnKeys.isNotEmpty() -> release(attempt = 1)
        }
    }

    override fun onListenerDisconnected() {
        instance = null
        runCatching { getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(playbackCallback) }
        stopModeListener()
        EventLog.log(this, "listener disconnected; requesting rebind")
        runCatching { requestRebind(component(this)) }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        handler.removeCallbacksAndMessages(null)
        runCatching { getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(playbackCallback) }
        stopModeListener()
        super.onDestroy()
    }

    /** Do Not Disturb went off ("all" = nothing filtered): ColorOS also drops our grey modes. */
    override fun onInterruptionFilterChanged(interruptionFilter: Int) {
        if (interruptionFilter == INTERRUPTION_FILTER_ALL) {
            // Let the system finish switching modes off first.
            handler.postDelayed({ Dnd.onDndTurnedOff(this) }, 500)
        }
    }

    // ---------- Incoming notifications ----------

    /** Debug builds: our own test notifications (DebugNotifyReceiver) are treated like any app's. */
    private fun isOwn(sbn: StatusBarNotification) =
        sbn.packageName == packageName && !(BuildConfig.DEBUG && sbn.notification.channelId == DEBUG_TEST_CHANNEL)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (isOwn(sbn)) return
        Causes.onPosted(this, sbn)
        val p = Prefs(this)
        // Group chats are remembered for the "Messages from" group picker, bedtime on or off.
        runCatching { Messages.recordSeen(this, sbn, p) }.onFailure { Log.w(TAG, "seen groups: ${it.message}") }
        val st = Bedtime.evaluate(p)
        // Self-heal if an alarm was missed (e.g. the app got killed by the OEM).
        if (st.active != p.appliedActive) Bedtime.sync(this, "listener-drift")
        if ((st.active || st.waiting) && p.endOnAlarm && isRingingAlarm(sbn)) {
            onAlarmRinging("notification from ${sbn.packageName}")
            return
        }
        RepeatCalls.onPosted(this, sbn, st, p)
        if (st.active && st.endsAt != null) {
            if (hold(sbn, st.endsAt, p, posted = true)) StatusNotification.update(this, st, p)
            else alertAllowedApp(sbn, p)
        } else {
            Returns.returned(this, p, sbn.key)
            LostCopies.originalBack(this, sbn)
        }
    }

    /**
     * "Apps that can still notify" set to Vibrate or Sound: make it although the phone is muted,
     * if Android would have (see [AppAlerts.wouldAlert]). For every allowed app, notes it when
     * the app got past Do Not Disturb with its own sound ([noteBreakthrough]).
     */
    private fun alertAllowedApp(sbn: StatusBarNotification, p: Prefs) {
        if (sbn.packageName !in p.allowedPackages) return
        val mode = p.allowedAppAlerts[sbn.packageName] ?: AppAlert.SILENT
        val n = sbn.notification
        val ranking = runCatching { Ranking().takeIf { currentRanking.getRanking(sbn.key, it) } }.getOrNull()
        val posted = AppAlerts.Posted(
            ongoing = sbn.isOngoing || n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
            callOrAlarm = n.category == Notification.CATEGORY_CALL || n.category == Notification.CATEGORY_ALARM,
            importance = ranking?.importance,
            isSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            inGroup = n.group != null,
            groupAlert = n.groupAlertBehavior,
            onlyAlertOnce = n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0,
            alertedBefore = sbn.key in appAlerted,
        )
        // Alarms included here: they get through Do Not Disturb with their own sound.
        if (AppAlerts.wouldAlert(posted.copy(callOrAlarm = false))) noteBreakthrough(sbn, ranking, p)
        if (mode == AppAlert.SILENT || !AppAlerts.wouldAlert(posted)) return
        appAlerted += sbn.key
        Chime.play(this, p, "allowed app ${sbn.packageName}", vibrateOnly = mode == AppAlert.VIBRATE)
    }

    /** Allowed-app notifications that already alerted this bedtime (for "alert only once"). */
    private val appAlerted = HashSet<String>()

    /** Allowed apps whose notification got through Do Not Disturb this night (logged once each). */
    private val brokeThrough = HashSet<String>()

    /**
     * Do Not Disturb keeps an allowed app's own sound and vibration off; [Chime] plays ours for
     * Vibrate / Sound. If Android says this notification got through anyway, the app made its own
     * sound or vibration (so Silent wasn't silent): note why in the event log, once per app and
     * night, with the phone's Do Not Disturb rules at that moment. No notification text.
     */
    private fun noteBreakthrough(sbn: StatusBarNotification, ranking: Ranking?, p: Prefs) {
        if (ranking == null || !ranking.matchesInterruptionFilter()) return
        val now = System.currentTimeMillis()
        // Muting is off, or lifted for a moment on purpose: nothing unexpected.
        if (!p.useDnd || Chime.chiming(p, now) || RepeatCalls.ringingThrough(p, now)) return
        if (!brokeThrough.add(sbn.packageName)) return
        val ch = ranking.channel
        val why = AppAlerts.breakthroughReason(
            category = sbn.notification.category,
            overridesDnd = ch?.canBypassDnd() == true,
            alarmSound = ch?.audioAttributes?.usage == AudioAttributes.USAGE_ALARM,
        )
        val rules = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { getSystemService(NotificationManager::class.java).consolidatedNotificationPolicy.toString() }.getOrNull()
        } else null
        EventLog.log(
            this,
            "allowed app ${sbn.packageName} got through do not disturb: $why " +
                "(category ${sbn.notification.category ?: "none"}, channel vibrates=${ch?.shouldVibrate()}); phone's dnd rules now: $rules",
        )
    }

    /** Called with the reason; the default goes on to the one below. */
    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (!isOwn(sbn)) {
            val p = Prefs(this)
            Causes.onRemoved(this, p, sbn, reason)
            if (Returns.seenByUser(reason, shown = sbn.key in shown)) Returns.seen(this, p, sbn.key)
        }
        if (BuildConfig.DEBUG && reason != REASON_SNOOZED) ReturnTest.onRemoved(this, sbn.key, reason)
        super.onNotificationRemoved(sbn, rankingMap, reason)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        appAlerted.remove(sbn.key)
        if (sbn.packageName != packageName) RepeatCalls.onRemoved(this, sbn, Prefs(this))
        // An allowed chat went away (read, dismissed): hide its bundle header again if no other
        // allowed chat of that bundle is left, so the header can't show the hidden chats.
        if (shown.remove(sbn.key) != null) {
            val p = Prefs(this)
            val st = Bedtime.evaluate(p)
            if (st.active && st.endsAt != null && Messages.inUse(p)) hideLonelySummary(sbn, st.endsAt, p)
        }
        // If the user swipes our status notification away while bedtime is on, put it back.
        if (sbn.packageName == packageName && sbn.id == StatusNotification.ID) {
            val p = Prefs(this)
            val st = Bedtime.evaluate(p)
            if (st.active) StatusNotification.update(this, st, p)
        }
    }

    // ---------- Holding ----------

    fun holdActive() {
        val p = Prefs(this)
        val st = Bedtime.evaluate(p)
        val endsAt = st.endsAt
        if (!st.active || endsAt == null) return
        val all = runCatching { activeNotifications }.getOrNull() ?: return
        if (p.endOnAlarm && (alarmPlaying || all.any { isRingingAlarm(it) })) {
            onAlarmRinging("already ringing")
            return
        }
        if (p.sessionStartedAt != messagesSession) {
            messagesSession = p.sessionStartedAt
            shown.clear(); watched.clear(); lastChimed.clear(); verdicts.clear(); appAlerted.clear(); brokeThrough.clear()
        }
        var any = false
        // Chats first, bundle headers last: a header is only hidden once it's known that none of
        // its chats is an allowed message (see [hold]).
        for (sbn in all.sortedBy { Messages.isSummary(it) }) {
            if (!p.hideExisting && sbn.postTime < p.sessionStartedAt && sbn.key !in p.heldKeys) continue
            any = hold(sbn, endsAt, p) || any
        }
        if (any) StatusNotification.update(this, st, p)
    }

    private fun shouldHold(sbn: StatusBarNotification, p: Prefs): Boolean {
        val n = sbn.notification
        return when {
            isOwn(sbn) -> false
            BuildConfig.DEBUG && ReturnTest.isShowing(sbn.key) -> false
            sbn.packageName in p.allowedPackages -> false
            !p.hideSystem && isSystemSource(sbn.packageName) -> false
            sbn.isOngoing -> false
            n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0 -> false
            n.category == Notification.CATEGORY_CALL -> false
            n.category == Notification.CATEGORY_ALARM -> false
            else -> true
        }
    }

    private val systemCache = HashMap<String, Boolean>()

    /**
     * "System" = Android itself, System UI, or a preinstalled system package without a launcher
     * icon (background services like battery, hotspot, USB). Preinstalled apps you open yourself
     * (Gmail, Calendar…) count as normal apps.
     */
    fun isSystemSource(pkg: String): Boolean = systemCache.getOrPut(pkg) {
        if (pkg == "android" || pkg == "com.android.systemui") return@getOrPut true
        val info = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@getOrPut false
        val preinstalled = info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
        preinstalled && packageManager.getLaunchIntentForPackage(pkg) == null
    }

    /** Longest single snooze; manual "until off" sessions are released explicitly on stop. */
    private val maxSnoozeMs = 7L * 24 * 60 * 60_000

    /**
     * @return true if the notification was snoozed. [posted]: it just arrived (not a re-check of
     * the shade), so an allowed message may play its sound.
     */
    private fun hold(sbn: StatusBarNotification, endsAt: Long, p: Prefs, posted: Boolean = false): Boolean {
        if (!shouldHold(sbn, p)) return false
        val now = System.currentTimeMillis()
        val remaining = endsAt - now
        if (remaining < 5_000) return false
        var duration = minOf(remaining, maxSnoozeMs)

        // "Messages from": only for listed messaging apps that are switched on, and only when some
        // message can come through at all. Everything else is hidden exactly as before.
        val message = Messages.inUse(p) && Messages.isEnabled(this, p, sbn.packageName)
        val summary = message && Messages.isSummary(sbn)
        var wasShown = false
        if (summary) {
            // Hiding a bundle header hides every chat under it: never while an allowed one shows.
            if (hasShownChild(sbn)) return false
        } else if (message) {
            val d = Messages.check(this, sbn, p)
            logDecision(sbn, d)
            wasShown = shown.remove(sbn.key) != null
            when (d.verdict) {
                MessageRules.Verdict.SHOW -> {
                    shown[sbn.key] = sbn.groupKey
                    watched.remove(sbn.key)
                    // The sender's own Silent / Vibrate / Sound, or the one for all allowed messages.
                    val alert = if (posted) Messages.alertFor(p, d.chimeBy) else AppAlert.SILENT
                    if (alert != AppAlert.SILENT && MessageRules.shouldChime(d.chimeAt, lastChimed[sbn.key], p.sessionStartedAt, now)) {
                        lastChimed[sbn.key] = d.chimeAt!!
                        Chime.play(this, p, "allowed message (${sbn.packageName})", vibrateOnly = alert == AppAlert.VIBRATE)
                    }
                    return false
                }
                // Updates to a hidden notification reach nobody (Android applies them silently),
                // so an allowed group waiting for an allowed contact is hidden in short steps and
                // checked again each time it comes back.
                MessageRules.Verdict.WATCH -> {
                    watched[sbn.key] = sbn.groupKey
                    duration = minOf(duration, Messages.WATCH_MS)
                }
                MessageRules.Verdict.HOLD -> watched.remove(sbn.key)
            }
        }
        val ok = runCatching { snoozeNotification(sbn.key, duration) }
            .onSuccess { Returns.held(this, p, sbn, duration) }
            .onFailure { EventLog.log(this, "snooze failed for ${sbn.key}: ${it.message}") }
            .isSuccess
        if (ok && summary) rewatch(sbn.groupKey, remaining)
        if (ok && wasShown) hideLonelySummary(sbn, endsAt, p)
        return ok
    }

    // ---------- Messages from (see [Messages]) ----------

    /** Allowed chats showing now: key -> bundle (group key). */
    private val shown = HashMap<String, String>()

    /** Allowed groups waiting for an allowed contact, hidden in [Messages.WATCH_MS] steps. */
    private val watched = HashMap<String, String>()

    /** Newest message time that played a sound, per chat, so each message chimes once. */
    private val lastChimed = HashMap<String, Long>()

    /** Last decision per chat, so the event log only notes changes. */
    private val verdicts = HashMap<String, MessageRules.Verdict>()

    private var messagesSession = 0L

    /** Whether an allowed chat of [summary]'s bundle is in the shade right now. */
    private fun hasShownChild(summary: StatusBarNotification): Boolean {
        if (shown.values.none { it == summary.groupKey }) return false
        // Can't tell: hide (the safe side).
        val active = runCatching { activeNotifications }.getOrNull() ?: return false
        return active.any { it.key != summary.key && it.key in shown && it.groupKey == summary.groupKey }
    }

    /** [child] is no longer shown: hide its bundle header if no allowed chat of the bundle is left. */
    private fun hideLonelySummary(child: StatusBarNotification, endsAt: Long, p: Prefs) {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        if (active.any { it.key != child.key && it.key in shown && it.groupKey == child.groupKey }) return
        active.firstOrNull { it.packageName == child.packageName && it.groupKey == child.groupKey && Messages.isSummary(it) }
            ?.let { hold(it, endsAt, p) }
    }

    /**
     * Hiding a bundle header also hid its waiting groups until morning: put them back on short
     * steps. (Re-hiding an already hidden notification just replaces its timer.)
     */
    private fun rewatch(groupKey: String, remaining: Long) {
        for ((key, group) in watched) {
            if (group == groupKey) runCatching { snoozeNotification(key, minOf(remaining, Messages.WATCH_MS)) }
        }
    }

    /** Event log: the app, a hash of the chat (never names or text), and the outcome when it changes. */
    private fun logDecision(sbn: StatusBarNotification, d: MessageRules.Decision) {
        if (verdicts.put(sbn.key, d.verdict) == d.verdict) return
        val chat = sbn.key.hashCode().toUInt().toString(16)
        EventLog.log(this, "message from ${sbn.packageName} (chat $chat): ${d.verdict.name.lowercase()}, ${d.reason}")
    }

    // ---------- Bringing them back ----------

    private fun activeKeys(): Set<String>? =
        runCatching { activeNotifications.mapTo(HashSet()) { it.key } }.getOrNull()

    /**
     * Android has no public "unsnooze", but re-snoozing a snoozed notification replaces its timer,
     * so with a tiny one it returns to the shade at once. Android's own timer (an exact alarm of
     * the system, which has no minimum delay) brings it back; [ms] must be above 0.
     */
    private fun resnooze(keys: Collection<String>, what: String, ms: Long = FAST_RETURN_MS) {
        if (keys.isEmpty()) return
        var ok = 0
        for (k in keys) {
            runCatching { snoozeNotification(k, ms) }.onSuccess { ok++ }
                .onFailure { EventLog.log(this, "release failed for $k: ${it.message}") }
        }
        EventLog.log(this, "released $ok/${keys.size} $what")
    }

    /**
     * Release whatever hasn't come back yet, then check again a little later. Anything already
     * in the shade counts as back (in case its "posted" callback was missed). Once Android hides
     * none of the rest any more (or after [MAX_ATTEMPTS]) they won't come back: they were removed
     * while hidden (see [Causes]), and they get a copy instead (see [LostCopies]).
     */
    private fun release(attempt: Int, run: Int = ++releaseRun) {
        // A newer release took over (unplugged, plugged in, unplugged again): its checks count.
        if (run != releaseRun) return
        val p = Prefs(this)
        if (p.appliedActive) return // a new session started; they'll come back after that one
        val active = activeKeys() ?: return
        for (k in p.pendingReturnKeys intersect active) Returns.returned(this, p, k)
        val todo = p.pendingReturnKeys
        if (todo.isEmpty()) {
            if (attempt > 1) EventLog.log(this, "all back after ${attempt - 1} release(s)")
            return
        }
        if (attempt > MAX_ATTEMPTS || attempt > 1 && Returns.gone(todo, snoozedKeys())) {
            Returns.lost(this, p, todo, runCatching { activeNotifications.toList() }.getOrDefault(emptyList()), listedAtRelease)
            return
        }
        if (attempt == 1) {
            val hidden = runCatching { snoozedNotifications?.filter { it.key in todo } }.getOrNull().orEmpty()
            LostCopies.refresh(this, hidden)
            listedAtRelease = hidden.mapTo(HashSet()) { it.key }
        }
        // Retries use the old 1 s timer, in case a phone ever ignores a timer that short.
        resnooze(todo, "notifications (attempt $attempt)", if (attempt == 1) FAST_RETURN_MS else 1_000)
        if (attempt == 1) LostCopies.logChanged(this)
        handler.postDelayed({ release(attempt + 1, run) }, if (attempt == 1) FIRST_CHECK_MS else VERIFY_DELAY_MS)
    }

    /** What Android still had hidden when the last release began (see [Returns.lost]). */
    private var listedAtRelease: Set<String> = emptySet()

    /** Numbers releases; the retries of an older one stop once a newer one starts (see [release]). */
    private var releaseRun = 0

    /**
     * After a release: run [then] (lift Do Not Disturb) once the released notifications are back
     * in the shade, so none of them makes its sound (see [Returns.canLift]). [arrivingSince]: when
     * none was hidden any more (0 = not yet).
     */
    private fun awaitReturn(started: Long, arrivingSince: Long, then: () -> Unit) {
        val now = SystemClock.uptimeMillis()
        val p = Prefs(this)
        // A new night started meanwhile: nothing to wait for ([then] checks that itself).
        val a = if (p.appliedActive) Returns.Arrival.BACK
        else Returns.arrival(p.pendingReturnKeys, activeKeys(), snoozedKeys())
        val since = if (a == Returns.Arrival.ARRIVING) arrivingSince.takeIf { it > 0 } ?: now else 0L
        if (Returns.canLift(a, now - started, if (since > 0) now - since else 0)) {
            EventLog.log(this, "do not disturb lifted ${now - started} ms after the release (${a.name.lowercase()})")
            then()
            return
        }
        handler.postDelayed({ awaitReturn(started, since, then) }, RETURN_POLL_MS)
    }

    private fun snoozedKeys(): Set<String>? =
        runCatching { snoozedNotifications?.mapTo(HashSet()) { it.key } }.getOrNull()

    // ---------- Ending on alarm ----------

    /**
     * ColorOS's Clock posts no notification while ringing (it shows its own pop-up card), so we
     * also watch for anything starting to play with alarm usage. The list is anonymous (no
     * package), which is fine: "any alarm" is what ends bedtime.
     */
    private var alarmPlaying = false
    /** Ringing -> in a call: a call that rang through was answered (see [RepeatCalls]). */
    private var modeListener: Any? = null // AudioManager.OnModeChangedListener, Android 12+

    private fun stopModeListener() {
        val l = modeListener ?: return
        modeListener = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { getSystemService(AudioManager::class.java).removeOnModeChangedListener(l as AudioManager.OnModeChangedListener) }
        }
    }

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            val playing = configs.any { it.isRingingAlarm() }
            if (playing && !alarmPlaying) onAlarmRinging("alarm sound")
            alarmPlaying = playing
        }
    }

    /**
     * The list also holds idle/paused players, so only count alarm-usage players that are
     * playing. The state getter is a system API, but toString() carries "state:started";
     * if a future Android drops that, fall back to counting any alarm-usage player.
     */
    private fun AudioPlaybackConfiguration.isRingingAlarm(): Boolean {
        if (audioAttributes.usage != AudioAttributes.USAGE_ALARM) return false
        val text = toString()
        return "state:" !in text || "state:started" in text
    }

    /**
     * An alarm that is ringing right now: category ALARM plus a full-screen ringing screen or an
     * ongoing flag. "Upcoming alarm" / "snoozed" reminders have neither, so they don't count.
     */
    private fun isRingingAlarm(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        return sbn.packageName != packageName &&
            n.category == Notification.CATEGORY_ALARM &&
            (n.fullScreenIntent != null || sbn.isOngoing)
    }

    private fun onAlarmRinging(source: String) {
        val p = Prefs(this)
        // Also while waiting for the charger: plugging in after the alarm must not start it again.
        if (!p.endOnAlarm || !Bedtime.evaluate(p).let { it.active || it.waiting }) return
        EventLog.log(this, "alarm ringing ($source); ending bedtime")
        // We may be inside Bedtime.sync(); end the session after it finishes.
        handler.post { Bedtime.stopForAlarm(this) }
    }
}
