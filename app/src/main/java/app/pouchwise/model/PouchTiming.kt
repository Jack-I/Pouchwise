package app.pouchwise.model

import app.pouchwise.data.FeltMark
import app.pouchwise.data.LogEntry
import kotlin.math.max
import kotlin.math.min

/**
 * How long a pouch was (or is) in, and how much nicotine it has delivered. A pouch counts as removed
 * after its own pouch time ([LogEntry.pouchMinutes], taken from the settings when it went in) unless
 * the user removed it earlier. Changing the setting later affects new pouches only.
 */
object PouchTiming {
    /** No pouch counts as in for less than this. */
    const val MIN_DURATION_MS = 60_000L

    /** Upper bound of the pouch-time setting; no pouch can stay in longer. */
    const val MAX_POUCH_MINUTES = 90

    /** Pouch time for a pouch put in now. */
    fun newPouchMinutes(s: Settings): Int = s.pk.absorptionMinutes.coerceAtLeast(1)

    /** A pouch going in at [atMs], with everything that shapes its past fixed now. */
    fun newEntry(
        pouchTypeId: Long,
        strengthMg: Double,
        releaseK: Double,
        atMs: Long,
        s: Settings,
        pricePerPouch: Double? = null,
        planLevelMg: Double? = null,
    ): LogEntry =
        LogEntry(
            pouchTypeId = pouchTypeId,
            timestamp = atMs,
            strengthMg = strengthMg,
            releaseK = releaseK,
            pouchMinutes = newPouchMinutes(s),
            day = DayKeys.epochDay(atMs, s.dayStartHour),
            pricePerPouch = pricePerPouch,
            planLevelMg = planLevelMg,
        )

    /** This pouch's full time; rows from before it was stored fall back to the current setting. */
    fun pouchMinutes(e: LogEntry, s: Settings): Int = (e.pouchMinutes ?: s.pk.absorptionMinutes).coerceAtLeast(1)

    fun autoMs(e: LogEntry, s: Settings): Long = pouchMinutes(e, s) * 60_000L

    /** True while the pouch is still in and its automatic removal time has not passed. */
    fun isActive(e: LogEntry, s: Settings, nowMs: Long): Boolean =
        e.endTimestamp == null && nowMs >= e.timestamp && nowMs < e.timestamp + autoMs(e, s)

    /** Planned or actual time in the mouth, clamped to [1 min, the pouch's own time]. */
    fun effectiveDurationMs(e: LogEntry, s: Settings): Long {
        val auto = autoMs(e, s)
        val end = e.endTimestamp ?: return auto
        return (end - e.timestamp).coerceIn(MIN_DURATION_MS, auto)
    }

    fun toDose(e: LogEntry, s: Settings): Dose =
        Dose(e.timestamp, e.strengthMg, effectiveDurationMs(e, s), e.releaseK, pouchMinutes(e, s))

    /**
     * Nicotine absorbed from this pouch by [nowMs]: labelled strength × the share released in the minutes it has
     * been in so far (capped at its planned time) × the share of that reaching the blood.
     */
    fun absorbedMg(e: LogEntry, s: Settings, nowMs: Long): Double {
        val planned = effectiveDurationMs(e, s)
        val soFar = min(planned, max(nowMs - e.timestamp, 0L))
        if (soFar <= 0L) return 0.0
        return e.strengthMg * Pharmacokinetics.uptake(s.pk) * Pharmacokinetics.released(soFar / 60_000.0, e.releaseK)
    }

    /** Felt answers given more than this after the pouch came out describe the pouch rather than that moment. */
    const val RECALL_AFTER_MS = 30 * 60_000L

    /** When the pouch came out, or will by itself. */
    fun outMs(e: LogEntry, s: Settings): Long = e.timestamp + effectiveDurationMs(e, s)

    /** The pull-out [outMs] when an answer given at [atMs] counts there as recalled; null when it keeps its own moment. */
    fun recalledAt(atMs: Long, recalled: Boolean, outMs: Long): Long? = outMs.takeIf { recalled || atMs > it + RECALL_AFTER_MS }

    /**
     * A felt answer as it is kept: never before its pouch went in (a corrected start can pass it) or after [nowMs], and
     * one given long after the pouch came out counts at its pull-out, marked as recalled. Until that pull-out is behind
     * now (a pouch put back in), none counts there: each stays where it is.
     */
    fun placeAnswer(mark: FeltMark, e: LogEntry, s: Settings, nowMs: Long): FeltMark {
        val placed = mark.copy(atMs = mark.atMs.coerceIn(e.timestamp, maxOf(e.timestamp, nowMs)))
        val out = outMs(e, s)
        if (out > nowMs) return placed.copy(recalled = false)
        return recalledAt(placed.atMs, placed.recalled, out)?.let { placed.copy(atMs = it, recalled = true) } ?: placed
    }

    /** Marks the pouch as taken out now. */
    fun finish(e: LogEntry, s: Settings, nowMs: Long): LogEntry =
        e.copy(endTimestamp = nowMs.coerceIn(e.timestamp + MIN_DURATION_MS, e.timestamp + autoMs(e, s)))

    /** When the most recent pouch came out, by hand or by its own time; null while nothing has come out. */
    fun lastOutMs(entries: List<LogEntry>, s: Settings, nowMs: Long): Long? =
        entries.asSequence()
            .filter { it.timestamp <= nowMs && !isActive(it, s, nowMs) }
            .map { min(it.timestamp + effectiveDurationMs(it, s), nowMs) }
            .maxOrNull()

    /**
     * The entry with its start moved to [newStartMs]. A recorded removal stays where it was, so fixing a
     * late tap on + does not shorten the pouch; it moves along only if it would otherwise come before the
     * new start. The tracking day stays unless the new start falls on another day under the current rules.
     */
    fun withNewStart(e: LogEntry, newStartMs: Long, s: Settings): LogEntry {
        val end = e.endTimestamp?.let { if (it >= newStartMs + MIN_DURATION_MS) it else it + (newStartMs - e.timestamp) }
            ?.coerceIn(newStartMs + MIN_DURATION_MS, newStartMs + autoMs(e, s))
        return e.copy(timestamp = newStartMs, endTimestamp = end, day = dayAfterMove(e, newStartMs, s))
    }

    /**
     * A finished pouch with its start and its time in the mouth set by hand. A time longer than the pouch's
     * own raises that too, so the model does not cut it back.
     */
    fun withTimes(e: LogEntry, newStartMs: Long, durationMs: Long, s: Settings): LogEntry {
        val d = durationMs.coerceIn(MIN_DURATION_MS, MAX_POUCH_MINUTES * 60_000L)
        val minutes = max(pouchMinutes(e, s), ((d + 59_999L) / 60_000L).toInt())
        return e.copy(timestamp = newStartMs, endTimestamp = newStartMs + d, pouchMinutes = minutes, day = dayAfterMove(e, newStartMs, s))
    }

    private fun dayAfterMove(e: LogEntry, newStartMs: Long, s: Settings): Long {
        val newDay = DayKeys.epochDay(newStartMs, s.dayStartHour)
        return if (e.day != null && DayKeys.epochDay(e.timestamp, s.dayStartHour) == newDay) e.day else newDay
    }

    /** The line under a pouch window's fields; [durationMs] is null while the pouch is still in. */
    fun pullOutLine(startMs: Long, durationMs: Long?, pouchMinutes: Int, nowMs: Long): PullOutLine {
        if (durationMs == null) {
            val at = startMs + pouchMinutes * 60_000L
            return PullOutLine.ComesOut(at, passed = at <= nowMs)
        }
        val at = startMs + durationMs
        return if (at <= nowMs) PullOutLine.PulledOut(at) else PullOutLine.AfterNow(at, nowMs - durationMs, untilNowMs(startMs, nowMs))
    }

    /** Whole minutes in by [nowMs], within what a pouch can stay. */
    fun minutesIn(startMs: Long, nowMs: Long): Int = ((nowMs - startMs) / 60_000L).coerceIn(1L, MAX_POUCH_MINUTES.toLong()).toInt()

    /** The time in the mouth of a pouch pulled out at [nowMs], seconds included; null unless a pouch can stay that long. */
    fun untilNowMs(startMs: Long, nowMs: Long): Long? =
        (nowMs - startMs).takeIf { it in MIN_DURATION_MS..MAX_POUCH_MINUTES * 60_000L }

    /** What Edit entry saves: null while still in, the [exact] time while its minutes are the ones shown. */
    fun editedDurationMs(stillIn: Boolean, minutes: Int, exact: Pair<Int, Long>?): Long? = when {
        stillIn -> null
        exact != null && exact.first == minutes -> exact.second
        else -> minutes * 60_000L
    }

    /** A pouch logged afterwards: [e] as made at its toss-in, out after [durationMs] unless that is null. */
    fun loggedAfterwards(e: LogEntry, durationMs: Long?, s: Settings): LogEntry =
        durationMs?.let { withTimes(e, e.timestamp, it, s) } ?: e

    /**
     * A correction from a window opened on [opened], applied to [current], the row as it is now. Still in puts a pouch
     * the window opened pulled out back in; otherwise a pull-out made elsewhere while the window was open stays.
     */
    fun corrected(opened: LogEntry, current: LogEntry, newStartMs: Long, durationMs: Long?, s: Settings): LogEntry = when {
        durationMs != null -> withTimes(current, newStartMs, durationMs, s)
        opened.endTimestamp != null -> withNewStart(current.copy(endTimestamp = null), newStartMs, s)
        else -> withNewStart(current, newStartMs, s)
    }
}

/** What a pouch window says about the pull-out; [pastOutMs] is the pull-out once it is behind now. */
sealed interface PullOutLine {
    val pastOutMs: Long?

    /** Still in: counts as out at [atMs] unless pulled out sooner. */
    data class ComesOut(val atMs: Long, val passed: Boolean) : PullOutLine {
        override val pastOutMs: Long? get() = atMs.takeIf { passed }
    }

    data class PulledOut(val atMs: Long) : PullOutLine {
        override val pastOutMs: Long? get() = atMs
    }

    /**
     * A pull-out later than now, which cannot be saved. The ways out: [earlierStartMs] keeps the time in the mouth and
     * puts the pull-out at now; [untilNowMs] keeps the toss-in, once it is a minute or more ago.
     */
    data class AfterNow(val atMs: Long, val earlierStartMs: Long, val untilNowMs: Long?) : PullOutLine {
        override val pastOutMs: Long? get() = null
    }
}

/** Toss-in and minutes of a pouch logged afterwards. Until the toss-in is picked by hand, the minutes move it and the pull-out stays. */
data class ForgottenTimes(val startMs: Long, val minutes: Int, val startPicked: Boolean = false) {
    fun withMinutes(n: Int): ForgottenTimes =
        copy(startMs = if (startPicked) startMs else startMs + (minutes - n) * 60_000L, minutes = n)

    /** A toss-in picked by hand; the same one again changes nothing. */
    fun withStart(ms: Long): ForgottenTimes = if (ms == startMs) this else copy(startMs = ms, startPicked = true)

    companion object {
        /** Pulled out this minute after [pouchMinutes]. */
        fun opened(nowMs: Long, pouchMinutes: Int) =
            ForgottenTimes(Math.floorDiv(nowMs, 60_000L) * 60_000L - pouchMinutes * 60_000L, pouchMinutes)
    }
}
