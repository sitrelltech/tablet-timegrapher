// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.takesIn
import com.sitrelltech.tablettimegrapher.settings.AppSettings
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
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.setLift(50.0) }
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
}
