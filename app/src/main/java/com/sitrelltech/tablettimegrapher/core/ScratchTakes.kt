// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import java.io.File

/**
 * The folder a take is written into while it is heard ([scratch]), and what becomes of what is left
 * there: a take kept moves into [takes]; one not kept goes at the next Listen.
 *
 * A take the app could not stop (closed or killed while it listened, or the tablet run flat) used to
 * be deleted at the next Listen though it was to be kept. Whether it was to be kept is now written
 * beside it ([KEEP_MARK]) when that is known: at Listen with Keep Each Take on, and when Save is
 * pressed. Such a take is kept at the next start or Listen, its record first brought up to its sound
 * by core ([leftBehind]).
 */
class ScratchTakes(private val scratch: File, private val takes: File) {
    /** Say the take written in the scratch folder now is to be kept, even if the app can't stop it. */
    fun markKeep() {
        scratch.mkdirs()
        File(scratch, KEEP_MARK).createNewFile()
    }

    /** Move the take's folder [dir] into Takes, under its own name or the first free one after it. */
    fun moveIntoTakes(dir: File): File? {
        takes.mkdirs()
        var to = File(takes, dir.name)
        var n = 2
        while (to.exists()) to = File(takes, "${dir.name}-${n++}")
        return to.takeIf { dir.renameTo(it) }
    }

    /**
     * Keep the takes left in the scratch folder that were to be kept; with [clear], let every other
     * go, and what is left beside them. A folder still recorded into is left as it is, and nothing
     * is touched while an engine of this app has a take open ([Engine.recordingNow]): it may be one
     * left running by a screen that has gone. Returns how many were kept.
     */
    fun tidy(clear: Boolean): Int {
        if (Engine.recordingNow()) return 0
        val keep = File(scratch, KEEP_MARK).exists()
        val inUse = mutableSetOf<String>()
        var kept = 0
        for (dir in scratch.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }) {
            val left = try {
                leftBehind(dir.absolutePath, mend = keep)
            } catch (_: IllegalStateException) {
                LeftBehind(inUse = true)
            } catch (_: IllegalArgumentException) {
                LeftBehind(inUse = true)
            }
            when {
                left.inUse -> inUse += dir.name
                // A take to keep that could not be moved stays, to be kept another time.
                keep && (left.lengthS ?: 0.0) > 0.0 -> if (moveIntoTakes(dir) != null) kept++
                clear -> dir.deleteRecursively()
            }
        }
        if (clear) {
            // What is left beside them: locks no longer held, and the keep mark.
            for (f in scratch.listFiles().orEmpty().filter { it.isFile }) {
                if (f.name.removeSuffix(".lock") !in inUse) f.delete()
            }
        }
        return kept
    }

    private companion object {
        const val KEEP_MARK = "keep"
    }
}
