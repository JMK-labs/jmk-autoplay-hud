#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.4 (AGPL-3.0, as this package). Counting lines for the ends of an Android Auto guidance in an HKMC_GPM result (no behaviour changes).

    src/tbt/aaend.py <smali tree of an HKMC_GPM result that already holds com/jmk/hud/AaEnd and EvtLine>

com/google/android/projection/sink/navigation/GpmNaviTBTManager: at the entry of onStatus(I) (AaEnd.status(this, status)), of releaseGuidance() (AaEnd.release(this))
and of stop() (AaEnd.stop(this)). Each place is found exactly once; otherwise nothing is written and the exit status is 1.
"""
import os
import sys


def die(msg):
    sys.exit('aaend: ' + msg)


if len(sys.argv) != 2:
    die('usage: aaend.py <smali tree>')
root = sys.argv[1]
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/AaEnd.smali')):
    die('com/jmk/hud/AaEnd.smali is not in the tree (aaend.sh adds it first)')
F = os.path.join(root, 'com/google/android/projection/sink/navigation/GpmNaviTBTManager.smali')
if not os.path.isfile(F):
    die('GpmNaviTBTManager.smali is not in the tree: this step is for an HKMC_GPM build')
s = open(F).read()
if 'Lcom/jmk/hud/AaEnd;' in s:
    die('already done')
for head, call in (
        ('.method public onStatus(I)V', '    invoke-static {p0, p1}, Lcom/jmk/hud/AaEnd;->status(Ljava/lang/Object;I)V\n\n'),
        ('.method private releaseGuidance()V', '    invoke-static {p0}, Lcom/jmk/hud/AaEnd;->release(Ljava/lang/Object;)V\n\n'),
        ('.method public stop()V', '    invoke-static {p0}, Lcom/jmk/hud/AaEnd;->stop(Ljava/lang/Object;)V\n\n')):
    pat = '\n' + head + '\n'
    if s.count(pat) != 1:
        die('%s was found %d times (want 1)' % (head, s.count(pat)))
    i = s.index(pat) + len(pat)
    j = s.index('\n', i)            # the .registers line
    if not s[i:j].strip().startswith('.registers'):
        die('%s has no .registers line first' % head)
    s = s[:j + 1] + '\n' + call + s[j + 1:]
open(F, 'w').write(s)
print('aaend: the three end places are counted')
