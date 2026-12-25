#!/usr/bin/env bash
# jmk-autoplay-hud static checks on the Mac:
#  1. syntax of every package script (mksh -n when installed, else bash -n, sh -n and ksh -n);
#  2. nothing the head unit's toolbox/mksh lacks or this car forbids: sed, head, tail, awk, printf, tr, stat, cut,
#     here-documents, fds above 9, and no "remount ro" / sys_ro anywhere;
#  3. (the patch data checks moved out with the tables: private tree)
#  4. the zips: deterministic, licence files inside, nothing obfuscated, never under dist/release;
#  5. no AGPL/GPL code of this package in our closed packages.
here="$(cd "$(dirname "$0")" && pwd)"
P="$here/.."
PKG="$P/lp/package"
REPO="$(cd "$P/../.." && pwd)"
LEAFIA_LC="$REPO/vendor/_dl/leafia-plus-1.0.5/pkg/lifecycle"
n_ok=0; n_fail=0
ok() { echo "ok    $1"; n_ok=$((n_ok + 1)); }
bad() { echo "FAIL  $1"; n_fail=$((n_fail + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else bad "$n"; fi; }
# checks that need inputs this repository does not carry run from a directory given in JMK_HUD_INPUTS (sourced in place); without it they are skipped
hin() { [ -n "${JMK_HUD_INPUTS:-}" ] && [ -f "$JMK_HUD_INPUTS/$1.sh" ] && . "$JMK_HUD_INPUTS/$1.sh"; return 0; }

scripts=$(cd "$PKG" && find . -name '*.sh' | sort)
count=$(echo "$scripts" | grep -c .)
echo "scripts: $count"

# ---------------------------------------------------------------- 1. syntax
if command -v mksh >/dev/null 2>&1; then shells="mksh"; else shells="bash sh ksh"; echo "SKIP  the car's shell: mksh is not installed (brew install mksh); bash -n, sh -n, ksh -n only"; fi
for f in $scripts; do
    for s in $shells; do
        out=$(cd "$PKG" && $s -n "$f" 2>&1)
        check "syntax ($s -n) $f" [ -z "$out" ]
    done
done

# ---------------------------------------------------------------- 2. banned commands (code only: comments and quoted text stripped)
strip() {   # the script with comments, quoted strings and here-doc bodies removed
    python3 -I - "$1" <<'PY'
import re, sys
out = []
for line in open(sys.argv[1], encoding='utf-8'):
    s, q, i, buf = line.rstrip('\n'), None, 0, ''
    while i < len(s):
        c = s[i]
        if q:
            if c == '\\' and q == '"': i += 2; continue
            if c == q: q = None
            i += 1; continue
        if c in '"\'': q = c; i += 1; continue
        if c == '#' and (i == 0 or s[i - 1] in ' \t;|&('): break
        buf += c; i += 1
    out.append(buf)
print('\n'.join(out))
PY
}
for f in $scripts; do
    code=$(strip "$PKG/$f")
    hits=$(echo "$code" | grep -nE '(^|[;&|({`]|\$\(|then|do|else)[[:space:]]*(sed|head|tail|awk|printf|tr|stat|cut|seq|xargs|readlink|basename|dirname)([[:space:]]|$)')
    check "no sed/head/tail/awk/printf/tr/stat/cut in $f" [ -z "$hits" ]
    [ -n "$hits" ] && echo "$hits" | while IFS= read -r h; do echo "      $h"; done
    check "no fd above 9 in $f" eval '! echo "$code" | grep -qE "[0-9]{2,}>|>&[0-9]{2,}"'
done
check "no 'remount ro' anywhere in the package" eval '! grep -rq "remount ro" "$PKG" "$P/lp/build_lp_package.py"'
check "no sys_ro anywhere in the package" eval '! grep -rq "sys_ro" "$PKG"'
check "remount only ever 'remount rw'" eval '[ -z "$(grep -rhoE "remount [a-z]+" "$PKG/scripts" "$PKG/svc" "$PKG/bin" | grep -v "remount rw")" ]'

# ---------------------------------------------------------------- 4. the zip (LivePatch build)
T=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-zip.XXXXXX")
trap 'rm -rf "$T"' EXIT
a=$(cd "$P" && JMK_BUILT_DATE=2026-11-17 python3 lp/build_lp_package.py | grep '^md5')
b=$(cd "$P" && JMK_BUILT_DATE=2026-11-17 python3 lp/build_lp_package.py | grep '^md5')
check "zip: two builds give the same bytes ($a)" [ "$a" = "$b" ]
LPV=$(grep -m1 "^LP_VERSION" "$P/lp/build_lp_package.py"); LPV=${LPV#*\'}; LPV=${LPV%%\'*}
z="$P/dist/test/jmk-autoplay-hud-$LPV-lp.zip"
list=$(unzip -Z1 "$z")
for need in LICENSE NOTICE.md LICENSES/GPL-3.0.txt NEMESIS.data migrate.meta tools/lpatch tools/hud-step svc/hud.sh; do
    check "zip: has $need" eval 'echo "$list" | grep -qx "$need"'
done
check "zip: no README.md (since 0.6.2 the version history is on GitHub and in the notes: build_lp_package.py TOP_FILES)" eval '! echo "$list" | grep -qx README.md'
# the porter's rules carry our classes as dex files (tools/nport/rules/dex, nport-only since 0.8.3); their sources ride along (test_class_lists.py, rule 5: every source is in TOP_FILES)
check "zip: no dex, jar or apk but tools/codesum.jar and the porter's own rule classes (nothing compiled or obfuscated of ours without its source)" eval '! echo "$list" | grep -vx "tools/codesum.jar" | grep -vE "^tools/nport/rules/dex/[A-Za-z0-9._-]+\.dex$" | grep -qE "\.(dex|jar|apk)$"'
check "zip: tools/codesum.jar's source and build script inside" eval 'echo "$list" | grep -qx src/jmkhud/CodeSum.java && echo "$list" | grep -qx src/build-codesum.sh'
rm -rf "$T/x"; mkdir "$T/x"; unzip -q -DD "$z" -d "$T/x"
for f in $scripts; do check "zip: ${f#./} as in lp/package/" cmp -s "$PKG/$f" "$T/x/$f"; done

# ---------------------------------------------------------------- 5. closed packages stay clean
# two lines that name one of these words and are no code of ours: a stand-in in AutoPlay's own test, and a comment that says whose switch it reads (2026-12-24). The whole line, path (from the
# repository's root) and text, has to be the same: a word added to one of them, or the same text in another file, is a leak again
K1='apps/jmk-autoplay/lp-ci/stale-group.sh: printf '"'"'#!/bin/sh\necho "RESULT recipe status=MISMATCH"\n'"'"' > "$T/tools/lpatch"; chmod +x "$T/tools/lpatch"'
K2='apps/jmk-autoplay/src/jmkautoplay/sops/CallWatch.java:  * reads of {@link Stock#callBits} and the keep-Bluetooth switch (HUD add-on, persist.leafia.cp.keepbt: 1 / 0 / -1 unknown). "Unknown" is never turned into a guess: an unknown front'
leak=$(grep -rnE 'tools/lpatch|LEAFIA_OTHER_PROPS|prefill_dalvik|wipe_dalvik|\.jmkhud|knob_props|check_recipes|apply_recipe|persist\.leafia\.' "$REPO/apps" --include='*.sh' --include='*.java' --include='*.py' --exclude-dir='.venv*' --exclude-dir=site-packages --exclude-dir=node_modules 2>/dev/null | grep -v '/apps/jmk-autoplay-hud/' | while IFS= read -r l; do printf '%s\n' "${l#"$REPO/"}"; done | sed -E 's/^([^:]*):[0-9]+:/\1: /' | grep -vxF -e "$K1" -e "$K2")
check "no code of this package in the other apps/ packages" [ -z "$leak" ]
[ -n "$leak" ] && echo "$leak" | while IFS= read -r l; do echo "      $l"; done

# 0.3.12: the car-code gate refuses a 4-character car id in a comment (0.3.11 shipped five in Lanes.java); it lives in the main tree, so the check needs it
CCG=${JMK_MAIN_TREE:-/nonexistent}/tools/jmk-autoplay-hud/car-code-gate.sh
if [ -f "$CCG" ] && [ -f "$(dirname "$CCG")/car-code-known4.txt" ]; then
    G4=$(mktemp -d); printf '// real messages of %s and %s\n' "4FH"B "IYX"I > "$G4/a.java"; mkdir "$G4/ok"; printf '// real messages of CARCODE23 and CARCODE24\n' > "$G4/ok/b.java"
    check "0.3.12 car-code gate: a 4-character car id in a comment fails" eval '! bash "$CCG" "$G4" >/dev/null 2>&1'
    check "0.3.12 car-code gate: the masked comment passes" bash "$CCG" "$G4/ok"
    check "0.3.12 car-code gate: this tree's source has no 4-character car id" bash "$CCG" "$P/src"
    check "0.3.12 car-code gate: this tree's tests have no 4-character car id" bash "$CCG" "$P/test"
    rm -rf "$G4"
else
    echo "skip  0.3.12 car-code gate checks (the gate is in the main tree: set JMK_MAIN_TREE)"
fi
# 0.3.14: the connector shows the actions, the flag and the log words and nothing of the sequence: no number of three digits, no waiting word, nothing of the earlier receiver, anywhere in the public text
SLF="$P/src/tbt/com/jmk/hud/Link.java $P/src/tbt/sl.sh $P/src/tbt/sl.py $P/test/sl/com/jmk/hud/LinkTest.java $P/test/sl/run-sl.sh"
check "0.3.14 the connector's public files carry no number of three digits and no waiting word (order, times and conditions stay with the sender)" eval '! grep -nE "[0-9]{3,}|\b(retry|retries|settle|timer|wait|waits|waiting)\b" $SLF | grep -v "2\.5\.2\|Java 7\|android-19\|35\.0\.0\|0\.3\.14\|a -a 19\|emulator-\|--min-api 19\|2026\|d -a 19"'
check "0.3.14 the public source and tests name nothing of the earlier receiver (its action, its log words, its classes; only the step that removes it and its test say so)" eval '! grep -rnE --exclude=sl.py --exclude=run-sl.sh --exclude=check-scripts.sh "com\.jmk\.hud\.S1|\"S1 |Sc[r]eenR[e]sync|Lcom/jmk/x/|com\.jmk\.x" $P/src $P/test $P/README.md $P/NOTICE.md $P/lp/package'
# 0.3.13: Android 4.4 cannot set or read a property whose name has 32 characters or more (PROP_NAME_MAX): the add-on's three lane switches were that long and always ran on the code default
check "0.3.13 every property name the add-on reads or sets is at most 31 characters (the full names in the sources and scripts, and the names Trig builds from its codes)" python3 "$here/propnames.py" "$P"
PN=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-pn.XXXXXX"); mkdir -p "$PN/src/tbt/bar/com/jmk/hud"; cp "$P/src/tbt/bar/com/jmk/hud/Trig.java" "$PN/src/tbt/bar/com/jmk/hud/"
printf 'class X { String a = "persist.gen5w.hud.tr.lanehold.far"; }\n' > "$PN/src/tbt/bar/com/jmk/hud/X.java"
check "0.3.13 the name gate fails on a 33-character name" eval '! python3 "$here/propnames.py" "$PN" >/dev/null'
printf 'class X { String a = "persist.gen5w.hud.tr.lhold.far"; }\n' > "$PN/src/tbt/bar/com/jmk/hud/X.java"
check "0.3.13 ... and passes on the short form" python3 "$here/propnames.py" "$PN"
rm -rf "$PN"

# 0.3.17: the values and tables the local JMK service hands over are not in the public tree (the gate lives in the main tree: its deny list is the real values)
NG=${JMK_MAIN_TREE:-/nonexistent}/tools/jmk-autoplay-hud/hud-number-gate.sh
if [ -f "$NG" ]; then
    check "0.3.17 number gate: none of the real values, tables or words of the moved rules is in the public source, tests, README or NOTICE" bash "$NG" "$P"
else
    echo "skip  0.3.17 number gate (the gate is in the main tree: set JMK_MAIN_TREE)"
fi

echo
if [ $n_fail -eq 0 ]; then echo "all $n_ok passed"; exit 0; fi
echo "$n_fail FAILED, $n_ok passed"; exit 1

