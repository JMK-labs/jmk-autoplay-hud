# AGPL-3.0; includes attribution to HMG_Phone_Projection_TBT / Leafia (see LICENSE and NOTICE.md).
CONF=$R/data/local/tmp/$ID/config
knob_props() {
    case "$1" in
        log) echo "persist.leafia.log persist.leafia.lane.log" ;;
        lane_dist) echo persist.leafia.lane.dist ;;
        cp_lanes) echo persist.leafia.cp.lanes ;;
        cp_keepbt) echo persist.leafia.cp.keepbt ;;
        ar_dist) echo persist.gen5w.hud.ar.dist ;;
        ar_speed) echo persist.gen5w.hud.ar.speed ;;
        ar_low_kmh) echo persist.gen5w.hud.ar.low.kmh ;;
        ar_low_m) echo persist.gen5w.hud.ar.low.m ;;
        ar_high_kmh) echo persist.gen5w.hud.ar.high.kmh ;;
        ar_high_m) echo persist.gen5w.hud.ar.high.m ;;
        turn_word) echo persist.gen5w.hud.word.on ;;
        *) return 1 ;;
    esac
}
knob_digits() {
    case "$1" in ''|*[!0-9]*) return 0 ;; esac
    [ ${#1} -le 4 ] && echo "$1"
    return 0
}
knob_value() {
    case "$1" in
        log) case "$2" in 0) echo 0 ;; *) echo 1 ;; esac ;;
        lane_dist) case "$2" in 0) echo off ;; *) echo label ;; esac ;;
        cp_lanes) case "$2" in 0) echo 0 ;; *) echo 1 ;; esac ;;
        cp_keepbt) case "$2" in 1) echo 1 ;; *) echo 0 ;; esac ;;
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
FLAGS=$R/data/nemesis/jmk-updates/flags
FLAGS_OVERRIDE=$R/data/nemesis/$ID/flags-override
PARAMS=$R/data/nemesis/jmk-updates/params
PARAMS_OVERRIDE=$R/data/nemesis/$ID/params-override
STEP_PROPS="persist.gen5w.hud.aastep.off persist.gen5w.hud.aastep.n36 persist.gen5w.hud.aablank.off persist.gen5w.hud.aablank.ms persist.gen5w.hud.rulec.off"
flag_get() {
    local f l
    for f in "$FLAGS_OVERRIDE" "$FLAGS"; do
        [ -f "$f" ] || continue
        while IFS= read -r l || [ -n "$l" ]; do case "$l" in "$1=1") echo 1; return 0 ;; "$1=0") echo 0; return 0 ;; esac; done < "$f"
    done
    return 0
}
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
    fseq=$(seq_of "$FLAGS") || return 0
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
        if [ "$f" = "$PARAMS" ] && ! params_fresh > /dev/null; then continue; fi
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
if [ -f "$PKG/tools/flag-off.sh" ]; then . "$PKG/tools/flag-off.sh"; else flag_is_off() { return 0; }; fi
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
slhold_cfg() {
    local f v
    if flag_is_off hud_slhold; then echo "0;0"; return 0; fi
    for f in "$PARAMS_OVERRIDE" "$PARAMS"; do
        [ -e "$f" ] || continue
        v=$(params_strict "$f" hud_slhold) || { echo "0;0"; return 0; }
        [ -n "$v" ] || continue
        if [ "$f" = "$PARAMS" ] && ! params_fresh > /dev/null; then continue; fi
        case "$v" in *[!0-9\;]*|*\;*\;*|\;*|*\;) v="0;0" ;; *\;*) [ ${#v} -le 7 ] || v="0;0" ;; *) v="0;0" ;; esac
        echo "$v"
        return 0
    done
    return 0
}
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
blank_ms() { param_range hud_blank_ms 0 5000 || flag_first hud_aablank_wait0:0 hud_aablank_wait500:500 hud_aablank_wait2000:2000 hud_aablank_wait3000:3000; }
ring8_mode() { flag_first hud_ring8:1 hud_ring8b:2 hud_ring8c:3; }
slnear_m() { param_digits hud_slnear || flag_first hud_slnear200:200 hud_slnear300:300 hud_slnear400:400 hud_slnear700:700 hud_slnear1000:1000; }
slnearx_m() { param_digits hud_slnearx || flag_first hud_slnearx500:500 hud_slnearx700:700 hud_slnearx1500:1500 hud_slnearx2000:2000; }
slfar_m() { param_digits hud_slfar; }
slfarx_m() { param_digits hud_slfarx; }
sldsame_m() { param_digits hud_sldsame || flag_first hud_sldsame20:20 hud_sldsame30:30 hud_sldsame50:50 hud_sldsame60:60; }
sldpass_m() { param_digits hud_sldpass || flag_first hud_sldpass150:150 hud_sldpass100:100 hud_sldpass80:80 hud_sldpass60:60 hud_sldpass50:50; }
sldkm_m() { param_digits hud_sldkm || flag_first hud_sldkm300:300 hud_sldkm200:200 hud_sldkm100:100; }
prop_clear() {
    setprop "$1" "" || return 1
    case "$1" in persist.*) rm -f "$R/data/property/$1" 2>/dev/null ;; esac
    return 0
}
H41_FLAG_PROPS="persist.gen5w.hud.dipo.fb.off persist.gen5w.hud.dipo.c4.off persist.gen5w.hud.dipo.ur.off persist.gen5w.hud.dipo.au.off persist.gen5w.hud.f2nul.on persist.gen5w.hud.owner.off persist.gen5w.hud.restore.off persist.gen5w.hud.aastop.off persist.gen5w.hud.rfcomm.on persist.gen5w.hud.wver.off persist.gen5w.hud.callkey.off persist.gen5w.hud.aac.off persist.gen5w.hud.aaready.off"
T071_FLAG_PROPS="persist.gen5w.hud.ev.off persist.gen5w.hud.aapair.off persist.gen5w.hud.aaarr.off persist.gen5w.hud.cplanes.off persist.gen5w.hud.cpwait.off persist.gen5w.hud.ringdir.off persist.gen5w.hud.slpaint.off persist.gen5w.hud.slagain.off persist.gen5w.hud.slagain.cfg persist.gen5w.hud.rslip.off persist.gen5w.hud.slrslip.m persist.gen5w.hud.effchk.off persist.gen5w.hud.grade.off persist.gen5w.hud.cpring.off persist.gen5w.hud.toll.off persist.gen5w.hud.rarea.on persist.gen5w.hud.short.on persist.gen5w.hud.cpd0.on persist.gen5w.hud.reclr.on persist.gen5w.hud.kpdist.on persist.gen5w.hud.aafac.on persist.gen5w.hud.ring8.on persist.gen5w.hud.f2ka.on persist.gen5w.hud.slot3.on persist.gen5w.hud.dist2.on persist.gen5w.hud.relhud.on persist.gen5w.hud.rgtrace.off persist.gen5w.hud.lfrpl.off persist.gen5w.hud.side.on persist.gen5w.hud.sstrace.off persist.gen5w.hud.aape14.on persist.gen5w.hud.v040facts.on persist.gen5w.hud.slnear persist.gen5w.hud.slnearx persist.gen5w.hud.slfar persist.gen5w.hud.slfarx persist.gen5w.hud.sldist.off persist.gen5w.hud.sldsame persist.gen5w.hud.sldpass persist.gen5w.hud.sldkm persist.gen5w.hud.slsh.on persist.gen5w.hud.slsh.log persist.gen5w.hud.slv2.on persist.gen5w.hud.slv2.grey persist.gen5w.hud.slv2.cfg persist.gen5w.hud.slv2.ext persist.gen5w.hud.rulec.cfg persist.gen5w.hud.near.cfg persist.gen5w.hud.turn.cfg persist.gen5w.hud.kkblue.off persist.gen5w.hud.slhold persist.gen5w.hud.slh.cfg persist.gen5w.hud.slht.cfg persist.gen5w.hud.slhturn.off persist.gen5w.hud.ldist.off persist.gen5w.hud.ldist.cfg persist.gen5w.hud.cpldist.on persist.gen5w.hud.cpsw.off persist.gen5w.hud.cpscl.off persist.gen5w.hud.fplay.off persist.gen5w.hud.starp.off persist.gen5w.hud.aanav.on persist.gen5w.hud.resub.ms persist.gen5w.hud.gbtr.off persist.gen5w.hud.igpediag.on persist.gen5w.hud.tbtsub.on persist.gen5w.hud.oemmute.off"
USER_PROPS="persist.gen5w.hud.user.off persist.gen5w.hud.pri.stock persist.gen5w.hud.stock.off persist.gen5w.hud.slanes.on persist.gen5w.hud.slanes.rec persist.gen5w.hud.cp.scale persist.gen5w.hud.cpscl.gen persist.gen5w.ap.fplay.off"
cp_scale_sync() {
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
user_props() {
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
step_flags() {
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
            *.cpldist.on)  want=$( [ "$(flag_get hud_cp_ldist)" = 1 ] && echo 1 ) ;;
            *.cpsw.off)    want=$( flag_is_off hud_cp_split_w && echo 1 ) ;;
            *.cpscl.off)   want=$( flag_is_off hud_cp_scale && echo 1 ) ;;
            *.fplay.off)   want=$( flag_is_off hud_first_play && echo 1 ) ;;
            *.starp.off)   want=$( flag_is_off hud_star_popup && echo 1 ) ;;
            *.aanav.on)    want=$( [ "$(flag_get hud_aanavlive)" = 1 ] && echo 1 ) ;;
            *.gbtr.off)    want=$( flag_is_off hud_gpm_bt_rereg && echo 1 ) ;;
            *.igpediag.on) want=$( [ "$(flag_get hud_igpe_diag)" = 1 ] && echo 1 ) ;;
            *.tbtsub.on)   want=$( [ "$(flag_get hud_tbt_sub)" = 1 ] && echo 1 ) ;;
            *.oemmute.off) want=$( flag_is_off hud_aa_oemmute && echo 1 ) ;;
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
H41_PROPS="persist.gen5w.hud.distkm.off persist.gen5w.hud.usbe0.off persist.gen5w.hud.nwdpi.off persist.gen5w.hud.rfcomm.off persist.gen5w.hud.cpturn.off persist.gen5w.hud.cpjunc.off persist.gen5w.hud.junc.off persist.gen5w.hud.cpdist.off $H41_FLAG_PROPS $T071_FLAG_PROPS $USER_PROPS"
LEAFIA_PROPS="persist.leafia.log persist.leafia.lane.log persist.leafia.lane.dist persist.leafia.cp.lanes persist.leafia.cp.keepbt persist.gen5w.hud.ar.dist persist.gen5w.hud.ar.speed persist.gen5w.hud.ar.low.kmh persist.gen5w.hud.ar.low.m persist.gen5w.hud.ar.high.kmh persist.gen5w.hud.ar.high.m persist.gen5w.hud.word.on $LEAFIA_OTHER_PROPS $STEP_PROPS $H41_PROPS"
conf_get() {
    local l
    [ -f "$CONF" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in "$1="*) echo "${l#*=}"; return 0 ;; esac; done < "$CONF"
    return 1
}
KNOB_KEYS=
knob_keys() { echo $KNOB_KEYS; }
oem_mute_guard() {
    local mf="$HUD_RUN/oem-muted" m_boot= m_gpm= m_navi= cur_boot= why=
    [ -f "$mf" ] || return 0
    read -r m_boot m_gpm m_navi < "$mf" 2>/dev/null || { rm -f "$mf" 2>/dev/null; return 0; }
    [ -r "$R/proc/sys/kernel/random/boot_id" ] && read -r cur_boot < "$R/proc/sys/kernel/random/boot_id" 2>/dev/null
    if [ -n "$cur_boot" ] && [ -n "$m_boot" ] && [ "$m_boot" != "$cur_boot" ]; then
        rm -f "$mf" 2>/dev/null
        return 0
    fi
    if flag_is_off hud_aa_oemmute; then
        why="kill-switch"
    else
        case "$m_gpm" in
            ''|*[!0-9]*) why="bad-pid" ;;
            *)
                if ! kill -0 "$m_gpm" 2>/dev/null; then
                    why="gpm-gone"
                elif [ -r "$R/proc/$m_gpm/cmdline" ] && ! grep -q projection "$R/proc/$m_gpm/cmdline" 2>/dev/null; then
                    why="gpm-reused"
                fi ;;
        esac
    fi
    if [ -n "$why" ]; then
        am broadcast --user -2 -a com.mnsoft.navi.action.SOUND_ON >/dev/null 2>&1 || true
        rm -f "$mf" 2>/dev/null
        log "oem_mute: SOUND_ON reverted by guard ($why)"
    fi
    return 0
}
CONF_SIG=
apply_config() {
    oem_mute_guard
    local sig= l k want p f changed=
    if [ -f "$CONF" ]; then while IFS= read -r l || [ -n "$l" ]; do sig="$sig|$l"; done < "$CONF"; else sig=none; fi
    for f in "$FLAGS_OVERRIDE" "$FLAGS"; do [ -e "$f" ] || continue; sig="$sig|$f"; if [ ! -f "$f" ] || [ ! -r "$f" ]; then sig="$sig:unreadable"; continue; fi; [ -s "$f" ] || sig="$sig:empty"; l=
        while IFS= read -r l; do case "$l" in "# jmk flags seq="*|hud_aastep*|hud_aablank*|hud_rulec*|hud_dipo_fb*|hud_dipo_c4*|hud_dipo_ur*|hud_dipo_au*|hud_f2nul*|hud_owner*|hud_restore*|hud_aastop*|hud_rfcomm*|hud_wver*|hud_callkey*|hud_aac*|hud_aaready*|hud_aanavlive*|hud_cp_split_w*|hud_cp_scale*|hud_cp_ldist*|hud_igpe_diag*|hud_tbt_sub*|hud_aa_oemmute*|hud_first_play*|hud_star_popup*|hud_turn_word*|hud_gpm_bt_rereg*|hud_grade*|hud_cpring*|hud_toll*|hud_rarea*|hud_short*|hud_toggle*|hud_cpd0*|hud_reclr*|hud_kpdist*|navi_pri*|hud_aafac*|hud_ring8*|hud_f2ka*|hud_slot3*|hud_dist2*|hud_relhud*|hud_rgtrace*|hud_lfrpl*|hud_side*|hud_sstrace*|hud_aape14*|hud_v040facts*|hud_slrec*|hud_slnear*|hud_sld*|hud_slshadow*|hud_slv2*|hud_kkblue*|hud_aapair*|hud_aaarr*|hud_cplanes*|hud_cpwait*|hud_ringdir*|hud_slpaint*|hud_slagain*|hud_rslip*|hud_effcheck*|hud_ev*|hud_slhold*|hud_lane_dist*|hud_slanes*|hud_stockoff*) sig="$sig|$f:$l" ;; *[!a-z0-9_=]*|=*|*=*=*) sig="$sig|$l" ;; *=[01]) ;; *) sig="$sig|$l" ;; esac; done < "$f"; [ -z "$l" ] || sig="$sig|cut:$l"; done
    for f in "$PARAMS_OVERRIDE" "$PARAMS"; do [ -e "$f" ] || continue; sig="$sig|$f"; if [ ! -f "$f" ] || [ ! -r "$f" ]; then sig="$sig:unreadable"; continue; fi; [ -s "$f" ] || sig="$sig:empty"; l=
        while IFS= read -r l; do case "$l" in "# jmk params seq="*|hud_sl*|hud_blank_ms=*|hud_ar_*|hud_rulec_cfg=*|hud_near_cfg=*|hud_turn_cfg=*|hud_ldist_cfg=*|hud_resub_delay_ms=*) sig="$sig|$f:$l" ;; =*|*=|*=*=*|*[!a-zA-Z0-9_=\;.-]*) sig="$sig|$l" ;; *=*) ;; *) sig="$sig|$l" ;; esac; done < "$f"; [ -z "$l" ] || sig="$sig|cut:$f:$l"; done
    [ "$2" = force ] || [ "$sig" != "$CONF_SIG" ] || return 0
    CONF_SIG=$sig
    params_fresh > /dev/null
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
leafia_props_clear() {
    local p
    for p in $LEAFIA_PROPS $STALE_PROPS; do
        if [ -n "$(getprop "$p")" ] || [ -f "$R/data/property/$p" ]; then prop_clear "$p"; fi
    done
    return 0
}
