package com.guimi.photoframe.power

import com.guimi.photoframe.data.FrameSettingsData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ScreenOffScheduleCalculatorTest {

    private val tz: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun timeMs(year: Int, month1Based: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(tz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month1Based - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun defaultSettingsNeverTriggerScreenOff() {
        val defaults = FrameSettingsData()
        assertFalse(defaults.screenOffEnabled)
        assertTrue(defaults.nightModeEnabled)

        val midnight = timeMs(2026, 12, 28, 23, 30)
        val decision = ScreenOffScheduleCalculator.evaluate(
            settings = defaults,
            nowMillis = midnight,
            manualScreenOff = false,
            tempWakeUntilMs = 0L,
            timeZone = tz
        )
        assertFalse(decision.shouldBeScreenOff)
        assertNull(decision.nextTransition)
    }

    @Test
    fun crossMidnightWeekdaysMaskHandlesFridayNightAndSaturdayMorning() {
        // 2026-12-25 = Friday, 2026-12-26 = Saturday, 2026-12-28 = Monday
        val s = FrameSettingsData(
            screenOffEnabled = true,
            screenOffStartMinute = 23 * 60,
            screenOffEndMinute = 7 * 60,
            screenOffDaysMask = ScreenOffScheduleCalculator.MASK_WEEKDAYS
        )

        // Friday 23:30 -> inside Friday's overnight window
        assertTrue(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 25, 23, 30), tz))
        // Saturday 02:15 -> still inside Friday's overnight tail
        assertTrue(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 26, 2, 15), tz))
        // Saturday 07:00 -> exact wake boundary (exclusive)
        assertFalse(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 26, 7, 0), tz))
        // Saturday 23:30 -> Saturday is NOT enabled in MASK_WEEKDAYS
        assertFalse(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 26, 23, 30), tz))
        // Sunday 03:00 -> yesterday (Saturday) was NOT enabled
        assertFalse(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 27, 3, 0), tz))
        // Monday 23:00 -> exact start boundary (inclusive)
        assertTrue(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 28, 23, 0), tz))
    }

    @Test
    fun daytimeWindowOnlyMatchesEnabledDayAndInterval() {
        // 2026-12-28 = Monday
        val s = FrameSettingsData(
            screenOffEnabled = true,
            screenOffStartMinute = 9 * 60,
            screenOffEndMinute = 18 * 60,
            screenOffDaysMask = ScreenOffScheduleCalculator.MASK_WEEKDAYS
        )

        assertFalse(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 28, 8, 59), tz))
        assertTrue(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 28, 9, 0), tz))
        assertTrue(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 28, 17, 59), tz))
        assertFalse(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 28, 18, 0), tz))
        // Saturday 12:00 -> weekend not enabled
        assertFalse(ScreenOffScheduleCalculator.isWithinScheduleWindow(s, timeMs(2026, 12, 26, 12, 0), tz))
    }

    @Test
    fun nextScheduleTransitionSkipsDisabledDaysAndFindsWakeTime() {
        val s = FrameSettingsData(
            screenOffEnabled = true,
            screenOffStartMinute = 23 * 60,
            screenOffEndMinute = 7 * 60,
            screenOffDaysMask = ScreenOffScheduleCalculator.MASK_WEEKDAYS
        )

        // Saturday 10:00 -> next SCREEN_OFF should skip Sat & Sun and land on Monday 2026-12-28 23:00
        val nextOff = ScreenOffScheduleCalculator.nextScheduleTransition(s, timeMs(2026, 12, 26, 10, 0), tz)
        assertNotNull(nextOff)
        assertEquals(ScreenTransitionType.SCREEN_OFF, nextOff!!.type)
        assertEquals(timeMs(2026, 12, 28, 23, 0), nextOff.triggerAtMs)

        // Friday 23:30 (inside window) -> next WAKE_UP should be Saturday 2026-12-26 07:00
        val nextWake = ScreenOffScheduleCalculator.nextScheduleTransition(s, timeMs(2026, 12, 25, 23, 30), tz)
        assertNotNull(nextWake)
        assertEquals(ScreenTransitionType.WAKE_UP, nextWake!!.type)
        assertEquals(timeMs(2026, 12, 26, 7, 0), nextWake.triggerAtMs)
    }

    @Test
    fun tempWakeOverrideAndCountdownPrecedence() {
        val now = timeMs(2026, 12, 28, 23, 30)
        val scheduled = FrameSettingsData(
            screenOffEnabled = true,
            screenOffStartMinute = 23 * 60,
            screenOffEndMinute = 7 * 60,
            screenOffDaysMask = ScreenOffScheduleCalculator.MASK_ALL_DAYS
        )

        // Temporary wake overrides active scheduled window
        val woken = ScreenOffScheduleCalculator.evaluate(
            settings = scheduled,
            nowMillis = now,
            manualScreenOff = false,
            tempWakeUntilMs = now + 15 * 60_000L,
            timeZone = tz
        )
        assertFalse(woken.shouldBeScreenOff)

        // Expired countdown triggers screen-off even when recurring schedule is disabled
        val withExpiredCountdown = FrameSettingsData(
            screenOffEnabled = false,
            countdownOffAtMs = now - 1_000L
        )
        val cdDecision = ScreenOffScheduleCalculator.evaluate(
            settings = withExpiredCountdown,
            nowMillis = now,
            manualScreenOff = false,
            tempWakeUntilMs = 0L,
            timeZone = tz
        )
        assertTrue(cdDecision.shouldBeScreenOff)
        assertTrue(cdDecision.countdownExpired)
        assertEquals("countdown", cdDecision.reason)

        // Active future countdown reports remaining seconds without turning off yet
        val withFutureCountdown = FrameSettingsData(
            screenOffEnabled = false,
            countdownOffAtMs = now + 90_000L
        )
        val futureDecision = ScreenOffScheduleCalculator.evaluate(
            settings = withFutureCountdown,
            nowMillis = now,
            manualScreenOff = false,
            tempWakeUntilMs = 0L,
            timeZone = tz
        )
        assertFalse(futureDecision.shouldBeScreenOff)
        assertEquals(90L, futureDecision.countdownRemainingSec)
    }

    @Test
    fun formattingAndParsingHelpersWorkCleanly() {
        assertEquals("23:00", ScreenOffScheduleCalculator.formatMinuteOfDay(23 * 60))
        assertEquals("07:30", ScreenOffScheduleCalculator.formatMinuteOfDay(7 * 60 + 30))
        assertEquals(1350, ScreenOffScheduleCalculator.parseMinuteOfDay("22:30", 0))
        assertEquals(420, ScreenOffScheduleCalculator.parseMinuteOfDay("invalid", 420))
        assertEquals("每天", ScreenOffScheduleCalculator.formatDaysMaskLabel(ScreenOffScheduleCalculator.MASK_ALL_DAYS))
        assertEquals("工作日", ScreenOffScheduleCalculator.formatDaysMaskLabel(ScreenOffScheduleCalculator.MASK_WEEKDAYS))
        assertEquals("周末", ScreenOffScheduleCalculator.formatDaysMaskLabel(ScreenOffScheduleCalculator.MASK_WEEKENDS))
        assertEquals("周一、三、五", ScreenOffScheduleCalculator.formatDaysMaskLabel(0b0010101))
    }
}
