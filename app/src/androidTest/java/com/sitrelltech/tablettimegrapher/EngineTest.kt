// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import android.media.MediaRecorder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.audio.MicCapture
import com.sitrelltech.tablettimegrapher.audio.SoundCapture
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Engine
import com.sitrelltech.tablettimegrapher.core.Input
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.core.StallWatch
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * The engine with the app off screen. Its poll fetched and read a snapshot (and the profile, the
 * Scope and the positions table, if they had been on show) twice a second whether or not anything
 * was drawn. Off screen it now fetches nothing to be drawn, and still sees a take's end.
 */
@RunWith(AndroidJUnit4::class)
class EngineTest {
    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    @Test
    fun offScreenNothingIsFetchedToBeDrawnButTheEndIsSeen() {
        val engine = Engine()
        engine.setVisible(false)
        // Four seconds of the demo watch, as fast as it was heard.
        engine.start(Input.Demo(DemoWatch(bph = 21_600, seconds = 4.0, speed = 1.0)), SessionConfig(averageS = 20.0), 0)
        await("listening", 10_000) { engine.phase.value == Phase.Listening }
        await("sound taken in", 10_000) { engine.meter.value.seconds > 1.5 }
        assertNull("nothing fetched to be drawn while off screen", engine.snapshot.value)
        // Its end stops the take, though no snapshot said so.
        await("stopped at the demo's end", 20_000) { engine.phase.value == Phase.Stopped }
        assertNotNull("the take as it ended", engine.snapshot.value)
        engine.close()
    }

    @Test
    fun backOnScreenEverythingIsFetchedAgain() {
        val engine = Engine()
        engine.setVisible(false)
        engine.start(Input.Demo(DemoWatch(bph = 21_600, seconds = 6.0, speed = 1.0)), SessionConfig(averageS = 20.0), 0)
        await("sound taken in", 10_000) { engine.meter.value.seconds > 1.0 }
        assertNull(engine.snapshot.value)
        engine.setVisible(true)
        await("a snapshot once on screen", 5_000) { engine.snapshot.value != null }
        engine.close()
    }

    /**
     * Changes reach the take in the order they were made. Each was a coroutine of its own on the
     * shared pool, so two close together could reach the session either way round, and the take
     * was left with one before the last (DECISIONS 63). Each round ends on the value the round
     * before did not: ending each on the same, a round whose changes never landed passed on the
     * value the round before left (DECISIONS 135).
     */
    @Test
    fun changesReachTheTakeInTheOrderTheyWereMade() {
        val engine = Engine()
        try {
            engine.start(Input.Demo(DemoWatch(bph = 21_600, seconds = 120.0, speed = 1.0)), SessionConfig(averageS = 20.0), 0)
            await("sound taken in", 10_000) { engine.phase.value == Phase.Listening && engine.meter.value.seconds > 1.0 }
            repeat(5) { round ->
                val made = List(400) { i -> if ((i + round) % 2 == 0) 10.0 else 30.0 }
                for (seconds in made) engine.setAverage(seconds)
                // Once every change has landed, the snapshot holds still on the take's Average Over.
                var last: Double? = null
                var since = System.currentTimeMillis()
                val until = since + 20_000
                while (System.currentTimeMillis() - since < 1_000) {
                    assertTrue("the changes land", System.currentTimeMillis() < until)
                    val now = engine.snapshot.value?.averageS
                    if (now != last) {
                        last = now
                        since = System.currentTimeMillis()
                    }
                    Thread.sleep(20)
                }
                assertEquals("round $round: the last change made", made.last(), last ?: Double.NaN, 0.0)
            }
        } finally {
            engine.close()
        }
    }

    /**
     * A position picked a moment before Stop is the take's. Stop went straight to the take while the
     * pick waited its turn behind the changes made before it, and a stopped take keeps the
     * positions it was heard in, so the pick was dropped (DECISIONS 71).
     */
    @Test
    fun aPositionPickedJustBeforeStopIsKept() {
        val engine = Engine()
        engine.start(Input.Demo(DemoWatch(bph = 21_600, seconds = 60.0, speed = 1.0)), SessionConfig(averageS = 20.0), 0)
        await("sound taken in", 10_000) { engine.phase.value == Phase.Listening && engine.meter.value.seconds > 2.0 }
        // Changes ahead of it, as a hand on the settings makes them.
        repeat(300) { engine.setAverage(if (it % 2 == 0) 10.0 else 30.0) }
        engine.setPosition("CU")
        engine.stop()
        await("stopped", 30_000) { engine.phase.value == Phase.Stopped }
        val snap = engine.snapshot.value
        assertEquals("stopped", snap?.state)
        assertEquals("the pick before Stop", "CU", snap?.position?.code)
        engine.close()
    }

    /**
     * The room a take needs is reckoned from its own start, not from where the last take's meter
     * stood: after a take of 55 minutes or more, the next was stopped at once as "nearly full" with
     * room for half an hour of it (DECISIONS 77).
     */
    @Test
    fun aTakeAfterALongOneIsNotStoppedForRoom() {
        val engine = Engine()
        // An hour of the demo watch, played as fast as it can be read.
        engine.start(Input.Demo(DemoWatch(bph = 28_800, seconds = 3_400.0, speed = 1_000.0)), SessionConfig(averageS = 20.0), 0)
        await("the long take heard to its end", 240_000) { engine.phase.value == Phase.Stopped }
        assertTrue("an hour heard: ${engine.meter.value.seconds}", engine.meter.value.seconds >= 3_300.0)
        // Room for half an hour of sound, not for an hour's FLAC besides.
        engine.start(
            Input.Demo(DemoWatch(bph = 21_600, seconds = 60.0, speed = 1.0)),
            SessionConfig(averageS = 20.0),
            0,
            room = { 100_000_000L },
        )
        await("listening", 10_000) { engine.phase.value == Phase.Listening }
        // The poll's first look at the room is made at once.
        Thread.sleep(1_500)
        assertEquals("still listening: ${engine.problem.value}", Phase.Listening, engine.phase.value)
        engine.close()
    }

    /**
     * A start that fails with any error, not only the kind it looked for, ends as a failed start does:
     * said, the engine back where it was, and Listen pressable again. It stayed in Starting, its
     * microphone and take open, keeping as FLAC held (DECISIONS 83).
     */
    @Test
    fun aStartThatFailsAnyWayEndsAsAFailedStartDoes() {
        val engine = Engine()
        var after = false
        engine.afterStop = { after = true }
        engine.start(Input.Demo(DemoWatch(seconds = 5.0)), SessionConfig(averageS = 20.0), 0) {
            throw IllegalArgumentException("the take's folder could not be marked")
        }
        await("the start given up", 10_000) { engine.phase.value != Phase.Starting && after }
        assertEquals(Phase.Idle, engine.phase.value)
        assertTrue("said: ${engine.problem.value}", engine.problem.value?.contains("could not be marked") == true)
        // Listen works again.
        engine.start(Input.Demo(DemoWatch(seconds = 5.0)), SessionConfig(averageS = 20.0), 0)
        await("listening", 10_000) { engine.phase.value == Phase.Listening }
        engine.close()
    }

    /**
     * The Listen card's time says the length a take stops at only where it does stop at one. It added
     * the Test Length in Settings whenever a take listened, so a Positions Test, which runs until its
     * last position is read, showed a length it never stops at (DECISIONS 99).
     */
    @Test
    fun theTimeSaysOnlyALengthTheTakeStopsAt() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        vm.update { AppSettings(input = InputKind.Demo, testLengthS = 300) }
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen(test = true) }
            await("listening", 10_000) { vm.engine.phase.value == Phase.Listening && vm.engine.snapshot.value != null }
            val time = vm.listenTime(vm.engine.snapshot.value, Phase.Listening)
            assertFalse("a test runs to its last position, not to 5:00: $time", time.contains("/"))
            vm.stop()
            await("stopped", 30_000) { vm.engine.phase.value == Phase.Stopped }
            // A take begun with the length runs to it, and says so.
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            await("listening", 10_000) { vm.engine.phase.value == Phase.Listening && vm.engine.snapshot.value != null }
            val timed = vm.listenTime(vm.engine.snapshot.value, Phase.Listening)
            assertTrue("the length it stops at: $timed", timed.endsWith(" / 5:00"))
        } finally {
            vm.engine.close()
            vm.update { AppSettings() }
        }
    }

    /** A take begun with a length stops by itself at it (DECISIONS 103). */
    @Test
    fun aTimedTakeStopsAtItsLength() {
        val engine = Engine()
        engine.start(Input.Demo(DemoWatch(bph = 21_600, seconds = 60.0, speed = 1.0)), SessionConfig(averageS = 20.0), 3)
        await("listening", 10_000) { engine.phase.value == Phase.Listening }
        await("stopped at its length", 15_000) { engine.phase.value == Phase.Stopped }
        val heard = engine.meter.value.seconds
        assertTrue("three seconds heard: $heard", heard >= 3.0 && heard < 5.0)
        engine.close()
    }

    /**
     * A take whose storage is nearly full is stopped while it can be finished, and says why: a demo,
     * which writes nothing. That a microphone's take so stopped is finished and handed on to be kept
     * as asked is held by `NearlyFullTest` (DECISIONS 156).
     */
    @Test
    fun aTakeIsStoppedWhenTheTabletIsNearlyFull() {
        val engine = Engine()
        engine.start(
            Input.Demo(DemoWatch(bph = 21_600, seconds = 30.0, speed = 1.0)),
            SessionConfig(averageS = 20.0),
            0,
            room = { 1_000_000L },
        )
        await("stopped, nearly full", 10_000) { engine.phase.value == Phase.Stopped }
        assertTrue("said why: ${engine.problem.value}", engine.problem.value?.contains("nearly full") == true)
        engine.close()
    }

    /**
     * A take stopped while its microphone sends no sound no longer says that the take goes on when
     * the sound comes back. That was taken back only while the take listened, so it stayed on the
     * status line in place of the stopped take's own words (DECISIONS 128).
     */
    @Test
    fun aMicrophonesSilenceIsNotSaidOnceItsTakeHasStopped() {
        val engine = Engine()
        engine.microphoneOf = { TestMicrophone(soundS = 1.0) }
        try {
            engine.start(Input.Microphone(null, MediaRecorder.AudioSource.MIC, 48_000), SessionConfig(averageS = 20.0), 0)
            await("listening", 10_000) { engine.phase.value == Phase.Listening }
            // A second of sound, then 5 s of none.
            await("the silence said", 20_000) { engine.problem.value == StallWatch.TEXT }
            engine.stop()
            await("stopped", 10_000) { engine.phase.value == Phase.Stopped }
            assertNull("the status line once stopped", engine.problem.value)
        } finally {
            engine.close()
        }
    }

    /**
     * Android's report of a move to another microphone, come once its take had gone from the bench,
     * reaches neither the app nor the take on the bench since. It is queued on the main thread, and
     * the engine gave it to whichever take was on the bench, and the app noted the microphone as the
     * one last heard (DECISIONS 130).
     */
    @Test
    fun aMoveReportedForATakeGoneReachesNoOther() {
        val engine = Engine()
        val microphones = CopyOnWriteArrayList<TestMicrophone>()
        engine.microphoneOf = { TestMicrophone(soundS = 10.0).also { microphones += it } }
        val told = CopyOnWriteArrayList<String>()
        engine.onReroute = { key, _ ->
            told += key
            true
        }
        val microphone = Input.Microphone(null, MediaRecorder.AudioSource.MIC, 48_000)
        try {
            engine.start(microphone, SessionConfig(averageS = 20.0), 0)
            await("listening", 10_000) { engine.phase.value == Phase.Listening }
            engine.stop()
            await("stopped", 10_000) { engine.phase.value == Phase.Stopped }
            engine.start(microphone, SessionConfig(averageS = 20.0), 0)
            await("the next take heard", 10_000) { engine.phase.value == Phase.Listening && engine.meter.value.seconds > 1.0 }
            // The first take's report, late; then a change, which lands after anything it queued.
            microphones.first().rerouted("test:moved", "Moved Microphone", true)
            engine.setAverage(30.0)
            await("the change after it", 10_000) { engine.snapshot.value?.averageS == 30.0 }
            val said = engine.snapshot.value?.status?.notices.orEmpty().filter { "Moved Microphone" in it.text }
            assertTrue("told the app: $told; said in the next take: $said", told.isEmpty() && said.isEmpty())
        } finally {
            engine.close()
        }
    }

    /**
     * A take begun after another is known by its own kind until its first snapshot comes. Until then
     * the snapshot on the bench is the last take's, and Save and the Back sheet went by it, giving the
     * last take's reason: the demo watch after a microphone's take was told to press Save
     * (DECISIONS 198).
     */
    @Test
    fun aTakeIsKnownByItsOwnKindUntilItsFirstSnapshot() {
        val engine = Engine()
        engine.microphoneOf = { TestMicrophone(soundS = 30.0) }
        try {
            engine.start(Input.Microphone(null, MediaRecorder.AudioSource.MIC, 48_000), SessionConfig(averageS = 20.0), 0)
            await("the microphone's own snapshot", 10_000) {
                engine.snapshot.value?.source?.kind == "microphone" && engine.kindBeforeSnapshot == null
            }
            engine.stop()
            await("stopped", 10_000) { engine.phase.value == Phase.Stopped }
            // The demo begun after it, looked at in its start's own turn, before it is opened.
            val seen = AtomicReference<List<Any?>>()
            engine.start(Input.Demo(DemoWatch(seconds = 60.0)), SessionConfig(averageS = 20.0), 0) {
                seen.set(listOf(engine.phase.value, engine.kindBeforeSnapshot, engine.snapshot.value?.source?.kind))
            }
            await("the demo's own snapshot", 10_000) {
                engine.snapshot.value?.source?.kind == "demo" && engine.kindBeforeSnapshot == null
            }
            assertEquals(
                "as it began: Starting, the demo noted, the microphone's snapshot still on the bench",
                listOf(Phase.Starting, "demo", "microphone"),
                seen.get(),
            )
        } finally {
            engine.close()
        }
    }

    /**
     * A microphone heard at a microphone's pace, as core takes one no faster: core's synthetic watch
     * for [soundS] seconds, a tenth of a second a block, then nothing, as a microphone that stops
     * sending with no error.
     */
    private class TestMicrophone(private val soundS: Double) : SoundCapture {
        @Volatile private var running = false
        private var reader: Thread? = null

        /** What it tells of a move to another microphone: kept, to be told late, as Android can. */
        @Volatile var rerouted: (String, String, Boolean) -> Unit = { _, _, _ -> }

        override fun open() = MicCapture.Opened(48_000, 16, "Test Microphone", MediaRecorder.AudioSource.MIC, true, emptyList())

        override fun start(
            onBlock: (FloatArray, Int) -> Unit,
            onShortBlock: (ShortArray, Int) -> Unit,
            onError: (String) -> Unit,
            onRouted: (String, String, Boolean) -> Unit,
            onRerouted: (String, String, Boolean) -> Unit,
        ) {
            rerouted = onRerouted
            val watch = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), 48_000, soundS)
            running = true
            reader = thread(name = "test-microphone", isDaemon = true) {
                onRouted("test:microphone", "Test Microphone", false)
                val frames = 4_800
                val block = FloatArray(frames)
                val started = System.nanoTime()
                var sent = 0
                while (running && (sent + 1) * frames <= watch.size) {
                    System.arraycopy(watch, sent * frames, block, 0, frames)
                    onBlock(block, frames)
                    sent++
                    val wait = (started + sent * 100_000_000L - System.nanoTime()) / 1_000_000
                    if (wait > 0) Thread.sleep(wait)
                }
                while (running) Thread.sleep(20)
            }
        }

        override fun stop() {
            running = false
            reader?.join(2_000)
            reader = null
        }
    }
}
