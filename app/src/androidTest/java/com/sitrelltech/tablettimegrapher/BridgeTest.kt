// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.CoreInfo
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.calibreDetail
import com.sitrelltech.tablettimegrapher.core.calibreSearch
import com.sitrelltech.tablettimegrapher.core.checkBph
import com.sitrelltech.tablettimegrapher.core.checkClockPpm
import com.sitrelltech.tablettimegrapher.core.checkLift
import com.sitrelltech.tablettimegrapher.core.takesIn
import com.sitrelltech.tablettimegrapher.core.tonesKnownIn
import com.sitrelltech.tablettimegrapher.ui.settings.calibreRowsAsked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The boundary itself: Kotlin through the real JNI functions into the
 * bridge and core, on the device. The Rust behind it has its own tests
 * (bridge/tests); these hold what crosses over.
 */
@RunWith(AndroidJUnit4::class)
class BridgeTest {
    private fun await(what: String, limitMs: Long, ok: () -> Boolean) {
        val started = System.nanoTime()
        while (!ok()) {
            check((System.nanoTime() - started) / 1_000_000 < limitMs) { "$what did not happen in $limitMs ms" }
            Thread.sleep(50)
        }
    }

    @Test
    fun coresFixedFactsCross() {
        val info = CoreInfo.instance
        assertEquals("timegrapher-core", info.core.name)
        assertTrue("the pinned commit: ${info.core.commit}", info.core.commit.length == 40)
        assertEquals(listOf(2.0, 4.0, 10.0, 20.0, 30.0, 60.0), info.averagesS)
        assertEquals(listOf("2 s", "4 s", "10 s", "20 s", "30 s", "1 min"), info.averages.map { it.text })
        assertEquals(10.0, info.defaultAverageS, 0.0)
        assertEquals(52.0, info.defaultLiftDeg, 0.0)
        assertTrue(info.standardBph.containsAll(listOf(18_000, 21_600, 28_800, 36_000)))
        assertEquals(listOf("DU", "DD", "CD", "CL", "CU", "CR"), info.positions.map { it.code })
        assertEquals("Crown Up (CU, 3H)", info.positions.first { it.code == "CU" }.label)
        // The palette is core's: the window, and the six data colours.
        assertEquals("#161618", info.palette.dark.window)
        assertEquals("#e140a1", info.palette.dark.rate)
        assertEquals("#b80c7e", info.palette.light.rate)
        assertTrue(info.icons.rate.startsWith("<path"))
        assertEquals("1 min", Native.durationText(60.0))
        assertEquals("12:31", Native.lengthText(751.0))
    }

    @Test
    fun theCalibreTableCrosses() {
        val hits = calibreSearch("ETA 2824-2")
        assertEquals("ETA 2824-2", hits.rows.first().name)
        assertTrue("thousands of calibres: ${hits.table}", hits.table > 1000)
        val detail = assertNotNullValue(calibreDetail("ETA 2824-2"))
        assertEquals(28_800, detail.bph)
        assertEquals(50.0, detail.liftDeg!!, 0.0)
        assertNull(calibreDetail("no such calibre anywhere"))
        // Nothing typed lists the common calibres, every one the list says it holds (DECISIONS 62).
        val common = calibreSearch("", calibreRowsAsked(""))
        assertTrue(common.rows.all { it.common })
        assertEquals(common.total, common.rows.size)
        assertTrue("dozens: ${common.total}", common.total > 80)
    }

    /** A card's figure as a number, for a test that holds it to a range: "+5.1", "−20.0", "270°". */
    private fun figure(text: String?): Double =
        assertNotNullValue(text).replace('−', '-').removeSuffix("°").toDouble()

    private fun <T> assertNotNullValue(v: T?): T {
        assertNotNull(v)
        return v!!
    }

    @Test
    fun typedValuesAreCoresToJudge() {
        assertTrue(checkLift(52.0).ok)
        val low = checkLift(5.0)
        assertFalse(low.ok)
        assertEquals(CoreInfo.instance.liftRangeText, low.why)
        assertEquals(21_600, checkBph("21600").bph)
        assertFalse(checkBph("999").ok)
        assertFalse(checkBph("fast").ok)
        assertTrue(checkClockPpm(12.5).ok)
        assertNotNull(checkClockPpm(12.5).words)
    }

    /** Create, feed a synthetic watch, read the cards, stop: the whole of a take across the boundary. */
    @Test
    fun aDemoWatchReadsOnTheCards() {
        val watch = DemoWatch(bph = 21_600, amplitudeDeg = 250.0, rateSPerDay = -20.0, beatErrorMs = 0.8, seconds = 40.0, speed = 25.0)
        Session.demo(SessionConfig(averageS = 30.0), watch).use { s ->
            await("the demo watch's end", 120_000) { s.snapshot(30.0)?.ended == true }
            val meter = s.meter()!!
            assertEquals(40.0, meter.seconds, 0.05)
            assertTrue("a peak below full scale: ${meter.peakDbfs}", meter.peakDbfs < 0 && meter.peakDbfs > -30)
            s.stop()
            val snap: Snapshot = s.snapshot(30.0)!!
            assertEquals("stopped", snap.state)
            assertEquals("demo", snap.source?.kind)
            assertNull(snap.cards.unheard)
            assertEquals("−20.0", snap.cards.rate.figure)
            assertEquals("s/d", snap.cards.rate.unit)
            assertEquals("250°", snap.cards.amplitude.figure)
            assertEquals("0.80", snap.cards.beatError.figure)
            assertEquals("unlock", snap.cards.beatError.source)
            assertEquals("21600", snap.cards.beatRate.autoFigure)
            assertNull(snap.cards.beatRate.set)
            assertEquals("input clock not corrected", snap.cards.rate.clock?.short)
            assertEquals("lift angle 52°, the default", snap.cards.lift.words)
            // The strip's beats cross as flat arrays, Tick and Tock in turn.
            val beats = snap.strip.beats
            assertTrue("thirty seconds of beats: ${beats.size}", beats.size in 150..181)
            assertEquals(1.0 / 6.0, snap.strip.periodS!!, 1e-9)
            assertTrue(beats.side.toSet() == setOf<Byte>(0, 1))
            assertEquals(snap.trend.t.size, snap.trend.rate.size)
            // Asked for by the unlock, the strip's two rows stand the card's figure apart: 0.80 ms here.
            assertEquals("beat", snap.strip.rows)
            val rows = s.snapshot(30.0, rowsAtUnlock = true)!!.strip
            assertEquals("unlock", rows.rows)
            val (tick, tock) = rows.beats.let { b ->
                val lead = { side: Byte -> b.leadMs.filterIndexed { i, _ -> b.side[i] == side }.map { it.toDouble() }.average() }
                lead(0) to lead(1)
            }
            // Signed, as the card's figure from the unlock: the Tick's row the Tock's less that. By size
            // alone, rows turned the wrong way round passed too (DECISIONS 102).
            val unlockMs = snap.reading!!["beat_error_unlock_ms"].toString().toDouble()
            assertEquals(0.8, kotlin.math.abs(unlockMs), 0.06)
            assertEquals(-unlockMs, tick - tock, 0.06)
            // The reading itself comes as core writes it.
            val reading = snap.reading!!
            assertEquals(21_600, reading["bph"].toString().toInt())
            assertTrue(reading.containsKey("caveats"))
            // A setting changed after Stop is read again by core: a lift of 44° moves the amplitude.
            s.retune(null, 44.0, "")
            val relifted = s.snapshot(30.0)!!
            assertEquals(44.0, relifted.cards.lift.deg, 0.0)
            assertTrue(relifted.cards.lift.known)
            assertFalse(relifted.cards.amplitude.figure == "250°")
        }
    }

    /**
     * A Positions Test through the boundary: the demo watch led through
     * the six positions by the step panel's own button, the test ending
     * by itself, and its table and report coming back in core's words.
     */
    @Test
    fun aPositionsTestRunsToItsEndAndGivesItsTable() {
        val choices = CoreInfo.instance.positionsTest
        assertEquals(listOf("DU", "DD", "CD", "CL", "CU", "CR"), choices.order)
        assertEquals(60.0, choices.measureS, 0.0)
        assertEquals(listOf("30 s", "1 min", "90 s", "2 min", "3 min", "5 min"), choices.measures.map { it.text })
        val watch = DemoWatch(bph = 28_800, amplitudeDeg = 265.0, rateSPerDay = 7.0, beatErrorMs = 0.5, speed = 12.0)
        val config = SessionConfig(settleS = 5.0, testMeasureS = 20.0, position = "CR")
        Session.demo(config, watch).use { s ->
            val first = s.snapshot(30.0)!!
            assertEquals("the test starts dial up", "DU", first.position.code)
            assertEquals(true, first.test?.running)
            val pane = s.positions()!!
            assertEquals("test", pane.kind)
            assertEquals("Dial Up (DU, 1 of 6)", pane.banner?.title)
            assertEquals("Pause", pane.banner?.first?.label)
            assertEquals(6, pane.rows.size)
            var steps = 0
            await("the test's end", 120_000) {
                val snap = s.snapshot(30.0)!!
                val doc = s.positions()!!
                // The step panel's own button starts each next position.
                if (snap.test?.phase == "turn" && doc.banner?.first?.action == "next") {
                    assertEquals("Start ${choices.order[steps + 1]} Measurement", doc.banner?.first?.label)
                    s.testAction("next")
                    steps++
                }
                snap.ended
            }
            assertEquals("five turns between six positions", 5, steps)
            s.stop()
            val snap = s.snapshot(30.0)!!
            assertEquals("CR", snap.position.code)
            assertEquals(false, snap.test?.running)
            assertEquals(true, snap.test?.whole)
            assertEquals(6, snap.test?.measured?.size)
            // A strip is sent the changes of position it can show; one as long as the take, all six.
            val whole = s.snapshot(1.0e9)!!
            assertEquals(listOf("DU", "DD", "CD", "CL", "CU", "CR"), whole.strip.moves.map { it.code })
            val doc = s.positions()!!
            assertNull("no step panel once it has ended", doc.banner)
            assertEquals(6, doc.read)
            assertEquals(listOf("DU", "DD", "CD", "CL", "CU", "CR"), doc.rows.map { it.code })
            assertTrue(doc.rows.all { it.state == "read" })
            assertEquals("Crown Down (CD, 9H)", doc.rows[2].label)
            for (row in doc.rows) {
                // Core's cells: a signed rate, with its ± after it where core gives one.
                val rate = figure(row.rate!!.substringBefore(" ±"))
                assertEquals("${row.code}: ${row.rate}", 7.0, rate, 0.5)
                assertEquals("${row.code}: ${row.amplitude}", 265.0, figure(row.amplitude!!.substringBefore(" ±")), 4.0)
                assertEquals("${row.code}: ${row.beatError}", 0.5, figure(row.beatError!!.substringBefore(" ±")), 0.05)
            }
            assertEquals("Average", doc.average?.label)
            assertEquals(7.0, figure(doc.average?.rate), 0.5)
            assertEquals("Largest Difference", doc.largest?.label)
            assertTrue(doc.facts.any { it.startsWith("Vertical less horizontal: ") })
            // Core's position lines, a lane a position, for the chart beside the table.
            assertEquals(listOf("rate", "amplitude", "beat_error"), doc.lines.map { it.series })
            assertEquals(6, doc.lines.first().lanes.size)
            assertEquals(3, doc.lines.first().axis?.size)
            assertTrue(doc.canReport)
            val report = s.positionsReport("text")!!
            assertTrue(report, report.startsWith("Positions Test") && report.contains("Largest Difference"))
            assertTrue(s.positionsReport("tsv")!!.contains("Position\tRate (s/d)"))
        }
    }

    /**
     * The microphone's own path: blocks pushed at a microphone's pace
     * through core's queue, with a stall of two seconds in the middle.
     * The stall is a break, the figures come back after it, and the take
     * is kept with the break listed and no clock log.
     */
    @Test
    fun aMicrophonesBlocksReadAndAStallIsABreak() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val takes = File(context.cacheDir, "test-takes").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val rate = 48_000
            val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
            assertTrue("about ten seconds of sound: ${sound.size}", sound.size in rate * 9..rate * 11)
            val config = SessionConfig(
                sampleRate = rate,
                device = "Test Microphone",
                watch = "Bridge Test",
                saveDir = takes.absolutePath,
                software = "BridgeTest",
            )
            val frames = rate / 10
            val block = FloatArray(frames)
            var at = 0
            Session.microphone(config).use { s ->
                val started = System.nanoTime()
                var sent = 0
                fun pushFor(seconds: Double, offsetS: Double) {
                    val until = sent + (seconds * 10).toInt()
                    while (sent < until) {
                        for (i in 0 until frames) block[i] = sound[(at + i) % sound.size]
                        at = (at + frames) % sound.size
                        s.push(block, frames)
                        sent++
                        // Each block is due a tenth of a second after the last, as a microphone brings them.
                        val due = started + ((sent / 10.0 + offsetS) * 1e9).toLong()
                        val wait = (due - System.nanoTime()) / 1_000_000
                        if (wait > 0) Thread.sleep(wait)
                    }
                }
                pushFor(14.0, 0.0)
                // The input stalls: two seconds pass with no sound. In them the first figure is waited
                // for: it comes after about ten seconds of sound, and may trail the sound by a read or
                // two, more on a slower device (DECISIONS 139).
                val stalled = System.nanoTime()
                await("the first figure", 1_500) { s.snapshot(30.0)?.cards?.rate?.figure != null }
                val before = s.snapshot(30.0)!!
                assertEquals("microphone", before.source?.kind)
                // A ten-second reading of a +5.0 s/d watch, its first or a few seconds after: near it, not to the tenth.
                assertEquals(5.0, figure(before.cards.rate.figure), 0.5)
                // The rest of the two seconds.
                val rest = 2_000 - (System.nanoTime() - stalled) / 1_000_000
                if (rest > 0) Thread.sleep(rest)
                pushFor(16.0, 2.0)
                s.stop()
                val snap = s.snapshot(60.0)!!
                assertEquals("stopped", snap.state)
                val said = snap.status.notices.map { it.text }
                assertTrue("the stall is said: $said", said.any { it.startsWith("The sound stopped for 2.") })
                // Thirty seconds of sound and two lost.
                assertEquals(32.0, snap.recordedS, 0.3)
                assertEquals(5.0, figure(snap.cards.rate.figure), 0.5)
                assertEquals(270.0, figure(snap.cards.amplitude.figure), 3.0)
                // The take: core's recorder wrote it, with the break listed and no clock log.
                val dir = File(assertNotNullValue(snap.status.takeDir))
                // Stop closes its hour as a WAV at once; kept, it is kept as FLAC after.
                assertTrue("its sound as a WAV at Stop: ${dir.list()!!.toList()}", dir.list()!!.any { it.endsWith(".wav") })
                // Allowed first, as the keeper allows it before each: a take heard or opened by an earlier
                // test leaves keeping stopped until the keeper next runs.
                Native.stopKeepingAsFlac(false)
                Native.keepAsFlac(dir.absolutePath)
                val files = dir.list()!!.toList()
                assertTrue("its sound as FLAC: $files", files.any { it.endsWith(".flac") })
                assertTrue(files.contains("session.json"))
                assertFalse("no clock log: $files", files.contains("clock.csv"))
                val record = BridgeJson.parseToJsonElement(File(dir, "session.json").readText()).jsonObject
                assertEquals("\"Bridge Test\"", record["watch"].toString())
                assertEquals("\"Test Microphone\"", record["device"].toString())
                // Core lists the stall, and may cut again just after it where the
                // first late block came later still: between them, two seconds lost.
                val breaks = record["breaks"]!!.jsonArray
                assertTrue("the stall is listed: $breaks", breaks.size in 1..2)
                val lost = breaks.sumOf { it.jsonObject["gap_s"].toString().toDouble() }
                assertEquals(2.0, lost, 0.4)

                // The Takes pane's list of the folder: this take, as its session.json records it.
                val listed = takesIn(takes.absolutePath)
                assertEquals(1, listed.size)
                val kept = listed.single()
                assertEquals(dir.absolutePath, kept.dir)
                assertEquals("Bridge Test", kept.watch)
                assertEquals(listOf("DU"), kept.positions)
                assertEquals("0:30", kept.lengthText)
                assertTrue("its figures in core's words: ${kept.figures}", kept.figures!!.startsWith("rate +5."))
                assertEquals(listOf("audio-001.flac", "session.json"), kept.files.map { it.name })
                assertTrue(kept.breaks in 1..2)

                // Opened again: its own watch, its sound, and the figures it was kept with.
                Session.take(SessionConfig(watch = "Another Watch", position = "CR"), kept.dir).use { again ->
                    await("the take's end", 60_000) { again.snapshot(30.0)?.ended == true }
                    again.stop()
                    val opened = again.snapshot(30.0)!!
                    assertEquals("take", opened.source?.kind)
                    assertEquals("Bridge Test", opened.watch)
                    assertEquals("DU", opened.position.code)
                    assertNull("not recorded again", opened.status.takeDir)
                    // Its thirty seconds of sound and the two lost, as it was heard (DECISIONS 64).
                    assertEquals(snap.recordedS, opened.recordedS, 0.3)
                    assertTrue("the stall is said again: ${opened.status.notices}", opened.status.notices.any { it.text.startsWith("The sound stopped for 2.") })
                    assertEquals(5.0, figure(opened.cards.rate.figure), 0.5)
                    assertEquals(270.0, figure(opened.cards.amplitude.figure), 3.0)
                }
            }
        } finally {
            takes.deleteRecursively()
        }
    }

    /**
     * A microphone whose sound stops for 1.2 s after every 1.4 s, as one's did on a tablet whose
     * plug did not hold: pushed at a microphone's pace, three stops running. The status then says
     * that it keeps cutting out, and of one that plugs in, what to do; a stopped take says nothing.
     */
    @Test
    fun aMicrophoneThatKeepsCuttingOutIsSaidSo() {
        val rate = 48_000
        val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
        val frames = rate / 10
        val block = FloatArray(frames)
        var at = 0
        Session.microphone(SessionConfig(sampleRate = rate, device = "Test Microphone")).use { s ->
            s.setInput("test:usb", "Test USB Microphone", true)
            val started = System.nanoTime()
            var sent = 0
            var stoppedS = 0.0
            fun pushFor(seconds: Double) {
                val until = sent + (seconds * 10).toInt()
                while (sent < until) {
                    for (i in 0 until frames) block[i] = sound[(at + i) % sound.size]
                    at = (at + frames) % sound.size
                    s.push(block, frames)
                    sent++
                    val due = started + ((sent / 10.0 + stoppedS) * 1e9).toLong()
                    val wait = (due - System.nanoTime()) / 1_000_000
                    if (wait > 0) Thread.sleep(wait)
                }
            }
            pushFor(4.0)
            repeat(2) {
                Thread.sleep(1_200)
                stoppedS += 1.2
                pushFor(1.4)
            }
            // Core judges a stop once as much sound again has come after it: two are known by now, at most.
            assertNull("two stops are not said", s.snapshot(30.0)!!.status.cuttingOut)
            Thread.sleep(1_200)
            stoppedS += 1.2
            pushFor(3.0)
            val status = s.snapshot(30.0)!!.status
            val said = assertNotNullValue(status.cuttingOut)
            assertTrue("three stops: ${said.times}", said.times >= 3)
            assertEquals(30.0, said.overS, 0.0)
            assertTrue(
                said.text,
                Regex("The microphone keeps cutting out, \\d+ times in the last 30 s: unplug it and plug it in again").matches(said.text),
            )
            assertTrue("each is a break of its own: ${status.notices}", status.notices.count { it.text.startsWith("The sound stopped for 1.") } >= 3)
            s.stop()
            assertNull("a stopped take says nothing of it", s.snapshot(30.0)!!.status.cuttingOut)
        }
    }

    /**
     * Average Over changed while a watch is heard: the cards take it at once, the take goes on,
     * the trend is read again behind it, and Stop does not wait for that. (Read under the
     * session's lock, a take of some hours held all three up for minutes on a tablet.)
     */
    @Test
    fun aChangeOfAverageOverHoldsNothingUp() {
        Session.demo(SessionConfig(averageS = 2.0), DemoWatch(speed = 20.0)).use { s ->
            await("three minutes heard", 120_000) { (s.meter()?.seconds ?: 0.0) > 180.0 }
            assertFalse(s.snapshot(30.0)!!.trend.behind)
            s.setAverage(10.0)
            val changed = s.snapshot(30.0)!!
            assertEquals(10.0, changed.averageS, 0.0)
            assertNotNull("the cards read at once", changed.cards.rate.figure)
            await("the trend read again", 60_000) { s.snapshot(30.0)?.trend?.behind == false }
            val heard = s.meter()!!.seconds
            await("the take going on", 10_000) { s.meter()!!.seconds > heard + 5 }
            val trend = s.snapshot(30.0)!!.trend
            assertTrue("the trend runs on: ${trend.t.lastOrNull()}", trend.t.last() > heard - 30)
            assertEquals(trend.t, trend.t.sorted().distinct())
            // A change, and Stop straight after it.
            s.setAverage(30.0)
            s.stop()
            assertEquals("stopped", s.snapshot(30.0)!!.state)
            await("the stopped take's trend read again", 60_000) { s.snapshot(30.0)?.trend?.behind == false }
            assertEquals(30.0, s.snapshot(30.0)!!.averageS, 0.0)
            // And a session let go while its trend is being read.
            s.setAverage(4.0)
        }
    }

    /** A session let go is never touched again: every call after close answers nothing. */
    @Test
    fun aClosedSessionIsLeftAlone() {
        val s = Session.demo(SessionConfig(), DemoWatch(seconds = 2.0, speed = 10.0))
        s.close()
        assertNull(s.snapshot(30.0))
        assertNull(s.meter())
        s.push(FloatArray(480), 480)
        s.setPosition("DD")
        s.stop()
        s.close()
    }

    /** What the bridge refuses comes back as an exception with core's reason, not a crash. */
    @Test
    fun aFileThatIsNotThereIsRefusedInWords() {
        val refused = try {
            Session.file(SessionConfig(), "/data/local/tmp/no-such-recording.wav").close()
            null
        } catch (e: IllegalStateException) {
            e.message
        }
        assertNotNull("a missing file is refused", refused)
        assertTrue(refused!!.isNotBlank())
    }

    /**
     * A steady tone in a microphone's sound, as a USB connection's whine: found in the take's first
     * seconds and notched out, said in the status, noted in the take, and remembered for the
     * microphone it came in on.
     */
    @Test
    fun aMicrophonesSteadyToneIsFoundAndRemembered() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val takes = File(context.cacheDir, "tone-takes").apply {
            deleteRecursively()
            mkdirs()
        }
        val remembered = File(context.cacheDir, "tones-test.json").apply { delete() }
        try {
            val rate = 48_000
            val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
            val config = SessionConfig(
                sampleRate = rate,
                device = "Test Microphone",
                saveDir = takes.absolutePath,
                software = "BridgeTest",
                findTones = true,
                tonesFile = remembered.absolutePath,
            )
            val frames = rate / 10
            val block = FloatArray(frames)
            Session.microphone(config).use { s ->
                // As the reader's thread names the microphone Android routed to, before its first block.
                s.setInput("test:usb", "Test USB Microphone", true)
                val started = System.nanoTime()
                var n = 0L
                // 25 s: a tone is remembered once three looks running, ten seconds apart, have found it.
                for (sent in 1..250) {
                    for (i in 0 until frames) {
                        val tone = 0.02 * kotlin.math.sin(2.0 * Math.PI * 9000.0 * (n + i) / rate)
                        block[i] = sound[((n + i) % sound.size).toInt()] + tone.toFloat()
                    }
                    n += frames
                    s.push(block, frames)
                    val wait = (started + (sent / 10.0 * 1e9).toLong() - System.nanoTime()) / 1_000_000
                    if (wait > 0) Thread.sleep(wait)
                }
                s.stop()
                val snap = s.snapshot(30.0)!!
                val tones = snap.status.tones
                assertEquals(listOf(9000.0), tones.notchedHz)
                assertEquals(listOf(9000.0), tones.foundHz)
                assertEquals("Notched out 9 kHz", tones.text)
                assertFalse(tones.finding)
                assertNull("it was notched from the start: ${tones.cameUpText}", tones.cameUpText)
                assertEquals(5.0, figure(snap.cards.rate.figure), 0.5)
                // The take notes it, as the CLI's --notch would be given it.
                val record = File(assertNotNullValue(snap.status.takeDir), "session.json").readText()
                assertTrue("the take's note of its notch: $record", record.contains("\"notch 9000\""))
            }
            val known = tonesKnownIn(remembered.absolutePath)
            assertEquals(listOf("Test USB Microphone"), known.inputs.map { it.name })
            assertEquals(listOf(9000.0), known.inputs[0].hz)
            assertEquals("9 kHz", known.inputs[0].text)
            // A file that is not there remembers nothing, and says so without failing.
            assertTrue(tonesKnownIn(File(context.cacheDir, "no-such-tones.json").absolutePath).inputs.isEmpty())
        } finally {
            takes.deleteRecursively()
            remembered.delete()
        }
    }
}
