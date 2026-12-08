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
import com.sitrelltech.tablettimegrapher.core.TakeDoc
import com.sitrelltech.tablettimegrapher.core.takesIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/**
 * Share, Save a Copy and Delete while an hour of a take is being kept as FLAC, and keeping after a
 * start that fails (DECISIONS 49). Each waits for the hour under way, and keeping goes on after.
 */
@RunWith(AndroidJUnit4::class)
class WhileStillTest {
    private val rate = 48_000
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val bench = lazy {
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        // What the view model keeps as it starts is done before a take is made here (DECISIONS 197).
        runBlocking { withTimeout(30_000) { made!!.startUp.join() } }
        made!!
    }
    private val vm: BenchViewModel by bench
    private val made = mutableListOf<File>()

    @After
    fun tidyUp() {
        // The test's engine let go, as the screen's is when it goes (DECISIONS 158).
        if (bench.isInitialized()) vm.engine.close()
        FlacKeeper.busy = { false }
        made.forEach { it.deleteRecursively() }
    }

    /** A kept take of [seconds], its one hour left a WAV, as Stop leaves it. */
    private fun takeHoldingWav(name: String, seconds: Double): TakeDoc {
        val dir = File(vm.takesDir, name).apply { deleteRecursively(); mkdirs() }
        made += dir
        val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
        val n = (seconds * rate).toInt()
        val data = ByteBuffer.allocate(44 + 2 * n).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + 2 * n).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(2 * rate).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(2 * n)
        for (i in 0 until n) data.putShort((sound[i % sound.size] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        File(dir, "audio-001.wav").writeBytes(data.array())
        File(dir, "session.json").writeText(
            """{"watch": "", "calibre": "", "position": "DU", "first_position": "DU", "sample_rate": $rate,""" +
                """ "bits": 16, "duration_s": $seconds, "segments": ["audio-001.wav"], "notes": []}""",
        )
        return takesIn(vm.takesDir.absolutePath).first { it.dir == dir.absolutePath }
    }

    /** Begin keeping the takes as FLAC, as Stop does, and wait until an hour is being encoded. */
    private fun caughtMidHour(dir: File) {
        FlacKeeper.busy = { false }
        FlacKeeper.release()
        FlacKeeper.keepPending(vm.takesDir)
        // Looked for as often as this: the hour's FLAC is written and checked in a second or two.
        val until = System.currentTimeMillis() + 30_000
        while (dir.list().orEmpty().none { it.endsWith(".part") }) {
            assertTrue("an hour being kept: ${dir.list()?.toList()}", System.currentTimeMillis() < until)
            Thread.sleep(2)
        }
    }

    @Test
    fun aTakeSharedMidHourIsPackedWholeAsFlac() = runBlocking {
        val take = takeHoldingWav("2026-01-03T00-00-00_DU", 600.0)
        val dir = File(take.dir)
        caughtMidHour(dir)
        val zip = vm.zipTake(take)!!
        val names = ZipFile(zip).use { z -> z.entries().toList().associate { it.name to it.size } }
        assertEquals(setOf("${dir.name}/audio-001.flac", "${dir.name}/session.json"), names.keys)
        assertEquals("the hour's FLAC whole", File(dir, "audio-001.flac").length(), names["${dir.name}/audio-001.flac"])
    }

    @Test
    fun aTakeDeletedMidHourStaysGone() {
        val take = takeHoldingWav("2026-01-04T00-00-00_DU", 600.0)
        val dir = File(take.dir)
        caughtMidHour(dir)
        vm.deleteTake(take)
        val until = System.currentTimeMillis() + 60_000
        while (dir.exists() || vm.deleting.value.isNotEmpty()) {
            assertTrue("deleted", System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
        Thread.sleep(1_000)
        assertFalse("nothing wrote it back", dir.exists())
    }

    /**
     * A take whose Delete waits on an hour being kept as FLAC is not opened meanwhile: refused, and
     * said. It opened, and its folder went as it was read (DECISIONS 192).
     */
    @Test
    fun aTakeWaitingToBeDeletedIsNotOpened() {
        val take = takeHoldingWav("2026-01-06T00-00-00_DU", 600.0)
        val dir = File(take.dir)
        caughtMidHour(dir)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            vm.deleteTake(take)
            vm.openTake(take)
        }
        val until = System.currentTimeMillis() + 60_000
        while (dir.exists()) {
            assertTrue("deleted", System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
        Thread.sleep(1_000)
        assertEquals("not opened", Phase.Idle, vm.engine.phase.value)
        assertTrue("said: ${vm.engine.problem.value}", vm.engine.problem.value?.contains("being deleted") == true)
    }

    /** A start that fails lets keeping go on, as a Stop does: it was held for good. */
    @Test
    fun keepingGoesOnAfterAStartThatFails() {
        val take = takeHoldingWav("2026-01-05T00-00-00_DU", 30.0)
        val dir = File(take.dir)
        FlacKeeper.busy = { false }
        // A take that won't open: Open holds keeping, and the start fails.
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            vm.openTake(TakeDoc(dir = File(vm.takesDir, "no-such-take").absolutePath, name = "no-such-take"))
        }
        val until = System.currentTimeMillis() + 60_000
        while (!File(dir, "audio-001.flac").isFile) {
            assertTrue("kept as FLAC after the failed start: ${dir.list()?.toList()}", System.currentTimeMillis() < until)
            Thread.sleep(50)
        }
    }
}
