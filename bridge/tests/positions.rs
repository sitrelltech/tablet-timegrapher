// SPDX-License-Identifier: GPL-3.0-or-later

//! The Positions Test and a take's own positions table, against core's
//! reading of the same sound as a file.
//!
//! The reference is what `timegrapher session` reads: core's file-side
//! beats of the whole take (`stream::analyze_samples`) with each
//! position's stretch read by `session::measure_reading`, and a take's
//! table by `session::positions_table`. The bridge hears the same sound
//! block by block, as a microphone gives it.

mod common;

use std::time::SystemTime;

use serde_json::Value;
use tgbridge::positions::{self, ORDER};
use tgbridge::session::{Config, Session};
use timegrapher_core as tg;

use tg::capture::{Block, Event};
use tg::session::{self as reading, Position};
use tg::synth::SynthConfig;

const RATE: u32 = 48_000;
const SETTLE_S: f64 = 5.0;
const MEASURE_S: f64 = 20.0;

/// The watch in each position of the test's order: rate (s/d), amplitude
/// (degrees) and beat error (ms). Flat positions swing wider, as a watch
/// does.
const WATCH: [(f64, f64, f64); 6] = [
    (6.0, 285.0, 0.30),
    (9.0, 280.0, 0.35),
    (-4.0, 252.0, 0.45),
    (14.0, 256.0, 0.20),
    (-11.0, 248.0, 0.50),
    (2.0, 258.0, 0.25),
];

fn watch(seconds: f64, (rate, amplitude, beat_error): (f64, f64, f64)) -> Vec<f32> {
    let cfg = SynthConfig {
        duration_s: seconds,
        bph: 28_800,
        rate_s_per_day: rate,
        beat_error_ms: beat_error,
        sample_rate: RATE,
        ..Default::default()
    };
    tg::synth::generate(&cfg, |_| amplitude, |_| 0.0).samples
}

/// Feed `samples` in blocks of a fiftieth of a second, keeping what was fed.
fn feed(s: &mut Session, samples: &[f32], fed: &mut Vec<f32>) {
    for block in samples.chunks((RATE / 50) as usize) {
        s.feed(Event::Audio(Block {
            samples: block.to_vec(),
            at: SystemTime::now(),
        }));
    }
    fed.extend_from_slice(samples);
}

fn num(v: &Value) -> f64 {
    v.as_f64().unwrap_or_else(|| panic!("a number, not {v}"))
}

fn text(v: &Value) -> &str {
    v.as_str().unwrap_or_else(|| panic!("text, not {v}"))
}

fn phase(s: &Session) -> String {
    text(&s.snapshot(30.0)["test"]["phase"]).to_string()
}

/// Lead the watch through a whole test: each position's sound until it is
/// measured, a wait of `wait_s` before the next is started, as a
/// watchmaker turning the watch. Gives the session and all the sound fed.
fn run_test(wait_s: f64) -> (Session, Vec<f32>) {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        test_measure_s: Some(MEASURE_S),
        // The test starts dial up whatever the card showed.
        position: "CR".into(),
        ..Default::default()
    };
    run_test_of(&cfg, &WATCH, wait_s)
}

/// [`run_test`] with the session's settings and the watch in each position.
fn run_test_of(cfg: &Config, watch_in: &[(f64, f64, f64); 6], wait_s: f64) -> (Session, Vec<f32>) {
    let mut s = Session::new(cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    let second = RATE as usize;
    for (i, figures) in watch_in.iter().enumerate() {
        let sound = watch(SETTLE_S + MEASURE_S + wait_s + 20.0, *figures);
        let mut at = 0;
        // This position until it is measured.
        while phase(&s) != "turn" && !s.ended() {
            assert!(at + second <= sound.len(), "position {i} was never measured");
            feed(&mut s, &sound[at..at + second], &mut fed);
            at += second;
        }
        if i + 1 == watch_in.len() {
            // The last: the test ends by itself once it is read.
            while !s.ended() {
                assert!(at + second <= sound.len(), "the test never ended");
                feed(&mut s, &sound[at..at + second], &mut fed);
                at += second;
            }
            break;
        }
        // The watch waits to be turned, then the next is started.
        let wait = (wait_s * f64::from(RATE)) as usize;
        feed(&mut s, &sound[at..at + wait], &mut fed);
        s.test_action("next");
    }
    (s, fed)
}

/// A whole test: each position's row is core's own reading of that
/// stretch of the take read as a file, the summary rows are core's
/// indices over them, and the take's `session.json` follows the test.
#[test]
fn a_positions_test_reads_each_position_as_core_reads_the_take() {
    let (mut s, fed) = run_test(2.0);
    assert!(s.ended(), "the test ended by itself");
    let before_stop = s.positions_doc();
    assert_eq!(before_stop["kind"], "test");
    assert_eq!(before_stop["running"], false, "finished once the sixth is read");
    let _ = s.stop();
    let snap = s.snapshot(30.0);
    let doc = s.positions_doc();
    let test = &snap["test"];
    assert_eq!(test["whole"], true);
    assert_eq!(test["phase"], "finished");

    // The stretches the test measured: six, each after its settle, in the
    // test's order.
    let measured: Vec<(f64, f64)> = test["measured"]
        .as_array()
        .expect("measured stretches")
        .iter()
        .map(|m| (num(&m[0]), num(&m[1])))
        .collect();
    assert_eq!(measured.len(), 6, "{measured:?}");
    for (from, to) in &measured {
        assert!((to - from - MEASURE_S).abs() < 1e-6, "{from}..{to}");
    }
    assert!((measured[0].0 - SETTLE_S).abs() < 1e-6, "the opening settle: {measured:?}");

    // Core's reading of the same take as a file.
    let log = tg::stream::analyze_samples(&fed, RATE, &tg::stream::StreamConfig::default());
    let cuts = tg::breaks::with_jumps(Vec::new(), &log.jumps);
    let rows = doc["rows"].as_array().expect("rows");
    assert_eq!(rows.len(), 6);
    let mut figures = Vec::new();
    println!("position | set | core, the take as a file | bridge, heard live");
    for (i, row) in rows.iter().enumerate() {
        let p = ORDER[i];
        assert_eq!(row["code"], p.common());
        assert_eq!(row["label"], p.display_label());
        assert_eq!(row["state"], "read", "{row}");
        let (from, to) = measured[i];
        let mut m = reading::measure_reading(&log, None, &cuts, &[], (from, to), &measured);
        m.judge_lock(None, &log);
        let core = (
            m.rate_s_per_day.expect("core reads a rate"),
            m.amplitude_deg.expect("core reads an amplitude"),
            m.beat_error().expect("core reads a beat error"),
        );
        let v = &row["values"];
        let bridge = (num(&v["rate"]), num(&v["amplitude"]), num(&v["beat_error"]));
        let set = WATCH[i];
        println!(
            "{} | {:+.1} s/d {:.0}° {:.2} ms | {:+.3} s/d {:.2}° {:.3} ms | {:+.3} s/d {:.2}° {:.3} ms | {} | {} | {}",
            p.common(), set.0, set.1, set.2, core.0, core.1, core.2, bridge.0, bridge.1, bridge.2,
            text(&row["rate"]), text(&row["amplitude"]), text(&row["beat_error"]),
        );
        // Heard live against the take read as a file.
        assert!((bridge.0 - core.0).abs() < 0.3, "{} rate {} against {}", p.common(), bridge.0, core.0);
        assert!((bridge.1 - core.1).abs() < 1.5, "{} amplitude {} against {}", p.common(), bridge.1, core.1);
        assert!((bridge.2 - core.2).abs() < 0.03, "{} beat error {} against {}", p.common(), bridge.2, core.2);
        // And both against the watch synthesised.
        assert!((bridge.0 - set.0).abs() < 1.5, "{} rate {} for {}", p.common(), bridge.0, set.0);
        assert!((bridge.1 - set.1).abs() < 5.0, "{} amplitude {} for {}", p.common(), bridge.1, set.1);
        assert!((bridge.2 - set.2).abs() < 0.08, "{} beat error {} for {}", p.common(), bridge.2, set.2);
        figures.push(reading::sourced(p, &m));
    }

    // The summary rows are core's indices: here over core's file-side
    // figures, so each is within the rows' own agreement.
    let ix = reading::sourced_indices_over(None, &figures, &ORDER);
    let figure = |v: &Value| -> f64 {
        text(v).replace('\u{2212}', "-").parse().unwrap_or_else(|_| panic!("a figure: {v}"))
    };
    let average = &doc["average"];
    assert_eq!(average["label"], "Average");
    assert!((figure(&average["rate"]) - ix.x.expect("a mean rate")).abs() < 0.3, "{average}");
    assert!((figure(&average["amplitude"]) - ix.amplitude_mean.expect("a mean")).abs() < 1.5);
    let largest = &doc["largest"];
    assert_eq!(largest["label"], "Largest Difference");
    assert!((figure(&largest["rate"]) - ix.d_rate.expect("a spread")).abs() < 0.5, "{largest}");
    let facts: Vec<&str> = doc["facts"].as_array().expect("facts").iter().map(text).collect();
    assert!(
        facts.iter().any(|f| f.starts_with("Vertical less horizontal: ") && f.ends_with("° in amplitude.")),
        "{facts:?}"
    );
    assert!(facts.iter().any(|f| f.starts_with("Largest beat error: ")), "{facts:?}");
    // From Average is each rate less the Average, as the table writes both.
    let from_first = figure(&rows[0]["from_average"]);
    let rate_first = num(&rows[0]["values"]["rate"]);
    assert!((from_first - (rate_first - figure(&average["rate"]))).abs() < 0.11, "{}", rows[0]);

    // Core's position lines for the pane's chart: a lane a position.
    let lines = doc["lines"].as_array().expect("lines");
    assert_eq!(lines.len(), 3, "rate, amplitude and beat error");
    assert_eq!(lines[0]["title"], "Rate");
    assert_eq!(lines[0]["lanes"].as_array().map(Vec::len), Some(6));
    assert_eq!(lines[0]["bars"].as_array().map(Vec::len), Some(6));

    // The strip's marks: every settle, and the waits between positions.
    let unused = test["unused"].as_array().expect("unused");
    let settles = unused.iter().filter(|u| u["label"] == positions::SETTLING).count();
    let waits = unused.iter().filter(|u| u["label"] == positions::NOT_USED).count();
    assert_eq!(settles, 6, "{unused:?}");
    assert!(waits >= 5, "{unused:?}");

    // The take's own marks follow the test: six stretches in its order. A
    // strip is sent the marks it can show; one as long as the take, all.
    let whole = s.snapshot(1.0e9);
    let moves = whole["strip"]["moves"].as_array().expect("moves");
    let codes: Vec<&str> = moves.iter().map(|m| text(&m["code"])).collect();
    assert_eq!(codes, ["DU", "DD", "CD", "CL", "CU", "CR"]);

    // The report is core's own text, with the table's positions.
    let report = s.positions_report("text");
    assert!(report.contains("Positions Test"), "{report}");
    assert!(report.contains("Crown Down (CD, 9H)") && report.contains("Largest Difference"), "{report}");
    let tsv = s.positions_report("tsv");
    assert!(tsv.contains("Position\tRate (s/d)\t"), "{tsv}");
    println!("{report}");
}

/// Stopped part way, the test keeps the positions it measured; a
/// measurement started again, a pause and a position picked by hand are
/// each handled as the desktop app handles them.
#[test]
fn a_test_stopped_part_way_keeps_what_it_measured() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        test_measure_s: Some(MEASURE_S),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    let second = RATE as usize;
    let sound = watch(120.0, WATCH[0]);
    let mut at = 0;
    let mut hear = |s: &mut Session, seconds: usize, fed: &mut Vec<f32>| {
        feed(s, &sound[at..at + seconds * second], fed);
        at += seconds * second;
    };

    // The opening settle: the cards wait, and the pane says so.
    hear(&mut s, 2, &mut fed);
    let snap = s.snapshot(30.0);
    assert_eq!(snap["test"]["phase"], "settling");
    assert_eq!(snap["position"]["code"], "DU");
    assert!(text(&snap["cards"]["unheard"]["title"]).starts_with("Settling"), "{}", snap["cards"]["unheard"]);
    let doc = s.positions_doc();
    assert_eq!(doc["banner"]["title"], "Dial Up (DU, 1 of 6)");
    assert_eq!(doc["banner"]["first"]["label"], "Pause");
    assert_eq!(doc["banner"]["restart"]["label"], "Restart DU Measurement");
    assert_eq!(doc["rows"][0]["status"], "Settling…");

    // A position picked on the card while the test runs is not taken.
    s.set_position("CU");
    assert_eq!(s.snapshot(30.0)["position"]["code"], "DU");

    // Measuring; then a knock: the measurement is started again.
    hear(&mut s, 8, &mut fed);
    assert_eq!(phase(&s), "measuring");
    s.test_action("redo");
    assert_eq!(phase(&s), "settling");
    // Paused part way, then resumed: settled and measured from the start.
    hear(&mut s, 8, &mut fed);
    assert_eq!(phase(&s), "measuring");
    s.test_action("pause");
    assert_eq!(phase(&s), "paused");
    assert_eq!(s.positions_doc()["banner"]["first"]["label"], "Resume");
    hear(&mut s, 3, &mut fed);
    s.test_action("resume");
    hear(&mut s, 5 + 20 + 1, &mut fed);
    assert_eq!(phase(&s), "turn");
    let doc = s.positions_doc();
    assert_eq!(doc["banner"]["title"], "Next: Dial Down (DD)");
    assert_eq!(doc["banner"]["first"]["label"], "Start DD Measurement");
    assert_eq!(doc["rows"][0]["state"], "read", "{}", doc["rows"][0]);

    // On to Dial Down, stopped while it is measured.
    s.test_action("next");
    assert_eq!(s.snapshot(30.0)["position"]["code"], "DD");
    hear(&mut s, 5 + 14, &mut fed);
    let doc = s.positions_doc();
    // Ten seconds measured: the row under way shows its figures so far.
    assert_eq!(doc["rows"][1]["state"], "live", "{}", doc["rows"][1]);
    assert_eq!(s.snapshot(30.0)["test"]["stop_text"], "The 1 position measured so far is kept.");
    let _ = s.stop();
    let snap = s.snapshot(30.0);
    let doc = s.positions_doc();
    assert_eq!(snap["test"]["running"], false);
    assert_eq!(snap["test"]["whole"], false);
    assert_eq!(doc["read"], 1, "only Dial Up was measured");
    assert!(doc["average"].is_null(), "no Average of one position");
    assert_eq!(doc["rows"][1]["state"], "todo");

    // The one position against core's reading of the take as a file.
    let measured = &snap["test"]["measured"];
    assert_eq!(measured.as_array().map(Vec::len), Some(1));
    let (from, to) = (num(&measured[0][0]), num(&measured[0][1]));
    assert!((from - (2.0 + 8.0 + 8.0 + 3.0 + SETTLE_S)).abs() < 1e-6, "from {from}");
    let log = tg::stream::analyze_samples(&fed, RATE, &tg::stream::StreamConfig::default());
    let cuts = tg::breaks::with_jumps(Vec::new(), &log.jumps);
    let m = reading::measure_reading(&log, None, &cuts, &[], (from, to), &[]);
    let v = &doc["rows"][0]["values"];
    assert!((num(&v["rate"]) - m.rate_s_per_day.expect("a rate")).abs() < 0.3);
    assert!((num(&v["amplitude"]) - m.amplitude_deg.expect("an amplitude")).abs() < 1.5);

    // The time not used: the settle given up, the pause, and the wait.
    let labels: Vec<&str> = snap["test"]["unused"]
        .as_array()
        .expect("unused")
        .iter()
        .map(|u| text(&u["label"]))
        .collect();
    assert!(labels.iter().filter(|l| **l == positions::NOT_USED).count() >= 3, "{labels:?}");
    assert!(labels.iter().filter(|l| **l == positions::SETTLING).count() >= 4, "{labels:?}");
}

/// Sound lost while a position is measured (a dropout of the microphone)
/// measures it again, from a settle, as Restart does, so each position gets
/// its measure of sound. The time lost used the window up, and the
/// position was read from what was left (DECISIONS 81).
#[test]
fn sound_lost_while_measuring_measures_the_position_again() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        test_measure_s: Some(MEASURE_S),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    let sound = watch(SETTLE_S + MEASURE_S + 30.0, WATCH[0]);
    let second = RATE as usize;
    // Settled, and 8 s into the measuring.
    feed(&mut s, &sound[..(SETTLE_S as usize + 8) * second], &mut fed);
    assert_eq!(phase(&s), "measuring");
    s.replay_break(3.0, None);
    feed(&mut s, &sound[(SETTLE_S as usize + 8) * second..(SETTLE_S as usize + 9) * second], &mut fed);
    assert_eq!(phase(&s), "settling", "measured again, from a settle");
}

/// While the take's first sound is held from core for its steady tones to
/// be found (Find Steady Tones, on by default), the test goes by the
/// seconds heard: its settle counts down through them, and a Restart
/// pressed there settles the watch again from that second. Core's time,
/// 0 until the sound is let go, was taken: the countdown stood still, and
/// the Restart settled from 0, so it did nothing (DECISIONS 168).
#[test]
fn a_restart_while_the_first_sound_is_held_settles_from_its_second() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        test_measure_s: Some(MEASURE_S),
        find_tones: true,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    let sound = watch(10.0, WATCH[0]);
    let second = RATE as usize;
    // Two seconds, held while the first look listens.
    feed(&mut s, &sound[..2 * second], &mut fed);
    let snap = s.snapshot(30.0);
    assert_eq!(snap["status"]["tones"]["finding"], true, "the first sound is held");
    assert_eq!(snap["settling_left_s"], SETTLE_S - 2.0, "the opening settle counts the sound held");
    assert_eq!(s.positions_doc()["banner"]["detail"], "Letting the watch settle, 3 s");
    // So does the test's part of the snapshot, which every screen shows:
    // its settle so far runs to the second heard.
    let settle: Vec<(f64, f64)> = snap["test"]["unused"]
        .as_array()
        .expect("the time not used")
        .iter()
        .filter(|u| u["settling"] == true)
        .map(|u| (num(&u["from_s"]), num(&u["to_s"])))
        .collect();
    assert_eq!(settle, [(0.0, 2.0)], "the test's settle so far: {}", snap["test"]);
    // Restarted at 2 s: settled again until 7 s, so still settling at 6.5 s.
    s.test_action("redo");
    assert_eq!(s.snapshot(30.0)["settling_left_s"], SETTLE_S);
    feed(&mut s, &sound[2 * second..13 * second / 2], &mut fed);
    let snap = s.snapshot(30.0);
    assert_eq!(snap["status"]["tones"]["finding"], false, "the first look is done");
    assert_eq!(phase(&s), "settling", "{}", snap["test"]);
    feed(&mut s, &sound[13 * second / 2..8 * second], &mut fed);
    assert_eq!(phase(&s), "measuring");
}

/// A Pause that reaches the test once its position is measured, as one
/// tapped as the window ends does (the app queues taps), is not taken: the
/// step panel offers Pause only while the position settles or is measured.
/// It threw away the position just measured (DECISIONS 169).
#[test]
fn a_pause_after_the_window_keeps_the_position_measured() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        test_measure_s: Some(MEASURE_S),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    let sound = watch(SETTLE_S + MEASURE_S + 10.0, WATCH[0]);
    let second = RATE as usize;
    let mut at = 0;
    while phase(&s) != "turn" {
        assert!(at + second <= sound.len(), "Dial Up was never measured");
        feed(&mut s, &sound[at..at + second], &mut fed);
        at += second;
    }
    s.test_action("pause");
    let test = &s.snapshot(30.0)["test"];
    assert_eq!(test["phase"], "turn", "{test}");
    assert_eq!(test["measured_count"], 1, "the position measured is kept: {test}");
}

/// A Positions Test that hears no watch on Auto has no beat to read its
/// positions by. After the sixth it ends by itself and says why, its Stop
/// question counts nothing read, and it is not kept as a test to set a
/// later one against. It waited to read them for ever (DECISIONS 81).
#[test]
fn a_test_with_no_watch_heard_ends_after_the_sixth() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        test_measure_s: Some(MEASURE_S),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut rng = tg::synth::Rng::new(7);
    let mut fed = Vec::new();
    let mut steps = 0;
    for _ in 0..400 {
        if s.ended() {
            break;
        }
        if phase(&s) == "turn" {
            steps += 1;
            s.test_action("next");
        }
        let noise: Vec<f32> = (0..RATE).map(|_| (rng.normal() * 0.01) as f32).collect();
        feed(&mut s, &noise, &mut fed);
    }
    assert!(s.ended(), "the test ended by itself after {steps} turns");
    let snap = s.snapshot(30.0);
    assert_eq!(snap["test"]["running"], false);
    let doc = s.positions_doc();
    assert_eq!(doc["note"], "No regular beat was heard to read the positions by.");
    assert!(s.kept_test_json().is_none(), "no test with no figure is kept");
}

/// A Positions Test that has ended is read again for a new lift angle,
/// as a take's own table is (61). A new beat rate, which can start core's
/// beats again, leaves it as read, and its report says the rate it was read
/// at. The table stayed as read for any change, while Copy and Share put the
/// new settings over the old figures (DECISIONS 75).
#[test]
fn a_tests_table_and_report_follow_what_it_was_read_at() {
    let (mut s, _) = run_test(0.0);
    let amp = |s: &mut Session| num(&s.positions_doc()["rows"][0]["values"]["amplitude"]);
    let head = |s: &mut Session, what: &str| -> String {
        let report = s.positions_report("text");
        report.lines().find(|l| l.starts_with(what)).unwrap_or_else(|| panic!("no {what}: {report}")).to_string()
    };
    let before = amp(&mut s);
    assert!(head(&mut s, "Lift Angle").ends_with(&format!("{}°", tg::take::DEFAULT_LIFT_DEG)));
    // A new lift angle: the test read again, the report saying it.
    s.retune(None, Some(48.0), "");
    let after = amp(&mut s);
    let ratio = 48.0 / tg::take::DEFAULT_LIFT_DEG;
    assert!((after / before - ratio).abs() < 0.005, "read again at 48°: {before:.1}° then {after:.1}°");
    assert!(head(&mut s, "Lift Angle").ends_with("48°"));
    // A new beat rate: the readings as they were, and the rate they were read at.
    s.retune(Some(21_600), Some(48.0), "");
    assert_eq!(amp(&mut s), after);
    let rate = head(&mut s, "Beat Rate");
    assert!(rate.contains("28,800"), "the rate the figures were read at: {rate}");
}

/// A take's own table has an Average where core gives one: two positions
/// with a rate (`has_mean`), the rule of the test's table. On Auto, core
/// withholds the rates of a watch beating off every standard rate (here
/// 20,150 bph, about 1,530 s/d past 19,800), and the table had an Average of
/// the bridge's own, two rows with any figure, with no rate in it
/// (DECISIONS 60).
#[test]
fn a_takes_table_has_an_average_by_cores_rule() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        position: "DU".into(),
        ..Default::default()
    };
    let off_standard = |seconds: f64, amplitude: f64| {
        let synth = SynthConfig {
            duration_s: seconds,
            bph: 20_150,
            sample_rate: RATE,
            ..Default::default()
        };
        tg::synth::generate(&synth, |_| amplitude, |_| 0.0).samples
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    feed(&mut s, &off_standard(40.0, 280.0), &mut fed);
    s.set_position("CU");
    feed(&mut s, &off_standard(40.0, 250.0), &mut fed);
    let doc = s.positions_doc();
    assert_eq!(doc["kind"], "take");
    assert_eq!(doc["read"], 2, "both positions read");
    let rows = doc["rows"].as_array().expect("rows");
    let read: Vec<&Value> = rows.iter().filter(|r| r["state"] == "read").collect();
    assert_eq!(read.len(), 2);
    for r in &read {
        assert!(r["values"]["rate"].is_null(), "no rate off every standard rate: {r}");
        assert!(r["values"]["amplitude"].is_number(), "{r}");
    }
    assert!(doc["average"].is_null(), "no rate, no Average: {}", doc["average"]);
    assert!(doc["largest"].is_null());
}

/// A stopped take's table is read again when a calibre changes nothing but
/// the escapement: the beat rate and the lift angle set by hand, a Swiss
/// lever's calibre (none) then a co-axial's. The watch's unlock is silent,
/// so no amplitude is read: a lever's beat error is then the drop's, and a
/// co-axial's the unlock's, whose gate plays no part there (core's
/// `screen_unlock_beat_error`). The table was kept as read for the lever:
/// its key left the escapement out (DECISIONS 61).
#[test]
fn a_takes_table_is_read_again_for_a_new_escapement() {
    let silent_unlock = |seconds: f64| {
        let mut synth = SynthConfig {
            duration_s: seconds,
            bph: 28_800,
            beat_error_ms: 0.6,
            sample_rate: RATE,
            ..Default::default()
        };
        synth.sounds[0].gain = 0.0;
        tg::synth::generate(&synth, |_| 270.0, |_| 0.0).samples
    };
    let take = |calibre: &str| {
        let cfg = Config {
            sample_rate: RATE,
            settle_s: SETTLE_S,
            position: "DU".into(),
            bph: Some(28_800),
            lift_deg: Some(52.0),
            calibre: calibre.into(),
            ..Default::default()
        };
        let mut s = Session::new(&cfg, false).expect("a session starts");
        let mut fed = Vec::new();
        feed(&mut s, &silent_unlock(40.0), &mut fed);
        s.set_position("CU");
        feed(&mut s, &silent_unlock(40.0), &mut fed);
        let _ = s.stop();
        s
    };
    let beat_errors = |doc: &Value| -> Vec<Value> {
        doc["rows"].as_array().expect("rows").iter().map(|r| r["values"]["beat_error"].clone()).collect()
    };
    let mut s = take("");
    let lever = s.positions_doc();
    let co_axial = take("Omega 2500").positions_doc();
    assert_eq!(lever["rows"][0]["beat_error_hover"], "Beat Error from the Drop");
    assert_eq!(co_axial["rows"][0]["beat_error_hover"], "Beat Error from the Unlock");
    assert_ne!(beat_errors(&lever), beat_errors(&co_axial), "the escapement shows in the table");
    s.retune(Some(28_800), Some(52.0), "Omega 2500");
    let retuned = s.positions_doc();
    assert_eq!(retuned["rows"][0]["beat_error_hover"], "Beat Error from the Unlock");
    assert_eq!(beat_errors(&retuned), beat_errors(&co_axial));
}

/// A take with no test, its positions marked on the card: the table is
/// core's `positions_table` of the settled stretches, in the card's order.
#[test]
fn a_take_with_positions_marked_reads_as_cores_positions_table() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        position: "DU".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    // One position alone is no table of positions.
    feed(&mut s, &watch(30.0, WATCH[0]), &mut fed);
    assert_eq!(s.positions_doc()["kind"], "none");
    s.set_position("CU");
    feed(&mut s, &watch(30.0, WATCH[4]), &mut fed);
    s.set_position("CL");
    // Too short to read: five seconds of settle, then six of beats.
    feed(&mut s, &watch(11.0, WATCH[3]), &mut fed);
    let _ = s.stop();
    let doc = s.positions_doc();
    assert_eq!(doc["kind"], "take");
    assert_eq!(doc["heading"], "This Take");
    let rows = doc["rows"].as_array().expect("rows");
    let codes: Vec<&str> = rows.iter().map(|r| text(&r["code"])).collect();
    assert_eq!(codes, ["DU", "DD", "CU", "CD", "CL", "CR"], "the card's order");
    assert_eq!(rows[0]["state"], "read");
    // The opening stretch whole: no move began it, so nothing settles.
    assert_eq!(rows[0]["duration"], "30 s");
    assert_eq!(rows[1]["duration"], "Not marked");
    assert_eq!(rows[2]["state"], "read");
    assert_eq!(rows[4]["status"], "Under 10 s", "{}", rows[4]);
    assert_eq!(doc["read"], 2);
    assert_eq!(doc["average"]["of"], "2 of 6");

    // Core's table of the same stretches of the take read as a file.
    let log = tg::stream::analyze_samples(&fed, RATE, &tg::stream::StreamConfig::default());
    let cuts = tg::breaks::with_jumps(Vec::new(), &log.jumps);
    let stretches = [
        (Position::CH, 0.0, 30.0),
        (Position::H3, 30.0 + SETTLE_S, 60.0),
        (Position::H6, 60.0 + SETTLE_S, 71.0),
    ];
    let table = reading::positions_table(&log, None, &cuts, &[], &stretches, reading::POSITION_MIN_S);
    for (row, p) in [(&rows[0], Position::CH), (&rows[2], Position::H3)] {
        let m = table
            .rows
            .iter()
            .find(|r| r.position == p)
            .and_then(|r| r.measurement.as_ref())
            .expect("core reads the position");
        let v = &row["values"];
        println!(
            "{} | core {:+.3} s/d {:.2}° | bridge {:+.3} s/d {:.2}° | {} | {}",
            p.common(), m.rate_s_per_day.unwrap_or(f64::NAN), m.amplitude_deg.unwrap_or(f64::NAN),
            num(&v["rate"]), num(&v["amplitude"]), text(&row["rate"]), text(&row["amplitude"]),
        );
        assert!((num(&v["rate"]) - m.rate_s_per_day.expect("a rate")).abs() < 0.3);
        assert!((num(&v["amplitude"]) - m.amplitude_deg.expect("an amplitude")).abs() < 1.5);
    }
    assert!(table.rows.iter().any(|r| r.position == Position::H6 && r.measurement.is_none()));
    let report = s.positions_report("text");
    assert!(report.contains("Crown Up (CU, 3H)"), "{report}");
}

/// The same watch a day on: slower in every position, and swinging less.
const A_DAY_ON: [(f64, f64, f64); 6] = [
    (2.0, 262.0, 0.30),
    (4.0, 258.0, 0.35),
    (-10.0, 231.0, 0.45),
    (7.0, 236.0, 0.20),
    (-18.0, 228.0, 0.50),
    (-5.0, 240.0, 0.25),
];

/// A test run 24 hours after winding is set against the full-wind test's
/// kept results: its own table, the full-wind table beside it, and the
/// two side by side by core's `session::comparison`.
#[test]
fn a_test_24_hours_after_is_set_against_the_full_wind_test() {
    // The full-wind test, and its results as the file beside its take
    // keeps them: here begun 24.2 hours ago.
    let (mut full, _) = run_test(1.0);
    let _ = full.stop();
    let mut kept = positions::Kept::from_json(&full.kept_test_json().expect("results to keep"))
        .expect("the results read back");
    assert_eq!(kept.format, "timegrapher.positions-test/1");
    assert_eq!(kept.positions.len(), 6);
    assert!(kept.wind_h.is_none() && kept.against.is_none(), "a full-wind test");
    assert_eq!(kept.measure_s, Some(MEASURE_S));
    // Its CSV says when it began, as its results kept do; it follows no
    // full-wind test (DECISIONS 173).
    let csv = full.positions_report("csv");
    assert!(csv.lines().any(|l| l == format!("Test Began (UTC),{}", kept.began_utc)), "{csv}");
    assert!(!csv.contains("Full-Wind"), "{csv}");
    let now = positions::unix_now();
    kept.began_unix = now - 24.2 * 3600.0;
    kept.began_utc = "2026-12-03T05:30:00.000Z".into();
    let takes = common::Scratch::new("wind");
    let take = takes.join("2026-12-03T05-30-00_DU");
    std::fs::create_dir_all(&take).unwrap();
    std::fs::write(take.join(positions::RESULTS_FILE), kept.to_json()).unwrap();
    // A test from an hour ago is too recent to be the full-wind one.
    let recent = takes.join("2026-12-04T04-30-00_DU");
    std::fs::create_dir_all(&recent).unwrap();
    let mut too_new = kept.clone();
    too_new.began_unix = now - 3600.0;
    std::fs::write(recent.join(positions::RESULTS_FILE), too_new.to_json()).unwrap();

    // The list to pick from: the one begun 12 to 36 hours ago.
    let offered = tgbridge::catalog::full_winds(&takes.to_string_lossy());
    let tests = offered["tests"].as_array().expect("tests");
    assert_eq!(tests.len(), 1, "{offered}");
    assert_eq!(tests[0]["text"], "2026-12-03 05:30 UTC \u{b7} 6 positions");
    assert_eq!(text(&tests[0]["dir"]), take.to_string_lossy());

    // The 24 hour half, set against it.
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        test_measure_s: Some(MEASURE_S),
        test_after: Some(take.to_string_lossy().into_owned()),
        ..Default::default()
    };
    // A test reads its hours since full wind as it starts: this one with
    // the test heard below, not a whole test later, when the hours could
    // have passed the next tenth (DECISIONS 175).
    let fresh = Session::new(&cfg, false).unwrap().positions_doc();
    let (mut s, _) = run_test_of(&cfg, &A_DAY_ON, 1.0);
    let running_title = "Dial Up (DU, 1 of 6, 24.2 h After Full Wind)";
    assert_eq!(fresh["banner"]["title"], running_title);
    let _ = s.stop();
    let doc = s.positions_doc();
    assert_eq!(doc["heading"], "This Test, 24.2 h After Full Wind");
    assert_eq!(doc["read"], 6);

    // The full-wind test's own table, its rows as kept.
    let earlier = &doc["earlier"];
    assert_eq!(earlier["heading"], "Full Wind");
    assert_eq!(earlier["line"], "2026-12-03 05:30 UTC");
    let earlier_rows = earlier["rows"].as_array().expect("the full-wind rows");
    assert_eq!(earlier_rows.len(), 6);
    assert_eq!(earlier_rows[2]["label"], "Crown Down (CD, 9H)");
    assert_eq!(num(&earlier_rows[2]["values"]["rate"]), kept.positions[2].rate_s_per_day.unwrap());

    // Side by side: core's comparison of the two sets of figures.
    let later: Vec<reading::SourcedFigures> = doc["rows"]
        .as_array()
        .unwrap()
        .iter()
        .zip(ORDER)
        .map(|(row, p)| {
            let v = &row["values"];
            (
                p,
                v["rate"].as_f64(),
                v["amplitude"].as_f64(),
                v["beat_error"].as_f64(),
                Some(reading::BeatErrorSource::Unlock),
                reading::FigureSes::NONE,
            )
        })
        .collect();
    let core = reading::comparison(&kept.figures(), 24.2, &later, [Some(52.0), Some(52.0)])
        .expect("core compares them");
    let comparison = &doc["comparison"];
    assert_eq!(comparison["heading"], "Full Wind and 24.2 h After");
    let names: Vec<&str> = comparison["columns"].as_array().unwrap().iter().filter_map(|c| c["name"].as_str()).collect();
    assert_eq!(
        names,
        ["Rate at Full", "Rate at 24.2 h", "Rate Change", "Amplitude at Full", "Amplitude at 24.2 h", "Amplitude Change"]
    );
    let rows = comparison["rows"].as_array().expect("rows");
    assert_eq!(rows.len(), core.rows.len());
    println!("position | rate at full, after, change | amplitude at full, after, change");
    for (row, (p, v)) in rows.iter().zip(&core.rows) {
        assert_eq!(row["label"], p.display_label());
        let cells: Vec<&str> = row["cells"].as_array().unwrap().iter().map(text).collect();
        println!("{} | {} {} {} | {} {} {}", p.common(), cells[0], cells[1], cells[2], cells[3], cells[4], cells[5]);
        for (i, want) in v.iter().enumerate() {
            let got = row["values"][i].as_f64();
            assert_eq!(got.is_some(), want.is_some());
            if let (Some(g), Some(w)) = (got, want) {
                assert!((g - w).abs() < 1e-9, "{}: {g} against core's {w}", p.common());
            }
        }
        // The watch a day on is slower and swings less in every position.
        assert!(v[2].unwrap() < -3.0 && v[5].unwrap() < -15.0, "{}: {v:?}", p.common());
    }
    let line = text(&comparison["line"]);
    assert!(line.starts_with(reading::IM_NAME) && line.contains(reading::IE_NAME), "{line}");
    assert!((num(&comparison["im"]) - core.im.unwrap()).abs() < 1e-9);
    assert!(comparison["note"].is_null(), "both read at the same lift");

    // The lines draw both tests: each lane has the full-wind figure too.
    let lanes = doc["lines"][0]["lanes"].as_array().expect("lanes");
    assert!(lanes.iter().all(|l| l["full_wind"].is_number() && l["value"].is_number()), "{lanes:?}");
    assert_eq!(doc["lines"][0]["key"], serde_json::json!(["This test", "Full wind test"]));

    // Its own kept results carry the hours and the test it was set against.
    let half = positions::Kept::from_json(&s.kept_test_json().unwrap()).unwrap();
    assert_eq!(half.wind_h, Some(24.2));
    assert_eq!(half.against.as_deref().map(|f| f.began_unix), Some(kept.began_unix));
    // And the report has both tests, in core's words.
    let report = s.positions_report("text");
    assert!(report.contains(reading::IM_NAME) && report.contains("24.2 h"), "{report}");
    println!("{report}");
    // Its table as copied says when it began, when the full-wind test
    // began and the hours since. Its text's Date is the desktop's for a
    // take whose name it can't read: when the test began, in this device's
    // time, as core's take_date reads a take's name (DECISIONS 173).
    let tsv = s.positions_report("tsv");
    for line in [
        format!("Test Began (UTC)\t{}", half.began_utc),
        "Full-Wind Test Began (UTC)\t2026-12-03T05:30:00.000Z".to_string(),
        "Hours After Full Wind\t24.2".to_string(),
    ] {
        assert!(tsv.lines().any(|l| l == line), "{line} in:\n{tsv}");
    }
    let date = tg::library::date_time_text(&half.began_utc).expect("a time");
    assert_eq!(tg::text_report::take_date(&date.replace(':', ".")), Some(date.clone()), "the desktop's form");
    let dated: Vec<&str> = report.lines().filter_map(|l| l.strip_prefix("Date ")).map(str::trim).collect();
    assert_eq!(dated, [date.as_str()], "{report}");

    // A folder with no results in it is refused in words.
    let bad = Config {
        test_after: Some(takes.join("nothing-here").to_string_lossy().into_owned()),
        ..cfg.clone()
    };
    let why = Session::new(&bad, false).err().expect("refused");
    assert!(why.contains("full-wind test's results"), "{why}");
}

/// A full-wind test picked from a list read earlier is looked at again as
/// the 24 hour half starts: one now past 36 hours is refused, saying why.
/// It was set against whatever its age (DECISIONS 100).
#[test]
fn a_full_wind_test_out_of_its_window_is_refused_as_the_test_starts() {
    let (mut full, _) = run_test(1.0);
    let _ = full.stop();
    let mut kept = positions::Kept::from_json(&full.kept_test_json().expect("results to keep"))
        .expect("the results read back");
    kept.began_unix = positions::unix_now() - 40.0 * 3600.0;
    let take = common::Scratch::new("wind-old");
    std::fs::write(take.join(positions::RESULTS_FILE), kept.to_json()).unwrap();
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        test_measure_s: Some(MEASURE_S),
        test_after: Some(take.to_string_lossy().into_owned()),
        ..Default::default()
    };
    let refused = Session::new(&cfg, false).err();
    let why = refused.expect("refused as it starts");
    println!("{why}");
    assert!(why.contains("40 hours ago"), "{why}");
}

/// The take's own table is built off the session's lock: the job copies
/// what it is read of, builds the same table as the pane would, and the
/// table stands while only the take's length moves on, until it is due
/// again by what building it took; a new position builds it at once.
/// Built under the lock once a second, it held the listening up for
/// longer the longer the take (DECISIONS 50).
#[test]
fn a_takes_table_is_built_off_the_lock_no_oftener_than_it_costs() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        position: "DU".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    feed(&mut s, &watch(30.0, WATCH[0]), &mut fed);
    s.set_position("CU");
    feed(&mut s, &watch(30.0, WATCH[4]), &mut fed);
    let job = match s.positions_job() {
        tgbridge::session::PositionsJob::Build(job) => job,
        tgbridge::session::PositionsJob::Ready(_) => panic!("a take's table is built first"),
    };
    let built = job.run();
    // As if it had taken ten seconds: it stands for a hundred.
    let doc = s.put_take_table(job, built, std::time::Duration::from_secs(10));
    assert_eq!(doc["kind"], "take");
    assert_eq!(doc, s.positions_doc(), "the same table as the pane's");
    feed(&mut s, &watch(2.0, WATCH[4]), &mut fed);
    match s.positions_job() {
        tgbridge::session::PositionsJob::Ready(again) => assert_eq!(again["rows"], doc["rows"], "it stands"),
        tgbridge::session::PositionsJob::Build(_) => panic!("built again two seconds later"),
    }
    s.set_position("CL");
    assert!(
        matches!(s.positions_job(), tgbridge::session::PositionsJob::Build(_)),
        "a new position builds it at once"
    );
}

/// A position picked once a take has stopped is the next take's: the take
/// just heard keeps the positions it was heard in. It was written over the
/// first stretch of the take (DECISIONS 52). Before any sound, a position
/// picked is the one the take starts in.
#[test]
fn a_position_picked_after_stop_leaves_the_take_as_it_was_heard() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        position: "DU".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    // Before any sound: the take starts in the position picked.
    s.set_position("DD");
    let mut fed = Vec::new();
    feed(&mut s, &watch(30.0, WATCH[1]), &mut fed);
    s.set_position("CU");
    feed(&mut s, &watch(30.0, WATCH[4]), &mut fed);
    let _ = s.stop();
    let before = s.snapshot(1.0e9);
    let codes = |v: &Value| -> Vec<String> {
        v["strip"]["moves"].as_array().expect("moves").iter().map(|m| text(&m["code"]).to_string()).collect()
    };
    assert_eq!(codes(&before), ["DD", "CU"]);
    let table = s.positions_doc();
    s.set_position("CL");
    let after = s.snapshot(1.0e9);
    assert_eq!(codes(&after), ["DD", "CU"], "the take as it was heard");
    assert_eq!(after["position"], before["position"]);
    assert_eq!(s.positions_doc(), table, "its table unchanged");
}

/// A report (Copy, Share) takes the take's table as last built, where only
/// the take's length has moved on since: the app builds it off the lock just
/// before (`report_job`), so a report never builds it under the lock, which
/// took seconds on the tablet for a take of hours (DECISIONS 50).
#[test]
fn a_report_takes_the_table_built_off_the_lock() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        position: "DU".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    feed(&mut s, &watch(30.0, WATCH[0]), &mut fed);
    s.set_position("CU");
    feed(&mut s, &watch(30.0, WATCH[4]), &mut fed);
    // Built to now for the report, off the lock, as if it took ten seconds.
    let job = s.report_job().expect("a report's table is built to now");
    let built = job.run();
    s.put_take_table(job, built, std::time::Duration::from_secs(10));
    assert!(s.report_job().is_none(), "nothing moved on: the table as built");
    let tsv = s.positions_report("tsv");
    assert!(tsv.contains("Position	"), "{tsv}");
    // Twenty seconds more of another watch in the same position: a table
    // built again would read it differently, and the report keeps to the
    // one built.
    feed(&mut s, &watch(20.0, WATCH[2]), &mut fed);
    assert_eq!(s.positions_report("tsv"), tsv, "the table as built, not one built under the lock");
    // The pane's job holds the table until it is due; a report's is built to now.
    assert!(matches!(s.positions_job(), tgbridge::session::PositionsJob::Ready(_)));
    assert!(s.report_job().is_some());
}

/// A report never builds the take's table under the lock, even where the
/// take changed after the table was built off it for the report. A move or
/// Stop between them made the report build the whole table again under the
/// lock: seconds on the tablet for a take of hours, with the listening, the
/// screen and Stop held up meanwhile (DECISIONS 89).
#[test]
fn a_report_never_builds_the_table_under_the_lock() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        position: "DU".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    feed(&mut s, &watch(30.0, WATCH[0]), &mut fed);
    s.set_position("CU");
    feed(&mut s, &watch(30.0, WATCH[4]), &mut fed);
    let built_for_the_report = |s: &mut Session| {
        let job = s.report_job().expect("a report's table is built to now");
        let built = job.run();
        s.put_take_table(job, built, std::time::Duration::from_secs(10));
    };
    // A move between the build and the report.
    built_for_the_report(&mut s);
    s.set_position("CL");
    feed(&mut s, &watch(2.0, WATCH[3]), &mut fed);
    let begun = s.take_tables_begun();
    let report = s.positions_report("tsv");
    assert!(report.contains("Position	"), "{report}");
    assert_eq!(s.take_tables_begun(), begun, "none built under the lock after a move");
    assert!(s.report_job_again().is_some(), "it is built again off the lock first");
    // Stop between the build and the report.
    built_for_the_report(&mut s);
    let _ = s.stop();
    let begun = s.take_tables_begun();
    let _ = s.positions_report("tsv");
    assert_eq!(s.take_tables_begun(), begun, "none built under the lock after Stop");
    let job = s.report_job_again().expect("built again off the lock for the stopped take");
    let built = job.run();
    s.put_take_table(job, built, std::time::Duration::from_secs(10));
    assert!(s.report_job_again().is_none(), "the table is the stopped take's");
}

/// Two builds of the take's table can run at once, the pane's and a
/// report's: a table from a job made earlier never replaces one from a job
/// made later, whichever build ends last (DECISIONS 50).
#[test]
fn a_table_read_earlier_never_replaces_one_read_later() {
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        position: "DU".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    feed(&mut s, &watch(30.0, WATCH[0]), &mut fed);
    s.set_position("CU");
    feed(&mut s, &watch(30.0, WATCH[4]), &mut fed);
    let earlier = s.report_job().expect("a table to build");
    feed(&mut s, &watch(20.0, WATCH[2]), &mut fed);
    let later = s.report_job().expect("a table to build, read later");
    let built = later.run();
    s.put_take_table(later, built, std::time::Duration::from_millis(1));
    let tsv = s.positions_report("tsv");
    // The earlier build ends last.
    let built = earlier.run();
    s.put_take_table(earlier, built, std::time::Duration::from_millis(1));
    assert_eq!(s.positions_report("tsv"), tsv, "the later table stands");
}

/// Position Names (#1994): with Hour Up chosen, the test's words, its
/// chips and status, the pane's rows, facts and lines, the strip's marks
/// and the reports all name the positions in core's Hour Up names, while
/// the codes the app matches positions by stay. And the CSV gives each
/// figure's standard error in a column beside it (#2851).
#[test]
fn the_positions_are_named_as_chosen_everywhere() {
    let names = tg::position_names::PositionNames::HourUp;
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        test_measure_s: Some(MEASURE_S),
        position_names: "hour-up".into(),
        ..Default::default()
    };
    let du = Position::parse("DU").expect("dial up");

    // While the first position settles.
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    feed(&mut s, &watch(2.0, WATCH[0]), &mut fed);
    let test = &s.snapshot(30.0)["test"];
    assert_eq!(test["status"], format!("{}, 1 of 6", du.short_in(names)), "{test}");
    assert_eq!(test["code"], "DU", "the code stays");
    let doc = s.positions_doc();
    let banner = &doc["banner"];
    assert_eq!(banner["title"], format!("{} ({}, 1 of 6)", du.words_in(names), du.short_in(names)));
    let chips: Vec<&str> = banner["chips"].as_array().expect("chips").iter().map(|c| text(&c["short"])).collect();
    let shorts: Vec<String> = ORDER.iter().map(|p| p.short_in(names)).collect();
    assert_eq!(chips, shorts);
    assert_eq!(banner["chips"][0]["code"], "DU", "the code stays");

    // A whole test.
    let (mut s, _) = run_test_of(&cfg, &WATCH, 2.0);
    assert!(s.ended(), "the test ended by itself");
    let doc = s.positions_doc();
    let labels: Vec<&str> = doc["rows"].as_array().expect("rows").iter().map(|r| text(&r["label"])).collect();
    let named: Vec<String> = ORDER.iter().map(|p| p.label_in(names)).collect();
    assert_eq!(labels, named);
    let codes: Vec<&str> = doc["rows"].as_array().unwrap().iter().map(|r| text(&r["code"])).collect();
    assert_eq!(codes, ["DU", "DD", "CD", "CL", "CU", "CR"], "the codes stay");
    let cu = Position::parse("CU").expect("crown up");
    let facts = doc["facts"].to_string();
    assert!(facts.contains(&format!("in {}", cu.label_in(names))), "the largest beat error's position: {facts}");
    assert_eq!(doc["lines"][0]["lanes"][0]["name"], du.label_in(names), "{}", doc["lines"][0]["lanes"][0]);
    for p in ORDER {
        assert!(!doc.to_string().contains(&p.display_label()), "no Crown label left: {}", p.display_label());
    }
    let moves = s.snapshot(1.0e9)["strip"]["moves"].clone();
    let marked: Vec<&str> = moves.as_array().expect("moves").iter().map(|m| text(&m["label"])).collect();
    assert_eq!(marked, named, "the strip's marks");

    let report = s.positions_report("text");
    for p in ORDER {
        assert!(report.contains(&p.label_in(names)), "{} in the report:\n{report}", p.label_in(names));
    }
    let csv = s.positions_report("csv");
    for p in ORDER {
        assert!(csv.contains(&p.label_in(names)), "{} in the CSV:\n{csv}", p.label_in(names));
    }
    let head = csv.lines().find(|l| l.starts_with("Position,")).expect("the table's head");
    assert_eq!(
        head,
        "Position,Rate (s/d),Rate Standard Error (s/d),From Average (s/d),Amplitude (°),\
         Amplitude Standard Error (°),Beat Error (ms),Beat Error Standard Error (ms)",
        "each figure's standard error beside it"
    );
    let row = csv.lines().find(|l| l.contains(&du.label_in(names))).expect("dial up's row");
    let cells: Vec<&str> = row.split(',').collect();
    assert_eq!((cells[5], cells[7]), ("1", "0.01"), "amplitude's and beat error's: {row}");
}

/// A take's own table, built off the lock and handed back as the pane gets
/// it, names its positions as chosen too (#1994): the session names every
/// doc it gives the pane, so no caller can leave one unnamed.
#[test]
fn a_takes_own_table_names_its_positions_as_chosen() {
    let names = tg::position_names::PositionNames::HourUp;
    let cfg = Config {
        sample_rate: RATE,
        settle_s: SETTLE_S,
        position: "DU".into(),
        position_names: "hour-up".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let mut fed = Vec::new();
    feed(&mut s, &watch(30.0, WATCH[0]), &mut fed);
    s.set_position("CU");
    feed(&mut s, &watch(30.0, WATCH[4]), &mut fed);
    let doc = match s.positions_job() {
        tgbridge::session::PositionsJob::Ready(doc) => doc,
        tgbridge::session::PositionsJob::Build(job) => {
            let built = job.run();
            s.put_take_table(job, built, std::time::Duration::ZERO)
        }
    };
    assert_eq!(doc["kind"], "take", "{doc}");
    let labels: Vec<&str> = doc["rows"].as_array().expect("rows").iter().map(|r| text(&r["label"])).collect();
    let named: Vec<String> = ["DU", "DD", "CU", "CD", "CL", "CR"]
        .iter()
        .map(|c| Position::parse(c).expect("a position").label_in(names))
        .collect();
    assert_eq!(labels, named);
}
