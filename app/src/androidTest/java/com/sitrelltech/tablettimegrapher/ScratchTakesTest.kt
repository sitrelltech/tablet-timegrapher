// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.ScratchTakes
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A take the app could not stop: closed or killed while it listened, or the tablet run flat. It was
 * left in the scratch folder, and the next Listen deleted it, though Keep Each Take was on.
 */
@RunWith(AndroidJUnit4::class)
class ScratchTakesTest {
    private lateinit var root: File
    private lateinit var scratchDir: File
    private lateinit var takesDir: File

    @Before
    fun folders() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        root = File(app.cacheDir, "scratch-takes-test").apply { deleteRecursively() }
        scratchDir = File(root, "scratch").apply { mkdirs() }
        takesDir = File(root, "takes").apply { mkdirs() }
    }

    @After
    fun tidyUp() {
        root.deleteRecursively()
    }

    /** Give [s] [seconds] of the demo watch, in tenths of a second, and wait until it has taken it in. */
    private fun hear(s: Session, seconds: Double) {
        // As the app's microphone names the input once Android has picked it.
        s.setInput("test:mic", "Test Microphone", false)
        val rate = 48_000
        val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
        val frames = rate / 10
        val block = FloatArray(frames)
        val total = (seconds * rate).toLong()
        val started = System.nanoTime()
        var at = 0L
        while (at < total) {
            val n = minOf(frames.toLong(), total - at).toInt()
            for (i in 0 until n) block[i] = sound[((at + i) % sound.size).toInt()]
            s.push(block, n)
            at += n
            // At the pace a microphone brings them: core refuses an input that runs ahead of real time.
            val wait = (started + (at * 1e9 / rate).toLong() - System.nanoTime()) / 1_000_000
            if (wait > 0) Thread.sleep(wait)
        }
        val until = System.currentTimeMillis() + 30_000
        while ((s.meter()?.seconds ?: 0.0) < seconds - 0.01) {
            assertTrue("the sound taken in: ${s.meter()?.seconds} s of $seconds", System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    /**
     * A microphone's take of [seconds] of the demo watch, let go as the screen that held it went
     * (Back, the app closed): its files are finished, but it was never moved into Takes. A take
     * killed outright, its record behind its sound, is brought up to it by the bridge
     * (bridge/tests/left_behind.rs).
     */
    private fun leftUnstopped(seconds: Double): File {
        val dir: String
        Session.microphone(SessionConfig(sampleRate = 48_000, device = "Test Microphone", saveDir = scratchDir.absolutePath)).use { s ->
            hear(s, seconds)
            dir = s.snapshot(30.0)!!.status.takeDir!!
        }
        return File(dir)
    }

    private fun lengthOf(take: File): Double =
        Json.parseToJsonElement(File(take, "session.json").readText()).jsonObject["duration_s"]!!.jsonPrimitive.double

    @Test
    fun aTakeToKeepLeftUnstoppedIsKeptUpToItsSound() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        scratch.markKeep()
        val left = leftUnstopped(5.0)
        assertEquals(1, scratch.tidy(clear = false))
        val kept = File(takesDir, left.name)
        assertTrue("moved into Takes", kept.isDirectory)
        assertFalse("not left behind", left.exists())
        assertEquals("its record says what its sound holds", 5.0, lengthOf(kept), 0.11)
        assertFalse("no clock log, as at Stop", File(kept, "clock.csv").exists())
    }

    @Test
    fun aTakeToKeepLeftUnstoppedIsKeptAtTheNextListenNotDeleted() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        scratch.markKeep()
        val left = leftUnstopped(3.0)
        assertEquals(1, scratch.tidy(clear = true))
        assertTrue(File(takesDir, left.name).isDirectory)
        assertEquals("the scratch folder is clear for the next take", 0, scratchDir.listFiles().orEmpty().size)
    }

    @Test
    fun aTakeNotToKeepGoesAtTheNextListenAsBefore() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        val left = leftUnstopped(3.0)
        assertEquals(0, scratch.tidy(clear = false))
        assertTrue("left where it is until the next Listen", left.isDirectory)
        assertEquals(0, scratch.tidy(clear = true))
        assertFalse(left.exists())
        assertEquals(0, takesDir.listFiles().orEmpty().size)
    }

    @Test
    fun aTakeStillHeardIsLeftAlone() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        scratch.markKeep()
        Session.microphone(SessionConfig(sampleRate = 48_000, device = "Test Microphone", saveDir = scratchDir.absolutePath)).use { s ->
            hear(s, 3.0)
            val live = File(s.snapshot(30.0)!!.status.takeDir!!)
            assertEquals(0, scratch.tidy(clear = true))
            assertTrue("a take still heard is not touched", live.isDirectory)
        }
    }
}
