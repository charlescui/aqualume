package com.guimi.photoframe.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class FrameSettings(context: Context) {

    private val prefs = context.getSharedPreferences("guimi_frame_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FrameSettingsData> = _state.asStateFlow()

    val current: FrameSettingsData get() = _state.value

    private fun load(): FrameSettingsData = FrameSettingsData(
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
        autoStartOnBoot = prefs.getBoolean("autoStartOnBoot", true)
    )

    @Synchronized
    fun update(transform: (FrameSettingsData) -> FrameSettingsData): FrameSettingsData {
        val updated = transform(_state.value).let {
            it.copy(
                slideIntervalSec = it.slideIntervalSec.coerceIn(3, 600),
                nightStartHour = it.nightStartHour.coerceIn(0, 23),
                nightEndHour = it.nightEndHour.coerceIn(0, 23)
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
            .putBoolean("autoStartOnBoot", updated.autoStartOnBoot)
            .apply()
        _state.value = updated
        return updated
    }

    fun updateFromJson(json: JSONObject): FrameSettingsData = update { cur ->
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
            autoStartOnBoot = if (json.has("autoStartOnBoot")) json.optBoolean("autoStartOnBoot", cur.autoStartOnBoot) else cur.autoStartOnBoot
        )
    }
}
