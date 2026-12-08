// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.core.CoreInfo
import com.sitrelltech.tablettimegrapher.ui.bench.PositionCard
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Position card locked, as while a Positions Test runs or a take opened from Takes is on show:
 * it shows the position, and a press sets none (DECISIONS 179).
 */
@RunWith(AndroidJUnit4::class)
class PositionCardLockTest {
    @get:Rule
    val compose = createComposeRule()

    /** The card in Dial Up, locked or not; what its presses pick. */
    private fun card(locked: Boolean): Pair<MutableList<String>, String> {
        val positions = CoreInfo.instance.positions
        val picked = mutableListOf<String>()
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(260.dp)) { PositionCard(positions, "DU", { picked += it }, locked = locked) }
            }
        }
        return picked to positions.first { it.code == "CU" }.shown("crown").label
    }

    @Test
    fun aLockedCardSetsNoPosition() {
        val (picked, crownUp) = card(locked = true)
        compose.onNodeWithContentDescription(crownUp).assertIsNotEnabled().performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), picked)
    }

    @Test
    fun anUnlockedCardSetsThePositionPressed() {
        val (picked, crownUp) = card(locked = false)
        compose.onNodeWithContentDescription(crownUp).assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(listOf("CU"), picked)
    }
}
