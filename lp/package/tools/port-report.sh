# AGPL-3.0 (see LICENSE and NOTICE.md).
port_app() {
    case "$1" in HKMC_GPM) echo hkmc-gpm ;; HKMC_DiPO) echo hkmc-dipo ;; HKMC_Navi_ExSL) echo hkmc-navi-exsl ;; Iap2ServerApp) echo iap2serverapp ;; PhoneProjection) echo phoneprojection ;; *) echo other ;; esac
}
port_in8() {
    case "$1" in [0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]*) echo "${1%"${1#????????}"}" ;; *) echo none ;; esac
}
port_boot() {
    local up now
    read -r up _ < "${PR_ROOT}/proc/uptime" 2>/dev/null; up=${up%%.*}
    now=$(date +%s 2>/dev/null)
    case "$up$now" in ''|*[!0-9]*) echo "boot=none up=none" ;; *) echo "boot=$((now - up)) up=$up" ;; esac
}
port_send() {
    local box=${PR_ROOT}/data/local/tmp/jmk-map-menu/outbox rep=${PR_ROOT}/data/nemesis/jmk-autoplay-hud.reported d=$3 l tmp
    [ -d "$box" ] || return 0
    case "$2" in ''|*[!a-z0-9-]*) return 0 ;; esac
    if [ -f "$rep" ]; then while IFS= read -r l || [ -n "$l" ]; do [ "$l" = "$1 $2" ] && return 0; done < "$rep"; fi
    case "$d" in *'"'*|*'\'*) d='(detail not printable)' ;; esac
    tmp=$box/.jmk-autoplay-hud-install-$$.tmp
    echo "{\"kind\":\"jmk-report\",\"type\":\"install\",\"app\":\"jmk-autoplay-hud\",\"ver\":\"$1\",\"msg\":\"install: $2\",\"detail\":\"$d\",\"at\":$(date +%s)000}" > "$tmp" 2>/dev/null || { rm -f "$tmp"; return 0; }
    chmod 0644 "$tmp" 2>/dev/null
    mv "$tmp" "$box/jmk-autoplay-hud-install-$2.json" 2>/dev/null && echo "$1 $2" >> "$rep"
    return 0
}
ports_lock() {
    local d=${PR_ROOT}/data/nemesis/jmk-autoplay-hud.ports.lock o m n=0 forced=
    while :; do
        mkdir "$d" 2>/dev/null && { echo $$ > "$d/pid"; return 0; }
        o=; { read -r o < "$d/pid"; } 2>/dev/null
        [ "$o" != $$ ] || return 0
        case "$o" in
            ''|*[!0-9]*) ;;
            *) if ! kill -0 "$o" 2>/dev/null && mkdir "$d/steal.$o" 2>/dev/null; then
                   m=; { read -r m < "$d/pid"; } 2>/dev/null
                   [ "$m" != "$o" ] || { echo $$ > "$d/pid"; rmdir "$d/steal.$o" 2>/dev/null; return 0; }
                   rmdir "$d/steal.$o" 2>/dev/null
               fi ;;
        esac
        n=$((n + 1))
        if [ $n -gt $((10 * ${TICKS:-1})) ]; then
            [ -z "$forced" ] || return 1
            forced=1; n=0; mv "$d" "$d.$$" 2>/dev/null; rm -rf "$d.$$" 2>/dev/null; continue
        fi
        sleep ${TICK:-1}
    done
}
ports_unlock() {
    local d=${PR_ROOT}/data/nemesis/jmk-autoplay-hud.ports.lock o=
    { read -r o < "$d/pid"; } 2>/dev/null
    [ "$o" = $$ ] || return 0
    mv "$d" "$d.$$" 2>/dev/null; rm -rf "$d.$$" 2>/dev/null
    return 0
}
