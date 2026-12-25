#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.13: every property name the add-on reads or sets is at most 31 characters (Android 4.4's PROP_NAME_MAX is 32 with the NUL; a longer name can neither be set nor read, so
its switch silently stays at the code default). Checks the full names written in the sources and scripts, and the names Trig.key builds from num(code, name) / off(code) calls (the short forms
of Trig.SHORT and Trig.SHORT_OFF applied). Exit 1 with the list when a name is too long.
    python3 test/propnames.py [app dir]"""
import glob
import os
import re
import sys

root = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
MAXLEN = 31
trig = open(os.path.join(root, 'src/tbt/bar/com/jmk/hud/Trig.java'), encoding='utf-8').read()
def block(name):
    i = trig.index(name + ' = {')
    return dict(re.findall(r'\{"([a-z]+)", "([a-z]+)"\}', trig[i:trig.index('};', i)]))


short_off = block('SHORT_OFF')   # the off switch's own short forms (audit D-08)
short = dict(re.findall(r'\{"([a-z]+)", "([a-z]+)"\}', trig[trig.index('SHORT = {'):trig.index('};', trig.index('SHORT = {'))]))
names = {}
files = glob.glob(os.path.join(root, 'src/tbt/**/*.java'), recursive=True) + glob.glob(os.path.join(root, 'lp/package/**/*.sh'), recursive=True) + glob.glob(os.path.join(root, 'package/**/*.sh'), recursive=True)
for f in files:
    s = open(f, encoding='utf-8').read()
    for m in re.finditer(r'"(persist\.[A-Za-z0-9_.]+)"', s):
        if not m.group(1).endswith('.'):
            names.setdefault(m.group(1), f)
    if f.endswith('.java'):
        for m in re.finditer(r'\bnum\(\s*"([a-z-]+)"\s*,\s*"([a-z]+)"', s):
            c = m.group(1).replace('-', '')
            names.setdefault('persist.gen5w.hud.tr.%s.%s' % (short.get(c, c), m.group(2)), f)
        for m in re.finditer(r'\boff\(\s*"([a-z-]+)"\s*\)', s):
            c = m.group(1).replace('-', '')
            names.setdefault('persist.gen5w.hud.tr.%s.off' % short_off.get(c, short.get(c, c)), f)
        for m in re.finditer(r'\bfire\(\s*"([a-z-]+)"', s):   # audit D-08: every trigger that fires asks for its off switch (Trig.fire -> off(code)): the names no off("...") spells out
            c = m.group(1).replace('-', '')
            names.setdefault('persist.gen5w.hud.tr.%s.off' % short_off.get(c, short.get(c, c)), f)
bad = sorted((len(n), n) for n in names if len(n) > MAXLEN)
print('propnames: %d names, longest %d, %d over %d' % (len(names), max(len(n) for n in names), len(bad), MAXLEN))
for l, n in bad:
    print('  TOO LONG (%d): %s  (%s)' % (l, n, os.path.relpath(names[n], root)))
sys.exit(1 if bad else 0)
