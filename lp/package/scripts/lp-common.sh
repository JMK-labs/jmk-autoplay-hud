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
report() {
    local box=$R/data/local/tmp/jmk-map-menu/outbox detail=$2 tmp
    [ -d "$box" ] || return 0
    case "$1" in ''|*[!a-z0-9-]*) return 0 ;; esac
    case "$VER" in ''|*[!0-9.]*) return 0 ;; esac
    has_line "$VER $1" "$REPORTED" && return 0
    case "$detail" in *'"'*|*'\'*) detail='(detail not printable)' ;; esac
    tmp=$box/.$ID-install-$$.tmp
    echo "{\"kind\":\"jmk-report\",\"type\":\"install\",\"app\":\"$ID\",\"ver\":\"$VER\",\"msg\":\"install: $1\",\"detail\":\"$detail\",\"at\":$(date +%s)000}" > "$tmp" 2>/dev/null || { rm -f "$tmp"; return 0; }
    chmod 0644 "$tmp"
    mv "$tmp" "$box/$ID-install-$1.json" && echo "$VER $1" >> "$REPORTED"
    return 0
}
# The apps a migration run stopped are listed in STORE/stopped (written and synced before the first one was stopped: scripts/legacy-restore.sh). A list that is still there means the
# run ended without its release: those apps are started again and the list goes (a package that fails to start stays listed). Only listed packages are touched; nothing without Android up.
HOLD_FILE=$STORE/stopped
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
# is_update_cmd: the command that started this hook is `nemesis install --update` (the word --update in the parent's command line; works for an update FROM any older version).
# /proc/<pid>/cmdline is NUL-separated: grep reads the file as it is (a shell's command substitution drops the NULs and glues the words together), and the word is found as a part of the text.
is_update_cmd() {
    local f
    if [ -n "$R" ]; then f=$R/parent.cmdline; else f=/proc/$PPID/cmdline; fi
    [ -r "$f" ] || return 1
    grep -q -e '--update' "$f" 2>/dev/null
}
# fresh_update_mark: the mark the old preuninstall leaves ("<version> <epoch>") and it is not older than 15 minutes (a failed update's mark is not an update)
fresh_update_mark() {
    local v t now
    [ -f "$UPDATE_MARK" ] || return 1
    read -r v t < "$UPDATE_MARK" 2>/dev/null
    case "$t" in ''|*[!0-9]*) return 1 ;; esac
    now=$(date +%s)
    case "$now" in ''|*[!0-9]*) return 1 ;; esac
    [ $((now - t)) -ge 0 ] && [ $((now - t)) -le 900 ]
}
# real_uninstall: not the old package's uninstall step inside an update. The parent (nemesis) says "uninstall": real, whatever is staged; our package staged: an update; neither (or unreadable): real.
real_uninstall() {
    local f st l
    if [ -n "$R" ]; then f=$R/parent.cmdline; else f=/proc/$PPID/cmdline; fi
    if [ -r "$f" ] && grep -q uninstall "$f" 2>/dev/null; then return 0; fi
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
    local st l p
    st=$("$NEMESIS_BIN" livepatch status 2>/dev/null)
    [ -n "$st" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do
        for p in $LEFTOVER_PATHS; do
            case "$l" in *"$p"*) case "$l" in *unmounted*) ;; *mounted*|*farmed*) return 0 ;; esac ;; esac
        done
    done <<EOT
$st
EOT
    return 1
}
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
    case $rc in
        0) report leftover-restored "exit 0" ;;
        21) report leftover-refused "exit 21: no stock copy proves out, nothing was written" ;;
        *) report leftover-failed "exit $rc" ;;
    esac
    return 0
}
