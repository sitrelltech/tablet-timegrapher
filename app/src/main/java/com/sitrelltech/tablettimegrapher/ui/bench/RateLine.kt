// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import kotlin.math.floor
import kotlin.math.min

/**
 * What the rate line is laid through, worked out once for each snapshot
 * and not on each move of the pen (DECISIONS 160): the stretch being
 * read, the slope of the reading's rate, and what each beat says of where
 * the line lies, added up from the first beat, so that a drawing finds the
 * line through the beats on its paper in a few steps and not one a beat.
 */
internal class RateFit(private val time: DoubleArray, leadMs: FloatArray, cuts: List<Double>, rateSPerDay: Double) {
    /** ms of lead gained each second at this rate. */
    val slope = rateSPerDay * 1000.0 / 86_400.0

    /** The newest beat, seconds: the line goes no further. */
    val last: Double = if (time.isEmpty()) 0.0 else time[time.size - 1]

    /** Where the stretch being read began: the latest break, move or settle's end. */
    val since: Double = cuts.filter { it <= last }.maxOrNull() ?: 0.0

    /** What the beats before each say of the line's lead at 0 s, ms, added up. */
    private val sums = DoubleArray(time.size + 1).also { s ->
        for (i in time.indices) s[i + 1] = s[i] + (leadMs[i] - slope * time[i])
    }

    /** The line's lead at 0 s, ms, laid through the beats from [from] seconds on; null with fewer than eight. */
    fun offset(from: Double): Double? {
        // The first beat at or after it.
        var lo = 0
        var hi = time.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (time[mid] < from) lo = mid + 1 else hi = mid
        }
        val n = time.size - lo
        return if (n < 8) null else (sums[time.size] - sums[lo]) / n
    }
}

/**
 * The straight pieces of the line whose lead is [offset] + [slope] × t ms,
 * from [from] to [to] seconds, on a paper [half] ms either side of its
 * centre. It is folded into the paper's width as the beats are (`wrap`):
 * where it runs off one edge it comes on again at the other. It is cut
 * there, and at [cut] (a still paper's turn of the page, the page before
 * being drawn fainter; not a number for none), and nowhere else, so each
 * piece is one straight line on the paper. Each is given to [piece] as its
 * two ends: a time, and a lead within ±[half].
 *
 * The rate line had been drawn in steps 3 dp apart, each joined to the one
 * before unless the two lay more than half the width apart. Where one step
 * went further than that (a watch far off its rate on a long, narrow
 * paper), what was drawn ran the wrong way, or nothing was (DECISIONS 159).
 */
internal inline fun foldedLine(
    from: Double,
    to: Double,
    offset: Double,
    slope: Double,
    half: Double,
    cut: Double,
    piece: (t0: Double, lead0: Double, t1: Double, lead1: Double) -> Unit,
) {
    if (!(to > from) || !(half > 0.0) || !slope.isFinite() || !offset.isFinite()) return
    val width = 2 * half
    // Which width's worth of lead the line is in, as `wrap` counts them: 0 within ±half.
    var fold = floor((offset + slope * from + half) / width)
    val step = if (slope > 0.0) 1.0 else -1.0
    var a = from
    while (a < to) {
        // When the line reaches the edge it runs towards, and goes on from the other.
        val leaves = if (slope == 0.0) Double.POSITIVE_INFINITY else (fold * width + step * half - offset) / slope
        if (leaves <= a) {
            // Already at that edge: the line goes on from the other.
            fold += step
            continue
        }
        val b = min(leaves, to)
        val shift = fold * width
        if (cut > a && cut < b) {
            piece(a, offset + slope * a - shift, cut, offset + slope * cut - shift)
            piece(cut, offset + slope * cut - shift, b, offset + slope * b - shift)
        } else {
            piece(a, offset + slope * a - shift, b, offset + slope * b - shift)
        }
        a = b
        fold += step
    }
}
