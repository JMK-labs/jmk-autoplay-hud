#!/system/bin/sh
# jmk-autoplay-hud preuninstall (LivePatch build; AGPL-3.0, see LICENSE and NOTICE.md). LivePatch takes the files down at the next boot: nothing to put back here.
# Stops the settings service and its log reader, clears the persist.leafia.* switches and removes our state. An update runs this too (the new postinstall writes the state again).
. ./scripts/lp-common.sh
. ./scripts/lp-settings.sh
. ./scripts/lp-status.sh
log "preuninstall $ID $VER (LivePatch)"
release_stopped   # apps a migration run left stopped (its list is in STORE/stopped)
# an update (nemesis install --update) runs this, then removes us, then runs the NEW version's preinstall: leave the mark that tells it so; a real uninstall takes the mark away
if real_uninstall; then rm -f "$UPDATE_MARK"; log "real uninstall"
else mkdir -p "${UPDATE_MARK%/*}" 2>/dev/null; echo "$VER $(date +%s)" > "$UPDATE_MARK" 2>/dev/null; log "update: mark left for the new preinstall"; fi
if [ -f "$STORE/svc.pid" ]; then
    read -r pid < "$STORE/svc.pid" || pid=
    case "$pid" in ''|*[!0-9]*) ;; *) grep -q 'svc/hud.sh' "/proc/$pid/cmdline" 2>/dev/null && kill "$pid" 2>/dev/null ;; esac
    rm -f "$STORE/svc.pid"
fi
. ./scripts/lp-evt.sh
evt_reader_stop
leafia_props_clear
# the day counters stay (an update runs this too: the new service sends them); only the reader goes
rm -f "$STORE/installed" "$STATUS" "$STATUS.tmp" "$BOOT_FILE"
rmdir "$STORE" 2>/dev/null
log "uninstalled: LivePatch shows the stock files again after the next reboot"
sync
exit 0
