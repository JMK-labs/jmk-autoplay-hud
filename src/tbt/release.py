#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.12 (AGPL-3.0, as this package): the one smali hook of the passed-maneuver release (Android Auto).

    src/tbt/release.py <smali tree of an HKMC_GPM result that already holds com/jmk/hud/Release>

HKMC_GPM build: GpmNaviTBTManager.updateTBTInfo(), in front of the one NavigationCluster.updateTBTInfo(IIFFIIIII) call of that method (v0 holds the cluster object; the call takes v0 .. v9):
    Release.seen(v0)         (the cluster object, kept weakly: what the release clears when the phone stops updating a passed maneuver)
CarPlay needs no hook: the DiPO update instance already goes to LaneStale (Word.cp), and its field Ak is the cluster object.
The place is found exactly once and must not be edited yet; otherwise nothing is written and the exit status is 1.
"""
import os
import sys


def die(msg):
    sys.exit('release: ' + msg)


if len(sys.argv) != 2:
    die('usage: release.py <smali tree>')
root = sys.argv[1]
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/Release.smali')):
    die('com/jmk/hud/Release.smali is not in the tree')
G = os.path.join(root, 'com/google/android/projection/sink/navigation/GpmNaviTBTManager.smali')
if not os.path.isfile(G):
    die('GpmNaviTBTManager is not in the tree (only the HKMC_GPM build has this hook)')
s = open(G).read()
if 'Lcom/jmk/hud/Release;' in s:
    die('already done')
header = '.method private updateTBTInfo()V'
i = s.find('\n' + header + '\n')
if i < 0:
    die('updateTBTInfo() not found')
start = i + 1
end = s.index('\n.end method', start)
body = s[start:end]
site = '    invoke-virtual/range {v0 .. v9}, Lcom/hkmc/cluster/NavigationCluster;->updateTBTInfo(IIFFIIIII)V\n'
if body.count(site) != 1:
    die('the cluster updateTBTInfo call found %d times in updateTBTInfo() (want 1)' % body.count(site))
call = '    invoke-static {v0}, Lcom/jmk/hud/Release;->seen(Ljava/lang/Object;)V\n\n'
body = body.replace(site, call + site)
s = s[:start] + body + s[end:]
open(G, 'w').write(s)
print('release: ok (GPM)')
