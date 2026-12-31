#!/usr/bin/env bash
# AGPL-3.0 (see LICENSE and NOTICE.md).
set -euo pipefail
dir="$(cd "$(dirname "$0")" && pwd)"
ap_zip=
while [ $# -gt 0 ]; do
    case "$1" in
        --ap-zip) ap_zip=${2:-}; shift 2 ;;
        *) echo "release.sh: unknown argument $1 (usage: release.sh --ap-zip <jmk-autoplay zip>)" >&2; exit 1 ;;
    esac
done
[ -n "$ap_zip" ] && [ -f "$ap_zip" ] || { echo "release.sh: --ap-zip <jmk-autoplay zip> is required and must exist (the AutoPlay that is signed with this HUD)" >&2; exit 1; }
stage=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-release.XXXXXX")
built=$(JMK_LP_OUT_DIR=$stage python3 "$dir/lp/build_lp_package.py" --release)
echo "$built"
zip=
while IFS= read -r l; do case "$l" in *" bytes "*) zip=${l%% *}; break ;; esac; done <<EOT
$built
EOT
[ -f "$zip" ] || { echo "release.sh: the builder named no zip" >&2; exit 1; }
trap 'rc=$?; rm -rf "$stage"; [ $rc -eq 0 ] || echo "release.sh: stopped (exit $rc): the staged zip removed, dist/release untouched" >&2' EXIT
python3 "$dir/lp/set_gate.py" --release --hud-zip "$zip" --ap-zip "$ap_zip"
gate="$dir/../../tools/release/carcode_gate.py"
[ -f "$gate" ] || { echo "release.sh: tools/release/carcode_gate.py is missing: no release without the car-code gate" >&2; exit 1; }
python3 -I "$gate" "$zip"
mkdir -p "$dir/dist/release"
final="$dir/dist/release/${zip##*/}"
mv -f "$zip" "$final" && echo "release.sh: gates passed: $final"
