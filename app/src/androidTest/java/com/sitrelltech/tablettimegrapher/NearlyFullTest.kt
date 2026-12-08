// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.media.MediaRecorder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Engine
import com.sitrelltech.tablettimegrapher.core.Input
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.leftBehind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A take stopped as the tablet fills: told by what starts it how much room is left where it is
 * written, it is stopped while there is room to finish it, says why, and is kept as asked (DECISIONS
 * 53). `EngineTest.aTakeIsStoppedWhenTheTabletIsNearlyFull` holds the stop and its words.
 */
@RunWith(AndroidJUnit4::class)
class NearlyFullTest {
    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    /**
     * The room a take is looked at by is that of its own start, though another start comes as it
     * begins. That start, refused, put in its own room, none, and the take listening was never looked
     * at as the tablet filled (DECISIONS 155).
     */
    @Test
    fun aStartRefusedLeavesTheTakeItsRoom() {
        val engine = Engine()
        val begun = CountDownLatch(1)
        val go = CountDownLatch(1)
        try {
            engine.start(Input.Demo(DemoWatch(bph = 21_600, seconds = 60.0, speed = 1.0)), SessionConfig(averageS = 20.0), 0, room = { 0L }) {
                begun.countDown()
                go.await(10, TimeUnit.SECONDS)
            }
            assertTrue("begun", begun.await(10, TimeUnit.SECONDS))
            // Another start as the first begins, as a second press in the same moment makes one.
            engine.start(Input.Demo(DemoWatch(bph = 21_600, seconds = 60.0, speed = 1.0)), SessionConfig(averageS = 20.0), 0, room = null)
            Thread.sleep(200)
            go.countDown()
            await("stopped, nearly full: ${engine.problem.value}", 10_000) { engine.phase.value == Phase.Stopped }
            assertTrue("said why: ${engine.problem.value}", engine.problem.value?.contains("nearly full") == true)
        } finally {
            engine.close()
        }
    }

    /**
     * A microphone's take stopped for room is finished and handed on to be kept, as Stop hands one on:
     * its folder, with its record written to its end, is given to what is done after Stop. The test of
     * the stop said so of a demo, which writes nothing (DECISIONS 156).
     */
    @Test
    fun aMicrophonesTakeStoppedForRoomIsFinishedAndHandedOnToBeKept() {
        val saveDir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "nearly-full-test")
            .apply { deleteRecursively(); mkdirs() }
        val engine = Engine()
        engine.microphoneOf = { NoBeatStopTest.StoppingWatch(runsS = 600.0) }
        var handed: Snapshot? = null
        val after = CountDownLatch(1)
        engine.afterStop = { snap ->
            handed = snap
            after.countDown()
        }
        try {
            engine.start(
                Input.Microphone(device = null, source = MediaRecorder.AudioSource.MIC, sampleRate = 48_000),
                SessionConfig(averageS = 20.0, saveDir = saveDir.absolutePath),
                0,
                room = { 1_000_000L },
            )
            assertTrue("stopped and handed on", after.await(30, TimeUnit.SECONDS))
            await("stopped", 10_000) { engine.phase.value == Phase.Stopped }
            assertTrue("said why: ${engine.problem.value}", engine.problem.value?.contains("nearly full") == true)
            val dir = handed?.status?.takeDir
            assertNotNull("its folder handed on", dir)
            val take = File(dir!!)
            assertEquals("the folder it was written into", saveDir.canonicalPath, take.parentFile?.canonicalPath)
            assertFalse("no longer recorded into", leftBehind(take.absolutePath, mend = false).inUse)
            val record = Json.parseToJsonElement(File(take, "session.json").readText()).jsonObject
            val ended = record["ended_utc"] as? JsonPrimitive
            assertTrue("its record written to its end: $record", ended?.isString == true)
        } finally {
            engine.close()
            saveDir.deleteRecursively()
        }
    }
}
