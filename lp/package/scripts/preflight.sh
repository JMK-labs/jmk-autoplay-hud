#!/system/bin/sh
# AGPL-3.0 (see LICENSE and NOTICE.md).
FLOOR=2.0.6
R=${JMK_HUD_TEST_ROOT:-}
[ -n "$R" ] || export PATH=/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
[ -z "$JMK_LR_SHIMS" ] || . "$JMK_LR_SHIMS"
NEMESIS_BIN=$R/system/xbin/nemesis
ver=
out=$("$NEMESIS_BIN" pkg-list 2>/dev/null)
_nl='
'
_p='|'
_rem=$out
while [ -n "$_rem" ]; do
    case "$_rem" in *"$_nl"*) _l=${_rem%%"$_nl"*}; _rem=${_rem#*"$_nl"} ;; *) _l=$_rem; _rem= ;; esac
    case "$_l" in
        jmk-autoplay"$_p"*"$_p"*"$_p"*"$_p"*)
            _r=${_l#*"$_p"}; _r=${_r#*"$_p"}; _r=${_r#*"$_p"}; _r=${_r#*"$_p"}
            ver=${_r%%"$_p"*}
            break
            ;;
    esac
done
if [ -z "$ver" ]; then
    for d in "$R/data/nemesis/apps/jmk-autoplay" "$R/data/nemesis/packages/jmk-autoplay"; do
        [ -r "$d/NEMESIS.data" ] || continue
        while IFS= read -r l || [ -n "$l" ]; do case "$l" in package-version=*) ver=${l#package-version=}; break ;; esac; done < "$d/NEMESIS.data"
        [ -z "$ver" ] || break
    done
fi
if [ -z "$ver" ]; then
    echo "Wireless AutoPlay $FLOOR 이상이 먼저 필요합니다 (jmk-autoplay is not installed or its version is not readable)"; exit 1
fi
v=$ver; case "$v" in *[!0-9.]*) v=${v%%[!0-9.]*} ;; esac
oldifs=$IFS; IFS=.; set -- $v; IFS=$oldifs
a=${1:-x}; b=${2:-0}; c=${3:-0}; d=${4:-0}
case "$a$b$c$d" in *[!0-9]*) echo "Wireless AutoPlay $FLOOR 이상이 먼저 필요합니다 (jmk-autoplay version $ver is not readable)"; exit 1 ;; esac
oldifs=$IFS; IFS=.; set -- $FLOOR; IFS=$oldifs
ok_floor=1
for w in "$a:${1:-0}" "$b:${2:-0}" "$c:${3:-0}" "$d:${4:-0}"; do
    h=${w%%:*}; f=${w#*:}
    if [ "$h" -gt "$f" ]; then break; fi
    if [ "$h" -lt "$f" ]; then ok_floor=0; break; fi
done
[ $ok_floor = 1 ] || { echo "Wireless AutoPlay $FLOOR 이상이 먼저 필요합니다 (jmk-autoplay $ver is older than $FLOOR)"; exit 1; }
. ./scripts/lp-gates.sh
refuse() { echo "preflight: refused [$GATE_CAT]${GATE_DETAIL:+ $GATE_DETAIL}"; echo "$GATE_MSG"; exit 1; }
gate_nemesis_version || refuse
gate_lp_status || refuse
gate_other_projection || refuse
legacy_below=
if [ -r ./migrate.meta ]; then while IFS= read -r l || [ -n "$l" ]; do case "$l" in legacy_below=*) legacy_below=${l#legacy_below=} ;; esac; done < ./migrate.meta; fi
is_legacy=0
case "$legacy_below" in
    [0-9]*)
        iv=${JMK_LEGACY_VER:-}; iv=${iv%%[!0-9.]*}
        if [ -n "$iv" ]; then
            oldifs=$IFS; IFS=.; set -- $iv; IFS=$oldifs; x1=${1:-0}; x2=${2:-0}; x3=${3:-0}
            oldifs=$IFS; IFS=.; set -- $legacy_below; IFS=$oldifs; y1=${1:-0}; y2=${2:-0}; y3=${3:-0}
            case "$x1$x2$x3$y1$y2$y3" in *[!0-9]*) ;; *)
                if [ "$x1" -lt "$y1" ] || { [ "$x1" -eq "$y1" ] && { [ "$x2" -lt "$y2" ] || { [ "$x2" -eq "$y2" ] && [ "$x3" -lt "$y3" ]; }; }; }; then is_legacy=1; fi ;;
            esac
        fi ;;
esac
if [ $is_legacy = 1 ]; then GATE_NOTE="legacy HUD $JMK_LEGACY_VER installed: hud-ask is asked by the new preinstall after the restore"
else GATE_NOTE=; gate_hud_unknown "$PWD/tools/hud-step" 1 || refuse; fi
echo "preflight: jmk-autoplay $ver ($FLOOR or newer); ${GATE_NOTE:-gates ok}"; exit 0
