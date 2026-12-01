package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.*
import org.junit.Test

class LocalBookTypographyTest {
    @Test fun roundTripAndNormalization() {
        val profile = LocalBookTypography(120, 170, 4, 20, 3, 2)
        assertEquals(profile, LocalBookTypography.decode(profile.encode()))
        assertEquals(LocalBookTypography(50, 240, -32, 64, 0, 2),
            LocalBookTypography.decode("-1,999,-100,100,-1,3"))
    }
    @Test fun malformedProfilesFallBack() {
        assertNull(LocalBookTypography.decode(null))
        assertNull(LocalBookTypography.decode("1,2,3"))
        assertNull(LocalBookTypography.decode("1,2,3,4,5,x"))
        assertNull(LocalBookTypography.decode("9".repeat(65)))
    }
}
