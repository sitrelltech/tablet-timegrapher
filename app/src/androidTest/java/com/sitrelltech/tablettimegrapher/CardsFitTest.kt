// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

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
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.PositionDoc
import com.sitrelltech.tablettimegrapher.core.RateCard
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.Cards
import com.sitrelltech.tablettimegrapher.core.CoreInfo
import com.sitrelltech.tablettimegrapher.core.Lift
import com.sitrelltech.tablettimegrapher.settings.Lower
import com.sitrelltech.tablettimegrapher.ui.bench.ListenCard
import com.sitrelltech.tablettimegrapher.ui.bench.RateCard
import com.sitrelltech.tablettimegrapher.ui.bench.ReadingsCard
import com.sitrelltech.tablettimegrapher.ui.bench.SoundPane
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import com.sitrelltech.tablettimegrapher.ui.widgets.Chip
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The readings cards at the widths the bench gives them on the Fire, 1280 dp wide, in either row of
 * six: the Listen card 204 dp, a reading's about 146 dp (DECISIONS 86).
 */
@RunWith(AndroidJUnit4::class)
class CardsFitTest {
    @get:Rule
    val compose = createComposeRule()

    /** Whether the text that holds [words] is drawn whole: neither ellipsized nor clipped at its edge. */
    private fun whole(words: String): Boolean {
        val laid = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(words, substring = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laid) }
        val l = laid.single()
        return !l.isLineEllipsized(0) && !l.multiParagraph.didExceedMaxLines && l.getLineRight(0) <= l.size.width + 0.5f
    }

    /** A take of an hour or more: its time was cut to "1:02…", and an opened take's length with it. */
    @Test
    fun theListenCardSaysALongTakesTimeAndStateWhole() {
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(204.dp)) {
                    ListenCard(
                        phase = Phase.Listening, elapsed = "1:02:03", state = "Opening, of 2:26:16",
                        averageText = "20 s", onToggle = {}, onAverage = {},
                    )
                }
            }
        }
        assertTrue("the time", whole("1:02:03"))
        assertTrue("the state", whole("Opening, of 2:26:16"))
    }

    /**
     * The Scope's toolbar at the Larger text size, in the 1,256 dp card of the Fire's 1,280 dp: its
     * note was measured before the "?", wrapped, and left the "?" no room (DECISIONS 95).
     */
    @Test
    fun theScopesToolbarLeavesTheHelpItsRoomAtTheLargerText() {
        val choices = CoreInfo.instance.scope
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1.3f) {
                Box(Modifier.requiredWidth(1256.dp)) {
                    SoundPane(Lower.Scope, {}, profiles = null, scope = null, snapshot = null, choices = choices)
                }
            }
        }
        val dot = compose.onNodeWithText("?").fetchSemanticsNode().size.width
        val least = with(compose.density) { 27.dp.toPx() }
        assertTrue("the \"?\" is $dot px wide", dot >= least)
    }

    /**
     * A rate of three figures with a spread of ten or more, in a reading's card on the one row: its
     * "± 12.5 s/d" was laid out first, and the figure lost its last characters, with no ellipsis
     * (DECISIONS 97).
     */
    @Test
    fun aLongRateIsShownWholeBesideItsSpread() {
        val snapshot = Snapshot(
            state = "stopped",
            position = PositionDoc(code = "DU"),
            cards = Cards(rate = RateCard(figure = "+123.4", pm = "12.5", unit = "s/d"), lift = Lift(deg = 52.0)),
        )
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(178.dp)) { RateCard(snapshot) }
            }
        }
        assertTrue("the figure", whole("+123.4"))
    }

    /** A long chip in a reading's title took the room first, and its "?" shrank to nothing. */
    @Test
    fun aLongChipLeavesTheHelpItsRoom() {
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(146.dp)) {
                    ReadingsCard(
                        title = "Beat Error",
                        help = listOf("What the beat error is."),
                        trailing = { Chip("Beat Error from the Drop", {}) },
                        figure = {},
                        controls = {},
                    )
                }
            }
        }
        val dot = compose.onNodeWithText("?").fetchSemanticsNode().size.width
        val least = with(compose.density) { 27.dp.toPx() }
        assertTrue("the \"?\" is $dot px wide", dot >= least)
    }
}
