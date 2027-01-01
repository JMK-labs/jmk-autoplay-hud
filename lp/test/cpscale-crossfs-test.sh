#!/usr/bin/env bash
# AGPL-3.0 (see LICENSE and NOTICE.md).
# Regression test for cp_scale_lib cross-filesystem replace (NEMESIS 1.17.4+ moves livepatch/tmp to /oem_data while $W lives on /data/local/tmp; KitKat toolbox mv returns EXDEV across partitions).
set -uo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
PKG_SRC="$(cd "$here/../package" && pwd)"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hud-cpscale-xfs.XXXXXX")
trap 'rm -rf "$WORK"' EXIT

PASS=0
FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }

md5_of() {
    if command -v md5 >/dev/null 2>&1; then
        md5 -q "$1"
    else
        md5sum "$1" | awk '{print $1}'
    fi
}

SHELLS="sh"
command -v mksh >/dev/null 2>&1 && SHELLS="sh mksh"

# Static check: no direct mv from $W to $OUT
if grep -nE 'mv[[:space:]]+"?\$W/[^[:space:]]+"?[[:space:]]+"?\$OUT"?' "$PKG_SRC/tools/hud-step" >/dev/null 2>&1; then
    fail "static gate: direct mv from \$W to \$OUT found in hud-step"
else
    ok "static gate: no direct cross-fs mv from \$W to \$OUT in hud-step"
fi

# Static check: no cmp -s in shipped car shell scripts (KitKat toolbox cmp only supports -l/-n; -s exits 1)
if grep -rnE '(^|[[:space:];|&])cmp[[:space:]]+-s([[:space:]]|$)' "$PKG_SRC" >/dev/null 2>&1; then
    fail "static gate: cmp -s found in shipped car scripts (KitKat toolbox cmp rejects -s)"
else
    ok "static gate: no cmp -s in shipped car scripts"
fi

for SH in $SHELLS; do
    echo "== $SH"
    T="$WORK/root.$SH"
    rm -rf "$T"
    mkdir -p "$T/tools/p" "$T/tools/recipes" "$T/tools/cpscale" \
             "$T/data/nemesis/apps/jmk-autoplay/bin" \
             "$T/data/nemesis/jmk-autoplay-hud/ports/next" \
             "$T/data/local/tmp" \
             "$T/oem_data/nemesis/livepatch/tmp/t0" \
             "$T/proc/sys/kernel/random"

    echo "boot-xfs-test" > "$T/proc/sys/kernel/random/boot_id"
    echo "h61" > "$T/tools/p/set"
    echo "dummy-recipe" > "$T/tools/recipes/carplay-core-frames-ef49c09b.recipe"
    cp "$PKG_SRC/tools/hud-step" "$T/tools/hud-step"
    chmod 0755 "$T/tools/hud-step"
    cp "$PKG_SRC/tools/cpscale/carplay-core-scale.r2" "$T/tools/cpscale/carplay-core-scale.r2"

    printf 'STOCK_LIBCARPLAYCORE_BYTES\n' > "$T/in.so"
    printf 'PRE_SCALE_LIBCARPLAYCORE_BYTES\n' > "$T/pre.so"
    printf 'POST_SCALE_LIBCARPLAYCORE_BYTES_WITH_HOOK\n' > "$T/scaled.so"
    PRE_MD5=$(md5_of "$T/pre.so")
    POST_MD5=$(md5_of "$T/scaled.so")

    # Stub lpatch: apply copies $T/pre.so -> $out; status prints APPLIED
    cat > "$T/tools/lpatch" <<EOF
#!/bin/sh
case "\$1" in
    apply) cp "$T/pre.so" "\$4"; exit 0 ;;
    status|check) echo "status=APPLIED"; exit 0 ;;
esac
exit 0
EOF
    chmod 0755 "$T/tools/lpatch"

    # Stub so-port: apply copies $T/scaled.so -> $out; verify checks byte equality with $T/scaled.so
    cat > "$T/data/nemesis/apps/jmk-autoplay/bin/so-port" <<EOF
#!/bin/sh
case "\$1" in
    apply) cp "$T/scaled.so" "\$4"; exit 0 ;;
    verify) cmp -s "\$4" "$T/scaled.so" && exit 0 || exit 1 ;;
    check) cmp -s "\$3" "$T/scaled.so" && { echo "status=APPLIED"; exit 0; } || exit 1 ;;
esac
exit 1
EOF
    chmod 0755 "$T/data/nemesis/apps/jmk-autoplay/bin/so-port"

    # Stub hud-ask: mode controlled by $T/ask_mode (build | port)
    cat > "$T/data/nemesis/apps/jmk-autoplay/bin/hud-ask" <<EOF
#!/bin/sh
verb=\$1
mode=\$(cat "$T/ask_mode" 2>/dev/null)
case "\$verb" in
    plan)
        if [ "\$mode" = port ]; then
            echo "do=port"
        else
            echo "recipe=carplay-core-frames-ef49c09b"
            echo "want=$PRE_MD5"
            echo "do=build"
        fi
        exit 0 ;;
    port)
        # args: port <set> <mode> <name> <in> <out> ...
        out=\$6
        cp "$T/pre.so" "\$out"
        mkdir -p "$T/data/nemesis/jmk-autoplay-hud/ports/next"
        printf 'in=ef49c09b\nout=%s\nrecipe=carplay-core-frames\n' "$PRE_MD5" > "$T/data/nemesis/jmk-autoplay-hud/ports/next/libCarPlayCore.so"
        echo "do=written"
        exit 0 ;;
esac
exit 0
EOF
    chmod 0755 "$T/data/nemesis/apps/jmk-autoplay/bin/hud-ask"

    # Shims simulating KitKat toolbox: md5 + EXDEV-enforcing mv across directories + toolbox cmp (rejects -s)
    cat > "$WORK/shims.$SH" <<'SHIM'
md5() {
    if [ -x /sbin/md5 ]; then
        printf '%s  %s\n' "$(/sbin/md5 -q "$1")" "$1"
    elif command -v md5sum >/dev/null 2>&1; then
        command md5sum "$1"
    else
        printf '%s  %s\n' "$(command md5 -q "$1")" "$1"
    fi
}
cmp() {
    for a in "$@"; do
        case "$a" in
            -s|--silent|--quiet)
                echo "cmp: invalid option -- s" >&2
                return 1 ;;
        esac
    done
    command cmp "$@"
}
mv() {
    src=$1; dst=$2
    sd=${src%/*}; dd=${dst%/*}
    if [ "${JMK_TEST_FAIL_OUT_MV:-0}" = 1 ] && [ "$dst" = "$JMK_TEST_OUT_PATH" ]; then
        echo "mv: simulated replace failure on $dst" >&2
        return 1
    fi
    if [ "$sd" != "$dd" ]; then
        echo "mv: can't rename '$src' to '$dst': Cross-device link" >&2
        return 1
    fi
    command mv "$src" "$dst"
}
SHIM

    # ---- Case 1: recipes build path with cross-fs EXDEV mv ----
    echo build > "$T/ask_mode"
    OUT1="$T/oem_data/nemesis/livepatch/tmp/t0/step0"
    rm -f "$OUT1" "$OUT1".* "$T/data/nemesis/livepatch-jmk-autoplay-hud.log"
    JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims.$SH" JMK_LPATCH="$T/tools/lpatch" \
        "$SH" "$T/tools/hud-step" recipes libCarPlayCore.so "$T/in.so" "$OUT1" > "$WORK/c1.out" 2>&1
    rc=$?
    got1=$(md5_of "$OUT1" 2>/dev/null || echo missing)
    log1="$T/data/nemesis/livepatch-jmk-autoplay-hud.log"
    left1=$(ls "$T/oem_data/nemesis/livepatch/tmp/t0"/step0.* 2>/dev/null || true)
    if [ "$rc" = 0 ] && [ "$got1" = "$POST_MD5" ] && grep -q "cp-scale: applied carplay-core-scale ($POST_MD5)" "$log1" && ! grep -q "cp-scale: skipped" "$log1" && [ -z "$left1" ]; then
        ok "$SH: case 1 (recipes build across EXDEV fs): scaled OUT applied, logged, no temp leftover"
    else
        fail "$SH: case 1 (recipes build across EXDEV fs)" "rc=$rc got=$got1 want=$POST_MD5 left='$left1' log=$(tail -n 5 "$log1" 2>/dev/null | tr '\n' '|')"
    fi

    # ---- Case 2: so_port path with cross-fs EXDEV mv + candidate record update ----
    echo port > "$T/ask_mode"
    OUT2="$T/oem_data/nemesis/livepatch/tmp/t0/out2"
    CAND="$T/data/nemesis/jmk-autoplay-hud/ports/next/libCarPlayCore.so"
    rm -f "$OUT2" "$OUT2".* "$CAND" "$T/data/nemesis/livepatch-jmk-autoplay-hud.log"
    JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims.$SH" JMK_LPATCH="$T/tools/lpatch" \
        "$SH" "$T/tools/hud-step" recipes libCarPlayCore.so "$T/in.so" "$OUT2" > "$WORK/c2.out" 2>&1
    rc=$?
    got2=$(md5_of "$OUT2" 2>/dev/null || echo missing)
    if [ "$rc" = 0 ] && [ "$got2" = "$POST_MD5" ] && grep -q "^out=$POST_MD5$" "$CAND" && grep -q "cp-scale: updated candidate port record $PRE_MD5 -> $POST_MD5" "$log1"; then
        ok "$SH: case 2 (so_port across EXDEV fs): scaled OUT applied and candidate out= updated"
    else
        fail "$SH: case 2 (so_port across EXDEV fs)" "rc=$rc got=$got2 cand=$(tr '\n' ' ' < "$CAND" 2>/dev/null)"
    fi

    # ---- Case 3: replace failure leaves original OUT & candidate untouched + logs skipped ----
    echo port > "$T/ask_mode"
    OUT3="$T/oem_data/nemesis/livepatch/tmp/t0/out3"
    rm -f "$OUT3" "$OUT3".* "$CAND" "$T/data/nemesis/livepatch-jmk-autoplay-hud.log"
    JMK_HUD_TEST_ROOT="$T" JMK_LR_SHIMS="$WORK/shims.$SH" JMK_LPATCH="$T/tools/lpatch" \
        JMK_TEST_FAIL_OUT_MV=1 JMK_TEST_OUT_PATH="$OUT3" \
        "$SH" "$T/tools/hud-step" recipes libCarPlayCore.so "$T/in.so" "$OUT3" > "$WORK/c3.out" 2>&1
    rc=$?
    got3=$(md5_of "$OUT3" 2>/dev/null || echo missing)
    left3=$(ls "$T/oem_data/nemesis/livepatch/tmp/t0"/out3.* 2>/dev/null || true)
    if [ "$rc" = 0 ] && [ "$got3" = "$PRE_MD5" ] && grep -q "^out=$PRE_MD5$" "$CAND" && grep -q "cp-scale: skipped (" "$log1" && ! grep -q "cp-scale: applied" "$log1" && [ -z "$left3" ]; then
        ok "$SH: case 3 (replace failure): original OUT kept, cand unchanged, skipped logged, temp cleaned"
    else
        fail "$SH: case 3 (replace failure)" "rc=$rc got=$got3 want=$PRE_MD5 left='$left3' cand=$(tr '\n' ' ' < "$CAND" 2>/dev/null) log=$(tail -n 5 "$log1" 2>/dev/null | tr '\n' '|')"
    fi
done

echo "cpscale-crossfs-test: $PASS passed, $FAILN failed"
[ "$FAILN" -eq 0 ]
