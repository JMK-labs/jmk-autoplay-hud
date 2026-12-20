#!/usr/bin/env bash
# PROCESS-FLOWS 6q (owner 12-16 "3가"): no profile name and no table in the public package. Every file under lp/package and every top-level file the zip
# carries (build_lp_package.TOP_FILES: LICENSE, NOTICE, the src/ files) through
# build_hud_build.profile_leaks: tools/p/build only "set / judge / v <hex>"; no profile name of 3+ letters as a word anywhere; no line with two profile names.
# The profile names are those of the frozen sets: JMK_HUD_SETS names their folder (hud-lp-tests.sh and the flow check set it); unset is a failure, never a pass. The zip itself: lp/test/no-stock-in-zip-test.sh runs the same check.
here="$(cd "$(dirname "$0")" && pwd)"
exec python3 -I - "$here/../build_hud_build.py" "$here/../package" "${JMK_HUD_SETS:?JMK_HUD_SETS names the frozen sets folder}" <<'PY'
import sys, os, importlib.util
spec = importlib.util.spec_from_file_location('bhb', sys.argv[1]); B = importlib.util.module_from_spec(spec); spec.loader.exec_module(B)
pkg, sets = sys.argv[2], sys.argv[3]
P = F = 0
def check(name, cond, why=''):
    global P, F
    cond = bool(cond); print(('ok    ' if cond else 'FAIL  ') + name + ('' if cond or not why else ': ' + why)); P += cond; F += (not cond)
prof = B.profiles_of(sets)
check('the frozen sets name the profiles (%d)' % len(prof), len(prof) >= 10)
# the rules on planted leaks
L = lambda n, t: B.profile_leaks(n, t.encode(), prof | {'kra', 'kr', 'us'})
check('caught: a 3+ letter profile name alone ("a kra output")', L('x.sh', '# a kra output on a car\n'))
check('caught: two short names on one line (a table: "kr us")', L('x.sh', 'profiles="kr us"\n'))
check('not a leak: Leafia\'s package com/leafia/kr and Lcom.leafia.kr', not L('x.smali', 'Lcom/leafia/kr/LeafiaTurn; com.leafia.kr.X\n'))
check('not a leak: the English "us" alone', not L('x.sh', '# as patched by us\n'))
check('caught: tools/p/build with a name', L('tools/p/build', 'set h9\njudge j9 abcdef012345\nl kr t1 app X 1 2\n'))
check('not a leak: tools/p/build in the grammar', not L('tools/p/build', 'set h9\njudge j9 abcdef012345\nv 1\nv ab+cd\n'))
app = os.path.dirname(os.path.dirname(os.path.realpath(pkg)))
spec = importlib.util.spec_from_file_location('blp', os.path.join(app, 'lp', 'build_lp_package.py')); BL = importlib.util.module_from_spec(spec); spec.loader.exec_module(BL)
# external audit 12-17: the 0.7.1 sources the packs are built from go in the zip (license: the source of what ships)
for t in ('src/tbt/bar/com/jmk/hud/NaviPri.java', 'src/tbt/bar/com/jmk/hud/NaviTbtTrace.java', 'src/tbt/turns/com/jmk/hud/CpFields.java', 'src/tbt/navi_wire.py'):
    check('the zip carries ' + t, t in BL.TOP_FILES and os.path.isfile(os.path.join(app, t)))
# audit 12-18 H3: every class navi_wire compiles into the Navi pack (NAVI_CLASSES) has its source in the zip
import ast
nw = open(os.path.join(app, 'src', 'tbt', 'navi_wire.py')).read()
nc = next(ast.literal_eval(x.value) for x in ast.parse(nw).body if isinstance(x, ast.Assign) and any(getattr(t, 'id', '') == 'NAVI_CLASSES' for t in x.targets))
miss = [c for c in nc if 'src/tbt/bar/com/jmk/hud/%s.java' % c not in BL.TOP_FILES or not os.path.isfile(os.path.join(app, 'src/tbt/bar/com/jmk/hud/%s.java' % c))]
check('H3: the zip carries the source of every NAVI_CLASSES class (%d)' % len(nc), len(nc) >= 6 and not miss, 'missing: ' + ', '.join(miss))
hits = []; n = 0
for t in BL.TOP_FILES:
    p = os.path.join(app, t)
    if os.path.isfile(p): n += 1; hits += B.profile_leaks(t, open(p, 'rb').read(), prof)
for d, _, fs in os.walk(pkg):
    for f in fs:
        p = os.path.join(d, f); rel = os.path.relpath(p, pkg); n += 1
        hits += B.profile_leaks(rel, open(p, 'rb').read(), prof)
check('the package and the top files (%d files): no profile name, no profile table, tools/p/build opaque' % n, not hits, '; '.join(hits[:6]))
print('---- %d passed, %d failed' % (P, F)); sys.exit(1 if F else 0)
PY
