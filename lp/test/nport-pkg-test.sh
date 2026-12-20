#!/usr/bin/env bash
# The nport files of the HUD package (PROCESS-FLOWS 6t "2c. nport"): src/nport is tools/nport's build files, TOP_FILES lists them, tools/nport/nport is the binary
# nport.sha256 pins (md5 too), rules/INDEX names exactly the rule files (lp/nport/sync-nport.py --check); and build_lp_package.py's nport_gate refuses a zip whose
# nport files disagree. JMK_NPORT_REPRO=1: also rebuild the ARM binary from src/nport in Docker and compare it with the pin (about a minute; needs docker).
here="$(cd "$(dirname "$0")" && pwd)"; LP=$here/..
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
out=$(python3 -B "$LP/nport/sync-nport.py" --check 2>&1); rc=$?
[ $rc = 0 ] && ok "sync-nport --check: src/nport = tools/nport, TOP_FILES block, pins, rules/INDEX ($(echo "$out" | tail -1))" || fail "sync-nport --check" "$out"
out=$(NT="$LP/package/tools/nport/nport.NOTICE.txt" python3 -B - "$LP" <<'P' 2>&1
import hashlib, os, sys
sys.path.insert(0, sys.argv[1]); sys.dont_write_bytecode = True
import build_lp_package as b
elf = b'\x7fELF\x01\x01\x01' + b'\0' * 9 + b'\x02\x00\x28\x00' + b'X' * 100
rule = b'JNP1rule'
def good():
    e = {'tools/nport/nport': elf, 'tools/nport/nport.sha256': (hashlib.sha256(elf).hexdigest() + '  nport\n').encode(),
         'tools/nport/nport.md5': (hashlib.md5(elf).hexdigest() + '\n').encode(), 'tools/nport/nport.NOTICE.txt': open(os.environ['NT'], 'rb').read(), 'src/nport/Cargo.toml': b'', 'src/nport/Cargo.lock': b'', 'src/nport/src/main.rs': b'',
         'tools/nport/rules/HKMC_GPM/a-0123456789ab.jnp': rule,
         'tools/nport/rules/INDEX': ('%s %d HKMC_GPM/a-0123456789ab.jnp\n' % (hashlib.sha256(rule).hexdigest(), len(rule))).encode()}
    return e
def refused(e):
    try:
        b.nport_gate(e); return False
    except SystemExit:
        return True
r = []
b.nport_gate(good()); r.append(('a consistent set passes', True))
b.nport_gate({'tools/hud-step': b''}); r.append(('no nport at all passes (porter.jar only)', True))
e = good(); e['tools/nport/nport'] = elf + b'Y'; r.append(('a binary that is not the sha256 / md5 pin is refused', refused(e)))
e = good(); e['tools/nport/nport.md5'] = b'0' * 32 + b'\n'; r.append(('a wrong nport.md5 is refused', refused(e)))
e = good(); e['tools/nport/nport'] = b'#!/bin/sh\n'; e['tools/nport/nport.sha256'] = (hashlib.sha256(b'#!/bin/sh\n').hexdigest() + '  nport\n').encode(); r.append(('a binary that is not ARM is refused', refused(e)))
e = good(); del e['src/nport/src/main.rs']; r.append(('a binary without its source is refused', refused(e)))
e = good(); e['tools/nport/rules/HKMC_GPM/b-0123456789ab.jnp'] = rule; r.append(('a rule file INDEX does not name is refused', refused(e)))
e = good(); e['tools/nport/rules/HKMC_GPM/a-0123456789ab.jnp'] = b'JNP1other'; r.append(('a rule file that is not its INDEX line is refused', refused(e)))
e = good(); del e['tools/nport/nport']; r.append(('nport files without the binary are refused', refused(e)))
e = good(); del e['tools/nport/nport.NOTICE.txt']; r.append(('the binary without nport.NOTICE.txt (musl and Rust std notices) is refused', refused(e)))
e = good(); e['tools/nport/nport.NOTICE.txt'] = b'nport (tools/nport/nport) is statically linked with musl libc\n'; r.append(('a notice without the musl and Apache texts is refused', refused(e)))
for n, v in r:
    print(('ok    ' if v else 'FAIL  ') + 'build_lp_package nport_gate: ' + n)
P
)
while IFS= read -r l; do case "$l" in "ok    "*) ok "${l#ok    }" ;; "FAIL  "*) fail "${l#FAIL  }" ;; "nport: "*) ;; *) [ -z "$l" ] || fail "nport_gate test" "$l" ;; esac; done <<< "$out"
# the shipped source is public text: release lp-ci's private-words check (tools/release/lp_ci.py private) on src/nport alone, so a word is found here and not first at lp-ci
LPCI=${JMK_MAIN_TREE:-/Users/jmk/dev/ioniq5-dev}/tools/release/lp_ci.py
if [ -f "$LPCI" ] && [ -d "$LP/../src/nport" ]; then
    out=$(python3 -B "$LPCI" private "$LP/../src/nport" 2>&1) && ok "src/nport has no private words (lp_ci.py private)" || fail "src/nport private words" "$(echo "$out" | grep FAIL | head -3)"
fi
if [ "${JMK_NPORT_REPRO:-0}" = 1 ]; then
    pin=$(cut -c1-64 "$LP/package/tools/nport/nport.sha256")
    got=$(python3 -B -c 'import sys, importlib.util, hashlib
s = importlib.util.spec_from_file_location("s", sys.argv[1] + "/nport/sync-nport.py"); m = importlib.util.module_from_spec(s); s.loader.exec_module(m)
print(hashlib.sha256(m.repro(m.SRC)).hexdigest())' "$LP" 2>&1 | tail -1)
    [ "$got" = "$pin" ] && ok "reproducible: src/nport builds to the pinned binary ($pin)" || fail "reproducible build" "pin $pin, built $got"
fi
echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
