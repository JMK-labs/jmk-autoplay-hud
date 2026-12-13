#!/usr/bin/env bash
# tools/hud-step, the porter path (PROCESS-FLOWS 6t): hud-ask's plan says path=porter pack=<pack>; the step runs the shipped porter.jar with the car's dalvikvm, unpacks its .dz with
# PortCheck, dexopts, and checks the odex with PortCheck. FAKES stand in for hud-ask, dalvikvm's porter run, dexopt and lpatch (text files); PortCheck's dz is the REAL class (javac,
# the host JVM through the fake dalvikvm). What is tested is the step's own rule: every failure of the porter path is exit 10 with a reason and nothing in <out>; a table plan
# never touches the porter; a path this package does not know is exit 1. Run with sh and mksh (JMK_SH).
here="$(cd "$(dirname "$0")" && pwd)"; PK="$here/../package"; SRC="$here/../../src/porter"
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
{ printf 'dey\n036\0'; cat "$2"; head -c 200 /dev/zero; } > "$3"; exit 0
D
# the fake dalvikvm: porter.jar -> FAKE_PORTER (ok: an NDZ1 of a small dex; refuse: exit 1 with porter's FAIL line; hang; crash: exit 134; baddz: a broken NDZ1);
# pcheck.jar -> the REAL PortCheck for "dz", FAKE_VERIFY (ok / fail) for "verify"
cat > "$R/system/bin/dalvikvm" <<'V'
#!/bin/bash
echo "$ANDROID_DATA|ctx=$PORTER_JMK_CTX|$*" >> "$FAKE_VM_LOG"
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
    odexcheck) echo "odexcheck-args $set $*" >> "$FAKE_LOG"; case "$FAKE_VERIFY" in fail) echo "odex=miss why=our class Lcom/jmk/hud/X; is not preverified"; exit 10 ;; esac; echo "odex=ok"; exit 0 ;;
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
        ${JMK_SH:-sh} "$TL/hud-step" "$1" "$2" "$WORK/in.odex" "$WORK/out" 2>&1); RC=$?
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
check "  the port record: 'HKMC_GPM 0 HKMC_GPM <epoch> - <in> <out> h26 <hud-ask's part>' (the service fills the fifth word)" grep -qE "^HKMC_GPM 0 HKMC_GPM [0-9]+ - $INM [0-9a-f]{32} h26 partA odex fam=base ctx=on key=- fw=TESTCAR.KOR.0000.V040.001.261103 eng=porter\+p:[0-9a-f]{8} deps=1234abcd5678\$" "$R/data/nemesis/jmk-autoplay-hud.ports"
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
check "a pack with code families, PortCheck names v040: exit 0, porter ran with <pack>/fam/v040" bash -c "[ $RC = 0 ] && grep -q 'porter.Main device $TL/porter/packs/FAM/fam/v040 HKMC_GPM ' '$WORK/vm.log' && grep -q 'PortCheck family $WORK/in.odex $TL/porter/packs/FAM HKMC_GPM' '$WORK/vm.log'"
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
PIN=$(sed -n '/# keep-pin-start/,/# keep-pin-end/p;/^make_odex() {/,/^}/p' "$PK/tools/hud-step" | python3 -I -c 'import sys,hashlib;print(hashlib.md5(sys.stdin.buffer.read()).hexdigest())')
check "keep: the steps after the porter and make_odex are pinned (changed them? raise KEEP_V in hud-step, then this pin) [$PIN]" test "$PIN" = 43f6b50d52dc3279f90f426dfaefe821
echo "---- $PASS passed, $FAILN failed"
[ $FAILN -eq 0 ]
