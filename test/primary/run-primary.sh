#!/usr/bin/env bash
# jmk-autoplay-hud 0.6.5 test: build an HKMC_GPM result with src/tbt/c52.sh from a given h33 result dex, then run PrimaryRun on the API 19 emulator against it (dalvikvm).
#   bash test/primary/run-primary.sh <h33 HKMC_GPM result dex> [emulator serial, default emulator-5584]
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); P=$(cd "$here/../.." && pwd)
base=$1; dev=${2:-emulator-5584}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}; platform=$sdk/platforms/android-19/android.jar; d8=$sdk/build-tools/35.0.0/d8
W=$(mktemp -d "${TMPDIR:-/tmp}/primary.XXXXXX"); trap 'rm -rf "$W"' EXIT
SMALI_JARS=${SMALI_JARS:-$P/../../tools/bin} bash "$P/src/tbt/c52.sh" gpm "$base" "$W/gpm.dex" > "$W/c52.out" 2>&1 || { cat "$W/c52.out"; exit 1; }
javac -source 7 -target 7 -Xlint:-options -nowarn -bootclasspath "$platform" -d "$W/cls" "$here/PrimaryRun.java"
"$d8" --min-api 19 --lib "$platform" --output "$W" "$W/cls/PrimaryRun.class" 2>/dev/null; mv "$W/classes.dex" "$W/run.dex"
adb -s "$dev" push "$W/gpm.dex" /data/local/tmp/pr-gpm.dex >/dev/null; adb -s "$dev" push "$W/run.dex" /data/local/tmp/pr-run.dex >/dev/null
adb -s "$dev" shell "mkdir -p /data/local/tmp/pr-ad/dalvik-cache; ANDROID_DATA=/data/local/tmp/pr-ad dalvikvm -cp /data/local/tmp/pr-run.dex:/data/local/tmp/pr-gpm.dex PrimaryRun 2>&1; rm -rf /data/local/tmp/pr-ad /data/local/tmp/pr-gpm.dex /data/local/tmp/pr-run.dex" | tr -d '\r' | tee "$W/out"
grep -q "primary: [0-9]* ok, 0 bad" "$W/out"
