#!/usr/bin/env bash
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TBT="$HERE/../src/tbt"
ANDROID_JAR="${ANDROID_JAR:-/Users/jmk/Library/Android/sdk/platforms/android-19/android.jar}"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
mkdir -p "$OUT/stub/com/hkmc/cluster"
cat > "$OUT/stub/com/hkmc/cluster/NavigationCluster.java" <<'JAVA'
package com.hkmc.cluster;
import android.content.Context;
public class NavigationCluster {
    public NavigationCluster(Context c) {}
    public void updateTBTSubInfo(float a, int b, int c, int d, int e, int f, int g, float h, int i, int j) {}
}
JAVA
javac -source 7 -target 7 -encoding UTF-8 -cp "$ANDROID_JAR" -d "$OUT" \
  "$OUT/stub/com/hkmc/cluster/NavigationCluster.java" \
  "$TBT/bar/com/jmk/hud/Alive.java" \
  "$TBT/bar/com/jmk/hud/MainOwner.java" \
  "$TBT/bar/com/jmk/hud/IgpeDiag.java" \
  "$TBT/bar/com/jmk/hud/AaOemMute.java" \
  "$TBT/bar/com/jmk/hud/AaOemMuteHost.java" \
  "$TBT/bar/com/jmk/hud/AaStopCleanup.java" \
  "$HERE/IgpeDiagTest.java"
java -cp "$OUT:$ANDROID_JAR" com.jmk.hud.IgpeDiagTest
