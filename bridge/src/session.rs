// SPDX-License-Identifier: GPL-3.0-or-later

//! One listening session: sound in, core's readings out as JSON.
//!
//! This follows core's own live surfaces: the CLI's `record --live` (its
//! `Feed`, for how the analyzer, the strip's anchor and the trend are
//! driven) and the desktop app's reading cards (for which of core's words
//! stand in a figure's place). Nothing here measures anything.
//!
//! Some of it is taken from them, not only after them: `ScopeSpan` (the
//! desktop app's `Zoom`), `said_elsewhere`, `limits` and `unheard` (its
//! `app/readouts.rs`), the Tick Tock Profile's dB scale (`profiles.rs`),
//! and the anchor and the kept trend (the CLI's `record_cmd.rs`), from
//! Open Timegrapher at commit 736b0295b3d8 (GPL-3.0-or-later, by Peter
//! Hudson and its contributors), changed for this app from 2026-12-04; and
//! Stop With No Beat followed as its desktop app follows it
//! (`app/no_beat_stop.rs`), from its 1.2.0 release, on 2026-12-06.
//! NOTICE.md lists what was taken.

use std::collections::VecDeque;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;

use serde::Deserialize;
use serde_json::{json, Value};
use timegrapher_core as tg;

use tg::breaks::{self, GapWatch, Live};
use tg::capture::Event;
use tg::figure_text::{self, base_digits as base};
use tg::live::{keep_trend_point, LiveAnalyzer, LiveConfig, LiveReading, NumberingSeen, TrendReading};
use tg::measure::{self, Caveat, Scope, Wait};
use tg::recorder::{Recorder, SessionInfo, MOVED_TO};
use tg::position_names::PositionNames;
use tg::session::{self as reading, BeatErrorSource, Position};
use tg::timing::Anchor;

use crate::positions::{self, Phase as TestPhase};
use crate::tones::{self, Notch};

/// The most of a take's first sound held for its tones to be found in,
/// seconds: a look and as much again, for one begun again after sound
/// was lost. Past it core is given the sound with what is known by then.
const HOLD_MOST_S: f64 = 2.0 * tones::LOOK_S;

/// The note a take keeps of its Settle, seconds, as it starts and each
/// time it changes: core's record of a take has none (DECISIONS 65).
pub const SETTLE_NOTE: &str = "settle ";
/// The note a take keeps of the input clock's correction it is read with,
/// parts per million fast ("none" for none), as core's session files name
/// one (`card_ppm_fast`): where there is one as it starts, and each time
/// it changes.
pub const CLOCK_NOTE: &str = "card_ppm_fast ";

/// The note a take keeps of the input it is heard from, by the name the
/// app gives it, as Android routes the take to one (DECISIONS 68).
pub const INPUT_NOTE: &str = "input ";

/// What the status line says where a move to another microphone sets the
/// take's clock correction aside (DECISIONS 74).
pub const SET_ASIDE: &str = "Its clock correction is set aside: the two microphones' differ, and one \
     cannot serve the whole take, which is now read on the input's own clock.";

/// What the status line says where the sound stopped for `gap_s` seconds:
/// as it is heard, and where an opened take lists such a break.
fn stopped_text(gap_s: f64) -> String {
    format!(
        "The sound stopped for {} s. That time is left out as a break.",
        figure_text::fixed_text(gap_s, 1)
    )
}

/// What the status line says where the sound moves to the microphone
/// `name`: as it is heard, and where an opened take lists such a move
/// (DECISIONS 69).
fn comes_from_text(name: &str) -> String {
    format!("The sound now comes from {name}.")
}

/// The Settle a take's note `text` records. None where it is not such a
/// note.
pub fn settle_noted(text: &str) -> Option<f64> {
    let s = text.strip_prefix(SETTLE_NOTE)?.trim().parse::<f64>().ok()?;
    (s.is_finite() && s >= 0.0).then_some(s)
}

/// The clock correction a take's note `text` records: `Some(None)` for
/// none. None where it is not such a note.
pub fn clock_noted(text: &str) -> Option<Option<f64>> {
    match text.strip_prefix(CLOCK_NOTE)?.trim() {
        "none" => Some(None),
        ppm => ppm.parse::<f64>().ok().filter(|p| p.is_finite()).map(Some),
    }
}

/// Most points kept in the trend over a whole take; older ones are thinned
/// by core's [`keep_trend_point`], as `record --live` thins its own.
const MAX_TREND: usize = 600;
/// The seconds the reading cards' sparklines cover, as the desktop app's.
const SPARK_S: f64 = 60.0;
/// The seconds of readings kept one a second, newest last: the sparklines'
/// minute, and what the strip's lines and rows are read from, over the
/// longest strip (five minutes) and the rows' four minutes. The trend
/// before them is thinned as the take grows (DECISIONS 94).
const RECENT_S: f64 = 300.0;
/// The beats the strip's anchor is centred on, as core's surfaces centre it.
const ANCHOR_BEATS: usize = 16;
/// Breaks said in the status line: the newest of them.
const MAX_NOTICES: usize = 20;
/// An input keeps cutting out when its sound has stopped and come back
/// this many times ([`Live::Break`], as core's gap rule finds each) within
/// this many seconds of the take. One is a knock on a cable; three in half
/// a minute is a plug that does not hold. What a break is stays core's;
/// only when to say that they keep coming is settled here (DECISIONS.md,
/// 39).
const CUTS_TIMES: usize = 3;
const CUTS_OVER_S: f64 = 30.0;
/// The strip's rows are set by the middle of the readings of this long
/// before each beat, seconds ([`steady_aheads`]): long enough that a
/// stretch of readings whose unlock was found in the wrong place (on a
/// faint signal, twenty seconds of them and more) does not move the rows.
const ROWS_OVER_S: f64 = 240.0;
/// How much of what the readings have said of which side's unlock is the
/// earlier is kept at each new reading ([`Session::note_sides`]): about a
/// minute's worth, so a few readings that say the other do not turn the
/// rows round. One reading a second (`after_pass`); it was 0.99 at two a
/// second, and is kept as much per second as then.
const SIDES_KEEP: f64 = 0.99 * 0.99;
/// The most one reading counts for in that, ms of its unlock's lead: a
/// reading far out says no more than a sure one.
const SIDES_MOST_MS: f64 = 2.0;

/// The parts of a snapshot the screen draws now ([`Session::snapshot_for`]);
/// the others are left out of it. The take's trend alone was four fifths of
/// every snapshot from ten minutes on, sent and read twice a second to a
/// screen with no chart (DECISIONS 48).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Wants {
    /// The take's trend, for the Charts.
    pub trend: bool,
    /// The last minute's readings, for the line under each reading.
    pub spark: bool,
    /// The reading as core writes it, for the rate line over the strip.
    pub reading: bool,
    /// Which readings are drawn over the strip, in [`crate::overlay::KINDS`]'s
    /// order: rate, amplitude, and the beat error by its unlock and its drop.
    pub overlays: [bool; 4],
    /// The revision of the trend the asker holds already, from a snapshot
    /// before: while it is still the trend's, the trend is left out and the
    /// snapshot says so (DECISIONS 177). Zero holds none.
    pub trend_held: u64,
}

impl Wants {
    /// Every part, as the bridge's own tests and a reader of the whole take ask.
    pub const ALL: Wants = Wants {
        trend: true,
        spark: true,
        reading: true,
        overlays: [true; 4],
        trend_held: 0,
    };

    /// From the bits the app sends: 1 the trend, 2 the last minute's, 4 the
    /// reading, 8 the rate over the strip, 16 the amplitude, 32 the beat
    /// error.
    pub fn from_bits(bits: u32) -> Wants {
        let on = |b: u32| bits & b != 0;
        Wants {
            trend: on(1),
            spark: on(2),
            reading: on(4),
            overlays: [on(8), on(16), on(32), on(32)],
            trend_held: 0,
        }
    }
}

/// The trend's revisions, one count for every session: each change to a
/// session's trend as the snapshot sends it takes the next, so no two
/// trends share one, of one take or of takes one after another
/// (DECISIONS 177).
static TREND_REVISIONS: AtomicU64 = AtomicU64::new(1);

/// A revision no trend has had.
fn next_trend_revision() -> u64 {
    TREND_REVISIONS.fetch_add(1, Ordering::Relaxed)
}

/// What the app asks of a session when it starts one.
#[derive(Debug, Clone, Deserialize)]
#[serde(default)]
pub struct Config {
    pub sample_rate: u32,
    /// The input's own sample depth, for the take's `session.json`.
    pub bits: u16,
    /// The input's name, as the take records it.
    pub device: String,
    /// A beat rate set by hand. None is Auto, or the calibre's rate.
    pub bph: Option<u32>,
    /// A lift angle typed in. None takes the calibre's, else core's default.
    pub lift_deg: Option<f64>,
    /// The calibre picked from core's table; empty for none.
    pub calibre: String,
    /// The watch's name; empty for a Quick Listen.
    pub watch: String,
    /// The position the watch starts in: any name core's `Position::parse` takes.
    pub position: String,
    /// Average Over, seconds: one of core's `live::AVERAGES`.
    pub average_s: f64,
    /// How long the watch settles after a change of position, seconds.
    pub settle_s: f64,
    /// A correction known for this input's clock, ppm; None leaves the
    /// rates on the input's own clock, with core's caveat.
    pub clock_ppm: Option<f64>,
    /// Steady tones to notch out of the sound, Hz, as the CLI's `--notch`.
    pub notch_hz: Vec<f64>,
    /// Look for steady tones in the take's first sound, and notch those
    /// out too ([`crate::tones`]).
    pub find_tones: bool,
    /// The file the tones found on each input are remembered in, for a
    /// microphone's takes. None remembers none.
    pub tones_file: Option<String>,
    /// The input's key in that file, where it is known as the take
    /// starts. A microphone Android picks is named once it has picked
    /// ([`Session::set_input`]).
    pub input_key: String,
    /// Where the take's folder is made. None keeps no sound.
    pub save_dir: Option<String>,
    /// The program and version that made the take, for `session.json`.
    pub software: String,
    /// A Positions Test to run from the take's start: how long each
    /// position is measured, seconds. None is a take with no test.
    pub test_measure_s: Option<f64>,
    /// For a Positions Test run 24 hours after winding: the take folder
    /// that holds the full-wind test's results it is set against.
    pub test_after: Option<String>,
    /// Stop With No Beat (#1934): the minutes with no beat heard after
    /// which a microphone's take is to stop, as Stop stops it. None is off.
    pub no_beat_stop_min: Option<u32>,
    /// How positions are named on screen and in reports (#1994), as core's
    /// `PositionNames` takes a choice: "crown", "hour-up", "hour-down" or
    /// "pendant". Anything else is core's default, Crown.
    pub position_names: String,
}

impl Default for Config {
    fn default() -> Self {
        Config {
            sample_rate: tg::capture::PREFERRED_RATE,
            bits: 16,
            device: String::new(),
            bph: None,
            lift_deg: None,
            calibre: String::new(),
            watch: String::new(),
            position: Position::CH.common().to_string(),
            average_s: tg::live::DEFAULT_AVERAGE_S,
            settle_s: tg::take::SETTLE_S,
            clock_ppm: None,
            notch_hz: Vec::new(),
            find_tones: false,
            tones_file: None,
            input_key: String::new(),
            save_dir: None,
            software: String::new(),
            test_measure_s: None,
            test_after: None,
            no_beat_stop_min: None,
            position_names: String::new(),
        }
    }
}

/// A session's settings as core resolves them: what was given, else what
/// the calibre gives, else core's defaults.
pub struct Resolved {
    pub live: LiveConfig,
    pub calibre: Option<tg::take::Calibre>,
    /// Why the calibre's beat rate is set aside, where it is.
    pub rate_set_aside: Option<String>,
    /// Why the lift angle is the default, where it is.
    pub lift_default_why: Option<String>,
}

impl Resolved {
    pub fn lift_deg(&self) -> f64 {
        self.live.analysis.amplitude.lift_deg
    }
}

/// Resolve `bph`, `lift_deg` and `calibre` by core's rules
/// (`set_rate::set`, `take::calibre_named`, `Escapement::setting`), with
/// the tones in `notch_hz` notched out of the sound.
pub fn resolve(bph: Option<u32>, lift_deg: Option<f64>, calibre: &str, notch_hz: &[f64]) -> Resolved {
    let user = tg::calibre_store::UserCalibres::default();
    let calibre = Some(calibre.trim())
        .filter(|n| !n.is_empty())
        .and_then(|n| tg::take::calibre_named(n, &user));
    let mut live = LiveConfig::default();
    live.analysis.envelope.notch_hz = notch_hz
        .iter()
        .copied()
        .filter(|hz| hz.is_finite() && *hz > 0.0)
        .collect();
    // A typed rate outside core's range is not a rate: the take hears it.
    let given = bph.filter(|b| tg::set_rate::in_range(*b));
    tg::set_rate::set(&mut live.analysis, given, None, calibre.as_ref());
    let typed = lift_deg.filter(|l| tg::input_domain::lift_deg(*l).is_ok());
    let table = calibre.as_ref().and_then(|c| c.lift_angle_deg);
    live.analysis.amplitude.lift_deg = typed.or(table).unwrap_or(tg::take::DEFAULT_LIFT_DEG);
    live.analysis.lift_known = typed.is_some() || table.is_some();
    live.analysis.amplitude.escapement =
        tg::escapement::Escapement::setting(None, calibre.as_ref().and_then(|c| c.escapement));
    if let Some(teeth) = calibre.as_ref().and_then(|c| c.escape_teeth) {
        live.analysis.escape_teeth = teeth;
    }
    let lift_default_why = (typed.is_none())
        .then(|| tg::take::lift_default_why(calibre.as_ref()))
        .flatten();
    Resolved {
        rate_set_aside: tg::set_rate::set_aside_why(calibre.as_ref()).filter(|_| given.is_none()),
        lift_default_why,
        live,
        calibre,
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum State {
    Listening,
    Stopped,
}

/// One reading of the trend: what a chart over time draws at `t`, by
/// core's rule for a trend's reading ([`TrendReading::of`]).
#[derive(Debug, Clone, Copy)]
struct TrendPoint {
    t: f64,
    rate: Option<f64>,
    amplitude: Option<f64>,
    tick: Option<f64>,
    tock: Option<f64>,
    /// The beat error's size, ms: its sign stays inside core.
    beat_error: Option<f64>,
    source: Option<BeatErrorSource>,
    /// How much earlier one side's unlock comes before its beat than the
    /// other's, ms ([`unlock_ahead`]): what sets the strip's rows where
    /// the unlocks came ([`Rows`]).
    unlock_ahead: Option<f64>,
}

/// Where the strip's two rows of dots are set.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Rows {
    /// Each dot at its beat as core times it, nearer the drop: the rows
    /// stand the drop's beat error apart, as on the desktop app's strip.
    AtTheBeat,
    /// Each row moved to where its side's unlock came, so the rows stand
    /// the unlock's beat error apart: the card's figure, and what a
    /// timegrapher that times each beat's first sound draws.
    AtTheUnlock,
}

/// How much earlier one side's unlock comes before its beat than the
/// other's, ms, as a reading's two beat errors give it: the size of the
/// unlock's less the drop's (both signed, Tick late positive). It belongs
/// to the escapement, and is the same wherever the hairspring's stud
/// stands. Zero where only the drop was timed: the figure is then the
/// drop's, and the rows are left where the beats put them.
fn unlock_ahead(unlock: Option<f64>, drop: Option<f64>) -> Option<f64> {
    let drop = drop?;
    Some(unlock.map_or(0.0, |u| (u - drop).abs()))
}

/// Which side's unlock is the earlier, by the same two beat errors: 1 for
/// the Tick's, -1 for the Tock's. None where they don't say.
fn tick_ahead(unlock: Option<f64>, drop: Option<f64>) -> Option<f64> {
    // Tick late is positive in both, so an unlock's beat error under the
    // drop's is a Tick whose unlock comes the earlier.
    let more = unlock? - drop?;
    (more != 0.0).then(|| -more.signum())
}

/// The [`unlock_ahead`] of the reading nearest `t` among `readings`, each
/// a time and its figure, oldest first.
fn ahead_at(readings: &[(f64, f64)], t: f64) -> f64 {
    let i = readings.partition_point(|r| r.0 < t);
    let before = i.checked_sub(1).and_then(|j| readings.get(j));
    match (before, readings.get(i)) {
        (Some(a), Some(b)) => {
            if t - a.0 <= b.0 - t {
                a.1
            } else {
                b.1
            }
        }
        (Some(only), None) | (None, Some(only)) => only.1,
        (None, None) => 0.0,
    }
}

/// For each of `readings` (a time and its [`unlock_ahead`], oldest first)
/// from the one before `from` on: the middle of the readings of the
/// `over_s` seconds up to it.
///
/// How far one side's unlock leads the other's belongs to the escapement:
/// it is the same from beat to beat, and where the stud stands does not
/// change it. A single reading of it is not so steady. The unlock is the
/// faintest sound of a beat, and on a weak signal core finds it in a
/// different place for seconds at a time (seen on a real watch at 8 times
/// the noise: a 4 s reading's unlock beat error anywhere from -0.7 to
/// 16 ms, around a middle of 1.1 that a bench timegrapher agreed with,
/// while the drop's stayed within half a millisecond). Rows set by each
/// reading wandered apart and together with it, which read as the watch
/// going out of beat and back. Set by the middle of many readings, the
/// rows stand as far apart as the watch has them and move only as its
/// beats do: at once, when the stud is moved.
fn steady_aheads(readings: &[(f64, f64)], from: f64, over_s: f64) -> Vec<(f64, f64)> {
    let first = readings.partition_point(|r| r.0 < from).saturating_sub(1);
    let mut near = Vec::new();
    (first..readings.len())
        .map(|i| {
            let (t, _) = readings[i];
            let oldest = readings.partition_point(|r| r.0 <= t - over_s);
            near.clear();
            near.extend(readings[oldest..=i].iter().map(|r| r.1));
            let mid = near.len() / 2;
            let (_, upper, _) = near.select_nth_unstable_by(mid, f64::total_cmp);
            let upper = *upper;
            let middle = if near.len() % 2 == 1 {
                upper
            } else {
                // An even count's middle is half way between its two.
                let lower = near[..mid].iter().copied().fold(f64::MIN, f64::max);
                (lower + upper) / 2.0
            };
            (t, middle)
        })
        .collect()
}

impl TrendPoint {
    /// The reading `r` as the trend's point at `at` seconds.
    fn at(at: f64, r: &LiveReading) -> Self {
        let t = TrendReading::of(at, r);
        let be = t.beat_error();
        TrendPoint {
            t: at,
            rate: t.rate_s_per_day,
            amplitude: t.amplitude_deg,
            tick: t.amplitude_even_deg,
            tock: t.amplitude_odd_deg,
            beat_error: be.map(|(v, _)| v.abs()),
            source: be.map(|(_, s)| s),
            unlock_ahead: unlock_ahead(t.beat_error_unlock_ms, t.beat_error_ms),
        }
    }

    /// The trend's point for the reading `r` at `at` seconds: none where
    /// it read no beat, so a trend holds only what was heard.
    fn heard(at: f64, r: &LiveReading) -> Option<Self> {
        (r.beats_used > 0 && at.is_finite() && at >= 0.0).then(|| TrendPoint::at(at, r))
    }
}

/// The trend's rows as the snapshot sends them, each a time and its point:
/// the points, and an empty row half way before each one that a gap in the
/// readings comes before, by the rule the strip's lines break by
/// ([`crate::overlay::gap_before`]), as the desktop app breaks its charts'
/// lines (its `segments`). The Charts lift the pen only at a row with no
/// value, so a stretch with none read (a break, a settle, beats not found)
/// was drawn straight across where the trend held no such row in it, as a
/// trend read again 16 s a point often did (DECISIONS 176).
fn trend_rows<'a>(points: &[&'a TrendPoint]) -> Vec<(f64, Option<&'a TrendPoint>)> {
    let times: Vec<[f64; 2]> = points.iter().map(|p| [p.t, 0.0]).collect();
    let mut rows = Vec::with_capacity(points.len() + 1);
    for (i, &p) in points.iter().enumerate() {
        if crate::overlay::gap_before(&times, i) {
            rows.push(((points[i - 1].t + p.t) / 2.0, None));
        }
        rows.push((p.t, Some(p)));
    }
    rows
}

/// Whether second `t` is inside one of `stretches`, each (from, to).
fn inside(stretches: &[(f64, f64)], t: f64) -> bool {
    stretches.iter().any(|&(from, to)| t > from && t < to)
}

/// The whole seconds a trend kept while listening holds of the first
/// `to_s` seconds of a take, by core's [`keep_trend_point`]: one in each
/// of its steps, and the newest. No second inside one of `settles` is
/// among them, nor one inside a stretch `skipped` for a break: nothing is
/// read while the watch settles, nor where there was no sound, and those
/// seconds take no share of the points (DECISIONS 87). With them, the
/// step the trend has reached by then, which the seconds after are kept
/// at (DECISIONS 140).
fn kept_seconds(to_s: f64, settles: &[(f64, f64)], skipped: &[(f64, f64)]) -> (Vec<f64>, f64) {
    let (mut kept, mut step, mut newest) = (Vec::new(), 1.0, None);
    // The breaks come in order, one after another: only the first not yet
    // passed can hold the second, so a take of many is not looked through
    // whole at each.
    let mut gap = 0;
    let mut t = 1.0;
    while t <= to_s {
        while skipped.get(gap).is_some_and(|&(_, end)| end <= t) {
            gap += 1;
        }
        let in_break = skipped.get(gap).is_some_and(|&(from, end)| t > from && t < end);
        if !in_break && !inside(settles, t) {
            newest = keep_trend_point(&mut kept, &mut step, MAX_TREND, |t: &f64| *t, t);
        }
        t += 1.0;
    }
    kept.extend(newest);
    (kept, step)
}

/// The trend to be read again after a change to what its readings rest
/// on: a copy of the engine as it stood, read outside the session's lock.
///
/// A reading at each second of a long take takes long enough to hold up
/// the listening, the screen and Stop (on a tablet, minutes for a take of
/// some hours). So it is read as the desktop app reads its charts' run
/// again (its `refresh_trend_shown`, #1825): in the background, on a
/// copy, the run on show kept until the new one comes and the readings
/// heard since kept after it. And only at the seconds a trend kept while
/// listening holds ([`kept_seconds`]), not at every second heard.
pub struct TrendJob {
    rev: u64,
    now: Arc<AtomicU64>,
    live: LiveAnalyzer,
    average_s: f64,
    settles: Vec<(f64, f64)>,
    /// The stretches skipped for a break: no reading in them, as while
    /// listening (DECISIONS 87).
    skipped: Vec<(f64, f64)>,
    /// The last whole second this reads: while listening, the last the
    /// trend had read, as the seconds after it are read on the new
    /// footing when the figures reach them.
    read_to: f64,
    /// Whether the take had stopped: nothing is heard after this read.
    stopped: bool,
}

/// The last minute's readings a [`TrendJob`] read.
pub struct TrendRecent(Vec<TrendPoint>);

/// The whole take's readings a [`TrendJob`] read, and the step the trend
/// had reached at their seconds ([`kept_seconds`]).
pub struct TrendWhole(Vec<TrendPoint>, f64);

impl TrendJob {
    /// Whether what the readings rest on has changed again since this
    /// was taken: its readings are of no use.
    pub fn stale(&self) -> bool {
        self.now.load(Ordering::Acquire) != self.rev
    }

    fn point(&self, t: f64) -> Option<TrendPoint> {
        TrendPoint::heard(t, &self.live.reading_at(t, self.average_s))
    }

    /// The readings at each whole second of the last [`RECENT_S`], which
    /// the cards' sparklines and the lines and rows of the strip draw: read
    /// first, as they are what is on show. A read gone stale stops, as one
    /// of the whole take does: none of it would be put, and it read on to
    /// the end all the same (DECISIONS 147).
    pub fn recent(&self) -> TrendRecent {
        let mut out = Vec::new();
        let mut t = (self.read_to - RECENT_S).max(1.0);
        while t <= self.read_to && !self.stale() {
            // No reading from inside a settle or a break, as while listening.
            if !inside(&self.settles, t) && !inside(&self.skipped, t) {
                out.extend(self.point(t));
            }
            t += 1.0;
        }
        TrendRecent(out)
    }

    /// The readings over the whole take, at the seconds a trend kept
    /// while listening holds of it. None where `gone` says no one waits
    /// for them any more, or the read has gone stale.
    pub fn whole(&self, recent: &TrendRecent, gone: impl Fn() -> bool) -> Option<TrendWhole> {
        let mut out = Vec::new();
        let (seconds, step_s) = kept_seconds(self.read_to, &self.settles, &self.skipped);
        for t in seconds {
            if gone() || self.stale() {
                return None;
            }
            let read = recent.0.iter().find(|p| p.t == t).copied();
            out.extend(read.or_else(|| self.point(t)));
        }
        Some(TrendWhole(out, step_s))
    }
}

pub struct Session {
    live: LiveAnalyzer,
    /// A live input's gaps, found as core's `record` finds them. None for
    /// a replayed file or the synthetic watch, whose blocks never arrive late.
    gaps: Option<GapWatch>,
    rec: Option<Recorder>,
    rec_error: Option<String>,
    take_dir: Option<PathBuf>,
    info: SessionInfo,
    state: State,
    ended: bool,
    error: Option<String>,

    /// What the user gave, kept so a change of one re-resolves the rest.
    given_bph: Option<u32>,
    given_lift: Option<f64>,
    calibre_name: String,
    resolved: Resolved,
    average_s: f64,
    settle_s: f64,
    clock_ppm: Option<f64>,

    position: Position,
    /// Each stretch's start and position, oldest first; the first at 0.
    moves: Vec<(f64, Position)>,
    /// The settle after each recorded switch: start and end, seconds.
    settles: Vec<(f64, f64)>,
    /// The end of the settle under way after a move, while nothing is read.
    settle_to: Option<f64>,

    /// The strip's anchor, set from the first beats and moved as live
    /// renumbers them, as `record --live` keeps its own.
    anchor: Option<Anchor>,
    numbering: NumberingSeen,
    strip_generation: u64,
    /// Which side's unlock comes the earlier before its beat: 1 the
    /// Tick's, -1 the Tock's, 0 until a reading says ([`tick_ahead`]).
    /// Kept from what the readings on the cards have said ([`Self::sides`]),
    /// and turned round when core names the sides the other way.
    tick_ahead: f64,
    /// What the cards' readings have said of which side's unlock is the
    /// earlier, the newer counting for more: over zero the Tick's.
    sides: f64,

    trend: Vec<TrendPoint>,
    trend_step_s: f64,
    trend_newest: Option<TrendPoint>,
    /// The readings of the last [`RECENT_S`], one a second: the sparklines'
    /// minute, and what the strip's lines and rows are read from.
    spark: VecDeque<TrendPoint>,
    next_second: f64,
    /// Stretches of the take's clock skipped for a break, no sound in them:
    /// (from, to), s, oldest first. All are kept: a trend read again leaves
    /// them out too (DECISIONS 87).
    skipped: Vec<(f64, f64)>,
    /// The first of [`Self::skipped`] the trend's next second has not passed.
    skipped_ahead: usize,
    /// Counts each change to what the trend's readings rest on: Average
    /// Over, the beat rate, the lift angle, the calibre and the input's
    /// clock. A [`TrendJob`] watches it, so a read made stale stops.
    trend_rev: Arc<AtomicU64>,
    /// The count the trend on show was read at; behind `trend_rev`, the
    /// trend waits to be read again.
    trend_read: u64,
    /// The trend's revision as the snapshot sends it, new at each change
    /// to what it sends: a point kept, the trend read again, or its being
    /// behind. A snapshot asked by one that holds the trend at this
    /// revision leaves it out (DECISIONS 177).
    trend_revision: u64,

    /// The reading the cards show; none while the watch settles.
    last: Option<LiveReading>,
    passes: u64,
    notices: VecDeque<(f64, String)>,
    /// When the sound last stopped and came back, in the take's own time:
    /// those [`Self::cutting_out`] can still count.
    cuts: VecDeque<f64>,
    /// Whether the input is one that plugs in, as the app says of it
    /// ([`Self::set_input`]): what to do about one that keeps cutting out.
    plugs_in: bool,
    /// The microphone Android routed the take to, by the name the app
    /// gives it ([`Self::routed`], [`Self::reroute`]): whose clock
    /// correction the take is read with, the Rate card says.
    input_name: Option<String>,
    /// Whether the take's recorder was let go before Stop, its sound not
    /// written ([`Self::lose_recording`]).
    rec_lost: bool,
    /// Whether the take was stopped while the watch settled after a move:
    /// nothing of that stretch is read (DECISIONS 80).
    stopped_settling: bool,

    /// The Positions Test on the bench, running or finished.
    test: Option<positions::Test>,
    /// A take opened again that a Positions Test was kept with: its
    /// results as kept, which the pane shows (DECISIONS 76).
    kept_test: Option<positions::Kept>,
    /// The figures so far of the position the test is measuring, read
    /// again each second once it has 10 s.
    test_live: Option<[Option<f64>; 3]>,
    test_live_next: f64,
    /// A take's own positions table as last read, and what it was read
    /// of: reading it takes the whole take's beats, so it is read again
    /// once a second at most while listening, as the desktop app reads
    /// it, and at once when something it depends on changes.
    take_table: Option<(TakeTableOf, Value, Vec<reading::Reading>)>,
    /// When the take's table was last built, and what building it took.
    take_table_built: Option<(std::time::Instant, std::time::Duration)>,
    /// The order of the job the table kept was built from, and of the last
    /// job made ([`TakeTableJob`]).
    take_table_seq: u64,
    take_table_jobs: u64,
    /// The scale each strip overlay was last drawn on, so it holds still
    /// while the readings move inside it (core's `steady_ends`).
    overlay_scales: [std::cell::Cell<Option<crate::overlay::Scale>>; 4],

    /// The take's first sound, kept from core until the steady tones in
    /// it are found ([`Self::release`]): core takes its notches when it
    /// starts. None once core has the sound.
    hold: Option<Vec<Held>>,
    /// The samples held.
    held: u64,
    /// The look-out for steady tones; None where none is kept.
    watch: Option<tones::Watch>,
    /// Whether the first look has been taken.
    looked: bool,
    /// The tones the first look found.
    found: Vec<tones::Tone>,
    /// Whether the looks after the first are followed: a microphone's,
    /// whose next take can be read without what this one saw.
    follows: bool,
    follow: tones::Follow,
    /// The file the tones found on each input are remembered in.
    tones_file: Option<PathBuf>,
    /// What is remembered of this take's input, once the app has said
    /// which it is ([`Self::set_input`]).
    memory: Option<tones::Memory>,
    /// The tones typed into the settings.
    typed: Vec<f64>,
    /// The notches the take is read with.
    notches: Vec<Notch>,
    /// The tones seen since those were fixed that the take is not read
    /// without: each one's frequency, when it was seen, and whether the
    /// input's next take is read without it.
    came_up: Vec<(f64, f64, bool)>,

    /// While a take opened from Takes is read whole: the seconds of its
    /// sound read so far, said as its length meanwhile (DECISIONS 105).
    reading: Option<f64>,
    /// An opened take's last seconds of sound and the second on its clock
    /// they begin at: what the Scope draws, as the engine, made from the
    /// beats read, keeps no sound of its own.
    tail: Option<(f64, Vec<f32>)>,
    /// A take opened from Takes, read whole: a beat rate or escapement
    /// picked for it reads it whole again ([`Self::read_again_pending`]).
    whole: bool,
    /// A beat rate or escapement was picked for the take read whole that
    /// its read was not made at: it is to be read whole again.
    read_again_whole: bool,

    /// Stop With No Beat (#1934): the minutes with no beat heard after
    /// which the take is to stop, within core's least and most; None while
    /// it is off.
    no_beat_min: Option<u32>,
    /// The beats read for it: a microphone's take's only, as a file or the
    /// demo watch is never stopped.
    no_beat: Option<NoBeat>,
    /// What the take says once it is to stop for it, in core's words. Set
    /// once; the app then stops the take as its Stop does
    /// ([`Self::no_beat_due`]).
    no_beat_stop: Option<String>,
    /// How positions are named on screen and in reports (#1994).
    names: PositionNames,
}

/// The beats a microphone's take has heard, read for Stop With No Beat
/// (#1934) as the desktop app reads them (its `no_beat_stop::Watch`): at
/// one held rate, as core's Power Reserve Test reads its beats
/// ([`tg::power_reserve::TestRate`]), so Auto letting go of its lock as the
/// watch stops doesn't read them afresh at another rate and lose them.
#[derive(Default)]
struct NoBeat {
    rate: tg::power_reserve::TestRate,
    /// The rate held.
    bph: Option<u32>,
    /// The second of sound they were last read to: once a second.
    read_s: f64,
}

/// The take's own table of positions, to be built off the session's lock
/// ([`Session::positions_job`]): what it is read of, copied under the lock.
/// Built under it, the table held the listening up for longer the longer
/// the take: 65 ms at 30 minutes and 328 ms at four hours on a desktop,
/// twenty times that on a tablet, once a second while its pane showed, so
/// the sound queued up and was lost (DECISIONS 50).
pub struct TakeTableJob {
    /// The order jobs were made in: a table from a later one replaces one
    /// from an earlier, never the other way round.
    seq: u64,
    of: TakeTableOf,
    log: tg::stream::BeatLog,
    clock: Option<tg::clock::ClockFit>,
    bph: Option<u32>,
    stretches: Vec<(Position, f64, f64)>,
    settle_s: f64,
}

impl TakeTableJob {
    /// Build the table: core's, as [`positions::take_doc`] reads it.
    pub fn run(&self) -> (Value, Vec<reading::Reading>) {
        positions::take_doc(&self.log, self.clock.as_ref(), self.bph, &self.stretches, self.settle_s)
    }
}

/// What is held from core while the take's tones are found: its sound,
/// and the moves of the watch made during it, each where it was made.
enum Held {
    Sound(Live),
    Move(Position),
}

/// The Positions Test pane's document, or the take's table to build first.
pub enum PositionsJob {
    Ready(Value),
    Build(TakeTableJob),
}

/// A take's table is built again no more often than this many times what
/// building it last took, and once a second at most: it costs more as the
/// take grows, and only the position still being heard changes in it.
const TAKE_TABLE_EVERY: u32 = 10;

/// How often the figures of the position a Positions Test is measuring are
/// read again, in seconds of sound, where the last reading took `took`:
/// once a second, but no oftener than [`TAKE_TABLE_EVERY`] times what it
/// took, as the take's own table. Each reading copies the take's beats and
/// reads the position so far under the lock the listening needs, at a cost
/// that grows with both (DECISIONS 92).
fn live_read_every(took: std::time::Duration) -> f64 {
    (took.as_secs_f64() * f64::from(TAKE_TABLE_EVERY)).ceil().max(1.0)
}

/// What a take's positions table was read of: a table of the same is the
/// same table.
#[derive(Debug, Clone, PartialEq)]
struct TakeTableOf {
    second: i64,
    stopped: bool,
    moves: usize,
    beats: usize,
    settle_s: u64,
    bph: Option<u32>,
    lift_deg: u64,
    clock_ppm: Option<u64>,
    /// The count of changes to what the readings rest on (`trend_rev`):
    /// one the fields above do not name, as a calibre's escapement, still
    /// reads the table again (DECISIONS 61).
    rev: u64,
}

fn words(w: Wait) -> (String, String) {
    (w.title(), w.text())
}

fn pair(p: &(String, String)) -> Value {
    json!({ "title": p.0, "text": p.1 })
}

/// Caveats the desktop app never puts in a chip, because each has a home
/// of its own: no regular beat (the figure's place), the input's clock
/// (the Rate card's row) and the lift angle (the Calibre card).
fn said_elsewhere(c: &Caveat) -> bool {
    matches!(
        c,
        Caveat::NoWatch { .. }
            | Caveat::ClockSourcesDisagree { .. }
            | Caveat::LiftUnknown
            | Caveat::ClockUnknown
    )
}

/// The Beat Error card's words on its BE Angle: the angle core works from
/// the card's figure and its ± and the amplitude's, at `lift_deg`. As the
/// desktop app's `be_angle_words`.
fn be_angle_words(r: &LiveReading, lift_deg: f64) -> Option<String> {
    let be = reading::beat_error_size(r.beat_error_unlock_ms, r.beat_error_ms)?;
    let pm = r
        .beat_error_unlock_error_ms
        .filter(|_| r.beat_error_unlock_ms.is_some());
    let amp = r.amplitude_deg?;
    let period = tg::be_angle::beat_period_of(r.bph, r.rate_s_per_day, &r.caveats)?;
    let angle = tg::be_angle::Angle::at((amp, r.amplitude_error_deg), (be, pm), period)?;
    Some(tg::be_angle::card_words(&angle, amp, lift_deg))
}

/// The card a caveat leaves without a figure, so it is said there: sides
/// too faint to read, on the Amplitude card.
fn empties(c: &Caveat) -> Option<Scope> {
    matches!(c, Caveat::FaintSidesWithheld { .. }).then_some(Scope::Amplitude)
}

/// Each caveat in core's short words and core's sentence.
fn facts(caveats: &[Caveat], lift_deg: f64, beats: usize) -> Vec<Value> {
    caveats
        .iter()
        .filter(|c| !said_elsewhere(c))
        .filter_map(|c| {
            let long = c.long(Some(lift_deg))?;
            let short = c.short(lift_deg, beats)?;
            Some(json!({
                "short": figure_text::figure_minus(&short),
                "long": figure_text::figure_minus(&long),
                "shorter": measure::shorter_words(&short),
            }))
        })
        .collect()
}

impl Session {
    /// Start a session. `live_input` is a microphone, whose gaps are
    /// watched for; a file or the synthetic watch is not one.
    pub fn new(cfg: &Config, live_input: bool) -> Result<Session, String> {
        if cfg.sample_rate == 0 {
            return Err("the input gave no sample rate".into());
        }
        let notches = tones::typed(&cfg.notch_hz, cfg.sample_rate);
        let typed: Vec<f64> = notches.iter().map(|n| n.hz).collect();
        let resolved = resolve(cfg.bph, cfg.lift_deg, &cfg.calibre, &typed);
        // The look-out listens above core's high-pass, where core does.
        let watch = cfg
            .find_tones
            .then(|| tones::Watch::new(cfg.sample_rate, resolved.live.analysis.envelope.highpass_hz));
        let given_settle = if cfg.settle_s.is_finite() {
            cfg.settle_s.max(0.0)
        } else {
            tg::take::SETTLE_S
        };
        // A Positions Test begins in the first position of its order, and
        // settles and measures by its own times, fixed while it runs.
        // The 24 hour half is set against a full-wind test's kept results.
        let full = match cfg.test_after.as_deref().filter(|_| cfg.test_measure_s.is_some()) {
            Some(dir) => {
                let kept = positions::Kept::in_take(Path::new(dir)).ok_or_else(|| {
                    "The full-wind test's results could not be read from its take.".to_string()
                })?;
                // Still 12 to 36 hours old as the test starts: the list it was
                // picked from may have been read long before (DECISIONS 100).
                let hours = (positions::unix_now() - kept.began_unix) / 3600.0;
                let window = &positions::FULL_WIND_HOURS;
                if !window.contains(&hours) {
                    return Err(format!(
                        "The full-wind test picked began {hours:.0} hours ago, and a 24 Hours After test is set \
                         against one {:.0} to {:.0} hours old. Pick another, or run a full-wind test again.",
                        window.start(),
                        window.end(),
                    ));
                }
                Some(kept)
            }
            None => None,
        };
        let names = PositionNames::parse(&cfg.position_names).unwrap_or_default();
        let test = cfg.test_measure_s.map(|measure_s| {
            let mut test = positions::Test::new(given_settle, measure_s).named(names);
            if let Some(full) = full {
                test = test.after(full);
            }
            // It begins with the take, at its first sample.
            test.tick(0.0);
            test
        });
        let position = match &test {
            Some(t) => t.position(),
            None => Position::parse(&cfg.position).unwrap_or(Position::CH),
        };
        let mut live =
            LiveAnalyzer::new(cfg.sample_rate, resolved.live.clone()).with_figures_as_file();
        live.set_known(resolved.live.analysis.lift_known, false);
        let average_s = tg::input_domain::average_s(cfg.average_s)
            .unwrap_or(tg::live::DEFAULT_AVERAGE_S);
        let settle_s = test.as_ref().map_or(given_settle, |t| t.settle_s);
        let info = SessionInfo {
            watch: cfg.watch.clone(),
            position: position.common().to_string(),
            lift_deg: resolved.lift_deg(),
            // The rate set by hand alone: the calibre's is read from its
            // name again when the take is opened.
            bph: cfg.bph.filter(|b| tg::set_rate::in_range(*b)),
            device: cfg.device.clone(),
            sample_rate: cfg.sample_rate,
            bits: cfg.bits,
            software: cfg.software.clone(),
            calibre: resolved
                .calibre
                .as_ref()
                .map(|c| c.name.clone())
                .unwrap_or_default(),
            escapement: None,
        };
        let rec = match cfg.save_dir.as_deref() {
            Some(dir) => Some(
                Recorder::start(Path::new(dir), info.clone())
                    .map_err(|e| format!("The take's folder could not be made: {e}"))?,
            ),
            None => None,
        };
        let take_dir = rec.as_ref().map(|r| r.dir().to_path_buf());
        let mut session = Session {
            live,
            gaps: live_input.then(|| GapWatch::new(cfg.sample_rate)),
            rec,
            rec_error: None,
            take_dir,
            info,
            state: State::Listening,
            ended: false,
            error: None,
            given_bph: cfg.bph,
            given_lift: cfg.lift_deg,
            calibre_name: cfg.calibre.clone(),
            resolved,
            average_s,
            settle_s,
            clock_ppm: cfg.clock_ppm.filter(|p| tg::input_domain::card_ppm(*p).is_ok()),
            position,
            moves: vec![(0.0, position)],
            // A take's opening stretch is not settled: no move began it
            // (as the desktop app has it). A Positions Test settles each
            // position it measures, its first too.
            settles: if test.is_some() && settle_s > 0.0 {
                vec![(0.0, settle_s)]
            } else {
                Vec::new()
            },
            // A test's opening settle is shown on the cards as a move's is.
            settle_to: test.as_ref().map(|t| t.settle_s).filter(|s| *s > 0.0),
            anchor: None,
            numbering: NumberingSeen::default(),
            strip_generation: 0,
            tick_ahead: 0.0,
            sides: 0.0,
            trend: Vec::new(),
            trend_step_s: 1.0,
            trend_newest: None,
            spark: VecDeque::new(),
            next_second: 1.0,
            skipped: Vec::new(),
            skipped_ahead: 0,
            trend_rev: Arc::new(AtomicU64::new(0)),
            trend_read: 0,
            trend_revision: next_trend_revision(),
            last: None,
            passes: 0,
            notices: VecDeque::new(),
            cuts: VecDeque::new(),
            plugs_in: false,
            input_name: None,
            rec_lost: false,
            stopped_settling: false,
            test,
            kept_test: None,
            test_live: None,
            test_live_next: 0.0,
            take_table: None,
            take_table_built: None,
            take_table_seq: 0,
            take_table_jobs: 0,
            overlay_scales: Default::default(),
            hold: watch.is_some().then(Vec::new),
            held: 0,
            watch,
            looked: false,
            found: Vec::new(),
            follows: live_input,
            follow: tones::Follow::default(),
            // Only a microphone's tones are an input's to remember.
            tones_file: cfg.tones_file.as_ref().filter(|_| live_input).map(PathBuf::from),
            memory: None,
            typed,
            notches,
            came_up: Vec::new(),
            reading: None,
            tail: None,
            whole: false,
            read_again_whole: false,
            no_beat_min: cfg.no_beat_stop_min.map(tg::power_reserve::no_beat_stop_min),
            no_beat: live_input.then(NoBeat::default),
            no_beat_stop: None,
            names,
        };
        // Whether it plugs in is not known until Android has routed to it.
        session.set_input(&cfg.input_key, &cfg.device, false);
        if session.hold.is_none() {
            // Nothing to look for: the notches are the typed ones, now.
            session.note_notches();
        }
        // What reading the take again needs that core's record lacks.
        session.note_settle();
        if session.clock_ppm.is_some() {
            session.note_clock();
        }
        Ok(session)
    }

    /// Note `text` in the take, where one is written; `what` names it if
    /// it cannot be.
    fn note(&mut self, text: &str, what: &str) {
        if let Some(rec) = self.rec.as_mut() {
            if let Err(e) = rec.note(text) {
                self.rec_error = Some(format!("The take's {what} could not be noted in it: {e}"));
            }
        }
    }

    /// Note the take's Settle in it ([`SETTLE_NOTE`]).
    fn note_settle(&mut self) {
        self.note(&format!("{SETTLE_NOTE}{}", self.settle_s), "Settle");
    }

    /// Note the take's clock correction in it ([`CLOCK_NOTE`]).
    fn note_clock(&mut self) {
        let ppm = self.clock_ppm.map_or_else(|| "none".to_string(), |p| p.to_string());
        self.note(&format!("{CLOCK_NOTE}{ppm}"), "clock correction");
    }

    /// Name the input the take is heard from, by the key the tones found
    /// on each input are remembered under and the name the app gives it,
    /// and say whether it is one that plugs in. What is remembered of it
    /// is taken out of this take too, where its first sound is still held
    /// ([`Self::release`]), and what this take sees is remembered for it.
    pub fn set_input(&mut self, key: &str, name: &str, plugs_in: bool) {
        self.plugs_in = plugs_in;
        let file = self.tones_file.as_ref().filter(|_| self.watch.is_some());
        if let (Some(file), false) = (file, key.is_empty()) {
            self.memory = Some(tones::Memory::open(file, key, name, tones::today()));
        }
    }

    /// Android has routed the take to the input `key`, `name`, before its
    /// first sound: [`Self::set_input`], and noted in the take
    /// ([`INPUT_NOTE`]). Core's record names the input the app asked for,
    /// "Microphone" where Android picks; this names the one heard
    /// (DECISIONS 68).
    pub fn routed(&mut self, key: &str, name: &str, plugs_in: bool) {
        self.note(&format!("{INPUT_NOTE}{name}"), "input");
        self.input_name = Some(name.to_string());
        self.set_input(key, name, plugs_in);
    }

    /// Android has moved the take to another input, `name`, as it
    /// listens: a USB microphone pulled or come back. The sound after it is
    /// another microphone's, so it is a break, with no time lost unless the
    /// sound stopped too. In the take's record the break names the input
    /// heard after it, as core's recorder names one after a pause
    /// (`Recorder::pause_here` and `resume`). It is noted and said, nothing is
    /// read across it, and the take remembers no tones from then on, as what
    /// it saw can no longer be told apart by input (DECISIONS 69). Unless
    /// the clock correction `keeps_clock`, the two microphones' differing,
    /// it is set aside and that is said: the figures on show move by the
    /// difference (DECISIONS 74).
    pub fn reroute(&mut self, name: &str, plugs_in: bool, keeps_clock: bool) {
        if self.state != State::Listening {
            return;
        }
        if let Some(rec) = self.rec.as_mut() {
            let named = rec.pause_here();
            rec.resume(name);
            if let Err(e) = named {
                self.rec_error = Some(format!("The change of input could not be noted in the take: {e}"));
            }
        }
        self.note(&format!("{INPUT_NOTE}{name}"), "input");
        self.input_name = Some(name.to_string());
        self.plugs_in = plugs_in;
        self.memory = None;
        // The look under way starts again on the new microphone's sound, and
        // the looks after it count from there: a look across the move missed
        // a tone only the new one carries, and in a take's first look left
        // it in the whole take (DECISIONS 90).
        if let Some(watch) = self.watch.as_mut() {
            watch.lost();
        }
        let at = self.duration_s();
        self.follow.take(at, &[]);
        match self.hold.as_mut() {
            Some(hold) if self.held > 0 => hold.push(Held::Sound(Live::Cut)),
            Some(_) => {}
            None => self.give(Live::Cut),
        }
        // Said where it was made, the sound held for the first look counted.
        self.notices.push_back((at, comes_from_text(name)));
        if !keeps_clock && self.clock_ppm.is_some() {
            self.set_clock_ppm(None);
            self.notices.push_back((at, SET_ASIDE.to_string()));
        }
        while self.notices.len() > MAX_NOTICES {
            self.notices.pop_front();
        }
        self.passes += 1;
    }

    /// Note in the take which tones it is read without, "none" where it is
    /// read without any: one of core's notes, which opening the take again
    /// reads back ([`tones::noted`]). A take that noted none was opened
    /// with whatever Notch Out held by then (DECISIONS 65).
    fn note_notches(&mut self) {
        let text = tones::note_text(&self.notches);
        self.note(&text, "notches");
    }

    /// The seconds of the take's first sound held back from core.
    fn held_s(&self) -> f64 {
        self.held as f64 / f64::from(self.live.sample_rate().max(1))
    }

    /// Give core the take's first sound, its notches fixed first: the
    /// tones typed, then those the first look found and those remembered
    /// of the input ([`tones::choose`]). Core takes its notches when it
    /// starts, so where there are more than the typed it is started
    /// again with them: it has been given no sound yet.
    fn release(&mut self) {
        let Some(held) = self.hold.take() else {
            return;
        };
        let known = self.memory.as_ref().map_or(&[][..], tones::Memory::tones);
        let rate = self.live.sample_rate();
        let notches = tones::choose(&self.typed, &self.found, known, rate);
        if notches.len() > self.notches.len() {
            let hz: Vec<f64> = notches.iter().map(|n| n.hz).collect();
            self.resolved = resolve(self.given_bph, self.given_lift, &self.calibre_name, &hz);
            let mut live = LiveAnalyzer::new(rate, self.resolved.live.clone()).with_figures_as_file();
            live.set_known(self.resolved.live.analysis.lift_known, false);
            self.live = live;
        }
        self.notches = notches;
        self.note_notches();
        self.held = 0;
        for h in held {
            match h {
                Held::Sound(l) => self.give(l),
                Held::Move(pos) => self.stretch_to(pos),
            }
        }
        self.passes += 1;
    }

    /// Hear `l` for steady tones: the take's first look, and for a
    /// microphone the looks after it.
    fn look_out(&mut self, l: &Live) {
        let looks = match (self.watch.as_mut(), l) {
            (None, _) => return,
            (Some(watch), Live::Block(b)) => watch.hear(&b.samples),
            (Some(watch), _) => {
                // Sound was lost, or jumped: no look is taken across it.
                watch.lost();
                return;
            }
        };
        for (at_s, found, ticks) in looks {
            // The first look notches what it finds, for this take: a tone
            // that hides the watch from core is taken out before any reading
            // (DECISIONS 55).
            if !self.looked {
                self.looked = true;
                self.found.clone_from(&found);
            }
            if !self.follows {
                // A file's tones are found once, as it starts.
                self.watch = None;
                return;
            }
            // A look takes a tone to remember only where core hears a watch
            // or something ticks over the quiet: with no watch on the stand
            // faint lines were remembered for 30 days (DECISIONS 55). One not
            // taken breaks the run of looks a tone is seen by, as a move to
            // another microphone does (DECISIONS 90): a tone found either
            // side of such looks was seen in three that were not half a
            // minute of it (DECISIONS 170).
            if !ticks && !self.last.as_ref().is_some_and(|r| r.watch_heard) {
                self.follow.take(at_s, &[]);
                continue;
            }
            let new = self.follow.take(at_s, &found);
            self.saw(&new);
        }
    }

    /// The take saw the tones `new` for the first time: they are
    /// remembered for its input, and one the take is not read without is
    /// kept to be said ([`Self::tones_doc`]), with what becomes of it.
    fn saw(&mut self, new: &[tones::Seen]) {
        if new.is_empty() {
            return;
        }
        let today = tones::today();
        if let Some(memory) = self.memory.as_mut() {
            // Now, not only at Stop: a take can end without one.
            let _ = memory.remember(self.follow.seen(), today);
        }
        if self.hold.is_some() {
            return;
        }
        let rate = self.live.sample_rate();
        let next = self
            .memory
            .as_ref()
            .map(|m| tones::choose(&self.typed, &[], m.tones(), rate));
        for seen in new {
            if self.notches.iter().any(|n| tones::same(seen.hz, n.hz)) {
                continue;
            }
            let next = next
                .as_ref()
                .is_some_and(|next| next.iter().any(|n| tones::same(seen.hz, n.hz)));
            self.came_up.push((seen.hz, self.live.duration_s(), next));
        }
        self.passes += 1;
    }

    pub fn passes(&self) -> u64 {
        self.passes
    }

    pub fn state(&self) -> State {
        self.state
    }

    /// The source reached its end, or failed: nothing more will come.
    pub fn ended(&self) -> bool {
        self.ended
    }

    /// The seconds of sound taken in: what core has, and what is held
    /// for it while the take's tones are found.
    pub fn duration_s(&self) -> f64 {
        self.live.duration_s() + self.held_s()
    }

    /// Take what an input sent, as `record`'s loop takes it.
    pub fn feed(&mut self, ev: Event) {
        if self.state != State::Listening {
            return;
        }
        let came = match ev {
            Event::Audio(b) => match self.gaps.as_mut() {
                Some(g) => g.push(b),
                None => vec![Live::Block(b)],
            },
            Event::Lost(frames) => match self.gaps.as_mut() {
                Some(g) => g.lost(frames),
                None => Vec::new(),
            },
            Event::Glitch => match self.gaps.as_mut() {
                Some(g) => g.glitch(),
                None => Vec::new(),
            },
            // The end is a pass of its own: the app asks for a snapshot
            // only when the count moves, and this one says the sound ended.
            Event::End => {
                self.ended = true;
                self.passes += 1;
                self.gaps.as_mut().map(GapWatch::finish).unwrap_or_default()
            }
            Event::Error(e) => {
                self.ended = true;
                self.passes += 1;
                self.error = Some(tg::capture::explain_error(&e));
                Vec::new()
            }
        };
        for l in came {
            self.take(l);
        }
        self.follow_no_beat();
        if self.ended {
            // Nothing more comes: what is held is all there is to read.
            self.release();
        }
    }

    /// Stop With No Beat (#1934), followed as the desktop app follows it
    /// (`no_beat_follow`): a microphone's take listening, with no Positions
    /// Test, that has heard no beat for the minutes set is to stop as Stop
    /// stops it, and says why in core's words. Never before a first beat;
    /// the silence is of sound listened to, a break in it not counted. Read
    /// once a second of sound; the app stops the take ([`Self::no_beat_due`]).
    fn follow_no_beat(&mut self) {
        let Some(min) = self.no_beat_min else {
            return;
        };
        if self.state != State::Listening || self.test.is_some() || self.no_beat_stop.is_some() {
            return;
        }
        // Listening last started again where the newest break ends: the
        // take's clock moves on by the time a break lost, which wasn't
        // listened to, so its silence is counted from there (core's
        // `listened_from_s`, as the desktop passes `resumed_s`).
        let resumed = self.skipped.last().map(|&(_, end)| end);
        let Some(nb) = self.no_beat.as_mut() else {
            return;
        };
        let now = self.live.duration_s();
        if now - nb.read_s < 1.0 {
            return;
        }
        nb.read_s = now;
        let (_, heard) = nb.rate.hold(&mut nb.bph, self.live.bph(), self.live.beats());
        if !heard.stopped_after(now, f64::from(min) * 60.0, resumed) {
            return;
        }
        let Some(last) = heard.last_s else {
            return;
        };
        // When the last beat was heard, by the tablet's clock and time zone.
        let since = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .ok()
            .and_then(|d| tg::power_reserve::ago_words(d.as_secs_f64(), now - last));
        self.no_beat_stop = Some(tg::power_reserve::no_beat_stop_text(since.as_deref(), min));
        self.passes += 1;
    }

    /// Whether the take is to stop now, as Stop stops it: no beat heard for
    /// the minutes Stop With No Beat is set to ([`Self::follow_no_beat`]).
    pub fn no_beat_due(&self) -> bool {
        self.no_beat_stop.is_some()
    }

    /// Stop With No Beat switched on at `min` minutes, kept within core's
    /// least and most, or off (None), for the take listening (#1934).
    pub fn set_no_beat_stop(&mut self, min: Option<u32>) {
        self.no_beat_min = min.map(tg::power_reserve::no_beat_stop_min);
    }

    /// How positions are named from now (#1994): the test's words, the
    /// strip's marks, the pane and the reports. The take keeps its codes.
    pub fn set_position_names(&mut self, names: PositionNames) {
        self.names = names;
        if let Some(test) = self.test.as_mut() {
            test.names = names;
        }
        self.passes += 1;
    }

    /// Take what the input gave: written to the take as it comes, heard
    /// for steady tones, and given to core, at once or, while the take's
    /// first sound is held, when its tones are found.
    fn take(&mut self, l: Live) {
        self.write_down(&l);
        self.look_out(&l);
        let Some(hold) = self.hold.as_mut() else {
            self.give(l);
            return;
        };
        let before = self.held;
        if let Live::Block(b) = &l {
            self.held += b.samples.len() as u64;
        }
        hold.push(Held::Sound(l));
        // The take's length on the screen runs on while its sound is held.
        let rate = u64::from(self.live.sample_rate().max(1));
        if 2 * before / rate != 2 * self.held / rate {
            self.passes += 1;
        }
        if self.looked || self.held as f64 >= HOLD_MOST_S * rate as f64 {
            self.release();
        }
    }

    /// The settings a kept take is read whole with: the analysis it is
    /// heard with here (its beat rate, lift, escapement and notches), on its
    /// sound card's own clock, as its own correction is put on its rates
    /// here, as when it was heard (DECISIONS 68 and 105).
    pub fn whole_settings(&self) -> tg::take::EntrySettings {
        tg::take::EntrySettings {
            stream: tg::stream::StreamConfig {
                analysis: self.resolved.live.analysis.clone(),
                ..Default::default()
            },
            card_clock: true,
            settle_s: None,
        }
    }

    /// A take opened from Takes is about to be read whole, or read whole
    /// again.
    pub fn begin_reading(&mut self) {
        self.whole = true;
        self.read_again_whole = false;
        self.reading = Some(0.0);
        self.passes += 1;
    }

    /// Whether the take read whole is to be read whole again, at a beat rate
    /// or escapement picked since its read was made; taken once.
    pub fn take_read_again(&mut self) -> bool {
        std::mem::take(&mut self.read_again_whole)
    }

    /// Whether the take read whole is to be read whole again, at a beat rate
    /// or escapement picked since its read was made: looked at, not taken.
    /// Only a read's beginning clears it ([`Self::begin_reading`]), so a
    /// pick made as a read ends is never lost (DECISIONS 189).
    pub fn read_again_pending(&self) -> bool {
        self.read_again_whole
    }

    /// Whether a take is being read whole.
    pub fn reading_whole(&self) -> bool {
        self.reading.is_some()
    }

    /// How far the take being read whole has got, seconds of its sound.
    /// True: something new to draw.
    pub fn reading_to(&mut self, s: f64) -> bool {
        self.reading = Some(s);
        self.passes += 1;
        true
    }

    /// The take could not be read whole, `why`: said, and it ends.
    pub fn read_failed(&mut self, why: String) {
        self.reading = None;
        self.error = Some(why);
        self.ended = true;
        self.passes += 1;
    }

    /// A kept take read whole by core (`take::open_files`), made this
    /// session's, as the desktop app makes an opened take's engine from the
    /// beats read (its `ready_engine`): the engine from core's log, put on
    /// the take's clock ([`crate::whole::TakeClock`]); the positions, Settle
    /// and microphones the take noted, each at its second; nothing read
    /// across a break, a move or a settle's end (core's `reading_cuts`); its
    /// own clock correction on its rates; each break said where it was; and
    /// then stopped, as Stop leaves a take heard to its end. Its sound was
    /// heard again through the live analysis, at three or four times its
    /// speed on the tablet (DECISIONS 46, 64, 65, 68 and 105).
    pub fn read_whole(
        &mut self,
        opened: tg::take::OpenedEntry,
        kept: &crate::catalog::Kept,
        read_with: &tg::stream::StreamConfig,
        tail: Option<Vec<f32>>,
    ) {
        let rate = self.live.sample_rate();
        let listed: Vec<(f64, f64)> = kept
            .breaks
            .iter()
            .map(|&(frame, gap)| (tg::take_length::length_s(frame, rate), gap))
            .collect();
        let clock = crate::whole::TakeClock::new(&listed);
        let mut log = opened.log;
        clock.put_on(&mut log);

        // The positions and Settle the take noted, each at its second of
        // sound: a Settle before a move at the same second, which then
        // settles by it; a move to the position it is in is none, as when
        // it was heard.
        let mut settle_s = self.settle_s;
        let mut settle_changes = kept.settles.iter().peekable();
        let mut moves: Vec<(f64, Position)> = self.moves.first().copied().into_iter().collect();
        let mut settles: Vec<(f64, f64)> = Vec::new();
        for (s, code) in &kept.moves {
            while let Some(&(_, settle)) = settle_changes.next_if(|c| c.0 <= *s) {
                settle_s = settle.max(0.0);
            }
            let Some(pos) = Position::parse(code) else {
                continue;
            };
            if moves.last().is_some_and(|m| m.1 == pos) {
                continue;
            }
            let at = clock.at(*s);
            if at <= 0.0 {
                if let Some(first) = moves.first_mut() {
                    first.1 = pos;
                }
                continue;
            }
            moves.push((at, pos));
            if settle_s > 0.0 {
                settles.push((at, at + settle_s));
            }
        }
        for &(_, settle) in settle_changes {
            settle_s = settle.max(0.0);
        }

        // Nothing read across a break, a move or a settle's end.
        let breaks: Vec<breaks::Break> = opened
            .breaks
            .iter()
            .map(|b| breaks::Break {
                audio_s: clock.at(b.audio_s),
                gap_s: b.gap_s,
            })
            .collect();
        let changes: Vec<f64> = moves.iter().map(|m| m.0).collect();
        // The engine at the settings its read was made at.
        let mut cfg = self.resolved.live.clone();
        cfg.analysis = read_with.analysis.clone();
        let mut live = LiveAnalyzer::from_log(log, cfg);
        live.set_breaks(tg::take::reading_cuts(&breaks, &changes, &settles));
        // A lift changed while the take was read: the engine brought to it by
        // its own setter, as the desktop app brings an opened take's engine
        // (its `retune`). A beat rate or escapement changed meanwhile reads
        // the take whole again, as one picked once it is open does.
        let (was, now) = (&read_with.analysis, &self.resolved.live.analysis);
        if self.resolved.lift_deg() != was.amplitude.lift_deg {
            live.set_lift(self.resolved.lift_deg());
        }
        if now.lift_known != was.lift_known {
            live.set_known(now.lift_known, false);
        }
        self.read_again_whole = now.bph != was.bph || now.amplitude.escapement != was.amplitude.escapement;
        self.live = live;
        // Read whole again: what the read before made of it goes.
        self.anchor = None;
        self.strip_generation += 1;
        self.last = None;
        self.notices.clear();
        // Which side's unlock is the earlier too, for this read's readings
        // to say, as for a take first opened: core names each read's
        // sides afresh, and the read before's may be the other way round
        // (DECISIONS 118).
        self.sides = 0.0;
        self.tick_ahead = 0.0;
        self.state = State::Listening;
        let end = self.live.duration_s();
        self.follow_clock(end);

        if let Some(&(_, last)) = moves.last() {
            self.position = last;
            self.info.position = last.common().to_string();
        }
        self.settle_to = settles.last().map(|s| s.1).filter(|&to| to > end);
        self.moves = moves;
        self.settles = settles;
        self.settle_s = settle_s;
        self.skipped = clock.stretches();
        self.skipped_ahead = 0;

        // Each break said where it was, as when the take was heard: a move
        // to another microphone at its second said with it (DECISIONS 69).
        for &(s, gap) in &listed {
            let at = clock.at(s) + gap.max(0.0);
            let moved = kept.inputs.iter().find(|m| (m.0 - s).abs() <= 1e-9).map(|m| m.1.clone());
            let text = if gap > 0.0 {
                Some(stopped_text(gap))
            } else if moved.is_none() {
                Some(breaks::GLITCH_TEXT.to_string())
            } else {
                None
            };
            if let Some(text) = text {
                self.notices.push_back((at, text));
            }
            if let Some(name) = moved {
                self.notices.push_back((at, comes_from_text(&name)));
                self.input_name = Some(name);
            }
        }
        while self.notices.len() > MAX_NOTICES {
            self.notices.pop_front();
        }

        self.tail = tail.map(|t| (end - t.len() as f64 / f64::from(rate.max(1)), t));
        // Read as Stop reads a take heard to its end; its trend is read
        // outside the lock ([`Self::trend_job`]) before it is said to be
        // open ([`Self::opened`]).
        let _ = self.stop();
        self.trend_stale();
    }

    /// The take read whole is open, its trend read: its read has ended.
    pub fn opened(&mut self) {
        self.reading = None;
        self.ended = true;
        self.passes += 1;
    }

    /// `len_s` seconds of the take's sound from `from_s`: the engine's, while
    /// it holds them, else an opened take's last seconds.
    fn sound(&self, from_s: f64, len_s: f64) -> Option<&[f32]> {
        self.live.sound(from_s, len_s).or_else(|| {
            let (start, tail) = self.tail.as_ref()?;
            let fs = f64::from(self.live.sample_rate());
            let i0 = ((from_s - start) * fs).round();
            let i1 = ((from_s + len_s - start) * fs).round();
            (i0 >= 0.0 && i1 > i0 && i1 <= tail.len() as f64).then(|| &tail[i0 as usize..i1 as usize])
        })
    }

    /// A break here, given as the input gives one while a take is heard:
    /// written into the take and said, the `gap_s` seconds lost kept on its
    /// clock and nothing read across it. One of no time lost is a glitch
    /// (DECISIONS 64), but where the sound moved to another microphone
    /// there, `now_from`, it is that move, said as it is heard (DECISIONS
    /// 69). Named for the replay that gave an opened take its breaks this
    /// way; an opened take is read whole by core now, its breaks said by
    /// [`Self::read_whole`] (DECISIONS 105), and only the tests give one.
    pub fn replay_break(&mut self, gap_s: f64, now_from: Option<&str>) {
        let l = match (gap_s > 0.0, now_from) {
            (true, _) => Live::Break(gap_s),
            (false, Some(_)) => Live::Cut,
            (false, None) => Live::Glitch,
        };
        self.take(l);
        if let Some(name) = now_from {
            self.input_name = Some(name.to_string());
            self.notices.push_back((self.live.duration_s(), comes_from_text(name)));
            while self.notices.len() > MAX_NOTICES {
                self.notices.pop_front();
            }
        }
    }

    /// Write `l` into the take, as `record`'s loop writes it.
    fn write_down(&mut self, l: &Live) {
        let Some(rec) = self.rec.as_mut() else {
            return;
        };
        match l {
            Live::Block(b) => {
                if let Err(e) = rec.write(b) {
                    // Listening carries on; the take keeps what it has.
                    self.lose_recording(&format!("The sound could not be written: {e}"));
                }
            }
            lost => rec.lost_at(lost),
        }
    }

    /// Give `l` to core.
    fn give(&mut self, l: Live) {
        match l {
            Live::Block(b) => {
                // As the app's feed: never held up by a read as a file.
                if self.live.push_without_waiting(&b.samples) {
                    self.passes += 1;
                    self.after_pass();
                }
            }
            lost => {
                // The input stalled, glitched or its queue filled: a
                // break, the time lost left out.
                let gap = lost.lost_s();
                let from = self.live.duration_s();
                self.live.skip(gap);
                // No sound there: the trend reads nothing in it ([`Session::after_pass`]).
                if gap > 0.0 {
                    self.skipped.push((from, from + gap));
                    // A Positions Test measuring as the sound stopped measures
                    // the position again, from a settle, as Restart does: each
                    // position gets its measure of sound. Lost inside the
                    // window, the time used it up (DECISIONS 81).
                    let now = self.live.duration_s();
                    let measuring = self
                        .test
                        .as_ref()
                        .filter(|t| t.running())
                        .is_some_and(|t| matches!(t.phase_at(from), TestPhase::Measuring(_)));
                    if measuring {
                        if let Some(test) = self.test.as_mut() {
                            test.redo(now);
                        }
                        self.settle_again(now);
                    }
                }
                if matches!(lost, Live::Break(_)) {
                    // The sound stopped and has come back.
                    let at = self.live.duration_s();
                    self.cuts.push_back(at);
                    while self.cuts.front().is_some_and(|&was| was <= at - CUTS_OVER_S) {
                        self.cuts.pop_front();
                    }
                }
                let text = match lost {
                    Live::Dropped(gap) => Some(format!(
                        "{} of sound was lost (the input's queue filled). It is left out as a break.",
                        breaks::lost_text(gap)
                    )),
                    Live::Break(gap) => Some(stopped_text(gap)),
                    Live::Glitch => Some(breaks::GLITCH_TEXT.to_string()),
                    Live::Block(_) | Live::Cut => None,
                };
                if let Some(text) = text {
                    self.notices.push_back((self.live.duration_s(), text));
                    while self.notices.len() > MAX_NOTICES {
                        self.notices.pop_front();
                    }
                }
            }
        }
    }

    /// While listening at `now`: `Some(true)` while the watch settles
    /// after a move (read nothing), `Some(false)` as that ends (start the
    /// readings afresh), `None` otherwise. The desktop app's rule.
    fn settling_now(&mut self, now: f64) -> Option<bool> {
        let end = self.settle_to?;
        if now < end {
            return Some(true);
        }
        self.settle_to = None;
        Some(false)
    }

    fn settle_left(&self, now: f64) -> Option<f64> {
        self.settle_to.filter(|end| now < *end).map(|end| end - now)
    }

    fn after_pass(&mut self) {
        let t = self.live.duration_s();
        self.follow_clock(t);
        // The strip follows the beats through a settle too.
        self.follow_numbering();
        self.anchor_from_first_beats();
        self.test_tick(t);
        if self.state != State::Listening {
            return;
        }
        match self.settling_now(t) {
            Some(true) => {
                self.last = None;
                return;
            }
            Some(false) => {
                self.live.new_stretch();
                self.last = None;
                // The trend takes no reading from inside the settle.
                self.next_second = self.next_second.max(t.floor() + 1.0);
                return;
            }
            None => {}
        }
        // The trend: the reading at each whole second the figures have
        // reached, as the desktop app keeps its own, so its points are a
        // second apart however the figures trail the sound. The cards show
        // the newest of them: one reading a second, where there were three
        // (the newest every pass besides), and each costs more as a take
        // with its beat rate set grows (DECISIONS 48).
        // Stretches left behind need no more looking at.
        let from = self.next_second;
        while self.skipped.get(self.skipped_ahead).is_some_and(|&(_, end)| end <= from) {
            self.skipped_ahead += 1;
        }
        while self.next_second <= self.live.settled_s().floor() {
            let second = self.next_second;
            // A stretch skipped for a break holds no sound: no reading is
            // taken at each of its seconds, where one taken under the lock at
            // each second of ten minutes skipped held the listening up for
            // half a second on a desktop (DECISIONS 51).
            let ahead = &self.skipped[self.skipped_ahead..];
            if let Some(&(_, end)) = ahead.iter().find(|&&(from, end)| from < second && second < end) {
                self.next_second = end.ceil().max(second + 1.0);
                continue;
            }
            let at = self.live.reading_at(second, self.average_s);
            // The figures are read as a file a little behind the sound:
            // until they reach this second, it waits for a later pass.
            if at.time_s < second - 1e-6 {
                break;
            }
            self.keep(second, &at);
            self.next_second += 1.0;
            self.last = Some(at);
            self.note_sides();
        }
    }

    /// Put the rates on the correction known for this input, as core's
    /// `session::fixed_clock` makes one steady error over the take so far.
    fn follow_clock(&mut self, duration_s: f64) {
        let fit = self
            .clock_ppm
            .and_then(|ppm| reading::fixed_clock(ppm, duration_s));
        self.live.set_rate_clock(fit.as_ref());
    }

    /// Follow core's renumbering of the beats already given: the strip's
    /// anchor moves with them, and where the sides were named the other
    /// way round, which side's unlock is the earlier turns round too.
    fn follow_numbering(&mut self) {
        let was = self.anchor.as_ref().map(|a| a.index);
        if !self
            .live
            .follow_numbering(&mut self.anchor, &mut self.numbering)
        {
            return;
        }
        self.strip_generation += 1;
        let now = self.anchor.as_ref().map(|a| a.index);
        if let (Some(was), Some(now)) = (was, now) {
            if (now - was).rem_euclid(2) == 1 {
                self.tick_ahead = -self.tick_ahead;
                self.sides = -self.sides;
            }
        }
    }

    /// Which side's unlock comes the earlier, from the readings on the
    /// cards: what most of the last minute's said, each counting by how
    /// far apart it had the unlocks. One reading does not turn the rows
    /// round: on a faint signal a reading's unlock is at times found in
    /// the wrong place, and its beat error then has the other sign. A
    /// reading with no unlock doesn't say, and what the others said stands.
    fn note_sides(&mut self) {
        let Some(r) = self.last.as_ref() else {
            return;
        };
        let says = tick_ahead(r.beat_error_unlock_ms, r.beat_error_ms)
            .zip(unlock_ahead(r.beat_error_unlock_ms, r.beat_error_ms));
        if let Some((sign, ahead)) = says {
            self.sides = self.sides * SIDES_KEEP + sign * ahead.min(SIDES_MOST_MS);
            if self.sides != 0.0 {
                self.tick_ahead = self.sides.signum();
            }
        }
    }

    fn anchor_from_first_beats(&mut self) {
        if self.anchor.is_some() {
            return;
        }
        let beats = self.live.beats();
        if let (Some(bph), true) = (self.live.bph(), beats.len() >= ANCHOR_BEATS) {
            let period = 3600.0 / f64::from(bph);
            self.anchor = Anchor::centre_on(&beats[..ANCHOR_BEATS], period, ANCHOR_BEATS);
        }
    }

    /// Centre the strip on the newest beats: the strip's Centre action.
    pub fn recentre(&mut self) {
        let beats = self.live.beats();
        if let Some(bph) = self.live.bph() {
            let period = 3600.0 / f64::from(bph);
            if let Some(a) = Anchor::centre_on(beats, period, ANCHOR_BEATS) {
                self.anchor = Some(a);
                self.strip_generation += 1;
            }
        }
    }

    /// Keep a reading in the trend over the whole take and in the last
    /// minute the sparklines show.
    fn keep(&mut self, t: f64, r: &LiveReading) {
        let Some(p) = TrendPoint::heard(t, r) else {
            return;
        };
        if self.keep_in_trend(p) {
            self.spark.push_back(p);
            self.trim_spark();
        }
    }

    /// Keep `p` in the trend over the whole take, thinned by core's
    /// [`keep_trend_point`]. False where it is no later than the newest:
    /// one reading a moment, and the trend's times only run on.
    fn keep_in_trend(&mut self, p: TrendPoint) -> bool {
        let newest = self.trend_newest.or(self.trend.last().copied());
        if newest.is_some_and(|n| p.t <= n.t + 1e-9) {
            return false;
        }
        self.trend_newest = keep_trend_point(
            &mut self.trend,
            &mut self.trend_step_s,
            MAX_TREND,
            |p| p.t,
            p,
        );
        self.trend_revision = next_trend_revision();
        true
    }

    /// The readings kept one a second hold the [`RECENT_S`] up to their
    /// newest: the sparklines' minute is the last of them.
    fn trim_spark(&mut self) {
        let Some(newest) = self.spark.back().map(|p| p.t) else {
            return;
        };
        while self.spark.front().is_some_and(|f| f.t < newest - RECENT_S) {
            self.spark.pop_front();
        }
    }

    /// What the trend's readings rest on has changed: the trend on show
    /// is behind until it is read again ([`Self::trend_job`]), and stays
    /// on show until then, as the desktop app keeps its run.
    fn trend_stale(&mut self) {
        self.trend_rev.fetch_add(1, Ordering::AcqRel);
        // Said to be behind: a trend sent anew (DECISIONS 177).
        self.trend_revision = next_trend_revision();
        self.passes += 1;
    }

    /// Whether the trend on show was read before the latest change to
    /// what its readings rest on.
    pub fn trend_behind(&self) -> bool {
        self.trend_read != self.trend_rev.load(Ordering::Acquire)
    }

    /// The trend to read again, where it is behind: a copy of the engine
    /// to read outside this session's lock, then to put back with
    /// [`Self::put_recent`] and [`Self::put_trend`].
    pub fn trend_job(&self) -> Option<TrendJob> {
        if !self.trend_behind() {
            return None;
        }
        let stopped = self.state == State::Stopped;
        Some(TrendJob {
            rev: self.trend_rev.load(Ordering::Acquire),
            now: self.trend_rev.clone(),
            live: self.live.clone(),
            average_s: self.average_s,
            settles: self.settles.clone(),
            skipped: self.skipped.clone(),
            read_to: if stopped {
                // To the figure the cards stand on, the trend's newest
                // point: where the take's reading ends, as at Stop.
                let end = self.last.as_ref().map_or(self.live.duration_s(), |r| r.time_s);
                end.floor()
            } else {
                self.next_second - 1.0
            },
            stopped,
        })
    }

    /// The readings that follow a job's own in the place of `old`: those
    /// heard since it was taken, which are on the new footing already;
    /// for a take that had stopped, the figure its cards stand on, as
    /// Stop keeps it.
    fn since<'a>(&self, job: &TrendJob, old: impl Iterator<Item = &'a TrendPoint>) -> Vec<TrendPoint> {
        if job.stopped {
            let stood = self.last.as_ref();
            return stood.and_then(|r| TrendPoint::heard(r.time_s, r)).into_iter().collect();
        }
        old.filter(|p| p.t > job.read_to).copied().collect()
    }

    /// Put the last minute `job` read in the sparklines' place. False
    /// where the job has gone stale: nothing is put.
    pub fn put_recent(&mut self, job: &TrendJob, recent: &TrendRecent) -> bool {
        if job.stale() {
            return false;
        }
        let since = self.since(job, self.spark.iter());
        let newest = recent.0.last().map_or(f64::NEG_INFINITY, |p| p.t);
        self.spark = recent
            .0
            .iter()
            .copied()
            .chain(since.into_iter().filter(|p| p.t > newest + 1e-9))
            .collect();
        self.trim_spark();
        self.passes += 1;
        true
    }

    /// Put the whole take's readings `job` read in the trend's place: it
    /// is on its new footing. False where the job has gone stale: nothing
    /// is put, and the trend stays behind.
    pub fn put_trend(&mut self, job: &TrendJob, whole: TrendWhole) -> bool {
        if job.stale() {
            return false;
        }
        let since = self.since(job, self.trend.iter().chain(&self.trend_newest));
        let TrendWhole(points, step_s) = whole;
        self.trend.clear();
        // The trend goes on at the step it had reached. Begun again at a
        // second, it kept the readings heard after a change a second apart,
        // closer than those before, until the step had grown back
        // (DECISIONS 140).
        self.trend_step_s = step_s;
        self.trend_newest = None;
        for p in points.into_iter().chain(since) {
            self.keep_in_trend(p);
        }
        self.trend_read = job.rev;
        // Read again, and no longer behind, though no point came of it.
        self.trend_revision = next_trend_revision();
        self.passes += 1;
        true
    }

    /// Read the trend again here and now, where it is behind: for a
    /// caller with no thread to read it on. The app reads it in the
    /// background ([`crate::sources::Shared::change`]).
    pub fn read_trend_now(&mut self) {
        while let Some(job) = self.trend_job() {
            let recent = job.recent();
            self.put_recent(&job, &recent);
            if let Some(whole) = job.whole(&recent, || false) {
                self.put_trend(&job, whole);
            }
        }
    }

    /// A new calibre for the take, read at its own beat rate and lift, as
    /// a pick of calibre in Settings sets them (DECISIONS 85).
    pub fn set_calibre(&mut self, calibre: &str) {
        self.retune(None, None, calibre);
    }

    /// A beat rate set for the take, None for its calibre's or Auto. Its
    /// calibre and lift stay its own: an opened take was read again with
    /// Settings' calibre and lift besides (DECISIONS 85).
    pub fn set_bph(&mut self, bph: Option<u32>) {
        let (lift, calibre) = (self.given_lift, self.calibre_name.clone());
        self.retune(bph, lift, &calibre);
    }

    /// A lift angle set for the take, None for its calibre's or core's
    /// default. Its calibre and beat rate stay its own (DECISIONS 85).
    pub fn set_lift(&mut self, lift_deg: Option<f64>) {
        let (bph, calibre) = (self.given_bph, self.calibre_name.clone());
        self.retune(bph, lift_deg, &calibre);
    }

    /// Set the beat rate, the lift angle and the calibre anew, each by the
    /// engine's own setter, as the desktop app retunes a take.
    pub fn retune(&mut self, bph: Option<u32>, lift_deg: Option<f64>, calibre: &str) {
        // Picked again as they stand: the take is not read again for
        // nothing, as for Average Over and the clock correction (DECISIONS
        // 63). Its trend and table were read again, and its session.json
        // written again (DECISIONS 141).
        if bph == self.given_bph && lift_deg == self.given_lift && calibre == self.calibre_name {
            return;
        }
        let was_lift = self.resolved.lift_deg();
        let was = &self.resolved.live.analysis;
        let (was_bph, was_known, was_esc) = (was.bph, was.lift_known, was.amplitude.escapement);
        let notch = self.resolved.live.analysis.envelope.notch_hz.clone();
        let now = resolve(bph, lift_deg, calibre, &notch);
        let a = &now.live.analysis;
        let rate_changed = a.bph != was_bph;
        let reads_otherwise = now.lift_deg() != was_lift || a.lift_known != was_known || a.amplitude.escapement != was_esc;
        // A take opened from Takes is read whole again at a new beat rate or
        // escapement, as the desktop app reads a take on show again
        // (`change_bph`, #2600): asked of its engine, core began its beats
        // again, and with no more sound to come the take showed nothing
        // (DECISIONS 106). Its engine stands meanwhile; one being read is
        // read again once it is.
        let read_whole_again = self.whole && (rate_changed || a.amplitude.escapement != was_esc);
        if read_whole_again {
            self.read_again_whole = true;
        } else if a.bph != was_bph {
            let beats = self.live.beats_gen();
            let stand = self.live.set_bph(a.bph);
            // A new rate starts the strip again: anchored at once on the
            // beats there are, as a stopped take gets no more sound to
            // anchor it, and its strip stood empty until Centre
            // (DECISIONS 88).
            self.anchor = None;
            self.anchor_from_first_beats();
            self.strip_generation += 1;
            if !stand || self.live.beats_gen() != beats {
                // Core began its beats again, or put back those it held from
                // before an earlier change of rate: not the beats the
                // readings since were read from, which may have said the
                // other way. Which side's unlock is the earlier is for these
                // beats' own readings to say (DECISIONS 149).
                self.sides = 0.0;
                self.tick_ahead = 0.0;
            }
        }
        if now.lift_deg() != was_lift {
            self.live.set_lift(now.lift_deg());
        }
        if a.lift_known != was_known {
            self.live.set_known(a.lift_known, false);
        }
        if a.amplitude.escapement != was_esc && !read_whole_again {
            self.live.set_escapement(a.amplitude.escapement);
        }
        self.given_bph = bph;
        self.given_lift = lift_deg;
        self.calibre_name = calibre.to_string();
        self.info.lift_deg = now.lift_deg();
        self.info.bph = bph.filter(|b| tg::set_rate::in_range(*b));
        self.info.calibre = now
            .calibre
            .as_ref()
            .map(|c| c.name.clone())
            .unwrap_or_default();
        self.resolved = now;
        self.note_info();
        self.trend_stale();
        self.read_again();
        if reads_otherwise || rate_changed {
            self.test_read_again(rate_changed);
        }
    }

    /// The Positions Test read again for a change of what its readings rest
    /// on: an ended one whole, as at its end; a running one's positions
    /// measured so far, as it goes on. A new beat rate can start core's
    /// beats again, leaving nothing to read the positions before it by: an
    /// ended test then keeps its readings, and its report says the rate,
    /// lift and calibre they were read at (DECISIONS 75).
    fn test_read_again(&mut self, rate_changed: bool) {
        let Some(test) = self.test.as_mut() else {
            return;
        };
        if test.running() {
            if !rate_changed {
                test.read_again();
            }
        } else if test.readings.is_some() && !rate_changed {
            self.finish_test();
        }
    }

    pub fn set_average(&mut self, average_s: f64) {
        let Ok(s) = tg::input_domain::average_s(average_s) else {
            return;
        };
        if s == self.average_s {
            return;
        }
        self.average_s = s;
        self.trend_stale();
        self.read_again();
    }

    pub fn set_settle(&mut self, settle_s: f64) {
        // Fixed while a test runs: its windows were placed by it.
        if self.test.as_ref().is_some_and(positions::Test::running) {
            return;
        }
        if settle_s.is_finite() && settle_s.max(0.0) != self.settle_s {
            self.settle_s = settle_s.max(0.0);
            // The moves after it settle by it, the take's opening again too.
            self.note_settle();
        }
    }

    pub fn set_clock_ppm(&mut self, ppm: Option<f64>) {
        let ppm = ppm.filter(|p| tg::input_domain::card_ppm(*p).is_ok());
        // Typing "12" then "12." gives the same twice: the take is not read
        // again for nothing (DECISIONS 63).
        if ppm == self.clock_ppm {
            return;
        }
        self.clock_ppm = ppm;
        // The whole take is read with it, so its opening again is too.
        self.note_clock();
        self.follow_clock(self.live.duration_s());
        self.trend_stale();
        self.read_again();
        self.test_read_again(false);
    }

    /// The clock correction the take is read with, in words: core's for the
    /// error, and the microphone it was typed for where Android named one
    /// (DECISIONS 73).
    fn correction_words(&self, ppm: f64) -> String {
        let error = tg::clock::ppm_words(ppm, None);
        match &self.input_name {
            Some(name) => format!("Corrected for the clock of {name}, {error}, as typed for it in Settings."),
            None => format!("Corrected for the input's clock, {error}, as typed in Settings."),
        }
    }

    /// The cards' reading read again now, after a setting changed.
    fn read_again(&mut self) {
        let settling = self.settle_left(self.live.duration_s()).is_some() || self.stopped_settling;
        if self.live.duration_s() > 0.0 && !settling {
            self.last = Some(self.live.reading(self.average_s));
            self.note_sides();
        }
    }

    /// Write the take's settings into its `session.json` again.
    fn note_info(&mut self) {
        if let Some(rec) = self.rec.as_mut() {
            if let Err(e) = rec.set_info(self.info.clone()) {
                self.rec_error = Some(format!("The take's settings could not be written: {e}"));
            }
        }
    }

    /// Put the watch in a new position. Listening, the session carries on
    /// with a new stretch: the strip keeps its beats, the readings take
    /// only the beats in the new position, and nothing is read while the
    /// watch settles. As the desktop app's `set_position`.
    pub fn set_position(&mut self, name: &str) {
        // While a test runs it leads the watch through its positions.
        if self.test.as_ref().is_some_and(positions::Test::running) {
            return;
        }
        // A take opened from Takes keeps the positions it was heard in, as
        // the desktop app keeps a take's: they are its history. One picked
        // as it was first read, before any sound, was made its first
        // stretch's position (DECISIONS 179).
        if self.whole {
            return;
        }
        if let Some(pos) = Position::parse(name) {
            self.move_to(pos);
        }
    }

    fn move_to(&mut self, pos: Position) {
        if pos == self.position {
            return;
        }
        // A take heard and stopped keeps the positions it was heard in: a
        // position picked now is the next take's, which the app keeps. It
        // was written over the first stretch of the take just heard
        // (DECISIONS 52).
        if self.state != State::Listening && self.live.duration_s() > 0.0 {
            return;
        }
        self.position = pos;
        self.info.position = pos.common().to_string();
        // Noted in the take at its second of sound, as the desktop app
        // notes every position picked while it records. One picked before
        // any sound is, by core's rule for reading a take's notes, the
        // position it starts in (`recorder::saved_ranges`).
        if let Some(rec) = self.rec.as_mut() {
            if let Err(e) = rec.note(&format!("{MOVED_TO}{}", pos.code())) {
                self.rec_error = Some(format!("The move could not be noted in the take: {e}"));
            }
        }
        self.note_info();
        match self.hold.as_mut() {
            // Sound held from core while the take's tones are found was
            // heard in the position it was heard in: the move is made at
            // its second, once core has that sound, where the take notes it
            // (DECISIONS 57).
            Some(hold) if self.held > 0 => hold.push(Held::Move(pos)),
            _ => self.stretch_to(pos),
        }
    }

    /// The watch moved to `pos` at the second of sound core has: a new
    /// stretch, settling first, or before any sound the position the take
    /// starts in.
    fn stretch_to(&mut self, pos: Position) {
        if self.live.duration_s() <= 0.0 {
            if let Some(first) = self.moves.first_mut() {
                first.1 = pos;
            }
            return;
        }
        self.live.new_stretch();
        let at = self.live.duration_s();
        self.moves.push((at, pos));
        if self.settle_s > 0.0 {
            self.settles.push((at, at + self.settle_s));
            self.settle_to = Some(at + self.settle_s);
        }
        self.last = None;
    }

    /// Stop listening: everything heard is read as a file once more, as
    /// the desktop app's Stop and `record --live`'s last frame do, so the
    /// figures are the saved take's. Gives back the recorder to finish,
    /// which can take a while, outside any lock.
    pub fn stop(&mut self) -> Option<Recorder> {
        if self.state == State::Stopped {
            return None;
        }
        let held = self.gaps.as_mut().map(GapWatch::finish).unwrap_or_default();
        for l in held {
            self.take(l);
        }
        // A take stopped inside its first look is read with what was
        // known by then.
        self.release();
        if let Some(memory) = self.memory.as_mut() {
            // What the take saw, with the most each tone came to hold.
            let _ = memory.remember(self.follow.seen(), tones::today());
        }
        self.state = State::Stopped;
        // Stopped while the watch settled after a move: nothing of the
        // stretch it settles in is read, as while listening (DECISIONS 80).
        self.stopped_settling = self.settle_left(self.live.duration_s()).is_some();
        self.settle_to = None;
        // A test stopped part way keeps the positions measured so far.
        let now = self.live.duration_s();
        if let Some(test) = self.test.as_mut().filter(|t| t.running()) {
            test.stop(now);
        }
        self.live.settle();
        // The test's positions read once more, now on the take as a file
        // reads: the figures a saved take gives when it is opened again.
        self.finish_test();
        self.follow_numbering();
        self.anchor_from_first_beats();
        if self.stopped_settling {
            // No closing reading: no figure on the cards, no trend point
            // and no result saved from beats still settling.
            self.last = None;
        } else if self.live.duration_s() > 0.0 {
            let r = self.live.reading(self.average_s);
            // The figure the cards stop on, as the trend's newest point.
            self.keep(r.time_s, &r);
            self.last = Some(r);
            self.note_sides();
        }
        self.passes += 1;
        self.rec.take()
    }

    /// The readings at the take's end, as core writes a reading: what the
    /// take's `session.json` keeps as its result.
    pub fn result_doc(&self) -> Option<Value> {
        let r = self.last.as_ref()?;
        let mut doc = json!(r);
        if let Some(m) = r.measured() {
            m.write_into(&mut doc);
        }
        Some(doc)
    }

    /// What became of the take's folder once its recorder finished.
    /// The take's sound could not be written, `why`: its recorder is let go
    /// and listening carries on. The take is then one left unfinished, to be
    /// mended at Stop ([`Self::left_unfinished`], DECISIONS 79). Public for a
    /// test to lose the recording as a full or failing store does.
    #[doc(hidden)]
    pub fn lose_recording(&mut self, why: &str) {
        self.rec_error = Some(why.to_string());
        if self.rec.take().is_some() {
            self.rec_lost = true;
        }
    }

    /// The take's folder, where its recorder was let go before Stop because
    /// its sound could not be written: it is to be mended as a take left
    /// unfinished is, before it is kept (DECISIONS 79). Given once.
    pub fn left_unfinished(&mut self) -> Option<PathBuf> {
        std::mem::take(&mut self.rec_lost).then(|| self.take_dir.clone()).flatten()
    }

    pub fn finished(&mut self, saved: Result<PathBuf, String>) {
        match saved {
            Ok(dir) => self.take_dir = Some(dir),
            Err(e) => self.rec_error = Some(e),
        }
        self.passes += 1;
    }

    /// The Positions Test's results could not be written beside the take,
    /// `why`: said on the status line, as the take's record's error. The
    /// take stays kept (DECISIONS 180).
    pub fn results_not_kept(&mut self, why: String) {
        self.rec_error = Some(why);
        self.passes += 1;
    }

    /// What every reading card says in its figure's place while there is
    /// no figure to show: no regular beat, Finding the Beat, Listening, or
    /// a wait. The desktop app's `cards_state`, in core's words.
    fn unheard(&self, r: Option<&LiveReading>, running: bool, settling: Option<f64>) -> Option<(String, String)> {
        if let Some(left_s) = settling {
            return Some(words(Wait::Settling { left_s }));
        }
        let Some(r) = r else {
            return Some(words(if running { Wait::NoBeats } else { Wait::NotListening }));
        };
        let none = r.no_beat();
        let heard = r.watch_heard || r.bph.is_none() || none;
        if !heard {
            return Some(if r.finding_beat {
                (
                    measure::FINDING_TITLE.to_string(),
                    measure::finding_text(self.average_s),
                )
            } else {
                (measure::NO_WATCH_TITLE.to_string(), no_watch_hover(r))
            });
        }
        if let (Some(since), false) = (r.listening, none && !running) {
            return Some(if running {
                (
                    measure::LISTENING_TITLE.to_string(),
                    measure::listening_text(since),
                )
            } else {
                // The sound over, under 10 s heard is a fact, not a wait.
                words(Wait::ShortHeard { since })
            });
        }
        none.then(|| words(if running { Wait::NoBeats } else { Wait::NoBeatsHeard }))
    }

    fn cards(&self, r: Option<&LiveReading>, running: bool, settling: Option<f64>) -> Value {
        let lift = self.resolved.lift_deg();
        let unheard = self.unheard(r, running, settling);
        // A reading with no watch in it gives no figures and no chips.
        let shown = r.filter(|_| unheard.is_none());
        let caveats: &[Caveat] = shown.map_or(&[], |r| r.caveats.as_slice());
        let beats = shown.map_or(0, |r| r.beats_used);
        let short_span = caveats.iter().any(|c| matches!(c, Caveat::ShortSpan { .. }));
        let more_beats = || words(Wait::MoreBeats);
        let own = |scope: Scope, empty: bool| -> Vec<Value> {
            let own: Vec<Caveat> = caveats
                .iter()
                .filter(|c| c.reading_scope() == Some(scope) || (empty && empties(c) == Some(scope)))
                .copied()
                .collect();
            facts(&own, lift, beats)
        };
        let screen = |s: String| figure_text::true_minus(&s);

        // Rate.
        let rate = shown.and_then(|r| r.rate_s_per_day);
        let rate_se = shown.and_then(|r| r.rate_error_s_per_day);
        let rate_figure = rate.map(|v| screen(figure_text::figure(v, rate_se, base::RATE, true)));
        let rate_pm = rate.and(rate_se).and_then(|se| figure_text::pm_text(se, base::RATE));
        let rate_wait = unheard
            .clone()
            .or_else(|| (shown.is_some() && short_span && rate.is_none()).then(more_beats));
        // On the input's clock, in core's words; or corrected, saying for
        // which microphone the correction was typed, so a wrong one can be
        // seen (DECISIONS 73).
        let clock = caveats
            .iter()
            .find(|c| matches!(c, Caveat::ClockUnknown))
            .and_then(|c| Some(json!({ "short": c.short(lift, beats)?, "long": c.long(Some(lift))? })))
            .or_else(|| {
                self.clock_ppm.map(|ppm| json!({ "short": "input clock corrected", "long": self.correction_words(ppm) }))
            });
        // The beat rate heard, under the figure, where a rate is set and the
        // reading has one (#2223): core's whole line, its short form and its
        // hover, as the desktop app's `heard_texts`. On Auto the beat rate
        // card already gives the rate found.
        let heard = shown.and_then(|r| {
            let set = r.bph_set?;
            let m = r.measured()?;
            Some(json!({
                "line": screen(figure_text::heard_line_text(&m, set)),
                "short": figure_text::heard_line_short(&m),
                "hover": figure_text::heard_hover_text(&m, set),
            }))
        });

        // Amplitude.
        let amp = shown.and_then(|r| r.amplitude_deg);
        let amp_se = shown.and_then(|r| r.amplitude_error_deg);
        let deg = |v: f64| format!("{}°", figure_text::figure(v, amp_se, base::AMPLITUDE, false));
        let amp_pm = amp
            .and(amp_se)
            .and_then(|se| figure_text::pm_text(se, base::AMPLITUDE))
            .map(|t| format!("{t}°"));
        let out_of_range = caveats
            .iter()
            .find(|c| matches!(c, Caveat::AmplitudeOutOfRange(_)))
            .filter(|_| amp.is_none())
            .map(|c| {
                let w = Wait::OutOfRange;
                (w.title(), c.long(Some(lift)).unwrap_or_else(|| w.text()))
            });
        let amp_said = caveats
            .iter()
            .any(|c| empties(c) == Some(Scope::Amplitude) || matches!(c, Caveat::AmplitudeOutOfRange(_)));
        let amp_wait = unheard.clone().or(out_of_range).or_else(|| {
            (shown.is_some() && short_span && amp.is_none() && !amp_said).then(more_beats)
        });

        // Beat error: its size, from the unlock where that was found, and
        // its ± only then (core's `beat_error_size`).
        let unlock = shown.and_then(|r| r.beat_error_unlock_ms);
        let drop = shown.and_then(|r| r.beat_error_ms);
        let be = reading::beat_error_size(unlock, drop);
        let be_se = shown
            .and_then(|r| r.beat_error_unlock_error_ms)
            .filter(|_| unlock.is_some());
        let be_figure = be.map(|v| figure_text::figure(v, be_se, base::BEAT_ERROR, false));
        let be_pm = be.and(be_se).and_then(|se| figure_text::pm_text(se, base::BEAT_ERROR));
        let source = shown.and_then(|r| r.beat_error_source);
        let sides = measure::beat_error_wait(rate, drop, unlock, !running).map(words);
        // What the figure is timed from, with the other timing beside it:
        // the drop's is the gap between the strip's two rows of dots, so
        // it is given wherever the figure is the unlock's. The words are
        // the desktop app's on its own Beat Error figure
        // (`beat_error_card`); the angle's are core's.
        let be_drop = unlock
            .and(drop)
            .map(|d| figure_text::fixed_text(d.abs(), base::BEAT_ERROR));
        let be_from = be.map(|_| {
            let mut from = match (unlock, &be_drop) {
                (Some(_), Some(d)) => format!(
                    "{} From the drop, a second opinion: {d} ms.",
                    "From the unlock, the usual reading, as tg shows it: quote this one."
                ),
                (None, _) => "From the drop: the unlock couldn't be timed.".to_string(),
                _ => "From the unlock, the usual reading, as tg shows it.".to_string(),
            };
            if let Some(note) = unlock.and_then(|_| measure::unlock_span_note(self.average_s)) {
                from += &format!(" {note}");
            }
            from
        });
        let be_about: Vec<String> = shown
            .and_then(|r| be_angle_words(r, lift))
            .into_iter()
            .chain(be_from)
            .collect();
        let be_wait = unheard
            .clone()
            .or_else(|| (shown.is_some() && short_span && be.is_none()).then(more_beats))
            .or(sides.filter(|_| be.is_none()));

        // Beat rate: the rate set, or on Auto the one found or heard.
        let auto = r.and_then(|r| tg::set_rate::AutoRate::of(&r.caveats, r.watch_heard, r.bph));
        let set = self.resolved.live.analysis.bph;

        json!({
            "unheard": unheard.as_ref().map(pair),
            "rate": {
                "figure": rate_figure,
                "pm": rate_pm,
                "unit": "s/d",
                "wait": rate_wait.as_ref().map(pair),
                "chips": own(Scope::Rate, rate.is_none()),
                "clock": clock,
                "heard": heard,
            },
            "amplitude": {
                "figure": amp.map(deg),
                "pm": amp_pm,
                "tick": shown.and_then(|r| r.amplitude_even_deg).map(deg),
                "tock": shown.and_then(|r| r.amplitude_odd_deg).map(deg),
                "wait": amp_wait.as_ref().map(pair),
                "chips": own(Scope::Amplitude, amp.is_none()),
            },
            "beat_error": {
                "figure": be_figure,
                "pm": be_pm,
                "unit": "ms",
                "source": source,
                "source_label": be.map(|_| reading::beat_error_source_label(source)),
                "drop_figure": be_drop,
                "about": be_about,
                "greyed": be.is_some() && BeatErrorSource::greyed(source),
                "wait": be_wait.as_ref().map(pair),
                "chips": own(Scope::BeatError, be.is_none()),
            },
            "beat_rate": {
                "set": set,
                "from": self.resolved.live.analysis.bph_from,
                "auto_figure": auto.map(|a| a.figure()),
                "auto_text": auto.map(|a| a.text()),
                "set_aside": self.resolved.rate_set_aside,
            },
            "lift": {
                "deg": lift,
                "known": self.resolved.live.analysis.lift_known,
                "words": measure::lift_words(lift, self.resolved.live.analysis.lift_known),
                "default_why": self.resolved.lift_default_why,
            },
        })
    }

    /// The caveats that bear on more than one card, or on the take: said
    /// once, in the status line, as the desktop app's `take_limits`.
    fn limits(&self, r: Option<&LiveReading>) -> Vec<Value> {
        let Some(r) = r else {
            return Vec::new();
        };
        let lift = self.resolved.lift_deg();
        let heard = r.watch_heard || r.bph.is_none();
        let amplitude_empty = r.amplitude_deg.is_none();
        let take: Vec<Caveat> = r
            .caveats
            .iter()
            // With no watch heard, the beat rate heard where it is not the
            // one set stays: it names the rate to pick.
            .filter(|c| heard || matches!(c, Caveat::SetRateDisagrees { .. }))
            .filter(|c| c.reading_scope().is_none())
            .filter(|c| !(amplitude_empty && empties(c) == Some(Scope::Amplitude)))
            .copied()
            .collect();
        facts(&take, lift, if heard { r.beats_used } else { 0 })
    }

    /// The tones the take is read without, for the status line: their
    /// frequencies and the words for them, none where there are none.
    /// `finding` while the take's first sound is held for them to be
    /// found in. And the tones that have come up since, which it is not
    /// read without: core's notches are fixed for the take.
    fn tones_doc(&self) -> Value {
        let hz: Vec<f64> = self.notches.iter().map(|n| n.hz).collect();
        // Why each is one: typed, found in this take, or known of its input.
        let why = |why: tones::Why| -> Vec<f64> {
            self.notches.iter().filter(|n| n.why == why).map(|n| n.hz).collect()
        };
        let came: Vec<f64> = self.came_up.iter().map(|c| c.0).collect();
        let came_text = (!came.is_empty()).then(|| {
            let near = tones::list_text(&came);
            // Whether the input's next take is read without them all.
            match (came.len(), self.came_up.iter().all(|c| c.2)) {
                (1, true) => format!("A steady tone came up near {near}: Listen again to take it out"),
                (1, false) => format!("A steady tone came up near {near} and is not taken out"),
                (_, true) => format!("Steady tones came up near {near}: Listen again to take them out"),
                (_, false) => format!("Steady tones came up near {near} and are not taken out"),
            }
        });
        json!({
            "finding": self.hold.is_some(),
            "notched_hz": hz,
            "text": (!hz.is_empty()).then(|| format!("Notched out {}", tones::list_text(&hz))),
            "typed_hz": why(tones::Why::Typed),
            "found_hz": why(tones::Why::Found),
            "known_hz": why(tones::Why::Known),
            "came_up": self.came_up.iter().map(|(hz, at_s, _)| json!({
                "hz": hz, "at_s": at_s, "text": tones::hz_text(*hz),
            })).collect::<Vec<_>>(),
            "came_up_text": came_text,
        })
    }

    /// Whether the input keeps cutting out, for the status line: its
    /// sound has stopped and come back [`CUTS_TIMES`] times or more in
    /// the take's last [`CUTS_OVER_S`] seconds. Said while the take
    /// listens, and no longer once the sound has held that long. Each
    /// break is still said by itself among the notices.
    fn cutting_out(&self) -> Value {
        if self.state != State::Listening {
            return Value::Null;
        }
        let from = self.live.duration_s() - CUTS_OVER_S;
        let times = self.cuts.iter().filter(|&&at| at > from).count();
        if times < CUTS_TIMES {
            return Value::Null;
        }
        let over = format!("{times} times in the last {CUTS_OVER_S:.0} s");
        let text = if self.plugs_in {
            format!("The microphone keeps cutting out, {over}: unplug it and plug it in again")
        } else {
            format!("The sound keeps cutting out, {over}")
        };
        json!({ "times": times, "over_s": CUTS_OVER_S, "text": text })
    }

    /// The notches the take is read with, Hz: what core was given.
    pub fn notch_hz(&self) -> Vec<f64> {
        self.resolved.live.analysis.envelope.notch_hz.clone()
    }

    /// Everything the screen draws, as one document, each dot of the
    /// strip at its beat.
    pub fn snapshot(&self, strip_s: f64) -> Value {
        self.snapshot_rows(strip_s, Rows::AtTheBeat)
    }

    /// Each of the trend's readings with how much earlier one side's
    /// unlock comes than the other's ([`unlock_ahead`]), oldest first: the
    /// last minute's at each second, and the trend's own before that.
    fn unlock_aheads(&self) -> Vec<(f64, f64)> {
        let recent_from = self.spark.front().map_or(f64::INFINITY, |p| p.t);
        self.trend
            .iter()
            .chain(&self.trend_newest)
            .filter(|p| p.t < recent_from)
            .chain(self.spark.iter())
            .filter_map(|p| Some((p.t, p.unlock_ahead?)))
            .collect()
    }

    /// Everything the screen draws, as one document, with the strip's
    /// rows set as `rows` says.
    pub fn snapshot_rows(&self, strip_s: f64, rows: Rows) -> Value {
        self.snapshot_for(strip_s, rows, Wants::ALL)
    }

    /// What the screen draws now, as one document: the strip's rows set as
    /// `rows` says, and of the parts drawn only by a pane or a switch, those
    /// `wants` names.
    pub fn snapshot_for(&self, strip_s: f64, rows: Rows, wants: Wants) -> Value {
        let t = self.live.duration_s();
        // A test's step and a settle's countdown go by the second heard,
        // the sound held for the take's first look counted, as the test's
        // buttons do: by core's, 0 until that sound is let go, they stood
        // still (DECISIONS 168).
        let now = self.duration_s();
        let running = self.state == State::Listening;
        let settling = if running { self.settle_left(now) } else { None };
        let r = self.last.as_ref();
        let period = self.live.bph().map(|b| 3600.0 / f64::from(b));

        // Each good beat's lead on the anchor, ms (positive: early), as
        // core's strips draw it; Tick is side 0. Core's `Beat::is_good`
        // picks the beats, as the desktop strip does.
        let beats = self.live.beats();
        let span = if strip_s.is_finite() && strip_s > 0.0 {
            strip_s
        } else {
            tg::live::DEFAULT_STRIP_S
        };
        let from = beats.partition_point(|b| b.time < t - span);
        let ahead = match rows {
            Rows::AtTheBeat => Vec::new(),
            Rows::AtTheUnlock => {
                steady_aheads(&self.unlock_aheads(), t - span, ROWS_OVER_S)
            }
        };
        let strip: Vec<[f64; 3]> = match (self.anchor, period) {
            (Some(anchor), Some(p)) => beats[from..]
                .iter()
                .filter(|b| b.is_good())
                .map(|b| {
                    let side = b.index.rem_euclid(2);
                    // Core times a beat at its drop, so the rows already
                    // stand the drop's beat error apart. Half of what the
                    // unlock's is more, each way, makes it the unlock's:
                    // the earlier side's row early, the other's as far late.
                    let half = self.tick_ahead * ahead_at(&ahead, b.time) / 2.0;
                    let shift = if side == 0 { half } else { -half };
                    [
                        (b.time * 1e4).round() / 1e4,
                        ((anchor.lead_ms(b, p) + shift) * 1e3).round() / 1e3,
                        side as f64,
                    ]
                })
                .collect(),
            _ => Vec::new(),
        };

        // The sparklines' minute: the last of the readings kept one a second.
        let newest = self.spark.back().map_or(f64::NEG_INFINITY, |p| p.t);
        let minute: Vec<&TrendPoint> = self.spark.iter().filter(|p| p.t >= newest - SPARK_S).collect();
        let spark = |f: fn(&TrendPoint) -> Option<f64>| -> Vec<Option<f64>> {
            minute.iter().map(|p| f(p)).collect()
        };

        // The reading as core writes it, with the beat rate heard beside
        // its rate, as `record --live` gives it.
        let reading_doc = r.filter(|_| wants.reading).map(|r| {
            let mut doc = json!(r);
            if let Some(m) = r.measured() {
                m.write_into(&mut doc);
            }
            doc
        });
        // What the strip can show: its span, and on a paper kept still the
        // page before, faded. Breaks, moves and settles before it are not
        // sent, but for the position the strip begins in (DECISIONS 48).
        let shown_from = t - 2.0 * span;
        let breaks: Vec<f64> = self.live.breaks().iter().copied().filter(|&b| b >= shown_from).collect();
        let first_move = self.moves.iter().rposition(|(at, _)| *at <= shown_from).unwrap_or(0);
        let settles: Vec<(f64, f64)> = self.settles.iter().copied().filter(|s| s.1 >= shown_from).collect();

        // A take read again has its earlier read on show, stopped, as a
        // take first read whole has none.
        let read_again = self.reading.is_some() && self.state == State::Stopped;
        let shown_s = match self.reading {
            Some(read) if !read_again => read,
            _ => t + self.held_s(),
        };
        let mut doc = json!({
            "schema": "tablet-timegrapher.snapshot/1",
            "state": if running { "listening" } else { "stopped" },
            "ended": self.ended,
            "error": self.error,
            // With the sound held while the take's tones are found; an
            // opened take's sound read so far while it is first read whole.
            // Read whole again, the take on show is the one read before:
            // the strip, the charts and its length go by it.
            "recorded_s": shown_s,
            // An opened take being read whole, or read whole again.
            "being_read": self.reading.is_some(),
            "recorded_text": tg::take_length::length_text(shown_s),
            // How far the read has got while a take is read whole, for
            // the Listen card: of a read again too.
            "read_text": self.reading.map(tg::take_length::length_text),
            "sample_rate": self.live.sample_rate(),
            "average_s": self.average_s,
            "settle_s": self.settle_s,
            "settling_left_s": settling,
            "clock_ppm": self.clock_ppm,
            "beats_heard": beats.len(),
            "passes": self.passes,
            "position": position_doc(self.position),
            "test": self.test.as_ref().map(|test| test.summary(now, self.test_bph().is_some())),
            "calibre": self.resolved.calibre.as_ref().map(|c| c.name.clone()),
            // What the take is read with, as it was given: its calibre's
            // name, and the beat rate and lift set for it, none where they
            // are its calibre's, found or core's default. The bench shows
            // an opened take by these, not by Settings (DECISIONS 85).
            "given": {
                "calibre": self.calibre_name,
                "bph": self.given_bph,
                "lift_deg": self.given_lift,
            },
            "watch": self.info.watch,
            "reading": reading_doc,
            "cards": self.cards(r, running, settling),
            "status": {
                "limits": self.limits(r),
                "signal": r.and_then(|r| r.snr).map(|s| tg::diagnose::signal_text(f64::from(s))),
                "notices": self.notices.iter().map(|(at, text)| json!({ "at_s": at, "text": text })).collect::<Vec<_>>(),
                "take_dir": self.take_dir.as_ref().map(|d| d.to_string_lossy().into_owned()),
                "saving": self.rec.is_some(),
                "record_error": self.rec_error,
                "tones": self.tones_doc(),
                "cutting_out": self.cutting_out(),
                // Why the take stopped by itself: no beat heard for the
                // minutes Stop With No Beat is set to (#1934).
                "no_beat_stop": self.no_beat_stop,
            },
            "strip": {
                "span_s": span,
                "period_s": period,
                "generation": self.strip_generation,
                "rows": match rows {
                    Rows::AtTheBeat => "beat",
                    Rows::AtTheUnlock => "unlock",
                },
                "beats": strip,
                "breaks": breaks,
                "moves": self.moves[first_move.min(self.moves.len())..].iter().map(|(at, p)| json!({
                    "at_s": at, "code": p.common(), "label": p.label_in(self.names),
                })).collect::<Vec<_>>(),
                "settles": settles,
                "overlays": self.overlays(t.max(span) - span, t.max(span), &wants.overlays),
            },
        });
        if wants.trend {
            // The trend changes once a second at most, and the Charts ask
            // twice a second: one the asker holds already is left out, and
            // said to be. It was nearly all of each snapshot (DECISIONS 48
            // and 177).
            doc["trend_rev"] = json!(self.trend_revision);
            if wants.trend_held == self.trend_revision {
                doc["trend_unchanged"] = json!(true);
            }
        }
        if wants.trend && wants.trend_held != self.trend_revision {
            let points: Vec<&TrendPoint> = self.trend.iter().chain(&self.trend_newest).collect();
            // An empty row in each gap, where the Charts' lines break.
            let rows = trend_rows(&points);
            let col = |f: fn(&TrendPoint) -> Option<f64>| -> Vec<Option<f64>> {
                rows.iter().map(|(_, p)| p.and_then(f)).collect()
            };
            doc["trend"] = json!({
                "t_s": rows.iter().map(|r| r.0).collect::<Vec<_>>(),
                "rate": col(|p| p.rate),
                "amplitude": col(|p| p.amplitude),
                "tick": col(|p| p.tick),
                "tock": col(|p| p.tock),
                "beat_error": col(|p| p.beat_error),
                "beat_error_source": rows.iter().map(|(_, p)| p.and_then(|p| p.source)).collect::<Vec<_>>(),
                // The empty rows, by their place: the readings are the
                // rest, which the Charts' heading counts.
                "gaps": rows.iter().enumerate().filter(|(_, r)| r.1.is_none()).map(|(i, _)| i).collect::<Vec<_>>(),
                // Read before the latest change to what it rests on, and
                // being read again.
                "behind": self.trend_behind(),
            });
        }
        if wants.spark {
            doc["spark"] = json!({
                "span_s": SPARK_S,
                "t_s": minute.iter().map(|p| p.t).collect::<Vec<_>>(),
                "rate": spark(|p| p.rate),
                "amplitude": spark(|p| p.amplitude),
                "beat_error": spark(|p| p.beat_error),
            });
        }
        doc
    }

    /// The readings drawn over the strip from `from_s` to `to_s`, each on
    /// its own scale: the trend's readings, at each whole second over the
    /// last minute and as the trend keeps them before that. As the
    /// desktop app's `strip_overlays_drawn`.
    fn overlays(&self, from_s: f64, to_s: f64, wanted: &[bool; 4]) -> Vec<Value> {
        if !wanted.iter().any(|&w| w) {
            return Vec::new();
        }
        let recent_from = self.spark.front().map_or(f64::INFINITY, |p| p.t);
        let points: Vec<&TrendPoint> = self
            .trend
            .iter()
            .chain(&self.trend_newest)
            .filter(|p| p.t < recent_from)
            .chain(self.spark.iter())
            .filter(|p| p.t >= from_s - 4.0 && p.t <= to_s)
            .collect();
        let read = |f: fn(&TrendPoint) -> Option<f64>| -> Vec<[f64; 2]> {
            points.iter().filter_map(|p| f(p).map(|v| [p.t, v])).collect()
        };
        // A beat error's line breaks where its source changes: each
        // source's readings, with none where the other was read.
        let from = |source: BeatErrorSource| -> Vec<[f64; 2]> {
            let all: Vec<[f64; 2]> = points
                .iter()
                .map(|p| {
                    let v = p.beat_error.filter(|_| p.source == Some(source));
                    [p.t, v.unwrap_or(f64::NAN)]
                })
                .collect();
            if all.iter().any(|p| p[1].is_finite()) {
                all
            } else {
                Vec::new()
            }
        };
        let series = [
            read(|p| p.rate),
            read(|p| p.amplitude),
            from(BeatErrorSource::Unlock),
            from(BeatErrorSource::Drop),
        ];
        crate::overlay::KINDS
            .iter()
            .zip(&series)
            .zip(&self.overlay_scales)
            .zip(wanted)
            .filter(|(_, &on)| on)
            .filter_map(|(((kind, points), held), _)| {
                crate::overlay::doc(kind, points, from_s, to_s, held)
            })
            .collect()
    }

    /// The reading over the `measure_s` seconds before `end_s`, with the
    /// cards' words for it: one position of a Positions Test.
    pub fn reading_over(&self, end_s: f64, measure_s: f64) -> Value {
        let r = self.live.reading_at(end_s, measure_s);
        let mut doc = json!(r);
        if let Some(m) = r.measured() {
            m.write_into(&mut doc);
        }
        json!({
            "end_s": end_s,
            "measure_s": measure_s,
            "reading": doc,
            "cards": self.cards(Some(&r), false, None),
            "limits": self.limits(Some(&r)),
        })
    }
}

impl Session {
    /// The clock a reading of the take so far is put on: the correction
    /// known for this input, as the cards' rates are.
    fn reading_clock(&self, duration_s: f64) -> Option<tg::clock::ClockFit> {
        self.clock_ppm
            .and_then(|ppm| reading::fixed_clock(ppm, duration_s))
    }

    /// The beat rate the test reads its positions at: the rate set, else
    /// the one its first position was read at, so a rate heard later
    /// never reads again a position measured before; before any is read,
    /// the rate heard now. The desktop app's rule.
    fn test_bph(&self) -> Option<u32> {
        self.live
            .config()
            .analysis
            .bph
            .or_else(|| {
                let first = self.test.as_ref()?.readings_so_far().first()?;
                Some(first.bph)
            })
            .or_else(|| self.live.bph())
    }

    /// The take's beats as the test reads them.
    fn test_log(&self) -> Option<tg::stream::BeatLog> {
        positions::log_of_at(&self.live, self.test_bph())
    }

    /// Move the Positions Test on with the sound: read each position as
    /// it is measured, and end the test once the last is read. As the
    /// desktop app's `guided_tick`.
    fn test_tick(&mut self, now: f64) {
        let Some(test) = self.test.as_mut() else {
            return;
        };
        if !test.running() {
            return;
        }
        let phase = test.tick(now);
        let settled = self.live.settled_s();
        let switch = self.live.template_switch_s();
        if test.needs_reading() || test.read_after(switch) {
            if let Some(log) = self.test_log() {
                let clock = self.reading_clock(log.duration_s);
                let set = self.live.config().analysis.bph;
                let lift = self.resolved.lift_deg();
                let calibre = self.info.calibre.clone();
                if let Some(test) = self.test.as_mut() {
                    test.bph_set = set;
                    test.lift_deg = Some(lift);
                    test.calibre = calibre;
                    test.read_on(&log, clock.as_ref(), settled, switch);
                }
            }
        }
        // The figures so far of the position being measured, each second.
        match phase {
            TestPhase::Measuring(done) if done >= reading::POSITION_MIN_S => {
                if now >= self.test_live_next {
                    let started = std::time::Instant::now();
                    self.test_live = self.test_live_now(now);
                    self.test_live_next = now.floor() + live_read_every(started.elapsed());
                }
            }
            _ => {
                self.test_live = None;
                self.test_live_next = 0.0;
            }
        }
        // With no beat to read the positions by (on Auto, nothing locked),
        // the sixth is done once its stretch is heard: the test ends as at
        // Stop, keeping what was read. It waited to read them for ever
        // (DECISIONS 81).
        let unreadable = self.test_bph().is_none();
        let Some(test) = self.test.as_mut() else {
            return;
        };
        let last_heard = test.stretches().len() == test.order().len()
            && test.stretches().last().is_some_and(|s| s.2 <= settled);
        // The sixth position measured and read: the test ends by itself.
        let done = phase == TestPhase::Turn
            && test.next_position().is_none()
            && (!test.needs_reading() || (unreadable && last_heard));
        if done {
            test.advance(now);
            test.whole = true;
            self.finish_test();
            // Listening stops as at Stop: the app sees the test ended.
            self.ended = true;
        }
    }

    /// The position being measured, as far as it has got, read as a
    /// take's own table reads a position (core's `positions_table`).
    fn test_live_now(&self, now: f64) -> Option<[Option<f64>; 3]> {
        let test = self.test.as_ref()?;
        let &(from, to) = test.measured(now).get(test.stretches().len())?;
        let p = test.position();
        let log = self.test_log()?;
        let clock = self.reading_clock(log.duration_s);
        let cuts = breaks::with_jumps(Vec::new(), &log.jumps);
        let mut table = reading::positions_table(
            &log,
            clock.as_ref(),
            &cuts,
            &[],
            &[(p, from, to)],
            reading::POSITION_MIN_S,
        );
        table.judge_lock(self.live.config().analysis.bph, &log);
        let m = table
            .rows
            .iter()
            .find(|r| r.position == p)?
            .measurement
            .as_ref()?;
        match (m.rate_s_per_day, m.amplitude_deg, m.beat_error()) {
            (None, None, None) => None,
            (rate, amp, be) => Some([rate, amp, be]),
        }
    }

    /// Read the test's positions together and end it: once as the last is
    /// measured, and again at Stop on the take as a file reads.
    fn finish_test(&mut self) {
        if self.test.is_none() {
            return;
        }
        let log = self.test_log();
        let clock = log.as_ref().and_then(|l| self.reading_clock(l.duration_s));
        let set = self.live.config().analysis.bph;
        let lift = self.resolved.lift_deg();
        let calibre = self.info.calibre.clone();
        let Some(test) = self.test.as_mut() else {
            return;
        };
        match log {
            Some(log) => {
                test.bph_set = set;
                test.lift_deg = Some(lift);
                test.calibre = calibre;
                test.finish(&log, clock.as_ref());
            }
            // No beat to read the stretches by: the test ends all the
            // same, keeping the positions already read.
            None if test.running() => test.end_unread(),
            None => {}
        }
        self.test_live = None;
    }

    /// A button of the test's step panel: "next", "redo", "pause" or
    /// "resume". As the desktop app's `apply_guided_action`.
    pub fn test_action(&mut self, action: &str) {
        if self.state != State::Listening {
            return;
        }
        // The second heard, with the sound held from core while the take's
        // first look listens: core's is 0 until then, and a Restart pressed
        // there settled from 0, which did nothing. Its settle, 5 s at the
        // least, ends after core has the sound, and starts core's stretch
        // again there (DECISIONS 168).
        let now = self.duration_s();
        let Some(test) = self.test.as_mut().filter(|t| t.running()) else {
            return;
        };
        let phase = test.tick(now);
        match action {
            // Noted in the take like a position picked by hand, so its
            // session.json follows the test.
            // After the last position there is no next: the test ends by
            // itself once that one is read.
            "next" if phase == TestPhase::Turn && test.next_position().is_some() => {
                if let Some(p) = test.advance(now) {
                    self.move_to(p);
                }
            }
            "redo" => {
                test.redo(now);
                self.settle_again(now);
            }
            // Only where the panel offers it, as the position settles or is
            // measured: a Pause tapped as the window ended came after it,
            // the app's taps queued, and threw away the position just
            // measured (DECISIONS 169).
            "pause" if matches!(phase, TestPhase::Settling(_) | TestPhase::Measuring(_)) => test.pause(now),
            "resume" if phase == TestPhase::Paused => {
                test.resume(now);
                self.settle_again(now);
            }
            _ => {}
        }
        self.passes += 1;
    }

    /// The watch is settled again from `now` in the position it is in: a
    /// measurement started again. The cards read nothing until it ends.
    fn settle_again(&mut self, now: f64) {
        self.live.new_stretch();
        self.last = None;
        if self.settle_s > 0.0 {
            self.settles.push((now, now + self.settle_s));
            self.settle_to = Some(now + self.settle_s);
        }
    }

    /// The take's positions as readings, for a report: the test's, else
    /// the take's own, with the order of the table they are of.
    fn position_readings(&mut self) -> (Value, Vec<reading::Reading>, Vec<Position>) {
        let now = self.live.duration_s();
        if let Some(test) = &self.test {
            return (
                // The step panel at the second heard, as the snapshot has
                // it (DECISIONS 168).
                test.doc(self.duration_s(), self.test_live),
                test.readings_so_far().to_vec(),
                test.order().to_vec(),
            );
        }
        // A take opened again that a test was kept with: the test's own
        // results, as kept; no report is made of them here (DECISIONS 76).
        if let Some(kept) = &self.kept_test {
            return (positions::kept_doc(kept), Vec::new(), Vec::new());
        }
        // A take with one position marked has no table of positions.
        if self.moves.len() < 2 {
            return (positions::empty_doc(), Vec::new(), Vec::new());
        }
        let of = self.take_table_of(now);
        if let Some((was, doc, readings)) = &self.take_table {
            if *was == of {
                return (doc.clone(), readings.clone(), positions::CARD_ORDER.to_vec());
            }
        }
        let Some(log) = self.test_log() else {
            return (positions::empty_doc(), Vec::new(), Vec::new());
        };
        let clock = self.reading_clock(log.duration_s);
        let stretches =
            positions::settled_stretches(&self.moves, &self.settles, now, self.settle_s);
        let (doc, readings) = positions::take_doc(
            &log,
            clock.as_ref(),
            self.live.config().analysis.bph,
            &stretches,
            self.settle_s,
        );
        // Built here, under the lock, it is the newest of all.
        self.take_table_jobs += 1;
        self.take_table_seq = self.take_table_jobs;
        self.take_table = Some((of, doc.clone(), readings.clone()));
        (doc, readings, positions::CARD_ORDER.to_vec())
    }

    /// The Positions Test pane's document, as [`Session::positions_doc`]
    /// gives it, or, where the take's own table is to be built again, what
    /// it is read of, copied: to be built off the session's lock
    /// ([`TakeTableJob::run`]) and handed back ([`Session::put_take_table`]).
    /// While the take grows it is built again no more often than
    /// [`TAKE_TABLE_EVERY`] times what it took last, and in the meantime the
    /// table last built is given.
    pub fn positions_job(&mut self) -> PositionsJob {
        if self.test.is_some() || self.kept_test.is_some() || self.moves.len() < 2 {
            return PositionsJob::Ready(self.positions_doc());
        }
        let now = self.live.duration_s();
        let of = self.take_table_of(now);
        if let Some((was, _, _)) = &self.take_table {
            // Only the take's length has moved on: the table stands until it is due again.
            let only_longer = TakeTableOf { second: of.second, ..was.clone() } == of;
            let due = self.take_table_built.is_none_or(|(at, took)| {
                at.elapsed() >= (took * TAKE_TABLE_EVERY).max(std::time::Duration::from_secs(1))
            });
            if *was == of || (only_longer && !due) {
                return PositionsJob::Ready(self.take_table_doc());
            }
        }
        match self.take_table_job(of, now) {
            Some(job) => PositionsJob::Build(job),
            None => PositionsJob::Ready(self.positions_doc()),
        }
    }

    /// For a report (Copy, Share): the take's table to build off the lock,
    /// read to now, where it is not already; none during a Positions Test,
    /// with fewer than two positions, or with the table as it stands.
    pub fn report_job(&mut self) -> Option<TakeTableJob> {
        if self.test.is_some() || self.kept_test.is_some() || self.moves.len() < 2 {
            return None;
        }
        let now = self.live.duration_s();
        let of = self.take_table_of(now);
        if self.take_table.as_ref().is_some_and(|(was, _, _)| *was == of) {
            return None;
        }
        self.take_table_job(of, now)
    }

    /// For a report whose table was built off the lock while the take
    /// changed (a move, a setting, Stop): the table to build again, where it
    /// is no longer of the take, its length aside; none where only the
    /// take's length has moved on (DECISIONS 89).
    pub fn report_job_again(&mut self) -> Option<TakeTableJob> {
        if self.test.is_some() || self.kept_test.is_some() || self.moves.len() < 2 {
            return None;
        }
        let now = self.live.duration_s();
        let of = self.take_table_of(now);
        let stands = self
            .take_table
            .as_ref()
            .is_some_and(|(was, _, _)| TakeTableOf { second: of.second, ..was.clone() } == of);
        if stands {
            return None;
        }
        self.take_table_job(of, now)
    }

    /// How many tables of the take's own positions have been built or
    /// begun: for a test to see that a report builds none under the lock.
    #[doc(hidden)]
    pub fn take_tables_begun(&self) -> u64 {
        self.take_table_jobs
    }

    /// What the take's table read as `of` is read of, copied.
    fn take_table_job(&mut self, of: TakeTableOf, now: f64) -> Option<TakeTableJob> {
        let log = self.test_log()?;
        let clock = self.reading_clock(log.duration_s);
        self.take_table_jobs += 1;
        Some(TakeTableJob {
            seq: self.take_table_jobs,
            of,
            clock,
            bph: self.live.config().analysis.bph,
            stretches: positions::settled_stretches(&self.moves, &self.settles, now, self.settle_s),
            settle_s: self.settle_s,
            log,
        })
    }

    /// Keep the take's table built off the lock from `job`, which took
    /// `took`, and give the pane's document with it.
    pub fn put_take_table(
        &mut self,
        job: TakeTableJob,
        built: (Value, Vec<reading::Reading>),
        took: std::time::Duration,
    ) -> Value {
        // Two builds can run at once (the pane's and a report's): a table from
        // a job made earlier never replaces one from a job made later.
        if job.seq > self.take_table_seq {
            self.take_table_seq = job.seq;
            self.take_table = Some((job.of, built.0, built.1));
            self.take_table_built = Some((std::time::Instant::now(), took));
        }
        self.take_table_doc()
    }

    /// The pane's document from the take's table as last built.
    fn take_table_doc(&self) -> Value {
        let (mut doc, readings) = self
            .take_table
            .as_ref()
            .map(|(_, d, r)| (d.clone(), r.clone()))
            .unwrap_or_else(|| (positions::empty_doc(), Vec::new()));
        self.positions_extras(&mut doc, &readings);
        named(doc, self.names)
    }

    /// What a take's positions table read now is read of.
    fn take_table_of(&self, now: f64) -> TakeTableOf {
        TakeTableOf {
            second: now.floor() as i64,
            stopped: self.state == State::Stopped,
            moves: self.moves.len(),
            beats: if self.state == State::Stopped { self.live.beats().len() } else { 0 },
            settle_s: self.settle_s.to_bits(),
            bph: self.live.config().analysis.bph,
            lift_deg: self.resolved.lift_deg().to_bits(),
            clock_ppm: self.clock_ppm.map(f64::to_bits),
            rev: self.trend_rev.load(Ordering::Acquire),
        }
    }

    /// The Positions Test pane: the test on the bench with its step panel
    /// and table, else the table of the take's own positions.
    pub fn positions_doc(&mut self) -> Value {
        let (mut doc, readings, _) = self.position_readings();
        self.positions_extras(&mut doc, &readings);
        named(doc, self.names)
    }

    /// What the pane shows beside a table: whether there is a report to
    /// give, and the times a test settles and measures for.
    fn positions_extras(&self, doc: &mut Value, readings: &[reading::Reading]) {
        doc["can_report"] = json!(!readings.is_empty());
        doc["settle_s"] = json!(self.settle_s);
        doc["settle_text"] = json!(figure_text::duration_text(self.settle_s));
        doc["measure_s"] = json!(self.test.as_ref().map(|t| t.measure_s));
        doc["measure_text"] = json!(self
            .test
            .as_ref()
            .map(|t| figure_text::duration_text(t.measure_s)));
    }

    /// The readings a report is written from: the take's table as last
    /// built where only the take's length has moved on since, as the app
    /// builds it just before off the lock ([`Session::report_job`]),
    /// so a report never builds it under the lock (DECISIONS 50).
    fn report_readings(&mut self) -> (Vec<reading::Reading>, Vec<Position>) {
        if self.test.is_none() && self.kept_test.is_none() && self.moves.len() >= 2 {
            // The take's table as last built, off the lock: never built here,
            // under it. Built here where the take had changed since (a move,
            // a setting, Stop), a take of hours held the listening, the
            // screen and Stop up for seconds (DECISIONS 89).
            let readings = self.take_table.as_ref().map(|(_, _, r)| r.clone()).unwrap_or_default();
            return (readings, positions::CARD_ORDER.to_vec());
        }
        let (_, readings, order) = self.position_readings();
        (readings, order)
    }

    /// A take opened again: the Positions Test kept with it, if one was,
    /// which its pane shows (DECISIONS 76).
    pub fn show_kept_test(&mut self, kept: Option<positions::Kept>) {
        self.kept_test = kept;
    }

    /// The watch and how it was read, for a report's head and a test's
    /// kept results.
    /// A test's are what its readings were read at, which a change of
    /// setting since may not have read again (a beat rate that restarted
    /// core's beats); a take's own table is read again for any (DECISIONS 61
    /// and 75).
    fn about(&self, read_at: Option<u32>) -> positions::About {
        // A test's start, and in its 24 hour half the full-wind test's with
        // the hours since, whichever settings the rest is from. Its text's
        // Date is the start in this device's time, as the desktop's is for
        // a take whose name it can't read: a take's folder here is named by
        // core's UTC stamp, which no Date is read from (DECISIONS 173).
        let began_utc = self.test.as_ref().map(positions::Test::began_utc);
        let date = began_utc.as_deref().and_then(tg::library::date_time_text);
        let full_wind = self.test.as_ref().and_then(|t| t.full.as_ref()).map(|(k, h)| (k.began_utc.clone(), *h));
        match self.test.as_ref().filter(|t| t.lift_deg.is_some()) {
            Some(test) => positions::About {
                watch: self.info.watch.clone(),
                calibre: test.calibre.clone(),
                bph: test.bph_set.or(read_at),
                lift_deg: test.lift_deg.unwrap_or_else(|| self.resolved.lift_deg()),
                settle_s: Some(test.settle_s),
                measure_s: Some(test.measure_s),
                names: self.names,
                began_utc,
                full_wind,
                date,
            },
            None => positions::About {
                watch: self.info.watch.clone(),
                calibre: self.info.calibre.clone(),
                bph: self.live.config().analysis.bph.or(read_at),
                lift_deg: self.resolved.lift_deg(),
                settle_s: Some(self.settle_s),
                measure_s: self.test.as_ref().map(|t| t.measure_s),
                names: self.names,
                began_utc,
                full_wind,
                date,
            },
        }
    }

    /// The table as text, written by core: "text", "tsv" or "csv". In the
    /// 24 hour half, with the full-wind test it is set against.
    pub fn positions_report(&mut self, format: &str) -> String {
        let (readings, order) = self.report_readings();
        if readings.is_empty() {
            return String::new();
        }
        let about = self.about(readings.first().map(|r| r.bph));
        let earlier = self.test.as_ref().and_then(|t| Some((t.earlier()?, t.lifts())));
        let earlier = earlier
            .as_ref()
            .map(|((figures, hours), lifts)| (figures.as_slice(), *hours, *lifts));
        positions::report(&readings, &order, &about, earlier, format)
    }

    /// The finished test's results as the file kept beside its take
    /// holds them (the desktop app's `positions-test.json`): a full-wind
    /// test's, for a test 24 hours after to be set against. None with no
    /// test, or one that measured nothing.
    pub fn kept_test_json(&self) -> Option<String> {
        let test = self.test.as_ref()?;
        let read_at = test.readings_so_far().first().map(|r| r.bph);
        Some(test.kept(&self.about(read_at))?.to_json())
    }
}

/// How long before a beat's trace the sound is taken from, for the
/// high-pass to settle on, seconds: as the desktop's Scope takes it.
const SCOPE_LEAD_S: f64 = 0.010;
/// The Scope's high-pass corner, Hz: hum and rumble go, the tick stays.
const SCOPE_HIGHPASS_HZ: f64 = 1000.0;
/// Most points a Scope trace is handed over at: more samples than that
/// come as the lowest and highest of each run of samples.
const SCOPE_POINTS: usize = 1200;
/// A Scope row's loudest sample, in the units its traces come in.
const SCOPE_UNITS: f64 = 1000.0;
/// Most points a profile's curve is handed over at: more than a tablet's
/// plot has pixels to draw them with.
const PROFILE_POINTS: usize = 480;

/// The lowest level the profile draws on its decibel scale, as the
/// desktop app's.
const PROFILE_FLOOR_DB: f64 = -50.0;

impl Session {
    /// The Tick Tock Profile: each side's typical sound over the latest
    /// settled beats, with the unlock, drop and peak the engine read on
    /// it, where its three sounds rise, and its facts in core's words.
    /// Core's `tick_profiles`, thinned to what a screen can draw.
    ///
    /// The levels come scaled for drawing as the desktop app's pane
    /// scales them: as they are, or with `decibels` in dB below the
    /// loudest point of either side, so a quiet sound such as the unlock
    /// shows as clearly as the drop. Both sides share one scale, so their
    /// loudness compares.
    pub fn profiles(&self, decibels: bool) -> Value {
        let [tick, tock] = self.live.tick_profiles();
        let top = [tick, tock]
            .into_iter()
            .flatten()
            .flat_map(|p| p.p90.iter().copied())
            .fold(0.0_f32, f32::max);
        let level = |x: f32| -> f64 {
            if decibels {
                (20.0 * (f64::from(x.max(1e-12)) / f64::from(top.max(1e-12))).log10())
                    .max(PROFILE_FLOOR_DB)
            } else {
                f64::from(x)
            }
        };
        let levels = |v: &[f32], stride: usize| -> Vec<f64> {
            v.iter().step_by(stride.max(1)).map(|&x| level(x)).collect()
        };
        let (y_lo, y_hi) = if decibels {
            (PROFILE_FLOOR_DB, 3.0)
        } else {
            (0.0, (f64::from(top) * 1.08).max(1e-6))
        };
        // The level's marks, at core's round steps.
        let step = if decibels {
            10.0
        } else {
            tg::chart_scale::step_for(y_hi - y_lo)
        };
        let first = (y_lo / step).ceil() as i64;
        let last = (y_hi / step + 1e-9).floor() as i64;
        let marks: Vec<Value> = (first..=last)
            .map(|k| k as f64 * step)
            .filter(|v| decibels || *v > 0.0)
            .map(|v| {
                let text = if decibels {
                    figure_text::true_minus(&format!("{:.0} dB", v + 0.0))
                } else {
                    // As many decimals as the step needs, so close marks
                    // never read alike.
                    let places = (-step.log10() - 1e-9).ceil().clamp(0.0, 6.0) as usize;
                    format!("{:.*}", places, v + 0.0)
                };
                json!({ "v": v, "text": text })
            })
            .collect();
        let side = |p: &Option<tg::profile::TickProfile>| -> Value {
            let Some(p) = p else {
                return Value::Null;
            };
            let stride = p.median.len().div_ceil(PROFILE_POINTS).max(1);
            let named = |marks: [(&str, Option<f64>); 3]| -> Vec<Value> {
                marks
                    .into_iter()
                    .filter_map(|(name, ms)| Some(json!({ "name": name, "ms": ms? })))
                    .collect()
            };
            json!({
                "beats": p.beats,
                "t0_ms": p.t0_ms,
                "step_ms": p.step_ms * stride as f64,
                "median": levels(&p.median, stride),
                "p10": levels(&p.p10, stride),
                "p90": levels(&p.p90, stride),
                "floor": level(p.floor),
                "unlock_ms": p.unlock_ms,
                "drop_ms": p.drop_ms,
                "peak_ms": p.peak_ms,
                // The edges amplitude and beat error are read from.
                "edges": named([("Unlock", p.unlock_ms), ("Drop", p.drop_ms), ("Peak", p.peak_ms)]),
                // Where the three sounds rise, halfway up their own rise.
                "sounds": named([
                    ("Unlock Sound", p.sound1_ms),
                    ("Impulse Sound", p.sound2_ms),
                    ("Drop Sound", p.sound3_ms),
                ]),
                "facts": tg::profile::facts(p),
            })
        };
        // On one clock, each side sits half the beat error from where a
        // watch in beat would drop, so the drops stand a beat error apart.
        let drop_beat_error = self
            .last
            .as_ref()
            .and_then(|r| r.beat_error_ms)
            .filter(|be| be.is_finite());
        let shared = drop_beat_error.map_or([0.0, 0.0], |be| [be / 2.0, -be / 2.0]);
        json!({
            "fact_names": tg::profile::FACT_NAMES,
            "scale": if decibels { "decibels" } else { "linear" },
            "y_lo": y_lo,
            "y_hi": y_hi,
            "marks": marks,
            "shared_clock_ms": shared,
            "tick": side(tick),
            "tock": side(tock),
        })
    }

    /// The Scope: the sound of the latest beats as it came in, high-passed
    /// by core's filter. `span` is how much of each beat is drawn (one of
    /// [`ScopeSpan`]'s names); `ring` is how many of the latest beats are
    /// drawn over each other. The Tick's beats and the Tock's each have a
    /// row, oldest first, but for the longest span, whose one row runs
    /// from a tick through the beats after it. As the desktop's Scope
    /// picks, windows and filters them.
    ///
    /// Each row's traces come scaled to the row's own loudest sample, in
    /// whole units of [`SCOPE_UNITS`], as the desktop draws each row to
    /// its own top. A span with more samples than a screen has points
    /// comes as the lowest and highest of each run of samples, so no peak
    /// is lost.
    pub fn scope(&self, span: &str, ring: usize) -> Value {
        let span = ScopeSpan::named(span);
        let fs = f64::from(self.live.sample_rate());
        let end = self.live.duration_s();
        let beats = self.live.beats();
        // One Beat follows the watch's beat rate, 28,800 bph until known.
        let beat_s = 3600.0 / f64::from(self.live.bph().unwrap_or(28_800).max(1));
        let (before_s, after_s) = span.window(beat_s);
        let lead = (SCOPE_LEAD_S * fs).round() as usize;
        let samples = ((before_s + after_s) * fs).round().max(1.0) as usize;
        let run = if samples > SCOPE_POINTS {
            samples.div_ceil(SCOPE_POINTS / 2)
        } else {
            1
        };
        let row = |even: bool| -> Value {
            let mut picked: Vec<&tg::beats::Beat> = beats
                .iter()
                .rev()
                .filter(|b| b.time + after_s <= end)
                .filter(|b| (b.index.rem_euclid(2) == 0) == even)
                .take(ring.max(1))
                .collect();
            picked.reverse();
            let traces: Vec<Vec<f32>> = picked
                .into_iter()
                .filter_map(|b| {
                    let from = b.time - before_s - SCOPE_LEAD_S;
                    let sound = self.sound(from, before_s + SCOPE_LEAD_S + after_s)?;
                    let mut x = sound.to_vec();
                    tg::filter::highpass4(&mut x, fs, SCOPE_HIGHPASS_HZ);
                    (x.len() > lead).then(|| x.split_off(lead))
                })
                .collect();
            let top = traces
                .iter()
                .flatten()
                .fold(0.0_f32, |m, v| m.max(v.abs()))
                .max(1e-9);
            let unit = |v: f32| (f64::from(v / top) * SCOPE_UNITS).round() as i32;
            let drawn: Vec<Vec<i32>> = traces
                .iter()
                .map(|t| {
                    if run == 1 {
                        t.iter().map(|&v| unit(v)).collect()
                    } else {
                        t.chunks(run)
                            .flat_map(|c| {
                                let lo = c.iter().copied().fold(f32::INFINITY, f32::min);
                                let hi = c.iter().copied().fold(f32::NEG_INFINITY, f32::max);
                                [unit(lo), unit(hi)]
                            })
                            .collect()
                    }
                })
                .collect();
            json!(drawn)
        };
        let split = span.split();
        json!({
            "span": span.name(),
            "t0_ms": -before_s * 1000.0,
            "span_ms": (before_s + after_s) * 1000.0,
            // The time between a trace's points; with `pairs`, between its
            // pairs of lowest and highest.
            "step_ms": run as f64 * 1000.0 / fs,
            "pairs": run > 1,
            "units": SCOPE_UNITS,
            "grid_ms": span.grid_ms(beat_s),
            // Short enough for the profile's Unlock and Drop to be marked.
            "marks": span.marks(),
            "split": split,
            "tick": row(true),
            "tock": if split { row(false) } else { json!([]) },
        })
    }
}

/// How much of each beat the Scope draws: the desktop app's spans.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ScopeSpan {
    Ms5,
    Ms10,
    Ms20,
    Ms50,
    /// One beat period at the watch's beat rate.
    Beat,
    Ms200,
    Ms400,
}

impl ScopeSpan {
    /// Every span, in the order the pane offers them.
    pub const ALL: [ScopeSpan; 7] = [
        ScopeSpan::Ms5,
        ScopeSpan::Ms10,
        ScopeSpan::Ms20,
        ScopeSpan::Ms50,
        ScopeSpan::Ms200,
        ScopeSpan::Ms400,
        ScopeSpan::Beat,
    ];

    /// The span as a setting names it. An unknown name is the 20 ms span
    /// the pane starts with.
    pub fn named(name: &str) -> ScopeSpan {
        ScopeSpan::ALL
            .into_iter()
            .find(|s| s.name() == name)
            .unwrap_or(ScopeSpan::Ms20)
    }

    pub fn name(self) -> &'static str {
        match self {
            ScopeSpan::Ms5 => "5",
            ScopeSpan::Ms10 => "10",
            ScopeSpan::Ms20 => "20",
            ScopeSpan::Ms50 => "50",
            ScopeSpan::Beat => "beat",
            ScopeSpan::Ms200 => "200",
            ScopeSpan::Ms400 => "400",
        }
    }

    /// What its switch reads, and what it shows.
    pub fn words(self) -> (&'static str, &'static str) {
        match self {
            ScopeSpan::Ms5 => ("5", "The drop up close, 3.5 ms before it to 1.5 ms after, ticks above tocks"),
            ScopeSpan::Ms10 => ("10", "The drop and the sound just before it, ticks above tocks"),
            ScopeSpan::Ms20 => ("20", "One sound in detail, from the unlock to the drop, ticks above tocks"),
            ScopeSpan::Ms50 => ("50", "One sound and what rings on after it, ticks above tocks"),
            ScopeSpan::Ms200 => ("200", "The whole beat and the quiet after it, ticks above tocks"),
            ScopeSpan::Ms400 => ("400", "A tick, the tock after it and the next tick, in one row"),
            ScopeSpan::Beat => (
                "One Beat",
                "From just before one beat to just before the next, at the watch's beat rate, ticks above tocks",
            ),
        }
    }

    /// The window around a beat's reference point (the drop), seconds:
    /// before it and after it. `beat_s` is the time between beats, which
    /// only One Beat uses.
    pub fn window(self, beat_s: f64) -> (f64, f64) {
        match self {
            ScopeSpan::Ms5 => (0.0035, 0.0015),
            ScopeSpan::Ms10 => (0.008, 0.002),
            // The unlock comes up to about 12 ms before the drop.
            ScopeSpan::Ms20 => (0.014, 0.006),
            ScopeSpan::Ms50 => (0.015, 0.035),
            ScopeSpan::Beat => (0.015, beat_s.max(0.05) - 0.015),
            ScopeSpan::Ms200 => (0.020, 0.180),
            ScopeSpan::Ms400 => (0.020, 0.380),
        }
    }

    /// The grid's step, ms: about ten lines across.
    pub fn grid_ms(self, beat_s: f64) -> f64 {
        let (a, b) = self.window(beat_s);
        match (a + b) * 1000.0 {
            s if s <= 6.0 => 0.5,
            s if s <= 12.0 => 1.0,
            s if s <= 25.0 => 2.0,
            s if s <= 60.0 => 5.0,
            s if s <= 250.0 => 20.0,
            _ => 50.0,
        }
    }

    /// Short enough for the profile's Unlock and Drop marks to read.
    pub fn marks(self) -> bool {
        matches!(self, ScopeSpan::Ms5 | ScopeSpan::Ms10 | ScopeSpan::Ms20 | ScopeSpan::Ms50)
    }

    /// Ticks and tocks each in a row of their own, or one row that runs
    /// from a tick through the beats after it.
    pub fn split(self) -> bool {
        self != ScopeSpan::Ms400
    }
}

/// What the Scope's switches offer, as the desktop app's.
pub fn scope_choices() -> Value {
    json!({
        "spans": ScopeSpan::ALL.iter().map(|s| json!({
            "name": s.name(), "label": s.words().0, "hint": s.words().1,
        })).collect::<Vec<_>>(),
        "span": ScopeSpan::Ms20.name(),
        "rings": [1, 4, 8, 16],
        "ring": 8,
    })
}

/// The sentence under a no-watch reading's title: core's reason, then why
/// that reason means no watch.
fn no_watch_hover(r: &LiveReading) -> String {
    let said = measure::no_watch_said(&r.caveats, r.jitter_us, r.bph_set);
    match measure::no_watch_reason_in(&r.caveats)
        .unwrap_or_default()
        .why_text()
    {
        Some(why) => format!("{said}.\n\n{why}"),
        None => format!("{said}."),
    }
}

/// A position as every screen names it, in core's words.
pub fn position_doc(p: Position) -> Value {
    json!({
        "code": p.common(),
        "witschi": p.code(),
        "name": p.name(),
        "label": p.display_label(),
        "description": p.description(),
        "vertical": p.is_vertical(),
        // How the watch is seen in this position, for its drawing: core's
        // pose, so no surface works out a face or a crown's side itself.
        "pose": tg::pose::pose(p),
        // How each of core's four namings shows it (#1994), by its flag:
        // "CU", "Crown Up", "Crown Up (CU, 3H)" in Crown; "3H", "3 Up",
        // "3 Up (3H)" in Hour Up.
        "named": PositionNames::ALL.iter().map(|&n| (n.flag().to_string(), json!({
            "short": p.short_in(n),
            "words": p.words_in(n),
            "label": p.label_in(n),
        }))).collect::<serde_json::Map<_, _>>(),
    })
}

/// `doc` with each position's label in `names` (#1994): core's
/// `PositionNames::rename` on every text in it, as core renames the lines
/// under a table, for the Positions Test pane's rows, notes, facts, lines
/// and comparison, all written with Crown's labels. Codes, which match
/// positions, are not labels and are left as they are. The pane's doc is
/// named so wherever the session gives it out.
fn named(mut doc: Value, names: PositionNames) -> Value {
    fn walk(v: &mut Value, names: PositionNames) {
        match v {
            Value::String(s) => {
                let renamed = names.rename(s);
                if renamed != *s {
                    *s = renamed;
                }
            }
            Value::Array(a) => a.iter_mut().for_each(|x| walk(x, names)),
            Value::Object(o) => o.iter_mut().for_each(|(_, x)| walk(x, names)),
            _ => {}
        }
    }
    if names != PositionNames::Crown {
        walk(&mut doc, names);
    }
    doc
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The watch that asked for it: its drops even to 0.015 ms, its Tick's
    /// unlock 1.01 ms ahead of its Tock's. Moved, the rows stand the
    /// unlock's beat error apart, the Tick's the earlier.
    #[test]
    fn the_rows_are_moved_to_stand_the_unlocks_beat_error_apart() {
        let (unlock, drop) = (Some(-1.0086), Some(0.0147));
        let ahead = unlock_ahead(unlock, drop).expect("both were timed");
        let tick = tick_ahead(unlock, drop).expect("they differ");
        assert_eq!(tick, 1.0, "the Tick's unlock is the earlier");
        // As core's beats set the rows: the Tick's lead less the Tock's is
        // the drop's beat error with its sign turned, late being less lead.
        let (tick_row, tock_row) = (-0.0147 / 2.0, 0.0147 / 2.0);
        let half = tick * ahead / 2.0;
        let apart = (tick_row + half) - (tock_row - half);
        assert!((apart - 1.0086).abs() < 1e-12, "{apart} ms apart");
        // The sides named the other way round, every sign turns and the
        // size stays: the same rows, the Tock's now the earlier.
        let (unlock, drop) = (Some(1.0086), Some(-0.0147));
        assert_eq!(unlock_ahead(unlock, drop), Some(ahead));
        assert_eq!(tick_ahead(unlock, drop), Some(-1.0));
        // With no unlock timed the figure is the drop's, and so are the rows.
        assert_eq!(unlock_ahead(None, Some(0.0147)), Some(0.0));
        assert_eq!(unlock_ahead(Some(-1.0), None), None);
        assert_eq!(tick_ahead(None, Some(0.0147)), None);
    }

    /// Each beat is moved by the reading nearest it; before the first
    /// reading and after the last, by that one.
    #[test]
    fn a_beat_is_moved_by_the_reading_nearest_it() {
        let readings = [(10.0, 0.1), (11.0, 0.2), (20.0, 0.5)];
        assert_eq!(ahead_at(&readings, 0.0), 0.1);
        assert_eq!(ahead_at(&readings, 10.4), 0.1);
        assert_eq!(ahead_at(&readings, 10.6), 0.2);
        assert_eq!(ahead_at(&readings, 15.5), 0.2);
        assert_eq!(ahead_at(&readings, 16.0), 0.5);
        assert_eq!(ahead_at(&readings, 99.0), 0.5);
        assert_eq!(ahead_at(&[], 5.0), 0.0);
    }

    /// A watch whose unlocks stand 1.1 ms apart, read each second on a
    /// faint signal: one reading in four finds an unlock somewhere else,
    /// for twenty seconds on end at one point. The rows stay where the
    /// watch has them.
    #[test]
    fn readings_that_miss_the_unlock_do_not_move_the_rows() {
        let wrong = [16.71, 9.12, 0.31, 5.81, 11.01, 0.18, 2.18, 0.35];
        let readings: Vec<(f64, f64)> = (1..=300)
            .map(|s| {
                let lost = s % 4 == 0 || (160..180).contains(&s);
                let ahead = if lost {
                    wrong[s % wrong.len()]
                } else {
                    1.1 + 0.02 * ((s % 5) as f64 - 2.0)
                };
                (s as f64, ahead)
            })
            .collect();
        let steady = steady_aheads(&readings, 0.0, ROWS_OVER_S);
        assert_eq!(steady.len(), readings.len(), "one for each reading");
        for (t, ahead) in &steady {
            if *t >= 8.0 {
                assert!((ahead - 1.1).abs() < 0.05, "{ahead} ms at {t} s");
            }
        }
        // Only the readings a strip's beats can be nearest to are worked out.
        let strip = steady_aheads(&readings, 270.0, ROWS_OVER_S);
        assert_eq!(strip.first().map(|r| r.0), Some(269.0));
        assert_eq!(strip.last(), steady.last());
        // The first readings of a take are all there is to go by.
        assert_eq!(
            steady_aheads(&[(1.0, 0.4)], 0.0, ROWS_OVER_S),
            vec![(1.0, 0.4)]
        );
        assert_eq!(
            steady_aheads(&[(1.0, 0.4), (2.0, 0.6)], 0.0, ROWS_OVER_S)[1],
            (2.0, 0.5)
        );
        assert!(steady_aheads(&[], 0.0, ROWS_OVER_S).is_empty());
        // Readings older than the time it is taken over are let go.
        let moved: Vec<(f64, f64)> = (1..=600)
            .map(|s| (s as f64, if s <= 300 { 0.2 } else { 0.9 }))
            .collect();
        assert_eq!(
            steady_aheads(&moved, 590.0, ROWS_OVER_S).last(),
            Some(&(600.0, 0.9))
        );
    }

    /// A read of the trend made stale by a newer change reads nothing of
    /// its last minutes, as it reads nothing more of the whole take: it
    /// read them all, for none to be put (DECISIONS 147).
    #[test]
    fn a_stale_read_of_the_trend_reads_nothing_of_its_last_minutes() {
        let cfg = Config {
            average_s: 2.0,
            ..Config::default()
        };
        let mut s = Session::new(&cfg, false).expect("a session starts");
        let round = crate::sources::demo_loop(&crate::sources::Demo::default(), cfg.sample_rate, 60.0);
        for block in round.chunks((cfg.sample_rate / 50) as usize) {
            s.feed(Event::Audio(tg::capture::Block {
                samples: block.to_vec(),
                at: std::time::SystemTime::now(),
            }));
        }
        s.set_average(10.0);
        let job = s.trend_job().expect("the trend is behind");
        assert!(!job.recent().0.is_empty(), "read while it stands");
        s.set_average(20.0);
        assert!(job.stale());
        assert!(job.recent().0.is_empty(), "a stale read reads nothing");
    }

    /// A beat rate set back to the one before, within the ten minutes core
    /// holds the reading from before a change of rate, puts that reading's
    /// beats back: not those the readings since were read from, which may
    /// have said the other side's unlock is the earlier. Which side's is
    /// the earlier is for these beats' own readings to say, as when core
    /// begins its beats again, and a stopped take's one closing reading
    /// could not turn it round (DECISIONS 118 and 149).
    #[test]
    fn beats_put_back_say_afresh_which_sides_unlock_is_the_earlier() {
        let synth = tg::synth::SynthConfig {
            duration_s: 40.0,
            bph: 28_800,
            beat_error_ms: 0.4,
            even_unlock_lead_s: 0.001,
            ..Default::default()
        };
        let audio = tg::synth::generate(&synth, |_| 270.0, |_| 0.0);
        let cfg = Config {
            sample_rate: audio.sample_rate,
            ..Config::default()
        };
        let mut s = Session::new(&cfg, false).expect("a session starts");
        for block in audio.samples.chunks((audio.sample_rate / 10) as usize) {
            s.feed(Event::Audio(tg::capture::Block {
                samples: block.to_vec(),
                at: std::time::SystemTime::now(),
            }));
        }
        let _ = s.stop();
        let closing = |s: &Session| {
            let r = s.last.as_ref().expect("a closing reading");
            tick_ahead(r.beat_error_unlock_ms, r.beat_error_ms).expect("it says which")
        };
        let says = closing(&s);
        assert_eq!(s.tick_ahead, says, "as the take stopped on Auto");
        let heard = s.live.beats().len();
        s.set_bph(Some(21_600));
        assert!(s.live.beats().is_empty(), "core began its beats again at 21,600");
        // What readings at 21,600 might have said since: the other side.
        s.sides = -says * 100.0;
        s.tick_ahead = -says;
        s.set_bph(None);
        assert_eq!(s.live.beats().len(), heard, "the beats held from before, put back");
        assert_eq!(s.tick_ahead, closing(&s), "back on Auto, as its own readings say");
    }

    /// A stretch of the take with no reading is a gap in the Charts' lines:
    /// the trend is sent with an empty row inside it, where the Charts lift
    /// the pen, as the desktop app breaks its lines there. Points 16 s apart,
    /// as a take past 80 minutes keeps them, either side of ten minutes with
    /// none: the trend went straight from one side to the other, and the
    /// Charts drew a line across (DECISIONS 176).
    #[test]
    fn a_gap_in_the_trend_is_sent_as_an_empty_row() {
        let mut s = Session::new(&Config::default(), false).expect("a session starts");
        let point = |t: f64| TrendPoint {
            t,
            rate: Some(4.0),
            amplitude: Some(280.0),
            tick: Some(281.0),
            tock: Some(279.0),
            beat_error: Some(0.4),
            source: Some(BeatErrorSource::Unlock),
            unlock_ahead: Some(0.0),
        };
        let (before, after) = (1600.0, 2216.0);
        s.trend = (1..=100)
            .map(|k| point(16.0 * f64::from(k)))
            .chain((0..50).map(|k| point(after + 16.0 * f64::from(k))))
            .collect();
        let snap = s.snapshot(30.0);
        let trend = &snap["trend"];
        let t: Vec<f64> = trend["t_s"].as_array().expect("its times").iter().filter_map(Value::as_f64).collect();
        let inside: Vec<usize> = (0..t.len()).filter(|&i| t[i] > before && t[i] < after).collect();
        assert_eq!(inside.len(), 1, "one row in the gap: {:?}", inside.iter().map(|&i| t[i]).collect::<Vec<_>>());
        let gap = inside[0];
        for key in ["rate", "amplitude", "tick", "tock", "beat_error", "beat_error_source"] {
            assert!(trend[key][gap].is_null(), "{key} in the gap: {}", trend[key][gap]);
            assert_eq!(trend[key].as_array().map(Vec::len), Some(t.len()), "{key}");
        }
        // Every point is still there with its reading, and the empty row is
        // the only one: the steps either side of the gap are no gaps.
        let empty = (0..t.len()).filter(|&i| trend["rate"][i].is_null()).count();
        assert_eq!((t.len(), empty), (151, 1));
        assert!(t.windows(2).all(|w| w[0] < w[1]), "the times run on");
        // It is named as the empty row, so the readings can be counted alone.
        assert_eq!(trend["gaps"], serde_json::json!([gap]));
    }

    /// A position measured at length is read again less often than once a
    /// second: each reading copies the take's beats and reads the position
    /// so far under the lock the listening needs, and on the tablet a
    /// position of half an hour or more took longer to read than the second
    /// it was read in, so the listening fell behind (DECISIONS 92).
    #[test]
    fn a_costly_reading_of_the_position_measured_is_taken_less_often() {
        use std::time::Duration;
        assert_eq!(live_read_every(Duration::from_millis(5)), 1.0);
        assert_eq!(live_read_every(Duration::from_millis(100)), 1.0);
        assert_eq!(live_read_every(Duration::from_millis(250)), 3.0);
        assert_eq!(live_read_every(Duration::from_millis(2_600)), 26.0);
    }
}
