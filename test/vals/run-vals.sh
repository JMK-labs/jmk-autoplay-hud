#!/usr/bin/env bash
# HUD 0.3.17: the six value slots against the REAL property service of an Android 19 emulator (adbd as root): names of 31 characters and values of 91 characters are read, a name of 32
# characters or a value of 92 cannot even be set, and the old long switch names cannot be set either. Without such an emulator: skipped.
#   bash apps/jmk-autoplay-hud/test/vals/run-vals.sh
here="$(cd "$(dirname "$0")" && pwd)"; P="$(cd "$here/../.." && pwd)"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}; platform=$sdk/platforms/android-19/android.jar; d8=$sdk/build-tools/35.0.0/d8
dev=$(adb devices 2>/dev/null | awk '/^emulator-[0-9]+\tdevice$/ {print $1}' | while read -r d; do [ "$(adb -s "$d" shell getprop ro.build.version.sdk 2>/dev/null </dev/null | tr -d '\r')" = 19 ] && { echo "$d"; break; }; done)
if [ -z "$dev" ] || [ ! -f "$platform" ] || [ ! -x "$d8" ]; then echo "skip: no Android 19 emulator / SDK (the property test not run)"; exit 0; fi
W=$(mktemp -d "${TMPDIR:-/tmp}/jmk-vals.XXXXXX"); trap 'rm -rf "$W"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }; fail() { echo "FAIL  $1"; FAILN=$((FAILN + 1)); }
sh_() { adb -s "$dev" shell "$@" </dev/null | tr -d '\r'; }
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$W/c" "$P/src/tbt/bar/com/jmk/hud/Vals.java" "$P/src/tbt/bar/com/jmk/hud/EvtLine.java" "$here/dev/com/jmk/hud/ValsDevTest.java" || { echo "FAIL the test does not compile"; exit 1; }
(cd "$W/c" && jar cf "$W/t.jar" .) && mkdir -p "$W/d" && "$d8" --min-api 19 --lib "$platform" --output "$W/d" "$W/t.jar" >/dev/null 2>&1 || { echo "FAIL d8"; exit 1; }
cp "$W/d/classes.dex" "$W/classes.dex"; (cd "$W" && zip -q vt.jar classes.dex)
RD=/data/local/tmp/jmkvals; sh_ "mkdir -p $RD" >/dev/null; adb -s "$dev" push "$W/vt.jar" $RD/vt.jar >/dev/null 2>&1 </dev/null
N="persist.gen5w.hv"
set_() { sh_ "setprop $1 '$2'; echo rc=\$?" | tail -1; }
clear_() { for s in a l r s w x; do sh_ "setprop $N.$s ''" >/dev/null; done; }
clear_
run() { sh_ "CLASSPATH=$RD/vt.jar app_process /system/bin com.jmk.hud.ValsDevTest 2>&1" | grep '^DEV'; }
[ "$(run)" = "DEV a=- l=- r=- s=- w=-" ] && ok "no property set: no slot is there" || fail "nothing set: $(run)"
# arbitrary values, as AutoPlay would write them
A="1;500;200;150;4;6,9;10;20"; L="1;300;1;0;2;3;1"; R="1;1;11;12;1300"; S="1;120;40;600;20;10;100;50;500;120;5"; Wv="1;40;1:0,2:1,3:2,4:3,5:4,6:5;1:0,2:1;25"; X="1;ac00;b098;b2e4;b77c"
for p in "a:$A" "l:$L" "r:$R" "s:$S" "w:$Wv" "x:$X"; do [ "$(set_ $N.${p%%:*} "${p#*:}")" = rc=0 ] || fail "setprop $N.${p%%:*}"; done
[ "$(run)" = "DEV a=500/150 l=300/300 r=11/1 s=120 w=40/6/1" ] && ok "the six properties are read by the real Vals (names of 18 characters, values up to 37)" || fail "six slots: $(run)"
# a value of exactly 91 characters can be set and read; one of 92 cannot be set
pairs="1:0"; k=0; while [ $k -lt 19 ]; do pairs="$pairs,1:0"; k=$((k + 1)); done
w91="1;40;$pairs;1:0;25"
[ ${#w91} -eq 91 ] && [ "$(set_ $N.w "$w91")" = rc=0 ] && [ "$(sh_ "getprop $N.w")" = "$w91" ] && ok "a value of 91 characters is set and read back by the property service" || fail "91 characters: ${#w91}"
[ "$(run | sed 's/ w=.*//')" = "DEV a=500/150 l=300/300 r=11/1 s=120" ] && run | grep -q " w=40/" && ok "... and read by Vals" || fail "the 91-character slot w: $(run)"
w92="${w91}0"
[ "$(set_ $N.w "$w92")" != rc=0 ] && ok "a value of 92 characters cannot be set (so a longer slot could never reach the add-on)" || fail "92 characters were accepted: the limit is not what the design says"
# the names: 31 characters work, 32 and 33 do not (the old switch names)
n31="persist.gen5w.hud.tr.dmove.live"; n32="persist.gen5w.hud.tr.lanehold.on"; n33="persist.gen5w.hud.tr.lanestale.on"
[ ${#n31} -eq 31 ] && [ ${#n32} -eq 32 ] && [ ${#n33} -eq 33 ] || fail "the name lengths"
[ "$(set_ $n31 7)" = rc=0 ] && [ "$(sh_ "getprop $n31")" = 7 ] && ok "a property name of 31 characters is set and read back" || fail "31"
[ "$(set_ $n32 1)" != rc=0 ] && [ -z "$(sh_ "getprop $n32")" ] && ok "a name of 32 characters (the old lane-hold switch) cannot be set" || fail "32"
[ "$(set_ $n33 1)" != rc=0 ] && [ -z "$(sh_ "getprop $n33")" ] && ok "a name of 33 characters (the old lane-stale switch) cannot be set" || fail "33"
sh_ "setprop $n31 ''" >/dev/null; clear_
echo "$PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
