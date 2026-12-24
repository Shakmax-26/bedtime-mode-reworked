package app.bedtimemode

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import java.io.File

/**
 * [noCopy]: a group summary or a media player, never worth a morning copy (see [LostCopies]).
 * [status]: a status notice that ends by itself (charging, a download, an upcoming alarm), see
 * [HeldLog.isStatus]. [posted]: when its app posted it ([time] = when it was hidden), which Android
 * keeps when it brings one back.
 */
data class HeldItem(
    val time: Long,
    val pkg: String,
    val title: String,
    val text: String,
    val key: String = "",
    val noCopy: Boolean = false,
    val status: Boolean = false,
    val posted: Long = time,
)

/**
 * The app's own copy of every notification it hides (on-device only), so nothing can be missed
 * even if the system loses a notification. Kept for 7 days / 500 entries.
 */
object HeldLog {
    private const val MAX = 500
    private const val MAX_AGE = 7L * 24 * 60 * 60_000

    private fun file(ctx: Context) = File(ctx.filesDir, "held_log.jsonl")

    /** (pkg, title, text) as stored here, to recognise the same notification under another key. */
    fun identity(sbn: StatusBarNotification): Triple<String, String, String> {
        val ex = sbn.notification.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString().orEmpty()
        return Triple(sbn.packageName, title.take(200), text.take(1000))
    }

    /** [sbn] as it is kept here, or null if it has no words of its own. */
    fun itemOf(ctx: Context, sbn: StatusBarNotification, time: Long): HeldItem? {
        val (_, title, text) = identity(sbn)
        // Group summaries usually have no content of their own; their children are logged.
        if (title.isBlank() && text.isBlank()) return null
        val n = sbn.notification
        return HeldItem(
            time, sbn.packageName, title, text, sbn.key, isNoCopy(sbn),
            status = isStatus(sbn.packageName, n.category, showsProgress(n), text, clockApps(ctx, sbn)),
            posted = sbn.postTime,
        )
    }

    private fun clockApps(ctx: Context, sbn: StatusBarNotification): Set<String> =
        // Debug builds: the test notification that plays the clock's part (see ReturnTest).
        if (BuildConfig.DEBUG && sbn.notification.extras.getBoolean(ReturnTest.AS_CLOCK)) setOf(sbn.packageName)
        else Alarms.clockApps(ctx)

    /** A progress bar, a running timer, or Android 16's "live update" progress. */
    private fun showsProgress(n: Notification): Boolean =
        n.extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 ||
            n.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false) ||
            n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) ||
            n.extras.getString(Notification.EXTRA_TEMPLATE)?.endsWith("ProgressStyle") == true

    /** For the event log: what kind of notification it is, without any of its text. */
    fun traits(ctx: Context, sbn: StatusBarNotification): String {
        val n = sbn.notification
        return listOfNotNull(
            n.category ?: "no category",
            "progress".takeIf { showsProgress(n) },
            "expires in ${n.timeoutAfter / 1000}s".takeIf { n.timeoutAfter > 0 },
            "status notice".takeIf { itemOf(ctx, sbn, 0L)?.status == true },
        ).joinToString()
    }

    @Synchronized
    fun add(ctx: Context, sbn: StatusBarNotification) {
        val line = itemOf(ctx, sbn, System.currentTimeMillis())?.toJson() ?: return
        runCatching { file(ctx).appendText(line + "\n") }
    }

    @Synchronized
    fun read(ctx: Context): List<HeldItem> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        val cutoff = System.currentTimeMillis() - MAX_AGE
        val items = f.readLines().mapNotNull { l ->
            runCatching {
                val o = JSONObject(l)
                val time = o.getLong("t")
                HeldItem(
                    time, o.getString("p"), o.optString("ti"), o.optString("tx"), o.optString("k"), o.optBoolean("nc"),
                    status = o.optBoolean("st"),
                    posted = o.optLong("pt", time),
                )
            }.getOrNull()
        }.filter { it.time >= cutoff }
        val kept = items.takeLast(MAX)
        if (kept.size != items.size || items.size > MAX) {
            runCatching { f.writeText(kept.joinToString("") { it.toJson() + "\n" }) }
        }
        return kept.asReversed()
    }

    private fun HeldItem.toJson() = JSONObject().put("t", time).put("p", pkg).put("k", key).put("ti", title).put("tx", text)
        .apply {
            if (noCopy) put("nc", true)
            if (status) put("st", true)
            if (posted != time) put("pt", posted)
        }.toString()

    /**
     * Categories of a running task, not something to read later. Deliberately short: apps choose
     * their category freely, and one that might be a real alert (status, service, alarm, system;
     * think of a baby monitor or a doorbell) must not be dropped.
     */
    private val STATUS_CATEGORIES = setOf(
        Notification.CATEGORY_PROGRESS, Notification.CATEGORY_NAVIGATION,
        // CATEGORY_STOPWATCH, _LOCATION_SHARING, _WORKOUT (Android 11+ names; same text on 10).
        "stopwatch", "location_sharing", "workout",
    )

    /**
     * Pure. A status notice: it tells how something is going and is gone once it's over, like
     * "Charging complete" (System UI), "Updating offline maps: Home • 0%" (a progress bar, or a
     * percentage standing on its own) or anything from a clock app ("Alarm will ring soon"). If
     * its app removed it during the night, it no longer applies, so it gets no morning copy.
     */
    internal fun isStatus(pkg: String, category: String?, progress: Boolean, text: String, clockApps: Set<String>): Boolean =
        pkg == "android" || pkg == "com.android.systemui" || pkg in clockApps ||
            progress || category in STATUS_CATEGORIES || PERCENT_DONE.containsMatchIn(text)

    /** "45%" or "Home • 45%", but not "Your doorbell's battery is at 10%". */
    private val PERCENT_DONE = Regex("""(^|[•·|–-]\s*)\d{1,3}\s?%$""")

    /**
     * Group summaries repeat the messages under them (a copy of both = duplicates), and media
     * players drop their notification when playback stops; neither is a lost message.
     */
    private fun isNoCopy(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        return n.flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            n.category == Notification.CATEGORY_TRANSPORT ||
            n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
    }
}
