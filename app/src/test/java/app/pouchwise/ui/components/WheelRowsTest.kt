package app.pouchwise.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WheelRowsTest {
    @Test
    fun aLoopingDrumStartsMidwayAndReadsRoundAndRound() {
        val rows = WheelRows(60, loops = true)
        val five = rows.rowOf(5)
        assertEquals(5, rows.offsetAt(five))
        assertTrue(five > 60 * 100 && five < rows.size - 60 * 100)
        assertEquals(0, rows.offsetAt(rows.rowOf(59) + 1))
        assertEquals(59, rows.offsetAt(rows.rowOf(0) - 1))
    }

    @Test
    fun aOnceThroughDrumHoldsEachNumberOnceAndStopsAtItsEnds() {
        val rows = WheelRows(90, loops = false)
        assertEquals(90, rows.size)
        assertEquals(0, rows.rowOf(0))
        assertEquals(89, rows.offsetAt(rows.rowOf(89)))
        assertEquals(0, rows.step(0, -1))
        assertEquals(89, rows.step(89, 1))
        assertEquals(50, rows.step(49, 1))
    }
}
