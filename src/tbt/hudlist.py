#!/usr/bin/env python3
"""AGPL-3.0 (see LICENSE and NOTICE.md)."""
import os
import re
import sys


def die(msg):
    sys.exit('hudlist: ' + msg)


if len(sys.argv) != 2:
    die('usage: hudlist.py <smali tree>')
root = sys.argv[1]
U = os.path.join(root, 'com/daudio/app/dipo/e/u.smali')
if not os.path.isfile(U):
    die('com/daudio/app/dipo/e/u.smali is not in the tree: this step is for an HKMC_DiPO build')
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/HudList.smali')):
    die('com/jmk/hud/HudList.smali is not in the tree')
s = open(U).read()
if 'Lcom/jmk/hud/HudList;->force()Z' in s:
    die('already done')
head = '.method private sendHud(ILjava/lang/Integer;Lcom/daudio/app/dipo/e/c;)V'
i = s.find('\n' + head + '\n')
if i < 0:
    die('sendHud(I, Integer, c) not found')
start = i + 1
end = s.index('\n.end method', start)
body = s[start:end]
pat = re.compile(r'(\n    iget v4, p0, Lcom/daudio/app/dipo/e/u;->mHudType:I\n\n    if-ne v4, p1, (:\w+)\n)')
ms = pat.findall(body)
if len(ms) != 1:
    die('the mHudType comparison found %d times in sendHud (want 1)' % len(ms))
m = pat.search(body)
label = m.group(2)
if ('\n    ' + label + '\n') not in body:
    die('the label %s is not in sendHud' % label)
call = ('\n    # (jmk, HUD add-on 0.3.20) a new distance sends the frame again: the stock "same as the last frame" test is jumped over\n'
        '    invoke-static {}, Lcom/jmk/hud/HudList;->force()Z\n\n'
        '    move-result v4\n\n'
        '    if-nez v4, ' + label + '\n')
body = body[:m.start()] + call + body[m.start():]
s = s[:start] + body + s[end:]
open(U, 'w').write(s)
print('hudlist: ok (sendHud, jump to %s)' % label)
