// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import com.sitrelltech.tablettimegrapher.audio.Inputs
import com.sitrelltech.tablettimegrapher.audio.SourceChoice
import com.sitrelltech.tablettimegrapher.core.DemoWatch

/** What the watch is listened to through. */
@Serializable
enum class InputKind(val label: String) {
    Microphone("Microphone"),
    File("Play a File"),
    Demo("Demo Watch"),
}

@Serializable
enum class ThemeChoice(val label: String) {
    System("Match the Tablet"),
    Dark("Dark"),
    Light("Light"),
}

/** The sound pane under the Paper Strip, if any. */
@Serializable
enum class Lower(val title: String) {
    None(""),
    Profile("Tick Tock Profile"),
    Scope("Scope"),
}

/** The pane shown under the reading cards. */
@Serializable
enum class Pane(val title: String) {
    PaperStrip("Paper Strip"),
    Charts("Charts"),
    PositionsTest("Positions Test"),
    Signal("Signal"),
    Takes("Takes"),
}

/**
 * Everything the user can set, kept between runs. The values that bear on
 * a reading (beat rate, lift angle, Average Over, settle) are handed to
 * core as they are; core has the last word on what it takes.
 */
@Serializable
data class AppSettings(
    // The watch.
    val calibre: String = "",
    /** A beat rate set by hand; null is Auto, or the calibre's. */
    val bph: Int? = null,
    /** A lift angle typed in; null takes the calibre's, else core's default. */
    val liftDeg: Double? = null,
    val position: String = "DU",
    /**
     * How positions are named on screen and in reports (#1994): core's "crown" (Crown Up, CU, as
     * before), "hour-up" (3H), "hour-down" (9D) or "pendant" (PU). Saved takes keep their codes.
     */
    val positionNames: String = "crown",
    /** Offer the four 45° stops beside the six positions. */
    val tenPositions: Boolean = false,
    val watchName: String = "",

    // The test period.
    /** Average Over, seconds; null is core's default. */
    val averageS: Double? = null,
    /** How long a test runs, seconds; 0 runs until stopped. */
    val testLengthS: Int = 0,
    /**
     * Stop With No Beat (#1934): a microphone's take stops by itself, as Stop stops it, once no beat
     * has been heard for [noBeatStopMin] minutes. On to begin with, as on the desktop.
     */
    val noBeatStop: Boolean = true,
    /** Its minutes; null is core's own starting minutes. */
    val noBeatStopMin: Int? = null,
    /** Settle after a change of position, seconds; null is core's default. */
    val settleS: Double? = null,

    // The input.
    val input: InputKind = InputKind.Microphone,
    val deviceKey: String = "",
    val source: SourceChoice = SourceChoice.Auto,
    val notchHz: List<Double> = emptyList(),
    /**
     * Listen to a take's first sound for steady tones (a USB connection's whine, say) and notch
     * those out too, and remember what each microphone was found to carry.
     */
    val findTones: Boolean = true,
    /** Each input's known clock error, ppm, by the input's key. */
    val clockPpm: Map<String, Double> = emptyMap(),
    /**
     * The microphone Android routed the last take to, by its key and name: with Whichever Android
     * Picks, the one whose clock correction Settings shows (DECISIONS 68).
     */
    val heardKey: String = "",
    val heardName: String = "",
    val filePath: String = "",
    val fileName: String = "",
    val demo: DemoWatch = DemoWatch(),

    // The display.
    val theme: ThemeChoice = ThemeChoice.Dark,
    val keepScreenOn: Boolean = true,
    val lockLandscape: Boolean = true,
    val textScale: Float = 1.0f,
    val pane: Pane = Pane.PaperStrip,
    val lower: Lower = Lower.Profile,
    /**
     * The plain bench: Listen, Calibre and the three readings, large, over a
     * full-width Paper Strip. Off, the bench has every pane, as the desktop's.
     */
    val plainBench: Boolean = true,

    // The paper strip.
    val stripHalfWidthMs: Double = 10.0,
    /** Seconds of beats the strip shows; null is core's default. */
    val stripSpanS: Double? = null,
    val stripAcross: Boolean = true,
    /** Keep the paper still: the trace is drawn across it and starts again from the first edge. */
    val stripStill: Boolean = false,
    /**
     * The Tick's row and the Tock's are set where each side's unlock came, so they stand the Beat Error
     * card's figure apart, as a bench timegrapher that times each beat's first sound draws them. Off,
     * each dot is at its beat as core times it, nearer the drop, as Open Timegrapher's strip draws it.
     */
    val stripRowsAtUnlock: Boolean = true,
    /**
     * While listening the trace is drawn beat by beat by a pen that moves steadily, a moment behind the
     * sound. Off, the beats of each half second come onto the paper together, as the analysis hands them over.
     */
    val stripSmooth: Boolean = true,
    /**
     * A line through the middle of each row of beats, the beats themselves standing back behind it, so
     * the two rows read as two clean lines as on a bench timegrapher. Off, only the beats.
     */
    val stripLines: Boolean = true,
    /**
     * The line a watch at the rate shown would draw through the beats. Off
     * to begin with, as every line over the paper is: a bench's paper has
     * only the beats on it unless more is asked for.
     */
    val rateLine: Boolean = false,
    /** Draw Over the Strip: each reading as a line on its own scale. */
    val overlayRate: Boolean = false,
    val overlayAmplitude: Boolean = false,
    val overlayBeatError: Boolean = false,
    /** The small line under each reading that shows how it has moved. Off to begin with. */
    val readingTrends: Boolean = false,

    // The Tick Tock Profile, as the desktop app's pane starts.
    /** The level in dB below the loudest point, so a quiet sound shows as clearly as the drop. */
    val profileDecibels: Boolean = false,
    /** Mark the Unlock, Drop and Peak edges. */
    val profileEdges: Boolean = true,
    /** Mark where the three sounds rise. */
    val profileSounds: Boolean = true,
    /** Both sides on one clock, a beat error apart, rather than each from its own drop. */
    val profileSharedClock: Boolean = true,

    // The Scope.
    /** How much of each beat is drawn: one of core info's spans; empty is the span the pane starts with. */
    val scopeSpan: String = "",
    /** How many of the latest beats are drawn over each other; 0 is the pane's own. */
    val scopeRing: Int = 0,

    // The charts.
    val chartRate: Boolean = true,
    val chartAmplitude: Boolean = true,
    val chartBeatError: Boolean = true,

    // Takes.
    val saveTakes: Boolean = true,

    // The Positions Test.
    /** How long each position is measured, seconds; null is the desktop app's minute. */
    val testMeasureS: Double? = null,
)

/**
 * The tones typed into Notch Out, in hertz: each a number above nothing and finite. "Infinity" and
 * "1e999" read as numbers too, and the settings could not then be written: the app fell over as the
 * field was typed in. Which of them the take's sample rate can notch is core's to say, at Listen.
 */
fun typedNotches(typed: String): List<Double> =
    typed.split(',', ' ').mapNotNull { it.trim().toDoubleOrNull() }.filter { it.isFinite() && it > 0 }

/**
 * The settings with each microphone's key as this version writes it: a USB microphone's was its card
 * number too, which a re-plug can change ([Inputs.current], DECISIONS 67).
 */
fun AppSettings.withCurrentKeys(): AppSettings = copy(
    deviceKey = Inputs.current(deviceKey),
    clockPpm = clockPpm.mapKeys { Inputs.current(it.key) },
)

/**
 * The key the input in use keeps its clock correction under: the microphone picked, or with
 * Whichever Android Picks the one it routed the last take to; a file's and the demo watch's apart.
 * Before any take, with nothing picked, it is "", a key no microphone has, kept for the first one
 * heard ([heardFrom]).
 */
fun AppSettings.clockKey(): String = when (input) {
    InputKind.Microphone -> deviceKey.ifEmpty { heardKey }
    InputKind.File -> "file"
    InputKind.Demo -> "demo"
}

/**
 * The settings once Android has routed a take to the microphone [key], [name]: it is the one last
 * heard. A correction typed with Whichever Android Picks before any microphone was known (kept
 * under "") was for this one, the microphone it was applied to, so it is now this one's where it
 * has none of its own (DECISIONS 68).
 */
fun AppSettings.heardFrom(key: String, name: String): AppSettings {
    val loose = clockPpm[""]
    val moved = if (loose != null && deviceKey.isEmpty() && key.isNotEmpty() && key !in clockPpm) clockPpm - "" + (key to loose) else clockPpm
    return copy(heardKey = key, heardName = name, clockPpm = moved)
}

/** The settings, kept in the app's private preferences as one document. */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val state = MutableStateFlow(load())

    val settings: StateFlow<AppSettings> = state.asStateFlow()

    private fun load(): AppSettings {
        val text = prefs.getString(KEY, null) ?: return AppSettings()
        return try {
            json.decodeFromString(AppSettings.serializer(), text).withCurrentKeys()
        } catch (_: SerializationException) {
            // Settings from a version that kept them differently: start afresh.
            AppSettings()
        } catch (_: IllegalArgumentException) {
            AppSettings()
        }
    }

    /**
     * Change the settings and keep them. One change at a time: two from two threads (a file picked
     * while a setting is typed) each read the settings before the other wrote, and one was lost
     * (DECISIONS 63).
     */
    @Synchronized
    fun update(change: (AppSettings) -> AppSettings) {
        val next = change(state.value)
        if (next == state.value) return
        state.value = next
        prefs.edit().putString(KEY, json.encodeToString(AppSettings.serializer(), next)).apply()
    }

    private companion object {
        const val KEY = "settings.json"
    }
}
