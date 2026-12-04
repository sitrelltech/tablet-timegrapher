// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sitrelltech.tablettimegrapher.core.Pose
import kotlin.math.cos
import kotlin.math.sin

/**
 * The watch as it lies in a position, drawn small in the position's teal.
 * Standing, it is seen from the dial, turned so the hour named is at the
 * top; lying, it is seen from above, the dial for dial up and the case
 * back for dial down. Which face, which hour and where the crown sits are
 * core's (`pose`), so the drawing can't disagree with the stand.
 */
@Composable
fun PositionGlyph(pose: Pose, color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) {
        val c = center
        val r = this.size.minDimension * 0.34f
        val line = 1.5.dp.toPx()

        /** A point [radius] from the centre, [deg] clockwise from the top of the drawing. */
        fun at(deg: Double, radius: Float): Offset {
            val a = Math.toRadians(deg)
            return Offset(c.x + radius * sin(a).toFloat(), c.y - radius * cos(a).toFloat())
        }
        val lying = pose.topDeg == null
        // Lying flat, the watch is seen from above and a little towards you: its circle flattens.
        scale(1f, if (lying) 0.66f else 1f, pivot = c) {
            // The crown first, so the case's line sits over its root.
            drawLine(color, at(pose.crownDeg, r + 0.5f), at(pose.crownDeg, r + 3.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
            drawCircle(color, r, c, style = Stroke(line))
            if (pose.face == "back") {
                // The case back: a plain inner ring, no dial.
                drawCircle(color, r * 0.55f, c, style = Stroke(line * 0.8f))
            } else {
                // The dial, turned so the hour at the top is up: 12H sits that far back round.
                val twelve = -(pose.topDeg ?: 0.0)
                drawLine(color, at(twelve, r * 0.58f), at(twelve, r * 0.92f), line * 1.4f, StrokeCap.Round)
                for (hour in listOf(90.0, 180.0, 270.0)) {
                    drawLine(color, at(twelve + hour, r * 0.78f), at(twelve + hour, r * 0.92f), line * 0.8f, StrokeCap.Round)
                }
                // Hands at ten past ten, as a watch is drawn.
                drawLine(color, c, at(twelve + 305.0, r * 0.45f), line, StrokeCap.Round)
                drawLine(color, c, at(twelve + 60.0, r * 0.62f), line, StrokeCap.Round)
            }
        }
    }
}
