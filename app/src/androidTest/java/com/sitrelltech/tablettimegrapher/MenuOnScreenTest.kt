// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import com.sitrelltech.tablettimegrapher.ui.widgets.MenuItem
import com.sitrelltech.tablettimegrapher.ui.widgets.PopupMenu
import com.sitrelltech.tablettimegrapher.ui.widgets.Sheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

/**
 * A pop-up menu opened from a control at the foot of its window (DECISIONS 123). On the Fire
 * (Android 9) the Volume menu, opened low in Settings, ran under the navigation bar, where its
 * last line could hardly be pressed (2026-12-06). Newer Android, as the emulator's 16, moves such
 * a pop-up above the bars itself, which Android 9 does not, so this reads where the menu went, and
 * then where it asked to go, which Android 9 takes as it is.
 */
@RunWith(AndroidJUnit4::class)
class MenuOnScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** What the test reads back: the control's window, the menu's own, and the control in its window. */
    private class Seen {
        var window: View? = null
        var menu: View? = null
        var control: Rect? = null
    }

    @Before
    fun drawnBehindTheBars() {
        // As MainActivity's window is.
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
    }

    /** A control 40 dp high at [at] of what is visible, with a menu of six lines 4 dp under it. */
    @Composable
    private fun ControlWithMenu(seen: Seen, at: Alignment) {
        val under = with(LocalDensity.current) { IntOffset(0, 44.dp.roundToPx()) }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Box(
                Modifier
                    .align(at)
                    .padding(16.dp)
                    .size(200.dp, 40.dp)
                    .onGloballyPositioned { seen.control = it.boundsInWindow() },
            ) {
                PopupMenu(
                    items = (1..6).map { MenuItem(it, "Line $it") },
                    current = 1,
                    onPick = {},
                    onDismiss = {},
                    offset = under,
                    header = {
                        val view = LocalView.current
                        SideEffect { seen.menu = view.rootView }
                    },
                )
            }
        }
    }

    @Composable
    private fun Window(seen: Seen) {
        val view = LocalView.current
        SideEffect { seen.window = view.rootView }
    }

    /** Where the menu went and where it asked to go: wholly above the bars, and above its control. */
    private fun opensAboveItsControl(seen: Seen) {
        compose.waitForIdle()
        val window = seen.window!!
        val menu = seen.menu!!
        val control = seen.control!!
        val bars = ViewCompat.getRootWindowInsets(window)!!
            .getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val foot = window.height - bars.bottom
        val windowAt = IntArray(2).also(window::getLocationOnScreen)
        val menuAt = IntArray(2).also(menu::getLocationOnScreen)
        assertTrue(
            "the menu is at ${menuAt[1]} to ${menuAt[1] + menu.height} on the screen, past the foot ${windowAt[1] + foot}",
            menuAt[1] + menu.height <= windowAt[1] + foot,
        )
        val asked = menu.layoutParams as WindowManager.LayoutParams
        assertTrue(
            "the menu asked for ${asked.y} to ${asked.y + menu.height}: its control's top is at " +
                "${control.top.roundToInt()}, the foot of what is visible at $foot",
            asked.y >= bars.top && asked.y + menu.height <= control.top.roundToInt(),
        )
    }

    @Test
    fun aMenuAtTheFootOfTheBenchOpensAboveItsControl() {
        val seen = Seen()
        compose.setContent {
            Window(seen)
            TimegrapherTheme(dark = false, textScale = 1f) { ControlWithMenu(seen, Alignment.BottomStart) }
        }
        opensAboveItsControl(seen)
    }

    /** Settings is a sheet in a window of its own, as the Volume menu's was. */
    @Test
    fun aMenuAtTheFootOfASheetOpensAboveItsControl() {
        val seen = Seen()
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Sheet("Settings", onDismiss = {}) {
                    Window(seen)
                    ControlWithMenu(seen, Alignment.BottomStart)
                }
            }
        }
        opensAboveItsControl(seen)
    }

    /** With room under its control, a menu opens where it always did. */
    @Test
    fun aMenuWithRoomUnderItsControlOpensUnderIt() {
        val seen = Seen()
        compose.setContent {
            Window(seen)
            TimegrapherTheme(dark = false, textScale = 1f) { ControlWithMenu(seen, Alignment.TopStart) }
        }
        compose.waitForIdle()
        val asked = seen.menu!!.layoutParams as WindowManager.LayoutParams
        val control = seen.control!!
        val under = (44 * compose.activity.resources.displayMetrics.density).roundToInt()
        assertEquals(control.left.roundToInt(), asked.x)
        assertEquals(control.top.roundToInt() + under, asked.y)
    }
}
