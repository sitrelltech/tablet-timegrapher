// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether the take on the bench was opened from Takes, as the Calibre card's picks go by it. In a
 * take's first moments the snapshot on the bench is the last take's, and the picks went by it
 * (DECISIONS 201).
 */
class OpenedFromTakesTest {
    /**
     * An opened take starting after a microphone's take, whose snapshot is still on the bench, is
     * opened: a pick is the take's own, and Settings are left as they were (DECISIONS 109). It was
     * taken for the microphone's, and the pick set Settings too.
     */
    @Test
    fun anOpenedTakeStartingAfterAMicrophonesIsOpened() {
        assertTrue(openedFromTakes(noted = "take", kind = "microphone"))
    }

    /**
     * A microphone's take starting after an opened take, whose snapshot is still on the bench, is not
     * opened: a pick sets Settings as well as the take. It was taken for the opened take, and Settings
     * were left as they were.
     */
    @Test
    fun aMicrophonesTakeStartingAfterAnOpenedOneIsNotOpened() {
        assertFalse(openedFromTakes(noted = "microphone", kind = "take"))
    }

    /** Once the take's own snapshot is on the bench, it goes by that, as it did before. */
    @Test
    fun onceItsSnapshotHasComeItGoesByIt() {
        assertTrue(openedFromTakes(noted = null, kind = "take"))
        assertFalse(openedFromTakes(noted = null, kind = "microphone"))
        assertFalse(openedFromTakes(noted = null, kind = null))
    }
}
