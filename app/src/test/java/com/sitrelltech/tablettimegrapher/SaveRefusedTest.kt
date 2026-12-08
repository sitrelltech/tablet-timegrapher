// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.settings.InputKind
import com.sitrelltech.tablettimegrapher.ui.bench.leaveKeptWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What Save would do with the take on the bench, as Save and the Back sheet say it, in the take's
 * first moments: until its first snapshot the snapshot on the bench is the last take's, and Save and
 * the sheet gave the last take's reason (DECISIONS 198).
 */
class SaveRefusedTest {
    private val opened = "This take was opened from Takes: it is kept there already."
    private val notHeard = "Only what the microphone hears is a take to keep. A recording played or the demo watch is not."
    private val notRecorded = "This take's sound was not recorded, so there is nothing to keep."
    private val deleted = "This take was deleted from Takes: its sound is gone, so there is nothing to keep."
    private val noTake = "There is no take on the bench yet. Listen starts one."
    private val pressSave = "It is not kept: press Save first to keep it."

    /** A microphone's take's folder as it is written, and a kept take's in Takes. */
    private val written = "/storage/scratch/2026-12-08T10-00-00_TT"
    private val inTakes = "/storage/takes/2026-12-07T10-00-00_TT"

    private val mic = InputKind.Microphone

    /**
     * Why Save would not keep a take noted as [noted], before its first snapshot, as it begins and as it
     * is heard, the last take's snapshot of [kind] and [takeDir] still on the bench.
     */
    private fun firstMoments(noted: String, kind: String?, takeDir: String?, deleted: Boolean = false): List<String?> =
        listOf(Phase.Starting, Phase.Listening).map { saveRefusedWhy(it, noted, kind, takeDir, mic, deleted) }

    /** The first take since the app opened, from the microphone, no snapshot yet: it was said not to be recorded. */
    @Test
    fun theFirstTakeFromTheMicrophoneIsOneToKeep() {
        for (why in firstMoments("microphone", kind = null, takeDir = null)) {
            assertNull(why, why)
            assertEquals(pressSave, leaveKeptWords(kept = false, saveRefused = why))
        }
    }

    /** A microphone's take after an opened take, its snapshot still on the bench: it was said to be in Takes already. */
    @Test
    fun aMicrophonesTakeAfterAnOpenedTakeIsOneToKeep() {
        for (why in firstMoments("microphone", kind = "take", takeDir = inTakes)) {
            assertNull(why, why)
            assertEquals(pressSave, leaveKeptWords(kept = false, saveRefused = why))
        }
    }

    /**
     * A microphone's take after one kept and deleted from Takes, the bench not yet told of the new
     * take: it was said to be deleted. A take is not in Takes before its first snapshot.
     */
    @Test
    fun aMicrophonesTakeAfterOneDeletedIsNotSaidToBeDeleted() {
        for (why in firstMoments("microphone", kind = "microphone", takeDir = written, deleted = true)) {
            assertNull(why, why)
        }
    }

    /**
     * The demo watch, a file or an opened take after a microphone's take, its snapshot still on the
     * bench: each was told to press Save, which keeps none of them.
     */
    @Test
    fun theDemoAFileOrAnOpenedTakeAfterAMicrophonesTakeIsNotToldToPressSave() {
        for ((noted, said) in listOf("demo" to notHeard, "file" to notHeard, "take" to opened)) {
            for (why in firstMoments(noted, kind = "microphone", takeDir = written)) {
                assertEquals(noted, said, why)
                val words = leaveKeptWords(kept = false, saveRefused = why)
                assertFalse(words, words.contains("press Save first"))
            }
        }
    }

    /** Once the snapshot on the bench is the take's own, Save goes by it, as it did before. */
    @Test
    fun onceItsSnapshotHasComeTheTakeGoesByIt() {
        assertEquals(opened, saveRefusedWhy(Phase.Listening, null, "take", inTakes, mic, false))
        assertEquals(notHeard, saveRefusedWhy(Phase.Listening, null, "demo", null, mic, false))
        assertEquals(notHeard, saveRefusedWhy(Phase.Stopped, null, "file", null, mic, false))
        assertEquals(notRecorded, saveRefusedWhy(Phase.Listening, null, "microphone", null, mic, false))
        assertEquals(deleted, saveRefusedWhy(Phase.Stopped, null, "microphone", written, mic, true))
        assertNull(saveRefusedWhy(Phase.Stopped, null, "microphone", written, mic, false))
        // By the take, not by Listen To switched with it on the bench (DECISIONS 82).
        assertNull(saveRefusedWhy(Phase.Listening, null, "microphone", written, InputKind.Demo, false))
        assertEquals(noTake, saveRefusedWhy(Phase.Idle, null, null, null, mic, false))
        assertEquals(noTake, saveRefusedWhy(Phase.Idle, null, null, null, InputKind.Demo, false))
    }

    /**
     * Whether the take on the bench is a microphone's goes by the kind noted until its first snapshot,
     * then by the snapshot, and with neither by Listen To.
     */
    @Test
    fun theTakeIsAMicrophonesByItsKindNotedThenByItsSnapshot() {
        assertTrue(hearsMicrophone(noted = "microphone", kind = "demo", listenTo = InputKind.Demo))
        assertFalse(hearsMicrophone(noted = "demo", kind = "microphone", listenTo = mic))
        assertTrue(hearsMicrophone(noted = null, kind = "microphone", listenTo = InputKind.Demo))
        assertFalse(hearsMicrophone(noted = null, kind = "file", listenTo = mic))
        assertTrue(hearsMicrophone(noted = null, kind = null, listenTo = mic))
        assertFalse(hearsMicrophone(noted = null, kind = null, listenTo = InputKind.File))
    }
}
