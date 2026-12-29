package app.bedtimemode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat

/**
 * Debug builds only (Settings → About → "Test what comes back"): a short real bedtime with a few
 * test notifications, to see on the phone itself which ones come back, get a copy, or stay away.
 * They go through the same code as any app's; only their sender is this app. Withdrawing one while
 * it is hidden is exactly what Gmail does when it is opened.
 */
object ReturnTest {
    /** Extra on the test notification that plays the clock app's part (see [HeldLog.isStatus]). */
    const val AS_CLOCK = "bedtime_test_clock"

    enum class Outcome(val words: String) {
        ORIGINAL("came back itself"), COPY("came back as a copy"), NOTHING("no copy"),
        PARTIAL("came back as a copy, but not with all its messages"),
    }

    enum class Case(val what: String, val title: String, val text: String, val expected: Outcome) {
        KEPT("A message left alone", "Test: message", "Nobody touched this one", Outcome.ORIGINAL),
        CLEARED("An email its app cleared (like Gmail when opened)", "Test: email", "Its app withdrew this one", Outcome.COPY),
        CHAT("A group chat with 3 messages its app removed", "Test: family", "First message", Outcome.COPY),
        TAPPED("A message you tapped", "Test: tap me", "Tap this notification", Outcome.NOTHING),
        MAPS("A finished map update", "Test: updating offline maps", "Home • 0%", Outcome.NOTHING),
        ALARM("An alarm reminder that passed", "Test: wake up", "The 7:30 AM alarm will ring soon", Outcome.NOTHING);

        val tag get() = "return-test-" + name.lowercase()
    }

    enum class Stage { IDLE, HIDING, TAP, ENDING, DONE }

    data class Result(val case: Case, val got: Outcome?, val note: String? = null) {
        val ok get() = got == case.expected
    }

    var stage by mutableStateOf(Stage.IDLE)
        private set
    var results by mutableStateOf<List<Result>>(emptyList())
        private set

    /**
     * Not right or wrong, but a question to the phone: [REFRESHES] notifications are removed and
     * posted again at once while hidden, as some apps do to refresh one (see [Causes]). How many
     * came back themselves, of how many that were hidden; null = not run yet.
     */
    var refreshed by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** Why the test couldn't start, or null. */
    var problem by mutableStateOf<String?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var showing: Set<String> = emptySet()
    private var wasHidden: Set<Case> = emptySet()
    private var tapped = false
    private var before: Pair<OverrideMode, Long> = OverrideMode.NONE to 0L

    /** The one to tap is let through again after it was hidden. */
    fun isShowing(key: String) = key in showing

    fun start(context: Context) {
        val ctx = context.applicationContext
        val p = Prefs(ctx)
        problem = when {
            stage != Stage.IDLE && stage != Stage.DONE -> return
            !BedtimeListenerService.isConnected -> "Turn on notification access for this app first."
            !StatusNotification.canPost(ctx) -> "Allow notifications for this app first."
            Bedtime.evaluate(p).active -> "Turn bedtime off in this app first."
            else -> null
        }
        if (problem != null) return
        val nm = manager(ctx)
        clean(nm)
        results = emptyList(); showing = emptySet(); wasHidden = emptySet(); tapped = false
        refreshed = null; refreshHidden = emptySet()
        before = p.overrideMode to p.overrideUntil
        stage = Stage.HIDING
        EventLog.log(ctx, "return test: started")
        Bedtime.startNow(ctx)
        main.postDelayed({
            Case.entries.forEach { nm.notify(it.tag, ID, build(ctx, it)) }
            refreshTags.forEach { nm.notify(it, ID, build(ctx, Case.KEPT, tag = it)) }
        }, 1_000)
        main.postDelayed({
            val hidden = BedtimeListenerService.hiddenForTest()
            refreshHidden = refreshTags.filterTo(HashSet()) { t -> hidden.any { "|$t|" in it } }
        }, 2_800)
        refreshTags.forEachIndexed { i, t ->
            main.postDelayed({
                nm.cancel(t, ID)
                nm.notify(t, ID, build(ctx, Case.KEPT, tag = t))
            }, 3_000L + i * 150)
        }
        // Two more messages in the hidden chat: nobody is told, but the copy must have them.
        main.postDelayed({ nm.notify(Case.CHAT.tag, ID, build(ctx, Case.CHAT, messages = CHAT_MESSAGES)) }, 2_500)
        main.postDelayed({
            // Only counts if Android really had them hidden when they were withdrawn.
            val hidden = BedtimeListenerService.hiddenForTest()
            wasHidden = Case.entries.filterTo(HashSet()) { c -> hidden.any { it.has(c) } }
            for (c in listOf(Case.CLEARED, Case.CHAT, Case.MAPS, Case.ALARM)) nm.cancel(c.tag, ID)
            showing = hidden.filterTo(HashSet()) { it.has(Case.TAPPED) }
            BedtimeListenerService.showForTest(showing)
            stage = Stage.TAP
        }, 4_000)
    }

    /** From the listener: [key] left the shade; when it's the one to tap, the test goes on to the end. */
    fun onRemoved(ctx: Context, key: String, reason: Int) {
        if (stage != Stage.TAP || !key.has(Case.TAPPED)) return
        // Whatever reason the phone gives for a tap: the result shows whether it was understood.
        tapped = reason != NotificationListenerService.REASON_CANCEL && reason != NotificationListenerService.REASON_CANCEL_ALL
        EventLog.log(ctx, "return test: the one to tap left the shade (android's reason $reason)")
        main.post { finish(ctx) }
    }

    /** Ends the test bedtime, waits for the returns and copies, and looks at the shade. */
    fun finish(context: Context) {
        if (stage != Stage.TAP) return
        val ctx = context.applicationContext
        stage = Stage.ENDING
        // Back to what it was before the test, rather than "turned off by hand".
        val p = Prefs(ctx)
        if (before.first == OverrideMode.NONE) p.clearOverride() else p.setOverride(before.first, before.second)
        Bedtime.sync(ctx, "return-test")
        main.postDelayed({
            val active = runCatching { manager(ctx).activeNotifications.toList() }.getOrDefault(emptyList())
            results = Case.entries.map { c ->
                val got = when {
                    active.any { it.tag == c.tag } -> Outcome.ORIGINAL
                    // A copy's tag is the original's key.
                    active.any { it.tag?.has(c) == true } ->
                        if (c != Case.CHAT || active.any { it.tag?.has(c) == true && messagesIn(it.notification) == CHAT_MESSAGES }) Outcome.COPY
                        else Outcome.PARTIAL
                    else -> Outcome.NOTHING
                }
                when {
                    c !in wasHidden -> Result(c, null, "not tested: it wasn't hidden")
                    c == Case.TAPPED && !tapped -> Result(c, null, "not tested: you didn't tap it")
                    else -> Result(c, got)
                }
            }
            val back = refreshHidden.count { t -> active.any { it.tag == t } }
            refreshed = back to refreshHidden.size
            EventLog.log(ctx, "return test: refreshed while hidden (removed and posted again at once): $back of ${refreshHidden.size} came back themselves")
            for (n in active) if (refreshTags.any { n.tag == it || n.tag?.contains("|$it|") == true }) manager(ctx).cancel(n.tag, n.id)
            showing = emptySet()
            for (r in results) EventLog.log(ctx, "return test: ${r.case.name.lowercase()} ${r.got?.words ?: r.note} (${if (r.ok) "ok" else "NOT OK"})")
            stage = Stage.DONE
        }, 8_000)
    }

    /** Key format "user|pkg|id|tag|uid". */
    private fun String.has(c: Case) = "|${c.tag}|" in this

    private fun clean(nm: NotificationManager) {
        for (n in nm.activeNotifications) {
            if (Case.entries.any { n.tag == it.tag || n.tag?.has(it) == true } || refreshTags.any { n.tag == it }) nm.cancel(n.tag, n.id)
        }
    }

    private fun manager(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    private fun messagesIn(n: Notification): Int =
        runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)?.messages?.size }.getOrNull() ?: 0

    private fun build(ctx: Context, c: Case, messages: Int = 1, tag: String = c.tag): Notification {
        val ch = BedtimeListenerService.DEBUG_TEST_CHANNEL
        if (manager(ctx).getNotificationChannel(ch) == null) {
            manager(ctx).createNotificationChannel(NotificationChannel(ch, "Debug test messages", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(ctx, 7, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(ctx, ch)
            .setSmallIcon(R.drawable.ic_bedtime)
            .setContentTitle(c.title)
            .setContentText(c.text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setGroup(tag)
            .apply { if (c == Case.ALARM) addExtras(Bundle().apply { putBoolean(AS_CLOCK, true) }) }
            .apply { if (c == Case.CHAT) setStyle(chat(c, messages)) }
            .build()
    }

    private fun chat(c: Case, messages: Int): Notification.MessagingStyle {
        val style = Notification.MessagingStyle(Person.Builder().setName("You").build())
            .setConversationTitle(c.title).setGroupConversation(true)
        val now = System.currentTimeMillis()
        val said = listOf("Ann" to c.text, "Ben" to "Second message", "Ann" to "Third message").take(messages)
        said.forEachIndexed { i, (who, text) -> style.addMessage(text, now + i, Person.Builder().setName(who).setKey("test-$who").build()) }
        return style
    }

    private const val REFRESHES = 5
    private val refreshTags = (1..REFRESHES).map { "return-test-refreshed-$it" }
    private var refreshHidden: Set<String> = emptySet()

    private const val CHAT_MESSAGES = 3
    private const val ID = 9
}
