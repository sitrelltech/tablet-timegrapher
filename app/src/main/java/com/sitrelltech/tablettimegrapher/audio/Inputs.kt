// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaRecorder

/** How Android is asked to treat the microphone's sound before the app gets it. */
enum class SourceChoice(val label: String, val caption: String) {
    Auto(
        "Automatic",
        "Unprocessed where the tablet offers it, otherwise Voice Recognition.",
    ),
    Unprocessed(
        "Unprocessed",
        "The sound as the microphone gives it: no gain control, no noise suppression.",
    ),
    VoiceRecognition(
        "Voice Recognition",
        "Tuned for speech recognition: no automatic gain on most tablets.",
    ),
    Microphone(
        "Microphone",
        "Android's default. It may apply automatic gain, which spoils readings.",
    ),
}

/** A microphone the tablet offers: built in, or plugged in. */
data class InputDevice(
    /** Stays the same across restarts and re-plugging, unlike Android's own id ([Inputs.keyOf]). */
    val key: String,
    val name: String,
    val kind: String,
    val usb: Boolean,
    val sampleRates: List<Int>,
    val bits: Int,
    val info: AudioDeviceInfo,
) {
    /** Whether it has a plug to pull and put back: what to try when its sound keeps cutting out. */
    val plugsIn: Boolean get() = usb || kind == "Wired Headset" || kind == "Line In"
}

object Inputs {
    /** The key of "whichever microphone Android picks". */
    const val DEFAULT_KEY = ""

    /** The key a microphone's steady tones are remembered under where Android does not say which it is. */
    const val UNNAMED_KEY = "unnamed"

    private fun isUsb(type: Int) =
        type == AudioDeviceInfo.TYPE_USB_DEVICE || type == AudioDeviceInfo.TYPE_USB_ACCESSORY ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET

    /**
     * The key a microphone is known by, its clock correction and its steady tones kept under: its
     * kind and its name, and for any but a USB one its address (a built-in microphone's place on
     * the tablet, a Bluetooth one's own address). A USB microphone's address is only the card
     * number Android gave it this time, so it is left out: plugged in again it keeps its key. Two
     * USB microphones of one model are one to the app, as Android gives no serial number to tell
     * them by without asking for the device (DECISIONS 67).
     */
    fun keyOf(type: Int, product: String, address: String?): String {
        // A colon in a name would read as the end of it.
        val name = product.replace(':', ' ')
        return if (isUsb(type)) "$type:$name" else "$type:$name:${address.orEmpty()}"
    }

    /** The name in a microphone's [key], for words about one that is not plugged in. */
    fun nameOf(key: String): String = key.split(':').getOrNull(1)?.takeIf { it.isNotBlank() } ?: "the one picked"

    /**
     * A key as an earlier version wrote it, as this one writes it: a USB microphone's card number left
     * out. Its name was all between the first colon and the last, any colon in it kept.
     */
    fun current(key: String): String {
        val type = key.substringBefore(':').toIntOrNull() ?: return key
        if (!isUsb(type)) return key
        val first = key.indexOf(':')
        val last = key.lastIndexOf(':')
        return if (last > first) keyOf(type, key.substring(first + 1, last), null) else key
    }

    private fun kindOf(type: Int): String? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built In"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB Headset"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset"
        AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Line In"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth"
        // Telephony, the remote submix and the like carry no watch.
        else -> null
    }

    private fun bitsOf(encodings: IntArray): Int = when {
        encodings.contains(AudioFormat.ENCODING_PCM_32BIT) -> 32
        encodings.contains(AudioFormat.ENCODING_PCM_24BIT_PACKED) -> 24
        else -> 16
    }

    /** [d] as the app names it; null for an input that carries no watch. */
    fun describe(d: AudioDeviceInfo): InputDevice? {
        val kind = kindOf(d.type) ?: return null
        val product = d.productName?.toString()?.trim().orEmpty()
        val name = when {
            d.type == AudioDeviceInfo.TYPE_BUILTIN_MIC -> {
                val where = d.address?.takeIf { it.isNotBlank() }
                if (where != null) "Built-In Microphone ($where)" else "Built-In Microphone"
            }
            product.isNotEmpty() -> "$product ($kind)"
            else -> kind
        }
        return InputDevice(
            key = keyOf(d.type, product, d.address),
            name = name,
            kind = kind,
            usb = kind.startsWith("USB"),
            sampleRates = d.sampleRates.sorted(),
            bits = bitsOf(d.encodings),
            info = d,
        )
    }

    /** Every microphone on offer now, USB ones first: a contact microphone is the one to use. */
    fun list(context: Context): List<InputDevice> {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .filter { it.isSource }
            .mapNotNull(::describe)
            .sortedWith(compareByDescending<InputDevice> { it.usb }.thenBy { it.name })
    }

    fun find(context: Context, key: String): InputDevice? =
        if (key == DEFAULT_KEY) null else list(context).firstOrNull { it.key == key }

    /** Whether this tablet says its Unprocessed source really is unprocessed. */
    fun offersUnprocessed(context: Context): Boolean {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
    }

    /** Android's audio source for [choice] on this tablet. */
    fun sourceFor(context: Context, choice: SourceChoice): Int = when (choice) {
        SourceChoice.Auto ->
            if (offersUnprocessed(context)) MediaRecorder.AudioSource.UNPROCESSED
            else MediaRecorder.AudioSource.VOICE_RECOGNITION
        SourceChoice.Unprocessed -> MediaRecorder.AudioSource.UNPROCESSED
        SourceChoice.VoiceRecognition -> MediaRecorder.AudioSource.VOICE_RECOGNITION
        SourceChoice.Microphone -> MediaRecorder.AudioSource.MIC
    }

    fun sourceName(source: Int): String = when (source) {
        MediaRecorder.AudioSource.UNPROCESSED -> SourceChoice.Unprocessed.label
        MediaRecorder.AudioSource.VOICE_RECOGNITION -> SourceChoice.VoiceRecognition.label
        else -> SourceChoice.Microphone.label
    }

    /** The sample rate to ask [device] for: core's preferred rate where it is offered. */
    fun rateFor(device: InputDevice?, preferred: Int): Int {
        val rates = device?.sampleRates.orEmpty()
        if (rates.isEmpty() || rates.contains(preferred)) return preferred
        return rates.minBy { kotlin.math.abs(it - preferred) }
    }
}
