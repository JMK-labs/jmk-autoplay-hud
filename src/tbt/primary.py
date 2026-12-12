#!/usr/bin/env python3
"""primary.py <baksmali tree of an HKMC_GPM build>: jmk-autoplay-hud 0.6.5. AGPL-3.0.

This changes Leafia's own code (com.leafia.kr, HMG Leafia Plus and its Korean port, GPL-3.0; the change is listed in NOTICE.md):
  1. LeafiaNav$Snapshot.primaryIndex()I is renamed jmkPrimary0()I (its body byte for byte), and a new primaryIndex()I returns
     com.jmk.hud.Out.aaPrimary(this, jmkPrimary0()): every return of Leafia's own computation goes through Out, the one owner of "which step is primary".
  2. The stock GpmNaviTBTManager.onNextTurn(String,int,int,int,int) and onNextTurnDistance(int,int,int) count their arguments first (Out.aaSeenTurn / aaSeenDist:
     numbers only, never a decision), right before Leafia's bridge call.
Every anchor must be found exactly once; otherwise nothing is written and the exit status is 1 (the build keeps the set's earlier result).
A tree that already has jmkPrimary0 is refused (exit 1): it is applied once, to a build that does not have it.
"""
import os
import re
import sys

SNAP = 'com/leafia/kr/LeafiaNav$Snapshot.smali'
MGR = 'com/google/android/projection/sink/navigation/GpmNaviTBTManager.smali'
WRAP = '''
.method public primaryIndex()I
    .registers 2

    invoke-virtual {p0}, Lcom/leafia/kr/LeafiaNav$Snapshot;->jmkPrimary0()I

    move-result v0

    invoke-static {p0, v0}, Lcom/jmk/hud/Out;->aaPrimary(Ljava/lang/Object;I)I

    move-result v0

    return v0
.end method
'''
TURN_HEAD = '.method public onNextTurn(Ljava/lang/String;IIII)V'
DIST_HEAD = '.method public onNextTurnDistance(III)V'
TURN_CALL = '    invoke-static/range {p0 .. p5}, Lcom/leafia/kr/LeafiaNavBridge;->in(Ljava/lang/Object;Ljava/lang/String;IIII)Z\n'
DIST_CALL = '    invoke-static {p0}, Lcom/leafia/kr/LeafiaNavBridge;->distance(Ljava/lang/Object;)Z\n'
TURN_SEEN = '    invoke-static/range {p2 .. p5}, Lcom/jmk/hud/Out;->aaSeenTurn(IIII)V\n\n'
DIST_SEEN = '    invoke-static/range {p1 .. p3}, Lcom/jmk/hud/Out;->aaSeenDist(III)V\n\n'


def fail(msg):
    print('primary.py: ' + msg, file=sys.stderr)
    sys.exit(1)


def method(text, head):
    """(start, end) of the one method whose first line is head"""
    starts = [m.start() for m in re.finditer('^' + re.escape(head) + '$', text, re.M)]
    if len(starts) != 1:
        fail('%d methods "%s" (want 1)' % (len(starts), head))
    end = text.find('\n.end method', starts[0])
    if end < 0:
        fail('no end of "%s"' % head)
    return starts[0], end + len('\n.end method')


def insert_before(text, head, call, seen):
    a, b = method(text, head)
    body = text[a:b]
    n = body.count(call)
    if n != 1:
        fail('%d calls "%s" in "%s" (want 1)' % (n, call.strip(), head))
    if 'Lcom/jmk/hud/Out;->aaSeen' in body:
        fail('"%s" already counts' % head)
    return text[:a] + body.replace(call, seen + call, 1) + text[b:]


def patch(tree):
    sp, mp = os.path.join(tree, SNAP), os.path.join(tree, MGR)
    for p in (sp, mp):
        if not os.path.isfile(p):
            fail('no ' + p[len(tree):].lstrip('/'))
    snap, mgr = open(sp).read(), open(mp).read()
    if 'jmkPrimary0' in snap:
        fail('the tree already has jmkPrimary0')
    a, b = method(snap, '.method public primaryIndex()I')
    if snap[a:b].count('\n    return') != 3:
        fail('primaryIndex has %d returns (want 3: not fresh, a turn found, the end)' % snap[a:b].count('\n    return'))
    snap = snap[:a] + snap[a:b].replace('.method public primaryIndex()I', '.method public jmkPrimary0()I', 1) + '\n' + WRAP.strip('\n') + snap[b:]
    mgr = insert_before(mgr, TURN_HEAD, TURN_CALL, TURN_SEEN)
    mgr = insert_before(mgr, DIST_HEAD, DIST_CALL, DIST_SEEN)
    open(sp, 'w').write(snap)
    open(mp, 'w').write(mgr)
    print('primary.py: primaryIndex -> Out.aaPrimary(jmkPrimary0), onNextTurn / onNextTurnDistance count first')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        fail('usage: primary.py <baksmali tree>')
    patch(sys.argv[1])
