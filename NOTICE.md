# Notices

Tablet Timegrapher is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by the
Free Software Foundation, either version 3 of the License, or (at your
option) any later version. It is distributed in the hope that it will be
useful, but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See [LICENSE](LICENSE).

If you pass the app on to anyone, its source goes with it: this repository,
at the commit the app was built from. Settings > About in the app names
that commit, and says so if the copy was built with changes not committed.
The same screen opens the GPL's own text.

## Based on Open Timegrapher

Every measurement this app shows is made by **timegrapher-core**, the core
of Open Timegrapher by Peter Hudson and its contributors, used unchanged as
a library.

- Source: <https://github.com/peterhudson/timegrapher>
- Licence: GPL-3.0-or-later
- The exact commit built in is pinned in [bridge/Cargo.toml](bridge/Cargo.toml)
  and shown in the app's About screen.

This app is not an Open Timegrapher release and is not endorsed by that
project. Following its [brand policy](https://github.com/peterhudson/timegrapher/blob/main/brand/POLICY.md),
it has its own name and its own icon. Its screens follow Open Timegrapher's
published design guide, and its colours are read from timegrapher-core's
palette.

The words under each "?" (`app/src/main/java/org/example/timegrapher/ui/bench/Help.kt`)
follow Open Timegrapher's own help texts, cut to what this app shows.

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
