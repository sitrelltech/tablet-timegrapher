// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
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
) {
    /** What was opened: Android may give another source or depth than asked. */
    data class Opened(
        val sampleRate: Int,
        val bits: Int,
        val label: String,
        val source: Int,
        val float: Boolean,
        /** The effects found on the input and switched off. */
        val effectsOff: List<String>,
    )

    @Volatile
    private var running = false
    private var reader: Thread? = null
    private var record: AudioRecord? = null
    private var float = true
    private val effects = mutableListOf<AudioEffect>()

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

    private fun switchOff(name: String, available: Boolean, create: () -> AudioEffect?, off: MutableList<String>) {
        if (!available) return
        try {
            val e = create() ?: return
            e.enabled = false
            effects += e
            off += name
        } catch (_: RuntimeException) {
            // An effect the tablet lists but will not hand over: nothing to switch off.
        }
    }

    /** Open the microphone. Throws with the reason when it cannot be opened. */
    fun open(): Opened {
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
        val id = rec.audioSessionId
        switchOff("automatic gain", AutomaticGainControl.isAvailable(), { AutomaticGainControl.create(id) }, off)
        switchOff("noise suppression", NoiseSuppressor.isAvailable(), { NoiseSuppressor.create(id) }, off)
        switchOff("echo cancelling", AcousticEchoCanceler.isAvailable(), { AcousticEchoCanceler.create(id) }, off)
        record = rec
        float = asFloat
        return Opened(
            sampleRate = rec.sampleRate,
            bits = device?.bits ?: 16,
            label = device?.name ?: "Microphone",
            source = usedSource,
            float = asFloat,
            effectsOff = off,
        )
    }

    /**
     * Start reading. Each block goes to [onBlock] (floating point) or
     * [onShortBlock] (16-bit) on the reader's own thread; the array is
     * reused, so take what you need before returning. Before the first
     * block, [onRouted] is told which microphone Android routed to: its
     * key ([InputDevice.key]), its name, and whether it plugs in.
     */
    fun start(
        onBlock: (FloatArray, Int) -> Unit,
        onShortBlock: (ShortArray, Int) -> Unit,
        onError: (String) -> Unit,
        onRouted: (String, String, Boolean) -> Unit = { _, _, _ -> },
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
                onRouted(
                    named?.key ?: device?.key ?: Inputs.UNNAMED_KEY,
                    named?.name ?: device?.name ?: "Microphone",
                    (named ?: device)?.plugsIn ?: false,
                )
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
    fun stop() {
        running = false
        reader?.join(2_000)
        reader = null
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
