#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Cross-check the bridge against Peter Hudson's own command-line tool.
#
#   scripts/cli-crosscheck.sh "/path/to/timegrapher"
#
# Writes synthetic watches with `timegrapher synth`, reads each with
# `timegrapher analyze --json`, puts the files on the connected Android
# device or emulator, and replays them through the bridge there
# (bridge/tests/cli_files.rs), which holds its figures to the CLI's.
# Built for the emulator (x86_64); TG_TEST_ABI=arm64-v8a builds it for an
# arm64 device instead, as for scripts/test-bridge.sh.
set -euo pipefail

CLI="${1:?give the path to the timegrapher command-line tool}"
HERE="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(mktemp -d)"
# Taken away at the end, however the script ends.
trap 'rm -rf "$OUT"' EXIT
# On Windows (Git Bash) the tools here are Windows programs: give them
# Windows paths, and keep the device's own paths from being rewritten.
if command -v cygpath >/dev/null; then
    OUT="$(cygpath -m "$OUT")"
fi
ON_DEVICE=/data/local/tmp/tgbridge-cli
device() { MSYS_NO_PATHCONV=1 adb "$@"; }

synth() {
    local name="$1"
    shift
    "$CLI" synth "$OUT/$name.wav" "$@" >/dev/null
    "$CLI" analyze "$OUT/$name.wav" --json >"$OUT/$name.json"
}

"$CLI" --version
synth w1
synth w2 --bph 21600 --amplitude 240 --rate=-12 --beat-error 0.8
synth w3 --bph 18000 --amplitude 300 --rate 30 --beat-error 0.2
synth w4 --bph 36000 --amplitude 220 --rate=-3 --beat-error 0.1 --snr 20
synth w5 --bph 28800 --amplitude 180 --rate 60 --beat-error 1.5 --duration 90
synth w6 --bph 19800 --amplitude 255 --rate 2.5 --beat-error 0.6 --snr 24

device shell "rm -rf $ON_DEVICE && mkdir -p $ON_DEVICE"
for f in "$OUT"/*; do
    device push "$f" "$ON_DEVICE/" >/dev/null
done

cd "$HERE/bridge"
# A terminal opened before Rust was installed doesn't have cargo on its
# PATH yet: look where rustup puts it.
command -v cargo >/dev/null || PATH="${CARGO_HOME:-$HOME/.cargo}/bin:$PATH"
cargo ndk-test -t "${TG_TEST_ABI:-x86_64}" -P 26 --release --test cli_files -- --nocapture
