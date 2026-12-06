// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import java.io.File
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A take as one zip file, as Share, Save a Copy and Save Every Take write it: the take's folder, its
 * files under its own name and nothing else, the sound stored as it is kept (DECISIONS 93 and 119).
 */
object TakeZips {
    /** The take's folder [dir] as one zip, written into [out], which is closed: its sound and its session.json, as kept. */
    fun write(dir: File, out: OutputStream) {
        ZipOutputStream(out.buffered()).use { z ->
            // The sound is compressed already: stored as it is.
            z.setLevel(Deflater.NO_COMPRESSION)
            dir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }.forEach { f ->
                z.putNextEntry(ZipEntry("${dir.name}/${f.name}"))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }
}

/** A zip file being written into a place picked: where it goes, and how to take it away again part written. */
class Shelved(val out: OutputStream, val discard: () -> Unit)

/** Where Save Every Take writes its zips: a new file of each name given, null where none can be made there. */
fun interface ZipShelf {
    fun create(name: String): Shelved?
}

/** A transfer of takes under way: what it is doing ("Saving", "Importing"), and how far it has got. */
data class TakeTransfer(val doing: String, val done: Int, val of: Int)

/** What a transfer of takes came to: a title, a sentence, and a line for each take that did not go. */
data class TransferReport(val title: String, val summary: String, val lines: List<String> = emptyList())
