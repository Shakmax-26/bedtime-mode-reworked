package app.bedtimemode

import android.service.notification.NotificationListenerService
import app.bedtimemode.Returns.Arrival
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When Do Not Disturb is lifted after a night: once the hidden notifications are back. */
class ReturnsTest {
    @Test fun nothingHiddenIsBackAtOnce() {
        assertEquals(Arrival.BACK, Returns.arrival(emptySet(), emptySet(), emptySet()))
        assertTrue(Returns.canLift(Arrival.BACK, waitedMs = 0, arrivingMs = 0))
    }

    @Test fun allInTheShadeIsBack() {
        assertEquals(Arrival.BACK, Returns.arrival(setOf("a", "b"), setOf("a", "b", "other"), setOf("x")))
    }

    @Test fun stillHiddenKeepsWaiting() {
        assertEquals(Arrival.HIDDEN, Returns.arrival(setOf("a", "b"), setOf("a"), setOf("b")))
        assertFalse(Returns.canLift(Arrival.HIDDEN, waitedMs = 3_999, arrivingMs = 0))
    }

    @Test fun cantTellMeansStillHidden() {
        assertEquals(Arrival.HIDDEN, Returns.arrival(setOf("a"), emptySet(), snoozed = null))
        assertEquals(Arrival.HIDDEN, Returns.arrival(setOf("a"), active = null, snoozed = emptySet()))
    }

    @Test fun leftTheHiddenListButNotInTheShadeYet() {
        // On its way, or its app removed it during the night: wait a moment, not the full time.
        assertEquals(Arrival.ARRIVING, Returns.arrival(setOf("a", "b"), setOf("a"), emptySet()))
        assertFalse(Returns.canLift(Arrival.ARRIVING, waitedMs = 300, arrivingMs = Returns.ARRIVING_GRACE_MS - 1))
        assertTrue(Returns.canLift(Arrival.ARRIVING, waitedMs = 900, arrivingMs = Returns.ARRIVING_GRACE_MS))
    }

    @Test fun neverLongerThanBefore() {
        assertTrue(Returns.canLift(Arrival.HIDDEN, waitedMs = Returns.LIFT_MAX_MS, arrivingMs = 0))
        assertTrue(Returns.canLift(Arrival.ARRIVING, waitedMs = Returns.LIFT_MAX_MS, arrivingMs = 0))
    }

    @Test fun goneOnceAndroidHidesNoneOfThem() {
        assertTrue(Returns.gone(setOf("a", "b"), emptySet()))
        assertTrue(Returns.gone(setOf("a", "b"), setOf("other")))
        assertFalse(Returns.gone(setOf("a", "b"), setOf("b")))
        assertFalse(Returns.gone(setOf("a"), null)) // can't tell: keep trying
    }

    @Test fun whatTheUserDealtWithNeedsNoCopy() {
        assertTrue(Returns.seenByUser(NotificationListenerService.REASON_CLICK, shown = false))
        assertTrue(Returns.seenByUser(NotificationListenerService.REASON_CANCEL, shown = false))
        assertTrue(Returns.seenByUser(NotificationListenerService.REASON_CANCEL_ALL, shown = false))
        // An allowed message that was showing: its app cleared it when it was opened.
        assertTrue(Returns.seenByUser(NotificationListenerService.REASON_APP_CANCEL, shown = true))
    }

    @Test fun hiddenOrWithdrawnUnseenStillCounts() {
        assertFalse(Returns.seenByUser(NotificationListenerService.REASON_SNOOZED, shown = true))
        assertFalse(Returns.seenByUser(NotificationListenerService.REASON_APP_CANCEL, shown = false))
    }
}
