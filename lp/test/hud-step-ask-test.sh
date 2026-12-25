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
cp "$PK/tools/hud-step" "$PK/tools/flag-off.sh" "$TL/"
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
if [ "$1" = portrec ]; then shift; echo "$@" >> "$FAKE_LOG.rec"; [ "$FAKE_REC" != no ] || { echo "do=refuse why=the set has no pack or recipe table"; exit 1; }; echo portrec=ok; exit 0; fi   # the record of a table piece, a log of its own too
if [ "$1" = odexcheck ]; then   # batch audit 12-24 C1: the look at a table piece's odex; its own log and no VM line, so the counts of the other questions stay theirs
    shift; echo "$@" >> "$FAKE_LOG.chk"; cat "$4" >> "$FAKE_LOG.chk"
    case "$FAKE_CHECK" in miss) echo "odex=miss why=stock class La/f; lost its preverified flag"; exit 10 ;; hang) sleep 4; exit 0 ;; blind) echo "do=refuse why=odexcheck: cannot read the stock odex x"; exit 1 ;; esac
    echo "odex=ok"; exit 0
fi
[ -n "$IN_MULTI" ] || echo "vm $1" >> "$FAKE_LOG.vm"   # one line per VM started
if [ "$1" = multi ]; then   # as the real one (HudMulti): each question by this same fake, its lines, then "multi: end"; the first answer that is not 0 ends it
    shift; k=0
    while [ "$1" = @ ]; do
        shift; v=$1; q=; n=0
        for w in "$@"; do [ "$w" = @ ] && break; n=$((n + 1)); done
        i=0; for w in "$@"; do i=$((i + 1)); [ $i -le $n ] || break; q="$q $w"; done   # no word of these tests holds a space
        shift $n; k=$((k + 1))
        IN_MULTI=1 sh "$0" $q; rc=$?
        [ "$FAKE_CUT" = $k ] && { kill -9 $$; }   # the VM dies after this answer's lines, before its end line
        echo "multi: end $k $v rc=$rc"; [ $rc = 0 ] || exit 0
    done
    exit 0
fi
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
    slowplan) echo $$ > "$FAKE_LOG.pid"; sleep 1.6 ;;
    garbled) echo "lol"; exit 0 ;;
    unknownset) echo "do=refuse why=Wireless AutoPlay needs an update (it does not know the set $set)"; exit 1 ;;
    firstfail) n=0; [ -f "$FAKE_LOG.n" ] && read -r n < "$FAKE_LOG.n"; echo $((n + 1)) > "$FAKE_LOG.n"; [ "$n" = 0 ] && { echo "hud-ask: no writable dalvik-cache"; exit 71; } ;;
esac
case "$verb" in
    unknown) if [ "$FAKE_MODE" = bad ]; then echo "app=HKMC_GPM code=deadbeef"; exit 11; fi; echo "unknown-code check: stock code read"; echo unknown=none; exit 0 ;;
    profile) echo "profile=p1 parts=a apps=HKMC_GPM libs= knobs=log lane_dist via=stock"; exit 0 ;;
    stale) [ "$FAKE_MODE" = fresh ] && { echo "stale=none"; exit 0; }; echo "stale=HKMC_GPM"; exit 12 ;;
    ports) echo "ports=ok"; exit 0 ;;
    canary) echo "done rc=0 why=nothing"; exit 0 ;;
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
    if [ -n "${FAKE_JUDGE_ON:-}" ]; then printf '# jmk flags seq=7\nhud_toll=0\nhud_judge=%s\n' "$FAKE_JUDGE_ON" > "$FLAGSF"; else printf '# jmk flags seq=7\nhud_toll=0\n' > "$FLAGSF"; fi   # the server's flags list
    rm -f "$WORK/out" "$WORK/askrun.log" "$WORK/fake.log.chk" "$WORK/fake.log.rec" "$WORK/fake.log.vm" "$WORK/fake.log.pid"; : > "$WORK/fake.log"; rm -f "$WORK/fake.log.n"
    OUT=$(env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims${FAST:+-fast} JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=${FAST:-1} JMK_HUD_ASK_GUARD2=${FAST:-2} FAKE_LOG=$WORK/fake.log FAKE_MODE="${FAKE_MODE:-}" FAKE_WANT="${FAKE_WANT:-}" FAKE_DELTA="${FAKE_DELTA:-}" FAKE_RECIPE="${FAKE_RECIPE:-}" FAKE_JUDGES="${FAKE_JUDGES:-}" FAKE_JUDGE_ON="${FAKE_JUDGE_ON:-}" FAKE_CUT="${FAKE_CUT:-}" JMK_HUD_BOOT_ASK="${BOOT:-}" ${JMK_SH:-sh} "$TL/hud-step" "$m" "$n" "$in" "$WORK/out" 2>&1); RC=$?
}
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }
LOGF=$R/data/nemesis/livepatch-jmk-autoplay-hud.log
want_dex=$(sum "$WORK/exp.dex"); want_so=$(sum "$WORK/exp.so"); want_rec=$(sum "$WORK/exp.rec")

# the answers
FAKE_MODE= FAKE_WANT=$want_dex run odex HKMC_GPM; check "odex: build answer -> 0 and an odex written" test $RC = 0 -a -s "$WORK/out"
check "  C1: the odex is held against the stock one (hud-ask odexcheck <stock> <ours> --ours <our packages>)" bash -c "grep -q '^$WORK/in.odex $WORK/out --ours ' '$WORK/fake.log.chk' && [ \$(grep -c '^L.*/\$' '$WORK/fake.log.chk') = 4 ]"
check "  and it has a record as a ported app has: --recipe table, the odex AutoPlay measures (--result), once" bash -c "[ \$(grep -c . '$WORK/fake.log.rec') = 1 ] && grep -q '^h18 HKMC_GPM 0 .* --recipe table .* --mode table --result $WORK/out' '$WORK/fake.log.rec'"
CPF=$R/data/nemesis/jmk-autoplay-hud.ports; rm -f "$CPF"
FAKE_REC=no FAKE_MODE= FAKE_WANT=$want_dex run odex HKMC_GPM; check "  no record could be made: built all the same, the log warns" bash -c "[ $RC = 0 ] && grep -q 'WARNING: Wireless AutoPlay made no record of HKMC_GPM' '$LOGF'"
FAKE_CHECK=miss FAKE_MODE= FAKE_WANT=$want_dex run odex HKMC_GPM; check "C1: a piece whose odex fails the check: stock (exit 10), no out, a record with no=odexcheck" bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && grep -q '^HKMC_GPM 10 table .* no=odexcheck\$' '$CPF'"
check "  AutoPlay is told: 10 with the reason, no --result" bash -c "grep -q '^h18 HKMC_GPM 10 .* --recipe table .* --why ' '$WORK/fake.log.rec' && ! grep -q -- '--result' '$WORK/fake.log.rec'"
check "  and the reason is in the log and in a report" bash -c "grep -q 'fails the on-car check (stock class La/f; lost' '$LOGF' && grep -q 'table-check-' '$LOGF'"
rm -f "$CPF"; FAKE_MODE= FAKE_WANT=$want_dex run odex HKMC_GPM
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
FAKE_WANT=0000 run odex HKMC_GPM; NA=$R/data/nemesis/jmk-autoplay-hud/no-answer
und() { [ $RC = 10 ] && [ ! -e "$WORK/out" ] && [ -f "$NA/$1" ]; }   # batch audit 12-24 C3: undecided: stock (10), nothing written, a mark for the next boot
check "odex: the chain gives another md5 than planned -> stock for now, a mark, no out" und HKMC_GPM
FAKE_MODE= FAKE_WANT=$want_so FAKE_DELTA=aaaaaaaaaaaa run lib libx.so "$WORK/in.so"; check "lib: build answer -> 0, the delta applied" test $RC = 0 -a "$(sum "$WORK/out")" = "$want_so"
FAKE_WANT=$want_so FAKE_DELTA=cccccccccccc run lib libx.so "$WORK/in.so"; check "lib: a piece lpatch refuses -> stock for now, a mark" und libx.so
FAKE_WANT=$want_so FAKE_DELTA=dddddddddddd run lib libx.so "$WORK/in.so"; check "lib: a piece this package does not carry -> stock for now, a mark, 'missing patch'" test $RC = 10 -a -f "$NA/libx.so" -a ! -e "$WORK/out"
has "missing patch dddddddddddd" && ok "  names it" || fail "  names it"
FAKE_WANT=$want_rec run recipes libx.so "$WORK/in.so"; check "recipes: build answer -> 0, the recipe applied and checked" test $RC = 0 -a "$(sum "$WORK/out")" = "$want_rec"
FAKE_WANT=none run recipes libx.so "$WORK/in.so"; check "recipes: want=none -> no md5 gate, 0" test $RC = 0
FAKE_WANT=0000 run recipes libx.so "$WORK/in.so"; check "recipes: another md5 than planned -> stock for now, a mark" und libx.so
FAKE_WANT=0000 FAKE_RECIPE=carplay-lanes-iap2 run recipes libx.so "$WORK/in.so"; check "recipes: the lane recipe's failure is a pass-through (10), nothing written" test $RC = 10 -a ! -e "$WORK/out"
FAKE_WANT=none FAKE_RECIPE=nosuch run recipes libx.so "$WORK/in.so"; check "recipes: a recipe this package does not carry -> 1" test $RC = 1 -a ! -e "$WORK/out"
FAKE_MODE=pass run odex HKMC_GPM; check "hud-ask says pass (10) -> 10, nothing written" test $RC = 10 -a ! -e "$WORK/out"
has "no profile fits" && ok "  with its reason" || fail "  with its reason"
FAKE_MODE=refuse run odex HKMC_GPM; check "hud-ask cannot read the stock files now -> stock for now, a mark" und HKMC_GPM
has "cannot read this unit's stock files" && ok "  the last line is the reason" || fail "  the last line is the reason"

# batch audit 12-24 C3: no answer leaves the app stock with a mark (a refusal ended the whole update; NEMESIS 1.17.4 then put the old files back); in a repair it is a refusal: what is mounted stays
for m in nodex nocache killed hang garbled; do
    FAKE_MODE=$m run odex HKMC_GPM; check "no answer ($m): stock for now (10), a mark, no out" und HKMC_GPM
    has "no answer from hud-ask" && ok "  ($m) the reason line says so" || fail "  ($m) the reason line says so"
    check "  ($m) hud-ask was asked twice (one more try)" test "$(grep -c . "$WORK/fake.log")" = 2
done
check "  a report no-answer-<name> goes out" bash -c "grep -q 'no-answer-HKMC_GPM' '$LOGF'"
rm -rf "${NA:?}"; for m in garbled refuse; do JMK_IN_REPAIR=1 FAKE_MODE=$m run odex HKMC_GPM; check "in a repair ($m): refused (exit 1), no mark, no out" test $RC = 1 -a ! -e "$NA/HKMC_GPM" -a ! -e "$WORK/out"; done
FAKE_MODE=garbled run odex HKMC_DiPO; check "an app that can carry the bridge: the bridge is closed for this build, with that reason" bash -c "[ $RC = 10 ] && grep -q ' app=HKMC_DiPO why=no answer for HKMC_DiPO' '$R/data/nemesis/jmk-autoplay-hud/bridge-off'"; rm -f "$R/data/nemesis/jmk-autoplay-hud/bridge-off"
FAKE_MODE=pass run odex HKMC_DiPO; check "  the next real answer (here: pass) takes the mark away" test $RC = 10 -a ! -e "$NA/HKMC_DiPO"
FAKE_CHECK=blind FAKE_WANT=$want_dex run odex HKMC_GPM; check "C1: the check could not look: not a verdict: stock for now, a mark, no odexcheck record" bash -c "[ $RC = 10 ] && [ -f '$NA/HKMC_GPM' ] && ! grep -qs 'no=odexcheck' '$R/data/nemesis/jmk-autoplay-hud.ports'"
# the parents' own words, NUL separated: only "livepatch repair" of a nemesis above is a repair
sed -n '/^in_repair() {/,/^}/p' "$TL/hud-step" | sed 's/p=\$PPID/p=77/' > "$WORK/inrep"; echo 'in_repair && echo repair || echo other' >> "$WORK/inrep"
rp() { mkdir -p "$R/proc/77"; echo "77 (nemesis) S 1 1 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 77 0" > "$R/proc/77/stat"; printf "$1" > "$R/proc/77/cmdline"; R=$R JMK_IN_REPAIR= ${JMK_SH:-bash} "$WORK/inrep"; rm -rf "${R:?}/proc/77"; }
check "in_repair: nemesis livepatch repair <id> = a repair; install, a zip named livepatch, nothing readable = none" test "$(rp 'nemesis\0livepatch\0repair\0jmk-autoplay-hud\0') $(rp 'nemesis\0install\0--update\0/x/livepatch/repair.zip\0') $(rp 'nemesis\0livepatch\0status\0') $(rp '')" = "repair other other other"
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
# judges once a boot (PROCESS-FLOWS 6x): the boot service's three questions (BOOT=1 = JMK_HUD_BOOT_ASK=1) start the judges VM once; every other caller asks as before; anything but the
# exact line of this boot, set, tools folder and AutoPlay = asked again
JK=$R/data/nemesis/jmk-autoplay-hud/judges-boot; BID=$R/proc/sys/kernel/random/boot_id; mkdir -p "${BID%/*}"
nj() { grep -c '^judges' "$WORK/fake.log"; }
fresh_boot() { rm -rf "${R:?}/data/nemesis/jmk-autoplay-hud/no-answer"; echo "boot-$1" > "$BID"; echo "dex one" > "$AP/bin/autoplay.dex"; printf 'id=jmk-autoplay\npackage-version=1.4.3\n' > "$AP/NEMESIS.data"; printf 'set h18\njudge j9 abcdef012345\nv 3\n' > "$BF"; rm -rf "$JK"; }
kept() { rm -f "$WORK/fk"; BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run profile; [ "$(nj)" = "${1:-1}" ] && grep -q '^profile j9 .*--build ' "$WORK/fake.log"; }   # kept [n]: the profile question asked judges n times and went the judge way
fresh_boot 1; kept 1; a=$?; BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run stale; b=$(nj)$RC; w1=$(grep -c "^stale j9 .*--build $BF\$" "$WORK/fake.log"); BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run ports; c=$(nj)$RC; w2=$(grep -c "^ports j9 .*--build $BF\$" "$WORK/fake.log")
check "one boot: profile asks judges, stale and ports take the kept answer (j9 --build all three, their own exits 12 and 0)" test "$a $b $w1 $c $w2" = "0 012 1 00 1"
check "  the kept line: one line, this boot, set, judge, AutoPlay's version, whole" bash -c "[ \$(grep -c . '$JK') = 1 ] && grep -q '^judges-boot 1 boot=boot-1 set=h18 judge=j9 tools=$TL step=.* autoplay=$AP ver=1.4.3 ask=.* dex=.* end\$' '$JK' && ! ls '$JK'.* >/dev/null 2>&1"
check "  the log says where the answer is from" grep -q 'judge: j9 with tools/p/build (set h18), as AutoPlay said earlier in this boot' "$LOGF"
fresh_boot 1; kept 1; echo boot-2 > "$BID"; check "another boot: asked again" kept 1; check "  and kept for that one" kept 0
echo "dex two" > "$AP/bin/autoplay.dex"; check "AutoPlay's dex replaced in this boot (same version words): asked again" kept 1
printf 'id=jmk-autoplay\npackage-version=1.4.4\n' > "$AP/NEMESIS.data"; check "AutoPlay's version changed: asked again" kept 1
echo "# changed" >> "$AP/bin/hud-ask"; check "AutoPlay's hud-ask changed: asked again" kept 1
echo "v 4" >> "$BF"; check "tools/p/build changed: asked again" kept 1
echo "# changed" >> "$TL/hud-step"; check "tools/hud-step changed (an update of this package): asked again" kept 1
mkdir -p "$R/data/nemesis/packages"; cp -R "$R/data/nemesis/apps/jmk-autoplay-hud" "$R/data/nemesis/packages/"; TL0=$TL; TL=$R/data/nemesis/packages/jmk-autoplay-hud/tools; check "the same tools in another folder: asked again" kept 1; TL=$TL0; rm -rf "$R/data/nemesis/packages/jmk-autoplay-hud"
kept 1; printf 'set h19\njudge j9 abcdef012345\nv 3\n' > "$BF"; echo h19 > "$TL/p/set"; check "another set in the same tools folder: asked again" kept 1; echo h18 > "$TL/p/set"
fresh_boot 3; kept 1; echo "dex old" > "$AP/bin/autoplay.dex"; BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j8 run stale
check "an AutoPlay without this judge comes in the same boot: asked, the set h18 (no --build), never the kept yes" bash -c "[ $(nj) = 1 ] && grep -q '^stale h18 ' '$WORK/fake.log' && ! grep -q -- '--build' '$WORK/fake.log'"
fresh_boot 4; kept 1; line=$(cat "$JK"); bads=0
for d in empty cut tail garbage binary twice judge; do
    case $d in empty) : > "$JK" ;; cut) printf '%s' "${line%% dex=*}" > "$JK" ;; tail) echo "$line x" > "$JK" ;; garbage) echo "judges=j9 build=1" > "$JK" ;; binary) head -c 4000 /dev/urandom > "$JK" ;; twice) printf 'x\n%s\n' "$line" > "$JK" ;; judge) echo "${line/judge=j9/judge=j8}" > "$JK" ;; esac
    kept 1 && [ "$(cat "$JK")" = "$line" ] || { bads=$((bads + 1)); echo "  damaged ($d): $(nj) $(cat "$JK" | cut -c1-80)"; }
done
check "a damaged kept line (empty, cut, a word more, garbage, binary, a line before it, another judge): asked, written whole again" test $bads = 0
rm -rf "$JK"; mkdir "$JK"; check "a folder in its place: asked, the answer as ever" kept 1; rm -rf "$JK"
fresh_boot 5; BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j8 run profile; a=$(nj); BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES= run profile; b=$(nj); BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=hang run profile
check "no such judge, an older AutoPlay, no answer in time: nothing kept, the set" bash -c "[ '$a$b$(nj)' = 111 ] && [ ! -e '$JK' ] && grep -q '^profile h18 ' '$WORK/fake.log'"
fresh_boot 6; rm -f "$BID"; kept 1; a=$?; kept 1; check "no boot id: nothing kept, asked each time" test "$a$?$([ -e "$JK" ] && echo kept)" = 00
fresh_boot 7; rm -f "$AP/bin/autoplay.dex"; kept 1; check "AutoPlay's dex cannot be read: nothing kept" test ! -e "$JK"
fresh_boot 8; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run profile; a=$(nj)$([ -e "$JK" ] && echo kept); BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; b=$(nj)$([ -e "$JK" ] && echo kept); BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run unknown
check "not the boot service's questions (the postinstall's profile; a build step; unknown): nothing kept" test "$a $b $(nj)$([ -e "$JK" ] && echo kept)" = "1 1 1"
kept 1; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run profile; a=$(nj); BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; check "  nor taken: with a kept answer there they ask as before" test "$a$(nj)" = 11
BOOT=1 FAKE_JUDGE_ON=0 FAKE_JUDGES=j9 run stale; check "the switch goes off after a kept yes: the set at once, judges not asked" bash -c "[ $(nj) = 0 ] && grep -q '^stale h18 ' '$WORK/fake.log'"
rm -rf "$JK"
# the whole boot judgement: this package's real service, status script and hud-step over the fake hud-ask (one line per VM started)
P=$R/data/nemesis/apps/jmk-autoplay-hud; cp -R "$PK/svc" "$PK/scripts" "$P/"; printf 'id=jmk-autoplay-hud\npackage-version=0.8.4\n' > "$P/NEMESIS.data"; mkdir -p "$R/system/xbin"
printf '#!/bin/sh\n[ "$1 $2" = "livepatch status" ] && { echo "wrapper=1 safe=0"; echo "/system/app/HKMC_GPM.odex mounted"; }\n[ "$1 $2" = "livepatch repair" ] && echo "repair ${JMK_HUD_BOOT_ASK:-clean}" >> "$JMK_HUD_TEST_ROOT/nem.log"\nexit 0\n' > "$R/system/xbin/nemesis"; chmod +x "$R/system/xbin/nemesis"
{ cat "$WORK/shims"; echo 'getprop() { case "$1" in sys.boot_completed) echo 1 ;; ro.build.product) echo NEEV.KOR.0000.V039.001.260902 ;; esac; }; setprop() { :; }; am() { :; }; pm() { :; }; sleep() { command sleep 0.05; }'; } > "$WORK/shims-svc"
boot() {   # boot <hud-ask's mode>: the service once (its judgement); the VMs it started, one line each, in fake.log
    : > "$WORK/fake.log"; rm -f "$WORK/fake.log.vm"; printf '# jmk flags seq=7\nhud_judge=1\n' > "$FLAGSF"; touch "$R/data/nemesis/jmk-autoplay-hud/installed"
    env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims-svc JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE=1 FAKE_LOG=$WORK/fake.log FAKE_MODE=$1 FAKE_JUDGES=j9 FAKE_CUT="${FAKE_CUT:-}" ${JMK_SH:-sh} "$P/svc/hud.sh" > "$WORK/svc.out" 2>&1
}
vms() { local l o=; while read -r l; do o="$o ${l%% *}"; done < "$WORK/fake.log"; echo "${o# }"; }
fresh_boot 10; boot fresh; echo "      VMs of a boot judgement: $(vms) ($(grep -c . "$WORK/fake.log"))"
check "a boot of the real service: 4 VMs (judges once), state=active, nothing kept after it" bash -c "[ '$(vms)' = 'judges profile stale ports' ] && grep -q '^state=active' '$R/data/nemesis/jmk-autoplay-hud/status' && ! ls '$JK'* >/dev/null 2>&1"
fresh_boot 11; echo "judges-boot 1 left by a power cut" > "$JK"; echo x > "$JK.99"; boot fresh; check "  a kept line an earlier boot left goes first, the same 4 VMs" bash -c "[ '$(vms)' = 'judges profile stale ports' ] && ! ls '$JK'* >/dev/null 2>&1"
fresh_boot 12; echo "dex three" > "$AP/bin/autoplay.dex"; printf 'id=jmk-autoplay\npackage-version=1.4.5\n' > "$AP/NEMESIS.data"; boot fresh; check "  the boot after an update of AutoPlay: asked again, once" test "$(vms)" = "judges profile stale ports"
fresh_boot 13; rm -f "$R/nem.log"; boot ''; check "  a stale mount is found and named in the same judgement (failed, not later), the server's off switches asked after it too (audit D M3), nothing kept" bash -c "[ '$(vms)' = 'judges profile stale ports' ] && grep -q '^state=failed' '$R/data/nemesis/jmk-autoplay-hud/status' && ! ls '$JK'* >/dev/null 2>&1"
# ---- several questions in one VM (PROCESS-FLOWS 6x "one VM"): an AutoPlay whose hud-ask says "# multi 1". The same answers, exits, files and log lines as asked one by one
cp "$AP/bin/hud-ask" "$WORK/ask-old"; { head -1 "$WORK/ask-old"; echo '# multi 1'; tail -n +2 "$WORK/ask-old"; } > "$WORK/ask-new"
way() { cat "$WORK/ask-$1" > "$AP/bin/hud-ask"; }
nvm() { [ -f "$WORK/fake.log.vm" ] && grep -c . "$WORK/fake.log.vm" || echo 0; }
seen() {   # what a step leaves: exit, words, file, its log lines without the time and the work folder's number
    echo "rc=$RC"; echo "$OUT"; [ -e "$WORK/out" ] && sum "$WORK/out"
    [ "$1" = firstfail ] || sed -E 's/^.* hud-step /hud-step /; s/jmk-hud-step\.[0-9]+/W/g; /: one VM: no /d' "$LOGF"   # firstfail: the failed first try is the one VM's, so the words "try 1 / try 2" differ
}
{ cat "$WORK/shims"; echo 'sleep() { command sleep 0.05; }'; } > "$WORK/shims-fast"   # the guard then counts 0.05 s, 200 of them (no answer here hangs)
fresh_boot 20; diffs=0; vold=0; vnew=0; k=0
for j in j9 j8 ''; do for m in '' pass refuse garbled nodex firstfail; do for q in odex:HKMC_GPM lib:libx.so recipes:libx.so unknown: profile: stale: ports:; do
    in=$WORK/in.odex; w=$want_dex; case $q in lib*) in=$WORK/in.so; w=$want_so ;; recipes*) in=$WORK/in.so; w=$want_rec ;; esac
    for y in old new; do way $y; : > "$LOGF"; FAST=200 FAKE_MODE=$m FAKE_JUDGE_ON=1 FAKE_JUDGES=$j FAKE_WANT=$w run "${q%%:*}" "${q#*:}" "$in"; seen "$m" > "$WORK/seen.$y"; eval "v$y=\$((v$y + $(nvm)))"; done
    k=$((k + 1)); cmp -s "$WORK/seen.old" "$WORK/seen.new" || { diffs=$((diffs + 1)); echo "      differs: judges=$j mode=$m $q"; diff "$WORK/seen.old" "$WORK/seen.new" | head -5; }
done; done; done
check "one VM: $k steps (7 kinds of step, 6 kinds of answer, 3 judge lists): exit, words, file and log lines as asked one by one" test $diffs = 0
echo "      VMs of those steps: one by one $vold, in one VM $vnew"
way new; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; check "one VM: a build step starts 1 VM for judges and plan (was 2)" test "$(nvm)$RC" = 10
FAKE_JUDGE_ON= FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; check "  the judge switch off: plan alone, 1 VM, as before" bash -c "[ $(nvm)$RC = 10 ] && ! grep -q multi '$WORK/fake.log.vm' && grep -q '^plan h18 ' '$WORK/fake.log'"
way old; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; check "  an AutoPlay without the line: asked one by one, no multi tried" bash -c "[ $(nvm)$RC = 20 ] && ! grep -q multi '$WORK/fake.log.vm'"
way new; a=; for x in 0 maybe ''; do printf 'hud_onevm=%s\n' "$x" > "$OVERF"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; a="$a $(nvm)$RC"; done; rm -f "$OVERF"
check "  the switch hud_onevm=0 (also another value, an empty one): one by one, though AutoPlay can" test "$a" = " 20 20 20"
mkdir "$OVERF"; BOOT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run profile; check "  a flags file that is not a plain file: off, nothing kept" test "$(nvm)|$([ -e "$JK" ] && echo kept)" = "2|"; rmdir "$OVERF"
echo hud_onev > "$OVERF"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; a=$(nvm)$RC; : > "$OVERF"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; a="$a $(nvm)$RC"; rm -f "$OVERF"
mv "$TL/flag-off.sh" "$WORK/flag-off.keep"; FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; a="$a $(nvm)$RC"; mv "$WORK/flag-off.keep" "$TL/flag-off.sh"
check "  a damaged line, an empty file, no tools/flag-off.sh in the package: off, one by one, built" test "$a" = "20 20 20"
sed -n '/^ends_said()/p;/^multi_said()/p' "$TL/hud-step" > "$WORK/said.sh"; check "  a look before the VM has made its answer file, and no file at all: not a word printed" test -z "$(ASKOUT=$WORK/none W=$WORK/none ${JMK_SH:-sh} -c '. "$1"; ends_said; multi_said x; [ "$ENDS" = 0 ] || echo "$ENDS"' x "$WORK/said.sh" 2>&1)"
way new; FAKE_CUT=2 FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; check "  the VM dies before plan's end line: the judges answer is used, plan is asked alone, built" bash -c "[ $(nvm)$RC = 20 ] && [ $(nj) = 1 ]"
FAKE_CUT=1 FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; check "  it dies at the first one: both asked alone, built" test "$(nvm)$RC" = 30
FAKE_MODE=hang FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 run odex HKMC_GPM; check "  plan hangs: stopped at the guard, then alone with both guards, then undecided (stock for now, a mark)" bash -c "[ $(nvm)$RC = 310 ] && [ ! -e '$WORK/out' ]"
( sleep 1.2; p=; for i in 1 2 3 4 5 6 7 8 9 10; do p=$(ps -A -o pid=,command= | grep "$TL/hud-step odex HKMC_GPM" | grep -v grep | { read -r a b; echo "$a"; }); [ -n "$p" ] && break; sleep 0.1; done; kill -TERM "$p" ) &
FAKE_MODE=slowplan FAKE_JUDGE_ON=1 FAKE_JUDGES=j9 FAKE_WANT=$want_dex run odex HKMC_GPM; wait
check "  a TERM while plan is asked in it: refused (exit 1, nothing cached, nothing built), as when plan is asked alone; no portok, no portrec" bash -c "[ $RC = 1 ] && [ ! -e '$WORK/out' ] && ! grep -qE '^port(ok|rec)' '$WORK/fake.log'"
has "stopped by signal TERM" && ok "    its words" || fail "    its words" "$OUT"
fresh_boot 21; boot fresh; echo "      VMs of a boot judgement, one VM: $(tr '\n' ' ' < "$WORK/fake.log.vm")(questions: $(vms))"
check "one VM: a boot of the real service: 1 VM for judges, profile, stale and ports, state=active, nothing kept after it" bash -c "[ '$(vms)' = 'judges profile stale ports' ] && [ $(nvm) = 1 ] && grep -q '^state=active' '$R/data/nemesis/jmk-autoplay-hud/status' && ! ls '$JK'* >/dev/null 2>&1"
fresh_boot 26; echo hud_onevm=0 > "$OVERF"; boot fresh; check "  the switch off: 6 VMs, one question each, as before this version" test "$(vms)|$(nvm)" = "judges profile judges stale judges ports|6"; rm -f "$OVERF"
fresh_boot 22; boot ''; check "  a stale mount: found, state=failed; ports asked after it, alone in a second VM (audit D M3; $(vms), $(nvm) VMs)" bash -c "[ '$(vms)' = 'judges profile stale ports' ] && [ $(nvm) = 2 ] && grep -q '^state=failed' '$R/data/nemesis/jmk-autoplay-hud/status'"
fresh_boot 23; FAKE_CUT=3 boot fresh; check "  it dies at stale: profile is used, stale and ports asked alone (the kept judges answer), active" bash -c "[ '$(vms)' = 'judges profile stale stale ports' ] && [ $(nvm) = 3 ] && grep -q '^state=active' '$R/data/nemesis/jmk-autoplay-hud/status'"
fresh_boot 24; boot nodex; check "  no answer at all: asked one by one, the profile question had no answer: state=checking and says so, not failed, not locked (audit D M2)" bash -c "grep -q '^state=checking' '$R/data/nemesis/jmk-autoplay-hud/status' && grep -q '^reason=.*gave no answer' '$R/data/nemesis/jmk-autoplay-hud/status'"
echo boot-25 > "$BID"; echo boot-25 > "$R/data/nemesis/jmk-autoplay-hud/boot"; boot fresh; check "  the boot the install ran in: profile (with judges) first and alone, the others only when it says so" test "$(vms)|$(nvm)" = "judges profile stale ports|3"; rm -f "$R/data/nemesis/jmk-autoplay-hud/boot"
way old
rm -rf "$P/svc" "$P/scripts" "$BF" "$FLAGSF"
# audit 12-18 H1 (port_forget): an odex app whose answer is not port loses its .ports line (an nport line left there made lp-status repair at every boot while hud_nport
# is off); the other apps' lines stay; a refusal changes nothing (the old outputs stay); a lib step never touches the odex lines
PF=$R/data/nemesis/jmk-autoplay-hud.ports
pl() { echo "$1 0 $1 1765000000 R12 0123456789abcdef0123456789abcdef fedcba9876543210fedcba9876543210 h46 - odex fam=base ctx=on key=- fw=- eng=nport+89abcdef:0f1e2d3c deps=-"; }
{ pl HKMC_GPM; pl HKMC_DiPO; } > "$PF"; FAKE_WANT=$want_dex run odex HKMC_GPM
check "H1: the table builds HKMC_GPM (do=build): its .ports line goes, HKMC_DiPO's stays" bash -c "[ $RC = 0 ] && ! grep -q '^HKMC_GPM ' '$PF' && [ \$(grep -c '^HKMC_DiPO .*eng=nport+' '$PF') = 1 ] && grep -q 'port record of HKMC_GPM removed: not ported in this build (do=build)' '$LOGF'"
{ pl HKMC_GPM; pl HKMC_DiPO; } > "$PF"; FAKE_MODE=pass run odex HKMC_GPM
check "H1: the plan passes HKMC_GPM (exit 10): its .ports line goes" bash -c "[ $RC = 10 ] && ! grep -q '^HKMC_GPM ' '$PF' && grep -q '^HKMC_DiPO ' '$PF'"
{ pl HKMC_GPM; pl HKMC_DiPO; } > "$PF"; FAKE_MODE=refuse run odex HKMC_GPM
check "H1: not decided (stock for now): its .ports line goes, the other stays" bash -c "[ $RC = 10 ] && ! grep -q '^HKMC_GPM ' '$PF' && [ \$(grep -c 'eng=nport+' '$PF') = 1 ]"
{ pl HKMC_GPM; pl HKMC_DiPO; } > "$PF"; JMK_IN_REPAIR=1 FAKE_MODE=refuse run odex HKMC_GPM; check "  in a repair: refused, both lines stay" bash -c "[ $RC = 1 ] && [ \$(grep -c 'eng=nport+' '$PF') = 2 ]"
{ pl HKMC_GPM; pl HKMC_DiPO; } > "$PF"; FAKE_WANT=$want_so run lib libautoreceiver_infobank.so "$WORK/in.so"
check "H1: a lib step: the odex lines stay" bash -c "[ $RC = 0 ] && [ \$(grep -c 'eng=nport+' '$PF') = 2 ]"
rm -f "$PF"; FAKE_WANT=$want_dex run odex HKMC_GPM
check "H1: no .ports file: none is made" bash -c "[ $RC = 0 ] && [ ! -e '$PF' ] && ! ls '$PF'.* >/dev/null 2>&1"
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
