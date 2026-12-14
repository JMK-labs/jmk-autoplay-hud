#!/system/bin/sh
# Cluster text test: in P, with no phone projection and no guidance on the cluster, three test screens on the cluster turn-by-turn (15 s each), then the cluster is
# put back to the built-in navigation's own state. Nothing is installed. The record goes to jmk-cluster-probe.txt next to this file (copied there at the end).
# The script and the test run from a copy in the work folder, so nothing holds the USB open while the test runs.
[ -n "${PROBE_ROOT:-}" ] || export PATH=/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin   # a test run keeps its own PATH
R=${PROBE_ROOT:-}
W=$R/data/local/tmp/c-probe
if [ "${1:-}" != --in-work ]; then
    U=${0%/*}; [ "$U" = "$0" ] && U=.
    rm -rf "$W"; mkdir -p "$W/ad/dalvik-cache" && cat "$0" > "$W/NEMESIS.sh" && cat "$U/p.dex" > "$W/p.dex" || {
        echo "$(date) cluster text test: not started (no work folder, or p.dex missing)" >> "$U/jmk-cluster-probe.txt" 2>/dev/null; rm -rf "$W"; sync; exit 1; }
    cd /
    exec "${PROBE_SH:-/system/bin/sh}" "$W/NEMESIS.sh" --in-work "$U"
fi
U=$2
LOG=$U/jmk-cluster-probe.txt
REC=$W/rec
APP=${PROBE_APP:-/system/bin/app_process}
MAPD=$R/data/nemesis/apps/jmk-map-menu
ST=$R/data/local/tmp/jmk-autoplay/status
GUIDE=$R/data/nemesis/jmk-autoplay-hud/guide
STARTED=; PID=; BP=; PHONE=
say() { echo "$(date) $1" >> "$REC" 2>/dev/null; echo "$1"; }
bounded() {   # bounded <seconds> <command...>: the command's exit code, 124 when it did not end in time (then it is stopped)
    local lim=$1 n=0 rc
    shift
    "$@" &
    BP=$!
    while kill -0 "$BP" 2>/dev/null && [ $n -lt "$lim" ]; do sleep 1; n=$((n + 1)); done
    if ours "$BP"; then stopvm "$BP"; wait "$BP" 2>/dev/null; BP=; return 124; fi
    wait "$BP"; rc=$?; BP=; return $rc
}
askpark() { export ANDROID_DATA=$MAPD/var CLASSPATH=$MAPD/bin/mapmenu.dex; exec "$APP" /system/bin jmkmap.Ops park --strict > "$W/park.out" 2>/dev/null </dev/null; }   # always run with & (exec: the pid is the VM)
park() {   # 0 = P (the menu's strict answer: exit 0 and the line "park=p … strict=1"); within 8 s
    local rc l w=
    [ -f "$MAPD/bin/mapmenu.dex" ] || { PARK="no menu"; return 1; }
    rm -f "$W/park.out"; bounded 8 askpark; rc=$?   # no answer in 8 s = not P (the safe side)
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in park=*) w=$l ;; esac; done < "$W/park.out" 2>/dev/null
    PARK="$w (exit $rc)"
    [ "$rc" = 0 ] || return 1
    case "$w" in "park=p "*strict=1*) return 0 ;; esac
    return 1
}
nophone() {   # 0 = no phone projection session (the AutoPlay status line session= is empty, or there is no AutoPlay); a status whose writer is gone is not believed
    local l s= p=
    PH="a phone projection is connected"
    [ -f "$ST" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in session=*) s=${l#session=} ;; pid=*) p=${l#pid=} ;; esac; done < "$ST"
    [ -n "$p" ] && ! kill -0 "$p" 2>/dev/null && { PH="the AutoPlay status is old (its process is gone)"; return 1; }
    [ -z "$s" ]
}
noguide() {   # 0 = no guidance on the cluster from a phone (the turn-by-turn add-on's guide file, when there is one, is not guiding); wired phones show only here
    local l s=
    [ -f "$GUIDE" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in state=*) s=${l#state=} ;; esac; done < "$GUIDE"
    [ "$s" != guiding ]
}
stick() {   # 0 = the USB stick is still there. A wired phone shows in neither file above; on a car with one USB port it goes in only after the stick comes out
    [ -f "$U/NEMESIS.data" ]
}
phoneseen() {   # 0 = a phone may be in (the stick gone, or a phone session, or a status not believed); PHONE stays set once seen. Instant: runs every round, before P
    stick || { WHY="the USB stick is gone (a wired phone may come in)"; PHONE=1; return 0; }
    nophone || { WHY=$PH; PHONE=1; return 0; }
    return 1
}
allok() {   # 0 = the stick there, no phone, no guidance, P; WHY says which one is not. The phone signs come first, so a failing P answer never hides a phone
    phoneseen && return 1
    if ! noguide; then WHY="a guidance is on the cluster"; return 1; fi
    if ! park; then WHY="the car is not in P ($PARK)"; return 1; fi
    return 0
}
runp() { export ANDROID_DATA=$W/ad CLASSPATH=$W/p.dex; exec "$APP" /system/bin c.P "$@" </dev/null >/dev/null 2>&1; }   # always run with & (exec: the pid is the VM, so a kill reaches it)
ours() {   # 0 = pid $1 is alive and a child of this shell (the shell may have reaped it already, and the number may be someone else's now)
    local a b c pp rest
    kill -0 "$1" 2>/dev/null || return 1
    [ -r /proc/$$/stat ] || return 0   # no /proc (the Mac test): kill -0 only
    read -r a b c pp rest < "/proc/$1/stat" 2>/dev/null || return 1
    [ "$pp" = "$$" ]
}
stopvm() { ours "$1" && kill "$1" 2>/dev/null; sleep 1; ours "$1" && kill -9 "$1" 2>/dev/null; }   # only a child of ours
leave() {   # the record to the USB (only when the stick is still there), the work folder away
    stick && cat "$REC" >> "$LOG" 2>/dev/null
    rm -rf "$W"; sync
}
finish() {   # the end calls once more when the test did not end by itself
    [ -n "$STARTED" ] || return
    phoneseen >/dev/null   # the phone signs once more, now
    say "the end calls again${PHONE:+ (a phone may be in: alive and operation left to it)}"; bounded 30 runp end "$REC" ${PHONE:+phone}; say "end exit $?"
    STARTED=
}
quit() {
    say "stopped by a signal"
    [ -n "$BP" ] && stopvm "$BP"
    [ -n "$PID" ] && stopvm "$PID"
    finish; leave; exit 1
}
trap quit HUP INT TERM
say "cluster text test: start"
allok || { say "not started: $WHY"; leave; exit 1; }
rm -f "$W/stop" "$W/want" "$W/ok"
# The test asks (the file want, a number) before its start, before each screen, while a screen is up and before it says done. The script takes the ask
# (by rename), checks everything, and only when all is good answers ok with the same number (by rename): that check began after the ask.
# Any check not good: the stop file, no new screen, the test sends its end. No good answer for 6 s: the test clears its screen by itself (exit 7).
runp run "$REC" "$W" &
PID=$!; STARTED=1
why=
while kill -0 "$PID" 2>/dev/null; do
    [ -f "$W/want" ] || { sleep 1; kill -0 "$PID" 2>/dev/null || break; }
    n=; mv "$W/want" "$W/want.r" 2>/dev/null && { read -r n < "$W/want.r"; rm -f "$W/want.r"; }
    if allok; then [ -n "$n" ] && { echo "$n" > "$W/ok.t"; mv "$W/ok.t" "$W/ok"; }; continue; fi
    why=$WHY
    say "stopping: $why"
    phoneseen >/dev/null; sv=nophone; [ -n "$PHONE" ] && sv=phone   # the stop says "nophone" only when no phone sign is seen now; anything else (empty, cut, phone) = phone
    { echo "$sv" > "$W/stop.t" && mv "$W/stop.t" "$W/stop"; } 2>/dev/null || echo "$sv" > "$W/stop"
    n=0; while kill -0 "$PID" 2>/dev/null && [ $n -lt 10 ]; do sleep 1; n=$((n + 1)); done
    ours "$PID" && { say "the test did not stop in 10 s: stopped"; stopvm "$PID"; }
    break
done
wait "$PID"; rc=$?; PID=
say "test exit $rc"
case "$rc" in 0|3|4|5) STARTED= ;; esac   # 0 done, 3 check failed (nothing sent), 4 stopped and its end went, 5 done (a screen call failed, its end went); 6 = an end call failed: sent again
if [ "$rc" = 7 ]; then   # the test cleared its screen (no good check in time); alive and operation: by what a check sees now (a phone: left to it)
    [ -n "$why" ] || { WHY=; allok; why="no good check in time${WHY:+ ($WHY)}"; }
    say "the test cleared its screen: $why"
fi
finish
say "cluster text test: done"
leave
trap - HUP INT TERM
[ -z "$why" ] && [ "$rc" = 0 ]
