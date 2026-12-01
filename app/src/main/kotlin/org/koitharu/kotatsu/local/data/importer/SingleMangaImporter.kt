package org.koitharu.kotatsu.local.data.importer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import dagger.Reusable
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.decodeHex
import okio.buffer
import okio.sink
import okio.source
import org.koitharu.kotatsu.core.exceptions.UnsupportedFileException
import org.koitharu.kotatsu.core.util.ext.openSource
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.core.util.ext.resolveName
import org.koitharu.kotatsu.core.util.ext.writeAllCancellable
import org.koitharu.kotatsu.local.data.hasImageExtension
import org.koitharu.kotatsu.local.data.hasPdfExtension
import org.koitharu.kotatsu.local.data.hasRarExtension
import org.koitharu.kotatsu.local.data.hasZipExtension
import org.koitharu.kotatsu.local.data.isEpubFile
import org.koitharu.kotatsu.local.data.LocalStorageChanges
import org.koitharu.kotatsu.local.data.LocalStorageManager
import org.koitharu.kotatsu.local.data.isSupportedArchive
import org.koitharu.kotatsu.local.data.input.LocalMangaParser
import org.koitharu.kotatsu.local.data.input.TxtNovelConverter
import org.koitharu.kotatsu.local.data.input.IllustratedNovelEpubWriter
import org.koitharu.kotatsu.local.data.input.NovelIllustration
import java.nio.charset.Charset
import org.koitharu.kotatsu.local.domain.model.LocalManga
import org.koitharu.kotatsu.parsers.util.runCatchingCancellable
import java.io.File
import java.io.IOException
import javax.inject.Inject

@Reusable
class SingleMangaImporter @Inject constructor(
	@ApplicationContext private val context: Context,
	private val storageManager: LocalStorageManager,
	@LocalStorageChanges private val localStorageChanges: MutableSharedFlow<LocalManga?>,
) {

	private val contentResolver = context.contentResolver

	suspend fun import(uri: Uri, textCharset: Charset? = null): List<LocalManga> =
		importWithReport(uri, textCharset).books

	internal data class ImportResult(val books: List<LocalManga>, val reused: Boolean)

	internal suspend fun importWithReport(uri: Uri, textCharset: Charset? = null): ImportResult {
		val result = if (isDirectory(uri)) {
			ImportResult(importDirectory(uri), false)
		} else {
			importFile(uri, textCharset)
		}
		for (manga in result.books) {
			localStorageChanges.emit(manga)
		}
		return result
	}

	data class TextFolderResult(val books: List<LocalManga>, val failedCount: Int)

	/** Import only top-level TXT documents; each becomes an independent local book. */
	suspend fun importTextFolder(uri: Uri, textCharset: Charset? = null): TextFolderResult = withContext(Dispatchers.IO) {
		val root = DocumentFile.fromTreeUri(context, uri)
			?: throw IOException("Cannot open TXT folder")
		val files = root.listFiles().filter {
			it.isFile && it.name?.endsWith(".txt", ignoreCase = true) == true
		}.sortedBy { it.name.orEmpty() }
		if (files.isEmpty()) throw IOException("No TXT files in selected folder")
		val books = ArrayList<LocalManga>()
		var failed = 0
		var firstFailure: Throwable? = null
		for (file in files) {
			val result = runCatchingCancellable { importTextNovel(file.uri, file.requireName(), textCharset) }
			val book = result.getOrNull()
			if (book != null) {
				books.add(book)
				localStorageChanges.emit(book)
			} else {
				failed++
				val error = result.exceptionOrNull()
				if (firstFailure == null) firstFailure = error
				error?.printStackTraceDebug()
			}
		}
		if (books.isEmpty()) throw IOException("No TXT files could be imported", firstFailure)
		TextFolderResult(books, failed)
	}

	// Intentionally use currently free space: do not evict other apps’ caches to import a book.
	@android.annotation.SuppressLint("UsableSpace")
	private suspend fun importFile(uri: Uri, textCharset: Charset? = null, explicitName: String? = null): ImportResult = withContext(Dispatchers.IO) {
		val contentResolver = storageManager.contentResolver
		val name = explicitName ?: contentResolver.resolveName(uri) ?: throw IOException("Cannot fetch document name")
		require(LocalImportPreflight.safeName(name)) { "Unsafe document name" }
		if (name.endsWith(".txt", ignoreCase = true)) {
			return@withContext ImportResult(listOf(importTextNovel(uri, name, textCharset)), false)
		}
		if (!isSupportedArchive(name)) {
			throw UnsupportedFileException("Unsupported file $name on $uri")
		}
		val directory = getOutputDir()
		val stage = File.createTempFile("archive_import_", ".tmp", directory)
		var converted: File? = null
		var destination: File? = null
		try {
			runInterruptible {
				val input = contentResolver.openInputStream(uri) ?: throw IOException("Cannot open document")
				input.use { source ->
					stage.outputStream().use { output ->
						LocalImportCopy.copy(source, output, available = { directory.usableSpace })
					}
				}
			}
			val input = if (hasRarExtension(name)) {
				runInterruptible { stage.repackRarToCbz().also { converted = it } }
			} else stage
			val outputName = if (hasRarExtension(name)) name.substringBeforeLast('.') + ".cbz" else name
			val output = runInterruptible {
				synchronized(importGuard) {
					val existing = LocalImportDuplicates.find(input, directory, outputName)
					if (existing != null) existing else {
						// Repair only the empty directory created by the legacy file-import bug.
						// Never remove a populated directory or follow a symbolic link.
						val outputFile = File(directory, outputName)
						if (!java.nio.file.Files.isSymbolicLink(outputFile.toPath()) &&
							outputFile.isDirectory && outputFile.listFiles()?.isEmpty() == true && !outputFile.delete()) {
							throw IOException("Cannot remove empty legacy import directory")
						}
						val target = uniqueFile(directory, outputName)
						java.nio.file.Files.move(input.toPath(), target.toPath())
						destination = target
						target
					}
				}
			}
			ImportResult(listOf(LocalMangaParser(output).getManga(withDetails = false)), destination == null)
		} catch (e: Exception) {
			destination?.delete()
			throw e
		} finally {
			stage.delete()
			converted?.delete()
		}
	}

	/** Import a bounded, app-private temporary archive downloaded by the OPDS browser. */
	internal suspend fun importDownloadedArchive(file: File, name: String): List<LocalManga> {
		require(file.isFile && file.canonicalFile.toPath().startsWith(context.cacheDir.canonicalFile.toPath()))
		require(LocalImportPreflight.safeName(name) && name.substringAfterLast('.').lowercase() in setOf("epub", "cbz", "pdf"))
		val result = importFile(Uri.fromFile(file), explicitName = name)
		for (manga in result.books) localStorageChanges.emit(manga)
		return result.books
	}

	/** Import a user-requested offline text snapshot into the existing local library. */
	internal suspend fun importGeneratedNovel(
		title: String,
		chapters: List<TxtNovelConverter.Chapter>,
	): LocalManga = withContext(Dispatchers.IO) {
		require(chapters.isNotEmpty() && chapters.size <= 10)
		require(chapters.sumOf { it.body.length.toLong() } <= 2_000_000L)
		importGeneratedEpub(title) { output -> TxtNovelConverter.writeEpub(title, chapters, output) }
	}

	/** Import a complete illustrated snapshot into the local library. */
	internal suspend fun importGeneratedIllustratedNovel(
		title: String,
		chapters: List<IllustratedNovelEpubWriter.Chapter>,
		assets: Map<String, NovelIllustration>,
	): LocalManga = withContext(Dispatchers.IO) {
		importGeneratedEpub(title) { output -> IllustratedNovelEpubWriter.write(title, chapters, assets, output) }
	}

	private suspend fun importGeneratedEpub(
		title: String,
		write: (java.io.OutputStream) -> Unit,
	): LocalManga {
		val directory = getOutputDir()
		val safeName = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
			.trim().trim('.').take(60).trimEnd().ifBlank { "Novel" }
		val stage = File.createTempFile("online_novel_", ".tmp", directory)
		var destination: File? = null
		try {
			runInterruptible {
				stage.outputStream().use(write)
			}
			val output = synchronized(importGuard) {
				val target = uniqueFile(directory, "$safeName.epub")
				java.nio.file.Files.move(stage.toPath(), target.toPath())
				destination = target
				target
			}
			val manga = LocalMangaParser(output).getManga(withDetails = false)
			localStorageChanges.emit(manga)
			return manga
		} catch (e: Exception) {
			destination?.delete()
			throw e
		} finally {
			stage.delete()
		}
	}

	private suspend fun importTextNovel(uri: Uri, name: String, textCharset: Charset? = null): LocalManga {
		val directory = getOutputDir()
		val title = name.substringAfterLast('/').substringAfterLast('\\')
			.substringBeforeLast('.').trim().ifBlank { "未命名小说" }
		val stage = File.createTempFile("txt_import_", ".tmp", directory)
		var destination: File? = null
		try {
			runInterruptible(Dispatchers.IO) {
				val input = contentResolver.openInputStream(uri)
					?: throw IOException("Cannot open TXT document")
				val text = input.use { TxtNovelConverter.read(it, textCharset) }
				val chapters = TxtNovelConverter.chapters(text)
				stage.outputStream().use { TxtNovelConverter.writeEpub(title, chapters, it) }
			}
			val output = synchronized(importGuard) {
				val target = uniqueFile(directory, "$title.epub")
				java.nio.file.Files.move(stage.toPath(), target.toPath())
				destination = target
				target
			}
			return LocalMangaParser(output).getManga(withDetails = false)
		} catch (e: Exception) {
			destination?.delete()
			throw e
		} finally {
			stage.delete()
		}
	}

	/**
	 * CBR is only an import format: it is kept as a CBZ, so nothing past the importer has to read RAR.
	 * Many .cbr files are zips under another name and only need renaming. Replaces this file either way.
	 */
	private fun File.repackRarToCbz(): File {
		val cbz = File(parentFile, "$nameWithoutExtension.cbz")
		try {
			if (source().buffer().use { it.rangeEquals(0, ZIP_MAGIC) }) {
				if (!renameTo(cbz)) {
					throw IOException("Cannot rename $this to $cbz")
				}
				return cbz
			}
			repackRar(this, cbz) // real RAR: GitHub version only (src/github, src/fdroid)
			return cbz
		} catch (e: Exception) {
			cbz.delete()
			throw e
		} finally {
			delete()
		}
	}

	private suspend fun importDirectory(uri: Uri): List<LocalManga> = withContext(Dispatchers.IO) {
		val root = requireNotNull(DocumentFile.fromTreeUri(context, uri)) {
			"Provided uri $uri is not a tree"
		}
		// A Mihon downloads root or source folder holds many titles, each of which becomes its own manga
		val mangaDirs = root.findMangaDirs(contentResolver)
		if (mangaDirs.isNotEmpty()) {
			// Two sources can hold the same title, so each one needs a folder of its own here.
			// One unreadable title must not cost the rest of the batch; only an all-failed batch fails.
			val results = mangaDirs.map { runCatchingCancellable { importMangaDirectory(it, unique = true) } }
			results.forEach { it.exceptionOrNull()?.printStackTraceDebug() }
			results.mapNotNull { it.getOrNull() }.ifEmpty { listOf(results.first().getOrThrow()) }.flatten()
		} else {
			importMangaDirectory(root, unique = false)
		}
	}

	private suspend fun importMangaDirectory(root: DocumentFile, unique: Boolean): List<LocalManga> {
		val allFiles = root.listFiles().filterNot { isImportJunk(it.name.orEmpty()) }
		val dest = destinationDir(root.requireName(), unique)
		dest.mkdirs()
		try {
			for (docFile in allFiles) {
				docFile.copyTo(dest)
			}
			// No-op unless the folder came from Mihon and carries ComicInfo.xml
			runInterruptible { writeMihonIndex(dest) }
			val novel = splitOffNovels(dest)
			return listOfNotNull(
				LocalMangaParser(dest).getManga(withDetails = false),
				novel?.let { LocalMangaParser(it).getManga(withDetails = false) },
			)
		} catch (e: Exception) {
			// A half-copied fresh folder would show up as a broken title. A re-import merges into an
			// existing folder, which must never be wiped.
			if (unique) {
				dest.deleteRecursively()
			}
			throw e
		}
	}

	private suspend fun DocumentFile.copyTo(destDir: File) {
		if (isImportJunk(name.orEmpty())) {
			return
		}
		if (isDirectory) {
			val subDir = File(destDir, requireName())
			subDir.mkdirs()
			for (docFile in listFiles()) {
				docFile.copyTo(subDir)
			}
		} else {
			val file = File(destDir, requireName())
			source().use { input ->
				file.sink().buffer().use { output ->
					output.writeAllCancellable(input)
				}
			}
			if (hasRarExtension(file.name)) {
				runInterruptible { file.repackRarToCbz() }
			}
		}
	}

	/**
	 * A folder with EPUBs reads as a novel and would hide its comics, so when it holds both the EPUBs
	 * move out to an entry of their own: a lone book as its own file, several in a "(novel)" folder.
	 * Returns where they went, or null when nothing was split.
	 */
	private suspend fun splitOffNovels(dest: File): File? {
		val epubs = dest.listFiles { f -> f.isEpubFile }.orEmpty()
		val hasManga = epubs.isNotEmpty() && runInterruptible(Dispatchers.IO) {
			// Loose images next to the books are a cover (Calibre keeps cover.jpg there), not a chapter
			dest.walkTopDown().any { f ->
				f.isFile && (hasZipExtension(f.name) || hasPdfExtension(f.name) ||
					(hasImageExtension(f.name) && f.parentFile != dest))
			}
		}
		if (!hasManga) {
			return null
		}
		val target = if (epubs.size == 1) {
			uniqueFile(getOutputDir(), epubs.single().name)
		} else {
			destinationDir("${dest.name} (novel)", unique = true).also { it.mkdirs() }
		}
		runInterruptible(Dispatchers.IO) {
			for (epub in epubs) {
				val to = if (target.isDirectory) File(target, epub.name) else target
				if (!epub.renameTo(to)) {
					throw IOException("Cannot move ${epub.name} to $to")
				}
			}
		}
		return target
	}

	private fun uniqueFile(dir: File, name: String): File {
		val base = name.substringBeforeLast('.')
		val ext = name.substringAfterLast('.', "")
		var file = File(dir, name)
		var i = 1
		while (file.exists()) {
			file = File(dir, "${base}_$i.$ext")
			i++
		}
		return file
	}

	/**
	 * Re-importing the same folder keeps merging into it, as it always has. Only a batch import
	 * sidesteps a folder that is already taken, so two same-named titles do not end up merged.
	 */
	private suspend fun destinationDir(name: String, unique: Boolean): File {
		val outputDir = getOutputDir()
		val dest = File(outputDir, name)
		if (!unique || !dest.exists()) {
			return dest
		}
		var i = 1
		while (true) {
			val candidate = File(outputDir, "${name}_$i")
			if (!candidate.exists()) {
				return candidate
			}
			i++
		}
	}

	private suspend fun getOutputDir(): File {
		return storageManager.getDefaultWriteableDir() ?: throw IOException("External files dir unavailable")
	}

	private suspend fun DocumentFile.source() = runInterruptible(Dispatchers.IO) {
		contentResolver.openSource(uri)
	}

	private fun DocumentFile.requireName(): String {
		return name ?: throw IOException("Cannot fetch name from uri: $uri")
	}

	private fun isDirectory(uri: Uri): Boolean {
		return runCatching {
			DocumentFile.fromTreeUri(context, uri)?.isDirectory == true
		}.getOrDefault(false)
	}

	private companion object {
		private val importGuard = Any()
		private val ZIP_MAGIC = "504b0304".decodeHex()
	}
}
