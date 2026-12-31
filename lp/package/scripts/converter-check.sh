#!/system/bin/sh
# AGPL-3.0 (see LICENSE and NOTICE.md).
here=${0%/*}
case "$here" in /*) ;; *) here=$(pwd)/$here ;; esac
PKG=$here/..
R=${JMK_HUD_TEST_ROOT:-}
[ -n "$R" ] || export PATH=/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
[ -z "$JMK_LR_SHIMS" ] || . "$JMK_LR_SHIMS"
LPATCH=${JMK_LPATCH:-$PKG/tools/lpatch}
RECIPE=$PKG/files/carplay-utils-converter.recipe
LIB=$R/system/lib/libCarPlayUtils.so
ADDED=$R/data/nemesis/jmk-autoplay-hud/added
state=ERROR
if [ ! -f "$LIB" ]; then
    state=MISSING
elif [ -f "$RECIPE" ]; then
    chmod 0755 "$LPATCH" 2>/dev/null
    out=$("$LPATCH" check "$RECIPE" "$LIB" 2>&1)
    set -f
    for w in $out; do case "$w" in status=*) state=${w#status=} ;; esac; done
    set +f
fi
added=
if [ -f "$ADDED" ] && [ -e "$R/system/lib/libev6aac.so" ]; then
    while read -r f s _ || [ -n "$f" ]; do [ "$f" = libev6aac.so ] && added=" added=1"; done < "$ADDED"
fi
case "$state" in
    PATCHABLE|APPLIED) echo "converter=needed state=$state$added"; exit 11 ;;
    NATIVE|MISMATCH|MISSING)
        if [ -n "$added" ]; then echo "converter=needed state=$state$added"; exit 11; fi
        echo "converter=native state=$state"; exit 0 ;;
    *) echo "converter=unknown state=$state$added"; exit 70 ;;
esac
