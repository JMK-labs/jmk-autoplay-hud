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
    local l
    while IFS= read -r l || [ -n "$l" ]; do
        case "$l" in *"$1"*) case "$l" in *unmounted*) echo unmounted; return 0 ;; *mounted*|*farmed*) echo mounted; return 0 ;; esac ;; esac
    done <<EOT
$LPST
EOT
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
        echo "knobs=$KNOBS"; echo "warn=$3"; echo "converter=${conv:-unknown}"; echo "vals=1"; echo "lhold=1"
    } > "$tmp" 2>/dev/null || return 1
    chmod 0644 "$tmp"
    mv "$tmp" "$STATUS"
}
# decide: sets STATE REASON PROFILE PATCHED KNOBS from the tool's profile and LivePatch's own status
STATE=; REASON=; PROFILE=; PATCHED=; KNOBS=
LP_HEAD=; TARGETS=     # for the boot-failed report: the first line of `livepatch status` (wrapper= safe=) and each target's state word
decide() {
    local prof rc a l apps libs miss= unm= t k st ts
    STATE=; REASON=; PROFILE=; PATCHED=; KNOBS=; LP_HEAD=; TARGETS=
    LPST=$("$NEMESIS_BIN" livepatch status 2>/dev/null)
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in *wrapper=*) LP_HEAD=$l; break ;; esac; [ -n "$LP_HEAD" ] || LP_HEAD=$l; done <<EOT
$LPST
EOT
    LP_HEAD=${LP_HEAD:0:80}
    case "$LPST" in *safe=1*) SAFE=1; STATE=failed; REASON="NEMESIS LivePatch safe mode is on: the stock files are shown"; return 0 ;; esac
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
            mounted) PATCHED="$PATCHED,$(tag_of "$a")" ;;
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
        return 0
    fi
    if [ -n "$miss" ]; then
        if [ -f "$BOOT_FILE" ] && [ "$(boot_token)" = "$(cat "$BOOT_FILE" 2>/dev/null)" ]; then STATE=reboot; REASON=""; else STATE=failed; REASON="not mounted after the reboot:$miss"; fi
        return 0
    fi
    # Every target is mounted. A mounted part whose code is still the stock code is a pass-through LivePatch cached (or a patch that never applied): NEMESIS reuses that file on a
    # reinstall of the same version, so only `nemesis livepatch repair` (no cache) or a newer HUD version (a new tool md5 is a new cache key) rebuilds it. Judged once, at boot.
    st=$(sh "$PKG/tools/hud-step" stale 2>/dev/null); rc=$?
    if [ $rc -eq 12 ]; then
        STATE=failed; REASON="mounted result is stale: ${st#stale=} is the stock file, not our build. Run nemesis livepatch repair $ID, or install a newer version"
        return 0
    fi
    STATE=active; REASON=""
}
