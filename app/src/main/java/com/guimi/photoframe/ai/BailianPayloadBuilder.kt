package com.guimi.photoframe.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure, JVM-testable Aliyun Bailian (Model Studio / DashScope) HTTP payload builders
 * and response parsers aligned strictly with official Bailian API references:
 *
 *  - Image Editing (I2I):  POST {baseUrl}/compatible-mode/v1/images/generations (`qwen-image-2.1-turbo`)
 *  - Living Photo (I2V):   POST {baseUrl}/api/v1/services/aigc/video-generation/video-synthesis (`wan2.6-i2v-flash` / `wan2.7-i2v`)
 *  - First+Last Morph:     POST {baseUrl}/api/v1/services/aigc/video-generation/video-synthesis (`wan2.7-i2v`, `media: [first_frame, last_frame]`)
 *  - Async Task Polling:   GET  {baseUrl}/api/v1/tasks/{task_id}
 *  - Poetic Vision Caption:POST {baseUrl}/compatible-mode/v1/chat/completions (`qwen3.5-flash`)
 */
object BailianPayloadBuilder {

    const val DEFAULT_BASE_URL = "https://dashscope.aliyuncs.com"
    const val DEFAULT_IMAGE_MODEL = "qwen-image-2.1-turbo"
    const val DEFAULT_LIVING_VIDEO_MODEL = "wan2.6-i2v-flash"
    const val DEFAULT_MORPH_VIDEO_MODEL = "wan2.7-i2v"
    const val DEFAULT_VISION_MODEL = "qwen3.5-flash"

    fun normalizeBaseUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return DEFAULT_BASE_URL
        var url = trimmed
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            url = "https://$url"
        }
        // Strip common trailing path fragments if user accidentally pasted a full endpoint URL
        val suffixes = listOf(
            "/compatible-mode/v1/chat/completions",
            "/compatible-mode/v1/images/generations",
            "/compatible-mode/v1",
            "/api/v1/services/aigc/video-generation/video-synthesis",
            "/api/v1"
        )
        url = url.trimEnd('/')
        for (s in suffixes) {
            if (url.endsWith(s, ignoreCase = true)) {
                url = url.dropLast(s.length).trimEnd('/')
            }
        }
        return url.ifBlank { DEFAULT_BASE_URL }
    }

    /**
     * Picks an optimal `WxH` resolution for `qwen-image-2.1-turbo` / `3.0` (OpenAI-compatible
     * `x` delimiter, total pixels safely inside 512x512..2048x2048) preserving orientation.
     */
    fun chooseOptimalImageSize(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "1280x1280"
        val ratio = width.toDouble() / height.toDouble()
        return when {
            ratio >= 1.55 -> "1600x900"
            ratio >= 1.15 -> "1440x1080"
            ratio <= 0.65 -> "900x1600"
            ratio <= 0.87 -> "1080x1440"
            else -> "1280x1280"
        }
    }

    fun buildImageEditUrl(baseUrl: String): String =
        "${normalizeBaseUrl(baseUrl)}/compatible-mode/v1/images/generations"

    fun buildVideoSynthesisUrl(baseUrl: String): String =
        "${normalizeBaseUrl(baseUrl)}/api/v1/services/aigc/video-generation/video-synthesis"

    fun buildTaskStatusUrl(baseUrl: String, taskId: String): String =
        "${normalizeBaseUrl(baseUrl)}/api/v1/tasks/$taskId"

    fun buildChatCompletionsUrl(baseUrl: String): String =
        "${normalizeBaseUrl(baseUrl)}/compatible-mode/v1/chat/completions"

    fun buildModelsListUrl(baseUrl: String): String =
        "${normalizeBaseUrl(baseUrl)}/compatible-mode/v1/models"

    /**
     * Builds OpenAI-compatible synchronous Image-to-Image request for Qwen-Image 2.1 / 3.0.
     * Supports direct `data:image/jpeg;base64,...` input so zero external OSS setup is needed.
     */
    fun buildImageEditRequest(
        model: String,
        prompt: String,
        imageDataUri: String,
        size: String
    ): JSONObject = JSONObject().apply {
        put("model", model.ifBlank { DEFAULT_IMAGE_MODEL })
        put("prompt", prompt)
        put("image", imageDataUri)
        put("size", size)
        put("n", 1)
        put("prompt_extend", true)
        put("watermark", false)
    }

    data class ImageEditResult(
        val imageUrl: String?,
        val base64Data: String?,
        val errorMessage: String?
    )

    fun parseImageEditResponse(rawJson: String): ImageEditResult {
        return try {
            val obj = JSONObject(rawJson)
            val errObj = obj.optJSONObject("error")
            if (errObj != null) {
                return ImageEditResult(null, null, errObj.optString("message").ifBlank { errObj.optString("code", "图像生成失败") })
            }
            if (obj.has("code") && obj.has("message") && !obj.has("data")) {
                return ImageEditResult(null, null, obj.optString("message", obj.optString("code")))
            }
            val data = obj.optJSONArray("data")
            val first = data?.optJSONObject(0)
            val url = first?.optString("url", "")?.takeIf { it.isNotBlank() }
            val b64 = first?.optString("b64_json", "")?.takeIf { it.isNotBlank() }
            if (url != null || b64 != null) {
                ImageEditResult(url, b64, null)
            } else {
                ImageEditResult(null, null, "模型未返回图像结果")
            }
        } catch (e: Exception) {
            ImageEditResult(null, null, "解析百炼响应失败: ${e.message}")
        }
    }

    /**
     * Builds async Image-to-Video request for single-photo Living Photo.
     * Automatically matches the schema of either `wan2.7-i2v` (new `input.media[]` format)
     * or `wan2.6-i2v-flash` / `wan2.2-i2v-flash` (`input.img_url` format).
     */
    fun buildLivingPhotoRequest(
        model: String,
        prompt: String,
        imageDataUri: String,
        durationSec: Int = 5,
        resolution: String = "720P"
    ): JSONObject {
        val m = model.ifBlank { DEFAULT_LIVING_VIDEO_MODEL }
        val dur = durationSec.coerceIn(3, 10)
        return JSONObject().apply {
            put("model", m)
            if (m.startsWith("wan2.7", ignoreCase = true)) {
                put("input", JSONObject().apply {
                    put("prompt", prompt)
                    put("media", JSONArray().apply {
                        put(JSONObject().put("type", "first_frame").put("url", imageDataUri))
                    })
                })
                put("parameters", JSONObject().apply {
                    put("resolution", resolution)
                    put("duration", dur)
                    put("prompt_extend", true)
                    put("watermark", false)
                })
            } else {
                put("input", JSONObject().apply {
                    put("prompt", prompt)
                    put("img_url", imageDataUri)
                })
                put("parameters", JSONObject().apply {
                    put("resolution", resolution)
                    put("duration", dur)
                    put("audio", false)
                    put("prompt_extend", true)
                    put("watermark", false)
                })
            }
        }
    }

    /**
     * Builds async First-Frame + Last-Frame Image-to-Video request using Tongyi Wanxiang 2.7
     * (`wan2.7-i2v`), smoothly morphing from `firstFrameDataUri` to `lastFrameDataUri`.
     */
    fun buildFirstLastFrameMorphRequest(
        model: String = DEFAULT_MORPH_VIDEO_MODEL,
        prompt: String,
        firstFrameDataUri: String,
        lastFrameDataUri: String,
        durationSec: Int = 5,
        resolution: String = "720P"
    ): JSONObject = JSONObject().apply {
        put("model", model.ifBlank { DEFAULT_MORPH_VIDEO_MODEL })
        put("input", JSONObject().apply {
            put("prompt", prompt)
            put("media", JSONArray().apply {
                put(JSONObject().put("type", "first_frame").put("url", firstFrameDataUri))
                put(JSONObject().put("type", "last_frame").put("url", lastFrameDataUri))
            })
        })
        put("parameters", JSONObject().apply {
            put("resolution", resolution)
            put("duration", durationSec.coerceIn(3, 10))
            put("prompt_extend", true)
            put("watermark", false)
        })
    }

    data class AsyncTaskStatus(
        val taskId: String?,
        val status: String,
        val videoUrl: String?,
        val errorMessage: String?
    )

    fun parseAsyncTaskResponse(rawJson: String): AsyncTaskStatus {
        return try {
            val obj = JSONObject(rawJson)
            val output = obj.optJSONObject("output")
            if (output == null) {
                val msg = obj.optString("message").ifBlank { obj.optString("code", "异步任务请求失败") }
                return AsyncTaskStatus(null, "FAILED", null, msg)
            }
            val taskId = output.optString("task_id", "").takeIf { it.isNotBlank() }
            val status = output.optString("task_status", "UNKNOWN").uppercase()
            val videoUrl = output.optString("video_url", "").takeIf { it.isNotBlank() }
            val errMsg = if (status == "FAILED" || status == "CANCELED" || status == "UNKNOWN") {
                output.optString("message").ifBlank { output.optString("code", "视频生成未完成($status)") }
            } else null
            AsyncTaskStatus(taskId, status, videoUrl, errMsg)
        } catch (e: Exception) {
            AsyncTaskStatus(null, "FAILED", null, "解析任务状态失败: ${e.message}")
        }
    }

    /**
     * Builds fast OpenAI-compatible Vision Chat request for poetic Chinese gallery captions.
     */
    fun buildPoeticCaptionRequest(
        model: String = DEFAULT_VISION_MODEL,
        imageDataUri: String
    ): JSONObject = JSONObject().apply {
        put("model", model.ifBlank { DEFAULT_VISION_MODEL })
        put("enable_thinking", false)
        put("max_tokens", 60)
        put("temperature", 0.75)
        put("messages", JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put(
                    "content",
                    "你是美术馆家庭相册的策展人。请根据照片画面、情绪与光线，写一句克制、温暖、有审美的中文画廊短配文（8到16个汉字）。不要使用感叹号、不要用油腻鸡汤、不要加引号、不要加任何解释，只输出那一句配文。"
                )
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().put("url", imageDataUri))
                    })
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", "请为这张家庭照片写一句适合印在画廊卡纸或拍立得下方的简短中文配文。")
                    })
                })
            })
        })
    }

    fun parsePoeticCaptionResponse(rawJson: String): Pair<String?, String?> {
        return try {
            val obj = JSONObject(rawJson)
            val errObj = obj.optJSONObject("error")
            if (errObj != null) {
                return null to errObj.optString("message", "配文生成失败")
            }
            val text = obj.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content", "")
                .orEmpty()
                .lineSequence()
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
                .trim()
                .trim('"', '“', '”', '「', '」', '《', '》', '。', '！', '!')
                .take(28)
            if (text.isBlank()) null to "未返回有效配文" else text to null
        } catch (e: Exception) {
            null to "解析配文响应失败: ${e.message}"
        }
    }
}
