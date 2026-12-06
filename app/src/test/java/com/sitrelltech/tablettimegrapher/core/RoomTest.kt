// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The room a take needs, one rule for Listen's look and the looks while it is heard (DECISIONS 53).
 * Two rules in two places disagreed: with room for 100 minutes, Listen said nothing and the take
 * was stopped at 55 minutes as "nearly full".
 */
class RoomTest {
    /** 48 kHz, 16 bits, as core's recorder writes. */
    private val perSecond = 96_000L

    private fun roomFor(minutes: Double) = (minutes * 60 * perSecond).toLong()

    @Test
    fun anHoursFlacIsKeptRoomForFrom55Minutes() {
        assertEquals(120 * perSecond, Engine.roomNeeded(3299.0, perSecond))
        assertEquals((120 + 3600) * perSecond, Engine.roomNeeded(3300.0, perSecond))
    }

    @Test
    fun whereATakeStopsForWantOfRoom() {
        assertEquals("room for 5 minutes", 3.0, Engine.stopsAt(roomFor(5.0), perSecond) / 60, 1e-9)
        assertEquals("room for 50 minutes", 48.0, Engine.stopsAt(roomFor(50.0), perSecond) / 60, 1e-9)
        assertEquals("room for 100 minutes: at 55, for the hour's FLAC", 55.0, Engine.stopsAt(roomFor(100.0), perSecond) / 60, 1e-9)
        assertEquals("room for 200 minutes", 138.0, Engine.stopsAt(roomFor(200.0), perSecond) / 60, 1e-9)
    }

    /** What Listen says is where the looks while it is heard stop it, to within one look. */
    @Test
    fun listenSaysWhereTheTakeStops() {
        for (minutes in listOf(12.0, 50.0, 57.0, 80.0, 100.0, 103.0, 106.0, 110.0, 200.0, 400.0)) {
            val free = roomFor(minutes)
            val said = Engine.stopsAt(free, perSecond)
            var heard = 0.0
            while (free - (heard * perSecond).toLong() >= Engine.roomNeeded(heard, perSecond)) heard += 30.0
            assertTrue("room for $minutes min: said ${said / 60}, stopped at ${heard / 60}", heard >= said && heard - said <= 30.0)
        }
    }

    /**
     * Listen's look counts the room it frees itself, the last take not kept, and reckons at the
     * input's own rate. With 5 minutes free beside a take of 40 minutes not kept, it said 3 minutes
     * and refused; 96 kHz fills twice as fast as the 48 kHz it reckoned at (DECISIONS 78).
     */
    @Test
    fun listensLookCountsTheTakeItLetsGoAndTheInputsRate() {
        assertEquals(43L, Engine.minutesToRun(roomFor(5.0), roomFor(40.0), 48_000))
        assertEquals(3L, Engine.minutesToRun(roomFor(5.0), 0, 48_000))
        assertEquals(23L, Engine.minutesToRun(roomFor(50.0), 0, 96_000))
    }
}
