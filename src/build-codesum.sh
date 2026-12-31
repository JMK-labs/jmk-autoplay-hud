#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 7 -target 7 -Xlint:-options -bootclasspath "$platform" -d "$work/classes" "$here/jmkhud/CodeSum.java"
(cd "$work/classes" && jar cf "$work/classes.jar" jmkhud)
"$d8" --min-api 19 --release --lib "$platform" --output "$work" "$work/classes.jar"
python3 - "$work/classes.dex" "$here/../lp/package/tools/codesum.jar" <<'EOF'
import sys, zipfile
src, dst = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(dst, 'w', zipfile.ZIP_STORED) as z:
    info = zipfile.ZipInfo('classes.dex', (2026, 1, 1, 0, 0, 0))
    info.external_attr = 0o644 << 16
    info.create_system = 3
    z.writestr(info, open(src, 'rb').read())
EOF
shasum -a 256 "$here/../lp/package/tools/codesum.jar"
