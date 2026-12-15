package app.bedtimemode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.LocusId

/**
 * Debug builds only: post notifications that the listener treats like any app's, to try things
 * on a phone. In debug builds these count as a messaging app ("Test messages (debug)" in
 * Messages from).
 *
 * Plain notification (as before), e.g. to test "opened the app":
 *   adb shell am broadcast -n <pkg>/app.bedtimemode.DebugNotifyReceiver --es tag a --es title T --es text X
 *   (--ez summary true: post as a group summary; --ez cancel true: cancel the one with that tag)
 *
 * Conversation messages (MessagingStyle, like WhatsApp / Telegram / Signal):
 *   --es kind direct --es sender Mom [--es number "+65 8123 4567"] [--es text Hi] [--ei count 1]
 *   --es kind group --es group Family [--es conv fam1] --es sender Mom [--es others "Bob,Ann"]
 *   [--ez bundle true]  also post a bundle header (group summary) like WhatsApp does
 *   [--ez noflag true]  group without the "group conversation" flag (title only)
 *   [--ez nochatid true] no chat ID (shortcut / LocusId), like apps that don't set one
 *   [--ez bot true]     sender marked as a bot / channel
 * Each chat is its own notification (tag = chat ID), so posting again updates it.
 * See scripts/test-notify.sh / test-notify.ps1.
 */
class DebugNotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val ch = BedtimeListenerService.DEBUG_TEST_CHANNEL
        if (nm.getNotificationChannel(ch) == null) {
            nm.createNotificationChannel(NotificationChannel(ch, "Debug test messages", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(context, 7, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        when (intent.getStringExtra("kind") ?: "plain") {
            "direct", "group" -> postConversation(context, nm, intent, open)
            else -> postPlain(context, nm, intent, open)
        }
    }

    private fun postPlain(context: Context, nm: NotificationManager, intent: Intent, open: PendingIntent) {
        val tag = intent.getStringExtra("tag") ?: "test"
        if (intent.getBooleanExtra("cancel", false)) {
            nm.cancel(tag, 1)
            return
        }
        val n = Notification.Builder(context, BedtimeListenerService.DEBUG_TEST_CHANNEL)
            .setSmallIcon(R.drawable.ic_bedtime)
            .setContentTitle(intent.getStringExtra("title") ?: "Test")
            .setContentText(intent.getStringExtra("text") ?: "Test message")
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open)
            .setGroup("debug_group")
            .setGroupSummary(intent.getBooleanExtra("summary", false))
            .build()
        nm.notify(tag, 1, n)
    }

    private fun postConversation(context: Context, nm: NotificationManager, intent: Intent, open: PendingIntent) {
        val isGroup = intent.getStringExtra("kind") == "group"
        val senderName = intent.getStringExtra("sender") ?: "Mom"
        val number = intent.getStringExtra("number")?.takeIf { it.isNotBlank() }
        val groupName = intent.getStringExtra("group") ?: "Test group"
        val conv = intent.getStringExtra("conv")?.takeIf { it.isNotBlank() }
            ?: if (isGroup) "group-$groupName" else "direct-${number ?: senderName}"
        val tag = intent.getStringExtra("tag") ?: conv
        if (intent.getBooleanExtra("cancel", false)) {
            nm.cancel(tag, 2)
            return
        }
        val text = intent.getStringExtra("text") ?: "Test message"
        val count = intent.getIntExtra("count", 1).coerceIn(1, 20)
        val now = System.currentTimeMillis()

        val me = Person.Builder().setName("You").build()
        val sender = Person.Builder()
            .setName(senderName)
            .setKey("debug-${number ?: senderName}")
            .setBot(intent.getBooleanExtra("bot", false))
            .apply { number?.let { setUri("tel:$it") } }
            .build()
        val style = Notification.MessagingStyle(me)
        // Other people first, so the chosen sender's message is the newest.
        intent.getStringExtra("others")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEachIndexed { i, name ->
            style.addMessage("Message from $name", now - 60_000 + i, Person.Builder().setName(name).setKey("debug-$name").build())
        }
        for (i in 0 until count) {
            style.addMessage(if (count == 1) text else "$text ${i + 1}", now - (count - 1 - i) * 1_000L, sender)
        }
        if (isGroup) {
            style.setConversationTitle(groupName)
            style.setGroupConversation(!intent.getBooleanExtra("noflag", false))
        }
        val b = Notification.Builder(context, BedtimeListenerService.DEBUG_TEST_CHANNEL)
            .setSmallIcon(R.drawable.ic_bedtime)
            .setStyle(style)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setGroup(BUNDLE)
        if (!intent.getBooleanExtra("nochatid", false)) {
            b.setShortcutId(conv)
            b.setLocusId(LocusId(conv))
        }
        nm.notify(tag, 2, b.build())

        if (intent.getBooleanExtra("bundle", false)) {
            // A bundle header like WhatsApp's, listing chats (test text only).
            val header = Notification.Builder(context, BedtimeListenerService.DEBUG_TEST_CHANNEL)
                .setSmallIcon(R.drawable.ic_bedtime)
                .setStyle(Notification.InboxStyle().addLine("$senderName: $text").setSummaryText("Test messages"))
                .setContentTitle("Test messages")
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setGroup(BUNDLE)
                .setGroupSummary(true)
                .setContentIntent(open)
                .build()
            nm.notify(BUNDLE, 3, header)
        }
    }

    companion object {
        private const val BUNDLE = "debug_messages"
    }
}
