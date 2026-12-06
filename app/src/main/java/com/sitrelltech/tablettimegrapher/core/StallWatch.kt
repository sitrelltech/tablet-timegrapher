// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

/**
 * Whether a microphone's sound has stopped coming with no error from Android (DECISIONS 70): told
 * the seconds of sound taken in at each look, and when, it says when they have stood still for
 * [afterMs] once sound has begun. Core finds a gap only when the sound comes back; until then the
 * bench showed its last figures and said nothing.
 */
class StallWatch(private val afterMs: Long = STALL_MS) {
    private var heard = -1.0
    private var since = 0L

    fun stalled(seconds: Double, nowMs: Long): Boolean {
        if (seconds != heard) {
            heard = seconds
            since = nowMs
            return false
        }
        return seconds > 0 && nowMs - since >= afterMs
    }

    companion object {
        /** How long a microphone may send nothing before it is said, ms. */
        const val STALL_MS = 5_000L

        /** What the status line says meanwhile. */
        const val TEXT = "The microphone has sent no sound for 5 s or more. The take goes on when it comes back."
    }
}
