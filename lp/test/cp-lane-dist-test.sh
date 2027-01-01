#!/usr/bin/env bash
# HUD 1.0.6 (Issue #92): verify h41_wire.wire_cp_lane_dist_dipo on real HKMC_DiPO.bridge LeafiaGuide.smali,
# idempotency, smali -a 19 reassembly, lp-settings.sh hud_cp_ldist flag / preuninstall cleanup, and AA zero-touch.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
HUD="$(cd "$here/../.." && pwd)"
ROOT="$(cd "$HUD/../.." && pwd)"
MAIN="${JMK_MAIN_TREE:-/Users/jmk/dev/ioniq5-dev}"
JARS="$ROOT/tools/bin"; [ -f "$JARS/baksmali-2.5.2.jar" ] || JARS="$MAIN/tools/bin"
# The unpatched HKMC_DiPO.bridge donor of set h61 (rules/dex/1049a5fc9c86b7c4.dex until 1.0.5): read from git by its content, because every new set renames and wires its donors.
DEX_BLOB=9def3adebf4d0bf6b007643347b019b91f1afdcf
RULEDEX="$HUD/lp/package/tools/nport/rules/dex"
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1"; FAILN=$((FAILN + 1)); }

W="$(mktemp -d "${TMPDIR:-/tmp}/jmk-cpldist.XXXXXX")"; trap 'rm -rf "$W"' EXIT

# 1. Real LeafiaGuide.smali wire + idempotency + smali -a 19 assemble
DEX="$W/base.dex"
git -C "$ROOT" cat-file blob "$DEX_BLOB" > "$DEX" || { echo "FAIL  the unpatched donor $DEX_BLOB is not in git"; exit 1; }
java -jar "$JARS/baksmali-2.5.2.jar" d -a 19 "$DEX" -o "$W/sm" >/dev/null 2>&1 || { echo "FAIL  baksmali of the unpatched donor"; exit 1; }
python3 - "$HUD/src/tbt" "$W/sm" << 'PY'
import sys, pathlib
sys.path.insert(0, sys.argv[1])
import h41_wire
sm = pathlib.Path(sys.argv[2])
gf = sm / 'com/leafia/kr/LeafiaGuide.smali'
before = gf.read_text(encoding='utf-8')
assert 'Lcom/jmk/hud/Out;->cpLaneDistOn()Z' not in before, 'base dex unexpectedly already patched'
h41_wire.wire_cp_lane_dist_dipo(sm)
after1 = gf.read_text(encoding='utf-8')
assert 'Lcom/jmk/hud/Out;->cpLaneDistOn()Z' in after1, 'laneMeters missing cpLaneDistOn'
assert 'cond_jmk_cpldist_keep' in after1, 'laneMeters missing cond_jmk_cpldist_keep'
assert 'cond_jmk_cpldist_take' in after1, 'sent missing cond_jmk_cpldist_take'
assert 'sget-object v6, Lcom/leafia/kr/LeafiaGuide;->CP:Lcom/leafia/kr/LeafiaGuide$Pub;' in after1, 'sent missing CP check'
h41_wire.wire_cp_lane_dist_dipo(sm)
after2 = gf.read_text(encoding='utf-8')
assert after1 == after2, 'wire_cp_lane_dist_dipo is not idempotent'
PY
ok "wire_cp_lane_dist_dipo patches real LeafiaGuide.smali cleanly and is idempotent"

# 1b. The donors that ship: the HKMC_DiPO.bridge ones are wired (their LeafiaGuide asks Out.cpLaneDistOn once), wiring it again changes nothing.
# A donor that only defines cpLaneDistOn (HKMC_GPM: the same Out class) is not wired on purpose (AA untouched). Labels do not survive a dex: the call is what counts.
nwired=0; nother=0; badship=""
for d in "$RULEDEX"/*.dex; do
    grep -aq 'cpLaneDistOn' "$d" || continue
    rm -rf "$W/ship"; java -jar "$JARS/baksmali-2.5.2.jar" d -a 19 "$d" -o "$W/ship" >/dev/null 2>&1 || { badship="$badship $(basename "$d"):baksmali"; continue; }
    r="$(python3 - "$HUD/src/tbt" "$W/ship" << 'PY'
import sys, pathlib
sys.path.insert(0, sys.argv[1])
import h41_wire
sm = pathlib.Path(sys.argv[2]); gf = sm / 'com/leafia/kr/LeafiaGuide.smali'
C = 'Lcom/jmk/hud/Out;->cpLaneDistOn()Z'
a = gf.read_text(encoding='utf-8') if gf.exists() else ''
if C not in a: print('other')
else:
    h41_wire.wire_cp_lane_dist_dipo(sm)
    print('wired' if a.count(C) == 1 and a == gf.read_text(encoding='utf-8') else 'bad')
PY
)" || r=bad
    case "$r" in wired) nwired=$((nwired + 1));; other) nother=$((nother + 1));; *) badship="$badship $(basename "$d"):$r";; esac
done
if [ "$nwired" -gt 0 ] && [ -z "$badship" ]; then ok "the shipped donors carry the wiring ($nwired wired, $nother with the class only) and it is idempotent there"
else fail "shipped donors: $nwired wired, bad:$badship"; fi

mkdir -p "$W/only/com/leafia/kr"
cp "$W/sm/com/leafia/kr/LeafiaGuide"*.smali "$W/only/com/leafia/kr/"
if java -jar "$JARS/smali-2.5.2.jar" a -a 19 "$W/only" -o "$W/out.dex" >/dev/null 2>&1 && [ -s "$W/out.dex" ]; then
    ok "patched LeafiaGuide*.smali assembles with smali-2.5.2 -a 19"
else
    fail "patched LeafiaGuide*.smali failed smali -a 19 assembly"
fi

# 2. Verify wire_phone_gate_gpm does NOT touch CP laneMeters (AA 0-line change)
if python3 -c "
import pathlib
t = pathlib.Path('$HUD/src/tbt/h41_wire.py').read_text(encoding='utf-8')
i = t.index('def wire_phone_gate_gpm(')
e = t.index('def wire_phone_gate_dipo(')
assert 'cpLaneDistOn' not in t[i:e] and 'cpldist' not in t[i:e]
j = t.index('def wire_dipo(')
k = t.index('def wire_cp_scale(')
assert 'wire_cp_lane_dist_dipo(smali_dir)' in t[j:k]
"; then
    ok "wire_cp_lane_dist_dipo is wired in HKMC_DiPO.bridge ONLY (GPM/AA untouched)"
else
    fail "wiring scope check failed"
fi

# 3. Verify lp-settings.sh handles hud_cp_ldist (default OFF, =1 -> cpldist.on=1, preuninstall clears)
T="$W/car"
mkdir -p "$T/bin" "$T/data/property" "$T/data/nemesis/jmk-updates" "$T/data/nemesis/jmk-autoplay-hud" "$T/proc/sys/kernel/random"
echo "boot-cpldist-1" > "$T/proc/sys/kernel/random/boot_id"
cat > "$T/bin/getprop" << 'SH'
#!/bin/sh
f="$CAR_T/data/property/$1"
[ -f "$f" ] && cat "$f"
SH
cat > "$T/bin/setprop" << 'SH'
#!/bin/sh
echo "$1=$2" >> "$CAR_T/props"
if [ -n "$2" ]; then printf '%s' "$2" > "$CAR_T/data/property/$1"
else rm -f "$CAR_T/data/property/$1"
fi
SH
chmod +x "$T/bin/getprop" "$T/bin/setprop"

run_step_flags() {
    CAR_T="$T" PATH="$T/bin:$PATH" sh -c "
        R='$T'
        ID=jmk-autoplay-hud
        log() { :; }
        . '$HUD/lp/package/scripts/lp-settings.sh'
        step_flags
    "
}

run_clear() {
    CAR_T="$T" PATH="$T/bin:$PATH" sh -c "
        R='$T'
        ID=jmk-autoplay-hud
        log() { :; }
        . '$HUD/lp/package/scripts/lp-settings.sh'
        leafia_props_clear
    "
}

# 3a: absent -> empty
: > "$T/data/nemesis/jmk-updates/flags"
run_step_flags
if [ ! -e "$T/data/property/persist.gen5w.hud.cpldist.on" ]; then
    ok "lp-settings: hud_cp_ldist absent -> persist.gen5w.hud.cpldist.on empty (CP hide ON)"
else
    fail "lp-settings: expected cpldist.on absent by default"
fi

# 3b: hud_cp_ldist=1 -> persist.gen5w.hud.cpldist.on=1
printf 'hud_cp_ldist=1\n' > "$T/data/nemesis/jmk-updates/flags"
run_step_flags
if [ "$(cat "$T/data/property/persist.gen5w.hud.cpldist.on" 2>/dev/null)" = "1" ]; then
    ok "lp-settings: hud_cp_ldist=1 -> persist.gen5w.hud.cpldist.on=1 (revert switch)"
else
    fail "lp-settings: hud_cp_ldist=1 did not set persist.gen5w.hud.cpldist.on=1"
fi

# 3c: leafia_props_clear (preuninstall) clears persist.gen5w.hud.cpldist.on
run_clear
if [ ! -e "$T/data/property/persist.gen5w.hud.cpldist.on" ] && grep -qx 'persist.gen5w.hud.cpldist.on=' "$T/props"; then
    ok "lp-settings: leafia_props_clear clears persist.gen5w.hud.cpldist.on and removes /data/property file"
else
    fail "lp-settings: leafia_props_clear did not clear persist.gen5w.hud.cpldist.on"
fi

echo "cp-lane-dist-test: $PASS passed, $FAILN failed"
[ "$FAILN" -eq 0 ]
