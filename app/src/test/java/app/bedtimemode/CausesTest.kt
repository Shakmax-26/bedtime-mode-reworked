package app.bedtimemode

import app.bedtimemode.Causes.Cause
import app.bedtimemode.Causes.Why
import app.bedtimemode.Causes.causeOf
import app.bedtimemode.LostCopies.Line
import app.bedtimemode.ui.causeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CausesTest {
    @Test fun updatedOrClosedAfterItWasHidden() {
        assertEquals(Cause(Why.UPDATED, 200), causeOf(100, Cause(Why.UPDATED, 200), opened = null, usageKnown = true))
        // Known without usage access too.
        assertEquals(Cause(Why.CLOSED, 200), causeOf(100, Cause(Why.CLOSED, 200), opened = null, usageKnown = false))
    }

    /** A version posted after the update makes the hidden one valid again. */
    @Test fun updateBeforeTheNewestVersionIsNotTheCause() {
        assertEquals(Cause(Why.UNKNOWN), causeOf(300, Cause(Why.UPDATED, 200), opened = null, usageKnown = true))
        assertNull(causeOf(300, Cause(Why.UPDATED, 200), opened = null, usageKnown = false))
    }

    @Test fun whateverCameFirst() {
        assertEquals(Cause(Why.OPENED, 150), causeOf(100, Cause(Why.UPDATED, 200), opened = 150, usageKnown = true))
        assertEquals(Cause(Why.UPDATED, 120), causeOf(100, Cause(Why.UPDATED, 120), opened = 150, usageKnown = true))
        assertEquals(Cause(Why.OPENED, 150), causeOf(100, null, opened = 150, usageKnown = true))
    }

    @Test fun nothingKnownIsNotAGuess() {
        assertNull(causeOf(100, null, opened = null, usageKnown = false))
        assertNull(causeText(null, "WhatsApp"))
        // 2026-12-29: we blamed a computer nobody had used.
        assertFalse(causeText(Cause(Why.UNKNOWN), "WhatsApp")!!.contains("computer"))
    }

    @Test fun survivesSaving() {
        for (w in Why.entries) assertEquals(Cause(w, 1_798_500_000_000), Cause.parse(Cause(w, 1_798_500_000_000).toString()))
        for (bad in listOf("", "UPDATED", "UPDATED@", "MOVED@12", "@12")) assertNull(bad, Cause.parse(bad))
    }

    private fun line(text: String, at: Long) = Line(text, at, null)

    /** 2026-12-24: WhatsApp put a chat back itself minutes after its copy was posted. */
    @Test fun realChatReplacesTheCopy() {
        val copy = listOf(line("Hi", 1), line("Call me", 2))
        assertTrue(LostCopies.covers(now = copy, copy = copy))
        assertTrue(LostCopies.covers(now = copy + line("Hello?", 3), copy = copy))
    }

    @Test fun copyStaysIfSomethingIsOnlyInIt() {
        val copy = listOf(line("Hi", 1), line("Call me", 2))
        assertFalse(LostCopies.covers(now = listOf(line("Hello?", 3)), copy = copy))
        assertFalse(LostCopies.covers(now = listOf(line("Call me", 2)), copy = copy))
        // The same words at another time are another message.
        assertFalse(LostCopies.covers(now = listOf(line("Hi", 5), line("Call me", 6)), copy = copy))
        // Not a chat: can't be told, so it stays.
        assertFalse(LostCopies.covers(now = copy, copy = emptyList()))
        assertFalse(LostCopies.covers(now = emptyList(), copy = copy))
    }
}
