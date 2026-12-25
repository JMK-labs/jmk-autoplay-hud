# jmk-autoplay-hud (AGPL-3.0, see LICENSE and NOTICE.md): the one reader of a switch that ships ON (the rule since 12-23). Sourced by scripts/lp-settings.sh (so by the service, status
# and the install scripts); tools/hud-step can source it the same way as tools/port-report.sh. Needs only $R. Builtins only, each file read once.
#   flag_is_off <name>          0 = off, 1 = on. The test car's own flags-override first, then the menu's flags; the first file that names it decides
#   flag_word <name>            FLAG_WORD = 0 | 1 | x, for a switch where "damaged = off" would do harm (hud_nport): 0 = a good file says 0; 1 = a good file says 1, or nothing is said; x = nothing but a damaged file
# No file, or no line of that name = on. name=0 = off. Any damage = off (flag_is_off), wherever in the file: a path that is no readable plain file, an empty file, the menu's file without its first line
# "# jmk flags seq=<digits>", a line that is not name=0, name=1, a comment or empty (Java's readers pass over an empty line too), a last line without its end (the menu ends every line). Not to be told: a file
# cut exactly between two lines. flags-override is written by hand: no first line asked, the rest is the same. A broken symlink = no file.
flag_file() {   # flag_file <file> <name>: FV = 0 | 1 (the first line of that name), "" (a good file that does not name it), x (damaged)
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
        case "$FV" in x) bad=1 ;; 0|1) FLAG_WORD=$FV; return 0 ;; esac   # a damaged file says nothing: the next one is asked
    done
    FLAG_WORD=${bad:+x}; [ -n "$bad" ] || FLAG_WORD=1
}
