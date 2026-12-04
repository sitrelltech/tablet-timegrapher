// SPDX-License-Identifier: GPL-3.0-or-later

//! The Android app's bridge to Peter Hudson's timegrapher-core.
//!
//! Core decides; this crate and the Kotlin above it only draw. Every
//! reading, window, threshold, rate lock, caveat and sentence of fact that
//! reaches the screen is asked of core here. Nothing in this crate works a
//! figure out for itself: it chooses which of core's figures go where, as
//! core's own surfaces do (the CLI's `record --live`, the desktop app's
//! cards), and hands them to Kotlin as JSON.
//!
//! - [`session`]: one listening session, from sound in to a snapshot out.
//! - [`overlay`]: the readings drawn over the Paper Strip on their own
//!   scales, as the desktop app's strip draws them.
//! - [`positions`]: the Positions Test, led and read as the desktop app
//!   leads and reads it, with core's session figures for its table.
//! - [`sources`]: the three inputs (microphone, a replayed file, core's
//!   synthetic watch), all feeding one path.
//! - [`catalog`]: what core knows that never changes while the app runs:
//!   its palette, positions, averaging times, beat rates and calibre table.
//! - [`jni_api`]: the functions Kotlin calls.

pub mod catalog;
pub mod jni_api;
pub mod overlay;
pub mod positions;
pub mod session;
pub mod sources;

/// The version of timegrapher-core built in, from Cargo.lock.
pub const CORE_VERSION: &str = env!("TG_CORE_VERSION");
/// The commit of timegrapher-core built in, from Cargo.lock.
pub const CORE_COMMIT: &str = env!("TG_CORE_COMMIT");
/// Where core comes from.
pub const CORE_REPOSITORY: &str = "https://github.com/peterhudson/timegrapher";
