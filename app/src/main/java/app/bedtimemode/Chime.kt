package app.bedtimemode

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings

/**
 * The sound of an allowed message during bedtime ("Play sound for allowed messages").
 *
 * The message's own app can't make a sound: Do Not Disturb mutes every app's notification sound,
 * and ColorOS ignores the rule's list of who may get through (see [RepeatCalls]). So, like calls,
 * muting is lifted for a few seconds ([Prefs.chimeUntil], read by [Bedtime.sync]) and the app
 * plays the phone's default notification sound itself, with a short vibration, following the ring
 * mode. Not the messaging app's own tone: Telegram, for example, puts bundled chats on a silent
 * channel, so a per-chat tone isn't reliable.
 *
 * While muting is lifted, another notification arriving in those few seconds could make its sound
 * too before it is hidden (the same happens while an allowed call rings).
 */
object Chime {
    /** ColorOS needs a moment after Do Not Disturb is lifted before sound plays (see [Ringer]). */
    private const val START_DELAY_MS = 1_500L

    /** How long muting stays lifted: the delay plus a short notification sound. */
    private const val LIFT_MS = 5_000L

    /** At most one sound this often, however many messages arrive. */
    private const val GAP_MS = 8_000L

    private val main = Handler(Looper.getMainLooper())
    private var lastStart = 0L
    private var ringtone: Ringtone? = null

    /** Whether muting is lifted for a message sound right now. */
    fun chiming(p: Prefs, now: Long = System.currentTimeMillis()) = p.chimeUntil > now

    /** Play the sound for an allowed message, if the settings and ring mode allow it. */
    fun play(ctx: Context, p: Prefs, what: String) {
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        when {
            !p.messageSound -> return
            // Not muted: the app's own sound plays as usual.
            !p.useDnd -> return
            RepeatCalls.ringingThrough(p, now) -> return
            app.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_SILENT -> return
            chiming(p, now) || now - lastStart < GAP_MS -> return
        }
        lastStart = now
        p.chimeUntil = now + LIFT_MS
        EventLog.log(app, "allowed message ($what): unmuted for a moment to play a sound")
        // Not from inside the listener callback that decided it: sync() re-checks the shade.
        main.post { Bedtime.sync(app, "message-sound") }
        main.postDelayed({ sound(app) }, START_DELAY_MS)
        main.postDelayed({ end(app) }, LIFT_MS)
    }

    private fun sound(ctx: Context) {
        val p = Prefs(ctx)
        if (!chiming(p)) return
        val mode = ctx.getSystemService(AudioManager::class.java).ringerMode
        if (mode == AudioManager.RINGER_MODE_SILENT) return
        if (mode == AudioManager.RINGER_MODE_NORMAL) {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_NOTIFICATION)
                ?: Settings.System.DEFAULT_NOTIFICATION_URI
            ringtone = runCatching {
                RingtoneManager.getRingtone(ctx, uri)?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    play()
                }
            }.getOrNull()
        }
        runCatching {
            ctx.getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() }
                ?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1))
        }
    }

    private fun end(ctx: Context) {
        runCatching { ringtone?.stop() }
        ringtone = null
        val p = Prefs(ctx)
        if (p.chimeUntil == 0L) return
        p.chimeUntil = 0L
        Bedtime.sync(ctx, "message-sound-end")
    }

    /** Session ended, or the safety wake-up found the time passed. */
    fun clear(p: Prefs) {
        main.removeCallbacksAndMessages(null)
        runCatching { ringtone?.stop() }
        ringtone = null
        p.chimeUntil = 0L
    }
}
