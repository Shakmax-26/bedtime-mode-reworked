package app.bedtimemode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

/** The on/off rules: schedule, manual on (tile / app) and manual off ("Turn off for tonight"). */
class EvaluateTest {
    private val zone = ZoneId.of("Asia/Singapore")
    private val night = ScheduleConfig(true, 21 * 60, 8 * 60, DayOfWeek.entries.toSet())
    private val noSchedule = night.copy(enabled = false)

    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone)
    private fun ms(z: ZonedDateTime) = z.toInstant().toEpochMilli()

    private fun eval(cfg: ScheduleConfig, now: ZonedDateTime, mode: OverrideMode = OverrideMode.NONE, until: Long = 0) =
        Bedtime.evaluate(cfg, mode, until, now)

    @Test fun scheduledNight() {
        val st = eval(night, at(2, 23))
        assertTrue(st.active)
        assertFalse(st.manual)
        assertEquals(ms(at(3, 8)), st.endsAt)
        assertEquals(ms(at(3, 8)), st.nextChangeAt)
    }

    @Test fun daytimeShowsNextStart() {
        val st = eval(night, at(3, 12))
        assertFalse(st.active)
        assertEquals(ms(at(3, 21)), st.nextStartAt)
        assertEquals(ms(at(3, 21)), st.nextChangeAt)
    }

    @Test fun manualOnDuringTheDayLastsUntilEndOfNextNight() {
        val until = Bedtime.manualOnUntil(night, at(3, 12))
        assertEquals(ms(at(4, 8)), until)
        val st = eval(night, at(3, 12), OverrideMode.ON, until!!)
        assertTrue(st.active)
        assertTrue(st.manual)
        assertEquals(ms(at(4, 8)), st.endsAt)
    }

    @Test fun manualOnDuringANightJustFollowsTheSchedule() {
        assertNull(Bedtime.manualOnUntil(night, at(2, 23)))
    }

    @Test fun manualOnWithoutScheduleIsForever() {
        val until = Bedtime.manualOnUntil(noSchedule, at(3, 12))
        assertEquals(Bedtime.FOREVER, until)
        val st = eval(noSchedule, at(3, 12), OverrideMode.ON, until!!)
        assertTrue(st.active)
        assertEquals(Bedtime.FOREVER, st.endsAt)
        assertNull(st.nextChangeAt)
    }

    @Test fun turnOffForTonight() {
        val until = Bedtime.manualOffUntil(night, at(3, 2))
        assertEquals(ms(at(3, 8)), until)
        val st = eval(night, at(3, 2), OverrideMode.OFF, until!!)
        assertFalse(st.active)
        assertTrue(st.manual)
        assertEquals(ms(at(3, 8)), st.nextChangeAt)
        // The next bedtime is tonight's start, not the end of the pause.
        assertEquals(ms(at(3, 21)), st.nextStartAt)
    }

    @Test fun manualOffOutsideANightIsNothing() {
        assertNull(Bedtime.manualOffUntil(night, at(3, 12)))
    }

    @Test fun expiredOverrideIsIgnored() {
        val st = eval(night, at(3, 12), OverrideMode.ON, ms(at(3, 11)))
        assertFalse(st.active)
        assertFalse(st.manual)
    }

    // --- Changing the times keeps "Turn off for tonight" / "Turn on now" ---

    private fun afterChange(cfg: ScheduleConfig, now: ZonedDateTime, mode: OverrideMode, until: Long) =
        Bedtime.overrideAfterScheduleChange(cfg, mode, until, now)

    @Test fun pauseKeptWhenEndTimeMoves() {
        // Paused at 23:00 (until 08:00), then wake-up moved to 07:00: still paused, until 07:00.
        val r = afterChange(night.copy(endMinute = 7 * 60), at(2, 23), OverrideMode.OFF, ms(at(3, 8)))
        assertEquals(OverrideMode.OFF to ms(at(3, 7)), r)
    }

    @Test fun pauseCoversLaterStartTonight() {
        // Paused at 21:30, then bedtime moved to 23:00: tonight's 23:00 night is skipped too.
        val r = afterChange(night.copy(startMinute = 23 * 60), at(2, 21, 30), OverrideMode.OFF, ms(at(3, 8)))
        assertEquals(OverrideMode.OFF to ms(at(3, 8)), r)
        assertFalse(eval(night.copy(startMinute = 23 * 60), at(2, 23, 30), r.first, r.second).active)
        assertTrue(eval(night.copy(startMinute = 23 * 60), at(3, 23, 30), r.first, r.second).active)
    }

    @Test fun pauseDroppedWhenNoNightLeftToSkip() {
        // Paused at 07:00 (until 08:00), then wake-up moved to 06:30: tonight's night is already over.
        val r = afterChange(night.copy(endMinute = 6 * 60 + 30), at(3, 7), OverrideMode.OFF, ms(at(3, 8)))
        assertEquals(OverrideMode.NONE to 0L, r)
    }

    @Test fun manualOnMovesToNewNightEnd() {
        val r = afterChange(night.copy(endMinute = 9 * 60), at(3, 12), OverrideMode.ON, ms(at(4, 8)))
        assertEquals(OverrideMode.ON to ms(at(4, 9)), r)
    }

    @Test fun expiredOverrideIsCleared() {
        assertEquals(OverrideMode.NONE to 0L, afterChange(night, at(3, 12), OverrideMode.OFF, ms(at(3, 8))))
    }

    // --- Only while charging (tests from Bedtime Mode Reworked 1.5, see Power.kt) ---

    @Test fun scheduledNightWaitsForTheCharger() {
        val st = Bedtime.needCharger(eval(night, at(2, 23))) { false }
        assertFalse(st.active)
        assertTrue(st.waiting)
        assertNull(st.endsAt)
        // Still wakes up when the night is over.
        assertEquals(ms(at(3, 8)), st.nextChangeAt)
    }

    @Test fun scheduledNightRunsOnTheCharger() {
        val st = eval(night, at(2, 23))
        assertEquals(st, Bedtime.needCharger(st) { true })
    }

    @Test fun manualOnIgnoresTheCharger() {
        val until = Bedtime.manualOnUntil(night, at(2, 23), whileCharging = true)
        assertEquals(ms(at(3, 8)), until)
        val st = eval(night, at(2, 23), OverrideMode.ON, until!!)
        assertEquals(st, Bedtime.needCharger(st) { false })
        assertTrue(st.active)
    }

    @Test fun manualOnOutsideScheduleInChargingModeEndsAfterTheNextNight() {
        assertEquals(ms(at(4, 8)), Bedtime.manualOnUntil(night, at(3, 12), whileCharging = true))
        assertEquals(Bedtime.FOREVER, Bedtime.manualOnUntil(noSchedule, at(3, 12), whileCharging = true))
    }

    @Test fun daytimeAndPausedNightsDontWait() {
        assertFalse(Bedtime.needCharger(eval(night, at(3, 12))) { false }.waiting)
        assertFalse(Bedtime.needCharger(eval(night, at(3, 2), OverrideMode.OFF, ms(at(3, 8)))) { false }.waiting)
    }

    @Test fun manualOnStaysWhenTimesChangeDuringAChargingNight() {
        val cfg = night.copy(endMinute = 7 * 60)
        val r = Bedtime.overrideAfterScheduleChange(cfg, OverrideMode.ON, ms(at(3, 8)), at(2, 23), whileCharging = true)
        assertEquals(OverrideMode.ON to ms(at(3, 7)), r)
        val off = Bedtime.overrideAfterScheduleChange(cfg, OverrideMode.OFF, Bedtime.FOREVER, at(2, 23), whileCharging = true)
        assertEquals(OverrideMode.OFF to Bedtime.FOREVER, off)
    }

    @Test fun manualOffInChargingModeLastsUntilAChargerTransition() {
        val st = eval(night, at(2, 23), OverrideMode.OFF, Bedtime.FOREVER)
        assertFalse(st.active)
        assertTrue(st.manual)
        assertNull(st.nextChangeAt)
        assertEquals(ms(at(3, 21)), st.nextStartAt)
    }

    private fun charging(
        st: Status, appliedActive: Boolean = true, chargingUntil: Long = ms(at(3, 8)),
        suppressedUntil: Long = 0L, now: ZonedDateTime, connected: Boolean,
    ) = Bedtime.evaluateCharging(st, appliedActive, chargingUntil, suppressedUntil, ms(now)) { connected }

    @Test fun chargingNightWaitsWhenUnpluggedDuringSchedule() {
        val st = charging(eval(night, at(2, 23)), now = at(2, 23), connected = false)
        assertFalse(st.active)
        assertTrue(st.waiting)
    }

    @Test fun chargingNightRunsWhenPluggedDuringSchedule() {
        val st = charging(eval(night, at(2, 23)), now = at(2, 23), connected = true)
        assertTrue(st.active)
        assertEquals(ms(at(3, 8)), st.endsAt)
    }

    @Test fun chargingSessionContinuesPastEndOnlyWhileConnected() {
        val afterEnd = eval(night, at(3, 9))
        val on = charging(afterEnd, now = at(3, 9), connected = true)
        assertTrue(on.active)
        assertEquals(Bedtime.FOREVER, on.endsAt)
        assertNull(on.nextChangeAt)

        val off = charging(afterEnd, now = at(3, 9), connected = false)
        assertFalse(off.active)
        assertFalse(off.waiting)
    }

    @Test fun alarmSuppressionWinsOverChargerRestart() {
        val scheduled = eval(night, at(2, 23))
        val st = charging(scheduled, suppressedUntil = ms(at(3, 8)), now = at(2, 23), connected = true)
        assertFalse(st.active)
        assertFalse(st.waiting)
    }

    @Test fun alarmSuppressionBlocksRestartUntilScheduleEnd() {
        val scheduled = eval(night, at(2, 23))
        val suppressed = Bedtime.suppressForAlarm(scheduled, ms(at(3, 8)), ms(at(3, 6, 50)))
        assertFalse(suppressed.active)
        assertFalse(suppressed.waiting)
        // After the window ends the next night can start normally.
        assertTrue(Bedtime.suppressForAlarm(eval(night, at(3, 23)), ms(at(3, 8)), ms(at(3, 23))).active)
    }

    @Test fun manualOnWinsOverAlarmSuppression() {
        val until = Bedtime.manualOnUntil(night, at(3, 2), whileCharging = true)
        val manual = eval(night, at(3, 2), OverrideMode.ON, until!!)
        assertTrue(Bedtime.suppressForAlarm(manual, ms(at(3, 8)), ms(at(3, 2))).active)
    }

    @Test fun shortUnplugDoesntCount() {
        assertTrue(Power.inGrace(1_000, 1_000 + Power.GRACE_MS - 1))
        assertFalse(Power.inGrace(1_000, 1_000 + Power.GRACE_MS))
        assertFalse(Power.inGrace(0, 5))
    }

    @Test fun chargerBroadcastSteps() {
        assertEquals(Power.Step.PLUG, Power.eventStep(knownPlugged = false, plugged = true))
        assertEquals(Power.Step.NONE, Power.eventStep(knownPlugged = true, plugged = true))
        assertEquals(Power.Step.WAIT_UNPLUG, Power.eventStep(knownPlugged = true, plugged = false))
        assertEquals(Power.Step.NONE, Power.eventStep(knownPlugged = false, plugged = false))
    }

    @Test fun looseCablePlugBackIsNotARealUnplug() {
        assertTrue(Power.unplugConfirmed(knownPlugged = true, stillPlugged = false))
        assertFalse(Power.unplugConfirmed(knownPlugged = true, stillPlugged = true))
        assertFalse(Power.unplugConfirmed(knownPlugged = false, stillPlugged = false))
    }

    @Test fun interruptedNightIsOneNight() {
        val first = SessionRecord(100, 200, 3, 2, emptyMap(), missing = listOf("0|c|1"), causes = mapOf("0|c|1" to Causes.Cause(Causes.Why.OPENED, 150), "0|a|1" to Causes.Cause(Causes.Why.UNKNOWN)))
        val r = Returns.continued(
            first, end = 400,
            night = setOf("0|a|1", "0|b|1", "0|c|1", "0|d|1"),
            again = setOf("0|a|1", "0|d|1"),
            pending = setOf("0|a|1", "0|d|1"),
        )
        assertEquals(100L, r.start)
        assertEquals(400L, r.end)
        assertEquals(4, r.held)
        assertEquals(1, r.returned) // only b is back so far
        assertEquals(listOf("0|c|1"), r.missing)
        assertEquals(mapOf("0|c|1" to Causes.Cause(Causes.Why.OPENED, 150)), r.causes)
    }

    @Test fun chargingSessionDoesNotRestartAfterItEnded() {
        assertFalse(charging(eval(night, at(3, 9)), appliedActive = false, now = at(3, 9), connected = true).active)
    }
}
