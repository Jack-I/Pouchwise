package app.pouchwise.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.pouchwise.model.GardenLevel
import app.pouchwise.ui.components.gardenColor
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tiles as Your days draws them, on the light and the dark card. */
class GardenColoursTest {
    private val withinLimit = listOf(GardenLevel.GOOD, GardenLevel.OK, GardenLevel.AT_LIMIT)
    private val cards = listOf(LightColors.surfaceVariant, DarkColors.surfaceVariant)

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

    @Test
    fun aDayWithinTheLimitIsGreen() {
        for (card in cards) for (level in withinLimit) {
            val tile = gardenColor(level, card)
            assertTrue("$level at ${hue(tile)}° on $card", hue(tile) in 90f..150f)
            assertTrue("$level chroma ${oklabChroma(tile)} on $card", oklabChroma(tile) >= 0.08f)
        }
    }

    @Test
    fun theLessOfTheLimitUsedTheDarkerTheGreen() {
        for (card in cards) {
            val light = withinLimit.map { gardenColor(it, card).luminance() }
            assertTrue("$light on $card", light[0] < light[1] && light[1] < light[2])
        }
    }

    @Test
    fun theDayRingsStandOutFromTheCardThatSetsThemOff() {
        for (scheme in listOf(LightColors, DarkColors)) for (ring in listOf(scheme.primary, scheme.onSurface)) {
            val (hi, lo) = listOf(ring.luminance(), scheme.surfaceVariant.luminance()).sortedDescending()
            assertTrue("$ring on ${scheme.surfaceVariant}", (hi + 0.05f) / (lo + 0.05f) >= 3f)
        }
    }

    @Test
    fun noTwoLevelsLookAlike() {
        val levels = GardenLevel.entries.filter { it != GardenLevel.EMPTY }
        for (card in cards) for (i in levels.indices) for (j in i + 1..levels.lastIndex) {
            val d = oklabDistance(gardenColor(levels[i], card), gardenColor(levels[j], card))
            assertTrue("${levels[i]} / ${levels[j]} on $card: $d", d >= 0.12f)
        }
    }
}
