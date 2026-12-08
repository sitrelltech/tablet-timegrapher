// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.sitrelltech.tablettimegrapher.audio.InputDevice
import com.sitrelltech.tablettimegrapher.audio.MicCapture
import com.sitrelltech.tablettimegrapher.audio.SoundCapture
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Where a take is in its life. */
enum class Phase { Idle, Starting, Listening, Stopping, Stopped }

/** What Listen starts. */
sealed interface Input {
    data class Microphone(val device: InputDevice?, val source: Int, val sampleRate: Int) : Input
    data class File(val path: String, val speed: Double) : Input
    data class Demo(val watch: DemoWatch) : Input

    /** A kept take opened again: read whole by core (DECISIONS 105). */
    data class Take(val dir: String) : Input
}

/**
 * Runs a take: opens the input, hands its sound to the bridge, and brings
 * back core's snapshot as it changes. It never looks at the sound or at a
 * reading itself.
 */
class Engine {
    /**
     * Where the engine's work runs. Anything thrown in it is said on the status line rather than
     * left to end the app, and a take still listening is stopped and kept as asked: with its poll
     * gone, the bench would show figures that no longer move while the microphone went on.
     */
    private val work = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            _problem.value = e.message ?: "Something went wrong: ${e.javaClass.simpleName}."
            if (_phase.value == Phase.Listening) stop()
        },
    )
    private val gate = Mutex()

    /**
     * Where changes to the open take run: one at a time, in the order they were made ([change]). On
     * the pool for blocking work: a change can wait on the take's lock, and a new beat rate fits
     * every beat of a long take again under it.
     */
    private val changes = Dispatchers.IO.limitedParallelism(1)

    private val _snapshot = MutableStateFlow<Snapshot?>(null)
    private val _meter = MutableStateFlow(Meter())
    private val _phase = MutableStateFlow(Phase.Idle)
    private val _problem = MutableStateFlow<String?>(null)
    private val _note = MutableStateFlow<String?>(null)
    private val _opened = MutableStateFlow<MicCapture.Opened?>(null)

    private val _profiles = MutableStateFlow<Profiles?>(null)
    private val _scope = MutableStateFlow<ScopeTraces?>(null)
    private val _positions = MutableStateFlow<PositionsDoc?>(null)

    /** The Positions Test pane's table, asked of core while the pane shows or a test runs. */
    val positions: StateFlow<PositionsDoc?> = _positions.asStateFlow()

    /** The Tick Tock Profile, asked of core only while something shows it. */
    val profiles: StateFlow<Profiles?> = _profiles.asStateFlow()

    /** The Scope's traces, asked of core only while the Scope shows. */
    val scope: StateFlow<ScopeTraces?> = _scope.asStateFlow()

    val snapshot: StateFlow<Snapshot?> = _snapshot.asStateFlow()
    val meter: StateFlow<Meter> = _meter.asStateFlow()
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    /** What went wrong, in words for the status line; null when nothing has. */
    val problem: StateFlow<String?> = _problem.asStateFlow()

    /**
     * Why the take on the bench stopped by itself, in core's words for the status line: no beat heard
     * for the minutes Stop With No Beat is set to (#1934). Not a failure; null otherwise, and gone
     * when it is dismissed or the next take starts.
     */
    val note: StateFlow<String?> = _note.asStateFlow()

    /** What Android gave when the microphone was opened. */
    val opened: StateFlow<MicCapture.Opened?> = _opened.asStateFlow()

    @Volatile private var session: Session? = null
    private var mic: SoundCapture? = null

    /**
     * What a microphone's take is read from: Android's microphone. A test stands in for it, to play a
     * watch at a microphone's pace through every step a microphone's take goes through.
     */
    internal var microphoneOf: (Input.Microphone) -> SoundCapture = { MicCapture(it.device, it.source, it.sampleRate) }
    private var poll: Job? = null
    @Volatile private var stripSeconds = 30.0
    @Volatile private var rowsAtUnlock = false
    @Volatile private var dirty = false
    @Volatile private var lengthS = 0

    /** The length the take on the bench stops at, seconds, as it was started; 0 where it runs until Stop. */
    val takeLengthS: Int get() = lengthS
    @Volatile private var wantProfiles = false
    @Volatile private var wantScope = false
    @Volatile private var profileDecibels = false
    @Volatile private var scopeSpan = "20"
    @Volatile private var scopeRing = 8
    @Volatile private var wantPositions = false

    /**
     * What fetches the take's positions table, on its own and one fetch at a time: a long take's takes
     * seconds on the tablet.
     */
    @Volatile private var positionsFetch: Job? = null
    @Volatile private var wants = SnapshotParts.ALL

    /**
     * How many bytes of room are left where a microphone's take is written, asked every
     * [ROOM_EVERY_MS] while it is heard; null where nothing is written.
     */
    @Volatile private var roomLeft: (() -> Long)? = null

    /** Bytes a second the take's sound is written at, as a WAV. */
    @Volatile private var bytesPerSecond = 96_000L

    /** Whether the app is on screen: off it, nothing is fetched to be drawn. */
    @Volatile private var visible = true

    /** Whether this engine has a microphone's take open: listening to it, or finishing its files. */
    @Volatile private var recording = false

    /**
     * What is done with a take once it has stopped and its files are finished, given the take's
     * snapshot then: kept or let go. Run here, on the engine's own thread, so it is done even when
     * the screen that started the take has gone (Back, the app closed).
     */
    @Volatile var afterStop: ((Snapshot?) -> Unit)? = null

    /**
     * What is done once a take is over: stopped, or its start given up, and no longer counted as open
     * ([recordingNow]). Run after [afterStop], which runs while the take still counts as open, so its
     * folder is not touched as it is kept: what waits for no take to be open is asked for here
     * (DECISIONS 150).
     */
    @Volatile var onOver: (() -> Unit)? = null

    /** The folder a microphone's take on the bench is written into, once it is made. */
    @Volatile var takeFolder: String? = null
        private set

    /** A take begun whose first snapshot has yet to come, and its kind: one for each start. */
    private class Unseen(val kind: String)

    private val unseen = AtomicReference<Unseen?>(null)

    /**
     * The kind of take on the bench, as its snapshot's source names it ("microphone", "file", "demo"
     * or "take"), while its first snapshot has yet to come: noted as it starts, before it is said to
     * be Starting. Null once that snapshot is on the bench, and with the bench cleared. Until then the
     * snapshot is the last take's, shown meanwhile, and not this take's to go by: what Save would do
     * with the take went by it (DECISIONS 198).
     */
    val kindBeforeSnapshot: String? get() = unseen.get()?.kind

    /** Told the folder a microphone's take is written into, as soon as it is made. */
    @Volatile var onRecording: ((String) -> Unit)? = null

    /**
     * Told the microphone Android routed a take to, by its key and name, before its first sound:
     * the take's clock correction is that microphone's (DECISIONS 68).
     */
    @Volatile var onInput: ((key: String, name: String) -> Unit)? = null

    /**
     * Told the microphone Android moved a take to as it listened, by its key and name; says whether
     * the take's clock correction stands for it too (DECISIONS 69 and 74).
     */
    @Volatile var onReroute: ((key: String, name: String) -> Boolean)? = null

    /**
     * Say whether the app is on screen. Off it, the take goes on, its end and a timed stop are still
     * watched for, and nothing is fetched to be drawn; back on it, everything is fetched again.
     */
    fun setVisible(on: Boolean) {
        if (on != visible) {
            visible = on
            if (on) dirty = true
        }
    }

    /** Say which of the snapshot's parts drawn by a pane or a switch are on show ([SnapshotParts]). */
    fun showParts(bits: Int) {
        if (bits != wants) {
            wants = bits
            dirty = true
        }
    }

    /** Say whether the Positions Test pane is on show. */
    fun showPositions(on: Boolean) {
        if (on != wantPositions) {
            wantPositions = on
            dirty = true
        }
    }

    /** Say which of the sound panes are on show, so only those are asked of core. */
    fun show(profile: Boolean, scope: Boolean, decibels: Boolean = false, span: String = "20", ring: Int = 8) {
        if (profile != wantProfiles || scope != wantScope || decibels != profileDecibels ||
            span != scopeSpan || ring != scopeRing
        ) {
            wantProfiles = profile
            wantScope = scope
            profileDecibels = decibels
            scopeSpan = span
            scopeRing = ring
            dirty = true
        }
    }

    /** Say whether the strip's rows are set where each side's unlock came, or each dot at its beat. */
    fun setRowsAtUnlock(on: Boolean) {
        if (on != rowsAtUnlock) {
            rowsAtUnlock = on
            dirty = true
        }
    }

    fun setStripSeconds(seconds: Double) {
        if (seconds != stripSeconds) {
            stripSeconds = seconds
            dirty = true
        }
    }

    fun clearProblem() {
        _problem.value = null
    }

    /** Say something went wrong, in the status line. */
    fun report(problem: String) {
        _problem.value = problem
    }

    /**
     * Start a take. [lengthSeconds] 0 runs until [stop]. [starting] is run first, in the start's turn,
     * as the take is said to be Starting: what the bench says of the take is set then, so a Save
     * pressed as it begins is this take's. [beforeStart] is run next, once the take before has
     * finished and before this one is opened: where the takes are written is tidied then. A start
     * asked for while a take begins or listens is refused, and neither is run.
     */
    fun start(
        input: Input,
        config: SessionConfig,
        lengthSeconds: Int,
        /** How much room is left where the take is written, for a take written as it is heard. */
        room: (() -> Long)? = null,
        starting: () -> Unit = {},
        beforeStart: () -> Unit = {},
    ) {
        work.launch(Dispatchers.IO) {
            gate.withLock { startLocked(input, config, lengthSeconds, room, starting, beforeStart) }
        }
    }

    private suspend fun startLocked(
        input: Input,
        config: SessionConfig,
        lengthSeconds: Int,
        room: (() -> Long)?,
        starting: () -> Unit,
        beforeStart: () -> Unit,
    ) {
        if (_phase.value == Phase.Listening || _phase.value == Phase.Starting) return
        // Set in the start's turn, once it is the take beginning: set as it was asked for, a start
        // refused here gave the take listening its own room, or none (DECISIONS 155).
        roomLeft = room
        // No folder of this take's yet: Save pressed as it begins marks the take's own once it is made.
        // Let go only once the last take had closed, it was the last take's, which Save marked and the
        // start then kept in place of this one (DECISIONS 200).
        takeFolder = null
        // The take's kind, noted before it is said to be Starting: what reads the bench again as the
        // phase changes knows the take by it until its first snapshot comes (DECISIONS 198).
        val noted = Unseen(kindOf(input))
        unseen.set(noted)
        // What the bench says of the take, set as it is said to be Starting. Set once the last take had
        // closed, it undid a Save pressed as the take began, and the take saved was let go at its Stop
        // (DECISIONS 200).
        starting()
        _phase.value = Phase.Starting
        _problem.value = null
        _note.value = null
        // The new take's own seconds from the start: the room it needs is reckoned from them, and
        // the last take's, if it ran 55 minutes or more, stopped it at once (DECISIONS 77).
        _meter.value = Meter()
        closeSession()
        _profiles.value = null
        _scope.value = null
        _positions.value = null
        lengthS = lengthSeconds
        try {
            beforeStart()
            when (input) {
                is Input.Microphone -> {
                    val capture = microphoneOf(input)
                    val got = capture.open()
                    _opened.value = got
                    val s = try {
                        Session.microphone(
                            config.copy(sampleRate = got.sampleRate, bits = got.bits, device = got.label),
                        )
                    } catch (e: Exception) {
                        capture.stop()
                        throw e
                    }
                    session = s
                    mic = capture
                    // Core's recorder writes 16-bit WAVs, whatever the microphone gives.
                    bytesPerSecond = got.sampleRate.toLong() * 2
                    recording = true
                    open.incrementAndGet()
                    // The take's folder is made as the session starts: said now, so whether it is to
                    // be kept can be written beside it before anything can stop the app.
                    s.snapshot(stripSeconds, rowsAtUnlock, wants)?.status?.takeDir?.let { dir ->
                        takeFolder = dir
                        onRecording?.invoke(dir)
                    }
                    capture.start(
                        onBlock = { block, n -> s.push(block, n) },
                        onShortBlock = { block, n -> s.push(block, n) },
                        onError = { why ->
                            _problem.value = why
                            stop()
                        },
                        // What this microphone was found to carry before is notched out of this take too,
                        // and its own clock correction is the take's.
                        // On the changes' own queue, from whichever thread names it: the reader is not
                        // held up before its first read (DECISIONS 69).
                        // A report Android queued on the main thread can come once the take has gone
                        // from the bench: it is then no other take's (DECISIONS 130).
                        onRouted = { key, name, plugsIn ->
                            if (session === s) {
                                change { it.setInput(key, name, plugsIn) }
                                onInput?.invoke(key, name)
                            }
                        },
                        // Moved to another microphone as it listens: a break, named for it.
                        onRerouted = { key, name, plugsIn ->
                            if (session === s) {
                                val keepsClock = onReroute?.invoke(key, name) ?: true
                                change { it.reroute(name, plugsIn, keepsClock) }
                            }
                        },
                    )
                }
                is Input.File -> {
                    _opened.value = null
                    session = Session.file(config, input.path, input.speed)
                }
                is Input.Demo -> {
                    _opened.value = null
                    session = Session.demo(config, input.watch)
                }
                is Input.Take -> {
                    _opened.value = null
                    session = Session.take(config, input.dir)
                }
            }
        } catch (e: Exception) {
            // Any error, not only the kind looked for: one of another kind left the engine in
            // Starting, its microphone and take open and keeping as FLAC held (DECISIONS 83).
            if (e is CancellationException) throw e
            _problem.value = e.message ?: "The take could not be started."
            if (recording) {
                // A take begun and not started: its files are finished, and it is no longer open.
                mic?.stop()
                mic = null
                try {
                    session?.stop()
                } catch (_: Exception) {
                }
                recording = false
                open.decrementAndGet()
            }
            // No take began: the bench is the last take's again, its snapshot its own (DECISIONS 198).
            unseen.set(null)
            _phase.value = if (_snapshot.value == null) Phase.Idle else Phase.Stopped
            // Nothing was heard: what a Stop lets go on, a start that failed lets go on too.
            try {
                afterStop?.invoke(null)
            } catch (e: Exception) {
                _problem.value = e.message ?: _problem.value
            }
            over()
            return
        }
        _phase.value = Phase.Listening
        startPolling(noted)
    }

    /** The kind of take [input] begins, as the take's snapshot names its source. */
    private fun kindOf(input: Input): String = when (input) {
        is Input.Microphone -> "microphone"
        is Input.File -> "file"
        is Input.Demo -> "demo"
        is Input.Take -> "take"
    }

    /** Poll the take begun as [noted]: its first snapshot on the bench lets that note go. */
    private fun startPolling(noted: Unseen) {
        // The take's own positions table, fetched by a job of its own, one fetch at a time (DECISIONS
        // 50). A fetch asked for while one runs waits in the channel and goes once that one ends, so
        // the table read after Stop is the stopped take's; asked for as a fetch ended, it was lost
        // (DECISIONS 127). Closing the take ends the job.
        val take = session
        val tableAsked = Channel<Unit>(Channel.CONFLATED)
        positionsFetch = work.launch(Dispatchers.IO) {
            tableAsked.consumeEach {
                try {
                    val doc = take?.positions()
                    // Only the take on the bench: one begun since has its own.
                    if (doc != null && session === take) _positions.value = doc
                } catch (_: IllegalStateException) {
                } catch (_: IllegalArgumentException) {
                }
            }
        }
        poll = work.launch {
            var seen = -1L
            // The first look at the room is made at once.
            var roomAsked = SystemClock.elapsedRealtime() - ROOM_EVERY_MS
            val stall = StallWatch()
            while (isActive) {
                // The tablet filling up: the take is stopped and kept while there is room to finish it.
                // Looked at by the clock Android does not set, as the silence below (DECISIONS 154).
                val room = roomLeft
                val now = SystemClock.elapsedRealtime()
                if (room != null && _phase.value == Phase.Listening && now - roomAsked >= ROOM_EVERY_MS) {
                    roomAsked = now
                    if (room() < roomNeeded(_meter.value.seconds, bytesPerSecond)) {
                        _problem.value = "The tablet is nearly full: the take was stopped, and kept as asked."
                        stop()
                    }
                }
                val s = session ?: break
                val m = s.meter() ?: break
                _meter.value = m
                // Stop With No Beat: the watch has stopped and no beat has been heard for the minutes
                // set, so the take is stopped as Stop stops it, on screen or off (#1934).
                if (recording && m.noBeat && _phase.value == Phase.Listening) stop()
                // A microphone whose sound has stopped coming, with no error: said, and unsaid once it
                // comes again (DECISIONS 70). Timed by the clock Android does not set, which counts
                // the tablet's sleep, as the bridge stamps the sound (51): the wall clock steps when
                // the time is set from the network (125).
                if (recording && _phase.value == Phase.Listening) {
                    val stalled = stall.stalled(m.seconds, SystemClock.elapsedRealtime())
                    if (stalled && _problem.value == null) _problem.value = StallWatch.TEXT
                    if (!stalled && _problem.value == StallWatch.TEXT) _problem.value = null
                }
                // Off screen: no snapshot, but a file's or a timed demo's end still stops the take.
                if (!visible && m.ended && _phase.value == Phase.Listening) stop()
                if (visible && (m.passes != seen || dirty)) {
                    seen = m.passes
                    dirty = false
                    try {
                        // The Scope draws the profile's marks, so it asks for both.
                        if (wantProfiles || wantScope) _profiles.value = s.profiles(profileDecibels && wantProfiles)
                        if (wantScope) _scope.value = s.scope(scopeSpan, scopeRing)
                        s.snapshot(stripSeconds, rowsAtUnlock, wants)?.let { snap ->
                            _snapshot.value = snap
                            // The take's own snapshot is on the bench: its note goes, after it, so what
                            // finds the note gone finds this snapshot. Only this take's note: a stopped
                            // take's poll runs on into the next start, which notes its own take before
                            // it ends this poll (DECISIONS 198).
                            unseen.compareAndSet(noted, null)
                            // A take's own table is read only while its pane shows; a test's as it runs.
                            // Fetched on its own, one at a time: built for a take of hours, it took
                            // seconds on the tablet, and the cards and strip waited (DECISIONS 50).
                            if (wantPositions || snap.test != null) tableAsked.trySend(Unit)
                            // A file or a timed demo reached its end.
                            if (snap.ended && _phase.value == Phase.Listening) {
                                snap.error?.let { _problem.value = it }
                                stop()
                            }
                        }
                    } catch (e: IllegalStateException) {
                        _problem.value = e.message ?: "The analysis stopped."
                        if (_phase.value == Phase.Listening) stop()
                    } catch (e: IllegalArgumentException) {
                        // A document the bridge sent that this app could not read: said, never a crash.
                        _problem.value = "A reading could not be shown: ${e.message?.lineSequence()?.firstOrNull() ?: "no reason given"}"
                        if (_phase.value == Phase.Listening) stop()
                    }
                }
                if (lengthS > 0 && _phase.value == Phase.Listening && m.seconds >= lengthS) {
                    stop()
                }
                delay(
                    when {
                        !visible -> 1_000
                        _phase.value == Phase.Listening -> 80
                        else -> 250
                    },
                )
            }
        }
    }

    /**
     * Stop the take: the microphone is let go and core finishes the take's files. The changes made
     * before Stop reach the take first: a position picked a moment before it was dropped, the take
     * stopped by then (DECISIONS 71).
     */
    fun stop() {
        work.launch(Dispatchers.IO) {
            withContext(changes) {}
            gate.withLock { stopLocked() }
        }
    }

    private fun stopLocked() {
        if (_phase.value != Phase.Listening) return
        _phase.value = Phase.Stopping
        // Whatever is thrown on the way, the take ends Stopped and no longer counts as open.
        try {
            try {
                mic?.stop()
            } finally {
                mic = null
            }
            try {
                session?.stop()
            } catch (e: IllegalStateException) {
                _problem.value = e.message ?: "The take could not be finished."
            }
            // The take as it stands once stopped, then kept or let go as asked.
            val last = try {
                session?.snapshot(stripSeconds, rowsAtUnlock, wants)
            } catch (_: IllegalStateException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            last?.let {
                _snapshot.value = it
                // The take's own snapshot: its note goes, where the poll had not let it go (off
                // screen the poll fetches none) (DECISIONS 198).
                unseen.set(null)
            }
            // An input that failed says why, whether or not the screen saw it end.
            last?.error?.let { if (last.ended) _problem.value = it }
            // A take stopped for Stop With No Beat says so, whether or not the screen saw it stop.
            last?.status?.noBeatStop?.let { _note.value = it }
            try {
                afterStop?.invoke(last)
            } catch (e: Exception) {
                _problem.value = "The take could not be kept: ${e.message ?: e.javaClass.simpleName}"
            }
        } finally {
            if (recording) {
                recording = false
                open.decrementAndGet()
            }
            // The microphone's silence is said only while the take listens: once it has stopped, the
            // line goes back to the take's own words, not that it goes on (DECISIONS 128).
            if (_problem.value == StallWatch.TEXT) _problem.value = null
            dirty = true
            _phase.value = Phase.Stopped
            over()
        }
    }

    /** Tell [onOver] the take is over, once it no longer counts as open (DECISIONS 150). */
    private fun over() {
        try {
            onOver?.invoke()
        } catch (e: Exception) {
            _problem.value = e.message ?: _problem.value
        }
    }

    /**
     * Let the engine go, when the screen it served has gone: a take still listening is stopped
     * and kept as asked, then nothing more is polled or held.
     */
    fun close() {
        work.launch(Dispatchers.IO) {
            withContext(changes) {}
            gate.withLock {
                stopLocked()
                closeSession()
            }
            work.cancel()
        }
    }

    private suspend fun closeSession() {
        poll?.cancelAndJoin()
        poll = null
        // A table being built for the take is not waited for: it finishes on a reference of its own,
        // and what it gives is dropped (DECISIONS 84).
        positionsFetch?.cancel()
        positionsFetch = null
        mic?.stop()
        mic = null
        // Off the bench before it is closed: a fetch that ends meanwhile shows nothing of it.
        val s = session
        session = null
        s?.close()
    }

    /**
     * Apply a change to the open take, then draw it. Changes go one at a time, in the order they were
     * made: each was a coroutine of its own on the shared pool, and two close together reached the
     * take either way round (DECISIONS 63).
     */
    private fun change(block: (Session) -> Unit) {
        val s = session ?: return
        work.launch(changes) {
            try {
                block(s)
            } catch (e: IllegalStateException) {
                _problem.value = e.message
            }
            dirty = true
        }
    }

    /**
     * The take on the bench read with a new calibre, beat rate or lift, each changed alone: what else
     * it is read with stays its own, an opened take's not Settings' (DECISIONS 85).
     */
    fun setCalibre(calibre: String) = change { it.setCalibre(calibre) }
    fun setBph(bph: Int?) = change { it.setBph(bph) }
    fun setLift(liftDeg: Double?) = change { it.setLift(liftDeg) }

    /** Stop With No Beat for the take listening: after [minutes] with no beat heard; null is off. */
    fun setNoBeatStop(minutes: Int?) = change { it.setNoBeatStop(minutes) }

    /** How positions are named for the take on the bench: one of core's flags (#1994). */
    fun setPositionNames(flag: String) = change { it.setPositionNames(flag) }

    /** The status line's note, read and put away. */
    fun dismissNote() {
        _note.value = null
    }
    fun setAverage(seconds: Double) = change { it.setAverage(seconds) }
    fun setSettle(seconds: Double) = change { it.setSettle(seconds) }
    fun setClockPpm(ppm: Double?) = change { it.setClockPpm(ppm) }
    fun setPosition(code: String) = change { it.setPosition(code) }
    fun recentre() = change { it.recentre() }
    fun testAction(action: String) = change { it.testAction(action) }

    /** The positions table as core writes it for Copy and Share: "text", "tsv" or "csv". */
    fun positionsReport(format: String): String? = try {
        session?.positionsReport(format)?.takeIf { it.isNotBlank() }
    } catch (e: IllegalStateException) {
        _problem.value = e.message
        null
    }

    /** The reading over [measureSeconds] before [endSeconds], for a Positions Test. */
    fun readingOver(endSeconds: Double, measureSeconds: Double): ReadingOver? = try {
        session?.readingOver(endSeconds, measureSeconds)
    } catch (e: IllegalStateException) {
        _problem.value = e.message
        null
    }

    /** Forget the take on the bench: the cards go back to Not Listening. */
    fun clear() {
        work.launch(Dispatchers.IO) {
            gate.withLock {
                if (_phase.value == Phase.Listening || _phase.value == Phase.Starting) return@withLock
                closeSession()
                _snapshot.value = null
                unseen.set(null)
                _profiles.value = null
                _scope.value = null
                _positions.value = null
                _meter.value = Meter()
                _phase.value = Phase.Idle
            }
        }
    }

    /**
     * Run [block] in its turn with the take's start and Stop, under the engine's own lock: what the
     * bench does to the take's folder waits for a Stop under way to finish, and a start waits for it
     * (DECISIONS 151).
     */
    suspend fun <T> inTurn(block: () -> T): T = withContext(Dispatchers.IO) { gate.withLock { block() } }

    companion object {
        /** How often the room left for a take is looked at while it is heard, ms. */
        const val ROOM_EVERY_MS = 30_000L

        /** A take is stopped while this many seconds of its sound still fit, so it can be finished. */
        const val ROOM_LEAST_S = 120L

        /** From this far into a take, room is kept for an hour's FLAC too, seconds. */
        const val ROOM_HOUR_FROM_S = 55 * 60.0

        /**
         * The room a take needs left at [heardS] seconds into it, written at [bytesPerSecond]:
         * enough to finish it ([ROOM_LEAST_S] of its sound), and from [ROOM_HOUR_FROM_S] on an
         * hour's FLAC too, which core writes beside its WAV as each hour closes, faster than the
         * room is looked at. A FLAC is most often well under its WAV, but can be as large: room
         * for the whole WAV is kept (DECISIONS 53).
         */
        fun roomNeeded(heardS: Double, bytesPerSecond: Long): Long =
            bytesPerSecond * ROOM_LEAST_S + if (heardS >= ROOM_HOUR_FROM_S) bytesPerSecond * 3600 else 0

        /**
         * How far into a take begun with [roomBytes] free, written at [bytesPerSecond], it is
         * stopped for want of room ([roomNeeded]), seconds: the one rule both Listen's look and the
         * looks while it is heard keep to.
         */
        fun stopsAt(roomBytes: Long, bytesPerSecond: Long): Double {
            val fits = roomBytes.toDouble() / bytesPerSecond
            val first = fits - ROOM_LEAST_S
            if (first < ROOM_HOUR_FROM_S) return first.coerceAtLeast(0.0)
            val later = fits - ROOM_LEAST_S - 3600
            return if (later < ROOM_HOUR_FROM_S) ROOM_HOUR_FROM_S else later
        }

        /**
         * The minutes a microphone's take at [sampleRate] can run before it is stopped for room, with
         * [usable] bytes free and [clearable] more that Listen frees itself (the last take not kept):
         * Listen's look, by the rule a take is held to while heard (DECISIONS 53 and 78).
         */
        fun minutesToRun(usable: Long, clearable: Long, sampleRate: Int): Long =
            (stopsAt(usable + clearable, sampleRate.toLong() * 2) / 60).toLong()

        /** How many engines in this process have a microphone's take open, listening or finishing. */
        private val open = AtomicInteger(0)

        /**
         * Whether an engine in this process has a take open: one left running by a screen that
         * has gone, or still finishing its files. Its folder is not to be touched meanwhile.
         */
        fun recordingNow(): Boolean = open.get() > 0
    }
}
