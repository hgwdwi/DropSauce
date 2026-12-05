package org.koitharu.kotatsu.comic.source

import okhttp3.Dns
import java.net.InetAddress

/**
 * DNS policy shared by native comic transports.
 *
 * A hostname is usable only when every returned address is globally routable. Rejecting mixed
 * public/private answers prevents a DNS response from smuggling a private target into a request.
 */
internal object ComicPublicDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = Dns.SYSTEM.lookup(hostname)
        require(addresses.isNotEmpty() && addresses.all(::isPublicAddress)) {
            "Only public internet addresses are supported"
        }
        return addresses
    }

    internal fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) {
            return false
        }
        val bytes = address.address
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            val c = bytes[2].toInt() and 0xff
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 100 && b in 64..127) return false
            if (a == 169 && b == 254) return false
            if (a == 172 && b in 16..31) return false
            if (a == 192 && (b == 0 || b == 168)) return false
            if (a == 192 && b == 88 && c == 99) return false
            if (a == 198 && b in 18..19) return false
            if (a == 198 && b == 51 && c == 100) return false
            if (a == 203 && b == 0 && c == 113) return false
            return true
        }
        if (bytes.size == 16) {
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            val third = bytes[2].toInt() and 0xff
            val fourth = bytes[3].toInt() and 0xff
            // Only global-unicast 2000::/3 is accepted.
            if ((first and 0xe0) != 0x20) return false
            // IANA special-purpose, Teredo, and ORCHID ranges within 2001::/23.
            if (first == 0x20 && second == 0x01 && (third and 0xfe) == 0x00) return false
            if (first == 0x20 && second == 0x01 && third == 0x0d && fourth == 0xb8) return false
            // 6to4 and the dedicated IPv6 documentation prefix.
            if (first == 0x20 && second == 0x02) return false
            if (first == 0x3f && second == 0xff && (third and 0xf0) == 0x00) return false
            return true
        }
        return false
    }
}
