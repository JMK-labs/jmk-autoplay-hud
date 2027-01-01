#!/usr/bin/env bash
here="$(cd "$(dirname "$0")" && pwd)"; P="$(cd "$here/../.." && pwd)"; S=$P/src/tbt
tests=${*:-"OutTest:frame:frame/stub EffectCheckTest:frame:frame/stub AaStepTest:frame:frame/stub AaBlankTest:frame:frame/stub CpDistTest:frame:rawlanes/stub TrigTest:trig LaneFarTest:trig:rawlanes/stub LaneHoldTest:trig:rawlanes/stub WordTest:word TurnsTest:turns ReleaseTest:release GuideTest:guide BarTest:bar SpeedWindowTest:bar ValsTest:vals TextLogTest:textcmp:textcmp/stub CalloutOpenTest:callout:callout/stub HookTellTest:callout:callout/stub GpmH41Test:gpm:gpm/stub AaReadyTest:gpm:gpm/stub AaNavLiveTest:gpm:gpm/stub GpmBtReregTest:gpm DipoConnTest:dipoconn CpTurnTest:cpturn CpJunctionTest:cpjunction HudF2NulTest:hudf2nul MainOwnerTest:naviowner StockClusterRestoreTest:naviowner:naviowner/stub AaStopCleanupTest:naviowner NaviJunctionGateTest:naviowner:naviowner/stub NaviPriTest:navipri:navipri/stub NaviTbtTraceTest:navipri StockLanesTest:navipri SlanesNextTest:navipri LaneEngineV2Test:navipri CpShadowTest:navipri PhoneGateTest:navipri EvTest:ev:ev/stub HudKaTest:frame:frame/stub HudSlot3Test:frame:frame/stub HudD2Test:frame:frame/stub PhoneGateClearTest:phonegate:frame/stub ReleaseHudTest:release CpFieldsTest:cpfields:cpfields/stub V040FactsTest:v040facts:turnsout/stub StockHoldTest:navipri:navipri/stub StockLaneDistTest:navipri:navipri/stub KkBlueTest:lanes:lanes/stub CpNavLockTest:cpnav:cpnav/stub HudPairTest:frame:frame/stub CpWaitTest:frame:rawlanes/stub CpLaneLifeTest:trig:rawlanes/stub TurnWaitWalkTest:frame:frame/stub FrameWaitWalkTest:frame:rawlanes/stub StockPaintWalkTest:navipri:navipri/stub LaneAgainTest:navipri:navipri/stub CpSplitWTest:navipri CpScaleTest:dipo CpLaneDistTest:dipo FirstPlayTest:dipo StarPopupTest:dipo"}
rc=0; n=0
for t in $tests; do
    name=${t%%:*}; dir=${t#*:}; extra=; case "$dir" in *:*) extra=$P/test/${dir#*:}; dir=${dir%%:*} ;; esac
    W=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-jvm.XXXXXX"); mkdir -p "$W/com/com/jmk/hud"
    for c in "$S"/com/jmk/hud/*.java; do case "$c" in */Near.java) ;; *) cp "$c" "$W/com/com/jmk/hud/" ;; esac; done
    if ! javac -nowarn -encoding UTF-8 -source 7 -target 7 -Xlint:-options -d "$W/cls" -sourcepath "${extra:+$extra:}$S/bar:$S/turns:$W/com:$P/src/callout:$S/stubs:$here/stub:$P/test/stock-stub" \
            $( [ -n "$extra" ] && find "$extra" -name '*.java') $(find "$here/stub" -name '*.java' | while IFS= read -r f; do [ -n "$extra" ] && [ -f "$extra/${f#$here/stub/}" ] || echo "$f"; done) "$P/test/$dir/com/jmk/hud/$name.java" 2> "$W/err"; then
        echo "FAIL $name: does not compile"; sed -n 1,12p "$W/err"; rc=1; rm -rf "$W"; continue
    fi
    out=$(cd "$W" && java -Djmk.hud="$P" -cp "$W/cls" com.jmk.hud.$name 2>&1); jrc=$?; n=$((n + 1))
    last=$(printf '%s\n' "$out" | grep -E '(^|[^0-9])[0-9]+[[:space:]]+(bad|failed)([^a-zA-Z0-9_]|$)|passed' | tail -1)
    [ -z "$last" ] && last=$(printf '%s\n' "$out" | tail -1)
    case "$last" in *" 0 bad"*|*" 0 failed"*|*passed*) ok=1 ;; *) ok=0 ;; esac
    case "$last" in *FAIL*|*" FAILED"*|"") ok=0 ;; esac
    printf '%s\n' "$out" | grep -Eq '^FAIL\b|^Exception in thread' && ok=0
    [ $jrc -ne 0 ] && ok=0
    printf '%s\n' "$last" | grep -Eq '(^|[^0-9])[1-9][0-9]*[[:space:]]+(failed|bad)([^a-zA-Z0-9_]|$)' && ok=0
    [ $ok = 1 ] && echo "ok   $name: $last" || { echo "FAIL $name (exit=$jrc): $(echo "$out" | grep -E 'FAIL|Exception|Error' | head -5) | $last"; rc=1; }
    rm -rf "$W"
done
echo "---- $n JVM tests, $([ $rc = 0 ] && echo all passed || echo FAILED)"
exit $rc
