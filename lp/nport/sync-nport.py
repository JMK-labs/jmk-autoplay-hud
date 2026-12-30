#!/usr/bin/env python3
"""The native dex porter nport in the HUD package (PROCESS-FLOWS 6t "2c. nport"; AGPL-3.0, see LICENSE).

    python3 lp/nport/sync-nport.py [--arm <nport-arm>] [--rules <rules root>] [--no-repro]
    python3 lp/nport/sync-nport.py --check            # the package's nport files agree with each other and with tools/nport (lp/test/nport-pkg-test.sh)

The crate lives in <top>/tools/nport (shared by the HUD, split and .so porters); the HUD zip must carry the source of every binary it ships, and the source list
(lp/build_lp_package.py TOP_FILES, counted by the release audit) covers apps/jmk-autoplay-hud/src only. So this script:
  1. copies the files that build the car's binary (BUILD_FILES: Cargo.toml, Cargo.lock, .cargo/config.toml, Dockerfile, build.sh, LICENSES-crates.txt, src/*) from tools/nport
     to src/nport (tests, the gate and the interface notes stay in tools/nport: not needed to build, and not public text) and writes their names into TOP_FILES between the
     "# nport-src-start" / "# nport-src-end" lines;
  2. rebuilds the ARMv7 binary from src/nport in Docker (src/nport/build.sh: the pinned image, --locked --offline, fixed paths) unless --no-repro, and refuses an --arm binary
     whose sha256 differs from that rebuild (same source -> same bytes);
  3. writes lp/package/tools/nport/nport, nport.sha256 (THE pin: "<sha256>  nport"; hud-step's eng= word takes its first 8 hex) and nport.md5 (what hud-step checks on the
     car: the tool shell has only md5);
  4. copies the rule files <rules>/<pack>/*.jnp of the packs the package carries (tools/porter/packs) to lp/package/tools/nport/rules/<pack>/ and writes rules/INDEX
     "<sha256> <bytes> <pack>/<file>" (no build names: those stay in the Mac's own index).
Defaults: --arm ~/.cache/nport-build/out/nport-arm, --rules ~/.cache/nport-test/port/rules (tools/nport/test/port-gate.py make).
"""
import hashlib, os, re, shutil, subprocess, sys, tempfile
from pathlib import Path

LP = Path(__file__).resolve().parent.parent
HUD = LP.parent
TOP = HUD.parent.parent
CRATE = TOP / 'tools' / 'nport'
SRC = HUD / 'src' / 'nport'
PKG_N = LP / 'package' / 'tools' / 'nport'
PACKS = LP / 'package' / 'tools' / 'porter' / 'packs'
BUILDER = LP / 'build_lp_package.py'
ARM = 'armv7-unknown-linux-musleabi'


HOST_ONLY = {'src/find.rs', 'src/migrate.rs', 'src/spec.rs', 'src/verify.rs', 'src/canon.rs', 'src/stock.rs'}
HOST_ONLY_MODS = ('stock', 'canon', 'spec', 'find', 'verify', 'migrate')


def shipped_bytes(rel, raw):
    """다4: transform shipped src/nport copies so extracting ONLY src/nport into an empty dir builds the ARM binary cleanly (tools/nport stays untouched)."""
    if rel == 'src/lib.rs':
        text = raw.decode('utf-8')
        for mod in HOST_ONLY_MODS:
            text = re.sub(r'#\[cfg\(feature = "host"\)\]\npub mod ' + mod + r';\n', '', text)
        return text.encode('utf-8')
    if rel == 'build.sh':
        text = raw.decode('utf-8')
        text = text.replace('  run cargo clippy --locked --offline --features host -- -D warnings\n', '')
        text = text.replace('  test) run cargo test --locked --offline --features host ;;\n', '  test) run cargo test --locked --offline ;;\n')
        text = text.replace('    run cargo build --locked --offline --release --features host\n', '')
        text = text.replace(
            '    run sh -c "cp /target/$arm/release/nport /out/nport-arm && cp /target/release/nport /out/nport-host"\n',
            '    run sh -c "cp /target/$arm/release/nport /out/nport-arm"\n',
        )
        text = text.replace('    run cargo test --locked --offline --features host\n', '    run cargo test --locked --offline\n')
        text = text.replace('    ls -l "$out/nport-arm" "$out/nport-host"\n', '    ls -l "$out/nport-arm"\n')
        return text.encode('utf-8')
    return raw


def build_files(root):
    fixed = ['Cargo.toml', 'Cargo.lock', '.cargo/config.toml', 'Dockerfile', 'build.sh', 'LICENSES-crates.txt']
    srcs = sorted(
        p.relative_to(root).as_posix()
        for p in (root / 'src').rglob('*')
        if p.is_file() and p.relative_to(root).as_posix() not in HOST_ONLY
    )
    return fixed + srcs


def sha256(b):
    return hashlib.sha256(b).hexdigest()


def is_arm_exec(b):
    return b[:4] == b'\x7fELF' and b[4] == 1 and b[16] == 2 and b[18] == 40


def top_block(files):
    lines = ['             # nport-src-start (lp/nport/sync-nport.py writes this block: the source of tools/nport/nport, a copy of <top>/tools/nport)\n']
    for i in range(0, len(files), 3):
        lines.append('             ' + ' '.join("'src/nport/%s'," % f for f in files[i:i + 3]) + '\n')
    lines.append('             # nport-src-end\n')
    return ''.join(lines)


def write_top_files(files):
    text = BUILDER.read_text()
    m = re.search(r'^ *# nport-src-start.*?^ *# nport-src-end\n', text, re.M | re.S)
    if not m:
        raise SystemExit('%s: no "# nport-src-start" / "# nport-src-end" lines in TOP_FILES' % BUILDER)
    BUILDER.write_text(text[:m.start()] + top_block(files) + text[m.end():])


def listed_nport():
    text = BUILDER.read_text()
    m = re.search(r'^ *# nport-src-start.*?^ *# nport-src-end\n', text, re.M | re.S)
    return re.findall(r"'src/nport/([^']+)'", m.group(0)) if m else None


def repro(src):
    """the ARMv7 binary built from <src> in Docker via `bash build.sh` in a fresh empty dir (proves shipped src/nport alone builds byte-identically)"""
    base = Path.home() / '.cache' / 'nport-build-hud'   # colima mounts only the home folder; never the crate's own cache (another session's builds)
    base.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=str(base)) as d:   # a fresh cache and target folder: built from nothing
        work = Path(d) / 'nport'
        shutil.copytree(src, work)
        env = dict(os.environ, NPORT_CACHE=d, NPORT_OUT=d + '/out')
        r = subprocess.run(['bash', str(work / 'build.sh')], env=env, capture_output=True, text=True)
        if r.returncode != 0:
            raise SystemExit('the Docker standalone build.sh of src/nport failed: ' + (r.stderr or r.stdout)[-1000:])
        return (Path(d) / 'out' / 'nport-arm').read_bytes()


def check():
    """0 = consistent; prints one line per finding"""
    bad = []
    files = build_files(CRATE) if CRATE.is_dir() else None
    have = listed_nport()
    if have is None:
        bad.append('TOP_FILES has no nport-src block')
    if files is not None:
        for f in files:
            a, b = CRATE / f, SRC / f
            if not b.is_file() or shipped_bytes(f, a.read_bytes()) != b.read_bytes():
                bad.append('src/nport/%s is not shipped tools/nport/%s (run lp/nport/sync-nport.py)' % (f, f))
        # 다4: shipped src/nport must be self-contained (no missing mod decls in lib.rs, no --features host in build.sh)
        if (SRC / 'src' / 'lib.rs').is_file():
            lib_t = (SRC / 'src' / 'lib.rs').read_text()
            for mod in re.findall(r'^\s*(?:pub\s+)?mod\s+([a-zA-Z0-9_]+)\s*;', lib_t, re.M):
                if not ((SRC / 'src' / (mod + '.rs')).is_file() or (SRC / 'src' / mod / 'mod.rs').is_file()):
                    bad.append('src/nport/src/lib.rs declares mod %s which is missing from src/nport/src/' % mod)
        if (SRC / 'build.sh').is_file() and '--features host' in (SRC / 'build.sh').read_text():
            bad.append('src/nport/build.sh still invokes --features host (must build ARM standalone)')
        extra_src = sorted(
            p.relative_to(SRC).as_posix()
            for p in (SRC / 'src').rglob('*')
            if p.is_file()
        ) if (SRC / 'src').is_dir() else []
        extra = sorted((set(build_files(SRC)) | set(extra_src)) - set(files)) if SRC.is_dir() else []
        bad += ['src/nport/%s is not in car build_files' % f for f in extra]
        if have is not None and sorted(have) != sorted(files):
            bad.append('TOP_FILES nport block %s != the build files %s' % (sorted(have), sorted(files)))
    binp = PKG_N / 'nport'
    if binp.exists():
        b = binp.read_bytes()
        pin = (PKG_N / 'nport.sha256').read_text().split() if (PKG_N / 'nport.sha256').exists() else ['-']
        md5 = (PKG_N / 'nport.md5').read_text().split() if (PKG_N / 'nport.md5').exists() else ['-']
        if not is_arm_exec(b):
            bad.append('tools/nport/nport is not an ARM executable')
        if sha256(b) != pin[0]:
            bad.append('tools/nport/nport sha256 %s != nport.sha256 %s' % (sha256(b), pin[0]))
        if hashlib.md5(b).hexdigest() != md5[0]:
            bad.append('tools/nport/nport md5 != nport.md5')
        idx = PKG_N / 'rules' / 'INDEX'
        listed = {}
        for l in (idx.read_text().splitlines() if idx.exists() else []):
            w = l.split()
            if len(w) == 3:
                listed[w[2]] = (w[0], int(w[1]))
        on_disk = sorted(
            p.relative_to(PKG_N / 'rules').as_posix()
            for p in (PKG_N / 'rules').rglob('*')
            if p.is_file() and (p.suffix == '.jnp' or (p.parent.name == 'dex' and p.suffix == '.dex'))
        ) if (PKG_N / 'rules').is_dir() else []
        if sorted(listed) != on_disk:
            bad.append('rules/INDEX does not name exactly the .jnp and dex/*.dex files (%d listed, %d there)' % (len(listed), len(on_disk)))
        for n, (s, sz) in listed.items():
            p = PKG_N / 'rules' / n
            if p.exists() and (sha256(p.read_bytes()) != s or p.stat().st_size != sz):
                bad.append('rules/%s is not its INDEX line' % n)
        # 1.0.3: verify every pack's ours.txt matches the exact added classes of every .jnp rule in that pack
        packs_f = PKG_N / 'rules' / 'PACKS'
        if packs_f.is_file():
            import importlib.util
            sp = importlib.util.spec_from_file_location('_hud_bld', str(BUILDER))
            bm = importlib.util.module_from_spec(sp)
            sp.loader.exec_module(bm)
            dex_lookup = lambda sha16: (PKG_N / 'rules' / 'dex' / (sha16 + '.dex')).read_bytes() if (PKG_N / 'rules' / 'dex' / (sha16 + '.dex')).is_file() else None
            for l in packs_f.read_text().splitlines():
                w = l.split()
                if not w:
                    continue
                pk = w[0]
                ours_p = PKG_N / 'rules' / pk / 'ours.txt'
                if not ours_p.is_file():
                    bad.append('rules/%s/ours.txt is missing' % pk)
                    continue
                ours_set = bm._class_list_entries(ours_p.read_bytes())
                pk_jnps = sorted((PKG_N / 'rules' / pk).glob('*.jnp'))
                has_c = any(jp.name.startswith('c-') for jp in pk_jnps)
                ours_c_p = PKG_N / 'rules' / pk / 'ours-c.txt'
                ours_c_set = None
                if has_c:
                    if not ours_c_p.is_file():
                        bad.append('rules/%s/ours-c.txt is missing (required for c-*.jnp)' % pk)
                    else:
                        ours_c_set = bm._class_list_entries(ours_c_p.read_bytes())
                        expected_c = ours_set - bm.OPT_CLASSES
                        if ours_c_set != expected_c:
                            bad.append('rules/%s/ours-c.txt != ours.txt - OPT_CLASSES (missing=%s extra=%s)' % (
                                pk, sorted(expected_c - ours_c_set)[:6], sorted(ours_c_set - expected_c)[:6]))
                for jp in pk_jnps:
                    try:
                        rpk, added = bm.jnp_added_classes(jp.read_bytes(), dex_lookup, 'rules/%s/%s' % (pk, jp.name))
                        want_set = (ours_c_set if ours_c_set is not None else (ours_set - bm.OPT_CLASSES)) if jp.name.startswith('c-') else ours_set
                        if rpk != pk:
                            bad.append('rules/%s/%s declares pack %r != %r' % (pk, jp.name, rpk, pk))
                        elif added != want_set:
                            bad.append('rules/%s/%s mismatch vs %s (missing=%s extra=%s)' % (
                                pk, 'ours-c.txt' if jp.name.startswith('c-') else 'ours.txt', jp.name,
                                sorted(added - want_set)[:6], sorted(want_set - added)[:6]))
                    except SystemExit as e:
                        bad.append(str(e))
                unv_p = PKG_N / 'rules' / pk / 'unverified.txt'
                if unv_p.is_file():
                    unv_bad = sorted(bm._class_list_entries(unv_p.read_bytes()) - ours_set)
                    if unv_bad:
                        bad.append('rules/%s/unverified.txt has classes not in ours.txt: %s' % (pk, unv_bad[:6]))
    for x in bad:
        print('FAIL  ' + x)
    print('nport package: %s' % ('ok' if not bad else '%d finding(s)' % len(bad)))
    return 1 if bad else 0


def main():
    a = sys.argv[1:]
    if '-h' in a or '--help' in a or [x for x in a if x.startswith('-') and x not in ('--check', '--sync-src', '--arm', '--rules', '--no-repro')]:
        raise SystemExit(__doc__)
    if '--check' in a:
        sys.exit(check())
    if '--sync-src' in a:
        if not CRATE.is_dir():
            raise SystemExit('no %s' % CRATE)
        files = build_files(CRATE)
        shutil.rmtree(SRC, ignore_errors=True)
        for f in files:
            (SRC / f).parent.mkdir(parents=True, exist_ok=True)
            data = shipped_bytes(f, (CRATE / f).read_bytes())
            (SRC / f).write_bytes(data)
            if f == 'build.sh':
                os.chmod(SRC / f, 0o755)
        write_top_files(files)
        print('src/nport: %d files synced from tools/nport (standalone ARM); TOP_FILES block written' % len(files))
        if '--no-repro' not in a and (PKG_N / 'nport').is_file():
            pin = sha256((PKG_N / 'nport').read_bytes())
            r = repro(SRC)
            if sha256(r) != pin:
                raise SystemExit('standalone src/nport build.sh gave %s != pinned %s' % (sha256(r), pin))
            print('reproducible: standalone src/nport build.sh -> %s' % pin)
        sys.exit(check())
    opt = lambda k, d: a[a.index(k) + 1] if k in a else d
    arm = Path(opt('--arm', str(Path.home() / '.cache' / 'nport-build' / 'out' / 'nport-arm')))
    rules = Path(opt('--rules', str(Path.home() / '.cache' / 'nport-test' / 'port' / 'rules')))
    if not CRATE.is_dir():
        raise SystemExit('no %s (cherry-pick the nport crate first)' % CRATE)
    files = build_files(CRATE)
    shutil.rmtree(SRC, ignore_errors=True)
    for f in files:
        (SRC / f).parent.mkdir(parents=True, exist_ok=True)
        data = shipped_bytes(f, (CRATE / f).read_bytes())
        (SRC / f).write_bytes(data)
        if f == 'build.sh':
            os.chmod(SRC / f, 0o755)
    write_top_files(files)
    print('src/nport: %d files from tools/nport; TOP_FILES block written' % len(files))
    b = arm.read_bytes()
    if not is_arm_exec(b):
        raise SystemExit('%s is not an ARM executable' % arm)
    if '--no-repro' not in a:
        r = repro(SRC)
        if sha256(r) != sha256(b):
            raise SystemExit('%s (sha256 %s) is not what src/nport builds to (%s): not shipped' % (arm, sha256(b), sha256(r)))
        print('reproducible: src/nport builds to %s' % sha256(b))
    PKG_N.mkdir(parents=True, exist_ok=True)
    (PKG_N / 'nport').write_bytes(b)
    (PKG_N / 'nport.sha256').write_text('%s  nport\n' % sha256(b))
    (PKG_N / 'nport.md5').write_text(hashlib.md5(b).hexdigest() + '\n')
    (PKG_N / 'rules').mkdir(parents=True, exist_ok=True)
    for old in list((PKG_N / 'rules').rglob('*.jnp')) + list((PKG_N / 'rules' / 'dex').glob('*.dex') if (PKG_N / 'rules' / 'dex').is_dir() else []):
        old.unlink()
    packs = sorted(p.name for p in PACKS.iterdir() if (p / 'jmk.meta').is_file()) if PACKS.is_dir() else sorted(p.name for p in rules.iterdir() if p.is_dir() and p.name != 'dex')
    lines, tot = [], 0
    for n in packs:
        for p in sorted((rules / n).glob('*.jnp')) if (rules / n).is_dir() else []:
            if not re.fullmatch(r'[abc]-[0-9a-f]{12}\.jnp', p.name):
                raise SystemExit('rule file name %s is not [abc]-<12 hex>.jnp' % p)
            d = PKG_N / 'rules' / n
            d.mkdir(parents=True, exist_ok=True)
            data = p.read_bytes()
            if data[:4] not in (b'JNP1', b'JNP2'):
                raise SystemExit('%s is not a JNP1/JNP2 rule file' % p)
            (d / p.name).write_bytes(data)
            lines.append('%s %d %s/%s' % (sha256(data), len(data), n, p.name))
            tot += len(data)
        ours_p = PKG_N / 'rules' / n / 'ours.txt'
        ours_c_p = PKG_N / 'rules' / n / 'ours-c.txt'
        c_jnps = list((PKG_N / 'rules' / n).glob('c-*.jnp')) if (PKG_N / 'rules' / n).is_dir() else []
        if c_jnps and ours_p.is_file():
            import importlib.util
            sp = importlib.util.spec_from_file_location('_hud_bld_s', str(BUILDER))
            bm = importlib.util.module_from_spec(sp)
            sp.loader.exec_module(bm)
            ours_lines = [x.strip() for x in ours_p.read_text(encoding='utf-8').splitlines() if x.strip() and x.strip() not in bm.OPT_CLASSES]
            ours_c_p.write_text('\n'.join(ours_lines) + '\n', encoding='utf-8')
        elif ours_c_p.is_file() and not c_jnps:
            ours_c_p.unlink()
    if (rules / 'dex').is_dir():
        dd = PKG_N / 'rules' / 'dex'
        dd.mkdir(parents=True, exist_ok=True)
        for p in sorted((rules / 'dex').glob('*.dex')):
            data = p.read_bytes()
            (dd / p.name).write_bytes(data)
            lines.append('%s %d dex/%s' % (sha256(data), len(data), p.name))
            tot += len(data)
    (PKG_N / 'rules').mkdir(parents=True, exist_ok=True)
    (PKG_N / 'rules' / 'INDEX').write_text('\n'.join(lines) + '\n')
    print('tools/nport/nport %d bytes sha256 %s; %d rule files (%d bytes) for %d packs' % (len(b), sha256(b), len(lines), tot, len(packs)))
    sys.exit(check())


if __name__ == '__main__':
    main()
