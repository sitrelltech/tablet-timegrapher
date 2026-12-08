// SPDX-License-Identifier: GPL-3.0-or-later
//
// The six strengths the strip's track shows a position with, solid and
// fading (`track`), are Open Timegrapher's desktop app's
// (`crates/timegrapher-app/src/theme.rs`, at commit 736b0295b3d8;
// GPL-3.0-or-later, by Peter Hudson and its contributors), typed in here on
// 2026-12-04. The sizes, spacing and type styles follow that project's
// design guide (`docs/developer/design/design-guide.md`, at the same
// commit), a few made larger for a bench's distance. NOTICE.md lists what
// was taken.

package com.sitrelltech.tablettimegrapher.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sitrelltech.tablettimegrapher.R
import com.sitrelltech.tablettimegrapher.core.CoreInfo
import com.sitrelltech.tablettimegrapher.core.PaletteDoc

/**
 * The look of the app, after Open Timegrapher's design guide.
 *
 * Colour carries meaning and nothing else: each reading has its colour
 * everywhere (rate magenta, amplitude violet, beat error amber, Tick blue,
 * Tock deep orange) and the position is teal. Red is a failure's icon,
 * green the Listening dot, and one accent marks what can be pressed or is
 * selected. The rest is greys.
 *
 * The colours themselves are not kept here: they are read from core's
 * palette, the one source the desktop app and its charts share.
 */
@Immutable
data class Palette(
    val dark: Boolean,
    /** Behind everything: the window, the top row, the gaps between cards. */
    val window: Color,
    /** Cards: the readings, the panes, the groups of settings. */
    val card: Color,
    /** Buttons, fields and the track of a segmented control. */
    val control: Color,
    val controlHover: Color,
    val controlActive: Color,
    /** The selected segment of a segmented control. */
    val raised: Color,
    /** Hairlines between areas. */
    val separator: Color,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val tick: Color,
    val tock: Color,
    /** The watch's position: the strip's track and the position buttons. */
    val positions: Color,
    /** A failure's icon, never text. */
    val bad: Color,
    /** The dot beside "Listening". */
    val live: Color,
    val rate: Color,
    val amplitude: Color,
    val beatError: Color,
    val callout: Color,
    /** The grid and the axes of a plot: the text colour at these opacities. */
    val gridOpacity: Float,
    val axisOpacity: Float,
    /**
     * How strongly the strip's track shows the position, as fractions of
     * [positions]: solid while the watch settles, then fading from the
     * second to the third. Stronger in light mode (design guide, 7). The
     * six values are the desktop app's (`crates/timegrapher-app/src/theme.rs`
     * at Open Timegrapher's commit 736b0295b3d8), typed in on 2026-12-04.
     */
    val track: List<Float>,
    /** What a sheet dims the window behind it with. */
    val backdrop: Color,
) {
    val grid: Color get() = text.copy(alpha = gridOpacity)
    val axis: Color get() = text.copy(alpha = axisOpacity)

    /**
     * The colour to write words in for something drawn in [c]: [c] itself,
     * except where it is too faint for small text (beat error's amber and
     * the position's teal in light mode), which take the text colour.
     */
    fun ink(c: Color): Color = if (!dark && (c == beatError || c == positions)) text else c

    /** A settings group's panel: a step off the surface it sits on. */
    val group: Color
        get() = if (dark) lerp(card, control, 0.5f) else window
}

private fun lerp(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f,
)

/** `#rrggbb`, as core writes a colour. */
private fun hex(text: String): Color {
    val v = text.removePrefix("#").toLong(16)
    return Color(0xFF000000 or v)
}

private fun PaletteDoc.toPalette(dark: Boolean, backdropAlpha: Int) = Palette(
    dark = dark,
    window = hex(window),
    card = hex(card),
    control = hex(control),
    controlHover = hex(controlHover),
    controlActive = hex(controlActive),
    raised = hex(raised),
    separator = hex(separator),
    text = hex(text),
    textSecondary = hex(textSecondary),
    textTertiary = hex(textTertiary),
    accent = hex(accent),
    onAccent = hex(onAccent),
    tick = hex(tick),
    tock = hex(tock),
    positions = hex(positions),
    bad = hex(bad),
    live = hex(live),
    rate = hex(rate),
    amplitude = hex(amplitude),
    beatError = hex(beatError),
    callout = hex(callout),
    gridOpacity = gridOpacity,
    axisOpacity = axisOpacity,
    track = if (dark) listOf(0.62f, 0.48f, 0.24f) else listOf(0.80f, 0.62f, 0.36f),
    backdrop = Color.Black.copy(alpha = backdropAlpha / 255f),
)

/** Core's palette for [dark] or light. */
fun paletteOf(info: CoreInfo, dark: Boolean): Palette {
    val p = info.palette
    return (if (dark) p.dark else p.light).toPalette(dark, p.sheetBackdropAlpha)
}

val LocalPalette = staticCompositionLocalOf<Palette> { error("no palette: wrap the screen in TimegrapherTheme") }

/** How much larger than the design guide's sizes the text is drawn: the Text Size setting. */
val LocalTextScale = staticCompositionLocalOf { 1f }

/** Inter, in the cut-down copies Open Timegrapher ships: tabular figures, a true minus. */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

/** Inter Display, for the large readings. */
val InterDisplay = FontFamily(Font(R.font.inter_display_semibold, FontWeight.SemiBold))

/** Sizes and spacing: the guide's scale, with controls grown for a finger. */
object Dimens {
    /** The guide's spacing scale: 4, 8, 12, 16, 24, and no other gaps. */
    val gap4: Dp = 4.dp
    val gap8: Dp = 8.dp
    val gap12: Dp = 12.dp
    val gap16: Dp = 16.dp
    val gap24: Dp = 24.dp

    val cardRadius: Dp = 10.dp
    val cardPadding: Dp = 16.dp

    /** A control is 28 pt on the desktop; here it is tall enough to press. */
    val control: Dp = 40.dp
    val controlRadius: Dp = 8.dp

    /** The least a touch target measures, either way. */
    val touch: Dp = 48.dp

    val topRow: Dp = 56.dp
    val statusBar: Dp = 32.dp

    /** A settings group is no wider than this (guide, 10). */
    val groupWidth: Dp = 560.dp
}

/** The guide's type styles (section 5), scaled by the Text Size setting. */
object Type {
    @Composable
    @ReadOnlyComposable
    private fun scaled(size: Float): TextUnit = (size * LocalTextScale.current).sp

    /** Sheet and window titles. */
    @Composable
    @ReadOnlyComposable
    fun heading(): TextStyle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = scaled(17f),
        color = LocalPalette.current.text,
    )

    /** Card titles, pane tabs, section titles. */
    @Composable
    @ReadOnlyComposable
    fun caption(): TextStyle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = scaled(13f),
        color = LocalPalette.current.textSecondary,
    )

    /** The big readings: a little larger than the desktop's 32, for a bench's distance. */
    @Composable
    @ReadOnlyComposable
    fun figure(size: Float = 38f): TextStyle = TextStyle(
        fontFamily = InterDisplay,
        fontWeight = FontWeight.SemiBold,
        fontSize = scaled(size),
        color = LocalPalette.current.text,
    )

    /** Labels, menu items, button text. */
    @Composable
    @ReadOnlyComposable
    fun body(): TextStyle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = scaled(14f),
        color = LocalPalette.current.text,
    )

    @Composable
    @ReadOnlyComposable
    fun bodyStrong(): TextStyle = body().copy(fontWeight = FontWeight.SemiBold)

    /** One-line captions under a setting. */
    @Composable
    @ReadOnlyComposable
    fun secondary(): TextStyle = body().copy(
        fontSize = scaled(13f),
        color = LocalPalette.current.textSecondary,
    )

    /** ± and units beside a card's figure, on its baseline. */
    @Composable
    @ReadOnlyComposable
    fun unit(): TextStyle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = scaled(16f),
        color = LocalPalette.current.textSecondary,
    )

    /** Chips, plot keys, axis labels, the status bar. */
    @Composable
    @ReadOnlyComposable
    fun small(): TextStyle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = scaled(12f),
        color = LocalPalette.current.textSecondary,
    )
}

@Composable
fun TimegrapherTheme(dark: Boolean, textScale: Float, content: @Composable () -> Unit) {
    val palette = remember(dark) { paletteOf(CoreInfo.instance, dark) }
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalTextScale provides textScale,
        content = content,
    )
}
