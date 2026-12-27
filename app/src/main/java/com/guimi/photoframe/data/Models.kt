package com.guimi.photoframe.data

import org.json.JSONObject

enum class MediaType { PHOTO, VIDEO }

enum class MediaOrientation { PORTRAIT, LANDSCAPE, SQUARE }

enum class DisplayMode(val label: String) {
    SMART_ADAPTIVE("智能双图 + 模糊背景"),
    BLUR_FIT("模糊背景完整原图"),
    FULL_CROP("全屏铺满裁切");

    companion object {
        fun fromString(value: String?): DisplayMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SMART_ADAPTIVE
    }
}

enum class PlayOrder(val label: String) {
    NEWEST_FIRST("最新优先"),
    SHUFFLE("随机轮播"),
    OLDEST_FIRST("按时间顺序");

    companion object {
        fun fromString(value: String?): PlayOrder =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: NEWEST_FIRST
    }
}

enum class OrientationLock(val label: String) {
    AUTO("自动横竖屏"),
    LANDSCAPE("锁定横屏"),
    PORTRAIT("锁定竖屏");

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
    val source: String
) {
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
        put("source", source)
    }

    companion object {
        fun fromJson(obj: JSONObject): MediaItem = MediaItem(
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
            addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
            source = obj.optString("source", "web")
        )
    }
}

data class FrameSettingsData(
    val displayMode: DisplayMode = DisplayMode.SMART_ADAPTIVE,
    val slideIntervalSec: Int = 12,
    val playOrder: PlayOrder = PlayOrder.NEWEST_FIRST,
    val kenBurnsEnabled: Boolean = true,
    val videoMuted: Boolean = true,
    val showClock: Boolean = true,
    val showCornerQr: Boolean = true,
    val orientationLock: OrientationLock = OrientationLock.AUTO,
    val autoStartOnBoot: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("displayMode", displayMode.name)
        put("slideIntervalSec", slideIntervalSec)
        put("playOrder", playOrder.name)
        put("kenBurnsEnabled", kenBurnsEnabled)
        put("videoMuted", videoMuted)
        put("showClock", showClock)
        put("showCornerQr", showCornerQr)
        put("orientationLock", orientationLock.name)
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
    val isDualMode: Boolean = false,
    val screenOrientation: String = "PORTRAIT"
)

sealed class RemoteCommand {
    data object Next : RemoteCommand()
    data object Previous : RemoteCommand()
    data object TogglePlayPause : RemoteCommand()
    data class ShowItem(val id: String) : RemoteCommand()
    data object ShowQrDialog : RemoteCommand()
}
