// SPDX-License-Identifier: GPL-3.0-or-later
//
// The Tick Tock Profile's span, 20 ms before the drop to 10 ms after
// (`PROFILE_FROM_MS`, `PROFILE_TO_MS`), is Open Timegrapher's desktop app's
// (`crates/timegrapher-app/src/profiles.rs`, at commit 736b0295b3d8;
// GPL-3.0-or-later, by Peter Hudson and its contributors), typed in here on
// 2026-12-04. NOTICE.md lists what was taken.

package com.sitrelltech.tablettimegrapher.ui.bench

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.sitrelltech.tablettimegrapher.core.ProfileSide
import com.sitrelltech.tablettimegrapher.core.ScopeChoices
import com.sitrelltech.tablettimegrapher.core.Profiles
import com.sitrelltech.tablettimegrapher.core.ScopeTraces
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.Lower
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Palette
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import com.sitrelltech.tablettimegrapher.ui.widgets.IconButton
import com.sitrelltech.tablettimegrapher.ui.widgets.Icons
import com.sitrelltech.tablettimegrapher.ui.widgets.Segmented
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolSeparator
import com.sitrelltech.tablettimegrapher.ui.widgets.Txt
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
    settings: AppSettings = AppSettings(),
    onSettings: ((AppSettings) -> AppSettings) -> Unit = {},
    choices: ScopeChoices = ScopeChoices(),
) {
    val p = LocalPalette.current
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Segmented(
                options = listOf(Lower.Profile to Lower.Profile.title, Lower.Scope to Lower.Scope.title),
                selected = lower,
                onSelect = onLower,
                height = 36.dp,
            )
            if (lower == Lower.Profile) {
                // The pane's own switches, as the desktop's toolbar has them.
                ToolSeparator()
                Segmented(
                    options = listOf(false to "Linear", true to "dB"),
                    selected = settings.profileDecibels,
                    onSelect = { db -> onSettings { it.copy(profileDecibels = db) } },
                    height = 36.dp,
                )
                IconButton(
                    Icons.edges, "Edges: the Unlock, Drop and Peak that amplitude and beat error are read from",
                    { onSettings { it.copy(profileEdges = !it.profileEdges) } },
                    lit = settings.profileEdges,
                )
                IconButton(
                    Icons.sounds, "Sounds: where the Unlock, Impulse and Drop sounds rise",
                    { onSettings { it.copy(profileSounds = !it.profileSounds) } },
                    lit = settings.profileSounds,
                )
                IconButton(
                    Icons.sharedClock, "One Clock: Tick and Tock a beat error apart, rather than each from its own drop",
                    { onSettings { it.copy(profileSharedClock = !it.profileSharedClock) } },
                    lit = settings.profileSharedClock,
                )
            }
            if (lower == Lower.Scope) {
                // Span: how much time each trace covers. Beats: how many are drawn over each other.
                ToolSeparator()
                Txt("Span", Type.small())
                Segmented(
                    options = choices.spans.map { it.name to it.label },
                    selected = settings.scopeSpan,
                    onSelect = { span -> onSettings { it.copy(scopeSpan = span) } },
                    height = 36.dp,
                )
                Txt("ms", Type.small())
                ToolSeparator()
                Txt("Beats", Type.small())
                Segmented(
                    options = choices.rings.map { it to it.toString() },
                    selected = settings.scopeRing,
                    onSelect = { ring -> onSettings { it.copy(scopeRing = ring) } },
                    height = 36.dp,
                )
            }
            // The room left, after the "?" has its own: the note is cut short where it must be. It
            // was measured first, wrapped at a larger text size, and left the "?" none (DECISIONS 95).
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (lower == Lower.Scope) {
                    // The scale is not shared: say so.
                    Txt("Each row is scaled to its own loudest beat.", Type.small(), maxLines = 1, modifier = Modifier.padding(end = 8.dp))
                }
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
            ProfilePlot(
                profiles!!,
                edges = settings.profileEdges,
                sounds = settings.profileSounds,
                sharedClock = settings.profileSharedClock,
                modifier = Modifier.fillMaxSize().padding(start = 4.dp, end = 12.dp, bottom = 6.dp),
            )
        }
    }
}

/**
 * A row's place in a pane that stacks the Tick above the Tock over one
 * time axis: a lane above each row for the names of its edges, and a
 * [foot] under each for the names of its sounds.
 */
private class Rows(scope: DrawScope, lane: Float, val foot: Float = 0f) {
    private val d = scope.density
    val gutter = 58f * d
    val axis = 20f * d
    private val gap = 6f * d
    private val h = (scope.size.height - axis - gap - 2 * lane - 2 * foot) / 2
    val tick = Rect(gutter, lane, scope.size.width, lane + h)
    val tock = Rect(gutter, tick.bottom + foot + gap + lane, scope.size.width, tick.bottom + foot + gap + lane + h)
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
        val left = (x - text.size.width / 2).keptIn(under.left, under.right - text.size.width)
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
    var left = (x - text.size.width / 2).keptIn(row.left, row.right - text.size.width)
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
 * band where most beats fall, the edges amplitude and beat error are read
 * from, and where the three sounds rise. The curves, the band, the marks,
 * the level's scale and the facts are core's, as the bridge hands them.
 */
@Composable
private fun ProfilePlot(
    profiles: Profiles,
    edges: Boolean,
    sounds: Boolean,
    sharedClock: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    // Its words are measured at each drawing, dozens of them: enough are kept to measure each once,
    // where the eight kept by default were each measured again (DECISIONS 178).
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val small = Type.small()
    Canvas(modifier) {
        val lane = 18.dp.toPx()
        // The sounds' names go in a lane under each row.
        val named = sounds && listOfNotNull(profiles.tick, profiles.tock).any { it.sounds.isNotEmpty() }
        val rows = Rows(this, lane, if (named) 17.dp.toPx() else 0f)
        if (!rows.ok) return@Canvas
        // One scale for both sides, so the Tick and the Tock can be compared.
        val lo = profiles.yLo.toFloat()
        val hi = profiles.yHi.toFloat().takeIf { it > lo } ?: (lo + 1f)
        val sides = listOf(
            Quad(profiles.tick, rows.tick, p.tick, "Tick"),
            Quad(profiles.tock, rows.tock, p.tock, "Tock"),
        )
        sides.forEachIndexed { k, (side, row, color, name) ->
            timeGrid(row, PROFILE_FROM_MS, PROFILE_TO_MS, 2.0, p)
            // The side's name sits in the lane above its row, clear of the level's marks.
            val label = measurer.measure(name, small.copy(color = p.ink(color), fontWeight = FontWeight.SemiBold))
            drawText(label, topLeft = Offset(4.dp.toPx(), row.top - lane + 1.dp.toPx()))
            fun y(v: Float) = row.bottom - ((v - lo) / (hi - lo)).coerceIn(0f, 1f) * row.height
            // The level's own marks, at core's round steps: those that stand apart.
            var clear = Float.POSITIVE_INFINITY
            for (mark in profiles.marks) {
                val at = y(mark.v.toFloat())
                if (at <= row.top + 1f || at >= row.bottom - 1f) continue
                drawLine(p.grid, Offset(row.left, at), Offset(row.right, at), 1.dp.toPx())
                val text = measurer.measure(mark.text, small.copy(color = p.textSecondary))
                val top = (at - text.size.height / 2).keptIn(row.top, row.bottom - text.size.height)
                if (top + text.size.height <= clear - 2.dp.toPx()) {
                    drawText(text, topLeft = Offset(row.left - text.size.width - 6.dp.toPx(), top))
                    clear = top
                }
            }
            if (side == null) return@forEachIndexed
            // On one clock each side sits half the beat error from where a watch in beat would drop.
            val shift = if (sharedClock) profiles.sharedClockMs.getOrElse(k) { 0.0 } else 0.0
            fun x(ms: Double) = row.left + ((ms + shift - PROFILE_FROM_MS) / (PROFILE_TO_MS - PROFILE_FROM_MS)).toFloat() * row.width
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
            // The level of the curve at a time, where a mark meets it.
            fun level(ms: Double): Float? {
                val i = Math.round((ms - side.t0Ms) / side.stepMs).toInt()
                return side.median.getOrNull(i)?.let(::y)
            }
            if (edges) {
                val taken = mutableListOf<ClosedFloatingPointRange<Float>>()
                for (mark in side.edges) edge(mark.name, x(mark.ms), row, lane, level(mark.ms), p, measurer, small, taken)
            }
            if (sounds) {
                // Each sound: a ring on the curve where it rises, a dotted leader down to its name.
                val r = (row.height / 8f).coerceIn(2.5.dp.toPx(), 5.dp.toPx())
                val dots = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))
                var free = row.left
                for (mark in side.sounds) {
                    val cx = x(mark.ms)
                    val cy = level(mark.ms) ?: continue
                    if (cx < row.left || cx > row.right) continue
                    val text = measurer.measure(
                        mark.name,
                        small.copy(color = p.textSecondary, fontStyle = FontStyle.Italic),
                    )
                    // A name that would touch the one before it moves along.
                    val left = max(free, (cx - text.size.width / 2).keptIn(row.left, row.right - text.size.width))
                    free = left + text.size.width + 10.dp.toPx()
                    val centre = left + text.size.width / 2
                    val under = row.bottom + 3.dp.toPx()
                    val leader = Path().apply {
                        moveTo(cx, cy + r)
                        lineTo(cx, row.bottom + 1.dp.toPx())
                        lineTo(centre, under)
                    }
                    drawPath(leader, p.textSecondary, style = Stroke(1.dp.toPx(), pathEffect = dots))
                    drawCircle(p.textSecondary, r, Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
                    drawText(text, topLeft = Offset(left, under - 1.dp.toPx()))
                }
            }
            // The side's facts, in core's words, on a plate of the plot's colour: all four
            // where the row has room for them, else Unlock to Drop alone.
            val names = profiles.factNames
            val lineH = measurer.measure("0", small).size.height
            val all = row.height >= lineH * 4 + 14.dp.toPx()
            val shown = names.indices.filter { i -> i < side.facts.size && (all || names[i] == "Unlock to Drop") }
            if (shown.isNotEmpty()) {
                val nameTexts = shown.map { measurer.measure(names[it], small.copy(color = p.textSecondary)) }
                val valueTexts = shown.map { measurer.measure(side.facts[it], small.copy(color = p.text)) }
                val nameW = nameTexts.maxOf { it.size.width }
                val valueW = valueTexts.maxOf { it.size.width }
                val w = nameW + valueW + 28.dp.toPx()
                val h = lineH * shown.size + 6.dp.toPx()
                val origin = Offset(row.left + 8.dp.toPx(), row.top + 6.dp.toPx())
                drawRoundRect(p.card.copy(alpha = 0.85f), origin, Size(w, h), CornerRadius(4.dp.toPx()))
                shown.indices.forEach { r ->
                    val top = origin.y + 3.dp.toPx() + r * lineH
                    drawText(nameTexts[r], topLeft = Offset(origin.x + 6.dp.toPx(), top))
                    // The values end on one edge, as a column of figures does.
                    drawText(valueTexts[r], topLeft = Offset(origin.x + w - 6.dp.toPx() - valueTexts[r].size.width, top))
                }
            }
        }
        val under = Rect(rows.tock.left, rows.tock.top, rows.tock.right, rows.tock.bottom + rows.foot)
        timeLabels(under, PROFILE_FROM_MS, PROFILE_TO_MS, 2.0, p, measurer, small)
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

/**
 * The Scope: the sound of the latest beats as it came in, drawn over each
 * other, the newest strongest. The beats are picked, windowed, high-passed
 * and scaled by core's side; up to 50 ms the profile's Unlock and Drop
 * mark each row.
 */
@Composable
private fun ScopePlot(scope: ScopeTraces, profiles: Profiles?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    // As the profile's: each word measured once, not at each drawing (DECISIONS 178).
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val small = Type.small()
    Canvas(modifier) {
        val lane = if (scope.marks) 18.dp.toPx() else 4.dp.toPx()
        val fromMs = scope.t0Ms
        val toMs = scope.t0Ms + scope.spanMs
        if (scope.spanMs <= 0.0) return@Canvas
        // Ticks above tocks, or one row from a tick through the beats after it.
        val rows = Rows(this, lane)
        val sides = if (scope.split) {
            listOf(Quad(scope.tick, rows.tick, p.tick, "Tick"), Quad(scope.tock, rows.tock, p.tock, "Tock"))
        } else {
            val whole = Rect(rows.tick.left, rows.tick.top, rows.tick.right, rows.tock.bottom)
            listOf(Quad(scope.tick, whole, p.textSecondary, ""))
        }
        if (!rows.ok) return@Canvas
        for ((traces, row, color, name) in sides) {
            timeGrid(row, fromMs, toMs, scope.gridMs, p)
            val label = measurer.measure(name, small.copy(color = p.ink(color), fontWeight = FontWeight.SemiBold))
            drawText(label, topLeft = Offset(4.dp.toPx(), row.center.y - label.size.height / 2))
            val mid = row.center.y
            drawLine(p.grid, Offset(row.left, mid), Offset(row.right, mid), 1.dp.toPx())
            if (traces.isEmpty()) {
                val none = measurer.measure("No beats yet", small.copy(color = p.textTertiary))
                drawText(none, topLeft = Offset(row.center.x - none.size.width / 2, mid - none.size.height / 2))
                continue
            }
            // Each row to its own loudest sample, which core's side has made the unit.
            val half = row.height * 0.48f
            fun x(ms: Double) = row.left + ((ms - fromMs) / (toMs - fromMs)).toFloat() * row.width
            fun y(v: Int) = mid - (v / scope.units).toFloat() * half
            if (scope.marks) {
                val side: ProfileSide? = if (name == "Tock") profiles?.tock else profiles?.tick
                val taken = mutableListOf<ClosedFloatingPointRange<Float>>()
                for ((edgeName, ms) in listOf("Unlock" to side?.unlockMs, "Drop" to side?.dropMs)) {
                    if (ms != null) edge(edgeName, x(ms), row, lane, null, p, measurer, small, taken)
                }
            }
            clipRect(row.left, row.top, row.right, row.bottom) {
                val count = traces.size
                traces.forEachIndexed { k, t ->
                    if (t.size < 2) return@forEachIndexed
                    // The newest strongest; the older ones fade.
                    val newest = k + 1 == count
                    val alpha = if (newest) 1f else 0.15f + 0.45f * (k + 1) / count
                    val path = Path()
                    if (scope.pairs) {
                        // Each pair is the lowest and the highest of a run of samples: drawn down and up.
                        for (i in 0 until t.size / 2) {
                            val px = x(fromMs + i * scope.stepMs)
                            if (i == 0) path.moveTo(px, y(t[0])) else path.lineTo(px, y(t[2 * i]))
                            path.lineTo(px, y(t[2 * i + 1]))
                        }
                    } else {
                        for (i in t.indices) {
                            val px = x(fromMs + i * scope.stepMs)
                            if (i == 0) path.moveTo(px, y(t[i])) else path.lineTo(px, y(t[i]))
                        }
                    }
                    drawPath(path, color.copy(alpha = alpha), style = Stroke(if (newest) 1.25.dp.toPx() else 1.dp.toPx()))
                }
            }
        }
        timeLabels(rows.tock, fromMs, toMs, scope.gridMs, p, measurer, small)
    }
}
