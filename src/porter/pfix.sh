#!/usr/bin/env bash
# AGPL-3.0 (see LICENSE and NOTICE.md).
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
    cp "$base" "$out"
else
    rm -f "$work/tree/.pfix-none"
    java -jar "$jars/smali-2.5.2.jar" a -a 19 -j 1 "$work/tree" -o "$out"
fi
md5 -q "$out" 2>/dev/null || md5sum "$out"
