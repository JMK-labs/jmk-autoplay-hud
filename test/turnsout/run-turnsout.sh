#!/usr/bin/env bash
# jmk-autoplay-hud 0.3.20: the TurnsOut glue test on the Mac JVM (Turns, TurnsOut, EvtLine, HudList, CpJunction, CpFields, Lanes real; Word, Near, Leafia's facts and the Android classes are stubs).
#   bash test/turnsout/run-turnsout.sh
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
src=$here/../../src/tbt
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -nowarn -encoding UTF-8 -d "$out" $(find "$here/stub" -name '*.java') "$src/turns/com/jmk/hud/Turns.java" "$src/turns/com/jmk/hud/TurnsOut.java" "$src/turns/com/jmk/hud/CpJunction.java" "$src/turns/com/jmk/hud/CpFields.java" "$src/com/jmk/hud/Evt.java" "$src/com/jmk/hud/Lanes.java" "$src/bar/com/jmk/hud/EvtLine.java" "$src/bar/com/jmk/hud/HudList.java" "$src/bar/com/jmk/hud/Words.java" "$here/com/jmk/hud/TurnsOutTest.java"
java -cp "$out" com.jmk.hud.TurnsOutTest
