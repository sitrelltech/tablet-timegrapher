// SPDX-License-Identifier: GPL-3.0-or-later

//! What core knows that stays put while the app runs: its palette, its
//! positions, its averaging times and beat rates, its input limits, its
//! icons and its calibre table. The app draws its menus from these, so no
//! list or limit is typed twice.

use serde_json::{json, Value};
use timegrapher_core as tg;

use tg::calibres::{self, Calibre};
use tg::palette::{Palette, Rgb};
use tg::session::Position;

use crate::session::{position_doc, resolve};

fn hex(c: Rgb) -> String {
    c.css()
}

fn palette(p: &Palette) -> Value {
    json!({
        "window": hex(p.window),
        "card": hex(p.card),
        "control": hex(p.control),
        "control_hover": hex(p.control_hover),
        "control_active": hex(p.control_active),
        "raised": hex(p.raised),
        "separator": hex(p.separator),
        "text": hex(p.text),
        "text_secondary": hex(p.text_secondary),
        "text_tertiary": hex(p.text_tertiary),
        "accent": hex(p.accent),
        "on_accent": hex(p.on_accent),
        "tick": hex(p.tick),
        "tock": hex(p.tock),
        "positions": hex(p.positions),
        "bad": hex(p.bad),
        "live": hex(p.live),
        "rate": hex(p.trace_rate),
        "amplitude": hex(p.trace_amplitude),
        "beat_error": hex(p.trace_beat_error),
        "callout": hex(p.callout),
        "grid_opacity": p.grid_opacity,
        "axis_opacity": p.axis_opacity,
    })
}

/// Everything fixed, as one document, asked for once when the app starts.
pub fn core_info() -> Value {
    json!({
        "core": {
            "name": "timegrapher-core",
            "version": crate::CORE_VERSION,
            "commit": crate::CORE_COMMIT,
            "repository": crate::CORE_REPOSITORY,
            "license": "GPL-3.0-or-later",
        },
        "averages_s": tg::live::AVERAGES,
        "averages": tg::live::AVERAGES.iter().map(|s| json!({
            "s": s, "text": tg::figure_text::duration_text(*s),
        })).collect::<Vec<_>>(),
        "default_average_s": tg::live::DEFAULT_AVERAGE_S,
        "default_strip_s": tg::live::DEFAULT_STRIP_S,
        "standard_bph": tg::beats::STANDARD_BPH,
        "bph_range": [tg::input_domain::BPH_RANGE.start(), tg::input_domain::BPH_RANGE.end()],
        "bph_range_text": tg::input_domain::BPH_RANGE_TEXT,
        "default_lift_deg": tg::take::DEFAULT_LIFT_DEG,
        "lift_range_deg": [tg::input_domain::LIFT_RANGE_DEG.start(), tg::input_domain::LIFT_RANGE_DEG.end()],
        "lift_range_text": tg::input_domain::LIFT_RANGE_TEXT,
        "settle_s": tg::take::SETTLE_S,
        // Stop With No Beat's minutes, core's (#1934): the least and most it
        // can be set to, and what it starts at.
        "no_beat_stop_min": {
            "least": tg::power_reserve::NO_BEAT_STOP_MIN.start(),
            "most": tg::power_reserve::NO_BEAT_STOP_MIN.end(),
            "default": tg::power_reserve::NO_BEAT_STOP_DEFAULT_MIN,
        },
        "preferred_sample_rate": tg::capture::PREFERRED_RATE,
        "positions": Position::ALL.iter().map(|p| position_doc(*p)).collect::<Vec<_>>(),
        "positions_ten": Position::TEN.iter().map(|p| position_doc(*p)).collect::<Vec<_>>(),
        "palette": {
            "dark": palette(&tg::palette::DARK),
            "light": palette(&tg::palette::LIGHT),
            "sheet_backdrop_alpha": tg::palette::SHEET_BACKDROP_ALPHA,
            "band_fill": tg::palette::BAND_FILL,
        },
        "icons": {
            "grid": 24,
            "width": tg::icons::WIDTH,
            "rate": tg::icons::RATE,
            "amplitude": tg::icons::AMPLITUDE,
            "beat_error": tg::icons::BEAT_ERROR,
            "info": tg::icons::INFO,
        },
        "words": {
            "no_watch": tg::measure::NO_WATCH_TITLE,
            "listening": tg::measure::LISTENING_TITLE,
            "finding": tg::measure::FINDING_TITLE,
            "not_listening": tg::measure::Wait::NotListening.title(),
            "not_listening_text": tg::measure::Wait::NotListening.text(),
            "glitch": tg::breaks::GLITCH_TEXT,
        },
        "positions_test": crate::positions::choices(),
        // Core's four ways of naming the positions (#1994), as a choice
        // lists them: each one's flag, its name and what it shows.
        "position_names": tg::position_names::PositionNames::ALL.iter().map(|n| json!({
            "flag": n.flag(),
            "title": n.title(),
            "example": n.example(),
        })).collect::<Vec<_>>(),
        "scope": crate::session::scope_choices(),
    })
}

fn row(c: &Calibre) -> Value {
    json!({
        "name": c.calibre,
        "maker": c.maker,
        "bph": c.bph,
        "lift_deg": c.lift_angle_deg,
        "common": c.common,
        "tag": c.escapement.as_ref().map(|e| e.tag()),
    })
}

/// The calibres that answer `query`, best first, by core's own search. An
/// empty query gives the short list the picker opens with: the common,
/// modern calibres. `total` is how many answered in all.
pub fn calibre_search(query: &str, limit: usize) -> Value {
    let query = query.trim();
    let hits: Vec<&'static Calibre> = if query.is_empty() {
        calibres::common().collect()
    } else {
        calibres::search(query)
    };
    json!({
        "query": query,
        "total": hits.len(),
        "table": calibres::all().len(),
        "rows": hits.iter().take(limit.max(1)).map(|c| row(c)).collect::<Vec<_>>(),
    })
}

/// What picking `name` gives a reading, as core resolves it: its beat rate
/// (or why that is set aside), its lift angle (or why the default stands),
/// its escapement and its specs line.
pub fn calibre_detail(name: &str) -> Value {
    let r = resolve(None, None, name, &[]);
    let Some(c) = r.calibre.as_ref() else {
        return Value::Null;
    };
    let table = calibres::find(&c.name);
    json!({
        "name": c.name,
        "maker": table.map(|t| t.maker.clone()),
        "bph": tg::set_rate::calibre_rate(c),
        "bph_set_aside": r.rate_set_aside,
        "lift_deg": c.lift_angle_deg,
        "lift_default_why": r.lift_default_why,
        "lift_used_deg": r.lift_deg(),
        "escapement": table.and_then(|t| t.escapement.as_ref()).map(|e| json!({
            "tag": e.tag(),
            "sentence": e.sentence(),
        })),
        "specs": table.and_then(tg::calibre_specs::specs_line),
        "seconds": table.and_then(|t| t.seconds.clone()),
        "confidence": table.map(|t| t.confidence.clone()),
    })
}

/// A length of time as core writes one: "45 s", "1 min", "2 h", "1:15:30".
pub fn duration_text(seconds: f64) -> String {
    tg::figure_text::duration_text(seconds)
}

/// A take's length as core writes one: "0:42", "12:31", "1:02:03".
pub fn length_text(seconds: f64) -> String {
    tg::take_length::length_text(seconds)
}

/// Whether `text` is a beat rate core takes, and why not when it isn't.
pub fn check_bph(text: &str) -> Value {
    match tg::input_domain::bph_text(text.trim()) {
        Ok(bph) => json!({ "ok": true, "bph": bph }),
        // Refused in the app's words, short enough to show whole, as the
        // desktop app refuses it; the command line keeps its own (#2224).
        Err(_) => json!({ "ok": false, "why": tg::input_domain::bph_refused_text() }),
    }
}

/// Whether `deg` is a lift angle core takes, and why not when it isn't.
pub fn check_lift(deg: f64) -> Value {
    match tg::input_domain::lift_deg(deg) {
        Ok(lift) => json!({ "ok": true, "lift_deg": lift }),
        Err(why) => json!({ "ok": false, "why": why }),
    }
}

/// Whether `ppm` is an input clock error core takes, with its words.
pub fn check_clock_ppm(ppm: f64) -> Value {
    match tg::input_domain::card_ppm(ppm) {
        Ok(ppm) => json!({
            "ok": true,
            "ppm": ppm,
            "words": tg::clock::ppm_words(ppm, None),
            "rate_s_per_day": tg::clock::rate_error_s_per_day(ppm),
        }),
        Err(why) => json!({ "ok": false, "why": why }),
    }
}

/// A kept take as its `session.json` records it: what opening it again
/// needs, and the document the Takes pane lists it by.
pub struct Kept {
    pub name: String,
    pub watch: String,
    pub calibre: String,
    /// The beat rate set by hand; none where it was heard.
    pub bph: Option<u32>,
    pub lift_deg: Option<f64>,
    /// The position the take started in, as core names it.
    pub first_position: String,
    /// Each change of position after that: its second, and the position.
    pub moves: Vec<(f64, String)>,
    /// Where the sound stopped while it was heard, as core reads a take's
    /// list of breaks (`breaks::from_session`): the frame of its sound each
    /// is at, and the seconds lost there.
    pub breaks: Vec<(u64, f64)>,
    /// The tones the take was read without as it was heard, Hz, where it
    /// notes them ([`crate::tones::NOTE`]): none where it notes none.
    pub notch_hz: Option<Vec<f64>>,
    /// The input clock's correction it was read with, as it last noted one
    /// ([`crate::session::CLOCK_NOTE`]); none where it noted none.
    pub clock_ppm: Option<f64>,
    /// Its Settle as it noted it ([`crate::session::SETTLE_NOTE`]): the
    /// second of sound each was noted at, and the seconds, oldest first.
    pub settles: Vec<(f64, f64)>,
    /// Each microphone it noted it was heard from
    /// ([`crate::session::INPUT_NOTE`]), at its second of sound, oldest
    /// first: the first as it began (and its name, where Android gave it
    /// only after), then any it was moved to.
    pub inputs: Vec<(f64, String)>,
    /// The take's sound, every hour of it, in the order it was recorded.
    pub sound: Vec<std::path::PathBuf>,
    pub doc: Value,
}

/// Read the take in `dir`: core's `session.json`, the positions its notes
/// mark (core's `recorder::MOVED_TO`), and its files. None when the
/// folder holds no take.
pub fn read_take(dir: &std::path::Path) -> Option<Kept> {
    use tg::session::Position;
    let text = std::fs::read_to_string(dir.join(tg::take::RECORD)).ok()?;
    let s: Value = serde_json::from_str(&text).ok()?;
    let name = dir.file_name()?.to_string_lossy().into_owned();
    let word = |key: &str| s[key].as_str().unwrap_or_default().to_string();
    let first = Some(word("first_position"))
        .filter(|p| !p.is_empty())
        .unwrap_or_else(|| word("position"));
    let noted: Vec<(f64, Position)> = s["notes"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|n| {
            let code = n["text"].as_str()?.strip_prefix(tg::recorder::MOVED_TO)?;
            Some((n["audio_s"].as_f64()?, Position::parse(code)?))
        })
        .collect();
    // The take's stretches as core reads a take's notes, the desktop app's
    // reading of one (`recorder::saved_ranges`): a move at or before the
    // second of the one before replaces it, so one made before any sound
    // is the position the take starts in, and a move to where the watch
    // already is, is none (DECISIONS 57). Read with no settling: only where
    // each stretch starts is wanted here.
    let (first, moves): (String, Vec<(f64, Position)>) = match Position::parse(&first) {
        Some(p) => {
            let moved = noted.iter().map(|&(s, q)| (s, s, q));
            let mut ranges = tg::recorder::saved_ranges(p, moved, 0.0, f64::INFINITY, |at, _| at)
                .into_iter()
                .map(|(start, _, p)| (start.unwrap_or(0.0), p));
            let (_, starts_in) = ranges.next().expect("a take has a first stretch");
            (starts_in.common().to_string(), ranges.collect())
        }
        None => (first, noted),
    };
    // Its breaks as core reads a take's list, each at a frame of its sound.
    let rate = s["sample_rate"].as_u64().and_then(|r| u32::try_from(r).ok()).unwrap_or(0);
    let breaks: Vec<(u64, f64)> = match rate {
        0 => Vec::new(),
        rate => tg::breaks::from_session(&s, rate)
            .0
            .iter()
            .map(|b| ((b.audio_s * f64::from(rate)).round() as u64, b.gap_s))
            .collect(),
    };
    // The take's own note of its notches: the last, were there two.
    let notes = || s["notes"].as_array().into_iter().flatten();
    let notch_hz = notes().filter_map(|n| crate::tones::noted(n["text"].as_str()?)).last();
    // Its clock correction as it last noted it, and each Settle it noted
    // (DECISIONS 65).
    let clock_ppm = notes()
        .filter_map(|n| crate::session::clock_noted(n["text"].as_str()?))
        .last()
        .flatten();
    let settles: Vec<(f64, f64)> = notes()
        .filter_map(|n| Some((n["audio_s"].as_f64()?, crate::session::settle_noted(n["text"].as_str()?)?)))
        .collect();
    // The input it was heard from first, as it noted it; core's record
    // names the one asked for (DECISIONS 68). A move to another is noted
    // at the break it made; where Android named the first only after the
    // take began, its name was noted after the one assumed: so the last
    // noted at no break (DECISIONS 182).
    let inputs: Vec<(f64, String)> = notes()
        .filter_map(|n| {
            let name = n["text"].as_str()?.strip_prefix(crate::session::INPUT_NOTE)?;
            Some((n["audio_s"].as_f64()?, name.to_string()))
        })
        .filter(|(_, name)| !name.trim().is_empty())
        .collect();
    let at_a_break = |s: f64| {
        breaks.iter().any(|&(frame, _)| (tg::take_length::length_s(frame, rate) - s).abs() <= 1e-9)
    };
    let heard_from = inputs
        .iter()
        .filter(|i| !at_a_break(i.0))
        .last()
        .map_or_else(|| word("device"), |i| i.1.clone());
    // The positions in the order the watch was in them, each once.
    let mut positions: Vec<Position> = Vec::new();
    for p in Position::parse(&first).into_iter().chain(moves.iter().map(|m| m.1)) {
        if !positions.contains(&p) {
            positions.push(p);
        }
    }
    let mut files: Vec<(String, u64, std::path::PathBuf)> = std::fs::read_dir(dir)
        .ok()?
        .flatten()
        .filter_map(|e| {
            let meta = e.metadata().ok()?;
            meta.is_file()
                .then(|| (e.file_name().to_string_lossy().into_owned(), meta.len(), e.path()))
        })
        .collect();
    files.sort();
    // The sound in core's order, as the desktop app's Open and core's
    // recorder read a take's folder: the hours the take lists as its
    // segments, in that order, an hour kept as FLAC read as its FLAC, then
    // any it doesn't list. None where the folder holds no sound.
    let segments: Vec<String> = s["segments"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|f| f.as_str().map(str::to_string))
        .collect();
    let sound = tg::recording_order::recordings_in(dir, &segments).unwrap_or_default();
    let duration_s = s["duration_s"].as_f64().unwrap_or(0.0);
    // The readings kept at the take's end, in core's words for a reading.
    let result = &s["result"];
    let figures = result.is_object().then(|| {
        let values = tg::reading_text::values(
            result,
            result["rate_s_per_day"].as_f64(),
            result["beat_error_ms"].as_f64(),
        );
        tg::reading_text::figures(result, values).map(|t| tg::figure_text::true_minus(&t))
    });
    let doc = json!({
        "dir": dir.to_string_lossy(),
        "name": name,
        // When it began, as its folder's name records it.
        "date": tg::text_report::take_date(&name),
        // Words as words, whatever a file from elsewhere holds in their place.
        "started_utc": s["started_utc"].as_str(),
        "watch": word("watch"),
        "calibre": word("calibre"),
        "position": word("position"),
        "positions": positions.iter().map(|p| p.common()).collect::<Vec<_>>(),
        "position_names": positions.iter().map(|p| p.name()).collect::<Vec<_>>(),
        "duration_s": duration_s,
        "length_text": tg::take_length::length_text(duration_s),
        "sample_rate": s["sample_rate"],
        "device": heard_from,
        "software": word("software"),
        "bph": s["bph"],
        "lift_deg": s["lift_deg"],
        "breaks": breaks.len(),
        "figures": figures.flatten(),
        "notch_hz": notch_hz,
        // A Positions Test's results kept beside it, as its list names them.
        "test": crate::positions::Kept::in_take(dir).map(|k| match k.wind_h {
            Some(h) => format!("Positions Test, {h:.1} h after full wind"),
            None => "Positions Test".to_string(),
        }),
        "files": files.iter().map(|f| json!({ "name": f.0, "bytes": f.1 })).collect::<Vec<_>>(),
        "bytes": files.iter().map(|f| f.1).sum::<u64>(),
        "sound": sound.iter().map(|p| p.to_string_lossy()).collect::<Vec<_>>(),
    });
    Some(Kept {
        name,
        watch: word("watch"),
        calibre: word("calibre"),
        bph: s["bph"].as_u64().and_then(|b| u32::try_from(b).ok()),
        lift_deg: s["lift_deg"].as_f64(),
        first_position: first,
        moves: moves.into_iter().map(|(s, p)| (s, p.common().to_string())).collect(),
        breaks,
        notch_hz,
        clock_ppm,
        settles,
        inputs,
        sound,
        doc,
    })
}

/// The full-wind Positions Tests kept in the takes folder `dir` that a
/// test run now, 24 hours after winding, can be set against (those begun
/// 12 to 36 hours ago), newest first, each as the list to pick from
/// names it.
pub fn full_winds(dir: &str) -> Value {
    let now = crate::positions::unix_now();
    let found: Vec<Value> = crate::positions::full_winds_in(std::path::Path::new(dir), now)
        .into_iter()
        .map(|(take, kept)| {
            json!({
                "dir": take.to_string_lossy(),
                "text": kept.choice_text(),
                "line": kept.line(),
                "began_utc": kept.began_utc,
                "hours_ago": tg::full_wind::hours_since(kept.began_unix, now),
                "positions": kept.positions.len(),
            })
        })
        .collect();
    json!({
        "tests": found,
        "none": format!(
            "No full-wind test kept from {:.0} to {:.0} hours ago.",
            crate::positions::FULL_WIND_HOURS.start(),
            crate::positions::FULL_WIND_HOURS.end()
        ),
    })
}

/// Whether [`keep_as_flac`] is to stop before its next hour: while the app
/// listens or opens a take, the analysis has the processor.
static KEEPING_STOPPED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

/// Tell [`keep_as_flac`] to stop before its next hour, or that it may go on.
pub fn stop_keeping_as_flac(stop: bool) {
    KEEPING_STOPPED.store(stop, std::sync::atomic::Ordering::Relaxed);
}

/// The kept takes in the folder `dir` that still hold an hour as a WAV
/// (core's `recorder::holding_wav`, which leaves out a take being recorded),
/// oldest first: Stop closes a take's last hour as a WAV, to be kept as FLAC
/// afterwards.
pub fn holding_wav(dir: &std::path::Path) -> Value {
    let mut takes: Vec<std::path::PathBuf> = std::fs::read_dir(dir)
        .map(|entries| entries.flatten().map(|e| e.path()).filter(|p| p.is_dir()).collect())
        .unwrap_or_default();
    takes.sort();
    let held: Vec<String> = takes
        .iter()
        .flat_map(|t| tg::recorder::holding_wav(t))
        .map(|p| p.to_string_lossy().into_owned())
        .collect();
    json!(held)
}

/// Keep each hour of the take `dir` still a WAV as FLAC, one at a time,
/// each checked sample for sample before its WAV goes, and named in its
/// `session.json` (core's `recorder::keep_saved_as_flac_unless`): off
/// Stop's path, which once waited minutes on a tablet for the last hour.
/// It stops before an hour when told to ([`stop_keeping_as_flac`]); the
/// hours left stay WAVs for another time.
pub fn keep_as_flac(dir: &std::path::Path) -> Value {
    let stopped = || KEEPING_STOPPED.load(std::sync::atomic::Ordering::Relaxed);
    match tg::recorder::keep_saved_as_flac_unless(dir, &stopped) {
        Ok(hours) => json!({ "hours": hours, "error": null }),
        Err(e) => json!({ "hours": 0, "error": e }),
    }
}

/// A take's folder left where takes are written as they are heard, by an
/// app closed or killed before its Stop, or a tablet that ran flat:
/// whether it is still being recorded into (its lock held), and how many
/// seconds of sound it holds, read from the sound (core's
/// `recorder::sound_on_disk_s`). With `mend`, for one that is to be kept,
/// its `session.json` is brought up to that sound as the desktop app brings
/// up a folder its program left (core's `recorder::mend_stopped`), its lock
/// file goes, and its clock log goes as Stop takes it out
/// ([`crate::sources::Shared::stop`]). A folder still recorded into is
/// left as it is. How many sound files it holds (core's `take::is_sound`)
/// is said too: a take whose length can't be read still has its sound.
pub fn left_behind(dir: &std::path::Path, mend: bool) -> Value {
    let sound_files = std::fs::read_dir(dir)
        .map(|entries| entries.flatten().filter(|e| e.path().is_file() && tg::take::is_sound(&e.path())).count())
        .unwrap_or(0);
    if tg::recorder::in_use(dir) {
        return json!({ "in_use": true, "length_s": null, "sound_files": sound_files });
    }
    let length_s = if mend {
        tg::recorder::remove_stale_lock(dir);
        let length_s = tg::recorder::mend_stopped(dir).unwrap_or_else(|_| tg::recorder::sound_on_disk_s(dir));
        // Its clock log goes whatever its length: one whose length can't be
        // read is kept with its sound all the same (DECISIONS 181).
        let _ = std::fs::remove_file(dir.join(tg::take::CLOCK_LOG));
        length_s
    } else {
        tg::recorder::sound_on_disk_s(dir)
    };
    json!({ "in_use": false, "length_s": length_s, "sound_files": sound_files })
}

/// The takes kept in `dir`, newest first: each folder with a
/// `session.json`, as core's recorder leaves one.
pub fn takes(dir: &str) -> Value {
    let mut found: Vec<Value> = std::fs::read_dir(dir)
        .into_iter()
        .flatten()
        .flatten()
        .filter(|e| e.path().is_dir())
        .filter_map(|e| read_take(&e.path()).map(|k| k.doc))
        .collect();
    let key = |t: &Value| {
        (
            t["started_utc"].as_str().unwrap_or_default().to_string(),
            t["name"].as_str().unwrap_or_default().to_string(),
        )
    };
    found.sort_by(|a, b| key(b).cmp(&key(a)));
    json!({ "dir": dir, "takes": found })
}

/// Whether the folder `dir` holds a take as core's recorder keeps one, for
/// Import Takes (DECISIONS 120): a `session.json` that reads as a take's,
/// with its sample rate and the hours of its sound, and each of those hours
/// there, an hour kept as FLAC read as its FLAC (core's `audio::kept_path`),
/// and one core can read (`audio::info`). Why not, in a sentence, where it
/// does not.
pub fn check_take(dir: &std::path::Path) -> Value {
    let record = tg::take::RECORD;
    let refused = |why: String| json!({ "ok": false, "why": why });
    let Ok(text) = std::fs::read_to_string(dir.join(record)) else {
        return refused(format!("It holds no {record} that can be read."));
    };
    let Ok(s) = serde_json::from_str::<Value>(&text) else {
        return refused(format!("Its {record} can't be read: it is not as core writes one."));
    };
    if !s["sample_rate"].as_u64().is_some_and(|r| r > 0) {
        return refused(format!("Its {record} gives no sample rate, as a take's does."));
    }
    let Some(hours) = s["segments"].as_array() else {
        return refused(format!("Its {record} lists no sound, as a take's does."));
    };
    for hour in hours {
        let Some(name) = hour.as_str().filter(|n| !n.is_empty() && !n.contains(['/', '\\'])) else {
            return refused(format!("Its {record} lists its sound in a form core does not write."));
        };
        let listed = dir.join(name);
        if !listed.is_file() && tg::audio::kept_path(&listed).is_none() {
            return refused(format!("Its sound {name} is missing."));
        }
        if let Err(e) = tg::audio::info(&listed) {
            let e = e.to_string();
            return refused(format!("Its sound {name} can't be read: {}.", e.trim_end_matches('.')));
        }
    }
    json!({ "ok": true, "why": null })
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A beat rate typed is read by core's rule, any whole number from
    /// 12,000 to 72,000 (#2224), and refused in the app's own words.
    #[test]
    fn a_typed_beat_rate_is_read_or_refused_in_the_apps_words() {
        assert_eq!(check_bph(" 17570 ")["bph"], 17_570);
        for refused in ["11999", "72001", "21600.5", "fast", ""] {
            let doc = check_bph(refused);
            assert_eq!(doc["ok"], false, "{refused}");
            assert_eq!(doc["why"], "Beat rate: a whole number, 12000 to 72000 bph", "{refused}");
        }
    }
}
