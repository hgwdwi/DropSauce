package org.koitharu.kotatsu.legado

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.IOException

/** Private, bounded, single local wallpaper. No remote requests or retained provider permission. */
internal class OnlineReaderWallpaperStore(context: Context, private val scope: Scope = Scope.ONLINE,
    bookKey: String? = null) {
    enum class Scope(val fileName: String) { ONLINE("online_wallpaper.png"), EPUB("epub_wallpaper.png"), SHELF("shelf_wallpaper.png"), ONLINE_SHELF("online_shelf_wallpaper.png") }
    companion object {
        private val storageLock = Any()
        const val MAX_BOOK_WALLPAPERS = 32

        data class BookUsage(val count: Int, val bytes: Long)

        private fun bookDirectory(context: Context, scope: Scope): File {
            require(scope == Scope.ONLINE || scope == Scope.EPUB)
            return File(context.applicationContext.noBackupFilesDir,
                if (scope == Scope.EPUB) "reader_appearance/local_books" else "reader_appearance/books")
        }

        private fun bookFiles(context: Context, scope: Scope): List<File> {
            val dir = bookDirectory(context, scope)
            return dir.listFiles().orEmpty().filter { file ->
                file.isFile && BookWallpaperKey.valid(file.name.substringBefore(".png")) &&
                    (file.name.endsWith(".png") || file.name.endsWith(".png.bak") || file.name.endsWith(".png.new"))
            }
        }

        fun bookUsage(context: Context, scope: Scope): BookUsage = synchronized(storageLock) {
            val files = bookFiles(context, scope)
            BookUsage(files.map { it.name.substringBefore(".png") }.distinct().size, files.sumOf { it.length() })
        }

        fun clearBookWallpapers(context: Context, scope: Scope): Boolean = synchronized(storageLock) {
            bookFiles(context, scope).map { it.name.substringBefore(".png") }.distinct().forEach { key ->
                AtomicFile(File(bookDirectory(context, scope), "$key.png")).delete()
            }
            bookFiles(context, scope).isEmpty()
        }
    }
    init { require(bookKey == null || (scope in setOf(Scope.ONLINE, Scope.EPUB) && BookWallpaperKey.valid(bookKey))) }
    private val app = context.applicationContext
    private val bookScoped = bookKey != null
    private val dir = File(app.noBackupFilesDir, when {
        !bookScoped -> "reader_appearance"
        scope == Scope.EPUB -> "reader_appearance/local_books"
        else -> "reader_appearance/books"
    })
    private val fileName = if (bookKey == null) scope.fileName else "$bookKey.png"
    private val target = AtomicFile(File(dir, fileName))

    private fun exists() = target.baseFile.exists() || File(dir, "$fileName.bak").exists() || File(dir, "$fileName.new").exists()

    fun load(): Bitmap? = synchronized(storageLock) {
        if (!exists()) return@synchronized null
        return@synchronized target.openRead().use { input ->
            BitmapFactory.decodeStream(input) ?: throw IOException("Invalid wallpaper")
        }
    }

    fun importImage(uri: Uri): Bitmap = synchronized(storageLock) {
        require(uri.scheme == "content")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create wallpaper directory")
        if (bookScoped && !exists()) {
            val count = dir.list().orEmpty().map { it.substringBefore(".png") }
                .filter(BookWallpaperKey::valid).distinct().size
            require(count < MAX_BOOK_WALLPAPERS) { "Book wallpaper limit reached" }
        }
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
            image
        } finally {
            stage.delete()
        }
    }

    fun clear() = synchronized(storageLock) {
        target.delete()
        if (exists()) {
            throw IOException("Cannot clear wallpaper")
        }
    }
}
