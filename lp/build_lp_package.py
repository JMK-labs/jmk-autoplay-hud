#!/usr/bin/env python3
"""jmk-autoplay-hud, NEMESIS 1.17 LivePatch build: a deterministic ZIP from lp/package/ (AGPL-3.0, see LICENSE).

    python3 lp/build_lp_package.py            # dist/test/jmk-autoplay-hud-<v>-lp.zip   (a test build)
    python3 lp/build_lp_package.py --release  # dist/release/jmk-autoplay-hud-<v>.zip, the same bytes (release.sh)

A test build never goes to dist/release and is never published from here; the release form is what release.sh makes. Same inputs and the same built date
(JMK_BUILT_DATE=YYYY-MM-DD, default today) give the same bytes. Nothing is obfuscated: the zip is the source.
Ships: the patch data (tools/p/<name>, with the one-line set id tools/p/set), the four CarPlay library recipes (the lane recipe for libiap2session.so, gated on one md5; no converter recipe, no libev6aac.so),
tools/hud-step + lpatch, the legacy restore, the sources the legacy zip carries. NEMESIS.data's [patch.N] sections and migrate.meta are written here.
"""
import datetime, hashlib, os, re, struct, sys, zipfile
from pathlib import Path

LP = Path(__file__).resolve().parent
PROJECT = LP.parent

PKG = LP / 'package'
RECIPES_DIR = LP / 'recipes'     # the four CarPlay library recipes (data; the zip carries them as tools/recipes/<id>.recipe)
RECIPES2_DIR = LP / 'recipes2'   # 0.6.0 (6t / 5k): the v2 recipes of Wireless AutoPlay's so-port, byte for byte as tools/recipes2/<id>.r2, in the order of recipes2/order
TOP_FILES = ('LICENSE', 'NOTICE.md', 'src/jmkhud/CodeSum.java',   # README.md not in the zip from the version after 0.6.2 (the version history is on GitHub and in the notes)
             'src/build-codesum.sh',   # 0.1.3: tools/codesum.jar's source rides along
             # 0.1.11: the source of the GPM / DiPO near-turn change (our class and the hooks on Leafia's code)
             'src/tbt/com/jmk/hud/Near.java', 'src/tbt/near-hooks.diff', 'src/tbt/build.sh',
             # 0.1.13: the DiPO wireless iAP2 fix (applied by src/tbt/build.sh)
             'src/tbt/wireless-iap2.diff',
             # 0.1.18: the DiPO bridge CarPlay-channel iAP2 resume (applied by src/tbt/build.sh)
             'src/tbt/cp-iap-resume.diff',
             # 0.1.19: the turn-by-turn release at the session's end + the com.jmk.hud.TBT_CLEAR receiver
             'src/tbt/com/jmk/hud/TbtClear.java', 'src/tbt/stubs/com/hkmc/cluster/NavigationCluster.java',
             'src/tbt/tbt-clear.py', 'src/tbt/clear.sh',
             # 0.1.22: the CarPlay bridge's iPhone check (applied by src/tbt/apple.sh)
             'src/tbt/com/jmk/hud/Apple.java', 'src/tbt/apple.py', 'src/tbt/apple.sh',
             # 0.1.29: the CarPlay lane values (applied by src/tbt/lanes.sh)
             'src/tbt/com/jmk/hud/Lanes.java', 'src/tbt/lanes.py', 'src/tbt/lanes.sh', 'src/tbt/stubs/com/leafia/kr/LeafiaLane.java',
             # 0.3.3: the CarPlay lane message arrives raw; its decoder (applied by src/tbt/rawlanes.sh)
             'src/tbt/com/jmk/hud/RawLanes.java', 'src/tbt/rawlanes.py', 'src/tbt/rawlanes.sh', 'src/tbt/stubs/com/tcc/iap2/Iap2NotiMsg.java',
             # 0.1.33: the cluster near-turn distance bar from the phone's guidance (applied by src/tbt/bar.sh; Near.java
             # here replaces the 0.1.11 class of src/tbt/com/jmk/hud)
             'src/tbt/bar/com/jmk/hud/Near.java', 'src/tbt/bar/com/jmk/hud/CpDist.java', 'src/tbt/bar/com/jmk/hud/Bar.java',
             'src/tbt/bar/com/jmk/hud/BarOut.java', 'src/tbt/bar/com/jmk/hud/NaviBar.java', 'src/tbt/bar.py', 'src/tbt/bar.sh',
             # 0.1.34: the turn pictures as the stock Korean navigation draws them (applied by src/tbt/turns.sh)
             'src/tbt/turns/com/jmk/hud/Turns.java', 'src/tbt/turns/com/jmk/hud/TurnsOut.java', 'src/tbt/turns.py', 'src/tbt/turns.sh',
             # 0.1.36: the stock CarPlay table numbers back in the turn-by-turn-only DiPO builds (src/tbt/cpstock.sh)
             'src/tbt/cpstock.py', 'src/tbt/cpstock.sh',
             # 0.2.0: the DiPO bridge asks the local JMK service before it starts the car hotspot (applied by src/tbt/callout.sh);
             # src/callout/ is the client library copy (JMK's own, AGPL-3.0 compatible)
             'src/tbt/com/jmk/hud/Callout.java', 'src/tbt/callout.py', 'src/tbt/callout.sh',
             # 0.2.2: Android Auto guidance is not switched off by silence (guide.sh), the length of the texts handed to the cluster goes into
             # the log (textlog.sh)
             'src/tbt/guide.py', 'src/tbt/guide.sh', 'src/tbt/textlog.py', 'src/tbt/textlog.sh', 'src/tbt/com/jmk/hud/TextLog.java',
             # 0.3.20: the HUD list frame sent again for a new distance (the hook of hudlist.py; Near tells it the distance)
             'src/tbt/bar/com/jmk/hud/HudList.java', 'src/tbt/hudlist.py',
             # 0.3.20: the maneuver index rule and the maneuver message lines (the hook of idxhook.py)
             'src/tbt/com/jmk/hud/Idx.java', 'src/tbt/idxhook.py',
             # 0.3.20: the wording test aid (a word file the tester puts on the unit; no word list in the source)
             'src/tbt/bar/com/jmk/hud/Words.java',
             # 0.3.21: one decision per update, one emit for both units (the frame record, rule C, the HUD twin / blank, one text), its hooks and the reference check of a built result
             'src/tbt/bar/com/jmk/hud/Out.java', 'src/tbt/out.py', 'src/tbt/linkcheck.py', 'src/tbt/c47.sh',
             # 0.6.8+ (h41/h42): GPM/DiPO/Navi improvements, CarPlay turn/junction, MainOwner & cluster restore, wired AA UTF-8 clamp, porter/pcheck sources
             'src/tbt/bar/com/jmk/hud/AaEnd.java', 'src/tbt/bar/com/jmk/hud/EvtLine.java',
             'src/tbt/bar/com/jmk/hud/Facility.java', 'src/tbt/bar/com/jmk/hud/Guide.java',
             'src/tbt/bar/com/jmk/hud/GuideKind.java', 'src/tbt/bar/com/jmk/hud/LaneStale.java',
             'src/tbt/bar/com/jmk/hud/Release.java', 'src/tbt/bar/com/jmk/hud/SpeedWindow.java',
             'src/tbt/bar/com/jmk/hud/Trig.java', 'src/tbt/bar/com/jmk/hud/Vals.java',
             'src/tbt/bar/com/jmk/hud/Word.java',
             'src/tbt/bar/com/jmk/hud/HudDist.java', 'src/tbt/bar/com/jmk/hud/UsbFilter.java',
             'src/tbt/bar/com/jmk/hud/AaProto.java', 'src/tbt/bar/com/jmk/hud/PhoneKey.java',
             'src/tbt/bar/com/jmk/hud/MainOwner.java', 'src/tbt/bar/com/jmk/hud/StockClusterRestore.java',
             'src/tbt/bar/com/jmk/hud/AaStopCleanup.java', 'src/tbt/bar/com/jmk/hud/NaviJunctionGate.java',
             'src/tbt/com/jmk/hud/AaConn.java', 'src/tbt/com/jmk/hud/Link.java', 'src/tbt/com/jmk/hud/Resub.java',
             'src/tbt/com/jmk/hud/DipoConn.java',
             'src/tbt/aaconn.py', 'src/tbt/aaend.py', 'src/tbt/cpcur.py', 'src/tbt/dipoconn.py',
             'src/tbt/navi_owner.py', 'src/tbt/primary.py', 'src/tbt/release.py', 'src/tbt/resub.py',
             'src/tbt/shown.py', 'src/tbt/sl.py', 'src/tbt/wait.py', 'src/tbt/word.py', 'src/tbt/h41_wire.py',
             'src/tbt/stubs/com/daudio/app/dipo/telechips/CarPlayConstraint.java',
             'src/tbt/stubs/com/daudio/app/dipo/telechips/CarPlayService.java',
             'src/tbt/stubs/com/daudio/app/dipo/telechips/CarPlayTransferPriority.java',
             'src/tbt/stubs/com/hkmc/mode/ModeKeyListener.java',
             'src/tbt/stubs/com/leafia/kr/LeafiaNav.java',
             'src/tbt/turns/com/jmk/hud/CpTurn.java', 'src/tbt/turns/com/jmk/hud/CpJunction.java',
             'src/tbt/turns/com/jmk/hud/CpNavBridge.java', 'src/tbt/turns/com/jmk/hud/HudF2Nul.java',
             'src/tbt/bar/com/jmk/hud/PhoneGate.java',   # 0.7.1: the HUD switch's gate (6w)
             'src/tbt/bar/com/jmk/hud/AaReady.java',     # next batch: the reconnect guard (6z.1)
             'src/tbt/bar/com/jmk/hud/AaNavLive.java',   # GitHub #74: opt-in mNavLive promotion on pre-started AA nav (default OFF)
             'src/tbt/bar/com/jmk/hud/GpmBtRereg.java',  # Issue #61 4b: idempotent BT HFP callback re-registration (default ON)
             'src/tbt/bar/com/jmk/hud/TurnWait.java', 'src/tbt/bar/com/jmk/hud/FrameWait.java',   # 0.8.5: the turn that waits for its metres (Android Auto), the frame that does (CarPlay) (6z.7)
             'src/tbt/bar/com/jmk/hud/EffectCheck.java', # porter redesign 4.9: report-only guidance effect telemetry (hud_effcheck)
             'src/tbt/bar/com/jmk/hud/CpSplitW.java',    # next batch (6z.9): CarPlay wireless split-screen 1280 width fix (hud_cp_split_w)
             'src/tbt/bar/com/jmk/hud/CpScale.java',     # 1.0.4 (6z.12): CarPlay smaller scaling lifecycle & auto-revert (hud_cp_scale)
             'src/tbt/bar/com/jmk/hud/FirstPlay.java',   # 1.0.4 (2026-12-29): AA/CarPlay initial-connect auto-play suppression (hud_first_play)
             'src/tbt/bar/com/jmk/hud/StarPopup.java',   # 1.0.4 (2026-12-29, Issue #82): skip ★-key GLOBAL_POPUP when AA/CarPlay active (hud_star_popup)
             'src/cpscale/cpscale.S',                    # 1.0.4 (6z.12): clean-room Thumb-2 /info viewAreas + mm scaling hook
             'src/tbt/bar/com/jmk/hud/Alive.java',       # hud_ev: does the process of a record still live (6z.6)
             # 0.7.1 (external audit 12-17): the sources of the 0.7.1 classes the packs carry, so the zip has every source of what it ships
             'src/tbt/bar/com/jmk/hud/NaviPri.java', 'src/tbt/bar/com/jmk/hud/StockLanes.java', 'src/tbt/bar/com/jmk/hud/StockHold.java', 'src/tbt/bar/com/jmk/hud/StockLaneDist.java', 'src/tbt/bar/com/jmk/hud/SlanesNext.java', 'src/tbt/bar/com/jmk/hud/LaneEngineV2.java', 'src/tbt/bar/com/jmk/hud/CpShadow.java', 'src/tbt/bar/com/jmk/hud/NaviTbtTrace.java', 'src/tbt/turns/com/jmk/hud/CpFields.java', 'src/tbt/navi_wire.py',
             'src/porter/build-pcheck.sh', 'src/porter/pfix.py', 'src/porter/pfix.sh', 'src/porter/pfix-family.py',
             'src/porter/check/com/jmk/hud/porter/PortCheck.java',
             'src/porter/stock/dipo-bridge/com/jmk/hud/Stock.java',
             'src/porter/stock/dipo-tbt/com/jmk/hud/Stock.java',
             'src/porter/stock/gpm/com/jmk/hud/Stock.java',
             'src/porter/stubs/android/dipo/DiPOMode.java',
             'src/porter/stubs/com/daudio/app/dipo/define/DipoModeChangeStatus.java',
             'src/porter/stubs/com/daudio/app/dipo/e/b.java',
             'src/porter/stubs/com/daudio/app/dipo/e/c.java',
             'src/porter/stubs/com/daudio/app/dipo/e/u.java',
             'src/porter/stubs/com/daudio/app/dipo/service/au.java',
             'lp/recipes2/aa-wired-utf8-infobank.S',
             # 0.2.4: CarPlay guidance not ended by silence, each blank of the cluster's turn-by-turn named in the log (cpend.sh)
             'src/tbt/cpend.py', 'src/tbt/cpend.sh', 'src/tbt/evt.py', 'src/tbt/evt.sh', 'src/tbt/com/jmk/hud/EndLog.java', 'src/tbt/com/jmk/hud/Evt.java', 'src/tbt/com/jmk/hud/Keep.java',
             # 0.2.6: wireless CarPlay keeps the phone's Bluetooth connected (btkeep.sh)
             'src/tbt/btkeep.py', 'src/tbt/btkeep.sh', 'src/tbt/com/jmk/hud/BtKeep.java',
             'src/callout/jmkhud/link/Gate.java', 'src/callout/jmkhud/link/Lex.java', 'src/callout/jmkhud/link/Clock.java',
             'src/callout/jmkhud/link/Frame.java', 'src/callout/jmkhud/link/Helper.java',
             'src/callout/jmkhud/link/HookClient.java', 'src/callout/jmkhud/link/Log.java',
             'src/callout/jmkhud/link/Transport.java', 'src/callout/jmkhud/link/Wire.java',
             # nport-src-start (lp/nport/sync-nport.py writes this block: the source of tools/nport/nport, a copy of <top>/tools/nport)
             'src/nport/Cargo.toml', 'src/nport/Cargo.lock', 'src/nport/.cargo/config.toml',
             'src/nport/Dockerfile', 'src/nport/build.sh', 'src/nport/LICENSES-crates.txt',
             'src/nport/src/deodex.rs', 'src/nport/src/dexfile.rs', 'src/nport/src/err.rs',
             'src/nport/src/hier.rs', 'src/nport/src/lib.rs', 'src/nport/src/main.rs',
             'src/nport/src/mkrules.rs', 'src/nport/src/model.rs', 'src/nport/src/opcodes.rs',
             'src/nport/src/optable.in', 'src/nport/src/port.rs', 'src/nport/src/run.rs',
             'src/nport/src/trans.rs', 'src/nport/src/util.rs', 'src/nport/src/writer.rs',
             # nport-src-end
             'src/callout/jmkhud/link/ReadTimeout.java', 'src/callout/jmkhud/link/android/LocalSockets.java')

def field(text, key):
    m = re.search(r'^%s=(.*)$' % re.escape(key), text, re.M)
    return m.group(1).strip().strip('"') if m else ''


def built_stamp(data):
    """NEMESIS.data plus a '# built=YYYY-MM-DD' comment: the MAP menu's ABOUT screen shows it."""
    text = data.decode('utf-8')
    if '\n# built=' in text:
        return data
    day = os.environ.get('JMK_BUILT_DATE') or datetime.date.today().isoformat()
    if not re.fullmatch(r'\d{4}-\d{2}-\d{2}', day):
        raise SystemExit('JMK_BUILT_DATE must be YYYY-MM-DD')
    return (text.rstrip('\n') + '\n# built=' + day + '\n').encode('utf-8')

FIXED = (2026, 1, 1, 0, 0, 0)
STOP = {'HKMC_GPM': 'com.google.android.projection.sink', 'HKMC_DiPO': 'com.daudio.app.dipo', 'Iap2ServerApp': 'com.tcc.iap2server',
        'HKMC_Navi_ExSL': 'com.mnsoft.navi', 'PhoneProjection': 'com.daudio.app.phoneprojection'}
RECIPES = ('carplay-audio-formats', 'carplay-core-frames-ef49c09b', 'carplay-core-wifi', 'carplay-lanes-iap2')   # not carplay-utils-converter: libev6aac.so is not shipped
LP_VERSION = '1.0.4'    # 1.0.4 (2026-12-29, set h57): #61 GPM BT re-registration (GpmBtRereg), #83 stock lane distance cadence (StockLaneDist), CarPlay split-width + display scale (CpSplitW, CpScale, carplay-core-scale.r2).
LEGACY_BELOW = '0.3.1'  # the first LivePatch HUD version: an installed HUD below it is the legacy one (migrate.meta legacy_below)
VERSION_RE = re.compile(r'^\d+\.\d+\.\d+(\.\d+)?$')   # 0.3.20: a test build may carry a fourth number (0.3.19.1); a release has three


def recipe_lib(rid):
    for line in (RECIPES_DIR / (rid + '.recipe')).read_text().splitlines():
        w = line.split()
        if w and w[0] == 'file':
            return w[1].rsplit('/', 1)[1]
    raise SystemExit('recipe %s names no file' % rid)


def recipes2_order():
    """the ids of lp/recipes2/order ('#' lines skipped); every one must have its .r2 file, and no .r2 file may be left out"""
    ids = [l.strip() for l in (RECIPES2_DIR / 'order').read_text().splitlines() if l.strip() and not l.startswith('#')]
    have = sorted(p.stem for p in RECIPES2_DIR.glob('*.r2'))
    if sorted(ids) != have:
        raise SystemExit('lp/recipes2/order %s does not name exactly the .r2 files %s' % (ids, have))
    return ids


def targets():
    """lp/package/targets: the LivePatch steps' targets in the order of the [patch.N] sections: [kind, name, stop package or None]."""
    out = []
    for line in (PKG / 'targets').read_text(encoding='utf-8').splitlines():
        w = line.split()
        if w and not w[0].startswith('#'):
            out.append([w[0], w[1], w[2] if len(w) > 2 else None])
    return out


def sections(tg):
    text, n = [], 0

    def add(target, args, stop=None):
        nonlocal n
        n += 1
        text.append('[patch.%d]\ntarget=%s\nengine=exec\ntool=tools/hud-step\nargs=%s\n%soptional=1\n' % (n, target, args, ('stop=%s\n' % stop) if stop else ''))
    for kind, name, stop in tg:
        if kind == 'app':
            add('/system/app/%s.odex' % name, 'odex %s' % name, stop)
        elif kind == 'lib':
            add('/system/lib/%s' % name, 'lib %s' % name)
        elif kind == 'recipes':
            add('/system/lib/%s' % name, 'recipes %s' % name)
        else:
            raise SystemExit('lp/package/targets: %r' % kind)
    return '\n'.join(text)


def car_code_gate(entries):
    """0.3.12: a release zip with a field car id in it is refused (2026-12-01: 0.3.11 shipped five 4-character ids in a comment). The files of the zip go to a temp
    folder and tools/jmk-autoplay-hud/car-code-gate.sh (8-character codes, the known codes, 4-character ids) runs on it. The gate lives in the main tree (JMK_MAIN_TREE, default this checkout's
    tools/); a public rebuild from the source tarball has none and says so."""
    import subprocess
    import tempfile
    cands = ([Path(os.environ['JMK_MAIN_TREE']) / 'tools' / 'jmk-autoplay-hud' / 'car-code-gate.sh'] if os.environ.get('JMK_MAIN_TREE') else []) + [
             PROJECT.parent.parent / 'tools' / 'jmk-autoplay-hud' / 'car-code-gate.sh']
    gate = next((c for c in cands if c.is_file()), None)
    if gate is None:
        print('car-code gate: not found (a rebuild from the public source): skipped')
        return
    with tempfile.TemporaryDirectory() as d:
        for name, data in entries.items():
            f = Path(d) / name
            f.parent.mkdir(parents=True, exist_ok=True)
            f.write_bytes(data)
        r = subprocess.run(['bash', str(gate), d], capture_output=True, text=True)
        if r.returncode != 0:
            raise SystemExit('the zip carries a field car id: refused\n' + r.stdout.replace(d + '/', '')[-2000:])
    print('car-code gate: ok (%s)' % gate)


def _uleb128(b, off):
    res, shift = 0, 0
    while True:
        if off >= len(b):
            raise ValueError('truncated uleb128')
        byte = b[off]
        off += 1
        res |= (byte & 0x7f) << shift
        if not (byte & 0x80):
            return res, off
        shift += 7


def _dex_added_classes(dex, partial):
    """Descriptors of all classes in a rule dex whose type_idx is not in partial (matches tools/nport/src/port.rs)."""
    if len(dex) < 112 or dex[:4] != b'dex\n':
        raise ValueError('rule dex is not a DEX file')
    str_sz, str_off = struct.unpack_from('<II', dex, 56)
    typ_sz, typ_off = struct.unpack_from('<II', dex, 64)
    cls_sz, cls_off = struct.unpack_from('<II', dex, 96)
    if str_off + str_sz * 4 > len(dex) or typ_off + typ_sz * 4 > len(dex) or cls_off + cls_sz * 32 > len(dex):
        raise ValueError('rule dex tables lie outside file')
    out = set()
    for i in range(cls_sz):
        tidx = struct.unpack_from('<I', dex, cls_off + i * 32)[0]
        if tidx in partial:
            continue
        if tidx >= typ_sz:
            raise ValueError('rule dex class type_idx out of bounds')
        sidx = struct.unpack_from('<I', dex, typ_off + tidx * 4)[0]
        if sidx >= str_sz:
            raise ValueError('rule dex string_idx out of bounds')
        soff = struct.unpack_from('<I', dex, str_off + sidx * 4)[0]
        _, p = _uleb128(dex, soff)
        end = dex.index(0, p)
        out.add(dex[p:end].decode('utf-8'))
    return out


def jnp_added_classes(raw, dex_lookup, label):
    """Parse JNP1/JNP2 rule bytes and return (pack_name, added_class_descriptors)."""
    if len(raw) < 44 or raw[:4] not in (b'JNP1', b'JNP2'):
        raise SystemExit('%s is not a JNP1/JNP2 rule file' % label)
    is_v2 = raw[:4] == b'JNP2'
    ver, blen = struct.unpack_from('<II', raw, 4)
    if ver != (2 if is_v2 else 1):
        raise SystemExit('%s bad JNP version %d' % (label, ver))
    bsha = raw[12:44]
    body = raw[44:]
    if len(body) != blen or hashlib.sha256(body).digest() != bsha:
        raise SystemExit('%s body length or sha256 mismatch' % label)
    off = 0

    def rd_str():
        nonlocal off
        if off + 4 > len(body):
            raise SystemExit('%s truncated string' % label)
        n = struct.unpack_from('<I', body, off)[0]
        off += 4
        if off + n > len(body):
            raise SystemExit('%s truncated string data' % label)
        s = body[off:off + n].decode('utf-8')
        off += n
        return s

    pack = rd_str()
    rd_str()  # app
    rd_str()  # note
    if off + 8 > len(body):
        raise SystemExit('%s truncated header' % label)
    off += 8  # head, ctx
    if is_v2:
        if off + 32 > len(body):
            raise SystemExit('%s truncated JNP2 dex sha256' % label)
        dsha = body[off:off + 32]
        off += 32
        dex = dex_lookup(dsha[:8].hex())
        if dex is None:
            raise SystemExit('%s references missing shared dex %s.dex' % (label, dsha[:8].hex()))
        if hashlib.sha256(dex).digest() != dsha:
            raise SystemExit('%s shared dex %s.dex sha256 mismatch' % (label, dsha[:8].hex()))
    else:
        if off + 4 > len(body):
            raise SystemExit('%s truncated JNP1 dex length' % label)
        dlen = struct.unpack_from('<I', body, off)[0]
        off += 4
        if off + dlen > len(body):
            raise SystemExit('%s truncated JNP1 dex bytes' % label)
        dex = body[off:off + dlen]
        off += dlen
    if off + 4 > len(body):
        raise SystemExit('%s truncated partial count' % label)
    pcnt = struct.unpack_from('<I', body, off)[0]
    off += 4
    if off + pcnt * 4 > len(body):
        raise SystemExit('%s truncated partial list' % label)
    partial = set(struct.unpack_from('<%dI' % pcnt, body, off))
    try:
        added = _dex_added_classes(dex, partial)
    except (ValueError, struct.error) as e:
        raise SystemExit('%s rule dex parse failed: %s' % (label, e))
    return pack, added


def _class_list_entries(raw):
    return {l.strip() for l in raw.decode('utf-8').splitlines() if l.strip() and not l.strip().startswith('#')}


OPT_CLASSES = frozenset({'Lcom/jmk/hud/FirstPlay;', 'Lcom/jmk/hud/StarPopup;'})


def nport_gate(entries):
    """0.8.3 (PROCESS-FLOWS 6t "2c. nport", audit #4): nport-only HUD MUST carry tools/nport/nport, its pins and source, rules/PACKS, rules/INDEX,
    at least one .jnp and ours.txt for every pack listed in rules/PACKS, indexed rules/dex/*.dex when any JNP2 rule is present,
    and every pack's ours.txt MUST match the exact added classes of every .jnp rule in that pack (1.0.3)."""
    names = [n for n in entries if n.startswith('tools/nport/')]
    if 'tools/nport/nport' not in entries:
        raise SystemExit('tools/nport/nport is missing (HUD >= 0.8.3 is nport-only and requires the Rust porter binary)')
    b = entries['tools/nport/nport']
    pin = entries.get('tools/nport/nport.sha256', b'').decode().split()
    md5 = entries.get('tools/nport/nport.md5', b'').decode().split()
    if not (b[:4] == b'\x7fELF' and b[4] == 1 and b[16] == 2 and b[18] == 40):
        raise SystemExit('tools/nport/nport is not an ARM executable')
    if not pin or hashlib.sha256(b).hexdigest() != pin[0] or not md5 or hashlib.md5(b).hexdigest() != md5[0]:
        raise SystemExit('tools/nport/nport is not the build tools/nport/nport.sha256 / nport.md5 pin (run lp/nport/sync-nport.py)')
    nt = entries.get('tools/nport/nport.NOTICE.txt', b'')   # PM 12-17: the binary is statically linked with musl and Rust std; their notices ship next to it
    if not (nt.startswith(b'nport (tools/nport/nport) is statically linked with musl libc') and b'Rich Felker' in nt and b'LICENSE-APACHE' in nt):
        raise SystemExit('tools/nport/nport ships without tools/nport/nport.NOTICE.txt (musl and Rust std notices)')
    for s in ('src/nport/Cargo.toml', 'src/nport/Cargo.lock', 'src/nport/src/main.rs'):
        if s not in entries:
            raise SystemExit('tools/nport/nport ships without its source %s (TOP_FILES nport block)' % s)
    if 'tools/nport/rules/PACKS' not in entries:
        raise SystemExit('tools/nport/rules/PACKS is missing')
    packs = {}
    for l in entries['tools/nport/rules/PACKS'].decode().splitlines():
        w = l.split()
        if not w:
            continue
        if len(w) != 2 or not re.fullmatch(r'[0-9a-f]{64}', w[1]):
            raise SystemExit('tools/nport/rules/PACKS bad line: %r' % l)
        packs[w[0]] = w[1]
    if not packs:
        raise SystemExit('tools/nport/rules/PACKS has no packs')
    if 'tools/p/build' in entries:
        bvals = set(m.group(1) for m in re.finditer(r'^v ([0-9a-f]{64})$', entries['tools/p/build'].decode('utf-8', 'replace'), re.M))
        for pk, psha in packs.items():
            if psha not in bvals:
                raise SystemExit('tools/nport/rules/PACKS sha256 for %s (%s) is not in tools/p/build' % (pk, psha[:12]))
    if 'tools/nport/rules/INDEX' not in entries:
        raise SystemExit('tools/nport/rules/INDEX is missing')
    listed = {}
    for l in entries.get('tools/nport/rules/INDEX', b'').decode().splitlines():
        w = l.split()
        if len(w) == 3:
            listed['tools/nport/rules/' + w[2]] = (w[0], int(w[1]))
    jnp = sorted(n for n in names if n.endswith('.jnp') or (n.startswith('tools/nport/rules/dex/') and n.endswith('.dex')))
    if not jnp or sorted(listed) != jnp:
        raise SystemExit('tools/nport/rules/INDEX does not name exactly the rule and shared dex files of the zip')
    for n, (s, sz) in listed.items():
        got_sha = hashlib.sha256(entries[n]).hexdigest()
        if got_sha != s or len(entries[n]) != sz:
            raise SystemExit('%s is not its rules/INDEX line' % n)
        if n.startswith('tools/nport/rules/dex/') and n.endswith('.dex'):
            stem = n[len('tools/nport/rules/dex/'):-4]
            if not re.fullmatch(r'[0-9a-f]{16}', stem) or got_sha[:16] != stem:
                raise SystemExit('%s filename sha16 does not match its content sha256 %s' % (n, got_sha[:16]))
    for n in jnp:
        if n.endswith('.jnp'):
            pk_dir = n[len('tools/nport/rules/'):].split('/', 1)[0]
            if pk_dir not in packs:
                raise SystemExit('%s belongs to pack %s not listed in rules/PACKS' % (n, pk_dir))
    dex_lookup = lambda sha16: entries.get('tools/nport/rules/dex/%s.dex' % sha16)
    for pk in packs:
        pk_jnps = [n for n in jnp if n.startswith('tools/nport/rules/%s/' % pk) and n.endswith('.jnp')]
        if not pk_jnps:
            raise SystemExit('tools/nport/rules/%s has no .jnp rule files (listed in PACKS)' % pk)
        ours_key = 'tools/nport/rules/%s/ours.txt' % pk
        if ours_key not in entries or not entries[ours_key].strip():
            raise SystemExit('%s is missing or empty (odexcheck requires it)' % ours_key)
        ours_set = _class_list_entries(entries[ours_key])
        has_c = any(n.rsplit('/', 1)[-1].startswith('c-') for n in pk_jnps)
        ours_c_key = 'tools/nport/rules/%s/ours-c.txt' % pk
        ours_c_set = None
        if has_c:
            if ours_c_key not in entries or not entries[ours_c_key].strip():
                raise SystemExit('%s is missing or empty (required for c-*.jnp fallback rules)' % ours_c_key)
            ours_c_set = _class_list_entries(entries[ours_c_key])
            expected_c = ours_set - OPT_CLASSES
            if ours_c_set != expected_c:
                raise SystemExit('%s does not equal ours.txt - OPT_CLASSES (missing=%s, extra=%s)' % (
                    ours_c_key, sorted(expected_c - ours_c_set)[:8], sorted(ours_c_set - expected_c)[:8]))
        for n in pk_jnps:
            rpk, added = jnp_added_classes(entries[n], dex_lookup, n)
            if rpk != pk:
                raise SystemExit('%s declares pack %r, expected %r' % (n, rpk, pk))
            base_name = n.rsplit('/', 1)[-1]
            want_set = ours_c_set if base_name.startswith('c-') else ours_set
            if added != want_set:
                miss = sorted(added - want_set)
                extra = sorted(want_set - added)
                raise SystemExit('%s does not match %s added classes (missing=%s, extra=%s)' % (
                    ours_c_key if base_name.startswith('c-') else ours_key, n, miss[:8], extra[:8]))
        unv_key = 'tools/nport/rules/%s/unverified.txt' % pk
        if unv_key in entries:
            unv_set = _class_list_entries(entries[unv_key])
            bad_unv = sorted(unv_set - ours_set)
            if bad_unv:
                raise SystemExit('%s lists classes not in %s: %s' % (unv_key, ours_key, bad_unv[:8]))
    has_jnp2 = any(entries[n][:4] == b'JNP2' for n in jnp if n.endswith('.jnp'))
    has_dex = any(n.startswith('tools/nport/rules/dex/') and n.endswith('.dex') for n in jnp)
    if has_jnp2 and not has_dex:
        raise SystemExit('JNP2 rule files present without indexed tools/nport/rules/dex/*.dex')
    print('nport: %s (sha256 %s), %d packs, %d indexed rule/dex files' % ('tools/nport/nport', pin[0][:12], len(packs), len(jnp)))


def main():
    data = (PKG / 'NEMESIS.data.in').read_text(encoding='utf-8')
    ver = os.environ.get('JMK_LP_VERSION', LP_VERSION)
    ap_floor = os.environ.get('JMK_LP_AP_FLOOR')   # a TEST build only: the AutoPlay test build it is tried with (0.6.17.5) is below the release floor in depends
    if ap_floor:
        if '--release' in sys.argv[1:] or not re.match(r'^\d+(\.\d+)+$', ap_floor):
            raise SystemExit('JMK_LP_AP_FLOOR is for test builds and a plain version')
        data = re.sub(r'jmk-autoplay@>=[0-9.]+', 'jmk-autoplay@>=' + ap_floor, data)
    if not VERSION_RE.match(ver):
        raise SystemExit('version %r' % ver)
    if '--release' in sys.argv[1:] and not re.match(r'^\d+\.\d+\.\d+$', ver):
        raise SystemExit('a release has three version numbers, not %r (the fourth number is for a test build)' % ver)
    tg = targets()
    sect = sections(tg)
    entries = {}
    for path in sorted(PKG.rglob('*')):
        if not path.is_file() or path.name.startswith('.') or '__pycache__' in path.parts or path.name.endswith('.in') or path.relative_to(PKG).as_posix() == 'targets':   # targets: the builder's own input (NEMESIS.data carries it)
            continue
        entries[path.relative_to(PKG).as_posix()] = path.read_bytes()
    nem = data.replace('@VERSION@', ver).rstrip('\n') + '\n\n' + sect
    if len(field(nem, 'short-desc')) > 64 or len(field(nem, 'detailed-desc')) > 256:
        raise SystemExit('short-desc must be <= 64 and detailed-desc <= 256 characters')
    entries['NEMESIS.data'] = built_stamp(nem.encode('utf-8'))
    entries['migrate.meta'] = (PKG / 'migrate.meta.in').read_text().replace('@VERSION@', ver).replace('@LEGACY_BELOW@', LEGACY_BELOW).encode('utf-8')
    for rid in RECIPES:
        entries['tools/recipes/%s.recipe' % rid] = (RECIPES_DIR / (rid + '.recipe')).read_bytes()
    for rid in recipes2_order():
        entries['tools/recipes2/%s.r2' % rid] = (RECIPES2_DIR / (rid + '.r2')).read_bytes()
    for name in TOP_FILES:
        if not (PROJECT / name).is_file():
            raise SystemExit('missing ' + name)
        entries[name] = (PROJECT / name).read_bytes()
    for path in sorted((PROJECT / 'LICENSES').iterdir()):
        if path.is_file():
            entries['LICENSES/' + path.name] = path.read_bytes()
    if '--release' in sys.argv[1:]:
        car_code_gate(entries)
    out = PROJECT / 'dist' / 'release' / ('jmk-autoplay-hud-%s.zip' % ver) if '--release' in sys.argv[1:] else PROJECT / 'dist' / 'test' / ('jmk-autoplay-hud-%s-lp.zip' % ver)
    if '--release' in sys.argv[1:] and os.environ.get('JMK_LP_OUT_DIR'):   # release.sh stages the zip and moves it into dist/release after its gates
        out = Path(os.environ['JMK_LP_OUT_DIR']) / out.name
    out.parent.mkdir(parents=True, exist_ok=True)
    execs = ('tools/hud-step', 'tools/lpatch', 'tools/nport/nport')   # 0.8.0: nport (hud-step sets 0755 itself too: the mode may not survive the unpack)
    nport_gate(entries)
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as z:
        for name in sorted(entries):
            info = zipfile.ZipInfo(name, FIXED)
            info.external_attr = (0o755 if name.endswith('.sh') or name in execs else 0o644) << 16
            info.compress_type = zipfile.ZIP_DEFLATED
            info.create_system = 3
            z.writestr(info, entries[name])
    blob = out.read_bytes()
    print('%s  %d bytes  %d files  targets=%d' % (out, len(blob), len(entries), len(tg)))
    print('md5    ' + hashlib.md5(blob).hexdigest())
    print('sha256 ' + hashlib.sha256(blob).hexdigest())


if __name__ == '__main__':
    main()
