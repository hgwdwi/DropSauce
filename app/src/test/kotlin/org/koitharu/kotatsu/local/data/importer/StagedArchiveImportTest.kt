package org.koitharu.kotatsu.local.data.importer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class StagedArchiveImportTest {

    @Test
    fun successfulImportUsesFinalPathAndCleansStaging() = fixture { dir ->
        val file = import(dir, "Book.cbz")
        assertEquals(File(dir, "Book.cbz"), file)
        assertEquals("new", file.readText())
        assertEquals(listOf("Book.cbz"), dir.list()!!.toList())
    }

    @Test
    fun collisionPreservesExistingBookAndDirectory() = fixture { dir ->
        File(dir, "Book.cbz").writeText("old")
        assertTrue(File(dir, "Book_1.cbz").mkdir())
        val file = import(dir, "Book.cbz")
        assertEquals("Book_2.cbz", file.name)
        assertEquals("old", File(dir, "Book.cbz").readText())
        assertTrue(File(dir, "Book_1.cbz").isDirectory)
        assertEquals(3, dir.list()!!.size)
    }

    @Test
    fun invalidArchiveDoesNotPublishOrTouchExistingBook() = fixture { dir ->
        File(dir, "Book.cbz").writeText("old")
        val result = runCatching {
            import(dir, "Book.cbz", validate = { throw IOException("bad archive") })
        }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals("old", File(dir, "Book.cbz").readText())
        assertEquals(listOf("Book.cbz"), dir.list()!!.toList())
    }

    @Test
    fun failedFinalParseRollsBackOnlyNewFile() = fixture { dir ->
        File(dir, "Book.cbz").writeText("old")
        val result = runCatching {
            import(dir, "Book.cbz", read = { throw IOException("final parse failed") })
        }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals("old", File(dir, "Book.cbz").readText())
        assertEquals(listOf("Book.cbz"), dir.list()!!.toList())
    }

    @Test
    fun cancelledCopyCleansPartialStage() = fixture { dir ->
        val result = runCatching {
            import(dir, "Book.cbz", prepare = {
                it.writeText("partial")
                throw CancellationException("cancelled")
            })
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertTrue(dir.list()!!.isEmpty())
    }

    @Test
    fun convertedCbrUsesCbzNameAndPreservesExistingCbz() = fixture { dir ->
        File(dir, "Book.cbz").writeText("old")
        val result = import(dir, "Book.cbr", prepare = { stage ->
            stage.writeText("rar")
            File(stage.parentFile, "Book.cbz").apply { writeText("converted") }
        })
        assertEquals("Book_1.cbz", result.name)
        assertEquals("converted", result.readText())
        assertEquals("old", File(dir, "Book.cbz").readText())
        assertEquals(2, dir.list()!!.size)
    }

    @Test
    fun invalidNamesAndEmptyFilesAreRejected() = fixture { dir ->
        for (name in listOf("../outside.cbz", "/outside.cbz", ".hidden.cbz", "bad\\name.cbz")) {
            assertTrue(runCatching { import(dir, name) }.isFailure)
        }
        assertTrue(runCatching {
            import(dir, "Empty.cbz", prepare = { it.apply { createNewFile() } })
        }.isFailure)
        assertTrue(dir.list()!!.isEmpty())
    }

    @Test
    fun concurrentImportsKeepAllCopies() = fixture { dir ->
        val files = kotlinx.coroutines.coroutineScope {
            (1..8).map { async(kotlinx.coroutines.Dispatchers.IO) { import(dir, "Book.cbz") } }.awaitAll()
        }
        assertEquals(8, files.map { it.name }.toSet().size)
        assertEquals(8, dir.list()!!.size)
        assertFalse(dir.list()!!.any { it.startsWith(".archive-import-") })
    }

    private suspend fun import(
        dir: File,
        name: String,
        prepare: suspend (File) -> File = { it.apply { writeText("new") } },
        validate: suspend (File) -> Unit = {},
        read: suspend (File) -> File = { it },
    ): File = StagedArchiveImport.run(dir, name, prepare, validate, read)

    private fun fixture(block: suspend (File) -> Unit) {
        val dir = Files.createTempDirectory("archive-import-test").toFile()
        try {
            runBlocking { block(dir) }
        } finally {
            dir.deleteRecursively()
        }
    }
}
