// SPDX-License-Identifier: GPL-3.0-or-later

//! The trend read again after a change to what its readings rest on
//! (Average Over, the beat rate, the lift angle, the calibre, the input's
//! clock): never under the session's lock, where a long take's read held
//! up the listening, the screen and Stop, and only at the seconds a trend
//! kept while listening holds.

use std::time::{Duration, Instant, SystemTime};

use serde_json::Value;
use tgbridge::session::{Config, Session};
use tgbridge::sources::{demo_loop, lock, Demo, Shared};
use timegrapher_core as tg;

use tg::capture::{Block, Event};

const RATE: u32 = 48_000;

/// Feed `seconds` of the demo watch, played round and round from `at`
/// samples into it, in blocks of a fiftieth of a second.
fn feed(s: &mut Session, round: &[f32], at: &mut usize, seconds: f64) {
    let mut left = (seconds * f64::from(RATE)).round() as usize;
    let block = (RATE / 50) as usize;
    while left > 0 {
        let n = block.min(left);
        let samples: Vec<f32> = (0..n).map(|i| round[(*at + i) % round.len()]).collect();
        *at += n;
        left -= n;
        s.feed(Event::Audio(Block {
            samples,
            at: SystemTime::now(),
        }));
    }
}

fn times(snap: &Value) -> Vec<f64> {
    let t = snap["trend"]["t_s"].as_array().expect("the trend's times");
    t.iter().map(|v| v.as_f64().expect("a time")).collect()
}

fn rate_at(snap: &Value, t: f64) -> f64 {
    let i = times(snap).iter().position(|&x| x == t).unwrap_or_else(|| panic!("no reading at {t} s"));
    snap["trend"]["rate"][i].as_f64().unwrap_or_else(|| panic!("no rate at {t} s"))
}

fn listening(average_s: f64) -> (Session, Vec<f32>) {
    let cfg = Config {
        sample_rate: RATE,
        average_s,
        ..Default::default()
    };
    let round = demo_loop(&Demo::default(), RATE, 60.0);
    (Session::new(&cfg, false).expect("a session starts"), round)
}

/// A clock correction typed again as it stands ("12", then "12.") reads
/// nothing again: the trend stays as read. It was read again each time
/// (DECISIONS 63); a new correction still is.
#[test]
fn the_same_clock_correction_again_reads_nothing_again() {
    let (mut s, round) = listening(2.0);
    let mut at = 0;
    feed(&mut s, &round, &mut at, 60.0);
    s.set_clock_ppm(Some(12.0));
    assert!(s.trend_behind(), "a new correction reads the trend again");
    s.read_trend_now();
    assert!(!s.trend_behind());
    s.set_clock_ppm(Some(12.0));
    assert!(!s.trend_behind(), "the same correction again reads nothing again");
    assert!(s.trend_job().is_none());
    s.set_clock_ppm(Some(-3.0));
    assert!(s.trend_behind());
}

/// The beat rate, lift angle or calibre picked again as it stands reads
/// nothing again, as a clock correction does (DECISIONS 63). Each read the
/// trend and the take's table again, and wrote the take's session.json
/// again (DECISIONS 141); a new pick still reads it again.
#[test]
fn the_same_rate_lift_or_calibre_again_reads_nothing_again() {
    let (mut s, round) = listening(2.0);
    let mut at = 0;
    feed(&mut s, &round, &mut at, 60.0);
    let picked = |s: &mut Session, what: &str, pick: &dyn Fn(&mut Session)| {
        pick(s);
        assert!(s.trend_behind(), "a new {what} reads the trend again");
        s.read_trend_now();
        assert!(!s.trend_behind());
        pick(s);
        assert!(!s.trend_behind(), "the same {what} again reads nothing again");
        assert!(s.trend_job().is_none());
    };
    picked(&mut s, "beat rate", &|s| s.set_bph(Some(28_800)));
    picked(&mut s, "lift angle", &|s| s.set_lift(Some(50.0)));
    picked(&mut s, "calibre", &|s| s.set_calibre("ETA 2824-2"));
    s.set_bph(Some(21_600));
    assert!(s.trend_behind());
}

/// A change of Average Over reads the cards again at once and leaves the
/// trend as it is, behind; the trend is read again from a copy while the
/// take goes on, and put in place with the readings heard since after it.
#[test]
fn a_change_of_average_over_reads_the_trend_again_from_a_copy() {
    let (mut s, round) = listening(2.0);
    let mut at = 0;
    feed(&mut s, &round, &mut at, 150.0);
    let before = s.snapshot(30.0);
    assert_eq!(before["trend"]["behind"], false);
    assert!(s.trend_job().is_none(), "nothing to read again");

    s.set_average(10.0);
    let changed = s.snapshot(30.0);
    assert_eq!(changed["average_s"], 10.0);
    assert_eq!(changed["reading"]["span_s"].as_f64().map(f64::round), Some(10.0), "the cards at once");
    assert_eq!(changed["trend"]["behind"], true);
    assert_eq!(times(&changed), times(&before), "the trend on show stays until it is read again");
    assert!(changed["passes"].as_u64() > before["passes"].as_u64(), "the screen is drawn again");

    // The take goes on while the copy is read.
    let job = s.trend_job().expect("the trend is behind");
    feed(&mut s, &round, &mut at, 20.0);
    let recent = job.recent();
    let whole = job.whole(&recent, || false).expect("read to the end");
    assert!(s.put_recent(&job, &recent));
    assert!(s.put_trend(&job, whole));

    let after = s.snapshot(30.0);
    assert_eq!(after["trend"]["behind"], false);
    assert!(s.trend_job().is_none());
    let t = times(&after);
    assert!(t.windows(2).all(|w| w[1] > w[0]), "each time once, in order: {t:?}");
    assert!(*t.last().unwrap() > 165.0, "the readings heard since are kept: {:?}", t.last());
    assert_eq!(t[0], 1.0, "from the take's first second");
    // Each is the reading over the new Average Over, as core gives it
    // there, and no longer the one over the old.
    for at_s in [60.0, 100.0, 140.0] {
        let now = rate_at(&after, at_s);
        let ten = s.reading_over(at_s, 10.0)["reading"]["rate_s_per_day"].as_f64().unwrap();
        assert!((now - ten).abs() < 1e-9, "at {at_s} s: {now} against core's {ten}");
        assert!((now - rate_at(&before, at_s)).abs() > 1e-9, "at {at_s} s: still the 2 s reading");
    }
    // The sparklines hold the last minute, a reading a second.
    let spark = after["spark"]["t_s"].as_array().unwrap();
    let (first, last) = (spark[0].as_f64().unwrap(), spark[spark.len() - 1].as_f64().unwrap());
    assert!(last - first <= 60.0 && spark.len() >= 55, "{first} to {last}, {} readings", spark.len());
    assert_eq!(last, *t.last().unwrap(), "both end at the newest reading");
}

/// A change made while an older one is being read drops that read: none of
/// it is put, and the trend is read again on the newest footing.
#[test]
fn a_newer_change_drops_the_read_in_hand() {
    let (mut s, round) = listening(2.0);
    let mut at = 0;
    feed(&mut s, &round, &mut at, 90.0);
    let before = s.snapshot(30.0);
    s.set_average(10.0);
    let job = s.trend_job().expect("the trend is behind");
    let recent = job.recent();
    assert!(!job.stale());
    s.set_average(20.0);
    assert!(job.stale());
    assert!(job.whole(&recent, || false).is_none(), "a stale read stops");
    assert!(!s.put_recent(&job, &recent), "and nothing of it is put");
    let held = s.snapshot(30.0);
    assert_eq!(times(&held), times(&before));
    assert_eq!(rate_at(&held, 60.0), rate_at(&before, 60.0));
    assert_eq!(held["trend"]["behind"], true);

    s.read_trend_now();
    let after = s.snapshot(30.0);
    assert_eq!(after["trend"]["behind"], false);
    let twenty = s.reading_over(60.0, 20.0)["reading"]["rate_s_per_day"].as_f64().unwrap();
    assert!((rate_at(&after, 60.0) - twenty).abs() < 1e-9);
    // A read no one waits for stops too.
    s.set_average(4.0);
    let job = s.trend_job().unwrap();
    assert!(job.whole(&job.recent(), || true).is_none());
}

/// A take longer than the trend has points is read again at the seconds
/// the trend kept while listening, not at every second heard: the same
/// times, a step apart, however long the take.
#[test]
fn a_long_take_is_read_again_at_the_seconds_its_trend_keeps() {
    let (mut s, round) = listening(10.0);
    let mut at = 0;
    feed(&mut s, &round, &mut at, 780.0);
    let before = times(&s.snapshot(30.0));
    assert!(before.len() < 600, "{} points kept of 780 s", before.len());
    assert_eq!(before[2] - before[1], 2.0, "a step of 2 s past 599 points");

    s.set_average(4.0);
    s.read_trend_now();
    let after = s.snapshot(30.0);
    assert_eq!(times(&after), before, "the seconds the trend held");
    let four = s.reading_over(400.0, 4.0)["reading"]["rate_s_per_day"].as_f64().unwrap();
    assert!((rate_at(&after, 400.0) - four).abs() < 1e-9);

    // Stopped, the trend ends at the figure the cards stand on, as at Stop.
    let _ = s.stop();
    let stopped = s.snapshot(30.0);
    s.set_average(20.0);
    s.read_trend_now();
    let again = s.snapshot(30.0);
    assert_eq!(again["state"], "stopped");
    assert_eq!(again["trend"]["behind"], false);
    let (was, now) = (times(&stopped), times(&again));
    assert_eq!(now.last(), was.last(), "it ends where the take's reading does");
    assert!(now.len() < 600 && now.windows(2).all(|w| w[1] > w[0]));
    let end = again["reading"]["time_s"].as_f64().unwrap();
    assert_eq!(*now.last().unwrap(), end);
    let i = now.len() - 1;
    assert_eq!(again["trend"]["rate"][i], again["reading"]["rate_s_per_day"]);
}

/// A long take's trend read again goes on at the step it had reached: the
/// readings heard after the change are kept as far apart as those before.
/// It began again at a second, and they were kept a second apart until the
/// step had doubled back (DECISIONS 140).
#[test]
fn a_long_take_read_again_keeps_its_trends_step() {
    let (mut s, round) = listening(10.0);
    let mut at = 0;
    feed(&mut s, &round, &mut at, 780.0);
    let before = times(&s.snapshot(30.0));
    assert_eq!(before[2] - before[1], 2.0, "a step of 2 s past 599 points");

    s.set_average(4.0);
    s.read_trend_now();
    feed(&mut s, &round, &mut at, 60.0);
    let t = times(&s.snapshot(30.0));
    // The newest is given after the points kept, wherever it falls.
    let since: Vec<f64> = t[..t.len() - 1].iter().copied().filter(|&x| x > 780.0).collect();
    assert!(since.len() >= 20, "kept since the change: {since:?}");
    for w in since.windows(2) {
        assert_eq!(w[1] - w[0], 2.0, "kept a step apart since the change: {since:?}");
    }
}

/// A move to another microphone that sets the take's clock correction
/// aside reads its trend again, as any change of what the readings rest on
/// does. The cards were read again at once, but nothing started the trend's
/// reading: the Charts kept the readings on the old correction, and said
/// they were being read again, until some later change (DECISIONS 74).
#[test]
fn a_move_that_sets_the_correction_aside_reads_the_trend_again() {
    let cfg = Config {
        average_s: 2.0,
        clock_ppm: Some(12.0),
        ..Default::default()
    };
    let demo = Demo {
        speed: 20.0,
        ..Default::default()
    };
    let shared = Shared::demo(&cfg, &demo).expect("the demo watch starts");
    let wait_for = |what: &str, done: &dyn Fn() -> bool| {
        let started = Instant::now();
        while !done() {
            assert!(started.elapsed() < Duration::from_secs(30), "never: {what}");
            std::thread::sleep(Duration::from_millis(20));
        }
    };
    wait_for("30 s heard", &|| lock(&shared.session).duration_s() > 30.0);
    shared.reroute("Built-In Microphone (bottom)", false, false);
    assert!(lock(&shared.session).snapshot(30.0)["clock_ppm"].is_null(), "the correction set aside");
    wait_for("the trend read again", &|| {
        !shared.reading_trend() && lock(&shared.session).snapshot(30.0)["trend"]["behind"] == false
    });
    shared.stop();
}

/// Through the session's own threads: a change of Average Over comes back
/// at once while the watch is heard, the trend follows on a thread of its
/// own, and Stop never waits on it.
#[test]
fn listening_and_stop_never_wait_on_the_trend() {
    let cfg = Config {
        average_s: 2.0,
        ..Default::default()
    };
    let demo = Demo {
        speed: 20.0,
        ..Default::default()
    };
    let shared = Shared::demo(&cfg, &demo).expect("the demo watch starts");
    let wait_for = |what: &str, done: &dyn Fn() -> bool| {
        let started = Instant::now();
        while !done() {
            assert!(started.elapsed() < Duration::from_secs(120), "never: {what}");
            std::thread::sleep(Duration::from_millis(20));
        }
    };
    let heard = || lock(&shared.session).duration_s();
    wait_for("200 s heard", &|| heard() > 200.0);

    let passes = shared.meter()[0];
    shared.change(|s| s.set_average(10.0));
    assert!(shared.meter()[0] > passes, "the screen is told at once");
    assert_eq!(lock(&shared.session).snapshot(30.0)["average_s"], 10.0);
    wait_for("the trend read again", &|| {
        !shared.reading_trend() && lock(&shared.session).snapshot(30.0)["trend"]["behind"] == false
    });
    let now = heard();
    let snap = lock(&shared.session).snapshot(30.0);
    let t = times(&snap);
    assert!(t.windows(2).all(|w| w[1] > w[0]));
    assert!(now - t.last().unwrap() < 30.0, "it runs on to the newest reading: {:?} of {now}", t.last());
    assert!(snap["strip"]["breaks"].as_array().unwrap().is_empty(), "no sound was lost to it");

    // A change, then Stop straight after: the take stops and its trend
    // is read again all the same.
    shared.change(|s| s.set_average(30.0));
    shared.stop();
    assert_eq!(lock(&shared.session).snapshot(30.0)["state"], "stopped");
    wait_for("the stopped take's trend read again", &|| {
        !shared.reading_trend() && lock(&shared.session).snapshot(30.0)["trend"]["behind"] == false
    });
    // And once more on the stopped take.
    shared.change(|s| s.set_average(4.0));
    wait_for("read again once stopped", &|| {
        !shared.reading_trend() && lock(&shared.session).snapshot(30.0)["trend"]["behind"] == false
    });
    let stopped = lock(&shared.session).snapshot(30.0);
    assert_eq!(stopped["average_s"], 4.0);
    assert_eq!(times(&stopped).last().copied(), stopped["reading"]["time_s"].as_f64());
    shared.let_go();
}
