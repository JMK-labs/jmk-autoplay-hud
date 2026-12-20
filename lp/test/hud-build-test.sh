#!/usr/bin/env bash
# lp/build_hud_build.py (the judge spec v3, AutoPlay and HUD; PROCESS-FLOWS 6x, owner 12-16 "3가"): tools/p/build = the build VALUES of a frozen set, no name in it. A model set here; every frozen set
# too when JMK_HUD_SETS names their folder (tools/jmk-autoplay-hud/hud-lp-tests.sh: the private one). The checks: the skeleton (AutoPlay's side) joined with the values (fill
# the dashes in order, the knob mask over the knobs line) gives the set back; the build is the three-line grammar and holds none of the set's names (profiles, apps, parts,
# pieces, knobs, recipes, libraries, packs); a set value that is not hex is refused. AutoPlay's own join and splitter are its (its hudjudge gate); this is the HUD half.
here="$(cd "$(dirname "$0")" && pwd)"
exec python3 -I - "$here/../build_hud_build.py" "${JMK_HUD_SETS:-}" <<'PY'
import sys, glob, os, importlib.util
spec = importlib.util.spec_from_file_location('bhb', sys.argv[1]); B = importlib.util.module_from_spec(spec); spec.loader.exec_module(B)
P = F = 0
def check(name, cond):
    global P, F
    print(('ok    ' if cond else 'FAIL  ') + name); P += cond; F += (not cond)
def join(skel, build):
    """AutoPlay's v3 join as the judge spec states it: the skeleton's dashes filled in order; kn from the mask over the knobs line"""
    bl = build.rstrip('\n').split('\n'); sid = bl[0].split(' ')[1]; vals = iter(l[2:] for l in bl[2:])
    knobs = skel[1].split(' ')[1:]; out = ['set ' + sid]
    for l in skel[2:]:
        w = l.split(' ')
        if w[0] == 'kn':
            m = int(next(vals), 16); out.append(' '.join(['kn'] + [k for i, k in enumerate(knobs) if m >> i & 1])); continue
        cols = B.SLOTS.get(w[0], ())
        out.append(' '.join(next(vals) if i in cols else x for i, x in enumerate(w)))   # by column, per kind: a "-" elsewhere (a p line's variant) is a real value
    assert next(vals, None) is None, 'values left over'
    return out
def norm(t):
    return [' '.join(w) for _, w in B._lines(t)]
def roundtrip(t, jid='j9', h='abcdef012345'):
    b = B.build_text(t, jid, h); skel = B.split(t, jid)[2]
    return b, join(skel, b) == norm(t)
M = '''set h9
profile kx
kn log turn_word
l t1 app HKMC_GPM 11111111111111111111111111111111 aaaaaaaaaaaa+bbbbbbbbbbbb 22222222222222222222222222222222
l t1 file libx.so 33333333333333333333333333333333 cccccccccccc 44444444444444444444444444444444
profile ky
kn turn_word lane_dist
l b1 app HKMC_DiPO 55555555555555555555555555555555 dddddddddddd 66666666666666666666666666666666
bp CAR.KOR.0000.V039.001.260902
bf framework.odex=77777777777777777777777777777777
u PhoneProjection 88888888888888888888888888888888
k HKMC_GPM.dex 22222222222222222222222222222222
g rec-a 99999999999999999999999999999999 aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
r rec-a libx.so
p pk libx.so 0000000000000000000000000000000000000000000000000000000000000000 t1 -
d HKMC_GPM HKMC_GPM t1 eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee
'''
b, ok = roundtrip(M)
lines = b.rstrip('\n').split('\n')
check('model: head is "set h9" then "judge j9 <hash12>"', lines[:2] == ['set h9', 'judge j9 abcdef012345'])
check('model: every other line is "v <hex>" (12 slots: 2 kn, 3x2 l, k, g, p, d)', len(lines) == 14 and all(l.startswith('v ') for l in lines[2:]))
check('model: a patch of several pieces stays one value (hex+hex)', 'v aaaaaaaaaaaa+bbbbbbbbbbbb' in lines)
check('model: the knob masks over "knobs log turn_word lane_dist" (3, 6)', lines[2] == 'v 3' and lines[7] == 'v 6' and B.split(M, 'j9')[2][1] == 'knobs log turn_word lane_dist')
check('model: the skeleton joined with the build gives the set back', ok)
check('model: no name of the set in the build (profiles, apps, parts, pieces, knobs, recipes, libs, packs, variant)', not (set(b.split()) & B.names_of(M)))
check('model: no stock md5 / bp / bf / u / r in the build', not any(s in b for s in ('1111111111', '3333333333', '5555555555', '7777777777', '8888888888', '9999999999', 'CAR.KOR')))
sk = '\n'.join(B.split(M, 'j9')[2])
check('model: the skeleton (AutoPlay\'s) has every name and no build value', all(n in sk.split() for n in B.names_of(M)) and 'aaaaaaaaaaaa' not in sk and 'eeeeeeee' not in sk)
for bad, why in (('profile kx\n', 'no set line'), ('set h9\nl t1 app X a b c\n', 'l before a profile'), ('set h9\nprofile p\nzz 1\n', 'an unknown kind'),
                 ('set h9\nprofile p\nl t1 app X 1 2 3\nl t1 app X 1 2 3\n', 'a key twice'),
                 ('set h9\nprofile p\nl t1 app X 1 abc_name 3\n', 'a value that is not hex (it would carry a name)'),
                 ('set h9\nprofile p\nk X.apk not-an-md5\n', 'a k value that is not hex'),
                 ('set h9\nprofile p\nkn a b\nprofile q\nkn b a\n', 'a kn line out of the knobs order (the mask cannot carry it)'),
                 ('set h9\nprofile p\nkn\n', 'an empty kn line (mask 0)'),
                 ('set h9\nprofile p\nl t1 app X 11111111111111111111111111111111 aaaaaaaaaaaa 11111111111111111111111111111111\n', 'a result equal to a stock md5'),
                 ('set h9\nprofile p\nu Y 22222222222222222222222222222222\nk X.apk 22222222222222222222222222222222\n', 'a k value equal to an untouched app code'),
                 ('set h9\nprofile p\nl t1 app X 33333333333333333333333333333333 33333333333333333333333333333333+aaaaaaaaaaaa 44\n', 'a patch piece equal to a stock md5')):
    try: B.build_text(bad, 'j9', 'abcdef012345'); r = False
    except B.BuildError: r = True
    check('refused: ' + why, r)
for bad, why in (('set h9\njudge j9 abcdef012345\nl kx t1 app HKMC_GPM 1 2\n', 'a line that is not "v <hex>"'),
                 ('set h9\njudge j9 abcdef012345\nv kx\n', 'a v line that is not hex'),
                 ('set h9\nv 1\n', 'no judge line'), ('set kx\njudge j9 abcdef012345\n', 'a set id that is not h<n>'),
                 ('set h9\njudge j9 abcdef012345\nv 1\nkn kx log\n', 'a kn line with names')):
    try: B.check_opaque(bad, M); r = False
    except B.BuildError: r = True
    check('check_opaque refuses: ' + why, r)
try: B.build_text(M, 'h9', 'abcdef012345'); r = False
except B.BuildError: r = True
check('refused: a judge id that is not j<n>', r)
for h in ('', 'abc', 'ABCDEF012345', 'abcdef01234g'):
    try: B.build_text(M, 'j9', h); r = False
    except B.BuildError: r = True
    check('refused: a judge hash that is not 12 lower-case hex (%r)' % h, r)
import tempfile
with tempfile.TemporaryDirectory() as td:
    jf = os.path.join(td, 'judges.txt')
    open(jf, 'w').write('# pinned tables\nj8 111111111111\nj9 abcdef012345\n')
    check('judges.txt: the hash of the listed id is read', B.judge_hash_from('j9', jf) == 'abcdef012345')
    try: B.judge_hash_from('j7', jf); r = False
    except B.BuildError: r = True
    check('judges.txt: an id it does not list is refused (no build)', r)
    check('a hash given itself is used as is', B.judge_hash_from('j9', 'abcdef012345') == 'abcdef012345')
d = sys.argv[2]
if d:
    sets = sorted(glob.glob(os.path.join(d, 'h*.txt')))
    for f in sets:
        t = open(f, encoding='utf-8').read(); b, ok = roundtrip(t, 'j39', '0ef34cdf8c54')
        check('frozen %s: joins back, grammar only, none of its %d names, no stock md5 in the build' % (os.path.basename(f)[:-4], len(B.names_of(t))), ok and B.check_opaque(b, t) and not (set(x for v in b.split() for x in v.split('+')) & B.stock_md5s(t)))
    check('frozen sets found (%d)' % len(sets), len(sets) > 0)
else:
    print('skip  the frozen sets (JMK_HUD_SETS not set)')
print('---- %d passed, %d failed' % (P, F)); sys.exit(1 if F else 0)
PY
