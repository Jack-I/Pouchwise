package app.pouchwise.ui.components

import androidx.compose.ui.graphics.Color
import app.pouchwise.ui.theme.PouchPalette
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColourEdgeTest {
    private val lightDialog = Color(0xFFEAF0F8)

    @Test
    fun aPaleColourGetsAnEdgeOnALightBackground() {
        assertTrue(needsEdge(Color.White, lightDialog))
        assertTrue(needsEdge(Color(0xFFFDD835), lightDialog))
        assertFalse(needsEdge(Color(0xFF1E88E5), lightDialog))
    }

    @Test
    fun noPouchColourGetsAnEdgeInTheDarkTheme() {
        listOf(Color(0xFF1F2A3F), Color(0xFF1B2537)).forEach { bg ->
            PouchPalette.forEach { assertFalse("$it on $bg", needsEdge(it, bg)) }
        }
    }
}
