#!/usr/bin/env python3
"""h41 final hook wiring for HKMC_GPM, HKMC_DiPO.bridge, and HKMC_DiPO.tbt.

Applies the cross-worker integration hooks (MainOwner, AaStopCleanup, HudF2Nul,
CpTurn, CpJunction, CpNavBridge) onto the already-merged Worker 1/2/4 packs,
verifies with linkcheck + smali + dex_access_check.py (--fw-all), repacks with
NEMESIS porter `pack --fp`, updates ours.txt / jmk.meta / jmk/*.ctx / packs/INDEX,
and verifies `porter device` on stock NEEV V039 and V040 samples.

0.7.1: the HUD switch (PROCESS-FLOWS 6w): PhoneGate + TbtClear are copied into all three packs and
wire_phone_gate_gpm / wire_phone_gate_dipo add the guards on every phone send our Java does not pass.
"""
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]
HUD = ROOT / 'apps/jmk-autoplay-hud'
PACKS = HUD / 'lp/package/tools/porter/packs'
MAIN_ROOT = Path(os.environ.get('JMK_MAIN_TREE', '.'))
SDK = Path(os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT') or os.path.expanduser('~/Library/Android/sdk'))
PLATFORM = SDK / 'platforms/android-19/android.jar'
D8 = SDK / 'build-tools/35.0.0/d8'
SMALI_JAR = MAIN_ROOT / 'tools/bin/smali-2.5.2.jar'
BAKSMALI_JAR = MAIN_ROOT / 'tools/bin/baksmali-2.5.2.jar'
LINKCHECK = HUD / 'src/tbt/linkcheck.py'
DEX_CHECK = ROOT / 'tools/jmk-autoplay-hud/dex_access_check.py'

sys.path.insert(0, str(ROOT / 'tools/jmk-autoplay-hud/porter'))
import common as c  # noqa: E402
import pack as pack_mod  # noqa: E402


def compile_java_to_smali(java_files, out_smali_dir):
    with tempfile.TemporaryDirectory(prefix='h41-jc-') as td:
        td = Path(td)
        cls = td / 'cls'
        cls.mkdir()
        com_clean = td / 'com_clean/com/jmk/hud'
        com_clean.mkdir(parents=True)
        for p in (HUD / 'src/tbt/com/jmk/hud').glob('*.java'):
            if p.name != 'Near.java':
                shutil.copy2(p, com_clean / p.name)
        sourcepath = ':'.join([
            str(HUD / 'src/tbt/bar'),
            str(HUD / 'src/tbt/turns'),
            str(td / 'com_clean'),
            str(HUD / 'src/callout'),
            str(HUD / 'test/stock-stub'),
            str(HUD / 'src/tbt/stubs'),
        ])
        cmd = [
            'javac', '-nowarn', '-encoding', 'UTF-8', '-source', '7', '-target', '7',
            '-Xlint:-options', '-bootclasspath', str(PLATFORM),
            '-sourcepath', sourcepath,
            '-d', str(cls),
        ] + [str(f) for f in java_files]
        subprocess.check_call(cmd)
        jar = td / 'in.jar'
        subprocess.check_call(['jar', 'cf', str(jar), '-C', str(cls), '.'])
        subprocess.check_call([
            str(D8), '--min-api', '19', '--release',
            '--lib', str(PLATFORM), '--output', str(td), str(jar),
        ])
        subprocess.check_call([
            'java', '-jar', str(BAKSMALI_JAR), 'd', '-a', '19',
            str(td / 'classes.dex'), '-o', str(out_smali_dir),
        ])


def replace_once(text, target, replacement, label):
    n = text.count(target)
    if n != 1:
        raise SystemExit(f'h41_wire: {label}: expected 1 match, got {n}')
    return text.replace(target, replacement, 1)


def copy_smali_classes(src_dir, dst_dir, prefixes):
    src_root = Path(src_dir) / 'com/jmk/hud'
    dst_root = Path(dst_dir) / 'com/jmk/hud'
    dst_root.mkdir(parents=True, exist_ok=True)
    for existing in list(dst_root.glob('*.smali')):
        stem = existing.stem
        if any(stem == pr or stem.startswith(pr + '$') for pr in prefixes):
            existing.unlink()
    copied = []
    for p in sorted(src_root.glob('*.smali')):
        stem = p.stem
        if any(stem == pr or stem.startswith(pr + '$') for pr in prefixes):
            shutil.copy2(p, dst_root / p.name)
            copied.append(p.name)
    return copied


# the client of the local JMK service (src/callout), in both DiPO packs: the classes edited since the base packs were made (test_class_lists.py pins the rest)
LINK_CLASSES = ('HookClient', 'android/LocalSockets')


def copy_link_classes(src_dir, dst_dir):
    """each of LINK_CLASSES with its inner classes takes the place of the pack's; a pack without it, or with other inner classes, stops the wiring"""
    for c in LINK_CLASSES:
        rel = Path('jmkhud/link') / c
        def both(root):
            d = Path(root) / rel.parent
            return {p.name: p for p in d.glob('*.smali') if p.stem == rel.name or p.stem.startswith(rel.name + '$')}
        new, old = both(src_dir), both(dst_dir)
        if not new or set(new) != set(old):
            raise SystemExit(f'h41_wire: jmkhud/link/{c}: the pack has {sorted(old)}, the source gives {sorted(new)}')
        for n in new:
            shutil.copy2(new[n], old[n])
    print(f'  DiPO copied link classes: {LINK_CLASSES}')


def ndz_to_dex(dz_path, dex_path):
    raw = Path(dz_path).read_bytes()
    assert raw[:4] == b'NDZ1', f'not NDZ1: {dz_path}'
    dex = zlib.decompress(raw[16:], -15)
    assert dex[:4] == b'dex\n', f'not dex: {dz_path}'
    Path(dex_path).write_bytes(dex)


# ---------------------------------------------------------------------------------------------- 0.7.1: the HUD switch (PhoneGate, PROCESS-FLOWS 6w)
# Every send of the phone's guidance that our Java does not pass gets an early way out when com.jmk.hud.PhoneGate says the switch is off. The main send of
# an update (GPM Out.aaGo, DiPO.bridge TurnsOut.cpFar: Java; DiPO.tbt: the hook below) asks off(), which also clears once; the others ask offNoClear().
# Each edit expects its lines once (exit otherwise) and is skipped when its label is already there (a pack wired before).
PG = 'Lcom/jmk/hud/PhoneGate;'
_REG = re.compile(r'    \.registers (\d+)\n')


def _param_regs(sig):
    """registers the parameters of a .method line take (this included)"""
    m = re.match(r'\.method ([a-z\- ]*?)[\w$<>]+\((.*?)\)', sig)
    if not m:
        raise SystemExit(f'h41_wire: cannot read {sig!r}')
    n = 0 if ' static ' in f' {m.group(1)} ' else 1
    for t in re.findall(r'\[*(?:L[^;]+;|[ZBSCIFJD])', m.group(2)):
        n += 2 if t in ('J', 'D') else 1
    return n


# one PhoneGate guard at a method's head, as pg_head puts it there (_ret, the destination one, the label one), with whatever label the assembler gave it
_PG_HEAD = re.compile(r'\n*    invoke-static \{[^}\n]*\}, Lcom/jmk/hud/PhoneGate;->\w+\([^)\n]*\)Z\n\n    move-result v0\n\n    if-eqz v0, :(\w+)\n\n'
                      r'(?:    (?!:)[^\n]*\n\n)*?    :\1\n')


def pg_head(text, sig, body, label):
    """body right after the .registers line of the one method <sig> (needs one local register: v0)"""
    if text.count(sig + '\n') != 1:
        raise SystemExit(f'h41_wire: {label}: expected the method once, got {text.count(sig + chr(10))}')
    i = text.find(sig + '\n')
    e = text.find('\n.end method', i)
    m = _REG.search(text, i)
    if not m or m.start() > e:
        raise SystemExit(f'h41_wire: {label}: no .registers line')
    if int(m.group(1)) - _param_regs(sig) < 1:
        raise SystemExit(f'h41_wire: {label}: no free local register')
    # (set h46) idempotent. A run starts from the pack the last run made, whose labels the assembler renamed (cond_jmk_pg_* -> cond_a ...),
    # so a marker label is never there again: before, every run put one more guard at the head (h45 GPM: two in five methods). Every PhoneGate guard already at
    # the head goes first (any label), then exactly one is put back.
    rest, n = text[m.end():], 0
    while True:
        g = _PG_HEAD.match(rest)
        if not g:
            break
        rest, n = rest[g.end():], n + 1
    return text[:m.end()] + '\n' + body + rest


def pg_body(text, sig):
    """(start, end) of the one method <sig>"""
    if text.count(sig + '\n') != 1:
        raise SystemExit(f'h41_wire: method {sig!r}: expected once, got {text.count(sig + chr(10))}')
    i = text.find(sig + '\n')
    return i, text.find('\n.end method', i)


def pg_sub(text, pattern, repl, label):
    """one regex replacement, exactly one match"""
    n = len(re.findall(pattern, text))
    if n != 1:
        raise SystemExit(f'h41_wire: {label}: expected 1 match, got {n}')
    return re.sub(pattern, repl, text, count=1)


def _skip(reg, cond):
    return (f'    invoke-static {{}}, {PG}->offNoClear()Z\n\n'
            f'    move-result {reg}\n\n'
            f'    if-nez {reg}, {cond}\n\n')


def _ret(reg, label, ret='return-void'):
    return (f'    invoke-static {{}}, {PG}->offNoClear()Z\n\n'
            f'    move-result {reg}\n\n'
            f'    if-eqz {reg}, :{label}\n\n'
            f'    {ret}\n\n'
            f'    :{label}\n')


def pg_label_guide(smali_dir, label):
    """Leafia's remaining-distance label of the phone roles ("aa" / "cp"): off = the label goes off (labelOff), no new value"""
    gf = Path(smali_dir) / 'com/leafia/kr/LeafiaGuide.smali'
    gs = gf.read_text(encoding='utf-8')
    # no marker check (the label never survives the assembler); pg_head is idempotent now
    gs = pg_head(gs, '.method static label(Lcom/leafia/kr/LeafiaGuide$Label;Ljava/lang/Object;ILjava/lang/String;)V',
                 f'    invoke-static {{p3}}, {PG}->offFor(Ljava/lang/String;)Z\n\n'
                 '    move-result v0\n\n'
                 '    if-eqz v0, :cond_jmk_pg_label\n\n'
                 '    invoke-static {p0, p1, p3}, Lcom/leafia/kr/LeafiaGuide;->labelOff(Lcom/leafia/kr/LeafiaGuide$Label;Ljava/lang/Object;Ljava/lang/String;)V\n\n'
                 '    return-void\n\n'
                 '    :cond_jmk_pg_label\n', label)
    gf.write_text(gs, encoding='utf-8')


def wire_phone_gate_gpm(smali_dir):
    f = Path(smali_dir) / 'com/google/android/projection/sink/navigation/GpmNaviTBTManager.smali'
    s = f.read_text(encoding='utf-8')
    M = 'Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;'
    if True:   # was "if 'cond_jmk_pg_lanes' not in s" (the label never survives the assembler); pg_head is idempotent now
        # G2 lanes (ev 0x22): no Leafia lane bookkeeping, no updateLaneInfo; mLaneKey stays (the clear set it to "": the next lane message after "on" sends)
        s = pg_head(s, '.method private sendLanes(Ljava/lang/String;)V', _ret('v0', 'cond_jmk_pg_lanes'), 'GPM sendLanes PhoneGate')
        # G3 the destination: not sent, and forgotten (mDestName null) so the first destination message after "on" goes out
        s = pg_head(s, '.method private sendDestName()V',
                    f'    invoke-static {{}}, {PG}->offNoClear()Z\n\n'
                    '    move-result v0\n\n'
                    '    if-eqz v0, :cond_jmk_pg_dest\n\n'
                    '    const/4 v0, 0x0\n\n'
                    f'    iput-object v0, p0, {M}->mDestName:Ljava/lang/String;\n\n'
                    '    return-void\n\n'
                    '    :cond_jmk_pg_dest\n', 'GPM sendDestName PhoneGate')
        # G4 the ahead list (updateTPTurnList)
        s = pg_head(s, '.method private sendClusterAhead(I)V', _ret('v0', 'cond_jmk_pg_ahead'), 'GPM sendClusterAhead PhoneGate')
        # G5 trip / remaining (updateTBTSubInfo; its unit tick is scheduled at its end, so the tick stops too and the next onTrip after "on" starts it)
        s = pg_head(s, '.method public updateTBTSubInfo()V', _ret('v0', 'cond_jmk_pg_sub'), 'GPM updateTBTSubInfo PhoneGate')
        # G6 the stock destination send of the handler (access$300)
        s = pg_head(s, '.method private updateTPFlexibleDestinationName(Ljava/lang/String;)V', _ret('v0', 'cond_jmk_pg_fdest'),
                    'GPM updateTPFlexibleDestinationName PhoneGate')
        f.write_text(s, encoding='utf-8')
    # G7 Leafia's rich lanes (LeafiaNavBridge.render -> send by reflection): neither sent nor recorded as sent
    bf = Path(smali_dir) / 'com/leafia/kr/LeafiaNavBridge.smali'
    bs = bf.read_text(encoding='utf-8')
    if 'PhoneGate;->offNoClear' not in bs:
        i, e = pg_body(bs, '.method static render(Ljava/lang/Object;Lcom/leafia/kr/LeafiaNav$Snapshot;J)Z')
        body = pg_sub(bs[i:e],
                      r'(    :cond_\w+\n)(    invoke-static \{v0, v1\}, Lcom/leafia/kr/LeafiaNavBridge;->send\(Ljava/lang/Object;\[B\)V\n\n'
                      r'    invoke-virtual \{v1\}, Ljava/lang/Object;->clone\(\)Ljava/lang/Object;\n\n'
                      r'    move-result-object v0\n\n'
                      r'    check-cast v0, \[B\n\n'
                      r'    iput-object v0, v6, Lcom/leafia/kr/LeafiaNavBridge\$Output;->sent:\[B\n\n'
                      r'    (:cond_\w+)\n)',
                      lambda m: m.group(1) + _skip('v3', m.group(3)) + m.group(2),
                      'GPM LeafiaNavBridge.render PhoneGate')
        bf.write_text(bs[:i] + body + bs[e:], encoding='utf-8')
    # G8 the remaining-distance label
    pg_label_guide(smali_dir, 'GPM LeafiaGuide.label PhoneGate')


U = 'Lcom/daudio/app/dipo/e/u;'
AK = f'    iget-object v0, p0, {U}->Ak:Lcom/hkmc/cluster/NavigationCluster;\n\n'


def wire_phone_gate_dipo(smali_dir, tbt):
    """DiPO.bridge (tbt=False; the frame is TurnsOut.cpFar's) and DiPO.tbt (tbt=True; the frame gets the off() hook here)"""
    uf = Path(smali_dir) / 'com/daudio/app/dipo/e/u.smali'
    us = uf.read_text(encoding='utf-8')
    if 'PhoneGate;->' in us:
        return
    i, e = pg_body(us, '.method private declared-synchronized a(Ljava/lang/Integer;Ljava/lang/Object;)V')
    body = us[i:e]
    # D2 the destination (route state 6) and D3 the road name: skipped
    body = pg_sub(body,
                  re.escape(AK) + r'    if-eqz v0, (:cond_\w+)\n\n' + re.escape(AK) +
                  r'    invoke-virtual \{v0, v1\}, Lcom/hkmc/cluster/NavigationCluster;->updateTPFlexibleDestinationName\(',
                  lambda m: _skip('v0', m.group(1)) + m.group(0), 'DiPO u.a destination PhoneGate')
    body = pg_sub(body,
                  re.escape(AK) + r'    invoke-virtual \{v0, v2\}, Lcom/hkmc/cluster/NavigationCluster;->updateTPCrossroadName\(Lcom/hkmc/cluster/NavigationCluster\$CrossroadName;\)V\n\n'
                  r'    (:cond_\w+)\n',
                  lambda m: _skip('v0', m.group(1)) + m.group(0), 'DiPO u.a road name PhoneGate')
    if tbt:
        # T1 the frame and every send after it (updateTBTInfo, sendHud, sendHudDist, sendTrip, sendAhead): off() drops them and clears once
        body = pg_sub(body,
                      r'(    :cond_\w+\n)(' + re.escape(AK) + r'    if-eqz v0, (:cond_\w+)\n\n    if-eqz v1, \3\n)',
                      lambda m: m.group(1) + f'    invoke-static {{}}, {PG}->off()Z\n\n    move-result v0\n\n    if-nez v0, {m.group(3)}\n\n' + m.group(2),
                      'DiPO.tbt u.a frame PhoneGate.off')
    us = us[:i] + body + us[e:]
    # D4 the lanes: the decode keeps its state (RawLanes / CpNavBridge on the bridge build), the Leafia lane bookkeeping and updateLaneInfo are skipped
    i, e = pg_body(us, '.method public static applyLanes(Ljava/lang/Object;)V')
    send = (r'    invoke-virtual \{v0, v2\}, Lcom/hkmc/cluster/NavigationCluster;->updateLaneInfo\(\[B\)V\n' if tbt else
            r'    invoke-static \{v2, v10, v11, v12, v13\}, Lcom/leafia/kr/LeafiaLane;->cp\(')
    body = pg_sub(us[i:e], r'(    (:cond_\w+)\n)(' + send + ')',
                  lambda m: m.group(1) + _ret('v1', 'cond_jmk_pg_lanes') + m.group(3), 'DiPO applyLanes PhoneGate')
    us = us[:i] + body + us[e:]
    uf.write_text(us, encoding='utf-8')
    if not tbt:
        pg_label_guide(smali_dir, 'DiPO LeafiaGuide.label PhoneGate')


# ---------------------------------------------------------------------------------------------- the reconnect guard (AaReady, PROCESS-FLOWS 6z.1)
AA_READY = 'Lcom/jmk/hud/AaReady;->unanswered(Ljava/lang/Object;Ljava/lang/String;)Z'
_AA_WE = 'Lcom/google/android/projection/protocol/WirelessExplorer;'


def wire_aa_ready(smali_dir):
    """WirelessExplorer.connectWireless (head) and handleStartRequest (after its own ready check): a phone that has not answered the version request yet is left alone.
    Both stock methods must be there once, else the wiring stops; a method that asks AaReady already stays as it is (the assembler renames labels, so the call is the mark)."""
    f = Path(smali_dir) / 'com/google/android/projection/protocol/WirelessExplorer.smali'
    s = f.read_text(encoding='utf-8')
    sig = '.method public connectWireless(Ljava/lang/String;)V'
    i, e = pg_body(s, sig)
    if AA_READY not in s[i:e]:
        s = pg_head(s, sig,
                    f'    invoke-static {{p0, p1}}, {AA_READY}\n\n'
                    '    move-result v0\n\n'
                    '    if-eqz v0, :cond_jmk_aaready\n\n'
                    '    return-void\n\n'
                    '    :cond_jmk_aaready\n', 'GPM connectWireless AaReady')
    i, e = pg_body(s, '.method private handleStartRequest(Ljava/lang/String;)V')
    body = s[i:e]
    if AA_READY not in body:
        body = pg_sub(body,
                      r'(    invoke-virtual \{p0, p1\}, ' + re.escape(_AA_WE + '->isReadyWirelessConnect(Ljava/lang/String;)Z') + r'\n\n'
                      r'    move-result v0\n\n(?:    \.line \d+\n)?    if-eqz v0, (:\w+)\n)',
                      lambda m: m.group(1) + f'\n    invoke-static {{p0, p1}}, {AA_READY}\n\n    move-result v0\n\n    if-nez v0, {m.group(2)}\n',
                      'GPM handleStartRequest AaReady')
        s = s[:i] + body + s[e:]
    f.write_text(s, encoding='utf-8')


def wire_gpm(smali_dir, new_smali_dir):
    copied = copy_smali_classes(new_smali_dir, smali_dir, (
        'MainOwner', 'AaStopCleanup', 'HudF2Nul', 'Out', 'Turns', 'Near', 'CpDist', 'Release', 'AaProto',
        'TurnsOut', 'Word', 'Facility',   # h44 (HUD 0.7.1): near pair / ring switches, toll / rest area pictures, the long name
        'HudList',   # h44 (HUD 0.7.1): the 0xF2 keepalive (opt-in hud_f2ka); before 0.7.1 HudList was not copied (its 0.3.21 class came with the older sets)
        'PhoneGate', 'TbtClear',          # 0.7.1: the HUD switch (6w)
        'LaneStale',   # 0.7.1 late: LaneStale.u() for Release's clear
        'CpJunction',  # 0.7.1 (hud_aape14): TurnsOut.aaJunction uses the CarPlay PE14 rule on Android Auto
        'SlanesNext',  # 0.8.0 6y.4: the turn now and the next for StockLanes' recommended lane (GPM only)
        'AaReady',     # 6z.1: the reconnect guard (GPM only)
        'AaNavLive',   # GitHub #74: opt-in mNavLive promotion for pre-started AA navigation (GPM only)
        'Alive', 'Bar', 'BarOut',   # hud_ev (6z.6): the process of a record or a bar; Bar and BarOut came with the older sets
        'PhoneKey', 'Trig',   # 0.8.5 (audit D-09, D-08): both came with the older sets and no wire compiled them: an edit of theirs reached no car
        'TextLog',     # 0.8.5: the text compare's false diff lines; as Trig
        'TurnWait', 'FrameWait',   # 0.8.5 (6z.7): the owners of the two waits; Out and Near name them in both packs
        'EffectCheck',   # porter redesign 4.9: report-only guidance effect telemetry (hud_effcheck)
    ))
    print(f'  GPM copied smali: {copied}')
    wire_aa_ready(smali_dir)
    f = Path(smali_dir) / 'com/google/android/projection/sink/navigation/GpmNaviTBTManager.smali'
    s = f.read_text(encoding='utf-8')

    # 1. clearHudExtras: guard cluster writes with MainOwner.canClear(ROLE_AA=1)
    if 'MainOwner;->canClear(I)Z' not in s:
        s = replace_once(
            s,
            '    iput-object v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mLaneKey:Ljava/lang/String;\n\n'
            '    iget-object v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mClusterService:Lcom/hkmc/cluster/NavigationCluster;',
            '    iput-object v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mLaneKey:Ljava/lang/String;\n\n'
            '    const/4 v0, 0x1\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/MainOwner;->canClear(I)Z\n\n'
            '    move-result v0\n\n'
            '    if-nez v0, :cond_jmk_mo_ce\n\n'
            '    return-void\n\n'
            '    :cond_jmk_mo_ce\n'
            '    iget-object v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mClusterService:Lcom/hkmc/cluster/NavigationCluster;',
            'GPM clearHudExtras canClear',
        )

        # 2. releaseGuidance: canClear before cluster writes
        s = replace_once(
            s,
            '    invoke-static {}, Lcom/jmk/hud/BarOut;->end()V\n\n'
            '    iget-object v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mClusterService:Lcom/hkmc/cluster/NavigationCluster;',
            '    invoke-static {}, Lcom/jmk/hud/BarOut;->end()V\n\n'
            '    const/4 v0, 0x1\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/MainOwner;->canClear(I)Z\n\n'
            '    move-result v0\n\n'
            '    if-nez v0, :cond_jmk_mo_rel\n\n'
            '    return-void\n\n'
            '    :cond_jmk_mo_rel\n'
            '    iget-object v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mClusterService:Lcom/hkmc/cluster/NavigationCluster;',
            'GPM releaseGuidance canClear',
        )

        # 3. sendHudBlank: guard cluster blank with MainOwner.canClear(1)
        s = replace_once(
            s,
            '    iput-object v1, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mHudRoad:Ljava/lang/String;\n\n'
            '    iget-object v1, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mClusterService:Lcom/hkmc/cluster/NavigationCluster;',
            '    iput-object v1, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mHudRoad:Ljava/lang/String;\n\n'
            '    const/4 v0, 0x1\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/MainOwner;->canClear(I)Z\n\n'
            '    move-result v0\n\n'
            '    if-nez v0, :cond_jmk_mo_hb\n\n'
            '    return-void\n\n'
            '    :cond_jmk_mo_hb\n'
            '    iget-object v1, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mClusterService:Lcom/hkmc/cluster/NavigationCluster;',
            'GPM sendHudBlank canClear',
        )

    if 'AaStopCleanup;->onNormalInactive' not in s:
        s = replace_once(
            s,
            '    invoke-direct {p0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->sendHudBlank()V\n\n'
            '    :cond_33',
            '    invoke-direct {p0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->sendHudBlank()V\n\n'
            '    const/4 v0, 0x1\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/MainOwner;->commitCleared(I)Lcom/jmk/hud/MainOwner$Receipt;\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/AaStopCleanup;->onNormalInactive(Ljava/lang/Object;)V\n\n'
            '    :cond_33',
            'GPM releaseGuidance commitCleared',
        )

    # 4. sendHudList: optional trailing NUL 00 00 via HudF2Nul.padFrame (default OFF)
    if 'HudF2Nul;->padFrame' not in s:
        s = replace_once(
            s,
            '    invoke-static {v3}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n'
            '    invoke-virtual {v0, v7}, Lcom/hkmc/cluster/NavigationCluster;->updateTPTurnListNew([B)V',
            '    invoke-static {v3}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n'
            '    invoke-static {v7}, Lcom/jmk/hud/HudF2Nul;->padFrame([B)[B\n\n'
            '    move-result-object v7\n\n'
            '    invoke-virtual {v0, v7}, Lcom/hkmc/cluster/NavigationCluster;->updateTPTurnListNew([B)V',
            'GPM sendHudList HudF2Nul',
        )

    # 5. updateTBTInfo: commitSent(ROLE_AA=1) + AaStopCleanup.onGuidanceActive(this)
    if 'AaStopCleanup;->onGuidanceActive' not in s:
        s = replace_once(
            s,
            '    invoke-static {v0}, Lcom/jmk/hud/Release;->seen(Ljava/lang/Object;)V\n\n'
            '    invoke-virtual/range {v0 .. v9}, Lcom/hkmc/cluster/NavigationCluster;->updateTBTInfo(IIFFIIIII)V\n\n'
            '    invoke-direct {p0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->sendHudList()V',
            '    invoke-static {v0}, Lcom/jmk/hud/Release;->seen(Ljava/lang/Object;)V\n\n'
            '    invoke-virtual/range {v0 .. v9}, Lcom/hkmc/cluster/NavigationCluster;->updateTBTInfo(IIFFIIIII)V\n\n'
            '    const/4 v5, 0x1\n\n'
            '    invoke-static {v5}, Lcom/jmk/hud/MainOwner;->commitSent(I)Lcom/jmk/hud/MainOwner$Receipt;\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/AaStopCleanup;->onGuidanceActive(Ljava/lang/Object;)V\n\n'
            '    invoke-direct {p0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->sendHudList()V',
            'GPM updateTBTInfo commitSent',
        )

    # 6. stop(): AaStopCleanup silent-disconnect cleanup
    if 'AaStopCleanup;->shouldInvokeInactive' not in s:
        s = replace_once(
            s,
            '    invoke-static {p0}, Lcom/jmk/hud/AaEnd;->stop(Ljava/lang/Object;)V\n\n'
            '    const/4 v0, 0x0\n\n'
            '    invoke-virtual {p0, v0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->updateOperationStatus(Z)V',
            '    invoke-static {p0}, Lcom/jmk/hud/AaEnd;->stop(Ljava/lang/Object;)V\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/AaStopCleanup;->isManagerLive(Ljava/lang/Object;)Z\n\n'
            '    move-result v0\n\n'
            '    invoke-static {p0, v0}, Lcom/jmk/hud/AaStopCleanup;->shouldInvokeInactive(Ljava/lang/Object;Z)Z\n\n'
            '    move-result v0\n\n'
            '    if-eqz v0, :cond_jmk_aastop\n\n'
            '    const/4 v0, 0x2\n\n'
            '    invoke-virtual {p0, v0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->onStatus(I)V\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/AaStopCleanup;->afterInactive(Ljava/lang/Object;)V\n\n'
            '    :cond_jmk_aastop\n'
            '    const/4 v0, 0x0\n\n'
            '    invoke-virtual {p0, v0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->updateOperationStatus(Z)V',
            'GPM stop AaStopCleanup',
        )

    # 5b. updateTBTInfo: Release.seenAa(this) in front of Release.seen(cluster): the manager whose own sendHudBlank is the HUD part of Release's clear
    if 'Release;->seenAa' not in s:
        s = replace_once(
            s,
            '    invoke-static {v0}, Lcom/jmk/hud/Release;->seen(Ljava/lang/Object;)V\n',
            '    invoke-static {p0}, Lcom/jmk/hud/Release;->seenAa(Ljava/lang/Object;)V\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/Release;->seen(Ljava/lang/Object;)V\n',
            'GPM updateTBTInfo Release.seenAa',
        )

    # 6a. onStatus(I)V entry (after aaend.py's AaEnd.status): TurnsOut.aaStatus clears the turn picture once at status 3 (rerouting), only with
    #     persist.gen5w.hud.reclr.on (server flag hud_reclr, opt-in); off: the call returns before touching the manager
    if 'TurnsOut;->aaStatus' not in s:
        s = replace_once(
            s,
            '    invoke-static {p0, p1}, Lcom/jmk/hud/AaEnd;->status(Ljava/lang/Object;I)V\n',
            '    invoke-static {p0, p1}, Lcom/jmk/hud/AaEnd;->status(Ljava/lang/Object;I)V\n\n'
            '    invoke-static {p0, p1}, Lcom/jmk/hud/TurnsOut;->aaStatus(Ljava/lang/Object;I)V\n',
            'GPM onStatus TurnsOut.aaStatus (hud_reclr)',
        )
    #    (HUD 0.8.0 6y.4) right after it: SlanesNext.status(status): anything but ACTIVE (rerouting, inactive) clears the two keys of StockLanes
    if 'SlanesNext;->status' not in s:
        s = replace_once(
            s,
            '    invoke-static {p0, p1}, Lcom/jmk/hud/TurnsOut;->aaStatus(Ljava/lang/Object;I)V\n',
            '    invoke-static {p0, p1}, Lcom/jmk/hud/TurnsOut;->aaStatus(Ljava/lang/Object;I)V\n\n'
            '    invoke-static {p1}, Lcom/jmk/hud/SlanesNext;->status(I)V\n',
            'GPM onStatus SlanesNext.status',
        )
    #    (GitHub #74) AaNavLive: opt-in mNavLive promotion when AA connects mid-navigation (default OFF: persist.gen5w.hud.aanav.on)
    if 'AaNavLive;->onStatus' not in s:
        s = replace_once(
            s,
            '    invoke-static {p1}, Lcom/jmk/hud/SlanesNext;->status(I)V\n',
            '    invoke-static {p1}, Lcom/jmk/hud/SlanesNext;->status(I)V\n\n'
            '    invoke-static {p1}, Lcom/jmk/hud/AaNavLive;->onStatus(I)V\n',
            'GPM onStatus AaNavLive.onStatus (#74)',
        )
    if 'AaNavLive;->onTurn' not in s:
        s = replace_once(
            s,
            '    const/16 v0, 0x21\n\n'
            '    if-ne p3, v0, :',
            '    invoke-static {p0, p3}, Lcom/jmk/hud/AaNavLive;->onTurn(Ljava/lang/Object;I)V\n\n'
            '    const/16 v0, 0x21\n\n'
            '    if-ne p3, v0, :',
            'GPM onNextTurn AaNavLive.onTurn (#74)',
        )
    if 'AaNavLive;->onDist' not in s:
        s = replace_once(
            s,
            '    invoke-direct {p0, p1, p2, p3}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->setDistanceValue(III)V\n',
            '    invoke-static {p0, p1}, Lcom/jmk/hud/AaNavLive;->onDist(Ljava/lang/Object;I)V\n\n'
            '    invoke-direct {p0, p1, p2, p3}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->setDistanceValue(III)V\n',
            'GPM onNextTurnDistance AaNavLive.onDist (#74)',
        )
    #    (HUD 0.8.0 6y.4) releaseGuidance entry, right after aaend.py's AaEnd.release: SlanesNext.release() clears the two keys
    if 'SlanesNext;->release' not in s:
        s = replace_once(
            s,
            '    invoke-static {p0}, Lcom/jmk/hud/AaEnd;->release(Ljava/lang/Object;)V\n',
            '    invoke-static {p0}, Lcom/jmk/hud/AaEnd;->release(Ljava/lang/Object;)V\n\n'
            '    invoke-static {}, Lcom/jmk/hud/SlanesNext;->release()V\n',
            'GPM releaseGuidance SlanesNext.release',
        )
    #    (HUD 0.8.0 6y.4) updateTBTInfo, right after LeafiaGuide.aaTbt (the hint's bt = mDisplayType): SlanesNext.cur(this), the turn now (mEvent, mTurnSide, mDisplayType)
    if 'SlanesNext;->cur' not in s:
        s = replace_once(
            s,
            '    invoke-static {v0, v1, v4, v7}, Lcom/leafia/kr/LeafiaGuide;->aaTbt(Ljava/lang/Object;IFI)V\n',
            '    invoke-static {v0, v1, v4, v7}, Lcom/leafia/kr/LeafiaGuide;->aaTbt(Ljava/lang/Object;IFI)V\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/SlanesNext;->cur(Ljava/lang/Object;)V\n',
            'GPM updateTBTInfo SlanesNext.cur',
        )

    # 6a2. (0.8.5) updateTBTInfo: Leafia's hint (aaTbt) and SlanesNext.cur after LeafiaTurn.standard, where rule C has decided, and only when Out.aaKeep says the update is shown:
    #      an update that rule C drops, or a turn that waits for its distance, is not told to the other processes either. v0 v1 v4 v7 still hold the frame's values there, v5 is standard's
    #      result (not touched), v6 is set again right after by Out.aaGo.
    if 'Out;->aaKeep' not in s:
        s = replace_once(
            s,
            '    invoke-static {v0, v1, v4, v7}, Lcom/leafia/kr/LeafiaGuide;->aaTbt(Ljava/lang/Object;IFI)V\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/SlanesNext;->cur(Ljava/lang/Object;)V\n\n'
            '    invoke-static {v1, v3, v4, v7}, Lcom/leafia/kr/LeafiaTurn;->standard(IFFI)[I\n\n'
            '    move-result-object v5\n\n',
            '    invoke-static {v1, v3, v4, v7}, Lcom/leafia/kr/LeafiaTurn;->standard(IFFI)[I\n\n'
            '    move-result-object v5\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/Out;->aaKeep(Ljava/lang/Object;)Z\n\n'
            '    move-result v6\n\n'
            '    if-eqz v6, :cond_jmk_keep\n\n'
            '    invoke-static {v4}, Lcom/jmk/hud/Out;->aaDist(F)F\n\n'
            '    move-result v4\n\n'
            '    invoke-static {v0, v1, v4, v7}, Lcom/leafia/kr/LeafiaGuide;->aaTbt(Ljava/lang/Object;IFI)V\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/SlanesNext;->cur(Ljava/lang/Object;)V\n\n'
            '    :cond_jmk_keep\n',
            'GPM updateTBTInfo Out.aaKeep',
        )
    # 6a3. (0.8.5) the same frame, right before BarOut.aa: the error and the bar of a turn that has no distance (the stock's own values for "no distance"); its distance itself (aaDist, v4) is
    #      taken in 6a2, before Leafia's hint is written from it: never the metres of the turn before
    if 'Out;->aaDistErr(I)I' not in s:
        s = replace_once(
            s,
            '    invoke-static {v5}, Lcom/jmk/hud/BarOut;->aa([I)V\n\n',
            '    invoke-static {v9}, Lcom/jmk/hud/Out;->aaDistErr(I)I\n\n'
            '    move-result v9\n\n'
            '    invoke-static {v8}, Lcom/jmk/hud/Out;->aaDistBar(I)I\n\n'
            '    move-result v8\n\n'
            '    invoke-static {v5}, Lcom/jmk/hud/BarOut;->aa([I)V\n\n',
            'GPM updateTBTInfo Out.aaDistErr / aaDistBar',
        )

    # 6b. setTurnDisplayType(II)V: hook TurnsOut.aaFar so AA_MERGE (ev=10) LEFT/RIGHT updates far/HUD icon (matching aaNear)
    m_st = '.method private setTurnDisplayType(II)V'
    st_i = s.find(m_st)
    if st_i >= 0:
        st_e = s.find('\n.end method', st_i)
        st_body = s[st_i:st_e]
        if 'TurnsOut;->aaFar' not in st_body:
            st_body2 = replace_once(
                st_body,
                '    return-void',
                '    iget v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mDisplayType:I\n\n'
                '    invoke-static {p1, p2, v0}, Lcom/jmk/hud/TurnsOut;->aaFar(III)I\n\n'
                '    move-result v0\n\n'
                '    iput v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mDisplayType:I\n\n'
                '    return-void',
                'GPM setTurnDisplayType TurnsOut.aaFar',
            )
            s = s[:st_i] + st_body2 + s[st_e:]

    # 7. (HUD 0.7.1) the third picture of the HUD list frame (opt-in hud_slot3; HudList.frame gives the frame back as it is when the switch is off)
    #    sendClusterAhead: where the stock sets mHudNext from ahead entry 0, HudList.aa3 gets the picture of ahead entry 1 (0 when the phone gave none)
    if 'HudList;->aa3' not in s:
        s = replace_once(
            s,
            '    iput v2, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mHudNext:I\n\n'
            '    const/4 v2, 0x1\n\n'
            '    iput v2, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mHudFresh:I\n\n'
            '    :cond_113\n',
            '    iput v2, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mHudNext:I\n\n'
            '    const/4 v2, 0x1\n\n'
            '    iput v2, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mHudFresh:I\n\n'
            '    const/4 v1, 0x1\n\n'
            '    const/4 v5, 0x0\n\n'
            '    aget v2, v6, v1\n\n'
            '    if-eqz v2, :cond_jmk_s3\n\n'
            '    iget-object v2, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mAheadEv:[I\n\n'
            '    aget v2, v2, v1\n\n'
            '    iget-object v5, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mAheadSide:[I\n\n'
            '    aget v5, v5, v1\n\n'
            '    invoke-direct {p0, v2, v5}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->aheadType(II)I\n\n'
            '    move-result v5\n\n'
            '    :cond_jmk_s3\n'
            '    invoke-static {v5}, Lcom/jmk/hud/HudList;->aa3(I)V\n\n'
            '    :cond_113\n',
            'GPM sendClusterAhead HudList.aa3',
        )
    #    sendHudList: the frame passes HudList.frame right before HudF2Nul.padFrame
    if 'HudList;->frame' not in s:
        s = replace_once(
            s,
            '    invoke-static {v3}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n'
            '    invoke-static {v7}, Lcom/jmk/hud/HudF2Nul;->padFrame([B)[B\n',
            '    invoke-static {v3}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n'
            '    invoke-static {v7}, Lcom/jmk/hud/HudList;->frame([B)[B\n\n'
            '    move-result-object v7\n\n'
            '    invoke-static {v7}, Lcom/jmk/hud/HudF2Nul;->padFrame([B)[B\n',
            'GPM sendHudList HudList.frame',
        )

    # 8. (HUD 0.7.1) the next maneuver's distance as point 2 of the HUD distance frame 0x2C (opt-in hud_dist2; d2u / d2f / d2i give 0 0 0, the frame as it is, when off)
    #    sendClusterAhead: ahead entry 0's metres (the entry mHudNext comes from) -> HudList.aaNext, next to HudList.aa3
    if 'HudList;->aaNext' not in s:
        s = replace_once(
            s,
            '    :cond_jmk_s3\n'
            '    invoke-static {v5}, Lcom/jmk/hud/HudList;->aa3(I)V\n',
            '    :cond_jmk_s3\n'
            '    invoke-static {v5}, Lcom/jmk/hud/HudList;->aa3(I)V\n\n'
            '    const/4 v1, 0x0\n\n'
            '    iget-object v2, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mAheadMeters:[I\n\n'
            '    aget v2, v2, v1\n\n'
            '    invoke-static {v2}, Lcom/jmk/hud/HudList;->aaNext(I)V\n',
            'GPM sendClusterAhead HudList.aaNext',
        )
    #    (HUD 0.8.0 6y.4) right after it: SlanesNext.ahead(this) reads ahead entry 0 (mAheadEv / mAheadSide / mAheadMeters [0]) by name and writes it
    #    for StockLanes in the Navi pack (nothing unless persist.gen5w.hud.slanes.rec is 1). Registers untouched.
    if 'SlanesNext;->ahead' not in s:
        s = replace_once(
            s,
            '    invoke-static {v2}, Lcom/jmk/hud/HudList;->aaNext(I)V\n',
            '    invoke-static {v2}, Lcom/jmk/hud/HudList;->aaNext(I)V\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/SlanesNext;->ahead(Ljava/lang/Object;)V\n',
            'GPM sendClusterAhead SlanesNext.ahead',
        )
    #    and where the stock tests ahead entry 0 (v2 = its ok flag, right after :cond_104): SlanesNext.list(ok0); no entry 0 = no next turn: our next value is cleared,
    #    nothing written, so a next turn of an earlier list is never taken for this one
    if 'SlanesNext;->list' not in s:
        s = replace_once(
            s,
            '    :cond_104\n'
            '    const/4 v1, 0x0\n\n'
            '    aget v2, v6, v1\n\n'
            '    if-eqz v2, :cond_137\n',
            '    :cond_104\n'
            '    const/4 v1, 0x0\n\n'
            '    aget v2, v6, v1\n\n'
            '    invoke-static {v2}, Lcom/jmk/hud/SlanesNext;->list(I)V\n\n'
            '    if-eqz v2, :cond_137\n',
            'GPM sendClusterAhead SlanesNext.list',
        )
    #    the two other ways a list has no next turn: sendClusterAhead's early return when no entry is ok (v2 = the count of ok
    #    entries) and onAheadEnd with a count of 0 or less (it never calls sendClusterAhead): SlanesNext.list(count) clears our next value there too. Registers untouched.
    if s.count('SlanesNext;->list(I)V') < 3 and 'SlanesNext;->list(I)V\n\n    if-nez v2, :cond_19' not in s:
        s = replace_once(
            s,
            '    :cond_16\n'
            '    if-nez v2, :cond_19\n\n'
            '    return-void\n',
            '    :cond_16\n'
            '    invoke-static {v2}, Lcom/jmk/hud/SlanesNext;->list(I)V\n\n'
            '    if-nez v2, :cond_19\n\n'
            '    return-void\n',
            'GPM sendClusterAhead SlanesNext.list (no ok entry)',
        )
    if s.count('SlanesNext;->list(I)V') < 3 and 'SlanesNext;->list(I)V\n\n    if-lez p1, :cond_9' not in s:
        s = replace_once(
            s,
            '.method public onAheadEnd(I)V\n'
            '    .registers 4\n\n'
            '    if-lez p1, :cond_9\n',
            '.method public onAheadEnd(I)V\n'
            '    .registers 4\n\n'
            '    invoke-static {p1}, Lcom/jmk/hud/SlanesNext;->list(I)V\n\n'
            '    if-lez p1, :cond_9\n',
            'GPM onAheadEnd SlanesNext.list',
        )
    #    sendHudDist: point 2 (v4 v5 v6, the stock 0 0 0) from HudList for point 1's unit v1
    if 'HudList;->d2u' not in s:
        s = replace_once(
            s,
            '    aget v3, v10, v6\n\n'
            '    const/4 v5, 0x0\n\n'
            '    const/4 v6, 0x0\n\n'
            '    const/4 v7, 0x0\n',
            '    aget v3, v10, v6\n\n'
            '    invoke-static {v1}, Lcom/jmk/hud/HudList;->d2u(I)I\n\n'
            '    move-result v4\n\n'
            '    invoke-static {}, Lcom/jmk/hud/HudList;->d2f()I\n\n'
            '    move-result v5\n\n'
            '    invoke-static {}, Lcom/jmk/hud/HudList;->d2i()I\n\n'
            '    move-result v6\n\n'
            '    const/4 v7, 0x0\n',
            'GPM sendHudDist HudList.d2u',
        )

    # 9. (HUD 0.7.1) the 0xF2 keepalive without a phone update (opt-in hud_f2ka): onUnitTick, the stock cluster handler's message 8 (every 250 ms while mTripMeters >= 0;
    #    the thread of updateTBTInfo / sendHudList) asks HudList.kaTick(mHudType); a frame back (switch on, a frame shown, 2500 ms since it went out) goes through
    #    HudF2Nul.padFrame to the manager's own mClusterService, then HudList.kaSent. A throw is caught here; the tick goes on as the stock one (scheduleUnitTick).
    if 'HudList;->kaTick' not in s:
        s = replace_once(
            s,
            '.method public onUnitTick()V\n'
            '    .registers 2\n\n'
            '    iget v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mTripMeters:I\n\n'
            '    if-ltz v0, :cond_a\n\n'
            '    invoke-virtual {p0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->updateTBTSubInfo()V\n\n'
            '    invoke-direct {p0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->scheduleUnitTick()V\n\n'
            '    :cond_a\n',
            '.method public onUnitTick()V\n'
            '    .registers 3\n\n'
            '    iget v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mTripMeters:I\n\n'
            '    if-ltz v0, :cond_a\n\n'
            '    invoke-virtual {p0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->updateTBTSubInfo()V\n\n'
            '    iget v0, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mHudType:I\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/HudList;->kaTick(I)[B\n\n'
            '    move-result-object v0\n\n'
            '    if-eqz v0, :cond_jmk_ka\n\n'
            '    :try_start_jmk_ka\n'
            '    invoke-static {v0}, Lcom/jmk/hud/HudF2Nul;->padFrame([B)[B\n\n'
            '    move-result-object v0\n\n'
            '    iget-object v1, p0, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->mClusterService:Lcom/hkmc/cluster/NavigationCluster;\n\n'
            '    if-eqz v1, :cond_jmk_ka\n\n'
            '    invoke-virtual {v1, v0}, Lcom/hkmc/cluster/NavigationCluster;->updateTPTurnListNew([B)V\n\n'
            '    invoke-static {}, Lcom/jmk/hud/HudList;->kaSent()V\n'
            '    :try_end_jmk_ka\n'
            '    .catch Ljava/lang/Throwable; {:try_start_jmk_ka .. :try_end_jmk_ka} :catch_jmk_ka\n\n'
            '    goto :cond_jmk_ka\n\n'
            '    :catch_jmk_ka\n'
            '    move-exception v0\n\n'
            '    :cond_jmk_ka\n'
            '    invoke-direct {p0}, Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;->scheduleUnitTick()V\n\n'
            '    :cond_a\n',
            'GPM onUnitTick HudList.kaTick',
        )

    # 10. (HUD 0.7.1, opt-in hud_aape14) the CarPlay PE14 junction picture rule on Android Auto (PROCESS-FLOWS 6v item 17). Three calls, all static, no stock line changed:
    #     a. sendLanes, right before its updateLaneInfo (the frame that goes out, after LeafiaLane.aa / aaGate): TurnsOut.aaLanes(frame) keeps its lanes (switch off: none);
    #     b. updateTBTInfo, after AaStopCleanup.onGuidanceActive (the turn frame went out): TurnsOut.aaJunction(cluster) -> CpJunction.evaluate -> updateCluDataNew_14;
    #     c. clearHudExtras (sendHudBlank's clear), after its blank 0xF1: TurnsOut.aaJunctionClear(cluster) clears our picture if one is shown.
    #     Each expects its anchor once inside its method; skipped when the call is already there.
    if 'TurnsOut;->aaLanes([B)V' not in s:
        a, e = pg_body(s, '.method private sendLanes(Ljava/lang/String;)V')
        body = replace_once(
            s[a:e],
            '    invoke-virtual {v0, v2}, Lcom/hkmc/cluster/NavigationCluster;->updateLaneInfo([B)V\n',
            '    invoke-static {v2}, Lcom/jmk/hud/TurnsOut;->aaLanes([B)V\n\n'
            '    invoke-virtual {v0, v2}, Lcom/hkmc/cluster/NavigationCluster;->updateLaneInfo([B)V\n',
            'GPM sendLanes TurnsOut.aaLanes',
        )
        s = s[:a] + body + s[e:]
    if 'TurnsOut;->aaJunction(Ljava/lang/Object;)V' not in s:
        a, e = pg_body(s, '.method private updateTBTInfo()V')
        body = replace_once(
            s[a:e],
            '    invoke-static {p0}, Lcom/jmk/hud/AaStopCleanup;->onGuidanceActive(Ljava/lang/Object;)V\n',
            '    invoke-static {p0}, Lcom/jmk/hud/AaStopCleanup;->onGuidanceActive(Ljava/lang/Object;)V\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/TurnsOut;->aaJunction(Ljava/lang/Object;)V\n',
            'GPM updateTBTInfo TurnsOut.aaJunction',
        )
        s = s[:a] + body + s[e:]
    if 'TurnsOut;->aaJunctionClear(Ljava/lang/Object;)V' not in s:
        a, e = pg_body(s, '.method private clearHudExtras()V')   # the body ends at its last return-void (pg_body stops before '\n.end method')
        body = replace_once(
            s[a:e],
            '    invoke-virtual {v0, v1}, Lcom/hkmc/cluster/NavigationCluster;->updateLaneInfo([B)V\n\n'
            '    return-void',
            '    invoke-virtual {v0, v1}, Lcom/hkmc/cluster/NavigationCluster;->updateLaneInfo([B)V\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/TurnsOut;->aaJunctionClear(Ljava/lang/Object;)V\n\n'
            '    return-void',
            'GPM clearHudExtras TurnsOut.aaJunctionClear',
        )
        s = s[:a] + body + s[e:]

    f.write_text(s, encoding='utf-8')

    # 7. LeafiaNavBridge.turnPassed -> Out.aaTurnMatches; LeafiaNavBridge.invalidate -> Out.aaStepClear
    bf = Path(smali_dir) / 'com/leafia/kr/LeafiaNavBridge.smali'
    if bf.is_file():
        bs = bf.read_text(encoding='utf-8')
        changed_b = False
        if 'aaTurnMatches' not in bs:
            bs = replace_once(
                bs,
                '    invoke-static {v2, p2, p1}, Lcom/leafia/kr/LeafiaNavBridge;->nativeMatches(III)Z\n\n'
                '    move-result v2\n',
                '    invoke-static {v2, p2, p1}, Lcom/leafia/kr/LeafiaNavBridge;->nativeMatches(III)Z\n\n'
                '    move-result v2\n\n'
                '    invoke-static {p0, p2, p1, v2}, Lcom/jmk/hud/Out;->aaTurnMatches(Ljava/lang/Object;IIZ)Z\n\n'
                '    move-result v2\n',
                'GPM LeafiaNavBridge.turnPassed aaTurnMatches',
            )
            changed_b = True
        if 'aaStepClear' not in bs:
            inv_i = bs.find('.method static invalidate(Ljava/lang/Object;)V')
            if inv_i < 0:
                raise SystemExit('h41_wire: GPM LeafiaNavBridge.invalidate not found')
            inv_e = bs.find('\n.end method', inv_i)
            inv_body = bs[inv_i:inv_e]
            inv_body2 = replace_once(
                inv_body,
                '    invoke-static {p0}, Lcom/leafia/kr/LeafiaNav;->end(Ljava/lang/Object;)V\n',
                '    invoke-static {p0}, Lcom/leafia/kr/LeafiaNav;->end(Ljava/lang/Object;)V\n\n'
                '    invoke-static {}, Lcom/jmk/hud/Out;->aaStepClear()V\n',
                'GPM LeafiaNavBridge.invalidate aaStepClear',
            )
            bs = bs[:inv_i] + inv_body2 + bs[inv_e:]
            changed_b = True
        if changed_b:
            bf.write_text(bs, encoding='utf-8')

    # 8. LeafiaTurn.decide & LeafiaTurn.in: currentMain priority pass AFTER disarm guards (splitOn/noflip/starve)
    tf = Path(smali_dir) / 'com/leafia/kr/LeafiaTurn.smali'
    if tf.is_file():
        ts = tf.read_text(encoding='utf-8')
        # Relocate any early aaIsCurrentMainSig block before splitOn() so splitOn/noflip/starve disarm checks always run first
        early_pat = re.compile(
            r'    invoke-static \{p1\}, Lcom/jmk/hud/Out;->aaIsCurrentMainSig\(I\)Z\n\n'
            r'    move-result v0\n\n'
            r'    if-eqz v0, :cond_[0-9a-zA-Z_]+\n\n'
            r'    return v1\n\n'
            r'    :cond_[0-9a-zA-Z_]+\n'
            r'(?=    invoke-static \{\}, Lcom/leafia/kr/LeafiaTurn;->splitOn\(\)Z\n)'
        )
        ts = early_pat.sub('', ts)
        d_i = ts.find('.method static decide(Ljava/lang/Object;IJ)Z')
        if d_i >= 0:
            d_e = ts.find('\n.end method', d_i)
            d_body = ts[d_i:d_e]
            if 'aaIsCurrentMainSig' not in d_body:
                d_body2 = replace_once(
                    d_body,
                    '    invoke-static {p2, p3}, Lcom/leafia/kr/LeafiaTurn;->choose(J)Lcom/leafia/kr/LeafiaTurn$Entry;\n',
                    '    invoke-static {p1}, Lcom/jmk/hud/Out;->aaIsCurrentMainSig(I)Z\n\n'
                    '    move-result v0\n\n'
                    '    if-eqz v0, :cond_jmk_cm\n\n'
                    '    return v1\n\n'
                    '    :cond_jmk_cm\n'
                    '    invoke-static {p2, p3}, Lcom/leafia/kr/LeafiaTurn;->choose(J)Lcom/leafia/kr/LeafiaTurn$Entry;\n',
                    'GPM LeafiaTurn.decide aaIsCurrentMainSig',
                )
                ts = ts[:d_i] + d_body2 + ts[d_e:]
        in_i = ts.find('.method public static in(Ljava/lang/Object;Ljava/lang/String;IIII)Z')
        if in_i >= 0:
            in_e = ts.find('\n.end method', in_i)
            in_body = ts[in_i:in_e]
            if 'aaIsCurrentMainSig' not in in_body:
                in_body2 = replace_once(
                    in_body,
                    '    if-eqz v16, :cond_11a\n\n'
                    '    sget v12, Lcom/leafia/kr/LeafiaTurn;->slot:I\n\n'
                    '    move/from16 v13, v17\n\n'
                    '    invoke-static {v9, v10, v12, v13}, Lcom/leafia/kr/LeafiaTurn;->flip(JII)V\n\n'
                    '    goto :goto_11c\n',
                    '    if-eqz v16, :cond_11a\n\n'
                    '    move/from16 v13, v17\n\n'
                    '    invoke-static {v13}, Lcom/jmk/hud/Out;->aaIsCurrentMainSig(I)Z\n\n'
                    '    move-result v12\n\n'
                    '    if-nez v12, :goto_11c\n\n'
                    '    sget v12, Lcom/leafia/kr/LeafiaTurn;->slot:I\n\n'
                    '    invoke-static {v9, v10, v12, v13}, Lcom/leafia/kr/LeafiaTurn;->flip(JII)V\n\n'
                    '    goto :goto_11c\n',
                    'GPM LeafiaTurn.in flip aaIsCurrentMainSig',
                )
                ts = ts[:in_i] + in_body2 + ts[in_e:]
        tf.write_text(ts, encoding='utf-8')

    wire_phone_gate_gpm(smali_dir)   # 0.7.1: the HUD switch (6w)


def wire_dipo(smali_dir, new_smali_dir):
    copied = copy_smali_classes(new_smali_dir, smali_dir, (
        'CpTurn', 'CpJunction', 'CpNavBridge', 'HudF2Nul', 'MainOwner',
        'Out', 'Turns', 'Near', 'CpDist', 'RawLanes', 'Evt', 'Release',
        'TurnsOut', 'Word', 'Facility',   # h44 (HUD 0.7.1): as wire_gpm
        'LaneStale',   # 0.7.1 late: as wire_gpm
        'Resub',   # h44: the route guidance trace (log only; RawLanes and Evt call it)
        'HudList',   # h44 (HUD 0.7.1): as wire_gpm
        'PhoneGate', 'TbtClear',          # 0.7.1: the HUD switch (6w)
        'CpFields',   # h44: LeafiaCpStandard.field through the stock accessors (opt-in hud_v040facts; the V040 DiPO's renamed fields)
        'Trig',       # 0.8.5 (audit D-08): as wire_gpm
        'Alive', 'Bar', 'BarOut',   # hud_ev (6z.6): as wire_gpm
        'TextLog',    # 0.8.5: as wire_gpm
        'TurnWait', 'FrameWait',   # 0.8.5: as wire_gpm
        'Lanes', 'StockLanes', 'StockHold', 'LaneEngineV2', 'CpShadow',  # 0.8.3: Path A CarPlay shadow + DiPO->Navi IPC; next batch: StockHold because StockLanes names it (never used here)
        'EffectCheck',   # porter redesign 4.9: report-only guidance effect telemetry (hud_effcheck)
    ))
    print(f'  DiPO copied smali: {copied}')
    copy_link_classes(new_smali_dir, smali_dir)

    # 1. LeafiaCpStandard.smali: hook cpNear after nativeTurn (before TurnsOut.cpNear)
    lf = Path(smali_dir) / 'com/leafia/kr/LeafiaCpStandard.smali'
    ls = lf.read_text(encoding='utf-8')
    if 'CpNavBridge;->cpNear' not in ls:
        ls = replace_once(
            ls,
            '.method public static declared-synchronized format(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)[I\n'
            '    .registers 13\n\n'
            '    const-class v0, Lcom/leafia/kr/LeafiaCpStandard;\n\n'
            '    monitor-enter v0\n\n'
            '    const/4 v1, 0x0\n\n'
            '    move-object v8, p2',
            '.method public static declared-synchronized format(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)[I\n'
            '    .registers 15\n\n'
            '    const-class v0, Lcom/leafia/kr/LeafiaCpStandard;\n\n'
            '    monitor-enter v0\n\n'
            '    const/4 v1, 0x0\n\n'
            '    move-object v8, p2\n\n'
            '    move-object v9, p0\n\n'
            '    move-object v10, p1',
            'LeafiaCpStandard.format regs',
        )
        ls = replace_once(
            ls,
            '    invoke-static/range {v2 .. v7}, Lcom/leafia/kr/LeafiaCpStandard;->nativeTurn(IIIIZI)[I\n\n'
            '    move-result-object v2\n\n'
            '    invoke-static {v2, p0}, Lcom/jmk/hud/TurnsOut;->cpNear([I[I)[I',
            '    invoke-static/range {v2 .. v7}, Lcom/leafia/kr/LeafiaCpStandard;->nativeTurn(IIIIZI)[I\n\n'
            '    move-result-object v2\n\n'
            '    invoke-static {v9, v10, v8, v2}, Lcom/jmk/hud/CpNavBridge;->cpNear(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;[I)[I\n\n'
            '    move-result-object v2\n\n'
            '    invoke-static {v2, p0}, Lcom/jmk/hud/TurnsOut;->cpNear([I[I)[I',
            'LeafiaCpStandard.format cpNear',
        )
        lf.write_text(ls, encoding='utf-8')
    # 1b. (h44, HUD 0.7.1 #8) LeafiaCpStandard.format, last step: the finished near frame through TurnsOut.cpNearOut (opt-in hud_ring8*; off: the same array back)
    ls = lf.read_text(encoding='utf-8')
    if 'TurnsOut;->cpNearOut' not in ls:
        ls = replace_once(
            ls,
            '    invoke-static {v3, p2, p3, p1, p0}, Lcom/leafia/kr/LeafiaStandard;->stock(IIIII)[I\n\n'
            '    move-result-object p0\n',
            '    invoke-static {v3, p2, p3, p1, p0}, Lcom/leafia/kr/LeafiaStandard;->stock(IIIII)[I\n\n'
            '    move-result-object p0\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/TurnsOut;->cpNearOut([I)[I\n\n'
            '    move-result-object p0\n',
            'LeafiaCpStandard.format cpNearOut',
        )
        lf.write_text(ls, encoding='utf-8')

    # 1c. (h44, HUD 0.7.1) LeafiaCpStandard.field: the stock names through CpFields first (opt-in hud_v040facts; null -> its own reflection as before)
    ls = lf.read_text(encoding='utf-8')
    if 'CpFields;->get' not in ls:
        ls = replace_once(
            ls,
            '.method private static field(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;\n'
            '    .registers 3\n'
            '    .annotation system Ldalvik/annotation/Throws;\n'
            '        value = {\n'
            '            Ljava/lang/Exception;\n'
            '        }\n'
            '    .end annotation\n',
            '.method private static field(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;\n'
            '    .registers 3\n'
            '    .annotation system Ldalvik/annotation/Throws;\n'
            '        value = {\n'
            '            Ljava/lang/Exception;\n'
            '        }\n'
            '    .end annotation\n\n'
            '    invoke-static {p0, p1}, Lcom/jmk/hud/CpFields;->get(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;\n\n'
            '    move-result-object v0\n\n'
            '    if-eqz v0, :jmk_cpfields_stock\n\n'
            '    return-object v0\n\n'
            '    :jmk_cpfields_stock\n',
            'LeafiaCpStandard.field CpFields',
        )
        lf.write_text(ls, encoding='utf-8')

    # 2. e/u.smali
    uf = Path(smali_dir) / 'com/daudio/app/dipo/e/u.smali'
    us = uf.read_text(encoding='utf-8')

    # 2a. CpTurn.projection
    if 'CpNavBridge;->cpProjection' not in us:
        us = replace_once(
            us,
            '    invoke-static {p0, p1, p2, v1}, Lcom/leafia/kr/LeafiaCpStandard;->projection(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)I\n\n'
            '    move-result v1\n\n'
            '    invoke-static {p0, p1, p2, v2, v1}, Lcom/jmk/hud/TurnsOut;->cpFar(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;II)I',
            '    invoke-static {p0, p1, p2, v1}, Lcom/leafia/kr/LeafiaCpStandard;->projection(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)I\n\n'
            '    move-result v1\n\n'
            '    invoke-static {p0, p1, p2, v2, v1}, Lcom/jmk/hud/CpNavBridge;->cpProjection(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;II)I\n\n'
            '    move-result v1\n\n'
            '    invoke-static {p0, p1, p2, v2, v1}, Lcom/jmk/hud/TurnsOut;->cpFar(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;II)I',
            'DiPO e/u cpProjection',
        )

    # 2b. onTbtSent + onAfterSendAhead
    if 'CpNavBridge;->onTbtSent' not in us:
        us = replace_once(
            us,
            '    invoke-virtual/range {v0 .. v9}, Lcom/hkmc/cluster/NavigationCluster;->updateTBTInfo(IIFFIIIII)V\n\n'
            '    move v1, v10',
            '    invoke-virtual/range {v0 .. v9}, Lcom/hkmc/cluster/NavigationCluster;->updateTBTInfo(IIFFIIIII)V\n\n'
            '    invoke-static {p0, v10}, Lcom/jmk/hud/CpNavBridge;->onTbtSent(Ljava/lang/Object;I)V\n\n'
            '    move v1, v10',
            'DiPO e/u onTbtSent',
        )
    if 'CpNavBridge;->onAfterSendAhead' not in us:
        us = replace_once(
            us,
            '    invoke-direct {p0, p1, p2}, Lcom/daudio/app/dipo/e/u;->sendAhead(Ljava/lang/Integer;Lcom/daudio/app/dipo/e/c;)V\n'
            '    :try_end_7ff',
            '    invoke-direct {p0, p1, p2}, Lcom/daudio/app/dipo/e/u;->sendAhead(Ljava/lang/Integer;Lcom/daudio/app/dipo/e/c;)V\n\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/u;->Ak:Lcom/hkmc/cluster/NavigationCluster;\n\n'
            '    invoke-static {p0, p1, p2, v0}, Lcom/jmk/hud/CpNavBridge;->onAfterSendAhead(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V\n'
            '    :try_end_7ff',
            'DiPO e/u onAfterSendAhead',
        )

    # 2c. applyLanes: cache lanes for CpJunction
    if 'CpNavBridge;->onLanesDecoded' not in us:
        us = replace_once(
            us,
            '    invoke-static {p0}, Lcom/jmk/hud/RawLanes;->decode(Ljava/lang/Object;)I\n\n'
            '    move-result v2\n\n'
            '    if-gez v2, :cond_4e\n\n'
            '    return-void\n\n'
            '    :cond_4e',
            '    invoke-static {p0}, Lcom/jmk/hud/RawLanes;->decode(Ljava/lang/Object;)I\n\n'
            '    move-result v2\n\n'
            '    if-gez v2, :cond_4e\n\n'
            '    return-void\n\n'
            '    :cond_4e\n'
            '    invoke-static {v2}, Lcom/jmk/hud/CpNavBridge;->onLanesDecoded(I)V\n',
            'DiPO e/u applyLanes',
        )

    # 2d/2e/2g. MainOwner.canClear(2) guards in clearHudExtras, jmkRelease, sendHudBlank
    if 'MainOwner;->canClear(I)Z' not in us:
        us = replace_once(
            us,
            '    invoke-static {v0}, Lcom/leafia/kr/LeafiaLane;->cpClearBegin(Ljava/lang/Object;)Z\n\n'
            '    move-result v1\n\n'
            '    if-nez v1, :cond_9\n\n'
            '    return-void\n\n'
            '    :cond_9\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/u;->Ak:Lcom/hkmc/cluster/NavigationCluster;',
            '    invoke-static {v0}, Lcom/leafia/kr/LeafiaLane;->cpClearBegin(Ljava/lang/Object;)Z\n\n'
            '    move-result v1\n\n'
            '    if-nez v1, :cond_9\n\n'
            '    return-void\n\n'
            '    :cond_9\n'
            '    const/4 v1, 0x2\n\n'
            '    invoke-static {v1}, Lcom/jmk/hud/MainOwner;->canClear(I)Z\n\n'
            '    move-result v1\n\n'
            '    if-nez v1, :cond_jmk_mo_ce\n\n'
            '    return-void\n\n'
            '    :cond_jmk_mo_ce\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/u;->Ak:Lcom/hkmc/cluster/NavigationCluster;',
            'DiPO e/u clearHudExtras canClear',
        )
        us = replace_once(
            us,
            '    iput-boolean v0, p0, Lcom/daudio/app/dipo/e/u;->jmkShown:Z\n\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/u;->Ak:Lcom/hkmc/cluster/NavigationCluster;\n\n'
            '    if-eqz v0, :cond_d\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/TbtClear;->release(Lcom/hkmc/cluster/NavigationCluster;)V\n\n'
            '    :cond_d\n'
            '    invoke-direct {p0}, Lcom/daudio/app/dipo/e/u;->sendHudBlank()V',
            '    iput-boolean v0, p0, Lcom/daudio/app/dipo/e/u;->jmkShown:Z\n\n'
            '    const/4 v0, 0x2\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/MainOwner;->canClear(I)Z\n\n'
            '    move-result v0\n\n'
            '    if-nez v0, :cond_jmk_mo_rel\n\n'
            '    return-void\n\n'
            '    :cond_jmk_mo_rel\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/u;->Ak:Lcom/hkmc/cluster/NavigationCluster;\n\n'
            '    if-eqz v0, :cond_d\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/TbtClear;->release(Lcom/hkmc/cluster/NavigationCluster;)V\n\n'
            '    :cond_d\n'
            '    invoke-direct {p0}, Lcom/daudio/app/dipo/e/u;->sendHudBlank()V\n\n'
            '    const/4 v0, 0x2\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/MainOwner;->commitCleared(I)Lcom/jmk/hud/MainOwner$Receipt;',
            'DiPO e/u jmkRelease MainOwner',
        )
        us = replace_once(
            us,
            '    iput-object v1, p0, Lcom/daudio/app/dipo/e/u;->mHudRoad:Ljava/lang/String;\n\n'
            '    iget-object v1, p0, Lcom/daudio/app/dipo/e/u;->Ak:Lcom/hkmc/cluster/NavigationCluster;',
            '    iput-object v1, p0, Lcom/daudio/app/dipo/e/u;->mHudRoad:Ljava/lang/String;\n\n'
            '    const/4 v0, 0x2\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/MainOwner;->canClear(I)Z\n\n'
            '    move-result v0\n\n'
            '    if-nez v0, :cond_jmk_mo_hb\n\n'
            '    return-void\n\n'
            '    :cond_jmk_mo_hb\n'
            '    iget-object v1, p0, Lcom/daudio/app/dipo/e/u;->Ak:Lcom/hkmc/cluster/NavigationCluster;',
            'DiPO e/u sendHudBlank MainOwner',
        )
    if 'CpNavBridge;->clearJunction' not in us:
        us = replace_once(
            us,
            '    invoke-virtual {v0, v1}, Lcom/hkmc/cluster/NavigationCluster;->updateLaneInfo([B)V\n\n'
            '    return-void\n'
            '.end method',
            '    invoke-virtual {v0, v1}, Lcom/hkmc/cluster/NavigationCluster;->updateLaneInfo([B)V\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/CpNavBridge;->clearJunction(Ljava/lang/Object;)V\n\n'
            '    return-void\n'
            '.end method',
            'DiPO e/u clearHudExtras clearJunction',
        )

    # 2f. sendHud: HudF2Nul.padFrame
    if 'HudF2Nul;->padFrame' not in us:
        us = replace_once(
            us,
            '    invoke-static {v1}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n'
            '    invoke-virtual {v4, v7}, Lcom/hkmc/cluster/NavigationCluster;->updateTPTurnListNew([B)V',
            '    invoke-static {v1}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n'
            '    invoke-static {v7}, Lcom/jmk/hud/HudF2Nul;->padFrame([B)[B\n\n'
            '    move-result-object v7\n\n'
            '    invoke-virtual {v4, v7}, Lcom/hkmc/cluster/NavigationCluster;->updateTPTurnListNew([B)V',
            'DiPO e/u sendHud HudF2Nul',
        )
    # 2h. Direct bytecode accessor jmkAm (porter-remappable on V040 where Am -> Ap)
    if '.method public static jmkAm(' not in us:
        us = us.rstrip() + (
            '\n\n.method public static jmkAm(Lcom/daudio/app/dipo/e/u;)Ljava/util/LinkedHashMap;\n'
            '    .registers 2\n\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/u;->Am:Ljava/util/LinkedHashMap;\n\n'
            '    return-object v0\n'
            '.end method\n'
        )
    # 2i. (HUD 0.7.1) the third picture of the HUD list frame (opt-in hud_slot3; HudList.frame gives the frame back as it is when the switch is off)
    #     sendHud: HudList.cp3Begin first; inside the stock next-picture block (list[1] with DistanceBetweenManeuver > 0), list[2] by the same rule -> HudList.cp3;
    #     HudList.frame right before HudF2Nul.padFrame
    if 'HudList;->cp3Begin' not in us:
        us = replace_once(
            us,
            '.method private sendHud(ILjava/lang/Integer;Lcom/daudio/app/dipo/e/c;)V\n'
            '    .registers 16\n\n',
            '.method private sendHud(ILjava/lang/Integer;Lcom/daudio/app/dipo/e/c;)V\n'
            '    .registers 16\n\n'
            '    invoke-static {}, Lcom/jmk/hud/HudList;->cp3Begin()V\n\n',
            'DiPO e/u sendHud HudList.cp3Begin',
        )
        us = replace_once(
            us,
            '    invoke-static {v7, v8, v9, v10}, Lcom/daudio/app/dipo/e/u;->aheadIcon(IIII)I\n\n'
            '    move-result v0\n\n'
            '    :cond_72\n'
            '    :goto_72\n'
            '    invoke-static {v1}, Lcom/jmk/hud/Out;->hudText(Ljava/lang/String;)Ljava/lang/String;\n',
            '    invoke-static {v7, v8, v9, v10}, Lcom/daudio/app/dipo/e/u;->aheadIcon(IIII)I\n\n'
            '    move-result v0\n\n'
            '    const/4 v4, 0x2\n\n'
            '    array-length v5, v3\n\n'
            '    if-ge v4, v5, :cond_jmk_s3\n\n'
            '    aget v5, v3, v4\n\n'
            '    invoke-static {v5}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;\n\n'
            '    move-result-object v5\n\n'
            '    invoke-virtual {v2, v5}, Ljava/util/LinkedHashMap;->get(Ljava/lang/Object;)Ljava/lang/Object;\n\n'
            '    move-result-object v6\n\n'
            '    if-eqz v6, :cond_jmk_s3\n\n'
            '    check-cast v6, Lcom/daudio/app/dipo/e/v;\n\n'
            '    invoke-static {v6}, Lcom/daudio/app/dipo/e/v;->jmk$f(Lcom/daudio/app/dipo/e/v;)I\n\n'
            '    move-result v5\n\n'
            '    if-lez v5, :cond_jmk_s3\n\n'
            '    invoke-static {v6}, Lcom/daudio/app/dipo/e/v;->a(Lcom/daudio/app/dipo/e/v;)I\n\n'
            '    move-result v7\n\n'
            '    invoke-static {v6}, Lcom/daudio/app/dipo/e/v;->b(Lcom/daudio/app/dipo/e/v;)I\n\n'
            '    move-result v8\n\n'
            '    invoke-static {v6}, Lcom/daudio/app/dipo/e/v;->c(Lcom/daudio/app/dipo/e/v;)I\n\n'
            '    move-result v9\n\n'
            '    invoke-static {v6}, Lcom/daudio/app/dipo/e/v;->d(Lcom/daudio/app/dipo/e/v;)I\n\n'
            '    move-result v10\n\n'
            '    invoke-static {v7, v8, v9, v10}, Lcom/daudio/app/dipo/e/u;->aheadIcon(IIII)I\n\n'
            '    move-result v5\n\n'
            '    invoke-static {v5}, Lcom/jmk/hud/HudList;->cp3(I)V\n\n'
            '    :cond_jmk_s3\n'
            '    :cond_72\n'
            '    :goto_72\n'
            '    invoke-static {v1}, Lcom/jmk/hud/Out;->hudText(Ljava/lang/String;)Ljava/lang/String;\n',
            'DiPO e/u sendHud HudList.cp3',
        )
    if 'HudList;->frame' not in us:
        us = replace_once(
            us,
            '    invoke-static {v1}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n'
            '    invoke-static {v7}, Lcom/jmk/hud/HudF2Nul;->padFrame([B)[B\n',
            '    invoke-static {v1}, Lcom/jmk/hud/Out;->hudSent(Ljava/lang/String;)V\n\n'
            '    invoke-static {v7}, Lcom/jmk/hud/HudList;->frame([B)[B\n\n'
            '    move-result-object v7\n\n'
            '    invoke-static {v7}, Lcom/jmk/hud/HudF2Nul;->padFrame([B)[B\n',
            'DiPO e/u sendHud HudList.frame',
        )
    # 2j. (HUD 0.7.1) the next maneuver's distance as point 2 of the 0x2C frame (opt-in hud_dist2; as wire_gpm step 8):
    #     sendHud: in the stock next block, list[1]'s DistanceBetweenManeuver (v5, > 0) -> HudList.cpNext (cp3Begin clears it each update);
    #     sendHudDist: point 2 (v4 v5 v6, the stock 0 0 0) from HudList for point 1's unit v1
    if 'HudList;->cpNext' not in us:
        us = replace_once(
            us,
            '    if-lez v5, :cond_72\n\n'
            '    invoke-static {v6}, Lcom/daudio/app/dipo/e/v;->a(Lcom/daudio/app/dipo/e/v;)I\n',
            '    if-lez v5, :cond_72\n\n'
            '    invoke-static {v5}, Lcom/jmk/hud/HudList;->cpNext(I)V\n\n'
            '    invoke-static {v6}, Lcom/daudio/app/dipo/e/v;->a(Lcom/daudio/app/dipo/e/v;)I\n',
            'DiPO e/u sendHud HudList.cpNext',
        )
    if 'HudList;->d2u' not in us:
        us = replace_once(
            us,
            '    :cond_36\n'
            '    move v1, p2\n\n'
            '    move v2, v7\n\n'
            '    move v3, v6\n\n'
            '    const/4 v4, 0x0\n\n'
            '    const/4 v5, 0x0\n\n'
            '    const/4 v6, 0x0\n\n'
            '    const/4 v7, 0x0\n',
            '    :cond_36\n'
            '    move v1, p2\n\n'
            '    move v2, v7\n\n'
            '    move v3, v6\n\n'
            '    invoke-static {v1}, Lcom/jmk/hud/HudList;->d2u(I)I\n\n'
            '    move-result v4\n\n'
            '    invoke-static {}, Lcom/jmk/hud/HudList;->d2f()I\n\n'
            '    move-result v5\n\n'
            '    invoke-static {}, Lcom/jmk/hud/HudList;->d2i()I\n\n'
            '    move-result v6\n\n'
            '    const/4 v7, 0x0\n',
            'DiPO e/u sendHudDist HudList.d2u',
        )
    uf.write_text(us, encoding='utf-8')

    # 3. e/c.smali: ad() -> CpNavBridge.onRouteReset() + direct jmkAr accessor (jmkBd already exists)
    cf = Path(smali_dir) / 'com/daudio/app/dipo/e/c.smali'
    cs = cf.read_text(encoding='utf-8')
    if 'CpNavBridge;->onRouteReset' not in cs:
        cs = replace_once(
            cs,
            '    invoke-static {p0}, Lcom/leafia/kr/LeafiaCpStandard;->routeReset(Ljava/lang/Object;)V',
            '    invoke-static {p0}, Lcom/leafia/kr/LeafiaCpStandard;->routeReset(Ljava/lang/Object;)V\n\n'
            '    invoke-static {}, Lcom/jmk/hud/CpNavBridge;->onRouteReset()V',
            'DiPO e/c ad onRouteReset',
        )
    if '.method public static jmkAr(' not in cs:
        cs = cs.rstrip() + (
            '\n\n.method public static jmkAr(Lcom/daudio/app/dipo/e/c;)I\n'
            '    .registers 2\n\n'
            '    iget v0, p0, Lcom/daudio/app/dipo/e/c;->aR:I\n\n'
            '    return v0\n'
            '.end method\n'
        )
    # 3c. (h44, HUD 0.7.1) direct accessor jmkBa (the route distance LeafiaCpStandard compares, its "ba"; porter-remappable on V040: ba -> bb)
    if '.method public static jmkBa(' not in cs:
        cs = cs.rstrip() + (
            '\n\n.method public static jmkBa(Lcom/daudio/app/dipo/e/c;)I\n'
            '    .registers 2\n\n'
            '    iget v0, p0, Lcom/daudio/app/dipo/e/c;->ba:I\n\n'
            '    return v0\n'
            '.end method\n'
        )
    cf.write_text(cs, encoding='utf-8')

    # 3b. e/v.smali: direct bytecode accessor jmkFields -> int[]{DM, DR, DS, DU, DV} (porter-remappable on V040)
    vf = Path(smali_dir) / 'com/daudio/app/dipo/e/v.smali'
    vs = vf.read_text(encoding='utf-8')
    if '.method public static jmkFields(' not in vs:
        vs = vs.rstrip() + (
            '\n\n.method public static jmkFields(Lcom/daudio/app/dipo/e/v;)[I\n'
            '    .registers 4\n\n'
            '    const/4 v0, 0x5\n\n'
            '    new-array v0, v0, [I\n\n'
            '    const/4 v1, 0x0\n\n'
            '    iget v2, p0, Lcom/daudio/app/dipo/e/v;->DM:I\n\n'
            '    aput v2, v0, v1\n\n'
            '    const/4 v1, 0x1\n\n'
            '    iget v2, p0, Lcom/daudio/app/dipo/e/v;->DR:I\n\n'
            '    aput v2, v0, v1\n\n'
            '    const/4 v1, 0x2\n\n'
            '    iget v2, p0, Lcom/daudio/app/dipo/e/v;->DS:I\n\n'
            '    aput v2, v0, v1\n\n'
            '    const/4 v1, 0x3\n\n'
            '    iget v2, p0, Lcom/daudio/app/dipo/e/v;->DU:I\n\n'
            '    aput v2, v0, v1\n\n'
            '    const/4 v1, 0x4\n\n'
            '    iget v2, p0, Lcom/daudio/app/dipo/e/v;->DV:I\n\n'
            '    aput v2, v0, v1\n\n'
            '    return-object v0\n'
            '.end method\n'
        )
    # 3c. (h44, HUD 0.7.1 hud_side) e/v.smali: direct bytecode accessor jmkAngles -> the JunctionElementAngle items DT (int[], null when none; porter-remappable as jmkFields).
    #     Read only by CpNavBridge.sideAngles with persist.gen5w.hud.side.on set; no stock method changes.
    if '.method public static jmkAngles(' not in vs:
        vs = vs.rstrip() + (
            '\n\n.method public static jmkAngles(Lcom/daudio/app/dipo/e/v;)[I\n'
            '    .registers 2\n\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/v;->DT:[I\n\n'
            '    return-object v0\n'
            '.end method\n'
        )
    vf.write_text(vs, encoding='utf-8')

    # 4. e/m.smali: onSessionFinalized -> CpNavBridge.onSessionEnd()
    mf = Path(smali_dir) / 'com/daudio/app/dipo/e/m.smali'
    if mf.is_file():
        ms = mf.read_text(encoding='utf-8')
        if 'CpNavBridge;->onSessionEnd' not in ms:
            m_sig = '.method public final onSessionFinalized(Lcom/daudio/app/dipo/telechips/CarPlayTransportType;)V'
            idx = ms.find(m_sig)
            if idx >= 0:
                end = ms.find('\n.end method', idx)
                body = ms[idx:end]
                pat = '    :cond_2e\n    iget-object v0, p0, Lcom/daudio/app/dipo/e/m;->Q:Lcom/daudio/app/dipo/e/b;'
                body2 = replace_once(
                    body, pat,
                    '    :cond_2e\n'
                    '    invoke-static {}, Lcom/jmk/hud/CpNavBridge;->onSessionEnd()V\n\n'
                    '    iget-object v0, p0, Lcom/daudio/app/dipo/e/m;->Q:Lcom/daudio/app/dipo/e/b;',
                    'DiPO e/m onSessionFinalized',
                )
                mf.write_text(ms[:idx] + body2 + ms[end:], encoding='utf-8')

    # 5. com/ev6/cpwl/Bridge.smali: make sCp public so e/b.jmkReleaseMainAudio() avoids KitKat 0xed IllegalAccessError
    bf = Path(smali_dir) / 'com/ev6/cpwl/Bridge.smali'
    if bf.is_file():
        bs = bf.read_text(encoding='utf-8')
        old_f = '.field static volatile sCp:Lcom/daudio/app/dipo/telechips/CarPlayService;'
        if old_f in bs:
            bs = replace_once(
                bs, old_f,
                '.field public static volatile sCp:Lcom/daudio/app/dipo/telechips/CarPlayService;',
                'DiPO Bridge.sCp public',
            )
            bf.write_text(bs, encoding='utf-8')

    wire_phone_gate_dipo(smali_dir, tbt=False)   # 0.7.1: the HUD switch (6w)


def wire_dipo_tbt(smali_dir, new_smali_dir):
    copied = copy_smali_classes(new_smali_dir, smali_dir, ('Evt', 'PhoneGate', 'TbtClear', 'TextLog', 'Alive'))   # 0.7.1: PhoneGate / TbtClear for the HUD switch (6w)
    print(f'  DiPO.tbt copied smali: {copied}')
    copy_link_classes(new_smali_dir, smali_dir)
    wire_phone_gate_dipo(smali_dir, tbt=True)


def repack_one(pack_name, app_name, wire_fn, new_smali_dir):
    print(f'\n=== Wiring & Repacking {pack_name} ({app_name}) ===')
    pack_dir = PACKS / pack_name
    with tempfile.TemporaryDirectory(prefix=f'h41-{pack_name}-') as td:
        td = Path(td)
        # 1. Run porter device on stock NEEV to obtain current pack's patched dex
        dz = td / 'base.dz'
        rep = td / 'base.json'
        r = c.porter('device', str(pack_dir), app_name, c.ODEX[app_name], c.stock_apk(app_name), str(dz), str(rep), c.FW)
        if r.returncode != 0:
            raise SystemExit(f'{pack_name} base porter failed:\n{r.stdout}\n{r.stderr}')
        base_dex = td / 'base.dex'
        ndz_to_dex(dz, base_dex)

        # 2. Disassemble, wire hooks, linkcheck, reassemble
        patched_smali = td / 'patched'
        subprocess.check_call(['java', '-jar', str(BAKSMALI_JAR), 'd', '-a', '19', str(base_dex), '-o', str(patched_smali)])
        wire_fn(patched_smali, new_smali_dir)
        subprocess.check_call(['python3', '-I', str(LINKCHECK), str(patched_smali)])

        out_dex = td / 'wired.dex'
        subprocess.check_call(['java', '-jar', str(SMALI_JAR), 'a', '-a', '19', '-j', '1', str(patched_smali), '-o', str(out_dex)])

        # 3. Run pure-Python KitKat Dalvik AccessCheck (--fw-all); default to c.FW so it is never silently skipped
        fw_dir = os.environ.get('JMK_FW_DIR') or c.FW
        if not fw_dir or not os.path.isdir(fw_dir):
            raise SystemExit(f'{pack_name}: framework dir not found for dex_access_check: {fw_dir}')
        r_dc = subprocess.run([
            'python3', '-I', str(DEX_CHECK), str(out_dex),
            '--fw', fw_dir, '--fw-all',
        ], capture_output=True, text=True)
        print('  dex_access_check:', r_dc.stdout.strip().splitlines()[-1] if r_dc.stdout.strip() else r_dc.stderr.strip())
        if r_dc.returncode != 0:
            raise SystemExit(f'{pack_name} dex_access_check failed:\n{r_dc.stdout}\n{r_dc.stderr}')

        # 4. Prepare porter pack --fp inputs using exact pack.py layout (ref/stock/<App>_smali + ref/patched/<App>_smali)
        univ = td / 'univ'
        stock_dir = univ / 'ref/stock' / f'{app_name}_smali'
        patched_dir = univ / 'ref/patched' / f'{app_name}_smali'
        stock_dir.parent.mkdir(parents=True, exist_ok=True)
        patched_dir.parent.mkdir(parents=True, exist_ok=True)
        r_d1 = c.porter('deodex', c.ODEX[app_name], str(stock_dir), c.FW)
        if r_d1.returncode != 0:
            raise SystemExit(f'{pack_name} stock deodex failed:\n{r_d1.stdout}\n{r_d1.stderr}')
        # Patched is raw dex: disassemble with baksmali into ref/patched/<App>_smali
        subprocess.check_call(['java', '-jar', str(BAKSMALI_JAR), 'd', '-a', '19', str(out_dex), '-o', str(patched_dir)])

        apkd = td / 'apks'
        apkd.mkdir()
        shutil.copy2(c.stock_apk(app_name), apkd / f'{app_name}.apk')

        new_pack = td / 'new_pack'
        r_pk = c.porter('pack', '--fp', str(univ), str(new_pack), str(apkd), app_name)
        if r_pk.returncode != 0:
            raise SystemExit(f'{pack_name} porter pack failed:\n{r_pk.stdout}\n{r_pk.stderr}')
        if (new_pack / 'overrides').is_dir() and any((new_pack / 'overrides').rglob('*')):
            raise SystemExit(f'{pack_name}: overrides/ not empty!')

        # 5. Update jmk.meta, ours.txt, and count jmk/<app>.ctx written by porter pack
        delta_path = new_pack / 'delta' / f'{app_name}.delta'
        delta_lines = delta_path.read_text(encoding='utf-8').splitlines()
        ours = sorted(l.split()[1] for l in delta_lines if l.startswith('N '))
        (new_pack / 'ours.txt').write_text(
            '# the classes this pack adds (the N lines of its delta): hud-ask odexcheck --ours\n'
            + '\n'.join(ours) + '\n',
            encoding='utf-8',
        )

        ctx_path = new_pack / 'jmk' / f'{app_name}.ctx'
        ctx_n = len({ ' '.join(l.split()[:2]) for l in ctx_path.read_text(encoding='utf-8').splitlines() if l.strip() }) if ctx_path.is_file() else 0
        print(f'  pack built: new_classes={len(ours)}, ctx_methods={ctx_n}')

        # Preserve jmk.meta format
        old_meta = (pack_dir / 'jmk.meta').read_text(encoding='utf-8').splitlines()
        new_meta = []
        for l in old_meta:
            if l.startswith('new_classes='):
                new_meta.append(f'new_classes={len(ours)}')
            elif l.startswith('ctx_methods='):
                new_meta.append(f'ctx_methods={ctx_n}')
            else:
                new_meta.append(l)
        (new_pack / 'jmk.meta').write_text('\n'.join(new_meta) + '\n', encoding='utf-8')

        # Validate pack rules
        pack_mod.check_delta(pack_name, app_name, str(new_pack))

        # Verify porter device on NEEV stock + V040 stock!
        test_dz = td / 'verify.dz'
        test_rep = td / 'verify.json'
        r_ver = c.porter('device', str(new_pack), app_name, c.ODEX[app_name], c.stock_apk(app_name), str(test_dz), str(test_rep), c.FW)
        print(f'  verify NEEV V039: rc={r_ver.returncode} {r_ver.stdout.strip()}')
        if r_ver.returncode != 0 or 'conflicts 0 refs_differ 0' not in r_ver.stdout:
            raise SystemExit(f'{pack_name} NEEV verify failed:\n{r_ver.stdout}\n{r_ver.stderr}')

        # Copy updated pack files into repo pack_dir (keep existing fp zip if entries equal)
        for rel in [f'fp/{app_name}.zip', f'fp/{app_name}.ids', f'delta/{app_name}.delta',
                    f'ref/{app_name}.res', 'jmk.meta', 'ours.txt', f'jmk/{app_name}.ctx']:
            dst = pack_dir / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(new_pack / rel, dst)


def update_index():
    idx = []
    for n in sorted(c.PACKS):
        app = c.PACKS[n][0]
        pdir = PACKS / n
        need = []
        for pre in [''] + [f'fam/{f}/' for f in (sorted(os.listdir(pdir / 'fam')) if (pdir / 'fam').is_dir() else [])]:
            s = pdir / pre
            need += [pre + x for x in [
                f'fp/{app}.zip', f'fp/{app}.ids', f'delta/{app}.delta',
                f'ref/{app}.res', 'jmk.meta', 'ours.txt',
            ] + ([f'jmk/{app}.ctx'] if (s / 'jmk' / f'{app}.ctx').is_file() else [])]
        h = hashlib.sha256()
        for x in need:
            b = (pdir / x).read_bytes()
            h.update(x.encode() + b'\0' + b)
        idx.append(f'{n} {h.hexdigest()}')
    (PACKS / 'INDEX').write_text('\n'.join(idx) + '\n', encoding='utf-8')
    print('\n=== Updated packs/INDEX ===')
    print((PACKS / 'INDEX').read_text(encoding='utf-8').strip())


def sync_hook_modules():
    # the pack deltas changed: regenerate their hook modules (tools/jmk-autoplay-hud/porter/modules, PROCESS-FLOWS 6t "Hook modules"),
    # then hud-flow-checks.sh / hook_modules.py check say whether each droppable module still drops alone
    subprocess.check_call(['python3', '-I', str(ROOT / 'tools/jmk-autoplay-hud/porter/hook_modules.py'), 'sync', '--all'])


def main():
    with tempfile.TemporaryDirectory(prefix='h41-newsmali-') as ntd:
        java_files = [
            HUD / 'src/tbt/bar/com/jmk/hud/AaProto.java',
            HUD / 'src/tbt/bar/com/jmk/hud/AaReady.java',
            HUD / 'src/tbt/bar/com/jmk/hud/AaNavLive.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Alive.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Bar.java',
            HUD / 'src/tbt/bar/com/jmk/hud/BarOut.java',
            HUD / 'src/tbt/bar/com/jmk/hud/PhoneKey.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Trig.java',
            HUD / 'src/tbt/bar/com/jmk/hud/MainOwner.java',
            HUD / 'src/tbt/bar/com/jmk/hud/AaStopCleanup.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Out.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Near.java',
            HUD / 'src/tbt/bar/com/jmk/hud/TurnWait.java',
            HUD / 'src/tbt/bar/com/jmk/hud/FrameWait.java',
            HUD / 'src/tbt/bar/com/jmk/hud/CpDist.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Release.java',
            HUD / 'src/tbt/bar/com/jmk/hud/LaneStale.java',
            HUD / 'src/tbt/com/jmk/hud/RawLanes.java',
            HUD / 'src/tbt/com/jmk/hud/Evt.java',
            HUD / 'src/tbt/com/jmk/hud/Resub.java',
            HUD / 'src/tbt/turns/com/jmk/hud/Turns.java',
            HUD / 'src/tbt/turns/com/jmk/hud/TurnsOut.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Word.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Facility.java',
            HUD / 'src/tbt/bar/com/jmk/hud/HudList.java',
            HUD / 'src/tbt/bar/com/jmk/hud/SlanesNext.java',
            HUD / 'src/tbt/turns/com/jmk/hud/HudF2Nul.java',
            HUD / 'src/tbt/turns/com/jmk/hud/CpTurn.java',
            HUD / 'src/tbt/turns/com/jmk/hud/CpJunction.java',
            HUD / 'src/tbt/turns/com/jmk/hud/CpNavBridge.java',
            HUD / 'src/tbt/bar/com/jmk/hud/PhoneGate.java',   # 0.7.1: the HUD switch (6w)
            HUD / 'src/tbt/com/jmk/hud/TbtClear.java',
            HUD / 'src/tbt/turns/com/jmk/hud/CpFields.java',
            HUD / 'src/tbt/com/jmk/hud/Lanes.java',
            HUD / 'src/tbt/com/jmk/hud/TextLog.java',
            HUD / 'src/tbt/bar/com/jmk/hud/StockLanes.java',
            HUD / 'src/tbt/bar/com/jmk/hud/StockHold.java',
            HUD / 'src/tbt/bar/com/jmk/hud/LaneEngineV2.java',
            HUD / 'src/tbt/bar/com/jmk/hud/CpShadow.java',
            HUD / 'src/tbt/bar/com/jmk/hud/EffectCheck.java',
        ]
        java_files += [HUD / 'src/callout/jmkhud/link' / (c + '.java') for c in LINK_CLASSES]
        compile_java_to_smali(java_files, ntd)
        which = set(sys.argv[1:]) or {'HKMC_GPM', 'HKMC_DiPO.bridge', 'HKMC_DiPO.tbt'}
        if 'HKMC_GPM' in which:
            repack_one('HKMC_GPM', 'HKMC_GPM', wire_gpm, ntd)
        if 'HKMC_DiPO.bridge' in which:
            repack_one('HKMC_DiPO.bridge', 'HKMC_DiPO', wire_dipo, ntd)
        if 'HKMC_DiPO.tbt' in which:
            repack_one('HKMC_DiPO.tbt', 'HKMC_DiPO', wire_dipo_tbt, ntd)
        update_index()
        sync_hook_modules()


if __name__ == '__main__':
    main()
