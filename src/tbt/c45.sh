#!/usr/bin/env bash
# 0.3.19: a result dex of HKMC_GPM, or of the HKMC_DiPO bridge / turn-by-turn build, that already holds com/jmk/hud/TextLog -> the same build with the 0.3.19 TextLog (the road name of the HUD frame
# is checked against the cluster's: one "EVT text-cmp" line when the result changes; numbers and classes only), with EvtLine as it is in the sources (added when the base has none).
#   src/tbt/c45.sh <result dex> <out dex>
#     No smali hook is added or changed: the calls of textlog.py (0.2.2) already reach the class.
# Steps and tools as c44.sh: javac (Java 7, android-19; -encoding UTF-8), the Android SDK's d8 (--min-api 19), baksmali / smali 2.5.2 (-a 19, one thread).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 2 ] || { sed -n '2,4p' "$0"; exit 2; }
base=$1; out=$2
B=$here/bar/com/jmk/hud; C=$here/com/jmk/hud
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$work/classes" "$B/EvtLine.java" "$C/TextLog.java"
(cd "$work/classes" && jar cf "$work/c45.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --output "$work" "$work/c45.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
[ -f "$work/tree/com/jmk/hud/TextLog.smali" ] || { echo "c45.sh: the base build has no TextLog" >&2; exit 3; }
for f in TextLog EvtLine; do
    if [ "$f" = EvtLine ] && [ -f "$work/tree/com/jmk/hud/EvtLine.smali" ]; then continue; fi   # the base has it (unchanged since 0.3.4)
    rm -f "$work/tree/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/$f"\$*.smali
    cp "$work/new/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/" && for g in "$work/new/com/jmk/hud/$f"\$*.smali; do [ -f "$g" ] && cp "$g" "$work/tree/com/jmk/hud/"; done
done
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
