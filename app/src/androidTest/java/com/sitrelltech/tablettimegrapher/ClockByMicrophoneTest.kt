// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.Manifest
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A microphone's take is read with the clock correction of the microphone Android routed it to,
 * here the emulator's own, with Whichever Android Picks (DECISIONS 68). It was read with the one
 * figure kept for "whichever Android picks", whichever microphone that was.
 */
@RunWith(AndroidJUnit4::class)
class ClockByMicrophoneTest {
    @get:Rule
    val microphone: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    @Test
    fun theTakeIsReadWithTheRoutedMicrophonesCorrection() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        // A correction typed before any microphone was known, and none kept for any.
        vm.update { AppSettings(input = InputKind.Microphone, saveTakes = false, clockPpm = mapOf("" to 12.0)) }
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            await("listening", 15_000) { vm.engine.phase.value == Phase.Listening }
            await("the microphone routed to", 15_000) { vm.settings.value.heardKey.isNotEmpty() }
            val heard = vm.settings.value
            assertTrue("a microphone of the tablet's own: ${heard.heardKey}", heard.heardKey.startsWith("15:"))
            assertEquals("the correction is that microphone's", mapOf(heard.heardKey to 12.0), heard.clockPpm)
            await("the take read with it", 15_000) { vm.engine.snapshot.value?.clockPpm == 12.0 }
            // Clock Error changed during the take: the take is read with the new figure, and a move to
            // a microphone with that same correction keeps it. The move compared against the figure the
            // take began with, and set a correction that still served aside (DECISIONS 74).
            vm.setClockPpm(5.0)
            await("the take read with the new one", 15_000) { vm.engine.snapshot.value?.clockPpm == 5.0 }
            vm.update { it.copy(clockPpm = it.clockPpm + ("11:Other USB" to 5.0)) }
            assertEquals("a move to one with the same correction keeps it", true, vm.engine.onReroute?.invoke("11:Other USB", "Other USB (USB)"))
            // A microphone with none of its own: the take is read with none.
            vm.update { it.copy(clockPpm = emptyMap()) }
            vm.engine.onInput?.invoke(heard.heardKey, heard.heardName)
            await("the take read with none", 15_000) { vm.engine.snapshot.value?.let { it.clockPpm == null } == true }
        } finally {
            vm.stop()
            await("stopped", 30_000) { vm.engine.phase.value != Phase.Listening && vm.engine.phase.value != Phase.Stopping }
            vm.update { AppSettings() }
        }
    }
}
