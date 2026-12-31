#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 3 ] || { sed -n '2,3p' "$0"; exit 2; }
kind=$1; base=$2; out=$3
B=$here/bar/com/jmk/hud; T=$here/turns/com/jmk/hud; C=$here/com/jmk/hud
case "$kind" in
    gpm)  srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$B/AaEnd.java"); fam="Bar BarOut Near Turns TurnsOut" ;;
    dipo) srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$C/Evt.java" "$C/Resub.java"); fam="Bar BarOut Near Turns TurnsOut Evt" ;;
    navi) srcs=("$B/Bar.java" "$B/BarOut.java" "$B/NaviBar.java"); fam="Bar BarOut NaviBar" ;;
    *) sed -n '2,3p' "$0"; exit 2 ;;
esac
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -bootclasspath "$platform" -d "$work/classes" "${srcs[@]}"
(cd "$work/classes" && jar cf "$work/c34.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --output "$work" "$work/c34.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
for f in $fam; do rm -f "$work/tree/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/$f"\$*.smali; done
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/tree"
case "$kind" in
    gpm)  python3 -I "$here/aaend.py" "$work/tree" >&2 ;;
    dipo) python3 -I "$here/resub.py" "$work/tree" >&2 ;;
esac
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
