// SPDX-License-Identifier: GPL-3.0-or-later

//! The bridge against core's synthetic watch: sound with known figures in,
//! the snapshot the app draws out.
//!
//! The reference is core's own whole-recording reading, `analyze`, which is
//! what `timegrapher analyze FILE` prints. The bridge feeds the same sound
//! through the live engine block by block, as a microphone would.

mod common;

use std::time::SystemTime;

use serde_json::Value;
use tgbridge::catalog;
use tgbridge::session::{Config, Session};
use tgbridge::sources::{demo_loop, lock, Demo, Shared};
use timegrapher_core as tg;

use tg::breaks::{GapWatch, Live};
use tg::capture::{Block, Event};
use tg::live::{LiveAnalyzer, LiveConfig};
use tg::synth::SynthConfig;

fn watch(seconds: f64, bph: u32, amplitude: f64, rate: f64, beat_error: f64) -> tg::Audio {
    let cfg = SynthConfig {
        duration_s: seconds,
        bph,
        rate_s_per_day: rate,
        beat_error_ms: beat_error,
        ..Default::default()
    };
    tg::synth::generate(&cfg, |_| amplitude, |_| 0.0)
}

/// Feed `samples` in blocks of a fiftieth of a second, as a file is replayed.
fn feed(s: &mut Session, samples: &[f32], rate: u32) {
    for block in samples.chunks((rate / 50) as usize) {
        s.feed(Event::Audio(Block {
            samples: block.to_vec(),
            at: SystemTime::now(),
        }));
    }
}

fn heard(cfg: &Config, audio: &tg::Audio) -> (Session, Value) {
    let cfg = Config {
        sample_rate: audio.sample_rate,
        ..cfg.clone()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    feed(&mut s, &audio.samples, audio.sample_rate);
    let _ = s.stop();
    let snap = s.snapshot(30.0);
    (s, snap)
}

fn num(v: &Value) -> f64 {
    v.as_f64().unwrap_or_else(|| panic!("a number, not {v}"))
}

/// The live reading over the whole of a one-minute take is core's own
/// whole-recording reading of the same sound, and both are the watch that
/// was synthesised.
#[test]
fn a_synthetic_watch_reads_as_analyze_reads_it() {
    for (bph, amplitude, rate, beat_error) in [
        (28_800, 270.0, 5.0, 0.4),
        (21_600, 240.0, -12.0, 0.8),
        (18_000, 300.0, 30.0, 0.2),
    ] {
        let audio = watch(60.0, bph, amplitude, rate, beat_error);
        let whole = tg::analyze(&audio, &tg::AnalysisConfig::default()).summary;
        let cfg = Config {
            average_s: 60.0,
            ..Default::default()
        };
        let (_, snap) = heard(&cfg, &audio);
        let r = &snap["reading"];
        let live_rate = num(&r["rate_s_per_day"]);
        let live_amp = num(&r["amplitude_deg"]);
        let live_be = num(&r["beat_error_unlock_ms"]).abs();
        let file_rate = whole.rate_s_per_day.expect("analyze gives a rate");
        let file_amp = whole.amplitude_deg.expect("analyze gives an amplitude");
        let file_be = whole.beat_error_unlock_ms.expect("analyze gives a beat error").abs();
        println!(
            "{bph} bph set {rate:+.1} s/d {amplitude:.0}° {beat_error:.2} ms | \
             analyze {file_rate:+.3} s/d {file_amp:.2}° {file_be:.3} ms | \
             live {live_rate:+.3} s/d {live_amp:.2}° {live_be:.3} ms | cards {} {} {}",
            snap["cards"]["rate"]["figure"], snap["cards"]["amplitude"]["figure"],
            snap["cards"]["beat_error"]["figure"],
        );
        assert_eq!(r["bph"], bph, "the beat rate Auto found");
        // Live against core's whole-recording reading.
        assert!((live_rate - file_rate).abs() < 0.5, "rate {live_rate} against {file_rate}");
        assert!((live_amp - file_amp).abs() < 2.0, "amplitude {live_amp} against {file_amp}");
        assert!((live_be - file_be).abs() < 0.05, "beat error {live_be} against {file_be}");
        // And both against the watch synthesised.
        assert!((live_rate - rate).abs() < 1.0, "rate {live_rate} for {rate}");
        assert!((live_amp - amplitude).abs() < 4.0, "amplitude {live_amp} for {amplitude}");
        assert!((live_be - beat_error).abs() < 0.08, "beat error {live_be} for {beat_error}");
    }
}

/// The cards carry core's own text: the figure at its place, its ± rounded
/// up, a true minus sign, and the beat error as a size.
#[test]
fn the_cards_are_worded_by_core() {
    let audio = watch(60.0, 28_800, 270.0, -5.0, 0.4);
    let (_, snap) = heard(&Config::default(), &audio);
    let cards = &snap["cards"];
    assert!(cards["unheard"].is_null(), "a watch is heard: {}", cards["unheard"]);
    let rate = cards["rate"]["figure"].as_str().expect("a rate");
    assert!(rate.starts_with('\u{2212}'), "a true minus: {rate}");
    assert_eq!(rate.split('.').nth(1).map(str::len), Some(1), "one decimal: {rate}");
    assert_eq!(cards["rate"]["unit"], "s/d");
    let amp = cards["amplitude"]["figure"].as_str().expect("an amplitude");
    assert!(amp.ends_with('°') && !amp.contains('.'), "whole degrees: {amp}");
    let be = cards["beat_error"]["figure"].as_str().expect("a beat error");
    assert!(!be.starts_with(['-', '+', '\u{2212}']), "a size, no sign: {be}");
    assert_eq!(be.split('.').nth(1).map(str::len), Some(2), "two decimals: {be}");
    assert_eq!(cards["beat_error"]["source"], "unlock");
    // The drop's beat error beside the unlock's: the gap between the
    // strip's two rows of dots, which need not be the figure's.
    let drop = cards["beat_error"]["drop_figure"].as_str().expect("the drop's beside the unlock's");
    assert_eq!(drop, format!("{:.2}", num(&snap["reading"]["beat_error_ms"]).abs()));
    let about: Vec<&str> = cards["beat_error"]["about"]
        .as_array()
        .expect("what the figure is timed from")
        .iter()
        .filter_map(Value::as_str)
        .collect();
    assert!(about[0].starts_with("That's a BE Angle of "), "core's angle first: {about:?}");
    assert_eq!(
        about[1],
        format!(
            "{} From the drop, a second opinion: {drop} ms.",
            "From the unlock, the usual reading, as tg shows it: quote this one."
        ),
        "the desktop app's words, with nothing between the sentences but a space"
    );
    assert_eq!(cards["beat_rate"]["auto_figure"], "28800");
    assert!(cards["beat_rate"]["set"].is_null(), "Auto");
    // The default lift is said as core says it.
    assert_eq!(cards["lift"]["words"], "lift angle 52°, the default");
    // The input's clock is not corrected: core's caveat, on the Rate card.
    assert_eq!(cards["rate"]["clock"]["short"], "input clock not corrected");
}

/// The strip is `record --live`'s: each beat's time, its lead on the
/// anchor and its side, Tick and Tock in turn.
#[test]
fn the_strip_holds_each_beat_once_with_its_side() {
    let audio = watch(40.0, 28_800, 270.0, 5.0, 0.4);
    let (_, snap) = heard(&Config::default(), &audio);
    let strip = &snap["strip"];
    assert_eq!(num(&strip["period_s"]), 0.125);
    let beats = strip["beats"].as_array().expect("beats");
    // 30 s at 8 beats a second, less the newest not yet settled.
    assert!(beats.len() > 200 && beats.len() <= 241, "{} beats", beats.len());
    let mut last = f64::NEG_INFINITY;
    let (mut ticks, mut tocks) = (0, 0);
    for b in beats {
        let (t, lead, side) = (num(&b[0]), num(&b[1]), num(&b[2]));
        assert!(t > last, "in time order");
        last = t;
        assert!(lead.abs() < 62.5, "within half a beat: {lead}");
        if side == 0.0 { ticks += 1 } else { tocks += 1 }
    }
    assert!((ticks as i64 - tocks as i64).abs() <= 1, "{ticks} ticks, {tocks} tocks");
    let trend = &snap["trend"];
    // Fed faster than real time, live's figures trail the sound until the
    // take stops (core's read as a file), so only its last readings are in
    // the trend here; the real-time test below counts a point a second.
    let n = trend["t_s"].as_array().unwrap().len();
    assert!(n >= 1, "the trend ends at the latest reading");
    for key in ["rate", "amplitude", "beat_error", "beat_error_source"] {
        assert_eq!(trend[key].as_array().unwrap().len(), n, "{key}");
    }
}

/// Asked for by its unlocks, the strip's two rows stand the card's figure
/// apart: the Tick's lead less the Tock's is the unlock's beat error with
/// its sign turned. On the synthetic watch the drop's is the same, so the
/// rows are where the beats' own times put them.
///
/// Read once the take is stopped, as a file: the live readings trail a
/// sound fed as fast as this, by a varying time, and its beat errors were
/// now and then not there yet when it looked (DECISIONS 66).
#[test]
fn the_strips_rows_stand_the_unlocks_beat_error_apart() {
    let audio = watch(60.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    feed(&mut s, &audio.samples, audio.sample_rate);
    let _ = s.stop();
    let apart = |snap: &Value| {
        let beats = snap["strip"]["beats"].as_array().expect("beats");
        let mean = |side: f64| {
            let leads: Vec<f64> = beats.iter().filter(|b| num(&b[2]) == side).map(|b| num(&b[1])).collect();
            leads.iter().sum::<f64>() / leads.len() as f64
        };
        mean(0.0) - mean(1.0)
    };
    let at_beat = s.snapshot(30.0);
    let at_unlock = s.snapshot_rows(30.0, tgbridge::session::Rows::AtTheUnlock);
    assert_eq!(at_beat["strip"]["rows"], "beat");
    assert_eq!(at_unlock["strip"]["rows"], "unlock");
    let unlock = num(&at_unlock["reading"]["beat_error_unlock_ms"]);
    let drop = num(&at_unlock["reading"]["beat_error_ms"]);
    println!("rows apart {:+.3} ms at the beat, {:+.3} ms at the unlock; core reads {drop:+.3} from the drop, {unlock:+.3} from the unlock",
        apart(&at_beat), apart(&at_unlock));
    assert!((apart(&at_beat) + drop).abs() < 0.03, "at the beat the rows are the drop's apart");
    assert!((apart(&at_unlock) + unlock).abs() < 0.03, "at the unlock, the unlock's");
    assert!((unlock.abs() - 0.4).abs() < 0.08);
    // Every beat is still there, each on its own side.
    assert_eq!(
        at_beat["strip"]["beats"].as_array().unwrap().len(),
        at_unlock["strip"]["beats"].as_array().unwrap().len()
    );
}

/// The strip's rows at the unlock stand the unlock's beat error apart, and
/// at the beat the drop's, on a watch whose two differ: one side's unlock a
/// millisecond earlier, as when the two sides' lifts differ. The test above
/// has a watch whose two are the same, so it did not see the rows' shift:
/// taken out, or turned round, it still passed (DECISIONS 102).
#[test]
fn the_strips_rows_follow_the_unlock_where_it_differs_from_the_drop() {
    let synth = SynthConfig {
        duration_s: 60.0,
        bph: 28_800,
        rate_s_per_day: 5.0,
        beat_error_ms: 0.4,
        even_unlock_lead_s: 0.001,
        ..Default::default()
    };
    let audio = tg::synth::generate(&synth, |_| 270.0, |_| 0.0);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    feed(&mut s, &audio.samples, audio.sample_rate);
    let _ = s.stop();
    let apart = |snap: &Value| {
        let beats = snap["strip"]["beats"].as_array().expect("beats");
        let mean = |side: f64| {
            let leads: Vec<f64> = beats.iter().filter(|b| num(&b[2]) == side).map(|b| num(&b[1])).collect();
            leads.iter().sum::<f64>() / leads.len() as f64
        };
        mean(0.0) - mean(1.0)
    };
    let at_beat = s.snapshot(30.0);
    let at_unlock = s.snapshot_rows(30.0, tgbridge::session::Rows::AtTheUnlock);
    let unlock = num(&at_unlock["reading"]["beat_error_unlock_ms"]);
    let drop = num(&at_unlock["reading"]["beat_error_ms"]);
    println!(
        "rows apart {:+.3} ms at the beat, {:+.3} ms at the unlock; core reads {drop:+.3} from the drop, {unlock:+.3} from the unlock",
        apart(&at_beat),
        apart(&at_unlock)
    );
    assert!((unlock - drop).abs() > 0.5, "the two beat errors differ: {drop:+.3} and {unlock:+.3}");
    assert!((apart(&at_beat) + drop).abs() < 0.05, "at the beat the rows are the drop's apart");
    assert!((apart(&at_unlock) + unlock).abs() < 0.05, "at the unlock, the unlock's");
    // Moved from the one to the other by the difference, the right way round.
    let moved = apart(&at_unlock) - apart(&at_beat);
    assert!((moved + (unlock - drop)).abs() < 0.05, "moved {moved:+.3} ms");
}

/// With no watch on the stand the cards say so in core's words, and give
/// no figures.
#[test]
fn noise_reads_as_no_regular_beat() {
    let mut rng = tg::synth::Rng::new(7);
    let samples: Vec<f32> = (0..48_000 * 40).map(|_| (rng.normal() * 0.01) as f32).collect();
    let audio = tg::Audio {
        samples,
        sample_rate: 48_000,
    };
    let (_, snap) = heard(&Config::default(), &audio);
    let cards = &snap["cards"];
    let title = cards["unheard"]["title"].as_str().expect("the cards say why");
    println!("noise: {title}: {}", cards["unheard"]["text"]);
    assert!(
        [tg::measure::NO_WATCH_TITLE.to_string(), tg::measure::Wait::NoBeatsHeard.title()]
            .contains(&title.to_string()),
        "{title}"
    );
    for card in ["rate", "amplitude", "beat_error"] {
        assert!(cards[card]["figure"].is_null(), "{card} gives no figure");
    }
}

/// A beat rate set by hand is read at, and one the watch doesn't beat at
/// is said, never papered over.
#[test]
fn a_set_beat_rate_is_read_at() {
    let audio = watch(60.0, 21_600, 260.0, 3.0, 0.3);
    let right = Config {
        bph: Some(21_600),
        ..Default::default()
    };
    let (_, snap) = heard(&right, &audio);
    assert_eq!(snap["cards"]["beat_rate"]["set"], 21_600);
    assert_eq!(snap["reading"]["bph"], 21_600);
    assert!(snap["cards"]["rate"]["figure"].is_string());
    let wrong = Config {
        bph: Some(28_800),
        ..Default::default()
    };
    let (_, snap) = heard(&wrong, &audio);
    println!(
        "set 28800 on a 21600 watch: unheard {} limits {}",
        snap["cards"]["unheard"], snap["status"]["limits"]
    );
    assert!(
        !snap["cards"]["unheard"].is_null() || !snap["status"]["limits"].as_array().unwrap().is_empty(),
        "a rate the watch doesn't beat at is said"
    );
}

/// Where a beat rate is set, the Rate card gives the beat rate heard
/// under its figure, in core's words (#2223): the whole line, its short
/// form and its sentence. On Auto the beat rate card gives the rate found,
/// and there is none.
#[test]
fn the_rate_card_gives_the_beat_rate_heard_where_a_rate_is_set() {
    // +5 s/d at 21,600: 21,601.25 bph heard.
    let audio = watch(60.0, 21_600, 260.0, 5.0, 0.3);
    let set = Config {
        bph: Some(21_600),
        ..Default::default()
    };
    let (_, snap) = heard(&set, &audio);
    let line = &snap["cards"]["rate"]["heard"];
    assert_eq!(line["line"], "Heard 21601 bph · +1 bph", "{line}");
    assert_eq!(line["short"], "Heard 21601 bph");
    let hover = line["hover"].as_str().expect("its sentence");
    assert!(hover.starts_with("Beat rate heard: 21601"), "{hover}");
    assert!(hover.ends_with("1 bph above the 21600 bph set."), "{hover}");
    let (_, auto) = heard(&Config::default(), &audio);
    assert!(auto["cards"]["rate"]["heard"].is_null(), "{}", auto["cards"]["rate"]);
}

/// A watch read at a beat rate it doesn't beat at gives no rate, and the
/// rate heard is named in core's words (#2338, #2656): on the status line,
/// as the desktop app names it, already so on the core pinned before 1.2.
#[test]
fn a_watch_read_at_another_rate_gives_no_rate_and_names_the_rate_heard() {
    let audio = watch(60.0, 21_600, 260.0, 3.0, 0.3);
    let wrong = Config {
        bph: Some(28_800),
        ..Default::default()
    };
    let (_, snap) = heard(&wrong, &audio);
    let rate = &snap["cards"]["rate"];
    assert!(rate["figure"].is_null(), "no rate: {rate}");
    let said = format!("{}{}", snap["cards"], snap["status"]["limits"]);
    println!("a 21600 watch at a set 28800: {said}");
    assert!(said.contains("21600 bph heard"), "the rate heard is named");
    assert!(
        said.contains("The beat rate set differs from the 21600 bph heard."),
        "in core's sentence"
    );
}

/// A calibre picked from core's table gives the reading its beat rate and
/// lift angle, and the lift is then known.
#[test]
fn a_calibre_sets_the_rate_and_the_lift() {
    let found = catalog::calibre_search("ETA 2824-2", 5);
    let name = found["rows"][0]["name"].as_str().expect("the table has it").to_string();
    let detail = catalog::calibre_detail(&name);
    println!("calibre: {detail}");
    let bph = detail["bph"].as_u64().expect("its beat rate") as u32;
    let lift = num(&detail["lift_deg"]);
    let audio = watch(60.0, bph, 270.0, 5.0, 0.4);
    let cfg = Config {
        calibre: name.clone(),
        ..Default::default()
    };
    let (_, snap) = heard(&cfg, &audio);
    assert_eq!(snap["calibre"], name);
    assert_eq!(snap["cards"]["beat_rate"]["set"], bph);
    assert_eq!(snap["cards"]["beat_rate"]["from"], "calibre");
    assert_eq!(num(&snap["cards"]["lift"]["deg"]), lift);
    assert_eq!(snap["cards"]["lift"]["known"], true);
    // A lift typed in comes before the calibre's.
    let typed = Config {
        lift_deg: Some(48.0),
        ..cfg
    };
    let (_, snap) = heard(&typed, &audio);
    assert_eq!(num(&snap["cards"]["lift"]["deg"]), 48.0);
}

/// Moving the watch starts a new stretch: nothing is read while it
/// settles, and the cards count the settle down in core's words.
#[test]
fn a_move_settles_before_it_reads() {
    let audio = watch(70.0, 28_800, 270.0, 5.0, 0.4);
    let rate = audio.sample_rate;
    let cfg = Config {
        sample_rate: rate,
        settle_s: 10.0,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).unwrap();
    let at = |seconds: f64| (seconds * f64::from(rate)) as usize;
    feed(&mut s, &audio.samples[..at(30.0)], rate);
    s.set_position("DD");
    feed(&mut s, &audio.samples[at(30.0)..at(35.0)], rate);
    let settling = s.snapshot(30.0);
    let title = settling["cards"]["unheard"]["title"].as_str().expect("settling is said");
    assert!(title.starts_with("Settling, "), "{title}");
    assert!(settling["cards"]["rate"]["figure"].is_null());
    assert_eq!(settling["position"]["code"], "DD");
    feed(&mut s, &audio.samples[at(35.0)..], rate);
    let _ = s.stop();
    let after = s.snapshot(60.0);
    assert!(after["cards"]["rate"]["figure"].is_string(), "read again once settled");
    let moves = after["strip"]["moves"].as_array().unwrap();
    assert_eq!(moves.len(), 2);
    assert_eq!(moves[0]["code"], "DU");
    assert_eq!(moves[1]["code"], "DD");
    assert_eq!(num(&moves[1]["at_s"]).round(), 30.0);
    // The move's settle alone: a take's opening stretch is not settled.
    assert_eq!(after["strip"]["settles"].as_array().unwrap().len(), 1);
}

/// The demo watch's sound plays round and round without missing a beat:
/// three rounds read as one unbroken watch.
#[test]
fn the_demo_watch_loops_without_a_break() {
    let demo = Demo {
        rate_s_per_day: 8.0,
        amplitude_deg: 285.0,
        beat_error_ms: 0.3,
        ..Default::default()
    };
    let round = demo_loop(&demo, 48_000, 20.0);
    let samples: Vec<f32> = round.iter().cycle().take(round.len() * 3).copied().collect();
    let audio = tg::Audio {
        samples,
        sample_rate: 48_000,
    };
    let cfg = Config {
        average_s: 60.0,
        ..Default::default()
    };
    let (_, snap) = heard(&cfg, &audio);
    assert!(snap["strip"]["breaks"].as_array().unwrap().is_empty(), "no break at a round's end");
    let r = &snap["reading"];
    println!(
        "demo loop: {:+.3} s/d {:.2}° {:.3} ms",
        num(&r["rate_s_per_day"]), num(&r["amplitude_deg"]), num(&r["beat_error_unlock_ms"])
    );
    assert!((num(&r["rate_s_per_day"]) - 8.0).abs() < 1.0);
    assert!((num(&r["amplitude_deg"]) - 285.0).abs() < 4.0);
}

/// A take saved through the whole threaded path (the demo watch, sped up)
/// is one core opens again: its sound reads as it did live, it names its
/// settings, and it carries no clock log for a reader to correct its rates
/// against.
#[test]
fn a_saved_take_opens_again_in_core() {
    let dir = common::Scratch::new("take");
    let cfg = Config {
        save_dir: Some(dir.to_string_lossy().into_owned()),
        watch: "Bench Watch".into(),
        software: "tgbridge test".into(),
        average_s: 30.0,
        ..Default::default()
    };
    let demo = Demo {
        seconds: 45.0,
        speed: 30.0,
        ..Default::default()
    };
    let shared = Shared::demo(&cfg, &demo).expect("the demo watch starts");
    let started = std::time::Instant::now();
    while !lock(&shared.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the demo watch never ended");
        std::thread::sleep(std::time::Duration::from_millis(50));
    }
    let meter = shared.meter();
    assert!((meter[1] - 45.0).abs() < 0.1, "45 s taken in: {}", meter[1]);
    assert!(meter[2] < 0.0 && meter[2] > -20.0, "a peak in dBFS: {}", meter[2]);
    shared.stop();
    let live = lock(&shared.session).snapshot(30.0);
    assert_eq!(live["state"], "stopped");
    let take = std::path::PathBuf::from(live["status"]["take_dir"].as_str().expect("a take folder"));
    let names = |take: &std::path::Path| -> Vec<String> {
        std::fs::read_dir(take)
            .unwrap()
            .map(|e| e.unwrap().file_name().to_string_lossy().into_owned())
            .collect()
    };
    // Stop closes its last hour as a WAV at once; a kept take is kept as FLAC after.
    assert!(names(&take).iter().any(|f| f.ends_with(".wav")), "{:?}", names(&take));
    assert_eq!(catalog::keep_as_flac(&take)["hours"], 1);
    let files = names(&take);
    println!("take {}: {files:?}", take.file_name().unwrap().to_string_lossy());
    assert!(files.iter().any(|f| f == tg::take::RECORD), "session.json");
    assert!(!files.iter().any(|f| f == tg::take::CLOCK_LOG), "no clock log");
    let flac = files.iter().find(|f| f.ends_with(".flac")).expect("its sound as FLAC");
    let again = tg::load(&take.join(flac)).expect("core loads its sound");
    assert_eq!(again.sample_rate, 48_000);
    assert_eq!(again.samples.len(), 45 * 48_000);
    let whole = tg::analyze(&again, &tg::AnalysisConfig::default()).summary;
    let rate = num(&live["reading"]["rate_s_per_day"]);
    let amp = num(&live["reading"]["amplitude_deg"]);
    println!(
        "saved take: analyze {:+.3} s/d {:.2} deg | live {rate:+.3} s/d {amp:.2} deg",
        whole.rate_s_per_day.unwrap(),
        whole.amplitude_deg.unwrap()
    );
    assert!((whole.rate_s_per_day.unwrap() - rate).abs() < 0.5);
    assert!((whole.amplitude_deg.unwrap() - amp).abs() < 2.0);
    let json: Value =
        serde_json::from_str(&std::fs::read_to_string(take.join(tg::take::RECORD)).unwrap()).unwrap();
    assert_eq!(json["watch"], "Bench Watch");
    assert_eq!(json["position"], "DU");
    assert_eq!(json["sample_rate"], 48_000);
    assert_eq!(json["software"], "tgbridge test");
    let _ = std::fs::remove_dir_all(&dir);
}

/// A watch heard at its own speed, as on the microphone: the cards say
/// Listening, then give figures within seconds; a move settles, in core's
/// words, and the figures come back in the new position; the trend and the
/// sparklines gain a point a second.
#[test]
fn a_watch_heard_in_real_time_reads_settles_and_reads_again() {
    let cfg = Config {
        settle_s: 3.0,
        ..Default::default()
    };
    let shared = Shared::demo(&cfg, &Demo::default()).expect("the demo watch starts");
    let started = std::time::Instant::now();
    let snap = || lock(&shared.session).snapshot(30.0);
    let figure = |s: &Value| s["cards"]["rate"]["figure"].as_str().map(str::to_string);
    let wait_for = |what: &str, limit_s: u64, ok: &dyn Fn(&Value) -> bool| -> Value {
        loop {
            let s = snap();
            if ok(&s) {
                return s;
            }
            assert!(
                started.elapsed().as_secs() < limit_s,
                "{what} did not come by {limit_s} s: {}",
                s["cards"]["unheard"]
            );
            std::thread::sleep(std::time::Duration::from_millis(250));
        }
    };
    // The limits count wall time and are wide, so that only an analysis
    // that has stopped fails them: on a busy computer it trails the sound
    // (DECISIONS 66). The times printed say how long the figures took.
    // Under 10 s of sound: no figures yet, and the cards say why.
    let early = wait_for("a first pass", 20, &|s| num(&s["recorded_s"]) > 3.0);
    assert!(figure(&early).is_none(), "no figure in the first seconds");
    let title = early["cards"]["unheard"]["title"].as_str().expect("the cards say why");
    assert!(
        [tg::measure::LISTENING_TITLE, tg::measure::FINDING_TITLE, tg::measure::WAITING_FOR_BEATS]
            .contains(&title),
        "{title}"
    );
    let first = wait_for("the first figures", 60, &|s| figure(s).is_some());
    println!(
        "real time: first figures at {:.1} s: {} s/d {} {} ms",
        num(&first["recorded_s"]),
        first["cards"]["rate"]["figure"],
        first["cards"]["amplitude"]["figure"],
        first["cards"]["beat_error"]["figure"]
    );
    assert_eq!(first["state"], "listening");
    assert_eq!(first["cards"]["beat_rate"]["auto_figure"], "28800");
    // Move the watch: nothing is read while it settles.
    lock(&shared.session).set_position("CU");
    let moved_at = started.elapsed().as_secs();
    let settling = wait_for("the settle", moved_at + 3, &|s| {
        s["cards"]["unheard"]["title"].as_str().is_some_and(|t| t.starts_with("Settling, "))
    });
    assert!(figure(&settling).is_none());
    assert_eq!(settling["position"]["code"], "CU");
    assert_eq!(settling["position"]["witschi"], "3H");
    let again = wait_for("figures in the new position", moved_at + 60, &|s| figure(s).is_some());
    println!(
        "real time: figures again at {:.1} s, {} trend points, {} sparkline points, level {:?}",
        num(&again["recorded_s"]),
        again["trend"]["t_s"].as_array().unwrap().len(),
        again["spark"]["t_s"].as_array().unwrap().len(),
        shared.meter()
    );
    assert!(again["trend"]["t_s"].as_array().unwrap().len() >= 8, "a trend point a second");
    assert!(again["spark"]["t_s"].as_array().unwrap().len() >= 8);
    assert!(again["strip"]["beats"].as_array().unwrap().len() > 100);
    shared.stop();
    let done = snap();
    assert_eq!(done["state"], "stopped");
    assert!(figure(&done).is_some(), "the stopped take keeps its figures");
    assert_eq!(done["strip"]["moves"].as_array().unwrap().len(), 2);
}

/// A live input that stalls for three seconds: its blocks' arrival times
/// jump while its sound runs straight on. The bridge takes the gap as
/// `record` does: its loop is transcribed here beside it (core's GapWatch,
/// then the analyzer, with the time lost skipped), and the two give the
/// same break and the same reading.
#[test]
fn a_gap_in_a_live_input_is_a_break_as_record_takes_it() {
    use std::time::Duration;
    let audio = watch(60.0, 28_800, 270.0, 5.0, 0.4);
    let rate = audio.sample_rate;
    let frames = (rate / 10) as usize;
    let gap_s = 3.0;
    let base = SystemTime::UNIX_EPOCH + Duration::from_secs(1_800_000_000);
    let blocks: Vec<Block> = audio
        .samples
        .chunks(frames)
        .enumerate()
        .map(|(i, c)| {
            let end_s = ((i + 1) * frames) as f64 / f64::from(rate);
            let late = if end_s > 30.0 { gap_s } else { 0.0 };
            Block {
                samples: c.to_vec(),
                at: base + Duration::from_secs_f64(end_s + late),
            }
        })
        .collect();
    let average_s = 20.0;

    // The bridge, as a microphone's session: its gaps are watched for.
    let cfg = Config {
        sample_rate: rate,
        average_s,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    for b in &blocks {
        s.feed(Event::Audio(b.clone()));
    }
    let _ = s.stop();
    let snap = s.snapshot(90.0);

    // `record`'s loop.
    let mut live = LiveAnalyzer::new(rate, LiveConfig::default()).with_figures_as_file();
    live.set_known(false, false);
    let mut gaps = GapWatch::new(rate);
    let mut lost = Vec::new();
    let mut take = |live: &mut LiveAnalyzer, came: Vec<Live>| {
        for l in came {
            match l {
                Live::Block(b) => {
                    live.push_without_waiting(&b.samples);
                }
                other => {
                    lost.push(other.lost_s());
                    live.skip(other.lost_s());
                }
            }
        }
    };
    for b in &blocks {
        let came = gaps.push(b.clone());
        take(&mut live, came);
    }
    let came = gaps.finish();
    take(&mut live, came);
    live.settle();
    let record = live.reading(average_s);

    println!(
        "gap: record lost {lost:?} s, breaks at {:?}; bridge breaks {} notices {}",
        live.breaks(),
        snap["strip"]["breaks"],
        snap["status"]["notices"]
    );
    assert_eq!(lost.len(), 1, "one break");
    assert!((lost[0] - gap_s).abs() < 0.25, "of the time lost: {}", lost[0]);
    let breaks = snap["strip"]["breaks"].as_array().unwrap();
    assert_eq!(breaks.len(), live.breaks().len());
    for (mine, theirs) in breaks.iter().zip(live.breaks()) {
        assert_eq!(num(mine), *theirs, "the break where record has it");
    }
    assert_eq!(num(&snap["recorded_s"]), live.duration_s(), "the take's length with the gap");
    let notice = snap["status"]["notices"][0]["text"].as_str().expect("the break is said");
    assert!(notice.starts_with("The sound stopped for 3.0 s"), "{notice}");
    // The reading after the gap is record's, to the last bit.
    let r = &snap["reading"];
    assert_eq!(r["rate_s_per_day"].as_f64(), record.rate_s_per_day, "rate");
    assert_eq!(r["amplitude_deg"].as_f64(), record.amplitude_deg, "amplitude");
    assert_eq!(r["beat_error_unlock_ms"].as_f64(), record.beat_error_unlock_ms, "beat error");
    assert_eq!(r["beats_used"].as_u64(), Some(record.beats_used as u64), "beats read");
    assert!(record.rate_s_per_day.is_some(), "and it is a reading");
}

/// A live input whose sound stops for `gap_s` each time its own time
/// passes one of `stops`, fed to `s` from where `fed` left off up to
/// `to_s` of sound: each block stamped with when it would arrive.
fn feed_with_stops(s: &mut Session, audio: &tg::Audio, fed: &mut usize, to_s: f64, stops: &[f64], gap_s: f64) {
    use std::time::Duration;
    let rate = f64::from(audio.sample_rate);
    let frames = (audio.sample_rate / 10) as usize;
    let base = SystemTime::UNIX_EPOCH + Duration::from_secs(1_800_000_000);
    let to = ((to_s * rate) as usize).min(audio.samples.len());
    while *fed < to {
        let end = (*fed + frames).min(to);
        let end_s = end as f64 / rate;
        let late = gap_s * stops.iter().filter(|&&at| end_s > at).count() as f64;
        s.feed(Event::Audio(Block {
            samples: audio.samples[*fed..end].to_vec(),
            at: base + Duration::from_secs_f64(end_s + late),
        }));
        *fed = end;
    }
}

/// A take whose sound stopped while it was heard opens again with those
/// breaks where they were: the time lost is in its clock again, nothing is
/// read across a break, each is said, and a change of position after one
/// is made at its second. The replay joined the sound either side of each
/// break, and the take came out shorter by the time lost (DECISIONS 64).
#[test]
fn a_take_with_breaks_opens_again_with_them() {
    let dir = common::Scratch::new("breaks");
    let audio = watch(60.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 20.0,
        settle_s: 5.0,
        position: "DU".into(),
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    let (stops, gap_s) = ([20.0, 35.0], 3.0);
    let mut fed = 0;
    feed_with_stops(&mut s, &audio, &mut fed, 40.0, &stops, gap_s);
    s.set_position("CU");
    feed_with_stops(&mut s, &audio, &mut fed, 60.0, &stops, gap_s);
    let rec = s.stop().expect("the take's recorder");
    let heard = s.snapshot(120.0);
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    let kept = catalog::read_take(&take).expect("the take reads");
    assert_eq!(kept.breaks.len(), 2, "{:?}", kept.breaks);

    let bench = Config {
        settle_s: 5.0,
        average_s: 20.0,
        ..Default::default()
    };
    let again = Shared::take(&bench, &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    again.stop();
    let opened = lock(&again.session).snapshot(120.0);
    let numbers = |v: &Value| -> Vec<f64> { v.as_array().expect("a list").iter().map(num).collect() };
    // The take's length with the time lost, as heard.
    assert_eq!(num(&opened["recorded_s"]), num(&heard["recorded_s"]), "the take's length with its gaps");
    // A reading a second, none in the time lost: the seconds heard. Read
    // whole, as core reads a take, nothing is read across a break, so the
    // seconds at a gap's two edges have no reading; nor has the first, and
    // the newest is at the take's end (DECISIONS 105). The empty row in
    // each gap, where the Charts' lines break, is no second read
    // (DECISIONS 176).
    let whole = |v: &Value| -> Vec<f64> {
        let gaps = numbers(&v["trend"]["gaps"]);
        let rows = numbers(&v["trend"]["t_s"]).into_iter().enumerate();
        rows.filter(|&(i, t)| t.fract() == 0.0 && !gaps.contains(&(i as f64))).map(|(_, t)| t).collect()
    };
    let (was, now) = (whole(&heard), whole(&opened));
    let gaps = [(20.0, 23.0), (38.0, 41.0)];
    let in_a_gap = |t: f64| gaps.iter().any(|&(a, b)| t > a && t < b);
    let at_an_edge = |t: f64| t < 2.0 || gaps.iter().any(|&(a, b)| t == a || t == b);
    assert!(!was.iter().any(|&t| t > 20.0 && t < 23.0), "none in the first gap: {was:?}");
    assert!(!now.iter().any(|&t| in_a_gap(t)), "none in the gaps: {now:?}");
    let missed: Vec<f64> = was.iter().copied().filter(|&t| !at_an_edge(t) && !now.contains(&t)).collect();
    assert!(missed.is_empty(), "every second heard is read: {missed:?} missing from {now:?}");
    let more: Vec<f64> = now.iter().copied().filter(|&t| t < 66.0 && !was.contains(&t)).collect();
    assert!(more.is_empty(), "no second read that was not heard: {more:?}");
    // Where the readings start afresh (the move, the end of its settling),
    // as heard to a block of the microphone's; and, read whole, at each
    // break, where core's reading of a take cuts too.
    let (was, now) = (numbers(&heard["strip"]["breaks"]), numbers(&opened["strip"]["breaks"]));
    let breaks: Vec<f64> = now.iter().copied().filter(|&a| !was.iter().any(|b| (a - b).abs() <= 0.1 + 1e-9)).collect();
    assert_eq!(breaks, vec![20.0, 38.0], "opened: {now:?}, heard: {was:?}");
    assert_eq!(now.len(), was.len() + 2, "opened: {now:?}, heard: {was:?}");
    let said: Vec<&str> = opened["status"]["notices"]
        .as_array()
        .expect("notices")
        .iter()
        .filter_map(|n| n["text"].as_str())
        .collect();
    assert_eq!(said.iter().filter(|t| t.starts_with("The sound stopped for 3.0 s")).count(), 2, "{said:?}");
    let moved = |v: &Value| num(&v["strip"]["moves"][1]["at_s"]);
    assert!((moved(&opened) - moved(&heard)).abs() < 0.03, "moved at {} s, heard at {} s", moved(&opened), moved(&heard));
    let figure = |v: &Value, key: &str| num(&v["reading"][key]);
    println!(
        "heard {:+.3} s/d {:.2}° | opened {:+.3} s/d {:.2}°",
        figure(&heard, "rate_s_per_day"),
        figure(&heard, "amplitude_deg"),
        figure(&opened, "rate_s_per_day"),
        figure(&opened, "amplitude_deg")
    );
    assert!((figure(&opened, "rate_s_per_day") - figure(&heard, "rate_s_per_day")).abs() < 0.3);
    assert!((figure(&opened, "amplitude_deg") - figure(&heard, "amplitude_deg")).abs() < 1.5);
    let _ = std::fs::remove_dir_all(&dir);
}

/// A take whose sound stopped for longer than its trend has points, ten
/// minutes, opens again with a reading at every second heard, as one with
/// short breaks does: the time lost is in the opened take's clock, and
/// takes no share of the trend's points (DECISIONS 87 and 184). Counted,
/// its 640 s were thinned to a reading every other second.
#[test]
fn a_take_with_a_long_break_opens_with_a_reading_at_every_second_heard() {
    let dir = common::Scratch::new("long-break");
    let audio = watch(40.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 10.0,
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    let mut fed = 0;
    feed_with_stops(&mut s, &audio, &mut fed, 40.0, &[20.0], 600.0);
    let rec = s.stop().expect("the take's recorder");
    let heard = s.snapshot(120.0);
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");

    let again = Shared::take(&Config { average_s: 10.0, ..Default::default() }, &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    again.stop();
    let opened = lock(&again.session).snapshot(120.0);
    assert!(num(&opened["recorded_s"]) > 639.0, "the time lost in its clock: {}", opened["recorded_s"]);
    // A reading a second. The empty row in the gap, where the Charts' lines
    // break, is no second read, though it may fall on a whole second: the
    // opened take's is at 320 s (DECISIONS 176).
    let numbers = |v: &Value| -> Vec<f64> { v.as_array().expect("a list").iter().map(num).collect() };
    let whole = |v: &Value| -> Vec<f64> {
        let gaps = numbers(&v["trend"]["gaps"]);
        let rows = numbers(&v["trend"]["t_s"]).into_iter().enumerate();
        rows.filter(|&(i, t)| t.fract() == 0.0 && !gaps.contains(&(i as f64))).map(|(_, t)| t).collect()
    };
    let (was, now) = (whole(&heard), whole(&opened));
    // Nothing is read across the break, so its two edges have no reading;
    // nor has the first second.
    let at_an_edge = |t: f64| t < 2.0 || t == 20.0 || t == 620.0;
    let missed: Vec<f64> = was.iter().copied().filter(|&t| !at_an_edge(t) && !now.contains(&t)).collect();
    assert!(missed.is_empty(), "every second heard is read: {missed:?} missing from {now:?}");
    assert!(was.len() > 30, "heard: {was:?}");
    let _ = std::fs::remove_dir_all(&dir);
}

/// A take opens again read as it was heard: with the input clock's
/// correction, the Settle and the notches it was heard with, which core's
/// record of a take does not keep, and not with the bench's today. It
/// opened with today's: uncorrected, settling by today's Settle, and read
/// without a tone typed since (DECISIONS 65).
#[test]
fn a_take_opens_with_its_own_correction_settle_and_notches() {
    let dir = common::Scratch::new("own");
    let audio = watch(60.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 20.0,
        settle_s: 7.0,
        clock_ppm: Some(20.0),
        position: "DU".into(),
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    let mut fed = 0;
    feed_with_stops(&mut s, &audio, &mut fed, 25.0, &[], 0.0);
    s.set_position("CU");
    feed_with_stops(&mut s, &audio, &mut fed, 40.0, &[], 0.0);
    s.set_settle(4.0);
    s.set_position("CL");
    feed_with_stops(&mut s, &audio, &mut fed, 60.0, &[], 0.0);
    let rec = s.stop().expect("the take's recorder");
    let heard = s.snapshot(120.0);
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");

    // The bench today: no correction, another Settle, a tone typed.
    let bench = Config {
        settle_s: 20.0,
        average_s: 20.0,
        notch_hz: vec![9000.0],
        ..Default::default()
    };
    let again = Shared::take(&bench, &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    again.stop();
    let opened = lock(&again.session).snapshot(120.0);
    assert_eq!(opened["clock_ppm"], 20.0, "its correction");
    assert_eq!(lock(&again.session).notch_hz(), Vec::<f64>::new(), "read without any, as heard");
    let settles = |v: &Value| -> Vec<(f64, f64)> {
        v["strip"]["settles"].as_array().expect("settles").iter().map(|p| (num(&p[0]), num(&p[1]))).collect()
    };
    let (was, now) = (settles(&heard), settles(&opened));
    assert_eq!(was, [(25.0, 32.0), (40.0, 44.0)], "heard");
    assert_eq!(now.len(), was.len(), "opened {now:?}");
    for (a, b) in now.iter().zip(&was) {
        assert!((a.0 - b.0).abs() < 0.03 && (a.1 - b.1).abs() < 0.03, "settled {a:?}, heard {b:?}");
    }
    let rate = |v: &Value| num(&v["reading"]["rate_s_per_day"]);
    println!("heard {:+.3} s/d, opened {:+.3} s/d", rate(&heard), rate(&opened));
    assert!((rate(&opened) - rate(&heard)).abs() < 0.3, "20 ppm is 1.73 s/d");
    let _ = std::fs::remove_dir_all(&dir);
}

/// The microphone Android routes a take to is noted in it before its
/// first sound, and the Takes list names the take by it. Core's record
/// names the input asked for: "Microphone" where Android picks
/// (DECISIONS 68).
#[test]
fn a_take_names_the_microphone_android_routed_it_to() {
    let dir = common::Scratch::new("routed");
    let audio = watch(2.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        device: "Microphone".into(),
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let shared = Shared::microphone(&cfg).expect("a microphone's session starts");
    shared.set_input("11:USB Audio Device", "USB Audio Device (USB)", true);
    shared.push(audio.samples[..audio.sample_rate as usize].to_vec());
    std::thread::sleep(std::time::Duration::from_millis(300));
    let take = std::path::PathBuf::from(
        lock(&shared.session).snapshot(30.0)["status"]["take_dir"].as_str().expect("a take folder"),
    );
    shared.stop();
    let record: Value = serde_json::from_str(&std::fs::read_to_string(take.join(tg::take::RECORD)).unwrap()).unwrap();
    assert_eq!(record["device"], "Microphone", "core's record: the input asked for");
    let input = record["notes"]
        .as_array()
        .expect("notes")
        .iter()
        .find(|n| n["text"].as_str().is_some_and(|t| t.starts_with("input ")))
        .cloned()
        .expect("the input heard is noted");
    assert_eq!(input["text"], "input USB Audio Device (USB)");
    assert_eq!(num(&input["audio_s"]), 0.0, "before its first sound");
    let kept = catalog::read_take(&take).expect("the take reads");
    assert_eq!(kept.doc["device"], "USB Audio Device (USB)");
    let _ = std::fs::remove_dir_all(&dir);
}

/// Where Android names the microphone only after the take has begun, the
/// take notes the one assumed ("Microphone") and then the one named, which
/// is no move to another: the Takes list names the take by the one named.
/// It named it by the one assumed (DECISIONS 182).
#[test]
fn a_take_whose_microphone_is_named_late_is_listed_by_that_name() {
    let dir = common::Scratch::new("routed-late");
    let audio = watch(4.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        device: "Microphone".into(),
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    s.routed("unnamed", "Microphone", false);
    let mut fed = 0;
    feed_with_stops(&mut s, &audio, &mut fed, 2.0, &[], 0.0);
    s.routed("11:USB Audio Device", "USB Audio Device (USB)", true);
    feed_with_stops(&mut s, &audio, &mut fed, 4.0, &[], 0.0);
    let rec = s.stop().expect("the take's recorder");
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    let kept = catalog::read_take(&take).expect("the take reads");
    assert_eq!(kept.doc["device"], "USB Audio Device (USB)");
    let _ = std::fs::remove_dir_all(&dir);
}

/// The Rate card says when its figure is corrected for the input's clock,
/// and for which microphone the correction was typed, so a correction meant
/// for another can be seen. It said only when the clock was not corrected
/// (DECISIONS 73).
#[test]
fn the_rate_card_says_whose_clock_correction_it_is_read_with() {
    let audio = watch(30.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 20.0,
        clock_ppm: Some(12.0),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    s.routed("11:USB Audio Device", "USB Audio Device (USB)", true);
    let mut fed = 0;
    feed_with_stops(&mut s, &audio, &mut fed, 30.0, &[], 0.0);
    let clock = &s.snapshot(30.0)["cards"]["rate"]["clock"];
    let long = clock["long"].as_str().unwrap_or_else(|| panic!("the card says it is corrected: {clock}"));
    assert_eq!(long, "Corrected for the clock of USB Audio Device (USB), 12.0 ppm fast, as typed for it in Settings.");
    // With none, core's words for a clock not corrected, as before.
    let (_, plain) = heard(&Config { average_s: 20.0, ..Default::default() }, &audio);
    assert_eq!(plain["cards"]["rate"]["clock"]["short"], "input clock not corrected");
}

/// Android moves a take to another microphone as it listens (a USB one
/// pulled): the take notes the microphone heard after it, core's record of
/// it lists a break there named for that microphone, and the screen says
/// it (DECISIONS 69). Nothing followed such a move: the take ran on under
/// the first microphone's name.
#[test]
fn a_take_moved_to_another_microphone_breaks_there() {
    let dir = common::Scratch::new("moved");
    let audio = watch(20.0, 28_800, 270.0, 5.0, 0.4);
    let rate = audio.sample_rate;
    let cfg = Config {
        sample_rate: rate,
        average_s: 20.0,
        device: "Microphone".into(),
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    s.routed("11:USB Audio Device", "USB Audio Device (USB)", true);
    let mut fed = 0;
    feed_with_stops(&mut s, &audio, &mut fed, 10.0, &[], 0.0);
    s.reroute("Built-In Microphone (bottom)", false, true);
    feed_with_stops(&mut s, &audio, &mut fed, 20.0, &[], 0.0);
    let rec = s.stop().expect("the take's recorder");
    let snap = s.snapshot(30.0);
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");

    let said: Vec<&str> = snap["status"]["notices"].as_array().unwrap().iter().filter_map(|n| n["text"].as_str()).collect();
    assert!(said.contains(&"The sound now comes from Built-In Microphone (bottom)."), "{said:?}");
    let record: Value = serde_json::from_str(&std::fs::read_to_string(take.join(tg::take::RECORD)).unwrap()).unwrap();
    let inputs: Vec<(f64, &str)> = record["notes"]
        .as_array()
        .unwrap()
        .iter()
        .filter_map(|n| Some((n["audio_s"].as_f64()?, n["text"].as_str()?.strip_prefix("input ")?)))
        .collect();
    assert_eq!(inputs, [(0.0, "USB Audio Device (USB)"), (10.0, "Built-In Microphone (bottom)")]);
    let breaks = record["breaks"].as_array().expect("a break listed");
    assert_eq!(breaks.len(), 1, "{breaks:?}");
    assert_eq!(breaks[0]["frame"], 10 * u64::from(rate), "{}", breaks[0]);
    assert_eq!(breaks[0]["device"], "Built-In Microphone (bottom)", "named for the microphone after it");
    // The take is listed by the microphone it began on.
    assert_eq!(catalog::read_take(&take).expect("the take reads").doc["device"], "USB Audio Device (USB)");
    // Opened again, the move is said as it was, not as a glitch.
    let bench = Config {
        average_s: 20.0,
        ..Default::default()
    };
    let again = Shared::take(&bench, &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    again.stop();
    let opened = lock(&again.session).snapshot(30.0);
    let said_again: Vec<&str> = opened["status"]["notices"].as_array().unwrap().iter().filter_map(|n| n["text"].as_str()).collect();
    assert!(said_again.contains(&"The sound now comes from Built-In Microphone (bottom)."), "{said_again:?}");
    assert!(!said_again.contains(&tg::breaks::GLITCH_TEXT), "{said_again:?}");
    let _ = std::fs::remove_dir_all(&dir);
}

/// Nothing is read across a move to another microphone: core's readings
/// start afresh there, as at a glitch. Stopped ten seconds after a move,
/// the take's last reading over 20 s reaches back no further than the
/// move; with no break it reached across (DECISIONS 69). At Stop the take
/// is read as a file, so this does not hang on how far the live readings
/// trail a sound fed this fast.
#[test]
fn nothing_is_read_across_a_move_to_another_microphone() {
    let audio = watch(40.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 20.0,
        ..Default::default()
    };
    let span = |moved: bool| {
        let mut s = Session::new(&cfg, true).expect("a session starts");
        s.routed("11:USB Audio Device", "USB Audio Device (USB)", true);
        let mut fed = 0;
        feed_with_stops(&mut s, &audio, &mut fed, 30.0, &[], 0.0);
        if moved {
            s.reroute("Built-In Microphone (bottom)", false, true);
        }
        feed_with_stops(&mut s, &audio, &mut fed, 40.0, &[], 0.0);
        let _ = s.stop();
        num(&s.snapshot(30.0)["reading"]["span_s"])
    };
    let (across, apart) = (span(false), span(true));
    println!("stopped: span {across:.2} s with no move, {apart:.2} s with one");
    assert!(apart <= 10.0, "the last reading reaches back to the move, no further: {apart:.1} s");
    assert!(across > 15.0, "with no move the same reading reaches across: {across:.1} s");
}

/// A take moved to a microphone whose clock correction differs from the
/// one it is read with is read with none from then on, the whole take, and
/// the screen says so: the figures on show move by the difference. Only the
/// take's note said it (DECISIONS 74). One whose correction stands keeps it.
#[test]
fn a_correction_set_aside_by_a_move_is_said() {
    let audio = watch(20.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 20.0,
        clock_ppm: Some(12.0),
        ..Default::default()
    };
    let heard = |keeps_clock: bool| {
        let mut s = Session::new(&cfg, true).expect("a session starts");
        s.routed("11:USB Audio Device", "USB Audio Device (USB)", true);
        let mut fed = 0;
        feed_with_stops(&mut s, &audio, &mut fed, 10.0, &[], 0.0);
        s.reroute("Built-In Microphone (bottom)", false, keeps_clock);
        feed_with_stops(&mut s, &audio, &mut fed, 20.0, &[], 0.0);
        s.snapshot(30.0)
    };
    let said = |snap: &Value| -> Vec<String> {
        snap["status"]["notices"].as_array().unwrap().iter().filter_map(|n| n["text"].as_str().map(str::to_string)).collect()
    };
    let aside = heard(false);
    assert!(aside["clock_ppm"].is_null(), "read with none: {}", aside["clock_ppm"]);
    // Said whole, as the status line shows it: a lost continuation once put 18 spaces in it.
    let sentence = "Its clock correction is set aside: the two microphones' differ, and one cannot serve the whole take, which is now read on the input's own clock.";
    assert!(said(&aside).iter().any(|t| t == sentence), "{:?}", said(&aside));
    assert_eq!(aside["cards"]["rate"]["clock"]["short"], "input clock not corrected");
    let kept = heard(true);
    assert_eq!(kept["clock_ppm"], 12.0);
    assert!(!said(&kept).iter().any(|t| t == sentence));
}

/// A microphone whose plug does not hold: its sound stops for 1.2 s after
/// every 1.4 s, as a USB microphone's did on a tablet for an hour and a
/// quarter (DECISIONS.md, 38). One stop is a break and no more. With the
/// third in half a minute the status says that the microphone keeps
/// cutting out, how often, and what to do about one that plugs in. Once
/// the sound has held for half a minute it says so no longer, and a
/// stopped take does not say it at all.
#[test]
fn a_microphone_that_keeps_cutting_out_is_said_to() {
    let audio = watch(60.0, 21_600, 270.0, 5.0, 0.4);
    let stops = [5.0, 6.4, 7.8];
    let gap_s = 1.2;
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 20.0,
        ..Default::default()
    };
    let said = |s: &Session| s.snapshot(30.0)["status"]["cutting_out"].clone();

    let mut s = Session::new(&cfg, true).expect("a session starts");
    s.set_input("usb", "USB microphone", true);
    let mut fed = 0;
    // Core judges a stop once as much sound again has come after it.
    feed_with_stops(&mut s, &audio, &mut fed, 7.0, &stops, gap_s);
    assert_eq!(s.snapshot(30.0)["status"]["notices"].as_array().unwrap().len(), 1);
    assert!(said(&s).is_null(), "one stop is not said: {}", said(&s));
    feed_with_stops(&mut s, &audio, &mut fed, 12.0, &stops, gap_s);
    let third = said(&s);
    assert_eq!(third["times"], 3, "{third}");
    assert_eq!(num(&third["over_s"]), 30.0);
    assert_eq!(
        third["text"],
        "The microphone keeps cutting out, 3 times in the last 30 s: unplug it and plug it in again"
    );
    // Each is still a break of its own, said where it was and left out.
    let snap = s.snapshot(30.0);
    let notices = snap["status"]["notices"].as_array().unwrap();
    assert_eq!(notices.len(), 3, "{notices:?}");
    assert!(notices.iter().all(|n| n["text"].as_str().is_some_and(|t| t.starts_with("The sound stopped for 1.2 s"))));
    // The take's clock has the 3.6 s lost in it, and the first stop ended
    // at 6.2 s of it. At 31 s of sound (34.6 s of the take) all three lie
    // within half a minute; at 34 s (37.6 s), two.
    feed_with_stops(&mut s, &audio, &mut fed, 31.0, &stops, gap_s);
    assert_eq!(said(&s)["times"], 3, "{}", said(&s));
    feed_with_stops(&mut s, &audio, &mut fed, 34.0, &stops, gap_s);
    assert!(said(&s).is_null(), "the sound has held: {}", said(&s));
    assert!(s.snapshot(30.0)["reading"]["rate_s_per_day"].is_number(), "and the watch is read");

    // An input that does not plug in is not told to be plugged in again;
    // and a stopped take says nothing of it.
    let mut s = Session::new(&cfg, true).expect("a session starts");
    let mut fed = 0;
    feed_with_stops(&mut s, &audio, &mut fed, 12.0, &stops, gap_s);
    assert_eq!(said(&s)["text"], "The sound keeps cutting out, 3 times in the last 30 s");
    let _ = s.stop();
    assert!(said(&s).is_null(), "{}", said(&s));
}

/// The same from a take's first second, with the take's steady tones
/// looked for: no look can be finished in 1.4 s of sound, the sound held
/// for one is given to core when it has waited long enough, and the
/// stops in it are counted then.
#[test]
fn cutting_out_from_the_first_second_is_said_with_tones_looked_for() {
    let audio = watch(30.0, 21_600, 270.0, 5.0, 0.4);
    let stops: Vec<f64> = (0..21).map(|i| 1.0 + 1.4 * f64::from(i)).collect();
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 20.0,
        find_tones: true,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    s.set_input("usb", "USB microphone", true);
    let mut fed = 0;
    feed_with_stops(&mut s, &audio, &mut fed, 8.0, &stops, 1.2);
    let snap = s.snapshot(30.0);
    assert_eq!(snap["status"]["tones"]["finding"], false, "{}", snap["status"]["tones"]);
    let said = &snap["status"]["cutting_out"];
    assert!(said["times"].as_u64().is_some_and(|n| n >= 3), "{said}");
    feed_with_stops(&mut s, &audio, &mut fed, 30.0, &stops, 1.2);
    // 2.6 s from one stop to the next: eleven or twelve in half a minute.
    let said = s.snapshot(30.0)["status"]["cutting_out"].clone();
    assert!(matches!(said["times"].as_u64(), Some(11 | 12)), "{said}");
}

/// The Tick Tock Profile and the Scope are core's: each side's typical
/// sound with the marks the engine read on it, and the latest beats'
/// sound in a window round each.
#[test]
fn the_profile_and_the_scope_are_cores() {
    let audio = watch(40.0, 28_800, 270.0, 5.0, 0.4);
    let (s, _) = heard(&Config::default(), &audio);
    let fs = f64::from(audio.sample_rate);

    let p = s.profiles(false);
    let names = p["fact_names"].as_array().expect("fact names");
    assert_eq!(names.len(), tg::profile::FACT_NAMES.len());
    for side in ["tick", "tock"] {
        let side = &p[side];
        assert!(side.is_object(), "a profile for each side: {side}");
        let median = side["median"].as_array().expect("a curve");
        assert!(median.len() > 100 && median.len() <= 480, "{} points", median.len());
        assert_eq!(side["p10"].as_array().map(Vec::len), Some(median.len()));
        assert_eq!(side["p90"].as_array().map(Vec::len), Some(median.len()));
        assert!(num(&side["beats"]) >= 4.0, "over the latest beats: {}", side["beats"]);
        assert!(num(&side["step_ms"]) > 0.0);
        // The unlock comes before the drop, on the curve's own time.
        let (unlock, drop) = (num(&side["unlock_ms"]), num(&side["drop_ms"]));
        let end = num(&side["t0_ms"]) + num(&side["step_ms"]) * median.len() as f64;
        assert!(unlock < drop, "unlock {unlock} ms, drop {drop} ms");
        assert!(unlock >= num(&side["t0_ms"]) && drop <= end, "{unlock}..{drop} in the curve");
        assert_eq!(side["facts"].as_array().map(Vec::len), Some(names.len()));
    }
    // The two sides against core's own profiles of the same beats.
    let mut live = LiveAnalyzer::new(audio.sample_rate, LiveConfig::default());
    for block in audio.samples.chunks((audio.sample_rate / 50) as usize) {
        live.push(block);
    }
    live.settle();
    let [tick, _] = live.tick_profiles();
    let tick = tick.as_ref().expect("core gives a Tick profile");
    assert!((num(&p["tick"]["unlock_ms"]) - tick.unlock_ms.expect("an unlock")).abs() < 0.05);
    assert!((num(&p["tick"]["drop_ms"]) - tick.drop_ms.expect("a drop")).abs() < 0.05);

    // Where the three sounds rise: core's own times, named in order.
    let sounds = p["tick"]["sounds"].as_array().expect("sounds");
    let core_sounds: Vec<(&str, f64)> = [
        ("Unlock Sound", tick.sound1_ms),
        ("Impulse Sound", tick.sound2_ms),
        ("Drop Sound", tick.sound3_ms),
    ]
    .into_iter()
    .filter_map(|(name, ms)| Some((name, ms?)))
    .collect();
    assert!(core_sounds.len() >= 2, "core tells the sounds apart: {core_sounds:?}");
    assert_eq!(sounds.len(), core_sounds.len());
    for (mark, (name, ms)) in sounds.iter().zip(&core_sounds) {
        assert_eq!(mark["name"], *name);
        assert!((num(&mark["ms"]) - ms).abs() < 0.05, "{name}: {} against {ms}", mark["ms"]);
    }
    let times: Vec<f64> = sounds.iter().map(|m| num(&m["ms"])).collect();
    assert!(times.windows(2).all(|w| w[0] < w[1]), "in the order they sound: {times:?}");
    let edges: Vec<&str> = p["tick"]["edges"]
        .as_array()
        .unwrap()
        .iter()
        .filter_map(|e| e["name"].as_str())
        .collect();
    assert_eq!(edges, ["Unlock", "Drop", "Peak"]);

    // The level's scale: as it is, from nothing to a little over the
    // loudest point of either side, with marks at round steps.
    assert_eq!(p["scale"], "linear");
    let loudest = ["tick", "tock"]
        .iter()
        .flat_map(|side| p[*side]["p90"].as_array().unwrap().iter().map(num))
        .fold(0.0_f64, f64::max);
    assert_eq!(num(&p["y_lo"]), 0.0);
    assert!((num(&p["y_hi"]) - loudest * 1.08).abs() < 1e-6);
    let marks = p["marks"].as_array().expect("marks");
    assert!(!marks.is_empty());
    assert!(marks.iter().all(|m| num(&m["v"]) > 0.0 && num(&m["v"]) <= num(&p["y_hi"])));

    // In decibels below that loudest point, floored at -50 dB.
    let db = s.profiles(true);
    assert_eq!(db["scale"], "decibels");
    assert_eq!((num(&db["y_lo"]), num(&db["y_hi"])), (-50.0, 3.0));
    let texts: Vec<&str> = db["marks"]
        .as_array()
        .unwrap()
        .iter()
        .filter_map(|m| m["text"].as_str())
        .collect();
    assert_eq!(
        texts,
        ["\u{2212}50 dB", "\u{2212}40 dB", "\u{2212}30 dB", "\u{2212}20 dB", "\u{2212}10 dB", "0 dB"]
    );
    let top_db = ["tick", "tock"]
        .iter()
        .flat_map(|side| db[*side]["p90"].as_array().unwrap().iter().map(num))
        .fold(f64::NEG_INFINITY, f64::max);
    assert!(top_db.abs() < 1e-9, "the loudest point is 0 dB: {top_db}");
    for side in ["tick", "tock"] {
        let linear: Vec<f64> = p[side]["median"].as_array().unwrap().iter().map(num).collect();
        let scaled: Vec<f64> = db[side]["median"].as_array().unwrap().iter().map(num).collect();
        assert_eq!(linear.len(), scaled.len());
        for (x, d) in linear.iter().zip(&scaled) {
            let want = (20.0 * (x.max(1e-12) / loudest).log10()).max(-50.0);
            assert!((d - want).abs() < 1e-3, "{x} is {want} dB, not {d}");
        }
        let floor = (20.0 * (num(&p[side]["floor"]) / loudest).log10()).max(-50.0);
        assert!((num(&db[side]["floor"]) - floor).abs() < 1e-3);
        // The marks are in time, whatever the level's scale.
        assert_eq!(db[side]["sounds"], p[side]["sounds"]);
        assert_eq!(db[side]["unlock_ms"], p[side]["unlock_ms"]);
    }
    // On one clock the two sides stand the drop's beat error apart.
    let shared = p["shared_clock_ms"].as_array().expect("the shared clock");
    assert!((num(&shared[0]) + num(&shared[1])).abs() < 1e-12);

    // The Scope at the span the pane starts with: 14 ms before the drop
    // to 6 ms after, the latest eight beats a side.
    let (before, after, ring) = (0.014, 0.006, 8);
    let scope = s.scope("20", ring);
    assert_eq!(scope["span"], "20");
    assert_eq!(num(&scope["t0_ms"]), -14.0);
    assert!((num(&scope["span_ms"]) - 20.0).abs() < 1e-9);
    assert!((num(&scope["step_ms"]) - 1000.0 / fs).abs() < 1e-9);
    assert_eq!((scope["pairs"].as_bool(), scope["marks"].as_bool(), scope["split"].as_bool()), (Some(false), Some(true), Some(true)));
    assert_eq!(num(&scope["grid_ms"]), 2.0);
    let units = num(&scope["units"]);
    for side in ["tick", "tock"] {
        let traces = scope[side].as_array().expect("traces");
        assert_eq!(traces.len(), ring, "the latest {ring} beats of the {side}");
        let mut loudest = 0.0_f64;
        for t in traces {
            let t: Vec<f64> = t.as_array().expect("a trace").iter().map(num).collect();
            assert!((t.len() as f64 - (before + after) * fs).abs() <= 2.0, "{} samples in a trace", t.len());
            loudest = t.iter().fold(loudest, |m, v| m.max(v.abs()));
            // High-passed: a trace swings about zero.
            let mean = t.iter().sum::<f64>() / t.len() as f64;
            assert!(mean.abs() < units / 10.0, "about zero: mean {mean}");
        }
        // The row is scaled to its own loudest sample.
        assert_eq!(loudest, units, "the {side}'s loudest sample is the row's top");
    }

    // A long span comes as the lowest and highest of each run of samples,
    // in one row from a tick through the beats after it.
    let long = s.scope("400", 4);
    assert_eq!((long["pairs"].as_bool(), long["marks"].as_bool(), long["split"].as_bool()), (Some(true), Some(false), Some(false)));
    assert_eq!(num(&long["grid_ms"]), 50.0);
    assert_eq!(long["tock"].as_array().map(Vec::len), Some(0));
    let ticks = long["tick"].as_array().expect("traces");
    assert_eq!(ticks.len(), 4);
    for t in ticks {
        let t: Vec<f64> = t.as_array().unwrap().iter().map(num).collect();
        assert!(t.len() <= 1200 + 2 && t.len() > 1000, "{} points", t.len());
        assert!(t.chunks(2).all(|pair| pair[0] <= pair[1]), "each pair is lowest then highest");
        // The window spans the tick, the tock and the next tick: three
        // loud moments, at the drop and every beat after it.
        let step = num(&long["step_ms"]);
        let at = |ms: f64| ((ms - num(&long["t0_ms"])) / step).round() as usize * 2;
        for beat_ms in [0.0, 125.0, 250.0] {
            let near = &t[at(beat_ms - 3.0)..at(beat_ms + 6.0)];
            let quiet = &t[at(beat_ms + 40.0)..at(beat_ms + 80.0)];
            let peak = |x: &[f64]| x.iter().fold(0.0_f64, |m, v| m.max(v.abs()));
            assert!(peak(near) > 4.0 * peak(quiet), "a beat at {beat_ms} ms: {} over {}", peak(near), peak(quiet));
        }
    }
    // One Beat is a beat period long at the rate heard.
    let beat = s.scope("beat", 1);
    assert!((num(&beat["span_ms"]) - 125.0).abs() < 1e-6, "one beat at 28800 bph: {}", beat["span_ms"]);
    // A name the pane doesn't have is the span it starts with.
    assert_eq!(s.scope("nonsense", 1)["span"], "20");
}

/// Where a kept take is left on the device for `scripts/take-crosscheck.sh`,
/// which reads it with the released command line.
const KEPT_FOR_THE_CLI: &str = "/data/local/tmp/tgbridge-kept-take";

fn copy_dir(from: &std::path::Path, to: &std::path::Path) {
    let _ = std::fs::remove_dir_all(to);
    std::fs::create_dir_all(to).unwrap();
    for e in std::fs::read_dir(from).unwrap().flatten() {
        std::fs::copy(e.path(), to.join(e.file_name())).unwrap();
    }
}

/// A kept take is listed with what its `session.json` records, and opens
/// again as it was heard: the same watch, calibre and positions, each
/// change of position at its second, and the same figures.
#[test]
fn a_kept_take_is_listed_and_opens_again_as_it_was_heard() {
    let dir = common::Scratch::new("takes");
    let cfg = Config {
        save_dir: Some(dir.to_string_lossy().into_owned()),
        watch: "Bench Watch".into(),
        calibre: "ETA 2824-2".into(),
        software: "tgbridge test".into(),
        settle_s: 5.0,
        ..Default::default()
    };
    let demo = Demo {
        rate_s_per_day: -7.0,
        amplitude_deg: 255.0,
        lift_deg: 50.0,
        seconds: 50.0,
        speed: 20.0,
        ..Default::default()
    };
    let shared = Shared::demo(&cfg, &demo).expect("the demo watch starts");
    let started = std::time::Instant::now();
    let mut moved = false;
    while !lock(&shared.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the demo watch never ended");
        if !moved && shared.meter()[1] >= 20.0 {
            lock(&shared.session).set_position("crown up");
            moved = true;
        }
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    shared.stop();
    let heard = lock(&shared.session).snapshot(30.0);
    let take = std::path::PathBuf::from(heard["status"]["take_dir"].as_str().expect("a take folder"));
    let moved_at = num(&heard["strip"]["moves"][1]["at_s"]);
    // Stop closed its hour as a WAV; kept, it is kept as FLAC after, as the app does.
    let held = catalog::holding_wav(&dir);
    assert_eq!(held, serde_json::json!([take.to_string_lossy()]), "{held}");
    assert_eq!(catalog::keep_as_flac(&take)["hours"], 1);
    assert_eq!(catalog::holding_wav(&dir), serde_json::json!([]));

    // The Takes pane's list of the folder.
    let listed = catalog::takes(&dir.to_string_lossy());
    let takes = listed["takes"].as_array().expect("takes");
    assert_eq!(takes.len(), 1, "{listed}");
    let t = &takes[0];
    println!("listed: {t}");
    assert_eq!(t["watch"], "Bench Watch");
    assert_eq!(t["calibre"], "ETA 2824-2");
    assert_eq!(t["positions"], serde_json::json!(["DU", "CU"]));
    assert_eq!(t["position"], "CU", "the latest position");
    assert_eq!(t["length_text"], "0:50");
    // Its start, as core's recorder wrote it: the app writes it in the tablet's own time.
    assert!(t["started_utc"].as_str().is_some_and(|d| d.ends_with('Z')), "its start: {}", t["started_utc"]);
    let figures = t["figures"].as_str().expect("the readings kept at its end");
    assert!(figures.starts_with("rate \u{2212}7.") && figures.contains("amplitude 25"), "{figures}");
    let names: Vec<&str> = t["files"]
        .as_array()
        .expect("files")
        .iter()
        .filter_map(|f| f["name"].as_str())
        .collect();
    assert_eq!(names, ["audio-001.flac", "session.json"], "no clock log");
    assert!(num(&t["bytes"]) > 100_000.0);
    if cfg!(target_os = "android") {
        copy_dir(&take, std::path::Path::new(KEPT_FOR_THE_CLI));
    }

    // Opened again, with other settings on the bench: the take's own win.
    let bench = Config {
        watch: "Another Watch".into(),
        position: "CR".into(),
        settle_s: 5.0,
        ..Default::default()
    };
    let again = Shared::take(&bench, &take).expect("the take opens");
    assert_eq!(again.kind, "take");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    again.stop();
    let opened = lock(&again.session).snapshot(30.0);
    assert_eq!(opened["watch"], "Bench Watch");
    assert_eq!(opened["calibre"], "ETA 2824-2");
    assert_eq!(num(&opened["cards"]["lift"]["deg"]), 50.0, "the calibre's lift");
    assert_eq!(num(&opened["recorded_s"]), 50.0);
    assert!(opened["status"]["take_dir"].is_null(), "not recorded again");
    let moves = opened["strip"]["moves"].as_array().expect("moves");
    let codes: Vec<&str> = moves.iter().filter_map(|m| m["code"].as_str()).collect();
    assert_eq!(codes, ["DU", "CU"]);
    // A replay's blocks are a fiftieth of a second: the move is made at
    // the first of them past its second.
    let again_at = num(&moves[1]["at_s"]);
    assert!((again_at - moved_at).abs() < 0.06, "moved at {again_at}, first at {moved_at}");
    let (rate, amp) = (num(&heard["reading"]["rate_s_per_day"]), num(&heard["reading"]["amplitude_deg"]));
    let (rate2, amp2) = (num(&opened["reading"]["rate_s_per_day"]), num(&opened["reading"]["amplitude_deg"]));
    println!("heard {rate:+.3} s/d {amp:.2}° | opened again {rate2:+.3} s/d {amp2:.2}°");
    assert!((rate - rate2).abs() < 0.3 && (amp - amp2).abs() < 1.5);
    // Its positions read as a take's own table reads them.
    let table = lock(&again.session).positions_doc();
    assert_eq!(table["kind"], "take");
    assert_eq!(table["read"], 2);
    let _ = std::fs::remove_dir_all(&dir);
}

/// A copy of the take `take` in the folder `to`, with `sound` kept as a
/// take's hours are: `audio-001`, `audio-002` and on, each the stretch of
/// samples given, as FLAC or left a WAV (as an hour that could not be
/// converted is). Its `session.json` is the take's, with those files
/// listed as its segments.
fn kept_in_hours(take: &std::path::Path, to: &std::path::Path, sound: &tg::Audio, hours: &[(std::ops::Range<usize>, bool)]) {
    let _ = std::fs::remove_dir_all(to);
    std::fs::create_dir_all(to).unwrap();
    let mut segments = Vec::new();
    for (i, (part, as_flac)) in hours.iter().enumerate() {
        let wav = to.join(format!("audio-{:03}.wav", i + 1));
        let samples = sound.samples[part.clone()].to_vec();
        tg::audio::write_wav(&wav, &tg::Audio { samples, sample_rate: sound.sample_rate }).unwrap();
        let file = if *as_flac { tg::flac::keep_as_flac(&wav).unwrap() } else { wav };
        segments.push(file.file_name().unwrap().to_string_lossy().into_owned());
    }
    let mut record: Value =
        serde_json::from_str(&std::fs::read_to_string(take.join(tg::take::RECORD)).unwrap()).unwrap();
    record["segments"] = serde_json::json!(segments);
    std::fs::write(to.join(tg::take::RECORD), record.to_string()).unwrap();
}

/// A lift picked while a take is read whole holds once it is read: the read
/// began with the lift before, and the engine made from it is brought to
/// the one picked, as the desktop app brings an opened take's engine to a
/// change made while it opened (DECISIONS 105).
#[test]
fn a_lift_picked_while_a_take_is_read_whole_holds() {
    let dir = common::Scratch::new("read-lift");
    let audio = watch(30.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    feed(&mut s, &audio.samples, audio.sample_rate);
    let rec = s.stop().expect("the take's recorder");
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    let kept = catalog::read_take(&take).expect("the take reads");

    let mut opened = Session::new(&Config { sample_rate: audio.sample_rate, ..Default::default() }, false).expect("a session");
    opened.begin_reading();
    let settings = opened.whole_settings();
    let read = tg::take::open_files(&kept.sound, None, &settings, |_| Ok(None), |_| Ok(None), |_, _| {}).expect("read whole");
    // Picked as it is read.
    opened.retune(None, Some(44.0), "");
    opened.read_whole(read, &kept, &settings.stream, None);
    opened.opened();
    let snap = opened.snapshot(30.0);
    assert_eq!(num(&snap["cards"]["lift"]["deg"]), 44.0, "the lift picked");
    let amplitude = num(&snap["reading"]["amplitude_deg"]);
    println!("read at 52°, made at 44°: {amplitude:.1}°");
    assert!(amplitude < 260.0, "read at 44°, the amplitude falls: {amplitude}");
}

/// A take heard with a wrong beat rate set by hand, 28,800 for a watch at
/// 21,600, kept, and kept as it was heard.
fn heard_at_a_wrong_rate(dir: &std::path::Path) -> std::path::PathBuf {
    let audio = watch(40.0, 21_600, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        bph: Some(28_800),
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    feed(&mut s, &audio.samples, audio.sample_rate);
    let rec = s.stop().expect("the take's recorder");
    rec.finish_as_flac(s.result_doc()).expect("the take is finished")
}

/// A beat rate picked on a take opened from Takes reads it whole again at
/// that rate, as the desktop app reads a take on show again: a take heard
/// at a wrong rate set by hand, put right once it is open, reads right.
/// Asked of its engine, core began its beats again on sound that would
/// never come, and the take showed "No Beats Heard" (DECISIONS 106).
#[test]
fn a_rate_picked_on_an_opened_take_reads_it_again_at_that_rate() {
    let dir = common::Scratch::new("rate-again");
    let take = heard_at_a_wrong_rate(&dir);
    let again = Shared::take(&Config::default(), &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    again.stop();
    again.change(|s| s.set_bph(Some(21_600)));
    // Read again: the reading at the rate picked, its beats on the strip.
    let started = std::time::Instant::now();
    let rate = loop {
        let snap = lock(&again.session).snapshot(30.0);
        let beats = snap["strip"]["beats"].as_array().map_or(0, Vec::len);
        if let Some(rate) = snap["reading"]["rate_s_per_day"].as_f64().filter(|_| beats > 0 && snap["reading"]["bph"] == 21_600) {
            break rate;
        }
        assert!(started.elapsed().as_secs() < 30, "never read again at 21,600: {}", snap["cards"]["rate"]);
        std::thread::sleep(std::time::Duration::from_millis(20));
    };
    println!("put right to 21,600 bph once open: {rate:+.3} s/d");
    assert!((rate - 5.0).abs() < 0.3, "{rate}");
}

/// A take read whole is made the session's at the settings its read was
/// made at, its beats found at them, whatever was picked as it was read: a
/// beat rate picked then reads it again (DECISIONS 106), and until then the
/// take on show is the read made (DECISIONS 185).
#[test]
fn a_take_read_whole_is_made_at_the_settings_it_was_read_at() {
    let dir = common::Scratch::new("made-as-read");
    let take = heard_at_a_wrong_rate(&dir);
    let kept = catalog::read_take(&take).expect("the take reads");
    let mut opened = Session::new(&Config { sample_rate: 48_000, bph: Some(28_800), ..Default::default() }, false)
        .expect("a session");
    opened.begin_reading();
    let settings = opened.whole_settings();
    let read = tg::take::open_files(&kept.sound, None, &settings, |_| Ok(None), |_| Ok(None), |_, _| {})
        .expect("read whole");
    // Picked as it is read.
    opened.set_bph(Some(21_600));
    opened.read_whole(read, &kept, &settings.stream, None);
    opened.opened();
    let snap = opened.snapshot(30.0);
    assert_eq!(snap["reading"]["bph_set"], 28_800, "made at the rate it was read at");
}

/// While a take on show is read whole again, the strip, the charts and
/// the take's length go by the take on show, read before; how far the
/// read again has got is given beside it, for the Listen card. The length
/// was the read's progress, so the strip's time went back to it and drew
/// no beats until the read was made. A take first read whole, with
/// nothing on show yet, still gives its progress as its length.
#[test]
fn a_take_read_again_keeps_the_take_on_show_on_the_strip() {
    let dir = common::Scratch::new("read-again-shown");
    let take = heard_at_a_wrong_rate(&dir);
    let kept = catalog::read_take(&take).expect("the take reads");
    let mut opened = Session::new(&Config { sample_rate: 48_000, ..Default::default() }, false).expect("a session");
    // First read whole, 3 s in: its progress is its length.
    opened.begin_reading();
    opened.reading_to(3.0);
    let first = opened.snapshot(30.0);
    assert_eq!(num(&first["recorded_s"]), 3.0);
    assert_eq!(first["read_text"], "0:03");
    let settings = opened.whole_settings();
    let read = tg::take::open_files(&kept.sound, None, &settings, |_| Ok(None), |_| Ok(None), |_, _| {})
        .expect("read whole");
    opened.read_whole(read, &kept, &settings.stream, None);
    opened.opened();
    let shown = opened.snapshot(30.0);
    let length = num(&shown["recorded_s"]);
    assert!(length > 30.0, "the take on show: {length} s");
    assert!(shown["read_text"].is_null(), "no read under way");
    let beats = |snap: &Value| snap["strip"]["beats"].as_array().map_or(0, Vec::len);
    assert!(beats(&shown) > 0, "its strip");
    // Read again, 5 s in.
    opened.begin_reading();
    opened.reading_to(5.0);
    let snap = opened.snapshot(30.0);
    assert_eq!(snap["being_read"], true);
    assert_eq!(num(&snap["recorded_s"]), length, "the take on show, not the read's 5 s");
    assert_eq!(snap["recorded_text"], shown["recorded_text"]);
    assert_eq!(snap["read_text"], "0:05", "how far the read again has got");
    assert_eq!(beats(&snap), beats(&shown), "its strip still drawn");
}

/// A take read whole again says which side's unlock is the earlier by its
/// own readings, as a take first opened does. What the read before had
/// said of it was kept, said again at the beat rate picked, so the read
/// again's one closing reading could not turn it round: where the read
/// again named the sides the other way, its rows at the unlock stood the
/// wrong way round while the card gave the unlock's beat error
/// (DECISIONS 118). Core names each read's Tick so that its beat error
/// starts positive; the read again is given a take of the same watch with
/// the other side's drop the late one, so it names that side Tick, and
/// the unlock that leads is the Tock's.
#[test]
fn a_take_read_again_says_afresh_which_sides_unlock_is_the_earlier() {
    let dir = common::Scratch::new("sides-afresh");
    // One side's unlock 3 ms early, the late drop on it or on the other.
    let take = |name: &str, beat_error: f64| {
        let synth = SynthConfig {
            duration_s: 60.0,
            bph: 21_600,
            rate_s_per_day: 5.0,
            beat_error_ms: beat_error,
            even_unlock_lead_s: 0.003,
            ..Default::default()
        };
        let audio = tg::synth::generate(&synth, |_| 270.0, |_| 0.0);
        let cfg = Config {
            sample_rate: audio.sample_rate,
            save_dir: Some(dir.join(name).to_string_lossy().into_owned()),
            software: "tgbridge test".into(),
            ..Default::default()
        };
        let mut s = Session::new(&cfg, false).expect("a session starts");
        feed(&mut s, &audio.samples, audio.sample_rate);
        let rec = s.stop().expect("the take's recorder");
        let kept = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
        catalog::read_take(&kept).expect("the take reads")
    };
    let first = take("first", 0.4);
    let other = take("other", -0.4);
    let read = |s: &mut Session, kept: &catalog::Kept| {
        s.begin_reading();
        let settings = s.whole_settings();
        let read = tg::take::open_files(&kept.sound, None, &settings, |_| Ok(None), |_| Ok(None), |_, _| {})
            .expect("read whole");
        s.read_whole(read, kept, &settings.stream, None);
        s.read_trend_now();
        s.opened();
    };
    // The rows at the unlock: how much earlier the Tick's stands, ms.
    let apart = |snap: &Value| {
        let beats = snap["strip"]["beats"].as_array().expect("beats");
        let mean = |side: f64| {
            let leads: Vec<f64> = beats.iter().filter(|b| num(&b[2]) == side).map(|b| num(&b[1])).collect();
            leads.iter().sum::<f64>() / leads.len() as f64
        };
        mean(0.0) - mean(1.0)
    };
    let mut opened = Session::new(&Config { sample_rate: 48_000, ..Default::default() }, false).expect("a session");
    read(&mut opened, &first);
    let before = opened.snapshot_rows(30.0, tgbridge::session::Rows::AtTheUnlock);
    // A rate picked: read again, naming the sides the other way.
    opened.set_bph(Some(21_600));
    assert!(opened.take_read_again(), "read again at the rate picked");
    read(&mut opened, &other);
    let again = opened.snapshot_rows(30.0, tgbridge::session::Rows::AtTheUnlock);
    let mut straight = Session::new(&Config { sample_rate: 48_000, bph: Some(21_600), ..Default::default() }, false)
        .expect("a session");
    read(&mut straight, &other);
    let straight = straight.snapshot_rows(30.0, tgbridge::session::Rows::AtTheUnlock);
    let unlock = num(&again["reading"]["beat_error_unlock_ms"]);
    let drop = num(&again["reading"]["beat_error_ms"]);
    println!(
        "rows at the unlock {:+.3} ms before, {:+.3} read again, {:+.3} opened straight; the unlock's beat error {unlock:+.3}, the drop's {drop:+.3}",
        apart(&before),
        apart(&again),
        apart(&straight)
    );
    assert!(apart(&before) > 2.0, "the Tick's unlock the earlier, read first: {:+.3}", apart(&before));
    assert!(unlock - drop > 2.0, "read again, the Tock's unlock the earlier: {drop:+.3}, {unlock:+.3}");
    assert!((apart(&again) + unlock).abs() < 0.05, "the rows stand the unlock's beat error apart: {:+.3}", apart(&again));
    assert!((apart(&again) - apart(&straight)).abs() < 0.01, "as the take opened straight draws them");
}

/// Import Takes takes in only a folder core reads as a take: its
/// session.json a take's, and each hour it lists there, one kept as FLAC
/// read as its FLAC, and readable; why not, in a sentence, where it is not
/// (DECISIONS 120).
#[test]
fn a_folder_is_taken_for_a_take_only_where_core_reads_one() {
    let dir = common::Scratch::new("check-take");
    let take = heard_at_a_wrong_rate(&dir);
    assert_eq!(catalog::check_take(&take), serde_json::json!({ "ok": true, "why": null }));
    let why = |take: &std::path::Path| catalog::check_take(take)["why"].as_str().unwrap_or_default().to_string();
    let record = take.join("session.json");
    let kept = std::fs::read_to_string(&record).expect("its record");
    let s: Value = serde_json::from_str(&kept).expect("its record reads");
    let hour = s["segments"][0].as_str().expect("an hour").to_string();
    assert!(hour.ends_with(".flac"), "kept as FLAC: {hour}");
    // An hour listed as its WAV, kept as FLAC since, is read as its FLAC.
    std::fs::write(&record, kept.replace(&hour, &hour.replace(".flac", ".wav"))).expect("written");
    assert_eq!(catalog::check_take(&take)["ok"], true, "{}", why(&take));
    std::fs::write(&record, &kept).expect("written");
    // An hour missing, then one that is not sound.
    let sound = take.join(&hour);
    let aside = dir.join("aside.flac");
    std::fs::rename(&sound, &aside).expect("moved aside");
    assert_eq!(why(&take), format!("Its sound {hour} is missing."));
    std::fs::write(&sound, b"not a FLAC at all").expect("written");
    assert!(why(&take).starts_with(&format!("Its sound {hour} can't be read: ")), "{}", why(&take));
    std::fs::rename(&aside, &sound).expect("put back");
    assert_eq!(catalog::check_take(&take)["ok"], true);
    // Its record: not as core writes one, not a take's, or not there.
    std::fs::write(&record, "{").expect("written");
    assert_eq!(why(&take), "Its session.json can't be read: it is not as core writes one.");
    std::fs::write(&record, r#"{"segments": []}"#).expect("written");
    assert_eq!(why(&take), "Its session.json gives no sample rate, as a take's does.");
    std::fs::write(&record, r#"{"sample_rate": 48000}"#).expect("written");
    assert_eq!(why(&take), "Its session.json lists no sound, as a take's does.");
    std::fs::write(&record, r#"{"sample_rate": 48000, "segments": ["../elsewhere.flac"]}"#).expect("written");
    assert_eq!(why(&take), "Its session.json lists its sound in a form core does not write.");
    std::fs::remove_file(&record).expect("removed");
    assert_eq!(why(&take), "It holds no session.json that can be read.");
}

/// A beat rate picked while a take is read whole: the take is read again
/// at it once the read under way is made, its readings never left at the
/// rate it was read at, said to be the one picked (DECISIONS 106).
#[test]
fn a_rate_picked_while_a_take_is_read_whole_reads_it_again() {
    let dir = common::Scratch::new("rate-reading");
    let take = heard_at_a_wrong_rate(&dir);
    let kept = catalog::read_take(&take).expect("the take reads");
    let mut opened = Session::new(&Config { sample_rate: 48_000, bph: Some(28_800), ..Default::default() }, false)
        .expect("a session");
    let read = |s: &mut Session| {
        s.begin_reading();
        let settings = s.whole_settings();
        let read = tg::take::open_files(&kept.sound, None, &settings, |_| Ok(None), |_| Ok(None), |_, _| {})
            .expect("read whole");
        (read, settings)
    };
    let (first, settings) = read(&mut opened);
    // Picked as it is read.
    opened.set_bph(Some(21_600));
    opened.read_whole(first, &kept, &settings.stream, None);
    opened.opened();
    assert!(opened.take_read_again(), "read again at the rate picked");
    let (second, settings) = read(&mut opened);
    opened.read_whole(second, &kept, &settings.stream, None);
    opened.opened();
    assert!(!opened.take_read_again());
    let snap = opened.snapshot(30.0);
    assert_eq!(snap["reading"]["bph"], 21_600, "read at the rate picked");
    let rate = num(&snap["reading"]["rate_s_per_day"]);
    println!("picked 21,600 bph as it was read: {rate:+.3} s/d");
    assert!((rate - 5.0).abs() < 0.3, "{rate}");
}

/// A position picked while a take is read whole leaves it as it was heard:
/// a take's positions are its history, as the desktop app keeps them. Made
/// before any of its sound was in, the pick became the take's first
/// stretch's position, and the take opened labelled and tabled under it,
/// though it was heard in another (DECISIONS 179).
#[test]
fn a_position_picked_while_a_take_is_read_whole_leaves_it_as_heard() {
    let dir = common::Scratch::new("position-reading");
    let audio = watch(50.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        position: "DU".into(),
        settle_s: 0.0,
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    // Heard in DU, then CR.
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let rate = audio.sample_rate as usize;
    feed(&mut s, &audio.samples[..25 * rate], audio.sample_rate);
    s.set_position("CR");
    feed(&mut s, &audio.samples[25 * rate..], audio.sample_rate);
    let rec = s.stop().expect("the take's recorder");
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    let kept = catalog::read_take(&take).expect("the take reads");
    assert_eq!(kept.first_position, "DU");

    // Opened as the app opens a take, in the position it began in.
    let cfg = Config { sample_rate: audio.sample_rate, position: kept.first_position.clone(), ..Default::default() };
    let mut opened = Session::new(&cfg, false).expect("a session");
    opened.begin_reading();
    let settings = opened.whole_settings();
    let read = tg::take::open_files(&kept.sound, None, &settings, |_| Ok(None), |_| Ok(None), |_, _| {}).expect("read whole");
    // Picked as it is read.
    opened.set_position("CU");
    opened.read_whole(read, &kept, &settings.stream, None);
    opened.opened();
    let snap = opened.snapshot(1.0e9);
    let moves: Vec<&str> = snap["strip"]["moves"].as_array().expect("its moves").iter().filter_map(|m| m["code"].as_str()).collect();
    assert_eq!(moves, ["DU", "CR"], "the positions it was heard in");
    assert_eq!(snap["position"]["code"], "CR");
    // Its own table reads them so.
    let table = opened.positions_doc();
    let read: Vec<&str> = table["rows"]
        .as_array()
        .expect("its rows")
        .iter()
        .filter(|r| r["state"] == "read")
        .filter_map(|r| r["code"].as_str())
        .collect();
    assert_eq!(read, ["DU", "CR"], "{table}");
}

/// A take of more than an hour whose last hour was kept as FLAC after its
/// `session.json` was written, which still names that hour's WAV, now gone:
/// read whole, the FLAC is read in its place, and the take opens with both
/// hours (DECISIONS 49 and 105).
#[test]
fn a_take_whose_last_hour_is_kept_as_flac_since_opens_whole() {
    let dir = common::Scratch::new("hours-flac");
    let audio = watch(50.0, 21_600, 260.0, -4.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    feed(&mut s, &audio.samples, audio.sample_rate);
    let rec = s.stop().expect("the take's recorder");
    let heard = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    let sound = tg::audio::load(&heard.join("audio-001.flac")).expect("its sound");
    let (n, cut) = (sound.samples.len(), 20 * sound.sample_rate as usize);
    let take = dir.join("hours");
    kept_in_hours(&heard, &take, &sound, &[(0..cut, true), (cut..n, false)]);
    // The last hour kept as FLAC since: its WAV is gone.
    tg::flac::keep_as_flac(&take.join("audio-002.wav")).expect("kept as FLAC");
    assert!(!take.join("audio-002.wav").exists() && take.join("audio-002.flac").is_file());
    let named: Value = serde_json::from_str(&std::fs::read_to_string(take.join(tg::take::RECORD)).unwrap()).unwrap();
    assert_eq!(named["segments"], serde_json::json!(["audio-001.flac", "audio-002.wav"]), "its record names the WAV");
    let again = Shared::take(&Config::default(), &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    again.stop();
    let opened = lock(&again.session).snapshot(30.0);
    assert!(opened["error"].is_null(), "{}", opened["error"]);
    assert_eq!(num(&opened["recorded_s"]), 50.0, "both hours read");
    assert!(num(&opened["beats_heard"]) > 0.9 * 50.0 * 6.0, "{} beats", opened["beats_heard"]);
}

/// A take read whole says how far the read has got as it goes, as its
/// length, and stops reading when it is let go: a take of hours is one
/// long read on the tablet (DECISIONS 105).
#[test]
fn a_take_read_whole_says_how_far_it_has_got_and_stops_when_let_go() {
    let dir = common::Scratch::new("read-whole");
    let cfg = Config {
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let demo = Demo {
        seconds: 600.0,
        speed: 1000.0,
        ..Default::default()
    };
    let heard = Shared::demo(&cfg, &demo).expect("the demo watch starts");
    while !lock(&heard.session).ended() {
        std::thread::sleep(std::time::Duration::from_millis(20));
    }
    heard.stop();
    let take = std::path::PathBuf::from(
        lock(&heard.session).snapshot(30.0)["status"]["take_dir"].as_str().expect("a take folder").to_string(),
    );
    drop(heard);

    // Read to its end: its length grows as the read goes, then is the take's.
    let again = Shared::take(&Config::default(), &take).expect("the take opens");
    let mut said = Vec::new();
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        said.push(num(&lock(&again.session).snapshot(30.0)["recorded_s"]));
        std::thread::sleep(std::time::Duration::from_millis(5));
    }
    again.stop();
    let length = num(&lock(&again.session).snapshot(30.0)["recorded_s"]);
    println!("said {} lengths on the way, up to {:?}; the take {length} s", said.len(), said.last());
    assert!((length - 600.0).abs() < 0.1, "{length}");
    assert!(said.windows(2).all(|w| w[1] >= w[0]), "the length only grows as it is read");
    assert!(said.iter().any(|&s| s > 0.0 && s < length), "a length on the way: {said:?}");

    // Let go as soon as it opens: the read stops, nothing more is made of it.
    let again = Shared::take(&Config::default(), &take).expect("the take opens");
    std::thread::sleep(std::time::Duration::from_millis(20));
    let letting_go = std::time::Instant::now();
    again.let_go();
    again.stop();
    let took = letting_go.elapsed();
    println!("let go in {took:?}");
    assert!(took.as_secs_f64() < 0.5, "the read stopped when let go, in {took:?}");
    assert!(!lock(&again.session).ended(), "never opened");
    // Stop does not wait for the read: it is waited for here, and it read
    // no further than its next look at how far it had got. Let read on to
    // its end, it looked again at each part read (DECISIONS 183).
    let started = std::time::Instant::now();
    while again.reading_whole() {
        assert!(started.elapsed().as_secs() < 120, "the read never ended");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    let read_on = again.read_on_after_let_go();
    assert!(read_on <= 1, "it read on once let go: {read_on} looks at how far it had got");
}

/// A take of more than an hour is kept an hour to a file. Opened again,
/// its hours play one after the other as one sound: its length and its
/// beats are the whole take's, nothing is begun again where a file ends,
/// a change of position in a later file is made at its second, and at
/// its end it reads as the same sound kept in one file does. Two files of
/// 20 s and 30 s stand for the hours here.
#[test]
fn a_take_kept_in_two_files_opens_again_with_both() {
    let dir = common::Scratch::new("hours");
    // Heard for 50 s, and turned crown up at 30 s.
    let audio = watch(50.0, 21_600, 260.0, -4.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        save_dir: Some(dir.to_string_lossy().into_owned()),
        watch: "Bench Watch".into(),
        software: "tgbridge test".into(),
        settle_s: 5.0,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let turned = 30 * audio.sample_rate as usize;
    feed(&mut s, &audio.samples[..turned], audio.sample_rate);
    s.set_position("crown up");
    feed(&mut s, &audio.samples[turned..], audio.sample_rate);
    let rec = s.stop().expect("the take's recorder");
    let heard = rec.finish_as_flac(s.result_doc()).expect("the take is finished");

    // Its sound kept again two ways, sample for sample the same: in one
    // file, and in two (the first as FLAC, the second left a WAV) cut at
    // 20 s, where a replay's block ends.
    let sound = tg::audio::load(&heard.join("audio-001.flac")).expect("its sound");
    let (n, cut) = (sound.samples.len(), 20 * sound.sample_rate as usize);
    let (one, two) = (dir.join("one-file"), dir.join("two-files"));
    kept_in_hours(&heard, &one, &sound, &[(0..n, true)]);
    kept_in_hours(&heard, &two, &sound, &[(0..cut, true), (cut..n, false)]);
    let kept = catalog::read_take(&two).expect("the take reads");
    let names: Vec<String> = kept
        .sound
        .iter()
        .filter_map(|p| p.file_name().map(|f| f.to_string_lossy().into_owned()))
        .collect();
    assert_eq!(names, ["audio-001.flac", "audio-002.wav"], "both, in order");
    assert_eq!(kept.doc["length_text"], "0:50", "the Takes pane's length is the whole take's");

    let bench = Config {
        settle_s: 5.0,
        ..Default::default()
    };
    let open = |take: &std::path::Path| {
        let started = std::time::Instant::now();
        let again = Shared::take(&bench, take).expect("the take opens");
        while !lock(&again.session).ended() {
            assert!(started.elapsed().as_secs() < 120, "the take never ended");
            std::thread::sleep(std::time::Duration::from_millis(10));
        }
        let took = started.elapsed();
        again.stop();
        let mut s = lock(&again.session);
        let snap = s.snapshot(30.0);
        let table = s.positions_doc();
        (snap, table, took)
    };
    let (whole, whole_table, _) = open(&one);
    let (both, both_table, took) = open(&two);
    println!(
        "two files: {} s, {} beats, {} s/d, opened in {took:?}",
        both["recorded_s"], both["beats_heard"], both["reading"]["rate_s_per_day"]
    );
    // Both files played, at the speed asked: the whole take's length and
    // its beats, sooner than its second file alone would play.
    assert_eq!(num(&both["recorded_s"]), 50.0);
    assert!(num(&both["beats_heard"]) > 0.9 * 50.0 * 6.0, "{} beats in 50 s at 21,600 bph", both["beats_heard"]);
    assert!(took.as_secs_f64() < 15.0, "played at 50 times its speed, in {took:?}");
    // As one sound: nothing begun again where the first file ends (the
    // strip's breaks are where the turn and its settle began a stretch,
    // as in the one file), and the beats either side of it (the strip's
    // last 30 s) the one file's.
    let breaks: Vec<f64> = both["strip"]["breaks"].as_array().expect("breaks").iter().map(num).collect();
    assert!(breaks.iter().all(|b| (b - 20.0).abs() > 1.0), "begun again at the join: {breaks:?}");
    assert_eq!(both["strip"]["breaks"], whole["strip"]["breaks"]);
    assert_eq!(both["beats_heard"], whole["beats_heard"]);
    assert_eq!(both["strip"]["beats"], whole["strip"]["beats"]);
    // The take's clock ran on across it: the turn in the second file is
    // made at 30 s.
    let moves = both["strip"]["moves"].as_array().expect("moves");
    let codes: Vec<&str> = moves.iter().filter_map(|m| m["code"].as_str()).collect();
    assert_eq!(codes, ["DU", "CU"]);
    assert_eq!(num(&moves[1]["at_s"]), 30.0);
    // The readings at its end, and its positions' table, the one file's.
    assert_eq!(both["reading"], whole["reading"]);
    assert_eq!(both_table["read"], 2);
    assert_eq!(both_table, whole_table);
    let _ = std::fs::remove_dir_all(&dir);
}

/// The readings drawn over the strip are the trend's own, in the seconds
/// the strip shows, each on a scale with round ends that holds its values
/// (core's `chart_scale`), and a line broken where the watch settled.
/// Heard at the watch's own speed, as the figures come while listening.
#[test]
fn the_strip_overlays_are_the_trend_on_round_scales() {
    let cfg = Config {
        settle_s: 5.0,
        ..Default::default()
    };
    let shared = Shared::demo(&cfg, &Demo::default()).expect("the demo watch starts");
    let started = std::time::Instant::now();
    let mut moved = false;
    // Core gives figures again ten seconds after a settle ends: long
    // enough for a second piece of line.
    while shared.meter()[1] < 46.0 {
        assert!(started.elapsed().as_secs() < 120, "the demo watch stalled");
        if !moved && shared.meter()[1] >= 18.0 {
            lock(&shared.session).set_position("CU");
            moved = true;
        }
        std::thread::sleep(std::time::Duration::from_millis(20));
    }
    let snap = lock(&shared.session).snapshot(60.0);
    shared.stop();
    let moved_at = num(&snap["strip"]["moves"][1]["at_s"]);
    let overlays = snap["strip"]["overlays"].as_array().expect("overlays");
    let keys: Vec<&str> = overlays.iter().filter_map(|o| o["key"].as_str()).collect();
    assert_eq!(keys, ["rate", "amplitude", "beat_error_unlock"], "none from the drop");
    let spark = &snap["spark"];
    let times: Vec<f64> = spark["t_s"].as_array().unwrap().iter().map(num).collect();
    for (o, series, about) in [
        (&overlays[0], "rate", 5.0),
        (&overlays[1], "amplitude", 270.0),
        (&overlays[2], "beat_error", 0.4),
    ] {
        let (lo, hi, step) = (num(&o["scale"][0]), num(&o["scale"][1]), num(&o["scale"][2]));
        assert!(lo < about && about < hi, "{series}: {about} on {lo}..{hi}");
        // Round ends, a whole number of steps apart, a number at each.
        let steps = (hi - lo) / step;
        assert!((steps - steps.round()).abs() < 1e-9 && (lo / step - (lo / step).round()).abs() < 1e-9);
        let ticks = o["ticks"].as_array().expect("ticks");
        assert_eq!(ticks.len() as f64, steps.round() + 1.0);
        assert_eq!(num(&ticks[0]["v"]), lo);
        // Two pieces of line: before the move, and after its settle.
        let runs = o["runs"].as_array().expect("runs");
        assert_eq!(runs.len(), 2, "{series}: {runs:?}");
        let values: Vec<f64> = spark[series]
            .as_array()
            .unwrap()
            .iter()
            .map(|v| v.as_f64().unwrap_or(f64::NAN))
            .collect();
        let mut drawn = 0;
        for run in runs {
            for p in run.as_array().unwrap() {
                let (t, v) = (num(&p[0]), num(&p[1]));
                assert!(v >= lo && v <= hi, "{series}: {v} off its scale {lo}..{hi}");
                // Each point is the trend's own reading at that second.
                let i = times.iter().position(|x| (x - t).abs() < 1e-9).expect("a trend second");
                assert!((values[i] - v).abs() < 1e-12, "{series} at {t}: {v} against {}", values[i]);
                // Nothing is read while the watch settles after the move.
                assert!(t <= moved_at + 0.5 || t >= moved_at + 5.0, "{series}: read at {t}, in the settle");
                drawn += 1;
            }
        }
        assert!(drawn >= 12, "{series}: {drawn} points drawn");
        println!("{series}: scale {lo}..{hi} by {step}, {drawn} points in {} runs", runs.len());
    }
    assert_eq!(overlays[1]["short"], "Amp.");
    assert_eq!(overlays[1]["unit_line"], "(°)");
    assert_eq!(overlays[0]["unit_line"], "(s/d)");
    assert_eq!(overlays[2]["name"], "Beat Error from the Unlock");
}

/// A Positions Test on a take that is kept leaves its results beside the
/// take, in the file the desktop app keeps them in, and the Takes list
/// says the take holds one.
#[test]
fn a_kept_tests_results_stay_beside_its_take() {
    use tgbridge::positions;
    let dir = common::Scratch::new("test-take");
    let cfg = Config {
        save_dir: Some(dir.to_string_lossy().into_owned()),
        watch: "Bench Watch".into(),
        settle_s: 5.0,
        test_measure_s: Some(20.0),
        ..Default::default()
    };
    let demo = Demo {
        rate_s_per_day: 3.0,
        speed: 20.0,
        ..Default::default()
    };
    let shared = Shared::demo(&cfg, &demo).expect("the demo watch starts");
    let started = std::time::Instant::now();
    loop {
        assert!(started.elapsed().as_secs() < 120, "the test never ended");
        let mut s = lock(&shared.session);
        if s.ended() {
            break;
        }
        // Each next position as soon as the last is measured. After the
        // last, Next is pressed only while that one's reading still waits:
        // there it is not taken, and the test ends by itself once read.
        if s.snapshot(30.0)["test"]["phase"] == "turn" {
            s.test_action("next");
        }
        drop(s);
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    shared.stop();
    let snap = lock(&shared.session).snapshot(30.0);
    assert_eq!(snap["test"]["whole"], true);
    let take = std::path::PathBuf::from(snap["status"]["take_dir"].as_str().expect("a take folder"));
    let kept = positions::Kept::in_take(&take).expect("its results beside it");
    assert_eq!(kept.positions.len(), 6);
    assert_eq!(kept.watch, "Bench Watch");
    assert_eq!(kept.positions[0].position, "DU");
    assert!(kept.listened, "read from the beats heard");
    for row in &kept.positions {
        assert!((row.rate_s_per_day.expect("a rate") - 3.0).abs() < 1.0, "{row:?}");
    }
    let listed = catalog::takes(&dir.to_string_lossy());
    assert_eq!(listed["takes"][0]["test"], "Positions Test");
    assert_eq!(listed["takes"][0]["positions"], serde_json::json!(["DU", "DD", "CD", "CL", "CU", "CR"]));
    // Begun a moment ago, it is no full-wind test for a 24 hour half yet.
    let offered = catalog::full_winds(&dir.to_string_lossy());
    assert_eq!(offered["tests"].as_array().map(Vec::len), Some(0));
    assert_eq!(offered["none"], "No full-wind test kept from 12 to 36 hours ago.");

    // Opened again, the pane shows the test as it was kept: its own figures,
    // not the take's sound read again by its marked positions, which reads
    // other stretches (DECISIONS 76).
    let again = Shared::take(&Config::default(), &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    again.stop();
    let doc = lock(&again.session).positions_doc();
    assert_eq!(doc["kind"], "test", "{}", doc["heading"]);
    assert_eq!(doc["heading"], "This Test");
    let rows = doc["rows"].as_array().expect("rows");
    for row in &kept.positions {
        let shown = rows.iter().find(|r| r["code"] == row.position.as_str()).expect("each position");
        assert_eq!(shown["values"]["rate"].as_f64(), row.rate_s_per_day, "{}", row.position);
    }
    assert!(doc["footer"].as_str().is_some_and(|f| f.contains("positions-test.json")), "{}", doc["footer"]);
    assert_eq!(doc["can_report"], false, "Copy and Share would give other figures than shown");
    let _ = std::fs::remove_dir_all(&dir);
}

/// A Positions Test's results that can't be written beside its take are
/// said on the status line, as the desktop app says it, and the take stays
/// kept. The failed write went unsaid while the status line said Take
/// Kept, and the take lost its test (DECISIONS 180). A folder in the
/// file's place makes the write fail, as the desktop app's own test does.
#[test]
fn a_tests_results_that_cannot_be_written_are_said() {
    use tgbridge::positions;
    let dir = common::Scratch::new("test-take-unwritten");
    let cfg = Config {
        save_dir: Some(dir.to_string_lossy().into_owned()),
        watch: "Bench Watch".into(),
        settle_s: 5.0,
        test_measure_s: Some(20.0),
        ..Default::default()
    };
    let demo = Demo {
        rate_s_per_day: 3.0,
        speed: 20.0,
        ..Default::default()
    };
    let shared = Shared::demo(&cfg, &demo).expect("the demo watch starts");
    // Stopped once the first position is measured: the test keeps it.
    let started = std::time::Instant::now();
    while lock(&shared.session).snapshot(30.0)["test"]["phase"] != "turn" {
        assert!(started.elapsed().as_secs() < 60, "the first position was never measured");
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
    let take = std::path::PathBuf::from(
        lock(&shared.session).snapshot(30.0)["status"]["take_dir"].as_str().expect("a take folder").to_string(),
    );
    std::fs::create_dir(take.join(positions::RESULTS_FILE)).expect("a folder in the file's place");
    shared.stop();
    let status = lock(&shared.session).snapshot(30.0)["status"].clone();
    let said = status["record_error"].as_str().unwrap_or_else(|| panic!("the failed write is said: {status}"));
    assert!(said.starts_with("Couldn't write positions-test.json: "), "{said}");
    assert_eq!(status["take_dir"].as_str(), Some(take.to_string_lossy().as_ref()), "the take is kept");
    assert!(positions::Kept::in_take(&take).is_none());
}

/// A take stopped while the watch settles after a move reads nothing of
/// the stretch it settles in, as while listening: no figure, no trend point
/// and no result kept. It read the disturbed beats and kept them as the
/// take's result (DECISIONS 80).
#[test]
fn a_take_stopped_while_settling_reads_nothing_of_the_settle() {
    let audio = watch(45.0, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 10.0,
        settle_s: 20.0,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    let rate = audio.sample_rate as usize;
    feed(&mut s, &audio.samples[..30 * rate], audio.sample_rate);
    s.set_position("CU");
    feed(&mut s, &audio.samples[30 * rate..], audio.sample_rate);
    let _ = s.stop();
    let snap = s.snapshot(60.0);
    assert!(snap["reading"].is_null(), "no figure from beats settling: {}", snap["reading"]["rate_s_per_day"]);
    assert!(s.result_doc().is_none(), "no result kept");
    let t = snap["trend"]["t_s"].as_array().expect("the trend").iter().map(num).collect::<Vec<_>>();
    assert!(t.iter().all(|&x| x <= 30.0), "no trend point in the settle: {:?}", t.last());
    // Nor once a setting changes on the stopped take.
    s.set_average(20.0);
    assert!(s.snapshot(60.0)["reading"].is_null());
}

/// A take whose sound could not be written (a full or failing store) lets
/// its recorder go and listens on; at Stop it is mended as a take left
/// unfinished is: its record brought up to its sound, its lock and its clock
/// log gone. It was kept as it was left, its record behind its sound and
/// with the clock log no take may carry (DECISIONS 79).
#[test]
fn a_take_whose_sound_could_not_be_written_is_mended_at_stop() {
    let dir = common::Scratch::new("unwritten");
    let cfg = Config {
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let demo = Demo {
        speed: 20.0,
        ..Default::default()
    };
    let shared = Shared::demo(&cfg, &demo).expect("the demo watch starts");
    let wait_for = |what: &str, done: &dyn Fn() -> bool| {
        let started = std::time::Instant::now();
        while !done() {
            assert!(started.elapsed().as_secs() < 60, "never: {what}");
            std::thread::sleep(std::time::Duration::from_millis(10));
        }
    };
    wait_for("15 s heard", &|| lock(&shared.session).duration_s() > 15.0);
    lock(&shared.session).lose_recording("The sound could not be written: no room left");
    wait_for("listening on", &|| lock(&shared.session).duration_s() > 25.0);
    shared.stop();
    let snap = lock(&shared.session).snapshot(30.0);
    let take = std::path::PathBuf::from(snap["status"]["take_dir"].as_str().expect("its folder"));
    assert!(!take.join(tg::take::CLOCK_LOG).exists(), "no clock log");
    assert!(!std::path::PathBuf::from(format!("{}.lock", take.display())).exists(), "no lock left");
    let record: Value = serde_json::from_str(&std::fs::read_to_string(take.join(tg::take::RECORD)).unwrap()).unwrap();
    let on_disk = tg::recorder::sound_on_disk_s(&take).expect("its sound");
    assert!(on_disk > 14.0, "the sound written before: {on_disk} s");
    assert!((num(&record["duration_s"]) - on_disk).abs() < 0.2, "its record up to its sound: {} and {on_disk}", record["duration_s"]);
    let _ = std::fs::remove_dir_all(&dir);
}

/// The screen asks for a snapshot only when the pass count moves (the
/// app's poll), so the end of a played file, or of a take opened again,
/// moves it: else the bench stays on Listening after the sound has ended
/// and nothing says so. Lengths that end between passes, as most files do;
/// a failed input ends the same way.
#[test]
fn the_end_of_the_sound_moves_the_pass_count() {
    for seconds in [10.3, 10.5, 20.27, 30.0] {
        let audio = watch(seconds, 28_800, 270.0, 5.0, 0.4);
        let cfg = Config {
            sample_rate: audio.sample_rate,
            ..Default::default()
        };
        let mut s = Session::new(&cfg, false).expect("a session starts");
        feed(&mut s, &audio.samples, audio.sample_rate);
        let before = s.passes();
        assert!(!s.ended(), "{seconds} s: not ended before the end");
        s.feed(Event::End);
        assert!(s.ended(), "{seconds} s: the end is noted");
        assert!(
            s.passes() > before,
            "{seconds} s: the end moves the pass count ({before} before, {} after)",
            s.passes()
        );
        assert_eq!(s.snapshot(30.0)["ended"], true);
    }
    let audio = watch(10.3, 28_800, 270.0, 5.0, 0.4);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, false).expect("a session starts");
    feed(&mut s, &audio.samples, audio.sample_rate);
    let before = s.passes();
    s.feed(Event::Error("the input went away".into()));
    assert!(s.ended(), "a failed input ends the take");
    assert!(s.passes() > before, "and moves the pass count, so its words are fetched");
}
