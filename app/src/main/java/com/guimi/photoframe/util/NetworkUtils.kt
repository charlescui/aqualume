package com.guimi.photoframe.util

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {
    const val HTTP_PORT = 8080
    const val AIRPRINT_PORT = 8631
    const val MDNS_HOSTNAME = "xiangce"
    const val SERVICE_DISPLAY_NAME = "闺蜜机相册"

    fun getLocalIpv4Address(): String {
        val candidates = mutableListOf<Pair<Int, String>>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val name = ni.name.lowercase()
                val priority = when {
                    name.startsWith("wlan") -> 1
                    name.startsWith("eth") -> 2
                    name.startsWith("ap") || name.startsWith("p2p") -> 10
                    else -> 5
                }
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (!ip.startsWith("169.254.") && !ip.startsWith("192.168.49.")) {
                            candidates.add(priority to ip)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return candidates.minByOrNull { it.first }?.second ?: "127.0.0.1"
    }

    fun getWebUrl(): String = "http://${getLocalIpv4Address()}:$HTTP_PORT"

    fun getMdnsWebUrl(): String = "http://$MDNS_HOSTNAME.local:$HTTP_PORT"
}
