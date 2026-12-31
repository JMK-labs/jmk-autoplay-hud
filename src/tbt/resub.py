#!/usr/bin/env python3
"""AGPL-3.0 (see LICENSE and NOTICE.md)."""
import os
import sys


def die(msg):
    sys.exit('resub: ' + msg)


if len(sys.argv) != 2:
    die('usage: resub.py <smali tree>')
root = sys.argv[1]
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/Resub.smali')):
    die('com/jmk/hud/Resub.smali is not in the tree (resub.sh adds it first)')
B = os.path.join(root, 'com/ev6/cpwl/Bridge.smali')
if not os.path.isfile(B):
    die('com/ev6/cpwl/Bridge.smali is not in the tree: this step is for an HKMC_DiPO bridge build')
bs = open(B).read()
if 'Lcom/jmk/hud/Resub;' in bs:
    die('already done')


def method(src, head):
    s = src.find('\n' + head + '\n')
    if s < 0 or src.count('\n' + head + '\n') != 1:
        die('the method %s was found %d times (want 1)' % (head, src.count('\n' + head + '\n')))
    e = src.find('\n.end method', s)
    return s + 1, e


s, e = method(bs, '.method static onCpClientConnected()V')
body = bs[s:e]
MARK = '    sput-boolean v0, Lcom/ev6/cpwl/Bridge;->sCpConnected:Z\n'
if body.count(MARK) != 1:
    die('the connected flag store was found %d times (want 1)' % body.count(MARK))
body = body.replace(MARK, MARK + '\n    invoke-static {}, Lcom/jmk/hud/Resub;->session()V\n', 1)
bs = bs[:s] + body + bs[e:]

s, e = method(bs, '.method public static dipoDropNoti(I)Z')
body = bs[s:e]
POST = '    invoke-virtual {v1, v2}, Landroid/os/Handler;->post(Ljava/lang/Runnable;)Z\n'
if body.count(POST) != 1 or body.count('Lcom/ev6/cpwl/CpIapResume;') < 1:
    die('the CpIapResume post was found %d times (want 1)' % body.count(POST))
body = body.replace(POST, POST + '\n    invoke-static {}, Lcom/jmk/hud/Resub;->identified()V\n', 1)
bs = bs[:s] + body + bs[e:]

import re
calls = re.findall(r'    invoke-static \{([^}]*)\}, Lcom/jmk/hud/Evt;->iapIn\(\[BI\)V\n', bs)
if len(calls) != 3:
    die('Evt.iapIn was called %d times in Bridge (want 3: evt.sh puts them in first)' % len(calls))
bs = re.sub(r'(    invoke-static \{([^}]*)\}, Lcom/jmk/hud/Evt;->iapIn\(\[BI\)V\n)', lambda m: m.group(1) + '\n    invoke-static {%s}, Lcom/jmk/hud/Resub;->iapIn([BI)V\n' % m.group(2), bs)

open(B, 'w').write(bs)
print('resub: the connection counter and the wireless handover restart are hooked')
