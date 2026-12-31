#!/bin/bash
# AGPL-3.0 (see LICENSE and NOTICE.md).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
cache="${NPORT_CACHE:-$HOME/.cache/nport-build}"
out="${NPORT_OUT:-$cache/out}"
img="nport-rust:1.85.0-c"
arm=armv7-unknown-linux-musleabi
mkdir -p "$cache/cargo" "$cache/target" "$out"
docker image inspect "$img" >/dev/null 2>&1 || docker build -q -t "$img" "$here" >/dev/null
run_in() {
  local tdir="$1"; shift
  docker run --rm -v "$here":/src:ro -v "$cache/cargo":/cargo -v "$tdir":/target -v "$out":/out \
    -e CARGO_HOME=/cargo -e CARGO_TARGET_DIR=/target -e CARGO_NET_OFFLINE=true -e SOURCE_DATE_EPOCH=0 \
    -w /src "$img" "$@"
}
run() { run_in "$cache/target" "$@"; }
clippy() {
  run cargo clippy --locked --offline --target $arm -- -D warnings
}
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
  test) run cargo test --locked --offline ;;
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
    run sh -c "cp /target/$arm/release/nport /out/nport-arm"
    run cargo test --locked --offline
    licenses | cmp -s - "$here/LICENSES-crates.txt" || { echo "LICENSES-crates.txt is stale: run build.sh licenses" >&2; exit 1; }
    ls -l "$out/nport-arm"
    shasum -a 256 "$out/nport-arm"
    ;;
  *) echo "usage: build.sh [check|test|repro|licenses|cargo ...]" >&2; exit 1 ;;
esac
