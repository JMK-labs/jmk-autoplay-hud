#!/usr/bin/env bash
# The Keep / EndLog / Evt (0.3.2) and RawLanes (0.3.3) JVM cases of HUD 0.3.2 on their own (the same ones test/check-scripts.sh runs): core absent / late / gated → the display stays;
# the core's drop and the cause of each end; a restart asks once; the counting lines. Needs javac and java (Java 7 class level).
# 0.6.0 (6t F2): the sources call Stock directly; test/stock-stub/com/jmk/hud/Stock.java is the test stand-in (reflection on the test doubles, as before F2).
#   bash apps/jmk-autoplay-hud/test/keep/run-keep.sh
here="$(cd "$(dirname "$0")" && pwd)"; P="$(cd "$here/../.." && pwd)"
KT=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-keep.XXXXXX"); trap 'rm -rf "$KT"' EXIT
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -sourcepath "$P/src/tbt/bar:$P/src/tbt/turns:$P/src/tbt:$P/src/tbt/stubs" -d "$KT" $(find "$here/stub" -name '*.java') $(find "$here/../jvm/stub/android/content" "$here/../frame/stub" -name '*.java') "$here/../jvm/stub/android/os/Bundle.java" "$here/../jvm/stub/android/os/IBinder.java" "$here/../jvm/stub/android/os/RemoteException.java" "$here/../jvm/stub/android/os/Binder.java" $(find "$P/src/callout/jmkhud/link" -name '*.java' | grep -v '/android/') \
    "$here/../stock-stub/com/jmk/hud/Stock.java" "$P/src/tbt/com/jmk/hud/Keep.java" "$P/src/tbt/com/jmk/hud/EndLog.java" "$P/src/tbt/com/jmk/hud/Evt.java" "$P/src/tbt/com/jmk/hud/RawLanes.java" "$P/src/tbt/com/jmk/hud/Idx.java" "$P/src/tbt/stubs/com/tcc/iap2/Iap2NotiMsg.java" "$P/src/tbt/com/jmk/hud/Resub.java" "$P/src/tbt/bar/com/jmk/hud/AaEnd.java" "$P/src/tbt/com/jmk/hud/AaConn.java" "$P/src/tbt/bar/com/jmk/hud/Vals.java" "$P/src/tbt/bar/com/jmk/hud/EvtLine.java" "$P/src/tbt/bar/com/jmk/hud/Guide.java" "$P/src/tbt/bar/com/jmk/hud/GuideKind.java" "$P/src/tbt/bar/com/jmk/hud/Trig.java" "$P/src/tbt/bar/com/jmk/hud/Release.java" "$P/src/tbt/bar/com/jmk/hud/LaneStale.java" "$P/src/tbt/bar/com/jmk/hud/Near.java" "$P/src/tbt/bar/com/jmk/hud/CpDist.java" "$P/src/tbt/bar/com/jmk/hud/Bar.java" "$P/src/tbt/bar/com/jmk/hud/SpeedWindow.java" "$P/src/tbt/bar/com/jmk/hud/HudList.java" "$P/src/tbt/bar/com/jmk/hud/Out.java" "$P/src/tbt/bar/com/jmk/hud/BarOut.java" "$P/src/tbt/com/jmk/hud/TbtClear.java" "$P/src/tbt/com/jmk/hud/TextLog.java" "$here/ResubTest.java" "$here/AaEndTest.java" "$here/AaConnTest.java" "$here/KeepTest.java" "$here/EndLogTest.java" "$here/EvtTest.java" 2>"$KT.err" \
    || { echo "FAIL the sources do not compile"; exit 1; }
rc=0; n=0
for sc in none late latekeep latestale again againdrop gate separate restart restartkeep restartnone keep drop refresh refreshrecheck norefresh silence recheck busy notes; do
    out=$(java -cp "$KT" com.jmk.hud.KeepTest $sc 2>/dev/null | tail -1); n=$((n + 1))
    [ "$out" = "keep: $sc passed" ] || { echo "FAIL keep $sc: $out"; rc=1; }
done
for c in EndLogTest:"endlog: passed" EvtTest:"evt: passed" ResubTest:"resub: passed" AaEndTest:"aaend: passed" AaConnTest:"aaconn: passed"; do
    out=$(java -cp "$KT" com.jmk.hud.${c%%:*} 2>/dev/null | tail -1); n=$((n + 1))
    [ "$out" = "${c#*:}" ] || { echo "FAIL ${c%%:*}: $out"; rc=1; }
done
RL=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-rawlanes.XXXXXX")
if javac -source 7 -target 7 -Xlint:-options -d "$RL" $(find "$here/../rawlanes/stub" -name '*.java') "$here/../stock-stub/com/jmk/hud/Stock.java" "$P/src/tbt/com/jmk/hud/RawLanes.java" "$P/src/tbt/com/jmk/hud/Evt.java" "$P/src/tbt/com/jmk/hud/Idx.java" "$P/src/tbt/com/jmk/hud/Resub.java" "$here/stub/android/os/SystemClock.java" "$P/src/tbt/bar/com/jmk/hud/EvtLine.java" "$here/../rawlanes/RawLanesTest.java" 2>/dev/null; then
    out=$(java -cp "$RL" com.jmk.hud.RawLanesTest 2>/dev/null | tail -1); n=$((n + 1))
    [ "$out" = "rawlanes: passed" ] || { echo "FAIL RawLanesTest: $out"; rc=1; }
else echo "FAIL the RawLanes sources do not compile"; rc=1; fi
rm -rf "$RL"
echo "---- $n scenarios, $([ $rc = 0 ] && echo all passed || echo FAILED)"
exit $rc
