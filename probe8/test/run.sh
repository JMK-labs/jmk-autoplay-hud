#!/usr/bin/env bash
# Mac tests of the #8 cluster text test (never in the zip): the real P (host JVM) against a stand-in cluster that writes every call, the real NEMESIS.sh run by mksh
# (the car's shell) with a stand-in app_process (the menu's park answer from a file, P through the host JVM), a fake root.
here="$(cd "$(dirname "$0")" && pwd)"; SRC=$here/../src; PKG=$here/../pkg
SH=${PROBE_SH:-mksh}; command -v "$SH" >/dev/null || { echo "no $SH"; exit 1; }
T=$(mktemp -d "${TMPDIR:-/tmp}/probe8t.XXXXXX"); trap 'rm -rf "$T"' EXIT
PASS=0; FAIL=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
no() { echo "FAIL  $1"; FAIL=$((FAIL + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else no "$n"; fi; }
for k in "" 2 3; do mkdir -p "$T/cls$k"; javac -nowarn -d "$T/cls$k" "$here/fake$k/android/content/Context.java" "$here/fake$k/com/hkmc/cluster/NavigationCluster.java" "$SRC/c/P.java" 2>/dev/null || exit 1; done
cat > "$T/app_process" <<'S'
#!/bin/bash
shift; cls=$1; shift
if [ "$cls" = jmkmap.Ops ]; then
    strict=; [ "$1 $2" = "park --strict" ] && strict=" strict=1"
    case "$(cat "$FAKE_PARK" 2>/dev/null)" in
        p) echo "ops: park start"; echo "park=p P=1 speed=0 believed=1$strict"; echo "ops: park done rc=0"; exit 0 ;;
        nostrict) echo "park=p P=1 speed=0 believed=1"; exit 0 ;;
        pexit1) echo "park=p P=1 speed=0 believed=1 strict=1"; exit 1 ;;
        later) echo "park=later P=? speed=? believed=1 strict=1"; exit 2 ;;
        open) echo "park=open P=? speed=? believed=0"; exit 0 ;;
        hang) echo $$ > "$FAKE_PARK.pid"; exec sleep 40 ;;
        pslow) sleep 2; echo "park=p P=1 speed=0 believed=1$strict"; exit 0 ;;
        pslow7) sleep 7; echo "park=p P=1 speed=0 believed=1$strict"; exit 0 ;;
        *) echo "park=notp P=0 speed=3 believed=1 strict=1"; exit 1 ;;
    esac
fi
if [ "$cls" = c.P ]; then
    echo "$*" >> "$FAKE_PCALLS"
    [ "$1" = run ] && echo $$ > "$FAKE_PCALLS.pid"   # the pid the script must stop (this process becomes the JVM by exec)
    # stuck: the start goes, then nothing for 15 s, then a late screen; when the script's kill reaches this pid, the late screen never comes
    if [ "$1" = run ] && [ -n "$FAKE_RUN_STUCK" ]; then echo "alive true" >> "$FAKE_CALLS"; echo "op 1" >> "$FAKE_CALLS"; exec bash -c 'sleep 15; echo "tbt LATE" >> "$FAKE_CALLS"'; fi
    [ "$1" = run ] && [ -n "$FAKE_STOP_EARLY" ] && : > "$3/stop"
    exec java -cp "$TESTCP" c.P "$@"
fi
exit 99
S
chmod +x "$T/app_process"
setup() {   # setup <name>: a fresh root R and USB dir U (with a space in its name, as a stick may have)
    R=$T/$1; U="$R/usb stick"; rm -rf "$R"; mkdir -p "$U" "$R/data/nemesis/apps/jmk-map-menu/bin" "$R/data/local/tmp/jmk-autoplay" "$R/data/nemesis/jmk-autoplay-hud"
    : > "$R/data/nemesis/apps/jmk-map-menu/bin/mapmenu.dex"; cp "$PKG/NEMESIS.sh" "$PKG/NEMESIS.data" "$U/"; echo DEX > "$U/p.dex"
    printf 'state=ready\nsession=\n' > "$R/data/local/tmp/jmk-autoplay/status"; printf 'v=1\nstate=ended\n' > "$R/data/nemesis/jmk-autoplay-hud/guide"
    echo p > "$R/park"; : > "$R/calls"; : > "$R/pcalls"
}
go() {   # go [TESTCP]: run NEMESIS.sh; RC, SECS
    local t0=$(date +%s)
    env PROBE_ROOT="$R" PROBE_APP="$T/app_process" PROBE_SCREEN_MS=${SCREEN:-1500} FAKE_PARK="$R/park" FAKE_CALLS="$R/calls" FAKE_PCALLS="$R/pcalls" \
        TESTCP="${1:-$T/cls}" FAKE_RUN_STUCK="${STUCK:-}" FAKE_STOP_EARLY="${EARLY:-}" FAKE_FAIL_END="${FAILEND:-}" PROBE_SH="$SH" "$SH" "$U/NEMESIS.sh" > "$R/out" 2>&1; RC=$?; SECS=$(( $(date +%s) - t0 ))
}
REC() { cat "$U/jmk-cluster-probe.txt" 2>/dev/null; }
gone() {   # gone <seconds>: the test's process is not there, and after <seconds> no cluster call was added
    local n0; n0=$(wc -l < "$R/calls"); ! kill -0 "$(cat "$R/pcalls.pid")" 2>/dev/null || return 1; sleep "$1"; [ "$(wc -l < "$R/calls")" = "$n0" ]
}
after() {   # after <n> <command>: in the background, once screen <n> went to the cluster, run <command>; the calls so far go to $R/mark
    ( i=0; while [ "$(grep -c '^tbt 67' "$R/calls")" -lt "$1" ] && [ $i -lt 600 ]; do sleep 0.1; i=$((i + 1)); done; eval "$2"; wc -l < "$R/calls" > "$R/mark" ) &
}
noscreenafter() { [ "$(tail -n +$(( $(cat "$R/mark") + 1 )) "$R/calls" | grep -c '^tbt 67')" = 0 ]; }   # no screen went after the mark
endsent() { tail -3 "$R/calls" | tr '\n' '|' | grep -q '^tbt 8 0 0.0 0.0 -1 0 0 0 -1|alive true|op 1|$'; }   # the end's last three (the start's alive/op alone do not match)
endphone() { tail -1 "$R/calls" | tr '\n' '|' | grep -q '^tbt 8 0 0.0 0.0 -1 0 0 0 -1|$'; }   # a phone came in: the end stops at TBT 8
ROADHEX=$(java -cp "$T/cls" c.P bytes | awk '/screen 1 name/ {for (i=1;i<=NF;i++) if ($i ~ /^all=/) print substr($i,5)}')

# 1. the whole run in P, no phone, no guidance
setup full; go
check "P, no phone, no guidance: exit 0 (run by $SH)" test "$RC" = 0
check "  the order: the object, start (alive true, operation 1), screen 1 (TBT 0x43 right turn 150 m, the name)" bash -c "case '$(tr '\n' '|' < "$R/calls")' in 'new|alive true|op 1|tbt 67 0 0.0 150.0 0 0 0 0 0|cross ${ROADHEX}|'*) true ;; *) false ;; esac"
check "  three screens, then the end in order: empty name, blank list twice, TBT 8, alive true, operation 1 (the built-in navigation's own state)" bash -c "[ \$(grep -c '^tbt 67' '$R/calls') = 3 ] && [ \$(grep -c '^list f201430000' '$R/calls') = 3 ] && tail -6 '$R/calls' | tr '\n' '|' | grep -q '^cross |list f200|list f200|tbt 8 0 0.0 0.0 -1 0 0 0 -1|alive true|op 1|\$'"
check "  screen 2 is screen 1 ended by a NUL (00 00), screen 3 is screen 1 with one more character (X = 58 00), in the name and in the list frame" bash -c "a=\$(grep '^cross ' '$R/calls' | sed -n 1p); b=\$(grep '^cross ' '$R/calls' | sed -n 2p); c=\$(grep '^cross ' '$R/calls' | sed -n 3p); la=\$(grep '^list f2014300' '$R/calls' | sed -n 1p); lb=\$(grep '^list f2014300' '$R/calls' | sed -n 2p); lc=\$(grep '^list f2014300' '$R/calls' | sed -n 3p); [ \"\${b#\$a}\" = 0000 ] && [ \"\${c#\$a}\" = 5800 ] && [ \"\${lb#\$la}\" = 0000 ] && [ \"\${lc#\$la}\" = 5800 ]"
check "  the record on the USB (a folder name with a space) names every call with its result" bash -c "f='$U/jmk-cluster-probe.txt'; grep -q 'start: responseNaviAliveStatus(true) -> ok' \"\$f\" && [ \$(grep -c 'updateTPCrossroadName -> ok' \"\$f\") = 3 ] && grep -q 'name chars=6 bytes=12 head=.* last=U+0000' \"\$f\" && grep -q 'end: updateOperationStatus(1) -> ok' \"\$f\" && grep -q 'cluster text test: done' \"\$f\""
check "  nothing left in the work folder" test ! -e "$R/data/local/tmp/c-probe"

# 2. not started: not P, a gear that cannot be read, no strict word, P with a failing exit, later, no menu, the menu hangs
for m in notp open nostrict pexit1 later; do setup "s-$m"; echo $m > "$R/park"; go
    check "park answer '$m': not started, no cluster call" bash -c "[ $RC = 1 ] && [ ! -s '$R/calls' ] && grep -q 'not started: the car is not in P' \"$U/jmk-cluster-probe.txt\" && [ ! -e '$R/data/local/tmp/c-probe' ]"
done
setup nomenu; rm -f "$R/data/nemesis/apps/jmk-map-menu/bin/mapmenu.dex"; go
check "no menu: not started" bash -c "[ $RC = 1 ] && [ ! -s '$R/calls' ] && grep -q 'no menu' \"$U/jmk-cluster-probe.txt\""
setup hang; echo hang > "$R/park"; go
check "the menu's answer hangs: stopped after its 8 s limit, not started (took ${SECS} s)" bash -c "[ $RC = 1 ] && [ ! -s '$R/calls' ] && [ $SECS -le 12 ] && grep -q 'exit 124' \"$U/jmk-cluster-probe.txt\""
check "  the hung answer's process is gone (nothing of ours left on the car)" bash -c "! kill -0 \$(cat '$R/park.pid') 2>/dev/null"

# 3. not started: a phone connected, a guidance on the cluster
setup phone; printf 'state=connected\nsession=cp\n' > "$R/data/local/tmp/jmk-autoplay/status"; go
check "a phone projection connected: not started" bash -c "[ $RC = 1 ] && [ ! -s '$R/calls' ] && grep -q 'phone projection is connected' \"$U/jmk-cluster-probe.txt\""
setup guide; printf 'v=1\nstate=guiding\nproj=cp\n' > "$R/data/nemesis/jmk-autoplay-hud/guide"; go
check "a guidance on the cluster (wired too: the add-on's guide file): not started" bash -c "[ $RC = 1 ] && [ ! -s '$R/calls' ] && grep -q 'a guidance is on the cluster' \"$U/jmk-cluster-probe.txt\""

# 4. stopped during the run: P lost, a phone connected
setup lost; ( sleep 4; echo notp > "$R/park" ) & SCREEN=8000 go; wait
check "P lost during the run: stopped, the end calls sent, fewer than three screens, nothing left" bash -c "[ $RC != 0 ] && grep -q 'stopping: the car is not in P' \"$U/jmk-cluster-probe.txt\" && grep -q 'stop asked' \"$U/jmk-cluster-probe.txt\" && tail -3 '$R/calls' | tr '\n' '|' | grep -q '^tbt 8 0 0.0 0.0 -1 0 0 0 -1|alive true|op 1|\$' && [ \$(grep -c '^tbt 67' '$R/calls') -lt 3 ] && [ ! -e '$R/data/local/tmp/c-probe' ]"
setup ph2; ( sleep 4; printf 'session=aa\n' > "$R/data/local/tmp/jmk-autoplay/status" ) & SCREEN=8000 go; wait
check "a phone connected during the run: stopped, the end calls sent without the owner state (left to the phone)" bash -c "[ $RC != 0 ] && grep -q 'stopping: a phone projection is connected' \"$U/jmk-cluster-probe.txt\" && tail -1 '$R/calls' | grep -q '^tbt 8 0 0.0 0.0 -1 0 0 0 -1\$' && grep -q 'alive and operation left to it' \"$U/jmk-cluster-probe.txt\""

# 5. the stop asked before the start (a slow start): nothing sent
setup early; EARLY=1 go
check "a stop file before the start: no start, no screen, no end (nothing to undo)" bash -c "[ \"\$(tr '\n' '|' < '$R/calls')\" = 'new|' ] && grep -q 'nothing sent' \"$U/jmk-cluster-probe.txt\""

# 6. no cluster method / no cluster service
setup miss; go "$T/cls2"
check "a cluster method missing: no call, exit not 0, the record names it, no second end" bash -c "[ $RC != 0 ] && [ \"\$(tr '\n' '|' < '$R/calls')\" = '' ] && grep -q 'check: updateTPTurnListNew MISSING' \"$U/jmk-cluster-probe.txt\" && ! grep -q 'the end calls again' \"$U/jmk-cluster-probe.txt\""
setup nosvc; go "$T/cls3"
check "no cluster service (mService null): no call after the object, exit not 0, the record says so" bash -c "[ $RC != 0 ] && [ \"\$(tr '\n' '|' < '$R/calls')\" = 'new|' ] && grep -q 'check: no cluster service' \"$U/jmk-cluster-probe.txt\""

# 7. the record on the USB cannot be written (a read-only stick): the test still runs and ends; P itself without a record file
setup ro; mkdir "$U/jmk-cluster-probe.txt"; go
check "the USB record cannot be written: the run and its end calls still go (no record)" bash -c "[ \$(grep -c '^tbt 67' '$R/calls') = 3 ] && tail -3 '$R/calls' | tr '\n' '|' | grep -q '^tbt 8 0 0.0 0.0 -1 0 0 0 -1|alive true|op 1|\$'"
: > "$R/calls"; FAKE_CALLS="$R/calls" java -cp "$T/cls" c.P end "$R/no/such/dir/rec" > "$R/out2" 2>&1; rc2=$?
check "  P with a record file it cannot open: goes on without it, the end calls go (exit $rc2)" eval "[ $rc2 = 0 ] && grep -q 'no record file' '$R/out2' && endsent"

# 8. the test does not stop (stuck): stopped after 10 s, the end calls again
setup stuck; ( sleep 3; echo notp > "$R/park" ) & STUCK=1 go; wait
check "a stuck test after a stop: stopped 10 s later, then the end calls again (P end) (took ${SECS} s)" bash -c "grep -q 'did not stop in 10 s' \"$U/jmk-cluster-probe.txt\" && grep -q 'the end calls again' \"$U/jmk-cluster-probe.txt\" && grep -q '^end ' '$R/pcalls' && tail -3 '$R/calls' | tr '\n' '|' | grep -q '^tbt 8 0 0.0 0.0 -1 0 0 0 -1|alive true|op 1|\$' && [ ! -e '$R/data/local/tmp/c-probe' ]"
check "  the stuck test's process is gone, and its late screen never comes (5 s after the script ended)" gone 5

# 9. the script itself is stopped (a signal): the test is stopped, the end calls again, nothing left
setup sig
env PROBE_ROOT="$R" PROBE_APP="$T/app_process" PROBE_SCREEN_MS=8000 FAKE_PARK="$R/park" FAKE_CALLS="$R/calls" FAKE_PCALLS="$R/pcalls" TESTCP="$T/cls" PROBE_SH="$SH" "$SH" "$U/NEMESIS.sh" > "$R/out" 2>&1 &
sp=$!; sleep 5; kill -TERM $sp; wait $sp; RC=$?
check "a signal to the script: stopped, the end calls again, nothing left" bash -c "[ $RC != 0 ] && grep -q 'stopped by a signal' \"$U/jmk-cluster-probe.txt\" && grep -q '^end ' '$R/pcalls' && tail -3 '$R/calls' | tr '\n' '|' | grep -q '^tbt 8 0 0.0 0.0 -1 0 0 0 -1|alive true|op 1|\$' && [ ! -e '$R/data/local/tmp/c-probe' ]"
check "  the test's process is gone, and no screen comes after the end (5 s after the script ended)" gone 5

# 10. an end call fails: the end calls go once more (exit 6, resent)
setup endfail; : > "$R/failend"; FAILEND="$R/failend" go
check "an end call fails: test exit 6, the end calls again, the second end goes through" bash -c "grep -q 'test exit 6' \"$U/jmk-cluster-probe.txt\" && grep -q 'the end calls again' \"$U/jmk-cluster-probe.txt\" && grep -q 'end exit 0' \"$U/jmk-cluster-probe.txt\" && grep -q '^op 1 FAILED' '$R/calls' && tail -3 '$R/calls' | tr '\n' '|' | grep -q '^tbt 8 0 0.0 0.0 -1 0 0 0 -1|alive true|op 1|\$' && [ $RC != 0 ]"
setup stopfail; : > "$R/failend"; ( sleep 4; echo notp > "$R/park" ) & FAILEND="$R/failend" SCREEN=8000 go; wait
check "an end call fails after a stop: the end calls again" bash -c "grep -q 'test exit 6' \"$U/jmk-cluster-probe.txt\" && grep -q 'end exit 0' \"$U/jmk-cluster-probe.txt\" && tail -3 '$R/calls' | tr '\n' '|' | grep -q '^tbt 8 0 0.0 0.0 -1 0 0 0 -1|alive true|op 1|\$'"

# 11. P lost right after a screen: no screen after that (each screen waits for a check that began after its ask)
setup lost2; after 1 'echo notp > "$R/park"'; go; wait
check "P lost right after screen 1 (1.5 s screens): no screen after the loss, stopped, the end sent" eval "noscreenafter && [ $RC != 0 ] && grep -q 'stopping: the car is not in P' \"$U/jmk-cluster-probe.txt\" && endsent"
setup lost3; echo pslow > "$R/park"; after 1 'echo notp > "$R/park"'; SCREEN=6000 go; wait
check "P lost with a slow P answer (2 s): no screen after the loss, stopped, the end sent" eval "noscreenafter && [ $RC != 0 ] && grep -q 'stopping: the car is not in P' \"$U/jmk-cluster-probe.txt\" && endsent"
setup lost4; after 3 'echo notp > "$R/park"'; go; wait
check "P lost during the last screen: not 'done' with exit 0, the end sent" eval "[ $RC != 0 ] && grep -q 'stopping: the car is not in P' \"$U/jmk-cluster-probe.txt\" && grep -q 'test exit 4' \"$U/jmk-cluster-probe.txt\" && endsent"

# 12. a guidance starts during the run (a wired phone shows only in the add-on's guide file)
setup guide2; after 1 'printf "v=1\nstate=guiding\n" > "$R/data/nemesis/jmk-autoplay-hud/guide"'; go; wait
check "a guidance starts after screen 1: no screen after it, stopped, the end sent" eval "noscreenafter && [ $RC != 0 ] && grep -q 'stopping: a guidance is on the cluster' \"$U/jmk-cluster-probe.txt\" && endsent"

# 13. the P answer hangs during the run: no screen, stopped
setup hang2; after 1 'echo hang > "$R/park"'; go; wait
check "the P answer hangs after screen 1: no screen after it, stopped, the end sent, the hung answer gone" eval "noscreenafter && [ $RC != 0 ] && grep -q 'stopping: the car is not in P' \"$U/jmk-cluster-probe.txt\" && endsent && ! kill -0 \$(cat '$R/park.pid') 2>/dev/null"

# 14. the USB copy changes under the run (cut script, p.dex gone, as when the stick is pulled): the run goes on from the work folder copy
setup usb; after 1 ': > "$U/NEMESIS.sh"; rm -f "$U/p.dex"'; go; wait
check "the script on the USB cut and p.dex gone after screen 1: the run ends by itself, exit 0, three screens, the end sent" eval "[ $RC = 0 ] && [ \$(grep -c '^tbt 67' '$R/calls') = 3 ] && endsent && grep -q 'cluster text test: done' \"$U/jmk-cluster-probe.txt\" && [ ! -e '$R/data/local/tmp/c-probe' ]"

# 15. a signal while a P answer is being asked: that answer's process is stopped too
setup sig2
env PROBE_ROOT="$R" PROBE_APP="$T/app_process" PROBE_SCREEN_MS=8000 FAKE_PARK="$R/park" FAKE_CALLS="$R/calls" FAKE_PCALLS="$R/pcalls" TESTCP="$T/cls" PROBE_SH="$SH" "$SH" "$U/NEMESIS.sh" > "$R/out" 2>&1 &
sp=$!; after 1 'echo hang > "$R/park"'; i=0; while [ ! -s "$R/park.pid" ] && [ $i -lt 200 ]; do sleep 0.1; i=$((i + 1)); done; sleep 1; kill -TERM $sp; wait $sp; RC=$?; wait
check "a signal during a P answer: the answer's process is gone, the test's process is gone, the end sent" eval "[ $RC != 0 ] && ! kill -0 \$(cat '$R/park.pid') 2>/dev/null && ! kill -0 \$(cat '$R/pcalls.pid') 2>/dev/null && endsent && [ ! -e '$R/data/local/tmp/c-probe' ]"

# 16. the USB stick is pulled during the run (one port: a wired phone may come in next, unseen by the files): stopped, no screen after, owner state left
setup pulled; after 1 'rm -f "$U/NEMESIS.data"'; go; wait
check "the stick pulled after screen 1: stopped, no screen after, the end without the owner state, no record written to the empty place, nothing left" eval "noscreenafter && [ $RC != 0 ] && grep -q 'stopping: the USB stick is gone' '$R/out' && endphone && [ ! -e \"$U/jmk-cluster-probe.txt\" ] && [ ! -e '$R/data/local/tmp/c-probe' ]"

# 17. a screen stays up only while good checks keep coming: P answers turn slow (7 s, over the 6 s lease) after screen 1 -> cleared at once
setup lease; after 1 'echo pslow7 > "$R/park"'; SCREEN=40000 go; wait
check "P answers slower than the 6 s lease during a screen: cleared at once (exit 7), one screen, then the whole end (no phone)" eval "grep -q 'no good check for 6000 ms (screen 1)' \"$U/jmk-cluster-probe.txt\" && grep -q 'test exit 7' \"$U/jmk-cluster-probe.txt\" && [ \$(grep -c '^tbt 67' '$R/calls') = 1 ] && endsent && [ $SECS -lt 40 ] && [ $RC != 0 ]"
leasegap() {   # the record: ms from the last good check to the end's first call (the lease bound)
    awk '/checked again in/ {g=$1} /^[0-9]+ end$/ && !e {e=$1} END {print e - g}' "$U/jmk-cluster-probe.txt"
}
check "  from the last good check to the end: within the lease (+0.5 s) ($(leasegap) ms)" eval "[ \$(leasegap) -le 6500 ]"

# 17b. the same between screens (the gate before the next screen is under the lease too)
setup lease2; after 1 'sleep 1; echo pslow7 > "$R/park"'; SCREEN=3000 go; wait
check "P answers turn slow just before the gate of screen 2: no second screen, cleared within the lease ($(leasegap) ms)" eval "[ \$(grep -c '^tbt 67' '$R/calls') = 1 ] && grep -q 'no good check for 6000 ms' \"$U/jmk-cluster-probe.txt\" && [ \$(leasegap) -le 6500 ] && endsent"

# 17c. review 6's case: an answer from a check begun before the next ask is not taken as the gate's answer (numbered asks)
for d in 5.0 5.4 5.8; do
    setup num$d; echo pslow > "$R/park"; after 1 "sleep $d; echo notp > \"\$R/park\""; SCREEN=6000 go; wait
    check "P lost ${d} s after screen 1 with 2 s P answers: no screen after the loss, the end sent" eval "noscreenafter && [ $RC != 0 ] && endsent"
done

# 17d. a phone comes in while the answers are late: the test clears its screen, alive and operation left to the phone
setup leaseph; after 1 'echo pslow7 > "$R/park"; printf "state=connected\nsession=aa\n" > "$R/data/local/tmp/jmk-autoplay/status"'; SCREEN=40000 go; wait
check "late answers and a phone: the screen cleared, the end without alive and operation" eval "[ $RC != 0 ] && endphone && ! tail -n +\$(( \$(cat '$R/mark') + 1 )) '$R/calls' | grep -q '^alive true'"

# 17f. review 7's cases: a failing P answer must not hide a phone (the phone signs come first; once more before the end)
noaliveafter() { ! tail -n +$(( $(cat "$R/mark") + 1 )) "$R/calls" | grep -q '^alive true'; }
setup phA; after 1 'echo notp > "$R/park"; printf "state=connected\nsession=aa\n" > "$R/data/local/tmp/jmk-autoplay/status"'; SCREEN=8000 go; wait
check "P lost and a phone in together: the end without alive and operation" eval "[ $RC != 0 ] && endphone && noaliveafter"
setup phB; after 1 'echo hang > "$R/park"; printf "state=connected\nsession=aa\n" > "$R/data/local/tmp/jmk-autoplay/status"'; SCREEN=40000 go; wait
check "the P answer hangs and a phone comes in (the lease clears first): no alive and operation after it" eval "[ $RC != 0 ] && endphone && noaliveafter"

# 17e. the lease is renewed while good checks keep coming: a full run with 15 s screens
setup renew; SCREEN=15000 go
check "15 s screens with good checks: exit 0, three screens, the lease renewed during each screen ($(grep -c 'checked again in [0-9]* ms (screen' "$U/jmk-cluster-probe.txt" 2>/dev/null) times)" eval "[ $RC = 0 ] && [ \$(grep -c '^tbt 67' '$R/calls') = 3 ] && [ \$(grep -c 'checked again in [0-9]* ms (screen' \"$U/jmk-cluster-probe.txt\") -ge 9 ] && endsent"

# 18. the AutoPlay status whose process is gone is not believed
setup livest; printf 'pid=%s\nstate=ready\nsession=\n' $$ > "$R/data/local/tmp/jmk-autoplay/status"; go
check "an AutoPlay status whose process is alive, no session: runs (exit 0)" eval "[ $RC = 0 ] && [ \$(grep -c '^tbt 67' '$R/calls') = 3 ]"
setup oldst; printf 'pid=999999\nstate=ready\nsession=\n' > "$R/data/local/tmp/jmk-autoplay/status"; go
check "an AutoPlay status whose process is gone: not started" eval "[ $RC = 1 ] && [ ! -s '$R/calls' ] && grep -q 'the AutoPlay status is old' \"$U/jmk-cluster-probe.txt\""

echo "---- $PASS passed, $FAIL failed"
[ $FAIL = 0 ]
