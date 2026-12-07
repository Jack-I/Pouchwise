package app.pouchwise.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.pouchwise.R
import app.pouchwise.data.Felt
import app.pouchwise.data.FeltMark
import app.pouchwise.data.PouchType
import app.pouchwise.util.Fmt
import app.pouchwise.data.PouchEdit
import app.pouchwise.data.brandOrName
import app.pouchwise.data.release
import app.pouchwise.data.variant
import app.pouchwise.model.Brands
import app.pouchwise.model.DayKeys
import app.pouchwise.model.HiddenMatch
import app.pouchwise.model.PouchTiming
import app.pouchwise.model.PullOutLine
import app.pouchwise.model.Release
import app.pouchwise.ui.theme.PaletteOrder
import app.pouchwise.ui.theme.PouchPalette
import app.pouchwise.ui.theme.pouchColor
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Marker for "a brand that is not in the catalogue" in [BrandPicker]. */
const val OTHER_BRAND = ""

/** A typed number, or null for anything else, including "NaN" and "Infinity", which Kotlin would otherwise accept. */
fun parseDecimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/**
 * Brand chips from the catalogue plus "Other" with a free-text name, and a one-line note on how fast
 * the chosen brand releases nicotine. [selected] is a catalogue name or [OTHER_BRAND].
 */
@Composable
fun BrandPicker(
    selected: String,
    custom: String,
    onSelect: (String) -> Unit,
    onCustomChange: (String) -> Unit,
) {
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Brands.known.forEach { b ->
                FilterChip(selected = selected == b.name, onClick = { onSelect(b.name) }, label = { Text(b.name) })
            }
            FilterChip(
                selected = selected == OTHER_BRAND,
                onClick = { onSelect(OTHER_BRAND) },
                label = { Text(stringResource(R.string.brand_other)) },
            )
        }
        if (selected == OTHER_BRAND) {
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = custom,
                onValueChange = onCustomChange,
                label = { Text(stringResource(R.string.brand_custom)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(6.dp))
        val info = if (selected != OTHER_BRAND) {
            stringResource(R.string.brand_info_known, selected, Brands.percentBy20Min(Brands.kFor(selected)))
        } else {
            stringResource(R.string.brand_info_other, Brands.percentBy20Min(Brands.averageK))
        }
        Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The brand name a [BrandPicker] state resolves to, or blank when nothing usable is chosen. */
fun resolveBrand(selected: String, custom: String): String =
    if (selected != OTHER_BRAND) selected else custom.trim()

/** Slow, normal or fast release next to the brand's own rate, with a line on the chosen one. */
@Composable
fun ReleasePicker(selected: Release, onSelect: (Release) -> Unit) {
    val options = listOf(
        Release.SLOW to R.string.release_slow,
        Release.NORMAL to R.string.release_normal,
        Release.FAST to R.string.release_fast,
    )
    Column {
        Text(stringResource(R.string.release_title), style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(4.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (release, label) ->
                SegmentedButton(
                    selected = selected == release,
                    onClick = { onSelect(release) },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                    colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Color.Transparent),
                    icon = {},
                ) { FittingText(stringResource(label)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        val hint = when (selected) {
            Release.SLOW -> R.string.release_slow_hint
            Release.NORMAL -> R.string.release_normal_hint
            Release.FAST -> R.string.release_fast_hint
        }
        Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Above this labelled strength the dialog shows the tolerance warning. */
const val STRONG_POUCH_MG = 12.0

@Composable
fun PouchTypeDialog(
    initial: PouchType?,
    onDismiss: () -> Unit,
    currency: String,
    onSave: (PouchEdit) -> Unit,
    /** All pouches: adding one that is already hidden asks whether to restore it instead, when [onRestore] is given. */
    types: List<PouchType> = emptyList(),
    onRestore: ((PouchType) -> Unit)? = null,
) {
    val initialKnown = initial?.brand?.let { Brands.find(it)?.name }
    var brandSel by rememberSaveable { mutableStateOf(initialKnown ?: OTHER_BRAND) }
    var custom by rememberSaveable {
        mutableStateOf(if (initial == null || initialKnown != null) "" else initial.brandOrName())
    }
    var variant by rememberSaveable { mutableStateOf(initial?.variant() ?: "") }
    var strength by rememberSaveable { mutableStateOf(initial?.let { fmtInput(it.strengthMg) } ?: "") }
    var color by rememberSaveable { mutableIntStateOf(initial?.colorIndex ?: 0) }
    var release by rememberSaveable { mutableStateOf(initial?.release() ?: Release.NORMAL) }
    var price by rememberSaveable { mutableStateOf(initial?.pricePerCan?.let { fmtInput(it) } ?: "") }
    var perCan by rememberSaveable { mutableStateOf((initial?.pouchesPerCan ?: 20).toString()) }
    var hiddenMatch by remember { mutableStateOf<Pair<PouchEdit, PouchType>?>(null) }
    val mg = parseDecimal(strength)
    val brand = resolveBrand(brandSel, custom)
    val priceValue = parseDecimal(price)
    val perCanValue = perCan.trim().toIntOrNull()
    val priceOk = price.isBlank() || (priceValue != null && priceValue >= 0 && priceValue < 1e7)
    val perCanOk = perCanValue != null && perCanValue in 1..1000
    val mgOk = mg != null && mg > 0 && mg < 200
    val valid = brand.isNotBlank() && mgOk && priceOk && perCanOk

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.new_pouch else R.string.edit_pouch)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.brand), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                BrandPicker(
                    selected = brandSel,
                    custom = custom,
                    onSelect = { brandSel = it },
                    onCustomChange = { custom = it },
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = variant,
                    onValueChange = { variant = it },
                    label = { Text(stringResource(R.string.variant)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = strength,
                    onValueChange = { strength = it },
                    label = { Text(stringResource(R.string.pouch_strength)) },
                    singleLine = true,
                    isError = strength.isNotBlank() && !mgOk,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mg != null && mg > STRONG_POUCH_MG) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.strong_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(12.dp))
                ReleasePicker(release, onSelect = { release = it })
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = price,
                        onValueChange = { price = it },
                        label = { Text(stringResource(R.string.price_per_can)) },
                        suffix = { Text(currency) },
                        singleLine = true,
                        isError = !priceOk,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = perCan,
                        onValueChange = { perCan = it },
                        label = { Text(stringResource(R.string.pouches_per_can)) },
                        singleLine = true,
                        isError = !perCanOk,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (priceValue != null && perCanValue != null && perCanValue > 0) {
                    Text(
                        stringResource(R.string.price_per_pouch, Fmt.money(priceValue / perCanValue, currency)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.pouch_color), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                ColorGrid(selected = color, onSelect = { color = it })
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val edit = PouchEdit(brand, variant.trim(), mg ?: 0.0, color, release, priceValue.takeIf { price.isNotBlank() }, perCanValue ?: 20)
                    val match = if (initial == null && onRestore != null) HiddenMatch.find(edit, types) else null
                    if (match != null) hiddenMatch = edit to match else onSave(edit)
                },
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
    hiddenMatch?.let { (edit, match) ->
        AlertDialog(
            onDismissRequest = { hiddenMatch = null },
            title = { Text(stringResource(R.string.hidden_match_q, "${match.name} ${stringResource(R.string.mg_value, Fmt.mg(match.strengthMg))}")) },
            confirmButton = {
                TextButton(onClick = { hiddenMatch = null; onRestore?.invoke(match) }) { Text(stringResource(R.string.hidden_match_restore)) }
            },
            dismissButton = {
                TextButton(onClick = { hiddenMatch = null; onSave(edit) }) { Text(stringResource(R.string.hidden_match_add)) }
            },
        )
    }
}

/** The palette in its rainbow rows of seven; the circles shrink to fit a narrow dialog. */
@Composable
private fun ColorGrid(selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PaletteOrder.chunked(7).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { i ->
                    val color = PouchPalette[i]
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .widthIn(max = 40.dp)
                            .aspectRatio(1f)
                            .clip(CircleShape)
                            .background(color)
                            .then(
                                if (i == selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                else if (needsEdge(color, MaterialTheme.colorScheme.surfaceContainerHigh)) {
                                    Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                } else Modifier,
                            )
                            .clickable { onSelect(i) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (i == selected) Icon(Icons.Filled.Check, contentDescription = null, tint = contentColorOn(color))
                    }
                }
            }
        }
    }
}

private fun fmtInput(v: Double): String =
    if (v == Math.rint(v)) v.toLong().toString() else v.toString()

/** Hours and minutes on two drums that scroll round, in a dialog that fits narrow screens. */
@Composable
fun TimeDialog(
    title: String,
    initialMs: Long,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
) {
    val zdt = remember(initialMs) { Instant.ofEpochMilli(initialMs).atZone(ZoneId.systemDefault()) }
    var hour by rememberSaveable { mutableIntStateOf(zdt.hour) }
    var minute by rememberSaveable { mutableIntStateOf(zdt.minute) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
            modifier = Modifier.padding(16.dp),
        ) {
            Column(Modifier.widthIn(min = 280.dp).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Wheel(24, hour, stringResource(R.string.wheel_hours)) { hour = it }
                    Text(":", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 12.dp))
                    Wheel(60, minute, stringResource(R.string.wheel_minutes)) { minute = it }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { onConfirm(hour, minute) }) { Text(stringResource(R.string.ok)) }
                }
            }
        }
    }
}

private const val WHEEL_ROWS = 5
/** Rounds of numbers on a drum, enough that it never runs out either way. */
private const val WHEEL_ROUNDS = 400

/** A drum of the numbers 0 until [count] that scrolls round and settles on its middle row; [onValue] gets the number there. */
@Composable
private fun Wheel(count: Int, value: Int, label: String, onValue: (Int) -> Unit) {
    val rowHeight = 44.dp
    val first = remember { count * (WHEEL_ROUNDS / 2) + value - WHEEL_ROWS / 2 }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = first)
    val centre by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index ?: (first + WHEEL_ROWS / 2)
        }
    }
    val haptics = LocalHapticFeedback.current
    val currentOnValue by rememberUpdatedState(onValue)
    LaunchedEffect(state) {
        snapshotFlow { centre % count }.distinctUntilChanged().drop(1).collect {
            currentOnValue(it)
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    val scope = rememberCoroutineScope()
    val less = stringResource(R.string.stepper_less, label)
    val more = stringResource(R.string.stepper_more, label)
    Box(
        Modifier
            .width(72.dp)
            .height(rowHeight * WHEEL_ROWS)
            .semantics {
                contentDescription = label
                stateDescription = String.format(Locale.getDefault(), "%02d", value)
                customActions = listOf(
                    CustomAccessibilityAction(less) { scope.launch { state.animateScrollToItem(centre - 1 - WHEEL_ROWS / 2) }; true },
                    CustomAccessibilityAction(more) { scope.launch { state.animateScrollToItem(centre + 1 - WHEEL_ROWS / 2) }; true },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(rowHeight).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer))
        LazyColumn(
            state = state,
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize(),
        ) {
            items(count * WHEEL_ROUNDS) { i ->
                val distance = abs(i - centre)
                Box(Modifier.height(rowHeight).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        String.format(Locale.getDefault(), "%02d", i % count),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = if (distance == 0) FontWeight.Bold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (distance == 0) 1f else if (distance == 1) 0.55f else 0.25f),
                    )
                }
            }
        }
    }
}

/**
 * Corrects a logged pouch: when it went in, still in or how many minutes it stayed, and its felt answers. [durationMs]
 * is null when the pouch is still in; [onSave] gets the same shape back. [pouchMinutes] is the pouch's own time.
 */
@Composable
fun EntryDialog(
    title: String,
    color: Color,
    startMs: Long,
    durationMs: Long?,
    pouchMinutes: Int,
    marks: List<FeltMark>,
    onDismiss: () -> Unit,
    onSave: (startMs: Long, durationMs: Long?, marks: List<FeltMark>) -> Unit,
) {
    var start by rememberSaveable { mutableLongStateOf(startMs) }
    // Level, time and recalled flag of each answer; plain triples so they survive rotation.
    var answers by rememberSaveable { mutableStateOf(marks.map { Triple(it.level, it.atMs, it.recalled) }) }
    var stillIn by rememberSaveable { mutableStateOf(durationMs == null) }
    // A pouch still in offers its minutes so far, should it be set as pulled out.
    val initialMinutes = rememberSaveable { durationMs?.let { (it / 60_000L).toInt() } ?: PouchTiming.minutesIn(startMs, System.currentTimeMillis()) }
    var minutesText by rememberSaveable { mutableStateOf(initialMinutes.toString()) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    val minutes = minutesText.toIntOrNull()?.takeIf { it in 1..PouchTiming.MAX_POUCH_MINUTES }
    // Untouched minutes keep the exact time, seconds included.
    val newDurationMs = when {
        stillIn -> null
        durationMs != null && minutes == initialMinutes -> durationMs
        else -> minutes?.let { it * 60_000L }
    }
    val line = if (stillIn || newDurationMs != null) PouchTiming.pullOutLine(start, newDurationMs, pouchMinutes, System.currentTimeMillis()) else null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_entry)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDot(color, size = 10)
                    Spacer(Modifier.width(8.dp))
                    Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(16.dp))
                PouchTimesFields(
                    startMs = start,
                    onPickStart = { pickTime = true },
                    stillIn = stillIn,
                    onStillIn = { stillIn = it },
                    minutesText = minutesText,
                    minutesFallback = initialMinutes,
                    onMinutes = { minutesText = it },
                    line = line,
                )
                Spacer(Modifier.height(14.dp))
                FeltAnswers(answers, start, line?.pastOutMs) { answers = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = line != null && line !is PullOutLine.AfterNow,
                onClick = { onSave(start, newDurationMs, answers.toMarks()) },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )

    if (pickTime) {
        TimeDialog(
            title = stringResource(R.string.put_in_at),
            initialMs = start,
            onDismiss = { pickTime = false },
            onConfirm = { h, m ->
                start = DayKeys.nearestPastTimeMs(start, h, m, System.currentTimeMillis())
                pickTime = false
            },
        )
    }
}

/**
 * When a pouch went in, and still in or out after how many minutes, with the line on what that makes. Neither field
 * moves the other.
 */
@Composable
private fun PouchTimesFields(
    startMs: Long,
    onPickStart: () -> Unit,
    stillIn: Boolean,
    onStillIn: (Boolean) -> Unit,
    minutesText: String,
    minutesFallback: Int,
    onMinutes: (String) -> Unit,
    line: PullOutLine?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.put_in_at), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        FilledTonalButton(onClick = onPickStart) { Text(Fmt.time(startMs), style = MaterialTheme.typography.titleMedium) }
    }
    Spacer(Modifier.height(8.dp))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(true to R.string.choice_still_in, false to R.string.choice_pulled_out).forEachIndexed { i, (inMouth, label) ->
            SegmentedButton(
                selected = stillIn == inMouth,
                onClick = { onStillIn(inMouth) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Color.Transparent),
                icon = {},
            ) { FittingText(stringResource(label)) }
        }
    }
    if (!stillIn) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val inMouth = stringResource(R.string.in_the_mouth)
            Text(inMouth, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            MinutesStepper(minutesText, minutesFallback, inMouth, onMinutes)
        }
    }
    if (line != null) {
        Spacer(Modifier.height(6.dp))
        Text(
            when (line) {
                is PullOutLine.ComesOut -> stringResource(if (line.passed) R.string.counted_as_out_at else R.string.counts_as_out_at, Fmt.time(line.atMs))
                is PullOutLine.PulledOut -> stringResource(R.string.taken_out_at, Fmt.time(line.atMs))
                is PullOutLine.AfterNow -> stringResource(R.string.pulled_out_after_now, Fmt.time(line.atMs))
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (line is PullOutLine.AfterNow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * A pouch's felt answers (level, time, recalled flag): listed with a remove button, and chips that add one now. An answer
 * given long after [outAt] counts there, as recalled.
 */
@Composable
private fun FeltAnswers(answers: List<Triple<Int, Long, Boolean>>, startMs: Long, outAt: Long?, onChange: (List<Triple<Int, Long, Boolean>>) -> Unit) {
    fun countsAt(at: Long, recalled: Boolean): Long? = outAt?.let { PouchTiming.recalledAt(at, recalled, it) }
    Text(stringResource(R.string.felt_label), style = MaterialTheme.typography.bodyLarge)
    for (answer in answers.sortedBy { (_, at, recalled) -> countsAt(at, recalled) ?: at }) {
        val (level, at, recalled) = answer
        val felt = Felt.of(level) ?: continue
        val pulledOutAt = countsAt(at, recalled)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (pulledOutAt != null) stringResource(R.string.felt_mark_recalled_at, stringResource(feltLabel(felt)), feltMinutes(startMs, pulledOutAt))
                else stringResource(R.string.felt_mark_at, stringResource(feltLabel(felt)), feltMinutes(startMs, at)),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onChange(answers - answer) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.felt_remove), modifier = Modifier.size(18.dp))
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        stringResource(if (countsAt(System.currentTimeMillis(), false) != null) R.string.felt_add_recalled else R.string.felt_add_now),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(2.dp))
    FeltChips(null, { f -> onChange(answers + Triple(f.level, System.currentTimeMillis(), false)) }, adds = true)
}

private fun List<Triple<Int, Long, Boolean>>.toMarks(): List<FeltMark> =
    map { (level, at, recalled) -> FeltMark(entryId = 0, level = level, atMs = at, recalled = recalled) }

/** Minutes in the mouth as − field +; the field turns red while it holds no valid number. */
@Composable
private fun MinutesStepper(text: String, fallback: Int, label: String, onChange: (String) -> Unit) {
    val minutes = text.toIntOrNull()?.takeIf { it in 1..PouchTiming.MAX_POUCH_MINUTES }
    val shown = (text.toIntOrNull() ?: fallback).coerceIn(1, PouchTiming.MAX_POUCH_MINUTES)
    FilledTonalIconButton(onClick = { onChange((shown - 1).coerceAtLeast(1).toString()) }) {
        Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.stepper_less, label))
    }
    val frame = if (minutes == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    BasicTextField(
        value = text,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(2)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = if (minutes == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier
            .semantics { contentDescription = label }
            .padding(horizontal = 6.dp)
            .width(44.dp)
            .border(1.dp, frame, RoundedCornerShape(8.dp))
            .padding(vertical = 8.dp),
    )
    Text(stringResource(R.string.unit_min), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(4.dp))
    FilledTonalIconButton(onClick = { onChange((shown + 1).coerceAtMost(PouchTiming.MAX_POUCH_MINUTES).toString()) }) {
        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.stepper_more, label))
    }
}

/**
 * A pouch logged afterwards: which one, when it went in, and still in or how long it stayed. [pouchMinutes] is the pouch
 * time of the settings: the minutes it opens with, and when one still in counts as out.
 */
@Composable
fun ForgottenPouchDialog(
    types: List<PouchType>,
    initialTypeId: Long?,
    pouchMinutes: Int,
    onDismiss: () -> Unit,
    onSave: (type: PouchType, startMs: Long, durationMs: Long?, marks: List<FeltMark>) -> Unit,
) {
    var typeId by rememberSaveable { mutableStateOf(initialTypeId ?: types.firstOrNull()?.id) }
    var answers by rememberSaveable { mutableStateOf(listOf<Triple<Int, Long, Boolean>>()) }
    // By default it came out just now after the usual time.
    var start by rememberSaveable { mutableLongStateOf(Math.floorDiv(System.currentTimeMillis(), 60_000L) * 60_000L - pouchMinutes * 60_000L) }
    var stillIn by rememberSaveable { mutableStateOf(false) }
    var minutesText by rememberSaveable { mutableStateOf(pouchMinutes.toString()) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    val minutes = minutesText.toIntOrNull()?.takeIf { it in 1..PouchTiming.MAX_POUCH_MINUTES }
    val durationMs = if (stillIn) null else minutes?.let { it * 60_000L }
    val line = if (stillIn || durationMs != null) PouchTiming.pullOutLine(start, durationMs, pouchMinutes, System.currentTimeMillis()) else null
    val type = types.firstOrNull { it.id == typeId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.forgotten_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    types.forEach { t ->
                        FilterChip(
                            selected = t.id == typeId,
                            onClick = { typeId = t.id },
                            label = { Text(t.name, maxLines = 1) },
                            leadingIcon = { ColorDot(pouchColor(t.colorIndex), size = 10) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                PouchTimesFields(
                    startMs = start,
                    onPickStart = { pickTime = true },
                    stillIn = stillIn,
                    onStillIn = { stillIn = it },
                    minutesText = minutesText,
                    minutesFallback = pouchMinutes,
                    onMinutes = { minutesText = it },
                    line = line,
                )
                Spacer(Modifier.height(14.dp))
                FeltAnswers(answers, start, line?.pastOutMs) { answers = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = type != null && line != null && line !is PullOutLine.AfterNow,
                onClick = { if (type != null) onSave(type, start, durationMs, answers.toMarks()) },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )

    if (pickTime) {
        TimeDialog(
            title = stringResource(R.string.put_in_at),
            initialMs = start,
            onDismiss = { pickTime = false },
            onConfirm = { h, m ->
                val now = System.currentTimeMillis()
                start = DayKeys.pastTimeMs(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate(), h, m, now)
                pickTime = false
            },
        )
    }
}

/** A whole number typed in, 0 or more. */
@Composable
fun NumberDialog(
    title: String,
    initial: Int,
    suffix: String,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial.toString()) }
    val value = text.trim().toIntOrNull()?.takeIf { it >= 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                suffix = { Text(suffix) },
                isError = text.isNotBlank() && value == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = value != null, onClick = { value?.let(onConfirm) }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String?,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = if (text != null) ({ Text(text) }) else null,
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (destructive) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                         else ButtonDefaults.textButtonColors(),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun DateDialog(
    initialEpochDay: Long,
    onDismiss: () -> Unit,
    onConfirm: (epochDay: Long) -> Unit,
) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initialEpochDay * 86_400_000L)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val ms = state.selectedDateMillis
                if (ms != null) onConfirm(Math.floorDiv(ms, 86_400_000L))
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(state = state)
    }
}
