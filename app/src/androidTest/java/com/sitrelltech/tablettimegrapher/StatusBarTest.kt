// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.media.MediaRecorder
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sitrelltech.tablettimegrapher.audio.MicCapture
import com.sitrelltech.tablettimegrapher.core.CuttingOut
import com.sitrelltech.tablettimegrapher.core.DemoWatch
import com.sitrelltech.tablettimegrapher.core.Fact
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.core.Session
import com.sitrelltech.tablettimegrapher.core.SessionConfig
import com.sitrelltech.tablettimegrapher.core.Snapshot
import com.sitrelltech.tablettimegrapher.core.SourceDoc
import com.sitrelltech.tablettimegrapher.core.Tones
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.ui.bench.StatusBar
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The status line at 1280 dp, the width of the tablet the app is used on.
 * There (2026-12-05) the notice that a steady tone had come up was cut
 * short after "came up", with a third of the line empty beside it: the
 * words that say what to do were the ones lost.
 */
@RunWith(AndroidJUnit4::class)
class StatusBarTest {
    @get:Rule
    val compose = createComposeRule()

    private val heard = "Listening to Microphone at 48000 Hz, Voice Recognition"
    private val notched = "Notched out 9.01 and 9.99 kHz"
    private val cameUp = "A steady tone came up near 2.28 kHz: Listen again to take it out"

    /** A take's snapshot as a microphone's reads while it listens, with these tones and limits. */
    private fun listening(tones: Tones, limits: List<Fact>, cuttingOut: CuttingOut? = null): Snapshot {
        val watch = DemoWatch(bph = 21_600, seconds = 6.0, speed = 25.0)
        val real = Session.demo(SessionConfig(averageS = 20.0), watch).use { s ->
            val until = System.currentTimeMillis() + 60_000
            while (s.snapshot(30.0)?.ended != true) {
                assertTrue("the demo watch's end", System.currentTimeMillis() < until)
                Thread.sleep(50)
            }
            s.snapshot(30.0)!!
        }
        return real.copy(
            state = "listening",
            sampleRate = 48_000,
            calibre = "Seiko NH35A",
            source = SourceDoc("microphone", "Microphone", 48_000),
            status = real.status.copy(
                tones = tones,
                limits = limits,
                signal = "29.7×",
                takeDir = "/takes/kept",
                cuttingOut = cuttingOut,
            ),
        )
    }

    private fun show(snapshot: Snapshot) {
        val opened = MicCapture.Opened(48_000, 16, "Microphone", MediaRecorder.AudioSource.VOICE_RECOGNITION, true, emptyList())
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(1280.dp)) {
                    StatusBar(AppSettings(), snapshot, Phase.Listening, problem = null, opened = opened, kept = true, onDismissProblem = {})
                }
            }
        }
    }

    /**
     * Whether the text that holds [words] is drawn cut short, its end swapped for an ellipsis.
     * (`hasVisualOverflow` does not say: it is true of any one-line text given more room than it
     * fills.)
     */
    private fun cutShort(words: String): Boolean {
        val laid = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(words, substring = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laid) }
        return laid.single().let { it.isLineEllipsized(0) || it.multiParagraph.didExceedMaxLines }
    }

    @Test
    fun aToneThatCameUpIsSaidInFull() {
        show(listening(Tones(text = notched, cameUpText = cameUp), emptyList()))
        assertFalse("the tones", cutShort(cameUp))
        // Both do not fit in 1280 dp: it is what is listened to that gives way.
        assertTrue("what is listened to", cutShort(heard))
    }

    @Test
    fun withAChipBesideItTheToneIsStillSaidInFull() {
        val limits = listOf(Fact("1 Faint Side Left Out", "One side's sound was too faint to read."), Fact("1% Clipped", "Some samples were at full scale."))
        show(listening(Tones(text = notched, cameUpText = cameUp), limits))
        assertFalse("the tones", cutShort(cameUp))
        compose.onNodeWithText("1 Faint Side Left Out +1").assertExists()
    }

    /** A microphone that keeps cutting out is said before the take's other facts, whole. */
    @Test
    fun aMicrophoneThatKeepsCuttingOutIsSaidInFull() {
        val words = "The microphone keeps cutting out, 11 times in the last 30 s: unplug it and plug it in again"
        val limits = listOf(Fact("1 Faint Side Left Out", "One side's sound was too faint to read."))
        show(listening(Tones(text = notched), limits, CuttingOut(11, 30.0, words)))
        assertFalse(cutShort(words))
        compose.onNodeWithText("Keeping the Take").assertExists()
        compose.onNodeWithText("1 Faint Side Left Out").assertExists()
    }

    /**
     * A take opened from Takes is heard again through the analysis, which on the tablet takes in a
     * few seconds of sound a second: the line says how long it is, and the readings kept at its Stop
     * are shown at once.
     */
    @Test
    fun anOpenedTakeSaysHowLongItIsAndWhatItReadAtItsStop() {
        val real = listening(Tones(), emptyList())
        val opened = real.copy(source = SourceDoc("take", "2026-12-05T19-09-08_DU", 48_000), status = real.status.copy(takeDir = null))
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(1280.dp)) {
                    StatusBar(
                        AppSettings(), opened, Phase.Listening, problem = null, opened = null, kept = false, onDismissProblem = {},
                        openingOf = "2:26:16",
                        keptFigures = "+1.2 s/d · 272° · 1.22 ms",
                    )
                }
            }
        }
        compose.onNodeWithText("Opening, of 2:26:16", substring = true).assertExists()
        compose.onNodeWithText("Opened from Takes").assertExists()
        compose.onNodeWithText("At its Stop: +1.2 s/d · 272° · 1.22 ms").assertExists()
        assertFalse(cutShort("At its Stop"))
    }

    /**
     * A take opened from Takes is named by its own calibre, none here, not by Settings': the line
     * named a take heard with no calibre as the calibre in Settings (DECISIONS 85).
     */
    @Test
    fun anOpenedTakeIsNamedByItsOwnCalibre() {
        val real = listening(Tones(), emptyList())
        val opened = real.copy(calibre = null, source = SourceDoc("take", "2026-12-05T19-09-08_DU", 48_000))
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(1280.dp)) {
                    StatusBar(AppSettings(calibre = "Omega 2500"), opened, Phase.Stopped, problem = null, opened = null, kept = false, onDismissProblem = {})
                }
            }
        }
        compose.onNodeWithText("No Calibre", substring = true).assertExists()
        compose.onNodeWithText("Omega 2500", substring = true).assertDoesNotExist()
    }

    /**
     * A take stopped by Stop With No Beat says why, in core's words, after whether it was kept: whole,
     * in the place of the facts about what was heard, with no failure's mark; a tap puts it away
     * (#1934). While a take listens there is nothing of it to say.
     */
    @Test
    fun aTakeStoppedForNoBeatSaysWhyInFull() {
        val words = "Stopped listening. No beat heard since 6 Dec 12:42."
        val stopped = listening(Tones(text = notched), emptyList()).copy(state = "stopped")
        var phase by mutableStateOf(Phase.Stopped)
        var dismissed = false
        compose.setContent {
            TimegrapherTheme(dark = false, textScale = 1f) {
                Box(Modifier.requiredWidth(1280.dp)) {
                    StatusBar(
                        AppSettings(), stopped, phase, problem = null, opened = null, kept = true, onDismissProblem = {},
                        note = words,
                        onDismissNote = { dismissed = true },
                    )
                }
            }
        }
        compose.onNodeWithText("Take Kept").assertExists()
        assertFalse(cutShort(words))
        compose.onNodeWithText("signal", substring = true).assertDoesNotExist()
        compose.onNodeWithText(words).performClick()
        assertTrue("a tap puts it away", dismissed)
        phase = Phase.Listening
        compose.waitForIdle()
        compose.onNodeWithText(words).assertDoesNotExist()
        compose.onNodeWithText("signal", substring = true).assertExists()
    }

    @Test
    fun withNothingComeUpBothAreSaidInFull() {
        show(listening(Tones(text = "Notched out 2.28, 9.01 and 10 kHz"), emptyList()))
        assertFalse("the tones", cutShort("Notched out"))
        assertFalse("what is listened to", cutShort(heard))
    }
}
