// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.Manifest
import android.app.ActivityManager
import android.app.Application
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A microphone's take is heard in the foreground, from Listen to its Stop: Android gives an app's
 * microphone silence once it is off screen, and the take recorded that with no break said
 * (DECISIONS 91).
 */
@RunWith(AndroidJUnit4::class)
class TakeServiceTest {
    @get:Rule
    val microphone: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    private fun bench(): BenchViewModel {
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        return made!!
    }

    /** Whether this app has a service in the foreground. */
    @Suppress("DEPRECATION")
    private fun inTheForeground(): Boolean =
        app.getSystemService(ActivityManager::class.java).getRunningServices(20)
            .any { it.service.packageName == app.packageName && it.foreground }

    @Test
    fun aMicrophonesTakeIsHeardInTheForegroundUntilItsStop() {
        // Listen is pressed on the bench, on screen: only then may a service hear the microphone.
        val screen = ActivityScenario.launch(MainActivity::class.java)
        val vm = bench()
        vm.update { AppSettings(input = InputKind.Microphone, saveTakes = false) }
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            await("listening", 15_000) { vm.engine.phase.value == Phase.Listening }
            await("in the foreground while it is heard", 10_000) { inTheForeground() }
            vm.stop()
            await("stopped", 30_000) { vm.engine.phase.value == Phase.Stopped }
            await("no longer in the foreground once stopped", 10_000) { !inTheForeground() }
        } finally {
            vm.engine.close()
            vm.update { AppSettings() }
            screen.close()
        }
    }

    @Test
    fun theDemoWatchIsNotHeardInTheForeground() {
        val vm = bench()
        vm.update { AppSettings(input = InputKind.Demo) }
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            await("listening", 15_000) { vm.engine.phase.value == Phase.Listening }
            Thread.sleep(1_000)
            assertFalse("no service for a take that is not a microphone's", inTheForeground())
        } finally {
            vm.engine.close()
            vm.update { AppSettings() }
        }
    }
}
