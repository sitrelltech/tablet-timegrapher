// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** A take's zip, as Save a Copy writes it, taken in again by Import Takes, and only such a zip (DECISIONS 120). */
class TakeZipsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val name = "2026-01-05T00-00-00_DU"

    /** A take's folder of sound that does not compress, and its records. */
    private fun take(): File {
        val dir = tmp.newFolder("kept", name)
        val random = Random(7)
        File(dir, "audio-001.flac").writeBytes(random.nextBytes(3 shl 20))
        File(dir, "audio-002.flac").writeBytes(random.nextBytes(1 shl 20))
        File(dir, "clock.csv").writeText("0,0\n")
        File(dir, "session.json").writeText("""{"sample_rate": 48000, "segments": ["audio-001.flac", "audio-002.flac"]}""")
        return dir
    }

    private fun zipOf(dir: File): ByteArray = ByteArrayOutputStream().also { TakeZips.write(dir, it) }.toByteArray()

    private fun unpack(zip: ByteArray, refuse: (String) -> String? = { null }, room: () -> String? = { null }): Pair<Unpacked, File> {
        val into = tmp.newFolder()
        return TakeZips.unpack(ByteArrayInputStream(zip), into, refuse, room) to into
    }

    private fun refused(zip: ByteArray): String = when (val u = unpack(zip).first) {
        is Unpacked.Refused -> u.why
        is Unpacked.Take -> "taken in: ${u.dir}"
    }

    /** Where [what] first comes in [zip]. */
    private fun ByteArray.at(what: ByteArray, from: Int = 0): Int =
        (from..size - what.size).first { i -> what.indices.all { this[i + it] == what[it] } }

    private val entryHead = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val directoryHead = byteArrayOf(0x50, 0x4B, 0x01, 0x02)

    /** Written and taken in again, a take's folder comes back with every file byte for byte, and nothing more. */
    @Test
    fun aTakeComesBackExactly() {
        val kept = take()
        val (u, into) = unpack(zipOf(kept))
        assertTrue("taken in: $u", u is Unpacked.Take)
        val dir = (u as Unpacked.Take).dir
        assertEquals(File(into, name), dir)
        assertEquals(kept.list()!!.sorted(), dir.list()!!.sorted())
        for (f in kept.listFiles()!!) assertArrayEquals(f.name, f.readBytes(), File(dir, f.name).readBytes())
    }

    /** A zip cut short is refused: between two files, before its end, or within a file. */
    @Test
    fun aZipCutShortIsRefused() {
        val zip = zipOf(take())
        // Between its first and second file, and where its list of files begins: each reads as a whole zip of fewer files.
        val second = zip.at(entryHead, 4)
        assertEquals(TakeZips.CUT_SHORT, refused(zip.copyOf(second)))
        assertEquals(TakeZips.CUT_SHORT, refused(zip.copyOf(zip.at(directoryHead))))
        assertEquals(TakeZips.CUT_SHORT, refused(zip.copyOf(zip.size - 1)))
        // Within its first file.
        assertEquals(TakeZips.DAMAGED, refused(zip.copyOf(second / 2)))
    }

    /** A file not as it was written is refused, by its check. */
    @Test
    fun aFileNotAsWrittenIsRefused() {
        val zip = zipOf(take())
        val changed = zip.copyOf().also { it[(1 shl 20) + 12345] = (it[(1 shl 20) + 12345] + 1).toByte() }
        assertEquals(TakeZips.DAMAGED, refused(changed))
    }

    private fun zipOfEntries(vararg names: String): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z ->
            for (n in names) {
                z.putNextEntry(ZipEntry(n))
                if (!n.endsWith("/")) z.write(n.toByteArray())
                z.closeEntry()
            }
        }
    }.toByteArray()

    /** Only a take's folder of files is taken in: nothing within it, nothing beside it, no name out of it. */
    @Test
    fun whatIsNotATakesFolderIsRefused() {
        val within = "It is not a take as Share, Save a Copy and Save Every Take write one: it holds a file outside the take's folder, or a folder within it."
        assertEquals(within, refused(zipOfEntries("$name/session.json", "$name/hours/audio-001.flac")))
        assertEquals(within, refused(zipOfEntries("session.json")))
        assertEquals(within, refused(zipOfEntries("../session.json")))
        assertEquals(within, refused(zipOfEntries("$name/../session.json")))
        assertEquals(within, refused(zipOfEntries("$name\\session.json")))
        assertEquals(within, refused(zipOfEntries("$name/a:b")))
        assertEquals(
            "It is not a take as Share, Save a Copy and Save Every Take write one: it holds more than one folder.",
            refused(zipOfEntries("$name/session.json", "other/session.json")),
        )
        // Its folder's own entry, as other zip programs write one, is taken.
        assertTrue(unpack(zipOfEntries("$name/", "$name/session.json")).first is Unpacked.Take)
    }

    /** What is not a zip, or holds nothing, holds no take. */
    @Test
    fun whatIsNotAZipHoldsNoTake() {
        assertEquals(TakeZips.NO_TAKE, refused(Random(3).nextBytes(4096)))
        assertEquals(TakeZips.NO_TAKE, refused(ByteArray(0)))
        assertEquals(TakeZips.NO_TAKE, refused(zipOfEntries()))
    }

    /** A take refused by its folder's name (one already in Takes) is refused before anything is written. */
    @Test
    fun aTakeRefusedByNameWritesNothing() {
        var asked: String? = null
        val (u, into) = unpack(zipOf(take()), refuse = { folder -> asked = folder; "$folder is already in Takes." })
        assertEquals(name, asked)
        assertEquals(Unpacked.Refused("$name is already in Takes."), u)
        assertTrue("nothing written: ${into.list()?.toList()}", into.list()!!.isEmpty())
    }

    /** Room is looked at as the take is written, and it stops where there is none left. */
    @Test
    fun itStopsWhereThereIsNoRoomLeft() {
        val dir = tmp.newFolder("big", name)
        File(dir, "audio-001.flac").writeBytes(Random(9).nextBytes(9 shl 20))
        File(dir, "session.json").writeText("{}")
        var looks = 0
        val (u, _) = unpack(zipOf(dir), room = { looks++; "No room left." })
        assertEquals(Unpacked.Refused("No room left."), u)
        assertEquals(1, looks)
    }
}
