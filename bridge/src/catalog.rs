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
        Err(why) => json!({ "ok": false, "why": why }),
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
