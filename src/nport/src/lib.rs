//! nport: native (no VM) deodexer for KitKat Dalvik odex files, a DEX 035 writer, and the rule engine that ports an app
//! with them (step 1: deodex + DEX writer; step 2: rule files).
//!
//! Failure policy: every failure is a `Result` carried up to `main`, which prints one reason and exits 10 (cannot do
//! this one, leave the app stock) or 1 (tool error). The lints below keep panicking constructs out of the crate:
//! no `unwrap`/`expect`/`panic!`, no `a[i]` or `a[i..j]`, no unchecked `+ - * /`, no truncating `as`. The few places
//! that are allowed again say why on the line above. `panic=abort` and `overflow-checks` in the release profile stay
//! as the last net and are not expected to fire.
#![forbid(unsafe_code)]
#![deny(
    clippy::unwrap_used,
    clippy::expect_used,
    clippy::panic,
    clippy::unreachable,
    clippy::todo,
    clippy::unimplemented,
    clippy::indexing_slicing,
    clippy::arithmetic_side_effects,
    clippy::cast_possible_truncation,
    clippy::print_stdout,
    clippy::print_stderr
)]

pub mod err;
pub mod util;
pub mod opcodes;
pub mod dexfile;
pub mod hier;
pub mod model;
pub mod trans;
pub mod deodex;
pub mod writer;
pub mod port;
#[cfg(feature = "host")]
pub mod mkrules;
pub mod run;
