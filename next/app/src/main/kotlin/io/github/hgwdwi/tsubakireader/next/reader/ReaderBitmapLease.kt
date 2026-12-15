package io.github.hgwdwi.tsubakireader.next.reader

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns one decoded Android bitmap for exactly one reader-page composition.
 *
 * Compose's ImageBitmap is a lightweight wrapper around the native bitmap; it does
 * not own or deterministically release the pixel allocation. The page composable
 * closes this lease from DisposableEffect when the page leaves composition.
 */
internal class ReaderBitmapLease(
    bitmap: Bitmap,
    private val memoryReservation: AutoCloseable? = null,
) : AutoCloseable {
    private val ownedBitmap = bitmap
    private val closed = AtomicBoolean(false)

    val imageBitmap: ImageBitmap = bitmap.asImageBitmap()

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            try {
                if (!ownedBitmap.isRecycled) ownedBitmap.recycle()
            } finally {
                memoryReservation?.close()
            }
        }
    }
}

@Composable
internal fun ReaderBitmapLeaseEffect(lease: ReaderBitmapLease?) {
    DisposableEffect(lease) {
        onDispose { lease?.close() }
    }
}
