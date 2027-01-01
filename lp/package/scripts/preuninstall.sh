#!/system/bin/sh
# AGPL-3.0 (see LICENSE and NOTICE.md).
. ./scripts/lp-common.sh
. ./scripts/lp-settings.sh
. ./scripts/lp-status.sh
log "preuninstall $ID $VER (LivePatch)"
release_stopped
REAL=
if [ -f "$HUD_RUN/oem-muted" ]; then
    am broadcast --user -2 -a com.mnsoft.navi.action.SOUND_ON >/dev/null 2>&1 || true
    rm -f "$HUD_RUN/oem-muted" 2>/dev/null
    log "oem_mute: SOUND_ON reverted on preuninstall"
fi
if real_uninstall; then REAL=1; rm -f "$UPDATE_MARK"; log "real uninstall"
    for a in com.google.android.projection.sink com.mnsoft.navi com.daudio.app.dipo; do
        for f in "$R/data/data/$a/files/leafia-lane.log" "$R/data/data/$a/files/leafia-lane.log.1"; do [ -f "$f" ] && rm -f "$f" && log "removed $f"; done
    done
    hud_dirs_remove; log "removed our folders (run/, req/, ports/, ports-pass, outbox/; the menu's config stays with the menu)"
else update_mark_leave; log "update: mark left for the new preinstall"; fi
pidfile_stop "$STORE/svc.pid" 'svc/hud.sh'
pidfile_stop "$STORE/canary.pid" 'svc/hud.sh' tree && log "canary stopped (pid $PIDFILE_PID)"
rm -f "$STORE/canary.end"
. ./scripts/lp-evt.sh
evt_reader_stop
rm -f "$STORE/installed"
leafia_props_clear
for f in "$R/data/data/com.mnsoft.navi/files/jmk-navi-pri" "$R/data/data/com.mnsoft.navi/files/jmk-navi-pri.tmp" "$R/data/data/com.mnsoft.navi/files/jmk-navi-pri.who" "$R/data/data/com.mnsoft.navi/files/jmk-navi-pri.who.tmp"; do [ -f "$f" ] && rm -f "$f" && log "removed $f"; done
rm -f "$STATUS" "$STATUS.tmp" "$BOOT_FILE"
if [ -n "$REAL" ]; then store_remove; else rmdir "$STORE" 2>/dev/null; fi
if [ -n "$REAL" ]; then log "uninstalled: LivePatch shows the stock files again after the next reboot"
else log "update: our patches stay mounted until the new version commits (an update stopped before that boots with them and without this folder)"; fi
sync
exit 0
