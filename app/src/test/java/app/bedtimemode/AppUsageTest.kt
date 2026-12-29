package app.bedtimemode

import app.bedtimemode.AppUsage.ScreenEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Was the app on the screen after this notification was hidden?" */
class AppUsageTest {
    @Test fun leavingTheAppCounts() {
        // Gmail opened 22:22:17, a mail hidden at 22:22:19, Gmail left at 22:23:00: seen.
        val r = AppUsage.lastOnScreen(listOf(ScreenEvent("gm", true, 1000), ScreenEvent("gm", false, 44_000)), now = 100_000)
        assertEquals(44_000L, r["gm"])
    }

    @Test fun stillOpenCountsAsNow() {
        val r = AppUsage.lastOnScreen(listOf(ScreenEvent("gm", true, 1000)), now = 100_000)
        assertEquals(100_000L, r["gm"])
    }

    @Test fun activitySwitchInsideAppStaysOpen() {
        // New activity resumes before the old one pauses: still on screen.
        val r = AppUsage.lastOnScreen(
            listOf(ScreenEvent("gm", true, 1000), ScreenEvent("gm", true, 2000), ScreenEvent("gm", false, 2100)),
            now = 100_000,
        )
        assertEquals(100_000L, r["gm"])
    }

    @Test fun otherAppsDontCount() {
        val r = AppUsage.lastOnScreen(listOf(ScreenEvent("wa", true, 1000), ScreenEvent("wa", false, 2000)), now = 100_000)
        assertNull(r["gm"])
    }

    private val twice = listOf(
        ScreenEvent("gm", true, 1000), ScreenEvent("gm", false, 2000), ScreenEvent("wa", true, 2500), ScreenEvent("wa", false, 2600),
        ScreenEvent("gm", true, 5000), ScreenEvent("gm", false, 6000), ScreenEvent("gm", true, 9000),
    )

    @Test fun firstOpenedAfterItWasHidden() {
        assertEquals(5000L, AppUsage.firstOnScreen(twice, "gm", after = 3000))
        assertEquals(9000L, AppUsage.firstOnScreen(twice, "gm", after = 7000))
    }

    @Test fun openWhenItWasHiddenCountsAsThen() {
        assertEquals(1500L, AppUsage.firstOnScreen(twice, "gm", after = 1500))
        assertEquals(9500L, AppUsage.firstOnScreen(twice, "gm", after = 9500)) // never left since
        // Opened before the first event we know of.
        assertEquals(100L, AppUsage.firstOnScreen(listOf(ScreenEvent("gm", false, 200)), "gm", after = 100))
    }

    /** 2026-12-22: WhatsApp took back two chats overnight without being opened on the phone. */
    @Test fun notOpenedOnThisPhone() {
        assertNull(AppUsage.firstOnScreen(twice, "wa", after = 3000))
        assertNull(AppUsage.firstOnScreen(twice, "never", after = 0))
    }
}
