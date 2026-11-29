#!/usr/bin/env bash
# lp/package/tools/hud-step on the REAL stock files of the krm firmware family (Kia Sorento MQ4 Korea V037, uploaded by a car; the DL3.KOR.V037 and DN822.KOR.V037 cars report the same GPM / DiPO / Navi / Iap2 files): the
# profile krm is turn-by-turn only (2_tbt), it has no PhoneProjection line, so the PhoneProjection step is a pass-through (exit 10, "profile krm has no line for PhoneProjection"), whatever that firmware's PhoneProjection
# code is (the DL3.V037 car's 8d1a93d8, the DN822.V037 / IGPE V037 car's db3b717a). A stub dexopt (the apk is copied): the code inside is checked against the manifest's result md5.
# JMK_HS_KRM = a flat folder with HKMC_GPM HKMC_DiPO HKMC_Navi_ExSL Iap2ServerApp PhoneProjection .odex, HKMC_GPM.apk Iap2ServerApp.apk, libautoreceiver_infobank.so, libCarPlayCore.so; JMK_LHOST = the host lpatch.
here="$(cd "$(dirname "$0")" && pwd)"
PAT=$here/../../package/patches RCP=$here/../../package/recipes
KRM=${JMK_HS_KRM:-}; LHOST=${JMK_LHOST:-}
if [ ! -d "$KRM" ] || [ ! -x "$LHOST" ]; then echo "skip: set JMK_HS_KRM and JMK_LHOST (tools/jmk-autoplay-hud/hud-lp-tests.sh does)"; exit 0; fi
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hs-krm.XXXXXX"); trap 'chmod -R u+w "$WORK" 2>/dev/null; rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
q() { md5 -q "$1" 2>/dev/null; }
T=$WORK/pkg/tools; mkdir -p "$T/recipes"
cp "$here/../package/tools/hud-step" "$T/"; cp "$here/../package/tools/legacy-known" "$T/"; cp "$LHOST" "$T/lpatch"; cp "$here/../../package/tools/codesum.jar" "$T/"
cp -R "$PAT" "$T/patches"; for f in "$RCP"/*; do case "$f" in */carplay-utils-converter.recipe) ;; *) cp "$f" "$T/recipes/" ;; esac; done
CAR=$WORK/car; mkdir -p "$CAR/system/app" "$CAR/system/lib" "$CAR/system/xbin" "$CAR/system/bin" "$CAR/system/framework" "$CAR/stock/system/app" "$CAR/stock/system/lib"
S=$CAR/stock/system
for a in HKMC_DiPO HKMC_Navi_ExSL Iap2ServerApp HKMC_GPM PhoneProjection; do cp "$KRM/$a.odex" "$S/app/"; done
for a in HKMC_GPM Iap2ServerApp; do cp "$KRM/$a.apk" "$S/app/"; done
for a in HKMC_DiPO HKMC_Navi_ExSL PhoneProjection; do cp "$KRM/HKMC_GPM.apk" "$S/app/$a.apk"; done
cp "$KRM/libautoreceiver_infobank.so" "$S/lib/"; [ ! -f "$KRM/libCarPlayCore.so" ] || cp "$KRM/libCarPlayCore.so" "$S/lib/"
cat > "$CAR/system/xbin/nemesis" <<'N'
#!/bin/sh
[ "$1 $2" = "livepatch stock" ] || exit 1
[ -f "$CAR$3" ] || [ -f "$CAR/stock$3" ] || exit 2
cp "$CAR/stock$3" "$4" 2>/dev/null || exit 2
N
chmod +x "$CAR/system/xbin/nemesis"
printf '#!/bin/sh\n[ "$1" = --preopt ] && cp "$2" "$3"\n' > "$CAR/system/bin/dexopt"; chmod +x "$CAR/system/bin/dexopt"
CSCLASSES=$WORK/cs-classes; mkdir -p "$CSCLASSES"; javac -d "$CSCLASSES" "$here/../../src/jmkhud/CodeSum.java" || { echo "javac failed"; exit 1; }
export CSCLASSES CAR
cat > "$WORK/shims" <<'SH'
md5() { command md5 -r "$1" 2>/dev/null; }
getprop() { [ "$1" = ro.build.product ] && echo "${PRODUCT:-DL3.KOR.0000.V037.001.260319}"; }
app_process() { [ "$1 $2" = "/system/bin jmkhud.CodeSum" ] || return 1; shift 2; command java -cp "$CSCLASSES" jmkhud.CodeSum "$@"; }
SH
step() { OUT=$(cd "$T" && JMK_HUD_TEST_ROOT=$CAR JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$T/lpatch CAR=$CAR sh "$T/hud-step" "$@" 2>&1); RC=$?; }
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }
want() { local p k n c x w; while read -r p k n c x w; do [ "$p" = "$2" ] && [ "$k" = "$3" ] && [ "$n" = "$4" ] && { echo "$w"; return; }; done < "$PAT/bycode/$1/manifest"; }
dexin() { rm -rf "$WORK/z"; mkdir -p "$WORK/z"; (cd "$WORK/z" && unzip -qo "$1" classes.dex 2>/dev/null); q "$WORK/z/classes.dex"; }

step profile
check "profile: krm, turn-by-turn only (2_tbt), no bridge" test $RC = 0 && has "profile=krm parts=2_tbt "
check "  its apps are the four of the krm lines, never PhoneProjection" has "apps=HKMC_GPM,HKMC_DiPO,Iap2ServerApp,HKMC_Navi_ExSL"
for a in HKMC_GPM HKMC_DiPO HKMC_Navi_ExSL Iap2ServerApp; do
    step odex "$a" "$S/app/$a.odex" "$WORK/$a.odex"
    check "$a: built (exit 0)" test $RC = 0
    check "  code inside = the profile's result" test "$(dexin "$WORK/$a.odex")" = "$(want krm 2_tbt app $a)"
done
step odex PhoneProjection "$S/app/PhoneProjection.odex" "$WORK/pp.odex"
check "PhoneProjection (this firmware's own): pass-through (10), nothing built" test $RC = 10 -a ! -s "$WORK/pp.odex"
check "  the log says krm has no line for it" has "has no line for PhoneProjection"
step lib libautoreceiver_infobank.so "$S/lib/libautoreceiver_infobank.so" "$WORK/ib.so"
check "infobank (48ee793a, kr's line): built (0)" test $RC = 0
step unknown
check "unknown: every code of this firmware is known (exit 0)" test $RC = 0
# the PhoneProjection of the DN822.KOR.V037 / IGPE V037 cars (db3b717a) is another file of the same family: with the same four apps the answer is the same (a faked code line, nothing else changes)
cat > "$WORK/shims-pp" <<'SH'
md5() { command md5 -r "$1" 2>/dev/null; }
getprop() { [ "$1" = ro.build.product ] && echo "DN822.KOR.0000.V037.001.260319"; }
app_process() {
    [ "$1 $2" = "/system/bin jmkhud.CodeSum" ] || return 1; shift 2
    out=$(command java -cp "$CSCLASSES" jmkhud.CodeSum "$@")
    echo "$out" | sed 's/PhoneProjection.code=[0-9a-f]*/PhoneProjection.code=db3b717a98318abff7c7a0119644351d/'
}
SH
OUT=$(cd "$T" && JMK_HUD_TEST_ROOT=$CAR JMK_LR_SHIMS=$WORK/shims-pp JMK_LPATCH=$T/lpatch CAR=$CAR sh "$T/hud-step" odex PhoneProjection "$S/app/PhoneProjection.odex" "$WORK/pp2.odex" 2>&1); RC=$?
check "PhoneProjection code db3b717a (the DN822 / IGPE V037 cars) beside the same four apps: pass-through (10)" test $RC = 10
check "  profile krm is still the one chosen" has "choose profile=krm parts=2_tbt"
# a PhoneProjection whose code nobody knows is still refused by the preinstall question (another port's output looks the same): exit 11 naming it
cat > "$WORK/shims-unk" <<'SH'
md5() { command md5 -r "$1" 2>/dev/null; }
getprop() { [ "$1" = ro.build.product ] && echo "DL3.KOR.0000.V037.001.260319"; }
app_process() {
    [ "$1 $2" = "/system/bin jmkhud.CodeSum" ] || return 1; shift 2
    out=$(command java -cp "$CSCLASSES" jmkhud.CodeSum "$@")
    echo "$out" | sed 's/PhoneProjection.code=[0-9a-f]*/PhoneProjection.code=0123456789abcdef0123456789abcdef/'
}
SH
OUT=$(cd "$T" && JMK_HUD_TEST_ROOT=$CAR JMK_LR_SHIMS=$WORK/shims-unk JMK_LPATCH=$T/lpatch CAR=$CAR sh "$T/hud-step" unknown 2>&1); RC=$?
check "unknown: a PhoneProjection code that is in no list: exit 11" test $RC = 11
check "  names PhoneProjection and the first 8 hex digits" has "app=PhoneProjection code=01234567"
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
