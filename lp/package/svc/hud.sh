#!/system/bin/sh
# jmk-autoplay-hud settings service (LivePatch build; NEMESIS [service], root, background; AGPL-3.0, see LICENSE and NOTICE.md).
#  - once Android is up: reads what LivePatch holds (`nemesis livepatch status`) and the profile this unit's stock code fits, writes the status file
#    (state locked|reboot|active|failed|safe), reports a refusal once per version and category (safe: NEMESIS's safe mode, never reported);
#  - one streaming logcat child reads the EVT lines of the patched apps (tag JMKHUD) and keeps one count per day; a finished day goes out once as a report
#    (scripts/lp-evt.sh); the child is restarted only when it exits;
#  - then the bridge from the JMK MAP menu's config to the persist.leafia.* switches: applied at start and whenever the file changes (looked at every 5 s).
# Nothing in /system is written here: LivePatch holds the files. Safe mode (safe=1) = stock files: report and do nothing else.
# JMK_HUD_ONCE=1 (tests): one pass, no loop.
PKG=${JMK_HUD_PKG:-/data/nemesis/apps/jmk-autoplay-hud}
[ -d "$PKG" ] || PKG=/data/nemesis/packages/jmk-autoplay-hud
. "$PKG/scripts/lp-common.sh"
. "$PKG/scripts/lp-settings.sh"
. "$PKG/scripts/lp-status.sh"
. "$PKG/scripts/lp-evt.sh"
# apps a migration run left stopped (its list is in STORE/stopped) are started again whether or not this package got as far as its postinstall
if [ -f "$HOLD_FILE" ]; then
    n=0
    while [ "$(getprop sys.boot_completed)" != 1 ] && [ $n -lt 120 ]; do sleep 5; n=$((n + 1)); done
    release_stopped
fi
[ -f "$STORE/installed" ] || exit 0
SVC_PID=$STORE/svc.pid
echo $$ > "$SVC_PID"
# 0.6.4 (every package the same): the starts of this service in this boot, /data/local/tmp/jmk-autoplay-hud/starts "<boot id> <n>"; from the second one on a report
# type daemon, msg "<id> daemon: start <n> in this boot" (the mode stays background: a second start means a start by hand or by NEMESIS outside the boot)
daemon_start() {
    local f=$HUD_DIR/starts b l1= l2= n=1 up=
    b=$(boot_token)
    [ -f "$f" ] && read -r l1 l2 < "$f"
    case "$l2" in ''|*[!0-9]*) ;; *) [ "$l1" = "$b" ] && n=$((l2 + 1)) ;; esac
    mkdir -p "$HUD_DIR" 2>/dev/null; chmod 0755 "$HUD_DIR" 2>/dev/null
    echo "$b $n" > "$f" 2>/dev/null
    log "daemon: start $n in this boot"
    [ $n -eq 1 ] && rm -f "$HUD_RUN/cp-scale-hit" 2>/dev/null   # 1.0.4 (audit B10): discard any stale hit left by a power cut on a previous boot
    [ $n -ge 2 ] || return 0
    { read -r up l1 < "$R/proc/uptime"; } 2>/dev/null; up=${up%%.*}
    report_line daemon "$ID daemon: start $n in this boot" "ver=$VER uptime_s=${up:-?} n=$n boot=${b%"${b#????????}"}" "daemon-$n" || log "daemon: report not written (no outbox)"
}
daemon_start
n=0
while [ "$(getprop sys.boot_completed)" != 1 ] && [ $n -lt 120 ]; do sleep 5; n=$((n + 1)); done
hud_dirs   # 0.6.3: our folders (the menu made them up to 3.7.2)
repair_dir_ensure   # 0.6.4: the folder the menu watches for our repair marks
repair_mark_sweep   # 0.6.4: a repair-running mark of an earlier boot (a power loss while it ran) goes first
rm -rf "${STORE:?}"/facts.* "${STORE:?}/steptimes" "${STORE:?}/canary.var" "${STORE:?}/canary.code" 2>/dev/null   # left by an install or a repair that was stopped (another boot's are never read anyway)
rm -f "$JUDGES_BOOT" "$JUDGES_BOOT".* 2>/dev/null   # AutoPlay's kept `judges` answer lives for this judgement only: one left when the power went goes first
fw_early   # next batch (6z.4): the firmware changed since the last good boot: AutoPlay's own repair waits for our answer
DECIDE_REPAIR=1; decide; DECIDE_REPAIR=   # 0.6.4: only the boot judgement asks for a repair of a stale mount (not the postinstall)
rm -f "$JUDGES_BOOT" "$JUDGES_BOOT".* 2>/dev/null
judged() {   # what is said after a judgement: the good firmware, AutoPlay's wait, the status, the log line, the report
    [ -n "$NO_ANSWER" ] || rm -f "$STORE/unanswered"   # an answer: the count of boots without one starts again
    [ "$STATE" != active ] || [ -n "$LIB_DOWN" ] || [ -n "$LP_WAITS" ] || fw_good   # audit D-05: with a library of ours down this firmware is not the good one yet; nor with a change that waits for the restart
    [ -n "$FW_PEND" ] || [ ! -f "$FW_WAITF" ] || fw_wait done
    write_status "$STATE" "$REASON"
    log "boot: state=$STATE set=${PROFILE:-none} patched=${PATCHED:-none}${STOCK_APPS:+ stock_apps=$STOCK_APPS}${REASON:+ ($REASON)}"
    case "$STATE" in
        locked) report boot-no-profile "$(getprop ro.build.product)" ;;
        failed) if first_boot_after_install; then log "boot-failed not reported: this is the boot the install ran in (state ${STATE}: ${REASON})"; else report boot-failed "$(fail_detail)"; fi ;;
        safe) log "boot: NEMESIS LivePatch safe mode: not a failure of this add-on, nothing reported; the next boot without it judges again" ;;
    esac
    # audit D M3: the settings and the server's off switches reach every car that has code of ours up, whatever the state says of the rest
    SETTINGS=; case "$STATE" in reboot|active) SETTINGS=1 ;; safe) ;; *) ours_mounted && SETTINGS=1 ;; esac
}
judged
[ "$SAFE" = 1 ] && { [ -n "$JMK_HUD_ONCE" ] || while [ -f "$STORE/installed" ]; do sleep 60; done; exit 0; }
serve() {   # after a judgement, once: the settings now, and for a car that is up or waits for its reboot the log reader
    [ -z "$SETTINGS" ] || apply_config "$PROFILE" force
    case "$STATE" in reboot|active) evt_boot; evt_flush; guide_write ended; ring_open; evt_reader_start; log "evt: reader started" ;; esac
}
serve
if [ -n "$JMK_HUD_ONCE" ]; then
    [ -z "$JMK_HUD_EVT_CMD" ] || { wait; evt_flush; }
    exit 0
fi
# 0.6.3: the menu only writes requests into req/; this service carries them out (checked every second)
#   req/tbtclear → am broadcast com.jmk.hud.TBT_CLEAR, run/tbtclear "at= ok="; req/test → this build has no test guidance (no test-guide.dex): run/test "state=refused why=nodex", once
req_tick() {
    local ok changed=
    # 0.7.1: MAP's HUD switch each second (MAP 2 s + this 1 s + the apps' 1 s cache), not only in apply_config's 5 s; only while hud_toggle, navi_pri, hud_stockoff or hud_slanes (0.8.0, 6y.3) is on
    # (USER_FAST, read once per 5 s pass), on the service's first pass, and for one pass after both went off (the clear in any state, at shutdown too, where
    # apply_config does not run); with both off after that nothing runs here: no flag read or getprop each second
    [ -z "$USER_FAST" ] || { user_props && log "settings:$changed"; }
    if [ -f "$HUD_REQ/tbtclear" ]; then
        rm -f "$HUD_REQ/tbtclear"
        if am broadcast -a com.jmk.hud.TBT_CLEAR </dev/null >/dev/null 2>&1; then ok=1; else ok=0; fi
        echo "at=$(date +%s)" > "$HUD_RUN/tbtclear.tmp" 2>/dev/null && echo "ok=$ok" >> "$HUD_RUN/tbtclear.tmp" && mv "$HUD_RUN/tbtclear.tmp" "$HUD_RUN/tbtclear" 2>/dev/null
        log "req: tbtclear (com.jmk.hud.TBT_CLEAR sent: $ok)"
    fi
    if [ -f "$HUD_REQ/test" ]; then
        rm -f "$HUD_REQ/test"
        { echo "at=$(date +%s)"; echo "state=refused"; echo "why=nodex"; } > "$HUD_RUN/test.tmp" 2>/dev/null && mv "$HUD_RUN/test.tmp" "$HUD_RUN/test" 2>/dev/null
        log "req: test refused (this build has no test guidance)"
    fi
    return 0
}
# 0.6.3: AutoPlay's canary watch over OUR port records (hud-step canary = hud-ask canary --ports-dir --outbox --pkg), our child: started after the
# boot judgement, stopped while the head unit is off and started again after, never again in a boot once it ended by itself (nothing to watch, window full)
CANARY_PID=$STORE/canary.pid; CANARY_DONE=; CANARY_N=0
canary_alive() { local p; [ -f "$CANARY_PID" ] && read -r p < "$CANARY_PID" && [ -n "$p" ] && kill -0 "$p" 2>/dev/null; }
canary_start() {
    [ -z "$CANARY_DONE" ] || return 0
    canary_alive && return 0
    [ -d "$PORTS_DIR" ] || return 0
    # its end is written only when it ended by itself (audit D-04): canary_stop takes the run's own word away first, and one that a signal ended (128 and more) is started again after the next power up
    CANARY_N=$((CANARY_N + 1)); local run="$(boot_token) $CANARY_N"; echo "$run" > "$STORE/canary.run"; rm -f "$STORE/canary.rc"
    ( { sh "$PKG/tools/hud-step" canary < /dev/null 2>&1; echo $? > "$STORE/canary.rc"; } | while IFS= read -r l; do log "canary: $l"; done
      l=; read -r l < "$STORE/canary.run" 2>/dev/null; rc=; read -r rc < "$STORE/canary.rc" 2>/dev/null
      [ "$l" != "$run" ] || case "$rc" in ''|*[!0-9]*|72) ;; *) [ "$rc" -ge 128 ] || boot_token > "$STORE/canary.end" ;; esac ) &   # 0.6.4: the end mark names its boot; 72 = VM signal death (lp-launch.sh)
    echo $! > "$CANARY_PID"
    log "canary: started (pid $!)"
}
canary_stop() {
    local p
    rm -f "$STORE/canary.run"
    [ -f "$CANARY_PID" ] && read -r p < "$CANARY_PID" && [ -n "$p" ] && kill -0 "$p" 2>/dev/null && { killtree "$p"; log "canary: stopped (pid $p, $1)"; }
    rm -f "$CANARY_PID"
}
canary_may() { case "$STATE" in reboot|active) return 0 ;; safe|checking) return 1 ;; *) ours_mounted ;; esac; }
canary_tick() {
    if [ -z "$CANARY_DONE" ] && [ -f "$STORE/canary.end" ]; then rm -f "$CANARY_PID"; CANARY_DONE=1; log "canary: ended by itself (no more to watch this boot)"; fi
}
# rest: ONE key, the line power=down / power=up in Wireless AutoPlay's status file (AutoPlay owns the meaning of the key).
# power=down: the log reader stops and the 5 s work is skipped; anything else (up, "-", no key, no file) = on, as before.
# Read by ap_power (lp-status.sh): a word of another boot or of a daemon that is gone is no word.
power_down() { ap_power; [ "$AP_POWER" = down ]; }
# 0.6.4: a second start of this service in the same boot (by hand; the mode stays background) leaves a canary that ended in THIS boot ended; an end mark of another boot goes
if [ -f "$STORE/canary.end" ] && [ "$(cat "$STORE/canary.end" 2>/dev/null)" = "$(boot_token)" ]; then CANARY_DONE=1; log "canary: ended earlier in this boot (not started again)"; else rm -f "$STORE/canary.end"; fi
canary_may && canary_start
n=0; ev_k=0; fw_k=0; fw_park=; ask_n=0; ask_w=0; ask_e=24; ask_end=; PAUSED=; USER_PREV=1   # USER_PREV=1: the first pass runs user_props each second (a property left from before this start is cleared)
while [ -f "$STORE/installed" ]; do
    if [ -n "$JMK_HUD_LOOPS" ]; then [ "$JMK_HUD_LOOPS" -gt 0 ] || break; JMK_HUD_LOOPS=$((JMK_HUD_LOOPS - 1)); fi   # tests only: N passes of the loop
    # audit D-02: with the key off only this look at AutoPlay's word is left, every 5 s: no switch, no config, no request is read (they are when it is up again)
    if power_down; then
        if [ -z "$PAUSED" ]; then PAUSED=1; evt_reader_stop; canary_stop "power=down"; log "power: down (AutoPlay status power=down): log reader stopped, work paused"; fi
        sleep 5; continue
    fi
    u_now=; { [ "$(flag_get hud_toggle)" = 1 ] || [ "$(flag_get navi_pri)" = 1 ] || [ "$(flag_get hud_stockoff)" = 1 ] || [ "$(flag_get hud_slanes)" = 1 ]; } && u_now=1
    USER_FAST=$u_now$USER_PREV; USER_PREV=$u_now
    # 5 s, the requests every second; "installed" is looked at before each tick, so a service left running when the preuninstall takes it
    # away (then clears the switches) leaves at once and never sets a switch again (break 2: out of the pass and the loop; mksh, toolbox sh)
    for s1 in 1 2 3 4 5; do sleep 1; [ -f "$STORE/installed" ] || break 2; req_tick; done
    canary_tick
    ! power_down || continue   # it went down in these seconds: nothing new begins
    if [ -n "$PAUSED" ]; then PAUSED=; CONF_SIG=; USER_PREV=1; log "power: up again: work resumes (config applied again, log reader restarted)"; canary_may && canary_start; fi
    # next batch (6z.4): a repair after a firmware update that waits (not P, busy): asked again every 30 s for five minutes, then every minute (P is a question to the menu's program). Not while down.
    if [ -n "$FW_PEND" ]; then
        fw_k=$((fw_k + 1)); fw_e=12; [ $fw_k -gt 60 ] || fw_e=6
        fw_go=; [ $((fw_k % fw_e)) != 0 ] || fw_go=1
        # 6z.6: Wireless AutoPlay says the gear (a file, no program to start): it came to P since the last look -> now, a short stop is enough; not P -> nothing to ask
        if ap_park; then case "$AP_PARK" in p) [ "$fw_park" = p ] || fw_go=1 ;; not) fw_go= ;; esac; fw_park=$AP_PARK; else fw_park=; fi
        if [ -n "$fw_go" ]; then
            fw_h=$REPAIR_WAIT; fw_on || { log "firmware: hud_fw_repair went off: the repair does not wait any more"; FW_PEND=; REPAIR_WAIT=; fw_wait done; }
            [ -z "$FW_PEND" ] || fw_try
            [ $fw_k != 120 ] || [ "$REPAIR_WAIT" != "the power word" ] || report fw-repair-nopower "after 600 s"   # told once per version: this car would never repair itself
            if [ -z "$FW_PEND" ] || [ "$fw_h" != "$REPAIR_WAIT" ]; then write_status "$STATE" "$REASON"; fi
            [ "$STATE" != reboot ] || { log "firmware: state=reboot"; SETTINGS=1; serve; canary_start; }
        fi
    fi
    # audit D M2: Wireless AutoPlay gave no answer at the boot (a unit too busy for its limits): the same judgement again until it answers: three times two minutes apart, then every ten minutes, six times.
    # Never at once: each question starts a VM and may take 80 s, and what kept it from answering is the load of the boot, the stock navigation's start among it. One answer ends it. Meanwhile "checking". The end: with none of our code up, or when the boot before went the same way, it is failed after the third (the menu says to
    # install again); an answer that comes later still makes it what it is
    [ -z "$NO_ANSWER" ] || ask_w=$((ask_w + 1))
    if [ -n "$NO_ANSWER" ] && [ $ask_n -lt 9 ] && [ $ask_w -ge $ask_e ]; then
        ask_n=$((ask_n + 1)); ask_w=0; [ $ask_n -lt 3 ] || ask_e=120; log "boot: no answer from Wireless AutoPlay: asked again ($ask_n)"
        DECIDE_REPAIR=1; decide; DECIDE_REPAIR=
        if [ -n "$NO_ANSWER" ]; then
            if [ $ask_n = 3 ]; then
                if [ -f "$STORE/unanswered" ] || ! ours_mounted; then ask_end=1; fi
                boot_token > "$STORE/unanswered" 2>/dev/null
            fi
            [ -z "$ask_end" ] || STATE=failed
            [ $ask_n != 3 ] || report boot-no-answer "$(fail_detail)"
        fi
        judged; [ -n "$NO_ANSWER" ] || { serve; canary_may && canary_start; }
    fi
    case "$STATE" in
        reboot|active) ;;
        *) [ -z "$SETTINGS" ] || apply_config "$PROFILE" ;;
    esac
    case "$STATE" in
        reboot|active)
            apply_config "$PROFILE"
            if ! evt_reader_alive; then      # the loop's 5 s is the only cadence; only state changes are logged: the first restart, then n=10 once
                evt_reader_start; ev_k=$((ev_k + 1))
                [ $ev_k -ne 1 ] && [ $ev_k -ne 10 ] || log "evt: reader restarted n=$ev_k"
            fi
            guide_expire
            capture_flush
            n=$((n + 1)); [ $((n % 12)) -ne 0 ] || evt_flush ;;
    esac
done
exit 0
