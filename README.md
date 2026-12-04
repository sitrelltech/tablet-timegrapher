# Tablet Timegrapher

A timegrapher for Android tablets, built on the core of
[Open Timegrapher](https://github.com/peterhudson/timegrapher) by Peter
Hudson. Put a mechanical watch on a microphone and it shows the rate,
amplitude, beat error and beat rate, with a paper strip and charts over
time.

Every figure is measured by Peter Hudson's `timegrapher-core`, used
unchanged as a library. This app only listens, asks core, and draws. It is
not an Open Timegrapher release: see [NOTICE.md](NOTICE.md).

## How it is put together

| Folder | What it is |
|---|---|
| `bridge/` | A small Rust library, `tgbridge`, that links `timegrapher-core` (pinned to one commit in `bridge/Cargo.toml`) and offers it to Kotlin over JNI. Sound goes in; a JSON snapshot of core's readings, words and strip comes out. |
| `app/` | The Android app: Kotlin and Jetpack Compose. Captures the microphone, draws the snapshot. |
| `scripts/` | The bridge's tests and the cross-check against Pete's command-line tool. |

The rule the code keeps to: **core decides; the app draws.** Nothing
outside `timegrapher-core` works out a reading, a window, a threshold or a
sentence of fact. [DECISIONS.md](DECISIONS.md) says why things are as they
are.

## What you need

- JDK 17.
- The Android SDK (platform 36, build-tools 36) and NDK 27.1, with
  `ANDROID_HOME` set.
- Rust (stable), with the Android targets and cargo-ndk:

  ```
  rustup target add aarch64-linux-android x86_64-linux-android
  cargo install cargo-ndk --locked
  ```

## Building

The native library first, for a tablet (arm64) and for the emulator
(x86_64):

```
cd bridge
cargo ndk -P 26 -t arm64-v8a -t x86_64 -o ../app/src/main/jniLibs build --release
```

Then the app:

```
./gradlew :app:assembleDebug
```

`./gradlew :app:installDebug` puts it on a connected tablet or a running
emulator. The Gradle build runs the cargo-ndk step itself when the bridge's
sources have changed.

## Checking the readings

With an emulator running or a tablet connected:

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

does the same against Pete's command-line tool itself: it writes synthetic
WAVs with `timegrapher synth`, reads them with `timegrapher analyze`, and
replays the same files through the bridge on the device.

```
./gradlew :app:connectedDebugAndroidTest
```

runs the app's own tests on the device: Kotlin through the real JNI
functions into core (`app/src/androidTest`), including a microphone's
blocks pushed at a microphone's pace with a stall in the middle.

## Trying it without a watch

Settings > Microphone > Listen To offers two inputs besides the
microphone, both through the same path:

- **Demo Watch:** core's synthetic watch, at the rate, amplitude and beat
  error you set. The cards should read what you set.
- **Play a File:** a WAV or FLAC recording, played at its own speed.

## Licence

GPL-3.0-or-later, as `timegrapher-core` is. See [LICENSE](LICENSE) and
[NOTICE.md](NOTICE.md).
