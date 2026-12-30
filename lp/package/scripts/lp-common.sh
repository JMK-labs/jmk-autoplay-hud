# jmk-autoplay-hud (LivePatch build) shared shell (AGPL-3.0, see LICENSE and NOTICE.md). Sourced by preinstall/postinstall.
ID=jmk-autoplay-hud
R=${JMK_HUD_TEST_ROOT:-}                  # a sandbox root for the Mac tests only; empty on the car
PKG=${PKG:-.}
STORE=$R/data/nemesis/$ID
LOG=$R/data/nemesis/$ID.log
REPORTED=$R/data/nemesis/$ID.reported
NEMESIS_BIN=$R/system/xbin/nemesis
[ -n "$R" ] || export PATH=/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
[ -z "$JMK_LR_SHIMS" ] || . "$JMK_LR_SHIMS"   # tests only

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
# One install report per version and category, through the JMK MAP menu's outbox (it sends them when online).
report() {   # 0.6.3: into our own outbox (the MAP menu >= 3.7.3 takes it from there) and, while the menu's old outbox is there, into that one too (the menu sends one: app|ver|type|msg once a day)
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
# report_line <type> <msg> <detail> <tag>: one report as it is (no once-per-version rule; the menu sends one app|ver|type|msg a day), same boxes as report()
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
# The apps a migration run stopped are listed in STORE/stopped (written and synced before the first one was stopped: scripts/legacy-restore.sh). A list that is still there means the
# run ended without its release: those apps are started again and the list goes (a package that fails to start stays listed). Only listed packages are touched; nothing without Android up.
HOLD_FILE=$STORE/stopped
# 0.6.3: what the MAP menu used to make or run for this add-on is this add-on's own now
HUD_DIR=$R/data/local/tmp/$ID          # the menu writes config here (its own file); run/ (the patched apps write, uid system) and req/ (the menu's requests) are ours
HUD_RUN=$HUD_DIR/run
HUD_REQ=$HUD_DIR/req
PORTS_DIR=$STORE/ports                 # the port records + ports-pass (AutoPlay's hud-ask writes them here with --ports-dir; 1.2.0)
OUTBOX=$STORE/outbox                   # our reports; the MAP menu (>= 3.7.3) takes them from here
killtree() {   # killtree <pid>: the pid and all its descendants (our own child only: the caller names a pid it started; toolbox ps: USER PID PPID ...)
    local u p pp rest kids=
    for p in $(ps 2>/dev/null | while read -r u p pp rest; do [ "$pp" = "$1" ] && echo "$p"; done); do kids="$kids $p"; done
    for p in $kids; do killtree "$p"; done
    kill "$1" 2>/dev/null
    return 0
}
# killtree_hard <pid>: as the menu stops a stuck tree (TermKill, TERM_WAIT_MS 10 s): TERM to the pid and all its descendants, up to 10 s by the clock, then KILL to what is left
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
hud_dirs() {   # the folders as the menu made them up to 3.7.2 (root 0755 / run system 0755 / req 0777), and our own ports/ and outbox/
    mkdir -p "$HUD_DIR" "$HUD_RUN" "$HUD_REQ" "$PORTS_DIR" "$OUTBOX" 2>/dev/null
    chmod 0755 "$HUD_DIR" "$HUD_RUN" 2>/dev/null; chmod 0777 "$HUD_REQ" 2>/dev/null; chmod 0700 "$PORTS_DIR" 2>/dev/null; chmod 0755 "$OUTBOX" 2>/dev/null
    chown 1000:1000 "$HUD_RUN" 2>/dev/null
    return 0
}
hud_dirs_remove() {   # a real uninstall: run/, req/, the folder when only nothing is left (the menu's config stays with the menu), ports/, ports-pass, outbox/
    rm -rf "$HUD_RUN" "$HUD_REQ" "$PORTS_DIR" "$STORE/ports-pass" "$OUTBOX" "$HUD_DIR/starts" 2>/dev/null
    rmdir "$HUD_DIR" 2>/dev/null
    return 0
}
md5_of() { set -- $(md5 "$1" 2>/dev/null); echo "$1"; }
FW_TARGETS="/system/app/HKMC_GPM.odex /system/app/HKMC_DiPO.odex /system/app/Iap2ServerApp.odex /system/app/HKMC_Navi_ExSL.odex /system/app/PhoneProjection.odex /system/lib/libautoreceiver_infobank.so /system/lib/libCarPlayAudio.so /system/lib/libCarPlayCore.so /system/lib/libiap2session.so"
# cache_fresh (batch audit 12-24 C2): NEMESIS keeps the outputs of a removed package in its cache (livepatch/cache/out/<stock md5>.<key>, 1.17.1 - 1.17.4) and gives them to an install of the same version without
# running a step: no .ports line and no port record is written, and the server's switches, the canary and the stale look, which all go by those, did not see what is mounted. So an install that finds no record of ours
# (the first one, or one after a removal), or an app that an install left undecided (STORE/no-answer), takes the kept outputs of our own stock files out of the cache before NEMESIS looks (the preinstall runs
# first, pkg.c do_fresh_install): every step runs and writes its record. Only a cache: a file that is not there is made again (livepatch.c prepare: is_file first)
cache_fresh() {
    local d=$R/data/nemesis/livepatch/cache/out f=$R/data/local/tmp/$ID.stock.$$ t m x n=0 why=
    for x in "$STORE/no-answer"/*; do [ ! -f "$x" ] || why="an app was left undecided"; done
    [ -n "$why" ] || [ -s "$R/data/nemesis/$ID.ports" ] || why="no record of our ports"
    [ -n "$why" ] || return 0
    rm -rf "${R}/data/nemesis/livepatch/work/${ID:?}" 2>/dev/null   # what a stopped repair had finished: an install of the same version takes that over without a step as well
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
store_remove() {   # 0.6.4 (uninstall parity): a real uninstall, after the service and the log reader stopped: everything of ours in STORE (evt/ day counters, guide, ring.*,
    # capture*, cap/, repair-boot, ...) and the .ports / .wanted lines; only the stopped list stays when an app could not be started again (release_stopped kept it). .log and .reported stay (outside.txt)
    local f n=0
    for f in "$STORE"/* "$STORE"/.[!.]*; do
        [ -e "$f" ] || continue
        [ "$f" = "$HOLD_FILE" ] && { log "kept $f (apps that could not be started again)"; continue; }
        rm -rf "$f" 2>/dev/null && n=$((n + 1))
    done
    rm -f "$R/data/nemesis/$ID.ports" "$R/data/nemesis/$ID.wanted" 2>/dev/null
    rm -rf "$R/data/nemesis/$ID.ports".* 2>/dev/null   # its lock, and what a step left that was killed while it wrote
    rmdir "$STORE" 2>/dev/null
    if [ -d "$STORE" ]; then log "state: $n removed, the folder stays ($STORE)"; else log "state: $n removed, the folder is gone"; fi
    return 0
}
# what older versions of this package left that this version no longer uses, removed once by the postinstall.
# Kept: our current state (STORE status/boot/installed/evt/guide/stopped, .log, .reported, .ports, .wanted, livepatch-*.log; a real uninstall removes STORE, .ports, .wanted: store_remove), the menu's config, the stock copies
# (backups/<id>, backups/<id>.stock: the restore's evidence) and the lane logs the ported code still writes. Only reached after the install gate let us in, i.e. no legacy
# output of ours is left in /system (gate_hud_unknown / leftover restore), so the legacy records have nothing left to put back.
STALE_PROPS="persist.gen5w.hud.aa.buf persist.gen5w.hud.facility.pic persist.gen5w.hud.judge.on"   # written by older settings bridges (judge.on: 0.7.1 test builds), read by nothing now
leftovers_clean() {
    local f a n=0 d c
    # the legacy (file-swapping, 0.1.x-0.2.x) records and build folders
    for f in "$STORE/stock" "$STORE/applied" "$STORE/added" "$STORE/fingerprint" "$STORE/set" "$STORE/integrity-locked" "$STORE/codesum.out" "$STORE/restore-left" \
             "$R/data/nemesis/$ID.made" "$R/data/nemesis/$ID.journal"; do
        [ -e "$f" ] && rm -f "$f" && n=$((n + 1)) && log "leftover removed: $f"
    done
    for d in "$STORE/auto" "$STORE/build"; do [ -d "$d" ] && rm -rf "$d" && n=$((n + 1)) && log "leftover removed: $d/"; done
    # work folders of runs that ended (hud-step and the restore have finished before any postinstall)
    for d in "$R"/data/local/tmp/jmk-hud-step.* "$R"/data/local/tmp/$ID.restore.*; do [ -d "$d" ] && rm -rf "$d" && n=$((n + 1)) && log "leftover removed: $d/"; done
    # what a killed step left of the port records' lock and of the files it was writing (audit D M1)
    for d in "$R/data/nemesis/$ID.ports".* "$STORE"/bridge-off.[0-9]* "$STORE"/steps-refused.*; do [ -e "$d" ] && rm -rf "$d" && n=$((n + 1)) && log "leftover removed: $d"; done
    # the dalvik-cache entries the legacy HUD filled for its patched apks: unused when the app has its odex (the stock state; LivePatch mounts over the odex)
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
    if [ -z "$left" ]; then rm -f "$HOLD_FILE"; else for p in $left; do echo "$p"; done > "$HOLD_FILE"; fi   # one package per line
    return 0
}
# An UPDATE is `nemesis install --update`: NEMESIS runs the OLD version's preuninstall, removes it, and only then runs the new version's preinstall. The old preuninstall leaves this mark so the
# new preinstall knows it is an update: a refusal there would leave NO version (the preflight, run by MAP before anything is removed, asked the same questions).
UPDATE_MARK=$R/data/nemesis/$ID.update
# ---- hud_ev (PROCESS-FLOWS 6z.6; ships on, 0 or a damaged list = the old seconds): what happened decides, seconds are the last limit
FLAG_READY=
flag_ready() { [ -n "$FLAG_READY" ] || { [ -f "$PKG/tools/flag-off.sh" ] && . "$PKG/tools/flag-off.sh" && FLAG_READY=1; }; }   # the one reader of the switches (tools/flag-off.sh) is there
ev_on() {
    flag_ready || return 1
    ! flag_is_off hud_ev
}
# a process of this boot is told by its pid and its start time (field 22 of /proc/<pid>/stat, clock ticks since the boot): a pid that was given out again has another one
proc_start() { local l; PST=; { read -r l < "$R/proc/$1/stat"; } 2>/dev/null || return 1; set -- ${l##*") "}; case "${20}" in ''|*[!0-9]*) return 1 ;; esac; PST=${20}; }   # PST
proc_lives() { proc_start "$1" && [ "$PST" = "$2" ]; }   # proc_lives <pid> <start>
# nem_job: the nemesis process whose hook this is, "<pid>.<start>" in NJOB (nemesis -> sh <hook>); 1 = not found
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
# update_mark_leave (the old version's preuninstall): "<version> <epoch>", as ever, and on a second line, which an older version's reader does not look at, the update itself: the NEMESIS process and the boot
update_mark_leave() {
    local b=
    mkdir -p "${UPDATE_MARK%/*}" 2>/dev/null
    { read -r b < "$R/proc/sys/kernel/random/boot_id"; } 2>/dev/null
    { echo "$VER $(date +%s)"; [ -z "$b" ] || ! nem_job || echo "job=$NJOB boot=$b"; } > "$UPDATE_MARK" 2>/dev/null
}
# parent_args: NEMESIS's own arguments (/proc/<pid>/cmdline, NUL separated): POP = its argv[1], the one word it was started with (main.c: op = argv[1], on every route: the command line, the root daemon, a queue
# job); PUPD = 1 when --update is one of the arguments. Only whole fields, never a word anywhere in the line: a zip in a folder named "uninstall", or with "--update" in its name, is still what its command says.
parent_args() {
    local a= n=0 f
    POP=; PUPD=
    if [ -n "$R" ]; then f=$R/parent.cmdline; else f=/proc/$PPID/cmdline; fi
    [ -r "$f" ] || return 0
    while IFS= read -r -d '' a || [ -n "$a" ]; do n=$((n + 1)); [ $n -ne 2 ] || POP=$a; [ $n -le 2 ] || [ "$a" != --update ] || PUPD=1; a=; done < "$f"
}
# is_update_cmd: the command that started this hook is `nemesis install --update` (works for an update FROM any older version)
is_update_cmd() { parent_args; [ "$POP" = install ] && [ -n "$PUPD" ]; }
# fresh_update_mark: the mark the old preuninstall leaves is this update's. Told by its second line: the same NEMESIS process of the same boot runs this hook (an update of an hour is one, a first
# install a minute after a failed update is none). Without that line (an older version left it), or when our own process cannot be found: not older than 15 minutes, as before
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
# real_uninstall: NEMESIS runs the preuninstall for an update too, as the old version's step. Its argv[1] decides, the same rule as the menu, the Wi-Fi Driver and jmk-split: "install" = an update, "uninstall" and
# "wipe" = a removal. Any other answer (NEMESIS is gone or not readable): a removal by mistake costs the records for good, the other way only leaves files, so the staged copy is asked: NEMESIS unpacks the new
# version before it runs this step, so an update always has one naming this id. (Until 12-24 "uninstall" anywhere in the line was a removal, and a wipe after an update that was cut off passed for an update.)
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

# leftover_restore (HUD add-on >= 0.5.1; PROCESS-FLOWS 6i): files of the LEGACY HUD (0.1.x - 0.2.x) can be left in /system although the legacy package is gone: NEMESIS removed the old version in an update whose preuninstall
# keeps the patched files ("the new postinstall checks them"), and the new install then found an odex whose code no profile knows. This puts the stock files back first, with the SAME script the migration runs
# (legacy-restore.sh: judged by the records, the made list and the stock copy's md5, never by the odex code; no provable stock copy = exit 21 and NOTHING written), so the unknown-code question that follows sees stock.
# Not run when: no legacy record of ours is on the unit; LivePatch holds any of our files (a reinstall of this build: those files are LivePatch results, never judged as legacy) or its status cannot be read.
# It never refuses an install itself: the gate after it decides what is left. One install report per version and outcome (leftover-restored, leftover-refused, leftover-failed).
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
        22) log "leftover restore: the MAP menu does not say P: nothing was written" ;;   # 0.6.4: not a failure, asked again at the next install
        *) report leftover-failed "exit $rc" ;;
    esac
    return 0
}
