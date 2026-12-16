package app.bedtimemode

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/*
 * "Messages from": the rules, in plain Kotlin (no Android), so they run in unit tests
 * (MessagesTest). Reading a notification into a [Chat] and asking Contacts happens in [Messages].
 */

/** Whose messages still show (and make a sound) during bedtime. */
enum class MessagesFrom(val label: String, val needsContacts: Boolean = false) {
    NOBODY("Nobody"),
    STARRED("Starred contacts", needsContacts = true),
    CHOSEN("Chosen contacts"),
    CONTACTS("All contacts", needsContacts = true),
    /** Follows "Calls from" and its chosen contacts. */
    SAME_AS_CALLS("Same as calls"),
}

/** Who can get through in an allowed group chat. */
enum class GroupMode(val label: String) {
    EVERYONE("Everyone in this group"),
    ALLOWED_CONTACTS("Only my allowed contacts"),
}

/**
 * A group chat that may come through. [id] is the app's own chat ID (survives renames); null
 * for a group typed in by name, which then matches by name.
 */
data class AllowedGroup(val pkg: String, val name: String, val id: String?, val mode: GroupMode) {
    fun toJson(): JSONObject = JSONObject().put("pkg", pkg).put("name", name).put("id", id ?: "").put("mode", mode.name)

    companion object {
        fun listFrom(json: String?): List<AllowedGroup> = runCatching {
            val a = JSONArray(json ?: "[]")
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    AllowedGroup(
                        pkg = o.getString("pkg"),
                        name = o.getString("name"),
                        id = o.optString("id").ifEmpty { null },
                        mode = GroupMode.valueOf(o.optString("mode", GroupMode.EVERYONE.name)),
                    )
                }.getOrNull()
            }
        }.getOrDefault(emptyList())

        fun listToJson(list: List<AllowedGroup>): String = JSONArray(list.map { it.toJson() }).toString()
    }
}

/**
 * A group chat this phone has seen in a notification (bedtime on or off), for the group picker.
 * Only the app, the chat ID and the group's name are kept, never message text. [clean]: the name
 * came from a notification holding a single message, before apps like WhatsApp add a count
 * ("Family (3 messages)").
 */
data class SeenGroup(val pkg: String, val id: String?, val name: String, val clean: Boolean, val seenAt: Long) {
    fun toJson(): JSONObject = JSONObject().put("pkg", pkg).put("id", id ?: "").put("name", name)
        .put("clean", clean).put("seen", seenAt)

    companion object {
        fun listFrom(json: String?): List<SeenGroup> = runCatching {
            val a = JSONArray(json ?: "[]")
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                runCatching {
                    SeenGroup(o.getString("pkg"), o.optString("id").ifEmpty { null }, o.getString("name"), o.optBoolean("clean"), o.optLong("seen"))
                }.getOrNull()
            }
        }.getOrDefault(emptyList())

        fun listToJson(list: List<SeenGroup>): String = JSONArray(list.map { it.toJson() }).toString()
    }
}

/**
 * The person an app marks as the sender of a message (a `Person` in the notification): never
 * read from the notification's title or text, so it works in any language.
 */
data class Sender(
    val name: String?,
    val numbers: List<String> = emptyList(),
    /** Contact links (`content://com.android.contacts/…`). */
    val lookupUris: List<String> = emptyList(),
    /** The app's own ID for the person (Signal, Telegram X); not a phone number. */
    val key: String? = null,
    /** Bots and channels (Telegram X marks them). */
    val isBot: Boolean = false,
) {
    /** Something to recognise the person by. */
    val identifiable get() = !name.isNullOrBlank() || numbers.isNotEmpty() || lookupUris.isNotEmpty()

    /** Tells people in one chat apart. */
    val identity: String
        get() = key ?: numbers.firstOrNull()?.filter(Char::isDigit)?.takeLast(8)
            ?: lookupUris.firstOrNull() ?: name?.trim()?.lowercase(Locale.ROOT) ?: "?"

    fun asCaller() = Callers.Caller(numbers, lookupUris, listOfNotNull(name?.trim()?.takeIf { it.isNotEmpty() }))
}

/** One message in a conversation notification. [sender] null = sent by you. */
data class ChatMessage(val time: Long, val sender: Sender?)

/** What a messaging notification says about its conversation. */
data class Chat(
    val pkg: String,
    /** The app's own "group conversation" flag; null when the notification doesn't say. */
    val groupFlag: Boolean?,
    /** The conversation title (the group's name), never the notification title. */
    val title: String?,
    /** The app's chat ID (shortcut ID / LocusId), when it gives one. */
    val conversationId: String?,
    /** Oldest first. */
    val messages: List<ChatMessage>,
) {
    /**
     * The app's flag decides. Apps that don't set it but give a conversation title are treated
     * as a group: group chats stay hidden unless allowed, so that's the safe side.
     */
    val isGroup get() = groupFlag ?: (title != null)

    /** Messages from other people (not you), oldest first. */
    val others get() = sorted.filter { it.sender != null }

    val newest get() = sorted.lastOrNull()

    private val sorted get() = messages.sortedBy { it.time } // stable: ties keep the app's order
}

object MessageRules {
    enum class Verdict {
        /** Leave it in the shade. */
        SHOW,
        /** Hide it until bedtime ends. */
        HOLD,
        /** Hide it for a short while, then look again (allowed group waiting for an allowed contact). */
        WATCH,
    }

    /**
     * [chimeAt]: time of the newest message that deserves a sound, if any (the caller plays it
     * only once per message); [chimeBy]: who wrote it (their own Silent / Vibrate / Sound, see
     * [alertFor]). [reason]: plain words for "Recent checks".
     */
    data class Decision(
        val verdict: Verdict,
        val reason: String,
        val chimeAt: Long? = null,
        val group: AllowedGroup? = null,
        val chimeBy: Sender? = null,
    )

    /** At most this many seen groups are kept (oldest dropped). */
    const val MAX_SEEN = 300

    /** A seen group's "last seen" time is refreshed at most this often, to spare writes. */
    private const val SEEN_REFRESH_MS = 6 * 60 * 60_000L

    /**
     * The rules. [allowed] says whether a sender is an allowed contact ("Messages from").
     * Anything that can't be identified is held: never let a message through by mistake.
     */
    fun decide(chat: Chat, groups: List<AllowedGroup>, seen: List<SeenGroup>, allowed: (Sender) -> Boolean): Decision {
        val newest = chat.newest ?: return Decision(Verdict.HOLD, "sender not identified")
        val others = chat.others
        if (!chat.isGroup) {
            if (others.isEmpty()) return Decision(Verdict.HOLD, "no sender (only your own messages)")
            if (others.map { it.sender!!.identity }.distinct().size > 1) {
                return Decision(Verdict.HOLD, "several people in a one-to-one chat")
            }
            val s = others.last().sender!!
            return when {
                s.isBot -> Decision(Verdict.HOLD, "bot or channel")
                !s.identifiable -> Decision(Verdict.HOLD, "sender not identified")
                !allowed(s) -> Decision(Verdict.HOLD, "not an allowed contact")
                else -> Decision(Verdict.SHOW, "allowed contact", chimeAt = newest.time.takeIf { newest.sender != null }, chimeBy = s)
            }
        }
        val g = matchGroup(chat, groups, seen) ?: return Decision(Verdict.HOLD, "group not allowed")
        return when (g.mode) {
            GroupMode.EVERYONE -> Decision(
                Verdict.SHOW, "allowed group",
                chimeAt = newest.time.takeIf { newest.sender != null && !newest.sender.isBot },
                group = g,
                chimeBy = newest.sender,
            )
            GroupMode.ALLOWED_CONTACTS -> {
                val fromAllowed = others.filter { val s = it.sender!!; !s.isBot && s.identifiable && allowed(s) }
                if (fromAllowed.isEmpty()) {
                    Decision(Verdict.WATCH, "allowed group, no allowed contact wrote", group = g)
                } else {
                    // Other people's messages in the same notification show too, silently.
                    Decision(
                        Verdict.SHOW, "allowed group, allowed contact wrote",
                        chimeAt = newest.time.takeIf { fromAllowed.last() === newest },
                        group = g,
                        chimeBy = fromAllowed.last().sender,
                    )
                }
            }
        }
    }

    /**
     * The allowed group this chat belongs to: by chat ID first; groups without an ID (typed in by
     * name, or from apps without IDs) by name. Names are compared with the conversation title and
     * with the clean name seen earlier for this chat ID (titles may carry a message count). Two
     * groups with different IDs never match, even with the same name.
     */
    fun matchGroup(chat: Chat, groups: List<AllowedGroup>, seen: List<SeenGroup>): AllowedGroup? {
        val mine = groups.filter { it.pkg == chat.pkg }
        if (mine.isEmpty()) return null
        val id = chat.conversationId
        if (id != null) mine.firstOrNull { it.id == id }?.let { return it }
        val names = buildSet {
            chat.title?.let { add(norm(it)) }
            if (id != null) seen.filter { it.pkg == chat.pkg && it.id == id && it.clean }.forEach { add(norm(it.name)) }
        }
        return mine.firstOrNull { it.id == null && norm(it.name) in names }
    }

    /** The group's name without a message count: only from a notification holding one message. */
    fun cleanName(chat: Chat): String? =
        chat.title?.trim()?.takeIf { it.isNotEmpty() && chat.isGroup && chat.messages.size <= 1 }

    /**
     * [seen] with this chat remembered (newest first, capped at [MAX_SEEN]), or null when nothing
     * changed (no write needed). One-to-one chats and groups without a name are not kept.
     */
    fun recordSeen(seen: List<SeenGroup>, chat: Chat, now: Long): List<SeenGroup>? {
        if (!chat.isGroup) return null
        val title = chat.title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val clean = cleanName(chat) != null
        val id = chat.conversationId
        val i = seen.indexOfFirst {
            it.pkg == chat.pkg && if (id != null) it.id == id else it.id == null && norm(it.name) == norm(title)
        }
        if (i < 0) {
            return (listOf(SeenGroup(chat.pkg, id, title, clean, now)) + seen)
                .sortedByDescending { it.seenAt }.take(MAX_SEEN)
        }
        val old = seen[i]
        // A clean name wins over one with a count; a new clean name means the group was renamed.
        val name = if (clean || !old.clean) title else old.name
        val updated = old.copy(name = name, clean = clean || old.clean, seenAt = now)
        if (updated.name == old.name && updated.clean == old.clean && now - old.seenAt < SEEN_REFRESH_MS) return null
        return (seen.toMutableList().apply { set(i, updated) }).sortedByDescending { it.seenAt }
    }

    /** The effective "Messages from" when it follows calls. */
    fun effective(from: MessagesFrom, calls: CallsFrom): MessagesFrom = if (from != MessagesFrom.SAME_AS_CALLS) from else when (calls) {
        CallsFrom.NOBODY -> MessagesFrom.NOBODY
        CallsFrom.STARRED -> MessagesFrom.STARRED
        CallsFrom.CHOSEN -> MessagesFrom.CHOSEN
        CallsFrom.CONTACTS -> MessagesFrom.CONTACTS
    }

    /** Whether any message can come through at all (otherwise everything works as before). */
    fun inUse(from: MessagesFrom, calls: CallsFrom, groups: List<AllowedGroup>): Boolean =
        effective(from, calls) != MessagesFrom.NOBODY || groups.isNotEmpty()

    /**
     * Whether a message from [chatKey] with newest-message time [at] gets a sound: only messages
     * newer than the last one that chimed for this chat, sent during this bedtime and recently
     * (not an old one re-posted).
     */
    fun shouldChime(at: Long?, lastChimed: Long?, sessionStart: Long, now: Long): Boolean =
        at != null && at > (lastChimed ?: Long.MIN_VALUE) && at >= sessionStart && now - at < CHIME_MAX_AGE_MS

    const val CHIME_MAX_AGE_MS = 15 * 60_000L

    /**
     * What an allowed message from [sender] does while muted: the chosen contact's own Silent /
     * Vibrate / Sound ([perContact], by their stored number), else [general]. [chosen]: the
     * "Chosen contacts" of Messages from (empty when another choice is in use). Matched like
     * "Messages from" itself: number, then contact link, then name.
     */
    fun alertFor(sender: Sender?, chosen: List<ChosenContact>, perContact: Map<String, AppAlert>, general: AppAlert): AppAlert {
        val c = sender?.takeIf { it.identifiable && !it.isBot }?.asCaller() ?: return general
        val who = chosen.firstOrNull { Callers.matches(it, c) } ?: return general
        return perContact[who.number] ?: general
    }

    private fun norm(s: String) = s.trim().lowercase(Locale.ROOT)
}
