package org.koitharu.kotatsu.comic.source.cache

import org.koitharu.kotatsu.comic.source.ComicImageFormat

import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koitharu.kotatsu.comic.source.ComicPage
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

internal data class ComicOfflineChapterSnapshot(
    val totalPages: Int,
    val downloadedPages: Int,
    val totalBytes: Long,
    val isComplete: Boolean,
)

internal data class ComicOfflineAuditReport(
    val chaptersScanned: Int,
    val verifiedPages: Int,
    val removedCorruptPages: Int,
    val removedOrphanFiles: Int,
    val unreadableManifests: Int,
    val totalBytes: Long,
)

internal data class ComicOfflineAuditProgress(
    val processedChapters: Int,
    val totalChapters: Int,
    val verifiedPages: Int,
    val removedCorruptPages: Int,
    val removedOrphanFiles: Int,
    val unreadableManifests: Int,
)

internal data class ComicOfflineChapterRecord(
    val id: String,
    val sourceId: String,
    val sourceScopeHash: String,
    val workKey: String,
    val workTitle: String,
    val chapterTitle: String,
    val chapterOrdinal: Int,
    val pages: List<ComicPage>,
    val downloadedPages: Int,
    val totalBytes: Long,
    val isComplete: Boolean,
    val lastPageIndex: Int,
    val lastModified: Long,
)

internal data class ComicOfflineBackupExportReport(
    val chapters: Int,
    val pages: Int,
    val totalBytes: Long,
    val skippedInvalidChapters: Int,
    val skippedInvalidPages: Int,
)

internal data class ComicOfflineBackupRestoreReport(
    val importedChapters: Int,
    val skippedExistingChapters: Int,
    val restoredPages: Int,
    val restoredBytes: Long,
)

private fun moveDirectoryAtomically(source: File, destination: File) {
    Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
}

private fun syncDirectoryMetadata(directory: File) {
    // Gradle JVM unit tests run on a host VM without Android's libcore syscall bridge.
    // The Android runtime opens the known directory path read-only and calls Os.fsync
    // to flush directory-entry changes. O_DIRECTORY is not exposed by all SDK stubs.
    if (!System.getProperty("java.vm.name").orEmpty().contains("Dalvik", ignoreCase = true)) return
    val descriptor = Os.open(
        directory.absolutePath,
        OsConstants.O_RDONLY,
        0,
    )
    try {
        Os.fsync(descriptor)
    } finally {
        Os.close(descriptor)
    }
}

internal class ComicOfflineChapterStore(
    private val root: File,
    private val maxTotalBytes: Long = DEFAULT_TOTAL_BYTES,
    private val maxChapterBytes: Long = DEFAULT_CHAPTER_BYTES,
    private val maxChapters: Int = DEFAULT_CHAPTERS,
    private val directoryMover: (File, File) -> Unit = ::moveDirectoryAtomically,
    private val directoryDeleter: (File) -> Boolean = { it.deleteRecursively() },
    private val directorySyncer: (File) -> Unit = ::syncDirectoryMetadata,
) {
    init {
        require(maxTotalBytes > 0 && maxChapterBytes > 0 && maxChapterBytes <= maxTotalBytes)
        require(maxChapters > 0)
        synchronized(guard) {
            recoverEvictionTransactions()
            recoverRestoreStaging()
        }
    }

    fun readPage(page: ComicPage, pageCount: Int, sourceScope: String): CachedComicPageImage? =
        synchronized(guard) {
            validatePage(page, pageCount)
            val key = chapterKey(page.sourceId, page.chapterUrl, sourceScope)
            val directory = chapterDirectory(key)
            val manifest = readManifest(directory) ?: return@synchronized null
            if (manifest.pageCount != pageCount) return@synchronized null
            val entry = manifest.pages[page.index] ?: return@synchronized null
            if (entry.key != ComicPageCacheKey.create(page, sourceScope)) return@synchronized null
            if (entry.urlHash.isNotBlank() && entry.urlHash != hashUrl(page.url)) return@synchronized null
            val file = pageFile(directory, entry) ?: return@synchronized null
            val bytes = readBounded(file, entry.bytes)
            if (bytes == null || sha256(bytes) != entry.sha256 || !ComicImageFormat.isValidEncodedFormat(entry.mime, bytes)) {
                invalidate(directory, manifest, page.index, entry)
                return@synchronized null
            }
            directory.setLastModified(System.currentTimeMillis())
            CachedComicPageImage(entry.mime, bytes)
        }

    fun putPage(
        page: ComicPage,
        pageCount: Int,
        sourceScope: String,
        mime: String,
        bytes: ByteArray,
        protectedChapterIds: Set<String> = emptySet(),
    ) = synchronized(guard) {
        validatePage(page, pageCount)
        require(bytes.size in 1..MAX_PAGE_BYTES) { "Comic page exceeds the offline size limit" }
        require(ComicImageFormat.isValidEncodedFormat(mime, bytes)) { "Comic page MIME signature mismatch" }

        val chapterKey = chapterKey(page.sourceId, page.chapterUrl, sourceScope)
        ensureRootDirectory()
        val directory = chapterDirectory(chapterKey)
        validateProtectedChapterIds(protectedChapterIds)

        val prior = readManifest(directory)
        val manifest = if (prior?.pageCount == pageCount) prior else Manifest(chapterKey, pageCount, emptyMap())
        // Remove crash leftovers before calculating the exact budget delta.
        cleanOrphans(directory, manifest)
        val pageKey = ComicPageCacheKey.create(page, sourceScope)
        val digest = sha256(bytes)
        val extension = requireNotNull(ComicImageFormat.extension(mime))
        val fileName = "$pageKey-$digest.$extension"
        val target = File(directory, fileName)
        val previousEntry = manifest.pages[page.index]
        val previousFile = previousEntry?.let { pageFile(directory, it) }
        val existingTargetValid = target.isFile &&
            target.length() == bytes.size.toLong() &&
            readBounded(target, bytes.size.toLong())?.let(::sha256) == digest
        val addedBytes = if (existingTargetValid) 0L else bytes.size.toLong()
        val removedBytes = previousFile?.takeIf { it != target && it.isFile }?.length() ?: 0L
        val entry = PageEntry(pageKey, fileName, mime, bytes.size.toLong(), digest, hashUrl(page.url))
        val updated = manifest.copy(pages = manifest.pages + (page.index to entry))
        val manifestFile = File(directory, MANIFEST_FILE)
        val oldManifestBytes = manifestFile.takeIf(File::isFile)?.length() ?: 0L
        val encodedManifest = encodeManifest(updated)
        val manifestDelta = encodedManifest.size.toLong() - oldManifestBytes
        val delta = addedBytes - removedBytes + manifestDelta

        require(directoryBytes(directory) + delta <= maxChapterBytes) {
            "Offline chapter storage limit reached"
        }
        ensureCapacity(directory, delta, protectedChapterIds)
        if (!directory.isDirectory) {
            require(directory.mkdirs()) { "Cannot create offline chapter directory" }
            directorySyncer(root)
        }

        var createdTarget = false
        try {
            if (!existingTargetValid) {
                writeAtomically(target, bytes)
                createdTarget = true
            }
            writeManifest(directory, encodedManifest)
            previousFile?.takeIf { it != target }?.delete()
            cleanOrphans(directory, updated)
            directory.setLastModified(System.currentTimeMillis())
        } catch (error: Throwable) {
            if (createdTarget && previousFile != target && error !is AtomicWriteDurabilityException) target.delete()
            throw error
        }
    }

    fun snapshot(pages: List<ComicPage>, sourceScope: String): ComicOfflineChapterSnapshot =
        synchronized(guard) {
            validatePages(pages)
            val first = pages.first()
            val chapterKey = chapterKey(first.sourceId, first.chapterUrl, sourceScope)
            val manifest = readManifest(chapterDirectory(chapterKey))
            var downloaded = 0
            var bytes = 0L
            for (page in pages) {
                val cached = readPage(page, pages.size, sourceScope)
                if (cached != null) {
                    downloaded++
                    bytes += cached.bytes.size
                }
            }
            val matchingManifest = manifest?.pageCount == pages.size
            ComicOfflineChapterSnapshot(
                totalPages = pages.size,
                downloadedPages = downloaded,
                totalBytes = bytes,
                isComplete = matchingManifest && downloaded == pages.size,
            )
        }

    /**
     * Persist page URL fingerprints and non-secret work/chapter metadata before download.
     * This is the durable index that lets the offline library open after process death and
     * without loading the source directory again. Raw URLs, rules, headers and cookies are never stored.
     */
    fun registerChapter(
        pages: List<ComicPage>,
        sourceScope: String,
        workUrl: String,
        workTitle: String,
        chapterTitle: String,
        chapterOrdinal: Int,
        protectedChapterIds: Set<String> = emptySet(),
    ): String = synchronized(guard) {
        validatePages(pages)
        require(workUrl.length in 1..8192)
        require(workTitle.isNotBlank() && workTitle.length <= MAX_TITLE_LENGTH)
        require(chapterTitle.isNotBlank() && chapterTitle.length <= MAX_TITLE_LENGTH)
        require(chapterOrdinal in 0..MAX_PAGES)

        val first = pages.first()
        val key = chapterKey(first.sourceId, first.chapterUrl, sourceScope)
        ensureRootDirectory()
        val directory = chapterDirectory(key)
        validateProtectedChapterIds(protectedChapterIds)

        val previousManifest = readManifest(directory)
        val prior = previousManifest?.takeIf { it.pageCount == pages.size }
        val pageUrlHashes = pages.map { hashUrl(it.url) }
        val canRetain = prior != null && (
            prior.pageUrlHashes == pageUrlHashes ||
                (prior.pageUrlHashes.isEmpty() && prior.pages.all { (index, entry) ->
                    pages.getOrNull(index)?.let { ComicPageCacheKey.create(it, sourceScope) == entry.key } == true
                })
            )
        val retainedPages = if (canRetain) {
            prior!!.pages.filter { (index, entry) ->
                pages.getOrNull(index)?.let { ComicPageCacheKey.create(it, sourceScope) == entry.key } == true
            }.mapValues { (index, entry) ->
                if (entry.urlHash != pageUrlHashes[index]) entry.copy(urlHash = pageUrlHashes[index]) else entry
            }
        } else emptyMap()
        val next = Manifest(
            chapterKey = key,
            pageCount = pages.size,
            pages = retainedPages,
            sourceId = first.sourceId,
            sourceScopeHash = sha256(sourceScope.toByteArray(Charsets.UTF_8)),
            workKey = sha256(workUrl.toByteArray(Charsets.UTF_8)),
            workTitle = workTitle,
            chapterTitle = chapterTitle,
            chapterOrdinal = chapterOrdinal,
            pageUrlHashes = pageUrlHashes,
            lastPageIndex = prior?.lastPageIndex?.coerceIn(pages.indices) ?: 0,
        )
        val encoded = encodeManifest(next)
        val manifestFile = File(directory, MANIFEST_FILE)
        val oldManifestBytes = manifestFile.takeIf(File::isFile)?.length() ?: 0L
        val removedBytes = if (canRetain) 0L else previousManifest?.pages?.values.orEmpty().sumOf { entry ->
            pageFile(directory, entry)?.takeIf(File::isFile)?.length() ?: 0L
        }
        val delta = encoded.size.toLong() - oldManifestBytes - removedBytes
        require(directoryBytes(directory) + delta <= maxChapterBytes) {
            "Offline chapter storage limit reached"
        }
        ensureCapacity(directory, delta, protectedChapterIds)
        if (!directory.isDirectory) {
            require(directory.mkdirs()) { "Cannot create offline chapter directory" }
            directorySyncer(root)
        }
        writeManifest(directory, encoded)
        cleanOrphans(directory, next)
        directory.setLastModified(System.currentTimeMillis())
        key
    }

    /** Returns only indexed chapters; page bytes are checked lazily when opened. */
    fun listChapters(): List<ComicOfflineChapterRecord> = synchronized(guard) {
        chapterDirectories().asSequence()
            .mapNotNull { directory ->
                val manifest = readManifest(directory) ?: return@mapNotNull null
                if (!hasCatalogMetadata(manifest)) return@mapNotNull null
                val offlineChapterUrl = "offline://${directory.name}"
                val pages = manifest.pageUrlHashes.mapIndexed { index, _ ->
                    ComicPage(manifest.sourceId, offlineChapterUrl, "$offlineChapterUrl/$index", index)
                }
                var downloaded = 0
                var bytes = 0L
                for ((index, entry) in manifest.pages) {
                    if (pages.getOrNull(index) == null ||
                        entry.urlHash != manifest.pageUrlHashes.getOrNull(index)) continue
                    val file = pageFile(directory, entry) ?: continue
                    // Stream the digest with a fixed buffer: catalog refresh must not allocate
                    // another full-size image for every page in a large offline library.
                    if (isVerifiedPageFile(file, entry)) {
                        downloaded++
                        bytes += entry.bytes
                    }
                }
                ComicOfflineChapterRecord(
                    id = directory.name,
                    sourceId = manifest.sourceId,
                    sourceScopeHash = manifest.sourceScopeHash,
                    workKey = manifest.workKey,
                    workTitle = manifest.workTitle,
                    chapterTitle = manifest.chapterTitle,
                    chapterOrdinal = manifest.chapterOrdinal,
                    pages = pages,
                    downloadedPages = downloaded,
                    totalBytes = bytes,
                    isComplete = downloaded == pages.size,
                    lastPageIndex = manifest.lastPageIndex.coerceIn(pages.indices),
                    lastModified = directory.lastModified(),
                )
            }
            .sortedWith(compareByDescending<ComicOfflineChapterRecord> { it.lastModified }
                .thenBy { it.workTitle.lowercase(java.util.Locale.ROOT) }
                .thenBy { it.chapterOrdinal })
            .toList()
    }

    /** Reads one page using only the persisted chapter ID and index; no source config is needed. */
    fun readOfflinePage(chapterId: String, pageIndex: Int): CachedComicPageImage? =
        synchronized(guard) {
            if (!CHAPTER_KEY.matches(chapterId)) return@synchronized null
            val directory = chapterDirectory(chapterId)
            val manifest = readManifest(directory) ?: return@synchronized null
            if (!hasCatalogMetadata(manifest) || pageIndex !in manifest.pageUrlHashes.indices) return@synchronized null
            val entry = manifest.pages[pageIndex] ?: return@synchronized null
            if (entry.urlHash != manifest.pageUrlHashes[pageIndex]) return@synchronized null
            val file = pageFile(directory, entry) ?: return@synchronized null
            val bytes = readBounded(file, entry.bytes)
            if (bytes == null || sha256(bytes) != entry.sha256 || !ComicImageFormat.isValidEncodedFormat(entry.mime, bytes)) {
                invalidate(directory, manifest, pageIndex, entry)
                return@synchronized null
            }
            directory.setLastModified(System.currentTimeMillis())
            CachedComicPageImage(entry.mime, bytes)
        }

    /**
     * Exports one complete offline chapter as a CBZ without consulting its source or network.
     * The store guard remains held for the complete two-pass export so deletion or repair cannot
     * change page payloads between archive preflight and writing.
     */
    fun exportOfflineChapterAsCbz(
        chapterId: String,
        outputFactory: () -> OutputStream,
    ): Long = synchronized(guard) {
            require(CHAPTER_KEY.matches(chapterId)) { "Invalid offline chapter ID" }
            val record = listChapters().firstOrNull { it.id == chapterId }
                ?: throw IllegalArgumentException("Offline chapter was not found")
            require(record.isComplete) { "Only complete offline chapters can be exported" }
            ComicOfflineCbzExporter.write(
                seriesTitle = record.workTitle,
                chapterTitle = record.chapterTitle,
                chapterOrdinal = record.chapterOrdinal,
                pageCount = record.pages.size,
                pageReader = { index ->
                    readOfflinePage(chapterId, index)?.let { page ->
                        ComicOfflineCbzPage(page.mime, page.bytes)
                    }
                },
                outputFactory = outputFactory,
            )
        }

    /**
     * Writes a portable ZIP backup using only verified local chapter data.
     * The destination factory is invoked only after every selected chapter has been preflighted.
     * Raw source URLs, source rules, headers, cookies and source-scope values are never serialized.
     */
    fun exportBackup(
        outputFactory: () -> OutputStream,
        chapterIds: Set<String>? = null,
    ): ComicOfflineBackupExportReport = synchronized(guard) {
        val selectedIds = chapterIds?.toSet()
        selectedIds?.let { ids ->
            require(ids.isNotEmpty() && ids.all(CHAPTER_KEY::matches)) {
                "Invalid offline comic backup selection"
            }
        }
        val directories = chapterDirectories().sortedBy(File::getName)
        val selectedDirectories = if (selectedIds == null) {
            directories
        } else {
            val byId = directories.associateBy(File::getName)
            require(selectedIds.all { byId.containsKey(it) }) {
                "One or more selected offline chapters no longer exist"
            }
            selectedIds.sorted().map { byId.getValue(it) }
        }

        data class ExportChapter(
            val id: String,
            val pageCount: Int,
            val downloadedPages: Int,
            val pageBytes: Long,
        )

        var skipped = 0
        var skippedPages = 0
        val chapters = selectedDirectories.mapNotNull { directory ->
            val manifest = readManifest(directory)
            if (manifest == null || !hasCatalogMetadata(manifest)) {
                skipped++
                require(selectedIds == null) { "A selected chapter has an invalid manifest" }
                return@mapNotNull null
            }
            val verifiedPages = manifest.pages.toSortedMap().mapNotNull { (index, entry) ->
                val file = pageFile(directory, entry)
                if (file != null && entry.urlHash == manifest.pageUrlHashes.getOrNull(index) &&
                    isVerifiedPageFile(file, entry)) {
                    index to entry
                } else {
                    null
                }
            }
            skippedPages += manifest.pages.size - verifiedPages.size
            val safeManifest = manifest.copy(pages = verifiedPages.toMap())
            val encoded = encodeManifest(safeManifest)
            val pageBytes = verifiedPages.sumOf { it.second.bytes }
            require(pageBytes + encoded.size <= maxChapterBytes) {
                "Offline chapter exceeds the backup chapter limit"
            }
            ExportChapter(directory.name, manifest.pageCount, verifiedPages.size, pageBytes)
        }
        require(chapters.isNotEmpty()) { "There are no valid offline comic chapters to back up" }
        require(chapters.size <= maxChapters)
        val totalBytes = chapters.sumOf { it.pageBytes }
        require(totalBytes <= maxTotalBytes) { "Offline comic backup exceeds the storage limit" }
        val totalPages = chapters.sumOf { it.downloadedPages }
        require(totalPages + chapters.size + 1 <= MAX_BACKUP_ENTRIES) {
            "Offline comic backup contains too many entries"
        }
        val document = BackupDocument(
            version = BACKUP_VERSION,
            chapters = chapters.map { chapter ->
                BackupChapterDocument(
                    id = chapter.id,
                    pageCount = chapter.pageCount,
                    downloadedPages = chapter.downloadedPages,
                    totalBytes = chapter.pageBytes,
                )
            },
        )
        val rootManifest = JSON.encodeToString(BackupDocument.serializer(), document)
            .toByteArray(Charsets.UTF_8)
        require(rootManifest.size <= MAX_BACKUP_MANIFEST_BYTES)

        ZipOutputStream(BufferedOutputStream(outputFactory())).use { zip ->
            zip.putNextEntry(ZipEntry(BACKUP_MANIFEST_FILE).apply { time = 0L })
            zip.write(rootManifest)
            zip.closeEntry()
            for (chapter in chapters) {
                val directory = chapterDirectory(chapter.id)
                val manifest = readManifest(directory)
                    ?: throw IllegalStateException("Offline chapter changed during backup")
                val verifiedPages = manifest.pages.toSortedMap().mapNotNull { (index, entry) ->
                    val file = pageFile(directory, entry)
                    if (file != null && entry.urlHash == manifest.pageUrlHashes.getOrNull(index) &&
                        isVerifiedPageFile(file, entry)) {
                        index to (entry to file)
                    } else {
                        null
                    }
                }
                val safeManifest = manifest.copy(pages = verifiedPages.associate { it.first to it.second.first })
                val encodedManifest = encodeManifest(safeManifest)
                val pageBytes = verifiedPages.sumOf { it.second.first.bytes }
                require(manifest.pageCount == chapter.pageCount &&
                    verifiedPages.size == chapter.downloadedPages &&
                    pageBytes == chapter.pageBytes) {
                    "Offline chapter changed during backup"
                }
                zip.putNextEntry(
                    ZipEntry("chapters/${chapter.id}/$MANIFEST_FILE").apply { time = 0L },
                )
                zip.write(encodedManifest)
                zip.closeEntry()
                for ((_, pair) in verifiedPages) {
                    val (entry, file) = pair
                    val path = "chapters/${chapter.id}/${entry.fileName}"
                    zip.putNextEntry(ZipEntry(path).apply { time = 0L })
                    val digest = MessageDigest.getInstance("SHA-256")
                    var copied = 0L
                    file.inputStream().buffered().use { input ->
                        val buffer = ByteArray(HASH_BUFFER_BYTES)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            copied += count
                            require(copied <= entry.bytes) { "Offline page changed during backup" }
                            digest.update(buffer, 0, count)
                            zip.write(buffer, 0, count)
                        }
                    }
                    zip.closeEntry()
                    require(copied == entry.bytes && digest.digest().toHex() == entry.sha256) {
                        "Offline page changed during backup"
                    }
                }
            }
        }
        ComicOfflineBackupExportReport(
            chapters = chapters.size,
            pages = totalPages,
            totalBytes = totalBytes,
            skippedInvalidChapters = skipped,
            skippedInvalidPages = skippedPages,
        )
    }

    /**
     * Restores a portable ZIP backup by staging and validating every chapter before commit.
     * Duplicate chapter IDs are skipped; restore never evicts existing offline data.
     * Each chapter directory is committed with one atomic rename, so no partial chapter is visible.
     */
    fun restoreBackup(input: InputStream): ComicOfflineBackupRestoreReport = synchronized(guard) {
        ensureRootDirectory()
        val staging = File(root, RESTORE_TXN_PREFIX + UUID.randomUUID().toString().replace("-", ""))
        require(staging.mkdirs()) { "Cannot create offline comic restore staging directory" }
        val committed = ArrayList<File>()
        try {
            val chapterStaging = File(staging, "chapters")
            require(chapterStaging.mkdirs())
            val seenEntries = HashSet<String>()
            var totalUncompressed = 0L
            var backupManifest: ByteArray? = null
            var entryCount = 0
            val stagedChapterIds = HashSet<String>()
            val stagedPageCounts = HashMap<String, Int>()
            val stagedChapterBytes = HashMap<String, Long>()

            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory) { "Directory entries are not allowed in comic backups" }
                    require(seenEntries.add(entry.name)) { "Comic backup contains duplicate ZIP entries" }
                    entryCount++
                    require(entryCount <= MAX_BACKUP_ENTRIES) { "Comic backup contains too many entries" }

                    if (entry.name == BACKUP_MANIFEST_FILE) {
                        require(backupManifest == null) { "Comic backup has multiple root manifests" }
                        val bytes = readZipEntryBounded(zip, MAX_BACKUP_MANIFEST_BYTES.toLong())
                        totalUncompressed += bytes.size
                        backupManifest = bytes
                    } else {
                        val match = BACKUP_CHAPTER_ENTRY.matchEntire(entry.name)
                            ?: throw IllegalArgumentException("Comic backup contains an unexpected path")
                        val chapterId = match.groupValues[1]
                        val fileName = match.groupValues[2]
                        if (stagedChapterIds.add(chapterId)) {
                            require(stagedChapterIds.size <= maxChapters) {
                                "Comic backup contains too many chapters"
                            }
                        }
                        if (fileName != MANIFEST_FILE) {
                            val pageCount = (stagedPageCounts[chapterId] ?: 0) + 1
                            require(pageCount <= MAX_PAGES) { "Comic backup chapter contains too many pages" }
                            stagedPageCounts[chapterId] = pageCount
                        }
                        val entryLimit = if (fileName == MANIFEST_FILE) {
                            MAX_MANIFEST_BYTES.toLong()
                        } else {
                            MAX_PAGE_BYTES.toLong()
                        }
                        val chapterBytes = stagedChapterBytes[chapterId] ?: 0L
                        val remainingChapterBytes = maxChapterBytes - chapterBytes
                        require(remainingChapterBytes > 0L) {
                            "Comic backup chapter exceeds the offline chapter limit"
                        }
                        val directory = File(chapterStaging, chapterId)
                        if (!directory.exists()) require(directory.mkdir())
                        val destination = File(directory, fileName)
                        require(destination.parentFile == directory && !destination.exists())
                        val copied = FileOutputStream(destination).use { output ->
                            val written = copyZipEntryBounded(zip, output, minOf(entryLimit, remainingChapterBytes))
                            output.fd.sync()
                            written
                        }
                        stagedChapterBytes[chapterId] = chapterBytes + copied
                        totalUncompressed += copied
                    }
                    require(
                totalUncompressed <= maxTotalBytes +
                    maxChapters.toLong() * MAX_MANIFEST_BYTES + MAX_BACKUP_MANIFEST_BYTES,
            ) {
                        "Comic backup exceeds the restore size limit"
                    }
                    zip.closeEntry()
                }
            }

            val rootBytes = requireNotNull(backupManifest) { "Comic backup root manifest is missing" }
            val document = JSON.decodeFromString(BackupDocument.serializer(), rootBytes.toString(Charsets.UTF_8))
            require(document.version == BACKUP_VERSION) { "Unsupported comic backup version" }
            require(document.chapters.isNotEmpty() && document.chapters.size <= maxChapters)
            require(document.chapters.map { it.id }.distinct().size == document.chapters.size)
            require(document.chapters.all { CHAPTER_KEY.matches(it.id) })
            val expectedIds = document.chapters.mapTo(LinkedHashSet()) { it.id }
            val stagedIds = chapterStaging.listFiles().orEmpty().filter(File::isDirectory)
                .mapTo(LinkedHashSet()) { it.name }
            require(stagedIds == expectedIds) { "Comic backup chapter index does not match its contents" }

            val chapterSizes = LinkedHashMap<String, Long>()
            for (chapterDocument in document.chapters) {
                val directory = File(chapterStaging, chapterDocument.id)
                val manifest = readManifest(directory)
                    ?: throw IllegalArgumentException("Comic backup contains an invalid chapter manifest")
                require(hasCatalogMetadata(manifest))
                require(manifest.pageCount == chapterDocument.pageCount)
                require(manifest.pages.size == chapterDocument.downloadedPages)
                val pageBytes = manifest.pages.values.sumOf { it.bytes }
                require(pageBytes == chapterDocument.totalBytes)
                val referencedFiles = manifest.pages.values.mapTo(HashSet()) { it.fileName }
                val actualFiles = directory.listFiles().orEmpty().filter(File::isFile).mapTo(HashSet()) { it.name }
                require(actualFiles == referencedFiles + MANIFEST_FILE) {
                    "Comic backup contains missing or unreferenced chapter files"
                }
                for ((index, page) in manifest.pages) {
                    require(page.urlHash == manifest.pageUrlHashes.getOrNull(index))
                    val file = pageFile(directory, page)
                        ?: throw IllegalArgumentException("Comic backup contains an invalid page path")
                    require(isVerifiedPageFile(file, page)) {
                        "Comic backup contains a corrupt page payload"
                    }
                    // A backup is untrusted: a matching hash and prefix do not prove static WebP.
                    // Read only one already size-bounded WebP page at a time before committing.
                    if (page.mime == "image/webp") {
                        val bytes = requireNotNull(readBounded(file, page.bytes))
                        require(ComicImageFormat.isValidEncodedFormat(page.mime, bytes)) {
                            "Comic backup contains an invalid or animated WebP payload"
                        }
                    }
                }
                val chapterSize = directoryBytes(directory)
                require(chapterSize <= maxChapterBytes) { "Restored chapter exceeds the offline chapter limit" }
                chapterSizes[chapterDocument.id] = chapterSize
                // Flush every staged page/manifest directory entry before the chapter becomes visible.
                directorySyncer(directory)
            }
            directorySyncer(chapterStaging)
            require(seenEntries == buildSet {
                add(BACKUP_MANIFEST_FILE)
                for (id in expectedIds) {
                    add("chapters/$id/$MANIFEST_FILE")
                    val manifest = readManifest(File(chapterStaging, id))
                        ?: throw IllegalArgumentException("Comic backup contains an invalid chapter manifest")
                    manifest.pages.values.forEach { add("chapters/$id/${it.fileName}") }
                }
            }) { "Comic backup ZIP entries do not match the manifests" }

            val existingIds = chapterDirectories().mapTo(HashSet()) { it.name }
            val incoming = document.chapters.filterNot { it.id in existingIds }
            val skipped = document.chapters.size - incoming.size
            val currentBytes = chapterDirectories().sumOf(::directoryBytes)
            val incomingBytes = incoming.sumOf { chapterSizes.getValue(it.id) }
            require(chapterDirectories().size + incoming.size <= maxChapters) {
                "Offline comic chapter limit would be exceeded"
            }
            require(currentBytes + incomingBytes <= maxTotalBytes) {
                "Offline comic storage budget is insufficient for this restore"
            }

            for (chapter in incoming) {
                val source = File(chapterStaging, chapter.id)
                val destination = chapterDirectory(chapter.id)
                check(!destination.exists())
                directoryMover(source, destination)
                committed += destination
                directorySyncer(chapterStaging)
                directorySyncer(root)
            }
            ComicOfflineBackupRestoreReport(
                importedChapters = incoming.size,
                skippedExistingChapters = skipped,
                restoredPages = incoming.sumOf { documentChapter ->
                    val manifest = readManifest(chapterDirectory(documentChapter.id))
                        ?: throw IllegalStateException("Restored chapter failed post-commit validation")
                    manifest.pages.size
                },
                restoredBytes = incoming.sumOf { chapter ->
                    document.chapters.first { it.id == chapter.id }.totalBytes
                },
            )
        } catch (error: Throwable) {
            committed.asReversed().forEach { directory ->
                runCatching {
                    check(directoryDeleter(directory)) { "Cannot roll back a restored comic chapter" }
                }.onFailure(error::addSuppressed)
            }
            throw error
        } finally {
            staging.deleteRecursively()
            runCatching { directorySyncer(root) }
        }
    }

    private fun readZipEntryBounded(input: InputStream, limit: Long): ByteArray {
        val output = ByteArrayOutputStream()
        copyZipEntryBounded(input, output, limit)
        return output.toByteArray()
    }

    private fun copyZipEntryBounded(input: InputStream, output: OutputStream, limit: Long): Long {
        var copied = 0L
        val buffer = ByteArray(HASH_BUFFER_BYTES)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            copied += count
            require(copied <= limit) { "Comic backup entry exceeds its size limit" }
            output.write(buffer, 0, count)
        }
        return copied
    }

    private fun recoverRestoreStaging() {
        if (!root.isDirectory) return
        root.listFiles().orEmpty()
            .filter { it.isDirectory && it.name.startsWith(RESTORE_TXN_PREFIX) }
            .forEach { staging ->
                check(directoryDeleter(staging)) {
                    "Cannot remove an interrupted comic restore staging directory"
                }
                directorySyncer(root)
            }
    }

    /**
     * Finds the closest intact page for an offline resume point without loading image payloads
     * into memory. Invalid entries encountered on the way are removed from the catalog.
     * Ties prefer the earlier page so resume behavior is deterministic.
     */
    fun findNearestVerifiedOfflinePage(chapterId: String, preferredIndex: Int): Int? =
        synchronized(guard) {
            if (!CHAPTER_KEY.matches(chapterId)) return@synchronized null
            val directory = chapterDirectory(chapterId)
            var manifest = readManifest(directory) ?: return@synchronized null
            if (!hasCatalogMetadata(manifest) || preferredIndex !in manifest.pageUrlHashes.indices) {
                return@synchronized null
            }

            val candidates = manifest.pageUrlHashes.indices.sortedWith(
                compareBy<Int> { kotlin.math.abs(it - preferredIndex) }.thenBy { it },
            )
            for (index in candidates) {
                val entry = manifest.pages[index] ?: continue
                val file = pageFile(directory, entry)
                val isValid = entry.urlHash == manifest.pageUrlHashes[index] &&
                    file != null && isVerifiedPageFile(file, entry)
                if (isValid) {
                    directory.setLastModified(System.currentTimeMillis())
                    return@synchronized index
                }

                invalidate(directory, manifest, index, entry)
                manifest = manifest.copy(pages = manifest.pages - index)
            }
            null
        }

    /** Persist last-read page after navigation so offline resume survives force-stop/reboot. */
    fun checkpointOfflinePage(chapterId: String, pageIndex: Int): Boolean = synchronized(guard) {
        if (!CHAPTER_KEY.matches(chapterId)) return@synchronized false
        val directory = chapterDirectory(chapterId)
        val manifest = readManifest(directory) ?: return@synchronized false
        if (!hasCatalogMetadata(manifest) || pageIndex !in manifest.pageUrlHashes.indices) return@synchronized false
        val entry = manifest.pages[pageIndex] ?: return@synchronized false
        val file = pageFile(directory, entry)
        if (entry.urlHash != manifest.pageUrlHashes[pageIndex] ||
            file == null || !isVerifiedPageFile(file, entry)) {
            invalidate(directory, manifest, pageIndex, entry)
            return@synchronized false
        }
        val next = manifest.copy(lastPageIndex = pageIndex)
        val encoded = encodeManifest(next)
        val oldSize = File(directory, MANIFEST_FILE).length()
        val delta = encoded.size.toLong() - oldSize
        if (directoryBytes(directory) + delta > maxChapterBytes) return@synchronized false
        // Reading progress is best-effort metadata; never evict another chapter to save it.
        val projectedTotalBytes = chapterDirectories().sumOf(::directoryBytes) + delta
        if (projectedTotalBytes > maxTotalBytes) return@synchronized false
        writeManifest(directory, encoded)
        directory.setLastModified(System.currentTimeMillis())
        true
    }

    /**
     * Verify every committed page and remove corrupt or orphaned payloads.
     * Legacy v1 page manifests are verified too; unreadable manifests are left untouched.
     */
    /** Synchronous compatibility entry point for maintenance callers and existing tests. */
    fun auditAndRepair(): ComicOfflineAuditReport = synchronized(guard) {
        val directories = chapterDirectories().sortedBy(File::getName)
        var report = emptyAuditReport()
        for (directory in directories) {
            report = addAuditReports(report, auditDirectoryLocked(directory))
        }
        report.copy(totalBytes = directories.filter(File::isDirectory).sumOf(::directoryBytes))
    }

    /**
     * Audits one chapter at a time and reports progress on the caller context.
     * Cancellation is observed between chapters; each chapter repair remains atomic under
     * the store guard, so completed repairs are retained and the next run safely resumes.
     */
    suspend fun auditAndRepairCancellable(
        onProgress: suspend (ComicOfflineAuditProgress) -> Unit = {},
    ): ComicOfflineAuditReport {
        val directories = withContext(Dispatchers.IO) {
            synchronized(guard) { chapterDirectories().sortedBy(File::getName) }
        }
        var report = emptyAuditReport()
        var processedChapters = 0
        onProgress(report.toProgress(processedChapters, directories.size))

        for (directory in directories) {
            coroutineContext.ensureActive()
            val chapterReport = withContext(Dispatchers.IO) {
                synchronized(guard) { auditDirectoryLocked(directory) }
            }
            report = addAuditReports(report, chapterReport)
            processedChapters++
            onProgress(report.toProgress(processedChapters, directories.size))
        }

        coroutineContext.ensureActive()
        val totalBytes = withContext(Dispatchers.IO) {
            synchronized(guard) {
                directories.filter(File::isDirectory).sumOf(::directoryBytes)
            }
        }
        return report.copy(totalBytes = totalBytes)
    }

    private fun auditDirectoryLocked(directory: File): ComicOfflineAuditReport {
        if (!directory.isDirectory) return emptyAuditReport()
        val manifest = readManifest(directory)
            ?: return emptyAuditReport().copy(
                unreadableManifests = 1,
                totalBytes = 0L,
            )

        var verifiedPages = 0
        var removedCorruptPages = 0
        val retained = LinkedHashMap(manifest.pages)
        val corruptPayloadFiles = HashSet<String>()
        for ((index, entry) in manifest.pages) {
            val catalogHash = manifest.pageUrlHashes.getOrNull(index)
            val fingerprintMatches = catalogHash == null || entry.urlHash == catalogHash
            val file = pageFile(directory, entry)
            val valid = fingerprintMatches && file != null && isVerifiedPageFile(file, entry)
            if (valid) {
                verifiedPages++
            } else {
                retained.remove(index)
                file?.takeIf(File::isFile)?.name?.let(corruptPayloadFiles::add)
                removedCorruptPages++
            }
        }

        val repaired = manifest.copy(pages = retained)
        if (retained.size != manifest.pages.size) writeManifest(directory, repaired)
        // Corrupt payloads are already counted as removedCorruptPages; do not also
        // report their deletion as an unrelated orphan-file repair.
        val before = directory.listFiles().orEmpty()
            .count { it.isFile && it.name != MANIFEST_FILE && it.name !in corruptPayloadFiles }
        cleanOrphans(directory, repaired)
        val after = directory.listFiles().orEmpty()
            .count { it.isFile && it.name != MANIFEST_FILE }

        return ComicOfflineAuditReport(
            chaptersScanned = 1,
            verifiedPages = verifiedPages,
            removedCorruptPages = removedCorruptPages,
            removedOrphanFiles = (before - after).coerceAtLeast(0),
            unreadableManifests = 0,
            totalBytes = 0L,
        )
    }

    private fun emptyAuditReport() = ComicOfflineAuditReport(
        chaptersScanned = 0,
        verifiedPages = 0,
        removedCorruptPages = 0,
        removedOrphanFiles = 0,
        unreadableManifests = 0,
        totalBytes = 0L,
    )

    private fun addAuditReports(
        first: ComicOfflineAuditReport,
        second: ComicOfflineAuditReport,
    ) = ComicOfflineAuditReport(
        chaptersScanned = first.chaptersScanned + second.chaptersScanned,
        verifiedPages = first.verifiedPages + second.verifiedPages,
        removedCorruptPages = first.removedCorruptPages + second.removedCorruptPages,
        removedOrphanFiles = first.removedOrphanFiles + second.removedOrphanFiles,
        unreadableManifests = first.unreadableManifests + second.unreadableManifests,
        totalBytes = first.totalBytes + second.totalBytes,
    )

    private fun ComicOfflineAuditReport.toProgress(
        processedChapters: Int,
        totalChapters: Int,
    ) = ComicOfflineAuditProgress(
        processedChapters = processedChapters,
        totalChapters = totalChapters,
        verifiedPages = verifiedPages,
        removedCorruptPages = removedCorruptPages,
        removedOrphanFiles = removedOrphanFiles,
        unreadableManifests = unreadableManifests,
    )

    /** Deletes only validated opaque chapter IDs and returns the number of directories removed. */
    fun deleteOfflineChapters(chapterIds: Collection<String>): Int = synchronized(guard) {
        var deleted = 0
        for (chapterId in chapterIds.distinct()) {
            if (!CHAPTER_KEY.matches(chapterId)) continue
            val directory = chapterDirectory(chapterId)
            if (directory.isDirectory && directory.deleteRecursively()) {
                deleted++
                directorySyncer(root)
            }
        }
        deleted
    }

    fun deleteOfflineChapter(chapterId: String): Boolean = synchronized(guard) {
        if (!CHAPTER_KEY.matches(chapterId)) return@synchronized false
        val directory = chapterDirectory(chapterId)
        if (!directory.exists()) return@synchronized true
        if (!directory.deleteRecursively()) return@synchronized false
        directorySyncer(root)
        true
    }

    fun deleteChapter(sourceId: String, chapterUrl: String, sourceScope: String): Boolean =
        synchronized(guard) {
            val directory = chapterDirectory(chapterKey(sourceId, chapterUrl, sourceScope))
            if (!directory.exists()) return@synchronized true
            if (!directory.deleteRecursively()) return@synchronized false
            directorySyncer(root)
            true
        }

    fun totalBytes(): Long = synchronized(guard) {
        chapterDirectories().sumOf(::directoryBytes)
    }

    /** Maximum bytes reserved for this dedicated offline comic store. */
    fun storageBudgetBytes(): Long = maxTotalBytes

    fun chapterCount(): Int = synchronized(guard) {
        chapterDirectories().size
    }

    fun clearAll(): Boolean = synchronized(guard) {
        if (!root.exists()) return@synchronized true
        if (!root.deleteRecursively()) return@synchronized false
        root.parentFile?.takeIf(File::isDirectory)?.let(directorySyncer)
        true
    }

    private fun ensureRootDirectory() {
        if (root.isDirectory) return
        require(root.mkdirs()) { "Cannot create offline comic storage" }
        root.parentFile?.takeIf(File::isDirectory)?.let(directorySyncer)
        directorySyncer(root)
    }

    private fun ensureCapacity(
        current: File,
        delta: Long,
        protectedChapterIds: Set<String> = emptySet(),
    ) {
        recoverEvictionTransactions()
        val directories = chapterDirectories()
        val additionalDirectory = if (current in directories) 0 else 1
        val candidates = directories.filter {
            it != current && it.name !in protectedChapterIds
        }.sortedBy { it.lastModified() }

        // Plan the complete eviction set before changing the visible offline library.
        var projectedBytes = directories.sumOf(::directoryBytes) + delta
        var projectedCount = directories.size + additionalDirectory
        val evictionPlan = ArrayList<File>()
        for (candidate in candidates) {
            if (projectedBytes <= maxTotalBytes && projectedCount <= maxChapters) break
            projectedBytes -= directoryBytes(candidate)
            projectedCount--
            evictionPlan += candidate
        }
        require(projectedBytes <= maxTotalBytes && projectedCount <= maxChapters) {
            "Offline comic storage budget is exhausted"
        }
        if (evictionPlan.isEmpty()) return

        // Stage every victim with same-filesystem atomic renames. Until the commit marker is
        // durable, the transaction is reversible and startup recovery restores staged chapters.
        val transaction = Files.createTempDirectory(root.toPath(), EVICTION_TXN_PREFIX).toFile()
        try {
            directorySyncer(root)
            for (victim in evictionPlan) {
                directoryMover(victim, File(transaction, victim.name))
                directorySyncer(root)
                directorySyncer(transaction)
            }
            writeAtomically(File(transaction, EVICTION_COMMITTED_FILE), byteArrayOf(1))
        } catch (error: Throwable) {
            // A visible commit marker means the logical commit already happened. Leave it
            // for committed cleanup if the marker's parent-directory sync itself failed.
            if (!File(transaction, EVICTION_COMMITTED_FILE).isFile) {
                rollbackEvictionTransaction(transaction, error)
            }
            throw error
        }

        // A committed transaction is logically evicted. If cleanup fails, leave its marker so
        // the next store open retries cleanup; do not continue with a write against stale space.
        cleanupCommittedEvictionTransaction(transaction)
    }

    /**
     * Recover interrupted eviction transactions before exposing or modifying the offline store.
     * An uncommitted transaction is rolled back; a committed one is cleanup-only.
     */
    private fun recoverEvictionTransactions() {
        if (!root.isDirectory) return
        val transactions = root.listFiles().orEmpty()
            .filter { it.isDirectory && it.name.startsWith(EVICTION_TXN_PREFIX) }
        for (transaction in transactions) {
            if (File(transaction, EVICTION_COMMITTED_FILE).isFile) {
                cleanupCommittedEvictionTransaction(transaction)
                continue
            }

            val stagedDirectories = transaction.listFiles().orEmpty().filter(File::isDirectory)
            for (stagedDirectory in stagedDirectories) {
                check(CHAPTER_KEY.matches(stagedDirectory.name)) {
                    "Offline comic eviction transaction contains an invalid chapter directory"
                }
                val original = chapterDirectory(stagedDirectory.name)
                check(!original.exists()) {
                    "Cannot restore an offline comic chapter because its directory already exists"
                }
                directoryMover(stagedDirectory, original)
                directorySyncer(root)
                directorySyncer(transaction)
            }
            check(transaction.deleteRecursively()) {
                "Cannot remove a recovered offline comic eviction transaction"
            }
            directorySyncer(root)
        }
    }

    /**
     * Delete staged chapter directories before removing the commit marker. If cleanup is
     * interrupted, the marker remains and recovery continues deleting rather than restoring
     * partially deleted chapter data.
     */
    private fun cleanupCommittedEvictionTransaction(transaction: File) {
        val stagedDirectories = transaction.listFiles().orEmpty().filter(File::isDirectory)
        for (stagedDirectory in stagedDirectories) {
            check(CHAPTER_KEY.matches(stagedDirectory.name)) {
                "Committed offline comic eviction contains an invalid chapter directory"
            }
            check(directoryDeleter(stagedDirectory)) {
                "Cannot finish deleting a committed offline comic chapter"
            }
            directorySyncer(transaction)
        }
        val marker = File(transaction, EVICTION_COMMITTED_FILE)
        val temporaryFiles = transaction.listFiles().orEmpty()
            .filter { it.isFile && it != marker }
        for (temporaryFile in temporaryFiles) {
            check(temporaryFile.delete()) { "Cannot clean an offline comic eviction temporary file" }
        }
        directorySyncer(transaction)
        check(!marker.exists() || marker.delete()) {
            "Cannot remove the committed offline comic eviction marker"
        }
        directorySyncer(transaction)
        check(transaction.delete()) {
            "Cannot remove the completed offline comic eviction transaction"
        }
        directorySyncer(root)
    }

    private fun rollbackEvictionTransaction(transaction: File, cause: Throwable) {
        val stagedDirectories = transaction.listFiles().orEmpty()
            .filter(File::isDirectory)
            .asReversed()
        for (stagedDirectory in stagedDirectories) {
            try {
                check(CHAPTER_KEY.matches(stagedDirectory.name)) {
                    "Offline comic eviction transaction contains an invalid chapter directory"
                }
                val original = chapterDirectory(stagedDirectory.name)
                check(!original.exists()) {
                    "Cannot roll back an offline comic chapter because its directory already exists"
                }
                directoryMover(stagedDirectory, original)
                directorySyncer(root)
                directorySyncer(transaction)
            } catch (rollbackError: Throwable) {
                cause.addSuppressed(rollbackError)
            }
        }
        if (transaction.exists() && transaction.listFiles().orEmpty().isEmpty()) {
            if (!transaction.delete()) {
                cause.addSuppressed(IllegalStateException("Cannot remove the rolled-back eviction transaction"))
            } else {
                runCatching { directorySyncer(root) }.onFailure(cause::addSuppressed)
            }
        }
    }

    private fun invalidate(directory: File, manifest: Manifest, index: Int, entry: PageEntry) {
        val updated = manifest.copy(pages = manifest.pages - index)
        runCatching { writeManifest(directory, updated) }
        pageFile(directory, entry)?.delete()
    }

    private fun cleanOrphans(directory: File, manifest: Manifest) {
        val referenced = manifest.pages.values.mapTo(HashSet()) { it.fileName }
        directory.listFiles().orEmpty().filter { it.isFile && it.name != MANIFEST_FILE }
            .filterNot { it.name in referenced }
            .forEach(File::delete)
    }

    private fun readManifest(directory: File): Manifest? = runCatching {
        val file = File(directory, MANIFEST_FILE)
        require(file.isFile && file.length() in 1..MAX_MANIFEST_BYTES.toLong())
        val document = JSON.decodeFromString(ManifestDocument.serializer(), file.readText(Charsets.UTF_8))
        require(document.version in 1..VERSION)
        val key = document.chapterKey
        require(CHAPTER_KEY.matches(key) && directory.name == key)
        val count = document.pageCount
        require(count in 1..MAX_PAGES && document.pages.size <= count)
        val entries = LinkedHashMap<Int, PageEntry>()
        for (row in document.pages) {
            val index = row.index
            val pageKey = row.key
            val fileName = row.fileName
            val mime = row.mime
            val size = row.bytes
            val digest = row.sha256
            require(index in 0 until count && entries[index] == null)
            require(PAGE_KEY.matches(pageKey) && SHA256.matches(digest))
            require(size in 1..MAX_PAGE_BYTES.toLong())
            val extension = requireNotNull(ComicImageFormat.extension(mime))
            require(fileName == "$pageKey-$digest.$extension" && PAGE_FILE.matches(fileName))
            require(row.urlHash.isEmpty() || SHA256.matches(row.urlHash))
            entries[index] = PageEntry(pageKey, fileName, mime, size, digest, row.urlHash)
        }
        val pageUrlHashes = document.pageUrlHashes
        require(pageUrlHashes.isEmpty() || pageUrlHashes.size == count)
        require(pageUrlHashes.all { SHA256.matches(it) })
        require(pageUrlHashes.distinct().size == pageUrlHashes.size)
        require(document.sourceId.isEmpty() || (document.sourceId.isNotBlank() && document.sourceId.length <= 128))
        require(document.sourceScopeHash.isEmpty() || SHA256.matches(document.sourceScopeHash))
        require(document.workKey.isEmpty() || SHA256.matches(document.workKey))
        require(document.workTitle.length <= MAX_TITLE_LENGTH && document.chapterTitle.length <= MAX_TITLE_LENGTH)
        require(document.chapterOrdinal >= 0 && document.lastPageIndex >= 0)
        Manifest(
            chapterKey = key,
            pageCount = count,
            pages = entries,
            sourceId = document.sourceId,
            sourceScopeHash = document.sourceScopeHash,
            workKey = document.workKey,
            workTitle = document.workTitle,
            chapterTitle = document.chapterTitle,
            chapterOrdinal = document.chapterOrdinal,
            pageUrlHashes = pageUrlHashes,
            lastPageIndex = document.lastPageIndex,
        )
    }.getOrNull()

    private fun hasCatalogMetadata(manifest: Manifest): Boolean =
        manifest.sourceId.isNotBlank() && manifest.sourceScopeHash.isNotBlank() &&
            manifest.workKey.isNotBlank() && manifest.workTitle.isNotBlank() &&
            manifest.chapterTitle.isNotBlank() && manifest.pageUrlHashes.size == manifest.pageCount

    private fun encodeManifest(manifest: Manifest): ByteArray {
        val document = ManifestDocument(
            version = VERSION,
            chapterKey = manifest.chapterKey,
            pageCount = manifest.pageCount,
            pages = manifest.pages.toSortedMap().map { (index, entry) ->
                PageDocument(index, entry.key, entry.fileName, entry.mime, entry.bytes, entry.sha256, entry.urlHash)
            },
            sourceId = manifest.sourceId,
            sourceScopeHash = manifest.sourceScopeHash,
            workKey = manifest.workKey,
            workTitle = manifest.workTitle,
            chapterTitle = manifest.chapterTitle,
            chapterOrdinal = manifest.chapterOrdinal,
            pageUrlHashes = manifest.pageUrlHashes,
            lastPageIndex = manifest.lastPageIndex,
        )
        val json = JSON.encodeToString(ManifestDocument.serializer(), document)
            .toByteArray(Charsets.UTF_8)
        require(json.size <= MAX_MANIFEST_BYTES)
        return json
    }

    private fun writeManifest(directory: File, manifest: Manifest) {
        writeManifest(directory, encodeManifest(manifest))
    }

    private fun writeManifest(directory: File, encoded: ByteArray) {
        require(encoded.size <= MAX_MANIFEST_BYTES)
        writeAtomically(File(directory, MANIFEST_FILE), encoded)
    }

    private fun pageFile(directory: File, entry: PageEntry): File? {
        if (!PAGE_FILE.matches(entry.fileName)) return null
        val file = File(directory, entry.fileName)
        return file.takeIf { it.parentFile == directory }
    }

    private class AtomicWriteDurabilityException(
        val committedTarget: File,
        cause: Throwable,
    ) : IOException("Atomic offline file replacement completed but directory sync failed: $committedTarget", cause)

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val directory = requireNotNull(target.parentFile)
        val stage = File.createTempFile("offline-", ".tmp", directory)
        try {
            FileOutputStream(stage).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            Files.move(
                stage.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            try {
                directorySyncer(directory)
            } catch (error: Throwable) {
                throw AtomicWriteDurabilityException(target, error)
            }
        } finally {
            stage.delete()
        }
    }

    /**
     * Verify a committed image without allocating a second ByteArray as large as the page.
     * The file length is checked before reading and the streamed byte count is checked again
     * to fail closed if the file changes while it is being verified.
     */
    private fun isVerifiedPageFile(file: File, entry: PageEntry): Boolean {
        if (!file.isFile || entry.bytes !in 1..MAX_PAGE_BYTES.toLong() ||
            file.length() != entry.bytes) return false
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val signature = ByteArray(ComicImageFormat.SIGNATURE_BYTES)
            var signatureBytes = 0
            var totalBytes = 0L
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(HASH_BUFFER_BYTES)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    totalBytes += count
                    if (totalBytes > entry.bytes) return@runCatching false
                    digest.update(buffer, 0, count)
                    val copyCount = minOf(count, signature.size - signatureBytes)
                    if (copyCount > 0) {
                        System.arraycopy(buffer, 0, signature, signatureBytes, copyCount)
                        signatureBytes += copyCount
                    }
                }
            }
            totalBytes == entry.bytes &&
                digest.digest().toHex() == entry.sha256 &&
                hasImageSignature(entry.mime, signature.copyOf(signatureBytes))
        }.getOrDefault(false)
    }

    private fun readBounded(file: File, expectedBytes: Long): ByteArray? {
        if (!file.isFile || expectedBytes !in 1..MAX_PAGE_BYTES.toLong() ||
            file.length() != expectedBytes) return null
        return runCatching {
            file.inputStream().use { input ->
                val bytes = input.readBytes()
                bytes.takeIf { it.size.toLong() == expectedBytes }
            }
        }.getOrNull()
    }

    private fun validatePage(page: ComicPage, pageCount: Int) {
        require(pageCount in 1..MAX_PAGES)
        require(page.index in 0 until pageCount)
        require(page.sourceId.isNotBlank() && page.sourceId.length <= 128)
        require(page.chapterUrl.length in 1..8192 && page.url.length in 1..8192)
    }

    private fun validatePages(pages: List<ComicPage>) {
        require(pages.isNotEmpty() && pages.size <= MAX_PAGES)
        val first = pages.first()
        require(pages.withIndex().all { (index, page) ->
            page.index == index && page.sourceId == first.sourceId &&
                page.chapterUrl == first.chapterUrl && page.url.isNotBlank() && page.url.length <= 8192
        })
        require(pages.map { it.url }.distinct().size == pages.size)
    }

    private fun chapterDirectory(key: String) = File(root, key)

    private fun chapterDirectories(): List<File> =
        root.listFiles().orEmpty().filter { it.isDirectory && CHAPTER_KEY.matches(it.name) }

    private fun directoryBytes(directory: File): Long =
        directory.walkTopDown().filter(File::isFile).sumOf { it.length() }

    /** Stable opaque directory ID, useful for protecting a multi-chapter batch from LRU eviction. */
    fun chapterId(sourceId: String, chapterUrl: String, sourceScope: String): String = synchronized(guard) {
        require(sourceId.isNotBlank() && sourceId.length <= 128)
        require(chapterUrl.length in 1..8192)
        chapterKey(sourceId, chapterUrl, sourceScope)
    }

    private fun validateProtectedChapterIds(ids: Set<String>) {
        require(ids.all(CHAPTER_KEY::matches)) { "Invalid protected offline chapter ID" }
    }

    private fun chapterKey(sourceId: String, chapterUrl: String, sourceScope: String): String =
        "comic-offline-v1-" + hashFields(listOf(sourceId, sourceScope, chapterUrl))

    private fun hashFields(fields: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fields.forEach { field ->
            val bytes = field.toByteArray(Charsets.UTF_8)
            digest.update(byteArrayOf(
                (bytes.size ushr 24).toByte(),
                (bytes.size ushr 16).toByte(),
                (bytes.size ushr 8).toByte(),
                bytes.size.toByte(),
            ))
            digest.update(bytes)
        }
        return digest.digest().toHex()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun hashUrl(url: String): String = sha256(url.toByteArray(Charsets.UTF_8))

    private fun ByteArray.toHex(): String {
        val hex = "0123456789abcdef"
        return buildString(size * 2) {
            for (byte in this@toHex) {
                val value = byte.toInt() and 0xff
                append(hex[value ushr 4])
                append(hex[value and 0x0f])
            }
        }
    }

    private fun hasImageSignature(mime: String, bytes: ByteArray): Boolean =
        ComicImageFormat.hasSignature(mime, bytes)

    private data class Manifest(
        val chapterKey: String,
        val pageCount: Int,
        val pages: Map<Int, PageEntry>,
        val sourceId: String = "",
        val sourceScopeHash: String = "",
        val workKey: String = "",
        val workTitle: String = "",
        val chapterTitle: String = "",
        val chapterOrdinal: Int = 0,
        val pageUrlHashes: List<String> = emptyList(),
        val lastPageIndex: Int = 0,
    )

    private data class PageEntry(
        val key: String,
        val fileName: String,
        val mime: String,
        val bytes: Long,
        val sha256: String,
        val urlHash: String = "",
    )

    @Serializable
    private data class BackupDocument(
        val version: Int,
        val chapters: List<BackupChapterDocument>,
    )

    @Serializable
    private data class BackupChapterDocument(
        val id: String,
        val pageCount: Int,
        val downloadedPages: Int,
        val totalBytes: Long,
    )

    @Serializable
    private data class ManifestDocument(
        val version: Int,
        val chapterKey: String,
        val pageCount: Int,
        val pages: List<PageDocument>,
        val sourceId: String = "",
        val sourceScopeHash: String = "",
        val workKey: String = "",
        val workTitle: String = "",
        val chapterTitle: String = "",
        val chapterOrdinal: Int = 0,
        val pageUrlHashes: List<String> = emptyList(),
        val lastPageIndex: Int = 0,
    )

    @Serializable
    private data class PageDocument(
        val index: Int,
        val key: String,
        val fileName: String,
        val mime: String,
        val bytes: Long,
        val sha256: String,
        val urlHash: String = "",
    )

    private companion object {
        val JSON = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val guard = Any()
        const val VERSION = 2
        const val MAX_TITLE_LENGTH = 300
        const val MAX_PAGES = 10_000
        const val MAX_PAGE_BYTES = 16 * 1024 * 1024
        const val HASH_BUFFER_BYTES = 16 * 1024
        const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
        const val DEFAULT_TOTAL_BYTES = 1024L * 1024 * 1024
        const val DEFAULT_CHAPTER_BYTES = 512L * 1024 * 1024
        const val DEFAULT_CHAPTERS = 100
        const val BACKUP_VERSION = 1
        const val BACKUP_MANIFEST_FILE = "backup.json"
        const val MAX_BACKUP_MANIFEST_BYTES = 1024 * 1024
        const val MAX_BACKUP_ENTRIES = 100_000
        const val RESTORE_TXN_PREFIX = ".restore-txn-"
        val BACKUP_CHAPTER_ENTRY = Regex(
            """chapters/(comic-offline-v1-[0-9a-f]{64})/(manifest\.json|comicv1-[0-9a-f]{64}-[0-9a-f]{64}\.(jpg|png|webp))""",
        )
        const val EVICTION_TXN_PREFIX = ".eviction-txn-"
        const val EVICTION_COMMITTED_FILE = "COMMITTED"
        const val MANIFEST_FILE = "manifest.json"
        val CHAPTER_KEY = Regex("comic-offline-v1-[0-9a-f]{64}")
        val PAGE_KEY = Regex("comicv1-[0-9a-f]{64}")
        val SHA256 = Regex("[0-9a-f]{64}")
        val PAGE_FILE = Regex("comicv1-[0-9a-f]{64}-[0-9a-f]{64}\\.(jpg|png|webp)")
    }
}
