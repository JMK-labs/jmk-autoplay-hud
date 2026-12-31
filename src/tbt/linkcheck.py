#!/usr/bin/env python3
"""AGPL-3.0 (see LICENSE and NOTICE.md)."""
import os
import re
import sys

root = sys.argv[1]
classes = {}
REF = re.compile(r'(Lcom/jmk/hud/[\w$/]+;)->([\w$<>]+)(\([^)]*\)\S+|:\S+)')
for d, _, fs in os.walk(root):
    for f in fs:
        if f.endswith('.smali'):
            p = os.path.join(d, f)
            s = open(p, encoding='utf-8').read()
            m = re.search(r'^\.class .*?(L\S+;)$', s, re.M)
            if not m:
                continue
            name = m.group(1)
            sup = re.search(r'^\.super (L\S+;)$', s, re.M)
            meths = set(re.findall(r'^\.method .*?([\w$<>]+\([^)]*\)\S+)$', s, re.M))
            fields = set(re.findall(r'^\.field .*?([\w$]+:\S+?)(?: = .*)?$', s, re.M))
            classes[name] = (sup.group(1) if sup else None, meths, fields, p, s)


def has(cls, member, is_field):
    seen = 0
    while cls in classes and seen < 20:
        sup, meths, fields, _, _ = classes[cls]
        if member in (fields if is_field else meths):
            return True
        cls = sup
        seen += 1
    return cls is not None and not cls.startswith('Lcom/jmk/hud/')


bad = []
n = 0
for name, (_, _, _, p, s) in classes.items():
    for m in REF.finditer(s):
        cls, mem, sig = m.group(1), m.group(2), m.group(3)
        n += 1
        if cls not in classes:
            bad.append('%s: class %s is not in the tree' % (os.path.relpath(p, root), cls))
            continue
        is_field = sig.startswith(':')
        if not has(cls, mem + sig, is_field):
            bad.append('%s: %s->%s%s is not in the tree' % (os.path.relpath(p, root), cls, mem, sig))
if bad:
    print('linkcheck: %d of %d references do not resolve:' % (len(bad), n))
    for b in sorted(set(bad))[:60]:
        print('  ' + b)
    sys.exit(1)
print('linkcheck: ok (%d references into com/jmk/hud)' % n)
