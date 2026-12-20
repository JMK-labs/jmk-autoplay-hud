#!/usr/bin/env bash
# 0.6.4 set h33 (the V040 bridge table lines; a public package carries patch data only, no stock byte): the zip carries no stock file the Mac holds for V040 and no stock
# dex code, and every table piece (tools/p/<12 hex>, the set id file and the build table aside) is LPD1 patch data (a bsdiff of stock code -> our result, never a whole file).
# 0.7.1 (owner 12-16 "3가", PROCESS-FLOWS 6q): tools/p/build is only "set / judge / v <hex>", and no file of the zip names a profile or holds a profile table
# (build_hud_build.profile_leaks; the profile names are those of the frozen sets in $JMK_PRIV/hud-sets).
#   JMK_HUD_ZIP=<zip> bash lp/test/no-stock-in-zip-test.sh        (lp-ci suites give the zip; the stock files are the private V040 bundles stock-n / stock-e / stock-j)
here="$(cd "$(dirname "$0")" && pwd)"
Z=${JMK_HUD_ZIP:-$here/../../dist/release/jmk-autoplay-hud-0.6.4.zip}
PRIV=${JMK_PRIV:-/Users/jmk/dev/ioniq5-dev/private}
[ -f "$Z" ] || { echo "FAIL no zip ($Z)"; exit 1; }
/usr/bin/python3 -I - "$Z" "$PRIV/hud-port/v040-port" "$here/../build_hud_build.py" "$PRIV/hud-sets" <<'PY'
import hashlib, io, os, sys, zipfile, importlib.util
z, held = sys.argv[1], sys.argv[2]
spec = importlib.util.spec_from_file_location('bhb', sys.argv[3]); B = importlib.util.module_from_spec(spec); spec.loader.exec_module(B)
prof = B.profiles_of(sys.argv[4])
ok = bad = 0
def check(name, cond, why=''):
    global ok, bad
    if cond: ok += 1; print('ok    ' + name)
    else: bad += 1; print('FAIL  ' + name + (': ' + why if why else ''))
def odex_dex(b):
    if b[:4] != b'dey\n': return None
    import struct
    off, ln = struct.unpack('<II', b[8:16])
    return b[off:off + ln]
stock, codes = {}, {}
for s in ('stock-n', 'stock-e', 'stock-j'):
    d = os.path.join(held, s)
    for f in sorted(os.listdir(d)) if os.path.isdir(d) else []:
        b = open(os.path.join(d, f), 'rb').read()
        stock[hashlib.sha256(b).hexdigest()] = s + '/' + f
        c = odex_dex(b)
        if c: codes[hashlib.sha256(c).hexdigest()] = s + '/' + f + ' (its dex code)'
check('the Mac holds the V040 stock bundles to compare with (%d files, %d dex codes)' % (len(stock), len(codes)), len(stock) >= 10 and len(codes) >= 10)
def walk(zb, pre):
    with zipfile.ZipFile(io.BytesIO(zb)) as zf:
        for n in zf.namelist():
            if n.endswith('/'): continue
            b = zf.read(n)
            yield pre + n, b
            if n.endswith(('.zip', '.jar', '.apk')):
                try: yield from walk(b, pre + n + '!/')
                except zipfile.BadZipFile: pass
hits, pieces, notlpd, leaks = [], 0, [], []
for n, b in walk(open(z, 'rb').read(), ''):
    h = hashlib.sha256(b).hexdigest()
    if h in stock or h in codes: hits.append('%s = %s' % (n, stock.get(h) or codes.get(h)))
    parts = n.split('/')
    leaks += B.profile_leaks(n, b, prof)
    if len(parts) >= 3 and parts[-2] == 'p' and parts[-3] == 'tools' and parts[-1] not in ('set', 'build'):
        pieces += 1
        if b[:4] != b'LPD1': notlpd.append(n)
check('no file of the zip (nested archives included) is a held V040 stock file or its dex code', not hits, '; '.join(hits[:5]))
check('every table piece under tools/p is LPD1 patch data (%d pieces)' % pieces, pieces > 0 and not notlpd, ', '.join(notlpd[:5]))
check('the frozen sets name the profiles to look for (%d)' % len(prof), len(prof) >= 10)
check('no file of the zip names a profile or holds a profile table; tools/p/build is "set / judge / v <hex>" only', not leaks, '; '.join(leaks[:5]))
print('---- %d passed, %d failed' % (ok, bad))
sys.exit(1 if bad else 0)
PY
