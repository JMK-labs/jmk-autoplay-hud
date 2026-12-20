#!/usr/bin/env bash
# PortCheck family (HUD 0.6.2, PROCESS-FLOWS 6t): the REAL class on a real dex (javac + d8) in an odex header, and pack trees with code families (fam/<name>/). The one family whose
# delta "C" classes are all classes of the stock odex is named (the pack itself = "base"); none or more than one = FAIL (exit 1); hud-step then passes (10).
here="$(cd "$(dirname "$0")" && pwd)"; SRC="$here/../../src/porter"
W=$(mktemp -d "${TMPDIR:-/tmp}/jmk-pcfam-test.XXXXXX"); trap 'rm -rf "$W"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}; platform=$sdk/platforms/android-19/android.jar; d8=$sdk/build-tools/35.0.0/d8
[ -x "$d8" ] && [ -f "$platform" ] || { echo "skip: no Android SDK (d8, android-19)"; exit 0; }
mkdir -p "$W/pc" "$W/j/a/b" "$W/c"
javac -source 7 -target 7 -Xlint:-options -nowarn -bootclasspath "$platform" -d "$W/pc" "$SRC/check/com/jmk/hud/porter/PortCheck.java" || { echo "FAIL cannot compile PortCheck"; exit 1; }
# two "builds": V039-like names (a/b/Msg, a/b/Svc) and V040-like names (a/b/c, a/b/Svc)
mk() {   # mk <name> <class names...>: <W>/<name>.odex
    local n=$1; shift; rm -rf "$W/j" "$W/c"; mkdir -p "$W/j/a/b" "$W/c"
    for k in "$@"; do printf 'package a.b; public class %s { }\n' "$k" > "$W/j/a/b/$k.java"; done
    javac -source 7 -target 7 -Xlint:-options -nowarn -bootclasspath "$platform" -d "$W/c" "$W"/j/a/b/*.java && (cd "$W/c" && jar cf "$W/c.jar" a) && "$d8" --min-api 19 --lib "$platform" --output "$W/c" "$W/c.jar" || return 1
    python3 -I -c 'import struct, sys
d = open(sys.argv[1], "rb").read()
h = b"dey\n036\0" + struct.pack("<IIIIIIII", 40, len(d), 40 + len(d), 0, 40 + len(d), 0, 0, 0)
open(sys.argv[2], "wb").write(h + d)' "$W/c/classes.dex" "$W/$n.odex"
}
mk v39 Msg Svc && mk v40 c Svc || { echo "FAIL cannot build the test dex"; exit 1; }
P=$W/pack; mkdir -p "$P/delta" "$P/fam/v040/delta"
printf 'N Lcom/jmk/X; com/jmk/X.smali 1\nC La/b/Msg;\nK m()V\nC La/b/Svc;\nK n()V\n' > "$P/delta/App.delta"
printf 'N Lcom/jmk/X; com/jmk/X.smali 1\nC La/b/c;\nK j()V\nC La/b/Svc;\nK n()V\n' > "$P/fam/v040/delta/App.delta"
pc() { OUT=$(java -cp "$W/pc" com.jmk.hud.porter.PortCheck family "$@"); RC=$?; }
pc "$W/v39.odex" "$P" App; [ $RC = 0 ] && [ "$OUT" = "porter-check: family base" ] && ok "the base build's names: family base" || fail "base" "$RC $OUT"
pc "$W/v40.odex" "$P" App; [ $RC = 0 ] && [ "$OUT" = "porter-check: family v040" ] && ok "the renamed build: family v040" || fail "v040" "$RC $OUT"
mk other Svc Zz; pc "$W/other.odex" "$P" App
[ $RC = 1 ] && case "$OUT" in *"FAIL family: none of the 2 fits"*"base:lacks-La/b/Msg;"*"v040:lacks-La/b/c;"*) true ;; *) false ;; esac && ok "a build of neither family: FAIL (exit 1) with what each lacks" || fail "none" "$RC $OUT"
mk both Msg c Svc; pc "$W/both.odex" "$P" App
[ $RC = 1 ] && case "$OUT" in *"more than one fits"*base*v040*) true ;; *) false ;; esac && ok "a build both families fit: FAIL (exit 1), never a guess" || fail "both" "$RC $OUT"
mkdir -p "$P/fam/empty/delta"; printf 'N Lcom/jmk/X; com/jmk/X.smali 1\n' > "$P/fam/empty/delta/App.delta"
pc "$W/v40.odex" "$P" App; [ $RC = 0 ] && [ "$OUT" = "porter-check: family v040" ] && ok "a family whose delta changes no stock class never fits" || fail "empty" "$RC $OUT"
mkdir -p "$P/fam/x"; pc "$W/v40.odex" "$P" App; [ $RC = 0 ] && [ "$OUT" = "porter-check: family v040" ] && ok "a fam/ directory without a delta for the app is not a family" || fail "nodelta" "$RC $OUT"
Q=$W/single; mkdir -p "$Q/delta"; cp "$P/delta/App.delta" "$Q/delta/"; pc "$W/v39.odex" "$Q" App
[ $RC = 0 ] && [ "$OUT" = "porter-check: family base" ] && ok "a pack without fam/: base when it fits" || fail "single" "$RC $OUT"
# 0.6.2: PortCheck deps = AutoPlay's deps= rule (HudAsk.more): sha256 of "vm <word>\n" + "<name> <sig hex>\n" per entry, 12 hex; an odex with two entries made here
python3 -I -c 'import struct, sys, hashlib
d = open(sys.argv[1], "rb").read()
deps = [("/system/framework/core.odex", bytes(range(20))), ("/system/framework/ext.odex", bytes(range(20, 40)))]
body = struct.pack("<IIII", 1234567, 89, 27, len(deps)) + b"".join(struct.pack("<I", len(n) + 1) + n.encode() + b"\0" + s for n, s in deps)
h = b"dey\n036\0" + struct.pack("<IIIIIIII", 40, len(d), 40 + len(d), len(body), 0, 0, 0, 0)
open(sys.argv[2], "wb").write(h + d + body)
print(hashlib.sha256(("vm 27\n" + "".join("%s %s\n" % (n, s.hex()) for n, s in deps)).encode()).hexdigest()[:12])' "$W/c/classes.dex" "$W/deps.odex" > "$W/deps.want"
OUT=$(java -cp "$W/pc" com.jmk.hud.porter.PortCheck deps "$W/deps.odex"); RC=$?
[ $RC = 0 ] && [ "$OUT" = "porter-check: deps $(cat "$W/deps.want")" ] && ok "deps: AutoPlay's rule, 12 hex (vm word + name and signature per entry; no time stamp, no crc)" || fail "deps" "$RC $OUT want $(cat "$W/deps.want")"
echo "STOCK" > "$W/bad.odex"; pc "$W/bad.odex" "$P" App; [ $RC = 2 ] && ok "not an odex: exit 2 (cannot read)" || fail "bad" "$RC $OUT"
# 0.7.1 PortCheck multi (one VM start for hud-step's checks before porter): part n = exactly the verb alone (its line in <dir>/<n>.out, its exit in <dir>/<n>.rc), then "multi <n> done"
one() { OUT=$(java -cp "$W/pc" com.jmk.hud.porter.PortCheck "$@"); RC=$?; }
same() {   # same <part dir> <n> <verb args>: the part's line and code equal the verb run alone
    local d=$1 n=$2; shift 2; one "$@"
    [ "$(cat "$d/$n.out")" = "$OUT" ] && [ "$(cat "$d/$n.rc")" = "$RC" ]
}
echo "PORTER JAR" > "$W/porter.jar"
for odex in v39 v40 other both deps bad; do
    rm -rf "$W/m"; mkdir "$W/m"
    MO=$(java -cp "$W/pc" com.jmk.hud.porter.PortCheck multi "$W/m" sha256 "$W/porter.jar" -- deps "$W/$odex.odex" -- family "$W/$odex.odex" "$P" App); MRC=$?
    [ $MRC = 0 ] && [ "$MO" = "porter-check: multi 3 done" ] && same "$W/m" 1 sha256 "$W/porter.jar" && same "$W/m" 2 deps "$W/$odex.odex" && same "$W/m" 3 family "$W/$odex.odex" "$P" App \
        && ok "multi sha256 -- deps -- family on $odex.odex: 'multi 3 done' (0), each part's line and exit = the verb alone ($(cat "$W/m/3.out" | cut -c15-40), rc $(cat "$W/m/3.rc"))" \
        || fail "multi $odex" "$MRC $MO / $(cat "$W/m"/*.out 2>/dev/null | tr '\n' '|') rc $(cat "$W/m"/*.rc 2>/dev/null | tr '\n' ' ')"
done
rm -rf "$W/m"; mkdir "$W/m"; MO=$(java -cp "$W/pc" com.jmk.hud.porter.PortCheck multi "$W/m" sha256 "$W/porter.jar" -- deps "$W/v39.odex"); MRC=$?
[ $MRC = 0 ] && [ "$MO" = "porter-check: multi 2 done" ] && [ ! -e "$W/m/3.out" ] && same "$W/m" 2 deps "$W/v39.odex" && ok "multi of two parts (a pack without fam/): 'multi 2 done', no third part" || fail "multi two" "$MRC $MO"
for bad in "multi $W/nosuch sha256 $W/porter.jar" "multi $W/m" "multi $W/m sha256 $W/porter.jar --" "multi $W/m multi $W/m sha256 $W/porter.jar"; do
    rm -rf "$W/m"; mkdir "$W/m"; MO=$(java -cp "$W/pc" com.jmk.hud.porter.PortCheck $bad); MRC=$?
    [ $MRC = 2 ] && [ -z "$(ls "$W/m")" ] && case "$MO" in "porter-check: usage: multi "*) true ;; *) false ;; esac && ok "multi refuses '${bad//$W\//}' (exit 2, usage, no part run)" || fail "multi bad '$bad'" "$MRC $MO"
done
one sha256 "$W/porter.jar"; [ $RC = 0 ] && [ "$OUT" = "porter-check: sha256 $(shasum -a 256 "$W/porter.jar" | cut -c1-64)" ] && ok "the old verbs stay: sha256 alone as before" || fail "sha256 alone" "$RC $OUT"
one nosuchverb; [ $RC = 2 ] && [ "$OUT" = "porter-check: usage: sha256 <file> | dz <in.dz> <out.dex> | verify <stock odex> <ported odex> <pack dir> <App> | family <stock odex> <pack dir> <App> | deps <odex>" ] && ok "an unknown verb: the same usage line, exit 2" || fail "usage" "$RC $OUT"
echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
