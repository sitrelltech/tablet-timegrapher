// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.TakeDoc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/**
 * Share or Save a Copy pressed while a take is being packed. Each packing emptied the one export
 * folder first, so two at once mixed their files, or cut one short: one take is packed at a time.
 */
@RunWith(AndroidJUnit4::class)
class PackingTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    /** Where the test's view models are kept, as the screen keeps its own. */
    private val store = ViewModelStore()

    /**
     * A view model made as the screen makes one, its start-up work done before a take is packed, as
     * WhileStillTest waits for it: that work empties the exports folder (DECISIONS 191 and 197).
     */
    private fun benchVm(): BenchViewModel {
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            made = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[BenchViewModel::class.java]
        }
        runBlocking { withTimeout(30_000) { made!!.startUp.join() } }
        return made!!
    }

    /** The test's view models cleared, as the screen's are when it goes: their engines are closed. */
    @After
    fun clearViewModels() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
    }

    @Test
    fun oneTakeIsPackedAtATime() = runBlocking {
        val vm = benchVm()
        // A take of a large sound file, so packing it takes a moment.
        val dir = File(vm.takesDir, "2026-01-01T00-00-00_DU-packing-test").apply { deleteRecursively(); mkdirs() }
        val zips = mutableListOf<File>()
        try {
            File(dir, "audio-001.wav").outputStream().use { out -> repeat(64) { out.write(ByteArray(1 shl 20)) } }
            File(dir, "session.json").writeText("{}")
            val take = TakeDoc(dir = dir.absolutePath, name = dir.name)
            val first = async(Dispatchers.IO) { vm.zipTake(take) }
            val until = System.currentTimeMillis() + 10_000
            while (!vm.packing.value) {
                assertTrue("packing began", System.currentTimeMillis() < until)
                Thread.sleep(1)
            }
            assertNull("a second packing waits its turn", vm.zipTake(take))
            val zip = present(first.await()).also { zips += it }
            val names = ZipFile(zip).use { z -> z.entries().toList().map { it.name } }
            assertEquals(listOf("${dir.name}/audio-001.wav", "${dir.name}/session.json"), names)
            // Packed again, its own file: the first, which the app it was shared to may still be
            // reading, is left as it was.
            Thread.sleep(5)
            val again = present(vm.zipTake(take)).also { zips += it }
            assertTrue("two files: $zip, $again", again.absolutePath != zip.absolutePath)
            assertTrue("the first still there", zip.isFile && zip.length() > 0)
            assertEquals(zip.name, again.name)
        } finally {
            dir.deleteRecursively()
            // Each zip goes with the export folder of its own it was packed into.
            zips.forEach { it.parentFile?.deleteRecursively() }
        }
    }

    /**
     * A pack that fails part way leaves nothing behind. Its zip, part written, stayed in the cache for
     * up to an hour, holding room a take needs, and a second try could not clear it (DECISIONS 93).
     */
    @Test
    fun aPackThatFailsLeavesNothingBehind() = runBlocking {
        val vm = benchVm()
        val exports = File(app.cacheDir, "exports")
        val dir = File(vm.takesDir, "2026-01-01T00-00-00_DU-failing-pack").apply { deleteRecursively(); mkdirs() }
        try {
            File(dir, "audio-001.wav").outputStream().use { out -> repeat(160) { out.write(ByteArray(1 shl 20)) } }
            val record = File(dir, "session.json").apply { writeText("{}") }
            val take = TakeDoc(dir = dir.absolutePath, name = dir.name)
            val packed = async(Dispatchers.IO) { vm.zipTake(take) }
            // Once its zip is begun, a file of the take goes: the pack fails when it reaches it.
            val until = System.currentTimeMillis() + 20_000
            while (exports.walk().none { it.name == "${dir.name}.zip" }) {
                assertTrue("packing began", System.currentTimeMillis() < until)
                Thread.sleep(1)
            }
            record.delete()
            assertNull("not packed", packed.await())
            val left = exports.walk().filter { it.name == "${dir.name}.zip" }.toList()
            assertTrue("nothing left behind: $left", left.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * Save a Copy writes the zip straight into the place picked, with nothing left in the cache: a
     * copy of a take of hours stayed there for up to an hour after it was saved (DECISIONS 93).
     */
    @Test
    fun aCopyIsWrittenStraightToWhereItIsSaved() {
        val vm = benchVm()
        val exports = File(app.cacheDir, "exports")
        val dir = File(vm.takesDir, "2026-01-01T00-00-00_DU-copy").apply { deleteRecursively(); mkdirs() }
        val copy = File(app.cacheDir, "saved-copy.zip").apply { delete() }
        try {
            File(dir, "audio-001.wav").outputStream().use { out -> repeat(4) { out.write(ByteArray(1 shl 20)) } }
            File(dir, "session.json").writeText("{}")
            val before = exports.walk().count { it.name == "${dir.name}.zip" }
            vm.saveCopy(TakeDoc(dir = dir.absolutePath, name = dir.name), android.net.Uri.fromFile(copy))
            val until = System.currentTimeMillis() + 20_000
            while (!copy.isFile || vm.packing.value) {
                assertTrue("the copy written", System.currentTimeMillis() < until)
                Thread.sleep(5)
            }
            val names = ZipFile(copy).use { z -> z.entries().toList().map { it.name } }
            assertEquals(listOf("${dir.name}/audio-001.wav", "${dir.name}/session.json"), names)
            assertEquals("nothing packed into the cache", before, exports.walk().count { it.name == "${dir.name}.zip" })
        } finally {
            dir.deleteRecursively()
            copy.delete()
        }
    }

    /** A take with no room to pack it is not packed: said, with nothing written (DECISIONS 93). */
    @Test
    fun aTakeWithNoRoomToPackItIsNotPacked() = runBlocking {
        val vm = benchVm()
        val exports = File(app.cacheDir, "exports")
        val dir = File(vm.takesDir, "2026-01-01T00-00-00_DU-no-room").apply { deleteRecursively(); mkdirs() }
        try {
            // A terabyte of sound, as its length says, which takes no room of its own.
            val made = runCatching { RandomAccessFile(File(dir, "audio-001.flac"), "rw").use { it.setLength(1L shl 40) } }
            assumeTrue("a sparse file of a terabyte: ${made.exceptionOrNull()}", made.isSuccess)
            File(dir, "session.json").writeText("{}")
            assertNull("not packed", vm.zipTake(TakeDoc(dir = dir.absolutePath, name = dir.name)))
            assertTrue("said: ${vm.engine.problem.value}", vm.engine.problem.value?.contains("too little to pack it") == true)
            assertTrue("nothing written", exports.walk().none { it.name == "${dir.name}.zip" })
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun <T : Any> present(value: T?): T {
        assertNotNull("the first take packed", value)
        return value!!
    }
}
