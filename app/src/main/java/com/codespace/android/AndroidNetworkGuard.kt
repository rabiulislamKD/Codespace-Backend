package com.codespace.android

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Rejects non-routable, reserved and local destinations before public-web requests. */
internal object AndroidNetworkGuard {
    fun requirePublicHost(host: String): List<InetAddress> {
        require(host.isNotBlank() && host.length <= 253) { "Invalid network host" }
        val addresses = InetAddress.getAllByName(host).toList()
        require(addresses.isNotEmpty() && addresses.all(::isPublicAddress)) {
            "Network request blocked: host resolves to a private, local or reserved address"
        }
        return addresses
    }

    fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        val bytes = address.address.map { it.toInt() and 0xff }
        if (address is Inet4Address || bytes.size == 4) {
            val a = bytes[0]; val b = bytes[1]; val c = bytes[2]
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 100 && b in 64..127) return false // Shared address space (RFC 6598)
            if (a == 169 && b == 254) return false
            if (a == 172 && b in 16..31) return false
            if (a == 192 && (b == 0 || b == 168)) return false
            if (a == 192 && b == 88 && c == 99) return false
            if (a == 198 && b in 18..19) return false
            if (a == 198 && b == 51 && c == 100) return false
            if (a == 203 && b == 0 && c == 113) return false
            if (a == 255 && b == 255 && c == 255) return false
            return true
        }
        if (address is Inet6Address || bytes.size == 16) {
            // IPv4-mapped IPv6 addresses must pass the IPv4 public-address check too.
            val mapped = bytes.take(10).all { it == 0 } && bytes[10] == 255 && bytes[11] == 255
            if (mapped) return isPublicAddress(InetAddress.getByAddress(bytes.drop(12).map { it.toByte() }.toByteArray()))
            if ((bytes[0] and 0xfe) == 0xfc) return false // Unique-local fc00::/7
            if (bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0d && bytes[3] == 0xb8) return false // Documentation prefix
            if (bytes[0] == 0x01 && bytes.drop(1).all { it == 0 }) return false
            return true
        }
        return false
    }
}
