#!/usr/bin/env bash
# jmk-autoplay-hud: JVM unit tests for MainOwner, StockClusterRestore, AaStopCleanup, and NaviJunctionGate.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
exec bash "$here/../jvm/run-jvm.sh" \
    MainOwnerTest:naviowner \
    StockClusterRestoreTest:naviowner:naviowner/stub \
    AaStopCleanupTest:naviowner \
    NaviJunctionGateTest:naviowner:naviowner/stub   # 6y.2 review M-a: NaviPri now reaches StockClusterRestore (HandlerThread)
