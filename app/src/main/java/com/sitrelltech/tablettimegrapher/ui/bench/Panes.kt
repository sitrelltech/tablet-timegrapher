// SPDX-License-Identifier: GPL-3.0-or-later
//
// The strip's widths and lengths offered (`StripWidths`, `StripSpans`) are
// the first of those Open Timegrapher's desktop app offers
// (`crates/timegrapher-app/src/app.rs`, `WIDTHS` and `SPANS`, at commit
// 736b0295b3d8; GPL-3.0-or-later, by Peter Hudson and its contributors),
// typed in here on 2026-12-04. NOTICE.md lists what was taken.

package com.sitrelltech.tablettimegrapher.ui.bench

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.sitrelltech.tablettimegrapher.BenchViewModel
import com.sitrelltech.tablettimegrapher.audio.Inputs
import com.sitrelltech.tablettimegrapher.audio.MicCapture
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.PositionsDoc
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.Pane
import com.sitrelltech.tablettimegrapher.ui.theme.Dimens
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import com.sitrelltech.tablettimegrapher.ui.widgets.IconButton
import com.sitrelltech.tablettimegrapher.ui.widgets.Icons
import com.sitrelltech.tablettimegrapher.ui.widgets.MenuField
import com.sitrelltech.tablettimegrapher.ui.widgets.MenuItem
import com.sitrelltech.tablettimegrapher.ui.widgets.PopupMenu
import com.sitrelltech.tablettimegrapher.ui.widgets.Segmented
import com.sitrelltech.tablettimegrapher.ui.widgets.SettingsGroup
import com.sitrelltech.tablettimegrapher.ui.widgets.SettingsRow
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolRow
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolSeparator
import com.sitrelltech.tablettimegrapher.ui.widgets.Txt
import java.util.Locale

/** The strip's widths offered either side of the centre, ms, as the desktop app offers them. */
private val StripWidths = listOf(1.0, 2.5, 5.0, 10.0, 20.0, 50.0, 62.5, 100.0, 250.0)

/** The strip's lengths offered, seconds. */
private val StripSpans = listOf(10.0, 30.0, 60.0, 300.0)

private fun plain(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()

/** The strip's width either side of the centre: "±10 ms". */
private fun widthLabel(ms: Double): String = "±${plain(ms)} ms"

/** The pane under the readings cards: its toolbar, then what it shows. */
@Composable
fun PaneBody(
    vm: BenchViewModel,
    settings: AppSettings,
    snapshot: Snapshot?,
    phase: Phase,
    opened: MicCapture.Opened?,
    positions: PositionsDoc?,
    onStartTest: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        when (settings.pane) {
            Pane.PaperStrip -> {
                StripToolbar(vm, settings)
                Strip(vm, settings, snapshot)
            }
            Pane.Charts -> ChartsPane(vm, settings, snapshot)
            Pane.Signal -> SignalPane(vm, settings, snapshot, phase, opened)
            Pane.PositionsTest -> PositionsPane(vm, snapshot, phase, positions, onStartTest)
            Pane.Takes -> TakesPane(vm, settings, phase)
        }
    }
}

/**
 * The Paper Strip as Settings has it: its width, length, direction, and what is drawn over it.
 * Without [track], the paper alone: no position track along it and no wash behind the beats.
 */
@Composable
private fun Strip(
    vm: BenchViewModel,
    settings: AppSettings,
    snapshot: Snapshot?,
    track: Boolean = true,
    scale: Boolean = true,
) {
    PaperStrip(
        track = track,
        scale = scale,
        snapshot = snapshot,
        halfWidthMs = settings.stripHalfWidthMs,
        spanS = vm.stripSeconds(settings),
        across = settings.stripAcross,
        rateLine = settings.rateLine,
        still = settings.stripStill,
        smooth = settings.stripSmooth,
        lines = settings.stripLines,
        overlays = buildSet {
            if (settings.overlayRate) add("rate")
            if (settings.overlayAmplitude) add("amplitude")
            if (settings.overlayBeatError) {
                add("beat_error_unlock")
                add("beat_error_drop")
            }
        },
        modifier = Modifier.fillMaxSize().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
    )
}

/**
 * The Paper Strip alone, for the plain bench: its name, Centre, and the strip as Settings has it,
 * with only its grid and the beats on the paper. The plain bench has no Position card, and its
 * strip has no position track: a bar that grows along the top with the trace makes the trace
 * itself look the slower. Nor is the scale written beside it (Early, Late, the marks'
 * milliseconds): on a bench the two lines are read by their slope and the gap between them, as a
 * bench timegrapher's are, and the figures are on the cards.
 */
@Composable
internal fun PlainStrip(vm: BenchViewModel, settings: AppSettings, snapshot: Snapshot?) {
    Column(Modifier.fillMaxSize()) {
        StripToolbar(vm, settings, plain = true)
        Strip(vm, settings, snapshot, track = false, scale = false)
    }
}

/** A pane's title line, as its tab reads on the desktop. */
@Composable
internal fun PaneTitle(title: String, modifier: Modifier = Modifier) {
    Txt(title, Type.caption(), color = LocalPalette.current.text, modifier = modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp))
}

/**
 * The Paper Strip's toolbar: its own controls, each a label then its
 * control, with a separator between groups, and its actions at the right.
 */
@Composable
internal fun StripToolbar(vm: BenchViewModel, settings: AppSettings, plain: Boolean = false) {
    val p = LocalPalette.current
    var menu by remember { mutableStateOf<String?>(null) }
    val under = below(Dimens.control + 4.dp)
    ToolRow(Modifier.fillMaxWidth().height(Dimens.topRow).padding(horizontal = Dimens.gap12)) {
        Txt(Pane.PaperStrip.title, Type.caption(), color = p.text, modifier = Modifier.padding(end = 8.dp))
        if (plain) {
            // The plain bench keeps the strip's one action; the rest is in Settings > Paper Strip.
            Spacer(Modifier.weight(1f))
            IconButton(Icons.centre, "Centre: puts the newest beats on the centre line", { vm.engine.recentre() })
            CardHelp(Pane.PaperStrip.title, Help.strip)
            return@ToolRow
        }
        // The controls scroll sideways where they do not fit, in portrait; the "?" keeps its place at
        // the end. The row did not scroll, and lost its last controls and its "?" (DECISIONS 101).
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gap8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolSeparator()
            // Draw Over the Strip: each reading as a line against the same time, on its own scale.
            IconButton(
                Icons.rate, "Draw Over the Strip: Rate",
                { vm.update { it.copy(overlayRate = !it.overlayRate) } },
                lit = settings.overlayRate, tint = p.rate,
            )
            IconButton(
                Icons.amplitude, "Draw Over the Strip: Amplitude",
                { vm.update { it.copy(overlayAmplitude = !it.overlayAmplitude) } },
                lit = settings.overlayAmplitude, tint = p.amplitude,
            )
            IconButton(
                Icons.beatError, "Draw Over the Strip: Beat Error",
                { vm.update { it.copy(overlayBeatError = !it.overlayBeatError) } },
                lit = settings.overlayBeatError, tint = p.beatError,
            )
            ToolSeparator()
            Txt("Width", Type.small())
            Box {
                MenuField(widthLabel(settings.stripHalfWidthMs), { menu = "width" }, Modifier.width(118.dp))
                if (menu == "width") {
                    PopupMenu(
                        items = StripWidths.map { MenuItem(it, widthLabel(it)) },
                        current = settings.stripHalfWidthMs,
                        onPick = { w -> vm.update { it.copy(stripHalfWidthMs = w) } },
                        onDismiss = { menu = null },
                        offset = under,
                        minWidth = 150.dp,
                    )
                }
            }
            Txt("Length", Type.small())
            Box {
                MenuField(Native.durationText(vm.stripSeconds(settings)), { menu = "length" }, Modifier.width(104.dp))
                if (menu == "length") {
                    PopupMenu(
                        items = StripSpans.map { MenuItem(it, Native.durationText(it)) },
                        current = vm.stripSeconds(settings),
                        onPick = vm::setStripSpan,
                        onDismiss = { menu = null },
                        offset = under,
                        minWidth = 140.dp,
                    )
                }
            }
            ToolSeparator()
            // Centre is a momentary action: it never stays lit.
            IconButton(Icons.centre, "Centre: puts the newest beats on the centre line", { vm.engine.recentre() })
            // Rate Line is a toggle: one icon, lit in the rate's colour while on.
            IconButton(
                Icons.rateLine,
                "Rate Line: the line a watch at the rate shown would draw",
                { vm.update { it.copy(rateLine = !it.rateLine) } },
                lit = settings.rateLine,
                tint = p.rate,
            )
            ToolSeparator()
            Txt("Direction", Type.small())
            Segmented(
                options = listOf(false to "Down", true to "Across"),
                selected = settings.stripAcross,
                onSelect = { across -> vm.update { it.copy(stripAcross = across) } },
            )
        }
        CardHelp(Pane.PaperStrip.title, Help.strip)
    }
}

/** dBFS as a meter writes it: "−14 dBFS", or a dash for silence. */
private fun dbfs(v: Double): String =
    if (v.isInfinite() || v.isNaN()) "—" else String.format(Locale.ROOT, "%.0f dBFS", v).replace('-', '−')

/**
 * The input's level as a plain grey bar from −60 dBFS to full scale.
 * Clipping is said in words beside it, never by colouring the meter.
 */
@Composable
internal fun LevelMeter(peakDbfs: Double, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Canvas(modifier.height(8.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(p.control, cornerRadius = r)
        val floor = -60.0
        val share = if (peakDbfs.isInfinite() || peakDbfs.isNaN()) 0f else ((peakDbfs - floor) / -floor).coerceIn(0.0, 1.0).toFloat()
        if (share > 0f) {
            drawRoundRect(p.textSecondary, Offset.Zero, Size(size.width * share, size.height), r)
        }
    }
}

/** What the microphone is giving: its level, core's signal figure, and what was opened. */
@Composable
private fun SignalPane(
    vm: BenchViewModel,
    settings: AppSettings,
    snapshot: Snapshot?,
    phase: Phase,
    opened: MicCapture.Opened?,
) {
    // The level, ten times a second and more: collected here, where it is drawn, and nowhere else.
    val meter by vm.engine.meter.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        PaneTitle(Pane.Signal.title)
        Row(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gap24),
        ) {
            Column(Modifier.weight(1f).widthIn(max = Dimens.groupWidth)) {
                SettingsGroup("Level") {
                    SettingsRow("Peak", "The loudest sample in the last second.", first = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LevelMeter(meter.peakDbfs, Modifier.width(180.dp))
                            Spacer(Modifier.width(12.dp))
                            Txt(dbfs(meter.peakDbfs), Type.body(), modifier = Modifier.width(84.dp))
                        }
                    }
                    SettingsRow("Average", "The level over the last second (RMS).") {
                        Txt(dbfs(meter.rmsDbfs), Type.body())
                    }
                    SettingsRow("Clipped", "The share of samples at full scale in the last second.") {
                        Txt(String.format(Locale.ROOT, "%.1f%%", meter.clippedFraction * 100), Type.body())
                    }
                    SettingsRow("Signal", "How far a beat stands above the sound between beats, as core measures it.") {
                        Txt(snapshot?.status?.signal ?: "—", Type.body())
                    }
                }
                val notices = snapshot?.status?.notices.orEmpty()
                // While the sound keeps cutting out, that is said over the breaks themselves.
                val cuttingOut = snapshot?.status?.cuttingOut?.takeIf { phase == Phase.Listening }
                if (notices.isNotEmpty()) {
                    SettingsGroup("Breaks") {
                        if (cuttingOut != null) {
                            SettingsRow("Cutting Out", cuttingOut.text, first = true) {}
                        }
                        notices.asReversed().forEachIndexed { i, n ->
                            SettingsRow(axisTime(n.atS, 1.0), n.text, first = i == 0 && cuttingOut == null) {}
                        }
                    }
                }
            }
            Column(Modifier.weight(1f).widthIn(max = Dimens.groupWidth)) {
                SettingsGroup("Input") {
                    val source = snapshot?.source
                    SettingsRow("Listening To", null, first = true) {
                        Txt(
                            when {
                                phase == Phase.Listening || snapshot != null -> source?.label ?: settings.input.label
                                else -> "Nothing"
                            },
                            Type.body(),
                            maxLines = 2,
                        )
                    }
                    SettingsRow("Sample Rate", null) {
                        Txt(snapshot?.sampleRate?.takeIf { it > 0 }?.let { "$it Hz" } ?: "—", Type.body())
                    }
                    val tones = snapshot?.status?.tones
                    SettingsRow(
                        "Notched Out",
                        "Steady tones core takes out of the sound before it reads it: those typed in Settings, " +
                            "those found in this take's first seconds, and those this microphone was found to carry before.",
                    ) {
                        Txt(
                            tones?.text?.removePrefix("Notched out ") ?: if (tones?.finding == true) "Listening for them" else "Nothing",
                            Type.body(),
                            maxLines = 2,
                        )
                    }
                    tones?.cameUp?.forEach { tone ->
                        SettingsRow(
                            "Came Up at ${axisTime(tone.atS, 1.0)}",
                            "A steady tone that was not there when the take started. It stays in this take's sound: " +
                                "core fixes its notches as a take starts.",
                        ) {
                            Txt("Near ${tone.text}", Type.body())
                        }
                    }
                    if (opened != null && source?.kind == "microphone") {
                        SettingsRow("Android Source", "How Android treats the sound before the app gets it.") {
                            Txt(Inputs.sourceName(opened.source), Type.body())
                        }
                        SettingsRow("Samples", null) {
                            Txt(if (opened.float) "Floating point" else "16-bit", Type.body())
                        }
                        SettingsRow(
                            "Switched Off",
                            "Processing found on this input and turned off, so it can't reshape a tick.",
                        ) {
                            Txt(
                                opened.effectsOff.joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty {
                                    if (opened.effectsOn.isEmpty()) "Nothing to switch off" else "Nothing"
                                },
                                Type.body(),
                                maxLines = 2,
                            )
                        }
                        // Processing Android would not turn off is said, not left out (DECISIONS 133).
                        if (opened.effectsOn.isNotEmpty()) {
                            SettingsRow(
                                "Still On",
                                "Processing found on this input that Android would not turn off, so it may reshape a tick.",
                            ) {
                                Txt(opened.effectsOn.joinToString(", ").replaceFirstChar { it.uppercase() }, Type.body(), maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
    }
}
