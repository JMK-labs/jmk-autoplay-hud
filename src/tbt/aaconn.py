#!/usr/bin/env python3
"""jmk-autoplay-hud 0.3.5 (AGPL-3.0, as this package). The two settings of an Android Auto connection in an HKMC_GPM result (AaConn.java says what they do).

    src/tbt/aaconn.py <smali tree of an HKMC_GPM result that already holds com/jmk/hud/AaConn and EvtLine>

  1. com/google/android/projection/service/GalConnectionSession.initGalReceiver(): at its entry, AaConn.connect() (reads the properties, one count line).
  2. com/google/android/projection/protocol/VideoSink.nearestVideoConfiguration(IIIIII)V: at its entry p3 (the density) = AaConn.density(p1, p2, p3).
  3. com/google/android/projection/protocol/AudioSink.init(IJ)Z: the number handed to nativeSetMaxUnackedFrames goes through AaConn.frames(sink, channel, stock) first.
Each place is found exactly once; otherwise nothing is written and the exit status is 1.
"""
import os
import sys


def die(msg):
    sys.exit('aaconn: ' + msg)


if len(sys.argv) != 2:
    die('usage: aaconn.py <smali tree>')
root = sys.argv[1]
for c in ('AaConn', 'EvtLine'):
    if not os.path.isfile(os.path.join(root, 'com/jmk/hud/%s.smali' % c)):
        die('com/jmk/hud/%s.smali is not in the tree (aaconn.sh adds it first)' % c)
base = 'com/google/android/projection/'
files = {k: os.path.join(root, base + v) for k, v in (('gcs', 'service/GalConnectionSession.smali'), ('vs', 'protocol/VideoSink.smali'), ('as', 'protocol/AudioSink.smali'))}
src = {}
for k, f in files.items():
    if not os.path.isfile(f):
        die('%s is not in the tree: this step is for an HKMC_GPM build' % os.path.relpath(f, root))
    src[k] = open(f).read()
    if 'Lcom/jmk/hud/AaConn;' in src[k]:
        die('already done')


def entry(s, head, call, what):
    pat = '\n' + head + '\n'
    if s.count(pat) != 1:
        die('%s was found %d times (want 1)' % (what, s.count(pat)))
    i = s.index(pat) + len(pat)
    j = s.index('\n', i)
    if not s[i:j].strip().startswith('.registers'):
        die('%s has no .registers line first' % what)
    return s[:j + 1] + '\n' + call + '\n' + s[j + 1:]


src['gcs'] = entry(src['gcs'], '.method private initGalReceiver()V', '    invoke-static {}, Lcom/jmk/hud/AaConn;->connect()V\n', 'initGalReceiver')
src['vs'] = entry(src['vs'], '.method public nearestVideoConfiguration(IIIIII)V',
                  '    invoke-static {p1, p2, p3}, Lcom/jmk/hud/AaConn;->density(III)I\n\n    move-result p3\n', 'nearestVideoConfiguration')
OLD = ('    sget v1, Lcom/google/android/projection/protocol/AudioSink;->MAX_UNACKED_FRAMES:I\n\n'
       '    invoke-virtual {p0, v1}, Lcom/google/android/projection/protocol/AudioSink;->nativeSetMaxUnackedFrames(I)V\n')
if src['as'].count(OLD) != 1:
    die('the frames hand-over was found %d times (want 1)' % src['as'].count(OLD))
src['as'] = src['as'].replace(OLD, '    sget v1, Lcom/google/android/projection/protocol/AudioSink;->MAX_UNACKED_FRAMES:I\n\n'
                              '    invoke-static {p0, p1, v1}, Lcom/jmk/hud/AaConn;->frames(Ljava/lang/Object;II)I\n\n    move-result v1\n\n'
                              '    invoke-virtual {p0, v1}, Lcom/google/android/projection/protocol/AudioSink;->nativeSetMaxUnackedFrames(I)V\n', 1)
for k, f in files.items():
    open(f, 'w').write(src[k])
print('aaconn: the connection start, the density and the audio frames are hooked')
