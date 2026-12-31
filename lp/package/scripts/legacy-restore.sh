#!/system/bin/sh
# AGPL-3.0 (see LICENSE and NOTICE.md).
here=${0%/*}
case "$here" in /*) ;; *) here=$(pwd)/$here ;; esac
MODE=restore
case "$1" in --check) MODE=check ;; --verify) MODE=verify ;; --want) MODE=want ;; "") ;; *) echo "legacy-restore: unknown argument $1"; exit 70 ;; esac

ID=jmk-autoplay-hud
R=${JMK_HUD_TEST_ROOT:-}
[ -n "$R" ] || export PATH=/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
[ -z "$JMK_LR_SHIMS" ] || . "$JMK_LR_SHIMS"
STORE=$R/data/nemesis/$ID
STOCK_LIST=$STORE/stock
APPLIED=$STORE/applied
ADDED=$STORE/added
HOLD_FILE=$STORE/stopped
LEFT_FILE=$STORE/restore-left
FP_FILE=$STORE/fingerprint
MADE=$R/data/nemesis/$ID.made
ARCHIVE=$R/data/nemesis/backups/$ID.stock
BACKUP=$R/data/nemesis/backups/$ID
LOG=$R/data/nemesis/$ID.log
KNOWN=$here/../tools/legacy-known
OLD_JAR=$R/data/nemesis/apps/$ID/tools/codesum.jar
APP_DIR=$R/system/app
LIB_DIR=$R/system/lib
NEMESIS_BIN=$R/system/xbin/nemesis
HOLD_PKGS="com.google.android.projection.sink com.daudio.app.dipo com.tcc.iap2server com.mnsoft.navi com.daudio.app.phoneprojection"
[ -z "$R" ] || KNOWN=${JMK_LR_KNOWN:-$KNOWN}
WORK=$R/data/local/tmp/$ID.restore.$$
TOOLS=$here/../tools
[ -z "$R" ] || TOOLS=${JMK_LR_TOOLS:-$TOOLS}
LPATCH=$TOOLS/lpatch
[ -z "$R" ] || LPATCH=${JMK_LPATCH:-$LPATCH}
LCODES=$TOOLS/legacy-codes
LTABLE=$TOOLS/legacy-table
RECIPES=$TOOLS/recipes
CONV_RECIPE=$here/../files/carplay-utils-converter.recipe
CONV_SUM=badc26bd4c40a1c3e543b733a8ec5028
APPS="HKMC_GPM HKMC_DiPO Iap2ServerApp HKMC_Navi_ExSL PhoneProjection"
LIBS="libautoreceiver_infobank.so libCarPlayCore.so libCarPlayAudio.so libCarPlayUtils.so libev6aac.so"
trap 'rm -rf "$WORK" 2>/dev/null' 0
[ "$MODE" != restore ] || { trap 'rc=$?; trap "" PIPE; release_apps; rm -rf "$WORK" 2>/dev/null; exit $rc' 0; trap 'exit 70' HUP INT TERM PIPE; }

log() { echo "$1"; mkdir -p "${LOG%/*}" 2>/dev/null; echo "$(date) legacy-restore: $1" >> "$LOG" 2>/dev/null; true; }
say() { echo "$1"; echo "$(date) legacy-restore: $1" >> "$LOG" 2>/dev/null; true; }
md5of() { set -- $(md5 "$1" 2>/dev/null); echo "$1"; }
live_of() { case "$1" in *.so) echo "$LIB_DIR/$1" ;; *) echo "$APP_DIR/$1" ;; esac; }
has_line() {
    local l
    [ -f "$2" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do [ "$l" = "$1" ] && return 0; done < "$2"
    return 1
}
lookup() {
    local f s
    [ -f "$1" ] || return 1
    while read -r f s _ || [ -n "$f" ]; do [ "$f" = "$2" ] && [ -n "$s" ] && { echo "$s"; return 0; }; done < "$1"
    return 1
}
in_list() { has_line "$2 $3" "$1"; }

WANTED=$R/data/nemesis/$ID.wanted
WANT_S=518400
zip_ver() {
    local l v=
    [ -z "$R" ] || [ -z "$JMK_LR_VER" ] || { echo "$JMK_LR_VER"; return 0; }
    [ -f "$here/../NEMESIS.data" ] || return 1
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in package-version=*) v=${l#package-version=} ;; esac; done < "$here/../NEMESIS.data"
    [ -n "$v" ] && echo "$v"
}
stock_wanted() {
    local box own=$R/data/nemesis/$ID/outbox now last= ver fp files= f tmp detail ok=
    mkdir -p "$own" 2>/dev/null; chmod 0755 "$own" 2>/dev/null
    ver=$(zip_ver) || { say "stock-wanted: version not readable, not reported"; return 0; }
    case "$ver" in ''|*[!0-9.]*) say "stock-wanted: version '$ver' not reported"; return 0 ;; esac
    now=$(date +%s)
    [ -f "$WANTED" ] && read -r last < "$WANTED"
    case "$last" in ''|*[!0-9]*) last= ;; esac
    if [ -n "$last" ] && [ $((now - last)) -lt $WANT_S ]; then say "stock-wanted: reported $(((now - last) / 3600)) h ago, again after 144 h"; return 0; fi
    local live= m
    for f in "$@"; do files="$files${files:+,}$f"; m=$(md5of "$(live_of "$f")"); live="$live${live:+,}$f:${m%"${m#????????}"}"; [ -n "$m" ] || live="${live}missing"; done
    fp=$(getprop ro.build.fingerprint)
    detail="fp=$fp files=$files live=$live"
    case "$detail" in *'"'*|*'\'*) detail='(detail not printable)' ;; esac
    for box in "$own" "$R/data/local/tmp/jmk-map-menu/outbox"; do
        [ -d "$box" ] || continue
        tmp=$box/.$ID-install-stock-wanted-$$.tmp
        echo "{\"kind\":\"jmk-report\",\"type\":\"install\",\"app\":\"$ID\",\"ver\":\"$ver\",\"msg\":\"install: stock-wanted\",\"detail\":\"$detail\",\"at\":${now}000}" > "$tmp" 2>/dev/null || { rm -f "$tmp"; continue; }
        chmod 0644 "$tmp"
        mv "$tmp" "$box/$ID-install-stock-wanted.json" 2>/dev/null && ok=1 || rm -f "$tmp"
    done
    [ -n "$ok" ] || { say "stock-wanted: no outbox could be written, not reported"; return 0; }
    mkdir -p "${WANTED%/*}" 2>/dev/null; echo "$now" > "$WANTED"
    say "stock-wanted: reported ($files)"
}

candidates() {
    local l f s a out=" "
    for a in $APPS; do out="$out$a.apk $a.odex "; done
    for f in $LIBS; do out="$out$f "; done
    for l in "$STOCK_LIST" "$APPLIED" "$ADDED" "$MADE"; do
        [ -f "$l" ] || continue
        while read -r f s _ || [ -n "$f" ]; do
            [ -n "$f" ] || continue
            case "$f" in \#*) continue ;; esac
            case "$out" in *" $f "*) ;; *) out="$out$f " ;; esac
        done < "$l"
    done
    echo $out
}
fp_now() { getprop ro.build.fingerprint; }
fw_changed() { [ -f "$FP_FILE" ] && [ "$(cat "$FP_FILE" 2>/dev/null)" != "$(fp_now)" ]; }
stock_md5() {
    local f s p want=
    lookup "$STOCK_LIST" "$1" && return 0
    [ -f "$ARCHIVE/index" ] || return 1
    while read -r f s p || [ -n "$f" ]; do [ "$f" = "$1" ] && [ "$p" = "$(fp_now)" ] && want=$s; done < "$ARCHIVE/index"
    [ -n "$want" ] && [ "$(md5of "$ARCHIVE/$1.$want")" = "$want" ] && { echo "$want"; return 0; }
    return 1
}
stock_copy() {
    [ "$(md5of "$BACKUP/$1")" = "$2" ] && { echo "$BACKUP/$1"; return 0; }
    [ "$(md5of "$ARCHIVE/$1.$2")" = "$2" ] && { echo "$ARCHIVE/$1.$2"; return 0; }
    return 1
}
apk_dex() {
    local pid n out= f
    local jar=$TOOLS/codesum.jar
    [ -f "$jar" ] || jar=$OLD_JAR
    [ -f "$jar" ] || return 1
    mkdir -p "$WORK" 2>/dev/null
    f=$WORK/codesum.out; rm -f "$f"
    CLASSPATH=$jar app_process /system/bin jmkhud.CodeSum apkdex "$1" > "$f" 2>/dev/null &
    pid=$!; n=0
    while kill -0 "$pid" 2>/dev/null && [ $n -lt 20 ]; do sleep 1; n=$((n + 1)); done
    kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
    [ -f "$f" ] && read -r out < "$f"
    rm -f "$f"
    out=${out#dex=}
    [ -n "$out" ] && [ "$out" != none ] && echo "$out"
}
ours_file() {
    local f=$1 g=$2 apk a d
    case "$f" in
        *.odex)
            [ -n "$g" ] && in_list "$MADE" "$f" "$g" && return 0
            fw_changed && return 1
            apk=${f%.odex}.apk
            a=$(md5of "$(live_of "$apk")")
            [ -n "$a" ] || return 1
            in_list "$APPLIED" "$apk" "$a" && return 0
            in_list "$MADE" "$apk" "$a" && return 0
            in_list "$KNOWN" "$apk" "$a" && return 0
            ours_apk_dex "$apk" && return 0
            [ -f "$FP_FILE" ] && [ "$a" = "$(lookup "$STOCK_LIST" "$apk")" ] ;;
        *)  [ -n "$g" ] || return 1
            in_list "$APPLIED" "$f" "$g" && return 0
            in_list "$MADE" "$f" "$g" && return 0
            in_list "$KNOWN" "$f" "$g" && return 0
            ours_apk_dex "$f" ;;
    esac
}
ours_apk_dex() {
    local base d
    case "$1" in *.apk) ;; *) return 1 ;; esac
    base=${1%.apk}
    grep -q "^$base\.dex " "$KNOWN" 2>/dev/null || return 1
    d=$(apk_dex "$(live_of "$1")") || return 1
    has_line "$base.dex $d" "$KNOWN"
}

lp_state() {
    local out w st=ERROR
    [ -f "$LPATCH" ] && [ -f "$1" ] && [ -f "$2" ] || { echo ERROR; return 0; }
    chmod 0755 "$LPATCH" 2>/dev/null
    out=$("$LPATCH" check "$1" "$2" 2>&1)
    set -f; for w in $out; do case "$w" in status=*) st=${w#status=} ;; esac; done; set +f
    echo "$st"
}
cs_run() {
    local jar=$TOOLS/codesum.jar pid n out= f t
    [ -f "$jar" ] || return 0
    mkdir -p "$WORK/var/dalvik-cache" 2>/dev/null
    for t in 1 2; do
        rm -f "$WORK/cs.out"
        if [ $t = 2 ]; then ANDROID_DATA=$WORK/var; export ANDROID_DATA; fi
        CLASSPATH=$jar app_process /system/bin jmkhud.CodeSum "$@" > "$WORK/cs.out" 2>/dev/null &
        pid=$!; n=0
        while kill -0 "$pid" 2>/dev/null && [ $n -lt 20 ]; do sleep 1; n=$((n + 1)); done
        kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
        out=; [ -f "$WORK/cs.out" ] && read -r out < "$WORK/cs.out"
        [ -n "$out" ] && break
    done
    echo "$out"
}
dex_md5() {
    local out
    rm -f "$WORK/x.dex"
    out=$(cs_run extract "$1" "$WORK/x.dex")
    case "$out" in code=?*) [ "$out" != code=none ] && [ -s "$WORK/x.dex" ] && { echo "${out#code=}"; return 0; } ;; esac
    return 1
}
LIVECODES=
live_code() {
    local a files= w
    if [ -z "$LIVECODES" ]; then
        for a in $APPS; do [ -f "$APP_DIR/$a.odex" ] && files="$files $APP_DIR/$a.odex"; done
        mkdir -p "$WORK" 2>/dev/null
        LIVECODES=" $([ -n "$files" ] && cs_run $files) "
    fi
    for w in $LIVECODES; do case "$w" in "$1.code="*) w=${w#*=}; [ "$w" != none ] && echo "$w"; return 0 ;; esac; done
    return 1
}
ours_code() {
    [ -n "$2" ] || return 1
    has_line "$1 $2" "$LCODES" && return 0
    mf_hit app "$1" 6 "$2"
}
mf_hit() {
    local k n c w
    [ -f "$LTABLE" ] || return 1
    while read -r k n c w || [ -n "$k" ]; do
        case "$k" in ''|'#'*) continue ;; esac
        [ "$k" = "$1" ] && [ "$n" = "$2" ] || continue
        if [ "$3" = 4 ]; then [ "$c" = "$4" ] && return 0; else [ "$w" = "$4" ] && return 0; fi
    done < "$LTABLE"
    return 1
}
recipes_of() {
    local r k v rest
    for r in "$RECIPES"/*.recipe "$CONV_RECIPE"; do
        [ -f "$r" ] || continue
        while read -r k v rest || [ -n "$k" ]; do
            if [ "$k" = file ]; then [ "${v##*/}" = "$1" ] && echo "$r"; break; fi
        done < "$r"
    done
}
derived_state() {
    local f=$1 live=$2 g=$3 m r st applied= fine=
    [ -n "$g" ] || { echo NONE; return 0; }
    case "$f" in
        *.apk)
            in_list "$KNOWN" "$f" "$g" && { echo OURS; return 0; }
            grep -q "classes.dex" "$live" 2>/dev/null && { echo OURS; return 0; }
            echo STOCK ;;
        *.odex)
            m=$(live_code "${f%.odex}") || { echo UNKNOWN; return 0; }
            if mf_hit app "${f%.odex}" 4 "$m"; then echo STOCK
            elif ours_code "${f%.odex}" "$m" || has_line "${f%.odex}.dex $m" "$KNOWN"; then echo OURS
            else echo UNKNOWN; fi ;;
        libev6aac.so) if [ "$g" = "$CONV_SUM" ]; then echo OURS; else echo UNKNOWN; fi ;;
        *.so)
            in_list "$KNOWN" "$f" "$g" && { echo OURS; return 0; }
            mf_hit file "$f" 6 "$g" && { echo OURS; return 0; }
            mf_hit file "$f" 4 "$g" && { echo STOCK; return 0; }
            for r in $(recipes_of "$f"); do
                st=$(lp_state "$r" "$live")
                case "$st" in APPLIED) applied=1 ;; PATCHABLE|NATIVE) fine=1 ;; esac
            done
            if [ -n "$applied" ]; then echo OURS; elif [ -n "$fine" ]; then echo STOCK; else echo UNKNOWN; fi ;;
        *) echo UNKNOWN ;;
    esac
}
lt_pair() {
    local k n c w
    [ -f "$LTABLE" ] || return 1
    while read -r k n c w || [ -n "$k" ]; do
        [ "$k" = "$1" ] && [ "$n" = "$2" ] && [ "$c" = "$3" ] && [ "$w" = "$4" ] && return 0
    done < "$LTABLE"
    return 1
}
accept_stock() {
    local f=$1 c=$2 m=$3 live=$4 g=$5 cm lm r y
    case "$f" in
        *.apk) grep -q "classes.dex" "$c" 2>/dev/null && return 1; return 0 ;;
        *.odex)
            fw_changed && [ ! -f "$ARCHIVE/index" ] && return 1
            case "$c" in "$ARCHIVE"/*) has_line "$f $m $(fp_now)" "$ARCHIVE/index" || return 1 ;; esac
            cm=$(dex_md5 "$c") || return 1; lm=$(live_code "${f%.odex}") || return 1
            lt_pair app "${f%.odex}" "$cm" "$lm" && return 0
            case "$c" in "$ARCHIVE"/*) ours_code "${f%.odex}" "$lm" && ! ours_code "${f%.odex}" "$cm" && { echo "$(date) legacy-restore: copy $c taken for $f: the live code $lm is ours, the copy's code $cm is not, indexed for this firmware" >> "$LOG" 2>/dev/null; return 0; } ;; esac
            return 1 ;;
        libev6aac.so) return 1 ;;
        *.so)
            mkdir -p "$WORK" 2>/dev/null; y=$WORK/y.so
            lt_pair file "$f" "$m" "$g" && return 0
            for r in $(recipes_of "$f"); do
                [ "$(lp_state "$r" "$c")" = PATCHABLE ] || continue
                rm -f "$y"; "$LPATCH" apply "$r" "$c" "$y" >/dev/null 2>&1 && [ "$(md5of "$y")" = "$g" ] && return 0
            done
            return 1 ;;
    esac
    return 1
}
derive_stock() {
    local f=$1 live=$2 g=$3 c m
    for c in "$BACKUP/$f" "$ARCHIVE/$f".*; do
        [ -f "$c" ] || continue
        m=$(md5of "$c"); [ -n "$m" ] || continue
        case "$c" in "$ARCHIVE"/*) [ "${c##*.}" = "$m" ] || continue ;; esac
        if accept_stock "$f" "$c" "$m" "$live" "$g"; then echo "$m@$c"; return 0; fi
    done
    return 1
}
DERIVED=" "
derived_get() { local w; for w in $DERIVED; do case "$w" in "$1@"*) echo "${w#*@}"; return 0 ;; esac; done; return 1; }

TODO=; BAD=; N_OK=0; N_FOREIGN=0
judge() {
    local f live g s ds dv isours apks= odex= libs= added= kind
    TODO=; BAD=; N_OK=0; N_FOREIGN=0; DERIVED=" "; LIVECODES=
    for f in $(candidates); do
        live=$(live_of "$f"); g=$(md5of "$live")
        if [ -f "$ADDED" ] && lookup "$ADDED" "$f" >/dev/null; then
            if [ -z "$g" ]; then echo "stock-ok $f (not there)"; N_OK=$((N_OK + 1))
            elif [ "$g" = "$(lookup "$ADDED" "$f")" ]; then echo "ours $f $g (added by the legacy HUD, will be removed)"; added="$added $f"
            else echo "foreign $f $g (not the file the legacy HUD added)"; N_FOREIGN=$((N_FOREIGN + 1)); fi
            continue
        fi
        if [ "$f" = libev6aac.so ]; then
            if [ "$g" = "$CONV_SUM" ]; then echo "ours $f $g (the converter the legacy HUD added, no record: will be removed)"; added="$added $f"
            elif [ -n "$g" ]; then echo "foreign $f $g (not the converter the legacy HUD added)"; N_FOREIGN=$((N_FOREIGN + 1)); fi
            continue
        fi
        s=$(stock_md5 "$f")
        ds=$(derived_state "$f" "$live" "$g")
        [ -n "$g" ] || [ -n "$s" ] || continue
        if [ -n "$s" ] && [ "$g" = "$s" ]; then echo "stock-ok $f $g"; N_OK=$((N_OK + 1)); continue; fi
        isours=
        if [ -z "$g" ]; then isours=1; elif ours_file "$f" "$g" || [ "$ds" = OURS ]; then isours=1; fi
        if [ -n "$isours" ]; then
            if [ -n "$s" ] && lookup "$STOCK_LIST" "$f" >/dev/null && stock_copy "$f" "$s" >/dev/null; then
                echo "ours $f ${g:-missing} (stock $s: copy kept, will be put back)"
            elif dv=$(derive_stock "$f" "$live" "$g") && [ -n "$dv" ]; then
                DERIVED="$DERIVED$f@$dv "
                echo "ours $f ${g:-missing} (stock ${dv%%@*}: copy ${dv#*@} proved by our own data, will be put back)"
            else
                echo "not-stock $f ${g:-missing} (ours, judged by $ds${s:+, recorded stock $s}: no stock copy in the records, the backup or the archive gives this file with our recipe or delta)"
                BAD="$BAD $f"; continue
            fi
            case "$f" in *.apk) apks="$apks $f" ;; *.odex) odex="$odex $f" ;; *) libs="$libs $f" ;; esac
        elif [ -n "$s" ] && [ -f "$STOCK_LIST" ] && lookup "$STOCK_LIST" "$f" >/dev/null && ! fw_changed; then
            echo "not-stock $f $g (recorded as patched by us, but not stock $s and not a result we know)"; BAD="$BAD $f"
        elif [ "$ds" = STOCK ] && [ -z "$s" ]; then
            echo "stock-ok $f $g (no record: judged by the code / profile state)"; N_OK=$((N_OK + 1))
        else
            echo "foreign $f $g (${s:+not stock $s, }not ours: a firmware update or another tool wrote it; left alone)"; N_FOREIGN=$((N_FOREIGN + 1))
        fi
    done
    TODO="$apks$odex$libs$added"
}

system_rw() {
    local dev mnt fs opts rest
    [ -r "$R/proc/mounts" ] || return 1
    while read -r dev mnt fs opts rest; do
        [ "$mnt" = /system ] || continue
        case ",$opts," in *,rw,*) return 0 ;; esac
        return 1
    done < "$R/proc/mounts"
    return 1
}
system_writable() {
    system_rw && return 0
    say "/system is read-only: asking NEMESIS for read-write"
    "$NEMESIS_BIN" remount rw >/dev/null 2>&1
    system_rw
}
put_file() {
    local tmp=$2.jmkhud
    rm -f "$tmp" 2>/dev/null
    cp "$1" "$tmp" 2>/dev/null || { rm -f "$tmp" 2>/dev/null; return 1; }
    cmp "$1" "$tmp" >/dev/null 2>&1 || { rm -f "$tmp" 2>/dev/null; return 1; }
    chmod 0644 "$tmp" 2>/dev/null
    chown 0.0 "$tmp" 2>/dev/null
    mv "$tmp" "$2" 2>/dev/null || { rm -f "$tmp" 2>/dev/null; return 1; }
    [ -x "$R/system/bin/restorecon" ] && restorecon "$2" 2>/dev/null
    cmp "$1" "$2" >/dev/null 2>&1
}
pkg_of_file() {
    case "$1" in
        HKMC_GPM.apk|HKMC_GPM.odex|libautoreceiver_infobank.so) echo com.google.android.projection.sink ;;
        HKMC_DiPO.apk|HKMC_DiPO.odex|libCarPlay*.so|libev6aac.so) echo com.daudio.app.dipo ;;
        Iap2ServerApp.apk|Iap2ServerApp.odex) echo com.tcc.iap2server ;;
        HKMC_Navi_ExSL.apk|HKMC_Navi_ExSL.odex) echo com.mnsoft.navi ;;
        PhoneProjection.apk|PhoneProjection.odex) echo com.daudio.app.phoneprojection ;;
        *) return 1 ;;
    esac
}
android_up() { [ "$(getprop sys.boot_completed)" = 1 ]; }
pkg_enabled() {
    local l
    for l in $(pm list packages -e "$1" </dev/null 2>/dev/null); do [ "$l" = "package:$1" ] && return 0; done
    return 1
}
hold_apps() {
    local p f fl unknown= want=
    android_up || { say "no app stopped: Android is not up"; return 0; }
    for f in "$@"; do pkg_of_file "$f" >/dev/null || unknown="$unknown $f"; done
    [ -z "$unknown" ] || say "no known owner app for:$unknown - every app is stopped"
    for p in $HOLD_PKGS; do
        fl=
        if [ -n "$unknown" ]; then fl=" (owner of a file not known)"; else
            for f in "$@"; do [ "$(pkg_of_file "$f")" = "$p" ] && fl="$fl $f"; done
            [ -n "$fl" ] && fl=" ($fl changes)"
        fi
        if [ -z "$fl" ]; then say "not held $p (unchanged)"; continue; fi
        if has_line "$p" "$HOLD_FILE"; then say "held $p$fl: stopped by an earlier step, stays"; continue; fi
        pkg_enabled "$p" || { say "not held $p (absent, or disabled by the owner)"; continue; }
        want="$want $p"; say "to hold $p$fl"
    done
    [ -n "$want" ] || return 0
    mkdir -p "${HOLD_FILE%/*}" 2>/dev/null
    : >> "$HOLD_FILE" 2>/dev/null || { say "WARNING: cannot record the stopped apps: no app is stopped"; return 0; }
    for p in $want; do has_line "$p" "$HOLD_FILE" || echo "$p" >> "$HOLD_FILE"; done
    sync
    say "hold list written:$want"
    for p in $want; do
        if pm disable "$p" </dev/null >/dev/null 2>&1; then say "held $p: stopped for the file swap"; else say "WARNING: could not stop $p"; fi
    done
}
release_apps() {
    local p list left=
    [ -f "$HOLD_FILE" ] || return 0
    android_up || { say "apps stopped by an earlier run stay stopped until Android is up"; return 0; }
    list=$(cat "$HOLD_FILE" 2>/dev/null)
    for p in $list; do
        if pm enable "$p" </dev/null >/dev/null 2>&1; then say "started $p again"; else left="$left $p"; say "WARNING: could not start $p again (pm enable $p)"; FAILED="$FAILED enable:$p"; fi
    done
    if [ -z "$left" ]; then rm -f "$HOLD_FILE"; else for p in $left; do echo "$p"; done > "$HOLD_FILE"; fi
    return 0
}
wipe_dalvik() {
    local d n e
    for d in "$R/data/dalvik-cache" "$R/data/dalvik-cache/arm" "$R/cache/dalvik-cache"; do
        [ -d "$d" ] || continue
        for n in $1; do
            for e in "$d"/*"@$n.apk@"*; do [ -e "$e" ] && rm -f "$e" 2>/dev/null; done
        done
    done
    return 0
}

fsize() {
    local w prev=
    set -f
    for w in $(ls -ld "$1" 2>/dev/null); do
        case "$w" in
            [0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]|Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) set +f; echo "$prev"; return 0 ;;
        esac
        prev=$w
    done
    set +f
    return 1
}
size_bytes() {
    local x=$1 u= whole frac= mult=1 d
    case "$x" in *[KkMmGg]) u=${x#"${x%?}"}; x=${x%?} ;; esac
    whole=${x%%.*}; case "$x" in *.*) frac=${x#*.}; frac=${frac%"${frac#?}"} ;; esac
    case "$whole" in ''|*[!0-9]*) return 1 ;; esac
    case "$frac" in *[!0-9]*) return 1 ;; esac
    case "$u" in K|k) mult=1024 ;; M|m) mult=1048576 ;; G|g) mult=1073741824 ;; esac
    d=${frac:-0}
    echo $((whole * mult + d * mult / 10))
}
sys_free() {
    local l w prev= hdr= out _rem _nl='
'
    out=$(df "$R/system" 2>/dev/null)
    _rem=$out
    while [ -n "$_rem" ]; do
        case "$_rem" in *"$_nl"*) l=${_rem%%"$_nl"*}; _rem=${_rem#*"$_nl"} ;; *) l=$_rem; _rem= ;; esac
        case "$l" in
            *available*) prev=; for w in $l; do case "$w" in available|available,) size_bytes "$prev"; return $? ;; esac; prev=$w; done ;;
        esac
    done
    _rem=$out
    while [ -n "$_rem" ]; do
        case "$_rem" in *"$_nl"*) l=${_rem%%"$_nl"*}; _rem=${_rem#*"$_nl"} ;; *) l=$_rem; _rem= ;; esac
        if [ -n "$hdr" ]; then set -f; set -- $l; set +f; [ -n "$4" ] || return 1; size_bytes "$4"; return $?; fi
        case "$l" in *Filesystem*Free*) hdr=1 ;; esac
    done
    return 1
}

if [ "$MODE" = restore ] && [ -f "$HOLD_FILE" ]; then say "apps left stopped by an earlier run: starting them again"; release_apps; fi
judge
if [ "$MODE" = want ]; then
    n=0; fp=$(getprop ro.build.fingerprint)
    for f in $BAD; do m=$(md5of "$(live_of "$f")"); echo "want $f $fp ${m:-missing}"; n=$((n + 1)); done
    echo "legacy-restore: want $n"
    exit 0
fi
if [ "$MODE" != restore ]; then
    if [ -z "$TODO" ] && [ -z "$BAD" ]; then echo "legacy-restore: stock (${N_OK} stock, ${N_FOREIGN} foreign)"; exit 0; fi
    echo "legacy-restore: not stock: to put back:${TODO:- none}; cannot:${BAD:- none}"
    exit 1
fi
if [ -z "$TODO" ] && [ -z "$BAD" ]; then
    echo "legacy-restore: nothing to do (${N_OK} stock, ${N_FOREIGN} foreign)"
    rm -f "$WANTED" 2>/dev/null
    exit 10
fi
FAILED=
if [ -n "$BAD" ]; then
    say "FAIL: not put back:$BAD - no stock copy proves out (the backup is missing or damaged): the runner refuses this car"
    stock_wanted $BAD
    echo "legacy-restore: 순정 파일의 백업이 없거나 손상돼 예전 HUD를 되돌릴 수 없습니다. 아무것도 바꾸지 않았고 예전 HUD는 그대로입니다. 설정 › 업데이트의 '기록 보내기'를 눌러 알려 주세요."
    exit 21
fi
if android_up; then
    if [ -n "$JMK_LR_SHIMS" ]; then PARK_OUT="park=fake"; PARK_RC=${JMK_PARK_RC:-0}
    else MAPD=$R/data/nemesis/apps/jmk-map-menu
        PARK_OUT=$(ANDROID_DATA=$MAPD/var CLASSPATH=$MAPD/bin/mapmenu.dex /system/bin/app_process /system/bin jmkmap.Ops park 2>/dev/null </dev/null); PARK_RC=$?; fi
    say "park: ${PARK_OUT:-no answer} (exit $PARK_RC)"
    if [ "$PARK_RC" != 0 ]; then
        echo "legacy-restore: 차가 P단이 아니어서 예전 HUD를 되돌리지 않았습니다. 아무것도 바꾸지 않았습니다. P단에서 다시 설치해 주세요."
        exit 22
    fi
fi
system_writable || { echo "legacy-restore: failed: /system is read-only and NEMESIS could not make it writable"; exit 70; }
need=0
for f in $TODO; do
    case "$f" in libev6aac.so) continue ;; esac
    if dv=$(derived_get "$f"); then src=${dv#*@}; else s=$(stock_md5 "$f"); src=$(stock_copy "$f" "$s"); fi
    [ -n "$src" ] || continue
    z=$(fsize "$src"); case "$z" in ''|*[!0-9]*) continue ;; esac
    [ "$z" -le "$need" ] || need=$z
done
free=$(sys_free)
case "$free" in ''|*[!0-9]*) say "free room in /system: not readable, not judged" ;; *)
    say "free room in /system: $free bytes; the largest file to put back: $need bytes"
    if [ "$free" -lt $((need + 1048576)) ]; then
        say "FAIL: not enough room in /system"
        echo "legacy-restore: /system에 빈 공간이 부족해 되돌리지 않았습니다 (필요 $((need + 1048576)) 바이트, 남음 $free 바이트). 아무것도 바꾸지 않았습니다. 공간을 확보한 뒤 다시 시도하세요."
        exit 1
    fi ;;
esac
hold_apps $TODO
names=; STOPPED=
for f in $TODO; do
    case "$f" in
        libev6aac.so)
            rm -f "$(live_of "$f")" 2>/dev/null
            if [ -e "$(live_of "$f")" ]; then say "FAIL: could not remove $f"; FAILED="$FAILED $f"; else say "removed $f"; fi ;;
        *)
            if dv=$(derived_get "$f"); then s=${dv%%@*}; src=${dv#*@}; else s=$(stock_md5 "$f"); src=$(stock_copy "$f" "$s"); fi
            if [ -n "$src" ] && put_file "$src" "$(live_of "$f")" && [ "$(md5of "$(live_of "$f")")" = "$s" ]; then
                say "restored $f (stock $s)"
                case "$f" in *.apk) names="$names ${f%.apk}" ;; esac
            else
                say "FAIL: could not put back $f: stopping here (what was put back stays; the rest is listed in $LEFT_FILE; run again to go on)"; FAILED="$FAILED $f"; STOPPED=1
            fi ;;
    esac
    [ -z "$STOPPED" ] || break
done
wipe_dalvik "$names"
release_apps
sync
rm -rf "$WORK" 2>/dev/null
judge >/dev/null
if [ -n "$FAILED" ] || [ -n "$TODO" ] || [ -n "$BAD" ]; then
    mkdir -p "${LEFT_FILE%/*}" 2>/dev/null; for f in $TODO; do echo "$f"; done > "$LEFT_FILE" 2>/dev/null
    echo "legacy-restore: failed:${FAILED:- }still ours:${TODO:- none}; not stock:${BAD:- none}${STOPPED:+; stopped at the first file that did not go back, the rest is in $LEFT_FILE: run again to go on}"
    exit 1
fi
rm -f "$LEFT_FILE" 2>/dev/null
rm -f "$WANTED" 2>/dev/null
echo "legacy-restore: restored; every file is stock (${N_OK} stock, ${N_FOREIGN} foreign)"
exit 0
