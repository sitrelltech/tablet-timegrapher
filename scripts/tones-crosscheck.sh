#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Cross-check the steady tones the bridge finds in recordings, and its
# readings without them, against Peter Hudson's own command-line tool.
#
#   scripts/tones-crosscheck.sh "/path/to/timegrapher" take1.wav take2.flac ...
#
# Each recording (a minute is plenty) goes onto the connected Android
# device or emulator and is replayed through the bridge there with its
# tones looked for (bridge/tests/tones.rs). The CLI then reads the same
# file with those tones given to its --notch, and the bridge's figures
# are held to the CLI's. The recordings are yours: none comes with the
# source. Built for the emulator (x86_64); TG_TEST_ABI=arm64-v8a builds
# it for an arm64 device instead, as for scripts/test-bridge.sh.
set -euo pipefail

CLI="${1:?give the path to the timegrapher command-line tool, then the recordings}"
shift
[ "$#" -gt 0 ] || { echo "give one recording or more after the tool" >&2; exit 2; }
HERE="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(mktemp -d)"
# Taken away at the end, however the script ends.
trap 'rm -rf "$OUT"' EXIT
RECORDINGS=("$@")
# On Windows (Git Bash) the tools here are Windows programs: give them
# Windows paths, and keep the device's own paths from being rewritten.
if command -v cygpath >/dev/null; then
    OUT="$(cygpath -m "$OUT")"
    for i in "${!RECORDINGS[@]}"; do
        RECORDINGS[i]="$(cygpath -m "${RECORDINGS[i]}")"
    done
fi
# What is found in each recording, and the CLI's reading of it, are named
# by its name without its extension, on the device and here: two of one
# name (take.wav and take.flac, or two take.wav from different folders)
# would overwrite each other's. Refused before anything is pushed.
same="$(for f in "${RECORDINGS[@]}"; do basename "${f%.*}"; done | sort | uniq -d)"
if [ -n "$same" ]; then
    echo "more than one recording is named ${same//$'\n'/, }, leaving out the extension: give each a name of its own" >&2
    exit 2
fi
ON_DEVICE=/data/local/tmp/tgbridge-tones
device() { MSYS_NO_PATHCONV=1 adb "$@"; }
# A terminal opened before Rust was installed doesn't have cargo on its
# PATH yet: look where rustup puts it.
command -v cargo >/dev/null || PATH="${CARGO_HOME:-$HOME/.cargo}/bin:$PATH"
check() { (cd "$HERE/bridge" && cargo ndk-test -t "${TG_TEST_ABI:-x86_64}" -P 26 --release --test tones -- --nocapture recordings_read); }

"$CLI" --version
device shell "rm -rf $ON_DEVICE && mkdir -p $ON_DEVICE"
for f in "${RECORDINGS[@]}"; do
    device push "$f" "$ON_DEVICE/" >/dev/null
done

# What the bridge finds in each.
check >/dev/null
for f in "${RECORDINGS[@]}"; do
    name="$(basename "${f%.*}")"
    device pull "$ON_DEVICE/$name.found" "$OUT/$name.notch" >/dev/null
    notch="$(tr -d '\r\n' <"$OUT/$name.notch")"
    if [ -n "$notch" ]; then
        "$CLI" analyze "$f" --notch "$notch" --json >"$OUT/$name.json"
    else
        "$CLI" analyze "$f" --json >"$OUT/$name.json"
    fi
    device push "$OUT/$name.notch" "$ON_DEVICE/" >/dev/null
    device push "$OUT/$name.json" "$ON_DEVICE/" >/dev/null
done

# And its readings against the CLI's with the same notches.
check
