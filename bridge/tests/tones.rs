// SPDX-License-Identifier: GPL-3.0-or-later

//! Steady tones in a take's sound: found by the bridge, taken out by
//! core's notches, noted in the take and remembered for its input.
//!
//! The watch is core's synthetic one, with steady tones added over it as
//! a USB microphone adds them (DECISIONS.md, 36 and 37).

mod common;

use std::path::PathBuf;
use std::time::{Duration, SystemTime};

use serde_json::{json, Value};
use tgbridge::catalog;
use tgbridge::session::{Config, Session};
use tgbridge::sources::{lock, Shared};
use timegrapher_core as tg;

use tg::capture::{Block, Event};
use tg::synth::SynthConfig;

const RATE: u32 = 48_000;

/// A tone over a take's sound: its frequency, its level, and the second
/// it starts at.
struct Tone(f64, f32, f64);

/// Core's synthetic watch, `seconds` of it at 21,600 bph, with `tones`
/// over it.
fn watch_with(seconds: f64, tones: &[Tone]) -> Vec<f32> {
    let cfg = SynthConfig {
        sample_rate: RATE,
        duration_s: seconds,
        bph: 21_600,
        rate_s_per_day: 4.0,
        beat_error_ms: 0.6,
        ..Default::default()
    };
    let mut x = tg::synth::generate(&cfg, |_| 270.0, |_| 0.0).samples;
    for &Tone(hz, level, from_s) in tones {
        let from = (from_s * f64::from(RATE)) as usize;
        for (i, v) in x.iter_mut().enumerate().skip(from) {
            *v += level * (2.0 * std::f64::consts::PI * hz * i as f64 / f64::from(RATE)).sin() as f32;
        }
    }
    x
}

/// Feed `samples` as a microphone's blocks come: a tenth of a second
/// each, each stamped with the moment it would arrive.
fn feed(s: &mut Session, samples: &[f32], start: SystemTime) {
    let block = (RATE / 10) as usize;
    let mut fed = 0;
    for b in samples.chunks(block) {
        fed += b.len();
        s.feed(Event::Audio(Block {
            samples: b.to_vec(),
            at: start + Duration::from_secs_f64(fed as f64 / f64::from(RATE)),
        }));
    }
}

fn config(cfg: Config) -> Config {
    Config {
        sample_rate: RATE,
        average_s: 20.0,
        ..cfg
    }
}

/// The take `sound` makes with `cfg`, heard to its end and stopped: the
/// notches core was given, and the snapshot.
fn heard(cfg: Config, sound: &[f32], microphone: bool) -> (Vec<f64>, Value) {
    let mut s = Session::new(&config(cfg), microphone).expect("a session starts");
    feed(&mut s, sound, SystemTime::now());
    let _ = s.stop();
    (s.notch_hz(), s.snapshot(30.0))
}

fn scratch(name: &str) -> common::Scratch {
    common::Scratch::new(&format!("tones-{name}"))
}

fn num(v: &Value) -> f64 {
    v.as_f64().unwrap_or_else(|| panic!("a number, not {v}"))
}

/// The two tones of most of these takes: one a USB line's, one off any.
fn two_tones() -> [Tone; 2] {
    [Tone(9000.0, 0.02, 0.0), Tone(13_330.0, 0.012, 0.0)]
}

/// A take whose tones are found is read by core exactly as the same take
/// with those tones typed in: the bridge picks frequencies, and that is
/// all it does.
#[test]
fn a_take_whose_tones_are_found_reads_as_one_with_them_typed() {
    let sound = watch_with(40.0, &two_tones());
    let find = Config {
        find_tones: true,
        ..Default::default()
    };
    let (found_hz, found) = heard(find, &sound, false);
    println!("found {found_hz:?}: {}", found["cards"]["beat_error"]["figure"]);
    assert_eq!(found_hz, vec![9000.0, 13_330.0]);
    let tones = &found["status"]["tones"];
    assert_eq!(tones["text"], "Notched out 9 and 13.33 kHz");
    assert_eq!(tones["found_hz"], json!([9000.0, 13_330.0]));
    assert_eq!(tones["finding"], false);
    let typed = Config {
        notch_hz: found_hz,
        ..Default::default()
    };
    let (typed_hz, typed) = heard(typed, &sound, false);
    assert_eq!(typed_hz, vec![9000.0, 13_330.0]);
    assert_eq!(typed["status"]["tones"]["typed_hz"], json!([9000.0, 13_330.0]));
    assert_eq!(found["reading"], typed["reading"], "the reading at its end");
    assert_eq!(found["strip"]["beats"], typed["strip"]["beats"], "its beats");
    assert_eq!(found["recorded_s"], typed["recorded_s"]);
    // And not as the take with the tones left in, which core reads of
    // other sound.
    let (plain_hz, plain) = heard(Config::default(), &sound, false);
    assert!(plain_hz.is_empty());
    assert!(plain["status"]["tones"]["text"].is_null());
    assert_ne!(found["strip"]["beats"], plain["strip"]["beats"]);
}

/// A watch with no steady tone in its sound has none found: it is read
/// as it is with nothing looked for, to the last figure.
#[test]
fn a_clean_take_is_read_as_it_was_before() {
    for bph in [18_000, 21_600, 28_800, 36_000] {
        let cfg = SynthConfig {
            sample_rate: RATE,
            duration_s: 30.0,
            bph,
            ..Default::default()
        };
        let sound = tg::synth::generate(&cfg, |_| 270.0, |_| 0.0).samples;
        let find = Config {
            find_tones: true,
            ..Default::default()
        };
        let (found_hz, found) = heard(find, &sound, false);
        assert_eq!(found_hz, Vec::<f64>::new(), "{bph} bph");
        let (_, plain) = heard(Config::default(), &sound, false);
        assert_eq!(found["reading"], plain["reading"], "{bph} bph");
        assert_eq!(found["strip"]["beats"], plain["strip"]["beats"], "{bph} bph");
        assert!(found["status"]["tones"]["text"].is_null());
    }
}

/// While a take's first sound is held for its tones to be found in, its
/// length runs on, and a take stopped then is read all the same.
#[test]
fn a_take_stopped_inside_its_first_look_is_read() {
    let sound = watch_with(1.5, &two_tones());
    let cfg = Config {
        find_tones: true,
        notch_hz: vec![50.0],
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), false).expect("a session starts");
    feed(&mut s, &sound[..RATE as usize], SystemTime::now());
    let held = s.snapshot(30.0);
    assert_eq!(held["status"]["tones"]["finding"], true);
    assert_eq!(num(&held["recorded_s"]), 1.0);
    assert_eq!(held["recorded_text"], "0:01");
    assert_eq!(s.duration_s(), 1.0);
    assert!(s.passes() >= 2, "the screen is drawn as the sound comes: {}", s.passes());
    feed(&mut s, &sound[RATE as usize..], SystemTime::now());
    let _ = s.stop();
    let stopped = s.snapshot(30.0);
    assert_eq!(stopped["state"], "stopped");
    assert_eq!(num(&stopped["recorded_s"]), 1.5);
    assert_eq!(stopped["status"]["tones"]["finding"], false);
    // No look was finished: the typed tone, and no other.
    assert_eq!(s.notch_hz(), vec![50.0]);
    assert_eq!(stopped["status"]["tones"]["text"], "Notched out 50 Hz");
}

/// A file that ends inside its first look is read too: nothing more is
/// coming for the look to wait for.
#[test]
fn a_file_shorter_than_a_look_is_read() {
    let sound = watch_with(2.0, &[]);
    let cfg = Config {
        find_tones: true,
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), false).expect("a session starts");
    feed(&mut s, &sound, SystemTime::now());
    assert_eq!(s.snapshot(30.0)["status"]["tones"]["finding"], true);
    s.feed(Event::End);
    let ended = s.snapshot(30.0);
    assert_eq!(ended["status"]["tones"]["finding"], false);
    assert_eq!(num(&ended["recorded_s"]), 2.0);
    assert_eq!(s.duration_s(), 2.0);
}

/// The moves of the watch in a take's first seconds, held from core while
/// its tones are found, are kept as they were made: one before any sound
/// is the position the take starts in, and one while its sound is held is
/// a move at its second. Core reads the take so, the take records it so,
/// and opened again it reads the same (DECISIONS 57). Core was given the
/// second move as one before any sound, and the take recorded neither.
#[test]
fn moves_while_the_first_sound_is_held_are_kept_as_made() {
    let dir = scratch("held-moves");
    let sound = watch_with(12.0, &[]);
    let cfg = Config {
        find_tones: true,
        save_dir: Some(dir.to_string_lossy().into_owned()),
        position: "DU".into(),
        settle_s: 5.0,
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), true).expect("a session starts");
    s.set_position("CU");
    let start = SystemTime::now();
    feed(&mut s, &sound[..RATE as usize], start);
    assert_eq!(s.snapshot(30.0)["status"]["tones"]["finding"], true, "its first second held");
    s.set_position("CL");
    feed(&mut s, &sound[RATE as usize..], start + Duration::from_secs(1));
    let rec = s.stop().expect("the take's recorder");
    let heard = s.snapshot(30.0);
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    let moves = |v: &Value| -> Vec<(String, f64)> {
        v["strip"]["moves"]
            .as_array()
            .expect("moves")
            .iter()
            .map(|m| (m["code"].as_str().unwrap_or_default().to_string(), num(&m["at_s"])))
            .collect()
    };
    let as_heard = moves(&heard);
    assert_eq!(as_heard, [("CU".to_string(), 0.0), ("CL".to_string(), 1.0)], "as heard");

    let kept = catalog::read_take(&take).expect("the take reads");
    assert_eq!(kept.first_position, "CU");
    assert_eq!(kept.moves, [(1.0, "CL".to_string())]);
    assert_eq!(kept.doc["positions"], json!(["CU", "CL"]));

    let bench = Config {
        position: "CR".into(),
        settle_s: 5.0,
        average_s: 20.0,
        ..Default::default()
    };
    let again = Shared::take(&bench, &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(Duration::from_millis(10));
    }
    again.stop();
    let opened = moves(&lock(&again.session).snapshot(30.0));
    assert_eq!(opened.len(), 2, "{opened:?}");
    assert_eq!((opened[0].0.as_str(), opened[0].1), ("CU", 0.0), "{opened:?}");
    assert_eq!(opened[1].0, "CL");
    // A replay's blocks are a fiftieth of a second.
    assert!((opened[1].1 - 1.0).abs() < 0.03, "{opened:?}");
}

/// A take notes the tones it was read without, and opens again read
/// without those: not without whatever is typed by then, and with no
/// looking again.
#[test]
fn a_take_notes_its_notches_and_opens_again_with_them() {
    let dir = scratch("noted");
    let sound = watch_with(40.0, &two_tones());
    let cfg = Config {
        find_tones: true,
        save_dir: Some(dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), true).expect("a session starts");
    feed(&mut s, &sound, SystemTime::now());
    let rec = s.stop().expect("the take's recorder");
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    let was = s.snapshot(30.0);

    let record: Value = serde_json::from_str(&std::fs::read_to_string(take.join(tg::take::RECORD)).unwrap()).unwrap();
    let notches: Vec<&Value> = record["notes"]
        .as_array()
        .expect("notes")
        .iter()
        .filter(|n| n["text"].as_str().is_some_and(|t| t.starts_with(tgbridge::tones::NOTE)))
        .collect();
    assert_eq!(notches.len(), 1, "{notches:?}");
    assert_eq!(notches[0]["text"], "notch 9000,13330", "as the CLI's --notch takes them");
    // Noted when they were found: once the first look was done.
    assert!((num(&notches[0]["audio_s"]) - 2.4).abs() < 0.11, "{}", notches[0]);
    let kept = catalog::read_take(&take).expect("the take reads");
    assert_eq!(kept.notch_hz, Some(vec![9000.0, 13_330.0]));
    assert_eq!(kept.doc["notch_hz"], json!([9000.0, 13_330.0]));

    let bench = Config {
        notch_hz: vec![50.0],
        find_tones: true,
        average_s: 20.0,
        ..Default::default()
    };
    let again = Shared::take(&bench, &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(Duration::from_millis(10));
    }
    again.stop();
    let opened = lock(&again.session).snapshot(30.0);
    assert_eq!(lock(&again.session).notch_hz(), vec![9000.0, 13_330.0]);
    assert_eq!(opened["status"]["tones"]["text"], "Notched out 9 and 13.33 kHz");
    let (rate, be) = (num(&was["reading"]["rate_s_per_day"]), num(&was["reading"]["beat_error_unlock_ms"]));
    let (rate2, be2) = (num(&opened["reading"]["rate_s_per_day"]), num(&opened["reading"]["beat_error_unlock_ms"]));
    println!("heard {rate:+.3} s/d {be:.3} ms | opened again {rate2:+.3} s/d {be2:.3} ms");
    assert!((rate - rate2).abs() < 0.3 && (be - be2).abs() < 0.05);
}

/// A take with tones typed and none looked for notes those, from its
/// first sample.
#[test]
fn a_take_notes_the_tones_typed() {
    let dir = scratch("typed");
    let cfg = Config {
        notch_hz: vec![9000.0, 13_512.5],
        save_dir: Some(dir.to_string_lossy().into_owned()),
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), true).expect("a session starts");
    feed(&mut s, &watch_with(5.0, &[]), SystemTime::now());
    let rec = s.stop().expect("the take's recorder");
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    let kept = catalog::read_take(&take).expect("the take reads");
    assert_eq!(kept.notch_hz, Some(vec![9000.0, 13_512.5]));
    // And one read without any notes that it was, so it opens so whatever
    // is typed by then (DECISIONS 65).
    let dir = scratch("plain");
    let cfg = Config {
        find_tones: true,
        save_dir: Some(dir.to_string_lossy().into_owned()),
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), true).expect("a session starts");
    feed(&mut s, &watch_with(5.0, &[]), SystemTime::now());
    let rec = s.stop().expect("the take's recorder");
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    assert_eq!(catalog::read_take(&take).expect("the take reads").notch_hz, Some(Vec::new()));
}

/// A tone that comes up after a take has started is said, is remembered
/// for the input, and is taken out of that input's next take from its
/// start, where the tone is not there to be found yet. Another input's
/// take knows nothing of it.
#[test]
fn what_a_take_saw_is_taken_out_of_the_inputs_next_take() {
    let folder = scratch("memory");
    let file = folder.join("tones.json");
    // 9 kHz all through; 13.33 kHz from 6 s in, after the first look.
    let sound = watch_with(45.0, &[Tone(9000.0, 0.02, 0.0), Tone(13_330.0, 0.012, 6.0)]);
    let on = |key: &str| Config {
        find_tones: true,
        tones_file: Some(file.to_string_lossy().into_owned()),
        input_key: key.to_string(),
        device: format!("{key} microphone"),
        ..Default::default()
    };

    let (first_hz, first) = heard(on("usb"), &sound, true);
    assert_eq!(first_hz, vec![9000.0], "what its first look found");
    let tones = &first["status"]["tones"];
    assert_eq!(tones["text"], "Notched out 9 kHz");
    assert_eq!(
        tones["came_up_text"],
        "A steady tone came up near 13.33 kHz: Listen again to take it out"
    );
    assert_eq!(tones["came_up"][0]["hz"], 13_330.0);
    // Seen at the third look running that found it: those from 10 s on.
    assert!((num(&tones["came_up"][0]["at_s"]) - 32.4).abs() < 0.6, "{}", tones["came_up"]);
    assert_eq!(first["status"]["notices"], json!([]), "a tone is no break");
    let known = tgbridge::tones::known_doc(&file, tgbridge::tones::today());
    assert_eq!(known["inputs"][0]["name"], "usb microphone");
    assert_eq!(known["inputs"][0]["text"], "9 and 13.33 kHz");

    let (next_hz, next) = heard(on("usb"), &sound[..20 * RATE as usize], true);
    assert_eq!(next_hz, vec![9000.0, 13_330.0]);
    assert_eq!(next["status"]["tones"]["found_hz"], json!([9000.0]));
    assert_eq!(next["status"]["tones"]["known_hz"], json!([13_330.0]));
    assert!(next["status"]["tones"]["came_up_text"].is_null());

    // The input named once the take has started, before its first sound.
    let late = Config {
        input_key: String::new(),
        ..on("usb")
    };
    let mut s = Session::new(&config(late), true).expect("a session starts");
    s.set_input("usb", "usb microphone", true);
    feed(&mut s, &sound[..5 * RATE as usize], SystemTime::now());
    assert_eq!(s.notch_hz(), vec![9000.0, 13_330.0]);

    let (other_hz, _) = heard(on("built-in"), &sound[..5 * RATE as usize], true);
    assert_eq!(other_hz, vec![9000.0], "found in its own sound, and nothing known of it");
    // A file's tones are no input's: nothing is remembered of one, and
    // nothing known is taken out of one.
    let (file_hz, _) = heard(on("usb"), &sound[..5 * RATE as usize], false);
    assert_eq!(file_hz, vec![9000.0]);
}

/// Sound lost inside the first look: the look starts again after it, and
/// the take is read on with what that finds.
#[test]
fn a_look_starts_again_after_sound_is_lost() {
    let sound = watch_with(20.0, &two_tones());
    let cfg = Config {
        find_tones: true,
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), true).expect("a session starts");
    let start = SystemTime::now();
    feed(&mut s, &sound[..RATE as usize], start);
    // Half a second of sound the input dropped.
    s.feed(Event::Lost(u64::from(RATE / 2)));
    let block = (RATE / 10) as usize;
    let mut fed = RATE as usize;
    for b in sound[RATE as usize..].chunks(block) {
        fed += b.len();
        s.feed(Event::Audio(Block {
            samples: b.to_vec(),
            at: start + Duration::from_secs_f64(0.5 + fed as f64 / f64::from(RATE)),
        }));
    }
    let _ = s.stop();
    let snap = s.snapshot(30.0);
    assert_eq!(s.notch_hz(), vec![9000.0, 13_330.0]);
    // The loss is said where it was, and its time is in the take's length.
    let lost = &snap["status"]["notices"][0];
    assert!(lost["text"].as_str().is_some_and(|t| t.contains("of sound was lost")), "{lost}");
    assert!((num(&lost["at_s"]) - 1.5).abs() < 0.01, "{lost}");
    assert!((num(&snap["recorded_s"]) - 20.5).abs() < 0.01, "{}", snap["recorded_s"]);
    assert!(snap["reading"]["rate_s_per_day"].is_number(), "{}", snap["reading"]);
}

/// A take moved to another microphone inside its first look: the look
/// starts again on the sound of the microphone moved to, and finds the
/// tones only it carries. The look went on across the move, and as it
/// keeps each frequency's least over its parts, a tone the first
/// microphone did not carry was missed and left in the whole take. The
/// move is said where it was made, where it was said at 0:00 (DECISIONS 90).
#[test]
fn a_look_starts_again_on_the_microphone_moved_to() {
    let clean = watch_with(20.0, &[]);
    let with_tones = watch_with(20.0, &two_tones());
    let cfg = Config {
        find_tones: true,
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), true).expect("a session starts");
    let start = SystemTime::now();
    // A second of the first microphone, which carries no tone.
    feed(&mut s, &clean[..RATE as usize], start);
    s.reroute("USB Microphone", true, true);
    // The rest from the microphone moved to, with its tones.
    let block = (RATE / 10) as usize;
    let mut fed = RATE as usize;
    for b in with_tones[RATE as usize..].chunks(block) {
        fed += b.len();
        s.feed(Event::Audio(Block {
            samples: b.to_vec(),
            at: start + Duration::from_secs_f64(fed as f64 / f64::from(RATE)),
        }));
    }
    let _ = s.stop();
    let snap = s.snapshot(30.0);
    let notices = snap["status"]["notices"].as_array().expect("notices").clone();
    println!("notches {:?}; notices {notices:?}", s.notch_hz());
    assert_eq!(s.notch_hz(), vec![9000.0, 13_330.0], "the tones of the microphone moved to");
    let moved = notices
        .iter()
        .find(|n| n["text"].as_str().is_some_and(|t| t.contains("now comes from")))
        .expect("the move said");
    assert!((num(&moved["at_s"]) - 1.0).abs() < 0.05, "said where it was made: {moved}");
}

/// A take moved to another microphone remembers no tones after the move,
/// for either: the sound from then on is not of the input the take was
/// begun on, and the take does not know the key of the one it moved to
/// (DECISIONS 69). Moved after its first look, and inside it.
#[test]
fn a_take_moved_to_another_microphone_remembers_no_tones() {
    for (at_s, when) in [(6.0, "after"), (1.0, "during")] {
        let folder = scratch(&format!("moved-{when}"));
        let file = folder.join("tones.json");
        // Tones all through: a take that stayed on its microphone remembers both.
        let sound = watch_with(45.0, &two_tones());
        let cfg = Config {
            find_tones: true,
            tones_file: Some(file.to_string_lossy().into_owned()),
            input_key: "usb".to_string(),
            device: "usb microphone".to_string(),
            ..Default::default()
        };
        let mut s = Session::new(&config(cfg), true).expect("a session starts");
        let start = SystemTime::now();
        let cut = (at_s * f64::from(RATE)) as usize;
        feed(&mut s, &sound[..cut], start);
        s.reroute("Built-in Microphone", false, true);
        let block = (RATE / 10) as usize;
        let mut fed = cut;
        for b in sound[cut..].chunks(block) {
            fed += b.len();
            s.feed(Event::Audio(Block {
                samples: b.to_vec(),
                at: start + Duration::from_secs_f64(fed as f64 / f64::from(RATE)),
            }));
        }
        let _ = s.stop();
        let known = tgbridge::tones::known_doc(&file, tgbridge::tones::today());
        println!("moved {when} the first look: {known}");
        assert!(known["inputs"].as_array().is_none_or(Vec::is_empty), "nothing remembered: {known}");
    }
}

/// A take heard with a notch opens with it, read whole: its kept sound
/// holds the tone, and core reads the take with the take's own notches,
/// as the replay heard it with them, so it reads as heard. A tone at 4 kHz
/// moves the synthetic watch's rate by 0.04 s/d with no notch: read
/// without one, the opened take would read that (DECISIONS 105).
#[test]
fn a_take_heard_with_a_notch_opens_whole_with_it() {
    let folder = scratch("notch-whole");
    let sound = watch_with(40.0, &[Tone(4000.0, 0.2, 0.0)]);
    let (_, plain) = heard(Config::default(), &sound, false);
    let cfg = Config {
        notch_hz: vec![4000.0],
        save_dir: Some(folder.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), true).expect("a session starts");
    feed(&mut s, &sound, SystemTime::now());
    let rec = s.stop().expect("the take's recorder");
    let take = rec.finish_as_flac(s.result_doc()).expect("the take is finished");
    let was = s.snapshot(30.0);
    let again = Shared::take(&Config { average_s: 20.0, ..Default::default() }, &take).expect("the take opens");
    let started = std::time::Instant::now();
    while !lock(&again.session).ended() {
        assert!(started.elapsed().as_secs() < 120, "the take never ended");
        std::thread::sleep(Duration::from_millis(10));
    }
    again.stop();
    let opened = lock(&again.session).snapshot(30.0);
    let rate = |v: &Value| v["reading"]["rate_s_per_day"].as_f64();
    println!("no notch {:?} | heard with it {:?} | opened whole {:?}", rate(&plain), rate(&was), rate(&opened));
    let (plain_rate, heard_rate, opened_rate) =
        (rate(&plain).expect("a rate with no notch"), rate(&was).expect("a rate heard"), rate(&opened).expect("a rate opened"));
    assert!((plain_rate - heard_rate).abs() > 0.02, "the tone moves the rate with no notch");
    assert!((opened_rate - heard_rate).abs() < 0.005, "opened {opened_rate:+.4} s/d, heard {heard_rate:+.4} s/d");
}

/// Where `scripts/tones-crosscheck.sh` puts recordings on an Android
/// device; `TGBRIDGE_TONES_DIR` names another folder.
const ON_DEVICE: &str = "/data/local/tmp/tgbridge-tones";

/// Recordings a microphone made, tones and all, read without the tones
/// found in them, against Open Timegrapher's own command-line tool
/// reading the same file with the same tones given to its `--notch`.
///
/// `scripts/tones-crosscheck.sh` runs this twice. The first run writes
/// what is found in each recording beside it (`NAME.found`). The script
/// has the CLI read each with those, and the second run holds the
/// bridge's figures to the CLI's (`NAME.json`, read with `NAME.notch`).
/// Without recordings the test says so and passes.
#[test]
fn recordings_read_as_the_cli_reads_them_with_the_same_notches() {
    let dir = std::env::var("TGBRIDGE_TONES_DIR").unwrap_or_else(|_| ON_DEVICE.to_string());
    let mut sounds: Vec<PathBuf> = std::fs::read_dir(&dir)
        .map(|d| {
            d.filter_map(|e| e.ok().map(|e| e.path()))
                .filter(|p| p.extension().is_some_and(|x| x == "wav" || x == "flac"))
                .collect()
        })
        .unwrap_or_default();
    sounds.sort();
    if sounds.is_empty() {
        println!("no recordings in {dir}: skipped (scripts/tones-crosscheck.sh puts them there)");
        return;
    }
    for sound in &sounds {
        let name = sound.file_stem().unwrap().to_string_lossy().into_owned();
        let cfg = Config {
            average_s: 60.0,
            find_tones: true,
            ..Default::default()
        };
        let shared = Shared::file(&cfg, sound, 200.0).expect("the recording opens");
        let started = std::time::Instant::now();
        while !lock(&shared.session).ended() {
            assert!(started.elapsed().as_secs() < 900, "the replay never ended");
            std::thread::sleep(Duration::from_millis(50));
        }
        shared.stop();
        let snap = lock(&shared.session).snapshot(30.0);
        let found: Vec<String> = lock(&shared.session).notch_hz().iter().map(|hz| format!("{hz}")).collect();
        let found = found.join(",");
        std::fs::write(sound.with_extension("found"), &found).expect("what was found is written");
        let r = &snap["reading"];
        println!(
            "{name}: notched {} | {} s/d  {}  {} ms",
            if found.is_empty() { "nothing" } else { &found },
            snap["cards"]["rate"]["figure"].as_str().unwrap_or("-"),
            snap["cards"]["amplitude"]["figure"].as_str().unwrap_or("-"),
            snap["cards"]["beat_error"]["figure"].as_str().unwrap_or("-"),
        );
        // The CLI's reading, where it read the file with these notches.
        let with = std::fs::read_to_string(sound.with_extension("notch")).ok();
        let cli = std::fs::read_to_string(sound.with_extension("json")).ok();
        let (Some(with), Some(cli)) = (with, cli) else {
            println!("  no reading of the CLI's beside it yet");
            continue;
        };
        assert_eq!(with.trim(), found, "{name}: the CLI read it with other notches");
        let cli: Value = serde_json::from_str(&cli).expect("the CLI's JSON");
        // Its rate on the sound card's own clock, as the app reads one with
        // no correction typed. Where the command line reads a clock from
        // the recording's USB lines, its headline rate is put on true time
        // by it, and the card's is `rate_card_s_per_day` (its `analyze/3`,
        // #2105); a command line before that gives the card's alone.
        let cli_rate = cli
            .get("rate_card_s_per_day")
            .filter(|v| v.is_number())
            .map_or_else(|| num(&cli["rate_s_per_day"]), num);
        let cli_amp = num(&cli["amplitude_deg"]);
        let (rate, amp) = (num(&r["rate_s_per_day"]), num(&r["amplitude_deg"]));
        println!(
            "  the CLI with --notch: {cli_rate:+.3} s/d {cli_amp:.2} deg {} ms | the app: {rate:+.3} s/d {amp:.2} deg {} ms",
            cli["beat_error_unlock_ms"], r["beat_error_unlock_ms"],
        );
        assert_eq!(r["bph"], cli["bph"], "{name}: the beat rate found");
        assert!((rate - cli_rate).abs() < 0.3, "{name}: rate {rate} against the CLI's {cli_rate}");
        assert!((amp - cli_amp).abs() < 1.5, "{name}: amplitude {amp} against the CLI's {cli_amp}");
        // The unlock's beat error where both give it: on a faint signal
        // either may time the beat error from the drop alone.
        if let (Some(be), Some(cli_be)) = (r["beat_error_unlock_ms"].as_f64(), cli["beat_error_unlock_ms"].as_f64()) {
            assert!((be.abs() - cli_be.abs()).abs() < 0.05, "{name}: beat error {be} against the CLI's {cli_be}");
        }
    }
}

/// A tone typed at or near half the sample rate is not notched: core's
/// filter there is unstable, and the take would have no readings. What is
/// not a number of hertz above nothing is left out too.
#[test]
fn a_tone_typed_near_half_the_rate_is_not_notched() {
    let cfg = Config {
        notch_hz: vec![9000.0, 23_500.0, 24_000.0, 30_000.0, f64::INFINITY, f64::NAN, -5.0],
        ..Default::default()
    };
    let s = Session::new(&config(cfg), false).expect("a session starts");
    assert_eq!(s.notch_hz(), vec![9000.0]);
}

/// With no watch on the stand, a steady tone in the quiet is not taken:
/// nothing ticks over the quiet there, and a look was taking faint lines,
/// notching them out of the input's next takes and remembering them for
/// 30 days (DECISIONS 55). With the watch on, the same tone is (as above).
/// One there from the start is notched by the take's first look, and so
/// never comes up; one that starts at 15 s, after it, would have
/// (DECISIONS 174).
#[test]
fn with_no_watch_on_the_stand_no_tone_is_taken() {
    let folder = scratch("no-watch");
    let file = folder.join("tones.json");
    let n = (60.0 * f64::from(RATE)) as usize;
    let later = 15 * RATE as usize;
    let quiet: Vec<f32> = (0..n)
        .map(|i| {
            let at = 2.0 * std::f64::consts::PI * i as f64 / f64::from(RATE);
            let second = if i < later { 0.0 } else { 0.02 * (9000.0 * at).sin() };
            (0.02 * (13_330.0 * at).sin() + second) as f32
        })
        .collect();
    let cfg = Config {
        find_tones: true,
        tones_file: Some(file.to_string_lossy().into_owned()),
        input_key: "usb".into(),
        device: "usb microphone".into(),
        ..Default::default()
    };
    let (_, snap) = heard(cfg, &quiet, true);
    assert_eq!(snap["status"]["tones"]["came_up"], json!([]), "{}", snap["status"]["tones"]);
    let known = tgbridge::tones::known_doc(&file, tgbridge::tones::today());
    let inputs = known["inputs"].as_array().map_or(0, Vec::len);
    assert_eq!(inputs, 0, "nothing remembered: {known}");
}

/// A look not taken, with nothing ticking and no watch heard, breaks the
/// run of looks a tone is seen by: three running are half a minute of it,
/// which no passing sound lasts. A tone found in two looks with the watch
/// on, then in none for the 20 s it was off the stand, and in one more once
/// it was back, was seen, said, and remembered for 30 days (DECISIONS 170).
#[test]
fn looks_not_taken_break_the_run_a_tone_is_seen_by() {
    let folder = scratch("run-broken");
    let file = folder.join("tones.json");
    // The watch, and a tone from 6 s, after the first look; from 25 s to
    // 45 s the tone alone, the watch off the stand; then both again.
    let mut sound = watch_with(55.0, &[Tone(13_330.0, 0.012, 6.0)]);
    let (off, back) = (25 * RATE as usize, 45 * RATE as usize);
    for (i, v) in sound.iter_mut().enumerate().take(back).skip(off) {
        *v = 0.012 * (2.0 * std::f64::consts::PI * 13_330.0 * i as f64 / f64::from(RATE)).sin() as f32;
    }
    let cfg = Config {
        find_tones: true,
        tones_file: Some(file.to_string_lossy().into_owned()),
        input_key: "usb".into(),
        device: "usb microphone".into(),
        settle_s: 20.0,
        ..Default::default()
    };
    let mut s = Session::new(&config(cfg), true).expect("a session starts");
    let start = SystemTime::now();
    feed(&mut s, &sound[..off], start);
    // Put back in another position: while it settles no reading is kept,
    // so none of the watch, which core gives some seconds behind the
    // sound, says it is heard while it is off the stand.
    s.set_position("CU");
    feed(&mut s, &sound[off..], start + Duration::from_secs(25));
    let _ = s.stop();
    let snap = s.snapshot(30.0);
    assert_eq!(snap["status"]["tones"]["came_up"], json!([]), "{}", snap["status"]["tones"]);
    let known = tgbridge::tones::known_doc(&file, tgbridge::tones::today());
    assert!(known["inputs"].as_array().is_none_or(Vec::is_empty), "nothing remembered: {known}");
}

/// A watch that a steady tone hides from core: faint, under a loud 4 kHz
/// line, with its ticks hardly over the quiet. Without the tone finder core
/// hears no watch. The take's first look notches the tone whatever it
/// finds, core then hears the watch, and the later looks, which take a tone
/// only where core hears a watch or something ticks, remember it for the
/// input's next takes (DECISIONS 55).
///
/// Three looks running must count, and here only where a reading says
/// core hears the watch. Fed faster than real time, the readings trail the
/// sound (core's `push_without_waiting`), by 5 to 30 s on this PC with the
/// other tests running beside it, so 45 s of sound now and then left too
/// few looks after the first such reading and nothing was remembered: 75 s
/// leaves enough (DECISIONS 66). A microphone's readings are current.
#[test]
fn a_watch_a_tone_hides_is_heard_and_the_tone_remembered() {
    let folder = scratch("drowned");
    let file = folder.join("tones.json");
    let sound: Vec<f32> = watch_with(75.0, &[])
        .iter()
        .enumerate()
        .map(|(i, v)| 0.03 * v + 0.3 * (2.0 * std::f64::consts::PI * 4000.0 * i as f64 / f64::from(RATE)).sin() as f32)
        .collect();
    let (_, unheard) = heard(Config::default(), &sound, true);
    assert_eq!(unheard["reading"]["watch_heard"], false, "core hears no watch under the tone");
    let cfg = Config {
        find_tones: true,
        tones_file: Some(file.to_string_lossy().into_owned()),
        input_key: "usb".into(),
        device: "usb microphone".into(),
        ..Default::default()
    };
    let (notched, snap) = heard(cfg, &sound, true);
    assert_eq!(notched, vec![4000.0], "the first look notches it");
    assert_eq!(snap["reading"]["watch_heard"], true);
    assert!((num(&snap["reading"]["rate_s_per_day"]) - 4.0).abs() < 0.2, "{}", snap["reading"]["rate_s_per_day"]);
    let known = tgbridge::tones::known_doc(&file, tgbridge::tones::today());
    assert_eq!(known["inputs"][0]["text"], "4 kHz", "remembered: {known}");
}
