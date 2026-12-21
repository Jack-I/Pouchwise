package app.pouchwise.model

import app.pouchwise.data.LogEntry
import app.pouchwise.data.PlanVersion
import java.time.LocalDate

data class DayStat(
    val epochDay: Long,
    val count: Int,
    val mg: Double,
    val limit: Int,
    val mode: LimitMode,
    /** False for days before the first log entry (nothing to judge). */
    val hasData: Boolean,
) {
    val used: Double get() = Limits.usage(mode, count, mg)
    val ratio: Double get() = if (limit <= 0) (if (used > 0) 2.0 else 0.0) else used / limit
    val withinLimit: Boolean get() = !Limits.isOver(used, limit)
}

/** Face for a day: three steps within the limit, three beyond it, sunglasses for a pouch-free day. */
enum class GardenLevel(val emoji: String, val label: String) {
    EMPTY("", ""),
    CLEAN("😎", "0"),
    GOOD("😊", "≤33%"),
    OK("🙂", "≤66%"),
    AT_LIMIT("😐", "≤100%"),
    OVER("😬", "≤125%"),
    SAD("😞", "≤150%"),
    FAR_OVER("🤢", ">150%");

    val overLimit: Boolean get() = this >= OVER

    companion object {
        fun of(stat: DayStat?): GardenLevel {
            if (stat == null || !stat.hasData) return EMPTY
            if (stat.count == 0) return CLEAN
            val r = stat.ratio
            return when {
                r <= 1.0 / 3 + 1e-9 -> GOOD
                r <= 2.0 / 3 + 1e-9 -> OK
                stat.withinLimit -> AT_LIMIT
                r <= 1.25 + 1e-9 -> OVER
                r <= 1.5 + 1e-9 -> SAD
                else -> FAR_OVER
            }
        }
    }
}

object Stats {
    /**
     * Per-day aggregates for [fromDay]..[toDay] inclusive. Each entry counts toward the day it was logged
     * into, and each day before [today] is judged by the plan recorded for it in [plans].
     */
    fun dailyStats(
        entries: List<LogEntry>,
        s: Settings,
        fromDay: Long,
        toDay: Long,
        plans: List<PlanVersion> = emptyList(),
        today: Long = toDay,
    ): List<DayStat> {
        val counts = HashMap<Long, Int>()
        val mgs = HashMap<Long, Double>()
        var firstDay = Long.MAX_VALUE
        for (e in entries) {
            val d = DayKeys.of(e, s.dayStartHour)
            if (d < firstDay) firstDay = d
            counts[d] = (counts[d] ?: 0) + 1
            mgs[d] = (mgs[d] ?: 0.0) + e.strengthMg
        }
        return (fromDay..toDay).map { d ->
            val plan = PlanHistory.settingsForDay(d, today, plans, s)
            DayStat(
                epochDay = d,
                count = counts[d] ?: 0,
                mg = mgs[d] ?: 0.0,
                limit = Limits.limitForDayRounded(plan, d),
                mode = plan.limitMode,
                hasData = d >= firstDay,
            )
        }
    }

    /** The middle value, or the mean of the two middle ones; null for no values. */
    fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    /** Mondays of the weeks from [firstDay]'s to [today]'s, newest first; at least [minWeeks] of them. */
    fun gardenWeeks(firstDay: Long, today: Long, minWeeks: Int): List<Long> {
        fun monday(day: Long) = day - (LocalDate.ofEpochDay(day).dayOfWeek.value - 1)
        val thisMonday = monday(today)
        val weeks = maxOf(minWeeks.toLong(), (thisMonday - monday(firstDay)) / 7 + 1)
        return (0 until weeks).map { thisMonday - it * 7 }
    }

    /** Consecutive days within the limit, counted backwards from the last element. */
    fun streak(stats: List<DayStat>): Int {
        var n = 0
        for (st in stats.asReversed()) {
            if (!st.hasData) break
            if (st.withinLimit) n++ else break
        }
        return n
    }
}
