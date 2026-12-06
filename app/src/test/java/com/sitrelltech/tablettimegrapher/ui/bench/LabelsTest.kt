// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import com.sitrelltech.tablettimegrapher.core.PositionsDoc
import org.junit.Assert.assertEquals
import org.junit.Test

/** Labels that say what the session used, not what the settings say now (DECISIONS 62). */
class LabelsTest {
    /**
     * A test started with Settle None settles 5 s, and holds its times when Settings changes: while
     * it runs the fields show the session's; they showed the settings.
     */
    @Test
    fun aRunningTestsFieldsShowItsOwnTimes() {
        val doc = PositionsDoc(settleText = "5 s", measureText = "1 min")
        assertEquals(Pair("5 s", "1 min"), testTimesShown(true, doc, "0 s", "2 min"))
        // No test running: the settings, which the next test takes.
        assertEquals(Pair("0 s", "2 min"), testTimesShown(false, doc, "0 s", "2 min"))
        // Running, before the pane's document has come: the settings until it does.
        assertEquals(Pair("0 s", "2 min"), testTimesShown(true, null, "0 s", "2 min"))
    }

    /** While the charts' points are read again for a new Average Over, the heading does not name the old ones by it. */
    @Test
    fun theChartsHeadingSaysWhenItsPointsAreBeingReadAgain() {
        assertEquals("20 s readings (120)", chartsHeading("20 s", 120, behind = false))
        assertEquals("20 s readings, being read again", chartsHeading("20 s", 120, behind = true))
    }
}
