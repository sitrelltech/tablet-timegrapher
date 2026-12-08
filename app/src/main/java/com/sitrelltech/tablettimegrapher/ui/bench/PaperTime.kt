// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Where a moment of the take lies along the paper strip.
 *
 * A moving paper keeps the newest beat at its far edge and runs under it:
 * it shows the last [spanS] seconds. A still paper is drawn across and, at
 * its far edge, starts again from the first one over the trace before it,
 * as a bench timegrapher's screen does. What is left of the page before
 * stays ahead of the newest beat until it is drawn over, with a gap kept
 * clear between the two.
 *
 * This only places what core measured: no beat or reading is changed by
 * it, and both papers show the same last [spanS] seconds.
 */
internal class PaperTime(recordedS: Double, val spanS: Double, val still: Boolean) {
    /** The take's newest moment. */
    val now: Double = max(recordedS, 0.0)

    /**
     * When the page being drawn began. A moving paper has one page, which is
     * what it shows; a take shorter than the paper starts at its first edge.
     */
    val page: Double = if (still) floor(now / spanS) * spanS else max(now, spanS) - spanS

    /** The oldest moment on the paper: a still paper's is just past the gap ahead of its newest beat. */
    val oldest: Double = when {
        !still -> page
        page <= 0.0 -> 0.0
        else -> now - spanS + GAP * spanS
    }

    /** The newest moment on the paper: a moving paper's far edge, a still paper's newest beat. */
    val newest: Double = if (still) now else page + spanS

    /**
     * Where the lines drawn over the beats end, the rate line and the readings': at the pen, as
     * the beats do. A moving paper's far edge is ahead of the pen until the take is as long as the
     * paper, and the lines ran on to the newest beat handed over (DECISIONS 162).
     */
    val linesEnd: Double = now

    /** Whether [t] is on the page before the one being drawn. */
    fun old(t: Double): Boolean = still && t < page

    /** Whether [t] is on the paper. */
    fun shows(t: Double): Boolean = t >= oldest && t <= newest

    /** How far along the paper [t] lies, on the page before if [old], else on the page being drawn. */
    fun alongOn(t: Double, old: Boolean): Float = ((t - page) / spanS + if (old) 1.0 else 0.0).toFloat()

    /** How far along the paper [t] lies: 0 at the edge the trace starts from, 1 at the far edge. */
    fun along(t: Double): Float = alongOn(t, old(t))

    /** Where the newest beat is being drawn, along the paper. */
    val pen: Float = if (still) alongOn(now, false) else along(now)

    /** Where the stretch from [t0] to [t1], which lies on one page, begins and ends along the paper. */
    fun ends(t0: Double, t1: Double): Pair<Float, Float> {
        val old = still && (t0 + t1) / 2 < page
        return alongOn(t0, old).coerceIn(0f, 1f) to alongOn(t1, old).coerceIn(0f, 1f)
    }

    /** The parts of the stretch from [from] to [to] that are on the paper, each unbroken along it. */
    fun pieces(from: Double, to: Double): List<Pair<Double, Double>> {
        val a = max(from, oldest)
        val b = min(to, newest)
        if (b <= a) return emptyList()
        return if (still && a < page && b > page) listOf(a to page, page to b) else listOf(a to b)
    }

    /**
     * The time the axis writes [offset] seconds along the paper, and whether
     * it is the page before's: ahead of a still paper's newest beat, the
     * trace there is a page old and so is its time.
     */
    fun timeAt(offset: Double): Pair<Double, Boolean> {
        val drawn = !still || page <= 0.0 || offset <= now - page + 1e-9
        return if (drawn) (page + offset) to false else (page - spanS + offset) to true
    }

    companion object {
        /** How much of a still paper is kept clear ahead of the newest beat. */
        const val GAP = 0.04
    }
}

/**
 * The pen that draws the strip while listening: the moment the paper is
 * drawn up to. It keeps a set place behind the sound and moves at the
 * sound's own speed, so the trace grows steadily though the beats are
 * handed over half a second at a time.
 */
internal object Pen {
    /**
     * How far behind the sound it draws, seconds: a little more than the
     * half second between two passes of core's analysis, so the beats up
     * to it have already been handed over.
     */
    const val BEHIND_S = 0.9

    /** Further behind its place than this, or a frame this long late, it joins the sound again and does not chase it. */
    private const val LOST_S = 3.0

    /** Where it belongs when [heardS] seconds have been heard. */
    fun place(heardS: Double): Double = max(heardS - BEHIND_S, 0.0)

    /**
     * Where it is [dtS] seconds on from [at], with [heardS] heard by now:
     * on at the sound's own speed, a little quicker or slower to keep its
     * place, and never past what has been heard.
     */
    fun move(at: Double, heardS: Double, dtS: Double): Double {
        val place = place(heardS)
        // A take just begun or opened, a stall, or a new take: join it.
        if (place - at > LOST_S || at > heardS + 1e-6 || dtS > 1.0 || dtS < 0.0) return place
        val speed = (1.0 + (place - at) * 0.6).coerceIn(0.6, 1.6)
        return min(at + dtS * speed, heardS)
    }
}
