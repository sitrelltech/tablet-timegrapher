// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import com.sitrelltech.tablettimegrapher.core.Move
import com.sitrelltech.tablettimegrapher.core.Strip
import org.junit.Assert.assertEquals
import org.junit.Test

/** The position track's stretches, and where each is settled. */
class StretchesTest {
    @Test
    fun aRestartsSettleIsItsStretchs() {
        // A Positions Test's Restart at 30 s settles the watch again where it is, with no move, to 50 s.
        val strip = Strip(moves = listOf(Move(0.0, "DU", "Dial Up")), settles = listOf(listOf(30.0, 50.0)))
        val got = stretches(strip, end = 100.0)
        assertEquals(1, got.size)
        assertEquals(0.0, got[0].from, 0.0)
        assertEquals(50.0, got[0].settled, 0.0)
    }

    @Test
    fun eachStretchIsSettledAtTheLatestEndOfASettleReachingIntoIt() {
        val strip = Strip(
            moves = listOf(Move(0.0, "DU", "Dial Up"), Move(40.0, "DD", "Dial Down"), Move(100.0, "CD", "Crown Down")),
            settles = listOf(
                // Dial Up's own, then a Restart's that ends at the move.
                listOf(0.0, 20.0), listOf(20.0, 40.0),
                // Dial Down's own, then a Resume's.
                listOf(40.0, 60.0), listOf(70.0, 90.0),
                // Crown Down's own.
                listOf(100.0, 120.0),
            ),
        )
        assertEquals(listOf(40.0, 90.0, 120.0), stretches(strip, end = 150.0).map { it.settled })
        // A stretch with no settle is settled from its start.
        assertEquals(0.0, stretches(Strip(moves = listOf(Move(0.0, "DU", "Dial Up"))), end = 30.0)[0].settled, 0.0)
    }

    @Test
    fun aSettleBegunBeforeAStretchSettlesItToo() {
        // A move to Dial Down at 30 s settles to 60 s. Settle is then set to none, and a move to Crown Down
        // at 40 s has no settle of its own: the watch settles from the first move until 60 s.
        val strip = Strip(
            moves = listOf(Move(0.0, "DU", "Dial Up"), Move(30.0, "DD", "Dial Down"), Move(40.0, "CD", "Crown Down")),
            settles = listOf(listOf(30.0, 60.0)),
        )
        assertEquals(listOf(0.0, 40.0, 60.0), stretches(strip, end = 100.0).map { it.settled })
    }
}
