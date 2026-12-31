# AGPL-3.0 (see LICENSE and NOTICE.md).
flag_file() {
    local f=$1 n=$2 l= h= v=
    FV=x
    [ -f "$f" ] && [ -r "$f" ] && [ -s "$f" ] || return 0
    case "$f" in */flags-override) h=1 ;; esac
    while IFS= read -r l; do
        if [ -z "$h" ]; then
            h=${l#"# jmk flags seq="}
            [ "$h" != "$l" ] || return 0
            case "$h" in ''|*[!0-9]*) return 0 ;; esac
            continue
        fi
        case "$l" in
            ''|'#'*) ;;
            =*|*=*=*|*[!a-z0-9_=]*) return 0 ;;
            "$n=0"|"$n=1") [ -n "$v" ] || v=${l#*=} ;;
            *=0|*=1) ;;
            *) return 0 ;;
        esac
    done < "$f"
    [ -n "$h" ] && [ -z "$l" ] || return 0
    FV=$v
}
flag_is_off() {
    local f
    for f in "$R/data/nemesis/jmk-autoplay-hud/flags-override" "$R/data/nemesis/jmk-updates/flags"; do
        [ -e "$f" ] || continue
        flag_file "$f" "$1"
        case "$FV" in x|0) return 0 ;; 1) return 1 ;; esac
    done
    return 1
}
flag_word() {
    local f bad=
    for f in "$R/data/nemesis/jmk-autoplay-hud/flags-override" "$R/data/nemesis/jmk-updates/flags"; do
        [ -e "$f" ] || continue
        flag_file "$f" "$1"
        case "$FV" in x) bad=1 ;; 0|1) FLAG_WORD=$FV; return 0 ;; esac
    done
    FLAG_WORD=${bad:+x}; [ -n "$bad" ] || FLAG_WORD=1
}
