package com.guimi.photoframe.server

import android.content.Context
import android.os.Build
import android.util.Log
import com.guimi.photoframe.PhotoFrameApp
import com.guimi.photoframe.ai.AigcStyleCatalog
import com.guimi.photoframe.ai.BailianAigcService
import com.guimi.photoframe.ai.BailianSettings
import com.guimi.photoframe.analytics.ArmsAnalytics
import com.guimi.photoframe.data.FrameSettings
import com.guimi.photoframe.data.MediaItem
import com.guimi.photoframe.data.MediaRepository
import com.guimi.photoframe.data.MediaType
import com.guimi.photoframe.data.RemoteCommand
import com.guimi.photoframe.data.RemoteControlBus
import com.guimi.photoframe.power.ScreenOffScheduleCalculator
import com.guimi.photoframe.power.ScreenPowerController
import com.guimi.photoframe.util.NetworkUtils
import com.guimi.photoframe.util.SystemScreensaverHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class PhotoHttpServer(
    private val context: Context,
    private val repository: MediaRepository,
    private val settings: FrameSettings,
    private val controlBus: RemoteControlBus,
    private val bailianSettings: BailianSettings,
    private val aigcService: BailianAigcService,
    private val port: Int = NetworkUtils.HTTP_PORT
) {

    companion object {
        private const val TAG = "PhotoHttpServer"
        private const val MAX_JSON_BODY = 2 * 1024 * 1024
    }

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        executor.execute {
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(java.net.InetSocketAddress(port))
                }
                serverSocket = ss
                Log.i(TAG, "HTTP server listening on port $port")
                while (running.get() && !ss.isClosed) {
                    val client = try {
                        ss.accept()
                    } catch (_: Exception) {
                        break
                    }
                    executor.execute { handleClient(client) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "HTTP server error", e)
            } finally {
                running.set(false)
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 60_000
            val input = BufferedInputStream(socket.getInputStream(), 65536)
            val output = BufferedOutputStream(socket.getOutputStream(), 65536)

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.US)
            val rawTarget = parts[1]
            val path = rawTarget.substringBefore('?')
            val queryMap = parseQuery(rawTarget.substringAfter('?', ""))

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase(Locale.US)
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                }
            }

            // Handle Expect: 100-continue immediately (used by iOS URLSession / Shortcuts / curl)
            if (headers["expect"]?.contains("100-continue", ignoreCase = true) == true) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                output.flush()
            }

            if (method == "OPTIONS") {
                sendText(output, 204, "No Content", "text/plain", "")
                return
            }

            val isGetOrHead = method == "GET" || method == "HEAD"
            val headOnly = method == "HEAD"

            when {
                isGetOrHead && (path == "/" || path == "/index.html") -> {
                    if (!headOnly) ArmsAnalytics.trackWebPortalVisit(headers["user-agent"])
                    serveAsset(output, "web/index.html", "text/html; charset=utf-8", headOnly)
                }
                isGetOrHead && path == "/manifest.json" -> {
                    serveAsset(output, "web/manifest.json", "application/manifest+json; charset=utf-8", headOnly)
                }
                isGetOrHead && path == "/icon.svg" -> {
                    serveAsset(output, "web/icon.svg", "image/svg+xml", headOnly)
                }
                isGetOrHead && path == "/apple-touch-icon.png" -> {
                    serveAsset(output, "web/apple-touch-icon.png", "image/png", headOnly)
                }
                isGetOrHead && path.startsWith("/fonts/") && path.endsWith(".woff2") -> {
                    val fontFile = path.removePrefix("/fonts/").substringAfterLast('/')
                    if (fontFile.matches(Regex("^[a-z0-9_]+\\.woff2$"))) {
                        serveAsset(output, "web/fonts/$fontFile", "font/woff2", headOnly, "public, max-age=2592000")
                    } else {
                        sendJson(output, 404, JSONObject().put("error", "Not Found"))
                    }
                }
                isGetOrHead && path == "/api/status" -> {
                    handleStatus(output)
                }
                isGetOrHead && path == "/api/media" -> {
                    handleListMedia(output)
                }
                isGetOrHead && path.startsWith("/api/thumb/") -> {
                    val id = path.removePrefix("/api/thumb/").substringBefore('/')
                    handleGetThumb(output, id, headOnly)
                }
                isGetOrHead && path.startsWith("/api/download/") -> {
                    val id = path.removePrefix("/api/download/").substringBefore('/')
                    handleDownloadMedia(output, id, headOnly)
                }
                (method == "GET" || method == "POST") &&
                    (path == "/api/download-zip" || path == "/api/media/download-zip") -> {
                    handleDownloadZip(input, output, headers, queryMap, method)
                }
                isGetOrHead && path.startsWith("/api/media/") -> {
                    val id = path.removePrefix("/api/media/").substringBefore('/')
                    handleGetMedia(output, id, headers["range"], headOnly)
                }
                method == "POST" && path == "/api/upload" -> {
                    handleUpload(input, output, headers, queryMap)
                }
                method == "POST" && path.startsWith("/api/media/") && path.endsWith("/meta") -> {
                    val id = path.removePrefix("/api/media/").removeSuffix("/meta").trim('/')
                    val body = readBodyToByteArray(input, headers, MAX_JSON_BODY)
                    val json = JSONObject(String(body, Charsets.UTF_8))
                    val fav = if (json.has("isFavorite")) json.optBoolean("isFavorite") else null
                    val cap = if (json.has("caption")) json.optString("caption") else null
                    val updated = repository.updateMetadata(id, isFavorite = fav, caption = cap)
                    if (updated != null) {
                        if (fav != null) {
                            ArmsAnalytics.trackFavoriteToggle(fav, updated.mediaType.name, updated.isAiGenerated, "web_lightbox")
                        }
                        sendJson(output, 200, JSONObject().put("ok", true).put("item", updated.toJson()))
                    } else {
                        sendJson(output, 404, JSONObject().put("error", "Media not found"))
                    }
                }
                method == "DELETE" && path.startsWith("/api/media/") -> {
                    val id = path.removePrefix("/api/media/").substringBefore('/')
                    val deleted = repository.deleteById(id)
                    if (deleted) {
                        ArmsAnalytics.trackMediaDelete("single", 1)
                        (context.applicationContext as? PhotoFrameApp)?.syncAnalyticsProfile()
                    }
                    sendJson(output, 200, JSONObject().put("ok", deleted).put("id", id))
                }
                method == "POST" && path == "/api/media/batch-delete" -> {
                    val body = readBodyToByteArray(input, headers, MAX_JSON_BODY)
                    val json = JSONObject(String(body, Charsets.UTF_8))
                    val idsArr = json.optJSONArray("ids") ?: JSONArray()
                    val ids = (0 until idsArr.length()).mapNotNull { idsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                    val removed = repository.deleteByIds(ids)
                    if (removed > 0) {
                        ArmsAnalytics.trackMediaDelete("batch", removed)
                        (context.applicationContext as? PhotoFrameApp)?.syncAnalyticsProfile()
                    }
                    sendJson(output, 200, JSONObject().put("ok", true).put("removed", removed))
                }
                isGetOrHead && path == "/api/settings" -> {
                    sendJson(output, 200, settings.current.toJson())
                }
                method == "POST" && path == "/api/settings" -> {
                    val body = readBodyToByteArray(input, headers, MAX_JSON_BODY)
                    val json = JSONObject(String(body, Charsets.UTF_8))
                    val updated = settings.updateFromJson(json)
                    val keys = json.keys()
                    var scheduleTouched = false
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k.startsWith("screenOff") || k.startsWith("countdown")) scheduleTouched = true
                        ArmsAnalytics.trackGallerySettingChange(k, json.opt(k)?.toString().orEmpty(), "web_ui")
                    }
                    if (scheduleTouched) {
                        val cdMin = if (updated.countdownOffAtMs > System.currentTimeMillis()) {
                            (((updated.countdownOffAtMs - System.currentTimeMillis()) + 59_999L) / 60_000L).toInt()
                        } else 0
                        ArmsAnalytics.trackScreenOffScheduleUpdated(
                            enabled = updated.screenOffEnabled,
                            startTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffStartMinute),
                            endTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffEndMinute),
                            daysMask = updated.screenOffDaysMask,
                            countdownMin = cdMin,
                            trigger = "web_ui"
                        )
                    }
                    (context.applicationContext as? PhotoFrameApp)?.syncAnalyticsProfile()
                    sendJson(output, 200, updated.toJson())
                }
                method == "POST" && path == "/api/control" -> {
                    val body = readBodyToByteArray(input, headers, MAX_JSON_BODY)
                    val json = JSONObject(String(body, Charsets.UTF_8))
                    handleControl(output, json)
                }
                isGetOrHead && path == "/api/screensaver" -> {
                    sendJson(output, 200, SystemScreensaverHelper.getStatusJson(context))
                }
                method == "POST" && path == "/api/screensaver" -> {
                    val body = readBodyToByteArray(input, headers, MAX_JSON_BODY)
                    val json = JSONObject(String(body, Charsets.UTF_8))
                    var ok = true
                    if (json.has("enabled")) {
                        ok = SystemScreensaverHelper.setScreensaverEnabled(context, json.optBoolean("enabled")) && ok
                    }
                    if (json.has("timeoutMinutes")) {
                        ok = SystemScreensaverHelper.setIdleTimeoutMinutes(context, json.optInt("timeoutMinutes", 3)) && ok
                    }
                    val resp = SystemScreensaverHelper.getStatusJson(context).put("ok", ok)
                    ArmsAnalytics.trackScreensaverConfigChange(
                        enabled = resp.optBoolean("enabled"),
                        timeoutMinutes = resp.optInt("timeoutMinutes", 3),
                        trigger = "web_ui"
                    )
                    (context.applicationContext as? PhotoFrameApp)?.syncAnalyticsProfile()
                    sendJson(output, if (ok) 200 else 403, resp)
                }
                isGetOrHead && path == "/api/ai/config" -> {
                    handleGetAiConfig(output)
                }
                method == "POST" && path == "/api/ai/config" -> {
                    val body = readBodyToByteArray(input, headers, MAX_JSON_BODY)
                    handleUpdateAiConfig(output, JSONObject(String(body, Charsets.UTF_8)))
                }
                method == "POST" && path == "/api/ai/test" -> {
                    val body = readBodyToByteArray(input, headers, MAX_JSON_BODY)
                    val json = if (body.isNotEmpty()) JSONObject(String(body, Charsets.UTF_8)) else JSONObject()
                    handleTestAiConfig(output, json)
                }
                isGetOrHead && path == "/api/ai/jobs" -> {
                    sendJson(output, 200, JSONObject().put("jobs", aigcService.listJobsJson()))
                }
                method == "POST" && path == "/api/ai/generate" -> {
                    val body = readBodyToByteArray(input, headers, MAX_JSON_BODY)
                    handleAiGenerate(output, JSONObject(String(body, Charsets.UTF_8)))
                }
                isGetOrHead && path == "/api/shortcut/ip" -> {
                    if (!headOnly) ArmsAnalytics.trackShortcutDownload("ip")
                    serveShortcutAsset(output, "shortcuts/send_to_frame_ip.shortcut", "传到闺蜜机相册.shortcut", headOnly)
                }
                isGetOrHead && path == "/api/shortcut/mdns" -> {
                    if (!headOnly) ArmsAnalytics.trackShortcutDownload("mdns")
                    serveShortcutAsset(output, "shortcuts/send_to_frame_mdns.shortcut", "传到闺蜜机相册(自动发现).shortcut", headOnly)
                }
                else -> {
                    sendJson(output, 404, JSONObject().put("error", "Not Found"))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Client handler error: ${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun handleStatus(output: OutputStream) {
        val items = repository.items.value
        val playback = controlBus.playbackState.value
        val ip = NetworkUtils.getLocalIpv4Address()
        val freeBytes = runCatching { context.getExternalFilesDir(null)?.usableSpace ?: 0L }.getOrDefault(0L)
        val json = JSONObject().apply {
            put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("deviceId", ArmsAnalytics.getDeviceId())
            put("serviceName", NetworkUtils.SERVICE_DISPLAY_NAME)
            put("ip", ip)
            put("httpPort", NetworkUtils.HTTP_PORT)
            put("airPrintPort", NetworkUtils.AIRPRINT_PORT)
            put("webUrl", "http://$ip:${NetworkUtils.HTTP_PORT}")
            put("mdnsUrl", NetworkUtils.getMdnsWebUrl())
            put("totalCount", items.size)
            put("photoCount", items.count { it.mediaType == MediaType.PHOTO })
            put("videoCount", items.count { it.mediaType == MediaType.VIDEO })
            put("favoriteCount", items.count { it.isFavorite })
            put("aiCount", items.count { it.isAiGenerated })
            put("aiConfigured", bailianSettings.current.isConfigured)
            put("autoDailyAi", bailianSettings.current.autoDailyScreensaverAi)
            put("totalSizeBytes", repository.totalSizeBytes())
            put("freeStorageBytes", freeBytes)
            put("settings", settings.current.toJson())
            put("screensaver", SystemScreensaverHelper.getStatusJson(context))
            val nowMs = System.currentTimeMillis()
            val decision = ScreenOffScheduleCalculator.evaluate(
                settings = settings.current,
                nowMillis = nowMs,
                manualScreenOff = playback.isScreenOff && playback.screenOffReason == "manual",
                tempWakeUntilMs = playback.tempWakeUntilMs
            )
            put("screenOff", JSONObject().apply {
                put("enabled", settings.current.screenOffEnabled)
                put("startMinute", settings.current.screenOffStartMinute)
                put("endMinute", settings.current.screenOffEndMinute)
                put("startTime", ScreenOffScheduleCalculator.formatMinuteOfDay(settings.current.screenOffStartMinute))
                put("endTime", ScreenOffScheduleCalculator.formatMinuteOfDay(settings.current.screenOffEndMinute))
                put("daysMask", settings.current.screenOffDaysMask)
                put("daysLabel", ScreenOffScheduleCalculator.formatDaysMaskLabel(settings.current.screenOffDaysMask))
                put("countdownOffAtMs", settings.current.countdownOffAtMs)
                put("countdownRemainingSec", decision.countdownRemainingSec)
                put("isScreenOff", playback.isScreenOff)
                put("reason", playback.screenOffReason)
                put("tempWakeUntilMs", playback.tempWakeUntilMs)
                put("nextTransitionType", decision.nextTransition?.type?.name ?: "")
                put("nextTransitionAtMs", decision.nextTransition?.triggerAtMs ?: 0L)
                put("deviceAdminActive", ScreenPowerController.isDeviceAdminActive(context))
                put("isHardwareScreenOn", ScreenPowerController.isHardwareScreenOn(context))
            })
            put("playback", JSONObject().apply {
                put("isPlaying", playback.isPlaying)
                put("currentIds", JSONArray(playback.currentIds))
                put("layoutTag", playback.layoutTag)
                put("isDualMode", playback.isDualMode)
                put("isNightStandby", playback.isNightStandby)
                put("isScreenOff", playback.isScreenOff)
                put("screenOffReason", playback.screenOffReason)
                put("screenOrientation", playback.screenOrientation)
            })
        }
        sendJson(output, 200, json)
    }

    private fun handleListMedia(output: OutputStream) {
        val arr = JSONArray()
        repository.items.value.forEach { arr.put(it.toJson()) }
        sendJson(output, 200, JSONObject().put("items", arr))
    }

    private fun handleGetThumb(output: OutputStream, id: String, headOnly: Boolean = false) {
        val thumb = repository.getThumbnailFile(id)
        if (thumb == null || !thumb.exists()) {
            sendJson(output, 404, JSONObject().put("error", "Thumb not found"))
            return
        }
        streamFile(output, thumb, "image/jpeg", null, "public, max-age=604800", headOnly)
    }

    private fun handleGetMedia(output: OutputStream, id: String, rangeHeader: String?, headOnly: Boolean = false) {
        val pair = repository.getMediaFileById(id)
        if (pair == null) {
            sendJson(output, 404, JSONObject().put("error", "Media not found"))
            return
        }
        val (item, file) = pair
        streamFile(output, file, item.mimeType, rangeHeader, "public, max-age=86400", headOnly)
    }

    private fun handleDownloadMedia(output: OutputStream, id: String, headOnly: Boolean = false) {
        val pair = repository.getMediaFileById(id)
        if (pair == null) {
            sendJson(output, 404, JSONObject().put("error", "Media not found"))
            return
        }
        val (item, file) = pair
        val downloadName = MediaDownloadHelper.buildSafeDownloadName(item)
        val disposition = MediaDownloadHelper.buildContentDisposition(downloadName)
        if (!headOnly) {
            ArmsAnalytics.trackMediaDownload("single", 1, file.length())
        }
        streamFile(output, file, item.mimeType, null, "no-store", headOnly, disposition)
    }

    private fun handleDownloadZip(
        input: BufferedInputStream,
        output: OutputStream,
        headers: Map<String, String>,
        query: Map<String, String>,
        method: String
    ) {
        val rawBody = if (method == "POST") {
            String(readBodyToByteArray(input, headers, MAX_JSON_BODY), Charsets.UTF_8)
        } else {
            ""
        }
        val contentType = headers["content-type"].orEmpty()
        val (downloadAll, requestedIds) = MediaDownloadHelper.parseRequestedIds(rawBody, contentType, query)

        val filter = query["filter"]?.uppercase(Locale.US)
        val matchedItems = if (downloadAll) {
            repository.items.value.filter { item ->
                when (filter) {
                    "FAV" -> item.isFavorite
                    "PHOTO" -> item.mediaType == MediaType.PHOTO
                    "VIDEO" -> item.mediaType == MediaType.VIDEO
                    else -> true
                }
            }
        } else {
            val idSet = requestedIds.toSet()
            repository.items.value.filter { it.id in idSet }
        }

        val entries = matchedItems.mapNotNull { item ->
            val file = repository.getMediaFile(item)
            if (file.exists() && file.isFile) {
                MediaDownloadHelper.buildSafeDownloadName(item) to file
            } else {
                null
            }
        }

        if (entries.isEmpty()) {
            sendJson(output, 404, JSONObject().put("error", "No matching media files to download"))
            return
        }

        val day = java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(java.util.Date())
        val zipName = "AquaLume_水漾时光_${day}_${entries.size}项.zip"
        val disposition = MediaDownloadHelper.buildContentDisposition(zipName, "AquaLume_Album_$day")

        ArmsAnalytics.trackMediaDownload(
            mode = if (downloadAll) "zip_all" else "zip_selected",
            count = entries.size,
            totalBytes = entries.sumOf { it.second.length() }
        )

        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/zip\r\n")
            append("Content-Disposition: $disposition\r\n")
            append("Transfer-Encoding: chunked\r\n")
            append("Cache-Control: no-store\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.flush()

        val chunked = HttpChunkedOutputStream(output)
        MediaDownloadHelper.writeStoredZip(entries, chunked)
        chunked.finish()
    }

    private fun handleGetAiConfig(output: OutputStream) {
        val resp = JSONObject().apply {
            put("config", bailianSettings.current.toSafeJson())
            put("catalog", AigcStyleCatalog.toCatalogJson())
            put("jobs", aigcService.listJobsJson())
        }
        sendJson(output, 200, resp)
    }

    private fun handleUpdateAiConfig(output: OutputStream, json: JSONObject) {
        val updated = bailianSettings.updateFromJson(json)
        var verified = false
        var verifyMsg = if (updated.isConfigured) "百炼配置已保存" else "已清除 API Key"
        if (json.optBoolean("verify", false) && updated.isConfigured) {
            val (ok, msg) = aigcService.verifyConnection(updated.apiKey, updated.baseUrl)
            verified = ok
            verifyMsg = msg
        }
        ArmsAnalytics.trackBailianConfigSaved(
            hasCustomEndpoint = updated.baseUrl != com.guimi.photoframe.ai.BailianPayloadBuilder.DEFAULT_BASE_URL,
            verified = verified,
            autoDailyEnabled = updated.autoDailyScreensaverAi
        )
        (context.applicationContext as? PhotoFrameApp)?.syncAnalyticsProfile()
        sendJson(
            output,
            200,
            JSONObject().apply {
                put("ok", true)
                put("verified", verified)
                put("message", verifyMsg)
                put("config", updated.toSafeJson())
            }
        )
    }

    private fun handleTestAiConfig(output: OutputStream, json: JSONObject) {
        val rawKey = json.optString("apiKey", "").trim()
        val key = if (rawKey.isNotEmpty() && !rawKey.contains("••••")) rawKey else bailianSettings.current.apiKey
        val baseUrl = json.optString("baseUrl", "").trim().ifBlank { bailianSettings.current.baseUrl }
        val (ok, msg) = aigcService.verifyConnection(key, baseUrl)
        sendJson(output, 200, JSONObject().put("ok", ok).put("message", msg))
    }

    private fun handleAiGenerate(output: OutputStream, json: JSONObject) {
        val feature = json.optString("feature", "art_restyle").trim()
        val sourceItemId = json.optString("sourceItemId", "").trim()
        val secondItemId = json.optString("secondItemId", "").trim()
        val styleId = json.optString("styleId", "aqualume_atelier").trim()
        val moodId = json.optString("moodId", "gentle_breeze").trim()
        val customWish = json.optString("customWish", "").trim()
        val trigger = json.optString("trigger", "web_studio").trim().ifBlank { "web_studio" }

        if (feature == "poetic_caption") {
            val (caption, err) = aigcService.generatePoeticCaptionSync(sourceItemId, trigger)
            if (caption != null) {
                sendJson(output, 200, JSONObject().put("ok", true).put("caption", caption))
            } else {
                sendJson(output, 400, JSONObject().put("ok", false).put("error", err ?: "配文生成失败"))
            }
            return
        }

        val (job, err) = when (feature) {
            "art_restyle" -> aigcService.startArtRestyleJob(sourceItemId, styleId, customWish, trigger)
            "living_photo" -> aigcService.startLivingPhotoJob(sourceItemId, moodId, customWish, trigger)
            "reality_to_art" -> aigcService.startRealityToArtMorphJob(sourceItemId, styleId, customWish, trigger)
            "dual_morph" -> aigcService.startDualPhotoMorphJob(sourceItemId, secondItemId, customWish, trigger)
            else -> null to "未知的 AI 创作类型"
        }

        if (job != null) {
            sendJson(output, 200, JSONObject().put("ok", true).put("job", job.toJson()))
        } else {
            sendJson(output, 400, JSONObject().put("ok", false).put("error", err ?: "启动创作失败"))
        }
    }

    private fun handleControl(output: OutputStream, json: JSONObject) {
        val action = json.optString("action", "")
        when (action) {
            "next" -> controlBus.send(RemoteCommand.Next)
            "prev" -> controlBus.send(RemoteCommand.Previous)
            "togglePlay" -> controlBus.send(RemoteCommand.TogglePlayPause)
            "toggleNight" -> controlBus.send(RemoteCommand.ToggleNightStandby)
            "show" -> {
                val id = json.optString("id", "")
                if (id.isNotBlank()) controlBus.send(RemoteCommand.ShowItem(id))
            }
            "showQr" -> controlBus.send(RemoteCommand.ShowQrDialog)
            "screenOffNow" -> {
                controlBus.send(RemoteCommand.ScreenOffNow("manual"))
                if (ScreenPowerController.isDeviceAdminActive(context)) {
                    ScreenPowerController.tryLockScreenNow(context)
                }
            }
            "wakeScreenNow" -> {
                controlBus.send(RemoteCommand.WakeScreenNow("remote_web"))
                ScreenPowerController.wakeHardwareScreen(context, launchActivity = true, trigger = "remote_web")
            }
            "setSleepCountdown" -> {
                val mins = json.optInt("minutes", 0).coerceIn(0, 720)
                val targetMs = if (mins > 0) System.currentTimeMillis() + mins * 60_000L else 0L
                val updated = settings.update { it.copy(countdownOffAtMs = targetMs) }
                ArmsAnalytics.trackScreenOffScheduleUpdated(
                    enabled = updated.screenOffEnabled,
                    startTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffStartMinute),
                    endTime = ScreenOffScheduleCalculator.formatMinuteOfDay(updated.screenOffEndMinute),
                    daysMask = updated.screenOffDaysMask,
                    countdownMin = mins,
                    trigger = "web_ui"
                )
            }
            else -> {
                sendJson(output, 400, JSONObject().put("error", "Unknown action"))
                return
            }
        }
        sendJson(output, 200, JSONObject().put("ok", true))
    }

    private fun handleUpload(
        input: BufferedInputStream,
        output: OutputStream,
        headers: Map<String, String>,
        query: Map<String, String>
    ) {
        val contentType = headers["content-type"].orEmpty()
        var source = query["source"]?.takeIf { it.isNotBlank() }
            ?: headers["x-source"]?.takeIf { it.isNotBlank() }
            ?: "web"
        val queryCaption = query["caption"]?.trim().orEmpty()

        val savedItems = mutableListOf<MediaItem>()

        if (contentType.lowercase(Locale.US).startsWith("multipart/form-data")) {
            val boundary = extractBoundary(contentType)
            if (boundary.isNullOrBlank()) {
                sendJson(output, 400, JSONObject().put("error", "Missing multipart boundary"))
                return
            }
            val rawTemp = File.createTempFile("mp_raw_", ".tmp", context.cacheDir)
            try {
                FileOutputStream(rawTemp).use { fos ->
                    copyRequestBody(input, headers, fos)
                }
                val parsed = parseMultipartFile(rawTemp, boundary, source, queryCaption)
                savedItems.addAll(parsed.first)
                if (parsed.second != null) source = parsed.second!!
            } finally {
                rawTemp.delete()
            }
        } else {
            val rawTemp = File.createTempFile("raw_up_", ".tmp", context.cacheDir)
            try {
                FileOutputStream(rawTemp).use { fos ->
                    copyRequestBody(input, headers, fos)
                }
                val origName = query["filename"]
                    ?: extractFilenameFromDisposition(headers["content-disposition"])
                    ?: headers["x-filename"]
                if (rawTemp.length() > 0) {
                    val item = rawTemp.inputStream().use { ins ->
                        repository.saveUploadedStream(ins, origName, contentType, source, caption = queryCaption, emitEvent = false)
                    }
                    if (item != null) savedItems.add(item)
                }
            } finally {
                rawTemp.delete()
            }
        }

        if (savedItems.isNotEmpty()) {
            repository.emitBatchEvent(savedItems, source)
            ArmsAnalytics.trackMediaUpload(
                source = source,
                count = savedItems.size,
                totalBytes = savedItems.sumOf { it.sizeBytes },
                hasVideo = savedItems.any { it.mediaType == MediaType.VIDEO }
            )
            (context.applicationContext as? PhotoFrameApp)?.syncAnalyticsProfile()
        }

        val arr = JSONArray()
        savedItems.forEach { arr.put(it.toJson()) }
        sendJson(
            output,
            200,
            JSONObject()
                .put("ok", true)
                .put("count", savedItems.size)
                .put("items", arr)
        )
    }

    /**
     * Streams a multipart file on disk into individual saved media items without loading huge files into RAM.
     */
    private fun parseMultipartFile(
        file: File,
        boundary: String,
        defaultSource: String,
        defaultCaption: String
    ): Pair<List<MediaItem>, String?> {
        val boundaryBytes = "--$boundary".toByteArray(Charsets.ISO_8859_1)
        val saved = mutableListOf<MediaItem>()
        var detectedSource: String? = null
        var detectedCaption: String = defaultCaption

        val fileLen = file.length()
        if (fileLen <= boundaryBytes.size) return saved to null

        val offsets = findAllOccurrences(file, boundaryBytes)
        if (offsets.size < 2) return saved to null

        java.io.RandomAccessFile(file, "r").use { raf ->
            for (i in 0 until offsets.size - 1) {
                var partStart = offsets[i] + boundaryBytes.size
                var partEnd = offsets[i + 1]

                // Skip trailing CRLF before next boundary
                if (partEnd >= 2) {
                    raf.seek(partEnd - 2)
                    val b1 = raf.read()
                    val b2 = raf.read()
                    if (b1 == '\r'.code && b2 == '\n'.code) {
                        partEnd -= 2
                    } else if (b2 == '\n'.code) {
                        partEnd -= 1
                    }
                }

                // Skip CRLF right after boundary
                raf.seek(partStart)
                val c1 = raf.read()
                if (c1 == '-'.code) continue // closing "--"
                if (c1 == '\r'.code) {
                    val c2 = raf.read()
                    partStart += if (c2 == '\n'.code) 2 else 1
                } else if (c1 == '\n'.code) {
                    partStart += 1
                }

                if (partStart >= partEnd) continue

                // Read part headers until \r\n\r\n (bounded to 16KB)
                raf.seek(partStart)
                val headerScanLen = (partEnd - partStart).coerceAtMost(16384L).toInt()
                val headerBuf = ByteArray(headerScanLen)
                raf.readFully(headerBuf)
                val headerSepIdx = indexOfCrlfCrlf(headerBuf)
                if (headerSepIdx < 0) continue

                val headerText = String(headerBuf, 0, headerSepIdx, Charsets.UTF_8)
                val bodyStart = partStart + headerSepIdx + 4
                val bodyLen = partEnd - bodyStart
                if (bodyLen <= 0) continue

                var fieldName: String? = null
                var fileName: String? = null
                var partMime: String? = null
                for (line in headerText.split("\r\n")) {
                    val lower = line.lowercase(Locale.US)
                    if (lower.startsWith("content-disposition:")) {
                        fieldName = extractParam(line, "name")
                        fileName = extractFilenameFromDisposition(line)
                    } else if (lower.startsWith("content-type:")) {
                        partMime = line.substringAfter(':').trim()
                    }
                }

                if (fieldName == "source" && fileName == null && bodyLen < 64) {
                    raf.seek(bodyStart)
                    val sBytes = ByteArray(bodyLen.toInt())
                    raf.readFully(sBytes)
                    detectedSource = String(sBytes, Charsets.UTF_8).trim().ifBlank { null }
                    continue
                }
                if (fieldName == "caption" && fileName == null && bodyLen < 512) {
                    raf.seek(bodyStart)
                    val cBytes = ByteArray(bodyLen.toInt())
                    raf.readFully(cBytes)
                    detectedCaption = String(cBytes, Charsets.UTF_8).trim()
                    continue
                }

                if (fileName != null || (partMime != null && !partMime.startsWith("text/"))) {
                    val partStream = BoundedRafInputStream(raf, bodyStart, bodyLen)
                    val item = repository.saveUploadedStream(
                        partStream,
                        fileName,
                        partMime,
                        detectedSource ?: defaultSource,
                        caption = detectedCaption,
                        emitEvent = false
                    )
                    if (item != null) saved.add(item)
                }
            }
        }
        return saved to detectedSource
    }

    private class BoundedRafInputStream(
        private val raf: java.io.RandomAccessFile,
        startOffset: Long,
        private var remaining: Long
    ) : InputStream() {
        init {
            raf.seek(startOffset)
        }

        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = raf.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val n = raf.read(b, off, toRead)
            if (n > 0) remaining -= n
            return n
        }
    }

    private fun findAllOccurrences(file: File, needle: ByteArray): List<Long> {
        val result = mutableListOf<Long>()
        val chunkSize = 256 * 1024
        val overlap = needle.size - 1
        val buf = ByteArray(chunkSize + overlap)
        var filePos = 0L
        var carried = 0
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf, carried, chunkSize)
                if (read <= 0) break
                val total = carried + read
                val limit = total - needle.size
                var i = 0
                while (i <= limit) {
                    if (buf[i] == needle[0]) {
                        var match = true
                        for (j in 1 until needle.size) {
                            if (buf[i + j] != needle[j]) {
                                match = false
                                break
                            }
                        }
                        if (match) {
                            result.add(filePos - carried + i)
                            i += needle.size
                            continue
                        }
                    }
                    i++
                }
                filePos += read
                carried = minOf(overlap, total)
                System.arraycopy(buf, total - carried, buf, 0, carried)
            }
        }
        return result
    }

    private fun indexOfCrlfCrlf(buf: ByteArray): Int {
        for (i in 0..buf.size - 4) {
            if (buf[i] == '\r'.code.toByte() &&
                buf[i + 1] == '\n'.code.toByte() &&
                buf[i + 2] == '\r'.code.toByte() &&
                buf[i + 3] == '\n'.code.toByte()
            ) {
                return i
            }
        }
        return -1
    }

    private fun copyRequestBody(input: BufferedInputStream, headers: Map<String, String>, out: OutputStream) {
        val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
        val buf = ByteArray(65536)
        if (isChunked) {
            while (true) {
                val sizeLine = readAsciiLine(input)?.trim() ?: break
                val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
                if (chunkSize == 0) {
                    // consume trailing headers/CRLF
                    while (true) {
                        val trailer = readAsciiLine(input) ?: break
                        if (trailer.isEmpty()) break
                    }
                    break
                }
                var remaining = chunkSize
                while (remaining > 0) {
                    val read = input.read(buf, 0, minOf(buf.size, remaining))
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    remaining -= read
                }
                readAsciiLine(input) // consume CRLF after chunk
            }
        } else {
            val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
            var remaining = contentLength
            while (remaining > 0) {
                val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
        }
    }

    private fun readBodyToByteArray(
        input: BufferedInputStream,
        headers: Map<String, String>,
        maxBytes: Int
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val limitedOut = object : OutputStream() {
            var count = 0
            override fun write(b: Int) {
                if (count < maxBytes) {
                    baos.write(b)
                    count++
                }
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                val allowed = minOf(len, maxBytes - count)
                if (allowed > 0) {
                    baos.write(b, off, allowed)
                    count += allowed
                }
            }
        }
        copyRequestBody(input, headers, limitedOut)
        return baos.toByteArray()
    }

    private fun serveAsset(
        output: OutputStream,
        assetPath: String,
        contentType: String,
        headOnly: Boolean = false,
        cacheControl: String = "no-cache"
    ) {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: $cacheControl\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (!headOnly) output.write(bytes)
        output.flush()
    }

    private fun serveShortcutAsset(
        output: OutputStream,
        assetPath: String,
        downloadFileName: String,
        headOnly: Boolean = false
    ) {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val encodedName = URLEncoder.encode(downloadFileName, "UTF-8").replace("+", "%20")
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Disposition: attachment; filename=\"GuimiFrame.shortcut\"; filename*=UTF-8''$encodedName\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (!headOnly) output.write(bytes)
        output.flush()
    }

    private fun streamFile(
        output: OutputStream,
        file: File,
        contentType: String,
        rangeHeader: String?,
        cacheControl: String,
        headOnly: Boolean = false,
        contentDisposition: String? = null
    ) {
        val total = file.length()
        var start = 0L
        var end = total - 1
        var status = "200 OK"
        var isPartial = false

        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
            val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val startStr = spec.substring(0, dash).trim()
                val endStr = spec.substring(dash + 1).trim()
                if (startStr.isNotEmpty()) {
                    start = startStr.toLongOrNull()?.coerceIn(0, total - 1) ?: 0L
                    end = if (endStr.isNotEmpty()) endStr.toLongOrNull()?.coerceIn(start, total - 1) ?: (total - 1) else (total - 1)
                    status = "206 Partial Content"
                    isPartial = true
                }
            }
        }

        val length = (end - start + 1).coerceAtLeast(0L)
        val header = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: $contentType\r\n")
            if (!contentDisposition.isNullOrBlank()) {
                append("Content-Disposition: $contentDisposition\r\n")
            }
            append("Accept-Ranges: bytes\r\n")
            if (isPartial) {
                append("Content-Range: bytes $start-$end/$total\r\n")
            }
            append("Content-Length: $length\r\n")
            append("Cache-Control: $cacheControl\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))

        if (!headOnly) {
            java.io.RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(65536)
                var remaining = length
                while (remaining > 0) {
                    val read = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    remaining -= read
                }
            }
        }
        output.flush()
    }

    private fun sendJson(output: OutputStream, code: Int, json: JSONObject) {
        val reason = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        sendText(output, code, reason, "application/json; charset=utf-8", json.toString())
    }

    private fun sendText(output: OutputStream, code: Int, reason: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type, X-Source, X-Filename\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (bytes.isNotEmpty()) output.write(bytes)
        output.flush()
    }

    private fun readAsciiLine(input: InputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var prev = -1
        var any = false
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (any) baos.toString("UTF-8") else null
            }
            any = true
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val end = if (bytes.isNotEmpty() && prev == '\r'.code) bytes.size - 1 else bytes.size
                return String(bytes, 0, end, Charsets.UTF_8)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
                val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
                map[k] = v
            }
        }
        return map
    }

    private fun extractBoundary(contentType: String): String? {
        for (part in contentType.split(';')) {
            val trimmed = part.trim()
            if (trimmed.lowercase(Locale.US).startsWith("boundary=")) {
                return trimmed.substringAfter('=').trim().trim('"')
            }
        }
        return null
    }

    private fun extractParam(header: String, key: String): String? {
        val regex = Regex("""\b$key="([^"]*)"""", RegexOption.IGNORE_CASE)
        return regex.find(header)?.groupValues?.getOrNull(1)
    }

    private fun extractFilenameFromDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Regex = Regex("""filename\*=UTF-8''([^;\r\n]+)""", RegexOption.IGNORE_CASE)
        utf8Regex.find(header)?.groupValues?.getOrNull(1)?.let { encoded ->
            return runCatching { URLDecoder.decode(encoded.trim().trim('"'), "UTF-8") }.getOrNull()
        }
        return extractParam(header, "filename")
    }
}
