package com.jmk.hud;

import java.util.LinkedHashMap;
import java.util.concurrent.Semaphore;

/**
 * HUD 0.7.1 (opt-in hud_v040facts): the CarPlay maneuver facts on the real field names of two DiPO builds.
 * The stock route guidance objects are made the shape of each build (field names and types as baksmali shows them; the jmk* accessors as h41_wire adds
 * them and the porter renames them for that build). Leafia's facts is the test stand-in that reads by the base build's names through field(o, name) with
 * CpFields.get at its head (test/turnsout/stub). Real: CpFields, TurnsOut, Turns, Evt.
 *   V040 shape, switch off (today): u.Am is a Semaphore -> facts null -> far = the number as it came (rule none), no EVT cp-turn.
 *   V040 shape, switch on: facts through the accessors -> type 9 at 45 degrees -> rule near-angle, EVT cp-turn type=9 angle=45.
 *   V039 shape, off and on: the same facts, far, rule and lines (the accessors read the same fields as the names).
 * run-jvm.sh: V040FactsTest:v040facts:turnsout/stub
 */
public final class V040FactsTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    // ---- the V039 shape (the build the pack is made on): the names Leafia reads are these fields
    static final class U39 {
        private LinkedHashMap<Object, Object> Am = new LinkedHashMap<Object, Object>();
        public static LinkedHashMap<Object, Object> jmkAm(U39 u) { return u.Am; }
    }

    static final class C39 {
        private int aR, aS, ba, be;
        private String bb;
        private int[] bd;
        public static int[] jmkBd(C39 c) { return c.bd; }
        public static int jmkAr(C39 c) { return c.aR; }
        public static int jmkBa(C39 c) { return c.ba; }
    }

    static final class V39 {
        private int DM, DO, DQ, DR, DS, DU, DV;
        private String DN, DP;
        private int[] DT;
        public static int[] jmkFields(V39 v) { return new int[] { v.DM, v.DR, v.DS, v.DU, v.DV }; }
    }

    // ---- the V040 shape: the same data in renamed fields; the old names are other fields (Am a Semaphore, bd an int, aR an int[], DM none, DS a String)
    static final class U40 {
        private Semaphore Am = new Semaphore(1);
        private LinkedHashMap<Object, Object> Ap = new LinkedHashMap<Object, Object>();
        public static LinkedHashMap<Object, Object> jmkAm(U40 u) { return u.Ap; }
    }

    static final class C40 {
        private int[] aR = { 7 };
        private int aS, ba, bb, bd;
        private int[] be;
        public static int[] jmkBd(C40 c) { return c.be; }
        public static int jmkAr(C40 c) { return c.aS; }
        public static int jmkBa(C40 c) { return c.bb; }
    }

    static final class V40 {
        private int DN, DP, DR, DT, DU, DV, DX, DY;
        private String DO, DQ, DS = "x";
        private int[] DW;
        public static int[] jmkFields(V40 v) { return new int[] { v.DP, v.DU, v.DV, v.DX, v.DY }; }
    }

    static final Integer ID = Integer.valueOf(1);
    static final int TYPE = 9, SIDE = 0, JUNCTION = 0, EXIT = 45, STATE = 1, INDEX = 4;
    /** the number the build's projection gave (Leafia's): what the far picture stays without facts */
    static final int LEAFIA = 8;

    static Object[] v039() {
        U39 u = new U39();
        C39 c = new C39();
        V39 v = new V39();
        v.DM = TYPE; v.DR = SIDE; v.DS = JUNCTION; v.DU = EXIT;
        c.bd = new int[] { INDEX, INDEX + 1 };
        c.aR = STATE;
        c.ba = 300;
        LinkedHashMap<Object, Object> byIndex = new LinkedHashMap<Object, Object>();
        byIndex.put(Integer.valueOf(INDEX), v);
        u.Am.put(ID, byIndex);
        return new Object[] { u, c };
    }

    static Object[] v040() {
        U40 u = new U40();
        C40 c = new C40();
        V40 v = new V40();
        v.DP = TYPE; v.DU = SIDE; v.DV = JUNCTION; v.DX = EXIT;
        v.DR = 99; v.DT = 77;   // other fields where the old names were (on V040 DR / DU are other data)
        c.be = new int[] { INDEX, INDEX + 1 };
        c.bd = 3;
        c.aS = STATE;
        c.bb = 300;
        c.ba = 12;
        LinkedHashMap<Object, Object> byIndex = new LinkedHashMap<Object, Object>();
        byIndex.put(Integer.valueOf(INDEX), v);
        u.Ap.put(ID, byIndex);
        return new Object[] { u, c };
    }

    static void sw(String v) {
        if (v == null) android.os.SystemProperties.VALUES.remove(CpFields.P_ON); else android.os.SystemProperties.VALUES.put(CpFields.P_ON, v);
        CpFields.reset();
    }

    static void evtReset() throws Exception {
        java.lang.reflect.Field t = Evt.class.getDeclaredField("turnType");
        t.setAccessible(true);
        t.setInt(null, -1);
    }

    static int count(String sub) {
        int n = 0;
        for (String s : android.util.Log.LINES) if (s.contains(sub)) n++;
        return n;
    }

    /** one CarPlay update as u.a makes it: the far picture (cpFar), then the frame record (cpSent); returns {far, rule line, EVT cp-turn lines} */
    static String[] update(Object[] uc) throws Exception {
        evtReset();
        com.leafia.kr.LeafiaCpStandard.FACTS = null;
        int before = count("EVT cp-turn ");
        int far = TurnsOut.cpFar(uc[0], ID, uc[1], 0, LEAFIA);
        TurnsOut.cpSent(far, far, 0f);
        String turn = null;
        java.util.List<String> l = android.util.Log.LINES;
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).contains("Turn: cp type")) { turn = l.get(i); break; }
        String evt = null;
        for (int i = l.size() - 1; i >= 0 && count("EVT cp-turn ") > before; i--) if (l.get(i).contains("EVT cp-turn ")) { evt = l.get(i); break; }
        return new String[] { String.valueOf(far), turn, evt == null ? "none" : evt.replaceAll(" seq=.*", "").replaceAll("^.*(EVT )", "$1") };
    }

    public static void main(String[] a) throws Exception {
        Class.forName("com.jmk.hud.Evt");   // compiled with the test (TurnsOut finds it by name)
        int far45 = Turns.angleFar(45);

        // V040, the switch absent / 0 / another value: today's behaviour
        for (String v : new String[] { null, "0", "2", "on" }) {
            sw(v);
            String[] r = update(v040());
            eq("V040 off (" + v + "): far = the number as it came", LEAFIA, r[0]);
            eq("V040 off (" + v + "): rule none, facts unknown", true, r[1] != null && r[1].contains("type ?") && r[1].contains("(none)"));
            eq("V040 off (" + v + "): no EVT cp-turn", "none", r[2]);
        }
        eq("V040 off: no 'through the stock accessors' line", 0, count("through the stock accessors"));

        // V040, on
        for (String v : new String[] { "1", "true" }) {
            sw(v);
            String[] r = update(v040());
            eq("V040 on (" + v + "): far = the near-angle picture of 45 degrees", far45, r[0]);
            eq("V040 on (" + v + "): rule near-angle with the facts", true, r[1] != null && r[1].contains("type 9 side 0 junction 0 exit 45") && r[1].contains("(near-angle)"));
            eq("V040 on (" + v + "): EVT cp-turn", "EVT cp-turn type=9 angle=45", r[2]);
        }
        eq("V040 on: one 'through the stock accessors' line per process state", true, count("Turn: cp facts through the stock accessors (hud_v040facts)") >= 1);

        // V039: off and on give the same far, rule and lines
        String[][] r39 = new String[2][];
        for (int i = 0; i < 2; i++) {
            sw(i == 0 ? null : "1");
            r39[i] = update(v039());
            eq("V039 " + (i == 0 ? "off" : "on") + ": far = the near-angle picture", far45, r39[i][0]);
            eq("V039 " + (i == 0 ? "off" : "on") + ": rule near-angle", true, r39[i][1] != null && r39[i][1].contains("type 9 side 0 junction 0 exit 45") && r39[i][1].contains("(near-angle)"));
            eq("V039 " + (i == 0 ? "off" : "on") + ": EVT cp-turn", "EVT cp-turn type=9 angle=45", r39[i][2]);
        }
        eq("V039: the Turn line is the same with the switch off and on", r39[0][1], r39[1][1]);

        // the V040 shape read by the old names really is wrong (what the switch repairs): Am is no map, bd no list, DM no field
        sw(null);
        Object[] uc = v040();
        eq("V040: the old name Am is a Semaphore", true, readByName(uc[0], "Am") instanceof Semaphore);
        eq("V040: the old name bd is an int", true, readByName(uc[1], "bd") instanceof Integer);
        boolean noDM;
        try { readByName(((LinkedHashMap<?, ?>) ((U40) uc[0]).Ap.get(ID)).get(Integer.valueOf(INDEX)), "DM"); noDM = false; } catch (NoSuchFieldException e) { noDM = true; }
        eq("V040: there is no field DM", true, noDM);

        sw(null);
        if (bad == 0) System.out.println("v040facts: " + ok + " ok, 0 bad");
        else System.out.println("v040facts: " + bad + " FAILED, " + ok + " ok");
    }

    static Object readByName(Object o, String name) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }
}
