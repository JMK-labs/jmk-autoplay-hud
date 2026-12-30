#!/usr/bin/env bash
# lp/package postinstall.sh, svc/hud.sh, preuninstall.sh in a fake car root: the status file the MAP menu reads, the settings bridge.
here="$(cd "$(dirname "$0")" && pwd)"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-lp-svc.XXXXXX"); trap 'rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
cat > "$WORK/shims" <<'SH'
md5() { command md5 -r "$1" 2>/dev/null; }
getprop() { case "$1" in sys.boot_completed) echo 1 ;; ro.build.product) echo NEEV.KOR.0000.V039.001.260902 ;; *) grep "^$1=" "$JMK_HUD_TEST_ROOT/props" 2>/dev/null | { IFS== read -r k v; echo "$v"; } ;; esac; }
setprop() { if [ ${#1} -gt 31 ]; then echo "setprop: name exceeds 31 bytes: $1" >&2; return 1; fi; echo "$1=$2" >> "$JMK_HUD_TEST_ROOT/setprop.log"; grep -v "^$1=" "$JMK_HUD_TEST_ROOT/props" > "$JMK_HUD_TEST_ROOT/props.n" 2>/dev/null; echo "$1=$2" >> "$JMK_HUD_TEST_ROOT/props.n"; mv "$JMK_HUD_TEST_ROOT/props.n" "$JMK_HUD_TEST_ROOT/props"; case "$1" in persist.*) mkdir -p "$JMK_HUD_TEST_ROOT/data/property"; printf '%s' "$2" > "$JMK_HUD_TEST_ROOT/data/property/$1" ;; esac; }
sleep() { [ -z "$REAL_WAIT" ] || /bin/sleep 0.1; }   # REAL_WAIT: a child that is waited for must get its time
ps() { echo "USER PID PPID VSIZE RSS WCHAN PC NAME"; command ps -A -o user=,pid=,ppid=,comm= 2>/dev/null; }   # the toolbox columns: USER PID PPID … (killtree reads PPID as the 3rd word)
am() { echo "am $*" >> "$JMK_HUD_TEST_ROOT/am.log"; return 0; }
app_process() {   # tools/codesum.jar: the code inside an odex. As KitKat's: without an ANDROID_DATA whose dalvik-cache is there and can be written it dies (SIGABRT, 134) and says nothing; else it leaves the jar's cache there
    echo "vm $3 data=$ANDROID_DATA" >> "$JMK_HUD_TEST_ROOT/vm.log"
    [ -n "$ANDROID_DATA" ] && { : > "$ANDROID_DATA/dalvik-cache/codesum.jar@classes.dex"; } 2>/dev/null || return 134
    echo "$(basename "$3" .odex).code=${CODE_NOW:-none}"
}
pm() { echo "pm $*" >> "$JMK_HUD_TEST_ROOT/pm.log"; case " $PM_ENABLE_FAIL " in *" $2 "*) [ "$1" = enable ] && return 1 ;; esac; return 0; }
SH
printf '#!/bin/sh\n[ "$1" = check ] && echo "status=$LPSTATE"; exit 0\n' > "$WORK/lpatch"; chmod +x "$WORK/lpatch"
car() {   # car <name>: a fresh root and a package copy; $T $P
    T=$WORK/car.$1; P=$T/data/nemesis/apps/jmk-autoplay-hud; rm -rf "$T"
    mkdir -p "$P" "$T/system/xbin" "$T/system/lib" "$T/proc/sys/kernel/random" "$T/data/nemesis/apps/jmk-autoplay" "$T/data/local/tmp/jmk-autoplay-hud"
    cp -R "$here/../package/." "$P/"
    printf 'id=jmk-autoplay-hud\npackage-version=0.3.0\n' > "$P/NEMESIS.data"
    echo boot-A > "$T/proc/sys/kernel/random/boot_id"; : > "$T/props"; : > "$T/setprop.log"
    cat > "$P/tools/hud-step" <<'S'
#!/bin/sh
case "$1" in
    profile) echo "$PROFILE_LINE"; if [ -s "$JMK_HUD_TEST_ROOT/mute" ]; then read -r n < "$JMK_HUD_TEST_ROOT/mute"; echo $((n - 1)) > "$JMK_HUD_TEST_ROOT/mute"; [ "$n" -gt 0 ] && exit 1; fi; case "$PROFILE_LINE" in profile=none*) exit 10 ;; esac; exit 0 ;;
    stale) echo "${STALE_LINE:-stale=none}"; exit ${STALE_RC:-0} ;;
    ports) echo "${PORTS_LINE:-ports=ok}"; exit ${PORTS_RC:-0} ;;
    canary) echo "canary: watch HKMC_GPM"; [ -n "$CANARY_SLEEP" ] && /bin/sleep "$CANARY_SLEEP"; exit ${CANARY_RC:-0} ;;   # /bin/sleep: the loop tests put an instant sleep first in PATH (the child must really live)
    *) exit 1 ;;
esac
S
    cat > "$T/system/xbin/nemesis" <<'N'
#!/bin/sh
[ "$1 $2" = "livepatch status" ] && { printf '%s\n' "$LPS"; exit 0; }
[ "$1 $2" = "livepatch repair" ] && { echo "repair $3" >> "$JMK_HUD_TEST_ROOT/nem.log"; echo "job=$NEMESIS_JOB" >> "$JMK_HUD_TEST_ROOT/nemjob.log"; echo $$ > "$JMK_HUD_TEST_ROOT/nem.pid"
  if [ -n "$NEMESIS_JOB" ]; then mkdir -p "$JMK_HUD_TEST_ROOT/data/nemesis/queue"; echo "livepatch: /system/app/HKMC_GPM.odex changed; reboot to apply" >> "$JMK_HUD_TEST_ROOT/data/nemesis/nemesis.log"
    [ -f "$JMK_HUD_TEST_ROOT/data/nemesis/queue/reboot.req" ] || echo "reboot ${NEM_REQ_TOKEN:-$(cat "$JMK_HUD_TEST_ROOT/dev/.nemesis-boot")}" > "$JMK_HUD_TEST_ROOT/data/nemesis/queue/reboot.req"; fi; [ -n "$NEM_TRAP" ] && trap '' TERM; [ -n "$NEM_SLEEP" ] && { w=$JMK_HUD_TEST_ROOT/data/nemesis/livepatch/work/jmk-autoplay-hud; mkdir -p "$w"; printf '/system/app/HKMC_GPM.odex\tk\to\ttodo\t0\n' > "$w/plan"; n=0; while [ $n -lt "$NEM_SLEEP" ]; do sleep 1; n=$((n + 1)); [ -z "$NEM_PROGRESS" ] || { mkdir -p "$JMK_HUD_TEST_ROOT/proc/$$"; echo "$$ (nemesis) S 1 1 1 0 -1 0 0 0 0 0 $n 0 0 0" > "$JMK_HUD_TEST_ROOT/proc/$$/stat"; }; done; }; exit 0; }
exit 0
N
    chmod +x "$T/system/xbin/nemesis" "$P/tools/hud-step"; echo lib > "$T/system/lib/libCarPlayUtils.so"
    export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO libs=libautoreceiver_infobank.so knobs=log lane_dist cp_lanes cp_keepbt ar_dist ar_speed ar_low_kmh ar_low_m ar_high_kmh ar_high_m turn_word via=stock" LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted' LPSTATE=NATIVE
}
env_run() { env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE=1 "$@"; }
post() { (cd "$P" && env_run sh ./scripts/postinstall.sh) > "$WORK/out" 2>&1; RC=$?; }
svc() { env_run sh "$P/svc/hud.sh" > "$WORK/out" 2>&1; RC=$?; }
st() { local l; while IFS= read -r l; do case "$l" in "$1="*) echo "${l#*=}"; return ;; esac; done < "$T/data/nemesis/jmk-autoplay-hud/status"; }

reason_has() { case "$(st reason)" in *"$1"*) return 0 ;; esac; return 1; }

car a; post
check "postinstall: exit 0" test $RC = 0
check "postinstall: state=reboot" test "$(st state)" = reboot
check "postinstall: set=p1" test "$(st set)" = p1
check "postinstall: installed mark" test -f "$T/data/nemesis/jmk-autoplay-hud/installed"
check "postinstall: converter=native in the status" test "$(st converter)" = native
check "postinstall: the status says which format of values this add-on reads (vals=1), the only trigger for the local JMK service" test "$(st vals)" = 1
check "postinstall: knobs of the profile" test "$(st knobs)" = "log,lane_dist,cp_lanes,cp_keepbt,ar_dist,ar_speed,ar_low_kmh,ar_low_m,ar_high_kmh,ar_high_m,turn_word"
check "postinstall: settings applied (log=1)" grep -q "persist.leafia.log=1" "$T/setprop.log"
check "postinstall: cp_keepbt OFF by default (0.3.10: no config key = 0, the stock behaviour)" grep -q "persist.leafia.cp.keepbt=0" "$T/setprop.log"
# same boot, nothing mounted yet: reboot
export LPS=$'wrapper=1 safe=0'; svc
check "service same boot, nothing mounted: reboot" test "$(st state)" = reboot
# the install's own boot: every row listed "unmounted" (LivePatch mounts at the next boot): reboot, never failed, and no boot-failed report (CARCODE1 2026-11-28)
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex unmounted\n/system/app/HKMC_DiPO.odex unmounted\n/system/lib/libautoreceiver_infobank.so unmounted'; : > "$T/data/local/tmp/jmk-map-menu/outbox/.none" 2>/dev/null; svc
check "service in the install's boot, every row unmounted: reboot (not failed)" test "$(st state)" = reboot
check "  no boot-failed report was written" bash -c "! ls '$T'/data/local/tmp/jmk-map-menu/outbox/ '$T'/data/nemesis/jmk-autoplay-hud/outbox/ 2>/dev/null | grep -q boot-failed"
# next boot, all mounted: active, with the tags
echo boot-B > "$T/proc/sys/kernel/random/boot_id"; export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted\n/system/lib/libCarPlayCore.so mounted'
mkdir -p "$T/data/nemesis/jmk-autoplay-hud"; printf 'v=1\nstate=guiding\nproj=cp\nkind=left\nm=50\nexit=0\nt=1\n' > "$T/data/nemesis/jmk-autoplay-hud/guide"
svc
check "next boot, mounted: active" test "$(st state)" = active
# a mounted part that is still the stock file (a cached pass-through): failed, with the way out, and one boot-failed report; stale=none leaves it active
export STALE_LINE="stale=HKMC_GPM" STALE_RC=12; svc
check "mounted but stale (hud-step stale exit 12): state failed" test "$(st state)" = failed
check "  the reason says stale and names the part" reason_has "mounted result is stale: HKMC_GPM"
check "  the reason names the way out (repair or a newer version)" reason_has "nemesis livepatch repair jmk-autoplay-hud, or install a newer version"
# 0.6.4: the boot judgement asks for one repair per boot while it finds the mount stale; reports asked / repaired (not held back per version)
OB6=$T/data/nemesis/jmk-autoplay-hud/outbox
check "0.6.4 stale: one nemesis livepatch repair in this boot" test "$(grep -c '^repair jmk-autoplay-hud$' "$T/nem.log" 2>/dev/null)" = 1
check "  report stale-repair-asked n=1 with the names" grep -q '"msg":"install: stale-repair-asked","detail":"names=HKMC_GPM n=1 boot=' "$OB6/jmk-autoplay-hud-stale-repair-asked.json"
svc
check "  a second judgement in the same boot asks no second repair" test "$(grep -c '^repair' "$T/nem.log")" = 1
echo boot-B2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "  the next boot, still stale: a repair again, n=2" bash -c "[ \$(grep -c '^repair' '$T/nem.log') = 2 ] && grep -q 'names=HKMC_GPM n=2' '$OB6/jmk-autoplay-hud-stale-repair-asked.json'"
(cd "$P" && env_run sh ./scripts/postinstall.sh) > "$WORK/out" 2>&1
check "  the postinstall's judgement never asks for a repair" test "$(grep -c '^repair' "$T/nem.log")" = 2
# 0.6.7 (a NQ5 V040 car 12-12, repeated boots): still stale after 2 repairs -> no third repair, one stale-repair-stopped report, failed with that reason
echo boot-B2b > "$T/proc/sys/kernel/random/boot_id"; svc
check "  the third boot still stale after 2 repairs: NO third repair" test "$(grep -c '^repair' "$T/nem.log")" = 2
check "  one report stale-repair-stopped n=2, the reason says so" bash -c "grep -q '\"msg\":\"install: stale-repair-stopped\",\"detail\":\"names=HKMC_GPM n=2 boot=' '$OB6/jmk-autoplay-hud-stale-repair-stopped.json' && grep -q 'repaired 2 times and still stale: not asked again' '$T/data/nemesis/jmk-autoplay-hud/status'"
rm -f "$OB6/jmk-autoplay-hud-stale-repair-stopped.json"; echo boot-B2c > "$T/proc/sys/kernel/random/boot_id"; svc
check "  a fourth boot: still no repair, the stop not reported again" bash -c "[ \$(grep -c '^repair' '$T/nem.log') = 2 ] && [ ! -e '$OB6/jmk-autoplay-hud-stale-repair-stopped.json' ]"
export STALE_LINE="stale=HKMC_DiPO" STALE_RC=12; echo boot-B2d > "$T/proc/sys/kernel/random/boot_id"; svc
check "  other names stale: a new count, a repair again" test "$(grep -c '^repair' "$T/nem.log")" = 3
export STALE_LINE=stale=none STALE_RC=0; echo boot-B3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "stale=none: active again" test "$(st state)" = active
check "  report stale-repaired, the mark gone" bash -c "grep -q '\"msg\":\"install: stale-repaired\",\"detail\":\"names=HKMC_DiPO n=1\"' '$OB6/jmk-autoplay-hud-stale-repaired.json' && [ ! -e '$T/data/nemesis/jmk-autoplay-hud/stale-asked' ]"
# 0.6.7 (the review before the hand-over): two stale names in one line, a boot with no answer, and the count a fix reports
rm -f "$OB6"/jmk-autoplay-hud-stale-*.json
export STALE_LINE="stale=HKMC_GPM PhoneProjection" STALE_RC=12; echo boot-S1 > "$T/proc/sys/kernel/random/boot_id"; svc
echo boot-S2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "two stale names: a repair in each of two boots (n=2)" bash -c "[ \$(grep -c '^repair' '$T/nem.log') = 5 ] && grep -q 'names=HKMC_GPM PhoneProjection n=2' '$OB6/jmk-autoplay-hud-stale-repair-asked.json'"
export STALE_LINE= STALE_RC=1; echo boot-S3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "  a boot with no answer (hud-ask timed out): no repair, no stale-repaired, the count kept" bash -c "[ \$(grep -c '^repair' '$T/nem.log') = 5 ] && [ ! -e '$OB6/jmk-autoplay-hud-stale-repaired.json' ] && grep -q '^2 HKMC_GPM PhoneProjection\$' '$T/data/nemesis/jmk-autoplay-hud/stale-asked'"
export STALE_LINE="stale=HKMC_GPM PhoneProjection" STALE_RC=12; echo boot-S4 > "$T/proc/sys/kernel/random/boot_id"; svc
echo boot-S5 > "$T/proc/sys/kernel/random/boot_id"; svc
check "  still stale after the two: no third repair for two names either, the stop reported once" bash -c "[ \$(grep -c '^repair' '$T/nem.log') = 5 ] && grep -q 'names=HKMC_GPM PhoneProjection n=2 boot=' '$OB6/jmk-autoplay-hud-stale-repair-stopped.json'"
export STALE_LINE=stale=none STALE_RC=0; echo boot-S6 > "$T/proc/sys/kernel/random/boot_id"; svc
check "  no longer stale after the stop: stale-repaired n=2 (the repairs asked, not the stop's count)" grep -q '"msg":"install: stale-repaired","detail":"names=HKMC_GPM PhoneProjection n=2"' "$OB6/jmk-autoplay-hud-stale-repaired.json"
printf 'HKMC_GPM 2\n' > "$T/data/nemesis/jmk-autoplay-hud/stale-asked"; export STALE_LINE="stale=HKMC_GPM" STALE_RC=12; echo boot-S7 > "$T/proc/sys/kernel/random/boot_id"; svc
check "  an older '<names> <count>' line: read as no count, a repair, the new form written" bash -c "[ \$(grep -c '^repair' '$T/nem.log') = 6 ] && grep -q '^1 HKMC_GPM\$' '$T/data/nemesis/jmk-autoplay-hud/stale-asked'"
rm -f "$T/data/nemesis/jmk-autoplay-hud/stale-asked"; export STALE_LINE=stale=none STALE_RC=0
# the code could not be read at all: failed with that reason, never "locked" (no patch for this firmware)
export PROFILE_LINE="profile=none (the code could not be read)"; svc
check "profile=none (the code could not be read): failed, not locked" test "$(st state)" = failed
check "  the reason says the code could not be read" reason_has "stock apps could not be read (no answer, even after a retry)"
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO libs=libautoreceiver_infobank.so knobs=log lane_dist cp_lanes cp_keepbt ar_dist ar_speed ar_low_kmh ar_low_m ar_high_kmh ar_high_m turn_word via=stock"; svc
check "profile back: active" test "$(st state)" = active
check "  a guide file of the old boot is ended when the service starts (0.3.6)" grep -qx "state=ended" "$T/data/nemesis/jmk-autoplay-hud/guide"
check "  patched tags" test "$(st patched)" = "gpm,dipo,lib,core"
# the lane lib: mounted, listed as unmounted (a mount failure) or absent: the state is active either way (nothing else depends on it); only a mounted one is a patched tag
echo boot-B > "$T/proc/sys/kernel/random/boot_id"; BASE_LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted'
export LPS="$BASE_LPS"$'\n/system/lib/libiap2session.so mounted'; svc
check "lane lib mounted: active, tag iap2s" test "$(st state)" = active -a "$(st patched)" = "gpm,dipo,lib,iap2s"
# power: the loop reads ONE key, power= in Wireless AutoPlay's status file; down pauses the work and stops the log reader, up (or no key) resumes
mkdir -p "$WORK/fastbin" && printf '#!/bin/sh\nexit 0\n' > "$WORK/fastbin/sleep" && chmod +x "$WORK/fastbin/sleep"
loop() { env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE= JMK_HUD_LOOPS=$1 JMK_HUD_EVT_CMD="sleep 30" PATH="$WORK/fastbin:$PATH" sh "$P/svc/hud.sh" > "$WORK/out" 2>&1; }
APS=$T/data/local/tmp/jmk-autoplay/status; mkdir -p "${APS%/*}"; HL=$T/data/nemesis/jmk-autoplay-hud.log
printf 'state=connected\npower=down\n' > "$APS"; : > "$HL"; loop 2
check "power=down: the work pauses once (one log line, not every pass)" test "$(grep -c 'power: down' "$HL")" = 1
printf 'state=connected\npower=up\n' > "$APS"; : > "$HL"; loop 1
check "power=up: the work runs (no pause line)" bash -c "! grep -q 'power: down' '$HL'"
printf 'state=connected\n' > "$APS"; : > "$HL"; loop 1
check "no power key (AutoPlay without it, or unknown): on, as before" bash -c "! grep -q 'power: down' '$HL'"
rm -f "$APS"; : > "$HL"; loop 1
check "no status file: on, as before" bash -c "! grep -q 'power: down' '$HL'"
export LPS="$BASE_LPS"$'\n/system/lib/libiap2session.so unmounted'; svc
check "lane lib unmounted (mount failure): still active, no iap2s tag, nothing else changed" test "$(st state)" = active -a "$(st patched)" = "gpm,dipo,lib"
export LPS="$BASE_LPS"; svc
check "lane lib absent (any other md5: the step passed through): still active, the same tags" test "$(st state)" = active -a "$(st patched)" = "gpm,dipo,lib"
# next boot, nothing mounted: failed (0.6.3: reports go to our own outbox even without the menu's; the stale case above already used the one boot-failed of this version)
mkdir -p "$T/data/local/tmp/jmk-map-menu/outbox"; rm -f "$T/data/nemesis/jmk-autoplay-hud.reported" "$T"/data/nemesis/jmk-autoplay-hud/outbox/*
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted'; svc
check "next boot, DiPO not mounted: failed" test "$(st state)" = failed
check "  reason names it" bash -c "grep -q 'HKMC_DiPO' <<< \"$(st reason)\""
# 0.3.20: the boot-failed report carries the first line of `livepatch status` and each target's state; no guess about the firmware
BF=$T/data/nemesis/jmk-autoplay-hud/outbox/jmk-autoplay-hud-install-boot-failed.json   # 0.6.3: our own outbox (the menu takes it from there)
check "boot-failed report: the livepatch status head line is in the detail" grep -q 'livepatch: wrapper=1 safe=0' "$BF"
check "  each target with its state (mounted / none)" grep -q 'targets: HKMC_GPM=mounted HKMC_DiPO=none libautoreceiver_infobank.so=none' "$BF"
check "  the reason and no guess about the firmware" bash -c "grep -q 'not mounted after the reboot: HKMC_DiPO' '$BF' && ! grep -q 'firmware changed' '$BF'"
# unmounted by the boot check
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex unmounted\n/system/app/HKMC_DiPO.odex mounted'; svc
check "an unmounted target: failed" test "$(st state)" = failed
check "  reason says taken down" bash -c "grep -q 'took these down' <<< \"$(st reason)\""
check "  the reason carries no guess about the firmware" bash -c "! grep -q 'firmware changed' <<< \"$(st reason)\""
# no profile: locked, reason not Hangul
export PROFILE_LINE=profile=none; svc
check "no profile: locked" test "$(st state)" = locked
check "  reason is ASCII (MAP asks for files only when it is not Korean)" bash -c "LC_ALL=C; [[ \"$(st reason)\" != *[$'\\x80'-$'\\xff']* ]]"
# the stock could not be read: not "locked" (that would ask for files and say the firmware is unsupported)
export PROFILE_LINE="profile=none (the stock could not be read)"; svc
check "stock unreadable: failed, not locked" test "$(st state)" = failed
check "  reason says the stock could not be read" bash -c "grep -q 'could not be read' <<< \"$(st reason)\""
# safe mode
export PROFILE_LINE="profile=p1 parts=a apps=HKMC_GPM libs=" LPS=$'wrapper=1 safe=1'; : > "$T/setprop.log"; svc
check "safe mode: its own state safe (0.6.4: not failed), with its reason" bash -c "[ \"$(st state)\" = safe ] && [ -n \"$(st reason)\" ]"
check "  no settings written in safe mode" test ! -s "$T/setprop.log"
# converter needed shows in the status
export LPSTATE=PATCHABLE LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted'; svc
check "converter=needed in the status" test "$(st converter)" = needed
export LPSTATE=NATIVE
# the config
car b; post; mkdir -p "$T/data/local/tmp/jmk-autoplay-hud"; printf 'cp_keepbt=1\nlog=0\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"
echo boot-B > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "config: cp_keepbt=1 (the menu switch on) is written as 1" grep -q "persist.leafia.cp.keepbt=1" "$T/setprop.log"
check "config: log=0 written" grep -q "persist.leafia.log=0" "$T/setprop.log"
# 0.3.4: the near-turn window settings (the menu's keys -> persist.gen5w.hud.ar.*); 0.3.17: a whole number of up to four digits goes on as it is (the add-on judges the range with the values of the local JMK service), anything else is written as nothing
car c; post; mkdir -p "$T/data/local/tmp/jmk-autoplay-hud"; printf 'ar_dist=500\nar_speed=1\nar_low_kmh=40\nar_low_m=200\nar_high_kmh=32\nar_high_m=abc\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"
echo boot-C > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "ar config: a fixed 500 and the speed switch are written" grep -q "persist.gen5w.hud.ar.dist=500" "$T/setprop.log" && grep -q "persist.gen5w.hud.ar.speed=1" "$T/setprop.log"
check "ar config: low 40 km/h and 200 m are written" grep -q "persist.gen5w.hud.ar.low.kmh=40" "$T/setprop.log" && grep -q "persist.gen5w.hud.ar.low.m=200" "$T/setprop.log"
check "ar config: a whole number of up to four digits is written as it is (32), a word is written as nothing" grep -q "persist.gen5w.hud.ar.high.kmh=32" "$T/props" && ! grep -q "persist.gen5w.hud.ar.high.m=[0-9a-z]" "$T/props"
# uninstall
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1; check "preuninstall: exit 0" test $? = 0
check "preuninstall: status gone" test ! -e "$T/data/nemesis/jmk-autoplay-hud/status"
check "preuninstall: switches cleared" bash -c "grep -q 'persist.leafia.cp.keepbt=\$' '$T/props'"
check "preuninstall: the window switches cleared too" bash -c "grep -q 'persist.gen5w.hud.ar.dist=\$' '$T/props'"
# 0.3.20: an update (the parent says install, our package is staged) leaves the update mark for the new preinstall; a real uninstall never does; the new postinstall takes it away
car u1; post; mkdir -p "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud"; printf 'id=jmk-autoplay-hud\npackage-version=0.3.21\n' > "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud/NEMESIS.data"; printf 'nemesis\0install\0--update\0x.zip\0' > "$T/parent.cmdline"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall in an update: the update mark is left" test -f "$T/data/nemesis/jmk-autoplay-hud.update"
(cd "$P" && env_run sh ./scripts/postinstall.sh) > "$WORK/out" 2>&1
check "postinstall: the update mark is taken away" test ! -e "$T/data/nemesis/jmk-autoplay-hud.update"
printf 'nemesis\0uninstall\0jmk-autoplay-hud\0' > "$T/parent.cmdline"; echo old > "$T/data/nemesis/jmk-autoplay-hud.update"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall of a real uninstall (the parent says uninstall, even when staged): no mark, a stale one is removed" test ! -e "$T/data/nemesis/jmk-autoplay-hud.update"
rm -rf "$T/data/local/tmp/nemesis" "$T/parent.cmdline"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall with nothing staged and no readable parent: a real uninstall, no mark" test ! -e "$T/data/nemesis/jmk-autoplay-hud.update"
# batch audit 12-24 #2: NEMESIS's argv[1] decides, never a word somewhere in the line. uop <what> <the arguments, printf form> <staged | ""> <kept | cleaned> (good-fw stands for the records)
for shl in sh $(command -v mksh); do
    uop() { car u8; post; echo fw > "$T/data/nemesis/jmk-autoplay-hud/good-fw"; [ -z "$3" ] || { mkdir -p "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud"; printf 'id=jmk-autoplay-hud\n' > "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud/NEMESIS.data"; }
        [ -z "$2" ] || printf "$2" > "$T/parent.cmdline"; (cd "$P" && env_run $shl ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
        check "preuninstall ($shl): $1" test "$([ -e "$T/data/nemesis/jmk-autoplay-hud/good-fw" ] && echo kept || echo cleaned)" = "$4"; }
    uop "an update from a folder named uninstall: the records stay" 'nemesis\0install\0--update\0/data/local/tmp/uninstall-test/hud.zip\0' staged kept
    uop "a wipe after an update that was cut off (its copy is still staged): a removal" 'nemesis\0wipe\0--confirm\0' staged cleaned
    uop "uninstall, a staged copy left over: a removal" '/system/xbin/nemesis\0uninstall\0jmk-autoplay-hud\0' staged cleaned
    uop "NEMESIS not readable, our copy staged: an update" '' staged kept
    uop "  and nothing staged: a removal" '' '' cleaned
done
# after 0.6.2: a real uninstall removes the ported code's lane logs from the three stock apps' data folders; an update keeps them; nothing else there is touched
for a in com.google.android.projection.sink com.mnsoft.navi com.daudio.app.dipo; do mkdir -p "$T/data/data/$a/files"; echo x > "$T/data/data/$a/files/leafia-lane.log"; echo x > "$T/data/data/$a/files/leafia-lane.log.1"; echo keep > "$T/data/data/$a/files/stock.db"; done
mkdir -p "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud"; printf 'id=jmk-autoplay-hud\n' > "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud/NEMESIS.data"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall in an update: the lane logs stay" test -f "$T/data/data/com.mnsoft.navi/files/leafia-lane.log"
rm -rf "$T/data/local/tmp/nemesis"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall of a real uninstall: the lane logs of all three apps are gone" bash -c "! ls '$T'/data/data/*/files/leafia-lane.log* 2>/dev/null | grep -q ."
check "  the stock apps' own files are untouched" bash -c "for a in com.google.android.projection.sink com.mnsoft.navi com.daudio.app.dipo; do [ \"\$(cat '$T'/data/data/\$a/files/stock.db)\" = keep ] || exit 1; done"
# 0.3.20: the postinstall ends with `sync` as its last command and hands on its own exit code (0). A fake `sync` in front of PATH writes one event; a control copy without the sync line must show none.
car s1; mkdir -p "$WORK/syncbin"; printf '#!/bin/sh\necho sync >> "$SYNC_EV"\n' > "$WORK/syncbin/sync"; chmod +x "$WORK/syncbin/sync"; : > "$WORK/sync.ev"
(cd "$P" && env_run env SYNC_EV="$WORK/sync.ev" PATH="$WORK/syncbin:$PATH" sh ./scripts/postinstall.sh) > "$WORK/out" 2>&1; RCS=$?
check "postinstall: sync ran once and the exit code is the script's own (0)" test "$RCS" = 0 -a "$(grep -c '^sync$' "$WORK/sync.ev")" = 1
check "postinstall: sync is the last command before exit 0 (last two lines of the shipped script)" test "$(tail -n 2 "$P/scripts/postinstall.sh" | tr '\n' ' ')" = "sync exit 0 "
check "postinstall: the one exit is the last line (no other way out skips the sync)" test "$(grep -c '^ *exit' "$P/scripts/postinstall.sh")" = 1
grep -v '^sync$' "$P/scripts/postinstall.sh" > "$WORK/postinstall-nosync.sh"; : > "$WORK/sync.ev"
(cd "$P" && env_run env SYNC_EV="$WORK/sync.ev" PATH="$WORK/syncbin:$PATH" sh "$WORK/postinstall-nosync.sh") > "$WORK/out" 2>&1
check "control: the same script without the sync line shows no sync event (the test can fail)" test "$(grep -c '^sync$' "$WORK/sync.ev")" = 0
# 0.3.20: apps a migration run left stopped (its list in STORE/stopped) are started again by the boot service, the postinstall and the preuninstall: only the listed ones, the list goes
HOLDL() { echo "$T/data/nemesis/jmk-autoplay-hud/stopped"; }
car h1; post; : > "$T/pm.log"; printf 'com.daudio.app.dipo\ncom.mnsoft.navi\n' > "$(HOLDL)"; svc
check "boot service: the listed apps are started again" bash -c "grep -q '^pm enable com.daudio.app.dipo' '$T/pm.log' && grep -q '^pm enable com.mnsoft.navi' '$T/pm.log'"
check "boot service: nothing else is touched, the list is gone" bash -c "[ \$(grep -c '^pm ' '$T/pm.log') = 2 ] && [ ! -e '$(HOLDL)' ]"
car h2; : > "$T/pm.log"; mkdir -p "$T/data/nemesis/jmk-autoplay-hud"; printf 'com.daudio.app.dipo\n' > "$(HOLDL)"; post
check "postinstall: the listed app is started again, the list goes" bash -c "grep -q '^pm enable com.daudio.app.dipo' '$T/pm.log' && [ ! -e '$(HOLDL)' ]"
car h3; post; : > "$T/pm.log"; printf 'com.daudio.app.dipo\ncom.mnsoft.navi\n' > "$(HOLDL)"; export PM_ENABLE_FAIL=com.mnsoft.navi; svc; unset PM_ENABLE_FAIL
check "a package that cannot be started stays listed (only that one)" bash -c "[ \"\$(cat '$(HOLDL)')\" = com.mnsoft.navi ]"
car h4; : > "$T/pm.log"; post
check "no list: no pm call" bash -c "! grep -q '^pm ' '$T/pm.log'"
car h5; : > "$T/pm.log"; mkdir -p "$T/data/nemesis/jmk-autoplay-hud"; printf 'com.daudio.app.dipo\n' > "$(HOLDL)"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall: the listed app is started again" bash -c "grep -q '^pm enable com.daudio.app.dipo' '$T/pm.log' && [ ! -e '$(HOLDL)' ]"
# 0.6.4 (uninstall parity): a real uninstall leaves no STORE folder: the evt/ day counters, guide, ring.*, capture*, cap/, repair-boot and the .ports / .wanted lines go;
# .log and .reported stay (outside.txt); an update keeps the counters; a stopped list that could not be released stays (and with it the folder)
STF() { echo "$T/data/nemesis/jmk-autoplay-hud"; }
fill_store() { mkdir -p "$(STF)/evt/20261210" "$(STF)/cap/20261210"; echo 3 > "$(STF)/evt/20261210/x"; for f in guide ring.0 ring.1 capture capture.n capture.last capture.pending repair-boot evt.pid; do echo 1 > "$(STF)/$f"; done
    echo 1 > "$(STF)/cap/20261210/c"; echo "x 0" > "$T/data/nemesis/jmk-autoplay-hud.ports"; echo w > "$T/data/nemesis/jmk-autoplay-hud.wanted"; echo "0.6.3 x" >> "$T/data/nemesis/jmk-autoplay-hud.reported"; }
car u4; post; fill_store; printf 'nemesis\0uninstall\0jmk-autoplay-hud\0' > "$T/parent.cmdline"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1; RCU=$?
check "real uninstall: the STORE folder is gone (counters, guide, ring, capture, cap/ and the rest)" test ! -e "$(STF)"
check "  .ports and .wanted are gone" bash -c "[ ! -e '$T/data/nemesis/jmk-autoplay-hud.ports' ] && [ ! -e '$T/data/nemesis/jmk-autoplay-hud.wanted' ]"
check "  .log and .reported stay (outside.txt keep)" bash -c "[ -f '$T/data/nemesis/jmk-autoplay-hud.log' ] && [ -f '$T/data/nemesis/jmk-autoplay-hud.reported' ]"
check "  the log says the folder is gone, exit 0" bash -c "grep -q 'state: [0-9]* removed, the folder is gone' '$T/data/nemesis/jmk-autoplay-hud.log' && [ $RCU = 0 ]"
# 0.6.4 (the ambient 3.0.2 finding): a real uninstall removed our folders; a reinstall must not assume them: the postinstall and the service make them again
car u7; post; fill_store; printf 'nemesis\0uninstall\0jmk-autoplay-hud\0' > "$T/parent.cmdline"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1; rm -f "$T/parent.cmdline"
check "reinstall after a real uninstall: before it, STORE and our tmp folder are gone" bash -c "[ ! -e '$(STF)' ] && [ ! -e '$T/data/local/tmp/jmk-autoplay-hud/req' ]"
post; check "  the postinstall makes STORE, installed, ports/ outbox/ and run/ req/ again (exit 0)" bash -c "[ $RC = 0 ] && [ -f '$(STF)/installed' ] && [ -d '$(STF)/ports' ] && [ -d '$(STF)/outbox' ] && [ -d '$T/data/local/tmp/jmk-autoplay-hud/run' ] && [ -d '$T/data/local/tmp/jmk-autoplay-hud/req' ]"
svc; check "  the boot service judges and writes its status and starts mark" bash -c "[ -f '$(STF)/status' ] && grep -q ' 1$' '$T/data/local/tmp/jmk-autoplay-hud/starts'"
car u5; post; fill_store; mkdir -p "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud"; printf 'id=jmk-autoplay-hud\n' > "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud/NEMESIS.data"; printf 'nemesis\0install\0--update\0x.zip\0' > "$T/parent.cmdline"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "update: the day counters, guide and .ports stay (the new service sends them)" bash -c "[ -f '$(STF)/evt/20261210/x' ] && [ -f '$(STF)/guide' ] && [ -f '$T/data/nemesis/jmk-autoplay-hud.ports' ]"
car u6; post; fill_store; : > "$T/pm.log"; printf 'com.mnsoft.navi\n' > "$(HOLDL)"; printf 'nemesis\0uninstall\0jmk-autoplay-hud\0' > "$T/parent.cmdline"; export PM_ENABLE_FAIL=com.mnsoft.navi
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1; unset PM_ENABLE_FAIL
check "real uninstall, an app could not be started again: only the stopped list stays" bash -c "[ \"\$(ls -A '$(STF)')\" = stopped ] && [ \"\$(cat '$(HOLDL)')\" = com.mnsoft.navi ]"
check "  the log names it" grep -q "kept .*stopped (apps that could not be started again)" "$T/data/nemesis/jmk-autoplay-hud.log"
# 0.3.20: nothing is reported as failed in the boot the install ran in (safe mode and the other failed states were reported before the first reboot); the next boot reports
car g1; post; mkdir -p "$T/data/local/tmp/jmk-map-menu/outbox"; export PROFILE_LINE="profile=none (the code could not be read)"; svc   # 0.6.4: safe mode is no failure any more: a code that cannot be read is
check "the code could not be read in the install's own boot: 'reboot' stays, only the next boot can judge (batch audit 12-24 C5; until then failed)" test "$(st state)" = reboot
(export LPS= PROFILE_LINE="profile=p1 parts=a apps=HKMC_GPM libs= knobs=log via=stock"; svc); check "a failed state in the install's own boot (NEMESIS's status gives nothing): state failed" test "$(st state)" = failed
check "  no boot-failed report in that boot" bash -c "! ls '$T'/data/local/tmp/jmk-map-menu/outbox/ | grep -q boot-failed"
check "  the log says why none was sent" grep -q "boot-failed not reported: this is the boot the install ran in" "$T/data/nemesis/jmk-autoplay-hud.log"
echo boot-G2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "the next boot reports it" bash -c "ls '$T'/data/local/tmp/jmk-map-menu/outbox/ | grep -q boot-failed"
# a reason with a backslash or a quote reaches the report writer without them (the writer refuses both)
car g2; post; export LPS=$'wrapper=1 safe=0'
. "$P/scripts/lp-status.sh" >/dev/null 2>&1; REASON='a\b"c'; LP_HEAD=x; TARGETS=" y=z"
check "fail_detail drops a backslash and a quote" test "$(fail_detail)" = "abc | livepatch: x | targets: y=z"
car h6; post; : > "$T/pm.log"; printf 'com.daudio.app.dipo\ncom.mnsoft.navi\ncom.tcc.iap2server\n' > "$(HOLDL)"; export PM_ENABLE_FAIL="com.daudio.app.dipo com.tcc.iap2server"; svc; unset PM_ENABLE_FAIL
check "two packages cannot be started: both stay listed, one per line" bash -c "[ \$(wc -l < '$(HOLDL)') -eq 2 ] && grep -qx com.daudio.app.dipo '$(HOLDL)' && grep -qx com.tcc.iap2server '$(HOLDL)'"
# the service starts the left-over apps even when this package never got as far as its postinstall (no installed mark)
car h7; : > "$T/pm.log"; mkdir -p "$T/data/nemesis/jmk-autoplay-hud"; printf 'com.daudio.app.dipo\n' > "$(HOLDL)"; svc
check "no installed mark: the service still starts the listed app and the list goes" bash -c "grep -q '^pm enable com.daudio.app.dipo' '$T/pm.log' && [ ! -e '$(HOLDL)' ]"
check "  and does nothing else (no status file)" test ! -e "$T/data/nemesis/jmk-autoplay-hud/status"
# 0.3.22: the status says the lane hold with a lead is there (AutoPlay turns the slot's hold on only for a HUD that says so), and the preuninstall ends with sync as its last command, its exit code its own
car l1; post
check "status: lhold=1 (the lane hold with a lead is in this version)" grep -qx "lhold=1" "$T/data/nemesis/jmk-autoplay-hud/status"
check "status: vals=1 still there" grep -qx "vals=1" "$T/data/nemesis/jmk-autoplay-hud/status"
mkdir -p "$WORK/syncbin2"; printf '#!/bin/sh\necho sync >> "$SYNC_EV"\n' > "$WORK/syncbin2/sync"; chmod +x "$WORK/syncbin2/sync"; : > "$WORK/sync2.ev"
(cd "$P" && env_run env SYNC_EV="$WORK/sync2.ev" PATH="$WORK/syncbin2:$PATH" sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1; RCS=$?
check "preuninstall: sync ran once and the exit code is the script's own (0)" test "$RCS" = 0 -a "$(grep -c '^sync$' "$WORK/sync2.ev")" = 1
check "preuninstall: sync is the last command before exit 0 (last two lines of the shipped script)" test "$(tail -n 2 "$P/scripts/preuninstall.sh" | tr '\n' ' ')" = "sync exit 0 "
check "preuninstall: the one exit is the last line (no other way out skips the sync)" test "$(grep -c '^ *exit' "$P/scripts/preuninstall.sh")" = 1
# 1.0.4 (161042): turn_word is always ON (persist.gen5w.hud.word.on=1) regardless of saved config (absent / 0 / 1 / invalid); server kill-switch hud_turn_word (flag_is_off, default ON) turns it off (=0) on explicit =0 or damaged flags; cleared at uninstall
car w; post; mkdir -p "$T/data/local/tmp/jmk-autoplay-hud"; printf 'turn_word=1\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"
echo boot-W > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "word config: turn_word=1 -> word.on=1" test "$(grep '^persist\.gen5w\.hud\.word\.on=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
car x; post; mkdir -p "$T/data/local/tmp/jmk-autoplay-hud"; printf 'turn_word=0\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"
echo boot-X > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "word config: saved turn_word=0 still writes word.on=1 (always on)" test "$(grep '^persist\.gen5w\.hud\.word\.on=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
car y; post; echo boot-Y > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "word config: no config line still writes word.on=1 (always on)" test "$(grep '^persist\.gen5w\.hud\.word\.on=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
mkdir -p "$T/data/nemesis/jmk-updates"; printf '# jmk flags seq=1\nhud_turn_word=0\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-Y2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "word config: server hud_turn_word=0 -> word.on=0" test "$(grep '^persist\.gen5w\.hud\.word\.on=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "0"
printf 'GARBAGE_CORRUPT\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-Y3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "word config: damaged flags -> word.on=0 (flag_is_off D-11)" test "$(grep '^persist\.gen5w\.hud\.word\.on=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "0"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall: the word switch cleared too" bash -c "grep -q 'persist.gen5w.hud.word.on=\$' '$T/props'"
# 0.6.5: the server flags for Leafia's primary step (hud_aastep, hud_aastep36 from the menu's flags file; a test car's own file first) -> two properties
car fa; post; mkdir -p "$T/data/nemesis/jmk-updates"; echo boot-FA > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: no flags file: both properties stay empty (the fix and the straight case on)" bash -c "! grep -q 'persist.gen5w.hud.aastep' '$T/setprop.log'"
printf '# jmk flags seq=7\nhud_aastep=0\nhud_aastep36=0\nother=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-FB > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: hud_aastep=0 -> aastep.off=1, hud_aastep36=0 -> aastep.n36=1" bash -c "grep -q 'persist.gen5w.hud.aastep.off=1' '$T/props' && grep -q 'persist.gen5w.hud.aastep.n36=1' '$T/props'"
check "step flags: the change is in the log's settings line" grep -q "settings:.*persist.gen5w.hud.aastep.off=1" "$T/data/nemesis/jmk-autoplay-hud.log"
printf '# jmk flags seq=1\nhud_aastep=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-FC > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: hud_aastep=1 and no hud_aastep36: both cleared (on)" bash -c "grep -q 'persist.gen5w.hud.aastep.off=\$' '$T/props' && grep -q 'persist.gen5w.hud.aastep.n36=\$' '$T/props'"
printf 'hud_aastep=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-FD > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: the test car's own file comes first" grep -q "persist.gen5w.hud.aastep.off=1" "$T/props"
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"; printf '# jmk flags seq=1\nhud_aastep=x\nhud_aastep36=yes\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-FE > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: a value that is not 0 or 1 is a damaged list: off (audit D-11)" bash -c "grep -qx 'persist.gen5w.hud.aastep.off=1' '$T/props' && grep -qx 'persist.gen5w.hud.aastep.n36=1' '$T/props'"
# 0.6.7 (owner 12-12 "그냥 비우자" / "줄여 봐"): the blank's switch and its wait from boolean flags (the flags file carries name=1|0 only): hud_aablank=0 -> aablank.off=1;
# the first of hud_aablank_wait0 / 500 / 2000 / 3000 that is on -> aablank.ms (none: empty = Out's 1000 ms)
printf '# jmk flags seq=1\nhud_aablank=0\nhud_aablank_wait500=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-G1 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "rule C's passed series ON by default (no hud_rulec flag -> rulec.off cleared, <=31B)" bash -c "! grep -q 'persist.gen5w.hud.rulec.off=1\$' '$T/props'"
check "  setprop shim rejects >31B property name (negative control)" bash -c ". '$WORK/shims'; JMK_HUD_TEST_ROOT='$T' setprop persist.gen5w.hud.rulec.pass.off 1 2>/dev/null && exit 1 || exit 0"
printf 'hud_rulec=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"; echo boot-G1r > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "  hud_rulec=0 (kill switch) -> rulec.off=1" grep -q 'persist.gen5w.hud.rulec.off=1$' "$T/props"
printf 'hud_rulec=1\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"; echo boot-G1s > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "  hud_rulec=1 -> rulec.off cleared (on again) and /data/property file removed" bash -c "grep -q 'persist.gen5w.hud.rulec.off=\$' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rulec.off' ]"
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
check "blank flags: hud_aablank=0 -> aablank.off=1, hud_aablank_wait500=1 -> aablank.ms=500" bash -c "grep -q 'persist.gen5w.hud.aablank.off=1' '$T/props' && grep -q 'persist.gen5w.hud.aablank.ms=500' '$T/props'"
printf '# jmk flags seq=1\nhud_aablank_wait2000=1\nhud_aablank_wait0=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-G2 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "blank flags: wait0 and wait2000 both on: 0 wins (the order 0, 500, 2000, 3000); no hud_aablank: off cleared (on)" bash -c "grep -q 'persist.gen5w.hud.aablank.ms=0\$' '$T/props' && grep -q 'persist.gen5w.hud.aablank.off=\$' '$T/props'"
printf '# jmk flags seq=1\nhud_aablank_wait0=1\n' > "$T/data/nemesis/jmk-updates/flags"; printf 'hud_aablank_wait2000=1\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-G4 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "blank flags: the test car's own file decides first (its 2000 over the menu's 0)" grep -q 'persist.gen5w.hud.aablank.ms=2000' "$T/props"
# audit 12-18 H8: the test car's =0 decides too (as flag_get): its hud_aablank_wait500=0 / hud_ring8=0 are not passed over to the menu's =1
printf '# jmk flags seq=1\nhud_aablank_wait500=1\nhud_ring8=1\n' > "$T/data/nemesis/jmk-updates/flags"; printf 'hud_aablank_wait500=0\nhud_ring8=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-G5 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "H8: the test car's wait500=0 and ring8=0 over the menu's =1: aablank.ms and ring8.on empty" bash -c "[ \"\$(grep '^persist.gen5w.hud.aablank.ms=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.aablank.ms=' ] && ! grep -qx 'persist.gen5w.hud.ring8.on=[0-9]' '$T/props'"
printf 'hud_ring8b=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-G6 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "H8: the test car's file names only another (ring8b=0): it decides that group (ring8.on empty); the blank group is the menu's (500)" bash -c "! grep -qx 'persist.gen5w.hud.ring8.on=[0-9]' '$T/props' && grep -qx 'persist.gen5w.hud.aablank.ms=500' '$T/props'"
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
printf '# jmk flags seq=1\nhud_aablank_wait500=0\nhud_aablank_wait3000=x\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-G3 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "blank flags: a wait flag 0 or not 1: the property empty (Out's 1000 ms)" bash -c "grep -q 'persist.gen5w.hud.aablank.ms=\$' '$T/props'"
printf '# jmk flags seq=1\nhud_aastep=0\nhud_aablank=0\nhud_aablank_wait3000=1\n' > "$T/data/nemesis/jmk-updates/flags"; echo boot-FF > "$T/proc/sys/kernel/random/boot_id"; svc
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall: the step switches cleared too (the blank's two as well) and /data/property files removed" bash -c "grep -q 'persist.gen5w.hud.aastep.off=\$' '$T/props' && grep -q 'persist.gen5w.hud.aablank.off=\$' '$T/props' && grep -q 'persist.gen5w.hud.aablank.ms=\$' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.aastep.off' ] && [ ! -e '$T/data/property/persist.gen5w.hud.rulec.off' ]"
# 0.6.10 (h43): the core server flags -> H41_FLAG_PROPS (11 default-ON kill-switches + 2 opt-in hud_f2nul, hud_rfcomm)
car h41f; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/nemesis/jmk-autoplay-hud"
H41_OFF_PAIRS="hud_dipo_fb:persist.gen5w.hud.dipo.fb.off hud_dipo_c4:persist.gen5w.hud.dipo.c4.off hud_dipo_ur:persist.gen5w.hud.dipo.ur.off hud_dipo_au:persist.gen5w.hud.dipo.au.off hud_owner:persist.gen5w.hud.owner.off hud_restore:persist.gen5w.hud.restore.off hud_aastop:persist.gen5w.hud.aastop.off hud_wver:persist.gen5w.hud.wver.off hud_callkey:persist.gen5w.hud.callkey.off hud_aac:persist.gen5w.hud.aac.off hud_aaready:persist.gen5w.hud.aaready.off"
echo boot-H41-0 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "h41 flags: absent -> all 13 properties stay empty (11 default-ON kill-switches and opt-in hud_f2nul/hud_rfcomm OFF)" bash -c "for p in persist.gen5w.hud.dipo.fb.off persist.gen5w.hud.dipo.c4.off persist.gen5w.hud.dipo.ur.off persist.gen5w.hud.dipo.au.off persist.gen5w.hud.f2nul.on persist.gen5w.hud.owner.off persist.gen5w.hud.restore.off persist.gen5w.hud.aastop.off persist.gen5w.hud.rfcomm.on persist.gen5w.hud.wver.off persist.gen5w.hud.callkey.off persist.gen5w.hud.aac.off persist.gen5w.hud.aaready.off; do grep -q \"^\$p=1\$\" '$T/props' && exit 1; done; exit 0"
# set all 11 kill-switches=0 and opt-ins=0 in FLAGS
printf '# jmk flags seq=7\nhud_dipo_fb=0\nhud_dipo_c4=0\nhud_dipo_ur=0\nhud_dipo_au=0\nhud_f2nul=0\nhud_owner=0\nhud_restore=0\nhud_aastop=0\nhud_rfcomm=0\nhud_wver=0\nhud_callkey=0\nhud_aac=0\nhud_aaready=0\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-1 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
for pair in $H41_OFF_PAIRS; do
    fn=${pair%%:*}; pn=${pair#*:}
    check "h41 flags: $fn=0 -> $pn=1" bash -c "grep -qx '$pn=1' '$T/props' && [ -f '$T/data/property/$pn' ]"
done
check "h41 flags: hud_f2nul=0/hud_rfcomm=0 -> opt-in props stay empty" bash -c "! grep -qx 'persist.gen5w.hud.f2nul.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2nul.on' ] && ! grep -qx 'persist.gen5w.hud.rfcomm.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rfcomm.on' ]"
# set all 11 kill-switches=1 (clears *.off and removes /data/property) and opt-ins=1 (ON)
printf '# jmk flags seq=7\nhud_dipo_fb=1\nhud_dipo_c4=1\nhud_dipo_ur=1\nhud_dipo_au=1\nhud_f2nul=1\nhud_owner=1\nhud_restore=1\nhud_aastop=1\nhud_rfcomm=1\nhud_wver=1\nhud_callkey=1\nhud_aac=1\nhud_aaready=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-2 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
for pair in $H41_OFF_PAIRS; do
    fn=${pair%%:*}; pn=${pair#*:}
    check "h41 flags: $fn=1 -> $pn cleared and /data/property removed" bash -c "grep -qx '$pn=' '$T/props' && [ ! -e '$T/data/property/$pn' ]"
done
check "h41 flags: hud_f2nul=1/hud_rfcomm=1 -> opt-in props=1" bash -c "grep -qx 'persist.gen5w.hud.f2nul.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.f2nul.on' ] && grep -qx 'persist.gen5w.hud.rfcomm.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.rfcomm.on' ]"
# absent from both files clears opt-ins back to default OFF and removes /data/property
printf '# jmk flags seq=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-3 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "h41 flags: opt-ins absent -> cleared and /data/property removed" bash -c "grep -qx 'persist.gen5w.hud.f2nul.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2nul.on' ] && grep -qx 'persist.gen5w.hud.rfcomm.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rfcomm.on' ]"
# set all 7 kill-switches=0 then absent -> cleared and /data/property removed
printf '# jmk flags seq=1\nhud_dipo_fb=0\nhud_dipo_c4=0\nhud_dipo_ur=0\nhud_dipo_au=0\nhud_owner=0\nhud_restore=0\nhud_aastop=0\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-4 > "$T/proc/sys/kernel/random/boot_id"; svc
rm -f "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-5 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: absent after =0 clears all 7 kill-switches and removes /data/property files" bash -c "for p in persist.gen5w.hud.dipo.fb.off persist.gen5w.hud.dipo.c4.off persist.gen5w.hud.dipo.ur.off persist.gen5w.hud.dipo.au.off persist.gen5w.hud.owner.off persist.gen5w.hud.restore.off persist.gen5w.hud.aastop.off; do grep -qx \"\$p=\" '$T/props' && [ ! -e '$T/data/property/'\"\$p\" ] || exit 1; done"
# next batch: on as shipped; no value = on, 0 or a damaged flags file = off: tools/flag-off.sh, the one reader. First its table (sh, and the car's shell mksh when it is here), then
# the settings service with each switch that uses it. A new switch that ships ON: one more word in NB_FLAGS.
NB_FLAGS="hud_aaready:persist.gen5w.hud.aaready.off"
NBF=$T/data/nemesis/jmk-updates/flags; NBO=$T/data/nemesis/jmk-autoplay-hud/flags-override; NBH='# jmk flags seq=2026122303\n'
rm -rf "$NBF" "$NBO"
NB_SHELLS=sh; if command -v mksh > /dev/null 2>&1; then NB_SHELLS="sh mksh"; else echo "skip  flag_is_off in mksh (not installed)"; fi
fo() {   # fo <on|off> <what> <the menu's flags, printf form; "" = no file> [flags-override, the same]
    local shl got
    rm -rf "$NBF" "$NBO"
    case "$3" in '') ;; EMPTY) : > "$NBF" ;; DIR) mkdir "$NBF" ;; LINK) ln -s "$T/nowhere" "$NBF" ;; *) printf "$3" > "$NBF" ;; esac
    case "$4" in '') ;; EMPTY) : > "$NBO" ;; DIR) mkdir "$NBO" ;; *) printf "$4" > "$NBO" ;; esac
    for shl in $NB_SHELLS; do
        got=$(R="$T" $shl -c '. "$1"; if flag_is_off hud_x; then echo off; else echo on; fi' x "$P/tools/flag-off.sh" 2>&1)
        check "flag_is_off ($shl): $2 -> $1" test "$got" = "$1"
    done
}
fo on  "no file" ""
fo on  "a broken link (no file)" LINK
fo on  "the header alone (a list without flags)" "$NBH"
fo on  "not named" "${NBH}hud_a=0\nhud_z=1\n"
fo on  "=1" "${NBH}hud_a=0\nhud_x=1\nhud_z=0\n"
fo on  "only longer and shorter names are 0" "${NBH}hud=0\nhud_x2=0\nxhud_x=0\n"
fo on  "a comment line between" "${NBH}# note: x\nhud_x=1\n"
fo off "=0" "${NBH}hud_a=1\nhud_x=0\nhud_z=1\n"
fo off "=0 as the last line, cut before its end" "${NBH}hud_x=0"
fo off "0 bytes" EMPTY
fo off "a folder" DIR
fo off "no header" "hud_x=1\n"
fo off "header without a number" "# jmk flags seq=\nhud_x=1\n"
fo off "header with a word" "# jmk flags seq=12a\nhud_x=1\n"
fo off "header cut" "# jmk fla"
fo off "header without its end" "# jmk flags seq=2026"
fo off "the params header" "# jmk params seq=2026122303\nhud_x=1\n"
fo off "a value that is no 0 or 1" "${NBH}hud_x=2\n"
fo off "an empty value" "${NBH}hud_x=\n"
fo off "two values" "${NBH}hud_x=1=1\n"
fo off "a carriage return" "${NBH}hud_x=1\r\n"
fo off "cut inside our name" "${NBH}hud_a=1\nhud_"
fo off "cut after our name" "${NBH}hud_a=1\nhud_x"
fo off "cut after =" "${NBH}hud_a=1\nhud_x="
fo off "cut before the line end" "${NBH}hud_a=1\nhud_x=1"
fo off "our line is good, a later one is cut" "${NBH}hud_x=1\nhud_z"
fo off "our line is good, an earlier one is broken" "${NBH}hud_a\nhud_x=1\n"
fo on  "an empty line says nothing, as for Java (batch audit 12-24 #8)" "${NBH}\nhud_x=1\n\n"
fo off "  nor does it hide a 0" "${NBH}\n\nhud_x=0\n\n"
fo off "zero bytes in the place of the text" '\0\0\0\0\0\0\0\0'
fo on  "the test car's own 1 (no header there) beats the menu's 0" "${NBH}hud_x=0\n" "hud_x=1\n"
fo off "the test car's own 0 beats the menu's 1" "${NBH}hud_x=1\n" "hud_x=0\n"
fo off "the test car's file names others: the menu's 0" "${NBH}hud_x=0\n" "hud_a=1\n"
fo on  "the test car's own 1 beats a damaged menu file" EMPTY "hud_x=1\n"
fo off "the test car's file names others, the menu's is damaged" EMPTY "hud_a=1\n"
fo off "the test car's file is damaged" "${NBH}hud_x=1\n" "hud_x"
fo off "the test car's file is empty" "${NBH}hud_x=1\n" EMPTY
# flag_word: the same files, three answers (hud_nport): a damaged file is passed over, only a good one's 0 is a 0
fw() {   # fw <0|1|x> <what> <the menu's flags> [flags-override]
    local shl got
    rm -rf "$NBF" "$NBO"
    case "$3" in '') ;; EMPTY) : > "$NBF" ;; DIR) mkdir "$NBF" ;; *) printf "$3" > "$NBF" ;; esac
    case "$4" in '') ;; EMPTY) : > "$NBO" ;; *) printf "$4" > "$NBO" ;; esac
    for shl in $NB_SHELLS; do got=$(R="$T" $shl -c '. "$1"; flag_word hud_x; echo "$FLAG_WORD"' x "$P/tools/flag-off.sh" 2>&1); check "flag_word ($shl): $2 -> $1" test "$got" = "$1"; done
}
fw 1 "no file" ""; fw 1 "a good list that does not name it" "${NBH}hud_a=0\n"; fw 0 "0" "${NBH}hud_x=0\n"; fw 1 "1" "${NBH}hud_x=1\n"
fw x "an empty file" EMPTY; fw x "a folder" DIR; fw x "a 0 without the first line" "hud_x=0\n"; fw x "a 0 in a list that is cut later" "${NBH}hud_x=0\nhud_"
fw 0 "the test car's file is damaged, the menu's says 0" "${NBH}hud_x=0\n" EMPTY; fw x "the test car's file is damaged, the menu's names nothing" "$NBH" "x y"; fw 0 "the test car's own 0, the menu's is damaged" EMPTY "hud_x=0\n"
fw x "the test car's file names others, the menu's is damaged" EMPTY "hud_a=1\n"
fo off "the test car's file is a folder" "${NBH}hud_x=1\n" DIR
rm -rf "$NBF" "$NBO"; printf "${NBH}hud_x=1\n" > "$NBF"; chmod 000 "$NBF"
if [ -r "$NBF" ]; then echo "skip  a file without permission (root)"; else check "flag_is_off: no permission on the file -> off" test "$(R="$T" sh -c '. "$1"; if flag_is_off hud_x; then echo off; else echo on; fi' x "$P/tools/flag-off.sh")" = off; fi
chmod 644 "$NBF"; rm -f "$NBF"
nb_all() {   # nb_all <what> <1 = off expected, empty = on expected>
    local pair fn pn
    for pair in $NB_FLAGS; do
        fn=${pair%%:*}; pn=${pair#*:}
        if [ -n "$2" ]; then check "next batch flags: $fn, $1 -> off" grep -qx "$pn=1" "$T/props"
        else check "next batch flags: $fn, $1 -> on" bash -c "! grep -qx '$pn=1' '$T/props' && [ ! -e '$T/data/property/$pn' ]"; fi
    done
}
nb() { echo "boot-NB-$1" > "$T/proc/sys/kernel/random/boot_id"; svc; nb_all "$1" "$2"; }
nb_lines() { local pair; printf "$NBH"; for pair in $NB_FLAGS; do printf "${pair%%:*}$1"; done; }   # nb_lines <the rest of each line>
nb "no flags file" ""
nb_lines '=0\n' > "$NBF"; nb "=0" 1
nb_lines '=1\n' > "$NBF"; nb "=1" ""
: > "$NBF"; nb "an empty file" 1
printf "$NBH" > "$NBF"; nb "not named" ""
# the running service: apply_config every 5 s without force. A flags file that breaks or heals must move the signature
cat > "$WORK/nb-run.sh" <<'NBE'
. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-settings.sh"
F=$R/data/nemesis/jmk-updates/flags; H='# jmk flags seq=2026122303'
say() { apply_config p1 > /dev/null 2>&1; a=$CONF_SIG; apply_config p1 > /dev/null 2>&1; [ "$a" = "$CONF_SIG" ] || echo "$1 signature-moves"; echo "$1 $(getprop persist.gen5w.hud.aaready.off)"; }
rm -rf "$F"; say absent; mkdir "$F"; say folder; rmdir "$F"; say absent2
echo "$H" > "$F"; say healthy; : > "$F"; say empty; echo "$H" > "$F"; say healed
[ -n "$ROOTRUN" ] || { chmod 000 "$F"; say unreadable; chmod 644 "$F"; say readable; }
printf '%s\nother' "$H" > "$F"; say cut; printf '%s\nother=1\n' "$H" > "$F"; say whole
printf '%s\nhud_aaready=1' "$H" > "$F"; say cut-at-the-end; printf '%s\nhud_aaready=1\n' "$H" > "$F"; say whole2; printf '%s\nhud_aaready=1\nother=2\n' "$H" > "$F"; say other-broken; printf '%s\nhud_aaready=1\n' "$H" > "$F"; say whole3
printf 'hud_aaready=1\n' > "$F"; say no-header; rm -f "$F"; say gone
O=$R/data/nemesis/jmk-autoplay-hud/flags-override; echo other=1 > "$O"; say override; : > "$O"; say override-empty; echo other=1 > "$O"; say override-back; rm -f "$O"; say override-gone
NBE
NBR=$(ROOTRUN=$([ "$(id -u)" = 0 ] && echo 1) JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" JMK_HUD_PKG="$P" PKG="$P" sh "$WORK/nb-run.sh" 2>/dev/null | tr '\n' ';')
check "next batch flags: the running service follows a flags file that breaks and heals ($NBR)" test "$(echo "$NBR" | sed 's/unreadable 1;readable ;//')" = "absent ;folder 1;absent2 ;healthy ;empty 1;healed ;cut 1;whole ;cut-at-the-end 1;whole2 ;other-broken 1;whole3 ;no-header 1;gone ;override ;override-empty 1;override-back ;override-gone ;"
check "next batch flags: a package without tools/flag-off.sh: off" bash -c "mkdir -p '$WORK/nofl' && cp -R '$P/.' '$WORK/nofl/' && rm -f '$WORK/nofl/tools/flag-off.sh' && [ \"\$(PKG='$WORK/nofl' JMK_HUD_TEST_ROOT='$T' JMK_LR_SHIMS='$WORK/shims' sh -c '. \"\$PKG/scripts/lp-common.sh\"; . \"\$PKG/scripts/lp-settings.sh\"; flag_is_off hud_x && echo off')\" = off ]"
rm -rf "$NBF" "$NBO"
# flags-override beats FLAGS in both directions (enabling off-switch / opt-in, and clearing them)
printf '# jmk flags seq=1\nhud_dipo_fb=1\nhud_dipo_c4=0\nhud_dipo_ur=0\nhud_dipo_au=0\nhud_f2nul=0\nhud_owner=1\nhud_restore=0\nhud_aastop=0\n' > "$T/data/nemesis/jmk-updates/flags"
printf 'hud_dipo_fb=0\nhud_dipo_c4=1\nhud_dipo_ur=1\nhud_dipo_au=1\nhud_f2nul=1\nhud_owner=0\nhud_restore=1\nhud_aastop=1\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-H41-6 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: flags-override beats FLAGS (sets fb/owner off and f2nul on; keeps c4/ur/au/restore/aastop cleared)" bash -c "grep -qx 'persist.gen5w.hud.dipo.fb.off=1' '$T/props' && grep -qx 'persist.gen5w.hud.owner.off=1' '$T/props' && grep -qx 'persist.gen5w.hud.f2nul.on=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.dipo.c4.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.dipo.ur.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.dipo.au.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.restore.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.aastop.off=1' '$T/props'"
# flags-override clears hud_f2nul even when FLAGS has hud_f2nul=1
printf '# jmk flags seq=1\nhud_f2nul=1\n' > "$T/data/nemesis/jmk-updates/flags"
printf 'hud_f2nul=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-H41-7 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: flags-override hud_f2nul=0 beats FLAGS hud_f2nul=1 and removes /data/property" bash -c "grep -qx 'persist.gen5w.hud.f2nul.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2nul.on' ]"
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
# invalid values treated as absent (default)
printf '# jmk flags seq=1\nhud_dipo_fb=x\nhud_f2nul=yes\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-8 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: a value that is not 0 or 1 is a damaged list: what ships on is off (audit D-11), what ships off stays off" bash -c "grep -qx 'persist.gen5w.hud.dipo.fb.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.f2nul.on=1' '$T/props'"
# apply_config signature ($sig) detects live changes in FLAGS without force (5s loop)
rm -f "$T/data/nemesis/jmk-updates/flags" "$T/data/nemesis/jmk-autoplay-hud/flags-override"
check "h41 flags: apply_config without force detects FLAGS edits via sig (set and clear)" bash -c "
    JMK_HUD_TEST_ROOT='$T' JMK_LR_SHIMS='$WORK/shims' JMK_HUD_PKG='$P' PKG='$P' sh -c '
        . \"\$JMK_HUD_PKG/scripts/lp-common.sh\"
        . \"\$JMK_HUD_PKG/scripts/lp-settings.sh\"
        apply_config p1
        printf \"# jmk flags seq=1\nhud_dipo_ur=0\nhud_f2nul=1\n\" > \"\$FLAGS\"
        apply_config p1
        [ \"\$(getprop persist.gen5w.hud.dipo.ur.off)\" = 1 ] || exit 1
        [ \"\$(getprop persist.gen5w.hud.f2nul.on)\" = 1 ] || exit 2
        printf \"# jmk flags seq=2\n\" > \"\$FLAGS\"
        apply_config p1
        [ -z \"\$(getprop persist.gen5w.hud.dipo.ur.off)\" ] && [ ! -e \"\$R/data/property/persist.gen5w.hud.dipo.ur.off\" ] || exit 3
        [ -z \"\$(getprop persist.gen5w.hud.f2nul.on)\" ] && [ ! -e \"\$R/data/property/persist.gen5w.hud.f2nul.on\" ] || exit 4
    '
"
# unbridged local H41_PROPS stay untouched by apply_config; all H41_PROPS cleared on real uninstall
( . "$WORK/shims"; JMK_HUD_TEST_ROOT="$T" setprop persist.gen5w.hud.distkm.off 1 )
printf '# jmk flags seq=1\nhud_dipo_fb=0\nhud_f2nul=1\nhud_aastop=0\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-9 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: unbridged local switch (distkm.off) stays untouched by apply_config" grep -qx 'persist.gen5w.hud.distkm.off=1' "$T/props"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "h41 flags: preuninstall clears all h41 switches and removes /data/property files" bash -c "for p in persist.gen5w.hud.distkm.off persist.gen5w.hud.dipo.fb.off persist.gen5w.hud.f2nul.on persist.gen5w.hud.aastop.off; do grep -qx \"\$p=\" '$T/props' && [ ! -e '$T/data/property/'\"\$p\" ] || exit 1; done"
# 0.7.1: hud_grade / hud_cpring (default-ON kill-switches): absent -> empty, =0 -> *.off=1, =1 / absent again -> cleared, flags-override first, preuninstall clears
car t071; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/nemesis/jmk-autoplay-hud"
echo boot-T071-0 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "0.7.1 flags: absent -> grade.off / cpring.off stay empty" bash -c "! grep -qx 'persist.gen5w.hud.grade.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.cpring.off=1' '$T/props'"
check "0.7.1 flags: absent -> toll.off empty, rarea.on empty (183 opt-in), short.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.toll.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.rarea.on=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.short.on=1' '$T/props'"
check "0.7.1 late flags: absent -> cpd0.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.cpd0.on=1' '$T/props'"
check "0.7.1 late flags: absent -> reclr.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.reclr.on=1' '$T/props'"
check "0.7.1 late flags: absent -> kpdist.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.kpdist.on=1' '$T/props'"
check "0.7.1 flags: absent -> aafac.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.aafac.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.aafac.on' ]"
check "0.7.1 flags: absent -> v040facts.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.v040facts.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.v040facts.on' ]"
check "0.7.1 flags: absent -> ring8.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.ring8.on=[0-9]' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.ring8.on' ]"
check "0.7.1 flags: absent -> f2ka.on empty (the 0xF2 keepalive is opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.f2ka.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2ka.on' ]"
check "0.7.1 flags: absent -> slot3.on empty (the third picture is opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.slot3.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.slot3.on' ]"
check "0.7.1 flags: absent -> dist2.on empty (the next distance is opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.dist2.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.dist2.on' ]"
check "0.7.1 late flags: absent -> relhud.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.relhud.on=1' '$T/props'"
check "0.7.1 late flags: absent -> rgtrace.off empty (kill switch, the trace on)" bash -c "! grep -qx 'persist.gen5w.hud.rgtrace.off=1' '$T/props'"
check "0.7.1 late flags: absent -> lfrpl.off empty (kill switch, Leafia's replay mark read)" bash -c "! grep -qx 'persist.gen5w.hud.lfrpl.off=1' '$T/props'"
check "0.7.1 flags: absent -> sstrace.off empty (kill switch, the stock frame trace on)" bash -c "! grep -qx 'persist.gen5w.hud.sstrace.off=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.sstrace.off' ]"
check "0.7.1 flags: absent -> aape14.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.aape14.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.aape14.on' ]"
check "0.7.1 flags: absent -> side.on empty (opt-in)" bash -c "! grep -qx 'persist.gen5w.hud.side.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.side.on' ]"
check "next batch flags: absent -> kkblue.off and slhold empty (both on as shipped)" bash -c "! grep -q 'persist.gen5w.hud.kkblue.off=1' '$T/props' && ! grep -q 'persist.gen5w.hud.slhold=[0-9]' '$T/props'"
check "6y.4 flags: absent -> slnear and slnearx empty (StockLanes' 500 m and 1,000 m)" bash -c "! grep -qx 'persist.gen5w.hud.slnear=[0-9]*' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.slnear' ] && ! grep -qx 'persist.gen5w.hud.slnearx=[0-9]*' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.slnearx' ]"
check "0.8.1 6y.4 flags: absent -> slfar and slfarx empty (StockLanes' 300 m and 1,000 m)" bash -c "! grep -qx 'persist.gen5w.hud.slfar=[0-9]*' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.slfar' ] && ! grep -qx 'persist.gen5w.hud.slfarx=[0-9]*' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.slfarx' ]"
check "0.8.1 6y.4 dist flags: absent -> sldist.off, sldsame, sldpass, sldkm empty (StockLanes' on, 40 / 70 / 150 m)" bash -c "for k in sldist.off sldsame sldpass sldkm; do grep -qx \"persist.gen5w.hud.\$k=[0-9]*\" '$T/props' && exit 1; [ -e \"$T/data/property/persist.gen5w.hud.\$k\" ] && exit 1; done; exit 0"
printf '# jmk flags seq=1\nhud_grade=0
hud_cpring=0
hud_toll=0
hud_rarea=1
hud_restore=1
hud_short=1
hud_cpd0=1
hud_reclr=1
hud_kpdist=1
hud_aafac=1
hud_ring8c=1
hud_ring8b=1
hud_f2ka=1
hud_slot3=1
hud_dist2=1
hud_relhud=1
hud_rgtrace=0
hud_lfrpl=0
hud_side=1
hud_kkblue=0
hud_slhold=0
hud_slhold_turn=0
hud_aapair=0
hud_aaarr=0
hud_cplanes=0
hud_cpwait=0
hud_ringdir=0
hud_slpaint=0
hud_slagain=0
hud_effcheck=0
hud_sstrace=0
hud_aape14=1
hud_v040facts=1
hud_slnearx1500=1
hud_slnear700=1
hud_slnear300=1
hud_slnearx700=1
hud_slfarx1500=1
hud_slfar500=1
hud_slfar200=1
hud_slfarx700=1
hud_sldist=0
hud_lane_dist=0
hud_sldsame50=1
hud_sldsame20=1
hud_sldpass50=1
hud_sldpass80=1
hud_sldkm100=1
hud_sldkm200=1
' > "$T/data/nemesis/jmk-updates/flags"
echo boot-T071-1 > "$T/proc/sys/kernel/random/boot_id"; svc
check "0.7.1 flags: hud_grade=0 -> grade.off=1" bash -c "grep -qx 'persist.gen5w.hud.grade.off=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.grade.off' ]"
check "0.7.1 flags: hud_cpring=0 -> cpring.off=1" bash -c "grep -qx 'persist.gen5w.hud.cpring.off=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.cpring.off' ]"
check "0.7.1 flags: hud_short=1 -> short.on=1" bash -c "grep -qx 'persist.gen5w.hud.short.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.short.on' ]"
check "0.7.1 late flags: hud_cpd0=1 -> cpd0.on=1" bash -c "grep -qx 'persist.gen5w.hud.cpd0.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.cpd0.on' ]"
check "0.7.1 late flags: hud_reclr=1 -> reclr.on=1" bash -c "grep -qx 'persist.gen5w.hud.reclr.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.reclr.on' ]"
check "0.7.1 late flags: hud_kpdist=1 -> kpdist.on=1" bash -c "grep -qx 'persist.gen5w.hud.kpdist.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.kpdist.on' ]"
check "0.7.1 flags: hud_v040facts=1 -> v040facts.on=1" bash -c "grep -qx 'persist.gen5w.hud.v040facts.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.v040facts.on' ]"
check "0.7.1 flags: hud_aafac=1 -> aafac.on=1" bash -c "grep -qx 'persist.gen5w.hud.aafac.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.aafac.on' ]"
check "0.7.1 flags: hud_ring8b=1 and hud_ring8c=1 -> ring8.on=2 (b before c, whatever the line order)" bash -c "grep -qx 'persist.gen5w.hud.ring8.on=2' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.ring8.on' ]"
check "0.7.1 flags: hud_f2ka=1 -> f2ka.on=1" bash -c "grep -qx 'persist.gen5w.hud.f2ka.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.f2ka.on' ]"
check "0.7.1 flags: hud_slot3=1 -> slot3.on=1" bash -c "grep -qx 'persist.gen5w.hud.slot3.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.slot3.on' ]"
check "0.7.1 flags: hud_dist2=1 -> dist2.on=1" bash -c "grep -qx 'persist.gen5w.hud.dist2.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.dist2.on' ]"
check "0.7.1 late flags: hud_relhud=1 -> relhud.on=1" bash -c "grep -qx 'persist.gen5w.hud.relhud.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.relhud.on' ]"
check "0.7.1 late flags: hud_rgtrace=0 -> rgtrace.off=1" bash -c "grep -qx 'persist.gen5w.hud.rgtrace.off=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.rgtrace.off' ]"
check "0.7.1 late flags: hud_lfrpl=0 -> lfrpl.off=1" bash -c "grep -qx 'persist.gen5w.hud.lfrpl.off=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.lfrpl.off' ]"
check "0.7.1 flags: hud_sstrace=0 -> sstrace.off=1" bash -c "grep -qx 'persist.gen5w.hud.sstrace.off=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.sstrace.off' ]"
check "0.7.1 flags: hud_aape14=1 -> aape14.on=1" bash -c "grep -qx 'persist.gen5w.hud.aape14.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.aape14.on' ]"
check "6y.4 flags: hud_slnearx700=1 and hud_slnearx1500=1 -> slnearx=700 (700 before 1500); hud_slnear* is not read as hud_slnearx" bash -c "grep -qx 'persist.gen5w.hud.slnearx=700' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.slnearx' ]"
check "6y.4 flags: hud_slnear300=1 and hud_slnear700=1 -> slnear=300 (300 before 700, whatever the line order)" bash -c "grep -qx 'persist.gen5w.hud.slnear=300' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.slnear' ]"
check "0.8.5: the flags hud_slfar200 .. hud_slfarx1500 are read no more (the signed params hud_slfar / hud_slfarx say it)" bash -c "! grep -q '^persist.gen5w.hud.slfarx*=[0-9]' '$T/props'"
check "0.8.1 6y.4 flags: slnear / slnearx are not read as slfar / slfarx (300 and 700 stay theirs)" bash -c "grep -qx 'persist.gen5w.hud.slnear=300' '$T/props' && ! grep -qx 'persist.gen5w.hud.slfar=300' '$T/props'"
check "0.8.1 6y.4 dist flags: hud_sldist=0 -> sldist.off=1" bash -c "grep -qx 'persist.gen5w.hud.sldist.off=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.sldist.off' ]"
check "0.8.1 6y.4 dist flags: several on take the most careful: hud_sldsame20 + 50 -> sldsame=20 (the smallest); hud_sldpass50 + 80 -> sldpass=80 (the largest); hud_sldkm100 + 200 -> sldkm=200 (the largest)" bash -c "grep -qx 'persist.gen5w.hud.sldsame=20' '$T/props' && grep -qx 'persist.gen5w.hud.sldpass=80' '$T/props' && grep -qx 'persist.gen5w.hud.sldkm=200' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.sldkm' ]"
check "0.7.1 flags: hud_side=1 -> side.on=1" bash -c "grep -qx 'persist.gen5w.hud.side.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.side.on' ]"
check "next batch flags: hud_kkblue=0 -> kkblue.off=1; hud_slhold=0 -> slhold=0;0; hud_slhold_turn=0 -> slhturn.off=1; hud_lane_dist=0 -> ldist.off=1" bash -c "grep -qx 'persist.gen5w.hud.kkblue.off=1' '$T/props' && grep -qx 'persist.gen5w.hud.slhold=0;0' '$T/props' && grep -qx 'persist.gen5w.hud.slhturn.off=1' '$T/props' && grep -qx 'persist.gen5w.hud.ldist.off=1' '$T/props'"
check "porter 4.9 flag: hud_effcheck=0 -> effchk.off=1" bash -c "grep -qx 'persist.gen5w.hud.effchk.off=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.effchk.off' ]"
check "0.7.1 flags: hud_toll=0 -> toll.off=1" bash -c "grep -qx 'persist.gen5w.hud.toll.off=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.toll.off' ]"
check "0.7.1 flags: hud_rarea=1 -> rarea.on=1 (hud_restore=1 is not read as hud_rarea)" bash -c "grep -qx 'persist.gen5w.hud.rarea.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.rarea.on' ] && ! grep -qx 'persist.gen5w.hud.restore.off=1' '$T/props'"
printf 'hud_grade=1
hud_ring8=1
hud_side=0
hud_kkblue=1
hud_effcheck=1
hud_slhold=1
hud_slhold_turn=1
hud_lane_dist=1
hud_slnear1000=1
hud_slnearx2000=1
hud_sldist=1
hud_sldsame30=1
' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-T071-2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "6y.4 flags: the test car's own hud_slnear1000=1 beats the menu's 300 -> slnear=1000; its hud_slnearx2000=1 -> slnearx=2000" bash -c "[ \"\$(grep '^persist.gen5w.hud.slnear=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.slnear=1000' ] && [ \"\$(grep '^persist.gen5w.hud.slnearx=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.slnearx=2000' ]"
check "0.8.1 6y.4 dist flags: the test car's own hud_sldist=1 beats the menu's 0 -> sldist.off cleared; its hud_sldsame30=1 -> sldsame=30" bash -c "[ \"\$(grep '^persist.gen5w.hud.sldist.off=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.sldist.off=' ] && [ ! -e '$T/data/property/persist.gen5w.hud.sldist.off' ] && [ \"\$(grep '^persist.gen5w.hud.sldsame=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.sldsame=30' ]"
check "0.7.1 flags: flags-override hud_grade=1 beats FLAGS hud_grade=0 (cleared); cpring.off stays" bash -c "grep -qx 'persist.gen5w.hud.grade.off=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.grade.off' ] && grep -qx 'persist.gen5w.hud.cpring.off=1' '$T/props'"
check "0.7.1 flags: the test car's own hud_ring8=1 beats the menu's ring8b -> ring8.on=1" bash -c "[ \"\$(grep '^persist.gen5w.hud.ring8.on=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.ring8.on=1' ]"
check "0.7.1 flags: the test car's own hud_side=0 beats the menu's hud_side=1 -> side.on cleared" bash -c "[ \"\$(grep '^persist.gen5w.hud.side.on=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.side.on=' ] && [ ! -e '$T/data/property/persist.gen5w.hud.side.on' ]"
check "next batch flags: the test car's own =1 beats the menu's =0 -> kkblue.off, slhold, slhturn.off and ldist.off cleared (on)" bash -c "[ \"\$(grep '^persist.gen5w.hud.kkblue.off=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.kkblue.off=' ] && [ \"\$(grep '^persist.gen5w.hud.slhold=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.slhold=' ] && [ \"\$(grep '^persist.gen5w.hud.slhturn.off=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.slhturn.off=' ] && [ \"\$(grep '^persist.gen5w.hud.ldist.off=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.ldist.off=' ]"
check "porter 4.9 flag: override hud_effcheck=1 clears effchk.off" bash -c "[ \"\$(grep '^persist.gen5w.hud.effchk.off=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.effchk.off=' ] && [ ! -e '$T/data/property/persist.gen5w.hud.effchk.off' ]"
printf 'hud_grade=1
hud_ring8=1
' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-T071-3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "0.7.1 flags: the override line gone -> the menu's hud_side=1 sets side.on=1 again" bash -c "[ \"\$(grep '^persist.gen5w.hud.side.on=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.side.on=1' ]"
check "next batch flags: the override gone -> the menu's =0 turns both off again" bash -c "[ \"\$(grep '^persist.gen5w.hud.kkblue.off=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.kkblue.off=1' ] && [ \"\$(grep '^persist.gen5w.hud.slhold=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.slhold=0;0' ]"
check "0.8.5 / 1.0.1 flags: the seven display switches at 0 -> each .off=1" bash -c "for k in aapair.off aaarr.off cplanes.off cpwait.off ringdir.off slpaint.off slagain.off ldist.off; do grep -qx \"persist.gen5w.hud.\$k=1\" '$T/props' || exit 1; done"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "0.7.1 flags: preuninstall clears cpring.off and removes its /data/property file" bash -c "grep -qx 'persist.gen5w.hud.cpring.off=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.cpring.off' ]"
check "0.7.1 flags: preuninstall clears v040facts.on" bash -c "grep -qx 'persist.gen5w.hud.v040facts.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.v040facts.on' ]"
check "0.7.1 flags: preuninstall clears aafac.on" bash -c "grep -qx 'persist.gen5w.hud.aafac.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.aafac.on' ]"
check "0.7.1 flags: preuninstall clears sstrace.off" bash -c "grep -qx 'persist.gen5w.hud.sstrace.off=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.sstrace.off' ]"
check "0.7.1 flags: preuninstall clears aape14.on" bash -c "grep -qx 'persist.gen5w.hud.aape14.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.aape14.on' ]"
check "6y.4 flags: preuninstall clears slnear and slnearx" bash -c "[ \"\$(grep '^persist.gen5w.hud.slnear=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.slnear=' ] && [ ! -e '$T/data/property/persist.gen5w.hud.slnear' ] && [ \"\$(grep '^persist.gen5w.hud.slnearx=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.slnearx=' ] && [ ! -e '$T/data/property/persist.gen5w.hud.slnearx' ]"
check "0.8.1 6y.4 dist flags: preuninstall clears sldsame, sldpass and sldkm" bash -c "for k in sldsame sldpass sldkm; do [ \"\$(grep \"^persist.gen5w.hud.\$k=\" '$T/props' | tail -n 1)\" = \"persist.gen5w.hud.\$k=\" ] || exit 1; [ -e \"$T/data/property/persist.gen5w.hud.\$k\" ] && exit 1; done; exit 0"
check "0.7.1 flags: preuninstall clears side.on" bash -c "[ \"\$(grep '^persist.gen5w.hud.side.on=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.side.on=' ] && [ ! -e '$T/data/property/persist.gen5w.hud.side.on' ]"
check "0.8.5 / 1.0.1 flags: preuninstall clears the seven display switches" bash -c "for k in aapair.off aaarr.off cplanes.off cpwait.off ringdir.off slpaint.off slagain.off ldist.off; do [ \"\$(grep \"^persist.gen5w.hud.\$k=\" '$T/props' | tail -n 1)\" = \"persist.gen5w.hud.\$k=\" ] && [ ! -e \"$T/data/property/persist.gen5w.hud.\$k\" ] || exit 1; done"
check "next batch flags: preuninstall clears kkblue.off, slhold, slhturn.off and ldist.off" bash -c "for k in kkblue.off slhold slhturn.off ldist.off; do [ \"\$(grep \"^persist.gen5w.hud.\$k=\" '$T/props' | tail -n 1)\" = \"persist.gen5w.hud.\$k=\" ] && [ ! -e \"$T/data/property/persist.gen5w.hud.\$k\" ] || exit 1; done"
check "0.7.1 flags: preuninstall clears ring8.on" bash -c "[ \"\$(grep '^persist.gen5w.hud.ring8.on=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.ring8.on=' ] && [ ! -e '$T/data/property/persist.gen5w.hud.ring8.on' ]"
check "0.7.1 flags: preuninstall clears toll.off, rarea.on and short.on" bash -c "grep -qx 'persist.gen5w.hud.short.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.short.on' ] && grep -qx 'persist.gen5w.hud.toll.off=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.toll.off' ] && grep -qx 'persist.gen5w.hud.rarea.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rarea.on' ]"
check "0.7.1 late flags: preuninstall clears cpd0.on" bash -c "grep -qx 'persist.gen5w.hud.cpd0.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.cpd0.on' ]"
check "0.7.1 late flags: preuninstall clears reclr.on" bash -c "grep -qx 'persist.gen5w.hud.reclr.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.reclr.on' ]"
check "0.7.1 late flags: preuninstall clears kpdist.on" bash -c "grep -qx 'persist.gen5w.hud.kpdist.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.kpdist.on' ]"
check "0.7.1 flags: preuninstall clears toll.off, rarea.on, short.on and f2ka.on" bash -c "grep -qx 'persist.gen5w.hud.f2ka.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2ka.on' ] && grep -qx 'persist.gen5w.hud.short.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.short.on' ] && grep -qx 'persist.gen5w.hud.toll.off=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.toll.off' ] && grep -qx 'persist.gen5w.hud.rarea.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rarea.on' ]"
check "0.7.1 flags: preuninstall clears toll.off, rarea.on, short.on, f2ka.on and slot3.on" bash -c "grep -qx 'persist.gen5w.hud.slot3.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.slot3.on' ] && grep -qx 'persist.gen5w.hud.f2ka.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2ka.on' ] && grep -qx 'persist.gen5w.hud.short.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.short.on' ] && grep -qx 'persist.gen5w.hud.toll.off=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.toll.off' ] && grep -qx 'persist.gen5w.hud.rarea.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rarea.on' ]"
check "0.7.1 flags: preuninstall clears toll.off, rarea.on, short.on, f2ka.on, slot3.on and dist2.on" bash -c "grep -qx 'persist.gen5w.hud.dist2.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.dist2.on' ] && grep -qx 'persist.gen5w.hud.slot3.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.slot3.on' ] && grep -qx 'persist.gen5w.hud.f2ka.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2ka.on' ] && grep -qx 'persist.gen5w.hud.short.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.short.on' ] && grep -qx 'persist.gen5w.hud.toll.off=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.toll.off' ] && grep -qx 'persist.gen5w.hud.rarea.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rarea.on' ]"
check "0.7.1 late flags: preuninstall clears relhud.on" bash -c "grep -qx 'persist.gen5w.hud.relhud.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.relhud.on' ]"
check "0.7.1 late flags: preuninstall clears rgtrace.off" bash -c "grep -qx 'persist.gen5w.hud.rgtrace.off=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rgtrace.off' ]"
check "0.7.1 late flags: preuninstall clears lfrpl.off" bash -c "grep -qx 'persist.gen5w.hud.lfrpl.off=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.lfrpl.off' ]"
rm -f "$T/data/nemesis/jmk-updates/flags" "$T/data/nemesis/jmk-autoplay-hud/flags-override"
# next batch (6y.9): hud_lane_dist stays ON even when flags file is damaged/unreadable (owner 12-28)
car ldist_dmg; post
mkdir -p "$T/data/nemesis/jmk-updates"
printf 'corrupt-flags-no-header\0\0\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-LDIST-DMG > "$T/proc/sys/kernel/random/boot_id"; svc
check "6y.9 flags: damaged flags file keeps hud_lane_dist ON (ldist.off empty)" bash -c "[ \"\$(grep '^persist.gen5w.hud.ldist.off=' '$T/props' | tail -n 1)\" != 'persist.gen5w.hud.ldist.off=1' ] && [ ! -e '$T/data/property/persist.gen5w.hud.ldist.off' ]"
# leftovers of older versions: removed once by the postinstall; current state, the menu's config, the stock copies and the lane logs stay
car lo; S=$T/data/nemesis/jmk-autoplay-hud; mkdir -p "$S/auto/built" "$S/build" "$T/data/nemesis/backups/jmk-autoplay-hud" "$T/data/nemesis/backups/jmk-autoplay-hud.stock" \
    "$T/data/local/tmp/jmk-hud-step.123/ad" "$T/data/local/tmp/jmk-autoplay-hud.restore.77" "$T/data/dalvik-cache" "$T/system/app" "$T/data/data/com.mnsoft.navi/files"
for f in stock applied added fingerprint set integrity-locked codesum.out restore-left; do echo old > "$S/$f"; done
echo x > "$S/auto/built/HKMC_GPM.apk"; echo x > "$S/build/HKMC_GPM.odex"; echo old > "$T/data/nemesis/jmk-autoplay-hud.made"; echo old > "$T/data/nemesis/jmk-autoplay-hud.journal"
echo odex > "$T/system/app/HKMC_GPM.odex"; echo dex > "$T/data/dalvik-cache/system@app@HKMC_GPM.apk@classes.dex"; echo dex > "$T/data/dalvik-cache/system@app@HKMC_DiPO.apk@classes.dex"
echo copy > "$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.odex"; echo copy > "$T/data/nemesis/backups/jmk-autoplay-hud.stock/index"
echo keep > "$T/data/local/tmp/jmk-autoplay-hud/config"; echo lane > "$T/data/data/com.mnsoft.navi/files/leafia-lane.log"; echo r > "$T/data/nemesis/jmk-autoplay-hud.reported"
printf 'persist.gen5w.hud.aa.buf=1\npersist.gen5w.hud.facility.pic=1\n' >> "$T/props"
post
check "leftovers: the legacy records, auto/, build/, .made, .journal are gone" bash -c "for f in stock applied added fingerprint set integrity-locked codesum.out restore-left auto build; do [ ! -e '$S'/\$f ] || exit 1; done; [ ! -e '$T/data/nemesis/jmk-autoplay-hud.made' ] && [ ! -e '$T/data/nemesis/jmk-autoplay-hud.journal' ]"
check "  the work folders of ended runs are gone" bash -c "[ ! -e '$T/data/local/tmp/jmk-hud-step.123' ] && [ ! -e '$T/data/local/tmp/jmk-autoplay-hud.restore.77' ]"
check "  the dalvik-cache entry of an app WITH its odex is gone, one WITHOUT an odex stays" bash -c "[ ! -e '$T/data/dalvik-cache/system@app@HKMC_GPM.apk@classes.dex' ] && [ -e '$T/data/dalvik-cache/system@app@HKMC_DiPO.apk@classes.dex' ]"
check "  the two stale properties are cleared" bash -c "grep -q 'persist.gen5w.hud.aa.buf=\$' '$T/props' && grep -q 'persist.gen5w.hud.facility.pic=\$' '$T/props'"
check "  kept: stock copies, the menu's config, the lane log, .reported, the new status" bash -c "[ -f '$T/data/nemesis/backups/jmk-autoplay-hud/HKMC_GPM.odex' ] && [ -f '$T/data/nemesis/backups/jmk-autoplay-hud.stock/index' ] && [ -f '$T/data/local/tmp/jmk-autoplay-hud/config' ] && [ -f '$T/data/data/com.mnsoft.navi/files/leafia-lane.log' ] && [ -f '$T/data/nemesis/jmk-autoplay-hud.reported' ] && [ -f '$S/status' ]"
check "  logged" grep -q "leftovers: .* removed" "$T/data/nemesis/jmk-autoplay-hud.log"
# 0.6.4: the second and later start of the settings service in one boot is counted in /data/local/tmp/jmk-autoplay-hud/starts and reported (type daemon)
car d64; post; ST=$T/data/local/tmp/jmk-autoplay-hud/starts; OB=$T/data/nemesis/jmk-autoplay-hud/outbox; echo boot-D1aaaaaa-xx > "$T/proc/sys/kernel/random/boot_id"; echo "123.45 99.0" > "$T/proc/uptime"
svc
check "daemon: the first start in a boot is counted (n=1), no report" bash -c "[ \"\$(cat '$ST')\" = 'boot-D1aaaaaa-xx 1' ] && ! ls '$OB' 2>/dev/null | grep -q daemon"
svc
check "daemon: the second start in the same boot: n=2 and one report, type daemon" bash -c "[ \"\$(cat '$ST')\" = 'boot-D1aaaaaa-xx 2' ] && grep -q '\"type\":\"daemon\"' '$OB/jmk-autoplay-hud-daemon-2.json'"
check "  msg and detail as agreed (ver uptime_s n boot = first 8 of the boot id)" bash -c "grep -q '\"msg\":\"jmk-autoplay-hud daemon: start 2 in this boot\"' '$OB/jmk-autoplay-hud-daemon-2.json' && grep -q '\"detail\":\"ver=[0-9.]* uptime_s=123 n=2 boot=boot-D1a\"' '$OB/jmk-autoplay-hud-daemon-2.json'"
echo boot-D2bbbbbb-yy > "$T/proc/sys/kernel/random/boot_id"; svc
check "daemon: a new boot starts again at 1" test "$(cat "$ST")" = "boot-D2bbbbbb-yy 1"
svc; post; svc
check "daemon: an install or update in the same boot counts the start after it as 1 again (postinstall removes starts)" test "$(cat "$ST")" = "boot-D2bbbbbb-yy 1"
printf 'nemesis\0uninstall\0jmk-autoplay-hud\0' > "$T/parent.cmdline"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "daemon: a real uninstall removes the starts file" test ! -e "$ST"
# 0.6.3: our folders, the menu's requests, the canary child, our outbox
car n63; S=$T/data/nemesis/jmk-autoplay-hud; H=$T/data/local/tmp/jmk-autoplay-hud; post
check "0.6.3 postinstall makes our folders: run/, req/, ports/, outbox/" bash -c "[ -d '$H/run' ] && [ -d '$H/req' ] && [ -d '$S/ports' ] && [ -d '$S/outbox' ]"
check "  modes as the menu made them (req/ 0777, run/ 0755, ports/ 0700)" bash -c "[ \"\$(stat -f %Lp '$H/req')\" = 777 ] && [ \"\$(stat -f %Lp '$H/run')\" = 755 ] && [ \"\$(stat -f %Lp '$S/ports')\" = 700 ]"
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted'; echo boot-N > "$T/proc/sys/kernel/random/boot_id"
: > "$H/req/tbtclear"; printf 'at=1\nseconds=30\n' > "$H/req/test"; : > "$T/am.log"; HL=$T/data/nemesis/jmk-autoplay-hud.log; : > "$HL"; loop 1
check "req/tbtclear: the broadcast is sent, the request taken away, run/tbtclear ok=1" bash -c "grep -q 'am broadcast -a com.jmk.hud.TBT_CLEAR' '$T/am.log' && [ ! -e '$H/req/tbtclear' ] && grep -qx 'ok=1' '$H/run/tbtclear'"
check "req/test: refused once (no test guidance in this build), request taken away" bash -c "[ ! -e '$H/req/test' ] && grep -qx 'state=refused' '$H/run/test' && grep -qx 'why=nodex' '$H/run/test'"
check "canary: started after the boot judgement (hud-step canary), its lines in our log" bash -c "grep -q 'canary: started' '$HL' && grep -q 'canary: canary: watch HKMC_GPM' '$HL'"
# 0.6.4 (mode=restart): a service started again in the same boot leaves a canary that ended in this boot ended; the next boot starts it again
for i in 1 2 3 4 5 6 7 8 9 10; do [ -f "$S/canary.end" ] && break; sleep 0.2; done
: > "$HL"; loop 1
check "0.6.4 restart in the same boot: the canary that ended is not started again" bash -c "grep -q 'canary: ended earlier in this boot' '$HL' && ! grep -q 'canary: started' '$HL'"
echo boot-N2 > "$T/proc/sys/kernel/random/boot_id"; : > "$HL"; loop 1
check "  the next boot: started again" grep -q 'canary: started' "$HL"
rm -f "$S/canary.end"; echo boot-N3 > "$T/proc/sys/kernel/random/boot_id"
APS=$T/data/local/tmp/jmk-autoplay/status; mkdir -p "${APS%/*}"; printf 'power=down\n' > "$APS"; : > "$HL"; CANARY_SLEEP=30 loop 2; rm -f "$APS"
check "power=down: the canary child is stopped with the work" grep -q 'canary: stopped (pid .*, power=down)' "$HL"
# audit 12-26 #3: STATE=failed with any ported app mounted still starts the canary; nothing mounted does not
rm -f "$S/canary.end"; echo boot-N4 > "$T/proc/sys/kernel/random/boot_id"
LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex missing' : > "$HL"; LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex missing' loop 1
check "STATE=failed with ours_mounted: canary still starts" grep -q 'canary: started' "$HL"
rm -f "$S/canary.end"; echo boot-N5 > "$T/proc/sys/kernel/random/boot_id"
: > "$HL"; LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex missing\n/system/app/HKMC_DiPO.odex missing' loop 1
check "STATE=failed with nothing mounted: canary does not start" bash -c "! grep -q 'canary: started' '$HL'"
# after-batch-notes 12-25: exit 72 (VM signal death from lp-launch.sh) does not write canary.end
rm -f "$S/canary.end"; echo boot-N6 > "$T/proc/sys/kernel/random/boot_id"
: > "$HL"; CANARY_RC=72 loop 1
for i in 1 2 3 4 5; do sleep 0.1; done
check "canary exit 72 (VM signal death): canary.end is not written" test ! -f "$S/canary.end"
mkdir -p "$T/data/local/tmp/jmk-map-menu/outbox"; rm -f "$T/data/nemesis/jmk-autoplay-hud.reported"; (cd "$P" && env_run sh -c '. ./scripts/lp-common.sh; report test-word "d"') > /dev/null 2>&1
check "a report goes to our own outbox AND, while it is there, the menu's old one" bash -c "[ -f '$S/outbox/jmk-autoplay-hud-install-test-word.json' ] && [ -f '$T/data/local/tmp/jmk-map-menu/outbox/jmk-autoplay-hud-install-test-word.json' ]"
echo keep > "$H/config"; printf 'nemesis\0uninstall\0jmk-autoplay-hud\0' > "$T/parent.cmdline"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "real uninstall: run/, req/, ports/, outbox/ gone; the menu's config (and so the folder) stays" bash -c "[ ! -e '$H/run' ] && [ ! -e '$H/req' ] && [ ! -e '$S/ports' ] && [ ! -e '$S/outbox' ] && [ -f '$H/config' ]"
rm -f "$H/config"; post; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "  without the menu's config the folder goes too" test ! -e "$H"
rm -f "$T/parent.cmdline"

# ---- 0.6.4: NEMESIS's safe mode is its own state, not a failure of ours: state=safe, no boot-failed report, active again the next boot without it
car sf; post; HS=$T/data/nemesis/jmk-autoplay-hud; echo boot-S1 > "$T/proc/sys/kernel/random/boot_id"
export LPS=$'wrapper=1 safe=1\n/system/app/HKMC_GPM.odex unmounted\n/system/app/HKMC_DiPO.odex unmounted' STALE_LINE=stale=none STALE_RC=0; svc
check "safe mode: state=safe (not failed), the reason says NEMESIS safe mode" bash -c "[ \"\$(grep '^state=' '$HS/status')\" = state=safe ] && grep -q '^reason=NEMESIS LivePatch safe mode is on' '$HS/status'"
check "  no boot-failed report, a log line instead" bash -c "! ls '$HS/outbox' '$T/data/local/tmp/jmk-map-menu/outbox' 2>/dev/null | grep -q boot-failed && grep -q 'safe mode: not a failure of this add-on, nothing reported' '$T/data/nemesis/jmk-autoplay-hud.log'"
echo boot-S2 > "$T/proc/sys/kernel/random/boot_id"; export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted\n/system/lib/libCarPlayCore.so mounted'; svc
check "  the next boot without safe mode: active again" bash -c "[ \"\$(grep '^state=' '$HS/status')\" = state=active ]"
export JMK_STALE_MAX=99   # the repair-B cases test the repair itself (one stale name, many boots), not the stale count
# ---- 0.6.4 repair B (the shared repair-marks rule): our mark first, then busy / P, the 180 s limit with the whole tree, the mark always goes
car rp; post; HS=$T/data/nemesis/jmk-autoplay-hud; RM=$HS/repair-running/jmk-autoplay-hud; OBR=$HS/outbox
check "repair B: the postinstall makes the marks' folder (the menu watches it), root only" bash -c "[ -d '$HS/repair-running' ] && [ \"\$(stat -f %Lp '$HS/repair-running' 2>/dev/null || stat -c %a '$HS/repair-running')\" = 700 ]"
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted\n/system/lib/libCarPlayCore.so mounted' STALE_LINE="stale=HKMC_GPM" STALE_RC=12
nrep() { grep -c '^repair' "$T/nem.log" 2>/dev/null || true; }
hlog() { cat "$T"/data/nemesis/livepatch-jmk-autoplay-hud.log "$T"/data/local/tmp/jmk-autoplay-hud/*.log "$HS"/*.log 2>/dev/null; }
bootid() { echo "$1" > "$T/proc/sys/kernel/random/boot_id"; }
bootid R1; mkdir -p "$T/proc/4242" "$T/data/local/tmp/jmk-map-menu"; printf 'pkg=all\nboot=R1\npid=4242\nat=1\n' > "$T/data/local/tmp/jmk-map-menu/install-running"; svc
check "repair B: a valid menu install mark (this boot, its pid lives): no repair, our mark gone, repair-deferred why=busy" bash -c "[ \"\$(grep -c '^repair' '$T/nem.log' 2>/dev/null)\" != 1 ] && [ ! -e '$RM' ] && grep -q '\"msg\":\"install: repair-deferred\",\"detail\":\"why=busy cause=stale:HKMC_GPM what=the menu installs\"' '$OBR/jmk-autoplay-hud-repair-deferred.json'"
check "  the log says deferred to the next boot and why" bash -c "cat '$T'/data/nemesis/*.log '$HS'/*.log '$T'/data/local/tmp/jmk-autoplay-hud/*.log 2>/dev/null | grep -q 'repair deferred to the next boot: the menu installs'"
bootid R2; svc
check "  a menu mark of another boot is not valid: the repair runs" test "$(nrep)" = 1
rm -f "$T/data/local/tmp/jmk-map-menu/install-running"
bootid R3; mkdir -p "$T/data/nemesis/queue"; printf 'action=install\nid=x\nstate=running\n' > "$T/data/nemesis/queue/00000001.job"; svc
check "repair B: a NEMESIS queue job running: deferred" bash -c "[ $(nrep) = 1 ] && [ ! -e '$RM' ] && grep -q 'what=NEMESIS queue 00000001.job is running' '$OBR/jmk-autoplay-hud-repair-deferred.json'"
printf 'action=install\nid=x\nstate=done\n' > "$T/data/nemesis/queue/00000001.job"
bootid R4; mkdir -p "$T/proc/5151"; printf 'nemesis\0install\0/sdcard/x.zip\0' > "$T/proc/5151/cmdline"; svc
check "repair B: a nemesis install process: deferred" bash -c "[ $(nrep) = 1 ] && grep -q 'what=a nemesis job runs (pid 5151)' '$OBR/jmk-autoplay-hud-repair-deferred.json'"
printf 'nemesis\0livepatch\0repair\0jmk-autoplay\0' > "$T/proc/5151/cmdline"; bootid R5; svc
check "  another nemesis livepatch repair (AutoPlay's): deferred" test "$(nrep)" = 1
rm -rf "$T/proc/5151"
touch "$T/data/nemesis/queue/job.lock"; JI=$(ls -i "$T/data/nemesis/queue/job.lock" | { read -r a b; echo "$a"; })
printf '1: FLOCK  ADVISORY  WRITE 6161 1f:03:%s 0 EOF\n2: -> FLOCK  ADVISORY  WRITE 6262 1f:03:%s 0 EOF\n' "$JI" "$JI" > "$T/proc/locks"; bootid R5b; svc
check "repair B: NEMESIS's job.lock held (a FLOCK on its inode in /proc/locks; a Manager / USB / queue install): deferred, the holder named" bash -c "[ $(nrep) = 1 ] && grep -q 'what=nemesis job.lock held (pid 6161)' '$OBR/jmk-autoplay-hud-repair-deferred.json'"
printf '2: -> FLOCK  ADVISORY  WRITE 6262 1f:03:%s 0 EOF\n3: FLOCK  ADVISORY  WRITE 7000 1f:03:99999999 0 EOF\n' "$JI" > "$T/proc/locks"; bootid R5c; svc
check "  only a waiter on it, or a FLOCK on another inode: not busy (the repair runs)" test "$(nrep)" = 2
rm -f "$T/proc/locks"
bootid R5d; mkdir -p "$T/bin.noinode"; printf '#!/bin/sh\necho "ls: bad option"; exit 1\n' > "$T/bin.noinode/ls"; chmod +x "$T/bin.noinode/ls"; printf '1: FLOCK  ADVISORY  WRITE 6161 1f:03:%s 0 EOF\n' "$JI" > "$T/proc/locks"
PATH="$T/bin.noinode:$PATH" svc
check "  ls -i gives no inode: not held, logged 'nemesis job.lock unreadable', the other checks decide (the repair runs)" bash -c "[ $(nrep) = 3 ] && cat '$T'/data/nemesis/*.log '$HS'/*.log 2>/dev/null | grep -q 'nemesis job.lock unreadable (ls -i gave no inode)'"
rm -f "$T/proc/locks"; rm -rf "$T/bin.noinode"
export JMK_PARK_RC=1 JMK_PARK_WORD=notp; bootid R6; svc
check "repair B: not P (park=notp exit 1): deferred why=notp" bash -c "[ $(nrep) = 3 ] && [ ! -e '$RM' ] && grep -q 'why=notp cause=stale:HKMC_GPM' '$OBR/jmk-autoplay-hud-repair-deferred.json'"
export JMK_PARK_RC=0 JMK_PARK_WORD=open; bootid R7; svc
check "repair B: a gear that cannot be read (park=open, exit 0): not P, deferred, the log says gear unknown" bash -c "[ $(nrep) = 3 ] && grep -q 'why=notp' '$OBR/jmk-autoplay-hud-repair-deferred.json' && cat '$T'/data/nemesis/*.log '$HS'/*.log '$T'/data/local/tmp/jmk-autoplay-hud/*.log 2>/dev/null | grep -q 'gear unknown: held to the next boot'"
export JMK_PARK_RC=9 JMK_PARK_WORD=; bootid R8; svc
check "  no answer from the menu: deferred" test "$(nrep)" = 3
check "  the status reason says the repair waits for P from the menu" bash -c "grep -q '^reason=.*(the repair waits for P from the menu)' '$HS/status'"
export JMK_PARK_RC=0 JMK_PARK_WORD=p
mkdir -p "$T/data/nemesis/jmk-autoplay/repair-running" "$T/proc/7171"; printf 'pkg=jmk-autoplay-hud\nstate=repairing\ncause=canary:PhoneProjection\nboot=R8b\npid=7171\nat=1\n' > "$T/data/nemesis/jmk-autoplay/repair-running/jmk-autoplay-hud"; bootid R8b; svc
check "repair B: AutoPlay's valid repair mark (review F4): deferred, named" bash -c "[ $(nrep) = 3 ] && grep -q 'what=AutoPlay repairs (jmk-autoplay-hud)' '$OBR/jmk-autoplay-hud-repair-deferred.json'"
rm -rf "$T/data/nemesis/jmk-autoplay/repair-running" "$T/proc/7171"
mkdir -p "$T/proc/4243"; printf 'pkg=all\nboot=R8c\npid=4243\nat=1\n' > "$WORK/menu-mark.src"; rm -f "$T/data/local/tmp/jmk-map-menu/install-running"
export JMK_PARK_THEN_SRC="$WORK/menu-mark.src" JMK_PARK_THEN_DST="$T/data/local/tmp/jmk-map-menu/install-running"; bootid R8c; svc
check "repair B: the menu starts an install while P is asked: busy is looked at again after P, deferred (review F4)" bash -c "[ $(nrep) = 3 ] && [ ! -e '$RM' ] && cat '$T'/data/nemesis/*.log 2>/dev/null | grep -q 'the menu installs, seen after the P question'"
unset JMK_PARK_THEN_SRC JMK_PARK_THEN_DST; rm -f "$T/data/local/tmp/jmk-map-menu/install-running"; rm -rf "$T/proc/4243"
export JMK_PARK_SLEEP=6 JMK_PARK_GUARD=1; bootid R8d; svc
check "repair B: a P question that hangs is stopped at its limit: no answer = not P, deferred, our mark gone (review F8)" bash -c "[ $(nrep) = 3 ] && [ ! -e '$RM' ] && cat '$T'/data/nemesis/*.log 2>/dev/null | grep -q 'park: no answer in 1 s (stopped) (exit 124)'"
unset JMK_PARK_SLEEP JMK_PARK_GUARD
mkdir -p "$T/data/nemesis/jmk-autoplay/repair-running" "$T/proc/7172"; printf 'pkg=jmk-autoplay\nstate=checking\ncause=kinds-check\nboot=R8e\npid=7172\nat=1\n' > "$T/data/nemesis/jmk-autoplay/repair-running/jmk-autoplay"
mkdir -p "$T/proc/5252" "$T/proc/5353"; printf '/data/nemesis/apps/jmk-autoplay-hud/tools/hud-step\0odex\0HKMC_GPM\0' > "$T/proc/5252/cmdline"; printf 'nemesis\0livepatch\0status\0' > "$T/proc/5353/cmdline"; bootid R8e; svc
check "repair B: AutoPlay's mark at state=checking, a path with 'nemesis' in it, nemesis livepatch status: none is busy (the repair runs; argv as AutoPlay reads it)" test "$(nrep)" = 4
check "  the P line in the log is the park= line of the runner's three lines (review: 'ops: park start' comes first)" bash -c "cat '$T'/data/nemesis/*.log 2>/dev/null | grep -q 'repair: park: park=p P=1 speed=0 believed=1 strict=1 (exit 0)' && ! cat '$T'/data/nemesis/*.log | grep -q 'repair: park: ops: park start'"
rm -rf "$T/data/nemesis/jmk-autoplay/repair-running" "$T/proc/7172" "$T/proc/5252" "$T/proc/5353"
mkdir -p "$T/dev"; echo 0123456789abcdef0123456789abcdef > "$T/dev/.nemesis-boot"; rm -f "$T/data/nemesis/queue/reboot.req" "$T/nemjob.log"
export JMK_PARK_RC=0 JMK_PARK_WORD=p; bootid R9; svc
check "repair job mode: a stale repair runs with NEMESIS_JOB set (no app stopped now, applied at the next boot), the change counted from NEMESIS's log" bash -c "tail -1 '$T/nemjob.log' | grep -qx 'job=jmk-autoplay-hud-repair' && cat '$T'/data/nemesis/jmk-autoplay-hud.log | grep -q 'NEMESIS says 1 target(s) changed; reboot to apply'"
check "  the reboot request it left (not there before, our token) is removed" bash -c "[ ! -f '$T/data/nemesis/queue/reboot.req' ] && grep -q 'our reboot request removed' '$T/data/nemesis/jmk-autoplay-hud.log'"
check "repair B: P and nothing busy: one repair; our mark gone; repair-last rc=0 with cause and boot, one key per line" bash -c "[ $(nrep) = 5 ] && [ ! -e '$RM' ] && grep -qx 'rc=0' '$HS/repair-last' && grep -qx 'cause=stale:HKMC_GPM' '$HS/repair-last' && grep -qx 'boot=R9' '$HS/repair-last'"
echo "reboot,recovery 0123456789abcdef0123456789abcdef" > "$T/data/nemesis/queue/reboot.req"; export NEM_SLEEP=4; bootid R9b; rm -f "$WORK/mark.seen"
( i=0; while [ $i -lt 100 ]; do grep -qx state=repairing "$RM" 2>/dev/null && { cp "$RM" "$WORK/mark.seen"; break; }; sleep 0.1; i=$((i + 1)); done ) & svc; wait
check "repair job mode: a reboot request that was there before the repair is left as it is" bash -c "grep -qx 'reboot,recovery 0123456789abcdef0123456789abcdef' '$T/data/nemesis/queue/reboot.req' && grep -q 'was there before the repair: left' '$T/data/nemesis/jmk-autoplay-hud.log'"
rm -f "$T/data/nemesis/queue/reboot.req"
check "repair B: while the repair runs the mark says state=repairing, one key per line (pkg state cause boot pid at)" bash -c "grep -qx 'state=repairing' '$WORK/mark.seen' && grep -qx 'pkg=jmk-autoplay-hud' '$WORK/mark.seen' && grep -q '^pid=[0-9]' '$WORK/mark.seen' && [ \$(wc -l < '$WORK/mark.seen') = 6 ]"
export NEM_REQ_TOKEN=ffffffffffffffffffffffffffffffff; bootid R9c; svc
check "repair job mode: a new reboot request with another token is not ours: left, reported" bash -c "grep -q 'reboot ffff' '$T/data/nemesis/queue/reboot.req' && grep -q '\"msg\":\"install: repair-reboot-req-left\",\"detail\":\"cause=stale:HKMC_GPM why=not ours\"' '$OBR/jmk-autoplay-hud-repair-reboot-req-left.json'"
unset NEM_REQ_TOKEN; rm -f "$T/data/nemesis/queue/reboot.req"
export NEM_SLEEP=40 NEM_TRAP=1 JMK_REPAIR_STALL=3; bootid R10; svc
check "repair B: a repair that shows no progress (no cpu growth, no output, no log, no lock wait) for the stall time is stopped with its tree: repair-cut why=no progress, rc=stopped, our mark gone" bash -c "[ $(nrep) = 8 ] && [ ! -e '$RM' ] && grep -qx 'rc=stopped' '$HS/repair-last' && grep -q '\"msg\":\"install: repair-cut\",\"detail\":\"cause=stale:HKMC_GPM why=no progress for 3 s secs=' '$OBR/jmk-autoplay-hud-repair-cut.json'"
check "  a repair that ignores TERM is KILLed after the TERM wait (as the menu's TermKill)" bash -c "! kill -0 \$(cat '$T/nem.pid') 2>/dev/null"
export NEM_SLEEP=8 NEM_TRAP= NEM_PROGRESS=1 JMK_REPAIR_STALL=3; bootid R10b; svc
check "repair B: a repair that works on (its cpu time grows) runs past the stall time and ends: rc=0 (no fixed limit)" bash -c "[ $(nrep) = 9 ] && grep -qx 'rc=0' '$HS/repair-last'"
export NEM_SLEEP=40 NEM_PROGRESS=1 JMK_REPAIR_STALL=30 JMK_REPAIR_CAP=4; bootid R10c; svc
check "repair B: past the cap even while working: stopped, why=past the cap" bash -c "[ $(nrep) = 10 ] && grep -qx 'rc=stopped' '$HS/repair-last' && grep -q 'why=past the 4 s cap' '$OBR/jmk-autoplay-hud-repair-cut.json'"
unset NEM_SLEEP NEM_TRAP NEM_PROGRESS JMK_REPAIR_STALL JMK_REPAIR_CAP
mkdir -p "${RM%/*}"; printf 'pkg=jmk-autoplay-hud\ncause=stale:HKMC_GPM\nboot=oldboot1\npid=1\nat=1\n' > "$RM"; export STALE_LINE=stale=none STALE_RC=0; bootid R11; svc
check "repair B: a mark of an earlier boot (a power loss while it ran): dropped at the service start, reported" bash -c "[ ! -e '$RM' ] && grep -q '\"msg\":\"install: repair-cut\",\"detail\":\"cause=power was=stale:HKMC_GPM boot=oldboot1\"' '$OBR/jmk-autoplay-hud-repair-cut-power.json'"
export PORTS_RC=13 PORTS_LINE="ports=off:HKMC_GPM.odex"; bootid R12; post
check "repair B: the postinstall's ports check never repairs (an install runs)" bash -c "[ $(nrep) = 10 ] && cat '$T'/data/nemesis/*.log '$HS'/*.log '$T'/data/local/tmp/jmk-autoplay-hud/*.log 2>/dev/null | grep -q 'is the boot service'"
svc
check "  the boot service repairs the switched-off ports once, cause ports-off:<names>" bash -c "[ $(nrep) = 11 ] && grep -qx 'cause=ports-off:HKMC_GPM.odex' '$HS/repair-last'"
check "  ports-off (the server's emergency switch) swaps at once: no NEMESIS_JOB (the one exception)" bash -c "tail -1 '$T/nemjob.log' | grep -qx 'job='"
unset PORTS_RC PORTS_LINE JMK_PARK_RC JMK_PARK_WORD
# 0.8.0 (audit 12-18 #1): hud_nport is read only while LivePatch builds (cached, §6p): a port nport made stays mounted when the flag goes off, unless the boot service
# repairs. on -> off -> one repair "nport-off:<apps>"; absent = off; a porter.jar line asks nothing; on asks nothing.
export JMK_PARK_RC=0 JMK_PARK_WORD=p; PT=$T/data/nemesis/jmk-autoplay-hud.ports; cp -p "$PT" "$WORK/ports.keep" 2>/dev/null; NFL=$T/data/nemesis/jmk-updates/flags; mkdir -p "${NFL%/*}"; cp -p "$NFL" "$WORK/flags.keep" 2>/dev/null
nline() { echo "HKMC_GPM 0 HKMC_GPM ${2:-1765000000} R12 0123456789abcdef0123456789abcdef fedcba9876543210fedcba9876543210 h45 - odex fam=base ctx=on key=- fw=- eng=$1 deps=-"; }
nline nport+89abcdef:0f1e2d3c > "$PT"; echo "HKMC_DiPO 10 HKMC_DiPO.bridge 1765000000 - 0123456789abcdef0123456789abcdef - h45 - odex fam=base ctx=on key=- fw=- eng=nport+89abcdef:0f1e2d3c deps=-" >> "$PT"
printf '# jmk flags seq=1\nhud_nport=1\n' > "$NFL"; bootid R13; svc
check "nport on: a port nport made, hud_nport=1: no repair" test "$(nrep)" = 11
printf '# jmk flags seq=1\nhud_nport=0\n' > "$NFL"; bootid R14; svc
check "nport on -> off: the boot service asks LivePatch to build again once, cause nport-off:HKMC_GPM (rc 0 lines only: HKMC_DiPO's pass is not named)" \
    bash -c "[ $(nrep) = 12 ] && grep -qx 'cause=nport-off:HKMC_GPM' '$HS/repair-last' && cat '$T'/data/nemesis/*.log 2>/dev/null | grep -q 'a port made by nport is mounted while the server.s hud_nport is off (HKMC_GPM)'"
svc
check "  the same boot again: no second repair (once per boot), no stopped report" bash -c "[ $(nrep) = 12 ] && [ ! -e '$OBR/jmk-autoplay-hud-nport-off-stopped.json' ] && grep -q '^asked R14 HKMC_GPM:0:HKMC_GPM:1765000000\$' '$HS/nport-off'"
# audit 12-18 H1: the same lines after a repair asked for them are not repaired again in a later boot (hud-step's port_forget keeps the lines honest; this is the cap)
bootid R14b; svc
check "  H1: the same lines in the next boot: no repair, one report install: nport-off-stopped" bash -c "[ $(nrep) = 12 ] && grep -q '\"msg\":\"install: nport-off-stopped\",\"detail\":\"names=HKMC_GPM\"' '$OBR/jmk-autoplay-hud-nport-off-stopped.json' && grep -q '^stopped R14b ' '$HS/nport-off'"
rm -f "$OBR/jmk-autoplay-hud-nport-off-stopped.json"; bootid R14c; svc
check "  H1: and the boot after: no repair, no second report" bash -c "[ $(nrep) = 12 ] && [ ! -e '$OBR/jmk-autoplay-hud-nport-off-stopped.json' ] && cat '$T'/data/nemesis/*.log 2>/dev/null | grep -q 'after a repair for the same lines: not asked again'"
# 0.8.3: hud_nport is default ON (absent or 1 = on; only explicit hud_nport=0 triggers nport-off repair).
nline nport+89abcdef:0f1e2d3c 1765000100 > "$PT"; printf '# jmk flags seq=1\n' > "$NFL"; bootid R15a; svc
check "  0.8.3 default ON: no hud_nport line at all (absent = ON): no repair" test "$(nrep)" = 12
# batch audit 12-24 #4: a damaged or unreadable list is not "off" (an unreadable one was, and the working add-on was taken down by a repair); nor is a 0 in it one
for dm in empty nohead cut dir; do
    rm -rf "$NFL"; case $dm in empty) : > "$NFL" ;; nohead) echo hud_nport=0 > "$NFL" ;; cut) printf '# jmk flags seq=1\nhud_nport=0\nhud_x' > "$NFL" ;; dir) mkdir "$NFL" ;; esac
    bootid "R15$dm"; svc; check "  a damaged list ($dm): nothing mounted is taken down" test "$(nrep)" = 12
done
bootid R15s; STALE_LINE=stale=HKMC_GPM STALE_RC=12 svc; check "  and nothing new is made: a stale car's repair waits, not counted, the status says so" bash -c "[ $(nrep) = 12 ] && ! grep -q R15s '$HS/repair-boot' && grep -q '^repair_wait=1' '$HS/status'"
rm -rf "$NFL"
nline nport+89abcdef:0f1e2d3c 1765000100 > "$PT"; printf '# jmk flags seq=1\nhud_nport=0\n' > "$NFL"; bootid R15; svc
check "  other lines (a new port), explicit hud_nport=0: asked again" bash -c "[ $(nrep) = 13 ] && grep -qx 'cause=nport-off:HKMC_GPM' '$HS/repair-last' && grep -q '^asked R15 HKMC_GPM:0:HKMC_GPM:1765000100\$' '$HS/nport-off'"
nline porter+p3:a1b2c3d4 > "$PT"; bootid R16; svc
check "  after the rebuild the line names porter.jar's engine: nothing asked" test "$(nrep)" = 13
nline nport+89abcdef:0f1e2d3c > "$PT"; printf '# jmk flags seq=1\nhud_nport=0\n' > "$NFL"; bootid R17; post
check "  the postinstall never repairs for it (an install runs)" bash -c "[ $(nrep) = 13 ] && cat '$T'/data/nemesis/*.log '$HS'/*.log '$T'/data/local/tmp/jmk-autoplay-hud/*.log 2>/dev/null | grep -q 'repair of the nport ports is the boot service'"
# audit 12-18 H2: state failed (a target LivePatch took down, or missing, after a boot) runs the check too; the install's own boot (state reboot) does not
LPS0=$LPS; nline nport+89abcdef:0f1e2d3c 1765000200 > "$PT"
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex unmounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted'; svc
check "  H2: the install's boot, GPM unmounted (state reboot): nothing asked" bash -c "[ \"$(st state)\" = reboot ] && [ $(nrep) = 13 ]"
bootid R18; svc
check "  H2: a later boot, GPM unmounted (state failed): the boot service asks the nport-off repair" bash -c "[ \"$(st state)\" = failed ] && [ $(nrep) = 14 ] && grep -qx 'cause=nport-off:HKMC_GPM' '$HS/repair-last' && grep -qx 'boot=R18' '$HS/repair-last'"
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted'; nline nport+89abcdef:0f1e2d3c 1765000300 > "$PT"; bootid R19; svc
check "  H2: GPM missing (state failed): asked too" bash -c "[ \"$(st state)\" = failed ] && [ $(nrep) = 15 ] && grep -qx 'cause=nport-off:HKMC_GPM' '$HS/repair-last' && grep -qx 'boot=R19' '$HS/repair-last'"
export LPS=$LPS0
if [ -f "$WORK/ports.keep" ]; then cp -p "$WORK/ports.keep" "$PT"; else rm -f "$PT"; fi
if [ -f "$WORK/flags.keep" ]; then cp -p "$WORK/flags.keep" "$NFL"; else rm -f "$NFL"; fi
unset JMK_PARK_RC JMK_PARK_WORD
# 0.8.0 (12-18, owner "나", decisions a8e970b5): hud-step writes the .ports line's fifth word "n" (not mounted yet) instead of "-". NEMESIS 1.17.4 puts the old version back
# when an update fails, and 0.7.x's port_mounted (fixtures/lp-status-0.7.0/port_mounted.sh: lines 67-96 of the shipped 0.7.0 lp-status.sh, d548db4c = the 0.7.0 zip e9b1b9ed,
# md5 pinned) takes only "-": a 0.8.0 line left by the failed update is never reported as 0.7.0's mount. 0.8.0's port_mounted takes "n" and 0.7.x's "-".
FX070=$here/fixtures/lp-status-0.7.0/port_mounted.sh
check "ports n: the 0.7.0 fixture is the shipped port_line / port_detail / port_mounted (md5 f4020c43)" test "$(md5 -q "$FX070" 2>/dev/null || md5sum "$FX070" | cut -c1-32)" = f4020c432ce558560075a16c9885704a
car portsn; PT=$T/data/nemesis/jmk-autoplay-hud.ports; SENT=$WORK/sent
pline() { echo "HKMC_GPM 0 HKMC_GPM $1 $2 0123456789abcdef0123456789abcdef fedcba9876543210fedcba9876543210 $3 - odex fam=base ctx=on key=- fw=- eng=$4 deps=-"; }
pm() {   # pm new|old: one port_mounted of HKMC_GPM by 0.8.0's lp-status, or by 0.7.0's shipped functions over the same lp-common / lp-status (their port_boot, log); sends -> $SENT
    (cd "$P" && env_run FX="$FX070" SENT="$SENT" W="$1" sh -c '. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-status.sh"; [ "$W" = old ] && . "$FX"
        PR_OK=1; port_send() { echo "$2|$3" >> "$SENT"; }; PA=HKMC_GPM; port_mounted') > "$WORK/out" 2>&1
}
sent() { [ -f "$SENT" ] && grep -c . "$SENT" || echo 0; }
w5() { awk '$1 == "HKMC_GPM" { print $5 }' "$PT"; }
num5() { case "$(w5)" in ''|*[!0-9]*) return 1 ;; esac; }   # the fifth word is the boot (digits), filled
# (1) a failed update: 0.8.0's hud-step ran (its "n" line), NEMESIS put 0.7.0 back (no postinstall of 0.8.0): 0.7.0's boot sends nothing and leaves the line
pline 1766000000 n h46 porter+p:a1b2c3d4 > "$PT"; cp "$PT" "$WORK/pt.n"; rm -f "$SENT"; pm old
check "ports n (1): a failed update leaves 0.8.0's \"n\" line: 0.7.0's port_mounted sends no mounted report and leaves the line as it was" bash -c "[ $(sent) = 0 ] && cmp -s '$PT' '$WORK/pt.n'"
pline 1765000000 - h43 porter+p:a1b2c3d4 > "$PT"; rm -f "$SENT"; pm old
check "  (the fixture is alive: its own \"-\" line it reports once and fills the boot)" bash -c "[ $(sent) = 1 ] && grep -q '^port-hkmc-gpm-mounted-01234567|app=HKMC_GPM pack=HKMC_GPM rc=mounted .* set=h43 ' '$SENT' " && num5
# (2) a normal update: 0.8.0's own boot reports the "n" line once and fills the boot word; the next boot nothing
pline 1766000000 n h46 porter+p:a1b2c3d4 > "$PT"; rm -f "$SENT"; pm new; W1=$(w5); pm new
check "ports n (2): a normal update: 0.8.0's boot reports the \"n\" line once (set h46) and writes the boot into the fifth word; again: nothing" \
    bash -c "[ $(sent) = 1 ] && grep -q '^port-hkmc-gpm-mounted-01234567|app=HKMC_GPM pack=HKMC_GPM rc=mounted .* set=h46 ' '$SENT' && [ \"\$(awk '\$1 == \"HKMC_GPM\" { print \$5 }' '$PT')\" = '$W1' ]" && num5
# (3) an upgrade over a 0.7.0 "-" line that no port run rewrote (LivePatch's cache): 0.8.0 reports it once too
pline 1765000000 - h43 porter+p:a1b2c3d4 > "$PT"; rm -f "$SENT"; pm new; pm new
check "ports n (3): 0.7.0's \"-\" line under 0.8.0: one report (set h43), the boot written" bash -c "[ $(sent) = 1 ] && grep -q 'set=h43 ' '$SENT' " && num5
# (4) AutoPlay's interrupted-port judgement (PortWatch.resultLine, PortWatch.java:214-221: the md5 of the line's first FOUR words, compared with the mark's prev=) never sees the fifth
# word: the same result written "n" or "-", and filled at boot, has the same first four words; a new port writes a new epoch (word 4: hud-step-porter-test "the port record")
f4() { awk '$1 == "HKMC_GPM" { print $1, $2, $3, $4 }' "$1"; }
pline 1766000000 n h46 porter+p:a1b2c3d4 > "$WORK/pt.a"; pline 1766000000 - h46 porter+p:a1b2c3d4 > "$WORK/pt.b"; cp "$WORK/pt.a" "$PT"; rm -f "$SENT"; pm new
check "ports n (4): PortWatch's words (the first four) are the same for \"n\", \"-\" and the filled line: its judgement after a repair is as before" \
    bash -c "[ \"\$(awk '{ print \$1, \$2, \$3, \$4 }' '$WORK/pt.a')\" = \"\$(awk '{ print \$1, \$2, \$3, \$4 }' '$WORK/pt.b')\" ] && [ \"\$(awk '{ print \$1, \$2, \$3, \$4 }' '$PT')\" = \"\$(awk '{ print \$1, \$2, \$3, \$4 }' '$WORK/pt.a')\" ]"
check "ports n: hud-step writes \"n\" as the fifth word of a new record (not \"-\")" grep -qF 'echo "$NAME $rc $A_PACK $(date +%s 2>/dev/null) n $in $o $SET' "$here/../package/tools/hud-step"
check "repair B: P is asked with jmkmap.Ops park --strict (map-menu 12-10: every model's gear, the same answer as AutoPlay's ParkMeans)" grep -q "jmkmap.Ops park --strict > " "$here/../package/scripts/lp-status.sh"
# 0.7.1: MAP's HUD switch (hud_on in the MAP config) -> persist.gen5w.hud.user.off, only under the server flag hud_toggle=1 (default OFF)
car toggle; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/nemesis/jmk-autoplay-hud"
uo() {   # uo: one user_props call; UO_RC / UO_CH / UO_V = its answer, $changed, the property after it
    local out; out=$(JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" JMK_HUD_PKG="$P" PKG="$P" sh -c '. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-settings.sh"; changed=; user_props; echo "$?|$changed|$(getprop persist.gen5w.hud.user.off)"')
    UO_RC=${out%%|*}; out=${out#*|}; UO_CH=${out%%|*}; UO_V=${out#*|}
}
uo_off() { [ -z "$UO_V" ] && [ "$UO_RC" = "$1" ]; }            # cleared (or stayed empty), with answer $1
uo_gone() { uo_off 0 && [ ! -e "$PF" ]; }                      # cleared now and no /data/property file left
CF=$T/data/local/tmp/jmk-autoplay-hud/config; FL=$T/data/nemesis/jmk-updates/flags; PF=$T/data/property/persist.gen5w.hud.user.off
printf 'hud_on=0\n' > "$CF"; printf '# jmk flags seq=1\n' > "$FL"; uo
check "hud switch: hud_on=0 without hud_toggle -> user.off stays empty (today's behaviour)" uo_off 1
printf '# jmk flags seq=1\nhud_toggle=1\n' > "$FL"; uo
check "hud switch: hud_toggle=1 + hud_on=0 -> user.off=1, a change (rc 0)" [ "$UO_V/$UO_RC/$UO_CH" = "1/0/ persist.gen5w.hud.user.off=1" ]
n=$(grep -c '^persist.gen5w.hud.user.off=1' "$T/setprop.log"); uo
check "hud switch: the same again -> no change (rc 1), no second setprop" [ "$UO_RC/$(grep -c '^persist.gen5w.hud.user.off=1' "$T/setprop.log")" = "1/$n" ]
for v in 1 x ''; do
    printf 'hud_on=0\n' > "$CF"; uo; : > "$PF"
    if [ -n "$v" ]; then printf 'hud_on=%s\n' "$v" > "$CF"; else printf 'turn_word=1\n' > "$CF"; fi
    uo
    check "hud switch: hud_on=${v:-(no key)} -> user.off cleared (rc 0), its /data/property file gone" uo_gone
done
printf 'hud_on=0\n' > "$CF"; uo; rm -f "$CF"; uo
check "hud switch: no config file -> cleared (on)" uo_off 0
printf 'hud_on=0\n' > "$CF"; uo; printf '# jmk flags seq=1\nhud_toggle=0\n' > "$FL"; uo
check "hud switch: the server turns hud_toggle off -> cleared even with hud_on=0 still in the config" uo_off 0
printf '# jmk flags seq=1\nhud_toggle=1\n' > "$FL"; uo; printf 'hud_toggle=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"; uo
check "hud switch: the test car's flags-override hud_toggle=0 wins over the menu's flags" uo_off 0
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-TOGGLE-1 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/props"; svc
check "hud switch: the service sets user.off=1 and logs settings:" grep -qx 'persist.gen5w.hud.user.off=1' "$T/props"
check "  its log names the change" grep -rqs "settings:.*persist.gen5w.hud.user.off=1" "$T/data"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "hud switch: preuninstall clears user.off" grep -qx 'persist.gen5w.hud.user.off=' "$T/props"
# review 12-16 #3: the service's per-second switch check runs only while hud_toggle or navi_pri is on, on its first pass, and one pass after both went off
# (power=down here: apply_config does not run, so only the per-second path can set or clear). getprop of user.off is counted through a wrapping shim.
cat "$WORK/shims" > "$WORK/shims-count"
printf 'getprop() { case "$1" in persist.gen5w.hud.user.off) echo "x $JMK_HUD_LOOPS" >> "$JMK_HUD_TEST_ROOT/gp-user.n" ;; esac; case "$1" in sys.boot_completed) echo 1 ;; ro.build.product) echo NEEV.KOR.0000.V039.001.260902 ;; *) grep "^$1=" "$JMK_HUD_TEST_ROOT/props" 2>/dev/null | { IFS== read -r k v; echo "$v"; } ;; esac; }\n' >> "$WORK/shims-count"
loopc() { env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims-count JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE= JMK_HUD_LOOPS=$1 JMK_HUD_EVT_CMD="sleep 30" PATH="$WORK/fastbin:$PATH" sh "$P/svc/hud.sh" > "$WORK/out" 2>&1; }
APS=$T/data/local/tmp/jmk-autoplay/status; mkdir -p "${APS%/*}"   # this car's, not the one of the car before
mkdir -p "$T/data/nemesis/jmk-autoplay-hud"; touch "$T/data/nemesis/jmk-autoplay-hud/installed"   # the loop runs while installed (the preuninstall above took it away)
printf 'state=connected\npower=down\n' > "$APS"; printf '# jmk flags seq=1\n' > "$FL"; rm -f "$CF" "$T/gp-user.n"; loopc 3
check "#3 both flags off: user.off is read only by the start's apply_config and the first pass (<= 6 reads), not each second of the next two (16 before)" test "$(grep -c x "$T/gp-user.n" 2>/dev/null)" -le 6
printf '# jmk flags seq=1\nhud_toggle=1\n' > "$FL"; printf 'hud_on=0\n' > "$CF"; rm -f "$T/gp-user.n"; loopc 2
check "#3 hud_toggle=1 + hud_on=0: user.off is set" grep -qx 'persist.gen5w.hud.user.off=1' "$T/props"
GD=$(grep -c x "$T/gp-user.n" 2>/dev/null); GDL=$(grep -c "x [01]$" "$T/gp-user.n" 2>/dev/null);   # GDL: those from the first pass of the loop on (each pass counts JMK_HUD_LOOPS down first)
 printf 'state=connected\npower=up\n' > "$APS"; rm -f "$T/gp-user.n"; loopc 2
check "#3 hud_toggle=1: every tick of both passes reads it with the power up; with it down no pass does (audit D-02: $GD reads at the start, $GDL in the loop)" bash -c "[ \$(grep -c 'x [01]\$' '$T/gp-user.n') -ge 10 ] && [ $GDL = 0 ]"
printf '# jmk flags seq=1\n' > "$FL"; rm -f "$T/gp-user.n"; JMK_HUD_LOOPS=; loopc 1
check "#3 the service starts again with the flag off: its first pass clears user.off" bash -c "! grep -q '^persist.gen5w.hud.user.off=.' '$T/props'"
# pre-handover review 12-16 L1: the check above also passes through the start's apply_config (state active). In a state where apply_config never runs (locked:
# no profile), only the first pass (USER_PREV=1) can clear a user.off left from before this start.
{ grep -v '^persist.gen5w.hud.user.off=' "$T/props"; echo persist.gen5w.hud.user.off=1; } > "$T/props.n"; mv "$T/props.n" "$T/props"; mkdir -p "$T/data/property"; printf 1 > "$T/data/property/persist.gen5w.hud.user.off"; printf '# jmk flags seq=1\n' > "$FL"; rm -f "$T/gp-user.n"; PROFILE_LINE=profile=none loopc 1
check "#3 locked (no apply_config at the start), flag off: the first pass alone clears a user.off left from before" bash -c "[ \"\$(sed -n 's/^state=//p' '$T/data/nemesis/jmk-autoplay-hud/status')\" = locked ] && ! grep -q '^persist.gen5w.hud.user.off=.' '$T/props'"
# attacker review 12-17 F5: a service still running when the preuninstall takes "installed" away and clears the switches must not set them again in the
# rest of its 5 s pass (its per-second ticks did not look at "installed"). The shims' sleep plays the preuninstall at the second tick: installed, then the props.
{ cat "$WORK/shims"; printf '%s\n' 'sleep() { local n; [ "$1" = 1 ] || return 0; n=$(cat "$JMK_HUD_TEST_ROOT/f5.n" 2>/dev/null); n=$((n + 1)); echo $n > "$JMK_HUD_TEST_ROOT/f5.n"; [ "$n" = 2 ] && { rm -f "$JMK_HUD_TEST_ROOT/data/nemesis/jmk-autoplay-hud/installed"; grep -vE "^persist.gen5w.hud.(user.off|stock.off)=" "$JMK_HUD_TEST_ROOT/props" > "$JMK_HUD_TEST_ROOT/props.f5"; mv "$JMK_HUD_TEST_ROOT/props.f5" "$JMK_HUD_TEST_ROOT/props"; }; :; }'; } > "$WORK/shims-f5"
touch "$T/data/nemesis/jmk-autoplay-hud/installed"; printf '# jmk flags seq=1\nhud_toggle=1\nhud_stockoff=1\n' > "$FL"; printf 'hud_on=0\nstock_on=0\n' > "$CF"; rm -f "$T/f5.n"
env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims-f5 JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE= JMK_HUD_LOOPS=1 JMK_HUD_EVT_CMD="sleep 30" sh "$P/svc/hud.sh" > "$WORK/out" 2>&1
check "F5 (attacker review 12-17): installed gone at the 2nd tick -> the service sets no switch again (ticks $(cat "$T/f5.n" 2>/dev/null) of 5)" bash -c "[ \"\$(cat '$T/f5.n')\" -ge 2 ] && ! grep -qE '^persist.gen5w.hud.(user.off|stock.off)=.' '$T/props'"
rm -f "$CF" "$T/gp-user.n" "$T/data/nemesis/jmk-autoplay-hud/installed"; printf 'state=connected\npower=up\n' > "$APS"
# 0.7.1: hud_judge (opt-in, default OFF) has no property: hud-step reads the flag from the flags files (review 12-16 #1: an update's preuninstall clears our
# properties before the new builds run). The settings service writes nothing for it, and a judge.on left by a 0.7.1 test build is cleared like the other stale ones.
judge_prop() { JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" JMK_HUD_PKG="$P" PKG="$P" sh -c '. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-settings.sh"; changed=; step_flags; user_props; getprop persist.gen5w.hud.judge.on'; }
printf '# jmk flags seq=1\nhud_judge=1\n' > "$FL"; check "hud_judge=1: the settings service writes no judge property (hud-step reads the flag itself)" [ -z "$(judge_prop)" ]
printf '# jmk flags seq=1\n' > "$FL"
check "hud_judge: judge.on is a stale property, cleared on uninstall (lp-common.sh STALE_PROPS)" grep -qE '^STALE_PROPS=".* persist\.gen5w\.hud\.judge\.on[ "]' "$P/scripts/lp-common.sh"
# 0.7.1 (PROCESS-FLOWS 6y): navi_pri=stock in the MAP config -> persist.gen5w.hud.pri.stock, only under the server flag navi_pri=1 (default OFF); the same one writer as user.off
np() {   # np: one user_props call; NP_RC / NP_CH / NP_V / NP_U = its answer, $changed, pri.stock and user.off after it
    local out; out=$(JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" JMK_HUD_PKG="$P" PKG="$P" sh -c '. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-settings.sh"; changed=; user_props; echo "$?|$changed|$(getprop persist.gen5w.hud.pri.stock)|$(getprop persist.gen5w.hud.user.off)"')
    NP_RC=${out%%|*}; out=${out#*|}; NP_CH=${out%%|*}; out=${out#*|}; NP_V=${out%%|*}; NP_U=${out#*|}
}
np_off() { [ -z "$NP_V" ] && [ "$NP_RC" = "$1" ]; }
car navipri; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/nemesis/jmk-autoplay-hud"
CF=$T/data/local/tmp/jmk-autoplay-hud/config; FL=$T/data/nemesis/jmk-updates/flags; NF=$T/data/property/persist.gen5w.hud.pri.stock
printf '# jmk flags seq=1\n' > "$FL"; printf 'hud_on=1\n' > "$CF"; np
printf 'navi_pri=stock\n' > "$CF"; np
check "navi_pri: navi_pri=stock without the flag -> pri.stock stays empty (today's behaviour), no change" np_off 1
printf '# jmk flags seq=1\nnavi_pri=1\n' > "$FL"; np
check "navi_pri: flag navi_pri=1 + navi_pri=stock -> pri.stock=1, a change (rc 0)" [ "$NP_V/$NP_RC/$NP_CH" = "1/0/ persist.gen5w.hud.pri.stock=1" ]
check "  user.off is not touched by it" [ -z "$NP_U" ]
n=$(grep -c '^persist.gen5w.hud.pri.stock=1' "$T/setprop.log"); np
check "navi_pri: the same again -> no change (rc 1), no second setprop" [ "$NP_RC/$(grep -c '^persist.gen5w.hud.pri.stock=1' "$T/setprop.log")" = "1/$n" ]
for v in phone x STOCK ''; do
    printf 'navi_pri=stock\n' > "$CF"; np; : > "$NF"
    if [ -n "$v" ]; then printf 'navi_pri=%s\n' "$v" > "$CF"; else printf 'turn_word=1\n' > "$CF"; fi
    np
    check "navi_pri: navi_pri=${v:-(no key)} -> pri.stock cleared (rc 0), its /data/property file gone" eval 'np_off 0 && [ ! -e "$NF" ]'
done
printf 'navi_pri=stock\n' > "$CF"; np; rm -f "$CF"; np
check "navi_pri: no config file -> cleared (phone)" np_off 0
printf 'navi_pri=stock\n' > "$CF"; np; printf '# jmk flags seq=1\nnavi_pri=0\n' > "$FL"; np
check "navi_pri: the server turns navi_pri off -> cleared even with navi_pri=stock still in the config" np_off 0
printf '# jmk flags seq=1\nnavi_pri=1\n' > "$FL"; np; printf 'navi_pri=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"; np
check "navi_pri: the test car's flags-override navi_pri=0 wins over the menu's flags" np_off 0
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
printf '# jmk flags seq=1\nnavi_pri=1\nhud_toggle=1\n' > "$FL"; printf 'navi_pri=stock\nhud_on=0\n' > "$CF"; np
check "navi_pri + hud switch together: both set in one call, one answer" [ "$NP_V/$NP_U/$NP_RC" = "1/1/0" ]
printf 'navi_pri=phone\nhud_on=0\n' > "$CF"; np
check "  navi_pri=phone clears only pri.stock" [ "$NP_V/$NP_U/$NP_RC" = "/1/0" ]
# 0.7.1 (6y.2, "1순위 폰 · 2순위 없음"): stock_on=0 in the MAP config -> persist.gen5w.hud.stock.off, only under the server flag hud_stockoff=1 (default OFF)
so() { SO_V=$(JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" JMK_HUD_PKG="$P" PKG="$P" sh -c '. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-settings.sh"; changed=; user_props; echo "$?|$changed|$(getprop persist.gen5w.hud.stock.off)|$(getprop persist.gen5w.hud.pri.stock)|$(getprop persist.gen5w.hud.user.off)"'); }
printf '# jmk flags seq=1\n' > "$FL"; printf 'hud_on=1\n' > "$CF"; so   # what the blocks above left is cleared first
printf 'stock_on=0\n' > "$CF"; so
check "stockoff: stock_on=0 without the flag -> stock.off stays empty (today), no change" [ "$SO_V" = "1||||" ]
printf '# jmk flags seq=1\nhud_stockoff=1\n' > "$FL"; so
check "stockoff: flag hud_stockoff=1 + stock_on=0 -> stock.off=1 only, a change" [ "$SO_V" = "0| persist.gen5w.hud.stock.off=1|1||" ]
so; check "stockoff: the same again -> no change" [ "$SO_V" = "1||1||" ]
for v in 1 x '' OFF; do
    printf 'stock_on=0\n' > "$CF"; so
    if [ -n "$v" ]; then printf 'stock_on=%s\n' "$v" > "$CF"; else printf 'turn_word=1\n' > "$CF"; fi
    so; check "stockoff: stock_on=${v:-(no key)} -> stock.off cleared" [ "$SO_V" = "0| persist.gen5w.hud.stock.off=(cleared)|||" ]
done
printf 'stock_on=0\n' > "$CF"; so; printf '# jmk flags seq=1\nhud_stockoff=0\n' > "$FL"; so
check "stockoff: the server turns hud_stockoff off -> cleared even with stock_on=0 in the config" [ "$SO_V" = "0| persist.gen5w.hud.stock.off=(cleared)|||" ]
printf '# jmk flags seq=1\nhud_stockoff=1\n' > "$FL"; so; printf 'hud_stockoff=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"; so
check "stockoff: the test car's flags-override hud_stockoff=0 wins" [ "$SO_V" = "0| persist.gen5w.hud.stock.off=(cleared)|||" ]
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
printf '# jmk flags seq=1\nhud_stockoff=1\nnavi_pri=1\nhud_toggle=1\n' > "$FL"; printf 'stock_on=0\nnavi_pri=stock\nhud_on=1\n' > "$CF"; so
check "stockoff + navi_pri: each property from its own key (NaviPri lets stock.off win)" [ "${SO_V#*|*|}" = "1|1|" ]
# 0.8.0 (6y.3, owner 12-18 decisions 295a8100): slanes_on=1 in the MAP config -> persist.gen5w.hud.slanes.on, only under the server flag hud_slanes=1 (default OFF)
sl() { SL_V=$(JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" JMK_HUD_PKG="$P" PKG="$P" sh -c '. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-settings.sh"; changed=; user_props; echo "$?|$changed|$(getprop persist.gen5w.hud.slanes.on)|$(getprop persist.gen5w.hud.stock.off)"'); }
printf '# jmk flags seq=1\n' > "$FL"; printf 'hud_on=1\n' > "$CF"; sl   # what the blocks above left is cleared first
printf 'slanes_on=1\n' > "$CF"; sl
check "slanes: slanes_on=1 without the flag -> slanes.on stays empty (today), no change" [ "$SL_V" = "1|||" ]
printf '# jmk flags seq=1\nhud_slanes=0\n' > "$FL"; sl
check "slanes: flag hud_slanes=0 + slanes_on=1 -> empty, no change" [ "$SL_V" = "1|||" ]
printf '# jmk flags seq=1\nhud_slanes=1\n' > "$FL"; printf 'turn_word=1\n' > "$CF"; sl
check "slanes: flag on, no slanes_on key -> empty, no change (a switched-off car)" [ "$SL_V" = "1|||" ]
printf 'slanes_on=1\n' > "$CF"; sl
check "slanes: flag hud_slanes=1 + slanes_on=1 -> slanes.on=1 only, a change" [ "$SL_V" = "0| persist.gen5w.hud.slanes.on=1|1|" ]
sl; check "slanes: the same again -> no change" [ "$SL_V" = "1||1|" ]
for v in 0 x '' ON; do
    printf 'slanes_on=1\n' > "$CF"; sl
    if [ -n "$v" ]; then printf 'slanes_on=%s\n' "$v" > "$CF"; else printf 'turn_word=1\n' > "$CF"; fi
    sl; check "slanes: slanes_on=${v:-(no key)} -> slanes.on cleared" [ "$SL_V" = "0| persist.gen5w.hud.slanes.on=(cleared)||" ]
done
printf 'slanes_on=1\n' > "$CF"; sl; printf '# jmk flags seq=1\nhud_slanes=0\n' > "$FL"; sl
check "slanes: the server turns hud_slanes off -> cleared even with slanes_on=1 in the config" [ "$SL_V" = "0| persist.gen5w.hud.slanes.on=(cleared)||" ]
printf '# jmk flags seq=1\nhud_slanes=1\n' > "$FL"; sl; printf 'hud_slanes=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"; sl
check "slanes: the test car's flags-override hud_slanes=0 wins" [ "$SL_V" = "0| persist.gen5w.hud.slanes.on=(cleared)||" ]
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
# 6y.4 (owner 12-19): the recommendation, persist.gen5w.hud.slanes.rec, only when hud_slanes=1, slanes_on=1, slanes_rec=1 and the kill switch hud_slrec is not 0
sr() { SR_V=$(JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" JMK_HUD_PKG="$P" PKG="$P" sh -c '. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-settings.sh"; changed=; user_props; echo "$(getprop persist.gen5w.hud.slanes.on)|$(getprop persist.gen5w.hud.slanes.rec)|$([ -f "$JMK_HUD_TEST_ROOT/data/property/persist.gen5w.hud.slanes.rec" ] && echo f)"'); }
printf '# jmk flags seq=1\nhud_slanes=1\n' > "$FL"; printf 'slanes_on=1\n' > "$CF"; sr
check "slanes rec: slanes_rec absent (= 0) -> slanes.on=1, no recommendation" [ "$SR_V" = "1||" ]
printf 'slanes_on=1\nslanes_rec=0\n' > "$CF"; sr
check "slanes rec: slanes_rec=0 -> no recommendation" [ "$SR_V" = "1||" ]
printf 'slanes_on=1\nslanes_rec=1\n' > "$CF"; sr
check "slanes rec: hud_slanes=1 + slanes_on=1 + slanes_rec=1 -> slanes.rec=1 (and its /data/property file)" [ "$SR_V" = "1|1|f" ]
printf 'slanes_on=0\nslanes_rec=1\n' > "$CF"; sr
check "slanes rec: slanes_on=0 + slanes_rec=1 -> no recommendation (cleared, no file), no slanes.on" [ "$SR_V" = "||" ]
printf 'slanes_on=1\nslanes_rec=1\n' > "$CF"; sr; printf '# jmk flags seq=1\nhud_slanes=1\nhud_slrec=0\n' > "$FL"; sr
check "slanes rec: the server's kill switch hud_slrec=0 -> cleared; the white lanes stay (slanes.on=1)" [ "$SR_V" = "1||" ]
printf '# jmk flags seq=1\nhud_slanes=1\nhud_slrec=1\n' > "$FL"; sr
check "slanes rec: hud_slrec=1 -> the recommendation again" [ "$SR_V" = "1|1|f" ]
printf '# jmk flags seq=1\nhud_slanes=0\nhud_slrec=1\n' > "$FL"; sr
check "slanes rec: hud_slanes=0 -> no recommendation even with slanes_rec=1 and hud_slrec=1" [ "$SR_V" = "||" ]
printf '# jmk flags seq=1\nhud_slanes=1\n' > "$FL"; sr; printf 'hud_slanes=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"; sr
check "slanes rec: the test car's flags-override hud_slanes=0 wins" [ "$SR_V" = "||" ]
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
printf '# jmk flags seq=1\nhud_slanes=1\nhud_stockoff=1\n' > "$FL"; printf 'slanes_on=1\nstock_on=0\n' > "$CF"; sl
check "slanes + stockoff: each property from its own key" [ "${SL_V#*|*|}" = "1|1" ]
printf '# jmk flags seq=1\nhud_stockoff=1\nhud_slanes=1\n' > "$FL"; printf 'stock_on=0\nslanes_on=1\nslanes_rec=1\n' > "$CF"; : > "$T/props"; echo boot-STOCKOFF-1 > "$T/proc/sys/kernel/random/boot_id"; svc
check "stockoff: the service sets stock.off=1 and logs settings:" bash -c "grep -qx 'persist.gen5w.hud.stock.off=1' '$T/props' && grep -rqs 'settings:.*persist.gen5w.hud.stock.off=1' '$T/data'"
check "slanes rec: the service sets slanes.rec=1 (slanes_rec=1 in the config)" bash -c "grep -qx 'persist.gen5w.hud.slanes.rec=1' '$T/props' && grep -rqs 'settings:.*persist.gen5w.hud.slanes.rec=1' '$T/data'"
check "slanes: the service sets slanes.on=1 and logs settings:" bash -c "grep -qx 'persist.gen5w.hud.slanes.on=1' '$T/props' && grep -rqs 'settings:.*persist.gen5w.hud.slanes.on=1' '$T/data'"
check "slanes: hud_slanes is in apply_config's flag signature and in the service's per-second condition" bash -c "grep -q '|hud_slanes\*|hud_stockoff\*) sig=' '$P/scripts/lp-settings.sh' && grep -q 'flag_get hud_slanes' '$P/svc/hud.sh'"
check "stockoff: hud_stockoff is in apply_config's flag signature and in the service's per-second condition" bash -c "grep -q '|hud_stockoff\*) sig=' '$P/scripts/lp-settings.sh' && grep -q 'flag_get hud_stockoff' '$P/svc/hud.sh'"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "stockoff: preuninstall clears stock.off (USER_PROPS in H41_PROPS)" grep -qx 'persist.gen5w.hud.stock.off=' "$T/props"
check "slanes: preuninstall clears slanes.on (USER_PROPS in H41_PROPS)" grep -qx 'persist.gen5w.hud.slanes.on=' "$T/props"
check "slanes rec: preuninstall clears slanes.rec (USER_PROPS in H41_PROPS)" bash -c "[ \"\$(grep '^persist.gen5w.hud.slanes.rec=' '$T/props' | tail -n 1)\" = 'persist.gen5w.hud.slanes.rec=' ] && [ ! -e '$T/data/property/persist.gen5w.hud.slanes.rec' ]"
car navipri2; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/nemesis/jmk-autoplay-hud"
CF=$T/data/local/tmp/jmk-autoplay-hud/config; FL=$T/data/nemesis/jmk-updates/flags; NF=$T/data/property/persist.gen5w.hud.pri.stock
printf '# jmk flags seq=1\nnavi_pri=1\n' > "$FL"
printf 'navi_pri=stock\nhud_on=1\n' > "$CF"; : > "$T/props"; echo boot-NAVIPRI-1 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri: the service sets pri.stock=1 and logs settings:" grep -qx 'persist.gen5w.hud.pri.stock=1' "$T/props"
check "  its log names the change" grep -rqs "settings:.*persist.gen5w.hud.pri.stock=1" "$T/data"
mkdir -p "$T/data/data/com.mnsoft.navi/files"; echo "stock 5" > "$T/data/data/com.mnsoft.navi/files/jmk-navi-pri"; echo x > "$T/data/data/com.mnsoft.navi/files/jmk-navi-pri.tmp"; echo "stock 1 2 b" > "$T/data/data/com.mnsoft.navi/files/jmk-navi-pri.who"; echo x > "$T/data/data/com.mnsoft.navi/files/jmk-navi-pri.who.tmp"; echo keep > "$T/data/data/com.mnsoft.navi/files/stock.db"
mkdir -p "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud"; printf 'id=jmk-autoplay-hud\n' > "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud/NEMESIS.data"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "navi_pri: preuninstall of an update clears pri.stock and removes the navigation's value too (uninstall audit 12-17, 3: an older version has no code that knows it)" bash -c "grep -qx 'persist.gen5w.hud.pri.stock=' '$T/props' && [ ! -e '$T/data/data/com.mnsoft.navi/files/jmk-navi-pri' ] && [ ! -e '$T/data/data/com.mnsoft.navi/files/jmk-navi-pri.tmp' ] && [ \"\$(cat '$T/data/data/com.mnsoft.navi/files/stock.db')\" = keep ]"
check "preuninstall order (uninstall audit 12-17, 4 and 5): installed goes, then the switches are cleared, then the navigation's value goes" bash -c "U='$here/../package/scripts/preuninstall.sh'; a=\$(grep -n '^rm -f \"\$STORE/installed\"\$' \"\$U\" | cut -d: -f1); b=\$(grep -n '^leafia_props_clear\$' \"\$U\" | cut -d: -f1); c=\$(grep -n '^for f in .*jmk-navi-pri' \"\$U\" | cut -d: -f1); [ -n \"\$a\" ] && [ -n \"\$b\" ] && [ -n \"\$c\" ] && [ \$a -lt \$b ] && [ \$b -lt \$c ] && [ \$(grep -c 'jmk-navi-pri' \"\$U\") = 1 ]"
check "  and who said it (6z.6)" bash -c "! ls '$T/data/data/com.mnsoft.navi/files' | grep -q jmk-navi-pri"
echo "stock 6" > "$T/data/data/com.mnsoft.navi/files/jmk-navi-pri"
rm -rf "$T/data/local/tmp/nemesis"; printf 'nemesis\0uninstall\0jmk-autoplay-hud\0' > "$T/parent.cmdline"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "navi_pri: preuninstall of a real uninstall removes jmk-navi-pri and its .tmp, the stock's files stay" bash -c "[ ! -e '$T/data/data/com.mnsoft.navi/files/jmk-navi-pri' ] && [ ! -e '$T/data/data/com.mnsoft.navi/files/jmk-navi-pri.tmp' ] && [ \"\$(cat '$T/data/data/com.mnsoft.navi/files/stock.db')\" = keep ]"
rm -f "$T/parent.cmdline"
# uninstall audit 12-17, 5 (LIFECYCLE 3 / 6 / 7): the round trip. Every server flag the settings service reads turned to the side that sets its property, every MAP
# config switch on (hud_on=0, navi_pri=stock, stock_on=0, every knob), the navigation's value file; one service pass sets them all; a real uninstall leaves 0.
car rt; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/data/com.mnsoft.navi/files" "$T/data/nemesis/jmk-autoplay-hud"
RTF=$T/data/nemesis/jmk-updates/flags; RTC=$T/data/local/tmp/jmk-autoplay-hud/config
grep -o 'flag_get [a-z0-9_]*)" = [01]' "$P/scripts/lp-settings.sh" | sort -u | sed 's/^flag_get \([a-z0-9_]*\))" = \([01]\)$/\1=\2/' > "$RTF"
grep -oh 'flag_is_off hud_[a-z0-9_]*' "$P/scripts/lp-settings.sh" | sort -u | sed 's/^flag_is_off \(.*\)$/\1=0/' >> "$RTF"   # next batch: the switches that ship ON
printf 'hud_aablank_ms=900\n' >> "$RTF"
printf 'hud_slrec=1\n' >> "$RTF"   # 6y.4: the kill switch is read as "not 0" (absent = on)
printf 'hud_on=0\nnavi_pri=stock\nstock_on=0\nlog=1\nlane_log=1\nlane_dist=200\ncp_lanes=1\ncp_keepbt=1\nar_dist=500\nar_speed=1\nar_low_kmh=30\nar_low_m=300\nar_high_kmh=80\nar_high_m=900\nturn_word=1\n' > "$RTC"
echo "stock 7 b1" > "$T/data/data/com.mnsoft.navi/files/jmk-navi-pri"; echo x > "$T/data/data/com.mnsoft.navi/files/jmk-navi-pri.tmp"
echo boot-RT1 > "$T/proc/sys/kernel/random/boot_id"; svc
rt_on() { grep -E '^persist\.(gen5w\.hud|leafia)\.[^=]*=.' "$T/props" | wc -l | tr -d ' '; }
RT_N=$(rt_on)
check "round trip: one service pass sets the switches (flags $(wc -l < "$RTF" | tr -d ' '), $RT_N properties on, user.off / pri.stock / stock.off among them)" bash -c "[ $RT_N -ge 40 ] && grep -qx 'persist.gen5w.hud.user.off=1' '$T/props' && grep -qx 'persist.gen5w.hud.pri.stock=1' '$T/props' && grep -qx 'persist.gen5w.hud.stock.off=1' '$T/props'"
check "round trip: each flag the settings service reads is in the flags file (a new flag without a line here would be missed)" bash -c "for n in \$(grep -o 'flag_get [a-z0-9_]*' '$P/scripts/lp-settings.sh' | sed 's/^flag_get //' | sort -u); do grep -q \"^\$n=\" '$RTF' || { echo \"missing \$n\"; exit 1; }; done; grep -qx 'hud_stockoff=1' '$RTF'"
check "round trip: each switch read by flag_is_off is in the flags file, and there is one" bash -c "n=0; for f in \$(grep -oh 'flag_is_off hud_[a-z0-9_]*' '$P/scripts/lp-settings.sh' | sed 's/^flag_is_off //' | sort -u); do grep -qx \"\$f=0\" '$RTF' || exit 1; n=\$((n+1)); done; [ \$n -ge 2 ]"
printf 'nemesis\0uninstall\0jmk-autoplay-hud\0' > "$T/parent.cmdline"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1; rm -f "$T/parent.cmdline"
check "round trip: after a real uninstall 0 of the $RT_N properties keep a value" test "$(rt_on)" = 0
check "  no /data/property file of ours" bash -c "! ls '$T/data/property' 2>/dev/null | grep -qE '^persist\.(gen5w\.hud|leafia)\.'"
check "  the navigation's value and its .tmp are gone, STORE is gone" bash -c "[ ! -e '$T/data/data/com.mnsoft.navi/files/jmk-navi-pri' ] && [ ! -e '$T/data/data/com.mnsoft.navi/files/jmk-navi-pri.tmp' ] && [ ! -d '$T/data/nemesis/jmk-autoplay-hud' ]"
# the controller goes (LIFECYCLE 6): MAP's real uninstall takes its config and flags away; the HUD service clears what the menu turned on at its next pass
car rt2; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/nemesis/jmk-autoplay-hud"
RTF=$T/data/nemesis/jmk-updates/flags; RTC=$T/data/local/tmp/jmk-autoplay-hud/config
printf 'hud_toggle=1\nnavi_pri=1\nhud_stockoff=1\nhud_slanes=1\n' > "$RTF"; printf 'hud_on=0\nnavi_pri=stock\nstock_on=0\nslanes_on=1\n' > "$RTC"; echo boot-RT2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "round trip, menu removed: before, user.off / pri.stock / stock.off are 1" bash -c "grep -qx 'persist.gen5w.hud.user.off=1' '$T/props' && grep -qx 'persist.gen5w.hud.pri.stock=1' '$T/props' && grep -qx 'persist.gen5w.hud.stock.off=1' '$T/props'"
rm -f "$RTF" "$RTC"; echo boot-RT3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "round trip, menu removed: the next service pass clears all three (no config, no flags)" bash -c "! grep -qE '^persist.gen5w.hud.(user.off|pri.stock|stock.off)=.' '$T/props'"
check "round trip, menu removed (6y.3): slanes.on was 1 and is cleared too" bash -c "grep -qx 'persist.gen5w.hud.slanes.on=' '$T/props'"
# 6y / 6w: navi_pri=ok|no and toggle=ok|no in the status: capability only, from the mounted results. One phone judgement for both (phone_reader_ok): every patched
# phone guidance app (HKMC_GPM / HKMC_DiPO, at least one) mounted with PhoneGate + offNoClear; navi_pri also needs the writer in the navigation
car npc; post; HS=$T/data/nemesis/jmk-autoplay-hud
check "navi_pri status: postinstall (state=reboot) -> navi_pri=no, the line is always there" test "$(st navi_pri)" = no
check "  toggle=no too" test "$(st toggle)" = no
check "  stockoff=no too (6y.2), the line is always there" test "$(st stockoff)" = no
check "  slanes=no too (6y.3), the line is always there" test "$(st slanes)" = no
NPAPPS="HKMC_GPM HKMC_DiPO HKMC_Navi_ExSL"
npodex() {   # npodex <navi: w|-> <gpm: r|c|-> <dipo: r|->: fake mounted results; w = the writer class, r = PhoneGate (the value's path + offNoClear), c = a PhoneGate without offNoClear
    mkdir -p "$T/system/app"
    { printf 'dex\n035\0'; case "$1" in w|s|l) printf 'Lcom/jmk/hud/NaviPri;\0/data/data/com.mnsoft.navi/files/jmk-navi-pri\0' ;; esac; case "$1" in s|l) printf 'persist.gen5w.hud.stock.off\0' ;; esac; [ "$1" = l ] && printf 'persist.gen5w.hud.slanes.on\0'; [ "$1" = L ] && printf 'persist.gen5w.hud.slanes.on\0'; printf 'Lcom/mnsoft/navi/NativeCall;\0'; } > "$T/system/app/HKMC_Navi_ExSL.odex"
    { printf 'dex\n035\0'; [ "$2" = r ] && printf 'Lcom/jmk/hud/PhoneGate;\0/data/data/com.mnsoft.navi/files/jmk-navi-pri\0offNoClear\0'; [ "$2" = c ] && printf 'Lcom/jmk/hud/PhoneGate;\0/data/data/com.mnsoft.navi/files/jmk-navi-pri\0'; } > "$T/system/app/HKMC_GPM.odex"
    { printf 'dex\n035\0'; [ "$3" = r ] && printf 'Lcom/jmk/hud/PhoneGate;\0/data/data/com.mnsoft.navi/files/jmk-navi-pri\0offNoClear\0'; } > "$T/system/app/HKMC_DiPO.odex"
}
nplps() { LPS="wrapper=1 safe=0"; for a in $NPAPPS; do LPS="$LPS
/system/app/$a.odex ${1:-mounted}"; done; LPS="$LPS
/system/lib/libautoreceiver_infobank.so mounted"; export LPS; }
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO,HKMC_Navi_ExSL libs=libautoreceiver_infobank.so knobs=log via=stock" STALE_LINE=stale=none STALE_RC=0
echo boot-NP1 > "$T/proc/sys/kernel/random/boot_id"; npodex w r r; nplps; svc
check "navi_pri status: active, the navigation writes, GPM and DiPO read -> navi_pri=ok, toggle=ok" test "$(st state)/$(st navi_pri)/$(st toggle)" = active/ok/ok
check "  the other lines are as before (vals=1, lhold=1, set=p1)" test "$(st vals)/$(st lhold)/$(st set)" = 1/1/p1
check "  stockoff=no: this NaviPri does not read stock.off (a set h44 navigation result)" test "$(st stockoff)" = no
check "  slanes=no: the navigation has no StockLanes (set h46 and older)" test "$(st slanes)" = no
npodex s r r; echo boot-NP1s > "$T/proc/sys/kernel/random/boot_id"; svc
check "stockoff status (6y.2): active, the navigation reads stock.off, GPM and DiPO read -> stockoff=ok, navi_pri=ok, toggle=ok" test "$(st state)/$(st stockoff)/$(st navi_pri)/$(st toggle)" = active/ok/ok/ok
npodex s r -; echo boot-NP1t > "$T/proc/sys/kernel/random/boot_id"; svc
check "stockoff status: one phone app without the reader -> stockoff=no (the same condition as navi_pri)" test "$(st stockoff)/$(st navi_pri)" = no/no
npodex s r r; nplps unmounted; echo boot-NP1u > "$T/proc/sys/kernel/random/boot_id"; svc
check "stockoff status: failed (taken down at boot) -> no" test "$(st state)/$(st stockoff)" = failed/no
nplps
npodex l r r; echo boot-NP1l > "$T/proc/sys/kernel/random/boot_id"; svc
check "slanes status (6y.3): active, the navigation reads slanes.on -> slanes=ok (stockoff=ok, navi_pri=ok as before)" test "$(st state)/$(st slanes)/$(st stockoff)/$(st navi_pri)" = active/ok/ok/ok
npodex L - -; echo boot-NP1L > "$T/proc/sys/kernel/random/boot_id"; svc
check "slanes status: no phone reader needed (StockLanes gates nothing of the phone's) -> slanes=ok, navi_pri=no" test "$(st state)/$(st slanes)/$(st navi_pri)" = active/ok/no
npodex l r r; nplps unmounted; echo boot-NP1lu > "$T/proc/sys/kernel/random/boot_id"; svc
check "slanes status: failed (taken down at boot) -> no" test "$(st state)/$(st slanes)" = failed/no
nplps
npodex - r r; echo boot-NP2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: the navigation result without the writer -> no (toggle=ok: the phone side is gated)" test "$(st state)/$(st navi_pri)/$(st toggle)" = active/no/ok
npodex w r -; echo boot-NP3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: one phone app without the reader (DiPO) -> no, toggle=no" test "$(st navi_pri)/$(st toggle)" = no/no
check "  its log names the app" grep -qs "no phone reader: the mounted HKMC_DiPO has no PhoneGate reader" "$T/data/nemesis/jmk-autoplay-hud.log"
npodex w c r; echo boot-NP4 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: a PhoneGate without offNoClear (built before the gate's hooks) -> no, toggle=no" test "$(st navi_pri)/$(st toggle)" = no/no
npodex w r r; export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO libs=libautoreceiver_infobank.so knobs=log via=stock"; echo boot-NP5 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: the profile does not patch the navigation -> no (toggle=ok)" test "$(st state)/$(st navi_pri)/$(st toggle)" = active/no/ok
export PROFILE_LINE="profile=p1 parts=a apps=HKMC_Navi_ExSL libs= knobs=log via=stock"; NPAPPS=HKMC_Navi_ExSL; nplps; echo boot-NP6 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: only the navigation patched (no phone app reads) -> no, toggle=no" test "$(st state)/$(st navi_pri)/$(st toggle)" = active/no/no
check "  its log names the app the profile leaves stock" grep -qs "no phone reader: the profile does not patch HKMC_GPM" "$T/data/nemesis/jmk-autoplay-hud.log"
export PROFILE_LINE="profile=p1 parts=a apps=HKMC_DiPO,HKMC_Navi_ExSL libs= knobs=log via=stock"; NPAPPS="HKMC_DiPO HKMC_Navi_ExSL"; nplps; npodex w - r; echo boot-NP6b > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: the profile patches CarPlay only (DiPO reads, AA left stock: not proved silent on every build) -> navi_pri=no, toggle=no" test "$(st state)/$(st navi_pri)/$(st toggle)" = active/no/no
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO,Iap2ServerApp,PhoneProjection,HKMC_Navi_ExSL libs= knobs=log via=stock"; NPAPPS="HKMC_GPM HKMC_DiPO Iap2ServerApp PhoneProjection HKMC_Navi_ExSL"; nplps
npodex w r r; printf 'dex\n035\0' > "$T/system/app/Iap2ServerApp.odex"; cp "$T/system/app/Iap2ServerApp.odex" "$T/system/app/PhoneProjection.odex"; echo boot-NP6c > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: Iap2ServerApp / PhoneProjection patched without PhoneGate (they send no guidance to the cluster) -> navi_pri=ok, toggle=ok" test "$(st state)/$(st navi_pri)/$(st toggle)" = active/ok/ok
NPAPPS="HKMC_GPM HKMC_DiPO HKMC_Navi_ExSL"; npodex w r r; export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO,HKMC_Navi_ExSL libs=libautoreceiver_infobank.so knobs=log via=stock"
nplps unmounted; echo boot-NP7 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: failed (taken down at boot) -> no, even with the right files (toggle=no)" test "$(st state)/$(st navi_pri)/$(st toggle)" = failed/no/no
nplps; LPS="wrapper=1 safe=1"; export LPS; echo boot-NP8 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: NEMESIS safe mode -> no (toggle=no)" test "$(st state)/$(st navi_pri)/$(st toggle)" = safe/no/no
nplps; export STALE_LINE=stale=HKMC_Navi_ExSL STALE_RC=12; echo boot-NP9 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: a stale mount (the stock file) -> no (toggle=no)" test "$(st state)/$(st navi_pri)/$(st toggle)" = failed/no/no
export STALE_LINE=stale=none STALE_RC=0 PROFILE_LINE=profile=none; echo boot-NP10 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: locked (no profile) -> no (toggle=no)" test "$(st state)/$(st navi_pri)/$(st toggle)" = locked/no/no
rm -f "$T/system/app/HKMC_GPM.odex"; export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO,HKMC_Navi_ExSL libs=libautoreceiver_infobank.so knobs=log via=stock"; echo boot-NP11 > "$T/proc/sys/kernel/random/boot_id"; svc
check "navi_pri status: a result file that cannot be read -> no (toggle=no)" test "$(st navi_pri)/$(st toggle)" = no/no
check "navi_pri status: the judgement reads the mounted results with grep -q only (no guess from names; the car's toolbox)" bash -c "grep -q \"grep -q 'Lcom/jmk/hud/NaviPri;'\" '$here/../package/scripts/lp-status.sh' && grep -q \"PG_CLASS='Lcom/jmk/hud/PhoneGate;'\" '$here/../package/scripts/lp-status.sh' && grep -q 'grep -q \"\$PG_CLASS\"' '$here/../package/scripts/lp-status.sh'"
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO libs=libautoreceiver_infobank.so knobs=log lane_dist cp_lanes cp_keepbt ar_dist ar_speed ar_low_kmh ar_low_m ar_high_kmh ar_high_m turn_word via=stock" STALE_LINE=stale=none STALE_RC=0
# 0.7.1 (6w): toggle=ok|no on its own (no navigation in the profile): ok only when active and every patched phone app carries the reader (PhoneGate with offNoClear)
car tg; mkdir -p "$T/system/app"
printf 'dey\n..Lcom/jmk/hud/PhoneGate;..offNoClear..' > "$T/system/app/HKMC_GPM.odex"; cp "$T/system/app/HKMC_GPM.odex" "$T/system/app/HKMC_DiPO.odex"
post
check "toggle: postinstall (state reboot) -> toggle=no" [ "$(st state)/$(st toggle)" = "reboot/no" ]
echo boot-TG > "$T/proc/sys/kernel/random/boot_id"; svc
check "toggle: active, GPM and DiPO mounted with the reader -> toggle=ok (navi_pri=no: the navigation is not patched)" [ "$(st state)/$(st toggle)/$(st navi_pri)" = "active/ok/no" ]
printf 'dey\n..Lcom/jmk/hud/PhoneGate;..userOff..' > "$T/system/app/HKMC_DiPO.odex"; svc   # a PhoneGate without the HUD switch's hooks (no offNoClear)
check "toggle: active, the mounted DiPO has no reader (a table result of an older set) -> toggle=no" [ "$(st state)/$(st toggle)" = "active/no" ]
check "  its log names the app" grep -qs "no phone reader: the mounted HKMC_DiPO has no PhoneGate reader" "$T/data/nemesis/jmk-autoplay-hud.log"
cp "$T/system/app/HKMC_GPM.odex" "$T/system/app/HKMC_DiPO.odex"
export PROFILE_LINE="profile=p1 parts=a apps=HKMC_DiPO libs= knobs=log via=stock" LPS=$'wrapper=1 safe=0\n/system/app/HKMC_DiPO.odex mounted'; svc
check "toggle: active, the profile patches CarPlay only (HKMC_DiPO with the reader, HKMC_GPM stock) -> toggle=no" [ "$(st state)/$(st toggle)" = "active/no" ]
check "  its log names HKMC_GPM" grep -qs "no phone reader: the profile does not patch HKMC_GPM" "$T/data/nemesis/jmk-autoplay-hud.log"
printf 'dey\n..stock..' > "$T/system/app/HKMC_DiPO.odex"; svc
check "toggle: active, CarPlay only and its result has no reader either -> toggle=no" [ "$(st state)/$(st toggle)" = "active/no" ]
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO libs=libautoreceiver_infobank.so knobs=log via=stock" LPS=$'wrapper=1 safe=1\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted'; svc
check "toggle: NEMESIS safe mode -> toggle=no" [ "$(st state)/$(st toggle)" = "safe/no" ]
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted'; export PROFILE_LINE="profile=none"; svc
check "toggle: locked (no profile) -> toggle=no" [ "$(st state)/$(st toggle)" = "locked/no" ]

# 0.8.3 audit #9: stale WORK/params (seq < WORK/flags seq after MAP downgrade) is ignored; fresh seq >= flags seq and params-override work
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO libs=libautoreceiver_infobank.so knobs=log via=stock" STALE_LINE=stale=none STALE_RC=0 JMK_PARK_RC=0 JMK_PARK_WORD=p
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted'
car pseq; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/nemesis/jmk-autoplay-hud"
printf '# jmk flags seq=2026122110\n' > "$T/data/nemesis/jmk-updates/flags"
printf '# jmk params seq=2026122105\nhud_slnear=350\nhud_slv2_cfg=18;30;25;15;20;30;20;12\n' > "$T/data/nemesis/jmk-updates/params"
echo boot-PS1 > "$T/proc/sys/kernel/random/boot_id"; svc
check "audit #9: stale WORK/params (seq 2026122105 < flags seq 2026122110) ignored" \
    bash -c "! grep -qx 'persist.gen5w.hud.slnear=350' '$T/props' && ! grep -qx 'persist.gen5w.hud.slv2.cfg=18;30;25;15;20;30;20;12' '$T/props'"
printf '# jmk params seq=2026122110\nhud_slfar=250\nhud_slfarx=800\nhud_slnear=350\nhud_slv2_cfg=18;30;25;15;20;30;20;12\n' > "$T/data/nemesis/jmk-updates/params"
echo boot-PS2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "0.8.5: the signed params hud_slfar=250 and hud_slfarx=800 arrive in their properties" bash -c "grep -qx 'persist.gen5w.hud.slfar=250' '$T/props' && grep -qx 'persist.gen5w.hud.slfarx=800' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.slfarx' ]"
check "audit #9: fresh WORK/params (seq == flags seq) applied" \
    bash -c "grep -qx 'persist.gen5w.hud.slnear=350' '$T/props' && grep -qx 'persist.gen5w.hud.slv2.cfg=18;30;25;15;20;30;20;12' '$T/props'"
printf '# jmk flags seq=2026122120\n' > "$T/data/nemesis/jmk-updates/flags"
printf 'hud_slnear=420\n' > "$T/data/nemesis/jmk-autoplay-hud/params-override"
echo boot-PS3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "0.8.5:   the list moved on, the params did not: both cleared, the package's 300 and 1,000 m" bash -c "for k in slfar slfarx; do [ \"\$(grep \"^persist.gen5w.hud.\$k=\" '$T/props' | tail -n 1)\" = \"persist.gen5w.hud.\$k=\" ] && [ ! -e \"$T/data/property/persist.gen5w.hud.\$k\" ] || exit 1; done"
check "audit #9: params-override still honored even when WORK/params is stale" \
    bash -c "grep -qx 'persist.gen5w.hud.slnear=420' '$T/props' && grep -qx 'persist.gen5w.hud.slv2.cfg=' '$T/props'"

# 0.8.4 (Phase 3A): general guidance params (hud_blank_ms overrides flags; hud_ar_dist provides server default when user config is unset, user config wins when set)
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO libs=libautoreceiver_infobank.so knobs=log ar_dist via=stock"
car pgen; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/local/tmp/jmk-autoplay-hud"
printf '# jmk flags seq=2026122210\nhud_aablank_wait2000=1\n' > "$T/data/nemesis/jmk-updates/flags"
printf '# jmk params seq=2026122210\nhud_blank_ms=1500\nhud_ar_dist=220\n' > "$T/data/nemesis/jmk-updates/params"
echo boot-PG1 > "$T/proc/sys/kernel/random/boot_id"; svc
check "0.8.4 general guidance params: hud_blank_ms overrides flag and hud_ar_dist supplies server default" \
    bash -c "grep -qx 'persist.gen5w.hud.aablank.ms=1500' '$T/props' && grep -qx 'persist.gen5w.hud.ar.dist=220' '$T/props'"
printf 'ar_dist=180\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"
echo boot-PG2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "0.8.4 general guidance params: user MAP config ar_dist wins over server hud_ar_dist default" \
    bash -c "grep -qx 'persist.gen5w.hud.ar.dist=180' '$T/props'"
printf '# jmk params seq=2026122210\nhud_rulec_cfg=120;40;3;45;4000\nhud_slagain_cfg=50;90;0;20;30\nhud_slhold=50;5\nhud_slhold_cfg=15;80;40\nhud_slv2_ext=10;140;45;18;80;50;90\nhud_resub_delay_ms=12000\nhud_near_cfg=1100;60;120;35;25;12;600\nhud_turn_cfg=20;65;110;35;2000;60\n' > "$T/data/nemesis/jmk-updates/params"
printf '# jmk flags seq=2026122210\nhud_aanavlive=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-PG3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "1.0.1 params: hud_slagain_cfg -> persist.gen5w.hud.slagain.cfg" bash -c "grep -qx 'persist.gen5w.hud.slagain.cfg=50;90;0;20;30' '$T/props'"
check "next batch params: hud_slhold=50;5 -> persist.gen5w.hud.slhold" bash -c "grep -qx 'persist.gen5w.hud.slhold=50;5' '$T/props'"
check "next batch params/flags: hud_slhold_cfg, hud_slv2_ext, hud_resub_delay_ms(5-digit), hud_aanavlive" bash -c "grep -qx 'persist.gen5w.hud.slh.cfg=15;80;40' '$T/props' && grep -qx 'persist.gen5w.hud.slv2.ext=10;140;45;18;80;50;90' '$T/props' && grep -qx 'persist.gen5w.hud.resub.ms=12000' '$T/props' && grep -qx 'persist.gen5w.hud.aanav.on=1' '$T/props'"
check "0.8.4 general guidance params: hud_rulec_cfg, hud_near_cfg, hud_turn_cfg bridged to persist props" \
    bash -c "grep -qx 'persist.gen5w.hud.rulec.cfg=120;40;3;45;4000' '$T/props' && grep -qx 'persist.gen5w.hud.near.cfg=1100;60;120;35;25;12;600' '$T/props' && grep -qx 'persist.gen5w.hud.turn.cfg=20;65;110;35;2000;60' '$T/props'"
# Audit 12-22 #5: when both user config ar_dist and server param hud_ar_dist are removed, persist.gen5w.hud.ar.dist MUST be cleared (not left stale via knob_value return 1)
: > "$T/data/local/tmp/jmk-autoplay-hud/config"
printf '# jmk params seq=2026122210\n' > "$T/data/nemesis/jmk-updates/params"
printf '# jmk flags seq=2026122210\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-PG4 > "$T/proc/sys/kernel/random/boot_id"; svc
check "1.0.1 params: hud_slagain_cfg gone -> persist.gen5w.hud.slagain.cfg cleared" bash -c "grep -qx 'persist.gen5w.hud.slagain.cfg=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.slagain.cfg' ]"
check "next batch params: hud_slhold gone -> persist.gen5w.hud.slhold cleared" bash -c "grep -qx 'persist.gen5w.hud.slhold=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.slhold' ]"
check "next batch params/flags gone -> cleared" bash -c "grep -qx 'persist.gen5w.hud.slh.cfg=' '$T/props' && grep -qx 'persist.gen5w.hud.slv2.ext=' '$T/props' && grep -qx 'persist.gen5w.hud.resub.ms=' '$T/props' && grep -qx 'persist.gen5w.hud.aanav.on=' '$T/props'"
# next batch 6y.7: slhold_cfg's table (sh, and the car's shell mksh): nothing said -> empty (on, StockHold's 50;5), any damage of a params file or of the flags -> 0;0 (off)
SHP=$T/data/nemesis/jmk-updates/params; SHO=$T/data/nemesis/jmk-autoplay-hud/params-override; SHF=$T/data/nemesis/jmk-updates/flags; SHH='# jmk params seq=2026122303\n'
cp "$SHP" "$WORK/shp.keep" 2>/dev/null; cp "$SHF" "$WORK/shf.keep" 2>/dev/null; rm -rf "$SHP" "$SHO" "$SHF"
sh_put() { rm -rf "$1"; case "$2" in '') ;; EMPTY) : > "$1" ;; DIR) mkdir "$1" ;; *) printf "$2" > "$1" ;; esac; }
sh_t() {   # sh_t <want> <what> <the menu's params> [params-override] [the menu's flags]
    local shl got; sh_put "$SHP" "$3"; sh_put "$SHO" "$4"; sh_put "$SHF" "$5"
    for shl in sh mksh; do
        command -v $shl > /dev/null 2>&1 || continue
        got=$(JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" PKG="$P" $shl -c '. "$PKG/scripts/lp-common.sh"; . "$PKG/scripts/lp-settings.sh"; slhold_cfg' 2>&1)
        check "slhold_cfg ($shl): $2 -> '$1'" test "$got" = "$1"
    done
}
sh_t ""     "no file" ""
sh_t ""     "the header alone" "$SHH"
sh_t ""     "not named" "${SHH}hud_ar_dist=200\nlfa_rule=1;2;x_.-\n"
sh_t "60;4" "a value" "${SHH}hud_ar_dist=200\nhud_slhold=60;4\n"
sh_t "0;0"  "0;0" "${SHH}hud_slhold=0;0\n"
sh_t "0;0"  "0 bytes" EMPTY
sh_t "0;0"  "a folder" DIR
sh_t "0;0"  "no header" "hud_slhold=50;5\n"
sh_t "0;0"  "the flags header" "# jmk flags seq=2026122303\nhud_slhold=50;5\n"
sh_t "0;0"  "header cut" "# jmk par"
sh_t "0;0"  "header without its end" "# jmk params seq=2026"
sh_t "0;0"  "cut inside our name" "${SHH}hud_slh"
sh_t "0;0"  "cut inside our name, with a line end" "${SHH}hud_slh\n"
sh_t "0;0"  "cut before the line end" "${SHH}hud_slhold=50;5"
sh_t "0;0"  "a later line is cut" "${SHH}hud_slhold=50;5\nhud_t"
sh_t "0;0"  "an earlier line is broken" "${SHH}hud_a\nhud_slhold=50;5\n"
sh_t "0;0"  "an empty value" "${SHH}hud_slhold=\n"
sh_t "0;0"  "a word" "${SHH}hud_slhold=abc\n"
sh_t "0;0"  "one number" "${SHH}hud_slhold=50\n"
sh_t "0;0"  "three numbers" "${SHH}hud_slhold=50;5;1\n"
sh_t "0;0"  "a comma" "${SHH}hud_slhold=50,5\n"
sh_t "0;0"  "a carriage return" "${SHH}hud_slhold=50;5\r\n"
sh_t "70;3" "the test car's own value (no header there) beats the menu's" "${SHH}hud_slhold=60;4\n" "hud_slhold=70;3\n"
sh_t "60;4" "the test car's file names others" "${SHH}hud_slhold=60;4\n" "hud_ar_dist=1\n"
sh_t "0;0"  "the test car's file is damaged" "${SHH}hud_slhold=60;4\n" "hud_slh"
sh_t "0;0"  "the flag hud_slhold=0 beats a value" "${SHH}hud_slhold=60;4\n" "" "# jmk flags seq=2026122303\nhud_slhold=0\n"
sh_t "60;4" "the flag =1: the value" "${SHH}hud_slhold=60;4\n" "" "# jmk flags seq=2026122303\nhud_slhold=1
hud_slhold_turn=1
hud_lane_dist=1\n"
sh_t "0;0"  "a damaged flags file" "${SHH}hud_slhold=60;4\n" "" EMPTY
sh_t ""     "a params file older than the flags says nothing" "# jmk params seq=5\nhud_slhold=60;4\n" "" "# jmk flags seq=9\n"
# the running service: apply_config without force follows a params file that breaks and heals
rm -rf "$SHP" "$SHO" "$SHF"
cat > "$WORK/sh-run.sh" <<'SHE'
. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-settings.sh"
F=$R/data/nemesis/jmk-updates/params; H='# jmk params seq=2026122303'
say() { apply_config p1 > /dev/null 2>&1; echo "$1 $(getprop persist.gen5w.hud.slhold)"; }
say absent; : > "$F"; say empty; echo "$H" > "$F"; say healed; printf '%s\nhud_sl' "$H" > "$F"; say cut; printf '%s\nhud_slhold=60;4\n' "$H" > "$F"; say value
printf '%s\nother_x=1\nhud_slhold=60;4\nother' "$H" > "$F"; say other-cut; rm -f "$F"; mkdir "$F"; say folder; rmdir "$F"; say gone
SHE
SHR=$(JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" JMK_HUD_PKG="$P" PKG="$P" sh "$WORK/sh-run.sh" 2>/dev/null | tr '\n' ',')
check "slhold: the running service follows a params file that breaks and heals ($SHR)" test "$SHR" = "absent ,empty 0;0,healed ,cut 0;0,value 60;4,other-cut 0;0,folder 0;0,gone ,"
[ ! -f "$WORK/shp.keep" ] || cp "$WORK/shp.keep" "$SHP"; [ ! -f "$WORK/shf.keep" ] || cp "$WORK/shf.keep" "$SHF"
check "audit 12-22 #5: clearing both config ar_dist and server hud_ar_dist clears persist.gen5w.hud.ar.dist" \
    bash -c "grep -qx 'persist.gen5w.hud.ar.dist=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.ar.dist' ]"
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO libs=libautoreceiver_infobank.so knobs=log via=stock"

# 0.8.3 audit #12: postinstall removes legacy porter.jar keep files while preserving keep/nport/
car kpclean; mkdir -p "$T/data/nemesis/jmk-autoplay-hud/keep/nport"
echo old > "$T/data/nemesis/jmk-autoplay-hud/keep/HKMC_GPM.key"
echo old > "$T/data/nemesis/jmk-autoplay-hud/keep/HKMC_GPM.odex"
echo new > "$T/data/nemesis/jmk-autoplay-hud/keep/nport/HKMC_GPM.key"
post
check "audit #12: postinstall deletes legacy keep/*.key and *.odex but preserves keep/nport/" \
    bash -c "[ ! -e '$T/data/nemesis/jmk-autoplay-hud/keep/HKMC_GPM.key' ] && [ ! -e '$T/data/nemesis/jmk-autoplay-hud/keep/HKMC_GPM.odex' ] && [ -s '$T/data/nemesis/jmk-autoplay-hud/keep/nport/HKMC_GPM.key' ]"

# 0.8.3 audit #3: boot half-bridge recovery triggers repair_once when DiPO built bridge while peer failed
CUR_SET=$(cat "$here/../package/tools/p/set")
car bhalf; post
mkdir -p "$T/data/nemesis/jmk-autoplay-hud"
echo "HKMC_DiPO 0 HKMC_DiPO.bridge 1700000000 n 11111111111111111111111111111111 22222222222222222222222222222222 $CUR_SET p_bridge odex fam=base ctx=on key=aa fw=f eng=nport+11111111:22222222 deps=1234567890ab" > "$T/data/nemesis/jmk-autoplay-hud.ports"
echo "Iap2ServerApp 10 Iap2ServerApp.bridge 1700000001 n 33333333333333333333333333333333 - $CUR_SET p_bridge odex fam=base ctx=on key=bb fw=f eng=- deps=-" >> "$T/data/nemesis/jmk-autoplay-hud.ports"
echo "set=$CUR_SET app=Iap2ServerApp why=exit 10" > "$T/data/nemesis/jmk-autoplay-hud/bridge-off"
echo boot-BH1 > "$T/proc/sys/kernel/random/boot_id"; svc
check "audit #3 + round2 B4: boot half-bridge detected -> immediate repair (no jobmode) triggered once and marked done in bridge-half" \
    bash -c "grep -qx 'cause=bridge-half:HKMC_DiPO' '$T/data/nemesis/jmk-autoplay-hud/repair-last' && grep -q '^done boot-BH1 ' '$T/data/nemesis/jmk-autoplay-hud/bridge-half' && ! grep -q 'repair in NEMESIS.s job mode' '$T/data/nemesis/jmk-autoplay-hud.log'"

# round3 #1: after Boot 1 repair closed bridge (DiPO/Iap2 now p_tbt in .ports) while bridge-off stays, Boot 2 and Boot 3 MUST NOT repair again or emit bridge-half-stopped
echo "HKMC_DiPO 0 HKMC_DiPO.tbt 1700000010 n 11111111111111111111111111111111 22222222222222222222222222222222 $CUR_SET p_tbt odex fam=base ctx=on key=aa fw=f eng=nport+11111111:22222222 deps=1234567890ab" > "$T/data/nemesis/jmk-autoplay-hud.ports"
echo "Iap2ServerApp 0 Iap2ServerApp.tbt 1700000011 n 33333333333333333333333333333333 44444444444444444444444444444444 $CUR_SET p_tbt odex fam=base ctx=on key=bb fw=f eng=nport+11111111:22222222 deps=1234567890ab" >> "$T/data/nemesis/jmk-autoplay-hud.ports"
: > "$T/data/nemesis/jmk-autoplay-hud.log"
echo boot-BH2 > "$T/proc/sys/kernel/random/boot_id"; svc
echo boot-BH3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "round3 #1: after nport half-bridge repaired (p_tbt in .ports, bridge-off kept), Boot 2/3 do NOT re-repair or report bridge-half-stopped" \
    bash -c "grep -qx 'boot=boot-BH1' '$T/data/nemesis/jmk-autoplay-hud/repair-last' && ! grep -q 'half-bridge' '$T/data/nemesis/jmk-autoplay-hud.log' && ! grep -q 'bridge-half-stopped' '$T/data/nemesis/jmk-autoplay-hud.log'"

# round2 B4 + round3 #1 (all-table): no .ports file, bridge-off names PhoneProjection -> Boot 1 immediate repair marks done; Boot 2/3 silent
car bhalftbl; post
mkdir -p "$T/data/nemesis/jmk-autoplay-hud"
rm -f "$T/data/nemesis/jmk-autoplay-hud.ports"
echo "set=$CUR_SET app=PhoneProjection why=dexopt failed" > "$T/data/nemesis/jmk-autoplay-hud/bridge-off"
mkdir -p "$T/data/nemesis/livepatch"; for q in HKMC_DiPO:2 Iap2ServerApp:2 PhoneProjection:1; do echo "/system/app/${q%:*}.odex /data/nemesis/livepatch/out/${q%:*} 11111111111111111111111111111111 $(printf "${q#*:}%.0s" $(seq 32))"; done > "$T/data/nemesis/livepatch/table"   # audit D-03: NEMESIS's own table says which is ours
echo boot-BHT1 > "$T/proc/sys/kernel/random/boot_id"; svc
check "round2 B4: all-table half-bridge (no .ports, bridge-off app=PhoneProjection) triggers immediate repair and marks done" \
    bash -c "grep -qx 'cause=bridge-half:table' '$T/data/nemesis/jmk-autoplay-hud/repair-last' && grep -q '^done boot-BHT1 table:$CUR_SET:PhoneProjection' '$T/data/nemesis/jmk-autoplay-hud/bridge-half'"
: > "$T/data/nemesis/jmk-autoplay-hud.log"
echo boot-BHT2 > "$T/proc/sys/kernel/random/boot_id"; svc
echo boot-BHT3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "round3 #1: all-table half-bridge after done -> Boot 2/3 do NOT re-repair or emit bridge-half-stopped" \
    bash -c "grep -qx 'boot=boot-BHT1' '$T/data/nemesis/jmk-autoplay-hud/repair-last' && ! grep -q 'half-bridge' '$T/data/nemesis/jmk-autoplay-hud.log'"

# round2 C, turned round by the batch audit 12-24 #4: a folder at the path of the list is a damaged list, not "off" (hud-step, HudAsk the same)
car flgdir; post
mkdir -p "$T/data/nemesis/jmk-updates/flags"
echo "HKMC_GPM 0 HKMC_GPM 1700000000 n 11111111111111111111111111111111 22222222222222222222222222222222 $CUR_SET p_tbt odex fam=base ctx=on key=aa fw=f eng=nport+11111111:22222222 deps=1234567890ab" > "$T/data/nemesis/jmk-autoplay-hud.ports"
echo boot-FD1 > "$T/proc/sys/kernel/random/boot_id"; svc
rmdir "$T/data/nemesis/jmk-updates/flags" 2>/dev/null || true
check "round2 C: a folder in the list's place: the port that works is not taken down" test ! -e "$T/data/nemesis/jmk-autoplay-hud/repair-last" -a "$(st state)" = active

# Audit round2 #6: genuine stock stale deferred (not P) stays state=failed (boot-failed still fires!) with wait reason on both 1st and 2nd service start in same boot
car stalewait; post
export STALE_LINE="stale=HKMC_DiPO" STALE_RC=12 JMK_PARK_RC=0 JMK_PARK_WORD=d
echo boot-SW1 > "$T/proc/sys/kernel/random/boot_id"; svc
check "audit round2 #6: genuine stock stale deferred (not P) keeps state=failed" test "$(st state)" = failed
check "  repair_wait=1 exported on short status line (round3 #6)" test "$(st repair_wait)" = 1
check "  reason names wait" bash -c "printf '%s\n' '$(st reason)' | grep -q 'the repair waits for'"
check "  boot-failed report still sent for genuine stock stale" bash -c "grep -rq 'boot-failed' '$T/data/nemesis/jmk-autoplay-hud/outbox'"
svc
check "  2nd service start same boot keeps state=failed, repair_wait=1, and wait reason" bash -c "test '$(st state)' = failed && test '$(st repair_wait)' = 1 && printf '%s\n' '$(st reason)' | grep -q 'the repair waits for'"

# Audit round2 #6: hud_bpopen-only stale (kind=bpopen) keeps state=active AND computes toggle/navi_pri/stockoff (so MAP keeps hud_on), on both 1st and 2nd start in same boot, without boot-failed
car stalebp; post
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO,HKMC_Navi_ExSL libs=libautoreceiver_infobank.so knobs=log via=stock"
npodex s r r; nplps
export STALE_LINE="stale=HKMC_DiPO Iap2ServerApp kind=bpopen" STALE_RC=12 JMK_PARK_RC=0 JMK_PARK_WORD=d
echo boot-SW2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "audit round2 #6: kind=bpopen stale deferred (not P) keeps state=active" test "$(st state)" = active
check "  toggle=ok, navi_pri=ok, stockoff=ok preserved so MAP never drops hud_on" test "$(st toggle)/$(st navi_pri)/$(st stockoff)" = ok/ok/ok
check "  reason names wait" bash -c "printf '%s\n' '$(st reason)' | grep -q 'the repair waits for'"
check "  no boot-failed report for kind=bpopen" bash -c "! grep -rq 'boot-failed' '$T/data/nemesis/jmk-autoplay-hud/outbox' 2>/dev/null"
svc
check "  2nd service start same boot keeps state=active, toggle=ok, and wait reason" bash -c "test '$(st state)' = active && test '$(st toggle)' = ok && printf '%s\n' '$(st reason)' | grep -q 'the repair waits for'"
export STALE_LINE=stale=none STALE_RC=0 JMK_PARK_RC=0 JMK_PARK_WORD=p

# hud_aalib40 turned on over an installed HUD: AutoPlay names the library alone, kind=bpopen: not in P = active and waiting, no boot-failed; in P (another boot) = one repair; then none = the count goes
car stalelib; post
npodex s r r; nplps
export STALE_LINE="stale=libautoreceiver_infobank.so kind=bpopen" STALE_RC=12 JMK_PARK_RC=0 JMK_PARK_WORD=d
echo boot-SL2 > "$T/proc/sys/kernel/random/boot_id"; svc
check "hud_aalib40: the stale library alone, not in P: state=active, toggle=ok, repair_wait=1, no boot-failed, no repair" bash -c "test '$(st state)/$(st toggle)/$(st repair_wait)' = active/ok/1 && ! grep -rq 'boot-failed' '$T/data/nemesis/jmk-autoplay-hud/outbox' 2>/dev/null && ! grep -q '^repair ' '$T/nem.log' 2>/dev/null"
export JMK_PARK_WORD=p; echo boot-SL3 > "$T/proc/sys/kernel/random/boot_id"; svc
check "  the next boot in P: one repair of the add-on, still active" bash -c "test \"\$(grep -c '^repair jmk-autoplay-hud' '$T/nem.log')\" = 1 && test '$(st state)' = active"
export STALE_LINE=stale=none STALE_RC=0; echo boot-SL4 > "$T/proc/sys/kernel/random/boot_id"; svc
check "  after the repair: active, the count gone, no boot-failed" bash -c "test '$(st state)' = active && [ ! -f '$T/data/nemesis/jmk-autoplay-hud/stale-asked' ] && ! grep -rq 'boot-failed' '$T/data/nemesis/jmk-autoplay-hud/outbox' 2>/dev/null"

# ---- 6z: a stock app that is not the firmware's own any more (changed=), stock not ported yet (unseen=)
car chg; post
PRD=NEEV.KOR.0000.V039.001.260902; PFZ=$T/data/nemesis/jmk-autoplay-hud.ports; KSF=$P/tools/known-stock; FLZ=$T/data/nemesis/jmk-updates/flags; mkdir -p "${FLZ%/*}" "$T/system/app"
C1=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa1 C2=bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb2 C3=ccccccccccccccccccccccccccccccc3
kkey() { echo "$PRD $1" > "$WORK/kk"; command md5 -q "$WORK/kk" | cut -c1-12; }
for a in HKMC_GPM HKMC_DiPO HKMC_Navi_ExSL; do echo "live $a" > "$T/system/app/$a.odex"; done
pz() { echo "$1 ${4:-10} $1 1765000000 n $(command md5 -q "$T/system/app/$1.odex") - h53 - odex fam=base ctx=on key=- fw=${3:-$PRD} eng=- deps=-${2:+ no=nport10 code=$2}"; }   # pz <App> <stock code | none> [fw] [rc]
looks() { echo "changed=$(st changed) unseen=$(st unseen)"; }
bootz() { echo "boot-Z$1" > "$T/proc/sys/kernel/random/boot_id"; svc; }
printf '%s %s\n%s %s\n' "$(kkey HKMC_GPM)" $C2 "$(kkey HKMC_Navi_ExSL)" $C2 > "$KSF"
{ pz HKMC_GPM $C1; pz HKMC_DiPO $C1; pz HKMC_Navi_ExSL $C2; } > "$PFZ"; bootz 1
check "6z: another code than the firmware's: changed; no line for the app, or the firmware's own code: unseen" test "$(looks)" = "changed=HKMC_GPM unseen=HKMC_DiPO:aaaaaaaa,HKMC_Navi_ExSL:bbbbbbbb"
{ pz HKMC_GPM $C1; pz HKMC_Navi_ExSL $C3; } > "$PFZ"; bootz 2; check "  two changed apps: both named" test "$(looks)" = "changed=HKMC_GPM,HKMC_Navi_ExSL unseen="
{ pz HKMC_GPM ''; pz HKMC_Navi_ExSL $C3 '' 0; } > "$PFZ"; bootz 3; check "  not ported for another reason (a canary hit, a switch, a failed step), or ported: neither key" bash -c "! grep -qE '^(changed|unseen)=' '$T/data/nemesis/jmk-autoplay-hud/status'"
pz HKMC_GPM $C1 NEEV.KOR.0000.V040.001.261103 > "$PFZ"; bootz 4; check "  a line of another firmware (an update since): neither" test "$(looks)" = "changed= unseen="
pz HKMC_GPM $C1 > "$PFZ"; echo "repaired" > "$T/system/app/HKMC_GPM.odex"; bootz 5; check "  the stock app was put back or changed again since: neither" test "$(looks)" = "changed= unseen="
echo "live HKMC_GPM" > "$T/system/app/HKMC_GPM.odex"; bootz 6; check "  (the same file again: changed)" test "$(st changed)" = HKMC_GPM
rm "$KSF"; bootz 7; check "  no list: never changed, unseen" test "$(looks)" = "changed= unseen=HKMC_GPM:aaaaaaaa"
echo "$(kkey HKMC_GPM) cut" > "$KSF"; bootz 8; check "  a damaged list line: never changed" test "$(st changed)" = ""
echo "$(kkey HKMC_GPM) zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz" > "$KSF"; bootz 13; check "  a list line of the right length that is no md5: never changed" test "$(st changed)" = ""
echo "$(kkey HKMC_GPM) $C2" > "$KSF"; pz HKMC_GPM "$C1" | sed 's/a1$/zz/' > "$PFZ"; bootz 9; check "  a damaged .ports line: neither" test "$(looks)" = "changed= unseen="
pz HKMC_GPM $C1 > "$PFZ"; printf '# jmk flags seq=7\nhud_changedapp=0\n' > "$FLZ"; bootz 10; check "  the switch hud_changedapp=0: neither key" test "$(looks)" = "changed= unseen="
printf '# jmk flags seq=7\nhud_changedapp=1\n' > "$FLZ"; bootz 11; check "  hud_changedapp=1: said" test "$(looks)" != "changed= unseen="
printf '# jmk flags seq=7\nhud_cha' > "$FLZ"; bootz 12; check "  a damaged flags file: off, neither key" test "$(looks)" = "changed= unseen="; rm -f "$FLZ"
echo "the version before" > "$T/system/app/HKMC_GPM.odex"; echo boot-Z11 > "$T/proc/sys/kernel/random/boot_id"; post; pz HKMC_GPM $C1 | sed 's/ n [0-9a-f]* / n 0123456789abcdef0123456789abcdef /' > "$PFZ"; post
check "  right after the install (the version before is still mounted): said at once, by the line the step just wrote" test "$(st changed)" = HKMC_GPM
bootz 12; check "  the next boot looks at the file itself" test "$(st changed)" = ""
check "  nothing of the question stays behind" test ! -e "$T/data/nemesis/jmk-autoplay-hud/known.key"

# ---- 6x "times": the postinstall adds the steps' time lines up into one report; the facts and the lines never stay behind
car tim; SDT=$T/data/nemesis/jmk-autoplay-hud; mkdir -p "$SDT"; TR=$SDT/outbox/jmk-autoplay-hud-step-times.json
tl() { echo "$1 odex $2 all=$3 plan=$4 portok=$5 check=$6 rec=$7 port=$8 nport=$9 vm=3 facts=${10}"; }
{ tl 9.1 HKMC_GPM 99999 9 9 9 9 9 9 reused; tl 42.7 HKMC_GPM 1210 400 0 110 120 0 300 read; tl 42.7 HKMC_DiPO 805 205 0 100 110 0 250 reused; echo "42.7 lib l"; echo "42.7 odex X all=xx plan=-1"; tl 42.7 libx 95 90 5 0 0 40 0 reused; } > "$SDT/steptimes"; : > "$SDT/facts.42.7"; : > "$SDT/facts.42.7.tmp"; post
check "times: one report, the last nemesis' lines only, seconds with a tenth, a damaged line adds nothing" grep -q '"msg":"install: step-times","detail":"s=21.1 plan=6.9 portok=0.0 check=2.1 rec=2.3 libport=0.4 nport=5.5 vm=9 steps=5 facts=2"' "$TR"
check "  the lines and the facts are gone after the install" bash -c "[ ! -e '$SDT/steptimes' ] && ! ls '$SDT'/facts.* >/dev/null 2>&1"
rm -f "$TR"; post; check "  no lines (every step from NEMESIS's cache, or the switch off): no report" test ! -e "$TR"
: > "$SDT/facts.9.9"; : > "$SDT/facts.9.9.tmp"; : > "$SDT/steptimes"; echo boot-T2 > "$T/proc/sys/kernel/random/boot_id"; svc; check "  an install that was cut off: the next boot sweeps both" bash -c "[ ! -e '$SDT/steptimes' ] && ! ls '$SDT'/facts.* >/dev/null 2>&1"

# ================ the full audit D of 12-23 (scripts)
car dd; post; SD=$T/data/nemesis/jmk-autoplay-hud; FL=$T/data/nemesis/jmk-updates/flags; mkdir -p "${FL%/*}" "$T/data/local/tmp/jmk-autoplay" "$T/data/local/tmp/jmk-map-menu/outbox"; APS=$T/data/local/tmp/jmk-autoplay/status; HL=$T/data/nemesis/jmk-autoplay-hud.log
export PROFILE_LINE="profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO,PhoneProjection libs=libautoreceiver_infobank.so knobs=log via=stock" STALE_LINE=stale=none STALE_RC=0 PORTS_LINE= PORTS_RC= JMK_PARK_RC=0 JMK_PARK_WORD=p   # after car, which sets both
UP3=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/app/PhoneProjection.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted'; export LPS=$UP3
bt() { echo "boot-$1" > "$T/proc/sys/kernel/random/boot_id"; : > "$HL"; }
pr() { sed -n "s/^$1=//p" "$T/props"; }
HDR='# jmk flags seq=2026122303\n'
# M2: no answer is not "no patch for this firmware"
bt M2a; echo 99 > "$T/mute"; PROFILE_LINE="no answer from hud-ask (Wireless AutoPlay did not finish in 20 s)" svc
check "M2: hud-ask gives no answer: checking with that reason (the menu: 확인 중…), not failed, not locked" bash -c "[ '$(st state)' = checking ] && case '$(st reason)' in *'gave no answer'*) exit 0 ;; esac; exit 1"
check "  not reported as a car without a profile, nor as a failed boot" bash -c "! ls '$SD/outbox' '$T/data/local/tmp/jmk-map-menu/outbox' | grep -qE 'boot-no-profile|boot-failed'"
bt M2b0; echo 99 > "$T/mute"; loop 23; check "M2: no answer: not asked again in the first two minutes, the unit is left alone" bash -c "! grep -q 'asked again' '$HL'"
bt M2b; echo 2 > "$T/mute"; loop 50
check "M2: it answers at the third question: active in this very boot, asked no further, the canary started" bash -c "[ '$(st state)' = active ] && [ \$(grep -c 'asked again' '$HL') = 2 ] && grep -q 'canary: started' '$HL'"
bt M2c; echo 99 > "$T/mute"; loop 75; check "M2: it never answers: three more questions, two minutes apart; code of ours is up: checking, one report" bash -c "[ \$(grep -c 'asked again' '$HL') = 3 ] && [ '$(st state)' = checking ] && ls '$SD/outbox' '$T/data/local/tmp/jmk-map-menu/outbox' | grep -q boot-no-answer"
bt M2c2; echo 99 > "$T/mute"; loop 195; check "  then every ten minutes: the fourth 120 passes after the third" bash -c "[ \$(grep -c 'asked again' '$HL') = 4 ]"
check "  the next boot goes the same way: failed after its third (the end of 확인 중…)" test "$(st state)" = failed
bt M2c3; echo 4 > "$T/mute"; loop 195; check "  an answer that comes at the late question: active all the same, and the count of boots starts again" bash -c "[ '$(st state)' = active ] && [ ! -e '$SD/unanswered' ]"
bt M2c4; echo 99 > "$T/mute"; loop 75; check "  so the next boot without an answer is a first one: checking" test "$(st state)" = checking; rm -f "$SD/unanswered"
# sleep: the ignition off (or the delay mode a unit was woken into at night: AutoPlay says power=down there too) while the question is open: 130 looks of 5 s and nothing else, then on again
bt M2s; echo 99 > "$T/mute"; printf 'power=down\n' > "$APS"; rm -f "$T/downs"
{ cat "$WORK/shims"; echo 'sleep() { [ "$1" = 5 ] || return 0; echo x >> "$JMK_HUD_TEST_ROOT/downs"; [ "$(grep -c x "$JMK_HUD_TEST_ROOT/downs")" != 130 ] || { grep "asked again" "$JMK_HUD_TEST_ROOT/data/nemesis/jmk-autoplay-hud.log" > "$JMK_HUD_TEST_ROOT/asked-down"; printf "power=up\n" > "$JMK_HUD_TEST_ROOT/data/local/tmp/jmk-autoplay/status"; }; }'; } > "$WORK/shims-down"
env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims-down JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE= JMK_HUD_LOOPS=205 JMK_HUD_EVT_CMD="sleep 30" PATH="$WORK/fastbin:$PATH" sh "$P/svc/hud.sh" > "$WORK/out" 2>&1
check "M2, sleep: the ignition off with the question open: not asked once in 130 looks; on again: the three questions start then, the count did not run on" bash -c "[ -e '$T/asked-down' ] && [ ! -s '$T/asked-down' ] && [ \$(grep -c 'asked again' '$HL') = 3 ]"
rm -f "$APS" "$SD/unanswered"
bt M2e; echo 99 > "$T/mute"; LPS=$(echo "$UP3" | sed 's/ mounted$/ unmounted/') loop 50; check "M2: the same with nothing of ours up: while it is asked, checking" test "$(st state)" = checking
bt M2f; echo 99 > "$T/mute"; LPS=$(echo "$UP3" | sed 's/ mounted$/ unmounted/') loop 75; check "  after the last question: failed (the menu: install again)" test "$(st state)" = failed
rm -f "$T/mute" "$SD/installed"; bt M2g; echo 99 > "$T/mute"; post; check "M2: no answer right after an install: 재부팅 필요 as ever, not failed" test "$(st state)" = reboot; bt M2h
rm -f "$T/mute"; bt M2d; PROFILE_LINE=profile=none svc; check "M2: a real \"no profile\" (exit 10): locked, as before" test "$(st state)" = locked
# M3: the server's off switches in every state
printf "${HDR}hud_restore=0\nhud_aaready=0\n" > "$FL"; for q in stale unmounted locked mute; do
    : > "$T/props"; bt "M3-$q"
    case $q in
        stale) STALE_LINE=stale=PhoneProjection STALE_RC=12 svc ;;
        unmounted) LPS=${UP3/PhoneProjection.odex mounted/PhoneProjection.odex unmounted} svc ;;
        locked) PROFILE_LINE=profile=none svc ;;
        mute) echo 99 > "$T/mute"; svc; rm -f "$T/mute" ;;
    esac
    check "M3: state $(st state) ($q), code of ours up: hud_restore=0 and hud_aaready=0 are set" test "$(pr persist.gen5w.hud.restore.off)$(pr persist.gen5w.hud.aaready.off)" = 11
done
: > "$T/props"; bt M3e; LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex unmounted' PROFILE_LINE=profile=none svc; check "  a car with nothing of ours up: no property is written" test -z "$(pr persist.gen5w.hud.restore.off)"
rm -f "$FL"; : > "$T/props"; bt M3f; STALE_LINE=stale=PhoneProjection STALE_RC=12 loop 1; printf "${HDR}hud_restore=0\n" > "$FL"; bt M3g
{ cat "$WORK/shims"; echo "sleep() { [ \"\$1\" != 5 ] && printf '${HDR}hud_restore=0\\n' > '$FL'; :; }"; } > "$WORK/shims-late"; rm -f "$FL"; env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims-late JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE= JMK_HUD_LOOPS=2 STALE_LINE=stale=PhoneProjection STALE_RC=12 sh "$P/svc/hud.sh" > "$WORK/out" 2>&1
check "M3: a list that comes while the service runs reaches the stale car too" test "$(pr persist.gen5w.hud.restore.off)" = 1
bt M3h; : > "$T/nem.log"; rm -f "$SD/stale-asked"; STALE_LINE=stale=PhoneProjection STALE_RC=12 PORTS_LINE=ports=off:HKMC_GPM.odex PORTS_RC=13 svc
check "M3: a stale car whose other app the server switches off: the one repair of this boot is for the switch (at once, not at the next boot)" bash -c "[ \$(grep -c '^repair' '$T/nem.log') = 1 ] && grep -qx 'cause=ports-off:HKMC_GPM.odex' '$SD/repair-last'"
bt M3i; : > "$T/nem.log"; LPS=${UP3/PhoneProjection.odex mounted/PhoneProjection.odex unmounted} PORTS_LINE=ports=off:HKMC_GPM.odex PORTS_RC=13 svc; check "  a car with one app down: the same" test "$(grep -c '^repair' "$T/nem.log")" = 1
# D-11: a damaged list = off for every switch that ships on
OFFS="rulec.off aablank.off aastep.off aastep.n36 dipo.fb.off dipo.c4.off dipo.ur.off dipo.au.off owner.off restore.off aastop.off wver.off callkey.off aac.off aaready.off grade.off cpring.off toll.off rgtrace.off lfrpl.off sstrace.off sldist.off kkblue.off ev.off aapair.off aaarr.off cplanes.off cpwait.off ringdir.off slpaint.off slagain.off"
flagcase() { : > "$T/props"; bt "D11-$1"; printf "$2" > "$FL"; svc; miss=; for q in $OFFS; do [ "$(pr "persist.gen5w.hud.$q")" = "$3" ] || miss="$miss $q"; done; }
flagcase a '' 1;                                   check "D-11: an empty list: every switch that ships on is off ($miss )" test -z "$miss"
flagcase b "${HDR}hud_toll=1\nhud_gra" 1;          check "D-11: a list cut in a line: the same ($miss )" test -z "$miss"
check "  the opt-in ones stay off" bash -c "! grep -qE '^persist.gen5w.hud.[a-z0-9.]*\.on=1' '$T/props'"
flagcase c "${HDR}hud_toll=1\nhud_slv2=1\n" '';    check "D-11: a whole list that names none of them 0: all on, as before ($miss )" test -z "$miss"
rm -f "$FL"; : > "$T/props"; bt D11d; svc; miss=; for q in $OFFS; do [ -z "$(pr "persist.gen5w.hud.$q")" ] || miss="$miss $q"; done; check "D-11: no list at all: all on, as before ($miss )" test -z "$miss"
# D-10: a params file older than the flags
printf '# jmk flags seq=9\n' > "$FL"; printf '# jmk params seq=5\nhud_slnear=300\nhud_rulec_cfg=1;2\n' > "$T/data/nemesis/jmk-updates/params"; : > "$T/props"; bt D10; svc
check "D-10: a params file older than its list: one log line for the whole pass, no value of it and no log text in a property" bash -c "[ \$(grep -c 'ignoring stale' '$HL') = 1 ] && ! grep -qi 'ignoring' '$T/props' && [ -z '$(pr persist.gen5w.hud.slnear)' ]"
rm -f "$FL" "$T/data/nemesis/jmk-updates/params"
# D-02: the power down: one look at AutoPlay's word every 5 s, nothing else
{ cat "$WORK/shims"; echo 'sleep() { echo "$1" >> "$JMK_HUD_TEST_ROOT/slept"; }'; echo 'flag_probe() { :; }'; } > "$WORK/shims-pd"; printf "${HDR}hud_toggle=1\nnavi_pri=1\n" > "$FL"; printf 'power=down\n' > "$APS"; rm -f "$T/slept"; bt D02; : > "$T/data/local/tmp/jmk-autoplay-hud/req/tbtclear"
env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims-pd JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE= JMK_HUD_LOOPS=20 JMK_HUD_EVT_CMD="sleep 30" sh "$P/svc/hud.sh" > "$WORK/out" 2>&1
check "D-02: power=down with the HUD switch in use: twenty looks, each 5 s, not one of 1 s" bash -c "[ \$(grep -cx 5 '$T/slept') = 20 ] && ! grep -qx 1 '$T/slept'"
check "  a request of the menu waits for the power" test -e "$T/data/local/tmp/jmk-autoplay-hud/req/tbtclear"
printf 'power=up\n' > "$APS"; loop 1; check "  the power up: it is carried out, the HUD switch is read again" test ! -e "$T/data/local/tmp/jmk-autoplay-hud/req/tbtclear"
rm -f "$FL"
# D-04: the canary stopped with the power is no canary that ended
cat > "$WORK/shims-can" <<K
$(cat "$WORK/shims")
sleep() { n=\$(cat "$T/can.n" 2>/dev/null); n=\$((n + 1)); echo \$n > "$T/can.n"; command sleep 0.05; case \$n in 6) echo power=down > "$APS" ;; 10) command sleep 1; echo power=up > "$APS" ;; esac; }
K
rm -f "$SD/canary.end" "$T/can.n"; bt D04; CANARY_SLEEP=30 env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims-can JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE= JMK_HUD_LOOPS=9 JMK_HUD_EVT_CMD="sleep 30" sh "$P/svc/hud.sh" > "$WORK/out" 2>&1
check "D-04: the power down and up again: the canary is started again in the same boot, no end mark" bash -c "[ \$(grep -c 'canary: started' '$HL') = 2 ] && [ \$(grep -c 'canary: stopped' '$HL') -ge 1 ] && [ ! -e '$SD/canary.end' ] && ! grep -q 'ended by itself' '$HL'"
command ps -A -o pid=,command= | grep "[h]ud-step canary" | grep "$P/" | while read -r a b; do kill "$a" 2>/dev/null; done; rm -f "$SD/canary.pid" "$SD/canary.run"
bt D04b; loop 1; for i in 1 2 3 4 5 6 7 8 9 10; do [ -f "$SD/canary.end" ] && break; sleep 0.3; done; check "  one that ends by itself: the end mark, as before" test -f "$SD/canary.end"
rm -f "$APS"
# M5: an app whose port did not come about
P5=$T/data/nemesis/jmk-autoplay-hud.ports; echo "HKMC_DiPO 10 HKMC_DiPO.tbt 1 n aaaa - h53 p_tbt" > "$P5"; echo "HKMC_GPM 0 HKMC_GPM 1 boot aaaa bbbb h53 p_tbt" >> "$P5"; bt M5; svc
check "M5: the status names the app that is up as the stock file; patched= stays what the menu reads" test "$(st state) $(st stock_apps) $(st patched)" = "active HKMC_DiPO gpm,dipo,pp,lib"
rm -f "$P5"; bt M5b; svc; check "  none: no such line" bash -c "! grep -q '^stock_apps=' '$SD/status'"
# D-03 / L1: the half-bridge told from NEMESIS's own table, whatever .ports holds
read -r SETN < "$P/tools/p/set"; LT=$T/data/nemesis/livepatch/table; mkdir -p "${LT%/*}"; S1=11111111111111111111111111111111; O1=22222222222222222222222222222222
tb3() { : > "$LT"; for q in "HKMC_DiPO:$1" "Iap2ServerApp:$2" "PhoneProjection:$3"; do echo "/system/app/${q%:*}.odex /data/nemesis/livepatch/out/${q%:*} $S1 $([ "${q#*:}" = ours ] && echo $O1 || echo $S1)" >> "$LT"; done; }
half() { rm -f "$SD/bridge-half"; : > "$T/nem.log"; bt "D03-$1"; echo "set=$SETN app=$2 why=exit 10" > "$SD/bridge-off"; tb3 $3 $4 $5; svc; grep -c '^repair' "$T/nem.log"; }
echo "HKMC_GPM 0 HKMC_GPM 1 boot aaaa bbbb $SETN p_tbt" > "$P5"
check "D-03: a table-made carrier, the peer failed, a .ports file from another app: the one repair runs" test "$(half a PhoneProjection ours ours stock)" = 1
bt D03a2; : > "$T/nem.log"; svc; check "  once: not at the next boot" test "$(grep -c '^repair' "$T/nem.log")" = 0
check "L1: the peer first, then the carrier fails (1.17.4 can end them in that order): the repair runs" test "$(half b HKMC_DiPO stock ours ours)" = 1
check "  all three ours (the bridge whole; an old mark): nothing" test "$(half c Iap2ServerApp ours ours ours)" = 0
check "  none ours: nothing" test "$(half d Iap2ServerApp stock stock stock)" = 0
rm -f "$P5" "$SD/bridge-off" "$SD/bridge-half" "$LT"
# M4: an install from the Manager or a USB stick begins while our repair runs
mkdir -p "$T/data/nemesis/queue" "$T/proc/6161"; touch "$T/data/nemesis/queue/job.lock"; JI=$(ls -i "$T/data/nemesis/queue/job.lock" | { read -r a b; echo "$a"; })
cat > "$T/system/xbin/nemesis" <<N
#!/bin/bash
[ "\$1 \$2" = "livepatch status" ] && { printf '%s\n' "\$LPS"; exit 0; }
[ "\$1 \$2" = "livepatch repair" ] || exit 0
echo repair >> "$T/nem.log"; [ -z "\$NEM_OTHER" ] || { printf "nemesis\\0\$NEM_OTHER\\0" > "$T/proc/6161/cmdline"; printf '1: FLOCK  ADVISORY  WRITE 6161 1f:03:$JI 0 EOF\n' > "$T/proc/locks"; }
n=0; while [ \$n -lt \${NEM_SECS:-0} ]; do [ ! -f "$SD/repair-stop" ] || { echo "a step said 1" >> "$T/nem.log"; exit 1; }; /bin/sleep 0.2;   # as a step of ours reads it
     n=\$((n + 1)); done; echo "ended" >> "$T/nem.log"; exit 0
N
sed 's/^sleep() { :; }$/sleep() { command sleep 0.1; }/' "$WORK/shims" > "$WORK/shims-m4"
m4() { rm -f "$SD/stale-asked" "$SD/repair-wait" "$T/proc/locks" "$T/proc/6161/cmdline"; : > "$T/nem.log"; bt "$1"; env JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims-m4 JMK_LPATCH=$WORK/lpatch JMK_HUD_PKG=$P JMK_HUD_ONCE=1 STALE_LINE=stale=PhoneProjection STALE_RC=12 NEM_SECS=$3 NEM_OTHER="$2" sh "$P/svc/hud.sh" > "$WORK/out" 2>&1; }
m4 M4a 'install\0/sdcard/x.zip' 100
check "M4: another install begins while our repair runs: ours is ended by its own step, not counted, the status says what it waits for" bash -c "! grep -q ended '$T/nem.log' && grep -q 'a step said 1' '$T/nem.log' && [ ! -e '$SD/stale-asked' ] && [ '$(st repair_wait)' = 1 ] && [ ! -e '$SD/repair-running/jmk-autoplay-hud' ]"
m4 M4b 'queue\0run' 10; check "M4: NEMESIS's queue only looks (the lock, no job at work): the repair goes on to its end" bash -c "grep -q ended '$T/nem.log' && [ -e '$SD/stale-asked' ]"
m4 M4c '' 10; check "M4: nobody else: the same" grep -q ended "$T/nem.log"

# ================ the batch audit of 12-24, part C
car ca; post; SD=$T/data/nemesis/jmk-autoplay-hud; NAD=$SD/no-answer; HL=$T/data/nemesis/jmk-autoplay-hud.log; mkdir -p "$SD/x"; rmdir "$SD/x"
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted\n/system/app/HKMC_DiPO.odex mounted\n/system/lib/libautoreceiver_infobank.so mounted' JMK_PARK_RC=0 JMK_PARK_WORD=p
bt() { echo "boot-$1" > "$T/proc/sys/kernel/random/boot_id"; }
nr() { [ -f "$T/nem.log" ] && grep -c '^repair' "$T/nem.log" || echo 0; }
read -r CSET < "$P/tools/p/set"
tbl() { mkdir -p "$T/data/nemesis/livepatch"; local a s=11111111111111111111111111111111 o; : > "$T/data/nemesis/livepatch/table"; for a in HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection; do o=$s; case " $1 " in *" $a "*) o=22222222222222222222222222222222 ;; esac; echo "/system/app/$a.odex /data/nemesis/livepatch/out/$a $s $o" >> "$T/data/nemesis/livepatch/table"; done; }
namk() { mkdir -p "$NAD"; echo "boot-0 1 $CSET no answer from hud-ask" > "$NAD/$1"; }
# C1: a table piece the on-car check refused: the stock file is the decided result
echo "HKMC_GPM 10 table 1 n 11111111111111111111111111111111 - $CSET partA odex fam=- ctx=on key=- fw=- eng=- deps=- no=odexcheck" > "$T/data/nemesis/jmk-autoplay-hud.ports"
bt c1; STALE_LINE=stale=HKMC_GPM STALE_RC=12 svc; check "C1: the app whose build failed the on-car check is not 'stale': active, no repair, named as stock" bash -c "[ '$(st state)' = active ] && [ $(nr) = 0 ] && [ '$(st stock_apps)' = HKMC_GPM ]"
bt c2; STALE_LINE="stale=HKMC_GPM HKMC_DiPO" STALE_RC=12 svc; check "  another app beside it is still stale: failed, a repair for that one's name" bash -c "[ '$(st state)' = failed ] && [ $(nr) = 1 ] && grep -q '^1 HKMC_DiPO\$' '$SD/stale-asked'"
sed "s/ $CSET / h1 /" "$T/data/nemesis/jmk-autoplay-hud.ports" > "$WORK/pp"; cat "$WORK/pp" > "$T/data/nemesis/jmk-autoplay-hud.ports"; rm -f "$SD/stale-asked"
bt c3; STALE_LINE=stale=HKMC_GPM STALE_RC=12 svc; check "  the word of another set does not count: stale" test "$(st state)" = failed
rm -f "$T/data/nemesis/jmk-autoplay-hud.ports" "$SD/stale-asked" "$T/nem.log"
# C3: an app the install left stock for want of an answer
tbl HKMC_DiPO; namk HKMC_GPM; bt n1; svc; check "C3: one app without an answer, the rest up: one repair in job mode, then 'reboot'" bash -c "[ '$(st state)' = reboot ] && [ $(nr) = 1 ] && tail -1 '$T/nemjob.log' | grep -q 'job=jmk-autoplay-hud-repair'"
bt n2; STALE_LINE=stale=HKMC_GPM STALE_RC=12 svc; check "  hud-ask calls it stale too: the same way, no 'failed'" bash -c "[ '$(st state)' = reboot ] && [ $(nr) = 2 ] && [ ! -e '$SD/stale-asked' ]"
bt n3; svc; bt n4; svc; bt n5; svc; check "  never an answer: three repairs, then none; the rest stays active, one report" bash -c "[ $(nr) = 3 ] && [ '$(st state)' = active ] && [ -f '$SD/outbox/jmk-autoplay-hud-no-answer-stopped.json' ]"
rm -rf "${NAD:?}"; bt n6; svc; check "  answered (the mark is gone): active, the count goes" bash -c "[ '$(st state)' = active ] && [ ! -e '$SD/na-asked' ]"
tbl none; namk HKMC_GPM; namk HKMC_DiPO; rm -f "$T/nem.log"; bt n7; JMK_PARK_RC=1 JMK_PARK_WORD=notp svc; check "  nothing of ours up and not in P: 'checking', never 'failed'; it waits and is not counted" bash -c "[ '$(st state)' = checking ] && [ $(nr) = 0 ] && [ '$(st repair_wait)' = 1 ] && [ ! -e '$SD/na-asked' ]"
echo "set=$CSET app=HKMC_DiPO why=no answer for HKMC_DiPO" > "$SD/bridge-off"; bt n8; JMK_PARK_RC=1 JMK_PARK_WORD=notp svc; check "  a bridge closed for want of an answer stays closed while the repair waits" grep -q 'no answer for' "$SD/bridge-off"
bt n9; svc; check "  and is open again for the repair, which swaps at once" bash -c "[ ! -e '$SD/bridge-off' ] && [ $(nr) = 1 ] && tail -1 '$T/nemjob.log' | grep -qx 'job='"
echo "set=$CSET app=HKMC_DiPO why=dexopt failed for HKMC_DiPO (exit 1)" > "$SD/bridge-off"; rm -f "$SD/bridge-half"; bt n10; svc; check "  a bridge closed for another reason is not opened" test -e "$SD/bridge-off"
rm -f "$SD/bridge-off" "$SD/na-asked"; mkdir -p "$T/data/nemesis/jmk-updates"; echo x > "$T/data/nemesis/jmk-updates/flags"; rm -f "$T/nem.log"; bt n11; svc; check "  a damaged list of switches: nothing new is made" test "$(nr)" = 0
rm -rf "${NAD:?}" "$T/data/nemesis/jmk-updates/flags" "$SD/na-asked"
# the switch's repair has an end: hud-ask names a port at every boot that the repair builds again (AutoPlay's plan and look would have to disagree)
rm -f "$T/nem.log"; for i in 1 2 3 4; do bt po$i; PORTS_LINE=ports=off:HKMC_GPM PORTS_RC=13 svc; done; check "ports-off: still mounted after two repairs: no third, one report, the add-on goes on" bash -c "[ $(nr) = 2 ] && [ -f '$SD/outbox/jmk-autoplay-hud-ports-off-stopped.json' ] && [ '$(st state)' = active ]"
bt po5; PORTS_LINE=ports=off:HKMC_DiPO PORTS_RC=13 svc; check "  other names: asked" test "$(nr)" = 3
bt po6; svc; bt po7; PORTS_LINE=ports=off:HKMC_DiPO PORTS_RC=13 svc; bt po8; PORTS_LINE=ports=off:HKMC_DiPO PORTS_RC=13 JMK_PARK_RC=1 JMK_PARK_WORD=notp svc; check "  a boot that found nothing off starts the count anew; one that could not repair (not P) does not count" bash -c "[ $(nr) = 4 ] && grep -q '^1 ' '$SD/ports-off'"
rm -f "$SD/ports-off"
# hud-ask's profile leaves out an app that this car sent back: the status names it all the same (else the menu asks for the car's files every day)
LP0=$LPS; export LPS="$LPS"$'\n/system/app/PhoneProjection.odex mounted'; pst() { echo "$(st state) [$(st patched)] [$(st stock_apps)]"; }; bt pb1; svc; A0=$(pst)
echo "PhoneProjection 11111111111111111111111111111111 k 1 hit anr" > "$SD/ports-pass"; bt pb2; svc; A1=$(pst); rm -f "$SD/ports-pass"
echo "set=$CSET app=HKMC_DiPO why=dexopt failed" > "$SD/bridge-off"; bt pb3; svc; A2=$(pst); echo "set=h1 app=HKMC_DiPO why=dexopt failed" > "$SD/bridge-off"; bt pb4; svc; A3=$(pst); rm -f "$SD/bridge-off" "$SD/bridge-half"
check "an app that is not in the profile: not named; sent back by the canary, or the bridge closed in this set: named, as stock; another set's word: not ($A0 | $A1 | $A2 | $A3)" bash -c "case '$A0' in *pp*|*Phone*) exit 1 ;; esac; case '$A1' in 'active ['*pp*'] [PhoneProjection]') ;; *) exit 1 ;; esac; case '$A2' in *pp*PhoneProjection*) ;; *) exit 1 ;; esac; [ '$A3' = '$A0' ]"
mkdir -p "$SD/ports"; echo file=PhoneProjection > "$SD/ports/PhoneProjection"; bt pb5; svc; A4=$(pst); rm -f "$SD/ports/PhoneProjection"
check "  taken out by a server's switch after it was built here (its record): named too, as stock" test "$A4" = "$A1"
export LPS=$LP0
# C5: in the boot that ran the install only the reboot shows anything
car c5; export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex unmounted\n/system/app/HKMC_DiPO.odex unmounted'; post; echo 99 > "$T/mute"; svc; check "C5: right after the install, no answer to the service: still 'reboot', no boot-no-answer report" bash -c "[ '$(st state)' = reboot ] && ! ls '$T/data/nemesis/jmk-autoplay-hud/outbox' '$T/data/local/tmp/jmk-map-menu/outbox' 2>/dev/null | grep -q no-answer"
PROFILE_LINE="profile=none (the code could not be read)" svc; check "  nor when the code could not be read then" test "$(st state)" = reboot
echo boot-Z > "$T/proc/sys/kernel/random/boot_id"; echo 99 > "$T/mute"; svc; check "  the next boot asks: checking" test "$(st state)" = checking; rm -f "$T/mute"
unset JMK_PARK_RC JMK_PARK_WORD

# ================ NEMESIS 1.18.0 (12-25, PROCESS-FLOWS 6z.9): a file every step let through has no row and no mount. The same car in both shapes: the whole status file, the repairs and the reports are the same
AP5="HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection"; ILIB=libautoreceiver_infobank.so
S_md5() { set -- $(command md5 -r "$T$1"); echo "$1"; }
P2APPS='profile=p1 parts=a b apps=HKMC_GPM,HKMC_DiPO libs=libautoreceiver_infobank.so knobs=log via=stock'
ncar() {   # ncar <name>: a car with the five apps and the library as the firmware has them, settled in another boot than the install's
    car "$1"; mkdir -p "$T/system/app" "$T/data/nemesis/livepatch/cache/pass" "$T/data/local/tmp/jmk-map-menu/outbox"; local a
    for a in $AP5; do echo "stock $a" > "$T/system/app/$a.odex"; done; echo "stock lib" > "$T/system/lib/$ILIB"
    post; SD=$T/data/nemesis/jmk-autoplay-hud; NP=$T/data/nemesis/jmk-autoplay-hud.ports; HL=$T/data/nemesis/jmk-autoplay-hud.log; read -r CSET < "$P/tools/p/set"; export PROFILE_LINE=$P2APPS JMK_PARK_RC=0 JMK_PARK_WORD=p; : > "$T/nem.log"
}
rowof() { echo "$1 /data/nemesis/livepatch/out$1 $2 $3 0123456789abcdef0123456789abcdef01234567" >> "$T/data/nemesis/livepatch/table"; }
shape() {   # shape <old|new|upd> <ours...> : <passed...>: what `livepatch status`, the table and the cache say. old = 1.17.4 (a copy, mounted), new = 1.18.0 (nothing, its note), upd = the first boot of 1.18.0 over 1.17.4 (the copy's row, not mounted)
    local how=$1 pass= x t m l=$'wrapper=1 safe=0'; shift; : > "$T/data/nemesis/livepatch/table"; rm -f "$T/data/nemesis/livepatch/cache/pass"/*
    for x in "$@"; do
        [ "$x" != : ] || { pass=1; continue; }
        case "$x" in *.so) t=/system/lib/$x ;; *) t=/system/app/$x.odex ;; esac; m=$(S_md5 "$t")
        if [ -z "$pass" ]; then rowof "$t" "$m" 22222222222222222222222222222222; l="$l"$'\n'"$t mounted"
        else case $how in old) rowof "$t" "$m" "$m"; l="$l"$'\n'"$t mounted" ;; upd) rowof "$t" "$m" "$m"; l="$l"$'\n'"$t unmounted" ;; new) : > "$T/data/nemesis/livepatch/cache/pass/$m.0123456789abcdef0123456789abcdef01234567" ;; esac; fi
    done
    export LPS=$l
}
rec10() { echo "$1 10 ${2:-table} 1 n $(S_md5 "/system/app/$1.odex") - $CSET partA odex fam=- ctx=on key=- fw=- eng=- deps=-${3:+ no=$3}" >> "$NP"; }
said() { grep -v '^at=' "$SD/status"; echo "repairs=$(grep -c '^repair' "$T/nem.log") job=$(tail -1 "$T/nemjob.log" 2>/dev/null)"; ls "$SD/outbox" "$T/data/local/tmp/jmk-map-menu/outbox" 2>/dev/null | grep -v '^/' | grep -v 'port-' | sort -u; }
both() {   # both <name> <function that makes the case, given the shape>: the three shapes say the same
    local h; for h in old new upd; do ncar "n-$h"; "$2" $h; bt "$h-1"; sed "s/$h-1/x/" "$T/proc/sys/kernel/random/boot_id" > "$WORK/bid"; cat "$WORK/bid" > "$T/proc/sys/kernel/random/boot_id"; svc; said > "$WORK/said.$h"; done
    if cmp -s "$WORK/said.old" "$WORK/said.new" && cmp -s "$WORK/said.old" "$WORK/said.upd"; then ok "$1: $(tr '\n' ' ' < "$WORK/said.old" | cut -c1-170)"; else fail "$1" "$(diff "$WORK/said.old" "$WORK/said.new" | tr '\n' ' ' | cut -c1-300) // $(diff "$WORK/said.old" "$WORK/said.upd" | tr '\n' ' ' | cut -c1-300)"; fi
}
c_chk() { shape $1 HKMC_DiPO $ILIB : HKMC_GPM; rec10 HKMC_GPM table odexcheck; export STALE_LINE=stale=HKMC_GPM STALE_RC=12; }
both "1.18.0: the on-car check refused the build" c_chk; check "  and that is: active, named as stock, no repair" bash -c "grep -qx state=active '$WORK/said.new' && grep -qx stock_apps=HKMC_GPM '$WORK/said.new' && grep -q '^repairs=0' '$WORK/said.new'"
check "  its log line says why" grep -q 'HKMC_GPM.odex is the stock file and not a failed mount (its step let it through)' "$T/../car.n-new/data/nemesis/jmk-autoplay-hud.log"
c_n10() { shape $1 HKMC_DiPO $ILIB : HKMC_GPM; rec10 HKMC_GPM HKMC_GPM nport10; unset STALE_LINE STALE_RC; }
both "  nport could not port it" c_n10
c_two() { c_chk $1; STALE_LINE="stale=HKMC_GPM HKMC_DiPO"; }
both "  another app beside it is stale: failed, one repair" c_two; check "  (one repair)" grep -q '^repairs=1' "$WORK/said.new"; unset STALE_LINE STALE_RC
c_na() { shape $1 HKMC_DiPO $ILIB : HKMC_GPM; mkdir -p "$SD/no-answer"; echo "boot-0 1 $CSET no answer from hud-ask" > "$SD/no-answer/HKMC_GPM"; }
both "1.18.0: no answer at the install: built again at the next boot" c_na; check "  one repair, in job mode, then 'reboot'" bash -c "grep -qx state=reboot '$WORK/said.new' && grep -qx 'repairs=1 job=job=jmk-autoplay-hud-repair' '$WORK/said.new'"
for h in old new; do ncar "nn-$h"; c_na $h; for b in 1 2 3 4 5; do bt "nn$b"; svc; done; echo "$(grep -c '^repair' "$T/nem.log") $(st state) $(ls "$SD/outbox" | grep -c no-answer-stopped)" > "$WORK/nn.$h"; done
check "  never an answer: three repairs, then none, one report, as with 1.17.4" bash -c "cmp -s '$WORK/nn.old' '$WORK/nn.new' && [ \"\$(cat '$WORK/nn.new')\" = '3 active 1' ]"
c_half() { export PROFILE_LINE="profile=p1 parts=a apps=HKMC_GPM,HKMC_DiPO,Iap2ServerApp libs= knobs=log via=stock"; shape $1 HKMC_GPM HKMC_DiPO Iap2ServerApp : PhoneProjection; echo "HKMC_GPM 0 HKMC_GPM 1 boot aaaa bbbb $CSET p_tbt" > "$NP"; echo "set=$CSET app=PhoneProjection why=exit 10" > "$SD/bridge-off"; }
both "1.18.0: half a bridge of the table" c_half; check "  one repair, swapped at once" grep -qx 'repairs=1 job=job=' "$WORK/said.new"
for h in old new; do ncar "nh-$h"; c_half $h; bt nh1; svc; bt nh2; svc; bt nh3; svc; grep -c '^repair' "$T/nem.log" > "$WORK/nh.$h"; done; check "  once only, as with 1.17.4" bash -c "[ \"\$(cat '$WORK/nh.old') \$(cat '$WORK/nh.new')\" = '1 1' ]"
c_can() { shape $1 HKMC_GPM HKMC_DiPO $ILIB : PhoneProjection; echo "PhoneProjection $(S_md5 /system/app/PhoneProjection.odex) k 1 crash" > "$SD/ports-pass"; }
both "1.18.0: PhoneProjection sent back by the canary" c_can; check "  patched= keeps pp, stock_apps= names it" bash -c "grep -q '^patched=.*pp' '$WORK/said.new' && grep -qx stock_apps=PhoneProjection '$WORK/said.new'"
c_rec() { shape $1 HKMC_GPM HKMC_DiPO $ILIB : PhoneProjection; rm -f "$T/data/nemesis/livepatch/cache/pass"/*; mkdir -p "$SD/ports"; echo file=PhoneProjection > "$SD/ports/PhoneProjection"; }
both "1.18.0: PhoneProjection taken out by a switch after it was built here" c_rec; check "  named as stock too" grep -qx stock_apps=PhoneProjection "$WORK/said.new"
c_gone() { shape $1 HKMC_DiPO $ILIB : HKMC_GPM; export STALE_LINE=stale=HKMC_GPM STALE_RC=12; }
both "1.18.0: stock without a word of ours, and it is stale" c_gone; check "  failed, one repair" bash -c "grep -qx state=failed '$WORK/said.new' && grep -q '^repairs=1' '$WORK/said.new'"; unset STALE_LINE STALE_RC
c_off() { shape $1 HKMC_GPM $ILIB : HKMC_DiPO; rec10 HKMC_DiPO; export PORTS_LINE=ports=off:HKMC_GPM PORTS_RC=13; }
both "1.18.0: a server's switch takes another app out" c_off; unset PORTS_LINE PORTS_RC
# what stays a failure
f18() { check "$1" bash -c "[ '$(st state)' = failed ] && [ '$(st reason)' = '$2' ] && [ $(grep -c '^repair' "$T/nem.log") = 0 ]"; }
ncar nf1; shape new HKMC_DiPO $ILIB; bt f1; svc; f18 "1.18.0: no row, no record, no note: failed as before" "not mounted after the reboot: HKMC_GPM"
ncar nf2; shape new HKMC_DiPO $ILIB : HKMC_GPM; bt f2; svc; f18 "  NEMESIS's note, but no reason of ours and not stale: failed as before" "not mounted after the reboot: HKMC_GPM"
ncar nf8; export PROFILE_LINE="${P2APPS/HKMC_DiPO/HKMC_DiPO,PhoneProjection}"; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$SD/ports"; echo file=PhoneProjection > "$SD/ports/PhoneProjection"; echo "set=$CSET app=Iap2ServerApp why=x" > "$SD/bridge-off"
bt f8; svc; check "  the profile still names it: its old record and a closed bridge are no reason: failed" bash -c "[ '$(st state)' = failed ] && [ '$(st reason)' = 'not mounted after the reboot: PhoneProjection' ]"
ncar nf3; shape new HKMC_DiPO $ILIB; rec10 HKMC_GPM; echo "another stock file" > "$T/system/app/HKMC_GPM.odex"; bt f3; svc; f18 "  a record of another file: failed" "not mounted after the reboot: HKMC_GPM"
ncar nf4; shape new HKMC_DiPO $ILIB; rec10 HKMC_GPM; rm -f "$T/system/app/HKMC_GPM.odex"; bt f4; svc; f18 "  the file is not there: failed" "not mounted after the reboot: HKMC_GPM"
ncar nf5; shape new HKMC_GPM HKMC_DiPO $ILIB; LPS=${LPS/HKMC_GPM.odex mounted/HKMC_GPM.odex unmounted}; rec10 HKMC_GPM; bt f5; svc; f18 "  a row of our own build that is not mounted: failed, whatever a record says" "LivePatch took these down at boot: HKMC_GPM"
ncar nf6; shape upd HKMC_DiPO $ILIB : HKMC_GPM; rec10 HKMC_GPM; echo "V041" > "$T/system/app/HKMC_GPM.odex"; bt f6; svc; f18 "  a copy's row and another stock file now (a firmware update): not read as left" "LivePatch took these down at boot: HKMC_GPM"
ncar nf7; shape upd HKMC_DiPO $ILIB : HKMC_GPM; rec10 HKMC_GPM; echo "half a li" >> "$T/data/nemesis/livepatch/table"; bt f7; svc; f18 "  a table of another shape: nothing is read from it" "LivePatch took these down at boot: HKMC_GPM"
# the library's old copy, the restart that is still to come, the install's own boot
for h in old upd; do ncar "nl-$h"; shape $h HKMC_GPM HKMC_DiPO : $ILIB; bt nl; svc; said > "$WORK/nl.$h"; done; check "1.18.0: the old copy of a library is not 'taken down': active, no reason" bash -c "cmp -s '$WORK/nl.old' '$WORK/nl.upd' && grep -qx state=active '$WORK/nl.upd'"
ncar nw; shape new HKMC_GPM HKMC_DiPO $ILIB; LPS=${LPS/HKMC_GPM.odex mounted/HKMC_GPM.odex unmounted}; bt nw; echo "boot-nw /system/app/HKMC_GPM.odex" > "$T/data/nemesis/livepatch/swap.wait"; svc; check "1.18.0: a new build waits for the restart (swap.wait of this boot): not a failure" test "$(st state)" = active
bt nw2; svc; check "  the same line in another boot says nothing" test "$(st state)" = failed
ncar ni; shape new HKMC_DiPO $ILIB : HKMC_GPM; rec10 HKMC_GPM; svc; check "1.18.0: in the boot the install ran in: reboot, nothing is judged" bash -c "[ '$(st state)' = reboot ] && ! grep -q 'not a failed mount' '$HL'"

# ---- the audit of 12-25: what waits for the restart is neither fixed nor judged, and what is only said to be up is not mounted
unset JMK_STALE_MAX   # the shipped count again: it is what H2 is about
nrp() { grep -c "^repair" "$T/nem.log"; }; nw() { WF=$T/data/nemesis/livepatch/swap.wait; JF=$T/data/nemesis/livepatch/swap.job; }   # NEMESIS's two lists of this car: the restart's, and a job's between its commit and its swap
down() { LPS=${LPS/$1.odex mounted/$1.odex unmounted}; }
rec0() { echo "$1 0 $1 1 n $(S_md5 "/system/app/$1.odex") 22222222222222222222222222222222 $CSET p_tbt odex fam=base ctx=on key=k fw=f eng=nport+1:2 deps=d" >> "$NP"; }
boxes() { ls "$SD/outbox" "$T/data/local/tmp/jmk-map-menu/outbox" 2>/dev/null | grep -- "$1" | sort -u | grep -c .; }
f5() { local l a b c d e x; while read -r a b c d e x; do [ "$a" != "$1" ] || echo "$e"; done < "$NP"; }
ncar h1; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; down HKMC_GPM; rec0 HKMC_GPM; bt h1; echo "boot-h1 /system/app/HKMC_GPM.odex" > "$WF"; svc
check "H1: a port that waits for the restart is not reported as mounted, its line keeps n" test "$(f5 HKMC_GPM) $(boxes mounted) $(st state)" = "n 0 active"
bt h1b; shape new HKMC_GPM HKMC_DiPO $ILIB; svc; check "  the boot it is up in: reported, once" test "$(f5 HKMC_GPM | grep -c '^n$') $(boxes mounted) $(st state)" = "0 1 active"
ncar h1c; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; rec0 HKMC_GPM; bt h1c; echo "boot-h1c /system/app/HKMC_GPM.odex" > "$WF"; svc
check "  an older result of ours is still up while the new one waits: the same" test "$(f5 HKMC_GPM) $(boxes mounted) $(st state)" = "n 0 active"
ncar h1d; nw; shape new HKMC_DiPO $ILIB : HKMC_GPM; rec0 HKMC_GPM; mkdir -p "$SD/no-answer"; echo "boot-0 1 $CSET x" > "$SD/no-answer/HKMC_GPM"; bt h1d; JMK_PARK_RC=1 svc
check "  nor one that is the stock file for want of an answer" test "$(f5 HKMC_GPM) $(boxes mounted)" = "n 0"
hw() {   # hw <name> <list: wait|job>: the boot service's repair ran in this boot, the service starts again before the restart
    ncar "$1"; nw; shape new HKMC_DiPO $ILIB : HKMC_GPM; rec10 HKMC_GPM; bt "$1"; STALE_LINE="stale=HKMC_GPM kind=bpopen" STALE_RC=12 svc
    shape new HKMC_GPM HKMC_DiPO $ILIB; down HKMC_GPM; if [ "$2" = wait ]; then echo "boot-$1 /system/app/HKMC_GPM.odex" > "$WF"; else printf '/system/app/HKMC_GPM.odex\tcom.x\t\n' > "$JF"; fi; svc
}
hw h2 wait; check "H2: the repair waits for the restart, the service starts again: the count of the repairs stays, nothing is said to be repaired" test "$(cat "$SD/stale-asked" 2>/dev/null) $(boxes stale-repaired) $(nrp)" = "1 HKMC_GPM 0 1"
check "  that is active, as before the second look; the log says why nothing is judged" bash -c "[ '$(st state)' = active ] && grep -q 'waits for the restart: neither repaired nor judged' '$HL'"
check "  this firmware is not written down as the good one yet" bash -c "! grep -q . '$SD/good-fw' 2>/dev/null"
rm -f "$WF"; for b in 1 2 3 4; do shape new HKMC_DiPO $ILIB : HKMC_GPM; bt "h2-$b"; STALE_LINE="stale=HKMC_GPM kind=bpopen" STALE_RC=12 svc; shape new HKMC_GPM HKMC_DiPO $ILIB; down HKMC_GPM; echo "boot-h2-$b /system/app/HKMC_GPM.odex" > "$WF"; svc; done
check "  a repair that never helps, the service started twice in every boot: two repairs in all, then none" test "$(nrp) $(boxes stale-repair-stopped)" = "2 1"
bt h2z; rm -f "$WF"; shape new HKMC_GPM HKMC_DiPO $ILIB; svc; check "  up after the restart: now it is repaired, the count goes, one report" test "$([ -f "$SD/stale-asked" ] || echo gone) $(boxes stale-repaired)" = "gone 1"
hw h2j job; check "H2, A3: between the commit and the swap (swap.job) the same" test "$(cat "$SD/stale-asked" 2>/dev/null) $(boxes stale-repaired) $(nrp) $(st state)" = "1 HKMC_GPM 0 1 active"
bt h2j2; LPS=${LPS/wrapper=1/wrapper=0}; svc; check "  a list left there with the wrapper off says nothing (no boot of NEMESIS ever takes it away)" test "$(st state)" = failed
ncar h2p; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; echo "1 $CSET HKMC_GPM" > "$SD/ports-off"; bt h2p; echo "boot-h2p /system/app/HKMC_DiPO.odex" > "$WF"; svc; check "  the count of the switched-off ports stays too" grep -q '^1 ' "$SD/ports-off"
rm -f "$WF"; bt h2p2; svc; check "    and goes when nothing waits" test ! -f "$SD/ports-off"
for h in old new; do ncar "h2f-$h"; nw; c_gone $h; bt h2f; svc; grep -E '^(state|reason)=' "$SD/status" > "$WORK/h2f.$h"
    if [ $h = new ]; then unset STALE_LINE STALE_RC; shape new HKMC_GPM HKMC_DiPO $ILIB; down HKMC_GPM; echo "boot-h2f /system/app/HKMC_GPM.odex" > "$WF"; fi; svc; grep -E '^(state|reason)=' "$SD/status" >> "$WORK/h2f.$h"; echo "$(nrp)" >> "$WORK/h2f.$h"; unset STALE_LINE STALE_RC; done
check "H2: a failed mount whose repair waits for the restart stays failed in that boot, as with 1.17.4" cmp -s "$WORK/h2f.old" "$WORK/h2f.new"
ncar h2m; nw; export STALE_LINE=stale=HKMC_GPM STALE_RC=12; shape new HKMC_GPM HKMC_DiPO $ILIB; down HKMC_GPM; bt h2m; echo "boot-h2m /system/app/HKMC_GPM.odex" > "$WF"; svc
check "  somebody else's repair waits for it (an older AutoPlay still calls it stale): no second repair, nothing counted" test "$(nrp) $([ -f "$SD/stale-asked" ] || echo none)" = "0 none"
STALE_LINE="stale=HKMC_GPM HKMC_DiPO"; bt h2m2; echo "boot-h2m2 /system/app/HKMC_GPM.odex" > "$WF"; svc; check "    another app beside it does not wait: one repair" test "$(nrp)" = 1; unset STALE_LINE STALE_RC
# H3: the canary's line is of the stock file it was written for. An app's line holds the md5 of the code, which only a VM can read: asked for only when nothing else has an answer
C1=11111111111111111111111111111111; C2=22222222222222222222222222222222; NVA=HKMC_Navi_ExSL
h3() {   # h3 <name> <2nd word of the line> <code now>: the profile names the navigation, hud-ask says not stale (AutoPlay 2.0.0)
    ncar "$1"; export PROFILE_LINE="${P2APPS/HKMC_DiPO/HKMC_DiPO,$NVA}"; shape new HKMC_GPM HKMC_DiPO $ILIB; echo "$NVA $2 k 1 anr traces.txt" > "$SD/ports-pass"; bt "$1"; REAL_WAIT=1 CODE_NOW=$3 svc; }
vms() { [ -f "$T/vm.log" ] && grep -c '^vm' "$T/vm.log" || echo 0; }
h3 h3a $C1 $C2; check "H3: the canary's line of another firmware's file is no reason: failed as before" test "$(st state) $(st reason)" = "failed not mounted after the reboot: $NVA"
h3 h3b $C1 $C1; check "  of this very code: this car's canary, active; one look into the file" test "$(st state) $(vms) $(nrp) $(grep -c "this car's canary, by its code" "$HL")" = "active 1 0 1"
ncar h3c; M=$(S_md5 /system/app/$NVA.odex); h3 h3c "$M" $C2; check "  a line with the md5 of the file itself: active without a look" test "$(st state) $(vms)" = "active 0"
h3 h3d $C1 none; check "  the code cannot be read: the line stands, the log says so" bash -c "[ '$(st state)' = active ] && grep -q 'could not be read (exit .*: its canary line stands' '$HL'"
h3 h3e $C1 $C2; export PROFILE_LINE=$P2APPS; rm -f "$T/vm.log"; bt h3e2; svc; check "  the profile leaves it out: as before, no look" test "$(st state) $(vms)" = "active 0"
# the re-audit of 12-25: the service has the ANDROID_DATA of whoever started NEMESIS's watchdog (init: /data; the Manager, adb or another package's program: anything, or none)
for w in none unwritable foreign; do
    case $w in none) AD= ;; unwritable) AD=$WORK/ro; mkdir -p "$AD/dalvik-cache"; chmod 500 "$AD/dalvik-cache" ;; foreign) AD=$WORK/other/var; mkdir -p "$AD/dalvik-cache" ;; esac
    export ANDROID_DATA=$AD; [ -n "$AD" ] || unset ANDROID_DATA
    h3 "h3v-$w" $C1 $C2; r="$(st state)"; h3 "h3w-$w" $C1 $C1; check "H3, ANDROID_DATA $w: another file's line is failed, this car's canary active, each by its code" test "$r $(st state) $(vms) $(grep -c 'could not be read' "$HL")" = "failed active 1 0"
    check "  the VM's cache is a folder of its own, gone afterwards" test "$(ls "$WORK/other/var/dalvik-cache" 2>/dev/null | grep -c .) $(ls -d "$SD"/canary.* 2>/dev/null | grep -c .)" = "0 0"
done; unset ANDROID_DATA; chmod 700 "$WORK/ro/dalvik-cache"
# H4: NEMESIS's own safe mode of one boot is not in `livepatch status`
for w in 2 3; do ncar "h4-$w"; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; down HKMC_GPM; down HKMC_DiPO; bt "h4-$w"; echo "boot-h4-$w $w" > "$T/data/nemesis/livepatch/safeboot"; svc
    check "H4: safe mode of this boot (safeboot $w): state=safe, nothing reported or repaired" test "$(st state) $(boxes boot-failed) $(nrp)" = "safe 0 0"; done
bt h4n; svc; check "  the word of another boot says nothing" test "$(st state)" = failed
echo "boot-h4n 1" > "$T/data/nemesis/livepatch/safeboot"; svc; check "  nor a word NEMESIS does not write" test "$(st state)" = failed

# CpSplitW (6z.9 + audit B9): hud_cp_split_w default ON via flag_is_off; damaged flags or explicit hud_cp_split_w=0 sets persist.gen5w.hud.cpsw.off=1
ncar cpsw_def; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; svc
check "CpSplitW: absent flags file -> default ON (cpsw.off empty)" test -z "$(grep '^persist\.gen5w\.hud\.cpsw\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)"
ncar cpsw_dmg; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates"; printf 'GARBAGE_CORRUPT_NO_SEQ\n' > "$T/data/nemesis/jmk-updates/flags"; svc
check "CpSplitW: damaged flags file -> fail-safe OFF (flag_is_off B9)" test "$(grep '^persist\.gen5w\.hud\.cpsw\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
ncar cpsw_off; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates"; printf '# jmk flags seq=1\nhud_cp_split_w=0\n' > "$T/data/nemesis/jmk-updates/flags"; svc
check "CpSplitW: explicit hud_cp_split_w=0 -> persist.gen5w.hud.cpsw.off=1" test "$(grep '^persist\.gen5w\.hud\.cpsw\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"

# GpmBtRereg (Issue #61 4b, 6z.11 + audit B9): hud_gpm_bt_rereg default ON via flag_is_off; damaged flags or explicit hud_gpm_bt_rereg=0 sets persist.gen5w.hud.gbtr.off=1
ncar gbtr_def; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; svc
check "GpmBtRereg: absent flags -> default ON (gbtr.off empty)" test -z "$(grep '^persist\.gen5w\.hud\.gbtr\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)"
ncar gbtr_dmg; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates"; printf 'GARBAGE_CORRUPT_NO_SEQ\n' > "$T/data/nemesis/jmk-updates/flags"; svc
check "GpmBtRereg: damaged flags -> fail-safe OFF (flag_is_off B9)" test "$(grep '^persist\.gen5w\.hud\.gbtr\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
ncar gbtr_off; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates"; printf '# jmk flags seq=1\nhud_gpm_bt_rereg=0\n' > "$T/data/nemesis/jmk-updates/flags"; svc
check "GpmBtRereg: explicit hud_gpm_bt_rereg=0 -> persist.gen5w.hud.gbtr.off=1" test "$(grep '^persist\.gen5w\.hud\.gbtr\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"

# CpScale (6z.11 + audit B4/B9/B10): hud_cp_scale default ON via flag_is_off; cp_scale & cp_scale_gen sync into props and run/cp-scale; active probe keeps 100; boot n==1 clears stale cp-scale-hit
ncar cpscl_def; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/local/tmp/jmk-autoplay-hud/run"; printf 'cp_scale=80\ncp_scale_gen=2\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"; svc
check "CpScale: absent flags -> default ON (cpscl.off empty)" test -z "$(grep '^persist\.gen5w\.hud\.cpscl\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)"
check "CpScale: cp_scale=80 -> persist.gen5w.hud.cp.scale=80" test "$(grep '^persist\.gen5w\.hud\.cp\.scale=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "80"
check "CpScale: cp_scale_gen=2 -> persist.gen5w.hud.cpscl.gen=2" test "$(grep '^persist\.gen5w\.hud\.cpscl\.gen=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "2"
check "CpScale: run/cp-scale synced to 80 0" test "$(cat "$T/data/local/tmp/jmk-autoplay-hud/run/cp-scale" 2>/dev/null)" = "80 0"
ncar cpscl_dmg; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/local/tmp/jmk-autoplay-hud/run"; printf 'GARBAGE_CORRUPT_NO_SEQ\n' > "$T/data/nemesis/jmk-updates/flags"; printf 'cp_scale=80\ncp_scale_gen=2\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"; svc
check "CpScale: damaged flags -> fail-safe OFF (flag_is_off B9)" test "$(grep '^persist\.gen5w\.hud\.cpscl\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
check "CpScale: damaged flags forces run/cp-scale to 100 0" test "$(cat "$T/data/local/tmp/jmk-autoplay-hud/run/cp-scale" 2>/dev/null)" = "100 0"
ncar cpscl_off; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/local/tmp/jmk-autoplay-hud/run"; printf '# jmk flags seq=1\nhud_cp_scale=0\n' > "$T/data/nemesis/jmk-updates/flags"; printf 'cp_scale=80\ncp_scale_gen=2\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"; svc
check "CpScale: explicit hud_cp_scale=0 -> persist.gen5w.hud.cpscl.off=1" test "$(grep '^persist\.gen5w\.hud\.cpscl\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
check "CpScale: hud_cp_scale=0 forces run/cp-scale to 100 0" test "$(cat "$T/data/local/tmp/jmk-autoplay-hud/run/cp-scale" 2>/dev/null)" = "100 0"
ncar cpscl_prb; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/local/tmp/jmk-autoplay-hud/run"
printf 'cp_scale=80\ncp_scale_gen=2\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"
printf '100 0\n' > "$T/data/local/tmp/jmk-autoplay-hud/run/cp-scale"
printf 'probe_pct=80\nprobe_gen=2\n' > "$T/data/local/tmp/jmk-autoplay-hud/run/cp-scale-state"
printf 'pct=80\ngen=2\nboot=old-boot\n' > "$T/data/local/tmp/jmk-autoplay-hud/run/cp-scale-hit"
svc
check "CpScale (B4): active probe_pct/probe_gen keeps run/cp-scale at 100 0" test "$(cat "$T/data/local/tmp/jmk-autoplay-hud/run/cp-scale" 2>/dev/null)" = "100 0"
check "CpScale (B10): first service start of boot (n==1) clears stale cp-scale-hit" test ! -e "$T/data/local/tmp/jmk-autoplay-hud/run/cp-scale-hit"

# FirstPlay (2026-12-29, 154412 D-11): hud_first_play default ON via flag_is_off; damaged flags or explicit hud_first_play=0 -> fplay.off=1 & ap.fplay.off cleared
ncar fplay_def; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/local/tmp/jmk-autoplay-hud"; printf 'first_play_off=1\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"; svc
check "FirstPlay: absent flags -> default ON (hud.fplay.off empty)" test -z "$(grep '^persist\.gen5w\.hud\.fplay\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)"
check "FirstPlay: first_play_off=1 -> persist.gen5w.ap.fplay.off=1" test "$(grep '^persist\.gen5w\.ap\.fplay\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
ncar fplay_dmg; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/local/tmp/jmk-autoplay-hud"; printf 'GARBAGE_CORRUPT_NO_SEQ\n' > "$T/data/nemesis/jmk-updates/flags"; printf 'first_play_off=1\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"; svc
check "FirstPlay: damaged flags -> fail-safe OFF (flag_is_off D-11)" test "$(grep '^persist\.gen5w\.hud\.fplay\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
check "FirstPlay: damaged flags clears persist.gen5w.ap.fplay.off" test -z "$(grep '^persist\.gen5w\.ap\.fplay\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)"
ncar fplay_off; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/local/tmp/jmk-autoplay-hud"; printf '# jmk flags seq=1\nhud_first_play=0\n' > "$T/data/nemesis/jmk-updates/flags"; printf 'first_play_off=1\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"; svc
check "FirstPlay: explicit hud_first_play=0 -> persist.gen5w.hud.fplay.off=1" test "$(grep '^persist\.gen5w\.hud\.fplay\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
check "FirstPlay: hud_first_play=0 clears persist.gen5w.ap.fplay.off" test -z "$(grep '^persist\.gen5w\.ap\.fplay\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)"

# StarPopup (Issue #82, 6z.14): hud_star_popup default ON via flag_is_off (D-11); damaged flags or explicit hud_star_popup=0 sets persist.gen5w.hud.starp.off=1
ncar starp_def; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; svc
check "StarPopup: absent flags -> default ON (starp.off empty)" test -z "$(grep '^persist\.gen5w\.hud\.starp\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)"
ncar starp_dmg; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates"; printf 'GARBAGE_CORRUPT_NO_SEQ\n' > "$T/data/nemesis/jmk-updates/flags"; svc
check "StarPopup: damaged flags -> fail-safe OFF (flag_is_off D-11)" test "$(grep '^persist\.gen5w\.hud\.starp\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
ncar starp_off; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates"; printf '# jmk flags seq=1\nhud_star_popup=0\n' > "$T/data/nemesis/jmk-updates/flags"; svc
check "StarPopup: explicit hud_star_popup=0 -> persist.gen5w.hud.starp.off=1" test "$(grep '^persist\.gen5w\.hud\.starp\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "1"
ncar starp_on; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates"; printf '# jmk flags seq=1\nhud_star_popup=1\n' > "$T/data/nemesis/jmk-updates/flags"; svc
check "StarPopup: valid header + hud_star_popup=1 -> ON (starp.off empty)" test -z "$(grep '^persist\.gen5w\.hud\.starp\.off=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)"

# StockLaneDist hud_ldist_cfg + StockHold hud_slhturn_cfg (151146 + 154121 #2 + 160246): params -> props, AND live params change updates props in apply_config without force/reboot
ncar ldist_cfg; nw; shape new HKMC_GPM HKMC_DiPO $ILIB; mkdir -p "$T/data/nemesis/jmk-updates"
printf '# jmk flags seq=10\n' > "$T/data/nemesis/jmk-updates/flags"
printf '# jmk params seq=10\nhud_ldist_cfg=15;80;120;40000;20000;8000\nhud_slhturn_cfg=40;4;8\n' > "$T/data/nemesis/jmk-updates/params"
svc
check "hud_ldist_cfg: valid server param sets persist.gen5w.hud.ldist.cfg" test "$(grep '^persist\.gen5w\.hud\.ldist\.cfg=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "15;80;120;40000;20000;8000"
check "hud_slhturn_cfg: valid server param sets persist.gen5w.hud.slht.cfg" test "$(grep '^persist\.gen5w\.hud\.slht\.cfg=' "$T/props" 2>/dev/null | tail -1 | cut -d= -f2-)" = "40;4;8"
check "hud_ldist_cfg + hud_slhturn_cfg: apply_config signature updates both props live when params change while running" sh -c '
    OPATH="$PATH"; export JMK_HUD_TEST_ROOT="'"$T"'"; PKG="'"$P"'"; ID=jmk-autoplay-hud
    . "$PKG/scripts/lp-common.sh"; PATH="$OPATH:$PATH"
    getprop() { grep "^$1=" "'"$T"'/props" 2>/dev/null | tail -1 | cut -d= -f2-; }
    setprop() { echo "$1=$2" >> "'"$T"'/props"; }
    log() { :; }
    . "$PKG/scripts/lp-settings.sh"
    apply_config "" force
    v1="$(getprop persist.gen5w.hud.ldist.cfg)|$(getprop persist.gen5w.hud.slht.cfg)"
    printf "# jmk params seq=10\nhud_ldist_cfg=20;90;150;45000;25000;9000\nhud_slhturn_cfg=50;5;10\n" > "'"$T"'/data/nemesis/jmk-updates/params"
    apply_config ""
    v2="$(getprop persist.gen5w.hud.ldist.cfg)|$(getprop persist.gen5w.hud.slht.cfg)"
    [ "$v1" = "15;80;120;40000;20000;8000|40;4;8" ] && [ "$v2" = "20;90;150;45000;25000;9000|50;5;10" ]
'

echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
