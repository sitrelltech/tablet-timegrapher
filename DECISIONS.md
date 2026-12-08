# Decisions

Choices made while building this app, newest last. Each says what was
decided, why, and who decided it.

## 2026-12-04

### 1. Core is used as a library, pinned to one commit

`timegrapher-core` is a Cargo git dependency at
`736b0295b3d80578ed1f7bae638ccc6c24e420c0` (main, 2026-12-04), after the
live-display fixes #2320, #2323, #2486, #2527 and #2542, which v1.1.0 does
not have. Move to the 1.2 tag when it is released. The desktop app is not
forked, and no file of it is in this repository. Parts of the bridge, and
the help texts, were taken from its source and the command-line tool's
where the same logic or words were needed outside core: 15, 22, 24 and 31
below, and NOTICE.md, say which. *(The brief; the last sentence corrects an
earlier one that said nothing of it was copied.)* *(The review of
2026-12-05: the typeface's three files are the desktop app's own copies of
Inter, cut down; NOTICE.md says so under Fonts.)*

### 2. Core decides; the app draws

Every reading, window, threshold, rate lock, caveat and sentence of fact
comes from core. The Rust bridge (`bridge/`) chooses which of core's figures
go where and hands them to Kotlin as JSON; Kotlin never computes a reading.
The bridge follows core's own live surfaces: the CLI's `record --live`
(`Feed`) for driving the analyzer, the strip and the trend, and the desktop
app's cards for the waiting and no-watch words. *(The brief.)*

### 3. Jetpack Compose, in Open Timegrapher's look

The UI is Kotlin and Compose, rebuilt to Open Timegrapher's design guide,
palette (read from core), fonts and bench layout, changed only where touch
needs it. None of its egui drawing code is copied. Some of the numbers and
rules it draws by are (NOTICE.md lists them), so that the strip is drawn
as its strip is. *(The owner chose Compose.)*

### 4. Its own name and icon

Open Timegrapher's brand policy asks that a modified build or fork not be
called "Open Timegrapher" or carry its logo. The app is "Tablet
Timegrapher" for now, with its own launcher icon, and says "Based on Open
Timegrapher" in About, with the credit to Peter Hudson and its
contributors. The name is one string to change. *(The review of
2026-12-05: it is typed in four: the launcher's `app_name`, the About row,
the software line each take is written with, and the line under a
positions report.)*
*(Agreed with the review session; the owner can rename it.)*

### 5. Application ID `org.example.timegrapher`

A placeholder that names nobody. Pick the real ID before the app goes to
anyone else: changing it later means a reinstall. *(The owner.)* It was
changed on the same day: 32 below.

### 6. Rust with the GNU host toolchain

This machine has no Visual Studio build tools, so Rust was installed with
the `x86_64-pc-windows-gnu` host, which needs none. It cross-compiles the
bridge for Android with the NDK through cargo-ndk. *(The owner approved the
install.)*

### 7. The bridge's tests run on Android, not on the Windows host

On this Windows-GNU host the bridge's test programs fail before they start
(an access violation at load, with either linker; a small crate that links
core runs fine, so it is the toolchain, not the bridge). The tests are run
where the code ships instead: `cargo ndk-test` on an Android emulator or
device. On Linux or macOS, plain `cargo test` in `bridge/` should work.
*(The review of 2026-12-05 found the crash is this PC's toolchain set-up,
not the bridge: llvm-dlltool's import libraries crash at load. With the
toolchain's own `dlltool` and a small `as` that hands its work to the NDK's
`clang` on the PATH, every bridge test runs here in about three minutes.
The emulator stays the place for the on-device tests and for what only
Android does.)*

### 8. Three inputs, one path

The microphone is captured in Kotlin and pushed through core's
`capture::LiveQueue`; "play a file" is core's own `capture::replay_file`;
the demo watch is core's `synth`. All three send core's events to one
worker, so a file exercises exactly what a microphone does.

### 9. No clock correction from the tablet's clock

Android does not keep its system clock steadily against network time; it
steps it when it re-syncs. So the app never times an input against the
system clock, as the desktop app does. Live rates stay on the input's own
clock with core's "input clock not corrected" caveat, and a correction in
ppm can be typed per input, applied through core's fixed clock.

For the same reason a take saved here must not carry a clock log that a
reader would correct its rates against: `clock.csv`, which core's recorder
always writes, is removed from the take's folder at Stop. If core gains an
option not to write it, use that instead. *(Agreed with the review
session.)*

### 10. Stop finishes the take

On the desktop, Stop pauses a take and Listen carries it on. Here Stop
finishes the take (its last hour kept as FLAC, `session.json` closed), and
Listen starts a new one. Simpler on a bench tablet; pause and resume can be
added on core's `Recorder::pause`/`resume`.

### 11. Commits carry a neutral author

The brief asks for no personal names or addresses in commits, so this
repository's commits are authored as "Tablet Timegrapher". Re-author them
before publishing if you want your name on the work.

### 12. A take is written as it is heard, then kept or let go

Only what the microphone hears is a take. Core's recorder writes it into a
scratch folder while it is heard. With Keep Each Take on (Settings, or the
Takes pane), or when Save on the Listen card is pressed, it moves into
`takes/` at Stop; otherwise it goes when the next take starts. A recording
played or the demo watch is never kept. The desktop keeps a Quick Listen's
sound in an Unsorted folder and has a library of watches; this app has one
folder of takes.

Takes are kept in the app's own folder on shared storage
(`Android/data/com.sitrelltech.tablettimegrapher/files/takes`), which needs no storage
permission and is reached from a computer over USB. Uninstalling the app
removes them: share or copy the ones you want first.

### 13. A take is core's take folder, with its readings kept in it

A take is the folder core's recorder leaves: `audio-001.flac` and
`session.json`. `timegrapher analyze` reads the FLAC as it reads a WAV, so
nothing is converted. The readings on the cards at Stop are passed to the
recorder as the take's `result`, as core's own surfaces keep theirs, and
the Takes pane writes them with core's `reading_text::figures`.

Share and Save a Copy give the folder as one zip file, the sound stored as
it is.

### 14. Opening a take plays it through the bench again

Open replays the take's sound with core's `capture::replay_file`, 16 times
as fast as it was heard, with the watch, calibre, beat rate, lift angle and
positions its `session.json` records; each change of position is made at
the second it was made. The desktop reads an opened take as a file in one
go, with masks and a session of its own; this is simpler and gives the same
figures here (the bridge's test holds them to the take as it was heard).
Nothing is recorded again. *(41: every hour of a longer take, with core's
`capture::replay_files`. 46: on the tablet it is heard again a few times as
fast as it was heard, not 16, so the bench says how long it is and shows
the readings kept at its Stop at once.)*

### 15. The Positions Test follows the desktop app's, read by core

`bridge/src/positions.rs` follows the desktop app's `guided.rs`: its order,
its windows (core's `take::measured`), its marking of unused time, Pause,
Resume and Restart. Each position is read by core's
`session::measure_reading`; the Average, Largest Difference, vertical less
horizontal figures and notes are core's (`session::sourced_indices_over`),
the lines beside the table are core's `position_line::test_lines`, and Copy
and Share give core's own CSV and text report. *(The review session asked
for core's session model, not figures of this app's own.)*

Differences from the desktop:

- A test is started from its pane (Start Test), and is a take of its own.
  There is no New Test set-up step.
- Each Position starts at the desktop's 1 min; Settle is the one Settle the
  whole app uses (core's 20 s unless changed). Both take a typed value in
  the desktop's ranges (5 s to 10 min, 20 s to 1 h).
- The desktop reads a finished test once more from the saved take's sound.
  Here the positions are read again at Stop from the beats heard, after
  core's `settle()`. The bridge's test compares each position with core's
  file-side read of the same take: within 0.02 s/d, 0.15° and 0.01 ms.
- Not built: Dynamic Poise, the Complication Test, and the Power Reserve
  Test. (The 24 Hours After half came later: see 25.)

### 16. A report says what made it

Core's text report names its own software ("Timegrapher 1.1.0, engine …").
Core's text is left as it is, and Copy and Share add one line under it:
"Made with Tablet Timegrapher <version>, based on Open Timegrapher core
<commit>". *(The review session, from the brand policy.)*

### 17. What touch changed

Where the desktop uses a hover, a right-click or a small target, this app
uses a press and targets of at least 44 dp:

- Each card's hover text is behind its "?"; a chip opens its sentence on a
  press.
- The Position card has six buttons in two rows, in the desktop's order.
- A menu's "Other…" opens a sheet with a number field instead of typing
  into the field itself.
- The top row is this app's panes only (Paper Strip, Tick Tock Profile,
  Scope, Charts, Signal, Positions Test, Takes); the desktop's menus and
  its other analysis panes are not built.
- The Tick Tock Profile and the Scope sit under the Paper Strip, one at a
  time.

### 18. Stay in Landscape on Android 16

From Android 16 a tablet ignores an app's requested orientation unless the
app says it relies on it. Stay in Landscape is one of this app's settings,
so the manifest sets `PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY`.
Android says that opt-out ends at API level 37; the layout already adapts
to a narrower window, so only the lock would go.

### 19. A take's opening stretch is not settled

Settling starts when the watch is moved, as in the desktop app: a take's
opening stretch, which no move began, is read from its first beat, and the
strip marks no settling there. Where the watch is moved within the Settle
of the take's start, that opening stretch is left out of the positions
table as the watch being handled (core's `take::handled`). A Positions
Test settles every position it measures, its first too.

### 20. Larger text

Text Size scales every word and figure. At Large and Larger the six cards
no longer fit one row on a 1280 dp tablet, so the bench goes to its two-row
layout (the settings cards above the readings), and a short Paper Strip
names only the marks it has room for. Closing the sound pane under the
strip gives the strip the room back.

### 21. Build versions

Android Gradle Plugin 9.2.1 with its built-in Kotlin (2.2.10), which needs
Gradle 9.4.1 (the wrapper's); Compose 1.9.3 without Material, since the
look is Open Timegrapher's and not Material's; compile and target SDK 36,
minimum SDK 26 (Android 8.0), where float audio capture and `java.time` are
there.

### 22. Readings drawn over the strip

Draw Over the Strip follows the desktop's strip overlays: Rate, Amplitude
and Beat Error as lines over the beats, each with an axis in its own
colour, Amplitude on to begin with (all three off since 29). Which
readings, their least spans, the
room around them and where a line breaks are the desktop's
(`bridge/src/overlay.rs`); the round scale that holds still and its numbers
are core's `chart_scale`.

With it, the trend is kept as the desktop keeps its own: the reading at
each whole second the figures have reached (`reading_at`), where it had
been the newest reading at whatever second it trailed the sound by. The
Charts and the cards' sparklines draw the same points.

### 23. The Tick Tock Profile's switches

Linear or dB, Edges, Sounds and One Clock, as the desktop's pane, with its
defaults. The level is scaled in the bridge (dB below the loudest point of
either side, floored at -50 dB), with its marks at core's round steps, so
Kotlin draws what it is given. The names Unlock Sound, Impulse Sound and
Drop Sound are the desktop's; their times are core's `sound1_ms` to
`sound3_ms`. Not built: Tick beside Tock instead of above it.

### 24. The Scope's spans

The desktop's seven spans and four beat counts. The windows round the
drop and the grid's step are its `Zoom`, kept in the bridge. Each row is
scaled there to its own loudest sample, and a long span is sent as the
lowest and highest of each run of samples, so the longest trace costs no
more to draw than the shortest and loses no peak.

### 25. The 24 Hours After half

A finished Positions Test on a kept take leaves `positions-test.json`
beside it, in the desktop app's format, so either program can read the
other's. A test run as 24 Hours After is set against one of the full-wind
tests kept from 12 to 36 hours before (the desktop's window), picked under
Compare With. The side-by-side figures, Im and Ie are core's
`session::comparison`.

The desktop ties a full-wind test to a watch in its library. This app has
no library: every kept full-wind test in the window is offered, named by
when it began and its watch, and it is for the person to pick the one of
the watch on the stand. The results are the listening's (`listened: true`
in the file), as in 15.

### 26. What was left for another night

Masks and the Position Brush on the strip, and looking back along it. They
change which beats every reading takes, across the cards, the charts, the
tables and a kept take, so they want a night of their own with their own
checks rather than the last hour of this one.

### 27. Keep the Paper Still

Asked for by the owner on 2026-12-04, for a tablet whose main work is on
the bench, regulating: "in settings can we have an option to keep the
paper still?" With it on, the trace is drawn across a paper that does not
move and, at its far edge, starts again from the first one over the trace
before it, as a bench timegrapher's screen does.

The desktop app has the same thing, Still Paper (its `strip/sweep.rs`),
off to begin with there as here. This entry first said the option was this
app's own: that was wrong, and `sweep.rs` had not been read when
`PaperTime` was written. The two place a time alike: the pen at the take's
time modulo Length, the lap before ahead of it, 4% of the paper kept clear
between. This app draws the lap before fainter, which the desktop's code,
as far as it has been read since, does not; and it does not keep the
desktop's least gap of 8 points. Nothing has been changed to match it yet.

Only the placing changes. Both papers show the same last Length seconds of
core's beats, with the same leads, positions, breaks and overlays; nothing
is read differently. The axis writes at each place the time of what is
drawn there. The placing is `PaperTime`
(`app/src/main/java/.../ui/bench/PaperTime.kt`), with its own unit tests.

### 28. The plain bench

Decided by the owner on 2026-12-04. The tablet's main work is on a
workbench, regulating a watch, as a Weishi 1900 or 6000 III is used; the
analysis panes are more than that needs, though welcome ("the additional
is ok"). Asked whether the app should start with a plain bench, the three
readings large and the strip, with the analysis panes tucked away, the
owner said yes.

So the app starts with the plain bench (Settings > Display > Plain Bench,
on). It shows Listen, Calibre and Rate, Amplitude and Beat Error in one
row, the readings enlarged, over the Paper Strip the full width of the
screen with only Centre in its row. It has no Position card. A first
arrangement had the three settings cards down one side; seeing it, the
owner asked for the position picker to go, the strip to be full width and
the cards along the top a little smaller. The position a take starts in is
still in Settings > Watch. All Panes in the top row gives the bench as the
desktop app lays it out, with every pane. Nothing was removed.

It is this app's own layout, by the owner's choice, where the rule
elsewhere is to look as the desktop app does: the cards, colours, words
and the strip are the same, only arranged and enlarged. The readings are
the same cards drawn larger (`Enlarged`), so no figure is written twice;
what opens from them, such as a card's help, stays at the bench's own
size. The plain bench has no strip toolbar, so what is drawn over the
strip is now in Settings > Paper Strip too, with the rest of the strip's
settings.

Not tried: the plain bench at Text Size Large and Larger, or on a tablet
narrower than the emulator's.

### 29. No trend lines unless asked for

The owner, on seeing the plain bench (2026-12-04): "i dont think we need
trend lines in the paper or beneath the readings." So the Rate Line, the
readings drawn over the strip, and the small line under each reading are
all off to begin with.

Each is still a switch. Settings > Paper Strip has Rate Line and Draw Over
the Strip; Settings > Display has Trend Under Each Reading; the strip's
toolbar under All Panes keeps its own. The desktop app starts with the
amplitude drawn over the strip, the rate line and the small lines on; this
app, by the owner's choice, starts without them. A tablet that already had
the app keeps what it had set.

### 30. A setting changed never holds the take up

On the owner's tablet (2026-12-04) a take had been listening for 4 h 23 min
when Average Over was changed. The screen stopped moving. Stop, pressed
within three minutes, took 8 min 42 s to finish; then the take was saved
whole and the app carried on.

Nothing had locked up. A change to what the readings rest on (Average Over,
the beat rate, the lift angle, the calibre, the input's clock) had the
bridge read the trend again at every second of the take, 15,788 of them,
while holding the session's lock. The listening thread, the screen's
snapshots and Stop all take that lock, so all three waited for it. A
microphone's queue holds two minutes; sound arriving after that is lost.
The cost grew with the take: on the emulator 0.27 s at 10 minutes and
1.4 s at 40, and that tablet is about thirty times slower (its listening
thread used 26 s of processor for each minute heard, the emulator's
0.8 s), so even a ten-minute take froze for seconds there.

The desktop app met the same thing (its `refresh_trend_shown`: "a long
take's 4,000 readings held the window and the listening") and reads its
charts' run again in the background, on a copy of the engine, keeping the
run on show until the new one comes and the readings heard since after it.
The bridge now does the same:

- `Session::trend_job` copies the engine under the lock (5 ms at 40
  minutes on the emulator); `TrendJob` reads outside it, the last minute
  first, since the sparklines and the lines over the strip draw that;
  `put_recent` and `put_trend` put each part in place under the lock.
- A thread of its own (`tg-trend`, started by `Shared::change`) does the
  reading. A newer change makes a read in hand stale: it stops, nothing of
  it is put, and the trend is read again on the newest footing. A session
  let go stops it too.
- It reads only the seconds the trend keeps: core's `keep_trend_point`
  leaves at most 599 over a take, a step apart, so a read is at most those
  and the last minute (0.2 to 0.3 s on the emulator at any length) where
  it was every second heard.
- The cards are read again at once, under the lock: one reading.

The change itself now holds the lock for under a millisecond on the
emulator, at any length, with the beat rate on Auto. *(The review of
2026-12-05: with a beat rate set it grows with the take, 1.0 ms at ten
minutes to 5.4 ms at four hours on a desktop, 20 to 25 times that on the
tablet, as each reading does (48); and a new lift angle refits every beat
under the lock.)*

Two things read differently from before. While listening, a trend read
again stops at the last second the figures had reached, where it used to
read on to the last second heard and keep readings made too early. And a
step whose first second gave no reading has no point in a trend read
again, where listening keeps the next second in it that does read.

Still under the lock, and growing with the take: the table of a take's own
positions, read once a second while the Positions pane shows. Not looked
into: why listening costs that tablet most of a processor core.

### 31. What goes with a copy, and what was taken, is said

Before the app goes to anyone else (2026-12-04), the review session read
the repository against GPL-3.0-or-later and the licences of what it is
built with, and asked for six things. What was decided in doing them:

- **The libraries' notices are written from the build.** `cargo metadata`
  names the crates and Gradle the Android libraries, so the list cannot
  name a library that is not in the app or miss one that is
  (`app/third-party.gradle.kts`). It takes each crate's own licence files,
  which carry its copyright lines, rather than one text per licence. A text
  is given once for everything that carries the same words. The crates the
  compiler only runs are listed, marked, though they are in no copy: it
  costs nothing to name them. Every build checks the list against
  `Cargo.lock` and the Gradle dependencies by their SHA-256, written at
  the list's head.
- **Not in the list:** the Rust standard library's own long notice (a line
  says where it is), and whatever the NDK's toolchain links in besides (its
  unwinder and compiler runtime). Those were not gone through.
- **About shows the texts**, so a copy tells its user how to read the
  licence it comes under, and the commit it was built from, so its source
  can be found.
- **What was taken from the desktop app was more than these pages said.**
  Entries 1 and 3 said nothing of it was copied. Comparing the two trees
  line by line found about a third of `bridge/src/positions.rs` and two
  fifths of `bridge/src/overlay.rs` to be its lines, a twelfth of
  `bridge/src/session.rs`, and a fifth of the help texts word for word.
  That is what its licence allows a GPL work to do; what it asks is that
  it be said, with a date. NOTICE.md now lists it, and each file says it at
  its head. The list was made afterwards by comparison, not from a record
  kept while writing, and may miss a line.
- **Each of the app's own source files names its licence** in its first
  line (`SPDX-License-Identifier`).

### 32. The owner's name, the application ID and the source's address

Chosen by the owner on 2026-12-04, in the review session, and passed on
from there:

- the app's own code is Copyright (C) 2026 Sitrell Tech LLC (NOTICE.md and
  Settings > About say so; the credit for the core and for what was taken
  from Open Timegrapher stays Peter Hudson's and its contributors');
- the application ID and the Kotlin package are
  `com.sitrelltech.tablettimegrapher`, in place of the placeholder of 5.
  The JNI functions' names in `bridge/src/jni_api.rs` carry the package, so
  they moved with it;
- the source is published at <https://github.com/sitrelltech/tablet-timegrapher>,
  which About's Source row opens.

A copy installed under the old ID is a separate app to Android, with its
own takes. The README says so, and how to bring the takes out of it. A
take is a folder that names no ID, so one copied into the new app's takes
folder should open there; that has not been tried.

All three are build constants or one package name: `sourceUrl` and
`copyright` in `app/build.gradle.kts` (empty leaves About's row out), and
`applicationId` there.

### 33. The beat error from the drop, beside the one from the unlock

The owner, with a Seiko NH35A on a USB microphone (2026-12-04): "if the
beat error is 1.0 should the tik and ttok lines be further apart?" The
card read 1.01 ms, and the strip drew the Tick and the Tock dots in one
row.

Both were core's, timed from different sounds of the beat. The card's
figure is from the unlock, the first sound: 1.01 ms. The strip places each
dot at the beat as a whole, nearer the drop, and there the two sides were
0.015 ms apart. `timegrapher profile` on the take's own sound showed why.
The impulse and the drop came at the same moment in the tick and in the
tock, within 0.1 ms; the unlock came 1.05 ms earlier in the tick (10.87 ms
before the beat, against 9.83 ms), the same at five places over 37
minutes. Each side's unlock rose cleanly out of the noise floor, so
neither was misread. The same difference is why the Tick read 273° and the
Tock 301°.

The desktop app says which figure is which: its help calls the drop's "the
gap between the two lines of dots on the strip", and its Beat Error figure
gives it on hover as "a second opinion". This app's help had been reworded
to say the strip's gap was the card's figure, which is wrong, and its card
gave no second figure. Now:

- under "From the Unlock" the card writes "From the Drop" and that figure,
  wherever the big figure is the unlock's;
- pressing the figure says the desktop app's words (the unlock's is the
  one to quote, the drop's a second opinion) and core's BE Angle;
- the help says the strip's gap is the smaller figure.

Which of the two a bench timegrapher shows, and what the strip does about
it, is in 34.

### 34. The strip drawn as a bench timegrapher draws it

The owner put the same watch on a Weishi 1900 (2026-12-04) and sent two
photographs and a film of it: "we should try and get the draw that
smooth."

**What the Weishi showed.** Beat error 1.1 ms, with two lines a little
apart: it times the first sound, as the card's figure does (1.01 ms), and
draws its two lines that far apart. So the app's strip, with its rows
together at the drop's 0.015 ms, was the one that disagreed with the bench.

**Why its trace is smooth,** measured on the film:

- it draws one pixel for each beat, so a sweep of its screen takes 80 s at
  21,600 bph and the dots join into a line;
- its screen is about 30 ms tall, some 0.2 ms to a pixel, so a beat's
  scatter of a tenth of a millisecond does not show;
- it draws each beat as it hears it.

This app's strip at 30 s and ±10 ms on a tablet shows each beat about seven
times as far along and five times as far across, so it shows the scatter;
and core hands beats over half a second at a time, so the trace moved in
steps of half a second.

**What was changed,** all in how beats are placed, none in what is
measured:

- **Draw Beat by Beat** (Settings > Paper Strip, on): while listening the
  strip is drawn up to a moment that runs on at the sound's own speed,
  0.9 s behind what has been heard (`Pen`), and a beat is drawn when that
  moment reaches it. On the emulator the paper then moved in every frame
  of a recording of the screen, 5 px at a time, where it had moved once in
  half a second or more. The cards are not delayed. *(The review of
  2026-12-05: on a moving paper the oldest second or so then has no beats,
  as the bridge sends the strip's span back from what was heard and the pen
  draws a second behind it. Left as it is: nothing is read from there.)*
- **Finer dots where beats are close** along the paper, down to under a
  third of the size, so a strip of a minute or more reads as two thin lines.
- **Rows the Beat Error Apart** (Settings > Paper Strip, on): the Tick's
  row and the Tock's are set where each side's unlock came. Core times a
  beat at its drop and has no time for each beat's unlock; it does read
  both beat errors, and what the unlock's is more than the drop's is how
  much earlier one side's unlock comes before its beat than the other's.
  Half of that each way moves the rows from the drop's beat error apart to
  the unlock's (`Rows::AtTheUnlock` in `bridge/src/session.rs`). The size
  is taken from the trend's reading nearest each beat. The side is taken
  from the reading on the cards, and turned round when core names the
  sides the other way: readings kept from before core renamed them carry
  the old signs, which first set a few seconds of beats the wrong way.
  On the owner's recording the rows then stood 0.99 ms apart, the card
  reading 1.01; at the beat, 0.016 ms.

Off, both leave the strip as the desktop app draws it. On is the default
because the bench this app is for is the Weishi's.

**What this is not.** The rows' gap is the unlock's beat error, but each
dot is still core's beat, moved by an average for its side: a dot's own
scatter is the drop's, which is smaller than a first sound's would be. And
the gap follows a change of beat error as the card does, over the ten
seconds or more the unlock is read over, not at once as the Weishi's does.

**The Weishi's own scale** is close to Length 1 min and Width ±20 ms, both
already offered. Not tried on the Fire tablet yet: whether drawing thirty
times a second costs it too much, on top of the analysis.

*Changed the same day, once it was tried on the tablet: how the rows'
size and side are taken, and how often the strip is drawn, are in 35.*

### 35. A strip to adjust a watch by, on a slow tablet

The owner, with the watch on the tablet's microphone (2026-12-04), said
the strip still did not look as smooth as the Weishi's and that the beat
error could not be adjusted by its lines; asked whether listening was
taking a whole processor core and for the code to be made cheaper; and
asked for the plain bench's strip to lose the position's name and its
green: "just the trend lines if you will. the bar i think makes it feel
slower". Of the line drawn where the newest beat is: "its not needed".

**A line through each row** (Settings > Paper Strip, on). A beat's own dot
scatters by a few tenths of a millisecond, and at ±10 ms on a tablet a
tenth is two pixels, so two rows a millisecond apart read as one band. Each
row now has a line through the middle of its side's beats, two seconds
either side of each (the mean of their middle half, so one beat far off
does not pull it and the line does not go in steps as a median's would),
with the dots faint behind it (`StripRows`). Nothing measured comes from
the line.

**The rows wandered, and it was not the watch.** With that build on the
tablet the two lines drew apart and together within seconds, from nothing
to 2 ms, and at times crossed. The sound of that take was copied off the
tablet and read again with the released command line (`analyze --trend`,
503 s, averaged over 4 s): the drop's beat error stayed between -0.42 and
+0.20 ms, within a quarter of a millisecond of nothing in 99 readings of
100, while the unlock's ran from -0.7 to 16.7 ms around a middle of 1.1,
which is what the Weishi read. On this take's signal (8 to 13 times the
noise, where the earlier recording had 24) core finds the Tock's unlock in
a different place for seconds at a time; the Tock's amplitude jumps with it
(116° to 322°, the Tick's 244° to 308°). The rows were set by each reading,
so they went where the readings went.

How far one side's unlock leads the other's belongs to the escapement, and
moving the stud does not change it. So the rows are now set by the middle
of the readings of the four minutes before each beat (`steady_aheads`), and
which side leads by what most of the last minute's readings said, each
counting by how far apart it had the unlocks (`Session::note_sides`), not
by the newest alone. On that take's own readings the four-minute middle
stays between 1.07 and 1.41 ms (single readings: -0.7 to 16.7), and the
side, which 65 of 488 readings had the other way, never turns. The rows
then move only as the beats themselves do, which is what adjusting needs:
a move of the stud shows at once in where the beats fall, though the card's
figure takes its averaging time to follow.

What this costs: the gap is the unlock's beat error only so far as the
middle of core's readings is right. Readings that are wrong the same way
for most of four minutes would set the rows wrong, slowly. And the middle
is taken of sizes, so for a watch whose two beat errors differ by less than
the readings scatter, the rows stand a little further apart than they
should (by about the scatter).

**The plain bench's paper is bare.** No position track along the top and no
wash behind the beats (`PaperStrip(track = false)`): the plain bench has no
Position card either, and a bar that grows along the top with the trace
makes the trace look the slower. A change of position is a thin line across
the paper. With all panes shown the strip keeps its track, as the desktop
app's has it. On a still paper the line that marked where the newest beat
is drawn is gone everywhere: the gap kept clear ahead of the trace says it.

**What listening cost the Fire tablet, and what was done.** Measured with
`/proc/<pid>/task/*/stat` over 30 s and `dumpsys gfxinfo framestats`, plain
bench, paper kept still, 30 s of beats, the USB microphone:

| | before | after |
|---|---|---|
| All threads, of one core | 122% | 64% |
| Frames a second | 28 | 8.5 |
| Main thread (before: with the smaller threads) | about 50% | 16% |
| RenderThread | 30% | 9% |
| Analysis (`tg-session`) | 27% | 23% |
| Handing the snapshot over (`DefaultDispatcher`) | 7% | 8% |

- **Every drawing was done twice.** On Android 9 alone Compose is refused
  `android.view.RenderNode` (the log at start: "Accessing hidden method
  ... (dark greylist, linking)") and keeps each layer in a view of its own.
  Recording a layer that way hides and shows its view
  (`GraphicsViewLayer.record`), which marks the window changed again, so
  each move of the pen made two frames 16.7 ms apart, the second drawing
  nothing new. `Android9Layers` asks the runtime, on Android 9 only and
  before the first screen is composed, to let this app's own process use
  `RenderNode` and `DisplayListCanvas`, and nothing else that is hidden.
  Compose then keeps its layers as on every other Android (the view tree
  loses its `ViewLayerContainer`), and the doubled frames are gone. It is
  reflection on a hidden runtime method: it changes no setting of the
  tablet, and where it is refused the app is as it was. It is the one
  thing here that is not plain public API, and is in a file and a commit of
  its own so it can be taken out.
- **One drawing for each beat** on a still paper, where nothing else on the
  paper changes: the pen sleeps until it is at the next beat. It had been
  woken for every frame of the screen, sixty times a second, to draw twelve
  times. A moving paper is still drawn twelve times a second, since each
  drawing moves the whole trace, and about fourteen with the snapshots.
- **Two sheets.** The grid and its words are one layer and the trace
  another, so a beat added costs the drawing of the trace alone, on a
  still paper with no track, where the grid's sheet goes by the pen's whole
  seconds. *(The review of 2026-12-05: on the moving paper, the default,
  and on any strip with its track, every step of the pen draws both sheets
  again, and every snapshot draws both in every set-up.)*
- **Lines as straight pieces with square ends**, all of one colour in one
  call, not a curved path made into a picture of itself for every beat; the
  dots of one colour in one call too.

What is left is mostly core's analysis, a quarter of a core, which this
app does not change. An accessibility service was switched on during these
measurements; with one on, Android and Compose also report every change of
the screen to it, which is part of the main thread's share.

Not done: leaving the trend out of the snapshot while no pane shows it,
which would take some of the 8%.

### 36. A USB microphone hears the USB connection

The status line's signal on the Fire tablet fell from 24 to 30 times the
noise in the early afternoon to 8 to 13 by 16:48 (2026-12-04), and with it
core's unlock reading went wrong for seconds at a time (35). The owner
asked why, and whether Android was treating the sound; they had also
changed the watch on the stand.

**What it was not.** Every take of the afternoon was copied off the tablet
and measured (the level of each beat's loudest millisecond and of the
quietest 30 ms between beats, above 1.5 kHz; the spectrum of the quiet):

- Not the seating, and not the watch. The ticks are as loud in every take,
  -20.0 to -20.6 dBFS. Every take reads alike by the released command line
  once the tones below are notched: 284° to 290° with its two sides 28° to
  30° apart, 1.03 to 1.12 ms from the unlock, under 0.2 ms from the drop.
  And for six minutes with no watch on the microphone at all (15:57 to
  16:03) the background stood where it stood with one.
- Not Android. The recording is from the USB device at its own 48 kHz,
  16-bit, one channel, through Voice Recognition, with no effect on it
  (`dumpsys media.audio_flinger`: "0 Effect Chains"), and the tablet's
  `audio_effects.xml` configures no pre-processing for any source.

**What it was.** The background between beats rose from -46 dBFS at 14:39
to -40 by 16:40, and all of the rise is in two narrow places: steady tones
at exact multiples of 1 kHz (8, 9 and 10 kHz; the 9 kHz one from -51 to
-41 dBFS), which is the rhythm of a USB connection's own frames, and a
band at 13.5 kHz that came and went (-52 to -37 dBFS). The rest of the
spectrum did not move. It is electrical, carried in by the USB sound
device, not sound in the room. While it rose the tablet's battery fell
from 92% to 31% (the microphone is in its one port, so it cannot charge)
and at 16:08 its screen dimmed itself a step; which of those, if either,
makes it louder was not tested. At its worst the unlock's sound, which
stands 11 dB over the quiet early in the afternoon, stood 4 to 5 dB over.

**What takes it out** is core's own notch (`EnvelopeConfig::notch_hz`, the
command line's `--notch`), which this app has had as Settings > Microphone
> Notch Out. With 8000, 9000, 10000 and 13500 Hz notched, the same takes
read again by the command line, each second's unlock beat error over 4 s:

| Take | Within 0.3 ms of its middle, as recorded | Notched |
|---|---|---|
| 14:39, early afternoon | 100% | 100% |
| 16:38 | 20% | 88% |
| 16:48 | 7% | 98% |
| 17:22 | 44% | 92% |

and the 16:48 take as a whole reads 1.12 ± 0.01 ms where it read
1.81 ± 0.20. On its first eight minutes 9000 Hz alone does nothing, and
9000, 10000 and 13400 already give 97%. The early afternoon's take is not
changed by them (1.01 ± 0.01 ms as recorded, 1.03 ± 0.01 notched). The
four were typed into the tablet's Notch Out that evening:
the status line's signal went from about 15 to 23.5 on the same watch, and
the analysis thread from 27% of a processor core to 31%.

What this leaves: the tones are this tablet's and this USB device's, found
by hand from recordings. Another device will have others, and nothing in
the app finds them yet. A take does not record which tones were notched
while it was listened to; opened again, it is read with whatever Notch Out
holds then. (37 builds both.)

### 37. The steady tones are found, and core takes them out

36 ended with tones found by hand and typed in. The owner asked for the
app to find them itself (2026-12-04, evening). It does now, and what it
finds it gives to core's own notch. This is the one place where something
outside core has thresholds of its own, so what it does and what holds it
to core is set down here.

**What the sound holds**, looked at again on the afternoon's takes and on
an 81 minute take recorded that evening with 36's four notches on:

- *Lines* at whole multiples of 1 kHz: 9 kHz all afternoon (10% to 60% of
  the power in the quiet between beats, -51 to -43 dBFS), 10 kHz and
  8 kHz beside it (1% to 10%). Core knows them: its `usbclock` says a USB
  microphone "hears its own bus", and the command line reads the sound
  card's clock from the same lines ("from 8 USB lines in the recording").
- *Humps* of noise a few hundred hertz wide, at 13.5 kHz (up to 23% of
  the quiet), 9.6 kHz and 18.2 kHz (up to 9% and 7%), that come and go
  together over minutes. In the 81 minute take they were not there for
  its first five minutes (13.5 kHz at -60 dBFS, the level around it),
  were there from ten minutes to twenty-five (-47 to -51), and were gone
  by forty. In the 16:48 take the 13.5 kHz one rose 10 dB in the take's
  first five seconds. What 36 called the background rising through the
  afternoon was mostly these coming; what brings them is still not known.
- Both stand at one level all through the quiet between two beats. The
  watch's own sound does not: its ring at 6.4 kHz falls 13 dB from one
  beat to the next.

**What matters**, by the released command line on the 16:48 take, counting
each whole second's unlock beat error over 4 s that lies within 0.3 ms of
1.12 ms (one middle for every row, so the first row is not 36's figure):

| Notched, Hz | Right |
|---|---|
| nothing | 26% |
| 9000 | 55% |
| 9000, 10000 | 74% |
| 9000, 13500 | 73% |
| 9000, 10000, 13500 | 98% |
| 8000, 9000, 10000, 13500 (36's four) | 96% |
| those and 9610 | 99% |

Three places carry it. One more notch on the third row, at each of ten
places from 2.5 to 22 kHz where there is no tone, left it between 97% and
99%. At 7 kHz, where there is a line too faint to matter, it fell to 91%,
for a reason not found (a notch at 6.38 kHz, on the watch's own ring, did
not). So a notch is not always free: a tone is taken out when it holds a
real share of the quiet, and otherwise left.

**What was built** (`bridge/src/tones.rs`):

- *A look* is 2.4 s of sound in three parts. In each, the spectrum of
  frames of about 21 ms; the quiet in each bin is the level that runs of three
  frames fall under a fifth of the time, so the ticks and what rings on
  after them are not in it; the look's quiet is the least of its three
  parts', so a passing sound is not in it either. Notches are then picked
  one at a time: the frequency whose notch (core's own, Q 30, run both
  ways, reckoned from its formula) takes the most of what stands over the
  level around it. One is kept while it takes at least 3% of the quiet's
  power and stands no more than 35 dB under the ticks; six at the most.
- *Core takes its notches when a take starts*, and its `LiveAnalyzer` has
  no way to change them after. So a take's first 2.4 s are held back from
  core while the first look is taken, core is then started with what was
  found, and the held sound is given to it. Core's first reading waits for
  3 s of sound in any case, so this costs a take nothing. The take's
  length runs on meanwhile.
- *A tone that comes up later* cannot be taken out of that take. A look
  is taken every ten seconds; a tone three looks running find is seen. It
  is remembered for the microphone it came in on (a file beside the
  settings, by the microphone Android routed to), the status line says it
  came up and to Listen again, and that microphone's later takes are read
  without it from their first sample, whether or not it is there yet. A
  tone not seen for 30 days is forgotten; Settings > Microphone lists what
  is remembered, and forgets it when asked.
- *A take notes its notches* in its `session.json`, as one of core's notes
  (`notch 9000,10000,13510`: what the command line's `--notch` takes).
  Opened again, it is read without those, whatever is typed or remembered
  by then. A take with no such note is read as before.
- The typed Notch Out stays, and is always used. Find Steady Tones, on to
  begin with, is beside it.

**What holds it to core.** The module picks frequencies; core does the
filtering and every reading.

- A take whose tones were found reads as the same take with those tones
  typed: the same reading and the same beats, to the last digit
  (`a_take_whose_tones_are_found_reads_as_one_with_them_typed`).
- Core's synthetic watch at four beat rates has nothing found in it, and
  reads as it does with nothing looked for, to the last digit.
- The notch reckoned with is core's: a tone through core's own filter
  comes out as the formula says, within 1%.
- Five one-minute excerpts of the tablet's takes, replayed through the
  bridge with their tones looked for, against the released command line
  reading the same file with the same tones given to `--notch`
  (`scripts/tones-crosscheck.sh`; the recordings are not in the
  repository):

| Excerpt | Found, Hz | Command line with `--notch` | The app |
|---|---|---|---|
| 14:39, its start | 9010 | +6.059 s/d, 285.31°, 1.035 ms | +6.059, 285.29°, 1.035 |
| 16:48, its start | 9000, 10000, 8000 | +2.830, 286.01°, 1.111 | +2.830, 286.28°, 1.111 |
| 16:48, ten minutes in | 9020, 9960, 13510, 9610 | +0.673, 278.29°, 1.092 | +0.673, 278.29°, 1.092 |
| 17:54, fifteen minutes in | 9020, 9620, 13510, 10010 | +2.721, 282.43°, 1.048 | +2.721, 281.59°, 1.051 |
| a take with a quiet background | none | -32.919, 304.11°, 0.124 | -32.919, 304.22°, 0.124 |

**What it would have done that afternoon**, worked out before it was
built: a prototype of the look (in Python, not kept here; the bridge finds
the same tones on the excerpts above) run over the takes in the order they
were made, remembering as it went, and each take then read whole by the
command line with what it would have been given.

| Take | As recorded | Would have notched, Hz | Right | With 36's four |
|---|---|---|---|---|
| 14:39 | 100% | 9000 | 100% | 100% |
| 15:39 | 100% | 9030, 13530 | 97% | 97% |
| 16:38 | 26% | 9010, 9990, 13530, 18200 | 79% | 87% |
| 16:48 | 26% | 9000, 10000, 8000, 13530, 18200 | 94% | 96% |
| 17:22 | 45% | 9000, 10000, 8000, 2270, 13510, 9600 | 98% | 91% |
| 17:54, its first hour | 68% | 9000, 8000, 10000, 2270, 13510, 9600 | 97% | 93% |

About what the hand-picked four did, with nothing typed. The first take
with a hump in it is the weak one, as it must be: 16:38 began before
9.6 kHz had been seen.

**What it costs.** A look takes under a millisecond on the emulator's
computer, which by the Fire's thirty times slower would be some 25 ms
every ten seconds there; that has not been measured on it (38 does). Each notch is
another of core's filters over every reading's sound: about 1% of a
processor core each on the Fire (36).

**Not done, and why:**

- *A filter of the bridge's own ahead of core*, which could take a tone
  out the moment it comes up. The sound core read would then be the
  bridge's work, with nothing of core's or the command line's to hold a
  reading to. Core's notch, fixed for the take, was kept.
- *Starting core again part way through a take* with more notches. It
  would lose the take's beats and everything read of them.
- *Asking upstream* for a way to change the notches of a `LiveAnalyzer`
  that is listening, which would settle it. Nothing is posted there
  without the owner's say.

**What this leaves:**

- It has not listened on the Fire itself yet: the tablet's battery was at
  2% when this was finished, with the microphone in its one port. On the
  emulator the app played the 16:48 excerpt, found its four tones and
  read 1.10 ms. (38: it has now.)
- The two thresholds come from one tablet, one microphone and one watch.
- The notches move the unlock's beat error itself by a few hundredths of
  a millisecond: the 17:54 take's first hour reads 1.04 to 1.16 ms with
  different sets of them. Which is nearest the watch is not known.
- A steady component near 2.27 kHz, at times a quarter of the quiet, is
  found and notched like the rest. What it is has not been found out.
- Core's `usbclock` could put the rates on the sound card's corrected
  clock from the same USB lines, as the command line does. The app does
  not use it.

## 2026-12-05

### 38. The tone finder listened on the Fire, and its notice was given room

37 was finished with the tablet's battery flat. The next day the owner
charged it and put the microphone back, and 37's build went on over the
tablet's copy. 36's four typed tones had come through the update; they
were cleared, so that the finder stood alone.

**What it did there**, on the same Seiko NH35A, dial up, through the same
USB microphone. Each row's readings are the take's last, over 20 s:

| Take | Length | Notched, Hz | From | Rate | Amplitude | Beat error (unlock) |
|---|---|---|---|---|---|---|
| A, 12:52 | 7 min 23 s | 9010, 9990 | its first 2.4 s | +1.9 s/d | 280.0° | 1.17 ms |
| B, 13:00 | 2 min 36 s | 9010, 2280, 10000 | what A left remembered | +2.1 | 279.6° | 1.13 |
| C, 13:04 | 2 min 4 s | 9010, 2280, 10000 | typed, Find Steady Tones off | +2.1 | 278.9° | 1.21 |
| D, 13:08 | 21 min 7 s | 9010, 10000 | its first 2.4 s, after Forget | +1.5 | 276.5° | 1.21 |

- A's status line read "Notched out 9.01 and 9.99 kHz" five seconds in,
  with the Tick Tock Profile already drawn, and the cards had their
  figures by fourteen seconds.
- A tone near 2.28 kHz (37's 2.27) was not in A's first look and was seen
  at 0:32. Signal's Came Up row and the status line said so, and it was
  remembered for the microphone as Android names it ("USB-Audio - USB
  Audio Device (USB Headset)"). B began with it notched. In D it did not
  come back in 21 minutes: it comes and goes.
- Forget, under Settings > Microphone, cleared what was remembered, and D
  found the two lines again by itself.
- No sound was lost in any of the four, and each take's `session.json`
  has its `notch …` note.

**What that does not show.** 37's humps (9.6, 13.5 and 18.2 kHz) were not
there that afternoon. The released command line reads take A's recording
the same whatever is notched: +1.360 s/d, 277.8° and 1.192 ms with
nothing, +1.358, 277.4° and 1.195 with A's two, +1.359, 277.9° and 1.177
with B's three, +1.357, 277.7° and 1.228 with 36's four. So this is the
finder working on the tablet and doing no harm. That it puts a spoiled
reading right still rests on 37's recordings.

**What it costs there.** Core's thread took 29.0% of one processor core
with the finder on (B) and 29.4% with it off and the same three tones
typed (C), over a minute each: nothing that can be measured. (27.9% in A,
with two notches. The whole app took 104% to 105% of a core in each, on
the full bench with the Tick Tock Profile open.)

**The notice was cut short, and is not now.** On the Fire the status line
read "Notched out 9.01 and 9.99 kHz · A steady tone came up …" with a
third of the line empty to its right: what is listened to, the tones and
the gap before the chip each had a third of what was left, whether they
used it or not. The words lost were the ones that say what to do. Now
what is listened to and the tones share all of it, and the tones are
measured first. At the Fire's 1280 dp both do not fit while a tone has
come up, and it is "Listening to Microphone at …" that is cut short; with
only "Notched out …" both are whole, where before the first was cut.
`StatusBarTest` holds this on the emulator, and fails on the layout as it
was. The words themselves are unchanged.

**Seen on the way: the microphone joining and leaving.** A take was
already running on the tablet that morning, started at 11:19 while things
were being set up. For its first 75 minutes it holds a break every 2.6 s,
1,702 of them, each about 1.2 s of sound lost after 1.4 s heard. Android's
own event log, for the last twenty seconds of that, shows the sound's
route going to the USB device for 1.9 s and back to the tablet's own for
0.7 s, over and over. It ended when the plug was pulled and put back at
12:35; the nine minutes after, and the four takes above, have no break.
A watch was ticking in those pieces of sound, some 13 dB fainter than
after the plug was put back. What the cards read meanwhile was not kept.
The app did what it is built to do with each gap (left it out as a break,
kept the take). Nothing on the bench says plainly that the microphone
keeps dropping out.

**What this leaves:**

- Nothing tells the bench that sound keeps being lost. A line for it,
  from the breaks core already finds, is not built. (39 builds it.)
- What brought the loop on is not known. It was regular, which a loose
  plug would not be, and it has been seen once.
- The tones are remembered for the microphone a take started on. If
  Android moves a take to another microphone part way, what is seen after
  that is still remembered for the first.
- The finder has still to meet 37's humps on the tablet itself.

### 39. A microphone that keeps cutting out is said to, on the status line

38 found a take in which the microphone had joined and left every 2.6 s
for 75 minutes with nothing on the bench to say so. The owner asked for
the app to say it plainly (2026-12-05).

**What counts.** What a break is stays core's: its gap rule finds each
stretch with no sound (`Live::Break`), and the bridge already leaves it
out of the take and lists it under Signal. Only when to say that they
keep coming is settled here: three such breaks within the last 30 s of
the take's own clock. One is a knock on a cable, and a take is no worse
for hearing no more of it; three in half a minute is a plug that does
not hold. 38's loop is eleven in half a minute, and would be said from
its third stop, within the take's first ten seconds. Sound lost because
the tablet fell behind (`Live::Dropped`, a glitch) is not counted:
unplugging nothing mends that, and none has been seen on the Fire.

**What is said.** "The microphone keeps cutting out, 11 times in the last
30 s: unplug it and plug it in again", which is what put 38's right. Of
an input with no plug to pull (the tablet's own microphone, Bluetooth) it
is "The sound keeps cutting out, 11 times in the last 30 s". Whether an
input plugs in comes from Android's name for its kind, with the name the
tones are remembered under.

**Where.** On the status line, straight after the take's state and before
its other facts, so that it is whole at the Fire's width when the rest is
cut short; and at the head of Signal's Breaks. It stands under the
warning's triangle, in the text colour: listening carries on, so it is
not a failure, and the Bad colour stays a failure's. The desktop app has
no such line (it says each break as it comes, and ends a take when no
sound arrives at all), so the words and the place are this app's own.

**When it goes.** Once fewer than three breaks lie within the last 30 s,
which is half a minute after the plug holds; and a stopped take does not
say it. The breaks themselves stay listed.

**What holds it.** The bridge's tests stop a synthetic watch's sound as
38's was stopped (1.2 s after every 1.4 s): one stop and two are not
said, three are, with the words above; the line goes when the sound has
held; it is said with the take's tones looked for from its first second,
where no look can finish; and a microphone's blocks pushed in real time
through the app's own boundary, with three stops, say it too.
`StatusBarTest` holds the line whole at 1280 dp.

**What this leaves:**

- It has not met a plug that does not hold: 38's loop has been seen once,
  and cannot be brought on.
- The line is about the microphone a take started on. Android moving a
  take to another microphone part way is still not followed (38).
- When no sound arrives at all there is no break to count until it comes
  back. The desktop app ends such a take ("No sound is arriving from this
  input"); this app does not.

### 40. The plain bench's strip has no scale beside it

Reading the plain bench with a watch on the microphone, the owner asked
whether the column at the strip's left showed the rate or the beat error
(2026-12-05). It showed neither: it was the scale the beats are placed
on, Early at the top, Late at the bottom, and the milliseconds of the
marks between. The rate is the rows' slope and the beat error the gap
between them, and both figures are on the cards above. The owner judged
the scale not relevant there, and it is gone from the plain bench.

- The marks stay as lines (the centre, and half way to each edge), and
  the paper has the room the scale took. Time is still written along the
  paper.
- With all panes shown the strip keeps its scale, as the desktop app's
  strip has it: Width there is set in its milliseconds, and the readings
  drawn over the strip have scales of their own beside it.
- 35 made the plain bench's paper bare of everything but its grid and the
  beats; this takes the words off the grid. Which way is early is now in
  the strip's help only: a watch that gains climbs.

The README's picture of the plain bench is taken again with this, from
the emulator with the demo watch: the one before still had the position
band and the wash that 35 took off.

### 41. A take of more than an hour opens again whole

The owner left a take listening on the Fire for over an hour and a half
(2026-12-05). Core's recorder keeps a take an hour to a file,
`audio-001.flac`, `audio-002.flac` and on, and lists them in order as the
`segments` of its `session.json`. The Takes pane found every hour, but
Open (14) replayed only the first: the take stopped after an hour, and a
change of position in a later hour was never made. The readings kept at
Stop were not touched; they are the take's as it was heard.

Open now replays every hour, one after the other, as one sound, with
core's `capture::replay_files`, core's replay of a take kept in parts:
nothing between the hours, nothing in the analysis begun again where one
ends, the take's clock running on, and Open's speed kept to the end. The
files and their order are core's too: `recording_order::recordings_in`
with the take's `segments`, as core's recorder reads its own folder. That
is the hours listed, in order, an hour kept as FLAC read as its FLAC even
where the list still names its WAV, then any sound file not listed. The
bridge had read the list itself, and would have skipped such an hour.

Nothing else read only the first hour. The Positions pane's table of an
opened take is read from what the replay brings, so it has the later
hours now; the Takes pane's length is the recorder's `duration_s`, which
counts every hour; and the app looks at the list of sound files only to
see that there is one.

A bridge test keeps 50 s of the synthetic watch, turned crown up at 30 s,
then keeps the same samples in one file and in two (20 s as FLAC, 30 s
left a WAV), and opens both at 50 times their speed. The two files give
the whole 50 s and its beats, no break where the first ends, the turn at
30 s, and the same strip, readings at the end and table of positions as
the one file, to the last digit. Before this they gave 20 s.

The owner's own take has not been opened with this yet. This build has
been on the tablet since 2026-12-05 at 16:39.

### 42. The end of a played file or an opened take is noticed

The review of 2026-12-05 found that a played file or an opened take that
reached its end left the bench on Listening until Stop was pressed. The app
asks the bridge for a snapshot only when its count of passes moves, and
`Session::feed` noted the end, or a failed input, without moving it: the
snapshot that says the sound ended was never fetched. The end now counts a
pass, and so does a failed input. Test:
`synthetic::the_end_of_the_sound_moves_the_pass_count`, with files of 10.3,
10.5, 20.27 and 30 s and a failed input. Before the change the 10.3 s file
had 21 passes before its end and 21 after.

### 43. A strip or a pane drawn smaller than its words no longer falls over

The strip kept each time label inside its paper with `coerceIn`, which
throws when the paper is smaller than the label: the app fell over while
drawing, and, the settings being kept, at every start after, until its
data (and with it the takes) was cleared. Direction Down on All Panes with
the Profile pane and the Draw Over switches did it; so would a smaller
tablet or larger text. The Charts' scales and the sound panes' labels had
the same clamp in six places. Each now uses `keptIn`, which gives the near
end where there is no room. The strip leaves out a time label larger than
its paper, and draws nothing on a paper of no size. Test: `PaperStripTest`.
On the code before, three of its cases threw ("maximum 19.0 is less than
minimum 44.0" for Down at 30 dp high).

### 44. Notch Out keeps only tones that can be notched

"Infinity" or "1e999" typed into Notch Out read as a number, and the
settings could not then be written (no such values in their JSON): the app
fell over as the field was typed in. Notch Out now keeps only finite
numbers above nothing (`typedNotches`). A tone typed at or near half the
sample rate left core's filter unstable and the take with no readings: a
typed tone above half the rate less 700 Hz is no longer notched, the bound
the tones remembered were kept under already (38). Tests: `TypedNotchesTest`;
`tones::a_tone_typed_near_half_the_rate_is_not_notched`, which before kept
23,500, 24,000 and 30,000 Hz at 48 kHz.

### 45. A take the app could not stop is kept

A take is written into a scratch folder while it is heard, and moved into
Takes at Stop when it is kept. A take the app could not stop (the app
closed or killed while it listened, Back pressed on the bench, or the
tablet run flat, which it does at about 18% an hour with the microphone in
its only port) stayed in the scratch folder, was not listed, and was
deleted at the next Listen, though Keep Each Take was on. The keeping ran
in a collector of the screen's, which Back ended before the take was
finished, and the old engine went on polling for the life of the app. Six
of the review's eight reports found it.

Now:

- Whether a take is to be kept is written beside its folder, where core
  writes its lock (`<take>.keep`): as soon as the folder is made, at Listen
  with Keep Each Take on, and when Save is pressed. A mark speaks for its
  own take only.
- At the app's start and at each Listen, a take left there with that mark
  and holding sound is brought up to its sound by core and moved into
  Takes: `recorder::mend_stopped` sets its `session.json`'s length and
  list of hours from the sound on disk, as the desktop app does for a
  folder its program left, and its lock and clock log go as at Stop. The
  status line says a take was kept. A take not to be kept goes at Listen,
  as before.
- A marked take that holds a sound file (core's `take::is_sound`) is never
  deleted. One whose length core can't read is moved as it is. One that
  can't be moved stays, with its mark, to be kept another time.
- A folder still recorded into (core's `recorder::in_use`, its lock held)
  is left as it is, and nothing is touched while an engine of the app has
  a take open or is finishing one.
- The keeping is done by the engine, on its own thread, as soon as the
  take's files are finished, so it is done even when the screen has gone.
  When the screen goes, the engine stops a take still listening, keeps it
  as asked, and polls no more.
- Back while a take is heard asks first: "Stop the Take and Leave?".
- Stop ends Stopped, and the take no longer counts as open, whatever is
  thrown on the way. Anything thrown in the engine's work is said on the
  status line rather than ending the app.

Tests: `left_behind.rs` in the bridge. A take let go without Stop, its
record saying under 12.4 s of the 12.5 s heard, is brought up to its sound
and opens with all of it. A copy of a take's folder made while it was still
heard, as a kill or a flat battery leaves one, no destructor run, is the
same: 15.5 s heard, 15.43 s of it on disk (its WAV header said as much),
its record 12.1 s. Mended, it holds and opens with the 15.43 s.
`ScratchTakesTest`, seven cases:

- a take to keep is kept at the start, and at Listen;
- one not to keep goes at Listen;
- one still heard is left alone with its mark;
- one take's mark keeps no other;
- one that can't be moved survives Listens that keep nothing, and is kept
  once it can be;
- one whose record lists an hour that is not there is kept with its sound.

Before the change, Listen deleted the scratch folder whole. The review
session found four faults in the first version of this (66c663d), each
fixed after it: one mark for the whole folder, which Listen could delete
while a take to keep was still there; a take whose length core can't read
deleted; a Stop that something thrown could leave Stopping for good; and a
"killed" take made by letting the session go, which finishes files as a
kill never does.

Left: a take cut off part way through an hour keeps that hour as WAV, which
core opens as well as FLAC. Turning it into FLAC belongs with Stop's own
conversion, which is to move off Stop's path (the review's S4).

### 46. Opening a long take says how long it is, and shows its kept readings at once

An opened take is heard again through the live analysis (14). Asking for 16
times its speed changes nothing on the tablet: there the analysis takes in a
few seconds of sound a second (the analysis thread used 29 to 39% of a slow
core at real time on 2026-12-05, so about 3 times, before a release build),
and core's replay waits for it. The review estimated an hour of take at about
15 minutes to open, with a core busy throughout. Since 41 every hour is
opened, so a long take takes that long, and the bench said only "Listening".

Now, while a take opened from Takes is heard again, the Listen card and the
status line say "Opening, of" its length, beside the time heard so far, and
the status line shows the readings kept at its Stop, in core's words (the
Takes pane's), at once: "At its Stop: …". The replay is still asked for at
16 times, a ceiling that the emulator reaches and the tablet does not. Its
queue then holds core's 12,000 blocks ahead of the analysis, about 46 MB at
48 kHz, while it opens.

Reading an opened take as a file in one go, as the desktop does
(`tg::stream::analyze_file`, then `LiveAnalyzer::from_log`), would open it
far faster. It is a larger change, left for later. Test:
`StatusBarTest.anOpenedTakeSaysHowLongItIsAndWhatItReadAtItsStop`.

### 47. A bench build for the tablet: not debuggable, shrunk, compiled

The copy on the tablet was the debug build, and the tablet had never
compiled it: `dumpsys package` gave `[status=run-from-apk]` an hour and 49
minutes after its install, its code run by the interpreter and the
just-in-time compiler. A tablet compiles an app in the background only while
it is idle and charging, and with the microphone in its only port it cannot
charge. A debuggable app also runs with Android's checks for a debugger.
Google's advice is to judge a Compose app's speed only on a release build
with R8. On the tablet the screen's side of a take came to about 40% of a
core (main 15%, the hand-over 12%, drawing 8%, the collector 5%), all on its
four slow cores, with the debug build.

The `bench` build type is the release one, not debuggable, shrunk and
optimised by R8 (`proguard-android-optimize.txt`, and
`app/proguard-rules.pro` keeping `core.Native` and its native methods by
name, as JNI finds them). It is signed with this computer's debug key, so it
installs over a debug copy and keeps the takes. `cmd package compile -m speed
-f` once after an install compiles it ahead of time. The Rust is built
optimised in every build, so the bridge is the same in both. Lint's check
before a non-debuggable build fails inside lint on this project's Gradle
scripts (lint 9.2.1), so it is off (`checkReleaseBuilds = false`), for the
release build type as well as the bench one; it is to be turned back on
once lint is mended. The bench
APK is 21.5 MB, the debug one 28.9 MB. On the emulator it listened, drew and
kept a take with nothing missing. `run-as` does not work on a copy that is
not debuggable, so the app's own settings and tones file can no longer be
read over adb. What it saves on the tablet is to be measured there,
the same way as before (the screen, settings and take as near as can be).

### 48. What crosses from the bridge: only what is drawn, a reading a second

The review of 2026-12-05 measured what each snapshot carried and cost. On
the tablet that evening, with the debug build, the snapshot's hand-over to
the screen took about 12% of a core, its garbage about 5%, and the drawing
of a new snapshot 25 to 45 ms of the main thread twice a second.

**Only what is drawn is sent.** A snapshot carried the take's whole trend
(for the Charts), the last minute's readings (for the line under each
card), the readings drawn over the strip, and the reading as core writes
it (for the rate line), whatever the screen showed. At ten minutes the
trend alone was 63.6 KB of a 75.6 KB snapshot. Each is now sent only while
something on the screen draws it: the trend while the Charts show, the
last minute while Trend Under Each Reading is on, each reading over the
strip while its switch is on and the strip shows, the reading while the
rate line is on and the strip shows. The engine already asked for the
profile, the Scope and the positions table this way. On the plain bench
none of them is drawn: a snapshot of 90 s of the demo watch is 5.5 KB in
place of 22.3 KB, and it does not grow with the take
(`snapshot_parts::the_parts_no_pane_draws_are_left_out`). The bridge's own
readers, its tests among them, still get every part.

**A reading a second.** Each half second of sound the session took core's
newest reading for the cards, and the reading at each whole second for the
trend: three readings a second. With a beat rate set, core checks every
beat since its lock in each (the review's B3, core's to fix), so each costs
more as the take grows. The cards now show the newest of the trend's
readings, the one at the newest whole second the figures have reached: one
reading a second. Timed on this PC with the bridge's own code fed an hour
of the demo watch at 21,600 with its beat rate set (the review's harness):
the session's work per second of sound went from 10.3 ms at ten minutes
and 12.7 ms at an hour (11.3 to 14.5 from twenty minutes on) to 8.7 and
9.2, the hour from 47 s to 37 s, and its growth over the hour from about
2.5 ms to 0.5 ms. The cards change once a second, not twice. How
much of what the readings say about which side's unlock is earlier is kept
at each one is now 0.99² where it was 0.99, so it still holds about a
minute's worth (`SIDES_KEEP`). Test: `snapshot_parts::the_cards_are_read_once_a_second`;
before the change the cards' reading was not at a whole second.

**The strip is sent only the marks it can show.** Every break, change of
position and settle of the whole take went into every snapshot, and the
strip looked through all of them in every frame. They are now cut to what
the strip can show (its span, and the page before on a paper kept still),
with the position the strip begins in. The strip works out its break marks
once for each snapshot, not in every frame. Test:
`snapshot_parts::the_strip_is_sent_only_the_marks_it_can_show`.

**Off screen, nothing is fetched to be drawn.** The level the Signal pane
and Settings draw was collected at the top of the bench, so its 12.5
changes a second woke the whole bench; it is now collected only where it
is drawn. While the app is not on screen the engine polls once a second.
It fetches no snapshot, profile or table then, and still stops a take at
its end (the bridge now says the input ended beside its count of passes)
or at its timed length. Back on screen, everything is fetched again. Test:
`EngineTest`.

### 49. Stop closes the last hour as a WAV; a kept take becomes FLAC afterwards

Stop waited while the take's last hour was encoded as FLAC and checked
(core's `Recorder::finish_as_flac`): 1.9 s on this PC for a ten-minute
hour, and by core's own note about 20 s for a whole hour on a desktop, so
minutes on the tablet late in an hour. All that time Listen could not be
pressed, the status line said "Take Kept", and the screen was let go to
sleep. On the tablet on 2026-12-05 the owner's take of 2 h 26 min, 26
minutes into its last hour, took 22 s to stop.

Stop now closes the last hour as a WAV at once (core's `Recorder::finish`).
A take that is kept is turned into FLAC afterwards, in the background,
by core's `recorder::keep_saved_as_flac_unless`: each hour is checked
sample for sample before its WAV goes, and named in `session.json`.
- It runs once the take is in Takes, one take at a time, and at the app's
  start for any kept take still holding a WAV.
- It stops before its next hour while a take is heard or opened, so the
  analysis has the processor, and goes on after the next Stop. Core asks
  before each hour, so an hour already being converted is finished first:
  a Listen just after stopping a take late in an hour shares the tablet
  with the rest of that hour's encoding, minutes there. Keeping begun
  before a pause never goes on after it, and none starts from the moment a
  take begins until its Stop, or until a start that fails: a Listen refused
  for room, or a microphone or take that would not open, once left keeping
  held for good (the review's point; `WhileStillTest`).
- Share, Save a Copy and Delete wait for an hour being converted to
  finish, and keeping waits for them: none reads or deletes a take while
  one of its hours is being kept (the review's point). `WhileStillTest`
  catches an hour mid-conversion: Share then packs its FLAC whole; without
  the wait it packed the WAV and the half-written FLAC. Delete leaves
  nothing behind, but did so without the wait too (core's writer goes on
  into the deleted file and its rename fails), so that case holds the
  outcome, not the wait.
- A take opened while its last hour is being kept opens whole, though its
  replay reaches that hour after its WAV has gone: core reads an hour kept
  as FLAC in place of its WAV (`audio::kept`), and writes and checks the
  FLAC before the WAV goes. `OpenWhileKeepingTest` opens a two-hour take
  with its last hour caught mid-conversion, and hears all of it.
- A take not kept is never converted: it goes at the next Listen as a WAV.
- The screen now stays on through Stopping too.

Core opens a take whose last hour is still a WAV as it opens one of FLACs,
and reads an hour kept as FLAC as its FLAC even where `session.json` still
names its WAV (41). Tests: the bridge's synthetic tests (a WAV at Stop,
listed as held, then FLAC); `left_behind::keeping_as_flac_waits_while_a_take_is_heard`;
`BridgeTest` on the device.

### 50. A take's own table of positions is built off the session's lock

While the Positions pane showed a take with two or more positions marked,
its table was built again once a second under the session's lock. The
listening needs that lock to take in each block, and the table costs more
the longer the take: the review measured 65 ms at 30 minutes, 156 ms at an
hour and 328 ms at four hours on a desktop, twenty times that or more on
the tablet. There the listening fell behind and the queue of sound filled;
past two minutes of it, sound would have been lost, from the take too.

Now what the table is read of (the take's beats, its clock correction, its
stretches of position) is copied under the lock, and the table is built off
it, then handed back (`Session::positions_job`, `put_take_table`, as the
trend is read since 30). While only the take's length moves on, the table
last built stands until ten times what it took has gone by, and a second at
least; a new position, a Stop or a change of setting builds it at once.
Copy and Share of the table make core's report off the screen's thread, one
at a time, the buttons dimmed meanwhile. Test:
`positions::a_takes_table_is_built_off_the_lock_no_oftener_than_it_costs`.

The review then timed the job on a desktop for a four-hour take with a
change of position every ten minutes: the copy under the lock 0.2 to 1.1 ms,
the build off it 65 ms at 30 minutes and 435 ms at four hours, about 11 s on
the tablet. Two things still waited for that build, and no longer do. The
engine published the snapshot only after fetching the table, so the cards
and strip stopped for the build; the table is now fetched on its own, one
at a time, after the snapshot. And Copy and Share built the table under the
lock, since a report's table was always a second stale; the table is now
built to the moment off the lock first, and the report takes it as built
(`positions::a_report_takes_the_table_built_off_the_lock`, which fails on
a report built under the lock, and on a report's table held as the pane's
is). A fetch asked for while one runs goes once more when that one ends, so
the table read after Stop is the stopped take's. Of two builds at once, the
table from the job made later is kept, whichever ends last
(`positions::a_table_read_earlier_never_replaces_one_read_later`). And a fetch begun for one take
never shows in the pane of the next.

Left: each build still reads the whole take, the positions finished
included, and the copy made under the lock grows with the take (a
take of hours copies all its beats). A running Positions Test still reads
its position under the lock each half second, from a log of the whole
test, which is minutes long.

### 51. A step of the tablet's clock is no break

The bridge stamped each block from the microphone with the wall clock, as
core's own capture does on a desktop. A tablet's wall clock steps when it is
set from the network (9). The review stamped blocks with a ten-minute step
and nothing lost: the take said "The sound stopped for 600.0 s", grew ten
minutes longer, and the trend then took a reading at each second of the ten
minutes under the session's lock, half a second on a desktop for one block.

Blocks are now stamped by the wall clock as it read when the take began,
moved on by a steady clock since (`Steady` in `sources.rs`), so the clock
being set makes no break. On Android that steady clock is CLOCK_BOOTTIME,
which counts the tablet's sleep, as `SystemClock.elapsedRealtime` does:
Rust's `Instant` is CLOCK_MONOTONIC there, which stops while it sleeps, so
a stall over a sleep would not have shown as a break (the review's point). A real break still is one, and the trend no
longer takes a reading at each second of a stretch skipped for a break,
where there is no sound to read: it goes on from the stretch's end. Test:
`snapshot_parts::the_trend_reads_nothing_in_a_stretch_skipped_for_a_break`,
a block arriving ten minutes late, as the step made one. With the stretch
not skipped, the trend held 7 readings inside it; with the take read once
a second (48) it was no longer the 600 the review measured.

### 52. A position picked after Stop is the next take's

A position picked once a take had stopped was written over the first
stretch of the take just heard: the take's positions, its strip and its
table of positions then said it began in the position picked after it.
The session now leaves a take it has heard and stopped as it was heard,
and the position picked is the next take's, which the app keeps in its
settings. The Position card shows the position the take is in while it is
heard, and the one picked for the next take otherwise. Before any sound,
the position picked is the one the take starts in, as before. Test:
`positions::a_position_picked_after_stop_leaves_the_take_as_it_was_heard`;
on the code before, the take's positions read CL, CU where it was heard in
DD, CU.

### 53. The room a take needs is looked at

Nothing looked at how much room was left. A tablet that filled up stopped
the recording part way through a write, and left the take unfinished. An
hour of sound takes about 350 MB as it is heard (a WAV at 48 kHz, 16 bits),
before it is kept as FLAC.

- At Listen, a microphone's take is not begun with room for fewer than 10
  minutes of its sound (`ROOM_TO_START_MIN`), and the status line says how
  much room there is and what to do. With room for under two hours, the
  take begins and the status line says how many minutes fit.
- While it is heard, the engine looks at the room left every 30 s
  (`ROOM_EVERY_MS`). With room for fewer than two minutes of its sound
  (`ROOM_LEAST_S`), it stops the take, which is kept as asked, while there
  is still room to finish it, and says why.

From 55 minutes into a take (`ROOM_HOUR_FROM_S`) room is kept for an
hour's FLAC too: as each hour closes core writes its FLAC beside the WAV,
faster than a look every 30 s can follow, and a tablet with less room than
that at the turn of an hour would still fill part way through a write (the
review's point). A FLAC is most often well under its WAV but can be as
large, so room for a whole hour's WAV is kept. The room is counted at 2
bytes a sample, as core's recorder writes, whatever the microphone gives.

Listen's look and the looks while a take is heard keep to one rule
(`Engine.roomNeeded`, and `Engine.stopsAt` for where a take begun with so
much room stops); they were two, and disagreed. A take that would stop
within two hours (`ROOM_TO_WARN_MIN`) is told so as it begins: "The tablet
has room for this take to run at least about 55 minutes: it stops itself
before the tablet fills, and is kept as asked". At least: the rule keeps
room for each hour's FLAC as large as its WAV, and most are smaller, so a
take may run on further. Test:
`RoomTest`, which also holds the looks every 30 s to where Listen said.

These figures are the app's own: room enough to finish a take cleanly,
with time to spare. Test: `EngineTest.aTakeIsStoppedWhenTheTabletIsNearlyFull`.

### 54. One take is packed at a time

Share and Save a Copy pack a take into a zip in the app's cache, in one
export folder that each packing emptied first. Pressed twice, or for two
takes in turn before the first was done, the second emptied the folder
under the first and the two mixed, or one was cut short. A take of four
hours is most of a gigabyte to copy, and nothing said it was being done.

Now one take is packed at a time: a press while one is packed packs
nothing, Share and Save a Copy are dimmed meanwhile, and the Takes pane
says "Packing a take…". Each packing has a folder of its own, since one
shared a moment ago may still be read by the app it went to or wait on
the document picker. Those over an hour old go as another is packed, and
all of them as the app starts: three of a four-hour take were gigabytes on
the storage a take needs. Deleting a take can wait on an hour being kept
as FLAC (49), so the pane says "Deleting a take…" meanwhile. Test:
`PackingTest`.

### 55. No tone is remembered with no watch on the stand

The tone finder looks at the sound every ten seconds (38). A look made with
no watch on the stand, in a quiet room, took the faint lines it found as
steady tones: they were notched out of the take, remembered for the input
for 30 days, and notched out of its next takes too, each notch costing
about 1% of a core.

Two first tries were wrong. One asked core's newest reading whether a
watch was heard. Core hears none both when none is on the stand and when a
tone drowns it, and a drowned watch is the case the finder is for. The
other took a tone only where a look's loudest frames stood 3 dB over its
quiet. The review measured that on two real takes from USB contact
pickups, with a 4 kHz tone added. A tone that hid an Omega 3861 from core
left its ticks only 1.2 to 1.6 dB over the quiet, and 0.3 to 0.5 dB at a
louder level: that rule then notched nothing, and the take had no rate. On
an Omega 8806 it moved the rate by up to 0.8 s/d. No line on that measure
tells the two cases apart, and the two mistakes do not cost alike: a tone
taken with no watch costs one take a notch, while a drowning tone left in
costs the take its readings.

So now:
- The take's first look takes what it finds, whatever stands where: core
  fixes the notches as a take starts, so only the first look decides what
  a take reads, and a drowning tone is taken out before any reading. A take
  begun with no watch on the stand may notch what its first look finds,
  for that take only.
- A look counts toward what is remembered (three running are needed) only
  where core hears a watch, or something ticks over the quiet (its loudest
  frames 3 dB over it, `TICKS_OVER_QUIET_DB`). With no watch on the stand,
  in a quiet room, the looks stand at 0 dB and core hears none, so nothing
  is remembered. In a loud room the bar a tone must clear rises with the
  loudest frames (35 dB under them), so faint lines are still not taken.
  With a drowning tone, the first look's notch lets core hear the watch,
  and the tone is remembered.
- What something ticking adds: a look before core's first reading counts,
  so a tone is remembered about ten seconds sooner. `BridgeTest.aMicrophonesSteadyToneIsFoundAndRemembered`,
  25 s of sound, needs it: it fails where only core's hearing a watch
  counts.

The 6.01 kHz tone remembered on the tablet on 2026-12-05 came while the
owner's watch was on the stand, so this does not drop it. Whether it is the
watch's own ring is still to be looked at, and it is not the only such
line. On a clean take from a contact pickup (an Omega 3861, nothing added),
the review found the first look notching 2 kHz, which held 62% of the
quiet, and the take's 20 s rate moving from −0.8 to −1.6 s/d with the
notch. That may be within a 20 s reading's spread, but it is another line
in a clean take that the finder's rule of size takes. Tests:
- `tones::with_no_watch_on_the_stand_no_tone_is_taken`: a steady tone and no
  watch for 45 s. Nothing comes up and nothing is remembered; before the
  change the tone was remembered.
- `tones::a_watch_a_tone_hides_is_heard_and_the_tone_remembered`: the
  synthetic watch at 0.03 under a 4 kHz tone at 0.3. Core hears no watch
  without the finder. With it, the first look notches 4 kHz, the take reads
  +4.0 s/d and the tone is remembered. The 3 dB rule notched nothing there.

### 56. The shipped library is built alone, so link-time optimisation reaches it

`Cargo.toml` asks for thin link-time optimisation in the release profile,
but the review of 2026-12-05 found it never reached the library the app
ships: the bridge is built as a shared library and as the tests' library at
once (`crate-type = ["cdylib", "rlib"]`), and Cargo does not apply LTO to
such a crate. The app's build now builds the shared library alone, with
`cargo ndk … rustc --release --lib --crate-type cdylib`; the tests still
build the library as declared. Its verbose build now passes `-C lto=thin`,
where it passed nothing, and the arm64 library is 10.6 MB where it was
11.2 MB. The review measured full LTO at 1 to 2% of the analysis, so this is
a small gain, unmeasured on the tablet.

### 57. A move in a take's first seconds is kept as it was made

The review of 2026-12-05 (B13) found that a position picked in a take's
first 2.4 to 4.8 s, while its sound is held from core for its tones to be
found (37), was taken as the position the take starts in. Core had no
sound yet, so the bridge rewrote the take's opening position, and all of
the held sound was read in the new one. The take recorded nothing of it:
core's recorder keeps the position a take was started in
(`first_position`), which `set_info` never changes, and no move was noted.
Opened again, the take was read in the position it was started in. A
position picked after Listen but before any sound came was lost the same
way.

Now:
- Every position picked while a take records is noted in it at its second
  of sound, as the desktop app notes them. One picked before any sound is
  noted at 0 s, and by core's rule for a take's notes
  (`recorder::saved_ranges`: a move at or before the second of the one
  before replaces it) that is the position the take starts in.
- One picked while the take's sound is held is made in core's reading at
  its second, where the take notes it, once core has that sound: a new
  stretch that settles as any move does, as it was before sound was held.
  Core's rule for a take's opening stretch (`take::handled`) then makes the
  second or so before it read nothing, where it is no longer than the
  settling.
- The Takes pane's list of a take, and opening it again, read its notes by
  core's rule: the position it starts in, then its moves.

A watch turned in a take's first seconds now settles, which it did not
while its sound was held; picking the position before Listen avoids that.
Test: `tones::moves_while_the_first_sound_is_held_are_kept_as_made` picks
CU before any sound and CL 1 s in, while that second is held. Heard, the
take is in CU from 0 s and CL from 1.0 s, and recorded and opened again it
is the same (CL from 1.0 s opened, a replay's block later at most). Before
the change core was given CL from 0 s, and the take recorded DU, its start,
with no move. With the session's change and not the reader's, the take
started in DU when opened.

### 58. A tone there now is notched before one remembered

A take is read without six steady tones at most, besides those typed: the
ones its first look finds (37) and the ones remembered of its input from
earlier takes. They were ranked together, by the largest share of the
quiet each had held, so the review of 2026-12-05 (B13) found that six
remembered tones that once held more could push out a tone found in the
take's own sound, which is certainly there. The take was then read with
that tone left in, and with notches for six that may not have been there
that day. The tablet's microphone has six remembered tones from one
afternoon (37), so it was not far off.

Now the tones found are taken first, then the remembered ones fill the
places left, each lot the ones that held the most first. Test:
`tones::tests::a_takes_notches_are_the_typed_then_the_found_then_the_known`.
Given six remembered tones at 2 to 12 kHz holding 0.1 to 0.6 of the quiet,
and one found at 15 kHz holding 0.05, the take is read without 15 kHz and
the five remembered that hold the most. Before the change it was read
without the six remembered, and 15 kHz was left in.

### 59. A Forget stands, though a take is stopping

Settings' Forget empties what is remembered of every microphone's tones. A
take reads what is remembered of its microphone as it starts, and writes
what it saw as it sees a tone and as it stops. The review of 2026-12-05
(B13) found that it wrote back all it had read at its start, so a Forget
made meanwhile was undone. Forget was already off while a take starts or
listens, but not while it stops: Stop sets Stopping, lets the microphone
go, and only then does the bridge write what the take saw, after waiting
for the session's lock. That leaves a window, short unless the lock is
busy.

Now:
- A take's write adds what it saw to what the file holds then, not to what
  it read at its start: the tones forgotten stay forgotten, all but those
  the take saw.
- Forget is off until the take has stopped, so nothing the take saw is
  written after it either.

Test: `tones::tests::a_forget_during_a_take_stands`. Two tones are
remembered and a take begins; the file is deleted as Forget deletes it;
the take writes the one tone it saw. The file then holds that tone alone;
before the change it held all three. The Forget button's condition has no
test of its own.

### 60. A take's own table has an Average by core's rule

A take's own positions table (This Take) showed its Average and Largest
Difference rows once two positions had any figure. Core's one rule for an
Average row is `has_mean`: two positions with a rate, which the Positions
Test's table already used. The review of 2026-12-05 (B13) found where the
two part: on Auto, core withholds every rate of a watch it locks off every
standard rate (more than 1,000 s/d from each), and keeps its amplitudes
and beat errors. Such a take's table had an Average row with no rate in
it. It now has an Average by `has_mean`, as the test's table does. The
"10 s" the table writes for a position too short to read is now core's
`POSITION_MIN_S`, written as the table writes a duration, where it was
typed.

Test: `positions::a_takes_table_has_an_average_by_cores_rule`. Core's
synthetic watch at 20,150 bph on Auto, about 1,530 s/d past 19,800: 40 s
dial up, 40 s crown up. Both rows are read with no rate, and the table has
no Average or Largest Difference. Before the change it had an Average of
"—" s/d and 265°.

### 61. A take's table is read again for any change its readings rest on

A take's own positions table is kept as read until something it was read
of changes (50): the second, the moves, the beats once stopped, Settle,
the beat rate, the lift angle and the clock correction. The review of
2026-12-05 (B13) found that a calibre changed after Stop that differs only
in its escapement, or in whether its lift angle is known, changed none of
those, so the table stayed as read for the calibre before. The key now
also holds the count the session keeps of changes to what its readings
rest on (`trend_rev`, raised by a new calibre, beat rate or lift angle,
Average Over or clock correction), so any of them reads the table again.
Average Over does not change the table, but a new read of it once in a
while costs nothing that matters.

Test: `positions::a_takes_table_is_read_again_for_a_new_escapement`. Core's
synthetic watch with its unlock silent, at 28,800 bph and 52° set by hand,
40 s dial up and 40 s crown up, then stopped. With no calibre (a Swiss
lever) the table's beat errors are the drop's; with the Omega 2500 (a
co-axial) they are the unlock's, 0.599 ms where the lever's were 0.600.
The lever's take retuned to the Omega 2500 now gives the co-axial's table;
before the change it kept the lever's.

### 62. Three labels say what the session used

The review of 2026-12-05 (B13) found three labels that gave the setting,
or a count, where the screen showed something else:
- The Positions Test pane's Settle and Each Position fields showed the
  settings while a test ran. A test settles 5 s at least (a Settle of None
  is 5 s to it), and holds its times when Settings changes them, so a test
  started with Settle None read "0 s" while it counted down from 5. While
  a test runs the fields now show the times it uses, which the session
  already sent and nothing drew (`settle_text`, `measure_text`); else the
  settings, which the next test takes.
- The Charts pane named its points by a new Average Over the moment it was
  picked, while they were the old ones until the take was read again in
  the background (seconds on the tablet). Meanwhile the heading now says
  "20 s readings, being read again", from the trend's `behind`, which the
  session also sent unread.
- The calibre picker said "86 Common Calibres" with nothing typed, and
  asked core for 80 rows: six could not be reached without typing. With
  nothing typed it now asks for them all. A search still lists the 80 that
  match best under its count of matches.

Tests: `LabelsTest` (unit) holds the fields and the heading to these rules,
which are new, so there was no earlier code for them to fail on;
`BridgeTest.theCalibreTableCrosses` (device) now asks for the rows the
picker asks for and finds every common calibre among them, where 80 were
fewer than the 86 it counts.

### 63. Changes reach the take, and the settings, in the order they were made

The review of 2026-12-05 (B13) found three ways a change could be lost or
applied out of order:
- Each change to a take (Average Over, Settle, the clock correction, a
  position, a calibre, a test's step) was a coroutine of its own on the
  shared pool. Two close together reached the session's lock in whatever
  order the pool and the lock gave, so the take could keep the one before
  the last while the settings and the Listen card named the last. Changes
  now run one at a time, in the order they were made
  (`Dispatchers.Default.limitedParallelism(1)`).
- The settings store's `update` read the settings, changed them and wrote
  them back with nothing to stop two threads doing so at once (a file
  picked, which updates from a background thread, while a setting is
  typed): one change was lost. It now takes one at a time.
- A clock correction set to what it already was ("12", then "12.") read
  the take's trend again for nothing. It is now left alone, as Average
  Over is.

Tests:
- `EngineTest.changesReachTheTakeInTheOrderTheyWereMade` (device): a demo
  watch heard while Average Over is set 400 times back and forth, five
  times over, ending on 30 s each time. Before the change, round 1 ended
  on 10 s.
- `SettingsStoreTest.changesFromTwoThreadsAreAllKept` (device): two threads
  each make 2,000 changes to a setting of their own. Without the lock 111
  of one thread's were lost.
- `trend::the_same_clock_correction_again_reads_nothing_again`: the same
  correction twice leaves the trend as read; before, it was behind again.

### 64. An opened take replays its breaks where they were

Where a take's sound stopped while it was heard (the input stalled,
glitched, or dropped sound, or a USB microphone cut out), the session
skipped the time lost: core's clock moved on by the gap, no reading was
fitted across it, and a notice said so. Core's recorder lists each such
break in the take's `session.json`, with its frame and the seconds lost.
The review of 2026-12-05 (B6) found that opening the take again ignored
that list: the replay gave the sound either side as one, the take came out
shorter by the time lost, and nothing was said. Core's own jump search
finds most such steps, but by its own comment misses about one in sixteen
at 28,800 bph, which is then read straight across as rate.

Now `read_take` reads a take's breaks as core reads them
(`breaks::from_session`), and the replay cuts its sound at each break's
frame and gives the session the break there, as the gap was given when the
take was heard (`Live::Break` of the seconds lost; a glitch where none
were). The changes of position are made by the take's own count of its
sound, not by the session's clock, which now holds the gaps again; one
noted at a break's frame was made while the sound was stopped, so it is
made before the break.

Test: `synthetic::a_take_with_breaks_opens_again_with_them`. Core's
synthetic watch heard as a microphone for 60 s of sound, its sound
stopping for 3 s at 20 s and 35 s, and moved to crown up at 40 s, then
kept and opened again. Opened, the take is 66.0 s long as heard, says
each stop, has a reading at the same whole seconds with none in the gaps,
moves at 46.0 s as heard, and reads +4.998 s/d where it was heard at
+4.993. Before the change it was 60.0 s long.
`BridgeTest.aMicrophonesBlocksReadAndAStallIsABreak` (device) held an
opened take to its sound alone, 30 s; it now holds it to the 32 s heard,
with the stall said again.

### 65. A take keeps its clock correction, Settle and notches, and opens with them

Core's record of a take (`session.json`) keeps its watch, calibre, beat
rate, lift angle and moves, but not three things a reading of it rests on:
the input clock's correction typed in Settings, Settle, and, for a take
read without any notch, that it was. The review of 2026-12-05 (B6) found
that an opened take was therefore read uncorrected (20 ppm is 1.73 s/d),
settled by Settle as it was on the day it was opened, and, where nothing
was notched as it was heard, without whatever Notch Out held that day.

Now the take notes each, as it already noted its notches (37):
- `settle 20` as it starts, and again each time Settle changes while it
  is heard; opened, the first is its Settle and each later one is made at
  its second, before a move at the same second.
- `card_ppm_fast 20` as it starts where a correction is typed, and again
  each time it changes (`card_ppm_fast none` where it is cleared), in core's
  name for one in a session file and its sign (the card that many parts
  per million fast). The whole take is read with the last, as it was heard.
- `notch none` where it is read without any notch, so that it opens so.
A take from before this has none of these notes. It opens as it did:
uncorrected, settling by today's Settle, and read without the tones typed
by then.

Test: `synthetic::a_take_opens_with_its_own_correction_settle_and_notches`.
Core's synthetic watch heard with a 20 ppm correction and Settle 7 s,
moved at 25 s, Settle changed to 4 s and moved again at 40 s, nothing
notched; opened on a bench with no correction, Settle 20 s and 9 kHz typed.
Opened, it is read with the 20 ppm (+6.728 s/d, heard +6.729), without any
notch, and settles 25 to 32 s and 40 to 44 s as heard. Before the change it
opened with no correction. `tones::a_take_notes_the_tones_typed` now finds
"none" noted for a take read without any, where it found no note.

### 66. A test of a drowned watch's tone, given time for its readings

`tones::a_watch_a_tone_hides_is_heard_and_the_tone_remembered` (55) failed
twice in full runs of the bridge's tests on 2026-12-05, with nothing
remembered, and passed every time it was run alone or with its own file.
A look counts toward what is remembered only where the latest reading
says core hears the watch, and three looks running must count. The test
feeds its 45 s of sound as fast as it can, and core's figures then trail
the sound (`push_without_waiting`, as the app's feed must): with the other
tests running beside it, the reading at each look was 5 to 30 s behind.
Where the first reading that heard the watch came late, too few looks were
left. The test now feeds 75 s, so three looks run after it. A microphone's
readings keep up with the sound, so this is the test's timing, not the
app's. It could not be made to fail on demand, before or after; it has
passed six runs of its file in a row since.

The review then found another test of the same kind:
`synthetic::the_strips_rows_stand_the_unlocks_beat_error_apart` looked at
the reading straight after feeding 60 s as fast as it could, and its beat
errors were now and then not there yet (2 of 4 runs of its file on the
review's computer, 1 of 4 here). It now stops the take first, so the take
is read as a file, as `synthetic::nothing_is_read_across_a_move_to_another_microphone`
does: 4 of 4 runs of its file passed.

In the round of 2026-12-08, with several builds running on the computer,
`synthetic::a_watch_heard_in_real_time_reads_settles_and_reads_again`
failed once here and once on the review's computer: "the first figures
did not come by 20 s", where the first figures need 10 s of sound. It
passed alone. Its limits count wall time from the start and were twice
what the sound takes; they are now wide (20 s for the first pass, 60 s
for the first figures and for those after the move), so only an analysis
that has stopped fails them. The test still prints how long they took.

### 67. A USB microphone is known by its kind and name, not its card number

The app keeps three things by microphone: the input picked in Settings,
each input's clock correction, and the steady tones each was found to carry
(37). It knew a microphone by Android's type, product name and address. The
review of 2026-12-05 (B13, T5) found that a USB device's address is only
the card and device number Android gave it this time. The same microphone
plugged in again, or beside another USB sound device, can get another
number, and then it lost its correction and its tones, and was listed
twice. Two microphones of one model in the one port shared one key all the
same.

A USB microphone is now known by its type and product name alone. A
built-in microphone keeps its address, which names its place on the
tablet, and a Bluetooth one its own address. Two USB microphones of one
model are one to the app: Android gives a USB device's serial number only
once the app has asked for the device itself, a prompt for the owner, and
Settings now says they share what is remembered. Keys an earlier version
saved are read as this one writes them: the input picked and the clock
corrections as the settings load, and the tones under the new key and any
kept under the old one, written under the new key alone when the
microphone next finds a tone.

Tests: `InputsKeyTest` (unit) holds the keys and the settings' migration;
`tones::tests::tones_kept_under_a_card_number_are_the_microphones` finds a
microphone's tones kept under its old key, where the old code found none,
and writes them under the new key alone.

The review then found that a name with a colon in it was read short: an
earlier version kept the colon (`11:Mic A:B:card=1;device=0`), so the whole
name is everything between the first colon and the last, and the key now
gives each colon as a space (`11:Mic A B`). Reading only up to the second
colon gave `11:Mic A`, and the microphone's correction and tones did not
follow it. The settings and the tones both read it so now; both tests hold
such a name, and the old reading found no tones for it.

### 68. A take is read with the clock correction of the microphone it is heard from

A clock correction is typed in Settings for an input. With a microphone
picked in Settings it was that one's; with Whichever Android Picks, the
way the tablet is set up, it was kept under "" and applied to whatever
microphone Android picked that day. The review of 2026-12-05 (B8) found
that two microphones 20 ppm apart then read 1.7 s/d apart with no caveat,
core taking the rate as corrected. The take's record named the input asked
for, "Microphone" where Android picks, so nothing said which one was heard.

Now:
- When Android routes a take to a microphone, before its first sound, the
  take is read with that microphone's own correction, or none where it has
  none, and the take notes the microphone (`input USB Audio Device (USB)`).
  The Takes list names a take by the microphone it noted.
- That microphone is remembered as the one last heard. With Whichever
  Android Picks, Settings' Clock Error is that microphone's and says so by
  name; with one picked, it is the picked one's, as before.
- A correction typed with Whichever Android Picks before any microphone was
  known (under "") becomes the first one heard's, the microphone it was
  being applied to, where that one has none of its own.

Tests: `ClockKeyTest` (unit) holds the rules of whose correction it is;
`ClockByMicrophoneTest` (device) listens on the emulator's own microphone
with 12 ppm typed under "": the correction becomes that microphone's and
the take is read with it, and with none once that microphone has none.
Before the change no microphone was ever told apart, so this has no older
form to fail. `synthetic::a_take_names_the_microphone_android_routed_it_to`
finds the input noted at 0 s and the Takes list naming it, where the old
code noted nothing and the list said "Microphone".

### 69. A take moved to another microphone as it listens breaks there, and says so

Android moves an open recording to another microphone by itself: to the
tablet's own when a USB microphone is pulled, and back when it returns (38
saw the tablet's do so every two seconds for over an hour). The app read
which microphone it was given once, before the first sound, and never
again. The review of 2026-12-05 (B8) found that a take then ran on from
another microphone under the first one's name, read across the change, and
with the first one's clock correction.

The app now listens for Android's changes of route
(`AudioRecord.addOnRoutingChangedListener`). When a take is moved to
another microphone:
- core's record lists a break there, named for the microphone heard after
  it, by core's own way of naming the input after a break
  (`Recorder::pause_here` and `resume`; core writes a "paused" note with
  it);
- the take notes the microphone (`input …`), and the screen says "The sound
  now comes from …";
- nothing is read across it: a break with no time lost, as at a glitch;
- the take remembers no steady tones from then on, as what it sees can no
  longer be told apart by microphone;
- where the two microphones have different clock corrections, the take is
  read with none, and core says the input clock is not corrected: one
  cannot serve the whole take.

Test: `synthetic::a_take_moved_to_another_microphone_breaks_there`. Core's
synthetic watch heard as a microphone routed to a USB one, moved at 10 s
to the tablet's own: the record lists one break, at frame 480,000, named
for the tablet's microphone, the take notes both, and the screen says it.
Android's listener itself cannot be tried on the emulator, which has one
microphone, nor on the tablet without the owner; what it hands on is.

Where Android has not yet named the microphone in a take's first 200 ms,
the take starts as the microphone picked, or as none. Android's first
report then names it (`MicCapture.Route.Named`), as at the start, and is no
move; counted as one it would have broken the take at its start. The
microphone is now given to the session on the engine's queue of changes,
from whichever thread names it, so the reader is not held up before its
first read (the review's A11). `RouteTest` (unit) holds the three kinds of
report.

That nothing is read across the move had no test of its own, the review
found: the record's break, the notes and the notice were all that was
held. `synthetic::nothing_is_read_across_a_move_to_another_microphone` now
holds it. A take stopped ten seconds after a move ends on a reading over
20 s that reaches back 8.95 s, to the move, where with no break it reaches
19.95 s. It is read at Stop, as a file: the live readings trail a sound
fed as fast as the test feeds it, by a varying time, so their spans could
not hold it. The strip's breaks, which the review proposed, are core's
jumps and the starts of new positions, and a break in the sound is
neither.

Opened again, the move's break, with no time lost, was replayed as a
glitch (64): nothing read across it, as live, but said in the glitch's
words. The take notes each microphone it is moved to at the second of the
break, so the replay now gives that break as the move it was, and says
"The sound now comes from …" as the take did when heard. The re-route's
test now opens its take and finds that, where it found the glitch's words.

### 70. A microphone that stops sending sound is said to

A microphone can stop sending sound with no error from Android: the
tablet's USB microphone did so for 0.7 s at a time in its loop (38), and a
take can stall for longer. Core finds the gap only when the sound comes
back. Until then the bench showed its last figures and said nothing, which
the review of 2026-12-05 (B8) noted, as 39 had.

Now, once a microphone's take has begun to hear sound, the status line
says "The microphone has sent no sound for 5 s or more. The take goes on
when it comes back." when the seconds of sound taken in have stood still
that long, and takes it back when sound comes again. It says nothing
while the microphone is still opening, and gives way to any other problem
already on the line.

The review also asked that a read that fails (Android's error codes) open
the microphone again a few times before the take ends. That is not done
here. On the tablet a USB microphone pulled or failing is moved to another
microphone (69), not ended with an error; a failed read ends the take and
keeps it as asked, so nothing is lost. A reopen in the middle of the
capture loop could not be tried on the emulator or tested.

Test: `StallWatchTest` (unit): no stall while no sound has come yet,
however long; none at 4.9 s of still sound; one at 5 s; none once sound
comes again. The status line's wiring to it has no test of its own.

### 71. Stop waits for the changes made before it

Since 63, changes to a take (a position, a calibre, Average Over) run one
at a time in the order they were made. Stop did not wait its turn: it went
straight to the take while a change made a moment before it could still be
queued, and a stopped take keeps the positions it was heard in (52), so a
position picked just before Stop was dropped. The review of 2026-12-05
found it; it needs a pick within moments of Stop, or a queue of changes
ahead of the pick. Stop, and closing the engine, now wait for the changes
made before them. The changes also run on the pool for blocking work, not
the one for computing, as the review advised: a change can wait on the
take's lock, and a new beat rate fits every beat of a long take again
under it.

Test: `EngineTest.aPositionPickedJustBeforeStopIsKept` (device): the demo
watch heard, 300 changes of Average Over made, crown up picked and Stop
pressed at once. The stopped take is in crown up; before the change it
stayed dial up.

### 72. The library is built from the lock file as it is

The third-party notices in the app are written from `Cargo.lock` and
checked against it at every build (the notices' own entry). The review of
2026-12-05 noted that the build of the library itself passed no
`--locked`. Had `Cargo.toml` and the lock file ever disagreed, cargo would
have rewritten the lock quietly, and the notices would no longer describe
what ships. The build now passes `--locked`, so it stops instead, as the
notices' own `cargo metadata` already did.

Checked by hand in a copy of the bridge with its version raised in
`Cargo.toml` alone: with `--locked` the build stops with "cannot update the
lock file … because --locked was passed" and leaves the lock as it was;
without it, cargo rewrote the lock. The app's build goes through as before.

### 73. The Rate card says whose clock correction it is read with

Since 67 two USB microphones of one model share one key, so one clock
correction. The review of 2026-12-05 pointed out that the owner's bench
has two identical USB contact pickups. Each has its own crystal, so a
correction typed for one is off for the other by their difference (20 ppm
is 1.73 s/d), and Android cannot tell them apart: no serial on what it
says of an input, a card number that follows the order they are plugged
in, and one port on the tablet. So the model is the best key there is.

What can be done is to say it. The Rate card said how its figure rests on
the input's clock only where it was not corrected (core's "input clock not
corrected"); a corrected figure said nothing. It now says "Corrected for
the clock of USB Audio Device (USB), 12.0 ppm fast, as typed for it in
Settings", core's words for the error with the microphone Android routed
the take to, so a correction meant for another microphone can be seen.
Settings' Clock Error now says that two USB microphones of one model share
one correction though each has its own clock, and to type the one in use.

Test: `synthetic::the_rate_card_says_whose_clock_correction_it_is_read_with`.
A take read at 12 ppm on a USB microphone: the card's clock line says the
above; before the change it said nothing. With no correction it still
gives core's words.

### 74. A clock correction set aside by a move to another microphone is said

Where a take is moved to a microphone whose clock correction differs from
the one it is read with, it is read with none from then on, the whole of
it (69). The review of 2026-12-05 asked that the screen say so, not only
the take's note: the figures on show move by the difference, 1.73 s/d for
20 ppm. The view model now tells the engine whether the correction stands
for the new microphone before the move reaches the take, and the take sets
it aside as it breaks there, with a notice on the status line: "Its clock
correction is set aside: the two microphones' differ, and one cannot serve
the whole take, which is now read on the input's own clock." The Rate
card's clock line then gives core's "input clock not corrected" (73).

Test: `synthetic::a_correction_set_aside_by_a_move_is_said`. A take read at
12 ppm on a USB microphone, moved at 10 s to the tablet's own: with the
correction set aside it is read with none, the notice is given and the
card says the clock is not corrected; with one that stands, it keeps
12 ppm and says nothing. Taken the old way, the move and then the
correction cleared on its own, no notice was given.

The view model keeps the correction the take is read with, to compare a
move against. The review found it was set as the take began and not when
Clock Error was changed during the take: a later move then compared with
the old figure, and could set aside a correction that still served, or
keep one that did not. It is now kept in step with the take.
`ClockByMicrophoneTest` (device) changes Clock Error from 12 to 5 ppm
during a take, then moves to a microphone whose correction is 5 ppm: the
correction stands; before, it was set aside.

The notice itself had a run of 18 spaces in its middle, on screen: a
line break folded into the sentence where it was written into the code.
The review found it; the test had held only the sentence's opening words.
It is now one constant, written whole, and the test holds the whole
sentence, which the spaced one fails.

And setting the correction aside marks the take's trend as behind, to be
read again on a thread of its own, as every change of what the readings
rest on does: through the bridge's one way in for changes, which starts
that reading. A move came in by another way, which did not, so the cards
were read again at once while the Charts kept the old correction's
readings and said they were being read again, until some later change.
The review found it while checking the outside review. A move now comes in
as the other changes do. `trend::a_move_that_sets_the_correction_aside_reads_the_trend_again`
moves the demo watch's take, read at 12 ppm, and waits for its trend to be
read again: before, it never was.

### 75. A Positions Test follows a change of setting, and its report says what it was read at

The outside review of 2026-12-06 (Gemini, checked: S03 and POS-01, high)
found that a change of calibre, lift angle, beat rate or clock correction
never touched a Positions Test. Once a test had ended, its table stayed as
read, while Copy and Share wrote the report's head from the settings now:
a shared report could say 48° above amplitudes read at 52°. The take's own
table is read again for the same changes (61); the test was not.

Now a change of lift angle, escapement or whether the lift is known, or of
clock correction, reads the test again: an ended one whole, as at its end,
and a running one's positions measured so far, as it goes on. A new beat
rate can start core's beats again, leaving nothing to read the positions
before it by, so an ended test keeps its readings then. And a test's report
is headed by what its readings were read at, the lift angle, set rate and
calibre the test keeps with them, not by the settings now; a take's own
table's report still has the settings now, as it is read again for each.
`positions-test.json` is written at Stop from the same, so it agrees with
itself as before.

Test: `positions::a_tests_table_and_report_follow_what_it_was_read_at`. A
whole test at 52°, then 48° set: its amplitudes are read again by 48/52
(284.5° to 262.6° dial up) and the report says 48°. Then 21,600 bph set:
the readings stay, and the report still says 28,800 bph, the rate they were
read at. Before the change the amplitudes stayed at 284.5°.

### 76. A take kept with a Positions Test opens with the test as it was read

The outside review of 2026-12-06 (POS-04, high) found that a take kept
with a Positions Test reopened with other figures. The take notes each
move and Settle, but not the test's opening settle, its measuring windows,
or its pauses and restarts. Opened again, the pane read This Take from the
positions marked: dial up from the start through its opening settle, each
position on to the next press, and across attempts paused or begun again.
There was no full-wind table or comparison for a 24 hour half. The test's
own footer said the command line reads the take the same way, which was
untrue: core's reading of a take's notes reads the same other stretches.

Now a take whose folder holds the test's results (`positions-test.json`,
the desktop app's file, written at Stop) opens with them in the pane: This
Test, as kept, with the full-wind test it was set against and their
comparison, where it was the 24 hour half. The footer says these are the
kept results and that the take's sound, read again by its marked positions,
gives other stretches. Copy and Share are off for it, as they would give
This Take's figures under the kept ones; the file itself goes with the take
when it is shared. A running test's footer no longer says the command line
reads it the same way. Noting each window in the take, so that the sound
itself reads as the test did, is not done.

Test: `synthetic::a_kept_tests_results_stay_beside_its_take` now opens the
take it keeps: the pane shows This Test with each position's kept rate,
the footer names the file, and there is nothing to report. Before the
change it showed This Take.

### 77. A take's room is reckoned from its own start

The outside review of 2026-12-06 (T05-02, confirmed) found that a take's
start did not reset the level meter, and the engine's first look at the
room left reads the meter's seconds before the new take has sent any. So
after a take of 55 minutes or more, when the room needed counts an hour's
FLAC besides (53), the next microphone take was stopped at once as "The
tablet is nearly full" with room for half an hour of it. A second Listen
worked. A take's start now resets the meter.

Test: `EngineTest.aTakeAfterALongOneIsNotStoppedForRoom` (device): 3,400 s
of the demo watch played at speed, then a take with 100 MB of room. Before
the change it was stopped at once; it now listens on.

### 78. Listen counts the room it frees itself, before it changes the bench

The outside review of 2026-12-06 (T05-01, T05-11 and LT07) found three
faults in Listen's look at the room left (53):
- It looked before the last take not kept was let go, which Listen itself
  then does, so it could refuse for want of room it was about to free: 5
  minutes free beside a 40 minute take not kept said "room for only 3
  minutes". It now counts that take's bytes, by the rule the clearing goes
  by (`ScratchTakes.clearable`: no keep mark, not recorded into).
- It reckoned at core's preferred rate, 48 kHz, where the input may be
  opened at another; a 96 kHz take fills twice as fast. It now reckons at
  the rate the input is asked for.
- It let go of the take on the bench (the one opened, or the one heard)
  before it looked, so a refused Listen left the bench changed and the take
  no longer savable from it. It now looks first.

Tests: `RoomTest.listensLookCountsTheTakeItLetsGoAndTheInputsRate` (unit)
holds the rule's figures, 43 minutes where 3 were said, and 23 at 96 kHz
where 48 were reckoned; `ScratchTakesTest.theRoomListenFreesIsTheTakeNotKept`
(device) counts a take not kept and not one to keep. Both are new rules,
so there was no older form for them to fail on.

### 79. A take whose sound could not be written is mended at Stop

Where the take's sound cannot be written (the store full, or failing), the
session lets the take's recorder go and listens on, with the error on the
status line. The outside review of 2026-12-06 (S05 and LT02) found that
Stop then had no recorder to finish: the take was kept as it was left, its
record up to 10 s behind its sound, with no end, its lock beside it, any
Positions Test's results missing, and the clock log that no take may carry
(9), which another program would correct its rates by. Stop now treats
such a take as one left unfinished (45): core's `mend_stopped` brings its
record up to its sound, its lock and clock log go, and a test's results are
written beside it, before the app keeps it. Listening still carries on
after the failure; the 30 s look at the room stops a take on a full store.

Test: `synthetic::a_take_whose_sound_could_not_be_written_is_mended_at_stop`.
The demo watch's take loses its recording after 15 s as a failed write
does, listens on to 25 s, and is stopped: no clock log, no lock, and its
record's length within 0.2 s of the sound on disk. With Stop's mend taken
out, the clock log stays.

### 80. A take stopped while the watch settles reads nothing of the settle

While listening, nothing is read while the watch settles after a move
(Settle, 20 s by default). The outside review of 2026-12-06 (S06,
confirmed) found that Stop cleared the settle and read the take's closing
reading all the same, over the disturbed beats of the stretch just begun:
a take or test stopped 10 to 20 s into a settle showed that figure on the
cards, added a trend point inside the settle, and kept it as the take's
result in `session.json`. Stop now notes a settle under way and takes no
closing reading then, so the cards show no figure, the trend gets no point
and no result is kept; a setting changed on the stopped take does not read
it either. The positions table already left a settle out.

Test: `synthetic::a_take_stopped_while_settling_reads_nothing_of_the_settle`.
30 s dial up, then crown up, stopped 15 s into a 20 s settle: no reading,
no result, no trend point after the move, and none after a change of
Average Over. Before the change the cards read +5.01 s/d from the settle.

### 81. A Positions Test with nothing to read by ends, and sound lost while measuring measures again

The outside review of 2026-12-06 found three faults in a Positions Test
that hears badly:
- On Auto with no watch heard, nothing locks, so there is no beat to read
  the positions by (POS-02). The test still steps through all six, then
  waited to read them for ever, the take recording on with no buttons but
  Stop. It now ends by itself once the sixth position's stretch is heard,
  as at Stop, keeping what was read. Its table says "No regular beat was
  heard to read the positions by", and Stop's question counts the positions
  read, none here, not those measured.
- A test none of whose rows has a figure was kept as a test, and offered
  as a full-wind test to set a later one against (POS-03). It is no longer
  kept.
- Sound lost while a position was measured (the microphone dropping out)
  used up its window: the window runs by the take's clock, which the gap
  moves on, so the position was read from what was left, possibly nothing,
  and the test turned (POS-03). A position being measured when sound is
  lost is now measured again from a settle, as Restart does, so each gets
  its measure of sound. Sound lost while settling still counts as settling:
  the watch went on settling.

Tests: `positions::a_test_with_no_watch_heard_ends_after_the_sixth` (noise
on Auto: the test ends with the note and keeps no test; before, it never
ended, after 255 presses of the button) and
`positions::sound_lost_while_measuring_measures_the_position_again` (3 s
lost 8 s into a measuring window: settling again; before, still measuring).

### 82. Microphone settings that misled: a missing pick, Listen To switched, Clock Error text

The outside review of 2026-12-06 found three ways the microphone's
settings said one thing while the app did another:
- A microphone picked in Settings and not plugged in was passed over in
  silence: Listen opened Android's own choice, on the Fire its own
  microphone, and only Settings' row said "Not Plugged In". Listen now says
  the microphone picked is not plugged in, by its name, and starts nothing.
- Listen To can be switched with a take on the bench, and Save and Clock
  Error went by the setting, not the take: a microphone's take was refused
  Save as "a recording played or the demo watch", and a Clock Error edit
  was put on a demo or file take. Settings' Peak showed a demo's or file's
  level as the microphone's. Each now goes by the take on the bench, a
  microphone's or not.
- Clock Error text that is not a number ("12,5", "20 ppm", a lone "-")
  changes nothing, so the correction saved before stays in use, but the
  row said "No Correction". It now says "Not a Number" with the warning
  mark, and which correction is still in use; a figure core refuses says so
  too.

Tests: `MicrophoneTakeTest` (device, the emulator's own microphone): a
picked microphone that is not there is said and nothing starts, and a
microphone's take can still be saved after Listen To is switched to the
demo; both failed before. `ClockRowTest` (unit) holds the row's words.

With `MicrophoneTakeTest` in the device suite, `OpenWhileKeepingTest`
failed: it keeps an hour as FLAC by calling the bridge directly, and a take
heard leaves keeping stopped (`FlacKeeper.hold`) until the keeper next runs
and allows it again before converting. An earlier test had always run the
keeper before it; the new one, which hears a take, now ran between them.
The test now allows keeping first, as the keeper does. The app keeps only
through the keeper, so nothing in it changes.

### 83. A start that fails any way ends as a failed start does

The outside review of 2026-12-06 (L02-04) found that a take's start caught
only the kind of error it looked for. Any other (from the tidying run
before a take, from the bridge or from the microphone) left the engine in
Starting: no Listen, since a start under way refuses another, a
microphone's take still open, and keeping as FLAC held until the app was
closed. The tidying now runs inside the start's guard, which catches every
error but a cancelled coroutine, and lets the microphone and the take go,
says what went wrong, puts the bench back where it was and lets keeping as
FLAC go on, as a failed start already did.

Test: `EngineTest.aStartThatFailsAnyWayEndsAsAFailedStartDoes` (device): a
start whose tidying throws an error of another kind. Before the change the
engine stayed in Starting; it now says the error, is idle again, and the
next Listen listens.

### 84. Closing a take does not wait for its positions table

The outside review of 2026-12-06 (LT06 and L02-13) found that the app held
its lock on the take's bridge session through a whole build of the take's
positions table. The build runs off the bridge's own lock (50), but closing
the take needs the app's lock to itself, so it waited. With the Positions
pane open on a take of two or more positions, Stop starts a full build of
the stopped take, about 11 s on the tablet at four hours (50), and Listen,
Open or Clear pressed then sat in Starting until the build ended. Nothing
was lost.

The table is now built on a reference of its own to the bridge's session
(`Native.hold`, given back with `Native.release`), outside the lock.
Closing goes ahead at once: a build under way finishes on its reference and
what it gives is dropped, and one asked after the close is not begun.
Closing also stops the engine's fetch of the table. The report that Copy
and Share make is built the same way.

Test: `SessionCloseTest.closingDoesNotWaitForATableBeingBuilt` (device): a
fetch of the table held open, and the take closed meanwhile. Before the
change the close waited for the fetch; it now closes at once, and the
fetch, ending after it, is told the take was closed.

### 85. A take opened from Takes is shown and read again with its own calibre

The outside review of 2026-12-06 (T08-04, and a checker's own find) found
that the bench mixed Settings with a take opened from Takes. The Calibre
card and the status line fell back to Settings' calibre where the take had
none, so a take heard with no calibre was named as the calibre in Settings
while Takes listed it as "No Calibre"; the calibre menu's check, the lift
menu's "The Calibre's" item and the typed Lift Angle and Beat Rate sheets
started from Settings too. Worse, any pick on the card read the opened take
again with Settings' calibre, beat rate and lift: a lift picked alone read
it as the calibre in Settings, at that calibre's rate. Nothing kept changed
(an opened take has no recorder), but the bench named, and read, another
watch.

The snapshot now says what the take is read with, as it was given
(`given`: its calibre's name, and the rate and lift set for it). The card,
its menus, the typed sheets and the status line go by it while a take is on
the bench, and by Settings only when none is. A change of calibre, beat rate
or lift goes to the take on its own (`Native.setCalibre`, `setBph` and
`setLift`), and what else the take is read with stays its own; a new
calibre brings its own rate and lift, as it does in Settings. A take begun
from Settings is read with the same as before. Settings still take the
change, as before, so the next take starts with it; the desktop app instead
sets the microphone's watch aside while a recording is open, which is left
for the owner to choose.

Tests: `OpenedTakeTest.aLiftPickedReReadsAnOpenedTakeWithItsOwnCalibreAndRate`
(device): a take heard with no calibre at 21,600 bph set, opened with Omega
2500 (28,800 bph) in Settings, and 50° picked. Before the change it was read
as an Omega 2500; it now keeps no calibre and its own rate.
`StatusBarTest.anOpenedTakeIsNamedByItsOwnCalibre`: the line named such a
take "Omega 2500"; it now says "No Calibre". `BridgeTest`'s check that a
take is kept as FLAC now allows keeping first, as `OpenWhileKeepingTest`
does (82): the new test, which opens a take, can run before it.

### 86. The Listen card's time and a reading's "?" fit on the Fire

The outside review of 2026-12-06 (T08-08 and T08-09) found two cards that
did not fit at the Fire's 1280 dp, in either row of six (the plain bench
and All Panes):
- The Listen card is 204 dp, and beside its Listen and Save buttons its
  time and state had 66 dp. A take of an hour or more is timed h:mm:ss,
  which at 22 sp needs about 80 dp, so its running time was cut to
  "1:02…", and an opened take's "Opening, of 2:26:16" was cut too. The
  state now sits at the right of the card's title row, where a reading's
  card has its chip, and shrinks to fit there; the time has the room beside
  the buttons to itself and shrinks to fit it.
- In a card's title row, the chip saying what limits the reading was
  measured before the "?" and could take all the room: inside a reading's
  146 dp, "Beat Error from the Drop" or "Not a Standard Rate" left the "?"
  no width, so it could not be pressed while the chip showed. The chip now
  has the room left once the "?" has its own, and ends in an ellipsis where
  it needs more; pressing it gives every sentence, as before.

Test: `CardsFitTest` (device): the Listen card at 204 dp with "1:02:03" and
"Opening, of 2:26:16", where the time was cut, and a reading's card at
146 dp with "Beat Error from the Drop", where the "?" was 0 px wide. Both
now fit.

### 87. A trend read again leaves breaks out, as the trend heard does

While listening, the trend takes no reading inside a stretch skipped for a
break (51). The outside review of 2026-12-06 (S02) found that the trend
read again after a change of setting (Average Over, the beat rate, the lift,
the calibre or the clock correction) did: the job that reads it had no copy
of the breaks, and the session let go of each once the listening had passed
it. So the seconds just inside a break got readings from the beats before
it, and the break's seconds took a share of the trend's 600 points, so a
take with long breaks came back with fewer real points than it showed. The
session now keeps every break, the job takes a copy, and its readings of
the last minute and of the whole take leave them out as the listening does.

Test: `snapshot_parts::the_trend_read_again_reads_nothing_in_a_break`: 20 s,
a break of ten minutes, 20 s more, then Average Over changed and the trend
read again. Before the change it had nine readings inside the break and 29
points where 37 were heard; it now has none inside and 37.

### 88. A beat rate picked on a stopped take keeps its strip

The strip is drawn from an anchor set on the take's first beats, and a new
beat rate lets it go. The outside review of 2026-12-06 (S04) found that it
was set again only as more sound was heard, so on a stopped take, or one
opened and played to its end, a rate picked whose beats core keeps (the
rate Auto found, held) left the strip empty under the cards' figures until
Centre was pressed. The anchor is now set again at once from the beats
there are. Where core began its beats again, which side's unlock is the
earlier is left for the new beats' readings to say, as at a take's start.

Test: `snapshot_parts::a_rate_picked_on_a_stopped_take_keeps_its_strip`:
30 s of the synthetic watch on Auto, stopped, then 21,600 bph held. Before
the change the strip went from 174 beats to none; it now keeps them.

### 89. A report never builds the take's table under the lock

Copy and Share's report of a take's own positions is written from the
table built just before, off the session's lock (50). The outside review
of 2026-12-06 (T02-1) found that where the take changed while that table
was built (a move, Settle, Average Over, the beat rate, the lift, the clock
correction, Stop, or an opened take's replay making its own moves), the
report built the whole table again under the lock: on a take of hours,
the seconds of 50 with the listening, the screen, every change and Stop
held up meanwhile. The report now never builds the take's table: it takes
the one last built. Before it, the bridge builds the table off the lock
again where the take changed while it was built, three times at most; past
that the last one built is reported.

Test: `positions::a_report_never_builds_the_table_under_the_lock`: a take of
two positions, its table built for the report, then a move, and again
then Stop, before the report is made. Before the change the report began a
table under the lock after the move; it now begins none, and the table is
built again off the lock.

### 90. A look for steady tones starts again on the microphone moved to

Where Android moves a take to another microphone as it listens, the take
breaks there and is read on from the new microphone (69 and 74). The
outside review of 2026-12-06 (T03-3) found that the look for steady tones
under way went on across the move. A look keeps each frequency's least over
its three parts, so a tone only the new microphone carries was missed; in
a take's first look, which fixes the notches for the whole take, a take
moved onto a USB microphone in its first seconds was read with that
microphone's lines left in. The move was also said at 0:00 while the first
sound was held. The look under way now starts again on the new
microphone's sound, as after sound lost, and the looks after it count from
there; the move is said at the second it was made.

Test: `tones::a_look_starts_again_on_the_microphone_moved_to`: a second of
a microphone with no tone, then a move to one that carries two. Before the
change the take was read with no notch and the move said at 0:00; it is
now read without both tones, and the move said at 1.0 s.

### 91. A microphone's take is heard in the foreground

From Android 9 an app that is not on screen is given silence for its
microphone. The outside review of 2026-12-06 (LT01) found that a take then
went on recording silence, with no break and no notice: the stall watch
(70) sees samples arriving and cannot tell. A take was heard only while the
screen stayed on (Keep the Screen On, on by default), and with the USB
microphone in the Fire's only port that runs the battery flat in about
5.5 h (45). Turning the setting off, pressing the power button or switching
away lost the rest of the take's sound.

A microphone's take is now heard in the foreground: `TakeService`, a
service of Android's microphone type, runs from Listen to the take's Stop
(once its files are finished, or a start that failed), with a notification
saying a take is being heard; tapping it opens the bench. It records
nothing itself: the engine hears the take as before. It is let go only
once in the foreground, as Android ends an app whose service is let go
before. The demo watch and a file played need none. Keep the Screen On
stays on by default, to watch the bench; its caption now says a take is
heard with the screen off too.

Checked on the emulator (Android 16): a microphone's take with the app
sent to the background, and then with the screen asleep for 15 s, was
reported by Android as recording (Active, not silenced), and read 21 s
after 21 s. On the Fire it is to be checked with the tablet's measurement.
Taking a run of exact zeros from a microphone as a break, which the review
also suggests for silence from another cause, is left.

Test: `TakeServiceTest` (device): a microphone's take is in the foreground
while it is heard and not after its Stop (before the change it never was),
and the demo watch is not.

### 92. A long position in a Positions Test is read no oftener than it costs

While a Positions Test measures a position, its figures so far are read
once a second, under the session's lock the listening needs (50 left it so
for a test "minutes long"). The outside review of 2026-12-06 (LT05) found
that Each Position can be typed up to an hour, and each reading copies the
take's beats and reads the position so far, at a cost that grows with
both: by 50's figures, a position of half an hour or more on the tablet
takes longer to read than the second it is read in, and the listening
falls behind. The position's figures are now read again no oftener than
ten times what the last reading took, as the take's own table is built
(50), and once a second at most: at most a tenth of the time goes on them,
and they move less often late in a long position. At the default minute,
and the menu's lengths up to five, nothing changes. Reading them off the
lock, as the take's table is, is left; a 30 to 60 minute position is to be
checked with the tablet's measurement.

Test: `session::tests::a_costly_reading_of_the_position_measured_is_taken_less_often`
holds the rule: a reading of 250 ms is taken every 3 s of sound, one of
2.6 s every 26 s; with the old rule, once a second whatever it cost.

### 93. Packing a take checks the room, and leaves nothing behind

Share and Save a Copy pack a take into one zip (54). The outside review of
2026-12-06 (LT08) found three faults:
- The take was packed into the app's cache without a look at the room
  left. A pack that filled the tablet left it full until the export was an
  hour old (54), Listen refused for room meanwhile, and as Share works
  during a take, a pack could fill the tablet between the take's looks at
  the room. A take is now packed only where the room left after it would
  still let a take start, by Listen's own rule (53); otherwise it is said,
  with what packing needs and what is free.
- A pack that failed part way left its part written zip in the cache, where
  a second try could not clear it. It now goes with its folder.
- Save a Copy packed into the cache and then copied, and the zip stayed
  there for up to an hour, or for ever where the picker was cancelled. The
  copy is now packed straight into the place picked, with nothing in the
  cache, and a copy part written there is taken away again where the place
  allows it. One take is still packed at a time.

Tests (`PackingTest`, device): a pack that fails part way (a file of the
take gone as it is packed) left its zip behind before the change, and now
leaves nothing; a take of one sparse terabyte is refused, with nothing
written; and Save a Copy writes the zip where it is saved with no zip in
the cache. The last two are new rules, so there was no older form for them
to fail on.

### 94. The strip's lines and rows are read from a reading each second

The strip's overlaid lines and its rows at the unlock (the middle of the
last four minutes of readings) were read from the trend: one reading a
second over the last minute, and the trend as it is thinned before that,
under 600 points over the whole take, so a reading every 2 s from ten
minutes, every 32 s at four hours. The outside review of 2026-12-06 (LT10)
found that the rows' four minutes were, after the first quarter hour,
mostly the last minute's, so half a minute of misread unlocks moved them;
and that a five minute strip's lines lost most of their readings past a
day, breaking where they were missing. The last five minutes of readings
are now kept one a second, the longest strip and the rows' four minutes;
the lines and rows are read from them, and the sparklines still show their
minute. After a change of setting, the trend read again reads the five
minutes first.

Test: `snapshot_parts::a_strips_lines_have_a_reading_a_second_past_ten_minutes`:
a twelve minute take, its rate line on a five minute strip. Before the
change it had 109 readings from 290 s to 70 s before the end; it now has
219.

### 95. A chart's marks and the Scope's "?" fit at a larger text size

The outside review of 2026-12-06 (D09) found two places that a larger text
size, or a large figure, cut:
- The Charts' value marks sat in a fixed 64 dp gutter, so a mark wider
  than about 60 dp lost its first characters, its sign first: "+12.5 s/d"
  at the Large text size lost half its sign, and at Larger all of it, so a
  rate of −12.5 read 12.5; "−120.5 s/d" was cut at any size. The gutter is
  now as wide as the widest mark needs, 64 dp at the least, so the charts'
  axes still line up wherever their marks fit.
- The Scope's toolbar needs about 1,281 dp at Large and 1,385 at Larger,
  against the 1,256 dp of its card on the Fire. Its note ("Each row is
  scaled to its own loudest beat.") was measured before the "?", wrapped,
  and left the "?" no room. The note now has the room left once the "?"
  has its own, and ends in an ellipsis where it needs more.
The review's third part, the Tick Tock Profile at Larger, does not show:
nothing there touches or is cut.

Tests: `ChartGutterTest` (unit) holds the gutter's rule: 85 dp for a mark
of 73 dp, where it stayed 64. `CardsFitTest.theScopesToolbarLeavesTheHelpItsRoomAtTheLargerText`
(device): the Scope's toolbar at Larger in 1,256 dp, where the "?" was
0 px wide.

### 96. A Positions Test's lines have room, beside the table or under it

The Positions pane draws a test's table with its three lines beside it.
The outside review of 2026-12-06 (T08-01) found that the lines had only
what the table left: the table sat in a horizontal scroll, and its notes
and facts with it, each laid out as one unwrapped line, so a long note
widened the table. In portrait (Stay in Landscape off, about 744 dp of
pane) a test's 692 dp table left each line a dp or two, and in landscape
core's longest beat error note did the same; a line with no room drew
mirrored, over its neighbours. The figures in the table stayed right.

The lines now go beside the table only where each has 120 dp, and under
it, the pane's width, where not. The notes and facts go under both,
wrapped to the pane, and no longer widen the table. A line with no room
for its plot draws nothing, and each is drawn inside its own bounds.

Test: `PositionsFitTest` (device): a test's table and lines at 744 dp, and
at 1,240 dp beside a long note. Before the change each line was 11 to 22 px
wide; each now has at least 120 dp.

### 97. A reading's figure is shown whole, and the row goes by the real text size

The outside review of 2026-12-06 (T08-02) found that a reading's figure
could lose its last characters with no ellipsis. Its ± and unit were laid
out first, at their full size, and the figure had what was left, shrinking
to 20 sp and then cut: in the 146 dp of a reading's card on the 1,280 dp
row, "+123.4 ± 12.5 s/d" left about 62 dp for 65 dp of figure. The row of
cards was chosen by the app's Text Size alone, while Android's own font
size enlarges every text too, so at the Fire's Large font size a rate of
three figures lost its decimal, and at Largest "−123.4" could show as
"−12". The figure is now laid out first, whole; its ± and unit have what
is left and end in an ellipsis where they need more, and a figure that
cannot fit even at 20 sp ends in one too. The cards go in one row only
where they fit at the text size they are drawn at, the app's Text Size
times Android's font size, and are sized by it. The review's other part,
the rows' heights at Larger, does not show: there the bench uses its two
rows, and their text fits.

Tests: `CardsFitTest.aLongRateIsShownWholeBesideItsSpread` (device), where
"+123.4" was cut; `OneRowTest` (unit), where Android's large font kept the
one row at 1,280 dp.

### 98. The Calibre card names the calibre's own rate as Settings does

The outside review of 2026-12-06 (T08-03, confirmed) found that the
Calibre card's beat rate menu always named its first item, no rate set,
"Auto". With a calibre that has a rate of its own, no rate set gives that
rate (core's `set_rate::set`), so "Auto" kept the rate at, or brought it
back to, the calibre's (21,600 for an NH35A), never one heard; its caption
could read "21600 bph found" meanwhile, and Settings named the same item
"The Calibre's, 21600 bph". The card's first item is now named as Settings
names it where the calibre has a rate, and "Auto" only where none applies,
and its tick goes by the rate given to the take, so that item is ticked
when the calibre's rate is in use.

Test: `RateMenuTest` (unit): with a calibre's rate of 21,600 the first item
reads "The Calibre's, 21600 bph", where it read "Auto"; with none, "Auto",
with what Auto found to hold.

### 99. The Listen card says only a length the take stops at

The outside review of 2026-12-06 (T08-06, confirmed) found that the Listen
card added " / " and Settings' Test Length to its time whenever a take
listened, while the engine stops only at the length it took when the take
began: none for a Positions Test, which runs until its last position is
read, and none for a take opened from Takes. So a six-position test ran on
past "5:00 / 5:00", and a Test Length changed in Settings during a take
changed the card but not the stop. The card now says the length the take
was begun with, and only where there is one.

Test: `EngineTest.theTimeSaysOnlyALengthTheTakeStopsAt` (device): with a
Test Length of five minutes, a Positions Test on the demo watch read
"0:00 / 5:00" before the change and now reads its time alone; a take begun
with the length still says " / 5:00".

### 100. The full-wind tests to set a test against are read again as things change

A 24 Hours After test is set against a full-wind test kept 12 to 36 hours
before. The outside review of 2026-12-06 (T08-07, confirmed) found that
the Positions pane read the list of them only when 24 Hours After was
switched on, so it stood as first read for the life of the app: a test
deleted from Takes stayed picked, and Start Test then failed; one that came
into its 12 to 36 hours while 24 Hours After stayed on was never offered,
and Start Test said no test was kept; and one that aged past 36 hours
stayed usable, as nothing looked at its age again. The list is now read
again whenever the pane shows, as a take stops and as the takes change,
keeping the pick where it is still listed. And as the test starts, the
bridge looks at the age of the test picked again, and refuses one outside
its 12 to 36 hours, saying how old it is.

Test: `positions::a_full_wind_test_out_of_its_window_is_refused_as_the_test_starts`:
a full-wind test begun 40 hours ago, picked; before the change the test
started against it, and it is now refused, "began 40 hours ago". The
pane's reading of the list again has no test of its own.

### 101. In portrait the panes' toolbars scroll, and the test's buttons take a line of their own

With Stay in Landscape off, the layout adapts to the narrower window (18).
The outside review of 2026-12-06 (T08-10) found that in portrait, the
Fire's 800 dp, the Paper Strip's and the Positions Test's toolbars, plain
rows that did not scroll, lost their last controls: the strip's Direction
and its "?", the test's "?", and Share narrowed. The step banner's buttons
left its title no room in the Turn step. Landscape, the default, was not
affected. Each toolbar's controls now scroll sideways where they do not
fit, with the "?" kept in its place at the end, and the test's Wind and
Compare With row scrolls too. Below 700 dp the banner's buttons take a line
of their own under its title.

Tests: `PortraitFitTest` (device): the Paper Strip's toolbar at 776 dp,
where its "?" was 0 px wide, and the banner at 712 dp with a 24 hour
half's title, which was cut.

### 102. The strip's rows at the unlock are tested on a watch whose unlock and drop differ

The strip's two rows can be set where each side's unlock came, so they
stand the unlock's beat error apart. The outside review of 2026-12-06
(T10-02, confirmed) found that its tests used core's synthetic watch, whose
beat errors from the unlock and from the drop are the same, so the shift
that moves the rows is about a thousandth of a millisecond there: with the
shift taken out, or turned round, the bridge's test still passed, and the
device test, which held the rows to the figure by size alone, saw neither.
On a real watch, where they differ by about a millisecond, the rows would
have stood at the drop's beat error, or the wrong way round, while the
card gave the unlock's.

A new test hears a synthetic watch whose one side's unlock comes a
millisecond earlier, as where the two sides' lifts differ: unlock −0.60 ms
and drop +0.40 ms. It holds the rows at the beat to the drop's figure, at
the unlock to the unlock's, and the move between them to the difference,
the right way round. The device test now holds the rows to the unlock's
signed figure. No code changed.

Test: `synthetic::the_strips_rows_follow_the_unlock_where_it_differs_from_the_drop`.
With the shift taken out, and again with it turned round, it fails, where
the older test passed both times.

### 103. Tests for rules and bridge calls that had none

The outside review of 2026-12-06 (T10-11) listed stated rules and calls
across the bridge with no test of their own. Added, in its order of worth,
with no change to the code:
- `tones::a_take_moved_to_another_microphone_remembers_no_tones`: a take
  moved to another microphone remembers no steady tones for either, moved
  after its first look or inside it (69). With the move's letting go of
  the input's memory taken out, the test fails: both tones were remembered
  for the microphone the take began on.
- `DecodingTest.theProfileTheScopeAReadingOverAndTheFullWindTestsAreRead`
  (device): the Tick Tock Profile (linear and in decibels), the Scope, a
  reading over a span and the list of full-wind tests, each read through
  the boundary as the app reads it, so a field named one way in the bridge
  and another in the app shows here, not only on the tablet.
- `DecodingTest.aMicrophonesSixteenBitSoundIsReadAsItsFloatsAre` (device):
  15 s of the demo watch pushed as 16-bit sound, as some inputs give it,
  reads 5 s/d and 270°, as the float push does.
- `EngineTest.aTimedTakeStopsAtItsLength` (device): a take begun with a
  length of 3 s stops by itself there.
The review's other gaps were already covered, or said: the clock rule at a
move to another microphone has tests (69 and 74), a take killed part way is
mended in `left_behind`, and 70 says its status line's wiring has no test.

### 104. The bridge's tests take their folders away

The outside review of 2026-12-06 found that the bridge's tests left a
`tgbridge-*` folder in the system's temporary folder for each test that
writes takes or tones, on every run: about 816 MB had piled up. Each test's
folder is now taken away when the test is done, whether it passed or not
(`tests/common`'s `Scratch`, and the same in the tones file's own unit
tests). A full run now leaves none. The folders left by earlier runs are
the owner's to delete.

### 105. A kept take opens as one read of its sound, as core reads a take

An opened take was heard again through the live analysis (14), as fast as
the analysis would go: on the tablet three or four times its own speed, so
a take of four hours took over an hour to open, with a core busy
throughout (46). The outside review of 2026-12-06 (LT12) asked for 46's
plan, and the owner for it to be done.

An opened take is now read whole, as core and the desktop app read a kept
take. Core's `take::open_files` reads all its sound in one go, on a thread
of its own (an hour kept as FLAC read as its FLAC, its breaks taken from
the `session.json` beside it), and the engine is made from the beats it
found (`LiveAnalyzer::from_log`), as the desktop's `ready_engine` makes
one, with nothing read across a break, a move or a settle's end (core's
`reading_cuts`). On this PC a ten-minute take, its trend and all, opened in
1.03 s, where hearing it again at full speed took 7.12 s.

What the replay gave stands:
- The take's clock. Core's read keeps the sound's own clock, without the
  time lost at a break, while a take heard here holds that time, and
  opened keeps the length it was heard at and its changes at their seconds
  (64). So core's log is put on the take's clock (`whole::TakeClock`):
  every time in it after a break moves on by the time lost there. Nothing
  is read again; the beats keep core's numbers.
- Its own settings, positions, Settle, notches ("notch none" too) and clock
  correction as it noted them (64, 65 and 68): core reads it with the
  analysis it is heard with, notches and all, and its correction is put on
  its rates once, as when it was heard.
- Each break said where it was, a move to another microphone with it (69),
  and a Positions Test kept with it shown as kept (76).
- The Scope: an engine made from beats keeps no sound, so the take's last
  six seconds are read beside it, for the Scope.

What changes:
- Nothing is read across a break, as core reads a take: the seconds at a
  gap's two edges have no reading, the strip's points where readings start
  afresh include each break, and the take reads closer to the watch: the
  synthetic watch at +5 s/d read +5.000 opened, where heard it read +4.993.
  64's test held the opened take's trend to the heard one's seconds
  exactly; it now holds it to every second heard but the first and each
  gap's two edges, with none in a gap, and the rest of it is as it was.
- While it is read, how far the read has got is the take's length on the
  Listen card and the status line, said four times a second, beside the
  readings kept at its Stop (46). Its cards fill in once it is read, its
  trend read before it is said to be open.
- Stop or Close while it is read stops the read at its next look at how
  far it has got. Core's threads finish the parts in hand on their own,
  seconds on the tablet, and nothing is made of it (as a positions table
  being built, 84). Stopped part way, it shows nothing, where the replay
  showed what it had heard.
- A beat rate, lift or calibre changed while it is read is brought to the
  engine once it is read, as the desktop does.

Tests: `whole::tests::the_takes_clock_holds_the_time_lost_at_its_breaks`;
`tones::a_take_heard_with_a_notch_opens_whole_with_it` (heard with a notch,
a 4 kHz tone over the watch, opened at +4.0040 s/d as heard, where read
with no notch it reads +4.0473, as it did with the read's notch taken
out); `synthetic::a_take_whose_last_hour_is_kept_as_flac_since_opens_whole`
(its record names the WAV, which is gone); `synthetic::a_take_read_whole_says_how_far_it_has_got_and_stops_when_let_go`
(let go in microseconds, where waiting on core's threads took 0.6 s on
this PC); `synthetic::a_lift_picked_while_a_take_is_read_whole_holds`
(fails with the catch-up taken out). The tests that pinned 64, 65, 68 and
76 pass, 64's narrowed as said; so do the device tests that open takes,
`OpenWhileKeepingTest` among them.

### 106. A beat rate picked on an opened take reads it whole again

The review of 1e475e7 (105) found that a beat rate picked on a take opened
from Takes went wrong two ways:
- Picked while the take was read, it was lost. The engine was made with
  the session's settings, which the pick had already moved to the new
  rate, so core's `set_bph` saw no change: the take read at the old rate,
  saying the new one was set.
- Picked once the take was open, it emptied the take, where its beats do
  not stand at the new rate. Core began its beats again on an engine that
  would hear nothing more, and the take said "No Beats Heard". So a take
  heard at a wrong rate set by hand, put right once open, showed nothing
  where it should read right. The replay had done the same.
A beat rate or escapement picked for an opened take now reads it whole
again at it, with its positions and settings as they stand, as the desktop
app reads a take on show again (`change_bph`, #2600). The engine on show
stands meanwhile, and the Listen card says "Reading Again". One picked
while the take is read reads it again once the read under way is made,
and the engine is made at the settings its read used, so nothing is left
saying one rate while reading another. A lift picked is still put on the
engine by its own setter, as core reads amplitude again at a lift. Once the
take is open, the app's Stop of it no longer stops a read again; letting
it go still does.

Tests: `synthetic::a_rate_picked_on_an_opened_take_reads_it_again_at_that_rate`:
a watch at 21,600 heard with 28,800 set by hand, opened, and put right to
21,600; it reads +5.031 s/d, where on 1e475e7 it said "No Beats Heard".
`synthetic::a_rate_picked_while_a_take_is_read_whole_reads_it_again`: the
rate picked between core's read and the engine's making; read again, it
reads +5.031 s/d at 21,600. `ListenWordsTest` (unit) holds "Reading Again".

## 2026-12-06

### 107. Core moves to its 1.2.0 release

`timegrapher-core` is pinned at Open Timegrapher's 1.2.0 release, the
v1.2.0 tag's commit `44c99eb7dd6fff809d306f2fc238f94fc99a6519`
(2026-12-06), as 1 said it would be once 1.2 was out. It is 180 commits
on from `736b0295`, which is among them. Three changes were needed to build
on it, all in `bridge/src/positions.rs`: core's Positions Test reports (the
CSV's head, the text report's header) and its sentence on the largest beat
error now take the names to give the positions (Position Names, #1994).
Each is given core's default, Crown ("Crown Up"), the names the app has
always shown, until the app has that setting. The parts of this app taken
from the desktop app and the command line stay as they were taken at
`736b0295`; NOTICE.md names the release and says so. Settings > About
reads the version and commit from `Cargo.lock`, as before.

What 1.2 says it changes in a reading: no figures where no watch was heard
(#2566, #2738, #2720), nor on a second or two of beats (#2731); no rate for
a watch read at a rate it does not beat at, with the rate heard named
(#2338, #2656, #2843); an opened take on Auto read at the nearest standard
rate in reach (#2360); quiet watches, silences and a watch heard again after
one (#2584, #2830, #2836, #2330, #2801, #2802); amplitude read down to what
the unlock search reaches (#2853). No test of this app reads differently on
it: the bridge's 104 tests, the 34 unit tests and the 69 device tests pass
with no expectation changed.

Checked besides, against the release's own command line,
`timegrapher 1.2.0 (44c99eb)`, all on this PC:
- `scripts/cli-crosscheck.sh`'s six synthetic watches (the bridge's
  `cli_files` test, with `TGBRIDGE_CLI_DIR`): the same to three places but
  for one, +60.000 against +60.001 s/d, 179.63° against 179.64° and 1.498
  against 1.499 ms.
- The five one-minute excerpts of the tablet's takes that 37 was checked
  on (`scripts/tones-crosscheck.sh`'s test, with `TGBRIDGE_TONES_DIR`): the
  same rate, amplitude and beat error to the digits printed, every one.
  The app's figures are those 37 gave on the old core, to the digit; the
  command line's moved to meet them, 37's 0.9° apart among them.
- A take the app kept on the old core (an NH35A on Auto, 81 minutes, its
  `session.json` written by "timegrapher-core 1.1.0 736b0295"), opened from
  its folder on both cores: the same reading to every digit, 21,600 bph,
  +2.936 s/d, 270.86° and 0.111 ms over its last ten seconds, read in 3.1 s.
  So a take kept before opens on 1.2, and one on Auto reads at the rate it
  was heard at.

The tones test now holds the app's rate to the command line's on the sound
card's own clock, `rate_card_s_per_day`. Since its `analyze/3` (#2105,
already in `736b0295` but not in the 1.1.0 command line 37 was checked
with), the command line's headline rate is put on true time by a clock it
reads from the recording's USB lines, as the app's is only by a correction
typed in. On one excerpt that is 0.071 s/d (8 lines, -0.826 ppm). A command
line without the field is read as before.

The test's other recordings, the tablet's three of 2026-12-05, two to seven
minutes each, hold the app's last minute to the command line's whole file,
so they differ by what their minutes differ by; the app's figures are the
same on both cores to 0.002 s/d. The one of 18:00 ends with twenty seconds
in which neither core gives a figure, and the test, which asks for one at
the end, fails on both. Followed second by second, it reads alike on both
but where 1.2 says it should differ: after the sound drops out at 98 s,
the old core locked onto noise at 72,000 bph for ten seconds; 1.2 stayed at
21,600 and read again by 104 s (#2801, #2330).

A device test, `BridgeTest.aMicrophonesBlocksReadAndAStallIsABreak`, failed
once while this PC was building the bridge for those checks: its blocks
come at a microphone's pace on the wall clock, and blocks sent late
shortened its two-second stall to 1.9 s. It passed alone, and in the whole
suite run again with nothing else running.

### 108. Stop With No Beat

Open Timegrapher 1.2's Stop With No Beat (#1934), as its desktop app has
it: a microphone's take stops by itself, as Stop stops it, once no beat has
been heard for the minutes set, so a take left running after the watch has
stopped doesn't record hours of nothing. It is on to begin with, at ten
minutes, and can be set from ten to sixty: core's
`power_reserve::NO_BEAT_STOP_DEFAULT_MIN` and `NO_BEAT_STOP_MIN`, a pick
kept within them by its `no_beat_stop_min`. The rule is core's, the Power
Reserve Test's own (`Heard::stopped_after`), its beats read at one held
rate (`TestRate`), so Auto letting go of its lock as the watch stops
doesn't read them afresh at another rate. It never stops a take before a
first beat, and its silence is of sound listened to: a break is not
counted.

The bridge follows it as the desktop's `no_beat_follow` does, once a
second of sound, and only for a microphone's take with no Positions Test;
a file played, the demo watch and a take opened are never stopped. It says
so in two places: in the meter, which the engine reads every second on
screen or off, and in core's words (`no_beat_stop_text`, with `ago_words`
for when the last beat was heard, by the tablet's clock and time zone),
"Stopped listening. No beat heard since 6 Dec 12:42." The engine then
stops the take as Stop does: its files finished, kept as asked, the
foreground service let go. The status line gives the words after whether
the take was kept, in the place of the facts about what was heard, with
no failure's mark, and a tap puts them away. Settings > Test Period has
its switch and minutes, under Test Length, with the desktop's captions.
Changed while a take listens, it applies to that take.

So a test can stand in for the microphone, the engine reads one through
`SoundCapture`, which `MicCapture` implements, made by
`Engine.microphoneOf`.

Also in the README: a take that a build from before 66c663d could not
stop has no mark saying it is to be kept, and goes at the next Listen.
The tablet's 9 h 22 m take of 2026-12-06 was one; its mark was written by
hand before the bench build was installed, and the app kept it at start.

Tests: bridge `no_beat` (fails with `follow_no_beat` taken out). A watch
heard for 30 s, then the faint hiss of one stopped: the take is to stop
between 599.9 and 601.1 s after the watch stopped, never while it beats,
with core's sentence. No first beat: no stop in eleven minutes. Three
minutes asked: ten. Off, then switched on part way: it stops at once. A
Positions Test and a file: never. Bridge unit test
`sources::the_meter_says_a_take_is_to_stop_for_no_beat`. Device:
`NoBeatStopTest` (core's minutes and the default; the setting reaching a
microphone's session through JNI), `StatusBarTest.aTakeStoppedForNoBeatSaysWhyInFull`,
and `NoBeatStopTest.aWatchThatStopsHasItsTakeStoppedAndKept`: a stand-in
microphone plays the demo watch for 30 s and then a hiss, through the
engine's whole microphone path. Core refuses a microphone faster than real
time (`capture::FAST_INPUT_AHEAD_S`), so that test takes ten and a half
minutes and runs only when asked for (`-e long true`). Run on the
emulator on 2026-12-06, it passed in 633 s.

### 109. What is picked on an opened take's Calibre card stays with that take

This amends 85. A beat rate picked on the Calibre card for a take opened
from Takes moved Settings' own beat rate too, so the next Listen started
at it. On the tablet on 2026-12-06, 25,200 was picked for a four-hour take
opened again, and the next take started at 25,200, not its calibre's
21,600. The owner was asked "Should a beat rate picked on an opened take
stay with that take only?" and answered "Yes, that take only" (relayed by
the review session, 2026-12-06).

So it is done as the desktop app does it. That app sets a microphone's
watch aside the first time a recording is opened over it
(`keep_mic_setup`: its watch, calibre, escapement, lift, beat rate and
position) and puts it back at the next Listen (`start_microphone`), so
what is changed for the opened take stays with that take. The Calibre
card's calibre, beat rate and lift, picked or typed, are now the opened
take's own: it is read again with each, as 85 and 106 have it, and
Settings are left as they were. The calibre and lift follow the rate
under the one rule, as the desktop's setup holds all three. On any other
take the card is Settings', as before. Settings > Watch is not changed by
this: a change there is Settings', and still reads the take on the bench
again (85).

Test: `OpenedTakeTest.whatIsPickedOnAnOpenedTakeStaysWithThatTake`
(device). Settings name a Seiko NH35A; a take of 21,600 is opened; 18,000,
50° and an Omega 2500 are picked on it, and it is read again with each.
Settings still name the NH35A at its own rate and lift, and the next
Listen (the demo watch) starts as an NH35A at 21,600. With the picks going
to Settings as before, it fails at Settings' rate.
`OpenedTakeTest.aLiftPickedReReadsAnOpenedTakeWithItsOwnCalibreAndRate`
now picks its lift the card's way.

### 110. A break is not counted as silence by Stop With No Beat

The review of fab6d0d (108) found that a break in the sound counted as
silence, though 108 said it didn't. The bridge passed no
`listened_from_s` to core's `Heard::stopped_after`, where the desktop
passes the second listening last started again (`resumed_s`). A break
moves the take's clock on by the time it lost (`skip`), so after a long
stall the quiet seconds as the sound came back made the take due: in the
review's experiment, 30 s of watch, an input stalled for 660 s and 5 s of
hiss stopped the take 0.3 s into the watch heard again. The silence is now
counted from where the newest break ends, the end of the last stretch
skipped for one; a beat after it counts from the beat, as core's rule
takes the later of the two.

Test: `no_beat::a_break_is_not_counted_as_silence`, the experiment's shape.
It keeps listening, where with no `listened_from_s` it said "Stopped
listening. No beat heard since …" as the watch came back.

### 111. The beat rate heard, under the Rate figure

Open Timegrapher 1.2 gives the beat rate heard where a rate is set
(#2223): "Heard 21601 bph · +1 bph" under the Rate figure, its short form
"Heard 21601 bph" where that does not fit, and core's sentence, "Beat rate
heard: 21601 ± 1 bph, from the same beats as the rate. 1 bph above the
21600 bph set.", in the figure's hover. All three are core's
(`figure_text::heard_line_text`, `heard_line_short`, `heard_hover_text`),
given only where the reading has a rate set (`bph_set`) and a beat rate
heard (`measured`), as the desktop's `heard_texts` gives them; on Auto the
Calibre card already gives the rate found. The bridge sends them with the
Rate card. The app draws the first that fits in the card's lower row, the
sparkline beside it, never at a smaller size, as the desktop places it
(`heard_line`), and the sentence is among the figure's own words, which
pressing the figure shows. In a narrow card the short form may not fit
either, and the sentence alone is there.

Also pinned: a watch read at a beat rate it does not beat at gives no rate
and names the rate heard (#2338, #2656), as the core pinned before already
did: the status line's "21600 bph heard", "The beat rate set differs from
the 21600 bph heard." The desktop's cards say the same in 1.2, so nothing
changes there.

Tests: `synthetic::the_rate_card_gives_the_beat_rate_heard_where_a_rate_is_set`
(a 21,600 watch at +5 s/d read with 21,600 set gives "Heard 21601 bph · +1
bph", its short form and its sentence, and nothing on Auto; it fails
without the bridge's texts),
`synthetic::a_watch_read_at_another_rate_gives_no_rate_and_names_the_rate_heard`,
`CardsFitTest.theBeatRateHeardIsUnderTheFigureAndInItsWords` and
`CardsFitTest.theHeardLineIsTheFirstFormThatFits` (device).

### 112. A typed beat rate is refused in the app's words and heads the menu

Open Timegrapher 1.2 takes any whole beat rate from 12,000 to 72,000
typed in (#2224), by core's rule (`input_domain::bph_text`), which the
Calibre card's Other… box already used. Two things change with 1.2. A rate
refused now gives the app's own words, "Beat rate: a whole number, 12000
to 72000 bph" (`bph_refused_text`, short enough for a status line), as the
desktop app refuses it, not the command line's sentence. And a rate typed
off the standard ones heads the beat rate menu, so the rate in use is
ticked there, as the desktop's menu has it (`bph_choices` with
`typed_first`); before, no item was ticked. The menu follows the rate
given by hand, not a calibre's own.

Tests: `catalog::a_typed_beat_rate_is_read_or_refused_in_the_apps_words`
(bridge; fails with core's error kept), and
`RateMenuTest.aRateTypedOffTheStandardOnesHeadsTheList` (unit).

### 113. Position Names

Open Timegrapher 1.2's Position Names (#1994): a setting, in Settings >
Watch, of core's four ways of naming the positions: Crown (Crown Up, CU,
the default and the names the app has always shown), Hour Up (3H,
Witschi's), Hour Down (9D, the hour at the bottom) and Pendant (PU). Each
choice's example is core's (`PositionNames::example`), and the caption is
the desktop app's.

Every name is core's. The bridge takes the choice with the take, and from
the setting as it changes: the Positions Test's titles, buttons, chips and
status are written with `short_in` and `words_in`, as the desktop's test
writes its own; the strip's marks with `label_in`; the reports pass the
names to core (`csv_report::Head`, `text_report::Header`). The pane's
rows, notes, facts, lines and comparison are written with Crown's labels
and renamed on their way out by core's `PositionNames::rename`, which core
keeps for the lines under a table. Each position in core's info carries
all four namings, so the Position card, the Settings position menu and the
Takes list show the choice too. The codes the app keeps and matches
positions by (`DU`, `CU`) stay whichever is chosen, as saved takes do.

The rest of U4 needed nothing new, as 1.2 brings it: each position's ± in
the table and on its line (#2893), the largest beat error with its ± and
position (#2364), and the CSV's standard error column for each figure
(#2851), which the test below pins. Restart after a test's last position
(#3012) is not built: the desktop's resumes the take, which this app
cannot do, so a test that ends still stops listening; the README says so.

Tests: `positions::the_positions_are_named_as_chosen_everywhere` (bridge:
a whole test in Hour Up, its status, banner and chips while it settles,
then the rows, facts, lines, strip marks, text report and CSV, checked
against core's own names, the codes unchanged, no Crown label left, and
the CSV's head with its three standard error columns and Dial Up's
standard errors), and `PositionNamesTest` (device: core's four namings and
examples; the Position card in Hour Up; a test started in Hour Up and
renamed to Crown as it runs).

### 114. A change in Settings leaves an opened take alone

This amends 85 and 109. With a take opened from Takes on the bench, a
calibre, beat rate or lift changed in Settings > Watch read that take
again with the change (85), though 109 made the same change on the
Calibre card the take's own. Settings are for the next Listen, as the
desktop's watch set aside while a recording is open is. The owner was
asked "Should changing the watch in Settings leave an opened take alone?"
and answered "Yes" (relayed by the review session, 2026-12-06). So a
change there now changes Settings alone: the opened take is not read
again and reads on with its own, and the next Listen starts from Settings.
A take of this app's own on the bench, heard here and stopped, is still
read again with Settings' change, as 85 has it.

Test: `OpenedTakeTest.aChangeInSettingsLeavesAnOpenedTakeAlone` (device).
A take of 21,600 with no calibre is opened; Settings are changed to an
Omega 8500, 18,000 and 50°. Two seconds on, the take still reads with no
calibre, at 21,600 and its own lift, and is not being read again; the
next Listen (the demo watch) is an Omega 8500 at 18,000 and 50°. With
the rate going to the take as before, it fails at the take's rate.

### 115. The session names the Positions pane it gives out

The review of afa4840 (113) found that the pane's doc was renamed in the
JNI call that hands it to the app, and that the bridge's test renamed it
the same way itself. So the renaming could have been taken out of the
JNI with every host test still passing, and the device test looked at the
Position card and the status, not the pane's rows. The session now names
the doc wherever it gives it out, the test's and a kept test's
(`positions_doc`) and a take's own table as built off the lock
(`take_table_doc`, which `put_take_table` hands back), and the JNI gives
what the session gives. The getter the JNI read the names by is gone.

Tests: `positions::the_positions_are_named_as_chosen_everywhere` now reads
the pane as the app does, and fails with the session's naming taken out;
`positions::a_takes_own_table_names_its_positions_as_chosen` (new) builds
a take's own table off the lock in Hour Up, and fails with
`take_table_doc`'s naming taken out.

### 116. A take read again keeps the take on show on the strip

The review of 9c7202a found that while an opened take was read whole
again (106), the strip drew nothing until the read was made. The length
the snapshot gave, which the strip's and the charts' time go by, was how
far the read had got, though the engine on show was still the take read
before: a strip at 0:05 of a 0:40 take shows none of its beats. Read whole
again, the length given is now the take on show's, so the strip and the
charts stay as they were until the new read is made, and how far the read
has got is given beside it, for the Listen card. A take first read whole,
with nothing on show yet, still gives how far its read has got as its
length.

Tests: `synthetic::a_take_read_again_keeps_the_take_on_show_on_the_strip`:
a take first read whole gives 3 s, 3 s in; opened and read again, 5 s in,
it gives the take's 40 s with its strip's beats, and "0:05" read. With the
length the read's as before, it fails at 5 s.
`ListenWordsTest.aTakeReadAgainSaysHowFarTheReadHasGot` (unit): the Listen
card says "0:05" read, not the take's "0:40", and fails with the card going
by the length alone.

### 117. The source's address moves with the owner's account

The owner renamed the GitHub account the source is published under, so
that the address names no one (relayed by the review session,
2026-12-06). The source is now at
<https://github.com/sitrelltech/tablet-timegrapher>: About's Source row
(`sourceUrl` in `app/build.gradle.kts`), NOTICE.md and the README name it,
and the checkout's `origin` points there. GitHub sends the old address on
only until another account takes the old name, so a copy built before this
may name an address that no longer leads here. 32 names the new address
too: what it says, where the source is published, still holds.

### 118. A take read again says afresh which side's unlock is the earlier

On the Fire, a 4 h 23 m take was opened on Auto, which found 25,200, and
then given 25,200, which read it whole again (106). The cards gave the
same figures after as before, but on the strip's faded earlier page the
Tick and Tock rows, together before, stood apart up to a jump in the
trace. They looked about 12 ms apart, because the trace lay at the edge of the
±10 ms paper and one row had crossed it before the other. The review
pointed at what the read again began afresh: the anchor, the strip, the
last reading and the notices, but not what the read before had said of
which side's unlock comes the earlier (`sides`, and the `tick_ahead` it
sets), by which the rows at the unlock are moved (102).

Core names the sides of each read afresh, Tick the side that starts the
take's beat error positive, and across a break where it cannot tell them
apart it names them by the beat count alone, as on that take ("sides named
by count"). So a read again can name them the other way round, and the
read before's word is then of the other side. It was kept and said again
at the rate picked, and the read again's one closing reading could not
turn it round: the rows at the unlock stood the wrong way round, the
unlock's lead added to the drop's beat error where it should be taken from
it, while the card gave the unlock's. A read again now begins this afresh
too, and its own readings say it, as for a take first opened.

It was not what the Fire showed. Read again at 25,200 on the Fire with
this in, that take draws the same strip as before, pixel for pixel. What
differs between its two reads is core's beats: read at a set 25,200, the
stretch before the jump at 4:22:54 reads otherwise than on Auto, its Tock
beats scattered and their row drifting from the Tick's, while the cards
give the same figures. The strip draws core's good beats as they are. The
reset stands for the case its test shows, a read again that names the
sides the other way round. Why core's two reads differ there, which
comparing their beats would show, is left open.

Test: `synthetic::a_take_read_again_says_afresh_which_sides_unlock_is_the_earlier`:
a watch with one side's unlock 3 ms early is opened, given a rate, and read
again as the same watch with the other side's drop the late one, which
core names the other way round. Read again, its rows at the unlock stand
3.39 ms apart the Tock's way, as its unlock's beat error and the take
opened straight have them. With the reset taken out they stand 2.60 ms
apart the Tick's way, as the read before said.

### 119. Save Every Take

The owner is moving to a signed release of the app under its own ID, and
the copy on the Fire under the old ID holds about twenty takes, 5 GB of
them; Save a Copy, one take at a time through the picker, is too slow for
that (relayed by the review session, 2026-12-06). Save Every Take, at the
top of the Takes pane, writes every kept take as a zip of its own, in Save
a Copy's form, into a folder picked through Android's own picker: one
take after another, the pane saying how far it has got ("Saving 3 of
19…"), and at the end how many were saved and, by name, any that were not
and why. A zip that fails part way is taken away again, and the takes
after it are still saved. It packs as Share and Save a Copy do, one at a
time and not while one of a take's hours is being kept as FLAC (49 and
54), and like Save a Copy it writes straight into the place picked, with
nothing in the cache (93). It is not offered while a take is heard. The
zip writer the three share moved out of the bench's state into
`core/TakeZips.kt`, unchanged.

Tests: `TakeTransferTest.everyTakeIsSavedAsAZipOfItsOwn` (device): a take
of two hours kept as FLAC and one of one hour are each saved as a zip
holding their folder and nothing else, every file byte for byte.
`TakeTransferTest.aTakeThatCannotBeSavedIsSaidAndTheOthersAreSaved`: a zip
that breaks part way ("No space left on device") is said by name and
taken away, and the next take is saved; with the zip not taken away, it
fails. `PackingTest` (Share and Save a Copy) passes as before.

### 120. Import Takes

The other half of moving the owner's takes into the release (119): Import
Takes, beside Save Every Take, takes in zips picked through Android's own
picker, one or many at once, each a take of its own in Takes under its
folder's name, the pane saying how far it has got ("Importing 3 of 19…")
and at the end how many came in and, by name, any that did not and why.
It takes in Save a Copy's form and only that: one folder of the take's
files, nothing within it, nothing beside it, and no name that leads out
of it. Each zip is unpacked beside Takes, in `files/importing`, so a take
part read is never listed; it is checked as core reads a take, by the
bridge's `catalog::check_take`: a `session.json` that reads as a take's,
with its sample rate and the hours of its sound, and every hour it lists
there and readable by core (`audio::info`), an hour kept as FLAC read as
its FLAC (`audio::kept_path`). Only then is it moved into Takes, whole.
Left out, each in words: a take whose folder is already in Takes (asked
before anything is written), one there is no room for by Listen's rule
(53, from the zip's size before it is read, and again every 8 MB as it is
written), a damaged zip (a file whose check does not match, or one cut
short), and one not in that form. A zip cut short between two of its
files reads to Java as a whole zip of fewer files, so the zip's end
record, which lists them all, is looked for at its end and must list as
many as were read. An hour that comes in as a WAV is kept as FLAC
afterwards, as a take's last hour is after Stop (49). It is not offered
while a take is heard, and one transfer runs at a time, with Share's.

Tests: `TakeZipsTest` (unit): a take's folder written and taken in again
comes back byte for byte; a zip cut between two files, where its list of
files begins, by one byte, or within a file is refused, the first three
as cut short (with the end record not looked at, the first is taken in);
a byte changed is refused by the file's check; folders within or beside
the take's folder, names leading out of it and a name Android refuses
are refused; what is not a zip holds no take; a folder already in Takes
is refused before anything is written; it stops where room runs out.
`synthetic::a_folder_is_taken_for_a_take_only_where_core_reads_one`
(bridge): a kept take passes, and one whose hour is listed as its WAV and
kept as FLAC; an hour missing or not sound, and a session.json that is
not JSON, not a take's, lists a name leading out, or is not there, are
each said. `TakeTransferTest.aTakeSavedAndImportedComesBackExactly`
(device): a take of two hours kept as FLAC, saved by Save Every Take and
imported again, comes back byte for byte, listed with both hours and its
42 s. `TakeTransferTest.importLeavesOutWhatIsNotATakeAndSaysWhy`: a take
already in Takes, a zip cut short, a take whose hour is missing, what is
not a zip and a zip of a terabyte are each left out with their words, and
nothing is added to Takes; with the bridge's check skipped, the take
missing its hour is taken in, and it fails.

### 121. A release signed with the owner's own key

The owner wants the app on the Fire as a release under its own ID, with
the takes of the copy under the old ID moved into it (119 and 120;
relayed by the review session, 2026-12-06). A release is signed with a
key of the owner's own: Android updates an app only with an APK signed by
the same key, so this key, and its password, are what every later
release under `com.sitrelltech.tablettimegrapher` needs, and losing
either ends updates under that ID. The key is the owner's to make and
keep: they make it in their own terminal, typing its password
themselves, and keep it outside the repository, backed up. The build
reads it through `keystore.properties` beside `settings.gradle.kts` (the
keystore's path, its alias and their passwords), which `.gitignore` keeps
out of git as it keeps every `*.jks` and `*.keystore`; without that file
the release is built unsigned, as before. The release is now shrunk by
R8 with the bench copy's rules, as a copy to hand on should run as the
bench copy does, and the version is 1.0.0, versionCode 1, the first
release. The bench and debug copies keep this computer's debug key: they
no longer install over a release of the same ID, so on a tablet with the
release one is built under an ID of its own (`-PapplicationId=...`).
About names the commit and the source's address, as before (32 and 117).

Checked: with no `keystore.properties`, `assembleRelease` gives
`app-release-unsigned.apk`, `com.sitrelltech.tablettimegrapher` 1.0.0
(1), shrunk, which `apksigner` finds unsigned. The signed build is
checked once the owner's key exists. No secret is in the tree: the
signing config holds only the names of what the file gives.

### 122. One comma before the Clock Error's units

Before any microphone had been heard, the caption under Settings >
Microphone > Input Clock > Clock Error read "How fast the clock of the
microphone Android picks runs, kept for the first one it picks,, in parts
per million": the words for that case ended in a comma, and the words
after them begin with one (seen on the Fire, 2026-12-06). The caption is
now made in `clockCaption`, and those words end without it.

Test: `ClockRowTest.captionPutsOneCommaBeforeTheUnits` (unit): the
caption's first sentence in each of its three cases (an input picked, the
microphone Android picked last, none heard yet), and no ",," in any;
before, it failed at the second comma.

### 123. A pop-up kept clear of the navigation bar

On the Fire a menu opened low in Settings ran under Android's navigation
bar, so that its last line could hardly be pressed (seen in a test build,
2026-12-06). Each pop-up was put where Compose puts one, against the
control that opened it and an offset from it, under it in every use here,
and nothing kept it on the screen but Android. Android 9 moves a pop-up
that runs past the screen only as far as the screen's edge, and for a
window drawn behind the bars, as this app's are, that edge is under the
navigation bar. Newer Android keeps a pop-up clear of the bars itself, as
the emulator's Android 16 does, which is why the emulator never showed it.

Now the menus, the words a press opens and the help of a "?" are placed
by the app. Each goes where it went before when it fits in the part of
its window that is not under the system bars, a cutout or the keyboard,
less 8 dp; when it does not, it opens as far above its control as it
would have been under it, and where there is no room there either, its
foot meets the foot of that part. It keeps inside the sides too. The
insets are read as it is placed, so it moves when they change.

Tests: `PopupPlacingTest` (unit): the rules, in the Fire's pixels.
`MenuOnScreenTest` (device): a menu of six lines opened from a control at
the foot of the bench's window, and at the foot of a sheet, asks for a
place wholly above its control and the navigation bar, and lies there on
the screen; one with room under its control opens where it always did.
Before, the two at the foot asked for a place running about 500 px past
the foot of what is visible, which the emulator moved back itself, and
they failed.

Seen on the Fire the same night, in a test copy of this build. In
Settings the Position menu, which would have run 74 px under the bar,
opened above its control and ended just over it; the Beat Rate menu, too
tall for either side, ended 12 px above the bar; and the bench's Average
Over menu, with room under its control, opened under it as before.

### 124. Release 1.0.1

The second release, 1.0.1 with versionCode 2, is 1.0.0 with 122 and 123:
one comma before the Clock Error's units, and pop-ups kept clear of the
navigation bar. Each release needs a higher versionCode than the one
before (121), and only the last number of the version rises, as it
brings fixes and nothing new. The version is read by About, and written
under a report and into each take's record of the software that made it.

Nothing to test beyond what 122 and 123 test: the release is checked
on the Fire, with the owner's key's certificate.

### 125. A microphone's silence timed by the clock Android does not set

The outside review of 2026-12-06 (T05-10 and LT09) found that the watch
for a microphone that stops sending sound (70) was timed by the wall
clock, which steps when the tablet's time is set from the network (9,
51). A step back put the notice off by as long as the step; a step on of
5 s or more could show it for a moment while sound still came. It is now
timed by `SystemClock.elapsedRealtime`, which Android never sets and which
counts the tablet's sleep: the clock the bridge stamps the sound by (51).

No test: the watch is told the time by its caller, and `StallWatchTest`
holds its rule; a test cannot set the tablet's clock to show the
difference. The look at the room in the same loop is timed the same way,
and is left with the review's other findings about keeping takes.

### 126. A file for Play a File is copied in on its own

A file picked for Play a File is copied into the app's cache and played
from there. The outside review of 2026-12-06 (T05-14 and L02-14) found
three slips in that copy. The folder was emptied before the new copy was
made, so a pick that failed (a file that could not be read) left Play a
File on a file deleted, and the next Listen failed. Two files picked one
after the other were copied into the same folder at once, each emptying
it for the other. And the file's name was asked of its provider outside
the guard, so a provider that refused threw, and the app ended.

Each pick is now copied into a folder of its own, one at a time; the
folders before it go once the copy is whole, all but the one picked
last, which may be playing. A pick that fails leaves Play a File as it
was and says why, as does a provider that refuses to name the file. A
name that is empty or only dots, which would name the copy's folder or
the one above it, is copied in as recording.wav.

Tests: `PlayFileImportTest` (device): a pick that fails leaves the file
there was in place (before, it was deleted), and a provider that refuses
to name the file (the contacts, which the app may not read) is said
(before, the app ended). `PlayNameTest` (unit): a name of dots or none.

### 127. A positions table asked for as a fetch ends is fetched

The outside review of 2026-12-06 (T05-09 and L02-07) found that a fetch
of the take's positions table could be asked for and lost. The poll
looked whether a fetch ran and, if one did, set a flag for it to go once
more; the fetch looked at the flag before it ended. Asked for between
that look and its end, the fetch never went. After Stop the poll asks
once, so the pane could keep the last table heard rather than the
stopped take's (50).

Each take now has one job that fetches its table, one fetch at a time,
and the poll asks it through a channel that keeps one request: asked for
while a fetch runs, the next goes as that one ends, whenever the request
came. Closing the take ends the job, as it ended the fetch (84).

No test: the window is the moment between the fetch's last look and its
end, which no test can land in at will. `EngineTest` and the positions
device tests pass as before.

### 128. A microphone's silence is not said once its take has stopped

The outside review of 2026-12-06 (T05-17) found that the line saying a
microphone has sent no sound (70) was taken back only while the take
listened. A take stopped while it showed kept "The take goes on when it
comes back." after Stop, in place of the stopped take's own words (Take
Kept or Not Kept, its signal and source), until the line was tapped or
the next take started. Stop now takes it back as the take ends; any
other problem on the line stays.

Test: `EngineTest.aMicrophonesSilenceIsNotSaidOnceItsTakeHasStopped`
(device): a stand-in microphone gives a second of core's synthetic
watch, then nothing; once the silence is said, the take is stopped.
Before the change the line still said it once stopped; it now says
nothing of it.

### 129. Stop wakes a read held by a silent microphone at once

The outside review of 2026-12-06 (L02-03 and t06-stop-read-race) found
that Stop, on a microphone that had stopped sending sound with no error
(70), took 2 s longer than it needed. Stop told the reader to end and
waited up to 2 s for it, but the reader sat in a read that only letting
the microphone go would wake, and that came after the wait; the bench
said Stopping meanwhile. Nothing was lost. Stop now stops the microphone
first, which wakes the read, then waits for the reader and lets the
microphone go, as before.

No test: it needs a microphone that stops sending with no error, which
the emulator's does not do on cue, and a stand-in for the microphone has
no read of Android's to wake.

### 130. A microphone's report for a take gone reaches no other

The outside review of 2026-12-06 (t06-stale-routing-callback) found that
Android's report of the microphone a take is heard from (68) or moved to
(69) could reach a take after it. Android queues the report on the main
thread, and letting the microphone go does not take back one already
queued; the engine gave it to whichever take was on the bench, and the
app noted its microphone as the one last heard, and with a move set the
next take's clock correction aside where the two differ (74). It needed
the main thread held up through a whole Stop and the next Listen, so it
was unlikely. A take's reports now do nothing once that take has gone
from the bench.

Test: `EngineTest.aMoveReportedForATakeGoneReachesNoOther` (device): a
stand-in microphone's report of a move, made once its take was stopped
and another started. Before the change the app was told of the move and
the new take broke there ("The sound now comes from …"); now neither.

### 131. Tones Found is read again once a take has stopped

The outside review of 2026-12-06 (t06-tones-refresh-on-stopping) found
that Settings read Tones Found again as a take stopped being heard,
which is at Stopping, before the take writes what it saw a last time at
Stop (59). A tone first seen in the sound the take finished with at
Stop, or a change in which tones are kept, was missing from the list
until the Microphone section was shown again. The list is now read again
once the take has stopped, or the bench is idle: when Forget may be
pressed, the same test.

No test: it needs a take that first sees a tone in the sound it finishes
with at Stop, which no stand-in gives on cue, for a change of when two
lines run.

### 132. A read of the microphone that gives nothing is not tried again at once

The outside review of 2026-12-06 (t06-read-zero-urgent-spin) found that
the microphone's reader, on a thread at Android's most urgent priority
for sound, had no case for a read that gives nothing: it read again at
once, and would have held a core of the tablet had Android gone on
giving nothing. Android gives nothing from a read that waits only as the
recording is stopped, which Stop now does first (129), so it has not
been seen. The reader now waits 5 ms before it reads again.

No test: a read of Android's cannot be made to give nothing on cue, and
a stand-in for the microphone has no read of Android's.

### 133. An effect Android leaves on is said to be on

The outside review of 2026-12-06 (t06-effects-off-unchecked) found that
the microphone's automatic gain, noise suppression and echo cancelling
were listed as switched off whatever Android answered when asked to
switch them off, and the Signal pane said so under Switched Off. An
effect is now listed there only where Android answered that it was
switched off and says it is off. One it leaves on, or one that throws
when asked to switch off once it has been handed over, is named on the
pane under Still On, and Switched Off then says Nothing rather than that
there was nothing to switch off.

No test: no tablet or emulator tried refuses to switch an effect off,
and a stand-in for Android's effects would hold only itself.

### 134. The Demo Watch's Rate says 0 s/d for none

The outside review of 2026-12-06 (t06-demo-zero-rate-sign) found that
the Demo Watch's Rate in Settings showed "+0 s/d" once zero was picked,
while its menu said "0 s/d". The field and its menu now write the rate
with one function, which writes zero with no sign, as it does a rate
that rounds to zero from below (−0.4 had come out "−0 s/d").

Test: `DemoRateTest` (unit): 0 gives "0 s/d", 5 gives "+5 s/d" and −5
gives "−5 s/d"; before the change the field gave "+0 s/d". −0.0, −0.4
and 0.4 give "0 s/d", and −0.6 "−1 s/d"; before the second change −0.0
and −0.4 gave "−0 s/d".

### 135. The test of the order of changes ends each round on a value of its own

The outside review of 2026-12-06 (T10-08) found that
`EngineTest.changesReachTheTakeInTheOrderTheyWereMade` (63) ended each
of its five rounds on 30 s, the value the round before left, and took a
second with no new snapshot as a round's end. A round none of whose
changes reached the take still found 30 s, and passed. The rounds now
end on 30 s and 10 s in turn, so the value left from the round before is
never the one looked for; and the engine is closed in a `finally`, where
a failed round left it running.

Test: the test itself (device), run against an engine made to drop
every change of Average Over after its first 400: before the change it
passed; it now fails at round 1, finding 30 s where 10 s was the last
change made.
### 136. The library is linked with the NDK the build pins

The outside review of 2026-12-06 (F7) found that the build's `cargoNdk`
task gave cargo-ndk no NDK, so it took the one `ANDROID_NDK_HOME` names in
the shell or, with none set, the newest NDK under the SDK: not always the
27.1 that `ndkVersion` pins for the rest of the build. This computer, with
27.0 and 27.1 installed, got 27.1 by luck. The task now gives cargo-ndk
`ANDROID_NDK_HOME` from the Android plugin's own NDK directory for
`ndkVersion`, asked for only as the task runs, so a build with
`-PskipCargo` still needs no NDK. Cargo does not see which NDK links the
library (the linker it is given is cargo-ndk itself), so a library linked
with another NDK is linked again only once the bridge changes.

No test: which NDK links the library is not anything the app's tests
can see. With `ANDROID_NDK_HOME` naming NDK 27.0 in the shell, cargo-ndk,
asked to say what it found (`-v`), found 27.0 before the change and 27.1
after it, and the library's own note of its NDK read r27 before and r27b
after.

### 137. The notices count core among the crates in the library

The outside review of 2026-12-06 (F12) found that THIRD-PARTY.txt, which
goes in every copy of the app, said 66 of the Rust crates it lists are in
the bridge's library, where 67 are: the count left out timegrapher-core,
which is listed with them and is in the library too. The count is now
made over every crate listed, and the file, written again, differs in
that figure alone.

No test: the file is written by `./gradlew :app:thirdPartyNotices`, and
the check each build makes holds it to the lock file and the classpath,
not to its words. Of the 78 crates it lists, 11 are marked build only:
67 are in the library, as it now says.

### 138. The clock test holds for whichever microphone Android routes to

The outside review of 2026-12-06 (T10-06) found that
`ClockByMicrophoneTest` checked that its take was routed to the device's
own microphone (a key starting "15:"), so on a device routed to a USB
microphone, whose key starts "11:" or "22:", it failed though the app was
right; and that it never let go of the engine it made. What it
tests holds for any microphone: a correction typed before any microphone
was known moves to the one routed, whichever it is. That check is gone,
and the engine is closed once the take has stopped, as other tests close
theirs.

Test: `ClockByMicrophoneTest` (device), on the emulator, where it passed
before the change and passes after it; a device routed to a USB
microphone, where it failed, is not run here.

### 139. A microphone's test waits for its first figure, and leaves no files

The outside review of 2026-12-06 (T10-10) found that
`BridgeTest.aMicrophonesBlocksReadAndAStallIsABreak` read the Rate card
once, straight after 14 s of sound pushed at a microphone's pace. The
first figure comes after about 10 s of sound and may trail it by a read
or two, so the margin was a few seconds on the emulator and might be
none on a slower device. The figure is now waited for, up to 1.5 s,
inside the two-second stall that follows, and the rest of the stall then
passes, so the sound stops for as long as before. And the files the
microphone tests write in the app's cache were left behind: that test's
takes when it failed, and the steady-tone test's takes and file of tones
always. Each is now taken away in a finally block, as well as cleared
before the test.

Test: `BridgeTest` (device), on the emulator, where it passed before the
change and passes after it; a device slow enough to fail it is not run
here.
### 140. A trend read again goes on at the step it had reached

The trend over a whole take is kept in at most 600 points, a step apart,
the step doubling as the take grows (30). The outside review of
2026-12-06 (T01 S01) found that a trend read again after a change
(Average Over, the beat rate, the lift angle, the calibre or the clock
correction) began its step again at a second. The readings before the
change stood a step apart as they had, but those heard after it were kept
a second apart, closer than the rest, until the step had grown back:
about 40 minutes on a take of four hours. Nothing was lost; the Charts
drew the stretch after a change denser than the rest. The read now gives
the step a trend kept while listening reaches over its seconds, and the
trend goes on at it.

Test: `trend::a_long_take_read_again_keeps_its_trends_step` (bridge): 13
minutes heard, which the trend keeps 2 s apart, Average Over changed, the
trend read again and a minute more heard. Before the change the readings
since were kept 1 s apart; they are now 2 s apart, as before it.

### 141. A beat rate, lift angle or calibre picked again as it stands reads nothing again

A clock correction or Average Over set to what it already is leaves the
take alone (63). The outside review of 2026-12-06 (T01 S10) found that a
beat rate, lift angle or calibre picked again as it stood did not: the
take's trend was read again in the background, its cards and its table
of positions too (the table's key counts each change), and while
listening its session.json was written again. It is now left alone when
the rate, the lift and the calibre given are those already given. The
review's other half, that a calibre's escape teeth are not passed on, is
left: core uses them only in its search for periods over a whole
analysis, which the review's checker found nothing here uses.

Test: `trend::the_same_rate_lift_or_calibre_again_reads_nothing_again`
(bridge): a minute heard, then each of a beat rate, a lift angle and a
calibre picked, the trend read again, and the same picked again. Before
the change the same rate picked again left the trend behind again; it
now stays as read, and a new rate still reads it again.

### 142. A take whose analysis fails, or whose input goes without its End, ends

The outside review of 2026-12-06 (T02-2) found three ways the thread that
hands a take's sound to its session could stop and leave the take
Listening. A panic in the analysis was caught and said, but did not mark
the input ended; off screen the app reads only the meter, and stops a
take there when the meter says its input has ended (48), so a
microphone's take stayed Listening, the microphone and the notification
(91) held, until the app was looked at. A demo watch or a replay whose
thread failed went without its End: the thread left without a word, and
the take stood Listening with no sound coming, on screen too. And Stop's
last look at a microphone's queue went on giving sound to a session that
had failed.

A caught panic now marks the input ended; an input gone while Stop's flag
is down is said ("The input stopped unexpectedly.") and ended; and Stop's
last look gives nothing more once the session has failed. Stop raises its
flag before it closes a microphone's queue, so its own close is not taken
for an input gone. A panic cannot be made in a test without a hook in the
analysis: that part was checked by reading.

Test: `sources::tests::an_input_gone_without_its_end_ends_the_take_as_failed`
(bridge): a worker whose input has gone with no End. Before the change
the meter did not say the take had ended, and nothing was said; it now
says both, and a microphone's Stop is still no failure. For that last,
the microphone's worker is first given a block and left a moment, so
that it sees Stop's close in its receive, where the flag is looked at:
stopped at once, it left at the top of its loop and the check held
nothing (the review found it passing with the flag's test taken out).

### 143. A take whose thread cannot be started fails to start

The outside review of 2026-12-06 (T02-8) found that the thread that hands
a microphone's, a file's or the demo watch's sound to its session was
started with its failure dropped. Had Android refused it a thread, the
start went on as if all were well: the bench stood Listening with no
level, no figures and nothing said, a microphone's sound let go as it
came. The start now fails with the reason, and the app's failed start
(83) says it and puts the bench back.

No test: it needs the system to refuse a thread, which on Android means
the app is already in trouble.

### 144. Text from the app that cannot be read ends the call

The outside review of 2026-12-06 (T02-9) found that the bridge took any
text the app gives it (a path, a calibre's name, the session's settings)
as empty when the Java runtime could not give it, and went on: a call
could act on a path or a name of none, or call into the runtime again
with its error still pending. Such text now ends the call with the
reason, as the bridge's other failures do, and an error the runtime has
already raised stands.

No test: the app's text is never null (`Native`'s parameters cannot be),
so the one way left is the runtime failing to copy a short string, out of
memory.

### 145. The session's stop on being dropped, which never ran, is gone

The outside review of 2026-12-06 (T02-10) found that the bridge's
session raised its stop flag as it was dropped. It is dropped only once
every thread holding it has ended, the threads that read the flag among
them, so the flag was raised for no one. Nothing relied on it: the app's
close stops a session before it lets it go. It is gone.

The review's other half, that Stop raises its flag before it closes a
microphone's queue, stays: a thread that finds its queue closed with the
flag down takes its input to have gone (142), so the flag comes first.

No test: nothing that runs has changed.

### 146. The thread that feeds a take stores its count of passes while it holds the session

The app draws the screen again when the bridge's count of passes moves.
The outside review of 2026-12-06 (L02-11) found that the thread feeding a
take stored the count, with whether the input has ended and whether Stop
With No Beat is due, after it had let the session go, where a setting
changed and the trend's read store theirs while they hold it. A trend
read put in between could have its count set back, and the screen miss
it until the next block came, a tenth of a second later, or longer while
no sound came. They are now stored while the session is held.

No test: the count goes back only when the trend's thread stores in the
few instructions between the feed letting the session go and its own
store, which no test can time.

### 147. A stale read of the trend's last minutes stops

A trend read again after a change is read off the session's lock, on a
copy of the engine: its last five minutes first, then the whole take
(30). A newer change makes a read in hand stale, and nothing of it is
put. The outside review of 2026-12-06 (L01 LT03) found that the read of
the whole take stopped then, but the read of the last five minutes did
not: it read its 300 readings to the end, for none to be put. It now
stops too. A read for a take let go is still stopped just after its last
minutes, as before. The review's other half, that the copy of the engine
is made under the lock and grows with the take, would need a change in
core, and is left.

Test: `session::tests::a_stale_read_of_the_trend_reads_nothing_of_its_last_minutes`
(bridge): a read taken, then another change made. Before the change the
stale read still read its last minutes; it now reads none of them.

### 148. A test that the last minutes read again leave a break out

A trend read again leaves a break out of both its reads: the whole
take's, and the last five minutes' that the sparklines and the strip's
lines draw (87). The review of e6fac17 (87) found the second untested:
the test there looks only at the whole take's trend, and its break of ten
minutes leaves no beats within reach of the last minutes, so it passed
with their exclusion taken out. A test now covers it; the code is
unchanged.

Test: `snapshot_parts::the_last_minutes_read_again_read_nothing_in_a_break`
(bridge): 40 s with a break of 20 s at 30 s, Average Over changed and the
trend read again. With the exclusion taken out the last minutes held a
reading at each second from 31 to 48 s, read from the beats before the
break; with it they hold none.

### 149. Beats put back from before a change of rate say afresh which side's unlock is the earlier

When a new beat rate starts core's beats again, the bridge lets go of
what the readings had said of which side's unlock comes the earlier, by
which the strip's rows at the unlock are moved (102, 118): the new beats'
readings say it afresh. Core holds the reading from before such a change
for ten minutes of sound, and puts it back whole when the rate is set
back to one it stands under. The review of f533ec9 (88) found that the
bridge kept the sides then. Those are other beats than the ones the
readings since were read from, which may have said the other way, and a
stopped take's one closing reading could not turn that round: the rows at
the unlock would stand the wrong way round. The bridge now lets it go too
when core puts the held beats back, seen by the number core gives its
beats, which changes whenever they do (`beats_gen`).

Test: `session::tests::beats_put_back_say_afresh_which_sides_unlock_is_the_earlier`
(bridge): a watch with one side's unlock a millisecond early, stopped on
Auto; 21,600 set, which begins its beats again; the sides then said the
other way, as readings at that rate might; and Auto again, which puts the
held beats back. Before the change the sides stayed as said at 21,600;
they now follow the closing reading's.
### 150. Keeping as FLAC is asked for once a take is over

The outside review of 2026-12-06 (T05-03 and L02-09) found that a kept
take's last hour could stay a WAV after its Stop. Keeping as FLAC (49) was
asked for in what is done after Stop, which runs while the take still
counts as open, so that its folder is left alone as it moves into Takes;
and keeping gives up while a take is open. It lost that race only when
the Stop's own thread was held up there, but then the hour, about 345 MB
at 48 kHz, stayed a WAV until the next Stop, Share, Save a Copy, Delete
or start of the app. Keeping is now asked for once the take is over: no
longer open, and stopped, or its start given up. The move into Takes is
still made while the take counts as open.

Test: `KeptTakeTest.aTakeKeptAtItsStopHasItsLastHourKeptAsFlac` (device):
a take from a stand-in microphone, kept by Keep Each Take, its Stop held
two seconds once the take is kept. Its hour is kept as FLAC; before the
change it stayed a WAV, every time.

### 151. Save keeps a stopped take in its turn, and as FLAC

The outside review of 2026-12-06 (T05-04, T03-4, LT13 and L02-02) found
two slips in Save. A take saved after its Stop was moved into Takes, but
keeping as FLAC was not asked for again: it had run at the Stop, while
the take was still in the scratch folder, so the take's last hour stayed
a WAV until something else asked, against 49. And Save moved the take
outside the engine's turn, by the phase as it was pressed: pressed while
a Stop finished, once the Stop had passed the take over as not kept, it
moved nothing, and the take stayed in the scratch folder, marked to keep,
until the next Listen or start of the app, while the bench said it was
kept.

Save still marks the take at once. Then, in its turn with the take's
start and Stop (under the engine's lock), it moves a stopped take into
Takes and asks for its hours to be kept as FLAC; pressed while the take
stops, it waits for the Stop to finish.

Tests: `KeptTakeTest` (device), a take from a stand-in microphone with
Keep Each Take off. `aTakeSavedAfterItsStopHasItsLastHourKeptAsFlac`:
saved after its Stop, its hour is kept as FLAC; before the change it
stayed a WAV. `aTakeSavedWhileItStopsIsKept`: saved while its Stop is
held 1.5 s once it has passed the take over, it is in Takes within 10 s
of the Stop; before the change it stayed behind.

### 152. The tidy at the app's start takes its turn, and Listen says a take it keeps

The outside review of 2026-12-06 (T05-07) found that the tidy of the
scratch folder as the app starts, which keeps a take the app could not
stop, ran outside the engine's turn, so a Listen just after the app
started could tidy at the same time. Nothing could be lost: core mends a
take's record in one step, and only one of the two moves a take. But the
take could then be kept by Listen's tidy, which said nothing, where the
start's says so. The start's tidy now takes its turn under the engine's
lock, as Listen's does, and Listen says a take it keeps in the start's
words, before the room it warns of, if any.

Test: `ScratchTakesTest.aTakeKeptAtListenIsSaid` (device): a take to keep
left in the scratch folder once the start has tidied, then a microphone
Listen. It is kept and said; before the change it was kept, and nothing
said.

### 153. Save says a folder it can't mark or read, rather than end the app

The outside review of 2026-12-06 (T05-06) found that Save's mark beside
the take's folder, and its look at where the folder is, could throw an
IOException that nothing caught, and the app would end. (The finding's
other half, a start that failed any other way, was 83.) Save now catches
it, says why on the status line, and leaves the take on the bench
unkept, so Save can be pressed again.

No test: the scratch folder is made again each time it is asked for, so a
test cannot make the mark or the look fail where Save makes them.

### 154. The room left for a take is looked at by the clock Android does not set

The outside review of 2026-12-06 (T05-10 and LT09) found that the look
at the room left for a microphone's take, made every 30 s while it is
heard (53), was timed by the wall clock, which steps when the tablet's
time is set from the network (9, 51). A step back put the next look off
by as long as the step, while the take went on filling the tablet. 125
moved the watch for a silent microphone, in the same loop, to
`SystemClock.elapsedRealtime`, and left this look; it is now timed by
that clock too. Its first look is still made as the take begins: the
time of the last look starts 30 s back, not at 0, which on that clock
would put the first look off for a take begun in the tablet's first
30 s.

No test: a test cannot set the tablet's clock (125). The first look made
at once is held by `EngineTest.aTakeIsStoppedWhenTheTabletIsNearlyFull`,
which waits only 10 s for the stop.

### 155. A start refused leaves the take beginning as it was asked for

The outside review of 2026-12-06 (T05-12) found that a start set the room
its take is looked at by (53), and Listen and Open set what the bench
says of the take (kept or not, opened from Takes), as they were asked
for, not in the start's turn. A start refused, as one asked for while
another begins is, still set them: Listen and Open pressed in the same
moment, before the screen showed Listen's take starting, could leave
Listen's microphone take listening with Open's room, none, so never
looked at as the tablet filled, and as not kept. Each is now set in the
start's turn, once it is the take beginning; a start refused leaves them
as they were.

Test: `NearlyFullTest.aStartRefusedLeavesTheTakeItsRoom` (device): a
start with no room left, held as it begins, and a second start with no
room to look at asked for meanwhile. The first take is stopped as nearly
full; before the change it ran on.

### 156. A take stopped for room is tested as finished and kept

The outside review of 2026-12-06 (T10-07) found that the device test of a
take stopped as the tablet fills said the take was kept as asked while it
could be finished, but ran the demo watch, which writes nothing, with
nothing done after Stop: it held the stop and its words, no more. A new
test runs a microphone's take, from a stand-in microphone, written into a
folder of its own with too little room left. It is stopped, says it was
stopped for room, and its folder, no longer recorded into and its record
written to its end, is handed to what is done after Stop, which keeps it
as asked. The older test's note now says what it holds. No code changed.

Listen's own refusal and warning for room (53 and 78) still have no test
of their own: they read the tablet's free room, which a test cannot set.
`RoomTest` holds the rule they reckon by.

Test: `NearlyFullTest.aMicrophonesTakeStoppedForRoomIsFinishedAndHandedOnToBeKept`
(device). It passed before too: it covers what had no test.

### 157. Keeping as FLAC's count of pauses has a test

The review session found, as it checked the outside review of
2026-12-06, that the count of pauses by which keeping as FLAC begun
before a take is heard never goes on after it (49) had no test of its
own. A new test catches keeping mid-hour in the first of two kept takes,
each holding its hour as a WAV, and pauses it: the hour under way is
finished, the second take is left a WAV, and is kept once keeping is
asked for again, as after the next Stop. No code changed.

Test: `FlacKeeperTest.keepingPausedMidHourGoesOnOnlyWhenAskedAgain`
(device). With the count's two checks taken out, it fails: the second
take was kept straight after the pause.

### 158. The tests of keeping while a take is opened or shared stand alone

The outside review of 2026-12-06 (T10-04) found that the device tests of
a take opened, shared or deleted while an hour of it is kept as FLAC (49)
could lean on what earlier tests in the run left, and held less than they
said. The test of opening asked for keeping without letting go of a hold
an earlier take might have left, which would keep nothing; neither test
let go of its engine; and the test of opening never looked at the hour it
caught being kept, while its note said core reads each hour as the replay
reaches it, where core now reads an opened take whole (105).

The test of opening now lets go of keeping before asking for it, as Stop
does, and once the take has opened waits for the hour under way to be
finished: its WAV gone, and its FLAC holding all 120 s. Both let go of
their engines, and of what the bench was busy with, as they end, and the
note says what core reads. The look every 2 ms for the hour being kept
stays: the hour is written and checked in a second or two at most, and a
slower look could miss it. No code changed.

Tests: `OpenWhileKeepingTest` and `WhileStillTest` (device), each run
alone and each after `ClockByMicrophoneTest`: they pass.
### 159. The rate line is drawn as its straight pieces

The outside review of 2026-12-06 (D02) found that the rate line was drawn
in steps 3 dp apart, each joined to the one before unless the two lay
more than half the paper's width apart, where the line folds over an
edge. Where one step went further than that, as for a watch far off its
rate on a long, narrow paper (Down at ±1 ms and Length 5 min, past about
38 s/d), the pieces drawn ran the wrong way, or none were. The desktop
app's strip draws its line the same way, and does the same.

The line is now cut where it reaches an edge and, on a still paper, at
the turn of the page, and drawn as one straight piece between each two
cuts (`foldedLine`), the pieces of one strength in one call. It is fixed
though the desktop's is not: where the desktop's line is right this one
looks the same, and a handful of pieces take the place of up to about
380 calls to draw a line on every move of the pen, where a call for each
beat had been most of a frame's cost on the Fire (35). A line that would
cross the paper more often than the paper has pixels along it is left
out: it could only be a hatch.

Test: `RateLineTest` (unit): at 60 s/d on a paper of Length 5 min, 400 dp
long and ±1 ms wide, where a step of 3 dp passes half the width, every
piece runs the slope's way and together they cover the line from end to
end. With the steps put back, a piece ran down from +1.00 to +0.51 ms on
a rising line.

### 160. The strip works out only what it draws, and keeps what it draws with

The outside review of 2026-12-06 (D03, and LT11's second part) found
three costs the strip paid for nothing. The middle of each row about
every beat, a small sort for each beat, was worked out with A Line
Through Each Row off, when no line is drawn. What the beats are drawn
with (`BeatInk`, with room in its arrays for every beat) was made anew
for each snapshot, twice a second, the beats being a new object each
time: some 384 KB a snapshot on a strip of 5 min at 36,000 bph. And the
rate line's stretch and the mean of the beats it is laid through were
worked out again on every move of the pen, from every beat.

The middles are now worked out only for a line that is drawn
(`StripRows(lines = ...)`), and again when the switch changes. One
`BeatInk` is kept for the strip, each of its arrays grown only when
there are more beats to draw than it holds. The rate line's stretch and
what each beat says of where it lies are worked out once for each
snapshot (`RateFit`), so that a move of the pen finds the line through
the beats on its paper in a few steps. Nothing drawn changes.

Test: `StripRowsTest.withNoLineThroughTheRowsNoMiddleIsWorkedOut` (unit):
with no line through the rows no beat's middle is worked out, and the
runs and the faint beats are as they are with the lines; before the
change every middle was worked out. The other two are costs only;
`RateLineTest.theLineLiesThroughTheBeatsFromWhereItIsLaid` checks that
the sums give the mean each drawing had worked out.

### 161. A settle begun again is drawn on the track

The outside review of 2026-12-06 (D06) found that the position track
drew a settle only where it began at a move. Restart and Resume in a
Positions Test settle the watch again where it is, with no move, so
through that settle the track and the wash behind the beats stayed at
the position's faded level, where the desktop's track shows it solid.
The beats in it were still drawn faint and the Positions panel said
Settling, so nothing was misread.

A stretch is now settled as the desktop's is (its `settled_from`): at
the latest end of any settle reaching into it. It is solid from its
start to the end of the Restart's settle, then fades: one band for the
stretch, not one for each settle.

A settle begun before the stretch counts too. A move made while the
watch still settles from the one before, once Settle is set to none,
has no settle of its own, and the watch settles to the end of the
earlier. The desktop's `settled_from` takes such a settle too; the rule
that takes only the settles begun inside a stretch is the desktop's for
reading a stretch's figures (`settled_position_spans`), not for its
track. So the track agrees with the strip, which draws the beats inside
any settle faint, and with the bridge, which reads the trend again with
no reading inside any settle, whichever stretch it began in (its
`inside`).

Tests: `StretchesTest.aRestartsSettleIsItsStretchs` (unit): a Restart's
settle from 30 to 50 s, in a stretch from 0 s, settles the stretch at
50 s; before the change it was settled at 0 s.
`StretchesTest.aSettleBegunBeforeAStretchSettlesItToo` (unit): a settle
from 30 to 60 s, and a move at 40 s with none of its own, settles the
move's stretch at 60 s; taking only the settles begun inside a stretch,
it was settled at 40 s.

### 162. The lines over the beats end at the pen

The outside review of 2026-12-06 (D08) found that on a moving paper
drawn beat by beat, while the take was shorter than the paper, the rate
line and the readings' lines drawn over the strip ran on ahead of the
beats. The paper's newest moment is then its far edge, not the pen: the
rate line ran to the newest beat handed over and the readings' lines to
their newest reading, up to about a second past the newest beat drawn,
until the paper began to move. Both now end at the pen, as the beats do
(`PaperTime.linesEnd`). The review's other half, a rate line drawn while
the watch is not heard, cannot happen with core 1.2.0, which gives no
rate then, and is left.

Test: `PaperTimeTest.linesOverTheBeatsEndAtThePen` (unit): 5 s into a
moving paper of 30 s, the lines end at 5 s; before the change they ended
at the paper's far edge, 30 s.

### 163. The strip's case with every reading drawn over it has readings

The outside review of 2026-12-06 (T10-01) found that
`PaperStripTest.downWithEveryReadingDrawnOverItIsDrawn` heard 6 s of the
demo watch at Average Over 20 s. Core gives no figure for less than its
averaging time, so the snapshot had nothing to draw over the strip and
the case drew the plain 90 dp strip under another name: the strip laid
out with a row for each reading's scale was never drawn by a test.

The demo watch now plays 40 s at Average Over 10 s and is stopped, once
for all the cases. The case first checks that rate, amplitude and a
beat error are there to draw, and is drawn tall enough to leave a few
dp of plot under their rows (22 dp, then 38 dp a row). A case of its own
keeps the 90 dp strip, with no room for its plot at all.

Test: the case itself (device): with the snapshot it had before, its
new check fails ("rate and amplitude over the strip: []"); it now draws.

### 164. A reading's scale beside the strip has the room its words take

The outside review of 2026-12-06 (D04) found that a strip lying across
left a fixed 14 dp above its plot for the scale of a reading drawn over
it, whose unit and name are written upward from the plot's top: about
34 dp at Text Size Standard and 45 dp at Larger. On the plain bench's
strip, which has no track above it, the name was drawn about 12 dp above
the strip's own room, and at Larger even a strip with its track lost the
top of it. Nothing clips there, so the words lay over the bottom of the
toolbar above, and at Large or Larger on the plain bench over its Centre
and "?".

The room above the plot is now measured from the words themselves (half
the top number's height, the unit's, and 0.86 of the name's): the plot
starts the lower of where it did and that room and 2 dp below the
strip's top, and the track moves down with it.

Test: `PaperStripTest.aReadingsScaleBesideTheStripIsDrawnWithinIt`
(device): Rate drawn over the plain bench's strip at Larger, under a
band of a colour the strip never draws in: nothing is drawn on the band.
Before the change 782 of its pixels were.

### 165. Time a test did not use is named only on a track

The outside review of 2026-12-06 (D05) found that the strip named time a
Positions Test did not use ("Not Used", or what it was) on the position
track whether or not the strip had one. The plain bench's strip has
none: its track is of no height, 2 dp below the strip's top, and the
name was written across it, over the top edge of the strip and the
toolbar above. It is now written only on a track there is. The time is
still hatched over the paper: whether the plain bench's bare strip
should hatch it is the owner's to say, and is left.

Test: `PaperStripTest.timeATestDidNotUseIsNotNamedWhereThereIsNoTrack`
(device): a snapshot with 10 s a test did not use, drawn as the plain
bench draws its strip, under a band of a colour the strip never draws
in: nothing is drawn on the band nor above the plot. Before the change
76 of the band's pixels were.

### 166. A change of position is marked on a strip running down

The outside review of 2026-12-06 (D07) found that the thin line marking
each change of position, across the track and the paper, was drawn only
on a strip lying across: the drawing of the track's words, which a strip
running down leaves out, was skipped before it was reached. In Direction
Down a move showed only where the track's shade changed. The line is now
drawn first, whichever way the paper runs: across, upright at the move
as before; down, level at the move, from the track's left edge to the
paper's right.

Test: `PaperStripTest.aChangeOfPositionIsALineAcrossTheTrackDrawnDown`
(device): a move half way along the paper, drawn down: a pixel row of
the track at the move is the axis colour laid over the track. Before the
change every row there was the track's own colour.

### 167. The strip's pen rests while the screen is not shown

The outside review of 2026-12-06 (LT11, its third part) asked whether
the pen that draws the strip while listening goes on running when the
strip is not on the screen. It did. Compose's window recomposer (UI
1.9.3, read from its classes) only pauses its frame clock when the
activity stops, which holds what waits for a frame, and the pen waits
with delays: its dispatcher on the main thread has no timer of its own,
so they are timed by kotlinx's own and pass whether frames come or not.
With the screen off or another app over it while listening, the pen
woke twelve times a second on a moving paper, and ten on a still one
with no beat to come, to draw nothing.

It now runs only while the screen is shown (its lifecycle at least
started, through `repeatOnLifecycle`), and when it is shown again it
joins the sound as it does when listening begins.

Test: `PenOffScreenTest.thePenRestsWhileTheScreenIsNotShown` (device):
the pen on a still paper, the test's clock moved by hand: it looks for
the next beat about ten times a second while shown, not at all in two
seconds with the activity stopped, and again once it is shown. Before
the change it looked 20 times while stopped.
### 168. A Positions Test goes by the seconds heard while the first sound is held

With Find Steady Tones on, as it is unless switched off, a take's first
2.4 to 4.8 s of sound are held from core while its first look finds the
tones to notch (37). The outside review of 2026-12-06 (T01 S08) found
that the Positions Test's buttons took the second from core, which is 0
until the sound is let go: a Restart pressed in those seconds settled the
watch again from 0, which did nothing, and a Pause or Resume was placed at
0. The settle's countdown on the cards and in the test's step panel stood
at its whole length for those seconds too.

They now go by the seconds heard, the sound held counted, as the take's
length on the screen already did. Such a Restart still begins core's
stretch again at core's 0, where it reads nothing; but a test's settle is
5 s at the least, more than is ever held, so it ends after core has the
sound, and its end begins core's stretch again at the right second.

Test:
`positions::a_restart_while_the_first_sound_is_held_settles_from_its_second`
(bridge): a Restart 2 s into a take, inside its first look. Before the
change the countdown read 5 s at 2 s, the test's part of the snapshot,
which every screen shows, had no settle yet, and the test was measuring
at 6.5 s; it now reads 3 s, that part's settle runs to 2 s, and the test
settles until 7 s.

### 169. A Pause that comes once the position is measured is not taken

The Positions Test's step panel offers Pause while a position settles or
is measured. The outside review of 2026-12-06 (POS-06) found that the
bridge took a Pause in any step, where it takes Start and Resume only in
their own. The app passes taps on in turn, so a Pause tapped as the
measuring ended could reach the test once the position was measured and
waited to be turned, and threw that position away: Resume then settled
and measured it all again.

A Pause is now taken only while the position settles or is measured; one
that comes later leaves the position as measured.

Test: `positions::a_pause_after_the_window_keeps_the_position_measured`
(bridge): Dial Up measured, then a Pause. Before the change the test was
paused with no position measured; it now waits to be turned, Dial Up
measured.

### 170. A look not taken breaks a tone's run of looks

A tone that comes up as a microphone's take is heard is seen once three
looks running find it, ten seconds apart (37): half a minute of it, which
no passing sound lasts. It is then said, and remembered for the
microphone for 30 days. A look is taken only where core hears a watch or
something ticks (55). The outside review of 2026-12-06 (T03-7) found that
a look not taken left the run as it was, so the three ran only among the
looks taken: a tone found in two looks with the watch on, then in none
while it was off the stand, and in one more once it was back, was seen
and remembered, though no half minute held it.

A look not taken now breaks the run, as a move to another microphone
does (90).

Test: `tones::looks_not_taken_break_the_run_a_tone_is_seen_by` (bridge):
a tone found at 10 and 20 s, then 20 s of it with the watch off the stand,
then found at 50 s with the watch back. Before the change it came up at
52 s and was remembered; now nothing comes up and nothing is remembered.

### 171. A tone where core's notch is narrower than a bin is notched once

A look picks its notches one at a time (37): once a tone is picked, what
its notch would let by is kept in each bin before the next is looked for,
and that was reckoned at each bin's centre. The bins are 46.9 Hz apart,
and core's notch reaches a sixtieth of its frequency either side of it,
less than a bin under 2.8 kHz. The outside review of 2026-12-06 (T03-2)
found that there a tone leaks into the bins beside it, which the notch
lets by at their centres though it takes the tone out where it is, so
what it leaked was picked again as another tone, up to a bin away. Of a
loud tone at each 10 Hz from 1.7 to 2.4 kHz on the module's synthetic
watch, every one was picked twice or more, and 33 of the 71 had a pick
30 to 50 Hz away, too far to be taken for the same tone: a notch more
for one tone, about 1% of a processor core on the Fire (36) and a sliver
of the watch's own sound, and remembered for the microphone once three
looks found it.

Where the notch is narrower than a bin, the bins within two of a tone
picked, the main lobe of the frames' window, now count as taken, and no
later notch is picked in them. Above 2.8 kHz nothing changes; under it,
a hump of noise is still taken, a notch to each part of it.

What it trades, at 48 kHz: under 2.8 kHz two tones of one level less
than two bins (94 Hz) apart are found as one, between them. With
2,000 Hz, a tone at 2,045, 2,060, 2,075 or 2,090 Hz is found as one at
2,030 to 2,040 Hz, and 1,700 with 1,760 Hz as one at 1,720 Hz. A notch
at 2,030 Hz takes about 7 dB off 2,000 Hz and 2.4 dB off 2,090 Hz, as
core runs it, forward and back (3.5 and 1.2 dB by one pass). A second
tone just past the bins taken is found 20 to 35 Hz further out than it
is (2,000 with 2,100 Hz gives 2,000 and 2,120 Hz), where its notch takes
about 6 to 12 dB off it. Before the change such a pair was given three
notches, where one tone alone was given two or more. The zeroing stays:
one tone notched once is the usual case, and the tones found on the
tablet's own pickup were all over 2.8 kHz (3.8 to 7 kHz), where nothing
changed.

Test: `tones::tests::a_tone_where_the_notch_is_narrower_than_a_bin_is_found_once`
(bridge): a tone at 0.02 on the synthetic watch at each 10 Hz from 1.7
to 2.4 kHz, then a hump of noise about 2.2 kHz. Before the change the
1,700 Hz tone was found twice, at 1,710 Hz both times (75% and 13% of the
quiet); now each tone is found once, within 10 Hz of it, and the hump
is given two notches or more.

### 172. The level a tone stands over is of the bins over core's high-pass

A notch is picked by what it takes of the power standing over the level
around it: the middle of the bins 1 kHz either side (37). The outside
review of 2026-12-06 (T03-6) found that the middle was taken over the
whole spectrum of the sound, though core's high-pass takes out what is
under its corner, 1.5 kHz, before anything is read. About a tone under
2.5 kHz, the bins reached under the corner, where a room's rumble that
core never hears could stand over the quiet and lift the level: the tone
then held less of the quiet than it did, and a faint hump just over the
corner could be missed.

The middle is now of the bins looked in alone, from the corner up. By
either end it is of as many bins as elsewhere, the nearest there, where
the end bin's own level was counted again for each bin past it.

Test: `tones::tests::a_rumble_under_the_high_pass_leaves_a_tone_over_it_as_it_was`
(bridge): a tone at 2 kHz on the module's synthetic watch, with and
without a rumble of lines from 750 to 1,220 Hz, 30 dB over the quiet.
Before the change its share of the quiet fell with the rumble, from
21.63% to 21.62%, a two-thousandth of itself; now it is the same to a
millionth.

### 173. A test's Copy says when it began, and its Share gives a Date

Copy and Share of a Positions Test are core's own report (16), as the
desktop app's are. The outside review of 2026-12-06 (POS-09) found that
the bridge gave core none of the test's times, though the test keeps when
it began and, in the 24 Hours After half (25), the full-wind test it is
set against: the table copied had no "Test Began (UTC)" line, nor, in the
24 hour half, core's "Full-Wind Test Began (UTC)" and "Hours After Full
Wind", and the text shared had no Date.

They are given now, as the desktop gives them: when the test began, in
UTC as its kept results have it, and in the 24 hour half when the
full-wind test began and the hours since. The desktop's Date is when the
take began, read from the take's name, or for a test not yet saved its
start written the same way. A take's folder here is named by core's UTC
stamp, from which no Date is read, so the Date is the test's start, as
the desktop's is for a test with no take name to read: in the tablet's
own time, "2026-12-08 01:53".

Test: `positions::a_test_24_hours_after_is_set_against_the_full_wind_test`
(bridge): the full-wind test's CSV says when it began, as its kept
results do; the 24 hour half's table copied says when it began, that the
full-wind test began at 2026-12-03T05:30:00.000Z and that it is 24.2
hours after; its text's Date is its start in the computer's own time, in
the form core reads from a take's name. Before the change none of these
lines was there.

### 174. The test that no tone is taken with no watch on the stand checks what comes up

With no watch on the stand nothing ticks and core hears no watch, and no
look after a take's first takes a tone (55). The outside review of
2026-12-06 (T10-09) found that the bridge's test of this could not fail
at its first check, that no tone came up: its one tone was there from
the start, the take's first look notched it, and a tone notched is never
said to come up. With the rule taken out of the look-out, the test failed
only at its second, that nothing was remembered.

The take is now 60 s of quiet, and a second tone starts in it at 15 s,
after the first look; both checks hold for it.

Test: `tones::with_no_watch_on_the_stand_no_tone_is_taken` (bridge), with
the rule taken out (`if false &&` before it). Before the change the test
got past its check that nothing came up and failed at the 13.33 kHz tone
remembered for the microphone; now it fails at the first check, the
9 kHz tone from 15 s having come up at 42.3 s.

### 175. The test of the 24 hour half reads a fresh test's hours as it starts

A 24 Hours After test reads its hours since the full-wind test as it
starts, to a tenth (25). The bridge's test of it sets the full-wind test
24.2 hours back and checks that a test about to start says "24.2 h". The
outside review of 2026-12-06 (T10-12) found that the test made that one
after a whole test had been heard, so where hearing it took over three
minutes, as on a slow computer, the hours had passed 24.25 and it said
"24.3 h". It is now made before, as the test it is set beside starts.

Test: `positions::a_test_24_hours_after_is_set_against_the_full_wind_test`
(bridge), with the full-wind test set back 178 s more, two seconds short
of the next tenth. Before the change the test about to start said
"24.3 h"; now it says "24.2 h".
### 176. A gap in the readings breaks the Charts' lines

The outside review of 2026-12-06 (D01) found that the Charts lifted the
pen only at a reading with no value, and that the trend the snapshot
carries had no rule for gaps. The desktop app breaks its charts' lines
where the step to a reading is more than half again the steps beside it
(its `segments`), the rule the lines over the strip already break by
(22). While listening the pen lifted at each break and settle all the
same, as core gives no value for a reading that reaches into one. But a
trend read again after a change of setting (30), as every opened take's
is since 105, is read only at the seconds a trend kept while listening
holds. Once those are 16 s apart (a take of about 80 minutes), the first
second read after a gap often fell Average Over or more past it, a
reading with its values, and the Charts drew a straight line across.

The snapshot now puts an empty row, every value null, half way across
each such gap, and the Charts lift the pen there, as they do at any
reading with no value. The snapshot names the empty rows, so the
Charts' heading counts the readings alone, and the bridge's tests that
look for readings inside a break leave the empty row out.

Tests: `session::tests::a_gap_in_the_trend_is_sent_as_an_empty_row`
(bridge): readings 16 s apart either side of ten minutes with none.
Before the change the trend went from one side to the other with no row
between; it now has one empty row in the gap, named, and still 150
readings. `LabelsTest.theChartsHeadingCountsTheReadingsNotTheEmptyRows`
(unit): four readings and an empty row are four.

### 177. The trend is sent only when it has changed

The outside review of 2026-12-06 (LT11) found that while the Charts
show, every snapshot carried the whole trend, though it changes once a
second at most and the snapshot comes twice a second. It was most of
each snapshot (48: 63.6 KB of 75.6 KB at ten minutes, whose hand-over
took about 12% of a core on the tablet in a debug build).

The trend now has a revision, new at each change to what the snapshot
sends of it: a point kept, the trend read again, or its being behind
after a change of setting. The count runs on over every session, so no
two trends share one, of one take or of takes one after another. The
app's session keeps the last trend it was sent, with its revision, and
asks for each snapshot saying which it holds; while that is still the
trend's, the bridge leaves the trend out and says so, and the session
puts the one it keeps in its place. Every snapshot it gives is whole,
and nothing above it changes. A snapshot dropped on the way leaves
nothing stale: the kept trend is put in only where the bridge has just
said it is still the take's. Where the trend is not asked for, nothing
changes.

Tests: `snapshot_parts::a_trend_held_already_is_left_out_until_it_changes`
(bridge): asked again holding the first snapshot's revision, with no
new second heard, the trend is left out; once the take heard on has a
point kept, after a change of Average Over, and after it is read
again, it comes again; a take begun since never matches. Before the
change the trend came every time; with no new revision for a point
kept, it was left out as the take went on, and the Charts would stand
still while a take is heard.
`snapshot_parts::a_trend_read_again_to_no_point_is_sent_again`
(bridge): a silent take, read again after a change of Average Over,
keeps no point and is sent again, no longer behind; with no new
revision for that read, it was left out, and the Charts would say the
trend was being read again for good.
`SnapshotTrendTest` (device): the snapshot after one whose trend was
left out has the trend kept; with the kept one not put back, it had
none.

### 178. The charts' words are measured once

The outside review of 2026-12-06 (D10) found that the Charts, the Tick
Tock Profile, the Scope and the Positions Test's position lines
measured their words with Compose's text measurer as it comes, which
keeps the last eight it measured. Each measures some fifteen to fifty
at every drawing, always in the same order, so none was ever kept long
enough to be used again, and every word was laid out afresh each time:
each snapshot for the Charts, each fetch for the sound panes. The Paper
Strip already kept 64 for this reason. All four now keep 64.

No test: what changes is only how often a word is measured, not what is
drawn, and a test cannot see the measurer's keep.

### 179. The Position card sets nothing during a test or on an opened take

The outside review of 2026-12-06 (T08-11) found that the Position card
could always be pressed. A position picked as a take opened from Takes
was first read, before any of its sound was in, became the position of
its first stretch, as before any sound of a take heard (52): the take
opened marked and tabled as begun in the position picked, though it was
heard in another. During a Positions Test, whose positions the session
would not let a pick move, a press still changed, unseen, the position
the next take starts in.

The desktop app's card sets the position only on a take being heard or
with none on show, and never during a test, which sets the positions
itself: a take's positions are its history. The session now leaves a
take opened from Takes as it was heard, whenever a position is picked.
The card is locked while a Positions Test runs and while a take opened
from Takes is on show, as it is read and after, its other positions in
the faintest ink, as the desktop's are. On an opened take it shows the
take's position, as the desktop's does, where it showed the one picked
for the next take. A take heard here and stopped can still be set, as
before: the position picked is the next take's (52).

The desktop's take being heard is a microphone's: its card sets a
position only while a microphone is heard or with nothing on show, and
never during a test (`position_editable`). The desktop plays no file as
it is heard, and a recording opened there is read whole, so its card
only shows. Here a file played (Play a File) and the demo watch are
heard as they play, as a microphone's take is, and the card sets their
positions too: neither brings positions of its own (a file is played
for its sound alone), so a position marked as it plays is the only one
it has.

Tests: `synthetic::a_position_picked_while_a_take_is_read_whole_leaves_it_as_heard`
(bridge): a take heard in DU, then CR, with CU picked as it is read,
opens with its positions DU, CR; before the change they were CU, CR.
`PositionShownTest` (unit): the card's position and lock during a test,
on an opened take as it is read and once on show, and on a take heard
here, listening and stopped; before the change neither the test nor the
opened take locked it. `PositionCardLockTest` (device): a locked card's
buttons cannot be pressed, and a press picks nothing; with the lock
taken out of the card, they could be.
### 180. A Positions Test's results that can't be written are said

The outside review of 2026-12-06 (T02-6 and POS-10) found that Stop wrote
a Positions Test's results beside its take (76) and dropped any error. A
write that failed (a full or failing store) left the take without its
results, so without its test in the pane, its "Positions Test" in Takes
and its use as a full-wind test for a 24 hour half, while the status line
said Take Kept. The session was held through the write, too. The results
are now taken first and written whole, as the desktop app writes them
(core's `write_atomic`); a write that fails is said on the status line in
the desktop app's words ("Couldn't write positions-test.json: ..."), and
the take stays kept. POS-10's other point, that the results' JSON could
fail unsaid, does not hold: nothing in them can fail to be written, and it
is left.

Test: `synthetic::a_tests_results_that_cannot_be_written_are_said`
(bridge): the demo watch's test stopped once its first position is
measured, with a folder in the results file's place, as the desktop app's
own test makes the write fail. Before the change the status line had no
error; it now names the file, and the take is still kept.

### 181. A kept take's clock log goes whatever its length

The outside review of 2026-12-06 (T03-1) found that a take left
unfinished and made ready to keep (45) lost its clock log only where the
length of its sound could be read. The app keeps a take marked to keep
that holds sound whatever its length, and Stop mends a take whose sound
could not be written the same way (79); core gives no length where an hour
its record lists is missing or a sound file can't be read. Such a take was
kept with the clock log no kept take may carry (9). It now goes whenever
a take is made ready to keep. The desktop app keeps its clock log on
purpose; taking it out is this app's own rule (9). Nothing on the tablet
reads it, so only a copy opened elsewhere was corrected by it.

Test: `left_behind::a_take_whose_length_cannot_be_read_is_kept_without_its_clock_log`
(bridge): a take left unstopped whose record lists an hour not in its
folder, made ready to keep. Before the change its clock log stayed; it
now goes, its length still unknown and its one sound file counted.

### 182. A take is listed by the microphone Android names late

The outside review of 2026-12-06 (T03-5) found that the Takes list named
a take by the first microphone it noted (68). Where Android has not named
the microphone within the app's 200 ms wait as a take begins, the take
begins on the one assumed ("Microphone", or the one picked) and notes the
one Android names when it does: a second note, and no move. The take was
listed by the one assumed. It is now listed by the last microphone it
noted at no break, as a move to another is noted at the break it makes
(69).

Test: `synthetic::a_take_whose_microphone_is_named_late_is_listed_by_that_name`
(bridge): a take begun on "Microphone", named USB Audio Device (USB) 2 s
in. Before the change it was listed as Microphone; it is now listed by
the name given. `a_take_moved_to_another_microphone_breaks_there` still
lists a take moved part way by the microphone it began on.

### 183. The test of a take let go as it is read sees its read stop

The review of 1e475e7 (105) found that the test of a take let go while it
is read whole passed with the read's stop taken out: Stop does not wait
for the read's thread, so the test timed Stop alone, and a read of four
hours let run on for minutes would have gone unseen. The session now
counts, for a test, each look the read takes at how far it has got once
the take is let go, the first of which stops it; the test waits for the
read's thread to end and finds one look at most. The read is unchanged.

Test: `synthetic::a_take_read_whole_says_how_far_it_has_got_and_stops_when_let_go`
(bridge): with the read's stop taken out it now fails, the read looking
13 times on a desktop before it ended; with it, once at most.

### 184. A test that an opened take's trend leaves its breaks out

The review of 1e475e7 (105) found nothing that tested that a take read
whole gives its trend the stretches its breaks skipped, so that the time
lost takes no share of the trend's points, as while it was heard (87).
With none given, every test passed: no break in them was longer than the
trend has points. A test now covers it; the code is unchanged.

Test: `synthetic::a_take_with_a_long_break_opens_with_a_reading_at_every_second_heard`
(bridge): 40 s heard with a break of ten minutes at 20 s, kept and opened
again. With no stretches given, the opened trend counted the whole 640 s
of its clock and kept a reading every other second; with them, every
second heard has its reading.

### 185. A test that a take read whole is made at the settings it was read at

The review of 33b29e1 (106) found nothing that tested that a take read
whole is made the session's at the settings its read was made at, not
those picked as it was read: with that taken out, every test passed. A
beat rate picked during the read reads the take again (106), but until
then its engine would be set to the rate picked over beats found at
another. A test now covers it; the code is unchanged.

Test: `synthetic::a_take_read_whole_is_made_at_the_settings_it_was_read_at`
(bridge): a take read at 28,800 bph, with 21,600 picked as it was read.
With the read's settings taken out, its reading said 21,600 was set; with
them it says 28,800, the rate it was read at.

### 186. An opened take's clock asks core for the time across a break

The review of 1e475e7 (105) found that the take's clock an opened take is
put on (`whole::TakeClock`, 105) restated core's true time for a second
of a take's sound (`breaks::wall`), where a stretch that starts at a break
begins: its own sum of the time lost at and before that second. Two rules
for one thing would part if core's changed. The clock now keeps the
take's breaks as core keeps them (`breaks::Break`) and asks core's `wall`.
Only the second a change noted at a break's own second is put at stays
this app's: it was made while the sound was stopped, so before that
break's gap, where core's true time counts the gap. Nothing read changes.

No new test: `whole::tests::the_takes_clock_holds_the_time_lost_at_its_breaks`
(bridge) holds both, a change at the break at 20 s staying at 20 s and a
stretch from there starting at 23 s, and passes as before.

### 187. Two of the status line's sentences written once

The review of 1e475e7 (105) found two of the status line's sentences
written out more than once in the session: "The sound stopped for ... s.
That time is left out as a break." as a break is heard and where an opened
take lists one, and "The sound now comes from ..." as a move to another
microphone is heard, where an opened take lists one and in
`replay_break`. A change to one copy would have left the others saying it
the old way. Each is now written once and said from there. The note on
`replay_break` still told of the replay that gave an opened take its
breaks, which 1e475e7 took out (105); it now says what it does, and that
only the tests give a break by it. Nothing said changes.

No new test: the words are the same, and the tests that hold them pass as
before, `synthetic::a_gap_in_a_live_input_is_a_break_as_record_takes_it`,
`a_take_with_breaks_opens_again_with_them`,
`a_take_moved_to_another_microphone_breaks_there` and
`a_microphone_that_keeps_cutting_out_is_said_to` (bridge).

### 188. An opened take's last seconds read from where they start

The review of 1e475e7 (105) found that the six seconds of an opened
take's sound the Scope draws (105) were read from the whole of its last
sound file, up to an hour of it, decoded to its end to keep only those. A
WAV of 16-bit sound, as the recorder writes a take's, is now read from
where they start, its reader moved there as the desktop app reads a
stretch of a WAV; the samples are the same. Any other file, a FLAC or a
WAV of another kind, is read to its end as before: core reads a FLAC
only from its start, and a kept take's hours are kept as FLACs after
Stop, so this helps most a take opened before they are. On a desktop
the last six seconds of an hour's WAV (48 kHz, 345.6 MB) took 2.2 to
3.9 s read to its end, and take 3 to 10 ms now.

Test: `whole::tests::a_wavs_last_seconds_read_from_where_they_start_are_those_read_to_its_end`
(bridge): ten seconds of a WAV as the recorder writes one. Its last six,
more than it holds and none, read from where they start, are the samples
read to its end gave, and a take let go gets none. With the reader moved
one frame early it fails at the first sample.

### 189. A rate picked as an opened take's read ends is read

The review of 33b29e1 (106) found a race in reading an opened take whole
again at a beat rate or escapement picked (106). At the end of a read its
thread looked for one picked meanwhile and, finding none, let its flag
fall a moment later. One picked in that moment was taken by the change
that made it, which found the read's thread still at work and started no
other: the pick was lost, and the take stayed read at the rate it was
read at, with nothing said. A change now only looks at a pick; it is
taken only as a read begins. And the read's thread, its flag fallen,
looks once more and starts a read where one is still to be made, as the
thread that reads the trend again does (`read_trends`). A rate picked as
a read that fails is made is now read at once, where it waited for the
next change.

No test: the moment lies between two steps of the read's thread, and
nothing a test can do holds the thread there. The tests of a rate picked
on an opened take pass as before.

### 190. A test presses Listen on an opened take once it has been read

The device suite run on main once groups B and G were in failed
`OpenedTakeTest.whatIsPickedOnAnOpenedTakeStaysWithThatTake` once, at
"listening to the demo watch". The test pressed Listen as soon as the
take's three picks showed on its cards, and they show as each is made,
while the take's first read may still be going on. An opened take is
listening while it is read, so its button is Stop, and a start asked for
then is refused (`startLocked`): the Listen did nothing, and the demo
watch never began. The read of the test's 30 s take ends in a fraction of
a second, and only a busy PC made it last past the picks. The app is
right as it is: the test now waits for the take to be stopped, as a
Listen can only be pressed then. No code changed.

Test: `OpenedTakeTest` (device). With its take made 300 s long, so that
the read outlasts the picks, it failed at that line before the change,
and passes after it.

### 191. The packing tests let go of their view models and wait for their start

The outside review of 2026-12-06 (T10-05) found that the device tests of
packing a take (54 and 93) never let go of the view models they made, so
each left its engine open; that none waited for what a view model does as
it starts, which empties the exports folder the tests pack into; and that
the test of one take packed at a time left both its zips in the cache.

Each test now makes its view model as the screen does, in a store of its
own that is cleared on the main thread as the test ends, which closes the
engine; it waits a second for the start-up work, as `WhileStillTest` does,
before it packs; and the test of one at a time deletes its two zips, each
with the export folder it was packed into. No code changed.

Test: `PackingTest` (device): its four tests pass.

### 192. A take being read is not deleted, and one deleted from the bench leaves it empty

The outside review of 2026-12-06 (T08-12 and L02-12) found that Delete in
Takes had no guard, though Open has one, and looked only at whether the
take was the one on the bench kept from the microphone. Since 105 an
opened take's sound is read as it opens. Deleted during that read, a take
of over an hour failed at an hour not yet read; deleted once open, a beat
rate picked for it found no take to read again (106) and did nothing, and
the bench showed the new rate over readings at the old one, saying
nothing. Open also stayed on for a take whose Delete waited on an hour
being kept as FLAC (49), as the app only counted the takes being deleted.
And the exports folder was emptied as the app started with nothing to
stop a Share pressed then packing into it (54).

Now:
- The take on the bench is not deleted while its sound is read. As it
  opens the app says "This take is being opened on the bench. Press Stop
  first.", as the desktop app refuses a take being played; while it is
  read again, to wait for that to finish.
- Deleted once open, it leaves the bench empty, as the desktop app's is
  left when the take on show is deleted.
- The takes being deleted are kept by their folders: Open, Share, Save a
  Copy and Delete are dimmed for each, and Open refuses one and says so.
- The exports folder is emptied at the start only under the packing's
  flag, as Share empties it; with that held it is left, and Share empties
  it of those over an hour old.

Tests (device): `OpenedTakeTest.deletingTheTakeOnShowEmptiesTheBench`: a
take opened, read and deleted: the bench is empty, where before the
change the take stayed on show. `OpenedTakeTest.aTakeIsNotDeletedWhileItIsBeingOpened`:
ten minutes of sound being read whole, deleted: it is said and the take
stays, where before it was deleted under the read.
`WhileStillTest.aTakeWaitingToBeDeletedIsNotOpened`: a take whose Delete
waits on its hour being kept as FLAC, then opened: the bench stays idle
and says why, where before the take opened. The exports folder has no
test: the race needs a Share within milliseconds of the app's start.

### 193. The take list and the tones remembered are shown as last read

The outside review of 2026-12-06 (L02-15) found that six places read the
Takes folder and showed what it held, each in a coroutine of its own, and
the Takes pane asks for a read at every change of the take's phase. A read
begun before a Delete and ended after the Delete's own read put the take
deleted back in the list until the next read, and Open on it failed. The
tones remembered, as Settings shows them, had the same race with Forget.

Every place now reads the list and shows it through one helper that holds
a lock from the read to its showing, so what is shown last was read last.
The tones are read and shown the same way, and Forget deletes them in the
same turn, before its read.

No test: the slip needs one read held up between reading the folder and
showing it while another runs whole, which a test cannot bring about
from outside the code.

### 194. Save a Copy keeps its take while Android makes the screen again

The outside review of 2026-12-06 (T08-05) found that Save a Copy kept
the take it was copying only for as long as the Takes pane lasted.
Turning the tablet does not make the screen again (the app handles that
itself), but Android ending the app while its picker was open, or a
change the app does not handle, such as the tablet's language, did: the
place picked then held the empty file the picker made, and nothing was
said.

The take's folder is now kept with the screen's saved state, and the take
is found again by it when the picker returns. A place picked with no take
waiting for it has its empty file taken away again, where the place
allows it, and the app says nothing was saved there. The review's other
half is left: Share packs in the pane's own scope, so leaving Takes while
a take is packed drops the chooser, as the user has moved on, and its zip
goes at a later packing.

Test: `SaveCopyRestoreTest` (device): Save a Copy pressed, the screen
made again as Android makes it (`StateRestorationTester`), and a place
picked through a stand-in for Android's picker: the zip is written there,
where before the change nothing was. A place with no take waiting has no
test: the pane cannot be brought to one from outside.

### 195. The Back sheet says what Save would do with the take on the bench

The outside review of 2026-12-06 (T08-13) found that the sheet Back opens
while a take is heard chose its last sentence by whether the take was to
be kept alone. That is false for a take opened from Takes, the demo
watch and a file played, so for each it said "It is not kept: press Save
first to keep it.", where Save keeps none of them: an opened take is in
Takes already, and the other two are never kept.

The sentence is now the one Save itself gives where it would keep
nothing: "This take was opened from Takes: it is kept there already.",
or that only what the microphone hears is a take to keep. A kept take is
still said to be kept in Takes, and a microphone's take not kept is still
told to press Save.

Test: `LeaveWordsTest` (unit): with the demo watch's or an opened take's
reason from Save, the sheet gives that reason and does not say "press
Save first"; before the change it did.

### 196. The Takes pane names the microphone each take noted

The outside review of 2026-12-06 (F6) found that the Takes pane never
showed which microphone a take was heard from, though 68 says the Takes
list names a take by the microphone it noted: only the bridge's list of
takes did, as 68's test checks. A take's clock correction is that of its
microphone (68), so the tablet names it with the take, though the
desktop app's line for a take names none.

The line under each take's name now names the microphone it noted, after
its breaks and before its size; a take that noted none names none.

Test: `TakeFactsTest` (unit): a take that noted "USB Audio Device (USB)"
names it in that line, where before the change it was left out.

### 197. Tests wait for the view model's start-up to end

The review of the second group of fixes (2026-12-08) found that
`ScratchTakesTest.aTakeKeptAtListenIsSaid` slept a second for the view
model's start-up work before leaving a take for Listen to keep, and a busy
device could take longer: the work empties the exports folder and keeps a
take an earlier run left unstopped. `PackingTest`, `WhileStillTest` and
`SaveCopyRestoreTest` slept the same second for the same work. That work
is now kept as a job (`BenchViewModel.startUp`), run as before, and the
tests wait for it to end, for 30 s at the most. The take test waits for
the screen's own view model's start-up too, as either would keep the take
as it starts. The app runs the same work, at the same moment.

Tests: those four (device) pass. None can make the start-up last longer
than the second it was given, so none failed before the change.

### 198. A take's first moments go by the take, not by the last take's snapshot

The review of the fixes in 191 to 197 (2026-12-08) found that in a
take's first moments the Back sheet could give the last take's reason
(195). What Save would do went by the snapshot on the bench, and a new
take's start leaves the last take's there until the take's own first
snapshot comes. The sheet reads it again only when the phase or the take
kept changes, not as snapshots come, so Back pressed as a take began, or
before its first snapshot, gave the last take's words: the first
microphone take since the app opened was "not recorded", a microphone's
take after an opened take was "kept there already", and the demo watch,
a file or an opened take after a microphone's take was told to press
Save. Save's own refusal went by the same snapshot, at its press.

The engine now notes, as a take starts and before it is said to be
Starting, what kind of take it is, as its snapshot names its source. The
take's own first snapshot, put on the bench by the poll or by Stop, lets
the note go; so does clearing the bench, and a start that fails, which
leaves the last take on it. Until then Save, the Back sheet, and whether
the take is a microphone's (which Settings' level and a clock correction
go by) go by the kind noted, and a microphone's take counts as recorded:
Save pressed then marks its folder as it is made. The snapshot itself is
not cleared at the start: the bench shows the last take until the new
one's first. Each start's note is its own, so a stopped take's poll,
which runs on into the next start, lets only its own go.

Tests: `SaveRefusedTest` (unit): for each of the three, before the take's
first snapshot, the last take's words are not given, and once the
snapshot is the take's, Save decides as before; with the old decision put
back (by the snapshot alone), each gave the last take's words.
`EngineTest.aTakeIsKnownByItsOwnKindUntilItsFirstSnapshot` (device): the
demo begun after a microphone's take is noted as the demo as it begins,
the microphone's snapshot still on the bench, and the note goes with the
demo's first snapshot; with no note set at the start, it failed.

### 199. Save a Copy that saves nothing takes the picker's empty file away

The review of the fixes in 191 to 197 (2026-12-08) found that two of
Save a Copy's early returns left the empty file the picker made in the
place picked. One, another take being packed, was said; the other, the
take no longer in Takes, deleted while the place was picked, said
nothing. A place picked with no take waiting for it (194) already has
its file taken away, and says so.

Both now take the file away as 194 does, where the place allows it, and
the second says "Nothing was saved there: the take is no longer in
Takes." The first keeps its words.

Test: `SaveCopyRestoreTest.aCopyOfATakeNoLongerInTakesIsSaidNotToBeSaved`
(device): a copy asked for of a take not in Takes is said not to be
saved; before the change nothing was said. That the file goes has no
test: the test's place is a file of its own, given as a file:// address
as the restore test gives one, and Android deletes only a document its
provider gave, so the file stays whatever the app does.

### 200. A Save pressed as a take begins is kept

Found while fixing 198, and taken further in its review (2026-12-08):
what the bench says of a take (whether it is kept, the take opened, and
the take kept in Takes and whether it was deleted there) was set in the
start's turn only once the last take had closed (155). From the take
being said to be Starting to then, the whole of the last take's close:

- Save pressed was undone, and the take saved was let go at its Stop,
  unsaid. Since 198 Save is taken then for the first take, and after
  the demo watch, a file or an opened take, where it was refused.
- For a microphone's take after another, Save marked the last take's
  folder, still the engine's then, and the start kept that take in Takes
  in place of the one saved.
- The Back sheet said "It is kept in Takes." by the last take's.

It is now set as the take is said to be Starting, still in the start's
turn, after a start can be refused, so 155 holds. The engine lets go of
the last take's folder then too: a Save pressed as the take begins marks
the take's own folder as it is made, or once it is. The tidying and its
words stay where they were, once the last take has closed. The Save icon
is lit for a microphone's take kept from its start, by the kind noted
(198), where it waited for the take's first snapshot to name its
folder; that has no test, being drawn from the note on the screen's own
bench.

Test: `KeptTakeTest.aTakeSavedAsItBeginsIsKept` (device): a microphone's
take after another, Save pressed inside the change of the phase to
Starting (a watch on `Dispatchers.Unconfined`), before the last take
closes. The take saved is kept, and Takes gains it alone; before the
change Takes gained the last take in its place.

### 201. The Calibre card's picks go by the take, not by the last take's snapshot

Found while fixing 198, and taken up in its review (2026-12-08):
whether the take on the bench was opened from Takes, which the Calibre
card's calibre, beat rate and lift go by (109 and 114), was read from the
snapshot alone, the last take's in a take's first moments. A pick then
on an opened take begun after a microphone's take set Settings too,
which an opened take leaves as they were (109); one on a microphone's
take begun after an opened take was the take's alone, and Settings, the
next Listen's, were left as they were.

It now goes by the kind the engine noted as the take began until its
first snapshot comes (198), then by the snapshot, as whether the take
is a microphone's does. Save's words for an opened take go by the same
rule.

Test: `OpenedFromTakesTest` (unit): an opened take starting after a
microphone's take is opened, and a microphone's take starting after an
opened take is not; once the take's snapshot has come, it goes by that.
With the snapshot alone put back, the first two failed.

### 202. The Position card goes by the take, not by the last take's snapshot

Raised by the review of 198-201 (2026-12-08), as optional, and of the
same kind as 201: whether the Position card only shows the position
(179), and which position it shows, went by the snapshot alone, the last
take's in a take's first moments. An opened take begun after a
microphone's take could be set then, where a pick set only Settings'
position, the next take's, the bridge leaving a take read whole as it is
(179); a microphone's take begun after an opened take stayed locked on
the opened take's position until its first snapshot.

Until a take's first snapshot the card now goes by the kind the engine
noted as the take began (198). A take opened from Takes is locked, on
the first position it was heard in as Takes lists it (where the list is
empty, the one it ended in); a take heard here shows the position
picked, which it begins in. Then by the snapshot, as before. A Positions
Test's first moments are as they were: the note does not say a test is
starting, and the card is locked once the test's first snapshot says it
runs.

Test: `PositionShownTest.aTakesFirstMomentsGoByTheTakeNotTheLastTakesSnapshot`
(unit). With the note left unused it failed at its first check: an
opened take starting after a microphone's take was shown as (CU, set),
not (DU, locked). The bench screen's wiring, which reads the note and
the opened take's positions, has no test of its own, as the Save icon's
in 200 has none.
