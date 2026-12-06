#!/usr/bin/env bash
# 0.3.22: a 0.3.21 result dex of HKMC_GPM (every profile's) or of the HKMC_DiPO bridge build -> the same build with the 0.3.22 changes:
#   src/tbt/c48.sh gpm  <result dex> <out dex>     Android Auto: the fork / on-ramp far picture follows the near layout's direction (Turns)
#       class Turns replaced
#   src/tbt/c48.sh dipo <result dex> <out dex>     CarPlay, the bridge build only: the far picture of an on-ramp / change of expressway follows the near layout (Turns), the lane hold with a lead
#       (Trig.laneLead, Evt.laneLead / holdReset, RawLanes), and the bridge's wait for the local service before BT_ATTACHED (Callout.openThen; hook wait.py in Bridge)
#       classes Turns Trig Evt RawLanes Callout replaced; hook wait.py. A turn-by-turn-only DiPO build (no Callout, no RawLanes) is refused (exit 3): it keeps its result.
# Exit 3: the base build is not the expected one, or a hook does not fit. Steps and tools as c47.sh: javac (Java 7, android-19; -encoding UTF-8), the Android SDK's d8 (--min-api 19),
# baksmali / smali 2.5.2 (-a 19, one thread: the same input gives the same bytes). Then every call into com/jmk/hud of the result is checked against the methods the result has.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 3 ] && { [ "$1" = gpm ] || [ "$1" = dipo ]; } || { sed -n 2,9p "$0"; exit 2; }
mode=$1; base=$2; out=$3
B=$here/bar/com/jmk/hud; T=$here/turns/com/jmk/hud; C=$here/com/jmk/hud; L=$here/../callout/jmkhud/link
srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$C/Evt.java" "$C/Resub.java" "$C/RawLanes.java" "$C/Lanes.java"
      "$C/BtKeep.java" "$B/Guide.java" "$B/GuideKind.java" "$B/Trig.java" "$B/Word.java" "$B/LaneStale.java" "$B/Facility.java" "$B/Release.java" "$B/Vals.java" "$B/HudList.java" "$C/Idx.java"
      "$B/Words.java" "$B/Out.java" "$B/AaEnd.java" "$C/EndLog.java" "$C/Keep.java" "$C/TbtClear.java" "$C/TextLog.java" "$C/Callout.java")
while IFS= read -r f; do srcs+=("$f"); done < <(find "$L" -name '*.java' | sort)
if [ "$mode" = gpm ]; then fam="Turns Out Word"; need="Near Guide AaEnd TextLog Word Out Turns"
else fam="Turns Trig Evt RawLanes Callout Out Word EndLog"; need="Near Guide HudList Idx EndLog Evt Keep TbtClear Out Callout RawLanes Trig Turns"; fi
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$work/stub" "$here/stubs/com/tcc/iap2/Iap2NotiMsg.java" "$here/stubs/com/leafia/kr/LeafiaLane.java" \
    "$here/stubs/com/hkmc/cluster/NavigationCluster.java" $(find "$here/stubs/com/daudio" -name '*.java')
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -cp "$work/stub" -d "$work/classes" "${srcs[@]}"
(cd "$work/stub" && jar cf "$work/stub.jar" com)
(cd "$work/classes" && jar cf "$work/c48.jar" com jmkhud)
"$d8" --min-api 19 --release --lib "$platform" --classpath "$work/stub.jar" --output "$work" "$work/c48.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
for f in $need; do [ -f "$work/tree/com/jmk/hud/$f.smali" ] || { echo "c48.sh: the base build has no com/jmk/hud/$f (not a 0.3.21 $mode result)" >&2; exit 3; }; done
for f in $fam; do
    rm -f "$work/tree/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/$f"\$*.smali
    cp "$work/new/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/" && for g in "$work/new/com/jmk/hud/$f"\$*.smali; do [ -f "$g" ] && cp "$g" "$work/tree/com/jmk/hud/"; done
done
if [ "$mode" = dipo ]; then python3 -I "$here/wait.py" "$work/tree" >&2 || exit 3; python3 -I "$here/shown.py" "$work/tree" >&2 || exit 3; fi
python3 -I "$here/linkcheck.py" "$work/tree" >&2 || exit 3
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
