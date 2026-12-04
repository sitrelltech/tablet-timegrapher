#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Build the bridge's tests for Android and run them on the connected
# device or emulator (see DECISIONS.md, 7, for why not on a Windows host).
#
#   scripts/test-bridge.sh            # every test
#   scripts/test-bridge.sh the_cards  # the tests whose names match
set -euo pipefail

HERE="$(cd "$(dirname "$0")/.." && pwd)"
ABI="${TG_TEST_ABI:-x86_64}"

# A terminal opened before Rust was installed doesn't have cargo on its
# PATH yet: look where rustup puts it.
command -v cargo >/dev/null || PATH="${CARGO_HOME:-$HOME/.cargo}/bin:$PATH"

cd "$HERE/bridge"
cargo ndk-test -t "$ABI" -P 26 --release -- "$@" --test-threads=3
