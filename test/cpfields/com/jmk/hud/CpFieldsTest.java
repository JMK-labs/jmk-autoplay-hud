package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** CpFields (HUD 0.7.1, opt-in hud_v040facts): the base build's field names answered through the stock accessors; off = null for every name (the stock reflection). */
public class CpFieldsTest {
    static int ok, bad;

    static void eq(String what, Object want, Object got) {
        boolean same = want == null ? got == null : want.equals(got);
        if (same) ok++; else { bad++; System.out.println("FAIL " + what + ": want " + want + " got " + got); }
    }

    /** the route guidance list owner: its map by id (the base build's "Am"), through the pack's accessor */
    public static class U {
        public final LinkedHashMap<Integer, Object> renamed = new LinkedHashMap<Integer, Object>();
        public static LinkedHashMap<Integer, Object> jmkAm(U u) { return u.renamed; }
    }

    /** the route guidance: index list ("bd"), state ("aR"), distance ("ba") */
    public static class C {
        int[] list = { 3 };
        int state = 1, dist = 420;
        public static int[] jmkBd(C c) { return c.list; }
        public static int jmkAr(C c) { return c.state; }
        public static int jmkBa(C c) { return c.dist; }
    }

    /** a maneuver: {type, side, junction, exit, lanes} ("DM", "DR", "DS", "DU", "DV") */
    public static class V {
        public static int[] jmkFields(V v) { return new int[] { 2, 1, 0, -90, 0 }; }
    }

    /** a class the pack did not give an accessor */
    public static class Bare {
    }

    /** an accessor that fails */
    public static class Broken {
        public static int jmkBa(Broken b) { throw new IllegalStateException("x"); }
    }

    static final Map<String, String> P = new HashMap<String, String>();

    public static void main(String[] a) {
        CpFields.props = new CpFields.PropSource() {
            public String get(String k) { String v = P.get(k); return v == null ? "" : v; }
        };
        U u = new U();
        C c = new C();
        V v = new V();
        String[] names = { "Am", "bd", "aR", "ba", "DM", "DR", "DS", "DU" };
        Object[] objs = { u, c, c, c, v, v, v, v };
        // off: absent, 0, other words -> null for every name (LeafiaCpStandard's own reflection goes on, as before)
        for (String val : new String[] { null, "", "0", "2", "yes", "on" }) {
            CpFields.reset();
            if (val == null) P.remove(CpFields.P_ON); else P.put(CpFields.P_ON, val);
            for (int i = 0; i < names.length; i++) eq("off (" + val + "): " + names[i] + " not answered", null, CpFields.get(objs[i], names[i]));
        }
        eq("off: no line", 0, Log.LINES.size());
        // on
        CpFields.reset();
        P.put(CpFields.P_ON, "1");
        eq("on: Am -> the map by id (the accessor's field)", true, CpFields.get(u, "Am") == u.renamed);
        eq("on: bd -> the index list", true, CpFields.get(c, "bd") == c.list);
        eq("on: aR -> the state, boxed", Integer.valueOf(1), CpFields.get(c, "aR"));
        eq("on: ba -> the distance, boxed", Integer.valueOf(420), CpFields.get(c, "ba"));
        eq("on: DM -> type", Integer.valueOf(2), CpFields.get(v, "DM"));
        eq("on: DR -> side", Integer.valueOf(1), CpFields.get(v, "DR"));
        eq("on: DS -> junction", Integer.valueOf(0), CpFields.get(v, "DS"));
        eq("on: DU -> exit angle", Integer.valueOf(-90), CpFields.get(v, "DU"));
        eq("on: one line that says the accessors are used", 1, count("Turn: cp facts through the stock accessors (hud_v040facts)"));
        eq("on: a name it does not know -> null", null, CpFields.get(v, "DV"));
        eq("on: another name -> null", null, CpFields.get(c, "mClusterService"));
        eq("on: null object -> null", null, CpFields.get(null, "Am"));
        eq("on: null name -> null", null, CpFields.get(c, null));
        eq("on: a name asked on the wrong class (no such accessor) -> null", null, CpFields.get(c, "Am"));
        eq("on: no accessor -> null", null, CpFields.get(new Bare(), "ba"));
        CpFields.get(new Bare(), "ba");
        eq("on: one missing line per accessor and class", 1, count("cp facts accessor missing: jmkBa"));
        eq("on: an accessor that throws -> null", null, CpFields.get(new Broken(), "ba"));
        eq("on: 'true' is on too", true, onWith("true"));
        // the switch is read at most every 3 s
        CpFields.reset();
        P.put(CpFields.P_ON, "1");
        SystemClock.now = 50000L;
        eq("cache: on", Integer.valueOf(420), CpFields.get(c, "ba"));
        P.put(CpFields.P_ON, "0");
        SystemClock.now = 52999L;
        eq("cache: still on before 3 s", Integer.valueOf(420), CpFields.get(c, "ba"));
        SystemClock.now = 53000L;
        eq("cache: off at 3 s", null, CpFields.get(c, "ba"));
        eq("the property name <= 31 bytes", true, CpFields.P_ON.length() <= 31);
        System.out.println("cpfields: " + ok + " ok, " + bad + " bad");
    }

    static boolean onWith(String v) {
        CpFields.reset();
        P.put(CpFields.P_ON, v);
        return CpFields.get(new C(), "ba") != null;
    }

    static int count(String s) {
        int n = 0;
        for (String l : Log.LINES) if (l.contains(s)) n++;
        return n;
    }
}
