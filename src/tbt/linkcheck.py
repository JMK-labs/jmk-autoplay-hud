#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.21 (AGPL-3.0, as this package): every reference into com/jmk/hud of a smali tree names a class, method and field the tree has.

    src/tbt/linkcheck.py <smali tree>

A result is assembled from classes of different versions (the classes a step replaces, and the ones of the base it keeps): a call to a method that the kept class does not have would
only fail on the car, when the call runs. This reads every .smali file of the tree, collects the methods and fields of com/jmk/hud, and checks each invoke / field access to a
Lcom/jmk/hud/ class (inherited members: through .super inside the tree; a super outside com/jmk/hud is the framework's and is not checked). Exit 1 with the list when one is missing.
"""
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
