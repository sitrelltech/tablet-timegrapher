// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.Manifest
import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.FlacKeeper
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.ScratchTakes
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A take the app could not stop: closed or killed while it listened, or the tablet run flat. It was
 * left in the scratch folder, and the next Listen deleted it, though Keep Each Take was on.
 */
@RunWith(AndroidJUnit4::class)
class ScratchTakesTest {
    @get:Rule
    val microphone: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private lateinit var root: File
    private lateinit var scratchDir: File
    private lateinit var takesDir: File

    @Before
    fun folders() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        root = File(app.cacheDir, "scratch-takes-test").apply { deleteRecursively() }
        scratchDir = File(root, "scratch").apply { mkdirs() }
        takesDir = File(root, "takes").apply { mkdirs() }
    }

    @After
    fun tidyUp() {
        root.deleteRecursively()
    }

    /** Give [s] [seconds] of the demo watch, in tenths of a second, and wait until it has taken it in. */
    private fun hear(s: Session, seconds: Double) {
        // As the app's microphone names the input once Android has picked it.
        s.setInput("test:mic", "Test Microphone", false)
        val rate = 48_000
        val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
        val frames = rate / 10
        val block = FloatArray(frames)
        val total = (seconds * rate).toLong()
        val started = System.nanoTime()
        var at = 0L
        while (at < total) {
            val n = minOf(frames.toLong(), total - at).toInt()
            for (i in 0 until n) block[i] = sound[((at + i) % sound.size).toInt()]
            s.push(block, n)
            at += n
            // At the pace a microphone brings them: core refuses an input that runs ahead of real time.
            val wait = (started + (at * 1e9 / rate).toLong() - System.nanoTime()) / 1_000_000
            if (wait > 0) Thread.sleep(wait)
        }
        val until = System.currentTimeMillis() + 30_000
        while ((s.meter()?.seconds ?: 0.0) < seconds - 0.01) {
            assertTrue("the sound taken in: ${s.meter()?.seconds} s of $seconds", System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    /**
     * A microphone's take of [seconds] of the demo watch, let go as the screen that held it went
     * (Back, the app closed): its files are finished, but it was never moved into Takes. A take
     * killed outright, its record behind its sound, is brought up to it by the bridge
     * (bridge/tests/left_behind.rs).
     */
    private fun leftUnstopped(seconds: Double): File {
        val dir: String
        Session.microphone(SessionConfig(sampleRate = 48_000, device = "Test Microphone", saveDir = scratchDir.absolutePath)).use { s ->
            hear(s, seconds)
            dir = s.snapshot(30.0)!!.status.takeDir!!
        }
        return File(dir)
    }

    private fun lengthOf(take: File): Double =
        Json.parseToJsonElement(File(take, "session.json").readText()).jsonObject["duration_s"]!!.jsonPrimitive.double

    private fun mark(take: File) = File(scratchDir, take.name + ".keep")

    @Test
    fun aTakeToKeepLeftUnstoppedIsKeptUpToItsSound() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        val left = leftUnstopped(5.0)
        scratch.markKeep(left)
        assertTrue("its mark beside it", mark(left).exists())
        assertEquals(1, scratch.tidy(clear = false))
        val kept = File(takesDir, left.name)
        assertTrue("moved into Takes", kept.isDirectory)
        assertFalse("not left behind", left.exists())
        assertFalse("its mark goes with it", mark(left).exists())
        assertEquals("its record says what its sound holds", 5.0, lengthOf(kept), 0.11)
        assertFalse("no clock log, as at Stop", File(kept, "clock.csv").exists())
    }

    @Test
    fun aTakeToKeepLeftUnstoppedIsKeptAtTheNextListenNotDeleted() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        val left = leftUnstopped(3.0)
        scratch.markKeep(left)
        assertEquals(1, scratch.tidy(clear = true))
        assertTrue(File(takesDir, left.name).isDirectory)
        assertEquals("the scratch folder is clear for the next take", 0, scratchDir.listFiles().orEmpty().size)
    }

    /**
     * What the next Listen lets go, it counts as room: the take not kept, but no take to keep, and
     * nothing while a take is recorded into (DECISIONS 78).
     */
    @Test
    fun theRoomListenFreesIsTheTakeNotKept() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        val notKept = leftUnstopped(3.0)
        val toKeep = leftUnstopped(3.0).also { mark(it).createNewFile() }
        val bytes = notKept.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
        assertTrue("a take of 3 s holds its sound: $bytes", bytes > 3 * 48_000 * 2)
        assertEquals(bytes, scratch.clearable())
        assertTrue(toKeep.isDirectory)
    }

    @Test
    fun aTakeNotToKeepGoesAtTheNextListenAsBefore() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        val left = leftUnstopped(3.0)
        assertEquals(0, scratch.tidy(clear = false))
        assertTrue("left where it is until the next Listen", left.isDirectory)
        assertEquals(0, scratch.tidy(clear = true))
        assertFalse(left.exists())
        assertEquals(0, takesDir.listFiles().orEmpty().size)
    }

    @Test
    fun aTakeStillHeardIsLeftAlone() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        Session.microphone(SessionConfig(sampleRate = 48_000, device = "Test Microphone", saveDir = scratchDir.absolutePath)).use { s ->
            hear(s, 3.0)
            val live = File(s.snapshot(30.0)!!.status.takeDir!!)
            scratch.markKeep(live)
            assertEquals(0, scratch.tidy(clear = true))
            assertTrue("a take still heard is not touched", live.isDirectory)
            assertTrue("nor its mark", mark(live).exists())
        }
    }

    /** One take's mark says nothing of another's. */
    @Test
    fun oneTakesMarkDoesNotKeepAnother() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        val first = leftUnstopped(3.0)
        val second = leftUnstopped(3.0)
        assertFalse(first.name == second.name)
        scratch.markKeep(first)
        assertEquals(1, scratch.tidy(clear = true))
        assertTrue(File(takesDir, first.name).isDirectory)
        assertFalse("the take not to keep went", second.exists())
        assertFalse(File(takesDir, second.name).exists())
    }

    /**
     * A take to keep that can't be moved into Takes stays, with its mark, through Listens that keep
     * nothing, and is kept once it can be.
     */
    @Test
    fun aTakeToKeepThatCannotBeMovedIsNeverDeleted() {
        // Takes as a file, not a folder: nothing can be moved into it.
        takesDir.deleteRecursively()
        takesDir.writeText("not a folder")
        val scratch = ScratchTakes(scratchDir, takesDir)
        val left = leftUnstopped(3.0)
        scratch.markKeep(left)
        assertEquals(0, scratch.tidy(clear = true))
        assertTrue("kept where it is", left.isDirectory)
        assertTrue("and still marked", mark(left).exists())
        // A Listen whose take is not kept, and the one after it.
        val other = leftUnstopped(3.0)
        assertEquals(0, scratch.tidy(clear = true))
        assertTrue(left.isDirectory)
        assertTrue(mark(left).exists())
        assertFalse(other.exists())
        // Once Takes can be written to, it is kept.
        takesDir.delete()
        takesDir.mkdirs()
        assertEquals(1, scratch.tidy(clear = true))
        assertTrue(File(takesDir, left.name).isDirectory)
    }

    /**
     * A take to keep whose length core can't read (its record lists an hour that is not there) is
     * kept with its sound, never deleted.
     */
    @Test
    fun aTakeToKeepWhoseLengthCannotBeReadIsKeptWithItsSound() {
        val scratch = ScratchTakes(scratchDir, takesDir)
        val left = leftUnstopped(3.0)
        val record = File(left, "session.json")
        val doc = Json.parseToJsonElement(record.readText()).jsonObject
        val hours = doc["segments"]!!.jsonArray + JsonPrimitive("audio-009.flac")
        record.writeText(JsonObject(doc + ("segments" to JsonArray(hours))).toString())
        val sound = left.listFiles().orEmpty().filter { it.name.endsWith(".flac") || it.name.endsWith(".wav") }.map { it.name }
        assertFalse("it holds its sound", sound.isEmpty())
        scratch.markKeep(left)
        assertEquals(1, scratch.tidy(clear = true))
        val kept = File(takesDir, left.name)
        assertTrue("kept in Takes", kept.isDirectory)
        for (name in sound) assertTrue("with $name", File(kept, name).isFile)
    }

    /**
     * A take to keep left behind once the app's start has tidied, kept by the next microphone Listen,
     * is said as the start says it. Listen kept it without a word, and the start's tidy, run at once
     * with Listen's, could leave it to Listen's (DECISIONS 152).
     */
    @Test
    fun aTakeKeptAtListenIsSaid() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        // Listen is pressed on the bench, on screen, its microphone a stand-in.
        val screen = ActivityScenario.launch(MainActivity::class.java)
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        // What the screen's view model and this one keep as they start is done before the take is
        // left: either would keep it as it starts, and Listen would have none to keep (DECISIONS 197).
        var shown: BenchViewModel? = null
        screen.onActivity { shown = ViewModelProvider(it)[BenchViewModel::class.java] }
        runBlocking { withTimeout(30_000) { shown!!.startUp.join(); vm.startUp.join() } }
        val benchScratch = File(app.getExternalFilesDir(null) ?: app.filesDir, "scratch")
        val left: File
        Session.microphone(SessionConfig(sampleRate = 48_000, device = "Test Microphone", saveDir = benchScratch.absolutePath)).use { s ->
            hear(s, 3.0)
            left = File(s.snapshot(30.0)!!.status.takeDir!!)
        }
        ScratchTakes(benchScratch, vm.takesDir).markKeep(left)
        vm.engine.microphoneOf = { NoBeatStopTest.StoppingWatch(runsS = 600.0) }
        vm.update { AppSettings(input = InputKind.Microphone, saveTakes = false) }
        var heard: String? = null
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen() }
            val until = System.currentTimeMillis() + 15_000
            while (vm.engine.phase.value != Phase.Listening) {
                assertTrue("listening: ${vm.engine.problem.value}", System.currentTimeMillis() < until)
                Thread.sleep(20)
            }
            heard = vm.engine.takeFolder
            assertTrue("kept in Takes", File(vm.takesDir, left.name).isDirectory)
            assertTrue(
                "said: ${vm.engine.problem.value}",
                vm.engine.problem.value?.contains("A take the app could not stop was kept in Takes") == true,
            )
        } finally {
            vm.engine.close()
            val until = System.currentTimeMillis() + 30_000
            while (vm.engine.phase.value.let { it == Phase.Listening || it == Phase.Stopping } && System.currentTimeMillis() < until) {
                Thread.sleep(50)
            }
            // Not while its hour is being kept as FLAC.
            runBlocking { FlacKeeper.whileStill(vm.takesDir) { File(vm.takesDir, left.name).deleteRecursively() } }
            left.deleteRecursively()
            File(benchScratch, left.name + ".keep").delete()
            heard?.let { File(it).deleteRecursively() }
            vm.update { AppSettings() }
            screen.close()
        }
    }
}
