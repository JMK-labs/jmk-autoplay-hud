import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * jmk-autoplay-hud 0.6.5 test (never in a package): on the API 19 emulator, against a REAL HKMC_GPM build made by src/tbt/c52.sh, Leafia's Snapshot.primaryIndex() goes through
 * Out.aaPrimary on its three return paths (not fresh, a turn found in the loop, the end) and gives Out's answer. Reflection only (Leafia's constructors are private).
 * test/primary/run-primary.sh runs it. Prints "primary: N ok, M bad".
 */
public final class PrimaryRun {
    static int ok, bad;
    static Class<?> snapC, stepC, manC, outC;

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    static Object step(int type) throws Exception {
        Constructor<?> mc = manC.getDeclaredConstructor(int.class, int.class, int.class, boolean.class, boolean.class, boolean.class);
        mc.setAccessible(true);
        Object man = mc.newInstance(type, 0, 0, true, false, false);
        Constructor<?> sc = stepC.getDeclaredConstructor(manC, String.class, List.class, List.class);
        sc.setAccessible(true);
        return sc.newInstance(man, "", new ArrayList<Object>(), new ArrayList<Object>());
    }

    static Object snap(boolean fresh, int... types) throws Exception {
        Class<?> u = Class.forName("sun.misc.Unsafe");
        Field f = u.getDeclaredField("THE_ONE");
        f.setAccessible(true);
        Object unsafe = f.get(null);
        Object s = u.getMethod("allocateInstance", Class.class).invoke(unsafe, snapC);
        List<Object> l = new ArrayList<Object>();
        for (int t : types) l.add(step(t));
        set(s, "fresh", fresh);
        set(s, "steps", l);
        set(s, "currentDistance", 480);
        return s;
    }

    static void set(Object o, String name, Object v) throws Exception {
        Field f = snapC.getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, v);
    }

    static int primary(Object s) throws Exception {
        return (Integer) snapC.getMethod("primaryIndex").invoke(s);
    }

    static int orig(Object s) throws Exception {
        Method m = snapC.getMethod("jmkPrimary0");
        return (Integer) m.invoke(s);
    }

    public static void main(String[] a) throws Exception {
        snapC = Class.forName("com.leafia.kr.LeafiaNav$Snapshot");
        stepC = Class.forName("com.leafia.kr.LeafiaNav$Step");
        manC = Class.forName("com.leafia.kr.LeafiaNav$Maneuver");
        outC = Class.forName("com.jmk.hud.Out");
        Field sink = outC.getDeclaredField("sink");
        sink.setAccessible(true);
        StringBuilder b = new StringBuilder();
        sink.set(null, b);
        // a bare dalvikvm has no framework natives (SystemClock, Process.myPid): the test clock; the lines may fail to be written, which must never change an answer
        Field clock = Class.forName("com.jmk.hud.Trig").getDeclaredField("clock");
        clock.setAccessible(true);
        clock.set(null, 1000L);
        Field lastOrig = outC.getDeclaredField("lastOrig");
        lastOrig.setAccessible(true);

        Method seenTurn = outC.getMethod("aaSeenTurn", int.class, int.class, int.class, int.class);
        Object s = snap(true, 2, 4);
        eq("[2,4]: Leafia's own (jmkPrimary0, the loop's return)", 1, orig(s));
        eq("[2,4] with no legacy event: Leafia's 1", 1, primary(s));
        seenTurn.invoke(null, 1, 4, 0, 0);
        eq("[2,4] + the next turn's event 4: Leafia's 1 (no match)", 1, primary(s));
        seenTurn.invoke(null, 1, 2, 0, 0);
        eq("[2,4] + the name change event 2: primaryIndex = Out's 0", 0, primary(s));
        s = snap(true, 2);
        eq("[2]: Leafia's own (the end's return)", -1, orig(s));
        eq("[2]: primaryIndex = Out's answer", 0, primary(s));
        s = snap(false, 2, 4);
        eq("not fresh: Leafia's own (the first return)", -1, orig(s));
        lastOrig.set(null, 99);
        eq("not fresh: primaryIndex stays -1", -1, primary(s));
        eq("the not-fresh path went through Out (its last Leafia answer is this one)", -1, lastOrig.get(null));
        s = snap(true, 4);
        eq("[4]: 0 as before", 0, primary(s));
        s = snap(true, 36, 4);
        seenTurn.invoke(null, 1, 14, 0, 0);
        eq("[36,4] + event 14: 0 (on by default)", 0, primary(s));
        s = snap(true, 0, 4);
        eq("[0,4]: Leafia's 1", 1, primary(s));
        String t = b.toString();
        Method seen = outC.getMethod("aaSeenDist", int.class, int.class, int.class);
        Field sD = outC.getDeclaredField("sD");
        sD.setAccessible(true);
        int d0 = (Integer) sD.get(null);
        seen.invoke(null, 480, 500, 1);
        eq("aaSeenDist links, runs and counts", d0 + 1, sD.get(null));
        System.out.println(t.trim());
        System.out.println("primary: " + ok + " ok, " + bad + " bad");
    }
}
