// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * The documents the bridge sends, as Kotlin reads them. These are core's
 * figures and words carried as they came: nothing here is worked out.
 */
val BridgeJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

/** A heading and its sentence: what a card says in a figure's place. */
@Serializable
data class Words(val title: String, val text: String)

/** A caveat in core's short words and core's sentence. */
@Serializable
data class Fact(
    val short: String,
    val long: String,
    val shorter: List<String> = emptyList(),
)

@Serializable
data class ShortLong(val short: String, val long: String)

@Serializable
data class RateCard(
    val figure: String? = null,
    val pm: String? = null,
    val unit: String = "s/d",
    val wait: Words? = null,
    val chips: List<Fact> = emptyList(),
    val clock: ShortLong? = null,
    /** The beat rate heard, where a rate is set (#2223): core's line, its short form and its sentence. */
    val heard: Heard? = null,
)

/** The beat rate heard beside the rate set, in core's words: "Heard 17570 bph · −430 bph". */
@Serializable
data class Heard(val line: String = "", val short: String = "", val hover: String = "")

@Serializable
data class AmplitudeCard(
    val figure: String? = null,
    val pm: String? = null,
    val tick: String? = null,
    val tock: String? = null,
    val wait: Words? = null,
    val chips: List<Fact> = emptyList(),
)

@Serializable
data class BeatErrorCard(
    val figure: String? = null,
    val pm: String? = null,
    val unit: String = "ms",
    val source: String? = null,
    @SerialName("source_label") val sourceLabel: String? = null,
    /** Where the figure is the unlock's, the drop's beside it: the gap between the strip's two rows of dots. */
    @SerialName("drop_figure") val dropFigure: String? = null,
    /** What the figure is timed from and its angle, said when the figure is pressed. */
    val about: List<String> = emptyList(),
    val greyed: Boolean = false,
    val wait: Words? = null,
    val chips: List<Fact> = emptyList(),
)

@Serializable
data class BeatRate(
    val set: Int? = null,
    val from: String? = null,
    @SerialName("auto_figure") val autoFigure: String? = null,
    @SerialName("auto_text") val autoText: String? = null,
    @SerialName("set_aside") val setAside: String? = null,
)

@Serializable
data class Lift(
    val deg: Double,
    val known: Boolean = false,
    val words: String = "",
    @SerialName("default_why") val defaultWhy: String? = null,
)

@Serializable
data class Cards(
    val unheard: Words? = null,
    val rate: RateCard = RateCard(),
    val amplitude: AmplitudeCard = AmplitudeCard(),
    @SerialName("beat_error") val beatError: BeatErrorCard = BeatErrorCard(),
    @SerialName("beat_rate") val beatRate: BeatRate = BeatRate(),
    val lift: Lift,
)

@Serializable
data class Notice(@SerialName("at_s") val atS: Double, val text: String)

/** A steady tone that came up after a take's notches were fixed. */
@Serializable
data class ToneSeen(val hz: Double = 0.0, @SerialName("at_s") val atS: Double = 0.0, val text: String = "")

/** The steady tones a take is read without, and those that have come up in it since (bridge/src/tones.rs). */
@Serializable
data class Tones(
    /** The take's first sound is still held for them to be found in. */
    val finding: Boolean = false,
    @SerialName("notched_hz") val notchedHz: List<Double> = emptyList(),
    /** "Notched out 9, 10 and 13.5 kHz"; null where the take is read with every tone left in. */
    val text: String? = null,
    @SerialName("typed_hz") val typedHz: List<Double> = emptyList(),
    @SerialName("found_hz") val foundHz: List<Double> = emptyList(),
    @SerialName("known_hz") val knownHz: List<Double> = emptyList(),
    @SerialName("came_up") val cameUp: List<ToneSeen> = emptyList(),
    /** What to do about those, in a line; null where none has come up. */
    @SerialName("came_up_text") val cameUpText: String? = null,
)

/** An input whose sound keeps stopping and coming back: how often of late, and the line to say so. */
@Serializable
data class CuttingOut(val times: Int = 0, @SerialName("over_s") val overS: Double = 0.0, val text: String = "")

@Serializable
data class Status(
    val limits: List<Fact> = emptyList(),
    val signal: String? = null,
    val notices: List<Notice> = emptyList(),
    @SerialName("take_dir") val takeDir: String? = null,
    val saving: Boolean = false,
    @SerialName("record_error") val recordError: String? = null,
    val tones: Tones = Tones(),
    /** Null while the sound holds, and once a take has stopped. */
    @SerialName("cutting_out") val cuttingOut: CuttingOut? = null,
    /**
     * Why the take stopped by itself, in core's words: no beat heard for the minutes Stop With No
     * Beat is set to (#1934). Null for any other take.
     */
    @SerialName("no_beat_stop") val noBeatStop: String? = null,
)

/** The strip's beats, flat: each beat's time (s), lead (ms, positive early) and side (0 Tick, 1 Tock). */
class Beats(val time: DoubleArray, val leadMs: FloatArray, val side: ByteArray) {
    val size: Int get() = time.size

    companion object {
        val EMPTY = Beats(DoubleArray(0), FloatArray(0), ByteArray(0))
    }
}

object BeatsSerializer : KSerializer<Beats> {
    private val rows = ListSerializer(ListSerializer(Double.serializer()))
    override val descriptor: SerialDescriptor = rows.descriptor

    override fun deserialize(decoder: Decoder): Beats {
        val array = (decoder as JsonDecoder).decodeJsonElement().jsonArray
        val n = array.size
        val time = DoubleArray(n)
        val lead = FloatArray(n)
        val side = ByteArray(n)
        for (i in 0 until n) {
            val row = array[i] as JsonArray
            time[i] = row[0].jsonPrimitive.double
            lead[i] = row[1].jsonPrimitive.double.toFloat()
            side[i] = row[2].jsonPrimitive.double.toInt().toByte()
        }
        return Beats(time, lead, side)
    }

    override fun serialize(encoder: Encoder, value: Beats) {
        val out = List(value.size) { i ->
            listOf(value.time[i], value.leadMs[i].toDouble(), value.side[i].toDouble())
        }
        encoder.encodeSerializableValue(rows, out)
    }
}

@Serializable
data class Move(@SerialName("at_s") val atS: Double, val code: String, val label: String)

/** A number at a round step of a scale, as core writes it. */
@Serializable
data class AxisTick(val v: Double, val text: String)

/**
 * A reading drawn over the strip on its own scale (bridge/src/overlay.rs):
 * its names, its scale's round ends and step, a number at each step, and
 * the pieces of its line as time and value.
 */
@Serializable
data class StripOverlay(
    val key: String,
    val name: String = "",
    val short: String = "",
    @SerialName("unit_line") val unitLine: String = "",
    val scale: List<Double> = emptyList(),
    val ticks: List<AxisTick> = emptyList(),
    val runs: List<List<List<Double>>> = emptyList(),
)

@Serializable
data class Strip(
    @SerialName("span_s") val spanS: Double = 30.0,
    @SerialName("period_s") val periodS: Double? = null,
    val generation: Long = 0,
    /** Where the two rows are set: "beat", each dot at its beat; "unlock", each row where its side's unlock came. */
    val rows: String = "beat",
    @Serializable(with = BeatsSerializer::class) val beats: Beats = Beats.EMPTY,
    val breaks: List<Double> = emptyList(),
    val moves: List<Move> = emptyList(),
    val settles: List<List<Double>> = emptyList(),
    val overlays: List<StripOverlay> = emptyList(),
)

/**
 * The take's readings over time, for the Charts. Where the readings have a gap (a break, a settle),
 * the bridge puts an empty row in it, every value null, so no line is drawn across (DECISIONS 176).
 */
@Serializable
data class Trend(
    @SerialName("t_s") val t: List<Double> = emptyList(),
    val rate: List<Double?> = emptyList(),
    val amplitude: List<Double?> = emptyList(),
    val tick: List<Double?> = emptyList(),
    val tock: List<Double?> = emptyList(),
    @SerialName("beat_error") val beatError: List<Double?> = emptyList(),
    @SerialName("beat_error_source") val beatErrorSource: List<String?> = emptyList(),
    /** The empty rows, one in each gap in the readings, by their place among the rows. */
    val gaps: List<Int> = emptyList(),
    /** Read before the latest change to what it rests on (Average Over, say), and being read again. */
    val behind: Boolean = false,
) {
    /** How many readings there are: the rows less the empty ones. */
    val points: Int get() = t.size - gaps.size
}

@Serializable
data class Spark(
    @SerialName("span_s") val spanS: Double = 60.0,
    @SerialName("t_s") val t: List<Double> = emptyList(),
    val rate: List<Double?> = emptyList(),
    val amplitude: List<Double?> = emptyList(),
    @SerialName("beat_error") val beatError: List<Double?> = emptyList(),
)

/** How the watch is seen in a position (core's `pose`): which side faces you, which hour is up, where the crown is. */
@Serializable
data class Pose(
    /** "dial" or "back". */
    val face: String = "dial",
    /** The hour at the top, degrees clockwise from 12H on the dial; null lying flat. */
    @SerialName("top_deg") val topDeg: Double? = null,
    /** Where the crown is on the drawing, degrees clockwise from its top. */
    @SerialName("crown_deg") val crownDeg: Double = 90.0,
)

@Serializable
data class PositionDoc(
    val code: String,
    val witschi: String = "",
    val name: String = "",
    val label: String = "",
    val description: String = "",
    val vertical: Boolean = false,
    val pose: Pose = Pose(),
    /** How each of core's four namings shows it, by its flag (#1994). */
    val named: Map<String, NamedPosition> = emptyMap(),
) {
    /** As the names [flag] chooses show it; as Crown's where core gave no such naming. */
    fun shown(flag: String): NamedPosition = named[flag] ?: NamedPosition(code, name, label)
}

/** A position as one of core's namings shows it (#1994): "3H", "3 Up", "3 Up (3H)". */
@Serializable
data class NamedPosition(val short: String = "", val words: String = "", val label: String = "")

/** One of core's ways of naming the positions (#1994): its flag, its name and what it shows. */
@Serializable
data class Naming(val flag: String = "", val title: String = "", val example: String = "")

@Serializable
data class SourceDoc(val kind: String = "", val label: String = "", @SerialName("sample_rate") val sampleRate: Int = 0)

/**
 * What a take is read with, as it was given: its calibre's name, and the beat rate and lift set for
 * it, null where they are its calibre's, found or core's default. A take opened from Takes has its
 * own, not Settings' (DECISIONS 85).
 */
@Serializable
data class Given(
    val calibre: String = "",
    val bph: Int? = null,
    @SerialName("lift_deg") val liftDeg: Double? = null,
)

/** Everything the bench draws, as core gave it at one moment. */
@Serializable
data class Snapshot(
    val state: String,
    val ended: Boolean = false,
    val error: String? = null,
    @SerialName("recorded_s") val recordedS: Double = 0.0,
    @SerialName("recorded_text") val recordedText: String = "",
    /** A take opened from Takes being read whole, or read whole again at a beat rate picked (DECISIONS 106). */
    @SerialName("being_read") val beingRead: Boolean = false,
    /** How far the read has got while an opened take is read whole, of a read again too: for the Listen card. */
    @SerialName("read_text") val readText: String? = null,
    @SerialName("sample_rate") val sampleRate: Int = 0,
    @SerialName("average_s") val averageS: Double = 10.0,
    @SerialName("settle_s") val settleS: Double = 0.0,
    @SerialName("settling_left_s") val settlingLeftS: Double? = null,
    @SerialName("clock_ppm") val clockPpm: Double? = null,
    @SerialName("beats_heard") val beatsHeard: Int = 0,
    val passes: Long = 0,
    val position: PositionDoc,
    val test: TestSummary? = null,
    val calibre: String? = null,
    val given: Given? = null,
    val watch: String = "",
    val reading: JsonObject? = null,
    val cards: Cards,
    val status: Status = Status(),
    val strip: Strip = Strip(),
    val trend: Trend = Trend(),
    /** The trend's revision, where it was asked for: sent, or left out as the one held ([trendUnchanged]). */
    @SerialName("trend_rev") val trendRev: Long = 0,
    /**
     * The trend was left out, being the one at [trendRev] that the asker said it holds: [Session] puts
     * the one it keeps in its place, so every snapshot it gives is whole (DECISIONS 177).
     */
    @SerialName("trend_unchanged") val trendUnchanged: Boolean = false,
    val spark: Spark = Spark(),
    val source: SourceDoc? = null,
) {
    val listening: Boolean get() = state == "listening"
}

/** A stretch of the take the Positions Test did not use, as the strip marks it. */
@Serializable
data class Unused(
    @SerialName("from_s") val fromS: Double,
    @SerialName("to_s") val toS: Double,
    val label: String,
    val settling: Boolean = false,
)

/** The Positions Test on the bench, as every screen shows it. */
@Serializable
data class TestSummary(
    val name: String = "Positions Test",
    val running: Boolean = false,
    val phase: String = "",
    val step: Int = 1,
    val of: Int = 6,
    val code: String = "",
    /** The step as the status line names it: "CR, 6 of 6". */
    val status: String = "",
    val whole: Boolean = false,
    @SerialName("measured_count") val measuredCount: Int = 0,
    @SerialName("stop_question") val stopQuestion: String = "",
    @SerialName("stop_text") val stopText: String = "",
    val unused: List<Unused> = emptyList(),
    val measured: List<List<Double>> = emptyList(),
)

@Serializable
data class TestButton(val label: String, val action: String, val primary: Boolean = false, val hint: String = "")

@Serializable
data class TestChip(val code: String, val state: String, val short: String? = null)

/** The step panel while a test runs: where it is, what happens next, and its buttons. */
@Serializable
data class TestBanner(
    val title: String,
    val detail: String = "",
    val progress: Double = 0.0,
    val phase: String = "",
    val first: TestButton? = null,
    val restart: TestButton? = null,
    val chips: List<TestChip> = emptyList(),
    val position: PositionDoc? = null,
)

/** One row of a positions table, its cells already written by core's rules. */
@Serializable
data class PositionRowDoc(
    val code: String,
    val label: String,
    /** "read", "live" (being measured, figures so far), "status" (words in the figures' place) or "todo". */
    val state: String = "todo",
    val duration: String? = null,
    val rate: String? = null,
    @SerialName("from_average") val fromAverage: String? = null,
    val amplitude: String? = null,
    @SerialName("beat_error") val beatError: String? = null,
    @SerialName("beat_error_dimmed") val beatErrorDimmed: Boolean = false,
    @SerialName("beat_error_hover") val beatErrorHover: String? = null,
    val status: String? = null,
    val quiet: Boolean = false,
    val hint: String? = null,
)

/** The Average or the Largest Difference row. */
@Serializable
data class SummaryRow(
    val label: String,
    val of: String? = null,
    val hint: String? = null,
    val rate: String = "",
    val amplitude: String = "",
    @SerialName("beat_error") val beatError: String = "",
    @SerialName("beat_error_hover") val beatErrorHover: String? = null,
)

/** One position's lane of a position line (core's `position_line::Lane`). */
@Serializable
data class LaneDoc(
    val position: String,
    val group: String = "",
    val name: String = "",
    val value: Double? = null,
    val text: String? = null,
    val figure: String? = null,
    val hover: String = "",
    /** The full-wind test's figure at this position, in a 24 hour half. */
    @SerialName("full_wind") val fullWind: Double? = null,
)

@Serializable
data class AverageLineDoc(
    val of: String = "",
    val name: String = "",
    val value: Double,
    val text: String = "",
    val hover: String = "",
)

/** One measure's position line: its lanes, its averages and the axis core gives it. */
@Serializable
data class PositionLineDoc(
    val series: String,
    val title: String,
    val unit: String = "",
    val lanes: List<LaneDoc> = emptyList(),
    val averages: List<AverageLineDoc> = emptyList(),
    /** Low end, high end and step. */
    val axis: List<Double>? = null,
    /** Each lane's ± bar, low and high, where core gives one. */
    val bars: List<List<Double>?> = emptyList(),
    /** In a 24 hour half: what the solid and the hollow dots are. */
    val key: List<String>? = null,
)

@Serializable
data class ColumnDoc(val name: String, val unit: String = "", val hint: String = "", val strong: Boolean = false)

@Serializable
data class ComparisonRow(val label: String, val cells: List<String> = emptyList())

/** The full-wind test and the 24 hour half side by side (core's `session::comparison`). */
@Serializable
data class ComparisonDoc(
    val heading: String = "",
    val columns: List<ColumnDoc> = emptyList(),
    val rows: List<ComparisonRow> = emptyList(),
    /** Im and Ie, in core's names. */
    val line: String = "",
    @SerialName("line_hint") val lineHint: String = "",
    /** Why the amplitude change is not given, where it isn't. */
    val note: String? = null,
)

/** The Positions Test pane as core gave it: a test's step panel and table, or a take's own table. */
@Serializable
data class PositionsDoc(
    /** "test", "take" or "none". */
    val kind: String = "none",
    val heading: String? = null,
    @SerialName("heading_hint") val headingHint: String? = null,
    val banner: TestBanner? = null,
    val running: Boolean = false,
    val rows: List<PositionRowDoc> = emptyList(),
    val read: Int = 0,
    @SerialName("has_duration") val hasDuration: Boolean = false,
    val average: SummaryRow? = null,
    val largest: SummaryRow? = null,
    val facts: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
    @SerialName("dim_key") val dimKey: String? = null,
    @SerialName("beat_error_head_hint") val beatErrorHeadHint: String? = null,
    val note: String? = null,
    val footer: String? = null,
    val info: List<String> = emptyList(),
    val lines: List<PositionLineDoc> = emptyList(),
    @SerialName("can_report") val canReport: Boolean = false,
    @SerialName("settle_text") val settleText: String? = null,
    @SerialName("measure_text") val measureText: String? = null,
    /** Under a table's heading: an earlier test's time, watch and calibre. */
    val line: String? = null,
    /** In a 24 hour half: the full-wind test's own table. */
    val earlier: PositionsDoc? = null,
    val comparison: ComparisonDoc? = null,
)

@Serializable
data class TakeFile(val name: String, val bytes: Long = 0)

/**
 * The parts of a snapshot drawn only by a pane or a switch, as bits for the bridge (its `Wants`):
 * each is sent only while something on the screen draws it. The take's trend alone was four fifths
 * of every snapshot from ten minutes on, to a screen with no chart (DECISIONS 48).
 */
object SnapshotParts {
    /** The take's trend, for the Charts. */
    const val TREND = 1

    /** The last minute's readings, for the line under each reading. */
    const val SPARK = 2

    /** The reading as core writes it, for the rate line over the strip. */
    const val READING = 4
    const val OVERLAY_RATE = 8
    const val OVERLAY_AMPLITUDE = 16
    const val OVERLAY_BEAT_ERROR = 32

    /** Every part, as a reader that draws everything asks. */
    const val ALL = TREND or SPARK or READING or OVERLAY_RATE or OVERLAY_AMPLITUDE or OVERLAY_BEAT_ERROR
}

/** A kept take as its session.json records it (bridge/src/catalog.rs, `read_take`). */
@Serializable
data class TakeDoc(
    val dir: String,
    val name: String,
    @SerialName("started_utc") val startedUtc: String? = null,
    val watch: String? = null,
    val calibre: String? = null,
    /** The position it ended in. */
    val position: String? = null,
    /** Every position the watch was in, in order, each once. */
    val positions: List<String> = emptyList(),
    @SerialName("duration_s") val durationS: Double = 0.0,
    @SerialName("length_text") val lengthText: String = "",
    val device: String? = null,
    val software: String? = null,
    val breaks: Int = 0,
    /** The readings kept at its end, in core's words. */
    val figures: String? = null,
    /** A Positions Test's results kept beside it, as its list names them. */
    val test: String? = null,
    val files: List<TakeFile> = emptyList(),
    val bytes: Long = 0,
    val sound: List<String> = emptyList(),
)

@Serializable
data class TakesDoc(val dir: String = "", val takes: List<TakeDoc> = emptyList())

/** A kept full-wind Positions Test a 24 Hours After test can be set against. */
@Serializable
data class FullWindChoice(
    /** Its take's folder. */
    val dir: String,
    /** As the list names it: when it began and what it measured. */
    val text: String = "",
    val line: String = "",
    @SerialName("hours_ago") val hoursAgo: Double = 0.0,
    val positions: Int = 0,
)

@Serializable
data class FullWinds(val tests: List<FullWindChoice> = emptyList(), val none: String = "")

fun fullWindsIn(dir: String): FullWinds =
    BridgeJson.decodeFromString(FullWinds.serializer(), Native.fullWinds(dir))

fun takesIn(dir: String): List<TakeDoc> =
    BridgeJson.decodeFromString(TakesDoc.serializer(), Native.takes(dir)).takes

/** Whether a folder holds a take core can read (bridge `catalog::check_take`), and why not where it does not. */
@Serializable
data class TakeCheck(val ok: Boolean = false, val why: String? = null)

fun checkTake(dir: String): TakeCheck =
    BridgeJson.decodeFromString(TakeCheck.serializer(), Native.checkTake(dir))

/** A take's folder left unfinished where takes are written as they are heard (bridge `catalog::left_behind`). */
@Serializable
data class LeftBehind(
    /** Still recorded into: its lock is held. */
    @SerialName("in_use") val inUse: Boolean = false,
    /** Seconds of sound it holds, read from the sound; null where that can't be read. */
    @SerialName("length_s") val lengthS: Double? = null,
    /** How many sound files it holds, whether or not their length can be read. */
    @SerialName("sound_files") val soundFiles: Int = 0,
)

/** Whether the take's folder [dir] is still recorded into, and its sound's length; with [mend], made ready to keep. */
fun leftBehind(dir: String, mend: Boolean): LeftBehind =
    BridgeJson.decodeFromString(LeftBehind.serializer(), Native.leftBehind(dir, mend))

/** What the Positions Test's menus offer and say (the desktop app's). */
@Serializable
data class PositionsChoices(
    val name: String = "Positions Test",
    val order: List<String> = emptyList(),
    @SerialName("measure_s") val measureS: Double = 60.0,
    val settles: List<Timed> = emptyList(),
    val measures: List<Timed> = emptyList(),
    @SerialName("settle_range") val settleRange: List<Double> = listOf(5.0, 600.0),
    @SerialName("measure_range") val measureRange: List<Double> = listOf(20.0, 3600.0),
    @SerialName("settle_hint") val settleHint: String = "",
    @SerialName("measure_hint") val measureHint: String = "",
    @SerialName("fixed_in_test") val fixedInTest: String = "",
    @SerialName("new_test_hint") val newTestHint: String = "",
)

/** One position of a Positions Test: the reading over its measure window. */
@Serializable
data class ReadingOver(
    @SerialName("end_s") val endS: Double,
    @SerialName("measure_s") val measureS: Double,
    val reading: JsonObject? = null,
    val cards: Cards,
    val limits: List<Fact> = emptyList(),
)

/** A mark on a profile at a time: an edge the engine read, or where a sound rises. */
@Serializable
data class NamedMs(val name: String, val ms: Double)

/** One side's typical sound (core's `TickProfile`): levels point by point, and the edges core read on them. */
@Serializable
class ProfileSide(
    val beats: Int = 0,
    @SerialName("t0_ms") val t0Ms: Double = 0.0,
    @SerialName("step_ms") val stepMs: Double = 1.0,
    val median: FloatArray = FloatArray(0),
    val p10: FloatArray = FloatArray(0),
    val p90: FloatArray = FloatArray(0),
    val floor: Float = 0f,
    @SerialName("unlock_ms") val unlockMs: Double? = null,
    @SerialName("drop_ms") val dropMs: Double? = null,
    @SerialName("peak_ms") val peakMs: Double? = null,
    /** Unlock, Drop and Peak, those core found. */
    val edges: List<NamedMs> = emptyList(),
    /** Where the Unlock, Impulse and Drop sounds rise, those core tells apart. */
    val sounds: List<NamedMs> = emptyList(),
    /** Beats, Unlock, Drop and Unlock to Drop, in core's words. */
    val facts: List<String> = emptyList(),
)

@Serializable
class Profiles(
    @SerialName("fact_names") val factNames: List<String> = emptyList(),
    /** "linear" or "decibels": how the levels below are scaled. */
    val scale: String = "linear",
    @SerialName("y_lo") val yLo: Double = 0.0,
    @SerialName("y_hi") val yHi: Double = 0.0,
    /** The level's marks, at round steps, as they are written. */
    val marks: List<AxisTick> = emptyList(),
    /** How far the Tick and the Tock are moved to share one clock, ms. */
    @SerialName("shared_clock_ms") val sharedClockMs: List<Double> = emptyList(),
    val tick: ProfileSide? = null,
    val tock: ProfileSide? = null,
)

/**
 * The latest beats' sound, a window round each, oldest first: the Tick's
 * and the Tock's, or for the longest span one row from a tick through the
 * beats after it. Each row's traces are scaled to its own loudest sample,
 * which is [units].
 */
@Serializable
class ScopeTraces(
    val span: String = "20",
    @SerialName("t0_ms") val t0Ms: Double = 0.0,
    @SerialName("span_ms") val spanMs: Double = 20.0,
    /** The time between a trace's points; with [pairs], between its pairs of lowest and highest. */
    @SerialName("step_ms") val stepMs: Double = 1.0,
    val pairs: Boolean = false,
    val units: Double = 1000.0,
    @SerialName("grid_ms") val gridMs: Double = 2.0,
    /** Whether the span is short enough for the profile's Unlock and Drop to be marked. */
    val marks: Boolean = true,
    val split: Boolean = true,
    val tick: List<IntArray> = emptyList(),
    val tock: List<IntArray> = emptyList(),
)

@Serializable
data class ScopeSpanDoc(val name: String, val label: String, val hint: String = "")

/** What the Scope's switches offer (the desktop app's). */
@Serializable
data class ScopeChoices(
    val spans: List<ScopeSpanDoc> = emptyList(),
    val span: String = "20",
    val rings: List<Int> = listOf(1, 4, 8, 16),
    val ring: Int = 8,
)

// What core knows that never changes.

@Serializable
data class CoreId(
    val name: String,
    val version: String,
    val commit: String,
    val repository: String,
    val license: String,
)

@Serializable
data class PaletteDoc(
    val window: String,
    val card: String,
    val control: String,
    @SerialName("control_hover") val controlHover: String,
    @SerialName("control_active") val controlActive: String,
    val raised: String,
    val separator: String,
    val text: String,
    @SerialName("text_secondary") val textSecondary: String,
    @SerialName("text_tertiary") val textTertiary: String,
    val accent: String,
    @SerialName("on_accent") val onAccent: String,
    val tick: String,
    val tock: String,
    val positions: String,
    val bad: String,
    val live: String,
    val rate: String,
    val amplitude: String,
    @SerialName("beat_error") val beatError: String,
    val callout: String,
    @SerialName("grid_opacity") val gridOpacity: Float,
    @SerialName("axis_opacity") val axisOpacity: Float,
)

@Serializable
data class Palettes(
    val dark: PaletteDoc,
    val light: PaletteDoc,
    @SerialName("sheet_backdrop_alpha") val sheetBackdropAlpha: Int = 170,
    @SerialName("band_fill") val bandFill: Double = 0.2,
)

@Serializable
data class IconsDoc(
    val grid: Int = 24,
    val width: Float = 1.7f,
    val rate: String,
    val amplitude: String,
    @SerialName("beat_error") val beatError: String,
    val info: String,
)

/** A length of time and how core writes it. */
@Serializable
data class Timed(val s: Double, val text: String)

/** Whole minutes from [least] to [most], starting at [default]. */
@Serializable
data class MinuteRange(val least: Int, val most: Int, val default: Int)

@Serializable
data class CoreInfo(
    val core: CoreId,
    @SerialName("averages_s") val averagesS: List<Double>,
    val averages: List<Timed> = emptyList(),
    @SerialName("default_average_s") val defaultAverageS: Double,
    @SerialName("default_strip_s") val defaultStripS: Double,
    @SerialName("standard_bph") val standardBph: List<Int>,
    @SerialName("bph_range") val bphRange: List<Int>,
    @SerialName("bph_range_text") val bphRangeText: String,
    @SerialName("default_lift_deg") val defaultLiftDeg: Double,
    @SerialName("lift_range_deg") val liftRangeDeg: List<Double>,
    @SerialName("lift_range_text") val liftRangeText: String,
    @SerialName("settle_s") val settleS: Double,
    /** Stop With No Beat's minutes, core's: the least and most it takes, and what it starts at. */
    @SerialName("no_beat_stop_min") val noBeatStopMin: MinuteRange,
    @SerialName("preferred_sample_rate") val preferredSampleRate: Int,
    val positions: List<PositionDoc>,
    @SerialName("positions_ten") val positionsTen: List<PositionDoc> = emptyList(),
    val palette: Palettes,
    val icons: IconsDoc,
    val words: Map<String, String> = emptyMap(),
    @SerialName("positions_test") val positionsTest: PositionsChoices = PositionsChoices(),
    /** Core's four ways of naming the positions (#1994). */
    @SerialName("position_names") val positionNames: List<Naming> = emptyList(),
    val scope: ScopeChoices = ScopeChoices(),
) {
    companion object {
        /** Asked of core once; it cannot change while the app runs. */
        val instance: CoreInfo by lazy { BridgeJson.decodeFromString(serializer(), Native.coreInfo()) }
    }
}

@Serializable
data class CalibreRow(
    val name: String,
    val maker: String = "",
    val bph: Int? = null,
    @SerialName("lift_deg") val liftDeg: Double? = null,
    val common: Boolean = false,
    val tag: String? = null,
)

@Serializable
data class CalibreHits(
    val query: String = "",
    val total: Int = 0,
    val table: Int = 0,
    val rows: List<CalibreRow> = emptyList(),
)

@Serializable
data class EscapementDoc(val tag: String, val sentence: String)

@Serializable
data class CalibreDetail(
    val name: String,
    val maker: String? = null,
    val bph: Int? = null,
    @SerialName("bph_set_aside") val bphSetAside: String? = null,
    @SerialName("lift_deg") val liftDeg: Double? = null,
    @SerialName("lift_default_why") val liftDefaultWhy: String? = null,
    @SerialName("lift_used_deg") val liftUsedDeg: Double? = null,
    val escapement: EscapementDoc? = null,
    val specs: String? = null,
    val seconds: String? = null,
    val confidence: String? = null,
)

/** Core's answer to "is this a value you take?", with its reason when not. */
@Serializable
data class Checked(
    val ok: Boolean,
    val why: String? = null,
    val bph: Int? = null,
    @SerialName("lift_deg") val liftDeg: Double? = null,
    val ppm: Double? = null,
    val words: String? = null,
    @SerialName("rate_s_per_day") val rateSPerDay: Double? = null,
    /** A value checked here against a range core's side gave, carried to where it is saved. */
    val value: Double? = null,
)

/** What a session is started with (bridge/src/session.rs, `Config`). */
@Serializable
data class SessionConfig(
    @SerialName("sample_rate") val sampleRate: Int = 48_000,
    val bits: Int = 16,
    val device: String = "",
    val bph: Int? = null,
    @SerialName("lift_deg") val liftDeg: Double? = null,
    val calibre: String = "",
    val watch: String = "",
    val position: String = "DU",
    @SerialName("average_s") val averageS: Double = 10.0,
    @SerialName("settle_s") val settleS: Double = 20.0,
    @SerialName("clock_ppm") val clockPpm: Double? = null,
    @SerialName("notch_hz") val notchHz: List<Double> = emptyList(),
    /** Look for steady tones in the take's first sound, and notch those out too. */
    @SerialName("find_tones") val findTones: Boolean = false,
    /** The file the tones found on each microphone are remembered in. */
    @SerialName("tones_file") val tonesFile: String? = null,
    /** The microphone's key in that file, where it is known as the take starts. */
    @SerialName("input_key") val inputKey: String = "",
    @SerialName("save_dir") val saveDir: String? = null,
    val software: String = "",
    /** A Positions Test to run from the take's start: how long each position is measured, seconds. */
    @SerialName("test_measure_s") val testMeasureS: Double? = null,
    /** For a test run 24 hours after winding: the take folder holding the full-wind test's results. */
    @SerialName("test_after") val testAfter: String? = null,
    /**
     * Stop With No Beat (#1934): a microphone's take stops by itself, as Stop stops it, once no beat
     * has been heard for this many minutes. Null is off.
     */
    @SerialName("no_beat_stop_min") val noBeatStopMin: Int? = null,
    /** How positions are named on screen and in reports (#1994): one of core's flags. */
    @SerialName("position_names") val positionNames: String = "",
)

/** Core's synthetic watch, for the demo input (bridge/src/sources.rs, `Demo`). */
@Serializable
data class DemoWatch(
    val bph: Int = 28_800,
    @SerialName("amplitude_deg") val amplitudeDeg: Double = 270.0,
    @SerialName("rate_s_per_day") val rateSPerDay: Double = 5.0,
    @SerialName("beat_error_ms") val beatErrorMs: Double = 0.4,
    @SerialName("lift_deg") val liftDeg: Double = 52.0,
    @SerialName("snr_db") val snrDb: Double = 30.0,
    val seconds: Double = 0.0,
    val speed: Double = 1.0,
)

/** The input's level over the last second, and how far the session has got. */
data class Meter(
    val passes: Long = 0,
    val seconds: Double = 0.0,
    val peakDbfs: Double = Double.NEGATIVE_INFINITY,
    val rmsDbfs: Double = Double.NEGATIVE_INFINITY,
    val clippedFraction: Double = 0.0,
    /** The input has ended: a file or a timed demo at its end, or a failed input. */
    val ended: Boolean = false,
    /**
     * The take is to stop, as Stop stops it: no beat heard for the minutes Stop With No Beat is set
     * to (#1934). Read off screen too, where no snapshot is fetched.
     */
    val noBeat: Boolean = false,
)

/** A position's short name in the names [flag] chooses (#1994); the code itself where core lists none. */
fun CoreInfo.shortIn(code: String, flag: String): String =
    (positions + positionsTen).firstOrNull { it.code == code }?.shown(flag)?.short ?: code

fun calibreSearch(query: String, limit: Int = 60): CalibreHits =
    BridgeJson.decodeFromString(CalibreHits.serializer(), Native.calibreSearch(query, limit))

fun calibreDetail(name: String): CalibreDetail? {
    if (name.isBlank()) return null
    val text = Native.calibreDetail(name)
    if (text == "null") return null
    return BridgeJson.decodeFromString(CalibreDetail.serializer(), text)
}

/** What one microphone was found to carry, as the settings list it. */
@Serializable
data class KnownInput(
    val key: String = "",
    val name: String = "",
    val hz: List<Double> = emptyList(),
    /** "9, 10 and 13.5 kHz". */
    val text: String = "",
)

/** The steady tones remembered, microphone by microphone. */
@Serializable
data class TonesKnown(val inputs: List<KnownInput> = emptyList())

fun tonesKnownIn(path: String): TonesKnown =
    BridgeJson.decodeFromString(TonesKnown.serializer(), Native.tonesKnown(path))

fun checkBph(typed: String): Checked = BridgeJson.decodeFromString(Checked.serializer(), Native.checkBph(typed))
fun checkLift(deg: Double): Checked = BridgeJson.decodeFromString(Checked.serializer(), Native.checkLift(deg))
fun checkClockPpm(ppm: Double): Checked =
    BridgeJson.decodeFromString(Checked.serializer(), Native.checkClockPpm(ppm))
