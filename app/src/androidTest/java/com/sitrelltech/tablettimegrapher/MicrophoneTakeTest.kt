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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A microphone's take and the settings about it, on the emulator's own microphone (DECISIONS 82). */
@RunWith(AndroidJUnit4::class)
class MicrophoneTakeTest {
    @get:Rule
    val microphone: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    private fun bench(): BenchViewModel {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        return made!!
    }

    /** A microphone picked and not plugged in is said at Listen: Android's own choice was heard in its place unnoticed. */
    @Test
    fun aPickedMicrophoneNotPluggedInIsSaid() {
        val vm = bench()
        vm.update { AppSettings(input = InputKind.Microphone, saveTakes = false, deviceKey = "11:Absent Mic") }
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            await("said", 10_000) { vm.engine.problem.value != null || vm.engine.phase.value != Phase.Idle }
            assertTrue("${vm.engine.problem.value}", vm.engine.problem.value?.contains("Absent Mic) is not plugged in") == true)
            assertEquals(Phase.Idle, vm.engine.phase.value)
        } finally {
            vm.update { AppSettings() }
        }
    }

    /** A microphone's take can be saved after Listen To is switched: Save goes by the take, not the setting. */
    @Test
    fun saveGoesByTheTakeNotListenTo() {
        val vm = bench()
        vm.update { AppSettings(input = InputKind.Microphone, saveTakes = false) }
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            await("listening", 15_000) { vm.engine.phase.value == Phase.Listening && vm.engine.snapshot.value != null }
            vm.update { it.copy(input = InputKind.Demo) }
            assertNull("the microphone's take is the bench's to keep", vm.saveRefused(Phase.Listening))
        } finally {
            vm.stop()
            await("stopped", 30_000) { vm.engine.phase.value != Phase.Listening && vm.engine.phase.value != Phase.Stopping }
            vm.update { AppSettings() }
        }
    }
}
