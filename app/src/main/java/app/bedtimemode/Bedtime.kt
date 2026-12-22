package app.bedtimemode

import android.content.Context
import android.util.Log
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

const val TAG = "BedtimeMode"

data class Status(
    val active: Boolean,
    /** When the current session ends (only when active). */
    val endsAt: Long?,
    /** Next moment the state may flip (end of session, or next start). */
    val nextChangeAt: Long?,
    val manual: Boolean,
    /** When bedtime next turns on by schedule (only when off). After "Turn off for tonight"
     *  this is tomorrow's start, not the end of the pause. */
    val nextStartAt: Long? = null,
    /** A scheduled night is running, but it waits for the charger ("Only while charging"). */
    val waiting: Boolean = false,
)

/**
 * The engine. Everything funnels into [sync], which is idempotent: it evaluates the desired
 * state, applies DND, asks the listener to hold notifications, and schedules the next wake-up.
 */
object Bedtime {

    /** Manual "until you turn it off" marker for [Prefs.overrideUntil]. */
    const val FOREVER = Long.MAX_VALUE

    fun config(p: Prefs) = ScheduleConfig(p.scheduleEnabled, p.startMinute, p.endMinute, p.days)

    private fun zoned(ms: Long): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

    fun evaluate(p: Prefs, now: Long = System.currentTimeMillis()): Status {
        val st = evaluate(config(p), p.overrideMode, p.overrideUntil, zoned(now))
        if (!p.whileCharging) return st
        return evaluateCharging(st, p.appliedActive, p.chargingUntil, p.alarmSuppressedUntil, now) {
            Power.connected(p.app) || RepeatCalls.ringingThrough(p, now)
        }
    }

    // ---------- "Only while charging" (from Bedtime Mode Reworked 1.5.0-1.5.3, see Power) ----------

    /**
     * Pure wrapper for "Only while charging":
     *  - an alarm suppresses the rest of that scheduled window;
     *  - a manual override ignores the charger;
     *  - a session that already started stays on past the schedule end until unplugged;
     *  - otherwise a scheduled night needs the charger ([needCharger]).
     */
    internal fun evaluateCharging(
        st: Status, appliedActive: Boolean, chargingUntil: Long, suppressedUntil: Long, now: Long,
        connected: () -> Boolean,
    ): Status {
        if (suppressedUntil > now) return suppressForAlarm(st, suppressedUntil, now)
        if (st.manual) return st
        if (shouldContinueCharging(st, appliedActive, chargingUntil, now) && connected()) {
            return Status(true, FOREVER, null, manual = false)
        }
        return needCharger(st, connected)
    }

    /** A charging session that already started stays on past its scheduled end until unplugged. */
    internal fun shouldContinueCharging(st: Status, appliedActive: Boolean, chargingUntil: Long, now: Long): Boolean =
        !st.active && appliedActive && chargingUntil != 0L && now >= chargingUntil

    /** An alarm suppresses the scheduled session until its window has ended (manual ON still wins). */
    internal fun suppressForAlarm(st: Status, suppressedUntil: Long, now: Long): Status =
        if (suppressedUntil > now && !st.manual) st.copy(active = false, endsAt = null, waiting = false)
        else st

    /**
     * Pure rule for "Only while charging": a scheduled night without the charger waits. Turned on
     * by hand stays on either way. [connected] is only asked when it matters.
     */
    internal fun needCharger(st: Status, connected: () -> Boolean): Status =
        if (!st.active || st.manual || connected()) st
        else st.copy(active = false, endsAt = null, waiting = true)

    /**
     * Pure rule (no Android): a manual override wins while it lasts, otherwise the schedule decides.
     * Manual ON reports its own end; manual OFF reports the next scheduled start after the pause.
     */
    fun evaluate(cfg: ScheduleConfig, mode: OverrideMode, until: Long, now: ZonedDateTime): Status {
        if (until > now.toInstant().toEpochMilli()) {
            when (mode) {
                OverrideMode.ON -> return Status(true, until, until.takeIf { it != FOREVER }, manual = true)
                OverrideMode.OFF -> {
                    // FOREVER: "Turn off for tonight" in charging mode, until the next real
                    // plug or unplug (see [Power]).
                    val next = if (until == FOREVER) Schedule.nextStart(cfg, now)?.toEpochMs()
                        else Schedule.nextStart(cfg, Instant.ofEpochMilli(until).atZone(now.zone))?.toEpochMs()
                    return Status(false, null, until.takeIf { it != FOREVER }, manual = true, nextStartAt = next)
                }
                OverrideMode.NONE -> Unit
            }
        }
        Schedule.sessionAt(cfg, now)?.let { (_, end) ->
            val e = end.toEpochMs()
            return Status(true, e, e, manual = false)
        }
        val next = Schedule.nextStart(cfg, now)?.toEpochMs()
        return Status(false, null, next, manual = false, nextStartAt = next)
    }

    /**
     * Where a manual ON should end: the end of the next scheduled night (so forgetting it on
     * can't hide notifications all day), or [FOREVER] when there is no schedule. Null means a
     * scheduled night is running right now, so "on" just means following the schedule. With
     * [whileCharging] the schedule alone may be waiting for the charger, so "on" during a night
     * lasts until its end. A real charger change clears it earlier ([Power]).
     */
    fun manualOnUntil(cfg: ScheduleConfig, now: ZonedDateTime, whileCharging: Boolean = false): Long? {
        Schedule.sessionAt(cfg, now)?.let { (_, end) -> return if (whileCharging) end.toEpochMs() else null }
        return Schedule.nextStart(cfg, now)
            ?.plusMinutes(Schedule.durationMinutes(cfg).toLong())
            ?.toEpochMs() ?: FOREVER
    }

    /** Where a manual OFF should end: the end of the running night, or null if none is running. */
    fun manualOffUntil(cfg: ScheduleConfig, now: ZonedDateTime): Long? =
        Schedule.sessionAt(cfg, now)?.second?.toEpochMs()

    private fun ZonedDateTime.toEpochMs() = toInstant().toEpochMilli()

    /**
     * After the bedtime times or days change: a manual "Turn off for tonight" or "Turn on now"
     * stays, moved onto the new times. A pause covers the night running now under the new times,
     * or the next one if it starts before the pause would have ended; manual ON lasts until the
     * end of the next night again. Returns NONE when there is nothing left to override.
     */
    fun overrideAfterScheduleChange(
        cfg: ScheduleConfig, mode: OverrideMode, until: Long, now: ZonedDateTime, whileCharging: Boolean = false,
    ): Pair<OverrideMode, Long> {
        val none = OverrideMode.NONE to 0L
        if (until <= now.toEpochMs()) return none
        if (whileCharging && mode == OverrideMode.OFF) return mode to FOREVER
        return when (mode) {
            OverrideMode.NONE -> none
            OverrideMode.OFF -> {
                val end = Schedule.sessionAt(cfg, now)?.second
                    ?: Schedule.nextStart(cfg, now)?.takeIf { it.toEpochMs() < until }
                        ?.plusMinutes(Schedule.durationMinutes(cfg).toLong())
                end?.let { OverrideMode.OFF to it.toEpochMs() } ?: none
            }
            OverrideMode.ON -> manualOnUntil(cfg, now, whileCharging)?.let { OverrideMode.ON to it } ?: none
        }
    }

    /** Call after the user changed the bedtime times or days (then [sync]). */
    fun scheduleChanged(p: Prefs) {
        val (mode, until) = overrideAfterScheduleChange(
            config(p), p.overrideMode, p.overrideUntil, zoned(System.currentTimeMillis()), p.whileCharging,
        )
        if (mode == OverrideMode.NONE) p.clearOverride() else p.setOverride(mode, until)
    }

    /** Manual ON from the app / tile / notification. If a scheduled night was paused, this resumes it. */
    fun startNow(ctx: Context) {
        val p = Prefs(ctx)
        val until = manualOnUntil(config(p), zoned(System.currentTimeMillis()), p.whileCharging)
        if (until == null) p.clearOverride() else p.setOverride(OverrideMode.ON, until)
        sync(ctx, "start-now")
    }

    /**
     * Manual OFF. During a scheduled night it's off for the rest of that night only. With "Only
     * while charging" it lasts until the next real plug or unplug ([Power]).
     */
    fun stopNow(ctx: Context) {
        val p = Prefs(ctx)
        val until = if (p.whileCharging) FOREVER else manualOffUntil(config(p), zoned(System.currentTimeMillis()))
        if (until == null) p.clearOverride() else p.setOverride(OverrideMode.OFF, until)
        sync(ctx, "stop-now")
    }

    /** An alarm ends bedtime ("End when an alarm rings"); in charging mode, for the rest of that night. */
    fun stopForAlarm(ctx: Context) {
        val p = Prefs(ctx)
        val now = System.currentTimeMillis()
        if (p.whileCharging) {
            p.alarmSuppressedUntil = Schedule.sessionAt(config(p), zoned(now))?.second?.toEpochMs() ?: 0L
            p.chargingUntil = 0L
            p.clearOverride()
        } else {
            val until = manualOffUntil(config(p), zoned(now))
            if (until == null) p.clearOverride() else p.setOverride(OverrideMode.OFF, until)
        }
        sync(ctx, "alarm-ringing")
    }

    fun toggle(ctx: Context) {
        if (evaluate(Prefs(ctx)).active) stopNow(ctx) else startNow(ctx)
    }

    @Synchronized
    fun sync(ctx: Context, reason: String) {
        val app = ctx.applicationContext
        Format.refresh(app)
        val p = Prefs(app)
        val now = System.currentTimeMillis()
        if (p.overrideMode != OverrideMode.NONE && p.overrideUntil <= now) p.clearOverride()
        if (p.alarmSuppressedUntil != 0L && (p.alarmSuppressedUntil <= now || !p.whileCharging)) p.alarmSuppressedUntil = 0L
        // Only an ongoing scheduled (non-manual) charging session keeps its admitted window.
        if (!p.whileCharging || !p.appliedActive || p.overrideMode != OverrideMode.NONE) p.chargingUntil = 0L

        Power.watch(app, p.whileCharging)
        val st = evaluate(p, now)
        Log.i(TAG, "sync($reason): $st wasActive=${p.appliedActive}")

        val ending = !st.active && p.appliedActive
        if (!ending) {
            if (p.ringThroughKey != null && !RepeatCalls.ringingThrough(p, now)) RepeatCalls.clear(p)
            if (p.chimeUntil != 0L && !Chime.chiming(p, now)) Chime.clear(p)
            val effects = Dnd.Effects(
                // A repeat call is ringing, or an allowed message plays its sound: lift muting
                // until it's done (see RepeatCalls, Chime).
                mute = st.active && p.useDnd && !RepeatCalls.ringingThrough(p, now) && !Chime.chiming(p, now),
                grey = Dnd.wantsGrey(p, st),
            )
            Dnd.apply(app, effects)
        }

        if (st.active) {
            p.sessionEndsAt = st.endsAt ?: 0L
            if (p.whileCharging && !st.manual && st.endsAt != null && st.endsAt != FOREVER) p.chargingUntil = st.endsAt
            if (!p.appliedActive) {
                Returns.startSession(app, p, now, reason)
                p.appliedActive = true
            }
            BedtimeListenerService.holdAll(app)
        } else if (ending) {
            Returns.endSession(app, p, now, reason, waiting = st.waiting)
            p.appliedActive = false
            p.chargingUntil = 0L
            RepeatCalls.clear(p)
            Chime.clear(p)
            // Release held notifications while DND is still on, so they come back silently, and
            // lift DND as soon as they are all back (usually well under a second; nothing was
            // hidden: at once; at most Returns.LIFT_MAX_MS).
            BedtimeListenerService.releasePending(app) {
                if (!evaluate(Prefs(app)).active) Dnd.apply(app, Dnd.Effects(mute = false, grey = false))
            }
        }

        // Also wake up when a repeat call's or a message sound's safety timer runs out, to mute again.
        val ringEnd = p.ringThroughUntil.takeIf { st.active && p.ringThroughKey != null && it > now }
        val chimeEnd = p.chimeUntil.takeIf { st.active && it > now }
        Alarms.schedule(app, listOfNotNull(st.nextChangeAt, ringEnd, chimeEnd).minOrNull())
        StatusNotification.update(app, st, p)
        BedtimeTileService.refresh(app)
        GreyTileService.refresh(app)
        if (BuildConfig.SELF_UPDATE) {
            Updater.maybeCheckInBackground(app)
            // Not in the middle of a night that only waits for the charger.
            if (!st.active && !st.waiting) Updater.notifyIfPending(app)
        }
    }
}
