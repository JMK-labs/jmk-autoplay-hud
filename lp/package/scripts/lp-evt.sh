# AGPL-3.0 (see LICENSE and NOTICE.md).
EVT_DIR=$STORE/evt
EVT_SEEN=$EVT_DIR/seen
EVT_PID=$STORE/evt.pid
EVT_LPID=$STORE/evt.logcat.pid
evt_plain() { case "$1" in ''|*[!a-z0-9-]*) return 1 ;; esac; [ ${#1} -le 24 ]; }
evt_day() {
    local d m dd y mm
    set -- $(date)
    [ $# -ge 6 ] || return 1
    m=$2; dd=$3; eval "y=\${$#}"
    case "$m" in Jan) mm=01 ;; Feb) mm=02 ;; Mar) mm=03 ;; Apr) mm=04 ;; May) mm=05 ;; Jun) mm=06 ;; Jul) mm=07 ;; Aug) mm=08 ;; Sep) mm=09 ;; Oct) mm=10 ;; Nov) mm=11 ;; Dec) mm=12 ;; *) return 1 ;; esac
    case "$dd" in ?) dd=0$dd ;; esac
    case "$y$dd" in *[!0-9]*) return 1 ;; esac
    [ "$y" -ge 2026 ] || return 1
    echo "$y$mm$dd"
}
evt_add() {
    local day cur=0 f
    day=$(evt_day) || return 0
    mkdir -p "$EVT_DIR/$day" 2>/dev/null || return 0
    f=$EVT_DIR/$day/$1
    [ -f "$f" ] && read -r cur < "$f"
    case "$cur" in ''|*[!0-9]*) cur=0 ;; esac
    echo $((cur + $2)) > "$f"
}
GUIDE_LAST=; GUIDE_LAST_S=0
guide_time() {
    local d
    if [ "$GUIDE_LAST" = "$1" ]; then
        d=$((SECONDS - GUIDE_LAST_S))
        if [ "$d" -ge 1 ] && [ "$d" -le 10 ]; then evt_add "gdur.$1" "$d"; fi
    fi
    GUIDE_LAST=$1; GUIDE_LAST_S=$SECONDS
}
evt_mark() {
    local ts= last= f
    case "$1" in [0-9][0-9]-[0-9][0-9]\ [0-9][0-9]:[0-9][0-9]:[0-9][0-9].[0-9][0-9][0-9]\ *) ts=${1%%[A-Z]/*}; ts=${ts% } ;; esac
    mkdir -p "$EVT_SEEN" 2>/dev/null
    f=$EVT_SEEN/$2-last
    if [ -n "$ts" ]; then
        [ -f "$f" ] && read -r last < "$f"
        if [ -n "$last" ] && ! [ "$ts" \> "$last" ]; then return 1; fi
        echo "$ts" > "$f"
    fi
    return 0
}
evt_lstale() {
    evt_mark "$1" lstale || return 0
    evt_add "lstale.cp" 1
}
evt_lhold() {
    local r=${1#*cp lane: hold } w
    w=${r%% *}
    case "$w" in held|replay|expire|drop|clear) ;; *) return 0 ;; esac
    evt_mark "$1" "lhold-$w" || return 0
    evt_add "lstale.$w" 1
}
evt_slsh() {
    local rest=${1#*SLSH: } w p= e= a= b= r= u= br= day f n=0
    for w in $rest; do
        case "$w" in path=*) p=${w#path=} ;; eng=*) e=${w#eng=} ;; app=*) a=${w#app=} ;; b=*) b=${w#b=} ;; r=*) r=${w#r=} ;; u=*) u=${w#u=} ;; br=*) br=${w#br=} ;; esac
    done
    case "$p" in A|B) ;; *) return 0 ;; esac
    case "$e" in v1|v2) ;; *) return 0 ;; esac
    evt_plain "$a" || return 0
    case "$b" in 40|70|150|300) ;; *) return 0 ;; esac
    case "$r" in exact|wide|narrow|part|miss|none|nocmp|nostock) ;; *) return 0 ;; esac
    evt_mark "$1" "slsh-$p-$e" || return 0
    day=$(evt_day) || return 0
    f=$EVT_DIR/$day/slsh.$p.$e.$a.$b.$r
    if [ ! -f "$f" ]; then
        for w in "$EVT_DIR/$day"/slsh.*; do [ -f "$w" ] && n=$((n + 1)); done
        [ $n -lt 120 ] || return 0
    fi
    evt_add "slsh.$p.$e.$a.$b.$r" 1
    evt_slsh_lanes "$EVT_DIR/$day/slsh+.s.$p.$e.$a" "$u"
    evt_slsh_branch "$EVT_DIR/$day/slsh+.w.$p.$e.$a" "$br" "$r"
}
evt_slshd() {
    local rest=${1#*SLSHD: } w a= b= s= m= er= day f n=0
    for w in $rest; do
        case "$w" in app=*) a=${w#app=} ;; b=*) b=${w#b=} ;; src=*) s=${w#src=} ;; m=*) m=${w#m=} ;; err=*) er=${w#err=} ;; esac
    done
    evt_plain "$a" || return 0
    case "$b" in 40|70|150|300) ;; *) return 0 ;; esac
    case "$s" in lane|turn) ;; *) return 0 ;; esac
    case "$m" in phone|stock|off) ;; *) return 0 ;; esac
    case "$er" in d20|d50|d100|dfar|nodm) ;; *) return 0 ;; esac
    evt_mark "$1" "slshd" || return 0
    day=$(evt_day) || return 0
    f=$EVT_DIR/$day/slshd.$a.$b.$s.$m.$er
    if [ ! -f "$f" ]; then
        for w in "$EVT_DIR/$day"/slshd.*; do [ -f "$w" ] && n=$((n + 1)); done
        [ $n -lt 80 ] || return 0
    fi
    evt_add "slshd.$a.$b.$s.$m.$er" 1
}
evt_slhold() {
    local w e= l=none
    for w in ${1#*SLanes: hold }; do case "$w" in end=*) e=${w#end=} ;; last=clear|last=pic) l=${w#last=} ;; esac; done
    case "$e" in passed|dist|cap|turn|new|cleared|off|owner|nothread|err) ;; *) return 0 ;; esac
    evt_mark "$1" slhold || return 0
    evt_add "slhold.$e.$l" 1
}
evt_slsh_lanes() {
    local use ug un uw bad n1=0 n2=0 n3=0 n4=0 n5=0 n6=0 w
    case "$2" in *[!0-9\;]*) return 0 ;; [0-9]\;[0-9]\;[0-9]\;[0-9]\;[01]) ;; *) return 0 ;; esac
    w=$2; use=${w%%;*}; w=${w#*;}; ug=${w%%;*}; w=${w#*;}; un=${w%%;*}; w=${w#*;}; uw=${w%%;*}; bad=${w#*;}
    [ -f "$1" ] && read -r n1 n2 n3 n4 n5 n6 < "$1"
    case "$n1" in ''|*[!0-9]*) n1=0 ;; esac
    case "$n1$n2$n3$n4$n5$n6" in *[!0-9]*) n1=0 ;; esac
    [ -n "$n6" ] && [ "$n1" != 0 ] || { n1=0; n2=0; n3=0; n4=0; n5=0; n6=0; }
    echo "$((n1 + 1)) $((n2 + bad)) $((n3 + use)) $((n4 + ug)) $((n5 + un)) $((n6 + uw))" > "$1"
}
evt_slsh_branch() {
    local l= w o= n nw k=0 hit= add=0
    evt_plain "$2" || return 0
    [ "$3" = narrow ] && add=1
    [ -f "$1" ] && IFS= read -r l < "$1"
    while [ -n "$l" ]; do
        w=${l%% *}; case "$l" in *" "*) l=${l#* } ;; *) l= ;; esac
        slsh_item "$w" || continue
        n=${w#*:}; nw=${n#*:}; n=${n%%:*}
        if [ "${w%%:*}" = "$2" ]; then hit=1; n=$((n + 1)); nw=$((nw + add)); fi
        o="$o${o:+ }${w%%:*}:$n:$nw"; k=$((k + 1))
    done
    if [ -z "$hit" ]; then [ $k -lt 16 ] || return 0; o="$o${o:+ }$2:1:$add"; fi
    echo "$o" > "$1"
}
slsh_item() {
    local n
    case "$1" in *:*:*:*) return 1 ;; *:*:*) ;; *) return 1 ;; esac
    evt_plain "${1%%:*}" || return 1
    n=${1#*:}; case "${n%%:*}" in ''|*[!0-9]*) return 1 ;; esac
    case "${n#*:}" in ''|*[!0-9]*) return 1 ;; esac
    return 0
}
evt_slsh_more() {
    local f k p e a s w x y
    for f in "$1"/slsh+.w.* "$1"/slsh+.s.*; do
        [ -f "$f" ] || continue
        k=${f##*/slsh+.}; case "$k" in s.*) k=${k#s.}; [ -f "$1/slsh+.w.$k" ] && continue ;; *) k=${k#w.} ;; esac
        p=${k%%.*}; a=${k#*.}; e=${a%%.*}; a=${a#*.}
        s=; w=; x=
        [ -f "$1/slsh+.w.$k" ] && IFS= read -r x < "$1/slsh+.w.$k"
        while [ -n "$x" ]; do y=${x%% *}; case "$x" in *" "*) x=${x#* } ;; *) x= ;; esac; slsh_item "$y" && w="$w${w:+,}$y"; done
        x=; [ -f "$1/slsh+.s.$k" ] && IFS= read -r x < "$1/slsh+.s.$k"
        case "$x" in *[!0-9\ ]*|*" "*" "*" "*" "*" "*" "*) ;; [0-9]*" "[0-9]*" "[0-9]*" "[0-9]*" "[0-9]*" "[0-9]*) while [ -n "$x" ]; do s="$s${s:+;}${x%% *}"; case "$x" in *" "*) x=${x#* } ;; *) x= ;; esac; done ;; esac
        [ -z "$s$w" ] || echo "path=$p eng=$e app=$a${s:+ s=$s}${w:+ w=$w}"
    done
    local n_ sb_ ss_ sm_
    for f in "$1"/slshd.*; do
        [ -f "$f" ] || continue
        n_=; read -r n_ < "$f"
        case "$n_" in ''|*[!0-9]*) continue ;; esac
        k=${f##*/slshd.}
        a=${k%%.*}; k=${k#*.}; sb_=${k%%.*}; k=${k#*.}; ss_=${k%%.*}; k=${k#*.}; sm_=${k%%.*}
        echo "dist=1 app=$a b=$sb_ src=$ss_ m=$sm_ err=${k#*.} n=$n_"
    done
}
evt_text() {
    local w site= ch= u16= u8= day f n=0
    for w in $1; do
        case "$w" in chars=*) ch=${w#chars=} ;; utf16=*) u16=${w#utf16=} ;; utf8=*) u8=${w#utf8=} ;; *) [ -n "$site" ] || site=$w ;; esac
    done
    case "$site" in turn|cross|dest|hud) ;; *) return 0 ;; esac
    for w in "$ch" "$u16" "$u8"; do
        case "$w" in ''|*[!0-9-]*) return 0 ;; esac
        [ ${#w} -le 4 ] || return 0
    done
    [ "$site" != cross ] || { XC_CH=$ch; XC_U8=$u8; XC_AT=$SECONDS; }
    day=$(evt_day) || return 0
    mkdir -p "$EVT_DIR/$day" 2>/dev/null || return 0
    f=$EVT_DIR/$day/text.$site.$ch.$u16.$u8
    [ -f "$f" ] && return 0
    for w in "$EVT_DIR/$day"/text.*; do [ -f "$w" ] && n=$((n + 1)); done
    [ $n -lt 80 ] || return 0
    echo 1 > "$f"
    mkdir -p "${LOG%/*}" 2>/dev/null
    echo "$(date) text: $site chars=$ch utf16=$u16 utf8=$u8" >> "$LOG" 2>/dev/null
    return 0
}
GUIDE=$STORE/guide
GUIDE_KINDS="left right straight uturn slight_left slight_right sharp_left sharp_right roundabout off_left off_right on_ramp keep_left keep_right change_hwy fork_left fork_right merge arrive ferry none"
GPID=; GSTART=
guide_write() {
    local tmp=$GUIDE.tmp now
    if [ -n "$6" ] && [ "$6" != "$GPID" ]; then GPID=$6; GSTART=; ! proc_start "$6" || GSTART=$PST; fi
    mkdir -p "$STORE" 2>/dev/null
    now=$(date +%s)
    if [ "$1" = guiding ]; then
        { echo "v=1"; echo "state=guiding"; echo "proj=$2"; echo "kind=$3"; echo "m=$4"; echo "exit=$5"; echo "t=$now"; [ -z "$6" ] || [ -z "$GSTART" ] || echo "app=$6.$GSTART"; } > "$tmp" 2>/dev/null || return 1
    else
        GPID=; GSTART=
        { echo "v=1"; echo "state=ended"; echo "t=$now"; } > "$tmp" 2>/dev/null || return 1
    fi
    chmod 0644 "$tmp" 2>/dev/null
    mv "$tmp" "$GUIDE"
}
guide_expire() {
    local l st= t= a=
    [ -f "$GUIDE" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do
        case "$l" in state=*) st=${l#state=} ;; t=*) t=${l#t=} ;; app=*) a=${l#app=} ;; esac
    done < "$GUIDE"
    [ "$st" = guiding ] || return 0
    case "$a" in ''|*[!0-9.]*) ;; *.*) if ev_on && ! proc_lives "${a%%.*}" "${a#*.}"; then guide_write ended; log "guide: the app that guided is gone (pid ${a%%.*})"; return 0; fi ;; esac
    case "$t" in ''|*[!0-9]*) guide_write ended; return 0 ;; esac
    [ $(( $(date +%s) - t )) -lt 20 ] || { guide_write ended; log "guide: expired"; }
}
RING0=$STORE/ring.0; RING1=$STORE/ring.1; RING_N=0; RING_MAX=3000
RING_SNAP=20
RG_SNAP=10
ring_snap() {
    local f=$1 l n=0 r=0 i=0 j=0 m
    [ -f "$f" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in *" Turn: navi "*|*" Turn snap: navi "*) ;; *" Turn: "*|*" Turn snap: "*) n=$((n + 1)) ;; *" EVT cp-rg "*|*" Rg snap: "*) r=$((r + 1)) ;; esac; done < "$f"
    [ $n -gt 0 ] || [ $r -gt 0 ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do
        case "$l" in
            *" Turn: navi "*|*" Turn snap: navi "*) continue ;;
            *" Turn: "*|*" Turn snap: "*)
                i=$((i + 1)); [ $i -gt $((n - RING_SNAP)) ] || continue
                case "$l" in *" Turn snap: "*) m=$l ;; *) m="${l%% Turn: *} Turn snap: ${l#* Turn: }" ;; esac ;;
            *" EVT cp-rg "*|*" Rg snap: "*)
                j=$((j + 1)); [ $j -gt $((r - RG_SNAP)) ] || continue
                case "$l" in *" Rg snap: "*) m=$l ;; *) m="${l%% EVT cp-rg *} Rg snap: EVT cp-rg ${l#* EVT cp-rg }" ;; esac ;;
            *) continue ;;
        esac
        echo "$m" >> "$RING0" 2>/dev/null && RING_N=$((RING_N + 1))
    done < "$f"
    return 0
}
ring_open() {
    local l= n=0
    mkdir -p "$STORE" 2>/dev/null
    if [ -f "$RING0" ]; then
        while IFS= read -r l; do n=$((n + 1)); done < "$RING0"
        if [ -n "$l" ]; then
            echo "" >> "$RING0" 2>/dev/null
            n=$((n + 1))
        fi
        if [ $n -ge $RING_MAX ]; then
            mv "$RING0" "$RING1" 2>/dev/null
            : > "$RING0" 2>/dev/null && chmod 0644 "$RING0" 2>/dev/null
            RING_N=0
            ring_snap "$RING1"
            return 0
        fi
        chmod 0644 "$RING0" 2>/dev/null
        RING_N=$n
        return 0
    fi
    : > "$RING0" 2>/dev/null && chmod 0644 "$RING0" 2>/dev/null
    RING_N=0
    ring_snap "$RING1"
}
ring_line() {
    local line=$1 msg pre pid t now max=200
    case "$line" in *"/JMKHUD"*"): "*) ;; *) return 0 ;; esac
    msg=${line#*"): "}
    [ "$msg" != "$line" ] || return 0
    case "$msg" in
        "SLanes: "*|"EVT sl-sh "*) max=320 ;;
        "EVT "*|"cp lanes:"*|"cp lane:"*|"Route:"*|"Guide end"*|"Text: "*|"Near: "*|"Bar: "*|"Turn: "*|"Word: "*|"TBT_CLEAR"*) ;;
        *) return 0 ;;
    esac
    [ ${#msg} -le $max ] || return 0
    pre=${line%%"/JMKHUD"*}
    case "$pre" in [0-9]*) set -- $pre; t="$1 $2" ;; *) t=- ;; esac
    pid=${line#*"/JMKHUD"}; pid=${pid#*"("}; pid=${pid%%")"*}
    set -- $pid; pid=$1
    case "$pid" in ''|*[!0-9]*) pid=0 ;; esac
    now=$(date +%s)
    [ -f "$RING0" ] || { : > "$RING0" 2>/dev/null && chmod 0644 "$RING0" 2>/dev/null; }
    echo "$now $t $pid $msg" >> "$RING0" 2>/dev/null
    RING_N=$((RING_N + 1))
    if [ $RING_N -ge $RING_MAX ]; then
        mv "$RING0" "$RING1" 2>/dev/null
        : > "$RING0" 2>/dev/null && chmod 0644 "$RING0" 2>/dev/null
        RING_N=0
        ring_snap "$RING1"
    fi
    return 0
}
trig_cap() {
    case "$1" in
        frozen|stuck-near|type-unknown|hook-error) echo 3 ;;
        jump|reuse|step|end-moving|flicker|lane-hold|lane-grey|lane-flip|drop-moving) echo 2 ;;
    esac
}
trig_num() { case "$1" in ''|*[!0-9]*) echo 0 ;; *) [ ${#1} -le 10 ] && echo "$1" || echo 0 ;; esac; }
trig_handle() {
    local code=$1 proj=$2 age=$3 cap day cdir d cnt=0 tot=0 now last=0 n=0 tmp
    cap=$(trig_cap "$code")
    [ -n "$cap" ] || return 0
    case "$proj" in cp|aa) ;; *) proj=- ;; esac
    age=$(trig_num "$age")
    evt_add "trig.$code.$proj" 1
    day=$(evt_day) || return 0
    cdir=$STORE/cap/$day
    for d in "$STORE"/cap/*; do [ -d "$d" ] && [ "$d" != "$cdir" ] && rm -rf "$d"; done
    mkdir -p "$cdir" 2>/dev/null || return 0
    [ -f "$cdir/$code" ] && read -r cnt < "$cdir/$code"
    [ -f "$cdir/total" ] && read -r tot < "$cdir/total"
    cnt=$(trig_num "$cnt"); tot=$(trig_num "$tot")
    [ $cnt -lt $cap ] || return 0
    [ $tot -lt 6 ] || return 0
    now=$(date +%s)
    [ -f "$STORE/capture.last" ] && read -r last < "$STORE/capture.last"
    last=$(trig_num "$last")
    [ $last -le $now ] || last=0
    [ $((now - last)) -ge 600 ] || return 0
    [ -f "$STORE/capture.n" ] && read -r n < "$STORE/capture.n"
    n=$(trig_num "$n"); n=$((n + 1))
    tmp=$STORE/capture.tmp
    { echo "v=1"; echo "n=$n"; echo "reason=$code"; echo "t=$now"; echo "proj=$proj"; echo "age=$age"; } > "$tmp" 2>/dev/null || return 0
    chmod 0644 "$tmp" 2>/dev/null
    echo "$n" > "$STORE/capture.n"
    mv "$tmp" "$STORE/capture"
    { echo "n=$n"; echo "t=$now"; echo "reason=$code"; echo "proj=$proj"; echo "age=$age"; echo "due=$((now + 45))"; } > "$STORE/capture.pending" 2>/dev/null
    echo $((cnt + 1)) > "$cdir/$code"; echo $((tot + 1)) > "$cdir/total"; echo "$now" > "$STORE/capture.last"
    log "capture: marker n=$n reason=$code proj=$proj age=$age"
    return 0
}
CAP_BEFORE=90; CAP_AFTER=45; CAP_MAX=7000; CAP_PRE=4300; CAP_POST=2500; CAP_GUIDE_S=3
evt_emit_line() {
    if [ -n "${KSH_VERSION:-}" ]; then
        print -r -- "$1"
    elif [ "$(echo '\nx')" != '\nx' ]; then
        local _s=$1 _o=
        while :; do
            case "$_s" in
                *\\*) _o="${_o}${_s%%\\*}\\\\"; _s=${_s#*\\} ;;
                *) _o="${_o}${_s}"; break ;;
            esac
        done
        echo "$_o"
    else
        echo "$1"
    fi
}
capture_flush() {
    local PEND=$STORE/capture.pending n= t= reason= proj= age= due= k v now box f l ep r pid msg gk rel line pre= post= body sep tmp name lb_cp= lb_ph= lb_tr= lbn= lbe=0 bn lgk= lge=0 pl ql prebud postbud
    [ -f "$PEND" ] || return 0
    while IFS== read -r k v || [ -n "$k" ]; do
        case "$k" in n) n=$v ;; t) t=$v ;; reason) reason=$v ;; proj) proj=$v ;; age) age=$v ;; due) due=$v ;; esac
    done < "$PEND"
    case "$n$t$due" in ''|*[!0-9]*) rm -f "$PEND"; return 0 ;; esac
    [ -n "$t" ] && [ -n "$due" ] && [ -n "$n" ] || { rm -f "$PEND"; return 0; }
    case "$reason" in ''|*[!a-z-]*) rm -f "$PEND"; return 0 ;; esac
    now=$(date +%s)
    [ "$now" -ge "$due" ] || return 0
    box=$R/data/local/tmp/jmk-map-menu/outbox
    case "$VER" in ''|*[!0-9.]*) rm -f "$PEND"; return 0 ;; esac
    sep='\n'
    for f in "$RING1" "$RING0"; do
        [ -f "$f" ] || continue
        while IFS= read -r l || [ -n "$l" ]; do
            ep=${l%% *}
            case "$ep" in ''|*[!0-9]*) continue ;; esac
            [ "$ep" -ge $((t - CAP_BEFORE)) ] && [ "$ep" -le $((t + CAP_AFTER)) ] || continue
            case "$l" in *'"'*|*'\'*) continue ;; esac
            r=${l#* }
            case "$r" in
                "- "*) r=${r#- } ;;
                [0-9]*) r=${r#* }; r=${r#* } ;;
                *) continue ;;
            esac
            pid=${r%% *}; msg=${r#* }
            case "$msg" in
                "Turn snap: "*) continue ;;
                "Rg snap: "*) continue ;;
                "Bar: phone bar"*)
                    [ "$msg" = "$lb_ph" ] && continue
                    lb_ph=$msg; bn=${msg#Bar: phone bar }; lbn=${bn%% *}; lbe=$ep ;;
                "Bar: cp broadcast"*)
                    bn=${msg#Bar: cp broadcast bar }; bn=${bn%% *}
                    [ "$msg" = "$lb_cp" ] && continue
                    lb_cp=$msg
                    [ "$bn" = "$lbn" ] && [ $((ep - lbe)) -lt 5 ] && continue ;;
                "Bar: trap frame"*)
                    bn=${msg#*with bar }; bn=${bn%% *}
                    [ "$msg" = "$lb_tr" ] && continue
                    lb_tr=$msg
                    [ "$bn" = "$lbn" ] && [ $((ep - lbe)) -lt 5 ] && continue ;;
                "EVT guide "*)
                    gk=${msg%% m=*}
                    [ "$gk" = "$lgk" ] && [ $((ep - lge)) -lt $CAP_GUIDE_S ] && continue
                    lgk=$gk; lge=$ep ;;
            esac
            rel=$((ep - t)); [ $rel -gt 0 ] && rel=+$rel
            line="$rel $pid $msg"
            if [ "$ep" -le "$t" ]; then pre="$pre$sep$line"; else post="$post$sep$line"; fi
        done < "$f"
    done
    pl=${#pre}; ql=${#post}; prebud=$CAP_PRE; postbud=$CAP_POST
    if [ $pl -lt $prebud ]; then postbud=$((CAP_MAX - pl)); elif [ $ql -lt $postbud ]; then prebud=$((CAP_MAX - ql)); fi
    while [ ${#pre} -gt $prebud ]; do
        case "$pre" in *"$sep"*"$sep"*) pre=${pre#*"$sep"}; pre=$sep${pre#*"$sep"} ;; *) pre=; break ;; esac
    done
    while [ ${#post} -gt $postbud ]; do
        case "$post" in *"$sep"*"$sep"*) post=${post%"$sep"*} ;; *) post=; break ;; esac
    done
    body=$pre$post
    if [ -d "$box" ]; then
        tmp=$box/.$ID-hud-cap-$$.tmp; name=$box/$ID-hud-capture-$n.json
        evt_emit_line "{\"kind\":\"jmk-report\",\"type\":\"hud\",\"app\":\"$ID\",\"ver\":\"$VER\",\"msg\":\"hud capture $reason n=$n\",\"detail\":\"reason=$reason n=$n t=$t proj=$proj age=$age ver=$VER fmt=2$body\",\"at\":$(date +%s)000}" > "$tmp" 2>/dev/null && { chmod 0644 "$tmp"; mv "$tmp" "$name"; } || rm -f "$tmp"
        log "capture: report n=$n reason=$reason lines=${#body}"
    fi
    rm -f "$PEND"
    return 0
}
gapd_bucket() {
    local v=$1 neg=
    case "$v" in -1) return 0 ;; -*) neg=1; v=${v#-} ;; esac
    case "$v" in ''|*[!0-9]*) return 0 ;; esac
    [ ${#v} -le 6 ] || return 0
    if [ "$v" -le 50 ]; then evt_add aastep.gapd.near 1; elif [ -n "$neg" ]; then evt_add aastep.gapd.below 1; else evt_add aastep.gapd.above 1; fi
    return 0
}
evt_line() {
    case "$1" in *JMKHUD*"Text: "*) evt_text "${1#*Text: }"; return 0 ;; esac
    case "$1" in *JMKHUD*"cp lane: cleared stale lanes of maneuver "*) evt_lstale "$1"; return 0 ;; esac
    case "$1" in *JMKHUD*"cp lane: hold "*) evt_lhold "$1"; return 0 ;; esac
    case "$1" in *JMKHUD*"SLanes: hold end="*) evt_slhold "$1"; return 0 ;; esac
    case "$1" in *JMKHUD*"SLSH: "*) evt_slsh "$1"; return 0 ;; esac
    case "$1" in *JMKHUD*"SLSHD: "*) evt_slshd "$1"; return 0 ;; esac
    local kind rest w why= proj= trig= tcode= tage= n=1 app= seq= pid= gst= gk= gm= gx= last=0 f key res= lay= ty= ang= ms= bk= wh= st= had= cwhat= cdpi= cbuf= cval= cask= cw= ch= cpct= ceff= cspl= cch= cmode= crd= rel= lane= pic= slot= got= tcap= thr= tcr= thb= tcb=
    case "$1" in
        *"EVT trigger "*) kind=trig; rest=${1#*EVT trigger } ;;
        *"EVT guide "*) kind=guide; rest=${1#*EVT guide } ;;
        *"EVT ar-speed "*) kind=arspeed; rest=${1#*EVT ar-speed } ;;
        *"EVT aa-end "*) kind=aaend; rest=${1#*EVT aa-end } ;;
        *"EVT aa-conn "*) kind=aaconn; rest=${1#*EVT aa-conn } ;;
        *"EVT cp-turn "*) kind=turn; rest=${1#*EVT cp-turn } ;;
        *"EVT cp-desc "*) kind=desc; rest=${1#*EVT cp-desc } ;;
        *"EVT cp-resub-first "*) kind=resubfirst; rest=${1#*EVT cp-resub-first } ;;
        *"EVT cp-resub "*) kind=resub; rest=${1#*EVT cp-resub } ;;
        *"EVT tbt-end "*) kind=end; rest=${1#*EVT tbt-end } ;;
        *"EVT cp-lanes "*) kind=lanes; rest=${1#*EVT cp-lanes } ;;
        *"EVT vals "*) kind=vals; rest=${1#*EVT vals } ;;
        *"EVT facility "*) kind=facility; rest=${1#*EVT facility } ;;
        *"EVT text-cmp "*) kind=textcmp; rest=${1#*EVT text-cmp } ;;
        *"EVT release "*) kind=release; rest=${1#*EVT release } ;;
        *"EVT cp-raw "*) kind=raw; rest=${1#*EVT cp-raw } ;;
        *"EVT out-sum "*) kind=outsum; rest=${1#*EVT out-sum } ;;
        *"EVT eff-sum "*) kind=effsum; rest=${1#*EVT eff-sum } ;;
        *"EVT aastep-sum "*) kind=aasum; rest=${1#*EVT aastep-sum } ;;
        *"EVT aastep "*) kind=aastep; rest=${1#*EVT aastep } ;;
        *"EVT aafp "*) kind=aafp; rest=${1#*EVT aafp } ;;
        *"EVT cp-scale "*) kind=cpscale; rest=${1#*EVT cp-scale } ;;
        *) return 0 ;;
    esac
    for w in $rest; do
        case "$w" in why=*) why=${w#why=} ;; proj=*) proj=${w#proj=} ;; lane=*) lane=${w#lane=} ;; pic=*) pic=${w#pic=} ;; slot=*) slot=${w#slot=} ;; got=*) got=${w#got=} ;; trig=*) trig=${w#trig=} ;; n=*) n=${w#n=} ;; app=*) app=${w#app=} ;; seq=*) seq=${w#seq=} ;; cap=*) tcap=${w#cap=} ;; hr=*) thr=${w#hr=} ;; cr=*) tcr=${w#cr=} ;; hb=*) thb=${w#hb=} ;; cb=*) tcb=${w#cb=} ;; pid=*) pid=${w#pid=} ;; res=*) res=${w#res=} ;; layout=*) lay=${w#layout=} ;; type=*) ty=${w#type=} ;; where=*) wh=${w#where=} ;; st=*) st=${w#st=} ;; had=*) had=${w#had=} ;; what=*) cwhat=${w#what=} ;; dpi=*) cdpi=${w#dpi=} ;; buf=*) cbuf=${w#buf=} ;; val=*) cval=${w#val=} ;; asked=*) cask=${w#asked=} ;; w=*) cw=${w#w=} ;; h=*) ch=${w#h=} ;; pct=*) cpct=${w#pct=} ;; eff=*) ceff=${w#eff=} ;; split=*) cspl=${w#split=} ;; ch=*) cch=${w#ch=} ;; mode=*) cmode=${w#mode=} ;; state=*) gst=${w#state=} ;; kind=*) gk=${w#kind=} ;; m=*) gm=${w#m=} ;; rel=*) rel=${w#rel=} ;; exit=*) gx=${w#exit=} ;; road=*) crd=${w#road=} ;; code=*) tcode=${w#code=} ;; age=*) tage=${w#age=} ;; angle=*) ang=${w#angle=} ;; ms=*) ms=${w#ms=} ;; esac
    done
    case "$seq" in ''|*[!0-9]*) return 0 ;; esac
    case "$pid" in ''|*[!0-9]*) return 0 ;; esac
    case "$n" in ''|*[!0-9]*) return 0 ;; esac
    case "$kind" in raw|turn|desc|resub|resubfirst|arspeed|aaend|aaconn|guide|trig|release|facility|vals|textcmp|outsum|effsum|aastep|aasum|aafp|cpscale) ;; *) evt_plain "$proj" || return 0 ;; esac
    mkdir -p "$EVT_SEEN" 2>/dev/null
    f=$EVT_SEEN/$(boot_token)-$pid
    [ -f "$f" ] && read -r last < "$f"
    case "$last" in ''|*[!0-9]*) last=0 ;; esac
    [ "$seq" -gt "$last" ] || return 0
    echo "$seq" > "$f"
    case "$kind" in
        trig) trig_handle "$tcode" "$proj" "$tage"; return 0 ;;
        guide)
            case "$gst" in
                ended) GUIDE_LAST=; guide_write ended ;;
                guiding)
                    case "$proj" in cp|aa) ;; *) return 0 ;; esac
                    case " $GUIDE_KINDS " in *" $gk "*) ;; *) return 0 ;; esac
                    case "$gm" in ''|*[!0-9]*) return 0 ;; esac
                    [ ${#gm} -le 5 ] || return 0
                    case "$gx" in ''|*[!0-9]*) return 0 ;; esac
                    [ ${#gx} -le 2 ] || return 0
                    guide_time "$proj"
                    guide_write guiding "$proj" "$gk" "$gm" "$gx" "$pid" ;;
            esac
            return 0 ;;
        desc)
            case "$gk" in underpass|overpass|tunnel|none) ;; *) return 0 ;; esac
            case "${crd:-none}" in underpass|overpass|tunnel|none) ;; *) return 0 ;; esac
            evt_plain "$app" || app=unknown
            case "$ty" in ''|*[!0-9]*) return 0 ;; esac
            [ ${#ty} -le 2 ] || return 0
            case "$ang" in none) ;; *) case "${ang#-}" in ''|*[!0-9]*) return 0 ;; esac; [ ${#ang} -le 4 ] || return 0 ;; esac
            evt_add "desc.$gk.${crd:-none}.$app.$ty.$ang" 1
            return 0 ;;
        turn)
            case "$ty" in ''|*[!0-9]*) return 0 ;; esac
            [ ${#ty} -le 2 ] || return 0
            case "$ang" in none) ;; *) case "${ang#-}" in ''|*[!0-9]*) return 0 ;; esac; [ ${#ang} -le 4 ] || return 0 ;; esac
            evt_add "turn.$ty.$ang" 1
            return 0 ;;
        aaconn)
            for w in "$cdpi" "$cbuf" "$cval" "$cask" "$cw" "$cch" "$cmode"; do
                case "$w" in ''|-) continue ;; esac
                case "$w" in *[!0-9]*) return 0 ;; esac
                [ ${#w} -le 4 ] || return 0
            done
            case "$cwhat" in
                start) [ -n "$cdpi" ] && [ -n "$cbuf" ] || return 0; evt_add "aaconn.start.$cdpi.$cbuf" 1 ;;
                dpi) [ -n "$cval" ] && [ -n "$cask" ] && [ -n "$cw" ] || return 0; evt_add "aaconn.dpi.$cval.$cask.$cw" 1 ;;
                buf) [ -n "$cval" ] && [ -n "$cask" ] && [ -n "$cch" ] && [ -n "$cmode" ] || return 0; evt_add "aaconn.buf.$cval.$cask.$cch.$cmode" 1 ;;
            esac
            return 0 ;;
        aaend)
            case "$wh" in status|release|stop) ;; *) return 0 ;; esac
            case "$st" in -) ;; ''|*[!0-9]*) return 0 ;; *) [ ${#st} -le 2 ] || return 0 ;; esac
            case "$had" in 0|1) ;; *) return 0 ;; esac
            evt_add "aaend.$wh.$st.$had" 1
            return 0 ;;
        vals)
            case "$slot" in a|l|r|s|w|x) ;; *) return 0 ;; esac
            case "$got" in 0|1) ;; *) return 0 ;; esac
            evt_add "vals.$slot.got$got" 1
            return 0 ;;
        textcmp)
            case "$res" in same|prefix|diff) ;; *) return 0 ;; esac
            case "$tcap" in 0|1) ;; *) return 0 ;; esac
            case "$thr$tcr$thb$tcb" in [01][01][01][01]) ;; *) return 0 ;; esac
            rp=0; [ "$thr" = 1 ] || [ "$tcr" = 1 ] && rp=1
            bd=0; [ "$thb" = 1 ] || [ "$tcb" = 1 ] && bd=1
            evt_add "textcmp.$res.$tcap.$rp.$bd" 1
            return 0 ;;
        facility)
            case "$pic" in 81|82|84|85|87|88|90|91|178|183) ;; *) return 0 ;; esac
            case "$proj" in cp|aa) ;; *) return 0 ;; esac
            evt_add "facility.$pic.$proj" 1
            return 0 ;;
        release)
            case "$rel" in would|done) ;; *) return 0 ;; esac
            case "$proj" in cp|aa) ;; *) return 0 ;; esac
            evt_add "release.$rel.$proj" 1
            [ "$lane" = 1 ] && evt_add "release.$rel.$proj.lane" 1
            [ "$why" = nostep ] && evt_add "release.$rel.$proj.nostep" 1
            return 0 ;;
        arspeed)
            case "$res" in ok|fail) evt_add "arspeed.$res" 1 ;; esac
            return 0 ;;
        outsum)
            case "$proj" in cp|aa) ;; *) return 0 ;; esac
            for w in $rest; do
                case "$w" in frames=*|dir=*|hudpic=*|text=*|end=*|rej=*|late=*|pass=*|back=*|fclr=*|wait=*) ;; *) continue ;; esac
                n=${w#*=}
                case "$n" in ''|*[!0-9]*) continue ;; esac
                [ ${#n} -le 6 ] || continue
                [ "$n" -gt 0 ] || continue
                evt_add "out.$proj.${w%%=*}" "$n"
            done
            return 0 ;;
        effsum)
            case "$proj" in cp|aa) ;; *) return 0 ;; esac
            for w in $rest; do
                case "$w" in in=*|out=*|skip=*|badturn=*|baddist=*|badunit=*|zero=*|bad=*) ;; *) continue ;; esac
                n=${w#*=}
                case "$n" in ''|*[!0-9]*) continue ;; esac
                [ ${#n} -le 6 ] || continue
                [ "$n" -gt 0 ] || continue
                evt_add "eff.$proj.${w%%=*}" "$n"
            done
            return 0 ;;
        cpscale)
            case "$cw" in ''|*[!0-9]*) cw=0 ;; esac
            case "$ch" in ''|*[!0-9]*) ch=0 ;; esac
            case "$cpct" in 100|80|70|50) ;; *) return 0 ;; esac
            case "$ceff" in 100|80|70|50) ;; *) return 0 ;; esac
            case "$cspl" in 0|1) ;; *) cspl=0 ;; esac
            case "$res" in ok|ok_kill|reverted|norevert_seen|norevert_nostock) ;; *) return 0 ;; esac
            evt_add "cpscale.${cw}.${cpct}.${ceff}.${cspl}.${res}" 1
            if [ "$res" = reverted ]; then
                local box=$R/data/local/tmp/jmk-map-menu/outbox ts tmp name cwhy=
                case "$why" in failed|finalized|process_died) cwhy=" why=$why" ;; esac
                if [ -d "$box" ]; then
                    ts=$(date +%s); tmp=$box/.$ID-hud-$$.tmp; name=$box/$ID-hud-$ts-cpscale-rev.json
                    evt_emit_line "{\"kind\":\"jmk-report\",\"type\":\"hud\",\"app\":\"$ID\",\"ver\":\"$VER\",\"msg\":\"hud cp scale reverted\",\"detail\":\"w=$cw h=$ch pct=$cpct eff=$ceff split=$cspl res=$res$cwhy ver=$VER\",\"at\":${ts}000}" > "$tmp" 2>/dev/null && { chmod 0644 "$tmp"; mv "$tmp" "$name"; } || rm -f "$tmp"
                fi
            fi
            return 0 ;;
        aastep)
            [ "$proj" = aa ] || return 0
            case "$why" in orig|stale|t12|t36|nomatch|off|err) evt_add "aastep.$why" 1 ;; esac
            return 0 ;;
        aasum)
            [ "$proj" = aa ] || return 0
            for w in $rest; do
                case "$w" in e2=*|e14=*|turn=*|d=*|opened=*|held=*) ;; gapd=*) gapd_bucket "${w#gapd=}"; continue ;; *) continue ;; esac
                n=${w#*=}
                case "$n" in ''|*[!0-9]*) continue ;; esac
                [ ${#n} -le 6 ] || continue
                [ "$n" -gt 0 ] || continue
                evt_add "aastep.${w%%=*}" "$n"
            done
            return 0 ;;
        aafp)
            [ "$proj" = aa ] || return 0
            local api= u2= u3= gp=
            for w in $rest; do case "$w" in api=*) api=${w#api=} ;; u2=*) u2=${w#u2=} ;; u3=*) u3=${w#u3=} ;; gap=*) gp=${w#gap=} ;; esac; done
            case "$api" in N|L) ;; *) return 0 ;; esac
            case "$u2$u3" in ''|*[!0-9]*) return 0 ;; esac
            [ ${#u2} -le 6 ] && [ ${#u3} -le 6 ] || return 0
            if [ "$u3" -gt "$u2" ]; then w=tenth; elif [ "$u2" -gt "$u3" ]; then w=whole; else w=none; fi
            case "$gp" in ''|*[!0-9]*) gp=gx ;; *) if [ ${#gp} -gt 6 ]; then gp=gx; elif [ "$gp" -ge 1800 ] && [ "$gp" -le 2200 ]; then gp=g20; elif [ "$gp" -ge 2300 ] && [ "$gp" -le 2700 ]; then gp=g25; else gp=gx; fi ;; esac
            evt_add "aafp.$api.$w.$gp" 1
            return 0 ;;
        resub)
            evt_plain "$res" || res=err
            evt_add "resub.$res" 1
            [ "$why" = delay ] && evt_add "resub.delay.$res" 1
            return 0 ;;
        resubfirst)
            case "$ms" in ''|*[!0-9]*) return 0 ;; esac
            [ ${#ms} -le 9 ] || ms=999999999
            if [ "$ms" -lt 250 ]; then bk=lt250; elif [ "$ms" -lt 500 ]; then bk=lt500; elif [ "$ms" -lt 1000 ]; then bk=lt1000
            elif [ "$ms" -lt 2000 ]; then bk=lt2000; elif [ "$ms" -lt 5000 ]; then bk=lt5000; else bk=ge5000; fi
            evt_add "resubfirst.$bk" 1
            return 0 ;;
    esac
    if [ "$kind" = raw ]; then
        evt_plain "$lay" || lay=-
        case "$res" in
            ok) evt_add "raw.ok.$lay" 1 ;;
            bad) evt_plain "$why" || why=-; evt_add "raw.bad.${why:--}" 1 ;;
        esac
        return 0
    fi
    if [ "$kind" = end ]; then
        evt_plain "$why" || return 0
        key=end.$why.$proj
        if [ "$why" = other ]; then evt_plain "${trig:-unknown}" || trig=unknown; key=$key.${trig:-unknown}; fi
        evt_add "$key" 1
    else
        evt_plain "$app" || app=unknown
        evt_add "lanes.$app.$proj" "$n"
    fi
}
evt_lines() {
    local f k rest n why proj trig app t a
    if [ "$2" = text ]; then
        for f in "$1"/text.*; do
            [ -f "$f" ] || continue
            k=${f##*/}; rest=${k#text.}
            t=${rest%%.*}; rest=${rest#*.}; a=${rest%%.*}; rest=${rest#*.}
            echo "site=$t chars=$a utf16=${rest%%.*} utf8=${rest#*.}"
        done
        return 0
    fi
    if [ "$2" = aaconn ]; then
        for f in "$1"/aaconn.*; do
            [ -f "$f" ] || continue
            n=; read -r n < "$f"
            case "$n" in ''|*[!0-9]*) continue ;; esac
            k=${f##*/}; rest=${k#aaconn.}
            t=${rest%%.*}; rest=${rest#*.}
            case "$t" in
                start) echo "what=start dpi=${rest%%.*} buf=${rest#*.} n=$n" ;;
                dpi) a=${rest%%.*}; rest=${rest#*.}; echo "what=dpi val=$a asked=${rest%%.*} w=${rest#*.} n=$n" ;;
                buf) a=${rest%%.*}; rest=${rest#*.}; why=${rest%%.*}; rest=${rest#*.}; echo "what=buf val=$a asked=$why ch=${rest%%.*} mode=${rest#*.} n=$n" ;;
            esac
        done
        return 0
    fi
    if [ "$2" = aaend ]; then
        for f in "$1"/aaend.*; do
            [ -f "$f" ] || continue
            n=; read -r n < "$f"
            case "$n" in ''|*[!0-9]*) continue ;; esac
            k=${f##*/}; rest=${k#aaend.}
            t=${rest%%.*}; rest=${rest#*.}; a=${rest%%.*}; rest=${rest#*.}
            echo "where=$t st=$a had=$rest n=$n"
        done
        return 0
    fi
    if [ "$2" = arspeed ]; then
        for f in "$1"/arspeed.*; do
            [ -f "$f" ] || continue
            n=; read -r n < "$f"
            case "$n" in ''|*[!0-9]*) continue ;; esac
            k=${f##*/}
            echo "res=${k#arspeed.} n=$n"
        done
        return 0
    fi
    if [ "$2" = resub ]; then
        for f in "$1"/resub.* "$1"/resubfirst.*; do
            [ -f "$f" ] || continue
            n=; read -r n < "$f"
            case "$n" in ''|*[!0-9]*) continue ;; esac
            k=${f##*/}
            case "$k" in
                resub.*) echo "res=${k#resub.} n=$n" ;;
                resubfirst.*) echo "first=${k#resubfirst.} n=$n" ;;
            esac
        done
        return 0
    fi
    for f in "$1"/$2.*; do
        [ -f "$f" ] || continue
        n=; read -r n < "$f"
        case "$n" in ''|*[!0-9]*) continue ;; esac
        k=${f##*/}; rest=${k#*.}
        if [ "$2" = turn ]; then
            t=${rest%%.*}; a=${rest#*.}
            echo "type=$t angle=$a n=$n"
        elif [ "$2" = desc ]; then
            t=${rest%%.*}; rest=${rest#*.}
            case "$rest" in
                *.*.*.*) a=${rest%%.*}; rest=${rest#*.}; road_app=${rest%%.*}; rest=${rest#*.}; ty_=${rest%%.*}; echo "kind=$t road=$a app=$road_app type=$ty_ angle=${rest#*.} n=$n" ;;
                *) echo "kind=$t type=${rest%%.*} angle=${rest#*.} n=$n" ;;
            esac
        elif [ "$2" = gdur ]; then
            echo "proj=$rest s=$n"
        elif [ "$2" = slsh ]; then
            sp_=${rest%%.*}; rest=${rest#*.}; se_=${rest%%.*}; rest=${rest#*.}; sa_=${rest%%.*}; rest=${rest#*.}; sb_=${rest%%.*}
            echo "path=$sp_ eng=$se_ app=$sa_ b=$sb_ r=${rest#*.} n=$n"
        elif [ "$2" = slhold ]; then
            echo "end=${rest%%.*} last=${rest#*.} n=$n"
        elif [ "$2" = lstale ]; then
            case "$rest" in cp) echo "proj=$rest n=$n" ;; *) echo "what=$rest n=$n" ;; esac
        elif [ "$2" = vals ]; then
            echo "slot=${rest%%.*} got=${rest#*.got} n=$n"
        elif [ "$2" = out ]; then
            echo "proj=${rest%%.*} what=${rest#*.} n=$n"
        elif [ "$2" = eff ]; then
            echo "proj=${rest%%.*} what=${rest#*.} n=$n"
        elif [ "$2" = cpscale ]; then
            cs_=${rest#*.}; cp_=${cs_#*.}; ce_=${cp_#*.}; csp_=${ce_#*.}
            echo "w=${rest%%.*} pct=${cs_%%.*} eff=${cp_%%.*} split=${ce_%%.*} res=${csp_} n=$n"
        elif [ "$2" = aastep ]; then
            case "$rest" in gapd.*) echo "gapd=${rest#gapd.} n=$n" ;; *) echo "what=$rest n=$n" ;; esac
        elif [ "$2" = aafp ]; then
            a_=${rest#*.}; echo "api=${rest%%.*} unit=${a_%%.*} gap=${a_#*.} n=$n"
        elif [ "$2" = xcls ]; then
            xs_=${rest#*.}; xf_=${xs_#*.}; echo "src=${rest%%.*} chars=${xs_%%.*} first=${xf_%%.*} last=${xf_#*.} n=$n"
        elif [ "$2" = xchk ]; then
            xr_=${rest#*.}; echo "res=${rest%%.*} d=$xr_ n=$n"
        elif [ "$2" = textcmp ]; then
            tc_=${rest#*.}; tr_=${tc_#*.}; echo "res=${rest%%.*} cap=${tc_%%.*} rep=${tr_%%.*} bad=${tr_#*.} n=$n"
        elif [ "$2" = facility ]; then
            echo "pic=${rest%%.*} proj=${rest#*.} n=$n"
        elif [ "$2" = release ]; then
            rl_=${rest#*.}
            case "$rl_" in
                *.lane) echo "what=${rest%%.*} proj=${rl_%.lane} lane=1 n=$n" ;;
                *.nostep) echo "what=${rest%%.*} proj=${rl_%.nostep} why=nostep n=$n" ;;
                *) echo "what=${rest%%.*} proj=$rl_ n=$n" ;;
            esac
        elif [ "$2" = end ]; then
            why=${rest%%.*}; rest=${rest#*.}; proj=${rest%%.*}; trig=; case "$rest" in *.*) trig=${rest#*.} ;; esac
            echo "why=$why proj=$proj${trig:+ trig=$trig} n=$n"
        else
            app=${rest%%.*}; proj=${rest#*.}
            echo "app=$app proj=$proj n=$n"
        fi
    done
    [ "$2" != slsh ] || evt_slsh_more "$1"
}
evt_raw_summary() {
    local f k n ok=0 bad=0 bw=- bn=0 lay=- ln=0
    for f in "$1"/raw.ok.*; do
        [ -f "$f" ] || continue
        n=; read -r n < "$f"; case "$n" in ''|*[!0-9]*) continue ;; esac
        ok=$((ok + n)); k=${f##*/}; k=${k#raw.ok.}
        [ $n -gt $ln ] && { ln=$n; lay=$k; }
    done
    for f in "$1"/raw.bad.*; do
        [ -f "$f" ] || continue
        n=; read -r n < "$f"; case "$n" in ''|*[!0-9]*) continue ;; esac
        bad=$((bad + n)); k=${f##*/}; k=${k#raw.bad.}
        [ $n -gt $bn ] && { bn=$n; bw=$k; }
    done
    [ $((ok + bad)) -gt 0 ] && echo "raw_ok=$ok raw_bad=$bad bad_why=$bw layout=$lay"
}
evt_send() {
    local box=$R/data/local/tmp/jmk-map-menu/outbox day=$1 kind=$2 lines=$3 d y mm dd msg tmp name l body=
    [ -d "$box" ] || return 1
    case "$VER" in ''|*[!0-9.]*) return 1 ;; esac
    y=${day%????}; mm=${day#????}; dd=${mm#??}; mm=${mm%??}; d=$y-$mm-$dd
    case "$kind" in end) msg="hud: tbt end" ;; lanes) msg="cp lanes: 0x5204 seen" ;; turn) msg="cp turn: types seen" ;; desc) msg="cp desc: kinds" ;; release) msg="hud release: passed maneuver" ;; facility) msg="hud facility: pictures drawn" ;; textcmp) msg="hud text compare" ;; xchk) msg="hud cluster text check" ;; xcls) msg="hud cluster text ends" ;; out) msg="hud out checks" ;; eff) msg="hud effect check" ;; cpscale) msg="hud cp scale" ;; aastep) msg="aa primary step" ;; aafp) msg="aa phone fingerprint" ;; vals) msg="hud values: slots read" ;; gdur) msg="hud guidance: seconds" ;; lstale) msg="cp lane: stale clears" ;; slsh) msg="hud slanes shadow" ;; slhold) msg="hud lane hold" ;; resub) msg="cp resub: route guidance" ;; arspeed) msg="ar window: speed reader" ;; aaend) msg="aa end: events" ;; aaconn) msg="aa connection settings" ;; text) msg="text lengths" ;; trig) msg="capture triggers" ;; *) return 1 ;; esac
    local _nl='
' _rem=$lines
    while [ -n "$_rem" ]; do
        case "$_rem" in *"$_nl"*) l=${_rem%%"$_nl"*}; _rem=${_rem#*"$_nl"} ;; *) l=$_rem; _rem= ;; esac
        [ -n "$l" ] && body="$body\\n$l"
    done
    name=$box/$ID-hud-$day-$kind.json
    tmp=$box/.$ID-hud-$$.tmp
    evt_emit_line "{\"kind\":\"jmk-report\",\"type\":\"hud\",\"app\":\"$ID\",\"ver\":\"$VER\",\"msg\":\"$msg\",\"detail\":\"day=$d ver=$VER$body\",\"period\":\"$day\",\"at\":$(date +%s)000}" > "$tmp" 2>/dev/null || { rm -f "$tmp"; return 1; }
    chmod 0644 "$tmp"
    mv "$tmp" "$name"
}
evt_flush() {
    local today dd day kind f l lines box=$R/data/local/tmp/jmk-map-menu/outbox
    today=$(evt_day) || return 0
    [ -d "$EVT_DIR" ] || return 0
    [ -d "$box" ] || return 0
    for dd in "$EVT_DIR"/*; do
        [ -d "$dd" ] || continue
        day=${dd##*/}
        case "$day" in ''|*[!0-9]*|seen) continue ;; esac
        [ "$day" -lt "$today" ] || continue
        for kind in end lanes turn desc resub arspeed aaend aaconn text trig release facility vals textcmp xchk xcls out eff cpscale aastep aafp gdur lstale slsh slhold; do
            if [ -f "$dd/.sent-$kind" ]; then
                [ -f "$box/$ID-hud-$day-$kind.json" ] && continue
                for f in "$dd"/$kind.*; do [ -f "$f" ] && rm -f "$f"; done
                [ $kind != resub ] || for f in "$dd"/resubfirst.*; do [ -f "$f" ] && rm -f "$f"; done
                [ $kind != slsh ] || for f in "$dd"/slsh+.* "$dd"/slshd.*; do [ -f "$f" ] && rm -f "$f"; done
                [ $kind != lanes ] || for f in "$dd"/raw.*; do [ -f "$f" ] && rm -f "$f"; done
                rm -f "$dd/.sent-$kind"
                continue
            fi
            lines=$(evt_lines "$dd" $kind)
            case $kind in xchk|xcls) [ -z "$lines" ] || lines="product=$(getprop ro.build.product)
$lines" ;; esac
            if [ $kind = lanes ]; then l=$(evt_raw_summary "$dd"); [ -z "$l" ] || lines="${lines:+$lines
}$l"; fi
            [ -n "$lines" ] || continue
            if evt_send "$day" $kind "$lines"; then : > "$dd/.sent-$kind"; fi
        done
        for f in "$dd"/* "$dd"/.sent-*; do [ -f "$f" ] && continue 2; done
        rmdir "$dd" 2>/dev/null
    done
}
evt_reader_alive() { pidfile_alive "$EVT_PID" 'svc/hud.sh'; }
XC_CTL=$'\x01\x02\x03\x04\x05\x06\x07\x08\x09\x0a\x0b\x0c\x0d\x0e\x0f\x10\x11\x12\x13\x14\x15\x16\x17\x18\x19\x1a\x1b\x1c\x1d\x1e\x1f\x7f'
XC_CONT=$'\x80\x81\x82\x83\x84\x85\x86\x87\x88\x89\x8a\x8b\x8c\x8d\x8e\x8f\x90\x91\x92\x93\x94\x95\x96\x97\x98\x99\x9a\x9b\x9c\x9d\x9e\x9f\xa0\xa1\xa2\xa3\xa4\xa5\xa6\xa7\xa8\xa9\xaa\xab\xac\xad\xae\xaf\xb0\xb1\xb2\xb3\xb4\xb5\xb6\xb7\xb8\xb9\xba\xbb\xbc\xbd\xbe\xbf'
xc_class() {
    case "$1" in
        [0-9]) XC_K=digit; return 0 ;;
        ' ') XC_K=space; return 0 ;;
    esac
    case "$XC_CTL" in *"$1"*) XC_K=control; return 0 ;; esac
    if [ "$XC_BYTES" = 1 ]; then
        case "$1" in $'\xea'|$'\xeb'|$'\xec'|$'\xed') XC_K=hangul; return 0 ;; esac
    else
        case "$1" in [가-힣]) XC_K=hangul; return 0 ;; esac
    fi
    XC_K=other
}
xc_ends() {
    local s=$1 b n=0
    XC_F=none; XC_L=none
    while [ -n "$s" ]; do
        b=${s%"${s#?}"}; s=${s#?}
        if [ "$XC_BYTES" = 1 ]; then case "$XC_CONT" in *"$b"*) continue ;; esac; fi
        n=$((n + 1)); xc_class "$b"
        [ $n = 1 ] && XC_F=$XC_K
        XC_L=$XC_K
        [ $n -lt 400 ] || break
    done
    XC_N=$n
}
xc_measure() {
    local day f n=0 c b
    xc_ends "$1"
    c=$XC_N; [ "$c" -lt 99 ] || c=99
    day=$(evt_day) || return 0
    f=$EVT_DIR/$day/xcls.$2.$c.$XC_F.$XC_L
    if [ ! -f "$f" ]; then
        for b in "$EVT_DIR/$day"/xcls.*; do [ -f "$b" ] && n=$((n + 1)); done
        [ $n -lt 60 ] || return 0
    fi
    evt_add "xcls.$2.$c.$XC_F.$XC_L" 1
}
xc_line() {
    local t m probe d res src=other
    case "$1" in *"updateTPCrossroadName()::crossroadname is "*) ;; *) return 0 ;; esac
    probe=$'\xea\xb0\x80'
    XC_BYTES=0; [ ${#probe} = 3 ] && XC_BYTES=1
    [ -n "$XC_AT" ] && [ $((SECONDS - XC_AT)) -le 3 ] && src=jmk
    xc_measure "${1#*"crossroadname is "}" $src
    [ $src = jmk ] || return 0
    t=${1#*"crossroadname is "}
    m=${#t}
    if [ $XC_BYTES = 1 ]; then d=$((m - XC_U8)); else d=$((m - XC_CH)); fi
    XC_AT=
    if [ $d = 0 ]; then res=eq; elif [ $d -lt 0 ]; then res=short; else res=long; fi
    if [ $d -lt -9 ] || [ $d -gt 9 ]; then d=far; fi
    evt_day >/dev/null || return 0
    evt_add "xchk.$res.$d" 1
    return 0
}
evt_logcat_cmd() {
    [ -z "$JMK_HUD_EVT_CMD" ] || { echo "$JMK_HUD_EVT_CMD"; return 0; }
    case "$(getprop ro.build.product)" in
        SP2PE.*) echo "logcat -v time -b main -b system -s JMKHUD:I ClusterService:D" ;;
        *) echo "logcat -v time -s JMKHUD:I" ;;
    esac
}
evt_reader_start() {
    evt_reader_alive && return 0
    rm -f "$EVT_LPID"
    local cmd ep
    cmd=$(evt_logcat_cmd)
    ( ( $cmd 2>/dev/null & pidfile_write "$EVT_LPID" "$!"; wait ) | while IFS= read -r l || [ -n "$l" ]; do case "$l" in *"/ClusterService"*) xc_line "$l" ;; *) ring_line "$l"; evt_line "$l" ;; esac; done ) &
    ep=$!
    pidfile_write "$EVT_PID" "$ep"
}
evt_reader_stop() {
    local w=${JMK_HUD_EVT_CMD:-logcat}
    w=${w%% *}; w=${w##*/}
    pidfile_stop "$EVT_LPID" "$w"
    pidfile_stop "$EVT_PID" 'svc/hud.sh'
}
evt_boot() {
    local b f
    mkdir -p "$EVT_SEEN" 2>/dev/null
    b=$(boot_token)
    [ -f "$EVT_DIR/boot" ] && read -r f < "$EVT_DIR/boot"
    [ "$f" = "$b" ] && return 0
    for f in "$EVT_SEEN"/*; do [ -f "$f" ] && rm -f "$f"; done
    echo "$b" > "$EVT_DIR/boot"
}
