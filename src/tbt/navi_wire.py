#!/usr/bin/env python3
import re
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import h41_wire as w  # noqa: E402

HUD = w.HUD
NAVI_CLASSES = ('NaviPri', 'NaviBar', 'NaviJunctionGate', 'NaviTbtTrace', 'StockClusterRestore', 'StockLanes', 'StockHold', 'StockLaneDist', 'LaneEngineV2', 'CpShadow',
                'Alive', 'Bar', 'BarOut', 'MainOwner', 'IgpeDiag')
JAVA = [HUD / 'src/tbt/bar/com/jmk/hud' / (n + '.java') for n in NAVI_CLASSES]

ROUTE_HEAD = '.method public static leafiaProjectionRoute()Z\n'
POST_HEAD = '.method public static postMessage(IIILjava/lang/String;)V\n'
ON_POST = '    invoke-static {p0, p1}, Lcom/jmk/hud/NaviPri;->onPost(II)V\n'
ROUTE_CALL = 'Lcom/jmk/hud/NaviPri;->route(Z)Z'
TBT_HEAD = '.method private static c([I)V\n'
TBT_SEND = '    invoke-virtual/range {v0 .. v9}, Lcom/hkmc/cluster/NavigationCluster;->updateTBTInfo(IIFFIIIII)V\n'
TBT_TRACE = '    invoke-static/range {v1 .. v9}, Lcom/jmk/hud/NaviTbtTrace;->tbt(IIFFIIIII)V\n\n'


def method_span(text, head, label):
    n = text.count(head)
    if n != 1:
        raise SystemExit(f'navi_wire: {label}: expected 1 method, got {n}')
    a = text.index(head)
    b = text.index('.end method', a) + len('.end method')
    return a, b


ROUTE_FALSE = (
    re.compile(r'(\n    if-nez v0, :cond_[0-9a-f]+\n\n    const/4 v0, 0x0\n\n)(    return v0\n)'),
    re.compile(r'(\n    move-exception v1\n\n    const/4 v0, 0x0\n\n)(    return v0\n)'),
)


def wire_route(body):
    call = lambda x: x.group(1) + '    invoke-static {v0}, ' + ROUTE_CALL + '\n\n    move-result v0\n\n' + x.group(x.lastindex)
    if ROUTE_CALL not in body:
        pat = re.compile(r'(\n    (:cond_[0-9a-f]+)\n    const/4 v0, 0x1\n\n)(    return v0\n)')
        m = pat.findall(body)
        if len(m) != 1:
            raise SystemExit(f'navi_wire: leafiaProjectionRoute true exit found {len(m)} times (want 1)')
        body = pat.sub(call, body, count=1)
    if body.count(ROUTE_CALL) == 3:
        return body
    if body.count(ROUTE_CALL) != 1:
        raise SystemExit(f'navi_wire: leafiaProjectionRoute has {body.count(ROUTE_CALL)} NaviPri.route calls (want 1 before the false exits are wired)')
    for pat in ROUTE_FALSE:
        m = pat.findall(body)
        if len(m) != 1:
            raise SystemExit(f'navi_wire: leafiaProjectionRoute false exit {pat.pattern!r} found {len(m)} times (want 1)')
        body = pat.sub(call, body, count=1)
    if body.count(ROUTE_CALL) != 3:
        raise SystemExit('navi_wire: leafiaProjectionRoute: not 3 NaviPri.route calls after wiring')
    return body


def wire_post(body):
    if 'NaviPri;->onPost(II)V' in body:
        return body
    lines = body.split('\n')
    i = 1
    if not lines[i].strip().startswith('.registers'):
        raise SystemExit('navi_wire: postMessage has no .registers line where expected')
    regs = int(lines[i].split()[1])
    if regs < 4 or regs > 16:
        raise SystemExit(f'navi_wire: postMessage .registers {regs} not usable')
    i += 1
    while i < len(lines) and (lines[i].strip() == '' or lines[i].strip().startswith(('.param', '.end param', '.annotation', '.end annotation', '.prologue', '.line', '.local'))):
        i += 1
    lines.insert(i, ON_POST.rstrip('\n') + '\n')
    return '\n'.join(lines)


def wire_tbt_trace(body):
    if 'NaviTbtTrace;->tbt(' in body:
        return body
    if body.count(TBT_SEND) != 1:
        raise SystemExit(f'navi_wire: e/a.c([I) updateTBTInfo call found {body.count(TBT_SEND)} times (want 1)')
    return body.replace(TBT_SEND, TBT_TRACE + TBT_SEND, 1)


REMAIN_HEAD = '.method public static b(I[I[D[Ljava/lang/String;)V\n'
REMAIN_CALL = 'Lcom/jmk/hud/StockLanes;->remain(I[I)V'


def wire_remain(body):
    if REMAIN_CALL in body:
        return body
    lines = body.split('\n')
    first = None
    for i, l in enumerate(lines[1:], 1):
        s = l.strip()
        if s and not s.startswith(('.', '#')):
            first = i
            break
    if first is None:
        raise SystemExit('navi_wire: message/a.b: no instruction')
    ins = next(l.strip() for l in lines[first:] if l.strip() and not l.strip().startswith(('.', '#', ':')))
    if ins != 'invoke-static {}, Lcom/mnsoft/navi/b/i;->leafiaProjectionRoute()Z' and not re.fullmatch(r'packed-switch p0, :pswitch_data_\w+', ins):
        raise SystemExit(f'navi_wire: message/a.b: the first instruction is {ins!r}, not the projection check nor the packed-switch: the entry is not where remain() goes')
    r = re.search(r'\n    \.(registers|locals) (\d+)\n', body)
    if not r:
        raise SystemExit('navi_wire: message/a.b: no .registers / .locals')
    top = int(r.group(2)) if r.group(1) == 'registers' else int(r.group(2)) + 4
    if top > 16:
        raise SystemExit(f'navi_wire: message/a.b: {top} registers: p0 / p1 not usable by invoke-static')
    lines[first:first] = [f'    invoke-static {{p0, p1}}, {REMAIN_CALL}', '']
    return '\n'.join(lines)


LANE_KEEP = 'Lcom/jmk/hud/StockLanes;->keep([B)V'
LANE_GATE = 'Lcom/jmk/hud/StockLanes;->gate(Ljava/lang/Object;[BZ)[B'


def wire_lanes(text, gate, label):
    if LANE_GATE in text:
        return text
    pat = re.compile(r'(\n    )(invoke-static \{(\w+), (\w+), (\w+)\}, Lcom/leafia/kr/LeafiaLane;->' + gate +
                     r'\(Ljava/lang/Object;\[BZ\)\[B\n\n    move-result-object (\w+)\n)')
    m = pat.findall(text)
    if len(m) != 1:
        raise SystemExit(f'navi_wire: {label}: the {gate} call found {len(m)} times (want 1)')
    _, _, c, f, p, r = m[0]
    if r != f:
        raise SystemExit(f'navi_wire: {label}: the {gate} answer goes to {r}, not its frame register {f}')
    for x in (c, f, p):
        if not re.fullmatch(r'[vp]([0-9]|1[0-5])', x):
            raise SystemExit(f'navi_wire: {label}: register {x} not usable by invoke-static (v0..v15 / p0..p15)')
    keep = f'invoke-static {{{f}}}, {LANE_KEEP}\n\n    '
    after = f'\n    invoke-static {{{c}, {f}, {p}}}, {LANE_GATE}\n\n    move-result-object {f}\n'
    return pat.sub(lambda x: x.group(1) + keep + x.group(2) + after, text, count=1)


def wire_navi(smali_dir, new_smali_dir):
    smali_dir = Path(smali_dir)
    hud_dir = smali_dir / 'com/jmk/hud'
    before = {p.name: p.read_text(encoding='utf-8') for p in hud_dir.glob('*.smali')
              if any(p.stem == c or p.stem.startswith(c + '$') for c in NAVI_CLASSES)}
    copied = w.copy_smali_classes(new_smali_dir, smali_dir, NAVI_CLASSES)
    print(f'  Navi copied smali: {copied}')
    for name in sorted(set(before) | set(copied)):
        old, new = before.get(name), (hud_dir / name).read_text(encoding='utf-8') if name in copied else None
        if old == new:
            state = 'same'
        elif old is None:
            state = 'new'
        elif new is None:
            state = 'GONE'
        else:
            o, n = old.splitlines(), new.splitlines()
            state = f'changed ({len(n) - len(o):+d} lines)'
        print(f'    {name}: {state}')
    f = smali_dir / 'com/mnsoft/navi/b/i.smali'
    s = f.read_text(encoding='utf-8')
    a, b = method_span(s, ROUTE_HEAD, 'b/i.leafiaProjectionRoute')
    s = s[:a] + wire_route(s[a:b]) + s[b:]
    f.write_text(s, encoding='utf-8')
    f = smali_dir / 'com/mnsoft/navi/NativeCall.smali'
    s = f.read_text(encoding='utf-8')
    a, b = method_span(s, POST_HEAD, 'NativeCall.postMessage')
    s = s[:a] + wire_post(s[a:b]) + s[b:]
    f.write_text(s, encoding='utf-8')
    f = smali_dir / 'com/mnsoft/navi/e/a.smali'
    s = f.read_text(encoding='utf-8')
    a, b = method_span(s, TBT_HEAD, 'e/a.c([I)')
    s = s[:a] + wire_tbt_trace(s[a:b]) + s[b:]
    s = wire_lanes(s, 'naviDataGate', 'e/a.sendClusterData')
    f.write_text(s, encoding='utf-8')
    f = smali_dir / 'com/mnsoft/navi/NativeCall.smali'
    s = f.read_text(encoding='utf-8')
    s = wire_lanes(s, 'naviParserGate', 'NativeCall.sendClusterParser')
    f.write_text(s, encoding='utf-8')
    f = smali_dir / 'com/mnsoft/navi/message/a.smali'
    s = f.read_text(encoding='utf-8')
    a, b = method_span(s, REMAIN_HEAD, 'message/a.b(I[I[D[String)')
    s = s[:a] + wire_remain(s[a:b]) + s[b:]
    f.write_text(s, encoding='utf-8')


def main():
    check = '--check' in sys.argv[1:]
    with tempfile.TemporaryDirectory(prefix='navi-newsmali-') as ntd:
        w.compile_java_to_smali(JAVA, ntd)
        if check:
            real = w.PACKS
            with tempfile.TemporaryDirectory(prefix='navi-check-') as ctd:
                import shutil
                shutil.copytree(real, Path(ctd) / 'packs')
                w.PACKS = Path(ctd) / 'packs'
                w.repack_one('HKMC_Navi_ExSL', 'HKMC_Navi_ExSL', wire_navi, ntd)
                w.update_index()
                w.PACKS = real
            print('navi_wire --check: wired and verified in a temporary copy; the tree is unchanged')
            return
        w.repack_one('HKMC_Navi_ExSL', 'HKMC_Navi_ExSL', wire_navi, ntd)
        w.update_index()
        w.sync_hook_modules()


if __name__ == '__main__':
    main()
