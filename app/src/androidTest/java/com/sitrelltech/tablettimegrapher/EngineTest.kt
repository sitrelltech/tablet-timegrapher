// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Engine
import com.sitrelltech.tablettimegrapher.core.Input
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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
     * was left with one before the last (DECISIONS 63).
     */
    @Test
    fun changesReachTheTakeInTheOrderTheyWereMade() {
        val engine = Engine()
        engine.start(Input.Demo(DemoWatch(bph = 21_600, seconds = 120.0, speed = 1.0)), SessionConfig(averageS = 20.0), 0)
        await("sound taken in", 10_000) { engine.phase.value == Phase.Listening && engine.meter.value.seconds > 1.0 }
        repeat(5) { round ->
            for (i in 0 until 400) engine.setAverage(if (i % 2 == 0) 10.0 else 30.0)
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
            assertEquals("round $round: the last change made", 30.0, last ?: Double.NaN, 0.0)
        }
        engine.close()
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

    /** A take whose storage is nearly full is stopped, and kept as asked, while it can be finished. */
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
}
