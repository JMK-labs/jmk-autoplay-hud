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
DECIDE_REPAIR=1; decide; DECIDE_REPAIR=   # 0.6.4: only the boot judgement asks for a repair of a stale mount (not the postinstall)
write_status "$STATE" "$REASON"
log "boot: state=$STATE set=${PROFILE:-none} patched=${PATCHED:-none}${REASON:+ ($REASON)}"
case "$STATE" in
    locked) report boot-no-profile "$(getprop ro.build.product)" ;;
    failed) if first_boot_after_install; then log "boot-failed not reported: this is the boot the install ran in (state ${STATE}: ${REASON})"; else report boot-failed "$(fail_detail)"; fi ;;
    safe) log "boot: NEMESIS LivePatch safe mode: not a failure of this add-on, nothing reported; the next boot without it judges again" ;;
esac
[ "$SAFE" = 1 ] && { [ -n "$JMK_HUD_ONCE" ] || while [ -f "$STORE/installed" ]; do sleep 60; done; exit 0; }
case "$STATE" in reboot|active) apply_config "$PROFILE" force; evt_boot; evt_flush; guide_write ended; ring_open; evt_reader_start; log "evt: reader started" ;; esac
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
CANARY_PID=$STORE/canary.pid; CANARY_DONE=
canary_alive() { local p; [ -f "$CANARY_PID" ] && read -r p < "$CANARY_PID" && [ -n "$p" ] && kill -0 "$p" 2>/dev/null; }
canary_start() {
    [ -z "$CANARY_DONE" ] || return 0
    canary_alive && return 0
    [ -d "$PORTS_DIR" ] || return 0
    ( sh "$PKG/tools/hud-step" canary < /dev/null 2>&1 | while IFS= read -r l; do log "canary: $l"; done; boot_token > "$STORE/canary.end" ) &   # 0.6.4: the end mark names its boot
    echo $! > "$CANARY_PID"
    log "canary: started (pid $!)"
}
canary_stop() {
    local p
    [ -f "$CANARY_PID" ] && read -r p < "$CANARY_PID" && [ -n "$p" ] && kill -0 "$p" 2>/dev/null && { killtree "$p"; log "canary: stopped (pid $p, $1)"; }
    rm -f "$CANARY_PID"
}
canary_tick() {
    if [ -z "$CANARY_DONE" ] && [ -f "$STORE/canary.end" ]; then rm -f "$CANARY_PID"; CANARY_DONE=1; log "canary: ended by itself (no more to watch this boot)"; fi
}
# rest: ONE key, the line power=down / power=up in Wireless AutoPlay's status file (AutoPlay owns the meaning of the key).
# power=down: the log reader stops and the 5 s work is skipped; anything else (up, "-", no key, no file) = on, as before.
AP_STATUS=$R/data/local/tmp/jmk-autoplay/status
power_down() {
    local l
    [ -r "$AP_STATUS" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do [ "$l" = power=down ] && return 0; done < "$AP_STATUS"
    return 1
}
# 0.6.4: a second start of this service in the same boot (by hand; the mode stays background) leaves a canary that ended in THIS boot ended; an end mark of another boot goes
if [ -f "$STORE/canary.end" ] && [ "$(cat "$STORE/canary.end" 2>/dev/null)" = "$(boot_token)" ]; then CANARY_DONE=1; log "canary: ended earlier in this boot (not started again)"; else rm -f "$STORE/canary.end"; fi
case "$STATE" in reboot|active) canary_start ;; esac
n=0; ev_k=0; PAUSED=; USER_PREV=1   # USER_PREV=1: the first pass runs user_props each second (a property left from before this start is cleared)
while [ -f "$STORE/installed" ]; do
    if [ -n "$JMK_HUD_LOOPS" ]; then [ "$JMK_HUD_LOOPS" -gt 0 ] || break; JMK_HUD_LOOPS=$((JMK_HUD_LOOPS - 1)); fi   # tests only: N passes of the loop
    u_now=; { [ "$(flag_get hud_toggle)" = 1 ] || [ "$(flag_get navi_pri)" = 1 ] || [ "$(flag_get hud_stockoff)" = 1 ] || [ "$(flag_get hud_slanes)" = 1 ]; } && u_now=1
    USER_FAST=$u_now$USER_PREV; USER_PREV=$u_now
    # 5 s, the requests every second; "installed" is looked at before each tick, so a service left running when the preuninstall takes it
    # away (then clears the switches) leaves at once and never sets a switch again (break 2: out of the pass and the loop; mksh, toolbox sh)
    for s1 in 1 2 3 4 5; do sleep 1; [ -f "$STORE/installed" ] || break 2; req_tick; done
    canary_tick
    if power_down; then
        if [ -z "$PAUSED" ]; then PAUSED=1; evt_reader_stop; canary_stop "power=down"; log "power: down (AutoPlay status power=down): log reader stopped, work paused"; fi
        continue
    fi
    if [ -n "$PAUSED" ]; then PAUSED=; CONF_SIG=; log "power: up again: work resumes (config applied again, log reader restarted)"; case "$STATE" in reboot|active) canary_start ;; esac; fi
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
