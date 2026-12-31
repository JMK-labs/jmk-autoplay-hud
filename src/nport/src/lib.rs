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
