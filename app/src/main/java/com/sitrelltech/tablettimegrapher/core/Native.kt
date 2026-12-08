// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

/**
 * The bridge to Peter Hudson's timegrapher-core (bridge/src/jni_api.rs).
 *
 * Documents cross as JSON text, sound as arrays, and a session as an opaque
 * handle. A failure on the other side arrives as an [IllegalStateException]
 * whose message is the reason. Nothing on this side works a figure out:
 * every reading, word and limit is core's.
 *
 * Use [Session] rather than the handle functions directly: it keeps a
 * handle from being used after it is closed.
 */
object Native {
    init {
        System.loadLibrary("tgbridge")
    }

    /** What core knows that never changes: palette, positions, averages, beat rates, limits, icons. */
    @JvmStatic external fun coreInfo(): String

    /** The calibres that answer [query], best first; an empty query gives the common ones. */
    @JvmStatic external fun calibreSearch(query: String, limit: Int): String

    /** What picking the calibre [name] gives a reading; the text `null` when the table has none. */
    @JvmStatic external fun calibreDetail(name: String): String

    /** A length of time as core writes one: "45 s", "1 min", "2 h". */
    @JvmStatic external fun durationText(seconds: Double): String

    /** A take's length as core writes one: "0:42", "12:31". */
    @JvmStatic external fun lengthText(seconds: Double): String

    @JvmStatic external fun checkBph(typed: String): String
    @JvmStatic external fun checkLift(deg: Double): String
    @JvmStatic external fun checkClockPpm(ppm: Double): String

    @JvmStatic external fun openMicrophone(settings: String): Long
    @JvmStatic external fun openFile(settings: String, path: String, speed: Double): Long
    @JvmStatic external fun openDemo(settings: String, demo: String): Long

    /** About [seconds] of the demo watch's sound, for a test to feed back in as a microphone's blocks. */
    @JvmStatic external fun demoSound(demo: String, sampleRate: Int, seconds: Double): FloatArray

    /**
     * Open a kept take again: read whole by core, on a thread of its own, with the settings and positions
     * its session.json records; how far the read has got is its length meanwhile (DECISIONS 105).
     */
    @JvmStatic external fun openTake(settings: String, dir: String): Long

    /** The full-wind Positions Tests kept in [dir] that a test run now, 24 hours after winding, can be set against. */
    @JvmStatic external fun fullWinds(dir: String): String

    /** The takes kept in [dir], newest first, each as its session.json records it. */
    @JvmStatic external fun takes(dir: String): String

    /** Whether the folder [dir] holds a take core can read, and why not where it does not: for Import Takes. */
    @JvmStatic external fun checkTake(dir: String): String
    @JvmStatic external fun leftBehind(dir: String, mend: Boolean): String
    @JvmStatic external fun holdingWav(dir: String): String
    @JvmStatic external fun keepAsFlac(dir: String): String
    @JvmStatic external fun stopKeepingAsFlac(stop: Boolean)

    @JvmStatic external fun source(handle: Long): String
    @JvmStatic external fun pushFloat(handle: Long, samples: FloatArray, count: Int)
    @JvmStatic external fun pushShort(handle: Long, samples: ShortArray, count: Int)

    /** Passes run, seconds taken in, peak dBFS, RMS dBFS, clipped fraction. */
    @JvmStatic external fun meter(handle: Long): DoubleArray
    /**
     * Everything the screen draws: the parts [wants] names, the trend left out where [heldTrend], the
     * revision of the one the caller holds, is still the take's (DECISIONS 177); 0 holds none.
     */
    @JvmStatic external fun snapshot(handle: Long, stripSeconds: Double, rowsAtUnlock: Boolean, wants: Int, heldTrend: Long): String
    @JvmStatic external fun readingOver(handle: Long, endSeconds: Double, measureSeconds: Double): String

    /** The Tick Tock Profile: each side's typical sound and the marks core read on it. */
    @JvmStatic external fun profiles(handle: Long, decibels: Boolean): String

    /** The Scope: the latest [ring] beats' sound, each over the [span] named ("5" to "400", or "beat"). */
    @JvmStatic external fun scope(handle: Long, span: String, ring: Int): String

    /** [bph] 0 is Auto; [liftDeg] not a number takes the calibre's or the default; [calibre] empty is none. */
    @JvmStatic external fun retune(handle: Long, bph: Int, liftDeg: Double, calibre: String)
    /** A new calibre for the take, read at its own beat rate and lift (DECISIONS 85). */
    @JvmStatic external fun setCalibre(handle: Long, calibre: String)

    /** A beat rate set for the take, 0 for its calibre's or Auto: its calibre and lift stay its own. */
    @JvmStatic external fun setBph(handle: Long, bph: Int)

    /** A lift angle set for the take, NaN for its calibre's or the default: its calibre and rate stay its own. */
    @JvmStatic external fun setLift(handle: Long, liftDeg: Double)

    /** Stop With No Beat for the take: after [minutes] with no beat heard; 0 is off (#1934). */
    @JvmStatic external fun setNoBeatStop(handle: Long, minutes: Int)

    /** How positions are named for the take on the bench: one of core's flags (#1994). */
    @JvmStatic external fun setPositionNames(handle: Long, flag: String)

    @JvmStatic external fun setAverage(handle: Long, seconds: Double)
    @JvmStatic external fun setSettle(handle: Long, seconds: Double)

    /** [ppm] not a number for no correction. */
    @JvmStatic external fun setClockPpm(handle: Long, ppm: Double)
    @JvmStatic external fun setPosition(handle: Long, position: String)

    /** Names the microphone a take is heard from, once Android has picked it: its key, its name, and whether it plugs in. */
    @JvmStatic external fun setInput(handle: Long, key: String, name: String, plugsIn: Boolean)

    /**
     * Android moved the take to another microphone, [name], as it listened: a break, named for it, and
     * its clock correction set aside, and said to be, unless it [keepsClock].
     */
    @JvmStatic external fun reroute(handle: Long, name: String, plugsIn: Boolean, keepsClock: Boolean)

    /** The steady tones remembered in the file at [path], microphone by microphone. */
    @JvmStatic external fun tonesKnown(path: String): String
    @JvmStatic external fun recentre(handle: Long)

    /** A button of the Positions Test's step panel: "next", "redo", "pause" or "resume". */
    @JvmStatic external fun testAction(handle: Long, action: String)

    /** The Positions Test pane: the test's step panel and table, or the table of the take's own positions. */
    @JvmStatic external fun positions(handle: Long): String

    /** The positions table as text, written by core: "text", "tsv" or "csv". */
    @JvmStatic external fun positionsReport(handle: Long, format: String): String

    /** Stops listening and finishes the take. Waits for the take's files. */
    @JvmStatic external fun stop(handle: Long)

    /**
     * Another reference to the session behind [handle], for a call that can take seconds, made outside
     * the app's lock on [handle] so that closing need not wait for it (DECISIONS 84). Give it back with
     * [release].
     */
    @JvmStatic external fun hold(handle: Long): Long

    /** Give back a reference from [hold]. */
    @JvmStatic external fun release(held: Long)


    /** Lets the session go; the handle must not be used again. */
    @JvmStatic external fun close(handle: Long)
}
