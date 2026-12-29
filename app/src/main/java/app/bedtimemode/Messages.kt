package app.bedtimemode

import android.app.Notification
import android.content.Context
import android.net.Uri
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.Person

/**
 * "Messages from": lets chosen people's messages (and allowed group chats) through during
 * bedtime, in the phone's SMS app and in messaging apps. The rules are in [MessageRules]; this
 * reads notifications and settings on the phone. Nothing leaves the phone and no message text is
 * read or stored.
 *
 * Who wrote, and whether it's a group, comes only from the conversation data apps attach for
 * Android's conversation features (`MessagingStyle`): the sender `Person` of each message, the
 * "group conversation" flag, the conversation title and the chat ID (shortcut ID / LocusId).
 * Never from the visible title or text, so the language doesn't matter.
 *
 * What the apps put there (checked in their source code where it's public, and in published
 * notification dumps for WhatsApp and Google Messages):
 *  - Telegram (and forks built on its code: Nekogram, Plus, Nagram, Cherrygram, OwlGram):
 *    sender = name only (no number, no contact link). Groups are flagged as groups, with the
 *    group's name as conversation title. Chat ID `ndid_<chat id>` (also the LocusId); none for
 *    secret chats and non-group channels. Channels are NOT flagged as groups: they look like a
 *    one-to-one chat named after the channel. With several chats waiting, Telegram bundles them
 *    under a header ("group summary"), puts the chats on a silent channel and lets only the
 *    header make a sound.
 *  - Telegram X: sender = name + Telegram user ID (Person key), bots and channels marked as bots.
 *    Groups flagged; chat ID always set. Its group title becomes "Group · 3 messages" (translated)
 *    once more than one message waits, so only the chat ID is reliable for group names there.
 *  - Signal / Molly: sender = name + contact link (only if the sender is a phone contact and
 *    Signal's privacy setting shows names) + Signal ID (Person key). Groups flagged with the group
 *    name; chat ID = Signal's recipient ID. With "No name or message" privacy nothing identifies
 *    the sender, so those messages stay hidden.
 *  - WhatsApp: sender is a Person (name; no phone number seen in dumps). Groups flagged; chat ID
 *    `…@g.us` for groups and `…@lid` for one-to-one chats (not a phone number). One notification
 *    per chat, bundled under a header (group key `group_key_messages`). The per-chat notification
 *    has no category (so the category is never required). Group titles get a translated count,
 *    "Family (3 messages)", while several messages wait.
 *  - WhatsApp Business: no published data found; assumed to work like WhatsApp. Check it with
 *    "Recent checks" in the app.
 *  - Google Messages: MessagingStyle with a sender Person; one-to-one chats aren't flagged as
 *    groups and have no conversation title. Not confirmed: group chats (RCS / MMS), and whether
 *    the sender carries a phone number. It also adds its own conversation ID extra, used as a
 *    fallback chat ID. Check with "Recent checks".
 */
object Messages {

    /** Messaging apps offered by default (shown when installed). Labels come from the phone. */
    val KNOWN_APPS = listOf(
        "com.whatsapp",
        "com.whatsapp.w4b", // WhatsApp Business
        "org.telegram.messenger",
        "org.telegram.messenger.web", // Telegram from telegram.org
        "org.telegram.messenger.beta",
        "org.thunderdog.challegram", // Telegram X
        "tw.nekomimi.nekogram",
        "org.telegram.plus",
        "xyz.nextalone.nagram",
        "uz.unnarsx.cherrygram",
        "it.owlgram.android",
        "org.thoughtcrime.securesms", // Signal
        "im.molly.app",
    )

    /** Google Messages' own conversation ID extra (fallback when there's no shortcut ID). */
    private const val EXTRA_GOOGLE_MESSAGES_CONVERSATION = "extra_im_notification_conversation_id"

    /** How long an allowed group waiting for an allowed contact stays hidden between checks. */
    const val WATCH_MS = 2 * 60_000L

    /** The phone's default SMS app (asked of the phone, never assumed). Cached for a minute. */
    fun defaultSmsApp(ctx: Context): String? {
        val now = System.currentTimeMillis()
        smsCache?.let { (at, pkg) -> if (now - at < 60_000) return pkg }
        return runCatching { Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull().also { smsCache = now to it }
    }

    @Volatile
    private var smsCache: Pair<Long, String?>? = null

    /**
     * The apps listed in "Messages from": the default SMS app, installed known apps, apps the user
     * added, and (debug builds) this app's own test messages.
     */
    fun listedApps(ctx: Context, p: Prefs): List<String> {
        val pm = ctx.packageManager
        fun installed(pkg: String) = runCatching { pm.getApplicationInfo(pkg, 0) }.isSuccess
        return buildList {
            defaultSmsApp(ctx)?.let(::add)
            addAll(KNOWN_APPS.filter(::installed))
            addAll(p.messageAppsExtra.sorted().filter(::installed))
            if (BuildConfig.DEBUG) add(ctx.packageName)
        }.distinct()
    }

    /** A notification from [pkg] is checked as a message (and its group chats remembered). */
    fun isListed(ctx: Context, p: Prefs, pkg: String): Boolean =
        pkg in KNOWN_APPS || pkg in p.messageAppsExtra || pkg == defaultSmsApp(ctx) || (BuildConfig.DEBUG && pkg == ctx.packageName)

    /** Listed and switched on. */
    fun isEnabled(ctx: Context, p: Prefs, pkg: String): Boolean = pkg !in p.messageAppsOff && isListed(ctx, p, pkg)

    fun inUse(p: Prefs): Boolean = MessageRules.inUse(p.messagesFrom, p.callsFrom, p.allowedGroups)

    /** Group summaries (bundle headers) carry no conversation of their own. */
    fun isSummary(sbn: StatusBarNotification) = sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

    /**
     * The conversation in [sbn], or null if it isn't one (no MessagingStyle and no single person).
     * Apps that don't use MessagingStyle but name exactly one person (some SMS apps) count as a
     * one-to-one chat with that person.
     */
    fun chatOf(sbn: StatusBarNotification): Chat? {
        val n = sbn.notification
        val ex = n.extras
        val groupFlag = if (ex.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION)) {
            ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
        } else null
        @Suppress("DEPRECATION")
        val googleId = ex.get(EXTRA_GOOGLE_MESSAGES_CONVERSATION)?.toString()?.takeIf { it.isNotBlank() }
        val id = n.shortcutId?.takeIf { it.isNotBlank() }
            ?: n.locusId?.id?.takeIf { it.isNotBlank() }
            ?: googleId
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        if (style != null) {
            val user = style.user
            val messages = (style.historicMessages + style.messages).map { m ->
                ChatMessage(m.timestamp, m.person?.takeUnless { isSelf(it, user) }?.let(::senderOf))
            }
            return Chat(sbn.packageName, groupFlag, style.conversationTitle?.toString(), id, messages)
        }
        // No MessagingStyle: only a single annotated person identifies a sender.
        val people = peopleOf(ex)
        if (people.size != 1) {
            return if (people.size > 1) Chat(sbn.packageName, true, null, id, emptyList()) else null
        }
        val p = people.single()
        val s = Sender(
            name = p.name?.toString(),
            numbers = listOfNotNull(p.uri?.takeIf { it.startsWith("tel:") }?.let { Uri.decode(it.removePrefix("tel:")) }),
            lookupUris = listOfNotNull(p.uri?.takeIf { it.startsWith(Callers.CONTACTS_URI_PREFIX) }),
            key = p.key,
            isBot = p.isBot,
        )
        return Chat(sbn.packageName, groupFlag, null, id, listOf(ChatMessage(n.`when`.takeIf { it > 0 } ?: sbn.postTime, s)))
    }

    /** Messages you sent carry no sender, or the "you" person of the conversation. */
    internal fun isSelf(person: Person, user: Person): Boolean = when {
        user.key != null -> person.key == user.key
        else -> person.key == null && person.uri == user.uri && person.name?.toString() == user.name?.toString()
    }

    private fun senderOf(p: Person): Sender {
        val uri = p.uri
        return Sender(
            name = p.name?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            numbers = listOfNotNull(uri?.takeIf { it.startsWith("tel:") }?.let { Uri.decode(it.removePrefix("tel:")) }),
            lookupUris = listOfNotNull(uri?.takeIf { it.startsWith(Callers.CONTACTS_URI_PREFIX) }),
            key = p.key,
            isBot = p.isBot,
        )
    }

    private fun peopleOf(ex: android.os.Bundle): List<android.app.Person> =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            ex.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, android.app.Person::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION") ex.getParcelableArrayList<android.app.Person>(Notification.EXTRA_PEOPLE_LIST).orEmpty()
        }

    /** Whether [s] is someone whose messages may come through ("Messages from"). */
    fun senderAllowed(ctx: Context, p: Prefs, s: Sender): Boolean {
        if (s.isBot || !s.identifiable) return false
        val c = s.asCaller()
        return when (MessageRules.effective(p.messagesFrom, p.callsFrom)) {
            MessagesFrom.NOBODY -> false
            MessagesFrom.CHOSEN -> {
                val list = if (p.messagesFrom == MessagesFrom.SAME_AS_CALLS) p.chosenContacts else p.messagesChosen
                list.any { Callers.matches(it, c) }
            }
            MessagesFrom.STARRED -> Callers.hasContactsPermission(ctx) && runCatching { Callers.lookup(ctx, c) == true }.getOrDefault(false)
            MessagesFrom.CONTACTS -> Callers.hasContactsPermission(ctx) && runCatching { Callers.lookup(ctx, c) != null }.getOrDefault(false)
            MessagesFrom.SAME_AS_CALLS -> false // never: effective() resolves it
        }
    }

    /**
     * Silent / Vibrate / Sound for an allowed message from [sender] (see [MessageRules.alertFor]).
     * Per-person choices exist only for Messages from's own "Chosen contacts".
     */
    fun alertFor(p: Prefs, sender: Sender?): AppAlert {
        val chosen = if (p.messagesFrom == MessagesFrom.CHOSEN) p.messagesChosen else emptyList()
        return MessageRules.alertFor(sender, chosen, p.messageContactAlerts, p.messageAlert)
    }

    /** Decide about a conversation notification from an enabled messaging app (not a summary). */
    fun check(ctx: Context, sbn: StatusBarNotification, p: Prefs): MessageRules.Decision {
        val chat = chatOf(sbn)
        val d = if (chat == null) {
            MessageRules.Decision(MessageRules.Verdict.HOLD, "not a conversation (sender not identified)")
        } else {
            val cache = HashMap<String, Boolean>()
            MessageRules.decide(chat, p.allowedGroups, p.seenGroups) { s -> cache.getOrPut(s.identity) { senderAllowed(ctx, p, s) } }
        }
        RecentChecks.add(sbn, chat, d)
        return d
    }

    /** Remember the group chat in [sbn] for the group picker (bedtime on or off). */
    fun recordSeen(ctx: Context, sbn: StatusBarNotification, p: Prefs) {
        if (isSummary(sbn) || !isListed(ctx, p, sbn.packageName)) return
        val chat = runCatching { chatOf(sbn) }.getOrNull() ?: return
        if (!chat.isGroup) return
        MessageRules.recordSeen(p.seenGroups, chat, System.currentTimeMillis())?.let { p.seenGroups = it }
    }
}

/**
 * The last few messages the app looked at during bedtime, for "Recent checks" in Messages from:
 * what each app reported and what was decided. In memory only (gone when the app restarts),
 * never message text.
 */
object RecentChecks {
    data class Entry(
        val key: String,
        val time: Long,
        val pkg: String,
        val group: Boolean?,
        val groupName: String?,
        val sender: String?,
        val hasNumber: Boolean,
        val hasContactLink: Boolean,
        val hasChatId: Boolean,
        val verdict: MessageRules.Verdict,
        val reason: String,
    )

    private const val MAX = 20
    private val entries = ArrayDeque<Entry>()

    @Synchronized
    fun add(sbn: StatusBarNotification, chat: Chat?, d: MessageRules.Decision) {
        val s = chat?.others?.lastOrNull()?.sender
        val e = Entry(
            key = sbn.key,
            time = System.currentTimeMillis(),
            pkg = sbn.packageName,
            group = chat?.isGroup,
            groupName = chat?.title?.takeIf { chat.isGroup },
            sender = s?.name,
            hasNumber = s?.numbers?.isNotEmpty() == true,
            hasContactLink = s?.lookupUris?.isNotEmpty() == true,
            hasChatId = chat?.conversationId != null,
            verdict = d.verdict,
            reason = d.reason,
        )
        // The same chat checked again with the same outcome (re-posts, 2-minute re-checks): one line.
        entries.removeAll { it.key == e.key && it.verdict == e.verdict && it.reason == e.reason }
        entries.addFirst(e)
        while (entries.size > MAX) entries.removeLast()
    }

    @Synchronized
    fun list(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() = entries.clear()
}
