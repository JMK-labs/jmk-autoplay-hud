#!/system/bin/sh
# AGPL-3.0 (see LICENSE and NOTICE.md).
. ./scripts/lp-common.sh
. ./scripts/lp-settings.sh
. ./scripts/lp-status.sh
PKG=$(cd "$PKG" && pwd)
log "postinstall $ID $VER (LivePatch)"
rm -f "$UPDATE_MARK"
release_stopped
leftovers_clean
mkdir -p "$STORE" 2>/dev/null
hud_dirs
rm -f "$STORE/keep"/*.key "$STORE/keep"/*.odex 2>/dev/null
rm -f "$HUD_DIR/starts"
: > "$STORE/installed"
boot_token > "$BOOT_FILE" 2>/dev/null || log "WARNING: the boot mark could not be written ($BOOT_FILE): the next boot judges without it"
rm -rf "${STORE:?}"/facts.* 2>/dev/null
step_times
repair_dir_ensure
repair_mark_sweep
decide
ST=$STATE
case "$STATE" in active|reboot|checking|"") ST=reboot ;; esac
write_status "$ST" "$REASON"
log "postinstall: state=$ST set=${PROFILE:-none}${REASON:+ ($REASON)} - reboot to apply"
case "$STATE" in active|reboot|checking|"") apply_config "$PROFILE" force ;; esac
sync
exit 0
