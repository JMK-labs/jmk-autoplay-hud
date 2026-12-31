#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; main=/Users/jmk/dev/ioniq5-dev
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
out=$here/dist; work=$(mktemp -d "${TMPDIR:-/tmp}/probe8.XXXXXX"); trap 'rm -rf "$work"' EXIT
mkdir -p "$out" "$work/cls" "$work/r8" "$work/z"
javac -source 7 -target 7 -Xlint:-options -nowarn -bootclasspath "$sdk/platforms/android-19/android.jar" -d "$work/cls" "$here/src/c/P.java"
(cd "$work/cls" && jar cf "$work/p.jar" c)
bash "$main/tools/release/r8.sh" "$work/p.jar" "$work/r8" '-keep class c.P { public static void main(java.lang.String[]); }' >/dev/null
cp "$work/r8/classes.dex" "$work/z/p.dex"; cp "$work/r8/mapping.txt" "$out/mapping.txt"
cp "$here/pkg/NEMESIS.data" "$here/pkg/NEMESIS.sh" "$work/z/"; chmod 0755 "$work/z/NEMESIS.sh"
rm -f "$out/cluster-text-test.zip"
(cd "$work/z" && TZ=UTC touch -t 202612110000 NEMESIS.data NEMESIS.sh p.dex && zip -X -q "$out/cluster-text-test.zip" NEMESIS.data NEMESIS.sh p.dex)
echo "unsigned: a car takes a signed copy only (tools/release/sign_integrity.py --release <id> <version> <copy>, by the release session)"
shasum -a 256 "$out/cluster-text-test.zip"
