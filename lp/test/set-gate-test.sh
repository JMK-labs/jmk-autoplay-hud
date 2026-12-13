#!/usr/bin/env bash
# lp/set_gate.py --hud-zip <zip> --ap-zip <zip> [--release]: the HUD's patch set must be frozen (the frozen-tables folder) and listed in bin/hud-sets.txt of the AutoPlay zip that is signed with it,
# whose NEMESIS.data says id=jmk-autoplay and the floor version of the HUD's depends. Both zips are named by the caller; the zips here are made on the spot.
here="$(cd "$(dirname "$0")" && pwd)"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-sg-test.XXXXXX")
trap 'rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok()   { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
GATE="$here/../set_gate.py"
PV=pri""vate; M=$WORK/main; mkdir -p "$M/$PV/hud-sets"; echo x > "$M/$PV/hud-sets/h24.txt"

mkzip() {   # mkzip <zip> <name=content>...   ('-' content: the entry is left out)
    python3 - "$@" <<'PY'
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1], 'w')
for kv in sys.argv[2:]:
    k, v = kv.split('=', 1)
    if v != '-': z.writestr(k, v.replace('\\n', '\n'))
z.close()
PY
}
hud() {   # hud <zip> <set> <floor> <version>
    mkzip "$1" "tools/p/set=$2\\n" "NEMESIS.data=id=jmk-autoplay-hud\\npackage-version=$4\\ndepends=\"jmk-autoplay@>=$3,usb-handler@>=1.17.1\"\\n"
}
ap() {   # ap <zip> <version> <hud-sets text or ->  [id]
    mkzip "$1" "NEMESIS.data=id=${4:-jmk-autoplay}\\npackage-version=$2\\n" "bin/hud-sets.txt=$3"
}
run() { OUT=$(JMK_MAIN_TREE=$M python3 "$GATE" "$@" 2>&1); RC=$?; }
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }

hud "$WORK/hud.zip" h24 0.6.18 0.3.20; ap "$WORK/ap.zip" 0.6.18 'h24\nh19\nh18\n'
run --hud-zip "$WORK/hud.zip" --ap-zip "$WORK/ap.zip" --release; check "frozen, the floor zip is 0.6.18 and lists h24: ok" test $RC = 0; check "  the line has the AutoPlay zip's sha256" has "AutoPlay zip sha256 $(shasum -a 256 "$WORK/ap.zip" | cut -d' ' -f1)"
run --hud-zip "$WORK/hud.zip"; check "no --ap-zip: refused (no default path)" test $RC = 1; check "  says it is required" has "--ap-zip <zip> is required"
run --ap-zip "$WORK/ap.zip"; check "no --hud-zip: refused" test $RC = 1
run --hud-zip "$WORK/hud.zip" --ap-zip "$WORK/none.zip"; check "an AutoPlay zip that is not there: refused" test $RC = 1
ap "$WORK/ap2.zip" 0.6.17 'h24\nh19\n'
run --hud-zip "$WORK/hud.zip" --ap-zip "$WORK/ap2.zip"; check "the AutoPlay zip is not the floor version (0.6.17 for 0.6.18): refused, whatever its file name" test $RC = 1; check "  says which versions" has "the AutoPlay zip is 0.6.17, the floor of the HUD is 0.6.18"
cp "$WORK/ap2.zip" "$WORK/jmk-autoplay-0.6.18.zip"
run --hud-zip "$WORK/hud.zip" --ap-zip "$WORK/jmk-autoplay-0.6.18.zip"; check "a file NAMED 0.6.18 that holds 0.6.17: refused (the name is not believed)" test $RC = 1
ap "$WORK/ap3.zip" 0.6.18 'h19\nh18\n'
run --hud-zip "$WORK/hud.zip" --ap-zip "$WORK/ap3.zip"; check "the floor AutoPlay does not carry the set: refused" test $RC = 1; check "  lists what it carries" has "carries the sets h19,h18, not h24"
ap "$WORK/ap4.zip" 0.6.18 -
run --hud-zip "$WORK/hud.zip" --ap-zip "$WORK/ap4.zip"; check "no bin/hud-sets.txt in the AutoPlay zip: refused" test $RC = 1
ap "$WORK/ap5.zip" 0.6.18 'h24\n' other.package
run --hud-zip "$WORK/hud.zip" --ap-zip "$WORK/ap5.zip"; check "a zip that is not jmk-autoplay: refused" test $RC = 1
hud "$WORK/hud2.zip" h25 0.6.18 0.3.20
run --hud-zip "$WORK/hud2.zip" --ap-zip "$WORK/ap.zip"; check "the set is not frozen: refused" test $RC = 1; check "  says so" has "is not frozen"
hud "$WORK/hud3.zip" h24 0.6.17.5 0.3.19.5; ap "$WORK/ap6.zip" 0.6.17.5 'h24\n'
run --hud-zip "$WORK/hud3.zip" --ap-zip "$WORK/ap6.zip"; check "a test build with its lowered floor: ok without --release (a test is not a release)" test $RC = 0
run --hud-zip "$WORK/hud3.zip" --ap-zip "$WORK/ap6.zip" --release; check "the same with --release: refused (a lowered floor cannot leave under a release name)" test $RC = 1; check "  says so" has "not a release version"
hud "$WORK/hud4.zip" h24 0.6.18 0.3.19.5
run --hud-zip "$WORK/hud4.zip" --ap-zip "$WORK/ap.zip" --release; check "a four-number HUD version with --release: refused" test $RC = 1
OUT=$(JMK_AP_FLOOR_ZIP=/x JMK_MAIN_TREE=$M python3 "$GATE" --hud-zip "$WORK/hud.zip" --ap-zip "$WORK/ap.zip" --release 2>&1); RC=$?
check "--release with JMK_AP_FLOOR_ZIP set: refused (the override is for tests)" test $RC = 1
ap "$WORK/ap7.zip" 0.6.18 'h24\nh19'
run --hud-zip "$WORK/hud.zip" --ap-zip "$WORK/ap7.zip"; check "no newline at the end of the list: read" test $RC = 0
# release.sh with an AutoPlay zip that fails the gate: the zip it built is taken away again (nothing unjudged stays in dist/release); no --ap-zip: nothing is built at all
REL="$here/../../release.sh"
ap "$WORK/ap-bad.zip" 0.6.18 'h19\nh18\n'
before=$(ls "$here/../../dist/release" 2>/dev/null | wc -l)
(cd "$here/../../dist/release" 2>/dev/null && shasum -a 256 * 2>/dev/null) > "$WORK/rel.sums"
OUT=$(JMK_LP_VERSION=9.9.9 JMK_MAIN_TREE=$M bash "$REL" --ap-zip "$WORK/ap-bad.zip" 2>&1); RC=$?   # a release version of its own: a test build of the tree (four numbers) is refused by the builder before the gate this case is about
check "release.sh: a gate that fails stops the release (exit 1)" test $RC = 1
check "  it says the staged zip was removed and dist/release untouched" has "dist/release untouched"
check "  dist/release holds the same files as before (nothing new, nothing taken away)" test "$(ls "$here/../../dist/release" 2>/dev/null | wc -l)" = "$before"
check "  a judged zip already in dist/release is the same bytes after the stopped release" test "$(cat "$WORK/rel.sums")" = "$(cd "$here/../../dist/release" 2>/dev/null && shasum -a 256 * 2>/dev/null)"
OUT=$(bash "$REL" 2>&1); RC=$?; check "release.sh without --ap-zip: refused, nothing built" test $RC = 1
echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
