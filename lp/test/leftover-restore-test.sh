#!/usr/bin/env bash
# HUD add-on 0.5.1: scripts/preinstall.sh puts the legacy HUD's output back first when it is left in /system without the legacy package (lp-common.sh leftover_restore).
# A fake car root (JMK_HUD_TEST_ROOT) in the shape the 0.2.x update leaves: the package is gone, the records / made list / stock copies stay, GPM apk + odex are still ours ("O:..."), the stock copies are "S:...".
# The unknown-code question (tools/hud-step unknown) is a stub that says 11 while the live GPM odex is ours, as the real one does for a code no profile knows.
here="$(cd "$(dirname "$0")" && pwd)"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-leftover.XXXXXX"); trap 'chmod -R u+w "$WORK" 2>/dev/null; rm -rf "$WORK"' EXIT
PK=$WORK/pkg; cp -R "$here/../package" "$PK"; printf 'id=jmk-autoplay-hud\npackage-version=0.5.1\n' > "$PK/NEMESIS.data"
PASS=0; FAILN=0
ok()   { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
q() { md5 -q "$1" 2>/dev/null; }
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }
cat > "$WORK/shims" <<'SH'
md5() { command md5 -r "$1" 2>/dev/null; }
getprop() { local l; while IFS= read -r l; do case "$l" in "$1="*) echo "${l#*=}"; return 0 ;; esac; done < "$PROPFILE"; echo; }
pm() { echo "pm $*" >> "$JMK_HUD_TEST_ROOT/pm.log"; return 0; }
df() { echo "Filesystem               Size   Used   Free   Blksize"; echo "/system                  800.0M  500.0M  300.0M   4096"; return 0; }
app_process() { return 1; }
SH
printf '#!/bin/sh\n[ "$1" = check ] && echo "status=NATIVE"; exit 0\n' > "$WORK/lpatch"; chmod +x "$WORK/lpatch"; export JMK_LPATCH=$WORK/lpatch
# the unknown-code stub: 11 while the live GPM odex is ours (what the real hud-step says for a code of no profile), else 0
cp "$PK/tools/hud-step" "$WORK/hud-step.real"
cat > "$PK/tools/hud-step" <<'S'
#!/bin/sh
[ "$1" = unknown ] || exit 1
case "$(cat "$JMK_HUD_TEST_ROOT/system/app/HKMC_GPM.odex" 2>/dev/null)" in O:*) echo "app=HKMC_GPM code=b6347623"; exit 11 ;; esac
echo "unknown=none"; exit 0
S
mk() { printf '%s\n' "$2" > "$1"; }
# car <name> <livepatch status text>: the legacy package is gone, its output stays
car() {
    T=$WORK/car.$1; rm -rf "$T"
    mkdir -p "$T/system/app" "$T/system/lib" "$T/system/xbin" "$T/proc" "$T/data/nemesis/jmk-autoplay-hud" "$T/data/nemesis/backups/jmk-autoplay-hud" "$T/data/nemesis/apps/jmk-autoplay" "$T/data/local/tmp/jmk-map-menu/outbox"
    echo "/dev/block/x /system ext4 rw,relatime 0 0" > "$T/proc/mounts"
    printf 'ro.build.fingerprint=FP1\nsys.boot_completed=1\n' > "$WORK/props.$1"; export PROPFILE=$WORK/props.$1
    export LPS=${2-"wrapper=1 safe=0"}
    cat > "$T/system/xbin/nemesis" <<N
#!/bin/sh
case "\$1" in version) echo "NEMESIS 1.17.2" ;; livepatch) printf '%s\n' "\$LPS" ;; *) sed -i.bak "s/ ro,/ rw,/" "$T/proc/mounts" ;; esac
N
    chmod +x "$T/system/xbin/nemesis"
    echo lib > "$T/system/lib/libCarPlayUtils.so"
    : > "$T/pm.log"
    local B=$T/data/nemesis/backups/jmk-autoplay-hud S=$T/data/nemesis/jmk-autoplay-hud
    mk "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"; mk "$T/system/app/HKMC_GPM.odex" "O:gpm.odex"
    mk "$B/HKMC_GPM.apk" "S:gpm.apk"; mk "$B/HKMC_GPM.odex" "S:gpm.odex"
    printf 'HKMC_GPM.apk %s\nHKMC_GPM.odex %s\n' "$(q "$B/HKMC_GPM.apk")" "$(q "$B/HKMC_GPM.odex")" > "$S/stock"
    printf 'HKMC_GPM.apk %s\nHKMC_GPM.odex %s\n' "$(q "$T/system/app/HKMC_GPM.apk")" "$(q "$T/system/app/HKMC_GPM.odex")" > "$S/applied"
    echo FP1 > "$S/fingerprint"
    cp "$S/applied" "$T/data/nemesis/jmk-autoplay-hud.made"
}
pre() { OUT=$(cd "$PK" && PKG="$PK" JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims sh ./scripts/preinstall.sh 2>&1); RC=$?; }
is_stock() { [ "$(cat "$T/system/app/HKMC_GPM.apk")" = "S:gpm.apk" ] && [ "$(cat "$T/system/app/HKMC_GPM.odex")" = "S:gpm.odex" ]; }
is_ours() { [ "$(cat "$T/system/app/HKMC_GPM.apk")" = "O:gpm.apk" ] && [ "$(cat "$T/system/app/HKMC_GPM.odex")" = "O:gpm.odex" ]; }
rep() { [ -f "$T/data/local/tmp/jmk-map-menu/outbox/jmk-autoplay-hud-install-$1.json" ]; }

car ap; OUT=$(cd "$PK" && PKG="$PK" JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims JMK_PARK_RC=1 sh ./scripts/preinstall.sh 2>&1); RC=$?
check "0.6.4 not P (the MAP menu says so): a first install stops (1)" test $RC = 1
check "  the files are still ours" is_ours
check "  the last line is the P sentence" has "P단에서 다시 설치해 주세요"
check "  not reported as an unknown code" bash -c "! ls '$T/data/local/tmp/jmk-map-menu/outbox' 2>/dev/null | grep -q hud-unknown-code"
car a; pre
check "package gone + records + stock copies + our output: the install goes on (0)" test $RC = 0
check "  the files are the stock files again" is_stock
check "  the log says what was done" has "leftover restore:"
check "  one report: install: leftover-restored" rep leftover-restored
check "  the unknown-code gate then passes (nothing refused)" has "gate gate_hud_unknown: ok"

car b; mk "$T/data/local/tmp/jmk-autoplay-hud.dummy" x; printf '0.2.6 %s\n' "$(date +%s)" > "$T/data/nemesis/jmk-autoplay-hud.update"; pre
check "an update (the old version left a fresh update mark): the restore runs too" test $RC = 0
check "  stock again" is_stock

car c; rm -f "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.odex" "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.apk"; pre
check "records but no stock copy: the restore refuses (21), nothing is written, the first install is refused by the gate (1)" test $RC = 1
check "  the files are still ours, byte for byte" is_ours
check "  the refusal is reported (leftover-refused) and the gate's own report (hud-unknown-code)" bash -c "[ -f '$T/data/local/tmp/jmk-map-menu/outbox/jmk-autoplay-hud-install-leftover-refused.json' ] && [ -f '$T/data/local/tmp/jmk-map-menu/outbox/jmk-autoplay-hud-install-hud-unknown-code.json' ]"

car d; rm -f "$T/data/nemesis/jmk-autoplay-hud/stock" "$T/data/nemesis/jmk-autoplay-hud/applied" "$T/data/nemesis/jmk-autoplay-hud.made"; rm -rf "$T/data/nemesis/backups/jmk-autoplay-hud"; pre
check "no record of the legacy HUD at all: the restore is not tried; the gate refuses (1)" test $RC = 1
check "  files untouched" is_ours
check "  no leftover report" bash -c "! ls '$T/data/local/tmp/jmk-map-menu/outbox' | grep -q leftover"

car e "wrapper=1 safe=0
/system/app/HKMC_GPM.odex mounted"; pre
check "LivePatch holds one of our files (mounted): the legacy restore is NOT run, whatever the records say" has "LivePatch holds files of ours"
check "  files untouched (the gate refuses by its own judgement: 1)" bash -c "[ '$RC' = 1 ]"
check "  and they are not touched" is_ours

car f ""; pre
check "livepatch status not readable: the restore is not run (the safe side)" has "LivePatch holds files of ours"
check "  files untouched" is_ours

car g "wrapper=1 safe=0
/system/app/HKMC_GPM.odex unmounted"; pre
check "an UNmounted line does not stop it (the files are not LivePatch's)" test $RC = 0
check "  stock again" is_stock

car h; mk "$T/system/app/HKMC_GPM.apk" "S:gpm.apk"; mk "$T/system/app/HKMC_GPM.odex" "S:gpm.odex"; pre
check "records exist but the files are stock already: nothing to do, the install goes on (0)" test $RC = 0
check "  the log says nothing is left" has "no legacy output of ours is left"
check "  no leftover report" bash -c "! ls '$T/data/local/tmp/jmk-map-menu/outbox' | grep -q leftover"

car i; sed -i.bak 's/ rw,/ ro,/' "$T/proc/mounts"; printf '#!/bin/sh\ncase "$1" in version) echo "NEMESIS 1.17.2" ;; livepatch) echo "wrapper=1 safe=0" ;; *) exit 1 ;; esac\n' > "$T/system/xbin/nemesis"; pre
check "/system read-only and NEMESIS cannot remount: the restore fails (70), nothing written; the gate refuses a first install (1)" test $RC = 1
check "  files untouched" is_ours
check "  reported as leftover-failed" rep leftover-failed

# the shipped scripts keep to the car's tool shell (no printf, sed, awk, ...): the generic check of lp-gates-test covers the package; here the new function only
bad=$(awk '{ sub(/#.*$/, ""); if ($0 ~ /(^|[ |;(`$])(printf|sed|awk|head|tail|cut|tr|find|basename|busybox)( |$)/) print NR ":" $0 }' "$here/../package/scripts/lp-common.sh" | head -3)
check "lp-common.sh leftover_restore uses no command the head unit's tool shell lacks" test -z "$bad"; [ -z "$bad" ] || echo "$bad"
cp "$WORK/hud-step.real" "$PK/tools/hud-step"
echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
