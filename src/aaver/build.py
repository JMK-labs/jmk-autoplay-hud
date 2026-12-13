"""build.py <out dir>: jmk-autoplay-hud (AGPL-3.0): assembles aaver.S (clang, thumbv7) and writes
   <out>/aaver.bin  the code and its strings (the .text section), padded to a multiple of four
   <out>/aaver.spec the recipe-spec lines for aa-guidance-infobank (PROCESS-FLOWS 5k): placed at the end of the added segment 'hook' (its data is HOOK0 bytes today)
Run: python3 -I src/aaver/build.py <out>. Needs clang (Apple's works: -target thumbv7-linux-androideabi)."""
import os, subprocess, struct, sys
HOOK0 = 0x1820          # the added segment's data length before the reader (6,176 bytes)
here = os.path.dirname(os.path.abspath(__file__)); out = sys.argv[1]; os.makedirs(out, exist_ok=True)
obj = os.path.join(out, 'aaver.o')
subprocess.check_call(['clang', '-target', 'thumbv7-linux-androideabi', '-c', os.path.join(here, 'aaver.S'), '-o', obj])
e = open(obj, 'rb').read()
shoff, = struct.unpack_from('<I', e, 0x20); shentsize, shnum, shstrndx = struct.unpack_from('<HHH', e, 0x2e)
secs = [struct.unpack_from('<IIIIIIIIII', e, shoff + i * shentsize) for i in range(shnum)]
strtab = secs[shstrndx]; name = lambda o: e[strtab[4] + o:e.index(b'\0', strtab[4] + o)].decode()
text = next(s for s in secs if name(s[0]) == '.text'); code = e[text[4]:text[4] + text[5]]
symtab = next(s for s in secs if s[1] == 2); sstr = secs[symtab[6]]
syms = {}
for i in range(symtab[5] // 16):
    nm, val, sz, info, oth, shn = struct.unpack_from('<IIIBBH', e, symtab[4] + i * 16)
    n = e[sstr[4] + nm:e.index(b'\0', sstr[4] + nm)].decode()
    if n: syms[n] = val
code += b'\0' * (-len(code) % 4)
for k in ('base',):
    if syms[k] % 4: sys.exit('base is not word aligned')
if any(code[syms['base']:syms['base'] + 8]): sys.exit('the two link words must be zero in the source')
open(os.path.join(out, 'aaver.bin'), 'wb').write(code)
b = HOOK0 + syms['base']
lines = ['# aav: the protocol version from the value file (jmk-autoplay-hud src/aaver, %d bytes at hook+0x%x)' % (len(code), HOOK0),
         'jump vr+0x10 bw hook+0x%x' % HOOK0,
         'tgt logp vr+0x40 blx',
         'link hook+0x%x vr+0x24 rel hook+0x%x thumb' % (b, b),
         'link hook+0x%x logp rel hook+0x%x' % (b + 4, b)]
lines += ['data hook ' + code[i:i + 64].hex() for i in range(0, len(code), 64)]
open(os.path.join(out, 'aaver.spec'), 'w').write('\n'.join(lines) + '\n')
print('aaver: %d bytes, base at +0x%x, md5 %s' % (len(code), syms['base'], __import__('hashlib').md5(code).hexdigest()))
