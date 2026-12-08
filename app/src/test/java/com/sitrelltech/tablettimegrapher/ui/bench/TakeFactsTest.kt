// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import com.sitrelltech.tablettimegrapher.core.TakeDoc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line under a take's name in Takes (DECISIONS 68 and 196). */
class TakeFactsTest {
    private val take = TakeDoc(
        dir = "/takes/2026-01-01T00-00-00_DU",
        name = "2026-01-01T00-00-00_DU",
        lengthText = "10:00",
        breaks = 1,
        sound = listOf("/takes/2026-01-01T00-00-00_DU/audio-001.flac"),
    )

    /** A take names the microphone it noted, as 68 says the Takes list does. */
    @Test
    fun aTakeIsNamedByTheMicrophoneItNoted() {
        val facts = takeFacts(take.copy(device = "USB Audio Device (USB)"), positions = "DU", size = "40 MB")
        assertTrue(facts, facts.contains("USB Audio Device (USB)"))
        assertEquals("10:00 · DU · 1 break · USB Audio Device (USB) · 40 MB", facts)
    }

    @Test
    fun aTakeWithNoMicrophoneNotedSaysNone() {
        assertEquals("10:00 · DU · 1 break · 40 MB", takeFacts(take, positions = "DU", size = "40 MB"))
        assertEquals("10:00 · DU · 1 break · 40 MB", takeFacts(take.copy(device = " "), positions = "DU", size = "40 MB"))
        assertEquals("10:00 · no sound kept", takeFacts(take.copy(sound = emptyList(), breaks = 0), positions = "", size = "0 B"))
    }
}
