#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 3 ] || { sed -n '2,6p' "$0"; exit 2; }
kind=$1; base=$2; out=$3
case "$kind" in
    gpm|dipo) srcs="Bar BarOut Near" ;;
    navi) srcs="Bar BarOut NaviBar" ;;
    *) sed -n '2,6p' "$0"; exit 2 ;;
esac
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
files=()
for s in $srcs; do files+=("$here/bar/com/jmk/hud/$s.java"); done
javac -source 7 -target 7 -Xlint:-options -bootclasspath "$platform" -d "$work/classes" "${files[@]}"
(cd "$work/classes" && jar cf "$work/bar.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --output "$work" "$work/bar.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/tree"
python3 "$here/bar.py" "$kind" "$work/tree"
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
