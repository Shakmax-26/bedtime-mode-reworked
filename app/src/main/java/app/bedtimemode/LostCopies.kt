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
import android.graphics.drawable.Icon
import android.os.Build
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Some apps (Telegram especially) cancel or replace a notification while it is snoozed; Android
 * then drops it for good and it never comes back. For those, post our own copy (title + text from
 * [HeldLog]) that opens the original app, so the message isn't silently lost.
 *
 * Apps also clear notifications the user has already read (opened the app during bedtime), and
 * group summaries / media players disappear on their own: those get no copy (see [plan]).
 */
object LostCopies {
    private const val CHANNEL = "lost_copies"
    private const val GROUP = "app.bedtimemode.LOST"

    /** Tap targets of held notifications; in memory only, so after a restart we open the app. */
    private val taps = ConcurrentHashMap<String, PendingIntent>()

    /** Small icon and colour of held notifications, so a copy looks like its app; in memory only. */
    private val looks = ConcurrentHashMap<String, Look>()

    private class Look(val icon: Icon?, val color: Int)

    fun remember(sbn: StatusBarNotification) {
        val n = sbn.notification
        n.contentIntent?.let { taps[sbn.key] = it }
        looks[sbn.key] = Look(n.smallIcon, n.color)
    }

    fun forget(key: String) {
        taps.remove(key)
        looks.remove(key)
    }

    /** Why a not-back notification gets no copy; null = post one. */
    enum class Skip(val why: String) {
        SUMMARY_OR_MEDIA("group summary or media"),
        OPENED("app opened after it was hidden"),
        BACK("same one is back in the shade"),
        DUPLICATE("same title and text as another copy"),
    }

    /**
     * Decides which lost notifications deserve a copy. [opened] = when each app was last opened
     * (null without usage access: then that check is skipped). [shown] = (pkg, title, text) of
     * what is in the shade now.
     */
    internal fun plan(
        items: List<HeldItem>,
        opened: Map<String, Long>?,
        shown: Set<Triple<String, String, String>>,
    ): List<Pair<HeldItem, Skip?>> {
        val seen = HashSet<Triple<String, String, String>>()
        return items.map { item ->
            val id = Triple(item.pkg, item.title, item.text)
            item to when {
                item.noCopy -> Skip.SUMMARY_OR_MEDIA
                opened != null && (opened[item.pkg] ?: 0L) > item.time -> Skip.OPENED
                id in shown -> Skip.BACK
                !seen.add(id) -> Skip.DUPLICATE
                else -> null
            }
        }
    }

    /** [active] = notifications in the shade now, to skip any that are already back. */
    fun post(ctx: Context, keys: Set<String>, active: Collection<StatusBarNotification>) {
        if (keys.isEmpty() || !StatusNotification.canPost(ctx)) {
            keys.forEach(::forget)
            return
        }
        val byKey = HeldLog.read(ctx).groupBy { it.key }
        // Newest entry per key; oldest first, so a duplicate keeps the earliest copy.
        val items = keys.mapNotNull { byKey[it]?.firstOrNull() }.sortedBy { it.time }
        val opened = items.minOfOrNull { it.time }?.let { AppUsage.lastOpened(ctx, it) }
        val shown = active.mapTo(HashSet()) { HeldLog.identity(it) }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        ensureChannel(nm)
        cleanShortcuts(ctx, nm)
        var posted = 0
        for ((item, skip) in plan(items, opened, shown)) {
            val tap = taps.remove(item.key) ?: launchIntent(ctx, item.pkg)
            val look = looks.remove(item.key)
            if (skip != null) {
                EventLog.log(ctx, "no copy for ${item.key}: ${skip.why}")
                continue
            }
            runCatching { nm.notify(item.key, ID, copyOf(ctx, item, look, tap)) }
                .onSuccess { posted++ }
                .onFailure { Log.w(TAG, "copy failed for ${item.key}", it) }
        }
        keys.forEach(::forget)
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
        val usage = if (opened == null) " (no usage access)" else ""
        EventLog.log(ctx, "posted $posted copies of ${keys.size} not-back notifications$usage")
    }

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
        runCatching { nm.notify("sample", ID, copyOf(ctx, item, look = null, tap = launchIntent(ctx, pkg))) }
            .onFailure { Log.w(TAG, "sample copy failed", it) }
    }

    /**
     * The copy wears the original app's icons, so it reads as e.g. WhatsApp at a glance. Android
     * only lets an app post as itself, and ColorOS draws the poster's own icon (our moon) in the
     * round spot of an ordinary notification. A conversation shows its own picture there instead,
     * so on Android 13+ the copy is a one-message conversation whose picture is the app's icon
     * (see [conversation]). Elsewhere, or if that fails, it is a plain notification with the
     * app's icon as its picture.
     */
    private fun copyOf(ctx: Context, item: HeldItem, look: Look?, tap: PendingIntent?): Notification {
        val app = appLabel(ctx, item.pkg)
        val name = item.title.ifBlank { app }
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
        if (shortcut == null) return b.setStyle(Notification.BigTextStyle().bigText(item.text)).build()
        val sender = Person.Builder().setName(name).setKey(shortcut).setIcon(picture).build()
        val style = Notification.MessagingStyle(Person.Builder().setName("You").build())
            .addMessage(item.text, item.time, sender)
        return b.setStyle(style).setShortcutId(shortcut).build()
    }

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
