# AGPL-3.0 (see LICENSE and NOTICE.md).
STATUS=$STORE/status
BOOT_FILE=$STORE/boot
SAFE=0
tag_of() {
    case "$1" in
        HKMC_GPM) echo gpm ;; HKMC_DiPO) echo dipo ;; Iap2ServerApp) echo iap2 ;; HKMC_Navi_ExSL) echo navi ;;
        PhoneProjection) echo pp ;; libautoreceiver_infobank.so) echo lib ;; libCarPlayAudio.so) echo audio ;;
        libCarPlayCore.so) echo core ;; libiap2session.so) echo iap2s ;; *) echo "$1" ;;
    esac
}
lp_profile() { boot_ask profile; }
JUDGES_BOOT=$STORE/judges-boot
boot_ask() {
    local rc= l o= _rem=$BOOT_ANS _nl='
'
    while [ -n "$_rem" ]; do
        case "$_rem" in *"$_nl"*) l=${_rem%%"$_nl"*}; _rem=${_rem#*"$_nl"} ;; *) l=$_rem; _rem= ;; esac
        case "$l" in
            "hud-step: end $1 rc="*) rc=${l##*rc=}; break ;;
            "hud-step: end "*) o= ;;
            *) o=${o:+$o$_nl}$l ;;
        esac
    done
    case "$rc" in ''|*[!0-9]*) ;; *) echo "$o"; return $rc ;; esac
    JMK_HUD_BOOT_ASK=$DECIDE_REPAIR sh "$PKG/tools/hud-step" "$1" 2>/dev/null
}
BOOT_ANS=
boot_all() {
    BOOT_ANS=
    [ "$DECIDE_REPAIR" = 1 ] || return 0
    flag_is_off hud_onevm && return 0
    [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ] && return 0
    BOOT_ANS=$(JMK_HUD_BOOT_ASK=1 sh "$PKG/tools/hud-step" bootq 2>/dev/null)
    return 0
}
pv() {
    local w; for w in $2; do case "$w" in "$1="*) echo "${w#*=}"; return 0 ;; esac; done; return 1
}
LPST=
target_state() {
    local l _rem=$LPST _nl='
'
    while [ -n "$_rem" ]; do
        case "$_rem" in *"$_nl"*) l=${_rem%%"$_nl"*}; _rem=${_rem#*"$_nl"} ;; *) l=$_rem; _rem= ;; esac
        case "$l" in *"$1"*) case "$l" in *unmounted*) echo unmounted; return 0 ;; *mounted*|*farmed*) echo mounted; return 0 ;; esac ;; esac
    done
    echo none
}
first_boot_after_install() { [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ]; }
fail_detail() {
    local d="$REASON | livepatch: ${LP_HEAD:-none} | targets:${TARGETS:- none}" o= c
    case "$d" in *'"'*|*'\'*)
        while [ -n "$d" ]; do c=${d%"${d#?}"}; d=${d#?}; case "$c" in '"'|'\') ;; *) o=$o$c ;; esac; done; d=$o ;;
    esac
    echo "$d"
}
step_times() {
    local f=$STORE/steptimes l w id= a=0 p=0 o=0 c=0 r=0 q=0 n=0 v=0 k=0 u=0
    [ -f "$f" ] || return 0
    while IFS= read -r l; do id=${l%% *}; done < "$f"
    while IFS= read -r l; do
        [ -n "$id" ] && [ "${l%% *}" = "$id" ] || continue
        k=$((k + 1))
        for w in $l; do case "${w#*=}" in ''|*[!0-9]*) [ "$w" != facts=reused ] || u=$((u + 1)); continue ;; esac
            case "$w" in all=*) a=$((a + ${w#*=})) ;; plan=*) p=$((p + ${w#*=})) ;; portok=*) o=$((o + ${w#*=})) ;; check=*) c=$((c + ${w#*=})) ;; rec=*) r=$((r + ${w#*=})) ;; port=*) q=$((q + ${w#*=})) ;; nport=*) n=$((n + ${w#*=})) ;; vm=*) v=$((v + ${w#*=})) ;; esac; done
    done < "$f"
    rm -f "$f"
    [ $k -gt 0 ] || return 0
    l="s=$(cs_word $a) plan=$(cs_word $p) portok=$(cs_word $o) check=$(cs_word $c) rec=$(cs_word $r) libport=$(cs_word $q) nport=$(cs_word $n) vm=$v steps=$k facts=$u"
    log "install: the steps took $l"
    report_line install "install: step-times" "$l" "step-times" || true
}
cs_word() { echo "$(($1 / 100)).$(($1 % 100 / 10))"; }
CHANGED=; UNSEEN=; STOCK_APPS=
changed_look() {
    local l a w fw code cant prod key k v known live whose
    CHANGED=; UNSEEN=
    [ -f "$PORTS" ] || return 0
    flag_is_off hud_changedapp && return 0
    prod=$(getprop ro.build.product); [ -n "$prod" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do
        case " $l " in *" no=nport10 "*) ;; *) continue ;; esac
        set -- $l; a=$1; [ "$2" = 10 ] || continue
        case "$a" in HKMC_GPM|HKMC_DiPO|Iap2ServerApp|HKMC_Navi_ExSL|PhoneProjection) ;; *) continue ;; esac
        fw=; code=; for w in $l; do case "$w" in fw=*) fw=${w#fw=} ;; code=*) code=${w#code=} ;; esac; done
        [ "$fw" = "$prod" ] || continue
        case "$code" in ''|*[!0-9a-f]*) continue ;; esac; [ ${#code} = 32 ] || continue
        if [ ! -f "$BOOT_FILE" ] || [ "$(boot_token)" != "$(cat "$BOOT_FILE" 2>/dev/null)" ]; then
            live=$(md5_of "$R/system/app/$a.odex"); [ -n "$live" ] && [ "$live" = "$6" ] || continue
        fi
        known=
        if [ -f "$PKG/tools/known-stock" ]; then
            echo "$prod $a" > "$STORE/known.key" 2>/dev/null; key=$(md5_of "$STORE/known.key"); rm -f "$STORE/known.key" 2>/dev/null
            [ ${#key} != 32 ] || while read -r k v; do [ "$k" = "${key%????????????????????}" ] && known=$v; done < "$PKG/tools/known-stock"
            case "$known" in *[!0-9a-f]*) known= ;; esac
        fi
        if [ ${#known} = 32 ] && [ "$known" != "$code" ]; then
            CHANGED=${CHANGED:+$CHANGED,}$a; log "status: $a was not ported and is not this firmware's own app (its code $code, the firmware's $known): the menu says so"
        else
            whose="of a firmware the list does not know"; [ -z "$known" ] || whose="the firmware's own"
            UNSEEN=${UNSEEN:+$UNSEEN,}$a:${code%????????????????????????}; log "status: $a was not ported; its code $code is $whose: the menu asks for its files"
        fi
    done < "$PORTS"
}
write_status() {
    local tmp=$STATUS.tmp conv
    mkdir -p "$STORE" 2>/dev/null
    changed_look
    conv=$(sh "$PKG/scripts/converter-check.sh" 2>/dev/null)
    conv=${conv#converter=}; conv=${conv%% *}
    {
        echo "ver=$VER"; echo "state=$1"; echo "set=$PROFILE"; echo "patched=$PATCHED"; echo "reason=$2"
        if [ -n "$REPAIR_WAIT" ]; then echo "repair_wait=1"; else echo "repair_wait=0"; fi
        echo "knobs=$KNOBS"; echo "warn=$3"; echo "converter=${conv:-unknown}"; echo "vals=1"; echo "lhold=1"
        if [ "$1" = active ] && [ "$NAVI_PRI" = ok ]; then echo "navi_pri=ok"; else echo "navi_pri=no"; fi
        if [ "$1" = active ] && [ "$STOCKOFF" = ok ]; then echo "stockoff=ok"; else echo "stockoff=no"; fi
        if [ "$1" = active ] && [ "$SLANES" = ok ]; then echo "slanes=ok"; else echo "slanes=no"; fi
        if [ "$1" = active ] && [ "$CPSCALE" = ok ]; then echo "cpscale=ok"; else echo "cpscale=no"; fi
        if [ "$1" = active ] && [ "$FPLAY" = ok ]; then echo "fplay=ok"; else echo "fplay=no"; fi
        if [ "$1" = active ] && [ "$FPLAY_GPM" = ok ]; then echo "fplay_gpm=ok"; else echo "fplay_gpm=no"; fi
        if [ "$1" = active ] && [ "$FPLAY_DIPO" = ok ]; then echo "fplay_dipo=ok"; else echo "fplay_dipo=no"; fi
        [ -z "$STOCK_APPS" ] || echo "stock_apps=$STOCK_APPS"
        [ -z "$CHANGED" ] || echo "changed=$CHANGED"; [ -z "$UNSEEN" ] || echo "unseen=$UNSEEN"
        if [ "$1" = active ] && [ "$TOGGLE" = ok ]; then echo "toggle=ok"; else echo "toggle=no"; fi
    } > "$tmp" 2>/dev/null || return 1
    chmod 0644 "$tmp"
    mv "$tmp" "$STATUS"
}
PG_CLASS='Lcom/jmk/hud/PhoneGate;'
PG_MARK=offNoClear
TOGGLE=no
NAVI_PRI=no
STOCKOFF=no
SO_MARK=persist.gen5w.hud.stock.off
SLANES=no
SL_MARK=persist.gen5w.hud.slanes.on
CPSCALE=no
cpscale_cap() {
    CPSCALE=no
    case ",$1," in *,HKMC_DiPO,*) ;; *) return 0 ;; esac
    [ "$(target_state "/system/app/HKMC_DiPO.odex")" = mounted ] || return 0
    [ "$(target_state "/system/lib/libCarPlayCore.so")" = mounted ] || return 0
    grep -q 'Lcom/jmk/hud/CpScale;' "$R/system/app/HKMC_DiPO.odex" 2>/dev/null || return 0
    grep -q '/data/local/tmp/jmk-autoplay-hud/run/cp-scale' "$R/system/lib/libCarPlayCore.so" 2>/dev/null || return 0
    CPSCALE=ok
}
FPLAY=no
FPLAY_GPM=no
FPLAY_DIPO=no
fplay_cap() {
    FPLAY=no; FPLAY_GPM=no; FPLAY_DIPO=no
    case ",$1," in
        *,HKMC_GPM,*)
            if [ "$(target_state "/system/app/HKMC_GPM.odex")" = mounted ] && grep -q 'Lcom/jmk/hud/FirstPlay;' "$R/system/app/HKMC_GPM.odex" 2>/dev/null; then
                FPLAY_GPM=ok; FPLAY=ok
            fi ;;
    esac
    case ",$1," in
        *,HKMC_DiPO,*)
            if [ "$(target_state "/system/app/HKMC_DiPO.odex")" = mounted ] && grep -q 'Lcom/jmk/hud/FirstPlay;' "$R/system/app/HKMC_DiPO.odex" 2>/dev/null; then
                FPLAY_DIPO=ok; FPLAY=ok
            fi ;;
    esac
    log "status: fplay=$FPLAY gpm=$FPLAY_GPM dipo=$FPLAY_DIPO"
}
NAVI_PRI_FILE=/data/data/com.mnsoft.navi/files/jmk-navi-pri
phone_reader_ok() {
    local a f
    for a in HKMC_GPM HKMC_DiPO; do
        case ",$1," in *,$a,*) ;; *) log "status: no phone reader: the profile does not patch $a (its stock guidance would not be gated)"; return 1 ;; esac
        f=$R/system/app/$a.odex
        [ "$(target_state "/system/app/$a.odex")" = mounted ] || { log "status: no phone reader: $a is not mounted"; return 1; }
        grep -q "$PG_CLASS" "$f" 2>/dev/null && grep -q "$PG_MARK" "$f" 2>/dev/null || { log "status: no phone reader: the mounted $a has no PhoneGate reader"; return 1; }
    done
    return 0
}
navi_pri_cap() {
    NAVI_PRI=no; STOCKOFF=no
    [ "$2" = 0 ] || return 0
    case ",$1," in *,HKMC_Navi_ExSL,*) ;; *) return 0 ;; esac
    [ "$(target_state /system/app/HKMC_Navi_ExSL.odex)" = mounted ] || return 0
    grep -q 'Lcom/jmk/hud/NaviPri;' "$R/system/app/HKMC_Navi_ExSL.odex" 2>/dev/null || return 0
    NAVI_PRI=ok
    grep -q "$SO_MARK" "$R/system/app/HKMC_Navi_ExSL.odex" 2>/dev/null && STOCKOFF=ok
    return 0
}
slanes_cap() {
    SLANES=no
    case ",$1," in *,HKMC_Navi_ExSL,*) ;; *) return 0 ;; esac
    [ "$(target_state /system/app/HKMC_Navi_ExSL.odex)" = mounted ] || return 0
    grep -q "$SL_MARK" "$R/system/app/HKMC_Navi_ExSL.odex" 2>/dev/null && SLANES=ok
    return 0
}
STATE=; REASON=; PROFILE=; PATCHED=; KNOBS=
LP_HEAD=; TARGETS=
PORTS=$R/data/nemesis/$ID.ports
PR_ROOT=$R
PR_OK=0
if [ -f "$PKG/tools/port-report.sh" ]; then . "$PKG/tools/port-report.sh"; PR_OK=1; fi
port_line() {
    local l
    PL=
    [ -f "$PORTS" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do set -- $l; [ "$1" = "$PA" ] && { PL=$l; return 0; }; done < "$PORTS"
    return 1
}
port_none() { set -- $PL; [ "$2" = 10 ]; }
checked_out() {
    local n l set=; CK_LEFT=
    [ -f "$PKG/tools/p/set" ] && read -r set < "$PKG/tools/p/set" 2>/dev/null
    for n in $1; do
        PA=$n
        if port_line && port_none; then case " $PL " in *" no=odexcheck "*) l=$PL; set -- $l; [ "$8" != "$set" ] || continue ;; esac; fi
        CK_LEFT=${CK_LEFT:+$CK_LEFT }$n
    done
}
canary_line() { local n rest; [ -f "$STORE/ports-pass" ] || return 1; while read -r n rest; do [ "${n%.odex}" = "$1" ] && return 0; done < "$STORE/ports-pass"; return 1; }
sent_back() {
    local set= bo=
    [ "$1" != PhoneProjection ] || [ ! -f "$PORTS_DIR/$1" ] || return 0
    ! canary_line "$1" || return 0
    case "$1" in HKMC_DiPO|Iap2ServerApp|PhoneProjection) ;; *) return 1 ;; esac
    [ -f "$PKG/tools/p/set" ] && read -r set < "$PKG/tools/p/set" 2>/dev/null
    [ -f "$STORE/bridge-off" ] && read -r bo < "$STORE/bridge-off" 2>/dev/null
    case "$bo" in "set=$set "?*) return 0 ;; esac
    return 1
}
LP_PASS=$R/data/nemesis/livepatch/cache/pass; LP_WAIT=$R/data/nemesis/livepatch/swap.wait; LP_JOB=$R/data/nemesis/livepatch/swap.job; LP_SAFEB=$R/data/nemesis/livepatch/safeboot
LP_LEFT=; LP_NOTED=; LP_WAITS=
lp_safe() {
    local b w id
    case "$LPST" in *safe=1*) return 0 ;; esac
    [ -f "$LP_SAFEB" ] || return 1
    { read -r id < "$R/proc/sys/kernel/random/boot_id"; read -r b w < "$LP_SAFEB"; } 2>/dev/null
    [ -n "$id" ] && [ "$b" = "$id" ] || return 1
    case "$w" in 2|3) return 0 ;; esac
    return 1
}
lp_waits() {
    local b t id
    case "$LP_HEAD" in *wrapper=1*) if [ -f "$LP_JOB" ]; then while IFS='	' read -r t b || [ -n "$t" ]; do [ "$t" = "$1" ] && return 0; done < "$LP_JOB"; fi ;; esac
    [ -f "$LP_WAIT" ] || return 1
    { read -r id < "$R/proc/sys/kernel/random/boot_id"; } 2>/dev/null; [ -n "$id" ] || return 1
    while read -r b t || [ -n "$b" ]; do [ "$b" = "$id" ] && [ "$t" = "$1" ] && return 0; done < "$LP_WAIT"
    return 1
}
canary_code() {
    local n i rest f=$STORE/canary.code d=$STORE/canary.var pid k=0 l= rc
    canary_line "$1" || return 1
    rm -rf "${d:?}"; mkdir -p "$d/dalvik-cache" 2>/dev/null
    ANDROID_DATA=$d CLASSPATH=$PKG/tools/codesum.jar app_process /system/bin jmkhud.CodeSum "$R/system/app/$1.odex" > "$f" 2>/dev/null </dev/null &
    pid=$!
    while kill -0 "$pid" 2>/dev/null && [ $k -lt 20 ]; do sleep 1; k=$((k + 1)); done
    kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null; rc=$?
    read -r l < "$f" 2>/dev/null; rm -f "$f"; rm -rf "${d:?}"; l=${l#"$1.code="}
    is_hex "$l" 32 || { log "boot: the code of $1 could not be read (exit $rc after $k s): its canary line stands"; return 0; }
    while read -r n i rest; do [ "${n%.odex}" = "$1" ] && [ "$i" = "$l" ] && { log "boot: $1 is the stock file and not a failed mount (this car's canary, by its code)"; return 0; }; done < "$STORE/ports-pass"
    log "boot: the canary line of $1 is of another file (its code now $l)"
    return 1
}
lp_left() {
    local t a ts w m x n i row add= nl='
'
    LP_LEFT=; LP_NOTED=; LP_WAITS=
    for t in $FW_TARGETS; do lp_waits "$t" && { a=${t##*/}; LP_WAITS="$LP_WAITS ${a%.odex}"; }; done
    [ -z "$LP_WAITS" ] || log "boot: a change of$LP_WAITS waits for the restart: neither repaired nor judged"
    [ -n "$LPST" ] && ! first_boot_after_install || return 0
    for t in $FW_TARGETS; do
        ts=$(target_state "$t"); [ "$ts" != mounted ] && [ -f "$R$t" ] || continue
        a=${t##*/}; a=${a%.odex}; w=
        if waiting "$a"; then w="its change comes with the restart"
        elif [ "$ts" = unmounted ]; then
            [ -n "$FW_ROWS" ] || fw_table || continue
            row=${FW_ROWS#*"|$t|"}; [ "$row" != "$FW_ROWS" ] || continue
            x=${row%%"|"*}; row=${row#*"|"}
            [ "$x" = "${row%%"|"*}" ] && [ "$(md5_of "$R$t")" = "$x" ] && w="a copy of the stock file that NEMESIS does not mount any more"
        else
            case "$t" in *.odex) ;; *) continue ;; esac
            if [ -f "$STORE/no-answer/$a" ]; then w="no answer at the install"
            else
                m=$(md5_of "$R$t"); [ ${#m} = 32 ] || continue
                PA=$a
                if port_line && port_none; then case " $PL " in *" $m - "*) w="its step let it through" ;; esac; fi
                [ -n "$w" ] || ! canary_line "$a" || while read -r n i x; do [ "${n%.odex}" = "$a" ] && [ "$i" = "$m" ] && w="this car's canary"; done < "$STORE/ports-pass"
                if [ -z "$w" ]; then
                    if canary_line "$a"; then w="a canary's line"
                    elif sent_back "$a"; then w="its bridge is closed, or a switch took it out"
                    else for x in "$LP_PASS/$m".*; do [ ! -f "$x" ] || { w="NEMESIS's note only"; break; }; done; fi
                    [ -z "$w" ] || LP_NOTED="$LP_NOTED $a"
                fi
            fi
        fi
        [ -n "$w" ] || continue
        LP_LEFT="$LP_LEFT $a"; add="$add$t mounted$nl"
        log "boot: ${t##*/} is the stock file and not a failed mount ($w)"
    done
    [ -z "$add" ] || LPST=$add$LPST
    return 0
}
waiting() { case " $LP_WAITS " in *" $1 "*) return 0 ;; esac; return 1; }
was_left() { case " $LP_LEFT " in *" $1 "*) return 0 ;; esac; return 1; }
port_detail() {
    local pv=
    set -- $PL
    [ $# -ge 10 ] && { shift 9; pv=" $*"; set -- $PL; }
    [ -n "$pv" ] || pv=" odex"
    echo "app=$1 pack=$3 rc=$RCW in=$6 out=$7 set=$8 mode=${pv# } sw=$SW $(port_boot)"
}
port_mounted() {
    local l t=$PORTS.$$ b hit= x
    port_line || return 0
    set -- $PL
    [ "$2" = 0 ] && { [ "$5" = - ] || [ "$5" = n ]; } || return 0
    b=$(port_boot); b=${b%% *}; b=${b#boot=}
    [ $PR_OK = 0 ] || ports_lock || log "WARNING: the lock of $PORTS could not be had"
    : > "$t" 2>/dev/null || { [ $PR_OK = 0 ] || ports_unlock; return 0; }
    while IFS= read -r l || [ -n "$l" ]; do set -- $l; if [ "$1" = "$PA" ]; then x="$1 $2 $3 $4 $b $6 $7 $8 ${9:--}"; [ $# -ge 10 ] && { shift 9; x="$x $*"; }; echo "$x" >> "$t"; else echo "$l" >> "$t"; fi; done < "$PORTS"
    mv "$t" "$PORTS"; [ $PR_OK = 0 ] || ports_unlock
    set -- $PL
    log "porter path: $PA is mounted for the first time (pack $3, ported at $4, this boot $b)"
    [ $PR_OK = 1 ] && RCW=mounted SW=on && port_send "$VER" "port-$(port_app "$PA")-mounted-$(port_in8 "$6")" "$(port_detail)"
    return 0
}
ports_check() {
    local out rc names n k=0 s0= n0= set=
    out=$(boot_ask ports); rc=$?
    [ $rc -ne 0 ] || [ -n "$LP_WAITS" ] || rm -f "$STORE/ports-off" 2>/dev/null
    [ $rc -eq 13 ] || return 0
    names=; for n in $out; do case "$n" in ports=off:*) names=${n#ports=off:} ;; esac; done
    log "boot: a mounted port is switched off by the server ($names)"
    IFS=,; set -- $names; IFS=" 	
"
    for n in "$@"; do
        PA=${n%.odex}
        if port_line; then set -- $PL; RCW=off-mounted SW=off; [ $PR_OK = 1 ] && port_send "$VER" "port-$(port_app "$PA")-off-mounted-$(port_in8 "$6")" "$(port_detail)"; fi
    done
    [ -f "$PKG/tools/p/set" ] && read -r set < "$PKG/tools/p/set" 2>/dev/null
    [ -f "$STORE/ports-off" ] && { read -r k s0 n0 < "$STORE/ports-off"; case "$k" in ''|*[!0-9]*) k=0 ;; esac; [ "$s0 $n0" = "$set $names" ] || k=0; }
    if [ "$DECIDE_REPAIR" = 1 ] && [ $k -ge 2 ]; then
        log "boot: still mounted after $k repairs ($names): no repair is asked again"
        [ $k -gt 2 ] || { echo "3 $set $names" > "$STORE/ports-off" 2>/dev/null; report_line install "install: ports-off-stopped" "names=$names n=$k" "ports-off-stopped" || true; }
        return 0
    fi
    if [ "$DECIDE_REPAIR" = 1 ]; then
        REPAIR_RAN=; repair_once "ports-off:$names"
        [ -z "$REPAIR_RAN" ] || echo "$((k + 1)) $set $names" > "$STORE/ports-off" 2>/dev/null
    else log "boot: the repair of the switched-off ports is the boot service's (not in an install)"; fi
    return 0
}
nport_is_off() { flag_ready && flag_word hud_nport && [ "$FLAG_WORD" = 0 ]; }
list_damaged() { flag_ready && flag_word hud_nport && [ "$FLAG_WORD" = x ]; }
nport_off_check() {
    local l names= key= st= b0= k0= b
    [ -f "$PORTS" ] || return 0
    nport_is_off || return 0
    while IFS= read -r l || [ -n "$l" ]; do set -- $l; [ "$2" = 0 ] || continue; case " $l " in *" eng=nport+"*) names=${names:+$names,}$1; key=${key:+$key/}$1:$2:$3:$4 ;; esac; done < "$PORTS"
    [ -n "$names" ] || return 0
    [ -f "$STORE/nport-off" ] && read -r st b0 k0 < "$STORE/nport-off" 2>/dev/null
    b=$(boot_token)
    if [ -n "$k0" ] && [ "$k0" = "$key" ]; then
        log "boot: a port made by nport is still named while hud_nport is off ($names), after a repair for the same lines: not asked again"
        if [ "$st" = asked ] && [ "$b0" != "$b" ] && [ "$DECIDE_REPAIR" = 1 ]; then
            report_line install "install: nport-off-stopped" "names=$names" "nport-off-stopped" || true
            echo "stopped $b $key" > "$STORE/nport-off" 2>/dev/null
        fi
        return 0
    fi
    log "boot: a port made by nport is mounted while the server's hud_nport is off ($names): LivePatch builds it again without nport"
    if [ "$DECIDE_REPAIR" = 1 ]; then
        REPAIR_WAIT=; repair_once "nport-off:$names"
        [ -n "$REPAIR_WAIT" ] || echo "asked $b $key" > "$STORE/nport-off" 2>/dev/null || log "WARNING: STORE/nport-off could not be written: the same lines may be repaired again"
    else log "boot: the repair of the nport ports is the boot service's (not in an install)"; fi
    return 0
}
row_kind() {
    local row=${FW_ROWS#*"|/system/app/$1.odex|"} s
    [ "$row" != "$FW_ROWS" ] || { if was_left "$1"; then echo stock; else echo none; fi; return 0; }
    s=${row%%"|"*}; row=${row#*"|"}
    if [ "$s" = "${row%%"|"*}" ]; then echo stock; else echo ours; fi
}
bridge_half_check() {
    local l ok_apps= fail_apps= key= st= b0= k0= b cur_set= bo= bo_app=
    [ -f "$PKG/tools/p/set" ] && read -r cur_set < "$PKG/tools/p/set" 2>/dev/null
    [ -f "$STORE/bridge-off" ] && read -r bo < "$STORE/bridge-off" 2>/dev/null
    if [ -f "$PORTS" ]; then
        while IFS= read -r l || [ -n "$l" ]; do
            set -- $l
            case "$9" in *_bridge) ;; *) continue ;; esac
            [ -z "$cur_set" ] || [ "$8" = "$cur_set" ] || continue
            if [ "$2" = 0 ]; then
                ok_apps=${ok_apps:+$ok_apps,}$1
                key=${key:+$key/}$1:$2:$3:$4
            elif [ "$2" = 10 ]; then
                fail_apps=${fail_apps:+$fail_apps,}$1
            fi
        done < "$PORTS"
    fi
    if [ -n "$ok_apps" ]; then
        case "$bo" in "set=$cur_set "*) ;; *) [ -n "$fail_apps" ] || return 0 ;; esac
    else
        case "$bo" in "set=$cur_set app="?*) ;; *) return 0 ;; esac
        bo_app=${bo#set=$cur_set app=}; bo_app=${bo_app%% *}
        fw_table || return 0
        case "$(row_kind HKMC_DiPO):$(row_kind Iap2ServerApp):$(row_kind PhoneProjection)" in ours:stock:*|ours:*:stock|stock:*:ours) ;; *) return 0 ;; esac
        ok_apps="table"; key="table:$cur_set:$bo_app"
    fi
    [ -f "$STORE/bridge-half" ] && read -r st b0 k0 < "$STORE/bridge-half" 2>/dev/null
    b=$(boot_token)
    if [ -n "$k0" ] && [ "$k0" = "$key" ]; then
        [ "$st" = done ] && return 0
        log "boot: half-bridge still named ($ok_apps ok, fail=${fail_apps:-marker}) after repair for same lines: not asked again"
        if [ "$st" = asked ] && [ "$b0" != "$b" ] && [ "$DECIDE_REPAIR" = 1 ]; then
            report_line install "install: bridge-half-stopped" "ok=$ok_apps fail=${fail_apps:-marker}" "bridge-half-stopped" || true
            echo "stopped $b $key" > "$STORE/bridge-half" 2>/dev/null
        fi
        return 0
    fi
    log "boot: half-bridge detected ($ok_apps built bridge while peer failed: ${fail_apps:-$bo}): LivePatch repairs to close bridge"
    if [ "$DECIDE_REPAIR" = 1 ]; then
        REPAIR_WAIT=
        if repair_once "bridge-half:$ok_apps"; then
            echo "done $b $key" > "$STORE/bridge-half" 2>/dev/null || log "WARNING: STORE/bridge-half could not be written"
        elif [ -z "$REPAIR_WAIT" ]; then
            echo "asked $b $key" > "$STORE/bridge-half" 2>/dev/null || log "WARNING: STORE/bridge-half could not be written"
        fi
    else log "boot: the repair of the half-bridge is the boot service's (not in an install)"; fi
    return 0
}
kv_lines() { local l; for l in "$@"; do echo "$l"; done; }
repair_mark() { { kv_lines "pkg=$ID" "state=$1" "cause=$2" "boot=$3" "pid=$$" "at=$4" > "$REPAIR_RUN.tmp" && chmod 0600 "$REPAIR_RUN.tmp" && mv "$REPAIR_RUN.tmp" "$REPAIR_RUN"; } 2>/dev/null || { rm -f "$REPAIR_RUN.tmp"; return 1; }; }
REPAIR_RUN=$STORE/repair-running/$ID; REPAIR_LAST=$STORE/repair-last
MENU_INSTALL_MARK=$R/data/local/tmp/jmk-map-menu/install-running
REPAIR_STALL=${JMK_REPAIR_STALL:-120}; REPAIR_CAP=${JMK_REPAIR_CAP:-3600}
fsize() {
    local w prev=
    set -f
    for w in $(ls -ld "$1" 2>/dev/null); do
        case "$w" in [0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]|Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) set +f; echo "$prev"; return 0 ;; esac
        prev=$w
    done
    set +f
}
repair_progress() {
    local p l n=0 pids ui=
    pids=$(treepids "$1")
    for p in $pids; do
        { read -r l < "$R/proc/$p/stat"; } 2>/dev/null || continue
        set -- ${l##*") "}
        case "${12}${13}${14}${15}" in ''|*[!0-9-]*) continue ;; esac
        n=$((n + ${12} + ${13} + ${14} + ${15}))
    done
    if [ -r "$R/proc/locks" ]; then
        while IFS= read -r l || [ -n "$l" ]; do set -- $l; [ "$2" = "->" ] || continue; for p in $pids; do [ "$6" = "$p" ] && { echo wait; return 0; }; done; done < "$R/proc/locks"
    fi
    { read -r ui < "$R/data/nemesis/usb-session/ui.progress"; } 2>/dev/null
    echo "cpu=$n ui=$ui out=$(fsize "$STORE/repair.out") log=$(fsize "$R/data/nemesis/logs/livepatch-$ID.log") step=$(fsize "$R/data/nemesis/livepatch-$ID.log")"
}
mark_field() {
    local l
    [ -f "$1" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in "$2="*) echo "${l#*=}"; return 0 ;; esac; done < "$1"
    return 1
}
mark_valid() {
    local b p
    b=$(mark_field "$1" boot) && [ -n "$b" ] && [ "$b" = "$(boot_token)" ] || return 1
    p=$(mark_field "$1" pid); case "$p" in ''|*[!0-9]*) return 1 ;; esac
    [ -d "$R/proc/$p" ]
}
job_lock_holder() {
    local f=$R/data/nemesis/queue/job.lock ino l
    [ -f "$f" ] || return 1
    [ -r "$R/proc/locks" ] || { log "boot: repair: nemesis job.lock unreadable (no /proc/locks): the other busy checks decide"; return 1; }
    set -- $(ls -i "$f" 2>/dev/null); ino=$1
    case "$ino" in ''|*[!0-9]*) log "boot: repair: nemesis job.lock unreadable (ls -i gave no inode): the other busy checks decide"; return 1 ;; esac
    while IFS= read -r l || [ -n "$l" ]; do
        set -- $l
        [ "$2" = FLOCK ] || continue
        [ "${6##*:}" = "$ino" ] && { echo "$5"; return 0; }
    done < "$R/proc/locks"
    return 1
}
job_began() {
    local p l f
    [ -f "$R/data/nemesis/queue/job.lock" ] && [ -r "$R/proc/locks" ] || return 1
    p=$(job_lock_holder) || return 1
    case "$p" in ''|*[!0-9]*) return 1 ;; esac
    l=$(cat "$R/proc/$p/cmdline" 2>/dev/null)
    case "$l" in
        nemesisinstall*|*/nemesisinstall*|nemesisuninstall*|*/nemesisuninstall*|nemesisupdate*|*/nemesisupdate*|nemesiswipe*|*/nemesiswipe*) echo "$p"; return 0 ;;
        nemesisqueuerun*|*/nemesisqueuerun*) for f in "$R"/data/nemesis/queue/*.job; do [ -f "$f" ] && grep -q '^state=running' "$f" 2>/dev/null && { echo "$p"; return 0; }; done ;;
    esac
    return 1
}
repair_busy() {
    local f l p
    mark_valid "$MENU_INSTALL_MARK" && { echo "the menu installs"; return 0; }
    p=$(job_lock_holder) && { echo "nemesis job.lock held (pid $p)"; return 0; }
    for f in "$R"/data/nemesis/jmk-autoplay/repair-running/*; do
        [ -f "$f" ] && mark_valid "$f" || continue
        case "$(mark_field "$f" state)" in checking) continue ;; esac
        echo "AutoPlay repairs (${f##*/})"; return 0
    done
    for f in "$R"/data/nemesis/queue/*.job; do
        [ -f "$f" ] || continue
        while IFS= read -r l || [ -n "$l" ]; do case "$l" in state=queued|state=running) echo "NEMESIS queue ${f##*/} is ${l#state=}"; return 0 ;; esac; done < "$f"
    done
    for f in "$R"/proc/[0-9]*/cmdline; do
        [ -r "$f" ] || continue
        p=${f%/cmdline}; p=${p##*/}; [ "$p" = "$$" ] && continue
        l=$(cat "$f" 2>/dev/null)
        case "$l" in
            nemesisinstall*|*/nemesisinstall*|nemesisuninstall*|*/nemesisuninstall*|nemesisupdate*|*/nemesisupdate*|nemesiswipe*|*/nemesiswipe*|\
            nemesisqueuerun*|*/nemesisqueuerun*|nemesislivepatchrepair*|*/nemesislivepatchrepair*) echo "a nemesis job runs (pid $p)"; return 0 ;;
        esac
    done
    return 1
}
PARK_GUARD=${JMK_PARK_GUARD:-15}
AP_PARK=
AP_BOOT_KEY=boot
ap_says() {
    local bn=
    case "$2" in ''|*[!0-9]*) return 1 ;; esac
    { read -r bn < "$R/proc/sys/kernel/random/boot_id"; } 2>/dev/null
    [ -n "$1" ] && [ "$1" = "$bn" ] && grep -q jmkautoplay.AutoPlayDaemon "$R/proc/$2/cmdline" 2>/dev/null
}
AP_POWER=
ap_power() {
    local l p= b=
    AP_POWER=
    [ -r "$R/data/local/tmp/jmk-autoplay/status" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in power=up|power=down) AP_POWER=${l#power=} ;; pid=*) p=${l#pid=} ;; "$AP_BOOT_KEY="*) b=${l#*=} ;; esac; done < "$R/data/local/tmp/jmk-autoplay/status"
    [ -z "$AP_POWER" ] || [ -z "$b" ] || ! ev_on || ap_says "$b" "$p" || AP_POWER=
}
ap_park() {
    local l w= p= b=
    AP_PARK=
    ev_on && [ -r "$R/data/local/tmp/jmk-autoplay/status" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in park=p|park=not|park=unknown) w=${l#park=} ;; pid=*) p=${l#pid=} ;; "$AP_BOOT_KEY="*) b=${l#*=} ;; esac; done < "$R/data/local/tmp/jmk-autoplay/status"
    [ -n "$w" ] && ap_says "$b" "$p" || return 1
    AP_PARK=$w
}
park_ask() {
    if [ "$1" = hint ] && ap_park; then case "$AP_PARK" in p) PARK_OUT="park=p said by Wireless AutoPlay"; PARK_RC=0; return 0 ;; not) PARK_OUT="park=not said by Wireless AutoPlay"; PARK_RC=1; return 0 ;; esac; fi
    local f=$STORE/park.out pid t l mapd=$R/data/nemesis/apps/jmk-map-menu
    rm -f "$f" "$f.rc"
    if [ -n "$R" ]; then
        [ -z "$JMK_PARK_COUNT" ] || echo x >> "$JMK_PARK_COUNT"
        ( [ -z "$JMK_PARK_SLEEP" ] || { t=$(date +%s); while [ $(( $(date +%s) - t )) -lt "$JMK_PARK_SLEEP" ]; do :; done; }
           [ -z "$JMK_PARK_THEN_SRC" ] || cat "$JMK_PARK_THEN_SRC" > "$JMK_PARK_THEN_DST"
          kv_lines "ops: park start" "park=${JMK_PARK_WORD:-p} P=1 speed=0 believed=1 strict=1" "ops: park done rc=${JMK_PARK_RC:-0}" > "$f"; echo "${JMK_PARK_RC:-0}" > "$f.rc" ) &
    elif [ -f "$mapd/bin/mapmenu.dex" ]; then
        ( ANDROID_DATA=$mapd/var CLASSPATH=$mapd/bin/mapmenu.dex /system/bin/app_process /system/bin jmkmap.Ops park --strict > "$f" 2>/dev/null </dev/null; echo $? > "$f.rc" ) &
    else PARK_OUT="no menu"; PARK_RC=9; return 0; fi
    pid=$!; t=$(date +%s 2>/dev/null)
    while kill -0 "$pid" 2>/dev/null; do [ $(( $(date +%s 2>/dev/null) - t )) -lt "$PARK_GUARD" ] 2>/dev/null || break; sleep 1; done
    if kill -0 "$pid" 2>/dev/null; then killtree_hard "$pid"; wait "$pid" 2>/dev/null; PARK_OUT="no answer in $PARK_GUARD s (stopped)"; PARK_RC=124
    else wait "$pid" 2>/dev/null; PARK_RC=; PARK_OUT=; read -r PARK_RC < "$f.rc" 2>/dev/null; [ -n "$PARK_RC" ] || PARK_RC=99
        while IFS= read -r l || [ -n "$l" ]; do case "$l" in park=*) PARK_OUT=$l; break ;; esac; done < "$f" 2>/dev/null; fi
    rm -f "$f" "$f.rc"
    return 0
}
repair_park() {
    local n=0
    while :; do
        park_ask
        [ "$PARK_RC" = 2 ] && [ $n -lt 3 ] || break
        n=$((n + 1)); sleep 10
    done
    log "boot: repair: park: ${PARK_OUT:-no answer} (exit $PARK_RC)"
    case "$PARK_RC:$PARK_OUT" in 0:park=p|0:park=p\ *) return 0 ;; 1:*) return 1 ;; esac
    log "boot: repair: gear unknown: held to the next boot (not P)"
    return 1
}
port_marks_end() {
    local f l b w p id=
    { read -r id < "$R/proc/sys/kernel/random/boot_id"; } 2>/dev/null; [ -n "$id" ] || return 0
    for f in "$R/data/local/tmp/jmk-autoplay/porting"/*; do
        [ -f "$f" ] || continue
        b=; w=; while IFS= read -r l || [ -n "$l" ]; do case "$l" in boot=*) b=${l#boot=} ;; work=*) w=${l#work=} ;; esac; done < "$f"
        case "$w" in */data/local/tmp/jmk-hud-step.*) p=${w##*.} ;; *) continue ;; esac
        case "$p" in ''|*[!0-9]*) continue ;; esac
        [ "$b" = "$id" ] && [ ! -d "$R/proc/$p" ] && rm -f "${f:?}" && log "boot: the mark of the stopped port of ${f##*/} is ended (it does not count as one that broke off)"
    done
}
LP_WORKD=$R/data/nemesis/livepatch/work/$ID; STOPF=$STORE/repair-stop
plan_todo() {
    local l x tab='	'
    [ -f "$LP_WORKD/plan" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do x=${l#*"$tab"}; x=${x#*"$tab"}; x=${x#*"$tab"}; [ "${x%%"$tab"*}" != todo ] || return 0; done < "$LP_WORKD/plan"
    return 1
}
repair_stop() {
    local d p w tree
    { echo "$(boot_token) $1" > "$STOPF.tmp" && mv "$STOPF.tmp" "$STOPF"; } 2>/dev/null || log "WARNING: the stop mark could not be written: only the steps that run now are ended"
    tree=" $(echo $(treepids "$1")) "
    for d in "$R"/data/local/tmp/jmk-hud-step.*; do
        p=${d##*.}; w=; { read -r w < "$d/name"; } 2>/dev/null
        case "$w" in "odex "*|"lib "*|"recipes "*) ;; *) continue ;; esac
        case "$p" in ''|*[!0-9]*) continue ;; esac
        case "$tree" in *" $p "*) kill "$p" 2>/dev/null ;; esac
    done
}
repair_left() {
    ap_power; [ "$AP_POWER" != down ] || { echo "the key to be on"; return 0; }
    if ap_park; then case "$AP_PARK" in p) return 1 ;; not) echo "P from the menu"; return 0 ;; esac; fi
    [ "$1" -ge 60 ] 2>/dev/null && [ $(($1 % 60)) -lt 5 ] || return 1
    park_ask
    [ "$PARK_RC" = 1 ] && { echo "P from the menu"; return 0; }
    return 1
}
repair_once() {
    local why=$1 b t0 t1 tr0 pid rc n secs busy last moved now c why2 said jobmode reqb nch0 rw_b rw_m stopping kill2
    b=$(boot_token)
    if case "$why" in stale:*|fw:*|no-answer:*) list_damaged ;; *) false ;; esac; then
        REPAIR_WAIT="a good list of the server's switches"; log "boot: no repair: the list of server switches is damaged or cannot be read ($why)"
        report_line install "install: repair-deferred" "why=list cause=$why" "repair-deferred" || true; return 1
    fi
    if [ "$(cat "$STORE/repair-boot" 2>/dev/null)" = "$b" ]; then
        if [ -f "$STORE/repair-wait" ]; then
            read -r rw_b rw_m < "$STORE/repair-wait" 2>/dev/null
            [ "$rw_b" = "$b" ] && [ -n "$rw_m" ] && REPAIR_WAIT=$rw_m
        fi
        log "boot: the repair was asked in this boot already"; return 1
    fi
    rm -f "$STORE/repair-wait"
    boot_token > "$STORE/repair-boot" 2>/dev/null || log "WARNING: the repair mark could not be written: a second repair in this boot is possible"
    mkdir -p "${REPAIR_RUN%/*}" 2>/dev/null; chmod 0700 "${REPAIR_RUN%/*}" 2>/dev/null
    t0=$(date +%s 2>/dev/null)
    if ! repair_mark checking "$why" "$b" "$t0"; then
        rm -f "$REPAIR_RUN.tmp"; log "WARNING: the repair-running mark could not be written: the repair waits for the next boot"; return 1
    fi
    if busy=$(repair_busy); then
        rm -f "$REPAIR_RUN"; REPAIR_WAIT="busy: $busy"; echo "$b $REPAIR_WAIT" > "$STORE/repair-wait" 2>/dev/null; log "boot: repair deferred to the next boot: $busy ($why)"
        report_line install "install: repair-deferred" "why=busy cause=$why what=$busy" "repair-deferred" || true; return 1
    fi
    if ! repair_park; then
        rm -f "$REPAIR_RUN"; REPAIR_WAIT="P from the menu"; echo "$b $REPAIR_WAIT" > "$STORE/repair-wait" 2>/dev/null; log "boot: repair deferred to the next boot: not in P, or the gear could not be read ($why)"
        report_line install "install: repair-deferred" "why=notp cause=$why" "repair-deferred" || true; return 1
    fi
    rm -f "$STORE/repair-wait"
    repair_mark repairing "$why" "$b" "$t0" || log "WARNING: the repair mark could not say repairing (it still says checking)"
    if busy=$(repair_busy); then
        rm -f "$REPAIR_RUN"; REPAIR_WAIT="busy: $busy"; echo "$b $REPAIR_WAIT" > "$STORE/repair-wait" 2>/dev/null; log "boot: repair deferred to the next boot: $busy, seen after the P question ($why)"
        report_line install "install: repair-deferred" "why=busy cause=$why what=$busy" "repair-deferred" || true; return 1
    fi
    log "boot: nemesis livepatch repair $ID ($why)"
    rm -f "$STORE/repair.rc" "$STOPF" "$STOPF.tmp"; tr0=$(date +%s 2>/dev/null)
    rm -rf "${LP_WORKD:?}" 2>/dev/null
    case "$why" in ports-off:*|bridge-half:*|no-answer:bridge:*) jobmode= ;; *) jobmode=jmk-autoplay-hud-repair ;; esac
    reqb=0; [ -f "$REBOOT_REQ" ] && reqb=1
    nch0=$(grep -c "changed; reboot to apply" "$NEMESIS_LOG" 2>/dev/null); case "$nch0" in ''|*[!0-9]*) nch0=0 ;; esac
    [ -z "$jobmode" ] || log "boot: repair in NEMESIS's job mode: the change applies at the next boot, no app is stopped now"
    REPAIR_RAN=1
    ( if [ -n "$jobmode" ]; then NEMESIS_JOB=$jobmode "$NEMESIS_BIN" livepatch repair "$ID"; else "$NEMESIS_BIN" livepatch repair "$ID"; fi > "$STORE/repair.out" 2>&1; echo $? > "$STORE/repair.rc" ) &
    pid=$!; last=; moved=$tr0; why2=; said=$tr0; stopping=; kill2=
    while kill -0 "$pid" 2>/dev/null; do
        now=$(date +%s 2>/dev/null)
        if [ -z "$stopping" ]; then
            if c=$(job_began); then why2="a nemesis job began (pid $c)"; REPAIR_WAIT="busy: $why2"
            elif c=$(repair_left $((now - tr0))); then why2="it waits for $c"; REPAIR_WAIT=$c; fi
            if [ -n "$why2" ]; then stopping=1; repair_stop "$pid"; log "boot: repair: $why2: our steps are ended, NEMESIS ends by itself"; continue; fi
        fi
        c=$(repair_progress "$pid")
        if [ "$c" = wait ] || [ "$c" != "$last" ]; then last=$c; moved=$now; fi
        [ $((now - moved)) -lt "$REPAIR_STALL" ] 2>/dev/null || { kill2="no progress for $REPAIR_STALL s"; break; }
        [ $((now - tr0)) -lt "$REPAIR_CAP" ] 2>/dev/null || { kill2="past the $REPAIR_CAP s cap"; break; }
        [ $((now - said)) -lt 60 ] 2>/dev/null || { said=$now; log "boot: repair: still working ($((now - tr0)) s; $c)"; }
        sleep $([ -n "$stopping" ] && echo 1 || echo 5)
    done
    n=$(( $(date +%s 2>/dev/null) - tr0 )); rm -f "$STOPF"
    if [ -n "$kill2" ] && kill -0 "$pid" 2>/dev/null; then
        if plan_todo; then
            killtree_hard "$pid"; wait "$pid" 2>/dev/null; port_marks_end; rc=stopped; [ -n "$why2" ] && REPAIR_RAN=; why2=${why2:+$why2, }$kill2
            log "WARNING: nemesis livepatch repair $ID stopped with its whole tree: $why2 (after $n s; the old patches stay until the next repair)"
            report_line install "install: repair-cut" "cause=$why why=$why2 secs=$n" "repair-cut" || true
        else
            rc=left; why2=; REPAIR_WAIT=; rm -f "$STORE/repair-wait"
            log "WARNING: nemesis livepatch repair $ID: $kill2, and nothing is left to make: it is in its last part and is not stopped"
            report_line install "install: repair-left" "cause=$why why=$kill2 secs=$n" "repair-left" || true
        fi
    else
        wait "$pid" 2>/dev/null; read -r rc < "$STORE/repair.rc" 2>/dev/null; case "$rc" in ''|*[!0-9]*) rc=unknown ;; esac
        if [ -n "$stopping" ] && [ "$rc" = 0 ]; then why2=; REPAIR_WAIT=; log "boot: repair: every step was over already: it ended whole ($n s)"
        elif [ -n "$stopping" ]; then
            port_marks_end; rc=stopped; REPAIR_RAN=; echo "$b $REPAIR_WAIT" > "$STORE/repair-wait" 2>/dev/null
            log "boot: nemesis livepatch repair $ID ended before its commit: $why2 (after $n s; what is mounted stays)"
            report_line install "install: repair-cut" "cause=$why why=$why2 secs=$n" "repair-cut" || true
        fi
    fi
    rm -f "$STORE/repair.rc" "$STORE/repair.out"
    [ -z "$jobmode" ] || repair_job_after "$reqb" "$nch0" "$why"
    t1=$(date +%s 2>/dev/null); case "$t0$t1" in ''|*[!0-9]*) secs=? ;; *) secs=$((t1 - t0)) ;; esac
    rm -f "$REPAIR_RUN"
    kv_lines "rc=$rc" "secs=$secs" "cause=$why" "boot=$b" "at=$t1" > "$REPAIR_LAST" 2>/dev/null
    [ "$rc" = 0 ] && return 0
    case "$rc" in stopped|left) ;; *) log "WARNING: nemesis livepatch repair $ID failed (exit $rc)" ;; esac
    return 1
}
repair_dir_ensure() { mkdir -p "${REPAIR_RUN%/*}" 2>/dev/null; chmod 0700 "${REPAIR_RUN%/*}" 2>/dev/null; [ -d "${REPAIR_RUN%/*}" ] || log "WARNING: the repair marks' folder could not be made (the menu cannot watch it)"; return 0; }
REBOOT_REQ=$R/data/nemesis/queue/reboot.req; NEMESIS_LOG=$R/data/nemesis/nemesis.log; NEMESIS_TOKEN=$R/dev/.nemesis-boot
repair_job_after() {
    local n1 d line tok=
    n1=$(grep -c "changed; reboot to apply" "$NEMESIS_LOG" 2>/dev/null); case "$n1" in ''|*[!0-9]*) n1=0 ;; esac
    d=$((n1 - $2)); [ "$d" -ge 0 ] 2>/dev/null || d=0
    log "boot: repair (job mode): NEMESIS says $d target(s) changed; reboot to apply"
    [ -f "$REBOOT_REQ" ] || return 0
    if [ "$1" = 1 ]; then log "boot: repair: a reboot request was there before the repair: left as it is"; return 0; fi
    read -r line < "$REBOOT_REQ" 2>/dev/null; read -r tok < "$NEMESIS_TOKEN" 2>/dev/null
    if [ -n "$tok" ] && [ "$line" = "reboot $tok" ]; then
        if rm -f "$REBOOT_REQ" 2>/dev/null && [ ! -f "$REBOOT_REQ" ]; then log "boot: repair: our reboot request removed (the change applies at the next boot by itself)"; return 0; fi
        log "WARNING: boot: repair: our reboot request could not be removed: the next NEMESIS queue run reboots the car at its end"
        report_line install "install: repair-reboot-req-left" "cause=$3 why=not removed" "repair-reboot-req-left" || true; return 0
    fi
    log "boot: repair: a reboot request that is not ours is there ($line): left as it is"
    report_line install "install: repair-reboot-req-left" "cause=$3 why=not ours" "repair-reboot-req-left" || true
}
repair_mark_sweep() {
    local b c
    [ -f "$REPAIR_RUN" ] || return 0
    b=$(mark_field "$REPAIR_RUN" boot)
    [ -n "$b" ] && [ "$b" = "$(boot_token)" ] && return 0
    c=$(mark_field "$REPAIR_RUN" cause); rm -f "$REPAIR_RUN" "$REPAIR_RUN.tmp"
    log "boot: a repair of an earlier boot did not end (power cut?): its mark is dropped (cause=$c)"
    report_line install "install: repair-cut" "cause=power was=$c boot=${b%"${b#????????}"}" "repair-cut-power" || true
}
STALE_MAX=2; [ -z "$R" ] || STALE_MAX=${JMK_STALE_MAX:-2}
stale_repair() {
    local k=0 b n n0=; b=$(boot_token)
    for n in $1 ""; do [ -z "$n" ] || waiting "$n" || break; done
    [ -n "$n" ] || { log "boot: $1 waits for the restart: no repair is asked"; return 0; }
    [ -f "$STORE/stale-asked" ] && { read -r k n0 < "$STORE/stale-asked"; case "$k" in ''|*[!0-9]*) k=0; n0= ;; esac; }
    [ "$n0" = "$1" ] || k=0
    if [ "$k" -ge "$STALE_MAX" ]; then
        REASON="$REASON (repaired $STALE_MAX times and still stale: not asked again)"
        if [ "$k" -eq "$STALE_MAX" ]; then
            echo "$((k + 1)) $1" > "$STORE/stale-asked" 2>/dev/null
            log "boot: still stale after $k repairs ($1): no repair is asked again"
            report_line install "install: stale-repair-stopped" "names=$1 n=$k boot=${b%"${b#????????}"}" "stale-repair-stopped" || true
        fi
        return 0
    fi
    REPAIR_WAIT=
    repair_once "stale:$1" || { [ -z "$REPAIR_WAIT" ] || REASON="$REASON (the repair waits for $REPAIR_WAIT)"; return 0; }
    k=$((k + 1)); echo "$k $1" > "$STORE/stale-asked" 2>/dev/null
    report_line install "install: stale-repair-asked" "names=$1 n=$k boot=${b%"${b#????????}"}" "stale-repair-asked" || true
}
NA_MAX=3
na_names() { local f; NA=; for f in "$STORE/no-answer"/*; do [ -f "$f" ] && NA=${NA:+$NA }${f##*/}; done; [ -n "$NA" ]; }
na_ours() { local a; fw_table || return 0; for a in HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection; do [ "$(row_kind $a)" = ours ] && return 0; done; return 1; }
na_check() {
    local k=0 s0= set= bo= br= ok=
    REASON="waiting for a repair: ${NA} got no answer at the install"; na_ours || STATE=checking
    [ "$DECIDE_REPAIR" = 1 ] || return 0
    [ -f "$PKG/tools/p/set" ] && read -r set < "$PKG/tools/p/set" 2>/dev/null
    [ -f "$STORE/na-asked" ] && { read -r k s0 < "$STORE/na-asked"; case "$k" in ''|*[!0-9]*) k=0 ;; esac; [ "$s0" = "$set" ] || k=0; }
    if [ "$k" -ge $NA_MAX ]; then
        [ "$STATE" != checking ] || STATE=failed
        REASON="$REASON (asked again $NA_MAX times: not any more)"
        [ "$k" -gt $NA_MAX ] || { echo "$((k + 1)) $set" > "$STORE/na-asked" 2>/dev/null; log "boot: still no answer for $NA after $k repairs: no repair is asked again"; report_line install "install: no-answer-stopped" "names=$NA n=$k" "no-answer-stopped" || true; }
        return 0
    fi
    [ -f "$STORE/bridge-off" ] && read -r bo < "$STORE/bridge-off" 2>/dev/null
    case "$bo" in *" why=no answer for "*) br=bridge:; rm -f "$STORE/bridge-off" "$STORE/bridge-half" ;; *) bo= ;; esac
    REPAIR_WAIT=; REPAIR_RAN=
    log "boot: $NA stayed stock at the install for want of an answer: built again"
    repair_once "no-answer:$br$NA" && ok=1
    if [ -z "$REPAIR_RAN" ]; then
        [ -z "$bo" ] || [ -f "$STORE/bridge-off" ] || echo "$bo" > "$STORE/bridge-off" 2>/dev/null
        [ -z "$REPAIR_WAIT" ] || REASON="$REASON (the repair waits for $REPAIR_WAIT)"
        return 0
    fi
    echo "$((k + 1)) $set" > "$STORE/na-asked" 2>/dev/null
    report_line install "install: no-answer-repair" "names=$NA n=$((k + 1)) ok=${ok:-0}" "no-answer-repair" || true
    [ -n "$ok" ] || return 0
    if [ -n "$br" ]; then STATE=active; REASON=; else boot_token > "$BOOT_FILE" 2>/dev/null; STATE=reboot; REASON=; fi
}
stale_fixed() {
    local n k
    [ -f "$STORE/stale-asked" ] || return 0
    read -r k n < "$STORE/stale-asked"; rm -f "$STORE/stale-asked"
    case "$k" in ''|*[!0-9]*) k=0 ;; esac; [ "$k" -le "$STALE_MAX" ] || k=$STALE_MAX
    log "boot: no longer stale after $k repair(s) ($n)"
    report_line install "install: stale-repaired" "names=$n n=$k" "stale-repaired" || true
}
GOOD_FW=$STORE/good-fw
FW_FILE=$STORE/fw-repair
FW_WAITF=$STORE/fw-wait
LP_TABLE=$R/data/nemesis/livepatch/table
FW_MAX=2; FW_PEND=; FW_WHY=; FW_APPS=; FW_NOW=; FW_ROWS=; FW_BAD=; FW_N=0; FW_CLOSED=; FW_HELD=; REPAIR_RAN=
is_hex() { [ ${#1} = "$2" ] || return 1; case "$1" in *[!0-9a-f]*) return 1 ;; esac; return 0; }
fw_on() { ! flag_is_off hud_fw_repair; }
fw_seen() { FW_SEEN=; [ -f "$GOOD_FW" ] && IFS= read -r FW_SEEN < "$GOOD_FW" 2>/dev/null; FW_NOW=$(getprop ro.build.fingerprint); }
fw_good() {
    fw_seen; [ -n "$FW_NOW" ] && [ "$FW_NOW" != "$FW_SEEN" ] || return 0
    { echo "$FW_NOW" > "$GOOD_FW.tmp" && mv "$GOOD_FW.tmp" "$GOOD_FW"; } 2>/dev/null || { rm -f "$GOOD_FW.tmp" 2>/dev/null; log "WARNING: STORE/good-fw could not be written: a firmware update would not be seen"; }
}
fw_wait() {
    { kv_lines "boot=$(boot_token)" "state=$1" "pid=$$" > "$FW_WAITF.tmp" && mv "$FW_WAITF.tmp" "$FW_WAITF"; } 2>/dev/null || rm -f "$FW_WAITF.tmp" 2>/dev/null
}
fw_early() {
    fw_seen
    if [ -n "$FW_SEEN" ] && [ -n "$FW_NOW" ] && [ "$FW_SEEN" != "$FW_NOW" ] && fw_on; then fw_wait look; else rm -f "$FW_WAITF" 2>/dev/null; fi
}
fw_table() {
    local t o s m k x n=0 nl='
'
    FW_ROWS=; FW_BAD=
    [ -f "$LP_TABLE" ] && [ -r "$LP_TABLE" ] || { FW_BAD=missing; return 1; }
    while :; do
        t=; o=; s=; m=; k=; x=
        IFS=' ' read -r t o s m k x || { [ -z "$t" ] || FW_BAD=cut; break; }
        n=$((n + 1))
        case "$t" in /*) ;; *) FW_BAD=format; break ;; esac
        case "$o" in /data/nemesis/livepatch/*) ;; *) FW_BAD=format; break ;; esac
        { [ "$s" = - ] || is_hex "$s" 32; } && is_hex "$m" 32 && { [ -z "$k" ] || is_hex "$k" 40; } && [ -z "$x" ] || { FW_BAD=format; break; }
        case " $FW_TARGETS " in *" $t "*) FW_ROWS="$FW_ROWS|$t|$s|$m|$nl" ;; esac
    done < "$LP_TABLE"
    [ -n "$FW_BAD" ] || [ $n -gt 0 ] || FW_BAD=empty
    [ -z "$FW_BAD" ]
}
fw_onpurpose() {
    local a=${1##*/} n i rest l
    [ "$2" = "$3" ] && return 0
    a=${a%.odex}
    if [ -f "$STORE/ports-pass" ]; then while read -r n i rest; do [ "${n%.odex}" = "$a" ] && [ "$i" = "$2" ] && return 0; done < "$STORE/ports-pass"; fi
    if nport_is_off && [ -f "$PORTS" ]; then while IFS= read -r l || [ -n "$l" ]; do case " $l " in "  $a "*|" $a "*) case " $l " in *" eng=nport+"*) return 0 ;; esac ;; esac; done < "$PORTS"; fi
    return 1
}
fw_judge() {
    local t row s m live
    FW_WHY=; FW_APPS=
    fw_seen
    if [ -z "$FW_NOW" ]; then FW_WHY="the firmware word cannot be read"
    elif [ -z "$FW_SEEN" ]; then FW_WHY="no good boot is on record"
    elif [ "$FW_NOW" = "$FW_SEEN" ]; then FW_WHY="the firmware is the one of the last good boot"
    elif ! fw_on; then FW_WHY="hud_fw_repair is off"
    else case "$LP_HEAD" in *wrapper=1*) ;; *) FW_WHY="NEMESIS's wrapper is off" ;; esac; fi
    if [ -z "$FW_WHY" ] && ! fw_table; then FW_WHY="NEMESIS's table is not usable ($FW_BAD)"; report fw-table "$FW_BAD"; fi
    if [ -z "$FW_WHY" ]; then for t in $FW_TARGETS; do
        [ "$(target_state "$t")" = unmounted ] || continue
        row=${FW_ROWS#*"|$t|"}; [ "$row" != "$FW_ROWS" ] || { FW_WHY="no table row for ${t##*/}"; break; }
        s=${row%%"|"*}; row=${row#*"|"}; m=${row%%"|"*}
        [ -f "$R$t" ] && [ -r "$R$t" ] || { FW_WHY="${t##*/} is not there or cannot be read"; break; }
        live=$(md5_of "$R$t"); is_hex "$live" 32 || { FW_WHY="${t##*/} could not be read"; break; }
        is_hex "$s" 32 || { FW_WHY="${t##*/} has no stock md5 in the table: whether the firmware changed it cannot be told"; break; }
        [ "$live" != "$s" ] || { FW_WHY="${t##*/} is down but its stock file is the one it was built from (broken, not a firmware update)"; break; }
        fw_onpurpose "$t" "$s" "$m" && continue
        t=${t##*/}; FW_APPS=${FW_APPS:+$FW_APPS,}${t%.odex}
    done; fi
    [ -n "$FW_WHY" ] || [ -n "$FW_APPS" ] || FW_WHY="nothing of ours was in the targets that are down"
    [ -z "$FW_WHY" ] && return 0
    FW_APPS=; log "boot: not taken as a firmware update: $FW_WHY"; return 1
}
fw_count() {
    local f= n= w= rest
    FW_N=0; FW_CLOSED=
    [ -f "$FW_FILE" ] || return 0
    { IFS= read -r f; read -r n w rest; } < "$FW_FILE" 2>/dev/null
    [ "$f" = "$FW_NOW" ] || return 0
    case "$n" in ''|*[!0-9]*) FW_N=$FW_MAX; FW_CLOSED=1; return 0 ;; esac
    FW_N=$n; { [ "$n" -ge $FW_MAX ] || [ "$w" != started ]; } && FW_CLOSED=1
    return 0
}
fw_put() {
    local f= l=
    { kv_lines "$FW_NOW" "$1" > "$FW_FILE.tmp" && mv "$FW_FILE.tmp" "$FW_FILE"; } 2>/dev/null || { rm -f "$FW_FILE.tmp" 2>/dev/null; return 1; }
    sync
    { IFS= read -r f; IFS= read -r l; } < "$FW_FILE" 2>/dev/null
    [ "$f" = "$FW_NOW" ] && [ "$l" = "$1" ]
}
fw_power() { ap_power; echo "$AP_POWER"; }
fw_held() {
    local b
    case "$(fw_power)" in up) ;; down) echo "the key to be on"; return 0 ;; *) echo "the power word"; return 0 ;; esac
    b=$(repair_busy) && { echo "busy: $b"; return 0; }
    park_ask hint
    case "$PARK_RC:$PARK_OUT" in 0:park=p|0:park=p\ *) return 1 ;; esac
    echo "P from the menu"; return 0
}
fw_try() {
    local h n w
    FW_PEND=; fw_count
    if [ -n "$FW_CLOSED" ]; then
        log "boot: the firmware changed, but its repair was made already ($FW_N start(s)): not again"
        report fw-repair-closed "starts=$FW_N apps=$FW_APPS"; fw_wait done; return 1
    fi
    if h=$(fw_held); then
        REPAIR_WAIT=$h; FW_PEND=1; fw_wait wait
        [ "$h" = "$FW_HELD" ] || log "firmware: $FW_APPS down after a firmware update: the repair waits for $h"
        FW_HELD=$h; return 0
    fi
    n=$((FW_N + 1)); FW_HELD=
    fw_put "$n started" || { log "WARNING: firmware: the count could not be written: no repair"; fw_wait done; return 0; }
    rm -f "$STORE/bridge-off" "$STORE/bridge-half" "$STORE/repair-boot" 2>/dev/null
    REPAIR_WAIT=; REPAIR_RAN=
    if repair_once "fw:$FW_APPS"; then w=ok; else w=failed; fi
    if [ -z "$REPAIR_RAN" ]; then
        fw_put "$FW_N started"
        if [ -n "$REPAIR_WAIT" ]; then FW_PEND=1; fw_wait wait; else fw_wait done; fi
        return 0
    fi
    fw_put "$n done $w" || log "WARNING: firmware: the result could not be written"
    report_line install "install: fw-repair" "word=$w start=$n apps=$FW_APPS" "fw-repair" || true
    log "firmware: repair $w (start $n of $FW_MAX, $FW_APPS)"
    if [ $w = ok ]; then
        boot_token > "$BOOT_FILE" 2>/dev/null; STATE=reboot; REASON=
    fi
    fw_wait done
    return 0
}
decide() {
    local prof rc a l apps libs miss= unm= t k st ts phr naw= noted=
    NO_ANSWER=; LIB_DOWN=; STOCK_APPS=
    STATE=; REASON=; PROFILE=; PATCHED=; KNOBS=; LP_HEAD=; TARGETS=; TOGGLE=no; REPAIR_WAIT=
    NAVI_PRI=no; STOCKOFF=no; SLANES=no
    LPST=$("$NEMESIS_BIN" livepatch status 2>/dev/null)
    local _rem=$LPST _nl='
'
    while [ -n "$_rem" ]; do
        case "$_rem" in *"$_nl"*) l=${_rem%%"$_nl"*}; _rem=${_rem#*"$_nl"} ;; *) l=$_rem; _rem= ;; esac
        case "$l" in *wrapper=*) LP_HEAD=$l; break ;; esac; [ -n "$LP_HEAD" ] || LP_HEAD=$l
    done
    LP_HEAD=${LP_HEAD:0:80}
    ! lp_safe || { SAFE=1; STATE=safe; REASON="NEMESIS LivePatch safe mode is on: the stock files are shown"; return 0; }
    SAFE=0
    FW_ROWS=; lp_left
    boot_all
    prof=$(lp_profile); rc=$?
    PROFILE=$(pv profile "$prof")
    if [ $rc -ne 0 ] || [ -z "$PROFILE" ] || [ "$PROFILE" = none ]; then
        if first_boot_after_install && { { [ $rc -ne 0 ] && [ $rc -ne 10 ]; } || case "$prof" in *"could not be read"*) true ;; *) false ;; esac; }; then PROFILE=; STATE=reboot; REASON=; return 0; fi
        case "$prof" in *"the code could not be read"*) PROFILE=; STATE=failed; REASON="the code of this unit's stock apps could not be read (no answer, even after a retry): the firmware was not judged"; return 0 ;; esac
        case "$prof" in *"could not be read"*) PROFILE=; STATE=failed; REASON="the stock files could not be read (nemesis livepatch stock failed): the firmware was not judged"; return 0 ;; esac
        PROFILE=
        if [ $rc -ne 0 ] && [ $rc -ne 10 ]; then NO_ANSWER=1; STATE=checking; REASON="Wireless AutoPlay gave no answer: the firmware was not judged"; return 0; fi
        for t in $FW_TARGETS; do [ "$(target_state "$t")" = unmounted ] && unm="$unm ${t##*/}"; done
        if [ -n "$unm" ] && [ "$DECIDE_REPAIR" = 1 ] && ! first_boot_after_install; then
            STATE=failed; REASON="LivePatch took these down at boot:$unm"
            fw_judge && fw_try && return 0
        fi
        STATE=locked; REASON="no patch for this firmware: its stock code is in no profile"; return 0
    fi
    KNOB_KEYS=; k=${prof#*" knobs="}; [ "$k" = "$prof" ] || KNOB_KEYS=${k%" via="*}
    for k in $KNOB_KEYS; do KNOBS="$KNOBS,$k"; done; KNOBS=${KNOBS#,}
    if [ -z "$LPST" ]; then STATE=failed; REASON="nemesis livepatch status gave nothing"; return 0; fi
    apps=$(pv apps "$prof"); libs=$(pv libs "$prof")
    IFS=,; set -- $apps; IFS=" 	
"
    for a in "$@"; do
        ts=$(target_state "/system/app/$a.odex"); if was_left "$a"; then TARGETS="$TARGETS $a=stock"; else TARGETS="$TARGETS $a=$ts"; fi
        case "$ts" in
            mounted) case " $LP_NOTED " in *" $a "*) noted="$noted $a" ;; esac; PATCHED="$PATCHED,$(tag_of "$a")"; PA=$a; if port_line && port_none; then STOCK_APPS=${STOCK_APPS:+$STOCK_APPS,}$a; elif ! was_left "$a" && ! waiting "$a"; then port_mounted; fi ;;
            unmounted) unm="$unm $a" ;;
            *) miss="$miss $a" ;;
        esac
    done
    for a in HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection; do
        case ",$apps," in *,$a,*) continue ;; esac
        [ "$(target_state "/system/app/$a.odex")" = mounted ] && sent_back $a || continue
        [ $a != PhoneProjection ] || PATCHED="$PATCHED,$(tag_of "$a")"
        STOCK_APPS=${STOCK_APPS:+$STOCK_APPS,}$a
    done
    IFS=,; set -- $libs; IFS=" 	
"
    for a in "$@"; do ts=$(target_state "/system/lib/$a"); TARGETS="$TARGETS $a=$ts"; case "$ts" in mounted) PATCHED="$PATCHED,$(tag_of "$a")" ;; unmounted) LIB_DOWN="$LIB_DOWN $a" ;; esac; done
    for a in libCarPlayCore.so libCarPlayAudio.so libiap2session.so; do [ "$(target_state "/system/lib/$a")" = mounted ] && PATCHED="$PATCHED,$(tag_of "$a")"; done
    PATCHED=${PATCHED#,}
    if [ -n "$unm" ]; then
        if [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ]; then STATE=reboot; REASON=""; else STATE=failed; REASON="LivePatch took these down at boot:$unm"; fi
        [ "$STATE" = failed ] && [ "$DECIDE_REPAIR" = 1 ] && fw_judge && fw_try && return 0
        [ "$STATE" = failed ] && [ "$DECIDE_REPAIR" = 1 ] && { ports_check; nport_off_check; bridge_half_check; }
        return 0
    fi
    if [ -n "$miss" ]; then
        if [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ]; then STATE=reboot; REASON=""; else STATE=failed; REASON="not mounted after the reboot:$miss"; fi
        [ "$STATE" = failed ] && [ "$DECIDE_REPAIR" = 1 ] && { ports_check; nport_off_check; bridge_half_check; }
        return 0
    fi
    st=$(boot_ask stale); rc=$?
    if [ $rc -eq 12 ]; then
        local st_raw=${st#stale=} st_names st_bpopen=0
        case "$st_raw" in
            *" kind=bpopen") st_bpopen=1; st_names=${st_raw%" kind=bpopen"} ;;
            *) st_names=$st_raw ;;
        esac
        checked_out "$st_names"
        [ "$CK_LEFT" = "$st_names" ] || log "boot: stock on purpose, the build failed the on-car check:$(for a in $st_names; do case " $CK_LEFT " in *" $a "*) ;; *) echo -n " $a" ;; esac; done)"
        st_names=$CK_LEFT; [ -n "$st_names" ] || rc=0
    fi
    naw=
    if na_names; then
        case $rc in 0|12) naw=1; [ $rc = 0 ] || for a in $st_names; do case " $NA " in *" $a "*) ;; *) naw= ;; esac; done; [ -z "$naw" ] || rc=0 ;; esac
    else rm -f "$STORE/na-asked" 2>/dev/null; fi
    if [ -n "$noted" ] && [ $rc -ne 12 ] && [ -z "$naw" ]; then t=; for a in $noted; do canary_code "$a" || t="$t $a"; done; noted=$t; fi
    if [ -n "$noted" ] && [ $rc -ne 12 ] && [ -z "$naw" ]; then
        STATE=failed; REASON="not mounted after the reboot:$noted"
        [ "$DECIDE_REPAIR" = 1 ] && { ports_check; nport_off_check; bridge_half_check; }
        return 0
    fi
    if [ $rc -eq 0 ] && [ -n "$LP_WAITS" ] && [ "$(cat "$STORE/repair-boot" 2>/dev/null)" = "$(boot_token)" ] && [ "$(mark_field "$STATUS" state)" = failed ]; then
        t=$(mark_field "$STATUS" reason)
        case "$t" in "mounted result is stale: "*) STATE=failed; REASON=$t; ports_check; return 0 ;; esac
    fi
    if [ $rc -eq 12 ]; then
        if [ "$st_bpopen" = 1 ]; then
            STATE=active
            REASON="bridge update waiting for repair: $st_names"
            [ "$DECIDE_REPAIR" = 1 ] && stale_repair "$st_names"
        else
            STATE=failed; REASON="mounted result is stale: $st_names is the stock file, not our build. Run nemesis livepatch repair $ID, or install a newer version"
            ports_check
            [ "$DECIDE_REPAIR" = 1 ] && stale_repair "$st_names"
            return 0
        fi
    else
        STATE=active; REASON=""
        [ -z "$naw" ] || na_check
    fi
    phr=1; phone_reader_ok "$apps" && phr=0
    [ $phr -eq 0 ] && TOGGLE=ok
    navi_pri_cap "$apps" $phr
    slanes_cap "$apps"
    cpscale_cap "$apps"
    fplay_cap "$apps"
    [ "$DECIDE_REPAIR" = 1 ] && [ $rc -eq 0 ] && [ -z "$naw" ] && [ -z "$LP_WAITS" ] && stale_fixed
    if [ -n "$LIB_DOWN" ] && ! first_boot_after_install; then
        REASON="LivePatch took these down at boot:$LIB_DOWN"; log "boot: $REASON"
        [ "$DECIDE_REPAIR" = 1 ] && fw_judge && fw_try && return 0
    fi
    ports_check
    nport_off_check
    bridge_half_check
}
ours_mounted() { local t; [ -n "$LPST" ] || return 0; for t in $FW_TARGETS; do [ "$(target_state "$t")" = mounted ] && return 0; done; return 1; }
