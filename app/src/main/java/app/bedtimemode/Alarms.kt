package app.bedtimemode

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.time.Instant

object Alarms {
    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 0, Intent(ctx, AlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * The phone's next alarm (any clock app), for display. Our own final-stretch setAlarmClock
     * also shows up here for up to 90 s before a boundary; skip that one.
     */
    fun nextUserAlarm(ctx: Context): Long? {
        val info = ctx.getSystemService(AlarmManager::class.java).nextAlarmClock ?: return null
        if (info.showIntent?.creatorPackage == ctx.packageName) return null
        return info.triggerTime
    }

    /** The app that set the phone's next alarm (the clock app), or null if none / it's ours. */
    fun clockApp(ctx: Context): String? = runCatching {
        ctx.getSystemService(AlarmManager::class.java).nextAlarmClock?.showIntent?.creatorPackage
    }.getOrNull()?.takeIf { it != ctx.packageName }

    fun canExact(ctx: Context): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }

    /**
     * ColorOS stretches "exact" alarms into a window up to ~75% of the delay (an hour for an
     * alarm 8h away). So we never ask for a far target directly: we wake at the halfway point
     * (which even with the stretch lands before the target), re-evaluate, and halve again. The
     * last stretch (<= 90 s) uses setAlarmClock, which the OEM can't defer.
     */
    fun schedule(ctx: Context, at: Long?) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx)
        am.cancel(pi)
        if (at == null) {
            Log.i(TAG, "alarm: none scheduled")
            return
        }
        val now = System.currentTimeMillis()
        val target = at + 500 // just past the boundary
        val remaining = target - now
        when {
            // setAlarmClock needs the exact-alarm permission (asked for in the Play build).
            remaining <= 90_000 && canExact(ctx) -> {
                val show = PendingIntent.getActivity(
                    ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(maxOf(target, now + 1_000), show), pi)
                Log.i(TAG, "alarm: final at ${Instant.ofEpochMilli(target)}")
            }
            remaining <= 90_000 -> {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
                Log.i(TAG, "alarm: final (inexact, no permission) at ${Instant.ofEpochMilli(target)}")
            }
            else -> {
                val checkpoint = now + remaining / 2
                if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, checkpoint, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, checkpoint, pi)
                Log.i(TAG, "alarm: checkpoint at ${Instant.ofEpochMilli(checkpoint)} (target ${Instant.ofEpochMilli(target)})")
            }
        }
    }
}
