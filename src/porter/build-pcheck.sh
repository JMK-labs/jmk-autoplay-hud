#!/usr/bin/env bash
# tools/porter/pcheck.jar (PROCESS-FLOWS 6t): PortCheck (src/porter/check) for the car's dalvikvm, and the class folder for the Mac tests.
#   src/porter/build-pcheck.sh <out dir>   -> <out>/pcheck.jar (classes.dex, fixed zip time), <out>/pcheck-classes/
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 1 ] || { sed -n 2,3p "$0"; exit 2; }
out=$(mkdir -p "$1" && cd "$1" && pwd)
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
rm -rf "$out/pcheck-classes"; mkdir -p "$out/pcheck-classes"
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$out/pcheck-classes" "$here/check/com/jmk/hud/porter/PortCheck.java"
(cd "$out/pcheck-classes" && jar cf "$work/pc.jar" com)
"$d8" --release --min-api 19 --lib "$platform" --output "$work" "$work/pc.jar"
python3 -I - "$work/classes.dex" "$out/pcheck.jar" <<'P'
import sys, zipfile
zi = zipfile.ZipInfo('classes.dex', date_time=(2026, 12, 6, 0, 0, 0)); zi.compress_type = zipfile.ZIP_DEFLATED
with zipfile.ZipFile(sys.argv[2], 'w') as z:
    z.writestr(zi, open(sys.argv[1], 'rb').read())
P
echo "pcheck.jar $(wc -c < "$out/pcheck.jar" | tr -d ' ') bytes"
