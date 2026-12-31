#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 2 ] || { sed -n '2,10p' "$0"; exit 2; }
base=$1; out=$2
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -bootclasspath "$platform" -d "$work/stub" "$here/stubs/com/hkmc/cluster/NavigationCluster.java"
(cd "$work/stub" && jar cf "$work/stub.jar" com)
javac -source 7 -target 7 -Xlint:-options -bootclasspath "$platform" -cp "$work/stub" -d "$work/classes" "$here/com/jmk/hud/Near.java" "$here/com/jmk/hud/TbtClear.java"
(cd "$work/classes" && jar cf "$work/near.jar" com)
"$d8" --min-api 19 --release --lib "$platform" --classpath "$work/stub.jar" --output "$work" "$work/near.jar"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/tree"
patch -s -p1 -d "$work/tree" < "$here/near-hooks.diff"
if [ -f "$work/tree/com/daudio/app/dipo/e/b.smali" ]; then
    patch -s -p1 -d "$work/tree" < "$here/wireless-iap2.diff"
fi
if [ -f "$work/tree/com/ev6/cpwl/Bridge.smali" ]; then
    patch -s -p1 -d "$work/tree" < "$here/cp-iap-resume.diff"
fi
python3 "$here/tbt-clear.py" "$work/tree"
java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
md5 -q "$out" 2>/dev/null || md5sum "$out"
