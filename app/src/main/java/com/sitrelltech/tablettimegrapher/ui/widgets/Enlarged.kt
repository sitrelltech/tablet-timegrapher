// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** How many times larger than the rest of the bench its content is drawn. */
val LocalEnlarged = compositionLocalOf { 1f }

/**
 * Its content drawn [by] times larger, words, figures and lines alike: the
 * plain bench's readings, to be read from across a workbench.
 */
@Composable
fun Enlarged(by: Float, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(d.density * by, d.fontScale),
        LocalEnlarged provides LocalEnlarged.current * by,
        content = content,
    )
}

/** Back at the bench's own size: what opens from an enlarged card is read close to. */
@Composable
fun Unenlarged(content: @Composable () -> Unit) {
    val by = LocalEnlarged.current
    if (by == 1f) {
        content()
        return
    }
    val d = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(d.density / by, d.fontScale),
        LocalEnlarged provides 1f,
        content = content,
    )
}
