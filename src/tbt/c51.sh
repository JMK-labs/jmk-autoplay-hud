#!/usr/bin/env bash
# 0.6.4 (set h32, crash fix): an h31 result dex -> the same build with the two guarded handler paths:
#   src/tbt/c51.sh gpm      <result dex> <out dex>   HKMC_GPM: class TbtClear replaced (its receiver's log line never throws again)
#   src/tbt/c51.sh dipo     <result dex> <out dex>   HKMC_DiPO bridge build: classes TbtClear and Callout replaced (every handler post guarded: Callout.post)
#   src/tbt/c51.sh dipo-tbt <result dex> <out dex>   HKMC_DiPO turn-by-turn build: class TbtClear replaced
# Exit 3: the base build is not the expected one, or a call does not fit. Steps and tools as c49.sh / c50.sh.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 3 ] && { [ "$1" = gpm ] || [ "$1" = dipo ] || [ "$1" = dipo-tbt ]; } || { sed -n 2,8p "$0"; exit 2; }
mode=$1; base=$2; out=$3
B=$here/bar/com/jmk/hud; T=$here/turns/com/jmk/hud; C=$here/com/jmk/hud; L=$here/../callout/jmkhud/link
srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$C/Evt.java" "$C/Resub.java" "$C/RawLanes.java" "$C/Lanes.java"
      "$C/BtKeep.java" "$B/Guide.java" "$B/GuideKind.java" "$B/Trig.java" "$B/Word.java" "$B/LaneStale.java" "$B/Facility.java" "$B/Release.java" "$B/Vals.java" "$B/HudList.java" "$C/Idx.java"
      "$B/Words.java" "$B/Out.java" "$B/AaEnd.java" "$C/EndLog.java" "$C/Keep.java" "$C/TbtClear.java" "$C/TextLog.java" "$C/Callout.java"
      "$here/../porter/stock/gpm/com/jmk/hud/Stock.java")   # Stock (the porter path's direct calls, 6t F2) only so the sources compile; its class is not put into the result
while IFS= read -r f; do srcs+=("$f"); done < <(find "$L" -name '*.java' | sort)
case $mode in
    gpm)      fam="TbtClear"; need="TbtClear Release Turns" ;;
    dipo)     fam="TbtClear Callout"; need="TbtClear Callout Release EndLog Keep" ;;
    dipo-tbt) fam="TbtClear"; need="TbtClear EndLog" ;;
esac
word=
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$work/stub" "$here/stubs/com/tcc/iap2/Iap2NotiMsg.java" "$here/stubs/com/leafia/kr/LeafiaLane.java" "$here/stubs/com/leafia/kr/LeafiaNav.java" \
    "$here/stubs/com/hkmc/cluster/NavigationCluster.java" $(find "$here/stubs/com/daudio" "$here/../porter/stubs" -name '*.java')
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -cp "$work/stub" -d "$work/classes" "${srcs[@]}"
(cd "$work/stub" && jar cf "$work/stub.jar" .)
(cd "$work/classes" && jar cf "$work/c51.jar" com jmkhud)
"$d8" --min-api 19 --release --lib "$platform" --classpath "$work/stub.jar" --output "$work" "$work/c51.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
for f in $need; do [ -f "$work/tree/com/jmk/hud/$f.smali" ] || { echo "c51.sh: the base build has no com/jmk/hud/$f (not an h31 $mode result)" >&2; exit 3; }; done
for f in $fam; do
    rm -f "$work/tree/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/$f"\$*.smali
    cp "$work/new/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/" && for g in "$work/new/com/jmk/hud/$f"\$*.smali; do [ -f "$g" ] && cp "$g" "$work/tree/com/jmk/hud/"; done
done
if [ -n "$word" ]; then
    e=$work/tree/com/jmk/hud/EndLog.smali
    n=$(grep -c 'const-string [vp][0-9]*, "an unnamed path"$' "$e" || true)
    [ "$n" = 1 ] || { echo "c50.sh: EndLog has $n \"an unnamed path\" strings (want 1)" >&2; exit 3; }
    sed -i.bak 's/\(const-string [vp][0-9]*, \)"an unnamed path"$/\1"a clear from the other side (no end of this guidance named it)"/' "$e" && rm -f "$e.bak"
fi
python3 -I "$here/linkcheck.py" "$work/tree" >&2 || exit 3
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
