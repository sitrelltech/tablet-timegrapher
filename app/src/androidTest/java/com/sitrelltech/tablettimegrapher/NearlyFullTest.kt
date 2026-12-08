// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Engine
import com.sitrelltech.tablettimegrapher.core.Input
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A take stopped as the tablet fills: told by what starts it how much room is left where it is
 * written, it is stopped while there is room to finish it (DECISIONS 53).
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
}
