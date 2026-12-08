// SPDX-License-Identifier: GPL-3.0-or-later

//! A kept take read whole, as core reads a take (`take::open_files`), for
//! opening it again on the bench (DECISIONS 105).
//!
//! Core's read numbers the beats across each of the take's breaks but keeps
//! the sound's own clock: the time lost at a break is not in it. A take
//! heard on the tablet holds that time on its clock (the session skips it,
//! as core's live analysis does), and an opened take keeps the length it
//! was heard at and its changes at the seconds they were made (DECISIONS
//! 64). So the log is put on the take's clock here: every time in it after
//! a break is moved on by the time lost there. Nothing is read again; the
//! beats keep core's numbers.

use std::path::PathBuf;

use timegrapher_core as tg;

/// The take's clock: the time lost at each of its breaks, in the order of
/// its sound.
pub struct TakeClock {
    /// The breaks that lost time, oldest first, as core keeps a take's
    /// (`breaks::Break`): each its second of sound and the seconds lost
    /// there.
    breaks: Vec<tg::breaks::Break>,
    /// The seconds lost before each break, and after the last.
    lost: Vec<f64>,
}

impl TakeClock {
    /// The clock of a take whose sound stopped at `breaks`: each its second
    /// of sound and the seconds lost there, as the take lists them.
    pub fn new(breaks: &[(f64, f64)]) -> TakeClock {
        let mut breaks: Vec<tg::breaks::Break> = breaks
            .iter()
            .copied()
            .filter(|&(at, gap)| at.is_finite() && gap.is_finite() && gap > 0.0)
            .map(|(audio_s, gap_s)| tg::breaks::Break { audio_s, gap_s })
            .collect();
        breaks.sort_by(|a, b| a.audio_s.total_cmp(&b.audio_s));
        let mut lost = Vec::with_capacity(breaks.len() + 1);
        lost.push(0.0);
        for b in &breaks {
            lost.push(lost[lost.len() - 1] + b.gap_s);
        }
        TakeClock { breaks, lost }
    }

    /// Second `s` of sound on the take's clock: moved on by the time lost
    /// at every break before it. A change noted at a break's own second
    /// was made while the sound was stopped, so before that break's gap,
    /// as the take was heard: this app's own rule, where core's true time
    /// (`from`) counts that break.
    pub fn at(&self, s: f64) -> f64 {
        s + self.lost[self.breaks.partition_point(|b| b.audio_s < s)]
    }

    /// Second `s` of sound on the take's clock, a break at it counted:
    /// where the stretch that starts at `s` is. Core's true time for a
    /// second of a take's sound (`breaks::wall`).
    fn from(&self, s: f64) -> f64 {
        tg::breaks::wall(&self.breaks, s)
    }

    /// Each break's stretch with no sound in it, on the take's clock.
    pub fn stretches(&self) -> Vec<(f64, f64)> {
        self.breaks
            .iter()
            .zip(&self.lost)
            .map(|(b, &before)| (b.audio_s + before, b.audio_s + before + b.gap_s))
            .collect()
    }

    /// The seconds lost in all.
    pub fn lost_s(&self) -> f64 {
        self.lost[self.lost.len() - 1]
    }

    /// Put core's `log` of the take, on its sound's clock, on the take's:
    /// each beat, amplitude window, kept beat sound, clipped beat and jump
    /// after a break moved on by the time lost there, and the take as long
    /// as it was heard. A window keeps its length.
    pub fn put_on(&self, log: &mut tg::stream::BeatLog) {
        if self.breaks.is_empty() {
            return;
        }
        for b in &mut log.beats {
            b.time = self.at(b.time);
        }
        for w in &mut log.amplitude_windows {
            let moved = self.from(w.start_s) - w.start_s;
            w.start_s += moved;
            w.end_s += moved;
        }
        for s in &mut log.snippets {
            s.0 = self.at(s.0);
        }
        for t in log
            .clipped_beats
            .iter_mut()
            .chain(log.jumps.iter_mut())
            .chain(log.sided.iter_mut())
            .chain(log.by_count.iter_mut())
        {
            *t = self.at(*t);
        }
        log.duration_s += self.lost_s();
    }
}

/// The last `seconds` of a take's sound, the last of its `files` read to
/// its end: what the Scope draws of an opened take, whose engine, made from
/// the beats read, keeps no sound of its own. None where it can't be read,
/// or where `closed` says the take was let go meanwhile.
pub fn tail_of(files: &[PathBuf], seconds: f64, closed: impl Fn() -> bool) -> Option<Vec<f32>> {
    let last = files.last()?;
    let info = tg::audio::info(&tg::audio::kept_path(last).unwrap_or_else(|| last.clone())).ok()?;
    let keep = (seconds.max(0.0) * f64::from(info.sample_rate)) as usize;
    let mut tail: Vec<f32> = Vec::with_capacity(2 * keep + (1 << 16));
    let mut let_go = false;
    tg::audio::stream_while(last, 1 << 16, |block| {
        if closed() {
            let_go = true;
            return false;
        }
        tail.extend_from_slice(block);
        if tail.len() > 2 * keep {
            tail.drain(..tail.len() - keep);
        }
        true
    })
    .ok()?;
    if let_go {
        return None;
    }
    if tail.len() > keep {
        tail.drain(..tail.len() - keep);
    }
    Some(tail)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Two breaks, 3 s lost at 20 s of sound and 2 s at 35 s: the take's
    /// clock holds them, a change at a break's second is made before its
    /// gap, and a stretch starting there after it.
    #[test]
    fn the_takes_clock_holds_the_time_lost_at_its_breaks() {
        let clock = TakeClock::new(&[(35.0, 2.0), (20.0, 3.0), (10.0, 0.0)]);
        assert_eq!(clock.at(5.0), 5.0);
        assert_eq!(clock.at(20.0), 20.0, "made before the break at its own second");
        assert_eq!(clock.from(20.0), 23.0, "a stretch from the break starts after its gap");
        assert_eq!(clock.at(30.0), 33.0);
        assert_eq!(clock.at(40.0), 45.0);
        assert_eq!(clock.stretches(), vec![(20.0, 23.0), (38.0, 40.0)]);
        assert_eq!(clock.lost_s(), 5.0);
    }
}
