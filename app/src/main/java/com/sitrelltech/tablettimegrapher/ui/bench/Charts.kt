// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sitrelltech.tablettimegrapher.BenchViewModel
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.Trend
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.Pane
import com.sitrelltech.tablettimegrapher.ui.theme.Dimens
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Palette
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import com.sitrelltech.tablettimegrapher.ui.widgets.IconButton
import com.sitrelltech.tablettimegrapher.ui.widgets.Icons
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolRow
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolSeparator
import com.sitrelltech.tablettimegrapher.ui.widgets.Txt
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** One line on a chart: its name in the key, its colour, and its value at each of the chart's times. */
private class Series(
    val name: String,
    val color: Color,
    val values: List<Double?>,
    val width: Dp = 1.75.dp,
)

/** A step for an axis: 1, 2 or 5 times a power of ten, the first at least [want]. */
private fun roundStep(want: Double): Double {
    if (!(want > 0)) return 1.0
    val power = 10.0.pow(floor(log10(want)))
    val f = want / power
    return power * when {
        f <= 1.0 -> 1.0
        f <= 2.0 -> 2.0
        f <= 5.0 -> 5.0
        else -> 10.0
    }
}

private fun decimalsFor(step: Double): Int = max(0, ceil(-log10(step) - 1e-9).toInt())

/** A number at an axis mark, with a true minus sign. */
private fun mark(v: Double, step: Double, signed: Boolean): String {
    val d = decimalsFor(step)
    val zero = abs(v) < step / 1000
    val text = String.format(Locale.ROOT, "%.${d}f", abs(v))
    return when {
        zero -> text
        v < 0 -> "−$text"
        signed -> "+$text"
        else -> text
    }
}

/**
 * What the heading says of the charts' [points]: readings over [average] (Average Over), and how
 * many. A new Average Over is the session's at once, but its readings are read again in the
 * background (seconds on the tablet) and the old ones stay on show meanwhile ([behind]): the
 * heading says so rather than naming them by the new one (DECISIONS 62).
 */
internal fun chartsHeading(average: String, points: Int, behind: Boolean): String =
    if (behind) "$average readings, being read again" else "$average readings ($points)"

/**
 * The Charts pane: the readings over the whole take, each a reading over
 * Average Over as the cards read it. Rate comes first; the three toggles
 * at the left of the toolbar show or hide each chart and stay in their
 * place. Every point is core's reading at that moment: nothing is
 * smoothed or worked out here.
 */
@Composable
fun ChartsPane(vm: BenchViewModel, settings: AppSettings, snapshot: Snapshot?) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
        ToolRow(Modifier.fillMaxWidth().height(Dimens.topRow).padding(horizontal = Dimens.gap12)) {
            Txt(Pane.Charts.title, Type.caption(), color = p.text, modifier = Modifier.padding(end = 8.dp))
            ToolSeparator()
            // The hare, the swing and the seesaw, always in that order, each lit in its reading's colour.
            IconButton(Icons.rate, "Rate", { vm.update { it.copy(chartRate = !it.chartRate) } }, lit = settings.chartRate, tint = p.rate)
            IconButton(
                Icons.amplitude, "Amplitude",
                { vm.update { it.copy(chartAmplitude = !it.chartAmplitude) } },
                lit = settings.chartAmplitude, tint = p.amplitude,
            )
            IconButton(
                Icons.beatError, "Beat Error",
                { vm.update { it.copy(chartBeatError = !it.chartBeatError) } },
                lit = settings.chartBeatError, tint = p.beatError,
            )
            Spacer(Modifier.weight(1f))
            val trend = snapshot?.trend
            if (trend != null && trend.t.isNotEmpty()) {
                // Say what the points are, and how many: the readings, not the empty rows in the
                // trend's gaps (DECISIONS 176).
                val average = vm.core.averages.firstOrNull { it.s == snapshot.averageS }?.text ?: "${snapshot.averageS} s"
                Txt(chartsHeading(average, trend.points, trend.behind), Type.small())
            }
            CardHelp(Pane.Charts.title, Help.charts)
        }
        val trend = snapshot?.trend ?: Trend()
        val end = max(snapshot?.recordedS ?: 0.0, 10.0)
        val shown = listOf(settings.chartRate, settings.chartAmplitude, settings.chartBeatError).count { it }
        if (shown == 0 || trend.t.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val unheard = snapshot?.cards?.unheard
                    Txt(
                        when {
                            shown == 0 -> "No Chart Chosen"
                            else -> unheard?.title ?: "Not Listening"
                        },
                        Type.heading(),
                        color = p.textSecondary,
                    )
                    Txt(
                        when {
                            shown == 0 -> "The three toggles at the left show Rate, Amplitude and Beat Error."
                            else -> unheard?.text?.substringBefore("\n\n") ?: "The charts fill in as the cards give readings."
                        },
                        Type.secondary(),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            return@Column
        }
        Column(Modifier.fillMaxSize().padding(start = 4.dp, end = 12.dp, bottom = 8.dp)) {
            if (settings.chartRate) {
                TimeChart(
                    title = "Rate",
                    titleColor = p.rate,
                    times = trend.t,
                    series = listOf(Series("Rate", p.rate, trend.rate)),
                    endS = end,
                    unit = " s/d",
                    signed = true,
                    leastSpan = 2.0,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
            if (settings.chartAmplitude) {
                TimeChart(
                    title = "Amplitude",
                    titleColor = p.amplitude,
                    times = trend.t,
                    series = listOf(
                        Series("From Tick", p.tick.copy(alpha = 0.8f), trend.tick, 1.dp),
                        Series("From Tock", p.tock.copy(alpha = 0.8f), trend.tock, 1.dp),
                        Series("Average Amplitude", p.amplitude, trend.amplitude),
                    ),
                    endS = end,
                    unit = "°",
                    signed = false,
                    leastSpan = 10.0,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
            if (settings.chartBeatError) {
                // A beat error not timed from the unlock is drawn grey, by core's rule for every surface.
                val unlock = trend.beatError.mapIndexed { i, v -> v.takeIf { trend.beatErrorSource.getOrNull(i) == "unlock" } }
                val drop = trend.beatError.mapIndexed { i, v -> v.takeIf { trend.beatErrorSource.getOrNull(i) != "unlock" } }
                TimeChart(
                    title = "Beat Error",
                    titleColor = p.beatError,
                    times = trend.t,
                    series = buildList {
                        if (drop.any { it != null }) add(Series("From the Drop", p.textTertiary, drop))
                        add(Series("From the Unlock", p.beatError, unlock))
                    },
                    endS = end,
                    unit = " ms",
                    signed = false,
                    leastSpan = 0.1,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }
}

/** One quantity over the take: its title in its colour, its key at the right, and its values against time. */
/**
 * The left gutter of a chart whose widest value mark is [widest] wide, with [gap] between a mark and
 * the axis: [least] at the least, so the charts' axes line up wherever their marks fit. A fixed
 * gutter cut a wide mark's first characters, its sign first (DECISIONS 95).
 */
internal fun chartGutter(widest: Float, gap: Float, least: Float): Float = maxOf(least, widest + gap)

@Composable
private fun TimeChart(
    title: String,
    titleColor: Color,
    times: List<Double>,
    series: List<Series>,
    endS: Double,
    unit: String,
    signed: Boolean,
    leastSpan: Double,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    // The marks, the times and the key are measured at each drawing, some twenty words: enough are kept
    // to measure each once, where the eight kept by default were each measured again (DECISIONS 178).
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val small = Type.small()
    Canvas(modifier) {
        val titleH = 20.dp.toPx()
        val bottom = size.height - 20.dp.toPx()
        if (bottom - titleH < 24.dp.toPx()) return@Canvas
        val seen = series.flatMap { it.values.filterNotNull() }
        val (lo, hi, step) = scale(seen, leastSpan, (bottom - titleH) / 30.dp.toPx())
        // The value's marks, each with its unit, measured first: the gutter is as wide as the widest
        // needs (DECISIONS 95).
        val marks = buildList {
            var v = lo
            while (v <= hi + step / 1000) {
                add(v to measurer.measure(mark(v, step, signed) + unit, small.copy(color = p.textSecondary)))
                v += step
            }
        }
        val widest = marks.maxOfOrNull { it.second.size.width }?.toFloat() ?: 0f
        val plot = Rect(chartGutter(widest, 12.dp.toPx(), 64.dp.toPx()), titleH, size.width, bottom)
        // The title, in the quantity's colour (or the text colour where that is too faint for small text).
        drawText(measurer.measure(title, small.copy(color = p.ink(titleColor))), topLeft = Offset(plot.left, 0f))
        drawKey(series, plot, p, measurer, small)

        fun x(t: Double) = plot.left + (t / endS).toFloat() * plot.width
        fun y(v: Double) = plot.bottom - ((v - lo) / (hi - lo)).toFloat() * plot.height

        // Across: the value's marks.
        for ((v, text) in marks) {
            val at = y(v)
            drawLine(p.grid, Offset(plot.left, at), Offset(plot.right, at), 1.dp.toPx())
            val top = (at - text.size.height / 2).keptIn(plot.top - 2.dp.toPx(), plot.bottom - text.size.height + 2.dp.toPx())
            drawText(text, topLeft = Offset(plot.left - text.size.width - 8.dp.toPx(), top))
        }
        drawTimeAxis(plot, endS, p, measurer, small)
        drawLine(p.axis, plot.bottomLeft, plot.topLeft, 1.dp.toPx())
        drawLine(p.axis, plot.bottomLeft, plot.bottomRight, 1.dp.toPx())

        clipRect(plot.left, plot.top - 2.dp.toPx(), plot.right, plot.bottom + 2.dp.toPx()) {
            for (s in series) {
                val path = Path()
                var pen = false
                var alone: Offset? = null
                for (i in times.indices) {
                    val value = s.values.getOrNull(i)
                    if (value == null) {
                        // A reading on its own, with none either side, is still shown: as a dot.
                        alone?.let { drawCircle(s.color, s.width.toPx(), it) }
                        alone = null
                        pen = false
                        continue
                    }
                    val at = Offset(x(times[i]), y(value))
                    if (pen) {
                        path.lineTo(at.x, at.y)
                        alone = null
                    } else {
                        path.moveTo(at.x, at.y)
                        alone = at
                    }
                    pen = true
                }
                alone?.let { drawCircle(s.color, s.width.toPx(), it) }
                drawPath(path, s.color, style = Stroke(s.width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/** An axis that holds [values] with room to spare: its low end, its high end and the step between marks. */
private fun scale(values: List<Double>, leastSpan: Double, marks: Float): Triple<Double, Double, Double> {
    val least = if (values.isEmpty()) 0.0 else values.min()
    val most = if (values.isEmpty()) leastSpan else values.max()
    val mid = (least + most) / 2
    val half = max((most - least) / 2 * 1.1, leastSpan / 2)
    val want = 2 * half / max(marks.toDouble(), 2.0)
    val step = roundStep(want)
    var lo = floor((mid - half) / step) * step
    var hi = ceil((mid + half) / step) * step
    if (hi - lo < step) hi = lo + step
    // A zero within a step of the low end is where the axis starts.
    if (lo > 0 && lo < step) lo = 0.0
    return Triple(lo, hi, step)
}

private fun DrawScope.drawTimeAxis(plot: Rect, endS: Double, p: Palette, measurer: TextMeasurer, small: TextStyle) {
    val steps = doubleArrayOf(1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0, 900.0, 1800.0, 3600.0, 7200.0, 21600.0)
    val pxPerSecond = plot.width / endS
    val step = steps.firstOrNull { it * pxPerSecond >= 90.dp.toPx() } ?: steps.last()
    var t = 0.0
    while (t <= endS + 1e-9) {
        val at = plot.left + (t / endS).toFloat() * plot.width
        if (t > 0) drawLine(p.grid, Offset(at, plot.top), Offset(at, plot.bottom), 1.dp.toPx())
        val text = measurer.measure(axisTime(t, step), small.copy(color = p.textSecondary))
        val left = (at - text.size.width / 2).keptIn(plot.left, plot.right - text.size.width)
        drawText(text, topLeft = Offset(left, plot.bottom + 3.dp.toPx()))
        t += step
    }
}

/** The key, inside the chart's top right: each line's name in its colour. */
private fun DrawScope.drawKey(series: List<Series>, plot: Rect, p: Palette, measurer: TextMeasurer, small: TextStyle) {
    if (series.size < 2) return
    var right = plot.right
    for (s in series.asReversed()) {
        val solid = s.color.copy(alpha = 1f)
        val text = measurer.measure(s.name, small.copy(color = p.textSecondary))
        val left = right - text.size.width
        drawText(text, topLeft = Offset(left, 0f))
        val y = text.size.height / 2f
        drawLine(solid, Offset(left - 22.dp.toPx(), y), Offset(left - 6.dp.toPx(), y), 2.dp.toPx(), cap = StrokeCap.Round)
        right = left - 36.dp.toPx()
        if (right < plot.left + min(plot.width / 3, 160.dp.toPx())) break
    }
}
