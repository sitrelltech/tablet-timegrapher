// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.TestSummary
import com.sitrelltech.tablettimegrapher.core.Unused
import com.sitrelltech.tablettimegrapher.ui.bench.PaperStrip
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * The strip drawn smaller than one of its time labels. Its labels were
 * kept inside the paper with `coerceIn`, which throws when the paper is
 * smaller than the label: the app fell over while drawing (Direction Down
 * on All Panes with the Profile pane and the Draw Over switches on, or a
 * smaller tablet, or larger text), and, the settings being kept, at every
 * start after.
 *
 * And what the strip draws where, looked at in its picture: nothing above
 * its own room.
 */
@RunWith(AndroidJUnit4::class)
class PaperStripTest {
    @get:Rule
    val compose = createComposeRule()

    /** The demo watch's snapshot once it has played and stopped: beats on the strip, time along it, readings over it. */
    private fun heard(): Snapshot = played

    companion object {
        /**
         * Played once for every case. Long enough for readings to draw over the strip: core gives
         * none for less than its averaging time, and 6 s at 20 s gave none (DECISIONS 163).
         */
        private val played: Snapshot by lazy {
            val watch = DemoWatch(bph = 21_600, seconds = 40.0, speed = 25.0)
            Session.demo(SessionConfig(averageS = 10.0), watch).use { s ->
                val until = System.currentTimeMillis() + 120_000
                while (s.snapshot(30.0)?.ended != true) {
                    assertTrue("the demo watch's end", System.currentTimeMillis() < until)
                    Thread.sleep(50)
                }
                s.stop()
                s.snapshot(30.0)!!
            }
        }

        /** Every reading that can be drawn over the strip. */
        private val EVERY = setOf("rate", "amplitude", "beat_error_unlock", "beat_error_drop")

        /** A colour the strip never draws in: what is not this colour in a picture was drawn by the strip. */
        private val BAND = Color(0xFFFF00FF)
    }

    /**
     * Draw the strip on a ground of [BAND]'s colour, under a band of it 40 dp tall (the nodes
     * "band" and "strip"): what the strip draws above its own top shows on the band, as on the
     * plain bench it would on the toolbar above it.
     */
    private fun drawnUnderBand(
        snapshot: Snapshot,
        across: Boolean,
        width: Dp,
        height: Dp,
        textScale: Float = 1f,
        track: Boolean = true,
        scale: Boolean = true,
        overlays: Set<String> = emptySet(),
    ) {
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = textScale) {
                Column(Modifier.background(BAND)) {
                    Box(Modifier.requiredSize(width, 40.dp).testTag("band"))
                    Box(Modifier.requiredSize(width, height).testTag("strip")) {
                        PaperStrip(
                            snapshot = snapshot,
                            halfWidthMs = 10.0,
                            spanS = 30.0,
                            across = across,
                            rateLine = false,
                            modifier = Modifier.fillMaxSize(),
                            overlays = overlays,
                            lines = true,
                            track = track,
                            scale = scale,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** How many pixels of the node [tag]'s picture, in its [rows] or all of them, are not [BAND]'s colour. */
    private fun marked(tag: String, rows: IntRange? = null): Int {
        val image = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        var n = 0
        for (y in rows ?: 0 until image.height) for (x in 0 until image.width) {
            val c = image[x, y]
            if (abs(c.red - BAND.red) > 0.01f || abs(c.green - BAND.green) > 0.01f || abs(c.blue - BAND.blue) > 0.01f) n++
        }
        return n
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
        val snap = heard()
        val keys = snap.strip.overlays.map { it.key }
        // Readings to draw: with none, the strip was drawn plain.
        assertTrue("rate and amplitude over the strip: $keys", keys.containsAll(listOf("rate", "amplitude")))
        assertTrue("a beat error over the strip: $keys", keys.any { it.startsWith("beat_error") })
        // A row for each reading's scale above the strip (22 dp, then 38 dp a row), and a few dp of plot under them.
        val rows = keys.count { it in EVERY }
        drawn(snap, across = false, width = 600.dp, height = (22 + 38 * rows + 6 + 8).dp, overlays = EVERY)
    }

    @Test
    fun downWithEveryReadingDrawnOverItAndNoRoomForItsPlotIsDrawn() {
        assertTrue(heard().strip.overlays.size >= 3)
        drawn(heard(), across = false, width = 600.dp, height = 90.dp, overlays = EVERY)
    }

    /**
     * A reading's scale beside a strip lying across, as on the plain bench (no track, no scale) at
     * the largest text size: its name and unit are drawn within the strip (DECISIONS 164).
     */
    @Test
    fun aReadingsScaleBesideTheStripIsDrawnWithinIt() {
        assertTrue(heard().strip.overlays.any { it.key == "rate" })
        drawnUnderBand(heard(), across = true, width = 600.dp, height = 200.dp, textScale = 1.3f, track = false, scale = false, overlays = setOf("rate"))
        assertEquals("pixels drawn above the strip", 0, marked("band"))
    }

    /** Time a Positions Test did not use is named on the track, and not where there is none (DECISIONS 165). */
    @Test
    fun timeATestDidNotUseIsNotNamedWhereThereIsNoTrack() {
        val snap = heard()
        // 10 s of the paper's 30 that a Positions Test did not use, on the plain bench's strip.
        val unused = snap.copy(test = TestSummary(unused = listOf(Unused(snap.recordedS - 20.0, snap.recordedS - 10.0, "Not Used"))))
        drawnUnderBand(unused, across = true, width = 600.dp, height = 200.dp, track = false, scale = false)
        assertEquals("pixels drawn above the strip", 0, marked("band"))
        // Nor in the room above its plot, which with no track is 8 dp.
        val room = with(compose.density) { 6.dp.roundToPx() }
        assertEquals("pixels drawn above its plot", 0, marked("strip", 0 until room))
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
