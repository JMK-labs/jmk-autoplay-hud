#!/usr/bin/env bash
# lp/package/scripts/legacy-restore.sh + legacy-verify.sh in a fake car root (JMK_HUD_TEST_ROOT): every record shape the legacy HUD left.
here="$(cd "$(dirname "$0")" && pwd)"
SC="$here/../package/scripts"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-lr-test.XXXXXX")
trap 'chmod -R u+w "$WORK" 2>/dev/null; rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok()   { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
q() { md5 -q "$1" 2>/dev/null; }

cat > "$WORK/shims" <<'SH'
md5() { command md5 -r "$1" 2>/dev/null; }
getprop() { local l; while IFS= read -r l; do case "$l" in "$1="*) echo "${l#*=}"; return 0 ;; esac; done < "$PROPFILE"; echo; }
pm() {
    echo "pm $*" >> "$JMK_HUD_TEST_ROOT/pm.log"
    local st=$JMK_HUD_TEST_ROOT/pm.disabled lst=$JMK_HUD_TEST_ROOT/data/nemesis/jmk-autoplay-hud/stopped
    case "$1 $2" in "list packages")
        case " $PM_PKGS " in *" $4 "*) case " $PM_OWNER_OFF " in *" $4 "*) ;; *) grep -qx "$4" "$st" 2>/dev/null || echo "package:$4" ;; esac ;; esac
        return 0 ;;
    esac
    case "$1" in
        disable)
            [ -n "$PM_FAIL" ] && return 1
            { [ -f "$lst" ] && grep -qx "$2" "$lst"; } && echo "listed-before $2" >> "$JMK_HUD_TEST_ROOT/pm.log"
            echo "$2" >> "$st"
            [ "$2" = "$PM_KILL_AT" ] && kill -9 $$
            [ "$2" = "$PM_TERM_AT" ] && kill -TERM $$
            [ "$2" = "$PM_PIPE_AT" ] && kill -PIPE $$
            return 0 ;;
        enable) grep -vx "$2" "$st" > "$st.n" 2>/dev/null; mv "$st.n" "$st" 2>/dev/null; return 0 ;;
    esac
    return 0
}
df() {   # the 4.4 toolbox table with a decimal Free column; DF_OLD=1: the older "<n> available" form; nothing set: nothing printed
    [ -n "$DF_AVAIL" ] || return 0
    if [ -n "$DF_OLD" ]; then echo "/system: 800M total, 700M used, $DF_AVAIL available, 4096 block size"
    else echo "Filesystem               Size   Used   Free   Blksize"; echo "/system                  800.0M  500.0M  $DF_AVAIL   4096"; fi
    return 0
}
app_process() { return 1; }
SH

# a fake car: stock = "S:<name>", ours = "O:<name>"; returns the root in $T
new_car() {
    T=$WORK/car.$1; rm -rf "$T"; mkdir -p "$T/system/app" "$T/system/lib" "$T/system/xbin" "$T/proc" "$T/data/nemesis/jmk-autoplay-hud" "$T/data/nemesis/backups/jmk-autoplay-hud"
    echo "/dev/block/x /system ext4 rw,relatime 0 0" > "$T/proc/mounts"
    printf 'ro.build.fingerprint=FP1\nsys.boot_completed=1\n' > "$WORK/props.$1"; export PROPFILE=$WORK/props.$1
    : > "$T/pm.log"; PM_PKGS="com.google.android.projection.sink com.daudio.app.dipo com.tcc.iap2server com.mnsoft.navi com.daudio.app.phoneprojection"; export PM_PKGS PM_FAIL=
    printf '#!/bin/sh\nsed -i.bak "s/ ro,/ rw,/" "%s/proc/mounts"\n' "$T" > "$T/system/xbin/nemesis"; chmod +x "$T/system/xbin/nemesis"
    echo FP1 > /dev/null
}
mk() { printf '%s\n' "$2" > "$1"; }   # mk <path> <content>
# a patched car: GPM apk+odex and the converter lib are ours; DiPO untouched
patched_car() {
    new_car "$1"
    mk "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"; mk "$T/system/app/HKMC_GPM.odex" "O:gpm.odex"
    mk "$T/system/app/HKMC_DiPO.apk" "S:dipo.apk"
    mk "$T/system/lib/libev6aac.so" "O:conv"
    local B=$T/data/nemesis/backups/jmk-autoplay-hud S=$T/data/nemesis/jmk-autoplay-hud
    mk "$B/HKMC_GPM.apk" "S:gpm.apk"; mk "$B/HKMC_GPM.odex" "S:gpm.odex"
    printf 'HKMC_GPM.apk %s\nHKMC_GPM.odex %s\nHKMC_DiPO.apk %s\n' "$(q "$B/HKMC_GPM.apk")" "$(q "$B/HKMC_GPM.odex")" "$(q "$T/system/app/HKMC_DiPO.apk")" > "$S/stock"
    printf 'HKMC_GPM.apk %s\nHKMC_GPM.odex %s\n' "$(q "$T/system/app/HKMC_GPM.apk")" "$(q "$T/system/app/HKMC_GPM.odex")" > "$S/applied"
    printf 'libev6aac.so %s\n' "$(q "$T/system/lib/libev6aac.so")" > "$S/added"
    echo FP1 > "$S/fingerprint"
    cp "$S/applied" "$T/data/nemesis/jmk-autoplay-hud.made"
}
run() {   # run <mode args...>: output in $OUT, status in $RC (the real script, run by sh)
    OUT=$(JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims PATH=$PATH sh "$SC/legacy-restore.sh" "$@" 2>&1); RC=$?
}
runv() { OUT=$(JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims sh "$SC/legacy-verify.sh" 2>&1); RC=$?; }
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }
hasnt() { has "$1" && return 1; return 0; }
same() { [ "$(cat "$1")" = "$2" ]; }

# 1. no record at all: nothing to do (10), verify 0
new_car t1; run; check "no records: exit 10" test $RC = 10; runv; check "no records: verify 0" test $RC = 0

# 0.6.4: the MAP menu says P (jmkmap.Ops park) before anything is written; not P / booting / no answer = exit 22, nothing touched, no app stopped
for prc in 1 2 64; do
    patched_car tp$prc; OUT=$(JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims JMK_PARK_RC=$prc PATH=$PATH sh "$SC/legacy-restore.sh" 2>&1); RC=$?
    check "park exit $prc: restore refused with 22" test $RC = 22
    check "  nothing written" same "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"
    check "  no app stopped" bash -c "! grep -q 'pm disable' '$T/pm.log'"
    check "  the user line says P" has "P단에서 다시 설치해 주세요"
done
patched_car tpa; printf 'ro.build.fingerprint=FP1\nsys.boot_completed=0\n' > "$PROPFILE"; OUT=$(JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims JMK_PARK_RC=1 PATH=$PATH sh "$SC/legacy-restore.sh" 2>&1); RC=$?
check "Android not up: P not asked (no app runs, none stopped), the restore goes on" bash -c "[ $RC != 22 ] && ! echo \"\$OUT\" | grep -q 'park:'"
# 2. a patched car: restore puts it all back
patched_car t2
runv; check "patched: verify says not stock (1)" test $RC = 1
run --check; check "--check exit 1" test $RC = 1
check "--check wrote nothing" same "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"
run
check "restore exit 0" test $RC = 0
check "GPM apk back" same "$T/system/app/HKMC_GPM.apk" "S:gpm.apk"
check "GPM odex back" same "$T/system/app/HKMC_GPM.odex" "S:gpm.odex"
check "DiPO untouched" same "$T/system/app/HKMC_DiPO.apk" "S:dipo.apk"
check "converter removed" test ! -e "$T/system/lib/libev6aac.so"
check "only GPM held, DiPO not" bash -c "grep -q 'pm disable com.google.android.projection.sink' '$T/pm.log' && grep -q 'pm disable com.daudio.app.dipo' '$T/pm.log'"   # DiPO owns libev6aac.so: it changes too
check "navi not held" bash -c "! grep -q 'disable com.mnsoft.navi' '$T/pm.log'"
check "apps started again" bash -c "grep -q 'enable com.google.android.projection.sink' '$T/pm.log'"
check "last line" has "legacy-restore: restored; every file is stock"
runv; check "after: verify 0" test $RC = 0
run; check "second run: nothing to do (10)" test $RC = 10

# 3. backup lost, archive has the copy
patched_car t3
B=$T/data/nemesis/backups/jmk-autoplay-hud; A=$B.stock; mkdir -p "$A"
for f in HKMC_GPM.apk HKMC_GPM.odex; do m=$(q "$B/$f"); cp "$B/$f" "$A/$f.$m"; echo "$f $m FP1" >> "$A/index"; done
rm -f "$B/HKMC_GPM.apk" "$B/HKMC_GPM.odex"
run; check "archive copy used: exit 0" test $RC = 0
check "archive: apk stock" same "$T/system/app/HKMC_GPM.apk" "S:gpm.apk"

# 4. no copy anywhere: failure 1, nothing written
patched_car t4; rm -f "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.apk"
run; check "no stock copy: exit 21" test $RC = 21
check "no stock copy: says so" has "not-stock HKMC_GPM.apk"
check "no stock copy: nothing written" same "$T/system/app/HKMC_GPM.odex" "O:gpm.odex"

# 5. firmware update replaced the odex: foreign, left alone, the rest goes back
patched_car t5; mk "$T/system/app/HKMC_GPM.odex" "NEWFW:odex"; echo FP2 > "$T/data/nemesis/jmk-autoplay-hud/fingerprint"
run; check "foreign odex: exit 0" test $RC = 0
check "foreign odex left alone" same "$T/system/app/HKMC_GPM.odex" "NEWFW:odex"
check "foreign line" has "foreign HKMC_GPM.odex"

# 6. /system read-only and remount refused: 70
patched_car t6; echo "/dev/block/x /system ext4 ro,relatime 0 0" > "$T/proc/mounts"; printf '#!/bin/sh\nexit 1\n' > "$T/system/xbin/nemesis"
run; check "read-only /system: exit 70" test $RC = 70
check "read-only: nothing written" same "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"

# 7. ro /system that NEMESIS can remount
patched_car t7; echo "/dev/block/x /system ext4 ro,relatime 0 0" > "$T/proc/mounts"
run; check "remount then restore: exit 0" test $RC = 0

# 8. a record of a file that is stock already: 10
patched_car t8; cp "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.apk" "$T/system/app/HKMC_GPM.apk"; cp "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.odex" "$T/system/app/HKMC_GPM.odex"; rm -f "$T/system/lib/libev6aac.so"
run; check "already stock: exit 10" test $RC = 10

# 9. a recorded file that is neither stock nor ours on the same firmware: not-stock (cannot be told) -> 1
patched_car t9; mk "$T/system/app/HKMC_DiPO.apk" "OTHERTOOL:dipo"
run; check "unknown patched apk: exit 21" test $RC = 21
check "unknown patched apk: line" has "not-stock HKMC_DiPO.apk"
check "unknown: nothing written" same "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"

# 10. an unrecorded result is ours when its md5 is in the shipped known list (made/applied lines lost)
patched_car t10; : > "$T/data/nemesis/jmk-autoplay-hud/applied"; : > "$T/data/nemesis/jmk-autoplay-hud.made"
printf 'HKMC_GPM.apk %s\nHKMC_GPM.odex %s\n' "$(q "$T/system/app/HKMC_GPM.apk")" "$(q "$T/system/app/HKMC_GPM.odex")" > "$WORK/known10"
mk "$T/data/nemesis/jmk-autoplay-hud.made" ""
run; check "no applied/made line and not known: cannot be told, exit 21, nothing written" test $RC = 21
check "  and nothing written" same "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"
JMK_LR_KNOWN=$WORK/known10; export JMK_LR_KNOWN
patched_car t10b; : > "$T/data/nemesis/jmk-autoplay-hud/applied"; mk "$T/data/nemesis/jmk-autoplay-hud.made" "HKMC_DiPO.apk x"
run; check "known list: result restored (exit 0)" test $RC = 0
check "known list: GPM apk back" same "$T/system/app/HKMC_GPM.apk" "S:gpm.apk"
unset JMK_LR_KNOWN

# 11. a hold failure does not stop the restore
patched_car t11; export PM_FAIL=1
run; check "pm disable fails: still exit 0" test $RC = 0; PM_FAIL=

# 13. an odex of ours that no stock copy can replace (an old legacy build's file: recorded as ours, its stock copy gone, nothing in the backup / archive dirs proves one): exit 1, nothing written,
#     so the runner stops before any uninstall (evaluator state "unknown_legacy")
patched_car t13; rm -f "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.odex"
run; check "odex of ours without a stock copy: exit 21" test $RC = 21
check "  line names the odex" has "not-stock HKMC_GPM.odex"
check "  the odex is untouched" same "$T/system/app/HKMC_GPM.odex" "O:gpm.odex"
check "  the apk is untouched too (nothing is written when one file cannot go back)" same "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"
check "  the converter is still there" test -e "$T/system/lib/libev6aac.so"
check "  no app was stopped" bash -c "! grep -q 'pm disable' '$T/pm.log'"
runv; check "  verify says not stock (1)" test $RC = 1
patched_car t13b; rm -f "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.odex" "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.apk"; mk "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.odex" "S:some-other-odex"
run; check "odex of ours and the only copy is not its stock (md5 differs from the record): exit 21, nothing written" test $RC = 21
check "  odex untouched" same "$T/system/app/HKMC_GPM.odex" "O:gpm.odex"

# 14. the apps held for the swap are LISTED (written before the first pm disable), and every way out starts the listed ones again
LST() { echo "$T/data/nemesis/jmk-autoplay-hud/stopped"; }
dis() { [ -f "$T/pm.disabled" ] && [ -s "$T/pm.disabled" ] && cat "$T/pm.disabled"; }
patched_car t14; run
check "hold list: every pm disable came after its package was listed" bash -c "[ \$(grep -c '^pm disable' '$T/pm.log') = \$(grep -c '^listed-before' '$T/pm.log') ] && grep -q '^listed-before com.google.android.projection.sink' '$T/pm.log'"
check "hold list: gone after a normal run, nothing left stopped" bash -c "[ ! -e '$(LST)' ] && [ -z \"\$(cat '$T/pm.disabled' 2>/dev/null)\" ]"
# a kill (no trap can run) between the hold and the release: the list names the stopped apps; the next run starts them again, then restores
patched_car t14k; export PM_KILL_AT=com.daudio.app.dipo
run; check "kill between hold and release: the run died (not 0)" test $RC != 0 -a $RC != 1 -a $RC != 10
check "  the list names both held apps" bash -c "grep -qx com.google.android.projection.sink '$(LST)' && grep -qx com.daudio.app.dipo '$(LST)'"
check "  both are stopped (the state a power cut leaves)" bash -c "grep -qx com.google.android.projection.sink '$T/pm.disabled' && grep -qx com.daudio.app.dipo '$T/pm.disabled'"
check "  the files were not touched yet" same "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"
PM_KILL_AT=; unset PM_KILL_AT
run; check "  next run: exit 0" test $RC = 0
check "  next run said it started the left-over apps" has "apps left stopped by an earlier run"
check "  nothing is stopped, the list is gone" bash -c "[ ! -e '$(LST)' ] && [ -z \"\$(cat '$T/pm.disabled' 2>/dev/null)\" ]"
check "  the files went back" same "$T/system/app/HKMC_GPM.apk" "S:gpm.apk"
# a TERM (the runner's time limit) between the hold and the release: the exit trap starts them again
patched_car t14t; export PM_TERM_AT=com.daudio.app.dipo
run; check "TERM between hold and release: exit 70" test $RC = 70
check "  nothing is left stopped, the list is gone" bash -c "[ ! -e '$(LST)' ] && [ -z \"\$(cat '$T/pm.disabled' 2>/dev/null)\" ]"
check "  no file was swapped" same "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"
unset PM_TERM_AT
# the runner's time limit kills its own wrapper (signal 9, no HUP/INT/TERM); the script lives on until its next output line meets the closed pipe: SIGPIPE. The trap takes PIPE too (here the signal is sent
# at the moment the second app is stopped: under sh and under mksh, the car's shell; a real broken pipe under mksh was checked by hand: the trap runs, exit 70)
for SHELLX in sh $(command -v mksh); do
    patched_car t14p; export PM_PIPE_AT=com.daudio.app.dipo
    OUT=$(JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims $SHELLX "$SC/legacy-restore.sh" 2>&1); RC=$?
    check "SIGPIPE between hold and release ($SHELLX): the script ended through the trap (exit 70)" test $RC = 70
    check "  nothing is left stopped, the list is gone" bash -c "[ ! -e '$(LST)' ] && [ -z \"\$(cat '$T/pm.disabled' 2>/dev/null)\" ]"
    check "  the files were not swapped" same "$T/system/app/HKMC_GPM.apk" "O:gpm.apk"
    unset PM_PIPE_AT
done
# an app the owner disabled is never listed and never started
patched_car t14o; export PM_OWNER_OFF=com.google.android.projection.sink
run; check "owner-disabled GPM app: restore exit 0" test $RC = 0
check "  it was never stopped or started by us" bash -c "! grep -E '^pm (enable|disable) com.google.android.projection.sink' '$T/pm.log'"
check "  the run said 'disabled by the owner'" has "not held com.google.android.projection.sink (absent, or disabled by the owner)"
# a left-over list from a crashed run touches ONLY the listed packages (the owner's disabled app stays as it is)
patched_car t14l; export PM_OWNER_OFF=com.mnsoft.navi; echo com.daudio.app.dipo > "$(LST)"; echo com.mnsoft.navi >> "$T/pm.disabled"
run; check "left-over list: exit 0" test $RC = 0
check "  the listed package was started" grep -q '^pm enable com.daudio.app.dipo' "$T/pm.log"
check "  the owner's disabled app was not touched" bash -c "! grep -E '^pm (enable|disable) com.mnsoft.navi' '$T/pm.log' && grep -qx com.mnsoft.navi '$T/pm.disabled'"
check "  the list is gone" test ! -e "$(LST)"
unset PM_OWNER_OFF
# the check and verify modes write nothing, they do not touch a left-over list
patched_car t14c; echo com.daudio.app.dipo > "$(LST)"; run --check; runv
check "--check / --verify leave the list and the apps alone" bash -c "[ -f '$(LST)' ] && ! grep -q '^pm enable' '$T/pm.log'"

# 15. a put that fails stops the run there: what was put back stays, the rest is listed, the held apps are started again, the next run goes on; room in /system is looked at first
patched_car t15; mkdir "$T/system/app/HKMC_GPM.odex.jmkhud"   # the odex's temp path is a directory: its put fails after the apk went back
run; check "a put fails: exit 1" test $RC = 1
check "  the apk before it went back" same "$T/system/app/HKMC_GPM.apk" "S:gpm.apk"
check "  the odex that failed is still ours" same "$T/system/app/HKMC_GPM.odex" "O:gpm.odex"
check "  the run stopped there: the converter (after it) is still in place" test -e "$T/system/lib/libev6aac.so"
check "  the left list names the odex and the converter" bash -c "grep -qx HKMC_GPM.odex '$T/data/nemesis/jmk-autoplay-hud/restore-left' && grep -qx libev6aac.so '$T/data/nemesis/jmk-autoplay-hud/restore-left'"
check "  the last line says it stopped and to run again" has "stopped at the first file that did not go back"
check "  the held apps were started again and the hold list is gone" bash -c "grep -q '^pm enable com.google.android.projection.sink' '$T/pm.log' && [ ! -e '$(LST)' ] && [ -z \"\$(cat '$T/pm.disabled' 2>/dev/null)\" ]"
rm -r "$T/system/app/HKMC_GPM.odex.jmkhud"
run; check "the next run goes on and finishes (0)" test $RC = 0
check "  the odex is stock now" same "$T/system/app/HKMC_GPM.odex" "S:gpm.odex"
check "  the converter is gone, the left list too" bash -c "[ ! -e '$T/system/lib/libev6aac.so' ] && [ ! -e '$T/data/nemesis/jmk-autoplay-hud/restore-left' ]"
patched_car t15s; export DF_AVAIL=0K
run; check "no room in /system: exit 1, nothing written" test $RC = 1; check "  the sentence says so" has "/system에 빈 공간이 부족해"
check "  the files are untouched, no app was stopped" bash -c "[ \"\$(cat '$T/system/app/HKMC_GPM.apk')\" = O:gpm.apk ] && ! grep -q '^pm disable' '$T/pm.log'"
export DF_AVAIL=500M; run; check "room enough: restores (0)" test $RC = 0
export DF_AVAIL=300.0M; patched_car t15d; run; check "the 4.4 table, Free 300.0M: read (room enough, restores)" test $RC = 0; check "  the log says how many bytes" has "free room in /system: 314572800 bytes"
export DF_AVAIL=0.5M; patched_car t15e; run; check "the 4.4 table, Free 0.5M: too little (exit 1)" test $RC = 1
export DF_AVAIL=1.5G; patched_car t15g; run; check "the 4.4 table, Free 1.5G: 1610612736 bytes" has "free room in /system: 1610612736 bytes"
export DF_AVAIL=221M DF_OLD=1; patched_car t15o; run; check "the older '221M available' form is read too" has "free room in /system: 231735296 bytes"; unset DF_OLD
export DF_AVAIL=4096K; patched_car t15k; run; check "K: 4194304 bytes" has "free room in /system: 4194304 bytes"
unset DF_AVAIL; patched_car t15u; run; check "df says nothing readable: not judged, restores (0)" test $RC = 0
patched_car t15b; rm -f "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.odex" "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.apk"
run; check "no backup: exit 21 (a refusal, not a failure to try again)" test $RC = 21
check "  the last line is the Korean sentence: nothing changed, send the log" test "$(echo "$OUT" | tail -1)" = "legacy-restore: 순정 파일의 백업이 없거나 손상돼 예전 HUD를 되돌릴 수 없습니다. 아무것도 바꾸지 않았고 예전 HUD는 그대로입니다. 설정 › 업데이트의 '기록 보내기'를 눌러 알려 주세요."
check "  nothing was written or stopped" bash -c "[ \"\$(cat '$T/system/app/HKMC_GPM.apk')\" = O:gpm.apk ] && ! grep -q '^pm disable' '$T/pm.log'"
runv; check "  --verify still says 1 (a legacy car is not stock)" test $RC = 1

# 13. the server's stock copies: --want lists what no copy proves out; the refusal reports stock-wanted, again only after 6 days; a restore that gets through clears the mark
patched_car tw; rm -f "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.apk" "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.odex"
OB=$T/data/local/tmp/jmk-map-menu/outbox; mkdir -p "$OB"; RJ=$OB/jmk-autoplay-hud-install-stock-wanted.json; WM=$T/data/nemesis/jmk-autoplay-hud.wanted
run --want; check "--want: exit 0" test $RC = 0
check "--want: one line per file, with the fingerprint and the live md5" has "want HKMC_GPM.apk FP1 $(q "$T/system/app/HKMC_GPM.apk")"
check "--want: the count line" has "legacy-restore: want 2"
check "--want: nothing written, no report" bash -c "[ \"\$(cat '$T/system/app/HKMC_GPM.apk')\" = O:gpm.apk ] && [ ! -e '$RJ' ] && ! grep -q '^pm disable' '$T/pm.log'"
export JMK_LR_VER=0.6.3; run; check "restore without copies: exit 21" test $RC = 21
check "  one stock-wanted report with the fingerprint, the files and (0.6.4) their live md5s" bash -c "grep -qE '\"msg\":\"install: stock-wanted\",\"detail\":\"fp=FP1 files=HKMC_GPM.apk,HKMC_GPM.odex live=HKMC_GPM.apk:[0-9a-f]{8},HKMC_GPM.odex:[0-9a-f]{8}\"' '$RJ' && grep -q '\"ver\":\"0.6.3\"' '$RJ'"
LASTL=$(echo "$OUT" | tail -1); check "  the Korean sentence is still the last line" test "${LASTL#legacy-restore: 순정 파일의 백업이 없거나}" != "$LASTL"
rm -f "$RJ"; run; check "  again within 6 days: no new report" test ! -e "$RJ"
echo $(( $(date +%s) - 518401 )) > "$WM"; run; check "  6 days later: reported again" test -f "$RJ"
B=$T/data/nemesis/backups/jmk-autoplay-hud; A=$B.stock; mkdir -p "$A"; mk "$WORK/s.apk" "S:gpm.apk"; mk "$WORK/s.odex" "S:gpm.odex"
for e in apk odex; do m=$(q "$WORK/s.$e"); cp "$WORK/s.$e" "$A/HKMC_GPM.$e.$m"; echo "HKMC_GPM.$e $m FP1" >> "$A/index"; done
run; check "  the copies came (archive + index): restore exit 0" test $RC = 0
check "  the mark is gone" test ! -e "$WM"
unset JMK_LR_VER

# 12. script runs under bash too (the car's shell is mksh)
patched_car t12; OUT=$(JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims bash "$SC/legacy-restore.sh" 2>&1); RC=$?
check "bash run: exit 0" test $RC = 0

echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
