// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Keeps the kept takes' hours as FLAC, after Stop rather than in it. Stop closes a take's last hour
 * as a WAV at once (it waited minutes on the tablet for that hour to be encoded), and a kept take's
 * WAV hours are turned into FLAC here, one take at a time, by core (`recorder::keep_saved_as_flac_unless`,
 * each hour checked sample for sample before its WAV goes). While a take is heard or opened the
 * analysis has the processor: keeping stops before its next hour, and goes on after the next Stop.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object FlacKeeper {
    private val work = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + CoroutineExceptionHandler { _, _ -> },
    )

    /** Stop before the next hour: a take is about to be heard. */
    fun pause() {
        Native.stopKeepingAsFlac(true)
    }

    /** Keep as FLAC every take in [takesDir] still holding an hour as a WAV, unless paused first. */
    fun keepPending(takesDir: File) {
        Native.stopKeepingAsFlac(false)
        work.launch {
            val held = try {
                BridgeJson.decodeFromString<List<String>>(Native.holdingWav(takesDir.absolutePath))
            } catch (_: IllegalStateException) {
                emptyList()
            } catch (_: IllegalArgumentException) {
                emptyList()
            }
            for (take in held) {
                try {
                    Native.keepAsFlac(take)
                } catch (_: IllegalStateException) {
                    // A take that can't be kept as FLAC stays as it was, whole, and opens as it is.
                }
            }
        }
    }
}
