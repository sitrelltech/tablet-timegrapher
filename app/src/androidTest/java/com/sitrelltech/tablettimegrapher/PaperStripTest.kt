// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.ui.bench.PaperStrip
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The strip drawn smaller than one of its time labels. Its labels were
 * kept inside the paper with `coerceIn`, which throws when the paper is
 * smaller than the label: the app fell over while drawing (Direction Down
 * on All Panes with the Profile pane and the Draw Over switches on, or a
 * smaller tablet, or larger text), and, the settings being kept, at every
 * start after.
 */
@RunWith(AndroidJUnit4::class)
class PaperStripTest {
    @get:Rule
    val compose = createComposeRule()

    /** The demo watch's snapshot once it has played: beats on the strip, time along it. */
    private fun heard(): Snapshot {
        val watch = DemoWatch(bph = 21_600, seconds = 6.0, speed = 25.0)
        return Session.demo(SessionConfig(averageS = 20.0), watch).use { s ->
            val until = System.currentTimeMillis() + 60_000
            while (s.snapshot(30.0)?.ended != true) {
                assertTrue("the demo watch's end", System.currentTimeMillis() < until)
                Thread.sleep(50)
            }
            s.snapshot(30.0)!!
        }
    }

    /** Draw the strip in a box this size, and take a picture of it, so it is drawn for certain. */
    private fun drawn(snapshot: Snapshot?, across: Boolean, width: Dp, height: Dp, overlays: Set<String> = emptySet()) {
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredSize(width, height)) {
                    PaperStrip(
                        snapshot = snapshot,
                        halfWidthMs = 10.0,
                        spanS = 30.0,
                        across = across,
                        rateLine = false,
                        modifier = Modifier.fillMaxSize(),
                        overlays = overlays,
                        lines = true,
                    )
                }
            }
        }
        compose.onRoot().captureToImage()
    }

    @Test
    fun downOnAStripShorterThanALabelIsDrawn() {
        drawn(heard(), across = false, width = 600.dp, height = 30.dp)
    }

    @Test
    fun downWithEveryReadingDrawnOverItIsDrawn() {
        drawn(heard(), across = false, width = 600.dp, height = 90.dp, overlays = setOf("rate", "amplitude", "beat_error_unlock", "beat_error_drop"))
    }

    @Test
    fun acrossOnAStripNarrowerThanALabelIsDrawn() {
        drawn(heard(), across = true, width = 40.dp, height = 300.dp)
    }

    @Test
    fun aStripWithNoRoomAtAllIsDrawn() {
        drawn(heard(), across = true, width = 8.dp, height = 8.dp)
    }

    @Test
    fun anEmptyStripWithNoRoomAtAllIsDrawn() {
        drawn(null, across = false, width = 8.dp, height = 8.dp)
    }
}
