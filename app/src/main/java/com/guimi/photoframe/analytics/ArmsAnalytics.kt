package com.guimi.photoframe.analytics

import android.content.Context
import android.os.Build
import android.util.Log
import com.alibabacloud.rum.AlibabaCloudRum
import com.guimi.photoframe.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Unified Aliyun ARMS Real User Monitoring (RUM) telemetry facade for AquaLume.
 *
 * Connected to ARMS RUM Android App:
 *  - App Name:   AquaLume水漾时光
 *  - Region:     cn-hangzhou
 *  - ServiceId:  amxq3q0380@534b06b7a008407
 *  - Endpoint:   https://amxq3q0380-default-cn.rum.aliyuncs.com
 *
 * Every event carries a stable per-device `device_id` (`aql_<12hex>`) and binds it to
 * both `withDeviceID(deviceId)` and `setUserName(deviceId)` so installs can be segmented
 * cleanly per device in ARMS RUM & SLS analytics.
 */
object ArmsAnalytics {

    private const val TAG = "ArmsAnalytics"
    const val ARMS_SERVICE_ID = "amxq3q0380@534b06b7a008407"
    const val ARMS_ENDPOINT = "https://amxq3q0380-default-cn.rum.aliyuncs.com"
    const val CHANNEL_ID = "github_release"

    private val initialized = AtomicBoolean(false)

    @Volatile
    private var deviceId: String = "aql_unknown"

    @Volatile
    private var deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    fun init(
        context: Context,
        photoCount: Int,
        videoCount: Int,
        aiArtCount: Int,
        displayMode: String,
        isScreensaverDefault: Boolean,
        screensaverTimeoutMin: Int,
        bailianConfigured: Boolean
    ) {
        if (!initialized.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        val firstLaunch = DeviceIdentity.isFirstLaunch(appCtx)
        deviceId = DeviceIdentity.getOrCreateDeviceId(appCtx)
        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

        runCatching {
            AlibabaCloudRum.setDebuggable(BuildConfig.DEBUG)
            AlibabaCloudRum.withServiceId(ARMS_SERVICE_ID)
                .withEndpoint(ARMS_ENDPOINT)
                .withEnvironment(if (BuildConfig.DEBUG) AlibabaCloudRum.Env.DAILY else AlibabaCloudRum.Env.PROD)
                .withAppVersion(BuildConfig.VERSION_NAME)
                .withDeviceID(deviceId)
                .withChannelID(CHANNEL_ID)
                .start(appCtx)

            // Bind deterministic device ID as user identity so ARMS RUM user panels group by installed device
            AlibabaCloudRum.setUserName(deviceId)

            val profile = LinkedHashMap<String, Any>(DeviceIdentity.buildDeviceProfile(appCtx)).apply {
                put("app_version", BuildConfig.VERSION_NAME)
                put("version_code", BuildConfig.VERSION_CODE)
                put("channel", CHANNEL_ID)
                put("photo_count", photoCount)
                put("video_count", videoCount)
                put("ai_art_count", aiArtCount)
                put("display_mode", displayMode)
                put("screensaver_default", isScreensaverDefault)
                put("screensaver_timeout_min", screensaverTimeoutMin)
                put("bailian_configured", bailianConfigured)
            }
            AlibabaCloudRum.setUserExtraInfo(profile)
            AlibabaCloudRum.setExtraInfo(
                mapOf(
                    "device_id" to deviceId,
                    "device_label" to deviceModel,
                    "app_version" to BuildConfig.VERSION_NAME
                )
            )

            trackEvent(
                name = "app_launch",
                group = "lifecycle",
                attributes = mapOf(
                    "first_launch" to firstLaunch,
                    "photo_count" to photoCount,
                    "video_count" to videoCount,
                    "ai_art_count" to aiArtCount,
                    "display_mode" to displayMode,
                    "screensaver_default" to isScreensaverDefault,
                    "bailian_configured" to bailianConfigured
                )
            )
            setMetric("album_total_items", (photoCount + videoCount).toLong(), "items")
            Log.i(TAG, "ARMS RUM started: pid=$ARMS_SERVICE_ID deviceId=$deviceId model=$deviceModel")
        }.onFailure { err ->
            Log.w(TAG, "ARMS RUM init skipped/failed: ${err.message}")
        }
    }

    fun getDeviceId(): String = deviceId

    fun refreshUserProfile(
        photoCount: Int,
        videoCount: Int,
        aiArtCount: Int,
        displayMode: String,
        isScreensaverDefault: Boolean,
        screensaverTimeoutMin: Int,
        bailianConfigured: Boolean
    ) {
        if (!initialized.get()) return
        runCatching {
            AlibabaCloudRum.addUserExtraInfo(
                mapOf(
                    "photo_count" to photoCount,
                    "video_count" to videoCount,
                    "ai_art_count" to aiArtCount,
                    "display_mode" to displayMode,
                    "screensaver_default" to isScreensaverDefault,
                    "screensaver_timeout_min" to screensaverTimeoutMin,
                    "bailian_configured" to bailianConfigured
                )
            )
            setMetric("album_total_items", (photoCount + videoCount).toLong(), "items")
        }
    }

    fun trackScreenSession(
        mode: String,
        action: String,
        orientation: String,
        durationSec: Long = 0L
    ) {
        trackEvent(
            name = "screen_$action",
            group = "lifecycle",
            value = if (durationSec > 0L) durationSec.toDouble() else null,
            attributes = mapOf(
                "screen_mode" to mode,
                "orientation" to orientation,
                "duration_sec" to durationSec
            )
        )
    }

    fun trackServiceStarted(hasWifiIp: Boolean, screensaverReinforced: Boolean) {
        trackEvent(
            name = "service_started",
            group = "lifecycle",
            attributes = mapOf(
                "has_wifi_ip" to hasWifiIp,
                "screensaver_reinforced" to screensaverReinforced
            )
        )
    }

    fun trackMediaUpload(source: String, count: Int, totalBytes: Long, hasVideo: Boolean) {
        trackEvent(
            name = "media_upload",
            group = "transfer",
            value = count.toDouble(),
            attributes = mapOf(
                "source" to source,
                "count" to count,
                "total_kb" to (totalBytes / 1024L),
                "has_video" to hasVideo
            )
        )
    }

    fun trackMediaDownload(mode: String, count: Int, totalBytes: Long) {
        trackEvent(
            name = "media_download",
            group = "transfer",
            value = count.toDouble(),
            attributes = mapOf(
                "download_mode" to mode,
                "count" to count,
                "total_kb" to (totalBytes / 1024L)
            )
        )
    }

    fun trackMediaDelete(mode: String, count: Int) {
        trackEvent(
            name = "media_delete",
            group = "transfer",
            value = count.toDouble(),
            attributes = mapOf("delete_mode" to mode, "count" to count)
        )
    }

    fun trackShortcutDownload(variant: String) {
        trackEvent(
            name = "shortcut_download",
            group = "transfer",
            attributes = mapOf("variant" to variant)
        )
    }

    fun trackWebPortalVisit(userAgent: String?) {
        val ua = userAgent.orEmpty()
        val platform = when {
            ua.contains("iPhone", ignoreCase = true) || ua.contains("iPad", ignoreCase = true) -> "iOS"
            ua.contains("Android", ignoreCase = true) -> "Android"
            ua.contains("Macintosh", ignoreCase = true) -> "macOS"
            ua.contains("Windows", ignoreCase = true) -> "Windows"
            else -> "Other"
        }
        trackEvent(
            name = "web_portal_visit",
            group = "transfer",
            attributes = mapOf("client_platform" to platform)
        )
    }

    fun trackGallerySettingChange(settingKey: String, settingValue: String, trigger: String) {
        trackEvent(
            name = "setting_change",
            group = "gallery",
            attributes = mapOf(
                "setting_key" to settingKey,
                "setting_value" to settingValue,
                "trigger" to trigger
            )
        )
    }

    fun trackFavoriteToggle(isFavorite: Boolean, mediaType: String, isAiArt: Boolean, trigger: String) {
        trackEvent(
            name = "media_favorite",
            group = "gallery",
            attributes = mapOf(
                "is_favorite" to isFavorite,
                "media_type" to mediaType,
                "is_ai_art" to isAiArt,
                "trigger" to trigger
            )
        )
    }

    fun trackGestureSwipe(direction: String, isDreamMode: Boolean) {
        trackEvent(
            name = "gesture_swipe",
            group = "gallery",
            attributes = mapOf(
                "direction" to direction,
                "is_dream_mode" to isDreamMode
            )
        )
    }

    fun trackOrientationRotated(orientation: String, isDreamMode: Boolean) {
        trackEvent(
            name = "screen_rotated",
            group = "gallery",
            attributes = mapOf(
                "orientation" to orientation,
                "is_dream_mode" to isDreamMode
            )
        )
    }

    fun trackNightStandbyToggle(entered: Boolean, trigger: String) {
        trackEvent(
            name = "night_standby",
            group = "gallery",
            attributes = mapOf("entered" to entered, "trigger" to trigger)
        )
    }

    fun trackScreenOffScheduleUpdated(
        enabled: Boolean,
        startTime: String,
        endTime: String,
        daysMask: Int,
        countdownMin: Int,
        trigger: String
    ) {
        trackEvent(
            name = "screen_off_schedule",
            group = "gallery",
            attributes = mapOf(
                "enabled" to enabled,
                "start_time" to startTime,
                "end_time" to endTime,
                "days_mask" to daysMask,
                "countdown_min" to countdownMin,
                "trigger" to trigger
            )
        )
    }

    fun trackScreenOffState(entered: Boolean, trigger: String, tier: String) {
        trackEvent(
            name = if (entered) "screen_off_entered" else "screen_off_woken",
            group = "gallery",
            attributes = mapOf(
                "entered" to entered,
                "trigger" to trigger,
                "power_tier" to tier
            )
        )
    }

    fun trackScreensaverConfigChange(enabled: Boolean, timeoutMinutes: Int, trigger: String) {
        trackEvent(
            name = "screensaver_config",
            group = "gallery",
            attributes = mapOf(
                "enabled" to enabled,
                "timeout_min" to timeoutMinutes,
                "trigger" to trigger
            )
        )
    }

    fun trackBailianConfigSaved(hasCustomEndpoint: Boolean, verified: Boolean, autoDailyEnabled: Boolean) {
        trackEvent(
            name = "bailian_config_saved",
            group = "aigc",
            attributes = mapOf(
                "has_custom_endpoint" to hasCustomEndpoint,
                "verified" to verified,
                "auto_daily_enabled" to autoDailyEnabled
            )
        )
    }

    fun trackAigcStart(feature: String, styleId: String, model: String, trigger: String) {
        trackEvent(
            name = "aigc_generate_start",
            group = "aigc",
            attributes = mapOf(
                "feature" to feature,
                "style_id" to styleId,
                "model" to model,
                "trigger" to trigger
            )
        )
    }

    fun trackAigcSuccess(feature: String, styleId: String, model: String, durationMs: Long, trigger: String) {
        trackEvent(
            name = "aigc_generate_success",
            group = "aigc",
            value = durationMs.toDouble(),
            attributes = mapOf(
                "feature" to feature,
                "style_id" to styleId,
                "model" to model,
                "duration_ms" to durationMs,
                "trigger" to trigger
            )
        )
        setMetric("aigc_latency_ms", durationMs, feature)
    }

    fun trackAigcFailure(feature: String, styleId: String, model: String, errorCode: String, durationMs: Long) {
        trackEvent(
            name = "aigc_generate_fail",
            group = "aigc",
            value = durationMs.toDouble(),
            attributes = mapOf(
                "feature" to feature,
                "style_id" to styleId,
                "model" to model,
                "error_code" to errorCode.take(80),
                "duration_ms" to durationMs
            )
        )
    }

    fun trackException(throwable: Throwable) {
        if (!initialized.get()) return
        runCatching { AlibabaCloudRum.setCustomException(throwable) }
    }

    fun trackEvent(
        name: String,
        group: String,
        value: Double? = null,
        attributes: Map<String, Any> = emptyMap()
    ) {
        if (!initialized.get()) return
        runCatching {
            val enriched = LinkedHashMap<String, Any>(attributes.size + 3).apply {
                put("device_id", deviceId)
                put("device_label", deviceModel)
                put("app_version", BuildConfig.VERSION_NAME)
                putAll(attributes)
            }
            if (value != null) {
                AlibabaCloudRum.setCustomEvent(name, group, value, enriched)
            } else {
                AlibabaCloudRum.setCustomEvent(name, group, enriched)
            }
        }.onFailure { err ->
            Log.d(TAG, "Event $name dropped: ${err.message}")
        }
    }

    fun setMetric(name: String, value: Long, param: String = "") {
        if (!initialized.get()) return
        runCatching {
            if (param.isNotBlank()) {
                AlibabaCloudRum.setCustomMetric(name, value, param)
            } else {
                AlibabaCloudRum.setCustomMetric(name, value)
            }
        }
    }
}
