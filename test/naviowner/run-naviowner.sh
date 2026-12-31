#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
exec bash "$here/../jvm/run-jvm.sh" \
    MainOwnerTest:naviowner \
    StockClusterRestoreTest:naviowner:naviowner/stub \
    AaStopCleanupTest:naviowner \
    NaviJunctionGateTest:naviowner:naviowner/stub
