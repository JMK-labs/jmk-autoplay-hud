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
sleep() { :; }
ps() { echo "USER PID PPID VSIZE RSS WCHAN PC NAME"; command ps -A -o user=,pid=,ppid=,comm= 2>/dev/null; }   # the toolbox columns: USER PID PPID … (killtree reads PPID as the 3rd word)
am() { echo "am $*" >> "$JMK_HUD_TEST_ROOT/am.log"; return 0; }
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
    profile) echo "$PROFILE_LINE"; case "$PROFILE_LINE" in profile=none*) exit 10 ;; esac; exit 0 ;;
    stale) echo "${STALE_LINE:-stale=none}"; exit ${STALE_RC:-0} ;;
    ports) echo "${PORTS_LINE:-ports=ok}"; exit ${PORTS_RC:-0} ;;
    canary) echo "canary: watch HKMC_GPM"; [ -n "$CANARY_SLEEP" ] && sleep "$CANARY_SLEEP"; exit 0 ;;
    *) exit 1 ;;
esac
S
    cat > "$T/system/xbin/nemesis" <<'N'
#!/bin/sh
[ "$1 $2" = "livepatch status" ] && { printf '%s\n' "$LPS"; exit 0; }
[ "$1 $2" = "livepatch repair" ] && { echo "repair $3" >> "$JMK_HUD_TEST_ROOT/nem.log"; echo "job=$NEMESIS_JOB" >> "$JMK_HUD_TEST_ROOT/nemjob.log"; echo $$ > "$JMK_HUD_TEST_ROOT/nem.pid"
  if [ -n "$NEMESIS_JOB" ]; then mkdir -p "$JMK_HUD_TEST_ROOT/data/nemesis/queue"; echo "livepatch: /system/app/HKMC_GPM.odex changed; reboot to apply" >> "$JMK_HUD_TEST_ROOT/data/nemesis/nemesis.log"
    [ -f "$JMK_HUD_TEST_ROOT/data/nemesis/queue/reboot.req" ] || echo "reboot ${NEM_REQ_TOKEN:-$(cat "$JMK_HUD_TEST_ROOT/dev/.nemesis-boot")}" > "$JMK_HUD_TEST_ROOT/data/nemesis/queue/reboot.req"; fi; [ -n "$NEM_TRAP" ] && trap '' TERM; [ -n "$NEM_SLEEP" ] && { n=0; while [ $n -lt "$NEM_SLEEP" ]; do sleep 1; n=$((n + 1)); [ -z "$NEM_PROGRESS" ] || { mkdir -p "$JMK_HUD_TEST_ROOT/proc/$$"; echo "$$ (nemesis) S 1 1 1 0 -1 0 0 0 0 0 $n 0 0 0" > "$JMK_HUD_TEST_ROOT/proc/$$/stat"; }; done; }; exit 0; }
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
# next batch (a NQ5 V040 car 12-12, repeated boots): still stale after 2 repairs -> no third repair, one stale-repair-stopped report, failed with that reason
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
car u1; post; mkdir -p "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud"; printf 'id=jmk-autoplay-hud\npackage-version=0.3.21\n' > "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud/NEMESIS.data"; echo "nemesis install --update x.zip" > "$T/parent.cmdline"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall in an update: the update mark is left" test -f "$T/data/nemesis/jmk-autoplay-hud.update"
(cd "$P" && env_run sh ./scripts/postinstall.sh) > "$WORK/out" 2>&1
check "postinstall: the update mark is taken away" test ! -e "$T/data/nemesis/jmk-autoplay-hud.update"
echo "nemesis uninstall jmk-autoplay-hud" > "$T/parent.cmdline"; echo old > "$T/data/nemesis/jmk-autoplay-hud.update"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall of a real uninstall (the parent says uninstall, even when staged): no mark, a stale one is removed" test ! -e "$T/data/nemesis/jmk-autoplay-hud.update"
rm -rf "$T/data/local/tmp/nemesis" "$T/parent.cmdline"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall with nothing staged and no readable parent: a real uninstall, no mark" test ! -e "$T/data/nemesis/jmk-autoplay-hud.update"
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
car u4; post; fill_store; echo "nemesis uninstall jmk-autoplay-hud" > "$T/parent.cmdline"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1; RCU=$?
check "real uninstall: the STORE folder is gone (counters, guide, ring, capture, cap/ and the rest)" test ! -e "$(STF)"
check "  .ports and .wanted are gone" bash -c "[ ! -e '$T/data/nemesis/jmk-autoplay-hud.ports' ] && [ ! -e '$T/data/nemesis/jmk-autoplay-hud.wanted' ]"
check "  .log and .reported stay (outside.txt keep)" bash -c "[ -f '$T/data/nemesis/jmk-autoplay-hud.log' ] && [ -f '$T/data/nemesis/jmk-autoplay-hud.reported' ]"
check "  the log says the folder is gone, exit 0" bash -c "grep -q 'state: [0-9]* removed, the folder is gone' '$T/data/nemesis/jmk-autoplay-hud.log' && [ $RCU = 0 ]"
# 0.6.4 (the ambient 3.0.2 finding): a real uninstall removed our folders; a reinstall must not assume them: the postinstall and the service make them again
car u7; post; fill_store; echo "nemesis uninstall jmk-autoplay-hud" > "$T/parent.cmdline"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1; rm -f "$T/parent.cmdline"
check "reinstall after a real uninstall: before it, STORE and our tmp folder are gone" bash -c "[ ! -e '$(STF)' ] && [ ! -e '$T/data/local/tmp/jmk-autoplay-hud/req' ]"
post; check "  the postinstall makes STORE, installed, ports/ outbox/ and run/ req/ again (exit 0)" bash -c "[ $RC = 0 ] && [ -f '$(STF)/installed' ] && [ -d '$(STF)/ports' ] && [ -d '$(STF)/outbox' ] && [ -d '$T/data/local/tmp/jmk-autoplay-hud/run' ] && [ -d '$T/data/local/tmp/jmk-autoplay-hud/req' ]"
svc; check "  the boot service judges and writes its status and starts mark" bash -c "[ -f '$(STF)/status' ] && grep -q ' 1$' '$T/data/local/tmp/jmk-autoplay-hud/starts'"
car u5; post; fill_store; mkdir -p "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud"; printf 'id=jmk-autoplay-hud\n' > "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud/NEMESIS.data"; echo "nemesis install --update x.zip" > "$T/parent.cmdline"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "update: the day counters, guide and .ports stay (the new service sends them)" bash -c "[ -f '$(STF)/evt/20261210/x' ] && [ -f '$(STF)/guide' ] && [ -f '$T/data/nemesis/jmk-autoplay-hud.ports' ]"
car u6; post; fill_store; : > "$T/pm.log"; printf 'com.mnsoft.navi\n' > "$(HOLDL)"; echo "nemesis uninstall jmk-autoplay-hud" > "$T/parent.cmdline"; export PM_ENABLE_FAIL=com.mnsoft.navi
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1; unset PM_ENABLE_FAIL
check "real uninstall, an app could not be started again: only the stopped list stays" bash -c "[ \"\$(ls -A '$(STF)')\" = stopped ] && [ \"\$(cat '$(HOLDL)')\" = com.mnsoft.navi ]"
check "  the log names it" grep -q "kept .*stopped (apps that could not be started again)" "$T/data/nemesis/jmk-autoplay-hud.log"
# 0.3.20: nothing is reported as failed in the boot the install ran in (safe mode and the other failed states were reported before the first reboot); the next boot reports
car g1; post; mkdir -p "$T/data/local/tmp/jmk-map-menu/outbox"; export PROFILE_LINE="profile=none (the code could not be read)"; svc   # 0.6.4: safe mode is no failure any more: a code that cannot be read is
check "a failed state in the install's own boot (the code could not be read): state failed" test "$(st state)" = failed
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
# 0.3.9: the maneuver word switch (menu key turn_word -> persist.gen5w.hud.word.on): 1 is on, anything else off (the default), cleared at uninstall
car w; post; mkdir -p "$T/data/local/tmp/jmk-autoplay-hud"; printf 'turn_word=1\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"
echo boot-W > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "word config: turn_word=1 is written" grep -q "persist.gen5w.hud.word.on=1" "$T/setprop.log"
car x; post; mkdir -p "$T/data/local/tmp/jmk-autoplay-hud"; printf 'turn_word=abc\n' > "$T/data/local/tmp/jmk-autoplay-hud/config"
echo boot-X > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "word config: a wrong value is the default (off)" grep -q "persist.gen5w.hud.word.on=0" "$T/props"
car y; post; echo boot-Y > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "word config: no config line is off, written once" grep -q "persist.gen5w.hud.word.on=0" "$T/props"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall: the word switch cleared too" bash -c "grep -q 'persist.gen5w.hud.word.on=\$' '$T/props'"
# 0.6.5: the server flags for Leafia's primary step (hud_aastep, hud_aastep36 from the menu's flags file; a test car's own file first) -> two properties
car fa; post; mkdir -p "$T/data/nemesis/jmk-updates"; echo boot-FA > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: no flags file: both properties stay empty (the fix and the straight case on)" bash -c "! grep -q 'persist.gen5w.hud.aastep' '$T/setprop.log'"
printf '# jmk flags seq=7\nhud_aastep=0\nhud_aastep36=0\nother=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-FB > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: hud_aastep=0 -> aastep.off=1, hud_aastep36=0 -> aastep.n36=1" bash -c "grep -q 'persist.gen5w.hud.aastep.off=1' '$T/props' && grep -q 'persist.gen5w.hud.aastep.n36=1' '$T/props'"
check "step flags: the change is in the log's settings line" grep -q "settings:.*persist.gen5w.hud.aastep.off=1" "$T/data/nemesis/jmk-autoplay-hud.log"
printf 'hud_aastep=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-FC > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: hud_aastep=1 and no hud_aastep36: both cleared (on)" bash -c "grep -q 'persist.gen5w.hud.aastep.off=\$' '$T/props' && grep -q 'persist.gen5w.hud.aastep.n36=\$' '$T/props'"
printf 'hud_aastep=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-FD > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: the test car's own file comes first" grep -q "persist.gen5w.hud.aastep.off=1" "$T/props"
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"; printf 'hud_aastep=x\nhud_aastep36=yes\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-FE > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "step flags: a value that is not 0 or 1 is no flag (on)" bash -c "grep -q 'persist.gen5w.hud.aastep.off=\$' '$T/props' && ! grep -q 'persist.gen5w.hud.aastep.n36=1' '$T/props'"
# next batch (owner 12-12 "그냥 비우자" / "줄여 봐"): the blank's switch and its wait from boolean flags (the flags file carries name=1|0 only): hud_aablank=0 -> aablank.off=1;
# the first of hud_aablank_wait0 / 500 / 2000 / 3000 that is on -> aablank.ms (none: empty = Out's 1000 ms)
printf 'hud_aablank=0\nhud_aablank_wait500=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-G1 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "rule C's passed series ON by default (no hud_rulec flag -> rulec.off cleared, <=31B)" bash -c "! grep -q 'persist.gen5w.hud.rulec.off=1\$' '$T/props'"
check "  setprop shim rejects >31B property name (negative control)" bash -c ". '$WORK/shims'; JMK_HUD_TEST_ROOT='$T' setprop persist.gen5w.hud.rulec.pass.off 1 2>/dev/null && exit 1 || exit 0"
printf 'hud_rulec=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"; echo boot-G1r > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "  hud_rulec=0 (kill switch) -> rulec.off=1" grep -q 'persist.gen5w.hud.rulec.off=1$' "$T/props"
printf 'hud_rulec=1\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"; echo boot-G1s > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "  hud_rulec=1 -> rulec.off cleared (on again) and /data/property file removed" bash -c "grep -q 'persist.gen5w.hud.rulec.off=\$' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rulec.off' ]"
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
check "blank flags: hud_aablank=0 -> aablank.off=1, hud_aablank_wait500=1 -> aablank.ms=500" bash -c "grep -q 'persist.gen5w.hud.aablank.off=1' '$T/props' && grep -q 'persist.gen5w.hud.aablank.ms=500' '$T/props'"
printf 'hud_aablank_wait2000=1\nhud_aablank_wait0=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-G2 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "blank flags: wait0 and wait2000 both on: 0 wins (the order 0, 500, 2000, 3000); no hud_aablank: off cleared (on)" bash -c "grep -q 'persist.gen5w.hud.aablank.ms=0\$' '$T/props' && grep -q 'persist.gen5w.hud.aablank.off=\$' '$T/props'"
printf 'hud_aablank_wait0=1\n' > "$T/data/nemesis/jmk-updates/flags"; printf 'hud_aablank_wait2000=1\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-G4 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "blank flags: the test car's own file decides first (its 2000 over the menu's 0)" grep -q 'persist.gen5w.hud.aablank.ms=2000' "$T/props"
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
printf 'hud_aablank_wait500=0\nhud_aablank_wait3000=x\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-G3 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "blank flags: a wait flag 0 or not 1: the property empty (Out's 1000 ms)" bash -c "grep -q 'persist.gen5w.hud.aablank.ms=\$' '$T/props'"
printf 'hud_aastep=0\nhud_aablank=0\nhud_aablank_wait3000=1\n' > "$T/data/nemesis/jmk-updates/flags"; echo boot-FF > "$T/proc/sys/kernel/random/boot_id"; svc
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "preuninstall: the step switches cleared too (the blank's two as well) and /data/property files removed" bash -c "grep -q 'persist.gen5w.hud.aastep.off=\$' '$T/props' && grep -q 'persist.gen5w.hud.aablank.off=\$' '$T/props' && grep -q 'persist.gen5w.hud.aablank.ms=\$' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.aastep.off' ] && [ ! -e '$T/data/property/persist.gen5w.hud.rulec.off' ]"
# 0.6.10 (h43): 10 core server flags -> H41_FLAG_PROPS (8 default-ON kill-switches + 2 opt-in hud_f2nul, hud_rfcomm)
car h41f; post; mkdir -p "$T/data/nemesis/jmk-updates" "$T/data/nemesis/jmk-autoplay-hud"
H41_OFF_PAIRS="hud_dipo_fb:persist.gen5w.hud.dipo.fb.off hud_dipo_c4:persist.gen5w.hud.dipo.c4.off hud_dipo_ur:persist.gen5w.hud.dipo.ur.off hud_dipo_au:persist.gen5w.hud.dipo.au.off hud_owner:persist.gen5w.hud.owner.off hud_restore:persist.gen5w.hud.restore.off hud_aastop:persist.gen5w.hud.aastop.off hud_wver:persist.gen5w.hud.wver.off"
echo boot-H41-0 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "h41 flags: absent -> all 10 properties stay empty (8 default-ON kill-switches and opt-in hud_f2nul/hud_rfcomm OFF)" bash -c "for p in persist.gen5w.hud.dipo.fb.off persist.gen5w.hud.dipo.c4.off persist.gen5w.hud.dipo.ur.off persist.gen5w.hud.dipo.au.off persist.gen5w.hud.f2nul.on persist.gen5w.hud.owner.off persist.gen5w.hud.restore.off persist.gen5w.hud.aastop.off persist.gen5w.hud.rfcomm.on persist.gen5w.hud.wver.off; do grep -q \"^\$p=1\$\" '$T/props' && exit 1; done; exit 0"
# set all 8 kill-switches=0 and opt-ins=0 in FLAGS
printf 'hud_dipo_fb=0\nhud_dipo_c4=0\nhud_dipo_ur=0\nhud_dipo_au=0\nhud_f2nul=0\nhud_owner=0\nhud_restore=0\nhud_aastop=0\nhud_rfcomm=0\nhud_wver=0\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-1 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
for pair in $H41_OFF_PAIRS; do
    fn=${pair%%:*}; pn=${pair#*:}
    check "h41 flags: $fn=0 -> $pn=1" bash -c "grep -qx '$pn=1' '$T/props' && [ -f '$T/data/property/$pn' ]"
done
check "h41 flags: hud_f2nul=0/hud_rfcomm=0 -> opt-in props stay empty" bash -c "! grep -qx 'persist.gen5w.hud.f2nul.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2nul.on' ] && ! grep -qx 'persist.gen5w.hud.rfcomm.on=1' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rfcomm.on' ]"
# set all 8 kill-switches=1 (clears *.off and removes /data/property) and opt-ins=1 (ON)
printf 'hud_dipo_fb=1\nhud_dipo_c4=1\nhud_dipo_ur=1\nhud_dipo_au=1\nhud_f2nul=1\nhud_owner=1\nhud_restore=1\nhud_aastop=1\nhud_rfcomm=1\nhud_wver=1\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-2 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
for pair in $H41_OFF_PAIRS; do
    fn=${pair%%:*}; pn=${pair#*:}
    check "h41 flags: $fn=1 -> $pn cleared and /data/property removed" bash -c "grep -qx '$pn=' '$T/props' && [ ! -e '$T/data/property/$pn' ]"
done
check "h41 flags: hud_f2nul=1/hud_rfcomm=1 -> opt-in props=1" bash -c "grep -qx 'persist.gen5w.hud.f2nul.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.f2nul.on' ] && grep -qx 'persist.gen5w.hud.rfcomm.on=1' '$T/props' && [ -f '$T/data/property/persist.gen5w.hud.rfcomm.on' ]"
# absent from both files clears opt-ins back to default OFF and removes /data/property
: > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-3 > "$T/proc/sys/kernel/random/boot_id"; : > "$T/setprop.log"; svc
check "h41 flags: opt-ins absent -> cleared and /data/property removed" bash -c "grep -qx 'persist.gen5w.hud.f2nul.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2nul.on' ] && grep -qx 'persist.gen5w.hud.rfcomm.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.rfcomm.on' ]"
# set all 7 kill-switches=0 then absent -> cleared and /data/property removed
printf 'hud_dipo_fb=0\nhud_dipo_c4=0\nhud_dipo_ur=0\nhud_dipo_au=0\nhud_owner=0\nhud_restore=0\nhud_aastop=0\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-4 > "$T/proc/sys/kernel/random/boot_id"; svc
rm -f "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-5 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: absent after =0 clears all 7 kill-switches and removes /data/property files" bash -c "for p in persist.gen5w.hud.dipo.fb.off persist.gen5w.hud.dipo.c4.off persist.gen5w.hud.dipo.ur.off persist.gen5w.hud.dipo.au.off persist.gen5w.hud.owner.off persist.gen5w.hud.restore.off persist.gen5w.hud.aastop.off; do grep -qx \"\$p=\" '$T/props' && [ ! -e '$T/data/property/'\"\$p\" ] || exit 1; done"
# flags-override beats FLAGS in both directions (enabling off-switch / opt-in, and clearing them)
printf 'hud_dipo_fb=1\nhud_dipo_c4=0\nhud_dipo_ur=0\nhud_dipo_au=0\nhud_f2nul=0\nhud_owner=1\nhud_restore=0\nhud_aastop=0\n' > "$T/data/nemesis/jmk-updates/flags"
printf 'hud_dipo_fb=0\nhud_dipo_c4=1\nhud_dipo_ur=1\nhud_dipo_au=1\nhud_f2nul=1\nhud_owner=0\nhud_restore=1\nhud_aastop=1\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-H41-6 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: flags-override beats FLAGS (sets fb/owner off and f2nul on; keeps c4/ur/au/restore/aastop cleared)" bash -c "grep -qx 'persist.gen5w.hud.dipo.fb.off=1' '$T/props' && grep -qx 'persist.gen5w.hud.owner.off=1' '$T/props' && grep -qx 'persist.gen5w.hud.f2nul.on=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.dipo.c4.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.dipo.ur.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.dipo.au.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.restore.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.aastop.off=1' '$T/props'"
# flags-override clears hud_f2nul even when FLAGS has hud_f2nul=1
printf 'hud_f2nul=1\n' > "$T/data/nemesis/jmk-updates/flags"
printf 'hud_f2nul=0\n' > "$T/data/nemesis/jmk-autoplay-hud/flags-override"
echo boot-H41-7 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: flags-override hud_f2nul=0 beats FLAGS hud_f2nul=1 and removes /data/property" bash -c "grep -qx 'persist.gen5w.hud.f2nul.on=' '$T/props' && [ ! -e '$T/data/property/persist.gen5w.hud.f2nul.on' ]"
rm -f "$T/data/nemesis/jmk-autoplay-hud/flags-override"
# invalid values treated as absent (default)
printf 'hud_dipo_fb=x\nhud_f2nul=yes\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-8 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: non-0/1 values treated as absent (default)" bash -c "! grep -qx 'persist.gen5w.hud.dipo.fb.off=1' '$T/props' && ! grep -qx 'persist.gen5w.hud.f2nul.on=1' '$T/props'"
# apply_config signature ($sig) detects live changes in FLAGS without force (5s loop)
rm -f "$T/data/nemesis/jmk-updates/flags" "$T/data/nemesis/jmk-autoplay-hud/flags-override"
check "h41 flags: apply_config without force detects FLAGS edits via sig (set and clear)" bash -c "
    JMK_HUD_TEST_ROOT='$T' JMK_LR_SHIMS='$WORK/shims' JMK_HUD_PKG='$P' sh -c '
        . \"\$JMK_HUD_PKG/scripts/lp-common.sh\"
        . \"\$JMK_HUD_PKG/scripts/lp-settings.sh\"
        apply_config p1
        printf \"hud_dipo_ur=0\nhud_f2nul=1\n\" > \"\$FLAGS\"
        apply_config p1
        [ \"\$(getprop persist.gen5w.hud.dipo.ur.off)\" = 1 ] || exit 1
        [ \"\$(getprop persist.gen5w.hud.f2nul.on)\" = 1 ] || exit 2
        : > \"\$FLAGS\"
        apply_config p1
        [ -z \"\$(getprop persist.gen5w.hud.dipo.ur.off)\" ] && [ ! -e \"\$R/data/property/persist.gen5w.hud.dipo.ur.off\" ] || exit 3
        [ -z \"\$(getprop persist.gen5w.hud.f2nul.on)\" ] && [ ! -e \"\$R/data/property/persist.gen5w.hud.f2nul.on\" ] || exit 4
    '
"
# unbridged local H41_PROPS stay untouched by apply_config; all H41_PROPS cleared on real uninstall
( . "$WORK/shims"; JMK_HUD_TEST_ROOT="$T" setprop persist.gen5w.hud.distkm.off 1 )
printf 'hud_dipo_fb=0\nhud_f2nul=1\nhud_aastop=0\n' > "$T/data/nemesis/jmk-updates/flags"
echo boot-H41-9 > "$T/proc/sys/kernel/random/boot_id"; svc
check "h41 flags: unbridged local switch (distkm.off) stays untouched by apply_config" grep -qx 'persist.gen5w.hud.distkm.off=1' "$T/props"
(cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
check "h41 flags: preuninstall clears all h41 switches and removes /data/property files" bash -c "for p in persist.gen5w.hud.distkm.off persist.gen5w.hud.dipo.fb.off persist.gen5w.hud.f2nul.on persist.gen5w.hud.aastop.off; do grep -qx \"\$p=\" '$T/props' && [ ! -e '$T/data/property/'\"\$p\" ] || exit 1; done"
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
echo "nemesis uninstall jmk-autoplay-hud" > "$T/parent.cmdline"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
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
mkdir -p "$T/data/local/tmp/jmk-map-menu/outbox"; rm -f "$T/data/nemesis/jmk-autoplay-hud.reported"; (cd "$P" && env_run sh -c '. ./scripts/lp-common.sh; report test-word "d"') > /dev/null 2>&1
check "a report goes to our own outbox AND, while it is there, the menu's old one" bash -c "[ -f '$S/outbox/jmk-autoplay-hud-install-test-word.json' ] && [ -f '$T/data/local/tmp/jmk-map-menu/outbox/jmk-autoplay-hud-install-test-word.json' ]"
echo keep > "$H/config"; echo "nemesis uninstall jmk-autoplay-hud" > "$T/parent.cmdline"; (cd "$P" && env_run sh ./scripts/preuninstall.sh) > "$WORK/out" 2>&1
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
check "repair B: P is asked with jmkmap.Ops park --strict (map-menu 12-10: every model's gear, the same answer as AutoPlay's ParkMeans)" grep -q "jmkmap.Ops park --strict > " "$here/../package/scripts/lp-status.sh"
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
