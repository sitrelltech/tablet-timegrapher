package org.example.timegrapher.core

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
)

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

@Serializable
data class Status(
    val limits: List<Fact> = emptyList(),
    val signal: String? = null,
    val notices: List<Notice> = emptyList(),
    @SerialName("take_dir") val takeDir: String? = null,
    val saving: Boolean = false,
    @SerialName("record_error") val recordError: String? = null,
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

@Serializable
data class Strip(
    @SerialName("span_s") val spanS: Double = 30.0,
    @SerialName("period_s") val periodS: Double? = null,
    val generation: Long = 0,
    @Serializable(with = BeatsSerializer::class) val beats: Beats = Beats.EMPTY,
    val breaks: List<Double> = emptyList(),
    val moves: List<Move> = emptyList(),
    val settles: List<List<Double>> = emptyList(),
)

@Serializable
data class Trend(
    @SerialName("t_s") val t: List<Double> = emptyList(),
    val rate: List<Double?> = emptyList(),
    val amplitude: List<Double?> = emptyList(),
    val tick: List<Double?> = emptyList(),
    val tock: List<Double?> = emptyList(),
    @SerialName("beat_error") val beatError: List<Double?> = emptyList(),
    @SerialName("beat_error_source") val beatErrorSource: List<String?> = emptyList(),
)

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
)

@Serializable
data class SourceDoc(val kind: String = "", val label: String = "", @SerialName("sample_rate") val sampleRate: Int = 0)

/** Everything the bench draws, as core gave it at one moment. */
@Serializable
data class Snapshot(
    val state: String,
    val ended: Boolean = false,
    val error: String? = null,
    @SerialName("recorded_s") val recordedS: Double = 0.0,
    @SerialName("recorded_text") val recordedText: String = "",
    @SerialName("sample_rate") val sampleRate: Int = 0,
    @SerialName("average_s") val averageS: Double = 10.0,
    @SerialName("settle_s") val settleS: Double = 0.0,
    @SerialName("settling_left_s") val settlingLeftS: Double? = null,
    @SerialName("clock_ppm") val clockPpm: Double? = null,
    @SerialName("beats_heard") val beatsHeard: Int = 0,
    val passes: Long = 0,
    val position: PositionDoc,
    val calibre: String? = null,
    val watch: String = "",
    val reading: JsonObject? = null,
    val cards: Cards,
    val status: Status = Status(),
    val strip: Strip = Strip(),
    val trend: Trend = Trend(),
    val spark: Spark = Spark(),
    val source: SourceDoc? = null,
) {
    val listening: Boolean get() = state == "listening"
}

/** One position of a Positions Test: the reading over its measure window. */
@Serializable
data class ReadingOver(
    @SerialName("end_s") val endS: Double,
    @SerialName("measure_s") val measureS: Double,
    val reading: JsonObject? = null,
    val cards: Cards,
    val limits: List<Fact> = emptyList(),
)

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
    /** Beats, Unlock, Drop and Unlock to Drop, in core's words. */
    val facts: List<String> = emptyList(),
)

@Serializable
class Profiles(
    @SerialName("fact_names") val factNames: List<String> = emptyList(),
    val tick: ProfileSide? = null,
    val tock: ProfileSide? = null,
)

/** The latest beats' sound, a window round each: the Tick's and the Tock's, oldest first. */
@Serializable
class ScopeTraces(
    @SerialName("t0_ms") val t0Ms: Double = 0.0,
    @SerialName("step_ms") val stepMs: Double = 1.0,
    val tick: List<FloatArray> = emptyList(),
    val tock: List<FloatArray> = emptyList(),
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
    @SerialName("preferred_sample_rate") val preferredSampleRate: Int,
    val positions: List<PositionDoc>,
    @SerialName("positions_ten") val positionsTen: List<PositionDoc> = emptyList(),
    val palette: Palettes,
    val icons: IconsDoc,
    val words: Map<String, String> = emptyMap(),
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
    @SerialName("save_dir") val saveDir: String? = null,
    val software: String = "",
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
)

fun calibreSearch(query: String, limit: Int = 60): CalibreHits =
    BridgeJson.decodeFromString(CalibreHits.serializer(), Native.calibreSearch(query, limit))

fun calibreDetail(name: String): CalibreDetail? {
    if (name.isBlank()) return null
    val text = Native.calibreDetail(name)
    if (text == "null") return null
    return BridgeJson.decodeFromString(CalibreDetail.serializer(), text)
}

fun checkBph(typed: String): Checked = BridgeJson.decodeFromString(Checked.serializer(), Native.checkBph(typed))
fun checkLift(deg: Double): Checked = BridgeJson.decodeFromString(Checked.serializer(), Native.checkLift(deg))
fun checkClockPpm(ppm: Double): Checked =
    BridgeJson.decodeFromString(Checked.serializer(), Native.checkClockPpm(ppm))
