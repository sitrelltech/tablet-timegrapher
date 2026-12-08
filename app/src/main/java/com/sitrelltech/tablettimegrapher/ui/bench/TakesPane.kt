// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import android.content.Intent
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.sitrelltech.tablettimegrapher.BenchViewModel
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.TakeDoc
import com.sitrelltech.tablettimegrapher.core.shortIn
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.Pane
import com.sitrelltech.tablettimegrapher.ui.theme.Dimens
import com.sitrelltech.tablettimegrapher.ui.theme.LocalPalette
import com.sitrelltech.tablettimegrapher.ui.theme.Type
import com.sitrelltech.tablettimegrapher.ui.widgets.IconButton
import com.sitrelltech.tablettimegrapher.ui.widgets.Icons
import com.sitrelltech.tablettimegrapher.ui.widgets.Sheet
import com.sitrelltech.tablettimegrapher.ui.widgets.Switch
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolRow
import com.sitrelltech.tablettimegrapher.ui.widgets.ToolSeparator
import com.sitrelltech.tablettimegrapher.ui.widgets.Txt
import com.sitrelltech.tablettimegrapher.ui.widgets.WordButton
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private val TakeTime: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** When a take began, in the tablet's own time: core's recorder writes it in UTC. */
private fun began(take: TakeDoc): String {
    val utc = take.startedUtc ?: return take.name
    return try {
        Instant.parse(utc).atZone(ZoneId.systemDefault()).format(TakeTime)
    } catch (_: DateTimeParseException) {
        take.name
    }
}

/**
 * The line under a take's name in Takes: its length, its [positions] in the names chosen, its test,
 * the readings kept at its end, its breaks, the microphone it noted (DECISIONS 68 and 196), and its
 * [size], or that no sound was kept.
 */
internal fun takeFacts(take: TakeDoc, positions: String, size: String): String = listOfNotNull(
    take.lengthText.takeIf { it.isNotEmpty() },
    positions.takeIf { it.isNotEmpty() },
    take.test,
    take.figures,
    when (take.breaks) {
        0 -> null
        1 -> "1 break"
        else -> "${take.breaks} breaks"
    },
    // A clock correction is a microphone's own (DECISIONS 68): the take says which one heard it.
    take.device?.takeIf { it.isNotBlank() },
    if (take.sound.isEmpty()) "no sound kept" else size,
).joinToString(" · ")

/**
 * The Takes pane: every take kept on the tablet, newest first, each as
 * core's recorder left it (its sound as FLAC and a session.json), to open
 * again on the bench, to share or copy off the tablet, or to delete.
 */
@Composable
fun TakesPane(vm: BenchViewModel, settings: AppSettings, phase: Phase) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val takes by vm.takes.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<TakeDoc?>(null) }
    // The folder of the take Save a Copy is picking a place for, kept with the screen's saved state:
    // remembered only while the screen lasted, it was lost when Android ended the app, or made the
    // screen again, while the picker was open, and the picker's empty file was left, unsaid
    // (DECISIONS 194).
    var copying by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = phase == Phase.Listening || phase == Phase.Starting || phase == Phase.Stopping
    // One take is packed at a time, and a long one takes a while: said, and the buttons wait.
    val packing by vm.packing.collectAsStateWithLifecycle()
    val deletingNow by vm.deleting.collectAsStateWithLifecycle()
    // Save Every Take or Import Takes under way, and what it came to (DECISIONS 119 and 120).
    val transfer by vm.transfer.collectAsStateWithLifecycle()
    val report by vm.transferReport.collectAsStateWithLifecycle()
    // The list follows the folder: read as the pane opens, and as a take stops.
    LaunchedEffect(phase) { vm.refreshTakes() }

    // The copy is packed straight into the place picked: nothing waits in the cache (DECISIONS 93).
    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { to ->
        val dir = copying
        copying = null
        when {
            to == null -> {}
            // The take found again by its folder, the list perhaps not read again yet.
            dir != null -> vm.saveCopy(TakeDoc(dir = dir, name = File(dir).name), to)
            // A place picked with no take waiting for it: the empty file the picker made goes again.
            else -> vm.copyWithoutTake(to)
        }
    }
    // Every take, each as a zip of its own, into a folder picked through Android's own picker.
    val saveEvery = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) vm.saveEveryTake(vm.shelfIn(tree))
    }
    // Zips of takes, one or several, picked through Android's own picker.
    val importZips = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importTakesFrom(uris)
    }

    Column(Modifier.fillMaxSize()) {
        ToolRow(Modifier.fillMaxWidth().height(Dimens.topRow).padding(horizontal = Dimens.gap12)) {
            Txt(Pane.Takes.title, Type.caption(), color = p.text, modifier = Modifier.padding(end = 8.dp))
            val moving = transfer
            if (moving != null) {
                Txt("${moving.doing} ${moving.done} of ${moving.of}…", Type.small(), color = p.textSecondary, modifier = Modifier.padding(end = 8.dp))
            } else if (packing) {
                Txt("Packing a take…", Type.small(), color = p.textSecondary, modifier = Modifier.padding(end = 8.dp))
            }
            if (deletingNow.isNotEmpty()) Txt("Deleting a take…", Type.small(), color = p.textSecondary, modifier = Modifier.padding(end = 8.dp))
            ToolSeparator()
            Txt("Keep Each Take", Type.small())
            Switch(settings.saveTakes, { on -> vm.update { it.copy(saveTakes = on) } })
            ToolSeparator()
            Txt(
                when (takes.size) {
                    0 -> "None Kept"
                    1 -> "1 Take"
                    else -> "${takes.size} Takes"
                } + if (takes.isEmpty()) "" else ", ${Formatter.formatShortFileSize(context, takes.sumOf { it.bytes })}",
                Type.small(),
            )
            ToolSeparator()
            WordButton("Save Every Take", { saveEvery.launch(null) }, enabled = takes.isNotEmpty() && !busy && !packing)
            WordButton(
                "Import Takes",
                { importZips.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
                enabled = !busy && !packing,
            )
            Spacer(Modifier.weight(1f))
            CardHelp(Pane.Takes.title, Help.takes)
        }
        if (takes.isEmpty()) {
            Txt(
                "No takes are kept yet. Save on the Listen card keeps the take on the bench; with Keep Each Take on, " +
                    "each take the microphone hears is kept as it stops. Import Takes brings takes in from their zips.",
                Type.secondary(),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            return@Column
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (take in takes) {
                // A take being deleted is opened, shared, copied or deleted no more (DECISIONS 192).
                val going = take.dir in deletingNow
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.control.copy(alpha = 0.55f))
                        .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val watch = take.watch.orEmpty().ifBlank { "Quick Listen" }
                        val calibre = take.calibre.orEmpty().ifBlank { "No Calibre" }
                        Txt("${began(take)} · $watch · $calibre", Type.bodyStrong(), maxLines = 1)
                        val facts = takeFacts(
                            take,
                            // Its positions in the names chosen; the take keeps their codes (#1994).
                            positions = take.positions.joinToString(", ") { vm.core.shortIn(it, settings.positionNames) },
                            size = Formatter.formatShortFileSize(context, take.bytes),
                        )
                        Txt(facts, Type.small(), color = p.textSecondary, maxLines = 2)
                    }
                    WordButton("Open", { vm.openTake(take) }, enabled = !busy && take.sound.isNotEmpty() && !going)
                    IconButton(
                        Icons.export,
                        "Share: the take as one zip file",
                        {
                            scope.launch {
                                vm.zipTake(take)?.let { zip ->
                                    val send = Intent(Intent.ACTION_SEND)
                                        .setType("application/zip")
                                        .putExtra(Intent.EXTRA_STREAM, vm.shareUri(zip))
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    context.startActivity(Intent.createChooser(send, take.name))
                                }
                            }
                        },
                        enabled = !packing && !going,
                    )
                    IconButton(
                        Icons.save,
                        "Save a Copy: the take as one zip file, where you choose",
                        {
                            copying = take.dir
                            saveCopy.launch("${File(take.dir).name}.zip")
                        },
                        enabled = !packing && !going,
                    )
                    IconButton(Icons.trash, "Delete…", { deleting = take }, enabled = !going)
                }
            }
        }
    }

    report?.let { r ->
        Sheet(title = r.title, onDismiss = vm::dismissTransferReport, maxWidth = 700.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt(r.summary, Type.body())
                for (line in r.lines) Txt(line, Type.small(), color = p.textSecondary)
            }
        }
    }

    deleting?.let { take ->
        Sheet(
            title = "Delete This Take?",
            onDismiss = { deleting = null },
            maxWidth = 600.dp,
            buttons = {
                WordButton("Delete", {
                    deleting = null
                    vm.deleteTake(take)
                })
                WordButton("Keep", { deleting = null }, primary = true)
            },
        ) {
            Txt(
                "${began(take)}, ${take.lengthText}: its sound and its session.json are deleted from the tablet. " +
                    "This can't be undone.",
                Type.body(),
                modifier = Modifier.padding(20.dp),
            )
        }
    }
}
