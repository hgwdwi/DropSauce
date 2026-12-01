package org.koitharu.kotatsu.legado

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperTextureTest {
    @Test
    fun modesAreBoundedAndOffIsTransparent() {
        assertEquals(0, PaperTexture.normalize(-3))
        assertEquals(4, PaperTexture.normalize(99))
        assertTrue(PaperTexture.tile(0, true).all { it == 0 })
    }

    @Test
    fun tilesAreDeterministicAndAlphaIsRestrained() {
        for (mode in 1..4) {
            val tile = PaperTexture.tile(mode, false)
            assertEquals(4096, tile.size)
            assertArrayEquals(tile, PaperTexture.tile(mode, false))
            assertTrue(tile.any { it ushr 24 > 0 })
            assertTrue(tile.all { it ushr 24 <= if (mode == 2 || mode == 4) 20 else 10 })
        }
        assertFalse(PaperTexture.tile(1, false).contentEquals(PaperTexture.tile(3, false)))
    }

    @Test
    fun inkAdaptsWithoutChangingOpacity() {
        val dark = PaperTexture.tile(4, false)
        val light = PaperTexture.tile(4, true)
        assertTrue(dark.indices.all { (dark[it] ushr 24) == (light[it] ushr 24) })
        assertTrue(dark.all { (it and 0xFFFFFF) == 0 })
        assertTrue(light.all { (it and 0xFFFFFF) == 0xFFFFFF })
    }
}
