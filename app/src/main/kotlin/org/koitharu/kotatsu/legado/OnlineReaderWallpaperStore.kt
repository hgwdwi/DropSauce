package org.koitharu.kotatsu.legado

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.IOException

/** Private, bounded, single local wallpaper. No remote requests or retained provider permission. */
internal class OnlineReaderWallpaperStore(context: Context, private val scope: Scope = Scope.ONLINE) {
    enum class Scope(val fileName: String) { ONLINE("online_wallpaper.png"), EPUB("epub_wallpaper.png") }
    private val app = context.applicationContext
    private val dir = File(app.noBackupFilesDir, "reader_appearance")
    private val target = AtomicFile(File(dir, scope.fileName))

    @Synchronized
    fun load(): Bitmap? {
        if (!target.baseFile.exists() && !File(dir, scope.fileName + ".bak").exists()) return null
        return target.openRead().use { input ->
            BitmapFactory.decodeStream(input) ?: throw IOException("Invalid wallpaper")
        }
    }

    @Synchronized
    fun importImage(uri: Uri): Bitmap {
        require(uri.scheme == "content")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create wallpaper directory")
        val stage = File.createTempFile("wallpaper-", ".stage", app.cacheDir)
        try {
            app.contentResolver.openInputStream(uri)?.use { input ->
                stage.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        total += read
                        if (total > 32L * 1024 * 1024) throw IOException("Wallpaper input too large")
                        out.write(buffer, 0, read)
                    }
                }
            } ?: throw IOException("Cannot open wallpaper")
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(stage.path, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            require(bounds.outMimeType in setOf("image/jpeg", "image/png", "image/webp"))
            require(width in 1..16000 && height in 1..16000 && width.toLong() * height <= 64_000_000L)
            var sample = 1
            while ((width + sample - 1) / sample > 2048 || (height + sample - 1) / sample > 2048) sample *= 2
            val image = BitmapFactory.decodeFile(stage.path, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }) ?: throw IOException("Cannot decode wallpaper")
            require(image.width in 1..2048 && image.height in 1..2048)
            val stream = target.startWrite()
            try {
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw IOException("Cannot encode wallpaper")
                target.finishWrite(stream)
            } catch (e: Exception) {
                target.failWrite(stream)
                throw e
            }
            return image
        } finally {
            stage.delete()
        }
    }

    @Synchronized
    fun clear() {
        target.delete()
        if (target.baseFile.exists() || File(dir, scope.fileName + ".bak").exists()) {
            throw IOException("Cannot clear wallpaper")
        }
    }
}
