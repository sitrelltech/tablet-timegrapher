// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a microphone that has stopped sending sound is said (DECISIONS 70). */
class StallWatchTest {
    @Test
    fun soundThatStandsStillForFiveSecondsIsSaidAndUnsaidWhenItComes() {
        val w = StallWatch()
        // Opening: no sound yet, however long it takes, is not a stall.
        assertFalse(w.stalled(0.0, 0))
        assertFalse(w.stalled(0.0, 9_000))
        // Sound coming.
        assertFalse(w.stalled(0.1, 9_100))
        assertFalse(w.stalled(3.0, 12_000))
        // Then none: not yet at 4.9 s, said at 5 s.
        assertFalse(w.stalled(3.0, 16_900))
        assertTrue(w.stalled(3.0, 17_000))
        assertTrue(w.stalled(3.0, 60_000))
        // It comes again.
        assertFalse(w.stalled(3.1, 60_080))
    }
}
