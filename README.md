# Tablet Timegrapher

A timegrapher for Android tablets, built on the core of
[Open Timegrapher](https://github.com/peterhudson/timegrapher) by Peter
Hudson. Put a mechanical watch on a microphone and it shows the rate,
amplitude, beat error and beat rate, with a paper strip, charts over time,
the sound of the tick and the tock, and a test of the six positions.

Every figure is measured by Peter Hudson's `timegrapher-core`, used
unchanged as a library. This app only listens, asks core, and draws. It is
not an Open Timegrapher release: see [NOTICE.md](NOTICE.md).

![The plain bench the app starts with: the readings large, over a Paper Strip the full width of the screen](docs/screens/plain-bench.png)

![The bench with all its panes: the cards, the Paper Strip and the Tick Tock Profile](docs/screens/bench.png)

![A Positions Test finished: the table and the position lines](docs/screens/positions-test.png)

![A test 24 hours after, set against the full-wind test](docs/screens/positions-24-hours.png)

![A real watch's recording played through the app](docs/screens/real-recording.png)

All are the app on an emulator. The last hears a real watch: 80 s from
Peter Hudson's public corpus of recordings
(`peterhudson/timegrapher-corpus`, CC0), played with Play a File. The
others, the plain bench among them, hear core's synthetic watch; in the
24 hour picture, the full-wind half is a results file written for the
check and dated a day back: nothing here was a day old.

## How it is put together

| Folder | What it is |
|---|---|
| `bridge/` | A small Rust library, `tgbridge`, that links `timegrapher-core` (pinned to one commit in `bridge/Cargo.toml`) and offers it to Kotlin over JNI. Sound goes in; a JSON snapshot of core's readings, words and strip comes out. |
| `app/` | The Android app: Kotlin and Jetpack Compose. Captures the microphone, draws the snapshot. |
| `scripts/` | The bridge's tests and the cross-checks against Open Timegrapher's command-line tool. |

The rule the code keeps to: **core decides; the app draws.** Every
reading, window, rate lock and caveat comes from `timegrapher-core`. A few
things that are not readings are the app's own, and DECISIONS says which
and why:
- which steady tones in a microphone's sound core's notches are given
  (`bridge/src/tones.rs`, 36 to 38);
- how many of core's breaks in how long are called a microphone that keeps
  cutting out (39);
- where the strip's two rows are set apart (a median of four minutes of
  core's readings, and a vote on which side's unlock is earlier, in the
  bridge) and the line drawn through each row (in Kotlin), 34 and 35;
- the level meter: the input's peak and RMS in dBFS, worked out in the
  bridge (`sources.rs`);
- a few sentences of the app's own, about the app (the room left for a
  take, 53; a take kept that the app could not stop, 45).

The filtering, the breaks and every reading stay core's.
[DECISIONS.md](DECISIONS.md) says why things are as they are.

## What you need

- JDK 17.
- The Android SDK (platform 36, build-tools 36) and NDK 27.1, with
  `ANDROID_HOME` set.
- Rust (stable), with the Android targets and cargo-ndk 4.0.3 or later
  (the first that takes `-P`, which the build uses; it also brings
  `cargo ndk-test` for the scripts):

  ```
  rustup target add aarch64-linux-android x86_64-linux-android
  cargo install cargo-ndk --locked
  ```

  The Gradle build and the scripts look for `cargo` where rustup puts it,
  so a terminal that was open before Rust was installed still builds.
- Python 3, run as `python`, for `scripts/take-crosscheck.sh` alone.

## Building

```
./gradlew :app:assembleDebug
```

builds the native library first, for a tablet (arm64) and for the
emulator (x86_64), then the app. The library is built by the `cargoNdk`
task in `app/build.gradle.kts`, which runs cargo-ndk in `bridge/`: the
shared library alone, so that link-time optimisation reaches it, and from
`bridge/Cargo.lock` as it is (DECISIONS 56 and 72).
`./gradlew :app:cargoNdk` runs it by itself; `-PskipCargo` leaves it out,
where the library is already built.

## Putting it on a tablet

1. On the tablet: Settings > About tablet, press Build number seven times,
   then Settings > System > Developer options > USB debugging, on.
2. Connect it by USB and allow this computer when the tablet asks.
   `adb devices` should list it.
3. `./gradlew :app:installBench`, then once after each install
   `adb shell cmd package compile -m speed -f com.sitrelltech.tablettimegrapher`.
4. Open Tablet Timegrapher, press Listen, and allow the microphone.

The bench build is the one to use on the bench: not debuggable and shrunk by
R8, so it runs as a finished app does, and compiled ahead of time by the
command in step 3 (a tablet otherwise compiles an app only while it is idle
and charging, which it can't be with the microphone in its only port). The
debug build (`./gradlew :app:installDebug`) runs with Android's checks for a
debugger and without that compiling: slower, and for working on the app
(DECISIONS 47). Both are signed with this computer's debug key, so each
installs over the other and keeps the takes: fine for your own tablets, not
for anyone else's. The APKs are under `app/build/outputs/apk/`.

The app's ID is `com.sitrelltech.tablettimegrapher`. Before 2026-12-04 it
was built as `org.example.timegrapher`, and a copy installed under that ID
is a separate app to Android: this one installs beside it and does not
replace it. The old copy keeps its own settings and its own takes (under
`Android/data/org.example.timegrapher/files/takes`). To move them here,
update the old copy where it is, built for its ID:
`./gradlew :app:assembleBench -PapplicationId=org.example.timegrapher`. It
then has Save Every Take, whose zips this app's Import Takes brings in
(DECISIONS 119 and 120). Remove the old copy only once its takes are here.

A watch is heard best through a contact microphone. A USB one is listed
under Settings > Microphone once it is plugged in; Signal (the microphone
icon in the top row) shows its level and what Android opened.

## Releases

A release is the copy to hand on, or to keep on a tablet for good: built
from a pushed commit with nothing changed, shrunk by R8 as the bench copy
is, and signed with a key of the owner's own. Android updates an app only
with an APK signed by the same key, so the key and its password are what
every later release of this ID needs: lose either and no update can be
installed over it again; a new copy then has to go under a new ID, with its
takes moved across. Keep the keystore outside this repository, somewhere
backed up, with its password kept apart from it.

The key is made once, in a terminal of your own, where you type the
password yourself (`keytool` comes with the JDK):

```
keytool -genkeypair -v -keystore <outside the repository>/tablet-timegrapher-release.jks -alias tablet-timegrapher -keyalg RSA -keysize 4096 -validity 10000
```

The build finds it through `keystore.properties` beside
`settings.gradle.kts`, which `.gitignore` keeps out of git, as it does
every `*.jks` and `*.keystore`:

```
storeFile=<the keystore's full path, with / between folders>
storePassword=<its password>
keyAlias=tablet-timegrapher
keyPassword=<the key's password>
```

Then `./gradlew :app:assembleRelease` gives
`app/build/outputs/apk/release/app-release.apk`. Without the file the release
is built unsigned, as `app-release-unsigned.apk`. Settings > About names the
commit it was built from and says if the tree held changes not committed;
a copy handed on goes with its source at that commit (GPL-3.0). The first
release is 1.0.0; each after it needs a higher `versionCode` in
`app/build.gradle.kts` (DECISIONS 121).

The bench and debug copies are signed with this computer's debug key, so
they do not install over a release of the same ID, nor it over them. To
try one on a tablet that has the release, build it under an ID of its
own, as `-PapplicationId=com.sitrelltech.tablettimegrapher.bench`, which
installs beside the release with takes of its own.

## What it has

- **The plain bench**, which the app starts with, for regulating a watch
  at a workbench: Listen, Calibre and Rate, Amplitude and Beat Error in one
  row, the readings large, over a Paper Strip the full width of the screen.
  It has no Position card: the position a take starts in is in Settings >
  Watch. Its paper has only its grid and the beats on it, with no position
  band along the top, no wash behind them and no scale written beside it:
  the two rows are read by their slope and the gap between them, as a
  bench timegrapher's are, and the figures are on the cards. Its readings
  have no trend lines unless Settings asks for them. **All Panes** in its
  top row brings everything below, the strip's scale with it; **Plain
  Bench** there, or in Settings > Display, goes back.
- **The bench:** Position, Calibre (core's table, with lift angle and beat
  rate; beat rate Auto unless set), Listen (with Save and Average Over),
  Rate, Amplitude (with Tick and Tock) and Beat Error, each with its ± and
  core's own caveats as chips.
- **Paper Strip**, across or down, with the positions and their settling.
  Rate, Amplitude and Beat Error can be drawn over it as lines, each on its
  own scale, and so can the Rate Line: all off to begin with. While
  listening a pen draws each beat as it passes, a moment behind the sound;
  the row of Tick dots and the row of Tock dots stand the Beat Error
  card's figure apart, as a bench timegrapher draws them, held still by the
  middle of the last four minutes' readings; and a line runs through the
  middle of each row, so the two read as two clean lines (all three are
  switches in Settings > Paper Strip; off, the strip is the desktop app's). The
  paper runs under the newest beat, or with Keep the Paper Still stays
  where it is while the trace is drawn across it and starts again from the
  first edge:

  ![The strip with the paper kept still](docs/screens/paper-still.png)
- **Tick Tock Profile** under the strip: each side's typical sound with
  its Unlock, Drop and Peak, where its three sounds rise, linear or in dB,
  and both sides on one clock.
- **Scope** under the strip: the latest beats' sound over 5 to 400 ms or
  one beat, 1 to 16 beats drawn over each other.
- **Charts** of rate, amplitude and beat error over the take.
- **Signal:** the input's level, what was opened, the tones notched out,
  and each break in the sound.
- **Steady tones taken out by themselves.** A take's first 2.4 seconds are
  listened to for a steady whine in the sound, such as the lines a USB
  microphone carries in from its own connection, and core's notches are
  given what is found, before core has read anything. What a microphone
  is found to carry is remembered for it and taken out of its later takes
  from their start; two USB microphones of one model share it (67). The status line says what is notched out, and when a
  tone has come up that the take on the bench is not read without.
  Settings > Microphone has the switch (Find Steady Tones), the tones
  remembered, and Notch Out for typing frequencies in.
- **Stop With No Beat:** a microphone's take stops by itself, as Stop
  stops it, once no beat has been heard for ten minutes (ten to sixty, in
  Settings > Test Period), so a take left running after the watch has
  stopped doesn't record hours of nothing. Never before a first beat; a
  Positions Test keeps its own rules. The status line says when the last
  beat was heard, in core's words (DECISIONS 108).
- **A microphone that keeps cutting out is said to.** Sound that stops and
  comes back is a break, as core finds it. When that has happened three
  times in half a minute the status line says so under a warning mark,
  with how often, and of a microphone that plugs in, to unplug it and
  plug it in again. It says so until the sound has held for half a
  minute.
- **Positions Test:** the watch led through the six positions, with the
  table, the position lines, Copy and Share. Run again 24 hours after
  winding, it is set against the full-wind test: both tables, and the two
  side by side with the change in each position. A take whose positions
  were marked on the Position card gets the same table.
- **Position Names:** in Settings > Watch, core's four ways of naming the
  positions: Crown (Crown Up, CU, as before), Hour Up (3H, Witschi's), Hour
  Down (9D) and Pendant (PU). They name the positions on the Position card,
  in the Positions Test's words, table, lines and reports, on the strip and
  in Takes; saved takes keep the same codes whichever is chosen (DECISIONS
  113).
- **Takes:** the takes kept, to open again, share, copy or delete.
- **Settings:** watch, test period, microphone, display, paper strip, takes
  and About.

## Checking the readings

The scripts here build the bridge's tests for the emulator (x86_64); for
an arm64 device, such as a tablet, run them with `TG_TEST_ABI=arm64-v8a`
set (`TG_TEST_ABI=arm64-v8a scripts/test-bridge.sh`). With the emulator
running:

```
scripts/test-bridge.sh
```

runs the bridge's tests on the device. They feed core's synthetic watch
(known rate, amplitude and beat error) through the same path a microphone
takes and hold the result to core's own whole-recording reading, which is
what `timegrapher analyze` prints.

```
scripts/cli-crosscheck.sh "/path/to/timegrapher"
```

does the same against Open Timegrapher's command-line tool itself: it
writes synthetic WAVs with `timegrapher synth`, reads them with
`timegrapher analyze`, and replays the same files through the bridge on the
device.

```
./gradlew :app:connectedDebugAndroidTest
```

runs the app's own tests on the device: Kotlin through the real JNI
functions into core (`app/src/androidTest`), including a microphone's
blocks pushed at a microphone's pace with a stall in the middle, a whole
Positions Test, a take kept, listed and opened again, and Average Over
changed while a watch is heard; and the status line drawn at a tablet's
width, where a notice must not be cut short. It runs on every device
connected and uninstalls the app from each afterwards, so the app's
settings and takes there go: disconnect a tablet whose takes you want to
keep before running it. One test, a watch that stops heard to Stop With
No Beat's stop at a microphone's pace, takes ten and a half minutes and
runs only when asked for, with
`-Pandroid.testInstrumentationRunnerArguments.long=true`.

```
./gradlew :app:testDebugUnitTest
```

runs the tests that need no device: where each moment of a take lies on a
moving paper and on a still one.

```
scripts/test-bridge.sh a_kept_take
scripts/take-crosscheck.sh "/path/to/timegrapher"
```

has Open Timegrapher's command-line tool read a take the bridge kept: the
first leaves one on the device, the second pulls it and runs
`timegrapher analyze` on its sound.

```
scripts/tones-crosscheck.sh "/path/to/timegrapher" take1.flac take2.wav
```

takes recordings of your own (a minute each is plenty; none comes with the
source), replays each through the bridge on the device with its steady
tones looked for, has the command-line tool read the same file with those
tones given to `--notch`, and holds the bridge's figures to it.

What the tests hold the readings to. "How close here" is what one run
showed; most tests allow more, by the bounds written in each test, and two
of the bridge's tests check nothing unless recordings are placed first
(`cli_files.rs`, `tones.rs`'s crosscheck):

| | Against | How close here |
|---|---|---|
| A whole take | core's `analyze` of the same sound | 0.001 s/d, 0.01°, 0.001 ms |
| Six synthetic WAVs | `timegrapher analyze` 1.2.0 itself | 0.001 s/d, 0.01°, 0.001 ms |
| Each position of a Positions Test | core's file-side read of the same stretch | 0.02 s/d, 0.15°, 0.01 ms |
| A take opened again | the take as it was heard, with its breaks and its own correction | 0.005 s/d |
| A 24 hour half beside its full-wind test | core's `session::comparison` of the same figures | the same |
| The strip's overlays | the trend's own readings, on core's round scales | the same |
| The profile's sounds and dB scale | core's `tick_profiles` of the same sound | 0.05 ms; the dB as computed |
| A take whose steady tones were found | the same take with those tones typed in | the same, to the last digit |
| Five minutes of a tablet's recordings, their tones found | `timegrapher analyze --notch` 1.2.0 with the same tones, its rate on the sound card's clock | the same, to the digits printed; run by hand (DECISIONS.md, 37 and 107) |
| A real watch's recording, second by second | the trend `timegrapher analyze --trend` writes for the same file | on average 0.05 s/d and 0.8° apart; see below |

The last row is not like the others, and was run once by hand (the
recording, 80 s from Open Timegrapher's corpus, is not in this repository).
The app shows core's live read, as the desktop app does while it listens; the
command line reads the whole file afterwards. On a synthetic watch the two
agree to the last digit. On this real one they are two reads of a noisy
sound: over the 67 seconds both read, the mean rate was 0.05 s/d apart and
the mean amplitude 0.8°; second by second the median difference was
0.07 s/d and 0.2°, and the largest 1.9 s/d and 10°. Beat error from the
unlock, which is faint in this recording, differed most: 0.35 ms at the
median. In the recording's last ten seconds core's live read found four
breaks and began again, so the take ended with Finding the Beat on the
cards where the command line still gives a figure.

## Trying it without a watch

Settings > Microphone > Listen To offers two inputs besides the
microphone, both through the same path:

- **Demo Watch:** core's synthetic watch, at the rate, amplitude and beat
  error you set. The cards should read what you set.
- **Play a File:** a WAV or FLAC recording, played at its own speed.

Neither is kept as a take: only what the microphone hears is.

## Takes

A take is the folder core's recorder leaves, as the desktop app and
`timegrapher record` leave one: the sound as FLAC (the last hour a WAV for a
little while after Stop, until it is kept as FLAC in the background) and a
`session.json` with
the watch, the calibre, the positions and the readings at the end. A
Positions Test adds `positions-test.json`, in the desktop app's own format.
They are kept on the tablet under
`Android/data/com.sitrelltech.tablettimegrapher/files/takes`, which a
computer sees over USB. `timegrapher analyze audio-001.flac` reads a take's
sound. A take of more than an hour is kept an hour to a file
(`audio-002.flac` and on, which its `session.json` lists in order), and
the app opens it again with every hour, read one after the other as one
sound. Opening reads the take whole, as core and the desktop app read a
take, which is many times quicker than hearing it again through the
analysis, as the app did; a take of hours still takes a while on the
tablet. The bench says how far the read has got and how long the take is,
and shows the readings kept at its Stop at once (DECISIONS 46 and 105). A
beat rate or escapement picked for an opened take reads it whole again at
it, as the desktop app reads a take on show again (DECISIONS 106). It is shown and read with its own calibre, beat
rate and lift, not those in Settings; a change of one, on the Calibre card or
in Settings, reads it again with that one changed (DECISIONS 85).
A take the app could not stop (the app closed or killed while it listened,
or the tablet run flat) is kept at the next start, up to where its sound
ends, when it was to be kept; Back asks first while a take is heard
(DECISIONS 45). Updating from a build before commit 66c663d: a take that
build is still hearing is best stopped first, as Stop keeps it; one it
could not stop has no mark that it is to be kept, and goes at the next
Listen, so copy its folder out of `files/scratch` before then to keep it.

Share and Save a Copy give one take as one zip file: its folder, every file
as it is kept. Save Every Take, at the top of the Takes pane, writes every
take as such a zip, each of its own, into a folder you pick, one after
another, saying how far it has got and, at the end, any it could not save
(DECISIONS 119). Import Takes, beside it, brings takes in from such zips, one
or many picked at once, each into Takes under its own folder's name. Each
is unpacked beside Takes and checked as core reads a take (its
`session.json`, and every hour it lists, an hour kept as FLAC as its FLAC)
before it is moved in whole. A take already in Takes, one there is no room
for by Listen's rule, a damaged zip and one not in that form are left out,
each said in words at the end (DECISIONS 120).

A take read without steady tones says so among its notes
(`notch 9000,10000,13510`, or `notch none`): give the same to
`timegrapher analyze --notch` to read it as the app did. It notes too its
Settle (`settle 20`), the input clock's correction it is read with
(`card_ppm_fast 12`) and the microphone Android routed it to (`input …`),
each as it starts and as it changes. Opened again in the app, it is read
with those, whatever the settings hold by then, and with each break core
listed where its sound stopped, at its second (DECISIONS 64, 65 and 68).

The tablet's clock is not steady enough to correct a sound card's clock by
(Android steps it when it syncs), so a take carries no clock log, and its
rates are on the input's own clock, with core's "input clock not corrected"
caveat. A correction in ppm can be typed for each input under Settings >
Microphone: each microphone keeps its own, and with Whichever Android
Picks it is the one Android routed the last take to, which Settings names
(68). The Rate card says when its figure is corrected, and for which
microphone the correction was typed; two USB microphones of one model
share one, as the tablet cannot tell them apart (73). Should Android move
a take to another microphone as it listens (a USB one pulled, or come
back), that is a break, noted and said, and where the two have different
corrections the take is read with none, which is said too (69, 74). A
microphone that sends no sound for five seconds is said to on the status
line (70).

## What has not been tried, and what is not built

- **One watch on a microphone, and nothing to compare it with yet.** The
  automated checks use core's synthetic watch through the path a
  microphone takes, on an Android 16 tablet emulator, and one real watch's
  recording has been played through the app with Play a File (above). On a
  physical tablet (an Amazon Fire, Android 9, 64-bit) the app has listened
  to one watch through a USB timegrapher microphone (a C-Media USB sound
  device, which Android switched to by itself when it was plugged in): a
  Seiko NH35A, dial up, read +6 s/d, 289° and 1.0 ms with an unbroken
  strip, ten minutes into the take (2026-12-04). Those figures have not
  been set against another timegrapher's reading of the same watch. Through
  the tablet's own microphone the watch was heard, but not well.
- **Slow tablets.** On that Fire the analysis is about thirty times slower
  than on a desktop's emulator. Listening on the plain bench with Keep the
  Paper Still on took 122% of one of its eight processor cores, and after
  the drawing was made cheaper 64% (2026-12-04; DECISIONS.md, 35). The
  plain bench with the paper moving, the default, has not been measured;
  All Panes with the Tick Tock Profile open took 104 to 105% (38).
  On 2026-12-05, an hour and a half into a take, the debug copy took about
  80%, all on the tablet's four slow cores (48). A quarter to a third of a
  core is the analysis, mostly core's. The bench build (47) is to be
  measured there.
- **A long take with its beat rate set costs more each hour.** With a
  calibre picked or a beat rate typed, core checks every beat since its
  lock in each reading (the review of 2026-12-05 measured 10.9 ms of work
  per second of sound at ten minutes and 25.0 at four hours on a desktop,
  before the app read once a second; on Auto it stays at 10 for ten
  hours). The app reads once a second where
  it read three times (48), which cuts that growth, but it is core's to
  mend. For a long take, leave the beat rate on Auto and type the lift
  angle rather than picking a calibre. A take left listening
  for 4 h 23 min there showed what a slow tablet does to anything read
  under the session's lock (DECISIONS.md, 30).
- **A USB microphone can carry the USB connection's own whine.** On that
  Fire, steady tones at 8, 9 and 10 kHz and humps of noise near 9.6, 13.5
  and 18.2 kHz that come and go made core find a beat's unlock in the
  wrong place for seconds at a time; the ticks were as loud as before.
  Core's own notch at those tones put the readings right (DECISIONS.md,
  36), and the app now finds them itself (37). What that has not had:
  - On that tablet the app has found the two lines in a take's first
    seconds, remembered a tone that came up later and begun the next take
    without it (38). The humps were not there that day, and the readings
    came out the same with nothing notched: that the finding puts a
    spoiled reading right rests on that tablet's recordings, read through
    the bridge and in the app on an emulator.
  - A tone that first comes up part way through a take stays in that take:
    core takes its notches when a take starts. The status line says so,
    and the next Listen takes it out.
  - What counts as a tone worth taking out (3% of the sound between the
    beats, no more than 35 dB under the ticks) was set from one tablet,
    one microphone and one watch.
- **A USB microphone that keeps cutting out has only been seen once.** On
  that Fire, one morning, the microphone joined and left every 2.6 s for
  75 minutes until its plug was pulled and put back (Android's own log
  shows it; DECISIONS.md, 38). The app left each gap out as a break and
  kept the take, 1,702 breaks in all, and nothing on the bench said that
  the microphone kept cutting out. The status line says it now (39): that
  is held by tests that stop a microphone's sound as it stopped then, and
  has not yet met a plug that does not hold. What sets such a loop off is
  not known.
- **Android 9 only: two hidden platform classes are asked for.** There
  Compose is refused the display lists it keeps its layers in and draws
  every change twice; `Android9Layers` asks the runtime to let this app
  use those two classes (DECISIONS.md, 35). No other Android version is
  touched, and where the runtime says no the app is only slower.
- Android gives an app that is not on screen silence for its microphone,
  so a microphone's take is heard in the foreground, with a notification
  saying so: it carries on with the app off screen or the screen off
  (DECISIONS 91). Keep the Screen On is still on by default, to watch the
  bench.
- Stop finishes a take; there is no pause and resume.
- From the desktop app, not built: the library of watches, masks and the
  Position Brush on the strip, looking back along the strip, Dynamic
  Poise, the Complication and Power Reserve tests, the Steadiness panes,
  and the sound card clock measurement. Nor, of what Open Timegrapher 1.2
  added: Listen to the Tick (#2236), Notes on a take (#2222), Add to
  Watches (#1628), and the Dynamic Poise Test's additions, the Balance view
  among them (#1993, #3014, #2175, #1863, #2010, #2672). Nor Restart after a
  Positions Test's last position (#3012): the desktop's resumes the take,
  and this app cannot resume one, so a test that ends stops listening as
  Stop does.
- With core 1.2, Omega's calibre 2500 has no beat rate of its own in
  core's table, so a take of one reads its rate on Auto unless one is
  picked.
- Only a microphone take is kept, so only a test heard through the
  microphone leaves results for a 24 Hours After test to be set against.
- Nothing is reported to any other program. The readings leave the bridge
  as one JSON snapshot (`bridge/src/session.rs`), which is where that would
  be added.

## Licence

GPL-3.0-or-later, as `timegrapher-core` is. See [LICENSE](LICENSE) and
[NOTICE.md](NOTICE.md), which says what the app is built on and where it
takes from Open Timegrapher's own source.

A copy of the app carries what the licences ask to go with it. Settings >
About says which commit of this source the copy was built from, and whether
the tree held changes not committed; and it opens the GPL, the typeface's
licence, and the list of every library built in, each with its licence's
own words. That list, `app/src/main/assets/licenses/THIRD-PARTY.txt`, is
written from the build's own dependency lists:

```
./gradlew :app:thirdPartyNotices
```

Run it when `bridge/Cargo.lock` or the Gradle dependencies change, read
what changed, and commit it. Every build stops if the list is behind them.

If you pass a copy on, its source goes with it: this repository,
<https://github.com/sitrelltech/tablet-timegrapher>, at the
commit About names.
