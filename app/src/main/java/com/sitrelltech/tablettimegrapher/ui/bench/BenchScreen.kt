// SPDX-License-Identifier: GPL-3.0-or-later
//
// The lift angles the lift menus offer (`LiftPresets`) are Open
// Timegrapher's desktop app's (`crates/timegrapher-app/src/app.rs`,
// `LIFTS`, at commit 736b0295b3d8; GPL-3.0-or-later, by Peter Hudson and
// its contributors), typed in here on 2026-12-04. NOTICE.md lists what was
// taken.

package com.sitrelltech.tablettimegrapher.ui.bench

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sitrelltech.tablettimegrapher.BenchViewModel
import com.sitrelltech.tablettimegrapher.core.Checked
import com.sitrelltech.tablettimegrapher.core.Given
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.SnapshotParts
import com.sitrelltech.tablettimegrapher.core.calibreDetail
import com.sitrelltech.tablettimegrapher.core.checkBph
import com.sitrelltech.tablettimegrapher.core.checkLift
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.Lower
import com.sitrelltech.tablettimegrapher.settings.Pane
import com.sitrelltech.tablettimegrapher.ui.settings.CalibreMenu
import com.sitrelltech.tablettimegrapher.ui.settings.SettingsSheet
import com.sitrelltech.tablettimegrapher.ui.settings.TypedValueSheet
import com.sitrelltech.tablettimegrapher.ui.theme.Dimens
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.LocalTextScale
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import com.sitrelltech.tablettimegrapher.ui.widgets.Card
import com.sitrelltech.tablettimegrapher.ui.widgets.Enlarged
import com.sitrelltech.tablettimegrapher.ui.widgets.IconButton
import com.sitrelltech.tablettimegrapher.ui.widgets.Icons
import com.sitrelltech.tablettimegrapher.ui.widgets.MenuItem
import com.sitrelltech.tablettimegrapher.ui.widgets.PopupMenu
import com.sitrelltech.tablettimegrapher.ui.widgets.Sheet
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolSeparator
import com.sitrelltech.tablettimegrapher.ui.widgets.Txt
import com.sitrelltech.tablettimegrapher.ui.widgets.WordButton

/** An angle as it is written: whole degrees without a decimal. */
internal fun degrees(v: Double): String =
    (if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()) + "°"

/** The usual lift angles the lift menus offer, on the Calibre card and in Settings, as the desktop app offers them. */
internal val LiftPresets = listOf(44.0, 49.0, 50.0, 52.0, 53.0, 55.0)

/** The beat rate menus' first item where the calibre has a rate of its own: the card's and Settings' (DECISIONS 98). */
internal fun calibreRateLabel(bph: Int): String = "The Calibre's, $bph bph"

/** The lift menus' first item: the calibre's own lift, or core's default where it has none. */
internal fun calibreLiftLabel(own: Double?, defaultDeg: Double): String =
    if (own != null) "The Calibre's, ${degrees(own)}" else "Default, ${degrees(defaultDeg)}"

/**
 * What the sheet Back opens while a take is heard says of the take: that it is kept in Takes, or why
 * Save would not keep it ([saveRefused]), or else to press Save. It went by [kept] alone, and told an
 * opened take, the demo watch and a file played to press Save, which keeps none of them
 * (DECISIONS 195).
 */
internal fun leaveKeptWords(kept: Boolean, saveRefused: String?): String =
    if (kept) "It is kept in Takes." else saveRefused ?: "It is not kept: press Save first to keep it."

/** The most the plain bench's readings are enlarged by, where the width has room for more. */
private const val PLAIN_READINGS = 1.5f

/** What can lie over the bench, one at a time. */
private enum class Over { Settings, TypeLift, TypeRate, StopTest, Leave }

/** The menus that drop from the cards' fields, one at a time. */
private enum class Menu { Calibre, Lift, Rate, Average }

/**
 * The bench: one top row, the readings cards, the pane under them and one
 * status line, as Open Timegrapher's bench is laid out, with controls
 * sized for a finger.
 *
 * The plain bench, which the app starts with, is for a workbench where a
 * watch is being regulated: Listen, Calibre and the three readings, large,
 * in one row, over the Paper Strip the full width of the screen. It has no
 * Position card. Every pane is one press away.
 */
@Composable
fun BenchScreen(vm: BenchViewModel, onListen: (test: Boolean) -> Unit) {
    val p = LocalPalette.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val snapshot by vm.engine.snapshot.collectAsStateWithLifecycle()
    val phase by vm.engine.phase.collectAsStateWithLifecycle()
    val problem by vm.engine.problem.collectAsStateWithLifecycle()
    val note by vm.engine.note.collectAsStateWithLifecycle()
    val opened by vm.engine.opened.collectAsStateWithLifecycle()
    val kept by vm.kept.collectAsStateWithLifecycle()
    val profiles by vm.engine.profiles.collectAsStateWithLifecycle()
    val scope by vm.engine.scope.collectAsStateWithLifecycle()
    val positions by vm.engine.positions.collectAsStateWithLifecycle()
    // A take opened from Takes, while it is the one on the bench.
    val openedTake by vm.openedTake.collectAsStateWithLifecycle()
    val opening = openedTake?.takeIf { snapshot?.source?.kind == "take" }
    var over by remember { mutableStateOf<Over?>(null) }
    val plain = settings.plainBench
    LaunchedEffect(settings.pane, plain) { vm.engine.showPositions(!plain && settings.pane == Pane.PositionsTest) }
    // Of the snapshot's parts drawn only by a pane or a switch, those on show now are asked for.
    val stripShown = plain || settings.pane == Pane.PaperStrip
    val parts = (if (!plain && settings.pane == Pane.Charts) SnapshotParts.TREND else 0) or
        (if (settings.readingTrends) SnapshotParts.SPARK else 0) or
        (if (stripShown && settings.rateLine) SnapshotParts.READING else 0) or
        (if (stripShown && settings.overlayRate) SnapshotParts.OVERLAY_RATE else 0) or
        (if (stripShown && settings.overlayAmplitude) SnapshotParts.OVERLAY_AMPLITUDE else 0) or
        (if (stripShown && settings.overlayBeatError) SnapshotParts.OVERLAY_BEAT_ERROR else 0)
    LaunchedEffect(parts) { vm.engine.showParts(parts) }
    // Stop asks first while a Positions Test runs: what it keeps is said in core's words.
    val test = snapshot?.test?.takeIf { it.running && phase == Phase.Listening }
    val onToggle = {
        when {
            test != null -> over = Over.StopTest
            phase == Phase.Listening -> vm.stop()
            else -> onListen(false)
        }
    }
    // Back while a take is heard asks first: the app can't listen once it is left, and a take not
    // stopped in it was lost before.
    val activity = LocalActivity.current
    BackHandler(enabled = phase == Phase.Listening || phase == Phase.Starting) { over = Over.Leave }

    // The sound panes sit under the Paper Strip; core is asked for them only while they show.
    val lower = if (!plain && settings.pane == Pane.PaperStrip) settings.lower else Lower.None
    val scopeSpan = settings.scopeSpan.ifEmpty { vm.core.scope.span }
    val scopeRing = settings.scopeRing.takeIf { it > 0 } ?: vm.core.scope.ring
    LaunchedEffect(lower, settings.profileDecibels, scopeSpan, scopeRing) {
        vm.engine.show(
            profile = lower == Lower.Profile,
            scope = lower == Lower.Scope,
            decibels = settings.profileDecibels,
            span = scopeSpan,
            ring = scopeRing,
        )
    }

    Column(Modifier.fillMaxSize().background(p.window).safeDrawingPadding()) {
        TopRow(
            plain = plain,
            onPlain = { on -> vm.update { it.copy(plainBench = on) } },
            pane = settings.pane,
            lower = lower,
            onPane = { pane -> vm.update { it.copy(pane = pane) } },
            // A sound pane's icon shows it under the strip, or puts it away again.
            onLower = { which ->
                vm.update { it.copy(pane = Pane.PaperStrip, lower = if (lower == which) Lower.None else which) }
            },
            onSettings = { over = Over.Settings },
        )
        if (plain) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Dimens.gap12)) {
                ReadingsCards(
                    vm, settings, snapshot, phase, kept, onToggle,
                    onTypeLift = { over = Over.TypeLift },
                    onTypeRate = { over = Over.TypeRate },
                    openingOf = opening?.lengthText,
                    plain = { m -> Card(m, padding = 0.dp) { PlainStrip(vm, settings, snapshot) } },
                )
            }
        } else Column(
            Modifier.weight(1f).padding(horizontal = Dimens.gap12),
            verticalArrangement = Arrangement.spacedBy(Dimens.gap12),
        ) {
            ReadingsCards(
                vm, settings, snapshot, phase, kept, onToggle,
                onTypeLift = { over = Over.TypeLift },
                onTypeRate = { over = Over.TypeRate },
                openingOf = opening?.lengthText,
            )
            Card(Modifier.fillMaxWidth().weight(if (lower == Lower.None) 1f else 1.15f), padding = 0.dp) {
                PaneBody(vm, settings, snapshot, phase, opened, positions, onStartTest = { onListen(true) })
            }
            if (lower != Lower.None) {
                Card(Modifier.fillMaxWidth().weight(1f), padding = 0.dp) {
                    SoundPane(
                        lower = lower,
                        onLower = { which -> vm.update { it.copy(lower = which) } },
                        profiles = profiles,
                        scope = scope,
                        snapshot = snapshot,
                        settings = settings.copy(scopeSpan = scopeSpan, scopeRing = scopeRing),
                        onSettings = vm::update,
                        choices = vm.core.scope,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        StatusBar(
            settings, snapshot, phase, problem, opened, kept,
            onDismissProblem = { vm.engine.clearProblem() },
            openingOf = opening?.lengthText,
            keptFigures = opening?.figures,
            note = note,
            onDismissNote = { vm.engine.dismissNote() },
        )
    }

    when (over) {
        Over.Settings -> SettingsSheet(vm, onDismiss = { over = null })
        Over.TypeLift -> TypedValueSheet(
            title = "Lift Angle",
            caption = "The angle the balance turns through while the escapement acts on it, in degrees. " +
                "Every amplitude is worked out from it.",
            unit = "°",
            initial = benchGiven(snapshot, settings).liftDeg?.let { degrees(it).removeSuffix("°") }.orEmpty(),
            check = { typed -> typed.toDoubleOrNull()?.let(::checkLift) ?: Checked(false, vm.core.liftRangeText) },
            onSave = { checked -> checked.liftDeg?.let { vm.pickLift(it) } },
            onDismiss = { over = null },
        )
        Over.TypeRate -> TypedValueSheet(
            title = "Beat Rate",
            caption = "Beats per hour, for a watch whose rate is not in the list.",
            unit = "bph",
            initial = benchGiven(snapshot, settings).bph?.toString().orEmpty(),
            check = ::checkBph,
            onSave = { checked -> checked.bph?.let { vm.pickBph(it) } },
            onDismiss = { over = null },
        )
        Over.StopTest -> {
            if (test == null) {
                over = null
            } else {
                Sheet(
                    title = test.stopQuestion,
                    onDismiss = { over = null },
                    maxWidth = 600.dp,
                    buttons = {
                        WordButton("Stop Test", {
                            over = null
                            vm.stop()
                        })
                        WordButton("Keep Measuring", { over = null }, primary = true)
                    },
                ) {
                    Txt(test.stopText, Type.body(), modifier = Modifier.padding(20.dp))
                }
            }
        }
        Over.Leave -> {
            if (phase != Phase.Listening && phase != Phase.Starting) {
                over = null
            } else {
                Sheet(
                    title = "Stop the Take and Leave?",
                    onDismiss = { over = null },
                    maxWidth = 600.dp,
                    buttons = {
                        WordButton("Stop and Leave", {
                            over = null
                            vm.stop()
                            activity?.finish()
                        })
                        WordButton("Keep Listening", { over = null }, primary = true)
                    },
                ) {
                    Txt(
                        "The app can't listen once it is left, so the take stops here. " +
                            leaveKeptWords(kept, vm.saveRefused(phase)),
                        Type.body(),
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        }
        null -> {}
    }
}

/**
 * The top row: the pane icons, each lit while its pane is on show, and the
 * Settings gear at the far right. The plain bench has no panes to pick: its
 * row offers them all back instead.
 */
@Composable
private fun TopRow(
    plain: Boolean,
    onPlain: (Boolean) -> Unit,
    pane: Pane,
    lower: Lower,
    onPane: (Pane) -> Unit,
    onLower: (Lower) -> Unit,
    onSettings: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().height(Dimens.topRow).padding(horizontal = Dimens.gap12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt("Bench", Type.heading(), modifier = Modifier.padding(start = 4.dp, end = 12.dp))
        if (plain) {
            Spacer(Modifier.weight(1f))
            WordButton("All Panes", { onPlain(false) })
            ToolSeparator()
            IconButton(Icons.settings, "Settings", onSettings)
            return@Row
        }
        ToolSeparator()
        IconButton(Icons.paperStrip, Pane.PaperStrip.title, { onPane(Pane.PaperStrip) }, lit = pane == Pane.PaperStrip)
        IconButton(Icons.profile, Lower.Profile.title, { onLower(Lower.Profile) }, lit = lower == Lower.Profile)
        IconButton(Icons.scope, Lower.Scope.title, { onLower(Lower.Scope) }, lit = lower == Lower.Scope)
        ToolSeparator()
        Txt("Analysis", Type.small(), color = p.textTertiary, modifier = Modifier.padding(horizontal = 6.dp))
        IconButton(Icons.charts, Pane.Charts.title, { onPane(Pane.Charts) }, lit = pane == Pane.Charts)
        IconButton(Icons.microphone, Pane.Signal.title, { onPane(Pane.Signal) }, lit = pane == Pane.Signal)
        ToolSeparator()
        Txt("Tests", Type.small(), color = p.textTertiary, modifier = Modifier.padding(horizontal = 6.dp))
        IconButton(Icons.positions, Pane.PositionsTest.title, { onPane(Pane.PositionsTest) }, lit = pane == Pane.PositionsTest)
        ToolSeparator()
        IconButton(Icons.takes, Pane.Takes.title, { onPane(Pane.Takes) }, lit = pane == Pane.Takes)
        Spacer(Modifier.weight(1f))
        WordButton("Plain Bench", { onPlain(true) })
        ToolSeparator()
        IconButton(Icons.settings, "Settings", onSettings)
    }
}

/**
 * What the take's state reads on the Listen card and in the status line. A kept take being opened
 * says how long it is ([openingOf]): it is heard again through the analysis, which on the tablet
 * takes in a few seconds of sound a second, so a long take takes a while.
 */
internal fun listenWords(phase: Phase, snapshot: Snapshot?, openingOf: String? = null): String = when (phase) {
    Phase.Idle -> "Not Started"
    Phase.Starting -> "Starting"
    Phase.Listening -> if (openingOf.isNullOrEmpty()) "Listening" else "Opening, of $openingOf"
    Phase.Stopping -> "Stopping"
    Phase.Stopped -> when {
        snapshot == null -> "Not Started"
        // An opened take read whole again at a beat rate picked (DECISIONS 106).
        snapshot.beingRead -> "Reading Again"
        else -> "Stopped"
    }
}

/**
 * The Listen card's time heard: how much of the take is heard, and while an opened take is read whole,
 * how far the read has got. Read whole again, the strip and the charts keep the take on show, read
 * before, whose length is not how far the read again has got (DECISIONS 116).
 */
internal fun listenHeard(snapshot: Snapshot?): String = snapshot?.readText ?: snapshot?.recordedText ?: "0:00"

/**
 * Whether the bench's cards go in one row at [width]: where all of them fit at the text size they are
 * drawn at, the app's Text Size times Android's own font size. The row went by the app's alone, so at
 * the Fire's Large font size a rate lost its decimal (DECISIONS 97).
 */
internal fun oneRow(width: Dp, textScale: Float, fontScale: Float): Boolean = width >= 1180.dp * textScale * fontScale

/**
 * The Calibre card's beat rate menu: none set first, then the rate Auto found to hold, the standard
 * rates, and Other. [table] is the calibre's own rate, [found] what Auto heard, [set] the rate the
 * take is read at, [typed] one given by hand. A rate typed off the standard ones heads the list, so
 * the rate in use is ticked, as the desktop app's menu has it (#2224).
 */
internal fun rateMenuItems(
    table: Int?,
    found: Int?,
    set: Int?,
    autoText: String?,
    standard: List<Int>,
    typed: Int? = null,
): List<MenuItem<Int?>> =
    buildList {
        if (typed != null && typed !in standard) add(MenuItem<Int?>(typed, "$typed bph"))
        // None set: with a calibre that has a rate of its own, its rate, named as Settings names it.
        // It said "Auto" there, and gave the calibre's rate, never one heard (DECISIONS 98).
        if (table != null) {
            add(MenuItem<Int?>(null, calibreRateLabel(table), "The rate of the calibre picked."))
        } else {
            add(MenuItem<Int?>(null, "Auto", autoText ?: "The beat rate is heard from the watch."))
        }
        // Once Auto has found the rate, it can be held, so noise can't move it.
        if (set == null && found != null) add(MenuItem<Int?>(found, "Hold $found bph", separated = true))
        standard.forEachIndexed { i, b -> add(MenuItem<Int?>(b, "$b bph", separated = i == 0)) }
        add(MenuItem<Int?>(-1, "Other…", separated = true))
    }

/**
 * What the take on the bench is read with, as given: its own calibre, beat rate and lift, an opened
 * take's not Settings'. With no take, what Settings would start one with (DECISIONS 85).
 */
internal fun benchGiven(snapshot: Snapshot?, settings: AppSettings): Given =
    snapshot?.given ?: Given(settings.calibre, settings.bph, settings.liftDeg)

/**
 * The position the Position card shows, and whether it only shows it. As the desktop app's card, it
 * sets none while a Positions Test runs, which sets them itself, nor on a take opened from Takes, whose
 * positions are its history, and it shows that take's (DECISIONS 179). A take heard here and
 * stopped can still be set: the position picked is the next take's (DECISIONS 52). Until a take's
 * first snapshot comes, the snapshot is the last take's, and the card went by it: the take is known
 * then by the kind the engine noted as it began, [noted], and shows the position it begins in, the
 * one picked or, opened from Takes, the first it was heard in, [openedFrom] (DECISIONS 202).
 */
internal fun positionShown(
    phase: Phase,
    snapshot: Snapshot?,
    picked: String,
    noted: String? = null,
    openedFrom: String? = null,
): Pair<String, Boolean> {
    if (noted != null) return if (noted == "take") (openedFrom ?: picked) to true else picked to false
    val locked = snapshot?.test?.running == true || snapshot?.source?.kind == "take"
    // While a take is heard, or one opened is on show, the position it is in; otherwise the one picked for the next take.
    val shown = if (phase == Phase.Listening || locked) snapshot?.position?.code ?: picked else picked
    return shown to locked
}

/**
 * The six readings cards: Position, Calibre, Listen, Rate, Amplitude, Beat
 * Error. With [plain], the whole plain bench: Listen, Calibre and the three
 * readings enlarged in one row, and under them what [plain] draws.
 */
@Composable
private fun ReadingsCards(
    vm: BenchViewModel,
    settings: AppSettings,
    snapshot: Snapshot?,
    phase: Phase,
    kept: Boolean,
    onToggle: () -> Unit,
    onTypeLift: () -> Unit,
    onTypeRate: () -> Unit,
    plain: (@Composable (Modifier) -> Unit)? = null,
    /** A take opened from Takes and still on the bench: its length, said while it is opened. */
    openingOf: String? = null,
) {
    val core = vm.core
    // The small line under each reading, where Settings asks for it.
    val trend = settings.readingTrends
    var menu by remember { mutableStateOf<Menu?>(null) }
    val close = { menu = null }
    val under = below(Dimens.control + 4.dp)

    // The take on the bench is shown, and its menus start, by what it is read with: an opened take's
    // own, not Settings' (DECISIONS 85). With no take, what a take would start with.
    val given = benchGiven(snapshot, settings)
    val detail = remember(given.calibre) { calibreDetail(given.calibre) }
    val lift = snapshot?.cards?.lift?.deg
        ?: given.liftDeg ?: detail?.liftDeg ?: core.defaultLiftDeg
    val rate = snapshot?.cards?.beatRate
    val set = if (snapshot != null) rate?.set else given.bph ?: detail?.bph
    val rateText = when {
        set != null -> "$set bph"
        rate?.autoFigure != null -> "Auto ${rate.autoFigure}"
        else -> "Auto"
    }
    val average = core.averages.firstOrNull { it.s == vm.averageS }?.text ?: Native.durationText(vm.averageS)
    val elapsed = vm.listenTime(snapshot, phase)

    // The six positions in the order the desktop's Position card has them.
    val positions = remember(core) {
        val order = listOf("DU", "DD", "CU", "CD", "CL", "CR")
        core.positions.sortedBy { order.indexOf(it.code).let { i -> if (i < 0) order.size else i } }
    }

    // The position the take is in, or the one picked for the next take; not set here during a test or on an opened take.
    // In a take's first moments, by the kind the engine noted as it began, and an opened take's first
    // position as Takes lists it (DECISIONS 202).
    val (shownPosition, positionLocked) = positionShown(
        phase,
        snapshot,
        settings.position,
        noted = vm.engine.kindBeforeSnapshot,
        openedFrom = vm.openedTake.value?.let { it.positions.firstOrNull() ?: it.position },
    )

    @Composable
    fun position(m: Modifier) =
        PositionCard(positions, shownPosition, vm::setPosition, m, names = settings.positionNames, locked = positionLocked)

    @Composable
    fun calibre(m: Modifier) = CalibreCard(
        calibre = snapshot?.calibre ?: detail?.name ?: given.calibre,
        liftText = degrees(lift),
        rateText = rateText,
        onCalibre = { menu = Menu.Calibre },
        onLift = { menu = Menu.Lift },
        onRate = { menu = Menu.Rate },
        modifier = m,
        calibreMenu = {
            if (menu == Menu.Calibre) {
                CalibreMenu(current = given.calibre, onPick = vm::pickCalibre, onDismiss = close, offset = under)
            }
        },
        liftMenu = {
            if (menu == Menu.Lift) {
                // The calibre's own lift, or core's default, comes first; then the usual angles.
                val first = calibreLiftLabel(detail?.liftDeg, core.defaultLiftDeg)
                val items = listOf(MenuItem<Double?>(null, first, detail?.liftDefaultWhy?.replaceFirstChar { it.uppercase() })) +
                    LiftPresets.map { MenuItem<Double?>(it, degrees(it)) } +
                    MenuItem<Double?>(Double.NaN, "Other…", separated = true)
                PopupMenu(
                    items = items,
                    current = given.liftDeg,
                    onPick = { picked -> if (picked != null && picked.isNaN()) onTypeLift() else vm.pickLift(picked) },
                    onDismiss = close,
                    offset = under,
                    minWidth = 220.dp,
                )
            }
        },
        rateMenu = {
            if (menu == Menu.Rate) {
                val items = rateMenuItems(
                    table = detail?.bph,
                    found = rate?.autoFigure?.toIntOrNull(),
                    set = set,
                    autoText = rate?.autoText,
                    standard = core.standardBph,
                    typed = given.bph,
                )
                PopupMenu(
                    items = items,
                    // The rate given to the take: none where it is the calibre's, which ticks that item.
                    current = if (detail?.bph != null) given.bph else set,
                    onPick = { picked -> if (picked == -1) onTypeRate() else vm.pickBph(picked) },
                    onDismiss = close,
                    offset = under,
                    minWidth = 240.dp,
                )
            }
        },
    )

    @Composable
    fun listen(m: Modifier) = ListenCard(
        phase = phase,
        elapsed = elapsed,
        state = listenWords(phase, snapshot, openingOf),
        averageText = average,
        onToggle = onToggle,
        onAverage = { menu = Menu.Average },
        modifier = m,
        // A microphone's take is lit from its start, by the kind noted until its first snapshot names
        // its folder (DECISIONS 200).
        kept = kept && (vm.engine.kindBeforeSnapshot == "microphone" || snapshot?.status?.takeDir != null),
        saveRefused = vm.saveRefused(phase),
        onSave = vm::keepTake,
        averageMenu = {
            if (menu == Menu.Average) {
                PopupMenu(
                    items = core.averages.map { MenuItem(it.s, it.text) },
                    current = vm.averageS,
                    onPick = vm::setAverage,
                    onDismiss = close,
                    offset = under,
                    minWidth = 140.dp,
                )
            }
        },
    )

    if (plain != null) {
        val gap = Arrangement.spacedBy(Dimens.gap12)
        // The size the cards' text is drawn at: the app's Text Size and Android's own font size.
        val fontScale = LocalDensity.current.fontScale
        val scale = LocalTextScale.current * fontScale
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth
            val readings: @Composable (Float) -> Unit = { by ->
                Enlarged(by) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.gap12 / by)) {
                        RateCard(snapshot, Modifier.weight(1f), trend)
                        AmplitudeCard(snapshot, Modifier.weight(1f), trend)
                        BeatErrorCard(snapshot, Modifier.weight(1f), trend)
                    }
                }
            }
            Column(Modifier.fillMaxSize(), verticalArrangement = gap) {
                if (oneRow(wide, LocalTextScale.current, fontScale)) {
                    // One row: Listen and Calibre at their own size, and the readings as large
                    // as the rest of the width has room for, all of one height.
                    val beside = (204.dp + 264.dp) * scale
                    val by = ((wide - beside - Dimens.gap12 * 4) / 3 / (178.dp * scale)).coerceIn(1f, PLAIN_READINGS)
                    Row(horizontalArrangement = gap) {
                        listen(Modifier.width(204.dp * scale).height(ReadingsCardHeight * by))
                        calibre(Modifier.width(264.dp * scale).height(ReadingsCardHeight * by))
                        Box(Modifier.weight(1f)) { readings(by) }
                    }
                } else {
                    // A narrower tablet: the settings above, the readings below.
                    Row(horizontalArrangement = gap) {
                        listen(Modifier.weight(1f))
                        calibre(Modifier.weight(1.2f))
                    }
                    readings(((wide - Dimens.gap12 * 2) / 3 / (178.dp * scale)).coerceIn(1f, PLAIN_READINGS))
                }
                // The Paper Strip, the full width of the bench.
                plain(Modifier.fillMaxWidth().weight(1f))
            }
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = Arrangement.spacedBy(Dimens.gap12)
        // Larger text needs wider cards: the one row only where all six still fit.
        val fontScale = LocalDensity.current.fontScale
        val scale = LocalTextScale.current * fontScale
        if (oneRow(maxWidth, LocalTextScale.current, fontScale)) {
            Row(horizontalArrangement = gap) {
                position(Modifier.width(198.dp * scale))
                calibre(Modifier.width(264.dp * scale))
                listen(Modifier.width(204.dp * scale))
                RateCard(snapshot, Modifier.weight(1f), trend)
                AmplitudeCard(snapshot, Modifier.weight(1f), trend)
                BeatErrorCard(snapshot, Modifier.weight(1f), trend)
            }
        } else {
            // A narrower tablet: the settings above, the readings below.
            Column(verticalArrangement = gap) {
                Row(horizontalArrangement = gap) {
                    position(Modifier.weight(1f))
                    calibre(Modifier.weight(1.2f))
                    listen(Modifier.weight(1f))
                }
                Row(horizontalArrangement = gap) {
                    RateCard(snapshot, Modifier.weight(1f), trend)
                    AmplitudeCard(snapshot, Modifier.weight(1f), trend)
                    BeatErrorCard(snapshot, Modifier.weight(1f), trend)
                }
            }
        }
    }
}
