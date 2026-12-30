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
        turn_word) echo persist.gen5w.hud.word.on ;;                   # 1.0.4 (161042): always ON unless server kill-switch hud_turn_word is off (flag_is_off)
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
        ar_dist) knob_digits "$2" | grep . || param_range hud_ar_dist 50 1000 || true ;;
        ar_speed) case "$2" in 1) echo 1 ;; *) echo 0 ;; esac ;;
        ar_low_kmh) knob_digits "$2" | grep . || param_range hud_ar_low_kmh 10 120 || true ;;
        ar_low_m) knob_digits "$2" | grep . || param_range hud_ar_low_m 30 1000 || true ;;
        ar_high_kmh) knob_digits "$2" | grep . || param_range hud_ar_high_kmh 20 180 || true ;;
        ar_high_m) knob_digits "$2" | grep . || param_range hud_ar_high_m 50 1500 || true ;;
        turn_word) if flag_is_off hud_turn_word; then echo 0; else echo 1; fi ;;
        *) return 1 ;;
    esac
}
LEAFIA_OTHER_PROPS="persist.leafia.lane.src persist.leafia.lane.hl persist.leafia.lane.mode persist.leafia.lane.gauge persist.leafia.lane.dim persist.leafia.lane.gate persist.leafia.turn.split persist.leafia.tbt.standard persist.leafia.owner.r4bridge persist.leafia.delete.aa"
# 0.6.5: the server's per-car flags for Leafia's primary step (Out.aaPrimary), the menu writes them (MAP Flags: name=1|0); a test car's own file first.
# hud_aastep=0 -> persist.gen5w.hud.aastep.off=1 (Leafia's own answer always); hud_aastep36=0 -> persist.gen5w.hud.aastep.n36=1 (not for a straight first step).
# A missing flag or 1: the property empty (on). This service is the only writer of the two.
FLAGS=$R/data/nemesis/jmk-updates/flags
FLAGS_OVERRIDE=$R/data/nemesis/$ID/flags-override
PARAMS=$R/data/nemesis/jmk-updates/params
PARAMS_OVERRIDE=$R/data/nemesis/$ID/params-override
STEP_PROPS="persist.gen5w.hud.aastep.off persist.gen5w.hud.aastep.n36 persist.gen5w.hud.aablank.off persist.gen5w.hud.aablank.ms persist.gen5w.hud.rulec.off"   # 0.6.7: hud_aablank=0 -> aablank.off=1 (Release keeps the passed turn instead of blanking it: rel=would)
# 0.6.9: rule C's passed series (Out, h40 oPassed + waitHits fixed) is ON by default; hud_rulec=0 sets rulec.off=1 as remote kill-switch (<=31B KitKat prop name limit).
flag_get() {   # flag_get <name>: 1 / 0 from the test car's file, else the menu's file, else nothing
    local f l
    for f in "$FLAGS_OVERRIDE" "$FLAGS"; do
        [ -f "$f" ] || continue
        while IFS= read -r l || [ -n "$l" ]; do case "$l" in "$1=1") echo 1; return 0 ;; "$1=0") echo 0; return 0 ;; esac; done < "$f"
    done
    return 0
}
# 0.8.3 (MAP >= 3.9.2 Params; audit #9): server-tuned parameter lookup (params-override first, then signed WORK/params); empty when absent.
# Stale guard: if MAP was downgraded from 3.9.2 to <= 3.9.1, WORK/flags advances to a newer seq while WORK/params stays frozen.
# Compare line-1 seq= of WORK/params against WORK/flags; ignore WORK/params when pseq < fseq (params-override is always honored).
PARAMS_STALE_LOGGED=
seq_of() {
    local l
    [ -f "$1" ] || return 1
    IFS= read -r l < "$1" 2>/dev/null || return 1
    case "$l" in *"seq="[0-9]*) l=${l#*seq=}; l=${l%%[!0-9]*}; [ -n "$l" ] && { echo "$l"; return 0; } ;; esac
    return 1
}
params_fresh() {
    local fseq pseq
    [ -f "$PARAMS" ] || return 1
    fseq=$(seq_of "$FLAGS") || return 0   # no flags seq -> cannot prove params is stale
    pseq=$(seq_of "$PARAMS") || {
        [ "$PARAMS_STALE_LOGGED" = "noseq:$fseq" ] || { PARAMS_STALE_LOGGED="noseq:$fseq"; log "settings: ignoring $PARAMS (missing seq header while flags seq=$fseq)"; }
        return 1
    }
    if [ "$pseq" -lt "$fseq" ] 2>/dev/null; then
        [ "$PARAMS_STALE_LOGGED" = "$pseq:$fseq" ] || { PARAMS_STALE_LOGGED="$pseq:$fseq"; log "settings: ignoring stale $PARAMS (seq=$pseq < flags seq=$fseq; MAP downgraded?)"; }
        return 1
    fi
    return 0
}
param_get() {
    local f l v
    for f in "$PARAMS_OVERRIDE" "$PARAMS"; do
        [ -f "$f" ] || continue
        if [ "$f" = "$PARAMS" ] && ! params_fresh > /dev/null; then continue; fi   # audit D-10: its log line is no value
        while IFS= read -r l || [ -n "$l" ]; do
            case "$l" in
                "$1="*) v=${l#*=}; [ -n "$v" ] && echo "$v"; return 0 ;;
            esac
        done < "$f"
    done
    return 0
}
param_range() {
    local v
    v=$(param_get "$1")
    case "$v" in ''|*[!0-9]*) return 1 ;; esac
    [ ${#v} -le 5 ] && [ "$v" -ge "$2" ] && [ "$v" -le "$3" ] || return 1
    echo "$v"
    return 0
}
param_digits() {
    param_range "$1" 1 5000
}
semi_cfg() {
    local v
    v=$(param_get "$1")
    case "$v" in ''|*[!0-9\;]*) return 0 ;; esac
    [ ${#v} -le 80 ] && echo "$v"
    return 0
}
slv2_cfg() { semi_cfg hud_slv2_cfg; }
# next batch: flag_is_off <name>, the one reader of the switches that ship ON (no value = on; 0 or any damage of the flags file = off): tools/flag-off.sh. Without that file: off.
if [ -f "$PKG/tools/flag-off.sh" ]; then . "$PKG/tools/flag-off.sh"; else flag_is_off() { return 0; }; fi
# params_strict <file> <name>: the name's value (nothing: not named), 1 = the file is damaged. As strict as flag_is_off (tools/flag-off.sh), for the params file MAP writes: no readable plain
# file, an empty one, the menu's without its first line "# jmk params seq=<digits>", a line that is not name=value (MAP Params: a-z0-9_, then 1..80 of 0-9A-Za-z_;.-) or a comment, a
# last line without its end. params-override is written by hand: no first line asked.
params_strict() {
    local f=$1 n=$2 l h= v= k
    [ -f "$f" ] && [ -r "$f" ] && [ -s "$f" ] || return 1
    case "$f" in */params-override) h=1 ;; esac
    l=
    while IFS= read -r l; do
        if [ -z "$h" ]; then
            h=${l#"# jmk params seq="}
            [ "$h" != "$l" ] || return 1
            case "$h" in ''|*[!0-9]*) return 1 ;; esac
            continue
        fi
        case "$l" in '#'*) continue ;; =*|*=|*=*=*|*[!a-zA-Z0-9_=\;.-]*) return 1 ;; *=*) ;; *) return 1 ;; esac
        k=${l%%=*}
        case "$k" in *[!a-z0-9_]*) return 1 ;; esac
        [ $((${#l} - ${#k})) -le 81 ] || return 1
        [ "$k" != "$n" ] || [ -n "$v" ] || v=${l#*=}
    done < "$f"
    [ -n "$h" ] && [ -z "$l" ] || return 1
    [ -z "$v" ] || echo "$v"
    return 0
}
# next batch 6y.7: persist.gen5w.hud.slhold ("metres;seconds": the stock lanes stay until the phone's turn is passed, StockHold). Nothing said -> empty = StockHold's own 50;5.
# "0;0" = off: the flag hud_slhold=0 (also for a MAP before 3.9.2, which has no params), any damage of the flags or a params file, or a value that is not "digits;digits".
# Otherwise the param as it is (StockHold checks the range; out of it = off). A menu's file older than its flags (params_fresh) says nothing, but damaged it is off as well.
slhold_cfg() {
    local f v
    if flag_is_off hud_slhold; then echo "0;0"; return 0; fi
    for f in "$PARAMS_OVERRIDE" "$PARAMS"; do
        [ -e "$f" ] || continue
        v=$(params_strict "$f" hud_slhold) || { echo "0;0"; return 0; }
        [ -n "$v" ] || continue
        if [ "$f" = "$PARAMS" ] && ! params_fresh > /dev/null; then continue; fi   # its log line goes to the file; its echo is not our answer
        case "$v" in *[!0-9\;]*|*\;*\;*|\;*|*\;) v="0;0" ;; *\;*) [ ${#v} -le 7 ] || v="0;0" ;; *) v="0;0" ;; esac
        echo "$v"
        return 0
    done
    return 0
}
# 0.7.1: the blank's wait (Release, why=nostep) from boolean flags (the flags file carries only name=1|0): the first one on wins,
# hud_aablank_wait0 -> 0, hud_aablank_wait500 -> 500, hud_aablank_wait2000 -> 2000, hud_aablank_wait3000 -> 3000; none -> the property empty (Out's own 1000 ms)
# flag_first <name:value>...: per file, the test car's own file first (as flag_get): in one file the first name=1 in the order given gives its value. A file
# that names any of them, =0 or =1, decides (none on there = empty), as in flag_get, where a =0 decides: the test car's hud_ring8=0 is not passed over to the menu's hud_ring8=1.
flag_first() {
    local f w l d
    for f in "$FLAGS_OVERRIDE" "$FLAGS"; do
        [ -f "$f" ] || continue
        d=
        for w in "$@"; do
            while IFS= read -r l || [ -n "$l" ]; do case "$l" in "${w%:*}=1") echo "${w#*:}"; return 0 ;; "${w%:*}=0") d=1 ;; esac; done < "$f"
        done
        [ -z "$d" ] || return 0
    done
    return 0
}
blank_ms() { param_range hud_blank_ms 0 5000 || flag_first hud_aablank_wait0:0 hud_aablank_wait500:500 hud_aablank_wait2000:2000 hud_aablank_wait3000:3000; }   # review: decided per file (flag_first); 0.8.4: hud_blank_ms param overrides flags
# 0.7.1 #8 (candidates for one reporting car, judged from the Turn snapshot and a photo): the roundabout near encoding from boolean flags, per file as blank_ms
# (the test car's own file first): hud_ring8 -> 1 (a: the exit bit), hud_ring8b -> 2 (b: the exit icon), hud_ring8c -> 3 (c: side-street 0xffff); in one file the first on in
# that order wins; none -> the property empty (off: the near frame as before). TurnsOut.cpNearOut / Turns.ring8.
ring8_mode() { flag_first hud_ring8:1 hud_ring8b:2 hud_ring8c:3; }
# 0.8.0 6y.4: the recommended lane's "near", metres, from boolean flags as blank_ms (per file, flag_first, the first on in the
# order given): between two turns hud_slnear200 / 300 / 400 / 700 / 1000 -> persist.gen5w.hud.slnear (none: StockLanes' 500); when the turn now or the next is an
# expressway exit or a fork hud_slnearx500 / 700 / 1500 / 2000 -> persist.gen5w.hud.slnearx (none: 1000). A value not 1..5000 counts as the default there.
slnear_m() { param_digits hud_slnear || flag_first hud_slnear200:200 hud_slnear300:300 hud_slnear400:400 hud_slnear700:700 hud_slnear1000:1000; }
slnearx_m() { param_digits hud_slnearx || flag_first hud_slnearx500:500 hud_slnearx700:700 hud_slnearx1500:1500 hud_slnearx2000:2000; }
# 0.8.1 6y.4: "far", metres from the turn now, beyond which the recommended lane is the turn side's straight lane (가설; the rule without the engine v2, hud_slv2=0): in town the server's signed
# param hud_slfar -> persist.gen5w.hud.slfar (none: StockLanes' 300); for an expressway exit or a fork hud_slfarx -> persist.gen5w.hud.slfarx (none: 1000). A value not 1..5000 counts as the
# default there. 0.8.5: the nine flags hud_slfar150..1000 / hud_slfarx500..2000 are not read any more: no server list ever had them, the param says any distance.
slfar_m() { param_digits hud_slfar; }
slfarx_m() { param_digits hud_slfarx; }
# 0.8.1 6y.4: the stock lane section's own distance against the phone's turn metres, as slfar (가설): the same junction within
# hud_sldsame20 / 30 / 50 / 60 -> persist.gen5w.hud.sldsame (none: StockLanes' 40), the junction before beyond hud_sldpass50 / 60 / 80 / 100 / 150 -> sldpass
# (none: 70), the slack at 1 km or more hud_sldkm100 / 200 / 300 -> sldkm (none: 150). hud_sldist=0 -> persist.gen5w.hud.sldist.off=1 (the 0.8.1 rule alone).
# Several on in one file: the most careful one, by the order below (flag_first): same the smallest, pass the largest, km the largest (fewer straight lanes
# picked, more room for a distance error; nearer to the switch off). same >= pass (e.g. 60 with 50): StockLanes takes both defaults.
sldsame_m() { param_digits hud_sldsame || flag_first hud_sldsame20:20 hud_sldsame30:30 hud_sldsame50:50 hud_sldsame60:60; }
sldpass_m() { param_digits hud_sldpass || flag_first hud_sldpass150:150 hud_sldpass100:100 hud_sldpass80:80 hud_sldpass60:60 hud_sldpass50:50; }
sldkm_m() { param_digits hud_sldkm || flag_first hud_sldkm300:300 hud_sldkm200:200 hud_sldkm100:100; }
prop_clear() {   # KitKat setprop "" leaves an empty /data/property/<name> file behind for persist.*: remove it too
    setprop "$1" "" || return 1
    case "$1" in persist.*) rm -f "$R/data/property/$1" 2>/dev/null ;; esac
    return 0
}
# 0.6.10 (h43): the core remote switches bridged from FLAGS_OVERRIDE / FLAGS (all <= 29B KitKat prop name limit).
# Default-ON kill-switches (=0 sets *.off=1; absent or =1 clears): hud_dipo_fb, hud_dipo_c4, hud_dipo_ur, hud_dipo_au, hud_owner, hud_restore, hud_aastop, hud_wver, hud_callkey, hud_aac,
# hud_aaready (AaReady: the guard of the stock crash of a wireless Android Auto reconnect, PROCESS-FLOWS 6z.1; a damaged flags file = off too, flag_is_off).
# Opt-in switches (default OFF; =1 sets *.on=1; absent or =0 clears): hud_f2nul, hud_rfcomm.
H41_FLAG_PROPS="persist.gen5w.hud.dipo.fb.off persist.gen5w.hud.dipo.c4.off persist.gen5w.hud.dipo.ur.off persist.gen5w.hud.dipo.au.off persist.gen5w.hud.f2nul.on persist.gen5w.hud.owner.off persist.gen5w.hud.restore.off persist.gen5w.hud.aastop.off persist.gen5w.hud.rfcomm.on persist.gen5w.hud.wver.off persist.gen5w.hud.callkey.off persist.gen5w.hud.aac.off persist.gen5w.hud.aaready.off"
# 0.7.1: two more default-ON kill-switches (=0 sets *.off=1; absent or =1 clears): hud_grade (#47 the facility near pair, TurnsOut), hud_cpring (types 0 / 3 / 47..50 at a
# roundabout junction: the roundabout far picture of 0 / 3 (TurnsOut) and the near layout (CpTurn)). Both <= 28 B.
# 0.7.1 Wave 2: hud_toll (default ON kill-switch: the toll booth picture 178, Facility) and hud_rarea (opt-in, default OFF: the rest-area picture 183, whose exact artwork
# is not confirmed on a car). Both pictures are also under the user's word switch (turn_word), as the overpass / underpass pictures are.
# hud_short (opt-in, default OFF until the rule is settled: a road name longer than one HUD line is shortened, Word.shorten).
# 0.7.1 late: hud_cpd0 (opt-in, default OFF: the previous maneuver's distance is held off a new CarPlay list[0] index, Near).
# 0.7.1 late: hud_reclr (opt-in, default OFF: a CarPlay route in state 3 / 5 (calculating) gets the far icon 8 and no near layout, TurnsOut).
# 0.7.1 late: hud_kpdist (opt-in, default OFF: a CarPlay kp-fallback picture without a near layout gives HudList the phone's distance of the update, TurnsOut).
# hud_v040facts (opt-in, default OFF: LeafiaCpStandard reads the CarPlay maneuver through the stock accessors, CpFields; on the V040 DiPO that turns its CarPlay table rule,
#   near layouts and cp-turn / cp-desc lines on; on V039 the same values; not seen on a car).
# hud_aafac (opt-in, default OFF: the facility pictures of Facility on Android Auto too, Word.aaFacilityIcon / TurnsOut.aaFar; not seen on a car).
# hud_f2ka (opt-in, default OFF: the HUD list frame 0xF2 is sent again at most every 2.5 s while it is shown, HudList; what the HUD does with a repeated frame is not seen on a car).
# hud_slot3 (opt-in, default OFF: the HUD list frame 0xF2 carries the third picture in byte 4 with count 3, HudList; no stock source writes either, so what a HUD draws is unknown).
# hud_dist2 (opt-in, default OFF: the HUD distance frame 0x2C carries the next maneuver's metres as point 2, HudList; what a HUD draws there is unknown).
# 0.7.1 late: hud_relhud (opt-in, default OFF: Release's clear leaves the stock HUD frame record as the stock blank does, so the next same-type frame is not held, Release).
# 0.7.1 late: hud_rgtrace (default ON kill switch: hud_rgtrace=0 turns the CarPlay route guidance trace off, Resub / RawLanes; the cp-rg log lines only).
# 0.7.1 late: hud_lfrpl (default ON kill switch: hud_lfrpl=0 -> lfrpl.off=1; Out.aaSeenTurn stops reading Leafia's REPLAY mark, the 100 ms rule only; aastep-sum / aafp counts only).
# hud_side (opt-in, default OFF: the CarPlay near frame's side-street bits from the junction element angles, TurnsOut.sideOut; the bit layout is a hypothesis, no photo).
# hud_sstrace (default ON kill switch: hud_sstrace=0 turns off the read-only trace of the stock navigation's own cluster turn frame, NaviTbtTrace; log lines only).
# hud_aape14 (opt-in, default OFF: the CarPlay PE14 junction picture rule on Android Auto from the lane frames GPM sends, TurnsOut.aaJunction; no AA drive has sent lanes yet).
T071_FLAG_PROPS="persist.gen5w.hud.ev.off persist.gen5w.hud.aapair.off persist.gen5w.hud.aaarr.off persist.gen5w.hud.cplanes.off persist.gen5w.hud.cpwait.off persist.gen5w.hud.ringdir.off persist.gen5w.hud.slpaint.off persist.gen5w.hud.slagain.off persist.gen5w.hud.slagain.cfg persist.gen5w.hud.rslip.off persist.gen5w.hud.slrslip.m persist.gen5w.hud.effchk.off persist.gen5w.hud.grade.off persist.gen5w.hud.cpring.off persist.gen5w.hud.toll.off persist.gen5w.hud.rarea.on persist.gen5w.hud.short.on persist.gen5w.hud.cpd0.on persist.gen5w.hud.reclr.on persist.gen5w.hud.kpdist.on persist.gen5w.hud.aafac.on persist.gen5w.hud.ring8.on persist.gen5w.hud.f2ka.on persist.gen5w.hud.slot3.on persist.gen5w.hud.dist2.on persist.gen5w.hud.relhud.on persist.gen5w.hud.rgtrace.off persist.gen5w.hud.lfrpl.off persist.gen5w.hud.side.on persist.gen5w.hud.sstrace.off persist.gen5w.hud.aape14.on persist.gen5w.hud.v040facts.on persist.gen5w.hud.slnear persist.gen5w.hud.slnearx persist.gen5w.hud.slfar persist.gen5w.hud.slfarx persist.gen5w.hud.sldist.off persist.gen5w.hud.sldsame persist.gen5w.hud.sldpass persist.gen5w.hud.sldkm persist.gen5w.hud.slsh.on persist.gen5w.hud.slsh.log persist.gen5w.hud.slv2.on persist.gen5w.hud.slv2.grey persist.gen5w.hud.slv2.cfg persist.gen5w.hud.slv2.ext persist.gen5w.hud.rulec.cfg persist.gen5w.hud.near.cfg persist.gen5w.hud.turn.cfg persist.gen5w.hud.kkblue.off persist.gen5w.hud.slhold persist.gen5w.hud.slh.cfg persist.gen5w.hud.slht.cfg persist.gen5w.hud.slhturn.off persist.gen5w.hud.ldist.off persist.gen5w.hud.ldist.cfg persist.gen5w.hud.cpsw.off persist.gen5w.hud.cpscl.off persist.gen5w.hud.fplay.off persist.gen5w.hud.starp.off persist.gen5w.hud.aanav.on persist.gen5w.hud.resub.ms persist.gen5w.hud.gbtr.off"
# hud_ev (default ON, PROCESS-FLOWS 6z.6): a process, a NEMESIS job or a guidance is over when it is over, not when it is old (Alive, NaviPri, PhoneGate, MainOwner, NaviBar; the scripts ask
# ev_on, lp-common.sh); hud_ev=0 or an unreadable flags file -> ev.off=1: the seconds of before.
# 0.8.5, what the driver sees (each default ON; =0 or an unreadable flags file -> <name>.off=1 = 0.8.4):
#   hud_aapair (PROCESS-FLOWS 6u): a turn and its distance are one message: the turn waits for its own metres, the first metres of another maneuver are no jump, the phone's first step passes Leafia's choice only for ramps, exits, forks, merges (Out)
#   hud_aaarr (PROCESS-FLOWS 6s): at the arrival the cluster gets the road name the manager holds, as the HUD (Out)
#   hud_cplanes (PROCESS-FLOWS 6k): CarPlay's lanes live as long as the phone's items 16 and 18 say (RawLanes)
#   hud_cpwait (PROCESS-FLOWS 6r): CarPlay's frame waits for the new maneuver's own distance (Near.cpWait)
#   hud_ringdir (PROCESS-FLOWS 6v item 12): CarPlay's near roundabout: the arrow at the step of 22.5 degrees its road has (TurnsOut.ringDir)
#   hud_slpaint (PROCESS-FLOWS 6y.7): the stock lanes' blue is of the picture's own junction and is painted again when the turn is passed (LaneEngineV2, StockLanes, StockHold); the repaint needs the hold: hud_slhold=0 turns it off too
#   hud_slagain (1.0.1, PROCESS-FLOWS 6y.8): the picture that is up is judged again on the way to the turn, and the metres count beside the seconds (LaneEngineV2.nearer, StockHold); =0 -> slagain.off=1 = 1.0.0;
#   the looks on the way need the hold and hud_slpaint, as its repaint does. The signed param hud_slagain_cfg "same;before;behind;new;jump" -> slagain.cfg: its metres (none, or not digits and ";" -> LaneEngineV2's 40;70;15;30;30)
# next batch: hud_kkblue (default ON: a CarPlay lane message of Kakao Navi with 0 and 1 and no 2 shows its 1 lanes blue, Lanes.goodAsPreferred; hud_kkblue=0 or an unreadable flags file
# -> kkblue.off=1).
# 0.7.1: hud_judge (opt-in, default OFF; the judge spec, PROCESS-FLOWS 6x): hud-step takes AutoPlay's judgement table + this zip's tools/p/build instead of the set.
# No property: hud-step reads the flag from the flags files itself (judge_on), because every preuninstall clears our properties before an update's builds run
# persist.gen5w.hud.judge.on of the 0.7.1 test builds is in STALE_PROPS (lp-common.sh): cleared, never written.
# 0.7.1: MAP's HUD switch (agreed with MAP: config key hud_on=0|1, its owner the MAP daemon; server flag hud_toggle, default OFF). Only when hud_toggle=1 AND hud_on=0:
# persist.gen5w.hud.user.off=1, the one property our output points read ("send no phone guidance to the cluster / HUD"). Anything else (no key, another value, no file,
# the flag off or absent) clears it = the behaviour of today. This function is its only writer; apply_config (5 s) and the service's 1 s tick both call it.
# 0.7.1 (PROCESS-FLOWS 6y): MAP's 길안내 우선 (agreed with MAP: config key navi_pri=phone|stock, owner the MAP daemon; server flag navi_pri, default OFF). Only when
# navi_pri=1 (flag) AND navi_pri=stock (config): persist.gen5w.hud.pri.stock=1, read only by the stock navigation's patch (NaviPri, the one owner of the decision).
# Anything else clears it = today (the phone's guidance wins). Same one writer, same two callers, cleared by a real uninstall (H41_PROPS).
# 0.7.1 (PROCESS-FLOWS 6y.2): config key stock_on=0|1 (owner the MAP daemon; server flag hud_stockoff, default OFF). Only when
# hud_stockoff=1 AND stock_on=0: persist.gen5w.hud.stock.off=1, read only by NaviPri (the stock navigation's guidance is never shown). Anything else clears it = today.
# 0.8.0 (PROCESS-FLOWS 6y.3): config key slanes_on=0|1 (owner the MAP daemon; server flag hud_slanes, default OFF). Only when
# hud_slanes=1 AND slanes_on=1: persist.gen5w.hud.slanes.on=1, read only by StockLanes in the Navi pack (the stock lanes, white, while Android Auto guides with no
# phone lanes). Anything else clears it = today. Same one writer, same two callers, cleared with the others (H41_PROPS).
# 0.8.0 (PROCESS-FLOWS 6y.4): config key slanes_rec=0|1 (owner the MAP daemon, absent = 0). Only when hud_slanes=1 AND slanes_on=1 AND slanes_rec=1 AND the
# server's kill switch hud_slrec is not 0: persist.gen5w.hud.slanes.rec=1, read by StockLanes (the blue lane) and SlanesNext in GPM (its two keys). Anything else clears it.
# 1.0.4 (6z.12): CarPlay smaller scaling config keys cp_scale (100|80|70|50) & cp_scale_gen (monotonic int), gated by kill-switch hud_cp_scale (default ON via flag_get).
USER_PROPS="persist.gen5w.hud.user.off persist.gen5w.hud.pri.stock persist.gen5w.hud.stock.off persist.gen5w.hud.slanes.on persist.gen5w.hud.slanes.rec persist.gen5w.hud.cp.scale persist.gen5w.hud.cpscl.gen persist.gen5w.ap.fplay.off"
cp_scale_sync() {   # keep $HUD_RUN/cp-scale ("<eff> <split>") synced when user changes cp_scale / hud_cp_scale (req #4 + audit B4/B9: respect probe_pct/probe_gen & flag_is_off)
    [ -d "$HUD_RUN" ] || return 0
    local cfg=$HUD_RUN/cp-scale st=$HUD_RUN/cp-scale-state split=0 pct=100 gen=0 rev=0 rgen=0 ppct=0 pgen=0 l v eff
    if [ -f "$cfg" ]; then
        IFS= read -r l < "$cfg" 2>/dev/null || l=
        case "$l" in *" 1") split=1 ;; esac
    fi
    if ! flag_is_off hud_cp_scale; then
        v=$(conf_get cp_scale)
        case "$v" in 80|70|50) pct=$v ;; esac
        v=$(conf_get cp_scale_gen)
        case "$v" in ''|*[!0-9]*) ;; *) [ ${#v} -le 9 ] && gen=$v ;; esac
        if [ -f "$st" ]; then
            while IFS= read -r l || [ -n "$l" ]; do
                case "$l" in
                    reverted=1) rev=1 ;;
                    rev_gen=*) rgen=${l#rev_gen=} ;;
                    probe_pct=*) ppct=${l#probe_pct=} ;;
                    probe_gen=*) pgen=${l#probe_gen=} ;;
                esac
            done < "$st"
        fi
    fi
    eff=$pct
    [ "$split" = 1 ] && eff=100
    [ "$rev" = 1 ] && [ "$rgen" = "$gen" ] && eff=100
    [ -n "$ppct" ] && [ "$ppct" != 0 ] && [ "$pgen" = "$gen" ] && eff=100
    local want="$eff $split" cur=
    [ -f "$cfg" ] && IFS= read -r cur < "$cfg" 2>/dev/null || true
    [ "$cur" = "$want" ] && return 0
    echo "$want" > "$cfg.tmp.$$" 2>/dev/null || { rm -f "$cfg.tmp.$$"; return 0; }
    chmod 0644 "$cfg.tmp.$$" 2>/dev/null
    mv "$cfg.tmp.$$" "$cfg" 2>/dev/null || rm -f "$cfg.tmp.$$"
    [ "$eff" = 100 ] && rm -f "$HUD_RUN/cp-scale-hit" 2>/dev/null
    return 0
}
user_props() {   # user_props: user.off from hud_on (only under hud_toggle=1), pri.stock from navi_pri (only under navi_pri=1), stock.off from stock_on (only under hud_stockoff=1), slanes.on from slanes_on (only under hud_slanes=1), slanes.rec from slanes_rec (only under hud_slanes=1, slanes_on=1 and hud_slrec not 0), cp.scale & cpscl.gen from cp_scale/cp_scale_gen (unless hud_cp_scale=0); a change is added to $changed and answered with 0, no change with 1
    local p want rc=1 v
    for p in $USER_PROPS; do
        want=
        case "$p" in
            *.user.off)  [ "$(flag_get hud_toggle)" = 1 ] && [ "$(conf_get hud_on)" = 0 ] && want=1 ;;
            *.pri.stock) [ "$(flag_get navi_pri)" = 1 ] && [ "$(conf_get navi_pri)" = stock ] && want=1 ;;
            *.stock.off) [ "$(flag_get hud_stockoff)" = 1 ] && [ "$(conf_get stock_on)" = 0 ] && want=1 ;;
            *.slanes.on) [ "$(flag_get hud_slanes)" = 1 ] && [ "$(conf_get slanes_on)" = 1 ] && want=1 ;;
            *.slanes.rec) [ "$(flag_get hud_slanes)" = 1 ] && [ "$(conf_get slanes_on)" = 1 ] && [ "$(conf_get slanes_rec)" = 1 ] && ! flag_is_off hud_slrec && want=1 ;;
            *.cp.scale)
                if ! flag_is_off hud_cp_scale; then
                    v=$(conf_get cp_scale)
                    case "$v" in 80|70|50) want=$v ;; esac
                fi ;;
            *.cpscl.gen)
                if ! flag_is_off hud_cp_scale; then
                    v=$(conf_get cp_scale_gen)
                    case "$v" in ''|*[!0-9]*) ;; *) [ ${#v} -le 9 ] && want=$v ;; esac
                fi ;;
            *.ap.fplay.off)
                ! flag_is_off hud_first_play && [ "$(conf_get first_play_off)" = 1 ] && want=1 ;;
        esac
        if [ -z "$want" ]; then
            [ -n "$(getprop "$p")" ] || [ -f "$R/data/property/$p" ] || continue
            prop_clear "$p" && changed="$changed $p=(cleared)" && rc=0
        else
            [ "$(getprop "$p")" = "$want" ] && continue
            setprop "$p" "$want" && changed="$changed $p=$want" && rc=0
        fi
    done
    cp_scale_sync
    return $rc
}
# 0.8.5 (audit D-11): every switch that ships ON is read by flag_is_off (0 or a damaged list = off), not by flag_get, for which a damaged list was "not named" = on. The opt-in ones (.on) stay with
# flag_get: a damaged list names nothing = off. hud_nport is not among them: it is no switch of one part but the making of all of them; "damaged = off" would take the whole add-on down
# for a list damaged for a moment. Off there is a real 0 of a good file only (flag_word: hud-step nport_on, lp-status.sh nport_is_off).
step_flags() {   # the properties from the flags (only when they differ); the changed ones are added to $changed
    local p want
    for p in $STEP_PROPS $H41_FLAG_PROPS $T071_FLAG_PROPS persist.gen5w.hud.word.on; do
        case "$p" in
            *.word.on)     want=$( flag_is_off hud_turn_word && echo 0 || echo 1 ) ;;
            *.rulec.off)   want=$( flag_is_off hud_rulec && echo 1 ) ;;
            *.aablank.ms)  want=$(blank_ms) ;;
            *.aablank.off) want=$( flag_is_off hud_aablank && echo 1 ) ;;
            *.aastep.off)  want=$( flag_is_off hud_aastep && echo 1 ) ;;
            *.aastep.n36)  want=$( flag_is_off hud_aastep36 && echo 1 ) ;;
            *.dipo.fb.off) want=$( flag_is_off hud_dipo_fb && echo 1 ) ;;
            *.dipo.c4.off) want=$( flag_is_off hud_dipo_c4 && echo 1 ) ;;
            *.dipo.ur.off) want=$( flag_is_off hud_dipo_ur && echo 1 ) ;;
            *.dipo.au.off) want=$( flag_is_off hud_dipo_au && echo 1 ) ;;
            *.f2nul.on)    want=$( [ "$(flag_get hud_f2nul)" = 1 ] && echo 1 ) ;;
            *.owner.off)   want=$( flag_is_off hud_owner && echo 1 ) ;;
            *.restore.off) want=$( flag_is_off hud_restore && echo 1 ) ;;
            *.aastop.off)  want=$( flag_is_off hud_aastop && echo 1 ) ;;
            *.rfcomm.on)   want=$( [ "$(flag_get hud_rfcomm)" = 1 ] && echo 1 ) ;;
            *.wver.off)    want=$( flag_is_off hud_wver && echo 1 ) ;;
            *.callkey.off) want=$( flag_is_off hud_callkey && echo 1 ) ;;
            *.aac.off)     want=$( flag_is_off hud_aac && echo 1 ) ;;
            *.aaready.off) want=$( flag_is_off hud_aaready && echo 1 ) ;;
            *.grade.off)   want=$( flag_is_off hud_grade && echo 1 ) ;;
            *.cpring.off)  want=$( flag_is_off hud_cpring && echo 1 ) ;;
            *.toll.off)    want=$( flag_is_off hud_toll && echo 1 ) ;;
            *.rarea.on)    want=$( [ "$(flag_get hud_rarea)" = 1 ] && echo 1 ) ;;
            *.short.on)    want=$( [ "$(flag_get hud_short)" = 1 ] && echo 1 ) ;;
            *.cpd0.on)     want=$( [ "$(flag_get hud_cpd0)" = 1 ] && echo 1 ) ;;
            *.reclr.on)    want=$( [ "$(flag_get hud_reclr)" = 1 ] && echo 1 ) ;;
            *.kpdist.on)   want=$( [ "$(flag_get hud_kpdist)" = 1 ] && echo 1 ) ;;
            *.aafac.on)    want=$( [ "$(flag_get hud_aafac)" = 1 ] && echo 1 ) ;;
            *.ring8.on)    want=$(ring8_mode) ;;
            *.f2ka.on)     want=$( [ "$(flag_get hud_f2ka)" = 1 ] && echo 1 ) ;;
            *.slot3.on)    want=$( [ "$(flag_get hud_slot3)" = 1 ] && echo 1 ) ;;
            *.dist2.on)    want=$( [ "$(flag_get hud_dist2)" = 1 ] && echo 1 ) ;;
            *.relhud.on)   want=$( [ "$(flag_get hud_relhud)" = 1 ] && echo 1 ) ;;
            *.rgtrace.off) want=$( flag_is_off hud_rgtrace && echo 1 ) ;;
            *.lfrpl.off)   want=$( flag_is_off hud_lfrpl && echo 1 ) ;;
            *.side.on)     want=$( [ "$(flag_get hud_side)" = 1 ] && echo 1 ) ;;
            *.sstrace.off) want=$( flag_is_off hud_sstrace && echo 1 ) ;;
            *.aape14.on)   want=$( [ "$(flag_get hud_aape14)" = 1 ] && echo 1 ) ;;
            *.v040facts.on)  want=$( [ "$(flag_get hud_v040facts)" = 1 ] && echo 1 ) ;;
            *.slnear)      want=$(slnear_m) ;;
            *.slnearx)     want=$(slnearx_m) ;;
            *.slfar)       want=$(slfar_m) ;;
            *.slfarx)      want=$(slfarx_m) ;;
            *.sldist.off)  want=$( flag_is_off hud_sldist && echo 1 ) ;;
            *.sldsame)     want=$(sldsame_m) ;;
            *.sldpass)     want=$(sldpass_m) ;;
            *.sldkm)       want=$(sldkm_m) ;;
            *.slhold)      want=$(slhold_cfg) ;;
            *.slh.cfg)     want=$(semi_cfg hud_slhold_cfg) ;;
            *.slht.cfg)    want=$(semi_cfg hud_slhturn_cfg) ;;
            *.slhturn.off) want=$( flag_is_off hud_slhold_turn && echo 1 ) ;;
            *.ldist.off)   want=$( [ "$(flag_get hud_lane_dist)" = 0 ] && echo 1 ) ;;
            *.ldist.cfg)   want=$(semi_cfg hud_ldist_cfg) ;;
            *.cpsw.off)    want=$( flag_is_off hud_cp_split_w && echo 1 ) ;;
            *.cpscl.off)   want=$( flag_is_off hud_cp_scale && echo 1 ) ;;
            *.fplay.off)   want=$( flag_is_off hud_first_play && echo 1 ) ;;
            *.starp.off)   want=$( flag_is_off hud_star_popup && echo 1 ) ;;
            *.aanav.on)    want=$( [ "$(flag_get hud_aanavlive)" = 1 ] && echo 1 ) ;;
            *.gbtr.off)    want=$( flag_is_off hud_gpm_bt_rereg && echo 1 ) ;;
            *.resub.ms)    want=$(param_range hud_resub_delay_ms 2000 15000) ;;
            *.kkblue.off)  want=$( flag_is_off hud_kkblue && echo 1 ) ;;
            *.ev.off)      want=$( flag_is_off hud_ev && echo 1 ) ;;
            *.aapair.off)   want=$( flag_is_off hud_aapair && echo 1 ) ;;
            *.aaarr.off)    want=$( flag_is_off hud_aaarr && echo 1 ) ;;
            *.cplanes.off)  want=$( flag_is_off hud_cplanes && echo 1 ) ;;
            *.cpwait.off)   want=$( flag_is_off hud_cpwait && echo 1 ) ;;
            *.ringdir.off)  want=$( flag_is_off hud_ringdir && echo 1 ) ;;
            *.slpaint.off)  want=$( flag_is_off hud_slpaint && echo 1 ) ;;
            *.slagain.off)  want=$( flag_is_off hud_slagain && echo 1 ) ;;
            *.slagain.cfg)  want=$(semi_cfg hud_slagain_cfg) ;;
            *.rslip.off)    want=$( flag_is_off hud_rslip && echo 1 ) ;;
            *.slrslip.m)    want=$(param_range hud_slrslip_m 0 500) ;;
            *.effchk.off)   want=$( flag_is_off hud_effcheck && echo 1 ) ;;
            *.slsh.on)     want=$( [ "$(flag_get hud_slshadow)" = 1 ] && echo 1 ) ;;
            *.slsh.log)    want=$( [ "$(flag_get hud_slshadow_log)" = 1 ] && echo 1 ) ;;
            *.slv2.on)     want=$( [ "$(flag_get hud_slv2)" = 1 ] && echo 1 ) ;;
            *.slv2.grey)   want=$( [ "$(flag_get hud_slv2_grey)" = 1 ] && echo 1 ) ;;
            *.slv2.cfg)    want=$(slv2_cfg) ;;
            *.slv2.ext)    want=$(semi_cfg hud_slv2_ext) ;;
            *.rulec.cfg)   want=$(semi_cfg hud_rulec_cfg) ;;
            *.near.cfg)    want=$(semi_cfg hud_near_cfg) ;;
            *.turn.cfg)    want=$(semi_cfg hud_turn_cfg) ;;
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
# The core switches in H41_FLAG_PROPS are managed by step_flags(); the remaining local switches are not cleared by apply_config;
# all H41_PROPS (including legacy persist.gen5w.hud.rfcomm.off) are cleared on a real uninstall in leafia_props_clear.
H41_PROPS="persist.gen5w.hud.distkm.off persist.gen5w.hud.usbe0.off persist.gen5w.hud.nwdpi.off persist.gen5w.hud.rfcomm.off persist.gen5w.hud.cpturn.off persist.gen5w.hud.cpjunc.off persist.gen5w.hud.junc.off persist.gen5w.hud.cpdist.off $H41_FLAG_PROPS $T071_FLAG_PROPS $USER_PROPS"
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
    # next batch: in the same one read, a flags file that breaks or heals while we run moves the signature too: there and no readable plain file, there and empty, a line that is no plain
    # name=0 / name=1 whatever its name, a last line without its end. What the text means is said by the two readers (flag_get, flag_is_off) alone.
    for f in "$FLAGS_OVERRIDE" "$FLAGS"; do [ -e "$f" ] || continue; sig="$sig|$f"; if [ ! -f "$f" ] || [ ! -r "$f" ]; then sig="$sig:unreadable"; continue; fi; [ -s "$f" ] || sig="$sig:empty"; l=
        while IFS= read -r l; do case "$l" in "# jmk flags seq="*|hud_aastep*|hud_aablank*|hud_rulec*|hud_dipo_fb*|hud_dipo_c4*|hud_dipo_ur*|hud_dipo_au*|hud_f2nul*|hud_owner*|hud_restore*|hud_aastop*|hud_rfcomm*|hud_wver*|hud_callkey*|hud_aac*|hud_aaready*|hud_aanavlive*|hud_cp_split_w*|hud_cp_scale*|hud_first_play*|hud_star_popup*|hud_turn_word*|hud_gpm_bt_rereg*|hud_grade*|hud_cpring*|hud_toll*|hud_rarea*|hud_short*|hud_toggle*|hud_cpd0*|hud_reclr*|hud_kpdist*|navi_pri*|hud_aafac*|hud_ring8*|hud_f2ka*|hud_slot3*|hud_dist2*|hud_relhud*|hud_rgtrace*|hud_lfrpl*|hud_side*|hud_sstrace*|hud_aape14*|hud_v040facts*|hud_slrec*|hud_slnear*|hud_sld*|hud_slshadow*|hud_slv2*|hud_kkblue*|hud_aapair*|hud_aaarr*|hud_cplanes*|hud_cpwait*|hud_ringdir*|hud_slpaint*|hud_slagain*|hud_rslip*|hud_effcheck*|hud_ev*|hud_slhold*|hud_lane_dist*|hud_slanes*|hud_stockoff*) sig="$sig|$f:$l" ;; *[!a-z0-9_=]*|=*|*=*=*) sig="$sig|$l" ;; *=[01]) ;; *) sig="$sig|$l" ;; esac; done < "$f"; [ -z "$l" ] || sig="$sig|cut:$l"; done   # the flags too (incl. seq header for stale-params check)
    # next batch: the params files the same way (params_strict)
    for f in "$PARAMS_OVERRIDE" "$PARAMS"; do [ -e "$f" ] || continue; sig="$sig|$f"; if [ ! -f "$f" ] || [ ! -r "$f" ]; then sig="$sig:unreadable"; continue; fi; [ -s "$f" ] || sig="$sig:empty"; l=
        while IFS= read -r l; do case "$l" in "# jmk params seq="*|hud_sl*|hud_blank_ms=*|hud_ar_*|hud_rulec_cfg=*|hud_near_cfg=*|hud_turn_cfg=*|hud_ldist_cfg=*|hud_resub_delay_ms=*) sig="$sig|$f:$l" ;; =*|*=|*=*=*|*[!a-zA-Z0-9_=\;.-]*) sig="$sig|$l" ;; *=*) ;; *) sig="$sig|$l" ;; esac; done < "$f"; [ -z "$l" ] || sig="$sig|cut:$f:$l"; done   # 0.8.3/0.8.4: signed server params too
    [ "$2" = force ] || [ "$sig" != "$CONF_SIG" ] || return 0
    CONF_SIG=$sig
    params_fresh > /dev/null   # asked once in this shell, before the first value (the knobs below read params too): the values are read in shells of their own, which take over what was logged but cannot keep it (audit D-10: the line came for every value)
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
    user_props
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
