package org.koitharu.kotatsu.mihon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MihonPageRequestPolicyTest {
    @Test fun preservesDirectImageIndexAndEmptyPageUrl() {
        assertEquals(MihonPageRequestPolicy.Reference(17, "", "https://example.org/image"),
            MihonPageRequestPolicy.reference(17, "", "https://example.org/image"))
    }

    @Test fun preservesEqualAndOpaqueAddressesWithoutNormalization() {
        assertEquals(MihonPageRequestPolicy.Reference(9, "/opaque", "/opaque"),
            MihonPageRequestPolicy.reference(9, "/opaque", "/opaque"))
    }

    @Test fun preservesResolverIndexAndOriginalPageUrl() {
        assertEquals(MihonPageRequestPolicy.Reference(23, "/chapter/page", null),
            MihonPageRequestPolicy.reference(23, "/chapter/page", ""))
        assertNull(MihonPageRequestPolicy.reference(0, "", null))
    }

    @Test fun explicitHtmlAndJsonResponsesAreNotComicPages() {
        listOf("text/html", "application/xhtml+xml", "application/json").forEach {
            assertTrue(MihonPageRequestPolicy.rejection(it)!!.contains("Non-image response"))
        }
    }

    @Test fun svgIsRejectedWithoutAssumingItsContentOrRejectingRasterFormats() {
        assertTrue(MihonPageRequestPolicy.rejection("IMAGE/SVG+XML")!!.contains("possible placeholder"))
        listOf(null, "image/jpeg", "image/png", "image/webp", "image/avif",
            "application/octet-stream").forEach { assertNull(MihonPageRequestPolicy.rejection(it)) }
    }
}
