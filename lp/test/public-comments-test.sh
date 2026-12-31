#!/usr/bin/env bash
# Check that public HUD sources, package scripts, tests, and release.sh contain no internal-only words in comments or docstrings.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
app="$(cd "$here/../.." && pwd)"
exec python3 -I - "$app" <<'PY'
import ast, io, os, re, sys, tokenize
from pathlib import Path

ROOT = Path(sys.argv[1])
SKIP_NAMES = {'LICENSE', 'NOTICE.md', 'NOTICE', 'COPYING', 'NEMESIS.data', 'public-comments-test.sh'}
SKIP_DIRS = {'.git', 'dist', 'build', '__pycache__', 'target', 'lp-ci', 'fixtures'}
# Hash-pinned / AutoPlay byte-identical data files (must not be altered)
PINNED_FILES = {
    'lp/package/tools/cpscale/carplay-core-scale.r2',
    'lp/recipes2/carplay-lanes-iap2.r2',
}

BANNED = re.compile(
    r'(?i)\b(claude|gemini|process-flows|handover|after-batch-notes|decisions\.md|lifecycle\.md|release-rules|next batch|planner|test car|server capture|carcode\d+)\b'
    r'|사장님|재현\s*:|privat[e]/[a-z0-9_.-]+|§\s*\d+|202[56]-\d\d-\d\d|\b(11|12)-(0[1-9]|[12]\d|3[01])\b|\bowner\s+(11|12|202|")'
    r'|\b(?:audit|review)\s+(?:D-\d+|[A-Z](?:-[a-z])?\b|\d+\b|1[12]-\d\d|202\d-)'
)

def c_comments(text):
    i, n = 0, len(text)
    ln = 1
    while i < n:
        c = text[i]
        if c == '\n':
            ln += 1; i += 1; continue
        if c == '"':
            i += 1
            while i < n:
                if text[i] == '\\': i += 2
                elif text[i] == '"': i += 1; break
                else:
                    if text[i] == '\n': ln += 1
                    i += 1
            continue
        if c == "'":
            if i + 1 < n and text[i + 1] == '\\':
                j = i + 2
                while j < n and text[j] not in ("'", '\n'): j += 1
                if j < n and text[j] == "'": i = j + 1; continue
            elif i + 2 < n and text[i + 2] == "'":
                i += 3; continue
            i += 1; continue
        if c == '/' and i + 1 < n and text[i + 1] == '/':
            j = text.find('\n', i)
            if j == -1: j = n
            yield ln, text[i:j]
            i = j; continue
        if c == '/' and i + 1 < n and text[i + 1] == '*':
            j = text.find('*/', i + 2)
            j = n if j == -1 else j + 2
            blk = text[i:j]
            for off, sub in enumerate(blk.split('\n')):
                yield ln + off, sub
            ln += blk.count('\n')
            i = j; continue
        i += 1

def shell_comments(text):
    in_hd = None; strip_t = False; in_sq = False; in_dq = False
    for idx, line in enumerate(text.splitlines(), 1):
        if idx == 1 and line.startswith('#!'): continue
        if in_hd is not None:
            s = line.lstrip('\t') if strip_t else line
            if s == in_hd: in_hd = None
            continue
        i, n = 0, len(line); pend = None
        while i < n:
            c = line[i]
            if in_sq:
                if c == "'": in_sq = False
                i += 1; continue
            if in_dq:
                if c == '\\' and i + 1 < n: i += 2; continue
                if c == '"': in_dq = False
                i += 1; continue
            if c == '\\' and i + 1 < n: i += 2; continue
            if c == '$' and i + 1 < n and line[i + 1] == "'":
                i += 2
                while i < n:
                    if line[i] == '\\' and i + 1 < n: i += 2; continue
                    if line[i] == "'": i += 1; break
                    i += 1
                continue
            if c == '$' and i + 1 < n and line[i + 1] == '{':
                d = 1; i += 2
                while i < n and d > 0:
                    if line[i] == '\\' and i + 1 < n: i += 2; continue
                    if line[i] == '{': d += 1
                    elif line[i] == '}': d -= 1
                    i += 1
                continue
            if c == "'": in_sq = True; i += 1; continue
            if c == '"': in_dq = True; i += 1; continue
            if c == '<' and i + 1 < n and line[i + 1] == '<' and (i + 2 >= n or line[i + 2] != '<'):
                j = i + 2; st = False
                if j < n and line[j] == '-': st = True; j += 1
                while j < n and line[j] in ' \t': j += 1
                if j < n and line[j] in ("'", '"'):
                    q = line[j]; k = line.find(q, j + 1)
                    if k > j + 1: pend = (line[j + 1:k], st); i = k + 1; continue
                else:
                    m = re.match(r'[A-Za-z0-9_.-]+', line[j:])
                    if m: pend = (m.group(0), st); i = j + m.end(); continue
            if c == '#' and (i == 0 or line[i - 1] in ' \t;|&('):
                yield idx, line[i:]
                break
            i += 1
        if pend is not None:
            in_hd, strip_t = pend

def py_comments_and_docs(text):
    try:
        for tok in tokenize.generate_tokens(io.StringIO(text).readline):
            if tok.type == tokenize.COMMENT:
                yield tok.start[0], tok.string
    except tokenize.TokenError:
        pass
    try:
        tree = ast.parse(text)
    except SyntaxError:
        return
    for node in ast.walk(tree):
        if isinstance(node, (ast.Module, ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)):
            if node.body and isinstance(node.body[0], ast.Expr) and isinstance(node.body[0].value, ast.Constant) and isinstance(node.body[0].value.value, str):
                n0 = node.body[0]
                for off, sub in enumerate(n0.value.value.splitlines()):
                    yield n0.lineno + off, sub

hits = []
checked = 0
for dp, dns, fns in os.walk(ROOT):
    dns[:] = [d for d in dns if d not in SKIP_DIRS]
    for fn in sorted(fns):
        if fn in SKIP_NAMES: continue
        p = Path(dp) / fn
        ext = p.suffix
        if ext in ('.java', '.rs'):
            gen = c_comments
        elif ext == '.py':
            gen = py_comments_and_docs
        elif ext == '.sh' or fn == 'hud-step':
            gen = shell_comments
        elif ext in ('.r2', '.sha1') or fn == 'order' or (ext == '.txt' and 'fixtures' in p.parts):
            gen = lambda t: ((i, l) for i, l in enumerate(t.splitlines(), 1) if l.lstrip().startswith('#'))
        else:
            continue
        try:
            raw = p.read_text(encoding='utf-8')
        except UnicodeDecodeError:
            continue
        checked += 1
        rel = str(p.relative_to(ROOT))
        if rel in PINNED_FILES:
            continue
        in_pinned = False
        for ln, txt in gen(raw):
            if rel == 'lp/package/tools/hud-step':
                if '# keep-pin-start' in txt: in_pinned = True; continue
                if '# keep-pin-end' in txt: in_pinned = False; continue
                if in_pinned or 'audit D-06:' in txt: continue   # inside MD5-pinned make_odex()
            m = BANNED.search(txt)
            if m:
                hits.append((rel, ln, m.group(0), txt.strip()[:100]))

if hits:
    for rel, ln, w, txt in hits[:25]:
        print(f'FAIL  {rel}:{ln} [{w}]: {txt}')
    print(f'---- 0 passed, {len(hits)} failed ({checked} files checked)')
    sys.exit(1)
print(f'ok    public comments clean ({checked} files checked, 0 internal-word hits)')
print('---- 1 passed, 0 failed')
PY
