// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Demo Watch's Rate, as its field and its menu write it. The field said "+0 s/d" once zero was
 * picked, where the menu said "0 s/d", and a rate just under zero, "−0 s/d" (DECISIONS 134).
 */
class DemoRateTest {
    @Test
    fun zeroHasNoSignAndTheRestTheirOwn() {
        assertEquals("0 s/d", demoRateText(0.0))
        assertEquals("+5 s/d", demoRateText(5.0))
        assertEquals("−5 s/d", demoRateText(-5.0))
    }

    @Test
    fun aRateThatRoundsToZeroHasNoSignEither() {
        assertEquals("0 s/d", demoRateText(-0.0))
        assertEquals("0 s/d", demoRateText(-0.4))
        assertEquals("0 s/d", demoRateText(0.4))
        assertEquals("−1 s/d", demoRateText(-0.6))
    }
}
