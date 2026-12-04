package org.example.timegrapher.ui.bench

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import org.example.timegrapher.core.ProfileSide
import org.example.timegrapher.core.Profiles
import org.example.timegrapher.core.ScopeTraces
import org.example.timegrapher.core.Snapshot
import org.example.timegrapher.settings.Lower
import org.example.timegrapher.ui.theme.LocalPalette
import org.example.timegrapher.ui.theme.Palette
import org.example.timegrapher.ui.theme.Type
import org.example.timegrapher.ui.widgets.Segmented
import org.example.timegrapher.ui.widgets.Txt
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The profile's time axis, ms from the beat's reference point (the drop): as the desktop draws it. */
private const val PROFILE_FROM_MS = -20.0
private const val PROFILE_TO_MS = 10.0

/** A time at an axis mark, with a true minus: "−8 ms". */
private fun msLabel(ms: Double): String {
    val text = if (ms % 1.0 == 0.0) abs(ms).toInt().toString() else String.format(Locale.ROOT, "%.1f", abs(ms))
    return (if (ms < 0) "−" else "") + text + " ms"
}

/**
 * The pane under the Paper Strip: the Tick Tock Profile or the Scope,
 * one at a time, as tabs. Both show the sound itself, Tick above Tock.
 */
@Composable
fun SoundPane(
    lower: Lower,
    onLower: (Lower) -> Unit,
    profiles: Profiles?,
    scope: ScopeTraces?,
    snapshot: Snapshot?,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Segmented(
                options = listOf(Lower.Profile to Lower.Profile.title, Lower.Scope to Lower.Scope.title),
                selected = lower,
                onSelect = onLower,
                height = 36.dp,
            )
            Spacer(Modifier.weight(1f))
            if (lower == Lower.Scope) {
                // The scale is not shared: say so.
                Txt("Each row is scaled to its own loudest beat.", Type.small(), modifier = Modifier.padding(end = 8.dp))
            }
            CardHelp(lower.title, if (lower == Lower.Profile) Help.profile else Help.scope)
        }
        val unheard = snapshot?.cards?.unheard
        val empty = when (lower) {
            Lower.Scope -> scope == null || (scope.tick.isEmpty() && scope.tock.isEmpty())
            else -> profiles == null || (profiles.tick == null && profiles.tock == null)
        }
        if (empty) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Txt(
                    unheard?.title ?: if (snapshot == null) "Not Listening" else "Waiting for Tick and Tock",
                    Type.heading(),
                    color = LocalPalette.current.textSecondary,
                )
            }
        } else if (lower == Lower.Scope) {
            ScopePlot(scope!!, profiles, Modifier.fillMaxSize().padding(start = 4.dp, end = 12.dp, bottom = 6.dp))
        } else {
            ProfilePlot(profiles!!, Modifier.fillMaxSize().padding(start = 4.dp, end = 12.dp, bottom = 6.dp))
        }
    }
}

/** A row's place in a pane that stacks the Tick above the Tock over one time axis. */
private class Rows(scope: DrawScope, lane: Float) {
    private val d = scope.density
    val gutter = 58f * d
    val axis = 20f * d
    private val gap = 6f * d
    private val h = (scope.size.height - axis - gap - 2 * lane) / 2
    val tick = Rect(gutter, lane, scope.size.width, lane + h)
    val tock = Rect(gutter, tick.bottom + gap + lane, scope.size.width, tick.bottom + gap + lane + h)
    val ok = h > 24f * d
}

private fun DrawScope.timeGrid(row: Rect, fromMs: Double, toMs: Double, stepMs: Double, p: Palette) {
    var ms = Math.ceil(fromMs / stepMs) * stepMs
    while (ms <= toMs + 1e-9) {
        val x = row.left + ((ms - fromMs) / (toMs - fromMs)).toFloat() * row.width
        drawLine(if (abs(ms) < 1e-9) p.axis else p.grid, Offset(x, row.top), Offset(x, row.bottom), 1.dp.toPx())
        ms += stepMs
    }
    drawLine(p.axis, row.bottomLeft, row.topLeft, 1.dp.toPx())
    drawLine(p.axis, row.bottomLeft, row.bottomRight, 1.dp.toPx())
}

private fun DrawScope.timeLabels(
    under: Rect,
    fromMs: Double,
    toMs: Double,
    stepMs: Double,
    p: Palette,
    measurer: TextMeasurer,
    small: TextStyle,
) {
    var ms = Math.ceil(fromMs / stepMs) * stepMs
    // A mark's figure is left out where it would run into the one before it.
    var clear = Float.NEGATIVE_INFINITY
    while (ms <= toMs + 1e-9) {
        val x = under.left + ((ms - fromMs) / (toMs - fromMs)).toFloat() * under.width
        val text = measurer.measure(msLabel(ms), small.copy(color = p.textSecondary))
        val left = (x - text.size.width / 2).coerceIn(under.left, under.right - text.size.width)
        if (left >= clear) {
            drawText(text, topLeft = Offset(left, under.bottom + 3.dp.toPx()))
            clear = left + text.size.width + 6.dp.toPx()
        }
        ms += stepMs
    }
}

/** An edge the engine read (Unlock, Drop, Peak): a solid grey line down from its name, which sits above the plot. */
private fun DrawScope.edge(
    name: String,
    x: Float,
    row: Rect,
    lane: Float,
    meet: Float?,
    p: Palette,
    measurer: TextMeasurer,
    small: TextStyle,
    taken: MutableList<ClosedFloatingPointRange<Float>>,
) {
    if (x < row.left || x > row.right) return
    val text = measurer.measure(name, small.copy(color = p.text, fontWeight = FontWeight.SemiBold))
    var left = (x - text.size.width / 2).coerceIn(row.left, row.right - text.size.width)
    // A name that would touch another moves along, so each stays readable.
    for (r in taken) {
        if (left < r.endInclusive + 6.dp.toPx() && left + text.size.width > r.start - 6.dp.toPx()) {
            left = r.endInclusive + 8.dp.toPx()
        }
    }
    taken += left..(left + text.size.width)
    drawLine(p.callout, Offset(x, row.top - 2.dp.toPx()), Offset(x, row.bottom), 1.25.dp.toPx())
    drawText(text, topLeft = Offset(left, row.top - lane + 1.dp.toPx()))
    // A short solid bar across the curve where the edge meets it.
    if (meet != null) {
        drawLine(p.text, Offset(x - 5.dp.toPx(), meet), Offset(x + 5.dp.toPx(), meet), 2.dp.toPx(), StrokeCap.Round)
    }
}

/**
 * The Tick Tock Profile: the typical sound of a tick and of a tock, the
 * band where most beats fall, and the edges amplitude and beat error are
 * read from. The curves, the band, the edges and the facts are core's.
 */
@Composable
private fun ProfilePlot(profiles: Profiles, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val small = Type.small()
    Canvas(modifier) {
        val lane = 18.dp.toPx()
        val rows = Rows(this, lane)
        if (!rows.ok) return@Canvas
        // One scale for both sides, so the Tick and the Tock can be compared.
        val top = listOfNotNull(profiles.tick, profiles.tock)
            .maxOfOrNull { s -> s.p90.maxOrNull() ?: 0f }
            ?.takeIf { it > 0f } ?: 1f
        val scale = top * 1.08f
        for ((side, row, color, name) in listOf(
            Quad(profiles.tick, rows.tick, p.tick, "Tick"),
            Quad(profiles.tock, rows.tock, p.tock, "Tock"),
        )) {
            timeGrid(row, PROFILE_FROM_MS, PROFILE_TO_MS, 2.0, p)
            // The side's name sits in the lane above its row, clear of the level's marks.
            val label = measurer.measure(name, small.copy(color = p.ink(color), fontWeight = FontWeight.SemiBold))
            drawText(label, topLeft = Offset(4.dp.toPx(), row.top - lane + 1.dp.toPx()))
            // The level's own marks, at the top and half way.
            for (level in listOf(scale * 0.5f, scale)) {
                val y = row.bottom - level / scale * row.height
                val text = measurer.measure(String.format(Locale.ROOT, "%.2f", level), small.copy(color = p.textSecondary))
                if (level < scale) drawLine(p.grid, Offset(row.left, y), Offset(row.right, y), 1.dp.toPx())
                val top = (y - text.size.height / 2).coerceIn(row.top, row.bottom - text.size.height)
                drawText(text, topLeft = Offset(row.left - text.size.width - 6.dp.toPx(), top))
            }
            if (side == null) continue
            fun x(ms: Double) = row.left + ((ms - PROFILE_FROM_MS) / (PROFILE_TO_MS - PROFILE_FROM_MS)).toFloat() * row.width
            fun y(v: Float) = row.bottom - (v / scale).coerceIn(0f, 1f) * row.height
            fun at(i: Int) = x(side.t0Ms + i * side.stepMs)
            clipRect(row.left, row.top, row.right, row.bottom) {
                // The band most beats fall in, under the trace.
                val n = min(side.median.size, min(side.p10.size, side.p90.size))
                if (n > 1) {
                    val band = Path()
                    band.moveTo(at(0), y(side.p90[0]))
                    for (i in 1 until n) band.lineTo(at(i), y(side.p90[i]))
                    for (i in n - 1 downTo 0) band.lineTo(at(i), y(side.p10[i]))
                    band.close()
                    drawPath(band, color.copy(alpha = 0.25f))
                    val line = Path()
                    line.moveTo(at(0), y(side.median[0]))
                    for (i in 1 until n) line.lineTo(at(i), y(side.median[i]))
                    drawPath(line, color, style = Stroke(1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                // The noise floor, dashed.
                val floor = y(side.floor)
                drawLine(
                    p.textSecondary, Offset(row.left, floor), Offset(row.right, floor), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                )
            }
            // The level of the curve at a time, for the bar where an edge meets it.
            fun level(ms: Double): Float? {
                val i = ((ms - side.t0Ms) / side.stepMs).toInt()
                return side.median.getOrNull(i)?.let(::y)
            }
            val taken = mutableListOf<ClosedFloatingPointRange<Float>>()
            for ((edgeName, ms) in listOf("Unlock" to side.unlockMs, "Drop" to side.dropMs, "Peak" to side.peakMs)) {
                if (ms != null) edge(edgeName, x(ms), row, lane, level(ms), p, measurer, small, taken)
            }
            // The side's facts, in core's words, on a plate of the plot's colour.
            val fact = profiles.factNames.indexOf("Unlock to Drop").takeIf { it >= 0 }
            val value = fact?.let { side.facts.getOrNull(it) }
            if (fact != null && value != null) {
                val nameText = measurer.measure(profiles.factNames[fact], small.copy(color = p.textSecondary))
                val valueText = measurer.measure(value, small.copy(color = p.text))
                val w = nameText.size.width + valueText.size.width + 26.dp.toPx()
                val h = nameText.size.height + 6.dp.toPx()
                val origin = Offset(row.left + 8.dp.toPx(), row.top + 6.dp.toPx())
                drawRoundRect(p.card.copy(alpha = 0.8f), origin, Size(w, h), CornerRadius(4.dp.toPx()))
                drawText(nameText, topLeft = Offset(origin.x + 6.dp.toPx(), origin.y + 3.dp.toPx()))
                drawText(valueText, topLeft = Offset(origin.x + nameText.size.width + 20.dp.toPx(), origin.y + 3.dp.toPx()))
            }
        }
        timeLabels(rows.tock, PROFILE_FROM_MS, PROFILE_TO_MS, 2.0, p, measurer, small)
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

/**
 * The Scope: the sound of the latest beats as it came in, drawn over each
 * other, the newest strongest. The beats are picked and their sound
 * high-passed by core; the profile's Unlock and Drop mark each row.
 */
@Composable
private fun ScopePlot(scope: ScopeTraces, profiles: Profiles?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val small = Type.small()
    Canvas(modifier) {
        val lane = 18.dp.toPx()
        val rows = Rows(this, lane)
        if (!rows.ok) return@Canvas
        val length = max(scope.tick.maxOfOrNull { it.size } ?: 0, scope.tock.maxOfOrNull { it.size } ?: 0)
        val fromMs = scope.t0Ms
        val toMs = scope.t0Ms + length * scope.stepMs
        if (length < 2) return@Canvas
        for ((traces, row, color, name) in listOf(
            Quad(scope.tick, rows.tick, p.tick, "Tick"),
            Quad(scope.tock, rows.tock, p.tock, "Tock"),
        )) {
            timeGrid(row, fromMs, toMs, 2.0, p)
            val label = measurer.measure(name, small.copy(color = p.ink(color), fontWeight = FontWeight.SemiBold))
            drawText(label, topLeft = Offset(4.dp.toPx(), row.center.y - label.size.height / 2))
            val mid = row.center.y
            drawLine(p.grid, Offset(row.left, mid), Offset(row.right, mid), 1.dp.toPx())
            // Each row to its own loudest beat.
            val loudest = traces.maxOfOrNull { t -> t.maxOfOrNull { abs(it) } ?: 0f }?.takeIf { it > 0f } ?: continue
            val half = row.height * 0.48f
            fun x(ms: Double) = row.left + ((ms - fromMs) / (toMs - fromMs)).toFloat() * row.width
            val side: ProfileSide? = if (name == "Tick") profiles?.tick else profiles?.tock
            val taken = mutableListOf<ClosedFloatingPointRange<Float>>()
            for ((edgeName, ms) in listOf("Unlock" to side?.unlockMs, "Drop" to side?.dropMs)) {
                if (ms != null) edge(edgeName, x(ms), row, lane, null, p, measurer, small, taken)
            }
            clipRect(row.left, row.top, row.right, row.bottom) {
                traces.forEachIndexed { k, t ->
                    if (t.size < 2) return@forEachIndexed
                    // The newest strongest; the older ones fade.
                    val age = traces.size - 1 - k
                    val alpha = if (age == 0) 1f else (0.5f / age).coerceAtLeast(0.08f)
                    val path = Path()
                    for (i in t.indices) {
                        val px = x(fromMs + i * scope.stepMs)
                        val py = mid - t[i] / loudest * half
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    drawPath(path, color.copy(alpha = alpha), style = Stroke(if (age == 0) 1.25.dp.toPx() else 1.dp.toPx()))
                }
            }
        }
        timeLabels(rows.tock, fromMs, toMs, 2.0, p, measurer, small)
    }
}
