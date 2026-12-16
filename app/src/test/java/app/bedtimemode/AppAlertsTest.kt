package app.bedtimemode

import app.bedtimemode.AppAlerts.GROUP_ALERT_ALL
import app.bedtimemode.AppAlerts.GROUP_ALERT_CHILDREN
import app.bedtimemode.AppAlerts.GROUP_ALERT_SUMMARY
import app.bedtimemode.AppAlerts.Posted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sound / vibration choice for allowed apps ("Apps that can still notify"). */
class AppAlertsTest {
    private val plain = Posted(
        ongoing = false, callOrAlarm = false, importance = 3, isSummary = false, inGroup = false,
        groupAlert = GROUP_ALERT_ALL, onlyAlertOnce = false, alertedBefore = false,
    )

    @Test fun storedChoicesRoundTrip() {
        val m = mapOf("com.a" to AppAlert.SOUND, "com.b" to AppAlert.VIBRATE, "com.c" to AppAlert.SILENT)
        val stored = AppAlerts.toEntries(m)
        // Silent is the default, so it isn't stored.
        assertEquals(setOf("com.a=SOUND", "com.b=VIBRATE"), stored)
        assertEquals(mapOf("com.a" to AppAlert.SOUND, "com.b" to AppAlert.VIBRATE), AppAlerts.parse(stored))
    }

    @Test fun brokenStoredEntriesAreIgnored() {
        assertEquals(emptyMap<String, AppAlert>(), AppAlerts.parse(setOf("com.a=LOUD", "=SOUND", "com.b")))
    }

    @Test fun normalNotificationAlerts() {
        assertTrue(AppAlerts.wouldAlert(plain))
        assertTrue(AppAlerts.wouldAlert(plain.copy(importance = null)))
        assertTrue(AppAlerts.wouldAlert(plain.copy(importance = 4)))
    }

    @Test fun quietChannelsStayQuiet() {
        assertFalse(AppAlerts.wouldAlert(plain.copy(importance = 2)))
        assertFalse(AppAlerts.wouldAlert(plain.copy(importance = 0)))
    }

    @Test fun ongoingCallsAndAlarmsDontAlert() {
        assertFalse(AppAlerts.wouldAlert(plain.copy(ongoing = true)))
        assertFalse(AppAlerts.wouldAlert(plain.copy(callOrAlarm = true)))
    }

    @Test fun onlyAlertOnceUpdatesAlertOnce() {
        assertTrue(AppAlerts.wouldAlert(plain.copy(onlyAlertOnce = true)))
        assertFalse(AppAlerts.wouldAlert(plain.copy(onlyAlertOnce = true, alertedBefore = true)))
        // Without "alert once", an update alerts again (as Android does).
        assertTrue(AppAlerts.wouldAlert(plain.copy(alertedBefore = true)))
    }

    @Test fun bundlesAlertLikeAndroid() {
        val child = plain.copy(inGroup = true)
        val summary = plain.copy(inGroup = true, isSummary = true)
        assertTrue(AppAlerts.wouldAlert(child))
        assertTrue(AppAlerts.wouldAlert(summary))
        assertFalse(AppAlerts.wouldAlert(child.copy(groupAlert = GROUP_ALERT_SUMMARY)))
        assertTrue(AppAlerts.wouldAlert(summary.copy(groupAlert = GROUP_ALERT_SUMMARY)))
        assertTrue(AppAlerts.wouldAlert(child.copy(groupAlert = GROUP_ALERT_CHILDREN)))
        assertFalse(AppAlerts.wouldAlert(summary.copy(groupAlert = GROUP_ALERT_CHILDREN)))
        // Not in a bundle: "summary only" doesn't silence it.
        assertTrue(AppAlerts.wouldAlert(plain.copy(groupAlert = GROUP_ALERT_SUMMARY)))
    }

    @Test fun breakthroughReasons() {
        // A Do Not Disturb exception wins over the category.
        assertEquals("it may override do not disturb (on the phone's dnd exceptions)", AppAlerts.breakthroughReason("reminder", overridesDnd = true, alarmSound = false))
        assertEquals("it counts as an alarm", AppAlerts.breakthroughReason("reminder", overridesDnd = false, alarmSound = true))
        assertEquals("it counts as an alarm", AppAlerts.breakthroughReason("alarm", overridesDnd = false, alarmSound = false))
        assertEquals("reminders are allowed", AppAlerts.breakthroughReason("reminder", overridesDnd = false, alarmSound = false))
        assertEquals("reason unknown", AppAlerts.breakthroughReason(null, overridesDnd = false, alarmSound = false))
    }
}
