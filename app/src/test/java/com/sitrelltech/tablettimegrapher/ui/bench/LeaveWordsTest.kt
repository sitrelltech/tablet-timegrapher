// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** What the sheet Back opens while a take is heard says of the take (DECISIONS 195). */
class LeaveWordsTest {
    /**
     * A take Save would not keep is not told to press Save: the demo watch, a file played or a take
     * opened from Takes, each said as Save says it.
     */
    @Test
    fun aTakeSaveWouldNotKeepIsToldWhyNotToPressSave() {
        val demo = "Only what the microphone hears is a take to keep. A recording played or the demo watch is not."
        val opened = "This take was opened from Takes: it is kept there already."
        for (why in listOf(demo, opened)) {
            val words = leaveKeptWords(kept = false, saveRefused = why)
            assertFalse(words, words.contains("press Save first"))
            assertEquals(why, words)
        }
    }

    @Test
    fun aMicrophonesTakeIsToldToPressSaveOrThatItIsKept() {
        assertEquals("It is not kept: press Save first to keep it.", leaveKeptWords(kept = false, saveRefused = null))
        assertEquals("It is kept in Takes.", leaveKeptWords(kept = true, saveRefused = null))
    }
}
