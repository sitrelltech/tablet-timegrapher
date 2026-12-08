// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.TakeDoc
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.ui.bench.TakesPane
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

/**
 * Save a Copy with the screen made again while Android's picker is open, as Android makes it when it
 * has ended the app meanwhile, or for a change the app does not handle itself (DECISIONS 194); and
 * with the take gone from Takes while its place was picked (DECISIONS 199).
 */
@RunWith(AndroidJUnit4::class)
class SaveCopyRestoreTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Android's pickers, as the test stands in for them: what was asked for is kept, for the test to answer. */
    private class Picker : ActivityResultRegistry() {
        var asked: Int? = null

        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            asked = requestCode
        }
    }

    /**
     * The take whose copy was asked for is still copied once a place is picked. It was remembered only
     * while the screen lasted, so the place picked got nothing, and nothing was said.
     */
    @Test
    fun aCopyIsSavedThoughTheScreenIsMadeAgainWhileItsPlaceIsPicked() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val store = ViewModelStore()
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            made = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[BenchViewModel::class.java]
        }
        val vm = made!!
        // What the view model does as it starts is done first: it empties the exports folder under the
        // packing's flag, which Save a Copy takes too (DECISIONS 197).
        runBlocking { withTimeout(30_000) { vm.startUp.join() } }
        val dir = File(vm.takesDir, "2026-01-08T00-00-00_DU-copy-restored").apply { deleteRecursively(); mkdirs() }
        val copy = File(app.cacheDir, "restored-copy.zip").apply { delete() }
        val picker = Picker()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = picker
        }
        try {
            File(dir, "audio-001.wav").outputStream().use { it.write(ByteArray(1 shl 16)) }
            File(dir, "session.json").writeText("{}")
            val restoring = StateRestorationTester(compose)
            restoring.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    TimegrapherTheme(dark = false, textScale = 1f) { TakesPane(vm, AppSettings(), Phase.Idle) }
                }
            }
            compose.waitUntil(10_000) { vm.takes.value.any { it.dir == dir.absolutePath } }
            // Its own row's Save a Copy, whatever other takes the tablet keeps.
            val row = vm.takes.value.indexOfFirst { it.dir == dir.absolutePath }
            compose.onAllNodesWithContentDescription("Save a Copy: the take as one zip file, where you choose")[row]
                .performScrollTo()
                .performClick()
            compose.waitForIdle()
            val asked = picker.asked
            assertNotNull("a place asked for", asked)
            // The screen made again while the picker is open, then the place picked.
            restoring.emulateSavedInstanceStateRestore()
            compose.runOnIdle { picker.dispatchResult(asked!!, Activity.RESULT_OK, Intent().setData(Uri.fromFile(copy))) }
            val until = System.currentTimeMillis() + 20_000
            while (!copy.isFile || copy.length() == 0L || vm.packing.value) {
                assertTrue("the copy written", System.currentTimeMillis() < until)
                Thread.sleep(20)
            }
            val names = ZipFile(copy).use { z -> z.entries().toList().map { it.name } }
            assertEquals(listOf("${dir.name}/audio-001.wav", "${dir.name}/session.json"), names)
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
            dir.deleteRecursively()
            copy.delete()
        }
    }

    /**
     * A copy of a take no longer in Takes, deleted while its place was picked, says nothing was saved
     * there. It said nothing, and left the empty file the picker made. That the file goes too has no
     * test: the place here is a file of the test's own, given as a file:// address, and Android
     * deletes only a document its provider gave, so the file stays whatever the app does.
     */
    @Test
    fun aCopyOfATakeNoLongerInTakesIsSaidNotToBeSaved() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val store = ViewModelStore()
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            made = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[BenchViewModel::class.java]
        }
        val vm = made!!
        runBlocking { withTimeout(30_000) { vm.startUp.join() } }
        val gone = File(vm.takesDir, "2026-01-08T00-00-00_DU-copy-gone").apply { deleteRecursively() }
        // The empty file the picker made in the place picked.
        val copy = File(app.cacheDir, "gone-copy.zip").apply {
            delete()
            createNewFile()
        }
        try {
            vm.engine.clearProblem()
            vm.saveCopy(TakeDoc(dir = gone.absolutePath, name = gone.name), Uri.fromFile(copy))
            val until = System.currentTimeMillis() + 10_000
            while (vm.engine.problem.value == null) {
                assertTrue("said", System.currentTimeMillis() < until)
                Thread.sleep(20)
            }
            assertEquals("Nothing was saved there: the take is no longer in Takes.", vm.engine.problem.value)
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
            copy.delete()
        }
    }
}
