#!/usr/bin/env python3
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
PACKS = Path(os.environ['NPORT_PACKS']) if os.environ.get('NPORT_PACKS') else (HUD / 'lp/package/tools/porter/packs')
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


LINK_CLASSES = ('HookClient', 'android/LocalSockets')


def copy_link_classes(src_dir, dst_dir):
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


PG = 'Lcom/jmk/hud/PhoneGate;'
_REG = re.compile(r'    \.registers (\d+)\n')


def _param_regs(sig):
    m = re.match(r'\.method ([a-z\- ]*?)[\w$<>]+\((.*?)\)', sig)
    if not m:
        raise SystemExit(f'h41_wire: cannot read {sig!r}')
    n = 0 if ' static ' in f' {m.group(1)} ' else 1
    for t in re.findall(r'\[*(?:L[^;]+;|[ZBSCIFJD])', m.group(2)):
        n += 2 if t in ('J', 'D') else 1
    return n


_PG_HEAD = re.compile(r'\n*    invoke-static \{[^}\n]*\}, Lcom/jmk/hud/PhoneGate;->\w+\([^)\n]*\)Z\n\n    move-result v0\n\n    if-eqz v0, :(\w+)\n\n'
                      r'(?:    (?!:)[^\n]*\n\n)*?    :\1\n')


def pg_head(text, sig, body, label):
    if text.count(sig + '\n') != 1:
        raise SystemExit(f'h41_wire: {label}: expected the method once, got {text.count(sig + chr(10))}')
    i = text.find(sig + '\n')
    e = text.find('\n.end method', i)
    m = _REG.search(text, i)
    if not m or m.start() > e:
        raise SystemExit(f'h41_wire: {label}: no .registers line')
    if int(m.group(1)) - _param_regs(sig) < 1:
        raise SystemExit(f'h41_wire: {label}: no free local register')
    rest, n = text[m.end():], 0
    while True:
        g = _PG_HEAD.match(rest)
        if not g:
            break
        rest, n = rest[g.end():], n + 1
    return text[:m.end()] + '\n' + body + rest


def pg_body(text, sig):
    if text.count(sig + '\n') != 1:
        raise SystemExit(f'h41_wire: method {sig!r}: expected once, got {text.count(sig + chr(10))}')
    i = text.find(sig + '\n')
    return i, text.find('\n.end method', i)


def pg_sub(text, pattern, repl, label):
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
    gf = Path(smali_dir) / 'com/leafia/kr/LeafiaGuide.smali'
    gs = gf.read_text(encoding='utf-8')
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
    if True:
        s = pg_head(s, '.method private sendLanes(Ljava/lang/String;)V', _ret('v0', 'cond_jmk_pg_lanes'), 'GPM sendLanes PhoneGate')
        s = pg_head(s, '.method private sendDestName()V',
                    f'    invoke-static {{}}, {PG}->offNoClear()Z\n\n'
                    '    move-result v0\n\n'
                    '    if-eqz v0, :cond_jmk_pg_dest\n\n'
                    '    const/4 v0, 0x0\n\n'
                    f'    iput-object v0, p0, {M}->mDestName:Ljava/lang/String;\n\n'
                    '    return-void\n\n'
                    '    :cond_jmk_pg_dest\n', 'GPM sendDestName PhoneGate')
        s = pg_head(s, '.method private sendClusterAhead(I)V', _ret('v0', 'cond_jmk_pg_ahead'), 'GPM sendClusterAhead PhoneGate')
        s = pg_head(s, '.method public updateTBTSubInfo()V', _ret('v0', 'cond_jmk_pg_sub'), 'GPM updateTBTSubInfo PhoneGate')
        s = pg_head(s, '.method private updateTPFlexibleDestinationName(Ljava/lang/String;)V', _ret('v0', 'cond_jmk_pg_fdest'),
                    'GPM updateTPFlexibleDestinationName PhoneGate')
        f.write_text(s, encoding='utf-8')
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
    pg_label_guide(smali_dir, 'GPM LeafiaGuide.label PhoneGate')
    gf = Path(smali_dir) / 'com/leafia/kr/LeafiaGuide.smali'
    gs = gf.read_text(encoding='utf-8')
    if 'Lcom/jmk/hud/Out;->aaRemainOwnedByNavi()Z' not in gs:
        gs = pg_head(gs, '.method static flushLabel(Lcom/leafia/kr/LeafiaGuide$Label;Ljava/lang/Object;Ljava/lang/String;)V',
                     '    const-string v0, "aa"\n\n'
                     '    invoke-virtual {v0, p2}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z\n\n'
                     '    move-result v0\n\n'
                     '    if-eqz v0, :cond_jmk_ldist_gpm\n\n'
                     '    invoke-static {}, Lcom/jmk/hud/Out;->aaRemainOwnedByNavi()Z\n\n'
                     '    move-result v0\n\n'
                     '    if-eqz v0, :cond_jmk_ldist_gpm\n\n'
                     '    iget-boolean v0, p0, Lcom/leafia/kr/LeafiaGuide$Label;->on:Z\n\n'
                     '    if-nez v0, :cond_jmk_ldist_gpm\n\n'
                     '    iget-boolean v0, p0, Lcom/leafia/kr/LeafiaGuide$Label;->pendingSet:Z\n\n'
                     '    if-nez v0, :cond_jmk_ldist_gpm\n\n'
                     '    sget-object v0, Lcom/leafia/kr/LeafiaGuide;->AA:Lcom/leafia/kr/LeafiaGuide$Pub;\n\n'
                     '    iget v1, v0, Lcom/leafia/kr/LeafiaGuide$Pub;->live:I\n\n'
                     '    const/4 v2, 0x1\n\n'
                     '    if-ne v1, v2, :cond_jmk_ldist_gpm\n\n'
                     '    iget-boolean v1, v0, Lcom/leafia/kr/LeafiaGuide$Pub;->shown:Z\n\n'
                     '    if-nez v1, :cond_jmk_ldist_gpm\n\n'
                     '    iget-boolean v1, v0, Lcom/leafia/kr/LeafiaGuide$Pub;->richBlocked:Z\n\n'
                     '    if-nez v1, :cond_jmk_ldist_gpm\n\n'
                     '    const/4 v0, 0x0\n\n'
                     '    iput-boolean v0, p0, Lcom/leafia/kr/LeafiaGuide$Label;->pendingClear:Z\n\n'
                     '    iput-boolean v0, p0, Lcom/leafia/kr/LeafiaGuide$Label;->on:Z\n\n'
                     '    return-void\n\n'
                     '    :cond_jmk_ldist_gpm\n', 'GPM LeafiaGuide.flushLabel StockLaneDist single-owner')
        si, se = pg_body(gs, '.method static sent(Lcom/leafia/kr/LeafiaGuide$Pub;Ljava/lang/Object;I)V')
        sbody = gs[si:se]
        sbody = pg_sub(sbody,
                       r'(    iget-object p2, p0, Lcom/leafia/kr/LeafiaGuide\$Pub;->label:Lcom/leafia/kr/LeafiaGuide\$Label;\n\n'
                       r'    invoke-static \{p0\}, Lcom/leafia/kr/LeafiaGuide;->laneMeters\(Lcom/leafia/kr/LeafiaGuide\$Pub;\)I\n\n'
                       r'    move-result v5\n\n'
                       r'    iget-object v6, p0, Lcom/leafia/kr/LeafiaGuide\$Pub;->role:Ljava/lang/String;\n\n'
                       r'    invoke-static \{p2, p1, v5, v6\}, Lcom/leafia/kr/LeafiaGuide;->label\(Lcom/leafia/kr/LeafiaGuide\$Label;Ljava/lang/Object;ILjava/lang/String;\)V\n)',
                       lambda m: (
                           '    iget-object p2, p0, Lcom/leafia/kr/LeafiaGuide$Pub;->label:Lcom/leafia/kr/LeafiaGuide$Label;\n\n'
                           '    invoke-static {p0}, Lcom/leafia/kr/LeafiaGuide;->laneMeters(Lcom/leafia/kr/LeafiaGuide$Pub;)I\n\n'
                           '    move-result v5\n\n'
                           '    if-nez v1, :cond_jmk_ldist_take\n\n'
                           '    if-gez v5, :cond_jmk_ldist_take\n\n'
                           '    sget-object v6, Lcom/leafia/kr/LeafiaGuide;->AA:Lcom/leafia/kr/LeafiaGuide$Pub;\n\n'
                           '    if-ne p0, v6, :cond_jmk_ldist_take\n\n'
                           '    invoke-static {}, Lcom/jmk/hud/Out;->aaRemainOwnedByNavi()Z\n\n'
                           '    move-result v6\n\n'
                           '    if-eqz v6, :cond_jmk_ldist_take\n\n'
                           '    iput-boolean v3, p2, Lcom/leafia/kr/LeafiaGuide$Label;->pendingClear:Z\n\n'
                           '    :cond_jmk_ldist_take\n'
                           '    iget-object v6, p0, Lcom/leafia/kr/LeafiaGuide$Pub;->role:Ljava/lang/String;\n\n'
                           '    invoke-static {p2, p1, v5, v6}, Lcom/leafia/kr/LeafiaGuide;->label(Lcom/leafia/kr/LeafiaGuide$Label;Ljava/lang/Object;ILjava/lang/String;)V\n'
                       ), 'GPM LeafiaGuide.sent AA phone takeover clear')
        gs = gs[:si] + sbody + gs[se:]
        gf.write_text(gs, encoding='utf-8')


U = 'Lcom/daudio/app/dipo/e/u;'
AK = f'    iget-object v0, p0, {U}->Ak:Lcom/hkmc/cluster/NavigationCluster;\n\n'


def wire_phone_gate_dipo(smali_dir, tbt):
    uf = Path(smali_dir) / 'com/daudio/app/dipo/e/u.smali'
    us = uf.read_text(encoding='utf-8')
    if 'PhoneGate;->' in us:
        return
    i, e = pg_body(us, '.method private declared-synchronized a(Ljava/lang/Integer;Ljava/lang/Object;)V')
    body = us[i:e]
    body = pg_sub(body,
                  re.escape(AK) + r'    if-eqz v0, (:cond_\w+)\n\n' + re.escape(AK) +
                  r'    invoke-virtual \{v0, v1\}, Lcom/hkmc/cluster/NavigationCluster;->updateTPFlexibleDestinationName\(',
                  lambda m: _skip('v0', m.group(1)) + m.group(0), 'DiPO u.a destination PhoneGate')
    body = pg_sub(body,
                  re.escape(AK) + r'    invoke-virtual \{v0, v2\}, Lcom/hkmc/cluster/NavigationCluster;->updateTPCrossroadName\(Lcom/hkmc/cluster/NavigationCluster\$CrossroadName;\)V\n\n'
                  r'    (:cond_\w+)\n',
                  lambda m: _skip('v0', m.group(1)) + m.group(0), 'DiPO u.a road name PhoneGate')
    if tbt:
        body = pg_sub(body,
                      r'(    :cond_\w+\n)(' + re.escape(AK) + r'    if-eqz v0, (:cond_\w+)\n\n    if-eqz v1, \3\n)',
                      lambda m: m.group(1) + f'    invoke-static {{}}, {PG}->off()Z\n\n    move-result v0\n\n    if-nez v0, {m.group(3)}\n\n' + m.group(2),
                      'DiPO.tbt u.a frame PhoneGate.off')
    us = us[:i] + body + us[e:]
    i, e = pg_body(us, '.method public static applyLanes(Ljava/lang/Object;)V')
    send = (r'    invoke-virtual \{v0, v2\}, Lcom/hkmc/cluster/NavigationCluster;->updateLaneInfo\(\[B\)V\n' if tbt else
            r'    invoke-static \{v2, v10, v11, v12, v13\}, Lcom/leafia/kr/LeafiaLane;->cp\(')
    body = pg_sub(us[i:e], r'(    (:cond_\w+)\n)(' + send + ')',
                  lambda m: m.group(1) + _ret('v1', 'cond_jmk_pg_lanes') + m.group(3), 'DiPO applyLanes PhoneGate')
    us = us[:i] + body + us[e:]
    uf.write_text(us, encoding='utf-8')
    if not tbt:
        pg_label_guide(smali_dir, 'DiPO LeafiaGuide.label PhoneGate')


def wire_cp_lane_dist_dipo(smali_dir):
    gf = Path(smali_dir) / 'com/leafia/kr/LeafiaGuide.smali'
    gs = gf.read_text(encoding='utf-8')
    if 'Lcom/jmk/hud/Out;->cpLaneDistOn()Z' in gs:
        return
    gs = pg_head(
        gs,
        '.method static laneMeters(Lcom/leafia/kr/LeafiaGuide$Pub;)I',
        '    sget-object v0, Lcom/leafia/kr/LeafiaGuide;->CP:Lcom/leafia/kr/LeafiaGuide$Pub;\n\n'
        '    if-ne p0, v0, :cond_jmk_cpldist_keep\n\n'
        '    invoke-static {}, Lcom/jmk/hud/Out;->cpLaneDistOn()Z\n\n'
        '    move-result v0\n\n'
        '    if-nez v0, :cond_jmk_cpldist_keep\n\n'
        '    const/4 p0, -0x1\n\n'
        '    return p0\n\n'
        '    :cond_jmk_cpldist_keep\n',
        'DiPO LeafiaGuide.laneMeters CP hide',
    )
    si, se = pg_body(gs, '.method static sent(Lcom/leafia/kr/LeafiaGuide$Pub;Ljava/lang/Object;I)V')
    sbody = gs[si:se]
    sbody = pg_sub(
        sbody,
        r'(    iget-object p2, p0, Lcom/leafia/kr/LeafiaGuide\$Pub;->label:Lcom/leafia/kr/LeafiaGuide\$Label;\n\n'
        r'    invoke-static \{p0\}, Lcom/leafia/kr/LeafiaGuide;->laneMeters\(Lcom/leafia/kr/LeafiaGuide\$Pub;\)I\n\n'
        r'    move-result v5\n\n'
        r'    iget-object v6, p0, Lcom/leafia/kr/LeafiaGuide\$Pub;->role:Ljava/lang/String;\n\n'
        r'    invoke-static \{p2, p1, v5, v6\}, Lcom/leafia/kr/LeafiaGuide;->label\(Lcom/leafia/kr/LeafiaGuide\$Label;Ljava/lang/Object;ILjava/lang/String;\)V\n)',
        lambda m: (
            '    iget-object p2, p0, Lcom/leafia/kr/LeafiaGuide$Pub;->label:Lcom/leafia/kr/LeafiaGuide$Label;\n\n'
            '    invoke-static {p0}, Lcom/leafia/kr/LeafiaGuide;->laneMeters(Lcom/leafia/kr/LeafiaGuide$Pub;)I\n\n'
            '    move-result v5\n\n'
            '    if-nez v1, :cond_jmk_cpldist_take\n\n'
            '    if-gez v5, :cond_jmk_cpldist_take\n\n'
            '    sget-object v6, Lcom/leafia/kr/LeafiaGuide;->CP:Lcom/leafia/kr/LeafiaGuide$Pub;\n\n'
            '    if-ne p0, v6, :cond_jmk_cpldist_take\n\n'
            '    iput-boolean v3, p2, Lcom/leafia/kr/LeafiaGuide$Label;->pendingClear:Z\n\n'
            '    :cond_jmk_cpldist_take\n'
            '    iget-object v6, p0, Lcom/leafia/kr/LeafiaGuide$Pub;->role:Ljava/lang/String;\n\n'
            '    invoke-static {p2, p1, v5, v6}, Lcom/leafia/kr/LeafiaGuide;->label(Lcom/leafia/kr/LeafiaGuide$Label;Ljava/lang/Object;ILjava/lang/String;)V\n'
        ),
        'DiPO LeafiaGuide.sent CP one-time clear',
    )
    gs = gs[:si] + sbody + gs[se:]
    gf.write_text(gs, encoding='utf-8')


AA_READY = 'Lcom/jmk/hud/AaReady;->unanswered(Ljava/lang/Object;Ljava/lang/String;)Z'
_AA_WE = 'Lcom/google/android/projection/protocol/WirelessExplorer;'


def wire_aa_ready(smali_dir):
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


def wire_gpm_bt_rereg(smali_dir):
    rx_files = [p for p in Path(smali_dir).rglob('*.smali')
                if 'ACTION_BTCM_HFP_STATE_CHANGED :: CONNECTED' in p.read_text(encoding='utf-8', errors='ignore')]
    if len(rx_files) != 1:
        raise RuntimeError(f'GPM wire_gpm_bt_rereg: expected 1 BTCM_HFP receiver smali, found {len(rx_files)}')
    rf = rx_files[0]
    rs = rf.read_text(encoding='utf-8')
    if 'Lcom/jmk/hud/GpmBtRereg;->onHfpConnected' not in rs:
        m_cls = re.search(r'(?m)^\.class\b.*?(L[^;\s]+;)', rs)
        m_fld = re.search(r'(?m)^\.field\b[^\n]*\s(\w+):(Lcom/google/android/projection/sink/[^;\s]+;)', rs)
        if not m_cls or not m_fld:
            raise RuntimeError(f'GPM wire_gpm_bt_rereg: cannot find outer BluetoothExplorer field in {rf}')
        rx_cls, fld_name, fld_type = m_cls.group(1), m_fld.group(1), m_fld.group(2)
        pat = (r'(    const-string (v\d+), "ACTION_BTCM_HFP_STATE_CHANGED :: CONNECTED"\n\n'
               r'    invoke-static \{v\d+, \2\}, L[^;]+;->d\(Ljava/lang/String;Ljava/lang/String;\)V\n)')
        hits = list(re.finditer(pat, rs))
        if len(hits) != 1:
            raise RuntimeError(f'GPM wire_gpm_bt_rereg: expected 1 CONNECTED log site in {rf}, found {len(hits)}')
        m = hits[0]
        reg = m.group(2)
        inj = (f'\n    iget-object {reg}, p0, {rx_cls}->{fld_name}:{fld_type}\n\n'
               f'    invoke-static {{{reg}, p1}}, Lcom/jmk/hud/GpmBtRereg;->onHfpConnected(Ljava/lang/Object;Landroid/content/Context;)V\n')
        rs = rs[:m.end()] + inj + rs[m.end():]
        rf.write_text(rs, encoding='utf-8')
    cb_files = [p for p in Path(smali_dir).rglob('*.smali')
                if re.search(r'(?m)^\.method [^\n]*\bonMobisBTCallStatus\(II\)V$', p.read_text(encoding='utf-8', errors='ignore'))]
    if len(cb_files) != 1:
        raise RuntimeError(f'GPM wire_gpm_bt_rereg: expected 1 onMobisBTCallStatus smali, found {len(cb_files)}')
    cf = cb_files[0]
    cs = cf.read_text(encoding='utf-8')
    if 'Lcom/jmk/hud/GpmBtRereg;->onCallStatus(I)V' not in cs:
        m_hdr = re.search(r'(?m)^(\.method [^\n]*\bonMobisBTCallStatus\(II\)V)$', cs)
        if not m_hdr:
            raise RuntimeError(f'GPM wire_gpm_bt_rereg: missing onMobisBTCallStatus header in {cf}')
        i, e = pg_body(cs, m_hdr.group(1))
        body, n = re.subn(
            r'(?m)^    return-void$',
            '    invoke-static {p1}, Lcom/jmk/hud/GpmBtRereg;->onCallStatus(I)V\n\n    return-void',
            cs[i:e],
        )
        if n < 1:
            raise RuntimeError(f'GPM wire_gpm_bt_rereg: missing return-void in onMobisBTCallStatus ({cf})')
        cs = cs[:i] + body + cs[e:]
        cf.write_text(cs, encoding='utf-8')
    sf = Path(smali_dir) / 'com/google/android/projection/service/GalConnectionSession.smali'
    if not sf.is_file():
        raise RuntimeError(f'GPM wire_gpm_bt_rereg: missing {sf}')
    ss = sf.read_text(encoding='utf-8')
    if 'Lcom/jmk/hud/GpmBtRereg;->onIdleCheck()V' not in ss:
        i, e = pg_body(ss, '.method public final finalizeGal(Z)V')
        body = replace_once(
            ss[i:e],
            '    invoke-direct {p0}, Lcom/google/android/projection/service/GalConnectionSession;->clearSession()V\n',
            '    invoke-direct {p0}, Lcom/google/android/projection/service/GalConnectionSession;->clearSession()V\n\n'
            '    invoke-static {}, Lcom/jmk/hud/GpmBtRereg;->onIdleCheck()V\n',
            'GPM GalConnectionSession.finalizeGal GpmBtRereg.onIdleCheck',
        )
        ss = ss[:i] + body + ss[e:]
        sf.write_text(ss, encoding='utf-8')
    grf = Path(smali_dir) / 'com/google/android/projection/service/GalReceiverService.smali'
    if not grf.is_file():
        raise RuntimeError(f'GPM wire_gpm_bt_rereg: missing {grf}')
    grs = grf.read_text(encoding='utf-8')
    if 'Lcom/jmk/hud/GpmBtRereg;->onGpmStatus(I)V' not in grs:
        i, e = pg_body(grs, '.method public final setGpmStatus(I)V')
        body, n = re.subn(
            r'(?m)^    return-void$',
            '    invoke-static {p1}, Lcom/jmk/hud/GpmBtRereg;->onGpmStatus(I)V\n\n    return-void',
            grs[i:e],
        )
        if n < 1:
            raise RuntimeError(f'GPM wire_gpm_bt_rereg: missing return-void in setGpmStatus ({grf})')
        grs = grs[:i] + body + grs[e:]
        grf.write_text(grs, encoding='utf-8')


def _strip_first_play(smali_dir):
    hud_dir = Path(smali_dir) / 'com/jmk/hud'
    if hud_dir.is_dir():
        for p in list(hud_dir.glob('FirstPlay*.smali')):
            p.unlink()
    pat_block = re.compile(
        r'\n*    invoke-static \{[^}\n]*\}, Lcom/jmk/hud/FirstPlay;->cpBlock(?:Mode)?Play\([^)\n]*\)Z\n\n'
        r'    move-result v0\n\n    if-eqz v0, :(\w+)\n\n    return-void\n\n    :\1\n')
    pat_aaplay = re.compile(
        r'\n*    invoke-static \{p2\}, Lcom/jmk/hud/FirstPlay;->aaPlay\(Z\)Z\n\n    move-result p2\n\n')
    pat_void = re.compile(
        r'\n*    invoke-static \{[^}\n]*\}, Lcom/jmk/hud/FirstPlay;->\w+\([^)\n]*\)V\n\n')
    for f in Path(smali_dir).rglob('*.smali'):
        s = f.read_text(encoding='utf-8', errors='ignore')
        if 'Lcom/jmk/hud/FirstPlay;' not in s:
            continue
        s2 = pat_block.sub('\n', s)
        s2 = pat_aaplay.sub('\n', s2)
        s2 = pat_void.sub('\n', s2)
        if 'Lcom/jmk/hud/FirstPlay;' in s2:
            raise SystemExit(f'h41_wire: _strip_first_play left FirstPlay reference in {f}')
        f.write_text(s2, encoding='utf-8')


def _head_once_in_method(text, sig, inject, label):
    if text.count(sig + '\n') != 1:
        raise SystemExit(f'h41_wire: {label}: expected {sig!r} once, got {text.count(sig + chr(10))}')
    i = text.find(sig + '\n')
    e = text.find('\n.end method', i)
    if e < 0:
        raise SystemExit(f'h41_wire: {label}: missing .end method')
    if inject.strip() in text[i:e]:
        return text
    m = _REG.search(text, i)
    if not m or m.start() > e:
        raise SystemExit(f'h41_wire: {label}: no .registers line')
    return text[:m.end()] + '\n' + inject + text[m.end():]


def wire_first_play_gpm(smali_dir):
    if os.environ.get('JMK_NO_FIRST_PLAY') == '1':
        _strip_first_play(smali_dir)
        return
    grf = Path(smali_dir) / 'com/google/android/projection/service/GalReceiverService.smali'
    if not grf.is_file():
        raise SystemExit(f'h41_wire: wire_first_play_gpm missing {grf}')
    s = grf.read_text(encoding='utf-8')
    fp = 'Lcom/jmk/hud/FirstPlay;'

    s = _head_once_in_method(s, '.method public final onConnected()V',
                             f'    invoke-static {{}}, {fp}->aaSessionStart()V\n\n', 'GPM FirstPlay onConnected')
    s = _head_once_in_method(s, '.method public final onDisconnected(Z)V',
                             f'    invoke-static {{}}, {fp}->aaSessionEnd()V\n\n', 'GPM FirstPlay onDisconnected')
    s = _head_once_in_method(s, '.method public final declared-synchronized startSessionDisconnected(I)V',
                             f'    invoke-static {{}}, {fp}->aaSessionEnd()V\n\n', 'GPM FirstPlay startSessionDisconnected')
    s = _head_once_in_method(s, '.method private receiveShortcutFromModeManager(Landroid/content/Intent;)V',
                             f'    invoke-static {{p1}}, {fp}->aaShortcut(Landroid/content/Intent;)V\n\n', 'GPM FirstPlay receiveShortcut')
    s = _head_once_in_method(s, '.method private onStartMusicCommand(ZZ)V',
                             f'    invoke-static {{p2}}, {fp}->aaPlay(Z)Z\n\n    move-result p2\n\n', 'GPM FirstPlay onStartMusicCommand')
    grf.write_text(s, encoding='utf-8')

    mc_files = [p for p in Path(smali_dir).rglob('*.smali')
                if '"Not Gpm Mode, AA TOP OSD Cancel!"' in p.read_text(encoding='utf-8', errors='ignore')]
    if len(mc_files) != 1:
        raise SystemExit(f'h41_wire: wire_first_play_gpm: expected 1 onModeChanged smali, got {len(mc_files)}')
    mcs = mc_files[0].read_text(encoding='utf-8')
    mcs = _head_once_in_method(mcs, '.method public onModeChanged(I)V',
                               f'    invoke-static {{p1}}, {fp}->aaModeChanged(I)V\n\n', 'GPM FirstPlay onModeChanged')
    mc_files[0].write_text(mcs, encoding='utf-8')

    afm = Path(smali_dir) / 'com/google/android/projection/sink/audio/AudioFocusManager.smali'
    if not afm.is_file():
        raise SystemExit(f'h41_wire: wire_first_play_gpm missing {afm}')
    afs = afm.read_text(encoding='utf-8')
    afs = _head_once_in_method(afs, '.method public declared-synchronized onAudioFocusRequest(I)V',
                               f'    invoke-static {{p1}}, {fp}->aaPhoneFocus(I)V\n\n', 'GPM FirstPlay onAudioFocusRequest')
    afm.write_text(afs, encoding='utf-8')

    rc_files = [p for p in Path(smali_dir).rglob('*.smali')
                if '"RemoteCommandHandler has msg is null"' in p.read_text(encoding='utf-8', errors='ignore')]
    if len(rc_files) != 1:
        raise SystemExit(f'h41_wire: wire_first_play_gpm: expected 1 RemoteCommandHandler smali, got {len(rc_files)}')
    rcs = rc_files[0].read_text(encoding='utf-8')
    rcs = _head_once_in_method(rcs, '.method public handleMessage(Landroid/os/Message;)V',
                               f'    invoke-static {{}}, {fp}->aaUserMediaKey()V\n\n', 'GPM FirstPlay RemoteCommandHandler')
    rc_files[0].write_text(rcs, encoding='utf-8')


def wire_first_play_dipo(smali_dir):
    if os.environ.get('JMK_NO_FIRST_PLAY') == '1':
        _strip_first_play(smali_dir)
        return
    fp = 'Lcom/jmk/hud/FirstPlay;'

    mf = Path(smali_dir) / 'com/daudio/app/dipo/e/m.smali'
    if not mf.is_file():
        raise SystemExit(f'h41_wire: wire_first_play_dipo missing {mf}')
    ms = mf.read_text(encoding='utf-8')
    ms = _head_once_in_method(ms, '.method public final onSessionCreated()V',
                              f'    invoke-static {{}}, {fp}->cpSessionStart()V\n\n', 'DiPO FirstPlay onSessionCreated')
    ms = _head_once_in_method(ms, '.method public final onSessionFailed()V',
                              f'    invoke-static {{}}, {fp}->cpSessionEnd()V\n\n', 'DiPO FirstPlay onSessionFailed')
    ms = _head_once_in_method(ms, '.method public final onSessionFinalized(Lcom/daudio/app/dipo/telechips/CarPlayTransportType;)V',
                              f'    invoke-static {{}}, {fp}->cpSessionEnd()V\n\n', 'DiPO FirstPlay onSessionFinalized')
    mf.write_text(ms, encoding='utf-8')

    df = Path(smali_dir) / 'com/daudio/app/dipo/service/DipoService.smali'
    if not df.is_file():
        raise SystemExit(f'h41_wire: wire_first_play_dipo missing {df}')
    ds = df.read_text(encoding='utf-8')
    if 'FirstPlay;->cpBlockModePlay' in ds:
        ds = re.sub(
            r'\n*    invoke-static \{\}, Lcom/jmk/hud/FirstPlay;->cpBlockModePlay\(\)Z\n\n'
            r'    move-result v0\n\n    if-eqz v0, :(\w+)\n\n    return-void\n\n    :\1\n',
            '\n', ds)
    ds = _head_once_in_method(ds, '.method public onStartCommand(Landroid/content/Intent;II)I',
                              f'    invoke-static {{p1}}, {fp}->cpStartCommand(Landroid/content/Intent;)V\n\n',
                              'DiPO FirstPlay onStartCommand')
    mc_hits = [m for m in re.finditer(r'\.method [^\n]+\n.*?\n\.end method', ds, re.S)
               if '"onMode_changed() : changedMode = "' in m.group(0)]
    if not mc_hits:
        raise SystemExit('h41_wire: DiPO FirstPlay onMode_changed: expected >=1 hit, got 0')
    inj_mc = f'    invoke-static {{p1}}, {fp}->cpModeChangedIntent(Landroid/content/Intent;)V\n\n'
    for mm in reversed(mc_hits):
        body = mm.group(0)
        if inj_mc.strip() in body:
            continue
        mr = _REG.search(body)
        if not mr:
            raise SystemExit('h41_wire: DiPO FirstPlay onMode_changed: no .registers')
        body2 = body[:mr.end()] + '\n' + inj_mc + body[mr.end():]
        ds = ds[:mm.start()] + body2 + ds[mm.end():]
    k_hits = [m for m in re.finditer(r'\.method [^\n]+\(Z\)V\n.*?\n\.end method', ds, re.S)
              if '"play() isImmediatelyPlay : "' in m.group(0)]
    if len(k_hits) != 1:
        raise SystemExit(f'h41_wire: DiPO FirstPlay k(Z)V: expected 1 hit, got {len(k_hits)}')
    mm = k_hits[0]
    body = mm.group(0)
    inj_k = (f'    invoke-static {{p1}}, {fp}->cpBlockPlay(Z)Z\n\n'
             '    move-result v0\n\n'
             '    if-eqz v0, :cond_jmk_fp_play\n\n'
             '    return-void\n\n'
             '    :cond_jmk_fp_play\n')
    if 'FirstPlay;->cpBlockPlay(Z)Z' not in body:
        mr = _REG.search(body)
        if not mr:
            raise SystemExit('h41_wire: DiPO FirstPlay k(Z)V: no .registers')
        body2 = body[:mr.end()] + '\n' + inj_k + body[mr.end():]
        ds = ds[:mm.start()] + body2 + ds[mm.end():]
    ps_hits = [m for m in re.finditer(r'\.method [^\n]+\n.*?\n\.end method', ds, re.S)
               if '"onMediaReceivePlayStatus() invalid sourceTYpe : "' in m.group(0)]
    if len(ps_hits) != 1:
        raise SystemExit(f'h41_wire: DiPO FirstPlay onMediaReceivePlayStatus: expected 1 hit, got {len(ps_hits)}')
    mm = ps_hits[0]
    body = mm.group(0)
    inj_ps = f'    invoke-static {{p1}}, {fp}->cpPlayStatus(I)V\n\n'
    if inj_ps.strip() not in body:
        mr = _REG.search(body)
        if not mr:
            raise SystemExit('h41_wire: DiPO FirstPlay onMediaReceivePlayStatus: no .registers')
        body2 = body[:mr.end()] + '\n' + inj_ps + body[mr.end():]
        ds = ds[:mm.start()] + body2 + ds[mm.end():]
    up_hits = [m for m in re.finditer(r'\.method [^\n]+\n.*?\n\.end method', ds, re.S)
               if 'CarPlayConsumer;->Play' in m.group(0) and 'Ljava/lang/Thread;->sleep(J)V' in m.group(0)]
    if not up_hits:
        raise SystemExit('h41_wire: DiPO FirstPlay userPlay: expected >=1 hit, got 0')
    inj_up = f'    invoke-static {{}}, {fp}->cpUserPlay()V\n\n'
    for mm in reversed(up_hits):
        body = mm.group(0)
        if inj_up.strip() in body:
            continue
        mr = _REG.search(body)
        if not mr:
            raise SystemExit('h41_wire: DiPO FirstPlay userPlay: no .registers')
        body2 = body[:mr.end()] + '\n' + inj_up + body[mr.end():]
        ds = ds[:mm.start()] + body2 + ds[mm.end():]
    vr_hits = [m for m in re.finditer(r'\.method static synthetic [^\n]+\n.*?\n\.end method', ds, re.S)
               if '"runVRMediaCommand mDipoPlayer is null"' in m.group(0)]
    if len(vr_hits) != 1:
        raise SystemExit(f'h41_wire: DiPO FirstPlay runVRMediaCommand: expected 1 live static synthetic hit, got {len(vr_hits)}')
    for mm in reversed(vr_hits):
        body = mm.group(0)
        if inj_up.strip() in body:
            continue
        mr = _REG.search(body)
        if not mr:
            raise SystemExit('h41_wire: DiPO FirstPlay runVRMediaCommand: no .registers')
        body2 = body[:mr.end()] + '\n' + inj_up + body[mr.end():]
        ds = ds[:mm.start()] + body2 + ds[mm.end():]
    df.write_text(ds, encoding='utf-8')

    bb_files = [p for p in Path(smali_dir).rglob('*.smali')
                if '"onModeChanged modeType is :"' in p.read_text(encoding='utf-8', errors='ignore')]
    if len(bb_files) != 1:
        raise SystemExit(f'h41_wire: DiPO FirstPlay bb.onModeChanged: expected 1 hit, got {len(bb_files)}')
    bbs = bb_files[0].read_text(encoding='utf-8')
    bbs = _head_once_in_method(bbs, '.method public final onModeChanged(I)V',
                               f'    invoke-static {{p1}}, {fp}->cpModeChanged(I)V\n\n', 'DiPO FirstPlay bb.onModeChanged')
    bb_files[0].write_text(bbs, encoding='utf-8')


def wire_gpm(smali_dir, new_smali_dir):
    copied = copy_smali_classes(new_smali_dir, smali_dir, (
        'MainOwner', 'AaStopCleanup', 'IgpeDiag', 'AaOemMute', 'AaOemMuteHost', 'HudF2Nul', 'Out', 'Turns', 'Near', 'CpDist', 'Release', 'AaProto',
        'TurnsOut', 'Word', 'Facility',
        'HudList',
        'PhoneGate', 'TbtClear',
        'LaneStale',
        'CpJunction',
        'SlanesNext',
        'AaReady',
        'AaNavLive',
        'GpmBtRereg',
        'Alive', 'Bar', 'BarOut',
        'PhoneKey', 'Trig',
        'TextLog',
        'TurnWait', 'FrameWait',
        'EffectCheck',
        'FirstPlay',
    ))
    if os.environ.get('JMK_NO_FIRST_PLAY') == '1':
        copied = [c for c in copied if not c.startswith('FirstPlay')]
        for p in list((Path(smali_dir) / 'com/jmk/hud').glob('FirstPlay*.smali')):
            p.unlink()
    print(f'  GPM copied smali: {copied}')
    wire_aa_ready(smali_dir)
    wire_gpm_bt_rereg(smali_dir)
    wire_first_play_gpm(smali_dir)
    f = Path(smali_dir) / 'com/google/android/projection/sink/navigation/GpmNaviTBTManager.smali'
    s = f.read_text(encoding='utf-8')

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

    if 'Release;->seenAa' not in s:
        s = replace_once(
            s,
            '    invoke-static {v0}, Lcom/jmk/hud/Release;->seen(Ljava/lang/Object;)V\n',
            '    invoke-static {p0}, Lcom/jmk/hud/Release;->seenAa(Ljava/lang/Object;)V\n\n'
            '    invoke-static {v0}, Lcom/jmk/hud/Release;->seen(Ljava/lang/Object;)V\n',
            'GPM updateTBTInfo Release.seenAa',
        )

    if 'TurnsOut;->aaStatus' not in s:
        s = replace_once(
            s,
            '    invoke-static {p0, p1}, Lcom/jmk/hud/AaEnd;->status(Ljava/lang/Object;I)V\n',
            '    invoke-static {p0, p1}, Lcom/jmk/hud/AaEnd;->status(Ljava/lang/Object;I)V\n\n'
            '    invoke-static {p0, p1}, Lcom/jmk/hud/TurnsOut;->aaStatus(Ljava/lang/Object;I)V\n',
            'GPM onStatus TurnsOut.aaStatus (hud_reclr)',
        )
    if 'SlanesNext;->status' not in s:
        s = replace_once(
            s,
            '    invoke-static {p0, p1}, Lcom/jmk/hud/TurnsOut;->aaStatus(Ljava/lang/Object;I)V\n',
            '    invoke-static {p0, p1}, Lcom/jmk/hud/TurnsOut;->aaStatus(Ljava/lang/Object;I)V\n\n'
            '    invoke-static {p1}, Lcom/jmk/hud/SlanesNext;->status(I)V\n',
            'GPM onStatus SlanesNext.status',
        )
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
    if 'SlanesNext;->release' not in s:
        s = replace_once(
            s,
            '    invoke-static {p0}, Lcom/jmk/hud/AaEnd;->release(Ljava/lang/Object;)V\n',
            '    invoke-static {p0}, Lcom/jmk/hud/AaEnd;->release(Ljava/lang/Object;)V\n\n'
            '    invoke-static {}, Lcom/jmk/hud/SlanesNext;->release()V\n',
            'GPM releaseGuidance SlanesNext.release',
        )
    if 'SlanesNext;->cur' not in s:
        s = replace_once(
            s,
            '    invoke-static {v0, v1, v4, v7}, Lcom/leafia/kr/LeafiaGuide;->aaTbt(Ljava/lang/Object;IFI)V\n',
            '    invoke-static {v0, v1, v4, v7}, Lcom/leafia/kr/LeafiaGuide;->aaTbt(Ljava/lang/Object;IFI)V\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/SlanesNext;->cur(Ljava/lang/Object;)V\n',
            'GPM updateTBTInfo SlanesNext.cur',
        )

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
    # AGPL-3.0 (see LICENSE and NOTICE.md).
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
    if 'SlanesNext;->ahead' not in s:
        s = replace_once(
            s,
            '    invoke-static {v2}, Lcom/jmk/hud/HudList;->aaNext(I)V\n',
            '    invoke-static {v2}, Lcom/jmk/hud/HudList;->aaNext(I)V\n\n'
            '    invoke-static {p0}, Lcom/jmk/hud/SlanesNext;->ahead(Ljava/lang/Object;)V\n',
            'GPM sendClusterAhead SlanesNext.ahead',
        )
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
        a, e = pg_body(s, '.method private clearHudExtras()V')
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

    tf = Path(smali_dir) / 'com/leafia/kr/LeafiaTurn.smali'
    if tf.is_file():
        ts = tf.read_text(encoding='utf-8')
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

    wire_phone_gate_gpm(smali_dir)


def wire_dipo(smali_dir, new_smali_dir):
    copied = copy_smali_classes(new_smali_dir, smali_dir, (
        'CpTurn', 'CpJunction', 'CpNavBridge', 'HudF2Nul', 'MainOwner',
        'Out', 'Turns', 'Near', 'CpDist', 'RawLanes', 'Evt', 'Release',
        'TurnsOut', 'Word', 'Facility',
        'LaneStale',
        'Resub',
        'HudList',
        'PhoneGate', 'TbtClear',
        'CpFields',
        'Trig',
        'Alive', 'Bar', 'BarOut',
        'TextLog',
        'TurnWait', 'FrameWait',
        'Lanes', 'StockLanes', 'StockHold', 'StockLaneDist', 'LaneEngineV2', 'CpShadow',
        'EffectCheck',
        'CpSplitW', 'CpScale',
        'FirstPlay',
    ))
    if os.environ.get('JMK_NO_FIRST_PLAY') == '1':
        copied = [c for c in copied if not c.startswith('FirstPlay')]
        for p in list((Path(smali_dir) / 'com/jmk/hud').glob('FirstPlay*.smali')):
            p.unlink()
    print(f'  DiPO copied smali: {copied}')
    copy_link_classes(new_smali_dir, smali_dir)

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

    uf = Path(smali_dir) / 'com/daudio/app/dipo/e/u.smali'
    us = uf.read_text(encoding='utf-8')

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
    if '.method public static jmkAm(' not in us:
        us = us.rstrip() + (
            '\n\n.method public static jmkAm(Lcom/daudio/app/dipo/e/u;)Ljava/util/LinkedHashMap;\n'
            '    .registers 2\n\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/u;->Am:Ljava/util/LinkedHashMap;\n\n'
            '    return-object v0\n'
            '.end method\n'
        )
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
    if '.method public static jmkBa(' not in cs:
        cs = cs.rstrip() + (
            '\n\n.method public static jmkBa(Lcom/daudio/app/dipo/e/c;)I\n'
            '    .registers 2\n\n'
            '    iget v0, p0, Lcom/daudio/app/dipo/e/c;->ba:I\n\n'
            '    return v0\n'
            '.end method\n'
        )
    cf.write_text(cs, encoding='utf-8')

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
    if '.method public static jmkAngles(' not in vs:
        vs = vs.rstrip() + (
            '\n\n.method public static jmkAngles(Lcom/daudio/app/dipo/e/v;)[I\n'
            '    .registers 2\n\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/v;->DT:[I\n\n'
            '    return-object v0\n'
            '.end method\n'
        )
    vf.write_text(vs, encoding='utf-8')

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

    wire_phone_gate_dipo(smali_dir, tbt=False)
    wire_cp_lane_dist_dipo(smali_dir)
    wire_cp_split_w(smali_dir)
    wire_cp_scale(smali_dir)
    wire_first_play_dipo(smali_dir)


def wire_cp_scale(smali_dir):
    imf = Path(smali_dir) / 'com/daudio/app/dipo/e/a/i.smali'
    ims = imf.read_text(encoding='utf-8')
    if 'CpScale;->syncSplit' not in ims:
        hits = []
        for mm in re.finditer(r'\.method public final (\w+)\(\)I\n.*?\n\.end method', ims, re.S):
            mb = mm.group(0)
            if 'isSupportWirelessCarPlay()Z' in mb and 'const/16 v2, 0x780' in mb and 'const/16 v0, 0x500' in mb:
                hits.append(mm)
        if len(hits) != 1:
            raise SystemExit(f'{imf}: expected 1 CarPlay split-width method for CpScale, found {len(hits)}')
        mm = hits[0]
        body = mm.group(0)
        m_ss = re.search(
            r'invoke-static \{\}, Lcom/daudio/app/dipo/service/DipoService;->(\w+)\(\)Lcom/daudio/app/dipo/service/DipoService;\n\n'
            r'    move-result-object v0\n\n'
            r'    invoke-virtual \{v0\}, Lcom/daudio/app/dipo/service/DipoService;->(\w+)\(\)Z',
            body)
        if not m_ss:
            raise SystemExit(f'{imf}: missing DipoService split getter in {mm.group(1)}')
        inst_m, split_m = m_ss.group(1), m_ss.group(2)
        pat = (
            '    invoke-virtual {v0}, Lcom/daudio/app/dipo/i/e;->isSupportWirelessCarPlay()Z\n\n'
            '    move-result v0\n'
        )
        inject = (
            f'    invoke-static {{}}, Lcom/daudio/app/dipo/service/DipoService;->{inst_m}()Lcom/daudio/app/dipo/service/DipoService;\n\n'
            '    move-result-object v2\n\n'
            '    const/4 v3, 0x0\n\n'
            '    if-eqz v2, :jmk_cps_noss\n\n'
            f'    invoke-virtual {{v2}}, Lcom/daudio/app/dipo/service/DipoService;->{split_m}()Z\n\n'
            '    move-result v3\n\n'
            '    :jmk_cps_noss\n'
            '    iget v2, v1, Landroid/util/DisplayMetrics;->widthPixels:I\n\n'
            '    iget v0, v1, Landroid/util/DisplayMetrics;->heightPixels:I\n\n'
            '    invoke-static {v3, v2, v0}, Lcom/jmk/hud/CpScale;->syncSplit(ZII)V\n\n'
            '    iget-object v0, p0, Lcom/daudio/app/dipo/e/a/i;->E:Lcom/daudio/app/dipo/i/e;\n\n'
        )
        body2 = replace_once(
            body, pat,
            inject + pat,
            f'DiPO e/a/i.{mm.group(1)} CpScale.syncSplit',
        )
        imf.write_text(ims[:mm.start()] + body2 + ims[mm.end():], encoding='utf-8')

    mf = Path(smali_dir) / 'com/daudio/app/dipo/e/m.smali'
    if mf.is_file():
        ms = mf.read_text(encoding='utf-8')
        hooks = [
            ('.method public final onSessionCreated()V', 'onSessionBegin'),
            ('.method public final onScreenStarted()V', 'onScreenStarted'),
            ('.method public final onSessionFailed()V', 'onSessionFailed'),
            ('.method public final onSessionFinalized(Lcom/daudio/app/dipo/telechips/CarPlayTransportType;)V', 'onSessionFinalized'),
        ]
        for sig, target_m in hooks:
            call = f'    invoke-static {{}}, Lcom/jmk/hud/CpScale;->{target_m}()V'
            if call in ms:
                continue
            idx = ms.find(sig)
            if idx < 0:
                raise SystemExit(f'{mf}: missing {sig} for CpScale')
            end = ms.find('\n.end method', idx)
            body = ms[idx:end]
            m_reg = re.search(r'(\n    \.registers \d+\n)', body)
            if not m_reg:
                raise SystemExit(f'{mf}: missing .registers in {sig}')
            pos = m_reg.end()
            body2 = body[:pos] + '\n' + call + '\n' + body[pos:]
            ms = ms[:idx] + body2 + ms[end:]
        mf.write_text(ms, encoding='utf-8')


def wire_cp_split_w(smali_dir):
    imf = Path(smali_dir) / 'com/daudio/app/dipo/e/a/i.smali'
    ims = imf.read_text(encoding='utf-8')
    if 'CpSplitW;->wirelessSkip' not in ims:
        m_full = re.search(
            r'const-string v\d+, "getLCDPhysicalSize\(\) SS On : physical_width_ssoff : "\n.*?'
            r'invoke-virtual \{p0\}, Lcom/daudio/app/dipo/e/a/i;->(\w+)\(\)I',
            ims, re.S)
        m_cur = re.search(
            r'const-string v\d+, ", physical_width : "\n.*?'
            r'invoke-virtual \{p0\}, Lcom/daudio/app/dipo/e/a/i;->(\w+)\(\)I',
            ims, re.S)
        if not m_full or not m_cur:
            raise SystemExit(f'{imf}: missing physical_width getters (full={bool(m_full)}, cur={bool(m_cur)})')
        full_m, cur_m = m_full.group(1), m_cur.group(1)
        hits = []
        for mm in re.finditer(r'\.method public final (\w+)\(\)I\n.*?\n\.end method', ims, re.S):
            mb = mm.group(0)
            if 'isSupportWirelessCarPlay()Z' in mb and 'const/16 v2, 0x780' in mb and 'const/16 v0, 0x500' in mb:
                hits.append(mm)
        if len(hits) != 1:
            raise SystemExit(f'{imf}: expected 1 CarPlay split-width method (mU/mV), found {len(hits)}')
        mm = hits[0]
        body = mm.group(0)
        pat = (
            '    invoke-virtual {v0}, Lcom/daudio/app/dipo/i/e;->isSupportWirelessCarPlay()Z\n\n'
            '    move-result v0\n'
        )
        body2 = replace_once(
            body, pat,
            pat
            + '\n'
            + f'    invoke-virtual {{p0}}, Lcom/daudio/app/dipo/e/a/i;->{cur_m}()I\n\n'
            + '    move-result v2\n\n'
            + f'    invoke-virtual {{p0}}, Lcom/daudio/app/dipo/e/a/i;->{full_m}()I\n\n'
            + '    move-result v3\n\n'
            + '    invoke-static {v0, v2, v3}, Lcom/jmk/hud/CpSplitW;->wirelessSkip(ZII)Z\n\n'
            + '    move-result v0\n',
            f'DiPO e/a/i.{mm.group(1)} CpSplitW.wirelessSkip',
        )
        imf.write_text(ims[:mm.start()] + body2 + ims[mm.end():], encoding='utf-8')


def wire_star_popup(smali_dir):
    pat_strip = re.compile(
        r'\n*    iget-object v0, p0, Lcom/daudio/app/phoneprojection/wireless/service/\w+;->\w+:Lcom/daudio/app/phoneprojection/wireless/service/WirelessPhoneProjectionService;\n\n'
        r'    invoke-static \{v0\}, Lcom/jmk/hud/StarPopup;->skip\(Landroid/content/Context;\)Z\n\n'
        r'    move-result v0\n\n'
        r'    if-nez v0, :(\w+)\n\n'
    )
    if os.environ.get('JMK_NO_STAR_POPUP') == '1':
        hud_dir = Path(smali_dir) / 'com/jmk/hud'
        if hud_dir.is_dir():
            for p in list(hud_dir.glob('StarPopup*.smali')):
                p.unlink()
        for f in Path(smali_dir).rglob('*.smali'):
            s = f.read_text(encoding='utf-8', errors='ignore')
            if 'Lcom/jmk/hud/StarPopup;' not in s:
                continue
            s2 = pat_strip.sub('\n', s)
            if 'Lcom/jmk/hud/StarPopup;' in s2:
                raise SystemExit(f'h41_wire: wire_star_popup strip left reference in {f}')
            f.write_text(s2, encoding='utf-8')
        return
    hits = [p for p in Path(smali_dir).rglob('*.smali')
            if '"com.daudio.app.PhoneProjection.Wireless.GLOBAL_POPUP"' in (t := p.read_text(encoding='utf-8', errors='ignore'))
            and '"onAllKeyForService() CUSTOM PTT Key mKeyLongCheck = "' in t]
    if len(hits) != 1:
        raise SystemExit(f'h41_wire: wire_star_popup: expected 1 GLOBAL_POPUP smali, got {len(hits)}')
    jf = hits[0]
    s = jf.read_text(encoding='utf-8')
    if 'Lcom/jmk/hud/StarPopup;->skip(Landroid/content/Context;)Z' in s:
        return
    pat_gp = (
        r'(    if-ne p1, v1, (:cond_\w+)\n\n)'
        r'(    new-instance v0, Landroid/content/Intent;\n\n'
        r'    const-string v3, "com\.daudio\.app\.PhoneProjection\.Wireless\.GLOBAL_POPUP"\n\n'
        r'.*?    iget-object v3, p0, (Lcom/daudio/app/phoneprojection/wireless/service/\w+;->\w+:Lcom/daudio/app/phoneprojection/wireless/service/WirelessPhoneProjectionService;))'
    )
    gp_hits = list(re.finditer(pat_gp, s, re.S))
    if len(gp_hits) != 1:
        raise SystemExit(f'h41_wire: wire_star_popup: expected 1 GLOBAL_POPUP send site in {jf}, got {len(gp_hits)}')
    if s.count('"com.daudio.app.PhoneProjection.Wireless.GLOBAL_POPUP"') != 1:
        raise SystemExit(f'h41_wire: wire_star_popup: expected 1 GLOBAL_POPUP string in {jf}, got {s.count(chr(34) + "com.daudio.app.PhoneProjection.Wireless.GLOBAL_POPUP" + chr(34))}')
    m = gp_hits[0]
    cond_lbl = m.group(2)
    svc_field = m.group(4)
    inject = (
        f'    iget-object v0, p0, {svc_field}\n\n'
        '    invoke-static {v0}, Lcom/jmk/hud/StarPopup;->skip(Landroid/content/Context;)Z\n\n'
        '    move-result v0\n\n'
        f'    if-nez v0, {cond_lbl}\n\n'
    )
    s2 = s[:m.start(3)] + inject + s[m.start(3):]
    jf.write_text(s2, encoding='utf-8')


def wire_pp(smali_dir, new_smali_dir):
    copied = copy_smali_classes(new_smali_dir, smali_dir, ('StarPopup',))
    if os.environ.get('JMK_NO_STAR_POPUP') == '1':
        copied = [c for c in copied if not c.startswith('StarPopup')]
        for p in list((Path(smali_dir) / 'com/jmk/hud').glob('StarPopup*.smali')):
            p.unlink()
    print(f'  PhoneProjection copied smali: {copied}')
    wire_star_popup(smali_dir)


def wire_dipo_tbt(smali_dir, new_smali_dir):
    copied = copy_smali_classes(new_smali_dir, smali_dir, ('Evt', 'PhoneGate', 'TbtClear', 'TextLog', 'Alive', 'CpSplitW', 'CpScale', 'FirstPlay'))
    if os.environ.get('JMK_NO_FIRST_PLAY') == '1':
        copied = [c for c in copied if not c.startswith('FirstPlay')]
        for p in list((Path(smali_dir) / 'com/jmk/hud').glob('FirstPlay*.smali')):
            p.unlink()
    print(f'  DiPO.tbt copied smali: {copied}')
    copy_link_classes(new_smali_dir, smali_dir)
    wire_phone_gate_dipo(smali_dir, tbt=True)
    wire_cp_split_w(smali_dir)
    wire_cp_scale(smali_dir)
    wire_first_play_dipo(smali_dir)


def repack_one(pack_name, app_name, wire_fn, new_smali_dir):
    print(f'\n=== Wiring & Repacking {pack_name} ({app_name}) ===')
    pack_dir = PACKS / pack_name
    with tempfile.TemporaryDirectory(prefix=f'h41-{pack_name}-') as td:
        td = Path(td)
        dz = td / 'base.dz'
        rep = td / 'base.json'
        r = c.porter('device', str(pack_dir), app_name, c.ODEX[app_name], c.stock_apk(app_name), str(dz), str(rep), c.FW)
        if r.returncode != 0:
            raise SystemExit(f'{pack_name} base porter failed:\n{r.stdout}\n{r.stderr}')
        base_dex = td / 'base.dex'
        ndz_to_dex(dz, base_dex)

        patched_smali = td / 'patched'
        subprocess.check_call(['java', '-jar', str(BAKSMALI_JAR), 'd', '-a', '19', str(base_dex), '-o', str(patched_smali)])
        wire_fn(patched_smali, new_smali_dir)
        subprocess.check_call(['python3', '-I', str(LINKCHECK), str(patched_smali)])

        out_dex = td / 'wired.dex'
        subprocess.check_call(['java', '-jar', str(SMALI_JAR), 'a', '-a', '19', '-j', '1', str(patched_smali), '-o', str(out_dex)])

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

        univ = td / 'univ'
        stock_dir = univ / 'ref/stock' / f'{app_name}_smali'
        patched_dir = univ / 'ref/patched' / f'{app_name}_smali'
        stock_dir.parent.mkdir(parents=True, exist_ok=True)
        patched_dir.parent.mkdir(parents=True, exist_ok=True)
        r_d1 = c.porter('deodex', c.ODEX[app_name], str(stock_dir), c.FW)
        if r_d1.returncode != 0:
            raise SystemExit(f'{pack_name} stock deodex failed:\n{r_d1.stdout}\n{r_d1.stderr}')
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

        pack_mod.check_delta(pack_name, app_name, str(new_pack))

        test_dz = td / 'verify.dz'
        test_rep = td / 'verify.json'
        r_ver = c.porter('device', str(new_pack), app_name, c.ODEX[app_name], c.stock_apk(app_name), str(test_dz), str(test_rep), c.FW)
        print(f'  verify NEEV V039: rc={r_ver.returncode} {r_ver.stdout.strip()}')
        if r_ver.returncode != 0 or 'conflicts 0 refs_differ 0' not in r_ver.stdout:
            raise SystemExit(f'{pack_name} NEEV verify failed:\n{r_ver.stdout}\n{r_ver.stderr}')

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
    subprocess.check_call(['python3', '-I', str(ROOT / 'tools/jmk-autoplay-hud/porter/hook_modules.py'), 'sync', '--all'])


def main():
    with tempfile.TemporaryDirectory(prefix='h41-newsmali-') as ntd:
        java_files = [
            HUD / 'src/tbt/bar/com/jmk/hud/AaProto.java',
            HUD / 'src/tbt/bar/com/jmk/hud/AaReady.java',
            HUD / 'src/tbt/bar/com/jmk/hud/AaNavLive.java',
            HUD / 'src/tbt/bar/com/jmk/hud/GpmBtRereg.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Alive.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Bar.java',
            HUD / 'src/tbt/bar/com/jmk/hud/BarOut.java',
            HUD / 'src/tbt/bar/com/jmk/hud/PhoneKey.java',
            HUD / 'src/tbt/bar/com/jmk/hud/Trig.java',
            HUD / 'src/tbt/bar/com/jmk/hud/MainOwner.java',
            HUD / 'src/tbt/bar/com/jmk/hud/AaStopCleanup.java',
            HUD / 'src/tbt/bar/com/jmk/hud/IgpeDiag.java',
            HUD / 'src/tbt/bar/com/jmk/hud/AaOemMute.java',
            HUD / 'src/tbt/bar/com/jmk/hud/AaOemMuteHost.java',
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
            HUD / 'src/tbt/bar/com/jmk/hud/PhoneGate.java',
            HUD / 'src/tbt/com/jmk/hud/TbtClear.java',
            HUD / 'src/tbt/turns/com/jmk/hud/CpFields.java',
            HUD / 'src/tbt/com/jmk/hud/Lanes.java',
            HUD / 'src/tbt/com/jmk/hud/TextLog.java',
            HUD / 'src/tbt/bar/com/jmk/hud/StockLanes.java',
            HUD / 'src/tbt/bar/com/jmk/hud/StockHold.java',
            HUD / 'src/tbt/bar/com/jmk/hud/StockLaneDist.java',
            HUD / 'src/tbt/bar/com/jmk/hud/LaneEngineV2.java',
            HUD / 'src/tbt/bar/com/jmk/hud/CpShadow.java',
            HUD / 'src/tbt/bar/com/jmk/hud/EffectCheck.java',
            HUD / 'src/tbt/bar/com/jmk/hud/CpSplitW.java',
            HUD / 'src/tbt/bar/com/jmk/hud/CpScale.java',
            HUD / 'src/tbt/bar/com/jmk/hud/FirstPlay.java',
            HUD / 'src/tbt/bar/com/jmk/hud/StarPopup.java',
        ]
        java_files += [HUD / 'src/callout/jmkhud/link' / (c + '.java') for c in LINK_CLASSES]
        compile_java_to_smali(java_files, ntd)
        which = set(sys.argv[1:]) or {'HKMC_GPM', 'HKMC_DiPO.bridge', 'HKMC_DiPO.tbt', 'PhoneProjection.bridge'}
        if 'HKMC_GPM' in which:
            repack_one('HKMC_GPM', 'HKMC_GPM', wire_gpm, ntd)
        if 'HKMC_DiPO.bridge' in which:
            repack_one('HKMC_DiPO.bridge', 'HKMC_DiPO', wire_dipo, ntd)
        if 'HKMC_DiPO.tbt' in which:
            repack_one('HKMC_DiPO.tbt', 'HKMC_DiPO', wire_dipo_tbt, ntd)
        if 'PhoneProjection.bridge' in which:
            repack_one('PhoneProjection.bridge', 'PhoneProjection', wire_pp, ntd)
        update_index()
        if not os.environ.get('JMK_NO_FIRST_PLAY') and not os.environ.get('JMK_NO_STAR_POPUP'):
            sync_hook_modules()


if __name__ == '__main__':
    main()
