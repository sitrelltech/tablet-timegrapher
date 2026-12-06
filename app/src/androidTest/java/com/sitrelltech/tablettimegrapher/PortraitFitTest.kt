// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sitrelltech.tablettimegrapher.core.TestBanner
import com.sitrelltech.tablettimegrapher.core.TestButton
import com.sitrelltech.tablettimegrapher.core.TestChip
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.ui.bench.Banner
import com.sitrelltech.tablettimegrapher.ui.bench.StripToolbar
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The panes' toolbars and the test's step banner in portrait, with Stay in Landscape off: the Fire's
 * 800 dp. The toolbars were rows that did not scroll, and lost their last controls and their "?";
 * the banner's buttons left its title no room (DECISIONS 101).
 */
@RunWith(AndroidJUnit4::class)
class PortraitFitTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun thePaperStripsToolbarKeepsItsHelp() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        var made: BenchViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { made = BenchViewModel(app) }
        val vm = made!!
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(776.dp)) { StripToolbar(vm, AppSettings()) }
            }
        }
        val dot = compose.onNodeWithText("?").fetchSemanticsNode().size.width
        val least = with(compose.density) { 27.dp.toPx() }
        assertTrue("the \"?\" is $dot px wide", dot >= least)
    }

    @Test
    fun theBannersTitleKeepsItsRoom() {
        val title = "Dial Up (DU, 1 of 6, 24.2 h After Full Wind)"
        val banner = TestBanner(
            title = title,
            detail = "Measuring: 0:42 of 1:00",
            progress = 0.4,
            first = TestButton("Next Position", "next", primary = true),
            restart = TestButton("Restart", "redo"),
            chips = listOf("DU", "DD", "CU", "CD", "CL", "CR").mapIndexed { i, c -> TestChip(c, if (i == 0) "now" else "todo") },
        )
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(712.dp)) { Banner(banner) {} }
            }
        }
        val laid = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(title).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laid) }
        assertTrue("the title whole", laid.single().let { !it.isLineEllipsized(0) && !it.multiParagraph.didExceedMaxLines })
    }
}
