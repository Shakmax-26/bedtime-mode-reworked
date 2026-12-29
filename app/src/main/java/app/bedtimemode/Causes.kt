package app.bedtimemode

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat

/**
 * Finds out why a hidden notification was gone when it should have come back. That can happen
 * without anyone opening the app (read in Android 17's NotificationManagerService / SnoozeHelper):
 *
 * - The app was updated, or closed by force (the phone's battery care can do that at night). Android
 *   then cancels all of that app's notifications, the hidden ones too.
 * - The app refreshed it by removing it and posting it again at once. In the shade Android does
 *   the two in order. For a hidden one the new version is taken in immediately while the removal
 *   still waits its turn, so the removal can hit the new version. Nobody is told about either.
 *
 * A version posted later makes a hidden one valid again, so only what happened after its newest
 * version can be the cause. Everything here is app names and times, kept on the phone.
 */
object Causes {
    enum class Why(val words: String) {
        UPDATED("updated"),
        CLOSED("closed by force"),
        OPENED("opened"),

        /** None of the others, as far as this phone can tell. */
        UNKNOWN("not opened, updated or closed by force"),
    }

    data class Cause(val why: Why, val at: Long = 0L) {
        override fun toString() = "${why.name}@$at"

        companion object {
            fun parse(s: String): Cause? = runCatching { Cause(Why.valueOf(s.substringBefore('@')), s.substringAfter('@').toLong()) }.getOrNull()
        }
    }

    /**
     * Pure: what came first after [since] (when the newest version of the notification arrived).
     * [reset]: the app's last update or forced close; [opened]: when it was first opened after
     * [since], null if it wasn't. Null = can't be told ([usageKnown]: whether opening would show).
     */
    fun causeOf(since: Long, reset: Cause?, opened: Long?, usageKnown: Boolean): Cause? =
        listOfNotNull(reset?.takeIf { it.at >= since }, opened?.let { Cause(Why.OPENED, it) }).minByOrNull { it.at }
            ?: if (usageKnown) Cause(Why.UNKNOWN) else null

    /** [pkg]'s last update or forced close. The update time also covers one we weren't running for. */
    fun lastReset(ctx: Context, p: Prefs, pkg: String): Cause? =
        listOfNotNull(p.appResets[pkg], lastUpdated(ctx, pkg)?.let { Cause(Why.UPDATED, it) }).maxByOrNull { it.at }

    fun lastUpdated(ctx: Context, pkg: String): Long? =
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0).lastUpdateTime }.getOrNull()

    // ---------- Updates and forced closes ----------

    private var receiver: BroadcastReceiver? = null

    /** Android only tells receivers registered from code about forced closes. */
    @Synchronized
    fun watch(ctx: Context) {
        if (receiver != null) return
        val app = ctx.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val pkg = intent.data?.schemeSpecificPart ?: return
                noteReset(app, pkg, if (intent.action == Intent.ACTION_PACKAGE_REPLACED) Why.UPDATED else Why.CLOSED)
            }
        }
        val filter = IntentFilter(Intent.ACTION_PACKAGE_REPLACED).apply {
            addAction(Intent.ACTION_PACKAGE_RESTARTED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(app, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = r
    }

    /** Only for apps with something hidden right now; the rest is none of our business. */
    private fun noteReset(ctx: Context, pkg: String, why: Why) {
        val p = Prefs(ctx)
        val hidden = (p.heldKeys + p.pendingReturnKeys).count { History.pkgOf(it) == pkg }
        if (hidden == 0) return
        val now = System.currentTimeMillis()
        p.appResets = p.appResets.filterValues { now - it.at < KEEP_MS } + (pkg to Cause(why, now))
        EventLog.log(ctx, "$pkg was ${why.words}: android drops the $hidden it had hidden, unless it posts them again")
    }

    private const val KEEP_MS = 14L * 24 * 60 * 60_000

    // ---------- What apps do in the shade ----------

    /** Notifications their app just removed: key -> when. */
    private val removed = HashMap<String, Long>()

    /** Apps already noted as refreshing by removing and posting again (since our app started). */
    private val refreshers = HashSet<String>()

    /** Longest gap that still counts as one refresh; includes the moment Android takes to show it. */
    private const val REFRESH_MS = 1_000L

    /**
     * Something left the shade for [reason] (Android's number). During bedtime it's noted for apps
     * with hidden ones: what ended the visible one probably ended those too.
     */
    fun onRemoved(ctx: Context, p: Prefs, sbn: StatusBarNotification, reason: Int) {
        if (reason == NotificationListenerService.REASON_SNOOZED) return
        if (reason == NotificationListenerService.REASON_APP_CANCEL || reason == NotificationListenerService.REASON_APP_CANCEL_ALL) {
            if (removed.size > 200) removed.clear()
            removed[sbn.key] = SystemClock.elapsedRealtime()
        }
        if (p.appliedActive && !sbn.isOngoing && p.heldKeys.any { History.pkgOf(it) == sbn.packageName }) {
            EventLog.log(ctx, "left the shade: ${sbn.key} (android's reason $reason)")
        }
    }

    fun onPosted(ctx: Context, sbn: StatusBarNotification) {
        val ms = SystemClock.elapsedRealtime() - (removed.remove(sbn.key) ?: return)
        if (ms <= REFRESH_MS && refreshers.add(sbn.packageName)) {
            EventLog.log(ctx, "${sbn.packageName} refreshes by removing a notification and posting it again ($ms ms apart)")
        }
    }
}
