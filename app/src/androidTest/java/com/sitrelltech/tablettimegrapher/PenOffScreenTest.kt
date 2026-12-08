// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.ui.bench.rememberPen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * The pen that draws the strip while listening rests while the screen is not shown. It waits
 * with delays, which the screen's frames do not hold, and went on waking a dozen times a second
 * with the screen off or another app over it (DECISIONS 167). The test's clock is moved by
 * hand, so the pen's waits pass only as it is.
 */
@RunWith(AndroidJUnit4::class)
class PenOffScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun thePenRestsWhileTheScreenIsNotShown() {
        // How many times the pen has looked for the next beat: on a still paper with none to come,
        // ten times a second.
        val looks = AtomicInteger()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            rememberPen(100.0, steady = true, still = true) { looks.incrementAndGet(); null }
        }
        compose.mainClock.advanceTimeBy(1_000)
        val shown = looks.get()
        assertTrue("looks in a second shown: $shown", shown >= 5)

        // Another app over it, or the screen turned off.
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val hidden = looks.get()
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals("looks in two seconds not shown", hidden, looks.get())

        // Shown again, it draws again.
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue("looks in a second shown again: ${looks.get() - hidden}", looks.get() - hidden >= 5)
    }
}
