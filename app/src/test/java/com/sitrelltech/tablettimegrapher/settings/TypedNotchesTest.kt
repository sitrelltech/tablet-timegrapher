// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.settings

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** What Notch Out takes from what is typed into it, and that the settings can always be written with it. */
class TypedNotchesTest {
    @Test
    fun numbersAboveNothingAreTakenWithCommasOrSpacesBetween() {
        assertEquals(listOf(9000.0, 10000.0, 2280.5), typedNotches("9000, 10000 2280.5"))
        assertEquals(emptyList<Double>(), typedNotches(""))
        assertEquals(listOf(9000.0), typedNotches("9000, -5, 0, abc"))
    }

    @Test
    fun whatReadsAsANumberButIsNotOneIsLeftOut() {
        assertEquals(listOf(9000.0), typedNotches("Infinity, 1e999, NaN, 9000, -Infinity"))
    }

    @Test
    fun theSettingsAreWrittenWithWhateverWasTyped() {
        // As SettingsStore writes them: no special floating-point values allowed.
        val json = Json { encodeDefaults = true }
        for (typed in listOf("Infinity", "1e999", "NaN", "9000, 1e999")) {
            json.encodeToString(AppSettings.serializer(), AppSettings(notchHz = typedNotches(typed)))
        }
    }
}
