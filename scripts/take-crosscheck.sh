#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Read a take the bridge kept with the released command line.
#
# The bridge's test `a_kept_take_is_listed_and_opens_again_as_it_was_heard`
# leaves the take it kept on the device. This pulls it and has
# `timegrapher analyze` read its sound at the take's lift angle, then
# prints the command line's figures over the whole take beside the ones
# the take's own session.json kept at its end (the last Average Over).
#
#   scripts/test-bridge.sh a_kept_take
#   scripts/take-crosscheck.sh "/path/to/timegrapher"
set -euo pipefail

CLI="${1:?the path to the timegrapher command line}"
OUT="$(mktemp -d)"
# Taken away at the end, however the script ends.
trap 'rm -rf "$OUT"' EXIT
OUT="$(cygpath -m "$OUT" 2>/dev/null || echo "$OUT")"
MSYS_NO_PATHCONV=1 adb pull /data/local/tmp/tgbridge-kept-take "$OUT/take" >/dev/null
ls "$OUT/take"
# A sound file alone carries no lift angle: the take's own is in its
# session.json, so it is given as the take had it.
LIFT="$(python -I -c "import json,sys; print(json.load(open(sys.argv[1], encoding='utf-8'))['lift_deg'])" "$OUT/take/session.json")"
"$CLI" analyze "$OUT/take/audio-001.flac" --lift "$LIFT" --json > "$OUT/cli.json"
python -I - "$OUT" <<'PY'
import json, sys
out = sys.argv[1]
cli = json.load(open(out + "/cli.json", encoding="utf-8"))
kept = json.load(open(out + "/take/session.json", encoding="utf-8"))
s = cli.get("summary", cli)
r = kept["result"]
print("command line: %+.3f s/d  %.2f deg  %.3f ms  (%s bph, schema %s)" % (
    s["rate_s_per_day"], s["amplitude_deg"], abs(s["beat_error_unlock_ms"]), s.get("bph"), cli.get("schema")))
print("take kept:    %+.3f s/d  %.2f deg  %.3f ms  (%s bph)" % (
    r["rate_s_per_day"], r["amplitude_deg"], abs(r["beat_error_unlock_ms"]), r.get("bph")))
print("positions noted:", kept.get("first_position"), [n["text"] for n in kept.get("notes", [])])
PY
