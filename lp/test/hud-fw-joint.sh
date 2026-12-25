# sourced by hud-fw-test.sh: the HUD add-on and Wireless AutoPlay after one firmware update, both packages' real code on one fake car (PROCESS-FLOWS 6z.4 here, 5f in Wireless AutoPlay's branch)
echo "---- both packages after one firmware update"
command -v javac >/dev/null 2>&1 || PATH="/opt/homebrew/opt/openjdk@17/bin:$PATH"
mkdir -p "$WORK/j"
javac -nowarn -encoding UTF-8 -sourcepath "$(echo "$AP"/contr*/src):$AP/apps/jmk-autoplay/src" -d "$WORK/j" "$here/FwJoint.java" 2> "$WORK/j.err" || { cat "$WORK/j.err"; eq "AutoPlay's real classes compile" yes no; }
both() {   # a car with both up on V039, then flashed to V040 and started: both down
    car; python3 - "$T/system/xbin/nemesis" <<'P'
import sys
p=sys.argv[1]; s=open(p).read(); a='    "livepatch repair") '; assert s.count(a)==1
# AutoPlay's one output (its cfg): built from the firmware's own file, mounted at once (outside NEMESIS's job mode); a cut run builds nothing
s=s.replace(a,a+'if [ "$3" = jmk-autoplay ]; then echo "ap" >> "$R/order"; [ -n "$AP_CUT" ] && exit 9; cp "$R/fw" "$R/ap.built"; touch "$R/ap.up"; exit 0; fi; echo hud >> "$R/order"; ')
open(p,'w').write(s)
P
    cp "$T/fw" "$T/ap.built"; BOOTS=-1; reboot; ap 1 p > /dev/null; flash V040; reboot; : > "$T/order"; BOOTS=0
}
reboot() {   # the unit starts again: both services die, NEMESIS mounts what still fits, the stock reads the features
    BOOTS=$((BOOTS + 1)); hudgone; boot; rm -f "$T/ap.up" "$T/ap.features" "$T/data/nemesis/jmk-autoplay/marked"
    if cmp -s "$T/fw" "$T/ap.built"; then touch "$T/ap.up" "$T/ap.features"; fi
}
hudgone() { local p; for p in "$T"/proc/[0-9]*; do [ -d "$p" ] && rmdir "$p"; done; }
hud() { svc 2>/dev/null; local l; [ -f "$ST/fw-wait" ] || return 0; while IFS= read -r l; do case "$l" in pid=*) mkdir -p "$T/proc/${l#pid=}" ;; esac; done < "$ST/fw-wait" 2>/dev/null; return 0; }   # one pass of the HUD's service, which then stays alive for the car
ap() { JMK_HUD_TEST_ROOT=$T java -cp "$WORK/j" FwJoint "$T" "$1" "$2" 2>&1; }
order() { echo $(cat "$T/order"); }
up() { local h=down a=down; [ "$(st state)" = active ] && h=up; [ -f "$T/ap.up" ] && [ -f "$T/ap.features" ] && a=up; echo "hud $h ap $a"; }
gear() { if [ "$1" = p ]; then export JMK_PARK_WORD=p JMK_PARK_RC=0; else export JMK_PARK_WORD=no JMK_PARK_RC=1; fi; }

both; gear d; hud; ap 20 d > "$T/a"
eq "driving: both wait, neither has begun" "0 0 state=wait" "$(grep -c hud "$T/order") $(grep -c ap "$T/order") $(waitw)"
ap 3 p > "$T/a"; eq "1 both waiting, P, AutoPlay looks first: it leaves the first go to the HUD" "0 1" "$(grep -c . "$T/order") $(grep -c "the HUD add-on's repair goes first: wait" "$T/a")"
gear p; hud; ap 3 p > "$T/a"; eq "  the HUD, then AutoPlay, in one stop" "hud ap" "$(order)"
reboot; hud; ap 3 p > /dev/null; eq "  after ONE reboot both are up" "hud up ap up 1" "$(up) $BOOTS"
for i in 1 2 3; do reboot; hud; ap 5 p > /dev/null; done; eq "  three more boots: no repair by anyone" "hud ap" "$(order)"

both; hud; export AP_CUT=1; ap 3 p > /dev/null; unset AP_CUT; reboot; hud; ap 3 p > "$T/a"
eq "2 HUD done, AutoPlay cut: the next boot has the HUD up and AutoPlay's second start works" "hud ap ap up" "$(order) $([ "$(st state)" = active ] && echo up)"
reboot; hud; ap 3 p > /dev/null; eq "  both up after the next reboot, nobody runs again" "hud up ap up 2 hud ap ap" "$(up) $BOOTS $(order)"

both; export NEM_CUT=1; svc 2>/dev/null; unset NEM_CUT; ap 3 p > "$T/a"
eq "3 the HUD is cut (its service dead, its words still say look): AutoPlay does not wait for it" "hud ap 0 state=look" "$(order) $(grep -c 'goes first' "$T/a") $(waitw)"
reboot; hud; ap 3 p > /dev/null; eq "  the next boot: AutoPlay up, the HUD's second start" "hud ap hud reboot" "$(order) $(st state)"
reboot; hud; ap 3 p > /dev/null; eq "  both up after the next reboot" "hud up ap up 2 hud ap hud" "$(up) $BOOTS $(order)"

both; hud; reboot; hud; ap 3 p > "$T/a"
eq "4 the driver reboots by hand after the HUD's: the HUD is up, AutoPlay goes without a wait" "active hud ap 0" "$(st state) $(order) $(grep -c 'goes first' "$T/a")"
reboot; hud; ap 3 p > /dev/null; eq "  both up after the next reboot" "hud up ap up 2 hud ap" "$(up) $BOOTS $(order)"
both; gear d; hud; reboot; hud; ap 3 d > /dev/null; gear p; hud; ap 3 p > /dev/null; reboot; hud; ap 1 p > /dev/null
eq "  by hand before either has begun: no start is lost, both up" "hud up ap up 2 hud ap" "$(up) $BOOTS $(order)"

both; rm -rf "$ST"; ap 3 p > "$T/a"; eq "no HUD add-on (or one older than this, no fw-wait): AutoPlay waits for nothing" "ap 0" "$(order) $(grep -c 'goes first' "$T/a")"
both; gear d; hud; ap 9 p > /dev/null; eq "a HUD that never gets its P: AutoPlay waits" "" "$(order)"; ap 14 p > "$T/a"; gear p
eq "  ... and goes after 300 s of its own P, once" "ap 1" "$(order) $(grep -c 'did not come in 300 s' "$T/a")"
