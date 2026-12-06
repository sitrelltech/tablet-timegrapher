// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import java.io.EOFException
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * A take as one zip file, as Share, Save a Copy and Save Every Take write it: the take's folder, its
 * files under its own name and nothing else, the sound stored as it is kept (DECISIONS 93 and 119).
 * Import Takes takes in a zip of that form, and only that (DECISIONS 120).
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

    const val NO_TAKE = "It holds no take: it is not a zip of a take's folder, as Share, Save a Copy and Save Every Take write one."
    const val DAMAGED = "It is damaged: a file in it is cut short, or not as it was written. Save it again from where it came."
    const val CUT_SHORT = "It is damaged: it ends before its last file. Save it again from where it came."

    /** Room is looked at again after each this many bytes written. */
    private const val ROOM_EVERY = 8L shl 20

    /**
     * Unpack the zip read from [input] into the folder [into], as a take in the form [write] gives one:
     * a folder of the take's files, nothing within it and nothing beside it. [refuse] says why a take
     * of the folder's name is not to be taken in, asked before anything is written; [room] why there
     * is no longer room to go on, asked as it is written. [input] is read to its end, and closed.
     * What is written into [into] stays there either way, for the caller to move or take away.
     */
    fun unpack(input: InputStream, into: File, refuse: (String) -> String?, room: () -> String?): Unpacked {
        val raw = TailKept(input)
        var folder: String? = null
        val files = mutableSetOf<String>()
        var entries = 0
        try {
            ZipInputStream(raw).use { z ->
                while (true) {
                    val entry = z.nextEntry ?: break
                    entries++
                    val (top, file) = partsOf(entry.name)
                        ?: return Unpacked.Refused(outside("a file outside the take's folder, or a folder within it"))
                    if (folder == null) {
                        refuse(top)?.let { return Unpacked.Refused(it) }
                        folder = top
                    } else if (top != folder) {
                        return Unpacked.Refused(outside("more than one folder"))
                    }
                    if (file == null) continue
                    if (!files.add(file)) return Unpacked.Refused(outside("$file twice"))
                    val dir = File(into, top).apply { mkdirs() }
                    var refused: String? = null
                    File(dir, file).outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var sinceLook = 0L
                        while (true) {
                            val n = z.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            sinceLook += n
                            if (sinceLook >= ROOM_EVERY) {
                                sinceLook = 0
                                refused = room()
                                if (refused != null) break
                            }
                        }
                    }
                    refused?.let { return Unpacked.Refused(it) }
                }
                raw.drain()
            }
        } catch (_: ZipException) {
            return Unpacked.Refused(DAMAGED)
        } catch (_: EOFException) {
            return Unpacked.Refused(DAMAGED)
        }
        val dir = folder?.let { File(into, it) } ?: return Unpacked.Refused(NO_TAKE)
        // A zip cut short between two files reads as a whole one with fewer: its end, which lists them all, is missing.
        val listed = endEntries(raw.tail()) ?: return Unpacked.Refused(CUT_SHORT)
        if (listed != MANY && listed != entries) return Unpacked.Refused(CUT_SHORT)
        dir.mkdirs()
        return Unpacked.Take(dir)
    }

    private fun outside(holds: String) =
        "It is not a take as Share, Save a Copy and Save Every Take write one: it holds $holds."

    /** The folder and the file an entry of a take's zip names, the file null for the folder's own entry; null where it names neither. */
    private fun partsOf(name: String): Pair<String, String?>? {
        val parts = name.split('/')
        if (parts.size != 2 || !plain(parts[0])) return null
        return when {
            parts[1].isEmpty() -> parts[0] to null
            plain(parts[1]) -> parts[0] to parts[1]
            else -> null
        }
    }

    /** A name a take's folder or file can have on the tablet: no path within it, nothing Android's storage refuses. */
    private fun plain(name: String) =
        name.isNotEmpty() && name != "." && name != ".." && name.length <= 255 &&
            name.none { it < ' ' || it in "\\/:*?\"<>|" }

    /** An entry count of 65,535 and over: the end record then gives no count of its own. */
    private const val MANY = 0xFFFF

    /** How many entries the zip's end record, at the end of [tail], lists; null where there is none. */
    private fun endEntries(tail: ByteArray): Int? {
        fun u16(at: Int) = (tail[at].toInt() and 0xFF) or ((tail[at + 1].toInt() and 0xFF) shl 8)
        var at = tail.size - 22
        while (at >= 0) {
            if (tail[at] == 0x50.toByte() && tail[at + 1] == 0x4B.toByte() &&
                tail[at + 2] == 0x05.toByte() && tail[at + 3] == 0x06.toByte() &&
                at + 22 + u16(at + 20) == tail.size
            ) {
                return u16(at + 10)
            }
            at--
        }
        return null
    }

    /** A stream read on through, keeping the last bytes read: where a zip's end record is (22 bytes and its comment). */
    private class TailKept(input: InputStream) : FilterInputStream(input) {
        private val ring = ByteArray(22 + 0xFFFF)
        private var at = 0
        private var total = 0L

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) keep(byteArrayOf(b.toByte()), 0, 1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) keep(b, off, n)
            return n
        }

        override fun skip(n: Long): Long {
            // Read through, so the end is kept.
            val buf = ByteArray(minOf(n, 64L * 1024).toInt().coerceAtLeast(1))
            var left = n
            while (left > 0) {
                val got = read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                if (got < 0) break
                left -= got
            }
            return n - left
        }

        private fun keep(b: ByteArray, off: Int, len: Int) {
            total += len
            var from = off
            var n = len
            if (n >= ring.size) {
                from += n - ring.size
                n = ring.size
            }
            val first = minOf(n, ring.size - at)
            System.arraycopy(b, from, ring, at, first)
            System.arraycopy(b, from + first, ring, 0, n - first)
            at = (at + n) % ring.size
        }

        /** Read what is left, to the end. */
        fun drain() {
            val buf = ByteArray(64 * 1024)
            while (read(buf, 0, buf.size) >= 0) {
                // Kept as it goes.
            }
        }

        /** The last bytes read, in order. */
        fun tail(): ByteArray {
            val n = minOf(total, ring.size.toLong()).toInt()
            val out = ByteArray(n)
            val start = (at - n + ring.size) % ring.size
            val first = minOf(n, ring.size - start)
            System.arraycopy(ring, start, out, 0, first)
            System.arraycopy(ring, 0, out, first, n - first)
            return out
        }
    }
}

/** What [TakeZips.unpack] made of a zip: the take's folder, unpacked whole, or why it is not taken in. */
sealed interface Unpacked {
    data class Take(val dir: File) : Unpacked

    data class Refused(val why: String) : Unpacked
}

/** A zip file being written into a place picked: where it goes, and how to take it away again part written. */
class Shelved(val out: OutputStream, val discard: () -> Unit)

/** Where Save Every Take writes its zips: a new file of each name given, null where none can be made there. */
fun interface ZipShelf {
    fun create(name: String): Shelved?
}

/** A zip picked to import: its name, its size where it is known, and how to read it (null where it can't be). */
class ZipSource(val name: String, val bytes: Long?, val open: () -> InputStream?)

/** A transfer of takes under way: what it is doing ("Saving", "Importing"), and how far it has got. */
data class TakeTransfer(val doing: String, val done: Int, val of: Int)

/** What a transfer of takes came to: a title, a sentence, and a line for each take that did not go. */
data class TransferReport(val title: String, val summary: String, val lines: List<String> = emptyList())
