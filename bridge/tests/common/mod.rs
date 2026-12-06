// SPDX-License-Identifier: GPL-3.0-or-later

//! What the bridge's tests share.

use std::ops::Deref;
use std::path::{Path, PathBuf};

/// A folder of a test's own in the system's temporary folder, empty to
/// begin with, and taken away when the test is done with it, whether it
/// passed or not. The tests left theirs behind on every run: about 816 MB
/// of them had piled up.
pub struct Scratch(PathBuf);

impl Scratch {
    /// `tgbridge-<name>-<process>`, made afresh.
    pub fn new(name: &str) -> Scratch {
        let dir = std::env::temp_dir().join(format!("tgbridge-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).expect("a scratch folder");
        Scratch(dir)
    }
}

impl Drop for Scratch {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.0);
    }
}

impl Deref for Scratch {
    type Target = Path;

    fn deref(&self) -> &Path {
        &self.0
    }
}

impl AsRef<Path> for Scratch {
    fn as_ref(&self) -> &Path {
        &self.0
    }
}
