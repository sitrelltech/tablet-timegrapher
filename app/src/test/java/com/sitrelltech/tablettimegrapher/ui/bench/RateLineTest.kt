// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rate line's straight pieces, folded into the paper's width as the beats are. */
class RateLineTest {
    private data class Piece(val t0: Double, val lead0: Double, val t1: Double, val lead1: Double)

    private fun pieces(from: Double, to: Double, offset: Double, slope: Double, half: Double, cut: Double = Double.NaN): List<Piece> {
        val out = mutableListOf<Piece>()
        foldedLine(from, to, offset, slope, half, cut) { t0, lead0, t1, lead1 -> out += Piece(t0, lead0, t1, lead1) }
        return out
    }

    @Test
    fun aSteepLineRunsItsOwnWayInEveryPieceAndIsWhole() {
        // A watch 60 s/d off on a paper of Length 5 min, 400 dp long and ±1 ms wide: a step
        // of 3 dp along it is 2.25 s, in which the line moves more than half the width.
        val half = 1.0
        val rate = 60 * 1000.0 / 86_400.0
        assertTrue(rate * 300.0 * 3 / 400 > half)
        for (slope in listOf(rate, -rate)) {
            val got = pieces(from = 7.3, to = 296.1, offset = 0.42, slope = slope, half = half)
            for (p in got) {
                // Each piece runs the slope's way, at the slope, and lies on the paper.
                assertEquals("$p at $slope ms/s", slope * (p.t1 - p.t0), p.lead1 - p.lead0, 1e-9)
                assertTrue("$p", p.t1 > p.t0)
                assertTrue("$p", p.lead0 >= -half - 1e-9 && p.lead0 <= half + 1e-9)
                assertTrue("$p", p.lead1 >= -half - 1e-9 && p.lead1 <= half + 1e-9)
                // Where the beats' own fold puts the line.
                val mid = (p.t0 + p.t1) / 2
                assertEquals("$p", wrap(0.42 + slope * mid, half), p.lead0 + slope * (mid - p.t0), 1e-9)
            }
            // Together they are the whole line, cut only where it reaches an edge.
            assertEquals(7.3, got.first().t0, 0.0)
            assertEquals(296.1, got.last().t1, 0.0)
            for (k in 1 until got.size) {
                assertEquals(got[k - 1].t1, got[k].t0, 0.0)
                assertEquals(if (slope > 0) half else -half, got[k - 1].lead1, 1e-9)
                assertEquals(if (slope > 0) -half else half, got[k].lead0, 1e-9)
            }
            // About 0.69 ms a second for 289 s, the paper 2 ms wide: a hundred times across it.
            assertTrue("${got.size} pieces", got.size in 101..102)
        }
    }

    @Test
    fun aStillPapersLineIsCutAtTheTurnOfThePage() {
        // From just past the gap kept clear (21.2 s) to the pen (50 s), the page turned at 30 s;
        // the line leaves the top edge at 24 s.
        val got = pieces(from = 21.2, to = 50.0, offset = -1.0, slope = 0.25, half = 5.0, cut = 30.0)
        assertEquals(3, got.size)
        val expected = listOf(Piece(21.2, 4.3, 24.0, 5.0), Piece(24.0, -5.0, 30.0, -3.5), Piece(30.0, -3.5, 50.0, 1.5))
        for ((p, e) in got.zip(expected)) {
            assertEquals(e.t0, p.t0, 1e-9)
            assertEquals(e.lead0, p.lead0, 1e-9)
            assertEquals(e.t1, p.t1, 1e-9)
            assertEquals(e.lead1, p.lead1, 1e-9)
        }
    }

    @Test
    fun theLineLiesThroughTheBeatsFromWhereItIsLaid() {
        // Beats a sixth of a second apart, gaining 0.1 ms a second, scattered either way.
        val time = DoubleArray(120) { it / 6.0 }
        val lead = FloatArray(120) { (2.0 + 0.1 * time[it] + if (it % 2 == 0) 0.05 else -0.05).toFloat() }
        val fit = RateFit(time, lead, cuts = listOf(3.0, 25.0), rateSPerDay = 0.1 * 86_400.0 / 1000.0)
        assertEquals(0.1, fit.slope, 1e-12)
        // The stretch read began at the latest cut up to the newest beat.
        assertEquals(3.0, fit.since, 0.0)
        assertEquals(time.last(), fit.last, 0.0)
        // The mean of what the beats from there say, as each drawing worked it out.
        for (from in listOf(3.0, 7.25, 15.0)) {
            val on = time.indices.filter { time[it] >= from }
            val mean = on.sumOf { lead[it] - fit.slope * time[it] } / on.size
            assertEquals(mean, fit.offset(from)!!, 1e-9)
        }
        // Fewer than eight beats to lay it through: no line.
        assertNull(fit.offset(19.0))
    }

    @Test
    fun aLineThatStartsOnAnEdgeGoesOnFromTheOther() {
        // Rising, from the top edge: it starts at the bottom one.
        val up = pieces(from = 0.0, to = 6.0, offset = 1.0, slope = 0.5, half = 1.0)
        assertEquals(listOf(Piece(0.0, -1.0, 4.0, 1.0), Piece(4.0, -1.0, 6.0, 0.0)), up)
        // Falling, from the bottom edge: it starts at the top one.
        val down = pieces(from = 0.0, to = 6.0, offset = -1.0, slope = -0.5, half = 1.0)
        assertEquals(listOf(Piece(0.0, 1.0, 4.0, -1.0), Piece(4.0, 1.0, 6.0, 0.0)), down)
        // A level line, or a slope that stays on the paper, is one piece.
        assertEquals(listOf(Piece(2.0, 0.5, 9.0, 0.5)), pieces(from = 2.0, to = 9.0, offset = 0.5, slope = 0.0, half = 1.0))
        assertEquals(1, pieces(from = 0.0, to = 30.0, offset = -4.0, slope = 0.2, half = 5.0).size)
    }
}
