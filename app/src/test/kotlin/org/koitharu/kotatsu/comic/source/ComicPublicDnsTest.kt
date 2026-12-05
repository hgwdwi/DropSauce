package org.koitharu.kotatsu.comic.source

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class ComicPublicDnsTest {

    @Test fun acceptsGloballyRoutableIpv4AndIpv6() {
        listOf(
            "1.1.1.1",
            "8.8.8.8",
            "203.0.114.1",
            "2001:4860:4860::8888",
            "2606:4700:4700::1111",
        ).forEach { raw ->
            assertTrue("$raw should be globally routable", ComicPublicDns.isPublicAddress(InetAddress.getByName(raw)))
        }
    }

    @Test fun rejectsPrivateReservedAndDocumentationIpv4() {
        listOf(
            "0.1.2.3",
            "10.0.0.1",
            "100.64.0.1",
            "127.0.0.1",
            "169.254.1.1",
            "172.16.0.1",
            "192.0.2.1",
            "192.88.99.1",
            "192.168.1.1",
            "198.18.0.1",
            "198.51.100.1",
            "203.0.113.1",
            "224.0.0.1",
            "240.0.0.1",
            "255.255.255.255",
        ).forEach { raw ->
            assertFalse("$raw must be rejected", ComicPublicDns.isPublicAddress(InetAddress.getByName(raw)))
        }
    }

    @Test fun rejectsNonGlobalAndReservedIpv6() {
        listOf(
            "::",
            "::1",
            "::ffff:127.0.0.1",
            "fc00::1",
            "fe80::1",
            "ff02::1",
            "2001::1",
            "2001:10::1",
            "2001:20::1",
            "2001:db8::1",
            "2002:c000:0201::1",
            "3fff::1",
        ).forEach { raw ->
            assertFalse("$raw must be rejected", ComicPublicDns.isPublicAddress(InetAddress.getByName(raw)))
        }
    }
}
