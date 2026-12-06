package org.koitharu.kotatsu.mihon

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class MihonImageResponseInspectorTest {
    private fun response(bytes: ByteArray, mime: String) = Response.Builder()
        .request(Request.Builder().url("https://fixture.example/page").build())
        .protocol(Protocol.HTTP_1_1).code(200).message("OK")
        .body(bytes.toResponseBody(mime.toMediaType())).build()

    @Test fun correctsMislabeledRasterAndPreservesEntireBody() {
        val png = byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10) + ByteArray(900) { it.toByte() }
        response(png, "image/svg+xml").use { input ->
            MihonImageResponseInspector.inspect(input).use { output ->
                assertEquals("image/png", output.header("Content-Type"))
                assertEquals("image/png", output.body.contentType().toString())
                assertEquals(png.size.toLong(), output.body.contentLength())
                assertArrayEquals(png, output.body.bytes())
            }
        }
    }

    @Test fun actualSvgAndHtmlUnderImageMimeAreRejected() {
        for (body in listOf("<svg xmlns='http://www.w3.org/2000/svg'/>", "<!DOCTYPE html><html>error</html>", "{\"error\":true}")) {
            response(body.toByteArray(), "image/jpeg").use {
                assertTrue(runCatching { MihonImageResponseInspector.inspect(it) }.exceptionOrNull() is IOException)
            }
        }
    }

    @Test fun actualSvgMimeStillFailsWithoutRasterSignature() {
        response("<svg/>".toByteArray(), "image/svg+xml").use {
            assertTrue(runCatching { MihonImageResponseInspector.inspect(it) }.exceptionOrNull() is IOException)
        }
    }

    @Test fun emptyResponseRejectedAndUnknownBinaryNotGuessed() {
        response(byteArrayOf(), "image/png").use {
            assertTrue(runCatching { MihonImageResponseInspector.inspect(it) }.exceptionOrNull() is IOException)
        }
        val opaque = byteArrayOf(12, 42, 99, 88)
        response(opaque, "application/octet-stream").use {
            assertSame(it, MihonImageResponseInspector.inspect(it))
            assertArrayEquals(opaque, it.body.bytes())
        }
    }

    @Test fun svgEvidenceDoesNotExposeBodyUrlOrHeaderValues() {
        val original = response("<svg>secret-body-marker</svg>".toByteArray(), "image/svg+xml")
        original.newBuilder().request(Request.Builder()
            .url("https://fixture.example/secret-path?token=secret-token")
            .header("Referer", "https://ref.example/secret-ref")
            .header("Cookie", "session=secret-cookie").build()).build().use {
            val error = runCatching { MihonImageResponseInspector.inspect(it) }.exceptionOrNull()
            assertTrue(error is MihonImageResponseInspector.Rejected)
            val diagnostic = (error as MihonImageResponseInspector.Rejected).diagnostic
            assertTrue(diagnostic.startsWith("IMAGE_EVIDENCE["))
            assertFalse(diagnostic.contains("secret-"))
            val message = error.message!!
            assertTrue(message.endsWith(diagnostic))
            assertTrue(message.contains("status=200"))
            assertTrue(message.contains("host=fixture.example"))
            assertTrue(message.contains("kind=SVG_PREFIX"))
            assertTrue(message.contains("refererPresent=true"))
            assertTrue(message.contains("originPresent=false"))
            assertFalse(message.contains("secret-"))
        }
    }

    @Test fun declaredSvgWithUnknownBodyIsNotClaimedToBeSvg() {
        response(byteArrayOf(12, 42, 99, 88), "image/svg+xml").use {
            val message = runCatching { MihonImageResponseInspector.inspect(it) }.exceptionOrNull()!!.message!!
            assertTrue(message.contains("kind=UNKNOWN_PREFIX"))
        }
    }

    @Test fun recognizesXmlPrefixedSvgWithoutRenderingIt() {
        response("<?xml version='1.0'?><svg xmlns='http://www.w3.org/2000/svg'/>".toByteArray(),
            "image/svg+xml").use {
            val message = runCatching { MihonImageResponseInspector.inspect(it) }.exceptionOrNull()!!.message!!
            assertTrue(message.contains("kind=SVG_PREFIX"))
        }
    }

    @Test fun detectsKnownContainerPrefixesWithoutClaimingCompleteDecode() {
        assertEquals("image/jpeg", MihonImageResponseInspector.rasterMime(byteArrayOf(-1, -40, -1)))
        assertEquals("image/gif", MihonImageResponseInspector.rasterMime("GIF89a".toByteArray()))
        assertEquals("image/webp", MihonImageResponseInspector.rasterMime("RIFF0000WEBP".toByteArray()))
        assertEquals("image/avif", MihonImageResponseInspector.rasterMime("0000ftypavif".toByteArray()))
        assertEquals("image/jxl", MihonImageResponseInspector.rasterMime(byteArrayOf(-1, 10)))
        assertNull(MihonImageResponseInspector.rasterMime("not an image".toByteArray()))
    }
}
