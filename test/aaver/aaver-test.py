"""aaver-test.py <aaver.bin>: jmk-autoplay-hud (AGPL-3.0). The reader alone in Unicorn (ARM, Thumb): the state the stock Controller::sendVersionRequest leaves
before its six stores (r0 = r4 = the buffer, r5 = 0, r8 = this, r9-r11 the caller's), the open / read / close system calls answered by a fake file table, the log
stub reading its arguments. Checked per case: the six bytes, r1 = buffer and r2 = 6, r6 = minor and r7 = major, r4 r5 r8 r9 r10 r11 and sp as they came, the way
back to ver+0x24 (Thumb), the one log line. Needs the unicorn module (pip); without it: SKIP (exit 0)."""
import struct, sys
try:
    from unicorn import Uc, UC_ARCH_ARM, UC_MODE_THUMB, UC_HOOK_INTR, UC_HOOK_CODE
    from unicorn.arm_const import *
except ImportError:
    print('SKIP  aaver: no unicorn module'); sys.exit(0)
code = open(sys.argv[1], 'rb').read()
BASE_OFF = code.index(b'/data/local/tmp/jmk-autoplay/aa-version') - 8   # the two link words sit right before the path
CODE, STACK, BUF, RET, LOGP = 0x100000, 0x300000, 0x400000, 0x500000, 0x600000
PATH = '/data/local/tmp/jmk-autoplay/aa-version'
def cstr(mu, a):
    s = b''
    while True:
        c = bytes(mu.mem_read(a, 1))
        if c == b'\0': return s.decode()
        s += c; a += 1
def run(files):
    mu = Uc(UC_ARCH_ARM, UC_MODE_THUMB)
    for a in (CODE, STACK, BUF, RET, LOGP): mu.mem_map(a, 0x10000)
    c = bytearray(code)
    struct.pack_into('<i', c, BASE_OFF, (RET | 1) - (CODE + BASE_OFF))     # ret -> ver+0x24 (Thumb)
    struct.pack_into('<i', c, BASE_OFF + 4, LOGP - (CODE + BASE_OFF))     # logp -> the stub (ARM)
    mu.mem_write(CODE, bytes(c)); mu.mem_write(LOGP, b'\x1e\xff\x2f\xe1')  # bx lr (ARM)
    mu.mem_write(BUF, b'\xee' * 8)
    regs = {UC_ARM_REG_R0: BUF, UC_ARM_REG_R4: BUF, UC_ARM_REG_R5: 0, UC_ARM_REG_R8: 0x8888, UC_ARM_REG_R9: 0x9999, UC_ARM_REG_R10: 0xaaaa,
            UC_ARM_REG_R11: 0xbbbb, UC_ARM_REG_SP: STACK + 0x8000, UC_ARM_REG_LR: 0x12345, UC_ARM_REG_R6: 0x66, UC_ARM_REG_R7: 0x77}
    for r, v in regs.items(): mu.reg_write(r, v)
    st = {'fds': {}, 'logs': [], 'calls': []}
    def intr(mu, intno, ud):
        nr = mu.reg_read(UC_ARM_REG_R7); r0, r1, r2 = (mu.reg_read(x) for x in (UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2))
        st['calls'].append(nr)
        if nr == 5:
            p = cstr(mu, r0); f = files.get(p)
            if p != PATH: rv = -2
            elif f is None: rv = -2
            elif f == 'EACCES': rv = -13
            else: fd = 3 + len(st['fds']); st['fds'][fd] = [f, 0]; rv = fd
        elif nr == 3:
            f = st['fds'].get(r0)
            if f is None: rv = -9
            else: d = f[0][f[1]:f[1] + r2]; f[1] += len(d); mu.mem_write(r1, d); rv = len(d)
        elif nr == 6: rv = 0 if st['fds'].pop(r0, None) is not None else -9
        else: rv = -38
        mu.reg_write(UC_ARM_REG_R0, rv & 0xffffffff)
    def code_hook(mu, addr, size, ud):
        if addr == LOGP:
            sp = mu.reg_read(UC_ARM_REG_SP); a = struct.unpack('<3i', bytes(mu.mem_read(sp, 12)))
            st['logs'].append((mu.reg_read(UC_ARM_REG_R0), mu.reg_read(UC_ARM_REG_R1), cstr(mu, mu.reg_read(UC_ARM_REG_R2)), cstr(mu, mu.reg_read(UC_ARM_REG_R3)) % a, sp % 8))
    mu.hook_add(UC_HOOK_INTR, intr); mu.hook_add(UC_HOOK_CODE, code_hook, begin=LOGP, end=LOGP + 4)
    mu.emu_start(CODE | 1, RET, count=2000)
    pc = mu.reg_read(UC_ARM_REG_PC); r = {n: mu.reg_read(x) for n, x in (('r1', UC_ARM_REG_R1), ('r2', UC_ARM_REG_R2), ('r4', UC_ARM_REG_R4), ('r5', UC_ARM_REG_R5),
            ('r6', UC_ARM_REG_R6), ('r7', UC_ARM_REG_R7), ('r8', UC_ARM_REG_R8), ('r9', UC_ARM_REG_R9), ('r10', UC_ARM_REG_R10), ('r11', UC_ARM_REG_R11), ('sp', UC_ARM_REG_SP))}
    thumb = bool(mu.reg_read(UC_ARM_REG_CPSR) & 0x20)
    return pc, thumb, r, bytes(mu.mem_read(BUF, 8)), st
ok = bad = 0
def check(name, cond, info=''):
    global ok, bad
    if cond: ok += 1; print('ok    ' + name)
    else: bad += 1; print('FAIL  ' + name + ('  ' + info if info else ''))
cases = [('no file: 1.6, read=0', {}, 1, 6, 0), ('an empty file: 1.6, read=0', {PATH: b''}, 1, 6, 0), ('"1.6\\n": 1.6, read=1', {PATH: b'1.6\n'}, 1, 6, 1),
         ('"6.1\\n": 6.1, read=1', {PATH: b'6.1\n'}, 6, 1, 1), ('"6.1" with no newline: 6.1', {PATH: b'6.1'}, 6, 1, 1), ('garbage "xyz\\n": 1.6, read=0', {PATH: b'xyz\n'}, 1, 6, 0),
         ('"6.2\\n" (not a known value): 1.6, read=0', {PATH: b'6.2\n'}, 1, 6, 0), ('"1.6" short read "1." (2 bytes): 1.6, read=0', {PATH: b'1.'}, 1, 6, 0),
         ('permission refused (EACCES): 1.6, read=0', {PATH: 'EACCES'}, 1, 6, 0), ('"61.6" (a longer value): 1.6, read=0', {PATH: b'61.6\n'}, 1, 6, 0)]
for name, files, M, m, rd in cases:
    try: pc, thumb, r, buf, st = run(files)
    except Exception as x: check(name, False, 'emulation: %r' % x); continue
    check(name, buf[:6] == bytes([0, 1, 0, M, 0, m]) and buf[6:] == b'\xee\xee', 'bytes %s' % buf.hex())
    check('  back at ver+0x24 in Thumb, r1 = buffer, r2 = 6, r6 = %d, r7 = %d' % (m, M), pc == RET and thumb and r['r1'] == BUF and r['r2'] == 6 and r['r6'] == m and r['r7'] == M, repr((hex(pc), thumb, r)))
    check('  r4 r5 r8 r9 r10 r11 and sp as they came', (r['r4'], r['r5'], r['r8'], r['r9'], r['r10'], r['r11'], r['sp']) == (BUF, 0, 0x8888, 0x9999, 0xaaaa, 0xbbbb, STACK + 0x8000), repr(r))
    want = (0, 5, 'JMKHUD', 'aav read=%d v=%d.%d' % (rd, M, m), 0)
    check('  one log line: main, W, JMKHUD, "%s", the stack 8-aligned at the call' % want[3], st['logs'] == [want], repr(st['logs']))
    check('  the file closed when opened (no fd left)', not st['fds'], repr(st['fds']))
print('---- %d passed, %d failed' % (ok, bad)); sys.exit(1 if bad else 0)
