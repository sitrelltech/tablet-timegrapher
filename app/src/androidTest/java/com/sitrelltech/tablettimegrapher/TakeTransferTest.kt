// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.BridgeJson
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Shelved
import com.sitrelltech.tablettimegrapher.core.TakeZips
import com.sitrelltech.tablettimegrapher.core.TransferReport
import com.sitrelltech.tablettimegrapher.core.ZipShelf
import com.sitrelltech.tablettimegrapher.core.ZipSource
import com.sitrelltech.tablettimegrapher.core.takesIn
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/** Takes moved off the tablet and back as zips: Save Every Take and Import Takes (DECISIONS 119 and 120). */
@RunWith(AndroidJUnit4::class)
class TakeTransferTest {
    private val rate = 48_000
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    private fun benchVm(): BenchViewModel {
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        return made!!
    }

    private fun writeWav(f: File, seconds: Double) {
        val sound = Native.demoSound(BridgeJson.encodeToString(DemoWatch.serializer(), DemoWatch()), rate, 10.0)
        val n = (seconds * rate).toInt()
        val data = ByteBuffer.allocate(44 + 2 * n).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + 2 * n).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(2 * rate).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(2 * n)
        for (i in 0 until n) data.putShort((sound[i % sound.size] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        f.writeBytes(data.array())
    }

    /** A kept take of the demo watch in [dir], each of its hours of [seconds] kept as FLAC, as core's recorder keeps them. */
    private fun keptTake(dir: File, vararg seconds: Double): File {
        dir.deleteRecursively()
        dir.mkdirs()
        val hours = seconds.indices.map { "audio-%03d.wav".format(it + 1) }
        seconds.forEachIndexed { i, s -> writeWav(File(dir, hours[i]), s) }
        File(dir, "session.json").writeText(
            """{"watch": "", "calibre": "", "position": "DU", "first_position": "DU", "sample_rate": $rate,""" +
                """ "bits": 16, "duration_s": ${seconds.sum()}, "segments": [${hours.joinToString { "\"$it\"" }}], "notes": []}""",
        )
        // Kept as the keeper keeps an hour: allowed first, as it allows it before each.
        Native.stopKeepingAsFlac(false)
        Native.keepAsFlac(dir.absolutePath)
        hours.forEach { assertTrue("$it kept as FLAC", File(dir, it.replace(".wav", ".flac")).isFile && !File(dir, it).exists()) }
        return dir
    }

    /** A folder of plain files to save zips into, as the folder picked would hold them. */
    private fun shelfOf(folder: File) = ZipShelf { name ->
        val f = File(folder, name)
        if (f.exists()) null else Shelved(f.outputStream()) { f.delete() }
    }

    private fun waitForReport(vm: BenchViewModel): TransferReport {
        val until = System.currentTimeMillis() + 120_000
        while (vm.transferReport.value == null) {
            assertTrue("the transfer ended", System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
        return vm.transferReport.value!!.also { vm.dismissTransferReport() }
    }

    /** Each zip holds its take's folder and nothing else, every file as it is kept, byte for byte. */
    private fun assertHolds(zip: File, take: File) {
        ZipFile(zip).use { z ->
            val names = z.entries().toList().map { it.name }
            assertEquals(take.listFiles()!!.map { "${take.name}/${it.name}" }.sorted(), names)
            for (f in take.listFiles()!!) {
                val entry = z.getEntry("${take.name}/${f.name}")
                assertNotNull("${f.name} in ${zip.name}", entry)
                assertArrayEquals("${f.name} as kept", f.readBytes(), z.getInputStream(entry).use { it.readBytes() })
            }
        }
    }

    /**
     * Save Every Take writes each kept take as a zip of its own, in Save a Copy's form, into the folder
     * picked: a take of two hours kept as FLAC and one of one, each whole, and says so at the end.
     */
    @Test
    fun everyTakeIsSavedAsAZipOfItsOwn() {
        val vm = benchVm()
        val two = keptTake(File(vm.takesDir, "2026-01-03T00-00-00_DU-every"), 30.0, 12.0)
        val one = keptTake(File(vm.takesDir, "2026-01-03T01-00-00_DU-every"), 20.0)
        val folder = File(app.cacheDir, "every-take-test").apply { deleteRecursively(); mkdirs() }
        try {
            vm.saveEveryTake(shelfOf(folder))
            val report = waitForReport(vm)
            val listed = File(vm.takesDir.absolutePath).listFiles()!!.count { File(it, "session.json").isFile }
            assertEquals("a zip for each take: ${report.summary} ${report.lines}", listed, folder.list()!!.size)
            assertTrue("said: ${report.summary}", report.lines.isEmpty() && report.summary.contains("$listed takes were saved"))
            assertHolds(File(folder, "${two.name}.zip"), two)
            assertHolds(File(folder, "${one.name}.zip"), one)
        } finally {
            two.deleteRecursively()
            one.deleteRecursively()
            folder.deleteRecursively()
        }
    }

    /** A zip that can't be made, or fails part way, is said by name, the others are saved, and none is left part written. */
    @Test
    fun aTakeThatCannotBeSavedIsSaidAndTheOthersAreSaved() {
        val vm = benchVm()
        val good = keptTake(File(vm.takesDir, "2026-01-04T00-00-00_DU-saved"), 20.0)
        val bad = keptTake(File(vm.takesDir, "2026-01-04T01-00-00_DU-failing"), 20.0)
        val folder = File(app.cacheDir, "every-take-failing").apply { deleteRecursively(); mkdirs() }
        try {
            // The failing take's zip breaks once part written, as a full card would.
            val shelf = ZipShelf { name ->
                val f = File(folder, name)
                val out = if (name.startsWith(bad.name)) {
                    object : java.io.FileOutputStream(f) {
                        var written = 0L
                        override fun write(b: ByteArray, off: Int, len: Int) {
                            written += len
                            if (written > 64 * 1024) throw java.io.IOException("No space left on device")
                            super.write(b, off, len)
                        }
                    }
                } else {
                    f.outputStream()
                }
                Shelved(out) { f.delete() }
            }
            vm.saveEveryTake(shelf)
            val report = waitForReport(vm)
            assertEquals("the failing one said by name: ${report.lines}", 1, report.lines.count { it.startsWith("${bad.name}.zip") })
            assertTrue("why: ${report.lines}", report.lines.any { it.contains("No space left on device") })
            assertTrue("nothing part written left", !File(folder, "${bad.name}.zip").exists())
            assertHolds(File(folder, "${good.name}.zip"), good)
        } finally {
            good.deleteRecursively()
            bad.deleteRecursively()
            folder.deleteRecursively()
        }
    }

    /** Zips as the picker gives them to import: each by its name and size. */
    private fun sourcesOf(vararg zips: File) = zips.map { z -> ZipSource(z.name, z.length()) { z.inputStream() } }

    /**
     * A take of two hours kept as FLAC, saved by Save Every Take and imported again, comes back exactly:
     * every file byte for byte, listed in Takes with its two hours and its length, and nothing is left
     * beside Takes (DECISIONS 120).
     */
    @Test
    fun aTakeSavedAndImportedComesBackExactly() {
        val vm = benchVm()
        val take = keptTake(File(vm.takesDir, "2026-01-06T00-00-00_DU-round-trip"), 30.0, 12.0)
        val folder = File(app.cacheDir, "round-trip").apply { deleteRecursively(); mkdirs() }
        val aside = File(app.cacheDir, "round-trip-aside").apply { deleteRecursively() }
        try {
            vm.saveEveryTake(shelfOf(folder))
            waitForReport(vm)
            val zip = File(folder, "${take.name}.zip")
            // The take goes from Takes, as on a tablet it was never on, its files kept aside to compare.
            take.copyRecursively(aside)
            take.deleteRecursively()
            vm.importTakes(sourcesOf(zip))
            val report = waitForReport(vm)
            assertEquals("${report.lines}", "The take was imported into Takes.", report.summary)
            assertEquals(aside.list()!!.sorted(), take.list()!!.sorted())
            for (f in aside.listFiles()!!) assertArrayEquals(f.name, f.readBytes(), File(take, f.name).readBytes())
            val listed = takesIn(vm.takesDir.absolutePath).first { it.name == take.name }
            assertEquals(listOf("audio-001.flac", "audio-002.flac"), listed.sound.map { File(it).name })
            assertEquals(42.0, listed.durationS, 1e-9)
            assertTrue("nothing left beside Takes", !File(vm.takesDir.parentFile, "importing").exists())
        } finally {
            take.deleteRecursively()
            folder.deleteRecursively()
            aside.deleteRecursively()
        }
    }

    /**
     * Import Takes leaves out a take already in Takes, a zip cut short, a take one of whose hours is
     * missing, one there is no room for, and what is not a zip, each said in words by its name, and
     * takes nothing in from them (DECISIONS 120).
     */
    @Test
    fun importLeavesOutWhatIsNotATakeAndSaysWhy() {
        val vm = benchVm()
        val take = keptTake(File(vm.takesDir, "2026-01-07T00-00-00_DU-refusals"), 20.0)
        val folder = File(app.cacheDir, "refusals").apply { deleteRecursively(); mkdirs() }
        val missing = File(app.cacheDir, "refusals-src/2026-01-07T01-00-00_DU-missing").apply { deleteRecursively(); mkdirs() }
        try {
            vm.saveEveryTake(shelfOf(folder))
            waitForReport(vm)
            val zip = File(folder, "${take.name}.zip")
            // A take not in Takes, its zip cut short where its list of files begins.
            val whole = File(missing.parentFile, "2026-01-07T02-00-00_DU-cut").also { take.copyRecursively(it) }
            val bytes = File(folder, "whole.zip").also { TakeZips.write(whole, it.outputStream()) }.readBytes()
            val directory = (0..bytes.size - 4).first {
                bytes[it] == 0x50.toByte() && bytes[it + 1] == 0x4B.toByte() && bytes[it + 2] == 0x01.toByte() && bytes[it + 3] == 0x02.toByte()
            }
            val cut = File(folder, "cut.zip").apply { writeBytes(bytes.copyOf(directory)) }
            File(missing, "session.json").writeText(
                """{"sample_rate": $rate, "segments": ["audio-001.flac"], "duration_s": 20.0}""",
            )
            val lacking = File(folder, "lacking.zip").also { TakeZips.write(missing, it.outputStream()) }
            val notAZip = File(folder, "notes.zip").apply { writeText("not a zip at all") }
            val before = vm.takesDir.list()!!.toSet()
            vm.importTakes(
                sourcesOf(zip, cut, lacking, notAZip) + ZipSource("huge.zip", 1L shl 40) { zip.inputStream() },
            )
            val report = waitForReport(vm)
            assertEquals("0 of 5 were imported into Takes. Not imported:", report.summary)
            val lines = report.lines
            assertEquals(5, lines.size)
            assertEquals("${zip.name}: ${take.name} is already in Takes, so it was left as it is.", lines[0])
            assertEquals("cut.zip: ${TakeZips.CUT_SHORT}", lines[1])
            assertEquals("lacking.zip: ${missing.name}: Its sound audio-001.flac is missing.", lines[2])
            assertEquals("notes.zip: ${TakeZips.NO_TAKE}", lines[3])
            assertTrue(lines[4], lines[4].startsWith("huge.zip: Importing it needs ") && lines[4].contains("still have room for a take"))
            assertEquals("nothing new in Takes", before, vm.takesDir.list()!!.toSet())
            assertTrue("nothing left beside Takes", !File(vm.takesDir.parentFile, "importing").exists())
        } finally {
            take.deleteRecursively()
            folder.deleteRecursively()
            missing.parentFile!!.deleteRecursively()
        }
    }
}
