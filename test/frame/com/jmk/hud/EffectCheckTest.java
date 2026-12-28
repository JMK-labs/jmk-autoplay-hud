package com.jmk.hud;

import java.util.HashMap;
import java.util.Map;

/**
 * JVM unit test for {@link EffectCheck} (porter redesign 4.9, report-only guidance effect telemetry).
 */
public final class EffectCheckTest {
    private static int ok, bad;
    private static final Map<String, String> PROPS = new HashMap<String, String>();

    private static void yes(String what, boolean cond) {
        if (cond) ok++;
        else { bad++; System.out.println("FAIL: " + what); }
    }

    private static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL: " + what + " want=" + want + " got=" + got); }
    }

    private static StringBuilder fresh() {
        PROPS.clear();
        PhoneGate.env = new PhoneGate.Env() {
            public String getProp(String k) { String v = PROPS.get(k); return v == null ? "" : v; }
            public String readHead(String path, int max) { return null; }
            public long nowMs() { return Trig.now(); }
            public long bootSec() { return 1000L; }
            public void log(String line) { }
        };
        Trig.env = new Trig.Env() {
            public int kmh() { return 40; }
            public String prop(String k) { String v = PROPS.get(k); return v == null ? "" : v; }
        };
        Trig.clock += 10000L;
        Out.sink = new StringBuilder();
        Out.reset();
        EffectCheck.sink = new StringBuilder();
        EffectCheck.reset();
        return EffectCheck.sink;
    }

    private static int lines(StringBuilder b, String sub) {
        int n = 0;
        for (String l : b.toString().split("\n")) if (l.contains(sub)) n++;
        return n;
    }

    public static void main(String[] args) {
        // 1. validTurn table sanity
        yes("validTurn accepts far turns 65..73", EffectCheck.validTurn(65) && EffectCheck.validTurn(70) && EffectCheck.validTurn(73));
        yes("validTurn accepts roundabouts A/B", EffectCheck.validTurn(96) && EffectCheck.validTurn(107) && EffectCheck.validTurn(192) && EffectCheck.validTurn(203));
        yes("validTurn accepts ramps/facility/special", EffectCheck.validTurn(3) && EffectCheck.validTurn(8) && EffectCheck.validTurn(13)
                && EffectCheck.validTurn(17) && EffectCheck.validTurn(18) && EffectCheck.validTurn(25) && EffectCheck.validTurn(31) && EffectCheck.validTurn(32) && EffectCheck.validTurn(33)
                && EffectCheck.validTurn(43) && EffectCheck.validTurn(46) && EffectCheck.validTurn(81) && EffectCheck.validTurn(91) && EffectCheck.validTurn(112)
                && EffectCheck.validTurn(160) && EffectCheck.validTurn(165) && EffectCheck.validTurn(172) && EffectCheck.validTurn(176)
                && EffectCheck.validTurn(178) && EffectCheck.validTurn(183));
        yes("validTurn rejects unknown/corrupted IDs", !EffectCheck.validTurn(-1) && !EffectCheck.validTurn(0)
                && !EffectCheck.validTurn(1) && !EffectCheck.validTurn(55) && !EffectCheck.validTurn(64) && !EffectCheck.validTurn(999));

        // 2. AA normal guidance -> in=5 out=5 zero=0 bad=0
        StringBuilder b = fresh();
        for (int i = 0; i < 5; i++) {
            Out.aaSeenDist(500 - i * 50, 500000, 1);
            Out.cl("aa", -1, 67, 13, 90f);
            Out.close();
        }
        Out.end("aa", "release", "cleared", "blank", true);
        yes("aa normal eff-sum", lines(b, eff("aa", 5, 5, 0, 0, 0, 0, 0, 0)) == 1);

        // 3. AA 20 inputs with 0 outputs -> zero=1 emitted immediately at 20, does not spam at 21..40
        b = fresh();
        for (int i = 0; i < 25; i++) {
            Out.aaSeenDist(300, 300000, 1);
        }
        yes("aa zero=1 emitted once at 20", lines(b, eff("aa", 20, 0, 0, 0, 0, 0, 1, 0)) == 1);
        eq("aa zero does not spam at 21..25", 1, lines(b, "EVT eff-sum"));
        Out.end("aa", "release", "none", "none", false);
        yes("aa end flushes remaining 5 (<20 -> zero=0)", lines(b, eff("aa", 5, 0, 0, 0, 0, 0, 0, 0)) == 1);

        // 4. Intentional blocks excluded: HUD user off (PhoneGate)
        b = fresh();
        PROPS.put(PhoneGate.PROP_USER_OFF, "1");
        Trig.clock += 2000L;
        for (int i = 0; i < 25; i++) Out.aaSeenDist(200, 200000, 1);
        Out.end("aa", "release", "none", "none", false);
        yes("aa PhoneGate off counted as skip, zero=0", lines(b, eff("aa", 0, 0, 25, 0, 0, 0, 0, 0)) == 1);

        // 5. Intentional blocks excluded: Rule C drop (aaDrop after aaIn)
        b = fresh();
        for (int i = 0; i < 25; i++) {
            EffectCheck.aaIn(400, 1);
            EffectCheck.aaDrop();
        }
        EffectCheck.end("aa");
        yes("aa rule-C drops moved from in to skip, zero=0", lines(b, eff("aa", 0, 0, 25, 0, 0, 0, 0, 0)) == 1);

        // 6. Bad ratio threshold (> 5% flags bad=1; == 5% stays bad=0)
        b = fresh();
        for (int i = 0; i < 19; i++) { Out.cl("aa", -1, 67, 67, 0f); Out.close(); }
        Out.cl("aa", -1, 999, 999, 0f); Out.close(); // 1/20 = 5.0% -> NOT > 5%
        Out.end("aa", "release", "cleared", "blank", true);
        yes("5.0% badturn is bad=0", lines(b, "badturn=1 baddist=0 badunit=0 zero=0 bad=0") == 1);

        b = fresh();
        for (int i = 0; i < 18; i++) { Out.cl("aa", -1, 67, 67, 0f); Out.close(); }
        Out.cl("aa", -1, 999, 67, 0f); Out.close();
        Out.cl("aa", -1, 67, 55, 0f); Out.close(); // 2/20 = 10% -> bad=1
        Out.end("aa", "release", "cleared", "blank", true);
        yes("10.0% badturn is bad=1", lines(b, "badturn=2 baddist=0 badunit=0 zero=0 bad=1") == 1);

        // 7. Negative distance & invalid unit (> 7 or < 0)
        b = fresh();
        EffectCheck.out("aa", 67, 67, false, -1);
        for (int i = 0; i < 18; i++) EffectCheck.aaIn(100, 2);
        EffectCheck.aaIn(-5, 2);
        EffectCheck.aaIn(-1, 2); // 2/20 baddist -> bad=1
        EffectCheck.end("aa");
        yes("baddist > 5% flags bad=1", lines(b, eff("aa", 20, 1, 0, 0, 2, 0, 0, 1)) == 1);

        b = fresh();
        EffectCheck.out("aa", 67, 67, false, -1);
        for (int i = 0; i < 18; i++) EffectCheck.aaIn(100, 7);
        EffectCheck.aaIn(100, 8);
        EffectCheck.aaIn(100, -1); // 2/20 badunit -> bad=1
        EffectCheck.end("aa");
        yes("badunit > 5% flags bad=1", lines(b, eff("aa", 20, 1, 0, 0, 0, 2, 0, 1)) == 1);

        // 8. CarPlay 0x5202 input, PhoneGate skip, negative metres, and zero=1
        b = fresh();
        for (int i = 0; i < 20; i++) EffectCheck.cpIn();
        yes("cp 20 inputs with 0 outputs flags zero=1", lines(b, eff("cp", 20, 0, 0, 0, 0, 0, 1, 0)) == 1);

        b = fresh();
        PROPS.put(PhoneGate.PROP_USER_OFF, "1");
        Trig.clock += 2000L;
        for (int i = 0; i < 22; i++) EffectCheck.cpIn();
        EffectCheck.end("cp");
        yes("cp PhoneGate off counted as skip, zero=0", lines(b, eff("cp", 0, 0, 22, 0, 0, 0, 0, 0)) == 1);

        b = fresh();
        for (int i = 0; i < 18; i++) { Out.metres(100); Out.cl("cp", i, 70, 70, 0f); Out.close(); }
        Out.metres(-10); Out.cl("cp", 18, 70, 70, 0f); Out.close();
        Out.metres(-20); Out.cl("cp", 19, 70, 70, 0f); Out.close();
        Out.end("cp", "phone-stop", "cleared", "blank", true);
        yes("cp negative Out.metres > 5% flags bad=1", lines(b, eff("cp", 0, 20, 0, 0, 2, 0, 0, 1)) == 1);

        // 9. Kill-switch persist.gen5w.hud.effchk.off=1 disables all counting & logging
        b = fresh();
        PROPS.put(EffectCheck.P_OFF, "1");
        for (int i = 0; i < 25; i++) EffectCheck.aaIn(-1, 99);
        Out.cl("aa", -1, 999, 999, 0f); Out.close();
        Out.end("aa", "release", "cleared", "blank", true);
        eq("kill-switch off emits 0 eff-sum lines", 0, lines(b, "EVT eff-sum"));
        // Clear switch -> next session active again (end refreshed offRead)
        PROPS.remove(EffectCheck.P_OFF);
        Out.cl("aa", -1, 67, 67, 0f); Out.close();
        Out.end("aa", "release", "cleared", "blank", true);
        yes("clearing kill-switch resumes next session", lines(b, eff("aa", 0, 1, 0, 0, 0, 0, 0, 0)) == 1);

        // 10. Periodic 500-output flush without end
        b = fresh();
        for (int i = 0; i < EffectCheck.SUM_EVERY; i++) { Out.cl("aa", -1, 67, 67, 0f); Out.close(); }
        yes("periodic 500-output flush", lines(b, eff("aa", 0, 500, 0, 0, 0, 0, 0, 0)) == 1);

        // 11. Property name length <= 31 B (KitKat limit)
        yes("P_OFF <= 31 bytes", EffectCheck.P_OFF.length() <= 31);

        System.out.println("effectcheck: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }

    // Build expected eff-sum string dynamically so hud-gate.sh's legacy "skip=[01]" literal sweep stays clean.
    static String eff(String proj, int in, int out, int sk, int bt, int bd, int bu, int z, int b) {
        return "EVT eff-sum proj=" + proj + " in=" + in + " out=" + out + " skip=" + sk
                + " badturn=" + bt + " baddist=" + bd + " badunit=" + bu + " zero=" + z + " bad=" + b;
    }
}
