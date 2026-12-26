#!/usr/bin/env bash
# next batch (12-23; PROCESS-FLOWS 6z.4): a firmware update took the HUD's targets down: one repair for that firmware (lp-status.sh fw_*, svc/hud.sh), on a fake car whose NEMESIS keeps the real
# table format and compares at a boot as livepatch.c row_ok does. With JMK_AP_TREE=<a tree with Wireless AutoPlay's sops/FwRepair.java> (default: this one, when it has the wait) also the two
# packages together: AutoPlay's real FwRepair class on the same car (test/FwJoint.java).
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-fw.XXXXXX"); trap 'rm -rf "$WORK"' EXIT
SH=${JMK_SH:-$(command -v mksh || echo sh)}
PASS=0; FAILN=0
# 12-25 (PROCESS-FLOWS 6z.9): JMK_NEM18=1 = the same car on a NEMESIS that keeps no copy of the stock file (1.18.0): no row for a target every step let through, only its note, and a copy's row of an older one is not mounted
N18=${JMK_NEM18:-}; [ -z "$N18" ] || echo "NEMESIS as 1.18.0: no copies of the stock file"
eq() { if [ "$2" = "$3" ]; then echo "ok    $1"; PASS=$((PASS + 1)); else echo "FAIL  $1"; echo "      want: $2"; echo "      got:  $3"; FAILN=$((FAILN + 1)); fi; }
hash() { command md5 -q "$1" 2>/dev/null || { set -- $(md5sum "$1"); echo "$1"; }; }
APPS="HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection"
cat > "$WORK/shims" <<'S'
md5() { command md5 -r "$1" 2>/dev/null || command md5sum "$1"; }
getprop() { case "$1" in sys.boot_completed) echo 1 ;; ro.build.product) echo "NEEV.KOR.0000.$(cat "$JMK_HUD_TEST_ROOT/fw")" ;; ro.build.fingerprint) cat "$JMK_HUD_TEST_ROOT/fw" ;; esac; }
setprop() { :; }
sleep() { :; }
ps() { echo "USER PID PPID VSIZE RSS WCHAN PC NAME"; command ps -A -o user=,pid=,ppid=,comm= 2>/dev/null; }
am() { :; }; pm() { :; }
S
printf '#!/bin/sh\nexit 0\n' > "$WORK/lpatch"; mkdir -p "$WORK/fast"; cp "$WORK/lpatch" "$WORK/fast/sleep"; chmod +x "$WORK/lpatch" "$WORK/fast/sleep"
car() {   # car: a fresh car on firmware V039 with the add-on up and one good boot behind it; $T $P $ST
    T=$(mktemp -d "$WORK/car.XXXXXX"); P=$T/data/nemesis/apps/jmk-autoplay-hud; ST=$T/data/nemesis/jmk-autoplay-hud
    mkdir -p "$P" "$ST" "$T/system/xbin" "$T/system/lib" "$T/system/app" "$T/proc/sys/kernel/random" "$T/data/nemesis/livepatch" "$T/data/local/tmp/jmk-autoplay-hud" "$T/data/nemesis/jmk-updates" "$T/dev"
    cp -R "$here/../package/scripts" "$here/../package/svc" "$here/../package/tools" "$P/"; printf 'id=jmk-autoplay-hud\npackage-version=9.9.9\n' > "$P/NEMESIS.data"
    cat > "$P/tools/hud-step" <<'S'
#!/bin/sh
case "$1" in
    profile) [ -f "$JMK_HUD_TEST_ROOT/noprofile" ] && { echo profile=none; exit 10; }; echo "profile=p1 parts=a apps=HKMC_GPM,HKMC_DiPO,Iap2ServerApp,HKMC_Navi_ExSL,PhoneProjection libs= knobs=log via=stock" | { IFS= read -r l; [ -f "$JMK_HUD_TEST_ROOT/lib" ] && l="${l%%libs=*}libs=libautoreceiver_infobank.so${l#*libs=}"; echo "$l"; }; exit 0 ;;
    stale) echo stale=none; exit 0 ;; ports) echo ports=ok; exit 0 ;; canary) echo canary >> "$JMK_HUD_TEST_ROOT/canary.log"; exit 0 ;; *) exit 1 ;;
esac
S
    cat > "$T/system/xbin/nemesis" <<'N'
#!/bin/bash
R=$JMK_HUD_TEST_ROOT; LP=$R/data/nemesis/livepatch
h() { command md5 -q "$1" 2>/dev/null || { set -- $(md5sum "$1"); echo "$1"; }; }
build() { for a in HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection; do s=$(h "$R/system/app/$a.odex"); o=$(echo "ours $s" | (command md5 -q 2>/dev/null || md5sum | cut -d' ' -f1)); grep -qx "$a" "$R/pass" 2>/dev/null && o=$s
    [ ! -f "$R/n18" ] || [ "$o" != "$s" ] || { mkdir -p "$LP/cache/pass"; : > "$LP/cache/pass/$s.0123456789abcdef0123456789abcdef01234567"; continue; }
    echo "/system/app/$a.odex /data/nemesis/livepatch/out/system/app/$a.odex $s $o${KEY:+ $KEY}"; done > "$LP/table"
    [ ! -f "$R/lib" ] || echo "/system/lib/libautoreceiver_infobank.so /data/nemesis/livepatch/out/system/lib/x $(h "$R/system/lib/libautoreceiver_infobank.so") $(echo ours | (command md5 -q 2>/dev/null || md5sum | cut -d' ' -f1))" >> "$LP/table"; }
case "$1 $2" in
    "x build") build; exit 0 ;;
    "livepatch status") echo "wrapper=$(cat "$R/wrapper" 2>/dev/null || echo 1) safe=0"; while read -r t o s m k || [ -n "$t" ]; do grep -qx "$t" "$R/up" 2>/dev/null && echo "$t mounted" || echo "$t unmounted"; done < "$LP/table"; exit 0 ;;
    "livepatch repair") echo "run job=$NEMESIS_JOB" >> "$R/nem.log"
        [ -z "$NEM_CUT" ] || { kill -9 "$(cat "$R/data/nemesis/jmk-autoplay-hud/svc.pid")"; exit 9; }
        [ -z "$NEM_LEFT" ] || { echo "$NEM_LEFT" > "$R/data/local/tmp/jmk-autoplay/status"; for i in 1 2 3 4 5 6 7 8 9 10 11 12; do [ ! -f "$R/data/nemesis/jmk-autoplay-hud/repair-stop" ] || exit 1; /bin/sleep 0.5; done; }   # as a step of ours reads the mark. The driver switches off, or drives away, while it works
        [ -z "$NEM_RC" ] || exit "$NEM_RC"
        build; exit 0 ;;
esac
exit 0
N
    chmod +x "$T/system/xbin/nemesis" "$P/tools/hud-step"; echo lib > "$T/system/lib/libCarPlayUtils.so"; touch "$ST/installed"; mkdir -p "$T/data/local/tmp/jmk-autoplay"; echo power=up > "$T/data/local/tmp/jmk-autoplay/status"
    [ -z "$N18" ] || : > "$T/n18"
    flash V039; JMK_HUD_TEST_ROOT=$T "$T/system/xbin/nemesis" x build; B=0; export JMK_PARK_WORD=p JMK_PARK_RC=0; unset NEM_CUT NEM_RC NEM_LEFT KEY; boot; svc
}
flash() { echo "$1" > "$T/fw"; for a in $APPS; do echo "stock $a $1" > "$T/system/app/$a.odex"; done; }
boot() {   # as livepatch.c row_ok: the row's output is mounted only when the file is still the stock it was built from and the output is whole
    B=$((B + 1)); echo "boot-$B-abcdefgh" > "$T/proc/sys/kernel/random/boot_id"; : > "$T/up"
    while read -r t o s m k || [ -n "$t" ]; do [ -f "$T/n18" ] && [ "$s" = "$m" ] && continue; [ "$(hash "$T$t")" = "$s" ] && ! grep -qx "$t" "$T/broken" 2>/dev/null && echo "$t" >> "$T/up"; done < "$T/data/nemesis/livepatch/table"
}
run() { env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" JMK_LPATCH="$WORK/lpatch" JMK_HUD_PKG="$P" JMK_HUD_EVT_CMD="sleep 1" "$@" > "$T/out" 2>&1; }
svc() { run JMK_HUD_ONCE=1 "$SH" "$P/svc/hud.sh"; }
loop() { run JMK_HUD_ONCE= JMK_HUD_LOOPS="$1" PATH="$WORK/fast:$PATH" "$SH" "$P/svc/hud.sh"; }
st() { local l; while IFS= read -r l; do case "$l" in "$1="*) echo "${l#*=}"; return ;; esac; done < "$ST/status"; }
runs() { [ -f "$T/nem.log" ] && grep -c run "$T/nem.log" || echo 0; }
cnt() { [ -f "$ST/fw-repair" ] && { read -r _; read -r x; echo "$x"; } < "$ST/fw-repair"; }
waitw() { grep '^state=' "$ST/fw-wait" 2>/dev/null; }
why() { grep -o 'not taken as a firmware update: .*' "$T/data/nemesis/jmk-autoplay-hud.log" | tail -1 | cut -d: -f2-; }
rep() { ls "$ST/outbox" 2>/dev/null | grep -c -- "$1"; }
[ -z "$JMK_FW_LIB" ] || return 0   # the joint test takes the car from here

echo "---- a firmware update"
car; eq "a good boot: its firmware word is written, nothing runs" "active V039 0" "$(st state) $(cat "$ST/good-fw") $(runs)"
flash V040; boot; svc
eq "V040, every target down with a new stock file: one repair in job mode, then the install's own state" "reboot run job=jmk-autoplay-hud-repair 1 done ok" "$(st state) $(cat "$T/nem.log") $(cnt)"
eq "  AutoPlay is told: done; one report" "state=done 1" "$(waitw) $(rep fw-repair)"
svc; eq "  the service once more in the same boot: nothing new" "reboot 1" "$(st state) $(runs)"
boot; svc; eq "  the next boot: active, the new word written" "active V040 1" "$(st state) $(cat "$ST/good-fw") $(runs)"
for i in 1 2 3 4 5; do boot; svc; done; eq "  five more boots: nothing" "active 1" "$(st state) $(runs)"
flash V041; boot; svc; eq "  the next firmware: one more" "reboot 2" "$(st state) $(runs)"

echo "---- broken is not a firmware update"
car; echo /system/app/HKMC_GPM.odex > "$T/broken"; boot; svc
eq "a broken target, the same firmware: failed as before, no repair" "failed 0  the firmware is the one of the last good boot" "$(st state) $(runs) $(why)"
flash V040; echo "stock HKMC_GPM V039" > "$T/system/app/HKMC_GPM.odex"; boot; svc
eq "new firmware, four new stock files and one broken target on its old file: nothing is put back" "failed 0" "$(st state) $(runs)"
eq "  the log names it" " HKMC_GPM.odex is down but its stock file is the one it was built from (broken, not a firmware update)" "$(why)"
car; flash V040; echo "stock HKMC_GPM V039" > "$T/system/app/HKMC_GPM.odex"; boot; svc
eq "one file the firmware did not change stays mounted: the other four are taken" "reboot 1 HKMC_DiPO,Iap2ServerApp,HKMC_Navi_ExSL,PhoneProjection" "$(st state) $(runs) $(grep -o 'apps=[A-Za-z0-9_,]*' "$ST/outbox/jmk-autoplay-hud-fw-repair.json" | cut -d= -f2)"
car; flash V040; rm "$T/system/app/PhoneProjection.odex"; boot; svc; eq "a target's file is not there: nothing" "failed 0  PhoneProjection.odex is not there or cannot be read" "$(st state) $(runs) $(why)"

echo "---- down on purpose is no sign"
car; printf '%s\n' $APPS > "$T/pass"; JMK_HUD_TEST_ROOT=$T "$T/system/xbin/nemesis" x build; flash V040; boot; svc
eq "every target was passed through (stock on purpose): nothing" "failed 0 $([ -n "$N18" ] || echo " nothing of ours was in the targets that are down")" "$(st state) $(runs) $(why)"   # (1.18.0: no row, so nothing reads as down)
car; for a in $APPS; do echo "$a $(hash "$T/system/app/$a.odex") key 1 hit"; done > "$ST/ports-pass"; flash V040; boot; svc
eq "every target had a canary hit on its old stock file: nothing" "failed 0" "$(st state) $(runs)"
car; for a in $APPS; do echo "$a 0 pk 1 boot x y s1 - odex eng=nport+1"; done > "$T/data/nemesis/jmk-autoplay-hud.ports"; printf '# jmk flags seq=7\n%s\n' hud_nport=0 > "$T/data/nemesis/jmk-updates/flags"; flash V040; boot; svc
eq "every target was nport's and hud_nport is 0: nothing by this path" "0" "$(grep -c 'fw:' "$T/data/nemesis/jmk-autoplay-hud.log")"
car; echo HKMC_GPM > "$T/pass"; JMK_HUD_TEST_ROOT=$T "$T/system/xbin/nemesis" x build; flash V040; boot; svc
eq "one passed, four ours: taken, the passed one not named" "reboot 1 0" "$(st state) $(runs) $(grep -c 'apps=[A-Za-z0-9_,]*HKMC_GPM' "$ST/outbox/jmk-autoplay-hud-fw-repair.json")"

echo "---- NEMESIS's table"
TB() { car; flash V040; boot; }; tb() { echo "$T/data/nemesis/livepatch/table"; }
TB; K=0123456789abcdef0123456789abcdef01234567; while IFS= read -r l; do echo "$l $K"; done < "$(tb)" > "$T/t"; cp "$T/t" "$(tb)"; svc; eq "1.17.4's fifth word (the key): read" "reboot 1" "$(st state) $(runs)"
TB; while IFS= read -r l; do case "$l" in */HKMC_DiPO.odex\ *) set -- $l; echo "$1 $2 - $4" ;; *) echo "$l" ;; esac; done < "$(tb)" > "$T/t"; cp "$T/t" "$(tb)"; svc
eq "a down target with '-' for its stock md5 (audit M1): not taken for changed, nothing" "failed 0  HKMC_DiPO.odex has no stock md5 in the table: whether the firmware changed it cannot be told" "$(st state) $(runs) $(why)"
TB; printf '%s' "$(cat "$(tb)")" > "$T/t"; cp "$T/t" "$(tb)"; svc; eq "cut (no line end at the end): nothing, one report word" "failed 0 cut" "$(st state) $(runs) $(grep -o '"detail":"[a-z]*"' "$ST/outbox/jmk-autoplay-hud-install-fw-table.json" | cut -d'"' -f4)"
TB; echo "/x /data/nemesis/livepatch/out/x short short" >> "$(tb)"; svc; eq "one line of another format: the whole table is not used" "failed 0  NEMESIS's table is not usable (format)" "$(st state) $(runs) $(why)"
TB; echo "v2 $K" > "$T/t"; cat "$(tb)" >> "$T/t"; cp "$T/t" "$(tb)"; svc; eq "a head line of a new format: nothing" "failed 0" "$(st state) $(runs)"
TB; while IFS= read -r l; do echo "$l $K more"; done < "$(tb)" > "$T/t"; cp "$T/t" "$(tb)"; svc; eq "a sixth word: nothing" "failed 0" "$(st state) $(runs)"
TB; S0=$(hash "$(tb)"); svc; TB; svc; eq "the table is never written by us (only the repair changes it)" "0" "$(grep -c 'livepatch/table" *>\|> *"\$LP_TABLE' "$P/scripts/lp-status.sh")"

echo "---- limits"
car; flash V040; for i in 1 2 3 4 5 6; do boot; NEM_CUT=1 svc 2>/dev/null; export NEM_CUT=1; svc 2>/dev/null; unset NEM_CUT; done
eq "the unit goes off in every run: two starts, never a third" "2 2 started" "$(runs) $(cnt)"
boot; svc; eq "  then closed: failed, one report" "failed 1" "$(st state) $(rep fw-repair-closed)"
car; flash V040; boot; export NEM_CUT=1; svc 2>/dev/null; unset NEM_CUT; boot; svc; eq "cut once: the second start works" "reboot 2 2 done ok" "$(st state) $(runs) $(cnt)"
car; flash V040; boot; export NEM_RC=1; svc; unset NEM_RC; eq "a repair that fails: failed, closed" "failed 1 done failed" "$(st state) $(cnt)"; for i in 1 2 3 4; do boot; svc; done; eq "  four boots: not again" 1 "$(runs)"
car; flash V040; boot; svc; : > "$T/up"; B=9; echo boot-9-zzzzzzzz > "$T/proc/sys/kernel/random/boot_id"; svc; eq "repaired, but the next boot does not mount it: not again" "failed 1" "$(st state) $(runs)"
car; flash V040; boot; mkdir "$ST/fw-repair.tmp"; svc; eq "the count cannot be written: no repair" "failed 0" "$(st state) $(runs)"
car; flash V040; boot; printf '# jmk flags seq=7\n%s\n' hud_fw_repair=0 > "$T/data/nemesis/jmk-updates/flags"; svc; eq "the switch off: nothing" "failed 0  hud_fw_repair is off" "$(st state) $(runs) $(why)"
sw() { local r=; JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims JMK_HUD_PKG=$P PKG=$P "$SH" -c '. "$JMK_HUD_PKG/scripts/lp-common.sh"; . "$JMK_HUD_PKG/scripts/lp-settings.sh"; . "$JMK_HUD_PKG/scripts/lp-status.sh"; fw_on && echo on || echo off'; }
fl() { printf "$1" > "$T/data/nemesis/jmk-updates/flags"; sw; }; Hd='# jmk flags seq=7\n'
eq "the switch: a good file without the word, =1, a comment, no more: on" "on on on on" "$(fl "${Hd}ap_btback=0\n") $(fl "${Hd}hud_fw_repair=1\n") $(fl "$Hd# x\nhud_nport=1\n") $(rm "$T/data/nemesis/jmk-updates/flags"; sw)"
eq "  damaged = off (audit M1): no line end at the end, a first line that is no number" "off off" "$(fl "${Hd}hud_fw_repair=1") $(fl '# jmk flags seq=7abc\nhud_fw_repair=1\n')"
eq "  damaged = off: cut in the name, cut before the value, a wrong value, no first line, empty, a broken line, not a file" "off off off off off off off" "$(fl "${Hd}hud_fw_rep") $(fl "${Hd}hud_fw_repair=") $(fl "${Hd}hud_fw_repair=x\n") $(fl 'hud_nport=1\n') $(fl '') $(fl "${Hd}CORRUPT\n") $(rm "$T/data/nemesis/jmk-updates/flags"; mkdir "$T/data/nemesis/jmk-updates/flags"; sw)"
rmdir "$T/data/nemesis/jmk-updates/flags"; echo hud_fw_repair=1 > "$ST/flags-override"; eq "  the test car's own word first" "on off" "$(fl "${Hd}hud_fw_repair=0\n") $(echo hud_fw_repair=0 > "$ST/flags-override"; rm "$T/data/nemesis/jmk-updates/flags"; sw)"
car; flash V040; boot; echo 0 > "$T/wrapper"; svc; eq "NEMESIS's wrapper off: nothing" "failed 0" "$(st state) $(runs)"
car; flash V040; boot; touch "$T/noprofile"; svc; eq "no profile fits the new firmware: its one repair runs too (audit D M6; until 0.8.4 locked, nothing ran)" "reboot 1" "$(st state) $(runs)"
car; rm "$ST/good-fw"; flash V040; boot; svc; eq "no good boot on record (an older version until now): nothing" "failed 0" "$(st state) $(runs)"
car; flash V040; boot; echo "set=x app=HKMC_DiPO why=y" > "$ST/bridge-off"; svc; eq "the bridge's mark of the old stock goes, as at an install" "reboot no" "$(st state) $([ -e "$ST/bridge-off" ] && echo yes || echo no)"

echo "---- waiting"
car; flash V040; boot; export JMK_PARK_WORD=no JMK_PARK_RC=1; svc
eq "not P at the boot: 수리 기다림 (repair_wait=1), no start counted, AutoPlay told wait" "failed 1 0  state=wait" "$(st state) $(st repair_wait) $(runs) $(cnt) $(waitw)"
: > "$T/data/nemesis/jmk-autoplay-hud.log"; loop 400; eq "  a whole drive (33 minutes of passes) not in P: no run, one line in the log" "0 1" "$(runs) $(grep -c 'the repair waits for P' "$T/data/nemesis/jmk-autoplay-hud.log")"
: > "$T/data/nemesis/jmk-autoplay-hud.log"; export JMK_PARK_WORD=p JMK_PARK_RC=0; loop 13; eq "P: it runs at the boot's judgement of that service start" "reboot 1" "$(st state) $(runs)"
car; flash V040; boot; mkdir -p "$T/data/nemesis/queue"; echo state=running > "$T/data/nemesis/queue/1.job"; svc; eq "NEMESIS busy: waits" "failed 1 0" "$(st state) $(st repair_wait) $(runs)"
cat > "$T/later" <<S
[ -f "$T/data/nemesis/queue/1.job" ] && [ "\$(grep -c x "$T/n" 2>/dev/null)" -ge 40 ] && rm -f "$T/data/nemesis/queue/1.job"; echo x >> "$T/n"
S
printf '#!/bin/sh\n. "%s"\nexit 0\n' "$T/later" > "$WORK/fast/sleep"; cp "$WORK/shims" "$T/shims"; echo "sleep() { . $T/later; }" >> "$T/shims"
env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$T/shims" JMK_LPATCH="$WORK/lpatch" JMK_HUD_PKG="$P" JMK_HUD_EVT_CMD="sleep 1" JMK_HUD_ONCE= JMK_HUD_LOOPS=40 "$SH" "$P/svc/hud.sh" > "$T/out" 2>&1
eq "  free again in the middle of the service: the loop runs it, the status says reboot, the trial watch starts" "reboot 1 state=done 1" "$(st state) $(runs) $(waitw) $(wc -l < "$T/canary.log" 2>/dev/null | tr -d ' ')"
printf '#!/bin/sh\nexit 0\n' > "$WORK/fast/sleep"

PW() { echo "$1" > "$T/data/local/tmp/jmk-autoplay/status"; }
car; flash V040; boot; PW power=down; svc; loop 60; eq "the ignition off (a unit woken into the delay mode, in P): nothing begins, no start counted" "failed 1 0  state=wait" "$(st state) $(st repair_wait) $(runs) $(cnt) $(waitw)"
PW power=up; svc; eq "  the ignition on: it runs" "reboot 1" "$(st state) $(runs)"
car; flash V040; boot; PW state=ready; svc; loop 130; eq "no power word (AutoPlay before the stock's first event; audit L1): nothing begins in 10 minutes in P, told once" "0 failed 1 1" "$(runs) $(st state) $(st repair_wait) $(rep fw-repair-nopower)"
rm "$T/data/local/tmp/jmk-autoplay/status"; svc; loop 30; eq "  no status file at all: the same" "0 failed" "$(runs) $(st state)"
PW power=up; svc; eq "  the word comes: it runs" "1 reboot" "$(runs) $(st state)"

echo "---- batch audit 12-24 C4: the ignition goes off, or the car leaves P, while the repair runs"
for i in 1 2 3; do [ $i != 1 ] || { car; flash V040; boot; }; PW power=up; export NEM_LEFT=power=down; svc; unset NEM_LEFT; done
eq "the ignition off in the middle, three times: stopped each time, no start used up, it waits" "failed 1 3 0 started state=wait 0" "$(st state) $(st repair_wait) $(runs) $(cnt) $(waitw) $(grep -c 'ours ' "$T/up")"
PW power=up; boot; svc; eq "  the next drive lets it end: built, the first start" "reboot 1 done ok" "$(st state) $(cnt)"
car; flash V040; boot; PM=$T/data/local/tmp/jmk-autoplay/porting; mkdir -p "$PM" "$T/proc/501"; BN=$(cat "$T/proc/sys/kernel/random/boot_id")
pm() { printf 'boot=%s\nwork=%s\nat=1\n' "$2" "$3" > "$PM/$1"; }; W5=/data/local/tmp/jmk-hud-step
pm HKMC_GPM "$BN" $W5.500; pm HKMC_DiPO "$BN" $W5.501; pm Iap2ServerApp old-boot $W5.500; pm PhoneProjection "$BN" /data/local/tmp/other.500; export NEM_LEFT=power=down; svc; unset NEM_LEFT
eq "the marks of the ports that were stopped end at once; one that still runs, another boot's and another program's stay" "HKMC_DiPO Iap2ServerApp PhoneProjection" "$(ls "$PM" | tr '\n' ' ' | sed 's/ $//')"
car; flash V040; boot; mkdir -p "$T/proc/77"; printf 'app_process\0/system/bin\0jmkautoplay.AutoPlayDaemon\0' > "$T/proc/77/cmdline"
export NEM_LEFT="$(printf 'power=up\npark=not\npid=77\nboot=%s' "$(cat "$T/proc/sys/kernel/random/boot_id")")"; svc; unset NEM_LEFT
eq "driving away (Wireless AutoPlay says park=not): the same" "failed 1 1 0 started" "$(st state) $(st repair_wait) $(runs) $(cnt)"

echo "---- the menu's words about changed apps stay true"
car; echo "HKMC_GPM 10 pk 1 n $(hash "$T/system/app/HKMC_GPM.odex") - s1 - odex key=1 fw=NEEV.KOR.0000.V039 eng=1 deps=1 no=nport10 code=cccccccccccccccccccccccccccccccc" > "$T/data/nemesis/jmk-autoplay-hud.ports"
flash V040; boot; svc; eq "a line about the old firmware's app says nothing on the new one" "changed= unseen=" "changed=$(st changed) unseen=$(st unseen)"
boot; echo "HKMC_GPM 10 pk 1 n $(hash "$T/system/app/HKMC_GPM.odex") - s1 - odex key=1 fw=NEEV.KOR.0000.V040 eng=1 deps=1 no=nport10 code=cccccccccccccccccccccccccccccccc" > "$T/data/nemesis/jmk-autoplay-hud.ports"; svc
eq "an app the new firmware's build could not take: unseen (files wanted), never changed because the firmware is new" "changed= unseen=HKMC_GPM:cccccccc" "changed=$(st changed) unseen=$(st unseen)"

echo "---- audit D: a firmware no profile knows (M6), a library alone (D-05)"
car; touch "$T/noprofile"; flash V040; boot; svc; eq "no profile knows the new firmware: its one repair runs all the same" "reboot 1 1 done ok" "$(st state) $(runs) $(cnt)"
boot; svc; eq "  the next boot: every target up, still no profile: locked, no second repair" "locked 1" "$(st state) $(runs)"
car; touch "$T/noprofile"; boot; svc; eq "no profile, the same firmware (as every car that was never supported): locked, nothing runs" "locked 0" "$(st state) $(runs)"
car; touch "$T/noprofile"; flash V040; boot; PW power=down; svc; eq "  not now (the ignition off): it waits, and says so" "failed 1 0" "$(st state) $(st repair_wait) $(runs)"
lcar() { car; touch "$T/lib"; echo "stock lib V039" > "$T/system/lib/libautoreceiver_infobank.so"; JMK_HUD_TEST_ROOT=$T "$T/system/xbin/nemesis" x build; boot; svc; }
lcar; eq "a car with a library of ours: active" "active V039 0" "$(st state) $(cat "$ST/good-fw") $(runs)"
echo V040 > "$T/fw"; echo "stock lib V040" > "$T/system/lib/libautoreceiver_infobank.so"; boot; svc
eq "a firmware update that changed only that library: one repair" "reboot 1 1 done ok" "$(st state) $(runs) $(cnt)"
boot; svc; eq "  then active on the new firmware" "active V040 1" "$(st state) $(cat "$ST/good-fw") $(runs)"
lcar; echo "/system/lib/libautoreceiver_infobank.so" > "$T/broken"; boot; svc; eq "the library down on the same firmware (broken): the apps stay active, nothing runs, the reason names it" "active 0 yes" "$(st state) $(runs) $(st reason | grep -q libautoreceiver && echo yes)"
echo V040 > "$T/fw"; boot; svc; eq "  and that firmware is not written down as good while it is down" "V039" "$(cat "$ST/good-fw")"

echo "---- hud_ev (6z.6): P by Wireless AutoPlay's word"
AS() { printf 'state=ready\npower=up\npark=%s\npid=%s\nboot=%s\n' "$1" "${2:-77}" "${3-$(cat "$T/proc/sys/kernel/random/boot_id")}" > "$T/data/local/tmp/jmk-autoplay/status"; }   # its daemon's status file; pid 77 is that daemon, 79 lives and is another
pcar() { car; rm -f "$T/asks"; mkdir -p "$T/proc/77" "$T/proc/79"; printf 'app_process\0/system/bin\0jmkautoplay.AutoPlayDaemon\0' > "$T/proc/77/cmdline"; printf 'com.android.phone\0' > "$T/proc/79/cmdline"; flash V040; boot; export JMK_PARK_WORD=${1:-p} JMK_PARK_RC=${2:-0} JMK_PARK_COUNT=$T/asks; }   # pcar [what the menu's program says]
asks() { [ -f "$T/asks" ] && grep -c x "$T/asks" || echo 0; }
pcar; AS p; svc; eq "park=p: the repair runs; the menu's program is asked once, by the repair itself just before it begins" "reboot 1 asks 1" "$(st state) $(runs) asks $(asks)"
pcar notp 1; AS p; svc; eq "park=p, but the menu's program says no at that last look: nothing runs, it waits on" "failed 0 state=wait" "$(st state) $(runs) $(waitw)"
pcar; AS not; svc; eq "park=not: it waits and starts no program to ask" "failed 0 state=wait asks 0" "$(st state) $(runs) $(waitw) asks $(asks)"
pcar; AS unknown; svc; eq "park=unknown (a model whose gear it cannot tell): the menu's program is asked while it waits too, as before" "reboot 1 asks 2" "$(st state) $(runs) asks $(asks)"
nh() { pcar; eval "$2"; svc; eq "$1: not believed, the menu's program is asked" "reboot 1 asks 2" "$(st state) $(runs) asks $(asks)"; }   # park=not everywhere: a word that was believed would hold the repair
prk() { env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$T/shims" PKG="$P" "$SH" -c '. "$PKG/scripts/lp-common.sh"; . "$PKG/scripts/lp-status.sh"; ap_park; echo "${AP_PARK:-none}"' 2>/dev/null; }
pcar; cp "$WORK/shims" "$T/shims"; AS p; a=$(prk); AS p 78; b=$(prk); AS p 79; c=$(prk); AS p 77 boot-before
eq "park=p of this boot's daemon / of one that is gone / of an earlier boot, its pid another process's now / of an earlier boot, this one's daemon has the same pid" "p none none none" "$a $b $c $(prk)"
svc; eq "  such a file starts no repair: its power= is no word either" "failed 0 state=wait asks 0" "$(st state) $(runs) $(waitw) asks $(asks)"
nh "a file that does not say its boot (an AutoPlay without that line)" "printf 'power=up\npark=not\npid=77\n' > \"\$T/data/local/tmp/jmk-autoplay/status\""
nh "hud_ev=0, whatever the word" 'AS not; mkdir -p "$T/data/nemesis/jmk-updates"; printf "# jmk flags seq=1\nhud_ev=0\n" > "$T/data/nemesis/jmk-updates/flags"'
pcar; AS not; svc; cp "$WORK/shims" "$T/shims"; cat >> "$T/shims" <<K
sleep() { [ "\$1" = 1 ] || return 0; n=\$(cat "$T/n" 2>/dev/null); n=\$((n + 1)); echo \$n > "$T/n"; [ \$n != 12 ] || printf "power=up\\npark=p\\npid=77\\nboot=\$(cat '$T/proc/sys/kernel/random/boot_id')\\n" > "$T/data/local/tmp/jmk-autoplay/status"; }
K
env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$T/shims" JMK_LPATCH="$WORK/lpatch" JMK_HUD_PKG="$P" JMK_HUD_EVT_CMD="sleep 1" JMK_HUD_ONCE= JMK_HUD_LOOPS=4 "$SH" "$P/svc/hud.sh" > "$T/out" 2>&1
eq "waiting, then it comes to P: the repair runs in that very pass (before: at the next question, 30 or 60 s later)" "reboot 1 asks 1" "$(st state) $(runs) asks $(asks)"
unset JMK_PARK_COUNT
# power= by the same rule
PW() { printf 'power=%s\npid=%s\nboot=%s\n' "$1" "$2" "${3-$(cat "$T/proc/sys/kernel/random/boot_id")}" > "$T/data/local/tmp/jmk-autoplay/status"; }
pwr() { env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$T/shims" PKG="$P" "$SH" -c '. "$PKG/scripts/lp-common.sh"; . "$PKG/scripts/lp-status.sh"; ap_power; echo "${AP_POWER:-none}"' 2>/dev/null; }
pcar; [ -f "$T/shims" ] || cp "$WORK/shims" "$T/shims"
PW down 77; a=$(pwr); PW up 77; b=$(pwr); eq "power= of this boot's daemon: believed" "down up" "$a $b"
PW down 78; a=$(pwr); PW down 79; b=$(pwr); PW down 77 boot-before; eq "  of a daemon that is gone, of a pid another process has, of another boot: no word" "none none none" "$a $b $(pwr)"
printf 'power=down\npid=78\n' > "$T/data/local/tmp/jmk-autoplay/status"; a=$(pwr); printf 'power=down\n' > "$T/data/local/tmp/jmk-autoplay/status"; eq "  a file that does not say its boot (an AutoPlay before that line): as before" "down down" "$a $(pwr)"
PW down 78; mkdir -p "$T/data/nemesis/jmk-updates"; printf '# jmk flags seq=1\nhud_ev=0\n' > "$T/data/nemesis/jmk-updates/flags"; eq "  hud_ev=0: as before" "down" "$(pwr)"
export JMK_PARK_WORD=p JMK_PARK_RC=0

if [ -z "$JMK_FW_ONLY" ]; then
    AP=${JMK_AP_TREE:-$here/../../../..}
    if grep -q 'String first()' "$AP/apps/jmk-autoplay/src/jmkautoplay/sops/FwRepair.java" 2>/dev/null; then
        . "$here/hud-fw-joint.sh"
    else echo "SKIP: the two packages together: no Wireless AutoPlay with the wait in $AP (JMK_AP_TREE)"; fi
fi
echo "hud-fw-test: $PASS ok, $FAILN failed"; [ $FAILN = 0 ]
