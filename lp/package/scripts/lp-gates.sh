# jmk-autoplay-hud (LivePatch build): the install refusals as questions (AGPL-3.0, see LICENSE and NOTICE.md). Sourced by scripts/preflight.sh (MAP runs it BEFORE anything is removed) and by
# scripts/preinstall.sh (NEMESIS runs it AFTER an update removed the old add-on, so there only a first install is refused on these).
# Needs R, NEMESIS_BIN and (gate_hud_unknown) the path of tools/hud-step from the caller. A gate WRITES NOTHING and logs nothing: it returns 0 (fine) or 1 and sets
#   GATE_CAT (the install report category), GATE_DETAIL (its detail), GATE_MSG (the one line the log / the popup says); GATE_NOTE is a line to log when the gate passed but could not judge.
GATE_CAT=; GATE_DETAIL=; GATE_MSG=; GATE_NOTE=; GATE_LPST=

pkg_installed() { [ -d "$R/data/nemesis/apps/$1" ] || [ -d "$R/data/nemesis/packages/$1" ]; }

# NEMESIS 1.17.1 or newer. A version that cannot be read is not judged (GATE_NOTE).
gate_nemesis_version() {
    local v vn oldifs
    GATE_NOTE=
    v=$("$NEMESIS_BIN" version 2>/dev/null); v=${v%%
*}
    vn=$v; while [ -n "$vn" ]; do case "$vn" in [0-9]*) break ;; esac; vn=${vn#?}; done; vn=${vn%%[!0-9.]*}
    oldifs=$IFS; IFS=.; set -- $vn; IFS=$oldifs
    case "$1$2" in *[!0-9]*) set -- ;; esac
    case "$3" in *[!0-9]*) set -- "$1" "$2" ;; esac
    if [ -n "$1" ] && { [ "$1" -lt 1 ] || { [ "$1" -eq 1 ] && { [ "${2:-0}" -lt 17 ] || { [ "${2:-0}" -eq 17 ] && [ "${3:-0}" -lt 1 ]; }; }; }; }; then
        GATE_CAT=nemesis-too-old; GATE_DETAIL=$v; GATE_MSG="NEMESIS $v is older than 1.17.1 (NEMESIS 1.17.1 이상이 필요합니다)"; return 1
    fi
    [ -n "$1" ] || GATE_NOTE="NEMESIS version not readable ($v): not refused by version"
    return 0
}

# the LivePatch wrapper active and safe mode off (`nemesis livepatch status`; a key it does not print is not judged)
gate_lp_status() {
    local st hd
    st=$("$NEMESIS_BIN" livepatch status 2>/dev/null); GATE_LPST=$st
    # one line in the detail: the first line of the status (wrapper= safe=)
    hd=${st%%
*}
    case "$st" in *wrapper=0*) GATE_CAT=lp-wrapper-off; GATE_DETAIL=$hd; GATE_MSG="the NEMESIS LivePatch wrapper is not active"; return 1 ;; esac
    case "$st" in *safe=1*) GATE_CAT=lp-safe-on; GATE_DETAIL=$hd; GATE_MSG="NEMESIS LivePatch safe mode is on: turn it off and reboot first"; return 1 ;; esac
    return 0
}

gate_autoplay_present() {
    pkg_installed jmk-autoplay && return 0
    GATE_CAT=preinstall-no-autoplay; GATE_DETAIL="jmk-autoplay is not installed"; GATE_MSG="JMK Wireless AutoPlay(jmk-autoplay)를 먼저 설치하세요 (install jmk-autoplay first)"; return 1
}

# Another phone-projection package: EXACT ids only, the same list as Wireless AutoPlay's LivePatch line (LP_CONFLICTS; no refusal by the look of a name).
# NEMESIS's own projection.carplay-aa / projection.turn-by-turn / projection.wifi-recovery (the split of enhanced.projection 3.x) are not named: a second owner of a file is NEMESIS's refusal.
CONFLICT_IDS=" danpung enhanced.projection wireless.carplay.aa wireless.projection korea.projection hmgapi.wireless-carplay-aa wireless.cp.aa.neev.kor "
gate_other_projection() {
    local d id
    for d in "$R"/data/nemesis/apps/* "$R"/data/nemesis/packages/*; do
        [ -d "$d" ] || continue
        id=${d##*/}
        case "$CONFLICT_IDS" in *" $id "*)
            GATE_CAT=preinstall-other-projection; GATE_DETAIL=$id
            GATE_MSG="another phone-projection package is installed: $id. Uninstall it and reboot first (다른 프로젝션 프로그램이 설치되어 있습니다)"; return 1 ;;
        esac
    done
    return 0
}

# A HUD odex whose code is in no profile: `hud-step unknown` (hud-ask's answer: 0 "unknown=none", 11 "app=<App> code=<8 hex>", 1 = no answer).
#   gate_hud_unknown <path of tools/hud-step> <strict>   strict=1 (the preflight): no answer from hud-ask is a refusal too (hud-step would refuse the same way after the removal: exit 26)
#   strict=0 (preinstall): only exit 11 refuses, a code that cannot be read is not judged.   No tool in the package: not judged.
gate_hud_unknown() {
    local hs=$1 strict=$2 out rc
    GATE_NOTE=
    [ -f "$hs" ] || { GATE_NOTE="unknown-code check: tools/hud-step not in the package, not judged"; return 0; }
    case "$hs" in /*) ;; *) hs=$(pwd)/${hs#./} ;; esac
    out=$(sh "$hs" unknown 2>&1); rc=$?
    out=${out##*
}
    GATE_NOTE="unknown-code check: $out (exit $rc)"
    if [ "$rc" = 11 ]; then
        GATE_CAT=hud-unknown-code; GATE_DETAIL=$out; GATE_MSG="확인되지 않은 시스템 파일이 있어 설치하지 않았습니다 ($out)"; return 1
    fi
    if [ "$strict" = 1 ] && [ "$rc" != 0 ]; then
        GATE_CAT=hud-ask-failed; GATE_DETAIL="AutoPlay did not answer hud-ask: $out (exit $rc)"
        GATE_MSG="Wireless AutoPlay가 응답하지 않아 설치를 멈췄습니다. 재부팅 뒤 다시 시도하고, 계속되면 설정 › 업데이트의 '기록 보내기'를 눌러 주세요."; return 1
    fi
    return 0
}
