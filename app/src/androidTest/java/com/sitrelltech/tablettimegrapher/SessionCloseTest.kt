// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Closing a take does not wait for its positions table to be built. The table of a take of hours
 * took seconds to build on the tablet, and the build held the take's lock, which closing needs to
 * itself: Listen, Open or Clear pressed just after Stop waited for it, in Starting (DECISIONS 84).
 */
@RunWith(AndroidJUnit4::class)
class SessionCloseTest {
    @Test
    fun closingDoesNotWaitForATableBeingBuilt() {
        val session = Session.demo(SessionConfig(averageS = 20.0), DemoWatch(seconds = 5.0))
        val building = CountDownLatch(1)
        val built = CountDownLatch(1)
        var after: Result<Any?>? = null
        val fetch = thread {
            after = runCatching {
                session.positions { h ->
                    building.countDown()
                    // A build that takes its time.
                    built.await(10, TimeUnit.SECONDS)
                    Native.positions(h)
                }
            }
        }
        assertTrue("the build begun", building.await(5, TimeUnit.SECONDS))
        val closing = thread { session.close() }
        closing.join(2_000)
        val closedWhileBuilding = !closing.isAlive
        built.countDown()
        fetch.join(10_000)
        closing.join(10_000)
        assertTrue("closed while the table was built", closedWhileBuilding)
        // The build's own reference outlived the close: asked after it, the bridge says the take was
        // closed and builds nothing, and nothing crashes.
        val e = after?.exceptionOrNull()
        assertTrue("said: $after", e is IllegalStateException && e.message?.contains("closed") == true)
    }
}
