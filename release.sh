#!/usr/bin/env bash
# Release build of the HUD (NEMESIS 1.17 LivePatch): the signed-later zip, nothing obfuscated (AGPL-3.0, the zip is the source) -> dist/release/jmk-autoplay-hud-<v>.zip
#   bash apps/jmk-autoplay-hud/release.sh        (JMK_BUILT_DATE=YYYY-MM-DD for a fixed built date; default today)
# The same bytes as the test build of the same inputs and date (lp/build_lp_package.py), under the release name. The release gate judges this zip.
set -euo pipefail
dir="$(cd "$(dirname "$0")" && pwd)"
# the AutoPlay zip this HUD is signed with is NAMED, never guessed: release.sh --ap-zip <the jmk-autoplay zip of the floor version in depends>
ap_zip=
while [ $# -gt 0 ]; do
    case "$1" in
        --ap-zip) ap_zip=${2:-}; shift 2 ;;
        *) echo "release.sh: unknown argument $1 (usage: release.sh --ap-zip <jmk-autoplay zip>)" >&2; exit 1 ;;
    esac
done
[ -n "$ap_zip" ] && [ -f "$ap_zip" ] || { echo "release.sh: --ap-zip <jmk-autoplay zip> is required and must exist (the AutoPlay that is signed with this HUD)" >&2; exit 1; }
# built into a temp folder and moved into dist/release only after every gate passed: a stopped release never touches a zip already in dist/release
# (2026-12-09: set-gate-test's failing run had built over the judged 0.6.3 zip and its trap removed it)
stage=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-release.XXXXXX")
built=$(JMK_LP_OUT_DIR=$stage python3 "$dir/lp/build_lp_package.py" --release)
echo "$built"
zip=
while IFS= read -r l; do case "$l" in *" bytes "*) zip=${l%% *}; break ;; esac; done <<EOT
$built
EOT
# the builder prints "<zip path>  <n> bytes  ..." for the zip it wrote
[ -f "$zip" ] || { echo "release.sh: the builder named no zip" >&2; exit 1; }
# a gate that stops the release removes the staged zip: nothing unjudged reaches dist/release
trap 'rc=$?; rm -rf "$stage"; [ $rc -eq 0 ] || echo "release.sh: stopped (exit $rc): the staged zip removed, dist/release untouched" >&2' EXIT
# the patch set must be carried by that AutoPlay (frozen set + the AutoPlay zip's NEMESIS.data is the floor version and bin/hud-sets.txt lists the id): no release without it; the line keeps the AutoPlay zip's sha256 for the release record
python3 "$dir/lp/set_gate.py" --release --hud-zip "$zip" --ap-zip "$ap_zip"
# the car-code gate (tools/release/carcode_gate.py) judges the zip just built: a real car's code anywhere in it stops the release
gate="$dir/../../tools/release/carcode_gate.py"
[ -f "$gate" ] || { echo "release.sh: tools/release/carcode_gate.py is missing: no release without the car-code gate" >&2; exit 1; }
python3 -I "$gate" "$zip"   # exit 0 clean; 1 a car code found, 2 cannot run: both stop the release (set -e)
mkdir -p "$dir/dist/release"
final="$dir/dist/release/${zip##*/}"
mv -f "$zip" "$final" && echo "release.sh: gates passed: $final"
