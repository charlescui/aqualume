package com.guimi.photoframe.server

import com.guimi.photoframe.data.MediaItem
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure, unit-testable helper for consumer-friendly photo/video downloads and
 * zero-recompression (STORED) streaming ZIP archive creation.
 */
object MediaDownloadHelper {

    private val GENERIC_NAMES = setOf(
        "upload", "image", "photo", "video", "file", "media", "blob", "attachment"
    )

    private val INTERNAL_FILE_PATTERN = Regex("""^\d{10,}_[a-f0-9]{8,}\.[a-z0-9]+$""", RegexOption.IGNORE_CASE)

    /**
     * Produces a clean, readable filename safe for Content-Disposition and ZIP archives.
     */
    fun buildSafeDownloadName(item: MediaItem): String {
        val ext = item.fileName.substringAfterLast('.', "").lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]"), "")
            .ifBlank { "jpg" }

        val rawOrig = item.originalName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("""["\r\n\t:*?<>|]"""), "_")
            .trim()
            .trim('.')

        val origStem = rawOrig.substringBeforeLast('.', rawOrig).trim()
        val isGeneric = rawOrig.isBlank() ||
            rawOrig.equals(item.fileName, ignoreCase = true) ||
            INTERNAL_FILE_PATTERN.matches(rawOrig) ||
            origStem.lowercase(Locale.US) in GENERIC_NAMES

        if (isGeneric) {
            val ts = if (item.takenAt > 946684800000L) item.takenAt else item.addedAt
            val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(ts))
            val shortId = item.id.take(6).ifBlank { "photo" }
            return "AquaLume_${day}_$shortId.$ext"
        }

        val hasExt = rawOrig.contains('.') && rawOrig.substringAfterLast('.').length in 2..5
        val normalized = if (hasExt) rawOrig else "$rawOrig.$ext"
        return if (normalized.length > 96) {
            val stem = normalized.substringBeforeLast('.').take(84)
            "$stem.$ext"
        } else {
            normalized
        }
    }

    /**
     * Builds an RFC 6266 / RFC 5987 Content-Disposition attachment header with both
     * safe ASCII fallback and full UTF-8 filename* support (for iOS Safari & Android Chrome).
     */
    fun buildContentDisposition(fileName: String, asciiFallbackPrefix: String = "AquaLume_Photo"): String {
        val clean = fileName.replace(Regex("""["\r\n\\/]"""), "_").trim().ifBlank { "$asciiFallbackPrefix.jpg" }
        val ext = clean.substringAfterLast('.', "").replace(Regex("[^a-zA-Z0-9]"), "")
        val asciiCandidate = clean.replace(Regex("[^a-zA-Z0-9._\\- ()]"), "").trim().trim('.')
        val asciiName = if (asciiCandidate.length >= 3 && asciiCandidate.any { it.isLetterOrDigit() }) {
            asciiCandidate
        } else {
            if (ext.isNotEmpty()) "$asciiFallbackPrefix.$ext" else asciiFallbackPrefix
        }
        val encodedUtf8 = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        return "attachment; filename=\"$asciiName\"; filename*=UTF-8''$encodedUtf8"
    }

    /**
     * Ensures unique entry names (case-insensitive for iOS/macOS Files compatibility) inside a ZIP.
     */
    fun deduplicateEntryName(candidate: String, usedLower: MutableSet<String>): String {
        val clean = candidate.replace('/', '_').replace('\\', '_').trim().ifBlank { "photo.jpg" }
        if (usedLower.add(clean.lowercase(Locale.US))) return clean

        val dot = clean.lastIndexOf('.')
        val stem = if (dot > 0) clean.substring(0, dot) else clean
        val ext = if (dot > 0) clean.substring(dot) else ""
        var counter = 2
        while (true) {
            val next = "$stem ($counter)$ext"
            if (usedLower.add(next.lowercase(Locale.US))) return next
            counter++
        }
    }

    /**
     * Writes files into a standard UTF-8 ZIP archive using STORED (uncompressed) entries.
     * Ideal for JPEG/HEIC/PNG/MP4/MOV because it preserves lossless originals at full Wi-Fi speed
     * with near-zero CPU overhead and minimal memory usage.
     */
    fun writeStoredZip(entries: List<Pair<String, File>>, output: OutputStream) {
        val usedLower = mutableSetOf<String>()
        val buf = ByteArray(64 * 1024)
        ZipOutputStream(output, StandardCharsets.UTF_8).use { zos ->
            for ((desiredName, file) in entries) {
                if (!file.exists() || !file.isFile) continue
                val entryName = deduplicateEntryName(desiredName, usedLower)
                val size = file.length()
                val crc = computeCrc32(file, buf)
                val entry = ZipEntry(entryName).apply {
                    method = ZipEntry.STORED
                    this.size = size
                    this.compressedSize = size
                    this.crc = crc
                    this.time = file.lastModified()
                }
                zos.putNextEntry(entry)
                FileInputStream(file).use { fis ->
                    while (true) {
                        val read = fis.read(buf)
                        if (read <= 0) break
                        zos.write(buf, 0, read)
                    }
                }
                zos.closeEntry()
            }
            zos.finish()
        }
    }

    private fun computeCrc32(file: File, buf: ByteArray): Long {
        val crc = CRC32()
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                crc.update(buf, 0, read)
            }
        }
        return crc.value
    }

    /**
     * Parses requested media IDs from query string, form-urlencoded body, or JSON body.
     */
    fun parseRequestedIds(rawBody: String, contentType: String, query: Map<String, String>): Pair<Boolean, List<String>> {
        if (query["all"] == "1" || query["all"].equals("true", ignoreCase = true)) {
            return true to emptyList()
        }
        val queryIds = query["ids"]
        if (!queryIds.isNullOrBlank()) {
            return false to splitIds(queryIds)
        }
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return false to emptyList()

        if (contentType.contains("application/json", ignoreCase = true) || trimmed.startsWith("{")) {
            val allMatch = Regex(""""all"\s*:\s*true""").containsMatchIn(trimmed)
            if (allMatch) return true to emptyList()
            val ids = mutableListOf<String>()
            val arrayMatch = Regex(""""ids"\s*:\s*\[([^\]]*)]""").find(trimmed)
            if (arrayMatch != null) {
                Regex(""""([^"]+)"""").findAll(arrayMatch.groupValues[1]).forEach { m ->
                    val v = m.groupValues[1].trim()
                    if (v.isNotEmpty()) ids.add(v)
                }
            }
            return false to ids
        }

        // application/x-www-form-urlencoded (e.g. from native browser <form> submit)
        val params = mutableMapOf<String, String>()
        for (pair in trimmed.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = runCatching { java.net.URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
                val v = runCatching { java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
                params[k] = v
            }
        }
        if (params["all"] == "1" || params["all"].equals("true", ignoreCase = true)) {
            return true to emptyList()
        }
        return false to splitIds(params["ids"].orEmpty())
    }

    private fun splitIds(csv: String): List<String> =
        csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

/**
 * Buffered HTTP/1.1 Transfer-Encoding: chunked writer for streaming arbitrarily large
 * ZIP archives directly to iOS Safari / Android Chrome without extra disk copies.
 */
class HttpChunkedOutputStream(
    private val downstream: OutputStream,
    chunkBufferSize: Int = 64 * 1024
) : OutputStream() {

    private val buffer = ByteArray(chunkBufferSize)
    private var buffered = 0
    private var finished = false

    override fun write(b: Int) {
        if (buffered >= buffer.size) flushChunk()
        buffer[buffered++] = b.toByte()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        var offset = off
        var remaining = len
        while (remaining > 0) {
            val space = buffer.size - buffered
            val toCopy = minOf(space, remaining)
            System.arraycopy(b, offset, buffer, buffered, toCopy)
            buffered += toCopy
            offset += toCopy
            remaining -= toCopy
            if (buffered >= buffer.size) flushChunk()
        }
    }

    override fun flush() {
        flushChunk()
        downstream.flush()
    }

    fun finish() {
        if (finished) return
        finished = true
        flushChunk()
        downstream.write("0\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
        downstream.flush()
    }

    override fun close() {
        finish()
    }

    private fun flushChunk() {
        if (buffered <= 0) return
        val header = "${Integer.toHexString(buffered)}\r\n".toByteArray(StandardCharsets.US_ASCII)
        downstream.write(header)
        downstream.write(buffer, 0, buffered)
        downstream.write("\r\n".toByteArray(StandardCharsets.US_ASCII))
        buffered = 0
    }
}
