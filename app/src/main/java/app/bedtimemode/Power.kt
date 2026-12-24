// From Bedtime Mode Reworked 1.5.0-1.5.3 by Ivan Tymoshenko, under the PolyForm Noncommercial
// License 1.0.0 (see LICENSE-PolyForm-Noncommercial.md).
// Required Notice: Copyright (c) 2026 Ivan Tymoshenko (https://github.com/IvanTymoshenko/bedtime-mode-reworked)
package app.bedtimemode

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat

/**
 * The charger, for "Only while charging" ([Prefs.whileCharging]). Plugged in counts, even when the
 * phone holds the charge (battery full, smart charging).
 *
 * Plug / unplug is watched only while the option is on. The receiver is registered from code:
 * OnePlus phones don't deliver "unplugged" to a manifest one. The
 * notification listener keeps the process alive, so it stays registered.
 *
 * A real charger change (not a loose cable) clears a manual "Turn on now" / "Turn off for tonight",
 * so the schedule and the charger decide again, like the original bedtime mode.
 */
object Power {
    /** A loose cable or a nudge on a wireless charger: only an unplug longer than this counts. */
    const val GRACE_MS = 10_000L

    @Volatile private var lastEventAt = 0L
    private var receiver: BroadcastReceiver? = null
    /** Last confirmed charger state; null until [watch] starts. */
    private var knownPlugged: Boolean? = null
    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null

    /** What a plug / unplug broadcast means for the last confirmed state. */
    internal enum class Step { NONE, PLUG, WAIT_UNPLUG }

    internal fun eventStep(knownPlugged: Boolean, plugged: Boolean): Step = when {
        plugged && !knownPlugged -> Step.PLUG
        !plugged && knownPlugged -> Step.WAIT_UNPLUG
        else -> Step.NONE
    }

    /** An unplug only counts if the phone is still off the charger at the end of the grace time. */
    internal fun unplugConfirmed(knownPlugged: Boolean, stillPlugged: Boolean) = knownPlugged && !stillPlugged

    /**
     * Connected, or (un)plugged less than [GRACE_MS] ago. Right after an event the battery state
     * may still be the old one; by the end of the grace time it has settled.
     */
    fun connected(ctx: Context): Boolean =
        inGrace(lastEventAt, SystemClock.elapsedRealtime()) || plugged(ctx)

    internal fun inGrace(eventAt: Long, now: Long) = eventAt != 0L && now - eventAt < GRACE_MS

    private fun plugged(ctx: Context): Boolean {
        val battery = ctx.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    /** Starts or stops watching the charger to match the setting. Cheap to call again. */
    @Synchronized
    fun watch(ctx: Context, on: Boolean) {
        if (on == (receiver != null)) return
        val app = ctx.applicationContext
        if (!on) {
            receiver?.let { r -> runCatching { app.unregisterReceiver(r) } }
            receiver = null
            knownPlugged = null
            lastEventAt = 0L
            main.removeCallbacksAndMessages(null)
            releaseWake()
            return
        }
        knownPlugged = plugged(app)
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) =
                onEvent(app, intent.action == Intent.ACTION_POWER_CONNECTED)
        }
        val filter = IntentFilter(Intent.ACTION_POWER_CONNECTED).apply { addAction(Intent.ACTION_POWER_DISCONNECTED) }
        ContextCompat.registerReceiver(app, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = r
    }

    private fun onEvent(ctx: Context, plugged: Boolean) {
        lastEventAt = SystemClock.elapsedRealtime()
        main.removeCallbacksAndMessages(null)
        val known = knownPlugged ?: plugged(ctx).also { knownPlugged = it }
        when (eventStep(known, plugged)) {
            Step.PLUG -> {
                knownPlugged = true
                releaseWake()
                onChange(ctx, "charger-connected")
            }
            Step.WAIT_UNPLUG -> {
                // Keep the CPU on for the grace time, so bedtime ends on time with the screen off.
                val lock = wake ?: ctx.getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bedtime:unplugged")
                    .apply { setReferenceCounted(false) }.also { wake = it }
                runCatching { lock.acquire(GRACE_MS + 6_000) }
                main.postDelayed({
                    if (!unplugConfirmed(knownPlugged == true, plugged(ctx))) return@postDelayed
                    knownPlugged = false
                    releaseWake()
                    onChange(ctx, "charger-unplugged")
                }, GRACE_MS + 100)
            }
            Step.NONE -> Unit // a loose cable plugged back in, or a repeated broadcast
        }
    }

    /** A real charger change: manual overrides are temporary in this mode, then sync. */
    private fun onChange(ctx: Context, reason: String) {
        EventLog.log(ctx, reason.replace('-', ' '))
        val p = Prefs(ctx)
        if (p.whileCharging && (p.overrideMode != OverrideMode.NONE || p.overrideUntil != 0L)) {
            p.clearOverride()
            EventLog.log(ctx, "manual override cleared by charger")
        }
        Bedtime.sync(ctx, reason)
    }

    private fun releaseWake() {
        runCatching { wake?.release() }
        wake = null
    }
}
