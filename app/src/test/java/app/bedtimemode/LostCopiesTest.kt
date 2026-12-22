package app.bedtimemode

import app.bedtimemode.LostCopies.Skip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A real case (2026-12-08): 12 not back, only 2 deserved a copy. */
class LostCopiesTest {
    private fun item(pkg: String, at: Long, title: String = "t$at", text: String = "x", noCopy: Boolean = false) =
        HeldItem(at, pkg, title, text, "0|$pkg|$at", noCopy)

    private fun skips(items: List<HeldItem>, opened: Map<String, Long>?, shown: Set<Triple<String, String, String>> = emptySet()) =
        LostCopies.plan(items, opened, shown).map { it.second }

    @Test fun groupSummaryAndMediaNeverCopied() {
        val r = skips(listOf(item("gm", 1, noCopy = true), item("namida", 2, noCopy = true), item("gm", 3)), null)
        assertEquals(listOf(Skip.SUMMARY_OR_MEDIA, Skip.SUMMARY_OR_MEDIA, null), r)
    }

    @Test fun appOpenedAfterHidingMeansRead() {
        val items = listOf(item("line", 100), item("line", 300), item("gm", 100))
        val r = skips(items, opened = mapOf("line" to 200L, "gm" to 50L))
        assertEquals(listOf(Skip.OPENED, null, null), r)
    }

    @Test fun withoutUsageAccessOpenedCheckIsSkipped() {
        assertEquals(listOf<Skip?>(null), skips(listOf(item("line", 100)), opened = null))
    }

    @Test fun sameContentCopiedOnce() {
        val a = item("gm", 1, "Simkl", "How was your first week?")
        val b = item("gm", 2, "Simkl", "How was your first week?")
        assertEquals(listOf(null, Skip.DUPLICATE), skips(listOf(a, b), emptyMap()))
    }

    @Test fun alreadyBackUnderAnotherKey() {
        val a = item("gm", 1, "Simkl", "Hi")
        assertEquals(listOf(Skip.BACK), skips(listOf(a), emptyMap(), setOf(Triple("gm", "Simkl", "Hi"))))
    }

    /** 2026-12-22: "Charging complete", "Updating offline maps 0%" and "Alarm will ring soon" got copies. */
    @Test fun statusNoticesThatEndedGetNoCopy() {
        val charging = item("com.android.systemui", 1).copy(status = true)
        val whatsapp = item("com.whatsapp", 2)
        assertEquals(listOf(Skip.STATUS, null), skips(listOf(charging, whatsapp), emptyMap()))
    }

    /**
     * 2026-12-22: four Gmail emails got no copy because Gmail was opened later. Opening it for one
     * email clears them all, so by default ([Prefs.bringBackOpened]) that isn't checked.
     */
    @Test fun openingTheAppDoesntLoseTheOthers() {
        val gmail = listOf(item("gm", 100, "USPS"), item("gm", 200, "Jay"), item("gm", 300, "Isrentals"))
        assertEquals(listOf<Skip?>(null, null, null), skips(gmail, opened = null))
    }

    /** Android 15+ gives us the same stand-in text for every sensitive one: not duplicates. */
    @Test fun sensitiveOnesAreNeverDuplicates() {
        val hidden = "Sensitive notification content hidden"
        val two = listOf(item("gm", 1, "Gmail", hidden), item("gm", 2, "Gmail", hidden))
        val shown = setOf(Triple("gm", "Gmail", hidden))
        assertEquals(listOf<Skip?>(null, null), LostCopies.plan(two, null, shown, redacted = hidden).map { it.second })
    }

    @Test fun whatCountsAsAStatusNotice() {
        fun status(pkg: String = "com.example", category: String? = null, progress: Boolean = false, text: String = "", clocks: Set<String> = emptySet()) =
            HeldLog.isStatus(pkg, category, progress, text, clocks)
        assertTrue(status(pkg = "com.android.systemui"))
        assertTrue(status(progress = true))
        assertTrue(status(category = "progress"))
        assertTrue(status(category = "navigation"))
        assertTrue(status(pkg = "com.oneplus.deskclock", clocks = setOf("com.oneplus.deskclock")))
        assertFalse(status(pkg = "com.whatsapp", category = "msg", clocks = setOf("com.oneplus.deskclock")))
        assertFalse(status(pkg = "com.google.android.gm", category = "email"))
        assertFalse(status(pkg = "com.google.android.apps.tasks", category = "reminder"))
        assertTrue(status(pkg = "com.google.android.apps.maps", text = "Home • 0%"))
        assertTrue(status(text = "45 %"))
        assertFalse(status(pkg = "com.ringapp", text = "Your Front Door's battery is at 10%"))
        assertFalse(status(text = "Everything 50% off today"))
        // Might be a real alert (baby monitor, doorbell): never dropped.
        for (c in listOf("status", "service", "alarm", "sys", "event")) assertFalse(c, status(pkg = "com.nanit.baby", category = c))
    }
}
