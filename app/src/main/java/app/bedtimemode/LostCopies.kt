package app.bedtimemode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.os.Build
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.toBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A notification can be removed while it is snoozed: Gmail and others do that for all of theirs as
 * soon as they are opened, Android does it when an app is updated or closed by force, and "Clear
 * all" in the shade does it too (see [Causes]). Android then marks the snoozed one as cancelled and never shows it
 * again (SnoozeHelper.cancel / repost, checked up to Android 17), and no app can undo that: only
 * the app itself, by posting it again. For those, post our own copy (the text, or every message of
 * a chat) that opens the original, so nothing is silently lost.
 *
 * By default that includes apps opened during bedtime: opening Gmail for one email clears the
 * others too, so it doesn't mean they were read ([Prefs.bringBackOpened]). Only group summaries,
 * media players and status notices that are over get no copy (see [plan]).
 */
object LostCopies {
    private const val CHANNEL = "lost_copies"
    private const val GROUP = "app.bedtimemode.LOST"

    /** Tap targets of held notifications; in memory only, so after a restart we open the app. */
    private val taps = ConcurrentHashMap<String, PendingIntent>()

    /** Small icon and colour of held notifications, so a copy looks like its app; in memory only. */
    private val looks = ConcurrentHashMap<String, Look>()

    private class Look(val icon: Icon?, val color: Int)

    /** Newest content of hidden notifications, read just before the release (see [refresh]). */
    private val latest = ConcurrentHashMap<String, HeldItem>()

    /** The hidden notifications themselves, read together with [latest], for their chats. */
    private val originals = ConcurrentHashMap<String, Notification>()

    /**
     * Updates to a hidden notification reach nobody, but Android keeps the newest version, also of
     * one its app took back. Read just before the release, so a copy shows the last message
     * (not the first one) and still knows its icon and tap target after our app was restarted.
     */
    fun refresh(ctx: Context, hidden: Collection<StatusBarNotification>) {
        for (sbn in hidden) {
            remember(sbn)
            HeldLog.itemOf(ctx, sbn, sbn.postTime)?.let { latest[sbn.key] = it }
            originals[sbn.key] = sbn.notification
        }
    }

    fun remember(sbn: StatusBarNotification) {
        val n = sbn.notification
        n.contentIntent?.let { taps[sbn.key] = it }
        looks[sbn.key] = Look(n.smallIcon, n.color)
    }

    fun forget(key: String) {
        taps.remove(key)
        looks.remove(key)
        latest.remove(key)
        originals.remove(key)
    }

    /** One message of a chat. [from] = who wrote it, null = you. */
    internal data class Line(val text: String, val time: Long, val from: String?)

    /** A chat as its app had it: [title] = the group's name, or who is in it (null for a one-to-one chat). */
    internal data class ChatText(val title: String?, val lines: List<Line>)

    /**
     * Pure: the chat to show in a copy, or null if the plain text says it all: no chat, or Android
     * hid its words from us ([redacted]). Messages without words (a picture on its own) are left out.
     * Several people writing make it a group, also if the app doesn't say so.
     */
    internal fun chatText(title: String?, isGroup: Boolean, lines: List<Line>, redacted: String?): ChatText? {
        if (redacted != null && lines.any { it.text == redacted }) return null
        val said = lines.filter { it.text.isNotBlank() }
        val people = said.mapNotNull { it.from }.distinct()
        if (people.isEmpty()) return null
        if (!isGroup && people.size == 1) return ChatText(null, said)
        return ChatText(title?.takeIf { it.isNotBlank() } ?: people.filter { it.isNotBlank() }.joinToString(), said)
    }

    /** Every message of a chat notification with its own time; empty if it isn't a chat. */
    private fun linesOf(n: Notification): List<Line> = runCatching {
        NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)?.messages
            ?.map { Line(it.text?.toString().orEmpty(), it.timestamp, from = null) }
    }.getOrNull().orEmpty()

    /**
     * Pure: the app's own notification ([now]) has every message of our [copy], so the copy can go.
     * The same words only count if the message also has the same time.
     */
    internal fun covers(now: List<Line>, copy: List<Line>): Boolean =
        copy.isNotEmpty() && now.mapTo(HashSet()) { it.text to it.time }.containsAll(copy.map { it.text to it.time })

    /**
     * An app put a chat back itself after it got a copy (seen with WhatsApp, 2026-12-24):
     * the real one takes the copy's place, unless a message is only in the copy.
     */
    fun originalBack(ctx: Context, sbn: StatusBarNotification) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val copies = runCatching { nm.activeNotifications.filter { it.id == ID && it.notification.channelId == CHANNEL } }.getOrDefault(emptyList())
        val copy = copies.firstOrNull { it.tag == sbn.key } ?: return
        if (!covers(now = linesOf(sbn.notification), copy = linesOf(copy.notification))) return
        nm.cancel(sbn.key, ID)
        if (copies.size == 1) nm.cancel(SUMMARY_ID)
        EventLog.log(ctx, "its app posted ${sbn.key} again: copy removed")
    }

    /** Event log: which hidden ones their app changed meanwhile, also of those that come back (see [Causes]). */
    fun logChanged(ctx: Context) {
        val hiddenAt = HeldLog.read(ctx).groupBy { it.key }.mapValues { it.value.first().time }
        val changed = latest.values.filter { it.posted > (hiddenAt[it.key] ?: return@filter false) }
        if (changed.isEmpty()) return
        EventLog.log(ctx, "changed by their app while hidden (last time): " + changed.sortedBy { it.posted }.joinToString("; ") { "${it.key} ${Format.logDayTime(it.posted)}" })
    }

    private fun chatOf(n: Notification, redacted: String?): ChatText? = runCatching {
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) ?: return null
        val lines = style.messages.map { m ->
            val from = m.person?.takeUnless { Messages.isSelf(it, style.user) }
            Line(m.text?.toString().orEmpty(), m.timestamp, from?.let { it.name?.toString().orEmpty() })
        }
        chatText(style.conversationTitle?.toString(), style.isGroupConversation, lines, redacted)
    }.getOrNull()

    /** Why a not-back notification gets no copy; null = post one. */
    enum class Skip(val why: String) {
        SUMMARY_OR_MEDIA("group summary or media"),
        STATUS("status notice that ended by itself"),
        OPENED("app opened after it was hidden"),
        BACK("same one is back in the shade"),
        DUPLICATE("same title and text as another copy"),
    }

    /** What happened to a not-back notification, as kept in [SessionRecord.outcomes]. */
    const val COPIED = "COPIED"

    /**
     * Decides which lost notifications deserve a copy. [opened] = when each app was last opened
     * (null without usage access: then that check is skipped). [shown] = (pkg, title, text) of
     * what is in the shade now, with when each was posted. The same words only mean the same
     * notification if both were also posted at the same moment ([SAME_MS]): a doorbell says
     * "motion at your front door" each time, and a second "Ok" is a new message. [redacted]: the
     * text Android shows us instead of one it finds sensitive; all of those look the same, so
     * they are never taken for duplicates.
     */
    internal fun plan(
        items: List<HeldItem>,
        opened: Map<String, Long>?,
        shown: Map<Triple<String, String, String>, List<Long>>,
        redacted: String? = null,
    ): List<Pair<HeldItem, Skip?>> {
        val copied = HashMap<Triple<String, String, String>, MutableList<Long>>()
        fun List<Long>?.hasMomentOf(item: HeldItem) = this != null && any { abs(it - item.posted) < SAME_MS }
        return items.map { item ->
            val id = Triple(item.pkg, item.title, item.text)
            val comparable = redacted == null || item.text != redacted
            val skip = when {
                item.noCopy -> Skip.SUMMARY_OR_MEDIA
                item.status -> Skip.STATUS
                opened != null && (opened[item.pkg] ?: 0L) > item.time -> Skip.OPENED
                comparable && shown[id].hasMomentOf(item) -> Skip.BACK
                comparable && copied[id].hasMomentOf(item) -> Skip.DUPLICATE
                else -> null
            }
            if (skip == null) copied.getOrPut(id) { ArrayList() } += item.posted
            item to skip
        }
    }

    /** One notification an app posts under two keys arrives within moments; separate ones rarely do. */
    private const val SAME_MS = 5_000L

    /** [active] = notifications in the shade now, to skip any that are already back. */
    fun post(ctx: Context, keys: Set<String>, active: Collection<StatusBarNotification>) {
        if (keys.isEmpty() || !StatusNotification.canPost(ctx)) {
            keys.forEach(::forget)
            return
        }
        val byKey = HeldLog.read(ctx).groupBy { it.key }
        // Newest entry per key; oldest first, so a duplicate keeps the earliest copy.
        val items = keys.mapNotNull { key ->
            val logged = byKey[key]?.firstOrNull()
            val now = latest[key] ?: return@mapNotNull logged
            now.copy(time = maxOf(now.time, logged?.time ?: 0L), status = now.status || logged?.status == true)
        }.sortedBy { it.time }
        val p = Prefs(ctx)
        val checkOpened = !p.bringBackOpened
        // A bit further back, to know about an app that was already on the screen by then.
        val screen = items.minOfOrNull { it.time }?.let { AppUsage.screenEvents(ctx, it - 60 * 60_000L) }
        val opened = if (checkOpened) screen?.let { AppUsage.lastOnScreen(it, System.currentTimeMillis()) } else null
        val causes = HashMap<String, Causes.Cause>()
        val redacted = redactedText()
        val shown = active.groupBy({ HeldLog.identity(it) }, { it.postTime })
        val nm = ctx.getSystemService(NotificationManager::class.java)
        ensureChannel(nm)
        cleanShortcuts(ctx, nm)
        var posted = 0
        val outcomes = HashMap<String, String>()
        for ((item, skip) in plan(items, opened, shown, redacted)) {
            val tap = taps.remove(item.key) ?: launchIntent(ctx, item.pkg)
            val look = looks.remove(item.key)
            // What made it go. item.time = when its newest version arrived (or when it was hidden).
            if (!item.status && !item.noCopy) {
                val openedAt = screen?.let { AppUsage.firstOnScreen(it, item.pkg, item.time) }
                val cause = Causes.causeOf(item.time, Causes.lastReset(ctx, p, item.pkg), openedAt, usageKnown = screen != null)
                if (cause != null) causes[item.key] = cause
                val hiddenAt = byKey[item.key]?.firstOrNull()?.time
                val told = listOfNotNull(
                    hiddenAt?.let { "hidden ${Format.logDayTime(it)}" },
                    if (hiddenAt != null && item.posted > hiddenAt) "last changed by its app ${Format.logDayTime(item.posted)}" else "not changed since",
                    if (cause == null) "cause unknown (no usage access)" else "app ${cause.why.words}" + if (cause.at > 0) " ${Format.logDayTime(cause.at)}" else "",
                )
                EventLog.log(ctx, "removed while hidden ${item.key}: ${told.joinToString()}")
            }
            if (skip != null) {
                EventLog.log(ctx, "no copy for ${item.key}: ${skip.why}")
                outcomes[item.key] = skip.name
                continue
            }
            val copy = if (redacted != null && item.text == redacted) item.copy(text = HIDDEN_BY_ANDROID) else item
            val chat = originals[item.key]?.let { chatOf(it, redacted) }
            runCatching { nm.notify(item.key, ID, copyOf(ctx, copy, look, tap, chat)) }
                .onSuccess {
                    posted++
                    outcomes[item.key] = COPIED
                    if (chat != null) EventLog.log(ctx, "copy of ${item.key}: a chat with ${chat.lines.size} message(s)")
                }
                .onFailure { Log.w(TAG, "copy failed for ${item.key}", it) }
        }
        keys.forEach(::forget)
        // Shown next to each one in History, so it's clear what became of it.
        if (outcomes.isNotEmpty()) {
            History.updateLatest(p) { it.copy(outcomes = it.outcomes + outcomes, causes = it.causes + causes) }
        }
        if (posted > 1) {
            val summary = Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_bedtime)
                .setContentTitle("Notifications from the night")
                .setGroup(GROUP)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .build()
            runCatching { nm.notify(SUMMARY_ID, summary) }
        }
        val usage = if (checkOpened && opened == null) " (no usage access)" else ""
        EventLog.log(ctx, "posted $posted copies of ${keys.size} not-back notifications$usage")
    }

    /** Stands in for the text of one Android finds sensitive (Android 15+), e.g. a one-time code. */
    private const val HIDDEN_BY_ANDROID = "Android hides this text because it may contain a code. Tap to open it."

    /** What Android puts in place of a sensitive text, in the phone's language; null if unknown. */
    private fun redactedText(): String? = runCatching {
        val res = Resources.getSystem()
        res.getIdentifier("redacted_notification_message", "string", "android").takeIf { it != 0 }?.let(res::getString)
    }.getOrNull()

    /**
     * Debug builds (Settings → About): a copy as it would look in the morning, without waiting for
     * an app to remove a notification overnight. Uses WhatsApp if installed, else the SMS app.
     */
    fun postSample(ctx: Context, sender: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        ensureChannel(nm)
        cleanShortcuts(ctx, nm)
        val pkg = listOfNotNull("com.whatsapp", Messages.defaultSmsApp(ctx), ctx.packageName)
            .first { runCatching { ctx.packageManager.getApplicationInfo(it, 0) }.isSuccess }
        val item = HeldItem(System.currentTimeMillis(), pkg, sender, "Sample of a morning copy", "sample")
        runCatching { nm.notify("sample", ID, copyOf(ctx, item, look = null, tap = launchIntent(ctx, pkg), chat = null)) }
            .onFailure { Log.w(TAG, "sample copy failed", it) }
    }

    /**
     * The copy wears the original app's icons, so it reads as e.g. WhatsApp at a glance. Android
     * only lets an app post as itself, and ColorOS draws the poster's own icon (our moon) in the
     * round spot of an ordinary notification. A conversation shows its own picture there instead,
     * so on Android 13+ the copy is a conversation whose picture is the app's icon (see
     * [conversation]): with every message of the [chat], or one message for anything else.
     * Elsewhere, or if that fails, it is a plain notification with the app's icon as its picture.
     */
    private fun copyOf(ctx: Context, item: HeldItem, look: Look?, tap: PendingIntent?, chat: ChatText?): Notification {
        val app = appLabel(ctx, item.pkg)
        val name = (chat?.title ?: item.title).ifBlank { app }
        val picture = appIcon(ctx, item.pkg)
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(look?.icon?.let { redrawn(ctx, it, 24) } ?: Icon.createWithResource(ctx, R.drawable.ic_bedtime))
            .apply { picture?.let { setLargeIcon(it) } }
            .apply { if (look != null && look.color != Notification.COLOR_DEFAULT) setColor(look.color) }
            .setSubText(app)
            .setContentTitle(name)
            .setContentText(item.text)
            .setWhen(item.time)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setGroup(GROUP)
            .apply { if (tap != null) setContentIntent(tap) }
        val shortcut = picture?.let { conversation(ctx, item.pkg, name, it) }
        if (shortcut == null) {
            val all = chat?.lines?.joinToString("\n") { l ->
                if (chat.title == null && l.from != null) l.text else "${l.from ?: YOU}: ${l.text}"
            }
            return b.setStyle(Notification.BigTextStyle().bigText(all ?: item.text)).build()
        }
        val sender = Person.Builder().setName(name).setKey(shortcut).setIcon(picture).build()
        val style = Notification.MessagingStyle(Person.Builder().setName(YOU).build())
        if (chat == null) {
            style.addMessage(item.text, item.time, sender)
        } else {
            if (chat.title != null) style.setConversationTitle(name).setGroupConversation(true)
            for (l in chat.lines) {
                val from = when {
                    l.from == null -> null // you
                    chat.title == null -> sender
                    else -> Person.Builder().setName(l.from.ifBlank { app }).setKey("$shortcut:${l.from}").build()
                }
                style.addMessage(l.text, l.time, from)
            }
        }
        return b.setStyle(style).setShortcutId(shortcut).build()
    }

    private const val YOU = "You"

    private const val SHORTCUT_PREFIX = "copy:"

    /**
     * Android 13+: publishes the conversation "shortcut" a copy needs to be shown as a conversation:
     * labelled with the sender (or app), pictured with the app's icon, and kept out of our app
     * icon's long-press menu. Returns its ID, or null (older Android, or it couldn't be made).
     */
    private fun conversation(ctx: Context, pkg: String, name: String, picture: Icon): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return runCatching {
            val id = SHORTCUT_PREFIX + pkg + ":" + name.hashCode().toUInt().toString(16)
            val info = ShortcutInfo.Builder(ctx, id)
                .setShortLabel(name)
                .setIcon(picture)
                .setLongLived(true)
                .setPerson(Person.Builder().setName(name).setKey(id).build())
                .setExcludedFromSurfaces(ShortcutInfo.SURFACE_LAUNCHER)
                .setIntent(Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW))
                .build()
            ctx.getSystemService(ShortcutManager::class.java).pushDynamicShortcut(info)
            id
        }.onFailure { Log.w(TAG, "copy conversation failed", it) }.getOrNull()
    }

    /** Removes conversation shortcuts of copies that are no longer in the shade (they hold names). */
    private fun cleanShortcuts(ctx: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching {
            val sm = ctx.getSystemService(ShortcutManager::class.java)
            val inUse = nm.activeNotifications.mapNotNullTo(HashSet()) { it.notification.shortcutId }
            val old = sm.getShortcuts(ShortcutManager.FLAG_MATCH_DYNAMIC or ShortcutManager.FLAG_MATCH_CACHED)
                .map { it.id }.filter { it.startsWith(SHORTCUT_PREFIX) && it !in inUse }.distinct()
            if (old.isNotEmpty()) sm.removeLongLivedShortcuts(old)
        }.onFailure { Log.w(TAG, "cleaning copy conversations failed", it) }
    }

    private const val ID = 100
    private const val SUMMARY_ID = 101

    private fun ensureChannel(nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Notifications that didn't come back", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Copies of notifications an app removed while they were hidden"
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    /**
     * [icon] drawn into a picture of [dp] size. The original points into the other app's files;
     * a picture of our own always shows, wherever the phone draws it. Null if it can't be read.
     */
    private fun redrawn(ctx: Context, icon: Icon, dp: Int): Icon? = runCatching {
        val px = (dp * ctx.resources.displayMetrics.density).roundToInt()
        icon.loadDrawable(ctx)?.toBitmap(px, px)?.let { Icon.createWithBitmap(it) }
    }.getOrNull()

    /** The app's own (launcher) icon, as the copy's picture. */
    private fun appIcon(ctx: Context, pkg: String): Icon? = runCatching {
        val px = (48 * ctx.resources.displayMetrics.density).roundToInt()
        Icon.createWithBitmap(ctx.packageManager.getApplicationIcon(pkg).toBitmap(px, px))
    }.getOrNull()

    private fun appLabel(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun launchIntent(ctx: Context, pkg: String): PendingIntent? = runCatching {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return null
        PendingIntent.getActivity(ctx, pkg.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }.getOrNull()
}
