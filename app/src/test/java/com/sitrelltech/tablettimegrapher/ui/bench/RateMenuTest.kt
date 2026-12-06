// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Calibre card's beat rate menu names its first item as Settings does. With a calibre that has a
 * rate of its own it said "Auto", but gave the calibre's rate, never one heard (DECISIONS 98).
 */
class RateMenuTest {
    private val standard = listOf(18_000, 21_600, 28_800, 36_000)

    @Test
    fun withACalibresRateTheFirstItemIsTheCalibres() {
        val items = rateMenuItems(table = 21_600, found = null, set = 21_600, autoText = "21600 bph found", standard = standard)
        assertEquals("The Calibre's, 21600 bph", items.first().label)
        assertEquals(null, items.first().value)
    }

    @Test
    fun withNoCalibreRateItIsAuto() {
        val items = rateMenuItems(table = null, found = 28_800, set = null, autoText = "28800 bph found", standard = standard)
        assertEquals("Auto", items.first().label)
        assertEquals("28800 bph found", items.first().caption)
        assertEquals("Hold 28800 bph", items[1].label)
    }
}
