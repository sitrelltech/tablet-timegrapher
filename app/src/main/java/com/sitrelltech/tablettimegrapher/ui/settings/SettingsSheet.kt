// SPDX-License-Identifier: GPL-3.0-or-later
//
// Stop With No Beat's captions and Position Names' are Open Timegrapher's
// desktop app's (`crates/timegrapher-app/src/app/settings_pane.rs`,
// `no_beat_words` and `position_names_row`, at its 1.2.0 release;
// GPL-3.0-or-later, by Peter Hudson and its contributors), taken on
// 2026-12-06. NOTICE.md lists what was taken.

package com.sitrelltech.tablettimegrapher.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sitrelltech.tablettimegrapher.BenchViewModel
import com.sitrelltech.tablettimegrapher.BuildConfig
import com.sitrelltech.tablettimegrapher.audio.Inputs
import com.sitrelltech.tablettimegrapher.audio.SourceChoice
import com.sitrelltech.tablettimegrapher.core.Checked
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.calibreDetail
import com.sitrelltech.tablettimegrapher.core.checkClockPpm
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import com.sitrelltech.tablettimegrapher.settings.ThemeChoice
import com.sitrelltech.tablettimegrapher.settings.clockKey
import com.sitrelltech.tablettimegrapher.settings.typedNotches
import com.sitrelltech.tablettimegrapher.ui.bench.LevelMeter
import com.sitrelltech.tablettimegrapher.ui.bench.LiftPresets
import com.sitrelltech.tablettimegrapher.ui.bench.below
import com.sitrelltech.tablettimegrapher.ui.bench.calibreLiftLabel
import com.sitrelltech.tablettimegrapher.ui.bench.calibreRateLabel
import com.sitrelltech.tablettimegrapher.ui.bench.degrees
import com.sitrelltech.tablettimegrapher.ui.theme.Dimens
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import com.sitrelltech.tablettimegrapher.ui.widgets.Field
import com.sitrelltech.tablettimegrapher.ui.widgets.Icon
import com.sitrelltech.tablettimegrapher.ui.widgets.Icons
import com.sitrelltech.tablettimegrapher.ui.widgets.MenuField
import com.sitrelltech.tablettimegrapher.ui.widgets.MenuItem
import com.sitrelltech.tablettimegrapher.ui.widgets.PopupMenu
import com.sitrelltech.tablettimegrapher.ui.widgets.Segmented
import com.sitrelltech.tablettimegrapher.ui.widgets.SettingsGroup
import com.sitrelltech.tablettimegrapher.ui.widgets.SettingsRow
import com.sitrelltech.tablettimegrapher.ui.widgets.SettingsRowUnder
import com.sitrelltech.tablettimegrapher.ui.widgets.Sheet
import com.sitrelltech.tablettimegrapher.ui.widgets.Switch
import com.sitrelltech.tablettimegrapher.ui.widgets.TgIcon
import com.sitrelltech.tablettimegrapher.ui.widgets.Txt
import com.sitrelltech.tablettimegrapher.ui.widgets.WordButton
import java.io.IOException
import java.util.Locale

private enum class Section(val title: String, val icon: TgIcon) {
    Watch("Watch", Icons.watch),
    TestPeriod("Test Period", Icons.timer),
    Microphone("Microphone", Icons.microphone),
    Display("Display", Icons.display),
    PaperStrip("Paper Strip", Icons.paperStrip),
    Takes("Takes", Icons.takes),
    About("About", Icons.about),
}

/**
 * Settings: its sections down the left, and the one picked to their right
 * as rounded groups of rows, each row its name and one-line caption at the
 * left and its control at the right. Everything the bench works with can
 * be set here.
 */
@Composable
fun SettingsSheet(vm: BenchViewModel, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    var section by remember { mutableStateOf(Section.Watch) }
    Sheet("Settings", onDismiss, maxWidth = 920.dp) {
        Row(Modifier.fillMaxWidth().height(560.dp)) {
            Column(
                Modifier.width(210.dp).fillMaxHeight().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (s in Section.entries) {
                    val on = s == section
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(Dimens.touch)
                            .clip(RoundedCornerShape(Dimens.controlRadius))
                            .background(if (on) p.accent else Color.Transparent)
                            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { section = s }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(s.icon, if (on) p.onAccent else p.textSecondary, size = 20.dp)
                        Spacer(Modifier.width(10.dp))
                        Txt(s.title, Type.body(), color = if (on) p.onAccent else p.text, maxLines = 1)
                    }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(p.separator))
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(20.dp),
            ) {
                Txt(section.title, Type.heading(), modifier = Modifier.padding(bottom = 14.dp))
                when (section) {
                    Section.Watch -> WatchSection(vm, settings)
                    Section.TestPeriod -> TestPeriodSection(vm, settings)
                    Section.Microphone -> MicrophoneSection(vm, settings)
                    Section.Display -> DisplaySection(vm, settings)
                    Section.PaperStrip -> PaperStripSection(vm, settings)
                    Section.Takes -> TakesSection(vm, settings)
                    Section.About -> AboutSection(vm)
                }
            }
        }
    }
}

/** A row whose control is a menu of choices. */
@Composable
private fun <T> MenuRow(
    label: String,
    caption: String?,
    value: String,
    items: List<MenuItem<T>>,
    current: T?,
    onPick: (T) -> Unit,
    first: Boolean = false,
    width: Dp = 210.dp,
    enabled: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    SettingsRow(label, caption, first) {
        Box {
            MenuField(value, { open = true }, Modifier.width(width), enabled = enabled)
            if (open) {
                PopupMenu(items, current, onPick, { open = false }, below(Dimens.control + 4.dp), minWidth = width)
            }
        }
    }
}

@Composable
private fun WatchSection(vm: BenchViewModel, settings: AppSettings) {
    val core = vm.core
    val detail = remember(settings.calibre) { calibreDetail(settings.calibre) }
    var picking by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(settings.watchName) }
    SettingsGroup("Watch") {
        SettingsRow("Name", "Names the take's folder. Leave it empty for a Quick Listen.", first = true) {
            Field(
                name,
                { name = it; vm.update { s -> s.copy(watchName = it.trim()) } },
                Modifier.width(240.dp),
                placeholder = "Quick Listen",
            )
        }
        SettingsRow(
            "Calibre",
            detail?.specs ?: "Sets the beat rate and the lift angle from the calibre table.",
        ) {
            Box {
                MenuField(detail?.name ?: "Not Set", { picking = true }, Modifier.width(240.dp))
                if (picking) {
                    CalibreMenu(settings.calibre, vm::setCalibre, { picking = false }, below(Dimens.control + 4.dp))
                }
            }
        }
        detail?.escapement?.let { e ->
            SettingsRow(e.tag, e.sentence) {}
        }
    }
    SettingsGroup("Readings") {
        val table = detail?.bph
        MenuRow(
            label = "Beat Rate",
            caption = detail?.bphSetAside?.replaceFirstChar { it.uppercase() }
                ?: "Auto hears the rate from the watch. A rate set here is held.",
            value = settings.bph?.let { "$it bph" } ?: table?.let { "$it bph (Calibre)" } ?: "Auto",
            items = listOf(MenuItem<Int?>(null, if (table != null) calibreRateLabel(table) else "Auto")) +
                core.standardBph.mapIndexed { i, b -> MenuItem<Int?>(b, "$b bph", separated = i == 0) },
            current = settings.bph,
            onPick = vm::setBph,
            first = true,
        )
        val own = detail?.liftDeg
        MenuRow(
            label = "Lift Angle",
            caption = detail?.liftDefaultWhy?.let { "The default: ${it}." }
                ?: "Every amplitude is worked out from it. Type another from the Calibre card.",
            value = settings.liftDeg?.let(::degrees)
                ?: own?.let { "${degrees(it)} (Calibre)" }
                ?: "${degrees(core.defaultLiftDeg)} (Default)",
            items = listOf(MenuItem<Double?>(null, calibreLiftLabel(own, core.defaultLiftDeg))) +
                LiftPresets.mapIndexed { i, v -> MenuItem<Double?>(v, degrees(v), separated = i == 0) },
            current = settings.liftDeg,
            onPick = vm::setLift,
        )
        MenuRow(
            label = "Position",
            caption = "Where the watch lies when a take starts.",
            value = core.positions.firstOrNull { it.code == settings.position }?.shown(settings.positionNames)?.label
                ?: settings.position,
            items = core.positions.map { MenuItem(it.code, it.shown(settings.positionNames).label) },
            current = settings.position,
            onPick = vm::setPosition,
        )
    }
    // How the positions are named (#1994): core's four namings, with core's example of each. The
    // words are the desktop app's (`position_names_row`).
    SettingsGroup("Positions") {
        val chosen = core.positionNames.firstOrNull { it.flag == settings.positionNames }
        SettingsRowUnder(
            "Position Names",
            "${chosen?.example ?: ""}. Saved takes keep the same codes whichever is chosen.",
            first = true,
        ) {
            Segmented(
                options = core.positionNames.map { it.flag to it.title },
                selected = settings.positionNames,
                onSelect = { flag -> vm.update { it.copy(positionNames = flag) } },
                modifier = Modifier.fillMaxWidth(),
                equal = true,
            )
        }
    }
}

@Composable
private fun TestPeriodSection(vm: BenchViewModel, settings: AppSettings) {
    val core = vm.core
    SettingsGroup("Readings") {
        SettingsRowUnder(
            "Average Over",
            "How many seconds of beats each figure on the cards is read over. Longer is steadier.",
            first = true,
        ) {
            Segmented(
                options = core.averages.map { it.s to it.text },
                selected = vm.averageS,
                onSelect = vm::setAverage,
                modifier = Modifier.fillMaxWidth(),
                equal = true,
            )
        }
    }
    SettingsGroup("Test") {
        val lengths = listOf(0, 30, 60, 120, 300, 600, 1800, 3600)
        MenuRow(
            label = "Test Length",
            caption = "A take stops by itself after this long. The time so far always shows on the Listen card.",
            value = if (settings.testLengthS == 0) "Until Stopped" else Native.durationText(settings.testLengthS.toDouble()),
            items = lengths.map { MenuItem(it, if (it == 0) "Until Stopped" else Native.durationText(it.toDouble())) },
            current = settings.testLengthS,
            onPick = { v -> vm.update { it.copy(testLengthS = v) } },
            first = true,
        )
        NoBeatRow(vm, settings)
        val settles = listOf(0.0, 5.0, 10.0, 20.0, 30.0, 60.0)
        val settleWords = { s: Double ->
            when {
                s == 0.0 -> "None"
                s == core.settleS -> "${Native.durationText(s)} (Default)"
                else -> Native.durationText(s)
            }
        }
        MenuRow(
            label = "Settle",
            caption = "After the watch is moved to a new position, nothing is read for this long.",
            value = settleWords(vm.settleS),
            items = settles.map { MenuItem(it, settleWords(it)) },
            current = vm.settleS,
            onPick = vm::setSettle,
        )
    }
}

/**
 * Stop With No Beat (#1934): its switch, then its minutes, dimmed while it is off, as the desktop
 * app's Settings has them. The least, the most and the minutes it starts at are core's; the words
 * are the desktop app's (`no_beat_words`).
 */
@Composable
private fun NoBeatRow(vm: BenchViewModel, settings: AppSettings) {
    val range = vm.core.noBeatStopMin
    val minutes = settings.noBeatStopMin ?: range.default
    val offered = listOf(range.least, 15, 20, 30, 45, range.most).filter { it in range.least..range.most }.distinct()
    var open by remember { mutableStateOf(false) }
    SettingsRow(
        "Stop With No Beat",
        if (settings.noBeatStop) {
            "Listening stops by itself $minutes min after the last beat heard, never before the first."
        } else {
            "Off: listening goes on until you press Stop."
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Switch(settings.noBeatStop, { v -> vm.update { it.copy(noBeatStop = v) } })
            Box {
                MenuField("$minutes min", { open = true }, Modifier.width(110.dp), enabled = settings.noBeatStop)
                if (open) {
                    PopupMenu(
                        offered.map { MenuItem(it, "$it min") },
                        minutes,
                        { v -> vm.update { it.copy(noBeatStopMin = v) } },
                        { open = false },
                        below(Dimens.control + 4.dp),
                        minWidth = 110.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun MicrophoneSection(vm: BenchViewModel, settings: AppSettings) {
    val context = LocalContext.current
    val inputs by vm.inputs.collectAsStateWithLifecycle()
    val meter by vm.engine.meter.collectAsStateWithLifecycle()
    val phase by vm.engine.phase.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFile(uri)
    }
    val busy = phase == Phase.Listening || phase == Phase.Starting

    SettingsGroup("Input") {
        SettingsRowUnder(
            "Listen To",
            "A microphone the watch sits on, a recording played as if it were, or a synthetic watch for trying the app.",
            first = true,
        ) {
            Segmented(
                options = InputKind.entries.map { it to it.label },
                selected = settings.input,
                onSelect = { kind -> vm.update { it.copy(input = kind) } },
                modifier = Modifier.fillMaxWidth(),
                equal = true,
            )
        }
    }

    when (settings.input) {
        InputKind.Microphone -> {
            SettingsGroup("Microphone") {
                var open by remember { mutableStateOf(false) }
                val current = inputs.firstOrNull { it.key == settings.deviceKey }
                SettingsRowUnder("Microphone", "The input the watch sits on. A USB contact microphone is listed once plugged in.", first = true) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            MenuField(
                                current?.name ?: if (settings.deviceKey.isEmpty()) "Whichever Android Picks" else "Not Plugged In",
                                { open = true },
                                Modifier.fillMaxWidth(),
                                enabled = !busy,
                            )
                            if (open) {
                                PopupMenu(
                                    items = listOf(MenuItem(Inputs.DEFAULT_KEY, "Whichever Android Picks")) +
                                        inputs.mapIndexed { i, d ->
                                            val rates = if (d.sampleRates.isEmpty()) "" else " · up to ${d.sampleRates.max()} Hz"
                                            MenuItem(d.key, d.name, "${d.kind}$rates", separated = i == 0)
                                        },
                                    current = settings.deviceKey,
                                    onPick = { key -> vm.update { it.copy(deviceKey = key) } },
                                    onDismiss = { open = false },
                                    offset = below(Dimens.control + 4.dp),
                                    minWidth = 320.dp,
                                )
                            }
                        }
                        WordButton("Rescan", vm::rescan)
                    }
                }
                val unprocessed = remember { Inputs.offersUnprocessed(context) }
                MenuRow(
                    label = "Android Source",
                    caption = if (unprocessed) {
                        "How Android treats the sound first. This tablet offers Unprocessed."
                    } else {
                        "How Android treats the sound first. This tablet does not say it offers Unprocessed."
                    },
                    value = settings.source.label,
                    items = SourceChoice.entries.map { MenuItem(it, it.label, it.caption) },
                    current = settings.source,
                    onPick = { v -> vm.update { it.copy(source = v) } },
                    width = 200.dp,
                    enabled = !busy,
                )
            }
            SettingsGroup("Level") {
                SettingsRow("Input Level", "Android gives an app no control of a microphone's gain.", first = true) {
                    Txt("Not Adjustable Here", Type.secondary())
                }
                // The microphone's level only while a microphone's take is heard, not a file's or the
                // demo watch's after Listen To was switched (DECISIONS 82).
                val hearing = busy && vm.benchHearsMicrophone
                SettingsRow("Peak", if (hearing) "The loudest sample in the last second." else "Shown while listening.") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LevelMeter(if (hearing) meter.peakDbfs else Double.NEGATIVE_INFINITY, Modifier.width(170.dp))
                        Spacer(Modifier.width(12.dp))
                        Txt(
                            if (hearing && meter.peakDbfs.isFinite()) {
                                String.format(Locale.ROOT, "%.0f dBFS", meter.peakDbfs).replace('-', '−')
                            } else {
                                "—"
                            },
                            Type.body(),
                            modifier = Modifier.width(78.dp),
                        )
                    }
                }
            }
            SettingsGroup("Filters") {
                var notch by remember { mutableStateOf(settings.notchHz.joinToString(", ") { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }) }
                SettingsRow(
                    "Notch Out",
                    "Steady tones to take out of the sound, in Hz, with commas between them. Used from the next Listen.",
                    first = true,
                ) {
                    Field(
                        notch,
                        { typed ->
                            notch = typed
                            vm.update { it.copy(notchHz = typedNotches(typed)) }
                        },
                        Modifier.width(210.dp),
                        placeholder = "None",
                    )
                }
                SettingsRow(
                    "Find Steady Tones",
                    "Listens to a take's first seconds for a steady whine in the sound, such as a USB " +
                        "connection's, and notches it out too. What a microphone is found to carry is notched " +
                        "out of its later takes from their start; two USB microphones of one model share " +
                        "what is remembered, as the tablet cannot tell them apart. Used from the next Listen.",
                ) {
                    Switch(settings.findTones, { v -> vm.update { it.copy(findTones = v) } })
                }
                val known by vm.tonesKnown.collectAsStateWithLifecycle()
                // No take on the bench, or the one there stopped and its files written.
                val stopped = phase == Phase.Idle || phase == Phase.Stopped
                // Read again whenever a take ends: it may have found more. Once it has stopped, not as
                // it begins to stop: it writes what it saw as it stops (DECISIONS 131).
                LaunchedEffect(stopped) { vm.refreshTones() }
                if (known.inputs.isNotEmpty()) {
                    SettingsRow(
                        "Tones Found",
                        known.inputs.joinToString(" ") { "${it.name}: ${it.text}." } +
                            " One not heard for 30 days is forgotten.",
                    ) {
                        // Not until the take has stopped: it writes what it saw as it stops (DECISIONS 59).
                        WordButton("Forget", vm::forgetTones, enabled = stopped)
                    }
                }
            }
            ClockGroup(vm, settings)
        }
        InputKind.File -> SettingsGroup("Recording") {
            SettingsRow(
                "File",
                "A WAV or FLAC recording, played at its own speed through the same path as the microphone.",
                first = true,
            ) {
                WordButton(settings.fileName.ifEmpty { "Choose a File…" }, { pick.launch(arrayOf("audio/*", "application/octet-stream")) })
            }
        }
        InputKind.Demo -> DemoGroup(vm, settings)
    }
}

/** What the Clock Error row under the field says: its title, the line under it, and whether to warn. */
internal data class ClockRow(val title: String, val caption: String?, val warn: Boolean)

/**
 * The row for the Clock Error [typed], as core [checked] it (null where it is no number), and the
 * correction [inUse], the one saved. Text that is not a number, or a figure core refuses, changes
 * nothing, so the row says which correction is still in use: it said "No Correction" while the one
 * saved before went on correcting the rates (DECISIONS 82).
 */
internal fun clockRow(typed: String, checked: Checked?, inUse: Double?): ClockRow {
    val still = inUse?.let { String.format(Locale.ROOT, "The correction in use is still %s ppm.", it) }
        ?: "No correction is in use."
    return when {
        typed.isBlank() -> ClockRow("No Correction", null, false)
        checked == null -> ClockRow("Not a Number", still, true)
        checked.ok -> ClockRow(
            checked.words?.replaceFirstChar { it.uppercase() } ?: "Correction Set",
            checked.rateSPerDay?.let {
                String.format(Locale.ROOT, "Moves every rate by %+.2f s/d.", -it).replace('-', '−')
            },
            false,
        )
        else -> ClockRow(checked.why?.replaceFirstChar { it.uppercase() } ?: "Not a Clock Error", still, true)
    }
}

/**
 * The line under Clock Error: whose clock it is, then what to type. That is the microphone picked
 * ([deviceKey]), else the one Android routed the last take to ([heardName]), else the first it
 * routes one to (DECISIONS 68).
 */
internal fun clockCaption(deviceKey: String, heardName: String): String {
    val whose = when {
        deviceKey.isNotEmpty() -> "How fast this input's own clock runs"
        heardName.isNotEmpty() -> "How fast the clock of $heardName, the microphone Android picked last, runs"
        else -> "How fast the clock of the microphone Android picks runs, kept for the first one it picks"
    }
    return "$whose, in parts per million (negative if slow). Empty leaves the rate on the input's clock; the Rate " +
        "card says which, and for which microphone a correction was typed. Two USB microphones of one model " +
        "share one correction, as the tablet cannot tell them apart, though each has its own clock: type the " +
        "one in use. A tablet's own clock is not steady enough to measure it."
}

/** The input clock's known error: typed, checked by core, and said in core's words. */
@Composable
private fun ClockGroup(vm: BenchViewModel, settings: AppSettings) {
    val p = LocalPalette.current
    // The microphone picked, or the one Android routed the last take to (DECISIONS 68).
    val key = settings.clockKey()
    val saved = settings.clockPpm[key]
    var text by remember(key) { mutableStateOf(saved?.toString().orEmpty()) }
    val checked = remember(text) { text.trim().toDoubleOrNull()?.let(::checkClockPpm) }
    SettingsGroup("Input Clock") {
        SettingsRow(
            "Clock Error",
            clockCaption(settings.deviceKey, settings.heardName),
            first = true,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(
                    text,
                    { typed ->
                        text = typed
                        val v = typed.trim().toDoubleOrNull()
                        when {
                            typed.isBlank() -> vm.setClockPpm(null)
                            v != null && checkClockPpm(v).ok -> vm.setClockPpm(v)
                        }
                    },
                    Modifier.width(120.dp),
                    placeholder = "Not Known",
                    number = true,
                )
                Spacer(Modifier.width(8.dp))
                Txt("ppm", Type.unit())
            }
        }
        // What core makes of the figure typed, or why it will not take it, and what is in use then.
        val row = clockRow(text, checked, saved)
        SettingsRow(row.title, row.caption) {
            if (row.warn) Icon(Icons.warning, p.text, size = 18.dp)
        }
    }
}

/**
 * The synthetic watch's rate as its field and its menu write it: zero, and a rate that rounds to it from
 * either side, with no sign (DECISIONS 134).
 */
internal fun demoRateText(sPerDay: Double): String {
    val whole = String.format(Locale.ROOT, "%+.0f", sPerDay)
    return if (whole.drop(1) == "0") "0 s/d" else whole.replace('-', '−') + " s/d"
}

/** The synthetic watch: what it is set to, which is what the cards should then read. */
@Composable
private fun DemoGroup(vm: BenchViewModel, settings: AppSettings) {
    val core = vm.core
    val demo = settings.demo
    SettingsGroup("Demo Watch") {
        SettingsRow(
            "Synthetic Watch",
            "Core's own synthetic watch, played through the same path as the microphone. Not a measurement of anything.",
            first = true,
        ) {}
        MenuRow(
            label = "Beat Rate",
            caption = null,
            value = "${demo.bph} bph",
            items = core.standardBph.map { MenuItem(it, "$it bph") },
            current = demo.bph,
            onPick = { v -> vm.update { it.copy(demo = it.demo.copy(bph = v)) } },
            width = 170.dp,
        )
        MenuRow(
            label = "Rate",
            caption = null,
            value = demoRateText(demo.rateSPerDay),
            items = listOf(-60.0, -20.0, -5.0, 0.0, 5.0, 20.0, 60.0).map { MenuItem(it, demoRateText(it)) },
            current = demo.rateSPerDay,
            onPick = { v -> vm.update { it.copy(demo = it.demo.copy(rateSPerDay = v)) } },
            width = 170.dp,
        )
        MenuRow(
            label = "Amplitude",
            caption = null,
            value = degrees(demo.amplitudeDeg),
            items = listOf(180.0, 220.0, 250.0, 270.0, 290.0, 310.0).map { MenuItem(it, degrees(it)) },
            current = demo.amplitudeDeg,
            onPick = { v -> vm.update { it.copy(demo = it.demo.copy(amplitudeDeg = v)) } },
            width = 170.dp,
        )
        MenuRow(
            label = "Beat Error",
            caption = null,
            value = String.format(Locale.ROOT, "%.1f ms", demo.beatErrorMs),
            items = listOf(0.0, 0.2, 0.4, 0.8, 1.5).map { MenuItem(it, String.format(Locale.ROOT, "%.1f ms", it)) },
            current = demo.beatErrorMs,
            onPick = { v -> vm.update { it.copy(demo = it.demo.copy(beatErrorMs = v)) } },
            width = 170.dp,
        )
    }
}

@Composable
private fun DisplaySection(vm: BenchViewModel, settings: AppSettings) {
    SettingsGroup("Bench") {
        SettingsRow(
            "Plain Bench",
            "The three readings large, over a Paper Strip the full width of the screen: for regulating a " +
                "watch at a workbench. Off, the bench has every pane, as Open Timegrapher's.",
            first = true,
        ) {
            Switch(settings.plainBench, { v -> vm.update { it.copy(plainBench = v) } })
        }
        SettingsRow(
            "Trend Under Each Reading",
            "A small line under the rate, the amplitude and the beat error, showing how each has moved.",
        ) {
            Switch(settings.readingTrends, { v -> vm.update { it.copy(readingTrends = v) } })
        }
    }
    SettingsGroup("Appearance") {
        SettingsRowUnder("Theme", "Dark suits a bench lamp; Light suits daylight.", first = true) {
            Segmented(
                options = ThemeChoice.entries.map { it to it.label },
                selected = settings.theme,
                onSelect = { v -> vm.update { it.copy(theme = v) } },
                modifier = Modifier.fillMaxWidth(),
                equal = true,
            )
        }
        SettingsRowUnder("Text Size", "Makes every word and figure larger.") {
            Segmented(
                options = listOf(1.0f to "Standard", 1.15f to "Large", 1.3f to "Larger"),
                selected = settings.textScale,
                onSelect = { v -> vm.update { it.copy(textScale = v) } },
                modifier = Modifier.fillMaxWidth(),
                equal = true,
            )
        }
    }
    SettingsGroup("Screen") {
        SettingsRow(
            "Keep the Screen On",
            "While a take is listening, the tablet does not sleep. Off, a microphone's take is still heard with the screen off.",
            first = true,
        ) {
            Switch(settings.keepScreenOn, { v -> vm.update { it.copy(keepScreenOn = v) } })
        }
        SettingsRow("Stay in Landscape", "The bench is laid out wide. Off lets the tablet turn it.") {
            Switch(settings.lockLandscape, { v -> vm.update { it.copy(lockLandscape = v) } })
        }
    }
}

@Composable
private fun PaperStripSection(vm: BenchViewModel, settings: AppSettings) {
    val plain = { v: Double -> if (v % 1.0 == 0.0) v.toInt().toString() else v.toString() }
    SettingsGroup("Paper Strip") {
        MenuRow(
            label = "Width",
            caption = "How many milliseconds early or late the strip shows either side of its centre line.",
            value = "±${plain(settings.stripHalfWidthMs)} ms",
            items = listOf(1.0, 2.5, 5.0, 10.0, 20.0, 50.0, 62.5, 100.0, 250.0).map { MenuItem(it, "±${plain(it)} ms") },
            current = settings.stripHalfWidthMs,
            onPick = { v -> vm.update { it.copy(stripHalfWidthMs = v) } },
            first = true,
            width = 150.dp,
        )
        MenuRow(
            label = "Length",
            caption = "How many seconds of beats the strip shows.",
            value = Native.durationText(vm.stripSeconds(settings)),
            items = listOf(10.0, 30.0, 60.0, 300.0).map { MenuItem(it, Native.durationText(it)) },
            current = vm.stripSeconds(settings),
            onPick = vm::setStripSpan,
            width = 150.dp,
        )
        SettingsRow("Direction", "Across: time runs left to right. Down: the paper runs down the screen.") {
            Segmented(
                options = listOf(false to "Down", true to "Across"),
                selected = settings.stripAcross,
                onSelect = { v -> vm.update { it.copy(stripAcross = v) } },
            )
        }
        SettingsRow(
            "Keep the Paper Still",
            "The trace is drawn across the paper and, at its end, starts again from the first edge over the one " +
                "before, as on a bench timegrapher. Off, the paper runs and the newest beats stay at its edge.",
        ) {
            Switch(settings.stripStill, { v -> vm.update { it.copy(stripStill = v) } })
        }
        SettingsRow(
            "Rows the Beat Error Apart",
            "The row of Tick dots and the row of Tock dots are set where each side's unlock came, so the gap " +
                "between them is the Beat Error card's figure, as a bench timegrapher draws it. They are set " +
                "by the middle of the last four minutes' readings, so they hold still. Off, each dot " +
                "is at its beat, nearer the drop, as Open Timegrapher's strip draws it.",
        ) {
            Switch(settings.stripRowsAtUnlock, { v -> vm.update { it.copy(stripRowsAtUnlock = v) } })
        }
        SettingsRow(
            "A Line Through Each Row",
            "Draws a line through the middle of each row's beats, two seconds either side, with the beats " +
                "themselves faint behind it, so the two rows read as two clean lines. Off, only the beats.",
        ) {
            Switch(settings.stripLines, { v -> vm.update { it.copy(stripLines = v) } })
        }
        SettingsRow(
            "Draw Beat by Beat",
            "While listening, a pen moves steadily a moment behind the sound and draws each beat as it " +
                "passes. Off, the beats of each half second come onto the paper together.",
        ) {
            Switch(settings.stripSmooth, { v -> vm.update { it.copy(stripSmooth = v) } })
        }
        SettingsRow("Rate Line", "Draws the line a watch at the rate shown would draw through the beats.") {
            Switch(settings.rateLine, { v -> vm.update { it.copy(rateLine = v) } })
        }
    }
    SettingsGroup("Draw Over the Strip") {
        SettingsRow("Rate", "The rate as a line over the beats, on its own scale.", first = true) {
            Switch(settings.overlayRate, { v -> vm.update { it.copy(overlayRate = v) } })
        }
        SettingsRow("Amplitude", "The amplitude as a line over the beats, on its own scale.") {
            Switch(settings.overlayAmplitude, { v -> vm.update { it.copy(overlayAmplitude = v) } })
        }
        SettingsRow("Beat Error", "The beat error from the unlock and from the drop, as lines over the beats.") {
            Switch(settings.overlayBeatError, { v -> vm.update { it.copy(overlayBeatError = v) } })
        }
    }
}

@Composable
private fun TakesSection(vm: BenchViewModel, settings: AppSettings) {
    SettingsGroup("Takes") {
        SettingsRow(
            "Keep Each Take",
            "What the microphone hears is kept as a take: its sound as FLAC and its settings, in a folder " +
                "Open Timegrapher on a computer can open.",
            first = true,
        ) {
            Switch(settings.saveTakes, { v -> vm.update { it.copy(saveTakes = v) } })
        }
        SettingsRowUnder("Kept In", "The app's own folder on the tablet. The Takes pane shares a take or saves a copy elsewhere.") {
            Txt(vm.takesDir.absolutePath, Type.small(), color = LocalPalette.current.text)
        }
    }
}

/** A text the app carries, to be read in it: a licence, or the notices of the libraries built in. */
private enum class Carried(val title: String, val asset: String) {
    Gpl("GNU General Public License, Version 3", "licenses/GPL-3.0.txt"),
    InterLicence("SIL Open Font License 1.1", "licenses/Inter-OFL.txt"),
    ThirdParty("Open-Source Licences", "licenses/THIRD-PARTY.txt"),
}

/**
 * One of the app's texts on a sheet of its own. They are written for a
 * fixed-width page, so they are set in one, and paragraph by paragraph, so
 * the longest (the libraries' licences, some 4,700 lines) is laid out only
 * as far as it is read.
 */
@Composable
private fun CarriedText(which: Carried, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val paragraphs by produceState<List<String>>(emptyList(), which) {
        value = withContext(Dispatchers.IO) {
            try {
                context.assets.open(which.asset).bufferedReader().use { it.readText() }
                    .replace("\r\n", "\n")
                    .split(Regex("\n{2,}"))
                    .filter { it.isNotBlank() }
            } catch (e: IOException) {
                listOf("This text could not be read from the app: ${e.message ?: "no reason given"}.")
            }
        }
    }
    val style = Type.small().copy(fontFamily = FontFamily.Monospace, color = LocalPalette.current.text)
    Sheet(which.title, onDismiss, maxWidth = 820.dp) {
        LazyColumn(
            Modifier.fillMaxWidth().height(560.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(paragraphs) { Txt(it, style) }
        }
    }
}

/** The commit this copy was built from, as About says it. */
private fun builtFrom(): String = when {
    BuildConfig.GIT_COMMIT.isBlank() -> "built from source with no commit recorded"
    BuildConfig.GIT_DIRTY -> "built from commit ${BuildConfig.GIT_COMMIT} with changes not committed"
    else -> "built from commit ${BuildConfig.GIT_COMMIT}"
}

/** Open a web address in whatever the tablet opens one with. With nothing that does, the row still says the address. */
private fun openInBrowser(context: Context, address: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
    }
}

@Composable
private fun AboutSection(vm: BenchViewModel) {
    val core = vm.core.core
    val context = LocalContext.current
    var reading by remember { mutableStateOf<Carried?>(null) }
    SettingsGroup("This App") {
        SettingsRow("Tablet Timegrapher", "Version ${BuildConfig.VERSION_NAME}, ${builtFrom()}", first = true) {}
        if (BuildConfig.COPYRIGHT.isNotBlank()) {
            SettingsRow("Copyright", "${BuildConfig.COPYRIGHT}, for the app's own code. The core it is built on is credited below.") {}
        }
        if (BuildConfig.SOURCE_URL.isNotBlank()) {
            SettingsRow("Source", "${BuildConfig.SOURCE_URL}\nThe commit above is the source this copy was built from.") {
                WordButton("Open", { openInBrowser(context, BuildConfig.SOURCE_URL) })
            }
        }
        SettingsRow(
            "Based on Open Timegrapher",
            "Every measurement is made by timegrapher-core, the core of Open Timegrapher by Peter Hudson and " +
                "its contributors, used unchanged. This app is not an Open Timegrapher release.",
        ) {}
        SettingsRow("Core", "${core.name} ${core.version}, commit ${core.commit.take(12)}\n${core.repository}") {}
    }
    SettingsGroup("Licences") {
        SettingsRow(
            "GNU General Public License, Version 3 or Later",
            "This app is free software, with no warranty. You may pass it on under this licence, and its source " +
                "goes with it.",
            first = true,
        ) { WordButton("Read", { reading = Carried.Gpl }) }
        SettingsRow(
            "Inter",
            "The app's typeface, by Rasmus Andersson and the Inter Project Authors, under the SIL Open Font " +
                "License 1.1, in the copies Open Timegrapher ships.",
        ) { WordButton("Read", { reading = Carried.InterLicence }) }
        SettingsRow(
            "Open-Source Licences",
            "The libraries built into this app, each with the licence it comes under.",
        ) { WordButton("Read", { reading = Carried.ThirdParty }) }
    }
    reading?.let { CarriedText(it) { reading = null } }
}
