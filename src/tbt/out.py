#!/usr/bin/env python3
"""AGPL-3.0 (see LICENSE and NOTICE.md)."""
import os
import re
import sys


def die(msg):
    sys.exit('out: ' + msg)


def method(s, head):
    i = s.find('\n' + head + '\n')
    if i < 0 or s.find('\n' + head + '\n', i + 1) >= 0:
        die('%s found %s times' % (head, 0 if i < 0 else 'more than 1'))
    start = i + 1
    return start, s.index('\n.end method', start)


def once(body, old, new, what):
    n = body.count(old)
    if n != 1:
        die('%s: found %d times (want 1)' % (what, n))
    return body.replace(old, new, 1)


def edit(s, head, pairs):
    a, b = method(s, head)
    body = s[a:b]
    for old, new, what in pairs:
        body = once(body, old, new, what)
    return s[:a] + body + s[b:]


NOTE = '    # (jmk, HUD add-on 0.3.21) '


def gpm(root):
    G = os.path.join(root, 'com/google/android/projection/sink/navigation/GpmNaviTBTManager.smali')
    M = 'Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;'
    s = open(G).read()
    if 'Lcom/jmk/hud/Out;' in s:
        die('already done')
    s = edit(s, '.method private updateTBTInfo()V', [(
        '    invoke-static {v1, v3, v4, v7}, Lcom/leafia/kr/LeafiaTurn;->standard(IFFI)[I\n\n    move-result-object v5\n',
        '    invoke-static {v1, v3, v4, v7}, Lcom/leafia/kr/LeafiaTurn;->standard(IFFI)[I\n\n    move-result-object v5\n\n'
        + NOTE + 'rule C: a dropped update sends nothing to either unit; an accepted one sends its road name first\n'
        '    invoke-static {}, Lcom/jmk/hud/Out;->aaGo()Z\n\n    move-result v6\n\n    if-nez v6, :jmk_out_go\n\n    return-void\n\n    :jmk_out_go\n'
        '    invoke-static {v0}, Lcom/jmk/hud/Out;->aaNameSend(Ljava/lang/Object;)V\n\n    const/4 v6, 0x0\n',
        'updateTBTInfo: LeafiaTurn.standard')])
    a, b = method(s, '.method private updateTPCrossroadName(Ljava/lang/String;)V')
    old = s[a:b]
    if 'Lcom/jmk/hud/Word;->aa(IILjava/lang/String;)Ljava/lang/String;' not in old or old.count('updateTPCrossroadName(Lcom/hkmc/cluster/NavigationCluster$CrossroadName;)V') != 1:
        die('updateTPCrossroadName is not the 0.3.9 form (Word.aa, one cluster call)')
    new = ('.method private updateTPCrossroadName(Ljava/lang/String;)V\n    .registers 4\n\n'
           + NOTE + 'the joined text waits for the decision of the update (Out.aaNameSend sends it with the turn frame)\n'
           '    iget v0, p0, ' + M + '->mEvent:I\n\n    iget v1, p0, ' + M + '->mTurnSide:I\n\n'
           '    invoke-static {v0, v1, p1}, Lcom/jmk/hud/Word;->aa(IILjava/lang/String;)Ljava/lang/String;\n\n    move-result-object p1\n\n'
           '    invoke-static {p1}, Lcom/jmk/hud/Out;->aaName(Ljava/lang/String;)V\n\n    return-void')
    s = s[:a] + new + s[b:]
    s = edit(s, '.method private sendHudList()V', [
        ('    iget v1, p0, ' + M + '->mDisplayType:I\n\n    const/16 v0, 0x40\n\n    if-ge v1, v0, :cond_c\n',
         '    iget v1, p0, ' + M + '->mDisplayType:I\n\n'
         + NOTE + 'an id under 64: the HUD twin, or the HUD list blanked (never the turn before)\n'
         '    iget v2, p0, ' + M + '->mHudType:I\n\n    invoke-static {v0, v1, v2}, Lcom/jmk/hud/Out;->hudPic(Ljava/lang/Object;II)I\n\n    move-result v1\n\n'
         '    if-gez v1, :jmk_out_pic\n\n    const/4 v2, -0x1\n\n    iput v2, p0, ' + M + '->mHudType:I\n\n    return-void\n\n    :jmk_out_pic\n'
         '    const/16 v0, 0x40\n\n    if-ge v1, v0, :cond_c\n', 'sendHudList: the id test'),
        ('    :cond_36\n    iget v4, p0, ' + M + '->mHudType:I\n',
         '    :cond_36\n' + NOTE + 'one text for both units; a new distance sends the frame again (as CarPlay since 0.3.20)\n'
         '    invoke-static {v3}, Lcom/jmk/hud/Out;->hudText(Ljava/lang/String;)Ljava/lang/String;\n\n    move-result-object v3\n\n'
         '    invoke-static {}, Lcom/jmk/hud/HudList;->force()Z\n\n    move-result v4\n\n    if-nez v4, :cond_49\n\n'
         '    iget v4, p0, ' + M + '->mHudType:I\n', 'sendHudList: the road text and the same test'),
        ('    if-eqz v4, :cond_49\n\n    return-void\n\n    :cond_49\n',
         '    if-eqz v4, :cond_49\n\n    invoke-static {}, Lcom/jmk/hud/Out;->hudSame()V\n\n    return-void\n\n    :cond_49\n', 'sendHudList: the same return'),
        ('    invoke-virtual {v0, v7}, Lcom/hkmc/cluster/NavigationCluster;->updateTPTurnListNew([B)V\n',
         '    invoke-static {v3}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n    invoke-virtual {v0, v7}, Lcom/hkmc/cluster/NavigationCluster;->updateTPTurnListNew([B)V\n', 'sendHudList: the send'),
    ])
    s = edit(s, '.method private sendHudDist()V', [('    .registers 12\n', '    .registers 12\n\n    invoke-static {}, Lcom/jmk/hud/Out;->close()V\n', 'sendHudDist: first')])
    open(G, 'w').write(s)
    print('out: gpm ok (updateTBTInfo, updateTPCrossroadName, sendHudList, sendHudDist)')


def dipo(root):
    U = os.path.join(root, 'com/daudio/app/dipo/e/u.smali')
    D = os.path.join(root, 'com/daudio/app/dipo/service/DipoService.smali')
    C = 'Lcom/daudio/app/dipo/e/u;'
    s = open(U).read()
    if 'Lcom/jmk/hud/Out;' in s:
        die('already done')
    if 'Lcom/jmk/hud/HudList;->force()Z' not in s or C + '->jmkShown:Z' not in s:
        die('the base is not the 0.3.20 bridge build (HudList hook, jmkShown)')
    s = edit(s, '.method private sendHud(ILjava/lang/Integer;Lcom/daudio/app/dipo/e/c;)V', [
        ('    .registers 16\n\n    const/16 v0, 0x40\n\n    if-ge p1, v0, :cond_5\n',
         '    .registers 16\n\n' + NOTE + 'an id under 64: the HUD twin, or the HUD list blanked (never the turn before)\n'
         '    iget-object v0, p0, ' + C + '->Ak:Lcom/hkmc/cluster/NavigationCluster;\n\n    iget v1, p0, ' + C + '->mHudType:I\n\n'
         '    invoke-static {v0, p1, v1}, Lcom/jmk/hud/Out;->hudPic(Ljava/lang/Object;II)I\n\n    move-result p1\n\n    if-gez p1, :jmk_out_pic\n\n'
         '    const/4 v0, -0x1\n\n    iput v0, p0, ' + C + '->mHudType:I\n\n    return-void\n\n    :jmk_out_pic\n'
         '    const/16 v0, 0x40\n\n    if-ge p1, v0, :cond_5\n', 'sendHud: the id test'),
        ('    :goto_64\n    invoke-static {}, Lcom/jmk/hud/HudList;->force()Z\n',
         '    :goto_64\n' + NOTE + 'one text for both units\n    invoke-static {v1}, Lcom/jmk/hud/Out;->hudText(Ljava/lang/String;)Ljava/lang/String;\n\n    move-result-object v1\n\n'
         '    invoke-static {}, Lcom/jmk/hud/HudList;->force()Z\n', 'sendHud: the road text'),
        ('    if-eqz v4, :cond_7d\n\n    return-void\n\n    :cond_7d\n',
         '    if-eqz v4, :cond_7d\n\n    invoke-static {}, Lcom/jmk/hud/Out;->hudSame()V\n\n    return-void\n\n    :cond_7d\n', 'sendHud: the same return'),
        ('    invoke-virtual {v4, v7}, Lcom/hkmc/cluster/NavigationCluster;->updateTPTurnListNew([B)V\n',
         '    invoke-static {v1}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n    invoke-virtual {v4, v7}, Lcom/hkmc/cluster/NavigationCluster;->updateTPTurnListNew([B)V\n', 'sendHud: the send'),
    ])
    s = edit(s, '.method private sendHudDist(FI)V', [('    .registers 13\n', '    .registers 13\n\n    invoke-static {}, Lcom/jmk/hud/Out;->close()V\n', 'sendHudDist: first')])
    s = edit(s, '.method private sendHudBlank()V', [(
        '    .registers 5\n\n    invoke-static {}, Lcom/jmk/hud/EndLog;->blank()V\n',
        '    .registers 5\n\n' + NOTE + 'the end funnel ends the cluster\'s turn-by-turn with the HUD (when our last cluster frame was a picture); counted only when something was showing\n'
        '    iget-boolean v0, p0, ' + C + '->jmkShown:Z\n\n    iget-object v1, p0, ' + C + '->Ak:Lcom/hkmc/cluster/NavigationCluster;\n\n    iget v2, p0, ' + C + '->mHudType:I\n\n'
        '    invoke-static {v0, v1, v2}, Lcom/jmk/hud/EndLog;->blank(ZLjava/lang/Object;I)V\n\n    const/4 v0, 0x0\n\n    iput-boolean v0, p0, ' + C + '->jmkShown:Z\n',
        'sendHudBlank: EndLog.blank')])
    d = open(D).read()
    if 'Lcom/jmk/hud/EndLog;->mode' in d:
        die('DipoService: already done')
    S = 'Lcom/daudio/app/dipo/service/DipoService;'
    old = ('    if-eqz v0, :cond_10\n\n    iget-object v0, p0, ' + S + '->fH:Lcom/daudio/app/dipo/e/b;\n\n    invoke-virtual {v0}, Lcom/daudio/app/dipo/e/b;->N()V\n')
    new = ('    if-eqz v0, :cond_10\n\n' + NOTE + 'the stock mode values before the stock turn-by-turn stop (a log line)\n'
           '    iget-object v1, p0, ' + S + '->gg:Lcom/daudio/app/dipo/service/au;\n\n    invoke-static {v1}, Lcom/jmk/hud/EndLog;->mode(Ljava/lang/Object;)V\n\n'
           '    iget-object v0, p0, ' + S + '->fH:Lcom/daudio/app/dipo/e/b;\n\n    invoke-virtual {v0}, Lcom/daudio/app/dipo/e/b;->N()V\n')
    for head in ('.method private cn()V', '.method static synthetic cs(Lcom/daudio/app/dipo/service/DipoService;)V'):
        a, b = method(d, head)
        if not re.search(r'\n    \.registers [8-9]\n|\n    \.registers 1[0-9]\n', d[a:b]):
            die('%s: fewer registers than expected' % head)
        d = d[:a] + once(d[a:b], old, new, head + ': before e/b.N()') + d[b:]
    open(U, 'w').write(s)
    open(D, 'w').write(d)
    print('out: dipo ok (sendHud, sendHudDist, sendHudBlank, DipoService cn / cs)')


if len(sys.argv) != 3 or sys.argv[1] not in ('gpm', 'dipo'):
    die('usage: out.py gpm|dipo <smali tree>')
root = sys.argv[2]
if not os.path.isfile(os.path.join(root, 'com/jmk/hud/Out.smali')):
    die('com/jmk/hud/Out.smali is not in the tree')
if sys.argv[1] == 'gpm':
    if not os.path.isfile(os.path.join(root, 'com/google/android/projection/sink/navigation/GpmNaviTBTManager.smali')):
        die('not an HKMC_GPM tree')
    gpm(root)
else:
    if not os.path.isfile(os.path.join(root, 'com/daudio/app/dipo/e/u.smali')):
        die('not an HKMC_DiPO tree')
    dipo(root)
