#!/usr/bin/env bash
# 0.3.5: a 0.3.4 result dex of HKMC_GPM -> the same build with the Android Auto connection settings (com/jmk/hud/AaConn.java, hooks in aaconn.py):
#   src/tbt/c35.sh <0.3.4 GPM result dex> <out dex>
# Steps: javac (Java 7 classes, android-19 on the boot class path; EvtLine of src/tbt/bar compiled with it, the 0.3.4 result holds it already and its copy is replaced by the same source) + the Android
# SDK's d8 (--min-api 19) build AaConn; baksmali 2.5.2 (-a 19) takes both dexes apart (the new class overwrites); aaconn.py edits the tree (status 1 when a place is not found exactly once or the edit is
# there already); smali 2.5.2 (-a 19, one thread: the same input gives the same bytes) puts it back together. Needs a JDK, ANDROID_HOME (or ~/Library/Android/sdk) with platforms/android-19 and
# build-tools/35.0.0, python3, and the smali / baksmali 2.5.2 jars (SMALI_JARS, default: the repository's tools/bin).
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
(cd "$work/classes" && jar cf "$work/c35.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --output "$work" "$work/c35.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/tree"
python3 -I "$here/aaconn.py" "$work/tree" >&2
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
