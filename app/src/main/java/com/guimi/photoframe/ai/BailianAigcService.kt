package com.guimi.photoframe.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Base64
import android.util.Log
import com.guimi.photoframe.analytics.ArmsAnalytics
import com.guimi.photoframe.data.MediaItem
import com.guimi.photoframe.data.MediaRepository
import com.guimi.photoframe.data.MediaType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

data class AigcJob(
    val jobId: String,
    val feature: String,           // "art_restyle" | "living_photo" | "reality_to_art" | "dual_morph" | "poetic_caption"
    val title: String,
    val sourceItemId: String,
    val secondItemId: String = "",
    val styleId: String = "",
    val styleName: String = "",
    val status: String = "RUNNING", // "RUNNING" | "SUCCEEDED" | "FAILED"
    val progressPct: Int = 10,
    val stageText: String = "准备素材...",
    val resultItemId: String = "",
    val resultCaption: String = "",
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("jobId", jobId)
        put("feature", feature)
        put("title", title)
        put("sourceItemId", sourceItemId)
        put("secondItemId", secondItemId)
        put("styleId", styleId)
        put("styleName", styleName)
        put("status", status)
        put("progressPct", progressPct)
        put("stageText", stageText)
        put("resultItemId", resultItemId)
        put("resultCaption", resultCaption)
        put("errorMessage", errorMessage)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
    }
}

/**
 * Full-stack Aliyun Bailian Model Studio Flagship AIGC Engine for AquaLume:
 *  1. Art Restyle (`qwen-image-3.0-pro`): 2K synchronous I2I museum-grade stylization with deep thinking
 *  2. Living Photo (`wan3.0-video-prime` / `happywan-prime`): 1080P 30fps gentle moving wall-art video
 *  3. Reality-to-Art Morph (`qwen-image-3.0-pro` + `wan3.0-video-prime` first_frame + last_frame): 1080P photo→painting morph!
 *  4. Dual-Photo Time Morph (`wan3.0-video-prime` first_frame + last_frame): smoothly connect any 2 memories in 1080P
 *  5. Poetic Gallery Caption (`qwen4-max`): flagship multimodal vision literary Chinese captioning
 *  6. Autonomous Daily Screensaver Curation: optional max-1/day automatic artistic refresh
 */
class BailianAigcService(
    private val context: Context,
    private val settings: BailianSettings,
    private val repository: MediaRepository
) {

    companion object {
        private const val TAG = "BailianAigcService"
        private const val MAX_INPUT_SIDE = 1440
        private const val MAX_JOBS_HISTORY = 12
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = CopyOnWriteArrayList<AigcJob>()
    private val _activeJob = MutableStateFlow<AigcJob?>(null)
    val activeJob: StateFlow<AigcJob?> = _activeJob.asStateFlow()
    private val dailyJobRunning = AtomicBoolean(false)

    fun listJobsJson(): JSONArray = JSONArray().apply {
        jobs.take(MAX_JOBS_HISTORY).forEach { put(it.toJson()) }
    }

    fun getJob(jobId: String): AigcJob? = jobs.firstOrNull { it.jobId == jobId }

    /**
     * Quick connectivity & credential check against Bailian `/compatible-mode/v1/models`.
     */
    fun verifyConnection(apiKey: String, baseUrl: String): Pair<Boolean, String> {
        val key = apiKey.trim()
        if (key.length < 8) return false to "请输入有效的阿里云百炼 API Key（以 sk- 开头）"
        val urlStr = BailianPayloadBuilder.buildModelsListUrl(baseUrl)
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Authorization", "Bearer $key")
            }
            val code = conn.responseCode
            val body = readHttpStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            conn.disconnect()
            when {
                code in 200..299 -> true to "连接成功，百炼大模型已就绪"
                code == 401 || code == 403 -> false to "API Key 无效或无权限，请检查是否复制完整"
                else -> {
                    val msg = runCatching {
                        JSONObject(body).optJSONObject("error")?.optString("message")
                            ?: JSONObject(body).optString("message")
                    }.getOrNull().orEmpty()
                    false to (if (msg.isNotBlank()) "验证失败 ($code)：$msg" else "服务返回状态 $code，请检查接入地址与地域")
                }
            }
        } catch (e: Exception) {
            false to "网络连接失败：${e.message ?: "请检查闺蜜机是否能访问外网"}"
        }
    }

    /**
     * Starts an Art Restyle job (`qwen-image-2.1-turbo` / `2.1-pro` / `3.0`).
     */
    fun startArtRestyleJob(
        sourceItemId: String,
        styleId: String,
        customWish: String = "",
        trigger: String = "web_studio"
    ): Pair<AigcJob?, String?> {
        val cfg = settings.current
        if (!cfg.isConfigured) return null to "请先在「AI 画境」中配置阿里云百炼 API Key"
        val pair = repository.getMediaFileById(sourceItemId) ?: return null to "未找到选中的照片"
        val (srcItem, srcFile) = pair
        if (srcItem.mediaType != MediaType.PHOTO) return null to "艺术重绘仅支持照片"

        val style = AigcStyleCatalog.findArtStyle(styleId)
        val job = registerJob(
            AigcJob(
                jobId = newJobId(),
                feature = "art_restyle",
                title = style.name,
                sourceItemId = sourceItemId,
                styleId = style.id,
                styleName = style.name,
                progressPct = 15,
                stageText = "正在读取照片并准备画布..."
            )
        )

        scope.launch {
            val startedAt = System.currentTimeMillis()
            ArmsAnalytics.trackAigcStart("art_restyle", style.id, cfg.imageModel, trigger)
            try {
                val (dataUri, outSize) = encodePhotoToDataUri(srcFile)
                updateJob(job.jobId, 38, "百炼画师正在创作「${style.name}」...")

                val prompt = AigcStyleCatalog.buildArtPrompt(style, customWish)
                val req = BailianPayloadBuilder.buildImageEditRequest(cfg.imageModel, prompt, dataUri, outSize)
                val respText = httpPostJson(
                    urlStr = BailianPayloadBuilder.buildImageEditUrl(cfg.baseUrl),
                    apiKey = cfg.apiKey,
                    body = req.toString(),
                    readTimeoutMs = 240_000
                )
                val parsed = BailianPayloadBuilder.parseImageEditResponse(respText)
                if (parsed.errorMessage != null) {
                    throw IllegalStateException(parsed.errorMessage)
                }

                updateJob(job.jobId, 82, "画作已完成，正在高清下载并装裱上墙...")
                val imgBytes = when {
                    parsed.imageUrl != null -> httpDownloadBytes(parsed.imageUrl)
                    parsed.base64Data != null -> Base64.decode(parsed.base64Data, Base64.DEFAULT)
                    else -> throw IllegalStateException("未收到生成图像")
                }

                // Compose a subtle caption preserving original or annotating style
                val autoCap = srcItem.caption.ifBlank { "${style.name} · 水漾画境" }
                val saved = repository.saveUploadedBytes(
                    bytes = imgBytes,
                    originalName = "AquaLume_${style.name}_${srcItem.id.take(6)}.png",
                    declaredMime = "image/png",
                    source = "aigc_art",
                    caption = autoCap,
                    emitEvent = true,
                    aiStyleName = style.name,
                    aiOriginId = srcItem.id
                ) ?: throw IllegalStateException("保存生成的艺术画作失败")

                settings.recordGenerated()
                val elapsed = System.currentTimeMillis() - startedAt
                ArmsAnalytics.trackAigcSuccess("art_restyle", style.id, cfg.imageModel, elapsed, trigger)
                finishJobSuccess(job.jobId, saved.id, autoCap, "创作完成，已自动展映到客厅大屏")
            } catch (e: Exception) {
                Log.w(TAG, "Art restyle failed: ${e.message}")
                val elapsed = System.currentTimeMillis() - startedAt
                ArmsAnalytics.trackAigcFailure("art_restyle", style.id, cfg.imageModel, e.message ?: "error", elapsed)
                finishJobError(job.jobId, friendlyError(e.message))
            }
        }
        return job to null
    }

    /**
     * Starts a Living Photo job (`wan2.6-i2v-flash` or `wan2.7-i2v` first_frame) turning a
     * static photo into a subtle 5-second moving artwork for the 4K screensaver.
     */
    fun startLivingPhotoJob(
        sourceItemId: String,
        moodId: String,
        customWish: String = "",
        trigger: String = "web_studio"
    ): Pair<AigcJob?, String?> {
        val cfg = settings.current
        if (!cfg.isConfigured) return null to "请先在「AI 画境」中配置阿里云百炼 API Key"
        val pair = repository.getMediaFileById(sourceItemId) ?: return null to "未找到选中的照片"
        val (srcItem, srcFile) = pair
        if (srcItem.mediaType != MediaType.PHOTO) return null to "魔法微动仅支持静态照片"

        val mood = AigcStyleCatalog.findMotionMood(moodId)
        val job = registerJob(
            AigcJob(
                jobId = newJobId(),
                feature = "living_photo",
                title = "魔法微动 · ${mood.name}",
                sourceItemId = sourceItemId,
                styleId = mood.id,
                styleName = "魔法微动",
                progressPct = 10,
                stageText = "正在编码照片并提交万相视频任务..."
            )
        )

        scope.launch {
            val startedAt = System.currentTimeMillis()
            ArmsAnalytics.trackAigcStart("living_photo", mood.id, cfg.videoModel, trigger)
            try {
                val (dataUri, _) = encodePhotoToDataUri(srcFile)
                val prompt = if (customWish.isBlank()) mood.prompt else "${mood.prompt} 补充画面微动要求：${customWish.trim()}。"
                val req = BailianPayloadBuilder.buildLivingPhotoRequest(
                    model = cfg.videoModel,
                    prompt = prompt,
                    imageDataUri = dataUri,
                    durationSec = 5,
                    resolution = BailianPayloadBuilder.DEFAULT_VIDEO_RESOLUTION
                )
                val submitResp = httpPostJson(
                    urlStr = BailianPayloadBuilder.buildVideoSynthesisUrl(cfg.baseUrl),
                    apiKey = cfg.apiKey,
                    body = req.toString(),
                    extraHeaders = mapOf("X-DashScope-Async" to "enable"),
                    readTimeoutMs = 60_000
                )
                val submitParsed = BailianPayloadBuilder.parseAsyncTaskResponse(submitResp)
                val taskId = submitParsed.taskId ?: throw IllegalStateException(submitParsed.errorMessage ?: "视频任务提交失败")

                val videoUrl = pollVideoTask(job.jobId, cfg, taskId, basePct = 22, maxPct = 86, label = "万相 3.0 正在渲染 1080P 动态壁画")
                updateJob(job.jobId, 90, "动态壁画已生成，正在下载并投映大屏...")
                val mp4Bytes = httpDownloadBytes(videoUrl)
                val cap = srcItem.caption.ifBlank { "${mood.name} · 动态画境" }
                val saved = repository.saveUploadedBytes(
                    bytes = mp4Bytes,
                    originalName = "AquaLume_Living_${srcItem.id.take(6)}.mp4",
                    declaredMime = "video/mp4",
                    source = "aigc_video",
                    caption = cap,
                    emitEvent = true,
                    aiStyleName = "魔法微动",
                    aiOriginId = srcItem.id
                ) ?: throw IllegalStateException("保存动态视频失败")

                settings.recordGenerated()
                val elapsed = System.currentTimeMillis() - startedAt
                ArmsAnalytics.trackAigcSuccess("living_photo", mood.id, cfg.videoModel, elapsed, trigger)
                finishJobSuccess(job.jobId, saved.id, cap, "魔法微动已就绪，已自动展映到客厅大屏")
            } catch (e: Exception) {
                Log.w(TAG, "Living photo failed: ${e.message}")
                val elapsed = System.currentTimeMillis() - startedAt
                ArmsAnalytics.trackAigcFailure("living_photo", mood.id, cfg.videoModel, e.message ?: "error", elapsed)
                finishJobError(job.jobId, friendlyError(e.message))
            }
        }
        return job to null
    }

    /**
     * Starts a flagship "Reality-to-Art Morph" job:
     *   Stage 1: Generates an art-stylized version via `qwen-image-2.1-turbo`
     *   Stage 2: Uses Tongyi Wanxiang 2.7 (`wan2.7-i2v`) First-Frame (original) + Last-Frame (AI painting)
     *            to synthesize a breathtaking 5-second video where reality dissolves into fine art!
     */
    fun startRealityToArtMorphJob(
        sourceItemId: String,
        styleId: String,
        customWish: String = "",
        trigger: String = "web_studio"
    ): Pair<AigcJob?, String?> {
        val cfg = settings.current
        if (!cfg.isConfigured) return null to "请先在「AI 画境」中配置阿里云百炼 API Key"
        val pair = repository.getMediaFileById(sourceItemId) ?: return null to "未找到选中的照片"
        val (srcItem, srcFile) = pair
        if (srcItem.mediaType != MediaType.PHOTO) return null to "现实入画仅支持静态照片"

        val style = AigcStyleCatalog.findArtStyle(styleId)
        val job = registerJob(
            AigcJob(
                jobId = newJobId(),
                feature = "reality_to_art",
                title = "现实入画 · ${style.name}",
                sourceItemId = sourceItemId,
                styleId = style.id,
                styleName = "现实入画",
                progressPct = 8,
                stageText = "第 1/2 步：百炼画师正在绘制尾帧艺术画..."
            )
        )

        scope.launch {
            val startedAt = System.currentTimeMillis()
            ArmsAnalytics.trackAigcStart("reality_to_art", style.id, cfg.morphModel, trigger)
            try {
                val (firstFrameUri, outSize) = encodePhotoToDataUri(srcFile)

                // Stage 1: Generate last-frame artwork
                val artPrompt = AigcStyleCatalog.buildArtPrompt(style, customWish)
                val artReq = BailianPayloadBuilder.buildImageEditRequest(cfg.imageModel, artPrompt, firstFrameUri, outSize)
                val artResp = httpPostJson(
                    urlStr = BailianPayloadBuilder.buildImageEditUrl(cfg.baseUrl),
                    apiKey = cfg.apiKey,
                    body = artReq.toString(),
                    readTimeoutMs = 240_000
                )
                val artParsed = BailianPayloadBuilder.parseImageEditResponse(artResp)
                if (artParsed.errorMessage != null) throw IllegalStateException(artParsed.errorMessage)

                val artBytes = when {
                    artParsed.imageUrl != null -> httpDownloadBytes(artParsed.imageUrl)
                    artParsed.base64Data != null -> Base64.decode(artParsed.base64Data, Base64.DEFAULT)
                    else -> throw IllegalStateException("尾帧艺术画生成为空")
                }

                // Save the intermediate artwork quietly into album too so user gets BOTH the painting AND the morph video!
                val tempArtFile = File.createTempFile("aigc_art_end_", ".png", context.cacheDir)
                val lastFrameUri = try {
                    tempArtFile.writeBytes(artBytes)
                    encodePhotoToDataUri(tempArtFile).first
                } finally {
                    tempArtFile.delete()
                }
                repository.saveUploadedBytes(
                    bytes = artBytes,
                    originalName = "AquaLume_${style.name}_${srcItem.id.take(6)}.png",
                    declaredMime = "image/png",
                    source = "aigc_art",
                    caption = srcItem.caption.ifBlank { "${style.name} · 水漾画境" },
                    emitEvent = false,
                    aiStyleName = style.name,
                    aiOriginId = srcItem.id
                )

                // Stage 2: Submit Wanxiang 3.0 Prime First+Last Frame Video Synthesis (1080P)
                updateJob(job.jobId, 34, "第 2/2 步：万相 3.0 正在合成 1080P 首尾帧入画短片...")
                val morphPrompt = if (customWish.isBlank()) {
                    AigcStyleCatalog.REALITY_TO_ART_MORPH_PROMPT
                } else {
                    "${AigcStyleCatalog.REALITY_TO_ART_MORPH_PROMPT} 特别画面氛围：${customWish.trim()}。"
                }
                val videoReq = BailianPayloadBuilder.buildFirstLastFrameMorphRequest(
                    model = cfg.morphModel,
                    prompt = morphPrompt,
                    firstFrameDataUri = firstFrameUri,
                    lastFrameDataUri = lastFrameUri,
                    durationSec = 5,
                    resolution = BailianPayloadBuilder.DEFAULT_VIDEO_RESOLUTION
                )
                val submitResp = httpPostJson(
                    urlStr = BailianPayloadBuilder.buildVideoSynthesisUrl(cfg.baseUrl),
                    apiKey = cfg.apiKey,
                    body = videoReq.toString(),
                    extraHeaders = mapOf("X-DashScope-Async" to "enable"),
                    readTimeoutMs = 60_000
                )
                val submitParsed = BailianPayloadBuilder.parseAsyncTaskResponse(submitResp)
                val taskId = submitParsed.taskId ?: throw IllegalStateException(submitParsed.errorMessage ?: "首尾帧视频任务提交失败")

                val videoUrl = pollVideoTask(job.jobId, cfg, taskId, basePct = 40, maxPct = 88, label = "万相 3.0 正在渲染 1080P 入画魔法")
                updateJob(job.jobId, 92, "入画短片已完成，正在保存并投映大屏...")
                val mp4Bytes = httpDownloadBytes(videoUrl)
                val cap = srcItem.caption.ifBlank { "现实入画 · ${style.name}" }
                val savedVideo = repository.saveUploadedBytes(
                    bytes = mp4Bytes,
                    originalName = "AquaLume_Morph_${style.name}_${srcItem.id.take(6)}.mp4",
                    declaredMime = "video/mp4",
                    source = "aigc_morph",
                    caption = cap,
                    emitEvent = true,
                    aiStyleName = "现实入画",
                    aiOriginId = srcItem.id
                ) ?: throw IllegalStateException("保存入画短片失败")

                settings.recordGenerated()
                val elapsed = System.currentTimeMillis() - startedAt
                ArmsAnalytics.trackAigcSuccess("reality_to_art", style.id, cfg.morphModel, elapsed, trigger)
                finishJobSuccess(job.jobId, savedVideo.id, cap, "现实入画短片已生成（同步保留高清艺术画），已上墙展映")
            } catch (e: Exception) {
                Log.w(TAG, "Reality-to-art morph failed: ${e.message}")
                val elapsed = System.currentTimeMillis() - startedAt
                ArmsAnalytics.trackAigcFailure("reality_to_art", style.id, cfg.morphModel, e.message ?: "error", elapsed)
                finishJobError(job.jobId, friendlyError(e.message))
            }
        }
        return job to null
    }

    /**
     * Starts a Dual-Photo First+Last Frame Time Morph job (`wan2.7-i2v`) connecting any 2 album photos.
     */
    fun startDualPhotoMorphJob(
        firstItemId: String,
        secondItemId: String,
        customWish: String = "",
        trigger: String = "web_studio"
    ): Pair<AigcJob?, String?> {
        val cfg = settings.current
        if (!cfg.isConfigured) return null to "请先在「AI 画境」中配置阿里云百炼 API Key"
        val p1 = repository.getMediaFileById(firstItemId) ?: return null to "未找到首帧照片"
        val p2 = repository.getMediaFileById(secondItemId) ?: return null to "未找到尾帧照片"
        if (p1.first.mediaType != MediaType.PHOTO || p2.first.mediaType != MediaType.PHOTO) {
            return null to "时光穿梭仅支持两张静态照片"
        }

        val job = registerJob(
            AigcJob(
                jobId = newJobId(),
                feature = "dual_morph",
                title = "时光穿梭 · 首尾帧成片",
                sourceItemId = firstItemId,
                secondItemId = secondItemId,
                styleId = "dual_morph",
                styleName = "时光穿梭",
                progressPct = 10,
                stageText = "正在编码首尾帧并提交万相 3.0 旗舰任务..."
            )
        )

        scope.launch {
            val startedAt = System.currentTimeMillis()
            ArmsAnalytics.trackAigcStart("dual_morph", "dual_morph", cfg.morphModel, trigger)
            try {
                val (uri1, _) = encodePhotoToDataUri(p1.second)
                val (uri2, _) = encodePhotoToDataUri(p2.second)
                val prompt = if (customWish.isBlank()) {
                    AigcStyleCatalog.DUAL_PHOTO_MORPH_PROMPT
                } else {
                    "${AigcStyleCatalog.DUAL_PHOTO_MORPH_PROMPT} 特别画面过渡：${customWish.trim()}。"
                }
                val req = BailianPayloadBuilder.buildFirstLastFrameMorphRequest(
                    model = cfg.morphModel,
                    prompt = prompt,
                    firstFrameDataUri = uri1,
                    lastFrameDataUri = uri2,
                    durationSec = 5,
                    resolution = BailianPayloadBuilder.DEFAULT_VIDEO_RESOLUTION
                )
                val submitResp = httpPostJson(
                    urlStr = BailianPayloadBuilder.buildVideoSynthesisUrl(cfg.baseUrl),
                    apiKey = cfg.apiKey,
                    body = req.toString(),
                    extraHeaders = mapOf("X-DashScope-Async" to "enable"),
                    readTimeoutMs = 60_000
                )
                val submitParsed = BailianPayloadBuilder.parseAsyncTaskResponse(submitResp)
                val taskId = submitParsed.taskId ?: throw IllegalStateException(submitParsed.errorMessage ?: "任务提交失败")

                val videoUrl = pollVideoTask(job.jobId, cfg, taskId, basePct = 24, maxPct = 88, label = "万相 3.0 正在编织 1080P 时光穿梭画面")
                updateJob(job.jobId, 92, "时光短片已生成，正在下载上墙...")
                val mp4Bytes = httpDownloadBytes(videoUrl)
                val cap = p1.first.caption.ifBlank { "时光流转 · 家庭记忆" }
                val saved = repository.saveUploadedBytes(
                    bytes = mp4Bytes,
                    originalName = "AquaLume_TimeMorph_${p1.first.id.take(6)}.mp4",
                    declaredMime = "video/mp4",
                    source = "aigc_morph",
                    caption = cap,
                    emitEvent = true,
                    aiStyleName = "时光穿梭",
                    aiOriginId = p1.first.id
                ) ?: throw IllegalStateException("保存时光短片失败")

                settings.recordGenerated()
                val elapsed = System.currentTimeMillis() - startedAt
                ArmsAnalytics.trackAigcSuccess("dual_morph", "dual_morph", cfg.morphModel, elapsed, trigger)
                finishJobSuccess(job.jobId, saved.id, cap, "时光穿梭短片已就绪，已展映到客厅大屏")
            } catch (e: Exception) {
                Log.w(TAG, "Dual photo morph failed: ${e.message}")
                val elapsed = System.currentTimeMillis() - startedAt
                ArmsAnalytics.trackAigcFailure("dual_morph", "dual_morph", cfg.morphModel, e.message ?: "error", elapsed)
                finishJobError(job.jobId, friendlyError(e.message))
            }
        }
        return job to null
    }

    /**
     * Synchronous fast poetic gallery captioning via Qwen Vision (`qwen3.5-flash`).
     */
    fun generatePoeticCaptionSync(itemId: String, trigger: String = "web_lightbox"): Pair<String?, String?> {
        val cfg = settings.current
        if (!cfg.isConfigured) return null to "请先配置百炼 API Key"
        val pair = repository.getMediaFileById(itemId) ?: return null to "未找到照片"
        val (item, file) = pair
        if (item.mediaType != MediaType.PHOTO) return null to "AI 配文目前支持静态照片"

        val startedAt = System.currentTimeMillis()
        ArmsAnalytics.trackAigcStart("poetic_caption", "caption", cfg.visionModel, trigger)
        return try {
            val (dataUri, _) = encodePhotoToDataUri(file, maxSide = 960)
            val req = BailianPayloadBuilder.buildPoeticCaptionRequest(cfg.visionModel, dataUri)
            val resp = httpPostJson(
                urlStr = BailianPayloadBuilder.buildChatCompletionsUrl(cfg.baseUrl),
                apiKey = cfg.apiKey,
                body = req.toString(),
                readTimeoutMs = 30_000
            )
            val (caption, err) = BailianPayloadBuilder.parsePoeticCaptionResponse(resp)
            val elapsed = System.currentTimeMillis() - startedAt
            if (caption != null) {
                repository.updateMetadata(itemId, caption = caption)
                ArmsAnalytics.trackAigcSuccess("poetic_caption", "caption", cfg.visionModel, elapsed, trigger)
                caption to null
            } else {
                ArmsAnalytics.trackAigcFailure("poetic_caption", "caption", cfg.visionModel, err ?: "empty", elapsed)
                null to (err ?: "配文生成失败")
            }
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - startedAt
            ArmsAnalytics.trackAigcFailure("poetic_caption", "caption", cfg.visionModel, e.message ?: "error", elapsed)
            null to friendlyError(e.message)
        }
    }

    /**
     * Autonomous Screensaver Daily Curation:
     * When opted-in by the user (`autoDailyScreensaverAi == true`), crafts strictly at most
     * ONE artistic masterpiece per calendar day (cost ~¥0.10/day) so the living-room screensaver
     * gently surprises the family every morning with a freshly painted memory.
     */
    fun triggerDailyScreensaverCurationIfDue() {
        val cfg = settings.current
        if (!cfg.isConfigured || !cfg.autoDailyScreensaverAi) return
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (cfg.lastDailyAiDate == today) return
        if (!dailyJobRunning.compareAndSet(false, true)) return

        scope.launch {
            try {
                val all = repository.items.value
                val realPhotos = all.filter { it.mediaType == MediaType.PHOTO && !it.isAiGenerated }
                if (realPhotos.isEmpty()) return@launch

                val alreadyStyledOrigins = all.filter { it.isAiGenerated }.map { it.aiOriginId }.toSet()
                val candidates = realPhotos.filter { it.id !in alreadyStyledOrigins }.ifEmpty { realPhotos }
                val preferred = candidates.filter { it.isFavorite }.ifEmpty { candidates }
                val dayOfYear = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
                val chosen = preferred[dayOfYear % preferred.size]

                val style = if (cfg.autoDailyStyleId == "ROTATE") {
                    AigcStyleCatalog.pickRotatingDailyStyle(dayOfYear)
                } else {
                    AigcStyleCatalog.findArtStyle(cfg.autoDailyStyleId)
                }

                val pair = repository.getMediaFileById(chosen.id) ?: return@launch
                val startedAt = System.currentTimeMillis()
                ArmsAnalytics.trackAigcStart("art_restyle", style.id, cfg.imageModel, "auto_dream")

                val (dataUri, outSize) = encodePhotoToDataUri(pair.second)
                val prompt = AigcStyleCatalog.buildArtPrompt(style, null)
                val req = BailianPayloadBuilder.buildImageEditRequest(cfg.imageModel, prompt, dataUri, outSize)
                val resp = httpPostJson(
                    urlStr = BailianPayloadBuilder.buildImageEditUrl(cfg.baseUrl),
                    apiKey = cfg.apiKey,
                    body = req.toString(),
                    readTimeoutMs = 240_000
                )
                val parsed = BailianPayloadBuilder.parseImageEditResponse(resp)
                if (parsed.errorMessage != null) throw IllegalStateException(parsed.errorMessage)
                val bytes = when {
                    parsed.imageUrl != null -> httpDownloadBytes(parsed.imageUrl)
                    parsed.base64Data != null -> Base64.decode(parsed.base64Data, Base64.DEFAULT)
                    else -> throw IllegalStateException("Empty daily art")
                }

                // Also compose a quick poetic caption if the photo had none
                val caption = chosen.caption.ifBlank {
                    runCatching {
                        val capReq = BailianPayloadBuilder.buildPoeticCaptionRequest(cfg.visionModel, dataUri)
                        val capResp = httpPostJson(
                            urlStr = BailianPayloadBuilder.buildChatCompletionsUrl(cfg.baseUrl),
                            apiKey = cfg.apiKey,
                            body = capReq.toString(),
                            readTimeoutMs = 20_000
                        )
                        BailianPayloadBuilder.parsePoeticCaptionResponse(capResp).first
                    }.getOrNull().orEmpty().ifBlank { "${style.name} · 每日画境" }
                }

                val saved = repository.saveUploadedBytes(
                    bytes = bytes,
                    originalName = "AquaLume_Daily_${today}_${style.name}.png",
                    declaredMime = "image/png",
                    source = "aigc_art",
                    caption = caption,
                    emitEvent = true,
                    aiStyleName = style.name,
                    aiOriginId = chosen.id
                )
                if (saved != null) {
                    settings.recordGenerated(dailyDate = today)
                    val elapsed = System.currentTimeMillis() - startedAt
                    ArmsAnalytics.trackAigcSuccess("art_restyle", style.id, cfg.imageModel, elapsed, "auto_dream")
                    Log.i(TAG, "Daily screensaver AI masterpiece created: ${saved.id} (${style.name})")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Daily screensaver AI curation skipped: ${e.message}")
            } finally {
                dailyJobRunning.set(false)
            }
        }
    }

    private suspend fun pollVideoTask(
        jobId: String,
        cfg: BailianConfigData,
        taskId: String,
        basePct: Int,
        maxPct: Int,
        label: String
    ): String {
        val statusUrl = BailianPayloadBuilder.buildTaskStatusUrl(cfg.baseUrl, taskId)
        val maxAttempts = 70 // up to ~7 minutes for 1080P flagship rendering
        for (attempt in 1..maxAttempts) {
            val pct = (basePct + ((maxPct - basePct) * attempt / 24)).coerceAtMost(maxPct)
            updateJob(jobId, pct, "$label（预计 1-2 分钟）...")
            delay(6_000L)

            val resp = httpGet(statusUrl, cfg.apiKey)
            val parsed = BailianPayloadBuilder.parseAsyncTaskResponse(resp)
            when (parsed.status) {
                "SUCCEEDED" -> {
                    val url = parsed.videoUrl
                    if (!url.isNullOrBlank()) return url
                    throw IllegalStateException("任务完成但未返回视频地址")
                }
                "FAILED", "CANCELED", "UNKNOWN" -> {
                    throw IllegalStateException(parsed.errorMessage ?: "视频生成失败（${parsed.status}）")
                }
            }
        }
        throw IllegalStateException("视频生成超时，请稍后重试")
    }

    private fun encodePhotoToDataUri(file: File, maxSide: Int = MAX_INPUT_SIDE): Pair<String, String> {
        val src = ImageDecoder.createSource(file)
        var origW = 1280
        var origH = 1280
        val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            origW = info.size.width.coerceAtLeast(1)
            origH = info.size.height.coerceAtLeast(1)
            val maxDim = maxOf(origW, origH)
            if (maxDim > maxSide) {
                val scale = maxSide.toFloat() / maxDim
                decoder.setTargetSize(
                    (origW * scale).toInt().coerceAtLeast(1),
                    (origH * scale).toInt().coerceAtLeast(1)
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
        val outSize = BailianPayloadBuilder.chooseOptimalImageSize(bmp.width, bmp.height)
        bmp.recycle()
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        return "data:image/jpeg;base64,$b64" to outSize
    }

    private fun httpPostJson(
        urlStr: String,
        apiKey: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap(),
        readTimeoutMs: Int = 120_000
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = readTimeoutMs
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer $apiKey")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        val payloadBytes = body.toByteArray(Charsets.UTF_8)
        conn.setFixedLengthStreamingMode(payloadBytes.size)
        conn.outputStream.use { it.write(payloadBytes) }
        val code = conn.responseCode
        val resp = readHttpStream(if (code in 200..299) conn.inputStream else conn.errorStream)
        conn.disconnect()
        if (code !in 200..299 && resp.isBlank()) {
            throw IllegalStateException("百炼接口返回 HTTP $code")
        }
        return resp
    }

    private fun httpGet(urlStr: String, apiKey: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        val code = conn.responseCode
        val resp = readHttpStream(if (code in 200..299) conn.inputStream else conn.errorStream)
        conn.disconnect()
        if (code !in 200..299 && resp.isBlank()) {
            throw IllegalStateException("任务查询返回 HTTP $code")
        }
        return resp
    }

    private fun httpDownloadBytes(urlStr: String): ByteArray {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 120_000
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw IllegalStateException("下载生成素材失败 (HTTP $code)")
        }
        return conn.inputStream.use { it.readBytes() }.also { conn.disconnect() }
    }

    private fun readHttpStream(stream: InputStream?): String =
        stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

    private fun friendlyError(raw: String?): String {
        val msg = raw.orEmpty()
        return when {
            msg.contains("InvalidApiKey", ignoreCase = true) || msg.contains("401") -> "百炼 API Key 无效或未开通该模型权限"
            msg.contains("Throttling", ignoreCase = true) || msg.contains("429") -> "百炼请求过于频繁，请稍后再试"
            msg.contains("Arrearage", ignoreCase = true) || msg.contains("quota", ignoreCase = true) -> "百炼账号余额不足或免费额度已用完"
            msg.contains("DataInspectionFailed", ignoreCase = true) -> "当前画面未通过内容安全检测，请换一张照片试试"
            msg.isBlank() -> "生成遇到网络波动，请重试"
            else -> msg.take(120)
        }
    }

    private fun newJobId(): String = "ai_" + UUID.randomUUID().toString().replace("-", "").take(10)

    private fun registerJob(job: AigcJob): AigcJob {
        jobs.add(0, job)
        while (jobs.size > MAX_JOBS_HISTORY) {
            jobs.removeAt(jobs.lastIndex)
        }
        _activeJob.value = job
        return job
    }

    private fun updateJob(jobId: String, pct: Int, stageText: String) {
        val idx = jobs.indexOfFirst { it.jobId == jobId }
        if (idx >= 0) {
            val updated = jobs[idx].copy(
                progressPct = pct,
                stageText = stageText,
                updatedAt = System.currentTimeMillis()
            )
            jobs[idx] = updated
            if (_activeJob.value?.jobId == jobId) _activeJob.value = updated
        }
    }

    private fun finishJobSuccess(jobId: String, resultItemId: String, caption: String, stageText: String) {
        val idx = jobs.indexOfFirst { it.jobId == jobId }
        if (idx >= 0) {
            val updated = jobs[idx].copy(
                status = "SUCCEEDED",
                progressPct = 100,
                stageText = stageText,
                resultItemId = resultItemId,
                resultCaption = caption,
                updatedAt = System.currentTimeMillis()
            )
            jobs[idx] = updated
            if (_activeJob.value?.jobId == jobId) _activeJob.value = updated
        }
    }

    private fun finishJobError(jobId: String, errorMsg: String) {
        val idx = jobs.indexOfFirst { it.jobId == jobId }
        if (idx >= 0) {
            val updated = jobs[idx].copy(
                status = "FAILED",
                progressPct = 100,
                stageText = "创作未完成",
                errorMessage = errorMsg,
                updatedAt = System.currentTimeMillis()
            )
            jobs[idx] = updated
            if (_activeJob.value?.jobId == jobId) _activeJob.value = updated
        }
    }
}
