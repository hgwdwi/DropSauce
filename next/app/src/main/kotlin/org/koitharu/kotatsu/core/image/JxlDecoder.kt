package org.koitharu.kotatsu.core.image

import android.graphics.Bitmap

/** Thin Kotlin entry point for the repository's decoder-only libjxl JNI library. */
object JxlDecoder {
    init {
        System.loadLibrary("jxldec")
    }

    /** Returns the image dimensions without allocating its decoded pixel buffer. */
    external fun decodeBounds(bytes: ByteArray): IntArray?

    /** Decodes the first still frame into a bounded ARGB_8888 bitmap using scanline sampling. */
    external fun decodeScaled(bytes: ByteArray, sampleSize: Int): Bitmap?
}
