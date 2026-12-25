#!/system/bin/sh
# jmk-autoplay-hud postinstall (LivePatch build; AGPL-3.0, see LICENSE and NOTICE.md). LivePatch has ported the files already (tools/hud-step, one step per target) and mounts them at the
# next boot; nothing in /system is written here. This only: marks the install (state=reboot until another boot), writes the first status, applies the menu's settings.
. ./scripts/lp-common.sh
. ./scripts/lp-settings.sh
. ./scripts/lp-status.sh
PKG=$(cd "$PKG" && pwd)
log "postinstall $ID $VER (LivePatch)"
rm -f "$UPDATE_MARK"   # the update is through (the old version's preuninstall left it for our preinstall)
release_stopped
leftovers_clean
mkdir -p "$STORE" 2>/dev/null
hud_dirs   # 0.6.3: our folders now (the menu >= 3.7.3 no longer makes them)
rm -f "$STORE/keep"/*.key "$STORE/keep"/*.odex 2>/dev/null   # 0.8.3 audit #12: drop legacy porter.jar keep files (keep/nport/ stays)
rm -f "$HUD_DIR/starts"   # 0.6.4: NEMESIS starts the service again after an install or update (same boot): that start counts as 1, not as a second start
: > "$STORE/installed"
boot_token > "$BOOT_FILE" 2>/dev/null || log "WARNING: the boot mark could not be written ($BOOT_FILE): the next boot judges without it"   # 0.6.4: never silent
rm -rf "${STORE:?}"/facts.* 2>/dev/null   # what the steps handed on to each other (hud-step facts_words): the install is over
step_times
repair_dir_ensure   # 0.6.4: the folder the menu watches for our repair marks
repair_mark_sweep   # 0.6.4: a repair-running mark of an earlier boot goes (the shared repair-marks rule)
decide
ST=$STATE
case "$STATE" in active|reboot|checking|"") ST=reboot ;; esac   # just installed: the mount happens at the next boot (checking: no answer now; the next boot asks)
write_status "$ST" "$REASON"
log "postinstall: state=$ST set=${PROFILE:-none}${REASON:+ ($REASON)} - reboot to apply"
case "$STATE" in active|reboot|checking|"") apply_config "$PROFILE" force ;; esac
sync
exit 0
