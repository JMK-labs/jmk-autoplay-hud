#!/usr/bin/env bash
# 0.3.17: a 0.3.16 result dex of HKMC_GPM, or of the HKMC_DiPO bridge build -> the same build with the 0.3.17 changes (the values of the rules come from the properties: Vals added, AaConn (GPM), SpeedWindow, Release, LaneStale, Trig, Word replaced):
#   src/tbt/c44.sh <gpm|dipo> <result dex> <out dex>
#     Near, AaEnd, Guide, GuideKind, SpeedWindow, Trig, Word (and in the bridge build Evt, RawLanes, Lanes, BtKeep) replaced as in c39.sh, LaneStale added: the highlight angle rule (Lanes), the far-maneuver hold and the
#     stale lane clear (RawLanes, Trig, LaneStale, Near), the cp-desc line with the road name and the app token (Word, Evt), the jump / reuse triggers (Trig), the class lock of Word.facts
#     No smali hook is added: the hooks of word.py (0.3.9), of release.py (0.3.12) and of the earlier versions already call these classes.
# Steps and tools as c39.sh: javac (Java 7, android-19; -encoding UTF-8), the Android SDK's d8 (--min-api 19), baksmali / smali 2.5.2 (-a 19, one thread).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 3 ] || { sed -n '2,4p' "$0"; exit 2; }
kind=$1; base=$2; out=$3
B=$here/bar/com/jmk/hud; T=$here/turns/com/jmk/hud; C=$here/com/jmk/hud
case "$kind" in
    gpm)  srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$B/AaEnd.java" "$B/Guide.java" "$B/GuideKind.java" "$B/Trig.java" "$B/Word.java" "$B/LaneStale.java" "$B/Facility.java" "$B/Release.java" "$B/Vals.java" "$C/AaConn.java"); fam="Near AaEnd Guide GuideKind SpeedWindow Trig Word LaneStale Facility TurnsOut Release Vals AaConn" ;;
    dipo) srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$C/Evt.java" "$C/Resub.java" "$C/RawLanes.java" "$C/Lanes.java" "$C/BtKeep.java" "$B/Guide.java" "$B/GuideKind.java" "$B/Trig.java" "$B/Word.java" "$B/LaneStale.java" "$B/Facility.java" "$B/Release.java" "$B/Vals.java"); fam="Near Evt Guide GuideKind SpeedWindow Trig RawLanes Lanes BtKeep Word LaneStale Facility TurnsOut Release Vals" ;;
    *) sed -n '2,4p' "$0"; exit 2 ;;
esac
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$work/stub" "$here/stubs/com/tcc/iap2/Iap2NotiMsg.java" "$here/stubs/com/leafia/kr/LeafiaLane.java"
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -cp "$work/stub" -d "$work/classes" "${srcs[@]}"
(cd "$work/stub" && jar cf "$work/stub.jar" com)
(cd "$work/classes" && jar cf "$work/c44.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --classpath "$work/stub.jar" --output "$work" "$work/c44.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
[ -f "$work/tree/com/jmk/hud/Near.smali" ] && [ -f "$work/tree/com/jmk/hud/Guide.smali" ] && [ -f "$work/tree/com/jmk/hud/EvtLine.smali" ] || { echo "c44.sh: the base build has no 0.3.6 classes (Near, Guide, EvtLine)" >&2; exit 3; }
for f in $fam; do
    rm -f "$work/tree/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/$f"\$*.smali
    cp "$work/new/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/" && for g in "$work/new/com/jmk/hud/$f"\$*.smali; do [ -f "$g" ] && cp "$g" "$work/tree/com/jmk/hud/"; done
done
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
