// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.CoreInfo
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.shortIn
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import com.sitrelltech.tablettimegrapher.ui.bench.PositionCard
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Position Names (#1994): core's four namings, chosen in Settings, name the positions on the
 * Position card, in the test's words and in the Takes list, while the codes positions are kept and
 * matched by stay.
 */
@RunWith(AndroidJUnit4::class)
class PositionNamesTest {
    @get:Rule
    val compose = createComposeRule()

    private fun await(what: String, ms: Long, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(20)
        }
    }

    /** Core gives all four, each with its example, and every position in each. */
    @Test
    fun coreGivesTheFourNamingsAndEachPositionInThem() {
        val core = CoreInfo.instance
        assertEquals(listOf("crown", "hour-up", "hour-down", "pendant"), core.positionNames.map { it.flag })
        assertEquals("Crown up reads 3H; 1:30 up reads 1H30", core.positionNames[1].example)
        assertEquals("3H", core.shortIn("CU", "hour-up"))
        assertEquals("9D", core.shortIn("CU", "hour-down"))
        assertEquals("PU", core.shortIn("CU", "pendant"))
        assertEquals("CU", core.shortIn("CU", "crown"))
    }

    /** The Position card in Hour Up: its buttons and its title in Witschi's names. */
    @Test
    fun thePositionCardNamesThePositionsAsChosen() {
        val positions = CoreInfo.instance.positions
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(260.dp)) { PositionCard(positions, "CU", {}, names = "hour-up") }
            }
        }
        compose.onNodeWithText("3H").assertExists()
        compose.onNodeWithText("CU").assertDoesNotExist()
        compose.onNodeWithText(positions.first { it.code == "CU" }.shown("hour-up").words).assertExists()
    }

    /**
     * Chosen in Settings, the names reach the test as it starts, and a change as it runs names it so
     * at once: its status and chips.
     */
    @Test
    fun theTestNamesItsPositionsAsChosenFromItsStartAndAtOnceWhenChanged() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        vm.update { AppSettings(input = InputKind.Demo, positionNames = "hour-up") }
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.listen(test = true) }
            await("the test", 30_000) { vm.engine.snapshot.value?.test != null }
            val first = vm.engine.snapshot.value!!.test!!
            assertTrue(first.status, first.status.startsWith("CH, 1 of 6"))
            vm.update { it.copy(positionNames = "crown") }
            await("named again", 30_000) { vm.engine.snapshot.value?.test?.status?.startsWith("DU, 1 of 6") == true }
            assertEquals(Phase.Listening, vm.engine.phase.value)
        } finally {
            vm.engine.close()
            vm.update { AppSettings() }
        }
    }
}
