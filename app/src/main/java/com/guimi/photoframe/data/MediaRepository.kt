package com.guimi.photoframe.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID

class MediaRepository(private val context: Context) {

    companion object {
        private const val TAG = "MediaRepository"
        private const val THUMB_MAX_SIDE = 520
    }

    private val albumDir: File = File(context.getExternalFilesDir(null), "album").apply { mkdirs() }
    private val thumbDir: File = File(context.cacheDir, "thumbs").apply { mkdirs() }
    private val indexFile: File = File(albumDir, "index.json")
    private val lock = Any()

    private val _items = MutableStateFlow<List<MediaItem>>(emptyList())
    val items: StateFlow<List<MediaItem>> = _items.asStateFlow()

    private val _incomingEvents = MutableSharedFlow<IncomingMediaEvent>(extraBufferCapacity = 32)
    val incomingEvents: SharedFlow<IncomingMediaEvent> = _incomingEvents.asSharedFlow()

    init {
        loadIndex()
    }

    fun getMediaFile(item: MediaItem): File = File(albumDir, item.fileName)

    fun getMediaFileById(id: String): Pair<MediaItem, File>? {
        val item = _items.value.firstOrNull { it.id == id } ?: return null
        val file = getMediaFile(item)
        return if (file.exists()) item to file else null
    }

    fun getThumbnailFile(id: String): File? {
        val item = _items.value.firstOrNull { it.id == id } ?: return null
        val thumb = File(thumbDir, "$id.jpg")
        if (thumb.exists() && thumb.length() > 0) return thumb
        val mediaFile = getMediaFile(item)
        if (!mediaFile.exists()) return null
        return generateThumbnail(item, mediaFile, thumb)
    }

    fun saveUploadedBytes(
        bytes: ByteArray,
        originalName: String?,
        declaredMime: String?,
        source: String,
        caption: String = "",
        emitEvent: Boolean = true,
        aiStyleName: String = "",
        aiOriginId: String = ""
    ): MediaItem? {
        if (bytes.isEmpty()) return null
        val tempFile = File.createTempFile("upload_", ".tmp", context.cacheDir)
        try {
            FileOutputStream(tempFile).use { it.write(bytes) }
            return ingestTempFile(tempFile, originalName, declaredMime, source, caption, emitEvent, aiStyleName, aiOriginId)
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun saveUploadedStream(
        inputStream: InputStream,
        originalName: String?,
        declaredMime: String?,
        source: String,
        caption: String = "",
        emitEvent: Boolean = true,
        aiStyleName: String = "",
        aiOriginId: String = ""
    ): MediaItem? {
        val tempFile = File.createTempFile("upload_", ".tmp", context.cacheDir)
        try {
            FileOutputStream(tempFile).use { out ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = inputStream.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    total += read
                }
                if (total <= 0L) return null
            }
            return ingestTempFile(tempFile, originalName, declaredMime, source, caption, emitEvent, aiStyleName, aiOriginId)
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun updateMetadata(id: String, isFavorite: Boolean? = null, caption: String? = null): MediaItem? {
        synchronized(lock) {
            val current = _items.value
            var updatedItem: MediaItem? = null
            val nextList = current.map { item ->
                if (item.id == id) {
                    item.copy(
                        isFavorite = isFavorite ?: item.isFavorite,
                        caption = caption?.trim()?.take(120) ?: item.caption
                    ).also { updatedItem = it }
                } else {
                    item
                }
            }
            if (updatedItem != null) {
                _items.value = nextList
                saveIndexLocked(nextList)
            }
            return updatedItem
        }
    }

    fun toggleFavorite(id: String): MediaItem? {
        val cur = _items.value.firstOrNull { it.id == id } ?: return null
        return updateMetadata(id, isFavorite = !cur.isFavorite)
    }

    fun emitBatchEvent(items: List<MediaItem>, source: String) {
        if (items.isNotEmpty()) {
            _incomingEvents.tryEmit(IncomingMediaEvent(items, source))
        }
    }

    private fun ingestTempFile(
        tempFile: File,
        originalName: String?,
        declaredMime: String?,
        source: String,
        caption: String,
        emitEvent: Boolean,
        aiStyleName: String = "",
        aiOriginId: String = ""
    ): MediaItem? {
        val header = ByteArray(64)
        val headerLen = tempFile.inputStream().use { it.read(header) }.coerceAtLeast(0)
        val detected = detectFormat(header, headerLen, originalName, declaredMime)
        if (detected == null) {
            Log.w(TAG, "Unsupported file skipped: name=$originalName mime=$declaredMime")
            return null
        }

        val (ext, mime, mediaType) = detected
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val now = System.currentTimeMillis()
        val fileName = "${now}_$id.$ext"
        val destFile = File(albumDir, fileName)

        if (!tempFile.renameTo(destFile)) {
            tempFile.copyTo(destFile, overwrite = true)
            tempFile.delete()
        }

        val probe = probeMedia(destFile, mediaType, now)
        val orientation = classifyOrientation(probe.width, probe.height)
        val safeOriginalName = originalName?.takeIf { it.isNotBlank() } ?: fileName

        val item = MediaItem(
            id = id,
            fileName = fileName,
            originalName = safeOriginalName,
            mimeType = mime,
            mediaType = mediaType,
            width = probe.width,
            height = probe.height,
            orientation = orientation,
            durationMs = probe.durationMs,
            sizeBytes = destFile.length(),
            addedAt = now,
            takenAt = probe.takenAt,
            source = source,
            isFavorite = false,
            caption = caption.trim().take(120),
            aiStyleName = aiStyleName.trim().take(32),
            aiOriginId = aiOriginId.trim()
        )

        generateThumbnail(item, destFile, File(thumbDir, "$id.jpg"))

        synchronized(lock) {
            val updated = listOf(item) + _items.value
            _items.value = updated
            saveIndexLocked(updated)
        }

        if (emitEvent) {
            _incomingEvents.tryEmit(IncomingMediaEvent(listOf(item), source))
        }
        Log.i(TAG, "Saved media: id=$id type=$mediaType ${probe.width}x${probe.height} $orientation source=$source size=${item.sizeBytes}")
        return item
    }

    fun deleteById(id: String): Boolean = deleteByIds(listOf(id)) > 0

    fun deleteByIds(ids: Collection<String>): Int {
        val idSet = ids.toSet()
        if (idSet.isEmpty()) return 0
        var removedCount = 0
        synchronized(lock) {
            val current = _items.value
            val remaining = mutableListOf<MediaItem>()
            for (item in current) {
                if (item.id in idSet) {
                    getMediaFile(item).delete()
                    File(thumbDir, "${item.id}.jpg").delete()
                    removedCount++
                } else {
                    remaining.add(item)
                }
            }
            if (removedCount > 0) {
                _items.value = remaining
                saveIndexLocked(remaining)
            }
        }
        return removedCount
    }

    fun totalSizeBytes(): Long = _items.value.sumOf { it.sizeBytes }

    private fun loadIndex() {
        synchronized(lock) {
            val loaded = mutableListOf<MediaItem>()
            if (indexFile.exists()) {
                try {
                    val text = indexFile.readText(Charsets.UTF_8)
                    val arr = JSONArray(text)
                    for (i in 0 until arr.length()) {
                        val item = MediaItem.fromJson(arr.getJSONObject(i))
                        if (File(albumDir, item.fileName).exists()) {
                            loaded.add(item)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed reading index.json", e)
                }
            }
            val knownFiles = loaded.map { it.fileName }.toSet()
            albumDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name != "index.json" && file.name !in knownFiles) {
                    val header = ByteArray(64)
                    val len = runCatching { file.inputStream().use { it.read(header) } }.getOrDefault(0)
                    val detected = detectFormat(header, len.coerceAtLeast(0), file.name, null)
                    if (detected != null) {
                        val probe = probeMedia(file, detected.third, file.lastModified())
                        loaded.add(
                            MediaItem(
                                id = UUID.randomUUID().toString().replace("-", "").take(16),
                                fileName = file.name,
                                originalName = file.name,
                                mimeType = detected.second,
                                mediaType = detected.third,
                                width = probe.width,
                                height = probe.height,
                                orientation = classifyOrientation(probe.width, probe.height),
                                durationMs = probe.durationMs,
                                sizeBytes = file.length(),
                                addedAt = file.lastModified(),
                                takenAt = probe.takenAt,
                                source = "local"
                            )
                        )
                    }
                }
            }
            loaded.sortByDescending { it.addedAt }
            _items.value = loaded
            saveIndexLocked(loaded)
        }
    }

    private fun saveIndexLocked(list: List<MediaItem>) {
        try {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            val tmp = File(albumDir, "index.json.tmp")
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            tmp.renameTo(indexFile)
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving index.json", e)
        }
    }

    private data class ProbeResult(
        val width: Int,
        val height: Int,
        val durationMs: Long,
        val takenAt: Long
    )

    private fun probeMedia(file: File, mediaType: MediaType, fallbackTime: Long): ProbeResult {
        return if (mediaType == MediaType.VIDEO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                var w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                var h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (rot == 90 || rot == 270) {
                    val tmp = w; w = h; h = tmp
                }
                ProbeResult(w.coerceAtLeast(1), h.coerceAtLeast(1), dur, fallbackTime)
            } catch (e: Exception) {
                Log.w(TAG, "Video probe failed: ${file.name}", e)
                ProbeResult(1920, 1080, 0L, fallbackTime)
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            var takenAt = fallbackTime
            try {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                var w = opts.outWidth
                var h = opts.outHeight
                var swappedByExif = false
                try {
                    val exif = ExifInterface(file.absolutePath)
                    val orient = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                    if (orient == ExifInterface.ORIENTATION_ROTATE_90 ||
                        orient == ExifInterface.ORIENTATION_ROTATE_270 ||
                        orient == ExifInterface.ORIENTATION_TRANSPOSE ||
                        orient == ExifInterface.ORIENTATION_TRANSVERSE
                    ) {
                        val tmp = w; w = h; h = tmp
                        swappedByExif = true
                    }
                    val dateStr = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                        ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    if (!dateStr.isNullOrBlank()) {
                        runCatching {
                            val parsed = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(dateStr)
                            if (parsed != null && parsed.time > 946684800000L) {
                                takenAt = parsed.time
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                if (w <= 0 || h <= 0) {
                    val src = ImageDecoder.createSource(file)
                    ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                        w = info.size.width
                        h = info.size.height
                        decoder.setTargetSampleSize(8)
                    }.recycle()
                } else if (!swappedByExif && file.extension.equals("heic", ignoreCase = true)) {
                    runCatching {
                        val src = ImageDecoder.createSource(file)
                        val bmp = ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                            decoder.setTargetSampleSize(16)
                        }
                        if ((bmp.width > bmp.height) != (w > h)) {
                            val tmp = w; w = h; h = tmp
                        }
                        bmp.recycle()
                    }
                }
                ProbeResult(w.coerceAtLeast(1), h.coerceAtLeast(1), 0L, takenAt)
            } catch (e: Exception) {
                Log.w(TAG, "Photo probe failed: ${file.name}", e)
                ProbeResult(1920, 1080, 0L, fallbackTime)
            }
        }
    }

    private fun detectFormat(
        header: ByteArray,
        len: Int,
        originalName: String?,
        declaredMime: String?
    ): Triple<String, String, MediaType>? {
        if (len >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
            return Triple("jpg", "image/jpeg", MediaType.PHOTO)
        }
        if (len >= 8 && header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        ) {
            return Triple("png", "image/png", MediaType.PHOTO)
        }
        if (len >= 6 && String(header, 0, 6, Charsets.US_ASCII).startsWith("GIF8")) {
            return Triple("gif", "image/gif", MediaType.PHOTO)
        }
        if (len >= 12 &&
            String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WEBP"
        ) {
            return Triple("webp", "image/webp", MediaType.PHOTO)
        }
        if (len >= 12 && String(header, 4, 4, Charsets.US_ASCII) == "ftyp") {
            val brand = String(header, 8, 4, Charsets.US_ASCII).lowercase(Locale.US)
            val rest = if (len >= 24) String(header, 8, (len - 8).coerceAtMost(32), Charsets.US_ASCII).lowercase(Locale.US) else brand
            if (brand in setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1") ||
                rest.contains("heic") || rest.contains("heix") || rest.contains("mif1")
            ) {
                return Triple("heic", "image/heic", MediaType.PHOTO)
            }
            if (brand.startsWith("qt")) {
                return Triple("mov", "video/quicktime", MediaType.VIDEO)
            }
            return Triple("mp4", "video/mp4", MediaType.VIDEO)
        }
        if (len >= 4 && header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
        ) {
            return Triple("webm", "video/webm", MediaType.VIDEO)
        }

        val ext = originalName?.substringAfterLast('.', "")?.lowercase(Locale.US) ?: ""
        val mime = declaredMime?.lowercase(Locale.US)?.substringBefore(';')?.trim() ?: ""
        return when {
            ext in setOf("jpg", "jpeg") || mime == "image/jpeg" -> Triple("jpg", "image/jpeg", MediaType.PHOTO)
            ext == "png" || mime == "image/png" -> Triple("png", "image/png", MediaType.PHOTO)
            ext in setOf("heic", "heif") || mime in setOf("image/heic", "image/heif") -> Triple("heic", "image/heic", MediaType.PHOTO)
            ext == "webp" || mime == "image/webp" -> Triple("webp", "image/webp", MediaType.PHOTO)
            ext == "gif" || mime == "image/gif" -> Triple("gif", "image/gif", MediaType.PHOTO)
            ext == "mov" || mime == "video/quicktime" -> Triple("mov", "video/quicktime", MediaType.VIDEO)
            ext in setOf("mp4", "m4v") || mime == "video/mp4" -> Triple("mp4", "video/mp4", MediaType.VIDEO)
            ext == "webm" || mime == "video/webm" -> Triple("webm", "video/webm", MediaType.VIDEO)
            mime.startsWith("image/") -> Triple("jpg", mime, MediaType.PHOTO)
            mime.startsWith("video/") -> Triple("mp4", mime, MediaType.VIDEO)
            else -> null
        }
    }

    private fun classifyOrientation(width: Int, height: Int): MediaOrientation {
        if (width <= 0 || height <= 0) return MediaOrientation.LANDSCAPE
        val ratio = width.toFloat() / height.toFloat()
        return when {
            ratio < 0.88f -> MediaOrientation.PORTRAIT
            ratio > 1.14f -> MediaOrientation.LANDSCAPE
            else -> MediaOrientation.SQUARE
        }
    }

    private fun generateThumbnail(item: MediaItem, sourceFile: File, destThumb: File): File? {
        return try {
            val bitmap: Bitmap? = if (item.mediaType == MediaType.VIDEO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(sourceFile.absolutePath)
                    retriever.getScaledFrameAtTime(
                        500_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        THUMB_MAX_SIDE,
                        THUMB_MAX_SIDE
                    ) ?: retriever.frameAtTime
                } finally {
                    runCatching { retriever.release() }
                }
            } else {
                val src = ImageDecoder.createSource(sourceFile)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val maxDim = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
                    if (maxDim > THUMB_MAX_SIDE) {
                        val scale = THUMB_MAX_SIDE.toFloat() / maxDim
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1)
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }
            if (bitmap != null) {
                val scaled = scaleDownIfNeeded(bitmap, THUMB_MAX_SIDE)
                FileOutputStream(destThumb).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 84, out)
                }
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()
                destThumb
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Thumbnail generation failed for ${item.fileName}: ${e.message}")
            null
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxSide: Int): Bitmap {
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim <= maxSide) return bitmap
        val scale = maxSide.toFloat() / maxDim
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }
}
