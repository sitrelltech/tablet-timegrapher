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
import java.nio.ByteBuffer
import java.nio.ByteOrder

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

    /** A kept take named [name] whose one hour, [seconds] long, is still a WAV, as Stop leaves it. */
    private fun takeHoldingWav(name: String, seconds: Double): File {
        val dir = File(takes, name).apply { mkdirs() }
        val rate = 48_000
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
        return dir
    }

    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(50)
        }
    }

    /** Whether the take [dir]'s hour is kept as FLAC: its FLAC there, its WAV gone. */
    private fun keptAsFlac(dir: File) = File(dir, "audio-001.flac").isFile && !File(dir, "audio-001.wav").exists()

    /**
     * Keeping begun before a pause never goes on after it: the hour under way is finished, and the
     * takes after it wait until keeping is asked for again, as after the next Stop. Held by keeping's
     * count of pauses, which had no test of its own (DECISIONS 157).
     */
    @Test
    fun keepingPausedMidHourGoesOnOnlyWhenAskedAgain() {
        takes.deleteRecursively()
        takes.mkdirs()
        // Kept one after the other, oldest first.
        val first = takeHoldingWav("2026-01-06T00-00-00_DU", 600.0)
        val second = takeHoldingWav("2026-01-07T00-00-00_DU", 600.0)
        FlacKeeper.busy = { false }
        FlacKeeper.release()
        FlacKeeper.keepPending(takes)
        val until = System.currentTimeMillis() + 30_000
        while (names(first).none { it.endsWith(".part") }) {
            assertTrue("the first take's hour being kept: ${names(first)}", System.currentTimeMillis() < until)
            Thread.sleep(2)
        }
        // A take heard meanwhile pauses keeping.
        FlacKeeper.pause()
        await("the hour under way finished: ${names(first)}", 30_000) { keptAsFlac(first) }
        Thread.sleep(3_000)
        assertTrue("the next take left a WAV: ${names(second)}", names(second).toSet() == setOf("audio-001.wav", "session.json"))
        // Asked for again, as after the next Stop.
        FlacKeeper.keepPending(takes)
        await("kept as FLAC once asked again: ${names(second)}", 30_000) { keptAsFlac(second) }
    }
}
