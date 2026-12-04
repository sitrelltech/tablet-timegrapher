# Decisions

Choices made while building this app, newest last. Each says what was
decided, why, and who decided it.

## 2026-12-04

### 1. Core is used as a library, pinned to one commit

`timegrapher-core` is a Cargo git dependency at
`736b0295b3d80578ed1f7bae638ccc6c24e420c0` (main, 2026-12-04), after the
live-display fixes #2320, #2323, #2486, #2527 and #2542, which v1.1.0 does
not have. Move to the 1.2 tag when it is released. Nothing of Pete's app is
forked or copied. *(The brief.)*

### 2. Core decides; the app draws

Every reading, window, threshold, rate lock, caveat and sentence of fact
comes from core. The Rust bridge (`bridge/`) chooses which of core's figures
go where and hands them to Kotlin as JSON; Kotlin never computes a reading.
The bridge follows core's own live surfaces: the CLI's `record --live`
(`Feed`) for driving the analyzer, the strip and the trend, and the desktop
app's cards for the waiting and no-watch words. *(The brief.)*

### 3. Jetpack Compose, in Pete's look

The UI is Kotlin and Compose, rebuilt to Open Timegrapher's design guide,
palette (read from core), fonts and bench layout, changed only where touch
needs it. No egui code is copied. *(The owner chose Compose.)*

### 4. Its own name and icon

Open Timegrapher's brand policy asks that a modified build or fork not be
called "Open Timegrapher" or carry its logo. The app is "Tablet
Timegrapher" for now, with its own launcher icon, and says "Based on Open
Timegrapher" with Pete's credit in About. The name is one string to change.
*(Agreed with the review session; the owner can rename it.)*

### 5. Application ID `org.example.timegrapher`

A placeholder that names nobody. Pick the real ID before the app goes to
anyone else: changing it later means a reinstall. *(The owner.)*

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
