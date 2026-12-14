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
BRIDGE = 'com/leafia/kr/LeafiaNavBridge.smali'
TURN = 'com/leafia/kr/LeafiaTurn.smali'
BRIDGE_MATCH_OLD = '    invoke-static {v2, p2, p1}, Lcom/leafia/kr/LeafiaNavBridge;->nativeMatches(III)Z\n\n    move-result v2\n'
BRIDGE_MATCH_NEW = (
    '    invoke-static {v2, p2, p1}, Lcom/leafia/kr/LeafiaNavBridge;->nativeMatches(III)Z\n\n'
    '    move-result v2\n\n'
    '    invoke-static {p0, p2, p1, v2}, Lcom/jmk/hud/Out;->aaTurnMatches(Ljava/lang/Object;IIZ)Z\n\n'
    '    move-result v2\n'
)
BRIDGE_INVALIDATE_OLD = '    invoke-static {p0}, Lcom/leafia/kr/LeafiaNav;->end(Ljava/lang/Object;)V\n'
BRIDGE_INVALIDATE_NEW = (
    '    invoke-static {p0}, Lcom/leafia/kr/LeafiaNav;->end(Ljava/lang/Object;)V\n\n'
    '    invoke-static {}, Lcom/jmk/hud/Out;->aaStepClear()V\n'
)
TURN_DECIDE_OLD = (
    '    invoke-static {p2, p3}, Lcom/leafia/kr/LeafiaTurn;->choose(J)Lcom/leafia/kr/LeafiaTurn$Entry;\n'
)
TURN_DECIDE_NEW = (
    '    invoke-static {p1}, Lcom/jmk/hud/Out;->aaIsCurrentMainSig(I)Z\n\n'
    '    move-result v0\n\n'
    '    if-eqz v0, :cond_jmk_cm\n\n'
    '    return v1\n\n'
    '    :cond_jmk_cm\n'
    '    invoke-static {p2, p3}, Lcom/leafia/kr/LeafiaTurn;->choose(J)Lcom/leafia/kr/LeafiaTurn$Entry;\n'
)
TURN_FLIP_OLD = (
    '    if-eqz v16, :cond_11a\n\n'
    '    sget v12, Lcom/leafia/kr/LeafiaTurn;->slot:I\n\n'
    '    move/from16 v13, v17\n\n'
    '    invoke-static {v9, v10, v12, v13}, Lcom/leafia/kr/LeafiaTurn;->flip(JII)V\n\n'
    '    goto :goto_11c\n'
)
TURN_FLIP_NEW = (
    '    if-eqz v16, :cond_11a\n\n'
    '    move/from16 v13, v17\n\n'
    '    invoke-static {v13}, Lcom/jmk/hud/Out;->aaIsCurrentMainSig(I)Z\n\n'
    '    move-result v12\n\n'
    '    if-nez v12, :goto_11c\n\n'
    '    sget v12, Lcom/leafia/kr/LeafiaTurn;->slot:I\n\n'
    '    invoke-static {v9, v10, v12, v13}, Lcom/leafia/kr/LeafiaTurn;->flip(JII)V\n\n'
    '    goto :goto_11c\n'
)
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
    sp, mp, bp, tp = os.path.join(tree, SNAP), os.path.join(tree, MGR), os.path.join(tree, BRIDGE), os.path.join(tree, TURN)
    for p in (sp, mp, bp, tp):
        if not os.path.isfile(p):
            fail('no ' + p[len(tree):].lstrip('/'))
    snap, mgr, br, tr = open(sp).read(), open(mp).read(), open(bp).read(), open(tp).read()
    if 'jmkPrimary0' in snap:
        fail('the tree already has jmkPrimary0')
    a, b = method(snap, '.method public primaryIndex()I')
    if snap[a:b].count('\n    return') != 3:
        fail('primaryIndex has %d returns (want 3: not fresh, a turn found, the end)' % snap[a:b].count('\n    return'))
    snap = snap[:a] + snap[a:b].replace('.method public primaryIndex()I', '.method public jmkPrimary0()I', 1) + '\n' + WRAP.strip('\n') + snap[b:]
    mgr = insert_before(mgr, TURN_HEAD, TURN_CALL, TURN_SEEN)
    mgr = insert_before(mgr, DIST_HEAD, DIST_CALL, DIST_SEEN)
    if 'aaTurnMatches' not in br:
        if br.count(BRIDGE_MATCH_OLD) != 1:
            fail('LeafiaNavBridge.turnPassed nativeMatches anchor count=%d (want 1)' % br.count(BRIDGE_MATCH_OLD))
        br = br.replace(BRIDGE_MATCH_OLD, BRIDGE_MATCH_NEW, 1)
    if 'aaStepClear' not in br:
        ia, ib = method(br, '.method static invalidate(Ljava/lang/Object;)V')
        inv = br[ia:ib]
        if inv.count(BRIDGE_INVALIDATE_OLD) != 1:
            fail('LeafiaNavBridge.invalidate anchor count=%d (want 1)' % inv.count(BRIDGE_INVALIDATE_OLD))
        br = br[:ia] + inv.replace(BRIDGE_INVALIDATE_OLD, BRIDGE_INVALIDATE_NEW, 1) + br[ib:]
    if 'aaIsCurrentMainSig' not in tr:
        if tr.count(TURN_DECIDE_OLD) != 1:
            fail('LeafiaTurn.decide anchor count=%d (want 1)' % tr.count(TURN_DECIDE_OLD))
        if tr.count(TURN_FLIP_OLD) != 1:
            fail('LeafiaTurn.in flip anchor count=%d (want 1)' % tr.count(TURN_FLIP_OLD))
        tr = tr.replace(TURN_DECIDE_OLD, TURN_DECIDE_NEW, 1).replace(TURN_FLIP_OLD, TURN_FLIP_NEW, 1)
    open(sp, 'w').write(snap)
    open(mp, 'w').write(mgr)
    open(bp, 'w').write(br)
    open(tp, 'w').write(tr)
    print('primary.py: primaryIndex -> Out.aaPrimary(jmkPrimary0), turnPassed -> Out.aaTurnMatches, LeafiaTurn -> Out.aaIsCurrentMainSig, onNextTurn / onNextTurnDistance count first')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        fail('usage: primary.py <baksmali tree>')
    patch(sys.argv[1])
