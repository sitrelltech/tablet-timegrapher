// SPDX-License-Identifier: GPL-3.0-or-later

//! Reads the pinned timegrapher-core's version and commit out of Cargo.lock,
//! so the app's About screen and each take's `software` line name the core
//! that was actually built in, with nothing typed twice.

use std::{env, fs, path::Path};

fn main() {
    let dir = env::var("CARGO_MANIFEST_DIR").expect("cargo sets CARGO_MANIFEST_DIR");
    let lock = fs::read_to_string(Path::new(&dir).join("Cargo.lock")).unwrap_or_default();
    let mut version = String::from("unknown");
    let mut commit = String::from("unknown");
    let mut in_core = false;
    for line in lock.lines().map(str::trim) {
        if line == "[[package]]" {
            in_core = false;
        } else if line == "name = \"timegrapher-core\"" {
            in_core = true;
        } else if in_core {
            if let Some(v) = line.strip_prefix("version = \"") {
                version = v.trim_end_matches('"').to_string();
            }
            if let Some(s) = line.strip_prefix("source = \"") {
                if let Some(i) = s.rfind('#') {
                    commit = s[i + 1..].trim_end_matches('"').to_string();
                }
            }
        }
    }
    println!("cargo:rustc-env=TG_CORE_VERSION={version}");
    println!("cargo:rustc-env=TG_CORE_COMMIT={commit}");
    println!("cargo:rerun-if-changed=Cargo.lock");
    println!("cargo:rerun-if-changed=build.rs");
}
