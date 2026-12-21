package app.pouchwise.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pouchwise.AppViewModel
import app.pouchwise.R
import app.pouchwise.data.Felt
import app.pouchwise.data.LogEntry
import app.pouchwise.model.*
import app.pouchwise.ui.components.*
import app.pouchwise.ui.theme.AppColors
import app.pouchwise.util.Fmt
import app.pouchwise.util.Money
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val SHOWN_WEEKS = 5

@Composable
fun HistoryScreen(vm: AppViewModel, onEditPouches: () -> Unit) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val feltMarks by vm.feltMarks.collectAsStateWithLifecycle()

    val today = DayKeys.epochDay(wallClock(now), settings.dayStartHour)
    val chartStart = today - 13
    val firstDay = remember(entries, settings.dayStartHour) {
        entries.minOfOrNull { DayKeys.of(it, settings.dayStartHour) }
    } ?: today
    val weeks = remember(firstDay, today) { Stats.gardenWeeks(firstDay, today, SHOWN_WEEKS) }

    val stats = remember(entries, plans, settings, today) {
        Stats.dailyStats(entries, settings, minOf(firstDay, weeks.last(), chartStart, today - 30), today, plans, today)
    }
    val byDay = remember(stats) { stats.associateBy { it.epochDay } }
    // The whole history, and at least two weeks.
    val chartStats = remember(stats, firstDay, chartStart) { stats.filter { it.epochDay >= minOf(firstDay, chartStart) } }
    val futureLimits = remember(settings, today) { (1..7).map { (today + it) to Limits.limitForDayRounded(settings, today + it) } }

    val withData = stats.filter { it.hasData }
    val overTotal = withData.count { !it.withinLimit }
    // The 30- and 7-day figures leave out today, which is still running.
    val last30 = withData.filter { it.epochDay in (today - 30)..(today - 1) }
    val within30 = last30.count { it.withinLimit }
    val last7 = withData.filter { it.epochDay in (today - 7)..(today - 1) }
    // In today's unit from the raw counts, so a switch between pouches and mg does not mix units.
    val avg7 = if (last7.isEmpty()) 0.0
               else last7.sumOf { if (settings.limitMode == LimitMode.COUNT) it.count.toDouble() else it.mg } / last7.size
    val streak = Stats.streak(stats)
    val totalMg = entries.sumOf { it.strengthMg }

    var selectedDay by remember { mutableStateOf<Long?>(null) }
    var section by rememberSaveable { mutableIntStateOf(0) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTitle(stringResource(R.string.history_title))

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val sections = listOf(R.string.history_days, R.string.history_patterns, R.string.history_spending)
            sections.forEachIndexed { i, res ->
                SegmentedButton(
                    selected = section == i,
                    onClick = { section = i },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = sections.size),
                    icon = {},
                ) { FittingText(stringResource(res), MaterialTheme.typography.labelMedium) }
            }
        }

        when (section) {
            1 -> {
                PatternsCard(remember(entries, settings, today) { Patterns.summary(entries, settings, today, System.currentTimeMillis()) })
                val felt = remember(entries, feltMarks, settings, today) { FeltPatterns.summary(entries, feltMarks, settings, today) }
                if (felt.answered > 0) FeltCard(felt, today)
            }
            2 -> SpendingCard(remember(entries, settings, today) { Spending.summary(entries, settings, today) }, settings, onEditPouches)
            else -> {
                SoftCard {
                    Text(stringResource(R.string.garden_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.garden_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    DayGrid(
                        weeks = weeks,
                        today = today,
                        byDay = byDay,
                        selectedDay = selectedDay,
                        onSelect = { selectedDay = if (selectedDay == it) null else it },
                    )
                    val sel = selectedDay?.let { byDay[it] }
                    Spacer(Modifier.height(10.dp))
                    if (sel != null) {
                        val absorbed = entries
                            .filter { DayKeys.of(it, settings.dayStartHour) == sel.epochDay }
                            .sumOf { PouchTiming.absorbedMg(it, settings, now) }
                        Text(
                            "${Fmt.dateWithWeekday(sel.epochDay)} · ${pluralStringResource(R.plurals.count_pouches, sel.count, sel.count)} · " +
                                "${stringResource(R.string.mg_value, Fmt.mg(sel.mg))} · " +
                                "${stringResource(R.string.absorbed_short, Fmt.oneDecimal(absorbed))} · " +
                                "${stringResource(R.string.limit_word)}: ${limitAmount(sel.mode, sel.limit.toDouble())}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        ColourLegend()
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(stringResource(R.string.stats_streak), streak.toString(), Modifier.weight(1f))
                    StatTile(
                        stringResource(R.string.stats_over_total), overTotal.toString(), Modifier.weight(1f),
                        accent = if (overTotal > 0) MaterialTheme.colorScheme.error else null,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(stringResource(R.string.stats_within_30), "$within30 / ${last30.size}", Modifier.weight(1f))
                    StatTile(
                        if (settings.limitMode == LimitMode.COUNT) stringResource(R.string.stats_avg7_count) else stringResource(R.string.stats_avg7_mg),
                        Fmt.oneDecimal(avg7),
                        Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(stringResource(R.string.stats_total), entries.size.toString(), Modifier.weight(1f))
                    StatTile(stringResource(R.string.stats_total_mg), Fmt.mg(totalMg), Modifier.weight(1f))
                }

                SoftCard {
                    Text(stringResource(R.string.daily_usage), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        LegendSwatch(MaterialTheme.colorScheme.primary, stringResource(R.string.legend_usage))
                        LegendSwatch(MaterialTheme.colorScheme.onSurface, stringResource(R.string.legend_limit))
                    }
                    Text(
                        if (settings.limitMode == LimitMode.COUNT) "${stringResource(R.string.unit_pouches)} / ${stringResource(R.string.per_day)}"
                        else "${stringResource(R.string.unit_mg)} / ${stringResource(R.string.per_day)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    DailyBarChart(
                        stats = chartStats,
                        futureLimits = futureLimits,
                        todayDay = today,
                        mode = settings.limitMode,
                        barColor = MaterialTheme.colorScheme.primary,
                        lineColor = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.chart_earlier_days), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.chart_plan_ahead), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                RestCard(vm, entries, settings, today, now)
            }
        }
    }
}

/** Receptor rest day by day; finished days are kept between visits and worked out again only when the log or the settings change. */
@Composable
private fun RestCard(vm: AppViewModel, entries: List<LogEntry>, settings: Settings, today: Long, now: Long) {
    val days = remember(entries, settings.dayStartHour, today) { ReceptorRest.days(entries, settings, today) }
    if (days.isEmpty()) return
    val doses = remember(entries, settings) { entries.map { PouchTiming.toDose(it, settings) } }
    val finished by produceState<List<RestDay>?>(null, doses, settings, days) {
        value = vm.restCache.get(doses, settings, days.first until today) { range ->
            withContext(Dispatchers.Default) { ReceptorRest.byDay(doses, settings, range, System.currentTimeMillis()) { ensureActive() } }
        }
    }
    val running by produceState<RestDay?>(null, doses, settings, today, now) {
        value = withContext(Dispatchers.Default) { ReceptorRest.byDay(doses, settings, today..today, wallClock(now)).firstOrNull() }
    }
    val done = finished ?: return
    val shown = ReceptorRest.joined(done, running, days.first)
    val weeks = remember(done) { ReceptorRest.weeks(done) }
    val hoursFormat = stringResource(R.string.duration_h_mm)
    val minutesFormat = stringResource(R.string.duration_m)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    SoftCard {
        Text(stringResource(R.string.rest_chart_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.rest_chart_sub, Fmt.ngMl(IntervalPlan.RECEPTOR_HALF_NG_ML)), style = MaterialTheme.typography.bodySmall, color = muted)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendSwatch(MaterialTheme.colorScheme.secondary, stringResource(R.string.legend_rest))
            LegendSwatch(MaterialTheme.colorScheme.onSurface, stringResource(R.string.legend_rest_week))
        }
        Text("${stringResource(R.string.unit_hours)} / ${stringResource(R.string.per_day)}", style = MaterialTheme.typography.bodySmall, color = muted)
        Spacer(Modifier.height(8.dp))
        DailyRestChart(
            days = shown,
            weeks = weeks,
            weekLabel = { Fmt.hoursMinutes(it.avgMs, hoursFormat, minutesFormat) },
            barColor = MaterialTheme.colorScheme.secondary,
            lineColor = MaterialTheme.colorScheme.onSurface,
            haloColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        Text(stringResource(R.string.chart_earlier_days), style = MaterialTheme.typography.labelSmall, color = muted)
    }
}

@Composable
private fun SpendingCard(summary: SpendingSummary, settings: Settings, onEditPouches: () -> Unit) {
    val currency = Money.symbol(settings, LocalContext.current)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    SoftCard {
        Text(stringResource(R.string.spending_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        val perPouch = summary.perPouch
        if (perPouch == null) {
            Text(stringResource(R.string.spending_no_prices), style = MaterialTheme.typography.bodySmall, color = muted)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onEditPouches) { Text(stringResource(R.string.spending_set_prices)) }
            return@SoftCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniTile(stringResource(R.string.spending_week), Fmt.money(summary.week, currency), Modifier.weight(1f))
            MiniTile(stringResource(R.string.spending_month), Fmt.money(summary.month, currency), Modifier.weight(1f))
            if (summary.saved != null && summary.sinceDay != null) {
                MiniTile(
                    stringResource(R.string.spending_saved, Fmt.dateShort(summary.sinceDay)),
                    "≈\u00A0" + Fmt.money(summary.saved.coerceAtLeast(0.0), currency),
                    Modifier.weight(1f),
                    accent = MaterialTheme.colorScheme.secondary,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        val baseline = settings.baselinePerDay
        Text(
            if (summary.saved != null && baseline != null) {
                stringResource(R.string.spending_basis, pluralStringResource(R.plurals.count_pouches, baseline, baseline), Fmt.money(perPouch, currency))
            } else stringResource(R.string.spending_no_baseline),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        if (summary.unpriced) Text(stringResource(R.string.spending_unpriced), style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

@Composable
private fun PatternsCard(p: PatternSummary) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    SoftCard {
        Text(stringResource(R.string.patterns_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        if (p.byHour.sum() == 0) {
            Text(stringResource(R.string.patterns_empty), style = small, color = muted)
            return@SoftCard
        }
        Text(stringResource(R.string.patterns_by_hour), style = small, color = muted)
        SimpleBars(p.byHour.map { it.toDouble() }, (0..23).map { it.toString() }, MaterialTheme.colorScheme.primary, labelEvery = 2)
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.patterns_by_weekday), style = small, color = muted)
        val locale = Locale.getDefault()
        SimpleBars(p.byWeekday, DayOfWeek.entries.map { it.getDisplayName(TextStyle.SHORT, locale) }, MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.patterns_first), style = small, color = muted)
                Text(p.firstNow?.let { Fmt.clockMinutes(it) } ?: "—", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                p.firstShift?.takeIf { it != 0 }?.let { shift ->
                    Text(
                        if (shift > 0) stringResource(R.string.patterns_later, durationText(shift * 60_000L))
                        else stringResource(R.string.patterns_earlier, durationText(-shift * 60_000L)),
                        style = small,
                        color = if (shift > 0) MaterialTheme.colorScheme.secondary else muted,
                    )
                }
            }
            Sparkline(p.firstPouch.map { it.toDouble() }, MaterialTheme.colorScheme.secondary, Modifier.size(width = 120.dp, height = 44.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniTile(stringResource(R.string.patterns_break), p.typicalBreakMs?.let { durationText(it) } ?: "—", Modifier.weight(1f))
            MiniTile(stringResource(R.string.patterns_in_mouth), p.avgInMouthMs?.let { durationText(it) } ?: "—", Modifier.weight(1f))
        }
    }
}

/** How pouches felt week by week and for the first pouch of the day: a growing share of "nothing" is tolerance going up. */
@Composable
private fun FeltCard(f: FeltSummary, today: Long) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val colors = AppColors.felt
    val names = Felt.entries.map { stringResource(feltLabel(it)) }
    SoftCard {
        Text(stringResource(R.string.felt_card_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.felt_card_sub, f.answered, f.pouches), style = small, color = muted)
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Felt.entries.forEach { felt ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(colors[felt.level]))
                    Spacer(Modifier.width(4.dp))
                    Text(names[felt.level], style = small, color = muted)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.felt_by_week), style = small, color = muted)
        f.weeks.forEach { w ->
            val range = Fmt.dayRange(w.fromDay, w.monday + 6)
            FeltBar(if (w.monday + 6 >= today) stringResource(R.string.felt_week_running, range) else range, w.counts, colors, names)
        }
        if (f.firstOfDay.sum() > 0) {
            Spacer(Modifier.height(12.dp))
            FeltBar(stringResource(R.string.felt_first_of_day), f.firstOfDay, colors, names)
        }
    }
}

@Composable
private fun FeltBar(label: String, counts: List<Int>, colors: List<Color>, names: List<String>) {
    Column(Modifier.padding(top = 8.dp)) {
        Row {
            Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(counts.sum().toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .semantics { contentDescription = counts.indices.filter { counts[it] > 0 }.joinToString { "${names[it]} ${counts[it]}" } },
        ) {
            counts.forEachIndexed { level, n -> if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(colors[level])) }
        }
    }
}

@Composable
private fun MiniTile(label: String, value: String, modifier: Modifier = Modifier, accent: androidx.compose.ui.graphics.Color? = null) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = accent ?: MaterialTheme.colorScheme.onSurface)
    }
}

/** Snaps to whole weeks; a flick the grid cannot follow goes on to the page in full. Positive is towards older weeks. */
internal class WeekFling(
    private val snap: FlingBehavior,
    private val canScrollForward: () -> Boolean,
    private val canScrollBackward: () -> Boolean,
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float =
        if (initialVelocity > 0 && !canScrollForward() || initialVelocity < 0 && !canScrollBackward()) initialVelocity
        else with(snap) { this@performFling.performFling(initialVelocity) }
}

/** One size for every week's date, shrunk only as far as the widest label needs. */
internal fun dateLabelScale(widthsPx: List<Int>, roomPx: Int): Float {
    val widest = widthsPx.max()
    return if (widest <= roomPx) 1f else roomPx * 0.98f / widest
}

@Composable
private fun DayGrid(
    weeks: List<Long>,
    today: Long,
    byDay: Map<Long, DayStat>,
    selectedDay: Long?,
    onSelect: (Long) -> Unit,
) {
    val card = MaterialTheme.colorScheme.surfaceVariant
    val cornerShare = dayCornerShare(LocalDensity.current.fontScale)
    val locale = Locale.getDefault()
    val state = remember(weeks.first()) { LazyListState() }
    val snap = rememberSnapFlingBehavior(state, SnapPosition.Start)
    val fling = remember(snap, state) { WeekFling(snap, { state.canScrollForward }, { state.canScrollBackward }) }
    val olderAbove by animateFloatAsState(if (state.canScrollForward) 0.6f else 0f, label = "olderAbove")
    val measurer = rememberTextMeasurer()
    val labelSmall = MaterialTheme.typography.labelSmall
    BoxWithConstraints {
        val density = LocalDensity.current
        val labelPx = with(density) { 40.dp.roundToPx() }
        // Whole pixels, so the window holds exactly SHOWN_WEEKS rows and not a sliver of the next.
        val tilePx = with(density) { (constraints.maxWidth - labelPx - 7 * 4.dp.roundToPx()) / 7 }
        val tileSize = with(density) { tilePx.toDp() }
        val window = with(density) { (SHOWN_WEEKS * tilePx + (SHOWN_WEEKS - 1) * 6.dp.roundToPx()).toDp() }
        // The 28th is the longest date of each month.
        val dateStyle = remember(measurer, labelSmall, locale, density, labelPx) {
            val widths = (1..12).map { m ->
                measurer.measure(Fmt.dateShort(LocalDate.of(2026, m, 28).toEpochDay()), labelSmall, softWrap = false, maxLines = 1).size.width
            }
            val k = dateLabelScale(widths, labelPx)
            if (k == 1f) labelSmall
            else labelSmall.copy(fontSize = labelSmall.fontSize * k, letterSpacing = if (labelSmall.letterSpacing.isSp) labelSmall.letterSpacing * k else labelSmall.letterSpacing)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp).graphicsLayer { alpha = olderAbove },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DayOfWeek.entries.forEach { dow ->
                    Text(
                        dow.getDisplayName(TextStyle.NARROW, locale),
                        modifier = Modifier.width(tileSize),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            LazyColumn(
                Modifier.height(window),
                state = state,
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
                flingBehavior = fling,
                userScrollEnabled = weeks.size > SHOWN_WEEKS,
            ) {
                items(weeks, key = { it }) { rowStart ->
                    Row(Modifier.height(tileSize), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.width(40.dp).wrapContentHeight(unbounded = true)) {
                            Text(Fmt.dateShort(rowStart), style = dateStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        }
                        for (i in 0 until 7) {
                            val day = rowStart + i
                            val stat = if (day <= today) byDay[day] else null
                            val level = GardenLevel.of(stat)
                            val isToday = day == today
                            val selected = day == selectedDay
                            val showNumbers = stat != null && stat.hasData
                            val tile = gardenColor(level, card)
                            val ring = if (selected) MaterialTheme.colorScheme.onSurface else if (isToday) MaterialTheme.colorScheme.primary else null
                            Box(
                                modifier = Modifier
                                    .size(tileSize)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (level == GardenLevel.EMPTY) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (day > today) 0.35f else 0.8f)
                                        else tile,
                                    )
                                    .then(if (ring != null) Modifier.dayRing(ring, card, RoundedCornerShape(10.dp)) else Modifier)
                                    .then(if (level.overLimit) Modifier.overLimitCorner(tile, cornerShare) else Modifier)
                                    .then(if (day <= today) Modifier.clickable { onSelect(day) } else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (showNumbers) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            stat!!.count.toString(),
                                            fontSize = 14.sp,
                                            lineHeight = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = contentColorOn(tile),
                                        )
                                        Text(
                                            Fmt.mg(stat.mg),
                                            fontSize = 10.sp,
                                            lineHeight = 12.sp,
                                            color = contentColorOn(tile),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColourLegend() {
    val card = MaterialTheme.colorScheme.surfaceVariant
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GardenLevel.entries.filter { it != GardenLevel.EMPTY }.forEach { lvl ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                val swatch = gardenColor(lvl, card)
                Box(
                    Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(swatch)
                        .then(if (lvl.overLimit) Modifier.overLimitCorner(swatch, 0.5f) else Modifier),
                )
                Spacer(Modifier.width(4.dp))
                Text(lvl.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
