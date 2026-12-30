#!/usr/bin/env bash
# lp/package/scripts/converter-check.sh + preinstall.sh in a fake car root.
here="$(cd "$(dirname "$0")" && pwd)"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-lp-gates.XXXXXX"); trap 'rm -rf "$WORK"' EXIT
PK=$WORK/pkg; cp -R "$here/../package" "$PK"; printf 'id=jmk-autoplay-hud\npackage-version=0.3.0\n' > "$PK/NEMESIS.data"   # a fixture version (the generator writes the real file)
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }
cat > "$WORK/shims" <<'SH'
md5() { command md5 -r "$1" 2>/dev/null; }
getprop() { echo; }
SH
printf '#!/bin/sh\n[ "$1" = check ] && [ -n "$LPSTATE" ] && echo "status=$LPSTATE"; [ "$LPSTATE" = FAIL ] && exit 1; exit 0\n' > "$WORK/lpatch"; chmod +x "$WORK/lpatch"
car() {   # car <name> <lpatch state> [nemesis version] [livepatch status]
    T=$WORK/car.$1; rm -rf "$T"; mkdir -p "$T/system/lib" "$T/system/xbin" "$T/data/nemesis/apps/jmk-autoplay" "$T/data/local/tmp/jmk-map-menu/outbox"
    echo lib > "$T/system/lib/libCarPlayUtils.so"
    export LPSTATE=$2 NV=${3:-1.17.1} LPS=${4:-"wrapper=1 safe=0"}
    cat > "$T/system/xbin/nemesis" <<'N'
#!/bin/sh
case "$1" in version) echo "NEMESIS $NV" ;; livepatch) echo "$LPS" ;; esac
N
    chmod +x "$T/system/xbin/nemesis"
}
export JMK_LPATCH=$WORK/lpatch
cc() { OUT=$(JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims sh "$PK/scripts/converter-check.sh" 2>&1); RC=$?; }
pre() { OUT=$(cd "$PK" && PKG="$PK" JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims sh ./scripts/preinstall.sh 2>&1); RC=$?; }

car a PATCHABLE; cc; check "PATCHABLE -> needed, exit 11" test $RC = 11; check "  line" has "converter=needed state=PATCHABLE"
car b APPLIED;   cc; check "APPLIED -> needed, exit 11" test $RC = 11
car c NATIVE;    cc; check "NATIVE -> native, exit 0" test $RC = 0; check "  line" has "converter=native state=NATIVE"
car d MISMATCH;  cc; check "MISMATCH -> native, exit 0" test $RC = 0
car e NATIVE; rm "$T/system/lib/libCarPlayUtils.so"; cc; check "no library -> native (MISSING), exit 0" test $RC = 0; check "  line" has "state=MISSING"
car f FAIL; cc; check "lpatch fails -> unknown, exit 70" test $RC = 70; check "  line" has "converter=unknown"
car g NATIVE; mkdir -p "$T/data/nemesis/jmk-autoplay-hud"; echo "libev6aac.so abc" > "$T/data/nemesis/jmk-autoplay-hud/added"; echo x > "$T/system/lib/libev6aac.so"
cc; check "our converter file still there -> needed, exit 11" test $RC = 11; check "  line" has "added=1"

car h NATIVE; pre; check "preinstall: native car passes" test $RC = 0
car i PATCHABLE; pre; check "preinstall: converter car refused (1)" test $RC = 1
check "  reason" has "converter"
check "  report written: install: needs-converter" test -f "$T/data/local/tmp/jmk-map-menu/outbox/jmk-autoplay-hud-install-needs-converter.json"
car j FAIL; pre; check "preinstall: cannot tell -> refused" test $RC = 1
check "  report converter-check-failed" test -f "$T/data/local/tmp/jmk-map-menu/outbox/jmk-autoplay-hud-install-converter-check-failed.json"
car j2 FAIL; printf 'nemesis\0install\0--update\0x.zip\0' > "$T/parent.cmdline"; pre; check "0.6.4 preinstall in an update: a converter check that cannot run is logged, not refused (a refusal would leave no add-on)" test $RC = 0
check "  the log says so" has "the converter state could not be checked"
car k NATIVE 1.16.2; pre; check "preinstall: NEMESIS 1.16.2 refused" test $RC = 1
car k2 NATIVE 1.17.0; pre; check "preinstall: NEMESIS 1.17.0 refused (1.17.1 is the floor)" test $RC = 1 -a "$(ls "$T/data/local/tmp/jmk-map-menu/outbox" | grep -c nemesis-too-old)" = 1
car k3 NATIVE 1.17; pre; check "preinstall: NEMESIS 1.17 (no patch level) refused" test $RC = 1
car k4 NATIVE 1.17.1; pre; check "preinstall: NEMESIS 1.17.1 passes the version check" test $RC = 0
car k5 NATIVE 1.17.2; pre; check "preinstall: NEMESIS 1.17.2 passes" test $RC = 0
car k6 NATIVE 1.18.0; pre; check "preinstall: NEMESIS 1.18.0 passes" test $RC = 0
car l NATIVE 1.17.0 "wrapper=0 safe=0"; pre; check "preinstall: wrapper off refused" test $RC = 1
car m NATIVE 1.17.1 "wrapper=1 safe=1"; pre; check "preinstall: safe mode refused" test $RC = 1
car n NATIVE 1.18.0 ""; pre; check "preinstall: 1.18, status unreadable: passes" test $RC = 0
car o NATIVE; rmdir "$T/data/nemesis/apps/jmk-autoplay"; pre; check "preinstall: no AutoPlay refused" test $RC = 1
car p NATIVE; mkdir "$T/data/nemesis/apps/danpung"; pre; check "preinstall: danpung refused" test $RC = 1
car q NATIVE; mkdir "$T/data/nemesis/apps/jmk-wifi"; pre; check "preinstall: our own packages are not 'other projection'" test $RC = 0
# the last check: a HUD odex with a code no profile knows (tools/hud-step unknown exits 11 and prints app=<name> code=<8 hex>)
cp "$PK/tools/hud-step" "$WORK/hud-step.real"
stub() { printf '#!/bin/sh\n[ "$1" = unknown ] || exit 1\necho "unknown-code check noise"\n%s\nexit %s\n' "$1" "$2" > "$PK/tools/hud-step"; }
car r NATIVE; stub 'echo "app=HKMC_GPM code=97012354"' 11; pre
check "preinstall: an unknown HUD code refused (1)" test $RC = 1
check "  the popup sentence, no claim which port it is" has "확인되지 않은 시스템 파일이 있어 설치하지 않았습니다"
check "  the app and the 8 hex digits are logged" has "app=HKMC_GPM code=97012354"
check "  report install: hud-unknown-code with the detail" grep -q '"msg":"install: hud-unknown-code","detail":"app=HKMC_GPM code=97012354"' "$T/data/local/tmp/jmk-map-menu/outbox/jmk-autoplay-hud-install-hud-unknown-code.json"
car s NATIVE; stub 'echo "unknown=none"' 0; pre; check "preinstall: no unknown code passes" test $RC = 0
car t NATIVE; stub 'echo "could not read"' 1; pre; check "preinstall: a code that cannot be read is not judged (passes)" test $RC = 0
car u NATIVE; rm "$PK/tools/hud-step"; pre; check "preinstall: no hud-step in the package is not judged (passes)" test $RC = 0
car v NATIVE; stub 'echo "app=HKMC_GPM code=97012354"' 11; mkdir "$T/data/nemesis/apps/danpung"; pre; check "preinstall: another port's package is still refused first (other projection text)" has "another phone-projection package"
cp "$WORK/hud-step.real" "$PK/tools/hud-step"
# the head unit's tool shell has no printf, sed, awk, head, tail, cut, tr, find, basename, busybox: none in the LP scripts and the tool
bad=$(for f in "$here/../package/tools/hud-step" "$here/../package/scripts/"*.sh "$here/../package/svc/"*.sh "$here/../package/bin/"*.sh; do
    awk '{ sub(/#.*$/, ""); if ($0 ~ /(^|[ |;(`$])(printf|sed|awk|head|tail|cut|tr|find|basename|busybox)( |$)/) print FILENAME ":" NR ":" $0 }' "$f"
done | grep -v 'no printf')
check "no command the head unit's tool shell lacks" test -z "$bad"; [ -z "$bad" ] || echo "$bad"
# the ARM lpatch the car runs: its own usage text (strings of the shipped binary) lists its commands; the scripts may call only those (the Mac host build also has odexdex,
# which the first LivePatch HUD used and the car could not run: CARCODE1 2026-11-28)
allowed=$(strings -a "$here/../package/tools/lpatch" | python3 -c "
import re,sys
w=set()
for l in sys.stdin:
    if l.lstrip().startswith('usage: lpatch') or l.startswith('       lpatch '):
        w.update(re.findall(r'(?:lpatch|\|) ([a-z0-9]+) <', l))
print(' '.join(sorted(w)))")
check "the shipped lpatch's usage lists its commands (check apply md5 delta zipadd)" test "$allowed" = "apply check delta md5 zipadd"
used=$(grep -hoE '"\$(LPATCH|REAL_LPATCH)" [a-z]+' "$here/../package/tools/hud-step" "$here/../package/scripts/"*.sh | sed 's/.* //' | sort -u)
bad=; for w in $used; do case " $allowed " in *" $w "*) ;; *) bad="$bad $w" ;; esac; done
check "every lpatch command the scripts call is one the shipped ARM build has" test -z "$bad"; [ -z "$bad" ] || echo "      not in the shipped usage:$bad"
# the migration's preflight: AutoPlay present and >= 1.4.2 (0.8.2's pair: h51 with j45), decided before any restore or uninstall; writes nothing
pf() {   # pf <pkg-list text> [installed NEMESIS.data version]: OUT, RC
    car pf A 1.17.1; rm -rf "$T/data/nemesis/apps/jmk-autoplay"
    export PL=$1
    cat > "$T/system/xbin/nemesis" <<'N'
#!/bin/sh
case "$1" in pkg-list) [ -z "$PL" ] || echo "$PL" ;; esac
N
    chmod +x "$T/system/xbin/nemesis"
    if [ -n "$2" ]; then mkdir -p "$T/data/nemesis/apps/jmk-autoplay"; echo "package-version=$2" > "$T/data/nemesis/apps/jmk-autoplay/NEMESIS.data"; fi
    stub "echo \"${HS_ANSWER:-unknown=none}\"" "${HS_RC:-0}"
    before=$(find "$T" -type f | sort | xargs md5 -r 2>/dev/null | md5 -q 2>/dev/null)
    OUT=$(cd "$PK" && JMK_LEGACY_VER=$LEGACY_VER JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims ${PF_SH:-sh} ./scripts/preflight.sh 2>&1); RC=$?
    after=$(find "$T" -type f | sort | xargs md5 -r 2>/dev/null | md5 -q 2>/dev/null)
    WROTE=0; [ "$before" = "$after" ] || WROTE=1
}
for PF_SH in sh $(command -v mksh); do
    s=${PF_SH##*/}
    pf "usb-handler|USB|1|service|1.17.1|x"; check "preflight($s): AutoPlay absent -> refused, one line" test "$RC" = 1 -a "$OUT" != "${OUT#Wireless AutoPlay 2.0.4 이상이 먼저 필요합니다}"
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.5.9|x"; check "preflight($s): 0.5.9 -> refused" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.6.11|x"; check "preflight($s): 0.6.11 -> refused" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.6.12|x"; check "preflight($s): 0.6.12 -> refused (no h19 set)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.6.14|x"; check "preflight($s): 0.6.14 -> refused (no h19 set)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.6.15|x"; check "preflight($s): 0.6.15 -> refused (it carries the h19 set only)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.6.17|x"; check "preflight($s): 0.6.17 -> refused" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.6.17|x"; check "preflight($s): the LAST line of a refusal is the sentence (MAP shows it)" test "${OUT##*
}" = "Wireless AutoPlay 2.0.4 이상이 먼저 필요합니다 (jmk-autoplay 0.6.17 is older than 2.0.4)"
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.6.18|x"; check "preflight($s): 0.6.18 -> refused (it carries the sets up to h24, not this package's h26)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.6.19|x"; check "preflight($s): 0.6.19 -> refused (below 1.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.99.9|x"; check "preflight($s): 0.99.9 -> refused" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.10.0|x"; check "preflight($s): 0.10.0 -> refused (numeric compare, not text)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.0.0|x"; check "preflight($s): 1.0.0 -> refused (0.6.0: no h27 set)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.0.1|x"; check "preflight($s): 1.0.1 -> refused" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.3.6|x"; check "preflight($s): 1.3.6 -> refused (0.8.0: it carries h44 / j44, not h46)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.0|x"; check "preflight($s): 1.4.0 -> refused (0.8.1: it carries h46 .. h49, not h50)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.1|x"; check "preflight($s): 1.4.1 -> refused (0.8.2: it carries h50, not h52)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.2|x"; check "preflight($s): 1.4.2 -> refused (0.8.4: it carries h51, not h53)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.3|x"; check "preflight($s): 1.4.3 -> refused (0.8.4: it carries h52 / j45, not h53 / j46)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.4|x"; check "preflight($s): 1.4.4 -> refused (0.8.4's pair)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|2.0.3|x"; check "preflight($s): 2.0.3 -> refused, the last line is the sentence, nothing written" test "$RC$WROTE${OUT##*
}" = "10Wireless AutoPlay 2.0.4 이상이 먼저 필요합니다 (jmk-autoplay 2.0.3 is older than 2.0.4)"
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|2.0.0|x"; check "preflight($s): 2.0.0 -> refused (no h57 set)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|2.0.4|x"; check "preflight($s): 2.0.4 -> go on" test "$RC" = 0
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.3.5|x"; check "preflight($s): 1.3.5 -> refused (= 1.3.5.0: it carries up to h43)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.3.5.9|x"; check "preflight($s): 1.3.5.9 -> refused (four parts, under 2.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.3.9.9|x"; check "preflight($s): 1.3.9.9 -> refused (four parts, under 2.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4|x"; check "preflight($s): 1.4 -> refused (= 1.4.0: a missing part is 0, under 2.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.0.10|x"; check "preflight($s): 1.4.0.10 -> refused (four parts, under 2.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.1.10|x"; check "preflight($s): 1.4.1.10 -> refused (four parts, under 2.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.2.10|x"; check "preflight($s): 1.4.2.10 -> refused (four parts, under 2.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.3.10|x"; check "preflight($s): 1.4.3.10 -> refused (four parts, under 2.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.4.5.10|x"; check "preflight($s): 1.4.5.10 -> refused (four parts, under 2.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|2.0.4.10|x"; check "preflight($s): 2.0.4.10 -> go on (numeric fourth part)" test "$RC" = 0
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.3.0|x"; check "preflight($s): 1.3.0 -> refused (it carries h35, not this package's h36)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.2.9|x"; check "preflight($s): 1.2.9 -> refused (it carries h34, not this package's h35)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.2.5|x"; check "preflight($s): 1.2.5 -> refused (void, never published; no job.lock check in its repair guard)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.2.4|x"; check "preflight($s): 1.2.4 -> refused (void, never published; its canary repair has no repair guard)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.2.3|x"; check "preflight($s): 1.2.3 -> refused (no --result: its boot check cannot read our port records)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|2.10.0|x"; check "preflight($s): 2.10.0 -> go on (numeric compare)" test "$RC" = 0
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.0|x"; check "preflight($s): 1.0 -> refused (= 1.0.0)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.2|x"; check "preflight($s): 1.2 -> refused (= 1.2.0, under 1.2.1)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.2.0|x"; check "preflight($s): 1.2.0 -> refused (0.6.4 needs set h32)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.2.1|x"; check "preflight($s): 1.2.1 -> refused (it carries h31, not h32)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.2.2|x"; check "preflight($s): 1.2.2 -> refused (void, never published; the set gate pairs 1.2.3)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|1.3|x"; check "preflight($s): 1.3 -> refused (= 1.3.0, under 1.3.1)" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application||x"; check "preflight($s): no version in the list -> refused" test "$RC" = 1
    pf "" 0.6.11; check "preflight($s): no list, installed NEMESIS.data 0.6.11 -> refused" test "$RC" = 1
    pf "" 2.0.4; check "preflight($s): no list, installed NEMESIS.data 2.0.4 -> go on" test "$RC" = 0
    pf "" 2.0.3; check "preflight($s): no list, installed NEMESIS.data 2.0.3 -> refused" test "$RC" = 1
    pf "" 2.0.2; check "preflight($s): no list, installed NEMESIS.data 2.0.2 -> refused" test "$RC" = 1
    pf "" 1.4.5; check "preflight($s): no list, installed NEMESIS.data 1.4.5 -> refused" test "$RC" = 1
    pf "" 1.4.3; check "preflight($s): no list, installed NEMESIS.data 1.4.3 -> refused" test "$RC" = 1
    pf "" 1.4.2; check "preflight($s): no list, installed NEMESIS.data 1.4.2 -> refused" test "$RC" = 1
    pf "" 1.4.1; check "preflight($s): no list, installed NEMESIS.data 1.4.1 -> refused" test "$RC" = 1
    pf "" 1.4.0; check "preflight($s): no list, installed NEMESIS.data 1.4.0 -> refused" test "$RC" = 1
    pf "" 1.3.5; check "preflight($s): no list, installed NEMESIS.data 1.3.5 -> refused" test "$RC" = 1
    pf "" ; check "preflight($s): no list and no package -> refused" test "$RC" = 1
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|0.5.0|x"; check "preflight($s): touches nothing" test "$WROTE" = 0
done
# 0.3.20 (install paths): the preinstall's refusals are asked in the preflight too, before anything is removed; hud-ask must answer
PF_SH=sh; s=sh
nem() {   # nem <version> <livepatch status>: the nemesis stub of pf() with a version and a status
    cat > "$T/system/xbin/nemesis" <<N
#!/bin/sh
case "\$1" in pkg-list) echo "jmk-autoplay|JMK Wireless AutoPlay|0|application|2.0.4|x" ;; version) echo "NEMESIS $1" ;; livepatch) echo "$2" ;; esac
N
    chmod +x "$T/system/xbin/nemesis"
}
pfx() {   # pfx <nemesis version> <livepatch status> [extra package dirs...]: pf() with AutoPlay 2.0.4 and the stub above, the extra dirs under apps/
    local nv=$1 ls=$2; shift 2
    pf "jmk-autoplay|JMK Wireless AutoPlay|0|application|2.0.4|x"
    mkdir -p "$T/data/nemesis/apps/jmk-autoplay"; for d in "$@"; do mkdir -p "$T/data/nemesis/apps/$d"; done
    nem "$nv" "$ls"
    OUT=$(cd "$PK" && JMK_LEGACY_VER=$LEGACY_VER JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims sh ./scripts/preflight.sh 2>&1); RC=$?
}
LEGACY_VER=
pfx 1.17.1 "wrapper=1 safe=0"; check "preflight gates: all fine -> go on" test "$RC" = 0
pfx 1.17.0 "wrapper=1 safe=0"; check "preflight gates: NEMESIS 1.17.0 refused" test "$RC" = 1
pfx 1.17.3 "wrapper=1 safe=0"; check "preflight gates: NEMESIS 1.17.3 passes" test "$RC" = 0
pfx 1.17.1 "wrapper=1 safe=1"; check "preflight gates: safe mode refused" test "$RC" = 1 -a "$OUT" != "${OUT#*lp-safe-on}"
pfx 1.17.1 "wrapper=0 safe=0"; check "preflight gates: wrapper off refused" test "$RC" = 1
pfx 1.17.1 "wrapper=1 safe=0" danpung; check "preflight gates: danpung refused" test "$RC" = 1
pfx 1.17.1 "wrapper=1 safe=0" projection.carplay-aa; check "preflight gates: official projection.carplay-aa refused (owner 2026-12-28)" test "$RC" = 1
pfx 1.17.1 "wrapper=1 safe=0" projection.turn-by-turn; check "preflight gates: official projection.turn-by-turn refused (owner 2026-12-28)" test "$RC" = 1
pfx 1.17.1 "wrapper=1 safe=0" projection.wifi-recovery; check "preflight gates: projection.wifi-recovery is not a projection conflict" test "$RC" = 0
pfx 1.17.1 "wrapper=1 safe=0" some.carplay.tool wireless.future; check "preflight gates: a name that only looks like a projection package is not refused (exact ids, owner's no-guessing rule)" test "$RC" = 0
HS_ANSWER="app=HKMC_GPM code=97012354" HS_RC=11 pfx 1.17.1 "wrapper=1 safe=0"; check "preflight gates: unknown HUD code refused" test "$RC" = 1 -a "$OUT" != "${OUT#*app=HKMC_GPM code=97012354}"
HS_ANSWER="no answer from hud-ask" HS_RC=1 pfx 1.17.1 "wrapper=1 safe=0"; check "preflight gates: hud-ask gives no answer (hud-step exit 1) -> refused before anything is removed" test "$RC" = 1 -a "$OUT" != "${OUT#*hud-ask-failed}"
cp "$PK/migrate.meta.in" "$PK/migrate.meta"; sed -i.bak 's/@LEGACY_BELOW@/0.3.1/' "$PK/migrate.meta" 2>/dev/null; rm -f "$PK/migrate.meta.bak"
LEGACY_VER=0.2.6; HS_ANSWER="no answer from hud-ask" HS_RC=1 pfx 1.17.1 "wrapper=1 safe=0"; check "preflight gates: legacy 0.2.6 < legacy_below 0.3.1: not asked" test "$RC" = 0
LEGACY_VER=0.3.19; HS_ANSWER="no answer from hud-ask" HS_RC=1 pfx 1.17.1 "wrapper=1 safe=0"; check "preflight gates: an installed LivePatch 0.3.19 (an update) is asked, no answer -> refused" test "$RC" = 1
LEGACY_VER=0.3.19; HS_ANSWER="app=HKMC_GPM code=97012354" HS_RC=11 pfx 1.17.1 "wrapper=1 safe=0"; check "preflight gates: an update on an unknown code refused" test "$RC" = 1
rm -f "$PK/migrate.meta"; LEGACY_VER=
# the preinstall in an UPDATE (the old version's preuninstall left the mark): only the converter refuses; the rest is logged
upd() { mkdir -p "$T/data/nemesis"; echo "0.3.19 $(date +%s)" > "$T/data/nemesis/jmk-autoplay-hud.update"; }
car w NATIVE 1.17.1 "wrapper=1 safe=1"; upd; pre; check "preinstall update: safe mode is not refused (the add-on would be lost)" test $RC = 0; check "  logged as would refuse" has "update: would refuse (lp-safe-on"
check "  no install report for it" bash -c "! ls '$T'/data/local/tmp/jmk-map-menu/outbox/ | grep -q lp-safe-on"
car w2 NATIVE 1.17.1 "wrapper=0 safe=0"; upd; pre; check "preinstall update: wrapper off is not refused" test $RC = 0
car w3 NATIVE; rmdir "$T/data/nemesis/apps/jmk-autoplay"; upd; pre; check "preinstall update: no AutoPlay folder is not refused" test $RC = 0
car w4 NATIVE; mkdir "$T/data/nemesis/apps/danpung"; upd; pre; check "preinstall update: another projection package is not refused" test $RC = 0
car w5 NATIVE; stub 'echo "app=HKMC_GPM code=97012354"' 11; upd; pre; check "preinstall update: unknown code 11 is not refused" test $RC = 0; check "  logged with the code" has "app=HKMC_GPM code=97012354"
car w6 NATIVE 1.16.2; upd; pre; check "preinstall update: old NEMESIS is not refused here" test $RC = 0
car w7 PATCHABLE; upd; pre; check "preinstall update: the converter still refuses (a hardware fact, not a state)" test $RC = 1
car w8 NATIVE 1.17.1 "wrapper=1 safe=1"; pre; check "preinstall first install (no mark): safe mode still refused" test $RC = 1
car w9 NATIVE; stub 'echo "unknown=none"' 0; mkdir "$T/data/nemesis/apps/projection.carplay-aa"; pre; check "preinstall first install: official projection.carplay-aa refused (owner 2026-12-28)" test $RC = 1
car w9b NATIVE; stub 'echo "unknown=none"' 0; mkdir "$T/data/nemesis/apps/projection.turn-by-turn"; pre; check "preinstall first install: official projection.turn-by-turn refused (owner 2026-12-28)" test $RC = 1
car w9c NATIVE; stub 'echo "unknown=none"' 0; mkdir "$T/data/nemesis/apps/projection.wifi-recovery"; pre; check "preinstall first install: projection.wifi-recovery not refused" test $RC = 0
# 0.3.20 round: the update is known by the COMMAND (--update in the parent's command line: a direct update from any older version, which left no mark), the mark is read once and only when fresh,
# and the sentence is the LAST line of every refusal
car x1 NATIVE 1.17.1 "wrapper=1 safe=1"; printf 'nemesis\0install\0--update\0x.zip\0' > "$T/parent.cmdline"; pre; check "preinstall update by the command (no mark at all): safe mode is not refused" test $RC = 0
# the real /proc/<pid>/cmdline shape: words separated by NUL (printf '\0'), no newline; the preinstall runs under sh and under mksh (the car's shell)
for PRE_SH in sh $(command -v mksh); do
    car xn NATIVE 1.17.1 "wrapper=1 safe=1"; printf 'nemesis\0install\0--update\0/data/local/tmp/x.zip\0' > "$T/parent.cmdline"
    OUT=$(cd "$PK" && PKG="$PK" JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims $PRE_SH ./scripts/preinstall.sh 2>&1); RC=$?
    check "preinstall ($PRE_SH): a NUL-separated cmdline with --update is an update (safe mode not refused)" test $RC = 0
    car xm NATIVE 1.17.1 "wrapper=1 safe=1"; printf 'nemesis\0install\0/data/local/tmp/x.zip\0' > "$T/parent.cmdline"
    OUT=$(cd "$PK" && PKG="$PK" JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims $PRE_SH ./scripts/preinstall.sh 2>&1); RC=$?
    check "preinstall ($PRE_SH): a NUL-separated cmdline without --update is a first install (refused)" test $RC = 1
done
car xo NATIVE 1.17.1 "wrapper=1 safe=1"; printf 'nemesis\0install\0/data/local/tmp/hud--update.zip\0' > "$T/parent.cmdline"; pre; check "preinstall: --update only in the name of the zip is a first install: refused (batch audit 12-24 #2)" test $RC = 1
# batch audit 12-24 C2: NEMESIS's cache would give a removed and re-installed version its outputs without a step, and so without a record: our stock files' outputs go before NEMESIS looks (the preinstall)
cch() {   # cch <name>: a car with a cache; the fake nemesis hands out the stock file as `livepatch stock` does
    car "$1" NATIVE; mkdir -p "$T/data/nemesis/livepatch/cache/out" "$T/system/app" "$T/data/nemesis/jmk-autoplay-hud"; echo "stock gpm" > "$T/system/app/HKMC_GPM.odex"; echo "stock lib" > "$T/system/lib/libautoreceiver_infobank.so"
    printf '#!/bin/sh\ncase "$1 $2" in version*) echo "NEMESIS $NV" ;; "livepatch stock") [ -f "%s$3" ] || exit 2; cat "%s$3" > "$4" ;; livepatch*) echo "$LPS" ;; esac\n' "$T" "$T" > "$T/system/xbin/nemesis"; chmod +x "$T/system/xbin/nemesis"
    CO=$T/data/nemesis/livepatch/cache/out; MG=$(command md5 -q "$T/system/app/HKMC_GPM.odex" 2>/dev/null || md5sum "$T/system/app/HKMC_GPM.odex" | cut -d' ' -f1); ML=$(command md5 -q "$T/system/lib/libautoreceiver_infobank.so" 2>/dev/null || md5sum "$T/system/lib/libautoreceiver_infobank.so" | cut -d' ' -f1)
    echo a > "$CO/$MG.k1"; echo b > "$CO/$MG.k2"; echo c > "$CO/$ML.k1"; echo d > "$CO/0123456789abcdef0123456789abcdef.k9"
}
cch c2a; pre; check "C2: an install that finds no record of ours: the kept outputs of our stock files go, another file's stays" test "$RC $(ls "$CO" | tr '\n' ' ')" = "0 0123456789abcdef0123456789abcdef.k9 "
check "  nothing of the look stays behind" bash -c "! ls '$T'/data/local/tmp/jmk-autoplay-hud.stock.* >/dev/null 2>&1"
cch c2b; echo "HKMC_GPM 0 x" > "$T/data/nemesis/jmk-autoplay-hud.ports"; pre; check "  our records are there (an update, a repeated install): the cache is left alone" test "$RC $(ls "$CO" | wc -l | tr -d ' ')" = "0 4"
mkdir -p "$T/data/nemesis/jmk-autoplay-hud/no-answer"; echo x > "$T/data/nemesis/jmk-autoplay-hud/no-answer/HKMC_GPM"; pre; check "  records, but an app was left undecided: every step runs again" test "$(ls "$CO" | wc -l | tr -d ' ')" = 1
cch c2c; rm "$T/system/app/HKMC_GPM.odex" "$T/system/lib/libautoreceiver_infobank.so"; pre; check "  the stock files cannot be read: nothing is taken out, the install goes on" test "$RC $(ls "$CO" | wc -l | tr -d ' ')" = "0 4"
car x2 NATIVE 1.17.1 "wrapper=1 safe=1"; printf 'nemesis\0install\0x.zip\0' > "$T/parent.cmdline"; pre; check "preinstall: a plain install command with no mark is a first install: refused" test $RC = 1
check "  the sentence is the last line" test "${OUT##*
}" != "${OUT##*
*detail:}" -a "$(echo "$OUT" | tail -1 | grep -c 'FAIL: ')" = 1 2>/dev/null
car x3 NATIVE 1.17.1 "wrapper=1 safe=1"; mkdir -p "$T/data/nemesis"; echo "0.3.19 1" > "$T/data/nemesis/jmk-autoplay-hud.update"; pre; check "preinstall: a STALE mark (a failed update long ago) is not an update: refused" test $RC = 1
check "  the stale mark is gone" test ! -e "$T/data/nemesis/jmk-autoplay-hud.update"
car x4 NATIVE 1.17.1 "wrapper=1 safe=1"; upd; pre; check "preinstall: a fresh mark is an update" test $RC = 0
check "  the mark is consumed (read once)" test ! -e "$T/data/nemesis/jmk-autoplay-hud.update"
pre; check "  a second install right after it is a first install: refused" test $RC = 1
# hud_ev (PROCESS-FLOWS 6z.6): the mark names its update: the NEMESIS process (pid and start) and the boot. The hooks run here as NEMESIS starts them: nemesis -> sh <hook>
cat > "$WORK/nem" <<'N'
#!/bin/sh
# nem <start> <hook>: this process is "nemesis" in the fake /proc, started at <start>; NEM_AS: under another pid's name
mkdir -p "$JMK_HUD_TEST_ROOT/proc/$$" "$JMK_HUD_TEST_ROOT/proc/${NEM_AS:-$$}"
echo "$$ (${NEM_COMM:-nemesis}) S ${NEM_AS:-1} 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 $1 0 0" > "$JMK_HUD_TEST_ROOT/proc/$$/stat"
[ -z "$NEM_AS" ] || echo "$NEM_AS (nemesis) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 $1 0 0" > "$JMK_HUD_TEST_ROOT/proc/$NEM_AS/stat"
sh "$2"; exit $?
N
chmod +x "$WORK/nem"
hk() { OUT=$(cd "$PK" && PKG="$PK" JMK_HUD_TEST_ROOT=$T JMK_LR_SHIMS=$WORK/shims NEM_COMM=sh NEM_AS=${3:-900} "$WORK/nem" "$1" "./scripts/$2" 2>&1); RC=$?; }   # hk <start of the install's nemesis> <hook> [its pid]
ucar() { car "$1" NATIVE 1.17.1 "wrapper=1 safe=1"; mkdir -p "$T/proc/sys/kernel/random" "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud" "$T/data/nemesis"; echo boot-1 > "$T/proc/sys/kernel/random/boot_id"; printf 'id=jmk-autoplay-hud\n' > "$T/data/local/tmp/nemesis/stage/jmk-autoplay-hud/NEMESIS.data"; }
UM() { echo "$T/data/nemesis/jmk-autoplay-hud.update"; }
ucar e1; hk 7700 preuninstall.sh; check "update mark: the first line as ever, the second names the job and the boot" bash -c "sed -n 1p '$(UM)' | grep -qE '^[^ ]+ [0-9]+\$' && [ \"\$(sed -n 2p '$(UM)')\" = 'job=900.7700 boot=boot-1' ]"
{ read -r a b; read -r c; } < "$(UM)"; echo "$a $((b - 7200))" > "$(UM)"; echo "$c" >> "$(UM)"; hk 7700 preinstall.sh; check "  an update that ports for two hours: the same job: an update (before: a first install after 15 minutes, refused, the add-on lost)" test $RC = 0
ucar e2; hk 7700 preuninstall.sh; hk 8800 preinstall.sh; check "  another install a moment later (another NEMESIS process, also with that pid again): a first install: refused" test $RC = 1
ucar e3; hk 7700 preuninstall.sh; echo boot-2 > "$T/proc/sys/kernel/random/boot_id"; hk 7700 preinstall.sh; check "  another boot: the same" test $RC = 1
ucar e4; echo "0.8.4 $(date +%s)" > "$(UM)"; hk 7700 preinstall.sh; check "  a mark of an older version (one line), fresh: an update, as before" test $RC = 0
ucar e5; echo "0.8.4 $(($(date +%s) - 1000))" > "$(UM)"; hk 7700 preinstall.sh; check "  one line, older than 15 minutes: none, as before" test $RC = 1
ucar e6; hk 7700 preuninstall.sh; pre; check "  our own NEMESIS process cannot be found: the 15 minutes decide, as before" test $RC = 0
ucar e7; mkdir -p "$T/data/nemesis/jmk-updates"; printf '# jmk flags seq=1\nhud_ev=0\n' > "$T/data/nemesis/jmk-updates/flags"; hk 7700 preuninstall.sh; hk 8800 preinstall.sh; check "  hud_ev=0: the 15 minutes decide, whatever the second line" test $RC = 0
ucar e8; hk 7700 preuninstall.sh; check "  the reader of an older version (read -r v t of the first line) takes the mark as its own" bash -c "read -r v t < '$(UM)'; case \"\$t\" in ''|*[!0-9]*) exit 1 ;; esac"
car x5 NATIVE; mkdir "$T/data/nemesis/apps/danpung"; pre; check "preinstall first install: another projection package refused, the sentence last" test $RC = 1 -a "$(echo "$OUT" | tail -1 | grep -c 'another phone-projection package')" = 1
car x6 NATIVE; stub 'echo "app=HKMC_GPM code=97012354"' 11; pre; check "preinstall first install: unknown code refused, the sentence last" test $RC = 1 -a "$(echo "$OUT" | tail -1 | grep -c '확인되지 않은')" = 1
car x7 NATIVE 1.17.1 "wrapper=1 safe=0"; stub 'echo "unknown=none"' 0; pre; check "preinstall: every passing gate says so in the log" bash -c "grep -c 'gate gate_.*: ok' '$T/data/nemesis/jmk-autoplay-hud.log' | grep -qx 5"
HS_ANSWER="no answer from hud-ask" HS_RC=1 pfx 1.17.1 "wrapper=1 safe=0"; check "preflight: hud-ask without an answer: the LAST line is the plain sentence (no English, no hud-ask output)" test "$(echo "$OUT" | tail -1)" = "Wireless AutoPlay가 응답하지 않아 설치를 멈췄습니다. 재부팅 뒤 다시 시도하고, 계속되면 설정 › 업데이트의 '기록 보내기'를 눌러 주세요."
check "  the line before it has the category and the hud-ask text" test "$(echo "$OUT" | tail -2 | head -1)" != "${OUT##*hud-ask-failed}" -a "$(echo "$OUT" | grep -c 'AutoPlay did not answer hud-ask: no answer from hud-ask (exit 1)')" = 1
pfx 1.17.1 "wrapper=1 safe=1
/system/app/HKMC_GPM.odex mounted"; check "preflight: safe mode: the last line is the sentence, the detail is one line" test "$(echo "$OUT" | tail -1 | grep -c 'safe mode is on')" = 1 -a "$(echo "$OUT" | grep -c 'HKMC_GPM')" = 0
cp "$WORK/hud-step.real" "$PK/tools/hud-step"
check "migrate.meta names the preflight; depends carries the same floor" bash -c "grep -q '^preflight=scripts/preflight.sh' '$here/../package/migrate.meta.in' && grep -q '^depends=\"jmk-autoplay@>=2.0.4,' '$here/../package/NEMESIS.data.in'"
# NEMESIS refuses the install when a depends item is missing, before any hook or LivePatch step: the order in NEMESIS's own install code (JMK_NEMESIS_SRC = its native/ dir)
dep=$(grep -E '^depends=' "$here/../package/NEMESIS.data.in")
check "depends names jmk-autoplay as a plain (needed) item, at 2.0.4 or newer" test -n "$(echo "$dep" | tr ',"' '\n\n' | grep -x 'jmk-autoplay@>=2.0.4')"
if [ -f "${JMK_NEMESIS_SRC:-/nonexistent}/pkg.c" ]; then
    order=$(python3 - "$JMK_NEMESIS_SRC/pkg.c" <<'PY'
import re, sys
L = open(sys.argv[1], encoding='utf-8', errors='replace').read().splitlines()
def first(pat, after=0):
    for i in range(after, len(L)):
        if re.search(pat, L[i]):
            return i
    return -1
d = first(r'meta_deps_unmet\(&meta')
r = first(r'return 22;', d) if d >= 0 else -1
marks = [r'pkg_compat\(&meta', r'lp_check\(&ini', r'zip_extract\(zip', r'lp_prepare\(id, &ini', r'do_fresh_install\(', r'run_named_hook\(&oldini']
pos = [first(m, d) for m in marks]
# a step that this NEMESIS version does not have under that call (1.17.2 and newer call lp_prepare inside do_fresh_install) is not judged; the ones that are there come after the refusal, and at least three are
ok = d >= 0 and 0 <= r - d <= 8 and all(x > r for x in pos if x >= 0) and sum(1 for x in pos if x >= 0) >= 3
print('ordered' if ok else 'wrong d=%d r=%d' % (d, r))
PY
)
    check "NEMESIS install: the depends check returns 22 before the compat, LivePatch, unzip steps and any hook" test "$order" = ordered
    [ "$order" = ordered ] || echo "      $order"
    # 0.8.4 (owner 12-22): a menu older than 3.9.3 refuses this HUD, in NEMESIS's own verdict (23, returned before the zip is extracted), and no menu stays allowed
    confl=$(python3 - "$JMK_NEMESIS_SRC/pkg.c" <<'PY'
import re, sys
L = open(sys.argv[1], encoding='utf-8', errors='replace').read().splitlines()
c = [i for i, l in enumerate(L) if re.search(r'return 23;', l)]
z = [i for i, l in enumerate(L) if re.search(r'zip_extract\(zip', l)]
print('ordered' if c and z and min(c) < min(z) else 'wrong %r %r' % (c, z))
PY
)
    check "NEMESIS install: a conflict returns 23 before the zip is extracted" test "$confl" = ordered
    sed 's/@VERSION@/0.8.4/' "$here/../package/NEMESIS.data.in" > "$T/floor.data"
    command cc -Wall -Wno-unused-function -I"$JMK_NEMESIS_SRC" -I"$here/../../../jmk-autoplay/test/nemesis-deps" -o "$T/floor" "$here/nemesis-deps/HudMenuFloor.c" "$JMK_NEMESIS_SRC/ini.c" "$JMK_NEMESIS_SRC/meta.c" 2>"$T/floor.cc"
    "$T/floor" "$T/floor.data" > "$T/floor.out" 2>&1; frc=$?
    check "the menu floor in NEMESIS's own verdict: 3.9.2 and older refused, 3.9.3 and newer and no menu go on ($(grep -c '^ok' "$T/floor.out") checks)" test $frc = 0
    [ $frc = 0 ] || cat "$T/floor.cc" "$T/floor.out"
else
    echo "skip  NEMESIS install-order check: JMK_NEMESIS_SRC (NEMESIS native/ dir) not set"
fi
echo "---- $PASS passed, $FAILN failed"; [ $FAILN -eq 0 ]
