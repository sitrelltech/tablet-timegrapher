// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import com.sitrelltech.tablettimegrapher.core.Cards
import com.sitrelltech.tablettimegrapher.core.Lift
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.PositionDoc
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.SourceDoc
import com.sitrelltech.tablettimegrapher.core.TestSummary
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Position card sets the position only where it is the app's to set: not while a Positions Test
 * runs, nor on a take opened from Takes, as the desktop app's card (DECISIONS 179).
 */
class PositionShownTest {
    private fun snapshot(code: String, kind: String, testing: Boolean = false) = Snapshot(
        state = "stopped",
        position = PositionDoc(code = code),
        cards = Cards(lift = Lift(deg = 52.0)),
        test = if (testing) TestSummary(running = true) else null,
        source = SourceDoc(kind = kind),
    )

    /** An opened take shows the position it was heard in, as it is read and once it is on show, and sets none. */
    @Test
    fun aTakeOpenedFromTakesShowsItsOwnPositionAndSetsNone() {
        assertEquals("DU" to true, positionShown(Phase.Listening, snapshot("DU", "take"), "CU"))
        assertEquals("CR" to true, positionShown(Phase.Stopped, snapshot("CR", "take"), "CU"))
    }

    /** A Positions Test sets the positions itself. */
    @Test
    fun aPositionsTestSetsThePositionsItself() {
        assertEquals("CD" to true, positionShown(Phase.Listening, snapshot("CD", "microphone", testing = true), "CU"))
    }

    /** A take heard here is set here, and stopped too: then the position picked is the next take's (DECISIONS 52). */
    @Test
    fun aTakeHeardHereIsSetHere() {
        assertEquals("CR" to false, positionShown(Phase.Listening, snapshot("CR", "microphone"), "CU"))
        assertEquals("CU" to false, positionShown(Phase.Stopped, snapshot("CR", "microphone"), "CU"))
        assertEquals("CU" to false, positionShown(Phase.Idle, null, "CU"))
    }

    /**
     * In a take's first moments the snapshot is still the last take's, and the card goes by the kind
     * the engine noted as the take began. It went by the last take's: an opened take begun after a
     * microphone's take could be set, and a microphone's take begun after an opened take was locked on
     * the opened take's position (DECISIONS 202).
     */
    @Test
    fun aTakesFirstMomentsGoByTheTakeNotTheLastTakesSnapshot() {
        // An opened take begun after a microphone's take: locked, on the first position it was heard in.
        assertEquals("DU" to true, positionShown(Phase.Starting, snapshot("CR", "microphone"), "CU", noted = "take", openedFrom = "DU"))
        assertEquals("DU" to true, positionShown(Phase.Listening, snapshot("CR", "microphone"), "CU", noted = "take", openedFrom = "DU"))
        // A microphone's take begun after an opened take: set here, in the position picked.
        assertEquals("CU" to false, positionShown(Phase.Starting, snapshot("DU", "take"), "CU", noted = "microphone"))
        assertEquals("CU" to false, positionShown(Phase.Listening, snapshot("DU", "take"), "CU", noted = "microphone"))
        // Its first snapshot come and the note gone, by the snapshot as before.
        assertEquals("CR" to false, positionShown(Phase.Listening, snapshot("CR", "microphone"), "CU", noted = null))
    }
}
