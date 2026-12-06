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

    /** A rate typed off the standard ones heads the list, so the rate in use is ticked (#2224). */
    @Test
    fun aRateTypedOffTheStandardOnesHeadsTheList() {
        val typed = rateMenuItems(table = 21_600, found = null, set = 17_570, autoText = null, standard = standard, typed = 17_570)
        assertEquals(17_570, typed.first().value)
        assertEquals("17570 bph", typed.first().label)
        assertEquals("The Calibre's, 21600 bph", typed[1].label)
        // A standard rate typed is already in the list: none added.
        val standardTyped = rateMenuItems(table = null, found = null, set = 18_000, autoText = null, standard = standard, typed = 18_000)
        assertEquals("Auto", standardTyped.first().label)
        assertEquals(1, standardTyped.count { it.value == 18_000 })
    }

    @Test
    fun withNoCalibreRateItIsAuto() {
        val items = rateMenuItems(table = null, found = 28_800, set = null, autoText = "28800 bph found", standard = standard)
        assertEquals("Auto", items.first().label)
        assertEquals("28800 bph found", items.first().caption)
        assertEquals("Hold 28800 bph", items[1].label)
    }
}
