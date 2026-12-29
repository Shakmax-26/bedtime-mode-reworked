package app.bedtimemode

import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Bookkeeping for hidden notifications: what is held in the current session, and what still has
 * to come back after it. The listener does the actual hiding and releasing; this only keeps
 * score (in [Prefs]) and writes [History] and the [EventLog].
 *
 * Lifecycle of one key: [held] → session ends → pending ([Prefs.pendingReturnKeys]) →
 * [returned] when it shows up in the shade again, or [lost] if it never does (usually because
 * its app removed it during the night).
 */
object Returns {

    fun startSession(ctx: Context, p: Prefs, now: Long, reason: String) {
        // Back on the charger in the same night ("Only while charging"): the same night goes on.
        val goesOn = p.nightEndsAt != 0L && p.nightEndsAt == p.sessionEndsAt
        if (!goesOn) {
            p.nightStartedAt = now
            p.nightKeys = emptySet()
        }
        p.nightEndsAt = 0L
        p.sessionStartedAt = now
        p.heldKeys = emptySet()
        EventLog.log(ctx, "session start ($reason), ends ${p.sessionEndsAt.let { if (it == Bedtime.FOREVER) "never" else Format.logDayTime(it) }}")
    }

    /** Called after a successful snooze. Re-holding the same key (an update) counts once. */
    fun held(ctx: Context, p: Prefs, sbn: StatusBarNotification, snoozeMs: Long) {
        val keys = p.heldKeys
        if (sbn.key in keys) return
        p.heldKeys = keys + sbn.key
        // Hidden again after a charger break: it's already in the log.
        if (sbn.key !in p.nightKeys || sbn.postTime >= p.sessionStartedAt) HeldLog.add(ctx, sbn)
        LostCopies.remember(sbn)
        EventLog.log(ctx, "held ${sbn.key} for ${snoozeMs / 1000}s (${HeldLog.traits(ctx, sbn)})")
    }

    /**
     * Pure: whether a notification that just left the shade was seen by the user: tapped, swiped
     * away or cleared by them, or an allowed message that was showing ([shown]). Not when its app
     * withdrew it otherwise: that can happen in the instant before it is hidden.
     */
    fun seenByUser(reason: Int, shown: Boolean): Boolean = when (reason) {
        NotificationListenerService.REASON_SNOOZED -> false // hidden by us
        NotificationListenerService.REASON_CLICK,
        NotificationListenerService.REASON_CANCEL,
        NotificationListenerService.REASON_CANCEL_ALL -> true
        else -> shown
    }

    /** The user dealt with [key] themselves: it needs no bringing back and no copy. */
    fun seen(ctx: Context, p: Prefs, key: String) {
        val held = p.heldKeys
        val pending = p.pendingReturnKeys
        if (key !in held && key !in pending) return
        if (key in held) p.heldKeys = held - key
        if (key in pending) {
            p.pendingReturnKeys = pending - key
            if (!p.appliedActive) History.updateLatest(p) { it.copy(returned = it.returned + 1) }
        }
        LostCopies.forget(key)
        EventLog.log(ctx, "opened or dismissed by you, no copy needed: $key")
    }

    /**
     * Closes the session in [History] and moves its keys to the "must come back" list.
     * [waiting]: only the charger is missing, so the night may go on (see [Prefs.nightEndsAt]).
     */
    fun endSession(ctx: Context, p: Prefs, now: Long, reason: String, waiting: Boolean = false) {
        val keys = p.heldKeys
        // Keep anything older that hasn't come back yet, so it's released too.
        p.pendingReturnKeys = (p.pendingReturnKeys + keys).take(MAX_PENDING).toSet()
        val before = History.read(p).firstOrNull()
            ?.takeIf { p.nightStartedAt != p.sessionStartedAt && it.start == p.nightStartedAt }
        val night = if (before == null) keys else p.nightKeys + keys
        if (before == null) {
            History.add(p, SessionRecord(p.sessionStartedAt, now, keys.size, 0, History.appCounts(keys)))
        } else {
            History.updateLatest(p) { continued(it, now, night, keys, p.pendingReturnKeys) }
        }
        p.nightKeys = if (waiting) night else emptySet()
        p.nightEndsAt = if (waiting) p.sessionEndsAt else 0L
        p.heldKeys = emptySet()
        EventLog.log(ctx, "session end ($reason): ${keys.size} held, ${p.pendingReturnKeys.size} to bring back")
    }

    /**
     * Pure: the night's record after one more part of it. [night] = everything hidden tonight,
     * [again] = hidden in this last part, [pending] = still to come back.
     */
    internal fun continued(r: SessionRecord, end: Long, night: Set<String>, again: Set<String>, pending: Set<String>): SessionRecord {
        val missing = r.missing.filter { it !in again }
        return r.copy(
            end = end,
            held = night.size,
            returned = night.count { it !in pending && it !in missing },
            apps = History.appCounts(night),
            missing = missing,
            outcomes = r.outcomes.filterKeys { it in missing },
            causes = r.causes.filterKeys { it in missing },
        )
    }

    /** A notification was posted outside bedtime: was it one of ours coming back? */
    fun returned(ctx: Context, p: Prefs, key: String) {
        val pending = p.pendingReturnKeys
        if (key !in pending) return
        p.pendingReturnKeys = pending - key
        LostCopies.forget(key)
        History.updateLatest(p) { it.copy(returned = it.returned + 1) }
        EventLog.log(ctx, "returned $key")
    }

    /**
     * Pure: none of [pending] is hidden any more ([snoozed] = what Android still hides, null if it
     * can't be told). Checked a few seconds after the release: whatever isn't in the shade by
     * then was taken back by its app, and more attempts can't bring it back.
     */
    fun gone(pending: Set<String>, snoozed: Set<String>?): Boolean =
        snoozed != null && pending.none { it in snoozed }

    /**
     * [keys] won't come back; remembered so the UI can show them, and copied ([LostCopies]).
     * [listed]: what Android still had hidden at the release. One in there that didn't come
     * back was removed while hidden (Android keeps those listed but never shows them; see [Causes]).
     */
    fun lost(ctx: Context, p: Prefs, keys: Set<String>, active: Collection<StatusBarNotification>, listed: Set<String> = emptySet()) {
        if (keys.isEmpty()) return
        p.pendingReturnKeys = p.pendingReturnKeys - keys
        History.updateLatest(p) { it.copy(missing = (it.missing + keys).distinct()) }
        for (k in keys) EventLog.log(ctx, "not back $k (${if (k in listed) "removed while hidden" else "no longer known to android at the release"})")
        LostCopies.post(ctx, keys, active)
    }

    private const val MAX_PENDING = 500

    // ---------- Lifting Do Not Disturb after a night ----------

    /**
     * Longest wait between releasing the night's notifications and lifting Do Not Disturb (the
     * old fixed delay). They come back while it is still on, so they come back silently.
     */
    const val LIFT_MAX_MS = 4_000L

    /** How long ones that left Android's hidden list may take to show up in the shade. */
    const val ARRIVING_GRACE_MS = 600L

    /** Where the released notifications are. */
    enum class Arrival {
        /** All in the shade (or nothing was hidden). */
        BACK,

        /**
         * None is hidden any more, but some aren't in the shade yet: on their way (Android takes
         * a moment), or removed by their app during the night (those never come back).
         */
        ARRIVING,

        /** Some are still hidden, or it can't be told. */
        HIDDEN,
    }

    /**
     * [pending]: keys still to come back; [active]: keys in the shade, or null if it can't be told;
     * [snoozed]: keys Android still hides, or null if it can't be told.
     */
    fun arrival(pending: Set<String>, active: Set<String>?, snoozed: Set<String>?): Arrival {
        if (active == null) return Arrival.HIDDEN
        val missing = pending - active
        return when {
            missing.isEmpty() -> Arrival.BACK
            snoozed == null || missing.any { it in snoozed } -> Arrival.HIDDEN
            else -> Arrival.ARRIVING
        }
    }

    /**
     * Whether Do Not Disturb can be lifted [waitedMs] after the release. Lifting it while one is
     * still on its way would let that one make its sound, so: as soon as all are back,
     * [ARRIVING_GRACE_MS] after none is hidden any more ([arrivingMs]: how long that has been the
     * case), and after [LIFT_MAX_MS] at the latest.
     */
    fun canLift(a: Arrival, waitedMs: Long, arrivingMs: Long): Boolean = when {
        waitedMs >= LIFT_MAX_MS -> true
        a == Arrival.BACK -> true
        a == Arrival.ARRIVING -> arrivingMs >= ARRIVING_GRACE_MS
        else -> false
    }
}
