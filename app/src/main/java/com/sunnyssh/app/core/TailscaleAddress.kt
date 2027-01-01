package com.sunnyssh.app.core

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Tailscale address discovery. SunnySSH binds ONLY to an IPv4 address in
 * Tailscale's 100.64.0.0/10 CGNAT range. Loopback, LAN, cellular and 0.0.0.0
 * are explicitly rejected by the API server.
 */
object TailscaleAddress {
    fun isTailscale(address: InetAddress?): Boolean {
        if (address !is Inet4Address) return false
        val bytes = address.address
        val first = bytes[0].toInt() and 0xff
        val second = bytes[1].toInt() and 0xff
        return first == 100 && second in 64..127
    }

    /** Returns the phone's Tailscale 100.x address, preferring tun/tailscale interfaces. */
    fun find(): InetAddress? {
        return try {
            val candidates = mutableListOf<Pair<Int, InetAddress>>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val priority = if (name.contains("tailscale")) 0 else if (name.contains("tun")) 1 else 2
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && isTailscale(addr)) candidates.add(priority to addr)
                }
            }
            candidates.minByOrNull { it.first }?.second
        } catch (_: Exception) {
            null
        }
    }
}
