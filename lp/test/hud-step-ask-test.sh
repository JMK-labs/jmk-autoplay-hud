#!/usr/bin/env bash
# tools/hud-step (the thin LivePatch exec step): it asks <AutoPlay>/bin/hud-ask and does what the answer lists. A FAKE hud-ask, lpatch and dexopt stand in (text files), so the test needs no stock
# file: it checks the step's own rules: what it runs for which answer, and that an answer that is missing, late, broken or unreadable is exit 1 with a reason (never 10, nothing in <out>).
here="$(cd "$(dirname "$0")" && pwd)"; PK="$here/../package"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hsask-test.XXXXXX"); trap 'rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
sum() { command md5 -r "$1" 2>/dev/null | { read -r a b; echo "$a"; } || md5sum "$1" | { read -r a b; echo "$a"; }; }
# the fakes
R=$WORK/car; TL=$R/data/nemesis/apps/jmk-autoplay-hud/tools; AP=$R/data/nemesis/apps/jmk-autoplay
mkdir -p "$TL/p" "$TL/recipes" "$AP/bin" "$R/system/bin" "$R/data/local/tmp"
cp "$PK/tools/hud-step" "$TL/hud-step"
echo h18 > "$TL/p/set"; for p in aaaaaaaaaaaa bbbbbbbbbbbb cccccccccccc; do echo "patch $p" > "$TL/p/$p"; done
echo "recipe" > "$TL/recipes/rec-a.recipe"; echo "recipe" > "$TL/recipes/carplay-lanes-iap2.recipe"
cat > "$WORK/lpatch" <<'L'
#!/bin/sh
case "$1" in
    delta) case "$2" in *cccccccccccc) exit 1 ;; esac; cp "$3" "$4"; echo "+${2##*/}" >> "$4" ;;
    zipadd) cat "$2" "$3" > "$4" ;;
    apply) case "$3" in *badlib*) exit 1 ;; esac; cp "$3" "$4"; echo applied >> "$4" ;;
    check) if grep -q applied "$3"; then echo "RESULT x status=APPLIED"; else echo "SPOT x status=original"; echo "RESULT x status=PATCHABLE"; fi ;;
esac
L
cat > "$R/system/bin/dexopt" <<'D'
#!/bin/bash
# the fake dexopt: DEXOPT_MODE ok (a header and enough bytes), fail (writes a part, exits 1), cut (exits 0 with a file too small), nomagic (exits 0, not an odex), empty (exits 0, nothing)
[ "$1" = --preopt ] || exit 0
case "$DEXOPT_MODE" in
    fail) printf 'dey\n036\0partial' > "$3"; exit 1 ;;
    cut) printf 'dey\n036\0' > "$3"; exit 0 ;;
    nomagic) cp "$2" "$3"; exit 0 ;;
    empty) : > "$3"; exit 0 ;;
    *) { printf 'dey\n036\0'; cat "$2"; head -c 200 /dev/zero; } > "$3"; exit 0 ;;
esac
D
cat > "$AP/bin/hud-ask" <<'H'
#!/bin/sh
# the fake: FAKE_MODE says what it does; the plan lines are those of the real one (PROCESS-FLOWS 5j)
echo "$@" >> "$FAKE_LOG"
if [ "$1" = judges ]; then   # next batch (the judge spec, PROCESS-FLOWS 6x): AutoPlay >= 1.3.6 lists its judgement ids; an older one does not know the verb
    case "$FAKE_JUDGES" in
        '') echo "do=refuse why=Wireless AutoPlay needs an update (it does not know the set --work)"; exit 1 ;;
        hang) sleep 4; exit 0 ;;
        *) echo "judges=$FAKE_JUDGES build=1"; exit 0 ;;
    esac
fi
verb=$1; shift; set=$1; shift
case "$FAKE_MODE" in
    nodex) echo "hud-ask: the Java dex is missing: x"; exit 73 ;;
    nocache) echo "hud-ask: no writable dalvik-cache"; exit 71 ;;
    killed) echo "hud-ask: the Java step died with signal 9 (exit 137), dex x"; exit 72 ;;
    hang) sleep 4; exit 0 ;;
    garbled) echo "lol"; exit 0 ;;
    unknownset) echo "do=refuse why=Wireless AutoPlay needs an update (it does not know the set $set)"; exit 1 ;;
    firstfail) n=0; [ -f "$FAKE_LOG.n" ] && read -r n < "$FAKE_LOG.n"; echo $((n + 1)) > "$FAKE_LOG.n"; [ "$n" = 0 ] && { echo "hud-ask: no writable dalvik-cache"; exit 71; } ;;
esac
case "$verb" in
    unknown) if [ "$FAKE_MODE" = bad ]; then echo "app=HKMC_GPM code=deadbeef"; exit 11; fi; echo "unknown-code check: stock code read"; echo unknown=none; exit 0 ;;
    profile) echo "profile=p1 parts=a apps=HKMC_GPM libs= knobs=log lane_dist via=stock"; exit 0 ;;
    stale) echo "stale=HKMC_GPM"; exit 12 ;;
esac
mode=$1; name=$2; in=$3; work=
while [ $# -gt 0 ]; do [ "$1" = --work ] && work=$2; shift; done
case "$FAKE_MODE" in
    pass) echo "do=pass why=no profile fits this firmware's stock code"; exit 10 ;;
    refuse) echo "do=refuse why=cannot read this unit's stock files"; exit 1 ;;
esac
case "$mode" in
    odex) echo "DEX" > "$work/d.$name"; echo "APK" > "$work/stock.apk"
          echo "choose profile=p1 parts=a"; echo "pin ok $name"; echo "delta=aaaaaaaaaaaa+bbbbbbbbbbbb"; echo "want=$FAKE_WANT"; echo "dex=$work/d.$name"; echo "apk=$work/stock.apk"; echo do=build; exit 0 ;;
    lib) echo "delta=${FAKE_DELTA:-aaaaaaaaaaaa}"; echo "want=$FAKE_WANT"; echo do=build; exit 0 ;;
    recipes) echo "recipe=${FAKE_RECIPE:-rec-a}"; echo "want=$FAKE_WANT"; echo do=build; exit 0 ;;
esac
exit 1
H
chmod +x "$WORK/lpatch" "$R/system/bin/dexopt" "$AP/bin/hud-ask" "$TL/hud-step"
printf 'md5() { command md5 -r "$1" 2>/dev/null; }\n' > "$WORK/shims"
# the judge switch is read from the flags files (hud-step judge_on, as lp-settings.sh flag_get); the property is never asked: a getprop that says 1 must not matter
printf 'getprop() { [ "$1" = persist.gen5w.hud.judge.on ] && echo "$FAKE_PROP_ON"; return 0; }\n' >> "$WORK/shims"
FLAGSF=$R/data/nemesis/jmk-updates/flags; OVERF=$R/data/nemesis/jmk-autoplay-hud/flags-override; mkdir -p "${FLAGSF%/*}" "${OVERF%/*}"
printf 'DEX\n+aaaaaaaaaaaa\n+bbbbbbbbbbbb\n' > "$WORK/exp.dex"
echo "LIBDATA" > "$WORK/in.so"; printf 'LIBDATA\n+aaaaaaaaaaaa\n' > "$WORK/exp.so"; printf 'LIBDATA\napplied\n' > "$WORK/exp.rec"
echo "ODEX" > "$WORK/in.odex"
run() {   # run <mode> <name> [in] [extra env words]: OUT (stdout), RC, the written file $WORK/out
    local m=$1 n=$2 in=${3:-$WORK/in.odex}
    if [ -n "${FAKE_JUDGE_ON:-}" ]; then printf 'hud_toll=0\nhud_judge=%s\n' "$FAKE_JUDGE_ON" > "$FLAGSF"; else printf 'hud_toll=0\n' > "$FLAGSF"; fi   # the server's flags list
    rm -f "$WORK/out" "$WORK/askrun.log"; : > "$WORK/fake.log"; rm -f "$WORK/fake.log.n"
    OUT=$(env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=1 JMK_HUD_ASK_GUARD2=2 FAKE_LOG=$WORK/fake.log FAKE_MODE="${FAKE_MODE:-}" FAKE_WANT="${FAKE_WANT:-}" FAKE_DELTA="${FAKE_DELTA:-}" FAKE_RECIPE="${FAKE_RECIPE:-}" FAKE_JUDGES="${FAKE_JUDGES:-}" FAKE_JUDGE_ON="${FAKE_JUDGE_ON:-}" ${JMK_SH:-sh} "$TL/hud-step" "$m" "$n" "$in" "$WORK/out" 2>&1); RC=$?
}
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }
LOGF=$R/data/nemesis/livepatch-jmk-autoplay-hud.log
want_dex=$(sum "$WORK/exp.dex"); want_so=$(sum "$WORK/exp.so"); want_rec=$(sum "$WORK/exp.rec")

# the answers
FAKE_MODE= FAKE_WANT=$want_dex run odex HKMC_GPM; check "odex: build answer -> 0 and an odex written" test $RC = 0 -a -s "$WORK/out"
check "  the code the chain made (both pieces in order) is in the apk" grep -q '^+bbbbbbbbbbbb$' "$WORK/out"
check "  hud-ask was asked once: plan <set> odex <name> <in>, with the work and tools folders" bash -c "[ \$(grep -c . '$WORK/fake.log') = 1 ] && grep -q '^plan h18 odex HKMC_GPM $WORK/in.odex --work .* --tools ' '$WORK/fake.log'"
check "  the log keeps hud-ask's lines" grep -q 'hud-ask: pin ok HKMC_GPM' "$LOGF"
check "  0.6.3: every question names our port records and outbox (--ports-dir, --outbox in this add-on's folder; AutoPlay 1.2.0)" bash -c "grep -q -- '--ports-dir $R/data/nemesis/jmk-autoplay-hud/ports' '$WORK/fake.log' && grep -q -- '--outbox $R/data/nemesis/jmk-autoplay-hud/outbox' '$WORK/fake.log'"
# a dexopt that fails or leaves a cut-off file: the target stays stock (10), nothing is written, the log says why; never a cached half odex
for dm in fail cut nomagic empty; do
    DEXOPT_MODE=$dm FAKE_MODE= FAKE_WANT=$want_dex run odex HKMC_GPM; check "dexopt $dm: exit 10 (the target stays stock), no out" test $RC = 10 -a ! -e "$WORK/out"
done
DEXOPT_MODE=fail FAKE_MODE= FAKE_WANT=$want_dex run odex HKMC_GPM; check "  the log line names the dexopt exit code" bash -c "grep -q 'dexopt failed for HKMC_GPM (exit 1): this target stays stock' '$R/data/nemesis/livepatch-jmk-autoplay-hud.log'"
DEXOPT_MODE=cut FAKE_MODE= FAKE_WANT=$want_dex run odex HKMC_GPM; check "  a cut-off odex says so" bash -c "grep -q 'is truncated' '$R/data/nemesis/livepatch-jmk-autoplay-hud.log'"
DEXOPT_MODE=ok FAKE_MODE= FAKE_WANT=$want_dex run odex HKMC_GPM; check "dexopt ok again: built (0)" test $RC = 0 -a -s "$WORK/out"
FAKE_WANT=0000 run odex HKMC_GPM; check "odex: the chain gives another md5 than planned -> 1, no out" test $RC = 1 -a ! -e "$WORK/out"
FAKE_MODE= FAKE_WANT=$want_so FAKE_DELTA=aaaaaaaaaaaa run lib libx.so "$WORK/in.so"; check "lib: build answer -> 0, the delta applied" test $RC = 0 -a "$(sum "$WORK/out")" = "$want_so"
FAKE_WANT=$want_so FAKE_DELTA=cccccccccccc run lib libx.so "$WORK/in.so"; check "lib: a piece lpatch refuses -> 1, no out" test $RC = 1 -a ! -e "$WORK/out"
FAKE_WANT=$want_so FAKE_DELTA=dddddddddddd run lib libx.so "$WORK/in.so"; check "lib: a piece this package does not carry -> 1, 'missing patch'" test $RC = 1 -a ! -e "$WORK/out"
has "missing patch dddddddddddd" && ok "  names it" || fail "  names it"
FAKE_WANT=$want_rec run recipes libx.so "$WORK/in.so"; check "recipes: build answer -> 0, the recipe applied and checked" test $RC = 0 -a "$(sum "$WORK/out")" = "$want_rec"
FAKE_WANT=none run recipes libx.so "$WORK/in.so"; check "recipes: want=none -> no md5 gate, 0" test $RC = 0
FAKE_WANT=0000 run recipes libx.so "$WORK/in.so"; check "recipes: another md5 than planned -> 1, no out" test $RC = 1 -a ! -e "$WORK/out"
FAKE_WANT=0000 FAKE_RECIPE=carplay-lanes-iap2 run recipes libx.so "$WORK/in.so"; check "recipes: the lane recipe's failure is a pass-through (10), nothing written" test $RC = 10 -a ! -e "$WORK/out"
FAKE_WANT=none FAKE_RECIPE=nosuch run recipes libx.so "$WORK/in.so"; check "recipes: a recipe this package does not carry -> 1" test $RC = 1 -a ! -e "$WORK/out"
FAKE_MODE=pass run odex HKMC_GPM; check "hud-ask says pass (10) -> 10, nothing written" test $RC = 10 -a ! -e "$WORK/out"
has "no profile fits" && ok "  with its reason" || fail "  with its reason"
FAKE_MODE=refuse run odex HKMC_GPM; check "hud-ask says refuse (1) -> 1 with its reason, nothing written" test $RC = 1 -a ! -e "$WORK/out"
has "cannot read this unit's stock files" && ok "  the last line is the reason" || fail "  the last line is the reason"

# no answer is never 10
for m in nodex nocache killed hang garbled; do
    FAKE_MODE=$m run odex HKMC_GPM; check "no answer ($m): exit 1, a reason line, no out, never 10" test $RC = 1 -a ! -e "$WORK/out"
    has "no answer from hud-ask" && ok "  ($m) the reason line says so" || fail "  ($m) the reason line says so"
    check "  ($m) hud-ask was asked twice (one more try)" test "$(grep -c . "$WORK/fake.log")" = 2
done
FAKE_MODE=unknownset run lib libx.so "$WORK/in.so"; check "unknown set: 1 with AutoPlay's own words, asked once" test $RC = 1 -a "$(grep -c . "$WORK/fake.log")" = 1
has "needs an update" && ok "  the words" || fail "  the words"
FAKE_MODE=firstfail FAKE_WANT=$want_dex run odex HKMC_GPM; check "first try without answer, second answers: built (0)" test $RC = 0 -a -s "$WORK/out"
# the folders
mv "$AP" "$AP.gone"; FAKE_MODE= run odex HKMC_GPM; check "no AutoPlay folder: exit 1, no out" test $RC = 1 -a ! -e "$WORK/out"
has "jmk-autoplay" && ok "  names Wireless AutoPlay" || fail "  names Wireless AutoPlay"
mkdir -p "$R/data/nemesis/packages"; mv "$AP.gone" "$R/data/nemesis/packages/jmk-autoplay"; FAKE_WANT=$want_dex run odex HKMC_GPM; check "AutoPlay under packages/ is found too" test $RC = 0
mv "$R/data/nemesis/packages/jmk-autoplay" "$AP"
mv "$TL/p/set" "$TL/p/set.off"; run odex HKMC_GPM; check "no tools/p/set: exit 1 (the table id is part of the package)" test $RC = 1 -a ! -e "$WORK/out"; mv "$TL/p/set.off" "$TL/p/set"
# the verbs
FAKE_MODE= run unknown; check "unknown: hud-ask's lines, exit 0" test $RC = 0 && has "unknown=none" && ok "  prints unknown=none" || fail "  prints unknown=none"
FAKE_MODE=bad run unknown; check "unknown: exit 11 and app=<App> code=<8 hex> last" test $RC = 11 && has "app=HKMC_GPM code=deadbeef" && ok "  names the code" || fail "  names the code"
FAKE_MODE= run profile; check "profile: the line, exit 0" test $RC = 0; has "profile=p1 parts=a apps=HKMC_GPM libs= knobs=log lane_dist via=stock" && ok "  with the knobs" || fail "  with the knobs"
FAKE_MODE= run stale; check "stale: exit 12 and the names" test $RC = 12; has "stale=HKMC_GPM" && ok "  names" || fail "  names"
FAKE_MODE=nodex run profile; check "profile without an answer: exit 1, never 10" test $RC = 1
FAKE_MODE=garbled run unknown; check "unknown with a garbled answer: exit 1" test $RC = 1
FAKE_MODE= run canary; check "canary (0.6.3, the settings service's child): hud-ask canary over our records and outbox, for this add-on" grep -q "^canary --ports-dir $R/data/nemesis/jmk-autoplay-hud/ports --outbox $R/data/nemesis/jmk-autoplay-hud/outbox --pkg jmk-autoplay-hud\$" "$WORK/fake.log"
# 0.7.1 (the judge spec v3, AutoPlay and HUD; PROCESS-FLOWS 6x, owner 12-16 "3가"): the judgement table in AutoPlay, tools/p/build here (set, judge, then only "v <hex>" values: no name);
# only under the server flag hud_judge=1 (default OFF), read from the flags files; every other case below goes back to the set
BF=$TL/p/build; printf 'set h18\njudge j9 abcdef012345\nv aaaaaaaaaaaa+bbbbbbbbbbbb\nv 14cfdda1314e78938b86c4771a3048fe\nv 3\n' > "$BF"
plan_line() { grep '^plan ' "$WORK/fake.log"; }
FAKE_JUDGE_ON= FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: the switch off -> the set (plan h18), no --build, judges never asked, built" bash -c "[ $RC = 0 ] && plan_line(){ grep '^plan ' '$WORK/fake.log'; }; plan_line | grep -q '^plan h18 ' && ! grep -q -- '--build' '$WORK/fake.log' && ! grep -q '^judges' '$WORK/fake.log'"
FAKE_JUDGE_ON= FAKE_PROP_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: the property says 1 but the flags list does not -> the set h18 (one source: the server's flag)" bash -c "[ $RC = 0 ] && grep -q '^plan h18 ' '$WORK/fake.log' && ! grep -q '^judges' '$WORK/fake.log'"
printf 'hud_judge=0\n' > "$OVERF"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; rm -f "$OVERF"
check "judge: the test car's flags-override hud_judge=0 wins over the list's 1 -> the set h18" bash -c "[ $RC = 0 ] && grep -q '^plan h18 ' '$WORK/fake.log' && ! grep -q '^judges' '$WORK/fake.log'"
FAKE_JUDGE_ON=1 FAKE_PROP_ON= FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge (review 12-16 #1): an update's builds, the property cleared by the old preuninstall, the list says 1 -> plan j9 with --build" bash -c "[ $RC = 0 ] && grep -q '^plan j9 odex HKMC_GPM .*--build $BF\$' '$WORK/fake.log'"
FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: on + build file + AutoPlay lists j9 -> plan j9 with --build tools/p/build, built" bash -c "[ $RC = 0 ] && grep -q '^judges' '$WORK/fake.log' && grep -q '^plan j9 odex HKMC_GPM .*--build $BF\$' '$WORK/fake.log'"
check "  the log says which path (judge: j9 with tools/p/build (set h18))" grep -q 'judge: j9 with tools/p/build (set h18)' "$LOGF"
FAKE_JUDGE_ON=1 FAKE_JUDGES='j8,j9' FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: ids with a comma (j8,j9) -> j9" grep -q '^plan j9 ' "$WORK/fake.log"
FAKE_JUDGE_ON=1 FAKE_JUDGES=j8 FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: AutoPlay lists only j8 -> the set h18, no --build" bash -c "[ $RC = 0 ] && grep -q '^plan h18 ' '$WORK/fake.log' && ! grep -q -- '--build' '$WORK/fake.log'"
FAKE_JUDGE_ON=1 FAKE_JUDGES= FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: an older AutoPlay (judges = exit 1 refuse) -> the set h18, built (never a refusal from the judges question)" bash -c "[ $RC = 0 ] && grep -q '^plan h18 ' '$WORK/fake.log'"
FAKE_JUDGE_ON=1 FAKE_JUDGES=hang FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: judges gives no answer in the guard -> the set h18, asked once only, built" bash -c "[ $RC = 0 ] && [ \$(grep -c '^judges' '$WORK/fake.log') = 1 ] && grep -q '^plan h18 ' '$WORK/fake.log'"
printf 'set h17\njudge j9 abcdef012345\n' > "$BF"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: a build file of another set (h17) -> the set h18, judges not asked" bash -c "[ $RC = 0 ] && grep -q '^plan h18 ' '$WORK/fake.log' && ! grep -q '^judges' '$WORK/fake.log'"
printf 'set h18\n' > "$BF"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: a build file without its judge line -> the set h18" bash -c "[ $RC = 0 ] && grep -q '^plan h18 ' '$WORK/fake.log'"
rm -f "$BF"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: no tools/p/build -> the set h18, judges not asked" bash -c "[ $RC = 0 ] && grep -q '^plan h18 ' '$WORK/fake.log' && ! grep -q '^judges' '$WORK/fake.log'"
printf 'set h18\njudge j9\n' > "$BF"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM
check "judge: a judge line without its hash (the pin) -> the set h18" bash -c "[ $RC = 0 ] && grep -q '^plan h18 ' '$WORK/fake.log'"
printf 'set h18\njudge j9 abcdef012345\n' > "$BF"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run unknown
check "judge: the verbs too (unknown j9 --build), exit 0" bash -c "[ $RC = 0 ] && grep -q '^unknown j9 .*--build $BF\$' '$WORK/fake.log'"
FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run canary
check "judge: canary asks no judges (no set in its question)" bash -c "! grep -q '^judges' '$WORK/fake.log'"
rm -f "$BF" "$FLAGSF"
# audit 12-18 H1 (port_forget): an odex app whose answer is not port loses its .ports line (an nport line left there made lp-status repair at every boot while hud_nport
# is off); the other apps' lines stay; a refusal changes nothing (the old outputs stay); a lib step never touches the odex lines
PF=$R/data/nemesis/jmk-autoplay-hud.ports
pl() { echo "$1 0 $1 1765000000 R12 0123456789abcdef0123456789abcdef fedcba9876543210fedcba9876543210 h46 - odex fam=base ctx=on key=- fw=- eng=nport+89abcdef:0f1e2d3c deps=-"; }
{ pl HKMC_GPM; pl HKMC_DiPO; } > "$PF"; FAKE_WANT=$want_dex run odex HKMC_GPM
check "H1: the table builds HKMC_GPM (do=build): its .ports line goes, HKMC_DiPO's stays" bash -c "[ $RC = 0 ] && ! grep -q '^HKMC_GPM ' '$PF' && [ \$(grep -c '^HKMC_DiPO .*eng=nport+' '$PF') = 1 ] && grep -q 'port record of HKMC_GPM removed: not ported in this build (do=build)' '$LOGF'"
{ pl HKMC_GPM; pl HKMC_DiPO; } > "$PF"; FAKE_MODE=pass run odex HKMC_GPM
check "H1: the plan passes HKMC_GPM (exit 10): its .ports line goes" bash -c "[ $RC = 10 ] && ! grep -q '^HKMC_GPM ' '$PF' && grep -q '^HKMC_DiPO ' '$PF'"
{ pl HKMC_GPM; pl HKMC_DiPO; } > "$PF"; FAKE_MODE=refuse run odex HKMC_GPM
check "H1: a refusal (exit 1): the .ports lines stay as they were" bash -c "[ $RC = 1 ] && [ \$(grep -c 'eng=nport+' '$PF') = 2 ]"
{ pl HKMC_GPM; pl HKMC_DiPO; } > "$PF"; FAKE_WANT=$want_so run lib libautoreceiver_infobank.so "$WORK/in.so"
check "H1: a lib step: the odex lines stay" bash -c "[ $RC = 0 ] && [ \$(grep -c 'eng=nport+' '$PF') = 2 ]"
rm -f "$PF"; FAKE_WANT=$want_dex run odex HKMC_GPM
check "H1: no .ports file: none is made" bash -c "[ $RC = 0 ] && [ ! -e '$PF' ] && ! ls '$PF'.* >/dev/null 2>&1"
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
