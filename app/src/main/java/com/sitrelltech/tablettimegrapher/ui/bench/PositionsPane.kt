// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sitrelltech.tablettimegrapher.BenchViewModel
import com.sitrelltech.tablettimegrapher.core.Checked
import com.sitrelltech.tablettimegrapher.core.ComparisonDoc
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.PositionLineDoc
import com.sitrelltech.tablettimegrapher.core.PositionRowDoc
import com.sitrelltech.tablettimegrapher.core.PositionsDoc
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.SummaryRow
import com.sitrelltech.tablettimegrapher.core.TestBanner
import com.sitrelltech.tablettimegrapher.core.Timed
import com.sitrelltech.tablettimegrapher.settings.Pane
import com.sitrelltech.tablettimegrapher.ui.settings.TypedValueSheet
import com.sitrelltech.tablettimegrapher.ui.theme.Dimens
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Palette
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import com.sitrelltech.tablettimegrapher.ui.widgets.IconButton
import com.sitrelltech.tablettimegrapher.ui.widgets.Icons
import com.sitrelltech.tablettimegrapher.ui.widgets.MenuField
import com.sitrelltech.tablettimegrapher.ui.widgets.MenuItem
import com.sitrelltech.tablettimegrapher.ui.widgets.Popover
import com.sitrelltech.tablettimegrapher.ui.widgets.PopupMenu
import com.sitrelltech.tablettimegrapher.ui.widgets.Segmented
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolRow
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolSeparator
import com.sitrelltech.tablettimegrapher.ui.widgets.Txt
import com.sitrelltech.tablettimegrapher.ui.widgets.WordButton

/** The table's columns: the position's name, then each figure's. */
private val LabelWidth = 196.dp
private val DurationWidth = 96.dp
private val FigureWidth = 124.dp
private val FromWidth = 124.dp
private val RowHeight = 34.dp

/**
 * What the Settle and Each Position fields say: while a test runs, what it settles and measures for,
 * which it holds whatever the settings say now (to a test, a Settle of None is 5 s); else the
 * settings, [settle] and [measure], which the next test takes (DECISIONS 62).
 */
internal fun testTimesShown(running: Boolean, doc: PositionsDoc?, settle: String, measure: String): Pair<String, String> =
    if (running) Pair(doc?.settleText ?: settle, doc?.measureText ?: measure) else Pair(settle, measure)

/**
 * The Positions Test pane: Settle and Each Position, the step panel while a
 * test runs, and the table core fills in, with core's position lines beside
 * it. A take with no test shows the table of the positions marked on the
 * Position card. Every figure and sentence here is core's.
 */
@Composable
fun PositionsPane(
    vm: BenchViewModel,
    snapshot: Snapshot?,
    phase: Phase,
    doc: PositionsDoc?,
    onStartTest: () -> Unit,
) {
    val p = LocalPalette.current
    val choices = vm.core.positionsTest
    val running = snapshot?.test?.running == true && phase == Phase.Listening
    val busy = phase == Phase.Listening || phase == Phase.Starting || phase == Phase.Stopping
    var menu by remember { mutableStateOf<String?>(null) }
    var typing by remember { mutableStateOf<String?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    // Copy and Share make core's report off the main thread: on a long take it takes a while.
    val scope = rememberCoroutineScope()
    var making by remember { mutableStateOf(false) }
    fun report(format: String, then: (String?) -> Unit) {
        if (making) return
        making = true
        scope.launch {
            val text = withContext(Dispatchers.IO) { vm.positionsReport(format) }
            making = false
            then(text)
        }
    }
    val after by vm.testAfter.collectAsStateWithLifecycle()
    val fullWinds by vm.fullWinds.collectAsStateWithLifecycle()
    val compareWith by vm.compareWith.collectAsStateWithLifecycle()
    // The full-wind tests to set one against, read again as the pane shows, as a take stops and as
    // the takes change: read once, one deleted stayed picked and one that came into its 12 to 36
    // hours was never offered (DECISIONS 100).
    val takes by vm.takes.collectAsStateWithLifecycle()
    LaunchedEffect(after, phase, takes) {
        if (after) vm.refreshFullWinds()
    }
    val under = below(Dimens.control + 4.dp)
    val context = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        ToolRow(Modifier.fillMaxWidth().height(Dimens.topRow).padding(horizontal = Dimens.gap12)) {
            Txt(Pane.PositionsTest.title, Type.caption(), color = p.text, modifier = Modifier.padding(end = 8.dp))
            // The controls scroll sideways where they do not fit, in portrait; the "?" keeps its place
            // at the end (DECISIONS 101).
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Dimens.gap8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolSeparator()
                val (settleShown, measureShown) =
                    testTimesShown(running, doc, Native.durationText(vm.settleS), Native.durationText(vm.testMeasureS))
                Txt("Settle", Type.small())
                Box {
                    MenuField(settleShown, { menu = "settle" }, Modifier.width(108.dp), enabled = !running)
                    if (menu == "settle") {
                        TimeMenu(choices.settles, vm.settleS, { menu = null }, under, { typing = "settle" }, vm::setSettle)
                    }
                }
                Txt("Each Position", Type.small())
                Box {
                    MenuField(measureShown, { menu = "measure" }, Modifier.width(108.dp), enabled = !running)
                    if (menu == "measure") {
                        TimeMenu(choices.measures, vm.testMeasureS, { menu = null }, under, { typing = "measure" }, vm::setTestMeasure)
                    }
                }
                ToolSeparator()
                if (!running) {
                    Box {
                        WordButton(
                            "Start Test",
                            {
                                when {
                                    busy -> said = "start"
                                    vm.startTestRefused() != null -> said = "refused"
                                    else -> onStartTest()
                                }
                            },
                            icon = Icons.play,
                            enabled = phase != Phase.Starting && phase != Phase.Stopping,
                        )
                        if (said == "refused") {
                            Popover("24 Hours After", listOf(vm.startTestRefused().orEmpty()), { said = null }, under)
                        }
                        if (said == "start") {
                            Popover(
                                "Start Test",
                                listOf("A test starts a new take. Stop the take on the bench first, then press Start Test."),
                                { said = null },
                                under,
                            )
                        }
                    }
                    ToolSeparator()
                }
                Box {
                    IconButton(
                        Icons.copy,
                        "Copy: the table, to paste into a spreadsheet",
                        {
                            report("tsv") { text ->
                                if (text != null) {
                                    context.getSystemService(ClipboardManager::class.java)
                                        ?.setPrimaryClip(ClipData.newPlainText("Positions Test", text))
                                }
                                said = if (text != null) "copied" else "nothing"
                            }
                        },
                        enabled = doc?.canReport == true && !making,
                    )
                    when (said) {
                        "copied" -> Popover("Copy", listOf("The table is on the clipboard."), { said = null }, under)
                        "nothing" -> Popover("Copy", listOf("There are no positions read yet."), { said = null }, under)
                    }
                }
                IconButton(
                    Icons.export,
                    "Share: the table as a text report",
                    {
                        report("text") { text ->
                            if (text != null) {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                                context.startActivity(Intent.createChooser(send, "Positions Test"))
                            }
                        }
                    },
                    enabled = doc?.canReport == true && !making,
                )
            }
            CardHelp(Pane.PositionsTest.title, Help.positions(doc?.info.orEmpty()))
        }

        if (!running) {
            // When the test is run: just after a full wind, or 24 hours after it, set against that test.
            // It scrolls sideways where it does not fit, in portrait (DECISIONS 101).
            ToolRow(
                Modifier.fillMaxWidth().height(Dimens.topRow).horizontalScroll(rememberScrollState())
                    .padding(horizontal = Dimens.gap12),
            ) {
                Txt("Wind", Type.small(), modifier = Modifier.padding(start = 4.dp))
                Segmented(
                    options = listOf(false to "Full Wind", true to "24 Hours After"),
                    selected = after,
                    onSelect = vm::setTestAfter,
                )
                if (after) {
                    ToolSeparator()
                    Txt("Compare With", Type.small())
                    Box {
                        MenuField(
                            compareWith?.text ?: "No Test Kept",
                            { if (fullWinds.tests.isNotEmpty()) menu = "compare" else said = "refused" },
                            Modifier.width(380.dp),
                        )
                        if (menu == "compare") {
                            PopupMenu(
                                items = fullWinds.tests.map { MenuItem(it.dir, it.text, it.line.takeIf { l -> l != it.text.substringBefore(" ·") }) },
                                current = compareWith?.dir,
                                onPick = { dir -> vm.setCompareWith(fullWinds.tests.firstOrNull { it.dir == dir }) },
                                onDismiss = { menu = null },
                                offset = under,
                                minWidth = 380.dp,
                            )
                        }
                    }
                    Txt(
                        if (compareWith != null) {
                            "The watch neither wound nor worn since."
                        } else {
                            fullWinds.none
                        },
                        Type.small(),
                        color = p.textSecondary,
                    )
                }
            }
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val banner = doc?.banner
            if (banner != null && phase == Phase.Listening) Banner(banner, vm::testAction)
            if (doc == null || doc.kind == "none") {
                Txt(
                    if (phase == Phase.Listening || snapshot != null) {
                        "This take has one position. Start Test leads the watch through the six, or mark each " +
                            "position on the Position card as you turn the watch: the table fills in from the second."
                    } else if (after) {
                        "Put the watch dial up without winding it, then press Start Test. The same six positions " +
                            "are measured again and set against the full-wind test picked above."
                    } else {
                        choices.newTestHint
                    },
                    Type.secondary(),
                    modifier = Modifier.padding(top = 6.dp),
                )
                return@Column
            }
            doc.note?.let { Txt(it, Type.body()) }
            TableAndLines(doc)
            // In a 24 hour half: the full-wind test's own table, then the two side by side.
            doc.earlier?.let { earlier ->
                Column(Modifier.horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        earlier.heading?.let { Txt(it, Type.bodyStrong(), modifier = Modifier.padding(top = 6.dp)) }
                        earlier.line?.let { Txt(it, Type.small(), color = p.textSecondary, modifier = Modifier.padding(top = 6.dp)) }
                    }
                    earlier.dimKey?.let { Txt(it, Type.small(), color = p.textSecondary) }
                    Table(earlier)
                    for (fact in earlier.facts) Txt(fact, Type.body())
                    for (note in earlier.notes) Txt(note, Type.body())
                }
            }
            doc.comparison?.let { Comparison(it) }
            doc.footer?.let { Txt(it, Type.small(), color = p.textTertiary) }
        }
    }

    typing?.let { which ->
        val settle = which == "settle"
        val range = if (settle) choices.settleRange else choices.measureRange
        val (lo, hi) = (range.getOrNull(0) ?: 5.0) to (range.getOrNull(1) ?: 3600.0)
        TypedValueSheet(
            title = if (settle) "Settle" else "Each Position",
            caption = if (settle) choices.settleHint else choices.measureHint,
            unit = "s",
            initial = "",
            check = { typed ->
                val v = typed.toDoubleOrNull()
                if (v != null && v in lo..hi) {
                    Checked(ok = true, words = Native.durationText(v), value = v)
                } else {
                    Checked(ok = false, why = "From ${lo.toInt()} to ${hi.toInt()} seconds.")
                }
            },
            onSave = { checked -> checked.value?.let { if (settle) vm.setSettle(it) else vm.setTestMeasure(it) } },
            onDismiss = { typing = null },
        )
    }
}

/** The full-wind test and the 24 hour half side by side: each position's figures in both, and the change. */
@Composable
private fun Comparison(c: ComparisonDoc) {
    val p = LocalPalette.current
    val wide = 150.dp
    Column(Modifier.horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Txt(c.heading, Type.bodyStrong(), modifier = Modifier.padding(top = 6.dp))
        Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(
                "Position",
                Type.small().copy(fontWeight = FontWeight.SemiBold),
                color = p.textSecondary,
                modifier = Modifier.width(LabelWidth).padding(start = 8.dp),
            )
            for (column in c.columns) Head(column.name, column.unit, wide)
        }
        c.rows.forEachIndexed { i, row ->
            Row(
                Modifier
                    .width(LabelWidth + wide * c.columns.size)
                    .height(RowHeight)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (i % 2 == 0) p.control.copy(alpha = 0.55f) else Color.Transparent),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(row.label, Type.body(), modifier = Modifier.width(LabelWidth).padding(start = 8.dp), maxLines = 1, softWrap = false)
                row.cells.forEachIndexed { k, cell ->
                    Cell(cell, wide, strong = c.columns.getOrNull(k)?.strong == true)
                }
            }
        }
        Txt(c.line, Type.body())
        c.note?.let { Txt(it, Type.body(), color = p.textSecondary) }
    }
}

/** The times a field offers, then Other… for one typed. */
@Composable
private fun TimeMenu(
    offered: List<Timed>,
    current: Double,
    onDismiss: () -> Unit,
    offset: androidx.compose.ui.unit.IntOffset,
    onOther: () -> Unit,
    onPick: (Double) -> Unit,
) {
    val items = offered.map { MenuItem(it.s, it.text) } + MenuItem(Double.NaN, "Other…", separated = true)
    PopupMenu(
        items = items,
        current = current,
        onPick = { picked -> if (picked.isNaN()) onOther() else onPick(picked) },
        onDismiss = onDismiss,
        offset = offset,
        minWidth = 150.dp,
    )
}

/**
 * The step panel while the test runs: the watch as it should be seen, the
 * position, what happens next, how far along it is, and the step's buttons.
 */
@Composable
internal fun Banner(banner: TestBanner, onAction: (String) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dimens.cardRadius))
            .background(p.accent.copy(alpha = if (p.dark) 0.18f else 0.14f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        banner.position?.let {
            PositionGlyph(it.pose, p.text, size = 52.dp)
            Spacer(Modifier.width(10.dp))
        }
        // Narrow, in portrait, the buttons take a line of their own under the title: beside it they
        // left the title no room (DECISIONS 101).
        BoxWithConstraints(Modifier.weight(1f)) {
            val narrow = maxWidth < BannerOneLine
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(banner.title, Type.heading(), modifier = Modifier.weight(1f), maxLines = 1)
                    // Each step's chip: done, now, to come.
                    for (chip in banner.chips) {
                        val (fill, ink) = when (chip.state) {
                            "done" -> p.positions.copy(alpha = if (p.dark) 0.30f else 0.35f) to p.text
                            "now" -> p.accent to p.onAccent
                            else -> p.control to p.textTertiary
                        }
                        Box(
                            Modifier.clip(RoundedCornerShape(6.dp)).background(fill).padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Txt(chip.short ?: chip.code, Type.small().copy(fontWeight = FontWeight.SemiBold), color = ink)
                        }
                    }
                    if (!narrow) {
                        Spacer(Modifier.width(4.dp))
                        banner.first?.let { b -> WordButton(b.label, { onAction(b.action) }, primary = b.primary) }
                        banner.restart?.let { b -> WordButton(b.label, { onAction(b.action) }) }
                    }
                }
                if (narrow && (banner.first != null || banner.restart != null)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        banner.first?.let { b -> WordButton(b.label, { onAction(b.action) }, primary = b.primary) }
                        banner.restart?.let { b -> WordButton(b.label, { onAction(b.action) }) }
                    }
                }
                Txt(banner.detail, Type.secondary(), color = p.text)
                Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                    val r = CornerRadius(size.height / 2)
                    drawRoundRect(p.control, cornerRadius = r)
                    val w = size.width * banner.progress.toFloat().coerceIn(0f, 1f)
                    if (w > 0f) drawRoundRect(p.accent, Offset.Zero, Size(w, size.height), r)
                }
            }
        }
    }
}

/** The width under which the step banner's buttons take a line of their own. */
private val BannerOneLine = 700.dp

@Composable
private fun RowScope.Cell(
    text: String,
    width: Dp,
    color: Color = LocalPalette.current.text,
    strong: Boolean = false,
) {
    Txt(
        text,
        if (strong) Type.bodyStrong() else Type.body(),
        modifier = Modifier.width(width).padding(end = 10.dp),
        color = color,
        maxLines = 1,
        softWrap = false,
        align = TextAlign.End,
    )
}

@Composable
private fun RowScope.Head(name: String, unit: String, width: Dp) {
    val p = LocalPalette.current
    Column(Modifier.width(width).padding(end = 10.dp), horizontalAlignment = Alignment.End) {
        Txt(name, Type.small().copy(fontWeight = FontWeight.SemiBold), color = p.textSecondary, maxLines = 1)
        Txt(unit, Type.small(), color = p.textTertiary, maxLines = 1)
    }
}

/** How wide a table is: its columns, whether or not a row fills them. */
private fun tableWidth(take: Boolean): Dp =
    LabelWidth + (if (take) DurationWidth else FromWidth) + FigureWidth * 3

@Composable
private fun TableRow(striped: Boolean, take: Boolean, content: @Composable RowScope.() -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .width(tableWidth(take))
            .height(RowHeight)
            .clip(RoundedCornerShape(4.dp))
            .background(if (striped) p.control.copy(alpha = 0.55f) else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The table: a row a position, then the Average and the Largest Difference once there are two. */
@Composable
private fun Table(doc: PositionsDoc) {
    val p = LocalPalette.current
    // A take's own table says how long each position was marked; a test's says each rate's difference from the average.
    val take = doc.hasDuration
    Column {
        Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(
                "Position",
                Type.small().copy(fontWeight = FontWeight.SemiBold),
                color = p.textSecondary,
                modifier = Modifier.width(LabelWidth).padding(start = 8.dp),
            )
            if (take) Head("Duration", "", DurationWidth)
            Head("Rate", "s/d", FigureWidth)
            if (!take) Head("From Average", "s/d", FromWidth)
            Head("Amplitude", "°", FigureWidth)
            Head("Beat Error", "ms", FigureWidth)
        }
        doc.rows.forEachIndexed { i, row -> PositionRow(row, take, striped = i % 2 == 0) }
        val n = doc.rows.size
        doc.average?.let { Summary(it, take, striped = n % 2 == 0, of = true) }
        doc.largest?.let { Summary(it, take, striped = n % 2 == 1, of = false) }
    }
}

@Composable
private fun PositionRow(row: PositionRowDoc, take: Boolean, striped: Boolean) {
    val p = LocalPalette.current
    val under = row.state == "live" || (row.state == "status" && !row.quiet)
    TableRow(striped, take) {
        Txt(
            row.label,
            if (under) Type.bodyStrong() else Type.body(),
            modifier = Modifier.width(LabelWidth).padding(start = 8.dp),
            color = if (row.state == "todo") p.textTertiary else p.text,
            maxLines = 1,
            softWrap = false,
        )
        if (take) Cell(row.duration.orEmpty(), DurationWidth, if (row.state == "todo") p.textTertiary else p.text)
        when (row.state) {
            "read" -> {
                // A take's figures are in each reading's colour, as its charts are; a test's in the text colour.
                Cell(row.rate.orEmpty(), FigureWidth, if (take) p.rate else p.text)
                if (!take) Cell(row.fromAverage.orEmpty(), FromWidth)
                Cell(row.amplitude.orEmpty(), FigureWidth, if (take) p.amplitude else p.text)
                Cell(
                    row.beatError.orEmpty(),
                    FigureWidth,
                    when {
                        row.beatErrorDimmed -> p.textSecondary
                        take -> p.ink(p.beatError)
                        else -> p.text
                    },
                )
            }
            // Being measured: its figures so far, in the colour of the words under way.
            "live" -> {
                Cell(row.rate.orEmpty(), FigureWidth, p.accent)
                if (!take) Cell("", FromWidth)
                Cell(row.amplitude.orEmpty(), FigureWidth, p.accent)
                Cell(row.beatError.orEmpty(), FigureWidth, p.accent)
            }
            "status" -> Cell(row.status.orEmpty(), FigureWidth, if (row.quiet) p.textSecondary else p.accent)
            else -> {}
        }
    }
}

@Composable
private fun Summary(row: SummaryRow, take: Boolean, striped: Boolean, of: Boolean) {
    val p = LocalPalette.current
    TableRow(striped, take) {
        Txt(row.label, Type.bodyStrong(), modifier = Modifier.width(LabelWidth).padding(start = 8.dp), maxLines = 1)
        if (take) Cell(if (of) row.of.orEmpty() else "", DurationWidth, p.textSecondary)
        Cell(row.rate, FigureWidth, strong = true)
        if (!take) Cell("", FromWidth)
        Cell(row.amplitude, FigureWidth, strong = true)
        Cell(row.beatError, FigureWidth, strong = true)
    }
}

private fun seriesColor(p: Palette, series: String): Color = when (series) {
    "rate" -> p.rate
    "amplitude" -> p.amplitude
    else -> p.ink(p.beatError)
}

/** The least a position's line is drawn at beside the table; with less, the lines go under it. */
private val LineLeast = 120.dp

/**
 * A table of positions with its lines beside it, or under it where there is not room beside, and its
 * facts and notes under both, wrapped to the pane. The lines had what the table left, and a note
 * laid out as one line in the table's scroll widened it: in portrait, or beside a long note, each
 * line had a dp or two and drew mirrored (DECISIONS 96).
 */
@Composable
internal fun TableAndLines(doc: PositionsDoc) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val lines = doc.lines.size
        BesideOrUnder(
            gap = Dimens.gap24,
            least = LineLeast * lines + Dimens.gap12 * (lines - 1).coerceAtLeast(0),
            first = {
                Column(Modifier.horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    doc.heading?.let { Txt(it, Type.bodyStrong(), modifier = Modifier.padding(top = 2.dp)) }
                    doc.dimKey?.let { Txt(it, Type.small(), color = p.textSecondary) }
                    Table(doc)
                }
            },
            second = {
                if (doc.lines.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(Dimens.gap12)) {
                        for (line in doc.lines) PositionLine(line, Modifier.weight(1f))
                    }
                }
            },
        )
        for (fact in doc.facts) Txt(fact, Type.body())
        for (note in doc.notes) Txt(note, Type.body())
    }
}

/**
 * [first] at its own width, and [second] beside it where at least [least] is left after [gap], or
 * under it, the whole width, where not.
 */
@Composable
private fun BesideOrUnder(gap: Dp, least: Dp, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    Layout(contents = listOf(first, second)) { (a, b), constraints ->
        val width = constraints.maxWidth
        val placedA = a.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val widthA = placedA.maxOfOrNull { it.width } ?: 0
        val heightA = placedA.maxOfOrNull { it.height } ?: 0
        val room = width - widthA - gap.roundToPx()
        val beside = room >= least.roundToPx()
        val forB = Constraints(maxWidth = if (beside) room.coerceAtLeast(0) else width)
        val placedB = b.map { it.measure(forB) }
        val heightB = placedB.maxOfOrNull { it.height } ?: 0
        val height = if (beside) maxOf(heightA, heightB) else heightA + heightB
        layout(width, height) {
            placedA.forEach { it.place(0, 0) }
            placedB.forEach { if (beside) it.place(widthA + gap.roundToPx(), 0) else it.place(0, heightA) }
        }
    }
}

/**
 * One measure's position line, as core lays it out: a lane a position, the
 * horizontal ones above the vertical, a dot at each figure with its ± bar
 * through it, and a dashed line at each average.
 */
@Composable
private fun PositionLine(line: PositionLineDoc, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    // Its title, its axis's numbers, its averages and its lanes' names are measured at each drawing:
    // enough are kept to measure each once, where the eight kept by default were each measured again
    // (DECISIONS 178).
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val small = Type.small()
    val axis = line.axis ?: return
    if (axis.size < 3 || axis[1] <= axis[0]) return
    val lanes = line.lanes
    val split = lanes.indexOfFirst { it.group == "vertical" }.let { if (it <= 0) -1 else it }
    val laneH = 24.dp
    val gapH = 8.dp
    // A 24 hour half's key takes a line of its own under the title.
    val keyed = line.key != null
    val head = if (keyed) 62.dp else 44.dp
    val height = head + laneH * lanes.size + (if (split > 0) gapH else 0.dp) + 22.dp
    val color = seriesColor(p, line.series)
    // Named for its title, as it is read aloud, and drawn inside its own bounds.
    Canvas(modifier.height(height).clipToBounds().semantics { contentDescription = line.title }) {
        val left = 34.dp.toPx()
        val right = size.width - 8.dp.toPx()
        // With no room for its plot, nothing: it drew mirrored, over its neighbours (DECISIONS 96).
        if (right - left < 1.dp.toPx()) return@Canvas
        val top = head.toPx()
        val (lo, hi, step) = Triple(axis[0], axis[1], axis[2])
        fun x(v: Double) = left + ((v - lo) / (hi - lo)).toFloat() * (right - left)
        fun y(i: Int) = top + laneH.toPx() * (i + 0.5f) + (if (split in 1..i) gapH.toPx() else 0f)
        val bottom = y(lanes.size - 1) + laneH.toPx() / 2

        // The title, with its unit, in the measure's colour.
        val title = measurer.measure(
            if (line.unit.isEmpty()) line.title else "${line.title} (${line.unit})",
            small.copy(color = color, fontWeight = FontWeight.SemiBold),
        )
        drawText(title, topLeft = Offset(left, 0f))

        // The grid, and the axis' figures under it.
        if (step > 0) {
            // As many decimals as the step has, so no two figures read the same.
            val decimals = (0..3).firstOrNull { d ->
                val scaled = step * Math.pow(10.0, d.toDouble())
                Math.abs(scaled - Math.rint(scaled)) < 1e-6
            } ?: 3
            val count = ((hi - lo) / step + 1e-6).toInt().coerceAtMost(40)
            val labels = (0..count).map { n ->
                val v = lo + n * step
                val text = String.format(java.util.Locale.ROOT, "%.${decimals}f", v).replace('-', '−')
                v to measurer.measure(text, small.copy(color = p.textTertiary))
            }
            // Every figure where they fit, else every second or third, from the first.
            val widest = labels.maxOf { it.second.size.width } + 8.dp.toPx()
            val pitch = (right - left) / count.coerceAtLeast(1)
            val every = Math.ceil((widest / pitch).toDouble()).toInt().coerceAtLeast(1)
            labels.forEachIndexed { n, (v, t) ->
                val at = x(v)
                drawLine(p.grid, Offset(at, top), Offset(at, bottom), 1.dp.toPx())
                if (n % every == 0) drawText(t, topLeft = Offset(at - t.size.width / 2, bottom + 3.dp.toPx()))
            }
        }

        // The averages: a dashed line each, named above the plot.
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
        for (a in line.averages) {
            val at = x(a.value)
            val all = a.of == "all"
            val (from, to) = when (a.of) {
                "horizontal" -> top to (if (split > 0) y(split - 1) + laneH.toPx() / 2 else bottom)
                "vertical" -> (if (split > 0) y(split) - laneH.toPx() / 2 else top) to bottom
                else -> top to bottom
            }
            drawLine(
                if (all) p.textSecondary else p.textTertiary,
                Offset(at, from), Offset(at, to),
                1.dp.toPx(), pathEffect = dash,
            )
            if (all) {
                val t = measurer.measure("${a.name} ${a.text}", small.copy(color = p.textSecondary))
                val tx = (at - t.size.width / 2).coerceIn(left, (right - t.size.width).coerceAtLeast(left))
                drawText(t, topLeft = Offset(tx, top - t.size.height - 3.dp.toPx()))
            }
        }

        // Each lane: its position's code, its ± bar, its dot.
        lanes.forEachIndexed { i, lane ->
            val cy = y(i)
            val code = measurer.measure(lane.position, small.copy(color = p.textSecondary))
            drawText(code, topLeft = Offset(0f, cy - code.size.height / 2))
            val v = lane.value ?: return@forEachIndexed
            line.bars.getOrNull(i)?.takeIf { it.size >= 2 }?.let { bar ->
                drawLine(color, Offset(x(bar[0]), cy), Offset(x(bar[1]), cy), 1.5.dp.toPx())
                for (end in bar.take(2)) {
                    drawLine(color, Offset(x(end), cy - 4.dp.toPx()), Offset(x(end), cy + 4.dp.toPx()), 1.5.dp.toPx())
                }
            }
            drawCircle(p.card, 5.5.dp.toPx(), Offset(x(v), cy))
            drawCircle(color, 4.dp.toPx(), Offset(x(v), cy))
        }
        // In a 24 hour half the full-wind test's figures are hollow dots in the same lanes.
        lanes.forEachIndexed { i, lane ->
            val full = lane.fullWind ?: return@forEachIndexed
            if (full < lo || full > hi) return@forEachIndexed
            drawCircle(p.card, 4.dp.toPx(), Offset(x(full), y(i)))
            drawCircle(color, 4.dp.toPx(), Offset(x(full), y(i)), style = Stroke(1.5.dp.toPx()))
        }
        line.key?.takeIf { it.size >= 2 }?.let { key ->
            // What the solid and the hollow dots are, under the title.
            var kx = left
            val ky = title.size.height + 2.dp.toPx()
            key.forEachIndexed { k, name ->
                val text = measurer.measure(name, small.copy(color = p.textSecondary))
                val dot = Offset(kx + 4.dp.toPx(), ky + text.size.height / 2)
                if (k == 0) drawCircle(color, 3.5.dp.toPx(), dot) else drawCircle(color, 3.5.dp.toPx(), dot, style = Stroke(1.5.dp.toPx()))
                drawText(text, topLeft = Offset(kx + 11.dp.toPx(), ky))
                kx += text.size.width + 22.dp.toPx()
            }
        }
        // A rule between the horizontal positions and the vertical ones.
        if (split > 0) {
            val at = y(split) - laneH.toPx() / 2 - gapH.toPx() / 2
            drawLine(p.separator, Offset(left, at), Offset(right, at), 1.dp.toPx())
        }
        drawRect(p.axis, Offset(left, top), Size(right - left, bottom - top), style = Stroke(1.dp.toPx()))
    }
}
