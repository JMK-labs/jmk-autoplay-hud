#!/usr/bin/env python3
"""Unit tests for aa-wired-utf8-infobank.r2 and aa-wired-utf8-infobank.S (AGPL-3.0, pure Python 3 stdlib).

Verifies:
  1. jmk-so-recipe 2 syntax, symbol/window/alt/seg/link/data structure, and recipes2/order membership
  2. Clean-room Thumb assembly reproducibility against data hook bytes (when clang thumbv7 is available)
  3. Disassembly instruction invariants (when objdump is available)
  4. Pure-Python ARMv7 Thumb-1/Thumb-2 execution of the ACTUAL recipe machine code bytes for both
     jmk_utf8_clamp96 and the full aa_wired_utf8_road hook across all UTF-8 boundary cases,
     register/stack preservation, NUL termination, and the aa-utf8-off kill-switch.
"""

import hashlib
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True

HERE = os.path.dirname(os.path.abspath(__file__))
RECIPE_PATH = os.path.join(HERE, "aa-guidance-infobank.r2")
ASM_PATH = os.path.join(HERE, "aa-wired-utf8-infobank.S")
ORDER_PATH = os.path.join(HERE, "order")
KILL_SWITCH_PATH = "/data/local/tmp/jmk-autoplay/aa-utf8-off"
UTF8_HOOK_OFFSET = 0x1918


def load_recipe_hook_bytes(path: str = RECIPE_PATH) -> bytes:
    chunks = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line.startswith("data hook "):
                chunks.append(bytes.fromhex(line.split()[2]))
    return b"".join(chunks)[UTF8_HOOK_OFFSET:]


def wrap_minimal_arm_elf(code: bytes) -> bytes:
    """Wrap raw Thumb bytes in a minimal relocatable ELF32 ARM object for objdump."""
    ehdr_sz = 52
    strtab = b"\x00.shstrtab\x00.text\x00"
    shdr_off = (ehdr_sz + len(code) + len(strtab) + 3) & ~3
    pad = b"\x00" * (shdr_off - (ehdr_sz + len(code) + len(strtab)))
    ehdr = struct.pack(
        "<16sHHIIIIIHHHHHH",
        b"\x7fELF\x01\x01\x01" + b"\x00" * 9,
        1, 40, 1, 0, 0, shdr_off, 0x05000000,
        ehdr_sz, 0, 0, 40, 3, 1,
    )
    sh0 = struct.pack("<10I", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
    sh1 = struct.pack("<10I", 1, 3, 0, 0, ehdr_sz + len(code), len(strtab), 0, 0, 1, 0)
    sh2 = struct.pack("<10I", 11, 1, 6, 0, ehdr_sz, len(code), 0, 0, 2, 0)
    return ehdr + code + strtab + pad + sh0 + sh1 + sh2


# ---------------------------------------------------------------------------
# Pure-Python ARMv7 Thumb-1 / Thumb-2 simulator for the exact instructions
# emitted by aa-wired-utf8-infobank.S (no external dependencies required).
# ---------------------------------------------------------------------------
class ThumbSim:
    def __init__(self, mem_size: int = 0x20000, base_addr: int = 0x10000) -> None:
        self.base = base_addr
        self.mem = bytearray(mem_size)
        self.r = [0] * 16
        self.n = self.z = self.c = self.v = 0
        self.syscalls = []
        self.hooks = {}  # addr (even) -> callable(sim)
        self.files = set()

    def write_bytes(self, addr: int, data: bytes) -> None:
        off = addr - self.base
        assert 0 <= off and off + len(data) <= len(self.mem), hex(addr)
        self.mem[off:off + len(data)] = data

    def read_bytes(self, addr: int, length: int) -> bytes:
        off = addr - self.base
        assert 0 <= off and off + length <= len(self.mem), hex(addr)
        return bytes(self.mem[off:off + length])

    def read_u8(self, addr: int) -> int:
        return self.mem[addr - self.base]

    def write_u8(self, addr: int, val: int) -> None:
        self.mem[addr - self.base] = val & 0xFF

    def read_u16(self, addr: int) -> int:
        return struct.unpack_from("<H", self.mem, addr - self.base)[0]

    def read_u32(self, addr: int) -> int:
        return struct.unpack_from("<I", self.mem, addr - self.base)[0]

    def write_u32(self, addr: int, val: int) -> None:
        struct.pack_into("<I", self.mem, addr - self.base, val & 0xFFFFFFFF)

    def read_cstr(self, addr: int, max_len: int = 512) -> bytes:
        out = bytearray()
        for i in range(max_len):
            b = self.read_u8(addr + i)
            if b == 0:
                return bytes(out)
            out.append(b)
        raise AssertionError("unterminated C string at %s" % hex(addr))

    def _set_nz(self, val: int) -> None:
        val &= 0xFFFFFFFF
        self.n = (val >> 31) & 1
        self.z = 1 if val == 0 else 0

    def _sub_flags(self, a: int, b: int) -> int:
        a &= 0xFFFFFFFF
        b &= 0xFFFFFFFF
        res = (a - b) & 0xFFFFFFFF
        self._set_nz(res)
        self.c = 1 if a >= b else 0
        sa, sb, sr = a >> 31, b >> 31, res >> 31
        self.v = 1 if (sa != sb and sr != sa) else 0
        return res

    def _add_flags(self, a: int, b: int) -> int:
        a &= 0xFFFFFFFF
        b &= 0xFFFFFFFF
        full = a + b
        res = full & 0xFFFFFFFF
        self._set_nz(res)
        self.c = 1 if full > 0xFFFFFFFF else 0
        sa, sb, sr = a >> 31, b >> 31, res >> 31
        self.v = 1 if (sa == sb and sr != sa) else 0
        return res

    def _cond(self, cc: int) -> bool:
        if cc == 0x0:
            return self.z == 1
        if cc == 0x1:
            return self.z == 0
        if cc == 0x2:
            return self.c == 1
        if cc == 0x3:
            return self.c == 0
        if cc == 0x8:
            return self.c == 1 and self.z == 0
        if cc == 0x9:
            return self.c == 0 or self.z == 1
        raise NotImplementedError("cond %x" % cc)

    @staticmethod
    def _sxt(val: int, bits: int) -> int:
        sign = 1 << (bits - 1)
        return (val & (sign - 1)) - (val & sign)

    def run(self, start_pc: int, stop_addr: int, max_steps: int = 20000) -> int:
        self.r[15] = start_pc & ~1
        steps = 0
        while steps < max_steps:
            pc = self.r[15]
            if pc == (stop_addr & ~1):
                return steps
            if pc in self.hooks:
                self.hooks[pc](self)
                steps += 1
                continue
            hw1 = self.read_u16(pc)
            # 32-bit Thumb-2 instruction?
            if (hw1 & 0xF800) in (0xE800, 0xF000, 0xF800):
                hw2 = self.read_u16(pc + 2)
                self._exec32(pc, hw1, hw2)
            else:
                self._exec16(pc, hw1)
            steps += 1
        raise RuntimeError("ThumbSim exceeded max_steps at pc=%s" % hex(self.r[15]))

    def _exec32(self, pc: int, hw1: int, hw2: int) -> None:
        # ldr.w Rt, [Rn, #imm12]  (1111 1000 1101 nnnn | tttt iiii iiii iiii)
        if (hw1 & 0xFFF0) == 0xF8D0:
            rn = hw1 & 0xF
            rt = (hw2 >> 12) & 0xF
            imm12 = hw2 & 0xFFF
            self.r[rt] = self.read_u32((self.r[rn] + imm12) & 0xFFFFFFFF)
            self.r[15] = pc + 4
            return
        # pop.w {reglist} (ldmia.w sp!, {reglist}: 1110 1000 1011 1101 | reglist)
        if hw1 == 0xE8BD:
            sp = self.r[13]
            for reg in range(16):
                if hw2 & (1 << reg):
                    self.r[reg] = self.read_u32(sp)
                    sp = (sp + 4) & 0xFFFFFFFF
            self.r[13] = sp
            if not (hw2 & (1 << 15)):
                self.r[15] = pc + 4
            else:
                self.r[15] &= ~1
            return
        # bl imm24 (1111 0 S imm10 | 11 J1 1 J2 imm11)
        if (hw1 & 0xF800) == 0xF000 and (hw2 & 0xD000) == 0xD000:
            s = (hw1 >> 10) & 1
            j1 = (hw2 >> 13) & 1
            j2 = (hw2 >> 11) & 1
            i1 = (~(j1 ^ s)) & 1
            i2 = (~(j2 ^ s)) & 1
            imm10 = hw1 & 0x3FF
            imm11 = hw2 & 0x7FF
            off = (s << 24) | (i1 << 23) | (i2 << 22) | (imm10 << 12) | (imm11 << 1)
            off = self._sxt(off, 25)
            self.r[14] = (pc + 4) | 1
            self.r[15] = (pc + 4 + off) & 0xFFFFFFFE
            return
        # and.w Rd, Rn, #ThumbExpandImm (1111 0 i 00 000 S nnnn | 0 imm3 dddd imm8)
        if (hw1 & 0xFBE0) == 0xF000 and (hw2 & 0x8000) == 0:
            sbit = (hw1 >> 4) & 1
            rn = hw1 & 0xF
            rd = (hw2 >> 8) & 0xF
            imm8 = hw2 & 0xFF
            imm3 = (hw2 >> 12) & 0x7
            i = (hw1 >> 10) & 1
            ctrl = (i << 3) | imm3
            if ctrl == 0:
                imm = imm8
            elif ctrl == 1:
                imm = (imm8 << 16) | imm8
            elif ctrl == 2:
                imm = (imm8 << 24) | (imm8 << 8)
            elif ctrl == 3:
                imm = (imm8 << 24) | (imm8 << 16) | (imm8 << 8) | imm8
            else:
                rot = (ctrl << 1) | ((imm8 >> 7) & 1)
                v = 0x80 | (imm8 & 0x7F)
                imm = ((v >> rot) | (v << (32 - rot))) & 0xFFFFFFFF
            res = self.r[rn] & imm
            self.r[rd] = res
            if sbit:
                self._set_nz(res)
            self.r[15] = pc + 4
            return
        raise NotImplementedError("Thumb-2 opcode %04x %04x at %s" % (hw1, hw2, hex(pc)))

    def _exec16(self, pc: int, hw: int) -> None:
        # push {rlist, lr?}  1011 010 M rlist
        if (hw & 0xFE00) == 0xB400:
            m = (hw >> 8) & 1
            regs = [i for i in range(8) if hw & (1 << i)]
            if m:
                regs.append(14)
            sp = (self.r[13] - 4 * len(regs)) & 0xFFFFFFFF
            self.r[13] = sp
            for idx, reg in enumerate(regs):
                self.write_u32(sp + 4 * idx, self.r[reg])
            self.r[15] = pc + 2
            return
        # sub sp, #imm7*4  1011 0000 1 imm7
        if (hw & 0xFF80) == 0xB080:
            self.r[13] = (self.r[13] - ((hw & 0x7F) << 2)) & 0xFFFFFFFF
            self.r[15] = pc + 2
            return
        # add sp, #imm7*4  1011 0000 0 imm7
        if (hw & 0xFF80) == 0xB000:
            self.r[13] = (self.r[13] + ((hw & 0x7F) << 2)) & 0xFFFFFFFF
            self.r[15] = pc + 2
            return
        # movs Rd, #imm8  0010 0 ddd imm8
        if (hw & 0xF800) == 0x2000:
            rd = (hw >> 8) & 7
            self.r[rd] = hw & 0xFF
            self._set_nz(self.r[rd])
            self.r[15] = pc + 2
            return
        # cmp Rn, #imm8  0010 1 nnn imm8
        if (hw & 0xF800) == 0x2800:
            rn = (hw >> 8) & 7
            self._sub_flags(self.r[rn], hw & 0xFF)
            self.r[15] = pc + 2
            return
        # subs Rd, Rn, Rm  0001 101 mmm nnn ddd
        if (hw & 0xFE00) == 0x1A00:
            rm, rn, rd = (hw >> 6) & 7, (hw >> 3) & 7, hw & 7
            self.r[rd] = self._sub_flags(self.r[rn], self.r[rm])
            self.r[15] = pc + 2
            return
        # adds Rd, Rn, #imm3  0001 110 imm3 nnn ddd
        if (hw & 0xFE00) == 0x1C00:
            imm3, rn, rd = (hw >> 6) & 7, (hw >> 3) & 7, hw & 7
            self.r[rd] = self._add_flags(self.r[rn], imm3)
            self.r[15] = pc + 2
            return
        # subs Rd, Rn, #imm3  0001 111 imm3 nnn ddd
        if (hw & 0xFE00) == 0x1E00:
            imm3, rn, rd = (hw >> 6) & 7, (hw >> 3) & 7, hw & 7
            self.r[rd] = self._sub_flags(self.r[rn], imm3)
            self.r[15] = pc + 2
            return
        # cmp Rn, Rm (low regs)  0100 0010 10 mmm nnn
        if (hw & 0xFFC0) == 0x4280:
            rm, rn = (hw >> 3) & 7, hw & 7
            self._sub_flags(self.r[rn], self.r[rm])
            self.r[15] = pc + 2
            return
        # add Rd, Rm (high regs)  0100 0100 D mmmm ddd
        if (hw & 0xFF00) == 0x4400:
            d = (hw >> 7) & 1
            rm = (hw >> 3) & 0xF
            rd = (d << 3) | (hw & 7)
            self.r[rd] = (self.r[rd] + self.r[rm]) & 0xFFFFFFFF
            self.r[15] = pc + 2
            return
        # mov Rd, Rm (high regs)  0100 0110 D mmmm ddd
        if (hw & 0xFF00) == 0x4600:
            d = (hw >> 7) & 1
            rm = (hw >> 3) & 0xF
            rd = (d << 3) | (hw & 7)
            self.r[rd] = self.r[rm]
            self.r[15] = pc + 2
            return
        # bx Rm  0100 0111 0 mmmm 000
        if (hw & 0xFF87) == 0x4700:
            rm = (hw >> 3) & 0xF
            self.r[15] = self.r[rm] & ~1
            return
        # blx Rm  0100 0111 1 mmmm 000
        if (hw & 0xFF87) == 0x4780:
            rm = (hw >> 3) & 0xF
            self.r[14] = (pc + 2) | 1
            self.r[15] = self.r[rm] & ~1
            return
        # ldrb Rt, [Rn, Rm]  0101 110 mmm nnn ttt
        if (hw & 0xFE00) == 0x5C00:
            rm, rn, rt = (hw >> 6) & 7, (hw >> 3) & 7, hw & 7
            self.r[rt] = self.read_u8((self.r[rn] + self.r[rm]) & 0xFFFFFFFF)
            self.r[15] = pc + 2
            return
        # strb Rt, [Rn, Rm]  0101 010 mmm nnn ttt
        if (hw & 0xFE00) == 0x5400:
            rm, rn, rt = (hw >> 6) & 7, (hw >> 3) & 7, hw & 7
            self.write_u8((self.r[rn] + self.r[rm]) & 0xFFFFFFFF, self.r[rt])
            self.r[15] = pc + 2
            return
        # ldr Rt, [Rn, #imm5*4]  0110 1 imm5 nnn ttt
        if (hw & 0xF800) == 0x6800:
            imm5, rn, rt = (hw >> 6) & 0x1F, (hw >> 3) & 7, hw & 7
            self.r[rt] = self.read_u32((self.r[rn] + (imm5 << 2)) & 0xFFFFFFFF)
            self.r[15] = pc + 2
            return
        # ldr Rt, [sp, #imm8*4]  1001 1 ttt imm8
        if (hw & 0xF800) == 0x9800:
            rt = (hw >> 8) & 7
            imm8 = hw & 0xFF
            self.r[rt] = self.read_u32((self.r[13] + (imm8 << 2)) & 0xFFFFFFFF)
            self.r[15] = pc + 2
            return
        # adr Rd, label  1010 0 ddd imm8  -> Align(PC+4, 4) + imm8*4
        if (hw & 0xF800) == 0xA000:
            rd = (hw >> 8) & 7
            imm8 = hw & 0xFF
            self.r[rd] = (((pc + 4) & ~3) + (imm8 << 2)) & 0xFFFFFFFF
            self.r[15] = pc + 2
            return
        # svc #imm8  1101 1111 imm8
        if (hw & 0xFF00) == 0xDF00:
            nr = self.r[7]
            if nr == 33:  # __NR_access(path, mode)
                path = self.read_cstr(self.r[0]).decode("utf-8", "replace")
                mode = self.r[1]
                self.syscalls.append(("access", path, mode))
                self.r[0] = 0 if path in self.files else 0xFFFFFFFE  # 0 or -ENOENT
            else:
                raise NotImplementedError("syscall nr=%d" % nr)
            self.r[15] = pc + 2
            return
        # b<cond> imm8  1101 cond imm8 (cond < 14)
        if (hw & 0xF000) == 0xD000 and ((hw >> 8) & 0xF) < 14:
            cc = (hw >> 8) & 0xF
            off = self._sxt(hw & 0xFF, 8) << 1
            self.r[15] = (pc + 4 + off) & 0xFFFFFFFE if self._cond(cc) else pc + 2
            return
        # b imm11  1110 0 imm11
        if (hw & 0xF800) == 0xE000:
            off = self._sxt(hw & 0x7FF, 11) << 1
            self.r[15] = (pc + 4 + off) & 0xFFFFFFFE
            return
        raise NotImplementedError("Thumb-1 opcode %04x at %s" % (hw, hex(pc)))


class TestAaWiredUtf8Recipe(unittest.TestCase):
    def test_recipe2_format_and_order(self) -> None:
        with open(RECIPE_PATH, "r", encoding="utf-8") as f:
            lines = [l.strip() for l in f if l.strip() and not l.strip().startswith("#")]
        self.assertEqual(lines[0], "jmk-so-recipe 2")
        self.assertIn("id aa-guidance-infobank", lines)
        self.assertIn("file libautoreceiver_infobank.so", lines)
        self.assertIn("soname libautoreceiver_infobank.so", lines)
        self.assertIn(
            "sym ntc _ZN25NavigationStatusCallbacks26navigationNextTurnCallbackERKSsiiS1_ii func size 128",
            lines,
        )
        self.assertIn("win cb in ntc", lines)
        self.assertIn("jump cb+0x48 bw hook+0x1918", lines)
        self.assertIn("seg hook rx", lines)
        self.assertIn("link hook+0x19a0 cb+0x56 rel hook+0x19a0 thumb", lines)

        alt_lines = [l for l in lines if l.startswith("alt cb ")]
        self.assertEqual(len(alt_lines), 1)
        parts = alt_lines[0].split()
        self.assertEqual(len(parts), 6)
        self.assertEqual(parts[2], "128")
        self.assertEqual(parts[3], "20:4,112:4,118:4")
        for h in (parts[4], parts[5]):
            self.assertRegex(h, r"^[0-9a-f]{64}$")

        hook = load_recipe_hook_bytes()
        self.assertEqual(len(hook), 184)
        self.assertEqual(len(hook) % 4, 0)
        # Link slot at hook+0x88 must be zeroed in the recipe
        self.assertEqual(hook[0x88:0x8C], b"\x00\x00\x00\x00")
        # Kill-switch path stored right after link slot
        self.assertTrue(hook[0x8C:].startswith(KILL_SWITCH_PATH.encode("ascii") + b"\x00"))

        with open(ORDER_PATH, "r", encoding="utf-8") as f:
            order_ids = [l.strip() for l in f if l.strip() and not l.strip().startswith("#")]
        self.assertIn("aa-guidance-infobank", order_ids)

    def test_assembly_matches_recipe_bytes(self) -> None:
        if not shutil.which("clang"):
            self.skipTest("clang not available")
        with tempfile.TemporaryDirectory() as td:
            obj = os.path.join(td, "hook.o")
            subprocess.check_call(
                ["clang", "-target", "thumbv7-linux-androideabi", "-c", ASM_PATH, "-o", obj]
            )
            # Zero unresolved relocations in .text
            if shutil.which("objdump"):
                rel = subprocess.check_output(["objdump", "-r", obj]).decode()
                self.assertNotIn("R_ARM_", rel, "hook must be position-independent with zero relocations")

            with open(obj, "rb") as f:
                e = f.read()
            shoff, = struct.unpack_from("<I", e, 0x20)
            shentsize, shnum, shstrndx = struct.unpack_from("<HHH", e, 0x2E)
            secs = [struct.unpack_from("<10I", e, shoff + i * shentsize) for i in range(shnum)]
            strtab = secs[shstrndx]
            sname = lambda o: e[strtab[4] + o:e.index(b"\x00", strtab[4] + o)].decode()
            text = next(s for s in secs if sname(s[0]) == ".text")
            code = e[text[4]:text[4] + text[5]]
            self.assertEqual(code, load_recipe_hook_bytes())

    def test_disassembly_invariants(self) -> None:
        if not shutil.which("objdump"):
            self.skipTest("objdump not available")
        hook = load_recipe_hook_bytes()
        with tempfile.TemporaryDirectory() as td:
            obj = os.path.join(td, "hook.o")
            with open(obj, "wb") as f:
                f.write(wrap_minimal_arm_elf(hook))
            dis = subprocess.check_output(["objdump", "-d", "--triple=thumbv7", obj]).decode()
        for expected in (
            "push\t{r4, r5, r7, lr}",
            "ldr.w\tr4, [r10, #0x14]",
            "ldr.w\tr5, [r10, #0x10]",
            "cmp\tr5, #0x60",
            "movs\tr7, #0x21",
            "svc\t#0x0",
            "bl\t0x6c",
            "sub\tsp, #0x68",
            "ldr.w\tr3, [r2, #0x29c]",
            "blx\tr3",
            "pop.w\t{r4, r5, r7, lr}",
            "bx\tr3",
            "cmp\tr1, #0x60",
            "and\tr3, r3, #0xc0",
            "cmp\tr3, #0x80",
        ):
            self.assertIn(expected, dis, "missing expected instruction: %s\n%s" % (expected, dis))

    def _run_clamp96(self, raw: bytes) -> int:
        hook = load_recipe_hook_bytes()
        sim = ThumbSim()
        hook_va = 0x10000
        buf_va = 0x12000
        stop_va = 0x1F000
        sim.write_bytes(hook_va, hook)
        sim.write_bytes(buf_va, raw + b"\x00")
        sim.r[0] = buf_va
        sim.r[1] = len(raw)
        sim.r[13] = 0x1E000
        sim.r[14] = stop_va | 1
        sim.run(hook_va + 0x6C, stop_va)
        return sim.r[0]

    def test_thumb_sim_jmk_utf8_clamp96_boundaries(self) -> None:
        cases = [
            ("empty string (0B)", b"", 0),
            ("short ASCII (7B)", b"Main St", 7),
            ("ASCII 95B", b"A" * 95, 95),
            ("ASCII 96B exact", b"A" * 96, 96),
            ("ASCII 97B -> 96B", b"A" * 97, 96),
            ("Korean 31 chars (93B)", "가".encode("utf-8") * 31, 93),
            ("Korean 32 chars (96B exact)", "가".encode("utf-8") * 32, 96),
            # 33 Korean chars = 99B: bytes 0..95 are 32 complete chars; byte 96 is 0xEA (leading byte) -> 96B
            ("Korean 33 chars (99B -> 32 chars = 96B)", "가".encode("utf-8") * 33, 96),
            ("Mixed 95B (92 ASCII + 1 Korean)", b"A" * 92 + "가".encode("utf-8"), 95),
            ("Mixed 96B (93 ASCII + 1 Korean)", b"A" * 93 + "가".encode("utf-8"), 96),
            # 94 ASCII + 3B Korean = 97B (bytes 94,95,96 = EA,B0,80): splits at 96 -> backs up to 94
            ("Mixed 97B (94 ASCII + 1 Korean -> 94B)", b"A" * 94 + "가".encode("utf-8"), 94),
            # 95 ASCII + 3B Korean = 98B (bytes 95,96,97 = EA,B0,80): splits at 96 -> backs up to 95
            ("Mixed 98B (95 ASCII + 1 Korean -> 95B)", b"A" * 95 + "가".encode("utf-8"), 95),
            # 95 ASCII + 2B UTF-8 = 97B (bytes 95,96 = C3,A9): splits at 96 -> backs up to 95
            ("Mixed 97B 2-byte UTF-8 (95 ASCII + e-acute -> 95B)", b"A" * 95 + "é".encode("utf-8"), 95),
            # 31 Korean (93B) + 4B emoji = 97B (bytes 93..96 = F0,9F,9A,97): splits at 96 -> backs up to 93B
            ("Korean 31 + 4B emoji (97B -> 93B)", "가".encode("utf-8") * 31 + "🚗".encode("utf-8"), 93),
            # Malformed all-continuation bytes must stop safely at 0 without underflow
            ("Malformed 100 continuation bytes -> 0B", b"\x80" * 100, 0),
        ]
        for label, raw, expect in cases:
            with self.subTest(label=label):
                got = self._run_clamp96(raw)
                self.assertEqual(got, expect, "%s: got %d, want %d" % (label, got, expect))
                if raw != b"\x80" * 100:
                    # Result prefix must always decode as strictly valid UTF-8 with no truncated rune
                    decoded = raw[:got].decode("utf-8")
                    self.assertLessEqual(len(decoded.encode("utf-8")), 96)

    def _run_full_hook(self, raw, kill_switch: bool = False, bad_span: bool = False):
        hook = bytearray(load_recipe_hook_bytes())
        sim = ThumbSim()
        hook_va = 0x10000
        cb_ret_va = 0x11056
        jni_env_va = 0x13000
        jni_vtbl_va = 0x13100
        newstr_fn_va = 0x13500
        stdstr_va = 0x14000
        src_va = 0x15000
        sp0 = 0x1E000

        # Write so-port v2 link word at hook+0x88: (cb_ret_va | 1) - (hook_va + 0x88)
        link_val = ((cb_ret_va | 1) - (hook_va + 0x88)) & 0xFFFFFFFF
        struct.pack_into("<I", hook, 0x88, link_val)
        sim.write_bytes(hook_va, bytes(hook))

        # JNIEnv* -> vtable -> NewStringUTF at +0x29c
        sim.write_u32(jni_env_va, jni_vtbl_va)
        sim.write_u32(jni_vtbl_va + 0x29C, newstr_fn_va | 1)
        sim.write_u32(sp0 + 0x20, jni_env_va)

        # STLport std::string at r10: +0x14 = _M_start, +0x10 = _M_finish
        if raw is None:
            sim.write_u32(stdstr_va + 0x14, 0)
            sim.write_u32(stdstr_va + 0x10, 0)
        else:
            sim.write_bytes(src_va, raw + b"\x00")
            sim.write_u32(stdstr_va + 0x14, src_va)
            end_va = (src_va - 4) if bad_span else (src_va + len(raw))
            sim.write_u32(stdstr_va + 0x10, end_va)

        if kill_switch:
            sim.files.add(KILL_SWITCH_PATH)

        captured = {}
        fake_jstring = 0xCAFEBABE

        def fake_new_string_utf(s: ThumbSim) -> None:
            captured["env"] = s.r[0]
            captured["ptr"] = s.r[1]
            captured["sp_at_call"] = s.r[13]
            captured["bytes"] = None if s.r[1] == 0 else s.read_cstr(s.r[1])
            s.r[0] = fake_jstring
            s.r[15] = s.r[14] & ~1

        sim.hooks[newstr_fn_va] = fake_new_string_utf

        # Sentinel values in callee-saved registers & lr
        sentinels = {
            4: 0x44444444, 5: 0x55555555, 6: 0x66666666, 7: 0x77777777,
            8: 0x88888888, 9: 0x99999999, 10: stdstr_va, 11: 0xBBBBBBBB,
            13: sp0, 14: 0x1EEEEE01,
        }
        for reg, val in sentinels.items():
            sim.r[reg] = val

        sim.run(hook_va, cb_ret_va)

        # Verify AAPCS preservation & return value
        self.assertEqual(sim.r[0], fake_jstring)
        self.assertEqual(sim.r[15], cb_ret_va)
        for reg, val in sentinels.items():
            self.assertEqual(sim.r[reg], val, "register r%d clobbered" % reg)
        self.assertEqual(captured["env"], jni_env_va)
        self.assertEqual(captured["sp_at_call"] % 8, 0, "SP must be 8-byte aligned at JNI call")
        return captured, sim.syscalls, src_va

    def test_thumb_sim_full_hook_and_killswitch(self) -> None:
        # 1. Fast path (<= 96B): zero syscalls, zero copy (pointer passed directly)
        for label, raw in [
            ("empty", b""),
            ("ASCII 96B", b"X" * 96),
            ("Korean 32 chars (96B)", "가".encode("utf-8") * 32),
            ("Mixed 95B", b"A" * 92 + "가".encode("utf-8")),
            ("Mixed 96B", b"A" * 93 + "가".encode("utf-8")),
        ]:
            with self.subTest(fast=label):
                cap, sc, src_va = self._run_full_hook(raw)
                self.assertEqual(sc, [], "fast path must issue zero syscalls")
                self.assertEqual(cap["ptr"], src_va, "fast path must pass original pointer without copy")
                self.assertEqual(cap["bytes"], raw)

        # 2. Slow path (> 96B): access() checked, copied into stack buffer + NUL at UTF-8 boundary
        slow_cases = [
            ("Korean 33 chars -> 32 chars (96B+NUL)", "가".encode("utf-8") * 33, "가".encode("utf-8") * 32),
            ("Mixed 97B (94 ASCII + Korean -> 94B+NUL)", b"A" * 94 + "가".encode("utf-8"), b"A" * 94),
            ("Mixed 98B (95 ASCII + Korean -> 95B+NUL)", b"A" * 95 + "가".encode("utf-8"), b"A" * 95),
            ("Korean 31 + 4B emoji (97B -> 93B+NUL)", "가".encode("utf-8") * 31 + "🚗".encode("utf-8"), "가".encode("utf-8") * 31),
            ("ASCII 120B -> 96B+NUL", b"Z" * 120, b"Z" * 96),
            ("Malformed continuation 100B -> 0B+NUL", b"\x80" * 100, b""),
        ]
        for label, raw, expect in slow_cases:
            with self.subTest(slow=label):
                cap, sc, src_va = self._run_full_hook(raw)
                self.assertEqual(sc, [("access", KILL_SWITCH_PATH, 0)])
                self.assertNotEqual(cap["ptr"], src_va, "slow path must use stack buffer copy")
                self.assertEqual(cap["bytes"], expect)
                cap["bytes"].decode("utf-8")  # must be valid UTF-8

        # 3. Kill-switch active: > 96B bypasses clamp and passes original pointer directly
        long_kr = "가".encode("utf-8") * 35
        cap, sc, src_va = self._run_full_hook(long_kr, kill_switch=True)
        self.assertEqual(sc, [("access", KILL_SWITCH_PATH, 0)])
        self.assertEqual(cap["ptr"], src_va)
        self.assertEqual(cap["bytes"], long_kr)

        # 4. Null pointer and malformed finish < start: safe pass-through, zero syscalls
        cap_null, sc_null, _ = self._run_full_hook(None)
        self.assertEqual(sc_null, [])
        self.assertEqual(cap_null["ptr"], 0)

        cap_bad, sc_bad, src_va = self._run_full_hook(b"A" * 100, bad_span=True)
        self.assertEqual(sc_bad, [])
        self.assertEqual(cap_bad["ptr"], src_va)


if __name__ == "__main__":
    unittest.main(verbosity=2)
