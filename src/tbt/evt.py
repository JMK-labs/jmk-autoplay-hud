#!/usr/bin/env python3
"""AGPL-3.0 (see LICENSE and NOTICE.md)."""
import os
import re
import sys


def die(msg):
    sys.exit('evt: ' + msg)


if len(sys.argv) != 2:
    die('usage: evt.py <smali tree>')
root = sys.argv[1]
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/Evt.smali')):
    die('com/jmk/hud/Evt.smali is not in the tree (evt.sh adds it first)')
B = os.path.join(root, 'com/ev6/cpwl/Bridge.smali')
U = os.path.join(root, 'com/daudio/app/dipo/e/u.smali')
R = os.path.join(root, 'com/daudio/app/dipo/e/LeafiaRgRestart.smali')
for f in (B, U, R):
    if not os.path.isfile(f):
        die('%s is not in the tree: this step is for an HKMC_DiPO bridge build' % os.path.relpath(f, root))
bs, us, rs = open(B).read(), open(U).read(), open(R).read()
if 'Lcom/jmk/hud/Evt;' in bs or 'Lcom/jmk/hud/Evt;' in us or 'Lcom/jmk/hud/Evt;' in rs:
    die('already done')

for regs in (('p0', 'v0', 'v3'), ('v1', 'v0', 'p2'), ('v1', 'p1', 'p2')):
    line = '    invoke-interface {%s, %s, %s}, Lcom/tcc/iap2/IIap2Service;->Iap2SvcTransportReadDone([BI)Z\n' % regs
    if bs.count(line) != 1:
        die('the hand-over %s was found %d times (want 1)' % (regs, bs.count(line)))
    bs = bs.replace(line, '    invoke-static {%s, %s}, Lcom/jmk/hud/Evt;->iapIn([BI)V\n\n' % (regs[1], regs[2]) + line, 1)

SRC = '    iput-object v4, p0, Lcom/daudio/app/dipo/e/u;->leafiaSource:Ljava/lang/String;\n'
if us.count(SRC) != 1:
    die('the source name store was found %d times (want 1)' % us.count(SRC))
us = us.replace(SRC, SRC + '\n    invoke-static {v4}, Lcom/jmk/hud/Evt;->source(Ljava/lang/String;)V\n', 1)

RUN = '    invoke-virtual {v0}, Lcom/daudio/app/dipo/e/b;->leafiaRestartRouteGuidance()V\n'
if rs.count(RUN) != 1:
    die('the restart call was found %d times (want 1)' % rs.count(RUN))
rs = rs.replace(RUN, '    invoke-static {v0}, Lcom/jmk/hud/Evt;->restart(Ljava/lang/Object;)V\n', 1)

open(B, 'w').write(bs)
open(U, 'w').write(us)
open(R, 'w').write(rs)
print('evt: the lane count, the source name and the guarded restart are hooked')
