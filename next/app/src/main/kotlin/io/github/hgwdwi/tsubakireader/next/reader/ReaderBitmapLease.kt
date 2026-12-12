package io.github.hgwdwi.tsubakireader.next.reader

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns one decoded Android bitmap for exactly one reader-page composition.
 *
 * Compose's ImageBitmap is a lightweight wrapper around the native bitmap; it does
 * not own or deterministically release the pixel allocation. The page composable
 * closes this lease from DisposableEffect when the page leaves composition.
 */
internal class ReaderBitmapLease(bitmap: Bitmap) : AutoCloseable {
    private val ownedBitmap = bitmap
    private val closed = AtomicBoolean(false)

    val imageBitmap: ImageBitmap = bitmap.asImageBitmap()

    override fun close() {
        if (closed.compareAndSet(false, true) && !ownedBitmap.isRecycled) {
            ownedBitmap.recycle()
        }
    }
}
