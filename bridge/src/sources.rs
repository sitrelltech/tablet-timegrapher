// SPDX-License-Identifier: GPL-3.0-or-later

//! A session and what feeds it.
//!
//! Three inputs, one path. A microphone's blocks come from Kotlin through
//! core's [`LiveQueue`], which never waits and counts what it has to drop;
//! a file is replayed by core's own [`replay_file`], as the desktop app
//! replays one, and a kept take's hours by its [`replay_files`], as one
//! sound; and the demo watch is core's synthetic watch, played at its
//! own speed. Each sends core's [`Event`]s to one worker thread, which
//! hands them to the [`Session`].

use std::collections::VecDeque;
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::mpsc::{sync_channel, Receiver, RecvTimeoutError, SyncSender};
use std::sync::{Arc, Mutex, MutexGuard};
use std::thread::JoinHandle;
use std::time::{Duration, Instant, SystemTime};

use serde::Deserialize;
use timegrapher_core as tg;

use tg::capture::{self, Block, Capture, Event, Level, LiveQueue};
use tg::synth::{self, SynthConfig};

use crate::session::{Config, Session};

/// The seconds of sound the level meter looks back over.
const METER_S: f64 = 1.0;
/// How long the worker waits for sound before looking at its stop flag.
const WAIT: Duration = Duration::from_millis(100);

/// A lock that outlives a panic on another thread: the bridge reports the
/// failure and carries on rather than taking the app down with it.
pub fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// The input's level over the last second, from core's [`Level`] of each
/// block as it arrives.
struct Meter {
    rate: f64,
    frames: u64,
    blocks: VecDeque<Level>,
    held: usize,
}

impl Meter {
    fn new(rate: u32) -> Self {
        Meter {
            rate: f64::from(rate.max(1)),
            frames: 0,
            blocks: VecDeque::new(),
            held: 0,
        }
    }

    fn add(&mut self, samples: &[f32]) {
        self.frames += samples.len() as u64;
        self.held += samples.len();
        self.blocks.push_back(Level::of(samples));
        let keep = (METER_S * self.rate) as usize;
        while self.blocks.len() > 1 && self.held - self.blocks[0].samples >= keep {
            self.held -= self.blocks[0].samples;
            self.blocks.pop_front();
        }
    }

    /// Peak and RMS in dBFS and the clipped fraction, over the blocks held.
    fn read(&self) -> (f64, f64, f64) {
        let n: usize = self.blocks.iter().map(|l| l.samples).sum();
        if n == 0 {
            return (f64::NEG_INFINITY, f64::NEG_INFINITY, 0.0);
        }
        let peak = self
            .blocks
            .iter()
            .map(|l| l.peak_dbfs)
            .fold(f64::NEG_INFINITY, f64::max);
        let (mut power, mut clipped) = (0.0, 0.0);
        for l in &self.blocks {
            power += 10f64.powf(l.rms_dbfs / 10.0) * l.samples as f64;
            clipped += l.clipped_fraction * l.samples as f64;
        }
        let rms = 10.0 * (power / n as f64).max(1e-24).log10();
        (peak, rms, clipped / n as f64)
    }
}

/// What the demo watch plays: core's synthetic watch.
#[derive(Debug, Clone, Deserialize)]
#[serde(default)]
pub struct Demo {
    pub bph: u32,
    pub amplitude_deg: f64,
    pub rate_s_per_day: f64,
    pub beat_error_ms: f64,
    pub lift_deg: f64,
    pub snr_db: f64,
    /// Seconds to play; 0 plays until stopped.
    pub seconds: f64,
    /// Times real time: 1 for a watch on the stand.
    pub speed: f64,
}

impl Default for Demo {
    fn default() -> Self {
        let s = SynthConfig::default();
        Demo {
            bph: s.bph,
            amplitude_deg: 270.0,
            rate_s_per_day: s.rate_s_per_day,
            beat_error_ms: s.beat_error_ms,
            lift_deg: s.lift_deg,
            snr_db: s.snr_db,
            seconds: 0.0,
            speed: 1.0,
        }
    }
}

/// The synthetic watch's sound for a whole number of Tick and Tock pairs,
/// so that played round and round it never misses a beat. `seconds` is
/// about how long one round is.
pub fn demo_loop(demo: &Demo, sample_rate: u32, seconds: f64) -> Vec<f32> {
    let nominal = 3600.0 / f64::from(demo.bph.max(1));
    let period = synth::period(nominal, demo.rate_s_per_day);
    let pairs = (seconds / (2.0 * period)).round().max(1.0);
    let round_s = pairs * 2.0 * period;
    let cfg = SynthConfig {
        sample_rate,
        // A little over the round, so every beat in it is rendered whole.
        duration_s: round_s + 0.2,
        bph: demo.bph,
        lift_deg: demo.lift_deg,
        rate_s_per_day: demo.rate_s_per_day,
        beat_error_ms: demo.beat_error_ms,
        snr_db: demo.snr_db,
        ..Default::default()
    };
    let amplitude = demo.amplitude_deg;
    let mut sound = synth::generate(&cfg, |_| amplitude, |_| 0.0).samples;
    sound.truncate((round_s * f64::from(sample_rate)).round() as usize);
    sound
}

/// A running session with its input.
pub struct Shared {
    pub session: Mutex<Session>,
    meter: Mutex<Meter>,
    /// A microphone's way in; none for a file or the demo watch.
    queue: Mutex<Option<LiveQueue>>,
    stop: AtomicBool,
    passes: AtomicU64,
    /// The clock a microphone's blocks are stamped by ([`Shared::push`]).
    steady: Steady,
    /// Whether the input has ended, as the session last said: for the app's
    /// poll, which no longer fetches a snapshot while the app is off screen.
    ended: AtomicBool,
    worker: Mutex<Option<JoinHandle<()>>>,
    feeder: Mutex<Option<JoinHandle<()>>>,
    /// What went wrong on the worker's thread, if it failed.
    failed: Mutex<Option<String>>,
    pub kind: &'static str,
    pub label: String,
    pub sample_rate: u32,
    /// An opened take's moves and breaks still to come, each made as the
    /// replay reaches it; none for any other input.
    replay: Mutex<Option<Replay>>,
    /// Whether a thread is reading the trend again ([`Shared::change`]).
    trend_reader: AtomicBool,
    /// Set when the app lets the session go: a trend being read stops.
    gone: AtomicBool,
}

/// What an opened take noted as it was heard, made again as its replay
/// reaches each: the changes of position and of Settle at the second of
/// sound each was made, and the breaks where its sound stopped, at their
/// frames (DECISIONS 64 and 65).
struct Replay {
    moves: VecDeque<(f64, String)>,
    settles: VecDeque<(f64, f64)>,
    /// Each break's frame, and the seconds lost there.
    breaks: VecDeque<(u64, f64)>,
    /// The microphones it noted it was moved to, each at its second of
    /// sound: the break there is that move (DECISIONS 69).
    inputs: VecDeque<(f64, String)>,
    rate: u32,
    /// The frames of the take's sound given so far.
    frames: u64,
}

impl Replay {
    /// Give the take's next `block` to `s`: cut at each break inside it,
    /// given there as its gap was, and each move made once the sound is past
    /// its second. A move at a break's frame was made before the sound came
    /// back, so it is made before the break is given.
    fn feed(&mut self, s: &mut Session, block: Block) {
        let Block { mut samples, at } = block;
        loop {
            self.make_moves(s);
            match self.breaks.front().copied() {
                Some((frame, gap_s)) if frame <= self.frames => {
                    self.breaks.pop_front();
                    // A move to another microphone noted at this second.
                    let at = tg::take_length::length_s(frame, self.rate);
                    while self.inputs.front().is_some_and(|m| m.0 < at - 1e-9) {
                        self.inputs.pop_front();
                    }
                    let moved = self.inputs.front().filter(|m| (m.0 - at).abs() <= 1e-9).map(|m| m.1.clone());
                    if moved.is_some() {
                        self.inputs.pop_front();
                    }
                    s.replay_break(gap_s, moved.as_deref());
                }
                Some((frame, _)) if frame < self.frames + samples.len() as u64 => {
                    let rest = samples.split_off((frame - self.frames) as usize);
                    self.frames += samples.len() as u64;
                    s.feed(Event::Audio(Block { samples, at }));
                    samples = rest;
                }
                _ => {
                    self.frames += samples.len() as u64;
                    s.feed(Event::Audio(Block { samples, at }));
                    break;
                }
            }
        }
        self.make_moves(s);
    }

    /// The changes whose second the sound has reached, in seconds of sound
    /// as the take noted them (`take_length`, the recorder's own count): a
    /// Settle before a move at the same second, which then settles by it.
    fn make_moves(&mut self, s: &mut Session) {
        let heard = tg::take_length::length_s(self.frames, self.rate);
        while let Some(&(_, settle_s)) = self.settles.front().filter(|c| c.0 <= heard) {
            self.settles.pop_front();
            s.set_settle(settle_s);
        }
        while self.moves.front().is_some_and(|m| m.0 <= heard) {
            if let Some((_, code)) = self.moves.pop_front() {
                s.set_position(&code);
            }
        }
    }
}

impl Shared {
    fn new(cfg: &Config, live_input: bool, kind: &'static str) -> Result<Arc<Shared>, String> {
        Shared::with_replay(cfg, live_input, kind, None)
    }

    fn with_replay(
        cfg: &Config,
        live_input: bool,
        kind: &'static str,
        replay: Option<Replay>,
    ) -> Result<Arc<Shared>, String> {
        Ok(Arc::new(Shared {
            replay: Mutex::new(replay),
            session: Mutex::new(Session::new(cfg, live_input)?),
            meter: Mutex::new(Meter::new(cfg.sample_rate)),
            queue: Mutex::new(None),
            stop: AtomicBool::new(false),
            passes: AtomicU64::new(0),
            ended: AtomicBool::new(false),
            steady: Steady::start(),
            worker: Mutex::new(None),
            feeder: Mutex::new(None),
            failed: Mutex::new(None),
            kind,
            label: cfg.device.clone(),
            sample_rate: cfg.sample_rate,
            trend_reader: AtomicBool::new(false),
            gone: AtomicBool::new(false),
        }))
    }

    /// Listen to a microphone: its blocks come through [`Shared::push`].
    pub fn microphone(cfg: &Config) -> Result<Arc<Shared>, String> {
        let shared = Shared::new(cfg, true, "microphone")?;
        // Room for two minutes of sound in blocks of a tenth of a second,
        // as core sizes a live input's queue.
        let frames = capture::live_read_frames(cfg.sample_rate, None);
        let (tx, rx) = sync_channel(capture::queue_blocks(frames, cfg.sample_rate));
        *lock(&shared.queue) = Some(LiveQueue::new(tx, cfg.sample_rate));
        shared.spawn_worker(rx, true);
        Ok(shared)
    }

    /// Replay a WAV or FLAC file as if the watch were on the microphone,
    /// by core's own replay. `speed` is times its own speed.
    pub fn file(cfg: &Config, path: &Path, speed: f64) -> Result<Arc<Shared>, String> {
        let cap = capture::replay_file(path)?;
        if speed.is_finite() && speed > 0.0 {
            cap.set_speed(speed as f32);
        }
        let cfg = Config {
            sample_rate: cap.sample_rate,
            bits: cap.bits,
            device: cap.label.clone(),
            ..cfg.clone()
        };
        let shared = Shared::new(&cfg, false, "file")?;
        // The worker reads the replay's own queue, and keeps the replay
        // alive for as long as it runs.
        shared.spawn_capture(cap);
        Ok(shared)
    }

    /// Open a kept take again: its sound replayed by core as a file is,
    /// with the watch, calibre, beat rate, lift angle and positions its
    /// `session.json` records, each change of position made at the second
    /// it was made. It is read without the tones it notes it was heard
    /// without, none where it notes none, and no others are looked for; a
    /// take with no such note is read without the tones typed now. It is
    /// read with the input clock's correction and the Settle it notes it was
    /// heard with; one that notes no correction was heard with none, and
    /// one with no Settle noted settles by today's (DECISIONS 65). Nothing
    /// is recorded again.
    ///
    /// A take of more than an hour is kept an hour to a file. They are
    /// replayed one after the other as one sound, by core's
    /// [`replay_files`] for a take kept in parts: nothing between them,
    /// nothing begun again at an hour's end, and the take's clock running
    /// on across it, so a change of position in a later hour is made at
    /// its own second. Where the sound stopped while it was heard, the
    /// take lists a break, and the replay gives it there as it was given
    /// then: the time lost is in the take's clock again, and no reading is
    /// fitted across it (DECISIONS 64).
    pub fn take(cfg: &Config, dir: &Path, speed: f64) -> Result<Arc<Shared>, String> {
        let kept = crate::catalog::read_take(dir)
            .ok_or_else(|| "This folder holds no take: it has no session.json.".to_string())?;
        if kept.sound.is_empty() {
            return Err("This take was kept without its sound.".to_string());
        }
        let cap = capture::replay_files(&kept.sound, kept.name.clone())?;
        if speed.is_finite() && speed > 0.0 {
            cap.set_speed(speed as f32);
        }
        // A lift angle is the take's own only where it is neither its
        // calibre's nor core's default: those are found again by name.
        let from_calibre = crate::session::resolve(None, None, &kept.calibre, &[]).lift_deg();
        // Its own Settle as it began, where it noted one; a change after is
        // made at its second (DECISIONS 65).
        let mut settles: VecDeque<(f64, f64)> = kept.settles.into();
        let settle_s = match settles.front() {
            Some(&(at, s)) if at <= 0.0 => {
                settles.pop_front();
                s
            }
            _ => cfg.settle_s,
        };
        let cfg = Config {
            sample_rate: cap.sample_rate,
            bits: cap.bits,
            device: kept.name.clone(),
            watch: kept.watch.clone(),
            calibre: kept.calibre.clone(),
            bph: kept.bph,
            lift_deg: kept.lift_deg.filter(|l| (l - from_calibre).abs() > 1e-9),
            position: kept.first_position.clone(),
            notch_hz: kept.notch_hz.clone().unwrap_or_else(|| cfg.notch_hz.clone()),
            // The correction it was read with, none where it noted none.
            clock_ppm: kept.clock_ppm,
            settle_s,
            find_tones: false,
            tones_file: None,
            save_dir: None,
            test_measure_s: None,
            ..cfg.clone()
        };
        let replay = Replay {
            moves: kept.moves.into(),
            settles,
            breaks: kept.breaks.into(),
            inputs: kept.inputs.into(),
            rate: cap.sample_rate,
            frames: 0,
        };
        let shared = Shared::with_replay(&cfg, false, "take", Some(replay))?;
        // A Positions Test kept with it is shown as kept (DECISIONS 76).
        lock(&shared.session).show_kept_test(crate::positions::Kept::in_take(dir));
        shared.spawn_capture(cap);
        Ok(shared)
    }

    /// Play core's synthetic watch.
    pub fn demo(cfg: &Config, demo: &Demo) -> Result<Arc<Shared>, String> {
        let cfg = Config {
            device: "Demo Watch (synthetic)".to_string(),
            bits: 16,
            ..cfg.clone()
        };
        let shared = Shared::new(&cfg, false, "demo")?;
        let (tx, rx) = sync_channel::<Event>(64);
        shared.spawn_worker(rx, false);
        let demo = demo.clone();
        let rate = cfg.sample_rate;
        let me = shared.clone();
        let feeder = std::thread::Builder::new()
            .name("tg-demo".into())
            .spawn(move || play_demo(&me, &demo, rate, &tx))
            .map_err(|e| format!("The demo watch could not be started: {e}"))?;
        *lock(&shared.feeder) = Some(feeder);
        Ok(shared)
    }

    fn spawn_capture(self: &Arc<Self>, cap: Capture) {
        let me = self.clone();
        let worker = std::thread::Builder::new()
            .name("tg-session".into())
            .spawn(move || {
                me.run(&cap.rx, false);
                // Dropping the capture stops the replay.
                drop(cap);
            })
            .ok();
        *lock(&self.worker) = worker;
    }

    fn spawn_worker(self: &Arc<Self>, rx: Receiver<Event>, drain: bool) {
        let me = self.clone();
        let worker = std::thread::Builder::new()
            .name("tg-session".into())
            .spawn(move || me.run(&rx, drain))
            .ok();
        *lock(&self.worker) = worker;
    }

    /// Hand each event to the session until told to stop or the input ends.
    /// With `drain`, the sound still queued at a stop is taken first: a
    /// microphone's last blocks are part of the take.
    fn run(&self, rx: &Receiver<Event>, drain: bool) {
        loop {
            if self.stop.load(Ordering::Relaxed) {
                if drain {
                    while let Ok(ev) = rx.try_recv() {
                        self.give(ev);
                    }
                }
                break;
            }
            match rx.recv_timeout(WAIT) {
                Ok(ev) => {
                    let last = matches!(ev, Event::End | Event::Error(_));
                    if !self.give(ev) || last {
                        break;
                    }
                }
                Err(RecvTimeoutError::Timeout) => {}
                Err(RecvTimeoutError::Disconnected) => break,
            }
        }
    }

    /// Give one event to the session. False when the session failed.
    fn give(&self, ev: Event) -> bool {
        if let Event::Audio(b) = &ev {
            lock(&self.meter).add(&b.samples);
        }
        let fed = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            let mut s = lock(&self.session);
            // An opened take's moves and breaks, as its sound reaches them.
            match (ev, lock(&self.replay).as_mut()) {
                (Event::Audio(b), Some(replay)) => replay.feed(&mut s, b),
                (ev, _) => s.feed(ev),
            }
            (s.passes(), s.ended())
        }));
        match fed {
            Ok((passes, ended)) => {
                self.passes.store(passes, Ordering::Relaxed);
                self.ended.store(ended, Ordering::Relaxed);
                true
            }
            Err(panic) => {
                let why = panic
                    .downcast_ref::<String>()
                    .cloned()
                    .or_else(|| panic.downcast_ref::<&str>().map(|s| (*s).to_string()))
                    .unwrap_or_else(|| "the analysis stopped unexpectedly".to_string());
                *lock(&self.failed) = Some(why);
                self.passes.fetch_add(1, Ordering::Relaxed);
                false
            }
        }
    }

    /// A microphone's block, stamped with the time it arrived, as core's
    /// own capture stamps one, by a clock that only goes forward
    /// ([`Steady`]). Never waits: an audio thread mustn't.
    pub fn push(&self, samples: Vec<f32>) {
        if let Some(q) = lock(&self.queue).as_mut() {
            q.send(Block {
                samples,
                at: self.steady.now(),
            });
        }
    }

    /// Name the microphone the take is heard from, once Android has
    /// picked it, and say whether it plugs in: noted in the take, and what
    /// it was found to carry in earlier takes is taken out of this one too
    /// ([`Session::routed`]).
    pub fn set_input(&self, key: &str, name: &str, plugs_in: bool) {
        lock(&self.session).routed(key, name, plugs_in);
    }

    /// Android moved the take to another microphone as it listened
    /// ([`Session::reroute`]). A change like any other: where it sets the
    /// clock correction aside, the trend is read again on its own thread
    /// (DECISIONS 74).
    pub fn reroute(self: &Arc<Self>, name: &str, plugs_in: bool, keeps_clock: bool) {
        self.change(|s| s.reroute(name, plugs_in, keeps_clock));
    }

    /// Passes run, seconds of sound taken in, and the level over the last
    /// second: cheap, for a meter drawn many times a second.
    pub fn meter(&self) -> [f64; 6] {
        let m = lock(&self.meter);
        let (peak, rms, clipped) = m.read();
        [
            self.passes.load(Ordering::Relaxed) as f64,
            m.frames as f64 / m.rate,
            peak,
            rms,
            clipped,
            if self.ended.load(Ordering::Relaxed) { 1.0 } else { 0.0 },
        ]
    }

    pub fn failed(&self) -> Option<String> {
        lock(&self.failed).clone()
    }

    /// Change the session: a setting, the position, a button of a test.
    /// The screen is drawn again, and where the change is to what the
    /// trend's readings rest on, the trend is read again on a thread of
    /// its own. Reading it here would hold the session, and with it the
    /// listening, the screen and Stop, for as long as the take is long.
    pub fn change(self: &Arc<Self>, f: impl FnOnce(&mut Session)) {
        let behind = {
            let mut s = lock(&self.session);
            f(&mut s);
            self.passes.store(s.passes(), Ordering::Relaxed);
            s.trend_behind()
        };
        if behind {
            self.read_trend_again();
        }
    }

    /// Whether the trend is being read again: for a test to wait on.
    pub fn reading_trend(&self) -> bool {
        self.trend_reader.load(Ordering::Acquire)
    }

    /// Start the thread that reads the trend again, unless one runs: it
    /// goes on to the newest change when it has read an older one.
    fn read_trend_again(self: &Arc<Self>) {
        if self.trend_reader.swap(true, Ordering::AcqRel) {
            return;
        }
        let me = self.clone();
        let reader = std::thread::Builder::new()
            .name("tg-trend".into())
            .spawn(move || me.read_trends());
        if reader.is_err() {
            // No thread to read it on: the trend stays as it is, behind.
            self.trend_reader.store(false, Ordering::Release);
        }
    }

    fn read_trends(&self) {
        loop {
            let read = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| self.read_trend()));
            if matches!(read, Ok(true)) {
                continue;
            }
            self.trend_reader.store(false, Ordering::Release);
            // A change made after the last look and before the flag fell
            // found a reader still at work and started none: it is read
            // here. Not after a failed read, which would only fail again.
            let more = read.is_ok()
                && !self.gone.load(Ordering::Relaxed)
                && lock(&self.session).trend_behind();
            if !more || self.trend_reader.swap(true, Ordering::AcqRel) {
                return;
            }
        }
    }

    /// Read the trend again once, where it is behind. False when there is
    /// nothing to read, or no one to read it for.
    fn read_trend(&self) -> bool {
        let gone = || self.gone.load(Ordering::Relaxed);
        if gone() {
            return false;
        }
        // The copy is made under the lock; the reading is not.
        let job = lock(&self.session).trend_job();
        let Some(job) = job else {
            return false;
        };
        let recent = job.recent();
        if gone() {
            return false;
        }
        self.put(|s| s.put_recent(&job, &recent));
        if let Some(whole) = job.whole(&recent, gone) {
            self.put(|s| s.put_trend(&job, whole));
        }
        // Stale, and it is read again on the newest footing; put, and
        // the next look finds nothing behind.
        true
    }

    fn put(&self, f: impl FnOnce(&mut Session) -> bool) {
        let mut s = lock(&self.session);
        if f(&mut s) {
            self.passes.store(s.passes(), Ordering::Relaxed);
        }
    }

    /// The app lets the session go: nothing is read for it any more.
    pub fn let_go(&self) {
        self.gone.store(true, Ordering::Relaxed);
    }

    /// Whether the app has let the session go ([`Self::let_go`]).
    pub fn let_go_of(&self) -> bool {
        self.gone.load(Ordering::Relaxed)
    }

    /// Stop listening and finish the take. Its last hour is closed as a WAV
    /// at once: Stop waited for it to be kept as FLAC, minutes on a tablet
    /// late in an hour. A take that is kept is turned into FLAC afterwards
    /// ([`crate::catalog::keep_as_flac`]); one not kept never is.
    pub fn stop(&self) {
        self.stop.store(true, Ordering::Relaxed);
        *lock(&self.queue) = None;
        for thread in [&self.feeder, &self.worker] {
            if let Some(h) = lock(thread).take() {
                let _ = h.join();
            }
        }
        let (rec, result, unfinished) = {
            let mut s = lock(&self.session);
            let rec = s.stop();
            let unfinished = if rec.is_none() { s.left_unfinished() } else { None };
            (rec, s.result_doc(), unfinished)
        };
        // Its sound could not be written, and its recorder was let go then:
        // the take is mended as one left unfinished is, its record brought up
        // to its sound, its lock and clock log gone, and a test's results
        // kept beside it, before the app keeps it (DECISIONS 79).
        if let Some(dir) = unfinished {
            let _ = crate::catalog::left_behind(&dir, true);
            if let Some(results) = lock(&self.session).kept_test_json() {
                let _ = std::fs::write(dir.join(crate::positions::RESULTS_FILE), results);
            }
        }
        if let Some(rec) = rec {
            // The readings at the end go into the take's session.json, as
            // core's own surfaces keep them there.
            let saved = rec
                .finish(result)
                .map_err(|e| format!("The take could not be finished: {e}"))
                .map(|dir| {
                    // A tablet's wall clock is not kept steadily by network
                    // time, and steps when it is set. A take must not carry
                    // a clock log that a reader would correct its rates
                    // against, so the take stays on the input's own clock
                    // with core's "input clock not corrected" caveat.
                    let _ = std::fs::remove_file(dir.join(tg::take::CLOCK_LOG));
                    // A Positions Test's results stay beside its take, in
                    // the file the desktop app keeps them in.
                    if let Some(results) = lock(&self.session).kept_test_json() {
                        let _ = std::fs::write(dir.join(crate::positions::RESULTS_FILE), results);
                    }
                    dir
                });
            lock(&self.session).finished(saved);
        }
        self.passes
            .store(lock(&self.session).passes(), Ordering::Relaxed);
    }
}

/// The wall clock as it read when the take began, moved on by a steady
/// clock since that counts the tablet's sleep ([`boot_s`]). A microphone's
/// blocks were stamped by the wall clock, which steps when the tablet sets
/// it from the network: the step read as a break, "The sound stopped for
/// 600.0 s" with nothing lost, and the take as long again (DECISIONS 51).
struct Steady {
    wall0: SystemTime,
    boot0: f64,
}

impl Steady {
    fn start() -> Steady {
        Steady {
            wall0: SystemTime::now(),
            boot0: boot_s(),
        }
    }

    fn now(&self) -> SystemTime {
        self.wall0 + Duration::from_secs_f64((boot_s() - self.boot0).max(0.0))
    }
}

/// Seconds on the clock that only goes forward and counts the time the
/// tablet sleeps: CLOCK_BOOTTIME, Android's `SystemClock.elapsedRealtime`.
/// Rust's `Instant` there is CLOCK_MONOTONIC, which stops while it sleeps,
/// so a stall over a sleep would not show as the break it is.
#[cfg(any(target_os = "android", target_os = "linux"))]
fn boot_s() -> f64 {
    let mut t = libc::timespec { tv_sec: 0, tv_nsec: 0 };
    // SAFETY: `t` is a valid timespec for clock_gettime to fill.
    unsafe { libc::clock_gettime(libc::CLOCK_BOOTTIME, &mut t) };
    t.tv_sec as f64 + t.tv_nsec as f64 * 1e-9
}

/// [`boot_s`] where there is no CLOCK_BOOTTIME: the steady clock, from the
/// first time it is asked.
#[cfg(not(any(target_os = "android", target_os = "linux")))]
fn boot_s() -> f64 {
    static FIRST: std::sync::OnceLock<Instant> = std::sync::OnceLock::new();
    FIRST.get_or_init(Instant::now).elapsed().as_secs_f64()
}

impl Drop for Shared {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::Relaxed);
    }
}

/// Play the synthetic watch at its own speed (times `demo.speed`) in
/// blocks of a fiftieth of a second, as core's replay sends a file's.
fn play_demo(shared: &Shared, demo: &Demo, rate: u32, tx: &SyncSender<Event>) {
    let sound = demo_loop(demo, rate, 60.0);
    if sound.is_empty() {
        let _ = tx.send(Event::End);
        return;
    }
    let block = (rate / 50).max(1) as usize;
    let speed = if demo.speed.is_finite() && demo.speed > 0.0 {
        demo.speed
    } else {
        1.0
    };
    let total = (demo.seconds > 0.0).then(|| (demo.seconds * f64::from(rate)) as u64);
    let start = Instant::now();
    let mut due = Duration::ZERO;
    let (mut at, mut sent) = (0usize, 0u64);
    while !shared.stop.load(Ordering::Relaxed) {
        let mut n = block;
        if let Some(total) = total {
            if sent >= total {
                break;
            }
            n = n.min((total - sent) as usize);
        }
        let samples: Vec<f32> = (0..n).map(|i| sound[(at + i) % sound.len()]).collect();
        at = (at + n) % sound.len();
        sent += n as u64;
        due += Duration::from_secs_f64(n as f64 / f64::from(rate) / speed);
        let block = Block {
            samples,
            at: SystemTime::now(),
        };
        if tx.send(Event::Audio(block)).is_err() {
            return;
        }
        if let Some(wait) = due.checked_sub(start.elapsed()) {
            std::thread::sleep(wait);
        }
    }
    let _ = tx.send(Event::End);
}
