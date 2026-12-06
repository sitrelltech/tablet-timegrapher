// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.concurrent.thread

/** The settings store, changed from two threads at once (DECISIONS 63). */
@RunWith(AndroidJUnit4::class)
class SettingsStoreTest {
    /** Each change reads the settings as the one before left them: none is lost. One was, now and then. */
    @Test
    fun changesFromTwoThreadsAreAllKept() {
        val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        store.update { AppSettings(testMeasureS = 0.0, stripSpanS = 0.0) }
        val a = thread { repeat(2_000) { store.update { s -> s.copy(testMeasureS = (s.testMeasureS ?: 0.0) + 1) } } }
        val b = thread { repeat(2_000) { store.update { s -> s.copy(stripSpanS = (s.stripSpanS ?: 0.0) + 1) } } }
        a.join()
        b.join()
        val kept = store.settings.value
        store.update { AppSettings() }
        assertEquals(2_000.0, kept.testMeasureS ?: 0.0, 0.0)
        assertEquals(2_000.0, kept.stripSpanS ?: 0.0, 0.0)
    }
}
