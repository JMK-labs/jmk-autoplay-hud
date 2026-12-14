# jmk-autoplay-hud (LivePatch build): the settings bridge, from the JMK MAP menu's config to the persist.leafia.* switches the patched apps read (AGPL-3.0, see LICENSE and NOTICE.md).
# Sourced after lp-common.sh. The profile's knob keys (hud-ask `profile` answer, `knobs=`) say which keys its builds really read; a key without a switch is ignored.
CONF=$R/data/local/tmp/$ID/config      # written by the menu's daemon (key=value)
knob_props() {
    case "$1" in
        log) echo "persist.leafia.log persist.leafia.lane.log" ;;   # Leafia writes both for its "log" key
        lane_dist) echo persist.leafia.lane.dist ;;
        cp_lanes) echo persist.leafia.cp.lanes ;;                   # the bridge Iap2ServerApp: ask CarPlay for lanes
        cp_keepbt) echo persist.leafia.cp.keepbt ;;                 # the bridge HKMC_DiPO: wireless CarPlay keeps the phone's Bluetooth
        ar_dist) echo persist.gen5w.hud.ar.dist ;;                    # 0.3.4: the near-turn window (Near.window), fixed
        ar_speed) echo persist.gen5w.hud.ar.speed ;;                  #        1 = the window follows the speed
        ar_low_kmh) echo persist.gen5w.hud.ar.low.kmh ;;
        ar_low_m) echo persist.gen5w.hud.ar.low.m ;;
        ar_high_kmh) echo persist.gen5w.hud.ar.high.kmh ;;
        ar_high_m) echo persist.gen5w.hud.ar.high.m ;;
        turn_word) echo persist.gen5w.hud.word.on ;;                   # 0.3.9: the maneuver word before the cluster road name (Word), 1 = on, default off
        *) return 1 ;;
    esac
}
knob_digits() {   # knob_digits <value>: the value when it is a whole number of up to four digits, else nothing (the add-on takes nothing as its default and checks the range itself)
    case "$1" in ''|*[!0-9]*) return 0 ;; esac
    [ ${#1} -le 4 ] && echo "$1"
    return 0
}
knob_value() {   # knob_value <key> <config value>: the switch value; anything but a valid value gives the default (the ar_ ones: nothing, the add-on's own default)
    case "$1" in
        log) case "$2" in 0) echo 0 ;; *) echo 1 ;; esac ;;
        lane_dist) case "$2" in 0) echo off ;; *) echo label ;; esac ;;
        cp_lanes) case "$2" in 0) echo 0 ;; *) echo 1 ;; esac ;;
        cp_keepbt) case "$2" in 1) echo 1 ;; *) echo 0 ;; esac ;;   # 0.3.10: off unless the menu wrote 1 (a missing key is off: the stock behaviour)
        ar_dist) knob_digits "$2" ;;
        ar_speed) case "$2" in 1) echo 1 ;; *) echo 0 ;; esac ;;
        ar_low_kmh) knob_digits "$2" ;;
        ar_low_m) knob_digits "$2" ;;
        ar_high_kmh) knob_digits "$2" ;;
        ar_high_m) knob_digits "$2" ;;
        turn_word) case "$2" in 1) echo 1 ;; *) echo 0 ;; esac ;;
        *) return 1 ;;
    esac
}
LEAFIA_OTHER_PROPS="persist.leafia.lane.src persist.leafia.lane.hl persist.leafia.lane.mode persist.leafia.lane.gauge persist.leafia.lane.dim persist.leafia.lane.gate persist.leafia.turn.split persist.leafia.tbt.standard persist.leafia.owner.r4bridge persist.leafia.delete.aa"
# 0.6.5: the server's per-car flags for Leafia's primary step (Out.aaPrimary), the menu writes them (MAP Flags: name=1|0); a test car's own file first.
# hud_aastep=0 -> persist.gen5w.hud.aastep.off=1 (Leafia's own answer always); hud_aastep36=0 -> persist.gen5w.hud.aastep.n36=1 (not for a straight first step).
# A missing flag or 1: the property empty (on). This service is the only writer of the two.
FLAGS=$R/data/nemesis/jmk-updates/flags
FLAGS_OVERRIDE=$R/data/nemesis/$ID/flags-override
STEP_PROPS="persist.gen5w.hud.aastep.off persist.gen5w.hud.aastep.n36 persist.gen5w.hud.aablank.off persist.gen5w.hud.aablank.ms persist.gen5w.hud.rulec.off"   # next batch: hud_aablank=0 -> aablank.off=1 (Release keeps the passed turn instead of blanking it: rel=would)
# 0.6.9: rule C's passed series (Out, h40 oPassed + waitHits fixed) is ON by default; hud_rulec=0 sets rulec.off=1 as remote kill-switch (<=31B KitKat prop name limit).
flag_get() {   # flag_get <name>: 1 / 0 from the test car's file, else the menu's file, else nothing
    local f l
    for f in "$FLAGS_OVERRIDE" "$FLAGS"; do
        [ -f "$f" ] || continue
        while IFS= read -r l || [ -n "$l" ]; do case "$l" in "$1=1") echo 1; return 0 ;; "$1=0") echo 0; return 0 ;; esac; done < "$f"
    done
    return 0
}
# next batch: the blank's wait (Release, why=nostep) from boolean flags (the flags file carries only name=1|0): the first one on wins,
# hud_aablank_wait0 -> 0, hud_aablank_wait500 -> 500, hud_aablank_wait2000 -> 2000, hud_aablank_wait3000 -> 3000; none -> the property empty (Out's own 1000 ms)
blank_ms() {   # review: decided per file, the test car's own file first (as flag_get), then the menu's; in one file the first preset on wins
    local f w l
    for f in "$FLAGS_OVERRIDE" "$FLAGS"; do
        [ -f "$f" ] || continue
        for w in 0 500 2000 3000; do
            while IFS= read -r l || [ -n "$l" ]; do [ "$l" = "hud_aablank_wait$w=1" ] && { echo $w; return 0; }; done < "$f"
        done
    done
    return 0
}
prop_clear() {   # KitKat setprop "" leaves an empty /data/property/<name> file behind for persist.*: remove it too
    setprop "$1" "" || return 1
    case "$1" in persist.*) rm -f "$R/data/property/$1" 2>/dev/null ;; esac
    return 0
}
# 0.6.10 (h43): 10 core remote switches bridged from FLAGS_OVERRIDE / FLAGS (all <= 29B KitKat prop name limit).
# Default-ON kill-switches (=0 sets *.off=1; absent or =1 clears): hud_dipo_fb, hud_dipo_c4, hud_dipo_ur, hud_dipo_au, hud_owner, hud_restore, hud_aastop, hud_wver.
# Opt-in switches (default OFF; =1 sets *.on=1; absent or =0 clears): hud_f2nul, hud_rfcomm.
H41_FLAG_PROPS="persist.gen5w.hud.dipo.fb.off persist.gen5w.hud.dipo.c4.off persist.gen5w.hud.dipo.ur.off persist.gen5w.hud.dipo.au.off persist.gen5w.hud.f2nul.on persist.gen5w.hud.owner.off persist.gen5w.hud.restore.off persist.gen5w.hud.aastop.off persist.gen5w.hud.rfcomm.on persist.gen5w.hud.wver.off"
step_flags() {   # the properties from the flags (only when they differ); the changed ones are added to $changed
    local p want
    for p in $STEP_PROPS $H41_FLAG_PROPS; do
        case "$p" in
            *.rulec.off)   want=$( [ "$(flag_get hud_rulec)" = 0 ] && echo 1 ) ;;
            *.aablank.ms)  want=$(blank_ms) ;;
            *.aablank.off) want=$( [ "$(flag_get hud_aablank)" = 0 ] && echo 1 ) ;;
            *.aastep.off)  want=$( [ "$(flag_get hud_aastep)" = 0 ] && echo 1 ) ;;
            *.aastep.n36)  want=$( [ "$(flag_get hud_aastep36)" = 0 ] && echo 1 ) ;;
            *.dipo.fb.off) want=$( [ "$(flag_get hud_dipo_fb)" = 0 ] && echo 1 ) ;;
            *.dipo.c4.off) want=$( [ "$(flag_get hud_dipo_c4)" = 0 ] && echo 1 ) ;;
            *.dipo.ur.off) want=$( [ "$(flag_get hud_dipo_ur)" = 0 ] && echo 1 ) ;;
            *.dipo.au.off) want=$( [ "$(flag_get hud_dipo_au)" = 0 ] && echo 1 ) ;;
            *.f2nul.on)    want=$( [ "$(flag_get hud_f2nul)" = 1 ] && echo 1 ) ;;
            *.owner.off)   want=$( [ "$(flag_get hud_owner)" = 0 ] && echo 1 ) ;;
            *.restore.off) want=$( [ "$(flag_get hud_restore)" = 0 ] && echo 1 ) ;;
            *.aastop.off)  want=$( [ "$(flag_get hud_aastop)" = 0 ] && echo 1 ) ;;
            *.rfcomm.on)   want=$( [ "$(flag_get hud_rfcomm)" = 1 ] && echo 1 ) ;;
            *.wver.off)    want=$( [ "$(flag_get hud_wver)" = 0 ] && echo 1 ) ;;
            *) continue ;;
        esac
        if [ -z "$want" ]; then
            [ -n "$(getprop "$p")" ] || [ -f "$R/data/property/$p" ] || continue
            prop_clear "$p" && changed="$changed $p=(cleared)"
        else
            [ "$(getprop "$p")" = "$want" ] && continue
            setprop "$p" "$want" && changed="$changed $p=$want"
        fi
    done
}
# 0.6.10 (h43): per-feature kill-switches and opt-in switches (all <= 31B KitKat prop name limit).
# The 10 core switches in H41_FLAG_PROPS are managed by step_flags(); the remaining local switches are not cleared by apply_config;
# all H41_PROPS (including legacy persist.gen5w.hud.rfcomm.off) are cleared on a real uninstall in leafia_props_clear.
H41_PROPS="persist.gen5w.hud.distkm.off persist.gen5w.hud.usbe0.off persist.gen5w.hud.nwdpi.off persist.gen5w.hud.aac.off persist.gen5w.hud.rfcomm.off persist.gen5w.hud.callkey.off persist.gen5w.hud.cpturn.off persist.gen5w.hud.cpjunc.off persist.gen5w.hud.junc.off persist.gen5w.hud.cpdist.off $H41_FLAG_PROPS"
LEAFIA_PROPS="persist.leafia.log persist.leafia.lane.log persist.leafia.lane.dist persist.leafia.cp.lanes persist.leafia.cp.keepbt persist.gen5w.hud.ar.dist persist.gen5w.hud.ar.speed persist.gen5w.hud.ar.low.kmh persist.gen5w.hud.ar.low.m persist.gen5w.hud.ar.high.kmh persist.gen5w.hud.ar.high.m persist.gen5w.hud.word.on $LEAFIA_OTHER_PROPS $STEP_PROPS $H41_PROPS"
conf_get() {
    local l
    [ -f "$CONF" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in "$1="*) echo "${l#*=}"; return 0 ;; esac; done < "$CONF"
    return 1
}
# knob_keys: the keys this unit's profile says its builds really read (Wireless AutoPlay's answer `knobs=`, kept in KNOB_KEYS by lp-status.sh decide: the table lives there, not in this package)
KNOB_KEYS=
knob_keys() { echo $KNOB_KEYS; }
CONF_SIG=
apply_config() {   # apply_config <profile> [force] (the keys are KNOB_KEYS): when the config changed (or force), each knob's switch set to its value (only when it differs)
    local sig= l k want p f changed=
    if [ -f "$CONF" ]; then while IFS= read -r l || [ -n "$l" ]; do sig="$sig|$l"; done < "$CONF"; else sig=none; fi
    for f in "$FLAGS_OVERRIDE" "$FLAGS"; do [ -f "$f" ] && while IFS= read -r l || [ -n "$l" ]; do case "$l" in hud_aastep*|hud_aablank*|hud_rulec*|hud_dipo_fb*|hud_dipo_c4*|hud_dipo_ur*|hud_dipo_au*|hud_f2nul*|hud_owner*|hud_restore*|hud_aastop*|hud_rfcomm*|hud_wver*) sig="$sig|$f:$l" ;; esac; done < "$f"; done   # the flags too
    [ "$2" = force ] || [ "$sig" != "$CONF_SIG" ] || return 0
    CONF_SIG=$sig
    for k in $(knob_keys "$1"); do
        want=$(knob_value "$k" "$(conf_get "$k")") || continue
        for p in $(knob_props "$k"); do
            if [ -z "$want" ]; then
                [ -n "$(getprop "$p")" ] || [ -f "$R/data/property/$p" ] || continue
                prop_clear "$p" && changed="$changed $p=(cleared)"
            else
                [ "$(getprop "$p")" = "$want" ] && continue
                setprop "$p" "$want" && changed="$changed $p=$want"
            fi
        done
    done
    for p in $LEAFIA_OTHER_PROPS; do
        [ -n "$(getprop "$p")" ] || [ -f "$R/data/property/$p" ] || continue
        prop_clear "$p" && changed="$changed $p=(cleared)"
    done
    step_flags
    [ -n "$changed" ] && log "settings:$changed"
    return 0
}
leafia_props_clear() {   # a real uninstall leaves no switch or /data/property/ file behind
    local p
    for p in $LEAFIA_PROPS $STALE_PROPS; do
        if [ -n "$(getprop "$p")" ] || [ -f "$R/data/property/$p" ]; then prop_clear "$p"; fi
    done
    return 0
}
