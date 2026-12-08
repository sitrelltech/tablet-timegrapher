// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The line through the middle of each row of the strip's beats. */
class StripRowsTest {
    /** A watch at 21,600 bph for [seconds]: Tick and Tock by turns, each with its row's lead and its own scatter. */
    private fun beats(seconds: Double, tick: Float, tock: Float, scatter: (Int) -> Float): Triple<DoubleArray, FloatArray, ByteArray> {
        val n = (seconds * 6).toInt()
        val time = DoubleArray(n) { it / 6.0 }
        val side = ByteArray(n) { (it % 2).toByte() }
        val lead = FloatArray(n) { (if (it % 2 == 0) tick else tock) + scatter(it) }
        return Triple(time, lead, side)
    }

    @Test
    fun aRowsLineLiesInTheMiddleOfItsScatteredBeats() {
        // Each beat up to four tenths of a millisecond off its row, either way and by no pattern,
        // as a faint signal scatters them.
        var seed = 12345L
        val (time, lead, side) = beats(20.0, tick = 2.0f, tock = 1.0f) {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            ((seed ushr 33) % 801 - 400) / 1000f
        }
        val rows = StripRows(time, lead, side, periodS = 1 / 6.0)
        var worst = 0f
        var dots = 0f
        for (i in 24 until rows.size - 24) {
            val row = if (side[i].toInt() == 0) 2.0f else 1.0f
            worst = maxOf(worst, abs(rows.middle[i] - row))
            dots = maxOf(dots, abs(lead[i] - row))
        }
        assertTrue("the dots scatter by ${dots} ms", dots > 0.35f)
        assertTrue("the line stays within $worst ms of its row, under half its beats' scatter", worst < dots / 2)
        // And the two lines stand the rows' own millisecond apart.
        val i = 60
        val j = 61
        assertEquals(1.0, (rows.middle[i] - rows.middle[j]).toDouble(), 0.2)
    }

    @Test
    fun aBeatFarOffItsRowDoesNotPullTheLine() {
        val (time, lead, side) = beats(10.0, tick = 0f, tock = -1f) { 0f }
        lead[30] = -8f
        val rows = StripRows(time, lead, side, periodS = 1 / 6.0)
        for (i in 24..36) if (side[i].toInt() == 0) assertEquals("at beat $i", 0f, rows.middle[i], 1e-6f)
        assertEquals(8f, rows.off(30), 1e-6f)
    }

    @Test
    fun aLineStopsAtABreakAndTakesNothingFromBeyondIt() {
        // The watch moved at 5 s: a second row level after it.
        val (time, lead, side) = beats(10.0, tick = 0f, tock = 0f) { 0f }
        for (i in lead.indices) if (time[i] >= 5.0) lead[i] = 4f
        val rows = StripRows(time, lead, side, cuts = doubleArrayOf(5.0), periodS = 1 / 6.0)
        val before = time.indexOfLast { it < 5.0 }
        assertFalse("a new run begins", rows.run[before] == rows.run[before + 1])
        assertEquals(0f, rows.middle[before], 1e-6f)
        assertEquals(4f, rows.middle[before + 1], 1e-6f)
        // Beats lost for longer than three beats end a run too.
        val gap = StripRows(doubleArrayOf(0.0, 1 / 6.0, 2.0, 2.0 + 1 / 6.0), floatArrayOf(0f, 0f, 0f, 0f), byteArrayOf(0, 1, 0, 1), periodS = 1 / 6.0)
        assertEquals(listOf(0, 0, 1, 1), gap.run.toList())
    }

    @Test
    fun withNoLineThroughTheRowsNoMiddleIsWorkedOut() {
        val (time, lead, side) = beats(10.0, tick = 2f, tock = 1f) { 0f }
        val rows = StripRows(time, lead, side, cuts = doubleArrayOf(5.0), faintSpans = listOf(1.0 to 2.0), periodS = 1 / 6.0, lines = false)
        assertTrue("no beat's middle", rows.middle.all { it.isNaN() })
        // What the dots are drawn by is as it is with the lines.
        val with = StripRows(time, lead, side, cuts = doubleArrayOf(5.0), faintSpans = listOf(1.0 to 2.0), periodS = 1 / 6.0)
        assertEquals(with.faint.toList(), rows.faint.toList())
        assertEquals(with.run.toList(), rows.run.toList())
        assertFalse(with.middle.all { it.isNaN() })
    }

    @Test
    fun beatsThatAreInNoReadingAreInNoLine() {
        val (time, lead, side) = beats(10.0, tick = 0f, tock = 0f) { 0f }
        val rows = StripRows(time, lead, side, faintSpans = listOf(2.0 to 4.0), periodS = 1 / 6.0)
        val inside = time.indexOfFirst { it >= 3.0 }
        assertTrue(rows.faint[inside])
        assertTrue(rows.middle[inside].isNaN())
        assertFalse(rows.faint[time.indexOfFirst { it >= 4.5 }])
        assertFalse(rows.run[inside] == rows.run[time.indexOfFirst { it >= 4.5 }])
    }
}
