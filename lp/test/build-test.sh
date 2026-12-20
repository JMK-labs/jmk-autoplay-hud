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
U=$WORK/u; mkdir -p "$U"; (cd "$U" && unzip -q "$ZIP")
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
check "depends has the LivePatch version, AutoPlay 1.4.2 or newer, no MAP menu 3.7.3 or older (0.6.4: the P question) and the three refusals" grep -q '^depends="jmk-autoplay@>=1.4.2,usb-handler@>=1.17.1,!jmk-map-menu@<=3.7.3,!danpung,!enhanced.projection,!wireless.carplay.aa"' "$NEM"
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
check "word sweep" bash -c "! grep -rIiE '$PAT' '$U' --exclude=LICENSE --exclude-dir=LICENSES --exclude-dir=src --exclude-dir=fp --exclude='*.delta' --exclude=ours.txt --exclude=README.md | grep -q ."
# the porter path (6t): the pinned porter and its source, PortCheck, the packs (no override file, no stock or result code in the meta), the index
check "porter: tools/porter/porter.jar has the sha256 of tools/porter/porter.sha256 (no md5 pin)" bash -c "[ \"\$(shasum -a 256 '$U/tools/porter/porter.jar' | cut -c1-64)\" = \"\$(cat '$U/tools/porter/porter.sha256')\" ] && [ ! -e '$U/tools/porter/porter.md5' ]"
check "recipes2: the v2 recipes of lp/recipes2/order, byte for byte" bash -c "for r in \$(grep -v '^#' '$here/../recipes2/order'); do cmp -s '$here/../recipes2/'\$r.r2 '$U/tools/recipes2/'\$r.r2 || exit 1; done; [ \$(ls '$U/tools/recipes2' | wc -l) = \$(grep -vc '^#' '$here/../recipes2/order') ]"
check "porter: its AGPL source rides along (NOTICE, porter/*.java; the licence is the zip's LICENSE, AGPL-3.0)" bash -c "[ -f '$U/tools/porter/src/NOTICE' ] && [ \$(ls '$U/tools/porter/src/porter/'*.java | wc -l) -ge 13 ] && grep -q 'GNU AFFERO GENERAL PUBLIC LICENSE' '$U/LICENSE'"
check "porter: pcheck.jar is there" test -s "$U/tools/porter/pcheck.jar"
check "porter: 7 packs listed in packs/INDEX, each with jmk.meta, fp, delta, ref" bash -c "[ \$(grep -c . '$U/tools/porter/packs/INDEX') = 7 ] && for p in \$(cut -d' ' -f1 '$U/tools/porter/packs/INDEX'); do a=\${p%%.*}; for f in jmk.meta fp/\$a.zip fp/\$a.ids delta/\$a.delta ref/\$a.res; do [ -f '$U/tools/porter/packs/'\$p/\$f ] || exit 1; done; done"
check "porter: no override file in any pack (they carry stock bodies)" bash -c "! find '$U/tools/porter/packs' -path '*/overrides/*' -type f | grep -q ."
check "porter: no stock or result code in a pack's meta (the codes stay in AutoPlay's table)" bash -c "! grep -rqE 'code=|[0-9a-f]{32}' '$U/tools/porter/packs/'*/jmk.meta '$U/tools/porter/packs/'*/fam/*/jmk.meta 2>/dev/null"
# 0.6.2 code families (6t): fam/<name>/ of a pack holds the same files (fp/ there is the same kind of stock names and body hashes), its jmk.meta says family=<name>; only Iap2 has them
check "porter: code families: Iap2ServerApp.tbt and .bridge have fam/v040 with jmk.meta (family=v040), fp, delta, ref, ours.txt; no other pack has fam/" bash -c "for p in Iap2ServerApp.tbt Iap2ServerApp.bridge; do d='$U/tools/porter/packs/'\$p/fam/v040; for f in jmk.meta ours.txt fp/Iap2ServerApp.zip fp/Iap2ServerApp.ids delta/Iap2ServerApp.delta ref/Iap2ServerApp.res; do [ -f \$d/\$f ] || exit 1; done; grep -qx family=v040 \$d/jmk.meta || exit 1; done; [ \$(ls -d '$U/tools/porter/packs/'*/fam 2>/dev/null | wc -l) = 2 ]"
# the thin step of the built zip behaves as the source one (fake hud-ask: no table, no stock file)
cp "$U/tools/hud-step" "$WORK/hs.zip"; check "hud-step of the zip is the one of the tree" cmp -s "$WORK/hs.zip" "$here/../package/tools/hud-step"
# tools/legacy-codes (the odex codes of our legacy outputs) must be exactly what lp-ci/accept.json lists (lp/gen_legacy_codes.py)
check "tools/legacy-codes is the accept.json legacy list" python3 "$here/../gen_legacy_codes.py" --check
# NEMESIS Launch opens nothing of ours (only the MAP menu has an [app.N]); no launcher stub either (no "application" type)
check "NEMESIS.data has no [app.N] and no application type" bash -c "! grep -q '^\\[app\\.' '$U/NEMESIS.data' && grep -q '^types=service\$' '$U/NEMESIS.data'"
check "no in the zip" test ! -e "$U/bin/launch.sh"
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
