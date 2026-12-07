package app.pouchwise.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class OverLimitCornerTest {
    @Test
    fun theCornerGivesWayToLargerText() {
        assertEquals(0.4f, dayCornerShare(1f), 1e-6f)
        assertEquals(0.4f / 1.3f, dayCornerShare(1.3f), 1e-6f)
        // Smaller text leaves the corner as it is.
        assertEquals(0.4f, dayCornerShare(0.85f), 1e-6f)
    }
}
