#!/system/bin/sh
# AGPL-3.0 (see LICENSE and NOTICE.md).
PKG=${JMK_HUD_PKG:-/data/nemesis/apps/jmk-autoplay-hud}
[ -d "$PKG" ] || PKG=/data/nemesis/packages/jmk-autoplay-hud
. "$PKG/scripts/lp-common.sh"
. "$PKG/scripts/lp-settings.sh"
. "$PKG/scripts/lp-status.sh"
. "$PKG/scripts/lp-evt.sh"
if [ -f "$HOLD_FILE" ]; then
    n=0
    while [ "$(getprop sys.boot_completed)" != 1 ] && [ $n -lt 120 ]; do sleep 5; n=$((n + 1)); done
    release_stopped
fi
[ -f "$STORE/installed" ] || exit 0
SVC_PID=$STORE/svc.pid
pidfile_sweep "$SVC_PID" "$STORE/canary.pid" "$EVT_PID" "$EVT_LPID"
pidfile_write "$SVC_PID" $$
daemon_start() {
    local f=$HUD_DIR/starts b l1= l2= n=1 up=
    b=$(boot_token)
    [ -f "$f" ] && read -r l1 l2 < "$f"
    case "$l2" in ''|*[!0-9]*) ;; *) [ "$l1" = "$b" ] && n=$((l2 + 1)) ;; esac
    mkdir -p "$HUD_DIR" 2>/dev/null; chmod 0755 "$HUD_DIR" 2>/dev/null
    echo "$b $n" > "$f" 2>/dev/null
    log "daemon: start $n in this boot"
    [ $n -eq 1 ] && rm -f "$HUD_RUN/cp-scale-hit" 2>/dev/null
    [ $n -ge 2 ] || return 0
    { read -r up l1 < "$R/proc/uptime"; } 2>/dev/null; up=${up%%.*}
    report_line daemon "$ID daemon: start $n in this boot" "ver=$VER uptime_s=${up:-?} n=$n boot=${b%"${b#????????}"}" "daemon-$n" || log "daemon: report not written (no outbox)"
}
daemon_start
n=0
while [ "$(getprop sys.boot_completed)" != 1 ] && [ $n -lt 120 ]; do sleep 5; n=$((n + 1)); done
hud_dirs
repair_dir_ensure
repair_mark_sweep
rm -rf "${STORE:?}"/facts.* "${STORE:?}/steptimes" "${STORE:?}/canary.var" "${STORE:?}/canary.code" 2>/dev/null
rm -f "$JUDGES_BOOT" "$JUDGES_BOOT".* 2>/dev/null
fw_early
DECIDE_REPAIR=1; decide; DECIDE_REPAIR=
rm -f "$JUDGES_BOOT" "$JUDGES_BOOT".* 2>/dev/null
judged() {
    [ -n "$NO_ANSWER" ] || rm -f "$STORE/unanswered"
    [ "$STATE" != active ] || [ -n "$LIB_DOWN" ] || [ -n "$LP_WAITS" ] || fw_good
    [ -n "$FW_PEND" ] || [ ! -f "$FW_WAITF" ] || fw_wait done
    write_status "$STATE" "$REASON"
    log "boot: state=$STATE set=${PROFILE:-none} patched=${PATCHED:-none}${STOCK_APPS:+ stock_apps=$STOCK_APPS}${REASON:+ ($REASON)}"
    case "$STATE" in
        locked) report boot-no-profile "$(getprop ro.build.product)" ;;
        failed) if first_boot_after_install; then log "boot-failed not reported: this is the boot the install ran in (state ${STATE}: ${REASON})"; else report boot-failed "$(fail_detail)"; fi ;;
        safe) log "boot: NEMESIS LivePatch safe mode: not a failure of this add-on, nothing reported; the next boot without it judges again" ;;
    esac
    SETTINGS=; case "$STATE" in reboot|active) SETTINGS=1 ;; safe) ;; *) ours_mounted && SETTINGS=1 ;; esac
}
judged
[ "$SAFE" = 1 ] && { [ -n "$JMK_HUD_ONCE" ] || while [ -f "$STORE/installed" ]; do sleep 60; done; exit 0; }
serve() {
    [ -z "$SETTINGS" ] || apply_config "$PROFILE" force
    case "$STATE" in reboot|active) evt_boot; evt_flush; guide_write ended; ring_open; evt_reader_start; log "evt: reader started" ;; esac
}
serve
if [ -n "$JMK_HUD_ONCE" ]; then
    [ -z "$JMK_HUD_EVT_CMD" ] || { wait; evt_flush; }
    exit 0
fi
req_tick() {
    local ok changed=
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
CANARY_PID=$STORE/canary.pid; CANARY_DONE=; CANARY_N=0
canary_alive() { pidfile_alive "$CANARY_PID" 'svc/hud.sh'; }
canary_start() {
    [ -z "$CANARY_DONE" ] || return 0
    canary_alive && return 0
    [ -d "$PORTS_DIR" ] || return 0
    CANARY_N=$((CANARY_N + 1)); local cp run="$(boot_token) $CANARY_N"; echo "$run" > "$STORE/canary.run"; rm -f "$STORE/canary.rc"
    ( { sh "$PKG/tools/hud-step" canary < /dev/null 2>&1; echo $? > "$STORE/canary.rc"; } | while IFS= read -r l; do log "canary: $l"; done
      l=; read -r l < "$STORE/canary.run" 2>/dev/null; rc=; read -r rc < "$STORE/canary.rc" 2>/dev/null
      [ "$l" != "$run" ] || case "$rc" in ''|*[!0-9]*|72) ;; *) [ "$rc" -ge 128 ] || boot_token > "$STORE/canary.end" ;; esac ) &
    cp=$!
    pidfile_write "$CANARY_PID" "$cp"
    log "canary: started (pid $cp)"
}
canary_stop() {
    rm -f "$STORE/canary.run"
    pidfile_stop "$CANARY_PID" 'svc/hud.sh' tree && log "canary: stopped (pid $PIDFILE_PID, $1)"
    return 0
}
canary_may() { case "$STATE" in reboot|active) return 0 ;; safe|checking) return 1 ;; *) ours_mounted ;; esac; }
canary_tick() {
    if [ -z "$CANARY_DONE" ] && [ -f "$STORE/canary.end" ]; then rm -f "$CANARY_PID"; CANARY_DONE=1; log "canary: ended by itself (no more to watch this boot)"; fi
}
power_down() { ap_power; [ "$AP_POWER" = down ]; }
if [ -f "$STORE/canary.end" ] && [ "$(cat "$STORE/canary.end" 2>/dev/null)" = "$(boot_token)" ]; then CANARY_DONE=1; log "canary: ended earlier in this boot (not started again)"; else rm -f "$STORE/canary.end"; fi
canary_may && canary_start
n=0; ev_k=0; fw_k=0; fw_park=; ask_n=0; ask_w=0; ask_e=24; ask_end=; PAUSED=; USER_PREV=1
while [ -f "$STORE/installed" ]; do
    if [ -n "$JMK_HUD_LOOPS" ]; then [ "$JMK_HUD_LOOPS" -gt 0 ] || break; JMK_HUD_LOOPS=$((JMK_HUD_LOOPS - 1)); fi
    if power_down; then
        if [ -z "$PAUSED" ]; then PAUSED=1; evt_reader_stop; canary_stop "power=down"; log "power: down (AutoPlay status power=down): log reader stopped, work paused"; fi
        sleep 5; continue
    fi
    u_now=; { [ "$(flag_get hud_toggle)" = 1 ] || [ "$(flag_get navi_pri)" = 1 ] || [ "$(flag_get hud_stockoff)" = 1 ] || [ "$(flag_get hud_slanes)" = 1 ]; } && u_now=1
    USER_FAST=$u_now$USER_PREV; USER_PREV=$u_now
    for s1 in 1 2 3 4 5; do sleep 1; [ -f "$STORE/installed" ] || break 2; req_tick; done
    canary_tick
    ! power_down || continue
    if [ -n "$PAUSED" ]; then PAUSED=; CONF_SIG=; USER_PREV=1; log "power: up again: work resumes (config applied again, log reader restarted)"; canary_may && canary_start; fi
    if [ -n "$FW_PEND" ]; then
        fw_k=$((fw_k + 1)); fw_e=12; [ $fw_k -gt 60 ] || fw_e=6
        fw_go=; [ $((fw_k % fw_e)) != 0 ] || fw_go=1
        if ap_park; then case "$AP_PARK" in p) [ "$fw_park" = p ] || fw_go=1 ;; not) fw_go= ;; esac; fw_park=$AP_PARK; else fw_park=; fi
        if [ -n "$fw_go" ]; then
            fw_h=$REPAIR_WAIT; fw_on || { log "firmware: hud_fw_repair went off: the repair does not wait any more"; FW_PEND=; REPAIR_WAIT=; fw_wait done; }
            [ -z "$FW_PEND" ] || fw_try
            [ $fw_k != 120 ] || [ "$REPAIR_WAIT" != "the power word" ] || report fw-repair-nopower "after 600 s"
            if [ -z "$FW_PEND" ] || [ "$fw_h" != "$REPAIR_WAIT" ]; then write_status "$STATE" "$REASON"; fi
            [ "$STATE" != reboot ] || { log "firmware: state=reboot"; SETTINGS=1; serve; canary_start; }
        fi
    fi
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
            if ! evt_reader_alive; then
                evt_reader_start; ev_k=$((ev_k + 1))
                [ $ev_k -ne 1 ] && [ $ev_k -ne 10 ] || log "evt: reader restarted n=$ev_k"
            fi
            guide_expire
            capture_flush
            n=$((n + 1)); [ $((n % 12)) -ne 0 ] || evt_flush ;;
    esac
done
exit 0
