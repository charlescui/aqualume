package com.guimi.photoframe.data

import org.json.JSONObject

enum class MediaType { PHOTO, VIDEO }

enum class MediaOrientation { PORTRAIT, LANDSCAPE, SQUARE }

enum class DisplayMode(val label: String, val shortLabel: String) {
    SMART_ADAPTIVE("智能双图拼贴", "智能拼贴"),
    GALLERY_MAT("画廊卡纸装裱", "画廊卡纸"),
    POLAROID_STORY("拍立得时光卡", "拍立得"),
    BLUR_FIT("模糊氛围原图", "模糊原图"),
    FULL_CROP("全屏沉浸裁切", "全屏铺满");

    companion object {
        fun fromString(value: String?): DisplayMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SMART_ADAPTIVE
    }
}

enum class TransitionEffect(val label: String, val shortLabel: String) {
    FADE("柔和淡入淡出", "柔和淡入"),
    SLIDE("电影推镜滑动", "电影推镜"),
    ZOOM_FADE("微距缩放浮现", "微距浮现"),
    DEPTH_CARD("景深卡片叠进", "景深叠进"),
    RANDOM("随机灵动转场", "随机转场");

    companion object {
        fun fromString(value: String?): TransitionEffect =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: FADE
    }
}

enum class PlayOrder(val label: String) {
    NEWEST_FIRST("最新优先"),
    SHUFFLE("随机漫游"),
    FAVORITES_ONLY("精选收藏"),
    OLDEST_FIRST("时光顺序");

    companion object {
        fun fromString(value: String?): PlayOrder =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: NEWEST_FIRST
    }
}

enum class OrientationLock(val label: String, val shortLabel: String) {
    AUTO("自动横竖屏", "自动旋转"),
    LANDSCAPE("锁定横屏", "锁定横屏"),
    PORTRAIT("锁定竖屏", "锁定竖屏");

    companion object {
        fun fromString(value: String?): OrientationLock =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: AUTO
    }
}

data class MediaItem(
    val id: String,
    val fileName: String,
    val originalName: String,
    val mimeType: String,
    val mediaType: MediaType,
    val width: Int,
    val height: Int,
    val orientation: MediaOrientation,
    val durationMs: Long,
    val sizeBytes: Long,
    val addedAt: Long,
    val takenAt: Long = addedAt,
    val source: String = "web",
    val isFavorite: Boolean = false,
    val caption: String = "",
    val aiStyleName: String = "",
    val aiOriginId: String = ""
) {
    val isAiGenerated: Boolean
        get() = source.startsWith("aigc") || aiStyleName.isNotBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("fileName", fileName)
        put("originalName", originalName)
        put("mimeType", mimeType)
        put("mediaType", mediaType.name)
        put("width", width)
        put("height", height)
        put("orientation", orientation.name)
        put("durationMs", durationMs)
        put("sizeBytes", sizeBytes)
        put("addedAt", addedAt)
        put("takenAt", takenAt)
        put("source", source)
        put("isFavorite", isFavorite)
        put("caption", caption)
        put("aiStyleName", aiStyleName)
        put("aiOriginId", aiOriginId)
        put("isAiGenerated", isAiGenerated)
    }

    companion object {
        fun fromJson(obj: JSONObject): MediaItem {
            val added = obj.optLong("addedAt", System.currentTimeMillis())
            return MediaItem(
                id = obj.getString("id"),
                fileName = obj.getString("fileName"),
                originalName = obj.optString("originalName", obj.getString("fileName")),
                mimeType = obj.optString("mimeType", "image/jpeg"),
                mediaType = runCatching { MediaType.valueOf(obj.optString("mediaType", "PHOTO")) }
                    .getOrDefault(MediaType.PHOTO),
                width = obj.optInt("width", 0),
                height = obj.optInt("height", 0),
                orientation = runCatching { MediaOrientation.valueOf(obj.optString("orientation", "LANDSCAPE")) }
                    .getOrDefault(MediaOrientation.LANDSCAPE),
                durationMs = obj.optLong("durationMs", 0L),
                sizeBytes = obj.optLong("sizeBytes", 0L),
                addedAt = added,
                takenAt = obj.optLong("takenAt", added),
                source = obj.optString("source", "web"),
                isFavorite = obj.optBoolean("isFavorite", false),
                caption = obj.optString("caption", ""),
                aiStyleName = obj.optString("aiStyleName", ""),
                aiOriginId = obj.optString("aiOriginId", "")
            )
        }
    }
}

data class FrameSettingsData(
    val displayMode: DisplayMode = DisplayMode.SMART_ADAPTIVE,
    val transitionEffect: TransitionEffect = TransitionEffect.RANDOM,
    val slideIntervalSec: Int = 12,
    val playOrder: PlayOrder = PlayOrder.NEWEST_FIRST,
    val kenBurnsEnabled: Boolean = true,
    val videoMuted: Boolean = true,
    val showClock: Boolean = true,
    val showCaption: Boolean = true,
    val showCornerQr: Boolean = true,
    val orientationLock: OrientationLock = OrientationLock.AUTO,
    val nightModeEnabled: Boolean = true,
    val nightStartHour: Int = 23,
    val nightEndHour: Int = 7,
    val screenOffEnabled: Boolean = false,
    val screenOffStartMinute: Int = 23 * 60,
    val screenOffEndMinute: Int = 7 * 60,
    val screenOffDaysMask: Int = 0b1111111,
    val countdownOffAtMs: Long = 0L,
    val autoStartOnBoot: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("displayMode", displayMode.name)
        put("transitionEffect", transitionEffect.name)
        put("slideIntervalSec", slideIntervalSec)
        put("playOrder", playOrder.name)
        put("kenBurnsEnabled", kenBurnsEnabled)
        put("videoMuted", videoMuted)
        put("showClock", showClock)
        put("showCaption", showCaption)
        put("showCornerQr", showCornerQr)
        put("orientationLock", orientationLock.name)
        put("nightModeEnabled", nightModeEnabled)
        put("nightStartHour", nightStartHour)
        put("nightEndHour", nightEndHour)
        put("screenOffEnabled", screenOffEnabled)
        put("screenOffStartMinute", screenOffStartMinute)
        put("screenOffEndMinute", screenOffEndMinute)
        put("screenOffStartTime", com.guimi.photoframe.power.ScreenOffScheduleCalculator.formatMinuteOfDay(screenOffStartMinute))
        put("screenOffEndTime", com.guimi.photoframe.power.ScreenOffScheduleCalculator.formatMinuteOfDay(screenOffEndMinute))
        put("screenOffDaysMask", screenOffDaysMask)
        put("countdownOffAtMs", countdownOffAtMs)
        put("autoStartOnBoot", autoStartOnBoot)
    }
}

data class IncomingMediaEvent(
    val items: List<MediaItem>,
    val source: String
)

data class PlaybackState(
    val isPlaying: Boolean = true,
    val currentIds: List<String> = emptyList(),
    val layoutTag: String = "SINGLE",
    val isDualMode: Boolean = false,
    val isNightStandby: Boolean = false,
    val isScreenOff: Boolean = false,
    val screenOffReason: String = "",
    val tempWakeUntilMs: Long = 0L,
    val screenOrientation: String = "PORTRAIT"
)

sealed class RemoteCommand {
    data object Next : RemoteCommand()
    data object Previous : RemoteCommand()
    data object TogglePlayPause : RemoteCommand()
    data object ToggleNightStandby : RemoteCommand()
    data class ShowItem(val id: String) : RemoteCommand()
    data object ShowQrDialog : RemoteCommand()
    data class ScreenOffNow(val trigger: String = "manual") : RemoteCommand()
    data class WakeScreenNow(val trigger: String = "manual") : RemoteCommand()
    data class SetSleepCountdown(val minutes: Int) : RemoteCommand()
}
