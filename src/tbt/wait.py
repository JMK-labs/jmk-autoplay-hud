#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.22 (AGPL-3.0, as this package).

    src/tbt/wait.py <smali tree of a DiPO bridge result that holds com/jmk/hud/Callout with openThen>

HUD DiPO bridge, the session start: where the bridge (on the SPP link coming up) sets its session flag and posts the session's runnable (Bridge$2) to its handler, the post is replaced by
Callout.openThen(handler, runnable, address): the question to the local JMK service (wait=up) runs on a thread of its own and the runnable is posted afterwards, unless the service says not to
open (the flag is rolled back then). The Bluetooth callback and the bridge's handler thread are never held. The runnable keeps its own owner check (LeafiaProjectionOwner.allowQueued) when it runs.
Exit status 1 when the site is not found exactly once or does not look as expected.
"""
import os
import re
import sys


def die(msg):
    sys.exit('wait: ' + msg)


if len(sys.argv) != 2:
    die('usage: wait.py <smali tree>')
root = sys.argv[1]
F = os.path.join(root, 'com/ev6/cpwl/Bridge.smali')
if not os.path.isfile(F):
    die('no com/ev6/cpwl/Bridge.smali in %s' % root)
call = os.path.join(root, 'com/jmk/hud/Callout.smali')
if not os.path.isfile(call):
    die('com/jmk/hud/Callout.smali is not in the tree')
if '.method public static openThen(Landroid/os/Handler;Ljava/lang/Runnable;Ljava/lang/String;)V' not in open(call).read():
    die('Callout has no openThen (the 0.3.22 class is not in the tree)')
src = open(F).read()
if 'Lcom/jmk/hud/Callout;->openThen' in src:
    die('Bridge.smali already waits for the service')

# the session start: the flag is set, then the session runnable is made and posted
SITE = re.compile(
    r'(?P<flag>    sput-boolean (?P<fv>v\d+), Lcom/ev6/cpwl/Bridge;->sSession:Z\n)'
    r'(?P<mid>(?:\n|    \.line \d+\n)*)'
    r'    invoke-static \{\}, Lcom/ev6/cpwl/Bridge;->handler\(\)Landroid/os/Handler;\n\n?'
    r'    move-result-object (?P<h>v\d+)\n(?:\n|    \.line \d+\n)*'
    r'    new-instance (?P<r>v\d+), Lcom/ev6/cpwl/Bridge\$2;\n(?:\n|    \.line \d+\n)*'
    r'    invoke-direct \{(?P=r), (?P<a>[pv]\d+)\}, Lcom/ev6/cpwl/Bridge\$2;-><init>\(Ljava/lang/String;\)V\n(?:\n|    \.line \d+\n)*'
    r'    invoke-virtual \{(?P=h), (?P=r)\}, Landroid/os/Handler;->post\(Ljava/lang/Runnable;\)Z\n')
found = list(SITE.finditer(src))
if len(found) != 1:
    die('the session start (flag, Bridge$2, post) found %d times (want 1)' % len(found))
m = found[0]
if src.count('Lcom/ev6/cpwl/Bridge$2;-><init>') != 1:
    die('Bridge$2 is made in %d places (want 1)' % src.count('Lcom/ev6/cpwl/Bridge$2;-><init>'))
# nothing may use the result of the post (invoke-virtual without a move-result follows)
after = src[m.end():m.end() + 80]
if after.lstrip().startswith('move-result'):
    die('the result of the post is used')
# the registers of the three arguments must fit the 4-bit form of invoke-static
for r in (m.group('h'), m.group('r'), m.group('a')):
    n = int(r[1:])
    if r[0] == 'p':
        # p<n> = v(registers - params + n): needs the method's .registers; look it up
        head = src.rfind('.method', 0, m.start())
        rc = re.search(r'\.registers (\d+)', src[head:m.start()])
        sig = re.match(r'\.method [^\n]*\((.*?)\)', src[head:])
        if not rc or not sig:
            die('the method of the session start cannot be read')
        params = len(re.findall(r'L[^;]+;|\[?[ZBSCIFJD]', sig.group(1)))
        isstatic = 'static' in src[head:src.find('\n', head)]
        total = int(rc.group(1))
        slots = params + (0 if isstatic else 1)
        n = total - slots + n
    if n > 15:
        die('register %s is above v15 (the 4-bit form does not fit)' % r)
new = ('    invoke-static {%s, %s, %s}, Lcom/jmk/hud/Callout;->openThen(Landroid/os/Handler;Ljava/lang/Runnable;Ljava/lang/String;)V\n'
       % (m.group('h'), m.group('r'), m.group('a')))
tail = m.group(0)
tail_new = tail[:tail.rindex('    invoke-virtual {')] + new
out = src[:m.start()] + tail_new + src[m.end():]
open(F, 'w').write(out)
print('wait: the session start of Bridge posts through Callout.openThen')
