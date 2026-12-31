#!/usr/bin/env python3
"""AGPL-3.0 (see LICENSE and NOTICE.md)."""
import os
import re
import sys


def die(msg):
    sys.exit('word: ' + msg)


if len(sys.argv) != 2:
    die('usage: word.py <smali tree>')
root = sys.argv[1]
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/Word.smali')):
    die('com/jmk/hud/Word.smali is not in the tree')
U = os.path.join(root, 'com/daudio/app/dipo/e/u.smali')
V = os.path.join(root, 'com/daudio/app/dipo/e/v.smali')
G = os.path.join(root, 'com/google/android/projection/sink/navigation/GpmNaviTBTManager.smali')
dipo, gpm = os.path.isfile(U), os.path.isfile(G)
if dipo == gpm:
    die('neither or both of the DiPO e/u and GpmNaviTBTManager are in the tree')


def method_span(src, header):
    i = src.find('\n' + header + '\n')
    if i < 0:
        return None
    start = i + 1
    end = src.index('\n.end method', start)
    return start, end


if dipo:
    s = open(U).read()
    if 'Lcom/jmk/hud/Word;' in s:
        die('already done (u)')
    span = method_span(s, '.method private declared-synchronized a(Ljava/lang/Integer;Ljava/lang/Object;)V')
    if span is None:
        die('u.a(Integer, Object) not found')
    body = s[span[0]:span[1]]
    site = '    invoke-static {v0}, Lcom/jmk/hud/TextLog;->cross(Ljava/lang/String;)V\n'
    if body.count(site) != 1:
        die('TextLog.cross call found %d times in u.a (want 1)' % body.count(site))
    if not re.search(r'\.registers (1[0-5])\n', body):
        die('u.a has not the register count the hook was written for (10..15)')
    call = ('    invoke-static {p0, p1, p2, v0}, Lcom/jmk/hud/Word;->cp(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;\n\n'
            '    move-result-object v0\n\n')
    body = body.replace(site, call + site)
    s = s[:span[0]] + body + s[span[1]:]
    open(U, 'w').write(s)
    t = open(V).read()
    if 'Lcom/jmk/hud/Word;' in t:
        die('already done (v)')
    pat = '    iput-object v2, p0, Lcom/daudio/app/dipo/e/v;->DL:Ljava/lang/String;\n'
    if t.count(pat) != 1:
        die('the ManeuverDescription store found %d times in v (want 1)' % t.count(pat))
    t = t.replace(pat, pat + '\n    invoke-static {p0, v2}, Lcom/jmk/hud/Word;->desc(Ljava/lang/Object;Ljava/lang/String;)V\n')
    open(V, 'w').write(t)
    print('word: ok (DiPO)')
else:
    s = open(G).read()
    if 'Lcom/jmk/hud/Word;' in s:
        die('already done')
    span = method_span(s, '.method private updateTPCrossroadName(Ljava/lang/String;)V')
    if span is None:
        die('updateTPCrossroadName(String) not found')
    body = s[span[0]:span[1]]
    m = re.match(r'(\.method private updateTPCrossroadName\(Ljava/lang/String;\)V\n    \.registers )(\d+)(\n)', body)
    if m is None or int(m.group(2)) < 4:
        die('updateTPCrossroadName has not the register count the hook was written for (>= 4: two free locals)')
    cls = 'Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;'
    for f in ('mEvent', 'mTurnSide'):
        if '.field private %s:I' % f not in s:
            die('field %s not found' % f)
    call = ('\n    iget v0, p0, %s->mEvent:I\n\n    iget v1, p0, %s->mTurnSide:I\n\n'
            '    invoke-static {v0, v1, p1}, Lcom/jmk/hud/Word;->aa(IILjava/lang/String;)Ljava/lang/String;\n\n    move-result-object p1\n') % (cls, cls)
    body = body[:m.end() - 1] + call + body[m.end() - 1:]
    s = s[:span[0]] + body + s[span[1]:]
    open(G, 'w').write(s)
    print('word: ok (GPM)')
