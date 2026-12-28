package com.guimi.photoframe.power

import com.guimi.photoframe.data.FrameSettingsData
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class ScreenTransitionType {
    SCREEN_OFF,
    WAKE_UP
}

data class NextScreenTransition(
    val type: ScreenTransitionType,
    val triggerAtMs: Long
)

data class ScreenOffDecision(
    val shouldBeScreenOff: Boolean,
    val reason: String,
    val countdownExpired: Boolean,
    val countdownRemainingSec: Long,
    val nextTransition: NextScreenTransition?
)

/**
 * Pure JVM schedule calculator for timed screen-off, weekday bitmasks, cross-midnight windows,
 * temporary wake overrides, and one-shot sleep countdowns.
 *
 * Bitmask convention (7 bits):
 *  - bit 0 (1 << 0) = Monday
 *  - bit 1 (1 << 1) = Tuesday
 *  - ...
 *  - bit 6 (1 << 6) = Sunday
 */
object ScreenOffScheduleCalculator {

    const val MASK_ALL_DAYS: Int = 0b1111111 // 127
    const val MASK_WEEKDAYS: Int = 0b0011111 // Mon-Fri (31)
    const val MASK_WEEKENDS: Int = 0b1100000 // Sat-Sun (96)
    const val MINUTES_PER_DAY: Int = 24 * 60
    const val TEMP_WAKE_OVERRIDE_MS: Long = 30L * 60L * 1000L

    fun dayBitFromCalendarDow(calendarDow: Int): Int = when (calendarDow) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        Calendar.SUNDAY -> 6
        else -> 0
    }

    fun isDayEnabled(daysMask: Int, dayBit: Int): Boolean {
        val normalized = daysMask and MASK_ALL_DAYS
        return (normalized and (1 shl dayBit)) != 0
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val clamped = minuteOfDay.coerceIn(0, MINUTES_PER_DAY - 1)
        val h = clamped / 60
        val m = clamped % 60
        return String.format(Locale.US, "%02d:%02d", h, m)
    }

    fun parseMinuteOfDay(hhmm: String?, fallback: Int): Int {
        val raw = hhmm?.trim().orEmpty()
        val parts = raw.split(':')
        if (parts.size != 2) return fallback.coerceIn(0, MINUTES_PER_DAY - 1)
        val h = parts[0].toIntOrNull() ?: return fallback.coerceIn(0, MINUTES_PER_DAY - 1)
        val m = parts[1].toIntOrNull() ?: return fallback.coerceIn(0, MINUTES_PER_DAY - 1)
        if (h !in 0..23 || m !in 0..59) return fallback.coerceIn(0, MINUTES_PER_DAY - 1)
        return h * 60 + m
    }

    fun formatDaysMaskLabel(daysMask: Int): String {
        val m = daysMask and MASK_ALL_DAYS
        return when (m) {
            MASK_ALL_DAYS -> "每天"
            MASK_WEEKDAYS -> "工作日"
            MASK_WEEKENDS -> "周末"
            0 -> "未选星期"
            else -> {
                val names = listOf("一", "二", "三", "四", "五", "六", "日")
                "周" + names.filterIndexed { idx, _ -> isDayEnabled(m, idx) }.joinToString("、")
            }
        }
    }

    /**
     * Checks whether [nowMillis] falls inside the configured recurring screen-off window.
     * Supports both daytime windows (e.g. 09:00 -> 18:00) and cross-midnight windows (e.g. 23:00 -> 07:00).
     */
    fun isWithinScheduleWindow(
        settings: FrameSettingsData,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        if (!settings.screenOffEnabled) return false
        val mask = settings.screenOffDaysMask and MASK_ALL_DAYS
        if (mask == 0) return false

        val startMin = settings.screenOffStartMinute.coerceIn(0, MINUTES_PER_DAY - 1)
        val endMin = settings.screenOffEndMinute.coerceIn(0, MINUTES_PER_DAY - 1)
        if (startMin == endMin) return false

        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val todayBit = dayBitFromCalendarDow(cal.get(Calendar.DAY_OF_WEEK))
        val yesterdayBit = (todayBit + 6) % 7

        return if (startMin < endMin) {
            // Same-day window, e.g., 09:00 -> 18:00
            isDayEnabled(mask, todayBit) && nowMin in startMin until endMin
        } else {
            // Cross-midnight window, e.g., 23:00 -> 07:00
            (isDayEnabled(mask, todayBit) && nowMin >= startMin) ||
                (isDayEnabled(mask, yesterdayBit) && nowMin < endMin)
        }
    }

    /**
     * Computes the exact next scheduled transition (SCREEN_OFF or WAKE_UP) strictly after [nowMillis].
     */
    fun nextScheduleTransition(
        settings: FrameSettingsData,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): NextScreenTransition? {
        if (!settings.screenOffEnabled) return null
        val mask = settings.screenOffDaysMask and MASK_ALL_DAYS
        if (mask == 0) return null

        val startMin = settings.screenOffStartMinute.coerceIn(0, MINUTES_PER_DAY - 1)
        val endMin = settings.screenOffEndMinute.coerceIn(0, MINUTES_PER_DAY - 1)
        if (startMin == endMin) return null

        val currentlyInWindow = isWithinScheduleWindow(settings, nowMillis, timeZone)
        val baseCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (currentlyInWindow) {
            // Find the upcoming WAKE_UP moment (endMin of today if before endMin, or tomorrow if cross-midnight evening)
            val wakeCal = (baseCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, endMin / 60)
                set(Calendar.MINUTE, endMin % 60)
                if (timeInMillis <= nowMillis) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            return NextScreenTransition(ScreenTransitionType.WAKE_UP, wakeCal.timeInMillis)
        }

        // Otherwise scan up to 8 days for the next enabled SCREEN_OFF startMin strictly after nowMillis
        for (dayOffset in 0..7) {
            val cand = (baseCal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
                set(Calendar.HOUR_OF_DAY, startMin / 60)
                set(Calendar.MINUTE, startMin % 60)
            }
            val bit = dayBitFromCalendarDow(cand.get(Calendar.DAY_OF_WEEK))
            if (isDayEnabled(mask, bit) && cand.timeInMillis > nowMillis) {
                return NextScreenTransition(ScreenTransitionType.SCREEN_OFF, cand.timeInMillis)
            }
        }
        return null
    }

    /**
     * Evaluates the desired screen-off state considering manual sleep, active countdown,
     * recurring schedule window, and temporary wake override.
     */
    fun evaluate(
        settings: FrameSettingsData,
        nowMillis: Long,
        manualScreenOff: Boolean,
        tempWakeUntilMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): ScreenOffDecision {
        val countdownTarget = settings.countdownOffAtMs
        val countdownExpired = countdownTarget > 0L && nowMillis >= countdownTarget
        val remainingSec = if (countdownTarget > nowMillis) {
            ((countdownTarget - nowMillis) + 999L) / 1000L
        } else {
            0L
        }

        val inSchedule = isWithinScheduleWindow(settings, nowMillis, timeZone)
        val tempWakeActive = tempWakeUntilMs > nowMillis
        val next = nextScheduleTransition(settings, nowMillis, timeZone)

        return when {
            manualScreenOff -> ScreenOffDecision(
                shouldBeScreenOff = true,
                reason = "manual",
                countdownExpired = countdownExpired,
                countdownRemainingSec = 0L,
                nextTransition = next
            )
            countdownExpired -> ScreenOffDecision(
                shouldBeScreenOff = true,
                reason = "countdown",
                countdownExpired = true,
                countdownRemainingSec = 0L,
                nextTransition = next
            )
            inSchedule && !tempWakeActive -> ScreenOffDecision(
                shouldBeScreenOff = true,
                reason = "scheduled",
                countdownExpired = false,
                countdownRemainingSec = remainingSec,
                nextTransition = next
            )
            else -> ScreenOffDecision(
                shouldBeScreenOff = false,
                reason = "",
                countdownExpired = false,
                countdownRemainingSec = remainingSec,
                nextTransition = next
            )
        }
    }
}
