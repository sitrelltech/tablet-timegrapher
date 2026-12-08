// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.Application
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.sitrelltech.tablettimegrapher.audio.InputDevice
import com.sitrelltech.tablettimegrapher.audio.Inputs
import com.sitrelltech.tablettimegrapher.core.CoreInfo
import com.sitrelltech.tablettimegrapher.core.Engine
import com.sitrelltech.tablettimegrapher.core.FlacKeeper
import com.sitrelltech.tablettimegrapher.core.FullWindChoice
import com.sitrelltech.tablettimegrapher.core.FullWinds
import com.sitrelltech.tablettimegrapher.core.fullWindsIn
import com.sitrelltech.tablettimegrapher.core.Input
import com.sitrelltech.tablettimegrapher.core.Native
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.ScratchTakes
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.Shelved
import com.sitrelltech.tablettimegrapher.core.TakeCheck
import com.sitrelltech.tablettimegrapher.core.Unpacked
import com.sitrelltech.tablettimegrapher.core.ZipSource
import com.sitrelltech.tablettimegrapher.core.checkTake
import com.sitrelltech.tablettimegrapher.core.TakeDoc
import com.sitrelltech.tablettimegrapher.core.TakeTransfer
import com.sitrelltech.tablettimegrapher.core.TakeZips
import com.sitrelltech.tablettimegrapher.core.TransferReport
import com.sitrelltech.tablettimegrapher.core.ZipShelf
import com.sitrelltech.tablettimegrapher.core.TonesKnown
import com.sitrelltech.tablettimegrapher.core.takesIn
import com.sitrelltech.tablettimegrapher.core.tonesKnownIn
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.InputKind
import com.sitrelltech.tablettimegrapher.settings.Pane
import com.sitrelltech.tablettimegrapher.settings.SettingsStore
import com.sitrelltech.tablettimegrapher.settings.clockKey
import com.sitrelltech.tablettimegrapher.settings.heardFrom
import com.sitrelltech.tablettimegrapher.ui.bench.listenHeard
import androidx.core.content.FileProvider
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** A take is not begun with room for fewer minutes of sound than this (DECISIONS 53). */
private const val ROOM_TO_START_MIN = 10L

/** A take begun with room for fewer minutes than this is told when it will stop (DECISIONS 53). */
private const val ROOM_TO_WARN_MIN = 120L

/** An export older than this is let go when another is packed, ms (DECISIONS 54). */
private const val EXPORT_KEPT_MS = 60 * 60 * 1000L

/** The name a file picked for Play a File is copied in under where its own can't serve (DECISIONS 126). */
internal const val PLAY_NAME_NONE = "recording.wav"

/**
 * The name a file picked for Play a File, called [shown] by its provider, is copied in under: its own,
 * each letter other than a plain one, a digit, ".", "_" or "-" made "_", and [PLAY_NAME_NONE] where
 * that leaves no name, or only dots, which would name the folder or the one above it (DECISIONS 126).
 */
internal fun playName(shown: String?): String {
    val plain = shown.orEmpty().replace(Regex("[^A-Za-z0-9._-]"), "_")
    return if (plain.all { it == '.' }) PLAY_NAME_NONE else plain
}

/**
 * Whether the take on the bench is a microphone's. Until its first snapshot, by the kind the engine
 * noted as it began, [noted]: the snapshot on the bench is still the last take's (DECISIONS 198).
 * Then by the take itself, its snapshot's source, [kind], not by Listen To, which can be switched
 * with a take on the bench (DECISIONS 82). With neither, by Listen To, [listenTo].
 */
internal fun hearsMicrophone(noted: String?, kind: String?, listenTo: InputKind): Boolean =
    (noted ?: kind)?.let { it == "microphone" } ?: (listenTo == InputKind.Microphone)

/**
 * Whether the take on the bench was opened from Takes, as [hearsMicrophone] goes: until its first
 * snapshot by the kind the engine noted as it began, [noted]; then by its snapshot's source, [kind].
 * The Calibre card's picks went by the snapshot alone, the last take's in a take's first moments
 * (DECISIONS 201).
 */
internal fun openedFromTakes(noted: String?, kind: String?): Boolean = (noted ?: kind) == "take"

/**
 * Why Save has nothing to keep in [phase], when it hasn't; null when it has. [noted] is the kind of
 * take on the bench while its first snapshot has yet to come, null once it has; [kind] and [takeDir]
 * are the snapshot's: its source's kind, and the folder its sound is written into; [deleted], whether
 * the take was kept and then deleted from Takes. Until the take's first snapshot the snapshot is the
 * last take's, and the take went by it, so Save and the Back sheet gave the last take's reason. It
 * now goes by the kind noted, and a microphone's take counts as recorded: Save pressed before its
 * folder is made marks the folder as it is made (DECISIONS 198).
 */
internal fun saveRefusedWhy(
    phase: Phase,
    noted: String?,
    kind: String?,
    takeDir: String?,
    listenTo: InputKind,
    deleted: Boolean,
): String? = when {
    phase != Phase.Idle && openedFromTakes(noted, kind) -> "This take was opened from Takes: it is kept there already."
    !hearsMicrophone(noted, kind, listenTo) && phase != Phase.Idle ->
        "Only what the microphone hears is a take to keep. A recording played or the demo watch is not."
    phase == Phase.Idle -> "There is no take on the bench yet. Listen starts one."
    // Not in Takes yet, so not deleted from there either.
    noted != null -> null
    takeDir == null -> "This take's sound was not recorded, so there is nothing to keep."
    deleted -> "This take was deleted from Takes: its sound is gone, so there is nothing to keep."
    else -> null
}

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

    private val _kept = MutableStateFlow(false)

    private val _openedTake = MutableStateFlow<TakeDoc?>(null)

    /**
     * The kept take on the bench, when it was opened from Takes: its length, to say how far opening
     * it has got, and the readings kept at its Stop, to show at once while it is heard again.
     */
    val openedTake: StateFlow<TakeDoc?> = _openedTake.asStateFlow()

    /** Whether the take on the bench is kept: while listening, whether it will be at Stop. */
    val kept: StateFlow<Boolean> = _kept.asStateFlow()

    /** The folder in Takes the take on the bench was kept as, so deleting it there is known here. */
    @Volatile
    private var benchTake: File? = null

    /** Whether the take on the bench was kept and then deleted from Takes: its sound is gone. */
    @Volatile
    private var benchTakeDeleted = false

    init {
        audio.registerAudioDeviceCallback(plugged, null)
        engine.setStripSeconds(stripSeconds(settings.value))
        // Where the strip's rows are set is a setting the bridge needs with each snapshot.
        viewModelScope.launch {
            settings.collect { engine.setRowsAtUnlock(it.stripRowsAtUnlock) }
        }
        // Stop With No Beat switched or set while a take listens applies to that take (#1934).
        viewModelScope.launch {
            settings.map(::noBeatMinutes).distinctUntilChanged().collect { engine.setNoBeatStop(it) }
        }
        // Position Names chosen: the take on the bench names its positions so at once (#1994).
        viewModelScope.launch {
            settings.map { it.positionNames }.distinctUntilChanged().collect { engine.setPositionNames(it) }
        }
        // A take that is to be kept moves into Takes once core has finished its files: done by the
        // engine itself, so it is done even if this screen has gone by then.
        // No keeping as FLAC while a take is heard or opened on the bench.
        FlacKeeper.busy = { engine.phase.value == Phase.Listening || engine.phase.value == Phase.Starting }
        engine.afterStop = { snap ->
            try {
                keepIfAsked(snap)
            } finally {
                // Its files finished: no longer heard in the foreground (DECISIONS 91).
                TakeService.stop()
            }
        }
        // A kept take's last hour, and any left from before, become FLAC once the take is over. Asked
        // for after Stop, while the take still counted as open, keeping gave up (DECISIONS 150).
        engine.onOver = {
            FlacKeeper.release()
            FlacKeeper.keepPending(takesDir)
        }
        // Whether a take is to be kept is written beside its folder as soon as it is made.
        engine.onRecording = { dir -> if (_kept.value) scratch.markKeep(File(dir)) }
        // The take's clock correction is that of the microphone Android routed it to, remembered as
        // the one last heard (DECISIONS 68).
        engine.onInput = { key, name ->
            update { it.heardFrom(key, name) }
            takeClockPpm = settings.value.clockPpm[key]
            engine.setClockPpm(takeClockPpm)
        }
        // Moved to another microphone as it listened: where the two have other corrections, one
        // cannot serve the whole take, which is read with none, and the take says so (DECISIONS 69
        // and 74).
        engine.onReroute = { key, name ->
            update { it.heardFrom(key, name) }
            val keeps = settings.value.clockPpm[key] == takeClockPpm
            if (!keeps) takeClockPpm = null
            keeps
        }
    }

    override fun onCleared() {
        audio.unregisterAudioDeviceCallback(plugged)
        // A take still listening is stopped and kept as asked; then the engine polls nothing more.
        engine.close()
        TakeService.stop()
    }

    /** Look for microphones again, after plugging one in. */
    fun rescan() {
        _inputs.value = Inputs.list(getApplication())
    }

    private val storage: File
        get() {
            val app = getApplication<Application>()
            return app.getExternalFilesDir(null) ?: app.filesDir
        }

    /** Where takes are kept: the app's own folder on the tablet's shared storage. */
    val takesDir: File get() = File(storage, "takes").apply { mkdirs() }

    /**
     * Where a take is written while it is heard. Kept, it moves into
     * [takesDir]; not kept, it goes when the next take starts.
     */
    private val scratchDir: File get() = File(storage, "scratch").apply { mkdirs() }

    /** What is left where takes are written as they are heard, and what becomes of it. */
    private val scratch: ScratchTakes get() = ScratchTakes(scratchDir, takesDir)

    /** Where the steady tones each microphone was found to carry are remembered: beside the settings. */
    private val tonesFile: File get() = File(getApplication<Application>().filesDir, "tones.json")

    /** The clock correction the take on the bench is read with, as the microphones it was heard from give it. */
    @Volatile private var takeClockPpm: Double? = null

    private val _tonesKnown = MutableStateFlow(TonesKnown())

    /** The steady tones remembered, microphone by microphone, as the file had them when last read. */
    val tonesKnown: StateFlow<TonesKnown> = _tonesKnown.asStateFlow()

    /** Held while what is remembered is read and shown, or forgotten (DECISIONS 193). */
    private val tonesTurn = Any()

    /**
     * Read what is remembered and show it, [first] done before it in the same turn: one at a time, so
     * what is shown last was read last. Each in a coroutine of its own, a read begun before Forget and
     * ended after it showed the tones forgotten again (DECISIONS 193).
     */
    private fun showTones(first: () -> Unit = {}) = synchronized(tonesTurn) {
        first()
        _tonesKnown.value = try {
            tonesKnownIn(tonesFile.absolutePath)
        } catch (_: IllegalStateException) {
            TonesKnown()
        } catch (_: IllegalArgumentException) {
            TonesKnown()
        }
    }

    /** Read what is remembered again. */
    fun refreshTones() {
        viewModelScope.launch(Dispatchers.IO) { showTones() }
    }

    /** Forget every tone found: the next take of each microphone starts from what its own sound holds. */
    fun forgetTones() {
        viewModelScope.launch(Dispatchers.IO) { showTones { tonesFile.delete() } }
    }

    private val _takes = MutableStateFlow<List<TakeDoc>>(emptyList())

    /** The takes kept on the tablet, newest first. */
    val takes: StateFlow<List<TakeDoc>> = _takes.asStateFlow()

    /** The Takes folder as it is now; a folder that can't be read lists nothing and says why. */
    private fun listTakes(): List<TakeDoc> = try {
        takesIn(takesDir.absolutePath)
    } catch (e: IllegalStateException) {
        engine.report(e.message ?: "The takes could not be listed.")
        emptyList()
    } catch (e: IllegalArgumentException) {
        // A document the bridge sent that this app could not read.
        engine.report("The takes could not be listed: ${e.message ?: "no reason given"}.")
        emptyList()
    }

    /** Held while the Takes folder is read and what it holds shown (DECISIONS 193). */
    private val takesTurn = Any()

    /**
     * Read the Takes folder and show what it holds, one read at a time, so what is shown last was read
     * last: each place read and showed it in a coroutine of its own, and a read begun before a Delete
     * that ended after it put the take deleted back in the list, where opening it failed
     * (DECISIONS 193).
     */
    private fun showTakes() = synchronized(takesTurn) { _takes.value = listTakes() }

    /** Read the Takes folder again. */
    fun refreshTakes() {
        viewModelScope.launch(Dispatchers.IO) { showTakes() }
    }

    /** Open a kept take again on the bench: its sound, with its own watch, calibre and positions. */
    fun openTake(take: TakeDoc) {
        if (listening) {
            engine.report("Stop the take on the bench first, then open one from Takes.")
            return
        }
        // Not a take whose Delete waits: it opened, and its folder went as it was read (DECISIONS 192).
        if (take.dir in _deleting.value) {
            engine.report("This take is being deleted, so it can't be opened.")
            return
        }
        val s = settings.value
        val config = SessionConfig(averageS = averageS, settleS = settleS, notchHz = s.notchHz, software = software)
        FlacKeeper.hold()
        engine.setStripSeconds(stripSeconds(s))
        // What the bench says of the take is set in the start's turn, once it is the take beginning:
        // set as Open was pressed, a press in the same moment as Listen's left Listen's take listening
        // as not kept (DECISIONS 155). Set as it is said to be Starting, before the last take closes
        // (DECISIONS 200).
        engine.start(
            Input.Take(take.dir),
            config,
            0,
            starting = {
                _kept.value = false
                benchTake = null
                benchTakeDeleted = false
                _openedTake.value = take
            },
        )
        update { it.copy(pane = Pane.PaperStrip) }
    }

    /** Whether [take] is one of the takes in the Takes folder: the only ones deleted or shared from here. */
    private fun kept(take: TakeDoc): File? =
        File(take.dir).takeIf { it.isDirectory && it.parentFile?.canonicalPath == takesDir.canonicalPath }

    private val _deleting = MutableStateFlow<Set<String>>(emptySet())

    /**
     * The takes being deleted, by their folders as Takes lists them: each can wait on an hour being
     * kept as FLAC, minutes on the tablet. None of them is opened, shared or copied meanwhile: only
     * counted, a take whose Delete waited could still be opened (DECISIONS 192).
     */
    val deleting: StateFlow<Set<String>> = _deleting.asStateFlow()

    /**
     * Why [take] can't be deleted now, if it can't: it is the take on the bench, and its sound is being
     * read, as it opens or as it is read again at a beat rate picked. Deleted then, a take of over an
     * hour failed at an hour not yet read, and one read again found nothing to read and said nothing,
     * the bench showing the new rate over readings at the old. Said as the desktop app says a take
     * being played (DECISIONS 192).
     */
    private fun deleteRefused(take: TakeDoc): String? {
        if (_openedTake.value?.dir != take.dir) return null
        val phase = engine.phase.value
        return when {
            phase != Phase.Idle && phase != Phase.Stopped -> "This take is being opened on the bench. Press Stop first."
            engine.snapshot.value?.beingRead == true ->
                "This take is being read again on the bench. Wait for it to finish, then delete it."
            else -> null
        }
    }

    fun deleteTake(take: TakeDoc) {
        deleteRefused(take)?.let { why ->
            engine.report(why)
            return
        }
        // Marked at once, so Open refuses it from now; pressed again meanwhile, it is not deleted twice.
        if (take.dir in _deleting.getAndUpdate { it + take.dir }) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val dir = kept(take)
                val path = dir?.canonicalPath
                // Not while one of its hours is being kept as FLAC (DECISIONS 49).
                val deleted = dir != null && FlacKeeper.whileStill(takesDir) { dir.deleteRecursively() }
                val shown = _openedTake.value
                if (!deleted) {
                    engine.report("The take could not be deleted.")
                } else if (path == benchTake?.canonicalPath) {
                    // It was the take on the bench: the bench no longer says it is kept.
                    benchTake = null
                    benchTakeDeleted = true
                    _kept.value = false
                } else if (shown != null && File(shown.dir).canonicalPath == path && _openedTake.compareAndSet(shown, null)) {
                    // The take on show, opened from Takes: the bench is emptied, as the desktop app's is,
                    // rather than show a take whose sound is gone (DECISIONS 192). Only while it is
                    // still the one opened: a take begun since is left as it is.
                    engine.clear()
                }
                showTakes()
            } finally {
                // Once the list no longer holds it.
                _deleting.update { it - take.dir }
            }
        }
    }

    private val _packing = MutableStateFlow(false)

    /** Where takes are packed to share or save a copy of; emptied as the app starts. */
    private val exportsDir: File get() = File(getApplication<Application>().cacheDir, "exports")

    /**
     * Whether a take is being packed into a zip, to share or save a copy of: one at a time. Two at
     * once wrote into one folder, each emptying it first, and mixed the two (DECISIONS 54).
     */
    val packing: StateFlow<Boolean> = _packing.asStateFlow()

    /**
     * The take's folder as one zip file in the app's cache, to share or to
     * save a copy of: its sound and its session.json, as they are kept.
     * Null while another is being packed.
     */
    suspend fun zipTake(take: TakeDoc): File? {
        if (!_packing.compareAndSet(expect = false, update = true)) return null
        return try {
            // Not while one of its hours is being kept as FLAC (DECISIONS 49).
            FlacKeeper.whileStill(takesDir) { packTake(take) }
        } finally {
            _packing.value = false
        }
    }

    private suspend fun packTake(take: TakeDoc): File? = withContext(Dispatchers.IO) {
        val dir = kept(take) ?: return@withContext null
        // Each export a folder of its own: one shared a moment ago may still be being read by the
        // app it went to, or waiting on the document picker. Those over an hour old go (DECISIONS 54).
        val now = System.currentTimeMillis()
        exportsDir.listFiles().orEmpty()
            .filter { (it.name.toLongOrNull() ?: 0L) < now - EXPORT_KEPT_MS }
            .forEach { it.deleteRecursively() }
        // Packed only where it leaves room for a take after it: a pack that filled the tablet left
        // it full for up to an hour, and Listen refused meanwhile (DECISIONS 93).
        exportsDir.mkdirs()
        if (!roomToPack(dir, exportsDir.usableSpace)) return@withContext null
        val out = File(exportsDir, now.toString()).apply { mkdirs() }
        val zip = File(out, "${dir.name}.zip")
        try {
            TakeZips.write(dir, zip.outputStream())
            zip
        } catch (e: IOException) {
            // Part written, it goes with its folder: it held room a take needs (DECISIONS 93).
            out.deleteRecursively()
            engine.report("The take could not be packed: ${e.message ?: "no reason given"}.")
            null
        }
    }

    /**
     * Whether there is room to pack the take in [dir] with [free] bytes free, and still room for a
     * take after it; said where there is not.
     */
    private fun roomToPack(dir: File, free: Long): Boolean {
        val bytes = dir.listFiles().orEmpty().filter { it.isFile }.sumOf { it.length() }
        if (roomLeft(bytes, free)) return true
        val app = getApplication<Application>()
        engine.report(
            "Packing this take needs ${Formatter.formatShortFileSize(app, bytes)}, and the tablet has " +
                "${Formatter.formatShortFileSize(app, free.coerceAtLeast(0))} free: too little to pack it and " +
                "still have room for a take. Delete takes you no longer need, or free some space, then try again.",
        )
        return false
    }

    /**
     * Whether [bytes] more, with [free] bytes free, still leave room for a take after them, by the rule
     * Listen starts a take by (DECISIONS 53 and 93).
     */
    private fun roomLeft(bytes: Long, free: Long): Boolean {
        val left = free - bytes
        return left > 0 && Engine.minutesToRun(left, 0, core.preferredSampleRate) >= ROOM_TO_START_MIN
    }

    /** The zip made by [zipTake] as something another app may read. */
    fun shareUri(zip: File): Uri =
        FileProvider.getUriForFile(getApplication(), "${BuildConfig.APPLICATION_ID}.files", zip)

    /**
     * Save a copy of [take] as one zip where the user picked, [to]: written there straight, with no
     * copy in the cache, which stayed for up to an hour (DECISIONS 93). One take is packed at a time.
     * A copy not begun, another take being packed or the take no longer in Takes, takes away the empty
     * file the picker made, and says why (DECISIONS 199).
     */
    fun saveCopy(take: TakeDoc, to: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!_packing.compareAndSet(expect = false, update = true)) {
                takeAway(to)
                engine.report("Another take is being packed: save the copy once it is done.")
                return@launch
            }
            try {
                // Deleted from Takes while its place was picked: said, and the picker's empty file taken
                // away. It went unsaid, the file left there (DECISIONS 199).
                val dir = kept(take)
                if (dir == null) {
                    takeAway(to)
                    engine.report("Nothing was saved there: the take is no longer in Takes.")
                    return@launch
                }
                val resolver = getApplication<Application>().contentResolver
                // Not while one of its hours is being kept as FLAC (DECISIONS 49).
                FlacKeeper.whileStill(takesDir) {
                    try {
                        val out = resolver.openOutputStream(to)
                        if (out == null) engine.report("The copy could not be written there.") else TakeZips.write(dir, out)
                    } catch (e: IOException) {
                        // A copy part written is taken away again, where the place allows it.
                        takeAway(to)
                        engine.report("The copy could not be written: ${e.message ?: "no reason given"}.")
                    } catch (e: SecurityException) {
                        engine.report("The copy could not be written: ${e.message ?: "no reason given"}.")
                    }
                }
            } finally {
                _packing.value = false
            }
        }
    }

    /**
     * A place picked for Save a Copy with no take waiting to be copied there, lost from the screen while
     * the picker was open: the empty file the picker made there goes again, where the place allows it,
     * and it is said. It was left, unsaid (DECISIONS 194).
     */
    fun copyWithoutTake(to: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            takeAway(to)
            engine.report("Nothing was saved there: the take to copy was lost while the place was picked. Press Save a Copy again.")
        }
    }

    /**
     * The file at [to], made by the picker for Save a Copy, taken away again, where the place allows
     * it: Android deletes only a document its provider gave, and a place may refuse. A refusal is let
     * be. On a thread that may wait.
     */
    private fun takeAway(to: Uri) {
        try {
            DocumentsContract.deleteDocument(getApplication<Application>().contentResolver, to)
        } catch (_: Exception) {
        }
    }

    private val _transfer = MutableStateFlow<TakeTransfer?>(null)

    /** Save Every Take or Import Takes under way, and how far it has got; null when neither is. */
    val transfer: StateFlow<TakeTransfer?> = _transfer.asStateFlow()

    private val _transferReport = MutableStateFlow<TransferReport?>(null)

    /** What the last Save Every Take or Import Takes came to, until it is seen. */
    val transferReport: StateFlow<TransferReport?> = _transferReport.asStateFlow()

    fun dismissTransferReport() {
        _transferReport.value = null
    }

    /** The folder [tree] picked through Android's own picker, as a place to write takes' zips into. */
    fun shelfIn(tree: Uri): ZipShelf {
        val resolver = getApplication<Application>().contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return ZipShelf { name ->
            val doc = try {
                DocumentsContract.createDocument(resolver, parent, "application/zip", name)
            } catch (_: Exception) {
                null
            } ?: return@ZipShelf null
            val gone = {
                try {
                    DocumentsContract.deleteDocument(resolver, doc)
                } catch (_: Exception) {
                }
                Unit
            }
            val out = try {
                resolver.openOutputStream(doc)
            } catch (_: Exception) {
                null
            }
            if (out == null) {
                gone()
                null
            } else {
                Shelved(out, gone)
            }
        }
    }

    /**
     * Save Every Take: each kept take as a zip of its own, in Save a Copy's form, onto [shelf], one
     * after another, how far it has got said as it goes, and what came of it said at the end. One
     * packing at a time, as Share's and Save a Copy's; no take while one of its hours is being kept
     * as FLAC. A zip that fails part way is taken away again (DECISIONS 119).
     */
    fun saveEveryTake(shelf: ZipShelf) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!_packing.compareAndSet(expect = false, update = true)) {
                engine.report("A take is being packed: save every take once it is done.")
                return@launch
            }
            val notSaved = mutableListOf<String>()
            var saved = 0
            val all = listTakes()
            try {
                for ((i, take) in all.withIndex()) {
                    _transfer.value = TakeTransfer("Saving", i + 1, all.size)
                    val dir = kept(take)
                    val name = "${File(take.dir).name}.zip"
                    if (dir == null) {
                        notSaved += "$name: the take is no longer in Takes."
                        continue
                    }
                    val made = shelf.create(name)
                    if (made == null) {
                        notSaved += "$name: it could not be made in the folder picked."
                        continue
                    }
                    // Not while one of its hours is being kept as FLAC (DECISIONS 49).
                    val why = FlacKeeper.whileStill(takesDir) {
                        try {
                            TakeZips.write(dir, made.out)
                            null
                        } catch (e: IOException) {
                            made.discard()
                            e.message ?: "no reason given"
                        }
                    }
                    if (why == null) saved++ else notSaved += "$name: it could not be written: $why."
                }
            } finally {
                _transfer.value = null
                _packing.value = false
            }
            _transferReport.value = TransferReport(
                title = "Save Every Take",
                summary = when {
                    notSaved.isEmpty() && saved == 1 -> "The take was saved as a zip in the folder picked."
                    notSaved.isEmpty() -> "All $saved takes were saved, each as a zip of its own, in the folder picked."
                    else -> "$saved of ${all.size} takes were saved, each as a zip of its own, in the folder picked. Not saved:"
                },
                lines = notSaved,
            )
        }
    }

    /** Where a zip being imported is unpacked, beside Takes: a take goes into Takes whole, or not at all. */
    private val importingDir: File get() = File(storage, "importing")

    /** The zips [uris] picked through Android's own picker, imported. */
    fun importTakesFrom(uris: List<Uri>) {
        val resolver = getApplication<Application>().contentResolver
        importTakes(
            uris.map { uri ->
                var name = uri.lastPathSegment ?: "A zip"
                var bytes: Long? = null
                try {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            c.getString(0)?.let { name = it }
                            if (!c.isNull(1)) bytes = c.getLong(1)
                        }
                    }
                } catch (_: Exception) {
                    // Named by its address, and its room looked at as it is written.
                }
                ZipSource(name, bytes) {
                    try {
                        resolver.openInputStream(uri)
                    } catch (_: Exception) {
                        null
                    }
                }
            },
        )
    }

    /**
     * Import Takes: each zip in [sources], in Save a Copy's form, taken into Takes as a take of its
     * own under its folder's name, one after another, how far it has got said as it goes and what
     * came of each said at the end. Each is unpacked beside Takes, checked by core's reading of a take
     * (bridge `catalog::check_take`), and only then moved in whole. One already in Takes, one with no
     * room for it by Listen's rule, a damaged zip and one not of that form are left out, each said in
     * words (DECISIONS 120).
     */
    fun importTakes(sources: List<ZipSource>) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!_packing.compareAndSet(expect = false, update = true)) {
                engine.report("A take is being packed: import takes once it is done.")
                return@launch
            }
            val notTaken = mutableListOf<String>()
            var taken = 0
            try {
                for ((i, source) in sources.withIndex()) {
                    _transfer.value = TakeTransfer("Importing", i + 1, sources.size)
                    val why = importOne(source)
                    if (why == null) taken++ else notTaken += "${source.name}: $why"
                }
            } finally {
                importingDir.deleteRecursively()
                _transfer.value = null
                _packing.value = false
            }
            showTakes()
            // An hour brought in as a WAV is kept as FLAC, as a take's last hour is after Stop (DECISIONS 49).
            FlacKeeper.keepPending(takesDir)
            _transferReport.value = TransferReport(
                title = "Import Takes",
                summary = when {
                    notTaken.isEmpty() && taken == 1 -> "The take was imported into Takes."
                    notTaken.isEmpty() -> "All $taken takes were imported into Takes."
                    else -> "$taken of ${sources.size} were imported into Takes. Not imported:"
                },
                lines = notTaken,
            )
        }
    }

    /** Take the zip [source] into Takes; why not, in a sentence, where it is not taken in. */
    private fun importOne(source: ZipSource): String? {
        val staging = importingDir.apply {
            deleteRecursively()
            mkdirs()
        }
        val app = getApplication<Application>()
        // Room for it, where its size is known, before anything is written; then as it is written.
        source.bytes?.let { bytes ->
            val free = staging.usableSpace
            if (!roomLeft(bytes, free)) {
                return "Importing it needs ${Formatter.formatShortFileSize(app, bytes)}, and the tablet has " +
                    "${Formatter.formatShortFileSize(app, free.coerceAtLeast(0))} free: too little to take it in and " +
                    "still have room for a take. Delete takes you no longer need, or free some space, then import it."
            }
        }
        val input = source.open() ?: return "It could not be read."
        val unpacked = try {
            TakeZips.unpack(
                input,
                staging,
                refuse = { folder -> if (File(takesDir, folder).exists()) "$folder is already in Takes, so it was left as it is." else null },
                room = {
                    if (roomLeft(0, staging.usableSpace)) {
                        null
                    } else {
                        "The tablet ran out of room for it, keeping room for a take. Delete takes you no longer need, " +
                            "or free some space, then import it."
                    }
                },
            )
        } catch (e: IOException) {
            return "It could not be imported: ${e.message ?: "no reason given"}."
        }
        val dir = when (unpacked) {
            is Unpacked.Refused -> return unpacked.why
            is Unpacked.Take -> unpacked.dir
        }
        // A take as core reads one: its session.json, and every hour it lists (DECISIONS 120).
        val check = try {
            checkTake(dir.absolutePath)
        } catch (e: IllegalStateException) {
            TakeCheck(why = e.message)
        } catch (e: IllegalArgumentException) {
            TakeCheck(why = e.message)
        }
        if (!check.ok) return "${dir.name}: ${check.why ?: "it is not a take core can read."}"
        val into = File(takesDir, dir.name)
        if (into.exists()) return "${dir.name} is already in Takes, so it was left as it is."
        return if (dir.renameTo(into)) null else "It could not be moved into Takes."
    }

    /**
     * The line of this app's own under a report core wrote: core names its
     * own software there, and a report from this app says what made it.
     */
    val madeWith: String
        get() = "Made with Tablet Timegrapher ${BuildConfig.VERSION_NAME}, " +
            "based on Open Timegrapher core ${core.core.commit.take(10)}"

    /** The positions table as core writes it, for Copy ("tsv") and Share ("text"), with [madeWith] under it. */
    fun positionsReport(format: String): String? =
        engine.positionsReport(format)?.let { "${it.trimEnd('\n')}\n\n$madeWith\n" }

    /** Save was pressed: keep the take on the bench, now or at Stop. */
    fun keepTake() {
        _kept.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Said beside the take's own folder too, so it is kept even if the app can't stop it.
                engine.takeFolder?.let { scratch.markKeep(File(it)) }
                // Moved in its turn with the take's Stop, once it has stopped, and kept as FLAC then.
                // Going by the phase as Save was pressed, a take saved as it stopped stayed behind, and
                // one moved after its Stop kept its last hour a WAV (DECISIONS 151).
                engine.inTurn {
                    if (engine.phase.value == Phase.Stopped) {
                        keepIfAsked(engine.snapshot.value)
                        FlacKeeper.keepPending(takesDir)
                    }
                }
            } catch (e: IOException) {
                // A folder that can't be marked or read: said, and Save can be pressed again. It ended
                // the app (DECISIONS 153).
                _kept.value = false
                engine.report("The take could not be kept: ${e.message ?: "no reason given"}.")
            }
        }
    }

    /**
     * Whether the take on the bench is a microphone's, by the take itself, not by Listen To, which can
     * be switched with a take on the bench (DECISIONS 82). Before its first snapshot, by the kind the
     * engine noted as it began; with no take begun, by Listen To ([hearsMicrophone]).
     */
    val benchHearsMicrophone: Boolean
        get() {
            // The note first: the take's first snapshot is on the bench before its note goes, so the
            // snapshot read after the note has gone is the take's own (DECISIONS 198).
            val noted = engine.kindBeforeSnapshot
            return hearsMicrophone(noted, engine.snapshot.value?.source?.kind, settings.value.input)
        }

    /** Why Save has nothing to keep, when it hasn't; null when it has ([saveRefusedWhy]). */
    fun saveRefused(phase: Phase): String? {
        // The note first, as above (DECISIONS 198).
        val noted = engine.kindBeforeSnapshot
        val snap = engine.snapshot.value
        return saveRefusedWhy(
            phase,
            noted,
            snap?.source?.kind,
            snap?.status?.takeDir,
            settings.value.input,
            benchTakeDeleted,
        )
    }

    /** Keep the take [snap] is of, if it is to be kept: it moves into Takes. On a thread that may wait. */
    private fun keepIfAsked(snap: Snapshot?) {
        if (!_kept.value) return
        val dir = snap?.status?.takeDir?.let(::File) ?: return
        // Already in Takes, or not there to move.
        if (!dir.exists() || dir.parentFile?.canonicalPath != scratchDir.canonicalPath) return
        val to = scratch.moveIntoTakes(dir)
        if (to != null) {
            benchTake = to
        } else {
            _kept.value = false
            engine.report("The take could not be moved into Takes.")
        }
        showTakes()
    }

    fun update(change: (AppSettings) -> AppSettings) = store.update(change)

    val averageS: Double get() = settings.value.averageS ?: core.defaultAverageS
    val settleS: Double get() = settings.value.settleS ?: core.settleS

    fun stripSeconds(s: AppSettings): Double = s.stripSpanS ?: core.defaultStripS

    /** The key the input in use keeps its clock correction under ([AppSettings.clockKey]). */
    private fun clockKey(s: AppSettings): String = s.clockKey()

    val software: String
        get() = "Tablet Timegrapher ${BuildConfig.VERSION_NAME} " +
            "(timegrapher-core ${core.core.version} ${core.core.commit.take(8)})"

    /** Whether Listen needs the microphone, and so its permission. */
    val needsMicrophone: Boolean get() = settings.value.input == InputKind.Microphone

    /** How long the Positions Test measures each position, seconds. */
    val testMeasureS: Double get() = settings.value.testMeasureS ?: core.positionsTest.measureS

    /** Start a Positions Test: a new take, the watch dial up, led through the six positions. */
    fun startTest() = listen(test = true)

    private val _testAfter = MutableStateFlow(false)

    /** Whether the next Positions Test is the 24 Hours After half, set against a full-wind test. */
    val testAfter: StateFlow<Boolean> = _testAfter.asStateFlow()

    private val _fullWinds = MutableStateFlow(FullWinds())

    /** The kept full-wind tests the next test can be set against: those begun 12 to 36 hours ago. */
    val fullWinds: StateFlow<FullWinds> = _fullWinds.asStateFlow()

    private val _compareWith = MutableStateFlow<FullWindChoice?>(null)

    /** The full-wind test picked for the 24 Hours After half. */
    val compareWith: StateFlow<FullWindChoice?> = _compareWith.asStateFlow()

    fun setTestAfter(after: Boolean) {
        _testAfter.value = after
        if (after) refreshFullWinds()
    }

    fun setCompareWith(choice: FullWindChoice?) {
        _compareWith.value = choice
    }

    /** Read the Takes folder for full-wind tests again; the newest is picked unless one already is. */
    fun refreshFullWinds() {
        viewModelScope.launch(Dispatchers.IO) {
            val found = try {
                fullWindsIn(takesDir.absolutePath)
            } catch (e: IllegalStateException) {
                engine.report(e.message ?: "The kept tests could not be listed.")
                FullWinds()
            } catch (e: IllegalArgumentException) {
                engine.report("The kept tests could not be listed: ${e.message ?: "no reason given"}.")
                FullWinds()
            }
            _fullWinds.value = found
            val picked = _compareWith.value
            _compareWith.value = found.tests.firstOrNull { it.dir == picked?.dir } ?: found.tests.firstOrNull()
        }
    }

    /** Why Start Test can't start the 24 Hours After half, when it can't; null when it can. */
    fun startTestRefused(): String? = when {
        !_testAfter.value -> null
        _compareWith.value == null -> _fullWinds.value.none.ifEmpty { "No full-wind test is kept to set this one against." } +
            " Run a full-wind test with the microphone and keep its take, then come back 24 hours later."
        else -> null
    }

    fun testAction(action: String) = engine.testAction(action)

    fun setTestMeasure(seconds: Double) = update { it.copy(testMeasureS = seconds) }

    /** Start a take with the settings as they stand; with [test], a Positions Test on it. */
    /**
     * Stop With No Beat's minutes as Settings has them, core's starting minutes where none were
     * picked; null while it is switched off (#1934).
     */
    private fun noBeatMinutes(s: AppSettings): Int? =
        if (s.noBeatStop) s.noBeatStopMin ?: core.noBeatStopMin.default else null

    fun listen(test: Boolean = false) {
        val s = settings.value
        val app = getApplication<Application>()
        val recording = s.input == InputKind.Microphone
        val keep = recording && s.saveTakes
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
        // A microphone picked in Settings and not plugged in: said, rather than Android's own choice
        // heard in its place unnoticed (DECISIONS 82).
        if (input is Input.Microphone && s.deviceKey.isNotEmpty() && input.device == null) {
            engine.report(
                "The microphone picked in Settings (${Inputs.nameOf(s.deviceKey)}) is not plugged in. " +
                    "Plug it in, or pick Whichever Android Picks, then press Listen.",
            )
            return
        }
        // Room for the sound, by the rule the take is held to while it is heard (DECISIONS 53), at the
        // input's own rate, counting the last take not kept, which Listen lets go itself. Looked at
        // before anything on the bench changes: a refused Listen leaves it as it was (DECISIONS 78).
        val stopsAtMin = if (input is Input.Microphone) {
            Engine.minutesToRun(scratchDir.usableSpace, scratch.clearable(), input.sampleRate)
        } else {
            Long.MAX_VALUE
        }
        if (stopsAtMin < ROOM_TO_START_MIN) {
            engine.report(
                "There is room for only $stopsAtMin minutes of sound on the tablet. " +
                    "Delete takes you no longer need, or free some space, then press Listen.",
            )
            return
        }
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
            findTones = s.findTones,
            // Only a microphone's tones are its own to remember.
            tonesFile = if (recording) tonesFile.absolutePath else null,
            // Only what a microphone heard is a take: it is written as it is heard, and kept at Stop or let go.
            saveDir = if (recording) scratchDir.absolutePath else null,
            software = software,
            testMeasureS = if (test) testMeasureS else null,
            testAfter = if (test && _testAfter.value) _compareWith.value?.dir else null,
            // Only a microphone's take is stopped by it: the bridge leaves any other alone.
            noBeatStopMin = noBeatMinutes(s),
            positionNames = s.positionNames,
        )
        engine.setStripSeconds(stripSeconds(s))
        val roomWarning = if (stopsAtMin < ROOM_TO_WARN_MIN) {
            "The tablet has room for this take to run at least about $stopsAtMin minutes: " +
                "it stops itself before the tablet fills, and is kept as asked."
        } else {
            null
        }
        // No keeping as FLAC from here to the take's Stop, or to a start that fails (onOver).
        FlacKeeper.hold()
        // A microphone's take is heard in the foreground to its Stop: off screen, Android gave the app
        // silence for its microphone (DECISIONS 91).
        if (recording) TakeService.start(app)
        // A test runs until its last position is read, whatever the test length set.
        engine.start(
            input,
            config,
            if (test) 0 else s.testLengthS,
            room = if (recording) ({ scratchDir.usableSpace }) else null,
            // What the bench says of the take is set in the start's turn, once it is the take
            // beginning, as Open's is (DECISIONS 155); as it is said to be Starting, before the last
            // take closes, so a Save pressed as it begins is kept (DECISIONS 200).
            starting = {
                _kept.value = keep
                _openedTake.value = null
                benchTake = null
                benchTakeDeleted = false
            },
        ) {
            // The last take that was not kept goes now; one left unstopped and to be kept is kept, and
            // said as the app's start says it: it was kept here without a word (DECISIONS 152).
            val rescued = if (recording) scratch.tidy(clear = true) else 0
            if (rescued > 0) showTakes()
            // Said once the take begins, which clears the status line first.
            val said = listOfNotNull(rescued.takeIf { it > 0 }?.let(::keptSaid), roomWarning)
            if (said.isNotEmpty()) engine.report(said.joinToString(" "))
        }
    }

    fun stop() = engine.stop()

    /**
     * The Listen card's time: how much of the take is heard, and, while it listens, the length it stops
     * at, as it was started. Settings' Test Length was said, which a Positions Test or a take opened
     * never stops at, and which a change mid-take does not move (DECISIONS 99).
     */
    fun listenTime(snapshot: Snapshot?, phase: Phase): String = buildString {
        append(listenHeard(snapshot))
        val length = engine.takeLengthS
        if (length > 0 && phase == Phase.Listening) {
            append(" / ").append(Native.lengthText(length.toDouble()))
        }
    }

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

    /** Whether the take on the bench was opened from Takes ([openedFromTakes]). */
    private val openedOnBench: Boolean
        get() {
            // The note first, as for benchHearsMicrophone (DECISIONS 201).
            val noted = engine.kindBeforeSnapshot
            return openedFromTakes(noted, engine.snapshot.value?.source?.kind)
        }

    /**
     * The Calibre card's calibre, beat rate and lift. On a take opened from Takes each is that take's
     * own: it is read again with it, and Settings, and with them the next Listen, are left as they
     * were, as the desktop app sets a microphone's watch aside while a recording is open and puts it
     * back at the next Listen (DECISIONS 109). On any other take, as Settings' below.
     */
    fun pickCalibre(name: String) = if (openedOnBench) engine.setCalibre(name) else setCalibre(name)
    fun pickBph(bph: Int?) = if (openedOnBench) engine.setBph(bph) else setBph(bph)
    fun pickLift(deg: Double?) = if (openedOnBench) engine.setLift(deg) else setLift(deg)

    /**
     * Settings' calibre, beat rate and lift, for the next Listen. A calibre's beat rate and lift
     * replace any set by hand. Each re-reads a take of this app's own on the bench with its one change,
     * what else it is read with staying its own (DECISIONS 85); a take opened from Takes is left
     * alone, reading on with its own, and Settings' are the next Listen's (DECISIONS 114).
     */
    fun setCalibre(name: String) {
        update { it.copy(calibre = name, bph = null, liftDeg = null) }
        if (!openedOnBench) engine.setCalibre(name)
    }

    fun setBph(bph: Int?) {
        update { it.copy(bph = bph) }
        if (!openedOnBench) engine.setBph(bph)
    }

    fun setLift(deg: Double?) {
        update { it.copy(liftDeg = deg) }
        if (!openedOnBench) engine.setLift(deg)
    }

    fun setClockPpm(ppm: Double?) {
        val key = clockKey(settings.value)
        update { s ->
            s.copy(clockPpm = if (ppm == null) s.clockPpm - key else s.clockPpm + (key to ppm))
        }
        // The take on the bench is read with it now, where it is a microphone's; a later move compares
        // with it (DECISIONS 74 and 82).
        if (benchHearsMicrophone) {
            takeClockPpm = ppm
            engine.setClockPpm(ppm)
        }
    }

    /** One sound file copied in for Play a File at a time (DECISIONS 126). */
    private val copyingIn = Mutex()

    /**
     * Take a recording picked from the tablet's files as the file to play:
     * core reads a file by its path, so it is copied into the app's cache.
     */
    fun importFile(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            copyingIn.withLock { copyIn(uri) }
        }
    }

    /**
     * Copy the sound file at [uri] in for Play a File, into a folder of its own. The copies before it
     * go only once it is whole, but for the one picked last, which may be playing: a copy that fails
     * leaves Play a File on the file it had, and a file picked while another copies waits for it
     * rather than emptying its folder (DECISIONS 126).
     */
    private fun copyIn(uri: Uri) {
        val app = getApplication<Application>()
        val replay = File(app.cacheDir, "replay")
        var into: File? = null
        val why = try {
            val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            replay.mkdirs()
            val dir = java.nio.file.Files.createTempDirectory(replay.toPath(), "pick").toFile().also { into = it }
            val copy = File(dir, playName(name))
            val copied = app.contentResolver.openInputStream(uri)?.use { input ->
                copy.outputStream().use { input.copyTo(it) }
            }
            if (copied == null) {
                "The file could not be opened."
            } else {
                val before = settings.value.filePath.takeIf { it.isNotEmpty() }?.let { File(it).parentFile }
                update { it.copy(filePath = copy.absolutePath, fileName = name ?: copy.name, input = InputKind.File) }
                replay.listFiles()?.filter { it != dir && it != before }?.forEach { it.deleteRecursively() }
                null
            }
        } catch (e: IOException) {
            "The file could not be read: ${e.message ?: "no reason given"}."
        } catch (e: SecurityException) {
            "The file could not be read: ${e.message ?: "no reason given"}."
        } catch (e: IllegalArgumentException) {
            "The file could not be read: ${e.message ?: "no reason given"}."
        }
        if (why != null) {
            into?.deleteRecursively()
            engine.report(why)
        }
    }

    fun setStripSpan(seconds: Double) {
        update { it.copy(stripSpanS = seconds) }
        engine.setStripSeconds(seconds)
    }

    /** What is said of [kept] takes the app could not stop, kept in Takes as it starts or at a Listen. */
    private fun keptSaid(kept: Int): String =
        if (kept == 1) "A take the app could not stop was kept in Takes, up to where its sound ends."
        else "$kept takes the app could not stop were kept in Takes, up to where their sound ends."

    /**
     * The work done as the view model is made, last, once everything above is in place: a take an
     * earlier run could not stop, and was to be kept, is kept now. Kept as a job so a test can wait
     * for it to end, where it slept a second and hoped (DECISIONS 197).
     */
    internal val startUp: Job = viewModelScope.launch(Dispatchers.IO) {
        // What was packed before: nothing reads it any more. Emptied under the packing's flag, as
        // Share empties it: emptied at once with a Share, it went under the zip being made. Left
        // while the flag is held; Share empties it of those over an hour old (DECISIONS 192).
        if (_packing.compareAndSet(expect = false, update = true)) {
            try {
                exportsDir.deleteRecursively()
            } finally {
                _packing.value = false
            }
        }
        // In its turn with a Listen's own tidy: run at once with it, the take was Listen's to keep,
        // unsaid (DECISIONS 152).
        val kept = engine.inTurn { scratch.tidy(clear = false) }
        if (!listening) FlacKeeper.keepPending(takesDir)
        if (kept > 0) {
            showTakes()
            engine.report(keptSaid(kept))
        }
    }
}
