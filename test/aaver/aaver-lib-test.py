"""aaver-lib-test.py <patched libautoreceiver_infobank.so>...: jmk-autoplay-hud (AGPL-3.0). The REAL patched library (the aa-guidance-infobank recipe applied by
AutoPlay's so-port) in Unicorn: its PT_LOAD segments (the added one too) mapped, Controller::sendVersionRequest run from its first instruction; its calls are caught at
their targets (read from objdump: operator new[], the internal send, operator delete[], __android_log_buf_print) and the open / read / close system calls answered
by a fake file table. Checked per case: the 6 bytes the send gets, the send's length 6, our log line, the stock log line's two numbers, the function returns 0 with
sp as it came. Needs unicorn and objdump (Apple's works); without unicorn: SKIP."""
import re, struct, subprocess, sys
try:
    from unicorn import Uc, UC_ARCH_ARM, UC_MODE_THUMB, UC_HOOK_INTR, UC_HOOK_CODE
    from unicorn.arm_const import *
except ImportError:
    print('SKIP  aaver-lib: no unicorn module'); sys.exit(0)
PATH = '/data/local/tmp/jmk-autoplay/aa-version'
def loads(blob):
    phoff, = struct.unpack_from('<I', blob, 0x1c); phentsize, phnum = struct.unpack_from('<HH', blob, 0x2a)
    for i in range(phnum):
        t, off, va, pa, fsz, msz, fl, al = struct.unpack_from('<8I', blob, phoff + i * phentsize)
        if t == 1: yield off, va, fsz, msz
def plan(path):
    sym = subprocess.check_output(['objdump', '-T', path]).decode()
    a = int(next(l.split()[0] for l in sym.splitlines() if l.endswith('_ZN10Controller18sendVersionRequestEv')), 16) & ~1
    dis = subprocess.check_output(['objdump', '-d', '--triple=thumbv7', '--start-address=%d' % a, '--stop-address=%d' % (a + 0x4c), path]).decode()
    calls = {}
    for l in dis.splitlines():
        m = re.search(r'\s(blx?)\s+0x([0-9a-f]+) <([^>]+)>', l)
        if m:
            n = m.group(3); t = int(m.group(2), 16)
            calls['new' if 'Znaj' in n else 'delete' if 'ZdaPv' in n else 'log' if 'log_buf_print' in n else 'send'] = t
    return a, calls
def cstr(mu, a):
    s = b''
    while True:
        c = bytes(mu.mem_read(a, 1))
        if c == b'\0': return s.decode(errors='replace')
        s += c; a += 1
def run(path, files):
    blob = open(path, 'rb').read(); fn, calls = plan(path)
    mu = Uc(UC_ARCH_ARM, UC_MODE_THUMB)
    for off, va, fsz, msz in loads(blob):
        lo = va & ~0xfff; hi = (va + msz + 0xfff) & ~0xfff
        mu.mem_map(lo, hi - lo); mu.mem_write(va, blob[off:off + fsz])
    HEAP, STACK, THIS, END = 0x7000000, 0x7100000, 0x7200000, 0x7300000
    for x in (HEAP, STACK, THIS, END): mu.mem_map(x, 0x10000)
    st = {'fds': {}, 'logs': [], 'send': None, 'new': 0, 'delete': 0}
    def ret(mu): mu.reg_write(UC_ARM_REG_PC, mu.reg_read(UC_ARM_REG_LR))
    def hook(mu, addr, size, ud):
        r = lambda x: mu.reg_read(x)
        if addr == calls['new'] & ~1: st['new'] += 1; mu.reg_write(UC_ARM_REG_R0, HEAP); ret(mu)
        elif addr == calls['delete'] & ~1: st['delete'] += 1; ret(mu)
        elif addr == calls['send'] & ~1: st['send'] = (r(UC_ARM_REG_R0), bytes(mu.mem_read(r(UC_ARM_REG_R1), 6)), r(UC_ARM_REG_R2)); mu.reg_write(UC_ARM_REG_R0, 0); ret(mu)
        elif addr == calls['log'] & ~1:
            sp = r(UC_ARM_REG_SP); a = struct.unpack('<3i', bytes(mu.mem_read(sp, 12))); fmt = cstr(mu, r(UC_ARM_REG_R3))
            try: txt = fmt % a[:fmt.count('%') - 2 * fmt.count('%%')]
            except Exception: txt = fmt + ' %r' % (a,)
            st['logs'].append((r(UC_ARM_REG_R0), r(UC_ARM_REG_R1), cstr(mu, r(UC_ARM_REG_R2)), txt)); mu.reg_write(UC_ARM_REG_R0, 1); ret(mu)
    for k in ('new', 'delete', 'send', 'log'): mu.hook_add(UC_HOOK_CODE, hook, begin=calls[k] & ~1, end=(calls[k] & ~1) + 1)
    def intr(mu, intno, ud):
        nr = mu.reg_read(UC_ARM_REG_R7); r0, r1, r2 = (mu.reg_read(x) for x in (UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2))
        if nr == 5:
            p = cstr(mu, r0); f = files.get(p) if p == PATH else None
            if f is None: rv = -2
            elif f == 'EACCES': rv = -13
            else: fd = 3 + len(st['fds']); st['fds'][fd] = [f, 0]; rv = fd
        elif nr == 3:
            f = st['fds'][r0]; d = f[0][f[1]:f[1] + r2]; f[1] += len(d); mu.mem_write(r1, d); rv = len(d)
        elif nr == 6: st['fds'].pop(r0, None); rv = 0
        else: rv = -38
        mu.reg_write(UC_ARM_REG_R0, rv & 0xffffffff)
    mu.hook_add(UC_HOOK_INTR, intr)
    mu.reg_write(UC_ARM_REG_R0, THIS); mu.reg_write(UC_ARM_REG_SP, STACK + 0x8000); mu.reg_write(UC_ARM_REG_LR, END | 1)
    mu.emu_start(fn | 1, END, count=5000)
    return mu.reg_read(UC_ARM_REG_R0), mu.reg_read(UC_ARM_REG_SP), st, THIS, STACK + 0x8000
ok = bad = 0
def check(name, cond, info=''):
    global ok, bad
    if cond: ok += 1; print('ok    ' + name)
    else: bad += 1; print('FAIL  ' + name + ('  ' + info if info else ''))
cases = [('no file', {}, 1, 6, 0), ('"1.6\\n"', {PATH: b'1.6\n'}, 1, 6, 1), ('"6.1\\n"', {PATH: b'6.1\n'}, 6, 1, 1), ('garbage', {PATH: b'zz\n'}, 1, 6, 0),
         ('EACCES', {PATH: 'EACCES'}, 1, 6, 0), ('empty', {PATH: b''}, 1, 6, 0)]
for lib in sys.argv[1:]:
    tag = subprocess.check_output(['md5', '-q', lib]).decode()[:8]
    for name, files, M, m, rd in cases:
        try: rv, sp, st, this, sp0 = run(lib, files)
        except Exception as x: check('%s %s' % (tag, name), False, 'emulation: %r' % x); continue
        s = st['send']
        check('%s %s: the send gets [0,1,0,%d,0,%d], length 6, from this' % (tag, name, M, m), s is not None and s[0] == this and s[1] == bytes([0, 1, 0, M, 0, m]) and s[2] == 6, repr(s))
        ours = [l for l in st['logs'] if l[2] == 'JMKHUD']; stock = [l for l in st['logs'] if l[2] != 'JMKHUD']
        check('  our line: main W JMKHUD "aav read=%d v=%d.%d"' % (rd, M, m), ours == [(0, 5, 'JMKHUD', 'aav read=%d v=%d.%d' % (rd, M, m))], repr(ours))
        check('  the stock log line carries %d and %d' % (M, m), len(stock) == 1 and ('%d' % M) in stock[0][3] and ('%d' % m) in stock[0][3], repr(stock))
        check('  returns 0, sp as it came, new[] once, delete[] once, no fd left', rv == 0 and sp == sp0 and st['new'] == 1 and st['delete'] == 1 and not st['fds'], repr((rv, hex(sp), st['new'], st['delete'], st['fds'])))
print('---- %d passed, %d failed' % (ok, bad)); sys.exit(1 if bad else 0)
