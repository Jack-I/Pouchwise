package app.pouchwise.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DateLabelScaleTest {
    @Test
    fun everyDateKeepsItsSizeWhenTheWidestFits() {
        assertEquals(1f, dateLabelScale(listOf(89, 110, 120), roomPx = 120), 0f)
    }

    @Test
    fun allDatesShrinkTogetherJustEnoughForTheWidest() {
        val k = dateLabelScale(listOf(89, 110, 122), roomPx = 120)
        assertTrue(k * 122 <= 120f)
        assertTrue(k > 0.95f)
    }
}
