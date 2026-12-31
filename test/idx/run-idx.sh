#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
src=$here/../../src/tbt
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -nowarn -encoding UTF-8 -d "$out" $(find "$here/stub" -name '*.java') "$src/stubs/com/tcc/iap2/Iap2NotiMsg.java" "$src/com/jmk/hud/Idx.java" "$src/bar/com/jmk/hud/EvtLine.java" "$here/com/jmk/hud/IdxTest.java"
java -cp "$out" com.jmk.hud.IdxTest
