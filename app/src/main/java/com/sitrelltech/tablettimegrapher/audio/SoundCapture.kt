// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.audio

/**
 * Where a microphone's take reads its sound from: Android's microphone ([MicCapture]), or, in a test,
 * a stand-in that plays a watch at a microphone's pace. [open] first, to learn what was opened; then
 * [start], once something is ready to take the blocks; [stop] lets it go.
 */
interface SoundCapture {
    /** Open the input. Throws with the reason when it cannot be opened. */
    fun open(): MicCapture.Opened

    /**
     * Start reading: each block to [onBlock] (floating point) or [onShortBlock] (16-bit), on the
     * reader's own thread; [onRouted] before the first, naming the microphone heard (its key, its
     * name, whether it plugs in); [onRerouted] should it move to another; [onError] should it stop.
     */
    fun start(
        onBlock: (FloatArray, Int) -> Unit,
        onShortBlock: (ShortArray, Int) -> Unit,
        onError: (String) -> Unit,
        onRouted: (String, String, Boolean) -> Unit = { _, _, _ -> },
        onRerouted: (String, String, Boolean) -> Unit = { _, _, _ -> },
    )

    /** Stop reading and let the input go. Waits for the reader's last block. */
    fun stop()
}
