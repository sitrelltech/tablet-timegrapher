// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.widgets

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Where a pop-up goes against the control that opened it (DECISIONS 123), in the pixels of the
 * Fire's 1920 x 1200 window: what is visible of it lies below the status bar and above the
 * navigation bar (36 and 72 px), less the 8 dp margin (12 px).
 */
class PopupPlacingTest {
    private val visible = IntRect(12, 48, 1908, 1116)
    private val ltr = LayoutDirection.Ltr
    private val menu = IntSize(300, 400)

    /** A control's 40 dp and 4 dp more, as the menus of Settings are put under theirs. */
    private val under = IntOffset(0, 66)

    @Test
    fun aMenuWithRoomUnderItsControlOpensUnderIt() {
        val control = IntRect(100, 300, 400, 360)
        assertEquals(IntOffset(100, 366), placePopup(control, Alignment.TopStart, under, ltr, menu, visible))
    }

    /** Opened low, it ran past the foot, under the navigation bar: now it opens as far above. */
    @Test
    fun aMenuWithNoRoomUnderItsControlOpensAsFarAboveIt() {
        val control = IntRect(100, 900, 400, 960)
        // Under, it would end at 1366. Above, it ends 6 px over the control, as it began 6 px under.
        assertEquals(IntOffset(100, 494), placePopup(control, Alignment.TopStart, under, ltr, menu, visible))
    }

    @Test
    fun aMenuWithRoomOnNeitherSideEndsAtTheFootOfWhatIsVisible() {
        val tall = IntSize(300, 900)
        val control = IntRect(100, 500, 400, 560)
        assertEquals(IntOffset(100, 216), placePopup(control, Alignment.TopStart, under, ltr, tall, visible))
        // Taller than what is visible, its top is what is kept.
        assertEquals(48, placePopup(control, Alignment.TopStart, under, ltr, IntSize(300, 1300), visible).y)
    }

    @Test
    fun aPopUpKeepsInsideTheSides() {
        // From a control at the right edge, a menu as wide as three of it.
        val right = IntRect(1800, 300, 1900, 360)
        assertEquals(IntOffset(1608, 366), placePopup(right, Alignment.TopStart, under, ltr, menu, visible))
        // A "?" at the left edge, its words hung from their top right corner.
        val left = IntRect(0, 300, 40, 340)
        assertEquals(IntOffset(12, 366), placePopup(left, Alignment.TopEnd, under, ltr, menu, visible))
    }
}
