package app.pouchwise.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTest {
    @Test
    fun thePickerShowsEveryColourOnce() {
        assertEquals(PouchPalette.indices.toList(), PaletteOrder.sorted())
    }

    @Test
    fun everyPickerRowIsAFullRainbow() {
        assertEquals(0, PaletteOrder.size % 7)
    }

    @Test
    fun thePickerOffersWhite() {
        assertTrue(Color.White in PouchPalette)
    }

    @Test
    fun everyColourStandsApart() {
        for (i in PouchPalette.indices) for (j in i + 1..PouchPalette.lastIndex) {
            val d = oklabDistance(PouchPalette[i], PouchPalette[j])
            assertTrue("$i / $j at $d", d >= 0.1f)
        }
    }
}
