// SPDX-License-Identifier: GPL-3.0-or-later

//! Sound files that Open Timegrapher's own command-line tool wrote and read,
//! replayed through the bridge by core's file replay: the app's "play a
//! file" input.
//!
//! `scripts/cli-crosscheck.sh` writes the files with `timegrapher synth`,
//! reads each with `timegrapher analyze --json`, and puts both where this
//! test looks. Without them the test says so and passes, so the suite runs
//! on a machine that has no copy of the CLI.

use std::path::{Path, PathBuf};

use serde_json::Value;
use tgbridge::session::Config;
use tgbridge::sources::{lock, Shared};
use timegrapher_core as tg;

use tg::figure_text::{self, base_digits as base};

/// Where the files are on an Android device; `TGBRIDGE_CLI_DIR` names
/// another folder.
const ON_DEVICE: &str = "/data/local/tmp/tgbridge-cli";

fn num(v: &Value) -> f64 {
    v.as_f64().unwrap_or_else(|| panic!("a number, not {v}"))
}

/// Replay `wav` through the bridge, as fast as it is analysed, and give
/// the stopped take's snapshot.
fn replayed(wav: &Path, average_s: f64) -> Value {
    let cfg = Config {
        average_s,
        ..Default::default()
    };
    let shared = Shared::file(&cfg, wav, 100.0).expect("the file opens");
    let started = std::time::Instant::now();
    while !lock(&shared.session).ended() {
        assert!(started.elapsed().as_secs() < 300, "the replay never ended");
        std::thread::sleep(std::time::Duration::from_millis(50));
    }
    shared.stop();
    let snap = lock(&shared.session).snapshot(30.0);
    snap
}

#[test]
fn files_read_as_the_cli_reads_them() {
    let dir = std::env::var("TGBRIDGE_CLI_DIR").unwrap_or_else(|_| ON_DEVICE.to_string());
    let mut wavs: Vec<PathBuf> = std::fs::read_dir(&dir)
        .map(|d| {
            d.filter_map(|e| e.ok().map(|e| e.path()))
                .filter(|p| p.extension().is_some_and(|x| x == "wav" || x == "flac"))
                .collect()
        })
        .unwrap_or_default();
    wavs.sort();
    if wavs.is_empty() {
        println!("no files in {dir}: skipped (scripts/cli-crosscheck.sh puts them there)");
        return;
    }
    println!(
        "{:<8} {:>6} | {:>10} {:>9} {:>9} | {:>10} {:>9} {:>9} | cards",
        "file", "bph", "cli s/d", "cli deg", "cli ms", "app s/d", "app deg", "app ms"
    );
    for wav in &wavs {
        let cli: Value = serde_json::from_str(
            &std::fs::read_to_string(wav.with_extension("json")).expect("the CLI's reading beside it"),
        )
        .expect("the CLI's JSON");
        // The reading over a minute, which holds all of a one-minute take.
        let snap = replayed(wav, 60.0);
        let r = &snap["reading"];
        let (cli_rate, cli_amp, cli_be) = (
            num(&cli["rate_s_per_day"]),
            num(&cli["amplitude_deg"]),
            num(&cli["beat_error_unlock_ms"]).abs(),
        );
        let (rate, amp, be) = (
            num(&r["rate_s_per_day"]),
            num(&r["amplitude_deg"]),
            num(&r["beat_error_unlock_ms"]).abs(),
        );
        let cards = &snap["cards"];
        println!(
            "{:<8} {:>6} | {:>+10.3} {:>9.2} {:>9.3} | {:>+10.3} {:>9.2} {:>9.3} | {} s/d  {}  {} ms",
            wav.file_stem().unwrap().to_string_lossy(),
            r["bph"],
            cli_rate, cli_amp, cli_be, rate, amp, be,
            cards["rate"]["figure"].as_str().unwrap_or("-"),
            cards["amplitude"]["figure"].as_str().unwrap_or("-"),
            cards["beat_error"]["figure"].as_str().unwrap_or("-"),
        );
        assert_eq!(r["bph"], cli["bph"], "the beat rate found");
        assert!((rate - cli_rate).abs() < 0.3, "rate {rate} against the CLI's {cli_rate}");
        assert!((amp - cli_amp).abs() < 1.5, "amplitude {amp} against the CLI's {cli_amp}");
        assert!((be - cli_be).abs() < 0.03, "beat error {be} against the CLI's {cli_be}");
        // Where the take is no longer than the minute read, the figures on
        // the cards are the CLI's own, written by the same rule.
        if num(&cli["duration_s"]) <= 60.0 {
            let screen = |v: f64, d: usize, signed: bool| {
                figure_text::true_minus(&figure_text::figure(v, None, d, signed))
            };
            assert_eq!(cards["rate"]["figure"], screen(cli_rate, base::RATE, true));
            assert_eq!(
                cards["amplitude"]["figure"],
                format!("{}°", screen(cli_amp, base::AMPLITUDE, false))
            );
            assert_eq!(cards["beat_error"]["figure"], screen(cli_be, base::BEAT_ERROR, false));
        }
    }
}
