#!/usr/bin/env bash
# 0.3.6: a 0.3.5 result dex of HKMC_GPM, or a 0.3.4 result dex of the HKMC_DiPO bridge build -> the same build with the guidance-step line (bar/com/jmk/hud/Guide.java, GuideKind.java):
#   src/tbt/c36.sh <gpm|dipo> <result dex> <out dex>
#     gpm   Near (the hooks of Guide in it) and AaEnd replaced, Guide + GuideKind added   (the other classes are compiled for the build only and left as they are)
#     dipo  Near and Evt replaced, Guide + GuideKind added
# No smali hook of its own: Guide is called from the replaced classes. Steps: javac (Java 7 classes, android-19 on the boot class path) + the Android SDK's d8 (--min-api 19) build the classes; baksmali
# 2.5.2 (-a 19) takes both dexes apart (the listed classes overwrite the old ones); smali 2.5.2 (-a 19, one thread: the same input gives the same bytes) puts it back together. Needs a JDK, ANDROID_HOME
# (or ~/Library/Android/sdk) with platforms/android-19 and build-tools/35.0.0, and the smali / baksmali 2.5.2 jars (SMALI_JARS, default: the repository's tools/bin).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 3 ] || { sed -n '2,3p' "$0"; exit 2; }
kind=$1; base=$2; out=$3
B=$here/bar/com/jmk/hud; T=$here/turns/com/jmk/hud; C=$here/com/jmk/hud
case "$kind" in
    gpm)  srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$B/AaEnd.java" "$B/Guide.java" "$B/GuideKind.java"); fam="Near AaEnd Guide GuideKind" ;;
    dipo) srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$C/Evt.java" "$C/Resub.java" "$B/Guide.java" "$B/GuideKind.java"); fam="Near Evt Guide GuideKind" ;;
    *) sed -n '2,3p' "$0"; exit 2 ;;
esac
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -bootclasspath "$platform" -d "$work/classes" "${srcs[@]}"
(cd "$work/classes" && jar cf "$work/c36.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --output "$work" "$work/c36.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
[ -f "$work/tree/com/jmk/hud/Near.smali" ] && [ -f "$work/tree/com/jmk/hud/Bar.smali" ] && [ -f "$work/tree/com/jmk/hud/EvtLine.smali" ] || { echo "c36.sh: the base build has no 0.3.4 bar classes (Near, Bar, EvtLine)" >&2; exit 3; }
for f in $fam; do
    rm -f "$work/tree/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/$f"\$*.smali
    cp "$work/new/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/" && for g in "$work/new/com/jmk/hud/$f"\$*.smali; do [ -f "$g" ] && cp "$g" "$work/tree/com/jmk/hud/"; done
done
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
