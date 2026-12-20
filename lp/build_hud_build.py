#!/usr/bin/env python3
"""tools/p/build: the build values of this HUD's frozen set, with no name in it (the judge spec v3, AutoPlay and HUD; PROCESS-FLOWS 6x, the HUD side; owner 12-16 "3가").

    python3 lp/build_hud_build.py <frozen set text> <judge id> <judge hash12 | AutoPlay's judges.txt> [<out>]      (default out: stdout)
    python3 lp/build_hud_build.py --skeleton <frozen set text> <judge id>                                           (the judgement skeleton, for tests)

Given a file, the hash is read from its "<judge id> <hash12>" line; a judge id the file does not list is refused (no build is made).

The public build table carries no profile name, app name, part, piece, knob name, recipe id or library (PROCESS-FLOWS 6q): only
    set <hN>                   this build's set id (it stays the set= of every report)
    judge <jN> <hash12>        the judgement table this build was made against, and its pin (AutoPlay's judges.txt)
    v <value>                  one line per build slot of the set, in the set's text order
Every name stays in Wireless AutoPlay's judgement table j<n>, which is the same set text with each build slot written "-" (the skeleton below);
AutoPlay's join fills the slot COLUMNS below in order, by line kind (not every "-": a p line's variant may itself be "-"). A value is hex, or hex joined by "+" (a patch made of several pieces); the knob slot is the hex of a
bit mask over the judgement's knob list. Anything else is refused here (check_opaque) and in the zip check (lp/test/build-leak-test.sh).

The slots, walking the set text in order (bp, bf, u, r and profile lines have none):
    l <part> <kind> <name> <stock> <patch> <result>    two slots: patch, result
    kn <keys ...>                                      one slot: the mask (bit i = the i-th name of the "knobs" line)
    g <recipe> <stock> <result>                        one slot: result
    k <file> <md5>                                     one slot: md5
    d <pack> <app> <part> <sha256>                     one slot: sha256
    p <recipe> <lib> <sha256> <part> [variant]         one slot: sha256
The knob list is every kn name of the set in the order it first appears; a kn line must list its names in that order (AutoPlay's join writes them so)
and is never empty. No value (nor any "+" piece of one) may equal a stock md5 of the set (l stock, u, bf, g stock). Agreed with autoplay-core 12-16 (v3). The skeleton (AutoPlay's, closed) is
    judge <jN>, knobs <names ...>, then every line with its slots written "-" (kn becomes "kn -").
A change that only changes values joins with the same judgement (a HUD build alone); a new line, pack or knob changes the skeleton, which is a new
judge id carried by a new AutoPlay. Stock md5s, products (bp) and framework md5s (bf) never go here.
"""
import re
import sys

VALUE = re.compile(r'[0-9a-f]+(\+[0-9a-f]+)*\Z')
HEAD_SET = re.compile(r'set h[0-9]+\Z')
HEAD_JUDGE = re.compile(r'judge j[0-9]+ [0-9a-f]{12}\Z')

# the columns of the build slots in each line kind
SLOTS = {'l': (5, 6), 'g': (3,), 'k': (2,), 'd': (4,), 'p': (3,)}
JUDGE_ONLY = ('profile', 'bp', 'bf', 'u', 'r')


class BuildError(Exception):
    pass


def _lines(set_text):
    """the set's lines as word lists, comments ('#' to the end of the line) and blank lines left out"""
    for n, raw in enumerate(set_text.split('\n'), 1):
        w = raw.split('#', 1)[0].split()
        if w:
            yield n, w


def split(set_text, judge_id):
    """(set id, knob list, skeleton lines, values): the set cut into AutoPlay's skeleton and this HUD's values"""
    if not judge_id or judge_id[0] != 'j' or not judge_id[1:].isdigit():
        raise BuildError('the judge id must be j<n>: %r' % judge_id)
    set_id = None
    knobs = []
    for _, w in _lines(set_text):
        if w[0] == 'kn':
            for k in w[1:]:
                if k not in knobs:
                    knobs.append(k)
    skel, values = [], []
    profile = None
    seen = set()
    for n, w in _lines(set_text):
        kind = w[0]
        if kind == 'set':
            if set_id is not None or not HEAD_SET.match(' '.join(w)):
                raise BuildError('line %d: a second or malformed set line' % n)
            set_id = w[1]
            continue
        if set_id is None:
            raise BuildError('line %d: the text does not start with "set <id>"' % n)
        if kind == 'profile':
            if len(w) != 2:
                raise BuildError('line %d: malformed profile line' % n)
            profile = w[1]
            skel.append(' '.join(w))
        elif kind == 'kn':
            if profile is None:
                raise BuildError('line %d: kn before any profile' % n)
            idx = [knobs.index(k) for k in w[1:]]
            if not idx or idx != sorted(set(idx)):
                raise BuildError('line %d: a kn line the mask cannot carry (empty, a name twice, or not in the knobs line order): AutoPlay writes them in that order' % n)
            mask = 0
            for i in idx:
                mask |= 1 << i
            skel.append('kn -')
            values.append('%x' % mask)
        elif kind in SLOTS:
            want = {'l': 7, 'g': 4, 'k': 3, 'd': 5}.get(kind)
            if (want and len(w) != want) or (kind == 'p' and len(w) not in (5, 6)):
                raise BuildError('line %d: malformed %s line' % (n, kind))
            if kind == 'l':
                if profile is None:
                    raise BuildError('line %d: l before any profile' % n)
                key = (profile, w[1], w[2], w[3])
                if key in seen:
                    raise BuildError('line %d: (profile, part, kind, name) twice: %s' % (n, ' '.join(key)))
                seen.add(key)
            s = list(w)
            for i in SLOTS[kind]:
                if not VALUE.match(w[i]):
                    raise BuildError('line %d: a %s value that is not hex (or hex+hex): it could carry a name' % (n, kind))
                values.append(w[i])
                s[i] = '-'
            skel.append(' '.join(s))
        elif kind in JUDGE_ONLY:
            skel.append(' '.join(w))
        else:
            raise BuildError('line %d: unknown line kind %r (a new kind must be placed by the judge spec first)' % (n, kind))
    if set_id is None:
        raise BuildError('no set line')
    return set_id, knobs, ['judge ' + judge_id, ' '.join(['knobs'] + knobs)] + skel, values


def build_text(set_text, judge_id, judge_hash):
    if len(judge_hash or '') != 12 or any(c not in '0123456789abcdef' for c in judge_hash):
        raise BuildError('the judge hash must be 12 lower-case hex: %r' % judge_hash)
    set_id, _, _, values = split(set_text, judge_id)
    stock = stock_md5s(set_text)
    for v in values:
        if any(piece in stock for piece in v.split('+')):
            raise BuildError('a build value equals a stock md5 of the set (it would publish a stock code)')
    out = '\n'.join(['set ' + set_id, 'judge %s %s' % (judge_id, judge_hash)] + ['v ' + v for v in values]) + '\n'
    check_opaque(out, set_text)
    return out


def stock_md5s(set_text):
    """the stock md5s of the judgement: l column 4, u column 2, every bf value, g column 2 (autoplay-core's rule (b): no build value may be one)"""
    out = set()
    for _, w in _lines(set_text):
        if w[0] == 'l' and len(w) > 4:
            out.add(w[4])
        elif w[0] == 'u' and len(w) > 2:
            out.add(w[2])
        elif w[0] == 'g' and len(w) > 2:
            out.add(w[2])
        elif w[0] == 'bf':
            out.update(x.split('=', 1)[1] for x in w[1:] if '=' in x)
    return out


def names_of(set_text):
    """every name the set holds: profiles, parts, kinds, pieces, files, knobs, recipes, libraries, packs, apps, variants (what the build must not carry)"""
    out = set()
    for _, w in _lines(set_text):
        k = w[0]
        if k == 'profile':
            out.add(w[1])
        elif k == 'kn':
            out.update(w[1:])
        elif k == 'l':
            out.update(w[1:4])
        elif k in ('g', 'u', 'k'):
            out.add(w[1])
        elif k == 'r':
            out.update(w[1:])
        elif k == 'd':
            out.update(w[1:4])
        elif k == 'p':
            out.update([w[1], w[2]] + w[4:6])
    return {x for x in out if x and x != '-'}


def check_opaque(build, set_text=None):
    """refuse a build table that is not the three-line grammar, or (given the set) that holds one of the set's names as a word"""
    lines = build.rstrip('\n').split('\n')
    if len(lines) < 2 or not HEAD_SET.match(lines[0]) or not HEAD_JUDGE.match(lines[1]):
        raise BuildError('the build table does not start with "set h<n>" and "judge j<n> <hash12>"')
    for i, l in enumerate(lines[2:], 3):
        if not (l.startswith('v ') and VALUE.match(l[2:])):
            raise BuildError('build line %d is not "v <hex>": it could carry a name' % i)
    if set_text is not None:
        hit = sorted(set(' '.join(lines).split()) & names_of(set_text))
        if hit:
            raise BuildError('the build table holds %d name(s) of the set' % len(hit))
    return True


# a profile name that is also something else in the public files: Leafia's Java package (com/leafia/kr, com.leafia.kr) and the English "us".
# Those two are only caught when a line holds two or more profile names (a table); every other name is caught alone.
NOT_A_PROFILE = re.compile(r'leafia[/.]kr\b')
SHORT_OK = ('kr', 'us')


def profile_leaks(name, data, profiles):
    """the leaks of one public file: [why, ...]. tools/p/build must be the opaque grammar; no other file names a profile (a name of 3+ letters as a
    word, or any two profile names on one line). Binary files (a NUL in the first 8 KB) are left to the build-table rule."""
    out = []
    if name.endswith('tools/p/build'):
        try:
            check_opaque(data.decode('ascii'))
        except (BuildError, UnicodeDecodeError) as e:
            out.append('%s: %s' % (name, e))
        return out
    if b'\0' in data[:8192]:
        return out
    text = data.decode('utf-8', 'replace')
    words = re.compile(r'(?<![A-Za-z0-9_])(' + '|'.join(sorted((re.escape(p) for p in profiles), key=len, reverse=True)) + r')(?![A-Za-z0-9_])')
    for n, line in enumerate(text.split('\n'), 1):
        found = set(words.findall(NOT_A_PROFILE.sub('', line)))
        long_ = sorted(f for f in found if f not in SHORT_OK)
        if long_:
            out.append('%s:%d names the profile %s' % (name, n, ', '.join(long_)))
        elif len(found) >= 2:
            out.append('%s:%d holds %d profile names (a table)' % (name, n, len(found)))
    return out


def profiles_of(sets_dir):
    """every profile name of every frozen set in sets_dir"""
    import glob, os
    out = set()
    for f in glob.glob(os.path.join(sets_dir, 'h*.txt')):
        for _, w in _lines(open(f, encoding='utf-8').read()):
            if w[0] == 'profile' and len(w) == 2:
                out.add(w[1])
    return out


def judge_hash_from(judge_id, arg):
    """arg: the 12-hex hash itself, or the path of AutoPlay's judges.txt ("<id> <hash12>" lines, '#' comments)."""
    import os
    if not os.path.isfile(arg):
        return arg
    with open(arg, encoding='utf-8') as f:
        for line in f:
            w = line.split()
            if len(w) == 2 and not w[0].startswith('#') and w[0] == judge_id:
                return w[1]
    raise BuildError('%s does not list the judge id %s (AutoPlay has not pinned it)' % (arg, judge_id))


def main(argv):
    if len(argv) == 4 and argv[1] == '--skeleton':
        with open(argv[2], encoding='utf-8') as f:
            text = f.read()
        try:
            sys.stdout.write('\n'.join(split(text, argv[3])[2]) + '\n')
        except BuildError as e:
            sys.stderr.write('build_hud_build: %s\n' % e)
            return 1
        return 0
    if len(argv) not in (4, 5):
        sys.stderr.write(__doc__)
        return 2
    with open(argv[1], encoding='utf-8') as f:
        text = f.read()
    try:
        b = build_text(text, argv[2], judge_hash_from(argv[2], argv[3]))
    except BuildError as e:
        sys.stderr.write('build_hud_build: %s\n' % e)
        return 1
    if len(argv) == 5:
        with open(argv[4], 'w', encoding='utf-8', newline='\n') as f:
            f.write(b)
    else:
        sys.stdout.write(b)
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
