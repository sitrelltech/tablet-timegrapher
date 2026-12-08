// SPDX-License-Identifier: GPL-3.0-or-later
//
// How a caveat's short words are written on a chip (`chipWords`) is Open
// Timegrapher's desktop app's (`crates/timegrapher-app/src/app.rs`,
// `chip_words`, at commit 736b0295b3d8; GPL-3.0-or-later, by Peter Hudson
// and its contributors), in Kotlin since 2026-12-04. NOTICE.md lists what
// was taken.

package com.sitrelltech.tablettimegrapher.ui.widgets

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sitrelltech.tablettimegrapher.ui.theme.Dimens
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Type

/** Text in one of the guide's styles. */
@Composable
fun Txt(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
    softWrap: Boolean = true,
) {
    var s = style
    if (color != Color.Unspecified) s = s.copy(color = color)
    if (align != null) s = s.copy(textAlign = align)
    BasicText(
        text = text,
        style = s,
        modifier = modifier,
        maxLines = maxLines,
        softWrap = softWrap,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A rounded card in the card colour: a reading, a pane, a sheet. */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    padding: Dp = Dimens.cardPadding,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(Dimens.cardRadius))
            .background(LocalPalette.current.card)
            .padding(padding),
        content = content,
    )
}

/** A hairline between areas. */
@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = LocalPalette.current.separator) {
    Box(modifier.height(1.dp).background(color))
}

/**
 * A command: a word button (guide, 8). The default command of a view is
 * blue, one at most; every other is a plain control. A destructive one is
 * a plain button whose words say what is lost: it is never red.
 */
@Composable
fun WordButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: TgIcon? = null,
) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill = when {
        primary -> if (pressed) p.accent.copy(alpha = 0.8f) else p.accent
        pressed -> p.controlActive
        else -> p.control
    }
    val ink = if (primary) p.onAccent else p.text
    Row(
        modifier
            .defaultMinSize(minWidth = 84.dp, minHeight = Dimens.control)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(Dimens.controlRadius))
            .background(fill)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, ink, size = 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        Txt(text, Type.bodyStrong(), color = ink, maxLines = 1)
    }
}

/** An inline action: accent words with no frame, such as a group's last row. */
@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Box(
        modifier
            .defaultMinSize(minHeight = Dimens.touch)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Txt(text, Type.body(), color = p.accent, maxLines = 1)
    }
}

/**
 * An icon to press. A momentary action stays flat; a toggle or the icon of
 * a pane on show is [lit], in [tint] over a wash of it. [name] says what
 * it is, since an icon alone carries no words.
 */
@Composable
fun IconButton(
    icon: TgIcon,
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    lit: Boolean = false,
    tint: Color = LocalPalette.current.accent,
    enabled: Boolean = true,
    size: Dp = 22.dp,
) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .size(Dimens.touch)
            .alpha(if (enabled) 1f else 0.35f)
            .semantics { contentDescription = name }
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(Dimens.controlRadius))
                .background(
                    when {
                        lit -> tint.copy(alpha = if (p.dark) 0.26f else 0.16f)
                        pressed -> p.controlActive
                        else -> Color.Transparent
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, if (lit) p.ink(tint).takeIf { !p.dark } ?: tint else p.textSecondary, size = size)
        }
    }
}

/**
 * A choice of two to five fixed options: a segmented control. The selected
 * part is a lighter, raised grey with the text colour; the others are flat
 * with grey text. A choice never uses the default blue.
 */
@Composable
fun <T> Segmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = Dimens.control,
    equal: Boolean = false,
) {
    val p = LocalPalette.current
    Row(
        modifier
            .height(height)
            .clip(RoundedCornerShape(Dimens.controlRadius + 1.dp))
            .background(p.control)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((value, label) in options) {
            val on = value == selected
            Box(
                Modifier
                    .then(if (equal) Modifier.weight(1f) else Modifier)
                    .height(height - 4.dp)
                    .clip(RoundedCornerShape(Dimens.controlRadius - 1.dp))
                    .background(if (on) p.raised else Color.Transparent)
                    .clickable(
                        remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.RadioButton,
                    ) { if (!on) onSelect(value) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Txt(
                    label,
                    Type.body().copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (on) p.text else p.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A setting that stays on or off: a switch, lit in the accent while on. */
@Composable
fun Switch(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalPalette.current
    val t by animateFloatAsState(if (on) 1f else 0f, label = "switch")
    Box(
        modifier
            .size(width = 56.dp, height = Dimens.touch)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(
                remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.Switch,
            ) { onChange(!on) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 50.dp, height = 30.dp)) {
            val track = Color(
                red = p.controlHover.red + (p.accent.red - p.controlHover.red) * t,
                green = p.controlHover.green + (p.accent.green - p.controlHover.green) * t,
                blue = p.controlHover.blue + (p.accent.blue - p.controlHover.blue) * t,
                alpha = 1f,
            )
            val r = size.height / 2
            drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
            val x = r + (size.width - 2 * r) * t
            drawCircle(Color.Black.copy(alpha = 0.16f), radius = r - 2.dp.toPx(), center = Offset(x, r + 0.5.dp.toPx()))
            drawCircle(Color.White, radius = r - 2.5.dp.toPx(), center = Offset(x, r))
        }
    }
}

/**
 * A fact about a reading in a few words, in a small rounded chip. Pressing
 * it gives the whole sentence: on a desktop a hover does that.
 */
@Composable
fun Chip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, warning: Boolean = false) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (pressed) p.controlActive else p.control)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (warning) {
            // A warning is a triangle in the text colour: it has no colour of its own.
            Icon(Icons.warning, p.text, size = 13.dp)
            if (text.isNotEmpty()) Spacer(Modifier.width(4.dp))
        }
        if (text.isNotEmpty()) Txt(text, Type.small(), maxLines = 1)
    }
}

/** The small round "?" that explains the thing it sits on. */
@Composable
fun HelpDot(onClick: () -> Unit, modifier: Modifier = Modifier, open: Boolean = false) {
    val p = LocalPalette.current
    Box(
        modifier
            .size(32.dp)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(20.dp).clip(CircleShape).background(if (open) p.accent else p.controlHover),
            contentAlignment = Alignment.Center,
        ) {
            Txt(
                "?",
                Type.small().copy(fontWeight = FontWeight.SemiBold),
                color = if (open) p.onAccent else p.textSecondary,
            )
        }
    }
}

/**
 * A value picked from a menu: one field with its ▾ inside. [label], when
 * given, stands in grey before the value, as "Lift 52°" does.
 */
@Composable
fun MenuField(
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    height: Dp = Dimens.control,
) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(Dimens.controlRadius))
            .background(if (pressed) p.controlActive else p.control)
            .clickable(source, indication = null, enabled = enabled, role = Role.DropdownList, onClick = onClick)
            .padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) {
            Txt(label, Type.body(), color = p.textSecondary, maxLines = 1)
            Spacer(Modifier.width(6.dp))
        }
        // The value takes the room there is, so the ▾ sits at the field's right end.
        Txt(value, Type.body(), maxLines = 1, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(2.dp))
        Icon(Icons.dropDown, p.text, size = 20.dp)
    }
}

/** A row laid out left to right with the guide's 8 between its items. */
@Composable
fun ToolRow(
    modifier: Modifier = Modifier,
    spacing: Dp = Dimens.gap8,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The 1 pt separator between groups in a toolbar. */
@Composable
fun ToolSeparator() {
    Box(Modifier.padding(horizontal = 4.dp).size(width = 1.dp, height = 24.dp).background(LocalPalette.current.separator))
}

/**
 * A caveat's short words as a chip writes them, in Title Case (guide, 5):
 * every word capitalised but units and the small words inside a phrase.
 * Open Timegrapher's `chip_words` (`crates/timegrapher-app/src/app.rs` at
 * commit 736b0295b3d8, GPL-3.0-or-later), in Kotlin since 2026-12-04.
 */
fun chipWords(short: String): String = short.split(' ').mapIndexed { n, w ->
    val keep = w in setOf("s", "bph", "ms", "is") ||
        (n > 0 && w in setOf("of", "by", "the")) ||
        w.firstOrNull()?.isLetter() != true
    if (keep) w else w.replaceFirstChar { it.uppercase() }
}.joinToString(" ")
