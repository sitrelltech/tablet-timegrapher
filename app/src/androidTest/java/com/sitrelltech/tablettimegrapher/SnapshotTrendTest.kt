// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.core.SnapshotParts
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The take's trend comes with a snapshot only when it has changed: the Charts ask twice a second, and
 * the trend, most of each snapshot, changes once a second at most. The session keeps the trend last
 * sent and puts it in the place of one left out, so every snapshot it gives is whole
 * (DECISIONS 177).
 */
@RunWith(AndroidJUnit4::class)
class SnapshotTrendTest {
    @Test
    fun aTrendLeftOutIsTheOneKept() {
        Session.demo(SessionConfig(averageS = 10.0), DemoWatch(seconds = 30.0, speed = 25.0)).use { s ->
            val started = System.nanoTime()
            while (s.snapshot(30.0, wants = 0)?.ended != true) {
                check(System.nanoTime() - started < 120_000_000_000L) { "the demo watch never ended" }
                Thread.sleep(50)
            }
            s.stop()
            // What the bridge sent each time, as it sent it.
            var sent = JsonObject(emptyMap())
            val fetch = { h: Long, strip: Double, rows: Boolean, wants: Int, held: Long ->
                Native.snapshot(h, strip, rows, wants, held).also { sent = BridgeJson.parseToJsonElement(it).jsonObject }
            }
            val first = s.snapshot(30.0, wants = SnapshotParts.TREND, fetch = fetch)!!
            assertNotNull("the trend sent", sent["trend"])
            assertTrue("the trend: ${first.trend.points} readings", first.trend.points > 0)
            // Asked again, with nothing new: the bridge leaves the trend out, saying so...
            val second = s.snapshot(30.0, wants = SnapshotParts.TREND, fetch = fetch)!!
            assertNull("the trend sent again", sent["trend"])
            assertEquals("true", sent["trend_unchanged"].toString())
            // ...and the snapshot given has the one kept in its place.
            assertEquals(first.trend, second.trend)
            // A change of Average Over: the trend comes again.
            s.setAverage(20.0)
            s.snapshot(30.0, wants = SnapshotParts.TREND, fetch = fetch)!!
            assertNotNull("the trend sent after a change", sent["trend"])
        }
    }
}
