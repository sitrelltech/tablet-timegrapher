// SPDX-License-Identifier: GPL-3.0-or-later

//! The Android app's bridge to Peter Hudson's timegrapher-core.
//!
//! Core decides; this crate and the Kotlin above it only draw. Every
//! reading, window, rate lock and caveat that reaches the screen is asked
//! of core here. This crate chooses which of core's figures go where, as
//! core's own surfaces do (the CLI's `record --live`, the desktop app's
//! cards), and hands them to Kotlin as JSON.
//!
//! A few things are this crate's own, none of them a reading (the repo's
//! DECISIONS.md says why each is). Which steady tones a microphone carries
//! in ([`tones`]), so core's notches can be given them without anyone
//! typing frequencies: the filtering is core's, and a take read with the
//! tones found reads as the same take with them typed. How many of the
//! breaks core finds, in how long, are said to be a microphone that keeps
//! cutting out ([`session`]). Where the strip's two rows are set apart
//! when they are set by the unlock: a median of four minutes of core's
//! readings, and a vote on which side's unlock is earlier ([`session`]).
//! And the level meter: the input's peak and RMS in dBFS ([`sources`]).
//!
//! - [`session`]: one listening session, from sound in to a snapshot out.
//! - [`overlay`]: the readings drawn over the Paper Strip on their own
//!   scales, as the desktop app's strip draws them.
//! - [`positions`]: the Positions Test, led and read as the desktop app
//!   leads and reads it, with core's session figures for its table.
//! - [`sources`]: the three inputs (microphone, a replayed file, core's
//!   synthetic watch), all feeding one path, and a kept take opened again.
//! - [`whole`]: a kept take read whole, as core reads one, put on the
//!   clock it was heard on.
//! - [`tones`]: the steady tones a microphone carries in, found so that
//!   core's notches can be given them. It picks frequencies; the notches
//!   and every reading are core's.
//! - [`catalog`]: what core knows that never changes while the app runs:
//!   its palette, positions, averaging times, beat rates and calibre table.
//! - [`jni_api`]: the functions Kotlin calls.

pub mod catalog;
pub mod jni_api;
pub mod overlay;
pub mod positions;
pub mod session;
pub mod sources;
pub mod tones;
pub mod whole;

/// The version of timegrapher-core built in, from Cargo.lock.
pub const CORE_VERSION: &str = env!("TG_CORE_VERSION");
/// The commit of timegrapher-core built in, from Cargo.lock.
pub const CORE_COMMIT: &str = env!("TG_CORE_COMMIT");
/// Where core comes from.
pub const CORE_REPOSITORY: &str = "https://github.com/peterhudson/timegrapher";
