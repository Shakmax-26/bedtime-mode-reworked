package app.bedtimemode

import app.bedtimemode.MessageRules.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Messages from": who wrote, group or not, allowed groups, and when a message makes a sound. */
class MessagesTest {
    private val mom = ChosenContact("Mom", "+65 8123 4567", "0r1-MOMKEY")
    private val chosen = listOf(mom)

    /** The allowed-contact check used by the app for "Chosen contacts". */
    private val allowed: (Sender) -> Boolean = { s -> chosen.any { Callers.matches(it, s.asCaller()) } }

    private fun direct(vararg m: ChatMessage, pkg: String = "com.whatsapp", id: String? = "123@lid") =
        Chat(pkg, groupFlag = false, title = null, conversationId = id, messages = m.toList())

    private fun group(title: String?, vararg m: ChatMessage, id: String? = "fam@g.us", flag: Boolean? = true, pkg: String = "com.whatsapp") =
        Chat(pkg, groupFlag = flag, title = title, conversationId = id, messages = m.toList())

    private fun msg(time: Long, name: String?, number: String? = null, link: String? = null, key: String? = null, bot: Boolean = false) =
        ChatMessage(time, Sender(name, listOfNotNull(number), listOfNotNull(link), key, bot))

    private fun mine(time: Long) = ChatMessage(time, null)

    private fun decide(chat: Chat, groups: List<AllowedGroup> = emptyList(), seen: List<SeenGroup> = emptyList()) =
        MessageRules.decide(chat, groups, seen, allowed)

    // ---------- Who wrote ----------

    @Test fun senderMatchesByNumber() {
        val d = decide(direct(msg(1, "Mum (work)", number = "81234567")))
        assertEquals(Verdict.SHOW, d.verdict)
    }

    @Test fun senderMatchesByContactLink() {
        val link = "content://com.android.contacts/contacts/lookup/0r1-MOMKEY/42"
        assertEquals(Verdict.SHOW, decide(direct(msg(1, "M", link = link))).verdict)
        // Encoded the way Android writes it in a link.
        assertTrue(Callers.hasPathSegment("content://com.android.contacts/contacts/lookup/0r1%2DMOMKEY/42", "0r1-MOMKEY"))
        assertFalse(Callers.hasPathSegment("content://com.android.contacts/contacts/lookup/0r1-OTHER/42", "0r1-MOMKEY"))
    }

    @Test fun senderMatchesByNameIgnoringCase() {
        assertEquals(Verdict.SHOW, decide(direct(msg(1, " mom "))).verdict)
        assertEquals(Verdict.HOLD, decide(direct(msg(1, "Mommy"))).verdict)
    }

    @Test fun strangerIsHeld() {
        val d = decide(direct(msg(1, "Bob", number = "+65 9999 0000")))
        assertEquals(Verdict.HOLD, d.verdict)
        assertEquals("not an allowed contact", d.reason)
    }

    @Test fun botsAndChannelsAreHeldEvenWithAnAllowedName() {
        assertEquals(Verdict.HOLD, decide(direct(msg(1, "Mom", bot = true))).verdict)
    }

    @Test fun unidentifiedSenderIsHeld() {
        assertEquals(Verdict.HOLD, decide(direct(msg(1, null))).verdict)
        assertEquals(Verdict.HOLD, decide(direct(msg(1, "  "))).verdict)
        assertEquals(Verdict.HOLD, decide(direct()).verdict)
    }

    @Test fun onlyYourOwnMessagesAreHeld() {
        assertEquals(Verdict.HOLD, decide(direct(mine(1), mine(2))).verdict)
    }

    @Test fun yourReplyDoesNotChangeWhoTheChatIsWith() {
        val d = decide(direct(msg(1, "Mom"), mine(2)))
        assertEquals(Verdict.SHOW, d.verdict)
        assertNull("your own reply makes no sound", d.chimeAt)
    }

    @Test fun severalPeopleInAOneToOneChatAreHeld() {
        val d = decide(direct(msg(1, "Mom"), msg(2, "Bob")))
        assertEquals(Verdict.HOLD, d.verdict)
        assertEquals("several people in a one-to-one chat", d.reason)
    }

    @Test fun samePersonTwiceIsOnePerson() {
        assertEquals(Verdict.SHOW, decide(direct(msg(1, "Mom", key = "k1"), msg(2, "Mom", key = "k1"))).verdict)
    }

    // ---------- Group or not ----------

    @Test fun groupFlagDecides() {
        assertTrue(group("Family", msg(1, "Mom")).isGroup)
        assertFalse(direct(msg(1, "Mom")).isGroup)
        // Flag says one-to-one even with a title: the app knows.
        assertFalse(group("Mom", msg(1, "Mom"), flag = false).isGroup)
    }

    @Test fun noFlagButATitleCountsAsAGroup() {
        assertTrue(group("Family", msg(1, "Mom"), flag = null).isGroup)
        assertFalse(group(null, msg(1, "Mom"), flag = null).isGroup)
    }

    @Test fun groupsStayHiddenEvenWhenAnAllowedContactWrites() {
        val d = decide(group("Family", msg(1, "Mom")))
        assertEquals(Verdict.HOLD, d.verdict)
        assertEquals("group not allowed", d.reason)
    }

    // ---------- Allowed groups ----------

    private val family = AllowedGroup("com.whatsapp", "Family", "fam@g.us", GroupMode.EVERYONE)

    @Test fun allowedGroupMatchesByChatId() {
        assertEquals(Verdict.SHOW, decide(group("Family", msg(1, "Bob")), listOf(family)).verdict)
    }

    @Test fun renamedGroupStillMatchesByChatId() {
        assertEquals(Verdict.SHOW, decide(group("Family ❤", msg(1, "Bob")), listOf(family)).verdict)
    }

    @Test fun sameNameDifferentChatIdDoesNotMatch() {
        assertEquals(Verdict.HOLD, decide(group("Family", msg(1, "Bob"), id = "other@g.us"), listOf(family)).verdict)
    }

    @Test fun pickedGroupNeedsItsChatIdWhenItHasOne() {
        assertEquals(Verdict.HOLD, decide(group("Family", msg(1, "Bob"), id = null), listOf(family)).verdict)
    }

    @Test fun groupOfAnotherAppDoesNotMatch() {
        assertEquals(Verdict.HOLD, decide(group("Family", msg(1, "Bob"), pkg = "org.telegram.messenger"), listOf(family)).verdict)
    }

    @Test fun typedNameMatchesTitle() {
        val typed = AllowedGroup("com.whatsapp", "family", null, GroupMode.EVERYONE)
        assertEquals(Verdict.SHOW, decide(group("Family", msg(1, "Bob"), id = "x@g.us"), listOf(typed)).verdict)
        assertEquals(Verdict.SHOW, decide(group(" Family ", msg(1, "Bob"), id = null), listOf(typed)).verdict)
    }

    @Test fun typedNameMatchesTheCleanNameSeenEarlierWhenTheTitleHasACount() {
        val typed = AllowedGroup("com.whatsapp", "Family", null, GroupMode.EVERYONE)
        val counted = group("Family (3 messages)", msg(1, "A"), msg(2, "B"), msg(3, "C"), id = "fam@g.us")
        assertEquals(Verdict.HOLD, decide(counted, listOf(typed)).verdict)
        val seen = listOf(SeenGroup("com.whatsapp", "fam@g.us", "Family", clean = true, seenAt = 1))
        assertEquals(Verdict.SHOW, decide(counted, listOf(typed), seen).verdict)
        // A name seen only with a count is not used.
        val unclean = listOf(SeenGroup("com.whatsapp", "fam@g.us", "Family", clean = false, seenAt = 1))
        assertEquals(Verdict.HOLD, decide(counted, listOf(typed), unclean).verdict)
    }

    @Test fun onlyAllowedContactsWaitsUntilOneWrites() {
        val g = listOf(family.copy(mode = GroupMode.ALLOWED_CONTACTS))
        val waiting = decide(group("Family", msg(1, "Bob")), g)
        assertEquals(Verdict.WATCH, waiting.verdict)
        val wrote = decide(group("Family", msg(1, "Bob"), msg(2, "Mom")), g)
        assertEquals(Verdict.SHOW, wrote.verdict)
        assertEquals(2L, wrote.chimeAt)
    }

    @Test fun onlyAllowedContactsStaysShownSilentlyWhileTheAllowedMessageIsThere() {
        val g = listOf(family.copy(mode = GroupMode.ALLOWED_CONTACTS))
        val d = decide(group("Family", msg(1, "Mom"), msg(2, "Bob")), g)
        assertEquals(Verdict.SHOW, d.verdict)
        assertNull("Bob's message makes no sound", d.chimeAt)
    }

    @Test fun onlyAllowedContactsIgnoresBotsWithAnAllowedName() {
        val g = listOf(family.copy(mode = GroupMode.ALLOWED_CONTACTS))
        assertEquals(Verdict.WATCH, decide(group("Family", msg(1, "Mom", bot = true)), g).verdict)
    }

    @Test fun everyoneGroupChimesForAnyoneButYou() {
        assertEquals(5L, decide(group("Family", msg(5, "Bob")), listOf(family)).chimeAt)
        assertNull(decide(group("Family", msg(5, "Bob"), mine(6)), listOf(family)).chimeAt)
    }

    // ---------- Same as calls ----------

    @Test fun sameAsCallsFollowsCalls() {
        assertEquals(MessagesFrom.STARRED, MessageRules.effective(MessagesFrom.SAME_AS_CALLS, CallsFrom.STARRED))
        assertEquals(MessagesFrom.NOBODY, MessageRules.effective(MessagesFrom.SAME_AS_CALLS, CallsFrom.NOBODY))
        assertEquals(MessagesFrom.CONTACTS, MessageRules.effective(MessagesFrom.CONTACTS, CallsFrom.NOBODY))
    }

    @Test fun featureIsOffUntilSomeoneOrSomeGroupIsAllowed() {
        assertFalse(MessageRules.inUse(MessagesFrom.NOBODY, CallsFrom.STARRED, emptyList()))
        assertFalse(MessageRules.inUse(MessagesFrom.SAME_AS_CALLS, CallsFrom.NOBODY, emptyList()))
        assertTrue(MessageRules.inUse(MessagesFrom.SAME_AS_CALLS, CallsFrom.CHOSEN, emptyList()))
        assertTrue(MessageRules.inUse(MessagesFrom.NOBODY, CallsFrom.NOBODY, listOf(family)))
    }

    // ---------- Sound ----------

    @Test fun eachMessageChimesOnce() {
        val start = 1_000L
        val now = 10_000L
        assertTrue(MessageRules.shouldChime(9_000, null, start, now))
        assertFalse("re-posted, same message", MessageRules.shouldChime(9_000, 9_000, start, now))
        assertTrue("a newer message", MessageRules.shouldChime(9_500, 9_000, start, now))
        assertFalse("sent before bedtime", MessageRules.shouldChime(500, null, start, now))
        assertFalse("nothing to chime", MessageRules.shouldChime(null, null, start, now))
        assertFalse("an old one brought back", MessageRules.shouldChime(9_000, null, start, 9_000 + MessageRules.CHIME_MAX_AGE_MS))
    }

    // ---------- Seen groups ----------

    @Test fun seenGroupsKeepNameAndIdOnly() {
        val seen = MessageRules.recordSeen(emptyList(), group("Family", msg(1, "Bob")), now = 100)!!
        assertEquals(listOf(SeenGroup("com.whatsapp", "fam@g.us", "Family", clean = true, seenAt = 100)), seen)
        assertNull("one-to-one chats are not kept", MessageRules.recordSeen(seen, direct(msg(1, "Mom")), 200))
        assertNull("no name, nothing to show", MessageRules.recordSeen(seen, group(null, msg(1, "Bob"), id = "x"), 200))
    }

    @Test fun seenGroupNameWithACountDoesNotReplaceTheCleanOne() {
        val seen = listOf(SeenGroup("com.whatsapp", "fam@g.us", "Family", clean = true, seenAt = 100))
        val counted = group("Family (2 messages)", msg(1, "A"), msg(2, "B"))
        assertNull("nothing changed yet (recently seen)", MessageRules.recordSeen(seen, counted, 200))
        val later = MessageRules.recordSeen(seen, counted, 100 + 7 * 60 * 60_000L)!!
        assertEquals("Family", later.single().name)
        assertTrue(later.single().clean)
    }

    @Test fun firstSeenWithACountIsKeptUntilACleanNameArrives() {
        val first = MessageRules.recordSeen(emptyList(), group("Family (2 messages)", msg(1, "A"), msg(2, "B")), 100)!!
        assertFalse(first.single().clean)
        val clean = MessageRules.recordSeen(first, group("Family", msg(3, "A")), 200)!!
        assertEquals("Family", clean.single().name)
        assertTrue(clean.single().clean)
    }

    @Test fun renamedGroupUpdatesItsName() {
        val seen = listOf(SeenGroup("com.whatsapp", "fam@g.us", "Family", clean = true, seenAt = 100))
        val renamed = MessageRules.recordSeen(seen, group("Family 2026", msg(1, "Bob")), 200)!!
        assertEquals(1, renamed.size)
        assertEquals("Family 2026", renamed.single().name)
    }

    @Test fun groupsWithoutIdAreKeptByName() {
        val a = MessageRules.recordSeen(emptyList(), group("Book club", msg(1, "Bob"), id = null, pkg = "com.example.sms"), 100)!!
        val again = MessageRules.recordSeen(a, group("book club", msg(2, "Bob"), id = null, pkg = "com.example.sms"), 200) ?: a
        assertEquals("same group, any letter case", 1, again.size)
        val b = MessageRules.recordSeen(a, group("Book club", msg(1, "Bob"), id = null, pkg = "com.other"), 300)!!
        assertEquals(2, b.size)
    }

    @Test fun seenGroupsAreCapped() {
        var seen = emptyList<SeenGroup>()
        for (i in 0 until MessageRules.MAX_SEEN + 20) {
            seen = MessageRules.recordSeen(seen, group("G$i", msg(1, "Bob"), id = "g$i"), now = i.toLong())!!
        }
        assertEquals(MessageRules.MAX_SEEN, seen.size)
        assertEquals("newest first", "G${MessageRules.MAX_SEEN + 19}", seen.first().name)
        assertTrue("oldest dropped", seen.none { it.name == "G0" })
    }

    // ---------- Stored settings ----------

    @Test fun allowedGroupsSurviveSaving() {
        val list = listOf(family, AllowedGroup("org.telegram.messenger", "Book club", null, GroupMode.ALLOWED_CONTACTS))
        assertEquals(list, AllowedGroup.listFrom(AllowedGroup.listToJson(list)))
        assertEquals(emptyList<AllowedGroup>(), AllowedGroup.listFrom("not json"))
    }

    @Test fun seenGroupsSurviveSaving() {
        val list = listOf(SeenGroup("com.whatsapp", null, "Family", clean = false, seenAt = 5))
        assertEquals(list, SeenGroup.listFrom(SeenGroup.listToJson(list)))
    }

    // ---------- Silent / Vibrate / Sound per person ----------

    private val dad = ChosenContact("Dad", "+65 9000 1111", null)

    private fun alert(sender: Sender?, perContact: Map<String, AppAlert>, general: AppAlert = AppAlert.SOUND) =
        MessageRules.alertFor(sender, listOf(mom, dad), perContact, general)

    @Test fun eachChosenContactHasTheirOwnChoice() {
        val choices = mapOf(mom.number to AppAlert.SILENT, dad.number to AppAlert.VIBRATE)
        // Matched like Messages from itself: by number, contact link or name.
        assertEquals(AppAlert.SILENT, alert(Sender("Mum (work)", numbers = listOf("81234567")), choices))
        assertEquals(AppAlert.SILENT, alert(Sender("M", lookupUris = listOf("content://com.android.contacts/contacts/lookup/0r1-MOMKEY/42")), choices))
        assertEquals(AppAlert.VIBRATE, alert(Sender("dad"), choices))
    }

    @Test fun withoutTheirOwnChoiceTheGeneralOneApplies() {
        assertEquals(AppAlert.VIBRATE, alert(Sender("Dad"), mapOf(mom.number to AppAlert.SILENT), general = AppAlert.VIBRATE))
        // Not a chosen contact (an "Everyone" group, starred contacts…), unknown or a bot.
        assertEquals(AppAlert.SOUND, alert(Sender("Bob"), mapOf(mom.number to AppAlert.SILENT)))
        assertEquals(AppAlert.SOUND, alert(null, mapOf(mom.number to AppAlert.SILENT)))
        assertEquals(AppAlert.SOUND, alert(Sender("Mom", isBot = true), mapOf(mom.number to AppAlert.SILENT)))
        assertEquals(AppAlert.SILENT, MessageRules.alertFor(Sender("Mom"), emptyList(), mapOf(mom.number to AppAlert.VIBRATE), AppAlert.SILENT))
    }

    @Test fun theSoundIsChosenByWhoWrote() {
        assertEquals("Mom", decide(direct(msg(1, "Mom"))).chimeBy?.name)
        // In an "only my allowed contacts" group: the allowed contact, not whoever wrote last.
        val g = listOf(family.copy(mode = GroupMode.ALLOWED_CONTACTS))
        assertEquals("Mom", decide(group("Family", msg(1, "Mom"), msg(2, "Bob")), g).chimeBy?.name)
        assertEquals("Bob", decide(group("Family", msg(1, "Mom"), msg(2, "Bob")), listOf(family)).chimeBy?.name)
    }

    @Test fun perPersonChoicesSurviveSaving() {
        val m = mapOf(mom.number to AppAlert.SILENT, dad.number to AppAlert.SOUND)
        // Every choice is stored, Silent included (missing means "follow the general one").
        assertEquals(m, AppAlerts.parse(AppAlerts.toEntries(m, default = null)))
    }
}
