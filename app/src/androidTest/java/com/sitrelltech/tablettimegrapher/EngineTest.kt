// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Engine
import com.sitrelltech.tablettimegrapher.core.Input
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.SessionConfig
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
