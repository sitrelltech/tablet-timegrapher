# Notices

Tablet Timegrapher, Copyright (C) 2026 Sitrell Tech LLC.

That line is for this app's own code. The core it is built on, and the
parts taken from Open Timegrapher's other source, are by Peter Hudson and
its contributors, as said below.

Tablet Timegrapher is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by the
Free Software Foundation, either version 3 of the License, or (at your
option) any later version. It is distributed in the hope that it will be
useful, but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See [LICENSE](LICENSE).

If you pass the app on to anyone, its source goes with it: this repository,
<https://github.com/jasonsitrelltech/tablet-timegrapher>,
at the commit the app was built from. Settings > About in the app names
that commit, and says so if the copy was built with changes not committed.
The same screen opens the GPL's own text.

## Based on Open Timegrapher

Every measurement this app shows is made by **timegrapher-core**, the core
of Open Timegrapher by Peter Hudson and its contributors, used unchanged as
a library.

- Source: <https://github.com/peterhudson/timegrapher>
- Licence: GPL-3.0-or-later
- Built in: its 1.2.0 release, commit
  `44c99eb7dd6fff809d306f2fc238f94fc99a6519`, pinned in
  [bridge/Cargo.toml](bridge/Cargo.toml) and shown in the app's About screen.

This app is not an Open Timegrapher release and is not endorsed by that
project. Following its [brand policy](https://github.com/peterhudson/timegrapher/blob/main/brand/POLICY.md),
it has its own name and its own icon. Its screens follow Open Timegrapher's
published design guide, and its colours are read from timegrapher-core's
palette.

## What is taken from Open Timegrapher's own source

Besides the core, which is linked as it is, parts of this app's own files
are taken from other parts of Open Timegrapher: its desktop app
(`crates/timegrapher-app`) and its command-line tool
(`crates/timegrapher-cli`), both GPL-3.0-or-later, by Peter Hudson and its
contributors. Each was taken on 2026-12-04 from that project's commit
`736b0295b3d80578ed1f7bae638ccc6c24e420c0`, the one the core was pinned at
until it moved to 1.2.0, or, where the tables below say so, on 2026-12-06
from its 1.2.0 release (`44c99eb7dd6fff809d306f2fc238f94fc99a6519`), and
changed for this app on that day or since; this repository's history says
when. Each file says so at its head.

Taken in part word for word, the rest changed to fit:

| In this repository | From Open Timegrapher |
|---|---|
| `bridge/src/positions.rs`: the Positions Test's steps (`Test`: settle, measure, pause, resume, restart, the time not used), its kept results and their file format (`Kept`, `timegrapher.positions-test/1`), the full-wind tests offered, the step panel's words and buttons, the settle and measure times offered. About a third of its lines are the desktop app's. | `crates/timegrapher-app/src/guided.rs` for most of it, `guided/heard.rs`, `steady.rs` (`log_of_at`); and, written again, `session.rs` (`settled_position_spans`) |
| `bridge/src/overlay.rs`: where a line over the strip breaks and what it joins (`gap_before`, `joined`, `runs`), the room round its values (`range`), the least spans, and the test of them. About two fifths of its lines are the desktop app's. | `crates/timegrapher-app/src/strip.rs`, `strip/lines.rs`, `app/paper_strip.rs` (`strip_overlays_drawn`) |
| `bridge/src/session.rs`: the Scope's spans, their windows, grid and words (`ScopeSpan`, the desktop's `Zoom` under another name); which caveats are said on a card, in the status line or nowhere (`said_elsewhere`, `limits`, `unheard`); what the Beat Error figure says it is timed from, and its angle (`be_angle_words`); the strip's anchor set and moved as the beats are renumbered, and the trend kept while listening; the Tick Tock Profile's dB scale. About a twelfth of its lines are theirs. | `crates/timegrapher-app/src/scope.rs`, `app/readouts.rs` (`said_elsewhere`, `take_limits`, `cards_state`, `beat_error_card`, `be_angle_words`), `profiles.rs`; `crates/timegrapher-cli/src/record_cmd.rs` (`Feed`) |
| `app/src/main/java/com/sitrelltech/tablettimegrapher/ui/bench/Help.kt`: what each "?" says. About a fifth of the lines are word for word; most of the rest are the same lines cut or reworded, a press standing in for a hover. The Positions Test's and Takes' are this app's own. | `crates/timegrapher-app/src/help.rs` |
| `app/src/main/java/com/sitrelltech/tablettimegrapher/ui/widgets/Widgets.kt`: how a caveat's short words are written on a chip (`chipWords`), in Kotlin. | `crates/timegrapher-app/src/app.rs` (`chip_words`) |
| `app/src/main/java/com/sitrelltech/tablettimegrapher/ui/settings/SettingsSheet.kt`: Stop With No Beat's two captions, and Position Names' caption, word for word. | `crates/timegrapher-app/src/app/settings_pane.rs` (`no_beat_words`, `position_names_row`), at 1.2.0 |

Followed closely, written again:

| In this repository | From Open Timegrapher |
|---|---|
| `bridge/src/session.rs`: the trend read again in the background, the Positions Test moved on with the sound, the readings handed over to be drawn over the strip, the lost-sound notice's words. | `crates/timegrapher-app/src/app/take_reads.rs` (`refresh_trend_shown`), `app/positions_test.rs` (`guided_tick`), `app/paper_strip.rs`; `crates/timegrapher-cli/src/record_cmd.rs` |
| `bridge/src/session.rs`: Stop With No Beat followed as the sound comes, its beats read at one held rate, and when it applies (`follow_no_beat`, `NoBeat`). | `crates/timegrapher-app/src/app/no_beat_stop.rs` (`Watch`, `no_beat_applies`, `no_beat_follow`), at 1.2.0 |
| `app/src/main/java/com/sitrelltech/tablettimegrapher/ui/bench/PaperStrip.kt`: a lead folded into the strip's width (`wrap`), and how a settle is written as the band narrows. | `crates/timegrapher-app/src/strip.rs` (`wrap`, `settle_word_for`) |

Numbers and lists typed in here as the desktop app has them:

- the position track's strengths, its fade and its wash, the settle band's
  ink, and the time axis's steps (`ui/theme/Theme.kt`,
  `ui/bench/PaperStrip.kt`; from `theme.rs` and `strip.rs`);
- the lift angles, strip widths and strip lengths offered
  (`ui/bench/BenchScreen.kt`, `ui/bench/Panes.kt`; from `app.rs`), the
  Tick Tock Profile's span (`ui/bench/SoundPanes.kt`; from `profiles.rs`),
  and the Scope's high-pass, lead and dB floor (`bridge/src/session.rs`;
  from `scope.rs` and `profiles.rs`);
- the sizes and spacing of `ui/theme/Theme.kt`, from the design guide
  (`docs/developer/design/design-guide.md`), a few made larger for a bench's
  distance;
- the names of things on the screen ("Average Over", "Quick Listen", "From
  the Unlock" and the like), which are the desktop app's names for them.

Not taken: the colours and the four reading icons are read from the core
when the app runs; every other icon, the launcher icon, the drawing of the
watch in a position, the charts and the rest of the Kotlin are this app's
own. `ui/bench/PaperTime.kt` places a time on still paper as the desktop
app's `strip/sweep.rs` does, but was written without it.

Other files may hold a line or a phrase of Open Timegrapher's that this
list misses: it was made by comparing the two trees, not from a record
kept while writing. The whole app is under the same licence either way.

## Fonts

The app's typeface, Inter 4 by Rasmus Andersson and the Inter Project
Authors, is bundled under the SIL Open Font License 1.1, in the copies Open
Timegrapher ships (cut down, with tabular figures and a true minus sign).
The licence is at `app/src/main/assets/licenses/Inter-OFL.txt`, and
Settings > About opens it in the app.

## Other libraries

Every other library built into the app is named, with the licence it comes
under and that licence's own words, in
[`app/src/main/assets/licenses/THIRD-PARTY.txt`](app/src/main/assets/licenses/THIRD-PARTY.txt).
The file goes in every copy of the app, and Settings > About > Open-Source
Licences opens it there.

It is written from the build, not by hand (`./gradlew :app:thirdPartyNotices`):

- the Rust crates the bridge is built from for Android, as `cargo metadata`
  resolves them, each with the licence files its own package carries. Those
  the compiler only runs (macros, and what they use) are listed too, marked
  "build only";
- the Android and Kotlin libraries on the app's release runtime classpath,
  each with the licence its publisher names and any licence or notice file
  inside its own archive;
- a line for the Rust standard library, which is in the bridge's library
  too.

All of them are under licences that allow use in a GPL-3.0 work: MIT,
Apache-2.0, Zlib and the like. Every build checks that the file is not
behind `bridge/Cargo.lock` or the Gradle dependencies, and stops if it is.
