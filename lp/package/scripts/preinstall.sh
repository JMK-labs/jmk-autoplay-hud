#!/system/bin/sh
# Installs through NEMESIS 1.17 LivePatch: no file in /system is edited.
# jmk-autoplay-hud preinstall (LivePatch build; AGPL-3.0, see LICENSE and NOTICE.md). Refuses, with a one-line reason NEMESIS shows:
#  1. a firmware that still needs the converter (libev6aac.so): the LivePatch HUD does not ship it; the car stays on the legacy HUD
#     until a firmware update makes the converter state NATIVE (report "install: needs-converter"; the same check is scripts/converter-check.sh)
#  2. NEMESIS older than 1.17.1, or its LivePatch wrapper not active / safe mode on (when `nemesis livepatch status` says so)
#  3. JMK Wireless AutoPlay missing, or another phone-projection package next to us
#  4. (last) a HUD odex of this unit whose code no profile knows (0.5.1: after the legacy output of ours that an update left in /system was put back, leftover_restore) (tools/hud-step unknown): report "install: hud-unknown-code" "app=<name> code=<8hex>"
# 1 is refused always. 2-4 only in a FIRST install: an update (the command is `nemesis install --update`, or the old version's preuninstall left a fresh update mark) runs this AFTER NEMESIS removed the old
# add-on, so a refusal would leave no add-on at all; scripts/preflight.sh (MAP runs it before anything is removed) asked the same questions (scripts/lp-gates.sh), here an update only logs what they would say.
. ./scripts/lp-common.sh
. ./scripts/lp-gates.sh
log "preinstall $ID $VER (LivePatch)"
UPD=0
if is_update_cmd; then UPD=1; log "update: the command is nemesis install --update: the checks below are only logged, a refusal now would leave no add-on"
elif fresh_update_mark; then UPD=1; log "update: the old version left a fresh update mark: the checks below are only logged, a refusal now would leave no add-on"; fi
rm -f "$UPDATE_MARK" 2>/dev/null   # a mark is read once; a later install never finds a stale one
out=$(sh "$PKG/scripts/converter-check.sh" 2>&1); rc=$?
log "converter check: $out (exit $rc)"
case $rc in
    0) ;;
    11) log "FAIL: 이 펌웨어는 변환 라이브러리(libev6aac.so)가 필요합니다. 펌웨어를 업데이트하면 이 버전을 설치할 수 있습니다 (this firmware still needs the converter: install the legacy HUD, or update the firmware first)"
        report needs-converter "$out"; exit 1 ;;
    *)  # 0.6.4: a check that could not run is not a "needs the converter": an update goes on (a refusal would leave no add-on), a first install is refused
        report converter-check-failed "$out"
        if [ "$UPD" = 1 ]; then log "update: the converter state could not be checked (exit $rc) - not refused here"
        else log "FAIL: 변환 라이브러리 필요 여부를 확인하지 못했습니다 (could not check the converter state)"; exit 1; fi ;;
esac
# gate <function> [args]: the check; a first install is refused with the gate's words, an update logs them and goes on
gate() {
    GATE_NOTE=
    "$@" && { [ -z "$GATE_NOTE" ] || log "$GATE_NOTE"; log "gate $1: ok"; return 0; }
    [ -z "$GATE_NOTE" ] || log "$GATE_NOTE"
    if [ "$UPD" = 1 ]; then log "update: would refuse (${GATE_CAT}: ${GATE_DETAIL}) - not refused here"; return 0; fi
    [ "$GATE_DETAIL" = "${GATE_MSG}" ] || log "detail: $GATE_DETAIL"
    log "FAIL: $GATE_MSG"   # the sentence is the LAST line: NEMESIS shows it
    report "$GATE_CAT" "$GATE_DETAIL"; exit 1
}
gate gate_nemesis_version
gate gate_lp_status
gate gate_autoplay_present
gate gate_other_projection
# 4. a HUD odex whose code is in no profile (neither a stock code nor a result of ours): refused before anything is written. One rule: another port's output and the stock of a
#    firmware without a profile are both "unknown", and the text does not say which. A code that cannot be read is not judged (exit other than 11 = not refused).
# 0.5.1: legacy output of ours left in /system without the legacy package (an update that kept the patched files) is put back first, so the question below sees stock (lp-common.sh leftover_restore)
leftover_restore
# 0.6.4: the leftover restore stopped because the MAP menu does not say P (legacy-restore exit 22): a first install stops with that sentence (not as an unknown code); an update goes on
if [ "$LEFTOVER_RC" = 22 ]; then
    if [ "$UPD" = 1 ]; then log "update: the leftover restore waits for P - not refused here"
    else log "FAIL: 차가 P단이 아니어서 예전 HUD를 되돌리지 않았습니다. P단에서 다시 설치해 주세요."; exit 1; fi
fi
gate gate_hud_unknown "$PKG/tools/hud-step" 0
cache_fresh   # after a removal, or with an app left undecided: the steps run, so that their records are there (lp-common.sh)
rm -f "$STORE/na-asked" 2>/dev/null   # a new install: its own tries
rm -f "$STORE/bridge-off" "$STORE/bridge-half" 2>/dev/null   # 0.8.3 audit #3: fresh install/update starts with a clean bridge state
exit 0
