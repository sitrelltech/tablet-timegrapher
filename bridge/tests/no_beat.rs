// SPDX-License-Identifier: GPL-3.0-or-later

//! Stop With No Beat (#1934): a microphone's take whose watch has stopped
//! is to stop by itself, as Stop stops it, once no beat has been heard for
//! the minutes set, by core's own rule (`power_reserve`). The bridge says
//! so; the app stops the take.

use std::time::{Duration, SystemTime};

use tgbridge::session::{Config, Session};
use timegrapher_core as tg;

use tg::capture::{Block, Event};
use tg::synth::SynthConfig;

const RATE: u32 = 48_000;
/// The seconds the watch is heard before it stops.
const RUNS_S: f64 = 30.0;

/// A watch heard for [`RUNS_S`], then stopped: its last beat is in the
/// last tenth of a second of it, at 28,800.
fn watch() -> Vec<f32> {
    let cfg = SynthConfig {
        sample_rate: RATE,
        duration_s: RUNS_S,
        bph: 28_800,
        rate_s_per_day: 4.0,
        beat_error_ms: 0.4,
        ..Default::default()
    };
    tg::synth::generate(&cfg, |_| 270.0, |_| 0.0).samples
}

/// A microphone's session, fed as the app feeds one.
struct Mic {
    s: Session,
    fed: u64,
    start: SystemTime,
    /// The quiet's own random numbers, the same on every run.
    seed: u64,
}

impl Mic {
    fn new(cfg: &Config, live_input: bool) -> Mic {
        Mic {
            s: Session::new(cfg, live_input).expect("a session starts"),
            fed: 0,
            start: SystemTime::now(),
            seed: 0x5eed,
        }
    }

    /// The sound's seconds so far.
    fn now(&self) -> f64 {
        self.fed as f64 / f64::from(RATE)
    }

    /// `samples` in tenths of a second, each stamped as a microphone's.
    fn feed(&mut self, samples: &[f32]) {
        for b in samples.chunks((RATE / 10) as usize) {
            self.fed += b.len() as u64;
            self.s.feed(Event::Audio(Block {
                samples: b.to_vec(),
                at: self.start + Duration::from_secs_f64(self.now()),
            }));
        }
    }

    /// The input stalls for `seconds`: its next block comes that much late,
    /// which the session takes as a break, the time lost left out.
    fn stall(&mut self, seconds: f64) {
        self.start += Duration::from_secs_f64(seconds);
    }

    /// A second of a stopped watch on its stand ([`hiss`]).
    fn quiet_second(&mut self) {
        let second = hiss(&mut self.seed);
        self.feed(&second);
    }

    /// Quiet until the take is to stop or `until_s` of sound: the second
    /// of sound it was to stop at, if it was.
    fn quiet_until_due(&mut self, until_s: f64) -> Option<f64> {
        while self.now() < until_s {
            self.quiet_second();
            if self.s.no_beat_due() {
                return Some(self.now());
            }
        }
        None
    }
}

/// A second of a stopped watch on its stand: a faint hiss, 60 dB under
/// full scale, from the random numbers `seed` carries on.
fn hiss(seed: &mut u64) -> Vec<f32> {
    (0..RATE)
        .map(|_| {
            *seed = seed.wrapping_mul(6_364_136_223_846_793_005).wrapping_add(1_442_695_040_888_963_407);
            ((*seed >> 40) as f32 / (1u64 << 24) as f32 - 0.5) * 0.002
        })
        .collect()
}

fn cfg(no_beat_stop_min: Option<u32>) -> Config {
    Config {
        sample_rate: RATE,
        device: "Test Microphone".into(),
        software: "tgbridge test".into(),
        no_beat_stop_min,
        ..Default::default()
    }
}

/// The ten minutes it starts at, core's own (#1934).
fn ten() -> u32 {
    tg::power_reserve::NO_BEAT_STOP_DEFAULT_MIN
}

/// A watch that stops at 30 s: the take is to stop ten minutes of sound
/// after its last beat, not before, and says why in core's words: when its
/// last beat was heard, by the tablet's clock. The bridge stops nothing
/// itself; the app's Stop does.
#[test]
fn a_watch_that_stops_has_its_take_stopped_ten_minutes_after_its_last_beat() {
    assert_eq!(ten(), 10);
    let mut m = Mic::new(&cfg(Some(ten())), true);
    m.feed(&watch());
    assert!(!m.s.no_beat_due(), "not while the watch beats");
    let due = m.quiet_until_due(RUNS_S + 700.0).expect("the take is to stop");
    // Its last beat is in its last tenth of a second; it is read once a
    // second of sound.
    let after = due - RUNS_S;
    assert!((599.9..=601.1).contains(&after), "to stop {after} s after the watch stopped");
    let snap = m.s.snapshot(30.0);
    assert_eq!(snap["state"], "listening", "the app stops it, as its Stop does");
    let said = snap["status"]["no_beat_stop"].as_str().expect("why it is to stop");
    let since = said
        .strip_prefix("Stopped listening. No beat heard since ")
        .and_then(|s| s.strip_suffix('.'))
        .unwrap_or_else(|| panic!("core's words: {said}"));
    // "6 Dec 12:42": the day, the month and the minute.
    let parts: Vec<&str> = since.split(' ').collect();
    assert_eq!(parts.len(), 3, "{since}");
    assert!(parts[0].parse::<u32>().is_ok_and(|d| (1..=31).contains(&d)), "{since}");
    assert_eq!(parts[1].len(), 3, "{since}");
    assert!(parts[2].len() == 5 && parts[2].as_bytes()[2] == b':', "{since}");
    assert_eq!(
        said,
        tg::power_reserve::no_beat_stop_text(Some(since), ten()),
        "core's own sentence"
    );
}

/// A take whose watch is never heard keeps listening: never before a
/// first beat.
#[test]
fn a_take_that_never_heard_a_beat_keeps_listening() {
    let mut m = Mic::new(&cfg(Some(ten())), true);
    assert_eq!(m.quiet_until_due(660.0), None);
    assert!(m.s.snapshot(30.0)["status"]["no_beat_stop"].is_null());
}

/// A break is not silence listened to: a watch heard for 30 s, then the
/// input stalled for eleven minutes and a few quiet seconds as the sound
/// comes back, keeps listening, and goes on reading the watch. The silence
/// is counted from where listening started again, as core's rule has it.
/// Counted from the last beat, the take was to stop as the watch came back.
#[test]
fn a_break_is_not_counted_as_silence() {
    let mut m = Mic::new(&cfg(Some(ten())), true);
    m.feed(&watch());
    m.stall(660.0);
    for _ in 0..5 {
        m.quiet_second();
    }
    m.feed(&watch());
    let snap = m.s.snapshot(30.0);
    assert!(snap["status"]["notices"].as_array().is_some_and(|n| !n.is_empty()), "a break: {}", snap["status"]);
    assert!(!m.s.no_beat_due(), "{}", snap["status"]["no_beat_stop"]);
}

/// Minutes asked under core's least are its least: three asked, ten taken.
#[test]
fn minutes_under_cores_least_are_its_least() {
    let least = *tg::power_reserve::NO_BEAT_STOP_MIN.start();
    let mut m = Mic::new(&cfg(Some(3)), true);
    m.feed(&watch());
    let due = m.quiet_until_due(RUNS_S + 700.0).expect("the take is to stop");
    let after = due - RUNS_S;
    let wanted = f64::from(least) * 60.0;
    assert!((wanted - 0.1..=wanted + 1.1).contains(&after), "{after} s, not 180");
}

/// Off, a take whose watch has stopped keeps listening; switched on as it
/// listens, it is to stop at once, its silence being long enough already.
#[test]
fn switched_on_part_way_it_stops_a_take_already_silent_long_enough() {
    let mut m = Mic::new(&cfg(None), true);
    m.feed(&watch());
    assert_eq!(m.quiet_until_due(RUNS_S + 640.0), None, "off");
    m.s.set_no_beat_stop(Some(ten()));
    m.quiet_second();
    m.quiet_second();
    assert!(m.s.no_beat_due(), "switched on");
}

/// A take with a Positions Test keeps the test's own rules, as on the
/// desktop; a file played, or the demo watch, is never stopped.
#[test]
fn a_positions_test_and_a_file_keep_their_own_rules() {
    let test = Config {
        test_measure_s: Some(60.0),
        ..cfg(Some(ten()))
    };
    let mut m = Mic::new(&test, true);
    m.feed(&watch());
    assert_eq!(m.quiet_until_due(RUNS_S + 640.0), None, "a Positions Test");

    let mut file = Mic::new(&cfg(Some(ten())), false);
    file.feed(&watch());
    assert_eq!(file.quiet_until_due(RUNS_S + 640.0), None, "a file");
}
