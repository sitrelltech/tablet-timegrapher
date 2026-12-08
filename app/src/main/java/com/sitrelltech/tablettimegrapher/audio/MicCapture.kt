// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.Process
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * The microphone, read on a thread of its own and handed on a block at a
 * time. Nothing here looks at the sound: the blocks go to the bridge as
 * they come.
 *
 * Automatic gain, noise suppression and echo cancelling are switched off
 * where the tablet has them: each reshapes a tick, and automatic gain in
 * particular spoils the readings.
 *
 * [open] first, to learn what Android gave; then [start] once something is
 * ready to take the blocks.
 */
class MicCapture(
    private val device: InputDevice?,
    private val source: Int,
    private val wantedRate: Int,
) : SoundCapture {
    /** What was opened: Android may give another source or depth than asked. */
    data class Opened(
        val sampleRate: Int,
        val bits: Int,
        val label: String,
        val source: Int,
        val float: Boolean,
        /** The effects found on the input and switched off. */
        val effectsOff: List<String>,
        /** The effects found on the input that Android would not switch off (DECISIONS 133). */
        val effectsOn: List<String> = emptyList(),
    )

    @Volatile
    private var running = false
    private var reader: Thread? = null
    private var record: AudioRecord? = null
    private var float = true
    private val effects = mutableListOf<AudioEffect>()

    /** What hears the recording moved to another microphone, while it is read. */
    @Volatile
    private var movesHeard: Moves? = null

    /**
     * Tells [onRerouted] of each microphone Android moves the recording to, from the one it was
     * first routed to, [heard]; a change of route that leaves it on the same microphone is none.
     * Where Android had not yet named the first ([heard] null, the take started as [assumed]), its
     * first report names it, through [onRouted], and is no move.
     */
    private class Moves(
        @Volatile private var heard: String?,
        private val assumed: String,
        private val onRouted: (String, String, Boolean) -> Unit,
        private val onRerouted: (String, String, Boolean) -> Unit,
    ) : AudioRouting.OnRoutingChangedListener {
        override fun onRoutingChanged(router: AudioRouting) {
            val now = router.routedDevice?.let(Inputs::describe) ?: return
            val route = routeOf(heard, assumed, now.key)
            heard = now.key
            when (route) {
                Route.Same -> {}
                Route.Named -> onRouted(now.key, now.name, now.plugsIn)
                Route.Moved -> onRerouted(now.key, now.name, now.plugsIn)
            }
        }
    }

    /** What a report of Android's routing is to a take being read. */
    enum class Route { Same, Named, Moved }

    companion object {
        /**
         * What Android's report that the recording is on the microphone [now] is, where it was on
         * [heard], or not yet named by Android ([heard] null, the take started as [assumed]): the
         * same microphone; the take's own microphone named at last; or a move to another
         * (DECISIONS 69).
         */
        fun routeOf(heard: String?, assumed: String, now: String): Route = when {
            now == heard -> Route.Same
            heard == null && now == assumed -> Route.Same
            heard == null -> Route.Named
            else -> Route.Moved
        }
    }

    @SuppressLint("MissingPermission") // The caller asks for RECORD_AUDIO first.
    private fun tryOpen(source: Int, rate: Int, float: Boolean): AudioRecord? {
        val encoding = if (float) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, encoding)
        if (min <= 0) return null
        // Two seconds in hand, so a busy moment loses no sound.
        val frame = if (float) 4 else 2
        val bytes = max(min, rate * frame * 2)
        return try {
            val r = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(encoding)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bytes)
                .build()
            if (r.state == AudioRecord.STATE_INITIALIZED) r else {
                r.release()
                null
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun switchOff(
        name: String,
        available: Boolean,
        create: () -> AudioEffect?,
        off: MutableList<String>,
        on: MutableList<String>,
    ) {
        if (!available) return
        val e = try {
            create()
        } catch (_: RuntimeException) {
            // An effect the tablet lists but will not hand over: nothing to switch off.
            null
        } ?: return
        effects += e
        // Listed as off only where Android answers that it switched it off and it reads off; one left
        // on, or that throws when asked, is said to be on (DECISIONS 133).
        val switchedOff = try {
            e.setEnabled(false) == AudioEffect.SUCCESS && !e.enabled
        } catch (_: RuntimeException) {
            false
        }
        if (switchedOff) off += name else on += name
    }

    /** Open the microphone. Throws with the reason when it cannot be opened. */
    override fun open(): Opened {
        check(record == null) { "the microphone is already open" }
        // Floating point first, then 16-bit; the asked source first, then
        // the ones every tablet has.
        val sources = listOf(source, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC).distinct()
        var found: Triple<AudioRecord, Int, Boolean>? = null
        search@ for (s in sources) {
            for (asFloat in listOf(true, false)) {
                val r = tryOpen(s, wantedRate, asFloat)
                if (r != null) {
                    found = Triple(r, s, asFloat)
                    break@search
                }
            }
        }
        val (rec, usedSource, asFloat) = found
            ?: throw IllegalStateException("The microphone could not be opened at $wantedRate Hz.")
        device?.let { rec.preferredDevice = it.info }
        val off = mutableListOf<String>()
        val on = mutableListOf<String>()
        val id = rec.audioSessionId
        switchOff("automatic gain", AutomaticGainControl.isAvailable(), { AutomaticGainControl.create(id) }, off, on)
        switchOff("noise suppression", NoiseSuppressor.isAvailable(), { NoiseSuppressor.create(id) }, off, on)
        switchOff("echo cancelling", AcousticEchoCanceler.isAvailable(), { AcousticEchoCanceler.create(id) }, off, on)
        record = rec
        float = asFloat
        return Opened(
            sampleRate = rec.sampleRate,
            bits = device?.bits ?: 16,
            label = device?.name ?: "Microphone",
            source = usedSource,
            float = asFloat,
            effectsOff = off,
            effectsOn = on,
        )
    }

    /**
     * Start reading. Each block goes to [onBlock] (floating point) or
     * [onShortBlock] (16-bit) on the reader's own thread; the array is
     * reused, so take what you need before returning. Before the first
     * block, [onRouted] is told which microphone Android routed to: its
     * key ([InputDevice.key]), its name, and whether it plugs in. Should
     * Android move the recording to another as it goes (a USB microphone
     * pulled, or come back), [onRerouted] is told the same of that one, on
     * the main thread (DECISIONS 69).
     */
    override fun start(
        onBlock: (FloatArray, Int) -> Unit,
        onShortBlock: (ShortArray, Int) -> Unit,
        onError: (String) -> Unit,
        onRouted: (String, String, Boolean) -> Unit,
        onRerouted: (String, String, Boolean) -> Unit,
    ) {
        val rec = checkNotNull(record) { "open the microphone first" }
        check(reader == null) { "the microphone is already being read" }
        running = true
        val rate = rec.sampleRate
        val asFloat = float
        reader = thread(name = "tg-microphone", isDaemon = true) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            // A tenth of a second a read, as core asks of a live input.
            val frames = max(rate / 10, 1)
            val floats = if (asFloat) FloatArray(frames) else null
            val shorts = if (asFloat) null else ShortArray(frames)
            try {
                rec.startRecording()
                if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    onError("The microphone did not start. Another app may be using it.")
                    return@thread
                }
                // Android names the microphone it routed to a moment after it starts; the sound
                // waits in the microphone's own buffer meanwhile.
                var routed = rec.routedDevice
                var waited = 0
                while (routed == null && waited < 10 && running) {
                    Thread.sleep(20)
                    routed = rec.routedDevice
                    waited++
                }
                val named = routed?.let(Inputs::describe)
                val heard = named?.key ?: device?.key ?: Inputs.UNNAMED_KEY
                onRouted(heard, named?.name ?: device?.name ?: "Microphone", (named ?: device)?.plugsIn ?: false)
                // Each move to another microphone, said once; the microphone itself, if Android names
                // it only now.
                val moves = Moves(named?.key, heard, onRouted, onRerouted)
                rec.addOnRoutingChangedListener(moves, Handler(Looper.getMainLooper()))
                movesHeard = moves
                while (running) {
                    val n = if (floats != null) {
                        rec.read(floats, 0, frames, AudioRecord.READ_BLOCKING)
                    } else {
                        rec.read(shorts!!, 0, frames)
                    }
                    when {
                        n > 0 && floats != null -> onBlock(floats, n)
                        n > 0 -> onShortBlock(shorts!!, n)
                        n < 0 -> {
                            if (running) onError("The microphone stopped (Android error $n).")
                            break
                        }
                        // Nothing read, which Android gives only as the recording is stopped: not read
                        // again at once, over and over, at this thread's priority (DECISIONS 132).
                        n == 0 && running -> Thread.sleep(5)
                    }
                }
            } catch (e: IllegalStateException) {
                if (running) onError("The microphone stopped: ${e.message ?: "no reason given"}.")
            } finally {
                try {
                    rec.stop()
                } catch (_: IllegalStateException) {
                    // Never started, or already stopped.
                }
            }
        }
    }

    /** The microphone Android actually routed to, once reading has begun. */
    fun routedName(): String? = record?.routedDevice?.let(Inputs::describe)?.name

    /** Stop reading and let the microphone go. Waits for the reader's last block. */
    override fun stop() {
        running = false
        // A read waiting on a microphone that has stopped sending, with no error, returns at once:
        // only letting the microphone go woke it, after the wait below (DECISIONS 129).
        try {
            record?.stop()
        } catch (_: IllegalStateException) {
            // Not set up as a recording: no read to wake.
        }
        reader?.join(2_000)
        reader = null
        movesHeard?.let { record?.removeOnRoutingChangedListener(it) }
        movesHeard = null
        effects.forEach {
            try {
                it.release()
            } catch (_: RuntimeException) {
                // Already gone with the microphone.
            }
        }
        effects.clear()
        record?.release()
        record = null
    }
}
