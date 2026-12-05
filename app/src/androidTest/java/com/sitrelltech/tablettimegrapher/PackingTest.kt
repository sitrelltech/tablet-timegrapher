// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.TakeDoc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

/**
 * Share or Save a Copy pressed while a take is being packed. Each packing emptied the one export
 * folder first, so two at once mixed their files, or cut one short: one take is packed at a time.
 */
@RunWith(AndroidJUnit4::class)
class PackingTest {
    @Test
    fun oneTakeIsPackedAtATime() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val vm = InstrumentationRegistry.getInstrumentation().let { inst ->
            var made: BenchViewModel? = null
            inst.runOnMainSync { made = BenchViewModel(app) }
            made!!
        }
        // A take of a large sound file, so packing it takes a moment.
        val dir = File(vm.takesDir, "2026-01-01T00-00-00_DU-packing-test").apply { deleteRecursively(); mkdirs() }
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
            val zip = present(first.await())
            val names = ZipFile(zip).use { z -> z.entries().toList().map { it.name } }
            assertEquals(listOf("${dir.name}/audio-001.wav", "${dir.name}/session.json"), names)
            // Packed again, its own file: the first, which the app it was shared to may still be
            // reading, is left as it was.
            Thread.sleep(5)
            val again = present(vm.zipTake(take))
            assertTrue("two files: $zip, $again", again.absolutePath != zip.absolutePath)
            assertTrue("the first still there", zip.isFile && zip.length() > 0)
            assertEquals(zip.name, again.name)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun <T : Any> present(value: T?): T {
        assertNotNull("the first take packed", value)
        return value!!
    }
}
