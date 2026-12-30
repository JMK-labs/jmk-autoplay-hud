#!/usr/bin/env bash
# tools/hud-step, the 0.8.3 nport-only dex porter path (PROCESS-FLOWS 6t "2c. nport"):
# hud-ask's plan says do=port pack=<pack>; the step runs tools/nport/nport (ARMv7 static Rust binary, default ON; hud_nport=0 is the kill-switch),
# calls `nport check deps`, `nport port`, packs classes.dex via lpatch zipadd, runs dexopt, and checks the odex via hud-ask odexcheck (strict rules/<pack>/ours.txt
# + optional rules/<pack>/unverified.txt). Zero dalvikvm/porter.jar/pcheck.jar calls. Every failure is exit 10 with nothing in <out>.
# Run with sh and mksh (JMK_SH).
here="$(cd "$(dirname "$0")" && pwd)"; PK="$here/../package"
if [ -n "${JMK_SH:-}" ] && ! command -v "$JMK_SH" >/dev/null 2>&1; then echo "FAIL  JMK_SH=$JMK_SH is not installed: this suite must run under it"; echo "---- 0 passed, 1 failed"; exit 1; fi
echo "shell under test: ${JMK_SH:-sh} ($(command -v "${JMK_SH:-sh}"))"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hsport-test.XXXXXX"); trap 'rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
sum() { command md5 -r "$1" 2>/dev/null | { read -r a b; echo "$a"; } || md5sum "$1" | { read -r a b; echo "$a"; }; }

R=$WORK/car; TL=$R/data/nemesis/apps/jmk-autoplay-hud/tools; AP=$R/data/nemesis/apps/jmk-autoplay
mkdir -p "$R/data/local/tmp/jmk-map-menu/outbox" "$TL/p" "$AP/bin" "$R/system/bin" "$R/system/framework" "$R/data/local/tmp"
cp "$PK/tools/hud-step" "$PK/tools/port-report.sh" "$PK/tools/flag-off.sh" "$TL/"; printf '[nemesis]\npackage-version=9.9.9\n' > "$TL/../NEMESIS.data"
BOX=$R/data/local/tmp/jmk-map-menu/outbox
echo h52 > "$TL/p/set"; echo "patch" > "$TL/p/aaaaaaaaaaaa"

cat > "$WORK/lpatch" <<'L'
#!/bin/sh
case "$1" in
    delta) cp "$3" "$4"; echo "+${2##*/}" >> "$4" ;;
    zipadd) cat "$2" "$3" > "$4" ;;
esac
L
cat > "$R/system/bin/dexopt" <<'D'
#!/bin/bash
[ "$1" = --preopt ] || exit 0
case "$DEXOPT_MODE" in fail) exit 1 ;; esac
grep -q NPORT-DEXOPT-FAIL "$2" 2>/dev/null && exit 1
{ printf 'dey\n036\0'; cat "$2"; head -c 200 /dev/zero; } > "$3"; exit 0
D
# dalvikvm MUST NEVER be called by 0.8.3 nport-only path
cat > "$R/system/bin/dalvikvm" <<'V'
#!/bin/bash
echo "VM_CALLED:$*" >> "$FAKE_VM_LOG"
exit 99
V
cat > "$AP/bin/hud-ask" <<'H'
#!/bin/sh
echo "$@" >> "$FAKE_LOG"
verb=$1; shift; set=$1; shift; mode=$1; name=$2; in=$3; out=$4; work=
case "$verb" in
    portok) case "$FAKE_PORTOK" in slow) echo $$ > "${FAKE_LOG%/*}/ask.pid"; sleep 4; echo "portok=yes"; exit 0 ;; running) echo "port mark: $mode running"; echo "portok=no why=running (another run of this boot holds the mark)"; exit 10 ;; interrupted) echo "port mark: $mode interrupted"; echo "portok=no why=interrupted (a port of this stock did not end before a boot)"; exit 10 ;; no) echo "port switch: $mode off:list"; echo "portok=no why=switched off by the server (list)"; exit 10 ;; esac; echo "portok=yes"; exit 0 ;;
    odexcheck) echo "odexcheck-args $set $*" >> "$FAKE_LOG"; grep -q NPORT-ODEX-MISS "$mode" 2>/dev/null && { echo "odex=miss why=the nport marker class is not preverified"; exit 10; }; case "$FAKE_VERIFY" in fail) echo "odex=miss why=our class Lcom/jmk/hud/X; is not preverified"; exit 10 ;; esac; echo "odex=ok"; exit 0 ;;
    portrec) case "$FAKE_PORTREC" in mute) exit 71 ;; slow) sleep 1.5 ;; esac; echo "portrec=ok"; exit 0 ;;
    ports) case "$FAKE_PORTS" in off) echo "port libx.so mounted=1 state=applied sw=off:list"; echo "ports=off:HKMC_GPM.odex,libx.so"; exit 13 ;; esac; echo "ports=ok"; exit 0 ;;
    port) case "$FAKE_SOPORT" in pass) echo "do=pass why=no recipe applies to $name"; exit 10 ;; refuse) echo "do=refuse why=could not write x (No space left)"; exit 1 ;; norecipe) echo "do=refuse why=the recipe x.r2 is not in the add-on's tools"; exit 1 ;; mute) exit 71 ;; esac
          echo "SO" > "$out"; echo "port ok $name x size=3 md5=y"; echo "do=written"; exit 0 ;;
esac
while [ $# -gt 0 ]; do [ "$1" = --work ] && work=$2; shift; done
case "$mode" in lib|recipes) echo "port switch: $name on"; echo "port=x"; echo "want=none"; echo do=port; exit 0 ;; esac
case "$FAKE_MODE" in slowplan) sleep 20 ;; esac
echo "APK" > "$work/stock.apk"
case "$FAKE_MODE" in
    table) echo "DEX" > "$work/d.$name"; echo "profile=xx part=${FAKE_PART:-p_tbt}"; echo "delta=aaaaaaaaaaaa"; echo "want=$FAKE_WANT"; echo "dex=$work/d.$name"; echo "apk=$work/stock.apk"; echo do=build; exit 0 ;;
    strange) echo "apk=$work/stock.apk"; echo do=whatever; exit 0 ;;
    nopack) echo "apk=$work/stock.apk"; echo do=port; exit 0 ;;
esac
[ -z "$FAKE_DEX" ] || { echo "THE CODE" > "$work/d.$name"; echo "dex=$work/d.$name"; }   # as the real plan: the dex taken out of the stock odex
echo "choose profile=none (the stock code is in no table line)"; [ -z "$FAKE_CTX" ] || echo "ctx=$FAKE_CTX"; echo "pack=${FAKE_PACK:-HKMC_GPM}"; echo "part=${FAKE_PART:-partA}"; [ -z "$FAKE_WANT" ] || echo "want=$FAKE_WANT"; echo "apk=$work/stock.apk"; echo do=port; exit 0
H
chmod +x "$WORK/lpatch" "$R/system/bin/dexopt" "$R/system/bin/dalvikvm" "$AP/bin/hud-ask" "$TL/hud-step"
printf 'md5() { command md5 -r "$1" 2>/dev/null; }\ngetprop() { [ "$1" = ro.build.product ] && echo TESTCAR.KOR.0000.V040.001.261103; }\n' > "$WORK/shims"
echo "STOCK ODEX" > "$WORK/in.odex"
LOGF=$R/data/nemesis/livepatch-jmk-autoplay-hud.log
PF=$R/data/nemesis/jmk-autoplay-hud.ports
KD=$R/data/nemesis/jmk-autoplay-hud/keep
FLAGS=$R/data/nemesis/jmk-updates/flags
FOVR=$R/data/nemesis/jmk-autoplay-hud/flags-override
mkdir -p "${FLAGS%/*}" "${FOVR%/*}"
NT=$TL/nport

nport_pkg() {
    rm -rf "${NT:?}"
    mkdir -p "$NT/rules/HKMC_GPM" "$NT/rules/UNV" "$NT/rules/dex"
    cat > "$NT/nport" <<'N'
#!/bin/bash
if [ "$1" = check ] && [ "$2" = deps ]; then
    case "$FAKE_DEPS" in hang) exec sleep 30 ;; esac
    echo "nport-check: deps 1234abcd5678"
    exit 0
fi
echo "$*" >> "$FAKE_NPORT_LOG"
[ "$1" = port ] && [ $# = 6 ] || { echo "nport usage" >&2; exit 1; }
app=$3 out=$5 rep=$6; a=${app##*/}; a=${a%.odex}
echo $$ > "${FAKE_NPORT_LOG%/*}/nport.pid"
case "$FAKE_NPORT" in
    cant) echo "nport app=$a result=10 rss_kb=1 reason=none of 2 rule files fits this app" >&2; exit 10 ;;
    err) echo "nport app=$a result=1 rss_kb=1 reason=the output cannot be written" >&2; exit 1 ;;
    crash) exit 134 ;;
    hang) exec sleep 30 ;;
    nodex) printf '{\n "head": 0,\n "ctx": 0\n}\n' > "$rep"; exit 0 ;;
    notdex) printf 'garbage' > "$out"; printf '{\n "head": 0,\n "ctx": 0\n}\n' > "$rep"; exit 0 ;;
esac
[ -L "$app" ] && [ -f "$app" ] || { echo "nport app=$a result=1 rss_kb=1 reason=the app is not given as <App>.odex" >&2; exit 1; }
m=NPORTDEX; case "$FAKE_NPORT" in dexoptfail) m=NPORT-DEXOPT-FAIL ;; odexmiss) m=NPORT-ODEX-MISS ;; esac
printf '{\n "engine": "nport",\n "pack": "p",\n "app": "%s",\n "rules": "%s",\n "rules_file": "a-0123456789ab.jnp",\n "merged": 1,\n "head": %s,\n "ctx": %s,\n "pins": 3\n}\n' \
    "$a" 89abcdef0123456789abcdef0123456789abcdef0123456789abcdef01234567 "${FAKE_NHEAD:-0}" "${FAKE_NCTX:-0}" > "$rep"
{ printf 'dex\n035\0'; printf '%s' "$m"; printf 'Y%.0s' $(seq 1 300); } > "$out"
echo "nport app=$a rules=a-0123456789ab.jnp dex=deadbeef parse_ms=1 hier_ms=1 deodex_ms=1 port_ms=1 write_ms=1 rss_kb=900 restored=0 pins=3 merged=1 added=0 new_classes=1" >&2
exit 0
N
    chmod 0644 "$NT/nport"
    sum "$NT/nport" > "$NT/nport.md5"
    echo "0f1e2d3c4b5a69788796a5b4c3d2e1f00f1e2d3c4b5a69788796a5b4c3d2e1f0  nport" > "$NT/nport.sha256"
    echo JNP2 > "$NT/rules/HKMC_GPM/a-0123456789ab.jnp"
    printf '# ours\nLcom/jmk/hud/X;\n' > "$NT/rules/HKMC_GPM/ours.txt"
    echo JNP2 > "$NT/rules/UNV/a-0123456789ab.jnp"
    printf '# ours\nLcom/jmk/hud/X;\n' > "$NT/rules/UNV/ours.txt"
    printf 'Lcom/jmk/hud/X;\nLcom/jmk/hud/Y;\n' > "$NT/rules/UNV/unverified.txt"
    printf '0000000000000000000000000000000000000000000000000000000000000000 5 HKMC_GPM/a-0123456789ab.jnp\n' > "$NT/rules/INDEX"
    printf 'HKMC_GPM 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef\nUNV 1111111111111111111111111111111111111111111111111111111111111111\n' > "$NT/rules/PACKS"
}

ENGN='nport+89abcdef:0f1e2d3c'

run() {
    rm -f "$WORK/out"; : > "$WORK/fake.log"; : > "$WORK/vm.log"; : > "$WORK/nport.log"; rm -f "$LOGF"
    OUT=$(env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=2 JMK_HUD_ASK_GUARD2=${G2:-3} \
        FAKE_LOG=$WORK/fake.log FAKE_VM_LOG=$WORK/vm.log FAKE_MODE="${FAKE_MODE:-}" FAKE_WANT="${FAKE_WANT:-}" FAKE_PACK="${FAKE_PACK:-}" \
        FAKE_VERIFY="${FAKE_VERIFY:-}" FAKE_SOPORT="${FAKE_SOPORT:-}" FAKE_PORTS="${FAKE_PORTS:-}" FAKE_PORTOK="${FAKE_PORTOK:-}" \
        FAKE_PORTREC="${FAKE_PORTREC:-}" FAKE_CTX="${FAKE_CTX:-}" FAKE_NCTX="${FAKE_NCTX:-}" FAKE_NHEAD="${FAKE_NHEAD:-}" \
        FAKE_PART="${FAKE_PART:-}" FAKE_DEPS="${FAKE_DEPS:-}" JMK_NPORT_DEPS_WALL="${DGUARD:-15}" \
        FAKE_CPSCALE_APPLY="${FAKE_CPSCALE_APPLY:-}" FAKE_CPSCALE_VERIFY="${FAKE_CPSCALE_VERIFY:-}" \
        DEXOPT_MODE="${DEXOPT_MODE:-}" FAKE_NPORT="${FAKE_NPORT:-}" FAKE_NPORT_LOG=$WORK/nport.log \
        JMK_NPORT_GUARD=${NGUARD:-60} JMK_NPORT_WALL=${NWALL:-120} ${RUNSH:-${JMK_SH:-sh}} "$TL/hud-step" "$1" "$2" "$WORK/in.odex" "$WORK/out" 2>&1); RC=$?
}
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }
runbg() {
    rm -f "$WORK/out" "$WORK/nport.pid" "$WORK/ask.pid"; : > "$WORK/fake.log"; : > "$WORK/vm.log"; : > "$WORK/nport.log"; rm -f "$LOGF"
    env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=2 JMK_HUD_ASK_GUARD2=${G2:-3} \
        FAKE_LOG=$WORK/fake.log FAKE_VM_LOG=$WORK/vm.log FAKE_MODE="${FAKE_MODE:-}" FAKE_PORTOK="${FAKE_PORTOK:-}" FAKE_PORTREC="${FAKE_PORTREC:-}" \
        FAKE_NPORT="${FAKE_NPORT:-}" FAKE_NPORT_LOG=$WORK/nport.log JMK_NPORT_GUARD=${NGUARD:-60} JMK_NPORT_WALL=${NWALL:-120} \
        ${JMK_SH:-sh} "$TL/hud-step" odex "$1" "$WORK/in.odex" "$WORK/out" > "$WORK/bg.out" 2>&1 &
    HP=$!
}
waitfor() {
    local i=0; while ! grep -qE "$1" "$WORK/fake.log" 2>/dev/null && [ $i -lt 120 ]; do sleep 0.5; i=$((i + 1)); done
}

# ---- 1. Default ON (no flags file): nport ports directly, zero dalvikvm calls
nport_pkg; rm -rf "${KD:?}" "$PF" "$FLAGS" "$FOVR" "$BOX"/*
run odex HKMC_GPM
NW=$(grep -o 'jmk-hud-step\.[0-9]*' "$WORK/nport.log" | head -1)
IN8=$(sum "$WORK/in.odex" | cut -c1-8); INM=$(sum "$WORK/in.odex")
check "0.8.3 default ON (no flags): exit 0, nport dex written, ZERO dalvikvm calls" \
    bash -c "[ $RC = 0 ] && grep -q NPORTDEX '$WORK/out' && [ ! -s '$WORK/vm.log' ]"
check "  nport ran once with port <rules/HKMC_GPM> <work>/n/HKMC_GPM.odex <root>/system/framework <work>/classes.dex <work>/nport.json" \
    bash -c "[ \$(grep -c . '$WORK/nport.log') = 1 ] && grep -qx 'port $NT/rules/HKMC_GPM $R/data/local/tmp/$NW/n/HKMC_GPM.odex $R/system/framework $R/data/local/tmp/$NW/classes.dex $R/data/local/tmp/$NW/nport.json' '$WORK/nport.log'"
check "  log names nport path, nport ported, built by nport, deps=1234abcd5678 (from nport check deps)" \
    bash -c "grep -q 'nport path: HKMC_GPM with pack HKMC_GPM' '$LOGF' && grep -q 'nport ported HKMC_GPM in [0-9]* s (rules 89abcdef, head-insert 0, context-hunk 0; no VM)' '$LOGF' && grep -q 'built HKMC_GPM.odex by nport (pack HKMC_GPM, odexcheck ok, code ' '$LOGF'"
check "  .ports record has n (not mounted), pack sha from rules/PACKS, eng=$ENGN, deps=1234abcd5678" \
    grep -qE "^HKMC_GPM 0 HKMC_GPM [0-9]+ n $INM [0-9a-f]{32} h52 partA odex fam=base ctx=on key=0123456789abcdef[0-9a-f]* fw=TESTCAR.KOR.0000.V040.001.261103 eng=nport\+89abcdef:0f1e2d3c deps=1234abcd5678\$" "$PF"
check "  odexcheck got strict rules/HKMC_GPM/ours.txt (no --allow, no --ours-unverified)" \
    bash -c "grep -qx 'odexcheck-args $WORK/in.odex $WORK/out --ours $NT/rules/HKMC_GPM/ours.txt' '$WORK/fake.log'"
check "  portok and portrec called with --engine $ENGN and --result $WORK/out and nport=<s>" \
    bash -c "grep -q '^portok h52 HKMC_GPM --in [0-9a-f]\{32\} --recipe HKMC_GPM --work' '$WORK/fake.log' && grep -q '^portrec h52 HKMC_GPM 0 .*--engine $ENGN --odex $WORK/in.odex --mode odex fam=base ctx=on nport=[0-9]* --result $WORK/out' '$WORK/fake.log'"

# ---- 2. Unverified classes from rules/<pack>/unverified.txt
rm -rf "${KD:?}"
FAKE_PACK=UNV run odex HKMC_GPM
check "pack with rules/<pack>/unverified.txt: odexcheck gets --ours-unverified" \
    bash -c "[ $RC = 0 ] && grep -q 'odexcheck-args $WORK/in.odex $WORK/out --ours $NT/rules/UNV/ours.txt --ours-unverified ' '$WORK/fake.log' && ! grep -q -- '--allow' '$WORK/fake.log'"

# ---- 3. Head/ctx report counts and portrec=mute fallback report
rm -rf "${KD:?}" "$BOX"/* "$R/data/nemesis/jmk-autoplay-hud.reported"
FAKE_NHEAD=1 FAKE_NCTX=2 FAKE_PORTREC=mute run odex HKMC_GPM
RJ=$BOX/jmk-autoplay-hud-install-port-hkmc-gpm-0-$IN8.json
check "report counts (head 1, ctx 2) -> mode odex-h1-c2 and portrec=mute writes fallback report" \
    bash -c "[ $RC = 0 ] && grep -q 'head-insert 1, context-hunk 2' '$LOGF' && grep -q 'mode=odex-h1-c2 ' '$RJ' && grep -q 'eng=$ENGN deps=1234abcd5678' '$RJ'"

# ---- 4. Kill-switch OFF (hud_nport=0 in flags or flags-override)
rm -rf "${KD:?}"
printf '# jmk flags seq=1\nhud_nport=0\n' > "$FLAGS"
run odex HKMC_GPM
check "kill-switch hud_nport=0 in flags: exit 10 (pass-through), nport never runs, no out" \
    bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && [ ! -s '$WORK/nport.log' ] && [ ! -s '$WORK/vm.log' ]"
printf '# jmk flags seq=1\nhud_nport=1\n' > "$FLAGS"; echo hud_nport=0 > "$FOVR"
run odex HKMC_GPM
check "kill-switch hud_nport=0 in flags-override beats flags=1: exit 10, nport never runs" \
    bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && [ ! -s '$WORK/nport.log' ]"
rm -f "$FLAGS" "$FOVR"

# ---- 5. Keep slot (keep/nport): reuse, rules/INDEX invalidation, tamper, odexcheck fail
rm -rf "${KD:?}"
run odex HKMC_GPM; NOD=$(sum "$WORK/out")
check "keep (nport): 1st run ports and saves keep/nport/HKMC_GPM.key + .odex" \
    bash -c "[ $RC = 0 ] && [ \$(grep -c . '$WORK/nport.log') = 1 ] && [ -s '$KD/nport/HKMC_GPM.key' ] && [ -s '$KD/nport/HKMC_GPM.odex' ]"
run odex HKMC_GPM
check "keep (nport): 2nd run reuses kept odex: nport NOT run, portok + odexcheck run, same odex" \
    bash -c "[ $RC = 0 ] && [ ! -s '$WORK/nport.log' ] && [ \"\$(md5 -r '$WORK/out' | cut -c1-32)\" = '$NOD' ] && grep -q 'keep (nport): HKMC_GPM uses its result kept' '$LOGF' && grep -q '^portok ' '$WORK/fake.log' && grep -q '^odexcheck-args' '$WORK/fake.log'"
# Changing rules/INDEX (e.g. a shared dex changed) MUST invalidate keep!
echo "1111111111111111111111111111111111111111111111111111111111111111 5 dex/abc.dex" >> "$NT/rules/INDEX"
run odex HKMC_GPM
check "keep (nport): changed rules/INDEX (shared dex update) invalidates keep and re-ports" \
    bash -c "[ $RC = 0 ] && [ \$(grep -c . '$WORK/nport.log') = 1 ] && grep -q 'keep (nport): the kept HKMC_GPM was made from other inputs' '$LOGF'"
printf 'x' >> "$KD/nport/HKMC_GPM.odex"
run odex HKMC_GPM
check "keep (nport): tampered kept odex (md5 mismatch) is dropped and re-ported" \
    bash -c "[ $RC = 0 ] && [ \$(grep -c . '$WORK/nport.log') = 1 ] && grep -q 'not the file that was kept (md5)' '$LOGF'"
FAKE_VERIFY=fail run odex HKMC_GPM
check "keep (nport): kept odex fails odexcheck now -> dropped, re-ported, fails -> exit 10, nothing kept" \
    bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && [ ! -e '$KD/nport/HKMC_GPM.key' ] && [ ! -e '$KD/nport/HKMC_GPM.odex' ]"

# ---- 6. Every nport failure mode -> safe pass-through (exit 10, nothing in out, portrec 10)
for f in cant err crash hang wall nodex notdex dexoptfail odexmiss; do
    ff=$f; ng=2; nw=120; [ $f = wall ] && { ff=hang; ng=60; nw=3; }
    rm -rf "${KD:?}" "$WORK/nport.pid"
    NGUARD=$ng NWALL=$nw FAKE_NPORT=$ff run odex HKMC_GPM
    case $f in cant) nw=exit10 ;; err) nw=exit1 ;; crash) nw=exit134 ;; hang) nw=nocpu ;; wall) nw=wall ;; nodex) nw=nodex ;; notdex) nw=notdex ;; dexoptfail) nw=dexopt ;; odexmiss) nw=odexcheck ;; esac
    NP=$(cat "$WORK/nport.pid" 2>/dev/null)
    if [ "$RC" = 10 ] && [ ! -e "$WORK/out" ] && [ ! -s "$WORK/vm.log" ] && grep '^portrec ' "$WORK/fake.log" | grep -qE -- " HKMC_GPM 10 .* nport=[0-9-]+:$nw( |\$)" && { [ -z "$NP" ] || ! kill -0 "$NP" 2>/dev/null; }; then
        ok "nport failure ($f): safe pass-through (exit 10, no out, portrec nport=<s>:$nw, no VM)"
    else
        fail "nport failure ($f)" "rc=$RC out=$([ -e "$WORK/out" ] && echo yes || echo no) portrec=$(grep '^portrec ' "$WORK/fake.log" | tail -1)"
    fi
done

# ---- 7. Preconditions & refusal guards (ctx=off, bad pack, missing binary/rules/ours/pin, portok)
FAKE_CTX=off run odex HKMC_GPM; check "ctx=off: exit 10, nport not run" bash -c "[ $RC = 10 ] && [ ! -s '$WORK/nport.log' ]"
FAKE_PACK=../x run odex HKMC_GPM; check "pack with path: exit 10" test $RC = 10 -a ! -e "$WORK/out"
FAKE_MODE=nopack run odex HKMC_GPM; check "do=port with no pack: exit 10" test $RC = 10 -a ! -e "$WORK/out"
FAKE_PORTOK=no run odex HKMC_GPM; check "portok=no: exit 10, nport not run" bash -c "[ $RC = 10 ] && [ ! -s '$WORK/nport.log' ]"
FAKE_PORTOK=interrupted run odex HKMC_GPM; check "portok=interrupted: exit 10, nport not run" bash -c "[ $RC = 10 ] && [ ! -s '$WORK/nport.log' ]"
cp "$PF" "$WORK/ports.before"; FAKE_PORTOK=running run odex HKMC_GPM
check "portok=running: exit 10, NO portrec and NO .ports change" bash -c "[ $RC = 10 ] && ! grep -q '^portrec ' '$WORK/fake.log' && cmp -s '$PF' '$WORK/ports.before'"
mv "$NT/rules/HKMC_GPM/ours.txt" "$WORK/ours.keep"; run odex HKMC_GPM
check "missing rules/<pack>/ours.txt: exit 10, nport not run" bash -c "[ $RC = 10 ] && [ ! -s '$WORK/nport.log' ]"
mv "$WORK/ours.keep" "$NT/rules/HKMC_GPM/ours.txt"
echo 00000000000000000000000000000000 > "$NT/nport.md5"; run odex HKMC_GPM
check "wrong nport.md5 pin: exit 10, nport not run" bash -c "[ $RC = 10 ] && [ ! -s '$WORK/nport.log' ]"
sum "$NT/nport" > "$NT/nport.md5"

# ---- 8. Signals: TERM during nport, TERM during portok, TERM during plan
rm -rf "${KD:?}"
FAKE_NPORT=hang runbg HKMC_GPM
i=0; while [ ! -s "$WORK/nport.pid" ] && [ $i -lt 120 ]; do sleep 0.5; i=$((i + 1)); done; sleep 0.5; NP=$(cat "$WORK/nport.pid" 2>/dev/null)
kill -TERM "$HP"; wait "$HP"; RC=$?; sleep 0.5
check "TERM while nport runs: exit 10, nport killed, one portrec 10 'stopped by signal TERM'" \
    bash -c "[ $RC = 10 ] && [ -n '$NP' ] && ! kill -0 '$NP' 2>/dev/null && [ \$(grep -c '^portrec ' '$WORK/fake.log') = 1 ] && grep '^portrec ' '$WORK/fake.log' | grep -q ' HKMC_GPM 10 .*--why stopped by signal TERM'"

cp "$PF" "$WORK/ports.before"
FAKE_PORTOK=slow runbg HKMC_GPM; waitfor '^portok '; sleep 0.5; AP=$(cat "$WORK/ask.pid" 2>/dev/null); kill -TERM "$HP"; wait "$HP"; RC=$?; sleep 0.5
check "TERM while portok runs: exit 10, hud-ask killed, one portrec 10, .ports unchanged" \
    bash -c "[ $RC = 10 ] && [ -n '$AP' ] && ! kill -0 '$AP' 2>/dev/null && [ \$(grep -c '^portrec ' '$WORK/fake.log') = 1 ] && cmp -s '$PF' '$WORK/ports.before'"

# the plan stays open for 20 s (the second try's limit is 30 s): until 12-24 it was 1.5 s, and a TERM 0.5 s late met portok
G2=30 FAKE_MODE=slowplan runbg HKMC_GPM; waitfor '^plan '; sleep 0.5; kill -TERM "$HP"; wait "$HP"; RC=$?
check "TERM before portok (during plan): exit 1, no portok/portrec, work dir cleaned" \
    bash -c "[ $RC = 1 ] && ! grep -qE '^(portok|portrec) ' '$WORK/fake.log' && [ ! -d '$R/data/local/tmp/jmk-hud-step.$HP' ]"

# ---- 9. Table plan, lib/recipes so_port, ports, unknown do=
printf 'DEX\n+aaaaaaaaaaaa\n' > "$WORK/exp.dex"
FAKE_MODE=table FAKE_WANT=$(sum "$WORK/exp.dex") run odex HKMC_GPM
check "table plan (do=build): exit 0, nport never run, no VM" bash -c "[ $RC = 0 ] && [ -s '$WORK/out' ] && [ ! -s '$WORK/nport.log' ] && [ ! -s '$WORK/vm.log' ]"
FAKE_MODE=strange run odex HKMC_GPM; check "unknown do=whatever: exit 10, nothing written" test $RC = 10 -a ! -e "$WORK/out"
run lib libx.so; check "lib do=port: hud-ask port writes out (0)" test $RC = 0 -a -s "$WORK/out"
FAKE_SOPORT=pass run lib libx.so; check "lib port pass: exit 10" test $RC = 10 -a ! -e "$WORK/out"
FAKE_SOPORT=refuse run lib libx.so; check "lib port refuse: stock for now (10), a mark (batch audit 12-24 C3)" test $RC = 10 -a ! -e "$WORK/out" -a -f "$R/data/nemesis/jmk-autoplay-hud/no-answer/libx.so"
rm -f "$R/data/nemesis/jmk-autoplay-hud/no-answer/libx.so"; FAKE_SOPORT=norecipe run lib libx.so; check "lib port: a recipe this package does not carry whole: a refusal (1), no mark" test $RC = 1 -a ! -e "$R/data/nemesis/jmk-autoplay-hud/no-answer/libx.so"
FAKE_SOPORT=refuse run recipes libiap2session.so; check "lane library refuse: pass-through (10)" test $RC = 10 -a ! -e "$WORK/out"

# ---- 10. Audit #3, #5, #7, #11, #12 regression tests
# #5: 1-byte output verification (want= match passes; mismatch fails with nport=<s>:want; kept mismatch re-ports)
rm -rf "${KD:?}" "$R/data/nemesis/jmk-autoplay-hud/bridge-off"
{ printf 'dex\n035\0'; printf 'NPORTDEX'; printf 'Y%.0s' $(seq 1 300); } > "$WORK/nport-good.dex"
GOOD_WANT=$(sum "$WORK/nport-good.dex")
BAD_WANT="ffffffffffffffffffffffffffffffff"
FAKE_WANT="$GOOD_WANT" run odex HKMC_GPM
check "audit #5: want= matches nport output dex md5 -> exit 0" bash -c "[ $RC = 0 ] && [ -s '$WORK/out' ]"
FAKE_WANT="$BAD_WANT" run odex HKMC_GPM
check "audit #5: want= mismatch (1-byte error) -> exit 10, no out, portrec nport=<s>:want" \
    bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && grep '^portrec ' '$WORK/fake.log' | grep -qE -- ' HKMC_GPM 10 .* nport=[0-9-]+:want( |\$)'"

# #7, turned round by the batch audit 12-24 #4: an unreadable or damaged list is not "off": built, as without a list (a pass is the stock file: the car would lose its HUD), logged and reported
rm -f "$FLAGS" "$FOVR" "$BOX"/* "$R/data/nemesis/jmk-autoplay-hud.reported"
printf '# jmk flags seq=1\nhud_nport=1\n' > "$FLAGS"; chmod 000 "$FLAGS"
run odex HKMC_GPM
chmod 0644 "$FLAGS"; rm -f "$FLAGS"
check "#7: an unreadable list: built (exit 0), the warning logged" \
    bash -c "[ $RC = 0 ] && [ -s '$WORK/out' ] && [ -s '$WORK/nport.log' ] && grep -q 'WARNING: nport_on:' '$LOGF'"

# #11: nport check deps time guard -> timed out deps sets P_DEPS=- and porting still proceeds safely
rm -rf "${KD:?}"
DGUARD=1 FAKE_DEPS=hang run odex HKMC_GPM
check "audit #11: hung nport check deps killed by guard -> deps=- logged, port finishes (exit 0)" \
    bash -c "[ $RC = 0 ] && grep -q 'WARNING: nport check deps timed out' '$LOGF' && grep -q 'deps=-' '$PF'"

# #12: legacy porter.jar keep files ($KD/*.key, $KD/*.odex) cleaned on 0.8.3 run while keep/nport/ stays
mkdir -p "$KD"
echo old > "$KD/HKMC_GPM.key"; echo old > "$KD/HKMC_GPM.odex"
run odex HKMC_GPM
check "audit #12: legacy porter.jar keep files removed while keep/nport/ stays intact" \
    bash -c "[ $RC = 0 ] && [ ! -e '$KD/HKMC_GPM.key' ] && [ ! -e '$KD/HKMC_GPM.odex' ] && [ -s '$KD/nport/HKMC_GPM.key' ]"

# #3: atomic bridge: peer failure writes bridge-off -> subsequent nport AND table-kept bridge peers pass (no half-bridge)
rm -rf "${KD:?}" "$R/data/nemesis/jmk-autoplay-hud/bridge-off"
FAKE_PART=p_bridge FAKE_NPORT=cant run odex HKMC_DiPO
check "audit #3: bridge peer failure writes bridge-off marker for set h52" \
    bash -c "[ $RC = 10 ] && grep -q '^set=h52 app=HKMC_DiPO ' '$R/data/nemesis/jmk-autoplay-hud/bridge-off'"
FAKE_PART=p_bridge run odex Iap2ServerApp
check "audit #3: subsequent nport bridge peer passes without running nport (no half-bridge)" \
    bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && [ ! -s '$WORK/nport.log' ]"
FAKE_MODE=table FAKE_PART=p_bridge FAKE_WANT=$(sum "$WORK/exp.dex") run odex PhoneProjection
check "audit #3 + round2 B1: mixed-bridge table-kept PhoneProjection (profile=xx part=p_bridge) passes when bridge-off active" \
    bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && grep -q 'no half-bridge for PhoneProjection' '$LOGF'"
rm -f "$R/data/nemesis/jmk-autoplay-hud/bridge-off"

# round2 B2: portok=no why=running on bridge MUST mark bridge-off
FAKE_PART=p_bridge FAKE_PORTOK=running run odex Iap2ServerApp
check "round2 B2: portok=running on bridge writes bridge-off marker (no half-bridge)" \
    bash -c "[ $RC = 10 ] && grep -q '^set=h52 app=Iap2ServerApp why=portok running' '$R/data/nemesis/jmk-autoplay-hud/bridge-off'"
rm -f "$R/data/nemesis/jmk-autoplay-hud/bridge-off"

# round2 B3: table-built PhoneProjection (profile=xx part=p_bridge) dexopt failure MUST mark bridge-off
FAKE_MODE=table FAKE_PART=p_bridge FAKE_WANT=$(sum "$WORK/exp.dex") DEXOPT_MODE=fail run odex PhoneProjection
check "round2 B3: table-built bridge PhoneProjection dexopt fail writes bridge-off marker" \
    bash -c "[ $RC = 10 ] && grep -q '^set=h52 app=PhoneProjection why=dexopt failed' '$R/data/nemesis/jmk-autoplay-hud/bridge-off'"
rm -f "$R/data/nemesis/jmk-autoplay-hud/bridge-off"

# round2 C: a folder at the path: the same
rm -rf "$FLAGS" "$FOVR" "$BOX"/* "$R/data/nemesis/jmk-autoplay-hud.reported"
mkdir -p "$FLAGS"
run odex HKMC_GPM
rmdir "$FLAGS"
check "round2 C: a folder at the path of the list: built, the warning logged" bash -c "[ $RC = 0 ] && [ -s '$WORK/out' ] && grep -q 'WARNING: nport_on:' '$LOGF'"
dmg=; for q in '' 'hud_nport=0\n' '# jmk flags seq=1\nhud_nport=0\nw7' '# jmk flags seq=1\nhud_nport=0\nx y\n'; do rm -rf "${KD:?}"; printf "$q" > "$FLAGS"; run odex HKMC_GPM; dmg="$dmg$RC "; done
check "#4: empty, no first line, cut, a broken line (each but the first with a 0 in it): built" test "$dmg" = "0 0 0 0 "
rm -rf "${KD:?}"; printf '# jmk flags seq=1\n\nhud_nport=0\n\n' > "$FLAGS"; run odex HKMC_GPM; check "#4, #8: a good list with empty lines and a 0: off (exit 10)" test $RC = 10
rm -rf "${KD:?}"; printf 'x y\n' > "$FOVR"; run odex HKMC_GPM; check "#4: a damaged test file beside a good list with a 0: the good one counts, off" test $RC = 10; rm -f "$FLAGS" "$FOVR"
run ports x; check "hud-step ports: ok (0)" test $RC = 0
FAKE_PORTS=off run ports x; check "hud-step ports: off (13)" test $RC = 13

# ---- 10. Guard constants & keep-pin
check "nport guard: wall fence 120 s on car" grep -qF 'NPORT_WALL=120; [ -z "$R" ] || NPORT_WALL=${JMK_NPORT_WALL:-120}' "$PK/tools/hud-step"
PIN=$(sed -n '/# keep-pin-start/,/# keep-pin-end/p;/^make_odex() {/,/^}/p' "$PK/tools/hud-step" | python3 -I -c 'import sys,hashlib;print(hashlib.md5(sys.stdin.buffer.read()).hexdigest())')
check "keep: steps after nport and make_odex are pinned [$PIN]" test "$PIN" = 54dd4ce72d512c684984e28647d91dfa   # 1.0.4 (audit B3): pass ours-c.txt to odexcheck when nport used a c-*.jnp rule

# ---- 10b. 6z: nport's own "cannot" (exit 10) is written into the .ports line with the stock code; no other end is
nport_pkg; rm -rf "${KD:?}" "$PF" "$FLAGS" "$FOVR"; export FAKE_DEX=1; echo "THE CODE" > "$WORK/code"; FAKE_NPORT=cant run odex HKMC_GPM
check "6z: nport exit 10: the .ports line ends with no=nport10 and the md5 of the stock CODE (not the odex file's)" grep -qE "^HKMC_GPM 10 .* deps=[^ ]+ no=nport10 code=$(sum "$WORK/code")\$" "$PF"
FAKE_DEX= FAKE_NPORT=cant run odex HKMC_GPM; check "6z: the code could not be read: no such word (the odex's md5 is never taken for it)" bash -c "grep -q '^HKMC_GPM 10 ' '$PF' && ! grep -q 'no=' '$PF'"
NB=0; for m in err crash nodex notdex dexoptfail odexmiss; do rm -f "$PF"; FAKE_NPORT=$m run odex HKMC_GPM; [ $RC = 10 ] && grep -q '^HKMC_GPM 10 ' "$PF" && ! grep -q 'no=' "$PF" || { NB=$((NB + 1)); echo "      $m: rc=$RC $(cat "$PF")"; }; done
check "6z: exit 1, a crash, no dex, not a dex, dexopt or the on-car check failing: no such word" test $NB = 0
rm -f "$PF"; FAKE_PORTOK=interrupted run odex HKMC_GPM; check "6z: hud-ask says no port (portok 10): no such word" bash -c "[ $RC = 10 ] && ! grep -q 'no=nport10' '$PF' 2>/dev/null"
rm -f "$PF"; run odex HKMC_GPM; check "6z: a made port: no such word" bash -c "[ $RC = 0 ] && ! grep -q 'no=nport10' '$PF'"; unset FAKE_DEX

# ---- 11. several questions in one VM (PROCESS-FLOWS 6x "one VM") over a whole install: the nine steps of the package, asked one by one (hud_onevm=0) and as shipped
nport_pkg; printf 'set h52\njudge j9 abcdef012345\nv 3\n' > "$TL/p/build"
AP=$R/data/nemesis/apps/jmk-autoplay   # a signal test above used the name for a pid
cp "$AP/bin/hud-ask" "$WORK/ask.one"
{ cat <<'H'
#!/bin/sh
# multi 1
# facts 1
# pause <point>: at FAKE_PAUSE the VM says where it is (a file) and stays there FAKE_PSECS; a killed sleep ends it (the real VM is one process: it says nothing more once it is killed)
pause() { [ "$FAKE_PAUSE" = "$1" ] || return 0; echo "$$ $1" > "$FAKE_LOG.at"; sleep "${FAKE_PSECS:-6}" || exit 143; }
[ -n "$IN_MULTI" ] || echo "$1" >> "$FAKE_LOG.vms"   # one line per VM started
case "$1" in
    judges) echo "$@" >> "$FAKE_LOG"; pause judges; echo "judges=j9 build=1"; exit 0 ;;
    multi) shift; k=0; plan=$FAKE_LOG.plan; : > "$plan"
        while [ "$1" = @ ]; do   # as HudMulti: each question by this same script, its lines, then "multi: end"; portif = portok with the plan's words
            shift; v=$1; q=; n=0; for w in "$@"; do [ "$w" = @ ] && break; n=$((n + 1)); q="$q $w"; done
            shift $n; k=$((k + 1))
            if [ $v = portif ]; then
                grep -qx do=port "$plan" || exit 0
                set -f; o=$*; set -- $q; app=$3; set2=$2; shift 3; rest=$*; set -- $o; set +f
                pk=$(sed -n 's/^pack=//p' "$plan"); dx=$(sed -n 's/^dex=//p' "$plan"); [ -n "$dx" ] || exit 0
                in=$(command md5 -q "$dx"); pause planend; echo "multi: asks portok in=$in recipe=$pk"; pause asks
                v=portok; q=" portok $set2 $app --in $in --recipe $pk $rest"
            fi
            if [ $v = plan ]; then IN_MULTI=1 sh "$0" $q > "$plan"; rc=$?; cat "$plan"; echo "multi: facts reused"; else IN_MULTI=1 sh "$0" $q; rc=$?; fi
            echo "multi: end $k $v rc=$rc"; [ $rc = 0 ] || exit 0
        done; pause multiend; exit 0 ;;
    plan) pause plan ;;
    portok) pause portok ;;
esac
H
  tail -n +2 "$WORK/ask.one" | sed 's/echo "portok=yes"; exit 0 ;;$/echo "portok=yes"; [ "$FAKE_PAUSE" != portokend ] || { echo "$$ portokend" > "$FAKE_LOG.at"; sleep 6 || exit 143; }; exit 0 ;;/'; } > "$AP/bin/hud-ask"
for a in HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection; do cp -R "$NT/rules/HKMC_GPM" "$NT/rules/$a"; echo "$a 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef" >> "$NT/rules/PACKS"; done
echo 'ps() { echo "USER PID PPID VSIZE RSS WCHAN PC NAME"; command ps -A -o user=,pid=,ppid=,comm= 2>/dev/null; }' >> "$WORK/shims"   # the toolbox columns (killtree reads PPID as the 3rd word)
# nrun: run, as NEMESIS starts a step: nemesis (its /proc entry in the fake root) -> sh -> hud-step. NEMP names the nemesis, one for a whole install
mkdir -p "$R/proc/4242" "$R/proc/sys/kernel/random"; echo "4242 (nemesis) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 7700 0 0" > "$R/proc/4242/stat"; echo boot-1 > "$R/proc/sys/kernel/random/boot_id"; echo "1000.50 10.00" > "$R/proc/uptime"
cat > "$WORK/nsh" <<'N'
#!/bin/sh
mkdir -p "$JMK_HUD_TEST_ROOT/proc/$$"; echo "$$ (sh) S ${NEMP:-4242} 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 7701 0 0" > "$JMK_HUD_TEST_ROOT/proc/$$/stat"
"${JMK_SH:-sh}" "$@"; rc=$?; rm -rf "$JMK_HUD_TEST_ROOT/proc/$$"; exit $rc
N
chmod +x "$WORK/nsh"
nrun() { RUNSH=$WORK/nsh run "$@"; }
install_all() {   # install_all <hud_onevm>: what the nine steps leave, in $WORK/inst.<n>; the VMs they started in $WORK/vms.<n>
    local q; rm -rf "${KD:?}" "$PF" "$BOX"/* "$R/data/nemesis/jmk-autoplay-hud.reported" "$R/data/nemesis/jmk-autoplay-hud/bridge-off"; rm -f "$FOVR"
    printf '# jmk flags seq=7\nhud_judge=1\nhud_onevm=%s\n' "$1" > "$FLAGS"; : > "$WORK/inst.$1"; : > "$WORK/vms.$1"
    for q in odex:HKMC_GPM odex:HKMC_DiPO odex:Iap2ServerApp odex:HKMC_Navi_ExSL odex:PhoneProjection lib:libautoreceiver_infobank.so recipes:libCarPlayAudio.so recipes:libCarPlayCore.so recipes:libiap2session.so; do
        rm -f "$WORK/fake.log.vms"; FAKE_DEX=1 FAKE_PACK=$([ "${q%%:*}" = odex ] && echo "${q#*:}") nrun "${q%%:*}" "${q#*:}"; cat "$WORK/fake.log.vms" >> "$WORK/vms.$1"
        { echo "$q rc=$RC $(sum "$WORK/out")"; sed -E 's/^.* hud-step /hud-step /; s/jmk-hud-step\.[0-9]+/W/g; s/ in [0-9]+ s / in N s /; s/nport=[0-9]+/nport=N/; /^hud-step [^:]*: facts: /d' "$LOGF"; sed -E 's/jmk-hud-step\.[0-9]+/W/g; s/nport=[0-9]+/nport=N/; s/ --facts [^ ]+ --facts-key [^ ]+//' "$WORK/fake.log" | sort; } >> "$WORK/inst.$1"
    done
    { while read -r a b c d rest; do echo "$a $b $c $rest"; done < "$PF"; } >> "$WORK/inst.$1"
}
install_all 0; install_all 1
V0=$(grep -c . "$WORK/vms.0"); V1=$(grep -c . "$WORK/vms.1")
echo "      VMs of an install's nine steps: $V0 one by one ($(sort "$WORK/vms.0" | uniq -c | tr -s ' ' | tr '\n' ',')), $V1 as shipped ($(sort "$WORK/vms.1" | uniq -c | tr -s ' ' | tr '\n' ','))"
check "one VM, an install of five ported apps, one library, three recipe files: every result, exit, log line, question and .ports line as asked one by one" cmp "$WORK/inst.0" "$WORK/inst.1"
check "  37 VMs one by one, 23 as shipped (judges, plan and portok of an app in one)" test "$V0 $V1" = "37 23"
ST=$R/data/nemesis/jmk-autoplay-hud/steptimes
check "times: a line for each of the nine steps, with the nemesis they belong to and every VM counted (those asked in a subshell too)" bash -c "[ \$(grep -c '^4242.7700 ' '$ST') = 9 ] && [ \$(sed 's/.* vm=\([0-9]*\).*/\1/' '$ST' | paste -sd+ - | bc) = 23 ] && grep -q '^4242.7700 odex HKMC_GPM all=[0-9]* plan=[0-9]* portok=0 check=[0-9]* rec=[0-9]* port=0 nport=[0-9]* vm=3 facts=reused\$' '$ST'"
# facts: the words the step gives, and only as shipped
printf '# jmk flags seq=7\nhud_judge=1\n' > "$FLAGS"; FAKE_DEX=1 nrun odex HKMC_GPM
check "facts: the plan of a build step names this nemesis' own file and the key: boot, nemesis pid and start, firmware, set" grep -q "^plan j9 odex HKMC_GPM .* --facts /data/nemesis/jmk-autoplay-hud/facts.4242.7700 --facts-key boot-1:4242.7700:TESTCAR.KOR.0000.V040.001.261103:h52 " "$WORK/fake.log"
nrun lib libautoreceiver_infobank.so; check "facts: the library's plan too; portok never" bash -c "grep -q '^plan .* --facts ' '$WORK/fake.log' && ! grep '^port' '$WORK/fake.log' | grep -q -- '--facts'"
nrun recipes libCarPlayCore.so; check "facts: a recipe's plan reads no unit: none" bash -c "grep -q '^plan ' '$WORK/fake.log' && ! grep -q -- '--facts' '$WORK/fake.log'"
FAKE_DEX=1 run odex HKMC_GPM; check "facts: no nemesis above the step (started by hand): none" bash -c "[ $RC = 0 ] && ! grep -q -- '--facts' '$WORK/fake.log'"
SD=$R/data/nemesis/jmk-autoplay-hud; : > "$SD/facts.4242.7700"; : > "$SD/facts.4242.1"; : > "$SD/facts.999.5"; : > "$SD/facts.999.5.tmp"; mkdir -p "$R/proc/5000"; echo "5000 (nemesis) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 88 0 0" > "$R/proc/5000/stat"; : > "$SD/facts.5000.88"
FAKE_DEX=1 nrun odex HKMC_GPM; check "facts: files of nemesis processes that are gone (or whose pid is another's now) are swept; this one's and a living one's stay" test "$(cd "$SD" && echo facts.*)" = "facts.4242.7700 facts.5000.88"
rm -f "$SD"/facts.* "$SD/steptimes" "$WORK/fake.log.vms"; printf '# jmk flags seq=7\nhud_judge=1\nhud_onevm=0\n' > "$FLAGS"; FAKE_DEX=1 nrun odex HKMC_GPM; check "the switch off: no facts, no time line, no portok with the plan" bash -c "! grep -q -- '--facts\|portif' '$WORK/fake.log' && [ ! -e '$SD/steptimes' ] && ! grep -q '^multi' '$WORK/fake.log.vms' && ! ls '$SD'/facts.* >/dev/null 2>&1"
# a kill and the time limit at every point, against asking one by one at the same point
printf '# jmk flags seq=7\nhud_judge=1\n' > "$WORK/fl.1"; printf '# jmk flags seq=7\nhud_judge=1\nhud_onevm=0\n' > "$WORK/fl.0"
recs() { grep '^portrec' "$WORK/fake.log" | sed -E 's#(jmk-hud-step\.)[0-9]+#\1N#g; s# nport=[0-9]+# nport=S#' | tr '\n' ','; }   # every word portrec was given: the judge, --build, the records' folder, why (only the work folder's pid and the seconds nport took are taken out)
kill_at() {   # kill_at <hud_onevm> <point>: a TERM when the VM is there -> "exit|portrec words|.ports|output|facts left|VM left"
    local n=0 p a; cat "$WORK/fl.$1" > "$FLAGS"; rm -f "$PF" "$WORK/fake.log.at" "$WORK/out"; rm -rf "${KD:?}"; : > "$SD/facts.4242.7700"
    ( RUNSH=$WORK/nsh FAKE_DEX=1 FAKE_PAUSE=$2 run odex HKMC_GPM; echo "$RC" > "$WORK/k.rc" ) & p=$!
    while [ ! -s "$WORK/fake.log.at" ] && [ $n -lt 100 ]; do sleep 0.1; n=$((n + 1)); done
    sleep 0.2; a=$(ps -A -o pid=,command= | grep "[h]ud-step odex HKMC_GPM $WORK/in.odex" | grep -v 'nsh ' | { read -r x y; echo "$x"; }); [ -n "$a" ] && kill -TERM "$a"; wait $p
    read -r x y < "$WORK/fake.log.at"; sleep 0.2
    echo "$(cat "$WORK/k.rc")|$(recs)|$(cut -d' ' -f1,2 "$PF" 2>/dev/null | tr '\n' ',')|$([ -e "$WORK/out" ] && echo out)|$(kill -0 "$x" 2>/dev/null && echo VM)"
}
KB=0; for q in judges:judges plan:plan planend:plan asks:portok portok:portok portokend:portokend multiend:portokend; do
    k1=$(kill_at 1 "${q%%:*}"); f1=$(ls "$SD"/facts.* 2>/dev/null | wc -l | tr -d ' '); k0=$(kill_at 0 "${q#*:}")
    [ "$k1" = "$k0" ] && [ "$f1" = 0 ] || { KB=$((KB + 1)); echo "      kill at ${q%%:*}: one VM [$k1] facts=$f1, one by one [$k0]"; }
    echo "      kill at ${q%%:*}: $(echo "$k1" | cut -c1-60)"
done
for q in 1:portok 0:portok; do kill_at "${q%%:*}" "${q#*:}" > /dev/null; recs > "$WORK/rec.${q%%:*}"; done
check "a TERM in portok: portrec names the judge and the build table (an AutoPlay that has the judge but not the set refuses the other), hud_onevm 1 and 0 the same, word for word" bash -c "grep -q '^portrec j9 HKMC_GPM 10 .* --build $TL/p/build' '$WORK/rec.1' && cmp -s '$WORK/rec.1' '$WORK/rec.0'"
check "a TERM at every point (judges, plan, after plan's end, after portok is announced, in portok, after its answer, before the VM ends): exit, portrec, .ports, output as one by one; the facts gone" test $KB = 0
limit_at() { local G2=3; [ "$3" = 9 ] || G2=30; cat "$WORK/fl.$1" > "$FLAGS"; rm -f "$PF" "$WORK/fake.log.at"; rm -rf "${KD:?}"; RUNSH=$WORK/nsh FAKE_DEX=1 FAKE_PAUSE=$2 FAKE_PSECS=$3 run odex HKMC_GPM; echo "$RC|$(recs)|$(cut -d' ' -f1,2 "$PF" 2>/dev/null | tr '\n' ',')|$(sum "$WORK/out")"; }
LB=0; for q in judges:judges plan:plan planend:none asks:none portok:portok multiend:none; do for secs in 4 9; do   # the first limit is 2 s. 4 = the second try answers, its limit 30 s (until 12-24 it was 2.6 s against 3: on a busy Mac the second try failed too, on one side only); 9 = none does, the second limit 3 s
    [ "${q#*:}" = none ] && [ $secs = 9 ] && continue   # a VM that stays silent after an answer: the rest is asked alone and answers
    l1=$(limit_at 1 "${q%%:*}" $secs); l0=$(limit_at 0 "${q#*:}" $secs)
    [ "$l1" = "$l0" ] || { LB=$((LB + 1)); echo "      time limit at ${q%%:*} ($secs s): one VM [$l1], one by one [$l0]"; }
done; done
check "the time limit at the same points: the same exits, portrec, .ports and output as one by one" test $LB = 0
cat "$WORK/ask.one" > "$AP/bin/hud-ask"; rm -f "$TL/p/build" "$FLAGS"

# ---- 11. audit D M1: NEMESIS 1.17.4 runs up to three steps at once, the longest first, and KILLs the others when one refuses
rm -f "$FLAGS" "$FOVR"; rm -rf "${KD:?}" "$PF"; BO=$SD/bridge-off; rm -f "$BO"
pstep() {   # pstep <tag> <mode> <name>: a step in the background, everything of its own but the car: PP = its pid, $WORK/p.<tag>.rc|out|log
    local g=$1; rm -f "$WORK/p.$g".*
    ( env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=20 JMK_HUD_ASK_GUARD2=20 FAKE_LOG=$WORK/p.$g.fake FAKE_VM_LOG=$WORK/vm.log \
        FAKE_MODE="${FAKE_MODE:-}" FAKE_WANT="${FAKE_WANT:-}" FAKE_PACK= FAKE_VERIFY= FAKE_SOPORT="${FAKE_SOPORT:-}" FAKE_PORTS= FAKE_PORTOK= FAKE_PORTREC= FAKE_CTX= FAKE_PART="${FAKE_PART:-}" FAKE_DEPS= \
        FAKE_NPORT="${FAKE_NPORT:-}" FAKE_NPORT_LOG=$WORK/p.$g.np FAKE_NSLEEP="${FAKE_NSLEEP:-}" DEXOPT_MODE="${DEXOPT_MODE:-}" JMK_HAVE_WALL="${HWALL:-600}" ${JMK_SH:-sh} "$TL/hud-step" "$2" "$3" "$WORK/in.odex" "$WORK/p.$g.o" > "$WORK/p.$g.out" 2>&1; echo $? > "$WORK/p.$g.rc" ) &
    PP=$!
}
APPS5="HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection"
lost=0; for i in 1 2 3 4 5 6; do rm -rf "${KD:?}" "$PF"; PL=; for q in $APPS5; do pstep "$q" odex "$q"; PL="$PL $PP"; done; wait $PL; [ "$(grep -c ' 0 HKMC_GPM ' "$PF")" = 5 ] || lost=$((lost + 1)); done
check "five steps that end together, six times: every app's .ports line is there" test "$lost" = 0
check "  no lock and no half-written file stays" bash -c "! ls -d '$PF'.* 2>/dev/null"
# the lock alone: 6 writers, 40 changes each, of one number
cat > "$WORK/lk.sh" <<'K'
PR_ROOT=$1; . "$2/port-report.sh"; TICK=0.02; TICKS=50; i=0
while [ $i -lt 40 ]; do ports_lock || echo no >> "$3.no"; read -r v < "$3"; echo $((v + 1)) > "$3"; ports_unlock; i=$((i + 1)); done
K
echo 0 > "$WORK/num"; PL=; for i in 1 2 3 4 5 6; do ${JMK_SH:-sh} "$WORK/lk.sh" "$R" "$TL" "$WORK/num" & PL="$PL $!"; done; wait $PL
check "the lock: 240 changes of one number by six processes, none lost" bash -c "[ \"\$(cat '$WORK/num')\" = 240 ] && [ ! -e '$WORK/num.no' ]"
( exit 0 ) & DEAD=$!; wait $DEAD
lk1() { ${JMK_SH:-sh} -c 'PR_ROOT=$1; . "$2/port-report.sh"; looks=0; sleep() { looks=$((looks + 1)); }; ports_lock; r=$?; read -r o < "$1/data/nemesis/jmk-autoplay-hud.ports.lock/pid"; [ "$o" = $$ ] && o=mine; ports_unlock; echo "$r $o $looks"' x "$R" "$TL"; }
mkdir "$PF.lock"; echo $DEAD > "$PF.lock/pid"; check "the lock of a step that was killed is taken over at once" test "$(lk1)" = "0 mine 0"
mkdir "$PF.lock"; check "a lock that names nobody (killed right after mkdir): removed after 10 s" test "$(lk1)" = "0 mine 10"
mkdir "$PF.lock"; echo $$ > "$PF.lock/pid"; check "a lock whose pid lives for good (another process's now): the same" test "$(lk1)" = "0 mine 10"
check "  nothing left" bash -c "! ls -d '$PF'.* 2>/dev/null"

# the library's step begins with HKMC_GPM's: the fake hud-ask as the real one: no profile fits, the port only with --have
cat "$AP/bin/hud-ask" > "$WORK/ask.keep"
{ cat <<'H'
#!/bin/sh
if [ "$1 $3" = "plan lib" ] && [ -n "$FAKE_LIBPLAN" ]; then
    echo "$@" >> "$FAKE_LOG"
    case "$FAKE_LIBPLAN" in table) echo "port=x"; echo "want=none"; echo do=port; exit 0 ;; esac
    case "$*" in *" --have partA"*) echo "choose profile=none have=[partA]"; echo "port=x"; echo "want=none"; echo do=port; exit 0 ;; esac
    echo "do=pass why=no profile fits this firmware's stock code"; exit 10
fi
H
  tail -n +2 "$WORK/ask.keep"; } > "$AP/bin/hud-ask"
sed 's/^app=\$3 out=/[ -z "$FAKE_NSLEEP" ] || sleep "$FAKE_NSLEEP"\n[ -z "$FAKE_NWAIT" ] || { : > "$FAKE_NWAIT.at"; n=0; while [ ! -e "$FAKE_NWAIT" ] \&\& [ $n -lt 100 ]; do sleep 0.5; n=$((n + 1)); done; }\n&/' "$NT/nport" > "$WORK/nport.slow"; cat "$WORK/nport.slow" > "$NT/nport"; sum "$NT/nport" > "$NT/nport.md5"
export FAKE_LIBPLAN=real
LPLAN=$R/data/nemesis/livepatch/work/jmk-autoplay-hud/plan; mkdir -p "${LPLAN%/*}"; LIBT=/system/lib/libautoreceiver_infobank.so
plan() {   # plan <target>:<state> ...: NEMESIS's plan of the job, as its plan_save writes it (nine words, tabs, one rename)
    local w; for w in "$@"; do printf '%s\tk1\tk0\t%s\t9\t8\ta,b\t\tsome words\n' "${w%:*}" "${w##*:}"; done > "$LPLAN.t"; mv "$LPLAN.t" "$LPLAN"
}
GT=/system/app/HKMC_GPM.odex; NT2=/system/app/HKMC_Navi_ExSL.odex
wl() { local i=0; while ! grep -q "waits for the step" "$LOGF" 2>/dev/null && [ $i -lt 200 ]; do sleep 0.3; i=$((i + 1)); done; }   # until the library's step says it waits
rm -rf "${KD:?}" "$PF"; rm -f "$LOGF"; plan $GT:todo $LIBT:todo; pstep l lib libautoreceiver_infobank.so; L=$PP; wl; pstep g odex HKMC_GPM; wait $PP; plan $GT:done $LIBT:todo; wait $L
check "a first install, the library beside HKMC_GPM: it waits until NEMESIS's plan says that step is done, asks again with its part, and is ported" bash -c "[ \"\$(cat '$WORK/p.g.rc') \$(cat '$WORK/p.l.rc')\" = '0 0' ] && [ -s '$WORK/p.l.o' ] && [ \$(grep -c '^plan ' '$WORK/p.l.fake') = 2 ] && grep -q '^port .* --have partA' '$WORK/p.l.fake'"
rm -rf "${KD:?}"; rm -f "$LOGF"; plan $GT:todo $LIBT:todo; pstep l lib libautoreceiver_infobank.so; L=$PP; wl; FAKE_NPORT=cant pstep g odex HKMC_GPM; wait $PP; plan $GT:done $LIBT:todo; wait $L
check "an update whose HKMC_GPM fails this time: the last install's part is not believed, the library passes" bash -c "[ \"\$(cat '$WORK/p.g.rc') \$(cat '$WORK/p.l.rc')\" = '10 10' ] && [ ! -e '$WORK/p.l.o' ]"
rm -rf "${KD:?}" "$PF"; rm -f "$LOGF"; plan $LIBT:todo; pstep l lib libautoreceiver_infobank.so; L=$PP; wl; plan $LIBT:todo $GT:todo; pstep g odex HKMC_GPM; wait $PP; plan $LIBT:todo $GT:done; wait $L
check "the library is the longer one: HKMC_GPM's line is still to come, it waits for it" test "$(cat "$WORK/p.l.rc")" = 0
nowait=; for q in "$GT:done $LIBT:todo" "$GT:failed $LIBT:todo" "$LIBT:todo $NT2:todo" none; do
    rm -f "$PF" "$LOGF" "$LPLAN"; [ "$q" = none ] || plan $q; pstep l lib libautoreceiver_infobank.so; wait $PP
    [ "$(cat "$WORK/p.l.rc")" = 10 ] && [ "$(grep -c '^plan ' "$WORK/p.l.fake")" = 1 ] && ! grep -q "waits for the step" "$LOGF" || nowait="$nowait [$q]"
done
check "HKMC_GPM's step is over, was passed over (a later target has its line), or there is no plan: no wait, no second question ($nowait )" test -z "$nowait"
rm -f "$LOGF"; plan $GT:todo $LIBT:todo; HWALL=2 pstep l lib libautoreceiver_infobank.so; wait $PP
check "a step that never ends holds the library to the last limit only" bash -c "[ \$(cat '$WORK/p.l.rc') = 10 ] && grep -q 'waits for the step' '$LOGF'"
rm -f "$LOGF"; plan $GT:todo $LIBT:todo; t0=$(date +%s); HWALL=300 pstep l lib libautoreceiver_infobank.so; wait $PP; t1=$(date +%s)
check "C6 (batch audit 12-24): NEMESIS holds HKMC_GPM's step back (no step of it runs): the library waits seconds, not to the limit ($((t1 - t0)) s)" bash -c "[ \$(cat '$WORK/p.l.rc') = 10 ] && grep -q 'has not begun (NEMESIS holds it back' '$LOGF' && [ $((t1 - t0)) -lt 120 ]"
export FAKE_LIBPLAN=table; rm -f "$LOGF"; pstep l lib libautoreceiver_infobank.so; wait $PP
check "a car of the table: the library does not wait, whatever HKMC_GPM does" bash -c "[ \$(cat '$WORK/p.l.rc') = 0 ] && ! grep -q 'waits for the step' '$LOGF'"
rm -f "$LPLAN"
unset FAKE_LIBPLAN; cat "$WORK/ask.keep" > "$AP/bin/hud-ask"

# a bridge peer that fails while the others are being built
rm -rf "${KD:?}" "$PF" "$BO"; rm -f "$BO.at"; FAKE_PART=p_bridge FAKE_NWAIT=$BO pstep d odex HKMC_DiPO; G=$PP   # DiPO's nport works until the peer has failed (its mark is there), 50 s at most: until 12-24 it was 5 s, and a peer slower than that failed after DiPO was done
i=0; while [ ! -e "$BO.at" ] && [ $i -lt 240 ]; do sleep 0.5; i=$((i + 1)); done; FAKE_PART=p_bridge FAKE_NPORT=cant pstep i odex Iap2ServerApp; wait $PP; wait $G
check "a bridge peer fails while another is built: that one passes too, no half-bridge" bash -c "[ \"\$(cat '$WORK/p.d.rc') \$(cat '$WORK/p.i.rc')\" = '10 10' ] && [ ! -e '$WORK/p.d.o' ] && grep -q '^HKMC_DiPO 10 ' '$PF' && grep -q 'peer failed meanwhile' '$WORK/p.d.out' '$LOGF'"
rm -f "$BO" "$BO.at"

# the mark of a port that NEMESIS killed because another step refused
AM=$R/data/local/tmp/jmk-autoplay/porting; mkdir -p "$AM"; BI=$R/proc/sys/kernel/random/boot_id
mk() { printf 'boot=%s\nwork=%s\nin=x\nkey=y\nset=h52\nprev=\nat=%s\n' "$1" "$2" "$3" > "$AM/HKMC_GPM"; }
echo boot-1 > "$BI"; JMK_IN_REPAIR=1 FAKE_SOPORT=refuse run lib libx.so; RF=$(cat "$SD/steps-refused"); NOW=${RF#* }
check "a refusal says its boot and time" bash -c "case '$RF' in 'boot-1 '[0-9]*) exit 0 ;; esac; exit 1"
WK=/data/local/tmp/jmk-hud-step.77; echo boot-2 > "$BI"
mk boot-1 $WK $((NOW - 5)); run odex HKMC_GPM; check "the next boot: the mark of a port killed by that refusal is ended before AutoPlay is asked" test ! -e "$AM/HKMC_GPM"
kept=; mk boot-0 $WK $((NOW - 5)); run odex HKMC_GPM; [ -e "$AM/HKMC_GPM" ] || kept="$kept another-boot"; mk boot-1 $WK $((NOW + 5)); run odex HKMC_GPM; [ -e "$AM/HKMC_GPM" ] || kept="$kept later"
mk boot-1 /data/local/tmp/other.77 $((NOW - 5)); run odex HKMC_GPM; [ -e "$AM/HKMC_GPM" ] || kept="$kept not-ours"; echo boot-1 > "$BI"; mk boot-1 $WK $((NOW - 5)); run odex HKMC_GPM; [ -e "$AM/HKMC_GPM" ] || kept="$kept same-boot"
echo boot-2 > "$BI"; rm -f "$SD/steps-refused"; mk boot-1 $WK $((NOW - 5)); run odex HKMC_GPM; [ -e "$AM/HKMC_GPM" ] || kept="$kept no-refusal"
check "every other mark stays AutoPlay's to judge: another boot's, a later one (a power cut), not ours, this boot's, no refusal ($kept )" test -z "$kept"
FAKE_NPORT=cant run odex HKMC_GPM; check "  a pass-through is no refusal" test ! -e "$SD/steps-refused"
rm -rf "$AM"

# batch audit 12-24 C4: a repair that is stopped leaves what is mounted: no record of a pass, no closed bridge, exit 1
rm -rf "${KD:?}"; echo "HKMC_GPM 0 HKMC_GPM 1 n a b h54 - odex eng=nport+x" > "$PF"; rm -f "$WORK/fake.log"; export JMK_IN_REPAIR=1 FAKE_NSLEEP=20; runbg HKMC_GPM; sleep 4; kill -TERM "$HP"; wait "$HP"; RC=$?; unset JMK_IN_REPAIR FAKE_NSLEEP
check "TERM while a repair ports: exit 1, the .ports line as it was, no portrec 10, no out" bash -c "[ $RC = 1 ] && grep -q '^HKMC_GPM 0 HKMC_GPM 1 n a b h54' '$PF' && ! grep -q '^portrec ' '$WORK/fake.log' && [ ! -e '$WORK/out' ]"
rm -f "$PF"
# audit D-06: a TERM while dexopt runs, a dexopt that does not hear TERM: the step ends soon, dexopt is gone, one portrec
cat "$R/system/bin/dexopt" > "$WORK/dexopt.keep"
printf '#!/bin/bash\n[ "$1" = --preopt ] || exit 0\ntrap "" TERM\necho $$ > "%s"\nn=0; while [ $n -lt 40 ]; do sleep 1; n=$((n + 1)); done\necho late > "$3"\n' "$WORK/dx.pid" > "$R/system/bin/dexopt"
rm -rf "${KD:?}"; rm -f "$WORK/dx.pid"; runbg HKMC_GPM; i=0; while [ ! -s "$WORK/dx.pid" ] && [ $i -lt 240 ]; do sleep 0.5; i=$((i + 1)); done
DX=$(cat "$WORK/dx.pid" 2>/dev/null); t0=$(date +%s); kill -TERM "$HP"; wait "$HP"; RC=$?; t1=$(date +%s)
check "TERM while dexopt runs and does not listen: exit 10 within seconds, dexopt gone, one portrec 10, no work folder" \
    bash -c "[ $RC = 10 ] && [ $((t1 - t0)) -lt 30 ] && [ -n '$DX' ] && ! kill -0 '$DX' 2>/dev/null && [ \$(grep -c '^portrec ' '$WORK/fake.log') = 1 ] && [ ! -d '$R/data/local/tmp/jmk-hud-step.$HP' ] && [ ! -e '$WORK/out' ]"
cat "$WORK/dexopt.keep" > "$R/system/bin/dexopt"

# 1.17.4's worker between the install's nemesis and the step: the times name the install, the facts the worker
mkdir -p "$R/proc/4300"; echo "4300 (nemesis) S 4242 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 7750 0 0" > "$R/proc/4300/stat"; rm -f "$SD/steptimes"; printf '# jmk flags seq=7\nhud_judge=1\n' > "$FLAGS"
NEMP=4300 FAKE_DEX=1 nrun odex HKMC_GPM; FAKE_DEX=1 nrun odex HKMC_DiPO
check "times: a step under a 1.17.4 worker and one without are lines of one install" test "$(cut -d' ' -f1 "$SD/steptimes" | sort -u)" = 4242.7700
rm -rf "$R/proc/4300" "$FLAGS"

# 1.0.3 hotfix recovery: a car on 1.0.2 whose HKMC_GPM & HKMC_DiPO failed odexcheck (leaving rc=10 in .ports + bridge-off) updates to 1.0.3 -> preinstall clears bridge-off, all steps succeed and overwrite .ports to 0
rm -rf "${KD:?}" "$PF" "$BO"
FAKE_VERIFY=fail run odex HKMC_GPM; R_G10=$RC
FAKE_VERIFY=fail FAKE_PART=p_bridge run odex HKMC_DiPO; R_D10=$RC
FAKE_PART=p_bridge run odex Iap2ServerApp; R_I10=$RC
check "1.0.2 stale ours.txt failure state: GPM & DiPO fail odexcheck (10), bridge-off blocks peer (10), .ports records 10" \
    bash -c "[ '$R_G10 $R_D10 $R_I10' = '10 10 10' ] && [ -f '$BO' ] && grep -q '^HKMC_GPM 10 ' '$PF' && grep -q '^HKMC_DiPO 10 ' '$PF' && grep -q '^Iap2ServerApp 10 ' '$PF'"
# 1.0.3 preinstall removes bridge-off; NEMESIS runs steps with new 1.0.3 version key and fixed ours.txt
rm -f "$BO" "$SD/bridge-half"
run odex HKMC_GPM; R_G0=$RC
FAKE_PART=p_bridge run odex HKMC_DiPO; R_D0=$RC
FAKE_PART=p_bridge run odex Iap2ServerApp; R_I0=$RC
check "1.0.2 -> 1.0.3 recovery: all 3 steps succeed (0), .ports overwritten to rc=0, no bridge-off or no-answer left" \
    bash -c "[ '$R_G0 $R_D0 $R_I0' = '0 0 0' ] && [ ! -e '$BO' ] && grep -q '^HKMC_GPM 0 ' '$PF' && grep -q '^HKMC_DiPO 0 ' '$PF' && grep -q '^Iap2ServerApp 0 ' '$PF' && ! grep -q ' 10 ' '$PF'"
rm -rf "${KD:?}" "$PF" "$BO"

# ---- 12. Audit B #5/#9: cp_scale_lib r2 md5 pin, so-port verify gate, and atomic candidate out= update
mkdir -p "$TL/cpscale" "$R/data/nemesis/jmk-autoplay-hud/ports/next"
REAL_R2="$PK/tools/cpscale/carplay-core-scale.r2"
cat > "$AP/bin/so-port" <<'SP'
#!/bin/sh
case "$1" in
    apply)
        [ "$FAKE_CPSCALE_APPLY" = fail ] && { echo "apply failed"; exit 10; }
        printf 'SCALED_LIB_BYTES\n' > "$4"
        exit 0 ;;
    verify)
        [ "$FAKE_CPSCALE_VERIFY" = fail ] && { echo "verify=bad why=byte_mismatch"; exit 10; }
        echo "verify=ok"
        exit 0 ;;
    check)
        echo "status=APPLIED"
        exit 0 ;;
esac
exit 64
SP
chmod +x "$AP/bin/so-port"
# Fake hud-ask port writes "SO\n" (pre_md5) and a candidate record with out=<pre_md5>
PRE_SO_MD5=$(printf 'SO\n' | md5 -r 2>/dev/null | { read -r a b; echo "$a"; } || printf 'SO\n' | md5sum | { read -r a b; echo "$a"; })
POST_SO_MD5=$(printf 'SCALED_LIB_BYTES\n' | md5 -r 2>/dev/null | { read -r a b; echo "$a"; } || printf 'SCALED_LIB_BYTES\n' | md5sum | { read -r a b; echo "$a"; })
CAND_LIB="$R/data/nemesis/jmk-autoplay-hud/ports/next/libCarPlayCore.so"
mk_cand() { printf 'file=libCarPlayCore.so\nkind=lib\nout=%s\nset=h58\n' "$PRE_SO_MD5" > "$CAND_LIB"; }

# 12a: tampered r2 (md5 mismatch) -> skipped, $OUT stays pre-scaled, candidate untouched
printf 'tampered r2\n' > "$TL/cpscale/carplay-core-scale.r2"
mk_cand
run recipes libCarPlayCore.so
OUT_MD5=$(sum "$WORK/out")
check "Audit B #9: cp_scale_lib tampered r2 md5 -> skipped, out and candidate untouched" \
    bash -c "[ '$RC' = 0 ] && [ '$OUT_MD5' = '$PRE_SO_MD5' ] && grep -q 'cp-scale: skipped (r2 md5 mismatch' '$LOGF' && grep -qx 'out=$PRE_SO_MD5' '$CAND_LIB'"

# 12b: real r2 + verify fails -> skipped, $OUT stays pre-scaled, candidate untouched
cp "$REAL_R2" "$TL/cpscale/carplay-core-scale.r2"
mk_cand
FAKE_CPSCALE_VERIFY=fail run recipes libCarPlayCore.so
OUT_MD5=$(sum "$WORK/out")
check "Audit B #9: cp_scale_lib verify failure -> skipped, out and candidate untouched" \
    bash -c "[ '$RC' = 0 ] && [ '$OUT_MD5' = '$PRE_SO_MD5' ] && grep -q 'cp-scale: skipped (verify rc=10' '$LOGF' && grep -qx 'out=$PRE_SO_MD5' '$CAND_LIB'"

# 12c: real r2 + apply ok + verify ok -> $OUT replaced with scaled lib AND candidate out= updated to post_md5
mk_cand
run recipes libCarPlayCore.so
OUT_MD5=$(sum "$WORK/out")
check "Audit B #5/#9: cp_scale_lib valid r2 + verify ok -> out replaced and candidate out= updated" \
    bash -c "[ '$RC' = 0 ] && [ '$OUT_MD5' = '$POST_SO_MD5' ] && grep -q 'cp-scale: updated candidate port record $PRE_SO_MD5 -> $POST_SO_MD5' '$LOGF' && grep -qx 'out=$POST_SO_MD5' '$CAND_LIB' && [ ! -e '$CAND_LIB.tmp' ]"

rm -rf "$TL/cpscale" "$AP/bin/so-port" "$R/data/nemesis/jmk-autoplay-hud/ports"

# ---- 13. Audit B3: nport fallback c-*.jnp rule passes ours-c.txt to odexcheck and persists ours=ours-c.txt in keep
rm -rf "${KD:?}"
printf 'Lcom/jmk/hud/Base;\n' > "$NT/rules/HKMC_GPM/ours-c.txt"
cp "$NT/nport" "$WORK/nport.b3keep"
sed 's/rules=a-fake.jnp/rules=c-fake.jnp/g; s/nport app=/nport app=/g' "$NT/nport" > "$WORK/nport.b3c"
if ! grep -q 'rules=c-fake.jnp' "$WORK/nport.b3c"; then
    sed 's/exit 0/echo "nport app=HKMC_GPM rules=c-fake.jnp dex=12345678" >\&2; exit 0/' "$NT/nport" > "$WORK/nport.b3c"
fi
cat "$WORK/nport.b3c" > "$NT/nport"; sum "$NT/nport" > "$NT/nport.md5"
run odex HKMC_GPM
check "Audit B3: c-*.jnp rule passes ours-c.txt to odexcheck and saves ours=ours-c.txt in keep key" \
    bash -c "[ '$RC' = 0 ] && grep -q 'odexcheck-args $WORK/in.odex $WORK/out --ours $NT/rules/HKMC_GPM/ours-c.txt' '$WORK/fake.log' && grep -q ' ours=ours-c.txt' '$KD/nport/HKMC_GPM.key'"
run odex HKMC_GPM
check "Audit B3: keep reuse of c-*.jnp port still passes ours-c.txt to odexcheck without running nport" \
    bash -c "[ '$RC' = 0 ] && [ ! -s '$WORK/nport.log' ] && grep -q 'odexcheck-args $WORK/in.odex $WORK/out --ours $NT/rules/HKMC_GPM/ours-c.txt' '$WORK/fake.log'"
cat "$WORK/nport.b3keep" > "$NT/nport"; sum "$NT/nport" > "$NT/nport.md5"; rm -f "$NT/rules/HKMC_GPM/ours-c.txt"

echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
