// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui.bench

import com.sitrelltech.tablettimegrapher.core.CoreInfo
import com.sitrelltech.tablettimegrapher.core.Native

/**
 * What each "?" says. The texts are Open Timegrapher's own help
 * (`crates/timegrapher-app/src/help.rs` at commit 736b0295b3d8,
 * GPL-3.0-or-later, by Peter Hudson and its contributors), taken on
 * 2026-12-04: about a fifth of the lines word for word, most of the rest
 * cut to what this app shows or reworded where a press stands in for a
 * hover. The Positions Test's and Takes' are this app's own.
 *
 * Each is a list of lines in the guide's shape: the first answers "what is
 * this?" in a sentence; a line starting `## ` heads a group; `- ` is a
 * bullet. A figure core owns (the default lift angle, the settle) is asked
 * of core where it is said, never typed here.
 */
object Help {
    val rate = listOf(
        "How many seconds a day the watch would gain (+) or lose (−) if it kept running exactly as it did " +
            "over the beats the reading was fitted to.",
        "## What It Shows",
        "- It comes from a straight line fitted to the time of every beat. A watch on time beats exactly " +
            "as often as its beat rate says, a gaining one a little more often.",
        "- The fit takes the tick and the tock together, so beat error doesn't move it.",
        "- The line under it is the last minute of the figure.",
        "## The ± Figure",
        "- The ± is how far the figure could be off from the scatter of its rates over the run so far: a " +
            "property of the measurement, not of the watch.",
        "- It needs some minutes of beats, so the first readings have none.",
        "- Anything the ± can't show (a short stretch, missing beats) is named beside the title.",
        "## The Input's Clock",
        "- The rate is read on the microphone's own clock. A sound input's crystal runs a steady few " +
            "tens of parts per million off, which moves every rate read on it by a second or more a day.",
        "- Settings > Microphone > Input Clock takes that error once you know it. Until then, pressing " +
            "the figure says the input's clock is not corrected.",
    )

    val amplitude = listOf(
        "How far the balance swings each way from rest, in degrees, averaged over the ticks and tocks of " +
            "the averaging time.",
        "## What It Shows",
        "- It is worked out from the time between the unlock and the drop of each beat (the Unlock and " +
            "Drop marks on the Tick Tock Profile) and the lift angle.",
        "- So it is only as right as the lift angle, the Lift on the Calibre card.",
        "- Tick and Tock, under the figure, are the amplitude measured from each kind of beat alone.",
        "## The ± Figure",
        "- The ± is roughly how far the amplitude could be off from the scatter of its short pieces " +
            "alone. It is precision, not accuracy.",
        "- The amplitude moves with the lift angle in proportion, so a lift angle that is a little out " +
            "matters more than the ±.",
        "- Anything the ± can't show (a lift angle assumed, clipped beats, a short stretch) is named " +
            "beside the title.",
    )

    val beatError = listOf(
        "How unevenly the tick and the tock are spaced, in milliseconds: zero when the balance's rest " +
            "point sits exactly midway between the pallet stones' lifting.",
        "## What It Shows",
        "- The big figure is timed from the unlock, the first sound of each beat, where that is found: " +
            "the usual reading, and the one to quote. Where it isn't found, the figure is timed from the " +
            "drop, drawn grey, and the card says so.",
        "- The smaller one under it is timed from the beat as a whole, nearer the drop.",
        "- On the Paper Strip the row of Tick dots and the row of Tock dots stand the big figure apart: " +
            "each row is set where its side's unlock came, as a bench timegrapher draws them. With " +
            "Settings > Paper Strip > Rows the Beat Error Apart off, each dot is at its beat and the rows " +
            "stand the smaller figure apart, as on Open Timegrapher's strip.",
        "- To bring a watch into beat, move the stud until the big figure is at its least: the two rows " +
            "come together as it falls.",
        "- Press the figure for the beat error as an angle of the balance's swing, which stays the same " +
            "as the amplitude falls.",
        "## Reading It",
        "- It is shown as a size. Which beat is the tick depends on where the analysis first locks on, " +
            "so which side is longer can flip from one run to the next.",
        "- The ± is the scatter of its short pieces. Anything it can't show (clipped beats, a short " +
            "stretch) is named beside the title.",
    )

    val position: List<String> by lazy {
        val settle = Native.durationText(CoreInfo.instance.settleS)
        listOf(
            "The position the watch is in on the stand: Dial Up, Dial Down, or standing on its edge with " +
                "the crown up, down, left or right.",
            "## What It Shows",
            "- The picture shows the watch as it lies, the hour that points up at the top. Beside it is " +
                "the position's name.",
            "## Controls",
            "- The six buttons DU, DD, CU, CD, CL and CR set it.",
            "## Changing It",
            "- Changing it while listening marks a new stretch on the strip. The readings then use only " +
                "this position's beats.",
            "- The settling after a move ($settle unless set in Settings > Test Period) is left out of " +
                "the readings. A kept take notes each position.",
        )
    }

    val listen = listOf(
        "Listen starts the microphone; Stop lets go of it and keeps everything on show.",
        "## Controls",
        "- Listen: starts a new take from the input chosen in Settings > Microphone.",
        "- Save: lit while the take is kept. What the microphone hears is kept at Stop unless Settings > " +
            "Takes says otherwise; press Save to keep a take that would not be.",
        "- Average Over: how many seconds of beats each reading is worked out over. Longer is steadier, " +
            "shorter follows changes sooner.",
        "- The time is how long the take has run; with a Test Length set, it shows that too.",
        "## Steady Tones",
        "- A take's first seconds are listened to for a steady whine in the sound, such as a USB " +
            "connection's. What is found is notched out of the take, with what the microphone was found " +
            "to carry in earlier takes: the status line says which.",
        "- A tone that comes up later stays in that take, and the status line says so: Stop and Listen " +
            "again to take it out.",
        "- Settings > Microphone > Find Steady Tones turns this off.",
        "## A Microphone That Cuts Out",
        "- Sound that stops and comes back is left out of the take as a break; Signal lists each one.",
        "- When it has happened three times in half a minute the status line says that the microphone " +
            "keeps cutting out. Pull its plug and put it back: the line goes once the sound has held " +
            "for half a minute.",
    )

    val calibre: List<String> by lazy {
        val lift = degrees(CoreInfo.instance.defaultLiftDeg)
        listOf(
            "What the readings are worked out for: the watch's calibre, its beat rate and its lift " +
                "angle, the three in one place.",
            "## Controls",
            "- Calibre: pick it from the table and it sets the beat rate and the lift angle.",
            "- Beat Rate: with no calibre set it is Auto, the standard rate nearest to the beats of the " +
                "first few seconds, shown beside it. Hold keeps the rate Auto found.",
            "- Lift: with no calibre set, Lift is the default $lift.",
            "- Set either here, for a watch that beats at an unusual rate or runs far off, or whose lift " +
                "angle you know.",
            "## Words",
            "- A beat rate is how many beats the watch makes an hour, ticks and tocks counted alike.",
            "- The lift angle is what Amplitude is worked out from.",
        )
    }

    val strip = listOf(
        "Each beat as a dot, Tick and Tock in their colours, placed by how early or late it came against " +
            "a steady beat.",
        "## What It Shows",
        "- A watch that gains draws a line that climbs; one that loses, a line that falls. A watch on " +
            "time draws a level line.",
        "- The gap between the row of Tick dots and the row of Tock dots is the beat error: the Beat " +
            "Error card's figure, each row set where its side's unlock came. Settings > Paper Strip > Rows " +
            "the Beat Error Apart, off, leaves each dot at its beat instead.",
        "- How far the rows are moved is the middle of the last four minutes' readings, so one reading " +
            "that finds an unlock in the wrong place does not move them. The rows then move only as the " +
            "beats themselves do: at once when the watch is put in beat, before the card's figure follows.",
        "- A line runs through the middle of each row, the beats faint behind it, so the rows read as " +
            "two clean lines (Settings > Paper Strip > A Line Through Each Row).",
        "- While listening, a pen draws each beat as it passes, a moment behind the sound (Settings > " +
            "Paper Strip > Draw Beat by Beat). Beats close together along the paper are drawn finer.",
        "- With all panes shown, the band along the top is the position: solid while the watch settles " +
            "after a move, then fading to a steady level. The plain bench's paper has no band: a change " +
            "of position is a thin line across it. Beats heard while the watch settles are drawn faint.",
        "- With all panes shown, the scale beside the paper says how many milliseconds early or late a " +
            "beat came; its lines are the centre and half way to each edge. The plain bench's paper has " +
            "the lines without the scale: there the rows are read by their slope and their gap, and the " +
            "figures are on the cards.",
        "## Controls",
        "- Width: how many milliseconds early or late the strip shows either side of its centre line. " +
            "A dot that runs off one edge comes back at the other.",
        "- Length: how many seconds of beats it shows.",
        "- Centre: puts the newest beats on the centre line.",
        "- Rate Line: the line a watch at the rate shown would draw.",
        "- Direction: Across runs time left to right; Down runs the paper down the screen.",
        "- Keep the Paper Still (in Settings > Paper Strip): the trace is drawn across a paper that does not " +
            "move, and starts again from the first edge over the one before, as on a bench timegrapher. " +
            "What is left of the page before is fainter, with a gap kept clear ahead of the newest beat.",
    )

    val charts = listOf(
        "Rate, amplitude and beat error over the whole take, one chart above the other, each point a " +
            "reading over the averaging time.",
        "## What It Shows",
        "- The charts share one time axis, the take from its start.",
        "- Amplitude draws Tick's and Tock's own amplitudes beside the average.",
        "- A beat error timed from the drop, where the unlock was not found, is drawn grey.",
        "## Controls",
        "- The three toggles at the left show or hide Rate, Amplitude and Beat Error.",
    )

    val profile = listOf(
        "The typical sound of a tick (blue) and a tock (deep orange).",
        "## What It Shows",
        "- The line is the beats' typical loudness, the band where the middle of them fall. Time runs " +
            "in ms from the drop.",
        "- A line from the top is an edge: Unlock, Drop or Peak. Amplitude comes from unlock to drop, " +
            "the beat error from the unlocks.",
        "- A bar across the curve marks where an edge meets it.",
        "## Facts",
        "- Each plot's top left gives its side's time from unlock to drop.",
        "- The dashed line is the noise floor.",
    )

    /** The Positions Test pane; [info] is what core says of how a take's table is read. */
    fun positions(info: List<String>): List<String> = listOf(
        "The watch's rate, amplitude and beat error in each of the six positions, and how far they " +
            "are apart.",
        "## Running a Test",
        "- Wind the watch, put it dial up and press Start Test. A test is a take of its own.",
        "- The panel names the position, counts the settle and the measuring, and says when to turn " +
            "the watch. Press Start for the next position once the watch is in it.",
        "- Restart measures a position again after a knock; Pause holds the test.",
        "- After the sixth position the test stops by itself. Stop on the Listen card ends it early " +
            "and keeps the positions measured so far.",
        "## The Table",
        "- Each row is read as the command line reads the same stretch of a saved take.",
        "- From Average is the position's rate less the average of the positions measured.",
        "- Largest Difference is the highest figure less the lowest.",
        "- Vertical less horizontal is the crown positions' average less the dial positions'.",
        "- Beat error is a size, from the unlock, or from the drop where the unlock isn't found.",
        "## Without a Test",
        "- A take whose positions were marked on the Position card gets the same table, This Take.",
    ) + info.map { "- $it" }

    val takes = listOf(
        "The takes kept on this tablet, newest first.",
        "## What a Take Is",
        "- A folder with the sound as it was heard (FLAC) and a session.json: the watch, the calibre, " +
            "the positions and when the watch was turned, and the readings at the end.",
        "- It is the take folder the desktop app and the command line keep, so `timegrapher analyze` " +
            "reads its sound.",
        "- Only what the microphone hears is kept. A recording played or the demo watch is not.",
        "## Keeping",
        "- Save on the Listen card keeps the take on the bench. Keep Each Take keeps each one as it stops.",
        "- A take not kept goes when the next one starts.",
        "## Each Take",
        "- Open plays its sound through the bench again, with its own watch, calibre and positions.",
        "- Share and Save a Copy give the folder as one zip file.",
        "- Delete asks first.",
        "## Every Take",
        "- Save Every Take writes each take as a zip of its own, as Save a Copy does, into a folder you pick.",
        "- Import Takes brings takes in from such zips, one or many, each into Takes under its own name: from " +
            "another tablet, or a copy of this app installed under another name.",
        "- A take already in Takes, a damaged zip or one that holds no take is left out, and the end says why.",
    )

    val scope = listOf(
        "The sound of the latest beats as it came in: what an oscilloscope on the microphone would show.",
        "## What It Shows",
        "- The Tick above the Tock, each drawn from before its unlock to after its drop.",
        "- Several beats are drawn over each other, the older ones fainter: one shows exactly what was " +
            "heard, several show how much the beats vary, which the Tick Tock Profile averages away.",
    )
}
