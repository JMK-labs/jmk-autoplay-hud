# jmk-autoplay-hud (AGPL-3.0): the porter path's reports (PROCESS-FLOWS 6t), sourced by tools/hud-step and scripts/lp-status.sh. The shape is the one the server's field watch reads
# (AutoPlay's ops/PortWatch, §5k): app jmk-autoplay-hud, type install, msg "install: port-<app>-<rc|mounted|off-mounted>-<in8>", detail
# "app=<App> pack=<pack> rc=<…> in=<md5|none> out=<md5|-> set=<hNN> mode=odex sw=<…> [why=<text>]" (+ " boot=<epoch s> up=<s>" for mounted / off-mounted), once per package version and key.
# The tool shell has only builtins, read, case, grep, cmp, md5, cp, dd, ps, kill, sleep, date: no tr / sed / cut.
port_app() {   # the app name lower-cased, other characters "-"
    case "$1" in HKMC_GPM) echo hkmc-gpm ;; HKMC_DiPO) echo hkmc-dipo ;; HKMC_Navi_ExSL) echo hkmc-navi-exsl ;; Iap2ServerApp) echo iap2serverapp ;; PhoneProjection) echo phoneprojection ;; *) echo other ;; esac
}
port_in8() {   # the first 8 hex of an md5, or none
    case "$1" in [0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]*) echo "${1%"${1#????????}"}" ;; *) echo none ;; esac
}
port_boot() {   # "boot=<epoch s of this boot> up=<uptime s>": the clock minus /proc/uptime
    local up now
    read -r up _ < "${PR_ROOT}/proc/uptime" 2>/dev/null; up=${up%%.*}
    now=$(date +%s 2>/dev/null)
    case "$up$now" in ''|*[!0-9]*) echo "boot=none up=none" ;; *) echo "boot=$((now - up)) up=$up" ;; esac
}
# port_send <version> <key> <detail>: through the menu's outbox (it sends when online; it adds the car id), once per version and key (the add-on's .reported list, as lp-common.sh report())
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
# ports_lock / ports_unlock (0.8.5, audit D M1): around every read-change-write of /data/nemesis/jmk-autoplay-hud.ports. NEMESIS 1.17.4 runs up to three steps at once: two that ended
# together each wrote the file from what they had read, and one app's line was gone. The lock is a folder (mkdir says yes to one) with its owner's pid; it goes by one rename. An owner that is
# dead (NEMESIS kills the other steps when one refuses): taken over by one, the maker of steal.<that pid> in it. Not to be had in 10 s: removed, tried once more, then without it (as before 0.8.5).
ports_lock() {
    local d=${PR_ROOT}/data/nemesis/jmk-autoplay-hud.ports.lock o m n=0 forced=
    while :; do
        mkdir "$d" 2>/dev/null && { echo $$ > "$d/pid"; return 0; }
        o=; { read -r o < "$d/pid"; } 2>/dev/null
        [ "$o" != $$ ] || return 0   # ours: a signal came while we held it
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
