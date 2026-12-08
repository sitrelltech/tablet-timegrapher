// SPDX-License-Identifier: GPL-3.0-or-later

//! Steady tones a microphone carries in: found in the sound, and
//! remembered for the input they came in on.
//!
//! Core takes steady tones out of the sound with its notches
//! (`EnvelopeConfig::notch_hz`, the CLI's `--notch`) at the frequencies it
//! is given. Which frequencies is for whoever starts the take to say: core
//! does not look for them. This module looks, so that nobody has to type
//! them. It picks frequencies and nothing else: the notches are core's,
//! and so is every reading made of the sound they leave. A take read with
//! the tones found here reads as the same take with the same tones typed
//! (the session's tests hold it to that).
//!
//! What is looked for is what a tablet with a USB microphone was found to
//! carry in (DECISIONS.md, 36 and 37). Lines at whole multiples of 1 kHz,
//! which a USB microphone hears of its own bus (core's `usbclock` reads
//! the sound card's clock from the same lines). And humps of noise a few
//! hundred hertz wide, which come and go over minutes. Both stand at one
//! level all through the quiet between a watch's beats, where the watch's
//! own sound dies away after each beat: that is how they are told from it.
//!
//! Core fixes its notches as a take starts, so a take is read with what
//! was known then: the tones typed, those found in its first sound
//! ([`LOOK_S`], which core's first reading waits longer than), and those
//! the input was found to carry in earlier takes ([`Memory`]). A tone that
//! first comes up later is seen ([`Follow`]) and remembered, and is taken
//! out from the next take on.

use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};

use realfft::{RealFftPlanner, RealToComplex};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

/// The sharpness of core's notch (`dsp::envelope`: `Biquad::notch(fs, f0,
/// 30.0)`, run forward and back).
const NOTCH_Q: f64 = 30.0;
/// The stretches of sound a look is made of.
const PARTS: usize = 3;
/// How long each is, seconds: several beats of the slowest watch.
const PART_S: f64 = 0.8;
/// The sound a look takes, seconds. Core's first reading of a take waits
/// for 3 s of it (`live::PASS_SOUND_SHARE` of its 4 s window), so a take's
/// first look costs its readings no time.
pub const LOOK_S: f64 = PARTS as f64 * PART_S;
/// A look begins this often while a take is heard, seconds.
const EVERY_S: f64 = 10.0;
/// The frames in a row a level is taken over: 30 to 40 ms, longer than a
/// tick's loud part.
const RUN: usize = 3;
/// The quiet in a bin is the level its runs of frames fall under this
/// share of the time: the ticks, and what rings on after them, are over it.
const LOW: f64 = 0.2;
/// The ticks' level is the mean power of this share of a part's frames,
/// its loudest.
const TICKS: f64 = 0.1;
/// A tone is taken out when its notch would take at least this share of
/// the quiet's power, over what it would take of the level around it. On
/// the takes of DECISIONS.md, 37, the tones that mattered held 4% to 60%,
/// and what was left under 3% made no reading better for going.
const MIN_SHARE: f64 = 0.03;
/// And when it stands no further than this under the ticks, dB: a tone
/// far under a watch's sound is left alone, as a clean recording's faint
/// lines are. The same takes' tones stood 20 to 33 dB under the ticks
/// when they spoiled readings, and 28 dB under on a take they did not.
const UNDER_TICKS_DB: f64 = 35.0;
/// Something ticks in a look where its loudest frames stand at least this
/// far over its quiet, dB, twice its power. With no watch on the stand they
/// stand at the quiet's own level (0.0 dB in the bridge's tests). A look
/// after the take's first takes a tone only where something ticks or core
/// hears a watch (DECISIONS.md, 55): a tone loud enough to hide a watch from
/// core can leave its ticks under this too (0.3 to 1.6 dB on a real
/// recording), so it alone does not decide.
const TICKS_OVER_QUIET_DB: f64 = 3.0;
/// The most tones found or remembered a take is read without: each notch
/// is another filter over every reading's sound, and takes a little of
/// the watch's own.
pub const MOST: usize = 6;
/// The level around a bin is the middle of the bins this far either side,
/// Hz: wider than a hump, so a hump does not raise it.
const AROUND_HZ: f64 = 1000.0;
/// A tone's frequency is given to the nearest of these, Hz: far inside a
/// notch's width.
const ROUND_HZ: f64 = 10.0;
/// A steady line shows in the bins this many either side of it, the main
/// lobe of the frames' window: no tone is picked again inside it where the
/// line's notch is narrower than a bin (DECISIONS 171).
const LOBE_BINS: f64 = 2.0;
/// A tone is seen in a take once this many looks running have found it:
/// half a minute of it, which no passing sound lasts.
const SEEN_LOOKS: usize = 3;
/// A tone not seen on its input for this many days is forgotten.
const KEEP_DAYS: i64 = 30;
/// The most tones remembered for one input.
const KEPT_MOST: usize = 12;
/// The schema of the file the tones are remembered in.
const SCHEMA: &str = "tablet-timegrapher.tones/1";
/// How a take's `session.json` notes the tones it was read without, as
/// one of core's notes: this, then the frequencies in Hz with commas
/// between them, as the CLI's `--notch` takes them.
pub const NOTE: &str = "notch ";

/// A tone found standing in the quiet between the beats.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Tone {
    pub hz: f64,
    /// The share of the quiet's power its notch takes, over what it would
    /// take of the level around it.
    pub share: f64,
}

/// Whether `a` and `b` are one tone: within half a notch's width.
pub fn same(a: f64, b: f64) -> bool {
    (a - b).abs() <= b / (2.0 * NOTCH_Q)
}

/// The length of a frame at `rate`: the first power of two that is 20 ms
/// or more, so a frame is shorter than the quiet between two beats.
fn frame_len(rate: u32) -> usize {
    let mut n = 256;
    while (n as f64) < f64::from(rate) * 0.02 {
        n *= 2;
    }
    n
}

/// Core's notch at `w0` radians a sample, as [`let_by`] needs it: the
/// cosine of `w0`, and the square of the biquad's alpha.
fn notch_at(w0: f64) -> (f64, f64) {
    let alpha = w0.sin() / (2.0 * NOTCH_Q);
    (w0.cos(), alpha * alpha)
}

/// The share of a tone's power that core's notch lets by: the fourth
/// power of the biquad's gain, as it is run forward and back. The tone
/// is at `w` radians a sample, given as its cosine and its sine squared;
/// the notch is as [`notch_at`] gives it.
fn let_by(cos_w: f64, sin2_w: f64, (cos_w0, alpha2): (f64, f64)) -> f64 {
    let d = cos_w - cos_w0;
    let through = d * d;
    let stopped = alpha2 * sin2_w;
    if through + stopped <= 0.0 {
        return 1.0;
    }
    let gain = through / (through + stopped);
    gain * gain
}

/// What a look heard: the quiet between the beats, bin by bin, and how
/// loud the beats are.
struct Look {
    rate: f64,
    /// The width of a bin, Hz.
    step: f64,
    /// The power in each bin through the quiet, a full-scale tone being 1.
    quiet: Vec<f64>,
    /// The power of the loudest frames, on the same scale.
    ticks: f64,
    /// The bins looked in: from core's high-pass corner to short of the
    /// highest frequency the sound can hold.
    first: usize,
    last: usize,
    /// Each bin's frequency as [`let_by`] takes it: its cosine, and its
    /// sine squared.
    cos: Vec<f64>,
    sin2: Vec<f64>,
}

/// The power in each bin of each frame of `x`, the frames half overlapped.
fn frames(x: &[f32], n: usize, fft: &Arc<dyn RealToComplex<f32>>) -> Vec<Vec<f32>> {
    let hop = n / 2;
    let window: Vec<f32> = (0..n)
        .map(|i| 0.5 - 0.5 * (2.0 * std::f32::consts::PI * i as f32 / n as f32).cos())
        .collect();
    // A full-scale tone reads 1 in its bin.
    let scale = {
        let half: f32 = window.iter().sum::<f32>() / 2.0;
        1.0 / (half * half)
    };
    let mut frame = fft.make_input_vec();
    let mut spectrum = fft.make_output_vec();
    let mut out = Vec::new();
    let mut at = 0;
    while at + n <= x.len() {
        for ((f, &s), &w) in frame.iter_mut().zip(&x[at..at + n]).zip(&window) {
            *f = s * w;
        }
        if fft.process(&mut frame, &mut spectrum).is_err() {
            break;
        }
        out.push(spectrum.iter().map(|c| c.norm_sqr() * scale).collect());
        at += hop;
    }
    out
}

/// One part of a look: its quiet in each bin, and its ticks' level.
fn part(x: &[f32], n: usize, first: usize, fft: &Arc<dyn RealToComplex<f32>>) -> Option<(Vec<f64>, f64)> {
    let power = frames(x, n, fft);
    if power.len() < RUN + 2 {
        return None;
    }
    let runs = power.len() - (RUN - 1);
    let low = ((LOW * runs as f64) as usize).min(runs - 1);
    let bins = power[0].len();
    let mut levels = vec![0f32; runs];
    let quiet = (0..bins)
        .map(|k| {
            for (j, level) in levels.iter_mut().enumerate() {
                *level = power[j..j + RUN].iter().map(|f| f[k]).sum::<f32>() / RUN as f32;
            }
            let (_, at, _) = levels.select_nth_unstable_by(low, f32::total_cmp);
            f64::from(*at)
        })
        .collect();
    let mut loud: Vec<f64> = power
        .iter()
        .map(|f| f[first.min(bins)..].iter().map(|&p| f64::from(p)).sum())
        .collect();
    loud.sort_by(f64::total_cmp);
    let most = ((TICKS * loud.len() as f64) as usize).max(1);
    let ticks = loud[loud.len() - most..].iter().sum::<f64>() / most as f64;
    Some((quiet, ticks))
}

/// Look at `x`, [`LOOK_S`] of sound at `rate`, above `highpass_hz`. None
/// where the sound is too short, or its rate too low to hold a tone above
/// the high-pass.
fn look(x: &[f32], rate: u32, highpass_hz: f64) -> Option<Look> {
    let n = frame_len(rate);
    let fs = f64::from(rate);
    let step = fs / n as f64;
    let first = (highpass_hz / step).ceil().max(1.0) as usize;
    let top = fs / 2.0 - 500.0;
    if top <= highpass_hz + 1000.0 {
        return None;
    }
    let last = (top / step).floor() as usize;
    let fft = RealFftPlanner::<f32>::new().plan_fft_forward(n);
    let each = x.len() / PARTS;
    let mut quiet: Vec<f64> = Vec::new();
    let mut ticks = Vec::with_capacity(PARTS);
    for p in 0..PARTS {
        let (q, t) = part(&x[p * each..(p + 1) * each], n, first, &fft)?;
        ticks.push(t);
        if quiet.is_empty() {
            quiet = q;
        } else {
            // What is not there in every part is not there: a passing
            // sound is in one of them.
            for (least, level) in quiet.iter_mut().zip(q) {
                *least = least.min(level);
            }
        }
    }
    ticks.sort_by(f64::total_cmp);
    let w = |k: usize| 2.0 * std::f64::consts::PI * k as f64 * step / fs;
    Some(Look {
        rate: fs,
        step,
        ticks: ticks[ticks.len() / 2],
        first,
        last: last.min(quiet.len().saturating_sub(1)),
        cos: (0..quiet.len()).map(|k| w(k).cos()).collect(),
        sin2: (0..quiet.len()).map(|k| w(k).sin().powi(2)).collect(),
        quiet,
    })
}

/// The level around each bin of `quiet`: the middle of the bins `half`
/// either side of it, of those from `first` to `last` alone. What is under
/// core's high-pass, which takes it out, is no part of it: a rumble there
/// lifted the level over the bins above the corner (DECISIONS 172).
fn around(quiet: &[f64], first: usize, last: usize, half: usize) -> Vec<f64> {
    let width = (2 * half).min(last - first);
    let mut near = Vec::with_capacity(width + 1);
    (0..quiet.len())
        .map(|k| {
            // Near either end, the bins nearest it there, so the ends'
            // middles are of as many bins as the rest.
            let from = k.saturating_sub(half).clamp(first, last - width);
            near.clear();
            near.extend_from_slice(&quiet[from..=from + width]);
            let (_, mid, _) = near.select_nth_unstable_by(width / 2, f64::total_cmp);
            *mid
        })
        .collect()
}

impl Look {
    /// Core's notch at `hz`, as [`let_by`] needs it.
    fn notch(&self, hz: f64) -> (f64, f64) {
        notch_at(2.0 * std::f64::consts::PI * hz / self.rate)
    }

    /// What a notch at `hz` takes of `over`, the power standing over the
    /// level around it: looked for no further than three notch widths
    /// either side, past which a notch takes next to nothing.
    fn takes(&self, over: &[f64], hz: f64) -> f64 {
        let reach = 3.0 * hz / NOTCH_Q;
        let from = (((hz - reach) / self.step).floor().max(0.0) as usize).max(self.first);
        let to = (((hz + reach) / self.step).ceil() as usize).min(self.last);
        let notch = self.notch(hz);
        (from..=to)
            .map(|k| over[k] * (1.0 - let_by(self.cos[k], self.sin2[k], notch)))
            .sum()
    }

    /// The tones to take out, the one that holds the most first.
    fn pick(&self) -> Vec<Tone> {
        let total: f64 = self.quiet[self.first..=self.last].iter().sum();
        if !(total > 0.0) {
            return Vec::new();
        }
        let level = around(&self.quiet, self.first, self.last, (AROUND_HZ / self.step).round().max(1.0) as usize);
        let enough = self.ticks * 10f64.powf(-UNDER_TICKS_DB / 10.0);
        // A notch's centre stays clear of both ends of what is looked in.
        let lowest = self.first as f64 * self.step + 200.0;
        let highest = self.last as f64 * self.step - 200.0;
        let mut left = self.quiet.clone();
        let mut out = Vec::new();
        while out.len() < MOST {
            let over: Vec<f64> = left.iter().zip(&level).map(|(l, a)| (l - a).max(0.0)).collect();
            // The bin whose notch takes the most, then the best of the
            // frequencies about it, an eighth of a bin apart.
            let best = (self.first..=self.last)
                .map(|k| k as f64 * self.step)
                .filter(|hz| (lowest..=highest).contains(hz))
                .map(|hz| (self.takes(&over, hz), hz))
                .max_by(|a, b| a.0.total_cmp(&b.0));
            let Some((_, bin)) = best else {
                break;
            };
            let Some((_, hz)) = (-4..=4)
                .map(|i| bin + f64::from(i) * self.step / 8.0)
                .filter(|hz| (lowest..=highest).contains(hz))
                .map(|hz| (self.takes(&over, hz), hz))
                .max_by(|a, b| a.0.total_cmp(&b.0))
            else {
                break;
            };
            let hz = (hz / ROUND_HZ).round() * ROUND_HZ;
            let takes = self.takes(&over, hz);
            if takes < MIN_SHARE * total || takes < enough {
                break;
            }
            out.push(Tone {
                hz,
                share: takes / total,
            });
            // Where the notch is narrower than a bin, what a line leaks into
            // the bins beside it is let by at their centres, as reckoned
            // here, though the notch takes it out at the line: a tone there
            // was picked again as another, up to a bin away. So the line's
            // main lobe counts as taken, and no later pick is made in it
            // (DECISIONS 171).
            let narrow = hz / (2.0 * NOTCH_Q) < self.step;
            let notch = self.notch(hz);
            for (k, l) in left.iter_mut().enumerate() {
                if narrow && (k as f64 * self.step - hz).abs() < LOBE_BINS * self.step {
                    *l = 0.0;
                } else {
                    *l *= let_by(self.cos[k], self.sin2[k], notch);
                }
            }
        }
        out
    }
}

/// The steady tones in `x`, [`LOOK_S`] of sound at `rate`, that core's
/// notches should take out of what is above its high-pass at
/// `highpass_hz`: the one that holds the most first, [`MOST`] at the most.
pub fn find(x: &[f32], rate: u32, highpass_hz: f64) -> Vec<Tone> {
    look(x, rate, highpass_hz).map_or_else(Vec::new, |l| l.pick())
}

/// [`find`], and whether something ticks in `x`: its loudest frames
/// [`TICKS_OVER_QUIET_DB`] or more over its quiet.
fn find_ticking(x: &[f32], rate: u32, highpass_hz: f64) -> (Vec<Tone>, bool) {
    match look(x, rate, highpass_hz) {
        Some(l) => {
            let quiet: f64 = l.quiet[l.first..=l.last].iter().sum();
            let ticks = quiet > 0.0 && l.ticks >= quiet * 10f64.powf(TICKS_OVER_QUIET_DB / 10.0);
            (l.pick(), ticks)
        }
        None => (Vec::new(), false),
    }
}

/// A tone seen in a take: found in [`SEEN_LOOKS`] looks running.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Seen {
    pub hz: f64,
    /// The largest share of the quiet it held in a look.
    pub share: f64,
    /// When the look that made it seen began, seconds into the take.
    pub at_s: f64,
}

/// The tones a take's looks find, followed from look to look.
#[derive(Debug, Default)]
pub struct Follow {
    /// The tones the last look found, each with the looks running it has
    /// been found in and the largest share it held in them.
    running: Vec<(f64, usize, f64)>,
    seen: Vec<Seen>,
}

impl Follow {
    /// Take the tones a look that began at `at_s` found. Gives the tones
    /// seen now for the first time in the take.
    pub fn take(&mut self, at_s: f64, found: &[Tone]) -> Vec<Seen> {
        let mut new = Vec::new();
        let mut running = Vec::with_capacity(found.len());
        for t in found {
            let was = self.running.iter().find(|r| same(t.hz, r.0));
            let (hz, looks, share) = match was {
                // Its frequency: the mean of where its looks found it.
                Some(&(hz, looks, share)) => (
                    (hz * looks as f64 + t.hz) / (looks + 1) as f64,
                    looks + 1,
                    share.max(t.share),
                ),
                None => (t.hz, 1, t.share),
            };
            running.push((hz, looks, share));
            match self.seen.iter_mut().find(|s| same(hz, s.hz)) {
                Some(s) => s.share = s.share.max(share),
                None if looks >= SEEN_LOOKS => {
                    let seen = Seen {
                        hz: (hz / ROUND_HZ).round() * ROUND_HZ,
                        share,
                        at_s,
                    };
                    self.seen.push(seen);
                    new.push(seen);
                }
                None => {}
            }
        }
        self.running = running;
        new
    }

    /// The tones seen in the take so far.
    pub fn seen(&self) -> &[Seen] {
        &self.seen
    }
}

/// The look-out kept over a take's sound: a look as it starts, then one
/// every [`EVERY_S`] seconds.
pub struct Watch {
    rate: u32,
    highpass_hz: f64,
    /// Samples heard so far.
    heard: u64,
    /// Where the next look begins, in samples heard.
    next: u64,
    /// The sound of the look under way.
    sound: Vec<f32>,
}

impl Watch {
    pub fn new(rate: u32, highpass_hz: f64) -> Self {
        Watch {
            rate: rate.max(1),
            highpass_hz,
            heard: 0,
            next: 0,
            sound: Vec::new(),
        }
    }

    /// Take sound in. Gives each look it ends: the second it began at,
    /// the tones it found, and whether something ticks in it.
    pub fn hear(&mut self, samples: &[f32]) -> Vec<(f64, Vec<Tone>, bool)> {
        let fs = f64::from(self.rate);
        let need = (LOOK_S * fs).round() as usize;
        let mut out = Vec::new();
        let mut rest = samples;
        while !rest.is_empty() {
            if self.heard < self.next {
                // Between looks: nothing is kept.
                let skip = ((self.next - self.heard).min(rest.len() as u64)) as usize;
                self.heard += skip as u64;
                rest = &rest[skip..];
                continue;
            }
            let take = (need - self.sound.len()).min(rest.len());
            self.sound.extend_from_slice(&rest[..take]);
            self.heard += take as u64;
            rest = &rest[take..];
            if self.sound.len() >= need {
                let (tones, ticks) = find_ticking(&self.sound, self.rate, self.highpass_hz);
                out.push((self.next as f64 / fs, tones, ticks));
                self.sound.clear();
                self.next += (EVERY_S * fs).round() as u64;
            }
        }
        out
    }

    /// Sound was lost here: the look under way has a hole in it, and
    /// starts again with the sound that comes next.
    pub fn lost(&mut self) {
        if !self.sound.is_empty() {
            self.sound.clear();
            self.next = self.heard;
        }
    }
}

/// A tone an input was found to carry, as it is remembered.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct Kept {
    pub hz: f64,
    /// The largest share of the quiet it held in the last take it was
    /// seen in.
    pub share: f64,
    /// The day it was last seen, in days since 1970.
    pub seen_day: i64,
}

/// Today, in days since 1970.
pub fn today() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| (d.as_secs() / 86_400) as i64)
}

/// The file the tones are remembered in, read: an empty one where there
/// is none, or it is not this file.
fn read_file(path: &Path) -> Value {
    std::fs::read_to_string(path)
        .ok()
        .and_then(|text| serde_json::from_str::<Value>(&text).ok())
        .filter(|v| v["schema"] == SCHEMA && v["inputs"].is_object())
        .unwrap_or_else(|| json!({ "schema": SCHEMA, "inputs": {} }))
}

/// The tones `doc` remembers for the input `key` that are not forgotten
/// by `today`, the one that held the most first.
fn kept_in(doc: &Value, key: &str, today: i64) -> Vec<Kept> {
    let mut tones: Vec<Kept> = doc["inputs"][key]["tones"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|t| serde_json::from_value::<Kept>(t.clone()).ok())
        .filter(|t| t.hz.is_finite() && t.hz > 0.0 && t.share.is_finite())
        .filter(|t| today - t.seen_day <= KEEP_DAYS)
        .collect();
    tones.sort_by(|a, b| b.share.total_cmp(&a.share));
    tones
}

/// Whether `k` is the key an earlier version gave the input `key` now has:
/// a USB microphone's, its type, its name, and its card number after the
/// last colon (DECISIONS 67). Its name was all between the first colon and
/// the last, any colon in it kept, where `key` has each one a space. A key
/// for a built-in or Bluetooth microphone keeps its address now as then,
/// so none is ever read as another's this way.
fn earlier_key(k: &str, key: &str) -> bool {
    match (k.find(':'), k.rfind(':')) {
        (Some(first), Some(last)) if last > first => {
            format!("{}:{}", &k[..first], k[first + 1..last].replace(':', " ")) == key
        }
        _ => false,
    }
}

/// The tones `doc` remembers for the input `key`, with those kept under a
/// key an earlier version gave it ([`earlier_key`]): each tone once, as it
/// was last seen, the one that held the most first.
fn kept_for(doc: &Value, key: &str, today: i64) -> Vec<Kept> {
    let mut tones = kept_in(doc, key, today);
    let keys = doc["inputs"].as_object().into_iter().flat_map(|o| o.keys());
    for k in keys.filter(|k| earlier_key(k, key)) {
        for t in kept_in(doc, k, today) {
            match tones.iter_mut().find(|m| same(m.hz, t.hz)) {
                Some(m) if t.seen_day > m.seen_day => *m = t,
                Some(_) => {}
                None => tones.push(t),
            }
        }
    }
    tones.sort_by(|a, b| b.share.total_cmp(&a.share));
    tones.truncate(KEPT_MOST);
    tones
}

/// What one input was found to carry in the takes heard from it, kept in
/// a file from take to take.
#[derive(Debug)]
pub struct Memory {
    path: PathBuf,
    key: String,
    name: String,
    tones: Vec<Kept>,
}

impl Memory {
    /// What the file at `path` remembers for the input `key`, which the
    /// app names `name`.
    pub fn open(path: &Path, key: &str, name: &str, today: i64) -> Memory {
        Memory {
            path: path.to_path_buf(),
            key: key.to_string(),
            name: name.to_string(),
            tones: kept_for(&read_file(path), key, today),
        }
    }

    pub fn tones(&self) -> &[Kept] {
        &self.tones
    }

    /// Remember the tones a take saw, as of `today`, and write the file.
    /// They are added to what the file holds for the input now, not to
    /// what it held as the take began: tones forgotten meanwhile stay
    /// forgotten, all but those the take saw (DECISIONS 59). Nothing is
    /// written where the take saw none.
    pub fn remember(&mut self, seen: &[Seen], today: i64) -> Result<(), String> {
        if seen.is_empty() {
            return Ok(());
        }
        let mut doc = read_file(&self.path);
        let mut tones = kept_for(&doc, &self.key, today);
        for s in seen {
            let now = Kept {
                hz: s.hz,
                share: s.share,
                seen_day: today,
            };
            match tones.iter_mut().find(|t| same(s.hz, t.hz)) {
                Some(t) => *t = now,
                None => tones.push(now),
            }
        }
        tones.sort_by(|a, b| b.share.total_cmp(&a.share));
        tones.truncate(KEPT_MOST);
        // The other inputs' tones stay as the file has them; this one's are
        // kept under its key alone from now on.
        if let Some(inputs) = doc["inputs"].as_object_mut() {
            inputs.retain(|k, _| !earlier_key(k, &self.key));
        }
        doc["inputs"][self.key.as_str()] = json!({ "name": self.name, "tones": tones });
        self.tones = tones;
        let text = serde_json::to_string_pretty(&doc).map_err(|e| e.to_string())?;
        timegrapher_core::library::write_atomic(&self.path, text.as_bytes())
    }
}

/// What the file at `path` remembers, for the settings to show: each
/// input with a tone not forgotten by `today`, by name.
pub fn known_doc(path: &Path, today: i64) -> Value {
    let doc = read_file(path);
    let mut inputs: Vec<Value> = doc["inputs"]
        .as_object()
        .into_iter()
        .flatten()
        .filter_map(|(key, input)| {
            let mut hz: Vec<f64> = kept_in(&doc, key, today).iter().map(|t| t.hz).collect();
            if hz.is_empty() {
                return None;
            }
            hz.sort_by(f64::total_cmp);
            Some(json!({
                "key": key,
                "name": input["name"].as_str().unwrap_or_default(),
                "hz": hz,
                "text": list_text(&hz),
            }))
        })
        .collect();
    inputs.sort_by(|a, b| a["name"].as_str().cmp(&b["name"].as_str()));
    json!({ "inputs": inputs })
}

/// Why a take is read without a tone.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Why {
    /// It was typed into the settings.
    Typed,
    /// The take's first sound held it.
    Found,
    /// The input was found to carry it in an earlier take.
    Known,
}

/// One of a take's notches.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Notch {
    pub hz: f64,
    pub why: Why,
}

/// The highest tone a take at `rate` is notched at: a remembered tone
/// above it is not taken ([`choose`]), nor one typed ([`typed`]). A notch at
/// or near half the rate leaves core's filter unstable, and the take with
/// no readings.
fn highest_hz(rate: u32) -> f64 {
    f64::from(rate) / 2.0 - 700.0
}

/// The tones typed that core can notch at `rate`: each once, as typed, and
/// none above [`highest_hz`].
pub fn typed(notch_hz: &[f64], rate: u32) -> Vec<Notch> {
    let highest = highest_hz(rate);
    let mut out: Vec<Notch> = Vec::new();
    for &hz in notch_hz {
        if hz.is_finite() && hz > 0.0 && hz <= highest && !out.iter().any(|n| n.hz == hz) {
            out.push(Notch { hz, why: Why::Typed });
        }
    }
    out
}

/// The notches a take at `rate` is read with: the tones `typed`, then
/// [`MOST`] more at most, first those `found` in its first sound, which
/// are there, then those `known` of its input, which may not be today
/// (DECISIONS 58); each lot the ones that hold the most first. A tone both
/// found and known is where it was found now.
pub fn choose(typed_hz: &[f64], found: &[Tone], known: &[Kept], rate: u32) -> Vec<Notch> {
    let mut out = typed(typed_hz, rate);
    let highest = highest_hz(rate);
    let mut pool: Vec<(f64, f64, Why)> = found.iter().map(|t| (t.hz, t.share, Why::Found)).collect();
    for k in known {
        match pool.iter_mut().find(|p| same(k.hz, p.0)) {
            Some(p) => p.1 = p.1.max(k.share),
            None if k.hz <= highest => pool.push((k.hz, k.share, Why::Known)),
            None => {}
        }
    }
    pool.sort_by(|a, b| (a.2 == Why::Known).cmp(&(b.2 == Why::Known)).then(b.1.total_cmp(&a.1)));
    let mut taken = 0;
    for (hz, _, why) in pool {
        if taken == MOST {
            break;
        }
        if !out.iter().any(|n| same(hz, n.hz)) {
            out.push(Notch { hz, why });
            taken += 1;
        }
    }
    out
}

/// A frequency as a take's note and the CLI's `--notch` write it: whole
/// hertz without a point.
fn plain_hz(hz: f64) -> String {
    if hz.fract() == 0.0 {
        format!("{hz:.0}")
    } else {
        format!("{hz}")
    }
}

/// The note a take keeps of its notches ([`NOTE`]): "none" for none.
pub fn note_text(notches: &[Notch]) -> String {
    if notches.is_empty() {
        return format!("{NOTE}none");
    }
    let hz: Vec<String> = notches.iter().map(|n| plain_hz(n.hz)).collect();
    format!("{NOTE}{}", hz.join(","))
}

/// The notches a take's note `text` records: none for "none". None where
/// it is not such a note.
pub fn noted(text: &str) -> Option<Vec<f64>> {
    let list = text.strip_prefix(NOTE)?;
    if list.trim() == "none" {
        return Some(Vec::new());
    }
    let hz: Vec<f64> = list
        .split(',')
        .map(|t| t.trim().parse::<f64>().ok().filter(|hz| hz.is_finite() && *hz > 0.0))
        .collect::<Option<_>>()?;
    (!hz.is_empty()).then_some(hz)
}

/// A frequency for a person to read: in kHz from 1 kHz up, to the 10 Hz.
fn hz_figure(hz: f64, unit: bool) -> String {
    if hz >= 1000.0 {
        let khz = format!("{:.2}", hz / 1000.0);
        let khz = khz.trim_end_matches('0').trim_end_matches('.');
        if unit {
            format!("{khz} kHz")
        } else {
            khz.to_string()
        }
    } else {
        format!("{} Hz", plain_hz(hz))
    }
}

/// Frequencies as a list in words, lowest first: "9, 10 and 13.5 kHz".
pub fn list_text(hz: &[f64]) -> String {
    let mut hz = hz.to_vec();
    hz.sort_by(f64::total_cmp);
    // One unit at the end where all are in kHz.
    let all_khz = hz.iter().all(|h| *h >= 1000.0);
    let figures: Vec<String> = hz.iter().map(|h| hz_figure(*h, !all_khz)).collect();
    let listed = match figures.split_last() {
        None => String::new(),
        Some((only, [])) => only.clone(),
        Some((last, rest)) => format!("{} and {last}", rest.join(", ")),
    };
    if all_khz && !listed.is_empty() {
        format!("{listed} kHz")
    } else {
        listed
    }
}

/// One frequency in words: "13.5 kHz".
pub fn hz_text(hz: f64) -> String {
    hz_figure(hz, true)
}

#[cfg(test)]
mod tests {
    use super::*;

    const RATE: u32 = 48_000;

    /// Noise that is the same every run: a small generator's, about
    /// `level` RMS.
    fn noise(n: usize, level: f32, seed: u64) -> Vec<f32> {
        let mut s = seed.wrapping_mul(0x9E37_79B9_7F4A_7C15) | 1;
        (0..n)
            .map(|_| {
                // The sum of four evens is near enough to a bell curve.
                let mut v = 0.0;
                for _ in 0..4 {
                    s ^= s << 13;
                    s ^= s >> 7;
                    s ^= s << 17;
                    v += (s >> 40) as f32 / (1u64 << 24) as f32 - 0.5;
                }
                v * level * 1.732
            })
            .collect()
    }

    /// A watch of a kind on a microphone whose own noise is `floor` RMS:
    /// six times a second a burst of noise, 4 ms of it, and a ring at
    /// 6.4 kHz after it that is gone in 40 ms.
    fn watch_over(seconds: f64, floor: f32) -> Vec<f32> {
        let n = (seconds * f64::from(RATE)) as usize;
        let mut x = noise(n, floor, 1);
        let burst = noise(n, 0.1, 2);
        let beat = RATE as usize / 6;
        for (i, v) in x.iter_mut().enumerate() {
            let since = (i % beat) as f64 / f64::from(RATE);
            if since < 0.004 {
                *v += burst[i];
            }
            let ring = 0.03 * (-since / 0.008).exp();
            *v += (ring * (2.0 * std::f64::consts::PI * 6400.0 * i as f64 / f64::from(RATE)).sin()) as f32;
        }
        x
    }

    /// That watch on a noisy microphone: its quiet 20 dB under its ticks.
    fn watch(seconds: f64) -> Vec<f32> {
        watch_over(seconds, 0.005)
    }

    fn add_tone(x: &mut [f32], hz: f64, level: f64) {
        for (i, v) in x.iter_mut().enumerate() {
            *v += (level * (2.0 * std::f64::consts::PI * hz * i as f64 / f64::from(RATE)).sin()) as f32;
        }
    }

    /// A watch with nothing steady in its sound has nothing found in it:
    /// not its ticks, and not the ring after each, loud as that is.
    #[test]
    fn a_watchs_own_sound_is_not_a_tone() {
        let x = watch(LOOK_S);
        assert_eq!(find(&x, RATE, 1500.0), Vec::new());
    }

    /// Steady tones in the quiet between the beats are found where they
    /// are, the louder first.
    #[test]
    fn steady_tones_are_found_where_they_are() {
        let mut x = watch(LOOK_S);
        add_tone(&mut x, 9000.0, 0.004);
        add_tone(&mut x, 13_300.0, 0.003);
        let found = find(&x, RATE, 1500.0);
        let hz: Vec<f64> = found.iter().map(|t| t.hz).collect();
        assert_eq!(hz, vec![9000.0, 13_300.0], "{found:?}");
        assert!(found[0].share > found[1].share, "{found:?}");
    }

    /// A tone far under the ticks is left: it spoils no reading.
    #[test]
    fn a_tone_far_under_the_ticks_is_left() {
        // A quiet microphone: the tone holds most of the quiet between
        // the beats, and stands 50 dB under them.
        let mut x = watch_over(LOOK_S, 0.0001);
        add_tone(&mut x, 9000.0, 0.0002);
        assert_eq!(find(&x, RATE, 1500.0), Vec::new());
    }

    /// A hump of noise about `hz`, some 250 Hz wide, `level` RMS: the
    /// module's noise through a resonance there.
    fn hump(n: usize, hz: f64, level: f32) -> Vec<f32> {
        let w = 2.0 * std::f64::consts::PI * hz / f64::from(RATE);
        let r = 1.0 - std::f64::consts::PI * 250.0 / f64::from(RATE);
        let (mut y1, mut y2) = (0.0, 0.0);
        let y: Vec<f64> = noise(n, 1.0, 3)
            .iter()
            .map(|&v| {
                let out = f64::from(v) + 2.0 * r * w.cos() * y1 - r * r * y2;
                y2 = y1;
                y1 = out;
                out
            })
            .collect();
        let rms = (y.iter().map(|v| v * v).sum::<f64>() / n as f64).sqrt();
        y.iter().map(|v| (v / rms * f64::from(level)) as f32).collect()
    }

    /// One tone where core's notch is narrower than a bin, 1.7 to 2.4 kHz
    /// here, is found once, where it is: what it leaks into the bins beside
    /// it was picked again as another tone, up to a bin away. A hump of
    /// noise there is still taken, a notch to each part of it
    /// (DECISIONS 171).
    #[test]
    fn a_tone_where_the_notch_is_narrower_than_a_bin_is_found_once() {
        let x = watch(LOOK_S);
        for i in 0..=70 {
            let hz = 1700.0 + 10.0 * f64::from(i);
            let mut y = x.clone();
            add_tone(&mut y, hz, 0.02);
            let found = find(&y, RATE, 1500.0);
            assert_eq!(found.len(), 1, "{hz} Hz: {found:?}");
            assert!((found[0].hz - hz).abs() <= ROUND_HZ, "{hz} Hz: {found:?}");
        }
        let mut y = x.clone();
        for (v, h) in y.iter_mut().zip(hump(x.len(), 2200.0, 0.01)) {
            *v += h;
        }
        let found = find(&y, RATE, 1500.0);
        assert!(found.len() >= 2, "{found:?}");
        assert!(found.iter().all(|t| (t.hz - 2200.0).abs() < 200.0), "{found:?}");
    }

    /// What is under core's high-pass, which takes it out, has no part in
    /// the level a tone over it is reckoned against: a tone at 2 kHz is
    /// found where it was, its share of the quiet the same to a millionth,
    /// with a loud rumble from 750 to 1,220 Hz as without it. The rumble's
    /// lines are at the bins' own frequencies, so the frames' window
    /// spreads none of them over the corner (DECISIONS 172).
    #[test]
    fn a_rumble_under_the_high_pass_leaves_a_tone_over_it_as_it_was() {
        let step = f64::from(RATE) / frame_len(RATE) as f64;
        let mut x = watch(LOOK_S);
        add_tone(&mut x, 2000.0, 0.003);
        // Six bins and more under the corner, 30 dB over the quiet.
        let mut y = x.clone();
        for k in 16..=26 {
            add_tone(&mut y, f64::from(k) * step, 0.01);
        }
        let (without, with) = (find(&x, RATE, 1500.0), find(&y, RATE, 1500.0));
        assert_eq!(without.len(), 1, "{without:?}");
        assert_eq!(with.len(), without.len(), "{with:?} against {without:?}");
        for (a, b) in with.iter().zip(&without) {
            assert_eq!(a.hz, b.hz, "{with:?} against {without:?}");
            assert!((a.share - b.share).abs() <= 1e-6 * b.share, "{with:?} against {without:?}");
        }
    }

    /// A sound that passes is no steady tone: one in the look's first
    /// part only is not found.
    #[test]
    fn a_passing_sound_is_not_found() {
        let mut x = watch(LOOK_S);
        let part = x.len() / PARTS;
        add_tone(&mut x[..part], 9000.0, 0.01);
        assert_eq!(find(&x, RATE, 1500.0), Vec::new());
    }

    /// The notch worked out here is core's: a tone at its centre is
    /// stopped, one a width away is let by, as core's filter does it.
    #[test]
    fn the_notch_reckoned_with_is_cores() {
        let fs = f64::from(RATE);
        let w = |hz: f64| 2.0 * std::f64::consts::PI * hz / fs;
        for (hz, f0) in [(9000.0, 9000.0), (9150.0, 9000.0), (9300.0, 9000.0), (12_000.0, 9000.0), (2000.0, 2270.0)] {
            // A second of the tone, through core's notch both ways.
            let mut x: Vec<f32> = (0..RATE as usize)
                .map(|i| (w(hz) * i as f64).sin() as f32)
                .collect();
            timegrapher_core::filter::Biquad::notch(fs, f0, NOTCH_Q).filtfilt(&mut x);
            // Its power in the middle, clear of both ends' ringing.
            let mid = &x[RATE as usize / 4..3 * RATE as usize / 4];
            let power = 2.0 * mid.iter().map(|v| f64::from(*v).powi(2)).sum::<f64>() / mid.len() as f64;
            let reckoned = let_by(w(hz).cos(), w(hz).sin().powi(2), notch_at(w(f0)));
            assert!((power - reckoned).abs() < 0.01, "{hz} Hz by a notch at {f0}: {power} against {reckoned}");
        }
    }

    /// A tone is seen once three looks running have found it, and the
    /// take keeps the most it held.
    #[test]
    fn a_tone_is_seen_after_three_looks_running() {
        let mut follow = Follow::default();
        let tone = |hz: f64, share: f64| Tone { hz, share };
        assert!(follow.take(0.0, &[tone(9000.0, 0.3)]).is_empty());
        assert!(follow.take(10.0, &[tone(9010.0, 0.4), tone(13_500.0, 0.1)]).is_empty());
        let new = follow.take(20.0, &[tone(9000.0, 0.2), tone(13_500.0, 0.1)]);
        assert_eq!(new.len(), 1, "{new:?}");
        assert_eq!((new[0].hz, new[0].share, new[0].at_s), (9000.0, 0.4, 20.0));
        // A look without it, and its count starts again.
        assert!(follow.take(30.0, &[tone(9000.0, 0.5)]).is_empty());
        assert!(follow.take(40.0, &[tone(9000.0, 0.2), tone(13_500.0, 0.1)]).is_empty());
        assert_eq!(follow.seen().len(), 1);
        assert_eq!(follow.seen()[0].share, 0.5);
    }

    /// The look-out looks as a take starts and every ten seconds after,
    /// however the sound comes in.
    #[test]
    fn the_look_out_looks_every_ten_seconds() {
        let mut x = watch(25.0);
        add_tone(&mut x, 9000.0, 0.004);
        let mut whole = Watch::new(RATE, 1500.0);
        let at_once: Vec<f64> = whole.hear(&x).iter().map(|l| l.0).collect();
        assert_eq!(at_once, vec![0.0, 10.0, 20.0]);
        let mut pieces = Watch::new(RATE, 1500.0);
        let mut looks = Vec::new();
        for block in x.chunks(4800) {
            looks.extend(pieces.hear(block));
        }
        assert_eq!(looks.len(), 3);
        for (at, found, _) in &looks {
            assert_eq!(found.iter().map(|t| t.hz).collect::<Vec<_>>(), vec![9000.0], "at {at} s");
        }
    }

    /// A tones file in a folder of the test's own, which goes with it when the
    /// test is done, whether it passed or not: the tests left theirs behind.
    struct Scratch(PathBuf);

    impl Scratch {
        fn file(&self) -> PathBuf {
            self.0.join("tones.json")
        }
    }

    impl Drop for Scratch {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    fn scratch(name: &str) -> Scratch {
        let dir = std::env::temp_dir().join(format!("tg-tones-{}-{name}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        Scratch(dir)
    }

    /// What a take saw is remembered for its input, by the input, and
    /// forgotten when it has not been seen for a month.
    #[test]
    fn an_inputs_tones_are_remembered_and_forgotten() {
        let folder = scratch("remembered");
        let path = folder.file();
        let seen = |hz: f64, share: f64| Seen { hz, share, at_s: 20.0 };
        let mut usb = Memory::open(&path, "usb", "USB Microphone", 100);
        assert!(usb.tones().is_empty());
        usb.remember(&[seen(9000.0, 0.5), seen(13_500.0, 0.1)], 100).unwrap();
        let mut other = Memory::open(&path, "built-in", "Built-In Microphone", 100);
        assert!(other.tones().is_empty(), "another input's tones are not this one's");
        other.remember(&[seen(2000.0, 0.2)], 100).unwrap();
        // A later take sees one of them again, a little off, and less of it.
        let mut usb = Memory::open(&path, "usb", "USB Microphone", 120);
        assert_eq!(usb.tones().iter().map(|t| t.hz).collect::<Vec<_>>(), vec![9000.0, 13_500.0]);
        usb.remember(&[seen(13_520.0, 0.05)], 120).unwrap();
        let later = Memory::open(&path, "usb", "USB Microphone", 131);
        assert_eq!(
            later.tones(),
            &[Kept { hz: 13_520.0, share: 0.05, seen_day: 120 }],
            "the tone last seen 31 days ago is forgotten"
        );
        let doc = known_doc(&path, 120);
        assert_eq!(doc["inputs"][0]["name"], "Built-In Microphone");
        assert_eq!(doc["inputs"][1]["text"], "9 and 13.52 kHz");
        // A file that is not this one remembers nothing, and is not a failure.
        std::fs::write(&path, "not json").unwrap();
        assert!(Memory::open(&path, "usb", "USB Microphone", 120).tones().is_empty());
    }

    /// A USB microphone's tones kept under the key an earlier version gave
    /// it, with its card number, are its tones under the key it has now,
    /// and are written under that key alone from then on (DECISIONS 67).
    #[test]
    fn tones_kept_under_a_card_number_are_the_microphones() {
        let folder = scratch("card");
        let path = folder.file();
        let old = json!({
            "schema": SCHEMA,
            "inputs": {
                "11:USB Audio Device:card=1;device=0": {
                    "name": "USB Audio Device (USB)",
                    "tones": [{ "hz": 9000.0, "share": 0.5, "seen_day": 100 }],
                },
                "15:Built-In:bottom": {
                    "name": "Built-In Microphone (bottom)",
                    "tones": [{ "hz": 2000.0, "share": 0.2, "seen_day": 100 }],
                },
                // A name with a colon in it, written as it was.
                "11:Mic A:B:card=2;device=0": {
                    "name": "Mic A:B (USB)",
                    "tones": [{ "hz": 8000.0, "share": 0.3, "seen_day": 100 }],
                },
            },
        });
        std::fs::write(&path, old.to_string()).unwrap();
        let seen = |hz: f64, share: f64| Seen { hz, share, at_s: 20.0 };
        let mut usb = Memory::open(&path, "11:USB Audio Device", "USB Audio Device (USB)", 101);
        assert_eq!(usb.tones().iter().map(|t| t.hz).collect::<Vec<_>>(), vec![9000.0]);
        // Not another input's whose key begins the same.
        assert!(Memory::open(&path, "11:USB Audio", "USB Audio (USB)", 101).tones().is_empty());
        usb.remember(&[seen(13_500.0, 0.1)], 101).unwrap();
        let doc = read_file(&path);
        let keys: Vec<&String> = doc["inputs"].as_object().unwrap().keys().collect();
        assert_eq!(keys, ["11:Mic A:B:card=2;device=0", "11:USB Audio Device", "15:Built-In:bottom"]);
        let now = Memory::open(&path, "11:USB Audio Device", "USB Audio Device (USB)", 101);
        assert_eq!(now.tones().iter().map(|t| t.hz).collect::<Vec<_>>(), vec![9000.0, 13_500.0]);
        // The one with a colon in its name is found under its key now, where
        // its key's name is spaced.
        let colon = Memory::open(&path, "11:Mic A B", "Mic A:B (USB)", 101);
        assert_eq!(colon.tones().iter().map(|t| t.hz).collect::<Vec<_>>(), vec![8000.0]);
    }

    /// Tones forgotten while a take runs stay forgotten when it writes what
    /// it saw: all but those it saw. They were written back as they stood
    /// when it began.
    #[test]
    fn a_forget_during_a_take_stands() {
        let folder = scratch("forget");
        let path = folder.file();
        let seen = |hz: f64, share: f64| Seen { hz, share, at_s: 20.0 };
        Memory::open(&path, "usb", "USB Microphone", 100)
            .remember(&[seen(9000.0, 0.5), seen(13_500.0, 0.1)], 100)
            .unwrap();
        let mut take = Memory::open(&path, "usb", "USB Microphone", 101);
        assert_eq!(take.tones().len(), 2);
        // Forget, as Settings does it.
        std::fs::remove_file(&path).unwrap();
        take.remember(&[seen(2270.0, 0.2)], 101).unwrap();
        let after = Memory::open(&path, "usb", "USB Microphone", 101);
        assert_eq!(after.tones().iter().map(|t| t.hz).collect::<Vec<_>>(), vec![2270.0]);
        assert_eq!(take.tones(), after.tones());
    }

    /// A take's notches: the typed, then six at most, those found now
    /// before those known of its input, each lot the ones that hold the
    /// most first.
    #[test]
    fn a_takes_notches_are_the_typed_then_the_found_then_the_known() {
        let tone = |hz: f64, share: f64| Tone { hz, share };
        let kept = |hz: f64, share: f64| Kept { hz, share, seen_day: 0 };
        let found = [tone(9000.0, 0.5), tone(8000.0, 0.05), tone(10_000.0, 0.06)];
        let known = [
            kept(13_510.0, 0.17),
            kept(9010.0, 0.6),
            kept(2270.0, 0.25),
            kept(9610.0, 0.09),
            kept(18_200.0, 0.04),
            kept(23_900.0, 0.5),
        ];
        let chosen = choose(&[50.0, 9605.0, 50.0, f64::NAN], &found, &known, RATE);
        let hz: Vec<f64> = chosen.iter().map(|n| n.hz).collect();
        // 9610 is the typed 9605; 23.9 kHz is over what this rate holds;
        // 9 kHz is where it was found now, with what it is known to hold.
        assert_eq!(hz, vec![50.0, 9605.0, 9000.0, 10_000.0, 8000.0, 2270.0, 13_510.0, 18_200.0]);
        assert_eq!(chosen[2].why, Why::Found);
        assert_eq!(chosen[5].why, Why::Known);
        let many: Vec<Tone> = (0..10).map(|i| tone(3000.0 + 1000.0 * f64::from(i), 0.1 - 0.001 * f64::from(i))).collect();
        assert_eq!(choose(&[], &many, &[], RATE).len(), MOST);
        // A tone there now is not pushed out by six remembered that held
        // more once, and may not be there today.
        let six: Vec<Kept> = (1..=6).map(|i| kept(2000.0 * f64::from(i), 0.1 * f64::from(i))).collect();
        let chosen = choose(&[], &[tone(15_000.0, 0.05)], &six, RATE);
        let hz: Vec<f64> = chosen.iter().map(|n| n.hz).collect();
        assert_eq!(hz, vec![15_000.0, 12_000.0, 10_000.0, 8000.0, 6000.0, 4000.0]);
    }

    /// A take's note of its notches reads back as it was written, and no
    /// other note is taken for one.
    #[test]
    fn a_takes_note_of_its_notches_reads_back() {
        let notches = [
            Notch { hz: 9000.0, why: Why::Found },
            Notch { hz: 13_512.5, why: Why::Typed },
        ];
        let note = note_text(&notches);
        assert_eq!(note, "notch 9000,13512.5");
        assert_eq!(noted(&note), Some(vec![9000.0, 13_512.5]));
        // A take read without any notes that it was (DECISIONS 65).
        assert_eq!(note_text(&[]), "notch none");
        assert_eq!(noted("notch none"), Some(Vec::new()));
        for other in ["position DD", "notch ", "notch 9000,x", "notch -5", "notched 9000"] {
            assert_eq!(noted(other), None, "{other}");
        }
    }

    #[test]
    fn frequencies_read_as_a_person_writes_them() {
        assert_eq!(list_text(&[10_000.0, 9000.0, 13_510.0]), "9, 10 and 13.51 kHz");
        assert_eq!(list_text(&[9000.0]), "9 kHz");
        assert_eq!(list_text(&[9000.0, 50.0]), "50 Hz and 9 kHz");
        assert_eq!(list_text(&[]), "");
        assert_eq!(hz_text(2270.0), "2.27 kHz");
    }
}
