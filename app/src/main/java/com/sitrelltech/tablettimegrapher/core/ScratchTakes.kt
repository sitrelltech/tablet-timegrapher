// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import java.io.File

/**
 * The folder a take is written into while it is heard ([scratch]), and what becomes of what is left
 * there: a take kept moves into [takes]; one not kept goes at the next Listen.
 *
 * A take the app could not stop (closed or killed while it listened, or the tablet run flat) used to
 * be deleted at the next Listen though it was to be kept. Whether a take is to be kept is now written
 * beside its folder, as core writes its lock there ([markKeep]): at Listen with Keep Each Take on,
 * once the take's folder is made, and when Save is pressed. A take so marked is kept at the next start
 * or Listen, its record first brought up to its sound by core ([leftBehind]), and is never deleted
 * while it holds sound.
 */
class ScratchTakes(private val scratch: File, private val takes: File) {
    /** The mark that says the take in [dir] is to be kept, beside its folder. */
    private fun markOf(dir: File) = File(scratch, dir.name + KEEP)

    /** Say the take written in [dir] is to be kept, even if the app can't stop it. */
    fun markKeep(dir: File) {
        if (dir.parentFile?.canonicalPath != scratch.canonicalPath) return
        markOf(dir).createNewFile()
    }

    /** Move the take's folder [dir] into Takes, under its own name or the first free one after it. */
    fun moveIntoTakes(dir: File): File? {
        takes.mkdirs()
        var to = File(takes, dir.name)
        var n = 2
        while (to.exists()) to = File(takes, "${dir.name}-${n++}")
        return to.takeIf { dir.renameTo(it) }?.also { markOf(dir).delete() }
    }

    /**
     * Keep the takes left in the scratch folder that were to be kept; with [clear], let every other
     * go, and what is left beside them. A take to keep that holds sound is never deleted: if it can't
     * be moved it stays, with its mark, to be kept another time. A folder still recorded into is left
     * as it is, and nothing is touched while an engine of this app has a take open
     * ([Engine.recordingNow]): it may be one left running by a screen that has gone. Returns how many
     * were kept.
     */
    fun tidy(clear: Boolean): Int {
        if (Engine.recordingNow()) return 0
        val left = mutableSetOf<String>()
        var kept = 0
        for (dir in scratch.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }) {
            val keep = markOf(dir).exists()
            val found = try {
                leftBehind(dir.absolutePath, mend = keep)
            } catch (_: IllegalStateException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            when {
                // Still recorded into, or not to be read: left as it is.
                found == null || found.inUse -> left += dir.name
                // Kept with its sound, though core could not read how long it is.
                keep && found.soundFiles > 0 -> if (moveIntoTakes(dir) != null) kept++ else left += dir.name
                clear -> dir.deleteRecursively()
                else -> left += dir.name
            }
        }
        if (clear) {
            // What is left beside them: locks no longer held, and marks of takes that are gone.
            for (f in scratch.listFiles().orEmpty().filter { it.isFile }) {
                val of = f.name.removeSuffix(".lock").removeSuffix(KEEP)
                if (of !in left) f.delete()
            }
        }
        return kept
    }

    /**
     * The room [tidy] with clear would free, bytes: the takes left here that are not to be kept, and
     * none recorded into. Listen counts it, as it frees it itself (DECISIONS 78).
     */
    fun clearable(): Long {
        if (Engine.recordingNow()) return 0
        return scratch.listFiles().orEmpty().filter { it.isDirectory }.sumOf { dir ->
            val found = try {
                leftBehind(dir.absolutePath, mend = false)
            } catch (_: IllegalStateException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            when {
                found == null || found.inUse -> 0L
                markOf(dir).exists() && found.soundFiles > 0 -> 0L
                else -> dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
            }
        }
    }

    private companion object {
        /** The end of a keep mark's name, after its take's. */
        const val KEEP = ".keep"
    }
}
