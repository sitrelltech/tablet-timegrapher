// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.takesIn
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A take opened from Takes is read with its own calibre, beat rate and lift. A pick on the Calibre
 * card re-read it with Settings' calibre, rate and lift besides the one picked, so the bench named,
 * and read, another watch (DECISIONS 85).
 */
@RunWith(AndroidJUnit4::class)
class OpenedTakeTest {
    private val rate = 48_000

    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    private fun writeWav(f: File, seconds: Double) {
        val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
        val n = (seconds * rate).toInt()
        val data = ByteBuffer.allocate(44 + 2 * n).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + 2 * n).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(2 * rate).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(2 * n)
        for (i in 0 until n) data.putShort((sound[i % sound.size] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        f.writeBytes(data.array())
    }

    @Test
    fun aLiftPickedReReadsAnOpenedTakeWithItsOwnCalibreAndRate() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        // Settings name another watch: a calibre of 28,800 bph.
        vm.update { AppSettings(calibre = "Omega 2500") }
        val dir = File(vm.takesDir, "2026-01-03T00-00-00_DU").apply { deleteRecursively(); mkdirs() }
        try {
            // Heard with no calibre, at a rate set by hand.
            writeWav(File(dir, "audio-001.wav"), 30.0)
            File(dir, "session.json").writeText(
                """{"watch": "", "calibre": "", "bph": 21600, "position": "DU", "first_position": "DU", "sample_rate": $rate,""" +
                    """ "bits": 16, "duration_s": 30.0, "segments": ["audio-001.wav"], "notes": []}""",
            )
            val take = takesIn(vm.takesDir.absolutePath).first { it.dir == dir.absolutePath }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.openTake(take) }
            await("opened", 60_000) { vm.engine.snapshot.value?.source?.kind == "take" }
            assertNull("heard with no calibre", vm.engine.snapshot.value?.calibre)
            assertEquals(21_600, vm.engine.snapshot.value?.cards?.beatRate?.set)
            // A lift picked on the Calibre card.
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.pickLift(50.0) }
            await("read again at 50°", 30_000) { vm.engine.snapshot.value?.cards?.lift?.deg == 50.0 }
            val after = vm.engine.snapshot.value!!
            assertNull("still its own calibre, none: ${after.calibre}", after.calibre)
            assertEquals("still its own rate", 21_600, after.cards.beatRate.set)
        } finally {
            vm.engine.close()
            dir.deleteRecursively()
            vm.update { AppSettings() }
        }
    }

    /**
     * A beat rate, lift or calibre picked on the Calibre card for a take opened from Takes is that
     * take's own: Settings, and with them the next Listen, are left as they were, as the desktop app
     * keeps a microphone's watch aside while a recording is open. A rate picked there moved Settings'
     * rate, and the next Listen started at it (DECISIONS 109).
     */
    @Test
    fun whatIsPickedOnAnOpenedTakeStaysWithThatTake() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        // Settings name another watch, a calibre of 21,600 bph, and the next Listen is the demo watch's.
        vm.update { AppSettings(calibre = "Seiko NH35A", input = InputKind.Demo) }
        val dir = File(vm.takesDir, "2026-01-04T00-00-00_DU").apply { deleteRecursively(); mkdirs() }
        try {
            writeWav(File(dir, "audio-001.wav"), 30.0)
            File(dir, "session.json").writeText(
                """{"watch": "", "calibre": "", "bph": 21600, "position": "DU", "first_position": "DU", "sample_rate": $rate,""" +
                    """ "bits": 16, "duration_s": 30.0, "segments": ["audio-001.wav"], "notes": []}""",
            )
            val take = takesIn(vm.takesDir.absolutePath).first { it.dir == dir.absolutePath }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.openTake(take) }
            await("opened", 60_000) { vm.engine.snapshot.value?.source?.kind == "take" }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.pickBph(18_000) }
            await("read again at 18,000", 60_000) { vm.engine.snapshot.value?.cards?.beatRate?.set == 18_000 }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.pickLift(50.0) }
            await("read again at 50°", 60_000) { vm.engine.snapshot.value?.cards?.lift?.deg == 50.0 }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.pickCalibre("Omega 2500") }
            await("read again as an Omega 2500", 60_000) { vm.engine.snapshot.value?.calibre == "Omega 2500" }
            val s = vm.settings.value
            assertEquals("Settings' calibre", "Seiko NH35A", s.calibre)
            assertNull("Settings' rate: the calibre's", s.bph)
            assertNull("Settings' lift: the calibre's", s.liftDeg)
            // The next Listen starts from Settings: the NH35A at its own 21,600. Pressed once the take
            // has been read and stopped, as Listen can only be pressed then: while an opened take is
            // read it is listening, the button is Stop, and a start asked for is refused (DECISIONS 190).
            await("the take read and stopped", 60_000) { vm.engine.phase.value == Phase.Stopped }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            await("listening to the demo watch", 30_000) {
                vm.engine.phase.value == Phase.Listening && vm.engine.snapshot.value?.source?.kind == "demo"
            }
            assertEquals("Seiko NH35A", vm.engine.snapshot.value?.calibre)
            assertEquals(21_600, vm.engine.snapshot.value?.cards?.beatRate?.set)
        } finally {
            vm.engine.close()
            dir.deleteRecursively()
            vm.update { AppSettings() }
        }
    }

    /**
     * A change of calibre, beat rate or lift in Settings, with a take opened from Takes on the bench,
     * leaves that take alone: it is not read again and reads on with its own, and Settings' are the
     * next Listen's. It was read again with Settings' change (DECISIONS 114).
     */
    @Test
    fun aChangeInSettingsLeavesAnOpenedTakeAlone() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        vm.update { AppSettings(calibre = "Seiko NH35A", input = InputKind.Demo) }
        val dir = File(vm.takesDir, "2026-01-05T00-00-00_DU").apply { deleteRecursively(); mkdirs() }
        try {
            writeWav(File(dir, "audio-001.wav"), 30.0)
            File(dir, "session.json").writeText(
                """{"watch": "", "calibre": "", "bph": 21600, "position": "DU", "first_position": "DU", "sample_rate": $rate,""" +
                    """ "bits": 16, "duration_s": 30.0, "segments": ["audio-001.wav"], "notes": []}""",
            )
            val take = takesIn(vm.takesDir.absolutePath).first { it.dir == dir.absolutePath }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.openTake(take) }
            await("opened", 60_000) { vm.engine.snapshot.value?.source?.kind == "take" && vm.engine.snapshot.value?.beingRead == false }
            val before = vm.engine.snapshot.value!!
            // Settings > Watch: another calibre, then a rate and a lift set by hand.
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                vm.setCalibre("Omega 8500")
                vm.setBph(18_000)
                vm.setLift(50.0)
            }
            val s = vm.settings.value
            assertEquals("Omega 8500", s.calibre)
            assertEquals(18_000, s.bph)
            assertEquals(50.0, s.liftDeg)
            // Given time to be read again, were it to be: it reads on with its own.
            Thread.sleep(2_000)
            val after = vm.engine.snapshot.value!!
            assertNull("its own calibre, none: ${after.calibre}", after.calibre)
            assertEquals("its own rate", 21_600, after.cards.beatRate.set)
            assertEquals("its own lift", before.cards.lift.deg, after.cards.lift.deg, 1e-9)
            assertEquals("not read again", false, after.beingRead)
            // The next Listen is Settings'.
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            await("listening to the demo watch", 30_000) {
                vm.engine.phase.value == Phase.Listening && vm.engine.snapshot.value?.source?.kind == "demo"
            }
            val next = vm.engine.snapshot.value!!
            assertEquals("Omega 8500", next.calibre)
            assertEquals(18_000, next.cards.beatRate.set)
            assertEquals(50.0, next.cards.lift.deg, 1e-9)
        } finally {
            vm.engine.close()
            dir.deleteRecursively()
            vm.update { AppSettings() }
        }
    }

    /** A take of [seconds] kept in Takes as [name], as core's recorder leaves one. */
    private fun keptTake(vm: BenchViewModel, name: String, seconds: Double): File {
        val dir = File(vm.takesDir, name).apply { deleteRecursively(); mkdirs() }
        writeWav(File(dir, "audio-001.wav"), seconds)
        File(dir, "session.json").writeText(
            """{"watch": "", "calibre": "", "bph": 21600, "position": "DU", "first_position": "DU", "sample_rate": $rate,""" +
                """ "bits": 16, "duration_s": $seconds, "segments": ["audio-001.wav"], "notes": []}""",
        )
        return dir
    }

    /**
     * A take opened from Takes and deleted there once it is open leaves the bench empty, as the desktop
     * app's does. It stayed on show with its sound gone, and a beat rate picked for it then read
     * nothing again and said nothing (DECISIONS 192).
     */
    @Test
    fun deletingTheTakeOnShowEmptiesTheBench() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        val dir = keptTake(vm, "2026-01-06T00-00-00_DU", 30.0)
        try {
            val take = takesIn(vm.takesDir.absolutePath).first { it.dir == dir.absolutePath }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.openTake(take) }
            await("opened", 60_000) { vm.engine.phase.value == Phase.Stopped && vm.engine.snapshot.value?.source?.kind == "take" }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.deleteTake(take) }
            await("deleted", 30_000) { !dir.exists() }
            await("the bench emptied", 10_000) { vm.engine.phase.value == Phase.Idle && vm.engine.snapshot.value == null }
            assertNull("no take opened on the bench", vm.openedTake.value)
        } finally {
            vm.engine.close()
            dir.deleteRecursively()
        }
    }

    /**
     * The take on the bench is not deleted while it is being opened: said, as the desktop app says a
     * take being played. Deleted as it was read, a take of over an hour failed at an hour not yet read
     * (DECISIONS 192).
     */
    @Test
    fun aTakeIsNotDeletedWhileItIsBeingOpened() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        // Ten minutes of sound: seconds to read whole here.
        val dir = keptTake(vm, "2026-01-07T00-00-00_DU", 600.0)
        try {
            val take = takesIn(vm.takesDir.absolutePath).first { it.dir == dir.absolutePath }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.openTake(take) }
            await("being read", 60_000) { vm.engine.phase.value == Phase.Listening && vm.engine.snapshot.value?.beingRead == true }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.deleteTake(take) }
            // Time for a Delete to be done, were it to be.
            Thread.sleep(2_000)
            assertTrue("said: ${vm.engine.problem.value}", vm.engine.problem.value?.contains("Press Stop first") == true)
            assertTrue("still in Takes", File(dir, "session.json").isFile)
        } finally {
            vm.engine.close()
            dir.deleteRecursively()
        }
    }
}
