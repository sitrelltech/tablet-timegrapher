// SPDX-License-Identifier: GPL-3.0-or-later

//! What a snapshot carries. The app asks for a snapshot twice a second,
//! and it carried every part whether the screen drew it or not: the take's
//! trend, four fifths of it from ten minutes on, went to a screen with no
//! chart. The parts drawn only by a pane or a switch are now sent when
//! asked for ([`Wants`]), the cards read once a second, and the strip is
//! sent only the marks it can show (DECISIONS 48).

use std::time::{Duration, SystemTime};

use serde_json::Value;
use tgbridge::session::{Config, Rows, Session, Wants};
use timegrapher_core as tg;

use tg::capture::{Block, Event};
use tg::synth::SynthConfig;

fn watch(seconds: f64) -> tg::Audio {
    let cfg = SynthConfig {
        duration_s: seconds,
        bph: 21_600,
        rate_s_per_day: 5.0,
        beat_error_ms: 0.4,
        ..Default::default()
    };
    tg::synth::generate(&cfg, |_| 270.0, |_| 0.0)
}

/// Feed `audio` up to `to_s`, a tenth of a second at a time, each block
/// stamped as a microphone's would be: `gap_s` later for each of `stops`
/// it has passed, so each stop is a break.
fn feed(s: &mut Session, audio: &tg::Audio, to_s: f64, stops: &[f64], gap_s: f64) {
    feed_from(s, audio, 0.0, to_s, stops, gap_s);
}

/// [`feed`] from `from_s` on: the sound after what the session was fed.
fn feed_from(s: &mut Session, audio: &tg::Audio, from_s: f64, to_s: f64, stops: &[f64], gap_s: f64) {
    let rate = f64::from(audio.sample_rate);
    let frames = (audio.sample_rate / 10) as usize;
    let base = SystemTime::UNIX_EPOCH + Duration::from_secs(1_800_000_000);
    let to = ((to_s * rate) as usize).min(audio.samples.len());
    let mut fed = ((from_s * rate) as usize).min(to);
    while fed < to {
        let end = (fed + frames).min(to);
        let end_s = end as f64 / rate;
        let late = gap_s * stops.iter().filter(|&&at| end_s > at).count() as f64;
        s.feed(Event::Audio(Block {
            samples: audio.samples[fed..end].to_vec(),
            at: base + Duration::from_secs_f64(end_s + late),
        }));
        fed = end;
    }
}

fn heard(seconds: f64, stops: &[f64]) -> Session {
    let audio = watch(seconds);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 10.0,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    feed(&mut s, &audio, seconds, stops, 1.2);
    s
}

fn size(v: &Value) -> usize {
    serde_json::to_string(v).map_or(0, |t| t.len())
}

/// The times of the trend's readings: its rows less the empty one in each
/// gap, where the Charts' lines break (DECISIONS 176).
fn read_times(snap: &Value) -> Vec<f64> {
    let trend = &snap["trend"];
    let gaps: Vec<u64> = trend["gaps"].as_array().expect("its gaps").iter().filter_map(Value::as_u64).collect();
    let t = trend["t_s"].as_array().expect("a trend");
    t.iter().enumerate().filter(|&(i, _)| !gaps.contains(&(i as u64))).filter_map(|(_, t)| t.as_f64()).collect()
}

#[test]
fn the_parts_no_pane_draws_are_left_out() {
    let s = heard(90.0, &[]);
    let all = s.snapshot_for(30.0, Rows::AtTheBeat, Wants::ALL);
    let none = s.snapshot_for(30.0, Rows::AtTheBeat, Wants::from_bits(0));
    println!("whole snapshot {} bytes, with nothing a pane alone draws {} bytes", size(&all), size(&none));
    // The whole one has them all, and is what the bridge's own readers still get.
    assert_eq!(all, s.snapshot_rows(30.0, Rows::AtTheBeat));
    assert!(all["trend"]["t_s"].as_array().is_some_and(|t| t.len() > 60), "a point a second");
    assert!(all["spark"]["t_s"].as_array().is_some_and(|t| !t.is_empty()));
    assert!(all["reading"].is_object());
    let drawn: Vec<&str> = all["strip"]["overlays"]
        .as_array()
        .expect("overlays")
        .iter()
        .filter_map(|o| o["key"].as_str())
        .collect();
    assert!(drawn.contains(&"rate") && drawn.contains(&"amplitude"), "{drawn:?}");
    // The plain bench: none of them.
    assert!(none.get("trend").is_none() && none.get("spark").is_none(), "no trend, no line under the cards");
    assert!(none["reading"].is_null(), "no reading for a rate line not drawn");
    assert_eq!(none["strip"]["overlays"].as_array().map(Vec::len), Some(0));
    // What the cards, the strip and the status line draw is the same either way.
    for key in ["cards", "status", "position", "recorded_s", "beats_heard", "state"] {
        assert_eq!(all[key], none[key], "{key}");
    }
    assert_eq!(all["strip"]["beats"], none["strip"]["beats"]);
    assert!(size(&none) * 2 < size(&all), "{} of {} bytes", size(&none), size(&all));
    // Each part comes when asked for, and only the overlays switched on.
    let charts = s.snapshot_for(30.0, Rows::AtTheBeat, Wants::from_bits(1));
    assert_eq!(charts["trend"], all["trend"]);
    assert!(charts.get("spark").is_none());
    let spark = s.snapshot_for(30.0, Rows::AtTheBeat, Wants::from_bits(2));
    assert_eq!(spark["spark"], all["spark"]);
    let line = s.snapshot_for(30.0, Rows::AtTheBeat, Wants::from_bits(4));
    assert_eq!(line["reading"], all["reading"]);
    let amplitude = s.snapshot_for(30.0, Rows::AtTheBeat, Wants::from_bits(16));
    let keys: Vec<&str> = amplitude["strip"]["overlays"]
        .as_array()
        .expect("overlays")
        .iter()
        .filter_map(|o| o["key"].as_str())
        .collect();
    assert_eq!(keys, ["amplitude"]);
    let beat_error = s.snapshot_for(30.0, Rows::AtTheBeat, Wants::from_bits(32));
    let keys: Vec<&str> = beat_error["strip"]["overlays"]
        .as_array()
        .expect("overlays")
        .iter()
        .filter_map(|o| o["key"].as_str())
        .collect();
    let of_all: Vec<&str> = drawn.iter().copied().filter(|k| k.starts_with("beat_error")).collect();
    assert!(!keys.is_empty());
    assert_eq!(keys, of_all, "the beat error's, by the unlock and by the drop where each was read");
}

/// A trend the app holds already is left out of the snapshot, which says
/// so, until the trend changes. With the Charts on show the whole trend
/// came with every snapshot, twice a second, though it changes once a
/// second at most, and it was most of each (DECISIONS 48 and 177).
#[test]
fn a_trend_held_already_is_left_out_until_it_changes() {
    let audio = watch(60.0);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 10.0,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    feed(&mut s, &audio, 30.0, &[], 1.2);
    let charts = Wants::from_bits(1);
    let first = s.snapshot_for(30.0, Rows::AtTheBeat, charts);
    let rev = first["trend_rev"].as_u64().expect("the trend's revision");
    assert!(first["trend"]["t_s"].as_array().is_some_and(|t| !t.is_empty()), "the trend");
    // Asked again holding it, with no new second heard: left out, and said
    // to be. The rest is as it was.
    let held = Wants { trend_held: rev, ..charts };
    let again = s.snapshot_for(30.0, Rows::AtTheBeat, held);
    assert!(again.get("trend").is_none(), "the trend held, sent again");
    assert_eq!(again["trend_unchanged"], true);
    assert_eq!(again["trend_rev"].as_u64(), Some(rev));
    assert_eq!(again["cards"], first["cards"]);
    // Heard on, a second at a time, until the figures reach a second more,
    // as they do some seconds at a time: its point is kept, and the trend
    // sent again with a new revision. So the Charts follow a take while it
    // is heard.
    let (mut to, mut on) = (30.0, again.clone());
    while on["trend_rev"].as_u64() == Some(rev) && to < 60.0 {
        feed_from(&mut s, &audio, to, to + 1.0, &[], 1.2);
        to += 1.0;
        on = s.snapshot_for(30.0, Rows::AtTheBeat, held);
    }
    let kept = on["trend_rev"].as_u64().expect("its revision");
    assert_ne!(kept, rev, "a point kept by {to} s, sent with a new revision");
    let newest = |snap: &Value| read_times(snap).last().copied();
    assert!(newest(&on) > newest(&first), "the points kept: {:?} after {:?}", newest(&on), newest(&first));
    println!("the trend's newest point {:?} at 30 s, {:?} at {to} s", newest(&first), newest(&on));
    // Average Over changed: the trend is behind, and sent again.
    let held = Wants { trend_held: kept, ..charts };
    s.set_average(20.0);
    let changed = s.snapshot_for(30.0, Rows::AtTheBeat, held);
    assert_eq!(changed["trend"]["behind"], true, "the trend behind, sent");
    let behind = changed["trend_rev"].as_u64().expect("its revision");
    assert_ne!(behind, kept);
    // Read again: sent again, and then left out again.
    s.read_trend_now();
    let read = s.snapshot_for(30.0, Rows::AtTheBeat, Wants { trend_held: behind, ..charts });
    assert_eq!(read["trend"]["behind"], false, "the trend read again, sent");
    let now = read["trend_rev"].as_u64().expect("its revision");
    assert!(s.snapshot_for(30.0, Rows::AtTheBeat, Wants { trend_held: now, ..charts }).get("trend").is_none());
    // A take begun since never has this one's revision.
    let next = heard(30.0, &[]);
    let other = next.snapshot_for(30.0, Rows::AtTheBeat, Wants { trend_held: now, ..charts });
    assert!(other.get("trend").is_some(), "another take's trend, left out");
    // Not asked for, nothing of it is said.
    let none = s.snapshot_for(30.0, Rows::AtTheBeat, Wants::from_bits(0));
    assert!(none.get("trend_rev").is_none() && none.get("trend_unchanged").is_none());
}

/// A trend read again that keeps no point, as a take with no reading in it
/// is read after a change of Average Over, is no longer behind, and is sent
/// again to say so. Left out as held at the revision it had while behind,
/// the Charts would say it was being read again for good (DECISIONS 177).
#[test]
fn a_trend_read_again_to_no_point_is_sent_again() {
    let silence = tg::Audio {
        samples: vec![0.0; 10 * 48_000],
        sample_rate: 48_000,
    };
    let cfg = Config {
        sample_rate: silence.sample_rate,
        average_s: 10.0,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    feed(&mut s, &silence, 10.0, &[], 1.2);
    let charts = Wants::from_bits(1);
    s.set_average(20.0);
    let behind = s.snapshot_for(30.0, Rows::AtTheBeat, charts);
    assert_eq!(behind["trend"]["behind"], true, "behind, to be read again");
    let rev = behind["trend_rev"].as_u64().expect("its revision");
    s.read_trend_now();
    let read = s.snapshot_for(30.0, Rows::AtTheBeat, Wants { trend_held: rev, ..charts });
    assert_eq!(read["trend"]["behind"], false, "read again, and sent to say so");
    assert!(read_times(&read).is_empty(), "no point in silence: {:?}", read_times(&read));
}

/// The cards show the reading at the newest whole second the figures have
/// reached, the trend's own newest point: one reading a second.
#[test]
fn the_cards_are_read_once_a_second() {
    let s = heard(45.0, &[]);
    let snap = s.snapshot(30.0);
    let at = snap["reading"]["time_s"].as_f64().expect("a reading");
    assert!((at - at.round()).abs() < 1e-9, "read at a whole second: {at}");
    let newest = snap["trend"]["t_s"].as_array().and_then(|t| t.last()).and_then(Value::as_f64);
    assert_eq!(newest, Some(at), "the trend's newest point");
    assert!(snap["cards"]["rate"]["figure"].is_string(), "{}", snap["cards"]["rate"]);
}

/// The strip is sent the breaks, moves and settles it can show: its span,
/// and the page before on a paper kept still. Before, every one of the
/// take's went in every snapshot, and was walked in every frame.
#[test]
fn the_strip_is_sent_only_the_marks_it_can_show() {
    let stops = [10.0, 25.0, 100.0, 115.0];
    let s = heard(130.0, &stops);
    let snap = s.snapshot(30.0);
    let breaks: Vec<f64> = snap["strip"]["breaks"]
        .as_array()
        .expect("breaks")
        .iter()
        .filter_map(Value::as_f64)
        .collect();
    let recorded = snap["recorded_s"].as_f64().expect("its length");
    assert!(!breaks.is_empty(), "the late stops are breaks on the strip");
    assert!(breaks.iter().all(|&b| b >= recorded - 60.0), "{breaks:?} of {recorded} s");
    // The whole take's are still there to be had.
    let whole = s.snapshot(1.0e9);
    let all = whole["strip"]["breaks"].as_array().map_or(0, Vec::len);
    assert!(all > breaks.len(), "{all} breaks in the whole take, {} on the strip", breaks.len());
    // The position the strip begins in is sent, though it was set before it.
    let moves = snap["strip"]["moves"].as_array().expect("moves");
    assert_eq!(moves.len(), 1, "{moves:?}");
    assert_eq!(moves[0]["code"], "DU");
}

/// A stretch skipped for a break holds no sound, and the trend takes no
/// reading in it. Before, the trend read every second of it, under the
/// lock the listening needs: after ten minutes skipped (what a step of the
/// tablet's clock once made of nothing), half a second on a desktop for
/// one block (DECISIONS 51).
#[test]
fn the_trend_reads_nothing_in_a_stretch_skipped_for_a_break() {
    let audio = watch(40.0);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 10.0,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    let started = std::time::Instant::now();
    feed(&mut s, &audio, 40.0, &[20.0], 600.0);
    let took = started.elapsed();
    let snap = s.snapshot(30.0);
    let recorded = snap["recorded_s"].as_f64().expect("its length");
    assert!(recorded > 600.0, "the take's clock runs on across the break: {recorded}");
    let t = read_times(&snap);
    let inside = t.iter().filter(|&&s| s > 21.0 && s < 619.0).count();
    println!("{} trend points, {inside} inside the stretch skipped; fed in {took:?}", t.len());
    assert_eq!(inside, 0, "no reading in the ten minutes with no sound");
    assert!(t.iter().any(|&s| s < 20.0) && t.iter().any(|&s| s > 620.0), "readings either side: {t:?}");
}

/// The trend read again after a change of setting leaves a break out as
/// the trend read while listening does: no reading in it, and none of the
/// trend's points spent on its seconds. Read again, it took a reading at
/// the break's seconds too, from the beats before it (DECISIONS 87).
#[test]
fn the_trend_read_again_reads_nothing_in_a_break() {
    let audio = watch(40.0);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 10.0,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    feed(&mut s, &audio, 40.0, &[20.0], 600.0);
    let trend = |s: &Session| -> Vec<f64> { read_times(&s.snapshot(30.0)) };
    let heard = trend(&s);
    s.set_average(20.0);
    s.read_trend_now();
    let again = trend(&s);
    let inside: Vec<f64> = again.iter().copied().filter(|&t| t > 21.0 && t < 619.0).collect();
    println!("{} points as heard, {} read again; inside the break: {inside:?}", heard.len(), again.len());
    assert!(inside.is_empty(), "no reading in the ten minutes with no sound: {inside:?}");
    assert!(again.iter().any(|&t| t < 20.0) && again.iter().any(|&t| t > 620.0), "readings either side: {again:?}");
}

/// The last minutes read again, which the sparklines and the strip's lines
/// draw, leave a break out too. A break short enough for the beats before
/// it to reach into it tells: each of its seconds would be read from them
/// (DECISIONS 87 and 148).
#[test]
fn the_last_minutes_read_again_read_nothing_in_a_break() {
    let audio = watch(40.0);
    let cfg = Config {
        sample_rate: audio.sample_rate,
        average_s: 10.0,
        ..Default::default()
    };
    let mut s = Session::new(&cfg, true).expect("a session starts");
    feed(&mut s, &audio, 40.0, &[30.0], 20.0);
    s.set_average(20.0);
    s.read_trend_now();
    let snap = s.snapshot(30.0);
    let spark: Vec<f64> = snap["spark"]["t_s"].as_array().expect("the last minute").iter().filter_map(Value::as_f64).collect();
    let inside: Vec<f64> = spark.iter().copied().filter(|&t| t > 30.0 && t < 50.0).collect();
    assert!(inside.is_empty(), "no reading in the 20 s with no sound: {inside:?}");
    assert!(spark.iter().any(|&t| t < 30.0) && spark.iter().any(|&t| t > 50.0), "readings either side: {spark:?}");
}

/// A beat rate picked on a stopped take keeps its strip. The strip's
/// anchor was let go with the rate and set again only as more sound came:
/// a take stopped, or opened and played to its end, showed an empty strip
/// under the cards' figures until Centre was pressed (DECISIONS 88).
#[test]
fn a_rate_picked_on_a_stopped_take_keeps_its_strip() {
    let mut s = heard(30.0, &[]);
    let _ = s.stop();
    let beats = |s: &Session| s.snapshot(30.0)["strip"]["beats"].as_array().map_or(0, Vec::len);
    let stopped = beats(&s);
    assert!(stopped > 0, "the strip as the take stopped");
    // The rate Auto found, held: core keeps the beats it read at it.
    s.retune(Some(21_600), None, "");
    let held = beats(&s);
    println!("{stopped} beats on the strip at Stop, {held} with the rate held");
    assert!(held > 0, "the strip still drawn with the rate held");
}

/// The strip's overlays and its rows are read from a reading each second
/// over the longest strip, past the first ten minutes of a take too. The
/// trend before the last minute is thinned as the take grows (a reading
/// every two seconds from ten minutes, every 32 at four hours), and the
/// overlays and rows took it as it was thinned: a five minute strip's
/// lines had half their readings at twelve minutes, and lost most of them
/// past a day (DECISIONS 94).
#[test]
fn a_strips_lines_have_a_reading_a_second_past_ten_minutes() {
    let s = heard(720.0, &[]);
    let snap = s.snapshot(300.0);
    let t = snap["recorded_s"].as_f64().expect("its length");
    let rate = snap["strip"]["overlays"]
        .as_array()
        .expect("overlays")
        .iter()
        .find(|o| o["key"] == "rate")
        .expect("the rate's line")
        .clone();
    let times: Vec<f64> = rate["runs"]
        .as_array()
        .expect("runs")
        .iter()
        .flat_map(|run| run.as_array().expect("a run").iter().filter_map(|p| p[0].as_f64()).collect::<Vec<_>>())
        .collect();
    let before_the_last_minute = times.iter().filter(|&&x| x > t - 290.0 && x < t - 70.0).count();
    println!("{} readings on the line, {before_the_last_minute} from 290 s to 70 s before the end", times.len());
    assert!(before_the_last_minute >= 200, "a reading a second: {before_the_last_minute} in 220 s");
}
