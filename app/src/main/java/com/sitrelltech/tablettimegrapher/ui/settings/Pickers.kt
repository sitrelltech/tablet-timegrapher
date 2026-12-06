// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.sitrelltech.tablettimegrapher.core.CalibreRow
import com.sitrelltech.tablettimegrapher.core.Checked
import com.sitrelltech.tablettimegrapher.core.calibreSearch
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import com.sitrelltech.tablettimegrapher.ui.widgets.Field
import com.sitrelltech.tablettimegrapher.ui.widgets.Hairline
import com.sitrelltech.tablettimegrapher.ui.widgets.Icon
import com.sitrelltech.tablettimegrapher.ui.widgets.Icons
import com.sitrelltech.tablettimegrapher.ui.widgets.Sheet
import com.sitrelltech.tablettimegrapher.ui.widgets.Txt
import com.sitrelltech.tablettimegrapher.ui.widgets.WordButton
import java.text.NumberFormat
import java.util.Locale

/**
 * How many rows the calibre picker asks for: with nothing typed, every common calibre, which the
 * list says it holds (it asked for 80 of the 86, DECISIONS 62); a search, the 80 that match best.
 */
internal fun calibreRowsAsked(query: String): Int = if (query.isBlank()) Int.MAX_VALUE else 80

/**
 * The calibre picker: a search field over the list it filters, as the
 * desktop's is. The table and the search are core's; with nothing typed it
 * lists the common, modern calibres. Picking one sets the beat rate and
 * the lift angle from its row.
 */
@Composable
fun CalibreMenu(
    current: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    offset: IntOffset = IntOffset(0, 0),
) {
    val p = LocalPalette.current
    var query by remember { mutableStateOf("") }
    val hits = remember(query) { calibreSearch(query, calibreRowsAsked(query)) }
    val count = remember { NumberFormat.getIntegerInstance(Locale.US) }
    Popup(offset = offset, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(
            Modifier
                .width(380.dp)
                .shadow(16.dp, RoundedCornerShape(10.dp))
                .clip(RoundedCornerShape(10.dp))
                .background(p.card)
                .background(if (p.dark) p.control.copy(alpha = 0.35f) else p.card)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Field(
                value = query,
                onChange = { query = it },
                placeholder = "Search ${count.format(hits.table)} Calibres",
                leading = Icons.search,
                onClear = { query = "" },
                modifier = Modifier.fillMaxWidth(),
            )
            // Says what the list is, and how much a search has hidden.
            Txt(
                if (query.isBlank()) "${hits.total} Common Calibres" else "${count.format(hits.total)} of ${count.format(hits.table)} Calibres",
                Type.small(),
                modifier = Modifier.padding(start = 6.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                item {
                    CalibreLine("Not Set", "The beat rate is heard; the lift angle is the default.", current.isBlank()) {
                        onPick("")
                        onDismiss()
                    }
                    Hairline(Modifier.fillMaxWidth().padding(vertical = 4.dp))
                }
                items(hits.rows, key = { "${it.maker}/${it.name}" }) { row ->
                    CalibreLine(row.name, facts(row), row.name == current) {
                        onPick(row.name)
                        onDismiss()
                    }
                }
            }
        }
    }
}

/** A calibre's maker, beat rate and lift angle as its row gives them; a dim dash for one the table lacks. */
private fun facts(row: CalibreRow): String = buildList {
    if (row.maker.isNotBlank() && !row.name.startsWith(row.maker)) add(row.maker)
    add(row.bph?.let { "$it bph" } ?: "— bph")
    add(row.liftDeg?.let { "lift ${if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()}°" } ?: "lift —")
    row.tag?.let(::add)
}.joinToString(" · ")

@Composable
private fun CalibreLine(name: String, caption: String, current: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (pressed) p.accent else Color.Transparent)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp)) {
            if (current) Icon(Icons.check, if (pressed) p.onAccent else p.text, size = 16.dp)
        }
        Column(Modifier.weight(1f)) {
            Txt(name, Type.body(), color = if (pressed) p.onAccent else p.text, maxLines = 1)
            Txt(caption, Type.small(), color = if (pressed) p.onAccent else p.textSecondary, maxLines = 1)
        }
    }
}

/**
 * A sheet for one typed value. Whether the value will do is core's to
 * say: [check] asks it, and its reason shows in the status line, which is
 * always there, so nothing moves when it does. Cancel is at the left of
 * the default, which is rightmost.
 */
@Composable
fun TypedValueSheet(
    title: String,
    caption: String,
    unit: String,
    initial: String,
    check: (String) -> Checked,
    onSave: (Checked) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalPalette.current
    var text by remember { mutableStateOf(initial) }
    val checked = remember(text) { if (text.isBlank()) null else check(text.trim()) }
    val save = {
        if (checked?.ok == true) {
            onSave(checked)
            onDismiss()
        }
    }
    Sheet(
        title = title,
        onDismiss = onDismiss,
        maxWidth = 460.dp,
        buttons = {
            WordButton("Cancel", onDismiss)
            WordButton("Save", save, primary = true, enabled = checked?.ok == true)
        },
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt(caption, Type.secondary())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(text, { text = it }, Modifier.width(160.dp), number = true, onDone = save)
                Spacer(Modifier.width(8.dp))
                Txt(unit, Type.unit())
            }
            // The status line: reserved, so the sheet keeps its height.
            Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.CenterStart) {
                val why = checked?.takeIf { !it.ok }?.why
                if (why != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.warning, p.text, size = 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Txt(why.replaceFirstChar { it.uppercase() } + ".", Type.small(), color = p.text)
                    }
                } else if (checked?.words != null) {
                    Txt(checked.words, Type.small())
                }
            }
        }
    }
}
