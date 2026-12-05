// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.FlacKeeper
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Stop closes a take's last hour as a WAV, and a kept take is kept as FLAC afterwards, in the
 * background, never while a take is heard or opened on the bench (DECISIONS 49).
 */
@RunWith(AndroidJUnit4::class)
class FlacKeeperTest {
    private val takes = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "flac-keeper-test")

    @After
    fun tidyUp() {
        FlacKeeper.busy = { false }
        takes.deleteRecursively()
    }

    private fun names(dir: File) = dir.list().orEmpty().toList()

    @Test
    fun aKeptTakeBecomesFlacOnceTheBenchIsFree() {
        takes.deleteRecursively()
        takes.mkdirs()
        val rate = 48_000
        val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
        val dir: File
        Session.microphone(SessionConfig(sampleRate = rate, device = "Test Microphone", saveDir = takes.absolutePath)).use { s ->
            s.setInput("test:mic", "Test Microphone", false)
            val frames = rate / 10
            val block = FloatArray(frames)
            val started = System.nanoTime()
            for (sent in 1..30) {
                for (i in 0 until frames) block[i] = sound[((sent * frames + i) % sound.size)]
                s.push(block, frames)
                val wait = (started + (sent / 10.0 * 1e9).toLong() - System.nanoTime()) / 1_000_000
                if (wait > 0) Thread.sleep(wait)
            }
            dir = File(s.snapshot(30.0)!!.status.takeDir!!)
        }
        assertTrue("a WAV at Stop: ${names(dir)}", names(dir).any { it.endsWith(".wav") })
        // A take on the bench: nothing is kept as FLAC meanwhile.
        FlacKeeper.busy = { true }
        FlacKeeper.keepPending(takes)
        Thread.sleep(2_000)
        assertTrue("still a WAV while busy: ${names(dir)}", names(dir).any { it.endsWith(".wav") })
        // The bench free: it is.
        FlacKeeper.busy = { false }
        FlacKeeper.keepPending(takes)
        val until = System.currentTimeMillis() + 30_000
        while (!names(dir).any { it.endsWith(".flac") } || names(dir).any { it.endsWith(".wav") }) {
            assertTrue("kept as FLAC: ${names(dir)}", System.currentTimeMillis() < until)
            Thread.sleep(50)
        }
    }
}
