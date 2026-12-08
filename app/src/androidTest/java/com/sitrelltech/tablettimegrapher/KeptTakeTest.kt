// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.Manifest
import android.app.Application
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.FlacKeeper
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A microphone's take kept, by Keep Each Take or by Save, moves into Takes once it has stopped, and
 * its last hour, closed as a WAV at Stop, is kept as FLAC after it (DECISIONS 49). Heard from a
 * stand-in for the microphone that plays core's watch at a microphone's pace, on the bench on screen.
 */
@RunWith(AndroidJUnit4::class)
class KeptTakeTest {
    @get:Rule
    val microphone: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private var screen: ActivityScenario<MainActivity>? = null
    private var vm: BenchViewModel? = null

    /** What Takes held before the test, and the folder the test's take was written into. */
    private var before = emptySet<String>()
    private var folder: String? = null

    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(50)
        }
    }

    /** The bench, on screen as Listen needs it, its microphone the stand-in, with Keep Each Take as [keep]. */
    private fun bench(keep: Boolean): BenchViewModel {
        screen = ActivityScenario.launch(MainActivity::class.java)
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val bench = made!!
        vm = bench
        bench.engine.microphoneOf = { NoBeatStopTest.StoppingWatch(runsS = 600.0) }
        bench.update { AppSettings(input = InputKind.Microphone, saveTakes = keep) }
        before = bench.takesDir.list().orEmpty().toSet()
        return bench
    }

    /** Listen, until [seconds] of the take are heard. */
    private fun hear(bench: BenchViewModel, seconds: Double) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { bench.listen() }
        await("listening", 15_000) { bench.engine.phase.value == Phase.Listening }
        folder = bench.engine.takeFolder
        await("heard", 30_000) { bench.engine.meter.value.seconds >= seconds }
    }

    /** The take this test kept, once it is in Takes. */
    private fun kept(bench: BenchViewModel, ms: Long): File {
        await("kept in Takes", ms) { (bench.takesDir.list().orEmpty().toSet() - before).isNotEmpty() }
        return File(bench.takesDir, (bench.takesDir.list().orEmpty().toSet() - before).single())
    }

    /** Whether [take] still holds an hour as a WAV, as core's keeping as FLAC finds it. */
    private fun holdingWav(bench: BenchViewModel, take: File): Boolean =
        BridgeJson.decodeFromString<List<String>>(Native.holdingWav(bench.takesDir.absolutePath))
            .any { File(it).name == take.name }

    @After
    fun tidyUp() {
        vm?.let { bench ->
            bench.engine.close()
            val until = System.currentTimeMillis() + 30_000
            while (bench.engine.phase.value.let { it == Phase.Listening || it == Phase.Stopping } &&
                System.currentTimeMillis() < until
            ) {
                Thread.sleep(50)
            }
            // Not while one of its hours is being kept as FLAC.
            runBlocking {
                FlacKeeper.whileStill(bench.takesDir) {
                    (bench.takesDir.list().orEmpty().toSet() - before).forEach { File(bench.takesDir, it).deleteRecursively() }
                }
            }
            folder?.let {
                File(it).deleteRecursively()
                File("$it.keep").delete()
            }
            bench.update { AppSettings() }
        }
        FlacKeeper.busy = { false }
        screen?.close()
    }

    /**
     * A take kept by Keep Each Take has its last hour kept as FLAC once it has stopped, however long
     * its Stop takes. Keeping was asked for while the take still counted as open, and gave up: the
     * hour, about 345 MB of it, stayed a WAV until something else asked (DECISIONS 150).
     */
    @Test
    fun aTakeKeptAtItsStopHasItsLastHourKeptAsFlac() {
        val bench = bench(keep = true)
        // A Stop slow to finish, as one can be on the tablet: two seconds more once the take is kept.
        val own = bench.engine.afterStop
        bench.engine.afterStop = { snap ->
            own?.invoke(snap)
            Thread.sleep(2_000)
        }
        hear(bench, 5.0)
        bench.stop()
        await("stopped", 30_000) { bench.engine.phase.value == Phase.Stopped }
        val take = kept(bench, 10_000)
        await("its hour kept as FLAC: ${take.list()?.toList()}", 30_000) { !holdingWav(bench, take) }
        assertTrue("${take.list()?.toList()}", File(take, "audio-001.flac").isFile)
    }

    /**
     * A take kept by Save after its Stop has its last hour kept as FLAC too. Keeping ran at the Stop,
     * while the take was not yet in Takes, and Save never asked for it again (DECISIONS 151).
     */
    @Test
    fun aTakeSavedAfterItsStopHasItsLastHourKeptAsFlac() {
        val bench = bench(keep = false)
        hear(bench, 5.0)
        bench.stop()
        await("stopped", 30_000) { bench.engine.phase.value == Phase.Stopped }
        bench.keepTake()
        val take = kept(bench, 10_000)
        await("its hour kept as FLAC: ${take.list()?.toList()}", 30_000) { !holdingWav(bench, take) }
        assertTrue("${take.list()?.toList()}", File(take, "audio-001.flac").isFile)
    }

    /**
     * Save pressed while the take is being stopped keeps it once it has stopped. Save went by the phase
     * as it was pressed, and the Stop had already passed the take over as not kept: it stayed behind,
     * marked, until the next Listen, while the bench said it was kept (DECISIONS 151).
     */
    @Test
    fun aTakeSavedWhileItStopsIsKept() {
        val bench = bench(keep = false)
        // Save comes once the Stop has passed the take over, while the Stop is still finishing.
        val passedOver = CountDownLatch(1)
        val own = bench.engine.afterStop
        bench.engine.afterStop = { snap ->
            own?.invoke(snap)
            passedOver.countDown()
            Thread.sleep(1_500)
        }
        hear(bench, 5.0)
        bench.stop()
        assertTrue("stopping", passedOver.await(30, TimeUnit.SECONDS))
        bench.keepTake()
        await("stopped", 30_000) { bench.engine.phase.value == Phase.Stopped }
        kept(bench, 10_000)
    }

    /**
     * Save pressed as a take begins, before the last take has closed, keeps that take and not the last
     * one. What the bench says of the take was set once the last take had closed, which undid the Save,
     * and the take saved was let go at its Stop; and the Save marked the last take's folder, still the
     * engine's then, so the start kept that one in Takes in its place (DECISIONS 200).
     */
    @Test
    fun aTakeSavedAsItBeginsIsKept() {
        val bench = bench(keep = false)
        hear(bench, 2.0)
        val last = folder!!
        bench.stop()
        await("stopped", 30_000) { bench.engine.phase.value == Phase.Stopped }
        // Save pressed in the very turn the next take is said to be Starting: watched on Unconfined, the
        // press is made inside the phase's own change, before the last take closes.
        val pressed = AtomicBoolean(false)
        val watching = CoroutineScope(Dispatchers.Unconfined)
        watching.launch {
            bench.engine.phase.collect { if (it == Phase.Starting && pressed.compareAndSet(false, true)) bench.keepTake() }
        }
        try {
            hear(bench, 2.0)
        } finally {
            watching.cancel()
        }
        try {
            assertTrue("Save pressed as it began", pressed.get())
            bench.stop()
            await("stopped", 30_000) { bench.engine.phase.value == Phase.Stopped }
            await("kept in Takes", 10_000) { (bench.takesDir.list().orEmpty().toSet() - before).isNotEmpty() }
            assertEquals(
                "the take saved as it began, and not the last one",
                setOf(File(folder!!).name),
                bench.takesDir.list().orEmpty().toSet() - before,
            )
        } finally {
            File(last).deleteRecursively()
            File("$last.keep").delete()
        }
    }
}
