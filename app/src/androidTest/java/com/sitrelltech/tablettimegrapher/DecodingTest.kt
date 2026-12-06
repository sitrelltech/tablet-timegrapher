// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.core.fullWindsIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Each of the bridge's documents read through the boundary once, as the app reads it: a field
 * named one way in the bridge and another here would show only on the tablet, as "A reading could
 * not be shown". And a microphone's 16-bit sound, which some inputs give in place of floats, read
 * as the floats are (DECISIONS 103).
 */
@RunWith(AndroidJUnit4::class)
class DecodingTest {
    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    private fun figure(text: String?): Double =
        text?.replace('−', '-')?.filter { it.isDigit() || it == '-' || it == '.' }?.toDouble() ?: Double.NaN

    @Test
    fun theProfileTheScopeAReadingOverAndTheFullWindTestsAreRead() {
        Session.demo(SessionConfig(averageS = 20.0), DemoWatch(seconds = 30.0, speed = 25.0)).use { s ->
            await("the demo watch's end", 120_000) { s.snapshot(30.0)?.ended == true }
            s.stop()
            val profiles = assertNotNullValue(s.profiles())
            assertNotNull("the Tick's profile", profiles.tick)
            assertTrue("the level's marks", profiles.marks.isNotEmpty())
            val decibels = assertNotNullValue(s.profiles(decibels = true))
            assertEquals("decibels", decibels.scale)
            val scope = assertNotNullValue(s.scope("20", 8))
            assertEquals("20", scope.span)
            assertTrue("traces", scope.tick.isNotEmpty() && scope.tock.isNotEmpty())
            val over = assertNotNullValue(s.readingOver(25.0, 10.0))
            assertEquals(25.0, over.endS, 0.0)
            assertEquals(5.0, figure(over.cards.rate.figure), 1.0)
        }
        val none = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "no-full-winds").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val winds = fullWindsIn(none.absolutePath)
            assertTrue(winds.tests.isEmpty())
            assertTrue("says why there are none: ${winds.none}", winds.none.isNotBlank())
        } finally {
            none.deleteRecursively()
        }
    }

    @Test
    fun aMicrophonesSixteenBitSoundIsReadAsItsFloatsAre() {
        val rate = 48_000
        val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
        val frames = rate / 10
        val block = ShortArray(frames)
        var at = 0
        Session.microphone(SessionConfig(sampleRate = rate, device = "Test Microphone", software = "DecodingTest")).use { s ->
            val started = System.nanoTime()
            for (sent in 1..150) {
                for (i in 0 until frames) block[i] = (sound[(at + i) % sound.size] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                at = (at + frames) % sound.size
                s.push(block, frames)
                // A tenth of a second apart, as a microphone brings them.
                val due = started + (sent * 100_000_000L)
                while (System.nanoTime() < due) Thread.sleep(1)
            }
            await("the sound read", 30_000) { (s.meter()?.seconds ?: 0.0) >= 14.9 }
            s.stop()
            val snap = assertNotNullValue(s.snapshot(30.0))
            assertEquals("the rate", 5.0, figure(snap.cards.rate.figure), 0.5)
            assertEquals("the amplitude", 270.0, figure(snap.cards.amplitude.figure), 3.0)
        }
    }

    private fun <T : Any> assertNotNullValue(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
