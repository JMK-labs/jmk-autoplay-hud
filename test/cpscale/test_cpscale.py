#!/usr/bin/env python3
"""Unit & ARMv7 Thumb-2 execution tests for carplay-core-scale.r2 and cpscale.S (AGPL-3.0, stdlib only).

Executes the ACTUAL machine-code bytes stored in lp/package/tools/cpscale/carplay-core-scale.r2
using a pure-Python ARMv7 Thumb-1/Thumb-2 CPU simulator with mock CoreFoundation objects,
refcount tracking, dynamic GOT literal-pool decoding, and virtual Linux syscalls (open/read/write/close).
"""
import os, struct, subprocess, sys, tempfile, unittest
from pathlib import Path

sys.dont_write_bytecode = True

HERE = Path(__file__).resolve().parent
HUD = HERE.parent.parent
RECIPE_PATH = HUD / 'lp' / 'package' / 'tools' / 'cpscale' / 'carplay-core-scale.r2'
ASM_PATH = HUD / 'src' / 'cpscale' / 'cpscale.S'
CFG_PATH = '/data/local/tmp/jmk-autoplay-hud/run/cp-scale'
HIT_PATH = '/data/local/tmp/jmk-autoplay-hud/run/cp-scale-hit'


def load_recipe():
    code = bytearray()
    links = {}
    for raw in RECIPE_PATH.read_text(encoding='utf-8').splitlines():
        l = raw.strip()
        if l.startswith('data hook '):
            code.extend(bytes.fromhex(l.split()[2]))
        elif l.startswith('link hook+0x'):
            ps = l.split()
            off = int(ps[1].split('+0x')[1], 16)
            links[off] = (ps[2], 'thumb' in ps)
    return bytes(code), links


class Thumb2Sim:
    """Minimal exact ARMv7 Thumb-1 / Thumb-2 simulator covering every instruction emitted by cpscale.S."""
    def __init__(self, mem_size=0x40000, base=0x10000):
        self.base = base
        self.mem = bytearray(mem_size)
        self.r = [0] * 16
        self.n = self.z = self.c = self.v = 0
        self.hooks = {}      # even addr -> fn(sim)
        self.files = {}      # path -> bytes
        self.fds = {}        # fd -> [path, mode, pos, bytearray]
        self.next_fd = 10
        self.steps = 0

    def wbytes(self, addr, data):
        o = addr - self.base
        assert 0 <= o and o + len(data) <= len(self.mem), hex(addr)
        self.mem[o:o + len(data)] = data

    def rbytes(self, addr, n):
        o = addr - self.base
        assert 0 <= o and o + n <= len(self.mem), hex(addr)
        return bytes(self.mem[o:o + n])

    def rcstr(self, addr):
        o = addr - self.base
        end = self.mem.index(0, o)
        return self.mem[o:end].decode('utf-8')

    def ru16(self, addr):
        return struct.unpack_from('<H', self.mem, addr - self.base)[0]

    def ru32(self, addr):
        return struct.unpack_from('<I', self.mem, addr - self.base)[0]

    def wu32(self, addr, val):
        struct.pack_into('<I', self.mem, addr - self.base, val & 0xffffffff)

    def wu8(self, addr, val):
        self.mem[addr - self.base] = val & 0xff

    def ru8(self, addr):
        return self.mem[addr - self.base]

    def set_nz(self, val):
        v = val & 0xffffffff
        self.n = (v >> 31) & 1
        self.z = 1 if v == 0 else 0

    def add_flags(self, a, b):
        a &= 0xffffffff; b &= 0xffffffff
        s = a + b
        r = s & 0xffffffff
        self.set_nz(r)
        self.c = 1 if s > 0xffffffff else 0
        self.v = 1 if (((a ^ r) & (b ^ r)) >> 31) & 1 else 0
        return r

    def sub_flags(self, a, b):
        a &= 0xffffffff; b &= 0xffffffff
        r = (a - b) & 0xffffffff
        self.set_nz(r)
        self.c = 1 if a >= b else 0
        self.v = 1 if (((a ^ b) & (a ^ r)) >> 31) & 1 else 0
        return r

    def cond(self, cc):
        if cc == 0x0: return self.z == 1
        if cc == 0x1: return self.z == 0
        if cc == 0x2: return self.c == 1
        if cc == 0x3: return self.c == 0
        if cc == 0x4: return self.n == 1
        if cc == 0x5: return self.n == 0
        if cc == 0x8: return self.c == 1 and self.z == 0
        if cc == 0x9: return self.c == 0 or self.z == 1
        if cc == 0xa: return self.n == self.v
        if cc == 0xb: return self.n != self.v
        if cc == 0xc: return self.z == 0 and self.n == self.v
        if cc == 0xd: return self.z == 1 or self.n != self.v
        if cc == 0xe: return True
        raise NotImplementedError(f'cond {cc}')

    @staticmethod
    def thumb_exp_imm(imm12):
        if (imm12 >> 10) == 0:
            op = (imm12 >> 8) & 3
            v = imm12 & 0xff
            if op == 0: return v
            if op == 1: return (v << 16) | v
            if op == 2: return (v << 24) | (v << 8)
            return (v << 24) | (v << 16) | (v << 8) | v
        rot = (imm12 >> 7) & 0x1f
        v = 0x80 | (imm12 & 0x7f)
        return ((v >> rot) | (v << (32 - rot))) & 0xffffffff

    def syscall(self):
        nr = self.r[7]
        if nr == 5:  # open(path, flags, mode)
            path = self.rcstr(self.r[0])
            flags = self.r[1]
            if flags == 0:  # O_RDONLY
                if path not in self.files:
                    self.r[0] = 0xfffffffe  # -ENOENT
                else:
                    fd = self.next_fd; self.next_fd += 1
                    self.fds[fd] = [path, 'r', 0, bytearray(self.files[path])]
                    self.r[0] = fd
            elif flags == 0x241:  # O_WRONLY|O_CREAT|O_TRUNC
                fd = self.next_fd; self.next_fd += 1
                self.fds[fd] = [path, 'w', 0, bytearray()]
                self.r[0] = fd
            else:
                raise AssertionError(f'unexpected open flags {hex(flags)}')
        elif nr == 3:  # read(fd, buf, count)
            fd = self.r[0]; buf = self.r[1]; cnt = self.r[2]
            entry = self.fds[fd]
            chunk = entry[3][entry[2]:entry[2] + cnt]
            entry[2] += len(chunk)
            self.wbytes(buf, bytes(chunk))
            self.r[0] = len(chunk)
        elif nr == 4:  # write(fd, buf, count)
            fd = self.r[0]; buf = self.r[1]; cnt = self.r[2]
            entry = self.fds[fd]
            entry[3].extend(self.rbytes(buf, cnt))
            self.r[0] = cnt
        elif nr == 6:  # close(fd)
            fd = self.r[0]
            entry = self.fds.pop(fd)
            if entry[1] == 'w':
                self.files[entry[0]] = bytes(entry[3])
            self.r[0] = 0
        elif nr == 10:  # unlink(path)
            path = self.rcstr(self.r[0])
            self.files.pop(path, None)
            self.r[0] = 0
        else:
            raise NotImplementedError(f'syscall {nr}')

    def run(self, entry, stop_addr, max_steps=100000):
        self.r[15] = entry & ~1
        while self.steps < max_steps:
            pc = self.r[15] & ~1
            if pc == (stop_addr & ~1):
                return
            if pc in self.hooks:
                self.hooks[pc](self)
                self.r[15] = self.r[14] & ~1
                self.steps += 1
                continue
            self.steps += 1
            hw0 = self.ru16(pc)
            if (hw0 >> 11) in (0x1d, 0x1e, 0x1f):
                hw1 = self.ru16(pc + 2)
                self.exec32(pc, hw0, hw1)
            else:
                self.exec16(pc, hw0)
        raise RuntimeError('max steps exceeded')

    def exec16(self, pc, ins):
        self.r[15] = pc + 2
        op = ins >> 11
        if op == 0x00:  # lsls rd, rm, #imm5
            imm = (ins >> 6) & 0x1f; rm = (ins >> 3) & 7; rd = ins & 7
            v = (self.r[rm] << imm) & 0xffffffff
            self.r[rd] = v; self.set_nz(v)
        elif op == 0x01:  # lsrs rd, rm, #imm5
            imm = (ins >> 6) & 0x1f; rm = (ins >> 3) & 7; rd = ins & 7
            if imm == 0: imm = 32
            v = (self.r[rm] & 0xffffffff) >> imm if imm < 32 else 0
            self.r[rd] = v; self.set_nz(v)
        elif op == 0x03:  # adds/subs reg/imm3
            sub = (ins >> 9) & 1; is_imm = (ins >> 10) & 1
            v2 = (ins >> 6) & 7; rn = (ins >> 3) & 7; rd = ins & 7
            b = v2 if is_imm else self.r[v2]
            self.r[rd] = self.sub_flags(self.r[rn], b) if sub else self.add_flags(self.r[rn], b)
        elif op == 0x04:  # movs rd, #imm8
            rd = (ins >> 8) & 7; imm = ins & 0xff
            self.r[rd] = imm; self.set_nz(imm)
        elif op == 0x05:  # cmp rn, #imm8
            rn = (ins >> 8) & 7; imm = ins & 0xff
            self.sub_flags(self.r[rn], imm)
        elif op == 0x06:  # adds rdn, #imm8
            rd = (ins >> 8) & 7; imm = ins & 0xff
            self.r[rd] = self.add_flags(self.r[rd], imm)
        elif op == 0x07:  # subs rdn, #imm8
            rd = (ins >> 8) & 7; imm = ins & 0xff
            self.r[rd] = self.sub_flags(self.r[rd], imm)
        elif (ins >> 10) == 0x10:  # data proc
            dop = (ins >> 6) & 0xf; rm = (ins >> 3) & 7; rd = ins & 7
            if dop == 0x0: self.r[rd] = (self.r[rd] & self.r[rm]) & 0xffffffff; self.set_nz(self.r[rd])
            elif dop == 0xa: self.sub_flags(self.r[rd], self.r[rm])
            elif dop == 0xc: self.r[rd] = (self.r[rd] | self.r[rm]) & 0xffffffff; self.set_nz(self.r[rd])
            else: raise NotImplementedError(f't16 dp {hex(ins)} at {hex(pc)}')
        elif (ins >> 10) == 0x11:  # special dp / bx / blx
            sop = (ins >> 8) & 3
            rm = (ins >> 3) & 0xf
            rd = ((ins >> 4) & 8) | (ins & 7)
            if sop == 0:  # add rd, rm
                a = (pc + 4) if rd == 15 else self.r[rd]
                b = (pc + 4) if rm == 15 else self.r[rm]
                self.r[rd] = (a + b) & 0xffffffff
            elif sop == 1:  # cmp
                self.sub_flags(self.r[rd], self.r[rm])
            elif sop == 2:  # mov
                self.r[rd] = (pc + 4) if rm == 15 else self.r[rm]
            elif sop == 3:  # bx / blx
                tgt = self.r[rm]
                if (ins >> 7) & 1:  # blx
                    self.r[14] = (pc + 2) | 1
                self.r[15] = tgt & ~1
        elif op == 0x09:  # ldr rt, [pc, #imm8*4]
            rt = (ins >> 8) & 7; imm = (ins & 0xff) << 2
            self.r[rt] = self.ru32(((pc + 4) & ~3) + imm)
        elif (ins >> 12) == 0x5:  # ldr/str reg offset
            sop = (ins >> 9) & 7; rm = (ins >> 6) & 7; rn = (ins >> 3) & 7; rt = ins & 7
            addr = (self.r[rn] + self.r[rm]) & 0xffffffff
            if sop == 2: self.wu8(addr, self.r[rt])       # strb
            elif sop == 4: self.r[rt] = self.ru32(addr)   # ldr
            elif sop == 6: self.r[rt] = self.ru8(addr)    # ldrb
            else: raise NotImplementedError(f't16 l/s reg {hex(ins)}')
        elif op in (0x0c, 0x0d, 0x0e, 0x0f, 0x10, 0x11):  # str/ldr/strb/ldrb/strh/ldrh imm5
            imm = (ins >> 6) & 0x1f; rn = (ins >> 3) & 7; rt = ins & 7
            if op == 0x0c: self.wu32(self.r[rn] + (imm << 2), self.r[rt])
            elif op == 0x0d: self.r[rt] = self.ru32(self.r[rn] + (imm << 2))
            elif op == 0x0e: self.wu8(self.r[rn] + imm, self.r[rt])
            elif op == 0x0f: self.r[rt] = self.ru8(self.r[rn] + imm)
            elif op == 0x11: self.r[rt] = self.ru16(self.r[rn] + (imm << 1))
            else: raise NotImplementedError(f't16 imm5 {hex(ins)}')
        elif op == 0x12:  # str rt, [sp, #imm8*4]
            rt = (ins >> 8) & 7; imm = (ins & 0xff) << 2
            self.wu32(self.r[13] + imm, self.r[rt])
        elif op == 0x13:  # ldr rt, [sp, #imm8*4]
            rt = (ins >> 8) & 7; imm = (ins & 0xff) << 2
            self.r[rt] = self.ru32(self.r[13] + imm)
        elif op == 0x14:  # adr rd, imm8*4
            rd = (ins >> 8) & 7; imm = (ins & 0xff) << 2
            self.r[rd] = ((pc + 4) & ~3) + imm
        elif op == 0x15:  # add rd, sp, #imm8*4
            rd = (ins >> 8) & 7; imm = (ins & 0xff) << 2
            self.r[rd] = (self.r[13] + imm) & 0xffffffff
        elif (ins >> 8) == 0xb0:  # add/sub sp, #imm7*4
            imm = (ins & 0x7f) << 2
            if (ins >> 7) & 1: self.r[13] = (self.r[13] - imm) & 0xffffffff
            else: self.r[13] = (self.r[13] + imm) & 0xffffffff
        elif (ins >> 9) == 0x5a:  # push {rlist, lr?}
            rl = ins & 0xff
            if (ins >> 8) & 1: rl |= (1 << 14)
            for reg in range(15, -1, -1):
                if (rl >> reg) & 1:
                    self.r[13] -= 4; self.wu32(self.r[13], self.r[reg])
        elif (ins >> 9) == 0x5e:  # pop {rlist, pc?}
            rl = ins & 0xff
            if (ins >> 8) & 1: rl |= (1 << 15)
            for reg in range(16):
                if (rl >> reg) & 1:
                    v = self.ru32(self.r[13]); self.r[13] += 4
                    self.r[reg] = (v & ~1) if reg == 15 else v
        elif (ins >> 8) == 0xdf:  # svc #imm8
            self.syscall()
        elif (ins >> 12) == 0xd:  # b<cond> imm8
            cc = (ins >> 8) & 0xf
            imm = ins & 0xff
            if imm & 0x80: imm -= 0x100
            if self.cond(cc):
                self.r[15] = (pc + 4 + (imm << 1)) & 0xffffffff
        elif op == 0x1c:  # b imm11
            imm = ins & 0x7ff
            if imm & 0x400: imm -= 0x800
            self.r[15] = (pc + 4 + (imm << 1)) & 0xffffffff
        elif ins == 0xbf00:  # nop
            pass
        else:
            raise NotImplementedError(f't16 {hex(ins)} at {hex(pc)}')

    def exec32(self, pc, hw0, hw1):
        self.r[15] = pc + 4
        # push.w / pop.w (e92d / e8bd)
        if hw0 == 0xe92d:
            for reg in range(15, -1, -1):
                if (hw1 >> reg) & 1:
                    self.r[13] -= 4; self.wu32(self.r[13], self.r[reg])
            return
        if hw0 == 0xe8bd:
            for reg in range(16):
                if (hw1 >> reg) & 1:
                    v = self.ru32(self.r[13]); self.r[13] += 4
                    self.r[reg] = (v & ~1) if reg == 15 else v
            return
        # b.w / bl / b<cond>.w
        if (hw0 & 0xf800) == 0xf000 and (hw1 & 0x8000) == 0x8000:
            if (hw1 & 0xd000) == 0xd000:  # bl
                S = (hw0 >> 10) & 1; imm10 = hw0 & 0x3ff; J1 = (hw1 >> 13) & 1; J2 = (hw1 >> 11) & 1; imm11 = hw1 & 0x7ff
                I1 = 1 - (J1 ^ S); I2 = 1 - (J2 ^ S)
                imm = (S << 24) | (I1 << 23) | (I2 << 22) | (imm10 << 12) | (imm11 << 1)
                if S: imm -= (1 << 25)
                self.r[14] = (pc + 4) | 1
                self.r[15] = (pc + 4 + imm) & 0xffffffff
                return
            if (hw1 & 0xd000) == 0x9000:  # b.w
                S = (hw0 >> 10) & 1; imm10 = hw0 & 0x3ff; J1 = (hw1 >> 13) & 1; J2 = (hw1 >> 11) & 1; imm11 = hw1 & 0x7ff
                I1 = 1 - (J1 ^ S); I2 = 1 - (J2 ^ S)
                imm = (S << 24) | (I1 << 23) | (I2 << 22) | (imm10 << 12) | (imm11 << 1)
                if S: imm -= (1 << 25)
                self.r[15] = (pc + 4 + imm) & 0xffffffff
                return
            if (hw1 & 0xd000) == 0x8000:  # b<cond>.w
                cc = (hw0 >> 6) & 0xf
                S = (hw0 >> 10) & 1; imm6 = hw0 & 0x3f; J1 = (hw1 >> 13) & 1; J2 = (hw1 >> 11) & 1; imm11 = hw1 & 0x7ff
                imm = (S << 20) | (J2 << 19) | (J1 << 18) | (imm6 << 12) | (imm11 << 1)
                if S: imm -= (1 << 21)
                if self.cond(cc):
                    self.r[15] = (pc + 4 + imm) & 0xffffffff
                return
        # adr.w (f20f / f2af)
        if (hw0 & 0xfbff) == 0xf20f or (hw0 & 0xfbff) == 0xf2af:
            sub = (hw0 & 0x00a0) == 0x00a0
            i = (hw0 >> 10) & 1; imm3 = (hw1 >> 12) & 7; rd = (hw1 >> 8) & 0xf; imm8 = hw1 & 0xff
            imm = (i << 11) | (imm3 << 8) | imm8
            base = (pc + 4) & ~3
            self.r[rd] = (base - imm) if sub else (base + imm)
            return
        # movw / movt (f240 / f2c0)
        if (hw0 & 0xfb70) == 0xf240:
            is_t = (hw0 >> 7) & 1
            i = (hw0 >> 10) & 1; imm4 = hw0 & 0xf; imm3 = (hw1 >> 12) & 7; rd = (hw1 >> 8) & 0xf; imm8 = hw1 & 0xff
            imm16 = (imm4 << 12) | (i << 11) | (imm3 << 8) | imm8
            if is_t: self.r[rd] = (self.r[rd] & 0xffff) | (imm16 << 16)
            else: self.r[rd] = imm16
            return
        # bfc rd, #lsb, #width (f36f)
        if hw0 == 0xf36f:
            rd = (hw1 >> 8) & 0xf
            lsb = ((hw1 >> 12) & 7) << 2 | ((hw1 >> 6) & 3)
            msb = hw1 & 0x1f
            mask = ((1 << (msb - lsb + 1)) - 1) << lsb
            self.r[rd] &= (~mask & 0xffffffff)
            return
        # data-processing modified immediate (f000..f1ff, hw1 bit15=0)
        if (hw0 & 0xfa00) == 0xf000 and (hw1 & 0x8000) == 0:
            op = (hw0 >> 5) & 0xf; S = (hw0 >> 4) & 1; rn = hw0 & 0xf
            i = (hw0 >> 10) & 1; imm3 = (hw1 >> 12) & 7; rd = (hw1 >> 8) & 0xf; imm8 = hw1 & 0xff
            imm = self.thumb_exp_imm((i << 11) | (imm3 << 8) | imm8)
            if op == 0x0:  # and / tst
                v = self.r[rn] & imm
                if rd != 15: self.r[rd] = v
                if S: self.set_nz(v)
                return
            if op == 0x1:  # bic
                v = self.r[rn] & (~imm & 0xffffffff)
                self.r[rd] = v
                if S: self.set_nz(v)
                return
            if op == 0x2 and rn == 15:  # mov.w
                self.r[rd] = imm
                if S: self.set_nz(imm)
                return
            if op == 0x8:  # add.w
                v = self.add_flags(self.r[rn], imm) if S else ((self.r[rn] + imm) & 0xffffffff)
                if rd != 15: self.r[rd] = v
                return
            if op == 0xd:  # sub.w / cmp.w
                v = self.sub_flags(self.r[rn], imm) if S else ((self.r[rn] - imm) & 0xffffffff)
                if rd != 15: self.r[rd] = v
                return
        # mla / mls (fb00)
        if (hw0 & 0xfff0) == 0xfb00 and (hw1 & 0x00e0) == 0x0000:
            rn = hw0 & 0xf; ra = (hw1 >> 12) & 0xf; rd = (hw1 >> 8) & 0xf; rm = hw1 & 0xf
            is_mls = (hw1 >> 4) & 1
            prod = (self.r[rn] * self.r[rm]) & 0xffffffff
            self.r[rd] = ((self.r[ra] - prod) if is_mls else (self.r[ra] + prod)) & 0xffffffff
            return
        # ldr/str imm12 (f8d0 / f8c0 / f890 / f880)
        if (hw0 & 0xff10) == 0xf810 and (hw0 & 0x0080):  # imm12 (U=1)
            size = (hw0 >> 5) & 3; load = (hw0 >> 4) & 1; rn = hw0 & 0xf
            rt = (hw1 >> 12) & 0xf; imm12 = hw1 & 0xfff
            addr = (self.r[rn] + imm12) & 0xffffffff
            if size == 2 and load: self.r[rt] = self.ru32(addr); return
            if size == 2 and not load: self.wu32(addr, self.r[rt]); return
            if size == 1 and load: self.r[rt] = self.ru16(addr); return
            if size == 0 and load: self.r[rt] = self.ru8(addr); return
            if size == 0 and not load: self.wu8(addr, self.r[rt]); return
        # ldr/str reg-offset (f850 / f840 / f810 / f800)
        if (hw0 & 0xff00) == 0xf800 and not (hw0 & 0x0080) and (hw1 & 0x0fc0) == 0x0000:
            size = (hw0 >> 5) & 3; load = (hw0 >> 4) & 1; rn = hw0 & 0xf
            rt = (hw1 >> 12) & 0xf; shift = (hw1 >> 4) & 3; rm = hw1 & 0xf
            addr = (self.r[rn] + (self.r[rm] << shift)) & 0xffffffff
            if size == 2 and load: self.r[rt] = self.ru32(addr); return
            if size == 0 and not load: self.wu8(addr, self.r[rt]); return
            if size == 0 and load: self.r[rt] = self.ru8(addr); return
        # ldrb/strb post-index (f81x rt 0b01 / f80x rt 0b01)
        if (hw0 & 0xffe0) in (0xf800, 0xf810) and (hw1 & 0x0f00) == 0x0b00:
            load = (hw0 >> 4) & 1; rn = hw0 & 0xf; rt = (hw1 >> 12) & 0xf; imm8 = hw1 & 0xff
            addr = self.r[rn]
            if load: self.r[rt] = self.ru8(addr)
            else: self.wu8(addr, self.r[rt])
            self.r[rn] = (addr + imm8) & 0xffffffff
            return
        raise NotImplementedError(f't32 {hex(hw0)} {hex(hw1)} at {hex(pc)}')


class MockCF:
    """Mock CoreFoundation runtime with strict refcount tracking (detects leaks and use-after-free!)."""
    T_DICT = 101
    T_ARRAY = 102
    T_STR = 103
    T_BOOL = 104

    def __init__(self, oom_on=None):
        self.objs = {}  # handle -> {'type': ..., 'rc': int, 'val': ...}
        self.next_h = 0x30000
        self.oom_on = oom_on  # optional (kind, call_idx) to return NULL
        self.alloc_counts = {'dict': 0, 'arr': 0, 'str': 0}
        self.cf_calls = 0
        self.false_h = self._alloc(self.T_BOOL, False)
        self.set_calls = []

    def _alloc(self, typ, val):
        h = self.next_h; self.next_h += 4
        self.objs[h] = {'type': typ, 'rc': 1, 'val': val}
        return h

    def retain(self, h):
        if h in self.objs:
            assert self.objs[h]['rc'] > 0, f'retain on freed {hex(h)}'
            self.objs[h]['rc'] += 1

    def release(self, h):
        assert h in self.objs and self.objs[h]['rc'] > 0, f'double/bad release {hex(h)}'
        self.objs[h]['rc'] -= 1
        if self.objs[h]['rc'] == 0:
            v = self.objs[h]['val']
            if self.objs[h]['type'] == self.T_DICT:
                for ck, cv in list(v.items()):
                    self.release(ck)
                    if isinstance(cv, int) and cv in self.objs:
                        self.release(cv)
            elif self.objs[h]['type'] == self.T_ARRAY:
                for cv in list(v):
                    if isinstance(cv, int) and cv in self.objs:
                        self.release(cv)

    def make_str(self, s):
        return self._alloc(self.T_STR, s)

    def make_dict(self, init=None):
        h = self._alloc(self.T_DICT, {})
        if init:
            for k, v in init.items():
                kh = self.make_str(k)
                self.objs[h]['val'][kh] = v
                if isinstance(v, int) and v in self.objs:
                    self.retain(v)
        return h

    def make_arr(self, elems=None):
        h = self._alloc(self.T_ARRAY, [])
        if elems:
            for e in elems:
                self.objs[h]['val'].append(e)
                if isinstance(e, int) and e in self.objs:
                    self.retain(e)
        return h

    def to_py(self, h):
        if h not in self.objs:
            return h
        o = self.objs[h]
        if o['type'] == self.T_STR: return o['val']
        if o['type'] == self.T_BOOL: return o['val']
        if o['type'] == self.T_ARRAY: return [self.to_py(x) for x in o['val']]
        if o['type'] == self.T_DICT:
            return {self.objs[k]['val']: self.to_py(v) for k, v in o['val'].items()}
        return h

    def live_handles(self):
        return {h for h, o in self.objs.items() if o['rc'] > 0}


def run_hook_scenario(cfg_bytes, wpx=1920, hpx=720, wmm=282, hmm=106, pre_view_areas=False, oom_on=None):
    code, links = load_recipe()
    sim = Thumb2Sim()
    cf = MockCF(oom_on=oom_on)

    # Layout in sim memory:
    # 0x11000: hook code
    # 0x18000: synthetic GOT base (r6) + 4 GOT slots + kCFLBooleanFalse global
    # 0x19000: synthetic stock Thumb instructions & literal pool for decode_got
    # 0x1a000: stub addresses for the 14 CF functions + return sentinel
    HOOK_BASE = 0x11000
    sim.wbytes(HOOK_BASE, code)
    lb = min(links.keys())  # link_base offset (0x584)
    lb_addr = HOOK_BASE + lb

    GOT_BASE = 0x18100
    FALSE_GLOBAL = 0x18200
    sim.wu32(FALSE_GLOBAL, cf.false_h)
    sim.wu32(GOT_BASE - 0x1c, 0x18300)        # &kCFLDictionaryValueCallBacksCFLTypes
    sim.wu32(GOT_BASE - 0x18, 0x18320)        # &kCFLDictionaryKeyCallBacksCFLTypes
    sim.wu32(GOT_BASE - 0x14, 0x18340)        # &kCFLArrayCallBacksCFLTypes
    sim.wu32(GOT_BASE - 0x30, FALSE_GLOBAL)   # &kCFLBooleanFalse

    # Synthetic stock instructions (exact encodings from libCarPlayCore.so!)
    # 0x19000: ldr.w r5, [pc, #0x10] -> literal at 0x19014 = -0x1c
    # 0x19004: ldr.w r2, [pc, #0x10] -> literal at 0x19018 = -0x18
    # 0x19008: ldr   r1, [pc, #0x10] -> literal at 0x1901c = -0x14  (0x4904)
    # 0x1900a: ldr   r3, [pc, #0x14] -> literal at 0x19020 = -0x30  (0x4b05)
    sim.wbytes(0x19000, struct.pack('<HH', 0xf8df, 0x5010))
    sim.wbytes(0x19004, struct.pack('<HH', 0xf8df, 0x2010))
    sim.wbytes(0x19008, struct.pack('<H',  0x4904))
    sim.wbytes(0x1900a, struct.pack('<H',  0x4b05))
    sim.wbytes(0x19014, struct.pack('<iiii', -0x1c, -0x18, -0x14, -0x30))

    RET_SENTINEL = 0x1a000

    # Register CF hooks
    def make_hook(idx, fn):
        addr = 0x1a010 + idx * 8
        sim.hooks[addr] = fn
        return addr

    def h_dict_set(s):
        cf.cf_calls += 1
        d, k, v = s.r[0], s.r[1], s.r[2]
        cf.set_calls.append((d, k, v))
        m = cf.objs[d]['val']
        # find matching key string
        ks = cf.objs[k]['val']
        old_kh = next((ek for ek in m if cf.objs[ek]['val'] == ks), None)
        if old_kh is not None:
            old_v = m.pop(old_kh)
            cf.release(old_kh)
            if isinstance(old_v, int) and old_v in cf.objs: cf.release(old_v)
        cf.retain(k)
        if isinstance(v, int) and v in cf.objs: cf.retain(v)
        m[k] = v

    def h_dict_get(s):
        cf.cf_calls += 1
        d, k = s.r[0], s.r[1]
        ks = cf.objs[k]['val']
        for ek, ev in cf.objs[d]['val'].items():
            if cf.objs[ek]['val'] == ks:
                s.r[0] = ev if isinstance(ev, int) else 0
                return
        s.r[0] = 0

    def h_dict_create(s):
        cf.cf_calls += 1
        assert HIT_PATH in s.files, 'hit marker must be written BEFORE Step 7/8 CF creation or d0 mutation'
        assert s.r[2] == 0x18320 and s.r[3] == 0x18300, (hex(s.r[2]), hex(s.r[3]))
        cf.alloc_counts['dict'] += 1
        if cf.oom_on == ('dict', cf.alloc_counts['dict']):
            s.r[0] = 0; return
        s.r[0] = cf.make_dict()

    def h_dict_set_i64(s):
        cf.cf_calls += 1
        d, k, lo, hi = s.r[0], s.r[1], s.r[2], s.r[3]
        assert hi == 0
        m = cf.objs[d]['val']
        ks = cf.objs[k]['val']
        old_kh = next((ek for ek in m if cf.objs[ek]['val'] == ks), None)
        if old_kh is not None:
            old_v = m.pop(old_kh)
            cf.release(old_kh)
            if isinstance(old_v, int) and old_v in cf.objs: cf.release(old_v)
        cf.retain(k)
        m[k] = ('i64', lo)

    def h_dict_get_i64(s):
        cf.cf_calls += 1
        d, k, errp = s.r[0], s.r[1], s.r[2]
        ks = cf.objs[k]['val']
        for ek, ev in cf.objs[d]['val'].items():
            if cf.objs[ek]['val'] == ks and isinstance(ev, tuple) and ev[0] == 'i64':
                if errp: s.wu32(errp, 0)
                s.r[0] = ev[1]; s.r[1] = 0
                return
        if errp: s.wu32(errp, 0xffffe5b9)
        s.r[0] = 0; s.r[1] = 0

    def h_dict_typeid(s): cf.cf_calls += 1; s.r[0] = cf.T_DICT
    def h_arr_typeid(s):  cf.cf_calls += 1; s.r[0] = cf.T_ARRAY
    def h_cf_typeid(s):   cf.cf_calls += 1; s.r[0] = cf.objs[s.r[0]]['type']

    def h_arr_create(s):
        cf.cf_calls += 1
        assert s.r[2] == 0x18340, hex(s.r[2])
        cf.alloc_counts['arr'] += 1
        if cf.oom_on == ('arr', cf.alloc_counts['arr']):
            s.r[0] = 0; return
        s.r[0] = cf.make_arr()

    def h_arr_count(s): cf.cf_calls += 1; s.r[0] = len(cf.objs[s.r[0]]['val'])

    def h_arr_append(s):
        cf.cf_calls += 1
        arr, val = s.r[0], s.r[1]
        cf.objs[arr]['val'].append(val)
        if isinstance(val, int) and val in cf.objs: cf.retain(val)

    def h_arr_get_typed(s):
        cf.cf_calls += 1
        arr, idx, tid, errp = s.r[0], s.r[1], s.r[2], s.r[3]
        lst = cf.objs[arr]['val']
        if idx < len(lst) and cf.objs[lst[idx]]['type'] == tid:
            if errp: s.wu32(errp, 0)
            s.r[0] = lst[idx]
        else:
            if errp: s.wu32(errp, 0xffffe59c)
            s.r[0] = 0

    def h_cf_release(s): cf.cf_calls += 1; cf.release(s.r[0])

    def h_str_create(s):
        cf.cf_calls += 1
        assert s.r[0] == 0 and s.r[2] == 0x08000100, (hex(s.r[0]), hex(s.r[2]))
        cf.alloc_counts['str'] += 1
        s.r[0] = cf.make_str(s.rcstr(s.r[1]))

    targets = [
        RET_SENTINEL | 1,
        make_hook(0, h_dict_set),
        make_hook(1, h_dict_get),
        make_hook(2, h_dict_create),
        make_hook(3, h_dict_set_i64),
        make_hook(4, h_dict_get_i64),
        make_hook(5, h_dict_typeid),
        make_hook(6, h_arr_create),
        make_hook(7, h_arr_count),
        make_hook(8, h_arr_append),
        make_hook(9, h_arr_get_typed),
        make_hook(10, h_arr_typeid),
        make_hook(11, h_cf_typeid),
        make_hook(12, h_cf_release),
        make_hook(13, h_str_create),
        0x19000,  # inst_vcb
        0x19004,  # inst_kcb
        0x19008,  # inst_acb
        0x1900a,  # inst_bfalse
    ]
    for i, t in enumerate(targets):
        sim.wu32(lb_addr + i * 4, (t - lb_addr) & 0xffffffff)

    # Set up stock infoDict, "displays" key, displays[0]
    info_dict = cf.make_dict()
    key_displays = cf.make_str('displays')
    d0_init = {
        'widthPixels': ('i64', wpx),
        'heightPixels': ('i64', hpx),
        'widthPhysical': ('i64', wmm),
        'heightPhysical': ('i64', hmm),
    }
    if pre_view_areas:
        d0_init['viewAreas'] = cf.make_arr()
    d0 = cf.make_dict(d0_init)
    displays = cf.make_arr([d0])
    cf.release(d0)  # owned only by displays now
    if pre_view_areas:
        cf.release(d0_init['viewAreas'])

    if cfg_bytes is not None:
        sim.files[CFG_PATH] = cfg_bytes

    # Initial registers at AirPlayCopyServerInfo+0x126
    sim.r[0] = info_dict
    sim.r[1] = key_displays
    sim.r[2] = displays
    sim.r[4] = 0xdead0004
    sim.r[5] = info_dict
    sim.r[6] = GOT_BASE
    sim.r[7] = 0xdead0007
    sim.r[8] = 0xdead0008
    sim.r[9] = key_displays
    sim.r[10] = 0xdead000a
    sim.r[11] = displays
    sim.r[13] = 0x2f000  # 8-byte aligned SP
    sim.r[14] = 0xdead000e

    sim.run(HOOK_BASE, RET_SENTINEL)

    # Verify callee-saved registers & SP preserved!
    assert sim.r[13] == 0x2f000, f'SP corrupted: {hex(sim.r[13])}'
    assert sim.r[4] == 0xdead0004 and sim.r[5] == info_dict and sim.r[6] == GOT_BASE
    assert sim.r[7] == 0xdead0007 and sim.r[8] == 0xdead0008 and sim.r[9] == key_displays
    assert sim.r[10] == 0xdead000a and sim.r[11] == displays and sim.r[14] == 0xdead000e

    # Extract resulting infoDict BEFORE releasing roots, then verify ZERO refcount leaks!
    result = cf.to_py(info_dict)
    hit = sim.files.get(HIT_PATH)
    cf.release(displays)
    cf.release(key_displays)
    cf.release(info_dict)
    live = cf.live_handles() - {cf.false_h}
    assert len(live) == 0, f'CF refcount leak! {[(hex(h), cf.objs[h]) for h in live]}'
    return result, hit, cf.cf_calls


class CpScaleNativeTest(unittest.TestCase):
    def test_missing_file_zero_cf_overhead(self):
        res, hit, calls = run_hook_scenario(None)
        self.assertEqual(calls, 1)  # ONLY the replaced stock CFDictionarySetValue!
        self.assertIsNone(hit)
        self.assertEqual(res['displays'][0]['widthPhysical'], ('i64', 282))
        self.assertNotIn('viewAreas', res['displays'][0])

    def test_stock_100_untouched(self):
        res, hit, calls = run_hook_scenario(b'100 0\n')
        self.assertEqual(calls, 1)
        self.assertIsNone(hit)
        self.assertNotIn('viewAreas', res['displays'][0])

    def test_split_on_untouched(self):
        res, hit, calls = run_hook_scenario(b'80 1\n')
        self.assertEqual(calls, 1)
        self.assertIsNone(hit)
        self.assertEqual(res['displays'][0]['widthPhysical'], ('i64', 282))
        self.assertNotIn('viewAreas', res['displays'][0])

    def test_invalid_pct_untouched(self):
        for bad in (b'90 0\n', b'0 0\n', b'80 2\n', b'80\n', b'abc\n', b'800 0\n'):
            res, hit, calls = run_hook_scenario(bad)
            self.assertEqual(calls, 1, f'failed for {bad}')
            self.assertIsNone(hit)

    def test_scale_80_1920x720(self):
        res, hit, _ = run_hook_scenario(b'80 0\n', 1920, 720, 282, 106)
        d0 = res['displays'][0]
        self.assertEqual(d0['widthPixels'], ('i64', 1920))
        self.assertEqual(d0['heightPixels'], ('i64', 720))
        self.assertEqual(d0['widthPhysical'], ('i64', 353))   # (28200 + 40) // 80 = 353
        self.assertEqual(d0['heightPhysical'], ('i64', 133))  # (10600 + 40) // 80 = 133
        self.assertEqual(d0['initialViewArea'], ('i64', 0))
        self.assertIs(d0['cornerMasks'], False)
        va = d0['viewAreas'][0]
        self.assertEqual(va['widthPixels'], ('i64', 1920))
        self.assertEqual(va['heightPixels'], ('i64', 720))
        self.assertEqual(va['originXPixels'], ('i64', 0))
        self.assertEqual(va['originYPixels'], ('i64', 0))
        self.assertEqual(va['viewAreaStatusBarEdge'], ('i64', 0))
        self.assertIs(va['viewAreaSupportsFocusTransfer'], False)
        self.assertEqual(va['viewAreaTransitionControl'], ('i64', 0))
        self.assertEqual(va['adjacentViewAreas'], [])
        sa = va['safeArea']
        self.assertEqual(sa['widthPixels'], ('i64', 1920))
        self.assertEqual(sa['heightPixels'], ('i64', 720))
        self.assertEqual(sa['originXPixels'], ('i64', 0))
        self.assertEqual(sa['originYPixels'], ('i64', 0))
        self.assertIs(sa['drawUIOutsideSafeArea'], False)
        self.assertEqual(hit, b'80 1920 720 282 106 353 133\n')

    def test_scale_70_800x480(self):
        res, hit, _ = run_hook_scenario(b'70 0\n', 800, 480, 176, 106)
        d0 = res['displays'][0]
        self.assertEqual(d0['widthPhysical'], ('i64', 251))   # (17600 + 35) // 70 = 251
        self.assertEqual(d0['heightPhysical'], ('i64', 151))  # (10600 + 35) // 70 = 151
        self.assertEqual(d0['viewAreas'][0]['widthPixels'], ('i64', 800))
        self.assertEqual(d0['viewAreas'][0]['heightPixels'], ('i64', 480))
        self.assertEqual(hit, b'70 800 480 176 106 251 151\n')

    def test_scale_50_1920x720(self):
        res, hit, _ = run_hook_scenario(b'50 0\n', 1920, 720, 282, 106)
        d0 = res['displays'][0]
        self.assertEqual(d0['widthPhysical'], ('i64', 564))
        self.assertEqual(d0['heightPhysical'], ('i64', 212))
        self.assertEqual(hit, b'50 1920 720 282 106 564 212\n')

    def test_existing_view_areas_not_overwritten(self):
        res, hit, _ = run_hook_scenario(b'80 0\n', pre_view_areas=True)
        d0 = res['displays'][0]
        self.assertEqual(d0['widthPhysical'], ('i64', 282))
        self.assertEqual(d0['viewAreas'], [])
        self.assertIsNone(hit)

    def test_oom_all_or_nothing_zero_leaks(self):
        for oom in [('dict', 1), ('dict', 2), ('arr', 1), ('arr', 2)]:
            res, hit, _ = run_hook_scenario(b'80 0\n', oom_on=oom)
            d0 = res['displays'][0]
            self.assertEqual(d0['widthPhysical'], ('i64', 282), f'mutated on OOM {oom}')
            self.assertNotIn('viewAreas', d0, f'mutated on OOM {oom}')
            self.assertIsNone(hit)


if __name__ == '__main__':
    unittest.main(verbosity=2)
