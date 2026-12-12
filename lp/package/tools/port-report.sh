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
