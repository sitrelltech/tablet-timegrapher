package org.example.timegrapher

import android.app.Application
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.example.timegrapher.audio.InputDevice
import org.example.timegrapher.audio.Inputs
import org.example.timegrapher.core.CoreInfo
import org.example.timegrapher.core.Engine
import org.example.timegrapher.core.Input
import org.example.timegrapher.core.Phase
import org.example.timegrapher.core.SessionConfig
import org.example.timegrapher.settings.AppSettings
import org.example.timegrapher.settings.InputKind
import org.example.timegrapher.settings.SettingsStore
import java.io.File

/**
 * The bench's state: the settings, the take on the bench, and the
 * microphones on offer. It passes what the user sets to core unchanged and
 * holds no reading of its own.
 */
class BenchViewModel(app: Application) : AndroidViewModel(app) {
    val core: CoreInfo = CoreInfo.instance
    private val store = SettingsStore(app)
    val settings: StateFlow<AppSettings> = store.settings
    val engine = Engine()

    private val _inputs = MutableStateFlow(Inputs.list(app))

    /** The microphones the tablet offers now. */
    val inputs: StateFlow<List<InputDevice>> = _inputs.asStateFlow()

    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val plugged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = rescan()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = rescan()
    }

    init {
        audio.registerAudioDeviceCallback(plugged, null)
        engine.setStripSeconds(stripSeconds(settings.value))
    }

    override fun onCleared() {
        audio.unregisterAudioDeviceCallback(plugged)
        engine.stop()
    }

    /** Look for microphones again, after plugging one in. */
    fun rescan() {
        _inputs.value = Inputs.list(getApplication())
    }

    /** Where takes are kept: the app's own folder on the tablet's shared storage. */
    val takesDir: File
        get() {
            val app = getApplication<Application>()
            val root = app.getExternalFilesDir(null) ?: app.filesDir
            return File(root, "takes").apply { mkdirs() }
        }

    fun update(change: (AppSettings) -> AppSettings) = store.update(change)

    val averageS: Double get() = settings.value.averageS ?: core.defaultAverageS
    val settleS: Double get() = settings.value.settleS ?: core.settleS

    fun stripSeconds(s: AppSettings): Double = s.stripSpanS ?: core.defaultStripS

    /** The key the input in use keeps its clock correction under. */
    private fun clockKey(s: AppSettings): String = when (s.input) {
        InputKind.Microphone -> s.deviceKey
        InputKind.File -> "file"
        InputKind.Demo -> "demo"
    }

    val software: String
        get() = "Tablet Timegrapher ${BuildConfig.VERSION_NAME} " +
            "(timegrapher-core ${core.core.version} ${core.core.commit.take(8)})"

    /** Whether Listen needs the microphone, and so its permission. */
    val needsMicrophone: Boolean get() = settings.value.input == InputKind.Microphone

    /** Start a take with the settings as they stand. */
    fun listen() {
        val s = settings.value
        val app = getApplication<Application>()
        val config = SessionConfig(
            bph = s.bph,
            liftDeg = s.liftDeg,
            calibre = s.calibre,
            watch = s.watchName,
            position = s.position,
            averageS = averageS,
            settleS = settleS,
            clockPpm = if (s.input == InputKind.Microphone) s.clockPpm[clockKey(s)] else null,
            notchHz = s.notchHz,
            // Only what a microphone heard is a take to keep.
            saveDir = if (s.saveTakes && s.input == InputKind.Microphone) takesDir.absolutePath else null,
            software = software,
        )
        val input = when (s.input) {
            InputKind.Microphone -> {
                val device = Inputs.find(app, s.deviceKey)
                Input.Microphone(
                    device = device,
                    source = Inputs.sourceFor(app, s.source),
                    sampleRate = Inputs.rateFor(device, core.preferredSampleRate),
                )
            }
            InputKind.File -> Input.File(s.filePath, 1.0)
            InputKind.Demo -> Input.Demo(s.demo)
        }
        engine.setStripSeconds(stripSeconds(s))
        engine.start(input, config, s.testLengthS)
    }

    fun stop() = engine.stop()

    val listening: Boolean
        get() = engine.phase.value == Phase.Listening || engine.phase.value == Phase.Starting

    fun setPosition(code: String) {
        update { it.copy(position = code) }
        engine.setPosition(code)
    }

    fun setAverage(seconds: Double) {
        update { it.copy(averageS = seconds) }
        engine.setAverage(seconds)
    }

    fun setSettle(seconds: Double) {
        update { it.copy(settleS = seconds) }
        engine.setSettle(seconds)
    }

    /** Pick a calibre: its beat rate and lift angle replace any set by hand. */
    fun setCalibre(name: String) {
        update { it.copy(calibre = name, bph = null, liftDeg = null) }
        retune()
    }

    fun setBph(bph: Int?) {
        update { it.copy(bph = bph) }
        retune()
    }

    fun setLift(deg: Double?) {
        update { it.copy(liftDeg = deg) }
        retune()
    }

    private fun retune() {
        val s = settings.value
        engine.retune(s.bph, s.liftDeg, s.calibre)
    }

    fun setClockPpm(ppm: Double?) {
        val key = clockKey(settings.value)
        update { s ->
            s.copy(clockPpm = if (ppm == null) s.clockPpm - key else s.clockPpm + (key to ppm))
        }
        if (settings.value.input == InputKind.Microphone) engine.setClockPpm(ppm)
    }

    /**
     * Take a recording picked from the tablet's files as the file to play:
     * core reads a file by its path, so it is copied into the app's cache.
     */
    fun importFile(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                ?: "recording.wav"
            val dir = File(app.cacheDir, "replay").apply {
                deleteRecursively()
                mkdirs()
            }
            val copy = File(dir, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            try {
                val copied = app.contentResolver.openInputStream(uri)?.use { input ->
                    copy.outputStream().use { input.copyTo(it) }
                }
                if (copied == null) {
                    engine.report("The file could not be opened.")
                    return@launch
                }
            } catch (e: java.io.IOException) {
                engine.report("The file could not be read: ${e.message ?: "no reason given"}.")
                return@launch
            } catch (e: SecurityException) {
                engine.report("The file could not be read: ${e.message ?: "no reason given"}.")
                return@launch
            }
            update { it.copy(filePath = copy.absolutePath, fileName = name, input = InputKind.File) }
        }
    }

    fun setStripSpan(seconds: Double) {
        update { it.copy(stripSpanS = seconds) }
        engine.setStripSeconds(seconds)
    }
}
