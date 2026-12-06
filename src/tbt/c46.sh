#!/usr/bin/env bash
# 0.3.20: a 0.3.19 result dex of the HKMC_DiPO bridge / turn-by-turn build (CarPlay only; the HKMC_GPM results stay as they are) -> the same build with the 0.3.20 changes:
#   src/tbt/c46.sh dipo <result dex> <out dex>
#     Turns (type 0 is no picture, the near layout of an off-ramp 8, nearFacility), TurnsOut (the near layout of a facility picture, the cp-pick line), Near (the distance for HudList), Trig (the trigger "reuse"
#     is "step") replaced, HudList, Idx and Words added (Word, RawLanes and Evt replaced: the maneuver messages are counted, the highest index is forgotten at the end); two smali hooks: hudlist.py (sendHud: a new distance sends the HUD list frame again) and idxhook.py (u.c: an update with a lower index is ignored). Exit 3: the base build has none of the 0.3.6 classes, or the hook does not fit.
# Steps and tools as c44.sh: javac (Java 7, android-19; -encoding UTF-8), the Android SDK's d8 (--min-api 19), baksmali / smali 2.5.2 (-a 19, one thread).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 3 ] && [ "$1" = dipo ] || { sed -n '2,5p' "$0"; exit 2; }
base=$2; out=$3
B=$here/bar/com/jmk/hud; T=$here/turns/com/jmk/hud; C=$here/com/jmk/hud
srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$C/Evt.java" "$C/Resub.java" "$C/RawLanes.java" "$C/Lanes.java" "$C/BtKeep.java" "$B/Guide.java" "$B/GuideKind.java" "$B/Trig.java" "$B/Word.java" "$B/LaneStale.java" "$B/Facility.java" "$B/Release.java" "$B/Vals.java" "$B/HudList.java" "$C/Idx.java" "$B/Words.java")
fam="Near Trig Turns TurnsOut HudList Idx RawLanes Evt Word Words"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$work/stub" "$here/stubs/com/tcc/iap2/Iap2NotiMsg.java" "$here/stubs/com/leafia/kr/LeafiaLane.java"
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -cp "$work/stub" -d "$work/classes" "${srcs[@]}"
(cd "$work/stub" && jar cf "$work/stub.jar" com)
(cd "$work/classes" && jar cf "$work/c46.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --classpath "$work/stub.jar" --output "$work" "$work/c46.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
[ -f "$work/tree/com/jmk/hud/Near.smali" ] && [ -f "$work/tree/com/jmk/hud/Guide.smali" ] && [ -f "$work/tree/com/jmk/hud/EvtLine.smali" ] || { echo "c46.sh: the base build has no 0.3.6 classes (Near, Guide, EvtLine)" >&2; exit 3; }
for f in $fam; do
    rm -f "$work/tree/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/$f"\$*.smali
    cp "$work/new/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/" && for g in "$work/new/com/jmk/hud/$f"\$*.smali; do [ -f "$g" ] && cp "$g" "$work/tree/com/jmk/hud/"; done
done
python3 -I "$here/hudlist.py" "$work/tree" >&2 || exit 3   # 0.3.20: the hook of the HUD list frame of the DiPO bridge
python3 -I "$here/idxhook.py" "$work/tree" >&2 || exit 3     # 0.3.20: the hook of the maneuver index rule (u.c)
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
