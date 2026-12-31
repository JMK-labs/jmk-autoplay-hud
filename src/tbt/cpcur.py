#!/usr/bin/env python3
"""AGPL-3.0 (see LICENSE and NOTICE.md)."""
import os
import re
import sys


def die(msg):
    sys.exit('cpcur: ' + msg)


if len(sys.argv) != 2:
    die('usage: cpcur.py <smali tree>')
root = sys.argv[1]
U = os.path.join(root, 'com/daudio/app/dipo/e/u.smali')
if not os.path.isfile(U):
    die('com/daudio/app/dipo/e/u.smali is not in the tree: this step is for an HKMC_DiPO bridge build')
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/RawLanes.smali')):
    die('com/jmk/hud/RawLanes.smali is not in the tree')
s = open(U).read()
if 'Lcom/jmk/hud/RawLanes;->cur(' in s:
    die('already done')
for name, kind in (('c', 1), ('d', 2)):
    pat = re.compile(r'(^\.method public final %s\(Ljava/lang/Object;\)V\n    \.registers )(\d+)(\n)' % name, re.M)
    found = pat.findall(s)
    if len(found) != 1:
        die('u.%s(Object) found %d times (want 1)' % (name, len(found)))
    if int(found[0][1]) < 3:
        die('u.%s has no free local register' % name)
    call = '    const/4 v0, 0x%d\n\n    invoke-static {p1, v0}, Lcom/jmk/hud/RawLanes;->cur(Ljava/lang/Object;I)V\n\n' % kind
    s = pat.sub(lambda m: m.group(1) + m.group(2) + m.group(3) + call, s, count=1)
open(U, 'w').write(s)
print('cpcur: ok')
