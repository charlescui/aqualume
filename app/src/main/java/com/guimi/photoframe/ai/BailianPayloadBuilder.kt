package com.guimi.photoframe.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure, JVM-testable Aliyun Bailian (Model Studio / DashScope) HTTP payload builders
 * and response parsers aligned strictly with the latest 2026 flagship Bailian API specs:
 *
 *  - Image Editing (I2I, 2K):  POST {baseUrl}/compatible-mode/v1/images/generations (`qwen-image-3.0-pro`)
 *  - Living Photo (I2V, 1080P):POST {baseUrl}/api/v1/services/aigc/video-generation/video-synthesis (`wan3.0-video-prime` / `happywan-prime`)
 *  - First+Last Morph (1080P): POST {baseUrl}/api/v1/services/aigc/video-generation/video-synthesis (`wan3.0-video-prime` / `happywan-prime`)
 *  - Async Task Polling:       GET  {baseUrl}/api/v1/tasks/{task_id}
 *  - Poetic Vision Caption:    POST {baseUrl}/compatible-mode/v1/chat/completions (`qwen4-max`)
 */
object BailianPayloadBuilder {

    const val DEFAULT_BASE_URL = "https://dashscope.aliyuncs.com"
    const val DEFAULT_IMAGE_MODEL = "qwen-image-3.0-pro"
    const val DEFAULT_LIVING_VIDEO_MODEL = "wan3.0-video-prime"
    const val DEFAULT_MORPH_VIDEO_MODEL = "wan3.0-video-prime"
    const val DEFAULT_VISION_MODEL = "qwen4-max"
    const val DEFAULT_VIDEO_RESOLUTION = "1080P"

    private const val DEFAULT_NEGATIVE_PROMPT =
        "低分辨率、模糊、畸变、变形人脸、五官错位、多余手指、水印、文字、签名、黑边、杂乱伪影"

    fun normalizeBaseUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return DEFAULT_BASE_URL
        // Support pasting a bare Bailian Workspace ID (e.g. `llm-xxxxx`) -> Beijing Maas exclusive endpoint
        if (!trimmed.contains('.') && !trimmed.contains('/') && trimmed.matches(Regex("^[a-zA-Z0-9_-]{4,64}$"))) {
            return "https://$trimmed.cn-beijing.maas.aliyuncs.com"
        }
        var url = trimmed
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            url = "https://$url"
        }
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
     * Picks crisp 2K `WxH` resolution for `qwen-image-3.0-pro` (OpenAI-compatible `x` delimiter,
     * total pixels within 512x512..2048x2048) matching a 32-inch 4K living-room display.
     */
    fun chooseOptimalImageSize(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "1536x1536"
        val ratio = width.toDouble() / height.toDouble()
        return when {
            ratio >= 1.55 -> "1920x1080"
            ratio >= 1.15 -> "1920x1440"
            ratio <= 0.65 -> "1080x1920"
            ratio <= 0.87 -> "1440x1920"
            else -> "1536x1536"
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
     * Builds OpenAI-compatible synchronous Image-to-Image request for Qwen-Image 3.0 Pro (default)
     * and sibling Qwen-Image models. Uses direct `data:image/jpeg;base64,...` so zero OSS is required.
     */
    fun buildImageEditRequest(
        model: String,
        prompt: String,
        imageDataUri: String,
        size: String
    ): JSONObject {
        val m = model.ifBlank { DEFAULT_IMAGE_MODEL }
        return JSONObject().apply {
            put("model", m)
            put("prompt", prompt)
            put("image", imageDataUri)
            put("size", size)
            put("n", 1)
            put("prompt_extend", true)
            put("prompt_extend_mode", "direct")
            put("watermark", false)
            if (m.startsWith("qwen-image-3", ignoreCase = true)) {
                put("enable_thinking", true)
                put("negative_prompt", DEFAULT_NEGATIVE_PROMPT)
            }
        }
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
     * Builds async Image-to-Video request for single-photo Living Photo at 1080P.
     * Supports flagship `wan3.0-video-prime` / `wan3.0-video`, `happywan-prime` / `happywan`,
     * and legacy `wan2.7-i2v` / `wan2.6-i2v-flash`.
     */
    fun buildLivingPhotoRequest(
        model: String,
        prompt: String,
        imageDataUri: String,
        durationSec: Int = 5,
        resolution: String = DEFAULT_VIDEO_RESOLUTION
    ): JSONObject {
        val m = model.ifBlank { DEFAULT_LIVING_VIDEO_MODEL }
        val dur = durationSec.coerceIn(3, 15)
        return JSONObject().apply {
            put("model", m)
            when {
                m.startsWith("happywan", ignoreCase = true) -> {
                    put("input", JSONObject().apply {
                        put("prompt", prompt)
                        put("media", JSONArray().apply {
                            put(JSONObject().put("type", "first_frame").put("url", imageDataUri))
                        })
                    })
                    put("parameters", JSONObject().apply {
                        put("reference_task_type", "auto")
                        put("resolution", resolution)
                        put("ratio", "adaptive")
                        put("duration", dur)
                        put("audio", false)
                        put("watermark", false)
                    })
                }
                m.startsWith("wan3", ignoreCase = true) -> {
                    put("input", JSONObject().apply {
                        put("prompt", prompt)
                        put("media", JSONArray().apply {
                            put(JSONObject().put("type", "first_frame").put("url", imageDataUri))
                        })
                    })
                    put("parameters", JSONObject().apply {
                        put("resolution", resolution)
                        put("ratio", "adaptive")
                        put("duration", dur)
                        put("audio", false)
                        put("prompt_extend", true)
                        put("watermark", false)
                    })
                }
                m.startsWith("wan2.7", ignoreCase = true) -> {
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
                }
                else -> {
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
    }

    /**
     * Builds async First-Frame + Last-Frame Image-to-Video request using flagship
     * `wan3.0-video-prime` (or `happywan-prime` / `wan2.7-i2v`) at 1080P.
     */
    fun buildFirstLastFrameMorphRequest(
        model: String = DEFAULT_MORPH_VIDEO_MODEL,
        prompt: String,
        firstFrameDataUri: String,
        lastFrameDataUri: String,
        durationSec: Int = 5,
        resolution: String = DEFAULT_VIDEO_RESOLUTION
    ): JSONObject {
        val m = model.ifBlank { DEFAULT_MORPH_VIDEO_MODEL }
        val dur = durationSec.coerceIn(3, 15)
        return JSONObject().apply {
            put("model", m)
            put("input", JSONObject().apply {
                put("prompt", prompt)
                put("media", JSONArray().apply {
                    put(JSONObject().put("type", "first_frame").put("url", firstFrameDataUri))
                    put(JSONObject().put("type", "last_frame").put("url", lastFrameDataUri))
                })
            })
            put("parameters", JSONObject().apply {
                if (m.startsWith("happywan", ignoreCase = true)) {
                    put("reference_task_type", "auto")
                    put("ratio", "adaptive")
                    put("audio", false)
                } else if (m.startsWith("wan3", ignoreCase = true)) {
                    put("ratio", "adaptive")
                    put("audio", false)
                    put("prompt_extend", true)
                } else {
                    put("prompt_extend", true)
                }
                put("resolution", resolution)
                put("duration", dur)
                put("watermark", false)
            })
        }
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
     * Builds OpenAI-compatible Multimodal Vision Chat request on flagship `qwen4-max`
     * for poetic Chinese gallery captions.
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
