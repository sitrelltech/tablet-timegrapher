// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import kotlin.math.abs

/**
 * What a snapshot's beats come to on the paper, worked out once for each
 * snapshot and not on each frame the pen moves: which are drawn faint,
 * where one unbroken run of them ends and the next begins, and the line
 * through the middle of each row.
 *
 * The line is for the eye. A beat's own dot scatters by a few tenths of a
 * millisecond, more on a faint signal, and two rows a millisecond apart
 * then read as one band. A bench timegrapher's screen cannot show that
 * scatter (a pixel of it is a fifth of a millisecond), so its rows are two
 * clean lines whose slope and gap are read at a glance. Here each row's
 * line passes through the middle of that side's beats within [smoothS]
 * either side of each beat (the mean of their middle half). Every beat is still core's and is
 * still drawn, behind the line; nothing that is measured comes from it.
 */
internal class StripRows(
    val time: DoubleArray,
    val lead: FloatArray,
    val side: ByteArray,
    /** Where a line must not run on: a break in the sound, a move, the end of a settle. */
    cuts: DoubleArray = DoubleArray(0),
    /** Stretches whose beats are in no reading (a settle, time a test did not use): from and to, seconds. */
    faintSpans: List<Pair<Double, Double>> = emptyList(),
    /** The beat period, seconds: a gap of more than three of them also ends a run. */
    periodS: Double? = null,
    /** Whether a line is drawn through each row: without one, no beat's middle is worked out. */
    lines: Boolean = true,
    val smoothS: Double = LINE_S,
) {
    val size: Int = time.size

    /** Beats heard while the watch settles, or in time a test did not use: drawn faint, and in no line. */
    val faint = BooleanArray(size) { i -> faintSpans.any { time[i] >= it.first && time[i] < it.second } }

    /** Which unbroken run each beat is in: a line never joins two. */
    val run = IntArray(size)

    /** The middle of each beat's row about it, ms of lead; not a number for a beat no line runs through. */
    val middle = FloatArray(size)

    init {
        val sorted = cuts.sortedArray()
        var cut = 0
        for (i in 1 until size) {
            var next = run[i - 1]
            while (cut < sorted.size && sorted[cut] <= time[i - 1]) cut++
            if (cut < sorted.size && sorted[cut] <= time[i]) next++
            if (periodS != null && time[i] - time[i - 1] > 3 * periodS) next++
            if (faint[i] != faint[i - 1]) next++
            run[i] = next
        }
        // Each middle is a sort of the beats about it: none is worked out for a line not drawn
        // (DECISIONS 160).
        val near = FloatArray(if (lines) MOST_NEAR else 0)
        for (i in 0 until size) {
            if (!lines || faint[i]) {
                middle[i] = Float.NaN
                continue
            }
            var n = 0
            near[n++] = lead[i]
            var j = i - 1
            while (j >= 0 && run[j] == run[i] && time[i] - time[j] <= smoothS && n < MOST_NEAR) {
                if (side[j] == side[i]) near[n++] = lead[j]
                j--
            }
            j = i + 1
            while (j < size && run[j] == run[i] && time[j] - time[i] <= smoothS && n < MOST_NEAR) {
                if (side[j] == side[i]) near[n++] = lead[j]
                j++
            }
            middle[i] = middleOf(near, n)
        }
    }

    /**
     * The middle of the first [n] of [values]: the mean of their middle
     * half. A beat far off its row (a click, a beat mistimed) is in neither
     * quarter kept out, so it moves the line no more than a median would;
     * and the line does not go in steps as a median's does.
     */
    private fun middleOf(values: FloatArray, n: Int): Float {
        java.util.Arrays.sort(values, 0, n)
        val out = n / 4
        var sum = 0f
        for (k in out until n - out) sum += values[k]
        return sum / (n - 2 * out)
    }

    /** How far beat [i]'s own dot lies from its row's line, ms: its scatter. */
    fun off(i: Int): Float = abs(lead[i] - middle[i])

    /** When the first beat after [t] seconds came; null with none after it yet. */
    fun after(t: Double): Double? {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (time[mid] <= t) lo = mid + 1 else hi = mid
        }
        return if (lo < size) time[lo] else null
    }

    companion object {
        /**
         * A row's line takes the middle of its side's beats this far either
         * side of each, seconds: some thirteen beats of a side at 21,600 bph.
         * Long enough to steady the line to a third of its beats' scatter,
         * short enough that it has followed a nudge of the stud four seconds on.
         */
        const val LINE_S = 2.0

        /** Most beats a line's middle is taken of: more than a second either side holds at any beat rate. */
        private const val MOST_NEAR = 64

        val EMPTY = StripRows(DoubleArray(0), FloatArray(0), ByteArray(0))
    }
}
