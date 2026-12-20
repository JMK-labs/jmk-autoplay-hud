#!/usr/bin/env bash
# HUD porter path (PROCESS-FLOWS 6t; design Z3-dex-porter-path): the PORTER SOURCE of one HUD build = its table result (the bytes the table path writes,
# set h26) with the six fixes the NEMESIS porter needs, so that a fingerprint pack made from it ports to other builds:
#   src/porter/pfix.sh <variant> <table result dex> <out dex>        variant: gpm | navi | dipo-tbt | dipo-bridge | iap2-tbt | iap2-bridge | pp-bridge
#   F1 no 0x7f+6 hex constant in our code (porter reads every one as an app resource id and refuses: Names.java TOK): Keep.java computes Integer.MAX_VALUE (INT_CAP),
#      LeafiaTurn.m returns it from 0x80000000 by not-int (pfix.py)
#   F2 no reflection by an obfuscated stock name (porter does not translate strings): Stock.java (one per variant) calls the stock members directly; private members through
#      accessors pfix.py adds to their own class (e/c.jmkBd, e/u.jmkAk, service/au.jmkWL / jmkWM); Navi's LeafiaLane.proj calls b/i.projectionRoute directly
#   F3 no override file (it carries stock method bodies): pack.py refuses a pack with overrides/
#   F4 none of our classes in a stock package: e/LeafiaRgRestart -> com/leafia/kr/LeafiaRgRestart (public), iap2server/Ev6BtTrigger -> com/ev6/cpwl/Ev6BtTrigger (public; the
#      synthetic access$500/600/700 calls become the accessors jmkSerial / jmkConnect / jmkDisconnect pfix.py adds to Iap2Service)
#   F5 the DiPO / Iap2 two outcomes stay two packs (dipo-tbt / dipo-bridge, iap2-tbt / iap2-bridge); hud-ask names the pack per car
#   F6 no case added to a stock switch table (porter's label align duplicates a label, Merge.java:104-107): GPM navigation/a.handleMessage gets the stock table back and the
#      unit tick (what 8) at the method head (pfix.py)
# Classes of ours that change (F1, F2) are compiled again from this tree's Java sources (javac Java 7, android-19, d8 --min-api 19, as c48.sh) and replace the table's; everything else
# of the table result is kept as it is (baksmali / smali 2.5.2 -a 19 -j 1: the round trip of an unchanged table result gives the same bytes). A variant with nothing to change
# copies the table result unchanged (Iap2 guidance-only: the 1-line patch, never round-tripped).
# JMK_PFIX_ONLY_ROUNDTRIP=1: no fix at all, only the round trip (the regression check: the output must be the table result byte for byte).
# Exit 3: a fix does not fit the base (the table result is not the expected one), a 0x7f constant or an obfuscated reflected name is left, or a reference into our classes is missing.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
[ $# -eq 3 ] || { sed -n 2,20p "$0"; exit 2; }
variant=$1; base=$2; out=$3
case "$variant" in gpm|navi|dipo-tbt|dipo-bridge|iap2-tbt|iap2-bridge|pp-bridge) ;; *) echo "pfix.sh: unknown variant $variant" >&2; exit 2;; esac
tbt=$here/../tbt
B=$tbt/bar/com/jmk/hud; T=$tbt/turns/com/jmk/hud; C=$tbt/com/jmk/hud; L=$tbt/../callout/jmkhud/link
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
platform=$sdk/platforms/android-19/android.jar
d8=$sdk/build-tools/35.0.0/d8
jars=${SMALI_JARS:-$here/../../../../tools/bin}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$base" -o "$work/tree"
# the classes of ours this variant recompiles (only those the table result has) and its Stock source
case "$variant" in
    gpm)         fam="Near CpDist LaneStale"; stock=gpm;;
    dipo-tbt)    fam="Keep"; stock=dipo-tbt;;
    dipo-bridge) fam="Near CpDist LaneStale Keep EndLog RawLanes Resub"; stock=dipo-bridge;;
    *)           fam=""; stock="";;
esac
if [ "${JMK_PFIX_ONLY_ROUNDTRIP:-0}" = 1 ]; then fam=""; stock=""; fi
if [ -n "$fam" ]; then
    srcs=("$B/Bar.java" "$B/BarOut.java" "$B/Near.java" "$B/CpDist.java" "$B/SpeedWindow.java" "$B/EvtLine.java" "$T/Turns.java" "$T/TurnsOut.java" "$T/CpJunction.java" "$C/Evt.java" "$C/Resub.java" "$C/RawLanes.java" "$C/Lanes.java"
          "$C/BtKeep.java" "$B/Guide.java" "$B/GuideKind.java" "$B/Trig.java" "$B/Word.java" "$B/LaneStale.java" "$B/Facility.java" "$B/Release.java" "$B/Vals.java" "$B/HudList.java" "$C/Idx.java"
          "$B/Words.java" "$B/Out.java" "$B/AaEnd.java" "$C/EndLog.java" "$C/Keep.java" "$C/TbtClear.java" "$C/TextLog.java" "$C/Callout.java" "$here/stock/$stock/com/jmk/hud/Stock.java")
    while IFS= read -r f; do srcs+=("$f"); done < <(find "$L" -name '*.java' | sort)
    javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -d "$work/stub" "$tbt/stubs/com/tcc/iap2/Iap2NotiMsg.java" "$tbt/stubs/com/leafia/kr/LeafiaLane.java" "$tbt/stubs/com/leafia/kr/LeafiaNav.java" \
        "$tbt/stubs/com/hkmc/cluster/NavigationCluster.java" $(find "$tbt/stubs/com/daudio" "$here/stubs" -name '*.java')
    javac -source 7 -target 7 -Xlint:-options -encoding UTF-8 -bootclasspath "$platform" -cp "$work/stub" -d "$work/classes" "${srcs[@]}"
    (cd "$work/stub" && jar cf "$work/stub.jar" .)
    (cd "$work/classes" && jar cf "$work/pfix.jar" com jmkhud)
    "$d8" --min-api 19 --release --lib "$platform" --classpath "$work/stub.jar" --output "$work" "$work/pfix.jar"
    java -jar "$jars/baksmali-2.5.2.jar" d -a 19 "$work/classes.dex" -o "$work/new"
    for f in $fam; do
        [ "$f" = "CpDist" ] || [ -f "$work/tree/com/jmk/hud/$f.smali" ] || { echo "pfix.sh: the base build has no com/jmk/hud/$f (not a $variant table result)" >&2; exit 3; }
        rm -f "$work/tree/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/$f"\$*.smali
        cp "$work/new/com/jmk/hud/$f.smali" "$work/tree/com/jmk/hud/" && for g in "$work/new/com/jmk/hud/$f"\$*.smali; do [ -f "$g" ] && cp "$g" "$work/tree/com/jmk/hud/"; done
    done
    cp "$work/new/com/jmk/hud/Stock.smali" "$work/tree/com/jmk/hud/"
fi
if [ "${JMK_PFIX_ONLY_ROUNDTRIP:-0}" != 1 ]; then
    python3 -I "$here/pfix.py" "$variant" "$work/tree" >&2 || exit 3
fi
python3 -I "$tbt/linkcheck.py" "$work/tree" >&2 || exit 3
if [ -z "$fam" ] && [ -f "$work/tree/.pfix-none" ]; then
    cp "$base" "$out"   # nothing changed: the table result as it is (no round trip)
else
    rm -f "$work/tree/.pfix-none"
    java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
fi
md5 -q "$out" 2>/dev/null || md5sum "$out"
