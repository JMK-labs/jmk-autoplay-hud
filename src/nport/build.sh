#!/bin/bash
# Builds nport inside Docker (the official Rust image, pinned by digest in ./Dockerfile). Nothing is installed on the Mac.
#   build.sh            clippy (-D warnings, both targets), ARMv7 static release binary + the container-native ("host")
#                       release binary (with the build machine's commands: feature `host`), cargo test,
#                       LICENSES-crates.txt check
#   build.sh check      clippy only
#   build.sh test       cargo test only
#   build.sh repro      builds the ARMv7 binary again from nothing (fresh target dir) and compares its sha256 with the
#                       one in $NPORT_OUT: same inputs must give the same bytes
#   build.sh licenses   writes LICENSES-crates.txt from `cargo tree` (the default build fails when the file is stale)
#   build.sh cargo ...  any cargo command in the build container
# Output: $NPORT_OUT (default ~/.cache/nport-build/out): nport-arm, nport-host. Caches: ~/.cache/nport-build/{cargo,target}.
# colima mounts only /Users/<me>, so everything lives under the worktree or ~/.cache.
#
# What makes the build repeatable: the image digest (Dockerfile), Cargo.lock with --locked --offline (no dependency
# crates, so nothing is fetched at all), fixed paths in the container plus --remap-path-prefix, --build-id=none,
# codegen-units=1 and SOURCE_DATE_EPOCH (.cargo/config.toml, Cargo.toml).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
cache="${NPORT_CACHE:-$HOME/.cache/nport-build}"
out="${NPORT_OUT:-$cache/out}"
img="nport-rust:1.85.0-c"
arm=armv7-unknown-linux-musleabi
mkdir -p "$cache/cargo" "$cache/target" "$out"
docker image inspect "$img" >/dev/null 2>&1 || docker build -q -t "$img" "$here" >/dev/null
# run <target dir on the Mac> <command...>
run_in() {
  local tdir="$1"; shift
  docker run --rm -v "$here":/src:ro -v "$cache/cargo":/cargo -v "$tdir":/target -v "$out":/out \
    -e CARGO_HOME=/cargo -e CARGO_TARGET_DIR=/target -e CARGO_NET_OFFLINE=true -e SOURCE_DATE_EPOCH=0 \
    -w /src "$img" "$@"
}
run() { run_in "$cache/target" "$@"; }
clippy() {
  run cargo clippy --locked --offline --features host -- -D warnings
  run cargo clippy --locked --offline --target $arm -- -D warnings
}
# every crate that is linked in, with its license: "name version license"
licenses() {
  echo "# Crates compiled into nport: name, version, license. Written by \`build.sh licenses\` from \`cargo tree\`; the"
  echo "# default build fails when this file does not match the lock file."
  run cargo tree --locked --offline --edges normal,build --prefix none --format '{p} {l}' \
    | sed -e 's| (/src)||' -e 's|^nport \(v[0-9.]*\) *$|nport \1 (this project, not published; no license field)|' | sort -u
  echo "# Dependency crates: none. SHA-1, SHA-256, Adler-32, LEB128 and MUTF-8 are in src/util.rs."
  echo "# Linked from the toolchain image (rust 1.85.0): the Rust standard library and the crates it is built from"
  echo "# (MIT OR Apache-2.0 for the library itself), and for the ARMv7 binary the musl libc that ships with the"
  echo "# armv7-unknown-linux-musleabi target (MIT)."
}
case "${1:-all}" in
  check) clippy ;;
  test) run cargo test --locked --offline --features host ;;
  cargo) shift; run cargo "$@" ;;
  licenses) licenses > "$here/LICENSES-crates.txt"; cat "$here/LICENSES-crates.txt" ;;
  repro)
    fresh="$cache/target-repro"
    rm -rf "$fresh"; mkdir -p "$fresh"
    run_in "$fresh" cargo build --locked --offline --release --target $arm
    a="$(shasum -a 256 < "$out/nport-arm" | cut -d' ' -f1)"
    b="$(shasum -a 256 < "$fresh/$arm/release/nport" | cut -d' ' -f1)"
    rm -rf "$fresh"
    echo "nport-arm $a"; echo "rebuilt   $b"
    [ "$a" = "$b" ] || { echo "NOT REPRODUCIBLE" >&2; exit 1; }
    ;;
  all)
    clippy
    run cargo build --locked --offline --release --target $arm
    run cargo build --locked --offline --release --features host
    run sh -c "cp /target/$arm/release/nport /out/nport-arm && cp /target/release/nport /out/nport-host"
    run cargo test --locked --offline --features host
    licenses | cmp -s - "$here/LICENSES-crates.txt" || { echo "LICENSES-crates.txt is stale: run build.sh licenses" >&2; exit 1; }
    ls -l "$out/nport-arm" "$out/nport-host"
    shasum -a 256 "$out/nport-arm"
    ;;
  *) echo "usage: build.sh [check|test|repro|licenses|cargo ...]" >&2; exit 1 ;;
esac
