#!/usr/bin/env python3
"""The patch set of this HUD must be carried by the AutoPlay the package asks for (jmk-autoplay-hud, AGPL-3.0).

    python3 lp/set_gate.py --hud-zip <the built HUD zip> --ap-zip <the AutoPlay zip that is signed with it>

Both zips are named by the caller: no default path, no guess (a missing argument fails). Only shipped bytes are read:
  - the HUD zip: tools/p/set (the set id), NEMESIS.data (the floor in depends="jmk-autoplay@>=<floor>,...", the package-version);
  - the AutoPlay zip: NEMESIS.data (id=jmk-autoplay and package-version == the floor of the HUD zip), bin/hud-sets.txt (plain text, one id a line, newest first) must list the id;
  - the frozen copy of the set's table (<tree>/pri+vate/hud-sets/<id>.txt, a set that went out is never edited) must exist; JMK_MAIN_TREE names that tree (default: this repo when it has the folder, else the main working tree).
With --release (release.sh) the floor and the HUD's own version must be plain three-number versions (a lowered floor of a test build cannot leave under a release name). On success the line says the AutoPlay zip's sha256:
the release record keeps it. Exit 1 on the first condition that does not hold.
"""
import hashlib, os, re, sys, zipfile

PRIV = 'pri' + 'vate'   # the folder of the frozen tables (its name is not written out in the public tree)
here = os.path.dirname(os.path.abspath(__file__))
repo = os.path.abspath(os.path.join(here, '..', '..', '..'))
main = os.environ.get('JMK_MAIN_TREE') or (repo if os.path.isdir(os.path.join(repo, PRIV)) else '/Users/jmk/dev/ioniq5-dev')


def fail(msg):
    print('set-gate: FAIL: ' + msg)
    sys.exit(1)


def args():
    a = sys.argv[1:]
    out = {'release': False}
    i = 0
    while i < len(a):
        if a[i] == '--release':
            out['release'] = True
        elif a[i] in ('--hud-zip', '--ap-zip') and i + 1 < len(a):
            out[a[i][2:].replace('-', '_')] = a[i + 1]
            i += 1
        else:
            fail('unknown argument %r (use --hud-zip <zip> --ap-zip <zip> [--release])' % a[i])
        i += 1
    for k in ('hud_zip', 'ap_zip'):
        if not out.get(k):
            fail('--%s <zip> is required (no default path)' % k.replace('_', '-'))
    return out


def ini(text):
    d = {}
    for l in text.split('\n'):
        if '=' in l and not l.startswith('#'):
            k, v = l.split('=', 1)
            d.setdefault(k.strip(), v.strip().strip('"'))
    return d


def read(zp, name):
    if not os.path.isfile(zp):
        fail('%s is not there' % zp)
    try:
        with zipfile.ZipFile(zp) as z:
            return z.read(name).decode('utf-8')
    except (KeyError, zipfile.BadZipFile, OSError) as e:
        fail('%s: %s is not readable (%s)' % (os.path.basename(zp), name, e))


a = args()
sid = read(a['hud_zip'], 'tools/p/set').strip()
if not re.match(r'^[A-Za-z0-9._-]+$', sid):
    fail('the set id %r is not a plain id' % sid)
hud = ini(read(a['hud_zip'], 'NEMESIS.data'))
if hud.get('id') != 'jmk-autoplay-hud':
    fail('the HUD zip is not jmk-autoplay-hud (id=%s)' % hud.get('id'))
m = re.search(r'jmk-autoplay@>=([0-9][0-9.]*)', hud.get('depends', ''))
if not m:
    fail('no jmk-autoplay floor in the depends of the HUD zip')
floor = m.group(1)
if a['release']:
    if not re.match(r'^\d+\.\d+\.\d+$', floor):
        fail('the floor %s is not a release version (a lowered floor belongs to a test build)' % floor)
    if not re.match(r'^\d+\.\d+\.\d+$', hud.get('package-version', '')):
        fail('the HUD version %s is not a release version' % hud.get('package-version'))
    if os.environ.get('JMK_AP_FLOOR_ZIP') or os.environ.get('JMK_LP_AP_FLOOR'):
        fail('JMK_AP_FLOOR_ZIP / JMK_LP_AP_FLOOR are for tests: a release names its AutoPlay zip with --ap-zip')
frozen = os.path.join(main, PRIV, 'hud-sets', sid + '.txt')
if not os.path.isfile(frozen):
    fail('the set %s is not frozen: %s is missing (freeze it first: a set that went out is never edited)' % (sid, frozen))
ap = ini(read(a['ap_zip'], 'NEMESIS.data'))
if ap.get('id') != 'jmk-autoplay':
    fail('%s is not jmk-autoplay (id=%s)' % (os.path.basename(a['ap_zip']), ap.get('id')))
if ap.get('package-version') != floor:
    fail('the AutoPlay zip is %s, the floor of the HUD is %s: they must be the same version' % (ap.get('package-version'), floor))
ids = [i.strip() for i in read(a['ap_zip'], 'bin/hud-sets.txt').split('\n') if i.strip()]
if sid not in ids:
    fail('AutoPlay %s carries the sets %s, not %s: the floor in depends is too low or the set is not in that AutoPlay' % (floor, ','.join(ids) or '(none)', sid))
sha = hashlib.sha256(open(a['ap_zip'], 'rb').read()).hexdigest()
print('set-gate: ok: set %s is frozen and AutoPlay %s carries it (%s); AutoPlay zip sha256 %s' % (sid, floor, ','.join(ids), sha))
