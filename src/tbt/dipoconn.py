#!/usr/bin/env python3
"""jmk-autoplay-hud (AGPL-3.0, as this package). DiPO connection and audio-transition hooks.

    src/tbt/dipoconn.py <smali tree of an HKMC_DiPO bridge build that already holds com/jmk/hud/DipoConn>

Hooks four behaviors in HKMC_DiPO.bridge, each guarded by an off-switch (<= 31B) in DipoConn:
  1. LeafiaProjectionOwner.disconnect: 0x11 (NOT_INITIALIZED) 1-shot STOP_DIPO (0x1c) fallback (3s deadline)
  2. Bridge / Bridge$2 / TxListener: comp=4 late disconnected(4) guard, idempotent BT_DETACHED, connected(4) restore
  3. DipoService.cv / cw / bP: bypass resetUSB() while wireless CarPlay is active (wired sUsb=true unchanged)
  4. DipoService.k(Z) / bM() + e/b helpers: MainAudio=2 unborrowMainAudioAll + changeModeUntakeMainAudio + explicit Play

Each anchor must match exactly once; otherwise nothing is written and exit status is 1.
"""
import os
import re
import sys


def die(msg):
    sys.exit('dipoconn: ' + msg)


def sub_once(text, pattern, repl, desc, flags=0):
    rx = re.compile(pattern, flags)
    hits = rx.findall(text)
    if len(hits) != 1:
        die('%s: expected 1 match, got %d' % (desc, len(hits)))
    return rx.sub(repl, text, count=1)


def main():
    if len(sys.argv) != 2:
        die('usage: dipoconn.py <smali tree>')
    root = sys.argv[1]
    if not os.path.isfile(os.path.join(root, 'com/jmk/hud/DipoConn.smali')):
        die('com/jmk/hud/DipoConn.smali is not in the tree')

    paths = {
        'eb': os.path.join(root, 'com/daudio/app/dipo/e/b.smali'),
        'dipo': os.path.join(root, 'com/daudio/app/dipo/service/DipoService.smali'),
        'owner': os.path.join(root, 'com/ev6/cpwl/LeafiaProjectionOwner.smali'),
        'bridge': os.path.join(root, 'com/ev6/cpwl/Bridge.smali'),
        'bridge2': os.path.join(root, 'com/ev6/cpwl/Bridge$2.smali'),
        'tx': os.path.join(root, 'com/ev6/cpwl/TxListener.smali'),
    }
    for k, p in paths.items():
        if not os.path.isfile(p):
            die('missing %s' % os.path.relpath(p, root))

    txts = {k: open(p, encoding='utf-8').read() for k, p in paths.items()}
    if 'Lcom/jmk/hud/DipoConn;' in txts['bridge']:
        die('already applied')

    # ------------------------------------------------------------------ 1. com/daudio/app/dipo/e/b.smali
    eb = txts['eb']
    # Verify stock anchors exist
    if '.method public final x()V' not in eb:
        die('e/b.x()V (unborrowMainAudioAll) not found')
    if '.field private al:Lcom/daudio/app/dipo/telechips/CarPlayService;' not in eb:
        die('e/b.al (CarPlayService) not found')
    eb_add = (
        '\n.method public jmkReleaseMainAudio()V\n'
        '    .registers 2\n\n'
        '    invoke-virtual {p0}, Lcom/daudio/app/dipo/e/b;->x()V\n\n'
        '    iget-object v0, p0, Lcom/daudio/app/dipo/e/b;->al:Lcom/daudio/app/dipo/telechips/CarPlayService;\n\n'
        '    if-nez v0, :cond_a\n\n'
        '    sget-object v0, Lcom/ev6/cpwl/Bridge;->sCp:Lcom/daudio/app/dipo/telechips/CarPlayService;\n\n'
        '    :cond_a\n'
        '    if-eqz v0, :cond_f\n\n'
        '    invoke-virtual {v0}, Lcom/daudio/app/dipo/telechips/CarPlayService;->changeModeUntakeMainAudio()V\n\n'
        '    :cond_f\n'
        '    return-void\n'
        '.end method\n\n'
        '.method public jmkSendPlay()V\n'
        '    .registers 3\n\n'
        '    sget-object v0, Lcom/daudio/app/dipo/telechips/CarPlayConsumer;->Play:Lcom/daudio/app/dipo/telechips/CarPlayConsumer;\n\n'
        '    const/4 v1, 0x1\n\n'
        '    invoke-virtual {p0, v0, v1}, Lcom/daudio/app/dipo/e/b;->a(Lcom/daudio/app/dipo/telechips/CarPlayConsumer;Z)V\n\n'
        '    const/4 v1, 0x0\n\n'
        '    invoke-virtual {p0, v0, v1}, Lcom/daudio/app/dipo/e/b;->a(Lcom/daudio/app/dipo/telechips/CarPlayConsumer;Z)V\n\n'
        '    return-void\n'
        '.end method\n'
    )
    eb = eb.rstrip('\n') + '\n' + eb_add

    # ------------------------------------------------------------------ 2. com/daudio/app/dipo/service/DipoService.smali
    dipo = txts['dipo']
    ur_hook = (
        '\n    invoke-static {}, Lcom/ev6/cpwl/Bridge;->bypassResetUsb()Z\n\n'
        '    move-result v0\n\n'
        '    if-eqz v0, :cond_jmk_ur\n\n'
        '    return-void\n\n'
        '    :cond_jmk_ur\n'
    )
    dipo = sub_once(
        dipo,
        r'(\.method static synthetic bP\(Lcom/daudio/app/dipo/service/DipoService;\)V\n    \.registers \d+\n)',
        lambda m: m.group(1) + ur_hook,
        'DipoService.bP(DipoService)',
    )
    dipo = sub_once(
        dipo,
        r'(\.method private cv\(\)V\n    \.registers \d+\n)',
        lambda m: m.group(1) + ur_hook,
        'DipoService.cv()',
    )
    dipo = sub_once(
        dipo,
        r'(\.method private cw\(\)V\n    \.registers \d+\n)',
        lambda m: m.group(1) + ur_hook,
        'DipoService.cw()',
    )
    # Hook k(Z)V (play(boolean))
    dipo = sub_once(
        dipo,
        r'(\.method public final k\(Z\)V\n    \.registers 5\n\n'
        r'    sget-object v0, Lcom/daudio/app/dipo/service/DipoService;->LOG_TAG:Ljava/lang/String;\n\n'
        r'    const-string v1, "play\(\) "\n\n'
        r'    invoke-static \{v0, v1\}, Lcom/daudio/app/dipo/a/a;->d\(Ljava/lang/String;Ljava/lang/String;\)V\n\n)'
        r'(    if-eqz p1, :cond_63\n)',
        lambda m: m.group(1)
        + '    invoke-direct {p0, p1}, Lcom/daudio/app/dipo/service/DipoService;->jmkAudioPlay(Z)Z\n\n'
        + '    move-result v0\n\n'
        + '    if-eqz v0, :cond_jmk_au\n\n'
        + '    goto :goto_2c\n\n'
        + '    :cond_jmk_au\n'
        + m.group(2),
        'DipoService.k(Z)V',
    )
    # Hook bM()V (play_Mode_Check)
    dipo = sub_once(
        dipo,
        r'(\.method public final bM\(\)V\n    \.registers 4\n\n'
        r'    sget-object v0, Lcom/daudio/app/dipo/service/DipoService;->LOG_TAG:Ljava/lang/String;\n\n'
        r'    const-string v1, "play_Mode_Check\(\) "\n\n'
        r'    invoke-static \{v0, v1\}, Lcom/daudio/app/dipo/a/a;->d\(Ljava/lang/String;Ljava/lang/String;\)V\n\n'
        r'    invoke-direct \{p0\}, Lcom/daudio/app/dipo/service/DipoService;->gf\(\)I\n\n'
        r'    move-result v0\n\n'
        r'    const/16 v1, 0x73\n\n'
        r'    if-ne v0, v1, :cond_23\n\n'
        r'    iget-object v0, p0, Lcom/daudio/app/dipo/service/DipoService;->fH:Lcom/daudio/app/dipo/e/b;\n\n'
        r'    if-eqz v0, :cond_23\n\n)'
        r'(    iget-object v0, p0, Lcom/daudio/app/dipo/service/DipoService;->fH:Lcom/daudio/app/dipo/e/b;\n)',
        lambda m: m.group(1)
        + '    invoke-direct {p0}, Lcom/daudio/app/dipo/service/DipoService;->jmkAudioModeCheck()V\n\n'
        + m.group(2),
        'DipoService.bM()V',
    )
    dipo_add = (
        '\n.method public static jmkStopDipo()Z\n'
        '    .registers 4\n\n'
        '    invoke-static {}, Lcom/daudio/app/dipo/service/DipoService;->bC()Lcom/daudio/app/dipo/service/DipoService;\n\n'
        '    move-result-object v0\n\n'
        '    if-nez v0, :cond_8\n\n'
        '    const/4 v0, 0x0\n\n'
        '    return v0\n\n'
        '    :cond_8\n'
        '    const/16 v1, 0x1c\n\n'
        '    const-wide/16 v2, 0x0\n\n'
        '    invoke-virtual {v0, v1, v2, v3}, Lcom/daudio/app/dipo/service/DipoService;->b(IJ)V\n\n'
        '    const/4 v0, 0x1\n\n'
        '    return v0\n'
        '.end method\n\n'
        '.method private jmkAudioPlay(Z)Z\n'
        '    .registers 8\n\n'
        '    const/4 v0, 0x0\n\n'
        '    iget-object v1, p0, Lcom/daudio/app/dipo/service/DipoService;->fH:Lcom/daudio/app/dipo/e/b;\n\n'
        '    if-nez v1, :cond_6\n\n'
        '    return v0\n\n'
        '    :cond_6\n'
        '    invoke-virtual {p0}, Lcom/daudio/app/dipo/service/DipoService;->fM()Lcom/daudio/app/dipo/service/i;\n\n'
        '    move-result-object v2\n\n'
        '    if-nez v2, :cond_d\n\n'
        '    return v0\n\n'
        '    :cond_d\n'
        '    invoke-virtual {v2}, Lcom/daudio/app/dipo/service/i;->getMainAudio()I\n\n'
        '    move-result v2\n\n'
        '    iget-boolean v3, p0, Lcom/daudio/app/dipo/service/DipoService;->go:Z\n\n'
        '    invoke-virtual {p0}, Lcom/daudio/app/dipo/service/DipoService;->ew()Z\n\n'
        '    move-result v4\n\n'
        '    invoke-virtual {p0}, Lcom/daudio/app/dipo/service/DipoService;->co()Z\n\n'
        '    move-result v5\n\n'
        '    invoke-static {p1, v2, v3, v4, v5}, Lcom/jmk/hud/DipoConn;->audioPlay(ZIZZZ)I\n\n'
        '    move-result v2\n\n'
        '    and-int/lit8 v3, v2, 0x1\n\n'
        '    if-eqz v3, :cond_26\n\n'
        '    invoke-virtual {v1}, Lcom/daudio/app/dipo/e/b;->jmkReleaseMainAudio()V\n\n'
        '    :cond_26\n'
        '    and-int/lit8 v3, v2, 0x2\n\n'
        '    if-eqz v3, :cond_2d\n\n'
        '    invoke-virtual {v1}, Lcom/daudio/app/dipo/e/b;->jmkSendPlay()V\n\n'
        '    :cond_2d\n'
        '    and-int/lit8 v2, v2, 0x4\n\n'
        '    if-eqz v2, :cond_32\n\n'
        '    const/4 v0, 0x1\n\n'
        '    :cond_32\n'
        '    return v0\n'
        '.end method\n\n'
        '.method private jmkAudioModeCheck()V\n'
        '    .registers 5\n\n'
        '    iget-object v0, p0, Lcom/daudio/app/dipo/service/DipoService;->fH:Lcom/daudio/app/dipo/e/b;\n\n'
        '    if-nez v0, :cond_5\n\n'
        '    return-void\n\n'
        '    :cond_5\n'
        '    invoke-virtual {p0}, Lcom/daudio/app/dipo/service/DipoService;->fM()Lcom/daudio/app/dipo/service/i;\n\n'
        '    move-result-object v1\n\n'
        '    if-nez v1, :cond_c\n\n'
        '    return-void\n\n'
        '    :cond_c\n'
        '    invoke-virtual {v1}, Lcom/daudio/app/dipo/service/i;->getMainAudio()I\n\n'
        '    move-result v1\n\n'
        '    invoke-virtual {p0}, Lcom/daudio/app/dipo/service/DipoService;->ew()Z\n\n'
        '    move-result v2\n\n'
        '    invoke-virtual {p0}, Lcom/daudio/app/dipo/service/DipoService;->co()Z\n\n'
        '    move-result v3\n\n'
        '    invoke-static {v1, v2, v3}, Lcom/jmk/hud/DipoConn;->audioModeCheck(IZZ)I\n\n'
        '    move-result v1\n\n'
        '    and-int/lit8 v1, v1, 0x1\n\n'
        '    if-eqz v1, :cond_23\n\n'
        '    invoke-virtual {v0}, Lcom/daudio/app/dipo/e/b;->jmkReleaseMainAudio()V\n\n'
        '    :cond_23\n'
        '    return-void\n'
        '.end method\n'
    )
    dipo = dipo.rstrip('\n') + '\n' + dipo_add

    # ------------------------------------------------------------------ 3. LeafiaProjectionOwner.smali
    own = txts['owner']
    # Hook disconnect(J, Peer) non-OK branch
    own = sub_once(
        own,
        r'(    sget-object v0, Lcom/daudio/app/dipo/telechips/CarPlayReturn;->OK:Lcom/daudio/app/dipo/telechips/CarPlayReturn;\n\n'
        r'    if-eq p3, v0, :cond_74\n\n)'
        r'(    monitor-enter p0\n\n'
        r'    :try_start_62\n)',
        lambda m: m.group(1)
        + '    if-eqz p3, :cond_jmk_rc_m1\n\n'
        + '    invoke-virtual {p3}, Lcom/daudio/app/dipo/telechips/CarPlayReturn;->getValue()I\n\n'
        + '    move-result v0\n\n'
        + '    goto :goto_jmk_rc\n\n'
        + '    :cond_jmk_rc_m1\n'
        + '    const/4 v0, -0x1\n\n'
        + '    :goto_jmk_rc\n'
        + '    iget-object v1, p0, Lcom/ev6/cpwl/LeafiaProjectionOwner;->worker:Landroid/os/Handler;\n\n'
        + '    invoke-static {p1, p2, v0, v1, p0}, Lcom/jmk/hud/DipoConn;->onDisconnectError(JILandroid/os/Handler;Ljava/lang/Object;)Z\n\n'
        + '    move-result v0\n\n'
        + '    if-eqz v0, :cond_jmk_fb_off\n\n'
        + '    return-void\n\n'
        + '    :cond_jmk_fb_off\n'
        + m.group(2),
        'LeafiaProjectionOwner.disconnect',
    )
    # Hook finalized (wireless p1==1, !closing)
    own = sub_once(
        own,
        r'(    iput-object v1, p0, Lcom/ev6/cpwl/LeafiaProjectionOwner;->queueToken:Ljava/lang/Object;\n\n'
        r'    monitor-exit p0\n'
        r'    :try_end_2a\n'
        r'    \.catchall \{:try_start_e \.\. :try_end_2a\} :catchall_2e\n\n)'
        r'(    invoke-virtual \{p0, p1, v0\}, Lcom/ev6/cpwl/LeafiaProjectionOwner;->post\(ILcom/ev6/cpwl/LeafiaProjectionOwner\$Peer;\)V\n)',
        lambda m: m.group(1)
        + '    invoke-static {}, Lcom/jmk/hud/DipoConn;->onDisconnectFinalized()V\n\n'
        + m.group(2),
        'LeafiaProjectionOwner.finalized',
    )
    # Hook started / created / stop to reset fallback state
    own = sub_once(
        own,
        r'(\.method public static started\(Lcom/daudio/app/dipo/telechips/CarPlayService;I\)V\n    \.registers 5\n\n'
        r'    invoke-static \{p1\}, Lcom/jmk/hud/BtKeep;->start\(I\)V\n)',
        lambda m: m.group(1) + '\n    invoke-static {}, Lcom/jmk/hud/DipoConn;->onDisconnectReset()V\n',
        'LeafiaProjectionOwner.started',
    )
    own = sub_once(
        own,
        r'(\.method public static created\(Lcom/daudio/app/dipo/telechips/CarPlayService;\)V\n    \.registers \d+\n)',
        lambda m: m.group(1) + '\n    invoke-static {}, Lcom/jmk/hud/DipoConn;->onDisconnectReset()V\n',
        'LeafiaProjectionOwner.created',
    )
    own = sub_once(
        own,
        r'(\.method stop\(\)V\n    \.registers 5\n)',
        lambda m: m.group(1) + '\n    invoke-static {}, Lcom/jmk/hud/DipoConn;->onDisconnectReset()V\n',
        'LeafiaProjectionOwner.stop',
    )
    own_add = (
        '\n.method public jmkClearDisconnect(J)V\n'
        '    .registers 4\n\n'
        '    monitor-enter p0\n\n'
        '    :try_start_1\n'
        '    invoke-virtual {p0, p1, p2}, Lcom/ev6/cpwl/LeafiaProjectionOwner;->validLocked(J)Z\n\n'
        '    move-result v0\n\n'
        '    if-eqz v0, :cond_10\n\n'
        '    iget-boolean v0, p0, Lcom/ev6/cpwl/LeafiaProjectionOwner;->nativeFinalized:Z\n\n'
        '    if-nez v0, :cond_10\n\n'
        '    const/4 v0, 0x0\n\n'
        '    iput-boolean v0, p0, Lcom/ev6/cpwl/LeafiaProjectionOwner;->disconnectRequested:Z\n\n'
        '    :cond_10\n'
        '    monitor-exit p0\n\n'
        '    return-void\n\n'
        '    :catchall_12\n'
        '    move-exception v0\n\n'
        '    monitor-exit p0\n'
        '    :try_end_14\n'
        '    .catchall {:try_start_1 .. :try_end_14} :catchall_12\n\n'
        '    throw v0\n'
        '.end method\n'
    )
    own = own.rstrip('\n') + '\n' + own_add

    # ------------------------------------------------------------------ 4. Bridge.smali
    br = txts['bridge']
    L = r'(?:\n+    \.line \d+\n|\n+)'
    # onSppUp: notify DipoConn.onSppAttachStart(p0) right after sSession = true
    br = sub_once(
        br,
        r'(    const/4 v0, 0x1\n\n    sput-boolean v0, Lcom/ev6/cpwl/Bridge;->sSession:Z\n)',
        lambda m: m.group(1) + '\n    invoke-static {p0}, Lcom/jmk/hud/DipoConn;->onSppAttachStart(Ljava/lang/String;)I\n',
        'Bridge.onSppUp',
    )
    # onSppDown: wireless branch + idempotent detach branch
    br = sub_once(
        br,
        r'(    sput-boolean v1, Lcom/ev6/cpwl/Bridge;->sSession:Z' + L
        + r'    const-string v0, "bluetooth dropped during wireless CarPlay"\n)',
        lambda m: '    invoke-static {}, Lcom/jmk/hud/DipoConn;->onSppDownWireless()V\n\n' + m.group(1),
        'Bridge.onSppDown wireless',
    )
    br = sub_once(
        br,
        r'    sget-boolean v0, Lcom/ev6/cpwl/Bridge;->sSession:Z' + L
        + r'    if-eqz v0, :cond_b' + L
        + r'    sput-boolean v1, Lcom/ev6/cpwl/Bridge;->sSession:Z' + L
        + r'    invoke-static \{\}, Lcom/ev6/cpwl/Bridge;->sendDetach\(\)V\n',
        '    sget-boolean v0, Lcom/ev6/cpwl/Bridge;->sSession:Z\n\n'
        '    sput-boolean v1, Lcom/ev6/cpwl/Bridge;->sSession:Z\n\n'
        '    invoke-static {v0, p0}, Lcom/jmk/hud/DipoConn;->shouldSendDetachOnSppDown(ZLjava/lang/String;)Z\n\n'
        '    move-result v0\n\n'
        '    if-eqz v0, :cond_b\n\n'
        '    invoke-static {}, Lcom/ev6/cpwl/Bridge;->sendDetach()V\n',
        'Bridge.onSppDown detach',
    )
    # sendDetach: mark detach sent
    br = sub_once(
        br,
        r'(\.method static sendDetach\(\)V\n    \.registers 2\n)',
        lambda m: m.group(1) + '\n    invoke-static {}, Lcom/jmk/hud/DipoConn;->onDetachSent()V\n',
        'Bridge.sendDetach',
    )
    # onCpSessionFinalized: clear armed audio flag
    br = sub_once(
        br,
        r'(\.method public static onCpSessionFinalized\(I\)V\n    \.registers 5\n)',
        lambda m: m.group(1) + '\n    invoke-static {}, Lcom/jmk/hud/DipoConn;->onAudioSessionEnd()V\n',
        'Bridge.onCpSessionFinalized',
    )
    br_add = (
        '\n.method public static bypassResetUsb()Z\n'
        '    .registers 3\n\n'
        '    sget-boolean v0, Lcom/ev6/cpwl/Bridge;->sUsb:Z\n\n'
        '    sget-boolean v1, Lcom/ev6/cpwl/Bridge;->sCpWireless:Z\n\n'
        '    sget-boolean v2, Lcom/ev6/cpwl/Bridge;->sCpClient:Z\n\n'
        '    invoke-static {v0, v1, v2}, Lcom/jmk/hud/DipoConn;->shouldBypassResetUsb(ZZZ)Z\n\n'
        '    move-result v0\n\n'
        '    return v0\n'
        '.end method\n\n'
        '.method public static onComp4Connected(Ljava/lang/String;)V\n'
        '    .registers 9\n\n'
        '    :try_start_0\n'
        '    sget-object v0, Lcom/ev6/cpwl/Bridge;->sAddr:Ljava/lang/String;\n\n'
        '    if-nez v0, :cond_5\n\n'
        '    move-object v0, p0\n\n'
        '    :cond_5\n'
        '    const/4 v6, 0x0\n\n'
        '    sget-object v1, Lcom/ev6/cpwl/Bridge;->sBtcm:Lcom/broadcom/bt/hfdevice/hfbtcm/HfDeviceBTCMManager;\n\n'
        '    if-eqz v1, :cond_1c\n\n'
        '    if-eqz v0, :cond_1c\n\n'
        '    const/16 v2, 0x3a\n\n'
        '    invoke-virtual {v0, v2}, Ljava/lang/String;->indexOf(I)I\n\n'
        '    move-result v2\n\n'
        '    if-ltz v2, :cond_1c\n\n'
        '    :try_start_15\n'
        '    invoke-virtual {v1, v0}, Lcom/broadcom/bt/hfdevice/hfbtcm/HfDeviceBTCMManager;->IbtcmIsSppConnectedDevice(Ljava/lang/String;)Z\n\n'
        '    move-result v6\n'
        '    :try_end_19\n'
        '    .catch Ljava/lang/Throwable; {:try_start_15 .. :try_end_19} :catch_1a\n\n'
        '    goto :goto_1c\n\n'
        '    :catch_1a\n'
        '    const/4 v6, 0x0\n\n'
        '    :cond_1c\n'
        '    :goto_1c\n'
        '    sget-boolean v1, Lcom/ev6/cpwl/Bridge;->sSession:Z\n\n'
        '    sget-boolean v2, Lcom/ev6/cpwl/Bridge;->sUsb:Z\n\n'
        '    sget-boolean v3, Lcom/ev6/cpwl/Bridge;->sCpWireless:Z\n\n'
        '    sget-boolean v4, Lcom/ev6/cpwl/Bridge;->sCpClient:Z\n\n'
        '    invoke-static {}, Lcom/ev6/cpwl/Bridge;->enabled()Z\n\n'
        '    move-result v5\n\n'
        '    invoke-static/range {v0 .. v6}, Lcom/jmk/hud/DipoConn;->onComp4Connected(Ljava/lang/String;ZZZZZZ)Ljava/lang/String;\n\n'
        '    move-result-object v7\n\n'
        '    if-eqz v7, :cond_34\n\n'
        '    sput-object v7, Lcom/ev6/cpwl/Bridge;->sAddr:Ljava/lang/String;\n\n'
        '    const/4 v0, 0x1\n\n'
        '    sput-boolean v0, Lcom/ev6/cpwl/Bridge;->sSession:Z\n'
        '    :try_end_34\n'
        '    .catch Ljava/lang/Throwable; {:try_start_0 .. :try_end_34} :catch_35\n\n'
        '    :cond_34\n'
        '    :goto_34\n'
        '    return-void\n\n'
        '    :catch_35\n'
        '    move-exception v0\n\n'
        '    const-string v1, "EV6CPWL"\n\n'
        '    const-string v2, "onComp4Connected"\n\n'
        '    invoke-static {v1, v2, v0}, Landroid/util/Log;->e(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I\n\n'
        '    goto :goto_34\n'
        '.end method\n'
    )
    br = br.rstrip('\n') + '\n' + br_add

    # ------------------------------------------------------------------ 5. Bridge$2.smali
    br2 = txts['bridge2']
    # allowQueued == 0 -> onBtAttachAborted(addr, false)
    br2 = sub_once(
        br2,
        r'(    invoke-static \{v0, v1, v2\}, Lcom/ev6/cpwl/LeafiaProjectionOwner;->allowQueued\(Ljava/lang/String;Ljava/lang/Object;I\)Z\n\n'
        r'    move-result v0\n\n'
        r'    if-nez v0, :cond_c\n\n)'
        r'(    return-void\n)',
        lambda m: m.group(1)
        + '    iget-object v0, p0, Lcom/ev6/cpwl/Bridge$2;->val$addr:Ljava/lang/String;\n\n'
        + '    const/4 v1, 0x0\n\n'
        + '    invoke-static {v0, v1}, Lcom/jmk/hud/DipoConn;->onBtAttachAborted(Ljava/lang/String;Z)V\n\n'
        + m.group(2),
        'Bridge$2.run allowQueued=0',
    )
    # context == null -> onBtAttachAborted(addr, true)
    br2 = sub_once(
        br2,
        r'(    const-string v1, "no context, cannot start session"\n\n'
        r'    invoke-static \{v0, v1\}, Landroid/util/Log;->e\(Ljava/lang/String;Ljava/lang/String;\)I' + L
        + r'    const/4 v0, 0x0\n\n'
        r'    sput-boolean v0, Lcom/ev6/cpwl/Bridge;->sSession:Z\n)',
        lambda m: m.group(1)
        + '\n    iget-object v0, p0, Lcom/ev6/cpwl/Bridge$2;->val$addr:Ljava/lang/String;\n\n'
        + '    const/4 v1, 0x1\n\n'
        + '    invoke-static {v0, v1}, Lcom/jmk/hud/DipoConn;->onBtAttachAborted(Ljava/lang/String;Z)V\n',
        'Bridge$2.run no-context',
    )
    # after sendBroadcast(BT_ATTACHED) -> onBtAttachSent(addr)
    br2 = sub_once(
        br2,
        r'(    invoke-virtual \{v0, v1\}, Landroid/content/Context;->sendBroadcast\(Landroid/content/Intent;\)V\n)',
        lambda m: m.group(1)
        + '\n    iget-object v0, p0, Lcom/ev6/cpwl/Bridge$2;->val$addr:Ljava/lang/String;\n\n'
        + '    invoke-static {v0}, Lcom/jmk/hud/DipoConn;->onBtAttachSent(Ljava/lang/String;)V\n',
        'Bridge$2.run sendBroadcast',
    )
    # catch -> onBtAttachAborted(addr, true)
    br2 = sub_once(
        br2,
        r'(    :catch_5d\n    move-exception v0' + L + r'    sput-boolean v4, Lcom/ev6/cpwl/Bridge;->sSession:Z\n)',
        lambda m: m.group(1)
        + '\n    iget-object v1, p0, Lcom/ev6/cpwl/Bridge$2;->val$addr:Ljava/lang/String;\n\n'
        + '    const/4 v2, 0x1\n\n'
        + '    invoke-static {v1, v2}, Lcom/jmk/hud/DipoConn;->onBtAttachAborted(Ljava/lang/String;Z)V\n',
        'Bridge$2.run catch',
    )

    # ------------------------------------------------------------------ 6. TxListener.smali
    tx = txts['tx']
    # connected(4, serial) -> Bridge.onComp4Connected(serial)
    tx = sub_once(
        tx,
        r'(    :cond_1e\n'
        r'    const/4 v0, 0x5\n\n'
        r'    if-ne p1, v0, :cond_1d' + L
        + r'    invoke-static \{\}, Lcom/ev6/cpwl/Bridge;->onCpClientConnected\(\)V\n\n'
        r'    goto :goto_1d\n)',
        '    :cond_1e\n'
        '    const/4 v0, 0x4\n\n'
        '    if-ne p1, v0, :cond_jmk_c5\n\n'
        '    invoke-static {p2}, Lcom/ev6/cpwl/Bridge;->onComp4Connected(Ljava/lang/String;)V\n\n'
        '    goto :goto_1d\n\n'
        '    :cond_jmk_c5\n'
        '    const/4 v0, 0x5\n\n'
        '    if-ne p1, v0, :cond_1d\n\n'
        '    invoke-static {}, Lcom/ev6/cpwl/Bridge;->onCpClientConnected()V\n\n'
        '    goto :goto_1d\n',
        'TxListener.connected',
    )
    # disconnected(4) -> DipoConn.shouldAcceptComp4Disconnect
    tx = sub_once(
        tx,
        r'    :cond_22\n'
        r'    const/4 v0, 0x4\n\n'
        r'    if-ne p1, v0, :cond_28' + L
        + r'    sput-boolean v3, Lcom/ev6/cpwl/Bridge;->sSession:Z\n\n'
        r'    goto :goto_21\n',
        '    :cond_22\n'
        '    const/4 v0, 0x4\n\n'
        '    if-ne p1, v0, :cond_28\n\n'
        '    sget-boolean v0, Lcom/ev6/cpwl/Bridge;->sSession:Z\n\n'
        '    sget-object v1, Lcom/ev6/cpwl/Bridge;->sAddr:Ljava/lang/String;\n\n'
        '    invoke-static {v0, v1}, Lcom/jmk/hud/DipoConn;->shouldAcceptComp4Disconnect(ZLjava/lang/String;)Z\n\n'
        '    move-result v0\n\n'
        '    if-eqz v0, :goto_21\n\n'
        '    sput-boolean v3, Lcom/ev6/cpwl/Bridge;->sSession:Z\n\n'
        '    goto :goto_21\n',
        'TxListener.disconnected',
    )

    out_map = {
        'eb': eb,
        'dipo': dipo,
        'owner': own,
        'bridge': br,
        'bridge2': br2,
        'tx': tx,
    }
    for k, content in out_map.items():
        open(paths[k], 'w', encoding='utf-8').write(content)
    print('dipoconn: all 6 classes hooked cleanly')


if __name__ == '__main__':
    main()
