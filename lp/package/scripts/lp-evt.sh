# jmk-autoplay-hud (LivePatch build): the counts of the patched apps' EVT lines (AGPL-3.0, see LICENSE and NOTICE.md). Sourced after lp-common.sh and lp-status.sh.
# The apps write one plain line per event to the log tag JMKHUD:
#   EVT tbt-end why=<phone-stop|session-end|source-change|restart|other> proj=<cp|aa> [trig=<hook>] seq=<n> pid=<p>
#   EVT cp-lanes n=<count> app=<token> proj=<cp|aa> seq=<n> pid=<p>
#   EVT cp-raw res=<ok|bad> layout=<a|b|ab|-> why=<code|-> seq=<n> pid=<p>      (the raw lane messages the decoder read or refused; counted into the lanes report)
#   EVT cp-turn type=<0..99> angle=<none|-180..180 in steps of 45> seq=<n> pid=<p>          (0.3.4: CarPlay's maneuver; report "cp turn: types seen", lines "type= angle= n=")
#   EVT cp-resub why=restart gen=<n> res=<ok|none|err> seq=<n> pid=<p>                      (0.3.4: the route guidance subscribed again at a wireless handover)
#   EVT cp-desc kind=<underpass|overpass|tunnel|none> [road=<same> app=<token>] type=<0..99> angle=<none|-180..180 in steps of 15> seq=<n> pid=<p>   (0.3.9: the class of the phone's maneuver description, words checked in the app, text never kept; 0.3.10: and of the road name, and the app token; report "cp desc: kinds", lines "kind= road= app= type= angle= n=")
#   EVT release rel=<would|done> [why=nostep] proj=<cp|aa> m=<0..50> [kmh=<n>] [ms=<n>] [lane=<0|1>] seq=<n> pid=<p>              (0.3.12: the passed-maneuver rule fired: would = switch off, only counted; done = the cluster and HUD were cleared; report "hud release: passed maneuver" with what= proj= n=; 0.3.13: lane=1 lines count the fires that also cleared / would clear a lane picture, CarPlay only)
#   EVT ar-speed res=<ok|fail> seq=<n> pid=<p>                                              (0.3.4: the speed reader of the near-turn window answered once per process; report "ar window: speed reader", lines "res= n=")
#   EVT facility pic=<81|82|84|85|87|88|90|91|178|183> proj=<cp|aa> seq=<n> pid=<p>      (0.3.13; 0.7.1: 178 toll booth, 183 rest area, proj=aa from Android Auto: a facility picture (underpass / overpass entry or beside road) went to the cluster; report "hud facility: pictures drawn" with pic= proj= n=)
#   EVT vals slot=<a|l|r|s|w|x> got=<0|1> seq=<n> pid=<p>                                    (0.3.17: a value slot of the local JMK service was read at a connection / guidance start: got=1 it was usable; report "hud values: slots read" with slot= got= n=)
#   EVT aa-end where=<status|release|stop> st=<0..99|-> had=<0|1> seq=<n> pid=<p>           (0.3.4: how an Android Auto guidance ends; report "aa end: events", lines "where= st= had= n=")
#   EVT aa-conn what=<start|dpi|buf> ...  seq=<n> pid=<p>                                  (0.3.5: the Android Auto connection settings of the HKMC_GPM build; report "aa connection settings":
#       what=start dpi=<n|-> buf=<0|1>  |  what=dpi val=<n> asked=<n|-> w=<n>  |  what=buf val=<n> asked=<0|1> ch=<n> mode=<n>; lines the same + n=)
#   EVT cp-resub-first gen=<n> ms=<n> seq=<n> pid=<p>                                        (the first route-guidance message after it; report "cp resub: route guidance", lines "res= n=" and "first= n=")
#   EVT cp-rg start|first|end ...                                                            (0.7.1 late: the route guidance trace, Resub; not counted, it rides in the ring, carried as "Rg snap:" lines)
#   EVT text-cmp res=<same|prefix|diff> hl=<n> cl=<n> cap=<0|1> hr=<0|1> cr=<0|1> hb=<0|1> cb=<0|1> [at=<n> sfx=<n> d=<n> dx=<n> ka=<k> kb=<k>] seq=<n> pid=<p>   (0.3.19: the road name of the HUD list frame (h) against the one handed to the cluster (c) in the same step:
#       same, prefix (the cluster's carries the maneuver word in front) or diff (at = first differing index, sfx = common ending, d = differing places, dx = code distance of the first pair, ka / kb = their kinds); cap = the frame text was cut at 78 bytes; hr / cr = ends in a doubled
#       block; hb / cb = holds a replacement / control character. Numbers and classes only, never a character; report "hud text compare" with res= cap= rep= bad= n=; the lines themselves ride in the ring and the 제보 files)
#   (0.3.19, only on SP2PE.* products: the stock cluster service's debug line "updateTPCrossroadName()::crossroadname is <text>" from the system buffer; read by the same one logcat child, never put in the ring, only its
#       LENGTH is kept: compared with the last "Text: cross" length of the step (3 s); key xchk.<eq|short|long>.<difference>; report "hud cluster text check": "product=<ro.build.product>" and lines "res= d= n=")
#   EVT out-sum proj=<cp|aa> frames=<n> dir=<n> hudpic=<n> text=<n> end=<n> rej=<n> late=<n> pass=<n> back=<n> fclr=<n> wait=<n> seq=<n> pid=<p>   (0.3.21; 0.8.4 adds back / fclr, 0.8.5 wait (Android Auto turns that waited for their distance): the frame record of the cluster and the HUD, at each end and every 500 frames:
#       key out.<proj>.<what> adds the number; report "hud out checks", lines "proj= what=<frames|dir|hudpic|text|end|rej|late|pass|back|fclr|wait> n="; the "EVT out" / "out-c" / "out-end" lines are not counted, they ride in the ring)
#   0.6.5: EVT aastep (why=) -> aastep.<why>; EVT aastep-sum (e2 e14 turn d opened held, gapd) -> aastep.<what> / aastep.gapd.<near|above|below>; report "aa primary step", lines "what= n=" / "gapd= n="
#          EVT aafp (api u2 u3 gap) -> aafp.<N|L>.<tenth|whole|none>.<g20|g25|gx>; report "aa phone fingerprint", lines "api= unit= gap= n=" (numbers and fixed words only)
#   Text: <turn|cross|dest|hud> chars=<n> utf16=<n> utf8=<n>                                (0.3.4: the length of a text handed to the cluster interface, written since 0.2.2 by TextLog (no seq / pid: the
#                                                                                           report counts which lengths were seen, not how often); report "text lengths", lines "site= chars= utf16= utf8="; at most 80 per day)
# This service reads them with ONE streaming logcat child (restarted only when it exits), adds them up per day in $EVT_DIR/<YYYYMMDD>/<key>, and sends
# each finished day's counts once through the MAP menu's outbox: ONE report per msg per day, all keys in its detail, "period":"<YYYYMMDD>" (MAP >= 2.4.2 counts the
# once-a-day rule per period): msg "hud: tbt end" (lines "why= proj= [trig=] n=") and "cp lanes: 0x5204 seen" (lines "app= proj= n="). A counter is removed
# only after MAP has taken its report file out of the outbox (sent, or dropped as a duplicate).
# A line is counted once: seen[boot-pid] holds the last seq of that process (a restarted logcat replays the buffer). Nothing here writes /system.
EVT_DIR=$STORE/evt
EVT_SEEN=$EVT_DIR/seen
EVT_PID=$STORE/evt.pid                 # the reader's outer subshell
EVT_LPID=$STORE/evt.logcat.pid         # the logcat child itself
evt_plain() { case "$1" in ''|*[!a-z0-9-]*) return 1 ;; esac; [ ${#1} -le 24 ]; }
# evt_day: YYYYMMDD from `date` ("Sat Nov 28 14:33:12 KST 2026"); nothing when it cannot be read
evt_day() {
    local d m dd y mm
    set -- $(date)
    [ $# -ge 6 ] || return 1
    m=$2; dd=$3; eval "y=\${$#}"
    case "$m" in Jan) mm=01 ;; Feb) mm=02 ;; Mar) mm=03 ;; Apr) mm=04 ;; May) mm=05 ;; Jun) mm=06 ;; Jul) mm=07 ;; Aug) mm=08 ;; Sep) mm=09 ;; Oct) mm=10 ;; Nov) mm=11 ;; Dec) mm=12 ;; *) return 1 ;; esac
    case "$dd" in ?) dd=0$dd ;; esac
    case "$y$dd" in *[!0-9]*) return 1 ;; esac
    [ "$y" -ge 2026 ] || return 1      # MAP's CLOCK_OK (2026-01-01): an earlier clock is not set yet, nothing is counted
    echo "$y$mm$dd"
}
# evt_add <key> <n>: adds n to today's counter of key
evt_add() {
    local day cur=0 f
    day=$(evt_day) || return 0
    mkdir -p "$EVT_DIR/$day" 2>/dev/null || return 0
    f=$EVT_DIR/$day/$1
    [ -f "$f" ] && read -r cur < "$f"
    case "$cur" in ''|*[!0-9]*) cur=0 ;; esac
    echo $((cur + $2)) > "$f"
}
# 0.3.16: the stale lane clear writes "cp lane: cleared stale lanes of maneuver N ..." (CarPlay only). It has no seq, so the time of the line (month-day h:m:s.ms of logcat -v time) is the mark:
# a line not newer than the last counted one (a replayed buffer) counts nothing. One count per day: lstale.cp.
# 0.3.16: the seconds the phone guided, one count per day and phone (gdur.<proj>): the gap between two guiding lines of the same phone, when it is 1..10 seconds ($SECONDS of this shell,
# so a clock jump changes nothing); the first line of a guidance, a longer silence and the end of the guidance add nothing
GUIDE_LAST=; GUIDE_LAST_S=0
guide_time() {   # guide_time <proj>
    local d
    if [ "$GUIDE_LAST" = "$1" ]; then
        d=$((SECONDS - GUIDE_LAST_S))
        if [ "$d" -ge 1 ] && [ "$d" -le 10 ]; then evt_add "gdur.$1" "$d"; fi
    fi
    GUIDE_LAST=$1; GUIDE_LAST_S=$SECONDS
}
# evt_mark <whole line> <name>: the time of a logcat line (month-day h:m:s.ms) newer than the last one counted for <name> (a replayed buffer counts nothing); 0 = count it
evt_mark() {
    local ts= last= f
    case "$1" in [0-9][0-9]-[0-9][0-9]\ [0-9][0-9]:[0-9][0-9]:[0-9][0-9].[0-9][0-9][0-9]\ *) ts=${1%%[A-Z]/*}; ts=${ts% } ;; esac
    mkdir -p "$EVT_SEEN" 2>/dev/null
    f=$EVT_SEEN/$2-last
    if [ -n "$ts" ]; then
        [ -f "$f" ] && read -r last < "$f"
        if [ -n "$last" ] && ! [ "$ts" \> "$last" ]; then return 1; fi
        echo "$ts" > "$f"
    fi
    return 0
}
evt_lstale() {   # evt_lstale <whole line>
    evt_mark "$1" lstale || return 0
    evt_add "lstale.cp" 1
}
# 0.3.22: the lane hold with a lead writes "cp lane: hold <held|replay|expire|drop|clear (0.8.5: the phone showed no lanes any more)> idx=<n> cur=<n> age=<ms>" (a log line, no seq): one count per day and word (lstale.<word>); replay = the kept
# lane message of the next maneuver was drawn when its index came, expire = it never showed (the lead went by, a newer one, the guidance ended), drop = a lane of an older maneuver, held = kept
evt_lhold() {   # evt_lhold <whole line>
    local r=${1#*cp lane: hold } w
    w=${r%% *}
    case "$w" in held|replay|expire|drop|clear) ;; *) return 0 ;; esac
    evt_mark "$1" "lhold-$w" || return 0
    evt_add "lstale.$w" 1
}
# 0.8.3: CarPlay shadow recommended-lane verdict counter: "SLSH: path=<A|B> eng=<v1|v2> app=<token> b=<40|70|150|300> r=<exact|wide|narrow|part|miss|none|nocmp|nostock>
#   [u=<usable>;<usable we make grey>;<not usable>;<not usable we leave white>;<0|1 wrong>] [br=<branch>]" (next batch: u= only when the lanes are the same ones)
# Zero location / road name. Key: slsh.<path>.<eng>.<app>.<b>.<r>, capped at 120 distinct keys/day.
# next batch: two more counters per path, engine and app (no bucket: the report stays under twice its old size), each one file of several numbers:
#   slsh+.s.<path>.<eng>.<app>: "<pictures counted lane by lane> <pictures wrong> <usable lanes> <of them we make grey> <not usable lanes> <of them we leave white>"
#   slsh+.w.<path>.<eng>.<app>: "<branch>:<n>:<of them narrow> ...", at most 16 branches
evt_slsh() {
    local rest=${1#*SLSH: } w p= e= a= b= r= u= br= day f n=0
    for w in $rest; do
        case "$w" in path=*) p=${w#path=} ;; eng=*) e=${w#eng=} ;; app=*) a=${w#app=} ;; b=*) b=${w#b=} ;; r=*) r=${w#r=} ;; u=*) u=${w#u=} ;; br=*) br=${w#br=} ;; esac
    done
    case "$p" in A|B) ;; *) return 0 ;; esac
    case "$e" in v1|v2) ;; *) return 0 ;; esac
    evt_plain "$a" || return 0
    case "$b" in 40|70|150|300) ;; *) return 0 ;; esac
    case "$r" in exact|wide|narrow|part|miss|none|nocmp|nostock) ;; *) return 0 ;; esac
    evt_mark "$1" "slsh-$p-$e" || return 0
    day=$(evt_day) || return 0
    f=$EVT_DIR/$day/slsh.$p.$e.$a.$b.$r
    if [ ! -f "$f" ]; then
        for w in "$EVT_DIR/$day"/slsh.*; do [ -f "$w" ] && n=$((n + 1)); done
        [ $n -lt 120 ] || return 0
    fi
    evt_add "slsh.$p.$e.$a.$b.$r" 1
    evt_slsh_lanes "$EVT_DIR/$day/slsh+.s.$p.$e.$a" "$u"
    evt_slsh_branch "$EVT_DIR/$day/slsh+.w.$p.$e.$a" "$br" "$r"
}
# 1.0.4: CarPlay shadow lane-distance comparison counter: "SLSHD: app=<token> b=<40|70|150|300> src=<lane|turn> m=<phone|stock|off> err=<d20|d50|d100|dfar|nodm>"
# Zero location / road name. Key: slshd.<app>.<b>.<src>.<m>.<err>, capped at 80 distinct keys/day; flushed under "hud slanes shadow".
evt_slshd() {
    local rest=${1#*SLSHD: } w a= b= s= m= er= day f n=0
    for w in $rest; do
        case "$w" in app=*) a=${w#app=} ;; b=*) b=${w#b=} ;; src=*) s=${w#src=} ;; m=*) m=${w#m=} ;; err=*) er=${w#err=} ;; esac
    done
    evt_plain "$a" || return 0
    case "$b" in 40|70|150|300) ;; *) return 0 ;; esac
    case "$s" in lane|turn) ;; *) return 0 ;; esac
    case "$m" in phone|stock|off) ;; *) return 0 ;; esac
    case "$er" in d20|d50|d100|dfar|nodm) ;; *) return 0 ;; esac
    evt_mark "$1" "slshd" || return 0
    day=$(evt_day) || return 0
    f=$EVT_DIR/$day/slshd.$a.$b.$s.$m.$er
    if [ ! -f "$f" ]; then
        for w in "$EVT_DIR/$day"/slshd.*; do [ -f "$w" ] && n=$((n + 1)); done
        [ $n -lt 80 ] || return 0
    fi
    evt_add "slshd.$a.$b.$s.$m.$er" 1
}
# next batch (6y.7): "SLanes: hold end=<passed|dist|cap|turn|new|cleared|off|owner|nothread|err ..> ms= m=<start>-><least> got=<n> last=<clear|pic|-> [d=<m>]" (StockHold, one line a hold): one
# count per end and kind of what waited, key slhold.<end>.<clear|pic|none>
evt_slhold() {
    local w e= l=none
    for w in ${1#*SLanes: hold }; do case "$w" in end=*) e=${w#end=} ;; last=clear|last=pic) l=${w#last=} ;; esac; done
    case "$e" in passed|dist|cap|turn|new|cleared|off|owner|nothread|err) ;; *) return 0 ;; esac
    evt_mark "$1" slhold || return 0
    evt_add "slhold.$e.$l" 1
}
evt_slsh_lanes() {   # evt_slsh_lanes <file> <usable;grey;not usable;white;wrong>: the five numbers and one picture added to the file's six
    local use ug un uw bad n1=0 n2=0 n3=0 n4=0 n5=0 n6=0 w
    case "$2" in *[!0-9\;]*) return 0 ;; [0-9]\;[0-9]\;[0-9]\;[0-9]\;[01]) ;; *) return 0 ;; esac
    w=$2; use=${w%%;*}; w=${w#*;}; ug=${w%%;*}; w=${w#*;}; un=${w%%;*}; w=${w#*;}; uw=${w%%;*}; bad=${w#*;}
    [ -f "$1" ] && read -r n1 n2 n3 n4 n5 n6 < "$1"
    case "$n1" in ''|*[!0-9]*) n1=0 ;; esac
    case "$n1$n2$n3$n4$n5$n6" in *[!0-9]*) n1=0 ;; esac
    [ -n "$n6" ] && [ "$n1" != 0 ] || { n1=0; n2=0; n3=0; n4=0; n5=0; n6=0; }   # an unreadable file starts again
    echo "$((n1 + 1)) $((n2 + bad)) $((n3 + use)) $((n4 + ug)) $((n5 + un)) $((n6 + uw))" > "$1"
}
evt_slsh_branch() {   # evt_slsh_branch <file> <branch> <verdict>
    local l= w o= n nw k=0 hit= add=0
    evt_plain "$2" || return 0
    [ "$3" = narrow ] && add=1
    [ -f "$1" ] && IFS= read -r l < "$1"
    while [ -n "$l" ]; do   # word by word, never "for w in $l": a broken file's * would be read as file names
        w=${l%% *}; case "$l" in *" "*) l=${l#* } ;; *) l= ;; esac
        slsh_item "$w" || continue
        n=${w#*:}; nw=${n#*:}; n=${n%%:*}
        if [ "${w%%:*}" = "$2" ]; then hit=1; n=$((n + 1)); nw=$((nw + add)); fi
        o="$o${o:+ }${w%%:*}:$n:$nw"; k=$((k + 1))
    done
    if [ -z "$hit" ]; then [ $k -lt 16 ] || return 0; o="$o${o:+ }$2:1:$add"; fi
    echo "$o" > "$1"
}
slsh_item() {   # <branch>:<n>:<narrow>, else 1
    local n
    case "$1" in *:*:*:*) return 1 ;; *:*:*) ;; *) return 1 ;; esac
    evt_plain "${1%%:*}" || return 1
    n=${1#*:}; case "${n%%:*}" in ''|*[!0-9]*) return 1 ;; esac
    case "${n#*:}" in ''|*[!0-9]*) return 1 ;; esac
    return 0
}
evt_slsh_more() {   # evt_slsh_more <day dir>: one line per path, engine and app: "path= eng= app= s=<six numbers, ;> w=<branch:n:narrow, ,>" (no b= / r=: the old reader passes over it)
    local f k p e a s w x y
    for f in "$1"/slsh+.w.* "$1"/slsh+.s.*; do
        [ -f "$f" ] || continue
        k=${f##*/slsh+.}; case "$k" in s.*) k=${k#s.}; [ -f "$1/slsh+.w.$k" ] && continue ;; *) k=${k#w.} ;; esac   # each path, engine and app once, with either file
        p=${k%%.*}; a=${k#*.}; e=${a%%.*}; a=${a#*.}
        s=; w=; x=
        [ -f "$1/slsh+.w.$k" ] && IFS= read -r x < "$1/slsh+.w.$k"
        while [ -n "$x" ]; do y=${x%% *}; case "$x" in *" "*) x=${x#* } ;; *) x= ;; esac; slsh_item "$y" && w="$w${w:+,}$y"; done
        x=; [ -f "$1/slsh+.s.$k" ] && IFS= read -r x < "$1/slsh+.s.$k"
        case "$x" in *[!0-9\ ]*|*" "*" "*" "*" "*" "*" "*) ;; [0-9]*" "[0-9]*" "[0-9]*" "[0-9]*" "[0-9]*" "[0-9]*) while [ -n "$x" ]; do s="$s${s:+;}${x%% *}"; case "$x" in *" "*) x=${x#* } ;; *) x= ;; esac; done ;; esac
        [ -z "$s$w" ] || echo "path=$p eng=$e app=$a${s:+ s=$s}${w:+ w=$w}"
    done
    local n_ sb_ ss_ sm_
    for f in "$1"/slshd.*; do
        [ -f "$f" ] || continue
        n_=; read -r n_ < "$f"
        case "$n_" in ''|*[!0-9]*) continue ;; esac
        k=${f##*/slshd.}
        a=${k%%.*}; k=${k#*.}; sb_=${k%%.*}; k=${k#*.}; ss_=${k%%.*}; k=${k#*.}; sm_=${k%%.*}
        echo "dist=1 app=$a b=$sb_ src=$ss_ m=$sm_ err=${k#*.} n=$n_"
    done
}
# evt_text <rest of a "Text: " line>: one flag file per (site, chars, utf16, utf8) and day, at most 80 per day (a replayed buffer sets the same flag again)
evt_text() {
    local w site= ch= u16= u8= day f n=0
    for w in $1; do
        case "$w" in chars=*) ch=${w#chars=} ;; utf16=*) u16=${w#utf16=} ;; utf8=*) u8=${w#utf8=} ;; *) [ -n "$site" ] || site=$w ;; esac
    done
    case "$site" in turn|cross|dest|hud) ;; *) return 0 ;; esac
    for w in "$ch" "$u16" "$u8"; do
        case "$w" in ''|*[!0-9-]*) return 0 ;; esac
        [ ${#w} -le 4 ] || return 0
    done
    [ "$site" != cross ] || { XC_CH=$ch; XC_U8=$u8; XC_AT=$SECONDS; }   # 0.3.19: the cluster text length of this step, for the stock service's line (xc_line)
    day=$(evt_day) || return 0
    mkdir -p "$EVT_DIR/$day" 2>/dev/null || return 0
    f=$EVT_DIR/$day/text.$site.$ch.$u16.$u8
    [ -f "$f" ] && return 0
    for w in "$EVT_DIR/$day"/text.*; do [ -f "$w" ] && n=$((n + 1)); done
    [ $n -lt 80 ] || return 0
    echo 1 > "$f"
    # the add-on log is what the HUD file sends (section "add-on log"): the first time a length set is seen that day it gets one line (no text, only the numbers)
    mkdir -p "${LOG%/*}" 2>/dev/null
    echo "$(date) text: $site chars=$ch utf16=$u16 utf8=$u8" >> "$LOG" 2>/dev/null
    return 0
}
# The guidance-step file the JMK MAP menu reads: /data/nemesis/jmk-autoplay-hud/guide (v=1 state proj kind m exit t). Written whole through a temp file, read-only for the menu.
GUIDE=$STORE/guide
GUIDE_KINDS="left right straight uturn slight_left slight_right sharp_left sharp_right roundabout off_left off_right on_ramp keep_left keep_right change_hwy fork_left fork_right merge arrive ferry none"
GPID=; GSTART=
guide_write() {   # guide_write ended | guide_write guiding <cp|aa> <kind> <metres> <exit> [<pid of the app that said it>]
    local tmp=$GUIDE.tmp now
    # 6z.6: the app is written with its start time (read when the pid is a new one), so that guide_expire can tell that it died; the menu passes over keys it does not know
    if [ -n "$6" ] && [ "$6" != "$GPID" ]; then GPID=$6; GSTART=; ! proc_start "$6" || GSTART=$PST; fi
    mkdir -p "$STORE" 2>/dev/null
    now=$(date +%s)
    if [ "$1" = guiding ]; then
        { echo "v=1"; echo "state=guiding"; echo "proj=$2"; echo "kind=$3"; echo "m=$4"; echo "exit=$5"; echo "t=$now"; [ -z "$6" ] || [ -z "$GSTART" ] || echo "app=$6.$GSTART"; } > "$tmp" 2>/dev/null || return 1
    else
        GPID=; GSTART=   # the next guidance looks its app up afresh: that pid may be another process's by then
        { echo "v=1"; echo "state=ended"; echo "t=$now"; } > "$tmp" 2>/dev/null || return 1
    fi
    chmod 0644 "$tmp" 2>/dev/null
    mv "$tmp" "$GUIDE"
}
# guide_expire: a file that says guiding: the app that said it is gone -> it says ended now (hud_ev, 6z.6); or it has not been written for 20 s (the apps beat every 5 s while the phone talks): the
# phone went quiet, or a line was lost: the last limit, as before
guide_expire() {
    local l st= t= a=
    [ -f "$GUIDE" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do
        case "$l" in state=*) st=${l#state=} ;; t=*) t=${l#t=} ;; app=*) a=${l#app=} ;; esac
    done < "$GUIDE"
    [ "$st" = guiding ] || return 0
    case "$a" in ''|*[!0-9.]*) ;; *.*) if ev_on && ! proc_lives "${a%%.*}" "${a#*.}"; then guide_write ended; log "guide: the app that guided is gone (pid ${a%%.*})"; return 0; fi ;; esac
    case "$t" in ''|*[!0-9]*) guide_write ended; return 0 ;; esac
    [ $(( $(date +%s) - t )) -lt 20 ] || { guide_write ended; log "guide: expired"; }
}
# The ring (0.3.8): the last lines of our own JMKHUD log tag, kept in two files so a 제보 pressed after the drive still has the drive (the logcat buffer holds 1-2 minutes). Format of a line:
#   <epoch s> <MM-DD HH:MM:SS.mmm> <pid> <message>      only our own messages (the allow-list below: kinds, metres, counts, reason codes; no route text), at most 200 bytes, others are dropped
# ring.0 is the newer file, ring.1 the older: at 3000 lines ring.0 becomes ring.1 (service restarts keep appending while ring.0 < 3000 lines). Both 0644 root. JMK MAP menu 3.0.2 sends them with the 제보.
RING0=$STORE/ring.0; RING1=$STORE/ring.1; RING_N=0; RING_MAX=3000
# 0.7.1: the turn snapshot. The 제보 (기록 보내기) carries ring.1 and ring.0, so a long drive pushes the turn lines of an earlier stretch out at the second rotation. At each
# rotation (and service start) the new ring.0 starts with the last RING_SNAP "Turn: " lines of the file that just became ring.1 (input -> output of a turn, numbers only), as
# "<epoch> <time> <pid> Turn snap: <the line's own message>" with the line's own time; a snap line counts as a turn line at the next rotation, so the last 20 stay across any
# number of rotations. The capture report leaves snap lines out (their originals are in the ring). No tail / head on the car: two reads of the file.
# Next batch: the route guidance trace lines ("EVT cp-rg ", Resub: what came after a restart of the route guidance, and why a CarPlay guidance ended) are carried the same way, the last
# RG_SNAP of them as "<epoch> <time> <pid> Rg snap: EVT cp-rg ..." (a restart can be minutes before the 기록 보내기); the capture report leaves them out too.
# 0.7.1: the stock navigation's own trace lines ("Turn: navi ...", hud_sstrace, up to 120 per 5 min) are no turn lines here: they stay in the
# ring but never take a snapshot slot from the phone's turns.
RING_SNAP=20
RG_SNAP=10
ring_snap() {   # ring_snap <the file that just became the older one>: its last RING_SNAP turn lines and last RG_SNAP trace lines to the start of ring.0
    local f=$1 l n=0 r=0 i=0 j=0 m
    [ -f "$f" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in *" Turn: navi "*|*" Turn snap: navi "*) ;; *" Turn: "*|*" Turn snap: "*) n=$((n + 1)) ;; *" EVT cp-rg "*|*" Rg snap: "*) r=$((r + 1)) ;; esac; done < "$f"
    [ $n -gt 0 ] || [ $r -gt 0 ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do
        case "$l" in
            *" Turn: navi "*|*" Turn snap: navi "*) continue ;;
            *" Turn: "*|*" Turn snap: "*)
                i=$((i + 1)); [ $i -gt $((n - RING_SNAP)) ] || continue
                case "$l" in *" Turn snap: "*) m=$l ;; *) m="${l%% Turn: *} Turn snap: ${l#* Turn: }" ;; esac ;;
            *" EVT cp-rg "*|*" Rg snap: "*)
                j=$((j + 1)); [ $j -gt $((r - RG_SNAP)) ] || continue
                case "$l" in *" Rg snap: "*) m=$l ;; *) m="${l%% EVT cp-rg *} Rg snap: EVT cp-rg ${l#* EVT cp-rg }" ;; esac ;;
            *) continue ;;
        esac
        echo "$m" >> "$RING0" 2>/dev/null && RING_N=$((RING_N + 1))
    done < "$f"
    return 0
}
ring_open() {   # at the service start: keep appending to ring.0 unless full (prevents empty/short restarts from wiping the previous drive in ring.1)
    local l= n=0
    mkdir -p "$STORE" 2>/dev/null
    if [ -f "$RING0" ]; then
        while IFS= read -r l; do n=$((n + 1)); done < "$RING0"
        if [ -n "$l" ]; then
            echo "" >> "$RING0" 2>/dev/null   # power-cut partial last line without trailing newline: terminate before appending
            n=$((n + 1))
        fi
        if [ $n -ge $RING_MAX ]; then
            mv "$RING0" "$RING1" 2>/dev/null
            : > "$RING0" 2>/dev/null && chmod 0644 "$RING0" 2>/dev/null
            RING_N=0
            ring_snap "$RING1"
            return 0
        fi
        chmod 0644 "$RING0" 2>/dev/null
        RING_N=$n
        return 0
    fi
    : > "$RING0" 2>/dev/null && chmod 0644 "$RING0" 2>/dev/null
    RING_N=0
    ring_snap "$RING1"
}
ring_line() {   # ring_line <one logcat line, -v time or -v brief>
    local line=$1 msg pre pid t now max=200
    case "$line" in *"/JMKHUD"*"): "*) ;; *) return 0 ;; esac
    msg=${line#*"): "}
    [ "$msg" != "$line" ] || return 0
    case "$msg" in
        "SLanes: "*|"EVT sl-sh "*) max=320 ;;   # 0.8.4 audit round2 #12: StockLanes diagnostic lines can reach ~260 B; next batch: the comparison's detail line too (an eight-lane one ~230 B)
        "EVT "*|"cp lanes:"*|"cp lane:"*|"Route:"*|"Guide end"*|"Text: "*|"Near: "*|"Bar: "*|"Turn: "*|"Word: "*|"TBT_CLEAR"*) ;;
        *) return 0 ;;
    esac
    [ ${#msg} -le $max ] || return 0
    pre=${line%%"/JMKHUD"*}
    case "$pre" in [0-9]*) set -- $pre; t="$1 $2" ;; *) t=- ;; esac
    pid=${line#*"/JMKHUD"}; pid=${pid#*"("}; pid=${pid%%")"*}
    set -- $pid; pid=$1
    case "$pid" in ''|*[!0-9]*) pid=0 ;; esac
    now=$(date +%s)
    [ -f "$RING0" ] || { : > "$RING0" 2>/dev/null && chmod 0644 "$RING0" 2>/dev/null; }
    echo "$now $t $pid $msg" >> "$RING0" 2>/dev/null
    RING_N=$((RING_N + 1))
    if [ $RING_N -ge $RING_MAX ]; then
        mv "$RING0" "$RING1" 2>/dev/null
        : > "$RING0" 2>/dev/null && chmod 0644 "$RING0" 2>/dev/null
        RING_N=0
        ring_snap "$RING1"
    fi
    return 0
}
# The capture marker for the JMK MAP menu: the patched apps log "EVT trigger code=<reason> proj=<cp|aa> age=<s>" once per episode; the service counts them (all kinds), and writes
# $STORE/capture (v=1 n= reason= t= proj= age=; atomic, 0644, never deleted) when the caps allow it: per reason a day (trig_cap), 6 a day in all, 10 minutes apart. MAP decides about the upload (오류 보고).
trig_cap() {
    case "$1" in
        frozen|stuck-near|type-unknown|hook-error) echo 3 ;;
        jump|reuse|step|end-moving|flicker|lane-hold|lane-grey|lane-flip|drop-moving) echo 2 ;;
    esac
}
trig_num() { case "$1" in ''|*[!0-9]*) echo 0 ;; *) [ ${#1} -le 10 ] && echo "$1" || echo 0 ;; esac; }
trig_handle() {   # trig_handle <reason> <proj> <age>
    local code=$1 proj=$2 age=$3 cap day cdir d cnt=0 tot=0 now last=0 n=0 tmp
    cap=$(trig_cap "$code")
    [ -n "$cap" ] || return 0
    case "$proj" in cp|aa) ;; *) proj=- ;; esac
    age=$(trig_num "$age")
    evt_add "trig.$code.$proj" 1
    day=$(evt_day) || return 0
    cdir=$STORE/cap/$day
    for d in "$STORE"/cap/*; do [ -d "$d" ] && [ "$d" != "$cdir" ] && rm -rf "$d"; done
    mkdir -p "$cdir" 2>/dev/null || return 0
    [ -f "$cdir/$code" ] && read -r cnt < "$cdir/$code"
    [ -f "$cdir/total" ] && read -r tot < "$cdir/total"
    cnt=$(trig_num "$cnt"); tot=$(trig_num "$tot")
    [ $cnt -lt $cap ] || return 0
    [ $tot -lt 6 ] || return 0
    now=$(date +%s)
    [ -f "$STORE/capture.last" ] && read -r last < "$STORE/capture.last"
    last=$(trig_num "$last")
    [ $last -le $now ] || last=0
    [ $((now - last)) -ge 600 ] || return 0
    [ -f "$STORE/capture.n" ] && read -r n < "$STORE/capture.n"
    n=$(trig_num "$n"); n=$((n + 1))
    tmp=$STORE/capture.tmp
    { echo "v=1"; echo "n=$n"; echo "reason=$code"; echo "t=$now"; echo "proj=$proj"; echo "age=$age"; } > "$tmp" 2>/dev/null || return 0
    chmod 0644 "$tmp" 2>/dev/null
    echo "$n" > "$STORE/capture.n"
    mv "$tmp" "$STORE/capture"
    { echo "n=$n"; echo "t=$now"; echo "reason=$code"; echo "proj=$proj"; echo "age=$age"; echo "due=$((now + 45))"; } > "$STORE/capture.pending" 2>/dev/null
    echo $((cnt + 1)) > "$cdir/$code"; echo $((tot + 1)) > "$cdir/total"; echo "$now" > "$STORE/capture.last"
    log "capture: marker n=$n reason=$code proj=$proj age=$age"
    return 0
}
# The capture report (0.3.8): 45 s after a marker the service writes ONE report into the MAP menu's outbox (MAP 3.0.1 sends it under 오류 보고, on the phone link, with its own caps): msg "hud capture <reason> n=<n>",
# detail = the marker's fields and our ring lines from 90 s before to 45 s after the trigger, within 7000 characters (MAP cuts a detail at 8000); a line with a quote or a backslash is left out.
# 0.3.9 -> 0.3.10 (fmt=2; the 0.3.8 captures kept only the newest 7000 characters, so a dense stretch near a junction (about 3 lines a second) pushed the whole time before the trigger out):
#   - the body (not the ring) is thinned first: a "Bar:" line that says the same as the last one of its kind is left out, and the "cp broadcast" / "trap frame" lines that only repeat the phone bar's number (within 5 s)
#     are left out (a different number is kept); an "EVT guide" line is kept once per 3 s unless its state / proj / kind changed;
#   - a line is written as "<seconds from the trigger, signed> <pid> <message>" (the ring's own date text is left out);
#   - the 7000 characters are split: the lines before the trigger (up to CAP_PRE characters, the newest of them) and after it (up to CAP_POST, the oldest of them); what one side does not use goes to the other.
CAP_BEFORE=90; CAP_AFTER=45; CAP_MAX=7000; CAP_PRE=4300; CAP_POST=2500; CAP_GUIDE_S=3
evt_emit_line() {   # raw line with literal \n preserved (no heredoc, no printf): mksh uses builtin print -r; POSIX sh fallback doubles backslashes if echo interprets them
    if [ -n "${KSH_VERSION:-}" ]; then
        print -r -- "$1"
    elif [ "$(echo '\nx')" != '\nx' ]; then
        local _s=$1 _o=
        while :; do
            case "$_s" in
                *\\*) _o="${_o}${_s%%\\*}\\\\"; _s=${_s#*\\} ;;
                *) _o="${_o}${_s}"; break ;;
            esac
        done
        echo "$_o"
    else
        echo "$1"
    fi
}
capture_flush() {
    local PEND=$STORE/capture.pending n= t= reason= proj= age= due= k v now box f l ep r pid msg gk rel line pre= post= body sep tmp name lb_cp= lb_ph= lb_tr= lbn= lbe=0 bn lgk= lge=0 pl ql prebud postbud
    [ -f "$PEND" ] || return 0
    while IFS== read -r k v || [ -n "$k" ]; do
        case "$k" in n) n=$v ;; t) t=$v ;; reason) reason=$v ;; proj) proj=$v ;; age) age=$v ;; due) due=$v ;; esac
    done < "$PEND"
    case "$n$t$due" in ''|*[!0-9]*) rm -f "$PEND"; return 0 ;; esac
    [ -n "$t" ] && [ -n "$due" ] && [ -n "$n" ] || { rm -f "$PEND"; return 0; }
    case "$reason" in ''|*[!a-z-]*) rm -f "$PEND"; return 0 ;; esac
    now=$(date +%s)
    [ "$now" -ge "$due" ] || return 0
    box=$R/data/local/tmp/jmk-map-menu/outbox
    case "$VER" in ''|*[!0-9.]*) rm -f "$PEND"; return 0 ;; esac
    sep='\n'
    for f in "$RING1" "$RING0"; do
        [ -f "$f" ] || continue
        while IFS= read -r l || [ -n "$l" ]; do
            ep=${l%% *}
            case "$ep" in ''|*[!0-9]*) continue ;; esac
            [ "$ep" -ge $((t - CAP_BEFORE)) ] && [ "$ep" -le $((t + CAP_AFTER)) ] || continue
            case "$l" in *'"'*|*'\'*) continue ;; esac
            r=${l#* }
            case "$r" in
                "- "*) r=${r#- } ;;
                [0-9]*) r=${r#* }; r=${r#* } ;;
                *) continue ;;
            esac
            pid=${r%% *}; msg=${r#* }
            case "$msg" in
                "Turn snap: "*) continue ;;   # 0.7.1: a copy at the start of a newer ring.0; the original line is in the ring
                "Rg snap: "*) continue ;;     # 0.7.1 late: the same for the route guidance trace lines
                "Bar: phone bar"*)   # the phone's bar value: kept when its message changed; the other two lines of a bar change say the same number
                    [ "$msg" = "$lb_ph" ] && continue
                    lb_ph=$msg; bn=${msg#Bar: phone bar }; lbn=${bn%% *}; lbe=$ep ;;
                "Bar: cp broadcast"*)   # kept only when it differs from the phone line's number (a difference is what we look for) or the phone line is 5 s old
                    bn=${msg#Bar: cp broadcast bar }; bn=${bn%% *}
                    [ "$msg" = "$lb_cp" ] && continue
                    lb_cp=$msg
                    [ "$bn" = "$lbn" ] && [ $((ep - lbe)) -lt 5 ] && continue ;;
                "Bar: trap frame"*)
                    bn=${msg#*with bar }; bn=${bn%% *}
                    [ "$msg" = "$lb_tr" ] && continue
                    lb_tr=$msg
                    [ "$bn" = "$lbn" ] && [ $((ep - lbe)) -lt 5 ] && continue ;;
                "EVT guide "*)
                    gk=${msg%% m=*}
                    [ "$gk" = "$lgk" ] && [ $((ep - lge)) -lt $CAP_GUIDE_S ] && continue
                    lgk=$gk; lge=$ep ;;
            esac
            rel=$((ep - t)); [ $rel -gt 0 ] && rel=+$rel
            line="$rel $pid $msg"
            if [ "$ep" -le "$t" ]; then pre="$pre$sep$line"; else post="$post$sep$line"; fi
        done < "$f"
    done
    pl=${#pre}; ql=${#post}; prebud=$CAP_PRE; postbud=$CAP_POST
    if [ $pl -lt $prebud ]; then postbud=$((CAP_MAX - pl)); elif [ $ql -lt $postbud ]; then prebud=$((CAP_MAX - ql)); fi
    while [ ${#pre} -gt $prebud ]; do   # the oldest lines before the trigger go first
        case "$pre" in *"$sep"*"$sep"*) pre=${pre#*"$sep"}; pre=$sep${pre#*"$sep"} ;; *) pre=; break ;; esac
    done
    while [ ${#post} -gt $postbud ]; do   # the newest lines after it go first
        case "$post" in *"$sep"*"$sep"*) post=${post%"$sep"*} ;; *) post=; break ;; esac
    done
    body=$pre$post
    if [ -d "$box" ]; then
        tmp=$box/.$ID-hud-cap-$$.tmp; name=$box/$ID-hud-capture-$n.json
        evt_emit_line "{\"kind\":\"jmk-report\",\"type\":\"hud\",\"app\":\"$ID\",\"ver\":\"$VER\",\"msg\":\"hud capture $reason n=$n\",\"detail\":\"reason=$reason n=$n t=$t proj=$proj age=$age ver=$VER fmt=2$body\",\"at\":$(date +%s)000}" > "$tmp" 2>/dev/null && { chmod 0644 "$tmp"; mv "$tmp" "$name"; } || rm -f "$tmp"
        log "capture: report n=$n reason=$reason lines=${#body}"
    fi
    rm -f "$PEND"
    return 0
}
# gapd_bucket <metres>: 0.6.5, the legacy distance minus the new-format current distance (median): near (within 50 m), above, below; -1 (none) and anything else adds nothing
gapd_bucket() {
    local v=$1 neg=
    case "$v" in -1) return 0 ;; -*) neg=1; v=${v#-} ;; esac
    case "$v" in ''|*[!0-9]*) return 0 ;; esac
    [ ${#v} -le 6 ] || return 0
    if [ "$v" -le 50 ]; then evt_add aastep.gapd.near 1; elif [ -n "$neg" ]; then evt_add aastep.gapd.below 1; else evt_add aastep.gapd.above 1; fi
    return 0
}
# evt_line <one logcat line>: counts it when it is an EVT line not seen before
evt_line() {
    case "$1" in *JMKHUD*"Text: "*) evt_text "${1#*Text: }"; return 0 ;; esac
    case "$1" in *JMKHUD*"cp lane: cleared stale lanes of maneuver "*) evt_lstale "$1"; return 0 ;; esac   # 0.3.16: how often the stale lane clear ran (a log line, not an EVT line)
    case "$1" in *JMKHUD*"cp lane: hold "*) evt_lhold "$1"; return 0 ;; esac   # 0.3.22: the lane hold with a lead (a log line, not an EVT line)
    case "$1" in *JMKHUD*"SLanes: hold end="*) evt_slhold "$1"; return 0 ;; esac   # next batch: how each lane hold ended
    case "$1" in *JMKHUD*"SLSH: "*) evt_slsh "$1"; return 0 ;; esac   # 0.8.3: CarPlay shadow recommended-lane verdict counter
    case "$1" in *JMKHUD*"SLSHD: "*) evt_slshd "$1"; return 0 ;; esac   # 1.0.4: CarPlay shadow lane-distance comparison counter
    local kind rest w why= proj= trig= tcode= tage= n=1 app= seq= pid= gst= gk= gm= gx= last=0 f key res= lay= ty= ang= ms= bk= wh= st= had= cwhat= cdpi= cbuf= cval= cask= cw= ch= cpct= ceff= cspl= cch= cmode= crd= rel= lane= pic= slot= got= tcap= thr= tcr= thb= tcb=
    case "$1" in
        *"EVT trigger "*) kind=trig; rest=${1#*EVT trigger } ;;
        *"EVT guide "*) kind=guide; rest=${1#*EVT guide } ;;
        *"EVT ar-speed "*) kind=arspeed; rest=${1#*EVT ar-speed } ;;
        *"EVT aa-end "*) kind=aaend; rest=${1#*EVT aa-end } ;;
        *"EVT aa-conn "*) kind=aaconn; rest=${1#*EVT aa-conn } ;;
        *"EVT cp-turn "*) kind=turn; rest=${1#*EVT cp-turn } ;;
        *"EVT cp-desc "*) kind=desc; rest=${1#*EVT cp-desc } ;;
        *"EVT cp-resub-first "*) kind=resubfirst; rest=${1#*EVT cp-resub-first } ;;
        *"EVT cp-resub "*) kind=resub; rest=${1#*EVT cp-resub } ;;
        *"EVT tbt-end "*) kind=end; rest=${1#*EVT tbt-end } ;;
        *"EVT cp-lanes "*) kind=lanes; rest=${1#*EVT cp-lanes } ;;
        *"EVT vals "*) kind=vals; rest=${1#*EVT vals } ;;   # 0.3.17: which value slots were read, and whether they were usable (a count per slot)
        *"EVT facility "*) kind=facility; rest=${1#*EVT facility } ;;   # 0.3.13: which facility pictures are drawn (a count, no place)
        *"EVT text-cmp "*) kind=textcmp; rest=${1#*EVT text-cmp } ;;   # 0.3.19: the HUD frame's road name against the cluster's (numbers and classes only), a count per result
        *"EVT release "*) kind=release; rest=${1#*EVT release } ;;   # 0.3.12: the passed-maneuver release (would = the rule fired with the switch off, done = the cluster and HUD were cleared)
        *"EVT cp-raw "*) kind=raw; rest=${1#*EVT cp-raw } ;;
        *"EVT out-sum "*) kind=outsum; rest=${1#*EVT out-sum } ;;   # 0.3.21: the frame record's sums (frames and the four checks, rule C's drops)
        *"EVT eff-sum "*) kind=effsum; rest=${1#*EVT eff-sum } ;;   # porter redesign 4.9: report-only guidance effect sums (in/out/skip/badturn/baddist/badunit/zero/bad)
        *"EVT aastep-sum "*) kind=aasum; rest=${1#*EVT aastep-sum } ;;   # 0.6.5: what the legacy Android Auto events met at Leafia's primary step (numbers only)
        *"EVT aastep "*) kind=aastep; rest=${1#*EVT aastep } ;;   # 0.6.5: Leafia's primary step answered by Out (why: orig, stale, t12, t36, nomatch, off, err)
        *"EVT aafp "*) kind=aafp; rest=${1#*EVT aafp } ;;   # 0.6.5: the phone's distance units and resend gap per guidance (no place, no text)
        *"EVT cp-scale "*) kind=cpscale; rest=${1#*EVT cp-scale } ;;   # 1.0.4 (6z.12): CarPlay smaller scaling telemetry (w/h/pct/eff/split/res)
        *) return 0 ;;
    esac
    for w in $rest; do
        case "$w" in why=*) why=${w#why=} ;; proj=*) proj=${w#proj=} ;; lane=*) lane=${w#lane=} ;; pic=*) pic=${w#pic=} ;; slot=*) slot=${w#slot=} ;; got=*) got=${w#got=} ;; trig=*) trig=${w#trig=} ;; n=*) n=${w#n=} ;; app=*) app=${w#app=} ;; seq=*) seq=${w#seq=} ;; cap=*) tcap=${w#cap=} ;; hr=*) thr=${w#hr=} ;; cr=*) tcr=${w#cr=} ;; hb=*) thb=${w#hb=} ;; cb=*) tcb=${w#cb=} ;; pid=*) pid=${w#pid=} ;; res=*) res=${w#res=} ;; layout=*) lay=${w#layout=} ;; type=*) ty=${w#type=} ;; where=*) wh=${w#where=} ;; st=*) st=${w#st=} ;; had=*) had=${w#had=} ;; what=*) cwhat=${w#what=} ;; dpi=*) cdpi=${w#dpi=} ;; buf=*) cbuf=${w#buf=} ;; val=*) cval=${w#val=} ;; asked=*) cask=${w#asked=} ;; w=*) cw=${w#w=} ;; h=*) ch=${w#h=} ;; pct=*) cpct=${w#pct=} ;; eff=*) ceff=${w#eff=} ;; split=*) cspl=${w#split=} ;; ch=*) cch=${w#ch=} ;; mode=*) cmode=${w#mode=} ;; state=*) gst=${w#state=} ;; kind=*) gk=${w#kind=} ;; m=*) gm=${w#m=} ;; rel=*) rel=${w#rel=} ;; exit=*) gx=${w#exit=} ;; road=*) crd=${w#road=} ;; code=*) tcode=${w#code=} ;; age=*) tage=${w#age=} ;; angle=*) ang=${w#angle=} ;; ms=*) ms=${w#ms=} ;; esac
    done
    case "$seq" in ''|*[!0-9]*) return 0 ;; esac
    case "$pid" in ''|*[!0-9]*) return 0 ;; esac
    case "$n" in ''|*[!0-9]*) return 0 ;; esac
    case "$kind" in raw|turn|desc|resub|resubfirst|arspeed|aaend|aaconn|guide|trig|release|facility|vals|textcmp|outsum|effsum|aastep|aasum|aafp|cpscale) ;; *) evt_plain "$proj" || return 0 ;; esac
    mkdir -p "$EVT_SEEN" 2>/dev/null
    f=$EVT_SEEN/$(boot_token)-$pid
    [ -f "$f" ] && read -r last < "$f"
    case "$last" in ''|*[!0-9]*) last=0 ;; esac
    [ "$seq" -gt "$last" ] || return 0
    echo "$seq" > "$f"
    case "$kind" in
        trig) trig_handle "$tcode" "$proj" "$tage"; return 0 ;;
        guide)   # not a count: the file the MAP menu reads
            case "$gst" in
                ended) GUIDE_LAST=; guide_write ended ;;
                guiding)
                    case "$proj" in cp|aa) ;; *) return 0 ;; esac
                    case " $GUIDE_KINDS " in *" $gk "*) ;; *) return 0 ;; esac
                    case "$gm" in ''|*[!0-9]*) return 0 ;; esac
                    [ ${#gm} -le 5 ] || return 0
                    case "$gx" in ''|*[!0-9]*) return 0 ;; esac
                    [ ${#gx} -le 2 ] || return 0
                    guide_time "$proj"   # 0.3.16: the seconds of guidance, per phone, from the time between two guiding lines
                    guide_write guiding "$proj" "$gk" "$gm" "$gx" "$pid" ;;
            esac
            return 0 ;;
        desc)    # 0.3.9: the class of the phone's maneuver description (checked in the app, the text never leaves it), with the maneuver type and the angle step
            case "$gk" in underpass|overpass|tunnel|none) ;; *) return 0 ;; esac
            case "${crd:-none}" in underpass|overpass|tunnel|none) ;; *) return 0 ;; esac   # 0.3.10: the class of the road name (older lines have none: "none")
            evt_plain "$app" || app=unknown
            case "$ty" in ''|*[!0-9]*) return 0 ;; esac
            [ ${#ty} -le 2 ] || return 0
            case "$ang" in none) ;; *) case "${ang#-}" in ''|*[!0-9]*) return 0 ;; esac; [ ${#ang} -le 4 ] || return 0 ;; esac
            evt_add "desc.$gk.${crd:-none}.$app.$ty.$ang" 1
            return 0 ;;
        turn)
            case "$ty" in ''|*[!0-9]*) return 0 ;; esac
            [ ${#ty} -le 2 ] || return 0
            case "$ang" in none) ;; *) case "${ang#-}" in ''|*[!0-9]*) return 0 ;; esac; [ ${#ang} -le 4 ] || return 0 ;; esac
            evt_add "turn.$ty.$ang" 1
            return 0 ;;
        aaconn)
            for w in "$cdpi" "$cbuf" "$cval" "$cask" "$cw" "$cch" "$cmode"; do
                case "$w" in ''|-) continue ;; esac
                case "$w" in *[!0-9]*) return 0 ;; esac
                [ ${#w} -le 4 ] || return 0
            done
            case "$cwhat" in
                start) [ -n "$cdpi" ] && [ -n "$cbuf" ] || return 0; evt_add "aaconn.start.$cdpi.$cbuf" 1 ;;
                dpi) [ -n "$cval" ] && [ -n "$cask" ] && [ -n "$cw" ] || return 0; evt_add "aaconn.dpi.$cval.$cask.$cw" 1 ;;
                buf) [ -n "$cval" ] && [ -n "$cask" ] && [ -n "$cch" ] && [ -n "$cmode" ] || return 0; evt_add "aaconn.buf.$cval.$cask.$cch.$cmode" 1 ;;
            esac
            return 0 ;;
        aaend)
            case "$wh" in status|release|stop) ;; *) return 0 ;; esac
            case "$st" in -) ;; ''|*[!0-9]*) return 0 ;; *) [ ${#st} -le 2 ] || return 0 ;; esac
            case "$had" in 0|1) ;; *) return 0 ;; esac
            evt_add "aaend.$wh.$st.$had" 1
            return 0 ;;
        vals)   # 0.3.17: the value slots read, per slot and answer (no phone: not tied to a projection)
            case "$slot" in a|l|r|s|w|x) ;; *) return 0 ;; esac
            case "$got" in 0|1) ;; *) return 0 ;; esac
            evt_add "vals.$slot.got$got" 1
            return 0 ;;
        textcmp)   # 0.3.19: the HUD frame's road name against the cluster's: same, prefix (the maneuver word in front) or diff; cap = the frame text was clipped; rep = a text ends in a doubled block; bad = a replacement / control character (no phone, no text)
            case "$res" in same|prefix|diff) ;; *) return 0 ;; esac
            case "$tcap" in 0|1) ;; *) return 0 ;; esac
            case "$thr$tcr$thb$tcb" in [01][01][01][01]) ;; *) return 0 ;; esac
            rp=0; [ "$thr" = 1 ] || [ "$tcr" = 1 ] && rp=1
            bd=0; [ "$thb" = 1 ] || [ "$tcb" = 1 ] && bd=1
            evt_add "textcmp.$res.$tcap.$rp.$bd" 1
            return 0 ;;
        facility)   # 0.3.13: the facility pictures drawn, per picture number and phone (0.7.1: 178 toll booth, 183 rest area, and Android Auto's proj=aa: Word.java sends them)
            case "$pic" in 81|82|84|85|87|88|90|91|178|183) ;; *) return 0 ;; esac
            case "$proj" in cp|aa) ;; *) return 0 ;; esac
            evt_add "facility.$pic.$proj" 1
            return 0 ;;
        release)   # 0.3.12: how often the passed-maneuver rule fires (would: switch off, done: switch on), per phone
            case "$rel" in would|done) ;; *) return 0 ;; esac
            case "$proj" in cp|aa) ;; *) return 0 ;; esac
            evt_add "release.$rel.$proj" 1
            [ "$lane" = 1 ] && evt_add "release.$rel.$proj.lane" 1   # 0.3.13: a lane picture was (would be / was) cleared with it
            [ "$why" = nostep ] && evt_add "release.$rel.$proj.nostep" 1   # next batch: the phone said no current turn (Leafia holds the legacy events for the wait, 1 s by default; release.<rel>.aa itself counts both rules), not the speed rule
            return 0 ;;
        arspeed)
            case "$res" in ok|fail) evt_add "arspeed.$res" 1 ;; esac
            return 0 ;;
        outsum)   # 0.3.21 / 0.8.4: frames=<n> dir= hudpic= text= end= rej= late= pass= back= fclr=: each number added to out.<proj>.<what> (a number of 1..6 digits; 0 adds nothing)
            case "$proj" in cp|aa) ;; *) return 0 ;; esac
            for w in $rest; do
                case "$w" in frames=*|dir=*|hudpic=*|text=*|end=*|rej=*|late=*|pass=*|back=*|fclr=*|wait=*) ;; *) continue ;; esac
                n=${w#*=}
                case "$n" in ''|*[!0-9]*) continue ;; esac
                [ ${#n} -le 6 ] || continue
                [ "$n" -gt 0 ] || continue
                evt_add "out.$proj.${w%%=*}" "$n"
            done
            return 0 ;;
        effsum)   # porter redesign 4.9: report-only effect check sums added to eff.<proj>.<what> (1..6 digits; 0 adds nothing)
            case "$proj" in cp|aa) ;; *) return 0 ;; esac
            for w in $rest; do
                case "$w" in in=*|out=*|skip=*|badturn=*|baddist=*|badunit=*|zero=*|bad=*) ;; *) continue ;; esac
                n=${w#*=}
                case "$n" in ''|*[!0-9]*) continue ;; esac
                [ ${#n} -le 6 ] || continue
                [ "$n" -gt 0 ] || continue
                evt_add "eff.$proj.${w%%=*}" "$n"
            done
            return 0 ;;
        cpscale)   # 1.0.4 (6z.12): CarPlay smaller scaling telemetry; immediate outbox line on auto-revert (req #1/#2)
            case "$cw" in ''|*[!0-9]*) cw=0 ;; esac
            case "$ch" in ''|*[!0-9]*) ch=0 ;; esac
            case "$cpct" in 100|80|70|50) ;; *) return 0 ;; esac
            case "$ceff" in 100|80|70|50) ;; *) return 0 ;; esac
            case "$cspl" in 0|1) ;; *) cspl=0 ;; esac
            case "$res" in ok|ok_kill|reverted|norevert_seen|norevert_nostock) ;; *) return 0 ;; esac
            evt_add "cpscale.${cw}.${cpct}.${ceff}.${cspl}.${res}" 1
            if [ "$res" = reverted ]; then
                local box=$R/data/local/tmp/jmk-map-menu/outbox ts tmp name cwhy=
                case "$why" in failed|finalized|process_died) cwhy=" why=$why" ;; esac
                if [ -d "$box" ]; then
                    ts=$(date +%s); tmp=$box/.$ID-hud-$$.tmp; name=$box/$ID-hud-$ts-cpscale-rev.json
                    evt_emit_line "{\"kind\":\"jmk-report\",\"type\":\"hud\",\"app\":\"$ID\",\"ver\":\"$VER\",\"msg\":\"hud cp scale reverted\",\"detail\":\"w=$cw h=$ch pct=$cpct eff=$ceff split=$cspl res=$res$cwhy ver=$VER\",\"at\":${ts}000}" > "$tmp" 2>/dev/null && { chmod 0644 "$tmp"; mv "$tmp" "$name"; } || rm -f "$tmp"
                fi
            fi
            return 0 ;;
        aastep)   # 0.6.5: one count per answer kind, Android Auto only
            [ "$proj" = aa ] || return 0
            case "$why" in orig|stale|t12|t36|nomatch|off|err) evt_add "aastep.$why" 1 ;; esac
            return 0 ;;
        aasum)   # 0.6.5: e2= e14= turn= d= opened= held= added to aastep.<what> (1..6 digits; 0 adds nothing); gapd= (metres, may be negative) as one bucket
            [ "$proj" = aa ] || return 0
            for w in $rest; do
                case "$w" in e2=*|e14=*|turn=*|d=*|opened=*|held=*) ;; gapd=*) gapd_bucket "${w#gapd=}"; continue ;; *) continue ;; esac
                n=${w#*=}
                case "$n" in ''|*[!0-9]*) continue ;; esac
                [ ${#n} -le 6 ] || continue
                [ "$n" -gt 0 ] || continue
                evt_add "aastep.${w%%=*}" "$n"
            done
            return 0 ;;
        aafp)   # 0.6.5: api=<N|L> u2= u3= (kilometre / tenth units of 1..10 km) gap= (ms): one count per guidance under aafp.<api>.<tenth|whole|none>.<g20|g25|gx>
            [ "$proj" = aa ] || return 0
            local api= u2= u3= gp=
            for w in $rest; do case "$w" in api=*) api=${w#api=} ;; u2=*) u2=${w#u2=} ;; u3=*) u3=${w#u3=} ;; gap=*) gp=${w#gap=} ;; esac; done
            case "$api" in N|L) ;; *) return 0 ;; esac
            case "$u2$u3" in ''|*[!0-9]*) return 0 ;; esac
            [ ${#u2} -le 6 ] && [ ${#u3} -le 6 ] || return 0
            if [ "$u3" -gt "$u2" ]; then w=tenth; elif [ "$u2" -gt "$u3" ]; then w=whole; else w=none; fi
            case "$gp" in ''|*[!0-9]*) gp=gx ;; *) if [ ${#gp} -gt 6 ]; then gp=gx; elif [ "$gp" -ge 1800 ] && [ "$gp" -le 2200 ]; then gp=g20; elif [ "$gp" -ge 2300 ] && [ "$gp" -le 2700 ]; then gp=g25; else gp=gx; fi ;; esac
            evt_add "aafp.$api.$w.$gp" 1
            return 0 ;;
        resub)
            evt_plain "$res" || res=err
            evt_add "resub.$res" 1
            [ "$why" = delay ] && evt_add "resub.delay.$res" 1
            return 0 ;;
        resubfirst)
            case "$ms" in ''|*[!0-9]*) return 0 ;; esac
            [ ${#ms} -le 9 ] || ms=999999999
            if [ "$ms" -lt 250 ]; then bk=lt250; elif [ "$ms" -lt 500 ]; then bk=lt500; elif [ "$ms" -lt 1000 ]; then bk=lt1000
            elif [ "$ms" -lt 2000 ]; then bk=lt2000; elif [ "$ms" -lt 5000 ]; then bk=lt5000; else bk=ge5000; fi
            evt_add "resubfirst.$bk" 1
            return 0 ;;
    esac
    if [ "$kind" = raw ]; then
        evt_plain "$lay" || lay=-
        case "$res" in
            ok) evt_add "raw.ok.$lay" 1 ;;
            bad) evt_plain "$why" || why=-; evt_add "raw.bad.${why:--}" 1 ;;
        esac
        return 0
    fi
    if [ "$kind" = end ]; then
        evt_plain "$why" || return 0
        key=end.$why.$proj
        if [ "$why" = other ]; then evt_plain "${trig:-unknown}" || trig=unknown; key=$key.${trig:-unknown}; fi
        evt_add "$key" 1
    else
        evt_plain "$app" || app=unknown
        evt_add "lanes.$app.$proj" "$n"
    fi
}
# the day's counters of one kind -> the lines of one report: evt_lines <day dir> <end|lanes|turn|resub>
evt_lines() {
    local f k rest n why proj trig app t a
    if [ "$2" = text ]; then
        for f in "$1"/text.*; do
            [ -f "$f" ] || continue
            k=${f##*/}; rest=${k#text.}
            t=${rest%%.*}; rest=${rest#*.}; a=${rest%%.*}; rest=${rest#*.}
            echo "site=$t chars=$a utf16=${rest%%.*} utf8=${rest#*.}"
        done
        return 0
    fi
    if [ "$2" = aaconn ]; then
        for f in "$1"/aaconn.*; do
            [ -f "$f" ] || continue
            n=; read -r n < "$f"
            case "$n" in ''|*[!0-9]*) continue ;; esac
            k=${f##*/}; rest=${k#aaconn.}
            t=${rest%%.*}; rest=${rest#*.}
            case "$t" in
                start) echo "what=start dpi=${rest%%.*} buf=${rest#*.} n=$n" ;;
                dpi) a=${rest%%.*}; rest=${rest#*.}; echo "what=dpi val=$a asked=${rest%%.*} w=${rest#*.} n=$n" ;;
                buf) a=${rest%%.*}; rest=${rest#*.}; why=${rest%%.*}; rest=${rest#*.}; echo "what=buf val=$a asked=$why ch=${rest%%.*} mode=${rest#*.} n=$n" ;;
            esac
        done
        return 0
    fi
    if [ "$2" = aaend ]; then
        for f in "$1"/aaend.*; do
            [ -f "$f" ] || continue
            n=; read -r n < "$f"
            case "$n" in ''|*[!0-9]*) continue ;; esac
            k=${f##*/}; rest=${k#aaend.}
            t=${rest%%.*}; rest=${rest#*.}; a=${rest%%.*}; rest=${rest#*.}
            echo "where=$t st=$a had=$rest n=$n"
        done
        return 0
    fi
    if [ "$2" = arspeed ]; then
        for f in "$1"/arspeed.*; do
            [ -f "$f" ] || continue
            n=; read -r n < "$f"
            case "$n" in ''|*[!0-9]*) continue ;; esac
            k=${f##*/}
            echo "res=${k#arspeed.} n=$n"
        done
        return 0
    fi
    if [ "$2" = resub ]; then
        for f in "$1"/resub.* "$1"/resubfirst.*; do
            [ -f "$f" ] || continue
            n=; read -r n < "$f"
            case "$n" in ''|*[!0-9]*) continue ;; esac
            k=${f##*/}
            case "$k" in
                resub.*) echo "res=${k#resub.} n=$n" ;;
                resubfirst.*) echo "first=${k#resubfirst.} n=$n" ;;
            esac
        done
        return 0
    fi
    for f in "$1"/$2.*; do
        [ -f "$f" ] || continue
        n=; read -r n < "$f"
        case "$n" in ''|*[!0-9]*) continue ;; esac
        k=${f##*/}; rest=${k#*.}
        if [ "$2" = turn ]; then
            t=${rest%%.*}; a=${rest#*.}
            echo "type=$t angle=$a n=$n"
        elif [ "$2" = desc ]; then
            t=${rest%%.*}; rest=${rest#*.}
            case "$rest" in
                *.*.*.*) a=${rest%%.*}; rest=${rest#*.}; road_app=${rest%%.*}; rest=${rest#*.}; ty_=${rest%%.*}; echo "kind=$t road=$a app=$road_app type=$ty_ angle=${rest#*.} n=$n" ;;   # 0.3.10: kind.road.app.type.angle
                *) echo "kind=$t type=${rest%%.*} angle=${rest#*.} n=$n" ;;   # 0.3.9: kind.type.angle
            esac
        elif [ "$2" = gdur ]; then
            echo "proj=$rest s=$n"
        elif [ "$2" = slsh ]; then
            sp_=${rest%%.*}; rest=${rest#*.}; se_=${rest%%.*}; rest=${rest#*.}; sa_=${rest%%.*}; rest=${rest#*.}; sb_=${rest%%.*}
            echo "path=$sp_ eng=$se_ app=$sa_ b=$sb_ r=${rest#*.} n=$n"
        elif [ "$2" = slhold ]; then
            echo "end=${rest%%.*} last=${rest#*.} n=$n"
        elif [ "$2" = lstale ]; then
            case "$rest" in cp) echo "proj=$rest n=$n" ;; *) echo "what=$rest n=$n" ;; esac   # 0.3.22: lstale.<held|replay|expire|drop> are the lane hold's counts
        elif [ "$2" = vals ]; then
            echo "slot=${rest%%.*} got=${rest#*.got} n=$n"
        elif [ "$2" = out ]; then
            echo "proj=${rest%%.*} what=${rest#*.} n=$n"
        elif [ "$2" = eff ]; then
            echo "proj=${rest%%.*} what=${rest#*.} n=$n"
        elif [ "$2" = cpscale ]; then
            cs_=${rest#*.}; cp_=${cs_#*.}; ce_=${cp_#*.}; csp_=${ce_#*.}
            echo "w=${rest%%.*} pct=${cs_%%.*} eff=${cp_%%.*} split=${ce_%%.*} res=${csp_} n=$n"
        elif [ "$2" = aastep ]; then
            case "$rest" in gapd.*) echo "gapd=${rest#gapd.} n=$n" ;; *) echo "what=$rest n=$n" ;; esac   # 0.6.5: aastep.<why|e2|e14|turn|d|opened|held> and aastep.gapd.<near|above|below>
        elif [ "$2" = aafp ]; then
            a_=${rest#*.}; echo "api=${rest%%.*} unit=${a_%%.*} gap=${a_#*.} n=$n"   # 0.6.5: aafp.<N|L>.<tenth|whole|none>.<g20|g25|gx>
        elif [ "$2" = xcls ]; then
            xs_=${rest#*.}; xf_=${xs_#*.}; echo "src=${rest%%.*} chars=${xs_%%.*} first=${xf_%%.*} last=${xf_#*.} n=$n"
        elif [ "$2" = xchk ]; then
            xr_=${rest#*.}; echo "res=${rest%%.*} d=$xr_ n=$n"
        elif [ "$2" = textcmp ]; then
            tc_=${rest#*.}; tr_=${tc_#*.}; echo "res=${rest%%.*} cap=${tc_%%.*} rep=${tr_%%.*} bad=${tr_#*.} n=$n"
        elif [ "$2" = facility ]; then
            echo "pic=${rest%%.*} proj=${rest#*.} n=$n"
        elif [ "$2" = release ]; then
            rl_=${rest#*.}
            case "$rl_" in
                *.lane) echo "what=${rest%%.*} proj=${rl_%.lane} lane=1 n=$n" ;;
                *.nostep) echo "what=${rest%%.*} proj=${rl_%.nostep} why=nostep n=$n" ;;   # next batch: the phone's no-current-turn blank
                *) echo "what=${rest%%.*} proj=$rl_ n=$n" ;;
            esac
        elif [ "$2" = end ]; then
            why=${rest%%.*}; rest=${rest#*.}; proj=${rest%%.*}; trig=; case "$rest" in *.*) trig=${rest#*.} ;; esac
            echo "why=$why proj=$proj${trig:+ trig=$trig} n=$n"
        else
            app=${rest%%.*}; proj=${rest#*.}
            echo "app=$app proj=$proj n=$n"
        fi
    done
    [ "$2" != slsh ] || evt_slsh_more "$1"
}
# the raw lane messages of the day as one line: raw_ok=<n> raw_bad=<n> bad_why=<the most frequent reason|-> layout=<the layout that matched most|->
evt_raw_summary() {
    local f k n ok=0 bad=0 bw=- bn=0 lay=- ln=0
    for f in "$1"/raw.ok.*; do
        [ -f "$f" ] || continue
        n=; read -r n < "$f"; case "$n" in ''|*[!0-9]*) continue ;; esac
        ok=$((ok + n)); k=${f##*/}; k=${k#raw.ok.}
        [ $n -gt $ln ] && { ln=$n; lay=$k; }
    done
    for f in "$1"/raw.bad.*; do
        [ -f "$f" ] || continue
        n=; read -r n < "$f"; case "$n" in ''|*[!0-9]*) continue ;; esac
        bad=$((bad + n)); k=${f##*/}; k=${k#raw.bad.}
        [ $n -gt $bn ] && { bn=$n; bw=$k; }
    done
    [ $((ok + bad)) -gt 0 ] && echo "raw_ok=$ok raw_bad=$bad bad_why=$bw layout=$lay"
}
# evt_send <day YYYYMMDD> <end|lanes> <lines>: the one report file of that kind and day; false when the outbox is not there
evt_send() {
    local box=$R/data/local/tmp/jmk-map-menu/outbox day=$1 kind=$2 lines=$3 d y mm dd msg tmp name l body=
    [ -d "$box" ] || return 1
    case "$VER" in ''|*[!0-9.]*) return 1 ;; esac
    y=${day%????}; mm=${day#????}; dd=${mm#??}; mm=${mm%??}; d=$y-$mm-$dd
    case "$kind" in end) msg="hud: tbt end" ;; lanes) msg="cp lanes: 0x5204 seen" ;; turn) msg="cp turn: types seen" ;; desc) msg="cp desc: kinds" ;; release) msg="hud release: passed maneuver" ;; facility) msg="hud facility: pictures drawn" ;; textcmp) msg="hud text compare" ;; xchk) msg="hud cluster text check" ;; xcls) msg="hud cluster text ends" ;; out) msg="hud out checks" ;; eff) msg="hud effect check" ;; cpscale) msg="hud cp scale" ;; aastep) msg="aa primary step" ;; aafp) msg="aa phone fingerprint" ;; vals) msg="hud values: slots read" ;; gdur) msg="hud guidance: seconds" ;; lstale) msg="cp lane: stale clears" ;; slsh) msg="hud slanes shadow" ;; slhold) msg="hud lane hold" ;; resub) msg="cp resub: route guidance" ;; arspeed) msg="ar window: speed reader" ;; aaend) msg="aa end: events" ;; aaconn) msg="aa connection settings" ;; text) msg="text lengths" ;; trig) msg="capture triggers" ;; *) return 1 ;; esac
    local _nl='
' _rem=$lines
    while [ -n "$_rem" ]; do
        case "$_rem" in *"$_nl"*) l=${_rem%%"$_nl"*}; _rem=${_rem#*"$_nl"} ;; *) l=$_rem; _rem= ;; esac
        [ -n "$l" ] && body="$body\\n$l"
    done
    name=$box/$ID-hud-$day-$kind.json
    tmp=$box/.$ID-hud-$$.tmp
    evt_emit_line "{\"kind\":\"jmk-report\",\"type\":\"hud\",\"app\":\"$ID\",\"ver\":\"$VER\",\"msg\":\"$msg\",\"detail\":\"day=$d ver=$VER$body\",\"period\":\"$day\",\"at\":$(date +%s)000}" > "$tmp" 2>/dev/null || { rm -f "$tmp"; return 1; }
    chmod 0644 "$tmp"
    mv "$tmp" "$name"
}
# evt_flush: every day before today. Per kind: no marker -> write the report and the marker; marker and the file still in the outbox -> MAP has not taken it, wait;
# marker and the file gone -> MAP took it (sent, or dropped as a duplicate): the counters of that kind go
evt_flush() {
    local today dd day kind f l lines box=$R/data/local/tmp/jmk-map-menu/outbox
    today=$(evt_day) || return 0
    [ -d "$EVT_DIR" ] || return 0
    [ -d "$box" ] || return 0
    for dd in "$EVT_DIR"/*; do
        [ -d "$dd" ] || continue
        day=${dd##*/}
        case "$day" in ''|*[!0-9]*|seen) continue ;; esac
        [ "$day" -lt "$today" ] || continue
        for kind in end lanes turn desc resub arspeed aaend aaconn text trig release facility vals textcmp xchk xcls out eff cpscale aastep aafp gdur lstale slsh slhold; do
            if [ -f "$dd/.sent-$kind" ]; then
                [ -f "$box/$ID-hud-$day-$kind.json" ] && continue
                for f in "$dd"/$kind.*; do [ -f "$f" ] && rm -f "$f"; done
                [ $kind != resub ] || for f in "$dd"/resubfirst.*; do [ -f "$f" ] && rm -f "$f"; done
                [ $kind != slsh ] || for f in "$dd"/slsh+.* "$dd"/slshd.*; do [ -f "$f" ] && rm -f "$f"; done
                [ $kind != lanes ] || for f in "$dd"/raw.*; do [ -f "$f" ] && rm -f "$f"; done
                rm -f "$dd/.sent-$kind"
                continue
            fi
            lines=$(evt_lines "$dd" $kind)
            case $kind in xchk|xcls) [ -z "$lines" ] || lines="product=$(getprop ro.build.product)
$lines" ;; esac
            if [ $kind = lanes ]; then l=$(evt_raw_summary "$dd"); [ -z "$l" ] || lines="${lines:+$lines
}$l"; fi
            [ -n "$lines" ] || continue
            if evt_send "$day" $kind "$lines"; then : > "$dd/.sent-$kind"; fi
        done
        for f in "$dd"/* "$dd"/.sent-*; do [ -f "$f" ] && continue 2; done
        rmdir "$dd" 2>/dev/null
    done
}
# the reader: ONE logcat child behind a read loop; JMK_HUD_EVT_CMD replaces the command in the tests. Both pids are kept: the outer subshell and logcat itself.
evt_pid_alive() { case "$1" in ''|*[!0-9]*) return 1 ;; esac; kill -0 "$1" 2>/dev/null; }
evt_reader_alive() {
    local pid
    [ -f "$EVT_PID" ] || return 1
    read -r pid < "$EVT_PID" || return 1
    evt_pid_alive "$pid" || return 1
    [ -n "$R" ] || grep -q 'svc/hud.sh' "/proc/$pid/cmdline" 2>/dev/null   # on the car: that pid is still our service's subshell (a pid of an earlier boot may belong to anything)
}
# xc_line <one logcat line of the stock cluster service (tag ClusterService)>: the length of the road name the stock service says it got ("updateTPCrossroadName()::crossroadname is <text>") against
# the length our "Text: cross" line gave for the same step (0.3.19, GitHub #8). Only a LENGTH is kept: the text is measured in memory and never written, logged or counted; the line never reaches the ring.
# A line is compared once, and only when a "Text: cross" line came 3 s before (the length did not change = no new "Text: cross" line = no sample). Count key xchk.<eq|short|long>.<difference, -9..9 or far>.
# The difference is in characters when the shell counts characters and in UTF-8 bytes when it counts bytes (told by a three-byte test character).
# 0.3.21 (GitHub #8, a MEASUREMENT only: no padding, no fix): the ends of every such line, ours and not ours. Kept: the character count, the class of the first and of the last character
# (hangul / digit / space / control / other; in a shell that counts bytes a character is its lead byte, hangul = lead byte EA..ED). src=jmk: a "Text: cross" line of ours came within 3 s
# before (our CarPlay / Android Auto call); src=other: none did (the stock navigation's call). Key xcls.<src>.<chars, 99 = 99 or more>.<first>.<last>, at most 60 keys a day;
# report "hud cluster text ends": "product=<ro.build.product>" and lines "src= chars= first= last= n=". The text itself is never written, logged or counted.
XC_CTL=$'\x01\x02\x03\x04\x05\x06\x07\x08\x09\x0a\x0b\x0c\x0d\x0e\x0f\x10\x11\x12\x13\x14\x15\x16\x17\x18\x19\x1a\x1b\x1c\x1d\x1e\x1f\x7f'
XC_CONT=$'\x80\x81\x82\x83\x84\x85\x86\x87\x88\x89\x8a\x8b\x8c\x8d\x8e\x8f\x90\x91\x92\x93\x94\x95\x96\x97\x98\x99\x9a\x9b\x9c\x9d\x9e\x9f\xa0\xa1\xa2\xa3\xa4\xa5\xa6\xa7\xa8\xa9\xaa\xab\xac\xad\xae\xaf\xb0\xb1\xb2\xb3\xb4\xb5\xb6\xb7\xb8\xb9\xba\xbb\xbc\xbd\xbe\xbf'
xc_class() {   # xc_class <one character (or its lead byte)> -> XC_K
    case "$1" in
        [0-9]) XC_K=digit; return 0 ;;
        ' ') XC_K=space; return 0 ;;
    esac
    case "$XC_CTL" in *"$1"*) XC_K=control; return 0 ;; esac
    if [ "$XC_BYTES" = 1 ]; then
        case "$1" in $'\xea'|$'\xeb'|$'\xec'|$'\xed') XC_K=hangul; return 0 ;; esac
    else
        case "$1" in [가-힣]) XC_K=hangul; return 0 ;; esac
    fi
    XC_K=other
}
xc_ends() {    # xc_ends <text> -> XC_N (characters), XC_F, XC_L (classes; none for an empty text)
    local s=$1 b n=0
    XC_F=none; XC_L=none
    while [ -n "$s" ]; do
        b=${s%"${s#?}"}; s=${s#?}
        if [ "$XC_BYTES" = 1 ]; then case "$XC_CONT" in *"$b"*) continue ;; esac; fi
        n=$((n + 1)); xc_class "$b"
        [ $n = 1 ] && XC_F=$XC_K
        XC_L=$XC_K
        [ $n -lt 400 ] || break
    done
    XC_N=$n
}
xc_measure() {   # xc_measure <text> <jmk|other>
    local day f n=0 c b
    xc_ends "$1"
    c=$XC_N; [ "$c" -lt 99 ] || c=99
    day=$(evt_day) || return 0
    f=$EVT_DIR/$day/xcls.$2.$c.$XC_F.$XC_L
    if [ ! -f "$f" ]; then
        for b in "$EVT_DIR/$day"/xcls.*; do [ -f "$b" ] && n=$((n + 1)); done
        [ $n -lt 60 ] || return 0
    fi
    evt_add "xcls.$2.$c.$XC_F.$XC_L" 1
}
xc_line() {
    local t m probe d res src=other
    case "$1" in *"updateTPCrossroadName()::crossroadname is "*) ;; *) return 0 ;; esac
    probe=$'\xea\xb0\x80'
    XC_BYTES=0; [ ${#probe} = 3 ] && XC_BYTES=1
    [ -n "$XC_AT" ] && [ $((SECONDS - XC_AT)) -le 3 ] && src=jmk
    xc_measure "${1#*"crossroadname is "}" $src   # 0.3.21: before the length compare below, which takes only our own steps
    [ $src = jmk ] || return 0
    t=${1#*"crossroadname is "}
    m=${#t}
    if [ $XC_BYTES = 1 ]; then d=$((m - XC_U8)); else d=$((m - XC_CH)); fi
    XC_AT=
    if [ $d = 0 ]; then res=eq; elif [ $d -lt 0 ]; then res=short; else res=long; fi
    if [ $d -lt -9 ] || [ $d -gt 9 ]; then d=far; fi
    evt_day >/dev/null || return 0
    evt_add "xchk.$res.$d" 1
    return 0
}
# the one logcat command (0.3.19, GitHub #8): on a Seltos facelift (SP2PE) the same one child also reads the stock cluster service's debug line from the system buffer (xc_line); every other car reads what it read before
evt_logcat_cmd() {
    [ -z "$JMK_HUD_EVT_CMD" ] || { echo "$JMK_HUD_EVT_CMD"; return 0; }
    case "$(getprop ro.build.product)" in
        SP2PE.*) echo "logcat -v time -b main -b system -s JMKHUD:I ClusterService:D" ;;
        *) echo "logcat -v time -s JMKHUD:I" ;;
    esac
}
evt_reader_start() {
    evt_reader_alive && return 0          # never a second reader (an update that did not stop the old one, a double start)
    rm -f "$EVT_LPID"
    local cmd
    cmd=$(evt_logcat_cmd)
    ( ( $cmd 2>/dev/null & echo $! > "$EVT_LPID"; wait ) | while IFS= read -r l || [ -n "$l" ]; do case "$l" in *"/ClusterService"*) xc_line "$l" ;; *) ring_line "$l"; evt_line "$l" ;; esac; done ) &
    echo $! > "$EVT_PID"
}
# stop: logcat itself first (the read loop then ends on EOF), then the outer subshell; on the car a pid is only killed when its command line is ours
evt_kill_pid() {   # evt_kill_pid <pidfile> <word the command line must hold>
    local pid
    [ -f "$1" ] || return 0
    read -r pid < "$1"
    if evt_pid_alive "$pid"; then
        if [ -n "$R" ] || grep -q "$2" "/proc/$pid/cmdline" 2>/dev/null; then kill "$pid" 2>/dev/null; fi
    fi
    rm -f "$1"
}
evt_reader_stop() {
    local w=${JMK_HUD_EVT_CMD:-logcat}
    w=${w%% *}; w=${w##*/}
    evt_kill_pid "$EVT_LPID" "$w"
    evt_kill_pid "$EVT_PID" 'svc/hud.sh'
}
# at a new boot the seen marks of the old one go (a pid may come again)
evt_boot() {
    local b f
    mkdir -p "$EVT_SEEN" 2>/dev/null
    b=$(boot_token)
    [ -f "$EVT_DIR/boot" ] && read -r f < "$EVT_DIR/boot"
    [ "$f" = "$b" ] && return 0
    for f in "$EVT_SEEN"/*; do [ -f "$f" ] && rm -f "$f"; done
    echo "$b" > "$EVT_DIR/boot"
}
