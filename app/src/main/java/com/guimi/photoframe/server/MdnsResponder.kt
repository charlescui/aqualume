package com.guimi.photoframe.server

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.guimi.photoframe.util.NetworkUtils
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketAddress
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure Kotlin RFC 6762 / RFC 6763 mDNS responder that advertises:
 * - xiangce.local (A record -> Wi-Fi IPv4)
 * - _http._tcp.local -> 闺蜜机相册._http._tcp.local (port 8080)
 * - _ipp._tcp.local -> 闺蜜机相册._ipp._tcp.local (port 8631)
 * - _universal._sub._ipp._tcp.local -> 闺蜜机相册._ipp._tcp.local (required for iOS AirPrint!)
 */
class MdnsResponder(private val context: Context) {

    companion object {
        private const val TAG = "MdnsResponder"
        private const val MDNS_ADDR = "224.0.0.251"
        private const val MDNS_PORT = 5353

        private const val TYPE_A = 1
        private const val TYPE_PTR = 12
        private const val TYPE_TXT = 16
        private const val TYPE_AAAA = 28
        private const val TYPE_SRV = 33
        private const val TYPE_NSEC = 47
        private const val TYPE_ANY = 255
        private const val CLASS_IN = 1
        private const val CLASS_IN_CACHE_FLUSH = 0x8001

        private const val HOST_FQDN = "${NetworkUtils.MDNS_HOSTNAME}.local"
        private const val SERVICES_META = "_services._dns-sd._udp.local"
        private const val HTTP_SERVICE_TYPE = "_http._tcp.local"
        private const val HTTP_INSTANCE = "${NetworkUtils.SERVICE_DISPLAY_NAME}.$HTTP_SERVICE_TYPE"
        private const val IPP_SERVICE_TYPE = "_ipp._tcp.local"
        private const val IPP_UNIVERSAL_SUBTYPE = "_universal._sub._ipp._tcp.local"
        private const val IPP_INSTANCE = "${NetworkUtils.SERVICE_DISPLAY_NAME}.$IPP_SERVICE_TYPE"
    }

    private val running = AtomicBoolean(false)
    private var multicastLock: WifiManager.MulticastLock? = null
    private var socket: MulticastSocket? = null
    private var listenerThread: Thread? = null
    private var announcerThread: Thread? = null
    private val printerUuid: String = getOrCreatePrinterUuid(context)
    @Volatile
    private var cachedIp: String = "127.0.0.1"
    @Volatile
    private var lastIpRefreshMs: Long = 0L

    private fun getCachedIp(force: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (force || now - lastIpRefreshMs > 15_000L || cachedIp == "127.0.0.1") {
            val fresh = NetworkUtils.getLocalIpv4Address()
            if (fresh != "127.0.0.1") {
                cachedIp = fresh
                lastIpRefreshMs = now
            }
        }
        return cachedIp
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifiManager?.createMulticastLock("guimi_mdns_lock")?.apply {
                setReferenceCounted(false)
                acquire()
            }

            val group = InetAddress.getByName(MDNS_ADDR)
            val ms = MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(MDNS_PORT))
                timeToLive = 255
                soTimeout = 3000
            }

            val wlanInterface = findWifiInterface()
            if (wlanInterface != null) {
                runCatching {
                    ms.networkInterface = wlanInterface
                    ms.joinGroup(InetSocketAddress(group, MDNS_PORT), wlanInterface)
                }.onFailure {
                    @Suppress("DEPRECATION")
                    ms.joinGroup(group)
                }
            } else {
                @Suppress("DEPRECATION")
                ms.joinGroup(group)
            }
            socket = ms

            listenerThread = Thread({ listenLoop(ms, group) }, "MdnsListener").apply {
                isDaemon = true
                start()
            }
            announcerThread = Thread({ announceLoop(ms, group) }, "MdnsAnnouncer").apply {
                isDaemon = true
                start()
            }
            Log.i(TAG, "mDNS started: $HOST_FQDN -> ${getCachedIp(force = true)}, AirPrint=$IPP_INSTANCE:${NetworkUtils.AIRPRINT_PORT}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start mDNS responder", e)
            running.set(false)
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            val ms = socket
            if (ms != null && !ms.isClosed) {
                val group = InetAddress.getByName(MDNS_ADDR)
                val ipBytes = ipv4Bytes(getCachedIp())
                if (ipBytes != null) {
                    sendPacket(ms, InetSocketAddress(group, MDNS_PORT), buildAllRecordsPacket(ipBytes, ttl = 0))
                }
            }
        } catch (_: Exception) {
        }
        runCatching { socket?.close() }
        socket = null
        runCatching { multicastLock?.release() }
        multicastLock = null
        listenerThread?.interrupt()
        announcerThread?.interrupt()
    }

    private fun announceLoop(ms: MulticastSocket, group: InetAddress) {
        val mcastDest = InetSocketAddress(group, MDNS_PORT)
        val delays = longArrayOf(200L, 1000L, 2000L)
        for (d in delays) {
            if (!running.get()) return
            try {
                Thread.sleep(d)
                val ipBytes = ipv4Bytes(getCachedIp(force = true)) ?: continue
                sendPacket(ms, mcastDest, buildAllRecordsPacket(ipBytes, ttl = 120))
            } catch (_: InterruptedException) {
                return
            } catch (e: Exception) {
                Log.w(TAG, "Announce error: ${e.message}")
            }
        }
        var lastIp = getCachedIp()
        while (running.get()) {
            try {
                Thread.sleep(45_000L)
                val curIp = getCachedIp(force = true)
                val ipBytes = ipv4Bytes(curIp) ?: continue
                if (curIp != lastIp) {
                    Log.i(TAG, "IP changed $lastIp -> $curIp, re-announcing mDNS")
                    lastIp = curIp
                }
                sendPacket(ms, mcastDest, buildAllRecordsPacket(ipBytes, ttl = 120))
            } catch (_: InterruptedException) {
                return
            } catch (e: Exception) {
                Log.w(TAG, "Periodic announce error: ${e.message}")
            }
        }
    }

    private fun listenLoop(ms: MulticastSocket, group: InetAddress) {
        val buf = ByteArray(4096)
        val mcastDest = InetSocketAddress(group, MDNS_PORT)
        while (running.get() && !ms.isClosed) {
            try {
                val packet = DatagramPacket(buf, buf.size)
                ms.receive(packet)
                handleIncoming(ms, mcastDest, packet.data, packet.length, packet.socketAddress)
            } catch (_: java.net.SocketTimeoutException) {
                // normal poll timeout
            } catch (e: Exception) {
                if (running.get()) {
                    Log.w(TAG, "mDNS receive error: ${e.message}")
                }
            }
        }
    }

    private fun handleIncoming(
        ms: MulticastSocket,
        mcastDest: SocketAddress,
        data: ByteArray,
        len: Int,
        sender: SocketAddress
    ) {
        if (len < 12) return
        val flags = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        val isResponse = (flags and 0x8000) != 0
        if (isResponse) return // Ignore responses from other hosts

        val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        if (qdCount <= 0 || qdCount > 32) return

        val ipStr = getCachedIp()
        val ipBytes = ipv4Bytes(ipStr) ?: return

        val answers = mutableListOf<DnsRecord>()
        val additionals = mutableListOf<DnsRecord>()
        var unicastRequested = false

        var offset = 12
        for (i in 0 until qdCount) {
            val (name, nextOffset) = readDnsName(data, len, offset) ?: return
            if (nextOffset + 4 > len) return
            val qType = ((data[nextOffset].toInt() and 0xFF) shl 8) or (data[nextOffset + 1].toInt() and 0xFF)
            val qClassRaw = ((data[nextOffset + 2].toInt() and 0xFF) shl 8) or (data[nextOffset + 3].toInt() and 0xFF)
            offset = nextOffset + 4

            if ((qClassRaw and 0x8000) != 0) unicastRequested = true
            val qName = name.lowercase(Locale.ROOT)

            when (qName) {
                HOST_FQDN.lowercase(Locale.ROOT) -> {
                    when (qType) {
                        TYPE_A, TYPE_ANY -> {
                            answers.add(recordA(ipBytes, 120))
                            additionals.add(recordNsecOnlyA(120))
                        }
                        TYPE_AAAA -> {
                            // RFC 6762 §6.1: Negative NSEC record tells Apple mDNSResponder immediately that no IPv6 AAAA exists
                            answers.add(recordNsecOnlyA(120))
                            additionals.add(recordA(ipBytes, 120))
                        }
                    }
                }
                SERVICES_META -> {
                    if (qType == TYPE_PTR || qType == TYPE_ANY) {
                        answers.add(recordPtr(SERVICES_META, HTTP_SERVICE_TYPE, 4500))
                        answers.add(recordPtr(SERVICES_META, IPP_SERVICE_TYPE, 4500))
                    }
                }
                IPP_UNIVERSAL_SUBTYPE -> {
                    if (qType == TYPE_PTR || qType == TYPE_ANY) {
                        answers.add(recordPtr(IPP_UNIVERSAL_SUBTYPE, IPP_INSTANCE, 4500))
                        additionals.add(recordPtr(IPP_SERVICE_TYPE, IPP_INSTANCE, 4500))
                        additionals.add(recordSrv(IPP_INSTANCE, NetworkUtils.AIRPRINT_PORT, 120))
                        additionals.add(recordIppTxt(ipStr, 4500))
                        additionals.add(recordA(ipBytes, 120))
                    }
                }
                IPP_SERVICE_TYPE -> {
                    if (qType == TYPE_PTR || qType == TYPE_ANY) {
                        answers.add(recordPtr(IPP_SERVICE_TYPE, IPP_INSTANCE, 4500))
                        additionals.add(recordPtr(IPP_UNIVERSAL_SUBTYPE, IPP_INSTANCE, 4500))
                        additionals.add(recordSrv(IPP_INSTANCE, NetworkUtils.AIRPRINT_PORT, 120))
                        additionals.add(recordIppTxt(ipStr, 4500))
                        additionals.add(recordA(ipBytes, 120))
                    }
                }
                IPP_INSTANCE.lowercase(Locale.ROOT) -> {
                    if (qType == TYPE_SRV || qType == TYPE_ANY) answers.add(recordSrv(IPP_INSTANCE, NetworkUtils.AIRPRINT_PORT, 120))
                    if (qType == TYPE_TXT || qType == TYPE_ANY) answers.add(recordIppTxt(ipStr, 4500))
                    additionals.add(recordA(ipBytes, 120))
                }
                HTTP_SERVICE_TYPE -> {
                    if (qType == TYPE_PTR || qType == TYPE_ANY) {
                        answers.add(recordPtr(HTTP_SERVICE_TYPE, HTTP_INSTANCE, 4500))
                        additionals.add(recordSrv(HTTP_INSTANCE, NetworkUtils.HTTP_PORT, 120))
                        additionals.add(recordHttpTxt(4500))
                        additionals.add(recordA(ipBytes, 120))
                    }
                }
                HTTP_INSTANCE.lowercase(Locale.ROOT) -> {
                    if (qType == TYPE_SRV || qType == TYPE_ANY) answers.add(recordSrv(HTTP_INSTANCE, NetworkUtils.HTTP_PORT, 120))
                    if (qType == TYPE_TXT || qType == TYPE_ANY) answers.add(recordHttpTxt(4500))
                    additionals.add(recordA(ipBytes, 120))
                }
            }
        }

        if (answers.isEmpty()) return

        val dedupAnswers = answers.distinctBy { it.key }
        val answerKeys = dedupAnswers.map { it.key }.toSet()
        val dedupAdditionals = additionals.distinctBy { it.key }.filterNot { it.key in answerKeys }
        val resp = encodeResponsePacket(dedupAnswers, dedupAdditionals)

        // Respond multicast (and also unicast if QU bit requested)
        if (unicastRequested) {
            sendPacket(ms, sender, resp)
        }
        sendPacket(ms, mcastDest, resp)
    }

    private fun buildAllRecordsPacket(ipBytes: ByteArray, ttl: Int): ByteArray {
        val ipStr = "${ipBytes[0].toInt() and 0xFF}.${ipBytes[1].toInt() and 0xFF}.${ipBytes[2].toInt() and 0xFF}.${ipBytes[3].toInt() and 0xFF}"
        val records = listOf(
            recordPtr(SERVICES_META, IPP_SERVICE_TYPE, ttl),
            recordPtr(SERVICES_META, HTTP_SERVICE_TYPE, ttl),
            recordPtr(IPP_SERVICE_TYPE, IPP_INSTANCE, ttl),
            recordPtr(IPP_UNIVERSAL_SUBTYPE, IPP_INSTANCE, ttl),
            recordSrv(IPP_INSTANCE, NetworkUtils.AIRPRINT_PORT, ttl),
            recordIppTxt(ipStr, ttl),
            recordPtr(HTTP_SERVICE_TYPE, HTTP_INSTANCE, ttl),
            recordSrv(HTTP_INSTANCE, NetworkUtils.HTTP_PORT, ttl),
            recordHttpTxt(ttl),
            recordA(ipBytes, ttl),
            recordNsecOnlyA(ttl)
        )
        return encodeResponsePacket(records, emptyList())
    }

    private fun sendPacket(ms: MulticastSocket, dest: SocketAddress, payload: ByteArray) {
        try {
            ms.send(DatagramPacket(payload, payload.size, dest))
        } catch (e: Exception) {
            if (running.get()) Log.w(TAG, "Send mDNS failed: ${e.message}")
        }
    }

    private data class DnsRecord(
        val name: String,
        val type: Int,
        val clazz: Int,
        val ttl: Int,
        val rdata: ByteArray
    ) {
        val key: String get() = "${name.lowercase(Locale.ROOT)}#$type#${rdata.contentHashCode()}"
    }

    private fun recordA(ipBytes: ByteArray, ttl: Int): DnsRecord =
        DnsRecord(HOST_FQDN, TYPE_A, CLASS_IN_CACHE_FLUSH, ttl, ipBytes)

    /**
     * RFC 6762 NSEC record for xiangce.local declaring only Type A (bit 1) exists (no AAAA).
     */
    private fun recordNsecOnlyA(ttl: Int): DnsRecord {
        val baos = ByteArrayOutputStream()
        baos.write(encodeDnsName(HOST_FQDN)) // Next Domain Name = self
        baos.write(0)    // Window block #0
        baos.write(1)    // Bitmap length = 1 byte
        baos.write(0x40) // Bit 1 set -> Type A (1) only; AAAA (28) absent
        return DnsRecord(HOST_FQDN, TYPE_NSEC, CLASS_IN_CACHE_FLUSH, ttl, baos.toByteArray())
    }

    private fun recordPtr(service: String, target: String, ttl: Int): DnsRecord =
        DnsRecord(service, TYPE_PTR, CLASS_IN, ttl, encodeDnsName(target))

    private fun recordSrv(instance: String, port: Int, ttl: Int): DnsRecord {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.writeShort(0) // priority
        dos.writeShort(0) // weight
        dos.writeShort(port)
        dos.write(encodeDnsName(HOST_FQDN))
        return DnsRecord(instance, TYPE_SRV, CLASS_IN_CACHE_FLUSH, ttl, baos.toByteArray())
    }

    private fun recordHttpTxt(ttl: Int): DnsRecord =
        DnsRecord(HTTP_INSTANCE, TYPE_TXT, CLASS_IN_CACHE_FLUSH, ttl, encodeTxtStrings(listOf("path=/", "app=GuimiPhotoFrame")))

    private fun recordIppTxt(ipStr: String, ttl: Int): DnsRecord {
        val entries = listOf(
            "txtvers=1",
            "qtotal=1",
            "rp=ipp/print",
            "ty=${NetworkUtils.SERVICE_DISPLAY_NAME}",
            "adminurl=http://$ipStr:${NetworkUtils.HTTP_PORT}/",
            "note=隔空传图到闺蜜机相册",
            "priority=50",
            "product=(GuimiFrame AirPrint)",
            "pdl=image/jpeg,image/urf,application/pdf",
            "URF=W8,SRGB24,CP255,RS300,DM1,PQ4",
            "Color=T",
            "Duplex=F",
            "Copies=F",
            "UUID=$printerUuid",
            "kind=photo,document",
            "air=none",
            "PaperMax=legal-A4"
        )
        return DnsRecord(IPP_INSTANCE, TYPE_TXT, CLASS_IN_CACHE_FLUSH, ttl, encodeTxtStrings(entries))
    }

    private fun encodeResponsePacket(answers: List<DnsRecord>, additionals: List<DnsRecord>): ByteArray {
        val baos = ByteArrayOutputStream(1024)
        val dos = DataOutputStream(baos)
        dos.writeShort(0) // ID = 0 for mDNS
        dos.writeShort(0x8400) // QR=1, AA=1
        dos.writeShort(0) // QDCOUNT
        dos.writeShort(answers.size) // ANCOUNT
        dos.writeShort(0) // NSCOUNT
        dos.writeShort(additionals.size) // ARCOUNT
        for (rec in answers) writeRecord(dos, rec)
        for (rec in additionals) writeRecord(dos, rec)
        return baos.toByteArray()
    }

    private fun writeRecord(dos: DataOutputStream, rec: DnsRecord) {
        dos.write(encodeDnsName(rec.name))
        dos.writeShort(rec.type)
        dos.writeShort(rec.clazz)
        dos.writeInt(rec.ttl)
        dos.writeShort(rec.rdata.size)
        dos.write(rec.rdata)
    }

    private fun encodeDnsName(fqdn: String): ByteArray {
        val baos = ByteArrayOutputStream()
        for (label in fqdn.trimEnd('.').split('.')) {
            val bytes = label.toByteArray(Charsets.UTF_8)
            baos.write(bytes.size and 0xFF)
            baos.write(bytes)
        }
        baos.write(0)
        return baos.toByteArray()
    }

    private fun encodeTxtStrings(entries: List<String>): ByteArray {
        val baos = ByteArrayOutputStream()
        for (entry in entries) {
            val bytes = entry.toByteArray(Charsets.UTF_8)
            if (bytes.size <= 255) {
                baos.write(bytes.size)
                baos.write(bytes)
            }
        }
        return baos.toByteArray()
    }

    private fun readDnsName(data: ByteArray, len: Int, startOffset: Int): Pair<String, Int>? {
        val labels = mutableListOf<String>()
        var offset = startOffset
        var endOffset = -1
        var jumps = 0
        while (offset < len && jumps < 16) {
            val b = data[offset].toInt() and 0xFF
            if (b == 0) {
                if (endOffset == -1) endOffset = offset + 1
                break
            }
            if ((b and 0xC0) == 0xC0) {
                if (offset + 1 >= len) return null
                val ptr = ((b and 0x3F) shl 8) or (data[offset + 1].toInt() and 0xFF)
                if (endOffset == -1) endOffset = offset + 2
                offset = ptr
                jumps++
            } else {
                offset++
                if (offset + b > len) return null
                labels.add(String(data, offset, b, Charsets.UTF_8))
                offset += b
            }
        }
        if (endOffset == -1) return null
        return labels.joinToString(".") to endOffset
    }

    private fun ipv4Bytes(ip: String): ByteArray? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        return ByteArray(4) { idx ->
            val v = parts[idx].toIntOrNull() ?: return null
            v.toByte()
        }
    }

    private fun findWifiInterface(): NetworkInterface? {
        return try {
            val nis = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            nis.firstOrNull { ni ->
                ni.isUp && !ni.isLoopback && ni.supportsMulticast() &&
                    ni.name.startsWith("wlan", ignoreCase = true) &&
                    ni.inetAddresses.toList().any { it is Inet4Address && !it.isLoopbackAddress }
            } ?: nis.firstOrNull { ni ->
                ni.isUp && !ni.isLoopback && ni.supportsMulticast() &&
                    ni.inetAddresses.toList().any { it is Inet4Address && !it.isLoopbackAddress }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreatePrinterUuid(context: Context): String {
        val prefs = context.getSharedPreferences("guimi_frame_settings", Context.MODE_PRIVATE)
        val existing = prefs.getString("airprint_uuid", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("airprint_uuid", created).apply()
        return created
    }
}
