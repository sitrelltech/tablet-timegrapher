// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * One listening session in the bridge. Wraps the native handle so that it
 * is never used after [close]: every call takes a shared lock, and closing
 * takes it alone.
 */
class Session private constructor(handle: Long) : AutoCloseable {
    private val lock = ReentrantReadWriteLock()
    private var handle: Long = handle

    private inline fun <T> use(block: (Long) -> T): T? = lock.read {
        if (handle == 0L) null else block(handle)
    }

    /**
     * [block] on a reference of its own to the bridge's session, run outside the lock: for a call that
     * can take seconds, which closing would otherwise wait for (DECISIONS 84).
     */
    private inline fun <T> held(block: (Long) -> T): T? {
        val h = use { Native.hold(it) } ?: return null
        try {
            return block(h)
        } finally {
            Native.release(h)
        }
    }

    /** A microphone's block. Never waits on the analysis. */
    fun push(samples: FloatArray, count: Int) {
        use { Native.pushFloat(it, samples, count) }
    }

    fun push(samples: ShortArray, count: Int) {
        use { Native.pushShort(it, samples, count) }
    }

    fun meter(): Meter? = use { h ->
        val m = Native.meter(h)
        Meter(
            passes = m[0].toLong(),
            seconds = m[1],
            peakDbfs = m[2],
            rmsDbfs = m[3],
            clippedFraction = m[4],
            ended = m.getOrNull(5) == 1.0,
            noBeat = m.getOrNull(6) == 1.0,
        )
    }

    /** The take's trend as the bridge last sent it, and its revision. */
    private class KeptTrend(val revision: Long, val trend: Trend)

    /**
     * The trend last sent, kept to stand in for one left out. Read once by each [snapshot] before it
     * asks, so a snapshot asked from another thread meanwhile can only make it older, which costs a
     * trend sent again, never one put in the wrong place.
     */
    @Volatile private var keptTrend: KeptTrend? = null

    /**
     * Everything the screen draws. With [rowsAtUnlock] the strip's two rows of dots are set where each
     * side's unlock came, so they stand the unlock's beat error apart; without, each dot is at its beat.
     * The trend, where [wants] asks for it, comes only when it has changed: it changes once a second at
     * most and the Charts ask twice a second, and it was most of each snapshot. Left out, the one kept
     * is put in its place, so the snapshot given is always whole (DECISIONS 177). [fetch] stands in
     * for the bridge's call in a test.
     */
    fun snapshot(
        stripSeconds: Double,
        rowsAtUnlock: Boolean = false,
        wants: Int = SnapshotParts.ALL,
        fetch: (Long, Double, Boolean, Int, Long) -> String = Native::snapshot,
    ): Snapshot? = use { h ->
        val trendWanted = wants and SnapshotParts.TREND != 0
        val held = if (trendWanted) keptTrend else null
        val snap = BridgeJson.decodeFromString(
            Snapshot.serializer(),
            fetch(h, stripSeconds, rowsAtUnlock, wants, held?.revision ?: 0L),
        )
        when {
            !trendWanted -> snap
            // The trend held, which the bridge left out: the one it said is still the take's.
            snap.trendUnchanged -> snap.copy(trend = held?.trend ?: Trend())
            else -> snap.also { keptTrend = KeptTrend(it.trendRev, it.trend) }
        }
    }

    fun readingOver(endSeconds: Double, measureSeconds: Double): ReadingOver? = use { h ->
        BridgeJson.decodeFromString(ReadingOver.serializer(), Native.readingOver(h, endSeconds, measureSeconds))
    }

    /** The Tick Tock Profile, its levels as they are or, with [decibels], in dB below the loudest point. */
    fun profiles(decibels: Boolean = false): Profiles? = use { h ->
        BridgeJson.decodeFromString(Profiles.serializer(), Native.profiles(h, decibels))
    }

    fun scope(span: String, ring: Int): ScopeTraces? = use { h ->
        BridgeJson.decodeFromString(ScopeTraces.serializer(), Native.scope(h, span, ring))
    }

    fun retune(bph: Int?, liftDeg: Double?, calibre: String) {
        use { Native.retune(it, bph ?: 0, liftDeg ?: Double.NaN, calibre) }
    }

    /** A new calibre for the take, read at its own beat rate and lift (DECISIONS 85). */
    fun setCalibre(calibre: String) {
        use { Native.setCalibre(it, calibre) }
    }

    /** A beat rate set for the take, null for its calibre's or Auto: its calibre and lift stay its own. */
    fun setBph(bph: Int?) {
        use { Native.setBph(it, bph ?: 0) }
    }

    /** Stop With No Beat for the take: after [minutes] with no beat heard; null is off (#1934). */
    fun setNoBeatStop(minutes: Int?) {
        use { Native.setNoBeatStop(it, minutes ?: 0) }
    }

    /** How positions are named for the take on the bench: one of core's flags (#1994). */
    fun setPositionNames(flag: String) {
        use { Native.setPositionNames(it, flag) }
    }

    /** A lift angle set for the take, null for its calibre's or the default: its calibre and rate stay its own. */
    fun setLift(liftDeg: Double?) {
        use { Native.setLift(it, liftDeg ?: Double.NaN) }
    }

    fun setAverage(seconds: Double) {
        use { Native.setAverage(it, seconds) }
    }

    fun setSettle(seconds: Double) {
        use { Native.setSettle(it, seconds) }
    }

    fun setClockPpm(ppm: Double?) {
        use { Native.setClockPpm(it, ppm ?: Double.NaN) }
    }

    fun setPosition(code: String) {
        use { Native.setPosition(it, code) }
    }

    /**
     * Names the microphone the take is heard from, by the [key] its steady tones are remembered under:
     * what it was found to carry in earlier takes is notched out of this one too. [plugsIn] says
     * whether it has a plug: what to try is said of one whose sound keeps cutting out.
     */
    fun setInput(key: String, name: String, plugsIn: Boolean) {
        use { Native.setInput(it, key, name, plugsIn) }
    }

    /** Android moved the take to another microphone, [name], as it listened (DECISIONS 69 and 74). */
    fun reroute(name: String, plugsIn: Boolean, keepsClock: Boolean) {
        use { Native.reroute(it, name, plugsIn, keepsClock) }
    }

    fun recentre() {
        use { Native.recentre(it) }
    }

    fun testAction(action: String) {
        use { Native.testAction(it, action) }
    }

    /**
     * The Positions pane's document. A take's own table can take seconds to build on the tablet: it is
     * built outside the lock, so closing the take does not wait for it, and what it gives then is
     * dropped (DECISIONS 84). [fetch] stands in for the bridge's call in a test.
     */
    fun positions(fetch: (Long) -> String = Native::positions): PositionsDoc? = held { h ->
        BridgeJson.decodeFromString(PositionsDoc.serializer(), fetch(h))
    }

    /** The positions table as text, its table built as [positions] builds it. */
    fun positionsReport(format: String): String? = held { Native.positionsReport(it, format) }

    /** Stops listening and finishes the take; waits for the take's files. */
    fun stop() {
        use { Native.stop(it) }
    }

    override fun close() {
        lock.write {
            val h = handle
            handle = 0
            keptTrend = null
            if (h != 0L) Native.close(h)
        }
    }

    companion object {
        private fun encode(config: SessionConfig) = BridgeJson.encodeToString(SessionConfig.serializer(), config)

        fun microphone(config: SessionConfig) = Session(Native.openMicrophone(encode(config)))

        fun file(config: SessionConfig, path: String, speed: Double = 1.0) =
            Session(Native.openFile(encode(config), path, speed))

        /** A kept take opened again, read whole by core (DECISIONS 105). */
        fun take(config: SessionConfig, dir: String) =
            Session(Native.openTake(encode(config), dir))

        fun demo(config: SessionConfig, watch: DemoWatch) =
            Session(Native.openDemo(encode(config), BridgeJson.encodeToString(DemoWatch.serializer(), watch)))
    }
}
