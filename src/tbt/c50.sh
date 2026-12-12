#!/usr/bin/env bash
# 0.6.4 (set h31): an h30 result dex -> the same build with the 0.6.4 changes:
#   src/tbt/c50.sh gpm      <result dex> <out dex>   HKMC_GPM (every profile's): class Release replaced (the ticker ends when no guidance is live)
#   src/tbt/c50.sh dipo     <result dex> <out dex>   HKMC_DiPO bridge build: classes Release and Callout replaced (no answer: the service's own.start line), EndLog's wording
#   src/tbt/c50.sh dipo-tbt <result dex> <out dex>   HKMC_DiPO turn-by-turn build: EndLog's wording only
#       EndLog's wording: the one const-string "an unnamed path" of the result's EndLog becomes "a clear from the other side (no end of this guidance named it)" (the class itself
#       stays: the source's EndLog now calls the porter path's Stock, which the table results do not have)
# Exit 3: the base build is not the expected one, or a call does not fit. Steps and tools as c49.sh.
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
    gpm)      fam="Release"; need="Near Guide AaEnd TextLog Word Out Turns TurnsOut Release"; word= ;;
    dipo)     fam="Release Callout"; need="Near Guide HudList Idx EndLog Evt Keep TbtClear Out Callout RawLanes Trig Turns Release"; word=1 ;;
    dipo-tbt) fam=; need="EndLog"; word=1 ;;
esac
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
(cd "$work/classes" && jar cf "$work/c50.jar" com jmkhud)
"$d8" --min-api 19 --release --lib "$platform" --classpath "$work/stub.jar" --output "$work" "$work/c50.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
for f in $need; do [ -f "$work/tree/com/jmk/hud/$f.smali" ] || { echo "c50.sh: the base build has no com/jmk/hud/$f (not an h30 $mode result)" >&2; exit 3; }; done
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
