#!/system/bin/sh
# jmk-autoplay-hud preuninstall (LivePatch build; AGPL-3.0, see LICENSE and NOTICE.md). LivePatch takes the files down at the next boot: nothing to put back here.
# Stops the settings service and its log reader, clears the persist.leafia.* switches and removes our state. An update runs this too (the new postinstall writes the state again).
. ./scripts/lp-common.sh
. ./scripts/lp-settings.sh
. ./scripts/lp-status.sh
log "preuninstall $ID $VER (LivePatch)"
release_stopped   # apps a migration run left stopped (its list is in STORE/stopped)
# an update (nemesis install --update) runs this, then removes us, then runs the NEW version's preinstall: leave the mark that tells it so; a real uninstall takes the mark away
REAL=
if real_uninstall; then REAL=1; rm -f "$UPDATE_MARK"; log "real uninstall"
    # the ported code's lane logs in the stock apps' own data folders (persist.leafia.lane.log=1): ours, nothing of the stock apps reads them (lp-ci/outside.txt)
    for a in com.google.android.projection.sink com.mnsoft.navi com.daudio.app.dipo; do
        for f in "$R/data/data/$a/files/leafia-lane.log" "$R/data/data/$a/files/leafia-lane.log.1"; do [ -f "$f" ] && rm -f "$f" && log "removed $f"; done
    done
    hud_dirs_remove; log "removed our folders (run/, req/, ports/, ports-pass, outbox/; the menu's config stays with the menu)"
else update_mark_leave; log "update: mark left for the new preinstall"; fi
if [ -f "$STORE/svc.pid" ]; then
    read -r pid < "$STORE/svc.pid" || pid=
    case "$pid" in ''|*[!0-9]*) ;; *) grep -q 'svc/hud.sh' "/proc/$pid/cmdline" 2>/dev/null && kill "$pid" 2>/dev/null ;; esac
    rm -f "$STORE/svc.pid"
fi
if [ -f "$STORE/canary.pid" ]; then read -r cp < "$STORE/canary.pid"; case "$cp" in ''|*[!0-9]*) ;; *) killtree "$cp"; log "canary stopped (pid $cp)" ;; esac; rm -f "$STORE/canary.pid"; fi; rm -f "$STORE/canary.end"
. ./scripts/lp-evt.sh
evt_reader_stop
# "installed" goes BEFORE the switches are cleared, so a second service left running (started by hand) leaves its loop and cannot set them again
# (svc/hud.sh looks at it before each 1 s tick and leaves at once; lp-service-test "F5 …")
rm -f "$STORE/installed"
leafia_props_clear
# navi_pri (PROCESS-FLOWS 6y): the navigation patch's published value (NaviPri) and its temporary file, AFTER the switches are cleared (the mounted
# patch could write it again while pri.stock was still 1), on an update too (audit #3: an older version taken back by an update has no code that knows the name;
# while the patch stays mounted it reads the cleared switch, so the readers see "phone" either way)
for f in "$R/data/data/com.mnsoft.navi/files/jmk-navi-pri" "$R/data/data/com.mnsoft.navi/files/jmk-navi-pri.tmp" "$R/data/data/com.mnsoft.navi/files/jmk-navi-pri.who" "$R/data/data/com.mnsoft.navi/files/jmk-navi-pri.who.tmp"; do [ -f "$f" ] && rm -f "$f" && log "removed $f"; done
# an update: the day counters stay (the new service sends them); only the reader goes. A real uninstall: all of STORE (0.6.4, store_remove; the stopped list only if still needed)
rm -f "$STATUS" "$STATUS.tmp" "$BOOT_FILE"
if [ -n "$REAL" ]; then store_remove; else rmdir "$STORE" 2>/dev/null; fi
# 0.6.4: what the next boot shows depends on the kind of removal (NEMESIS livepatch.c: the table changes only at a commit). A real uninstall commits: stock at the next boot.
# An update keeps our table rows until the NEW version commits: an update cut before that (a reboot while porting) boots with these patches mounted and no package folder.
if [ -n "$REAL" ]; then log "uninstalled: LivePatch shows the stock files again after the next reboot"
else log "update: our patches stay mounted until the new version commits (an update stopped before that boots with them and without this folder)"; fi
sync
exit 0
