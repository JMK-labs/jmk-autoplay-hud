#!/usr/bin/env bash
# lp/package/scripts/legacy-restore.sh on REAL files of two legacy-HUD families (the car's own live apk + odex of our HUD, and the stock files):
#   family fam1 (AX1EV test car, HUD 0.1.x): GPM f93a5597, DiPO c2e4937f, Iap2 e2ff50b2, Navi 916e5829, PhoneProjection 820b3888
#   family fam2 (CN7HEV CARCODE2, HUD 0.1.24): GPM c1819db9, DiPO d1f6eddb, Navi 1d990dca, PhoneProjection 47f6c526 (its Iap2 has no stock copy here: not part of the test)
# Per family: (1) records + stock copies in the legacy backup directory: restore exit 0, every file byte-for-byte the stock file; (2) the same without records: exit 21, NOTHING written
# (the runner refuses the car); (3) records but no stock copy: exit 21, nothing written. These three are what accept.json's "restore: backup" rule for the legacy codes rests on.
# JMK_LR_REAL = the private tree with stock-ax1ev-kr-260902/, hud-port/legacy-live/krb-cn7hev-vebjd2ll/, hud-port/groupB-bridge/stock-b/; JMK_LR_ZIP = an unpacked release zip (its scripts/ and tools/);
# JMK_LHOST = the host lpatch; JMK_LR_CS = the compiled jmkhud.CodeSum classes; JMK_JAVA. Without them: "skip", exit 0 (tools/jmk-autoplay-hud/hud-lp-tests.sh sets them).
R=${JMK_LR_REAL:-}; Z=${JMK_LR_ZIP:-}; LH=${JMK_LHOST:-}; CS=${JMK_LR_CS:-}; JAVA=${JMK_JAVA:-java}
if [ ! -d "$R/stock-ax1ev-kr-260902" ] || [ ! -f "$Z/scripts/legacy-restore.sh" ] || [ ! -x "$LH" ] || [ ! -f "$CS/jmkhud/CodeSum.class" ]; then echo "skip: set JMK_LR_REAL, JMK_LR_ZIP, JMK_LHOST, JMK_LR_CS (tools/jmk-autoplay-hud/hud-lp-tests.sh does)"; exit 0; fi
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-lr-real.XXXXXX"); trap 'chmod -R u+w "$WORK" 2>/dev/null; rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
q() { md5 -q "$1" 2>/dev/null; }
cat > "$WORK/shims" <<SH
md5() { command md5 -r "\$1" 2>/dev/null; }
getprop() { case "\$1" in ro.build.fingerprint) echo FPX ;; sys.boot_completed) echo 1 ;; *) echo ;; esac; }
pm() { return 0; }
app_process() { shift 2; "$JAVA" -XX:-UsePerfData -cp "$CS" jmkhud.CodeSum "\$@"; }
SH
LIVE_PARTS=; STOCK_DIR=; LIVE_DIR=
# car <name> <live dir> <stock dir> <apps...> <records yes|no> <stock copies yes|no>
mkcar() {
    local name=$1 live=$2 stock=$3 rec=$4 copies=$5 a e; shift 5
    T=$WORK/car.$name; rm -rf "$T"; local B=$T/data/nemesis/backups/jmk-autoplay-hud ST=$T/data/nemesis/jmk-autoplay-hud
    mkdir -p "$T/system/app" "$T/system/lib" "$T/system/xbin" "$T/proc" "$ST" "$B"
    echo "/dev/block/x /system ext4 rw,relatime 0 0" > "$T/proc/mounts"; printf '#!/bin/sh\nexit 0\n' > "$T/system/xbin/nemesis"; chmod +x "$T/system/xbin/nemesis"
    : > "$ST/stock"; : > "$ST/applied"
    for a in "$@"; do for e in apk odex; do
        cp "$live/$a.$e" "$T/system/app/$a.$e"
        [ "$copies" = yes ] && cp "$stock/$a.$e" "$B/$a.$e"
        echo "$a.$e $(q "$stock/$a.$e")" >> "$ST/stock"; echo "$a.$e $(q "$live/$a.$e")" >> "$ST/applied"
    done; done
    if [ "$rec" = yes ]; then echo FPX > "$ST/fingerprint"; cp "$ST/applied" "$T/data/nemesis/jmk-autoplay-hud.made"; else rm -f "$ST/stock" "$ST/applied"; fi
}
tree_md5() { local f; for f in "$T"/system/app/*; do q "$f"; done | md5 -q; }
restore() { OUT=$(cd "$Z" && JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims JMK_LR_TOOLS=$Z/tools JMK_LPATCH=$LH sh scripts/legacy-restore.sh "$@" 2>&1); RC=$?; }
same_as_stock() { local a e; for a in "$@"; do for e in apk odex; do [ "$(q "$T/system/app/$a.$e")" = "$(q "$STOCK_DIR/$a.$e")" ] || return 1; done; done; }
family() {   # family <name> <live dir> <stock dir> <apps...>
    local name=$1 live=$2 stock=$3 before; shift 3; LIVE_DIR=$live; STOCK_DIR=$stock
    mkcar "$name" "$live" "$stock" yes yes "$@"; before=$(tree_md5); restore
    check "$name: records + stock copies: restore exit 0" test "$RC" = 0
    check "$name: every apk and odex is the stock file, byte for byte" same_as_stock "$@"
    mkcar "$name-norec" "$live" "$stock" no yes "$@"; before=$(tree_md5); restore
    check "$name: no records: the restore refuses (exit 21) ..." test "$RC" = 21
    check "$name: ... and writes nothing" test "$(tree_md5)" = "$before"
    mkcar "$name-nocopy" "$live" "$stock" yes no "$@"; before=$(tree_md5); restore
    check "$name: records but no stock copy: the restore refuses (exit 21) ..." test "$RC" = 21
    check "$name: ... and writes nothing" test "$(tree_md5)" = "$before"
}
# the server's stock copies (MAP 3.7.2, owner 2026-12-07 "가"): NO records, NO legacy backup; the copies in the archive as <file>.<md5> with index lines
# "<file> <md5> <ro.build.fingerprint>" (one space each), as MAP writes them. The restore's own judgement (code pair, no classes.dex) must accept them as it accepts a backup.
archive_case() {   # archive_case <name> <live dir> <stock dir> <apps...>
    local name=$1 live=$2 stock=$3 before a e m AR; shift 3; LIVE_DIR=$live; STOCK_DIR=$stock
    mkcar "$name-srv" "$live" "$stock" no no "$@"; AR=$T/data/nemesis/backups/jmk-autoplay-hud.stock; mkdir -p "$AR"
    for a in "$@"; do for e in apk odex; do m=$(q "$stock/$a.$e"); cp "$stock/$a.$e" "$AR/$a.$e.$m"; echo "$a.$e $m FPX" >> "$AR/index"; done; done
    restore
    check "$name: server copies in the archive, no records: restore exit 0" test "$RC" = 0
    check "$name: every apk and odex is the stock file, byte for byte" same_as_stock "$@"
    [ "$RC" = 0 ] || echo "$OUT" | tail -4
    mkcar "$name-srvfp" "$live" "$stock" no no "$@"; AR=$T/data/nemesis/backups/jmk-autoplay-hud.stock; mkdir -p "$AR"
    for a in "$@"; do for e in apk odex; do m=$(q "$stock/$a.$e"); cp "$stock/$a.$e" "$AR/$a.$e.$m"; echo "$a.$e $m OTHERFP" >> "$AR/index"; done; done
    before=$(tree_md5); restore
    check "$name: index lines for another fingerprint: the restore refuses (exit 21) ..." test "$RC" = 21
    check "$name: ... and writes nothing" test "$(tree_md5)" = "$before"
    mkcar "$name-srvbad" "$live" "$stock" no no "$@"; AR=$T/data/nemesis/backups/jmk-autoplay-hud.stock; mkdir -p "$AR"
    for a in "$@"; do for e in apk odex; do m=$(q "$stock/$a.$e"); cp "$stock/$a.$e" "$AR/$a.$e.$m"; echo "$a.$e $m FPX" >> "$AR/index"; done; done
    a=$1; m=$(q "$stock/$a.odex"); printf 'x' >> "$AR/$a.odex.$m"
    before=$(tree_md5); restore
    check "$name: one damaged server copy (content no longer its md5): the restore refuses (exit 21) ..." test "$RC" = 21
    check "$name: ... and writes nothing" test "$(tree_md5)" = "$before"
}
# the TS5N shape (owner 2026-12-09 via the planner): our legacy output of ANOTHER profile is left on this car (live GPM = the krp output f93a5597), no records, no backup;
# the server's copy is this firmware's stock GPM (here the EV6 one, code 9759e803): no table pair joins the two, the copy is taken because the live code is ours and the copy's is not
ts5n_case() {
    local E=$R/hud-port/ev6kr/stock L=$R/stock-ax1ev-kr-260902/system/app AR m e before
    mkcar ts5n "$L" "$E" no no HKMC_GPM; AR=$T/data/nemesis/backups/jmk-autoplay-hud.stock; mkdir -p "$AR"
    for e in apk odex; do m=$(q "$E/HKMC_GPM.$e"); cp "$E/HKMC_GPM.$e" "$AR/HKMC_GPM.$e.$m"; echo "HKMC_GPM.$e $m FPX" >> "$AR/index"; done
    LIVE_DIR=$L; STOCK_DIR=$E; restore
    check "TS5N shape: another profile's output + this firmware's server copy, no pair: restore exit 0" test "$RC" = 0
    check "  GPM apk and odex are the copy's stock files, byte for byte" same_as_stock HKMC_GPM
    [ "$RC" = 0 ] || echo "$OUT" | tail -4
    mkcar ts5nb "$L" "$E" no yes HKMC_GPM; before=$(tree_md5); restore
    check "  the same copy in the legacy BACKUP (not the server's indexed archive): refused (exit 21) ..." test "$RC" = 21
    check "  ... and nothing written" test "$(tree_md5)" = "$before"
    mkcar ts5no "$L" "$E" no no HKMC_GPM; AR=$T/data/nemesis/backups/jmk-autoplay-hud.stock; mkdir -p "$AR"
    m=$(q "$R/hud-port/legacy-live/krb-cn7hev-vebjd2ll/HKMC_GPM.odex"); cp "$R/hud-port/legacy-live/krb-cn7hev-vebjd2ll/HKMC_GPM.odex" "$AR/HKMC_GPM.odex.$m"; echo "HKMC_GPM.odex $m FPX" >> "$AR/index"
    m=$(q "$E/HKMC_GPM.apk"); cp "$E/HKMC_GPM.apk" "$AR/HKMC_GPM.apk.$m"; echo "HKMC_GPM.apk $m FPX" >> "$AR/index"
    before=$(tree_md5); restore
    check "  an archive 'copy' that is itself one of our outputs (the krb output c1819db9): refused (exit 21) ..." test "$RC" = 21
    [ "$RC" = 21 ] || { echo "rc=$RC"; echo "$OUT" | grep -E "HKMC_GPM|legacy-restore:" | head -8; }
    check "  ... and nothing written" test "$(tree_md5)" = "$before"
}
ts5n_case
A=$R/stock-ax1ev-kr-260902
archive_case fam1 "$A/system/app" "$A/hud-backups" HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection
archive_case fam2 "$R/hud-port/legacy-live/krb-cn7hev-vebjd2ll" "$R/hud-port/groupB-bridge/stock-b" HKMC_GPM HKMC_DiPO HKMC_Navi_ExSL PhoneProjection
family fam1 "$A/system/app" "$A/hud-backups" HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection
family fam2 "$R/hud-port/legacy-live/krb-cn7hev-vebjd2ll" "$R/hud-port/groupB-bridge/stock-b" HKMC_GPM HKMC_DiPO HKMC_Navi_ExSL PhoneProjection
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
