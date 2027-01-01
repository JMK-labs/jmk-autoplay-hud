#!/usr/bin/env bash
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TBT="$HERE/../src/tbt"
ANDROID_JAR="${ANDROID_JAR:-/Users/jmk/Library/Android/sdk/platforms/android-19/android.jar}"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
javac -source 7 -target 7 -encoding UTF-8 -cp "$ANDROID_JAR" -d "$OUT" \
  "$TBT/bar/com/jmk/hud/AaOemMute.java" \
  "$HERE/AaOemMuteTest.java"
java -cp "$OUT:$ANDROID_JAR" com.jmk.hud.AaOemMuteTest
