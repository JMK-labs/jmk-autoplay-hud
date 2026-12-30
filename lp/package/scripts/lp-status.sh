# jmk-autoplay-hud (LivePatch build): the status file the JMK MAP menu's daemon reads (AGPL-3.0, see LICENSE and NOTICE.md). Sourced after lp-common.sh and lp-settings.sh.
# ver= state=locked|reboot|active|failed|checking|safe set=<profile> patched=<tags> reason= knobs=<config keys with a switch> warn= converter=needed|native|unknown vals=<format of the values this add-on reads from the local JMK service>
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
lp_profile() { boot_ask profile; }
# boot_ask <profile|stale|ports>: one question of hud-step. In the boot service's judgement (DECIDE_REPAIR=1; not the postinstall's) hud-step may keep and take AutoPlay's
# `judges` answer between the three (STORE/judges-boot): one VM fewer for the second and the third (hud-step judge_words, PROCESS-FLOWS 6x)
JUDGES_BOOT=$STORE/judges-boot
boot_ask() {
    local rc= l o= _rem=$BOOT_ANS _nl='
'
    while [ -n "$_rem" ]; do   # the answer boot_all brought: the lines before its own "hud-step: end <verb> rc=<n>"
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
# boot_all: the boot judgement's three questions in one VM (hud-step bootq, PROCESS-FLOWS 6x "one VM"); BOOT_ANS empty or without an answer = boot_ask asks that one alone, as before.
# Not in the boot the install ran in: only the profile question is asked there (the targets are mounted at the next boot).
BOOT_ANS=
boot_all() {
    BOOT_ANS=
    [ "$DECIDE_REPAIR" = 1 ] || return 0
    flag_is_off hud_onevm && return 0   # switched off (hud-step onevm_on asks the same reader; this only saves the empty question)
    [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ] && return 0
    BOOT_ANS=$(JMK_HUD_BOOT_ASK=1 sh "$PKG/tools/hud-step" bootq 2>/dev/null)
    return 0
}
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
# step_times (next batch, PROCESS-FLOWS 6x "times"): what the steps of the install that just ran took, from their lines in STORE/steptimes (hud-step step_time; the last run's only), as one
# report "install: step-times": s=<all steps, seconds> and per kind (plan = judges + plan + portok when asked with it), vm=<VMs started> steps=<n> facts=<steps that used the facts>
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
# changed_look (next batch, PROCESS-FLOWS 6z): of the apps nport itself could not port (their .ports line says no=nport10), which are not the firmware's own any more. CHANGED=<App,..>: the
# list tools/known-stock has another code for this firmware and app than this car's stock had. UNSEEN=<App:first 8 of its code,..>: the others (no line for this firmware, or the very code of
# the line): stock we have not ported yet. A line of another firmware, or whose stock file is not there any more, says nothing. Asked anew at every status; nothing is kept.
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
        # the stock file is still the one that was refused; not asked in the boot of the install (what is mounted then is the version before; the line was just written from the stock)
        if [ ! -f "$BOOT_FILE" ] || [ "$(boot_token)" != "$(cat "$BOOT_FILE" 2>/dev/null)" ]; then
            live=$(md5_of "$R/system/app/$a.odex"); [ -n "$live" ] && [ "$live" = "$6" ] || continue
        fi
        known=
        if [ -f "$PKG/tools/known-stock" ]; then
            echo "$prod $a" > "$STORE/known.key" 2>/dev/null; key=$(md5_of "$STORE/known.key"); rm -f "$STORE/known.key" 2>/dev/null
            [ ${#key} != 32 ] || while read -r k v; do [ "$k" = "${key%????????????????????}" ] && known=$v; done < "$PKG/tools/known-stock"
            case "$known" in *[!0-9a-f]*) known= ;; esac   # a damaged list line says nothing
        fi
        if [ ${#known} = 32 ] && [ "$known" != "$code" ]; then
            CHANGED=${CHANGED:+$CHANGED,}$a; log "status: $a was not ported and is not this firmware's own app (its code $code, the firmware's $known): the menu says so"
        else
            whose="of a firmware the list does not know"; [ -z "$known" ] || whose="the firmware's own"
            UNSEEN=${UNSEEN:+$UNSEEN,}$a:${code%????????????????????????}; log "status: $a was not ported; its code $code is $whose: the menu asks for its files"
        fi
    done < "$PORTS"
}
write_status() {   # write_status <state> <reason> [warn]
    local tmp=$STATUS.tmp conv
    mkdir -p "$STORE" 2>/dev/null
    changed_look
    conv=$(sh "$PKG/scripts/converter-check.sh" 2>/dev/null)
    conv=${conv#converter=}; conv=${conv%% *}
    {
        echo "ver=$VER"; echo "state=$1"; echo "set=$PROFILE"; echo "patched=$PATCHED"; echo "reason=$2"
        if [ -n "$REPAIR_WAIT" ]; then echo "repair_wait=1"; else echo "repair_wait=0"; fi
        echo "knobs=$KNOBS"; echo "warn=$3"; echo "converter=${conv:-unknown}"; echo "vals=1"; echo "lhold=1"
        if [ "$1" = active ] && [ "$NAVI_PRI" = ok ]; then echo "navi_pri=ok"; else echo "navi_pri=no"; fi   # 6y: MAP shows its navi priority row only on ok
        if [ "$1" = active ] && [ "$STOCKOFF" = ok ]; then echo "stockoff=ok"; else echo "stockoff=no"; fi
        if [ "$1" = active ] && [ "$SLANES" = ok ]; then echo "slanes=ok"; else echo "slanes=no"; fi   # 0.8.0 (6y.3): MAP shows "순정 내비게이션 차선 정보 띄우기" only on ok (and its flag hud_slanes)   # 6y.2: MAP shows "1순위 폰 · 2순위 없음" only on ok (and its flag hud_stockoff)
        if [ "$1" = active ] && [ "$CPSCALE" = ok ]; then echo "cpscale=ok"; else echo "cpscale=no"; fi   # 1.0.4 (6z.12): MAP shows CarPlay scale selector only when libCarPlayCore + DiPO carry CpScale
        if [ "$1" = active ] && [ "$FPLAY" = ok ]; then echo "fplay=ok"; else echo "fplay=no"; fi         # 1.0.4 (2026-12-29): MAP shows 처음 연결 시 음악 재생 끄기 only when GPM or DiPO carries FirstPlay
        if [ "$1" = active ] && [ "$FPLAY_GPM" = ok ]; then echo "fplay_gpm=ok"; else echo "fplay_gpm=no"; fi
        if [ "$1" = active ] && [ "$FPLAY_DIPO" = ok ]; then echo "fplay_dipo=ok"; else echo "fplay_dipo=no"; fi
        [ -z "$STOCK_APPS" ] || echo "stock_apps=$STOCK_APPS"   # audit D M5: apps whose port did not come about: LivePatch shows them as mounted (a copy of the stock file). patched= keeps them: the menu (3.0.1 on) takes a missing pp there for a car whose files it should ask for
        [ -z "$CHANGED" ] || echo "changed=$CHANGED"; [ -z "$UNSEEN" ] || echo "unseen=$UNSEEN"   # 6z: only when there is one (an older menu reads neither)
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
CPSCALE=no
cpscale_cap() {   # cpscale_cap <apps a,b>: CPSCALE=ok iff libCarPlayCore.so & HKMC_DiPO.odex are mounted and carry CpScale hooks (6z.12)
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
fplay_cap() {   # fplay_cap <apps a,b>: FPLAY=ok iff mounted HKMC_GPM.odex or HKMC_DiPO.odex carries com/jmk/hud/FirstPlay (optional per firmware)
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
port_none() { set -- $PL; [ "$2" = 10 ]; }   # the line in PL: the step let the stock file through (hud-step ppass; a later answer that is no port takes the line away)
checked_out() {   # checked_out <names>: CK_LEFT = the names without those whose own build failed the on-car check of this very set (hud-step table_check): the stock file is the decided result, a repair would only build the same again
    local n l set=; CK_LEFT=
    [ -f "$PKG/tools/p/set" ] && read -r set < "$PKG/tools/p/set" 2>/dev/null
    for n in $1; do
        PA=$n
        if port_line && port_none; then case " $PL " in *" no=odexcheck "*) l=$PL; set -- $l; [ "$8" != "$set" ] || continue ;; esac; fi
        CK_LEFT=${CK_LEFT:+$CK_LEFT }$n
    done
}
canary_line() { local n rest; [ -f "$STORE/ports-pass" ] || return 1; while read -r n rest; do [ "${n%.odex}" = "$1" ] && return 0; done < "$STORE/ports-pass"; return 1; }   # this car's canary sent it back
sent_back() {   # sent_back <App>: 0 = stock on purpose although there is a build of ours: a canary's pass line, or it is of the bridge and the bridge is closed for this set (PhoneProjection: or it was built here before)
    local set= bo=
    [ "$1" != PhoneProjection ] || [ ! -f "$PORTS_DIR/$1" ] || return 0   # this car had a build of ours for it (its record), so there is one: a server's switch took it out
    ! canary_line "$1" || return 0
    case "$1" in HKMC_DiPO|Iap2ServerApp|PhoneProjection) ;; *) return 1 ;; esac
    [ -f "$PKG/tools/p/set" ] && read -r set < "$PKG/tools/p/set" 2>/dev/null
    [ -f "$STORE/bridge-off" ] && read -r bo < "$STORE/bridge-off" 2>/dev/null
    case "$bo" in "set=$set "?*) return 0 ;; esac
    return 1
}
# lp_left (12-25, PROCESS-FLOWS 6z.9): what NEMESIS left as the stock file. Up to 1.17.4 it mounted a copy of the stock file when every step had passed it through (10) and kept its row: such a target read
# "mounted", and everything below judges it so (stock_apps=, stale, no-answer, the half bridge). 1.18.0 mounts nothing for it and keeps no row (livepatch.c build_target, lp_commit), and does not mount the
# copies an older NEMESIS left either (lp_boot_apply): "none" and "unmounted", which read here as a mount that failed. Told by facts, never by NEMESIS's version, and said to the rest of this file as "mounted":
#   waits   swap.wait names the target with this boot's id, or swap.job names it (a job between its commit and its swap): the change comes with the restart, until then the system shows what it showed (1.18.0
#           lists the new row at once, 1.17.4 what is mounted). LP_WAITS: every target of ours that waits, one that is up with an older output too. It is neither repaired nor judged: no count ends for it, no
#           port is reported as mounted, the firmware is not written down as good
#   copy    unmounted, its row's output is the row's stock file, and that is the file there now
#   ours    no row, the file is there, and our own record says why: STORE/no-answer/<App>, .ports: 10 for this very file, or a canary's pass line with the md5 of this very file
#   weaker  no row; a canary's pass line that holds another word (an app's holds the md5 of its code: canary_code asks for it, only when nothing else has an answer); the bridge is closed or PhoneProjection was built here before (sent_back), or only NEMESIS's note livepatch/cache/pass/<md5 of the file>.<key>. Enough for an app that Wireless AutoPlay's
#           profile leaves out; one it still names is to be built, so there it is asked about like the others, and neither stale nor waiting for an answer it is what it was: failed
# Not in the boot the install ran in: there everything waits for the restart. LP_LEFT: the apps and libraries read so; LP_NOTED: those of the weaker kind
LP_PASS=$R/data/nemesis/livepatch/cache/pass; LP_WAIT=$R/data/nemesis/livepatch/swap.wait; LP_JOB=$R/data/nemesis/livepatch/swap.job; LP_SAFEB=$R/data/nemesis/livepatch/safeboot
LP_LEFT=; LP_NOTED=; LP_WAITS=
lp_safe() {   # NEMESIS is in safe mode: `livepatch status` says only the one that was switched on; 1.18.0 writes "<boot id> <2|3>" for the one it takes by itself, for that boot (Android did not start, or restarted again and again)
    local b w id
    case "$LPST" in *safe=1*) return 0 ;; esac
    [ -f "$LP_SAFEB" ] || return 1
    { read -r id < "$R/proc/sys/kernel/random/boot_id"; read -r b w < "$LP_SAFEB"; } 2>/dev/null
    [ -n "$id" ] && [ "$b" = "$id" ] || return 1
    case "$w" in 2|3) return 0 ;; esac
    return 1
}
lp_waits() {   # lp_waits <target>
    local b t id
    # swap.job has no boot id; the boot takes it away, so with the wrapper on it is this boot's
    case "$LP_HEAD" in *wrapper=1*) if [ -f "$LP_JOB" ]; then while IFS='	' read -r t b || [ -n "$t" ]; do [ "$t" = "$1" ] && return 0; done < "$LP_JOB"; fi ;; esac
    [ -f "$LP_WAIT" ] || return 1
    { read -r id < "$R/proc/sys/kernel/random/boot_id"; } 2>/dev/null; [ -n "$id" ] || return 1
    while read -r b t || [ -n "$b" ]; do [ "$b" = "$id" ] && [ "$t" = "$1" ] && return 0; done < "$LP_WAIT"
    return 1
}
canary_code() {   # canary_code <App>: 0 = a canary's pass line of this app holds the md5 of the code in the file there now, or the code could not be read; 1 = there is no such line. A VM (tools/codesum.jar, at most 20 s)
    # Its ANDROID_DATA is a folder of its own, made for the run and removed after it: this service has the one of whoever started NEMESIS's watchdog (init: /data; the Manager, adb, another package's program: any, or none),
    # and KitKat's app_process dies without a dalvik-cache it can write; a cache folder is not shared with a program that may have a file of it mapped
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
            case "$t" in *.odex) ;; *) continue ;; esac   # no row for a library: nothing below asks for one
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
    [ $PR_OK = 0 ] || ports_lock || log "WARNING: the lock of $PORTS could not be had"
    : > "$t" 2>/dev/null || { [ $PR_OK = 0 ] || ports_unlock; return 0; }
    while IFS= read -r l || [ -n "$l" ]; do set -- $l; if [ "$1" = "$PA" ]; then x="$1 $2 $3 $4 $b $6 $7 $8 ${9:--}"; [ $# -ge 10 ] && { shift 9; x="$x $*"; }; echo "$x" >> "$t"; else echo "$l" >> "$t"; fi; done < "$PORTS"
    mv "$t" "$PORTS"; [ $PR_OK = 0 ] || ports_unlock
    set -- $PL
    log "porter path: $PA is mounted for the first time (pack $3, ported at $4, this boot $b)"
    [ $PR_OK = 1 ] && RCW=mounted SW=on && port_send "$VER" "port-$(port_app "$PA")-mounted-$(port_in8 "$6")" "$(port_detail)"
    return 0
}
# ports_check (at boot, after stale): hud-ask ports (5k) says 13 when a port is mounted while the server's switch says off: an app of ours among the names gets one
# "install: port-<app>-off-mounted-<in8>" report; then LivePatch rebuilds this package once per boot ("nemesis livepatch repair <id>": the steps run again, the switched-off port passes, 10)
ports_check() {
    local out rc names n k=0 s0= n0= set=
    out=$(boot_ask ports); rc=$?
    [ $rc -ne 0 ] || [ -n "$LP_WAITS" ] || rm -f "$STORE/ports-off" 2>/dev/null   # nothing that is up is switched off: the count goes (no answer keeps it, nor a change that waits for the restart)
    [ $rc -eq 13 ] || return 0
    names=; for n in $out; do case "$n" in ports=off:*) names=${n#ports=off:} ;; esac; done
    log "boot: a mounted port is switched off by the server ($names)"
    IFS=,; set -- $names; IFS=" 	
"
    for n in "$@"; do
        PA=${n%.odex}
        if port_line; then set -- $PL; RCW=off-mounted SW=off; [ $PR_OK = 1 ] && port_send "$VER" "port-$(port_app "$PA")-off-mounted-$(port_in8 "$6")" "$(port_detail)"; fi
    done
    # The plan and this look are one rule in Wireless AutoPlay (whatever is named here is built no more). Should they ever disagree, the repair makes the same file again and every start would ask for one: two
    # that ran for the same names and this set changed nothing, so there is no third, and one report (batch audit 12-24; as the stale and the nport repair)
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
# nport_off_check (at boot, after ports_check; 0.8.3: hud_nport is default ON, only explicit hud_nport=0 turns it off): hud-step reads hud_nport only while LivePatch builds,
# and NEMESIS caches that build (§6p), so setting hud_nport=0 alone leaves a port nport made mounted. A .ports line with rc 0 and eng=nport+… while flag_get hud_nport is 0:
# LivePatch rebuilds this package once per boot (repair: the steps run again with nport off -> stock). Only the boot service
# repairs (DECIDE_REPAIR=1), as ports_check.
# One repair per set of lines. STORE/nport-off keeps "asked <boot> <key>" (key = the first four words, app rc pack epoch, of each line named) once a repair
# was asked for them (not when it was deferred: busy / not P); the same lines in a later boot are not repaired again: one log line and one report "install: nport-off-stopped",
# then "stopped <boot> <key>" and only the log line (the same boot: only the log line, as repair_once's once per boot). Other lines (a new port, a new epoch) are a new key. hud-step's port_forget keeps the lines honest; this is the cap behind it.
# Decide runs this in state failed too (a target unmounted or missing after a boot), not only active: a car whose nport result was taken down still rebuilds.
# hud_nport, the same reading as hud-step's nport_on and AutoPlay's HudAsk.nportOff: off = a real 0 of a good file only. A damaged or unreadable list is not off: until 12-24 an unreadable one had this service take a
# working add-on down with a repair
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
# 0.8.3 audit #3 & round2 B: half-bridge recovery at boot. If any bridge app has rc=0 in .ports while STORE/bridge-off is active for the current set
# (or another bridge app has rc=10 in .ports for the same set), OR if STORE/bridge-off names a later bridge peer (Iap2ServerApp / PhoneProjection,
# covering all-table profiles where DiPO/Iap2 ran before the failed peer without .ports entries), trigger one immediate repair_once (jobmode= as ports-off)
# so HudAsk (seeing STORE/bridge-off) closes the bridge atomically for all 3 apps. Capped once per key in STORE/bridge-half.
row_kind() {   # row_kind <App>: ours | stock | none, from NEMESIS's table (fw_table read it): the output's md5 against the stock's
    local row=${FW_ROWS#*"|/system/app/$1.odex|"} s
    [ "$row" != "$FW_ROWS" ] || { if was_left "$1"; then echo stock; else echo none; fi; return 0; }   # (1.18.0 has no row for what it left stock)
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
        # no bridge app that the porter made: one from the table (audit D-03: looked at only without a .ports file, which any other app's port makes). NEMESIS's own table says what is up: the
        # carrier HKMC_DiPO ours while a peer is the stock file, or PhoneProjection, whose only build is the bridge's, ours while HKMC_DiPO is the stock file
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
#   ④ the repair, watched for progress (no cpu growth of its tree for 120 s, or past 60 min: stopped with its whole tree, TERM then KILL, but only while its plan has a target to make: plan_todo; the key off,
#      the gear and another job end our steps, never NEMESIS: repair_stop); our mark goes in every outcome;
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
    { read -r ui < "$R/data/nemesis/usb-session/ui.progress"; } 2>/dev/null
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
# job_began: the holder of job.lock is a job at work (its pid; 0). NEMESIS's queue takes the lock for a moment also when it only looks (`queue run` with nothing to do): then no .job runs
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
# ap_park (hud_ev, 6z.6): Wireless AutoPlay's daemon hears the gear from the stock and says park=p | not | unknown in its status file (no such line = it does not hear it). The file outlives a boot: it counts only
# when it was written in this boot ($AP_BOOT_KEY= is this boot's id) and its pid= is that daemon now (by its command line, as AutoPlay itself tells it). A file without that id: ask as before.
# AP_PARK = that word; empty = ask the menu's program, as before. It is a hint for who waits (fw_held); a repair that is about to begin asks for P itself (repair_park), as AutoPlay's own do
AP_PARK=
AP_BOOT_KEY=boot
ap_says() {   # ap_says <this file's boot id> <its pid>: written in this boot by the daemon that runs now
    local bn=
    case "$2" in ''|*[!0-9]*) return 1 ;; esac
    { read -r bn < "$R/proc/sys/kernel/random/boot_id"; } 2>/dev/null
    [ -n "$1" ] && [ "$1" = "$bn" ] && grep -q jmkautoplay.AutoPlayDaemon "$R/proc/$2/cmdline" 2>/dev/null
}
# ap_power: AP_POWER = the line power= of the same file: up | down | "" (none: not written yet, or an AutoPlay without it). The word of another boot, or of a daemon that is gone, is none (hud_ev): a
# "down" left over would have this add-on rest until the daemon writes, and for the whole boot when it does not come up. A file that does not say its boot: as before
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
park_ask() {   # park_ask [hint]
    # hint: p and not by AutoPlay's line, at once and without a VM. unknown (a gear that model does not give) is the menu's to ask: its rule knows more ways
    if [ "$1" = hint ] && ap_park; then case "$AP_PARK" in p) PARK_OUT="park=p said by Wireless AutoPlay"; PARK_RC=0; return 0 ;; not) PARK_OUT="park=not said by Wireless AutoPlay"; PARK_RC=1; return 0 ;; esac; fi
    local f=$STORE/park.out pid t l mapd=$R/data/nemesis/apps/jmk-map-menu
    rm -f "$f" "$f.rc"
    if [ -n "$R" ]; then   # tests only: the answer from JMK_PARK_*, the asks counted in JMK_PARK_COUNT; JMK_PARK_SLEEP makes the call hang, JMK_PARK_THEN_SRC/DST lets another writer act while P is asked
        [ -z "$JMK_PARK_COUNT" ] || echo x >> "$JMK_PARK_COUNT"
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
port_marks_end() {   # after our watch stopped a repair: Wireless AutoPlay's marks of the ports that ran in it (porting/<App>) end here, in the same boot. A step's refused note names one boot only: a mark left
    # over two stops would count as a port that broke off, and the second such count keeps the app stock for good (PortWatch.settle). Only marks of this boot whose work folder is a step's that is gone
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
# Our repair is ended by our own steps, never by a kill of NEMESIS (batch audit 12-24). Its commit moves the new files into place one by one and writes its table after the last (lp_commit; no signal is held back):
# killed between the two, files and table disagree, and the next boot drops targets or has half a bridge. A step that says 1 makes a repair end before the commit, with everything as it was (hud-step stop_look)
LP_WORKD=$R/data/nemesis/livepatch/work/$ID; STOPF=$STORE/repair-stop
plan_todo() {   # 0 = NEMESIS's plan of this repair still has a target to make: it cannot be in its commit (that begins when no line says todo). No plan, or no such line: it may be
    local l x tab='	'
    [ -f "$LP_WORKD/plan" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do x=${l#*"$tab"}; x=${x#*"$tab"}; x=${x#*"$tab"}; [ "${x%%"$tab"*}" != todo ] || return 0; done < "$LP_WORKD/plan"   # target, new key, old key, state
    return 1
}
repair_stop() {   # repair_stop <our child's pid>: the mark for the steps that come, TERM to the ones that run: only a build step of ours, and only under that child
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
repair_left() {   # repair_left <seconds it runs>: prints what the repair waits for now: the key to be on, or P; 1 = neither. By AutoPlay's own words; a gear it does not hear is the menu's to say, asked about once a minute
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
    # the list of server switches is damaged: whether anything may be built is not known. What is mounted stays, nothing is made; not counted, so it is looked at again when a good list is there (at the latest the next boot).
    # Only for the repairs that would make something (stale, a new firmware): one that takes something out (a part the server closed, half a bridge) goes on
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
    if busy=$(repair_busy); then   # P can take seconds: busy once more AFTER our mark says repairing, right before the repair (AutoPlay the same: no gap between look and write)
        rm -f "$REPAIR_RUN"; REPAIR_WAIT="busy: $busy"; echo "$b $REPAIR_WAIT" > "$STORE/repair-wait" 2>/dev/null; log "boot: repair deferred to the next boot: $busy, seen after the P question ($why)"
        report_line install "install: repair-deferred" "why=busy cause=$why what=$busy" "repair-deferred" || true; return 1
    fi
    log "boot: nemesis livepatch repair $ID ($why)"
    rm -f "$STORE/repair.rc" "$STOPF" "$STOPF.tmp"; tr0=$(date +%s 2>/dev/null)
    # what a stopped or failed repair had finished: NEMESIS takes it over without a step (prepare: "resume", also in a repair), so a server's switch that came in between did not reach that app. Every step runs now
    # (no job of NEMESIS runs: repair_busy); what a port took long for is in our own keep
    rm -rf "${LP_WORKD:?}" 2>/dev/null
    # 0.6.4: a stale repair runs in NEMESIS's job mode (NEMESIS_JOB set: livepatch.c lp_swap_add logs "<target> changed; reboot to apply" and asks for a
    # reboot instead of swapping: no app is stopped now, boot-apply mounts the new outputs at the next boot). The server's emergency switch (ports-off) swaps at once, as before.
    case "$why" in ports-off:*|bridge-half:*|no-answer:bridge:*) jobmode= ;; *) jobmode=jmk-autoplay-hud-repair ;; esac
    reqb=0; [ -f "$REBOOT_REQ" ] && reqb=1
    nch0=$(grep -c "changed; reboot to apply" "$NEMESIS_LOG" 2>/dev/null); case "$nch0" in ''|*[!0-9]*) nch0=0 ;; esac
    [ -z "$jobmode" ] || log "boot: repair in NEMESIS's job mode: the change applies at the next boot, no app is stopped now"
    REPAIR_RAN=1   # fw_try: a repair_once that came this far is a run; one that was put off (busy, not P, no mark) is not
    ( if [ -n "$jobmode" ]; then NEMESIS_JOB=$jobmode "$NEMESIS_BIN" livepatch repair "$ID"; else "$NEMESIS_BIN" livepatch repair "$ID"; fi > "$STORE/repair.out" 2>&1; echo $? > "$STORE/repair.rc" ) &   # the exit code through a file: a wait on a child the shell already reaped says 127
    pid=$!; last=; moved=$tr0; why2=; said=$tr0; stopping=; kill2=
    while kill -0 "$pid" 2>/dev/null; do   # the progress watch (as the menu's PorterWatch), every 5 s
        now=$(date +%s 2>/dev/null)
        if [ -z "$stopping" ]; then
            # audit D M4: `livepatch repair` takes no job.lock, so an install from the NEMESIS Manager or a USB stick does not wait for it, and both use the same work folder. The holder of the lock is the
            # fact that one began: ours steps back, is not counted and waits like for any other job
            if c=$(job_began); then why2="a nemesis job began (pid $c)"; REPAIR_WAIT="busy: $why2"
            # batch audit 12-24 C4: the key and the gear are looked at while it runs too, not only before it begins. What a step had finished is kept (hud-step keep/nport): the next one goes on from there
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
    if [ -n "$kill2" ] && kill -0 "$pid" 2>/dev/null; then   # NEMESIS itself hangs
        if plan_todo; then
            killtree_hard "$pid"; wait "$pid" 2>/dev/null; port_marks_end; rc=stopped; [ -n "$why2" ] && REPAIR_RAN=; why2=${why2:+$why2, }$kill2
            log "WARNING: nemesis livepatch repair $ID stopped with its whole tree: $why2 (after $n s; the old patches stay until the next repair)"
            report_line install "install: repair-cut" "cause=$why why=$why2 secs=$n" "repair-cut" || true
        else   # nothing left to make: it may be moving the files into place. Never stopped there; this service goes on, and no other repair begins beside it (repair_busy sees it)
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
    local k=0 b n n0=; b=$(boot_token)
    for n in $1 ""; do [ -z "$n" ] || waiting "$n" || break; done   # 12-25: all of them are built already and wait for the restart (a repair by the Manager; an AutoPlay that does not know the list): no second one
    [ -n "$n" ] || { log "boot: $1 waits for the restart: no repair is asked"; return 0; }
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
# na_check (batch audit 12-24 C3): apps that an install left stock because a question got no answer, or a file could not be read then (hud-step unsure: STORE/no-answer/<name>). Not a failure and not
# decided: one repair in a boot, in P, at most NA_MAX that ran for one set; the step's real answer takes the mark away. A bridge that was closed only for a missing answer is opened for it (and closed again
# when the repair did not run); that repair swaps at once like the half bridge's. With nothing of ours up the state is "checking", after the last try "failed" (installing again builds afresh: cache_fresh)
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
    if [ -n "$br" ]; then STATE=active; REASON=; else boot_token > "$BOOT_FILE" 2>/dev/null; STATE=reboot; REASON=; fi   # built for the next boot, as after an install
}
stale_fixed() {
    local n k
    [ -f "$STORE/stale-asked" ] || return 0
    read -r k n < "$STORE/stale-asked"; rm -f "$STORE/stale-asked"
    case "$k" in ''|*[!0-9]*) k=0 ;; esac; [ "$k" -le "$STALE_MAX" ] || k=$STALE_MAX   # the repairs asked (a stopped count is one more)
    log "boot: no longer stale after $k repair(s) ($n)"
    report_line install "install: stale-repaired" "names=$n n=$k" "stale-repaired" || true
}
# ---------------------------------------------------------------- next batch (12-23; PROCESS-FLOWS 6z.4): a firmware update took our targets down
# NEMESIS compares at a boot and never builds: a stock file that changed under a row is skipped ("target changed", livepatch.c row_ok; 1.17.1 - 1.17.4), so after a firmware update every
# app of ours stayed stock until somebody installed the add-on again (12-10 .. 12-22: 13 cars). One `nemesis livepatch repair` for that firmware builds them from the new files.
# Told from a broken target by NEMESIS's own test: the md5 of the file as it is now against the stock md5 in its table (read only). One down target whose file is still the one it was built
# from = broken = nothing here (the state stays failed, as before).
GOOD_FW=$STORE/good-fw         # ro.build.fingerprint of the last boot that was judged active
FW_FILE=$STORE/fw-repair       # "<fingerprint>" / "<starts> started|done <word>": written and synced before a run
FW_WAITF=$STORE/fw-wait        # for Wireless AutoPlay (its own repair waits while this boot's line says look or wait and the service lives): "boot= state=look|wait|done pid="
LP_TABLE=$R/data/nemesis/livepatch/table
FW_MAX=2; FW_PEND=; FW_WHY=; FW_APPS=; FW_NOW=; FW_ROWS=; FW_BAD=; FW_N=0; FW_CLOSED=; FW_HELD=; REPAIR_RAN=
is_hex() { [ ${#1} = "$2" ] || return 1; case "$1" in *[!0-9a-f]*) return 1 ;; esac; return 0; }
fw_on() { ! flag_is_off hud_fw_repair; }
fw_seen() { FW_SEEN=; [ -f "$GOOD_FW" ] && IFS= read -r FW_SEEN < "$GOOD_FW" 2>/dev/null; FW_NOW=$(getprop ro.build.fingerprint); }
fw_good() {   # the boot was judged active: this firmware is the one our targets are up on
    fw_seen; [ -n "$FW_NOW" ] && [ "$FW_NOW" != "$FW_SEEN" ] || return 0
    { echo "$FW_NOW" > "$GOOD_FW.tmp" && mv "$GOOD_FW.tmp" "$GOOD_FW"; } 2>/dev/null || { rm -f "$GOOD_FW.tmp" 2>/dev/null; log "WARNING: STORE/good-fw could not be written: a firmware update would not be seen"; }
}
fw_wait() {   # fw_wait look|wait|done: said to AutoPlay
    { kv_lines "boot=$(boot_token)" "state=$1" "pid=$$" > "$FW_WAITF.tmp" && mv "$FW_WAITF.tmp" "$FW_WAITF"; } 2>/dev/null || rm -f "$FW_WAITF.tmp" 2>/dev/null
}
fw_early() {   # at the service's start, before the judgement (which takes a minute): the firmware is not the last good one: AutoPlay's repair waits for the answer
    fw_seen
    if [ -n "$FW_SEEN" ] && [ -n "$FW_NOW" ] && [ "$FW_SEEN" != "$FW_NOW" ] && fw_on; then fw_wait look; else rm -f "$FW_WAITF" 2>/dev/null; fi
}
# fw_table: NEMESIS's table, every line looked at: "<target> <output under livepatch/> <stock md5|-> <output md5>[ <40 hex: 1.17.4's key>]" and a line end after the last one.
# One line that is not so (another NEMESIS's format, a cut file) = the whole table is not used. FW_ROWS = "|<target>|<stock>|<out>|" of our targets.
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
fw_onpurpose() {   # fw_onpurpose <target> <stock> <out>: 0 = it was the stock file on purpose or by a pass, no sign that something of ours is gone
    local a=${1##*/} n i rest l
    [ "$2" = "$3" ] && return 0   # the step passed it through (a profile without it, port_off, a canary hit already taken back, a part that could not be ported)
    a=${a%.odex}
    if [ -f "$STORE/ports-pass" ]; then while read -r n i rest; do [ "${n%.odex}" = "$a" ] && [ "$i" = "$2" ] && return 0; done < "$STORE/ports-pass"; fi   # a canary hit on that very stock file, not taken back yet
    if nport_is_off && [ -f "$PORTS" ]; then while IFS= read -r l || [ -n "$l" ]; do case " $l " in "  $a "*|" $a "*) case " $l " in *" eng=nport+"*) return 0 ;; esac ;; esac; done < "$PORTS"; fi
    return 1
}
fw_judge() {   # 0 = the firmware changed under every down target and at least one of them held our build (FW_APPS); else FW_WHY says why not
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
        is_hex "$s" 32 || { FW_WHY="${t##*/} has no stock md5 in the table: whether the firmware changed it cannot be told"; break; }   # "-": there was no such file then
        [ "$live" != "$s" ] || { FW_WHY="${t##*/} is down but its stock file is the one it was built from (broken, not a firmware update)"; break; }
        fw_onpurpose "$t" "$s" "$m" && continue
        t=${t##*/}; FW_APPS=${FW_APPS:+$FW_APPS,}${t%.odex}
    done; fi
    [ -n "$FW_WHY" ] || [ -n "$FW_APPS" ] || FW_WHY="nothing of ours was in the targets that are down"
    [ -z "$FW_WHY" ] && return 0
    FW_APPS=; log "boot: not taken as a firmware update: $FW_WHY"; return 1
}
fw_count() {   # FW_N = the starts written for this firmware, FW_CLOSED=1: no more; a count of this firmware that cannot be read = closed
    local f= n= w= rest
    FW_N=0; FW_CLOSED=
    [ -f "$FW_FILE" ] || return 0
    { IFS= read -r f; read -r n w rest; } < "$FW_FILE" 2>/dev/null
    [ "$f" = "$FW_NOW" ] || return 0
    case "$n" in ''|*[!0-9]*) FW_N=$FW_MAX; FW_CLOSED=1; return 0 ;; esac
    FW_N=$n; { [ "$n" -ge $FW_MAX ] || [ "$w" != started ]; } && FW_CLOSED=1
    return 0
}
fw_put() {   # fw_put "<starts> <started|done …>": tmp, mv, sync, read back
    local f= l=
    { kv_lines "$FW_NOW" "$1" > "$FW_FILE.tmp" && mv "$FW_FILE.tmp" "$FW_FILE"; } 2>/dev/null || { rm -f "$FW_FILE.tmp" 2>/dev/null; return 1; }
    sync
    { IFS= read -r f; IFS= read -r l; } < "$FW_FILE" 2>/dev/null
    [ "$f" = "$FW_NOW" ] && [ "$l" = "$1" ]
}
fw_power() { ap_power; echo "$AP_POWER"; }
fw_held() {   # prints what a repair would wait for now; 1 = nothing. No mark, no log, no report: it is asked again and again
    local b
    # no new work with the key off: a unit woken into the delay mode at night stands in P. No word = not on, however long it takes (the service's own rest takes no word for on: here a
    # repair of minutes would begin). Our floor in depends (AutoPlay 1.4.4) writes the word with the stock's first event
    case "$(fw_power)" in up) ;; down) echo "the key to be on"; return 0 ;; *) echo "the power word"; return 0 ;; esac
    b=$(repair_busy) && { echo "busy: $b"; return 0; }
    park_ask hint
    case "$PARK_RC:$PARK_OUT" in 0:park=p|0:park=p\ *) return 1 ;; esac
    echo "P from the menu"; return 0
}
fw_try() {   # 0 = this path has the car (it ran, or it waits: FW_PEND=1); 1 = closed for this firmware, the other checks go on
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
    rm -f "$STORE/bridge-off" "$STORE/bridge-half" "$STORE/repair-boot" 2>/dev/null   # as at an install (preinstall): what the bridge met on the old stock says nothing of the new one
    REPAIR_WAIT=; REPAIR_RAN=
    if repair_once "fw:$FW_APPS"; then w=ok; else w=failed; fi
    if [ -z "$REPAIR_RAN" ]; then   # put off at the last look (busy, P gone, no mark): not a start
        fw_put "$FW_N started"
        if [ -n "$REPAIR_WAIT" ]; then FW_PEND=1; fw_wait wait; else fw_wait done; fi   # no mark could be written: not again in this boot
        return 0
    fi
    fw_put "$n done $w" || log "WARNING: firmware: the result could not be written"
    report_line install "install: fw-repair" "word=$w start=$n apps=$FW_APPS" "fw-repair" || true
    log "firmware: repair $w (start $n of $FW_MAX, $FW_APPS)"
    if [ $w = ok ]; then   # built for the next boot (NEMESIS's job mode): the same state as after an install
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
    # 0.6.4: NEMESIS's own safe mode (livepatch/safe, or a boot loop) shows the stock files on purpose: not a failure of ours. Its own state word "safe"
    # (the menu: not "설치 실패"), no boot-failed report; the next boot without safe mode judges as always (active again when the targets are mounted).
    # (12-25: and 1.18.0's livepatch/safeboot: lp_safe)
    ! lp_safe || { SAFE=1; STATE=safe; REASON="NEMESIS LivePatch safe mode is on: the stock files are shown"; return 0; }
    SAFE=0
    FW_ROWS=; lp_left
    boot_all
    prof=$(lp_profile); rc=$?
    PROFILE=$(pv profile "$prof")
    if [ $rc -ne 0 ] || [ -z "$PROFILE" ] || [ "$PROFILE" = none ]; then
        # batch audit 12-24 C5: in the boot that ran the install nothing of it is mounted yet and only the reboot shows it: "재부팅 필요" stays, whatever could not be asked or read now; the next boot asks. (The
        # service starts in that same boot: until 12-24 a silent AutoPlay made it "checking" and after six minutes "failed", which tells the driver to install again.) An answer "no profile" (10) is one
        if first_boot_after_install && { { [ $rc -ne 0 ] && [ $rc -ne 10 ]; } || case "$prof" in *"could not be read"*) true ;; *) false ;; esac; }; then PROFILE=; STATE=reboot; REASON=; return 0; fi
        case "$prof" in *"the code could not be read"*) PROFILE=; STATE=failed; REASON="the code of this unit's stock apps could not be read (no answer, even after a retry): the firmware was not judged"; return 0 ;; esac
        case "$prof" in *"could not be read"*) PROFILE=; STATE=failed; REASON="the stock files could not be read (nemesis livepatch stock failed): the firmware was not judged"; return 0 ;; esac
        PROFILE=
        # audit D M2: only hud-ask's own "no profile" (10) says that the firmware has none. Anything else is no answer (a unit too busy after the boot): the service asks again (svc/hud.sh).
        # state=checking: nothing is known to be wrong. The menu says "확인 중…" for it (any word it does not know); for failed it tells the driver to install again, for locked it asks him for files
        if [ $rc -ne 0 ] && [ $rc -ne 10 ]; then NO_ANSWER=1; STATE=checking; REASON="Wireless AutoPlay gave no answer: the firmware was not judged"; return 0; fi
        # audit D M6: a firmware update to one that no profile knows: its new stock is built all the same (the porter's rules), once, as when a profile knows it
        for t in $FW_TARGETS; do [ "$(target_state "$t")" = unmounted ] && unm="$unm ${t##*/}"; done
        if [ -n "$unm" ] && [ "$DECIDE_REPAIR" = 1 ] && ! first_boot_after_install; then
            STATE=failed; REASON="LivePatch took these down at boot:$unm"
            fw_judge && fw_try && return 0
        fi
        STATE=locked; REASON="no patch for this firmware: its stock code is in no profile"; return 0
    fi
    KNOB_KEYS=; k=${prof#*" knobs="}; [ "$k" = "$prof" ] || KNOB_KEYS=${k%" via="*}   # the keys hold spaces between them; the value ends at " via="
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
    # 12-24: hud-ask's profile leaves out an app that is the stock file on purpose (this car's canary sent it back, the bridge was closed after a peer failed). stock_apps= names it.
    # patched= only PhoneProjection: without pp there the menu takes it for a car that has no CarPlay bridge and asks the driver for its files every day (Hud.unsupportedKind)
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
    # In the boot that ran the install every row is listed "unmounted" (or not at all): LivePatch mounts the outputs at the NEXT boot ("changed; reboot to apply"), so that is the state "reboot",
    # not a failure (0.3.4 fix: the false "boot-failed" reports of 0.3.1-0.3.3). After another boot an unmounted or missing target is real.
    if [ -n "$unm" ]; then
        if [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ]; then STATE=reboot; REASON=""; else STATE=failed; REASON="LivePatch took these down at boot:$unm"; fi
        # next batch (6z.4): the firmware changed under all of them: one repair for this firmware, and nothing else this boot (the .ports lines the two checks below read are of the old stock)
        # (audit D-05: also when the new firmware's profile has an app that LivePatch has no row for yet)
        [ "$STATE" = failed ] && [ "$DECIDE_REPAIR" = 1 ] && fw_judge && fw_try && return 0
        [ "$STATE" = failed ] && [ "$DECIDE_REPAIR" = 1 ] && { ports_check; nport_off_check; bridge_half_check; }   # the off switches and the half-bridge check reach a failed car too
        return 0
    fi
    if [ -n "$miss" ]; then
        if [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ]; then STATE=reboot; REASON=""; else STATE=failed; REASON="not mounted after the reboot:$miss"; fi
        [ "$STATE" = failed ] && [ "$DECIDE_REPAIR" = 1 ] && { ports_check; nport_off_check; bridge_half_check; }   # the off switches and the half-bridge check reach a failed car too
        return 0
    fi
    # Every target is mounted. A mounted part whose code is still the stock code is a pass-through LivePatch cached (or a patch that never applied): NEMESIS reuses that file on a
    # reinstall of the same version, so only `nemesis livepatch repair` (no cache) or a newer HUD version (a new tool md5 is a new cache key) rebuilds it. Judged once, at boot.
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
    # C3: what an install left stock for want of an answer is not a failed mount: when that is all there is, the add-on is active and one repair builds it
    naw=
    if na_names; then
        case $rc in 0|12) naw=1; [ $rc = 0 ] || for a in $st_names; do case " $NA " in *" $a "*) ;; *) naw= ;; esac; done; [ -z "$naw" ] || rc=0 ;; esac
    else rm -f "$STORE/na-asked" 2>/dev/null; fi
    # 12-25: named by the profile, stock for none of the strong reasons, and neither stale nor waiting for an answer: nobody knows why, as before. (A canary's line of this very code is a strong one: asked for here)
    if [ -n "$noted" ] && [ $rc -ne 12 ] && [ -z "$naw" ]; then t=; for a in $noted; do canary_code "$a" || t="$t $a"; done; noted=$t; fi
    if [ -n "$noted" ] && [ $rc -ne 12 ] && [ -z "$naw" ]; then
        STATE=failed; REASON="not mounted after the reboot:$noted"
        [ "$DECIDE_REPAIR" = 1 ] && { ports_check; nport_off_check; bridge_half_check; }
        return 0
    fi
    # 12-25: the mount this boot already judged stale was built again and waits for the restart: hud-ask does not judge it now, so what was said stays until then
    if [ $rc -eq 0 ] && [ -n "$LP_WAITS" ] && [ "$(cat "$STORE/repair-boot" 2>/dev/null)" = "$(boot_token)" ] && [ "$(mark_field "$STATUS" state)" = failed ]; then
        t=$(mark_field "$STATUS" reason)
        case "$t" in "mounted result is stale: "*) STATE=failed; REASON=$t; ports_check; return 0 ;; esac
    fi
    if [ $rc -eq 12 ]; then
        if [ "$st_bpopen" = 1 ]; then
            # Audit round2 #6: ONLY hud_bpopen-newly-stale bridge apps keep the already-mounted HUD active
            # and fall through to compute TOGGLE / NAVI_PRI / STOCKOFF / SLANES (so MAP never drops hud_on,
            # and a 2nd service start in the same boot stays active too).
            STATE=active
            REASON="bridge update waiting for repair: $st_names"
            [ "$DECIDE_REPAIR" = 1 ] && stale_repair "$st_names"
        else
            STATE=failed; REASON="mounted result is stale: $st_names is the stock file, not our build. Run nemesis livepatch repair $ID, or install a newer version"
            # audit D M3: the server's off switch of another app first (a repair makes them all again: one a boot is enough for both)
            ports_check
            [ "$DECIDE_REPAIR" = 1 ] && stale_repair "$st_names"
            return 0
        fi
    else
        STATE=active; REASON=""
        [ -z "$naw" ] || na_check
    fi
    phr=1; phone_reader_ok "$apps" && phr=0   # 6w / 6y: one judgement of the phone side for both lines
    [ $phr -eq 0 ] && TOGGLE=ok
    navi_pri_cap "$apps" $phr
    slanes_cap "$apps"
    cpscale_cap "$apps"
    fplay_cap "$apps"
    [ "$DECIDE_REPAIR" = 1 ] && [ $rc -eq 0 ] && [ -z "$naw" ] && [ -z "$LP_WAITS" ] && stale_fixed   # 0.6.7 (review): only a real "not stale" ends the count; no answer (1: hud-ask timed out, a signal) keeps it, and a change that waits for the restart (12-25)
    # audit D-05: the apps are up, a library of ours is not: a firmware update that changed only that library is one too (the add-on stays active; without this the new firmware became the good one)
    if [ -n "$LIB_DOWN" ] && ! first_boot_after_install; then
        REASON="LivePatch took these down at boot:$LIB_DOWN"; log "boot: $REASON"
        [ "$DECIDE_REPAIR" = 1 ] && fw_judge && fw_try && return 0
    fi
    ports_check
    nport_off_check
    bridge_half_check
}
# ours_mounted: 0 = LivePatch shows a target of ours, or does not say: the settings and the server's off switches are for its code (audit D M3)
ours_mounted() { local t; [ -n "$LPST" ] || return 0; for t in $FW_TARGETS; do [ "$(target_state "$t")" = mounted ] && return 0; done; return 1; }
