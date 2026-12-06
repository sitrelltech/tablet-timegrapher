// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.core.LaneDoc
import com.sitrelltech.tablettimegrapher.core.PositionLineDoc
import com.sitrelltech.tablettimegrapher.core.PositionRowDoc
import com.sitrelltech.tablettimegrapher.core.PositionsDoc
import com.sitrelltech.tablettimegrapher.ui.bench.TableAndLines
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A Positions Test's table and its three lines, at the widths the pane has. The lines had what the
 * table left beside it, and a note was laid out as one line in the table's scroll, so it widened
 * the table: in portrait, or beside a long note, each line had a dp or two and drew mirrored
 * (DECISIONS 96).
 */
@RunWith(AndroidJUnit4::class)
class PositionsFitTest {
    @get:Rule
    val compose = createComposeRule()

    private val codes = listOf("DU" to "Dial Up", "DD" to "Dial Down", "CU" to "Crown Up", "CD" to "Crown Down", "CL" to "Crown Left", "CR" to "Crown Right")

    private fun doc(note: String? = null) = PositionsDoc(
        kind = "test",
        heading = "Positions Test",
        read = 6,
        hasDuration = true,
        rows = codes.map { (code, label) ->
            PositionRowDoc(
                code = code, label = label, state = "read", duration = "1:00",
                rate = "+4.2 ± 0.3 s/d", fromAverage = "+0.8", amplitude = "272 ± 2°", beatError = "0.42 ± 0.05 ms",
            )
        },
        notes = listOfNotNull(note),
        lines = listOf("rate" to "Rate", "amplitude" to "Amplitude", "beat_error" to "Beat Error").map { (series, title) ->
            PositionLineDoc(
                series = series, title = title,
                lanes = codes.map { (code, _) -> LaneDoc(position = code, value = 1.0) },
                axis = listOf(0.0, 2.0, 0.5),
            )
        },
    )

    private fun linesAt(width: Dp, doc: PositionsDoc): List<Float> {
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(width)) { TableAndLines(doc) }
            }
        }
        return listOf("Rate", "Amplitude", "Beat Error").map { compose.onNodeWithContentDescription(it).fetchSemanticsNode().size.width.toFloat() }
    }

    private fun assertRoomy(widths: List<Float>) {
        val least = with(compose.density) { 120.dp.toPx() }
        assertTrue("each line at least 120 dp: $widths px", widths.all { it >= least })
    }

    /** In portrait, with Stay in Landscape off: the pane is about 744 dp. */
    @Test
    fun inPortraitTheLinesHaveRoom() = assertRoomy(linesAt(744.dp, doc()))

    /** In landscape on the Fire, beside a note as long as core's beat error note can be. */
    @Test
    fun besideALongNoteTheLinesHaveRoom() = assertRoomy(
        linesAt(
            1240.dp,
            doc(
                "Beat error is read from the unlock in some positions and from the drop in others, so its " +
                    "figures are not all of one kind: set them against each other with care, position by position.",
            ),
        ),
    )
}
