package com.jmk.hud;

import com.leafia.kr.LeafiaCpStandard;
import java.util.HashMap;
import java.util.Map;

/**
 * audit D-01: CpNavBridge reads LeafiaCpStandard.ANGLE (a WeakHashMap: its get() drops dead keys, so it changes the map) under that class's own lock, as every other reader does, and the
 * answer is the same as before. Another thread that has the lock is waited for, and nothing is held while it is waited for.
 */
public final class CpNavLockTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    public static final class Man {
        final int[] f;
        Man(int... f) { this.f = f; }
        public static int[] jmkFields(Man m) { return m.f; }
    }

    public static final class U {
        final Map<Object, Object> am = new HashMap<Object, Object>();
        public static Map<Object, Object> jmkAm(U u) { return u.am; }
    }

    public static final class C {
        public static int[] jmkBd(C c) { return new int[] { 0 }; }
        public static int jmkAr(C c) { return 1; }
    }

    static int presence(Object u, Object c) throws Exception {
        java.lang.reflect.Method m = CpNavBridge.class.getDeclaredMethod("extractFacts", Object.class, Object.class, Object.class);
        m.setAccessible(true);
        CpTurn.Facts f = (CpTurn.Facts) m.invoke(null, u, Integer.valueOf(7), c);
        return f == null ? -99 : f.anglePresence;
    }

    public static void main(String[] a) throws Exception {
        final U u = new U();
        final C c = new C();
        Map<Object, Object> byIndex = new HashMap<Object, Object>();
        u.am.put(Integer.valueOf(7), byIndex);
        Man with = new Man(6, 0, 1, 90, 0), without = new Man(6, 0, 1, 0, 0), other = new Man(6, 0, 1, 45, 0);
        LeafiaCpStandard.put(with, 90);
        LeafiaCpStandard.put(other, 46);
        byIndex.put(Integer.valueOf(0), with);
        eq("an angle that came", CpTurn.ANGLE_PRESENT, presence(u, c));
        byIndex.put(Integer.valueOf(0), without);
        eq("none came", CpTurn.ANGLE_MISSING, presence(u, c));
        byIndex.put(Integer.valueOf(0), other);
        eq("another value than the maneuver's", CpTurn.ANGLE_ERROR, presence(u, c));
        eq("every read held the lock", "3 0", LeafiaCpStandard.locked + " " + LeafiaCpStandard.open);
        final int[] got = { -98 };
        Thread t = new Thread() { public void run() { try { got[0] = presence(u, c); } catch (Exception e) { got[0] = -97; } } };
        synchronized (LeafiaCpStandard.class) {
            t.start();
            t.join(300);
            eq("a writer has the lock: the reader waits", -98, got[0]);
            eq("already inside the lock (cpNear runs in LeafiaCpStandard.format): no wait", CpTurn.ANGLE_ERROR, presence(u, c));
        }
        t.join(5000);
        eq("then it reads", CpTurn.ANGLE_ERROR, got[0]);
        System.out.println("CpNavLockTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}
