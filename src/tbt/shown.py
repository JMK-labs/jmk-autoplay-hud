#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.22 (AGPL-3.0, as this package).

    src/tbt/shown.py <smali tree of a DiPO bridge result that holds com/jmk/hud/EndLog with clusterLeft>

HUD DiPO bridge, the end funnel (e/u.sendHudBlank): the stock-ns path and a changed route source name blank the HUD only and leave the cluster's picture on (EndLog.blank). The funnel
then used to set "our last cluster frame was a picture" (jmkShown) to false; it now takes the value from EndLog.clusterLeft(), so the end of the phone's guidance that follows still
clears the cluster. Exit status 1 when the site is not found exactly once.
"""
import os
import re
import sys


def die(msg):
    sys.exit('shown: ' + msg)


if len(sys.argv) != 2:
    die('usage: shown.py <smali tree>')
root = sys.argv[1]
F = os.path.join(root, 'com/daudio/app/dipo/e/u.smali')
E = os.path.join(root, 'com/jmk/hud/EndLog.smali')
if not os.path.isfile(F) or not os.path.isfile(E):
    die('com/daudio/app/dipo/e/u.smali or com/jmk/hud/EndLog.smali is not in the tree')
if '.method public static clusterLeft()Z' not in open(E).read():
    die('EndLog has no clusterLeft (the 0.3.22 class is not in the tree)')
src = open(F).read()
if 'EndLog;->clusterLeft' in src:
    die('already done')
a = src.find('.method private sendHudBlank()V')
if a < 0:
    die('no sendHudBlank')
b = src.find('.end method', a)
body = src[a:b]
SITE = re.compile(r'    const/4 (v\d+), 0x0\n(?:\n|    \.line \d+\n)*    iput-boolean \1, p0, Lcom/daudio/app/dipo/e/u;->jmkShown:Z\n')
found = list(SITE.finditer(body))
if len(found) != 1:
    die('the jmkShown reset found %d times in sendHudBlank (want 1)' % len(found))
m = found[0]
r = m.group(1)
new = ('    invoke-static {}, Lcom/jmk/hud/EndLog;->clusterLeft()Z\n\n    move-result %s\n\n    iput-boolean %s, p0, Lcom/daudio/app/dipo/e/u;->jmkShown:Z\n' % (r, r))
body = body[:m.start()] + new + body[m.end():]
open(F, 'w').write(src[:a] + body + src[b:])
print('shown: sendHudBlank takes jmkShown from EndLog.clusterLeft')
