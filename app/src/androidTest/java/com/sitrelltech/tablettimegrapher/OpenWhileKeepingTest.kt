// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.FlacKeeper
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.takesIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A take of more than an hour opened just after Stop, while its last hour is being kept as FLAC.
 * The replay opens each hour's file only as it reaches it, and the keeping deletes the last hour's
 * WAV once its FLAC is written and checked. The take still opens whole: core reads an hour kept as
 * FLAC in place of a WAV that has gone (`audio::kept`, in its replay's `stream_while`). This holds
 * the app to that (DECISIONS 49).
 */
@RunWith(AndroidJUnit4::class)
class OpenWhileKeepingTest {
    private val rate = 48_000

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
    fun aTakeOpenedWhileItsLastHourIsKeptOpensWhole() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        val dir = File(vm.takesDir, "2026-01-02T00-00-00_DU").apply { deleteRecursively(); mkdirs() }
        try {
            // Its first "hour" kept as FLAC during the take, as core's recorder keeps each closed hour.
            val record = File(dir, "session.json")
            fun recordOf(vararg hours: String, seconds: Double) = record.writeText(
                """{"watch": "", "calibre": "", "position": "DU", "first_position": "DU", "sample_rate": $rate,""" +
                    """ "bits": 16, "duration_s": $seconds, "segments": [${hours.joinToString { "\"$it\"" }}], "notes": []}""",
            )
            writeWav(File(dir, "audio-001.wav"), 600.0)
            recordOf("audio-001.wav", seconds = 600.0)
            // Kept here as the keeper keeps an hour: allowed first, as it allows it before each. A take
            // heard by an earlier test leaves keeping stopped, as every take does until the keeper next runs.
            Native.stopKeepingAsFlac(false)
            Native.keepAsFlac(dir.absolutePath)
            assertTrue("the first hour is FLAC", File(dir, "audio-001.flac").isFile)
            // Its last hour left a WAV by Stop.
            writeWav(File(dir, "audio-002.wav"), 120.0)
            recordOf("audio-001.flac", "audio-002.wav", seconds = 720.0)
            val take = takesIn(vm.takesDir.absolutePath).first { it.dir == dir.absolutePath }
            // Stop's keeping begins, and the take is opened while its last hour is being encoded.
            FlacKeeper.busy = { false }
            FlacKeeper.keepPending(vm.takesDir)
            val begun = System.currentTimeMillis() + 30_000
            while (dir.list().orEmpty().none { it.endsWith(".part") }) {
                assertTrue("the last hour being kept: ${dir.list()?.toList()}", System.currentTimeMillis() < begun)
                Thread.sleep(2)
            }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.openTake(take) }
            val until = System.currentTimeMillis() + 300_000
            while (vm.engine.phase.value != Phase.Stopped || vm.engine.snapshot.value == null) {
                assertTrue("the take opened and ran to its end", System.currentTimeMillis() < until)
                Thread.sleep(50)
            }
            assertNull("no file missing: ${vm.engine.problem.value}", vm.engine.problem.value)
            assertEquals("both hours heard", 720.0, vm.engine.meter.value.seconds, 0.2)
        } finally {
            dir.deleteRecursively()
        }
    }
}
