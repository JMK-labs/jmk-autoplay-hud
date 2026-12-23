# jmk-autoplay-hud (LivePatch build): the status file the JMK MAP menu's daemon reads (AGPL-3.0, see LICENSE and NOTICE.md). Sourced after lp-common.sh and lp-settings.sh.
# ver= state=locked|reboot|active|failed set=<profile> patched=<tags> reason= knobs=<config keys with a switch> warn= converter=needed|native|unknown vals=<format of the values this add-on reads from the local JMK service>
# Nothing is compared with records any more: LivePatch holds the files, `nemesis livepatch status` says which targets are mounted.
STATUS=$STORE/status
BOOT_FILE=$STORE/boot                  # the boot that ran the install (state=reboot until another boot)
SAFE=0
boot_token() {
    local b
    b=$(cat "$R/proc/sys/kernel/random/boot_id" 2>/dev/null)
    [ -n "$b" ] || b=$(getprop ro.runtime.firstboot)
    echo "$b"
}
tag_of() {
    case "$1" in
        HKMC_GPM) echo gpm ;; HKMC_DiPO) echo dipo ;; Iap2ServerApp) echo iap2 ;; HKMC_Navi_ExSL) echo navi ;;
        PhoneProjection) echo pp ;; libautoreceiver_infobank.so) echo lib ;; libCarPlayAudio.so) echo audio ;;
        libCarPlayCore.so) echo core ;; libiap2session.so) echo iap2s ;; *) echo "$1" ;;
    esac
}
# lp_profile: "profile=<p> parts=<..> apps=<a,b> libs=<l> knobs=<keys> via=<..>" from the tool (Wireless AutoPlay's answer: the same choice every step makes), exit 10 = no profile fits
lp_profile() { sh "$PKG/tools/hud-step" profile 2>/dev/null; }
pv() {   # pv <key> <profile line>
    local w; for w in $2; do case "$w" in "$1="*) echo "${w#*=}"; return 0 ;; esac; done; return 1
}
# target_state <path>: mounted | unmounted | none, from `nemesis livepatch status` ([ASSUMED] one line per target with the word mounted, farmed or unmounted)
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
# first_boot_after_install: this boot is the one the install ran in (LivePatch mounts the outputs only at the NEXT boot): nothing is reported as failed in it
first_boot_after_install() { [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ]; }
# fail_detail: the boot-failed report's detail = the reason + the head line of `nemesis livepatch status` + each target's state (no quote or backslash: the report writer refuses those)
fail_detail() {
    local d="$REASON | livepatch: ${LP_HEAD:-none} | targets:${TARGETS:- none}" o= c
    case "$d" in *'"'*|*'\'*)   # the tool shell lacks the usual text tools: drop the two characters one by one
        while [ -n "$d" ]; do c=${d%"${d#?}"}; d=${d#?}; case "$c" in '"'|'\') ;; *) o=$o$c ;; esac; done; d=$o ;;
    esac
    echo "$d"
}
write_status() {   # write_status <state> <reason> [warn]
    local tmp=$STATUS.tmp conv
    mkdir -p "$STORE" 2>/dev/null
    conv=$(sh "$PKG/scripts/converter-check.sh" 2>/dev/null)
    conv=${conv#converter=}; conv=${conv%% *}
    {
        echo "ver=$VER"; echo "state=$1"; echo "set=$PROFILE"; echo "patched=$PATCHED"; echo "reason=$2"
        if [ -n "$REPAIR_WAIT" ]; then echo "repair_wait=1"; else echo "repair_wait=0"; fi
        echo "knobs=$KNOBS"; echo "warn=$3"; echo "converter=${conv:-unknown}"; echo "vals=1"; echo "lhold=1"
        if [ "$1" = active ] && [ "$NAVI_PRI" = ok ]; then echo "navi_pri=ok"; else echo "navi_pri=no"; fi   # 6y: MAP shows its navi priority row only on ok
        if [ "$1" = active ] && [ "$STOCKOFF" = ok ]; then echo "stockoff=ok"; else echo "stockoff=no"; fi
        if [ "$1" = active ] && [ "$SLANES" = ok ]; then echo "slanes=ok"; else echo "slanes=no"; fi   # 0.8.0 (6y.3): MAP shows "순정 내비게이션 차선 정보 띄우기" only on ok (and its flag hud_slanes)   # 6y.2: MAP shows "1순위 폰 · 2순위 없음" only on ok (and its flag hud_stockoff)
        if [ "$1" = active ] && [ "$TOGGLE" = ok ]; then echo "toggle=ok"; else echo "toggle=no"; fi   # 0.7.1 (6w): ok = active and the mounted phone apps carry the HUD switch's reader (a postinstall's reboot: no); MAP shows "HUD 길안내" only on ok (and its flag hud_toggle)
    } > "$tmp" 2>/dev/null || return 1
    chmod 0644 "$tmp"
    mv "$tmp" "$STATUS"
}
# toggle=ok|no and navi_pri=ok|no in the status (PROCESS-FLOWS 6w, 6y; MAP shows each row only on ok and checks its server flag itself): capability only, read
# from the results LivePatch shows now (the same files hud-ask reads as the live code; never a set name or a guess), judged by decide only when the state is active
# (reboot / locked / failed / safe = no). A flag change does not rewrite the status.
# phone_reader_ok <apps a,b>: the phone side can be gated. BOTH apps that send phone guidance to the cluster / HUD, HKMC_GPM (Android Auto) and HKMC_DiPO
# (CarPlay), are in the profile, mounted, and their code holds com/jmk/hud/PhoneGate with offNoClear (the gate h41_wire hooks every phone send to; grep -q on
# the mounted odex, the car's toolbox). Both, not "whichever the profile patches": the stock apps create their only cluster sender only when
# ro.product.opt.stepofspec >= 999 (seen in every held stock V035..V040; the Korean cars report 110 / 90 / 85), but no V040 car has reported its value, so an app left
# stock is not proved silent (PROCESS-FLOWS 6w). Iap2ServerApp / PhoneProjection send no guidance to the cluster: not asked.
# A result built before the gate, a table result not made again from the h44 packs: no reader -> no.
#   toggle=ok   = active + phone_reader_ok
#   navi_pri=ok = active + phone_reader_ok + HKMC_Navi_ExSL patched, mounted, with the writer of the decision (com/jmk/hud/NaviPri)
#   stockoff=ok = navi_pri=ok + that NaviPri reads persist.gen5w.hud.stock.off (6y.2; a result built before it, e.g. set h44's Navi: no)
#   slanes=ok   = active + HKMC_Navi_ExSL patched, mounted, its code reads persist.gen5w.hud.slanes.on (StockLanes, 6y.3; set h46's Navi and older: no). No phone reader
#                 needed: StockLanes adds the stock's lane frames, it gates nothing of the phone's.
PG_CLASS='Lcom/jmk/hud/PhoneGate;'
PG_MARK=offNoClear
TOGGLE=no
NAVI_PRI=no
STOCKOFF=no
SO_MARK=persist.gen5w.hud.stock.off
SLANES=no
SL_MARK=persist.gen5w.hud.slanes.on
NAVI_PRI_FILE=/data/data/com.mnsoft.navi/files/jmk-navi-pri
phone_reader_ok() {   # phone_reader_ok <apps a,b>: 0 = gated (see above), 1 = not (its log line names why)
    local a f
    for a in HKMC_GPM HKMC_DiPO; do
        case ",$1," in *,$a,*) ;; *) log "status: no phone reader: the profile does not patch $a (its stock guidance would not be gated)"; return 1 ;; esac
        f=$R/system/app/$a.odex
        [ "$(target_state "/system/app/$a.odex")" = mounted ] || { log "status: no phone reader: $a is not mounted"; return 1; }
        grep -q "$PG_CLASS" "$f" 2>/dev/null && grep -q "$PG_MARK" "$f" 2>/dev/null || { log "status: no phone reader: the mounted $a has no PhoneGate reader"; return 1; }
    done
    return 0
}
navi_pri_cap() {   # navi_pri_cap <apps a,b> <phone reader: 0|1>: NAVI_PRI=ok|no, STOCKOFF=ok|no
    NAVI_PRI=no; STOCKOFF=no
    [ "$2" = 0 ] || return 0
    case ",$1," in *,HKMC_Navi_ExSL,*) ;; *) return 0 ;; esac
    [ "$(target_state /system/app/HKMC_Navi_ExSL.odex)" = mounted ] || return 0
    grep -q 'Lcom/jmk/hud/NaviPri;' "$R/system/app/HKMC_Navi_ExSL.odex" 2>/dev/null || return 0
    NAVI_PRI=ok
    grep -q "$SO_MARK" "$R/system/app/HKMC_Navi_ExSL.odex" 2>/dev/null && STOCKOFF=ok
    return 0
}
slanes_cap() {   # slanes_cap <apps a,b>: SLANES=ok|no (6y.3)
    SLANES=no
    case ",$1," in *,HKMC_Navi_ExSL,*) ;; *) return 0 ;; esac
    [ "$(target_state /system/app/HKMC_Navi_ExSL.odex)" = mounted ] || return 0
    grep -q "$SL_MARK" "$R/system/app/HKMC_Navi_ExSL.odex" 2>/dev/null && SLANES=ok
    return 0
}
# decide: sets STATE REASON PROFILE PATCHED KNOBS (and TOGGLE NAVI_PRI STOCKOFF) from the tool's profile and LivePatch's own status
STATE=; REASON=; PROFILE=; PATCHED=; KNOBS=
LP_HEAD=; TARGETS=     # for the boot-failed report: the first line of `livepatch status` (wrapper= safe=) and each target's state word
# port_mounted (PA=<App>): a porter-path port of this app (hud-step's /data/nemesis/jmk-autoplay-hud.ports line "<App> 0 <pack> <t> n|- <in> <out> <set> <part>", PROCESS-FLOWS 6t) seen mounted
# for the first time: the fifth word becomes this boot's time, and one report "install: port-<app>-mounted-<in8>" (tools/port-report.sh; detail + boot= up=, the field watch's start)
PORTS=$R/data/nemesis/$ID.ports
PR_ROOT=$R
PR_OK=0
if [ -f "$PKG/tools/port-report.sh" ]; then . "$PKG/tools/port-report.sh"; PR_OK=1; fi
port_line() {   # port_line <App>: that app's ports line in PL (empty: none)
    local l
    PL=
    [ -f "$PORTS" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do set -- $l; [ "$1" = "$PA" ] && { PL=$l; return 0; }; done < "$PORTS"
    return 1
}
port_detail() {   # the report detail of the line in PL (RCW = the rc word, SW = the switch word), with the boot words
    local pv=
    set -- $PL
    [ $# -ge 10 ] && { shift 9; pv=" $*"; set -- $PL; }   # 0.6.2: the mode word and the provenance hud-step wrote (fam= ctx= key= fw= eng= deps=)
    [ -n "$pv" ] || pv=" odex"
    echo "app=$1 pack=$3 rc=$RCW in=$6 out=$7 set=$8 mode=${pv# } sw=$SW $(port_boot)"
}
port_mounted() {
    local l t=$PORTS.$$ b hit= x
    port_line || return 0
    set -- $PL
    # hud-step >= 0.8.0 writes "n" (not mounted yet), 0.7.x wrote "-": both are a first mount here (an upgrade over a 0.7.x line
    # that LivePatch's cache kept, with no port run, reports once too). 0.7.x's own port_mounted takes only "-", so a 0.8.0 line left by a failed update is never its report.
    [ "$2" = 0 ] && { [ "$5" = - ] || [ "$5" = n ]; } || return 0
    b=$(port_boot); b=${b%% *}; b=${b#boot=}
    : > "$t" 2>/dev/null || return 0
    while IFS= read -r l || [ -n "$l" ]; do set -- $l; if [ "$1" = "$PA" ]; then x="$1 $2 $3 $4 $b $6 $7 $8 ${9:--}"; [ $# -ge 10 ] && { shift 9; x="$x $*"; }; echo "$x" >> "$t"; else echo "$l" >> "$t"; fi; done < "$PORTS"
    mv "$t" "$PORTS"
    set -- $PL
    log "porter path: $PA is mounted for the first time (pack $3, ported at $4, this boot $b)"
    [ $PR_OK = 1 ] && RCW=mounted SW=on && port_send "$VER" "port-$(port_app "$PA")-mounted-$(port_in8 "$6")" "$(port_detail)"
    return 0
}
# ports_check (at boot, after stale): hud-ask ports (5k) says 13 when a port is mounted while the server's switch says off: an app of ours among the names gets one
# "install: port-<app>-off-mounted-<in8>" report; then LivePatch rebuilds this package once per boot ("nemesis livepatch repair <id>": the steps run again, the switched-off port passes, 10)
ports_check() {
    local out rc names n
    out=$(sh "$PKG/tools/hud-step" ports 2>/dev/null); rc=$?
    [ $rc -eq 13 ] || return 0
    names=; for n in $out; do case "$n" in ports=off:*) names=${n#ports=off:} ;; esac; done
    log "boot: a mounted port is switched off by the server ($names)"
    IFS=,; set -- $names; IFS=" 	
"
    for n in "$@"; do
        PA=${n%.odex}
        if port_line; then set -- $PL; RCW=off-mounted SW=off; [ $PR_OK = 1 ] && port_send "$VER" "port-$(port_app "$PA")-off-mounted-$(port_in8 "$6")" "$(port_detail)"; fi
    done
    if [ "$DECIDE_REPAIR" = 1 ]; then repair_once "ports-off:$names"; else log "boot: the repair of the switched-off ports is the boot service's (not in an install)"; fi
    return 0
}
# nport_off_check (at boot, after ports_check; 0.8.3: hud_nport is default ON, only explicit hud_nport=0 turns it off): hud-step reads hud_nport only while LivePatch builds,
# and NEMESIS caches that build (§6p), so setting hud_nport=0 alone leaves a port nport made mounted. A .ports line with rc 0 and eng=nport+… while flag_get hud_nport is 0:
# LivePatch rebuilds this package once per boot (repair: the steps run again with nport off -> stock). Only the boot service
# repairs (DECIDE_REPAIR=1), as ports_check.
# One repair per set of lines. STORE/nport-off keeps "asked <boot> <key>" (key = the first four words, app rc pack epoch, of each line named) once a repair
# was asked for them (not when it was deferred: busy / not P); the same lines in a later boot are not repaired again: one log line and one report "install: nport-off-stopped",
# then "stopped <boot> <key>" and only the log line (the same boot: only the log line, as repair_once's once per boot). Other lines (a new port, a new epoch) are a new key. hud-step's port_forget keeps the lines honest; this is the cap behind it.
# Decide runs this in state failed too (a target unmounted or missing after a boot), not only active: a car whose nport result was taken down still rebuilds.
# 0.8.3 round2 C & round3: consistent fail-safe OFF check across hud-step, HudAsk, and lp-status (0 = nport is OFF: hud_nport=0 or flags path exists and is not a readable regular file; broken symlink = absent like Java File.exists)
nport_is_off() {
    local f l
    for f in "$STORE/flags-override" "$R/data/nemesis/jmk-updates/flags"; do
        [ -e "$f" ] || continue
        if [ ! -f "$f" ] || [ ! -r "$f" ]; then return 0; fi
        while IFS= read -r l || [ -n "$l" ]; do case "$l" in hud_nport=0) return 0 ;; hud_nport=1) return 1 ;; esac; done < "$f"
    done
    return 1
}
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
# 0.8.3 audit #3 & round2 B: half-bridge recovery at boot. If any bridge app has rc=0 in .ports while STORE/bridge-off is active for the current set
# (or another bridge app has rc=10 in .ports for the same set), OR if STORE/bridge-off names a later bridge peer (Iap2ServerApp / PhoneProjection,
# covering all-table profiles where DiPO/Iap2 ran before the failed peer without .ports entries), trigger one immediate repair_once (jobmode= as ports-off)
# so HudAsk (seeing STORE/bridge-off) closes the bridge atomically for all 3 apps. Capped once per key in STORE/bridge-half.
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
    elif [ ! -f "$PORTS" ]; then
        case "$bo" in
            "set=$cur_set app=Iap2ServerApp "*|"set=$cur_set app=PhoneProjection "*)
                bo_app=${bo#set=$cur_set app=}; bo_app=${bo_app%% *}
                ok_apps="table"; key="table:$cur_set:$bo_app" ;;
            *) return 0 ;;
        esac
    else
        return 0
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
kv_lines() { local l; for l in "$@"; do echo "$l"; done; }   # one key=value per line (the tool shell has no printf)
# repair_mark <state> <cause> <boot> <at>: the mark as the shared repair-marks rule writes it (state=checking while busy / P are looked at, then state=repairing; AutoPlay 1.2.5 the same,
# so the menu's words do not flicker), tmp + mv, 0600
repair_mark() { { kv_lines "pkg=$ID" "state=$1" "cause=$2" "boot=$3" "pid=$$" "at=$4" > "$REPAIR_RUN.tmp" && chmod 0600 "$REPAIR_RUN.tmp" && mv "$REPAIR_RUN.tmp" "$REPAIR_RUN"; } 2>/dev/null || { rm -f "$REPAIR_RUN.tmp"; return 1; }; }
# repair_once <why>: our own `nemesis livepatch repair <id>`, at most once per boot (STORE/repair-boot holds the boot token). Outside a job, with Android up, NEMESIS swaps the
# changed targets at once and stops their stop= apps (the built NEMESIS.data gives a stop= to each [patch.N] whose lp/package/targets line names one: build_lp_package.py;
# livepatch.c lp_swap_add / lp_swap_flush). 0.6.4 (marks: the shared repair-marks rule, the same words as the menu and AutoPlay):
#   ① our "repair running" mark FIRST (STORE/repair-running/<id>: pkg= cause= boot= pid= at=, one per line; 0600; tmp + mv), then the others are looked at:
#   ② busy = the menu's install mark is valid (its boot= is this boot and its pid= lives), AutoPlay's repair mark is valid (/data/nemesis/jmk-autoplay/repair-running/*),
#      NEMESIS's queue/job.lock is held (a FLOCK in /proc/locks on its inode),
#      a NEMESIS queue job is queued|running, or a nemesis install / uninstall / update /
#      wipe / queue run / livepatch repair process runs -> our mark goes, the repair waits for the next boot ("repair-deferred" report)
#   ③ P from the menu (jmkmap.Ops park --strict, MAP fcb74e81: every model's gear and speed through the shared ParkMeans rule, the same answer as AutoPlay's; exit 0 only at p):
#      only exit 0 with park=p goes on (an Ops without --strict answers open with exit 0: the word check holds it). Not P, and a gear that cannot be read (park=open, no answer, no menu, "later" after three tries
#      10 s apart) -> the same as busy (a gear that cannot be read is "not P", the next boot asks again; AutoPlay does the same)
#   ②' our mark says state=repairing, then busy once more (P can take seconds), right before the repair (AutoPlay the same order); another repairer's
#      mark counts only with state=repairing (or none): a "checking" one does not hold us (as AutoPlay)
#   ④ the repair, watched for progress (no cpu growth of its tree for 120 s, or past 60 min: stopped with its whole tree, TERM then KILL); our mark goes in every outcome;
#      STORE/repair-last keeps rc= secs= cause= boot= at=
# A mark of an earlier boot (a power cut while it ran) is not "running": the menu reads boot= and pid=; the boot service and the postinstall drop it (repair_mark_sweep).
REPAIR_RUN=$STORE/repair-running/$ID; REPAIR_LAST=$STORE/repair-last
MENU_INSTALL_MARK=$R/data/local/tmp/jmk-map-menu/install-running
# 0.6.4: no fixed limit. A repair with no kept result ports for minutes (DiPO alone > 3 min on V040). The same watch as the menu's installs
# (MAP PorterWatch, AutoPlay): every 5 s, progress = since the last look the tree's cpu time (utime+stime+cutime+cstime of every process under the repair) grew, or
# /data/nemesis/usb-session/ui.progress changed, or the repair's output, NEMESIS's logs/livepatch-<id>.log or our step log grew, or a process of the tree waits for a NEMESIS lock
# (a "->" line of /proc/locks). No progress for REPAIR_STALL s (120) or past REPAIR_CAP s (60 min): the tree is stopped (TERM, up to 10 s, KILL). A "still working" line each minute.
REPAIR_STALL=${JMK_REPAIR_STALL:-120}; REPAIR_CAP=${JMK_REPAIR_CAP:-3600}
fsize() {   # fsize <file>: its size from `ls -ld` (the word before the date: the toolbox's YYYY-MM-DD, the Mac's month); empty when it is not there
    local w prev=
    set -f
    for w in $(ls -ld "$1" 2>/dev/null); do
        case "$w" in [0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]|Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) set +f; echo "$prev"; return 0 ;; esac
        prev=$w
    done
    set +f
}
repair_progress() {   # repair_progress <pid>: a line that changes while the repair works ("wait" when a process of its tree waits for a NEMESIS lock)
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
    read -r ui < "$R/data/nemesis/usb-session/ui.progress" 2>/dev/null
    echo "cpu=$n ui=$ui out=$(fsize "$STORE/repair.out") log=$(fsize "$R/data/nemesis/logs/livepatch-$ID.log") step=$(fsize "$R/data/nemesis/livepatch-$ID.log")"
}
mark_field() {   # mark_field <file> <key>: the value of key=<value> in a mark (the shared repair-marks rule: key=value, one per line)
    local l
    [ -f "$1" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in "$2="*) echo "${l#*=}"; return 0 ;; esac; done < "$1"
    return 1
}
mark_valid() {   # mark_valid <file>: its boot= is this boot and its pid= lives (never judged by time)
    local b p
    b=$(mark_field "$1" boot) && [ -n "$b" ] && [ "$b" = "$(boot_token)" ] || return 1
    p=$(mark_field "$1" pid); case "$p" in ''|*[!0-9]*) return 1 ;; esac
    [ -d "$R/proc/$p" ]
}
# job_lock_holder: a FLOCK held on NEMESIS's queue/job.lock (an install from the NEMESIS Manager, USB or the queue holds it the whole job; queue.c JOB_LOCK).
# The lock file's inode from the toolbox's `ls -i` (no stat on the car), then /proc/locks: "N: FLOCK ADVISORY WRITE <pid> <maj>:<min>:<inode> 0 EOF" (a waiter's line has "->"
# after "N:", so its second word is not FLOCK). Prints the holder's pid; 0 = held. Cannot be read (no /proc/locks, no inode from ls -i) = not held, logged
# "nemesis job.lock unreadable (...)": the other busy checks (menu mark, queue .job, nemesis processes) still decide (AutoPlay's fd-link check ends the same way).
job_lock_holder() {
    local f=$R/data/nemesis/queue/job.lock ino l
    [ -f "$f" ] || return 1   # no lock file: NEMESIS has run no job since it was made (nothing to hold)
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
repair_busy() {   # prints what keeps the repair back; 0 = busy
    local f l p
    mark_valid "$MENU_INSTALL_MARK" && { echo "the menu installs"; return 0; }
    p=$(job_lock_holder) && { echo "nemesis job.lock held (pid $p)"; return 0; }
    for f in "$R"/data/nemesis/jmk-autoplay/repair-running/*; do   # the other repairer's valid mark (AutoPlay: kinds, canary)
        [ -f "$f" ] && mark_valid "$f" || continue
        case "$(mark_field "$f" state)" in checking) continue ;; esac   # HUD yields to repairing (or no state line), not to checking (both yielding would lose the boot's repair)
        echo "AutoPlay repairs (${f##*/})"; return 0
    done
    for f in "$R"/data/nemesis/queue/*.job; do
        [ -f "$f" ] || continue
        while IFS= read -r l || [ -n "$l" ]; do case "$l" in state=queued|state=running) echo "NEMESIS queue ${f##*/} is ${l#state=}"; return 0 ;; esac; done < "$f"
    done
    for f in "$R"/proc/[0-9]*/cmdline; do   # argv as AutoPlay reads it: argv0 is nemesis (a path ending /nemesis), argv1 [argv2] the job's words
        [ -r "$f" ] || continue
        p=${f%/cmdline}; p=${p##*/}; [ "$p" = "$$" ] && continue
        l=$(cat "$f" 2>/dev/null)   # the shell drops the NULs: "nemesis<argv1><argv2>…"
        case "$l" in
            nemesisinstall*|*/nemesisinstall*|nemesisuninstall*|*/nemesisuninstall*|nemesisupdate*|*/nemesisupdate*|nemesiswipe*|*/nemesiswipe*|\
            nemesisqueuerun*|*/nemesisqueuerun*|nemesislivepatchrepair*|*/nemesislivepatchrepair*) echo "a nemesis job runs (pid $p)"; return 0 ;;
        esac
    done
    return 1
}
# park_ask: one `jmkmap.Ops park --strict` with a time limit (a stuck call would keep our "checking" mark alive and the menu waiting): PARK_GUARD s by the clock,
# then the call's tree is stopped and the answer is "no answer" (not P). Sets PARK_OUT and PARK_RC.
PARK_GUARD=${JMK_PARK_GUARD:-15}
park_ask() {
    local f=$STORE/park.out pid t l mapd=$R/data/nemesis/apps/jmk-map-menu
    rm -f "$f" "$f.rc"
    if [ -n "$R" ]; then   # tests only: the answer from JMK_PARK_*; JMK_PARK_SLEEP makes the call hang, JMK_PARK_THEN_SRC/DST lets another writer act while P is asked
        ( [ -z "$JMK_PARK_SLEEP" ] || { t=$(date +%s); while [ $(( $(date +%s) - t )) -lt "$JMK_PARK_SLEEP" ]; do :; done; }   # a hang without the shimmed sleep
           [ -z "$JMK_PARK_THEN_SRC" ] || cat "$JMK_PARK_THEN_SRC" > "$JMK_PARK_THEN_DST"
          kv_lines "ops: park start" "park=${JMK_PARK_WORD:-p} P=1 speed=0 believed=1 strict=1" "ops: park done rc=${JMK_PARK_RC:-0}" > "$f"; echo "${JMK_PARK_RC:-0}" > "$f.rc" ) &   # the runner's three lines
    elif [ -f "$mapd/bin/mapmenu.dex" ]; then
        ( ANDROID_DATA=$mapd/var CLASSPATH=$mapd/bin/mapmenu.dex /system/bin/app_process /system/bin jmkmap.Ops park --strict > "$f" 2>/dev/null </dev/null; echo $? > "$f.rc" ) &
    else PARK_OUT="no menu"; PARK_RC=9; return 0; fi
    pid=$!; t=$(date +%s 2>/dev/null)
    while kill -0 "$pid" 2>/dev/null; do [ $(( $(date +%s 2>/dev/null) - t )) -lt "$PARK_GUARD" ] 2>/dev/null || break; sleep 1; done
    if kill -0 "$pid" 2>/dev/null; then killtree_hard "$pid"; wait "$pid" 2>/dev/null; PARK_OUT="no answer in $PARK_GUARD s (stopped)"; PARK_RC=124
    else wait "$pid" 2>/dev/null; PARK_RC=; PARK_OUT=; read -r PARK_RC < "$f.rc" 2>/dev/null; [ -n "$PARK_RC" ] || PARK_RC=99
        # the Ops runner prints "ops: park start", then the step's "park=<word> P= speed= believed= strict=1", then "ops: park done rc=<n>": only the park= line is the answer
        while IFS= read -r l || [ -n "$l" ]; do case "$l" in park=*) PARK_OUT=$l; break ;; esac; done < "$f" 2>/dev/null; fi
    rm -f "$f" "$f.rc"
    return 0
}
repair_park() {   # 0 = P (park=p, exit 0); 1 = anything else: not P, or a gear that cannot be read (held to the next boot)
    local n=0
    while :; do
        park_ask
        [ "$PARK_RC" = 2 ] && [ $n -lt 3 ] || break
        n=$((n + 1)); sleep 10
    done
    log "boot: repair: park: ${PARK_OUT:-no answer} (exit $PARK_RC)"
    case "$PARK_RC:$PARK_OUT" in 0:park=p|0:park=p\ *) return 0 ;; 1:*) return 1 ;; esac   # PARK_OUT is the park= line, never the runner's first line
    log "boot: repair: gear unknown: held to the next boot (not P)"
    return 1
}
repair_once() {
    local why=$1 b t0 t1 tr0 pid rc n secs busy last moved now c why2 said jobmode reqb nch0 rw_b rw_m
    b=$(boot_token)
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
    if busy=$(repair_busy); then   # P can take seconds: busy once more AFTER our mark says repairing, right before the repair (AutoPlay the same: no gap between look and write)
        rm -f "$REPAIR_RUN"; REPAIR_WAIT="busy: $busy"; echo "$b $REPAIR_WAIT" > "$STORE/repair-wait" 2>/dev/null; log "boot: repair deferred to the next boot: $busy, seen after the P question ($why)"
        report_line install "install: repair-deferred" "why=busy cause=$why what=$busy" "repair-deferred" || true; return 1
    fi
    log "boot: nemesis livepatch repair $ID ($why)"
    rm -f "$STORE/repair.rc"; tr0=$(date +%s 2>/dev/null)
    # 0.6.4: a stale repair runs in NEMESIS's job mode (NEMESIS_JOB set: livepatch.c lp_swap_add logs "<target> changed; reboot to apply" and asks for a
    # reboot instead of swapping: no app is stopped now, boot-apply mounts the new outputs at the next boot). The server's emergency switch (ports-off) swaps at once, as before.
    case "$why" in ports-off:*|bridge-half:*) jobmode= ;; *) jobmode=jmk-autoplay-hud-repair ;; esac
    reqb=0; [ -f "$REBOOT_REQ" ] && reqb=1
    nch0=$(grep -c "changed; reboot to apply" "$NEMESIS_LOG" 2>/dev/null); case "$nch0" in ''|*[!0-9]*) nch0=0 ;; esac
    [ -z "$jobmode" ] || log "boot: repair in NEMESIS's job mode: the change applies at the next boot, no app is stopped now"
    ( if [ -n "$jobmode" ]; then NEMESIS_JOB=$jobmode "$NEMESIS_BIN" livepatch repair "$ID"; else "$NEMESIS_BIN" livepatch repair "$ID"; fi > "$STORE/repair.out" 2>&1; echo $? > "$STORE/repair.rc" ) &   # the exit code through a file: a wait on a child the shell already reaped says 127
    pid=$!; last=; moved=$tr0; why2=; said=$tr0
    while kill -0 "$pid" 2>/dev/null; do   # the progress watch (as the menu's PorterWatch), every 5 s
        now=$(date +%s 2>/dev/null); c=$(repair_progress "$pid")
        if [ "$c" = wait ] || [ "$c" != "$last" ]; then last=$c; moved=$now; fi
        [ $((now - moved)) -lt "$REPAIR_STALL" ] 2>/dev/null || { why2="no progress for $REPAIR_STALL s"; break; }
        [ $((now - tr0)) -lt "$REPAIR_CAP" ] 2>/dev/null || { why2="past the $REPAIR_CAP s cap"; break; }
        [ $((now - said)) -lt 60 ] 2>/dev/null || { said=$now; log "boot: repair: still working ($((now - tr0)) s; $c)"; }
        sleep 5
    done
    if [ -n "$why2" ] && kill -0 "$pid" 2>/dev/null; then
        killtree_hard "$pid"; wait "$pid" 2>/dev/null; rc=stopped; n=$(( $(date +%s 2>/dev/null) - tr0 ))
        log "WARNING: nemesis livepatch repair $ID stopped with its whole tree: $why2 (after $n s; the old patches stay until the next repair)"
        report_line install "install: repair-cut" "cause=$why why=$why2 secs=$n" "repair-cut" || true
    else wait "$pid" 2>/dev/null; read -r rc < "$STORE/repair.rc" 2>/dev/null; case "$rc" in ''|*[!0-9]*) rc=unknown ;; esac; fi
    rm -f "$STORE/repair.rc" "$STORE/repair.out"
    [ -z "$jobmode" ] || repair_job_after "$reqb" "$nch0" "$why"
    t1=$(date +%s 2>/dev/null); case "$t0$t1" in ''|*[!0-9]*) secs=? ;; *) secs=$((t1 - t0)) ;; esac
    rm -f "$REPAIR_RUN"
    kv_lines "rc=$rc" "secs=$secs" "cause=$why" "boot=$b" "at=$t1" > "$REPAIR_LAST" 2>/dev/null
    [ "$rc" = 0 ] && return 0
    [ "$rc" = stopped ] || log "WARNING: nemesis livepatch repair $ID failed (exit $rc)"
    return 1
}
# repair_dir_ensure: the marks' folder is there before any repair (the menu daemon watches it with inotify, DirWatch; a folder that is not there gets no watch)
repair_dir_ensure() { mkdir -p "${REPAIR_RUN%/*}" 2>/dev/null; chmod 0700 "${REPAIR_RUN%/*}" 2>/dev/null; [ -d "${REPAIR_RUN%/*}" ] || log "WARNING: the repair marks' folder could not be made (the menu cannot watch it)"; return 0; }
REBOOT_REQ=$R/data/nemesis/queue/reboot.req; NEMESIS_LOG=$R/data/nemesis/nemesis.log; NEMESIS_TOKEN=$R/dev/.nemesis-boot
# repair_job_after <reboot.req there before: 0|1> <"changed; reboot to apply" lines before> <cause>: after a job-mode repair. NEMESIS's own log says which targets changed
# (counted); the reboot request the job mode left ("reboot <NEMESIS boot token>", queue.c cmd_reboot) would make the NEXT queue run reboot the car at its end, so it is removed,
# but only when it was not there before the repair and its words are ours (this boot's token). Anything else stays and is reported.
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
# repair_mark_sweep: the boot service's start: a repair-running mark of an earlier boot (a power cut while it ran) goes, with a log line and a report
repair_mark_sweep() {
    local b c
    [ -f "$REPAIR_RUN" ] || return 0
    b=$(mark_field "$REPAIR_RUN" boot)
    [ -n "$b" ] && [ "$b" = "$(boot_token)" ] && return 0
    c=$(mark_field "$REPAIR_RUN" cause); rm -f "$REPAIR_RUN" "$REPAIR_RUN.tmp"
    log "boot: a repair of an earlier boot did not end (power cut?): its mark is dropped (cause=$c)"
    report_line install "install: repair-cut" "cause=power was=$c boot=${b%"${b#????????}"}" "repair-cut-power" || true
}
# 0.6.4: a stale mount asks for the repair once in every boot that finds it (only the boot service: DECIDE_REPAIR=1); STORE/stale-asked keeps
# "<count of boots asked> <names>" (0.6.7: the count first, the names may hold spaces: hud-ask stale names every stale app, "HKMC_GPM PhoneProjection"; an older
# "<names> <count>" line reads as no count and starts over once). Reports, so the server counts how often a repair fixes it (report_line: not held back by the once-per-version rule):
#   asked   install "install: stale-repair-asked" detail "names=<n> n=<k> boot=<8>"    the boot after: no longer stale -> "install: stale-repaired" detail "names=<n> n=<k>"
# next batch (a NQ5 V040 car 12-12: AutoPlay's canary sent PhoneProjection back to stock, hud-ask kept calling it stale, every boot asked a repair; the boots repeated):
# after STALE_MAX boots that asked a repair for the same names and are still stale, no repair is asked again (a repair that did not help twice will not help a
# third time: it only re-runs the steps, the porter too). One report "install: stale-repair-stopped"; the state stays failed with that reason. The count goes only when
# a boot finds it no longer stale (stale_fixed: hud-step stale answered 0, never on no answer) or with the whole folder at a real uninstall; an update keeps it.
STALE_MAX=2; [ -z "$R" ] || STALE_MAX=${JMK_STALE_MAX:-2}   # the Mac tests of the repair's own mechanics raise it (a sandbox root only)
stale_repair() {
    local k=0 b n0=; b=$(boot_token)
    [ -f "$STORE/stale-asked" ] && { read -r k n0 < "$STORE/stale-asked"; case "$k" in ''|*[!0-9]*) k=0; n0= ;; esac; }
    [ "$n0" = "$1" ] || k=0   # other names: a new count
    if [ "$k" -ge "$STALE_MAX" ]; then
        REASON="$REASON (repaired $STALE_MAX times and still stale: not asked again)"
        if [ "$k" -eq "$STALE_MAX" ]; then
            echo "$((k + 1)) $1" > "$STORE/stale-asked" 2>/dev/null   # one more than the repairs: the stop was reported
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
stale_fixed() {
    local n k
    [ -f "$STORE/stale-asked" ] || return 0
    read -r k n < "$STORE/stale-asked"; rm -f "$STORE/stale-asked"
    case "$k" in ''|*[!0-9]*) k=0 ;; esac; [ "$k" -le "$STALE_MAX" ] || k=$STALE_MAX   # the repairs asked (a stopped count is one more)
    log "boot: no longer stale after $k repair(s) ($n)"
    report_line install "install: stale-repaired" "names=$n n=$k" "stale-repaired" || true
}
decide() {
    local prof rc a l apps libs miss= unm= t k st ts phr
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
    # 0.6.4: NEMESIS's own safe mode (livepatch/safe, or a boot loop) shows the stock files on purpose: not a failure of ours. Its own state word "safe"
    # (the menu: not "설치 실패"), no boot-failed report; the next boot without safe mode judges as always (active again when the targets are mounted).
    case "$LPST" in *safe=1*) SAFE=1; STATE=safe; REASON="NEMESIS LivePatch safe mode is on: the stock files are shown"; return 0 ;; esac
    SAFE=0
    prof=$(lp_profile); rc=$?
    PROFILE=$(pv profile "$prof")
    if [ $rc -ne 0 ] || [ -z "$PROFILE" ] || [ "$PROFILE" = none ]; then
        case "$prof" in *"the code could not be read"*) PROFILE=; STATE=failed; REASON="the code of this unit's stock apps could not be read (no answer, even after a retry): the firmware was not judged"; return 0 ;; esac
        case "$prof" in *"could not be read"*) PROFILE=; STATE=failed; REASON="the stock files could not be read (nemesis livepatch stock failed): the firmware was not judged"; return 0 ;; esac
        PROFILE=; STATE=locked; REASON="no patch for this firmware: its stock code is in no profile"; return 0
    fi
    KNOB_KEYS=; k=${prof#*" knobs="}; [ "$k" = "$prof" ] || KNOB_KEYS=${k%" via="*}   # the keys hold spaces between them; the value ends at " via="
    for k in $KNOB_KEYS; do KNOBS="$KNOBS,$k"; done; KNOBS=${KNOBS#,}
    if [ -z "$LPST" ]; then STATE=failed; REASON="nemesis livepatch status gave nothing"; return 0; fi
    apps=$(pv apps "$prof"); libs=$(pv libs "$prof")
    IFS=,; set -- $apps; IFS=" 	
"
    for a in "$@"; do
        ts=$(target_state "/system/app/$a.odex"); TARGETS="$TARGETS $a=$ts"
        case "$ts" in
            mounted) PATCHED="$PATCHED,$(tag_of "$a")"; PA=$a; port_mounted ;;
            unmounted) unm="$unm $a" ;;
            *) miss="$miss $a" ;;
        esac
    done
    IFS=,; set -- $libs; IFS=" 	
"
    for a in "$@"; do ts=$(target_state "/system/lib/$a"); TARGETS="$TARGETS $a=$ts"; [ "$ts" = mounted ] && PATCHED="$PATCHED,$(tag_of "$a")"; done
    for a in libCarPlayCore.so libCarPlayAudio.so libiap2session.so; do [ "$(target_state "/system/lib/$a")" = mounted ] && PATCHED="$PATCHED,$(tag_of "$a")"; done
    PATCHED=${PATCHED#,}
    # In the boot that ran the install every row is listed "unmounted" (or not at all): LivePatch mounts the outputs at the NEXT boot ("changed; reboot to apply"), so that is the state "reboot",
    # not a failure (0.3.4 fix: the false "boot-failed" reports of 0.3.1-0.3.3). After another boot an unmounted or missing target is real.
    if [ -n "$unm" ]; then
        if [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ]; then STATE=reboot; REASON=""; else STATE=failed; REASON="LivePatch took these down at boot:$unm"; fi
        [ "$STATE" = failed ] && [ "$DECIDE_REPAIR" = 1 ] && { nport_off_check; bridge_half_check; }   # the off switch and half-bridge check reach a failed car too
        return 0
    fi
    if [ -n "$miss" ]; then
        if [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ]; then STATE=reboot; REASON=""; else STATE=failed; REASON="not mounted after the reboot:$miss"; fi
        [ "$STATE" = failed ] && [ "$DECIDE_REPAIR" = 1 ] && { nport_off_check; bridge_half_check; }   # the off switch and half-bridge check reach a failed car too
        return 0
    fi
    # Every target is mounted. A mounted part whose code is still the stock code is a pass-through LivePatch cached (or a patch that never applied): NEMESIS reuses that file on a
    # reinstall of the same version, so only `nemesis livepatch repair` (no cache) or a newer HUD version (a new tool md5 is a new cache key) rebuilds it. Judged once, at boot.
    st=$(sh "$PKG/tools/hud-step" stale 2>/dev/null); rc=$?
    if [ $rc -eq 12 ]; then
        local st_raw=${st#stale=} st_names st_bpopen=0
        case "$st_raw" in
            *" kind=bpopen") st_bpopen=1; st_names=${st_raw%" kind=bpopen"} ;;
            *) st_names=$st_raw ;;
        esac
        if [ "$st_bpopen" = 1 ]; then
            # Audit round2 #6: ONLY hud_bpopen-newly-stale bridge apps keep the already-mounted HUD active
            # and fall through to compute TOGGLE / NAVI_PRI / STOCKOFF / SLANES (so MAP never drops hud_on,
            # and a 2nd service start in the same boot stays active too).
            STATE=active
            REASON="bridge update waiting for repair: $st_names"
            [ "$DECIDE_REPAIR" = 1 ] && stale_repair "$st_names"
        else
            STATE=failed; REASON="mounted result is stale: $st_names is the stock file, not our build. Run nemesis livepatch repair $ID, or install a newer version"
            [ "$DECIDE_REPAIR" = 1 ] && stale_repair "$st_names"
            return 0
        fi
    else
        STATE=active; REASON=""
    fi
    phr=1; phone_reader_ok "$apps" && phr=0   # 6w / 6y: one judgement of the phone side for both lines
    [ $phr -eq 0 ] && TOGGLE=ok
    navi_pri_cap "$apps" $phr
    slanes_cap "$apps"
    [ "$DECIDE_REPAIR" = 1 ] && [ $rc -eq 0 ] && stale_fixed   # 0.6.7 (review): only a real "not stale" ends the count; no answer (1: hud-ask timed out, a signal) keeps it
    ports_check
    nport_off_check
    bridge_half_check
}
