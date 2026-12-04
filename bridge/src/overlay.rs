// SPDX-License-Identifier: GPL-3.0-or-later

//! Readings drawn over the Paper Strip as lines against the same time,
//! each on its own scale: Rate, Amplitude, and Beat Error from the unlock
//! and from the drop.
//!
//! This follows the desktop app's strip overlays (its `strip.rs`,
//! `strip/lines.rs` and `app/paper_strip.rs`): the same readings (the
//! trend's), the same least spans, the same room around the values in
//! view, and the same rule for where a line breaks. The scale's round
//! ends, its steps, how it holds still while the readings move inside it,
//! and its numbers are core's `chart_scale`. The app only draws.
//!
//! `gap_before`, `joined`, `runs`, `range`, the least spans and the test
//! below are taken from those files of Open Timegrapher's desktop app at
//! commit 736b0295b3d8 (GPL-3.0-or-later, by Peter Hudson and its
//! contributors), changed for this app from 2026-12-04. NOTICE.md lists
//! what was taken.

use std::cell::Cell;

use serde_json::{json, Value};
use timegrapher_core as tg;

use tg::chart_scale;

/// A scale: its round ends and its step.
pub type Scale = (f64, f64, f64);

/// One reading that can be drawn over the strip.
pub struct Kind {
    pub key: &'static str,
    pub name: &'static str,
    /// The name its axis carries, short so the axis takes little room.
    pub short: &'static str,
    pub unit: &'static str,
    /// The smallest range the scale spans, so a steady reading isn't
    /// blown up into noise.
    pub min_span: f64,
}

/// The overlays in the toolbar's order: Rate, Amplitude, Beat Error.
pub const KINDS: [Kind; 4] = [
    Kind {
        key: "rate",
        name: "Rate",
        short: "Rate",
        unit: "s/d",
        min_span: 4.0,
    },
    Kind {
        key: "amplitude",
        name: "Amplitude",
        short: tg::steady_views::AMPLITUDE_SHORT,
        unit: "°",
        min_span: 10.0,
    },
    Kind {
        key: "beat_error_unlock",
        name: "Beat Error from the Unlock",
        short: tg::steady_views::BEAT_ERROR_UNLOCK_SHORT,
        unit: "ms",
        min_span: 0.2,
    },
    Kind {
        key: "beat_error_drop",
        name: "Beat Error from the Drop",
        short: tg::steady_views::BEAT_ERROR_DROP_SHORT,
        unit: "ms",
        min_span: 0.2,
    },
];

/// Whether the step to `points[i]` from the one before (points sorted by
/// time) is a gap in the readings rather than their spacing: more than
/// half again the steps either side of it. A stretch with none read (a
/// settle, beats not found) is a gap. With no step beside it to go by, it
/// isn't one.
pub fn gap_before(points: &[[f64; 2]], i: usize) -> bool {
    if i == 0 || i >= points.len() {
        return false;
    }
    let step = |j: usize| points[j][0] - points[j - 1][0];
    let beside = [
        (i >= 2).then(|| step(i - 1)),
        (i + 1 < points.len()).then(|| step(i + 1)),
    ];
    beside
        .into_iter()
        .flatten()
        .reduce(f64::max)
        .is_some_and(|usual| step(i) > 1.5 * usual)
}

/// The pairs of neighbouring `points` from `from_s` to `to_s` joined by a
/// line: those with no gap between them, both read.
fn joined(points: &[[f64; 2]], from_s: f64, to_s: f64) -> Vec<([f64; 2], [f64; 2])> {
    let lo = points.partition_point(|p| p[0] < from_s);
    let hi = points.partition_point(|p| p[0] <= to_s);
    (lo.max(1)..hi)
        .filter(|&i| !gap_before(points, i))
        .map(|i| (points[i - 1], points[i]))
        .filter(|(a, b)| a[0] >= from_s && a[1].is_finite() && b[1].is_finite())
        .collect()
}

/// The pieces of line through `points` from `from_s` to `to_s`: each
/// unbroken run of joined pairs as one line.
pub fn runs(points: &[[f64; 2]], from_s: f64, to_s: f64) -> Vec<Vec<[f64; 2]>> {
    let mut out: Vec<Vec<[f64; 2]>> = Vec::new();
    for (a, b) in joined(points, from_s, to_s) {
        match out.last_mut() {
            Some(run) if run.last() == Some(&a) => run.push(b),
            _ => out.push(vec![a, b]),
        }
    }
    out
}

/// The values in view, lowest and highest, and the room wanted for them:
/// a little either side, and at least the least span.
fn range(
    points: &[[f64; 2]],
    from_s: f64,
    to_s: f64,
    min_span: f64,
) -> Option<((f64, f64), (f64, f64))> {
    let vals: Vec<f64> = points
        .iter()
        .filter(|p| p[0] >= from_s && p[0] <= to_s && p[1].is_finite())
        .map(|p| p[1])
        .collect();
    if vals.is_empty() {
        return None;
    }
    let lo = vals.iter().copied().fold(f64::INFINITY, f64::min);
    let hi = vals.iter().copied().fold(f64::NEG_INFINITY, f64::max);
    let mid = (lo + hi) / 2.0;
    let half = ((hi - lo) * 0.55).max(min_span / 2.0);
    Some(((lo, hi), (mid - half, mid + half)))
}

/// One overlay as the strip draws it: its names, its scale with a number
/// at each round step, and the pieces of its line. `held` is the scale it
/// was last drawn on, kept so it holds still while the readings move
/// inside it. None with no reading in view.
pub fn doc(
    kind: &Kind,
    points: &[[f64; 2]],
    from_s: f64,
    to_s: f64,
    held: &Cell<Option<Scale>>,
) -> Option<Value> {
    let (values, wanted) = range(points, from_s, to_s, kind.min_span)?;
    let scale = chart_scale::steady_ends(held.get(), values, wanted);
    held.set(Some(scale));
    let (lo, hi, step) = scale;
    let steps = ((hi - lo) / step).round().max(0.0) as i64;
    let ticks: Vec<Value> = (0..=steps)
        .map(|k| {
            let v = lo + k as f64 * step;
            json!({
                "v": v,
                "text": tg::figure_text::true_minus(&chart_scale::axis_number(v, step)),
            })
        })
        .collect();
    Some(json!({
        "key": kind.key,
        "name": kind.name,
        "short": kind.short,
        // The unit as its axis writes it, under its name.
        "unit_line": format!("({})", kind.unit),
        "scale": [lo, hi, step],
        "ticks": ticks,
        // A little before the oldest edge, so a line runs in from it.
        "runs": runs(points, from_s - 2.0, to_s),
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Pairs that share a point are one run; a gap or a missing reading
    /// starts another. The desktop app's own case.
    #[test]
    fn joined_pairs_make_one_run_until_a_gap() {
        let pts = [
            [0.0, 1.0],
            [0.5, 1.0],
            [1.0, 1.0],
            [1.5, f64::NAN],
            [2.0, 2.0],
            [2.5, 2.0],
            [3.0, 2.0],
            [9.0, 3.0],
            [9.5, 3.0],
            [10.0, 3.0],
        ];
        assert_eq!(
            runs(&pts, 0.0, 10.0),
            vec![
                vec![pts[0], pts[1], pts[2]],
                vec![pts[4], pts[5], pts[6]],
                vec![pts[7], pts[8], pts[9]],
            ]
        );
    }

    /// A steady reading gets its least span, on round ends; the scale then
    /// holds still while the readings stay inside it.
    #[test]
    fn a_steady_reading_gets_its_least_span_and_a_held_scale() {
        let held = Cell::new(None);
        let amplitude = &KINDS[1];
        let pts: Vec<[f64; 2]> = (0..30).map(|i| [f64::from(i), 270.2]).collect();
        let first = doc(amplitude, &pts, 0.0, 30.0, &held).expect("an overlay");
        assert_eq!(first["scale"], serde_json::json!([264.0, 276.0, 2.0]));
        assert_eq!(first["short"], "Amp.");
        assert_eq!(first["unit_line"], "(°)");
        let texts: Vec<&str> = first["ticks"]
            .as_array()
            .unwrap()
            .iter()
            .filter_map(|t| t["text"].as_str())
            .collect();
        assert_eq!(texts, ["264", "266", "268", "270", "272", "274", "276"]);
        // The readings move a little: the scale is the one already shown.
        let moved: Vec<[f64; 2]> = (0..30).map(|i| [f64::from(i), 271.4]).collect();
        let second = doc(amplitude, &moved, 0.0, 30.0, &held).expect("an overlay");
        assert_eq!(second["scale"], first["scale"]);
        // They leave it: new round ends around them.
        let left: Vec<[f64; 2]> = (0..30).map(|i| [f64::from(i), 300.0]).collect();
        let third = doc(amplitude, &left, 0.0, 30.0, &held).expect("an overlay");
        assert_eq!(third["scale"], serde_json::json!([294.0, 306.0, 2.0]));
        // Nothing read in view: no overlay.
        assert!(doc(amplitude, &pts, 100.0, 130.0, &held).is_none());
    }
}
