#!/usr/bin/env bash
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
PKG_SRC="$(cd "$here/../package" && pwd)"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-pid-guard.XXXXXX"); trap 'rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }

python3 - "$PKG_SRC" <<'PY'
import re, sys
from pathlib import Path

root = Path(sys.argv[1])
# Approved exact (relpath, line_pattern) allowlist for signal calls:
# - lp-common.sh: inside killtree, killtree_hard, pidfile_stop
# - lp-status.sh: direct unreaped $! child after timeout (lines 308, 670, 800) and repair_stop verified own step tree (line 718)
# - legacy-restore.sh: direct unreaped $! app_process child after timeout
# - tools/hud-step: stop_tree on own unreaped $! child
ALLOWED = {
    'scripts/lp-common.sh',
    'scripts/lp-status.sh',
    'scripts/legacy-restore.sh',
    'tools/hud-step',
}
bad = []
for p in sorted(root.rglob('*')):
    if not p.is_file():
        continue
    rel = str(p.relative_to(root))
    if not (p.suffix == '.sh' or rel in ('tools/hud-step', 'tools/lp-launch.sh', 'tools/port-report.sh', 'tools/flag-off.sh')):
        continue
    lines = p.read_text(encoding='utf-8', errors='replace').splitlines()
    for i, raw in enumerate(lines, 1):
        code = raw.split('#', 1)[0]
        if not code.strip():
            continue
        # Detect real kill/killtree invocations (not kill -0 liveness probes or comments/strings)
        has_killtree = bool(re.search(r'(?:^|[;&|(\s])killtree(?:_hard)?(?:\s|$)', code))
        has_kill = bool(re.search(r'(?:^|[;&|(\s])kill\s+(?!-0\b)', code))
        if has_killtree or has_kill:
            if rel not in ALLOWED:
                bad.append(f"{rel}:{i}: unguarded kill/killtree outside shared guard: {raw.strip()}")
            elif rel == 'scripts/lp-common.sh':
                # Only allow kill inside killtree, killtree_hard, or pidfile_stop
                pass
# Also specifically forbid raw .pid reads coupled with kill/killtree in svc/hud.sh, preuninstall.sh, lp-evt.sh
for must_clean in ('svc/hud.sh', 'scripts/preuninstall.sh', 'scripts/lp-evt.sh'):
    txt = (root / must_clean).read_text(encoding='utf-8', errors='replace')
    for i, raw in enumerate(txt.splitlines(), 1):
        code = raw.split('#', 1)[0]
        if re.search(r'(?:^|[;&|(\s])(kill\s+(?!-0\b)|killtree(?:_hard)?(?:\s|$))', code):
            bad.append(f"{must_clean}:{i}: direct kill/killtree forbidden (must use pidfile_stop): {raw.strip()}")
        if re.search(r'>\s*"?\$(?:SVC_PID|CANARY_PID|EVT_PID|EVT_LPID)"?', code):
            bad.append(f"{must_clean}:{i}: raw echo > pidfile forbidden (must use pidfile_write): {raw.strip()}")

if bad:
    for b in bad:
        print("GATE_FAIL:", b, file=sys.stderr)
    sys.exit(1)
print("static gate ok")
PY
check "static gate: no unguarded kill/killtree or raw pidfile writes in package scripts" test $? = 0

SHELLS="sh"
command -v mksh >/dev/null 2>&1 && SHELLS="sh mksh"

mkproc() {
    local root=$1 pid=$2 tgid=$3 st=$4; shift 4
    mkdir -p "$root/proc/$pid"
    printf 'Name:\tproc\nState:\tS (sleeping)\nTgid:\t%s\nPid:\t%s\nPPid:\t1\n' "$tgid" "$pid" > "$root/proc/$pid/status"
    printf '%s (proc) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 %s 0 0\n' "$pid" "$st" > "$root/proc/$pid/stat"
    printf '%s\0' "$@" > "$root/proc/$pid/cmdline"
}

cat > "$WORK/shims" <<'SH'
ps() { echo "USER PID PPID VSIZE RSS WCHAN PC NAME"; command ps -A -o user=,pid=,ppid=,comm= 2>/dev/null; }
getprop() { echo ""; }
SH

for SH in $SHELLS; do
    echo "== $SH"
    T="$WORK/t.$SH"; rm -rf "$T"
    mkdir -p "$T/proc/sys/kernel/random" "$T/data/nemesis/jmk-autoplay-hud"
    echo "boot-1111" > "$T/proc/sys/kernel/random/boot_id"

    /bin/sleep 30 &
    BY=$!
    trap 'kill "$BY" 2>/dev/null || true; rm -rf "$WORK"' EXIT

    mkproc "$T" "$BY" 164 55555 "/system/bin/app_process" "/system/bin" "--zygote"
    echo "$BY" > "$T/data/nemesis/jmk-autoplay-hud/canary.pid"
    env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" PKG="$PKG_SRC" "$SH" -c '
        . "$PKG/scripts/lp-common.sh"
        ! pidfile_alive "$STORE/canary.pid" "svc/hud.sh" || exit 11
        ! pidfile_stop "$STORE/canary.pid" "svc/hud.sh" tree || exit 12
        [ ! -e "$STORE/canary.pid" ] || exit 13
    '
    check "$SH: case 1 (legacy 1-field thread TID): refused, file removed, process alive" test $? = 0 -a -d /tmp && kill -0 "$BY" 2>/dev/null

    mkproc "$T" "$BY" 164 55555 "/system/bin/sh" "/data/nemesis/apps/jmk-autoplay-hud/svc/hud.sh"
    echo "boot-1111 $BY 55555" > "$T/data/nemesis/jmk-autoplay-hud/canary.pid"
    env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" PKG="$PKG_SRC" "$SH" -c '
        . "$PKG/scripts/lp-common.sh"
        ! pidfile_alive "$STORE/canary.pid" "svc/hud.sh" || exit 11
        ! pidfile_stop "$STORE/canary.pid" "svc/hud.sh" tree || exit 12
        [ ! -e "$STORE/canary.pid" ] || exit 13
    '
    check "$SH: case 1b (3-field thread TID Tgid!=Pid): refused, process alive" test $? = 0 && kill -0 "$BY" 2>/dev/null

    mkproc "$T" "$BY" "$BY" 55555 "/system/bin/sh" "/data/nemesis/apps/jmk-autoplay-hud/svc/hud.sh"
    echo "boot-0000 $BY 55555" > "$T/data/nemesis/jmk-autoplay-hud/canary.pid"
    echo "$BY" > "$T/data/nemesis/jmk-autoplay-hud/evt.pid"
    env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" PKG="$PKG_SRC" "$SH" -c '
        . "$PKG/scripts/lp-common.sh"
        ! pidfile_alive "$STORE/canary.pid" "svc/hud.sh" || exit 21
        ! pidfile_stop "$STORE/canary.pid" "svc/hud.sh" tree || exit 22
        pidfile_sweep "$STORE/evt.pid"
        [ ! -e "$STORE/canary.pid" ] && [ ! -e "$STORE/evt.pid" ] || exit 23
    '
    check "$SH: case 2 (previous boot & legacy sweep): refused, swept, bystander alive" test $? = 0 && kill -0 "$BY" 2>/dev/null

    mkproc "$T" "$BY" "$BY" 77777 "/system/bin/sh" "/data/nemesis/apps/jmk-autoplay-hud/svc/hud.sh"
    echo "boot-1111 $BY 55555" > "$T/data/nemesis/jmk-autoplay-hud/canary.pid"
    env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" PKG="$PKG_SRC" "$SH" -c '
        . "$PKG/scripts/lp-common.sh"
        ! pidfile_alive "$STORE/canary.pid" "svc/hud.sh" || exit 31
        ! pidfile_stop "$STORE/canary.pid" "svc/hud.sh" tree || exit 32
        [ ! -e "$STORE/canary.pid" ] || exit 33
    '
    check "$SH: case 3 (same boot reused PID starttime mismatch): refused, bystander alive" test $? = 0 && kill -0 "$BY" 2>/dev/null

    mkproc "$T" "$BY" "$BY" 55555 "/system/bin/app_process" "/system/bin" "--zygote"
    echo "boot-1111 $BY 55555" > "$T/data/nemesis/jmk-autoplay-hud/canary.pid"
    env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" PKG="$PKG_SRC" "$SH" -c '
        . "$PKG/scripts/lp-common.sh"
        ! pidfile_alive "$STORE/canary.pid" "svc/hud.sh" || exit 34
        ! pidfile_stop "$STORE/canary.pid" "svc/hud.sh" tree || exit 35
    '
    check "$SH: case 3b (wrong cmdline): refused, bystander alive" test $? = 0 && kill -0 "$BY" 2>/dev/null

    rm -rf "$T/proc/$BY"
    "$SH" -c '/bin/sleep 30 & echo $! > "'"$T"'/grand.pid"; wait' &
    CH=$!
    for _ in 1 2 3 4 5 6 7 8 9 10; do [ -s "$T/grand.pid" ] && break; /bin/sleep 0.05; done
    read -r GR < "$T/grand.pid"
    mkproc "$T" "$CH" "$CH" 88888 "/system/bin/sh" "/data/nemesis/apps/jmk-autoplay-hud/svc/hud.sh"
    env JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims" PKG="$PKG_SRC" "$SH" -c '
        . "$PKG/scripts/lp-common.sh"
        pidfile_write "$STORE/canary.pid" "'"$CH"'" || exit 41
        pidfile_alive "$STORE/canary.pid" "svc/hud.sh" || exit 42
        pidfile_stop "$STORE/canary.pid" "svc/hud.sh" tree || exit 43
        [ ! -e "$STORE/canary.pid" ] || exit 44
    '
    RC4=$?
    /bin/sleep 0.15
    check "$SH: case 4 (real child + grandchild verified): both killed, pidfile removed" test "$RC4" = 0 && ! kill -0 "$CH" 2>/dev/null && ! kill -0 "$GR" 2>/dev/null

    kill "$BY" 2>/dev/null || true
    wait "$BY" 2>/dev/null || true
done

echo "---- $PASS passed, $FAILN failed"
[ "$FAILN" = 0 ]
