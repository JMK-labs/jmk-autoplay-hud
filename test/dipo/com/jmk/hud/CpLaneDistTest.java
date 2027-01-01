package com.jmk.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */

/**
 * HUD 1.0.6 (Issue #92): unit tests for CarPlay lane-below distance hiding, one-time clear on switch/end,
 * AA untouched, and revert switch persist.gen5w.hud.cpldist.on.
 */
public final class CpLaneDistTest {
    private static int pass, fail;

    private static void eq(String name, Object want, Object got) {
        if ((want == null && got == null) || (want != null && want.equals(got))) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL  " + name + ": want=" + want + " got=" + got);
        }
    }

    /** Faithful model of LeafiaGuide$Label + LeafiaGuide$Pub + patched laneMeters/sent/tbt0/end0. */
    private static final class GuideSim {
        static final String OFF = "OFF";
        final List<String> remainCalls = new ArrayList<String>();

        static final class Label {
            boolean on;
            boolean pendingClear;
            boolean pendingSet;
            String last;
            String desired;
        }

        static final class Pub {
            final String role;
            final Label label = new Label();
            boolean shown;
            int live;
            int ld = -1;
            Pub(String role) { this.role = role; }
        }

        final Pub AA = new Pub("aa");
        final Pub CP = new Pub("cp");

        int laneMeters(Pub p) {
            if (p == CP && !Out.cpLaneDistOn()) return -1;
            return p.ld;
        }

        void flushLabel(Label l) {
            if (l.pendingClear) {
                remainCalls.add(OFF);
                l.on = false;
                l.last = null;
                l.pendingClear = false;
            }
            if (l.pendingSet && l.desired != null) {
                if (!l.on || !l.desired.equals(l.last)) {
                    remainCalls.add(l.desired);
                    l.on = true;
                    l.last = l.desired;
                }
                l.pendingSet = false;
            }
        }

        void labelOff(Label l, boolean force) {
            l.desired = null;
            l.pendingSet = false;
            if (!force && !l.on && !l.pendingClear) return;
            l.pendingClear = true;
            flushLabel(l);
        }

        void label(Label l, int meters) {
            if (meters < 0) {
                labelOff(l, false);
                return;
            }
            l.desired = meters + "m";
            l.pendingSet = true;
            flushLabel(l);
        }

        void tbt0(Pub p, int turnMeters) {
            p.live = 1;
            p.ld = turnMeters;
            if (p.shown) {
                label(p.label, laneMeters(p));
            }
        }

        void sent(Pub p, int n) {
            boolean prevShown = p.shown;
            if (n > 0) {
                p.live = 1;
                p.shown = true;
                int v5 = laneMeters(p);
                if (!prevShown && v5 < 0 && p == CP) {
                    p.label.pendingClear = true;
                }
                label(p.label, v5);
            } else {
                p.shown = false;
                labelOff(p.label, false);
            }
        }

        void end0(Pub p) {
            boolean force = (p.live == 1 || p.label.on || p.label.pendingClear);
            p.shown = false;
            p.live = 0;
            p.ld = -1;
            labelOff(p.label, force);
        }
    }

    public static void main(String[] args) {
        final Map<String, String> props = new HashMap<String, String>();
        Trig.Env saved = Trig.env;
        try {
            Trig.env = new Trig.Env() {
                public int kmh() { return -1; }
                public String prop(String k) {
                    String v = props.get(k);
                    return v == null ? "" : v;
                }
            };

            // 0. Property length & switch parsing
            eq("prop name <= 31B", true, "persist.gen5w.hud.cpldist.on".length() <= 31);
            eq("default absent -> cpLaneDistOn false (new behavior ON)", false, Out.cpLaneDistOn());
            props.put("persist.gen5w.hud.cpldist.on", "0");
            eq("0 -> cpLaneDistOn false", false, Out.cpLaneDistOn());
            props.put("persist.gen5w.hud.cpldist.on", "1");
            eq("1 -> cpLaneDistOn true (revert switch)", true, Out.cpLaneDistOn());
            props.remove("persist.gen5w.hud.cpldist.on");

            // 1. CP lane + turn distance -> no distance shown (only 1 initial clear, never repeats on updates/next lanes)
            GuideSim s1 = new GuideSim();
            s1.tbt0(s1.CP, 1300);
            eq("1a: CP tbt0 before lanes -> 0 calls", 0, s1.remainCalls.size());
            s1.sent(s1.CP, 4);
            eq("1b: CP first lane -> 1 clear only (no 1300m shown)", "[OFF]", s1.remainCalls.toString());
            s1.tbt0(s1.CP, 1200);
            s1.sent(s1.CP, 6);
            s1.tbt0(s1.CP, 1100);
            s1.tbt0(s1.CP, 186); // even at turn junction, CP still hides lane-below distance
            s1.sent(s1.CP, 4);
            eq("1c: subsequent CP lanes & turn ticks -> 0 repeated clears, 0 distances", "[OFF]", s1.remainCalls.toString());
            s1.end0(s1.CP);
            eq("1d: CP guidance end -> 1 clear on end", "[OFF, OFF]", s1.remainCalls.toString());
            s1.end0(s1.CP);
            eq("1e: repeated CP end -> 0 extra clears", "[OFF, OFF]", s1.remainCalls.toString());

            // 2. AA -> CP switch: lingering AA distance cleared ONCE when CP lane appears, not repeated
            GuideSim s2 = new GuideSim();
            s2.tbt0(s2.AA, 300);
            s2.sent(s2.AA, 4);
            eq("2a: AA shows 300m", "[300m]", s2.remainCalls.toString());
            // CP starts without AA calling end0 (role switch)
            s2.tbt0(s2.CP, 707);
            s2.sent(s2.CP, 5);
            eq("2b: AA -> CP first lane clears lingering AA distance ONCE", "[300m, OFF]", s2.remainCalls.toString());
            s2.sent(s2.CP, 4);
            s2.tbt0(s2.CP, 500);
            eq("2c: CP stays silent after initial clear", "[300m, OFF]", s2.remainCalls.toString());

            // 3. CP -> AA switch: AA distance reappears unchanged
            s2.end0(s2.CP);
            s2.AA.shown = false;
            s2.AA.label.on = false;
            s2.tbt0(s2.AA, 250);
            s2.sent(s2.AA, 3);
            eq("3a: CP -> AA shows AA distance again", "[300m, OFF, OFF, 250m]", s2.remainCalls.toString());
            s2.tbt0(s2.AA, 200);
            eq("3b: AA updates distance normally", "[300m, OFF, OFF, 250m, 200m]", s2.remainCalls.toString());

            // 4. Revert switch persist.gen5w.hud.cpldist.on=1 restores legacy CP distance display
            props.put("persist.gen5w.hud.cpldist.on", "1");
            GuideSim s4 = new GuideSim();
            s4.tbt0(s4.CP, 1300);
            s4.sent(s4.CP, 4);
            s4.tbt0(s4.CP, 1200);
            eq("4a: revert switch ON restores CP turn distance under lanes", "[1300m, 1200m]", s4.remainCalls.toString());
            s4.end0(s4.CP);
            eq("4b: revert switch ON clears on end", "[1300m, 1200m, OFF]", s4.remainCalls.toString());
            props.remove("persist.gen5w.hud.cpldist.on");
        } finally {
            Trig.env = saved;
        }
        System.out.println("CpLaneDistTest: " + pass + " ok, " + fail + " bad");
        if (fail > 0) System.exit(1);
    }
}
