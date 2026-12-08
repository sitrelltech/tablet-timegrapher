// SPDX-License-Identifier: GPL-3.0-or-later
//
// The position track's fade and wash, the settle band's ink, the time
// axis's steps, a lead folded into the strip's width (`wrap`) and how a
// settle is written as its band narrows are Open Timegrapher's desktop
// app's (`crates/timegrapher-app/src/theme.rs` and `strip.rs`, `wrap` and
// `settle_word_for`, at commit 736b0295b3d8; GPL-3.0-or-later, by Peter
// Hudson and its contributors), typed in or written again here on
// 2026-12-04. NOTICE.md lists what was taken.

package com.sitrelltech.tablettimegrapher.ui.bench

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DoubleState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.Strip
import com.sitrelltech.tablettimegrapher.core.StripOverlay
import com.sitrelltech.tablettimegrapher.core.Unused
import com.sitrelltech.tablettimegrapher.ui.theme.Palette
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** On a still paper, how strongly what is left of the page before is drawn: it is about to be drawn over. */
private const val OLD_PAGE = 0.45f

/**
 * A moving paper is drawn again this often, nanoseconds: twelve times a
 * second. Every drawing moves the whole trace along, so fewer would show as
 * steps; each costs a slow tablet some fifteen thousandths of a second of
 * its processor, and thirty a second took nearly half of one core.
 */
private const val PEN_FRAME_NS = 80_000_000L

/**
 * With no beat to draw, a still paper is drawn again this often,
 * nanoseconds: once a second, so the gap kept clear ahead of the trace
 * still moves on through a silence.
 */
private const val PEN_IDLE_NS = 1_000_000_000L

/** With no beat handed over yet to wait for, the pen looks again after this long, nanoseconds. */
private const val PEN_LOOK_NS = 100_000_000L

/** The least the pen waits before it looks again, nanoseconds: a frame of the screen. */
private const val PEN_LEAST_NS = 16_000_000L

/**
 * The moment the strip is drawn up to while [steady]: it runs on at the
 * sound's own speed, a moment behind what has been heard ([Pen]), so each
 * beat comes onto the paper as that moment reaches it, one by one, as a pen
 * draws. Core hands beats over half a second at a time; drawn as they come,
 * the trace moves in jerks.
 *
 * On a paper kept [still] the strip is drawn again only as the pen reaches
 * a beat ([nextBeat], the first beat after a moment): one drawing for each
 * beat, as a bench timegrapher's trace grows, and none between them, for
 * nothing on the paper changes between them.
 *
 * The pen sleeps until the next drawing is due. Woken for every frame of
 * the screen to see whether one was, it took a slow tablet's main thread
 * sixty turns a second to draw six times.
 *
 * It runs only while the screen is shown (its lifecycle at least started),
 * and joins the sound again when it is shown again. Its sleeps are delays,
 * which the screen's frames do not hold: with the screen off or another app
 * over it, it went on waking a dozen times a second to draw nothing
 * (DECISIONS 167).
 */
@Composable
internal fun rememberPen(heardS: Double, steady: Boolean, still: Boolean, nextBeat: (Double) -> Double?): DoubleState {
    val heard = rememberUpdatedState(heardS)
    val next = rememberUpdatedState(nextBeat)
    val pen = remember { mutableDoubleStateOf(heardS) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(steady, still, lifecycle) {
        if (!steady) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var t = Pen.place(heard.value)
            pen.doubleValue = t
            var last = System.nanoTime()
            var moved = last
            while (true) {
                // The first beat not yet on the paper, and how long until the pen is at it.
                val beat = if (still) next.value(pen.doubleValue) else null
                val wait = when {
                    !still -> PEN_FRAME_NS
                    beat == null -> PEN_LOOK_NS
                    else -> ((beat - t) * 1e9).toLong().coerceIn(PEN_LEAST_NS, PEN_IDLE_NS)
                }
                delay(wait / 1_000_000L)
                val now = System.nanoTime()
                t = Pen.move(t, heard.value, (now - last) / 1e9)
                last = now
                if (!still || (beat != null && t >= beat) || now - moved >= PEN_IDLE_NS) {
                    pen.doubleValue = t
                    moved = now
                }
            }
        }
    }
    return pen
}

// The four values below, the time axis's steps and `wrap` are the desktop
// app's (`crates/timegrapher-app/src/theme.rs` and `strip.rs` at Open
// Timegrapher's commit 736b0295b3d8, GPL-3.0-or-later), typed in here on
// 2026-12-04 so the strip is drawn as its strip is.

/** The position track fades over this long after a settle, seconds (design guide, 11). */
private const val TRACK_FADE_S = 40.0

/** The plot behind the beats takes the track at this much of its strength. */
private const val TRACK_WASH = 1f / 6f

/** Words on the solid teal of a settle band: dark in both themes. */
private val SettleInk = Color(0xFF062B26)

/** Steps for a time axis, seconds: whole seconds, minutes and hours. */
private val TimeSteps = doubleArrayOf(
    0.1, 0.2, 0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0, 900.0, 1800.0, 3600.0, 7200.0,
)

/** A lead folded into the strip's width: a beat that runs off one edge comes back at the other. */
internal fun wrap(x: Double, half: Double): Double {
    val w = 2 * half
    return ((x + half) % w + w) % w - half
}

/** A time along an axis: "0:30", "12:05", "1:02:00"; tenths under a second's step. */
internal fun axisTime(t: Double, step: Double): String {
    val total = max(t, 0.0)
    val h = (total / 3600).toInt()
    val m = ((total % 3600) / 60).toInt()
    val s = total % 60
    val seconds = if (step < 1.0) String.format(Locale.ROOT, "%04.1f", s) else String.format(Locale.ROOT, "%02d", s.toInt())
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%s", h, m, seconds) else "$m:$seconds"
}

/** A width's half in ms as its axis writes it: "+5.0", "−1.25". */
private fun leadLabel(ms: Double): String {
    val text = if (abs(ms * 10 - Math.round(ms * 10)) < 1e-9) {
        String.format(Locale.ROOT, "%.1f", abs(ms))
    } else {
        String.format(Locale.ROOT, "%.2f", abs(ms))
    }
    return (if (ms < 0) "−" else "+") + text
}

/**
 * The paper strip: each beat a dot, Tick and Tock in their colours, drawn
 * by how early or late it came against a steady beat. A watch that gains
 * climbs; one that loses falls; the gap between the two rows is the beat
 * error, the unlock's or the drop's as the bridge was asked to set the
 * rows. The beats, their leads and their sides are core's; this only
 * places them.
 *
 * Above the plot runs the position track: one stretch per position, solid
 * while the watch settles, then fading to a steady level.
 *
 * The paper moves under the newest beat, or with [still] keeps still while
 * the trace is drawn across it and starts again from the first edge
 * ([PaperTime]).
 */
@Composable
fun PaperStrip(
    snapshot: Snapshot?,
    halfWidthMs: Double,
    spanS: Double,
    across: Boolean,
    rateLine: Boolean,
    modifier: Modifier = Modifier,
    /** The keys of the readings to draw over the strip, each on its own scale. */
    overlays: Set<String> = emptySet(),
    /** Keep the paper still: the trace is drawn across it and starts again from the first edge. */
    still: Boolean = false,
    /** While listening, draw beat by beat with a pen that moves steadily a moment behind the sound. */
    smooth: Boolean = false,
    /** Draw a line through the middle of each row, its beats standing back behind it. */
    lines: Boolean = false,
    /**
     * Draw the position track along the strip and its wash behind the beats. Without them the paper
     * has only its grid and the beats on it, and a change of position is a thin line across it.
     */
    track: Boolean = true,
    /**
     * Write the scale the beats are placed on beside the paper: Early, Late, and the milliseconds
     * of its marks. Without it the paper has that room too, and its lines are read as a bench
     * timegrapher's are, by their slope and the gap between them; the marks stay as lines.
     */
    scale: Boolean = true,
) {
    val p = LocalPalette.current
    // The axes' words are measured on every frame the pen moves: enough are kept to measure each once.
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val heardS = snapshot?.recordedS ?: 0.0
    val steady = smooth && snapshot?.listening == true
    // What the beats come to on the paper is worked out for each snapshot, not for each move of the pen,
    // and the rows' middles only for a line through each row (DECISIONS 160).
    val rows = remember(snapshot?.strip, snapshot?.test?.unused, lines) {
        val strip = snapshot?.strip ?: return@remember StripRows.EMPTY
        val notUsed = snapshot.test?.unused.orEmpty().filter { !it.settling }
        StripRows(
            strip.beats.time, strip.beats.leadMs, strip.beats.side,
            cuts = (strip.breaks + strip.moves.map { it.atS } + strip.settles.mapNotNull { it.getOrNull(1) }).toDoubleArray(),
            faintSpans = strip.settles.filter { it.size >= 2 }.map { it[0] to it[1] } + notUsed.map { it.fromS to it.toS },
            periodS = strip.periodS,
            lines = lines,
        )
    }
    // One for the strip, kept from snapshot to snapshot: its arrays grow only as the beats outgrow them.
    val ink = remember { BeatInk() }
    val pen = rememberPen(heardS, steady, still, rows::after)
    val small = Type.small()
    val heading = Type.heading()
    val secondary = Type.secondary()
    val rate = remember(snapshot) {
        snapshot?.reading?.get("rate_s_per_day")?.jsonPrimitive?.doubleOrNull
    }
    // What the rate line is laid through, worked out for each snapshot too.
    val fit = remember(snapshot?.strip, rate, rateLine) {
        val strip = snapshot?.strip
        if (!rateLine || rate == null || strip == null) return@remember null
        val cuts = strip.breaks + strip.moves.map { it.atS } + strip.settles.mapNotNull { it.getOrNull(1) }
        RateFit(strip.beats.time, strip.beats.leadMs, cuts, rate)
    }
    // What lies under the beats (the grid and its words) changes on a still paper with no position
    // track only as the pen passes a mark of the time axis: it goes by the pen's whole seconds, so it
    // is not drawn again for every beat.
    val underTo = remember(pen, still, track) {
        derivedStateOf { if (still && !track) floor(pen.doubleValue) else pen.doubleValue }
    }
    val strip = snapshot?.strip ?: EmptyStrip
    val marks = remember(strip, track) { breakMarks(strip, track) }
    // The paper and where things go on it, for the moment it is drawn up to.
    fun DrawScope.laidOut(drawnTo: Double): Pair<Geometry, List<OverlayScale>> {
        // Each overlay's axis takes a column right of the strip lying across, or a row above it upright.
        val drawn = strip.overlays.filter { it.key in overlays && it.scale.size >= 3 && it.scale[1] > it.scale[0] }
        val scales = drawn.map { o ->
            OverlayScale(o, overlayColor(p, o.key), overlayInk(p, o.key), measurer, small, this)
        }
        val g = Geometry(
            this, across, drawnTo, spanS, halfWidthMs,
            columns = scales.map { it.column },
            header = scales.maxOfOrNull { it.header } ?: 0f,
            rows = scales.size,
            still = still,
            hasTrack = track,
            hasScale = scale,
        )
        return g to scales
    }
    // Two sheets, each kept by the screen as its own picture: the paper with its grid, and over it
    // the trace. A beat added to the trace then costs the drawing of the trace alone.
    Box(modifier) {
        Canvas(Modifier.matchParentSize().graphicsLayer()) {
            // Read here, so the pen passing a second draws this sheet again and nothing else.
            val (g, scales) = laidOut(if (steady) underTo.value else heardS)
            // A strip given no room for its paper (a pane squeezed small) draws nothing.
            if (g.plot.width <= 0f || g.plot.height <= 0f) return@Canvas
            val unused = snapshot?.test?.unused.orEmpty().filter { !it.settling }
            if (track) drawTrackAndWash(g, strip, p, measurer, small)
            drawUnused(g, unused, p, measurer, small)
            drawGrid(g, p, measurer, small)
            scales.forEachIndexed { i, s -> drawOverlayScale(g, i, s, p) }
            // With nothing to draw, say why, in the words the cards use.
            val unheard = snapshot?.cards?.unheard
            if (strip.beats.size == 0) {
                val title = unheard?.title ?: "Not Listening"
                val text = unheard?.text?.substringBefore("\n\n").orEmpty()
                val t = measurer.measure(title, heading.copy(color = p.textSecondary))
                val wide = (g.plot.width * 0.7f).toInt().coerceAtLeast(100)
                val b = measurer.measure(
                    text,
                    secondary.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = wide),
                )
                val top = g.plot.center.y - (t.size.height + b.size.height + 6.dp.toPx()) / 2
                drawText(t, topLeft = Offset(g.plot.center.x - t.size.width / 2, top))
                drawText(b, topLeft = Offset(g.plot.center.x - b.size.width / 2, top + t.size.height + 6.dp.toPx()))
            }
        }
        Canvas(Modifier.matchParentSize().graphicsLayer()) {
            // Read here, so a move of the pen draws the trace again and nothing else.
            val (g, scales) = laidOut(if (steady) pen.doubleValue else heardS)
            if (g.plot.width <= 0f || g.plot.height <= 0f) return@Canvas
            clipRect(g.plot.left, g.plot.top, g.plot.right, g.plot.bottom) {
                drawBreaks(g, marks, p)
                drawBeats(g, rows, ink, strip.periodS, p, lines)
                // Over the beats, as the desktop's strip draws them: the overlays, then the rate line.
                for (s in scales) drawOverlayLine(g, s)
                if (fit != null) drawRateLine(g, fit, ink, p)
            }
            drawKey(g, p, measurer, small)
        }
    }
}

/**
 * This value kept between [lo] and [hi], or [lo] where there is less room than nothing (a label
 * larger than the plot it stands by), where `coerceIn` would throw while the screen is drawn.
 */
internal fun Float.keptIn(lo: Float, hi: Float): Float = if (hi < lo) lo else coerceIn(lo, hi)

/** A strip with nothing on it, for before a take. */
private val EmptyStrip = Strip()

/** The colour an overlay's line is drawn in: its reading's, the drop's beat error fainter. */
private fun overlayColor(p: Palette, key: String): Color = when (key) {
    "rate" -> p.rate
    "amplitude" -> p.amplitude
    "beat_error_drop" -> p.beatError.copy(alpha = 0.6f)
    else -> p.beatError
}

/**
 * The colour an overlay axis's words are written in: the reading's own,
 * or darker where that is too faint for small text (beat error's amber in
 * light mode), as the desktop's axis ink.
 */
private fun overlayInk(p: Palette, key: String): Color {
    val own = when (key) {
        "rate" -> p.rate
        "amplitude" -> p.amplitude
        else -> p.beatError
    }
    return if (p.ink(own) == own) overlayColor(p, key) else Color(own.red * 0.7f, own.green * 0.7f, own.blue * 0.7f)
}

/** How tall an overlay's axis row above an upright strip is: its name over its unit and numbers. */
private const val SCALE_ROW_DP = 38f

/** An overlay with its axis measured: its words, its numbers, and how wide its column is. */
private class OverlayScale(
    val overlay: StripOverlay,
    val color: Color,
    ink: Color,
    measurer: TextMeasurer,
    small: TextStyle,
    scope: DrawScope,
) {
    val lo = overlay.scale[0]
    val hi = overlay.scale[1]
    val name = measurer.measure(overlay.short, small.copy(color = ink))
    val unit = measurer.measure(overlay.unitLine, small.copy(color = ink))
    val numbers = overlay.ticks.map { it.v to measurer.measure(it.text, small.copy(color = ink)) }
    private val d = scope.density

    /** Its column right of the strip: its widest word or number, the tick, and the room before it. */
    val column: Float = max(
        max(name.size.width, unit.size.width).toFloat(),
        4f * d + 2f * d + (numbers.maxOfOrNull { it.second.size.width } ?: 0),
    ) + 8f * d

    /** How far above the top of a strip lying across its unit starts: clear of the top number, half of which is above. */
    val unitAbove: Float = (numbers.firstOrNull()?.second?.size?.height ?: 0) / 2f + unit.size.height

    /** How far above it the name over the unit starts: the room the strip leaves above itself for them. */
    val header: Float = unitAbove + name.size.height * 0.86f

    /** Where [v] on this scale falls across the strip, in ms: the scale's ends at the strip's edges. */
    fun ms(v: Double, half: Double): Double = -half + (v - lo) / (hi - lo) * 2 * half
}

/** Where things go: the plot, the track beside it, and how time and lead map to points. */
private class Geometry(
    scope: DrawScope,
    val across: Boolean,
    recordedS: Double,
    val spanS: Double,
    val half: Double,
    /** Each overlay axis's column right of a strip lying across. */
    val columns: List<Float> = emptyList(),
    /** How far above a strip lying across the overlay axes' names and units reach ([OverlayScale.header]). */
    header: Float = 0f,
    /** How many overlay axes take a row above an upright strip. */
    rows: Int = 0,
    /** Whether the paper keeps still and the trace is drawn across it. */
    still: Boolean = false,
    /** Whether the position track is drawn: without it the plot has its room. */
    hasTrack: Boolean = true,
    /** Whether the lead's scale is written beside the plot: without it the plot has its room. */
    val hasScale: Boolean = true,
) {
    val size: Size = scope.size
    private val d = scope.density
    private fun dp(v: Float) = v * d

    val trackThick = if (hasTrack) dp(18f) else 0f
    val plot: Rect
    val track: Rect

    /** Where each moment of the take lies along the paper. */
    val time = PaperTime(recordedS, spanS, still)

    init {
        // The room between the track and the plot; with no track, what keeps the top mark's number clear.
        val under = if (hasTrack) dp(4f) else 0f
        if (across) {
            // The lead's scale is written left of the strip; without it, the room the right has.
            val left = if (hasScale) dp(56f) else dp(12f)
            // The overlay axes stand right of the strip, each in its column, its name and
            // unit over its top number: the strip starts a line lower to give them room, and
            // lower still where their words need more (no track above it, or larger text).
            // The track moves down with it. A fixed line let the words run off the top
            // (DECISIONS 164).
            val above = (if (hasTrack) dp(2f) else dp(8f)) + trackThick + under
            val lift = if (columns.isEmpty()) 0f else max(dp(14f), header + dp(2f) - above)
            val top = above + lift
            val right = if (columns.isEmpty()) dp(12f) else columns.sum() + dp(4f)
            plot = Rect(left, top, size.width - right, size.height - dp(24f))
            track = Rect(plot.left, dp(2f) + lift, plot.right, dp(2f) + lift + trackThick)
        } else {
            val left = dp(56f) + trackThick + under
            // The lead's scale is written above the strip, and the overlay axes lie above that,
            // each in its row.
            val top = (if (hasScale) dp(22f) else dp(8f)) + dp(SCALE_ROW_DP) * rows
            plot = Rect(left, top, size.width - dp(12f), size.height - dp(6f))
            track = Rect(dp(56f), plot.top, dp(56f) + trackThick, plot.bottom)
        }
    }

    fun point(t: Double, ms: Double): Offset = at(time.along(t), ms)

    /** The point at [t], [ms] early, on the page before if [old], else on the page being drawn. */
    fun pointOn(t: Double, ms: Double, old: Boolean): Offset = at(time.alongOn(t, old), ms)

    /** The point [a] of the way along the paper, from its first edge (0) to its far one (1), [ms] early. */
    fun at(a: Float, ms: Double): Offset {
        val c = (ms / half).toFloat()
        return if (across) {
            // Early is up.
            Offset(plot.left + a * plot.width, plot.center.y - c * plot.height / 2)
        } else {
            // The paper runs down, and early is to the right.
            Offset(plot.center.x + c * plot.width / 2, plot.top + a * plot.height)
        }
    }

    /** The whole width of [within] over the times [t0, t1], which lie on one page of the paper. */
    fun span(t0: Double, t1: Double, within: Rect): Rect {
        val (a0, a1) = time.ends(t0, t1)
        return if (across) {
            Rect(plot.left + a0 * plot.width, within.top, plot.left + a1 * plot.width, within.bottom)
        } else {
            Rect(within.left, plot.top + a0 * plot.height, within.right, plot.top + a1 * plot.height)
        }
    }

    val alongLength: Float get() = if (across) plot.width else plot.height
}

/** One position's stretch of the take: its start, its end, where its settle ends, and its name. */
internal class Stretch(val from: Double, val to: Double, val settled: Double, val label: String)

/**
 * Each position's stretch of the take, settled at the latest end of any settle reaching into it,
 * as the desktop's track has it (its `settled_from`): one begun at its move, one begun before it
 * (a move made while the last still settled), and one begun inside it with no move (Restart or
 * Resume in a Positions Test, which settles the watch again where it is). Only a settle begun at
 * the move was taken (DECISIONS 161).
 */
internal fun stretches(strip: Strip, end: Double): List<Stretch> = strip.moves.mapIndexed { i, m ->
    val to = strip.moves.getOrNull(i + 1)?.atS ?: (end + 1)
    val settled = strip.settles
        .filter { it.size >= 2 && it[0] < to && it[1] > m.atS }
        .fold(m.atS) { s, settle -> max(s, min(settle[1], to)) }
    Stretch(m.atS, to, settled, m.label)
}

/** How strongly the track shows the position at [t]: solid through the settle, then fading to its floor. */
private fun density(t: Double, settled: Double, track: List<Float>): Float {
    if (t < settled) return track[0]
    val f = ((t - settled) / TRACK_FADE_S).coerceIn(0.0, 1.0).toFloat()
    return track[1] + (track[2] - track[1]) * f
}

private fun DrawScope.fillAlong(g: Geometry, within: Rect, t0: Double, t1: Double, c0: Color, c1: Color) {
    val r = g.span(t0, t1, within)
    if (r.width <= 0f || r.height <= 0f) return
    val brush = if (g.across) {
        Brush.horizontalGradient(listOf(c0, c1), r.left, r.right)
    } else {
        Brush.verticalGradient(listOf(c0, c1), r.top, r.bottom)
    }
    drawRect(brush, r.topLeft, r.size)
}

private fun DrawScope.drawTrackAndWash(g: Geometry, strip: Strip, p: Palette, measurer: TextMeasurer, small: TextStyle) {
    // An unmarked track, so the row is there whether or not a take is.
    drawRect(p.control.copy(alpha = 0.5f), g.track.topLeft, g.track.size)
    for (s in stretches(strip, g.time.newest)) for ((a, b) in g.time.pieces(s.from, s.to)) {
        val teal = p.positions
        for ((within, strength) in listOf(g.track to 1f, g.plot to TRACK_WASH)) {
            // Solid while the watch settles.
            if (s.settled > a) {
                val c = teal.copy(alpha = density(a, s.settled, p.track) * strength)
                fillAlong(g, within, a, min(s.settled, b), c, c)
            }
            // Then the fade, then the floor.
            val fadeFrom = max(a, s.settled)
            val fadeTo = min(b, s.settled + TRACK_FADE_S)
            if (fadeTo > fadeFrom) {
                fillAlong(
                    g, within, fadeFrom, fadeTo,
                    teal.copy(alpha = density(fadeFrom, s.settled, p.track) * strength),
                    teal.copy(alpha = density(fadeTo, s.settled, p.track) * strength),
                )
            }
            if (b > fadeTo && b > s.settled + TRACK_FADE_S) {
                val c = teal.copy(alpha = p.track[2] * strength)
                fillAlong(g, within, max(fadeFrom, s.settled + TRACK_FADE_S), b, c, c)
            }
        }
        val whole = g.span(a, b, g.track)
        // A thin line marks each change, where the piece begins with it, across the track and the
        // paper whichever way the paper runs. It was drawn only on a strip lying across, and one
        // running down showed none (DECISIONS 166).
        if (a == s.from && s.from > g.time.oldest) {
            if (g.across) {
                drawLine(p.axis, Offset(whole.left, g.track.top), Offset(whole.left, g.plot.bottom), 1.dp.toPx())
            } else {
                drawLine(p.axis, Offset(g.track.left, whole.top), Offset(g.plot.right, whole.top), 1.dp.toPx())
            }
        }
        if (!g.across) continue
        // The settle band is named by a word that fits it; the position's
        // name starts after the band, on a plate of the card's colour.
        val settleEnd = min(s.settled, b)
        // With the settle over before this piece begins, the band is nothing at its start.
        val band = if (settleEnd > a) g.span(a, settleEnd, g.track) else Rect(whole.left, whole.top, whole.left, whole.bottom)
        val word = when {
            band.width >= 64.dp.toPx() -> "Settling"
            band.width >= 28.dp.toPx() -> "STL"
            band.width >= 12.dp.toPx() -> "S"
            else -> null
        }
        if (word != null) {
            val w = measurer.measure(word, small.copy(color = SettleInk, fontWeight = FontWeight.SemiBold))
            drawText(w, topLeft = Offset(band.center.x - w.size.width / 2, band.center.y - w.size.height / 2))
        }
        val name = measurer.measure(s.label, small.copy(color = p.text))
        val x = band.right + 3.dp.toPx()
        val room = whole.right - x
        if (name.size.width + 8.dp.toPx() <= room) {
            val plate = Rect(x, g.track.top + 1.dp.toPx(), x + name.size.width + 8.dp.toPx(), g.track.bottom - 1.dp.toPx())
            drawRoundRect(p.card, plate.topLeft, plate.size, CornerRadius(3.dp.toPx()))
            drawText(name, topLeft = Offset(plate.left + 4.dp.toPx(), plate.center.y - name.size.height / 2))
        }
    }
}

private fun DrawScope.drawGrid(g: Geometry, p: Palette, measurer: TextMeasurer, small: TextStyle) {
    val hair = 1.dp.toPx()
    val label = small.copy(color = p.textSecondary)
    // Across the paper: the centre line, and half way to each edge.
    val marks = listOf(g.half / 2, 0.0, -g.half / 2)
    // A short strip (a small pane, or large text) names only the marks it has room for.
    val line = measurer.measure("0", label).size.height
    val roomy = !g.across || g.plot.height >= line * 5.6f
    val some = !g.across || g.plot.height >= line * 3.4f
    for (ms in marks) {
        val a = g.at(0f, ms)
        val b = g.at(1f, ms)
        drawLine(if (ms == 0.0) p.axis else p.grid, a, b, hair)
        if (!g.hasScale || (ms != 0.0 && !roomy)) continue
        val text = if (ms == 0.0) "0 ms" else leadLabel(ms)
        val t = measurer.measure(text, label)
        if (g.across) {
            drawText(t, topLeft = Offset(g.plot.left - t.size.width - 8.dp.toPx(), a.y - t.size.height / 2))
        } else {
            drawText(t, topLeft = Offset(a.x - t.size.width / 2, g.plot.top - t.size.height - 3.dp.toPx()))
        }
    }
    // Which way is early: written with the scale, and not without it.
    if (g.hasScale) {
        val early = measurer.measure("Early", label)
        val late = measurer.measure("Late", label)
        if (g.across) {
            if (some) {
                drawText(early, topLeft = Offset(g.plot.left - early.size.width - 8.dp.toPx(), g.plot.top))
                drawText(late, topLeft = Offset(g.plot.left - late.size.width - 8.dp.toPx(), g.plot.bottom - late.size.height))
            }
        } else {
            drawText(late, topLeft = Offset(g.plot.left, g.plot.top - late.size.height - 3.dp.toPx()))
            drawText(early, topLeft = Offset(g.plot.right - early.size.width, g.plot.top - early.size.height - 3.dp.toPx()))
        }
    }
    // Along the paper: time, at steps far enough apart for every label to show.
    val pxPerSecond = g.alongLength / g.spanS
    val least = if (g.across) 84.dp.toPx() else 44.dp.toPx()
    val step = TimeSteps.firstOrNull { it * pxPerSecond >= least } ?: TimeSteps.last()
    // A still paper's marks stay where they are, each with the time of what is drawn
    // there: ahead of the newest beat that is the page before's, written fainter.
    val fainter = small.copy(color = p.textSecondary.copy(alpha = p.textSecondary.alpha * 0.6f))
    val page = g.time.page
    var t = floor(page / step) * step
    while (t <= page + g.spanS + 1e-9) {
        if (t >= page - 1e-9) {
            val (shown, old) = g.time.timeAt(t - page)
            val at = g.at(((t - page) / g.spanS).toFloat(), 0.0)
            val text = measurer.measure(axisTime(shown, step), if (old) fainter else label)
            // A label longer than the paper it would stand by is left out: there is no room for it.
            if (g.across) {
                drawLine(p.grid, Offset(at.x, g.plot.top), Offset(at.x, g.plot.bottom), hair)
                if (text.size.width <= g.plot.width) {
                    val x = (at.x - text.size.width / 2).keptIn(g.plot.left, g.plot.right - text.size.width)
                    drawText(text, topLeft = Offset(x, g.plot.bottom + 5.dp.toPx()))
                }
            } else {
                drawLine(p.grid, Offset(g.plot.left, at.y), Offset(g.plot.right, at.y), hair)
                if (text.size.height <= g.plot.height) {
                    val y = (at.y - text.size.height / 2).keptIn(g.plot.top, g.plot.bottom - text.size.height)
                    drawText(text, topLeft = Offset(4.dp.toPx(), y))
                }
            }
        }
        t += step
    }
    // The edges the axes run along.
    drawLine(p.axis, g.plot.bottomLeft, g.plot.topLeft, hair)
    drawLine(p.axis, g.plot.bottomLeft, g.plot.bottomRight, hair)
}

/**
 * Where the strip marks a break: each break, and with no position track each change of position
 * too, as a break is; with the track, none it marks already. Worked out once for each snapshot.
 */
private fun breakMarks(strip: Strip, track: Boolean): DoubleArray {
    if (!track) return (strip.breaks + strip.moves.map { it.atS }).distinct().toDoubleArray()
    return strip.breaks.filterNot { b ->
        strip.moves.any { abs(it.atS - b) < 1e-6 } || strip.settles.any { it.size >= 2 && abs(it[1] - b) < 1e-6 }
    }.toDoubleArray()
}

private fun DrawScope.drawBreaks(g: Geometry, marks: DoubleArray, p: Palette) {
    for (b in marks) {
        if (b <= g.time.oldest || b >= g.time.newest) continue
        val r = g.span(b, b, g.plot)
        if (g.across) {
            drawLine(p.axis, Offset(r.left, g.plot.top), Offset(r.left, g.plot.bottom), 1.dp.toPx())
        } else {
            drawLine(p.axis, Offset(g.plot.left, r.top), Offset(g.plot.right, r.top), 1.dp.toPx())
        }
    }
}

/**
 * An overlay's axis: a line in the reading's colour with a tick and a
 * number at each round step, under its short name and its unit. Right of
 * a strip lying across; above an upright one. It has no grid lines: the
 * strip's grid is the beats'.
 */
private fun DrawScope.drawOverlayScale(g: Geometry, i: Int, s: OverlayScale, p: Palette) {
    val hair = 1.dp.toPx()
    val tick = 4.dp.toPx()
    if (g.across) {
        val x = g.plot.right + 8.dp.toPx() + g.columns.take(i).sum()
        val at = { v: Double -> g.at(1f, s.ms(v, g.half)).y }
        drawLine(s.color, Offset(x, g.plot.top), Offset(x, g.plot.bottom), hair)
        var last = Float.POSITIVE_INFINITY
        for ((v, text) in s.numbers) {
            val y = at(v)
            drawLine(s.color, Offset(x, y), Offset(x + tick, y), hair)
            // Numbers too close to stand apart: every other one.
            if (abs(last - y) > text.size.height + 1.dp.toPx()) {
                drawText(text, topLeft = Offset(x + tick + 2.dp.toPx(), y - text.size.height / 2))
                last = y
            }
        }
        // The unit just clear of the top number, the name over it.
        val unitTop = g.plot.top - s.unitAbove
        drawText(s.unit, topLeft = Offset(x, unitTop))
        drawText(s.name, topLeft = Offset(x, unitTop - s.name.size.height * 0.86f))
    } else {
        val row = SCALE_ROW_DP.dp.toPx()
        val top = 22.dp.toPx() + row * i - 20.dp.toPx()
        val y = top + row - 2.dp.toPx()
        val at = { v: Double -> g.at(1f, s.ms(v, g.half)).x }
        drawText(s.name, topLeft = Offset(g.plot.left, top))
        drawText(s.unit, topLeft = Offset(g.plot.left, top + s.name.size.height * 0.9f))
        drawLine(s.color, Offset(g.plot.left, y), Offset(g.plot.right, y), hair)
        // The near end's number would sit under the name, so it is left out.
        var taken = g.plot.left + max(s.name.size.width, s.unit.size.width)
        for ((v, text) in s.numbers) {
            val x = at(v)
            drawLine(s.color, Offset(x, y), Offset(x, y - tick), hair)
            val left = min(x - text.size.width / 2, g.plot.right - text.size.width)
            if (left > taken + 4.dp.toPx()) {
                drawText(text, topLeft = Offset(left, y - tick - text.size.height))
                taken = left + text.size.width
            }
        }
    }
}

/**
 * An overlay's line: each unbroken run of its readings, scaled across the
 * strip, as far as the pen. On a still paper a run stops at the turn of the
 * page and at the gap ahead of the newest beat, and what is left of the
 * page before is drawn fainter.
 */
private fun DrawScope.drawOverlayLine(g: Geometry, s: OverlayScale) {
    val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
        width = 1.6.dp.toPx(),
        cap = androidx.compose.ui.graphics.StrokeCap.Round,
        join = androidx.compose.ui.graphics.StrokeJoin.Round,
    )
    for (run in s.overlay.runs) {
        var path = androidx.compose.ui.graphics.Path()
        var points = 0
        var pathOld = false
        fun end() {
            if (points > 1) drawPath(path, if (pathOld) s.color.copy(alpha = s.color.alpha * OLD_PAGE) else s.color, style = stroke)
            path = androidx.compose.ui.graphics.Path()
            points = 0
        }
        for (point in run) {
            if (point.size < 2) continue
            val t = point[0]
            // A moving paper's line runs in from before its oldest edge; a still one has no such edge.
            // Either ends at the pen.
            if (t > g.time.linesEnd || (g.time.still && !g.time.shows(t))) {
                end()
                continue
            }
            val old = g.time.old(t)
            if (points > 0 && old != pathOld) end()
            val at = g.point(t, s.ms(point[1], g.half))
            if (points == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
            pathOld = old
            points++
        }
        end()
    }
}

/**
 * The time a Positions Test did not use (waiting to be turned, a
 * measurement given up, before the test): hatched over the plot, and
 * named on the track where the strip has one, as the desktop's strip
 * marks it.
 */
private fun DrawScope.drawUnused(g: Geometry, unused: List<Unused>, p: Palette, measurer: TextMeasurer, small: TextStyle) {
    for (u in unused) for ((a, b) in g.time.pieces(u.fromS, u.toS)) {
        val over = g.span(a, b, g.plot)
        // The position's wash goes: this time is in no reading.
        drawRect(p.card, over.topLeft, over.size)
        clipRect(over.left, over.top, over.right, over.bottom) {
            val step = 7.dp.toPx()
            val reach = over.height + over.width
            var x = over.left - over.height
            while (x < over.left + reach) {
                drawLine(p.text.copy(alpha = 0.10f), Offset(x, over.bottom), Offset(x + over.height, over.top), 1.dp.toPx())
                x += step
            }
        }
        // Named on the track, where there is one: with none it was written over the top of the
        // paper (DECISIONS 165).
        if (!g.across || g.trackThick == 0f) continue
        val on = g.span(a, b, g.track)
        drawRect(p.control, on.topLeft, on.size)
        val name = listOf(u.label, "Not Used")
            .map { measurer.measure(it, small.copy(color = p.textSecondary)) }
            .firstOrNull { it.size.width + 8.dp.toPx() <= on.width }
        if (name != null) drawText(name, topLeft = Offset(on.left + 4.dp.toPx(), on.center.y - name.size.height / 2))
    }
}

/** The beats of one colour and strength, to be drawn in one go: x and y by turns. */
private class Dots {
    var xy = FloatArray(0)
        private set
    var count = 0

    fun add(at: Offset) {
        // More beats than there is room for: twice the room, kept for the snapshots after.
        if (count + 2 > xy.size) xy = xy.copyOf(max(2 * xy.size, 64))
        xy[count++] = at.x
        xy[count++] = at.y
    }
}

/** The pieces of one line of one strength, to be drawn in one go: each its two ends, x and y by turns. */
private class Segments {
    var xy = FloatArray(0)
        private set
    var count = 0

    fun add(from: Offset, to: Offset) {
        // More pieces than there is room for: twice the room, kept for the snapshots after.
        if (count + 4 > xy.size) xy = xy.copyOf(max(2 * xy.size, 64))
        xy[count++] = from.x
        xy[count++] = from.y
        xy[count++] = to.x
        xy[count++] = to.y
    }
}

/**
 * What the beats are drawn with, kept from frame to frame and from snapshot to snapshot so that
 * drawing them makes nothing to throw away. It was made anew for each snapshot, with room for
 * all its beats; each array now grows only when there are more to draw than it holds
 * (DECISIONS 160).
 */
private class BeatInk {
    /** By side, then whether faint, then whether on the page before. */
    val dots = Array(8) { Dots() }

    /** By side, then whether on the page before. */
    val lines = Array(4) { Segments() }

    /** The rate line's pieces: on the page being drawn, then on the page before. */
    val rate = Array(2) { Segments() }
    val paint = android.graphics.Paint().apply {
        isAntiAlias = true
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
    }
}

/**
 * The beats: each a dot, and with [lines] a line through the middle of
 * each row ([StripRows]), the dots standing back behind it. The dots of one
 * colour go to the screen in one call, not one call each: on a slow tablet
 * a call for every beat was most of the cost of a frame.
 */
private fun DrawScope.drawBeats(g: Geometry, rows: StripRows, ink: BeatInk, periodS: Double?, p: Palette, lines: Boolean) {
    // Beats close together along the paper are drawn finer, so a long
    // strip's rows read as two thin lines and not as a band.
    val apart = periodS?.let { (g.alongLength / g.spanS * it).toFloat() } ?: Float.MAX_VALUE
    var radius = (apart * 0.45f).coerceIn(0.9.dp.toPx(), 2.dp.toPx())
    if (lines) radius = max(radius * 0.7f, 0.8.dp.toPx())
    for (d in ink.dots) d.count = 0
    for (i in 0 until rows.size) {
        val t = rows.time[i]
        // Nothing ahead of the pen: a beat is drawn when the pen reaches it.
        if (!g.time.shows(t) || t > g.time.now) continue
        val at = g.point(t, wrap(rows.lead[i].toDouble(), g.half))
        val which = (if (rows.side[i].toInt() == 0) 0 else 4) + (if (rows.faint[i]) 2 else 0) + (if (g.time.old(t)) 1 else 0)
        ink.dots[which].add(at)
    }
    drawIntoCanvas { canvas ->
        ink.paint.strokeWidth = 2 * radius
        for (which in ink.dots.indices) {
            val d = ink.dots[which]
            if (d.count == 0) continue
            val color = if (which < 4) p.tick else p.tock
            // Beats heard while the watch settles are drawn faint: they are not read. So is
            // what is left of a still paper's page before, and every beat behind a row's line.
            val strength = (if (lines) 0.4f else 1f) * (if (which and 2 != 0) 0.35f else 1f) * (if (which and 1 != 0) OLD_PAGE else 1f)
            ink.paint.color = color.copy(alpha = color.alpha * strength).toArgb()
            canvas.nativeCanvas.drawPoints(d.xy, 0, d.count, ink.paint)
        }
    }
    if (lines) drawRowLines(g, rows, ink, p)
}

/**
 * Each row's line, through the middle of its beats ([StripRows.middle]).
 * It ends where the beats do: at a break, a move or a settle, at the pen,
 * where the row folds over an edge of the paper, and on a still paper at
 * the turn of the page, the page before's being fainter.
 *
 * A line goes to the screen as its straight pieces, all of one colour in
 * one call. Drawn as one curved path, each was first made into a picture
 * of itself off the screen, anew for every beat added to it: on a slow
 * tablet, the dearest thing on the strip.
 */
private fun DrawScope.drawRowLines(g: Geometry, rows: StripRows, ink: BeatInk, p: Palette) {
    for (s in ink.lines) s.count = 0
    for (side in 0..1) {
        var last: Offset? = null
        var lastOld = false
        var lastRun = -1
        var lastWrapped = 0.0
        for (i in 0 until rows.size) {
            if (rows.side[i].toInt() != side) continue
            val t = rows.time[i]
            val middle = rows.middle[i]
            if (middle.isNaN() || !g.time.shows(t) || t > g.time.now) {
                last = null
                continue
            }
            val wrapped = wrap(middle.toDouble(), g.half)
            val old = g.time.old(t)
            val at = g.point(t, wrapped)
            val from = last
            if (from != null && rows.run[i] == lastRun && old == lastOld && abs(wrapped - lastWrapped) <= g.half) {
                ink.lines[2 * side + (if (old) 1 else 0)].add(from, at)
            }
            last = at
            lastOld = old
            lastRun = rows.run[i]
            lastWrapped = wrapped
        }
    }
    drawIntoCanvas { canvas ->
        ink.paint.strokeWidth = 2.dp.toPx()
        // The pieces meet squarely. A piece with square ends is a plain four-cornered shape to
        // the screen; one with round ends is a shape it must first work out, for every piece of
        // every drawing. A row turns so little from one beat to the next that the joins don't show;
        // and round ends on the page before's line, which is seen through, would lie over each
        // other and show as a dot at every join.
        ink.paint.strokeCap = android.graphics.Paint.Cap.BUTT
        for (which in ink.lines.indices) {
            val s = ink.lines[which]
            if (s.count == 0) continue
            val color = if (which < 2) p.tick else p.tock
            val old = which and 1 != 0
            ink.paint.color = (if (old) color.copy(alpha = color.alpha * OLD_PAGE) else color).toArgb()
            canvas.nativeCanvas.drawLines(s.xy, 0, s.count, ink.paint)
        }
        ink.paint.strokeCap = android.graphics.Paint.Cap.ROUND
    }
}

/**
 * The line a watch at the reading's rate draws: core's rate as a slope,
 * laid through the newest stretch's beats on the paper ([RateFit]). It goes
 * to the screen as its straight pieces ([foldedLine]), those of one
 * strength in one call.
 */
private fun DrawScope.drawRateLine(g: Geometry, fit: RateFit, ink: BeatInk, p: Palette) {
    val from = max(fit.since, g.time.oldest)
    val offset = fit.offset(from) ?: return
    val slope = fit.slope
    // Through the beats it was laid on, and no further: not into time still to come, nor past the pen.
    val to = min(fit.last, g.time.linesEnd)
    if (to <= from) return
    // A line that would cross the paper more often than the paper has pixels along it is a
    // hatch, not a line, and is left out.
    if (abs(slope) * (to - from) / (2 * g.half) > g.alongLength) return
    for (s in ink.rate) s.count = 0
    // Where the line folds over an edge, or a still paper's page turns, it starts again:
    // never drawn across the paper.
    foldedLine(from, to, offset, slope, g.half, if (g.time.still) g.time.page else Double.NaN) { t0, lead0, t1, lead1 ->
        val old = g.time.old((t0 + t1) / 2)
        ink.rate[if (old) 1 else 0].add(g.pointOn(t0, lead0, old), g.pointOn(t1, lead1, old))
    }
    drawIntoCanvas { canvas ->
        ink.paint.strokeWidth = 1.25.dp.toPx()
        ink.paint.strokeCap = android.graphics.Paint.Cap.BUTT
        for (which in ink.rate.indices) {
            val s = ink.rate[which]
            if (s.count == 0) continue
            ink.paint.color = (if (which == 1) p.rate.copy(alpha = p.rate.alpha * OLD_PAGE) else p.rate).toArgb()
            canvas.nativeCanvas.drawLines(s.xy, 0, s.count, ink.paint)
        }
        ink.paint.strokeCap = android.graphics.Paint.Cap.ROUND
    }
}

private fun DrawScope.drawKey(g: Geometry, p: Palette, measurer: TextMeasurer, small: TextStyle) {
    val tick = measurer.measure("Tick", small.copy(color = p.ink(p.tick)))
    val tock = measurer.measure("Tock", small.copy(color = p.ink(p.tock)))
    val dot = 3.dp.toPx()
    val pad = 6.dp.toPx()
    val w = max(tick.size.width, tock.size.width) + 2 * dot + 3 * pad
    val h = tick.size.height + tock.size.height + pad
    val origin = Offset(g.plot.left + 8.dp.toPx(), g.plot.top + 8.dp.toPx())
    drawRoundRect(p.card.copy(alpha = 0.8f), origin, Size(w, h), CornerRadius(4.dp.toPx()))
    var y = origin.y + pad / 2
    for ((text, color) in listOf(tick to p.tick, tock to p.tock)) {
        drawCircle(color, dot, Offset(origin.x + pad + dot, y + text.size.height / 2))
        drawText(text, topLeft = Offset(origin.x + 2 * pad + 2 * dot, y))
        y += text.size.height
    }
}
