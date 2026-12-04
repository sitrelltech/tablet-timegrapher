// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the licences ask to go with every copy is in the copy: the texts
 * About opens, and the commit the copy was built from.
 */
@RunWith(AndroidJUnit4::class)
class NoticesTest {
    private fun carried(name: String): String =
        InstrumentationRegistry.getInstrumentation().targetContext.assets
            .open("licenses/$name").bufferedReader().use { it.readText() }

    @Test
    fun theLicencesAboutOpensAreInTheApp() {
        val gpl = carried("GPL-3.0.txt")
        assertTrue(gpl.contains("GNU GENERAL PUBLIC LICENSE") && gpl.contains("Version 3, 29 June 2007"))
        assertTrue("to its end", gpl.contains("END OF TERMS AND CONDITIONS"))
        assertTrue(carried("Inter-OFL.txt").contains("SIL OPEN FONT LICENSE Version 1.1"))
    }

    @Test
    fun theLibrariesBuiltInAreListedWithTheirLicences() {
        val notices = carried("THIRD-PARTY.txt")
        // One of each kind, and the words of the licences they come under.
        for (named in listOf("timegrapher-core", "serde_json", "rustfft", "androidx.compose.ui:ui", "kotlin-stdlib")) {
            assertTrue("$named is listed", notices.contains(named))
        }
        assertTrue(notices.contains("Apache License") && notices.contains("Version 2.0, January 2004"))
        assertTrue(notices.contains("Permission is hereby granted, free of charge"))
        assertTrue("it says what it was written from", Regex("Cargo\\.lock [0-9a-f]{64}").containsMatchIn(notices))
    }

    @Test
    fun theCopySaysWhichCommitItWasBuiltFrom() {
        val commit = BuildConfig.GIT_COMMIT
        assertEquals("a short hash: $commit", 12, commit.length)
        assertTrue(commit.all { it in "0123456789abcdef" })
    }
}
