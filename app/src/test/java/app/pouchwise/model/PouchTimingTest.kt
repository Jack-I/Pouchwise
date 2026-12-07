package app.pouchwise.model

import app.pouchwise.data.Felt
import app.pouchwise.data.FeltMark
import app.pouchwise.data.LogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PouchTimingTest {
    private val s = Settings() // default pouch time 30 min
    private val start = 1_000_000_000L
    private val min = 60_000L

    @Test
    fun activeUntilAutoRemoval() {
        val e = LogEntry(pouchTypeId = 1, timestamp = start, strengthMg = 8.0)
        assertTrue(PouchTiming.isActive(e, s, start + 10 * min))
        assertTrue(PouchTiming.isActive(e, s, start + 29 * min))
        assertFalse(PouchTiming.isActive(e, s, start + 30 * min))
        assertFalse(PouchTiming.isActive(e, s, start - 1))
        assertEquals(30 * min, PouchTiming.effectiveDurationMs(e, s))
    }

    @Test
    fun removingEarlyShortensTheDose() {
        val e = LogEntry(pouchTypeId = 1, timestamp = start, strengthMg = 8.0)
        val finished = PouchTiming.finish(e, s, start + 12 * min)
        assertEquals(start + 12 * min, finished.endTimestamp)
        assertFalse(PouchTiming.isActive(finished, s, start + 13 * min))
        assertEquals(12 * min, PouchTiming.effectiveDurationMs(finished, s))
        assertEquals(12 * min, PouchTiming.toDose(finished, s).durationMs)
    }

    @Test
    fun absorbedGrowsWhileInAndFreezesAfterRemoval() {
        val e = LogEntry(pouchTypeId = 1, timestamp = start, strengthMg = 10.0)
        assertEquals(0.0, PouchTiming.absorbedMg(e, s, start - 1), 1e-12)
        val at10 = PouchTiming.absorbedMg(e, s, start + 10 * min)
        val at20 = PouchTiming.absorbedMg(e, s, start + 20 * min)
        val at30 = PouchTiming.absorbedMg(e, s, start + 30 * min)
        val at90 = PouchTiming.absorbedMg(e, s, start + 90 * min)
        assertTrue(0.0 < at10 && at10 < at20 && at20 < at30)
        assertEquals(3.0, at30, 1e-9)          // full pouch time: 30 % of 10 mg
        assertEquals(at30, at90, 1e-12)        // nothing more after the pouch time

        val removed = PouchTiming.finish(e, s, start + 15 * min)
        val expected = 10.0 * Pharmacokinetics.uptake(s.pk) * Pharmacokinetics.released(15.0, Brands.averageK)
        assertEquals(expected, PouchTiming.absorbedMg(removed, s, start + 15 * min), 1e-9)
        assertEquals(expected, PouchTiming.absorbedMg(removed, s, start + 5 * 60 * min), 1e-9)
    }

    @Test
    fun finishIsClampedBetweenOneMinuteAndPouchTime() {
        val e = LogEntry(pouchTypeId = 1, timestamp = start, strengthMg = 8.0)
        assertEquals(start + min, PouchTiming.finish(e, s, start + 5_000).endTimestamp)
        assertEquals(start + 30 * min, PouchTiming.finish(e, s, start + 90 * min).endTimestamp)
    }

    @Test
    fun aLoggedPouchKeepsItsOwnTimeWhenTheSettingChanges() {
        val e = LogEntry(pouchTypeId = 1, timestamp = start, strengthMg = 8.0, pouchMinutes = 30)
        val longer = Settings(pk = PkParams(absorptionMinutes = 60))
        val shorter = Settings(pk = PkParams(absorptionMinutes = 20))
        for (changed in listOf(longer, shorter)) {
            assertEquals(30 * min, PouchTiming.effectiveDurationMs(e, changed))
            assertTrue(PouchTiming.isActive(e, changed, start + 25 * min))
            assertFalse(PouchTiming.isActive(e, changed, start + 30 * min))
            assertEquals(PouchTiming.absorbedMg(e, s, start + 25 * min), PouchTiming.absorbedMg(e, changed, start + 25 * min), 1e-12)
        }
        val takenOut = PouchTiming.finish(e, s, start + 25 * min)
        assertEquals(25 * min, PouchTiming.effectiveDurationMs(takenOut, shorter)) // not cut to the new 20 min
    }

    @Test
    fun lastOutIsThePouchThatCameOutLastNotTheOneThatWentInLast() {
        val a = LogEntry(id = 1, pouchTypeId = 1, timestamp = start, strengthMg = 8.0, pouchMinutes = 30)                // out by itself at +30
        val b = LogEntry(id = 2, pouchTypeId = 1, timestamp = start + 5 * min, strengthMg = 8.0, endTimestamp = start + 6 * min, pouchMinutes = 30)
        assertEquals(start + 30 * min, PouchTiming.lastOutMs(listOf(a, b), s, start + 50 * min))
        // while A is still in, the last one out is B
        assertEquals(start + 6 * min, PouchTiming.lastOutMs(listOf(a, b), s, start + 20 * min))
        assertEquals(null, PouchTiming.lastOutMs(listOf(a), s, start + 10 * min))
    }

    @Test
    fun movingTheStartKeepsARecordedRemoval() {
        // + tapped at 10:12 for a pouch that went in at 10:00, taken out at 10:30
        val e = LogEntry(pouchTypeId = 1, timestamp = start + 12 * min, strengthMg = 8.0, endTimestamp = start + 30 * min, pouchMinutes = 30)
        val fixed = PouchTiming.withNewStart(e, start, s)
        assertEquals(start + 30 * min, fixed.endTimestamp)
        assertEquals(30 * min, PouchTiming.effectiveDurationMs(fixed, s))
        // moved past its removal: the removal moves along and keeps the duration
        val later = PouchTiming.withNewStart(e, start + 40 * min, s)
        assertEquals(start + 58 * min, later.endTimestamp)
        // a pouch still in keeps no end
        assertEquals(null, PouchTiming.withNewStart(e.copy(endTimestamp = null), start, s).endTimestamp)
    }

    @Test
    fun movingTheStartKeepsTheDayUnlessItLandsInAnother() {
        // Logged at 02:00 while days started at midnight; they start at 04:00 now.
        val at = LocalDateTime.of(2026, 10, 19, 2, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val e = LogEntry(pouchTypeId = 1, timestamp = at, strengthMg = 8.0, pouchMinutes = 30, day = DayKeys.epochDay(at, 0))
        val fourAm = Settings(dayStartHour = 4)
        // five minutes earlier: still the day it was logged into, not yesterday under the new rule
        assertEquals(e.day, PouchTiming.withNewStart(e, at - 5 * min, fourAm).day)
        // a day back: the day that time belongs to now, not the one it was logged into
        val dayBack = at - 24 * 60 * min
        assertEquals(DayKeys.epochDay(dayBack, 4), PouchTiming.withNewStart(e, dayBack, fourAm).day)
    }

    @Test
    fun settingTheTimeInTheMouthChangesTheDoseEvenForAPouchThatCameOutByItself() {
        // Out by itself after 30 min; really it was in for 12.
        val e = LogEntry(pouchTypeId = 1, timestamp = start, strengthMg = 8.0, pouchMinutes = 30)
        val shorter = PouchTiming.withTimes(e, start, 12 * min, s)
        assertEquals(start + 12 * min, shorter.endTimestamp)
        assertEquals(12 * min, PouchTiming.toDose(shorter, s).durationMs)
        assertTrue(PouchTiming.absorbedMg(shorter, s, start + 60 * min) < PouchTiming.absorbedMg(e, s, start + 60 * min))
        // Moving the start keeps the minutes.
        val moved = PouchTiming.withTimes(shorter, start - 20 * min, 12 * min, s)
        assertEquals(start - 8 * min, moved.endTimestamp)
        // Longer than its own pouch time: that grows too, so the dose is not cut back to 30 min.
        val longer = PouchTiming.withTimes(e, start, 45 * min, s)
        assertEquals(45, longer.pouchMinutes)
        assertEquals(45 * min, PouchTiming.effectiveDurationMs(longer, s))
        assertEquals(PouchTiming.MAX_POUCH_MINUTES * min, PouchTiming.effectiveDurationMs(PouchTiming.withTimes(e, start, 500 * min, s), s))
    }

    @Test
    fun anAnswerGivenLongAfterThePullOutCountsAtThePullOut() {
        // In for 38 minutes.
        val e = PouchTiming.withTimes(LogEntry(pouchTypeId = 1, timestamp = start, strengthMg = 6.0, pouchMinutes = 30), start, 38 * min, s)
        val live = FeltMark(entryId = 1, level = Felt.HIT.level, atMs = start + 20 * min)
        val later = start + 2 * 24 * 60 * min
        assertEquals(live, PouchTiming.placeAnswer(live, e, s, later))
        // Shortly after the pull-out it is still how it feels then.
        val soonAfter = live.copy(atMs = start + 60 * min)
        assertEquals(soonAfter, PouchTiming.placeAnswer(soonAfter, e, s, later))
        // The next day it is about the pouch.
        val pulledOut = live.copy(atMs = start + 38 * min, recalled = true)
        assertEquals(pulledOut, PouchTiming.placeAnswer(live.copy(atMs = start + 26 * 60 * min), e, s, later))
        // A recalled answer follows the pouch when its time in the mouth is corrected.
        val shorter = PouchTiming.withTimes(e, start, 25 * min, s)
        assertEquals(start + 25 * min, PouchTiming.placeAnswer(pulledOut, shorter, s, later).atMs)
        // A start corrected past an answer takes the answer along: none comes before its pouch.
        val laterStart = PouchTiming.withNewStart(e, start + 30 * min, s)
        assertEquals(start + 30 * min, PouchTiming.placeAnswer(live, laterStart, s, later).atMs)
    }

    @Test
    fun aNewEntryRecordsItsPouchTimeAndDay() {
        val e = PouchTiming.newEntry(7, 6.0, 0.08, start, Settings(pk = PkParams(absorptionMinutes = 40), dayStartHour = 4))
        assertEquals(40, e.pouchMinutes)
        assertEquals(DayKeys.epochDay(start, 4), e.day)
    }

    @Test
    fun rowsWithoutAStoredTimeFollowTheSetting() {
        val e = LogEntry(pouchTypeId = 1, timestamp = start, strengthMg = 8.0)
        assertEquals(20 * min, PouchTiming.effectiveDurationMs(e, Settings(pk = PkParams(absorptionMinutes = 20))))
        assertEquals(30, PouchTiming.newPouchMinutes(s))
    }
}
