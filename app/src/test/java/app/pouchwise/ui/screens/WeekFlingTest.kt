package app.pouchwise.ui.screens

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class WeekFlingTest {
    private val scope = object : ScrollScope {
        override fun scrollBy(pixels: Float) = pixels
    }

    private class Snap : FlingBehavior {
        var calls = 0
        override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
            calls++
            return 0f
        }
    }

    private fun fling(snap: Snap, older: Boolean, newer: Boolean, velocity: Float) = runBlocking {
        with(WeekFling(snap, canScrollForward = { older }, canScrollBackward = { newer })) { scope.performFling(velocity) }
    }

    @Test
    fun aFlickTowardsNewerWeeksFromThisWeekGoesWhollyToThePage() {
        val snap = Snap()
        assertEquals(-3000f, fling(snap, older = true, newer = false, velocity = -3000f), 0f)
        assertEquals(0, snap.calls)
    }

    @Test
    fun aFlickBackFromTheOldestWeekGoesWhollyToThePage() {
        val snap = Snap()
        assertEquals(3000f, fling(snap, older = false, newer = true, velocity = 3000f), 0f)
        assertEquals(0, snap.calls)
    }

    @Test
    fun aFlickTheGridCanFollowSnapsToAWeek() {
        val snap = Snap()
        assertEquals(0f, fling(snap, older = true, newer = false, velocity = 3000f), 0f)
        assertEquals(1, snap.calls)
    }

    @Test
    fun aSlowReleaseSnapsToTheNearestWeek() {
        val snap = Snap()
        assertEquals(0f, fling(snap, older = false, newer = false, velocity = 0f), 0f)
        assertEquals(1, snap.calls)
    }
}
