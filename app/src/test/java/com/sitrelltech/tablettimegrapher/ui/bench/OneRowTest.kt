// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bench's cards go in one row only where they fit at the text size they are drawn at: the app's
 * Text Size times Android's own font size. The row went by the app's alone, so at the Fire's Large
 * or Largest font size a rate lost its decimal, or its last figure (DECISIONS 97).
 */
class OneRowTest {
    @Test
    fun oneRowGoesByTheTextSizeDrawnAt() {
        assertTrue(oneRow(1280.dp, textScale = 1f, fontScale = 1f))
        assertFalse("the app's Larger", oneRow(1280.dp, textScale = 1.3f, fontScale = 1f))
        assertFalse("Android's large font", oneRow(1280.dp, textScale = 1f, fontScale = 1.15f))
        assertTrue("both at their standard on a wider tablet", oneRow(1600.dp, textScale = 1f, fontScale = 1.3f))
    }
}
