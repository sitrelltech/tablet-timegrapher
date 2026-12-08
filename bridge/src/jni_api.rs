// SPDX-License-Identifier: GPL-3.0-or-later

//! The functions Kotlin calls: `com.sitrelltech.tablettimegrapher.core.Native`.
//!
//! Documents cross as JSON text, sound as arrays, and a session as an
//! opaque handle. A failure here never unwinds into the Java runtime: it
//! becomes an `IllegalStateException` with the reason as its message.

use std::path::Path;
use std::sync::Arc;

use jni::objects::{JClass, JFloatArray, JShortArray, JString};
use jni::sys::{jdouble, jdoubleArray, jfloatArray, jint, jlong, jstring};
use jni::JNIEnv;
use serde_json::Value;
use timegrapher_core::position_names::PositionNames;

use crate::catalog;
use crate::session::{Config, Rows, Session};
use crate::sources::{lock, Demo, Shared};

type Handle = Arc<Shared>;

/// Most times a report's table is built off the lock, where the take keeps
/// changing while it is built: past that the last one built is reported.
const REPORT_BUILDS: u32 = 3;

/// The text of `s`. Text that cannot be read ends the call with the
/// reason: read as empty, it went on with nothing given, a path or a name
/// of none (DECISIONS 144).
fn text(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s)
        .map(Into::into)
        .map_err(|e| format!("the text given could not be read: {e}"))
}

fn throw(env: &mut JNIEnv, why: &str) {
    // An exception already pending stands.
    if !env.exception_check().unwrap_or(false) {
        let _ = env.throw_new("java/lang/IllegalStateException", why);
    }
}

fn give(env: &mut JNIEnv, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(j) => j.into_raw(),
        Err(e) => {
            throw(env, &format!("could not return text: {e}"));
            std::ptr::null_mut()
        }
    }
}

/// Run `f`, turning a panic or an error into a Java exception.
fn guard<T>(env: &mut JNIEnv, fallback: T, f: impl FnOnce(&mut JNIEnv) -> Result<T, String>) -> T {
    let run = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| f(env)));
    match run {
        Ok(Ok(v)) => v,
        Ok(Err(why)) => {
            throw(env, &why);
            fallback
        }
        Err(panic) => {
            let why = panic
                .downcast_ref::<String>()
                .cloned()
                .or_else(|| panic.downcast_ref::<&str>().map(|s| (*s).to_string()))
                .unwrap_or_else(|| "the bridge stopped unexpectedly".to_string());
            throw(env, &why);
            fallback
        }
    }
}

fn doc(env: &mut JNIEnv, f: impl FnOnce(&mut JNIEnv) -> Result<Value, String>) -> jstring {
    let v = guard(env, None, |env| f(env).map(Some));
    match v {
        Some(v) => give(env, &v.to_string()),
        None => std::ptr::null_mut(),
    }
}

fn config(env: &mut JNIEnv, json: &JString) -> Result<Config, String> {
    let json = text(env, json)?;
    serde_json::from_str(&json).map_err(|e| format!("the session's settings could not be read: {e}"))
}

fn open(shared: Result<Handle, String>) -> Result<jlong, String> {
    shared.map(|s| Box::into_raw(Box::new(s)) as jlong)
}

/// The session behind `handle`.
///
/// # Safety
/// `handle` must have come from one of the `open*` functions and not yet
/// been passed to `close`.
unsafe fn session(handle: jlong) -> Result<Handle, String> {
    if handle == 0 {
        return Err("no session is open".into());
    }
    Ok((*(handle as *const Handle)).clone())
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_coreInfo<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
) -> jstring {
    doc(&mut env, |_| Ok(catalog::core_info()))
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_calibreSearch<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    query: JString<'l>,
    limit: jint,
) -> jstring {
    doc(&mut env, |env| {
        let query = text(env, &query)?;
        Ok(catalog::calibre_search(&query, limit.max(1) as usize))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_calibreDetail<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    name: JString<'l>,
) -> jstring {
    doc(&mut env, |env| {
        let name = text(env, &name)?;
        Ok(catalog::calibre_detail(&name))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_durationText<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    seconds: jdouble,
) -> jstring {
    let text = guard(&mut env, String::new(), |_| Ok(catalog::duration_text(seconds)));
    give(&mut env, &text)
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_lengthText<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    seconds: jdouble,
) -> jstring {
    let text = guard(&mut env, String::new(), |_| Ok(catalog::length_text(seconds)));
    give(&mut env, &text)
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_checkBph<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    typed: JString<'l>,
) -> jstring {
    doc(&mut env, |env| {
        let typed = text(env, &typed)?;
        Ok(catalog::check_bph(&typed))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_checkLift<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    deg: jdouble,
) -> jstring {
    doc(&mut env, |_| Ok(catalog::check_lift(deg)))
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_checkClockPpm<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    ppm: jdouble,
) -> jstring {
    doc(&mut env, |_| Ok(catalog::check_clock_ppm(ppm)))
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_openMicrophone<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    settings: JString<'l>,
) -> jlong {
    guard(&mut env, 0, |env| {
        let cfg = config(env, &settings)?;
        open(Shared::microphone(&cfg))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_openFile<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    settings: JString<'l>,
    path: JString<'l>,
    speed: jdouble,
) -> jlong {
    guard(&mut env, 0, |env| {
        let cfg = config(env, &settings)?;
        let path = text(env, &path)?;
        open(Shared::file(&cfg, Path::new(&path), speed))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_openDemo<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    settings: JString<'l>,
    demo: JString<'l>,
) -> jlong {
    guard(&mut env, 0, |env| {
        let cfg = config(env, &settings)?;
        let demo = text(env, &demo)?;
        let demo: Demo = serde_json::from_str(&demo)
            .map_err(|e| format!("the demo watch's settings could not be read: {e}"))?;
        open(Shared::demo(&cfg, &demo))
    })
}

/// About `seconds` of the demo watch's sound, a whole number of Tick and
/// Tock pairs long: core's synthetic watch, for a test to feed back in as
/// a microphone's blocks.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_demoSound<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    demo: JString<'l>,
    sample_rate: jint,
    seconds: jdouble,
) -> jfloatArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let demo = text(env, &demo)?;
        let demo: Demo = serde_json::from_str(&demo)
            .map_err(|e| format!("the demo watch's settings could not be read: {e}"))?;
        let sound = crate::sources::demo_loop(&demo, sample_rate.max(1) as u32, seconds);
        let out = env
            .new_float_array(sound.len() as i32)
            .map_err(|e| e.to_string())?;
        env.set_float_array_region(&out, 0, &sound)
            .map_err(|e| e.to_string())?;
        Ok(out.into_raw())
    })
}

/// What the session listens to: its kind, name and sample rate.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_source<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    doc(&mut env, |_| {
        let s = unsafe { session(handle) }?;
        Ok(serde_json::json!({
            "kind": s.kind,
            "label": s.label,
            "sample_rate": s.sample_rate,
        }))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_pushFloat<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    samples: JFloatArray<'l>,
    count: jint,
) {
    guard(&mut env, (), |env| {
        let s = unsafe { session(handle) }?;
        let len = env.get_array_length(&samples).map_err(|e| e.to_string())?;
        let n = count.clamp(0, len) as usize;
        let mut buf = vec![0f32; n];
        env.get_float_array_region(&samples, 0, &mut buf)
            .map_err(|e| e.to_string())?;
        s.push(buf);
        Ok(())
    })
}

/// 16-bit sound, for an input that gives no floating point.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_pushShort<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    samples: JShortArray<'l>,
    count: jint,
) {
    guard(&mut env, (), |env| {
        let s = unsafe { session(handle) }?;
        let len = env.get_array_length(&samples).map_err(|e| e.to_string())?;
        let n = count.clamp(0, len) as usize;
        let mut buf = vec![0i16; n];
        env.get_short_array_region(&samples, 0, &mut buf)
            .map_err(|e| e.to_string())?;
        s.push(buf.iter().map(|&v| f32::from(v) / 32768.0).collect());
        Ok(())
    })
}

/// Passes run, seconds taken in, peak dBFS, RMS dBFS and clipped fraction.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_meter<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jdoubleArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let s = unsafe { session(handle) }?;
        let m = s.meter();
        let out = env.new_double_array(m.len() as i32).map_err(|e| e.to_string())?;
        env.set_double_array_region(&out, 0, &m)
            .map_err(|e| e.to_string())?;
        Ok(out.into_raw())
    })
}

/// Everything the screen draws: the parts `wants` names, and the trend left
/// out where `held_trend`, the revision of the one the app holds, is still
/// the take's (DECISIONS 177); zero holds none.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_snapshot<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    strip_s: jdouble,
    rows_at_unlock: jni::sys::jboolean,
    wants: jni::sys::jint,
    held_trend: jlong,
) -> jstring {
    doc(&mut env, |_| {
        let s = unsafe { session(handle) }?;
        if let Some(why) = s.failed() {
            return Err(why);
        }
        let rows = if rows_at_unlock != 0 {
            Rows::AtTheUnlock
        } else {
            Rows::AtTheBeat
        };
        let wants = crate::session::Wants {
            trend_held: u64::try_from(held_trend).unwrap_or(0),
            ..crate::session::Wants::from_bits(wants as u32)
        };
        let mut snap = lock(&s.session).snapshot_for(strip_s, rows, wants);
        if let Some(o) = snap.as_object_mut() {
            o.insert(
                "source".into(),
                serde_json::json!({ "kind": s.kind, "label": s.label }),
            );
        }
        Ok(snap)
    })
}

/// The Tick Tock Profile: each side's typical sound and its marks.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_profiles<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    decibels: jni::sys::jboolean,
) -> jstring {
    doc(&mut env, |_| {
        let s = unsafe { session(handle) }?;
        let p = lock(&s.session).profiles(decibels != 0);
        Ok(p)
    })
}

/// The Scope: the latest beats' sound, a window round each.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_scope<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    span: JString<'l>,
    ring: jint,
) -> jstring {
    doc(&mut env, |env| {
        let s = unsafe { session(handle) }?;
        let span = text(env, &span)?;
        let v = lock(&s.session).scope(&span, ring.max(1) as usize);
        Ok(v)
    })
}

/// The reading over `measure_s` before `end_s`: one position of a test.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_readingOver<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    end_s: jdouble,
    measure_s: jdouble,
) -> jstring {
    doc(&mut env, |_| {
        let s = unsafe { session(handle) }?;
        let r = lock(&s.session).reading_over(end_s, measure_s);
        Ok(r)
    })
}

/// Set the beat rate (0 for Auto), the lift angle (not a number for the
/// calibre's or the default) and the calibre (empty for none) together.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_retune<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    bph: jint,
    lift_deg: jdouble,
    calibre: JString<'l>,
) {
    guard(&mut env, (), |env| {
        let s = unsafe { session(handle) }?;
        let calibre = text(env, &calibre)?;
        let bph = (bph > 0).then_some(bph as u32);
        let lift = lift_deg.is_finite().then_some(lift_deg);
        s.change(|session| session.retune(bph, lift, &calibre));
        Ok(())
    })
}

/// A new calibre for the take, read at its own beat rate and lift.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setCalibre<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    calibre: JString<'l>,
) {
    guard(&mut env, (), |env| {
        let s = unsafe { session(handle) }?;
        let calibre = text(env, &calibre)?;
        s.change(|session| session.set_calibre(&calibre));
        Ok(())
    })
}

/// A beat rate set for the take (0 for its calibre's or Auto); its
/// calibre and lift stay its own.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setBph<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    bph: jint,
) {
    guard(&mut env, (), |_| {
        let s = unsafe { session(handle) }?;
        let bph = (bph > 0).then_some(bph as u32);
        s.change(|session| session.set_bph(bph));
        Ok(())
    })
}

/// A lift angle set for the take (NaN for its calibre's or the default);
/// its calibre and beat rate stay its own.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setLift<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    lift_deg: jdouble,
) {
    guard(&mut env, (), |_| {
        let s = unsafe { session(handle) }?;
        let lift = lift_deg.is_finite().then_some(lift_deg);
        s.change(|session| session.set_lift(lift));
        Ok(())
    })
}

/// How positions are named for the take on the bench (#1994): one of
/// core's flags, "crown", "hour-up", "hour-down" or "pendant"; anything
/// else is Crown.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setPositionNames<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    flag: JString<'l>,
) {
    guard(&mut env, (), |env| {
        let s = unsafe { session(handle) }?;
        let names = PositionNames::parse(&text(env, &flag)?).unwrap_or_default();
        s.change(|session| session.set_position_names(names));
        Ok(())
    })
}

/// Stop With No Beat for the take (#1934): after `minutes` with no beat
/// heard, kept within core's least and most; 0 or less is off.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setNoBeatStop<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    minutes: jint,
) {
    guard(&mut env, (), |_| {
        let s = unsafe { session(handle) }?;
        let min = (minutes > 0).then_some(minutes as u32);
        s.change(|session| session.set_no_beat_stop(min));
        Ok(())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setAverage<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    seconds: jdouble,
) {
    guard(&mut env, (), |_| {
        let s = unsafe { session(handle) }?;
        s.change(|session| session.set_average(seconds));
        Ok(())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setSettle<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    seconds: jdouble,
) {
    guard(&mut env, (), |_| {
        let s = unsafe { session(handle) }?;
        s.change(|session| session.set_settle(seconds));
        Ok(())
    })
}

/// The input clock's known error in ppm; not a number for none.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setClockPpm<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    ppm: jdouble,
) {
    guard(&mut env, (), |_| {
        let s = unsafe { session(handle) }?;
        s.change(|session| session.set_clock_ppm(ppm.is_finite().then_some(ppm)));
        Ok(())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setPosition<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    position: JString<'l>,
) {
    guard(&mut env, (), |env| {
        let s = unsafe { session(handle) }?;
        let position = text(env, &position)?;
        s.change(|session| session.set_position(&position));
        Ok(())
    })
}

/// Name the microphone a take is heard from, once Android has picked it:
/// the key the tones found on it are remembered under, its name, and
/// whether it is one that plugs in.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_setInput<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    key: JString<'l>,
    name: JString<'l>,
    plugs_in: jni::sys::jboolean,
) {
    guard(&mut env, (), |env| {
        let s = unsafe { session(handle) }?;
        let key = text(env, &key)?;
        let name = text(env, &name)?;
        s.set_input(&key, &name, plugs_in != 0);
        Ok(())
    })
}

/// Android moved the take to another microphone, `name`, as it listened:
/// a break, named for it, and the clock correction set aside unless it
/// `keeps_clock` (DECISIONS 69 and 74).
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_reroute<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    name: JString<'l>,
    plugs_in: jni::sys::jboolean,
    keeps_clock: jni::sys::jboolean,
) {
    guard(&mut env, (), |env| {
        let s = unsafe { session(handle) }?;
        let name = text(env, &name)?;
        s.reroute(&name, plugs_in != 0, keeps_clock != 0);
        Ok(())
    })
}

/// The tones remembered in the file at `path`, input by input, for the
/// settings to show.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_tonesKnown<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    path: JString<'l>,
) -> jstring {
    doc(&mut env, |env| {
        let path = text(env, &path)?;
        Ok(crate::tones::known_doc(Path::new(&path), crate::tones::today()))
    })
}

/// The kept takes in a folder that still hold an hour as a WAV.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_holdingWav<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    dir: JString<'l>,
) -> jstring {
    doc(&mut env, |env| {
        let dir = text(env, &dir)?;
        Ok(catalog::holding_wav(Path::new(&dir)))
    })
}

/// Keep a take's WAV hours as FLAC; waits for them ([`catalog::keep_as_flac`]).
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_keepAsFlac<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    dir: JString<'l>,
) -> jstring {
    doc(&mut env, |env| {
        let dir = text(env, &dir)?;
        Ok(catalog::keep_as_flac(Path::new(&dir)))
    })
}

/// Tell keeping takes as FLAC to stop before its next hour, or that it may go on.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_stopKeepingAsFlac<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    stop: jni::sys::jboolean,
) {
    guard(&mut env, (), |_| {
        catalog::stop_keeping_as_flac(stop != 0);
        Ok(())
    })
}

/// A take's folder left unfinished where takes are written as they are
/// heard: whether it is still recorded into, and its sound's length; with
/// `mend`, brought up to its sound to be kept ([`catalog::left_behind`]).
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_leftBehind<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    dir: JString<'l>,
    mend: jni::sys::jboolean,
) -> jstring {
    doc(&mut env, |env| {
        let dir = text(env, &dir)?;
        Ok(catalog::left_behind(Path::new(&dir), mend != 0))
    })
}

/// The takes kept in a folder, newest first.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_takes<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    dir: JString<'l>,
) -> jstring {
    doc(&mut env, |env| {
        let dir = text(env, &dir)?;
        Ok(catalog::takes(&dir))
    })
}

/// Whether the folder `dir` holds a take core can read, and why not where
/// it does not: for Import Takes.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_checkTake<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    dir: JString<'l>,
) -> jstring {
    doc(&mut env, |env| {
        let dir = text(env, &dir)?;
        Ok(catalog::check_take(std::path::Path::new(&dir)))
    })
}

/// The full-wind Positions Tests a test run now can be set against.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_fullWinds<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    dir: JString<'l>,
) -> jstring {
    doc(&mut env, |env| {
        let dir = text(env, &dir)?;
        Ok(catalog::full_winds(&dir))
    })
}

/// Open a kept take again: read whole by core, with the settings and
/// positions its session.json records (DECISIONS 105).
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_openTake<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    settings: JString<'l>,
    dir: JString<'l>,
) -> jlong {
    guard(&mut env, 0, |env| {
        let cfg = config(env, &settings)?;
        let dir = text(env, &dir)?;
        open(Shared::take(&cfg, Path::new(&dir)))
    })
}

/// A button of the Positions Test's step panel: "next", "redo", "pause"
/// or "resume".
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_testAction<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    action: JString<'l>,
) {
    guard(&mut env, (), |env| {
        let s = unsafe { session(handle) }?;
        let action = text(env, &action)?;
        s.change(|session| session.test_action(&action));
        Ok(())
    })
}

/// The Positions Test pane: the test's step panel and table, or the
/// table of the take's own positions.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_positions<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jstring {
    doc(&mut env, |_| {
        let s = unsafe { session(handle) }?;
        // Asked on a reference held past the app's close (DECISIONS 84):
        // nothing is built for a take no longer on the bench.
        if s.let_go_of() {
            return Err("The take was closed.".into());
        }
        // The take's own table is built off the session's lock, so the
        // listening is never held up while it is (DECISIONS 50).
        let job = lock(&s.session).positions_job();
        Ok(match job {
            crate::session::PositionsJob::Ready(doc) => doc,
            crate::session::PositionsJob::Build(job) => {
                let started = std::time::Instant::now();
                let built = job.run();
                lock(&s.session).put_take_table(job, built, started.elapsed())
            }
        })
    })
}

/// The positions table as text, written by core: "text", "tsv" or "csv".
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_positionsReport<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
    format: JString<'l>,
) -> jstring {
    let out = guard(&mut env, None, |env| {
        let s = unsafe { session(handle) }?;
        let format = text(env, &format)?;
        // The table read to now, built off the session's lock first: the
        // report then takes it as built (DECISIONS 50). Where the take
        // changed while it was built (a move, a setting, Stop), it is built
        // again, off the lock, a few times at most; the report never builds
        // it under the lock (DECISIONS 89).
        let mut job = lock(&s.session).report_job();
        let mut builds = 0;
        while let Some(j) = job.take() {
            let started = std::time::Instant::now();
            let built = j.run();
            let mut session = lock(&s.session);
            session.put_take_table(j, built, started.elapsed());
            builds += 1;
            if builds < REPORT_BUILDS {
                job = session.report_job_again();
            }
        }
        let report = lock(&s.session).positions_report(&format);
        Ok(Some(report))
    });
    match out {
        Some(t) => give(&mut env, &t),
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_recentre<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) {
    guard(&mut env, (), |_| {
        let s = unsafe { session(handle) }?;
        s.change(Session::recentre);
        Ok(())
    })
}

/// Stop listening and finish the take. Waits for the take's files.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_stop<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) {
    guard(&mut env, (), |_| {
        let s = unsafe { session(handle) }?;
        s.stop();
        Ok(())
    })
}

/// Another reference to the session behind `handle`, for a call that can
/// take seconds, such as building a take's positions table: the app makes
/// that call on it outside its lock on `handle`, so closing the session
/// need not wait for it (DECISIONS 84). Given back with `release`; the
/// session goes when the last reference does.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_hold<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) -> jlong {
    guard(&mut env, 0, |_| {
        let s = unsafe { session(handle) }?;
        open(Ok(s))
    })
}

/// Give back a reference from `hold`. `held` must not be used again.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_release<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    held: jlong,
) {
    guard(&mut env, (), |_| {
        if held != 0 {
            drop(unsafe { Box::from_raw(held as *mut Handle) });
        }
        Ok(())
    })
}

/// Let the session go. `handle` must not be used again.
#[no_mangle]
pub extern "system" fn Java_com_sitrelltech_tablettimegrapher_core_Native_close<'l>(
    mut env: JNIEnv<'l>,
    _class: JClass<'l>,
    handle: jlong,
) {
    guard(&mut env, (), |_| {
        if handle != 0 {
            let s = unsafe { Box::from_raw(handle as *mut Handle) };
            s.let_go();
            s.stop();
            drop(s);
        }
        Ok(())
    })
}
