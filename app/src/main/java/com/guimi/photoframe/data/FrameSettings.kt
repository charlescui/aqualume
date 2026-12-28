package com.guimi.photoframe.data

import android.content.Context
import com.guimi.photoframe.power.ScreenOffScheduleCalculator
import com.guimi.photoframe.power.ScreenScheduleManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class FrameSettings(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("guimi_frame_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FrameSettingsData> = _state.asStateFlow()

    val current: FrameSettingsData get() = _state.value

    private fun load(): FrameSettingsData {
        val rawCountdown = prefs.getLong("countdownOffAtMs", 0L)
        val validCountdown = if (rawCountdown > System.currentTimeMillis()) rawCountdown else 0L
        return FrameSettingsData(
            displayMode = DisplayMode.fromString(prefs.getString("displayMode", null)),
            transitionEffect = TransitionEffect.fromString(prefs.getString("transitionEffect", TransitionEffect.RANDOM.name)),
            slideIntervalSec = prefs.getInt("slideIntervalSec", 12).coerceIn(3, 600),
            playOrder = PlayOrder.fromString(prefs.getString("playOrder", null)),
            kenBurnsEnabled = prefs.getBoolean("kenBurnsEnabled", true),
            videoMuted = prefs.getBoolean("videoMuted", true),
            showClock = prefs.getBoolean("showClock", true),
            showCaption = prefs.getBoolean("showCaption", true),
            showCornerQr = prefs.getBoolean("showCornerQr", true),
            orientationLock = OrientationLock.fromString(prefs.getString("orientationLock", null)),
            nightModeEnabled = prefs.getBoolean("nightModeEnabled", true),
            nightStartHour = prefs.getInt("nightStartHour", 23).coerceIn(0, 23),
            nightEndHour = prefs.getInt("nightEndHour", 7).coerceIn(0, 23),
            screenOffEnabled = prefs.getBoolean("screenOffEnabled", false),
            screenOffStartMinute = prefs.getInt("screenOffStartMinute", 23 * 60)
                .coerceIn(0, ScreenOffScheduleCalculator.MINUTES_PER_DAY - 1),
            screenOffEndMinute = prefs.getInt("screenOffEndMinute", 7 * 60)
                .coerceIn(0, ScreenOffScheduleCalculator.MINUTES_PER_DAY - 1),
            screenOffDaysMask = prefs.getInt("screenOffDaysMask", ScreenOffScheduleCalculator.MASK_ALL_DAYS) and
                ScreenOffScheduleCalculator.MASK_ALL_DAYS,
            countdownOffAtMs = validCountdown,
            autoStartOnBoot = prefs.getBoolean("autoStartOnBoot", true)
        )
    }

    @Synchronized
    fun update(transform: (FrameSettingsData) -> FrameSettingsData): FrameSettingsData {
        val prev = _state.value
        val updated = transform(prev).let {
            it.copy(
                slideIntervalSec = it.slideIntervalSec.coerceIn(3, 600),
                nightStartHour = it.nightStartHour.coerceIn(0, 23),
                nightEndHour = it.nightEndHour.coerceIn(0, 23),
                screenOffStartMinute = it.screenOffStartMinute.coerceIn(0, ScreenOffScheduleCalculator.MINUTES_PER_DAY - 1),
                screenOffEndMinute = it.screenOffEndMinute.coerceIn(0, ScreenOffScheduleCalculator.MINUTES_PER_DAY - 1),
                screenOffDaysMask = it.screenOffDaysMask and ScreenOffScheduleCalculator.MASK_ALL_DAYS,
                countdownOffAtMs = it.countdownOffAtMs.coerceAtLeast(0L)
            )
        }
        prefs.edit()
            .putString("displayMode", updated.displayMode.name)
            .putString("transitionEffect", updated.transitionEffect.name)
            .putInt("slideIntervalSec", updated.slideIntervalSec)
            .putString("playOrder", updated.playOrder.name)
            .putBoolean("kenBurnsEnabled", updated.kenBurnsEnabled)
            .putBoolean("videoMuted", updated.videoMuted)
            .putBoolean("showClock", updated.showClock)
            .putBoolean("showCaption", updated.showCaption)
            .putBoolean("showCornerQr", updated.showCornerQr)
            .putString("orientationLock", updated.orientationLock.name)
            .putBoolean("nightModeEnabled", updated.nightModeEnabled)
            .putInt("nightStartHour", updated.nightStartHour)
            .putInt("nightEndHour", updated.nightEndHour)
            .putBoolean("screenOffEnabled", updated.screenOffEnabled)
            .putInt("screenOffStartMinute", updated.screenOffStartMinute)
            .putInt("screenOffEndMinute", updated.screenOffEndMinute)
            .putInt("screenOffDaysMask", updated.screenOffDaysMask)
            .putLong("countdownOffAtMs", updated.countdownOffAtMs)
            .putBoolean("autoStartOnBoot", updated.autoStartOnBoot)
            .apply()
        _state.value = updated

        val scheduleChanged = prev.screenOffEnabled != updated.screenOffEnabled ||
            prev.screenOffStartMinute != updated.screenOffStartMinute ||
            prev.screenOffEndMinute != updated.screenOffEndMinute ||
            prev.screenOffDaysMask != updated.screenOffDaysMask ||
            prev.countdownOffAtMs != updated.countdownOffAtMs
        if (scheduleChanged) {
            runCatching { ScreenScheduleManager.rescheduleAll(appContext, updated) }
        }
        return updated
    }

    fun updateFromJson(json: JSONObject): FrameSettingsData = update { cur ->
        val nextStartMin = when {
            json.has("screenOffStartTime") ->
                ScreenOffScheduleCalculator.parseMinuteOfDay(json.optString("screenOffStartTime"), cur.screenOffStartMinute)
            json.has("screenOffStartMinute") ->
                json.optInt("screenOffStartMinute", cur.screenOffStartMinute)
            else -> cur.screenOffStartMinute
        }
        val nextEndMin = when {
            json.has("screenOffEndTime") ->
                ScreenOffScheduleCalculator.parseMinuteOfDay(json.optString("screenOffEndTime"), cur.screenOffEndMinute)
            json.has("screenOffEndMinute") ->
                json.optInt("screenOffEndMinute", cur.screenOffEndMinute)
            else -> cur.screenOffEndMinute
        }
        val nextCountdown = when {
            json.has("countdownMinutes") -> {
                val mins = json.optInt("countdownMinutes", 0)
                if (mins > 0) System.currentTimeMillis() + mins.coerceIn(1, 720) * 60_000L else 0L
            }
            json.has("countdownOffAtMs") -> json.optLong("countdownOffAtMs", 0L)
            else -> cur.countdownOffAtMs
        }

        cur.copy(
            displayMode = if (json.has("displayMode")) DisplayMode.fromString(json.optString("displayMode")) else cur.displayMode,
            transitionEffect = if (json.has("transitionEffect")) TransitionEffect.fromString(json.optString("transitionEffect")) else cur.transitionEffect,
            slideIntervalSec = if (json.has("slideIntervalSec")) json.optInt("slideIntervalSec", cur.slideIntervalSec) else cur.slideIntervalSec,
            playOrder = if (json.has("playOrder")) PlayOrder.fromString(json.optString("playOrder")) else cur.playOrder,
            kenBurnsEnabled = if (json.has("kenBurnsEnabled")) json.optBoolean("kenBurnsEnabled", cur.kenBurnsEnabled) else cur.kenBurnsEnabled,
            videoMuted = if (json.has("videoMuted")) json.optBoolean("videoMuted", cur.videoMuted) else cur.videoMuted,
            showClock = if (json.has("showClock")) json.optBoolean("showClock", cur.showClock) else cur.showClock,
            showCaption = if (json.has("showCaption")) json.optBoolean("showCaption", cur.showCaption) else cur.showCaption,
            showCornerQr = if (json.has("showCornerQr")) json.optBoolean("showCornerQr", cur.showCornerQr) else cur.showCornerQr,
            orientationLock = if (json.has("orientationLock")) OrientationLock.fromString(json.optString("orientationLock")) else cur.orientationLock,
            nightModeEnabled = if (json.has("nightModeEnabled")) json.optBoolean("nightModeEnabled", cur.nightModeEnabled) else cur.nightModeEnabled,
            nightStartHour = if (json.has("nightStartHour")) json.optInt("nightStartHour", cur.nightStartHour) else cur.nightStartHour,
            nightEndHour = if (json.has("nightEndHour")) json.optInt("nightEndHour", cur.nightEndHour) else cur.nightEndHour,
            screenOffEnabled = if (json.has("screenOffEnabled")) json.optBoolean("screenOffEnabled", cur.screenOffEnabled) else cur.screenOffEnabled,
            screenOffStartMinute = nextStartMin,
            screenOffEndMinute = nextEndMin,
            screenOffDaysMask = if (json.has("screenOffDaysMask")) json.optInt("screenOffDaysMask", cur.screenOffDaysMask) else cur.screenOffDaysMask,
            countdownOffAtMs = nextCountdown,
            autoStartOnBoot = if (json.has("autoStartOnBoot")) json.optBoolean("autoStartOnBoot", cur.autoStartOnBoot) else cur.autoStartOnBoot
        )
    }
}
