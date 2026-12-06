// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sitrelltech.tablettimegrapher.audio.Inputs
import com.sitrelltech.tablettimegrapher.audio.MicCapture
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.ui.theme.Dimens
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import com.sitrelltech.tablettimegrapher.ui.widgets.Icon
import com.sitrelltech.tablettimegrapher.ui.widgets.Icons
import com.sitrelltech.tablettimegrapher.ui.widgets.Txt

/**
 * The status line: one line, always the same height. At the left the
 * take's state; then, while an input's sound keeps cutting out, that; then
 * the facts about the take (whether it is being kept, the signal, what is
 * listened to, the tones it is read without); then what limits the
 * readings shown. It never repeats a card.
 */
@Composable
fun StatusBar(
    settings: AppSettings,
    snapshot: Snapshot?,
    phase: Phase,
    problem: String?,
    opened: MicCapture.Opened?,
    kept: Boolean,
    onDismissProblem: () -> Unit,
    /** A take opened from Takes: its length, said while it is heard again. */
    openingOf: String? = null,
    /** And the readings kept at its Stop, in core's words, shown at once. */
    keptFigures: String? = null,
    /** Why the take stopped by itself, in core's words (Stop With No Beat): no failure. */
    note: String? = null,
    onDismissNote: () -> Unit = {},
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().height(Dimens.statusBar).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val watch = (snapshot?.watch ?: settings.watchName).ifBlank { "Quick Listen" }
        // The take on the bench is named by its own calibre: an opened take's, not Settings' (DECISIONS 85).
        val calibre = (if (snapshot != null) snapshot.calibre ?: snapshot.given?.calibre else settings.calibre)
            .orEmpty().ifBlank { "No Calibre" }
        // A test on the bench is named first, with the step it is on, as the desktop's status line.
        val test = snapshot?.test
        val lead = when {
            test == null -> "$watch · $calibre · ${listenWords(phase, snapshot, openingOf)}"
            test.running && phase == Phase.Listening -> "${test.name} · $watch · ${test.status}"
            else -> "${test.name} · $watch · ${listenWords(phase, snapshot, openingOf)}"
        }
        Txt(
            lead,
            Type.small().copy(fontWeight = FontWeight.SemiBold),
            color = p.text,
            maxLines = 1,
        )
        if (problem != null) {
            // A failure: the Bad colour on its mark only, the words in the text colour.
            Row(
                Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismissProblem),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(p.bad))
                Spacer(Modifier.width(6.dp))
                Txt(problem, Type.small(), color = p.text, maxLines = 1)
            }
            return@Row
        }
        val status = snapshot?.status
        // The input's sound keeps stopping and coming back: said first of all, under a warning's
        // triangle, for as long as it goes on. Listening carries on, so it is no failure.
        val cuttingOut = status?.cuttingOut?.takeIf { phase == Phase.Listening }
        if (cuttingOut != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.warning, p.text, size = 15.dp)
                Spacer(Modifier.width(5.dp))
                Txt(cuttingOut.text, Type.small(), color = p.text, maxLines = 1)
            }
        }
        if (snapshot != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (phase == Phase.Listening) {
                    // The green dot is the Listening dot, and nothing else.
                    Box(Modifier.size(8.dp).clip(CircleShape).background(p.live))
                    Spacer(Modifier.width(6.dp))
                }
                Txt(
                    when {
                        status?.recordError != null -> status.recordError
                        snapshot.source?.kind == "take" -> "Opened from Takes"
                        status?.takeDir == null || !kept -> "Not Kept"
                        phase == Phase.Listening -> "Keeping the Take"
                        else -> "Take Kept"
                    },
                    Type.small(),
                    maxLines = 1,
                )
            }
            // Why the take stopped by itself, in the place of the facts about what was heard, until it
            // is put away with a tap: no failure, so no mark.
            if (note != null && phase != Phase.Listening) {
                Txt(
                    note,
                    Type.small(),
                    maxLines = 1,
                    modifier = Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismissNote),
                )
                return@Row
            }
            // An opened take's readings as kept at its Stop, at once: hearing it again takes a while.
            if (snapshot.source?.kind == "take" && !keptFigures.isNullOrBlank()) {
                Txt("At its Stop: $keptFigures", Type.small(), maxLines = 1)
            }
            Txt("signal ${status?.signal ?: "—"}", Type.small(), maxLines = 1)
            // What is listened to and the tones share what is left of the line. The tones are
            // measured first: where both will not fit, it is the input's words that are cut
            // short, never the notice that a tone came up.
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val source = snapshot.source
                if (source != null) {
                    val verb = if (phase == Phase.Listening) "Listening to" else "Heard from"
                    val how = if (source.kind == "microphone" && opened != null) {
                        ", ${Inputs.sourceName(opened.source)}"
                    } else {
                        ""
                    }
                    Txt(
                        "$verb ${source.label} at ${snapshot.sampleRate} Hz$how",
                        Type.small(),
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                // The steady tones the take is read without, and any that came up after they were fixed.
                val tones = status?.tones
                val said = listOfNotNull(tones?.text, tones?.cameUpText.takeIf { phase == Phase.Listening })
                if (said.isNotEmpty()) {
                    Txt(said.joinToString(" · "), Type.small(), maxLines = 1)
                }
            }
            LimitsChip("About the Readings Shown", status?.limits.orEmpty())
        }
    }
}
