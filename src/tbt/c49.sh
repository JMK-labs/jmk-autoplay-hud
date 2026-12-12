#!/usr/bin/env bash
# 0.6.3 (set h30): an h26 result dex of HKMC_GPM (every profile's) -> the same build with Android Auto's roundabout near layout always 32 (Turns.aaRound,
# TurnsOut.aaNear; rule "near-roundabout"):
#   src/tbt/c49.sh gpm <result dex> <out dex>
#       classes Turns and TurnsOut replaced (nothing else: the other classes keep the bytes the result has)
# Exit 3: the base build is not the expected one, or a call does not fit. Steps and tools as c48.sh: javac (Java 7, android-19; -encoding UTF-8), the Android SDK's d8 (--min-api 19),
# baksmali / smali 2.5.2 (-a 19, one thread: the same input gives the same bytes). Then every call into com/jmk/hud of the result is checked against the methods the result has.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 3 ] && [ "$1" = gpm ] || { sed -n 2,7p "$0"; exit 2; }
mode=$1; base=$2; out=$3
B=$here/bar/com/jmk/hud; T=$here/turns/com/jmk/hud; C=$here/com/jmk/hud; L=$here/../callout/jmkhud/link
srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$C/Evt.java" "$C/Resub.java" "$C/RawLanes.java" "$C/Lanes.java"
      "$C/BtKeep.java" "$B/Guide.java" "$B/GuideKind.java" "$B/Trig.java" "$B/Word.java" "$B/LaneStale.java" "$B/Facility.java" "$B/Release.java" "$B/Vals.java" "$B/HudList.java" "$C/Idx.java"
      "$B/Words.java" "$B/Out.java" "$B/AaEnd.java" "$C/EndLog.java" "$C/Keep.java" "$C/TbtClear.java" "$C/TextLog.java" "$C/Callout.java"
      "$here/../porter/stock/gpm/com/jmk/hud/Stock.java")   # Stock (the porter path's direct calls, 6t F2) only so the sources compile; its class is not put into the result
while IFS= read -r f; do srcs+=("$f"); done < <(find "$L" -name '*.java' | sort)
fam="Turns TurnsOut"; need="Near Guide AaEnd TextLog Word Out Turns TurnsOut"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$work/stub" "$here/stubs/com/tcc/iap2/Iap2NotiMsg.java" "$here/stubs/com/leafia/kr/LeafiaLane.java" \
    "$here/stubs/com/hkmc/cluster/NavigationCluster.java" $(find "$here/stubs/com/daudio" "$here/../porter/stubs" -name '*.java')
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -cp "$work/stub" -d "$work/classes" "${srcs[@]}"
(cd "$work/stub" && jar cf "$work/stub.jar" .)
(cd "$work/classes" && jar cf "$work/c49.jar" com jmkhud)
"$d8" --min-api 19 --release --lib "$platform" --classpath "$work/stub.jar" --output "$work" "$work/c49.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
for f in $need; do [ -f "$work/tree/com/jmk/hud/$f.smali" ] || { echo "c49.sh: the base build has no com/jmk/hud/$f (not an h26 $mode result)" >&2; exit 3; }; done
for f in $fam; do
    rm -f "$work/tree/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/$f"\$*.smali
    cp "$work/new/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/" && for g in "$work/new/com/jmk/hud/$f"\$*.smali; do [ -f "$g" ] && cp "$g" "$work/tree/com/jmk/hud/"; done
done
python3 -I "$here/linkcheck.py" "$work/tree" >&2 || exit 3
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
