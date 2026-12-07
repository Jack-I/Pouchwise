package app.pouchwise.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pouchwise.AppViewModel
import app.pouchwise.R
import app.pouchwise.data.Felt
import app.pouchwise.data.FeltMark
import app.pouchwise.data.LogEntry
import app.pouchwise.data.PouchType
import app.pouchwise.data.pricePerPouch
import app.pouchwise.model.*
import app.pouchwise.ui.components.*
import app.pouchwise.ui.theme.AppColors
import app.pouchwise.ui.theme.pouchColor
import app.pouchwise.util.Fmt
import app.pouchwise.util.Money
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val LOG_SPAN_MS = 30 * 3_600_000L

/** One tracking day's pouches in the log, newest first, with the marks that day gave them. */
private class LogDay(val day: Long, val entries: List<LogEntry>, val overIds: Set<Long>, val earlyIds: Set<Long>)

@Composable
fun TrackScreen(vm: AppViewModel, onEditPouches: () -> Unit) {
    val typesOrNull by vm.types.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val now by vm.now.collectAsStateWithLifecycle()
    val feltMarks by vm.feltMarks.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()

    val types = typesOrNull ?: return
    val active = remember(types) { types.filter { !it.archived } }
    val typesById = remember(types) { types.associateBy { it.id } }

    // A one-second clock runs only while a pouch is in, for the countdown and the running absorbed amount.
    val wallNow = wallClock(now)
    // It ticks on the whole seconds of the latest pouch in, so its timer never skips a second.
    val tickFrom = entries.filter { PouchTiming.isActive(it, settings, wallNow) }.maxOfOrNull { it.timestamp }
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tickFrom) {
        val from = tickFrom ?: return@LaunchedEffect
        while (true) {
            // Paced by frames, so the clock rests while the app is not on screen.
            tick = withFrameMillis { System.currentTimeMillis() }
            delay(1_000 - Math.floorMod(tick - from, 1_000L))
        }
    }
    val clock = if (tickFrom != null) maxOf(tick, wallNow) else wallNow
    val activeEntries = entries.filter { PouchTiming.isActive(it, settings, clock) }

    val today = DayKeys.epochDay(wallNow, settings.dayStartHour)
    val todaysAsc = remember(entries, settings.dayStartHour, today) {
        entries.filter { DayKeys.of(it, settings.dayStartHour) == today }
    }
    val count = todaysAsc.size
    val mg = todaysAsc.sumOf { it.strengthMg }
    val absorbedToday = todaysAsc.sumOf { PouchTiming.absorbedMg(it, settings, clock) }
    val limit = Limits.limitForDayRounded(settings, today)
    // The log reaches back 30 hours, so a pouch from just before the day changed can still be corrected;
    // each pouch keeps the marks of its own day.
    val logFromMs = Math.floorDiv(wallNow - LOG_SPAN_MS, 60_000L) * 60_000L
    val logDays = remember(entries, settings, plans, today, logFromMs) {
        entries.filter { it.timestamp >= logFromMs }.asReversed()
            .groupBy { DayKeys.of(it, settings.dayStartHour) }
            .map { (day, newestFirst) ->
                val dayAsc = entries.filter { DayKeys.of(it, settings.dayStartHour) == day }
                val plan = PlanHistory.settingsForDay(day, today, plans, settings)
                LogDay(
                    day, newestFirst,
                    overIds = Limits.overLimitEntryIds(dayAsc, plan, Limits.limitForDayRounded(plan, day)),
                    earlyIds = IntervalPlan.earlyIds(dayAsc, entries, settings),
                )
            }
    }
    val pouchInNow = activeEntries.isNotEmpty()
    // The interval plan: the level below which the next pouch is due, and when the next one is better after.
    val doses = remember(entries, settings) { entries.map { PouchTiming.toDose(it, settings) } }
    val planLevel = remember(entries, settings, today) { IntervalPlan.threshold(entries, settings, wallNow) }
    val nextOnPlan = remember(doses, settings, planLevel, now) {
        planLevel?.let { IntervalPlan.next(doses, settings.pk, it, System.currentTimeMillis()) }
    }
    val spentToday = todaysAsc.mapNotNull { it.pricePerPouch }.takeIf { it.isNotEmpty() }?.sum()
    val lastOutMs = PouchTiming.lastOutMs(entries, settings, clock)

    // Earlier days in the log stay folded until tapped; today's pouches are always shown.
    var openDays by rememberSaveable { mutableStateOf(listOf<Long>()) }
    // A pouch saved onto an earlier day opens that day, so it does not seem to vanish.
    fun revealDayOf(ms: Long) {
        val day = DayKeys.epochDay(ms, settings.dayStartHour)
        if (day != today && day !in openDays) openDays = openDays + day
    }
    var forgottenOpen by remember { mutableStateOf(false) }
    var forgottenTypeId by remember { mutableStateOf<Long?>(null) }
    var editEntry by remember { mutableStateOf<LogEntry?>(null) }
    var deleteEntry by remember { mutableStateOf<LogEntry?>(null) }
    var addDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            TodayCard(
                settings = settings, count = count, mg = mg, absorbedMg = absorbedToday, limit = limit,
                nicotineMg = Pharmacokinetics.levelsAt(clock, doses, settings.pk).nicotineMg,
                lastOutMs = lastOutMs, pouchInNow = pouchInNow, nowMs = clock,
                money = spentToday?.let { Fmt.money(it, Money.symbol(settings, context)) },
                plan = if (settings.intervalMode == IntervalMode.OFF) null else PlanInfo(
                    settings.intervalMode, planLevel, nextOnPlan?.atMs, byBreak = nextOnPlan?.byBreak == true,
                    noneFit = Limits.noneFit(settings, limit, count, mg, active.map { it.strengthMg }),
                ),
            )
        }

        items(activeEntries, key = { "active-" + it.id }) { e ->
            ActivePouchCard(
                entry = e,
                name = typesById[e.pouchTypeId]?.name ?: "?",
                colorIndex = typesById[e.pouchTypeId]?.colorIndex ?: 0,
                nowMs = clock,
                autoMs = PouchTiming.autoMs(e, settings),
                absorbedMg = PouchTiming.absorbedMg(e, settings, clock),
                onRemove = { vm.finishPouch(e) },
                marks = feltMarks[e.id].orEmpty(),
                // Tapping the latest answer again takes it back, for a wrong tap.
                onFelt = { f -> vm.tapFelt(e, f, shown = Felt.of(feltMarks[e.id]?.lastOrNull()?.level)) },
            )
        }

        if (active.isEmpty()) {
            item {
                SoftCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                    Text(stringResource(R.string.no_types_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.no_types_body, settings.pk.absorptionMinutes), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = { addDialog = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.add_pouch_type))
                    }
                }
            }
        } else {
            item {
                Column {
                    SectionTitle(stringResource(R.string.your_pouches), style = MaterialTheme.typography.titleMedium) {
                        TextButton(onClick = onEditPouches) { Text(stringResource(R.string.edit_short)) }
                        TextButton(onClick = { addDialog = true }) { Text(stringResource(R.string.add_pouch_type)) }
                    }
                    Text(stringResource(R.string.forgotten_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(active, key = { "type-${it.id}" }) { type ->
                val fits = Limits.remainingPouches(settings, limit, count, mg, type.strengthMg)
                PouchTypeRow(
                    type = type,
                    price = type.pricePerPouch()?.let { Fmt.money(it, Money.symbol(settings, context)) },
                    fits = fits,
                    onLog = { vm.logPouch(type, System.currentTimeMillis()) },
                    onLogAtTime = { forgottenTypeId = type.id; forgottenOpen = true },
                )
            }
        }

        item {
            SectionTitle(
                stringResource(R.string.recent_log),
                modifier = Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.titleMedium,
            ) {
                if (active.isNotEmpty()) {
                    TextButton(onClick = {
                        // The kind logged last is the likeliest to have been forgotten.
                        forgottenTypeId = entries.lastOrNull { e -> active.any { it.id == e.pouchTypeId } }?.pouchTypeId
                        forgottenOpen = true
                    }) { Text(stringResource(R.string.add_forgotten)) }
                }
            }
        }
        if (logDays.isEmpty()) {
            item { Text(stringResource(R.string.empty_log), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        for (d in logDays) {
            val open = d.day == today || d.day in openDays
            if (d.day != today) {
                item(key = "logday-${d.day}") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = stringResource(if (open) R.string.hide else R.string.show)) {
                                openDays = if (open) openDays - d.day else openDays + d.day
                            }
                            .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (d.day == today - 1) stringResource(R.string.log_yesterday) else Fmt.dateWithWeekday(d.day),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (open) items(d.entries, key = { "entry-${it.id}" }) { e ->
                val isActive = PouchTiming.isActive(e, settings, clock)
                LogRow(
                    entry = e,
                    name = typesById[e.pouchTypeId]?.name ?: "?",
                    colorIndex = typesById[e.pouchTypeId]?.colorIndex ?: 0,
                    durationLabel = if (isActive) stringResource(R.string.in_mouth)
                                    else stringResource(R.string.duration_m, (PouchTiming.effectiveDurationMs(e, settings) / 60_000L).toInt()),
                    absorbedLabel = stringResource(R.string.absorbed_short, Fmt.oneDecimal(PouchTiming.absorbedMg(e, settings, clock))),
                    over = e.id in d.overIds,
                    early = e.id in d.earlyIds,
                    marks = feltMarks[e.id].orEmpty(),
                    onEdit = { editEntry = e },
                    onDelete = { deleteEntry = e },
                )
            }
        }
    }

    if (forgottenOpen) {
        ForgottenPouchDialog(
            types = active,
            initialTypeId = forgottenTypeId,
            pouchMinutes = PouchTiming.newPouchMinutes(settings),
            onDismiss = { forgottenOpen = false },
            onSave = { type, start, duration, marks ->
                vm.logForgottenPouch(type, start, duration, marks)
                revealDayOf(start)
                forgottenOpen = false
            },
        )
    }

    editEntry?.let { e ->
        val type = typesById[e.pouchTypeId]
        val stillIn = remember(e.id) { PouchTiming.isActive(e, settings, System.currentTimeMillis()) }
        EntryDialog(
            title = "${type?.name ?: "?"} · ${stringResource(R.string.mg_value, Fmt.mg(e.strengthMg))}",
            color = pouchColor(type?.colorIndex ?: 0),
            startMs = e.timestamp,
            durationMs = if (stillIn) null else PouchTiming.effectiveDurationMs(e, settings),
            pouchMinutes = PouchTiming.pouchMinutes(e, settings),
            marks = feltMarks[e.id].orEmpty(),
            onDismiss = { editEntry = null },
            onSave = { start, duration, marks ->
                vm.editEntry(e, start, duration, marks)
                revealDayOf(start)
                editEntry = null
            },
        )
    }

    deleteEntry?.let { e ->
        ConfirmDialog(
            title = stringResource(R.string.delete_entry_q),
            text = null,
            confirmLabel = stringResource(R.string.delete),
            onDismiss = { deleteEntry = null },
            onConfirm = { vm.deleteEntry(e); deleteEntry = null },
            destructive = true,
        )
    }

    if (addDialog) {
        PouchTypeDialog(
            initial = null,
            onDismiss = { addDialog = false },
            currency = Money.symbol(settings, context),
            onSave = { vm.addType(it); addDialog = false },
            types = types,
            onRestore = { vm.restoreType(it); addDialog = false },
        )
    }
}

@Composable
private fun TodayCard(
    settings: Settings,
    count: Int,
    mg: Double,
    absorbedMg: Double,
    nicotineMg: Double,
    limit: Int,
    lastOutMs: Long?,
    pouchInNow: Boolean,
    nowMs: Long,
    money: String?,
    plan: PlanInfo?,
) {
    val mode = settings.limitMode
    val stat = DayStat(0, count, mg, limit, mode, hasData = true)
    val over = !stat.withinLimit
    val ratio = stat.ratio
    val level = GardenLevel.of(stat)

    val left = Limits.left(mode, limit, count, mg)
    val leftAmount = when (mode) {
        LimitMode.COUNT -> abs(left).toInt().let { pluralStringResource(R.plurals.count_pouches, it, it) }
        LimitMode.MG -> stringResource(R.string.mg_value, Fmt.mg(abs(left)))
    }
    val leftCaption = stringResource(
        when {
            left == 0.0 -> R.string.limit_reached_caption
            left > 0 -> R.string.left_today_caption
            else -> R.string.over_limit_caption
        },
    )
    val detail = when (mode) {
        LimitMode.COUNT -> pluralStringResource(R.plurals.used_of_limit_count, limit, count, limit, Fmt.mg(mg))
        LimitMode.MG -> pluralStringResource(R.plurals.used_of_limit_mg, count, Fmt.mg(mg), limit.toString(), count)
    }
    val container = if (over) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant
    val barColor = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val headlineColor = if (over) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface

    SoftCard(containerColor = container, padding = 16.dp) {
        val big = MaterialTheme.typography.headlineSmall
        val caption = MaterialTheme.typography.bodySmall
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(leftAmount, style = big, fontWeight = FontWeight.Bold, color = headlineColor, maxLines = 1)
                Text(leftCaption, style = caption, color = muted, maxLines = 1)
            }
            VerticalDivider(Modifier.padding(horizontal = 14.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.mg_value, Fmt.oneDecimal(nicotineMg)), style = big, fontWeight = FontWeight.Bold, color = AppColors.nicotine, maxLines = 1)
                Text(stringResource(R.string.nicotine_now), style = caption, color = muted, maxLines = 1)
            }
            Spacer(Modifier.width(12.dp))
            BigEmoji(level.emoji, size = 40)
        }
        Spacer(Modifier.height(8.dp))
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = muted)
        Text(
            stringResource(R.string.absorbed_today, Fmt.oneDecimal(absorbedMg)) + (money?.let { " · $it" } ?: ""),
            style = caption,
            color = muted,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                progress = { ratio.coerceIn(0.0, 1.0).toFloat() },
                modifier = Modifier.weight(1f).height(8.dp),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.surface,
                strokeCap = StrokeCap.Round,
                drawStopIndicator = {},
            )
            if (limit > 0) {
                Spacer(Modifier.width(10.dp))
                Text(Fmt.percent(ratio), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // While a pouch is in, its own card right below says so.
        if (!pouchInNow) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    lastOutMs == null -> stringResource(R.string.no_pouches_today)
                    nowMs - lastOutMs < 60_000L -> stringResource(R.string.last_pouch_just_now)
                    else -> stringResource(R.string.last_pouch_ago, durationText(nowMs - lastOutMs))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (plan != null) {
            Spacer(Modifier.height(10.dp))
            PlanRow(plan, nowMs)
        }
    }
}

/**
 * What the interval plan says now: its mode, its level (null while it is still learning), when the next is due and
 * whether the break after the last pouch sets that, and whether the day's limit leaves room for none of the pouches.
 */
private class PlanInfo(val mode: IntervalMode, val levelMg: Double?, val nextMs: Long?, val byBreak: Boolean, val noneFit: Boolean)

@Composable
private fun PlanRow(plan: PlanInfo, nowMs: Long) {
    val level = plan.levelMg
    val waiting = level != null && plan.nextMs != null && plan.nextMs > nowMs
    val lower = plan.mode == IntervalMode.LOWER
    val title = when {
        plan.noneFit -> stringResource(R.string.plan_next_tomorrow)
        level == null -> stringResource(R.string.plan_learning)
        waiting -> stringResource(R.string.plan_next_at, Fmt.time(plan.nextMs!!))
        else -> stringResource(R.string.plan_now)
    }
    val detail = when {
        plan.noneFit -> null
        level == null -> stringResource(R.string.plan_learning_hint)
        waiting && plan.byBreak -> stringResource(if (lower) R.string.plan_break_lower else R.string.plan_break_hold)
        waiting -> stringResource(
            if (lower) R.string.plan_wait_lower else R.string.plan_wait_hold,
            durationText((plan.nextMs!! - nowMs).coerceAtLeast(60_000L)), Fmt.oneDecimal(level),
        )
        else -> stringResource(if (lower) R.string.plan_kept_lower else R.string.plan_kept_hold, Fmt.oneDecimal(level))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.plan.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Schedule, contentDescription = null, tint = AppColors.plan)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ActivePouchCard(
    entry: LogEntry,
    name: String,
    colorIndex: Int,
    nowMs: Long,
    autoMs: Long,
    absorbedMg: Double,
    onRemove: () -> Unit,
    marks: List<FeltMark>,
    onFelt: (Felt) -> Unit,
) {
    val elapsed = (nowMs - entry.timestamp).coerceIn(0L, autoMs)
    val remaining = autoMs - elapsed
    SoftCard(containerColor = MaterialTheme.colorScheme.primaryContainer, padding = 16.dp) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDot(pouchColor(colorIndex))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.mg_value, Fmt.mg(entry.strengthMg)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Text(
                    stringResource(R.string.auto_remove_in, Fmt.mmss(remaining)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.absorbed_short, Fmt.oneDecimal(absorbedMg)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (elapsed.toFloat() / autoMs.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surface,
                    strokeCap = StrokeCap.Round,
                    drawStopIndicator = {},
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.mmss(elapsed), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onRemove,
                    modifier = Modifier.height(36.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(start = 10.dp, end = 14.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_widget_pull_out), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.remove_pouch), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        FeltChips(Felt.of(marks.lastOrNull()?.level), onFelt)
        if (marks.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(feltHistory(marks, entry.timestamp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PouchTypeRow(type: PouchType, price: String?, fits: Int, onLog: () -> Unit, onLogAtTime: () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            ColorDot(pouchColor(type.colorIndex))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // A long name keeps its line and the strength goes below it.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        type.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text(
                        stringResource(R.string.mg_value, Fmt.mg(type.strengthMg)) + (price?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                Text(
                    text = if (fits > 0) pluralStringResource(R.plurals.fits_today, fits, fits) else stringResource(R.string.none_fit_today),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (fits > 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .combinedClickable(onClick = onLog, onLongClick = onLogAtTime, onLongClickLabel = stringResource(R.string.forgotten_title)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.log_one), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun LogRow(
    entry: LogEntry,
    name: String,
    colorIndex: Int,
    durationLabel: String,
    absorbedLabel: String,
    over: Boolean,
    early: Boolean,
    marks: List<FeltMark>,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val accent = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (over) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = stringResource(R.string.edit_entry), onClick = onEdit)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(Fmt.time(entry.timestamp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = accent, modifier = Modifier.widthIn(min = 52.dp))
        Spacer(Modifier.width(8.dp))
        ColorDot(pouchColor(colorIndex), size = 10)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            // The name keeps its line; the tags go below it when they do not fit beside it.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val center = Modifier.align(Alignment.CenterVertically)
                Text(name, style = MaterialTheme.typography.bodyLarge, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = center)
                if (early) Tag(stringResource(R.string.early_marker), AppColors.plan.copy(alpha = 0.3f), center)
                if (marks.isNotEmpty()) Tag(feltChain(marks), MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), center)
            }
            Text(
                "${stringResource(R.string.mg_value, Fmt.mg(entry.strengthMg))} · $durationLabel · $absorbedLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (over) {
            Icon(Icons.Filled.Warning, contentDescription = stringResource(R.string.over_limit_marker), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
        }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete)) }
    }
}
