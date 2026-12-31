#!/system/bin/sh
# Installs through NEMESIS 1.17 LivePatch: no file in /system is edited.
# AGPL-3.0 (see LICENSE and NOTICE.md).
. ./scripts/lp-common.sh
. ./scripts/lp-gates.sh
log "preinstall $ID $VER (LivePatch)"
UPD=0
if is_update_cmd; then UPD=1; log "update: the command is nemesis install --update: the checks below are only logged, a refusal now would leave no add-on"
elif fresh_update_mark; then UPD=1; log "update: the old version left a fresh update mark: the checks below are only logged, a refusal now would leave no add-on"; fi
rm -f "$UPDATE_MARK" 2>/dev/null
out=$(sh "$PKG/scripts/converter-check.sh" 2>&1); rc=$?
log "converter check: $out (exit $rc)"
case $rc in
    0) ;;
    11) log "FAIL: 이 펌웨어는 변환 라이브러리(libev6aac.so)가 필요합니다. 펌웨어를 업데이트하면 이 버전을 설치할 수 있습니다 (this firmware still needs the converter: install the legacy HUD, or update the firmware first)"
        report needs-converter "$out"; exit 1 ;;
    *)
        report converter-check-failed "$out"
        if [ "$UPD" = 1 ]; then log "update: the converter state could not be checked (exit $rc) - not refused here"
        else log "FAIL: 변환 라이브러리 필요 여부를 확인하지 못했습니다 (could not check the converter state)"; exit 1; fi ;;
esac
gate() {
    GATE_NOTE=
    "$@" && { [ -z "$GATE_NOTE" ] || log "$GATE_NOTE"; log "gate $1: ok"; return 0; }
    [ -z "$GATE_NOTE" ] || log "$GATE_NOTE"
    if [ "$UPD" = 1 ]; then log "update: would refuse (${GATE_CAT}: ${GATE_DETAIL}) - not refused here"; return 0; fi
    [ "$GATE_DETAIL" = "${GATE_MSG}" ] || log "detail: $GATE_DETAIL"
    log "FAIL: $GATE_MSG"
    report "$GATE_CAT" "$GATE_DETAIL"; exit 1
}
gate gate_nemesis_version
gate gate_lp_status
gate gate_autoplay_present
gate gate_other_projection
leftover_restore
if [ "$LEFTOVER_RC" = 22 ]; then
    if [ "$UPD" = 1 ]; then log "update: the leftover restore waits for P - not refused here"
    else log "FAIL: 차가 P단이 아니어서 예전 HUD를 되돌리지 않았습니다. P단에서 다시 설치해 주세요."; exit 1; fi
fi
gate gate_hud_unknown "$PKG/tools/hud-step" 0
cache_fresh
rm -f "$STORE/na-asked" 2>/dev/null
rm -f "$STORE/bridge-off" "$STORE/bridge-half" 2>/dev/null
exit 0
