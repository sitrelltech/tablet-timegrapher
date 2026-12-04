package org.example.timegrapher.ui.bench

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.example.timegrapher.core.Fact
import org.example.timegrapher.core.Phase
import org.example.timegrapher.core.PositionDoc
import org.example.timegrapher.core.Snapshot
import org.example.timegrapher.core.Words
import org.example.timegrapher.ui.theme.Dimens
import org.example.timegrapher.ui.theme.LocalPalette
import org.example.timegrapher.ui.theme.LocalTextScale
import org.example.timegrapher.ui.theme.Type
import org.example.timegrapher.ui.widgets.Card
import org.example.timegrapher.ui.widgets.Chip
import org.example.timegrapher.ui.widgets.Icon
import org.example.timegrapher.ui.widgets.Icons
import org.example.timegrapher.ui.widgets.MenuField
import org.example.timegrapher.ui.widgets.Popover
import org.example.timegrapher.ui.widgets.Txt
import org.example.timegrapher.ui.widgets.chipWords

/** A pop-up's place: [dp] below the top of the thing that opened it. */
@Composable
internal fun below(dp: Dp): IntOffset = with(LocalDensity.current) { IntOffset(0, dp.roundToPx()) }

/** The three rows every readings card has, 8 apart: title, figure, controls. */
internal val TitleRow = 22.dp
internal val FigureRow = 48.dp
internal val ControlsRow = Dimens.control

/** How wide a card's sparkline is: the last minute, at the right of its controls row. */
internal val SparkWidth = 76.dp

/** A readings card's height at every width, whatever it shows. */
val ReadingsCardHeight = TitleRow + FigureRow + ControlsRow + Dimens.gap8 * 2 + Dimens.cardPadding * 2

/**
 * A readings card: a title row (caption, then whatever sits at its right),
 * a figure row and a controls row. One height for all of them, so nothing
 * moves when a figure comes or goes.
 */
@Composable
fun ReadingsCard(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
    figure: @Composable () -> Unit,
    controls: @Composable () -> Unit,
) {
    Card(modifier.height(ReadingsCardHeight)) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.gap8)) {
            Row(
                Modifier.fillMaxWidth().height(TitleRow),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Txt(title, Type.caption(), maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.weight(1f))
                trailing()
            }
            Box(Modifier.fillMaxWidth().height(FigureRow), contentAlignment = Alignment.CenterStart) { figure() }
            Box(Modifier.fillMaxWidth().height(ControlsRow), contentAlignment = Alignment.CenterStart) { controls() }
        }
    }
}

/** A line of text that shrinks to stay on one line inside its room. */
@Composable
internal fun FittedText(text: String, style: TextStyle, modifier: Modifier = Modifier, minSize: Float = 12f) {
    val scale = LocalTextScale.current
    BasicText(
        text = text,
        style = style,
        modifier = modifier,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        autoSize = TextAutoSize.StepBased(
            minFontSize = (minSize * scale).sp,
            maxFontSize = style.fontSize,
            stepSize = 1.sp,
        ),
    )
}

/**
 * A card's figure with its ± and unit on its baseline, or, while there is
 * no figure, the words core gives for why: pressing them gives core's
 * sentence. With neither, a dash.
 */
@Composable
private fun FigureOrWait(
    figure: String?,
    pm: String?,
    unit: String,
    wait: Words?,
    greyed: Boolean = false,
) {
    val p = LocalPalette.current
    when {
        figure != null -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            FittedText(
                figure,
                Type.figure(34f).copy(color = if (greyed) p.textSecondary else p.text),
                Modifier.weight(1f, fill = false).alignByBaseline(),
                minSize = 20f,
            )
            val tail = buildString {
                if (pm != null) append(" ± ").append(pm)
                if (unit.isNotEmpty()) {
                    // A unit already on the ± (the degree sign) is not said twice.
                    if (pm == null || !pm.endsWith(unit)) append(' ').append(unit)
                }
            }.trimEnd()
            if (tail.isNotEmpty()) {
                Txt(
                    tail,
                    Type.unit(),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.alignByBaseline().padding(start = 2.dp),
                )
            }
        }
        wait != null -> {
            var open by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(remember { MutableInteractionSource() }, indication = null) { open = true },
                contentAlignment = Alignment.CenterStart,
            ) {
                FittedText(
                    wait.title,
                    Type.heading().copy(color = p.textSecondary, fontWeight = FontWeight.SemiBold),
                    Modifier.fillMaxWidth(),
                    minSize = 11f,
                )
                if (open) Popover(wait.title, wait.text.split("\n\n"), { open = false }, IntOffset(0, 120))
            }
        }
        else -> Txt("—", Type.figure(34f), color = p.textTertiary)
    }
}

/**
 * What limits a reading, in a chip at the right of its card's title: the
 * first limit's words and how many more. Pressing it gives every sentence.
 */
@Composable
internal fun LimitsChip(title: String, limits: List<Fact>, bare: Boolean = false) {
    if (limits.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val first = chipWords(limits.first().shorter.lastOrNull() ?: limits.first().short)
    val words = when {
        bare -> ""
        limits.size == 1 -> first
        else -> "$first +${limits.size - 1}"
    }
    Box {
        Chip(words, { open = true }, warning = bare)
        if (open) Popover(title, limits.map { it.long }, { open = false }, below(28.dp))
    }
}

/** The last minute of a card's figure, drawn small in the reading's colour. */
@Composable
internal fun Sparkline(
    times: List<Double>,
    values: List<Double?>,
    spanS: Double,
    color: Color,
    leastSpan: Double,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        if (times.isEmpty()) return@Canvas
        val end = times.last()
        val start = end - spanS
        val seen = values.filterNotNull()
        if (seen.isEmpty()) return@Canvas
        // Room above and below, and never a scale so fine that noise fills the card.
        val mid = (seen.max() + seen.min()) / 2
        val half = maxOf((seen.max() - seen.min()) / 2 * 1.15, leastSpan / 2)
        val (lo, hi) = (mid - half) to (mid + half)
        val inset = 3.dp.toPx()
        fun x(t: Double) = ((t - start) / spanS).toFloat() * size.width
        fun y(v: Double) = inset + (1f - ((v - lo) / (hi - lo)).toFloat()) * (size.height - 2 * inset)
        val path = Path()
        var pen = false
        var last: Offset? = null
        for (i in times.indices) {
            val v = values.getOrNull(i)
            if (v == null || times[i] < start) {
                pen = false
                continue
            }
            val at = Offset(x(times[i]), y(v))
            if (pen) path.lineTo(at.x, at.y) else path.moveTo(at.x, at.y)
            pen = true
            last = at
        }
        drawPath(path, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        last?.let { drawCircle(color, 2.5.dp.toPx(), it) }
    }
}

/** Small grey words under a figure that open core's sentence when pressed. */
@Composable
private fun PressableNote(text: String, title: String, lines: List<String>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Txt(
            text,
            Type.small(),
            maxLines = 2,
            modifier = Modifier.clickable(remember { MutableInteractionSource() }, indication = null) { open = true },
        )
        if (open) Popover(title, lines, { open = false }, below(24.dp))
    }
}

@Composable
fun RateCard(snapshot: Snapshot?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val card = snapshot?.cards?.rate
    ReadingsCard(
        title = "Rate",
        modifier = modifier,
        trailing = { LimitsChip("Rate", card?.chips.orEmpty()) },
        figure = { FigureOrWait(card?.figure, card?.pm, card?.unit ?: "s/d", card?.wait ?: notListening(snapshot)) },
        controls = {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                val clock = card?.clock
                if (clock != null) {
                    PressableNote(chipWords(clock.short), "Rate", listOf(clock.long), Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                snapshot?.spark?.let { s ->
                    Sparkline(s.t, s.rate, s.spanS, p.rate, 2.0, Modifier.width(SparkWidth).fillMaxHeight())
                }
            }
        },
    )
}

@Composable
fun AmplitudeCard(snapshot: Snapshot?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val card = snapshot?.cards?.amplitude
    ReadingsCard(
        title = "Amplitude",
        modifier = modifier,
        trailing = { LimitsChip("Amplitude", card?.chips.orEmpty()) },
        // The degree sign is part of the figure and of its ±, so no unit follows.
        figure = { FigureOrWait(card?.figure, card?.pm, "", card?.wait ?: notListening(snapshot)) },
        controls = {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                val (tick, tock) = card?.tick to card?.tock
                if (tick != null && tock != null) {
                    // Each side's own amplitude, in its side's colour's words.
                    Column(Modifier.weight(1f)) {
                        Txt("Tick $tick", Type.small(), color = p.ink(p.tick), maxLines = 1)
                        Txt("Tock $tock", Type.small(), color = p.ink(p.tock), maxLines = 1)
                    }
                    Spacer(Modifier.width(8.dp))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                snapshot?.spark?.let { s ->
                    Sparkline(s.t, s.amplitude, s.spanS, p.amplitude, 4.0, Modifier.width(SparkWidth).fillMaxHeight())
                }
            }
        },
    )
}

@Composable
fun BeatErrorCard(snapshot: Snapshot?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val card = snapshot?.cards?.beatError
    ReadingsCard(
        title = "Beat Error",
        modifier = modifier,
        trailing = { LimitsChip("Beat Error", card?.chips.orEmpty()) },
        figure = {
            FigureOrWait(card?.figure, card?.pm, card?.unit ?: "ms", card?.wait ?: notListening(snapshot), card?.greyed == true)
        },
        controls = {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                // Which event the figure was timed from, as core names it.
                val label = card?.sourceLabel
                if (card?.figure != null && label != null) {
                    val from = label.removePrefix("Beat Error ").replaceFirstChar { it.uppercase() }
                    Txt(from, Type.small(), maxLines = 2, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                snapshot?.spark?.let { s ->
                    Sparkline(s.t, s.beatError, s.spanS, p.beatError, 0.1, Modifier.width(SparkWidth).fillMaxHeight())
                }
            }
        },
    )
}

/** With no take on the bench the cards say so, in core's words. */
@Composable
private fun notListening(snapshot: Snapshot?): Words? {
    if (snapshot != null) return null
    val words = org.example.timegrapher.core.CoreInfo.instance.words
    return Words(words["not_listening"] ?: "Not Listening", words["not_listening_text"].orEmpty())
}

/**
 * Where the watch lies. The six positions are one press each; the one in
 * use is lit in the position's teal. Its name in words is in the title row.
 */
@Composable
fun PositionCard(
    positions: List<PositionDoc>,
    current: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val now = positions.firstOrNull { it.code == current }
    Card(modifier.height(ReadingsCardHeight)) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.gap8)) {
            Row(Modifier.fillMaxWidth().height(TitleRow), verticalAlignment = Alignment.CenterVertically) {
                Txt("Position", Type.caption(), maxLines = 1)
                Spacer(Modifier.weight(1f))
                Txt(now?.name.orEmpty(), Type.caption(), color = p.text, maxLines = 1)
            }
            // Two rows of three, each button big enough for a finger.
            val rows = positions.chunked(3)
            Column(
                Modifier.fillMaxWidth().height(FigureRow + Dimens.gap8 + ControlsRow),
                verticalArrangement = Arrangement.spacedBy(Dimens.gap8),
            ) {
                for (row in rows) {
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(Dimens.gap8)) {
                        for (pos in row) {
                            val on = pos.code == current
                            val source = remember { MutableInteractionSource() }
                            val pressed by source.collectIsPressedAsState()
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(Dimens.controlRadius))
                                    .background(
                                        when {
                                            on -> p.positions
                                            pressed -> p.controlActive
                                            else -> p.control
                                        },
                                    )
                                    .semantics { contentDescription = pos.label }
                                    .clickable(source, indication = null, role = Role.RadioButton) {
                                        if (!on) onPick(pos.code)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Txt(
                                    pos.code,
                                    Type.body().copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
                                    // Words on solid teal are dark in both themes.
                                    color = if (on) Color(0xFF1D1D1F) else p.textSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The calibre, its lift angle and its beat rate: what the readings are
 * worked out with. Each field's menu is drawn by its caller, under it.
 */
@Composable
fun CalibreCard(
    calibre: String,
    liftText: String,
    rateText: String,
    onCalibre: () -> Unit,
    onLift: () -> Unit,
    onRate: () -> Unit,
    modifier: Modifier = Modifier,
    calibreMenu: @Composable () -> Unit = {},
    liftMenu: @Composable () -> Unit = {},
    rateMenu: @Composable () -> Unit = {},
) {
    ReadingsCard(
        title = "Calibre",
        modifier = modifier,
        figure = {
            Box(Modifier.fillMaxWidth()) {
                MenuField(calibre.ifEmpty { "Not Set" }, onCalibre, Modifier.fillMaxWidth())
                calibreMenu()
            }
        },
        controls = {
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.gap8)) {
                Box(Modifier.width(98.dp)) {
                    MenuField(liftText, onLift, Modifier.fillMaxWidth(), label = "Lift")
                    liftMenu()
                }
                Box(Modifier.weight(1f)) {
                    MenuField(rateText, onRate, Modifier.fillMaxWidth())
                    rateMenu()
                }
            }
        },
    )
}

/** Listen and Stop, how long the take has run, and what the figures are averaged over. */
@Composable
fun ListenCard(
    phase: Phase,
    elapsed: String,
    state: String,
    averageText: String,
    onToggle: () -> Unit,
    onAverage: () -> Unit,
    modifier: Modifier = Modifier,
    averageMenu: @Composable () -> Unit = {},
) {
    val p = LocalPalette.current
    val running = phase == Phase.Listening
    val busy = phase == Phase.Starting || phase == Phase.Stopping
    ReadingsCard(
        title = "Listen",
        modifier = modifier,
        figure = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val source = remember { MutableInteractionSource() }
                val pressed by source.collectIsPressedAsState()
                // Listen is the bench's one default command: it is the blue button.
                Box(
                    Modifier
                        .size(FigureRow)
                        .alpha(if (busy) 0.5f else 1f)
                        .clip(RoundedCornerShape(Dimens.controlRadius))
                        .background(if (pressed) p.accent.copy(alpha = 0.8f) else p.accent)
                        .semantics { contentDescription = if (running) "Stop" else "Listen" }
                        .clickable(source, indication = null, enabled = !busy, role = Role.Button, onClick = onToggle),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (running) Icons.stop else Icons.play, p.onAccent, size = 28.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Txt(elapsed, Type.figure(22f), maxLines = 1)
                    Txt(state, Type.small(), maxLines = 1)
                }
            }
        },
        controls = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("Average Over", Type.secondary(), maxLines = 1, softWrap = false)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    MenuField(averageText, onAverage, Modifier.fillMaxWidth())
                    averageMenu()
                }
            }
        },
    )
}
