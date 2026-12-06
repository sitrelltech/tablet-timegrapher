// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.settings

import com.sitrelltech.tablettimegrapher.core.Checked
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the Clock Error row says under the field (DECISIONS 82). */
class ClockRowTest {
    /**
     * Text that is not a number changes nothing: the row says so, with a warning, and names the
     * correction still in use. It said "No Correction" while the saved one went on correcting.
     */
    @Test
    fun textThatIsNotANumberSaysTheCorrectionStillInUse() {
        assertEquals(
            ClockRow("Not a Number", "The correction in use is still 12.0 ppm.", true),
            clockRow("12,5", null, 12.0),
        )
        assertEquals(ClockRow("Not a Number", "No correction is in use.", true), clockRow("-", null, null))
        // Blank is no correction, and is none.
        assertEquals(ClockRow("No Correction", null, false), clockRow("", null, 12.0))
        // A figure core refuses, in core's words, and the one still in use.
        assertEquals(
            ClockRow("Out of range", "The correction in use is still 12.0 ppm.", true),
            clockRow("5000", Checked(ok = false, why = "out of range"), 12.0),
        )
        // One core takes, in its words.
        assertEquals(
            ClockRow("12.0 ppm fast", "Moves every rate by −1.04 s/d.", false),
            clockRow("12", Checked(ok = true, words = "12.0 ppm fast", rateSPerDay = 1.04), 12.0),
        )
    }
}
