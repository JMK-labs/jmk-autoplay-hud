# AGPL-3.0 (see LICENSE and NOTICE.md).
ID=jmk-autoplay-hud
R=${JMK_HUD_TEST_ROOT:-}
PKG=${PKG:-.}
STORE=$R/data/nemesis/$ID
LOG=$R/data/nemesis/$ID.log
REPORTED=$R/data/nemesis/$ID.reported
NEMESIS_BIN=$R/system/xbin/nemesis
[ -n "$R" ] || export PATH=/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
[ -z "$JMK_LR_SHIMS" ] || . "$JMK_LR_SHIMS"

log() { echo "$1"; mkdir -p "${LOG%/*}" 2>/dev/null; echo "$(date) $1" >> "$LOG" 2>/dev/null; true; }
pkg_version() {
    local l
    [ -r "$PKG/NEMESIS.data" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in package-version=*) echo "${l#package-version=}"; return 0 ;; esac; done < "$PKG/NEMESIS.data"
    return 1
}
VER=$(pkg_version) || VER=unknown
has_line() {
    local l
    [ -f "$2" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do [ "$l" = "$1" ] && return 0; done < "$2"
    return 1
}
report() {
    local box own=$R/data/nemesis/$ID/outbox detail=$2 tmp ok=
    case "$1" in ''|*[!a-z0-9-]*) return 0 ;; esac
    case "$VER" in ''|*[!0-9.]*) return 0 ;; esac
    has_line "$VER $1" "$REPORTED" && return 0
    case "$detail" in *'"'*|*'\'*) detail='(detail not printable)' ;; esac
    mkdir -p "$own" 2>/dev/null; chmod 0755 "$own" 2>/dev/null
    for box in "$own" "$R/data/local/tmp/jmk-map-menu/outbox"; do
        [ -d "$box" ] || continue
        tmp=$box/.$ID-install-$$.tmp
        echo "{\"kind\":\"jmk-report\",\"type\":\"install\",\"app\":\"$ID\",\"ver\":\"$VER\",\"msg\":\"install: $1\",\"detail\":\"$detail\",\"at\":$(date +%s)000}" > "$tmp" 2>/dev/null || { rm -f "$tmp"; continue; }
        chmod 0644 "$tmp"
        mv "$tmp" "$box/$ID-install-$1.json" && ok=1
    done
    [ -z "$ok" ] || echo "$VER $1" >> "$REPORTED"
    return 0
}
report_line() {
    local box own=$R/data/nemesis/$ID/outbox detail=$3 tmp ok=
    case "$4" in ''|*[!a-z0-9-]*) return 0 ;; esac
    case "$detail$2" in *'"'*|*'\'*) return 0 ;; esac
    mkdir -p "$own" 2>/dev/null; chmod 0755 "$own" 2>/dev/null
    for box in "$own" "$R/data/local/tmp/jmk-map-menu/outbox"; do
        [ -d "$box" ] || continue
        tmp=$box/.$ID-$4-$$.tmp
        echo "{\"kind\":\"jmk-report\",\"type\":\"$1\",\"app\":\"$ID\",\"ver\":\"$VER\",\"msg\":\"$2\",\"detail\":\"$detail\",\"at\":$(date +%s)000}" > "$tmp" 2>/dev/null || { rm -f "$tmp"; continue; }
        chmod 0644 "$tmp"
        mv "$tmp" "$box/$ID-$4.json" && ok=1
    done
    [ -n "$ok" ]
}
HOLD_FILE=$STORE/stopped
HUD_DIR=$R/data/local/tmp/$ID
HUD_RUN=$HUD_DIR/run
HUD_REQ=$HUD_DIR/req
PORTS_DIR=$STORE/ports
OUTBOX=$STORE/outbox
killtree() {
    case "$1" in ''|0|1|*[!0-9]*) return 1 ;; esac
    local u p pp rest kids=
    for p in $(ps 2>/dev/null | while read -r u p pp rest; do [ "$pp" = "$1" ] && echo "$p"; done); do kids="$kids $p"; done
    for p in $kids; do killtree "$p"; done
    kill "$1" 2>/dev/null
    return 0
}
treepids() { local u p pp rest; echo "$1"; for p in $(ps 2>/dev/null | while read -r u p pp rest; do [ "$pp" = "$1" ] && echo "$p"; done); do treepids "$p"; done; }
killtree_hard() {
    local pids p t left
    pids=$(treepids "$1"); kill $pids 2>/dev/null
    t=$(date +%s 2>/dev/null)
    while :; do
        left=; for p in $pids; do kill -0 "$p" 2>/dev/null && left="$left $p"; done
        [ -n "$left" ] || return 0
        [ $(( $(date +%s 2>/dev/null) - t )) -lt 10 ] 2>/dev/null || break
        sleep 1
    done
    kill -9 $left 2>/dev/null
    return 0
}
hud_dirs() {
    mkdir -p "$HUD_DIR" "$HUD_RUN" "$HUD_REQ" "$PORTS_DIR" "$OUTBOX" 2>/dev/null
    chmod 0755 "$HUD_DIR" "$HUD_RUN" 2>/dev/null; chmod 0777 "$HUD_REQ" 2>/dev/null; chmod 0700 "$PORTS_DIR" 2>/dev/null; chmod 0755 "$OUTBOX" 2>/dev/null
    chown 1000:1000 "$HUD_RUN" 2>/dev/null
    return 0
}
hud_dirs_remove() {
    rm -rf "$HUD_RUN" "$HUD_REQ" "$PORTS_DIR" "$STORE/ports-pass" "$OUTBOX" "$HUD_DIR/starts" 2>/dev/null
    rmdir "$HUD_DIR" 2>/dev/null
    return 0
}
md5_of() { set -- $(md5 "$1" 2>/dev/null); echo "$1"; }
FW_TARGETS="/system/app/HKMC_GPM.odex /system/app/HKMC_DiPO.odex /system/app/Iap2ServerApp.odex /system/app/HKMC_Navi_ExSL.odex /system/app/PhoneProjection.odex /system/lib/libautoreceiver_infobank.so /system/lib/libCarPlayAudio.so /system/lib/libCarPlayCore.so /system/lib/libiap2session.so"
cache_fresh() {
    local d=$R/data/nemesis/livepatch/cache/out f=$R/data/local/tmp/$ID.stock.$$ t m x n=0 why=
    for x in "$STORE/no-answer"/*; do [ ! -f "$x" ] || why="an app was left undecided"; done
    [ -n "$why" ] || [ -s "$R/data/nemesis/$ID.ports" ] || why="no record of our ports"
    [ -n "$why" ] || return 0
    rm -rf "${R}/data/nemesis/livepatch/work/${ID:?}" 2>/dev/null
    set -- "$d"/*; [ -f "$1" ] || return 0
    for t in $FW_TARGETS; do
        rm -f "${f:?}"; "$NEMESIS_BIN" livepatch stock "$t" "$f" > /dev/null 2>&1 && [ -s "$f" ] || continue
        m=$(md5_of "$f"); [ ${#m} = 32 ] || continue
        for x in "$d/$m".*; do [ -f "$x" ] && rm -f "${x:?}" 2>/dev/null && n=$((n + 1)); done
    done
    rm -f "${f:?}" 2>/dev/null
    [ $n = 0 ] || log "cache: $n kept output(s) of our stock files taken out ($why): every step runs again"
    return 0
}
store_remove() {
    local f n=0
    for f in "$STORE"/* "$STORE"/.[!.]*; do
        [ -e "$f" ] || continue
        [ "$f" = "$HOLD_FILE" ] && { log "kept $f (apps that could not be started again)"; continue; }
        rm -rf "$f" 2>/dev/null && n=$((n + 1))
    done
    rm -f "$R/data/nemesis/$ID.ports" "$R/data/nemesis/$ID.wanted" 2>/dev/null
    rm -rf "$R/data/nemesis/$ID.ports".* 2>/dev/null
    rmdir "$STORE" 2>/dev/null
    if [ -d "$STORE" ]; then log "state: $n removed, the folder stays ($STORE)"; else log "state: $n removed, the folder is gone"; fi
    return 0
}
STALE_PROPS="persist.gen5w.hud.aa.buf persist.gen5w.hud.facility.pic persist.gen5w.hud.judge.on"
leftovers_clean() {
    local f a n=0 d c
    for f in "$STORE/stock" "$STORE/applied" "$STORE/added" "$STORE/fingerprint" "$STORE/set" "$STORE/integrity-locked" "$STORE/codesum.out" "$STORE/restore-left" \
             "$R/data/nemesis/$ID.made" "$R/data/nemesis/$ID.journal"; do
        [ -e "$f" ] && rm -f "$f" && n=$((n + 1)) && log "leftover removed: $f"
    done
    for d in "$STORE/auto" "$STORE/build"; do [ -d "$d" ] && rm -rf "$d" && n=$((n + 1)) && log "leftover removed: $d/"; done
    for d in "$R"/data/local/tmp/jmk-hud-step.* "$R"/data/local/tmp/$ID.restore.*; do [ -d "$d" ] && rm -rf "$d" && n=$((n + 1)) && log "leftover removed: $d/"; done
    for d in "$R/data/nemesis/$ID.ports".* "$STORE"/bridge-off.[0-9]* "$STORE"/steps-refused.*; do [ -e "$d" ] && rm -rf "$d" && n=$((n + 1)) && log "leftover removed: $d"; done
    for a in HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection; do
        [ -f "$R/system/app/$a.odex" ] || continue
        for c in "$R/data/dalvik-cache/system@app@$a.apk@classes.dex" "$R/cache/dalvik-cache/system@app@$a.apk@classes.dex"; do
            [ -f "$c" ] && rm -f "$c" && n=$((n + 1)) && log "leftover removed: $c (the app has its odex)"
        done
    done
    for f in $STALE_PROPS; do
        if [ -n "$(getprop "$f")" ] || [ -f "$R/data/property/$f" ]; then
            setprop "$f" "" && { case "$f" in persist.*) rm -f "$R/data/property/$f" 2>/dev/null ;; esac; } && n=$((n + 1)) && log "leftover cleared: $f"
        fi
    done
    [ $n -eq 0 ] || log "leftovers: $n removed"
    return 0
}
release_stopped() {
    local p list left=
    [ -f "$HOLD_FILE" ] || return 0
    [ "$(getprop sys.boot_completed)" = 1 ] || { log "stopped apps are listed; they are started again once Android is up"; return 0; }
    list=$(cat "$HOLD_FILE" 2>/dev/null)
    for p in $list; do
        if pm enable "$p" </dev/null >/dev/null 2>&1; then log "started $p again (it was left stopped by an earlier run)"; else left="$left $p"; log "WARNING: could not start $p again (pm enable $p)"; fi
    done
    if [ -z "$left" ]; then rm -f "$HOLD_FILE"; else for p in $left; do echo "$p"; done > "$HOLD_FILE"; fi
    return 0
}
UPDATE_MARK=$R/data/nemesis/$ID.update
FLAG_READY=
flag_ready() { [ -n "$FLAG_READY" ] || { [ -f "$PKG/tools/flag-off.sh" ] && . "$PKG/tools/flag-off.sh" && FLAG_READY=1; }; }
ev_on() {
    flag_ready || return 1
    ! flag_is_off hud_ev
}
boot_token() {
    local b
    b=$(cat "$R/proc/sys/kernel/random/boot_id" 2>/dev/null)
    [ -n "$b" ] || b=$(getprop ro.runtime.firstboot)
    echo "$b"
}
proc_start() { local l; PST=; { read -r l < "$R/proc/$1/stat"; } 2>/dev/null || return 1; set -- ${l##*") "}; case "${20}" in ''|*[!0-9]*) return 1 ;; esac; PST=${20}; }
proc_lives() { proc_start "$1" && [ "$PST" = "$2" ]; }
proc_is_leader() {
    local want=$1 l pid= tgid=
    [ -r "$R/proc/$want/status" ] || return 1
    while IFS= read -r l; do
        case "$l" in
            Pid:*)  set -- $l; pid=$2 ;;
            Tgid:*) set -- $l; tgid=$2 ;;
        esac
    done < "$R/proc/$want/status" 2>/dev/null
    [ -n "$pid" ] && [ "$pid" = "$want" ] && [ "$tgid" = "$want" ]
}
proc_cmd_has() {
    local a= f=$R/proc/$1/cmdline want=$2
    [ -z "$want" ] && return 0
    [ -r "$f" ] || return 1
    while IFS= read -r -d '' a || [ -n "$a" ]; do
        case "$a" in *"$want"*) return 0 ;; esac
        a=
    done < "$f" 2>/dev/null
    return 1
}
pid_birth() {
    PST=
    case "$1" in ''|0|1|*[!0-9]*) return 1 ;; esac
    if [ -z "$R" ] || [ -d "$R/proc/$1" ]; then
        proc_is_leader "$1" || return 1
        proc_start "$1" || return 1
        return 0
    fi
    local oifs=$IFS x d=
    IFS=' :'
    for x in $(command ps -p "$1" -o lstart= 2>/dev/null); do
        case "$x" in [0-9]|[0-9][0-9]|[0-9][0-9][0-9][0-9]) d="$d$x" ;; esac
    done
    IFS=$oifs
    PST=$d
    case "$PST" in ''|*[!0-9]*) PST=; return 1 ;; esac
    return 0
}
pidfile_write() {
    local f=$1 p=$2 b tmp
    b=$(boot_token)
    [ -n "$b" ] && pid_birth "$p" || return 1
    mkdir -p "${f%/*}" 2>/dev/null
    tmp=$f.tmp.$$
    echo "$b $p $PST" > "$tmp" 2>/dev/null && mv "$tmp" "$f" 2>/dev/null && return 0
    rm -f "$tmp" 2>/dev/null
    return 1
}
PIDFILE_PID=
pidfile_alive() {
    local f=$1 want=$2 b= p= st= cur=
    PIDFILE_PID=
    [ -f "$f" ] || return 1
    read -r b p st < "$f" 2>/dev/null || return 1
    case "$p" in ''|0|1|*[!0-9]*) return 1 ;; esac
    case "$st" in ''|*[!0-9]*) return 1 ;; esac
    cur=$(boot_token)
    [ -n "$cur" ] && [ "$b" = "$cur" ] || return 1
    if [ -z "$R" ] || [ -d "$R/proc/$p" ]; then
        proc_is_leader "$p" || return 1
        proc_lives "$p" "$st" || return 1
        proc_cmd_has "$p" "$want" || return 1
    else
        pid_birth "$p" && [ "$PST" = "$st" ] || return 1
    fi
    kill -0 "$p" 2>/dev/null || return 1
    PIDFILE_PID=$p
    return 0
}
pidfile_stop() {
    local f=$1 want=$2 mode=$3
    if pidfile_alive "$f" "$want"; then
        if [ "$mode" = tree ]; then killtree "$PIDFILE_PID"; else kill "$PIDFILE_PID" 2>/dev/null; fi
        rm -f "$f"
        return 0
    fi
    rm -f "$f"
    return 1
}
pidfile_sweep() {
    local f b p st cur
    cur=$(boot_token)
    for f in "$@"; do
        [ -f "$f" ] || continue
        b=; p=; st=
        read -r b p st < "$f" 2>/dev/null || true
        case "$p" in ''|0|1|*[!0-9]*) rm -f "$f"; continue ;; esac
        case "$st" in ''|*[!0-9]*) rm -f "$f"; continue ;; esac
        [ -n "$cur" ] && [ "$b" = "$cur" ] || rm -f "$f"
    done
    return 0
}
nem_job() {
    local p=$PPID l c n=0
    NJOB=
    while [ $n -lt 4 ]; do
        case "$p" in ''|0|1|*[!0-9]*) return 1 ;; esac
        { read -r l < "$R/proc/$p/stat"; } 2>/dev/null || return 1
        c=${l#*"("}; c=${c%")"*}; set -- ${l##*") "}
        if [ "$c" = nemesis ]; then case "${20}" in ''|*[!0-9]*) return 1 ;; esac; NJOB=$p.${20}; return 0; fi
        p=$2; n=$((n + 1))
    done
    return 1
}
update_mark_leave() {
    local b=
    mkdir -p "${UPDATE_MARK%/*}" 2>/dev/null
    { read -r b < "$R/proc/sys/kernel/random/boot_id"; } 2>/dev/null
    { echo "$VER $(date +%s)"; [ -z "$b" ] || ! nem_job || echo "job=$NJOB boot=$b"; } > "$UPDATE_MARK" 2>/dev/null
}
parent_args() {
    local a= n=0 f
    POP=; PUPD=
    if [ -n "$R" ]; then f=$R/parent.cmdline; else f=/proc/$PPID/cmdline; fi
    [ -r "$f" ] || return 0
    while IFS= read -r -d '' a || [ -n "$a" ]; do n=$((n + 1)); [ $n -ne 2 ] || POP=$a; [ $n -le 2 ] || [ "$a" != --update ] || PUPD=1; a=; done < "$f"
}
is_update_cmd() { parent_args; [ "$POP" = install ] && [ -n "$PUPD" ]; }
fresh_update_mark() {
    local v t now l2= b=
    [ -f "$UPDATE_MARK" ] || return 1
    { read -r v t; read -r l2; } < "$UPDATE_MARK" 2>/dev/null
    case "$l2" in "job="*" boot="?*)
        { read -r b < "$R/proc/sys/kernel/random/boot_id"; } 2>/dev/null
        if ev_on && [ -n "$b" ] && nem_job; then
            [ "$l2" = "job=$NJOB boot=$b" ] && return 0
            log "update mark: another NEMESIS job's ($l2): not this one's (job=$NJOB)"; return 1
        fi ;;
    esac
    case "$t" in ''|*[!0-9]*) return 1 ;; esac
    now=$(date +%s)
    case "$now" in ''|*[!0-9]*) return 1 ;; esac
    [ $((now - t)) -ge 0 ] && [ $((now - t)) -le 900 ]
}
rollback_in_flight() {
    local absent=$R/data/nemesis/jmk-updates/lp-rollback/$ID.absent
    local bootf=$R/proc/sys/kernel/random/boot_id
    [ -r "$absent" ] && [ -r "$bootf" ] || return 1
    local rb= bid=
    IFS= read -r rb < "$absent" 2>/dev/null || [ -n "$rb" ] || rb=
    IFS= read -r bid < "$bootf" 2>/dev/null || [ -n "$bid" ] || bid=
    [ -n "$rb" ] && [ -n "$bid" ] && [ "$rb" = "$bid" ] || return 1
    [ "$POP" != "wipe" ]
}
real_uninstall() {
    local st l
    parent_args
    case "$POP" in
        install) return 1 ;;
        uninstall) rollback_in_flight && return 1; return 0 ;;
        wipe) return 0 ;;
    esac
    rollback_in_flight && return 1
    st=$R/data/local/tmp/nemesis/stage/$ID/NEMESIS.data
    if [ -f "$st" ]; then while IFS= read -r l || [ -n "$l" ]; do [ "$l" = "id=$ID" ] && return 1; done < "$st"; fi
    return 0
}

LEFTOVER_PATHS="/system/app/HKMC_GPM.odex /system/app/HKMC_DiPO.odex /system/app/Iap2ServerApp.odex /system/app/HKMC_Navi_ExSL.odex /system/app/PhoneProjection.odex"
lp_holds_ours() {
    local st l p _rem _nl='
'
    st=$("$NEMESIS_BIN" livepatch status 2>/dev/null)
    [ -n "$st" ] || return 0
    _rem=$st
    while [ -n "$_rem" ]; do
        case "$_rem" in *"$_nl"*) l=${_rem%%"$_nl"*}; _rem=${_rem#*"$_nl"} ;; *) l=$_rem; _rem= ;; esac
        for p in $LEFTOVER_PATHS; do
            case "$l" in *"$p"*) case "$l" in *unmounted*) ;; *mounted*|*farmed*) return 0 ;; esac ;; esac
        done
    done
    return 1
}
LEFTOVER_RC=
leftover_restore() {
    local out rc last
    [ -f "$PKG/scripts/legacy-restore.sh" ] || return 0
    [ -s "$STORE/stock" ] || [ -s "$R/data/nemesis/$ID.made" ] || [ -f "$R/data/nemesis/backups/$ID.stock/index" ] || return 0
    if lp_holds_ours; then log "leftover check: LivePatch holds files of ours (or its status is not readable): the legacy restore is not run"; return 0; fi
    out=$(sh "$PKG/scripts/legacy-restore.sh" --check 2>&1); rc=$?
    case $rc in 0|10) log "leftover check: no legacy output of ours is left in /system"; return 0 ;; esac
    log "leftover check: legacy output of ours is left in /system without the legacy HUD: putting the stock files back first"
    out=$(sh "$PKG/scripts/legacy-restore.sh" 2>&1); rc=$?
    last=${out##*
}
    log "leftover restore: $last (exit $rc)"
    LEFTOVER_RC=$rc
    case $rc in
        0) report leftover-restored "exit 0" ;;
        21) report leftover-refused "exit 21: no stock copy proves out, nothing was written" ;;
        22) log "leftover restore: the MAP menu does not say P: nothing was written" ;;
        *) report leftover-failed "exit $rc" ;;
    esac
    return 0
}
