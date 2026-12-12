#!/usr/bin/env python3
"""gen_legacy_codes.py [--check]: lp/package/tools/legacy-codes from lp-ci/accept.json: every odex code a legacy HUD version wrote ("legacy" of each odex-code target),
one "<App> <code>" line, sorted. legacy-restore.sh reads it to know an odex of ours by its code (a server stock copy is taken when the
live code is ours and the copy is this firmware's archive copy; no table pair needed). Codes only (md5 of our own results), no stock bytes. --check: exit 1 when the file differs."""
import json, sys
from pathlib import Path
HERE = Path(__file__).resolve().parent
ACC = HERE.parent / 'lp-ci' / 'accept.json'
OUT = HERE / 'package' / 'tools' / 'legacy-codes'
a = json.loads(ACC.read_text())
lines = sorted('%s %s' % (t['path'].rsplit('/', 1)[1][:-5], c) for t in a['targets'] if t.get('md5_kind') == 'odex-code' for c in t.get('legacy', {}))
text = '# the odex codes our legacy HUD versions wrote ("<App> <code>"), from lp-ci/accept.json by lp/gen_legacy_codes.py; legacy-restore.sh only; read-only data\n' + '\n'.join(lines) + '\n'
if '--check' in sys.argv[1:]:
    ok = OUT.exists() and OUT.read_text() == text
    print('legacy-codes: %s (%d codes)' % ('same as accept.json' if ok else 'DIFFERS from accept.json: run lp/gen_legacy_codes.py', len(lines)))
    sys.exit(0 if ok else 1)
OUT.write_text(text)
print('wrote', OUT, len(lines), 'codes')
