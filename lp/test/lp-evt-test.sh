#!/usr/bin/env bash
# lp/package scripts/lp-evt.sh and svc/hud.sh's reader: the EVT lines of the patched apps -> one count per day -> one report per counter once the day is over.
# Every case runs under sh and under mksh (the car's shell).
here="$(cd "$(dirname "$0")" && pwd)"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-lp-evt.XXXXXX"); trap 'rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
SHELLS="sh"; command -v mksh >/dev/null 2>&1 && SHELLS="sh mksh"
cat > "$WORK/shims" <<'SH'
date() { case "$1" in +%s) if [ -f "$JMK_HUD_TEST_ROOT/epoch" ]; then cat "$JMK_HUD_TEST_ROOT/epoch"; else echo 1795000000; fi ;; *) cat "$JMK_HUD_TEST_ROOT/date" ;; esac; }
getprop() { case "$1" in sys.boot_completed) echo 1 ;; ro.build.product) echo NEEV.KOR.0000.V039.001.260902 ;; *) : ;; esac; }
setprop() { :; }
sleep() { :; }
SH
car() {   # car <name>: a fresh root with the package copy and an outbox
    T=$WORK/car.$1; P=$T/data/nemesis/apps/jmk-autoplay-hud; rm -rf "$T"
    mkdir -p "$P" "$T/proc/sys/kernel/random" "$T/data/local/tmp/jmk-map-menu/outbox" "$T/data/nemesis/apps/jmk-autoplay" "$T/system/xbin"
    cp -R "$here/../package/." "$P/"
    printf 'id=jmk-autoplay-hud\npackage-version=0.3.2\n' > "$P/NEMESIS.data"
    echo boot-A > "$T/proc/sys/kernel/random/boot_id"
    echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    OUT=$T/data/local/tmp/jmk-map-menu/outbox; EV=$T/data/nemesis/jmk-autoplay-hud/evt
}
# run <shell> <commands>: the service libraries sourced in that shell, then the commands
run() {
    local sh=$1; shift
    env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims PKG=$P "$sh" -c '. "$PKG/scripts/lp-common.sh"; . "$PKG/scripts/lp-status.sh"; . "$PKG/scripts/lp-evt.sh"; '"$*" > "$WORK/out" 2>&1
}
count() { local f=$EV/$1/$2 n=; [ -f "$f" ] && read -r n < "$f"; echo "${n:-none}"; }
for SH in $SHELLS; do
    echo "== $SH"
    car a
    L1='I/JMKHUD  ( 1697): EVT tbt-end why=phone-stop proj=cp seq=1 pid=1697'
    L2='I/JMKHUD  ( 1697): EVT tbt-end why=other proj=cp trig=stock-ns seq=2 pid=1697'
    L3='I/JMKHUD  ( 1697): EVT cp-lanes n=3 app=apple-maps proj=cp seq=3 pid=1697'
    run $SH "evt_line '$L1'; evt_line '$L2'; evt_line '$L3'; evt_line 'I/JMKHUD  ( 1697): Route: ask zero st=0'"
    check "$SH: an end line is counted by why and proj" test "$(count 20261128 end.phone-stop.cp)" = 1
    check "$SH: why=other keeps the hook name" test "$(count 20261128 end.other.cp.stock-ns)" = 1
    check "$SH: a lanes line adds n by app and proj" test "$(count 20261128 lanes.apple-maps.cp)" = 3
    check "$SH: a line that is no EVT line is ignored" test "$(ls "$EV/20261128" | wc -l | tr -d ' ')" = 3
    run $SH "evt_line '$L1'; evt_line '$L2'; evt_line '$L3'"
    check "$SH: the replay of the same lines (a restarted logcat) counts nothing twice" test "$(count 20261128 end.phone-stop.cp)" = 1 -a "$(count 20261128 lanes.apple-maps.cp)" = 3
    run $SH "evt_line 'I/JMKHUD  ( 1697): EVT tbt-end why=phone-stop proj=cp seq=4 pid=1697'; evt_line 'I/JMKHUD  ( 2000): EVT tbt-end why=phone-stop proj=aa seq=1 pid=2000'"
    check "$SH: the next seq of the same process counts, another process counts on its own" test "$(count 20261128 end.phone-stop.cp)" = 2 -a "$(count 20261128 end.phone-stop.aa)" = 1
    run $SH "evt_line 'I/JMKHUD  ( 1697): EVT tbt-end why=Bad_Why proj=cp seq=9 pid=1697'; evt_line 'I/JMKHUD  ( 1697): EVT tbt-end why=other proj=cp trig=a/b seq=10 pid=1697'; evt_line 'I/JMKHUD  ( 1697): EVT tbt-end why=phone-stop proj=cp seq=x pid=1697'"
    check "$SH: a word that is not plain is not counted; a bad hook name becomes unknown; a bad seq is ignored" test "$(ls "$EV/20261128" | tr '\n' ' ')" = "end.other.cp.stock-ns end.other.cp.unknown end.phone-stop.aa end.phone-stop.cp lanes.apple-maps.cp "
    # a new boot: the seen marks go, the same pid and seq count again
    echo boot-B > "$T/proc/sys/kernel/random/boot_id"
    run $SH "evt_boot; evt_line '$L1'"
    check "$SH: a new boot clears the seen marks (a pid comes again)" test "$(count 20261128 end.phone-stop.cp)" = 3
    # the flush: today's counters stay, an earlier day goes out as ONE report per kind, the counters go only after MAP took the file
    run $SH "evt_flush"
    check "$SH: nothing goes out for today" test "$(ls "$OUT" | wc -l | tr -d ' ')" = 0
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"
    run $SH "evt_flush"
    check "$SH: the next day: one report per msg (end, lanes), not one per counter" test "$(ls "$OUT" | wc -l | tr -d ' ')" = 2
    f=$OUT/jmk-autoplay-hud-hud-20261128-end.json
    check "$SH: tbt end report: msg, type, period, every key as a line of the detail" bash -c "grep -q '\"msg\":\"hud: tbt end\"' $f && grep -q '\"type\":\"hud\"' $f && grep -q '\"period\":\"20261128\"' $f && grep -q 'day=2026-11-28 ver=0.3.2' $f && grep -qF 'why=phone-stop proj=cp n=3' $f && grep -qF 'why=other proj=cp trig=stock-ns n=1' $f && grep -qF 'why=other proj=cp trig=unknown n=1' $f && grep -qF 'why=phone-stop proj=aa n=1' $f"
    check "$SH: the detail is one JSON string with \\n between the lines (valid JSON)" bash -c "python3 -c \"import json,sys; d=json.load(open('$f')); assert d['detail'].count(chr(10))==4, d['detail']\""
    f=$OUT/jmk-autoplay-hud-hud-20261128-lanes.json
    check "$SH: lanes report: the exact msg, period and the app proj n line" bash -c "grep -q '\"msg\":\"cp lanes: 0x5204 seen\"' $f && grep -q '\"period\":\"20261128\"' $f && grep -qF 'app=apple-maps proj=cp n=3' $f"
    check "$SH: the counters stay until MAP takes the file (marker written, counter kept)" test "$(count 20261128 end.phone-stop.cp)" = 3 -a -f "$EV/20261128/.sent-end" -a -f "$EV/20261128/.sent-lanes"
    run $SH "evt_flush"
    check "$SH: a second flush with the files still there writes nothing new and keeps the counters" test "$(ls "$OUT" | wc -l | tr -d ' ')" = 2 -a "$(count 20261128 end.phone-stop.cp)" = 3
    rm -f "$OUT/jmk-autoplay-hud-hud-20261128-end.json"      # MAP took the tbt-end report
    run $SH "evt_flush"
    check "$SH: the taken kind's counters are gone, the other kind (file still waiting) keeps its own" test "$(count 20261128 end.phone-stop.cp)" = none -a "$(count 20261128 lanes.apple-maps.cp)" = 3
    rm -f "$OUT"/*
    run $SH "evt_flush"
    check "$SH: both taken: the day is gone, nothing is sent twice" test ! -d "$EV/20261128" -a "$(ls "$OUT" | wc -l | tr -d ' ')" = 0
    # no outbox: the counters stay, no marker
    car b; echo "Sat Nov 28 10:00:00 +09:00 2026" > "$T/date"
    run $SH "evt_line '$L1'"; echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; rmdir "$OUT"
    run $SH "evt_flush"
    check "$SH: without the MAP outbox the counter stays for later, no marker" test "$(count 20261128 end.phone-stop.cp)" = 1 -a ! -f "$EV/20261128/.sent-end"
    mkdir -p "$OUT"; run $SH "evt_flush"
    check "$SH: and goes out when the outbox is there" test -f "$OUT/jmk-autoplay-hud-hud-20261128-end.json"
    # a clock that is not set (before 2026) counts nothing
    car e; echo "Thu Jan  1 00:00:05 +09:00 1970" > "$T/date"; run $SH "evt_line '$L1'"
    check "$SH: a clock before 2026 (not set yet) counts nothing" test "$(ls "$EV" 2>/dev/null | grep -c '^1970')" = 0 -a ! -d "$EV/19700101"
    # year end and the date that cannot be read
    car c; echo "Thu Dec 31 23:59:59 +09:00 2026" > "$T/date"; run $SH "evt_line '$L1'"
    check "$SH: Dec 31 is its own day" test "$(count 20261231 end.phone-stop.cp)" = 1
    echo "garbage" > "$T/date"; run $SH "evt_line 'I/JMKHUD  ( 1697): EVT tbt-end why=phone-stop proj=cp seq=77 pid=1697'"
    check "$SH: a date that cannot be read counts nothing and does not fail" test "$(count 20261231 end.phone-stop.cp)" = 1
    # the reader through the service (one pass, the command replaced): lines in, counters out
    car d; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    printf 'I/JMKHUD  ( 1697): EVT tbt-end why=session-end proj=cp seq=1 pid=1697\nI/JMKHUD  ( 1697): EVT tbt-end why=session-end proj=cp seq=2 pid=1697\n' > "$T/lines"
    mkdir -p "$T/data/nemesis/jmk-autoplay-hud"; : > "$T/data/nemesis/jmk-autoplay-hud/installed"
    printf '#!/bin/sh\n[ "$1 $2" = "livepatch status" ] && printf "wrapper=1 safe=0\\n/system/app/HKMC_DiPO.odex mounted\\n"\nexit 0\n' > "$T/system/xbin/nemesis"; chmod +x "$T/system/xbin/nemesis"
    printf '#!/bin/sh\n[ "$1" = profile ] || exit 1\necho "profile=p1 parts=a b apps=HKMC_DiPO libs= knobs=log lane_dist cp_lanes cp_keepbt via=stock"\n' > "$P/tools/hud-step"; chmod +x "$P/tools/hud-step"
    env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims JMK_HUD_PKG=$P JMK_HUD_ONCE=1 JMK_HUD_EVT_CMD="cat $T/lines" "$SH" "$P/svc/hud.sh" > "$WORK/out" 2>&1
    check "$SH: the service reads the reader's lines (ONCE with a command) and counts them" test "$(count 20261128 end.session-end.cp)" = 2
    check "$SH: the service wrote the pid file of the reader" test -f "$T/data/nemesis/jmk-autoplay-hud/evt.pid"
    # the raw lane messages (the decoder's own counting lines) go into the daily "cp lanes: 0x5204 seen" report as one summary line; with no cp-lanes line at all they still make the report
    car w; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    R1='I/JMKHUD  ( 1697): EVT cp-raw res=ok layout=a why=- seq='
    R2='I/JMKHUD  ( 1697): EVT cp-raw res=bad layout=- why=tlv seq='
    run $SH "evt_line '${R1}1 pid=1697'; evt_line '${R1}2 pid=1697'; evt_line '${R1}3 pid=1697'; evt_line 'I/JMKHUD  ( 1697): EVT cp-raw res=ok layout=b why=- seq=4 pid=1697'; evt_line '${R2}5 pid=1697'; evt_line '${R2}6 pid=1697'; evt_line 'I/JMKHUD  ( 1697): EVT cp-raw res=bad layout=ab why=short seq=7 pid=1697'; evt_line '${R1}3 pid=1697'"
    check "$SH: raw lines are counted by result, layout and reason (a replayed seq counts once)" test "$(count 20261128 raw.ok.a)" = 3 -a "$(count 20261128 raw.ok.b)" = 1 -a "$(count 20261128 raw.bad.tlv)" = 2 -a "$(count 20261128 raw.bad.short)" = 1 -a "$(count 20261128 raw.bad.ab)" = none
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-lanes.json
    check "$SH: the lanes report exists with only raw counts, the exact msg, and the summary keys" bash -c "[ -f $f ] && grep -q '\"msg\":\"cp lanes: 0x5204 seen\"' $f && grep -qF 'raw_ok=4 raw_bad=3 bad_why=tlv layout=a' $f"
    check "$SH: no tbt-end report was made from raw lines" test ! -f "$OUT/jmk-autoplay-hud-hud-20261128-end.json"
    rm -f "$OUT/jmk-autoplay-hud-hud-20261128-lanes.json"; run $SH "evt_flush"
    check "$SH: once MAP took the file the raw counters go with the lanes counters" test ! -d "$EV/20261128"
    car v; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1697): EVT cp-lanes n=2 app=apple-maps proj=cp seq=1 pid=1697'; evt_line '${R1}2 pid=1697'"
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-lanes.json
    check "$SH: with a cp-lanes line the report holds the app line and the raw summary" bash -c "grep -qF 'app=apple-maps proj=cp n=2' $f && grep -qF 'raw_ok=1 raw_bad=0 bad_why=- layout=a' $f && grep -q 'period' $f"
    # 0.3.4: CarPlay's maneuver and the route-guidance restart: counted per day, one report each, exact msg names and line keys
    car t4; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1700): EVT cp-turn type=52 angle=none seq=1 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-turn type=52 angle=none seq=2 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-turn type=1 angle=-45 seq=3 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-turn type=1 angle=-45 seq=3 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-turn type=123 angle=45 seq=4 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-turn type=9 angle=x1 seq=5 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-resub why=restart gen=0 res=ok seq=6 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-resub why=restart gen=1 res=none seq=7 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-resub why=restart gen=2 res=ok seq=8 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-resub why=delay gen=2 res=ok seq=9 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-resub-first gen=0 ms=180 seq=10 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-resub-first gen=2 ms=4000 seq=11 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-resub-first gen=3 ms=abc seq=12 pid=1700'"
    check "$SH: a cp-turn line counts by type and angle step (a replayed seq, a 3-digit type and a bad angle count nothing)" test "$(count 20261128 turn.52.none)" = 2 -a "$(count 20261128 turn.1.-45)" = 1 -a "$(ls "$EV/20261128" | grep -c '^turn\.')" = 2
    check "$SH: cp-resub counts by result (and separately for why=delay), cp-resub-first by time bucket (a bad ms counts nothing)" test "$(count 20261128 resub.ok)" = 3 -a "$(count 20261128 resub.delay.ok)" = 1 -a "$(count 20261128 resub.none)" = 1 -a "$(count 20261128 resubfirst.lt250)" = 1 -a "$(count 20261128 resubfirst.lt5000)" = 1 -a "$(ls "$EV/20261128" | grep -c '^resubfirst\.')" = 2
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: the next day: a turn report and a resub report (and nothing for the empty kinds)" test -f "$OUT/jmk-autoplay-hud-hud-20261128-turn.json" -a -f "$OUT/jmk-autoplay-hud-hud-20261128-resub.json" -a "$(ls "$OUT" | wc -l | tr -d ' ')" = 2
    f=$OUT/jmk-autoplay-hud-hud-20261128-turn.json
    check "$SH: turn report: the exact msg, period and the type angle n lines" bash -c "grep -q '\"msg\":\"cp turn: types seen\"' $f && grep -q '\"period\":\"20261128\"' $f && grep -qF 'type=52 angle=none n=2' $f && grep -qF 'type=1 angle=-45 n=1' $f"
    f=$OUT/jmk-autoplay-hud-hud-20261128-resub.json
    check "$SH: resub report: the exact msg and the res / delay / first lines" bash -c "grep -q '\"msg\":\"cp resub: route guidance\"' $f && grep -qF 'res=ok n=3' $f && grep -qF 'res=delay.ok n=1' $f && grep -qF 'res=none n=1' $f && grep -qF 'first=lt250 n=1' $f && grep -qF 'first=lt5000 n=1' $f"
    # 0.3.9: the class of the phone's maneuver description (words checked in the app, the text never kept): counted by kind, type and angle step, one report
    car d9; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1700): EVT cp-desc kind=underpass road=none app=x51ada357 type=49 angle=-45 seq=1 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-desc kind=underpass road=none app=x51ada357 type=49 angle=-45 seq=2 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-desc kind=none road=overpass app=tmap type=1 angle=none seq=3 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-desc kind=none road=overpass app=tmap type=1 angle=none seq=3 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-desc kind=overpass road=none app=unknown type=13 angle=-30 seq=4 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-desc kind=road road=none app=tmap type=1 angle=0 seq=5 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-desc kind=tunnel road=none app=tmap type=123 angle=0 seq=6 pid=1700'; evt_line 'I/JMKHUD  ( 1700): EVT cp-desc kind=tunnel road=none app=tmap type=14 angle=x1 seq=7 pid=1700'"
    check "$SH: cp-desc counts by kind, type and angle step (a replay, an unknown kind, a 3-digit type and a bad angle count nothing)" test "$(count 20261128 desc.underpass.none.x51ada357.49.-45)" = 2 -a "$(count 20261128 desc.none.overpass.tmap.1.none)" = 1 -a "$(count 20261128 desc.overpass.none.unknown.13.-30)" = 1 -a "$(ls "$EV/20261128" | grep -c '^desc\.')" = 3
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-desc.json
    check "$SH: desc report: the exact msg, period and the kind type angle n lines, nothing else in the outbox" bash -c "grep -q '\"msg\":\"cp desc: kinds\"' $f && grep -q '\"period\":\"20261128\"' $f && grep -qF 'kind=underpass road=none app=x51ada357 type=49 angle=-45 n=2' $f && grep -qF 'kind=none road=overpass app=tmap type=1 angle=none n=1' $f && grep -qF 'kind=overpass road=none app=unknown type=13 angle=-30 n=1' $f && [ \"\$(ls $OUT | wc -l | tr -d ' ')\" = 1 ]"
    S=$T/data/nemesis/jmk-autoplay-hud
    run $SH "ring_open; ring_line '11-28 14:33:12.000 I/JMKHUD(  123): Word: proj=cp type=49 angle=-45 word=dir-left'; ring_line '11-28 14:33:12.100 I/JMKHUD(  123): EVT cp-desc kind=none type=49 angle=-45 seq=1 pid=123'"
    check "$SH: the ring keeps the Word line and the cp-desc line (numbers and words of ours, no road text)" test "$(grep -c . "$S/ring.0")" = 2 && grep -qx '1795000000 11-28 14:33:12.000 123 Word: proj=cp type=49 angle=-45 word=dir-left' "$S/ring.0"
    rm -f "$OUT"/jmk-autoplay-hud-hud-20261128-*.json; run $SH "evt_flush"
    check "$SH: once MAP took both files all the counters (also the first-message ones) are gone" test ! -d "$EV/20261128"
    # 0.3.4: the speed reader of the near-turn window (ar-speed)
    car t5; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1800): EVT ar-speed res=ok seq=1 pid=1800'; evt_line 'I/JMKHUD  ( 1801): EVT ar-speed res=fail seq=1 pid=1801'; evt_line 'I/JMKHUD  ( 1802): EVT ar-speed res=maybe seq=1 pid=1802'"
    check "$SH: ar-speed counts ok and fail by process (another word counts nothing)" test "$(count 20261128 arspeed.ok)" = 1 -a "$(count 20261128 arspeed.fail)" = 1 -a "$(ls "$EV/20261128" | wc -l | tr -d ' ')" = 2
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-arspeed.json
    check "$SH: ar window report: the exact msg and the res lines" bash -c "grep -q '\"msg\":\"ar window: speed reader\"' $f && grep -qF 'res=ok n=1' $f && grep -qF 'res=fail n=1' $f"
    # 0.3.4: how an Android Auto guidance ends (aa-end)
    car t6; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1900): EVT aa-end where=status st=2 had=1 seq=1 pid=1900'; evt_line 'I/JMKHUD  ( 1900): EVT aa-end where=release st=- had=1 seq=2 pid=1900'; evt_line 'I/JMKHUD  ( 1900): EVT aa-end where=release st=- had=1 seq=3 pid=1900'; evt_line 'I/JMKHUD  ( 1900): EVT aa-end where=stop st=- had=0 seq=4 pid=1900'; evt_line 'I/JMKHUD  ( 1900): EVT aa-end where=other st=- had=0 seq=5 pid=1900'; evt_line 'I/JMKHUD  ( 1900): EVT aa-end where=stop st=x had=0 seq=6 pid=1900'; evt_line 'I/JMKHUD  ( 1900): EVT aa-end where=stop st=- had=2 seq=7 pid=1900'"
    check "$SH: aa-end counts by where, status and had (another where, status or had counts nothing)" test "$(count 20261128 aaend.status.2.1)" = 1 -a "$(count 20261128 aaend.release.-.1)" = 2 -a "$(count 20261128 aaend.stop.-.0)" = 1 -a "$(ls "$EV/20261128" | wc -l | tr -d ' ')" = 3
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-aaend.json
    check "$SH: aa end report: the exact msg and the where st had n lines" bash -c "grep -q '\"msg\":\"aa end: events\"' $f && grep -qF 'where=release st=- had=1 n=2' $f && grep -qF 'where=status st=2 had=1 n=1' $f"
    # 0.3.12: the passed-maneuver rule (EVT release): counted per day, would (switch off) / done (switch on), per phone
    car t6r; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1950): EVT release rel=would proj=aa m=3 kmh=84 seq=1 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=would proj=aa m=28 kmh=97 seq=2 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=would proj=cp m=5 kmh=30 seq=3 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=done proj=aa m=4 kmh=40 seq=4 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=other proj=aa m=4 kmh=40 seq=5 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=would proj=xx m=4 kmh=40 seq=6 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=would proj=aa m=3 kmh=84 seq=2 pid=1950'"
    check "$SH: release counts by rel and proj (another rel or proj, a repeated seq: nothing)" test "$(count 20261128 release.would.aa)" = 2 -a "$(count 20261128 release.would.cp)" = 1 -a "$(count 20261128 release.done.aa)" = 1 -a "$(ls "$EV/20261128" | wc -l | tr -d ' ')" = 3
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-release.json
    check "$SH: release report: the exact msg and the what proj n lines" bash -c "grep -q '\"msg\":\"hud release: passed maneuver\"' $f && grep -qF 'what=would proj=aa n=2' $f && grep -qF 'what=would proj=cp n=1' $f && grep -qF 'what=done proj=aa n=1' $f"
    # 0.3.13: the passed maneuver that also cleared (would clear) a CarPlay lane picture: lane=1 counts a second key; the facility pictures
    car t6l; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1950): EVT release rel=would proj=cp m=5 kmh=30 lane=1 seq=1 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=would proj=cp m=7 kmh=30 seq=2 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=done proj=cp m=6 kmh=30 lane=1 seq=3 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=would proj=aa m=6 kmh=30 lane=1 seq=4 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT facility pic=91 proj=cp seq=5 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT facility pic=91 proj=cp seq=6 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT facility pic=87 proj=cp seq=7 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT facility pic=65 proj=cp seq=8 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT facility pic=88 proj=xx seq=9 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT facility pic=178 proj=aa seq=10 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT facility pic=183 proj=cp seq=11 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT facility pic=88 proj=aa seq=12 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT facility pic=179 proj=aa seq=13 pid=1950'"
    check "$SH: release lane=1 counts the second key; a facility line counts by picture (0.7.1: 178 / 183 and proj=aa too), an unknown picture or phone counts nothing" test "$(count 20261128 release.would.cp)" = 2 -a "$(count 20261128 release.would.cp.lane)" = 1 -a "$(count 20261128 release.done.cp.lane)" = 1 -a "$(count 20261128 release.would.aa.lane)" = 1 -a "$(count 20261128 facility.91.cp)" = 2 -a "$(count 20261128 facility.87.cp)" = 1 -a "$(count 20261128 facility.178.aa)" = 1 -a "$(count 20261128 facility.183.cp)" = 1 -a "$(count 20261128 facility.88.aa)" = 1 -a "$(ls "$EV/20261128" | grep -c '^facility')" = 5
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: release report with lane=1 lines, and the facility report" bash -c "grep -qF 'what=would proj=cp lane=1 n=1' $OUT/jmk-autoplay-hud-hud-20261128-release.json && grep -qF 'what=would proj=cp n=2' $OUT/jmk-autoplay-hud-hud-20261128-release.json && grep -q '\"msg\":\"hud facility: pictures drawn\"' $OUT/jmk-autoplay-hud-hud-20261128-facility.json && grep -qF 'pic=91 proj=cp n=2' $OUT/jmk-autoplay-hud-hud-20261128-facility.json && grep -qF 'pic=178 proj=aa n=1' $OUT/jmk-autoplay-hud-hud-20261128-facility.json"
    # next batch (owner 12-12 "그냥 비우자"): the phone's no-current-turn blank (why=nostep): its own key next to the rel / proj one, reported with why=nostep
    car t6n; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1950): EVT release rel=done why=nostep proj=aa m=8 ms=1000 seq=1 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=would why=nostep proj=aa m=12 ms=1003 seq=2 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT release rel=done proj=aa m=6 kmh=40 seq=3 pid=1950'"
    check "$SH: release why=nostep counts its own key (and the rel / proj one), the speed rule's line does not" test "$(count 20261128 release.done.aa.nostep)" = 1 -a "$(count 20261128 release.would.aa.nostep)" = 1 -a "$(count 20261128 release.done.aa)" = 2 -a "$(count 20261128 release.would.aa)" = 1
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: release report: why=nostep lines" bash -c "grep -qF 'what=done proj=aa why=nostep n=1' $OUT/jmk-autoplay-hud-hud-20261128-release.json && grep -qF 'what=would proj=aa why=nostep n=1' $OUT/jmk-autoplay-hud-hud-20261128-release.json && grep -qF 'what=done proj=aa n=2' $OUT/jmk-autoplay-hud-hud-20261128-release.json"
    # 0.3.16: the seconds of guidance per phone (the gap between two guiding lines of the same phone, 1..10 s, from $SECONDS) and the stale lane clears (the log line, its own time is the mark) (the test unsets SECONDS first: a live clock can tick between "SECONDS=100" and the read, 1 run in ~7 failed)
    car t6g; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "unset SECONDS; SECONDS=100; evt_line 'I/JMKHUD  ( 1950): EVT guide state=guiding proj=cp kind=left m=300 exit=0 kmh=40 seq=1 pid=1950'; SECONDS=102; evt_line 'I/JMKHUD  ( 1950): EVT guide state=guiding proj=cp kind=left m=250 exit=0 kmh=40 seq=2 pid=1950'; SECONDS=105; evt_line 'I/JMKHUD  ( 1950): EVT guide state=guiding proj=cp kind=left m=200 exit=0 kmh=40 seq=3 pid=1950'; SECONDS=130; evt_line 'I/JMKHUD  ( 1950): EVT guide state=guiding proj=cp kind=left m=100 exit=0 kmh=40 seq=4 pid=1950'; SECONDS=131; evt_line 'I/JMKHUD  ( 1950): EVT guide state=guiding proj=aa kind=left m=90 exit=0 kmh=40 seq=5 pid=1950'; SECONDS=133; evt_line 'I/JMKHUD  ( 1950): EVT guide state=guiding proj=aa kind=left m=80 exit=0 kmh=40 seq=6 pid=1950'; SECONDS=134; evt_line 'I/JMKHUD  ( 1950): EVT guide state=ended proj=cp seq=7 pid=1950'; SECONDS=136; evt_line 'I/JMKHUD  ( 1950): EVT guide state=guiding proj=aa kind=left m=70 exit=0 kmh=40 seq=8 pid=1950'; evt_line '12-01 08:53:47.880 I/JMKHUD(1114): cp lane: cleared stale lanes of maneuver 0 (the current maneuver is 9, no lane message within 1000 ms)'; evt_line '12-01 08:53:47.880 I/JMKHUD(1114): cp lane: cleared stale lanes of maneuver 0 (the current maneuver is 9, no lane message within 1000 ms)'; evt_line '12-01 08:53:51.910 I/JMKHUD(1114): cp lane: cleared stale lanes of maneuver 1 (the current maneuver is 12, no lane message within 1000 ms)'; evt_line '12-01 08:53:40.000 I/JMKHUD(1114): cp lane: cleared stale lanes of maneuver 5 (a replayed older line)'"
    check "$SH: guidance seconds per phone: 2 + 3 for cp (the 25 s gap and the first line add nothing), 2 for aa (the 1 s gap before the switch of phone, the end, the line after it add nothing)" test "$(count 20261128 gdur.cp)" = 5 -a "$(count 20261128 gdur.aa)" = 2
    check "$SH: stale lane clears: two lines count, the repeated and the older line do not" test "$(count 20261128 lstale.cp)" = 2
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: the daily reports of guidance seconds and stale clears" bash -c "grep -q '\"msg\":\"hud guidance: seconds\"' $OUT/jmk-autoplay-hud-hud-20261128-gdur.json && grep -qF 'proj=cp s=5' $OUT/jmk-autoplay-hud-hud-20261128-gdur.json && grep -qF 'proj=aa s=2' $OUT/jmk-autoplay-hud-hud-20261128-gdur.json && grep -q '\"msg\":\"cp lane: stale clears\"' $OUT/jmk-autoplay-hud-hud-20261128-lstale.json && grep -qF 'proj=cp n=2' $OUT/jmk-autoplay-hud-hud-20261128-lstale.json"
    # 0.3.22: the lane hold with a lead: "cp lane: hold <held|replay|expire|drop> idx= cur= age=" log lines, one count per word (lstale.<word>); a repeated or older line and another word count nothing
    car t6h; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line '12-06 08:53:47.880 I/JMKHUD(1114): cp lane: hold held idx=5 cur=4 age=0'; evt_line '12-06 08:53:48.400 I/JMKHUD(1114): cp lane: hold replay idx=5 cur=5 age=520'; evt_line '12-06 08:53:48.400 I/JMKHUD(1114): cp lane: hold replay idx=5 cur=5 age=520'; evt_line '12-06 08:54:10.000 I/JMKHUD(1114): cp lane: hold held idx=8 cur=7 age=0'; evt_line '12-06 08:54:12.100 I/JMKHUD(1114): cp lane: hold expire idx=8 cur=8 age=2100'; evt_line '12-06 08:54:20.000 I/JMKHUD(1114): cp lane: hold drop idx=3 cur=9 age=0'; evt_line '12-06 08:54:25.000 I/JMKHUD(1114): cp lane: hold clear idx=5 cur=0 age=0'; evt_line '12-06 08:54:30.000 I/JMKHUD(1114): cp lane: hold other idx=1 cur=1 age=0'; evt_line '12-06 08:40:00.000 I/JMKHUD(1114): cp lane: hold held idx=2 cur=1 age=0'"
    check "$SH: lane hold counts: held 2, replay 1 (the repeated line counts once), expire 1, drop 1, clear 1; an unknown word and an older line nothing" test "$(count 20261128 lstale.held)" = 2 -a "$(count 20261128 lstale.replay)" = 1 -a "$(count 20261128 lstale.expire)" = 1 -a "$(count 20261128 lstale.drop)" = 1 -a "$(count 20261128 lstale.clear)" = 1
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: the report lines of the lane hold: what= n= (the stale clear keeps proj=cp)" bash -c "grep -qF 'what=replay n=1' $OUT/jmk-autoplay-hud-hud-20261128-lstale.json && grep -qF 'what=held n=2' $OUT/jmk-autoplay-hud-hud-20261128-lstale.json"
    # 0.8.3 / next batch: the CarPlay lane comparison (SLSH): the verdict keys as before, the lanes counted apart (u=) and the branches (br=) in one file each per path, engine and app
    car t6s; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    sl() { echo "evt_line '12-06 08:53:$1 I/JMKHUD(1114): SLSH: path=$2 eng=v2 app=x06e80903 b=$3 r=$4$5';"; }
    run $SH "$(sl 47.880 A 300 narrow ' u=2;0;2;1;0 br=ttc-far') $(sl 48.880 A 300 narrow ' u=3;1;1;0;0 br=cost-narrow') $(sl 48.880 A 300 narrow ' u=3;1;1;0;0 br=cost-narrow') $(sl 49.880 A 40 miss ' u=1;0;3;2;1 br=ttc-far') $(sl 49.980 A 40 exact '') $(sl 50.880 B 40 nocmp ' br=elim') $(sl 51.880 B 40 nocmp ' u=9;9;9;9;9;9 br=Bad/Br')"
    check "$SH: SLSH verdicts counted as before (the repeated line once; a line of the package before without u= / br= too)" test "$(count 20261128 slsh.A.v2.x06e80903.300.narrow)" = 2 -a "$(count 20261128 slsh.A.v2.x06e80903.40.miss)" = 1 -a "$(count 20261128 slsh.A.v2.x06e80903.40.exact)" = 1 -a "$(count 20261128 slsh.B.v2.x06e80903.40.nocmp)" = 2
    check "$SH: SLSH lanes: 3 pictures, 1 wrong, 6 usable (1 grey), 6 not usable (3 left white); a bad u= or br= adds nothing" test "$(cat "$EV/20261128/slsh+.s.A.v2.x06e80903")" = "3 1 6 1 6 3" -a ! -e "$EV/20261128/slsh+.s.B.v2.x06e80903" -a "$(cat "$EV/20261128/slsh+.w.B.v2.x06e80903")" = "elim:1:0"
    check "$SH: SLSH branches: ttc-far 2 (1 narrow), cost-narrow 1 (1 narrow)" test "$(cat "$EV/20261128/slsh+.w.A.v2.x06e80903")" = "ttc-far:2:1 cost-narrow:1:1"
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-slsh.json
    check "$SH: SLSH report: the old lines and one new line per path, engine and app" bash -c "grep -qF 'path=A eng=v2 app=x06e80903 b=300 r=narrow n=2' $f && grep -qF 'path=A eng=v2 app=x06e80903 s=3;1;6;1;6;3 w=ttc-far:2:1,cost-narrow:1:1' $f && grep -qF 'path=B eng=v2 app=x06e80903 w=elim:1:0' $f && grep -q '\"msg\":\"hud slanes shadow\"' $f && python3 -c \"import json;json.load(open('$f'))\""
    run $SH "rm -f $OUT/*.json; evt_flush"
    check "$SH: SLSH: taken by the menu: every counter file of the day gone" test ! -e "$EV/20261128"
    # 1.0.4: CarPlay shadow lane-distance comparison (SLSHD) counted, deduped, flushed under slsh report, and cleaned up
    car t6sd; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    sld() { echo "evt_line '12-06 08:54:$1 I/JMKHUD(1114): SLSHD: app=$2 b=$3 src=$4 m=$5 err=$6';"; }
    run $SH "$(sl 40.000 B 150 exact '') $(sld 40.100 tmap 150 turn phone d20) $(sld 40.100 tmap 150 turn phone d20) $(sld 41.100 tmap 150 turn phone d20) $(sld 42.100 tmap 300 lane stock dfar) $(sld 43.100 x51ada357 70 turn off nodm) $(sld 44.100 tmap 150 badsrc phone d20)"
    check "$SH: SLSHD counts: deduped and validated" test "$(count 20261128 slshd.tmap.150.turn.phone.d20)" = 2 -a "$(count 20261128 slshd.tmap.300.lane.stock.dfar)" = 1 -a "$(count 20261128 slshd.x51ada357.70.turn.off.nodm)" = 1 -a "$(ls "$EV/20261128" | grep -c '^slshd\.')" = 3
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-slsh.json
    check "$SH: SLSHD flushed under slsh report" bash -c "grep -qF 'dist=1 app=tmap b=150 src=turn m=phone err=d20 n=2' $f && grep -qF 'dist=1 app=tmap b=300 src=lane m=stock err=dfar n=1' $f && grep -qF 'dist=1 app=x51ada357 b=70 src=turn m=off err=nodm n=1' $f && python3 -c \"import json;json.load(open('$f'))\""
    run $SH "rm -f $OUT/*.json; evt_flush"
    check "$SH: SLSHD cleaned up after menu takes slsh report" test ! -e "$EV/20261128"
    # Gemini's audit 12-23 L3: a broken branch file (a * is no file name and no branch), and lanes without a branch are reported
    car t6b; mkdir -p "$EV/20261128"; echo '*:1:0 elim:2:1 x:y:0 a:1:2:3' > "$EV/20261128/slsh+.w.A.v2.tmap"; echo '1 0 3 0 1 1' > "$EV/20261128/slsh+.s.B.v2.tmap"; echo '1 0 3 *' > "$EV/20261128/slsh+.s.A.v1.tmap"
    run $SH "cd $EV/20261128; evt_slsh_branch $EV/20261128/slsh+.w.A.v2.tmap elim narrow; evt_slsh_more $EV/20261128"
    check "$SH: SLSH broken files: only whole items stay; lanes alone are a line; broken lanes are none" test "$(cat "$EV/20261128/slsh+.w.A.v2.tmap")|$(tr '\n' '|' < "$WORK/out")" = "elim:3:2|path=A eng=v2 app=tmap w=elim:3:2|path=B eng=v2 app=tmap s=1;0;3;0;1;1|"
    # next batch 6y.7: the lane hold, one count per end and kind (a repeated line, an unknown end: nothing; dist included)
    car t6k; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    sh_() { echo "evt_line '12-06 08:53:$1 I/JMKHUD(1114): SLanes: hold end=$2 ms=2400 m=30->4 got=2 last=$3';"; }
    run $SH "$(sh_ 47.880 passed clear) $(sh_ 47.880 passed clear) $(sh_ 48.880 passed clear) $(sh_ 49.880 cap pic) $(sh_ 50.880 nothread -) $(sh_ 51.080 new clear) $(sh_ 51.480 dist clear) $(sh_ 51.880 Odd clear) evt_line '12-06 08:53:52.880 I/JMKHUD(1114): SLanes: hold end=err RuntimeException'"
    check "$SH: lane hold counts" test "$(count 20261128 slhold.passed.clear)$(count 20261128 slhold.cap.pic)$(count 20261128 slhold.nothread.none)$(count 20261128 slhold.err.none)$(count 20261128 slhold.new.clear)$(count 20261128 slhold.dist.clear)" = 211111 -a "$(ls "$EV/20261128" | grep -c '^slhold')" = 6
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: lane hold report" bash -c "grep -q '\"msg\":\"hud lane hold\"' $OUT/jmk-autoplay-hud-hud-20261128-slhold.json && grep -qF 'end=passed last=clear n=2' $OUT/jmk-autoplay-hud-hud-20261128-slhold.json && grep -qF 'end=dist last=clear n=1' $OUT/jmk-autoplay-hud-hud-20261128-slhold.json"
    # the report is at most twice the old one: a day with one picture, and a full day (120 verdict keys, 12 path / engine / app with 14 branches each)
    size() { wc -c < "$OUT/jmk-autoplay-hud-hud-20261128-slsh.json" | tr -d ' '; }
    car t6s1; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "$(sl 47.880 A 300 narrow ' u=2;0;2;1;0 br=ttc-far')"
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"; a1=$(size)
    run $SH "rm -f $OUT/*.json $EV/20261128/.sent-slsh $EV/20261128/slsh+.*; evt_flush"; a0=$(size)
    car t6s2; mkdir -p "$EV/20261128"; k=0
    for q in A B; do for g in v1 v2; do for c in tmap x51ada357 x06e80903; do
        for b in 40 70 150 300; do for r in exact narrow none miss wide; do [ $k -lt 120 ] && echo 25 > "$EV/20261128/slsh.$q.$g.$c.$b.$r"; k=$((k + 1)); done; done
        echo "250 25 700 60 500 300" > "$EV/20261128/slsh+.s.$q.$g.$c"
        echo "ttc-far:25:12 ttc-before:25:12 ttc-gap:25:0 elim:25:12 elim-none:9:0 fork-straight:9:3 cost-narrow:25:9 cost-all:25:9 all:9:0 noside:2:0 pass-lock:25:9 hyst-hold:9:2 no-cand:9:0 white-kind:9:0" > "$EV/20261128/slsh+.w.$q.$g.$c"
    done; done; done
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"; b1=$(size)
    run $SH "rm -f $OUT/*.json $EV/20261128/.sent-slsh $EV/20261128/slsh+.*; evt_flush"; b0=$(size)
    check "$SH: SLSH report size: one picture $a0 -> $a1 bytes, a full day $b0 -> $b1 bytes, at most twice" test "$a1" -le $((a0 * 2)) -a "$b1" -le $((b0 * 2)) -a "$b1" -gt "$b0"
    # 0.3.17: the value slots read (EVT vals): counted per slot and answer; a slot or answer that is not one counts nothing
    car t6v; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1950): EVT vals slot=a got=1 seq=1 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT vals slot=a got=1 seq=2 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT vals slot=l got=0 seq=3 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT vals slot=q got=1 seq=4 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT vals slot=w got=2 seq=5 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT vals slot=x got=1 seq=6 pid=1950'"
    check "$SH: vals counts by slot and answer (an unknown slot or answer: nothing)" test "$(count 20261128 vals.a.got1)" = 2 -a "$(count 20261128 vals.l.got0)" = 1 -a "$(count 20261128 vals.x.got1)" = 1 -a "$(ls "$EV/20261128" | grep -c '^vals')" = 3
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: vals report: the exact msg and the slot got n lines" bash -c "grep -q '\"msg\":\"hud values: slots read\"' $OUT/jmk-autoplay-hud-hud-20261128-vals.json && grep -qF 'slot=a got=1 n=2' $OUT/jmk-autoplay-hud-hud-20261128-vals.json"
    # 0.3.4: the lengths of the texts handed to the cluster (the lines TextLog writes since 0.2.2): which lengths were seen per day
    car t7; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 2000): Text: turn chars=3 utf16=6 utf8=9'; evt_line 'I/JMKHUD  ( 2000): Text: turn chars=3 utf16=6 utf8=9'; evt_line 'I/JMKHUD  ( 2000): Text: dest chars=5 utf16=10 utf8=13'; evt_line 'I/JMKHUD  ( 2000): Text: other chars=5 utf16=10 utf8=13'; evt_line 'I/Other  ( 2000): Text: turn chars=9 utf16=18 utf8=27'; evt_line 'I/JMKHUD  ( 2000): Text: cross chars=x utf16=1 utf8=1'; evt_line 'I/JMKHUD  ( 2000): Text: hud chars=7 utf16=14 utf8=-1'"
    check "$SH: Text lines set one flag per site and lengths (repeats, other sites, other tags, bad numbers: nothing more)" test "$(ls "$EV/20261128" | grep -c '^text\.')" = 3 -a -f "$EV/20261128/text.turn.3.6.9" -a -f "$EV/20261128/text.dest.5.10.13" -a -f "$EV/20261128/text.hud.7.14.-1"
    check "$SH: the add-on log (the HUD file's section) gets one line per new length set, once (no text)" test "$(grep -c ' text: ' "$T/data/nemesis/jmk-autoplay-hud.log")" = 3 -a "$(grep -c 'text: turn chars=3 utf16=6 utf8=9' "$T/data/nemesis/jmk-autoplay-hud.log")" = 1
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-text.json
    check "$SH: text lengths report: the exact msg and one line per length set" bash -c "grep -q '\"msg\":\"text lengths\"' $f && grep -qF 'site=turn chars=3 utf16=6 utf8=9' $f && grep -qF 'site=dest chars=5 utf16=10 utf8=13' $f"
    car t8; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"; n=0; cmds=""; while [ $n -lt 90 ]; do n=$((n + 1)); cmds="$cmds evt_line 'I/JMKHUD  ( 2000): Text: turn chars=$n utf16=$((n * 2)) utf8=$((n * 3))';"; done; run $SH "$cmds"
    check "$SH: at most 80 length sets per day" test "$(ls "$EV/20261128" | grep -c '^text\.')" = 80
    # 0.3.5: the Android Auto connection settings (aa-conn)
    car t9; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 2100): EVT aa-conn what=start dpi=216 buf=1 seq=1 pid=2100'; evt_line 'I/JMKHUD  ( 2100): EVT aa-conn what=dpi val=216 asked=216 w=1920 seq=2 pid=2100'; evt_line 'I/JMKHUD  ( 2100): EVT aa-conn what=buf val=36 asked=1 ch=4 mode=2 seq=3 pid=2100'; evt_line 'I/JMKHUD  ( 2100): EVT aa-conn what=buf val=36 asked=1 ch=4 mode=2 seq=4 pid=2100'; evt_line 'I/JMKHUD  ( 2100): EVT aa-conn what=start dpi=- buf=0 seq=5 pid=2100'; evt_line 'I/JMKHUD  ( 2100): EVT aa-conn what=dpi val=240 asked=- w=1920 seq=6 pid=2100'; evt_line 'I/JMKHUD  ( 2100): EVT aa-conn what=other val=1 seq=7 pid=2100'; evt_line 'I/JMKHUD  ( 2100): EVT aa-conn what=dpi val=x asked=- w=1920 seq=8 pid=2100'; evt_line 'I/JMKHUD  ( 2100): EVT aa-conn what=buf val=24 asked=0 ch=1 seq=9 pid=2100'"
    check "$SH: aa-conn counts start, dpi and buf by their values (a replayed seq, another what, a bad number, a missing field: nothing)" test "$(count 20261128 aaconn.start.216.1)" = 1 -a "$(count 20261128 aaconn.dpi.216.216.1920)" = 1 -a "$(count 20261128 aaconn.buf.36.1.4.2)" = 2 -a "$(count 20261128 aaconn.start.-.0)" = 1 -a "$(count 20261128 aaconn.dpi.240.-.1920)" = 1 -a "$(ls "$EV/20261128" | wc -l | tr -d ' ')" = 5
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    f=$OUT/jmk-autoplay-hud-hud-20261128-aaconn.json
    check "$SH: aa connection settings report: the exact msg and the lines" bash -c "grep -q '\"msg\":\"aa connection settings\"' $f && grep -qF 'what=start dpi=216 buf=1 n=1' $f && grep -qF 'what=dpi val=216 asked=216 w=1920 n=1' $f && grep -qF 'what=buf val=36 asked=1 ch=4 mode=2 n=2' $f && grep -qF 'what=start dpi=- buf=0 n=1' $f"
    # the guidance-step file (0.3.6): the MAP menu's source of "now: 300 m right"
    car g; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"; G=$T/data/nemesis/jmk-autoplay-hud/guide
    gl() { run $SH "evt_line 'I/JMKHUD  ( 1697): EVT guide $1 pid=1697'"; }
    gl "state=guiding proj=cp kind=right m=300 exit=0 seq=1"
    check "$SH: guide: a guiding line writes the file (v, state, proj, kind, m, exit, t)" test "$(cat "$G" 2>/dev/null)" = "$(printf 'v=1\nstate=guiding\nproj=cp\nkind=right\nm=300\nexit=0\nt=1795000000')"
    check "$SH: guide: the file is world readable and there is no temp file left" bash -c "[ -z \"\$(find '$G.tmp' 2>/dev/null)\" ] && [ \"\$(ls -l '$G' | cut -c1-10)\" = '-rw-r--r--' ]"
    gl "state=guiding proj=cp kind=right m=290 exit=0 seq=1"
    check "$SH: guide: a replayed seq changes nothing" grep -qx 'm=300' "$G"
    gl "state=guiding proj=aa kind=roundabout m=120 exit=2 seq=2"
    check "$SH: guide: the next line replaces the file (aa, roundabout, exit 2)" bash -c "grep -qx 'proj=aa' '$G' && grep -qx 'kind=roundabout' '$G' && grep -qx 'm=120' '$G' && grep -qx 'exit=2' '$G'"
    gl "state=guiding proj=aa kind=;rm-rf m=120 exit=2 seq=3"; gl "state=guiding proj=xx kind=left m=1 exit=0 seq=4"; gl "state=guiding proj=cp kind=left m=12x exit=0 seq=5"
    gl "state=guiding proj=cp kind=left m=123456 exit=0 seq=6"; gl "state=guiding proj=cp kind=left m=5 exit=100 seq=7"; gl "state=guiding proj=cp kind=left m=5 seq=8"
    check "$SH: guide: an unknown kind, phone, metres or exit never reaches the file" bash -c "grep -qx 'kind=roundabout' '$G' && grep -qx 'm=120' '$G'"
    gl "state=ended proj=aa seq=9"
    check "$SH: guide: state=ended leaves v, state and t only" test "$(cat "$G")" = "$(printf 'v=1\nstate=ended\nt=1795000000')"
    # hud_ev (6z.6): the app that guides is written with its start time; it dies -> "ended" at the next look, not after 20 s
    mkdir -p "$T/proc/1697"; pst() { echo "1697 (com.google.android.projection.sink) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 $1 0 0" > "$T/proc/1697/stat"; }; pst 5005
    gl "state=guiding proj=aa kind=right m=300 exit=0 seq=10"
    check "$SH: guide: the app that said it: pid and start time, after the lines the menu knows" test "$(tail -1 "$G")" = app=1697.5005
    run $SH "guide_expire"; check "$SH: guide: it lives, the line is new: it stays" grep -qx state=guiding "$G"
    pst 9009; run $SH "guide_expire"; check "$SH: guide: its pid belongs to another process now: ended" grep -qx state=ended "$G"
    pst 5005; gl "state=guiding proj=aa kind=right m=300 exit=0 seq=11"; rm -rf "$T/proc/1697"; run $SH "guide_expire"; check "$SH: guide: it is gone: ended at once" grep -qx state=ended "$G"
    mkdir -p "$T/proc/1697"; pst 5005; gl "state=guiding proj=aa kind=right m=300 exit=0 seq=12"; rm -rf "$T/proc/1697"; mkdir -p "$T/data/nemesis/jmk-updates"; printf '# jmk flags seq=1\nhud_ev=0\n' > "$T/data/nemesis/jmk-updates/flags"
    run $SH "guide_expire"; check "$SH: guide: hud_ev=0: only the 20 s, as before" grep -qx state=guiding "$G"; rm -rf "$T/data/nemesis/jmk-updates"
    mkdir -p "$T/proc/1697"; pst 5005; printf 'v=1\nstate=guiding\nproj=aa\nkind=right\nm=300\nexit=0\nt=%s\napp=1697.5005\n' 1794999970 > "$G"; run $SH "guide_expire"; check "$SH: guide: it lives but has said nothing for 30 s: ended (the last limit)" grep -qx state=ended "$G"
    mkdir -p "$T/proc/1697"; pst 5005; run $SH "guide_write guiding aa right 300 0 1697; guide_write ended; printf '1697 (x) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 9009 0 0\\n' > '$T/proc/1697/stat'; guide_write guiding aa right 300 0 1697"
    check "$SH: guide: after an end the same pid is looked up afresh (it may be another process's)" grep -qx app=1697.9009 "$G"
    rm -rf "$T/proc/1697"
    check "$SH: guide: it is no daily count (no evt files, no report)" bash -c "[ -z \"\$(ls '$T/data/nemesis/jmk-autoplay-hud/evt' 2>/dev/null | grep -v seen)\" ]"
    printf 'v=1\nstate=guiding\nproj=cp\nkind=left\nm=50\nexit=0\nt=1794999990\n' > "$G"; run $SH "guide_expire"
    check "$SH: guide: a 10 s old guiding file stays" grep -qx 'state=guiding' "$G"
    printf 'v=1\nstate=guiding\nproj=cp\nkind=left\nm=50\nexit=0\nt=1794999970\n' > "$G"; run $SH "guide_expire"
    check "$SH: guide: a 30 s old guiding file turns ended" test "$(cat "$G")" = "$(printf 'v=1\nstate=ended\nt=1795000000')"
    printf 'v=1\nstate=ended\nt=1\n' > "$G"; run $SH "guide_expire"
    check "$SH: guide: an ended file is left alone" grep -qx 't=1' "$G"
    rm -f "$G"; run $SH "guide_expire"
    check "$SH: guide: no file, no file" test ! -e "$G"
    # the reader: stop leaves no child, no counting; a second start never starts a second reader
    car r; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"; : > "$T/fakelog"; cat > "$T/fakelog" <<'F'
#!/bin/sh
i=1
while true; do echo "I/JMKHUD  ( 1697): EVT tbt-end why=phone-stop proj=cp seq=$i pid=1697"; i=$((i + 1)); /bin/sleep 1; done
F
    mkdir -p "$T/data/nemesis/jmk-autoplay-hud"
    env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims PKG=$P JMK_HUD_EVT_CMD="sh $T/fakelog" "$SH" -c '. "$PKG/scripts/lp-common.sh"; . "$PKG/scripts/lp-status.sh"; . "$PKG/scripts/lp-evt.sh"
        evt_reader_start; evt_reader_start; /bin/sleep 2
        read -r a < "$EVT_PID"; read -r b < "$EVT_LPID"; echo "pids $a $b"
        evt_reader_stop; /bin/sleep 3; echo "alive-after-stop $(kill -0 $a 2>/dev/null && echo a)$(kill -0 $b 2>/dev/null && echo b)"' > "$WORK/out" 2>&1
    EVD=$T/data/nemesis/jmk-autoplay-hud/evt
    c1=$(count 20261128 end.phone-stop.cp); /bin/sleep 3; c2=$(count 20261128 end.phone-stop.cp)
    check "$SH: the reader counted while it ran" test "$c1" != none
    check "$SH: after stop neither the loop nor logcat's stand-in is alive" grep -q "^alive-after-stop $" "$WORK/out"
    check "$SH: and nothing is counted after the stop" test "$c1" = "$c2"
    check "$SH: no second reader came from the second start (one fake process)" test "$(grep -c '^pids ' "$WORK/out")" = 1 -a "$(ps -ax -o command | grep -c "[s]h $T/fakelog")" = 0
    # ---- 0.3.8: the ring (our own lines only, two files, rotation) and the capture triggers (caps, the marker)
    car g; mkdir -p "$T/data/nemesis/jmk-autoplay-hud"; S=$T/data/nemesis/jmk-autoplay-hud
    run $SH "ring_open; ring_line '11-28 14:33:12.345 I/JMKHUD(  123): EVT guide state=guiding proj=cp kind=right m=300 exit=0 seq=5 pid=123'; ring_line 'I/JMKHUD  ( 1697): Route: ask zero st=0'; ring_line '11-28 14:33:13.000 I/OtherTag(  9): EVT guide x'; ring_line '11-28 14:33:14.000 I/JMKHUD(  123): hello road name Gangnam-daero'; ring_line '11-28 14:33:15.000 I/JMKHUD(  123): Near: window 350 (fixed)'"
    check "$SH: ring: ring.0 holds our allow-listed lines only (3 of 5)" test "$(grep -c . "$S/ring.0")" = 3
    check "$SH: ring: a -v time line becomes <epoch> <MM-DD HH:MM:SS.mmm> <pid> <message>" grep -qx '1795000000 11-28 14:33:12.345 123 EVT guide state=guiding proj=cp kind=right m=300 exit=0 seq=5 pid=123' "$S/ring.0"
    check "$SH: ring: a -v brief line has no time (-) and keeps its pid" grep -qx '1795000000 - 1697 Route: ask zero st=0' "$S/ring.0"
    check "$SH: ring: a line of another tag and a free text line are not stored" bash -c "! grep -q 'OtherTag\|Gangnam\|x\$' '$S/ring.0'"
    check "$SH: ring: ring.0 is 0644" bash -c "case \$(ls -l '$S/ring.0') in -rw-r--r--*) exit 0 ;; *) exit 1 ;; esac"
    run $SH "ring_line '11-28 14:33:16.000 I/JMKHUD(  123): Text: turn chars=$(printf 'a%.0s' $(seq 1 210)) x'"
    check "$SH: ring: a line over 200 bytes is dropped" test "$(grep -c . "$S/ring.0")" = 3
    run $SH "ring_line '11-28 14:33:16.500 I/JMKHUD(  123): SLanes: gate blocked role=1 n=0'; ring_line '11-28 14:33:17.000 I/JMKHUD(  123): SLanes: stock lanes rec n=5 st=15,15,15,15,15 -> 15,15,15,25,15 cur=4/2 far=10/350m next=4/1/600m gap=250m(hyp) dist=340/0/0/0 age=120ms m=340 v=12.5 now=338(hyp) cand=3,4 pick=3 why=dist-turn/turn/next-left-near n=12'"
    check "$SH: ring (audit round2 #12): SLanes: lines (including >200B stock lanes detail up to 320B) are kept" bash -c "[ \$(grep -c ' SLanes: ' '$S/ring.0') = 2 ] && grep -q 'SLanes: gate blocked role=1' '$S/ring.0' && grep -q 'SLanes: stock lanes rec' '$S/ring.0'"
    run $SH "RING_MAX=3; ring_open; for i in 1 2 3 4; do ring_line \"I/JMKHUD  ( 1): EVT guide n=\$i\"; done"
    check "$SH: ring: at RING_MAX lines ring.0 becomes ring.1 (3 lines), the 4th starts ring.0" test "$(grep -c . "$S/ring.1")" = 3 -a "$(grep -c . "$S/ring.0")" = 1
    run $SH "RING_MAX=3; ring_open; ring_open"
    check "$SH: ring: short service restarts keep ring.0 (< RING_MAX) and preserve previous drive in ring.1" test "$(grep -c . "$S/ring.1")" = 3 -a "$(grep -c . "$S/ring.0")" = 1
    printf '1795000000 - 1 EVT partial_cut' > "$S/ring.0"
    run $SH "RING_MAX=5; ring_open; ring_line 'I/JMKHUD  ( 1): EVT guide n=99'"
    check "$SH: ring: power-cut partial last line without newline is terminated before appending" bash -c "[ \$(grep -c . '$S/ring.0') = 2 ] && grep -qx '1795000000 - 1 EVT partial_cut' '$S/ring.0' && grep -qx '1795000000 - 1 EVT guide n=99' '$S/ring.0'"
    printf '1795000000 - 1 EVT guide n=4\n' > "$S/ring.0"
    run $SH "RING_MAX=1; ring_open"
    check "$SH: ring: service start rotates only when ring.0 already reached RING_MAX" test "$(grep -c . "$S/ring.1")" = 1 -a "$(grep -c . "$S/ring.0")" = 0
    # 0.7.1: the turn snapshot: the last 20 "Turn: " lines of the file that became ring.1 start the new ring.0 ("Turn snap: "), across rotations
    rm -f "$S/ring.0" "$S/ring.1"
    run $SH "RING_MAX=50; ring_open; i=1; while [ \$i -le 25 ]; do ring_line \"11-28 14:33:12.000 I/JMKHUD(  77): Turn: cp type \$i side 0 junction 0 exit none state 1 -> far 65 (table) / near none\"; ring_line \"I/JMKHUD  ( 77): EVT guide n=\$i\"; i=\$((i + 1)); done"
    check "$SH: turn snap: rotation at RING_MAX puts the last 20 turn lines at the head of ring.0" test "$(grep -c ' Turn snap: ' "$S/ring.0")" = 20 -a "$(grep -c . "$S/ring.0")" = 20
    check "$SH: turn snap: the oldest kept is the 6th, the newest the 25th, with the line's own time and pid" bash -c "head -1 '$S/ring.0' | grep -qx '1795000000 11-28 14:33:12.000 77 Turn snap: cp type 6 side 0 junction 0 exit none state 1 -> far 65 (table) / near none' && tail -1 '$S/ring.0' | grep -q 'Turn snap: cp type 25 side'"
    run $SH "RING_MAX=31; RING_N=20; i=1; while [ \$i -le 10 ]; do ring_line \"I/JMKHUD  ( 77): EVT guide m=\$i\"; i=\$((i + 1)); done; ring_line 'I/JMKHUD  ( 77): Turn: aa ev 2 side 0 angle 90 -> far 67 (stock) / near none'"
    check "$SH: turn snap: at RING_MAX the snap lines go on with the rotation (19 carried + the new turn line = 20)" bash -c "[ \$(grep -c ' Turn snap: ' '$S/ring.0') = 20 ] && tail -1 '$S/ring.0' | grep -q 'Turn snap: aa ev 2 side 0 angle 90' && ! grep -q 'Turn snap: Turn snap' '$S/ring.0' && ! grep -q 'type 6 side' '$S/ring.0'"
    run $SH "RING_MAX=20; ring_open"
    check "$SH: turn snap: no turn line in the older file -> the snapshot is carried from its snap lines on rotation" test "$(grep -c ' Turn snap: ' "$S/ring.0")" = 20
    # 0.7.1 (review 12-16 #6): the stock navigation's trace lines ("Turn: navi ...") take no snapshot slot: 25 phone turns with 40 navi lines after them -> the 20
    # snap lines are still the phone's 6th..25th, no navi line among them (they stay in the ring itself)
    rm -f "$S/ring.0" "$S/ring.1"
    run $SH "RING_MAX=65; ring_open; i=1; while [ \$i -le 25 ]; do ring_line \"11-28 14:33:12.000 I/JMKHUD(  77): Turn: cp type \$i side 0 junction 0 exit none state 1 -> far 65 (table) / near none\"; i=\$((i + 1)); done; i=1; while [ \$i -le 40 ]; do ring_line \"11-28 14:33:14.000 I/JMKHUD(  99): Turn: navi type \$i side=0x0 dir=0 dist=100 a=0,0,0,0,0\"; i=\$((i + 1)); done"
    check "$SH: turn snap: the stock navigation's trace lines take no slot (20 phone turns, the 6th..25th, no navi line)" bash -c "[ \$(grep -c ' Turn snap: ' '$S/ring.0') = 20 ] && ! grep -q 'Turn snap: navi' '$S/ring.0' && head -1 '$S/ring.0' | grep -q 'Turn snap: cp type 6 side' && grep -q 'Turn: navi type 40 ' '$S/ring.1'"
    # 0.7.1 late: the route guidance trace lines ("EVT cp-rg ") are carried the same way, the last 10 as "Rg snap: "
    run $SH "RING_MAX=49; ring_open; i=1; while [ \$i -le 14 ]; do ring_line \"11-28 14:33:13.000 I/JMKHUD(  88): EVT cp-rg first trig=handover rg=\$i man=- cur=- st=3 n=1 why=end seq=\$i pid=88\"; ring_line \"I/JMKHUD  ( 88): EVT guide n=\$i\"; i=\$((i + 1)); done; ring_line '11-28 14:33:14.000 I/JMKHUD(  88): Turn: cp type 2 side 0 junction 0 exit none state 1 -> far 67 (table) / near none'"
    check "$SH: rg snap: rotation carries the last 10 trace lines next to the last 20 turn lines" test "$(grep -c ' Rg snap: EVT cp-rg ' "$S/ring.0")" = 10 -a "$(grep -c ' Turn snap: ' "$S/ring.0")" = 20 -a "$(grep -c . "$S/ring.0")" = 30
    check "$SH: rg snap: the oldest kept is the 5th, with the line's own time and pid" bash -c "grep ' Rg snap: ' '$S/ring.0' | head -1 | grep -qx '1795000000 11-28 14:33:13.000 88 Rg snap: EVT cp-rg first trig=handover rg=5 man=- cur=- st=3 n=1 why=end seq=5 pid=88' && grep ' Rg snap: ' '$S/ring.0' | tail -1 | grep -q 'rg=14 '"
    run $SH "RING_MAX=30; ring_open"
    check "$SH: rg snap: carried again from its snap lines (no Rg snap: Rg snap)" bash -c "[ \$(grep -c ' Rg snap: EVT cp-rg ' '$S/ring.0') = 10 ] && ! grep -q 'Rg snap: Rg snap' '$S/ring.0'"
    # the triggers
    car t; S=$T/data/nemesis/jmk-autoplay-hud; mkdir -p "$S"; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"; echo 1795000000 > "$T/epoch"
    run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=frozen proj=cp age=31 seq=1 pid=7'"
    check "$SH: trigger: a marker is written (v, n=1, reason, t, proj, age)" test "$(cat "$S/capture")" = "$(printf 'v=1\nn=1\nreason=frozen\nt=1795000000\nproj=cp\nage=31')"
    check "$SH: trigger: the marker is 0644, no temp file is left" bash -c "case \$(ls -l '$S/capture') in -rw-r--r--*) ;; *) exit 1 ;; esac; test ! -e '$S/capture.tmp'"
    check "$SH: trigger: counted for the report (trig.frozen.cp)" test "$(count 20261128 trig.frozen.cp)" = 1
    echo 1795000300 > "$T/epoch"; run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=stuck-near proj=aa age=12 seq=2 pid=7'"
    check "$SH: trigger: a second one 300 s later is counted but writes no new marker (10 minutes apart)" test "$(count 20261128 trig.stuck-near.aa)" = 1 -a "$(sed -n 2p "$S/capture")" = "n=1"
    echo 1795000601 > "$T/epoch"; run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=stuck-near proj=aa age=12 seq=3 pid=7'"
    check "$SH: trigger: after 601 s the marker is n=2" test "$(sed -n 2p "$S/capture")" = "n=2" -a "$(sed -n 3p "$S/capture")" = "reason=stuck-near"
    run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=stuck-near proj=aa age=12 seq=3 pid=7'"
    check "$SH: trigger: the same line again (a replayed buffer) counts nothing" test "$(count 20261128 trig.stuck-near.aa)" = 2
    # caps: 3 frozen a day, 2 jump a day, 6 in all; every one 10 minutes after the last
    t=1795001300; for i in 4 5 6 7; do echo $t > "$T/epoch"; run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=frozen proj=cp age=40 seq=$i pid=7'"; t=$((t + 700)); done
    check "$SH: trigger: frozen is capped at 3 markers a day (n stops at 4: 1 frozen, 1 stuck-near, 2 more frozen)" test "$(sed -n 2p "$S/capture")" = "n=4"
    check "$SH: trigger: every occurrence is still counted (5 frozen)" test "$(count 20261128 trig.frozen.cp)" = 5
    for c in jump jump jump flicker; do t=$((t + 700)); echo $t > "$T/epoch"; seq=$((seq + 1)); run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=$c proj=cp age=1 seq=$((100 + t % 1000)) pid=7'"; done
    check "$SH: trigger: the daily total of 6 stops the markers (n=6 at most)" test "$(sed -n 2p "$S/capture")" = "n=6"
    run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=bogus proj=cp age=1 seq=900 pid=7'; evt_line 'I/JMKHUD  ( 7): EVT trigger code=Frozen proj=cp age=1 seq=901 pid=7'"
    check "$SH: trigger: an unknown code is ignored (nothing counted, no marker)" test "$(sed -n 2p "$S/capture")" = "n=6" -a ! -e "$EV/20261128/trig.bogus.cp"
    echo "Sun Nov 29 08:00:00 +09:00 2026" > "$T/date"; echo $((t + 90000)) > "$T/epoch"
    run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=frozen proj=cp age=bad seq=5000 pid=7'"
    check "$SH: trigger: the next day the caps start over (n=7), a bad age is 0" test "$(sed -n 2p "$S/capture")" = "n=7" -a "$(sed -n 6p "$S/capture")" = "age=0"
    check "$SH: trigger: capture.n survives (the counter only goes up)" test "$(cat "$S/capture.n")" = 7
    run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=step proj=cp age=1 kmh=40 m=1600 last=9 idx=15 was=15 seq=5001 pid=7'"
    check "$SH: trigger: 0.3.20 'step' (0.3.10 to 0.3.19 'reuse') is a known code (counted by reason and projection; the daily caps are the same as the other reasons)" test "$(cat "$EV"/*/trig.step.cp 2>/dev/null | tr -d "\n")" = 1
    # the capture report: 45 s after the marker one small report goes into MAP's outbox (the ring lines around the trigger, <= 7000 characters)
    car c; S=$T/data/nemesis/jmk-autoplay-hud; mkdir -p "$S"; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"; echo 1795000000 > "$T/epoch"; printf 'id=jmk-autoplay-hud\npackage-version=0.3.8\n' > "$P/NEMESIS.data"
    : > "$S/ring.0"; for ep in 1794999800 1794999950 1795000000 1795000020 1795000030 1795000060; do echo "$ep 11-28 14:33:12.000 7 EVT guide state=guiding proj=cp kind=right m=$ep exit=0 seq=1 pid=7" >> "$S/ring.0"; done
    echo '1795000010 11-28 14:33:12.000 7 Route: ask "quoted" zero' >> "$S/ring.0"
    echo '1795000012 11-28 14:33:12.000 7 Turn snap: cp type 2 side 0 junction 0 exit none state 1 -> far 67 (table) / near none' >> "$S/ring.0"
    echo '1795000013 11-28 14:33:12.000 7 Turn: cp type 1 side 0 junction 0 exit none state 1 -> far 70 (table) / near none' >> "$S/ring.0"
    echo '1795000014 11-28 14:33:12.000 7 Rg snap: EVT cp-rg end why=phone-stop st=1 real=3 trig=- ms=- seq=2 pid=7' >> "$S/ring.0"
    run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=frozen proj=cp age=31 seq=1 pid=7'; capture_flush"
    check "$SH: capture: a pending capture is not written before 45 s are over" test "$(ls "$OUT" | wc -l | tr -d ' ')" = 0 -a -f "$S/capture.pending"
    echo 1795000046 > "$T/epoch"; run $SH "capture_flush"
    f=$OUT/jmk-autoplay-hud-hud-capture-1.json
    check "$SH: capture: 46 s later the report is in the outbox, the pending file is gone, the marker stays" test -f "$f" -a ! -e "$S/capture.pending" -a -f "$S/capture"
    check "$SH: capture: msg, type, app and the marker's fields in the detail" bash -c "grep -q '\"msg\":\"hud capture frozen n=1\"' $f && grep -q '\"type\":\"hud\"' $f && grep -q 'reason=frozen n=1 t=1795000000 proj=cp age=31 ver=0.3.8' $f"
    check "$SH: capture: lines from 90 s before to 45 s after (1794999950 .. 1795000030), not the older, not the later" bash -c "grep -q 'm=1794999950' $f && grep -q 'm=1795000030' $f && ! grep -q 'm=1794999800' $f && ! grep -q 'm=1795000060' $f"
    check "$SH: capture: a line with a quote is left out" bash -c "! grep -q quoted $f"
    check "$SH: capture: 0.7.1 a Turn snap line (a copy) is left out, the turn line itself is in" bash -c "! grep -q 'Turn snap' $f && grep -q 'Turn: cp type 1 side' $f"
    check "$SH: capture: 0.7.1 late an Rg snap line (a copy) is left out" bash -c "! grep -q 'Rg snap' $f"
    check "$SH: capture: the file is one JSON line with escaped newlines only (no raw newline in the detail)" test "$(grep -c . "$f")" = 1
    # the size: 60 lines of 150 bytes in the window, the newest ones within 7000 characters
    car d; S=$T/data/nemesis/jmk-autoplay-hud; mkdir -p "$S"; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"; echo 1795000000 > "$T/epoch"; printf 'id=jmk-autoplay-hud\npackage-version=0.3.8\n' > "$P/NEMESIS.data"
    : > "$S/ring.1"; i=0; while [ $i -lt 120 ]; do echo "$((1795000000 - 80 + i)) 11-28 14:33:12.000 7 EVT guide state=guiding proj=cp kind=k$i m=$i exit=0 padding=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa seq=$i pid=7" >> "$S/ring.1"; i=$((i + 1)); done
    run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=jump proj=aa age=0 seq=1 pid=7'"; echo 1795000046 > "$T/epoch"; run $SH "capture_flush"
    f=$OUT/jmk-autoplay-hud-hud-capture-1.json
    check "$SH: capture: the detail stays within 7000 characters plus the head; the NEWEST lines before the trigger (m=79) and the OLDEST after it (m=81) are kept, not the oldest before (m=0) nor the newest after (m=119)" bash -c "test \$(wc -c < $f) -lt 7600 && grep -q ' m=79 ' $f && grep -q ' m=81 ' $f && ! grep -q ' m=0 ' $f && ! grep -q ' m=119 ' $f"
    check "$SH: capture: lines are '<seconds from the trigger> <pid> <message>' and the header says fmt=2" bash -c "grep -q 'ver=0.3.8 fmt=2' $f && grep -q '\\\\n-1 7 EVT guide' $f && grep -q '\\\\n+1 7 EVT guide' $f && ! grep -q '11-28 14:33' $f"
    # 0.3.10: the ring of 0.3.8's capture n=3 (the lane-hold of 2026-11-30 on one car), made of REAL lines: what the 0.3.8 report kept of it (test/fixtures/capture-n3-real.ring: +20 .. +42 s, about 3 lines a
    # second near a junction) and, for the quiet stretch before, the real ring of the same car's capture n=2 15 minutes earlier on the same road (capture-n2-real.ring: -90 .. +45 s at highway speed), moved to
    # fit -90 .. +19 s: the whole window must be in the report within 7000 characters
    car f; S=$T/data/nemesis/jmk-autoplay-hud; mkdir -p "$S"; echo "Sun Nov 30 12:38:40 +09:00 2026" > "$T/date"; echo 1796009920 > "$T/epoch"; printf 'id=jmk-autoplay-hud\npackage-version=0.3.9\n' > "$P/NEMESIS.data"
    awk -v d=879 '{ $1 = $1 + d; if ($1 < 1796009940) print }' "$here/fixtures/capture-n2-real.ring" > "$S/ring.1"
    cp "$here/fixtures/capture-n3-real.ring" "$S/ring.0"
    printf 'v=1\nn=3\nreason=lane-hold\nt=1796009920\nproj=cp\nage=0\ndue=1796009965\n' > "$S/capture.pending"
    echo 1796009966 > "$T/epoch"; run $SH "capture_flush"
    f=$OUT/jmk-autoplay-hud-hud-capture-3.json
    # 0.3.19: the text compare of the HUD frame's road name: a count per result (res cap rep bad), nothing for a wrong shape
    car t6t; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1950): EVT text-cmp res=same hl=3 cl=3 cap=0 hr=0 cr=0 hb=0 cb=0 seq=1 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT text-cmp res=same hl=5 cl=5 cap=0 hr=0 cr=0 hb=0 cb=0 seq=2 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT text-cmp res=prefix hl=5 cl=9 cap=0 hr=0 cr=0 hb=0 cb=0 seq=3 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT text-cmp res=diff hl=6 cl=4 cap=0 hr=1 cr=0 hb=0 cb=0 at=4 sfx=2 d=0 dx=0 ka=- kb=- seq=4 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT text-cmp res=diff hl=4 cl=4 cap=1 hr=0 cr=0 hb=1 cb=0 at=0 sfx=3 d=1 dx=-112 ka=H kb=H seq=5 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT text-cmp res=other hl=4 cl=4 cap=0 hr=0 cr=0 hb=0 cb=0 seq=6 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT text-cmp res=same hl=4 cl=4 cap=2 hr=0 cr=0 hb=0 cb=0 seq=7 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT text-cmp res=same hl=4 cl=4 cap=0 hr=0 cr=0 hb=0 seq=8 pid=1950'"
    check "$SH: text compare counts per result, cap, rep and bad; an unknown result, cap or a missing flag counts nothing" test "$(count 20261128 textcmp.same.0.0.0)" = 2 -a "$(count 20261128 textcmp.prefix.0.0.0)" = 1 -a "$(count 20261128 textcmp.diff.0.1.0)" = 1 -a "$(count 20261128 textcmp.diff.1.0.1)" = 1 -a "$(ls "$EV/20261128" | grep -c '^textcmp')" = 4
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: text compare report: the msg and the res cap rep bad n lines" bash -c "grep -q '\"msg\":\"hud text compare\"' $OUT/jmk-autoplay-hud-hud-20261128-textcmp.json && grep -qF 'res=same cap=0 rep=0 bad=0 n=2' $OUT/jmk-autoplay-hud-hud-20261128-textcmp.json && grep -qF 'res=diff cap=0 rep=1 bad=0 n=1' $OUT/jmk-autoplay-hud-hud-20261128-textcmp.json && grep -qF 'res=diff cap=1 rep=0 bad=1 n=1' $OUT/jmk-autoplay-hud-hud-20261128-textcmp.json"
    # 0.3.19 (GitHub #8): the stock cluster service's line against our "Text: cross" length; only lengths are counted, a stale or repeated line counts nothing; the logcat command per product
    car t6x; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "unset SECONDS; SECONDS=100; evt_line 'I/JMKHUD  ( 1950): Text: cross chars=5 utf16=10 utf8=13'; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is 예단포1'; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is 예단포1'; SECONDS=101; evt_line 'I/JMKHUD  ( 1950): Text: cross chars=5 utf16=10 utf8=13'; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is 예단포1로'; SECONDS=102; evt_line 'I/JMKHUD  ( 1950): Text: cross chars=7 utf16=14 utf8=19'; SECONDS=110; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is 가나다라마바사'; SECONDS=111; xc_line 'D/ClusterService(  790): other line'; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is '"
    check "$SH: stock service line: shorter by one character (-1 as characters, -3 as bytes) once, equal once, a stale or repeated line nothing, no text anywhere" bash -c "test \$(ls $EV/20261128 | grep -c '^xchk') = 2 && { test -f $EV/20261128/xchk.short.-1 || test -f $EV/20261128/xchk.short.-3; } && test -f $EV/20261128/xchk.eq.0 && ! grep -rq '예단포' $EV $T/data/nemesis 2>/dev/null"
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: stock service report: the msg, the product line and the res d n lines" bash -c "grep -q '\"msg\":\"hud cluster text check\"' $OUT/jmk-autoplay-hud-hud-20261128-xchk.json && grep -qF 'product=NEEV.KOR.0000.V039.001.260902' $OUT/jmk-autoplay-hud-hud-20261128-xchk.json && grep -qF 'res=eq d=0 n=1' $OUT/jmk-autoplay-hud-hud-20261128-xchk.json"
    # 0.3.21: the frame record's sums: each number added per projection and what; a wrong number or projection adds nothing; the report lines
    car t6o; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1950): EVT out-sum proj=cp frames=120 dir=0 hudpic=1 text=2 end=0 rej=0 late=0 seq=1 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT out-sum proj=cp frames=30 dir=0 hudpic=0 text=0 end=1 rej=0 late=0 seq=2 pid=1950'; evt_line 'I/JMKHUD  ( 1950): EVT out-sum proj=cp frames=30 dir=0 hudpic=0 text=0 end=1 rej=0 late=0 seq=2 pid=1950'; evt_line 'I/JMKHUD  ( 1951): EVT out-sum proj=aa frames=500 dir=0 hudpic=0 text=0 end=0 rej=7 late=3 pass=2 back=4 fclr=1 wait=6 seq=1 pid=1951'; evt_line 'I/JMKHUD  ( 1951): EVT out-sum proj=xx frames=5 seq=2 pid=1951'; evt_line 'I/JMKHUD  ( 1951): EVT out-sum proj=aa frames=1x rej=1234567 seq=3 pid=1951'; evt_line 'I/JMKHUD  ( 1951): EVT out proj=aa idx=- far=67 near=none m=10 txt=-/-1 hudtxt=-/-1 cl=sent hud=same mis=- seq=4 pid=1951'"
    check "$SH: out sums: added per projection and what, a replayed line once, a bad number or projection nothing, the EVT out line not counted" test "$(count 20261128 out.cp.frames)" = 150 -a "$(count 20261128 out.cp.text)" = 2 -a "$(count 20261128 out.cp.end)" = 1 -a "$(count 20261128 out.aa.rej)" = 7 -a "$(count 20261128 out.aa.late)" = 3 -a "$(count 20261128 out.aa.pass)" = 2 -a "$(count 20261128 out.aa.back)" = 4 -a "$(count 20261128 out.aa.fclr)" = 1 -a "$(count 20261128 out.aa.wait)" = 6 -a "$(count 20261128 out.aa.frames)" = 500 -a "$(count 20261128 out.cp.dir)" = none -a "$(ls "$EV/20261128" | grep -c '^out')" = 11
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: out report: the msg and the proj what n lines" bash -c "grep -q '\"msg\":\"hud out checks\"' $OUT/jmk-autoplay-hud-hud-20261128-out.json && grep -qF 'proj=cp what=frames n=150' $OUT/jmk-autoplay-hud-hud-20261128-out.json && grep -qF 'proj=aa what=late n=3' $OUT/jmk-autoplay-hud-hud-20261128-out.json && grep -qF 'proj=aa what=back n=4' $OUT/jmk-autoplay-hud-hud-20261128-out.json && grep -qF 'proj=aa what=fclr n=1' $OUT/jmk-autoplay-hud-hud-20261128-out.json"
    # porter redesign 4.9: report-only effect check sums (EVT eff-sum -> eff.<proj>.<what> -> "hud effect check")
    car t6eff; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1960): EVT eff-sum proj=aa in=20 out=0 skip=3 badturn=0 baddist=0 badunit=0 zero=1 bad=0 seq=1 pid=1960'; evt_line 'I/JMKHUD  ( 1960): EVT eff-sum proj=aa in=20 out=0 skip=3 badturn=0 baddist=0 badunit=0 zero=1 bad=0 seq=1 pid=1960'; evt_line 'I/JMKHUD  ( 1961): EVT eff-sum proj=cp in=10 out=20 skip=2 badturn=2 baddist=1 badunit=0 zero=0 bad=1 seq=1 pid=1961'; evt_line 'I/JMKHUD  ( 1961): EVT eff-sum proj=xx in=5 out=5 seq=2 pid=1961'; evt_line 'I/JMKHUD  ( 1961): EVT eff-sum proj=aa in=1x bad=1234567 seq=3 pid=1961'"
    check "$SH: eff-sum counts: per projection and what, replayed once, bad numbers/proj ignored" test "$(count 20261128 eff.aa.in)" = 20 -a "$(count 20261128 eff.aa.skip)" = 3 -a "$(count 20261128 eff.aa.zero)" = 1 -a "$(count 20261128 eff.aa.out)" = none -a "$(count 20261128 eff.cp.in)" = 10 -a "$(count 20261128 eff.cp.out)" = 20 -a "$(count 20261128 eff.cp.badturn)" = 2 -a "$(count 20261128 eff.cp.baddist)" = 1 -a "$(count 20261128 eff.cp.bad)" = 1
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: eff report: msg hud effect check and proj what n lines" bash -c "grep -q '\"msg\":\"hud effect check\"' $OUT/jmk-autoplay-hud-hud-20261128-eff.json && grep -qF 'proj=aa what=zero n=1' $OUT/jmk-autoplay-hud-hud-20261128-eff.json && grep -qF 'proj=cp what=badturn n=2' $OUT/jmk-autoplay-hud-hud-20261128-eff.json && grep -qF 'proj=cp what=bad n=1' $OUT/jmk-autoplay-hud-hud-20261128-eff.json"
    # 0.6.5: Leafia's primary step (aastep: one count per why), what the legacy events met (aastep-sum: numbers added, gapd as a bucket), the phone fingerprint (aafp: one count)
    car t6s; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "evt_line 'I/JMKHUD  ( 1952): EVT aastep proj=aa n=2 t=2,4 orig=1 p=0 why=t12 seq=1 pid=1952'; evt_line 'I/JMKHUD  ( 1952): EVT aastep proj=aa n=2 t=2,4 orig=1 p=0 why=t12 seq=1 pid=1952'; evt_line 'I/JMKHUD  ( 1952): EVT aastep proj=aa n=2 t=36,4 orig=1 p=0 why=t36 seq=2 pid=1952'; evt_line 'I/JMKHUD  ( 1952): EVT aastep proj=aa n=1 t=4 orig=0 p=0 why=bogus seq=3 pid=1952'; evt_line 'I/JMKHUD  ( 1953): EVT aastep proj=aa n=2 t=2,4 orig=1 p=1 why=nomatch seq=1 pid=1953'; evt_line 'I/JMKHUD  ( 1952): EVT aastep proj=cp n=1 t=4 orig=0 p=0 why=orig seq=4 pid=1952'; evt_line 'I/JMKHUD  ( 1952): EVT aastep-sum proj=aa n=40 e2=12 e14=3 turn=20 d=5 opened=15 held=2 gapd=-20 seq=5 pid=1952'; evt_line 'I/JMKHUD  ( 1952): EVT aastep-sum proj=aa n=9 e2=1 e14=0 turn=0 d=8 opened=0 held=0 gapd=900 seq=6 pid=1952'; evt_line 'I/JMKHUD  ( 1952): EVT aastep-sum proj=aa n=1 e2=1x d=1234567 gapd=-1 seq=7 pid=1952'; evt_line 'I/JMKHUD  ( 1952): EVT aafp proj=aa api=N n=20 u2=0 u3=20 uo=0 gap=2000 seq=8 pid=1952'; evt_line 'I/JMKHUD  ( 1952): EVT aafp proj=aa api=L n=5 u2=5 u3=0 uo=0 gap=2500 seq=9 pid=1952'; evt_line 'I/JMKHUD  ( 1952): EVT aafp proj=aa api=X n=5 u2=5 u3=0 uo=0 gap=2500 seq=10 pid=1952'"
    check "$SH: aastep counts: per why, a replayed line once, a bad why or projection nothing; the sums added, gapd bucketed, bad numbers nothing" test "$(count 20261128 aastep.t12)" = 1 -a "$(count 20261128 aastep.t36)" = 1 -a "$(count 20261128 aastep.e2)" = 13 -a "$(count 20261128 aastep.d)" = 13 -a "$(count 20261128 aastep.opened)" = 15 -a "$(count 20261128 aastep.held)" = 2 -a "$(count 20261128 aastep.gapd.near)" = 1 -a "$(count 20261128 aastep.gapd.above)" = 1 -a "$(count 20261128 aastep.nomatch)" = 1 -a "$(count 20261128 aastep.orig)" = none -a "$(count 20261128 aastep.bogus)" = none
    check "$SH: aafp: one count per guidance under api, unit shape and gap; a bad api nothing" test "$(count 20261128 aafp.N.tenth.g20)" = 1 -a "$(count 20261128 aafp.L.whole.g25)" = 1 -a "$(count 20261128 aafp.X.whole.g25)" = none
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: aastep and aafp reports: the msgs and the lines" bash -c "grep -q '\"msg\":\"aa primary step\"' $OUT/jmk-autoplay-hud-hud-20261128-aastep.json && grep -qF 'what=e2 n=13' $OUT/jmk-autoplay-hud-hud-20261128-aastep.json && grep -qF 'gapd=near n=1' $OUT/jmk-autoplay-hud-hud-20261128-aastep.json && grep -q '\"msg\":\"aa phone fingerprint\"' $OUT/jmk-autoplay-hud-hud-20261128-aafp.json && grep -qF 'api=N unit=tenth gap=g20 n=1' $OUT/jmk-autoplay-hud-hud-20261128-aafp.json"
    # 0.3.21 (GitHub #8, measurement only): every stock service line, ours (a Text: cross within 3 s) and not ours: the character count and the class of the first and last character
    car t6y; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"
    run $SH "unset SECONDS; SECONDS=100; evt_line 'I/JMKHUD  ( 1950): Text: cross chars=5 utf16=10 utf8=13'; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is 예단포1'; SECONDS=200; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is 예단포1로'; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is 예단포1로'; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is 좌회전 12 '; xc_line \"D/ClusterService(  790): updateTPCrossroadName()::crossroadname is \$(printf 'a\\001')\"; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is '; xc_line 'D/ClusterService(  790): updateTPCrossroadName()::crossroadname is ABC'"
    check "$SH: text ends: ours and the stock navi apart, count, first and last class; an empty text is none; no text anywhere" bash -c "test \"\$(cat $EV/20261128/xcls.jmk.4.hangul.digit)\" = 1 && test \"\$(cat $EV/20261128/xcls.other.5.hangul.hangul)\" = 2 && test -f $EV/20261128/xcls.other.7.hangul.space && test -f $EV/20261128/xcls.other.2.other.control && test -f $EV/20261128/xcls.other.0.none.none && test -f $EV/20261128/xcls.other.3.other.other && ! grep -rq '예단포' $EV $T/data/nemesis 2>/dev/null"
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: text ends report: the msg, the product line and the src chars first last n lines" bash -c "grep -q '\"msg\":\"hud cluster text ends\"' $OUT/jmk-autoplay-hud-hud-20261128-xcls.json && grep -qF 'product=NEEV.KOR.0000.V039.001.260902' $OUT/jmk-autoplay-hud-hud-20261128-xcls.json && grep -qF 'src=other chars=5 first=hangul last=hangul n=2' $OUT/jmk-autoplay-hud-hud-20261128-xcls.json && grep -qF 'src=jmk chars=4 first=hangul last=digit n=1' $OUT/jmk-autoplay-hud-hud-20261128-xcls.json"
    run $SH "evt_logcat_cmd"; cp "$WORK/out" "$T/cmd.default"; run $SH "getprop() { echo SP2PE.KOR.0000.V039.001.260902; }; evt_logcat_cmd"; cp "$WORK/out" "$T/cmd.sp2pe"; run $SH "JMK_HUD_EVT_CMD='cat x'; evt_logcat_cmd"; cp "$WORK/out" "$T/cmd.test"
    check "$SH: logcat command: unchanged on other products, the system buffer and the service tag only on SP2PE, the test override wins" bash -c "test \"\$(cat $T/cmd.default)\" = 'logcat -v time -s JMKHUD:I' && test \"\$(cat $T/cmd.sp2pe)\" = 'logcat -v time -b main -b system -s JMKHUD:I ClusterService:D' && test \"\$(cat $T/cmd.test)\" = 'cat x'"
    check "$SH: capture n=3 real ring: the report is written and the detail (head included) is within 7000 + head characters" bash -c "test -f $f && test \$(wc -c < $f) -lt 7600"
    check "$SH: capture n=3 real ring: the time BEFORE the trigger is in it, from -90 s to the trigger (the oldest line is at -85 s or earlier, the newest before it within 10 s)" bash -c "grep -Eq '[^0-9]-(8[5-9]|90) ' $f && grep -Eq '\\\\n-([0-9]|10) ' $f"
    check "$SH: capture n=3 real ring: the time AFTER it is in it, to +45 s (a line within 10 s after, and one at +40 s or later)" bash -c "grep -Eq '\\\\n[+]([0-9]|10) ' $f && grep -Eq '\\\\n[+](4[0-5]) ' $f"
    check "$SH: capture n=3 real ring: the trigger's own line is in it" bash -c "grep -q 'EVT trigger code=jump' $f || grep -q 'lane-hold' $f"
    # 1.0.4 (6z.12): CarPlay display scaling daily tally + immediate revert report (with why=)
    car t6cs; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"; echo 1795843992 > "$T/epoch"
    run $SH "evt_line 'I/JMKHUD  ( 1970): EVT cp-scale w=1920 h=720 pct=80 eff=80 split=0 res=ok seq=1 pid=1970'; evt_line 'I/JMKHUD  ( 1970): EVT cp-scale w=800 h=480 pct=70 eff=70 split=0 res=reverted why=process_died seq=2 pid=1970'; evt_line 'I/JMKHUD  ( 1970): EVT cp-scale w=800 h=480 pct=70 eff=70 split=0 res=reverted why=process_died seq=2 pid=1970'"
    check "$SH: cp-scale counts: daily bucket ok + reverted (deduped) + immediate outbox report on revert" bash -c "test \"\$(cat $EV/20261128/cpscale.1920.80.80.0.ok)\" = 1 && test \"\$(cat $EV/20261128/cpscale.800.70.70.0.reverted)\" = 1 && grep -q '\"msg\":\"hud cp scale reverted\"' $OUT/jmk-autoplay-hud-hud-*-cpscale-rev.json && grep -qF 'w=800 h=480 pct=70 eff=70 split=0 res=reverted why=process_died' $OUT/jmk-autoplay-hud-hud-*-cpscale-rev.json"
    echo "Sun Nov 29 00:01:02 +09:00 2026" > "$T/date"; run $SH "evt_flush"
    check "$SH: cp-scale daily report: msg hud cp scale and lines" bash -c "grep -q '\"msg\":\"hud cp scale\"' $OUT/jmk-autoplay-hud-hud-20261128-cpscale.json && grep -qF 'w=1920 pct=80 eff=80 split=0 res=ok n=1' $OUT/jmk-autoplay-hud-hud-20261128-cpscale.json && grep -qF 'w=800 pct=70 eff=70 split=0 res=reverted n=1' $OUT/jmk-autoplay-hud-hud-20261128-cpscale.json"
    # no outbox (MAP is not there): the pending file goes, nothing breaks    # no outbox (MAP is not there): the pending file goes, nothing breaks
    car e; S=$T/data/nemesis/jmk-autoplay-hud; mkdir -p "$S"; echo "Sat Nov 28 14:33:12 +09:00 2026" > "$T/date"; echo 1795000000 > "$T/epoch"; rm -rf "$OUT"
    run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=frozen proj=cp age=1 seq=1 pid=7'"; echo 1795000046 > "$T/epoch"; run $SH "capture_flush"
    check "$SH: capture: without the outbox the pending capture is dropped (the marker stays)" test ! -e "$S/capture.pending" -a -f "$S/capture"
    # the clock not set: counted nowhere, no marker
    car u; S=$T/data/nemesis/jmk-autoplay-hud; mkdir -p "$S"; echo "Thu Jan  1 18:30:11 +09:00 1970" > "$T/date"; echo 12 > "$T/epoch"
    run $SH "evt_line 'I/JMKHUD  ( 7): EVT trigger code=frozen proj=cp age=1 seq=1 pid=7'"
    check "$SH: trigger: an unset clock writes no marker" test ! -e "$S/capture"
done
echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
