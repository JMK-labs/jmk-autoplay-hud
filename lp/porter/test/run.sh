#!/usr/bin/env bash
# The jmk patches' unit tests (lp/porter/test/*Test.java, package porter): each built against the porter of its patch level (build-porter.sh). JMK_PORTER_LIBS as build-porter.sh.
here="$(cd "$(dirname "$0")" && pwd)"; W=$(mktemp -d "${TMPDIR:-/tmp}/jmk-portertest.XXXXXX"); trap 'rm -rf "$W"' EXIT
rc=0
while read -r level test; do
    case "$level" in ''|\#*) continue ;; esac
    [ -d "$W/p$level" ] || JMK_PORTER_PATCH=$level bash "$here/../build-porter.sh" "$W/p$level" >/dev/null || { echo "FAIL build-porter level $level"; rc=1; continue; }
    CP="$W/p$level/porter-host.jar:$(cat "$W/p$level/host-cp.txt")"
    mkdir -p "$W/c$level"; javac -nowarn -cp "$CP" -d "$W/c$level" "$here/$test.java" || { echo "FAIL compile $test"; rc=1; continue; }
    echo "== $test (patch level $level)"; java -cp "$W/c$level:$CP" "porter.$test" | grep -E '^FAIL|^----' || rc=1
    [ "${PIPESTATUS[0]}" = 0 ] || rc=1
done < "$here/tests.txt"
exit $rc
