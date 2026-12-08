// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The name a file picked for Play a File is copied in under (DECISIONS 126). A name of dots was kept,
 * and "." or ".." named the copy's folder or the one above it.
 */
class PlayNameTest {
    @Test
    fun noNameOrOnlyDotsIsCopiedInUnderTheNameForNone() {
        assertEquals(PLAY_NAME_NONE, playName(".."))
        assertEquals(PLAY_NAME_NONE, playName("."))
        assertEquals(PLAY_NAME_NONE, playName(""))
        assertEquals(PLAY_NAME_NONE, playName(null))
    }

    @Test
    fun aNameKeepsItsPlainLettersAndDots() {
        assertEquals("Omega_3861_take.flac", playName("Omega 3861 take.flac"))
        assertEquals("a..b.wav", playName("a..b.wav"))
        assertEquals("_..wav", playName("/..wav"))
    }
}
