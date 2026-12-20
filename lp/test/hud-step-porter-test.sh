#!/usr/bin/env bash
# tools/hud-step, the porter path (PROCESS-FLOWS 6t): hud-ask's plan says path=porter pack=<pack>; the step runs the shipped porter.jar with the car's dalvikvm, unpacks its .dz with
# PortCheck, dexopts, and checks the odex with PortCheck. FAKES stand in for hud-ask, dalvikvm's porter run, dexopt and lpatch (text files); PortCheck's dz is the REAL class (javac,
# the host JVM through the fake dalvikvm). What is tested is the step's own rule: every failure of the porter path is exit 10 with a reason and nothing in <out>; a table plan
# never touches the porter; a path this package does not know is exit 1. Run with sh and mksh (JMK_SH).
here="$(cd "$(dirname "$0")" && pwd)"; PK="$here/../package"; SRC="$here/../../src/porter"
# the shell under test must exist: a missing JMK_SH is a FAIL, never a quiet run under sh (PM 12-16: the car runs mksh, so the gate runs the suite under mksh too)
if [ -n "${JMK_SH:-}" ] && ! command -v "$JMK_SH" >/dev/null 2>&1; then echo "FAIL  JMK_SH=$JMK_SH is not installed: this suite must run under it"; echo "---- 0 passed, 1 failed"; exit 1; fi
echo "shell under test: ${JMK_SH:-sh} ($(command -v "${JMK_SH:-sh}"))"
WORK=$(mktemp -d "${TMPDIR:-/tmp}/jmk-hsport-test.XXXXXX"); trap 'rm -rf "$WORK"' EXIT
PASS=0; FAILN=0
ok() { echo "ok    $1"; PASS=$((PASS + 1)); }
fail() { echo "FAIL  $1${2:+: $2}"; FAILN=$((FAILN + 1)); }
check() { local n=$1; shift; if "$@"; then ok "$n"; else fail "$n"; fi; }
sum() { command md5 -r "$1" 2>/dev/null | { read -r a b; echo "$a"; } || md5sum "$1" | { read -r a b; echo "$a"; }; }
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
mkdir -p "$WORK/pc"
javac -source 7 -target 7 -Xlint:-options -nowarn -bootclasspath "$sdk/platforms/android-19/android.jar" -d "$WORK/pc" "$SRC/check/com/jmk/hud/porter/PortCheck.java" 2>/dev/null \
    || javac -d "$WORK/pc" "$SRC/check/com/jmk/hud/porter/PortCheck.java" || { echo "FAIL cannot compile PortCheck"; exit 1; }
# 0.7.1 fallback gate: the 0.7.0 (35838b65) hud-step and PortCheck, kept as they shipped (fixtures/porter-0.7.0; md5 pinned below, and the PortCheck source must build to 0.7.0's pcheck.jar)
FX=$here/fixtures/porter-0.7.0; mkdir -p "$WORK/pc070"
javac -source 7 -target 7 -Xlint:-options -nowarn -bootclasspath "$sdk/platforms/android-19/android.jar" -d "$WORK/pc070" "$FX/PortCheck.java" 2>/dev/null \
    || javac -d "$WORK/pc070" "$FX/PortCheck.java" || { echo "FAIL cannot compile the 0.7.0 PortCheck"; exit 1; }
R=$WORK/car; TL=$R/data/nemesis/apps/jmk-autoplay-hud/tools; AP=$R/data/nemesis/apps/jmk-autoplay
mkdir -p "$R/data/local/tmp/jmk-map-menu/outbox" "$TL/p" "$TL/porter/packs/HKMC_GPM/fp" "$TL/porter/packs/HKMC_GPM/delta" "$TL/porter/packs/HKMC_GPM/ref" "$AP/bin" "$R/system/bin" "$R/system/framework" "$R/data/local/tmp"
cp "$PK/tools/hud-step" "$PK/tools/port-report.sh" "$TL/"; printf '[nemesis]\npackage-version=9.9.9\n' > "$TL/../NEMESIS.data"
BOX=$R/data/local/tmp/jmk-map-menu/outbox
echo h26 > "$TL/p/set"; echo "patch" > "$TL/p/aaaaaaaaaaaa"
echo "PORTER JAR" > "$TL/porter/porter.jar"; shasum -a 256 "$TL/porter/porter.jar" | cut -c1-64 > "$TL/porter/porter.sha256"; echo "PCHECK JAR" > "$TL/porter/pcheck.jar"
printf 'pack=HKMC_GPM\napp=HKMC_GPM\nnew_classes=1\nunverified=\n' > "$TL/porter/packs/HKMC_GPM/jmk.meta"
echo "N Lcom/jmk/hud/X; com/jmk/hud/X.smali 1" > "$TL/porter/packs/HKMC_GPM/delta/HKMC_GPM.delta"; printf '# ours\nLcom/jmk/hud/X;\n' > "$TL/porter/packs/HKMC_GPM/ours.txt"; echo fp > "$TL/porter/packs/HKMC_GPM/fp/HKMC_GPM.zip"
mkdir -p "$TL/porter/packs/FAM/fam"; cp -R "$TL/porter/packs/HKMC_GPM/." "$TL/porter/packs/FAM/"; cp -R "$TL/porter/packs/HKMC_GPM" "$TL/porter/packs/FAM/fam/v040"; printf '# ours\nLcom/jmk/hud/X;\n' > "$TL/porter/packs/FAM/fam/v040/ours.txt"
cp -R "$TL/porter/packs/HKMC_GPM" "$TL/porter/packs/OTHER"; cp -R "$TL/porter/packs/HKMC_GPM" "$TL/porter/packs/UNV"; printf 'pack=UNV\napp=HKMC_GPM\nnew_classes=1\nunverified=Lcom/jmk/hud/X;,Lcom/jmk/hud/Y;\n' > "$TL/porter/packs/UNV/jmk.meta"; printf 'pack=OTHER\napp=HKMC_DiPO\n' > "$TL/porter/packs/OTHER/jmk.meta"
cat > "$WORK/lpatch" <<'L'
#!/bin/sh
case "$1" in
    delta) cp "$3" "$4"; echo "+${2##*/}" >> "$4" ;;
    zipadd) cat "$2" "$3" > "$4" ;;
esac
L
cat > "$R/system/bin/dexopt" <<'D'
#!/bin/bash
[ "$1" = --preopt ] || exit 0
case "$DEXOPT_MODE" in fail) exit 1 ;; esac
grep -q NPORT-DEXOPT-FAIL "$2" 2>/dev/null && exit 1   # 0.8.0 nport: a dex from the fake nport that dexopt must refuse
{ printf 'dey\n036\0'; cat "$2"; head -c 200 /dev/zero; } > "$3"; exit 0
D
# the fake dalvikvm: porter.jar -> FAKE_PORTER (ok: an NDZ1 of a small dex; refuse: exit 1 with porter's FAIL line; hang; crash: exit 134; baddz: a broken NDZ1);
# pcheck.jar -> the REAL PortCheck for "dz", FAKE_VERIFY (ok / fail) for "verify"; 0.7.1 "multi": each part as this fake answers that verb alone (one line in vm.log per VM start:
# the parts are not VM starts), FAKE_MULTI the ways it can fail: old (the REAL 0.7.0 PortCheck, fixtures/porter-0.7.0: no multi verb, usage, 2) / empty (no output, no part, 0) /
# exit1 (every part and the done line, but exit 1) / crash (134) / trunc (part 1 only, no done line) / missingpart (part 2's .rc missing, done line) / nodone (all parts, no done line) /
# badpart (part 2 exit 5) / hang (no cpu time: stopped at the guard)
cat > "$R/system/bin/dalvikvm" <<'V'
#!/bin/bash
[ -n "$FAKE_INNER" ] || echo "$ANDROID_DATA|ctx=$PORTER_JMK_CTX|$*" >> "$FAKE_VM_LOG"
while [ $# -gt 0 ] && [ "$1" != -cp ]; do shift; done; jar=$2; shift 2
case "$jar" in
    */porter.jar)
        shift; shift   # porter.Main device
        pk=$1 app=$2 in=$3 apk=$4 dz=$5 rep=$6
        case "$FAKE_PORTER" in
            refuse) echo "  identical 1/1"; echo "$app FAIL conflicts 1 refs_differ 0"; echo '{"conflicts": ["x"]}' > "$rep"; exit 1 ;;
            hang) sleep 30; exit 0 ;;
            slow) n=0; while [ $n -lt 4 ]; do n=$((n + 1)); mkdir -p "$JMK_HUD_TEST_ROOT/proc/$$"; echo "$$ (dalvikvm) R 1 1 1 0 -1 0 0 0 0 0 $((n * 50)) 3 0 0" > "$JMK_HUD_TEST_ROOT/proc/$$/stat"; sleep 1; done ;;   # 0.6.4: works on (cpu time grows) past the guard

            crash) echo "Aborted"; exit 134 ;;
            mem) m=$JMK_HUD_TEST_ROOT/proc; mkdir -p "$m/$$"; echo $$ > "${FAKE_VM_LOG%/*}/vm.pid"; sleep 1.2   # 0.6.7: MemFree and VmHWM change while it runs (the step reads them once a second)
                 for v in "200000 120000" "260000 180000" "250000 150000"; do set -- $v; printf 'MemTotal: 1000000 kB\nMemFree:  %s kB\n' "$1" > "$m/meminfo.t"; mv "$m/meminfo.t" "$m/meminfo"
                     printf 'Name:\tdalvikvm\nVmHWM:\t  %s kB\n' "$2" > "$m/$$/status"; sleep 1.5; done ;;
            baddz) printf 'NDZ1garbage' > "$dz"; echo '{}' > "$rep"; echo "$app ok"; exit 0 ;;
        esac
        python3 -I -c 'import sys, zlib, struct
d = b"dex\n035\0" + b"X" * 300
c = zlib.compressobj(9, zlib.DEFLATED, -15); z = c.compress(d) + c.flush()
open(sys.argv[1], "wb").write(b"NDZ1" + struct.pack("<III", zlib.crc32(d) & 0xffffffff, len(d), len(z)) + z)' "$dz"
        printf '{\n "head": %s,\n "ctx": %s,\n "conflicts": []\n}\n' "${FAKE_NHEAD:-0}" "${FAKE_NCTX:-0}" > "$rep"; echo "$app ok conflicts 0 refs_differ 0"; exit 0 ;;
    */pcheck.jar)
        shift   # the class name
        if [ "$1" = multi ]; then
            case "$FAKE_MULTI" in
                old) exec java -cp "$PCHECK_OLD_CLASSES" com.jmk.hud.porter.PortCheck "$@" ;;
                empty) exit 0 ;;
                crash) echo "Aborted"; exit 134 ;;
                hang) exec sleep 30 ;;
            esac
            d=$2; shift 2; n=0
            while [ $# -gt 0 ]; do
                seg=(); while [ $# -gt 0 ] && [ "$1" != -- ]; do seg+=("$1"); shift; done; [ $# -gt 0 ] && shift
                n=$((n + 1)); FAKE_INNER=1 "$0" -cp "$jar" com.jmk.hud.porter.PortCheck "${seg[@]}" > "$d/$n.out"; echo $? > "$d/$n.rc"
                [ "$FAKE_MULTI" = trunc ] && exit 0
            done
            case "$FAKE_MULTI" in nodone) exit 0 ;; badpart) echo 5 > "$d/2.rc" ;; missingpart) rm -f "$d/2.rc" ;; esac
            echo "porter-check: multi $n done"; [ "$FAKE_MULTI" = exit1 ] && exit 1; exit 0
        fi
        if [ "$1" = dz ] || [ "$1" = sha256 ]; then exec java -cp "$PCHECK_CLASSES" com.jmk.hud.porter.PortCheck "$@"; fi
        if [ "$1" = deps ]; then echo "porter-check: deps 1234abcd5678"; exit 0; fi   # 0.6.2 (the real rule: lp/test/portcheck-family-test.sh)
        if [ "$1" = family ]; then   # 0.6.2: FAKE_FAMILY names the family (the real rule is lp/test/portcheck-family-test.sh's)
            case "$FAKE_FAMILY" in none) echo "porter-check: FAIL family: none of the 2 fits this stock (base:lacks-La; v040:lacks-Lb;)"; exit 1 ;; esac
            echo "porter-check: family ${FAKE_FAMILY:-base}"; exit 0
        fi
        if [ "$FAKE_VERIFY" = fail ]; then echo "porter-check: FAIL 1 of our classes are not preverified (not preverified Lcom/jmk/hud/X;)"; exit 1; fi
        echo "porter-check: ok classes=10+1 deps=16 unverified_known=0"; exit 0 ;;
esac
exit 99
V
cat > "$AP/bin/hud-ask" <<'H'
#!/bin/sh
echo "$@" >> "$FAKE_LOG"
verb=$1; shift; set=$1; shift; mode=$1; name=$2; in=$3; out=$4; work=
case "$verb" in
    portok) case "$FAKE_PORTOK" in slow) echo $$ > "${FAKE_LOG%/*}/ask.pid"; sleep 4; echo "portok=yes"; exit 0 ;; running) echo "port mark: $mode running"; echo "portok=no why=running (another run of this boot holds the mark)"; exit 10 ;; interrupted) echo "port mark: $mode interrupted"; echo "portok=no why=interrupted (a port of this stock did not end before a boot)"; exit 10 ;; no) echo "port switch: $mode off:list"; echo "portok=no why=switched off by the server (list)"; exit 10 ;; esac; echo "portok=yes"; exit 0 ;;
    odexcheck) echo "odexcheck-args $set $*" >> "$FAKE_LOG"; grep -q NPORT-ODEX-MISS "$mode" 2>/dev/null && { echo "odex=miss why=the nport marker class is not preverified"; exit 10; }; case "$FAKE_VERIFY" in fail) echo "odex=miss why=our class Lcom/jmk/hud/X; is not preverified"; exit 10 ;; esac; echo "odex=ok"; exit 0 ;;
    portrec) case "$FAKE_PORTREC" in mute) exit 71 ;; slow) sleep 1.5 ;; esac; echo "portrec=ok"; exit 0 ;;
    ports) case "$FAKE_PORTS" in off) echo "port libx.so mounted=1 state=applied sw=off:list"; echo "ports=off:HKMC_GPM.odex,libx.so"; exit 13 ;; esac; echo "ports=ok"; exit 0 ;;
    port) case "$FAKE_SOPORT" in pass) echo "do=pass why=no recipe applies to $name"; exit 10 ;; refuse) echo "do=refuse why=the recipe x.r2 is not in the add-on's tools"; exit 1 ;; mute) exit 71 ;; esac
          echo "SO" > "$out"; echo "port ok $name x size=3 md5=y"; echo "do=written"; exit 0 ;;
esac
while [ $# -gt 0 ]; do [ "$1" = --work ] && work=$2; shift; done
case "$mode" in lib|recipes) echo "port switch: $name on"; echo "port=x"; echo "want=none"; echo do=port; exit 0 ;; esac
case "$FAKE_MODE" in slowplan) sleep 1.5 ;; esac
echo "APK" > "$work/stock.apk"
case "$FAKE_MODE" in
    table) echo "DEX" > "$work/d.$name"; echo "delta=aaaaaaaaaaaa"; echo "want=$FAKE_WANT"; echo "dex=$work/d.$name"; echo "apk=$work/stock.apk"; echo do=build; exit 0 ;;
    strange) echo "apk=$work/stock.apk"; echo do=whatever; exit 0 ;;
    nopack) echo "apk=$work/stock.apk"; echo do=port; exit 0 ;;
esac
echo "choose profile=none (the stock code is in no table line)"; [ -z "$FAKE_CTX" ] || echo "ctx=$FAKE_CTX"; echo "pack=${FAKE_PACK:-HKMC_GPM}"; echo "part=partA"; echo "apk=$work/stock.apk"; echo do=port; exit 0
H
chmod +x "$WORK/lpatch" "$R/system/bin/dexopt" "$R/system/bin/dalvikvm" "$AP/bin/hud-ask" "$TL/hud-step"
printf 'md5() { command md5 -r "$1" 2>/dev/null; }\ngetprop() { [ "$1" = ro.build.product ] && echo TESTCAR.KOR.0000.V040.001.261103; }\n' > "$WORK/shims"
echo "STOCK ODEX" > "$WORK/in.odex"
LOGF=$R/data/nemesis/livepatch-jmk-autoplay-hud.log
run() {   # run <mode> <name>: OUT, RC, $WORK/out
    rm -f "$WORK/out"; : > "$WORK/fake.log"; : > "$WORK/vm.log"; rm -f "$LOGF"
    OUT=$(env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=2 JMK_HUD_ASK_GUARD2=3 JMK_PORTER_GUARD=${GUARD:-20} FAKE_LOG=$WORK/fake.log FAKE_VM_LOG=$WORK/vm.log \
        PCHECK_CLASSES=$WORK/pc FAKE_MODE="${FAKE_MODE:-}" FAKE_WANT="${FAKE_WANT:-}" FAKE_PACK="${FAKE_PACK:-}" FAKE_PORTER="${FAKE_PORTER:-}" FAKE_VERIFY="${FAKE_VERIFY:-}" FAKE_SOPORT="${FAKE_SOPORT:-}" FAKE_PORTS="${FAKE_PORTS:-}" FAKE_PORTOK="${FAKE_PORTOK:-}" FAKE_PORTREC="${FAKE_PORTREC:-}" FAKE_CTX="${FAKE_CTX:-}" FAKE_NCTX="${FAKE_NCTX:-}" FAKE_NHEAD="${FAKE_NHEAD:-}" FAKE_FAMILY="${FAKE_FAMILY:-}" DEXOPT_MODE="${DEXOPT_MODE:-}" \
        FAKE_MULTI="${FAKE_MULTI:-}" PCHECK_OLD_CLASSES=$WORK/pc070 JMK_PC_GUARD=${PCGUARD:-120} FAKE_NPORT="${FAKE_NPORT:-}" FAKE_NPORT_LOG=$WORK/nport.log JMK_NPORT_GUARD=${NGUARD:-60} JMK_NPORT_WALL=${NWALL:-120} ${RUNSH:-${JMK_SH:-sh}} "$TL/${HS:-hud-step}" "$1" "$2" "$WORK/in.odex" "$WORK/out" 2>&1); RC=$?
}
has() { case "$OUT" in *"$1"*) return 0 ;; esac; return 1; }
logs() { grep -q "$1" "$LOGF" 2>/dev/null; }

run odex HKMC_GPM
check "porter plan, port ok, check ok: exit 0 and an odex written" test $RC = 0 -a -s "$WORK/out"
check "  the odex holds the dex PortCheck unpacked from porter's NDZ1 (real class)" grep -q "XXXXXXXX" "$WORK/out"
check "  the log: porter path, ported, built by porter with PortCheck's words" bash -c "grep -q 'porter path: HKMC_GPM with pack HKMC_GPM' '$LOGF' && grep -q 'porter ported HKMC_GPM' '$LOGF' && grep -q 'built HKMC_GPM.odex by porter (pack HKMC_GPM, odexcheck ok, code ' '$LOGF'"
check "  porter ran as NEMESIS runs it: device <pack> <App> <in> <apk> <dz> <report> <framework>, a private ANDROID_DATA, -Xmx512m" \
    bash -c "grep -q 'jmk-hud-step.*/ad|ctx=1|-Xmx512m -XX:HeapMinFree=16m -XX:HeapMaxFree=128m -cp $TL/porter/porter.jar porter.Main device $TL/porter/packs/HKMC_GPM HKMC_GPM $WORK/in.odex ' '$WORK/vm.log'"
IN8=$(sum "$WORK/in.odex" | cut -c1-8); INM=$(sum "$WORK/in.odex")
RJ=$BOX/jmk-autoplay-hud-install-port-hkmc-gpm-0-$IN8.json
FAKE_PORTREC=mute run odex HKMC_GPM
check "  portrec gives no answer: this package's own report: install: port-hkmc-gpm-0-<in8>, the field-watch detail (app pack rc in out set mode sw), the version" bash -c "grep -q '\"msg\":\"install: port-hkmc-gpm-0-$IN8\"' '$RJ' && grep -q '\"ver\":\"9.9.9\"' '$RJ' && grep -q '\"app\":\"jmk-autoplay-hud\"' '$RJ' && grep -qE '\"detail\":\"app=HKMC_GPM pack=HKMC_GPM rc=0 in=$INM out=[0-9a-f]{32} set=h26 mode=odex fam=base ctx=on sw=on key=- fw=TESTCAR.KOR.0000.V040.001.261103 eng=porter\+p:[0-9a-f]{8} deps=1234abcd5678\"' '$RJ'"
FAKE_PORTREC=mute rm -f "$BOX"/* "$R/data/nemesis/jmk-autoplay-hud.reported"; run odex HKMC_GPM; check "  portrec answers: no report of this package's own (AutoPlay's PortWatch reports it)" bash -c "[ -z \"\$(ls '$BOX')\" ]"
check "  the port record: 'HKMC_GPM 0 HKMC_GPM <epoch> n <in> <out> h26 <hud-ask's part>' (n = not mounted yet, 12-18 decisions a8e970b5; the service fills the fifth word)" grep -qE "^HKMC_GPM 0 HKMC_GPM [0-9]+ n $INM [0-9a-f]{32} h26 partA odex fam=base ctx=on key=- fw=TESTCAR.KOR.0000.V040.001.261103 eng=porter\+p:[0-9a-f]{8} deps=1234abcd5678\$" "$R/data/nemesis/jmk-autoplay-hud.ports"
check "  hud-ask odexcheck got exactly <in> <out> --ours <the pack's ours.txt> (strict: no --allow, no --work)" bash -c "grep -qx 'odexcheck-args $WORK/in.odex $WORK/out --ours $TL/porter/packs/HKMC_GPM/ours.txt' '$WORK/fake.log'"
check "  portok asked first with the stock code md5, portrec after with kind app, pkg, procs, pack" bash -c "grep -q '^portok h26 HKMC_GPM --in [0-9a-f]\{32\} --recipe HKMC_GPM --work' '$WORK/fake.log' && grep -q '^portrec h26 HKMC_GPM 0 --kind app --path /system/app/HKMC_GPM.odex --pkg jmk-autoplay-hud --procs com.google.android.projection.sink --in [0-9a-f]\{32\} --out [0-9a-f]\{32\} --recipe HKMC_GPM --engine porter+p:[0-9a-f]\{8\} --odex $WORK/in.odex --mode odex fam=base ctx=on' '$WORK/fake.log'"
FAKE_PACK=UNV run odex HKMC_GPM; check "a pack with uses-library classes of ours: odexcheck gets --ours-unverified with those classes, one per line (stock classes stay strict)" bash -c "[ $RC = 0 ] && grep -q 'odexcheck-args $WORK/in.odex $WORK/out --ours $TL/porter/packs/UNV/ours.txt --ours-unverified ' '$WORK/fake.log' && ! grep -q -- '--allow' '$WORK/fake.log'"
FAKE_CTX=off run odex HKMC_GPM; check "0.6.1: hud-ask ctx=off -> porter runs with PORTER_JMK_CTX=0 (the context-hunk rule off for this pack)" bash -c "[ $RC = 0 ] && grep -q 'ad|ctx=0|-Xmx512m' '$WORK/vm.log'"
check "  0.6.2: the provenance says ctx=off (portrec --mode and the ports record)" bash -c "grep -q -- '--mode odex fam=base ctx=off' '$WORK/fake.log' && grep -q 'fam=base ctx=off key=- fw=[^ ]* eng=[^ ]* deps=1234abcd5678\$' '$R/data/nemesis/jmk-autoplay-hud.ports'"
check "  0.6.4: a made port names its odex to portrec (--result <the odexcheck-passed out>); a pass names none" bash -c "grep -q '^portrec h26 HKMC_GPM 0 .* --result $WORK/out' '$WORK/fake.log' && ! grep -q '^portrec .* 10 .*--result' '$WORK/fake.log'"
FAKE_NHEAD=1 FAKE_NCTX=2 run odex HKMC_GPM; check "  porter's report counts (head 1, ctx 2) go to the log and to portrec's --mode odex-h1-c2" bash -c "grep -q 'head-insert 1, context-hunk 2' '$LOGF' && grep -q -- '--mode odex-h1-c2' '$WORK/fake.log'"
FAKE_PORTOK=no run odex HKMC_GPM; check "portok says no (switch / canary): exit 10, porter never run" bash -c "[ $RC = 10 ] && ! grep -q porter.Main '$WORK/vm.log'"
FAKE_PORTREC=mute FAKE_PORTER=refuse run odex HKMC_GPM
check "porter refuses (exit 1): exit 10, nothing written" test $RC = 10 -a ! -e "$WORK/out"
has "porter refused HKMC_GPM (exit 1)" && ok "  the reason names porter's last line" || fail "  the reason names porter's last line"
check "  porter's lines are in the log" logs "porter: HKMC_GPM FAIL conflicts 1"
check "  the record says 10 for the app (one line per app)" bash -c "[ \$(grep -c '^HKMC_GPM ' '$R/data/nemesis/jmk-autoplay-hud.ports') = 1 ] && grep -q '^HKMC_GPM 10 ' '$R/data/nemesis/jmk-autoplay-hud.ports'"
check "  one report: port-hkmc-gpm-10-<in8> with why=" grep -q 'rc=10 in=[0-9a-f]* out=- set=h26 mode=odex fam=base ctx=on sw=on key=- fw=TESTCAR.KOR.0000.V040.001.261103 eng=porter+p:[0-9a-f]* deps=1234abcd5678 why=porter refused HKMC_GPM' "$BOX/jmk-autoplay-hud-install-port-hkmc-gpm-10-$IN8.json"
FAKE_PORTER=crash run odex HKMC_GPM; check "porter VM dies (134): exit 10, nothing written" test $RC = 10 -a ! -e "$WORK/out"
GUARD=2 FAKE_PORTER=hang run odex HKMC_GPM; check "porter hangs past the guard: exit 10, nothing written" test $RC = 10 -a ! -e "$WORK/out"
has "did not finish within 2 s" && ok "  says so" || fail "  says so"
has "no cpu time for 2 s" && ok "  names the stall (no cpu time)" || fail "  names the stall (no cpu time)"
GUARD=2 FAKE_PORTER=slow run odex HKMC_GPM
! has "did not finish within" && has "porter ported HKMC_GPM in" && ok "0.6.4: a porter that works on past the guard (its cpu time grows) is left to finish" || fail "0.6.4: a porter that works on past the guard (its cpu time grows) is left to finish"
FAKE_PORTER=baddz run odex HKMC_GPM; check "a broken .dz: PortCheck refuses to unpack -> exit 10" test $RC = 10 -a ! -e "$WORK/out"
FAKE_VERIFY=fail run odex HKMC_GPM; check "the odex fails hud-ask odexcheck (strict): exit 10, the odex removed" test $RC = 10 -a ! -e "$WORK/out"
has "fails the on-car check: our class Lcom/jmk/hud/X; is not preverified" && ok "  with odexcheck's reason" || fail "  with odexcheck's reason"
DEXOPT_MODE=fail run odex HKMC_GPM; check "dexopt fails on the port: exit 10" test $RC = 10 -a ! -e "$WORK/out"
FAKE_PACK=NOSUCH run odex HKMC_GPM; check "a pack the package does not carry: exit 10, porter not run" bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && ! grep -q porter.jar '$WORK/vm.log'"
FAKE_PACK=../x run odex HKMC_GPM; check "a pack name with a path: exit 10" test $RC = 10 -a ! -e "$WORK/out"
FAKE_PACK=OTHER run odex HKMC_GPM; check "a pack for another app: exit 10" test $RC = 10 -a ! -e "$WORK/out"
FAKE_MODE=nopack run odex HKMC_GPM; check "do=port with no pack: exit 10" test $RC = 10 -a ! -e "$WORK/out"
# the library port (5k): hud-ask port writes <out>; --have carries the parts the dex porter wrote (the ports record keeps hud-ask's part=)
run odex HKMC_GPM; check "  (a GPM port first: its ports line keeps the part hud-ask named)" grep -qE '^HKMC_GPM 0 .* h26 partA odex fam=base ctx=on key=' "$R/data/nemesis/jmk-autoplay-hud.ports"
run lib libx.so; check "lib do=port: hud-ask port wrote <out>: exit 0, porter.jar never run" bash -c "[ $RC = 0 ] && [ -s '$WORK/out' ] && ! grep -q porter.jar '$WORK/vm.log'"
check "  plan and port both asked with --have partA, port with <in> <out>" bash -c "grep -q '^plan h26 lib libx.so $WORK/in.odex --have partA --work' '$WORK/fake.log' && grep -q '^port h26 lib libx.so $WORK/in.odex $WORK/out --have partA --pkg jmk-autoplay-hud --procs none --work' '$WORK/fake.log'"
FAKE_SOPORT=pass run lib libx.so; check "lib port says pass: exit 10, no out" test $RC = 10 -a ! -e "$WORK/out"
FAKE_SOPORT=refuse run lib libx.so; check "lib port refuses: exit 1 with its reason" bash -c "[ $RC = 1 ] && [ ! -e '$WORK/out' ]"
has "is not in the add-on's tools" && ok "  the reason" || fail "  the reason"
FAKE_SOPORT=mute run recipes libx.so; check "recipes port gives no answer (71, twice): exit 1" test $RC = 1 -a ! -e "$WORK/out"
FAKE_SOPORT=refuse run recipes libiap2session.so; check "the lane library: a refused port is a pass-through (10)" test $RC = 10 -a ! -e "$WORK/out"
FAKE_SOPORT=mute run recipes libiap2session.so; check "the lane library: no answer is a pass-through (10)" test $RC = 10 -a ! -e "$WORK/out"
rm -f "$R/data/nemesis/jmk-autoplay-hud.ports"; run lib libx.so; check "no dex port in this install: no --have" bash -c "! grep -q -- '--have' '$WORK/fake.log'"
run ports x; check "hud-step ports: ports=ok (0)" bash -c "[ $RC = 0 ] && echo \"\$0\" >/dev/null" "$OUT"
FAKE_PORTS=off run ports x; check "hud-step ports: switched off while mounted (13) with the names" bash -c "[ $RC = 13 ]"
has "ports=off:HKMC_GPM.odex,libx.so" && ok "  the names" || fail "  the names"
cp "$TL/porter/porter.jar" "$WORK/pj.keep"; echo "OTHER JAR" > "$TL/porter/porter.jar"
run odex HKMC_GPM; check "porter.jar not the pinned build (sha256, through PortCheck): exit 10, not run" bash -c "[ $RC = 10 ] && ! grep -q porter.Main '$WORK/vm.log'"
has "not the pinned build" && ok "  says so" || fail "  says so"
cp "$WORK/pj.keep" "$TL/porter/porter.jar"
FAKE_MODE=strange run odex HKMC_GPM; check "0.6.0: an exit-0 answer with a do= word this version does not know: a logged pass (10), nothing written" test $RC = 10 -a ! -e "$WORK/out"
has "do=whatever, which this HUD version does not know" && ok "  names the word" || fail "  names the word"
check "  asked once (an answer, not retried)" test "$(grep -c '^plan ' "$WORK/fake.log")" = 1
printf 'DEX\n+aaaaaaaaaaaa\n' > "$WORK/exp.dex"
# 0.6.2 code families (6t): a pack with fam/<name>/ ports with the one family PortCheck family names
run odex HKMC_GPM; check "a pack without fam/: ported, PortCheck family is never asked" bash -c "[ $RC = 0 ] && grep -q porter.Main '$WORK/vm.log' && ! grep -q 'PortCheck family' '$WORK/vm.log'"
FAKE_PACK=FAM FAKE_FAMILY=v040 run odex HKMC_GPM
check "a pack with code families, PortCheck names v040: exit 0, porter ran with <pack>/fam/v040" bash -c "[ $RC = 0 ] && grep -q 'porter.Main device $TL/porter/packs/FAM/fam/v040 HKMC_GPM ' '$WORK/vm.log' && grep -q -- '-- family $WORK/in.odex $TL/porter/packs/FAM HKMC_GPM' '$WORK/vm.log'"
check "  the log names the family, odexcheck gets the family's ours.txt, portrec's --mode says -fv040, the record keeps the pack id" bash -c "grep -q 'takes the code family v040 of pack FAM' '$LOGF' && grep -q -- '--ours $TL/porter/packs/FAM/fam/v040/ours.txt' '$WORK/fake.log' && grep -q -- '--mode odex-fv040 fam=v040 ctx=on' '$WORK/fake.log' && grep -q -- '--recipe FAM' '$WORK/fake.log'"
FAKE_PACK=FAM FAKE_FAMILY=base run odex HKMC_GPM
check "  PortCheck names base: porter ran with the pack itself, --mode odex" bash -c "[ $RC = 0 ] && grep -q 'porter.Main device $TL/porter/packs/FAM HKMC_GPM ' '$WORK/vm.log' && grep -q -- '--mode odex fam=base ctx=on' '$WORK/fake.log'"
FAKE_PACK=FAM FAKE_FAMILY=none run odex HKMC_GPM
check "  no family fits (or two do): exit 10, porter never run, the reason logged" bash -c "[ $RC = 10 ] && [ ! -e '$WORK/out' ] && ! grep -q porter.Main '$WORK/vm.log' && grep -q 'no code family of pack FAM fits HKMC_GPM' '$LOGF'"
FAKE_PACK=FAM FAKE_FAMILY=v041 run odex HKMC_GPM
check "  a family the pack does not carry: exit 10, porter never run" bash -c "[ $RC = 10 ] && ! grep -q porter.Main '$WORK/vm.log'"
FAKE_PACK=FAM FAKE_FAMILY=../x run odex HKMC_GPM
check "  a family name with a path: exit 10" bash -c "[ $RC = 10 ] && ! grep -q porter.Main '$WORK/vm.log'"
FAKE_MODE=table FAKE_WANT=$(sum "$WORK/exp.dex") run odex HKMC_GPM
check "a table plan: built by the chain (0), porter never run" bash -c "[ $RC = 0 ] && [ -s '$WORK/out' ] && [ ! -s '$WORK/vm.log' ]"
check "  the table path's log line as before (no porter line)" bash -c "grep -q 'built HKMC_GPM.odex (code ' '$LOGF' && ! grep -q 'porter' '$LOGF'"
rm -f "$BOX"/*; FAKE_MODE=table FAKE_WANT=$(sum "$WORK/exp.dex") run odex HKMC_GPM; check "  and no port report" bash -c "[ -z \"\$(ls '$BOX')\" ]"

# ---- 0.6.4 keep (PROCESS-FLOWS 6t): a made port is kept with its words; a later install with the same words uses it (portok, md5, odexcheck again), anything else ports again
KD=$R/data/nemesis/jmk-autoplay-hud/keep; rm -rf "$KD"
echo "HKMC_GPM 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef" > "$TL/porter/packs/INDEX"
porter_ran() { grep -q 'porter.jar porter.Main' "$WORK/vm.log"; }
run odex HKMC_GPM
check "keep: a made port is kept (odex + a two-line key: the words, then odex= code= mode=)" bash -c "[ $RC = 0 ] && [ -s '$KD/HKMC_GPM.odex' ] && [ \$(wc -l < '$KD/HKMC_GPM.key') = 2 ] && head -1 '$KD/HKMC_GPM.key' | grep -q '^v1 in=[0-9a-f]\{32\} apk=[0-9a-f]\{32\} pack=HKMC_GPM sha=0123456789abcdef[0-9a-f]* fam=base ctx=1 eng=porter+p:[0-9a-f]\{8\} deps=1234abcd5678\$' && tail -1 '$KD/HKMC_GPM.key' | grep -q '^odex=$(sum "$WORK/out") code=[0-9a-f]\{32\} mode=odex\$' && ! ls -a '$KD' | grep -q tmp"
check "  the porter ran for it" porter_ran
KODEX=$(sum "$KD/HKMC_GPM.odex"); KCODE=$(tail -1 "$KD/HKMC_GPM.key" | sed 's/.*code=\([0-9a-f]*\).*/\1/')
run odex HKMC_GPM
check "keep: the next install with the same words uses the kept odex: no porter, portok first, odexcheck again, the same record" bash -c "[ $RC = 0 ] && [ \"\$(md5 -r '$WORK/out' | cut -c1-32)\" = $KODEX ] && ! grep -q 'porter.jar porter.Main' '$WORK/vm.log' && grep -q '^portok ' '$WORK/fake.log' && grep -q '^odexcheck-args' '$WORK/fake.log' && grep -q '^portrec h26 HKMC_GPM 0 .*--out $KCODE .*--mode odex fam=base ctx=on' '$WORK/fake.log' && grep -q 'keep: HKMC_GPM uses its result kept' '$LOGF' && grep -q 'built HKMC_GPM.odex by porter (pack HKMC_GPM, the kept result' '$LOGF'"
FAKE_PORTOK=no run odex HKMC_GPM
check "keep: portok no (the server's switch) still passes: the kept file is not used" bash -c "[ $RC = 10 ] && [ ! -s '$WORK/out' ] && ! grep -q 'keep: HKMC_GPM uses' '$LOGF' && [ -s '$KD/HKMC_GPM.odex' ]"
echo "HKMC_GPM fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210" > "$TL/porter/packs/INDEX"
run odex HKMC_GPM
check "keep: another pack sha (a changed pack): ported again, and the new result is kept with the new words" bash -c "[ $RC = 0 ] && grep -q 'porter.jar porter.Main' '$WORK/vm.log' && grep -q 'keep: the kept HKMC_GPM was made from other inputs' '$LOGF' && head -1 '$KD/HKMC_GPM.key' | grep -q 'sha=fedcba98'"
FAKE_CTX=off run odex HKMC_GPM
check "keep: ctx off is another input: ported again" bash -c "[ $RC = 0 ] && grep -q 'porter.jar porter.Main' '$WORK/vm.log' && grep -q 'ctx=0' '$KD/HKMC_GPM.key'"
run odex HKMC_GPM; run odex HKMC_GPM
check "  (back to ctx on: ported once, then kept again)" bash -c "[ $RC = 0 ] && ! grep -q 'porter.jar porter.Main' '$WORK/vm.log'"
printf 'x' >> "$KD/HKMC_GPM.odex"; run odex HKMC_GPM
check "keep: a kept odex that is not the kept file (md5): dropped, ported again, kept again" bash -c "[ $RC = 0 ] && grep -q 'porter.jar porter.Main' '$WORK/vm.log' && grep -q 'not the file that was kept (md5)' '$LOGF' && [ \"\$(md5 -r '$KD/HKMC_GPM.odex' | cut -c1-32)\" = \"\$(tail -1 '$KD/HKMC_GPM.key' | sed 's/^odex=\([0-9a-f]*\).*/\1/')\" ]"
head -1 "$KD/HKMC_GPM.key" > "$KD/k1"; mv "$KD/k1" "$KD/HKMC_GPM.key"; run odex HKMC_GPM
check "keep: a key cut after its first line (a power loss): not whole, dropped, ported again" bash -c "[ $RC = 0 ] && grep -q 'porter.jar porter.Main' '$WORK/vm.log' && grep -q 'key of the kept HKMC_GPM is not whole' '$LOGF'"
rm -f "$KD/HKMC_GPM.key"; printf 'half' > "$KD/.HKMC_GPM.key.tmp"; run odex HKMC_GPM
check "keep: an odex with no key (the key comes last): ported again; a left .tmp is not read" bash -c "[ $RC = 0 ] && grep -q 'porter.jar porter.Main' '$WORK/vm.log' && [ -s '$KD/HKMC_GPM.key' ]"
FAKE_VERIFY=fail run odex HKMC_GPM
check "keep: the kept odex fails odexcheck now: dropped, the porter runs, its result fails too: pass (10), nothing kept" bash -c "[ $RC = 10 ] && grep -q 'fails the on-car check now' '$LOGF' && grep -q 'porter.jar porter.Main' '$WORK/vm.log' && [ ! -e '$KD/HKMC_GPM.odex' ] && [ ! -e '$KD/HKMC_GPM.key' ] && [ ! -s '$WORK/out' ]"
rm -rf "$KD"; mkdir -p "${KD%/*}"; echo notadir > "$KD"; run odex HKMC_GPM
check "keep: the keep folder cannot be made: a WARNING, the result stands (exit 0)" bash -c "[ $RC = 0 ] && [ -s '$WORK/out' ] && grep -q 'WARNING: keep: HKMC_GPM could not be kept' '$LOGF'"
rm -f "$KD"; rm -f "$TL/porter/packs/INDEX"; run odex HKMC_GPM
check "keep: a word that cannot be read (no packs/INDEX: sha -): nothing kept" bash -c "[ $RC = 0 ] && [ ! -e '$KD/HKMC_GPM.key' ]"
# 0.6.7 interrupted ports (PROCESS-FLOWS 6t): the porter's memory, the .mem file a port that never ended leaves, a stop by a signal, AutoPlay's "interrupted" answer
MEMD=$R/data/nemesis/jmk-autoplay-hud/ports/porting
rm -rf "$R/proc"; FAKE_PORTREC= run odex HKMC_GPM
check "0.6.7: no /proc/meminfo (nothing measured): portrec gets no memory words, no .mem stays" bash -c "[ $RC = 0 ] && grep '^portrec ' '$WORK/fake.log' | grep -qv -e --memfree -e --rss && [ ! -e '$MEMD/HKMC_GPM.mem' ]"
mkdir -p "$R/proc"; printf 'MemTotal: 1000000 kB\nMemFree:  300000 kB\n' > "$R/proc/meminfo"
FAKE_PORTER=mem run odex HKMC_GPM
check "0.6.7: measured: portrec --memfree-start 300000 --memfree-min 200000 --rss 180000 (start, lowest, the VM's peak)" bash -c "[ $RC = 0 ] && grep '^portrec ' '$WORK/fake.log' | grep -q -- '--memfree-start 300000 --memfree-min 200000 --rss 180000'"
check "  the log names the numbers; the .mem file is gone after portrec" bash -c "grep -q 'porter memory for HKMC_GPM: MemFree 300000 kB at the start, 200000 kB at the lowest; the VM.s peak 180000 kB' '$LOGF' && [ ! -e '$MEMD/HKMC_GPM.mem' ]"
printf 'MemTotal: 1000000 kB\nMemFree:  300000 kB\n' > "$R/proc/meminfo"; FAKE_PORTER=mem FAKE_PORTREC=mute run odex HKMC_GPM
check "0.6.7: portrec gives no answer: this package's own report carries mem=300000/200000/180000" grep -q 'mem=300000/200000/180000' "$RJ"
runbg() {   # runbg <name>: hud-step in the background; HP = its pid
    rm -f "$WORK/out" "$WORK/vm.pid"; : > "$WORK/fake.log"; : > "$WORK/vm.log"; rm -f "$LOGF"
    env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=2 JMK_HUD_ASK_GUARD2=3 JMK_PORTER_GUARD=20 FAKE_LOG=$WORK/fake.log FAKE_VM_LOG=$WORK/vm.log \
        PCHECK_CLASSES=$WORK/pc FAKE_PORTER="${FAKE_PORTER:-mem}" FAKE_PORTOK="${FAKE_PORTOK:-}" FAKE_PORTREC="${FAKE_PORTREC:-}" FAKE_MODE="${FAKE_MODE:-}" ${JMK_SH:-sh} "$TL/hud-step" odex "$1" "$WORK/in.odex" "$WORK/out" > "$WORK/bg.out" 2>&1 &
    HP=$!
}
vmwait() {   # until the porter VM runs (the PortCheck steps before it take the host JVM a while), at most 60 s; then 1.5 s more (the start line is written)
    local i=0; while [ ! -s "$WORK/vm.pid" ] && [ $i -lt 120 ]; do sleep 0.5; i=$((i + 1)); done; sleep 1.5
}
printf 'MemTotal: 1000000 kB\nMemFree:  300000 kB\n' > "$R/proc/meminfo"; rm -rf "$MEMD"
runbg HKMC_GPM; vmwait; VP=$(cat "$WORK/vm.pid" 2>/dev/null); kill -9 "$HP" 2>/dev/null; [ -z "$VP" ] || kill -9 "$VP" 2>/dev/null; wait "$HP" 2>/dev/null
check "0.6.7: a port cut short (SIGKILL = a power cut): the .mem line stays (start=300000 ..., secs=0) and no portrec was sent" bash -c "grep -q '^start=300000 min=300000 hwm=- secs=0$' '$MEMD/HKMC_GPM.mem' && ! grep -q '^portrec ' '$WORK/fake.log'"
printf 'MemTotal: 1000000 kB\nMemFree:  300000 kB\n' > "$R/proc/meminfo"
runbg HKMC_GPM; vmwait; VP=$(cat "$WORK/vm.pid" 2>/dev/null); kill -TERM "$HP" 2>/dev/null; wait "$HP"; RC=$?; sleep 1
check "0.6.7: TERM while porter runs: a pass (10) 'stopped by signal TERM', portrec 10 with that why, the porter VM gone, no .mem" bash -c "[ $RC = 10 ] && grep -q 'pass-through: stopped by signal TERM' '$LOGF' && grep '^portrec ' '$WORK/fake.log' | grep -q ' HKMC_GPM 10 .*--why stopped by signal TERM' && [ -n '$VP' ] && ! kill -0 '$VP' 2>/dev/null && [ ! -e '$MEMD/HKMC_GPM.mem' ] && [ ! -s '$WORK/out' ]"
FAKE_PORTOK=interrupted run odex HKMC_GPM
check "0.6.7: AutoPlay answers portok=no why=interrupted: a pass (10), the app stays stock, porter never runs, the mark line is logged" bash -c "[ $RC = 10 ] && ! grep -q 'porter.jar porter.Main' '$WORK/vm.log' && grep -q 'hud-ask says no port of HKMC_GPM now (interrupted' '$LOGF' && grep -q 'hud-ask: port mark: HKMC_GPM interrupted' '$LOGF' && [ ! -s '$WORK/out' ]"
cp "$R/data/nemesis/jmk-autoplay-hud.ports" "$WORK/ports.before"; FAKE_PORTOK=running run odex HKMC_GPM
check "0.6.7: portok=no why=running (another run of this boot ports it): a pass (10) with NO port record change and NO portrec (the other run's mark stays judged right)" bash -c "[ $RC = 10 ] && ! grep -q '^portrec ' '$WORK/fake.log' && cmp -s '$R/data/nemesis/jmk-autoplay-hud.ports' '$WORK/ports.before' && grep -q 'another run ports HKMC_GPM now' '$LOGF'"
waitfor() {   # waitfor <regex in fake.log>: at most 60 s
    local i=0; while ! grep -qE "$1" "$WORK/fake.log" 2>/dev/null && [ $i -lt 120 ]; do sleep 0.5; i=$((i + 1)); done
}
nportrec() { grep -c '^portrec ' "$WORK/fake.log"; }
cp "$R/data/nemesis/jmk-autoplay-hud.ports" "$WORK/ports.before"; rm -f "$WORK/ask.pid"
FAKE_PORTOK=slow runbg HKMC_GPM; waitfor '^portok '; sleep 1; AP=$(cat "$WORK/ask.pid" 2>/dev/null); kill -TERM "$HP"; wait "$HP"; RC=$?; sleep 0.5
check "0.6.7: TERM while portok is asked: a pass (10), the asking hud-ask stopped, portrec 10 'stopped by signal TERM' once, the .ports line unchanged (the answer was not read)" bash -c "[ $RC = 10 ] && [ -n '$AP' ] && ! kill -0 '$AP' 2>/dev/null && [ \$(grep -c '^portrec ' '$WORK/fake.log') = 1 ] && grep '^portrec ' '$WORK/fake.log' | grep -q ' HKMC_GPM 10 .*--why stopped by signal TERM' && cmp -s '$R/data/nemesis/jmk-autoplay-hud.ports' '$WORK/ports.before'"
FAKE_MODE=slowplan runbg HKMC_GPM; waitfor '^plan '; sleep 0.5; kill -TERM "$HP"; wait "$HP"; RC=$?
check "0.6.7: TERM before portok (the plan asked): refused (1, nothing cached, never the mksh 0), no portok, no portrec, the work folder gone" bash -c "[ $RC = 1 ] && grep -q 'stopped by signal TERM: nothing built' '$WORK/bg.out' && ! grep -qE '^(portok|portrec) ' '$WORK/fake.log' && [ ! -d '$R/data/local/tmp/jmk-hud-step.$HP' ]"
printf 'MemTotal: 1000000 kB\nMemFree:  300000 kB\n' > "$R/proc/meminfo"
runbg HKMC_GPM; vmwait; kill -TERM "$HP"; sleep 0.2; kill -TERM "$HP" 2>/dev/null; wait "$HP"; RC=$?; sleep 0.5
check "0.6.7: a second TERM while the first is handled: still a pass (10) with ONE portrec, the work folder gone" bash -c "[ $RC = 10 ] && [ \$(grep -c '^portrec ' '$WORK/fake.log') = 1 ] && [ ! -d '$R/data/local/tmp/jmk-hud-step.$HP' ]"
FAKE_PORTER= FAKE_PORTREC=slow runbg HKMC_GPM; waitfor '^portrec '; sleep 0.5; kill -TERM "$HP"; wait "$HP"; RC=$?
check "0.6.7: TERM after the result is final (during portrec 0): ignored: exit 0, one portrec (0), the odex there, the .ports line says 0" bash -c "[ $RC = 0 ] && [ \$(grep -c '^portrec ' '$WORK/fake.log') = 1 ] && grep '^portrec ' '$WORK/fake.log' | grep -q ' HKMC_GPM 0 ' && [ -s '$WORK/out' ] && grep -q '^HKMC_GPM 0 ' '$R/data/nemesis/jmk-autoplay-hud.ports'"
rm -rf "$R/proc"
# ---- 0.7.1 PortCheck multi (PROCESS-FLOWS 6t "PortCheck before porter"): sha256, deps and family from ONE VM per app; no usable answer -> the separate calls as before, said in the log
KD=$R/data/nemesis/jmk-autoplay-hud/keep; rm -rf "$KD"; rm -f "$TL/porter/packs/INDEX"   # no packs/INDEX: sha "-", nothing kept: every run below ports
npc() { grep -c 'pcheck.jar' "$WORK/vm.log"; }
nvm() { grep -c . "$WORK/vm.log"; }
run odex HKMC_GPM
check "0.7.1: a port (pack without fam/): ONE PortCheck VM before porter (multi sha256 -- deps), dz after it: 2 PortCheck starts (0.7.0: 3), 3 VM starts in all [$(npc)/$(nvm)]" \
    bash -c "[ $RC = 0 ] && [ $(npc) = 2 ] && [ $(nvm) = 3 ] && grep -q 'PortCheck multi [^ ]*/pcm sha256 $TL/porter/porter.jar -- deps $WORK/in.odex\$' '$WORK/vm.log' && grep -q 'PortCheck multi: 2 checks (sha256, deps) from one VM' '$LOGF' && grep -q 'deps=1234abcd5678\$' '$R/data/nemesis/jmk-autoplay-hud.ports'"
FAKE_PACK=FAM FAKE_FAMILY=v040 run odex HKMC_GPM
check "0.7.1: a pack with fam/: multi sha256 -- deps -- family, family v040 taken from part 3: 2 PortCheck starts (0.7.0: 4) [$(npc)]" \
    bash -c "[ $RC = 0 ] && [ $(npc) = 2 ] && grep -q -- '-- deps $WORK/in.odex -- family $WORK/in.odex $TL/porter/packs/FAM HKMC_GPM\$' '$WORK/vm.log' && grep -q 'PortCheck multi: 3 checks (sha256, deps, family) from one VM' '$LOGF' && grep -q 'porter.Main device $TL/porter/packs/FAM/fam/v040 ' '$WORK/vm.log' && grep -q -- '--mode odex-fv040 fam=v040' '$WORK/fake.log'"
FAKE_PACK=FAM FAKE_FAMILY=none run odex HKMC_GPM
check "0.7.1: part 3 says no family fits (exit 1, its FAIL line): an answer, not a fallback: 10 'no code family', porter never run, 1 PortCheck start" \
    bash -c "[ $RC = 10 ] && [ $(npc) = 1 ] && ! grep -q porter.Main '$WORK/vm.log' && grep -q 'no code family of pack FAM fits HKMC_GPM: FAIL family: none' '$LOGF' && ! grep -q 'no usable answer' '$LOGF'"
for m in old crash nodone badpart; do
    FAKE_MULTI=$m run odex HKMC_GPM
    case $m in old) w='exit 2: porter-check: usage: sha256' ;; crash) w='exit 134: Aborted' ;; nodone) w='exit 0: no line' ;; badpart) w='part 2 (deps) answered exit 5: porter-check: deps 1234abcd5678' ;; esac
    check "0.7.1: multi gives no usable answer ($m): said in the log, the separate calls as 0.7.0 (multi + sha256 + deps + dz = 4 PortCheck starts), the same result and record [$(npc)]" \
        bash -c "[ $RC = 0 ] && [ $(npc) = 4 ] && grep -q 'PortCheck multi gave no usable answer ($w' '$LOGF' && grep -q 'PortCheck sha256 $TL/porter/porter.jar\$' '$WORK/vm.log' && grep -q 'PortCheck deps $WORK/in.odex\$' '$WORK/vm.log' && grep -q 'porter.Main' '$WORK/vm.log' && grep -q '^HKMC_GPM 0 HKMC_GPM .* fam=base ctx=on key=- fw=[^ ]* eng=porter+p:[0-9a-f]\{8\} deps=1234abcd5678\$' '$R/data/nemesis/jmk-autoplay-hud.ports'"
done
FAKE_MULTI=old FAKE_PACK=FAM FAKE_FAMILY=v040 run odex HKMC_GPM
check "0.7.1: fallback with a fam/ pack: family asked alone too (5 PortCheck starts), v040 taken [$(npc)]" bash -c "[ $RC = 0 ] && [ $(npc) = 5 ] && grep -q 'PortCheck family $WORK/in.odex $TL/porter/packs/FAM HKMC_GPM\$' '$WORK/vm.log' && grep -q 'porter.Main device $TL/porter/packs/FAM/fam/v040 ' '$WORK/vm.log'"
PCGUARD=3 FAKE_MULTI=hang run odex HKMC_GPM
check "0.7.1: multi stalls (no cpu time for the guard): stopped, said, the separate calls run, exit 0 [$(npc)]" bash -c "[ $RC = 0 ] && [ $(npc) = 4 ] && grep -q 'PortCheck multi gave no usable answer (the VM stopped: no cpu time for 3 s' '$LOGF' && grep -q 'porter.Main' '$WORK/vm.log'"
cp "$TL/porter/porter.jar" "$WORK/pj.keep"; echo "OTHER JAR" > "$TL/porter/porter.jar"; run odex HKMC_GPM
check "0.7.1: porter.jar not the pinned build, read from part 1: exit 10 'not the pinned build', porter not run, 1 PortCheck start" bash -c "[ $RC = 10 ] && [ $(npc) = 1 ] && ! grep -q porter.Main '$WORK/vm.log' && grep -q 'not the pinned build' '$LOGF'"
cp "$WORK/pj.keep" "$TL/porter/porter.jar"
# ---- 0.7.1 FALLBACK GATE (owner: the PortCheck merge cannot be switched off from the server, so its fallback is proven here): the multi call fails on purpose in every way
# it can (no output, exit != 0, cut short, the 0.7.0 jar that has no multi verb, a stall past the guard); each must fall back to the separate calls and end EXACTLY as the
# 0.7.0 (35838b65) hud-step ends on the same car: the same exit code, the same last line (the verdict NEMESIS shows), the same .ports line (the epoch word aside), the same
# odex. Four cases of the car (a port, a fam/ pack, no family fits, porter.jar not the pin) x seven failures x sh and mksh = 56 checks, each against its 0.7.0 run.
check "fallback gate: fixtures/porter-0.7.0 is 35838b65's hud-step and PortCheck.java (md5 7754c8dc / ceffd3dd)" \
    test "$(sum "$FX/hud-step")/$(sum "$FX/PortCheck.java")" = 7754c8dc80f74442f956b8825b9d24db/ceffd3ddda13e8459ed519e1541a36a9
PJ070=-; d8=$sdk/build-tools/35.0.0/d8; plat=$sdk/platforms/android-19/android.jar
if [ -x "$d8" ] && [ -f "$plat" ]; then   # build-pcheck.sh's steps on the fixture: it must give 0.7.0's shipped pcheck.jar byte for byte
    mkdir -p "$WORK/b070/c" && javac -source 7 -target 7 -Xlint:-options -nowarn -encoding UTF-8 -bootclasspath "$plat" -d "$WORK/b070/c" "$FX/PortCheck.java" \
        && (cd "$WORK/b070/c" && jar cf "$WORK/b070/pc.jar" com) && "$d8" --release --min-api 19 --lib "$plat" --output "$WORK/b070" "$WORK/b070/pc.jar" \
        && python3 -I -c 'import sys, zipfile
zi = zipfile.ZipInfo("classes.dex", date_time=(2026, 12, 6, 0, 0, 0)); zi.compress_type = zipfile.ZIP_DEFLATED
with zipfile.ZipFile(sys.argv[2], "w") as z: z.writestr(zi, open(sys.argv[1], "rb").read())' "$WORK/b070/classes.dex" "$WORK/b070/pcheck.jar" \
        && PJ070=$(shasum -a 256 "$WORK/b070/pcheck.jar" | cut -c1-64)
fi
check "fallback gate: the fixture PortCheck builds to 0.7.0's pcheck.jar (sha256 d115bb52…; the 'old' failure runs that class) [$PJ070]" test "$PJ070" = d115bb52d4ef4755e55762efca209b93a9ae1722cbf79b738aaaba9a99914489
cp "$FX/hud-step" "$TL/hud-step-070"; chmod 0755 "$TL/hud-step-070"
PF=$R/data/nemesis/jmk-autoplay-hud.ports
gsig() {   # the result as NEMESIS and the record see it: exit | last line | the .ports line of HKMC_GPM without its epoch | the odex md5
    local last= l p=-
    while IFS= read -r l; do [ -z "$l" ] || last=$l; done <<< "$OUT"
    [ -f "$PF" ] && p=$(grep '^HKMC_GPM ' "$PF" | awk '{ $4 = "T"; if ($5 == "-") $5 = "n"; print }')   # "-" (0.7.x) = "n" (12-18, decisions a8e970b5): both "not mounted yet"
    echo "$RC|$last|$p|$([ -s "$WORK/out" ] && sum "$WORK/out" || echo -)"
}
gcase() {   # gcase <case>: the car's case in the environment (FAKE_PACK / FAKE_FAMILY / porter.jar)
    case $1 in
        port) GP=; GF= ;;
        fam) GP=FAM; GF=v040 ;;
        nofam) GP=FAM; GF=none ;;
        pin) GP=; GF= ;;
    esac
    if [ "$1" = pin ]; then echo "OTHER JAR" > "$TL/porter/porter.jar"; else cp "$WORK/pj.keep" "$TL/porter/porter.jar"; fi
}
for sh1 in sh mksh; do
    command -v "$sh1" >/dev/null || { fail "fallback gate: $sh1 is missing (the gate runs every case under sh and mksh)"; continue; }
    for c in port fam nofam pin; do
        gcase $c; rm -f "$PF"
        RUNSH=$sh1 HS=hud-step-070 FAKE_PACK=$GP FAKE_FAMILY=$GF run odex HKMC_GPM; REF=$(gsig)
        for m in empty exit1 crash trunc missingpart old hang; do
            rm -f "$PF"
            RUNSH=$sh1 PCGUARD=3 FAKE_MULTI=$m FAKE_PACK=$GP FAKE_FAMILY=$GF run odex HKMC_GPM; GOT=$(gsig)
            sep=0; grep -q 'PortCheck sha256 ' "$WORK/vm.log" && sep=1
            if [ "$GOT" = "$REF" ] && [ $sep = 1 ] && grep -q 'PortCheck multi gave no usable answer (' "$LOGF"; then
                ok "fallback gate [$sh1] $c / $m: fell back to the separate calls, the same as 0.7.0 (exit ${GOT%%|*})"
            else
                fail "fallback gate [$sh1] $c / $m" "0.7.0 [$REF] now [$GOT] separate=$sep log: $(grep 'PortCheck multi' "$LOGF" | cut -c1-160)"
            fi
        done
    done
done
cp "$WORK/pj.keep" "$TL/porter/porter.jar"; rm -f "$TL/hud-step-070"
# ---- 0.7.1 keep across a hotfix (PROCESS-FLOWS 6t keep): one install ports four apps; the next version with nothing changed keeps all four (no porter);
# one pack changed: only that app is ported again, the three others keep. Each step as NEMESIS runs it (one after another, one log per install); packs/INDEX as install.py makes it
mkp() {   # mkp <pack> <App> [fam]: a pack for <App> (fam: + fam/v040, the same files)
    local d=$TL/porter/packs/$1; rm -rf "$d"; mkdir -p "$d/fp" "$d/delta"
    printf 'pack=%s\napp=%s\nnew_classes=1\nunverified=\n' "$1" "$2" > "$d/jmk.meta"; echo "N Lcom/jmk/hud/X; com/jmk/hud/X.smali 1" > "$d/delta/$2.delta"
    printf '# ours\nLcom/jmk/hud/X;\n' > "$d/ours.txt"; echo "fp $1" > "$d/fp/$2.zip"
    [ -z "$3" ] || { mkdir -p "$WORK/famtmp"; rm -rf "$WORK/famtmp/v040"; cp -R "$d" "$WORK/famtmp/v040"; mkdir -p "$d/fam"; mv "$WORK/famtmp/v040" "$d/fam/v040"; }
}
mkindex() {   # packs/INDEX: "<pack> <sha256 of its files, sorted>" (install.py's rule: path NUL bytes per file)
    python3 -I - "$TL/porter/packs" HKMC_GPM HKMC_DiPO.bridge PhoneProjection.bridge Iap2ServerApp.tbt > "$TL/porter/packs/INDEX" <<'P'
import hashlib, os, sys
for n in sys.argv[2:]:
    d = os.path.join(sys.argv[1], n); h = hashlib.sha256()
    for p in sorted(os.path.relpath(os.path.join(r, f), d) for r, ds, fs in os.walk(d) for f in fs):
        h.update(p.encode() + b'\0' + open(os.path.join(d, p), 'rb').read())
    print(n, h.hexdigest())
P
}
APPS4="HKMC_GPM:HKMC_GPM HKMC_DiPO:HKMC_DiPO.bridge PhoneProjection:PhoneProjection.bridge Iap2ServerApp:Iap2ServerApp.tbt"
mkp HKMC_GPM HKMC_GPM; mkp HKMC_DiPO.bridge HKMC_DiPO; mkp PhoneProjection.bridge PhoneProjection; mkp Iap2ServerApp.tbt Iap2ServerApp fam; mkindex
mkdir -p "$WORK/stock"; for a in $APPS4; do echo "STOCK ODEX ${a%%:*}" > "$WORK/stock/${a%%:*}.odex"; done
rm -rf "$KD" "$R/proc"; rm -f "$R/data/nemesis/jmk-autoplay-hud.ports"
install() {   # install <package version> <tag>: every app's step, one after another; vm.log / fake.log / the log are this install's
    printf '[nemesis]\npackage-version=%s\n' "$1" > "$TL/../NEMESIS.data"; : > "$WORK/vm.log"; : > "$WORK/fake.log"; rm -f "$LOGF"
    local a app t0=$(date +%s)
    for a in $APPS4; do
        app=${a%%:*}; rm -f "$WORK/out.$app"
        env JMK_HUD_TEST_ROOT=$R JMK_LR_SHIMS=$WORK/shims JMK_LPATCH=$WORK/lpatch JMK_HUD_ASK_GUARD1=2 JMK_HUD_ASK_GUARD2=3 JMK_PORTER_GUARD=20 FAKE_LOG=$WORK/fake.log FAKE_VM_LOG=$WORK/vm.log \
            PCHECK_CLASSES=$WORK/pc FAKE_PACK=${a#*:} FAKE_FAMILY=v040 ${JMK_SH:-sh} "$TL/hud-step" odex "$app" "$WORK/stock/$app.odex" "$WORK/out.$app" > "$WORK/inst.$2.$app" 2>&1
        echo $? > "$WORK/inst.$2.$app.rc"
    done
    echo $(( $(date +%s) - t0 )) > "$WORK/inst.$2.secs"
}
all_rc0() { local a; for a in $APPS4; do [ "$(cat "$WORK/inst.$1.${a%%:*}.rc")" = 0 ] && [ -s "$WORK/out.${a%%:*}" ] || return 1; done; }
kept_all() { local a; for a in $APPS4; do grep -q "keep: ${a%%:*} uses its result kept from an earlier install (same stock, apk, pack, family, ctx, porter, deps; odex [0-9a-f]\{32\}): the porter is not run" "$LOGF" || return 1; done; }
nport() { grep -c 'porter.jar porter.Main' "$WORK/vm.log"; }
install 1.0.0 i1
check "keep/hotfix: install 1 ports all four apps (4 porter runs), each kept; 2 PortCheck starts per app (8; 0.7.0: 13) [porter $(nport), PortCheck $(npc), VM $(nvm), $(cat "$WORK/inst.i1.secs") s]" \
    bash -c "$(declare -f all_rc0); APPS4='$APPS4' WORK='$WORK'; all_rc0 i1 && [ $(nport) = 4 ] && [ $(npc) = 8 ] && [ \$(ls '$KD'/*.key | wc -l) = 4 ] && [ \$(grep -c 'keep: .* kept for a later install' '$LOGF') = 4 ]"
for a in $APPS4; do sum "$WORK/out.${a%%:*}" > "$WORK/i1.${a%%:*}.md5"; done
install 1.0.1 i2
check "keep/hotfix: the next version, nothing changed: all four keep ('keep: <App> uses its result kept …: the porter is not run'), porter never run, the same odex; 1 PortCheck start per app (4; 0.7.0: 9) [porter $(nport), PortCheck $(npc), VM $(nvm), $(cat "$WORK/inst.i2.secs") s]" \
    bash -c "$(declare -f all_rc0 kept_all); APPS4='$APPS4' WORK='$WORK' LOGF='$LOGF'; all_rc0 i2 && kept_all && [ $(nport) = 0 ] && [ $(npc) = 4 ] && for a in \$APPS4; do [ \"\$(md5 -r \"$WORK/out.\${a%%:*}\" | cut -c1-32)\" = \"\$(cat \"$WORK/i1.\${a%%:*}.md5\")\" ] || exit 1; done"
echo "N Lcom/jmk/hud/X; com/jmk/hud/X.smali 2" > "$TL/porter/packs/HKMC_DiPO.bridge/delta/HKMC_DiPO.delta"; mkindex
install 1.0.2 i3
check "keep/hotfix: one pack changed (HKMC_DiPO.bridge, its INDEX sha): only HKMC_DiPO is ported again ('made from other inputs'), the three others keep [porter $(nport), PortCheck $(npc)]" \
    bash -c "$(declare -f all_rc0); APPS4='$APPS4' WORK='$WORK'; all_rc0 i3 && [ $(nport) = 1 ] && grep -q 'porter.Main device $TL/porter/packs/HKMC_DiPO.bridge HKMC_DiPO ' '$WORK/vm.log' && grep -q 'keep: the kept HKMC_DiPO was made from other inputs: ported again' '$LOGF' && for a in HKMC_GPM PhoneProjection Iap2ServerApp; do grep -q \"keep: \$a uses its result kept\" '$LOGF' || exit 1; done && ! grep -q 'keep: HKMC_DiPO uses' '$LOGF' && grep -q \"sha=\$(grep '^HKMC_DiPO.bridge ' '$TL/porter/packs/INDEX' | cut -d' ' -f2)\" '$KD/HKMC_DiPO.key'"
install 1.0.3 i4
check "keep/hotfix: the version after: all four keep again (HKMC_DiPO's new result was kept) [porter $(nport)]" bash -c "$(declare -f all_rc0 kept_all); APPS4='$APPS4' WORK='$WORK' LOGF='$LOGF'; all_rc0 i4 && kept_all && [ $(nport) = 0 ]"
# ---- 0.8.0 nport (PROCESS-FLOWS 6t "2c. nport"): the native porter tools/nport/nport behind the server flag hud_nport (default OFF; judge_on's rule: flags-override first,
# then the signed list, the first line that names it decides). The fake nport below behaves as tools/nport's interface notes say: a plain dex 035 with a marker (NPORTDEX) and
# report.json one key a line, or the failure FAKE_NPORT names.
printf '[nemesis]\npackage-version=9.9.9\n' > "$TL/../NEMESIS.data"
mkp HKMC_GPM HKMC_GPM; mkindex; rm -rf "${KD:?}" "${R:?}/proc"; rm -f "$PF"
FLAGS=$R/data/nemesis/jmk-updates/flags; FOVR=$R/data/nemesis/jmk-autoplay-hud/flags-override; mkdir -p "${FLAGS%/*}" "${FOVR%/*}"; rm -f "$FLAGS" "$FOVR"
NT=$TL/nport; FX071=$here/fixtures/porter-0.7.1-h46
nport_pkg() {   # the package's nport files: the fake binary, its two pins, rules for HKMC_GPM and FAM
    rm -rf "${NT:?}"; mkdir -p "$NT/rules/HKMC_GPM" "$NT/rules/FAM"
    cat > "$NT/nport" <<'N'
#!/bin/bash
echo "$*" >> "$FAKE_NPORT_LOG"
[ "$1" = port ] && [ $# = 6 ] || { echo "nport usage" >&2; exit 1; }
app=$3 out=$5 rep=$6; a=${app##*/}; a=${a%.odex}
echo $$ > "${FAKE_NPORT_LOG%/*}/nport.pid"
case "$FAKE_NPORT" in
    cant) echo "nport app=$a result=10 rss_kb=1 reason=none of 2 rule files fits this app" >&2; exit 10 ;;
    err) echo "nport app=$a result=1 rss_kb=1 reason=the output cannot be written" >&2; exit 1 ;;
    crash) exit 134 ;;
    hang) exec sleep 30 ;;
    nodex) printf '{\n "head": 0,\n "ctx": 0\n}\n' > "$rep"; exit 0 ;;
    notdex) printf 'garbage' > "$out"; printf '{\n "head": 0,\n "ctx": 0\n}\n' > "$rep"; exit 0 ;;
esac
[ -L "$app" ] && [ -f "$app" ] || { echo "nport app=$a result=1 rss_kb=1 reason=the app is not given as <App>.odex" >&2; exit 1; }
m=NPORTDEX; case "$FAKE_NPORT" in dexoptfail) m=NPORT-DEXOPT-FAIL ;; odexmiss) m=NPORT-ODEX-MISS ;; esac
printf '{\n "engine": "nport",\n "pack": "p",\n "app": "%s",\n "rules": "%s",\n "rules_file": "a-0123456789ab.jnp",\n "merged": 1,\n "head": %s,\n "ctx": %s,\n "pins": 3\n}\n' \
    "$a" 89abcdef0123456789abcdef0123456789abcdef0123456789abcdef01234567 "${FAKE_NHEAD:-0}" "${FAKE_NCTX:-0}" > "$rep"
{ printf 'dex\n035\0'; printf '%s' "$m"; printf 'Y%.0s' $(seq 1 300); } > "$out"
echo "nport app=$a rules=a-0123456789ab.jnp dex=deadbeef parse_ms=1 hier_ms=1 deodex_ms=1 port_ms=1 write_ms=1 rss_kb=900 restored=0 pins=3 merged=1 added=0 new_classes=1" >&2
exit 0
N
    chmod 0644 "$NT/nport"   # the zip's exec bit may not survive on the car: hud-step sets it (as for lpatch)
    sum "$NT/nport" > "$NT/nport.md5"; echo "0f1e2d3c4b5a69788796a5b4c3d2e1f00f1e2d3c4b5a69788796a5b4c3d2e1f0  nport" > "$NT/nport.sha256"
    echo JNP1 > "$NT/rules/HKMC_GPM/a-0123456789ab.jnp"; echo JNP1 > "$NT/rules/FAM/a-0123456789ab.jnp"
}
ENGN='nport+89abcdef:0f1e2d3c'
nsig() {   # nsig <tag>: all the run leaves, pids and times aside: exit | stdout | the .ports line (epoch aside) | odex md5 | VM calls | hud-ask calls | the log (date and nport: lines aside) | keep key
    # NSKIP=1: the odexcheck nport's own result got (one hud-ask call, its two log lines) is left out, so a fallback after it compares with the OFF run
    local p=-
    [ -f "$PF" ] && p=$(grep '^HKMC_GPM ' "$PF" | awk '{ $4 = "T"; if ($5 == "-") $5 = "n"; print }')   # "-" (0.7.x) = "n" (12-18, decisions a8e970b5): both "not mounted yet"
    { echo "rc=$RC"; echo "$OUT"; echo "ports=$p"; if [ -s "$WORK/out" ]; then sum "$WORK/out"; else echo nodex; fi
      echo "-- vm"; cat "$WORK/vm.log"
      # nport's word on portrec's --mode (12-18 PM: nport=<s> ported, nport=<s>:<why> porter.jar after it) exists only when nport ran: out of a fallback's comparison with OFF
      echo "-- ask"; awk -v k="${NSKIP:-}" 'k != "" && /^odexcheck/ && n < 2 { n++; next } { print }' "$WORK/fake.log" | sed -E 's/ nport=[0-9-]+(:[a-z0-9]+)?//'
      echo "-- log"; [ -f "$LOGF" ] && grep -v -- ': nport: ' "$LOGF" | sed -e 's/^.* hud-step odex /hud-step odex /' \
          | awk -v k="${NSKIP:-}" 'k != "" && /hud-ask odexcheck set=.*exit 10/ { next } k != "" && /nport marker/ { next } { print }'
      echo "-- keep"; cat "$KD/HKMC_GPM.key" 2>/dev/null; } \
        | sed -E 's/jmk-hud-step\.[0-9]+/jmk-hud-step.P/g; s/ in [0-9]+ s/ in N s/g; s/took [0-9]+ s/took N s/g; s#hud-step(-071)?: line [0-9]+:#hud-step: line L:#g; s#hud-step(-071)?\[[0-9]+\]:#hud-step[L]:#g' > "$WORK/nsig.$1"
    sum "$WORK/nsig.$1"
}
nlines() { grep -c -- ': nport: ' "$LOGF" 2>/dev/null; }
check "nport OFF gate: fixtures/porter-0.7.1-h46/hud-step is ffff8b91's hud-step (md5 ce4682ac)" test "$(sum "$FX071/hud-step")" = ce4682ac674d176092d5b4a6261ca661
cp "$FX071/hud-step" "$TL/hud-step-071"; chmod 0755 "$TL/hud-step-071"
# OFF GATE (owner 12-17: the switch OFF leaves today's path byte for byte): seven car cases x six ways, each against ffff8b91's hud-step on the same fake car with the same package
# (nport files in it): the same exit, stdout, .ports line, odex, VM calls, hud-ask calls (portok, odexcheck, portrec with --engine / --mode), log and keep key; nport never run.
#   off = no flags file; off0 = hud_nport=0 in the list; ovr = flags-override hud_nport=0 over the list's hud_nport=1;
#   ON where nport cannot be used, the same result and ONE log line more ("nport: …"): nobin = no tools/nport/nport, norules = no rules for the pack, pin = not nport.md5's build.
# Cases: port, fam (fam/v040), nofam (no family fits: 10 before nport), pin (porter.jar not the pin: 10 before nport), refuse (porter refuses: 10), ctxoff (hud-ask ctx=off), keep (a kept result).
# Run under ${JMK_SH:-sh}; lp-ci runs this whole file under sh and again under mksh (suites.txt), so both shells pass the gate.
ncase() {   # ncase <case>: the car's case (FAKE_* for nrun) and a clean state
    NC_PACK=; NC_FAM=; NC_PORTER=; NC_CTX=; rm -rf "${KD:?}"; rm -f "$PF"; cp "$WORK/pj.keep" "$TL/porter/porter.jar"
    case $1 in
        fam) NC_PACK=FAM; NC_FAM=v040 ;;
        nofam) NC_PACK=FAM; NC_FAM=none ;;
        pin) echo "OTHER JAR" > "$TL/porter/porter.jar" ;;
        refuse) NC_PORTER=refuse ;;
        ctxoff) NC_CTX=off ;;
    esac
}
nrun() { HS=$1 FAKE_PACK=$NC_PACK FAKE_FAMILY=$NC_FAM FAKE_PORTER=$NC_PORTER FAKE_CTX=$NC_CTX run odex HKMC_GPM; }
nway() {   # nway <way>: the flags files and the package for that way
    rm -f "$FLAGS" "$FOVR"; nport_pkg
    case $1 in
        off) ;;
        off0) printf 'hud_judge=0\nhud_nport=0\n' > "$FLAGS" ;;
        ovr) echo hud_nport=0 > "$FOVR"; echo hud_nport=1 > "$FLAGS" ;;
        nobin) echo hud_nport=1 > "$FLAGS"; rm -f "$NT/nport" ;;
        norules) echo hud_nport=1 > "$FLAGS"; rm -rf "${NT:?}/rules/HKMC_GPM" "${NT:?}/rules/FAM" ;;
        pin) echo hud_nport=1 > "$FLAGS"; echo 00000000000000000000000000000000 > "$NT/nport.md5" ;;
    esac
}
for c in port fam nofam pin refuse ctxoff keep; do
    cc=$c; [ $c = keep ] && cc=port
    nway off; ncase $cc; [ $c = keep ] && nrun hud-step-071 >/dev/null; nrun hud-step-071; REF=$(nsig ref)
    for way in off off0 ovr nobin norules pin; do
        nway $way; ncase $cc; : > "$WORK/nport.log"; [ $c = keep ] && nrun hud-step >/dev/null; nrun hud-step; GOT=$(nsig got); NL=$(nlines)
        want=0; case $way in nobin|norules|pin) case $c in pin|nofam) ;; *) want=1 ;; esac ;; esac   # porter.jar not pinned / no family fits: nport is never reached (a kept result: nport's slot is asked first, audit 12-18 #2)
        if [ "$GOT" = "$REF" ] && [ "$NL" = $want ] && [ ! -s "$WORK/nport.log" ]; then
            ok "nport OFF gate [${JMK_SH:-sh}] $c / $way: the same as ffff8b91 (exit $RC; nport: lines $NL)"
        else
            fail "nport OFF gate [${JMK_SH:-sh}] $c / $way" "nport: lines $NL (want $want), nport runs $(grep -c . "$WORK/nport.log"); diff: $(diff "$WORK/nsig.ref" "$WORK/nsig.got" | head -6 | tr '\n' '|' | cut -c1-400)"
        fi
    done
    if [ $c = ctxoff ]; then   # ON with every nport file there and hud-ask ctx=off: not run (the rules carry ctx on), one line, the porter as before
        nway off; echo hud_nport=1 > "$FLAGS"; ncase ctxoff; : > "$WORK/nport.log"; nrun hud-step; GOT=$(nsig got)
        check "nport OFF gate [${JMK_SH:-sh}] ctxoff / on: nport not run (hud-ask ctx=off), one line, the same as ffff8b91" \
            bash -c "[ '$GOT' = '$REF' ] && [ $(nlines) = 1 ] && grep -q 'nport: hud-ask ctx=off for HKMC_GPM' '$LOGF' && [ ! -s '$WORK/nport.log' ]"
    fi
done
rm -f "$TL/hud-step-071"
# ---- ON: nport ports; every failure falls back to porter.jar and ends exactly as OFF
nway off; ncase port; nrun hud-step; OFFSIG=$(nsig off)
check "nport OFF: no nport= word to AutoPlay, the .ports line's fifth word is \"n\"" \
    bash -c "! grep -q 'nport=' '$WORK/fake.log' && [ \"\$(awk '\$1 == \"HKMC_GPM\" { print \$5 }' '$PF')\" = n ]"
echo hud_nport=1 > "$FLAGS"
ncase port; : > "$WORK/nport.log"; nrun hud-step
NW=$(grep -o 'jmk-hud-step\.[0-9]*' "$WORK/nport.log" | head -1)
check "nport ON: exit 0, the odex holds nport's dex (not porter's), porter.jar and PortCheck dz never run (1 VM start: PortCheck multi)" \
    bash -c "[ $RC = 0 ] && grep -q NPORTDEX '$WORK/out' && ! grep -q XXXXXXXX '$WORK/out' && ! grep -q porter.Main '$WORK/vm.log' && ! grep -q 'PortCheck dz' '$WORK/vm.log' && [ \$(grep -c . '$WORK/vm.log') = 1 ]"
check "  nport ran once as its interface notes say: port <rules/<pack>> <work>/n/<App>.odex (a link to <in>) <root>/system/framework <work>/classes.dex <work>/nport.json" \
    bash -c "[ \$(grep -c . '$WORK/nport.log') = 1 ] && grep -qx 'port $NT/rules/HKMC_GPM $R/data/local/tmp/$NW/n/HKMC_GPM.odex $R/system/framework $R/data/local/tmp/$NW/classes.dex $R/data/local/tmp/$NW/nport.json' '$WORK/nport.log'"
check "  the log: nport's own line, 'nport ported HKMC_GPM in N s (rules 89abcdef, …; no VM)', 'built HKMC_GPM.odex by nport (pack HKMC_GPM, odexcheck ok'" \
    bash -c "grep -q 'nport: nport app=HKMC_GPM rules=a-0123456789ab.jnp' '$LOGF' && grep -q 'nport ported HKMC_GPM in [0-9]* s (rules 89abcdef, head-insert 0, context-hunk 0; no VM)' '$LOGF' && grep -q 'built HKMC_GPM.odex by nport (pack HKMC_GPM, odexcheck ok, code ' '$LOGF'"
check "  odexcheck once (strict, the pack's ours.txt); portrec 0 --engine $ENGN; the .ports line and nport's keep key (keep/nport/, line 2) carry eng=$ENGN" \
    bash -c "[ \$(grep -c '^odexcheck-args' '$WORK/fake.log') = 1 ] && grep -q -- '--ours $TL/porter/packs/HKMC_GPM/ours.txt' '$WORK/fake.log' && grep '^portrec ' '$WORK/fake.log' | grep -q -- ' HKMC_GPM 0 .*--engine $ENGN --odex ' && grep -q ' eng=$ENGN deps=1234abcd5678\$' '$PF' && sed -n 2p '$KD/nport/HKMC_GPM.key' | grep -q ' eng=$ENGN\$' && [ ! -f '$KD/HKMC_GPM.key' ]"
check "  nport's seconds to the server (12-18 PM, the fences' car number): the word nport=<s> (no reason) on portrec's --mode, the same s as 'nport ported … in <s> s'; not in .ports" \
    bash -c "s=\$(sed -n 's/.*nport ported HKMC_GPM in \([0-9]*\) s .*/\1/p' '$LOGF'); [ -n \"\$s\" ] && grep '^portrec ' '$WORK/fake.log' | grep -qE -- \" nport=\$s( |\\\$)\" && ! grep -q 'nport=' '$PF'"
ncase port; FAKE_NHEAD=1 FAKE_NCTX=2 nrun hud-step   # a fresh car: with nport's kept result from the run above, nport would not run (audit 12-18 #2)
check "nport ON: the report's head / ctx make the mode word as porter's do (odex-h1-c2)" bash -c "[ $RC = 0 ] && grep -q -- '--mode odex-h1-c2 fam=base ctx=on' '$WORK/fake.log' && grep -q 'head-insert 1, context-hunk 2' '$LOGF'"
ncase fam; : > "$WORK/nport.log"; nrun hud-step
check "nport ON, a pack with fam/ (v040): rules/FAM given, the family's ours.txt to odexcheck, mode -fv040, porter.jar not run" \
    bash -c "[ $RC = 0 ] && grep -q '^port $NT/rules/FAM ' '$WORK/nport.log' && grep -q -- '--ours $TL/porter/packs/FAM/fam/v040/ours.txt' '$WORK/fake.log' && grep -q -- '--mode odex-fv040 fam=v040' '$WORK/fake.log' && ! grep -q porter.Main '$WORK/vm.log'"
# every way nport can fail: the porter path runs and ends EXACTLY as with the switch OFF (nsig: exit, stdout, .ports, odex, VM / hud-ask calls, log without the nport: lines, keep key)
for f in cant err crash hang wall nodex notdex dexoptfail odexmiss; do
    ff=$f; ng=2; nw=120; [ $f = wall ] && { ff=hang; ng=60; nw=3; }   # wall: a run that never hits 60 s without cpu time is stopped by the 120 s wall fence (here 3 s; 12-18 decisions d9193944)
    ncase port; : > "$WORK/nport.log"; rm -f "$WORK/nport.pid"; NGUARD=$ng NWALL=$nw FAKE_NPORT=$ff nrun hud-step
    sk=; [ $f = odexmiss ] && sk=1; GOT=$(NSKIP=$sk nsig f)
    case $f in cant) w='exit 10' ;; err) w='exit 1' ;; crash) w='exit 134' ;; hang) w='it did not finish (no cpu time for 2 s)' ;; wall) w='it did not finish (still running after 3 s)' ;; nodex) w='exit 0 without its dex or report' ;;
               notdex) w='its output is not a dex' ;; dexoptfail) w='dexopt did not make a whole odex of it' ;; odexmiss) w='it fails the on-car check' ;; esac
    NP=$(cat "$WORK/nport.pid" 2>/dev/null)
    case $f in cant) nw=exit10 ;; err) nw=exit1 ;; crash) nw=exit134 ;; hang) nw=nocpu ;; wall) nw=wall ;; nodex) nw=nodex ;; notdex) nw=notdex ;; dexoptfail) nw=dexopt ;; odexmiss) nw=odexcheck ;; esac
    if [ "$GOT" = "$OFFSIG" ] && grep -q "nport: HKMC_GPM not ported by nport ($w): porter.jar ports it" "$LOGF" && grep '^portrec ' "$WORK/fake.log" | grep -qE -- " nport=[0-9]+:$nw( |\$)" && grep -q porter.Main "$WORK/vm.log" && [ -s "$WORK/nport.log" ] \
       && { [ -z "$NP" ] || ! kill -0 "$NP" 2>/dev/null; } && grep -q XXXXXXXX "$WORK/out" && ! grep -q NPORT "$WORK/out"; then
        ok "nport ON, nport fails ($f): '$w', porter.jar ports (its report says nport=<s>:$nw), the result the same as OFF (exit $RC)"
    else
        fail "nport ON, nport fails ($f)" "diff: $(diff "$WORK/nsig.off" "$WORK/nsig.f" | head -6 | tr '\n' '|' | cut -c1-300) log: $(grep 'nport: HKMC' "$LOGF" | cut -c1-200)"
    fi
done
check "nport guard: the wall fence is 120 s on the car (was 10 x 60 = 600 s; decisions d9193944)" grep -qF 'NPORT_WALL=120; [ -z "$R" ] || NPORT_WALL=${JMK_NPORT_WALL:-120}' "$PK/tools/hud-step"
check "  nport_run stops at 60 s without cpu time or at the wall fence" grep -qF 'while kill -0 "$pid" 2>/dev/null && [ $idle -lt $NPORT_GUARD ] && [ $n -lt $NPORT_WALL ]; do' "$PK/tools/hud-step"
check "  odexmiss: nport's odex reached odexcheck (2 odexcheck calls: nport's, then porter's)" bash -c "[ \$(grep -c '^odexcheck-args' '$WORK/fake.log') = 2 ]"
# porter.jar refuses too after nport could not: stock (10), as OFF
nway off; ncase refuse; nrun hud-step; RSIG=$(nsig r); echo hud_nport=1 > "$FLAGS"
ncase refuse; FAKE_NPORT=cant nrun hud-step; GOT=$(nsig f)
check "nport ON, nport exit 10 and porter.jar refuses: 10, the app stays stock, the same as OFF" bash -c "[ $RC = 10 ] && [ '$GOT' = '$RSIG' ] && [ ! -s '$WORK/out' ]"
# a signal while nport runs: port_signal stops it (JPID), one portrec 10, a pass
ncase port; rm -f "$WORK/nport.pid"; : > "$WORK/nport.log"; export FAKE_NPORT=hang FAKE_NPORT_LOG=$WORK/nport.log JMK_NPORT_GUARD=60; runbg HKMC_GPM
i=0; while [ ! -s "$WORK/nport.pid" ] && [ $i -lt 120 ]; do sleep 0.5; i=$((i + 1)); done; sleep 1; NP=$(cat "$WORK/nport.pid" 2>/dev/null)
kill -TERM "$HP"; wait "$HP"; RC=$?; sleep 0.5; unset FAKE_NPORT FAKE_NPORT_LOG JMK_NPORT_GUARD
check "nport ON, TERM while nport runs: a pass (10) 'stopped by signal TERM', one portrec 10, nport stopped, porter.jar never run" \
    bash -c "[ $RC = 10 ] && [ -n '$NP' ] && ! kill -0 '$NP' 2>/dev/null && [ \$(grep -c '^portrec ' '$WORK/fake.log') = 1 ] && grep '^portrec ' '$WORK/fake.log' | grep -q ' HKMC_GPM 10 .*--why stopped by signal TERM' && ! grep -q porter.Main '$WORK/vm.log'"
# keep (audit 12-18 #2): two slots, never mixed. nport's result in keep/nport/<App>.key + .odex (eng=nport:<binary 8>:<rules md5s>; line 2 eng=nport+<rules 8>:<binary 8>),
# porter.jar's in keep/<App>.key + .odex as before. ON: nport's kept result, nport, porter.jar's kept result, porter.jar. OFF: porter.jar's kept result, porter.jar.
nkey() { head -1 "$KD/nport/HKMC_GPM.key" 2>/dev/null; }
ncase port; : > "$WORK/nport.log"; nrun hud-step; NOD=$(md5 -r "$WORK/out" | cut -c1-32)
check "nport keep: ON: nport ports, its result kept in nport's slot only (keep/nport/HKMC_GPM.key, eng=nport:0f1e2d3c:<rules md5s>; line 2 eng=nport+89abcdef:0f1e2d3c), no porter.jar key" \
    bash -c "[ $RC = 0 ] && [ \$(grep -c . '$WORK/nport.log') = 1 ] && grep -q 'keep (nport): HKMC_GPM kept for a later install' '$LOGF' && [ ! -f '$KD/HKMC_GPM.key' ] \
        && head -1 '$KD/nport/HKMC_GPM.key' | grep -q ' eng=nport:0f1e2d3c:[0-9a-f]\{32\}\(,[0-9a-f]\{32\}\)* deps=' && sed -n 2p '$KD/nport/HKMC_GPM.key' | grep -q ' eng=nport+89abcdef:0f1e2d3c$'"
: > "$WORK/nport.log"; nrun hud-step
check "nport keep: ON again: nport's kept result is used: nport not run, porter.jar not run, the same odex; .ports and portrec name nport's engine" \
    bash -c "[ $RC = 0 ] && grep -q 'keep (nport): HKMC_GPM uses its result kept from an earlier install .*: nport is not run' '$LOGF' && [ ! -s '$WORK/nport.log' ] && ! grep -q porter.Main '$WORK/vm.log' \
        && [ \"\$(md5 -r '$WORK/out' | cut -c1-32)\" = '$NOD' ] && grep -q 'built HKMC_GPM.odex by nport (pack HKMC_GPM, the kept result' '$LOGF' && grep '^HKMC_GPM 0 ' '$PF' | grep -q ' eng=nport+89abcdef:0f1e2d3c ' \
        && grep '^portrec ' '$WORK/fake.log' | tail -1 | grep -q -- '--engine nport+89abcdef:0f1e2d3c'"
rm -f "$FLAGS"; : > "$WORK/nport.log"; NK=$(nkey); nrun hud-step
check "nport keep: then OFF (the repair after nport_off_check): porter.jar ports, its result kept in its own slot; nport's slot left as it was" \
    bash -c "[ $RC = 0 ] && grep -q porter.Main '$WORK/vm.log' && grep -q XXXXXXXX '$WORK/out' && head -1 '$KD/HKMC_GPM.key' | grep -q 'eng=porter+p:' && [ \"\$(head -1 '$KD/nport/HKMC_GPM.key')\" = '$NK' ] && [ ! -s '$WORK/nport.log' ] \
        && grep '^HKMC_GPM 0 ' '$PF' | grep -q ' eng=porter+p:'"
echo hud_nport=1 > "$FLAGS"; : > "$WORK/nport.log"; nrun hud-step
check "nport keep: ON again with a kept porter.jar result: nport's slot comes first (its kept result: no nport run, no porter.jar), so a canary measures every car" \
    bash -c "[ $RC = 0 ] && grep -q 'keep (nport): HKMC_GPM uses its result kept' '$LOGF' && [ ! -s '$WORK/nport.log' ] && ! grep -q porter.Main '$WORK/vm.log' && [ \"\$(md5 -r '$WORK/out' | cut -c1-32)\" = '$NOD' ]"
rm -f "$FLAGS"; : > "$WORK/nport.log"; nrun hud-step
check "nport keep: OFF again: porter.jar's kept result is used (no porter.jar run of up to 900 s, no nport)" \
    bash -c "[ $RC = 0 ] && grep -q 'keep: HKMC_GPM uses its result kept .*: the porter is not run' '$LOGF' && ! grep -q porter.Main '$WORK/vm.log' && [ ! -s '$WORK/nport.log' ] && grep -q XXXXXXXX '$WORK/out'"
echo hud_nport=1 > "$FLAGS"; echo 'other rules' >> "$NT/rules/HKMC_GPM/a-0123456789ab.jnp"; : > "$WORK/nport.log"; nrun hud-step
check "nport keep: ON with other rules files: nport's kept result is not taken ('keep (nport): … made from other inputs'), nport ports again" \
    bash -c "[ $RC = 0 ] && grep -q 'keep (nport): the kept HKMC_GPM was made from other inputs: ported again' '$LOGF' && [ \$(grep -c . '$WORK/nport.log') = 1 ] && grep -q 'built HKMC_GPM.odex by nport' '$LOGF'"
rm -rf "${NT:?}" "${KD:?}"; rm -f "$FLAGS" "$FOVR"
printf '[nemesis]\npackage-version=9.9.9\n' > "$TL/../NEMESIS.data"
PIN=$(sed -n '/# keep-pin-start/,/# keep-pin-end/p;/^make_odex() {/,/^}/p' "$PK/tools/hud-step" | python3 -I -c 'import sys,hashlib;print(hashlib.md5(sys.stdin.buffer.read()).hexdigest())')
check "keep: the steps after the porter and make_odex are pinned (changed them? raise KEEP_V in hud-step, then this pin) [$PIN]" test "$PIN" = 43f6b50d52dc3279f90f426dfaefe821
echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
