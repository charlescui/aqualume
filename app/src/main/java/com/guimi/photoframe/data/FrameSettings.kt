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
        slideIntervalSec = prefs.getInt("slideIntervalSec", 12).coerceIn(3, 600),
        playOrder = PlayOrder.fromString(prefs.getString("playOrder", null)),
        kenBurnsEnabled = prefs.getBoolean("kenBurnsEnabled", true),
        videoMuted = prefs.getBoolean("videoMuted", true),
        showClock = prefs.getBoolean("showClock", true),
        showCornerQr = prefs.getBoolean("showCornerQr", true),
        orientationLock = OrientationLock.fromString(prefs.getString("orientationLock", null)),
        autoStartOnBoot = prefs.getBoolean("autoStartOnBoot", true)
    )

    @Synchronized
    fun update(transform: (FrameSettingsData) -> FrameSettingsData): FrameSettingsData {
        val updated = transform(_state.value).let {
            it.copy(slideIntervalSec = it.slideIntervalSec.coerceIn(3, 600))
        }
        prefs.edit()
            .putString("displayMode", updated.displayMode.name)
            .putInt("slideIntervalSec", updated.slideIntervalSec)
            .putString("playOrder", updated.playOrder.name)
            .putBoolean("kenBurnsEnabled", updated.kenBurnsEnabled)
            .putBoolean("videoMuted", updated.videoMuted)
            .putBoolean("showClock", updated.showClock)
            .putBoolean("showCornerQr", updated.showCornerQr)
            .putString("orientationLock", updated.orientationLock.name)
            .putBoolean("autoStartOnBoot", updated.autoStartOnBoot)
            .apply()
        _state.value = updated
        return updated
    }

    fun updateFromJson(json: JSONObject): FrameSettingsData = update { cur ->
        cur.copy(
            displayMode = if (json.has("displayMode")) DisplayMode.fromString(json.optString("displayMode")) else cur.displayMode,
            slideIntervalSec = if (json.has("slideIntervalSec")) json.optInt("slideIntervalSec", cur.slideIntervalSec) else cur.slideIntervalSec,
            playOrder = if (json.has("playOrder")) PlayOrder.fromString(json.optString("playOrder")) else cur.playOrder,
            kenBurnsEnabled = if (json.has("kenBurnsEnabled")) json.optBoolean("kenBurnsEnabled", cur.kenBurnsEnabled) else cur.kenBurnsEnabled,
            videoMuted = if (json.has("videoMuted")) json.optBoolean("videoMuted", cur.videoMuted) else cur.videoMuted,
            showClock = if (json.has("showClock")) json.optBoolean("showClock", cur.showClock) else cur.showClock,
            showCornerQr = if (json.has("showCornerQr")) json.optBoolean("showCornerQr", cur.showCornerQr) else cur.showCornerQr,
            orientationLock = if (json.has("orientationLock")) OrientationLock.fromString(json.optString("orientationLock")) else cur.orientationLock,
            autoStartOnBoot = if (json.has("autoStartOnBoot")) json.optBoolean("autoStartOnBoot", cur.autoStartOnBoot) else cur.autoStartOnBoot
        )
    }
}
