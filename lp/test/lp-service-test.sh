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
setprop() { echo "$1=$2" >> "$JMK_HUD_TEST_ROOT/setprop.log"; grep -v "^$1=" "$JMK_HUD_TEST_ROOT/props" > "$JMK_HUD_TEST_ROOT/props.n" 2>/dev/null; echo "$1=$2" >> "$JMK_HUD_TEST_ROOT/props.n"; mv "$JMK_HUD_TEST_ROOT/props.n" "$JMK_HUD_TEST_ROOT/props"; }
sleep() { :; }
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
    *) exit 1 ;;
esac
S
    cat > "$T/system/xbin/nemesis" <<'N'
#!/bin/sh
[ "$1 $2" = "livepatch status" ] && { printf '%s\n' "$LPS"; exit 0; }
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
check "  no boot-failed report was written" bash -c "! ls '$T'/data/local/tmp/jmk-map-menu/outbox/ 2>/dev/null | grep -q boot-failed"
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
export STALE_LINE=stale=none STALE_RC=0; svc
check "stale=none: active again" test "$(st state)" = active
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
export LPS="$BASE_LPS"$'\n/system/lib/libiap2session.so unmounted'; svc
check "lane lib unmounted (mount failure): still active, no iap2s tag, nothing else changed" test "$(st state)" = active -a "$(st patched)" = "gpm,dipo,lib"
export LPS="$BASE_LPS"; svc
check "lane lib absent (any other md5: the step passed through): still active, the same tags" test "$(st state)" = active -a "$(st patched)" = "gpm,dipo,lib"
# next boot, nothing mounted: failed
mkdir -p "$T/data/local/tmp/jmk-map-menu/outbox"
export LPS=$'wrapper=1 safe=0\n/system/app/HKMC_GPM.odex mounted'; svc
check "next boot, DiPO not mounted: failed" test "$(st state)" = failed
check "  reason names it" bash -c "grep -q 'HKMC_DiPO' <<< \"$(st reason)\""
# 0.3.20 (fable's review item d): the boot-failed report carries the first line of `livepatch status` and each target's state; no guess about the firmware
BF=$T/data/local/tmp/jmk-map-menu/outbox/jmk-autoplay-hud-install-boot-failed.json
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
check "safe mode: failed with its reason" test "$(st state)" = failed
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
# 0.3.20: nothing is reported as failed in the boot the install ran in (safe mode and the other failed states were reported before the first reboot); the next boot reports
car g1; post; mkdir -p "$T/data/local/tmp/jmk-map-menu/outbox"; export LPS=$'wrapper=1 safe=1'; svc
check "safe mode in the install's own boot: state failed" test "$(st state)" = failed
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
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
