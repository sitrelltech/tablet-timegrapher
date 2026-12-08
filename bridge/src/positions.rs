// SPDX-License-Identifier: GPL-3.0-or-later

//! The Positions Test: the watch is led through the six positions, left
//! to settle in each and measured, and a table fills in as it goes.
//!
//! This follows the desktop app's guided test (its `guided.rs` and
//! `steady.rs`): the same order, the same windows (core's
//! `take::measured`), the same marking of the time the test doesn't use,
//! and the same reading of each position: core's
//! `session::measure_reading` over the beats heard, then core's
//! `session::sourced_indices_over` for the Average, the Largest Difference
//! and the vertical less horizontal figures, and core's
//! `position_line::test_lines` for the lines drawn beside the table. A
//! take whose positions were marked by hand on the Position card is read
//! by core's `session::positions_table`. Nothing here measures anything.
//!
//! Much of this file is not only after those files but taken from them:
//! the test's steps (`Test`), its kept results and their file (`Kept`),
//! the step panel's words and buttons, and `log_of_at`, from Open
//! Timegrapher's `crates/timegrapher-app/src/guided.rs`,
//! `guided/heard.rs` and `steady.rs` at commit 736b0295b3d8 (GPL-3.0-or-later,
//! by Peter Hudson and its contributors), changed for this app from
//! 2026-12-04. NOTICE.md lists what was taken.

use std::ops::RangeInclusive;

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use timegrapher_core as tg;

use tg::clock::ClockFit;
use tg::figure_text::{self, base_digits as base};
use tg::live::LiveAnalyzer;
use tg::position_line::{self, PositionLine};
use tg::position_names::PositionNames;
use tg::reading_text::WindHours;
use tg::session::{
    self as reading, BeatErrorSource, FigureSes, Measurement, Position, PositionRow, Reading,
    SourcedFigures, StateIndices,
};
use tg::stream::BeatLog;
use tg::{csv_report, text_report};

/// The test's order, as the desktop app's: the two horizontals, then
/// crown down, left, up, right.
pub const ORDER: [Position; 6] = [
    Position::CH,
    Position::CB,
    Position::H9,
    Position::H6,
    Position::H3,
    Position::H12,
];

/// The Position card's order, as a take's own table lists its rows:
/// DU, DD, CU, CD, CL, CR.
pub const CARD_ORDER: [Position; 6] = [
    Position::CH,
    Position::CB,
    Position::H3,
    Position::H9,
    Position::H6,
    Position::H12,
];

/// Seconds each position is measured for unless set otherwise, and the
/// times that can be set: the desktop app's.
pub const MEASURE_S: f64 = 60.0;
pub const SETTLE_RANGE: RangeInclusive<f64> = 5.0..=600.0;
pub const MEASURE_RANGE: RangeInclusive<f64> = 20.0..=3600.0;
/// The times offered in the pane's menus, seconds.
pub const SETTLES: [f64; 4] = [10.0, 20.0, 30.0, 60.0];
pub const MEASURES: [f64; 6] = [30.0, 60.0, 90.0, 120.0, 180.0, 300.0];

/// What the strip says over the time the test didn't use.
pub const SETTLING: &str = "Settling";
pub const NOT_USED: &str = "Not Used for Positions Test";
pub const BEFORE_TEST: &str = "Before Test";

const NAME: &str = "Positions Test";

/// Where the test is in the position it is on.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Phase {
    /// Seconds of settling left.
    Settling(f64),
    /// Seconds measured so far.
    Measuring(f64),
    /// Measured; waiting for the watch to be turned to the next position.
    Turn,
    /// Paused: this position is settled and measured again on Resume.
    Paused,
    Finished,
}

impl Phase {
    pub fn word(self) -> &'static str {
        match self {
            Phase::Settling(_) => "settling",
            Phase::Measuring(_) => "measuring",
            Phase::Turn => "turn",
            Phase::Paused => "paused",
            Phase::Finished => "finished",
        }
    }
}

/// The beats heard so far as a recording's analysis would give them, at
/// `bph`: what core's session readings are read from. The desktop app's
/// `steady::log_of_at`.
pub fn log_of_at(live: &LiveAnalyzer, bph: Option<u32>) -> Option<BeatLog> {
    let masked = live.masked().to_vec();
    let mut log = BeatLog {
        lock_template_kept: live.lock_template_kept(),
        // Live gives a rate only from its lock: never a guess.
        rate_guessed: false,
        sample_rate: live.sample_rate(),
        duration_s: live.duration_s(),
        bph: bph?,
        lift_deg: live.config().analysis.amplitude.lift_deg,
        escapement: live.config().analysis.amplitude.escapement,
        beats: live.beats().to_vec(),
        amplitude_windows: live.amplitude_windows().to_vec(),
        clipped_beats: live.clipped_beats().to_vec(),
        clipped_samples: 0,
        jumps: live.breaks().to_vec(),
        sided: Vec::new(),
        by_count: live.by_count().to_vec(),
        snippets: live.snippets(),
    };
    reading::mask_log(&mut log, &masked);
    log.jumps
        .extend(tg::clean::mask_breaks(&masked).iter().map(|b| b.audio_s));
    log.jumps.sort_by(f64::total_cmp);
    log.jumps.dedup();
    Some(log)
}

/// The cuts a reading of `log` is made at: every jump in its beats.
fn cuts(log: &BeatLog) -> Vec<tg::breaks::Break> {
    tg::breaks::with_jumps(Vec::new(), &log.jumps)
}

/// The file a finished test's results are kept in beside its take: the
/// desktop app's, so each program reads the other's.
pub use tg::library::POSITIONS_TEST_FILE as RESULTS_FILE;
/// The file's `format`.
pub const RESULTS_FORMAT: &str = "timegrapher.positions-test/1";
/// How long before a 24 Hours After test its full-wind test began, hours.
pub const FULL_WIND_HOURS: RangeInclusive<f64> = 12.0..=36.0;

/// A finished test's results as saved: a test just after winding, for the
/// 24 hour half, or a 24 hour half with the full-wind results it was set
/// against. The desktop app's `FullWind`, key for key.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Kept {
    pub format: String,
    /// When the test began: `2026-10-08T21:04:05.123Z`, and Unix seconds.
    pub began_utc: String,
    pub began_unix: f64,
    pub watch: String,
    pub calibre: String,
    #[serde(default)]
    pub bph: Option<u32>,
    #[serde(default)]
    pub lift_angle_deg: Option<f64>,
    #[serde(default)]
    pub settle_s: Option<f64>,
    #[serde(default)]
    pub measure_s: Option<f64>,
    /// Each position, in the order measured.
    pub positions: Vec<KeptRow>,
    /// For the 24 hour half: hours since the full-wind test began, to a
    /// tenth, and that test's results.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub wind_h: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub against: Option<Box<Kept>>,
    /// The figures are the listening's, not the take's sound read again.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub listened: bool,
}

/// One position's figures as saved.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct KeptRow {
    /// The position's code: DU, DD, CD, CL, CU, CR.
    pub position: String,
    pub rate_s_per_day: Option<f64>,
    pub amplitude_deg: Option<f64>,
    /// A size, from the unlock where found, ms.
    pub beat_error_ms: Option<f64>,
    #[serde(default)]
    pub beat_error_source: Option<BeatErrorSource>,
}

impl Kept {
    /// Read a saved test's results, or say why not.
    pub fn from_json(text: &str) -> Result<Kept, String> {
        let k: Kept =
            serde_json::from_str(text).map_err(|e| format!("not a saved Positions Test ({e})"))?;
        if k.format != RESULTS_FORMAT {
            return Err(format!("a format this app doesn't read ({})", k.format));
        }
        if k.positions.is_empty() {
            return Err("no positions in it".into());
        }
        Ok(k)
    }

    pub fn to_json(&self) -> String {
        serde_json::to_string_pretty(self).unwrap_or_default() + "\n"
    }

    /// The results kept in the take folder `dir`, if it holds any.
    pub fn in_take(dir: &std::path::Path) -> Option<Kept> {
        let text = std::fs::read_to_string(dir.join(RESULTS_FILE)).ok()?;
        Kept::from_json(&text).ok()
    }

    /// Its figures, as core reads them.
    pub fn figures(&self) -> Vec<SourcedFigures> {
        self.positions
            .iter()
            .filter_map(|k| {
                Some((
                    Position::parse(&k.position)?,
                    k.rate_s_per_day,
                    k.amplitude_deg,
                    k.beat_error_ms,
                    k.beat_error_source,
                    FigureSes::NONE,
                ))
            })
            .collect()
    }

    /// When it began, as the pane names it: "2026-10-08 21:04 UTC".
    pub fn began_text(&self) -> String {
        match (self.began_utc.get(..10), self.began_utc.get(11..16)) {
            (Some(d), Some(t)) => format!("{d} {t} UTC"),
            _ => self.began_utc.clone(),
        }
    }

    /// As a list to pick from names it: when it began and what it
    /// measured, "2026-10-27 18:58 UTC · 6 positions", or "… · Dial Up
    /// only" for a test stopped after one.
    pub fn choice_text(&self) -> String {
        let measured = match self.positions.as_slice() {
            [one] => format!(
                "{} only",
                Position::parse(&one.position).map_or(one.position.as_str(), |p| p.name())
            ),
            all => format!("{} positions", all.len()),
        };
        format!("{} · {measured}", self.began_text())
    }

    /// Its time, watch and calibre, on one line.
    pub fn line(&self) -> String {
        let mut parts = vec![self.began_text()];
        for s in [&self.watch, &self.calibre] {
            if !s.trim().is_empty() {
                parts.push(s.trim().to_string());
            }
        }
        parts.join(" · ")
    }
}

/// Unix seconds now.
pub fn unix_now() -> f64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map_or(0.0, |d| d.as_secs_f64())
}

/// The full-wind tests kept in the takes folder `takes` that began
/// [`FULL_WIND_HOURS`] before `now_unix`, newest first, each with its
/// take's folder: those a 24 Hours After test can be set against. A 24
/// hour half's own results are never among them.
pub fn full_winds_in(takes: &std::path::Path, now_unix: f64) -> Vec<(std::path::PathBuf, Kept)> {
    let Ok(dir) = std::fs::read_dir(takes) else {
        return Vec::new();
    };
    let mut out: Vec<(std::path::PathBuf, Kept)> = dir
        .flatten()
        .filter_map(|e| Some((e.path(), Kept::in_take(&e.path())?)))
        .filter(|(_, k)| k.wind_h.is_none())
        .filter(|(_, k)| FULL_WIND_HOURS.contains(&((now_unix - k.began_unix) / 3600.0)))
        .collect();
    out.sort_by(|a, b| b.1.began_unix.total_cmp(&a.1.began_unix));
    out
}

/// A guided Positions Test under way or finished.
pub struct Test {
    order: Vec<Position>,
    /// The beat rate set, for the readings; None on Auto.
    pub bph_set: Option<u32>,
    pub lift_deg: Option<f64>,
    /// The calibre the readings were read with, as its lift angle and set
    /// rate are: a report says what its figures were read at (DECISIONS 75).
    pub calibre: String,
    pub step: usize,
    /// When the watch was put in this step's position, seconds of sound.
    start: Option<f64>,
    /// When the test began: the first position's first start.
    began: Option<f64>,
    /// The measured stretch of each position done so far.
    spans: Vec<(Position, f64, f64)>,
    /// The time the test didn't use in the steps before this one.
    unused: Vec<(f64, f64, &'static str)>,
    /// Each position's reading as soon as it is measured, in order.
    done: Vec<Reading>,
    /// The readings, once the test has ended.
    pub readings: Option<Vec<Reading>>,
    pub settle_s: f64,
    pub measure_s: f64,
    paused: Option<f64>,
    /// When live's template built again took over as the positions so far
    /// were read: a switch since reads them again.
    read_after_switch: Option<f64>,
    /// Whether all six were measured, or the test was stopped part way.
    pub whole: bool,
    /// When the test was started, Unix seconds.
    pub began_unix: f64,
    /// For the 24 hour half: the full-wind test it follows, and the hours
    /// since that one began, to a tenth (the readings' `wind_h`).
    pub full: Option<(Kept, f64)>,
    /// The names the test's words give positions in (#1994).
    pub names: PositionNames,
}

impl Test {
    /// The test with the positions named in `names` (#1994): its titles,
    /// buttons, chips and status say each position so, as the desktop
    /// app's test does. Its codes, which match positions, stay.
    pub fn named(mut self, names: PositionNames) -> Self {
        self.names = names;
        self
    }

    pub fn new(settle_s: f64, measure_s: f64) -> Self {
        let within = |v: f64, r: &RangeInclusive<f64>, or: f64| {
            if v.is_finite() {
                v.clamp(*r.start(), *r.end())
            } else {
                or
            }
        };
        Test {
            order: ORDER.to_vec(),
            bph_set: None,
            lift_deg: None,
            calibre: String::new(),
            step: 0,
            start: None,
            began: None,
            spans: Vec::new(),
            unused: Vec::new(),
            done: Vec::new(),
            readings: None,
            settle_s: within(settle_s, &SETTLE_RANGE, tg::take::SETTLE_S),
            measure_s: within(measure_s, &MEASURE_RANGE, MEASURE_S),
            paused: None,
            read_after_switch: None,
            whole: false,
            began_unix: unix_now(),
            full: None,
            names: PositionNames::default(),
        }
    }

    /// The same six positions again, after the full-wind test `full`,
    /// with the watch neither wound nor worn since.
    pub fn after(mut self, full: Kept) -> Self {
        let h = tg::full_wind::hours_since(full.began_unix, self.began_unix);
        self.full = Some((full, h.max(0.1)));
        self
    }

    /// Hours since the watch was fully wound: none for a full-wind test.
    pub fn wind_h(&self) -> Option<f64> {
        self.full.as_ref().map(|f| f.1)
    }

    /// When the test was started: `2026-10-08T21:04:05.123Z`.
    pub fn began_utc(&self) -> String {
        tg::recorder::utc(std::time::UNIX_EPOCH + std::time::Duration::from_secs_f64(self.began_unix))
    }

    /// The lifts of the full-wind test and of this one, None where not
    /// recorded: do amplitudes compare.
    pub fn lifts(&self) -> [Option<f64>; 2] {
        [
            self.full.as_ref().and_then(|(f, _)| f.lift_angle_deg),
            self.lift_deg,
        ]
    }

    /// The finished test's results, to keep beside its take. None for a
    /// test still running, or one that measured nothing.
    pub fn kept(&self, about: &About) -> Option<Kept> {
        // A test with no figure in any row is no test to keep, nor to set
        // a later one against (DECISIONS 81).
        let readings = self.readings.as_ref().filter(|r| {
            r.iter().any(|r| {
                let m = &r.measurement;
                m.rate_s_per_day.is_some() || m.amplitude_deg.is_some() || m.beat_error().is_some()
            })
        })?;
        Some(Kept {
            format: RESULTS_FORMAT.into(),
            began_utc: self.began_utc(),
            began_unix: self.began_unix,
            watch: about.watch.trim().to_string(),
            calibre: about.calibre.clone(),
            bph: about.bph,
            lift_angle_deg: Some(about.lift_deg),
            settle_s: Some(self.settle_s),
            measure_s: Some(self.measure_s),
            positions: readings
                .iter()
                .map(|r| KeptRow {
                    position: r.position.common().to_string(),
                    rate_s_per_day: r.measurement.rate_s_per_day,
                    amplitude_deg: r.measurement.amplitude_deg,
                    beat_error_ms: r.measurement.beat_error(),
                    beat_error_source: r.measurement.beat_error_source,
                })
                .collect(),
            wind_h: self.wind_h(),
            against: self.full.as_ref().map(|f| Box::new(f.0.clone())),
            // Read from the beats heard, not from the saved sound again.
            listened: true,
        })
    }

    /// The full-wind test's figures and the hours since, for a report.
    pub fn earlier(&self) -> Option<(Vec<SourcedFigures>, f64)> {
        self.full.as_ref().map(|(f, h)| (f.figures(), *h))
    }

    pub fn order(&self) -> &[Position] {
        &self.order
    }

    pub fn running(&self) -> bool {
        self.readings.is_none()
    }

    pub fn position(&self) -> Position {
        self.order[self.step.min(self.order.len() - 1)]
    }

    /// The measured stretch of each position done so far.
    pub fn stretches(&self) -> &[(Position, f64, f64)] {
        &self.spans
    }

    pub fn next_position(&self) -> Option<Position> {
        self.order.get(self.step + 1).copied()
    }

    /// Seconds of this step's settle still to come at `now`.
    pub fn settling_left(&self, now: f64) -> Option<f64> {
        if self.readings.is_some() {
            return None;
        }
        let (from, _) = self.window(self.start?);
        (now < from).then_some(from - now)
    }

    /// Move the test on to `now`, seconds of the session's sound. Records
    /// the position's measured stretch once it is complete.
    pub fn tick(&mut self, now: f64) -> Phase {
        if self.readings.is_some() {
            return Phase::Finished;
        }
        if self.paused.is_some() {
            return Phase::Paused;
        }
        let start = *self.start.get_or_insert(now);
        self.began.get_or_insert(start);
        if let Some(left) = self.settling_left(now) {
            return Phase::Settling(left);
        }
        let (from, to) = self.window(start);
        if now < to {
            return Phase::Measuring(now - from);
        }
        if self.spans.len() <= self.step {
            self.spans.push((self.position(), from, to));
        }
        Phase::Turn
    }

    /// Where the test is at `now`, without moving it on.
    pub fn phase_at(&self, now: f64) -> Phase {
        if self.readings.is_some() {
            return Phase::Finished;
        }
        if self.paused.is_some() {
            return Phase::Paused;
        }
        let Some(start) = self.start else {
            return Phase::Settling(self.settle_s);
        };
        let (from, to) = self.window(start);
        if now < from {
            Phase::Settling(from - now)
        } else if now < to {
            Phase::Measuring(now - from)
        } else {
            Phase::Turn
        }
    }

    /// Stop settling or measuring this position at `now`, until Resume.
    pub fn pause(&mut self, now: f64) {
        if self.paused.is_some() || self.readings.is_some() {
            return;
        }
        self.close_step(now, true);
        self.spans.truncate(self.step);
        self.done.truncate(self.step);
        self.start = None;
        self.paused = Some(now);
    }

    /// Settle and measure this position again, from `now`.
    pub fn resume(&mut self, now: f64) {
        if let Some(p) = self.paused.take() {
            if now > p {
                self.unused.push((p, now, NOT_USED));
            }
            self.start = Some(now);
        }
    }

    /// Read the positions measured so far again as the test goes on: what
    /// they rest on has changed (DECISIONS 75).
    pub fn read_again(&mut self) {
        if self.readings.is_none() {
            self.done.clear();
        }
    }

    /// Whether a position's stretch is measured but not yet read.
    pub fn needs_reading(&self) -> bool {
        self.done.len() < self.spans.len()
    }

    /// The readings so far: each position measured, in order.
    pub fn readings_so_far(&self) -> &[Reading] {
        self.readings.as_deref().unwrap_or(&self.done)
    }

    /// On to the next position, from `now`. Returns it, or None after the
    /// last, when the readings are to be made.
    pub fn advance(&mut self, now: f64) -> Option<Position> {
        self.close_step(now, false);
        self.step += 1;
        self.start = Some(now);
        self.order.get(self.step).copied()
    }

    /// Measure this position again from `now`.
    pub fn redo(&mut self, now: f64) {
        if self.paused.is_some() {
            return self.resume(now);
        }
        self.close_step(now, true);
        self.spans.truncate(self.step);
        self.done.truncate(self.step);
        self.start = Some(now);
    }

    /// The time the test doesn't use, up to `now`: the time before it
    /// began, each settling, and what came between a measurement's end
    /// (or a measurement given up) and the next start.
    pub fn unused(&self, now: f64) -> Vec<(f64, f64, &'static str)> {
        let mut out: Vec<_> = self
            .began
            .filter(|&b| b > 0.0)
            .map(|b| (0.0, b, BEFORE_TEST))
            .into_iter()
            .collect();
        out.extend(self.unused.iter().copied());
        // Once finished, the last step was closed as the test ended.
        if let (Some(s), None) = (self.start, &self.readings) {
            out.extend(self.step_unused(s, now, false));
        }
        if let Some(p) = self.paused.filter(|&p| now > p) {
            out.push((p, now, NOT_USED));
        }
        out
    }

    /// One attempt at a position, started at `start`, seen at `now`.
    fn step_unused(&self, start: f64, now: f64, given_up: bool) -> Vec<(f64, f64, &'static str)> {
        let mut out = Vec::new();
        if now <= start {
            return out;
        }
        let (settled, end) = self.window(start);
        if settled > start {
            out.push((start, now.min(settled), SETTLING));
        }
        if given_up && now > settled {
            out.push((settled, now, NOT_USED));
        } else if now > end {
            out.push((end, now, NOT_USED));
        }
        out
    }

    /// The test ended at `now` before it finished: what this position
    /// measured so far isn't used either.
    pub fn stop(&mut self, now: f64) {
        // A position already measured, waiting to be turned, keeps its
        // measurement: only the wait since is unused.
        let measured = self.spans.len() > self.step;
        self.close_step(now, !measured);
        if let Some(p) = self.paused.take().filter(|&p| now > p) {
            self.unused.push((p, now, NOT_USED));
        }
        self.start = None;
    }

    /// Keep this attempt's unused time, at `now` as it ends.
    fn close_step(&mut self, now: f64, given_up: bool) {
        if let Some(s) = self.start {
            let u = self.step_unused(s, now, given_up);
            self.unused.extend(u);
        }
    }

    /// The stretches the test measures, up to `now`: each position done,
    /// and the one under way as far as it has got.
    pub fn measured(&self, now: f64) -> Vec<(f64, f64)> {
        let mut out: Vec<(f64, f64)> = self.spans.iter().map(|&(_, a, b)| (a, b)).collect();
        if let (Some(s), None, true) = (self.start, &self.readings, self.spans.len() <= self.step) {
            let (from, to) = self.window(s);
            out.extend((now > from).then(|| (from, now.min(to))));
        }
        out
    }

    /// What a position started at `start` measures, as core places a
    /// session entry's.
    fn window(&self, start: f64) -> (f64, f64) {
        tg::take::measured(
            start,
            f64::INFINITY,
            Some(self.settle_s),
            Some(self.measure_s),
        )
    }

    /// Read each position's stretch of the session, as `session` reads a
    /// recording after its settling time: the test's readings.
    pub fn finish(&mut self, log: &BeatLog, clock: Option<&ClockFit>) {
        let readings = self
            .spans
            .iter()
            .enumerate()
            .filter_map(|(i, &(_, from, to))| self.reading(i, from, to, log, clock))
            .collect();
        self.readings = Some(readings);
    }

    /// End the test with no beat to read its stretches by: the positions
    /// read so far are its readings.
    pub fn end_unread(&mut self) {
        self.readings = Some(std::mem::take(&mut self.done));
    }

    /// Whether the positions read so far were read before live's template
    /// built again took over at `switch`, and are to be read again.
    pub fn read_after(&self, switch: Option<f64>) -> bool {
        self.readings.is_none() && switch != self.read_after_switch
    }

    /// Read each position measured and not yet read, once the sound up to
    /// its end is settled (`settled_s`); with live's template built again
    /// at `switch` since the positions so far were read, all of them.
    pub fn read_on(
        &mut self,
        log: &BeatLog,
        clock: Option<&ClockFit>,
        settled_s: f64,
        switch: Option<f64>,
    ) {
        if self.readings.is_some() {
            return;
        }
        if switch != self.read_after_switch {
            self.read_after_switch = switch;
            self.done.clear();
        }
        while self.done.len() < self.spans.len() {
            let i = self.done.len();
            let (_, from, to) = self.spans[i];
            if to > settled_s {
                break;
            }
            match self.reading(i, from, to, log, clock) {
                Some(r) => self.done.push(r),
                None => break,
            }
        }
    }

    /// Step `i`'s stretch of the session, `from` to `to` seconds.
    fn reading(
        &self,
        i: usize,
        from: f64,
        to: f64,
        log: &BeatLog,
        clock: Option<&ClockFit>,
    ) -> Option<Reading> {
        // Cut at every jump in the beats, as the whole take is.
        let jumps = cuts(log);
        // A stop too short for its own ± borrows its noise only from the
        // test's stops, never the turns between (core's rule).
        let mut stops: Vec<(f64, f64)> = self.spans.iter().map(|&(_, a, b)| (a, b)).collect();
        if !stops.contains(&(from, to)) {
            stops.push((from, to));
        }
        stops.sort_by(|a, b| a.0.total_cmp(&b.0));
        let mut measurement: Measurement =
            reading::measure_reading(log, clock, &jumps, &[], (from, to), &stops);
        // On Auto, a lock off every standard rate gives no rate in s/d.
        measurement.judge_lock(self.bph_set, log);
        let p = *self.order.get(i)?;
        let mut r = reading_of(p, to - from, log.bph, self.bph_set, measurement);
        r.wind_h = self.wind_h();
        Some(r)
    }

    /// The step's title: "Crown Down (CD, 3 of 6)", in the 24 hour half
    /// "Dial Up (DU, 1 of 6, 24.1 h After Full Wind)".
    fn step_title(&self, step: usize) -> String {
        let i = step.min(self.order.len() - 1);
        let p = self.order[i];
        let (name, code) = (p.words_in(self.names), p.short_in(self.names));
        let (n, of) = (i + 1, self.order.len());
        match self.wind_h() {
            Some(h) => format!("{name} ({code}, {n} of {of}, {h:.1} h After Full Wind)"),
            None => format!("{name} ({code}, {n} of {of})"),
        }
    }

    /// The step panel's title, what is happening, and how far through its
    /// settling and measuring the position is. The desktop app's words.
    fn phase_words(&self, phase: Phase) -> (String, String, f64) {
        let (settle, measure) = (self.settle_s, self.measure_s);
        let step = self.step;
        match phase {
            Phase::Settling(left) => (
                self.step_title(step),
                format!(
                    "Letting the watch settle, {:.0} s",
                    tg::measure::settle_seconds(left)
                ),
                (settle - left) / (settle + measure),
            ),
            Phase::Measuring(done) => (
                self.step_title(step),
                format!(
                    "Measuring, {done:.0} s of {}",
                    figure_text::duration_text(measure)
                ),
                (settle + done) / (settle + measure),
            ),
            Phase::Paused => (
                self.step_title(step),
                format!(
                    "Paused. Resume settles and measures {} again from the start; until \
                     then the strip marks the time {NOT_USED}.",
                    self.position().words_in(self.names),
                ),
                0.0,
            ),
            Phase::Turn => match self.next_position() {
                Some(p) => (
                    format!("Next: {} ({})", p.words_in(self.names), p.short_in(self.names)),
                    format!(
                        "Turn the watch to it, then press Start {} Measurement. Until then \
                         the strip marks it Not Used.",
                        p.short_in(self.names)
                    ),
                    1.0,
                ),
                None => (
                    "All six positions measured".to_string(),
                    "Reading them together and keeping the take…".to_string(),
                    1.0,
                ),
            },
            Phase::Finished => (format!("{NAME} done"), String::new(), 1.0),
        }
    }

    /// The step's buttons for this phase: the first slot's, then Restart.
    fn buttons(&self, phase: Phase) -> (Value, Value) {
        let p = self.position();
        let (code, name) = (p.short_in(self.names), p.words_in(self.names));
        let state = name.to_lowercase();
        let button = |label: String, action: &str, primary: bool, hint: String| {
            json!({ "label": label, "action": action, "primary": primary, "hint": hint })
        };
        match phase {
            Phase::Turn => match self.next_position() {
                // The sixth measured: the test ends by itself.
                None => (Value::Null, Value::Null),
                Some(next) => (
                    button(
                        format!("Start {} Measurement", next.short_in(self.names)),
                        "next",
                        true,
                        format!(
                            "Press once the watch is {}: it settles for {}, then {} is \
                             measured for {}",
                            next.words_in(self.names).to_lowercase(),
                            figure_text::duration_text(self.settle_s),
                            next.words_in(self.names),
                            figure_text::duration_text(self.measure_s)
                        ),
                    ),
                    button(
                        format!("Restart {code} Measurement"),
                        "redo",
                        false,
                        format!(
                            "The {name} measurement was disturbed (a knock, a noise): put the \
                             watch back {state} and settle and measure it again"
                        ),
                    ),
                ),
            },
            Phase::Paused => (
                button(
                    "Resume".into(),
                    "resume",
                    true,
                    format!("Settle and measure {name} again from now, with the watch {state}"),
                ),
                Value::Null,
            ),
            Phase::Settling(_) | Phase::Measuring(_) => (
                button(
                    "Pause".into(),
                    "pause",
                    false,
                    format!(
                        "Hold the test here, to deal with the watch or the room. What \
                         {name} measured so far isn't used: Resume settles and measures it \
                         again from the start."
                    ),
                ),
                button(
                    format!("Restart {code} Measurement"),
                    "redo",
                    false,
                    format!("Settle and measure {name} again from now, as after a knock"),
                ),
            ),
            Phase::Finished => (Value::Null, Value::Null),
        }
    }

    /// What Stop Test keeps, for its question: the positions measured, or
    /// where no beat can read them (`readable` false, on Auto with nothing
    /// locked), none (DECISIONS 81).
    pub fn kept_so_far(&self, readable: bool) -> String {
        match if readable { self.spans.len() } else { self.readings_so_far().len() } {
            0 => "The take so far is kept, with no position read yet.".to_string(),
            1 => "The 1 position measured so far is kept.".to_string(),
            n => format!("The {n} positions measured so far are kept."),
        }
    }

    /// What the status line and the Listen card say of the test, and what
    /// the strip marks: the part of the test every screen shows.
    pub fn summary(&self, now: f64, readable: bool) -> Value {
        let phase = self.phase_at(now);
        let p = self.position();
        let n = self.order.len();
        json!({
            "name": NAME,
            "running": self.running(),
            "phase": phase.word(),
            "step": self.step.min(n - 1) + 1,
            "of": n,
            "code": p.common(),
            // "CR, 6 of 6", as the status line names the step, in the names chosen.
            "status": format!("{}, {} of {n}", p.short_in(self.names), self.step.min(n - 1) + 1),
            "whole": self.whole,
            "measured_count": self.spans.len(),
            "stop_question": format!("Stop the {NAME}?"),
            "stop_text": self.kept_so_far(readable),
            "unused": self.unused(now).iter().map(|&(a, b, why)| json!({
                "from_s": a, "to_s": b, "label": why, "settling": why == SETTLING,
            })).collect::<Vec<_>>(),
            "measured": self.measured(now),
        })
    }

    /// The pane's document: the step panel while the test runs, then the
    /// table. `live` is the figures so far of the position being measured.
    pub fn doc(&self, now: f64, live: Option<[Option<f64>; 3]>) -> Value {
        let phase = self.phase_at(now);
        let (title, detail, progress) = self.phase_words(phase);
        let (first, restart) = self.buttons(phase);
        let status = match phase {
            Phase::Settling(_) => Some("Settling…"),
            Phase::Measuring(_) => Some("Measuring…"),
            Phase::Paused => Some("Paused"),
            Phase::Turn if self.needs_reading() => Some("Reading…"),
            _ => None,
        };
        let live = live.filter(|_| matches!(phase, Phase::Measuring(_)));
        let readings = self.readings_so_far();
        let banner = self.running().then(|| {
            json!({
                "title": title,
                "detail": detail,
                "progress": progress.clamp(0.0, 1.0),
                "phase": phase.word(),
                "first": first,
                "restart": restart,
                "chips": self.order.iter().enumerate().map(|(i, p)| json!({
                    "code": p.common(),
                    "short": p.short_in(self.names),
                    "state": match i.cmp(&self.step) {
                        std::cmp::Ordering::Less => "done",
                        std::cmp::Ordering::Equal if self.spans.len() > i => "done",
                        std::cmp::Ordering::Equal => "now",
                        std::cmp::Ordering::Greater => "todo",
                    },
                })).collect::<Vec<_>>(),
                // The position the watch is to be in, for its drawing.
                "position": crate::session::position_doc(match phase {
                    Phase::Turn => self.next_position().unwrap_or(self.position()),
                    _ => self.position(),
                }),
            })
        });
        let stopped_unmeasured = self.readings.as_ref().is_some_and(Vec::is_empty)
            && self.spans.is_empty();
        let mut doc = table_doc(readings, &self.order, status, live);
        doc["kind"] = json!("test");
        doc["heading"] = json!(match self.wind_h() {
            Some(h) => format!("This Test, {} h After Full Wind", figure_text::fixed_text(h, 1)),
            None => "This Test".to_string(),
        });
        if let Some((full, hours)) = &self.full {
            let figures = text_report::figures(readings);
            // The lines show both tests, as core lays them out.
            let all = position_line::test_lines(
                Some(*hours),
                &figures,
                &[],
                Some(&full.figures()),
                self.lifts(),
            );
            doc["lines"] = json!([all.rate, all.amplitude, all.beat_error]
                .iter()
                .filter(|l| l.axis.is_some())
                .map(line_doc)
                .collect::<Vec<_>>());
            // The full-wind test's own table, its rows in this test's order.
            let mut earlier = full.figures();
            earlier.sort_by_key(|f| {
                self.order.iter().position(|&p| p == f.0).unwrap_or(self.order.len())
            });
            let mut table = kept_table_doc(&earlier, &self.order);
            table["heading"] = json!("Full Wind");
            table["heading_hint"] = json!(
                "The results loaded from the test just after winding, to set this test against"
            );
            table["line"] = json!(full.line());
            doc["earlier"] = table;
            doc["comparison"] = json!(comparison_doc(full, *hours, &figures, self.lifts()));
        }
        doc["heading_hint"] = json!(
            "Each position's figures as soon as it is measured, read the same way as \
             the command line reads them"
        );
        doc["banner"] = json!(banner);
        doc["running"] = json!(self.running());
        let unread = self.readings.as_ref().is_some_and(Vec::is_empty) && !self.spans.is_empty();
        doc["note"] = json!(match (stopped_unmeasured, unread) {
            (true, _) => Some("The test was stopped before any position was measured."),
            (false, true) => Some("No regular beat was heard to read the positions by."),
            _ => None,
        });
        doc["footer"] = json!(format!(
            "Each position settles {} and is measured for {}. Beat error is a size: \
             which beat is longer depends on the beat the analysis locked on first. \
             Keep the take to keep the results with the sound: they are shown as they \
             were when it is opened again. Read again by the positions it marks, as the \
             command line reads a take, its sound gives other stretches.",
            figure_text::duration_text(self.settle_s),
            figure_text::duration_text(self.measure_s)
        ));
        doc
    }
}

/// A Positions Test kept with its take, for the pane when the take is
/// opened again: its own results as `positions-test.json` keeps them, and
/// the full-wind test it was set against, where it was the 24 hour half.
/// The take's sound read again by the positions it marks reads other
/// stretches: the test's opening settle, its measuring windows and its
/// pauses and restarts are not in the take (DECISIONS 76).
pub fn kept_doc(kept: &Kept) -> Value {
    let figures = kept.figures();
    let mut doc = kept_table_doc(&figures, &ORDER);
    doc["kind"] = json!("test");
    doc["heading"] = json!(match kept.wind_h {
        Some(h) => format!("This Test, {} h After Full Wind", figure_text::fixed_text(h, 1)),
        None => "This Test".to_string(),
    });
    doc["heading_hint"] = json!("The test's results as they were kept with its take");
    doc["line"] = json!(kept.line());
    doc["lines"] = json!(lines_doc(&figures));
    if let (Some(full), Some(hours)) = (kept.against.as_deref(), kept.wind_h) {
        let lifts = [full.lift_angle_deg, kept.lift_angle_deg];
        let all = position_line::test_lines(Some(hours), &figures, &[], Some(&full.figures()), lifts);
        doc["lines"] = json!([all.rate, all.amplitude, all.beat_error]
            .iter()
            .filter(|l| l.axis.is_some())
            .map(line_doc)
            .collect::<Vec<_>>());
        let mut table = kept_table_doc(&full.figures(), &ORDER);
        table["heading"] = json!("Full Wind");
        table["heading_hint"] = json!("The test just after winding that this one was set against");
        table["line"] = json!(full.line());
        doc["earlier"] = table;
        doc["comparison"] = json!(comparison_doc(full, hours, &figures, lifts));
    }
    doc["banner"] = Value::Null;
    doc["running"] = json!(false);
    doc["note"] = Value::Null;
    doc["footer"] = json!(format!(
        "The test's results as they were kept with its take (positions-test.json), read as it \
         ran: each position settled {} and was measured for {}. The take's sound read again \
         by the positions it marks reads other stretches, as the test's measuring windows, \
         pauses and restarts are not in the take.",
        kept.settle_s.map_or_else(|| "as set".to_string(), figure_text::duration_text),
        kept.measure_s.map_or_else(|| "as set".to_string(), figure_text::duration_text),
    ));
    doc
}

/// A position's reading as core's reports take one.
fn reading_of(
    p: Position,
    seconds: f64,
    bph: u32,
    bph_set: Option<u32>,
    measurement: Measurement,
) -> Reading {
    Reading {
        bph_set,
        bph_set_from: None,
        label: p.name().to_string(),
        position: p,
        wind_h: None,
        date: None,
        notes: None,
        duration_s: seconds,
        bph,
        measurement,
        cycles: Vec::new(),
        shape: None,
        reference: None,
    }
}

/// The figures as a table writes them, by core's `figure_text`: signed or
/// plain, with a true minus, no sign on a zero, a dash when missing.
fn signed(v: Option<f64>, d: usize) -> String {
    v.map_or_else(
        || "—".to_string(),
        |x| figure_text::true_minus(&figure_text::signed_text(x, d)),
    )
}

fn plain(v: Option<f64>, d: usize) -> String {
    v.map_or_else(
        || "—".to_string(),
        |x| figure_text::true_minus(&figure_text::fixed_text(x, d)),
    )
}

/// A cell's figure with its ± after it where core gives one.
fn with_pm(v: Option<f64>, se: Option<f64>, d: usize, signed: bool) -> String {
    v.map_or_else(
        || "—".to_string(),
        |x| figure_text::true_minus(&figure_text::figure_with_pm(x, se, d, signed)),
    )
}

/// A duration as the table writes it: "35 s", "4 min 10 s", "1 h 5 min".
fn table_duration(v: f64) -> String {
    let s = v.round().max(0.0) as u64;
    match (s / 3600, s % 3600 / 60, s % 60) {
        (0, 0, s) => format!("{s} s"),
        (0, m, 0) => format!("{m} min"),
        (0, m, s) => format!("{m} min {s} s"),
        (h, 0, _) => format!("{h} h"),
        (h, m, _) => format!("{h} h {m} min"),
    }
}

fn label(p: Position) -> String {
    p.display_label()
}

/// A row's figures as core read them, beside the cells' text.
fn values(rate: Option<f64>, amplitude: Option<f64>, beat_error: Option<f64>) -> Value {
    json!({ "rate": rate, "amplitude": amplitude, "beat_error": beat_error })
}

/// One position line as the pane draws it: core's lanes, averages and
/// axis, with each lane's ± bar by core's `pm_bar`.
fn line_doc(line: &PositionLine) -> Value {
    let mut doc = json!(line);
    let bars: Vec<Option<[f64; 2]>> = line
        .lanes
        .iter()
        .map(|l| position_line::pm_bar(line.series, l))
        .collect();
    doc["bars"] = json!(bars);
    doc
}

/// The lines drawn beside a table of `figures`: core's `test_lines`, each
/// measure's that has something to draw.
fn lines_doc(figures: &[SourcedFigures]) -> Vec<Value> {
    let all = position_line::test_lines(None, figures, &[], None, [None; 2]);
    [all.rate, all.amplitude, all.beat_error]
        .iter()
        .filter(|l| l.axis.is_some())
        .map(line_doc)
        .collect()
}

/// The Average and Largest Difference rows, the lines under the table and
/// the dimming's key, from core's values over the positions.
fn summary_into(doc: &mut Value, ix: &StateIndices, averaged: bool, any_dimmed: bool, read: usize) {
    doc["average"] = json!(averaged.then(|| json!({
        "label": tg::poise_picture::AVERAGE,
        "of": format!("{read} of 6"),
        "rate": signed(ix.x, base::RATE),
        "amplitude": plain(ix.amplitude_mean, base::AMPLITUDE),
        "beat_error": plain(ix.beat_error_mean, base::BEAT_ERROR),
        "beat_error_hover": reading::beat_error_source_label(ix.beat_error_source),
    })));
    doc["largest"] = json!(averaged.then(|| json!({
        "label": "Largest Difference",
        "hint": "Between the positions read: the highest rate, amplitude or beat error less the lowest",
        "rate": plain(ix.d_rate, base::RATE),
        "amplitude": plain(ix.d_amplitude, base::AMPLITUDE),
        "beat_error": plain(ix.d_beat_error, base::BEAT_ERROR),
    })));
    let mut facts: Vec<String> =
        ix.beat_error_max_sentence(PositionNames::default()).into_iter().collect();
    if ix.dvh_rate.is_some() || ix.dvh_amplitude.is_some() {
        facts.push(format!(
            "Vertical less horizontal: {} s/d in rate, {}° in amplitude.",
            signed(ix.dvh_rate, base::RATE),
            signed(ix.dvh_amplitude, base::AMPLITUDE)
        ));
    }
    doc["facts"] = json!(facts);
    doc["dim_key"] = json!(any_dimmed.then_some(tg::grey_beat_error_key!()));
    doc["beat_error_head_hint"] = json!(format!(
        "As a size, from the unlock, or from the drop where the unlock isn't found. {}",
        tg::grey_beat_error_key!()
    ));
}

/// The table of a guided test's `readings`, with the figures `timegrapher
/// session` prints for the same stretches and its position names: the
/// rows read, then each position of `order` not yet read, the first of
/// them with what the test is doing (`status`) or its figures so far
/// (`live`).
fn table_doc(
    readings: &[Reading],
    order: &[Position],
    status: Option<&str>,
    live: Option<[Option<f64>; 3]>,
) -> Value {
    let figures = text_report::figures(readings);
    let ix = reading::sourced_indices_over(None, &figures, order);
    // From Average only once there is an average.
    let averaged = reading::has_mean(figures.iter().map(|f| f.1));
    let mut notes: Vec<String> = readings
        .iter()
        .flat_map(|r| text_report::conditions(&label(r.position), r.bph_set, &r.measurement))
        .collect();
    notes.extend(ix.beat_error_note(label));
    let mut rows: Vec<Value> = figures
        .iter()
        .zip(readings)
        .map(|(&(p, rate, amp, be, source, pm), r)| {
            json!({
                "code": p.common(),
                "label": label(p),
                "state": "read",
                "duration": table_duration(r.duration_s),
                "rate": with_pm(rate, pm.rate, base::RATE, true),
                "from_average": signed(
                    rate.zip(ix.x).filter(|_| averaged).map(|(x, x0)| x - x0),
                    base::RATE,
                ),
                "amplitude": with_pm(amp, pm.amplitude, base::AMPLITUDE, false),
                "beat_error": with_pm(be, pm.beat_error, base::BEAT_ERROR, false),
                "beat_error_dimmed": BeatErrorSource::greyed(source),
                "beat_error_hover": reading::beat_error_source_label(source),
                "values": values(rate, amp, be),
            })
        })
        .collect();
    let any_dimmed = figures.iter().any(|f| BeatErrorSource::greyed(f.4));
    let mut status = status;
    for &p in order.iter().filter(|p| figures.iter().all(|f| f.0 != **p)) {
        let mut row = json!({ "code": p.common(), "label": label(p), "state": "todo" });
        if let Some(s) = status.take() {
            match live {
                // Being measured, with 10 s or more: its figures so far.
                Some([rate, amp, be]) => {
                    row["state"] = json!("live");
                    row["hint"] = json!("Being measured: its figures so far");
                    row["rate"] = json!(signed(rate, base::RATE));
                    row["amplitude"] = json!(plain(amp, base::AMPLITUDE));
                    row["beat_error"] = json!(plain(be, base::BEAT_ERROR));
                }
                None => {
                    row["state"] = json!("status");
                    row["status"] = json!(s);
                }
            }
        }
        rows.push(row);
    }
    let mut doc = json!({
        "rows": rows,
        "read": figures.len(),
        "notes": notes,
        "lines": lines_doc(&figures),
        "has_duration": false,
    });
    summary_into(&mut doc, &ix, averaged, any_dimmed, figures.len());
    doc
}

/// The table of an earlier test's saved figures: its rows, Average,
/// Largest Difference and the lines under them, with no ± (a saved test
/// keeps none).
fn kept_table_doc(figures: &[SourcedFigures], order: &[Position]) -> Value {
    let ix = reading::sourced_indices_over(None, figures, order);
    let averaged = reading::has_mean(figures.iter().map(|f| f.1));
    let rows: Vec<Value> = figures
        .iter()
        .map(|&(p, rate, amp, be, source, _)| {
            json!({
                "code": p.common(),
                "label": label(p),
                "state": "read",
                "rate": signed(rate, base::RATE),
                "from_average": signed(
                    rate.zip(ix.x).filter(|_| averaged).map(|(x, x0)| x - x0),
                    base::RATE,
                ),
                "amplitude": plain(amp, base::AMPLITUDE),
                "beat_error": plain(be, base::BEAT_ERROR),
                "beat_error_dimmed": BeatErrorSource::greyed(source),
                "beat_error_hover": reading::beat_error_source_label(source),
                "values": values(rate, amp, be),
            })
        })
        .collect();
    let any_dimmed = figures.iter().any(|f| BeatErrorSource::greyed(f.4));
    let mut doc = json!({
        "rows": rows,
        "read": figures.len(),
        "notes": ix.beat_error_note(label).into_iter().collect::<Vec<_>>(),
        "has_duration": false,
    });
    summary_into(&mut doc, &ix, averaged, any_dimmed, figures.len());
    doc
}

/// The two tests side by side, by core's `session::comparison`: each
/// position's rate and amplitude at full wind and after, and the change,
/// then Im and Ie in core's names. None until a position is in both.
fn comparison_doc(
    full: &Kept,
    hours: f64,
    later: &[SourcedFigures],
    lifts: [Option<f64>; 2],
) -> Option<Value> {
    let c = reading::comparison(&full.figures(), hours, later, lifts)?;
    let h = format!("{:.1} h", c.hours);
    let rows: Vec<Value> = c
        .rows
        .iter()
        .map(|(p, v)| {
            json!({
                "label": label(*p),
                "cells": [
                    signed(v[0], base::RATE),
                    signed(v[1], base::RATE),
                    signed(v[2], base::RATE),
                    plain(v[3], base::AMPLITUDE),
                    plain(v[4], base::AMPLITUDE),
                    signed(v[5], base::AMPLITUDE),
                ],
                "values": v,
            })
        })
        .collect();
    Some(json!({
        "hours": c.hours,
        "heading": format!("Full Wind and {h} After"),
        "columns": [
            { "name": "Rate at Full", "unit": "s/d", "hint": "Rate at full wind (s/d)" },
            { "name": format!("Rate at {h}"), "unit": "s/d", "hint": format!("Rate {h} after full wind (s/d)") },
            { "name": "Rate Change", "unit": "s/d", "hint": "The later rate less the full-wind one (s/d)", "strong": true },
            { "name": "Amplitude at Full", "unit": "°", "hint": "Amplitude at full wind (degrees)" },
            { "name": format!("Amplitude at {h}"), "unit": "°", "hint": format!("Amplitude {h} after full wind (degrees)") },
            { "name": "Amplitude Change", "unit": "°", "hint": "The later amplitude less the full-wind one (degrees)", "strong": true },
        ],
        "rows": rows,
        "line": format!(
            "{}: {} s/d. {}: {} s/d.",
            reading::IM_NAME,
            signed(c.im, base::RATE),
            reading::IE_NAME,
            plain(c.ie, base::RATE)
        ),
        "line_hint": "Im: the largest change over the positions without crown right (12H), as NIHS 93-10 \
takes it. Ie: the size of the mean rate's change over the positions measured both times.",
        "note": c.amplitude_note(WindHours::measured(c.hours)),
        "im": c.im,
        "ie": c.ie,
    }))
}

/// The settled stretches of a take as its positions were marked: each
/// move's stretch without the settling it began with. The opening
/// stretch, which no move settles, is left out where it is the watch
/// being handled and not a position (core's `take::handled`): a take
/// started in the last take's position and moved at once. As the desktop
/// app's `settled_position_spans`.
pub fn settled_stretches(
    moves: &[(f64, Position)],
    settles: &[(f64, f64)],
    end: f64,
    settle_s: f64,
) -> Vec<(Position, f64, f64)> {
    moves
        .iter()
        .enumerate()
        .filter(|&(i, &(at, _))| {
            let to = moves.get(i + 1).map_or(end, |m| m.0).min(end);
            i > 0 || !tg::take::handled(moves.len() > 1, to - at, settle_s)
        })
        .filter_map(|(i, &(at, p))| {
            let to = moves.get(i + 1).map_or(end, |m| m.0).min(end);
            let from = settles
                .iter()
                .filter(|s| s.0 >= at && s.0 < to)
                .fold(at, |a, s| a.max(s.1));
            (from < to).then_some((p, from, to))
        })
        .collect()
}

/// A take's own table (This Take): core's `session::positions_table` of
/// its `stretches`, in the Position card's order, each row with its
/// duration and what that allows.
pub fn take_doc(
    log: &BeatLog,
    clock: Option<&ClockFit>,
    bph_set: Option<u32>,
    stretches: &[(Position, f64, f64)],
    settle_s: f64,
) -> (Value, Vec<Reading>) {
    let breaks = cuts(log);
    let mut table = reading::positions_table(
        log,
        clock,
        &breaks,
        &[],
        stretches,
        reading::POSITION_MIN_S,
    );
    table.judge_lock(bph_set, log);
    let rows_in_card_order: Vec<&PositionRow> = CARD_ORDER
        .iter()
        .filter_map(|p| table.rows.iter().find(|r| r.position == *p))
        .collect();
    let readings: Vec<Reading> = rows_in_card_order
        .iter()
        .filter_map(|r| {
            Some(reading_of(
                r.position,
                r.duration_s,
                log.bph,
                bph_set,
                r.measurement.clone()?,
            ))
        })
        .collect();
    let mut any_dimmed = false;
    let mut read = 0;
    let rows: Vec<Value> = rows_in_card_order
        .iter()
        .map(|r| {
            let mut row = json!({
                "code": r.position.common(),
                "label": label(r.position),
                "duration": table_duration(r.duration_s),
            });
            match &r.measurement {
                Some(m) => match (m.rate_s_per_day, m.amplitude_deg, m.beat_error()) {
                    (None, None, None) => {
                        row["state"] = json!("status");
                        row["status"] = json!("No reading");
                        row["quiet"] = json!(true);
                    }
                    (rate, amp, be) => {
                        let pm = FigureSes::of(m);
                        read += 1;
                        any_dimmed |= be.is_some() && BeatErrorSource::greyed(m.beat_error_source);
                        row["state"] = json!("read");
                        row["rate"] = json!(with_pm(rate, pm.rate, base::RATE, true));
                        row["amplitude"] =
                            json!(with_pm(amp, pm.amplitude, base::AMPLITUDE, false));
                        row["beat_error"] =
                            json!(with_pm(be, pm.beat_error, base::BEAT_ERROR, false));
                        row["beat_error_dimmed"] =
                            json!(BeatErrorSource::greyed(m.beat_error_source));
                        row["beat_error_hover"] =
                            json!(reading::beat_error_source_label(m.beat_error_source));
                        row["values"] = values(rate, amp, be);
                    }
                },
                None if r.duration_s > 0.0 => {
                    row["state"] = json!("status");
                    row["status"] = json!(format!("Under {}", table_duration(reading::POSITION_MIN_S)));
                    row["quiet"] = json!(true);
                }
                None => {
                    row["state"] = json!("todo");
                    row["duration"] = json!("Not marked");
                }
            }
            row
        })
        .collect();
    let ix = &table.indices;
    let figures = text_report::figures(&readings);
    let mut doc = json!({
        "kind": "take",
        "heading": "This Take",
        "heading_hint": "Each position marked on the Position card, read as the command line reads a take",
        "rows": rows,
        "read": read,
        "notes": ix.beat_error_note(label).into_iter().collect::<Vec<_>>(),
        "lines": lines_doc(&figures),
        "has_duration": true,
        "banner": Value::Null,
        "running": false,
        "note": Value::Null,
        "footer": Value::Null,
        "info": [
            format!(
                "Duration leaves out the first {} after each change of position (Settle).",
                table_duration(settle_s)
            ),
            format!(
                "A position shows readings once it has {}.",
                table_duration(reading::POSITION_MIN_S)
            ),
        ],
    });
    // An Average by core's one rule for one, as the test's table has it:
    // two positions with a rate (DECISIONS 60).
    let averaged = reading::has_mean(figures.iter().map(|f| f.1));
    summary_into(&mut doc, ix, averaged, any_dimmed, read);
    (doc, readings)
}

/// What the watch is and how it was read, for a report's head.
#[derive(Debug, Clone, Default)]
pub struct About {
    pub watch: String,
    pub calibre: String,
    pub bph: Option<u32>,
    pub lift_deg: f64,
    pub settle_s: Option<f64>,
    pub measure_s: Option<f64>,
    /// The names the report gives positions (#1994).
    pub names: PositionNames,
    /// A test's start, `2026-10-08T21:04:05.123Z`, and in its 24 hour half
    /// the full-wind test's with the hours since, as the desktop app's Copy
    /// and CSV give them (DECISIONS 173).
    pub began_utc: Option<String>,
    pub full_wind: Option<(String, f64)>,
    /// The Date a test's text gives: its start in this device's time,
    /// `2026-10-08 17:04`, as the desktop app's for a test whose take's
    /// name it can't read.
    pub date: Option<String>,
}

/// The table as text for Copy and Share, written by core: its text report
/// ("text"), or its table with tabs ("tsv") or commas ("csv") between the
/// cells, as the desktop app's Copy and its CSV.
pub fn report(
    readings: &[Reading],
    order: &[Position],
    about: &About,
    earlier: Option<(&[SourcedFigures], f64, [Option<f64>; 2])>,
    format: &str,
) -> String {
    let some = |s: &str| Some(s.trim().to_string()).filter(|s| !s.is_empty());
    // In the 24 hour half, the full-wind test it is set against.
    let earlier = earlier.map(|(figures, hours, lifts)| text_report::Earlier {
        figures,
        hours: WindHours::measured(hours),
        lifts,
    });
    match format {
        "csv" | "tsv" => {
            let head = csv_report::Head {
                watch: about.watch.clone(),
                calibre: about.calibre.clone(),
                bph: about.bph,
                lift_angle_deg: Some(about.lift_deg),
                began_utc: about.began_utc.clone(),
                full_wind: about.full_wind.clone(),
                settle_s: about.settle_s,
                measure_s: about.measure_s,
                names: about.names,
            };
            let sep = if format == "csv" { ',' } else { '\t' };
            csv_report::positions(
                &head,
                &text_report::figures(readings),
                readings,
                earlier,
                order,
                sep,
            )
        }
        _ => {
            let header = text_report::Header {
                watch: some(&about.watch),
                date: about.date.clone(),
                calibre: some(&about.calibre),
                bph: about.bph,
                lift_angle_deg: Some(about.lift_deg),
                settle_s: about.settle_s,
                measure_s: about.measure_s,
                names: about.names,
            };
            text_report::positions_in(&header, readings, earlier, order)
        }
    }
}

/// The pane with no take on the bench, or a take with nothing read yet.
pub fn empty_doc() -> Value {
    json!({
        "kind": "none",
        "heading": Value::Null,
        "rows": [],
        "read": 0,
        "notes": [],
        "lines": [],
        "facts": [],
        "has_duration": false,
        "banner": Value::Null,
        "running": false,
        "average": Value::Null,
        "largest": Value::Null,
        "dim_key": Value::Null,
        "note": Value::Null,
        "footer": Value::Null,
    })
}

/// What the pane's menus offer and say, from the desktop app's.
pub fn choices() -> Value {
    let timed = |v: &[f64]| -> Vec<Value> {
        v.iter()
            .map(|&s| json!({ "s": s, "text": figure_text::duration_text(s) }))
            .collect()
    };
    json!({
        "name": NAME,
        "order": ORDER.iter().map(|p| p.common()).collect::<Vec<_>>(),
        "measure_s": MEASURE_S,
        "settles": timed(&SETTLES),
        "measures": timed(&MEASURES),
        "settle_range": [SETTLE_RANGE.start(), SETTLE_RANGE.end()],
        "measure_range": [MEASURE_RANGE.start(), MEASURE_RANGE.end()],
        "settle_hint": "Seconds the watch is left to settle after every change of position, in \
            any take and in the Positions Test, before its beats are read. They show faint on \
            the strip and are left out of every reading.",
        "measure_hint": "How long the Positions Test measures each position. Longer brings the \
            rate's ± down; a minute gives about half a second a day.",
        "fixed_in_test": "Fixed while the test runs.",
        "new_test_hint": "Wind the watch and put it dial up, then press Start Test. The test \
            begins in Dial Up and leads the watch through the six positions.",
    })
}
