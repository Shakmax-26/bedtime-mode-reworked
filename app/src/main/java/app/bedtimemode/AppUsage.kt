package app.bedtimemode

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * "Usage access": tells us when the user opened an app. Used to say why an app withdrew a hidden
 * notification (it was opened, or not on this phone), and, with [Prefs.bringBackOpened] off, so
 * one the user already read during bedtime isn't brought back as a copy in the morning.
 */
object AppUsage {
    fun hasAccess(ctx: Context): Boolean = runCatching {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) ==
            AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /** Apps coming to and leaving the screen since [since], in time order; null without usage access. */
    fun screenEvents(ctx: Context, since: Long, now: Long = System.currentTimeMillis()): List<ScreenEvent>? {
        if (!hasAccess(ctx)) return null
        return runCatching {
            val events = ctx.getSystemService(UsageStatsManager::class.java).queryEvents(since, now)
            val list = ArrayList<ScreenEvent>()
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> list += ScreenEvent(e.packageName, true, e.timeStamp)
                    UsageEvents.Event.ACTIVITY_PAUSED -> list += ScreenEvent(e.packageName, false, e.timeStamp)
                }
            }
            list
        }.getOrNull()
    }

    /** An app's activity came to the screen ([shown]) or left it. */
    data class ScreenEvent(val pkg: String, val shown: Boolean, val time: Long)

    /**
     * Pure: when [pkg] was first on the screen at or after [after], from events in time order;
     * null if it wasn't. Already on the screen at [after] counts as [after] itself.
     */
    fun firstOnScreen(events: List<ScreenEvent>, pkg: String, after: Long): Long? {
        var open = 0
        for (ev in events) {
            if (ev.pkg != pkg) continue
            if (ev.time < after) {
                open = (open + if (ev.shown) 1 else -1).coerceAtLeast(0)
                continue
            }
            // Leaving the screen first means it was on it before the events we have.
            return if (open > 0 || !ev.shown) after else ev.time
        }
        return if (open > 0) after else null
    }

    /**
     * Pure: last moment each app was on the screen, from events in time order. "On the screen"
     * lasts until the app is left, so a notification that arrives while the user is already in the
     * app (opened a moment before it was hidden) also counts as seen. An app still on the screen
     * (shown, not left yet) counts as on the screen [now].
     */
    fun lastOnScreen(events: List<ScreenEvent>, now: Long): Map<String, Long> {
        val out = HashMap<String, Long>()
        val open = HashMap<String, Int>()
        for (ev in events) {
            val n = (open[ev.pkg] ?: 0) + if (ev.shown) 1 else -1
            open[ev.pkg] = n.coerceAtLeast(0)
            out[ev.pkg] = maxOf(out[ev.pkg] ?: 0L, ev.time)
        }
        for ((pkg, n) in open) if (n > 0) out[pkg] = now
        return out
    }
}
