// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import com.sitrelltech.tablettimegrapher.core.Cards
import com.sitrelltech.tablettimegrapher.core.Lift
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.PositionDoc
import com.sitrelltech.tablettimegrapher.core.Snapshot
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the Listen card and the status line say a stopped take is doing (DECISIONS 106). */
class ListenWordsTest {
    private fun snapshot(reading: Boolean) =
        Snapshot(state = "stopped", beingRead = reading, position = PositionDoc(code = "DU"), cards = Cards(lift = Lift(deg = 52.0)))

    @Test
    fun anOpenedTakeReadAgainSaysSo() {
        assertEquals("Reading Again", listenWords(Phase.Stopped, snapshot(reading = true)))
        assertEquals("Stopped", listenWords(Phase.Stopped, snapshot(reading = false)))
        assertEquals("Not Started", listenWords(Phase.Stopped, null))
    }

    /** Read whole again, the take on show keeps its length, and the card says how far the read has got (DECISIONS 116). */
    @Test
    fun aTakeReadAgainSaysHowFarTheReadHasGot() {
        val shown = snapshot(reading = false).copy(recordedText = "0:40")
        assertEquals("0:40", listenHeard(shown))
        assertEquals("0:05", listenHeard(shown.copy(beingRead = true, readText = "0:05")))
        assertEquals("0:00", listenHeard(null))
    }
}
