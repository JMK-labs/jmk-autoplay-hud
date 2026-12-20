port_line() {   # port_line <App>: that app's ports line in PL (empty: none)
    local l
    PL=
    [ -f "$PORTS" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do set -- $l; [ "$1" = "$PA" ] && { PL=$l; return 0; }; done < "$PORTS"
    return 1
}
port_detail() {   # the report detail of the line in PL (RCW = the rc word, SW = the switch word), with the boot words
    local pv=
    set -- $PL
    [ $# -ge 10 ] && { shift 9; pv=" $*"; set -- $PL; }   # 0.6.2: the mode word and the provenance hud-step wrote (fam= ctx= key= fw= eng= deps=)
    [ -n "$pv" ] || pv=" odex"
    echo "app=$1 pack=$3 rc=$RCW in=$6 out=$7 set=$8 mode=${pv# } sw=$SW $(port_boot)"
}
port_mounted() {
    local l t=$PORTS.$$ b hit= x
    port_line || return 0
    set -- $PL
    [ "$2" = 0 ] && [ "$5" = - ] || return 0
    b=$(port_boot); b=${b%% *}; b=${b#boot=}
    : > "$t" 2>/dev/null || return 0
    while IFS= read -r l || [ -n "$l" ]; do set -- $l; if [ "$1" = "$PA" ]; then x="$1 $2 $3 $4 $b $6 $7 $8 ${9:--}"; [ $# -ge 10 ] && { shift 9; x="$x $*"; }; echo "$x" >> "$t"; else echo "$l" >> "$t"; fi; done < "$PORTS"
    mv "$t" "$PORTS"
    set -- $PL
    log "porter path: $PA is mounted for the first time (pack $3, ported at $4, this boot $b)"
    [ $PR_OK = 1 ] && RCW=mounted SW=on && port_send "$VER" "port-$(port_app "$PA")-mounted-$(port_in8 "$6")" "$(port_detail)"
    return 0
}
# ports_check (at boot, after stale): hud-ask ports (5k) says 13 when a port is mounted while the server's switch says off: an app of ours among the names gets one
# "install: port-<app>-off-mounted-<in8>" report; then LivePatch rebuilds this package once per boot ("nemesis livepatch repair <id>": the steps run again, the switched-off port passes, 10)
