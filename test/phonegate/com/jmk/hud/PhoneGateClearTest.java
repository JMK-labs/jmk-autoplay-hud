package com.jmk.hud;

import android.content.Context;
import android.util.Log;

import com.hkmc.cluster.NavigationCluster;

/**
 * jmk-autoplay-hud 0.7.1: the HUD switch's gate (PhoneGate) on the Mac JVM: the 1 s reading, failures = on, the one clear per off period (TbtClear.ownerClear,
 * the clearing thread passes its own release), the phone roles of Leafia's label, and Out.aaGo with the switch off / on. test/jvm/run-jvm.sh runs it
 * (PhoneGateClearTest:phonegate:frame/stub; the reading and navi priority: test/navipri PhoneGateTest).
 */
public final class PhoneGateClearTest {
    static int ok, bad;

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    /** a device: the property, the clock, the clear */
    static class Dev implements PhoneGate.Env, PhoneGate.Clear {
        String value = "";
        boolean propThrows, nowThrows, clearThrows;
        long t = 5000L;
        int reads, clears;
        final java.util.List<Boolean> inClear = new java.util.ArrayList<Boolean>();
        boolean live = true;

        public String getProp(String name) {
            reads++;
            if (propThrows) throw new RuntimeException("no properties");
            eq("the property read is user.off", "persist.gen5w.hud.user.off", name);
            return value == null ? "" : value.trim();
        }

        public String readHead(String path, int max) {
            return null;   // no navi priority file: phone
        }

        public long nowMs() {
            if (nowThrows) throw new IllegalStateException("clock");
            return t;
        }

        public long bootSec() {
            return 1765000000L;
        }

        public void log(String line) {
            Log.i("JMKHUD", line);
        }

        public boolean clear() {
            clears++;
            // the clear's own sends ask the gate on this thread: they pass (the release's blank frames go out)
            inClear.add(PhoneGate.offNoClear() || PhoneGate.off() || PhoneGate.offFor("aa"));
            if (clearThrows) throw new IllegalStateException("release");
            return live;
        }
    }

    /** the owner TbtClear.register names (GPM GpmNaviTBTManager / DiPO u): its jmkClear runs the release; this one records it */
    public static final class Owner {
        static int n;
        static final NavigationCluster NC = new NavigationCluster();

        public static boolean jmkClear(Context c) {
            n++;
            if (!PhoneGate.offNoClear()) {   // as GPM's sendDestName (its gate) inside releaseGuidance
                NavigationCluster.DestinationName d = new NavigationCluster.DestinationName();
                d.name = "";
                NC.updateTPFlexibleDestinationName(d);
            }
            NC.updateTBTInfo(8, 0, 0f, 0f, -1, 0, 0, 0, -1);
            return true;
        }
    }

    static Dev fresh() {
        Dev d = new Dev();
        PhoneGate.env = d;
        PhoneGate.clearer = d;
        PhoneGate.resetForTest();
        return d;
    }

    public static void main(String[] a) throws Exception {
        // ---- the default (no hud_toggle: the property is never "1"): every answer false, no clear
        Dev d = fresh();
        eq("on: off() false", false, PhoneGate.off());
        eq("on: offNoClear() false", false, PhoneGate.offNoClear());
        eq("on: offFor(aa) false", false, PhoneGate.offFor("aa"));
        eq("on: no clear", 0, d.clears);
        eq("on: one reading for the three calls (1 s cache)", 1, d.reads);
        for (String v : new String[] { "0", "true", "", "yes", "2" }) {
            d = fresh(); d.value = v;
            eq("value '" + v + "' is on (only \"1\" is off)", false, PhoneGate.off());
        }
        d = fresh(); d.value = " 1\n";
        eq("value ' 1' (spaces) is off", true, PhoneGate.off());

        // ---- off: the first off() clears once; offNoClear never clears
        d = fresh(); d.value = "1";
        eq("off: offNoClear() true", true, PhoneGate.offNoClear());
        eq("off: offNoClear() did not clear", 0, d.clears);
        eq("off: off() true", true, PhoneGate.off());
        eq("off: the first off() cleared once", 1, d.clears);
        eq("off: the clearing thread passed every gate during the clear", "[false]", d.inClear.toString());
        eq("off: off() again true", true, PhoneGate.off());
        d.t += 5000; eq("off: 5 s later still true", true, PhoneGate.off());
        d.t += 60000; PhoneGate.off();
        eq("off: no second clear in the same off period", 1, d.clears);
        eq("off: gates answer true outside the clear", true, PhoneGate.offNoClear());
        eq("off: label of aa gated", true, PhoneGate.offFor("aa"));
        eq("off: label of cp gated", true, PhoneGate.offFor("cp"));
        eq("off: the stock navigation's label never", false, PhoneGate.offFor("stocknavi"));
        eq("off: no role never", false, PhoneGate.offFor(null));

        // ---- the 1 s reading
        d = fresh(); d.value = "1";
        PhoneGate.off();
        d.value = "";
        d.t += 999;
        eq("cache: 999 ms after the reading the old answer (off)", true, PhoneGate.offNoClear());
        eq("cache: one reading so far", 1, d.reads);
        d.t += 1;
        eq("cache: at 1000 ms read again: on", false, PhoneGate.offNoClear());
        eq("cache: two readings", 2, d.reads);
        // off again: a new off period, a new clear
        d.value = "1"; d.t += 1000;
        eq("off again: off() true", true, PhoneGate.off());
        eq("off again: cleared once more", 2, d.clears);
        // a clock that goes back reads again
        d.value = ""; d.t -= 10;
        eq("clock back: read again (on)", false, PhoneGate.off());

        // ---- off, then on, then off within the same second: the on reading is what resets the clear
        d = fresh(); d.value = "1";
        PhoneGate.offNoClear();                 // the edge seen first by a send without the clear
        d.t += 1000;
        eq("edge through offNoClear: off() still clears once", true, PhoneGate.off());
        eq("  one clear", 1, d.clears);

        // ---- failures: on (today), never a throw
        d = fresh(); d.value = "1"; d.propThrows = true;
        eq("property read fails: on", false, PhoneGate.off());
        eq("  no clear", 0, d.clears);
        d = fresh(); d.value = "1"; d.nowThrows = true;
        eq("clock fails: on", false, PhoneGate.off());
        eq("  no clear", 0, d.clears);
        d = fresh(); d.value = "1"; d.clearThrows = true;
        eq("clear fails: still off (the update is dropped)", true, PhoneGate.off());
        eq("  the failed clear is not tried at every update", true, PhoneGate.off() && d.clears == 1);
        eq("  logged", true, Log.LINES.toString().contains("HUD switch: off, clear failed"));
        PhoneGate.env = null; PhoneGate.resetForTest();
        eq("no env at all: on", false, PhoneGate.off());
        // the device's own reader with the Mac's SystemProperties stub (no get(String, String)): the reflection fails -> on, for good
        PhoneGate.env = new PhoneGate.AndroidEnv(); PhoneGate.resetForTest();
        eq("AndroidEnv without SystemProperties.get(String, String): on", false, PhoneGate.off());

        // ---- the clear goes to the live owner through TbtClear (register), never the NavigationCluster fallback
        eq("ownerClear before register: false (nothing of this app on the cluster)", false, TbtClear.ownerClear());
        TbtClear.register(new Context(), Owner.class);
        NavigationCluster.CALLS.clear();
        Log.LINES.clear();
        d = fresh(); d.value = "1";
        PhoneGate.clearer = new PhoneGate.Clear() {   // the device's own clear: TbtClear.ownerClear (as PhoneGate's default)
            public boolean clear() { return TbtClear.ownerClear(); }
        };
        eq("owner: off() true", true, PhoneGate.off());
        eq("owner: its jmkClear ran once", 1, Owner.n);
        eq("owner: the release's own destination blank went out (the clearing thread passes)", "[dest , tbt 8]", NavigationCluster.CALLS.toString());
        PhoneGate.off(); PhoneGate.off();
        eq("owner: once per off period", 1, Owner.n);
        eq("owner: log lines", true, Log.LINES.toString().contains("HUD switch: off (persist.gen5w.hud.user.off=1)")
                && Log.LINES.toString().contains("HUD switch: off, cleared (live owner)"));

        // ---- navi priority (6y) also says off, but never starts the clear; a user-off after it does
        final long[] stockAt = new long[] { 0L };
        Dev nv = new Dev() {
            public String readHead(String path, int max) { return "stock " + stockAt[0] + " b1765000000\n"; }
        };
        PhoneGate.env = nv; PhoneGate.clearer = nv; PhoneGate.resetForTest();
        stockAt[0] = nv.t - 100;
        eq("navi stock: off() true", true, PhoneGate.off());
        eq("navi stock: offNoClear() true", true, PhoneGate.offNoClear());
        eq("navi stock: no clear", 0, nv.clears);
        nv.value = "1"; nv.t += 1000; stockAt[0] = nv.t;
        eq("navi stock + user off: off() true", true, PhoneGate.off());
        eq("navi stock + user off: the user's switch clears once", 1, nv.clears);

        // ---- many stock threads at the edge: one clear
        final Dev dm = fresh(); dm.value = "1";
        Thread[] th = new Thread[8];
        final java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        for (int i = 0; i < th.length; i++) {
            th[i] = new Thread(new Runnable() {
                public void run() {
                    try { go.await(); } catch (InterruptedException e) { return; }
                    for (int k = 0; k < 200; k++) PhoneGate.off();
                }
            });
            th[i].start();
        }
        go.countDown();
        for (Thread t : th) t.join();
        eq("8 threads at the edge: one clear", 1, dm.clears);

        // ---- Out.aaGo (GPM updateTBTInfo): off drops the whole update, on draws again; with on the answers are Out's own
        Trig.clock = 0;
        Trig.env = new Trig.Env() {
            public int kmh() { return 36; }
            public String prop(String k) { return k.equals(Out.P_PAIR_OFF) ? "1" : null; }   // hud_aapair at 0 (0.8.4): this script needs rule C to drop another maneuver's first update
        };
        Out.reset();
        NavigationCluster nc = new NavigationCluster();
        Dev g = fresh();
        NavigationCluster.CALLS.clear();
        Out.aaDecide(4, 2, 900, 0); Out.aaDecide(4, 2, 890, 1000);
        Out.aaName("우회전 A로");
        eq("Out on: an accepted update goes", true, Out.aaGo());
        Out.aaNameSend(nc);
        eq("Out on: its name goes", "[name 우회전 A로]", NavigationCluster.CALLS.toString());
        NavigationCluster.CALLS.clear();
        g.value = "1"; g.t += 1000;
        Out.aaDecide(4, 2, 880, 2000);
        Out.aaName("우회전 B로");
        eq("Out off: the update is dropped", false, Out.aaGo());
        eq("Out off: the first off update cleared once", 1, g.clears);
        Out.aaNameSend(nc);
        eq("Out off: no name", "[]", NavigationCluster.CALLS.toString());
        Out.aaDecide(4, 2, 870, 3000);
        eq("Out off: the next update dropped too", false, Out.aaGo());
        eq("Out off: no second clear", 1, g.clears);
        g.value = ""; g.t += 1000;
        Out.aaDecide(4, 2, 860, 4000);
        eq("Out on again: the next update goes", true, Out.aaGo());
        Out.aaNameSend(nc);
        eq("Out on again: the name of its maneuver goes out with it", "[name 우회전 B로]", NavigationCluster.CALLS.toString());
        // the same script with the gate failing (no reading) and with "0": Out's own answers, unchanged
        String[] modes = { "", "0", "fail" };
        String first = null;
        for (String m : modes) {
            Dev h = fresh(); h.value = "fail".equals(m) ? "1" : m; h.propThrows = "fail".equals(m);
            Out.reset();
            NavigationCluster.CALLS.clear();
            StringBuilder r = new StringBuilder();
            Out.aaDecide(4, 2, 900, 0); Out.aaDecide(4, 2, 890, 1000); Out.aaName("N1"); r.append(Out.aaGo()); Out.aaNameSend(nc);
            Out.aaDecide(9, 2, 4000, 2000); Out.aaName("N2"); r.append(Out.aaGo()); Out.aaNameSend(nc);
            Out.aaDecide(9, 2, 3990, 3000); r.append(Out.aaGo()); Out.aaNameSend(nc);
            r.append(NavigationCluster.CALLS);
            if (first == null) first = r.toString();
            eq("Out with the switch on (" + m + "): the same answers", first, r.toString());
            eq("Out with the switch on (" + m + "): no clear", 0, h.clears);
        }
        eq("Out on: rule C's own answers (go, drop, go with the carried name)", "truefalsetrue[name N1, name N2]", first);
        System.out.println("phonegate: " + ok + " ok, " + bad + " bad");
    }
}
