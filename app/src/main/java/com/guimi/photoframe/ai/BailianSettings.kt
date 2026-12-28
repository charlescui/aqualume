package com.guimi.photoframe.ai

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class BailianConfigData(
    val apiKey: String = "",
    val baseUrl: String = BailianPayloadBuilder.DEFAULT_BASE_URL,
    val imageModel: String = BailianPayloadBuilder.DEFAULT_IMAGE_MODEL,
    val videoModel: String = BailianPayloadBuilder.DEFAULT_LIVING_VIDEO_MODEL,
    val morphModel: String = BailianPayloadBuilder.DEFAULT_MORPH_VIDEO_MODEL,
    val visionModel: String = BailianPayloadBuilder.DEFAULT_VISION_MODEL,
    val autoDailyScreensaverAi: Boolean = false,
    val autoDailyStyleId: String = "ROTATE",
    val lastDailyAiDate: String = "",
    val totalGeneratedCount: Int = 0
) {
    val isConfigured: Boolean
        get() = apiKey.trim().length >= 8

    fun maskedApiKey(): String {
        val k = apiKey.trim()
        if (k.isEmpty()) return ""
        if (k.length <= 10) return "••••" + k.takeLast(3)
        return "${k.take(6)}••••${k.takeLast(4)}"
    }

    /**
     * Safe JSON for LAN Web UI — NEVER exposes plaintext API Key.
     */
    fun toSafeJson(): JSONObject = JSONObject().apply {
        put("configured", isConfigured)
        put("apiKeyMasked", maskedApiKey())
        put("baseUrl", baseUrl)
        put("isCustomBaseUrl", baseUrl != BailianPayloadBuilder.DEFAULT_BASE_URL)
        put("imageModel", imageModel)
        put("videoModel", videoModel)
        put("morphModel", morphModel)
        put("visionModel", visionModel)
        put("autoDailyScreensaverAi", autoDailyScreensaverAi)
        put("autoDailyStyleId", autoDailyStyleId)
        put("lastDailyAiDate", lastDailyAiDate)
        put("totalGeneratedCount", totalGeneratedCount)
    }
}

class BailianSettings(context: Context) {

    companion object {
        private const val FLAGSHIP_TIER_VERSION = 2
    }

    private val prefs = context.applicationContext.getSharedPreferences("aqualume_bailian_ai", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<BailianConfigData> = _state.asStateFlow()

    val current: BailianConfigData get() = _state.value

    private fun load(): BailianConfigData {
        val tierVer = prefs.getInt("modelTierVersion", 1)
        val upgradeLegacyDefaults = tierVer < FLAGSHIP_TIER_VERSION

        val savedImg = prefs.getString("imageModel", BailianPayloadBuilder.DEFAULT_IMAGE_MODEL).orEmpty()
        val savedVid = prefs.getString("videoModel", BailianPayloadBuilder.DEFAULT_LIVING_VIDEO_MODEL).orEmpty()
        val savedMorph = prefs.getString("morphModel", BailianPayloadBuilder.DEFAULT_MORPH_VIDEO_MODEL).orEmpty()
        val savedVis = prefs.getString("visionModel", BailianPayloadBuilder.DEFAULT_VISION_MODEL).orEmpty()

        val imageModel = if (upgradeLegacyDefaults && savedImg in setOf("", "qwen-image-2.1-turbo", "qwen-image-2.1-pro", "qwen-image-2.0")) {
            BailianPayloadBuilder.DEFAULT_IMAGE_MODEL
        } else savedImg.ifBlank { BailianPayloadBuilder.DEFAULT_IMAGE_MODEL }

        val videoModel = if (upgradeLegacyDefaults && savedVid in setOf("", "wan2.6-i2v-flash", "wan2.2-i2v-flash", "wan2.7-i2v")) {
            BailianPayloadBuilder.DEFAULT_LIVING_VIDEO_MODEL
        } else savedVid.ifBlank { BailianPayloadBuilder.DEFAULT_LIVING_VIDEO_MODEL }

        val morphModel = if (upgradeLegacyDefaults && savedMorph in setOf("", "wan2.7-i2v", "wan2.6-i2v-flash")) {
            BailianPayloadBuilder.DEFAULT_MORPH_VIDEO_MODEL
        } else savedMorph.ifBlank { BailianPayloadBuilder.DEFAULT_MORPH_VIDEO_MODEL }

        val visionModel = if (upgradeLegacyDefaults && savedVis in setOf("", "qwen3.5-flash", "qwen3-vl-plus")) {
            BailianPayloadBuilder.DEFAULT_VISION_MODEL
        } else savedVis.ifBlank { BailianPayloadBuilder.DEFAULT_VISION_MODEL }

        if (upgradeLegacyDefaults) {
            prefs.edit()
                .putInt("modelTierVersion", FLAGSHIP_TIER_VERSION)
                .putString("imageModel", imageModel)
                .putString("videoModel", videoModel)
                .putString("morphModel", morphModel)
                .putString("visionModel", visionModel)
                .apply()
        }

        return BailianConfigData(
            apiKey = prefs.getString("apiKey", "").orEmpty(),
            baseUrl = BailianPayloadBuilder.normalizeBaseUrl(
                prefs.getString("baseUrl", BailianPayloadBuilder.DEFAULT_BASE_URL).orEmpty()
            ),
            imageModel = imageModel,
            videoModel = videoModel,
            morphModel = morphModel,
            visionModel = visionModel,
            autoDailyScreensaverAi = prefs.getBoolean("autoDailyScreensaverAi", false),
            autoDailyStyleId = prefs.getString("autoDailyStyleId", "ROTATE").orEmpty().ifBlank { "ROTATE" },
            lastDailyAiDate = prefs.getString("lastDailyAiDate", "").orEmpty(),
            totalGeneratedCount = prefs.getInt("totalGeneratedCount", 0)
        )
    }

    @Synchronized
    fun update(transform: (BailianConfigData) -> BailianConfigData): BailianConfigData {
        val next = transform(_state.value).let {
            it.copy(
                apiKey = it.apiKey.trim(),
                baseUrl = BailianPayloadBuilder.normalizeBaseUrl(it.baseUrl),
                imageModel = it.imageModel.trim().ifBlank { BailianPayloadBuilder.DEFAULT_IMAGE_MODEL },
                videoModel = it.videoModel.trim().ifBlank { BailianPayloadBuilder.DEFAULT_LIVING_VIDEO_MODEL },
                morphModel = it.morphModel.trim().ifBlank { BailianPayloadBuilder.DEFAULT_MORPH_VIDEO_MODEL },
                visionModel = it.visionModel.trim().ifBlank { BailianPayloadBuilder.DEFAULT_VISION_MODEL }
            )
        }
        prefs.edit()
            .putInt("modelTierVersion", FLAGSHIP_TIER_VERSION)
            .putString("apiKey", next.apiKey)
            .putString("baseUrl", next.baseUrl)
            .putString("imageModel", next.imageModel)
            .putString("videoModel", next.videoModel)
            .putString("morphModel", next.morphModel)
            .putString("visionModel", next.visionModel)
            .putBoolean("autoDailyScreensaverAi", next.autoDailyScreensaverAi)
            .putString("autoDailyStyleId", next.autoDailyStyleId)
            .putString("lastDailyAiDate", next.lastDailyAiDate)
            .putInt("totalGeneratedCount", next.totalGeneratedCount)
            .apply()
        _state.value = next
        return next
    }

    fun updateFromJson(json: JSONObject): BailianConfigData = update { cur ->
        val nextKey = when {
            json.optBoolean("clearApiKey", false) -> ""
            json.has("apiKey") -> {
                val raw = json.optString("apiKey", "").trim()
                if (raw.isNotEmpty() && !raw.contains("••••")) raw else cur.apiKey
            }
            else -> cur.apiKey
        }
        cur.copy(
            apiKey = nextKey,
            baseUrl = if (json.has("baseUrl")) json.optString("baseUrl", cur.baseUrl) else cur.baseUrl,
            imageModel = if (json.has("imageModel")) json.optString("imageModel", cur.imageModel) else cur.imageModel,
            videoModel = if (json.has("videoModel")) json.optString("videoModel", cur.videoModel) else cur.videoModel,
            morphModel = if (json.has("morphModel")) json.optString("morphModel", cur.morphModel) else cur.morphModel,
            visionModel = if (json.has("visionModel")) json.optString("visionModel", cur.visionModel) else cur.visionModel,
            autoDailyScreensaverAi = if (json.has("autoDailyScreensaverAi")) {
                json.optBoolean("autoDailyScreensaverAi", cur.autoDailyScreensaverAi)
            } else cur.autoDailyScreensaverAi,
            autoDailyStyleId = if (json.has("autoDailyStyleId")) {
                json.optString("autoDailyStyleId", cur.autoDailyStyleId)
            } else cur.autoDailyStyleId
        )
    }

    fun recordGenerated(dailyDate: String? = null) {
        update { cur ->
            cur.copy(
                lastDailyAiDate = dailyDate ?: cur.lastDailyAiDate,
                totalGeneratedCount = cur.totalGeneratedCount + 1
            )
        }
    }
}
