// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A chart's left gutter is as wide as its widest value mark needs. It was a fixed 64 dp, and a mark
 * wider than about 60 dp lost its first characters, its sign first: "+12.5 s/d" at the Larger text
 * size, "−120.5 s/d" at any (DECISIONS 95).
 */
class ChartGutterTest {
    @Test
    fun theGutterIsAsWideAsTheWidestMarkNeeds() {
        // In dp: 8 between a mark and the axis, and 4 more to spare.
        assertEquals(64f, chartGutter(widest = 40f, gap = 12f, least = 64f), 0f)
        assertEquals(76f, chartGutter(widest = 64f, gap = 12f, least = 64f), 0f)
        assertEquals(85f, chartGutter(widest = 73f, gap = 12f, least = 64f), 0f)
    }
}
