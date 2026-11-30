package app.pouchwise.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import app.pouchwise.model.GardenLevel
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class GardenColoursTest {
    private val withinLimit = listOf(GardenLevel.GOOD, GardenLevel.OK, GardenLevel.AT_LIMIT)

    private fun tile(level: GardenLevel) = AppColors.garden[level.ordinal - 1]

    private fun hue(c: Color): Float {
        val max = maxOf(c.red, c.green, c.blue)
        val span = max - minOf(c.red, c.green, c.blue)
        if (span == 0f) return 0f
        val sector = when (max) {
            c.red -> ((c.green - c.blue) / span).mod(6f)
            c.green -> (c.blue - c.red) / span + 2f
            else -> (c.red - c.green) / span + 4f
        }
        return sector * 60f
    }

    private fun distance(x: Color, y: Color): Float {
        val (l1, a1, b1) = x.convert(ColorSpaces.Oklab)
        val (l2, a2, b2) = y.convert(ColorSpaces.Oklab)
        return sqrt((l1 - l2) * (l1 - l2) + (a1 - a2) * (a1 - a2) + (b1 - b2) * (b1 - b2))
    }

    @Test
    fun aDayWithinTheLimitIsGreen() {
        withinLimit.forEach { assertTrue("$it at ${hue(tile(it))}°", hue(tile(it)) in 90f..150f) }
    }

    @Test
    fun theLessOfTheLimitUsedTheDarkerTheGreen() {
        val light = withinLimit.map { tile(it).luminance() }
        assertTrue("$light", light[0] < light[1] && light[1] < light[2])
    }

    @Test
    fun noTwoLevelsLookAlike() {
        val tiles = AppColors.garden
        for (i in tiles.indices) for (j in i + 1..tiles.lastIndex) {
            assertTrue("${GardenLevel.entries[i + 1]} / ${GardenLevel.entries[j + 1]}", distance(tiles[i], tiles[j]) >= 0.12f)
        }
    }
}
