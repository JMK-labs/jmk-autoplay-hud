#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.20 (AGPL-3.0, as this package): the one smali hook of the HUD list frame (CarPlay).

    src/tbt/hudlist.py <smali tree of an HKMC_DiPO build that already holds com/jmk/hud/HudList>

In com/daudio/app/dipo/e/u.smali, method sendHud(ILjava/lang/Integer;Lcom/daudio/app/dipo/e/c;)V: the stock code ends the method when the last frame it sent had the same maneuver type,
the same next picture and the same road name. A call is put in front of that comparison:
    HudList.force()Z      true once for each new distance of the route guidance update being handled (HudList: Near.cp tells it the distance)  ->  jump over the comparison to the code that builds the frame
The place is found exactly once and must not be edited yet; otherwise nothing is written and the exit status is 1. The call uses v4, which the stock code sets again right after it.
"""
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
