// SPDX-License-Identifier: GPL-3.0-or-later

//! A session and what feeds it.
//!
//! Three inputs, one path. A microphone's blocks come from Kotlin through
//! core's [`LiveQueue`], which never waits and counts what it has to drop;
//! a file is replayed by core's own [`replay_file`], as the desktop app
//! replays one; and the demo watch is core's synthetic watch, played at its
//! own speed. Each sends core's [`Event`]s to one worker thread, which
//! hands them to the [`Session`]. A kept take opened again is read whole
//! by core instead, on a thread of its own ([`Shared::take`]).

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

/// The seconds of an opened take's sound kept for the Scope: as many beats
/// as it draws at the slowest rate, and some to spare.
const TAIL_S: f64 = 6.0;
/// How often a take read whole says how far it has got.
const READ_SAID_EVERY: Duration = Duration::from_millis(250);

/// A take read whole was let go, and its read stopped.
struct LetGo;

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

    /// A take read whole has got to `seconds` of its sound.
    fn reached(&mut self, seconds: f64) {
        self.frames = (seconds.max(0.0) * self.rate) as u64;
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
    /// Whether the take is to stop for Stop With No Beat, as the session
    /// last said (#1934): read by the same poll, on screen or off.
    no_beat: AtomicBool,
    worker: Mutex<Option<JoinHandle<()>>>,
    feeder: Mutex<Option<JoinHandle<()>>>,
    /// What went wrong on the worker's thread, if it failed.
    failed: Mutex<Option<String>>,
    pub kind: &'static str,
    pub label: String,
    pub sample_rate: u32,
    /// Whether a thread is reading the trend again ([`Shared::change`]).
    trend_reader: AtomicBool,
    /// Set when the app lets the session go: a trend being read stops.
    gone: AtomicBool,
    /// A kept take opened again: its folder, to read it whole again.
    take_dir: Mutex<Option<std::path::PathBuf>>,
    /// Whether a thread is reading the take whole ([`Shared::read_whole`]).
    reader: AtomicBool,
    /// How many times a read of the take whole said how far it had got once
    /// the take was let go: for a test ([`Shared::read_on_after_let_go`]).
    read_on: AtomicU64,
}

impl Shared {
    fn new(cfg: &Config, live_input: bool, kind: &'static str) -> Result<Arc<Shared>, String> {
        Ok(Arc::new(Shared {
            session: Mutex::new(Session::new(cfg, live_input)?),
            meter: Mutex::new(Meter::new(cfg.sample_rate)),
            queue: Mutex::new(None),
            stop: AtomicBool::new(false),
            passes: AtomicU64::new(0),
            ended: AtomicBool::new(false),
            no_beat: AtomicBool::new(false),
            steady: Steady::start(),
            worker: Mutex::new(None),
            feeder: Mutex::new(None),
            failed: Mutex::new(None),
            kind,
            label: cfg.device.clone(),
            sample_rate: cfg.sample_rate,
            trend_reader: AtomicBool::new(false),
            gone: AtomicBool::new(false),
            take_dir: Mutex::new(None),
            reader: AtomicBool::new(false),
            read_on: AtomicU64::new(0),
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
        shared.spawn_worker(rx, true)?;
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
        shared.spawn_capture(cap)?;
        Ok(shared)
    }

    /// Open a kept take again, read whole as core reads a take
    /// (`take::open_files`, which takes its breaks from the `session.json`
    /// beside its sound), every hour of it, an hour kept as FLAC read as
    /// its FLAC, on a thread of its own, and made the session's
    /// ([`Session::read_whole`]): as the desktop app opens one. It was
    /// heard again through the live analysis, at three or four times its
    /// speed on the tablet, so a take of four hours took over an hour to
    /// open (DECISIONS 105). How far the read has got is the take's length
    /// meanwhile, and letting the take go stops the read.
    ///
    /// The take is read with its own settings, positions and Settle, as it
    /// noted them (DECISIONS 64, 65 and 68), not the bench's.
    pub fn take(cfg: &Config, dir: &Path) -> Result<Arc<Shared>, String> {
        let kept = crate::catalog::read_take(dir)
            .ok_or_else(|| "This folder holds no take: it has no session.json.".to_string())?;
        let Some(first) = kept.sound.first() else {
            return Err("This take was kept without its sound.".to_string());
        };
        let info = tg::audio::info(&tg::audio::kept_path(first).unwrap_or_else(|| first.clone()))
            .map_err(|e| format!("The take's sound could not be read: {e}"))?;
        // A lift angle is the take's own only where it is neither its
        // calibre's nor core's default: those are found again by name.
        let from_calibre = crate::session::resolve(None, None, &kept.calibre, &[]).lift_deg();
        // Its own Settle as it began, where it noted one; a change after is
        // made at its second (DECISIONS 65).
        let settle_s = match kept.settles.first() {
            Some(&(at, s)) if at <= 0.0 => s,
            _ => cfg.settle_s,
        };
        let cfg = Config {
            sample_rate: info.sample_rate,
            // As core's recorder writes a take's sound.
            bits: 16,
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
        let shared = Shared::new(&cfg, false, "take")?;
        *lock(&shared.take_dir) = Some(dir.to_path_buf());
        // A Positions Test kept with it is shown as kept (DECISIONS 76).
        lock(&shared.session).show_kept_test(crate::positions::Kept::in_take(dir));
        shared.spawn_reader(kept);
        Ok(shared)
    }

    /// Read the take `kept` whole on a thread of its own, unless one reads
    /// it already. Not waited for: let go part way, the read stops at its
    /// next look at how far it has got, and core's threads finish the parts
    /// in hand on their own, seconds on the tablet; nothing is made of it
    /// (as a positions table being built, DECISIONS 84).
    fn spawn_reader(self: &Arc<Self>, kept: crate::catalog::Kept) {
        if self.reader.swap(true, Ordering::AcqRel) {
            return;
        }
        lock(&self.session).begin_reading();
        let me = self.clone();
        let spawned = std::thread::Builder::new().name("tg-open".into()).spawn(move || {
            me.read_whole(&kept);
            me.reader.store(false, Ordering::Release);
            // A rate picked after the read's last look and before the flag
            // fell found a reader still at work and started none: it is
            // read here, as the trend is (`read_trends`, DECISIONS 189).
            let again = !me.let_go_already() && lock(&me.session).read_again_pending();
            if again {
                me.spawn_reader(kept);
            }
        });
        if let Err(e) = spawned {
            self.reader.store(false, Ordering::Release);
            lock(&self.session).read_failed(format!("The take could not be opened: {e}"));
            self.ended.store(true, Ordering::Relaxed);
        }
    }

    /// Whether a thread is reading the take whole: for a test to wait on.
    pub fn reading_whole(&self) -> bool {
        self.reader.load(Ordering::Acquire)
    }

    /// How many times a read of the take whole said how far it had got once
    /// the take was let go: once at most, as the read stops there. For a
    /// test, as Stop does not wait for the read (DECISIONS 183).
    #[doc(hidden)]
    pub fn read_on_after_let_go(&self) -> u64 {
        self.read_on.load(Ordering::Relaxed)
    }

    /// Read the take `kept` whole and make it the session's; its last
    /// seconds of sound, for the Scope, read beside it. On the take's own
    /// thread.
    fn read_whole(self: &Arc<Self>, kept: &crate::catalog::Kept) {
        // A beat rate or escapement picked while it was read: read again
        // at it, at once.
        while self.read_whole_once(kept) && !self.let_go_already() {
            lock(&self.session).begin_reading();
        }
    }

    /// Read the take `kept` whole once and make it the session's. True
    /// where it is to be read whole again.
    fn read_whole_once(self: &Arc<Self>, kept: &crate::catalog::Kept) -> bool {
        let settings = lock(&self.session).whole_settings();
        let me = self.clone();
        let files = kept.sound.clone();
        let tail = std::thread::Builder::new()
            .name("tg-tail".into())
            .spawn(move || crate::whole::tail_of(&files, TAIL_S, || me.let_go_already()))
            .ok();
        let mut said = Instant::now();
        let read = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            tg::take::open_files(&kept.sound, None, &settings, |_| Ok(None), |_| Ok(None), |done_s, _| {
                // Let go: the read stops here, and nothing is made of it.
                if self.let_go_already() {
                    self.read_on.fetch_add(1, Ordering::Relaxed);
                    std::panic::resume_unwind(Box::new(LetGo));
                }
                if said.elapsed() >= READ_SAID_EVERY {
                    said = Instant::now();
                    lock(&self.meter).reached(done_s);
                    self.put(|s| s.reading_to(done_s));
                }
            })
        }));
        let tail = tail.and_then(|t| t.join().ok()).flatten();
        match read {
            Ok(Ok(opened)) => {
                {
                    let mut s = lock(&self.session);
                    // Let go or stopped as the read ended: nothing is made of it.
                    if self.let_go_already() {
                        return false;
                    }
                    s.read_whole(opened, kept, &settings.stream, tail);
                    self.passes.store(s.passes(), Ordering::Relaxed);
                }
                // Its trend read here, off the lock, before the take is said
                // to be open: heard again, it was read as the take was.
                while self.read_trend() {}
                let mut s = lock(&self.session);
                if self.let_go_already() {
                    return false;
                }
                s.opened();
                lock(&self.meter).reached(s.duration_s());
                self.passes.store(s.passes(), Ordering::Relaxed);
                self.ended.store(true, Ordering::Relaxed);
                s.read_again_pending()
            }
            Ok(Err(why)) => {
                let mut s = lock(&self.session);
                if self.let_go_already() {
                    return false;
                }
                s.read_failed(format!("The take could not be read: {why}"));
                self.passes.store(s.passes(), Ordering::Relaxed);
                self.ended.store(true, Ordering::Relaxed);
                false
            }
            Err(panic) if panic.is::<LetGo>() => false,
            Err(panic) => {
                let why = panic
                    .downcast_ref::<String>()
                    .cloned()
                    .or_else(|| panic.downcast_ref::<&str>().map(|s| (*s).to_string()))
                    .unwrap_or_else(|| "the take could not be read".to_string());
                *lock(&self.failed) = Some(why);
                self.passes.fetch_add(1, Ordering::Relaxed);
                false
            }
        }
    }

    /// Whether the take is to be read no further: let go, or stopped before
    /// it was open. Once it is open the app has stopped it, as it stops any
    /// take that has ended, and a read again at a rate picked goes on.
    fn let_go_already(&self) -> bool {
        self.gone.load(Ordering::Relaxed)
            || (self.stop.load(Ordering::Relaxed) && !self.ended.load(Ordering::Relaxed))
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
        shared.spawn_worker(rx, false)?;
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

    /// Hand a replay's events to the session on a thread of its own. A
    /// thread that could not be started fails the start, as any other
    /// failure does (DECISIONS 83): the failure was dropped, and the take
    /// stood Listening with nothing heard and nothing said (DECISIONS
    /// 143).
    fn spawn_capture(self: &Arc<Self>, cap: Capture) -> Result<(), String> {
        let me = self.clone();
        let worker = std::thread::Builder::new()
            .name("tg-session".into())
            .spawn(move || {
                me.run(&cap.rx, false);
                // Dropping the capture stops the replay.
                drop(cap);
            })
            .map_err(|e| format!("The take could not be started: {e}"))?;
        *lock(&self.worker) = Some(worker);
        Ok(())
    }

    /// Hand the events from `rx` to the session on a thread of its own; a
    /// thread that could not be started fails the start, as for a replay.
    fn spawn_worker(self: &Arc<Self>, rx: Receiver<Event>, drain: bool) -> Result<(), String> {
        let me = self.clone();
        let worker = std::thread::Builder::new()
            .name("tg-session".into())
            .spawn(move || me.run(&rx, drain))
            .map_err(|e| format!("The take could not be started: {e}"))?;
        *lock(&self.worker) = Some(worker);
        Ok(())
    }

    /// Hand each event to the session until told to stop or the input ends.
    /// With `drain`, the sound still queued at a stop is taken first: a
    /// microphone's last blocks are part of the take.
    fn run(&self, rx: &Receiver<Event>, drain: bool) {
        loop {
            if self.stop.load(Ordering::Relaxed) {
                if drain {
                    while let Ok(ev) = rx.try_recv() {
                        // A session that failed is given nothing more.
                        if !self.give(ev) {
                            break;
                        }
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
                Err(RecvTimeoutError::Disconnected) => {
                    // Stop raises its flag before it closes a microphone's
                    // queue. Closed with the flag down, the input went
                    // without its End: a demo watch or a replay whose thread
                    // failed. The take ends, said as failed, for the app's
                    // poll on screen or off; it stood Listening with no sound
                    // coming (DECISIONS 142).
                    if !self.stop.load(Ordering::Relaxed) {
                        *lock(&self.failed) = Some("The input stopped unexpectedly.".to_string());
                        self.ended.store(true, Ordering::Relaxed);
                        self.passes.fetch_add(1, Ordering::Relaxed);
                    }
                    break;
                }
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
            s.feed(ev);
            // Stored while the session is held, as a change and the trend's
            // read store theirs. Stored after, the count of passes could go
            // back past one the trend's thread had stored meanwhile, and the
            // screen miss what it put until the next block (DECISIONS 146).
            self.passes.store(s.passes(), Ordering::Relaxed);
            self.ended.store(s.ended(), Ordering::Relaxed);
            self.no_beat.store(s.no_beat_due(), Ordering::Relaxed);
        }));
        match fed {
            Ok(()) => true,
            Err(panic) => {
                let why = panic
                    .downcast_ref::<String>()
                    .cloned()
                    .or_else(|| panic.downcast_ref::<&str>().map(|s| (*s).to_string()))
                    .unwrap_or_else(|| "the analysis stopped unexpectedly".to_string());
                *lock(&self.failed) = Some(why);
                // Ended, for the app's poll, which off screen reads only the
                // meter: the take stayed Listening, its microphone held, until
                // the app was looked at (DECISIONS 142).
                self.ended.store(true, Ordering::Relaxed);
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

    /// Passes run, seconds of sound taken in, the level over the last
    /// second, whether the input has ended, and whether the take is to stop
    /// for Stop With No Beat: cheap, for a meter drawn many times a second
    /// and the poll that goes on off screen.
    pub fn meter(&self) -> [f64; 7] {
        let m = lock(&self.meter);
        let (peak, rms, clipped) = m.read();
        let flag = |b: &AtomicBool| if b.load(Ordering::Relaxed) { 1.0 } else { 0.0 };
        [
            self.passes.load(Ordering::Relaxed) as f64,
            m.frames as f64 / m.rate,
            peak,
            rms,
            clipped,
            flag(&self.ended),
            flag(&self.no_beat),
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
        let (behind, again) = {
            let mut s = lock(&self.session);
            f(&mut s);
            self.passes.store(s.passes(), Ordering::Relaxed);
            // A take read whole, at a beat rate or escapement picked since: read
            // whole again, unless a read under way will read it again itself.
            // Only looked at: the read it starts takes it as it begins, and
            // where a reader is still at work, that reader reads it as it
            // ends (DECISIONS 189).
            let again = !s.reading_whole() && s.read_again_pending();
            (s.trend_behind(), again)
        };
        if again {
            let kept = lock(&self.take_dir).as_deref().and_then(crate::catalog::read_take);
            if let Some(kept) = kept {
                self.spawn_reader(kept);
            }
        }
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
        // The flag first: a worker that finds the queue closed with the
        // flag down has lost its input (DECISIONS 142).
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
            self.keep_test_results(&dir);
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
                    self.keep_test_results(&dir);
                    dir
                });
            lock(&self.session).finished(saved);
        }
        self.passes
            .store(lock(&self.session).passes(), Ordering::Relaxed);
    }

    /// A Positions Test's results stay beside its take in `dir`, in the
    /// file the desktop app keeps them in, written whole as it writes them.
    /// A write that fails is said on the status line, as the desktop app
    /// says it, and the take stays kept: it was dropped unsaid, and the
    /// take lost its test (DECISIONS 180). The results are taken first,
    /// so the session is not held through the write.
    fn keep_test_results(&self, dir: &Path) {
        let results = lock(&self.session).kept_test_json();
        let Some(results) = results else {
            return;
        };
        let file = crate::positions::RESULTS_FILE;
        if let Err(e) = tg::library::write_atomic(&dir.join(file), results.as_bytes()) {
            lock(&self.session).results_not_kept(format!("Couldn't write {file}: {e}"));
        }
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

#[cfg(test)]
mod tests {
    use super::*;

    /// The meter the app's poll reads every second, on screen or off, says
    /// a take is to stop for Stop With No Beat (#1934) once its session
    /// says so, from the sound the worker gives it. Given here as the
    /// worker gives it, faster than it could be heard: core's own queue
    /// refuses a microphone that runs ahead of the wall clock.
    #[test]
    fn the_meter_says_a_take_is_to_stop_for_no_beat() {
        let rate = tg::capture::PREFERRED_RATE;
        let cfg = Config {
            sample_rate: rate,
            device: "Test Microphone".into(),
            no_beat_stop_min: Some(tg::power_reserve::NO_BEAT_STOP_DEFAULT_MIN),
            ..Config::default()
        };
        let shared = Shared::microphone(&cfg).expect("a microphone's session starts");
        let start = std::time::SystemTime::now();
        let mut fed = 0u64;
        let mut give = |samples: &[f32]| {
            for b in samples.chunks((rate / 10) as usize) {
                fed += b.len() as u64;
                let at = start + Duration::from_secs_f64(fed as f64 / f64::from(rate));
                assert!(shared.give(Event::Audio(Block { samples: b.to_vec(), at })));
            }
        };
        // A watch heard for 30 s, then the faint hiss of one stopped.
        let watch = tg::synth::generate(
            &tg::synth::SynthConfig {
                sample_rate: rate,
                duration_s: 30.0,
                bph: 28_800,
                ..Default::default()
            },
            |_| 270.0,
            |_| 0.0,
        );
        give(&watch.samples);
        let mut seed = 0x5eed_u64;
        let mut hiss = |seconds: u32| -> Vec<f32> {
            (0..rate * seconds)
                .map(|_| {
                    seed = seed.wrapping_mul(6_364_136_223_846_793_005).wrapping_add(1_442_695_040_888_963_407);
                    ((seed >> 40) as f32 / (1u64 << 24) as f32 - 0.5) * 0.002
                })
                .collect()
        };
        give(&hiss(590));
        assert_eq!(shared.meter()[6], 0.0, "nine minutes and fifty seconds after its last beat");
        give(&hiss(15));
        assert_eq!(shared.meter()[6], 1.0, "ten minutes after");
        shared.stop();
    }

    /// An input gone without its End (a demo watch's or a replay's thread
    /// that failed) ends the take as failed, as the meter the app's poll
    /// reads off screen says: the take stood Listening with no sound
    /// coming, and nothing was said (DECISIONS 142). A microphone's Stop
    /// is no failure.
    #[test]
    fn an_input_gone_without_its_end_ends_the_take_as_failed() {
        let cfg = Config::default();
        let shared = Shared::new(&cfg, false, "demo").expect("a session starts");
        let (tx, rx) = sync_channel::<Event>(4);
        drop(tx);
        shared.spawn_worker(rx, false).expect("the worker starts");
        let worker = lock(&shared.worker).take().expect("a worker");
        worker.join().expect("the worker ends");
        assert_eq!(shared.meter()[5], 1.0, "ended, for the poll off screen");
        assert!(shared.failed().is_some(), "and said why");

        // A microphone's Stop closes its queue too, with the flag up first.
        // The worker is to see that close in its receive: a block taken in,
        // and a wait of one receive more, put it back there before Stop.
        let mic = Shared::microphone(&cfg).expect("a microphone's session starts");
        mic.push(vec![0.0; (cfg.sample_rate / 10) as usize]);
        let until = std::time::Instant::now() + Duration::from_secs(10);
        while mic.meter()[1] == 0.0 {
            assert!(std::time::Instant::now() < until, "the worker took the block in");
            std::thread::sleep(Duration::from_millis(5));
        }
        std::thread::sleep(WAIT);
        mic.stop();
        assert_eq!(mic.failed(), None, "a microphone's Stop is no failure");
    }
}
