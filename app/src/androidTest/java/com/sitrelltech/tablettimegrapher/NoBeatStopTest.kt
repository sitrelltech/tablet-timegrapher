// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.Manifest
import android.app.ActivityManager
import android.app.Application
import android.media.MediaRecorder
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.sitrelltech.tablettimegrapher.audio.MicCapture
import com.sitrelltech.tablettimegrapher.audio.SoundCapture
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.CoreInfo
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.MinuteRange
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.concurrent.thread

/**
 * Stop With No Beat (#1934): a microphone's take whose watch has stopped stops by itself, as Stop
 * stops it, once no beat has been heard for the minutes set. Core's rule decides, in the bridge
 * (`bridge/tests/no_beat.rs`); the app stops the take and says why.
 */
@RunWith(AndroidJUnit4::class)
class NoBeatStopTest {
    @get:Rule
    val microphone: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(50)
        }
    }

    private fun bench(): BenchViewModel {
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        return made!!
    }

    /** It is on to begin with, at core's own ten minutes, from ten to sixty. */
    @Test
    fun itIsOnAtCoresTenMinutesToBeginWith() {
        assertEquals(MinuteRange(least = 10, most = 60, default = 10), CoreInfo.instance.noBeatStopMin)
        assertTrue(AppSettings().noBeatStop)
        assertNull("core's minutes, none picked", AppSettings().noBeatStopMin)
    }

    /**
     * A microphone's take is given it as it starts and as Settings changes, and its meter, read every
     * second on screen or off, says nothing while a watch has not stopped.
     */
    @Test
    fun aMicrophonesTakeIsGivenItAndItsMeterSaysNothingYet() {
        Session.microphone(SessionConfig(device = "Test Microphone", noBeatStopMin = 10)).use { s ->
            val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), 48_000, 1.0)
            s.push(sound, sound.size)
            s.setNoBeatStop(null)
            s.setNoBeatStop(60)
            Thread.sleep(300)
            assertFalse(s.meter()!!.noBeat)
            assertNull(s.snapshot(30.0)!!.status.noBeatStop)
        }
    }

    /**
     * A watch on a microphone, heard for 30 s and then stopped on its stand: ten minutes on, the take
     * stops as Stop stops it, is kept as asked, is no longer heard in the foreground, and the status
     * line says why. Played at a microphone's pace (core refuses a microphone faster than real time),
     * so it takes ten and a half minutes: it runs only when asked for, with `-e long true`.
     */
    @Test
    fun aWatchThatStopsHasItsTakeStoppedAndKept() {
        assumeTrue(
            "ten and a half minutes: run it with -e long true",
            InstrumentationRegistry.getArguments().getString("long") == "true",
        )
        // Listen is pressed on the bench, on screen: only then may a service hear the microphone.
        val screen = ActivityScenario.launch(MainActivity::class.java)
        val vm = bench()
        vm.engine.microphoneOf = { StoppingWatch(runsS = 30.0) }
        vm.update { AppSettings(input = InputKind.Microphone, saveTakes = true) }
        val before = vm.takesDir.list().orEmpty().toSet()
        var kept: File? = null
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            await("listening", 15_000) { vm.engine.phase.value == Phase.Listening }
            await("in the foreground while it is heard", 10_000) { inTheForeground() }
            // Ten minutes after its last beat, and a few seconds for the poll and Stop.
            await("stopped by itself", 30_000L + 600_000L + 30_000L) { vm.engine.phase.value == Phase.Stopped }
            val said = vm.engine.note.value
            assertTrue("$said", said?.startsWith("Stopped listening. No beat heard since ") == true)
            await("no longer in the foreground once stopped", 10_000) { !inTheForeground() }
            await("kept in Takes", 30_000) { (vm.takesDir.list().orEmpty().toSet() - before).isNotEmpty() }
            kept = File(vm.takesDir, (vm.takesDir.list().orEmpty().toSet() - before).single())
            val record = File(kept, "session.json").readText()
            val length = Regex("\"duration_s\": ([0-9.]+)").find(record)?.groupValues?.get(1)?.toDouble()
            assertNotNull(record, length)
            assertTrue("$length s: the take runs ten minutes past its last beat", length!! in 625.0..640.0)
        } finally {
            vm.engine.close()
            kept?.deleteRecursively()
            vm.update { AppSettings() }
            screen.close()
        }
    }

    /** Whether this app has a service in the foreground. */
    @Suppress("DEPRECATION")
    private fun inTheForeground(): Boolean =
        app.getSystemService(ActivityManager::class.java).getRunningServices(20)
            .any { it.service.packageName == app.packageName && it.foreground }

    /**
     * A microphone that hears core's synthetic watch for [runsS] seconds, then the faint hiss of a
     * stopped watch on its stand, a tenth of a second a block at a microphone's pace. Other tests stand
     * it in for the microphone too.
     */
    internal class StoppingWatch(private val runsS: Double) : SoundCapture {
        @Volatile private var running = false
        private var reader: Thread? = null

        override fun open() = MicCapture.Opened(48_000, 16, "Test Microphone", MediaRecorder.AudioSource.MIC, true, emptyList())

        override fun start(
            onBlock: (FloatArray, Int) -> Unit,
            onShortBlock: (ShortArray, Int) -> Unit,
            onError: (String) -> Unit,
            onRouted: (String, String, Boolean) -> Unit,
            onRerouted: (String, String, Boolean) -> Unit,
        ) {
            val watch = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), 48_000, runsS)
            running = true
            reader = thread(name = "test-microphone", isDaemon = true) {
                onRouted("test:microphone", "Test Microphone", false)
                val frames = 4_800
                val block = FloatArray(frames)
                val started = System.nanoTime()
                var sent = 0L
                var seed = 0x5eedL
                while (running) {
                    for (i in 0 until frames) {
                        val at = sent * frames + i
                        block[i] = if (at < watch.size) {
                            watch[at.toInt()]
                        } else {
                            seed = seed * 6_364_136_223_846_793_005L + 1_442_695_040_888_963_407L
                            ((seed ushr 40).toFloat() / (1L shl 24).toFloat() - 0.5f) * 0.002f
                        }
                    }
                    onBlock(block, frames)
                    sent++
                    val wait = (started + sent * 100_000_000L - System.nanoTime()) / 1_000_000
                    if (wait > 0) Thread.sleep(wait)
                }
            }
        }

        override fun stop() {
            running = false
            reader?.join(2_000)
            reader = null
        }
    }
}
