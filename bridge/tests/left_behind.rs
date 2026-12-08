// SPDX-License-Identifier: GPL-3.0-or-later

//! A take's folder left unfinished where takes are written as they are
//! heard: the app closed or killed before its Stop, or the tablet run flat.
//! Such a take was deleted at the next Listen though it was to be kept.
//! `catalog::left_behind` says whether a folder is still recorded into, and
//! brings one that is not up to its sound, with core's own calls.

mod common;

use std::path::{Path, PathBuf};
use std::time::{Duration, SystemTime};

use tgbridge::catalog;
use tgbridge::session::{Config, Session};
use tgbridge::sources::{lock, Shared};
use timegrapher_core as tg;

use tg::capture::{Block, Event};
use tg::synth::SynthConfig;

const RATE: u32 = 48_000;

fn scratch(name: &str) -> common::Scratch {
    common::Scratch::new(&format!("left-{name}"))
}

fn watch(seconds: f64) -> Vec<f32> {
    let cfg = SynthConfig {
        sample_rate: RATE,
        duration_s: seconds,
        bph: 21_600,
        rate_s_per_day: 4.0,
        beat_error_ms: 0.6,
        ..Default::default()
    };
    tg::synth::generate(&cfg, |_| 270.0, |_| 0.0).samples
}

/// Feed `samples` in tenths of a second, each stamped as a microphone's.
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

fn record(dir: &Path) -> serde_json::Value {
    serde_json::from_slice(&std::fs::read(dir.join(tg::take::RECORD)).unwrap()).unwrap()
}

/// A microphone's take heard for 12.5 s, its session then let go without a
/// Stop, as when the app is killed: its folder, still holding its sound.
fn left_unstopped(scratch_dir: &Path) -> PathBuf {
    let cfg = Config {
        sample_rate: RATE,
        average_s: 20.0,
        save_dir: Some(scratch_dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    feed(&mut s, &watch(12.5), SystemTime::now());
    let dir = PathBuf::from(s.snapshot(30.0)["status"]["take_dir"].as_str().expect("its folder").to_string());
    // While it is heard, its folder is in use, and is left as it is.
    let live = catalog::left_behind(&dir, true);
    assert_eq!(live["in_use"], true, "{live}");
    assert!(dir.join(tg::take::CLOCK_LOG).is_file(), "the clock log is left while it is heard");
    drop(s);
    dir
}

#[test]
fn a_take_left_unstopped_is_brought_up_to_its_sound_to_keep() {
    let scratch_dir = scratch("mend");
    let dir = left_unstopped(&scratch_dir);
    let said = record(&dir)["duration_s"].as_f64().unwrap_or(0.0);
    assert!(said < 12.4, "its record lags its sound, as one left unstopped does: {said} s");
    // Looked at only: nothing is changed.
    let looked = catalog::left_behind(&dir, false);
    assert_eq!(looked["in_use"], false, "{looked}");
    let length = looked["length_s"].as_f64().expect("the length of its sound");
    assert!((length - 12.5).abs() < 0.11, "12.5 s of sound: {length}");
    assert_eq!(record(&dir)["duration_s"].as_f64().unwrap_or(0.0), said, "looking changes nothing");
    // Made ready to keep: its record says what its sound holds, and its clock log goes, as at Stop.
    let mended = catalog::left_behind(&dir, true);
    assert_eq!(mended["in_use"], false);
    let now = record(&dir)["duration_s"].as_f64().expect("a length");
    assert!((now - length).abs() < 1e-6, "{now} s written, {length} s heard");
    assert!(!dir.join(tg::take::CLOCK_LOG).exists(), "no clock log");
    let mut lock_file = dir.clone().into_os_string();
    lock_file.push(".lock");
    assert!(!Path::new(&lock_file).exists(), "no lock file left beside it");
    // And it reads as a take, and opens again with all its sound.
    let kept = catalog::read_take(&dir).expect("it reads as a take");
    assert!(!kept.sound.is_empty());
    let shared = Shared::take(&Config::default(), &dir).expect("it opens");
    let started = std::time::Instant::now();
    while !lock(&shared.session).ended() {
        assert!(started.elapsed().as_secs() < 60, "the opened take never ended");
        std::thread::sleep(Duration::from_millis(20));
    }
    let heard = shared.meter()[1];
    assert!((heard - length).abs() < 0.11, "{heard} s heard again of {length} s");
    shared.stop();
}

/// A take left unstopped whose length can't be read (its record lists an
/// hour not in its folder) is made ready to keep all the same, as the app
/// keeps one marked to keep that holds sound: its clock log goes, as no
/// kept take may carry one. It was left in (DECISIONS 181).
#[test]
fn a_take_whose_length_cannot_be_read_is_kept_without_its_clock_log() {
    let scratch_dir = scratch("unread");
    let dir = left_unstopped(&scratch_dir);
    let mut said = record(&dir);
    said["segments"] = serde_json::json!(["audio-001.wav", "audio-002.wav"]);
    std::fs::write(dir.join(tg::take::RECORD), said.to_string()).unwrap();
    let mended = catalog::left_behind(&dir, true);
    assert!(mended["length_s"].is_null(), "an hour it lists is not there: {mended}");
    assert_eq!(mended["sound_files"], 1, "its sound is: {mended}");
    assert!(!dir.join(tg::take::CLOCK_LOG).exists(), "no clock log");
}

/// Copy every file of the folder `from` into `to`, as they stand on disk.
fn copy_folder(from: &Path, to: &Path) {
    std::fs::create_dir_all(to).unwrap();
    for e in std::fs::read_dir(from).unwrap().flatten() {
        if e.path().is_file() {
            std::fs::copy(e.path(), to.join(e.file_name())).unwrap();
        }
    }
}

/// A take as a kill or a flat battery leaves it: no destructor run, so its
/// WAV's header says only what core last wrote into it (every 10 s, every
/// second in the first 3 s), its `session.json` lags as far, and what was
/// still held in memory is not there. The folder is copied while the take
/// is still being heard, which is what is on disk at such a moment.
#[test]
fn a_take_killed_part_way_is_kept_with_the_sound_on_disk() {
    let scratch_dir = scratch("killed");
    let cfg = Config {
        sample_rate: RATE,
        average_s: 20.0,
        save_dir: Some(scratch_dir.to_string_lossy().into_owned()),
        software: "tgbridge test".into(),
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    feed(&mut s, &watch(15.5), SystemTime::now());
    let live = PathBuf::from(s.snapshot(30.0)["status"]["take_dir"].as_str().expect("its folder").to_string());
    let killed = scratch_dir.join("killed-copy");
    copy_folder(&live, &killed);
    let wav = std::fs::read_dir(&killed)
        .unwrap()
        .flatten()
        .map(|e| e.path())
        .find(|p| tg::flac::is_wav(p))
        .expect("its sound, still a WAV");
    let header = tg::audio::info(&wav).ok().and_then(|i| i.frames).map(|f| f as f64 / f64::from(RATE));
    let said = record(&killed)["duration_s"].as_f64().unwrap_or(0.0);
    let looked = catalog::left_behind(&killed, false);
    assert_eq!(looked["in_use"], false, "a copy holds no lock: {looked}");
    assert_eq!(looked["sound_files"], 1);
    let length = looked["length_s"].as_f64().expect("its sound's length, read from the sound");
    println!("killed at 15.5 s heard: header {header:?} s, session.json {said} s, sound on disk {length} s");
    assert!(length > said + 1.0, "the sound runs on past what its record last said: {length} > {said}");
    assert!(length <= 15.5 + 1e-6 && length > 12.0, "{length} s of 15.5 heard");
    let mended = catalog::left_behind(&killed, true);
    assert_eq!(mended["length_s"].as_f64(), Some(length));
    assert!((record(&killed)["duration_s"].as_f64().expect("a length") - length).abs() < 1e-6);
    assert!(!killed.join(tg::take::CLOCK_LOG).exists(), "no clock log");
    let shared = Shared::take(&Config::default(), &killed).expect("it opens");
    let started = std::time::Instant::now();
    while !lock(&shared.session).ended() {
        assert!(started.elapsed().as_secs() < 60, "the opened take never ended");
        std::thread::sleep(Duration::from_millis(20));
    }
    let heard = shared.meter()[1];
    assert!((heard - length).abs() < 0.11, "{heard} s heard again of {length} s");
    shared.stop();
    drop(s);
}

/// Keeping takes as FLAC stops before an hour when told to (a take is
/// being heard or opened), leaving its WAV for another time, and goes on
/// when told it may.
#[test]
fn keeping_as_flac_waits_while_a_take_is_heard() {
    let scratch_dir = scratch("flac");
    let take = left_unstopped(&scratch_dir);
    catalog::left_behind(&take, true);
    assert_eq!(catalog::holding_wav(&scratch_dir), serde_json::json!([take.to_string_lossy()]));
    catalog::stop_keeping_as_flac(true);
    assert_eq!(catalog::keep_as_flac(&take)["hours"], 0, "paused: its hour waits");
    assert_eq!(catalog::holding_wav(&scratch_dir).as_array().map(Vec::len), Some(1));
    catalog::stop_keeping_as_flac(false);
    assert_eq!(catalog::keep_as_flac(&take)["hours"], 1);
    assert_eq!(catalog::holding_wav(&scratch_dir), serde_json::json!([]));
    let flac: Vec<String> = std::fs::read_dir(&take)
        .unwrap()
        .flatten()
        .map(|e| e.file_name().to_string_lossy().into_owned())
        .filter(|n| n.ends_with(".flac"))
        .collect();
    assert_eq!(flac.len(), 1, "its hour as FLAC");
    let length = catalog::left_behind(&take, false)["length_s"].as_f64().expect("a length");
    assert!((length - 12.5).abs() < 0.11, "{length} s, all of it");
}

#[test]
fn a_folder_with_no_sound_has_no_length() {
    let scratch_dir = scratch("empty");
    let dir = scratch_dir.join("2026-12-05T10-00-00_DU");
    std::fs::create_dir_all(&dir).unwrap();
    let looked = catalog::left_behind(&dir, true);
    assert_eq!(looked["in_use"], false);
    assert!(looked["length_s"].is_null(), "{looked}");
}
