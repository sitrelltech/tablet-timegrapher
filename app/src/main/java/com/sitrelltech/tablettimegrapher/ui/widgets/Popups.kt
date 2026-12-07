// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.widgets

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.sitrelltech.tablettimegrapher.ui.theme.Dimens
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Type

/** One line of a pop-up menu. [current] carries the ✓; [caption] is a second, grey line. */
data class MenuItem<T>(
    val value: T,
    val label: String,
    val caption: String? = null,
    val enabled: Boolean = true,
    /** A hairline above this item: the start of a new group. */
    val separated: Boolean = false,
)

/** The surface every pop-up sits on: the card colour, rounded, with a shadow. */
@Composable
private fun PopupSurface(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Unenlarged {
    // A pop-up from an enlarged card is at the bench's own size: it is read close to.
    val p = LocalPalette.current
    Column(
        modifier
            .shadow(16.dp, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .background(p.card)
            .background(if (p.dark) p.control.copy(alpha = 0.35f) else p.card),
        content = content,
    )
}

/** How far a pop-up keeps from the system bars and the edges of its window. */
private val PopupMargin = 8.dp

/**
 * Where a pop-up goes, in its window's pixels. First where [alignment] and [offset] put it against
 * the [anchor] that opened it, as Compose's own pop-up does. Where that runs past the foot of
 * [visible], the part of the window it can be seen and pressed in, it goes as far above the anchor
 * as it was below; where that runs past the top too, its foot meets the foot of [visible]. It keeps
 * inside the sides. Android 9 moves a pop-up that runs past the screen only as far as the screen's
 * edge, under the navigation bar of a window drawn behind it, as this app's are (DECISIONS 123).
 */
internal fun placePopup(
    anchor: IntRect,
    alignment: Alignment,
    offset: IntOffset,
    layoutDirection: LayoutDirection,
    size: IntSize,
    visible: IntRect,
): IntOffset {
    val inAnchor = alignment.align(IntSize.Zero, anchor.size, layoutDirection)
    val inPopup = alignment.align(IntSize.Zero, size, layoutDirection)
    val x = anchor.left + inAnchor.x - inPopup.x + if (layoutDirection == LayoutDirection.Ltr) offset.x else -offset.x
    val y = anchor.top + inAnchor.y - inPopup.y + offset.y
    val above = anchor.top + anchor.bottom - y - size.height
    val placed = when {
        y + size.height <= visible.bottom -> y
        above >= visible.top && above + size.height <= visible.bottom -> above
        else -> visible.bottom - size.height
    }
    return IntOffset(
        x.coerceAtMost(visible.right - size.width).coerceAtLeast(visible.left),
        placed.coerceAtLeast(visible.top),
    )
}

/**
 * [placePopup] against what of [view]'s window is not under the system bars, a cutout or the
 * keyboard. The insets are read as the pop-up is placed, so it moves when they change; the margin
 * is in the window's own dp, not an enlarged card's.
 */
private class KeptInside(
    private val alignment: Alignment,
    private val offset: IntOffset,
    private val view: View,
    private val safe: WindowInsets,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val window = view.rootView
        val density = Density(view.context)
        val margin = with(density) { PopupMargin.roundToPx() }
        val visible = IntRect(
            safe.getLeft(density, layoutDirection) + margin,
            safe.getTop(density) + margin,
            window.width - safe.getRight(density, layoutDirection) - margin,
            window.height - safe.getBottom(density) - margin,
        )
        return placePopup(anchorBounds, alignment, offset, layoutDirection, popupContentSize, visible)
    }
}

/** Compose's placing by [alignment] and [offset], kept where the pop-up can be seen and pressed. */
@Composable
private fun keptInside(alignment: Alignment, offset: IntOffset): PopupPositionProvider {
    val view = LocalView.current
    val safe = WindowInsets.safeDrawing
    return remember(alignment, offset, view, safe) { KeptInside(alignment, offset, view, safe) }
}

/**
 * A pop-up menu under the control that opened it, or above it where
 * there is no room under it. It marks the current item with a ✓ and
 * closes on a pick or a press outside it.
 */
@Composable
fun <T> PopupMenu(
    items: List<MenuItem<T>>,
    current: T?,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    offset: IntOffset = IntOffset(0, 0),
    alignment: Alignment = Alignment.TopStart,
    minWidth: Dp = 180.dp,
    header: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Popup(
        popupPositionProvider = keptInside(alignment, offset),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        // As wide as its widest line, never wider: a row fills the menu, not the window.
        PopupSurface(Modifier.widthIn(min = minWidth, max = 420.dp).width(IntrinsicSize.Max)) {
            header?.invoke(this)
            Column(
                Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
            ) {
                for (item in items) {
                    if (item.separated) Hairline(Modifier.fillMaxWidth().padding(vertical = 6.dp))
                    MenuRow(item, item.value == current) {
                        onPick(item.value)
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> MenuRow(item: MenuItem<T>, current: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (pressed) p.accent else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(source, indication = null, enabled = item.enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp)) {
            if (current) Icon(Icons.check, if (pressed) p.onAccent else p.text, size = 16.dp)
        }
        Column(Modifier.weight(1f)) {
            Txt(
                item.label,
                Type.body(),
                color = when {
                    pressed -> p.onAccent
                    item.enabled -> p.text
                    else -> p.textTertiary
                },
                maxLines = 1,
            )
            if (item.caption != null) {
                Txt(item.caption, Type.small(), color = if (pressed) p.onAccent else p.textSecondary, maxLines = 2)
            }
        }
    }
}

/**
 * A title and a few sentences beside the thing they explain: what a hover
 * shows on the desktop, opened here by a press and closed by one outside.
 */
@Composable
fun Popover(
    title: String,
    lines: List<String>,
    onDismiss: () -> Unit,
    offset: IntOffset = IntOffset(0, 0),
    alignment: Alignment = Alignment.TopStart,
) {
    Popup(
        popupPositionProvider = keptInside(alignment, offset),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        PopupSurface(Modifier.widthIn(max = 380.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (title.isNotEmpty()) Txt(title, Type.bodyStrong())
                for (line in lines) {
                    if (line.isNotBlank()) Txt(line, Type.secondary(), color = LocalPalette.current.text)
                }
            }
        }
    }
}

/**
 * What a "?" opens: the first line answers "what is this?", a line that
 * starts `## ` heads a group and `- ` is a bullet, its words hanging from
 * its mark, as Open Timegrapher's own help is laid out.
 */
@Composable
fun HelpPopover(
    title: String,
    lines: List<String>,
    onDismiss: () -> Unit,
    offset: IntOffset = IntOffset(0, 0),
    alignment: Alignment = Alignment.TopStart,
) {
    val p = LocalPalette.current
    Popup(
        popupPositionProvider = keptInside(alignment, offset),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        PopupSurface(Modifier.widthIn(max = 400.dp)) {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Txt(title, Type.bodyStrong())
                for (line in lines) {
                    when {
                        line.startsWith("## ") -> Txt(
                            line.removePrefix("## "),
                            Type.secondary().copy(fontWeight = FontWeight.SemiBold),
                            color = p.text,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        line.startsWith("- ") -> Row {
                            Txt("\u2022", Type.secondary(), color = p.textTertiary, modifier = Modifier.width(12.dp))
                            Txt(line.removePrefix("- "), Type.secondary(), color = p.text)
                        }
                        else -> Txt(line, Type.secondary(), color = p.text)
                    }
                }
            }
        }
    }
}

/**
 * A sheet over the window, which it dims: Settings, or a question. Its
 * title is at the top left and its buttons at the top right, the default
 * one rightmost, as the desktop's Settings sheet has Done.
 */
@Composable
fun Sheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 880.dp,
    buttons: @Composable () -> Unit = { WordButton("Done", onDismiss, primary = true) },
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(p.backdrop)
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .safeDrawingPadding()
                .imePadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier
                    .widthIn(max = maxWidth)
                    .shadow(24.dp, RoundedCornerShape(Dimens.cardRadius))
                    .clip(RoundedCornerShape(Dimens.cardRadius))
                    .background(p.card)
                    // A press on the sheet itself is not a press outside it.
                    .clickable(remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Txt(title, Type.heading(), modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
                }
                Hairline(Modifier.fillMaxWidth())
                content()
            }
        }
    }
}

/**
 * A typed field: a number or a name. Done on the keyboard keeps what was
 * typed.
 */
@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    number: Boolean = false,
    onDone: () -> Unit = {},
    leading: TgIcon? = null,
    onClear: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    Row(
        modifier
            .height(Dimens.control)
            .clip(RoundedCornerShape(Dimens.controlRadius))
            .background(p.control)
            .padding(start = 12.dp, end = if (onClear != null) 0.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Icon(leading, p.textSecondary, size = 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Txt(placeholder, Type.body(), color = p.textTertiary, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = Type.body(),
                cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (onClear != null && value.isNotEmpty()) {
            IconButton(Icons.clear, "Clear", onClear, size = 18.dp)
        }
    }
}

/** A titled group of settings: a small grey title over a rounded panel of rows (guide, 10). */
@Composable
fun SettingsGroup(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(modifier.widthIn(max = Dimens.groupWidth)) {
        Txt(title, Type.small(), modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(p.group)
                .padding(horizontal = 12.dp),
            content = content,
        )
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * A settings row: its name at the left with a one-line caption under it,
 * and its control at the right of the same row. [first] rows draw no
 * hairline above them.
 */
@Composable
fun SettingsRow(
    label: String,
    caption: String? = null,
    first: Boolean = false,
    control: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    Column {
        if (!first) Hairline(Modifier.fillMaxWidth(), color = if (p.dark) p.card else p.separator)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Txt(label, Type.body().copy(fontWeight = FontWeight.Normal))
                if (!caption.isNullOrEmpty()) Txt(caption, Type.small())
            }
            control()
        }
    }
}

/** A settings row whose control sits on its own line under the name: for a control whose words vary in length. */
@Composable
fun SettingsRowUnder(
    label: String,
    caption: String? = null,
    first: Boolean = false,
    control: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    Column {
        if (!first) Hairline(Modifier.fillMaxWidth(), color = if (p.dark) p.card else p.separator)
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Txt(label, Type.body())
            if (!caption.isNullOrEmpty()) Txt(caption, Type.small())
            control()
        }
    }
}
