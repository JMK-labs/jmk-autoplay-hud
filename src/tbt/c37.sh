#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 2 ] || { sed -n '2,3p' "$0"; exit 2; }
base=$1; out=$2
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -bootclasspath "$platform" -d "$work/classes" "$here/com/jmk/hud/AaConn.java" "$here/bar/com/jmk/hud/EvtLine.java"
(cd "$work/classes" && jar cf "$work/c37.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --output "$work" "$work/c37.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
[ -f "$work/tree/com/jmk/hud/AaConn.smali" ] && [ -f "$work/tree/com/jmk/hud/EvtLine.smali" ] || { echo "c37.sh: the base build has no AaConn (a 0.3.5 or later GPM result is needed)" >&2; exit 3; }
rm -f "$work/tree/com/jmk/hud/AaConn.smali" "$work/tree/com/jmk/hud/AaConn"\$*.smali
cp "$work/new/com/jmk/hud/AaConn.smali" "$work/tree/com/jmk/hud/"
for g in "$work/new/com/jmk/hud/AaConn"\$*.smali; do [ -f "$g" ] && cp "$g" "$work/tree/com/jmk/hud/"; done
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
