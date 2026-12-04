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

use std::ops::RangeInclusive;

use serde_json::{json, Value};
use timegrapher_core as tg;

use tg::clock::ClockFit;
use tg::figure_text::{self, base_digits as base};
use tg::live::LiveAnalyzer;
use tg::position_line::{self, PositionLine};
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
const UNDER_10_S: &str = "Under 10 s";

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

/// A guided Positions Test under way or finished.
pub struct Test {
    order: Vec<Position>,
    /// The beat rate set, for the readings; None on Auto.
    pub bph_set: Option<u32>,
    pub lift_deg: Option<f64>,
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
}

impl Test {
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
        }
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
        Some(reading_of(p, to - from, log.bph, self.bph_set, measurement))
    }

    /// The step's title: "Crown Down (CD, 3 of 6)".
    fn step_title(&self, step: usize) -> String {
        let i = step.min(self.order.len() - 1);
        let p = self.order[i];
        format!(
            "{} ({}, {} of {})",
            p.name(),
            p.common(),
            i + 1,
            self.order.len()
        )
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
                    self.position().name(),
                ),
                0.0,
            ),
            Phase::Turn => match self.next_position() {
                Some(p) => (
                    format!("Next: {} ({})", p.name(), p.common()),
                    format!(
                        "Turn the watch to it, then press Start {} Measurement. Until then \
                         the strip marks it Not Used.",
                        p.common()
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
        let (code, name) = (p.common(), p.name());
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
                        format!("Start {} Measurement", next.common()),
                        "next",
                        true,
                        format!(
                            "Press once the watch is {}: it settles for {}, then {} is \
                             measured for {}",
                            next.name().to_lowercase(),
                            figure_text::duration_text(self.settle_s),
                            next.name(),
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

    /// What Stop Test keeps, for its question.
    pub fn kept_so_far(&self) -> String {
        match self.spans.len() {
            0 => "The take so far is kept, with no position measured yet.".to_string(),
            1 => "The 1 position measured so far is kept.".to_string(),
            n => format!("The {n} positions measured so far are kept."),
        }
    }

    /// What the status line and the Listen card say of the test, and what
    /// the strip marks: the part of the test every screen shows.
    pub fn summary(&self, now: f64) -> Value {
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
            // "CR, 6 of 6", as the status line names the step.
            "status": format!("{}, {} of {n}", p.common(), self.step.min(n - 1) + 1),
            "whole": self.whole,
            "measured_count": self.spans.len(),
            "stop_question": format!("Stop the {NAME}?"),
            "stop_text": self.kept_so_far(),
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
        doc["heading"] = json!("This Test");
        doc["heading_hint"] = json!(
            "Each position's figures as soon as it is measured, read the same way as \
             the command line reads them"
        );
        doc["banner"] = json!(banner);
        doc["running"] = json!(self.running());
        doc["note"] = json!(stopped_unmeasured
            .then_some("The test was stopped before any position was measured."));
        doc["footer"] = json!(format!(
            "Each position settles {} and is measured for {}. Beat error is a size: \
             which beat is longer depends on the beat the analysis locked on first. \
             Keep the take to keep the positions with the sound; the command line \
             reads it the same way.",
            figure_text::duration_text(self.settle_s),
            figure_text::duration_text(self.measure_s)
        ));
        doc
    }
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
    let mut facts: Vec<String> = ix.beat_error_max_sentence().into_iter().collect();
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
                    row["status"] = json!(UNDER_10_S);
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
            "A position shows readings once it has 10 s.".to_string(),
        ],
    });
    summary_into(&mut doc, ix, read >= 2, any_dimmed, read);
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
}

/// The table as text for Copy and Share, written by core: its text report
/// ("text"), or its table with tabs ("tsv") or commas ("csv") between the
/// cells, as the desktop app's Copy and its CSV.
pub fn report(readings: &[Reading], order: &[Position], about: &About, format: &str) -> String {
    let some = |s: &str| Some(s.trim().to_string()).filter(|s| !s.is_empty());
    match format {
        "csv" | "tsv" => {
            let head = csv_report::Head {
                watch: about.watch.clone(),
                calibre: about.calibre.clone(),
                bph: about.bph,
                lift_angle_deg: Some(about.lift_deg),
                began_utc: None,
                full_wind: None,
                settle_s: about.settle_s,
                measure_s: about.measure_s,
            };
            let sep = if format == "csv" { ',' } else { '\t' };
            csv_report::positions(
                &head,
                &text_report::figures(readings),
                readings,
                None,
                order,
                sep,
            )
        }
        _ => {
            let header = text_report::Header {
                watch: some(&about.watch),
                date: None,
                calibre: some(&about.calibre),
                bph: about.bph,
                lift_angle_deg: Some(about.lift_deg),
                settle_s: about.settle_s,
                measure_s: about.measure_s,
            };
            text_report::positions_in(&header, readings, None, order)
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
