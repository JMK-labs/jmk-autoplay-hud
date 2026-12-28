#!/usr/bin/env bash
# The porter HUD ships (PROCESS-FLOWS 6t): NEMESIS 1.17.3's porter (vendor/_dl/hmg_nemesis "NEMESIS Source"/porter, git d154988, AGPL-3.0), source pinned by sha256
# (SOURCE.sha256), with jmk-patch-1-nonres-constants.diff applied (JMK_PORTER_PATCH=0: the upstream source as it is), built as NEMESIS's own tools/build_porter.sh does:
#   javac --release 8 -> porter-host.jar (Mac tests);  d8 --release --min-api 19 over porter + its libraries -> porter.jar (one classes.dex, for the car's dalvikvm)
#   lp/porter/build-porter.sh <out dir>
# Libraries (LIBS.sha1, Maven Central; checked by sha1 before use): smali / baksmali / dexlib2 / util 2.5.2, antlr-runtime 3.5.2, stringtemplate 3.2.1, and the two jars of the
# porter tree (guava 27.1-android, failureaccess 1.0.1). JMK_PORTER_LIBS = the folder that holds the six Maven jars (required).
# Writes <out>/porter.jar, <out>/porter-host.jar, <out>/porter-src/ (the exact source built, the patch, NOTICE; the licence is the package's own LICENSE, the same AGPL-3.0 text) and <out>/porter.id (sha256 of porter.jar + the patch level).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 1 ] || { sed -n 2,9p "$0"; exit 2; }
out=$(mkdir -p "$1" && cd "$1" && pwd)
main=${JMK_MAIN_TREE:-/Users/jmk/dev/ioniq5-dev}
# the pinned source is git d154988; since 2026-12-10 the main copy (vendor/_dl/hmg_nemesis) is the official v1.17.3 tag 9a7a2cc, so d154988 has its own worktree
# (vendor/_dl/hmg_nemesis-d154988, vendor/_dl/NEMESIS-COPIES.txt); the main copy stays the fallback (SOURCE.sha256 below decides either way)
vend=${JMK_NEMESIS_SRC:-$main/vendor/_dl/hmg_nemesis-d154988/NEMESIS Source}
[ -d "$vend" ] || vend="$main/vendor/_dl/hmg_nemesis/NEMESIS Source"
libs=${JMK_PORTER_LIBS:?JMK_PORTER_LIBS: the folder with the LIBS.sha1 jars}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
patch=${JMK_PORTER_PATCH:-1}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
(cd "$vend" && shasum -a 256 -c "$here/SOURCE.sha256" >/dev/null) || { echo "build-porter: the NEMESIS porter source is not the pinned one (SOURCE.sha256)" >&2; exit 3; }
while read -r sha name url; do
    case "$sha" in ''|\#*) continue;; esac
    [ "$(shasum "$libs/$name" 2>/dev/null | cut -c1-40)" = "$sha" ] || { echo "build-porter: $libs/$name missing or not sha1 $sha ($url)" >&2; exit 3; }
done < "$here/LIBS.sha1"
mkdir -p "$work/src"
cp -R "$vend/porter/src/porter" "$work/src/"
# JMK_PORTER_PATCH: 0 = upstream, 1 = jmk patch 1 (the default), 2 = patches 1 and 2 (the head-insert rule), 3 = patches 1, 2 and 3 (the context-hunk rule), 4 = + paired-members priority (NEMESIS 1.18.0 Names.members)
case "$patch" in 0|1|2|3|4) ;; *) echo "build-porter: JMK_PORTER_PATCH is 0, 1, 2, 3 or 4" >&2; exit 2 ;; esac
for n in 1 2 3 4; do
    [ "$patch" -ge $n ] || continue
    f=$(ls "$here"/jmk-patch-$n-*.diff)
    (cd "$work" && mkdir -p porter && mv src porter/ && patch -s -p1 < "$f" && mv porter/src . && rmdir porter) || { echo "build-porter: $f does not apply" >&2; exit 3; }
done
L=$libs
CP="$L/smali-2.5.2.jar:$L/baksmali-2.5.2.jar:$L/dexlib2-2.5.2.jar:$L/util-2.5.2.jar:$vend/porter/lib/guava-27.1-android.jar:$vend/porter/lib/failureaccess-1.0.1.jar:$L/antlr-runtime-3.5.2.jar:$L/stringtemplate-3.2.1.jar"
mkdir -p "$work/cls" "$work/dex"
javac --release 8 -Xlint:-options -nowarn -d "$work/cls" -cp "$CP" "$work"/src/porter/*.java
jar cf "$out/porter-host.jar" -C "$work/cls" porter
IFS=: read -r -a JARS <<< "$CP"
"$d8" --release --min-api 19 --lib "$platform" --output "$work/dex" "$out/porter-host.jar" "${JARS[@]}" 2>"$work/d8.log" || { cat "$work/d8.log" >&2; exit 3; }
python3 -I - "$work/dex/classes.dex" "$out/porter.jar" <<'EOF'
import sys, zipfile
zi = zipfile.ZipInfo('classes.dex', date_time=(2026, 12, 6, 0, 0, 0))   # a fixed time: the same source gives the same jar
zi.compress_type = zipfile.ZIP_DEFLATED
with zipfile.ZipFile(sys.argv[2], 'w') as z:
    z.writestr(zi, open(sys.argv[1], 'rb').read())
EOF
rm -rf "$out/porter-src"; mkdir -p "$out/porter-src"
cp -R "$work/src/porter" "$out/porter-src/"
cp "$here/NOTICE.porter" "$out/porter-src/NOTICE"
for n in 1 2 3 4; do [ "$patch" -ge $n ] && cp "$here"/jmk-patch-$n-*.diff "$out/porter-src/"; done
echo "$(shasum -a 256 "$out/porter.jar" | cut -c1-64) nemesis-1.17.3-d154988 patch=$patch" > "$out/porter.id"
echo "$CP" > "$out/host-cp.txt"
echo "porter.jar $(wc -c < "$out/porter.jar" | tr -d ' ') bytes, patch=$patch, $(cut -c1-12 "$out/porter.id")"
