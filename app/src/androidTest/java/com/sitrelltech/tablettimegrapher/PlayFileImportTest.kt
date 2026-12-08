// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A file picked for Play a File is copied in, into a folder of its own (DECISIONS 126). The folder was
 * emptied before the new copy was made, so a pick that failed left Play a File on a file deleted; and
 * a provider that refused to name the file ended the app, as the name was asked outside the guard.
 */
@RunWith(AndroidJUnit4::class)
class PlayFileImportTest {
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
        return made!!.also { vm -> vm.update { AppSettings() } }
    }

    @Test
    fun aPickThatFailsLeavesPlayAFileOnTheFileItHad() {
        val vm = bench()
        val sound = File(app.cacheDir, "play-file-import-test.wav").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        try {
            vm.importFile(Uri.fromFile(sound))
            await("the first file copied in", 10_000) { vm.settings.value.filePath.isNotEmpty() }
            val first = File(vm.settings.value.filePath)
            assertTrue("its copy is there", first.isFile)
            vm.engine.clearProblem()
            vm.importFile(Uri.fromFile(File(app.cacheDir, "no-such-file.wav")))
            await("the failed pick said", 10_000) { vm.engine.problem.value != null }
            assertEquals("Play a File keeps the file it had", first.absolutePath, vm.settings.value.filePath)
            assertTrue("and that file is still there", first.isFile)
        } finally {
            sound.delete()
            vm.update { AppSettings() }
        }
    }

    @Test
    fun aProviderThatRefusesToNameTheFileIsSaid() {
        val vm = bench()
        try {
            vm.engine.clearProblem()
            // The contacts, which this app has no leave to read: asked for a name, the provider throws.
            vm.importFile(Uri.parse("content://com.android.contacts/contacts"))
            await("the refusal said", 10_000) { vm.engine.problem.value != null }
            assertTrue(vm.engine.problem.value!!, vm.engine.problem.value!!.startsWith("The file could not be read"))
            assertEquals("nothing is picked", "", vm.settings.value.filePath)
        } finally {
            vm.update { AppSettings() }
        }
    }
}
