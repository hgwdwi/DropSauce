package org.koitharu.kotatsu.reader.ui.pager.vm

import okio.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.net.ssl.SSLException

class PageRetryPolicyTest {

	@Test
	fun retriesTransientDownloadIoFailure() {
		assertTrue(PageRetryPolicy.canRetryOnResume(IOException("connection reset"), isResolvable = false))
	}

	@Test
	fun doesNotRetryResolvableSslFailure() {
		assertFalse(PageRetryPolicy.canRetryOnResume(SSLException("certificate"), isResolvable = true))
	}

	@Test
	fun doesNotRetrySourceOrDecodeFailures() {
		assertFalse(PageRetryPolicy.canRetryOnResume(IllegalStateException("invalid image"), isResolvable = false))
		assertFalse(PageRetryPolicy.canRetryOnResume(IOException("decode failed"), isResolvable = true))
	}
}
