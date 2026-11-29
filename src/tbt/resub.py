#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.4 (AGPL-3.0, as this package). The CarPlay route guidance is subscribed again at the start of each wireless CarPlay connection.

    src/tbt/resub.py <smali tree of an HKMC_DiPO bridge result that already holds com/jmk/hud/Resub and Evt>

  1. com/ev6/cpwl/Bridge.onCpClientConnected: Resub.session() (counts the connections).
  3. com/ev6/cpwl/Bridge: after each of the three Evt.iapIn calls (evt.py), the same bytes go to Resub.iapIn (the first route-guidance message after a restart).
  2. com/ev6/cpwl/Bridge.dipoDropNoti: right after the stock's own post of the CpIapResume (iAP2 noti 0 on a wireless CarPlay-channel session),
     Resub.identified() (the restart once per connection, on its own thread; Resub.java says the rest).

Each place is found exactly once; otherwise nothing is written and the exit status is 1.
"""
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
    """(start, end) of the one method whose .method line is exactly head."""
    s = src.find('\n' + head + '\n')
    if s < 0 or src.count('\n' + head + '\n') != 1:
        die('the method %s was found %d times (want 1)' % (head, src.count('\n' + head + '\n')))
    e = src.find('\n.end method', s)
    return s + 1, e


# 1. the connection counter
s, e = method(bs, '.method static onCpClientConnected()V')
body = bs[s:e]
MARK = '    sput-boolean v0, Lcom/ev6/cpwl/Bridge;->sCpConnected:Z\n'
if body.count(MARK) != 1:
    die('the connected flag store was found %d times (want 1)' % body.count(MARK))
body = body.replace(MARK, MARK + '\n    invoke-static {}, Lcom/jmk/hud/Resub;->session()V\n', 1)
bs = bs[:s] + body + bs[e:]

# 2. the stock's noti 0 on a wireless session: after the CpIapResume post
s, e = method(bs, '.method public static dipoDropNoti(I)Z')
body = bs[s:e]
POST = '    invoke-virtual {v1, v2}, Landroid/os/Handler;->post(Ljava/lang/Runnable;)Z\n'
if body.count(POST) != 1 or body.count('Lcom/ev6/cpwl/CpIapResume;') < 1:
    die('the CpIapResume post was found %d times (want 1)' % body.count(POST))
body = body.replace(POST, POST + '\n    invoke-static {}, Lcom/jmk/hud/Resub;->identified()V\n', 1)
bs = bs[:s] + body + bs[e:]

# 3. the same three hand-overs as evt.py: each Evt.iapIn call is followed by the Resub one with the same registers
import re
calls = re.findall(r'    invoke-static \{([^}]*)\}, Lcom/jmk/hud/Evt;->iapIn\(\[BI\)V\n', bs)
if len(calls) != 3:
    die('Evt.iapIn was called %d times in Bridge (want 3: evt.sh puts them in first)' % len(calls))
bs = re.sub(r'(    invoke-static \{([^}]*)\}, Lcom/jmk/hud/Evt;->iapIn\(\[BI\)V\n)', lambda m: m.group(1) + '\n    invoke-static {%s}, Lcom/jmk/hud/Resub;->iapIn([BI)V\n' % m.group(2), bs)

open(B, 'w').write(bs)
print('resub: the connection counter and the wireless handover restart are hooked')
