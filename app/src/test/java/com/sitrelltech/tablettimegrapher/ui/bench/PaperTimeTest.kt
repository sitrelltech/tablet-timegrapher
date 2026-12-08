// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where moments of a take lie on a moving paper and on a still one. */
class PaperTimeTest {
    private val close = 1e-4f

    @Test
    fun aMovingPaperShowsTheLastSpanWithTheNewestAtItsFarEdge() {
        val p = PaperTime(50.0, 30.0, still = false)
        assertEquals(20.0, p.oldest, 1e-9)
        assertEquals(50.0, p.newest, 1e-9)
        assertEquals(0f, p.along(20.0), close)
        assertEquals(1f, p.along(50.0), close)
        assertEquals(1f, p.pen, close)
        assertFalse(p.shows(19.9))
        assertFalse(p.old(25.0))
        assertEquals(listOf(20.0 to 40.0), p.pieces(10.0, 40.0))
        assertEquals(35.0 to false, p.timeAt(15.0))
    }

    @Test
    fun aTakeShorterThanThePaperStartsAtItsFirstEdgeEitherWay() {
        for (still in listOf(false, true)) {
            val p = PaperTime(14.0, 30.0, still)
            assertEquals(0.0, p.page, 1e-9)
            assertEquals(0.0, p.oldest, 1e-9)
            assertEquals(0.25f, p.along(7.5), close)
            assertEquals(14f / 30f, p.pen, close)
            assertFalse(p.old(7.5))
            // The axis names the times still to come as the paper's own.
            assertEquals(25.0 to false, p.timeAt(25.0))
        }
        // A still paper ends at its newest beat; a moving one at its far edge.
        assertEquals(listOf(0.0 to 14.0), PaperTime(14.0, 30.0, still = true).pieces(0.0, 100.0))
        assertEquals(listOf(0.0 to 30.0), PaperTime(14.0, 30.0, still = false).pieces(0.0, 100.0))
    }

    @Test
    fun aStillPaperStartsAgainAndKeepsThePageBeforeAheadOfThePen() {
        val p = PaperTime(50.0, 30.0, still = true)
        assertEquals(30.0, p.page, 1e-9)
        assertEquals(20f / 30f, p.pen, close)
        // The page being drawn, from the first edge to the pen.
        assertEquals(0f, p.along(30.0), close)
        assertEquals(0.5f, p.along(45.0), close)
        assertFalse(p.old(45.0))
        // The page before, ahead of the pen, past a gap kept clear.
        assertEquals(21.2, p.oldest, 1e-9)
        assertFalse(p.shows(21.0))
        assertTrue(p.shows(25.0))
        assertTrue(p.old(25.0))
        assertEquals(25f / 30f, p.along(25.0), close)
        assertTrue(p.along(p.oldest) > p.pen)
        // Nothing older than the paper's length is on it: both papers show the same seconds.
        assertFalse(p.shows(19.0))
        assertFalse(p.shows(50.1))
    }

    @Test
    fun aStretchAcrossTheTurnOfThePageIsTwoPieces() {
        val p = PaperTime(50.0, 30.0, still = true)
        assertEquals(listOf(21.2 to 30.0, 30.0 to 50.0), p.pieces(0.0, 100.0))
        // The page before's piece runs to the far edge; the page's own from the first.
        val (a0, a1) = p.ends(21.2, 30.0)
        assertEquals(21.2f / 30f, a0, close)
        assertEquals(1f, a1, close)
        val (b0, b1) = p.ends(30.0, 50.0)
        assertEquals(0f, b0, close)
        assertEquals(20f / 30f, b1, close)
        // A stretch on one page is one piece.
        assertEquals(listOf(35.0 to 45.0), p.pieces(35.0, 45.0))
        assertEquals(listOf(22.0 to 28.0), p.pieces(22.0, 28.0))
    }

    @Test
    fun aStillPapersAxisWritesEachPlacesOwnTime() {
        val p = PaperTime(50.0, 30.0, still = true)
        // Behind the pen, this page's times.
        assertEquals(30.0 to false, p.timeAt(0.0))
        assertEquals(40.0 to false, p.timeAt(10.0))
        assertEquals(50.0 to false, p.timeAt(20.0))
        // Ahead of it, the page before's, to its end at the far edge.
        assertEquals(25.0 to true, p.timeAt(25.0))
        assertEquals(30.0 to true, p.timeAt(30.0))
    }

    @Test
    fun atTheTurnOfThePageThePenIsAtTheFirstEdge() {
        val p = PaperTime(60.0, 30.0, still = true)
        assertEquals(60.0, p.page, 1e-9)
        assertEquals(0f, p.pen, close)
        assertTrue(p.old(45.0))
        assertEquals(0.5f, p.along(45.0), close)
        assertEquals(listOf(40.0 to 60.0), p.pieces(40.0, 60.0))
        val (a0, a1) = p.ends(40.0, 60.0)
        assertEquals(1f / 3f, a0, close)
        assertEquals(1f, a1, close)
    }

    @Test
    fun linesOverTheBeatsEndAtThePen() {
        // 5 s into a moving paper of 30 s: the paper runs on to its far edge, the lines only to the pen.
        val p = PaperTime(5.0, 30.0, still = false)
        assertEquals(30.0, p.newest, 1e-9)
        assertEquals(5.0, p.linesEnd, 1e-9)
        // Once the paper moves, and on a still paper, the pen is at the newest edge.
        assertEquals(50.0, PaperTime(50.0, 30.0, still = false).linesEnd, 1e-9)
        assertEquals(50.0, PaperTime(50.0, 30.0, still = true).linesEnd, 1e-9)
        assertEquals(5.0, PaperTime(5.0, 30.0, still = true).linesEnd, 1e-9)
    }

    @Test
    fun thePenMovesSteadilyThoughTheSoundComesInHalfSeconds() {
        // Sound handed over half a second at a time, the screen drawn sixty times a second.
        var heard = 20.0
        var pen = Pen.place(heard)
        var largest = 0.0
        var smallest = Double.MAX_VALUE
        for (frame in 1..600) {
            if (frame % 30 == 0) heard += 0.5
            val next = Pen.move(pen, heard, 1.0 / 60)
            largest = maxOf(largest, next - pen)
            smallest = minOf(smallest, next - pen)
            pen = next
            assertTrue("never past the sound", pen <= heard)
        }
        // Each frame it moves on about a sixtieth of a second, never a jump and never back.
        assertTrue("largest step $largest s", largest < 1.7 / 60)
        assertTrue("smallest step $smallest s", smallest > 0.5 / 60)
        // And it keeps its place: about nine tenths of a second behind.
        assertEquals(Pen.BEHIND_S + 0.25, heard - pen, 0.3)
    }

    @Test
    fun thePenJoinsATakeItHasLost() {
        // Far behind, as when a kept take opens with minutes already read: it does not chase.
        assertEquals(Pen.place(300.0), Pen.move(2.0, 300.0, 1.0 / 60), 1e-9)
        // A new take begun: the sound is behind the pen.
        assertEquals(0.0, Pen.move(40.0, 0.3, 1.0 / 60), 1e-9)
        // A frame that came very late.
        assertEquals(Pen.place(11.0), Pen.move(9.5, 11.0, 2.5), 1e-9)
        // Before nine tenths of a second are heard there is nothing behind the sound to draw.
        assertEquals(0.0, Pen.place(0.4), 1e-9)
    }
}
