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
cp "$PK/tools/hud-step" "$PK/tools/port-report.sh" "$TL/"; printf '[nemesis]\npackage-version=9.9.9\n' > "$TL/../NEMESIS.data"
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
    port) case "$FAKE_SOPORT" in pass) echo "do=pass why=no recipe applies to $name"; exit 10 ;; refuse) echo "do=refuse why=the recipe x.r2 is not in the add-on's tools"; exit 1 ;; mute) exit 71 ;; esac
          echo "SO" > "$out"; echo "port ok $name x size=3 md5=y"; echo "do=written"; exit 0 ;;
esac
while [ $# -gt 0 ]; do [ "$1" = --work ] && work=$2; shift; done
case "$mode" in lib|recipes) echo "port switch: $name on"; echo "port=x"; echo "want=none"; echo do=port; exit 0 ;; esac
case "$FAKE_MODE" in slowplan) sleep 1.5 ;; esac
echo "APK" > "$work/stock.apk"
case "$FAKE_MODE" in
    table) echo "DEX" > "$work/d.$name"; echo "profile=xx part=${FAKE_PART:-p_tbt}"; echo "delta=aaaaaaaaaaaa"; echo "want=$FAKE_WANT"; echo "dex=$work/d.$name"; echo "apk=$work/stock.apk"; echo do=build; exit 0 ;;
    strange) echo "apk=$work/stock.apk"; echo do=whatever; exit 0 ;;
    nopack) echo "apk=$work/stock.apk"; echo do=port; exit 0 ;;
esac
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
    OUT=$(env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=2 JMK_HUD_ASK_GUARD2=3 \
        FAKE_LOG=$WORK/fake.log FAKE_VM_LOG=$WORK/vm.log FAKE_MODE="${FAKE_MODE:-}" FAKE_WANT="${FAKE_WANT:-}" FAKE_PACK="${FAKE_PACK:-}" \
        FAKE_VERIFY="${FAKE_VERIFY:-}" FAKE_SOPORT="${FAKE_SOPORT:-}" FAKE_PORTS="${FAKE_PORTS:-}" FAKE_PORTOK="${FAKE_PORTOK:-}" \
        FAKE_PORTREC="${FAKE_PORTREC:-}" FAKE_CTX="${FAKE_CTX:-}" FAKE_NCTX="${FAKE_NCTX:-}" FAKE_NHEAD="${FAKE_NHEAD:-}" \
        FAKE_PART="${FAKE_PART:-}" FAKE_DEPS="${FAKE_DEPS:-}" JMK_NPORT_DEPS_WALL="${DGUARD:-15}" \
        DEXOPT_MODE="${DEXOPT_MODE:-}" FAKE_NPORT="${FAKE_NPORT:-}" FAKE_NPORT_LOG=$WORK/nport.log \
        JMK_NPORT_GUARD=${NGUARD:-60} JMK_NPORT_WALL=${NWALL:-120} ${RUNSH:-${JMK_SH:-sh}} "$TL/hud-step" "$1" "$2" "$WORK/in.odex" "$WORK/out" 2>&1); RC=$?
}
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }
runbg() {
    rm -f "$WORK/out" "$WORK/nport.pid" "$WORK/ask.pid"; : > "$WORK/fake.log"; : > "$WORK/vm.log"; : > "$WORK/nport.log"; rm -f "$LOGF"
    env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=2 JMK_HUD_ASK_GUARD2=3 \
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
echo hud_nport=0 > "$FLAGS"
run odex HKMC_GPM
check "kill-switch hud_nport=0 in flags: exit 10 (pass-through), nport never runs, no out" \
    bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && [ ! -s '$WORK/nport.log' ] && [ ! -s '$WORK/vm.log' ]"
echo hud_nport=1 > "$FLAGS"; echo hud_nport=0 > "$FOVR"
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

FAKE_MODE=slowplan runbg HKMC_GPM; waitfor '^plan '; sleep 0.5; kill -TERM "$HP"; wait "$HP"; RC=$?
check "TERM before portok (during plan): exit 1, no portok/portrec, work dir cleaned" \
    bash -c "[ $RC = 1 ] && ! grep -qE '^(portok|portrec) ' '$WORK/fake.log' && [ ! -d '$R/data/local/tmp/jmk-hud-step.$HP' ]"

# ---- 9. Table plan, lib/recipes so_port, ports, unknown do=
printf 'DEX\n+aaaaaaaaaaaa\n' > "$WORK/exp.dex"
FAKE_MODE=table FAKE_WANT=$(sum "$WORK/exp.dex") run odex HKMC_GPM
check "table plan (do=build): exit 0, nport never run, no VM" bash -c "[ $RC = 0 ] && [ -s '$WORK/out' ] && [ ! -s '$WORK/nport.log' ] && [ ! -s '$WORK/vm.log' ]"
FAKE_MODE=strange run odex HKMC_GPM; check "unknown do=whatever: exit 10, nothing written" test $RC = 10 -a ! -e "$WORK/out"
run lib libx.so; check "lib do=port: hud-ask port writes out (0)" test $RC = 0 -a -s "$WORK/out"
FAKE_SOPORT=pass run lib libx.so; check "lib port pass: exit 10" test $RC = 10 -a ! -e "$WORK/out"
FAKE_SOPORT=refuse run lib libx.so; check "lib port refuse: exit 1" test $RC = 1 -a ! -e "$WORK/out"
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

# #7: unreadable flags file -> fail-safe OFF (exit 10, logged + reported)
rm -f "$FLAGS" "$FOVR" "$BOX"/* "$R/data/nemesis/jmk-autoplay-hud.reported"
echo hud_nport=1 > "$FLAGS"; chmod 000 "$FLAGS"
run odex HKMC_GPM
chmod 0644 "$FLAGS"; rm -f "$FLAGS"
check "audit #7: unreadable flags file fails safe to OFF (exit 10, nport not run, warning logged)" \
    bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && [ ! -s '$WORK/nport.log' ] && grep -q 'WARNING: nport_on:' '$LOGF'"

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

# round2 C: directory at flags path -> fail-safe OFF (logged + reported, nport not run)
rm -rf "$FLAGS" "$FOVR" "$BOX"/* "$R/data/nemesis/jmk-autoplay-hud.reported"
mkdir -p "$FLAGS"
run odex HKMC_GPM
rmdir "$FLAGS"
check "round2 C: directory at flags path fails safe to OFF (exit 10, nport not run, warning logged)" \
    bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && [ ! -s '$WORK/nport.log' ] && grep -q 'WARNING: nport_on:' '$LOGF'"
run ports x; check "hud-step ports: ok (0)" test $RC = 0
FAKE_PORTS=off run ports x; check "hud-step ports: off (13)" test $RC = 13

# ---- 10. Guard constants & keep-pin
check "nport guard: wall fence 120 s on car" grep -qF 'NPORT_WALL=120; [ -z "$R" ] || NPORT_WALL=${JMK_NPORT_WALL:-120}' "$PK/tools/hud-step"
PIN=$(sed -n '/# keep-pin-start/,/# keep-pin-end/p;/^make_odex() {/,/^}/p' "$PK/tools/hud-step" | python3 -I -c 'import sys,hashlib;print(hashlib.md5(sys.stdin.buffer.read()).hexdigest())')
check "keep: steps after nport and make_odex are pinned [$PIN]" test "$PIN" = 1868888b6a80962906bf0f8e8034df1a

echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
