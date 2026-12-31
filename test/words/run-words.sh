#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
src=$here/../../src/tbt
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -nowarn -encoding UTF-8 -d "$out" $(find "$here/stub" -name '*.java') "$src/bar/com/jmk/hud/Words.java" "$here/com/jmk/hud/WordsTest.java"
java -cp "$out" com.jmk.hud.WordsTest
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
jar=$sdk/platforms/android-19/android.jar
[ -f "$jar" ] || { echo "words order: no $jar"; exit 1; }
out2=$(mktemp -d)
trap 'rm -rf "$out" "$out2"' EXIT
javac -nowarn -encoding UTF-8 -cp "$jar" -sourcepath "$src/bar:$src/turns:$src:$src/stubs:$here/../stock-stub" -d "$out2" $(find "$here/stub" -name '*.java') "$src/bar/com/jmk/hud/Word.java" "$here/com/jmk/hud/WordsOrderTest.java" 2>&1 | grep -v '^Note: ' || true
java -cp "$out2:$jar" com.jmk.hud.WordsOrderTest
