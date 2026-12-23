package app.pouchwise.model

import app.pouchwise.data.Felt
import app.pouchwise.data.FeltMark
import app.pouchwise.data.LogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PullOutTest {
    private val s = Settings() // pouch time 30 min
    private val start = 1_000_000_000L
    private val min = 60_000L

    @Test
    fun aPouchStillInCountsAsOutAfterItsPouchTime() {
        assertEquals(PullOutLine.ComesOut(start + 45 * min, passed = false), PouchTiming.pullOutLine(start, null, 45, start + 15 * min))
        // Tossed in longer ago than its pouch time: it has counted as out already.
        assertEquals(PullOutLine.ComesOut(start + 45 * min, passed = true), PouchTiming.pullOutLine(start, null, 45, start + 50 * min))
        assertEquals(PullOutLine.ComesOut(start + 45 * min, passed = true), PouchTiming.pullOutLine(start, null, 45, start + 45 * min))
    }

    @Test
    fun aPullOutLaterThanNowIsShownAsSuch() {
        assertEquals(PullOutLine.PulledOut(start + 35 * min), PouchTiming.pullOutLine(start, 35 * min, 45, start + 40 * min))
        assertEquals(PullOutLine.PulledOut(start + 35 * min), PouchTiming.pullOutLine(start, 35 * min, 45, start + 35 * min))
        assertEquals(
            PullOutLine.AfterNow(start + 45 * min, earlierStartMs = start - 30 * min, untilNowMs = 15 * min),
            PouchTiming.pullOutLine(start, 45 * min, 45, start + 15 * min),
        )
    }

    @Test
    fun anEarlierTossInKeepsTheTimeInTheMouthAndPutsThePullOutAtNow() {
        val now = start + 37 * min + 20_000
        val d = 45 * min + 10_000
        val line = PouchTiming.pullOutLine(start, d, 45, now) as PullOutLine.AfterNow
        assertEquals(now - d, line.earlierStartMs)
        assertEquals(PullOutLine.PulledOut(now), PouchTiming.pullOutLine(line.earlierStartMs, d, 45, now))
    }

    @Test
    fun untilNowKeepsTheTossInOnceAMinuteHasPassed() {
        val now = start + 37 * min + 20_000
        val line = PouchTiming.pullOutLine(start, 45 * min, 45, now) as PullOutLine.AfterNow
        assertEquals(37 * min + 20_000, line.untilNowMs)
        assertEquals(PullOutLine.PulledOut(now), PouchTiming.pullOutLine(start, line.untilNowMs!!, 45, now))
        // Add forgotten keeps whole minutes: out a little before now.
        assertEquals(PullOutLine.PulledOut(start + 37 * min), PouchTiming.pullOutLine(start, 37 * min, 45, now))
        val justIn = PouchTiming.pullOutLine(start, min, 45, start + 30_000) as PullOutLine.AfterNow
        assertNull(justIn.untilNowMs)
        assertEquals(start + 30_000 - min, justIn.earlierStartMs)
    }

    @Test
    fun feltAnswersSeeThePullOutOnlyOnceItIsBehindNow() {
        assertEquals(start + 35 * min, PullOutLine.PulledOut(start + 35 * min).pastOutMs)
        assertEquals(start + 45 * min, PullOutLine.ComesOut(start + 45 * min, passed = true).pastOutMs)
        assertNull(PullOutLine.ComesOut(start + 45 * min, passed = false).pastOutMs)
        assertNull(PullOutLine.AfterNow(start + 45 * min, start - 30 * min, 15 * min).pastOutMs)
    }

    @Test
    fun minutesSoFarAreWholeAndWithinThePouchLimits() {
        assertEquals(15, PouchTiming.minutesIn(start, start + 15 * min + 40_000))
        assertEquals(1, PouchTiming.minutesIn(start, start + 20_000))
        assertEquals(PouchTiming.MAX_POUCH_MINUTES, PouchTiming.minutesIn(start, start + 200 * min))
    }

    @Test
    fun untilNowIsTheTimeSinceTheTossInToTheSecond() {
        assertEquals(37 * min + 10_000, PouchTiming.untilNowMs(start, start + 37 * min + 10_000))
    }

    @Test
    fun untilNowNeedsAMinuteAndNoMoreThanAPouchCanStay() {
        assertNull(PouchTiming.untilNowMs(start, start + min - 1))
        assertEquals(min, PouchTiming.untilNowMs(start, start + min))
        assertEquals(90 * min, PouchTiming.untilNowMs(start, start + 90 * min))
        assertNull(PouchTiming.untilNowMs(start, start + 90 * min + 1))
        assertNull(PouchTiming.untilNowMs(start, start - min))
    }

    @Test
    fun editEntryKeepsTheSecondsWhileTheMinutesMatch() {
        val exact = 37 to 37 * min + 10_000
        assertEquals(37 * min + 10_000, PouchTiming.editedDurationMs(stillIn = false, minutes = 37, exact = exact))
        assertEquals(36 * min, PouchTiming.editedDurationMs(stillIn = false, minutes = 36, exact = exact))
        assertEquals(30 * min, PouchTiming.editedDurationMs(stillIn = false, minutes = 30, exact = null))
        assertNull(PouchTiming.editedDurationMs(stillIn = true, minutes = 37, exact = exact))
    }

    @Test
    fun aForgottenPouchStillInKeepsNoEndAndThePouchTimeOfTheSettings() {
        val e = PouchTiming.newEntry(1, 6.0, 0.05, start, s)
        val stillIn = PouchTiming.loggedAfterwards(e, null, s)
        assertNull(stillIn.endTimestamp)
        assertEquals(30, stillIn.pouchMinutes)
        assertEquals(start, stillIn.timestamp)
    }

    @Test
    fun aForgottenPouchPulledOutStayedItsMinutes() {
        val e = PouchTiming.newEntry(1, 6.0, 0.05, start, s)
        val out = PouchTiming.loggedAfterwards(e, 40 * min, s)
        assertEquals(start + 40 * min, out.endTimestamp)
        // Longer than its pouch time: that grows too, so the dose is not cut back.
        assertEquals(40, out.pouchMinutes)
    }

    @Test
    fun aPouchPulledOutByMistakeGoesBackIn() {
        // Pulled out from the widget 2 min after it went in; it is still in. Its own pouch time stays.
        val out = LogEntry(id = 1, pouchTypeId = 1, timestamp = start, strengthMg = 6.0, endTimestamp = start + 2 * min, pouchMinutes = 40)
        val back = PouchTiming.corrected(out, out, start - 5 * min, null, s)
        assertNull(back.endTimestamp)
        assertEquals(start - 5 * min, back.timestamp)
        assertEquals(40, back.pouchMinutes)
    }

    @Test
    fun aPullOutMadeWhileTheWindowWasOpenStays() {
        // The window opened on a pouch in the mouth; the widget pulled it out before Save.
        val opened = LogEntry(id = 1, pouchTypeId = 1, timestamp = start, strengthMg = 6.0, pouchMinutes = 30)
        val current = opened.copy(endTimestamp = start + 20 * min)
        val saved = PouchTiming.corrected(opened, current, start - 5 * min, null, s)
        assertEquals(start + 20 * min, saved.endTimestamp)
        assertEquals(start - 5 * min, saved.timestamp)
    }

    @Test
    fun aPouchCorrectedAsPulledOutStayedItsMinutes() {
        val opened = LogEntry(id = 1, pouchTypeId = 1, timestamp = start, strengthMg = 6.0, pouchMinutes = 30)
        val saved = PouchTiming.corrected(opened, opened, start - 5 * min, 25 * min, s)
        assertEquals(start - 5 * min, saved.timestamp)
        assertEquals(start + 20 * min, saved.endTimestamp)
    }

    @Test
    fun aRecalledAnswerOnAPouchPutBackStaysWhereItIs() {
        // Pulled out by mistake 5 min in; an answer given 35 min later was kept there, as recalled.
        val out = LogEntry(id = 1, pouchTypeId = 1, timestamp = start, strengthMg = 6.0, endTimestamp = start + 5 * min, pouchMinutes = 60)
        val mark = FeltMark(id = 3, entryId = 1, level = Felt.HIT.level, atMs = start + 5 * min, recalled = true)
        // Still in puts the pouch back: it counts as out only at 60 min.
        val back = PouchTiming.corrected(out, out, start, null, s)
        val kept = PouchTiming.placeAnswer(mark, back, s, start + 45 * min)
        assertEquals(mark.copy(recalled = false), kept)
        assertEquals(kept, PouchTiming.placeAnswer(kept, back, s, start + 2 * 60 * min))
        // One still kept as recalled once that is behind now is about the pouch again.
        assertEquals(mark.copy(atMs = start + 60 * min), PouchTiming.placeAnswer(mark, back, s, start + 2 * 60 * min))
    }

    @Test
    fun noAnswerIsKeptLaterThanNow() {
        // From a backup made on a phone whose clock ran ahead; here the pouch is still in.
        val inNow = LogEntry(id = 1, pouchTypeId = 1, timestamp = start, strengthMg = 6.0, pouchMinutes = 60)
        val ahead = FeltMark(id = 3, entryId = 1, level = Felt.HIT.level, atMs = start + 70 * min, recalled = true)
        assertEquals(ahead.copy(atMs = start + 45 * min, recalled = false), PouchTiming.placeAnswer(ahead, inNow, s, start + 45 * min))
    }

    @Test
    fun aForgottenPouchOpensPulledOutThisMinuteAfterItsPouchTime() {
        val minuteStart = 16_667 * min
        assertEquals(ForgottenTimes(minuteStart - 45 * min, 45), ForgottenTimes.opened(minuteStart + 30_000, 45))
    }

    @Test
    fun moreMinutesRollAForgottenTossInBack() {
        assertEquals(ForgottenTimes(start - 5 * min, 50), ForgottenTimes(start, 45).withMinutes(50))
    }

    @Test
    fun fewerMinutesMoveAForgottenTossInLater() {
        assertEquals(ForgottenTimes(start + 15 * min, 30), ForgottenTimes(start, 45).withMinutes(30))
    }

    @Test
    fun aTossInPickedByHandStaysPutAndKeepsTheMinutes() {
        val picked = ForgottenTimes(start, 45).withStart(start - 20 * min)
        assertEquals(ForgottenTimes(start - 20 * min, 45, startPicked = true), picked)
        assertEquals(ForgottenTimes(start - 20 * min, 60, startPicked = true), picked.withMinutes(60))
    }

    @Test
    fun anUnchangedTossInStillFollowsTheMinutes() {
        // OK in the picker without a change: the window still treats the toss-in as not set.
        val same = ForgottenTimes(start, 45).withStart(start)
        assertEquals(ForgottenTimes(start - 5 * min, 50), same.withMinutes(50))
    }
}
