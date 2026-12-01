#!/usr/bin/env bash
# 0.3.14: an HKMC_DiPO bridge result dex of 0.3.13 -> the same build with the connector com/jmk/hud/Link (published source) in place of the earlier receiver:
#   src/tbt/sl.sh <0.3.13 DiPO bridge result dex> <out dex>
# Steps: javac (Java 7 classes, Link against the compile-only stubs of the stock CarPlayService, CarPlayConstraint and CarPlayTransferPriority) + the Android SDK's d8 (--min-api 19)
# build Link; baksmali 2.5.2 (-a 19) takes both dexes apart; sl.py moves the three call sites to Link and removes the earlier receiver (status 1 when an anchor is not found exactly
# once); smali 2.5.2 (-a 19, one thread: the same input gives the same bytes) puts it back together. Needs a JDK, ANDROID_HOME (or ~/Library/Android/sdk) with platforms/android-19 and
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
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$work/stub" "$here"/stubs/com/daudio/app/dipo/telechips/*.java
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -cp "$work/stub" -d "$work/classes" "$here/com/jmk/hud/Link.java"
(cd "$work/stub" && jar cf "$work/stub.jar" com)
(cd "$work/classes" && jar cf "$work/sl.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --classpath "$work/stub.jar" --output "$work" "$work/sl.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/tree"
python3 -I "$here/sl.py" "$work/tree" >&2
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
