#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.14 (AGPL-3.0, as this package): the connector com/jmk/hud/Link replaces the earlier receiver of the CarPlay app in a baksmali HKMC_DiPO tree.

    src/tbt/sl.py <smali tree>        (the DiPO bridge tree with Link.smali already added by sl.sh)

The three call sites of the earlier receiver (three stock methods of the CarPlay app) call Link with the same arguments, and the earlier
receiver's classes (com/jmk/x/) are removed. Every anchor must be found exactly once; otherwise nothing is written and the exit status is 1."""
import os
import sys

root = sys.argv[1]
N = 'Lcom/jmk/hud/Link;'
O = 'Lcom/jmk/x/c;'
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/Link.smali')):
    sys.exit('sl: com/jmk/hud/Link not in the tree')
for c in 'abc':
    if not os.path.isfile(os.path.join(root, 'com/jmk/x/%s.smali' % c)):
        sys.exit('sl: com/jmk/x/%s.smali is not in the tree (a base without the earlier receiver)' % c)
CPS = 'com/daudio/app/dipo/telechips/CarPlayService.smali'
DS = 'com/daudio/app/dipo/service/DipoService.smali'
PAIRS = {
    CPS: [('    invoke-static {p0}, %s->d(Lcom/daudio/app/dipo/telechips/CarPlayService;)V\n' % O,
           '    invoke-static {p0}, %s->seen(Lcom/daudio/app/dipo/telechips/CarPlayService;)V\n' % N),
          ('    invoke-static {p1}, %s->c(I)I\n' % O,
           '    invoke-static {p1}, %s->owner(I)I\n' % N)],
    DS: [('    invoke-static {p0}, %s->b(Landroid/content/Context;)V\n' % O,
          '    invoke-static {p0}, %s->register(Landroid/content/Context;)V\n' % N)],
}
out = {}
for rel, pairs in PAIRS.items():
    s = open(os.path.join(root, rel)).read()
    if N in s:
        sys.exit('sl: %s already has the Link hooks' % rel)
    for old, new in pairs:
        c = s.count(old)
        if c != 1:
            sys.exit('sl: %s: anchor found %d times (want 1): %r' % (rel, c, old[:99]))
        s = s.replace(old, new)
    out[rel] = s
# nothing of the earlier receiver may be left in any other file
for d, _, fs in os.walk(root):
    for f in fs:
        p = os.path.join(d, f)
        rel = os.path.relpath(p, root)
        if rel.startswith('com/jmk/x/') or rel in out or not f.endswith('.smali'):
            continue
        if 'Lcom/jmk/x/' in open(p).read():
            sys.exit('sl: %s still names the earlier receiver' % rel)
for rel, s in out.items():
    with open(os.path.join(root, rel), 'w') as f:
        f.write(s)
for c in 'abc':
    os.remove(os.path.join(root, 'com/jmk/x/%s.smali' % c))
os.rmdir(os.path.join(root, 'com/jmk/x'))
print('sl: Link hooks in %s, the earlier receiver removed' % ', '.join(sorted(out)))
