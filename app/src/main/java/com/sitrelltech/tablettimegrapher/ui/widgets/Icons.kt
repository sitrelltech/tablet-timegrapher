// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sitrelltech.tablettimegrapher.core.CoreInfo
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * An icon drawn on a 24 by 24 grid with round strokes, the way core's own
 * icons are written: a few `<path>` and `<circle>` elements, stroked in the
 * current colour unless they say `fill="currentColor"`.
 *
 * The three readings' icons (the hare, the swing and the seesaw) and the
 * "i" are core's drawings, read from core so they are the same lines the
 * desktop app draws. The rest are this app's own, in the same hand.
 */
class TgIcon(private val body: String) {
    private class Part(val path: Path, val fill: Boolean, val stroke: Boolean, val dash: FloatArray?)

    private val parts: List<Part> by lazy { parse(body) }

    fun draw(scope: DrawScope, color: Color, strokeWidth: Float) = with(scope) {
        val unit = size.minDimension / GRID
        scale(unit, unit, pivot = Offset.Zero) {
            for (p in parts) {
                if (p.fill) drawPath(p.path, color)
                if (p.stroke) {
                    drawPath(
                        p.path,
                        color,
                        style = Stroke(
                            width = strokeWidth,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = p.dash?.let { PathEffect.dashPathEffect(it) },
                        ),
                    )
                }
            }
        }
    }

    companion object {
        const val GRID = 24f
        private val element = Regex("""<(path|circle)\b([^>]*?)/?>""")
        private val attribute = Regex("""([\w-]+)="([^"]*)"""")

        private fun parse(body: String): List<Part> = element.findAll(body).map { m ->
            val attrs = attribute.findAll(m.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] }
            val path = when (m.groupValues[1]) {
                "circle" -> {
                    val cx = attrs.getValue("cx").toFloat()
                    val cy = attrs.getValue("cy").toFloat()
                    val r = attrs.getValue("r").toFloat()
                    Path().apply { addOval(Rect(cx - r, cy - r, cx + r, cy + r)) }
                }
                else -> PathParser().parsePathString(attrs.getValue("d")).toPath()
            }
            Part(
                path = path,
                fill = attrs["fill"] == "currentColor",
                stroke = attrs["stroke"] != "none",
                dash = attrs["stroke-dasharray"]?.trim()?.split(Regex("[ ,]+"))?.map { it.toFloat() }?.toFloatArray(),
            )
        }.toList()
    }
}

/** Draws [icon] in [tint] at [size]. An icon is always part of something to press. */
@Composable
fun Icon(icon: TgIcon, tint: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) { icon.draw(this, tint, Icons.strokeWidth) }
}

object Icons {
    private val core get() = CoreInfo.instance.icons

    /** The line width core's drawings are designed with, in grid units. */
    val strokeWidth: Float get() = core.width

    // Core's drawings: one drawing for every surface.
    val rate: TgIcon by lazy { TgIcon(core.rate) }
    val amplitude: TgIcon by lazy { TgIcon(core.amplitude) }
    val beatError: TgIcon by lazy { TgIcon(core.beatError) }
    val info: TgIcon by lazy { TgIcon(core.info) }

    // This app's own, on the same grid.
    val play = TgIcon("""<path d="M8.5 5.6v12.8a.6.6 0 0 0 .9.5l10.4-6.4a.6.6 0 0 0 0-1L9.4 5.1a.6.6 0 0 0-.9.5z" fill="currentColor" stroke="none"/>""")
    val stop = TgIcon("""<path d="M7.6 6.5h8.8a1.1 1.1 0 0 1 1.1 1.1v8.8a1.1 1.1 0 0 1-1.1 1.1H7.6a1.1 1.1 0 0 1-1.1-1.1V7.6a1.1 1.1 0 0 1 1.1-1.1z" fill="currentColor" stroke="none"/>""")
    val dropDown = TgIcon("""<path d="M7 9.6h10l-5 5.8z" fill="currentColor" stroke="none"/>""")
    val check = TgIcon("""<path d="M5.5 12.6l4.2 4.2 8.8-9.6"/>""")
    val close = TgIcon("""<path d="M6.5 6.5l11 11M17.5 6.5l-11 11"/>""")
    val back = TgIcon("""<path d="M14.5 5.5l-6.5 6.5 6.5 6.5"/>""")
    val plus = TgIcon("""<path d="M12 5.5v13M5.5 12h13"/>""")
    val search = TgIcon("""<circle cx="10.8" cy="10.8" r="5.8"/><path d="M15.2 15.2l4.6 4.6"/>""")
    val clear = TgIcon("""<circle cx="12" cy="12" r="8"/><path d="M9.2 9.2l5.6 5.6M14.8 9.2l-5.6 5.6"/>""")
    val save = TgIcon("""<path d="M5.5 4.5h10.7L19.5 7.8V19a.5.5 0 0 1-.5.5H5.5A.5.5 0 0 1 5 19V5a.5.5 0 0 1 .5-.5z"/><path d="M8.2 4.5v4.4h6.6V4.5M8 19.5v-5.8h8v5.8"/>""")
    val copy = TgIcon("""<path d="M9 8.5h9.5a.5.5 0 0 1 .5.5v10a.5.5 0 0 1-.5.5H9a.5.5 0 0 1-.5-.5V9a.5.5 0 0 1 .5-.5z"/><path d="M15.5 8.5V5a.5.5 0 0 0-.5-.5H5.5A.5.5 0 0 0 5 5v10a.5.5 0 0 0 .5.5h3"/>""")
    val export = TgIcon("""<path d="M12 14.5V3.8M8.3 7.3L12 3.6l3.7 3.7"/><path d="M7.5 10.5h-2v9h13v-9h-2"/>""")
    val trash = TgIcon("""<path d="M5 7h14M9.5 7V5h5v2M7 7l.8 12.2h8.4L17 7M10 10.5v5.5M14 10.5v5.5"/>""")
    val warning = TgIcon("""<path d="M12 4.5l8.5 14.5h-17z"/><path d="M12 10v4.2"/><circle cx="12" cy="16.4" r=".7" fill="currentColor" stroke="none"/>""")
    val centre = TgIcon("""<path d="M4 12h16"/><path d="M12 4v4.5M12 15.5V20"/><path d="M9.4 6.2L12 8.8l2.6-2.6M9.4 17.8L12 15.2l2.6 2.6"/>""")
    val rateLine = TgIcon("""<path d="M4.5 17.5L19.5 6.5"/><circle cx="7" cy="12" r="1.1" fill="currentColor" stroke="none"/><circle cx="12" cy="15.5" r="1.1" fill="currentColor" stroke="none"/><circle cx="16" cy="12.5" r="1.1" fill="currentColor" stroke="none"/>""")

    // The Tick Tock Profile's marks.
    val edges = TgIcon("""<path d="M8.5 4.5h7M12 4.5v15M9.2 13.2h5.6"/>""")
    val sounds = TgIcon("""<circle cx="12" cy="8.6" r="3.8"/><path d="M12 12.6v7.4" stroke-dasharray="1.4 2.4"/>""")
    val sharedClock = TgIcon("""<circle cx="12" cy="12" r="7.2"/><path d="M12 7.6V12l3 1.8"/>""")

    // The panes.
    val readings = TgIcon("""<path d="M4 16.8a8 8 0 0 1 16 0"/><path d="M12 16.8l3.8-5.6"/><circle cx="12" cy="16.8" r="1" fill="currentColor" stroke="none"/>""")
    val paperStrip = TgIcon("""<path d="M3.5 5.5h17v13h-17z"/><circle cx="7" cy="14.5" r="1" fill="currentColor" stroke="none"/><circle cx="10.3" cy="13.2" r="1" fill="currentColor" stroke="none"/><circle cx="13.6" cy="11.9" r="1" fill="currentColor" stroke="none"/><circle cx="16.9" cy="10.6" r="1" fill="currentColor" stroke="none"/><circle cx="8.6" cy="11" r="1" fill="currentColor" stroke="none"/><circle cx="11.9" cy="9.7" r="1" fill="currentColor" stroke="none"/><circle cx="15.2" cy="8.4" r="1" fill="currentColor" stroke="none"/>""")
    val profile = TgIcon("""<path d="M3 17.5h6.6c1.4 0 1.7-10 3.2-10s1.5 6.4 2.7 6.4 1.3 3.6 2.6 3.6H21"/><path d="M12.8 3.5v2"/>""")
    val scope = TgIcon("""<path d="M3.5 5.5h17v13h-17z"/><path d="M6 12h2.6l1.2-3.4 1.9 7 1.7-5.2 1 1.6H18"/>""")
    val charts = TgIcon("""<path d="M4.5 4.5v15h15"/><path d="M7 15l3.4-4 3 2.4 5-6.4"/>""")
    val positions = TgIcon("""<circle cx="12" cy="12" r="6.2"/><path d="M18.2 12h2.3M12 8.4V12l2.5 1.6"/><path d="M12 3.2v1.4M12 19.4v1.4"/>""")
    val microphone = TgIcon("""<path d="M12 3.5a2.6 2.6 0 0 0-2.6 2.6v5.4a2.6 2.6 0 0 0 5.2 0V6.1A2.6 2.6 0 0 0 12 3.5z"/><path d="M6.5 11.2a5.5 5.5 0 0 0 11 0M12 16.7v3.3M9 20h6"/>""")
    val takes = TgIcon("""<path d="M3.8 6.9V18a.7.7 0 0 0 .7.7h15a.7.7 0 0 0 .7-.7V8.7a.7.7 0 0 0-.7-.7h-7.3L10.4 6H4.5a.7.7 0 0 0-.7.9z"/>""")
    val display = TgIcon("""<path d="M3.5 5.5h17v11h-17z"/><path d="M9 19.5h6M12 16.5v3"/>""")
    val watch = TgIcon("""<circle cx="12" cy="12" r="5.6"/><path d="M9.6 6.9l.6-3.4h3.6l.6 3.4M9.6 17.1l.6 3.4h3.6l.6-3.4M12 9.4V12l1.8 1.2"/>""")
    val timer = TgIcon("""<circle cx="12" cy="13" r="6.8"/><path d="M12 9.2V13l2.6 1.7M9.8 3.5h4.4M12 3.5v2.7"/>""")
    val about = info

    /** A gear: eight teeth round a ring, with its hub. */
    val settings: TgIcon by lazy {
        val teeth = 8
        val (outer, root) = 9.3 to 7.1
        val d = StringBuilder()
        for (k in 0 until teeth) {
            val a = 2 * PI * k / teeth
            val half = PI / teeth
            // Each tooth: up its flank, across its tip, down the other flank.
            val pts = listOf(
                root to a - half * 0.62,
                outer to a - half * 0.38,
                outer to a + half * 0.38,
                root to a + half * 0.62,
            )
            for ((i, p) in pts.withIndex()) {
                val (r, t) = p
                val x = 12 + r * cos(t)
                val y = 12 + r * sin(t)
                d.append(if (k == 0 && i == 0) "M" else "L")
                d.append(String.format(Locale.ROOT, "%.2f %.2f", x, y))
            }
        }
        d.append("Z")
        TgIcon("""<path d="$d"/><circle cx="12" cy="12" r="3.1"/>""")
    }
}
