#!/usr/bin/env bash
# lp/build_lp_package.py: the signed zip has what a LivePatch HUD needs and nothing of the legacy or non-Korean parts; the tools folder of the built zip builds the same files.
here="$(cd "$(dirname "$0")" && pwd)"; PROJECT="$here/../.."
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-lp-build.XXXXXX"); trap 'rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
OUT=$(cd "$PROJECT" && JMK_BUILT_DATE=2026-11-28 python3 lp/build_lp_package.py 2>&1) || { echo "$OUT"; fail "build"; exit 1; }
ZIP=$(echo "$OUT" | grep -o '[^ ]*-lp\.zip' | head -1)   # the zip this run built (the version is the generator's)
check "built and signed" test -f "$ZIP"
OUT2=$(cd "$PROJECT" && JMK_BUILT_DATE=2026-11-28 python3 lp/build_lp_package.py 2>&1)
check "deterministic (same sha twice)" test "$(echo "$OUT" | grep sha256)" = "$(echo "$OUT2" | grep sha256)"
U=$WORK/u; mkdir -p "$U"; (cd "$U" && unzip -q -DD "$ZIP")
f() { [ -f "$U/$1" ]; }
for x in NEMESIS.data migrate.meta scripts/legacy-restore.sh scripts/legacy-verify.sh scripts/converter-check.sh scripts/preflight.sh scripts/lp-gates.sh scripts/preinstall.sh scripts/postinstall.sh scripts/preuninstall.sh svc/hud.sh tools/hud-step tools/lpatch tools/codesum.jar tools/legacy-known tools/legacy-table tools/p/set; do check "has $x" f "$x"; done
check "no libev6aac.so" test -z "$(find "$U" -name 'libev6aac*')"
check "no converter recipe in tools/" test ! -e "$U/tools/recipes/carplay-utils-converter.recipe"
check "no legacy common.sh / records code" test ! -e "$U/scripts/common.sh"
check "no table, profile name, knob or manifest in the zip (they live in Wireless AutoPlay)" bash -c "[ ! -e '$U/tools/patches' ] && [ ! -e '$U/tools/recipes/gates' ] && [ -z \"\$(find '$U' -name manifest -o -name knobs -o -name stock-''untouched)\" ]"
check "tools/p/set is one line (the table id)" bash -c "[ \$(grep -c . '$U/tools/p/set') = 1 ] && grep -qxE 'h[0-9]+' '$U/tools/p/set'"
check "every patch file of tools/p is named by 12 hex of its own sha256" bash -c "cd '$U/tools/p'; for f in *; do [ \$f = set ] || [ \$f = build ] && continue; [ \${#f} = 12 ] && [ \$(python3 -c \"import hashlib,sys;print(hashlib.sha256(open(sys.argv[1],'rb').read()).hexdigest()[:12])\" \$f) = \$f ] || { echo bad \$f; exit 1; }; done"
check "tools/legacy-table is the frozen one (53 lines, pinned sha256, no V040 line)" bash -c "[ \$(grep -vc '^#' '$U/tools/legacy-table') = 53 ] && [ \$(shasum -a 256 '$U/tools/legacy-table' | cut -d' ' -f1) = e34306c8d97d879d6d597f6d1f9f13bc6c129caf29b05e0cc162b528e020aa7e ]"
NEM=$U/NEMESIS.data
check "os is Korean only" grep -q '^os="\*.KOR.\*"' "$NEM"
check "depends has the LivePatch version, AutoPlay 2.0.4 or newer, no MAP menu 3.9.2 or older (0.8.4, owner 12-22) and the six refusals" grep -q '^depends="jmk-autoplay@>=2.0.4,usb-handler@>=1.17.1,!jmk-map-menu@<=3.9.2,!danpung,!enhanced.projection,!wireless.carplay.aa,!wireless.projection,!projection.carplay-aa,!projection.turn-by-turn"' "$NEM"
check "the settings service runs with mode=background (no restart, 5 quick deaths would disable it past the boot)" bash -c "grep -A6 '^\[service.0\]' '$NEM' | grep -qx 'mode=background'"
check "9 patch sections (5 odex, infobank, core, audio, the lane lib)" test "$(grep -c '^\[patch\.' "$NEM")" = 9
check "every patch section is an exec step of tools/hud-step and optional" bash -c "[ \$(grep -c '^tool=tools/hud-step' '$NEM') = 9 ] && [ \$(grep -c '^optional=1' '$NEM') = 9 ] && [ \$(grep -c '^engine=exec' '$NEM') = 9 ]"
check "no [file.N] (no new file in /system)" bash -c "! grep -q '^\[file\.' '$NEM'"
check "migrate.meta keys" bash -c "grep -q '^mode=reinstall' '$U/migrate.meta' && grep -q '^restore=scripts/legacy-restore.sh' '$U/migrate.meta' && grep -q '^verify=scripts/legacy-verify.sh' '$U/migrate.meta' && grep -q '^needs-nemesis=1.17' '$U/migrate.meta' && grep -q '^legacy_below=0.3.1' '$U/migrate.meta' && grep -q '^gate=scripts/converter-check.sh' '$U/migrate.meta' && grep -q '^preflight=scripts/preflight.sh' '$U/migrate.meta'"
check "exec bits kept" bash -c "unzip -Z '$ZIP' tools/hud-step tools/lpatch scripts/legacy-restore.sh | grep -c 'rwxr-xr-x' | grep -qx 3"
check "short-desc and detailed-desc within NEMESIS limits" python3 -c "
import re,sys
t=open('$NEM',encoding='utf-8').read()
s=re.search(r'^short-desc=\"?(.*?)\"?$',t,re.M).group(1); d=re.search(r'^detailed-desc=\"?(.*?)\"?$',t,re.M).group(1)
sys.exit(0 if len(s)<=64 and len(d)<=256 else 1)"
# the words the public tree must not carry (hud-gate's sweep), over what ships besides the licence texts
# (the words are written in pieces so this test does not trip the same sweep itself)
PAT="dipo-""chain|chain-""step|step""2|private"" step|second"" step|private""/|screen-?re""sync|re""sync|persist\\.jmk|jmk\\.wi""fi|BUD""GET|brea""ker|skip=[01]|des""ign/"
# tools/porter/packs (6t): fp/ holds stock names and body hashes (the stock-name exemption is scoped to packs/*/fp); delta/ is our own code as porter's smali text (the classes src/ holds, which the sweep
# leaves out too) and ours.txt its class names: their identifiers (a class / field named after a time budget) match this case-blind sweep, not hud-gate's
check "word sweep" bash -c "! grep -rIiE '$PAT' '$U' --exclude=LICENSE --exclude-dir=LICENSES --exclude-dir=src --exclude-dir=fp --exclude='*.delta' --exclude=ours.txt --exclude=ours-c.txt --exclude=README.md | grep -q ."
# 0.8.3 nport-only: tools/porter is removed; tools/nport carries the pinned ARMv7 binary, rules/PACKS, rules/INDEX, rules/<pack>/*.jnp + ours.txt, rules/dex/*.dex, and AGPL source in src/nport
check "nport-only: tools/porter is removed (no porter.jar, no pcheck.jar, no porter/packs)" test ! -e "$U/tools/porter"
check "recipes2: the v2 recipes of lp/recipes2/order, byte for byte" bash -c "for r in \$(grep -v '^#' '$here/../recipes2/order'); do cmp -s '$here/../recipes2/'\$r.r2 '$U/tools/recipes2/'\$r.r2 || exit 1; done; [ \$(ls '$U/tools/recipes2' | wc -l) = \$(grep -vc '^#' '$here/../recipes2/order') ]"
check "nport: tools/nport/nport matches nport.sha256 and nport.md5, with AGPL LICENSE and src/nport" bash -c "[ \"\$(shasum -a 256 '$U/tools/nport/nport' | cut -c1-64)\" = \"\$(cut -c1-64 '$U/tools/nport/nport.sha256')\" ] && [ -f '$U/src/nport/Cargo.toml' ] && [ -f '$U/src/nport/src/main.rs' ] && grep -q 'GNU AFFERO GENERAL PUBLIC LICENSE' '$U/LICENSE'"
check "nport: 7 packs listed in rules/PACKS, each with *.jnp and ours.txt, and shared dex/*.dex" bash -c "[ \$(grep -c . '$U/tools/nport/rules/PACKS') = 7 ] && for p in \$(cut -d' ' -f1 '$U/tools/nport/rules/PACKS'); do [ -f '$U/tools/nport/rules/'\$p/ours.txt ] && ls '$U/tools/nport/rules/'\$p/*.jnp >/dev/null 2>&1 || exit 1; done && ls '$U/tools/nport/rules/dex/'*.dex >/dev/null 2>&1"
# the thin step of the built zip behaves as the source one (fake hud-ask: no table, no stock file)
cp "$U/tools/hud-step" "$WORK/hs.zip"; check "hud-step of the zip is the one of the tree" cmp -s "$WORK/hs.zip" "$here/../package/tools/hud-step"
# tools/legacy-codes (the odex codes of our legacy outputs) must be exactly what lp-ci/accept.json lists (lp/gen_legacy_codes.py)
check "tools/legacy-codes is the accept.json legacy list" python3 "$here/../gen_legacy_codes.py" --check
# NEMESIS Launch opens nothing of ours (only the MAP menu has an [app.N]); no launcher stub either (no "application" type)
check "NEMESIS.data has no [app.N] and no application type" bash -c "! grep -q '^\\[app\\.' '$U/NEMESIS.data' && grep -q '^types=service\$' '$U/NEMESIS.data'"
check "no in the zip" test ! -e "$U/bin/launch.sh"
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
