package com.guimi.photoframe.server

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.guimi.photoframe.PhotoFrameApp
import com.guimi.photoframe.analytics.ArmsAnalytics
import com.guimi.photoframe.data.MediaItem
import com.guimi.photoframe.data.MediaRepository
import com.guimi.photoframe.util.NetworkUtils
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * RFC 8010 / 8011 + Apple AirPrint IPP/1.1 & IPP/2.0 receiver listening on port 8631.
 * Allows iPhones on the same Wi-Fi to share photos via native Share -> Print -> "闺蜜机相册"
 * with zero client app installation and zero configuration.
 */
class AirPrintServer(
    private val context: Context,
    private val repository: MediaRepository,
    private val port: Int = NetworkUtils.AIRPRINT_PORT
) {

    companion object {
        private const val TAG = "AirPrintServer"

        // IPP Operation IDs
        private const val OP_PRINT_JOB = 0x0002
        private const val OP_VALIDATE_JOB = 0x0004
        private const val OP_CREATE_JOB = 0x0005
        private const val OP_SEND_DOCUMENT = 0x0006
        private const val OP_CANCEL_JOB = 0x0008
        private const val OP_GET_JOB_ATTRIBUTES = 0x0009
        private const val OP_GET_JOBS = 0x000A
        private const val OP_GET_PRINTER_ATTRIBUTES = 0x000B
        private const val OP_IDENTIFY_PRINTER = 0x003C

        // IPP Status Codes
        private const val STATUS_OK = 0x0000
        private const val STATUS_CLIENT_BAD_REQUEST = 0x0400

        // IPP Delimiter Tags
        private const val TAG_OPERATION_ATTRIBUTES = 0x01
        private const val TAG_JOB_ATTRIBUTES = 0x02
        private const val TAG_END_OF_ATTRIBUTES = 0x03
        private const val TAG_PRINTER_ATTRIBUTES = 0x04

        // IPP Value Tags
        private const val TAG_INTEGER = 0x21
        private const val TAG_BOOLEAN = 0x22
        private const val TAG_ENUM = 0x23
        private const val TAG_RESOLUTION = 0x32
        private const val TAG_RANGE_OF_INT = 0x33
        private const val TAG_BEG_COLLECTION = 0x34
        private const val TAG_END_COLLECTION = 0x37
        private const val TAG_TEXT_WITHOUT_LANG = 0x41
        private const val TAG_NAME_WITHOUT_LANG = 0x42
        private const val TAG_KEYWORD = 0x44
        private const val TAG_URI = 0x45
        private const val TAG_CHARSET = 0x47
        private const val TAG_NATURAL_LANG = 0x48
        private const val TAG_MIME_MEDIA_TYPE = 0x49
        private const val TAG_MEMBER_ATTR_NAME = 0x4A
    }

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()
    private val nextJobId = AtomicInteger(1)
    private val jobNames = ConcurrentHashMap<Int, String>()
    private val printerUuid: String = getOrCreateUuid(context)

    fun start() {
        if (!running.compareAndSet(false, true)) return
        executor.execute {
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                serverSocket = ss
                Log.i(TAG, "AirPrint IPP server listening on port $port")
                while (running.get() && !ss.isClosed) {
                    val client = try {
                        ss.accept()
                    } catch (_: Exception) {
                        break
                    }
                    executor.execute { handleConnection(client) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "AirPrint server error", e)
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

    private fun handleConnection(socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = BufferedInputStream(socket.getInputStream(), 65536)
            val output = BufferedOutputStream(socket.getOutputStream(), 65536)

            // Support HTTP/1.1 Keep-Alive (iOS CUPS frequently reuses TCP connections)
            var keepAlive = true
            while (keepAlive && running.get() && !socket.isClosed) {
                val requestLine = readAsciiLine(input) ?: break
                if (requestLine.isBlank()) continue
                val parts = requestLine.split(' ')
                if (parts.size < 2) break
                val method = parts[0].uppercase(Locale.US)

                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                            line.substring(colon + 1).trim()
                    }
                }

                if (headers["expect"]?.contains("100-continue", ignoreCase = true) == true) {
                    output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    output.flush()
                }

                val connHeader = headers["connection"]?.lowercase(Locale.US) ?: ""
                keepAlive = !connHeader.contains("close")

                if (method != "POST") {
                    val html = "<html><body><h3>GuimiFrame AirPrint Ready</h3></body></html>".toByteArray(Charsets.UTF_8)
                    writeHttpResponse(output, "200 OK", "text/html; charset=utf-8", html, keepAlive)
                    continue
                }

                val rawTemp = File.createTempFile("ipp_req_", ".tmp", context.cacheDir)
                try {
                    FileOutputStream(rawTemp).use { fos ->
                        copyHttpBody(input, headers, fos)
                    }
                    val ippResponse = handleIppRequestFile(rawTemp)
                    writeHttpResponse(output, "200 OK", "application/ipp", ippResponse, keepAlive)
                } finally {
                    rawTemp.delete()
                }
            }
        } catch (_: java.net.SocketTimeoutException) {
            // Normal idle keep-alive close
        } catch (e: Exception) {
            Log.w(TAG, "AirPrint connection error: ${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private data class ParsedIpp(
        val versionMajor: Int,
        val versionMinor: Int,
        val operationId: Int,
        val requestId: Int,
        val attrs: Map<String, String>,
        val payloadOffset: Long
    )

    private fun handleIppRequestFile(reqFile: File): ByteArray {
        val parsed = parseIppHeader(reqFile) ?: return buildSimpleResponse(1, 1, 1, STATUS_CLIENT_BAD_REQUEST)
        val verMaj = parsed.versionMajor.coerceIn(1, 2)
        val verMin = if (verMaj == 2) 0 else 1
        Log.i(TAG, "IPP op=0x${parsed.operationId.toString(16)} reqId=${parsed.requestId} ver=$verMaj.$verMin attrs=${parsed.attrs}")

        return when (parsed.operationId) {
            OP_GET_PRINTER_ATTRIBUTES -> buildPrinterAttributesResponse(verMaj, verMin, parsed.requestId)
            OP_VALIDATE_JOB -> buildSimpleResponse(verMaj, verMin, parsed.requestId, STATUS_OK)
            OP_CREATE_JOB -> {
                val jobId = nextJobId.getAndIncrement()
                jobNames[jobId] = parsed.attrs["job-name"] ?: "AirPrint-$jobId"
                buildJobResponse(verMaj, verMin, parsed.requestId, jobId, state = 4, reason = "job-incoming")
            }
            OP_PRINT_JOB, OP_SEND_DOCUMENT -> {
                val jobId = parsed.attrs["job-id"]?.toIntOrNull() ?: nextJobId.getAndIncrement()
                val jobName = parsed.attrs["job-name"] ?: jobNames[jobId] ?: "AirPrint-$jobId"
                val docFormat = parsed.attrs["document-format"] ?: ""
                val payloadLen = reqFile.length() - parsed.payloadOffset
                if (payloadLen > 0) {
                    val payloadFile = File.createTempFile("ipp_doc_", ".bin", context.cacheDir)
                    try {
                        extractPayloadToFile(reqFile, parsed.payloadOffset, payloadFile)
                        ingestAirPrintDocument(payloadFile, docFormat, jobName)
                    } finally {
                        payloadFile.delete()
                    }
                }
                buildJobResponse(verMaj, verMin, parsed.requestId, jobId, state = 9, reason = "job-completed-successfully")
            }
            OP_GET_JOB_ATTRIBUTES -> {
                val jobId = parsed.attrs["job-id"]?.toIntOrNull() ?: (nextJobId.get() - 1).coerceAtLeast(1)
                buildJobResponse(verMaj, verMin, parsed.requestId, jobId, state = 9, reason = "job-completed-successfully")
            }
            OP_GET_JOBS, OP_CANCEL_JOB, OP_IDENTIFY_PRINTER -> {
                buildSimpleResponse(verMaj, verMin, parsed.requestId, STATUS_OK)
            }
            else -> {
                Log.w(TAG, "Unhandled IPP op=0x${parsed.operationId.toString(16)}, returning OK")
                buildSimpleResponse(verMaj, verMin, parsed.requestId, STATUS_OK)
            }
        }
    }

    private fun parseIppHeader(file: File): ParsedIpp? {
        if (file.length() < 9) return null
        val attrs = mutableMapOf<String, String>()
        java.io.RandomAccessFile(file, "r").use { raf ->
            val vMaj = raf.readUnsignedByte()
            val vMin = raf.readUnsignedByte()
            val opId = raf.readUnsignedShort()
            val reqId = raf.readInt()
            var lastName = ""
            while (raf.filePointer < raf.length()) {
                val tag = raf.readUnsignedByte()
                if (tag == TAG_END_OF_ATTRIBUTES) {
                    return ParsedIpp(vMaj, vMin, opId, reqId, attrs, raf.filePointer)
                }
                if (tag in 0x01..0x0F) {
                    // Delimiter tag (operation / job / printer attributes group)
                    continue
                }
                val nameLen = raf.readUnsignedShort()
                val name = if (nameLen > 0) {
                    val nb = ByteArray(nameLen)
                    raf.readFully(nb)
                    String(nb, Charsets.UTF_8).also { lastName = it }
                } else {
                    lastName
                }
                val valLen = raf.readUnsignedShort()
                val vb = ByteArray(valLen)
                if (valLen > 0) raf.readFully(vb)

                if (name.isNotEmpty() && !attrs.containsKey(name)) {
                    when (tag) {
                        TAG_INTEGER, TAG_ENUM -> if (valLen == 4) {
                            val intVal = ((vb[0].toInt() and 0xFF) shl 24) or
                                ((vb[1].toInt() and 0xFF) shl 16) or
                                ((vb[2].toInt() and 0xFF) shl 8) or
                                (vb[3].toInt() and 0xFF)
                            attrs[name] = intVal.toString()
                        }
                        TAG_BOOLEAN -> if (valLen >= 1) attrs[name] = (vb[0].toInt() != 0).toString()
                        TAG_TEXT_WITHOUT_LANG, TAG_NAME_WITHOUT_LANG, TAG_KEYWORD,
                        TAG_URI, TAG_CHARSET, TAG_NATURAL_LANG, TAG_MIME_MEDIA_TYPE -> {
                            attrs[name] = String(vb, Charsets.UTF_8)
                        }
                    }
                }
            }
            return ParsedIpp(vMaj, vMin, opId, reqId, attrs, raf.filePointer)
        }
    }

    private fun extractPayloadToFile(src: File, offset: Long, dst: File) {
        java.io.RandomAccessFile(src, "r").use { raf ->
            raf.seek(offset)
            FileOutputStream(dst).use { fos ->
                val buf = ByteArray(65536)
                while (true) {
                    val read = raf.read(buf)
                    if (read <= 0) break
                    fos.write(buf, 0, read)
                }
            }
        }
    }

    private fun ingestAirPrintDocument(payloadFile: File, declaredFormat: String, jobName: String) {
        val header = ByteArray(16)
        val headerLen = payloadFile.inputStream().use { it.read(header) }.coerceAtLeast(0)
        val asciiHead = String(header, 0, headerLen.coerceAtMost(8), Charsets.US_ASCII)
        val fmt = declaredFormat.lowercase(Locale.US)
        Log.i(TAG, "Ingesting AirPrint payload: size=${payloadFile.length()} format='$fmt' head='$asciiHead'")

        val savedItems = mutableListOf<MediaItem>()
        when {
            // 1. Direct JPEG (lossless!)
            (headerLen >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) ||
                fmt == "image/jpeg" -> {
                payloadFile.inputStream().use { ins ->
                    repository.saveUploadedStream(ins, "$jobName.jpg", "image/jpeg", "airprint", emitEvent = false)
                        ?.let { savedItems.add(it) }
                }
            }
            // 2. Apple UNIRAST (image/urf)
            asciiHead.startsWith("UNIRAST") || fmt == "image/urf" -> {
                UrfDecoder.decodePages(payloadFile) { idx, bitmap ->
                    val baos = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 93, baos)
                    repository.saveUploadedBytes(
                        baos.toByteArray(),
                        "${jobName}_p${idx + 1}.jpg",
                        "image/jpeg",
                        "airprint",
                        emitEvent = false
                    )?.let { savedItems.add(it) }
                }
            }
            // 3. PDF (application/pdf)
            asciiHead.startsWith("%PDF-") || fmt == "application/pdf" -> {
                PdfPageExtractor.extractPages(payloadFile) { idx, bitmap ->
                    val baos = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 93, baos)
                    repository.saveUploadedBytes(
                        baos.toByteArray(),
                        "${jobName}_p${idx + 1}.jpg",
                        "image/jpeg",
                        "airprint",
                        emitEvent = false
                    )?.let { savedItems.add(it) }
                }
            }
            // 4. Fallback: try direct image save (PNG/WebP/HEIC)
            else -> {
                payloadFile.inputStream().use { ins ->
                    repository.saveUploadedStream(ins, jobName, declaredFormat, "airprint", emitEvent = false)
                        ?.let { savedItems.add(it) }
                }
            }
        }

        if (savedItems.isNotEmpty()) {
            Log.i(TAG, "AirPrint saved ${savedItems.size} photo(s) from '$jobName'")
            repository.emitBatchEvent(savedItems, "airprint")
            ArmsAnalytics.trackMediaUpload(
                source = "airprint",
                count = savedItems.size,
                totalBytes = savedItems.sumOf { it.sizeBytes },
                hasVideo = false
            )
            (context.applicationContext as? PhotoFrameApp)?.syncAnalyticsProfile()
        }
    }

    private fun buildPrinterAttributesResponse(verMaj: Int, verMin: Int, reqId: Int): ByteArray {
        val ip = NetworkUtils.getLocalIpv4Address()
        val printerUri = "ipp://$ip:$port/ipp/print"
        val out = IppWriter(verMaj, verMin, STATUS_OK, reqId)

        // Operation attributes
        out.writeGroupTag(TAG_OPERATION_ATTRIBUTES)
        out.writeString(TAG_CHARSET, "attributes-charset", "utf-8")
        out.writeString(TAG_NATURAL_LANG, "attributes-natural-language", "en")

        // Printer attributes
        out.writeGroupTag(TAG_PRINTER_ATTRIBUTES)
        out.writeString(TAG_URI, "printer-uri-supported", printerUri)
        out.writeString(TAG_KEYWORD, "uri-security-supported", "none")
        out.writeString(TAG_KEYWORD, "uri-authentication-supported", "none")
        out.writeString(TAG_NAME_WITHOUT_LANG, "printer-name", NetworkUtils.SERVICE_DISPLAY_NAME)
        out.writeString(TAG_NAME_WITHOUT_LANG, "printer-dns-sd-name", NetworkUtils.SERVICE_DISPLAY_NAME)
        out.writeString(TAG_TEXT_WITHOUT_LANG, "printer-make-and-model", "GuimiFrame AirPrint")
        out.writeString(TAG_TEXT_WITHOUT_LANG, "printer-info", "闺蜜机电子相册 · 隔空收图")
        out.writeString(TAG_TEXT_WITHOUT_LANG, "printer-location", "客厅")
        out.writeString(TAG_URI, "printer-more-info", "http://$ip:${NetworkUtils.HTTP_PORT}/")
        out.writeString(TAG_URI, "printer-uuid", "urn:uuid:$printerUuid")

        out.writeEnum("printer-state", 3) // 3 = idle
        out.writeString(TAG_KEYWORD, "printer-state-reasons", "none")
        out.writeBoolean("printer-is-accepting-jobs", true)
        out.writeInt("queued-job-count", 0)
        out.writeInt("printer-up-time", ((System.currentTimeMillis() / 1000L) and 0x7FFFFFFF).toInt())

        out.writeStrings(TAG_KEYWORD, "ipp-versions-supported", listOf("1.1", "2.0"))
        out.writeEnums(
            "operations-supported",
            listOf(
                OP_PRINT_JOB, OP_VALIDATE_JOB, OP_CREATE_JOB, OP_SEND_DOCUMENT,
                OP_CANCEL_JOB, OP_GET_JOB_ATTRIBUTES, OP_GET_JOBS,
                OP_GET_PRINTER_ATTRIBUTES, OP_IDENTIFY_PRINTER
            )
        )
        out.writeString(TAG_CHARSET, "charset-configured", "utf-8")
        out.writeString(TAG_CHARSET, "charset-supported", "utf-8")
        out.writeString(TAG_NATURAL_LANG, "natural-language-configured", "en")
        out.writeString(TAG_NATURAL_LANG, "generated-natural-language-supported", "en")

        out.writeString(TAG_MIME_MEDIA_TYPE, "document-format-default", "image/jpeg")
        out.writeStrings(
            TAG_MIME_MEDIA_TYPE,
            "document-format-supported",
            listOf("image/jpeg", "image/urf", "application/pdf", "application/octet-stream")
        )
        out.writeStrings(
            TAG_KEYWORD,
            "urf-supported",
            listOf("V1.4", "W8", "SRGB24", "CP255", "RS300", "DM1", "PQ4")
        )
        out.writeString(TAG_KEYWORD, "pdl-override-supported", "attempted")
        out.writeString(TAG_KEYWORD, "compression-supported", "none")
        out.writeBoolean("color-supported", true)
        out.writeString(TAG_KEYWORD, "print-color-mode-default", "color")
        out.writeStrings(TAG_KEYWORD, "print-color-mode-supported", listOf("color", "auto", "monochrome"))

        out.writeInt("copies-default", 1)
        out.writeRange("copies-supported", 1, 1)
        out.writeString(TAG_KEYWORD, "sides-default", "one-sided")
        out.writeString(TAG_KEYWORD, "sides-supported", "one-sided")
        out.writeEnum("orientation-requested-default", 3) // portrait
        out.writeEnums("orientation-requested-supported", listOf(3, 4))
        out.writeEnum("print-quality-default", 5) // high
        out.writeEnums("print-quality-supported", listOf(4, 5))
        out.writeString(TAG_KEYWORD, "print-scaling-default", "fill")
        out.writeStrings(TAG_KEYWORD, "print-scaling-supported", listOf("auto", "fit", "fill", "none"))
        out.writeStrings(TAG_KEYWORD, "printer-kind", listOf("photo", "document"))

        out.writeResolution("printer-resolution-default", 300, 300)
        out.writeResolutions("printer-resolution-supported", listOf(300 to 300, 600 to 600))

        // Borderless photo paper & standard paper support
        out.writeString(TAG_KEYWORD, "media-default", "na_index-4x6_4x6in")
        out.writeStrings(
            TAG_KEYWORD,
            "media-supported",
            listOf("na_index-4x6_4x6in", "na_5x7_5x7in", "iso_a4_210x297mm", "na_letter_8.5x11in")
        )
        out.writeStrings(
            TAG_KEYWORD,
            "media-ready",
            listOf("na_index-4x6_4x6in", "iso_a4_210x297mm")
        )
        out.writeStrings(TAG_KEYWORD, "media-type-supported", listOf("photographic-glossy", "stationery"))
        out.writeInt("media-bottom-margin-supported", 0)
        out.writeInt("media-left-margin-supported", 0)
        out.writeInt("media-right-margin-supported", 0)
        out.writeInt("media-top-margin-supported", 0)
        out.writeStrings(
            TAG_KEYWORD,
            "media-col-supported",
            listOf("media-size", "media-bottom-margin", "media-left-margin", "media-right-margin", "media-top-margin", "media-type")
        )
        out.writeMediaCol("media-col-default", 10160, 15240, "photographic-glossy")
        out.writeMediaColDatabase(
            listOf(
                Triple(10160, 15240, "photographic-glossy"), // 4x6 in borderless
                Triple(12700, 17780, "photographic-glossy"), // 5x7 in borderless
                Triple(21000, 29700, "stationery")           // A4 borderless
            )
        )
        out.writeStrings(TAG_KEYWORD, "identify-actions-supported", listOf("flash"))

        out.finish()
        return out.toByteArray()
    }

    private fun buildJobResponse(
        verMaj: Int,
        verMin: Int,
        reqId: Int,
        jobId: Int,
        state: Int,
        reason: String
    ): ByteArray {
        val ip = NetworkUtils.getLocalIpv4Address()
        val out = IppWriter(verMaj, verMin, STATUS_OK, reqId)
        out.writeGroupTag(TAG_OPERATION_ATTRIBUTES)
        out.writeString(TAG_CHARSET, "attributes-charset", "utf-8")
        out.writeString(TAG_NATURAL_LANG, "attributes-natural-language", "en")

        out.writeGroupTag(TAG_JOB_ATTRIBUTES)
        out.writeString(TAG_URI, "job-uri", "ipp://$ip:$port/ipp/jobs/$jobId")
        out.writeInt("job-id", jobId)
        out.writeEnum("job-state", state)
        out.writeString(TAG_KEYWORD, "job-state-reasons", reason)
        out.finish()
        return out.toByteArray()
    }

    private fun buildSimpleResponse(verMaj: Int, verMin: Int, reqId: Int, status: Int): ByteArray {
        val out = IppWriter(verMaj, verMin, status, reqId)
        out.writeGroupTag(TAG_OPERATION_ATTRIBUTES)
        out.writeString(TAG_CHARSET, "attributes-charset", "utf-8")
        out.writeString(TAG_NATURAL_LANG, "attributes-natural-language", "en")
        out.finish()
        return out.toByteArray()
    }

    private class IppWriter(verMaj: Int, verMin: Int, status: Int, reqId: Int) {
        private val baos = ByteArrayOutputStream(2048)
        private val dos = DataOutputStream(baos)

        init {
            dos.writeByte(verMaj)
            dos.writeByte(verMin)
            dos.writeShort(status)
            dos.writeInt(reqId)
        }

        fun writeGroupTag(tag: Int) = dos.writeByte(tag)

        fun finish() = dos.writeByte(TAG_END_OF_ATTRIBUTES)

        fun toByteArray(): ByteArray = baos.toByteArray()

        fun writeString(tag: Int, name: String, value: String) {
            val nb = name.toByteArray(Charsets.UTF_8)
            val vb = value.toByteArray(Charsets.UTF_8)
            dos.writeByte(tag)
            dos.writeShort(nb.size)
            dos.write(nb)
            dos.writeShort(vb.size)
            dos.write(vb)
        }

        fun writeStrings(tag: Int, name: String, values: List<String>) {
            values.forEachIndexed { index, v ->
                writeString(tag, if (index == 0) name else "", v)
            }
        }

        fun writeInt(name: String, value: Int) {
            val nb = name.toByteArray(Charsets.UTF_8)
            dos.writeByte(TAG_INTEGER)
            dos.writeShort(nb.size)
            dos.write(nb)
            dos.writeShort(4)
            dos.writeInt(value)
        }

        fun writeEnum(name: String, value: Int) {
            val nb = name.toByteArray(Charsets.UTF_8)
            dos.writeByte(TAG_ENUM)
            dos.writeShort(nb.size)
            dos.write(nb)
            dos.writeShort(4)
            dos.writeInt(value)
        }

        fun writeEnums(name: String, values: List<Int>) {
            values.forEachIndexed { idx, v -> writeEnum(if (idx == 0) name else "", v) }
        }

        fun writeBoolean(name: String, value: Boolean) {
            val nb = name.toByteArray(Charsets.UTF_8)
            dos.writeByte(TAG_BOOLEAN)
            dos.writeShort(nb.size)
            dos.write(nb)
            dos.writeShort(1)
            dos.writeByte(if (value) 1 else 0)
        }

        fun writeRange(name: String, low: Int, high: Int) {
            val nb = name.toByteArray(Charsets.UTF_8)
            dos.writeByte(TAG_RANGE_OF_INT)
            dos.writeShort(nb.size)
            dos.write(nb)
            dos.writeShort(8)
            dos.writeInt(low)
            dos.writeInt(high)
        }

        fun writeResolution(name: String, xDpi: Int, yDpi: Int) {
            val nb = name.toByteArray(Charsets.UTF_8)
            dos.writeByte(TAG_RESOLUTION)
            dos.writeShort(nb.size)
            dos.write(nb)
            dos.writeShort(9)
            dos.writeInt(xDpi)
            dos.writeInt(yDpi)
            dos.writeByte(3) // 3 = dots per inch
        }

        fun writeResolutions(name: String, list: List<Pair<Int, Int>>) {
            list.forEachIndexed { idx, (x, y) ->
                writeResolution(if (idx == 0) name else "", x, y)
            }
        }

        fun writeMediaCol(attrName: String, xDim: Int, yDim: Int, mediaType: String) {
            writeBegCollection(attrName)
            writeMemberCollection("media-size") {
                writeMemberInt("x-dimension", xDim)
                writeMemberInt("y-dimension", yDim)
            }
            writeMemberInt("media-bottom-margin", 0)
            writeMemberInt("media-left-margin", 0)
            writeMemberInt("media-right-margin", 0)
            writeMemberInt("media-top-margin", 0)
            writeMemberString(TAG_KEYWORD, "media-type", mediaType)
            writeEndCollection()
        }

        fun writeMediaColDatabase(items: List<Triple<Int, Int, String>>) {
            items.forEachIndexed { idx, (x, y, type) ->
                writeMediaCol(if (idx == 0) "media-col-database" else "", x, y, type)
            }
        }

        private fun writeBegCollection(name: String) {
            val nb = name.toByteArray(Charsets.UTF_8)
            dos.writeByte(TAG_BEG_COLLECTION)
            dos.writeShort(nb.size)
            dos.write(nb)
            dos.writeShort(0)
        }

        private fun writeEndCollection() {
            dos.writeByte(TAG_END_COLLECTION)
            dos.writeShort(0)
            dos.writeShort(0)
        }

        private fun writeMemberName(name: String) {
            val nb = name.toByteArray(Charsets.UTF_8)
            dos.writeByte(TAG_MEMBER_ATTR_NAME)
            dos.writeShort(0)
            dos.writeShort(nb.size)
            dos.write(nb)
        }

        private fun writeMemberInt(name: String, value: Int) {
            writeMemberName(name)
            dos.writeByte(TAG_INTEGER)
            dos.writeShort(0)
            dos.writeShort(4)
            dos.writeInt(value)
        }

        private fun writeMemberString(tag: Int, name: String, value: String) {
            writeMemberName(name)
            val vb = value.toByteArray(Charsets.UTF_8)
            dos.writeByte(tag)
            dos.writeShort(0)
            dos.writeShort(vb.size)
            dos.write(vb)
        }

        private fun writeMemberCollection(name: String, block: () -> Unit) {
            writeMemberName(name)
            writeBegCollection("")
            block()
            writeEndCollection()
        }
    }

    private fun writeHttpResponse(
        output: OutputStream,
        status: String,
        contentType: String,
        body: ByteArray,
        keepAlive: Boolean
    ) {
        val header = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Server: GuimiFrame-IPP/1.0\r\n")
            append("Connection: ${if (keepAlive) "keep-alive" else "close"}\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun copyHttpBody(input: BufferedInputStream, headers: Map<String, String>, out: OutputStream) {
        val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
        val buf = ByteArray(65536)
        if (isChunked) {
            while (true) {
                val sizeLine = readAsciiLine(input)?.trim() ?: break
                val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
                if (chunkSize == 0) {
                    while (true) {
                        val t = readAsciiLine(input) ?: break
                        if (t.isEmpty()) break
                    }
                    break
                }
                var rem = chunkSize
                while (rem > 0) {
                    val r = input.read(buf, 0, minOf(buf.size, rem))
                    if (r <= 0) break
                    out.write(buf, 0, r)
                    rem -= r
                }
                readAsciiLine(input)
            }
        } else {
            val len = headers["content-length"]?.toLongOrNull() ?: 0L
            var rem = len
            while (rem > 0) {
                val r = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                if (r <= 0) break
                out.write(buf, 0, r)
                rem -= r
            }
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var prev = -1
        var any = false
        while (true) {
            val b = input.read()
            if (b == -1) return if (any) baos.toString("UTF-8") else null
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

    private fun getOrCreateUuid(context: Context): String {
        val prefs = context.getSharedPreferences("guimi_frame_settings", Context.MODE_PRIVATE)
        val existing = prefs.getString("airprint_uuid", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("airprint_uuid", created).apply()
        return created
    }
}
