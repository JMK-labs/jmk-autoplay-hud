#!/usr/bin/env python3
"""AGPL-3.0 (see LICENSE and NOTICE.md)."""
import os
import re
import sys


def die(msg):
    sys.exit('idxhook: ' + msg)


if len(sys.argv) != 2:
    die('usage: idxhook.py <smali tree>')
root = sys.argv[1]
U = os.path.join(root, 'com/daudio/app/dipo/e/u.smali')
if not os.path.isfile(U):
    die('com/daudio/app/dipo/e/u.smali is not in the tree: this step is for an HKMC_DiPO build')
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/Idx.smali')):
    die('com/jmk/hud/Idx.smali is not in the tree')
s = open(U).read()
if 'Lcom/jmk/hud/Idx;->skip(' in s:
    die('already done')
head = '.method public final c(Ljava/lang/Object;)V'
i = s.find('\n' + head + '\n')
if i < 0:
    die('c(Object) not found')
start = i + 1
end = s.index('\n.end method', start)
body = s[start:end]
pat = re.compile(r'(\.registers \d+\n\n)(    const/4 v0, 0x1\n\n    invoke-static \{p1, v0\}, Lcom/jmk/hud/RawLanes;->cur\(Ljava/lang/Object;I\)V\n)')
ms = pat.findall(body)
if len(ms) != 1:
    die('the RawLanes.cur call at the head of c(Object) found %d times (want 1)' % len(ms))
call = ('    # (jmk, HUD add-on 0.3.20) the maneuver index rule: an update with a lower index than the route has been at is ignored\n'
        '    invoke-static {p1}, Lcom/jmk/hud/Idx;->skip(Ljava/lang/Object;)Z\n\n'
        '    move-result v0\n\n'
        '    if-eqz v0, :jmk_idx_go\n\n'
        '    return-void\n\n'
        '    :jmk_idx_go\n')
body = pat.sub(lambda m: m.group(1) + call + m.group(2), body, count=1)
s = s[:start] + body + s[end:]
open(U, 'w').write(s)
print('idxhook: ok (c(Object))')
