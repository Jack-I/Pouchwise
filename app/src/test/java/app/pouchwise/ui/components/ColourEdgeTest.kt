package app.pouchwise.ui.components

import androidx.compose.ui.graphics.Color
import app.pouchwise.ui.theme.DarkColors
import app.pouchwise.ui.theme.LightColors
import app.pouchwise.ui.theme.PouchPalette
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColourEdgeTest {
    private val lightDialog = LightColors.surfaceContainerHigh

    @Test
    fun aPaleColourGetsAnEdgeOnALightBackground() {
        assertTrue(needsEdge(Color.White, lightDialog))
        assertTrue(needsEdge(Color(0xFFFDD835), lightDialog))
        assertFalse(needsEdge(Color(0xFF1E88E5), lightDialog))
    }

    @Test
    fun noPouchColourGetsAnEdgeInTheDarkTheme() {
        listOf(DarkColors.surfaceContainerHigh, DarkColors.surfaceVariant).forEach { bg ->
            PouchPalette.forEach { assertFalse("$it on $bg", needsEdge(it, bg)) }
        }
    }
}
