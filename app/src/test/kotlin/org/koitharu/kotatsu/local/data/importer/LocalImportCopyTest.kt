package org.koitharu.kotatsu.local.data.importer

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class LocalImportCopyTest {
    @Test fun copiesBytesWithinBudget() {
        val data = ByteArray(70000) { it.toByte() }
        val output = ByteArrayOutputStream()
        assertEquals(data.size.toLong(), LocalImportCopy.copy(ByteArrayInputStream(data), output,
            { 1000000L }, maxBytes = 100000, reserve = 1000))
        assertArrayEquals(data, output.toByteArray())
    }

    @Test fun rejectsInputOverBudgetBeforeWritingChunk() {
        val output = ByteArrayOutputStream()
        assertThrows(IOException::class.java) {
            LocalImportCopy.copy(ByteArrayInputStream(ByteArray(20)), output,
                { 1000L }, maxBytes = 10, reserve = 0)
        }
        assertEquals(0, output.size())
    }

    @Test fun protectsReserveAndRejectsEmptyFiles() {
        assertThrows(IOException::class.java) {
            LocalImportCopy.copy(ByteArrayInputStream(ByteArray(20)), ByteArrayOutputStream(),
                { 100L }, maxBytes = 100, reserve = 90)
        }
        assertThrows(IOException::class.java) {
            LocalImportCopy.copy(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream(),
                { 1000L }, maxBytes = 100, reserve = 0)
        }
    }
}
