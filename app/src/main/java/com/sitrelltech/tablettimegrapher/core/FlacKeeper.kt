// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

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

    /** Moved on by each pause: keeping begun before one never goes on after it. */
    private val pauses = AtomicInteger(0)

    /**
     * Held while a take's hours are kept as FLAC. Share, Save a Copy and Delete hold it too, so
     * none of them reads or deletes a take while one of its hours is being converted.
     */
    private val converting = Mutex()

    /** Whether a take is being heard or opened on the bench: no keeping then. */
    @Volatile var busy: () -> Boolean = { false }

    /** Held from Listen or Open being pressed until the take's Stop: no keeping meanwhile. */
    @Volatile private var holding = false

    /** Hold keeping from now until [release]: a take is about to be heard or opened. */
    fun hold() {
        holding = true
        pause()
    }

    /** The take is over: keeping may go on. */
    fun release() {
        holding = false
    }

    /**
     * Stop before the next hour: a take is about to be heard. Core asks before each hour, so an
     * hour already being converted is finished first (DECISIONS 49).
     */
    fun pause() {
        pauses.incrementAndGet()
        Native.stopKeepingAsFlac(true)
    }

    /** Keep as FLAC every take in [takesDir] still holding an hour as a WAV, unless paused since. */
    fun keepPending(takesDir: File) {
        val mine = pauses.get()
        work.launch {
            val held = try {
                BridgeJson.decodeFromString<List<String>>(Native.holdingWav(takesDir.absolutePath))
            } catch (_: IllegalStateException) {
                emptyList()
            } catch (_: IllegalArgumentException) {
                emptyList()
            }
            for (take in held) {
                if (pauses.get() != mine || holding || Engine.recordingNow() || busy()) return@launch
                converting.withLock {
                    Native.stopKeepingAsFlac(false)
                    // A pause between the look above and now stands.
                    if (pauses.get() != mine) {
                        Native.stopKeepingAsFlac(true)
                        return@withLock
                    }
                    try {
                        Native.keepAsFlac(take)
                    } catch (_: IllegalStateException) {
                        // A take that can't be kept as FLAC stays as it was, whole, and opens as it is.
                    }
                }
            }
        }
    }

    /**
     * Run [block] with no take's hours being converted: keeping is paused, the hour under way is
     * finished first, and keeping goes on after. For Share, Save a Copy and Delete.
     */
    suspend fun <T> whileStill(takesDir: File, block: suspend () -> T): T {
        pause()
        try {
            return converting.withLock { block() }
        } finally {
            keepPending(takesDir)
        }
    }
}
