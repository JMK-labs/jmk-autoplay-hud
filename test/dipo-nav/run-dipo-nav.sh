#!/usr/bin/env bash
# jmk-autoplay-hud h41: standalone pure-JVM test runner for DiPO CarPlay nav pure modules
# (CpTurn and CpJunction). Zero Android stubs required: verifies Java 7 / KitKat API 19 purity.
#   bash apps/jmk-autoplay-hud/test/dipo-nav/run-dipo-nav.sh
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
P="$(cd "$here/../.." && pwd)"
S="$P/src/tbt/turns/com/jmk/hud"
W="$(mktemp -d "${TMPDIR:-/tmp}/jmk-dipo-nav.XXXXXX")"
trap 'rm -rf "$W"' EXIT

javac -encoding UTF-8 -source 7 -target 7 -Xlint:-options -d "$W/cls" \
    "$S/CpTurn.java" \
    "$S/CpJunction.java" \
    "$S/HudF2Nul.java" \
    "$P/test/cpturn/com/jmk/hud/CpTurnTest.java" \
    "$P/test/cpjunction/com/jmk/hud/CpJunctionTest.java" \
    "$P/test/hudf2nul/com/jmk/hud/HudF2NulTest.java"

rc=0
for cls in CpTurnTest CpJunctionTest HudF2NulTest; do
    if out=$(java -cp "$W/cls" "com.jmk.hud.$cls"); then
        echo "ok   $cls: $out"
    else
        echo "FAIL $cls:"
        echo "$out"
        rc=1
    fi
done
echo "---- 3 pure-JVM dipo-nav tests, $([ $rc = 0 ] && echo all passed || echo FAILED)"
exit $rc
