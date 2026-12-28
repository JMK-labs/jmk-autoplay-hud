#!/usr/bin/env bash
# Gemini 12-24, high 1 (PROCESS-FLOWS 6z.8 "left"): the ignition goes off, or another job begins, at EVERY point of our repair: before the first step, in each step, between two, in NEMESIS's commit, after it. The real service
# and the real hud-step; NEMESIS is a copy of its order of things (livepatch.c prepare, lp_commit; 1.17.3 one after another, 1.17.4 three at once and KILL for the rest when one says 1): the plan with todo / done, the
# leftovers of an earlier run taken over without a step, each file unlinked and renamed, the table written after the last. After each: every file is what the table says, all of one repair; no start is used up by a stop.
#   JMK_STOP_PTS="<points>": only these before the commit
#   JMK_STOP_LS=<another lp-status.sh>: the same with that one (the version before this rule falls in the commit)
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export JMK_FW_LIB=1; . "$here/hud-fw-test.sh"; PASS=0; FAILN=0
APPS="HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection"
cat > "$WORK/step-shims" <<'S'
md5() { command md5 -r "$1" 2>/dev/null || command md5sum "$1"; }
getprop() { :; }
setprop() { :; }
S
sed 's/^sleep() { :; }$/sleep() { command sleep 0.1; }/' "$WORK/shims" > "$WORK/shims.t"; cat "$WORK/shims.t" > "$WORK/shims"   # the service looks ten times a second
PIECE=$(ls "$here/../package/tools/p" | grep -E '^[0-9a-f]{12}$' | head -1)
cat > "$WORK/step-lpatch" <<'L'
#!/bin/sh
case "$1" in delta) cat "$3" > "$4"; echo patched >> "$4" ;; zipadd) cat "$3" > "$4" ;; esac
exit 0
L
cat > "$WORK/at" <<'A'
# at <point>: the thing happens here, once; the work goes on for a while, so the service has time to act
at() { [ "$(cat "$JMK_HUD_TEST_ROOT/stopat" 2>/dev/null)" = "$1" ] || return 0; echo "$1" > "$JMK_HUD_TEST_ROOT/reached"; rm -f "$JMK_HUD_TEST_ROOT/stopat"; echo "$(cat "$JMK_HUD_TEST_ROOT/say")" > "$JMK_HUD_TEST_ROOT/data/local/tmp/jmk-autoplay/status"; /bin/sleep 1.5; }
A
cat > "$WORK/ask" <<'H'
#!/bin/sh
. "$ATF"
case "$1" in
    plan) at "ask:$4"; w=; q=; for a in "$@"; do [ "$q" != --work ] || w=$a; q=$a; done
        grep -qx "$4" "$JMK_HUD_TEST_ROOT/off" 2>/dev/null && { echo "do=pass why=the build of $4 is off"; exit 10; }
        echo "code of $4" > "$w/d"; echo apk > "$w/a"; { cat "$w/d"; echo patched; } > "$w/m"; echo "delta=$PIECE"; echo "want=$(command md5 -q "$w/m" 2>/dev/null || md5sum "$w/m" | cut -d' ' -f1)"; echo "dex=$w/d"; echo "apk=$w/a"; echo do=build; exit 0 ;;
    odexcheck) echo odex=ok; exit 0 ;; portrec) echo portrec=ok; exit 0 ;;
esac
echo "do=refuse why=Wireless AutoPlay needs an update"; exit 1
H
cat > "$WORK/dexopt" <<'D'
#!/bin/bash
. "$ATF"; read -r _ _ a < "$2"; at "dexopt:$a"; /bin/sleep 0.2
printf 'dey\n036\0' > "$3"; printf '%0100d\n' 0 >> "$3"; echo "ours $a run $(cat "$JMK_HUD_TEST_ROOT/gen")" >> "$3"
D
cat > "$WORK/nemesis" <<'N'
#!/bin/bash
R=$JMK_HUD_TEST_ROOT; LP=$R/data/nemesis/livepatch; W=$LP/work/jmk-autoplay-hud; T5="HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection"
h() { command md5 -q "$1" 2>/dev/null || { set -- $(md5sum "$1"); echo "$1"; }; }
. "$ATF"
plan_save() { for a in $T5; do printf '/system/app/%s.odex\tkey\told\t%s\t9\t8\ta\t\tw\n' $a "$(cat "$W/st.$a")"; done > "$W/plan.t"; mv "$W/plan.t" "$W/plan"; }
tree() { local p; echo "$1"; for p in $(ps -A -o pid=,ppid= | while read -r p q; do [ "$q" = "$1" ] && echo $p; done); do tree $p; done; }
step() {   # step <App>: the real hud-step in tools/, its exit
    ( cd "$R/data/nemesis/apps/jmk-autoplay-hud/tools" && exec env JMK_IN_REPAIR=1 JMK_LR_SHIMS="$STEP_SHIMS" JMK_LPATCH="$STEP_LPATCH" sh "$R/data/nemesis/apps/jmk-autoplay-hud/tools/hud-step.real" odex "$1" "$R/system/app/$1.odex" "$W/new.$1" ) >> "$R/steps.log" 2>&1
}
ended() {   # ended <App> <exit>
    echo "$1 $2" >> "$R/steps.ran"
    case "$2" in 0) ;; 10) cp "$R/system/app/$1.odex" "$W/new.$1" ;; *) echo failed > "$W/st.$1"; plan_save; return 1 ;; esac
    echo done > "$W/st.$1"; plan_save; at "after:$1"
}
case "$1 $2" in
    "x build") mkdir -p "$LP/out"; for a in $T5; do echo "ours $a run 0" > "$LP/out/$a"; echo "/system/app/$a.odex /data/nemesis/livepatch/out/$a $(h "$R/system/app/$a.odex") $(h "$LP/out/$a")"; done > "$LP/table"; exit 0 ;;
    "livepatch status") echo "wrapper=1 safe=0"; while read -r t o s m k; do grep -qx "$t" "$R/up" 2>/dev/null && echo "$t mounted" || echo "$t unmounted"; done < "$LP/table"; exit 0 ;;
    "livepatch repair") ;;
    *) exit 0 ;;
esac
echo "run job=$NEMESIS_JOB" >> "$R/nem.log"; mkdir -p "$W"; at first
for a in $T5; do [ "$(cat "$W/st.$a" 2>/dev/null)" = done ] && [ -f "$W/new.$a" ] && echo "$a resumed" >> "$R/steps.ran" || echo todo > "$W/st.$a"; done; plan_save
if [ "$NVER" = 3 ]; then
    for a in $T5; do [ "$(cat "$W/st.$a")" = todo ] || continue; step $a; ended $a $? || exit 1; done
else   # three side by side; one says 1: the others are killed (KILL, no trap)
    q=; for a in $T5; do [ "$(cat "$W/st.$a")" = todo ] && q="$q $a"; done; set -- $q; run=
    while [ -n "$run" ] || [ $# -gt 0 ]; do
        while [ $# -gt 0 ] && [ "$(echo $run | wc -w)" -lt 3 ]; do step $1 & run="$run $1:$!"; shift; done
        n=; for r in $run; do
            if kill -0 ${r#*:} 2>/dev/null; then n="$n $r"; continue; fi
            wait ${r#*:}; if ! ended ${r%:*} $?; then for x in $run; do [ $x = $r ] || kill -9 $(tree ${x#*:}) 2>/dev/null; done; exit 1; fi
        done; run=$n; /bin/sleep 0.05
    done
fi
: > "$R/commit"; at commit:0; k=0
for a in $T5; do rm -f "$LP/out/$a"; at commit:$k.gone; mv "$W/new.$a" "$LP/out/$a"; k=$((k + 1)); at commit:$k; done
for a in $T5; do echo "/system/app/$a.odex /data/nemesis/livepatch/out/$a $(h "$R/system/app/$a.odex") $(h "$LP/out/$a")"; done > "$LP/table.t"; mv "$LP/table.t" "$LP/table"; at saved
rm -rf "${W:?}"; at swept; exit 0
N
chmod +x "$WORK/step-lpatch" "$WORK/ask" "$WORK/dexopt" "$WORK/nemesis"; export ATF=$WORK/at PIECE STEP_SHIMS=$WORK/step-shims STEP_LPATCH=$WORK/step-lpatch NVER
eval "$(declare -f car | sed '1s/car/car0/')"
car() {   # the car of hud-fw-test with the real step, this NEMESIS and a hud-ask; a firmware update has taken every target down
    car0; cp "$here/../package/tools/hud-step" "$P/tools/hud-step.real"; [ -z "$JMK_STOP_LS" ] || cp "$JMK_STOP_LS" "$P/scripts/lp-status.sh"
    mkdir -p "$T/system/bin" "$T/data/nemesis/apps/jmk-autoplay/bin"; cp "$WORK/dexopt" "$T/system/bin/dexopt"; cp "$WORK/ask" "$T/data/nemesis/apps/jmk-autoplay/bin/hud-ask"; cp "$WORK/nemesis" "$T/system/xbin/nemesis"
    printf 'id=jmk-autoplay\npackage-version=2.0.3\n' > "$T/data/nemesis/apps/jmk-autoplay/NEMESIS.data"; mkdir -p "$T/data/nemesis/livepatch/cache"
    JMK_HUD_TEST_ROOT=$T "$T/system/xbin/nemesis" x build; flash V040; boot; echo 1 > "$T/gen"; rm -f "$T/nem.log"
}
agree() {   # the table and the files: "whole <run>" | what is wrong
    local t o s m g= x bad=
    while read -r t o s m; do x=$T/data/nemesis/livepatch/out/${o##*/}; [ -f "$x" ] || { bad="$bad ${o##*/}:gone"; continue; }
        [ "$(hash "$x")" = "$m" ] || bad="$bad ${o##*/}:not-the-table's"; g="$g $(tr -d '\0' < "$x" | sed -n 's/^.*run //p')"; done < "$T/data/nemesis/livepatch/table"
    [ -z "$bad" ] || { echo "$bad"; return; }; set -- $(printf '%s\n' $g | sort -u); echo "whole $*"
}
PTS=${JMK_STOP_PTS:-"first ask:HKMC_GPM dexopt:HKMC_GPM after:HKMC_GPM ask:HKMC_DiPO dexopt:HKMC_DiPO after:HKMC_DiPO dexopt:Iap2ServerApp after:Iap2ServerApp dexopt:HKMC_Navi_ExSL after:HKMC_Navi_ExSL ask:PhoneProjection dexopt:PhoneProjection after:PhoneProjection"}
CPT="commit:0 commit:0.gone commit:1 commit:2 commit:2.gone commit:4 commit:5 saved swept"
for NVER in 3 4; do
    echo "---- NEMESIS 1.17.$NVER: the ignition goes off"
    for p in $PTS $CPT; do
        car; echo "$p" > "$T/stopat"; echo power=down > "$T/say"; svc; s1="$(cat "$T/reached" 2>/dev/null) $(agree) $(cnt)"; [ -e "$T/commit" ] && c=1 || c=0
        case "$p:$c" in *:1) want="$p whole 1 1 done ok" ;; *) want="$p whole 0 0 started" ;; esac   # past its last step it ends whole; before, nothing has changed and the start is given back
        case "$p" in commit*|saved|swept) [ $c = 1 ] || want="(the commit was not reached)" ;; after:PhoneProjection) ;; *) [ $c = 0 ] || [ $NVER = 4 ] || want="(it went into the commit)" ;; esac   # three side by side: the last step may be over before this one, then it ends whole
        eq "  at $p" "$want" "$s1"
        [ $c = 0 ] || continue
        s2="$([ -e "$ST/repair-stop" ] && echo mark) $([ -z "$(ls "$T/data/local/tmp" | grep jmk-hud-step)" ] || [ $NVER = 4 ] || echo folder)"; eq "    nothing of the stop stays behind" " " "$s2"
        echo 2 > "$T/gen"; echo power=up > "$T/data/local/tmp/jmk-autoplay/status"; svc; eq "    the ignition on: it runs whole, the first start" "whole 2 1 done ok" "$(agree) $(cnt)"
    done
done
echo "---- a switch between a stopped repair and the next"
NVER=3; car; echo "after:HKMC_DiPO" > "$T/stopat"; echo power=down > "$T/say"; svc; echo HKMC_GPM > "$T/off"; : > "$T/steps.ran"; echo power=up > "$T/data/local/tmp/jmk-autoplay/status"; svc
eq "what the stopped one had finished is not taken over: every step runs, the app that was switched off is the stock file" "HKMC_GPM 10 HKMC_DiPO 0 Iap2ServerApp 0 HKMC_Navi_ExSL 0 PhoneProjection 0 stock" "$(tr '\n' ' ' < "$T/steps.ran")$(cmp -s "$T/data/nemesis/livepatch/out/HKMC_GPM" "$T/system/app/HKMC_GPM.odex" && echo stock || echo ours)"
echo "---- the mark is for one repair only"
car; echo "boot-9-other 1" > "$ST/repair-stop"; svc; eq "a mark of another boot, left by a power cut: the repair runs whole" "whole 1 1 done ok" "$(agree) $(cnt)"
echo "---- a NEMESIS that hangs"
hang() { car; sed "s/^: > \"\$R\/commit\"/$2/; s/^echo \"run job/$1\n&/" "$WORK/nemesis" > "$T/system/xbin/nemesis"; JMK_REPAIR_STALL=2 svc; }
hang '[ "$1 $2" != "livepatch repair" ] || { mkdir -p "$W"; for a in $T5; do echo todo > "$W\/st.$a"; done; plan_save; \/bin\/sleep 25; }' '&'
eq "  with work left: stopped, the files and the table as they were" "whole 0 yes" "$(agree) $(grep -q 'stopped with its whole tree' "$T/data/nemesis/jmk-autoplay-hud.log" && echo yes || echo no)"
# the steps before the commit show progress all the time (the log grows until the commit begins): the limit of 2 s is for the hang alone. Until 12-24 one step slower than 2 s on a busy Mac was taken for it
hang '( while [ -d "$R" ] && [ ! -e "$R\/commit" ]; do echo . >> "$R\/data\/nemesis\/livepatch-jmk-autoplay-hud.log"; \/bin\/sleep 0.3; done ) \&' '&; \/bin\/sleep 12'; s1=$(grep -q 'in its last part and is not stopped' "$T/data/nemesis/jmk-autoplay-hud.log" && echo left); i=0; while [ -d "$T/data/nemesis/livepatch/work/jmk-autoplay-hud" ] && [ $i -lt 120 ]; do /bin/sleep 0.5; i=$((i + 1)); done
eq "  with nothing left to make: never stopped, the service goes on, the commit ends whole" "left whole 1" "$s1 $(agree)"
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
