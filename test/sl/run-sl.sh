#!/usr/bin/env bash
# HUD 0.3.14: the connector in the DiPO bridge result dex AS BUILT (smali round trip included), checked two ways.
#   bash apps/jmk-autoplay-hud/test/sl/run-sl.sh [<DiPO bridge result dex>]      (default: JMK_SL_DEX)
#   static  (baksmali, no device): Link and its receiver class are in the dex; nothing of the earlier receiver (the com/jmk/x classes, its action and its log words) is; the three call
#           sites are in the three stock methods, once each
#   running (the Android 19 emulator; without one: skipped): LinkTest runs against the dex's own Link with a recording double of the stock CarPlayService in front of it:
#           the three ops make exactly the stock calls, the flag, the owner rewrite, the ms expiry, the receiver's reading of the extras, the refusals
here="$(cd "$(dirname "$0")" && pwd)"
DEX=${1:-${JMK_SL_DEX:-}}
root="$(cd "$here/../../../.." && pwd)"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}; platform=$sdk/platforms/android-19/android.jar; d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$root/tools/bin}; [ -f "$jars/baksmali-2.5.2.jar" ] || jars=${JMK_MAIN_TREE:-/Users/jmk/dev/ioniq5-dev}/tools/bin
[ -f "$DEX" ] || { echo "skip: the connector test not run, missing: ${DEX:-the DiPO result dex, argument 1}"; exit 0; }
W=$(mktemp -d "${TMPDIR:-/tmp}/jmk-sl.XXXXXX"); trap 'rm -rf "$W"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }; fail() { echo "FAIL  $1"; FAILN=$((FAILN + 1)); }
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$DEX" -o "$W/t" >/dev/null 2>&1 || { echo "FAIL baksmali"; exit 1; }
T=$W/t
[ -f "$T/com/jmk/hud/Link.smali" ] && [ -f "$T/com/jmk/hud/Link\$Rx.smali" ] && ok "the connector and its receiver class are in the dex" || fail "Link / Link\$Rx missing"
[ ! -e "$T/com/jmk/x" ] && ok "no com/jmk/x classes (the earlier receiver is gone)" || fail "com/jmk/x is still in the dex"
if grep -rlE 'Lcom/jmk/x/|com\.jmk\.hud\.S1|"S1 ' "$T" >/dev/null 2>&1; then fail "the earlier receiver's names are still in the dex: $(grep -rlE 'Lcom/jmk/x/|com\.jmk\.hud\.S1|"S1 ' "$T" | head -3 | tr '\n' ' ')"; else ok "nothing of the earlier receiver (class names, action, log words) is in the dex"; fi
site() {   # site <smali> <method header> <invoke text>: the invoke is inside that method, once in the whole tree
    local f=$T/$1 h=$2 inv=$3 n
    n=$(awk -v h="$h" -v inv="$inv" '$0 ~ "^\\.method" { in_m = index($0, h) > 0 } in_m && index($0, inv) > 0 { c++ } END { print c + 0 }' "$f")
    [ "$n" = 1 ] && [ "$(grep -rF -- "$inv" "$T" | wc -l | tr -d ' ')" = 1 ]
}
site com/daudio/app/dipo/service/DipoService.smali "onCreate()V" "Lcom/jmk/hud/Link;->register(Landroid/content/Context;)V" && ok "DipoService.onCreate calls Link.register once" || fail "the register call site"
site com/daudio/app/dipo/telechips/CarPlayService.smali "onScreenStarted()V" "Lcom/jmk/hud/Link;->seen(Lcom/daudio/app/dipo/telechips/CarPlayService;)V" && ok "the CarPlay service start callback calls Link.seen once" || fail "the started call site"
site com/daudio/app/dipo/telechips/CarPlayService.smali "onModeChanged(IIIIII)V" "Lcom/jmk/hud/Link;->owner(I)I" && ok "CarPlayService.onModeChanged calls Link.owner once" || fail "the owner call site"
grep -q "^.method public static register(Landroid/content/Context;)V" "$T/com/jmk/hud/Link.smali" && grep -q "const-string v.*, \"com.jmk.hud.SL\"" "$T/com/jmk/hud/Link.smali" && grep -q "android.permission.WRITE_SECURE_SETTINGS" "$T/com/jmk/hud/Link.smali" && ok "the action com.jmk.hud.SL and the sender permission are in the class" || fail "action / permission strings"
dev=$(adb devices 2>/dev/null | awk '/^emulator-[0-9]+\tdevice$/ {print $1}' | while read -r d; do [ "$(adb -s "$d" shell getprop ro.build.version.sdk 2>/dev/null </dev/null | tr -d '\r')" = 19 ] && { echo "$d"; break; }; done)
if [ -z "$dev" ] || [ ! -f "$platform" ] || [ ! -x "$d8" ]; then echo "skip: the running part of the connector test not run, missing one of: an Android 19 emulator (${dev:-none in adb devices}), $platform, $d8"; echo "$PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]; exit; fi
# the test: LinkTest + the double of the stock service, compiled against the dex's own Link (the real one is the dex's: not packed here)
javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -d "$W/c0" $(find "$here/stub" -name '*.java') "$here/../../src/tbt/com/jmk/hud/Link.java" "$here/com/jmk/hud/LinkTest.java" || { echo "FAIL the test does not compile"; exit 1; }
mkdir -p "$W/c1/com/jmk/hud" "$W/c1/com/daudio/app/dipo/telechips"
cp "$W"/c0/com/jmk/hud/LinkTest*.class "$W/c1/com/jmk/hud/"; cp "$W"/c0/com/daudio/app/dipo/telechips/*.class "$W/c1/com/daudio/app/dipo/telechips/"
(cd "$W/c1" && jar cf "$W/test.jar" .); mkdir -p "$W/d"; "$d8" --min-api 19 --lib "$platform" --classpath "$W/c0" --output "$W/d" "$W/test.jar" >/dev/null 2>&1 || { echo "FAIL d8"; exit 1; }
cp "$W/d/classes.dex" "$W/classes.dex"; (cd "$W" && zip -q testd.jar classes.dex); mkdir -p "$W/only/com/jmk/hud"; cp "$T"/com/jmk/hud/Link*.smali "$W/only/com/jmk/hud/"   # the built classes only (the whole stock dex is too large for a quick Dalvik load): their smali as the dex holds it
java -jar "$jars/smali-2.5.2.jar" a -a 19 "$W/only" -o "$W/classes.dex" >/dev/null 2>&1 || { echo "FAIL smali of the connector classes"; exit 1; }; (cd "$W" && zip -q hook.jar classes.dex)
R=/data/local/tmp/jmksl; adb -s "$dev" shell "mkdir -p $R" >/dev/null 2>&1
adb -s "$dev" push "$W/testd.jar" $R/testd.jar >/dev/null 2>&1; adb -s "$dev" push "$W/hook.jar" $R/hook.jar >/dev/null 2>&1
out=$(adb -s "$dev" shell "CLASSPATH=$R/testd.jar:$R/hook.jar app_process /system/bin com.jmk.hud.LinkTest dev 2>&1" </dev/null | tr -d '\r')
last=$(echo "$out" | grep -v "text relocations" | tail -1)
case "$last" in "link: "*" ok, 0 bad") ok "on the Android 19 emulator, against the built dex: $last" ;; *) fail "on the emulator: $(echo "$out" | tail -4 | tr '\n' '|')" ;; esac
echo "$PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
