package c;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Cluster text test (run as root through app_process by NEMESIS.sh).
 *   P check <log>          the cluster calls this tool needs are there (exit 0) or not (exit 3)
 *   P bytes                 the bytes each test text gives (no cluster call)
 *   P run <log> <dir>       start, three test screens of 15 s, end. Nothing new goes out (start, each screen, done) before a check that began after its ask
 *                           is good; while anything is up, no good check for 6 s clears the screen (exit 7: alive and operation left to the script);
 *                           <dir>/stop ends it at once (exit 4)
 *   P end <log> [phone]     the end calls only; phone: a phone projection came in, so the owner state (alive, operation) is left to it
 * Every call and its result goes into <log>, one line each.
 */
public final class P {
    private P() { }

    static final String ROAD = "예단포1로";   // the road name of the report
    static final String TURN = "우회전";          // the turn word of the report
    static final int TYPE = 0x43;                             // right turn, 90 degrees (the display type the stock code gives it)
    static final float DIST = 150f;                           // metres (scale 0)
    static final int SCREEN_MS = env("PROBE_SCREEN_MS", 15000);
    static final int GATE_MS = 20000;   // the script's check takes up to about 10 s (P answer within 8 s)
    static final int LEASE_MS = 6000;   // after the start: no good check for this long clears the screen at once

    static int env(String k, int d) { try { String v = System.getenv(k); return v == null ? d : Integer.parseInt(v); } catch (Throwable t) { return d; } }

    static FileOutputStream out;
    static int failed, endFailed;
    static boolean phone;   // a phone projection came in: the end does not set the owner state
    static Object nc;
    static Class<?> ncC, crC;

    public static void main(String[] a) {
        int rc = 1;
        try {
            String cmd = a.length > 0 ? a[0] : "";
            if (cmd.equals("bytes")) { bytes(); System.exit(0); }
            if (a.length < 2) { System.out.println("usage: P check|run|end <log> [dir]"); System.exit(2); }
            try { out = new FileOutputStream(a[1], true); } catch (Throwable t) { out = null; System.out.println("no record file (" + t + "): going on without it"); }
            if (cmd.equals("check")) rc = check() ? 0 : 3;
            else if (cmd.equals("run")) rc = run(a.length > 2 ? a[2] : null);
            else if (cmd.equals("end")) { phone = a.length > 2 && a[2].equals("phone"); rc = check() ? 0 : 3; if (rc == 0) { end(); if (endFailed > 0) rc = 6; } }
            else { log("unknown command " + cmd); rc = 2; }
        } catch (Throwable t) {
            log("stopped: " + t);
            rc = 1;
        }
        try { if (out != null) out.close(); } catch (Throwable ignored) { }
        System.exit(rc);
    }

    static void log(String s) {
        String l = System.currentTimeMillis() + " " + s;
        System.out.println(l);
        try { if (out != null) { out.write((l + "\n").getBytes("UTF-8")); out.flush(); } } catch (Throwable ignored) { }
    }

    static Method m(String name, Class<?>... types) {
        try { return ncC.getMethod(name, types); } catch (Throwable t) { return null; }
    }

    static boolean check() {
        try {
            ncC = Class.forName("com.hkmc.cluster.NavigationCluster");
            crC = Class.forName("com.hkmc.cluster.NavigationCluster$CrossroadName");
        } catch (Throwable t) {
            log("check: cluster classes missing: " + t);
            return false;
        }
        String[] need = {"responseNaviAliveStatus", "updateOperationStatus", "updateTBTInfo", "updateTPCrossroadName", "updateTPTurnListNew"};
        Method[] got = {m(need[0], boolean.class), m(need[1], int.class),
                m(need[2], int.class, int.class, float.class, float.class, int.class, int.class, int.class, int.class, int.class),
                m(need[3], crC), m(need[4], byte[].class)};
        boolean ok = true;
        for (int i = 0; i < need.length; i++) {
            log("check: " + need[i] + (got[i] != null ? " there" : " MISSING"));
            if (got[i] == null) ok = false;
        }
        try { crC.getField("name"); } catch (Throwable t) { log("check: CrossroadName.name MISSING"); ok = false; }
        if (!ok) return false;
        try {
            Constructor<?> k = ncC.getConstructor(Class.forName("android.content.Context"));
            nc = k.newInstance(new Object[] {null});
            Object svc = null;
            try { Field sf = ncC.getDeclaredField("mService"); sf.setAccessible(true); svc = sf.get(null); } catch (Throwable t) { log("check: service field not readable: " + t); }
            if (svc == null) { log("check: no cluster service"); return false; }
            log("check: cluster object made");
        } catch (Throwable t) {
            log("check: cluster object failed: " + t);
            return false;
        }
        return true;
    }

    static boolean call(String what, Method mt, Object... args) {
        try {
            mt.invoke(nc, args);
            log(what + " -> ok");
            return true;
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            log(what + " -> error " + c);
            failed++;
            return false;
        }
    }

    /** variant 1: as today; 2: ended by a NUL character (a C string's end); 3: one character more at the end, as today */
    static String text(String s, int variant) throws Exception {
        if (variant == 2) return s + "\u0000";
        if (variant == 3) return s + "X";
        return s;
    }

    static String hex(byte[] b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n && i < b.length; i++) sb.append(String.format("%02x", b[i] & 255));
        return sb.toString();
    }

    static String describe(String t) throws Exception {
        byte[] b = t.getBytes("UTF-16LE");
        String last = t.length() > 0 ? String.format("U+%04X", (int) t.charAt(t.length() - 1)) : "-";
        return "chars=" + t.length() + " bytes=" + b.length + " head=" + hex(b, 2) + " last=" + last;
    }

    static byte[] frame(String t) throws Exception {
        byte[] b = t.getBytes("UTF-16LE");
        int n = Math.min(b.length, 78);
        byte[] f = new byte[n + 5];
        f[0] = (byte) 0xF2; f[1] = 1; f[2] = (byte) TYPE; f[3] = 0;
        System.arraycopy(b, 0, f, 5, n);
        return f;
    }

    static void bytes() throws Exception {
        for (int v = 1; v <= 3; v++) {
            String r = text(ROAD, v), w = text(TURN, v);
            System.out.println("screen " + v + " name " + describe(r) + " all=" + hex(r.getBytes("UTF-16LE"), 999));
            System.out.println("screen " + v + " list " + describe(w) + " frame=" + hex(frame(w), 999));
        }
    }

    static void start() {
        call("start: responseNaviAliveStatus(true)", m("responseNaviAliveStatus", boolean.class), true);
        call("start: updateOperationStatus(1)", m("updateOperationStatus", int.class), 1);
    }

    static boolean screen(int v) throws Exception {
        log("screen " + v + " (" + (v == 1 ? "as today" : v == 2 ? "ended by a NUL character" : "one character more, as today") + ")");
        boolean ok = call("updateTBTInfo(0x43,0,0,150,0,0,0,0,0)",
                m("updateTBTInfo", int.class, int.class, float.class, float.class, int.class, int.class, int.class, int.class, int.class),
                TYPE, 0, 0f, DIST, 0, 0, 0, 0, 0);
        String r = text(ROAD, v), w = text(TURN, v);
        Object cr = crC.newInstance();
        Field f = crC.getField("name");
        f.set(cr, r);
        log("name " + describe(r));
        ok &= call("updateTPCrossroadName", m("updateTPCrossroadName", crC), cr);
        byte[] fr = frame(w);
        log("list " + describe(w) + " frame=" + fr.length + " bytes head=" + hex(fr, 7));
        ok &= call("updateTPTurnListNew", m("updateTPTurnListNew", byte[].class), (Object) fr);
        return ok;
    }

    static void end() {
        int before = failed;
        end0();
        endFailed += failed - before;
    }

    static void end0() {
        log("end");
        try {
            Object cr = crC.newInstance();
            crC.getField("name").set(cr, "");
            call("end: updateTPCrossroadName(empty)", m("updateTPCrossroadName", crC), cr);
        } catch (Throwable t) { log("end: name: " + t); }
        byte[] blank = new byte[2];
        blank[0] = (byte) 0xF2;
        call("end: updateTPTurnListNew(blank)", m("updateTPTurnListNew", byte[].class), (Object) blank);
        call("end: updateTPTurnListNew(blank)", m("updateTPTurnListNew", byte[].class), (Object) blank);
        call("end: updateTBTInfo(8,0,0,0,-1,0,0,0,-1)",
                m("updateTBTInfo", int.class, int.class, float.class, float.class, int.class, int.class, int.class, int.class, int.class),
                8, 0, 0f, 0f, -1, 0, 0, 0, -1);
        if (phone) { log("end: a phone came in: alive and operation left to it"); return; }
        // back to the built-in navigation's own state (alive, operation 1): it owns the cluster when no phone is there and does not send these again by itself
        call("end: responseNaviAliveStatus(true)", m("responseNaviAliveStatus", boolean.class), true);
        call("end: updateOperationStatus(1)", m("updateOperationStatus", int.class), 1);
    }

    static boolean stopped(String stop) {
        File f = new File(stop);
        if (!f.exists()) return false;
        phone = true;   // only an explicit "nophone" gives the whole end (empty, cut or unreadable: as with a phone)
        try { java.io.FileInputStream in = new java.io.FileInputStream(f); try { phone = in.read() != 'n'; } finally { in.close(); } } catch (Throwable t) { }
        return true;
    }

    // The handshake with the script: Java writes want with a number (whole, by rename); the script takes it (by rename), checks the stick, P, phone and guidance,
    // and only when all are good writes ok with the same number (by rename). An ok with the number of the latest ask is a check that began after that ask;
    // an ok with an older number is a good check too, but older.
    static int seq;          // the number of the latest ask
    static long askedAt;     // when it was made
    static long lastGood;    // when the last good check (any number) came back

    static void ask(String dir) throws Exception {
        seq++;
        askedAt = System.currentTimeMillis();
        File t = new File(dir + "/want.t");
        FileOutputStream o = new FileOutputStream(t);
        try { o.write((seq + "\n").getBytes("UTF-8")); } finally { o.close(); }
        if (!t.renameTo(new File(dir + "/want"))) throw new IllegalStateException("ask " + seq + " cannot be written");
    }

    /** 2 = an ok for the latest ask, 1 = an ok for an older ask, 0 = none */
    static int answer(String dir) {
        File f = new File(dir + "/ok");
        if (!f.exists()) return 0;
        int n = -1;
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            try { n = Integer.parseInt(r.readLine().trim()); } finally { r.close(); }
        } catch (Throwable t) { n = -1; }
        f.delete();
        if (n <= 0 || n > seq) return 0;
        lastGood = System.currentTimeMillis();
        return n == seq ? 2 : 1;
    }

    static final int GO = 0, STOP = 4, LATE = 7;

    /**
     * Waits until a check that began after a new ask is good (GO). Before the start nothing is on the cluster: up to GATE_MS.
     * After the start the lease holds: no good check for LEASE_MS -> LATE (the screen is cleared at once by the caller).
     */
    static int gate(String dir, String what, boolean lease) throws Exception {
        String stop = dir + "/stop";
        ask(dir);
        long t0 = System.currentTimeMillis();
        while (true) {
            if (stopped(stop)) { log("stop asked (" + what + ")"); return STOP; }
            int r = answer(dir);
            if (r == 2) { log("checked again in " + (System.currentTimeMillis() - askedAt) + " ms: stick, P, no phone, no guidance (" + what + ")"); return GO; }
            long now = System.currentTimeMillis();
            if (lease && now - lastGood > LEASE_MS) { log("no good check for " + LEASE_MS + " ms (" + what + ")"); return LATE; }
            if (!lease && now - t0 > GATE_MS) { log("no new check in time (" + what + ")"); return STOP; }
            Thread.sleep(100);
        }
    }

    /** the screen is held for SCREEN_MS while good checks keep coming (asked again after each one) */
    static int hold(String dir, int v) throws Exception {
        String stop = dir + "/stop";
        ask(dir);
        long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < SCREEN_MS) {
            if (stopped(stop)) { log("stop asked (screen " + v + ")"); return STOP; }
            if (answer(dir) == 2) { log("checked again in " + (System.currentTimeMillis() - askedAt) + " ms (screen " + v + ")"); ask(dir); }
            if (System.currentTimeMillis() - lastGood > LEASE_MS) { log("no good check for " + LEASE_MS + " ms (screen " + v + ")"); return LATE; }
            Thread.sleep(100);
        }
        return GO;
    }

    /** how the run ends after a stop (4: the stop file said whether a phone came in) or a late check (7: the screen only; the script decides the rest) */
    static int out(int why) {
        if (why == LATE) {
            phone = true;   // the screen goes now; alive and operation wait for the script, which knows whether a phone came in
            log("cleared now; alive and operation left to the script");
            end();
            return LATE;
        }
        end();
        return endFailed > 0 ? 6 : STOP;
    }

    static int run(String dir) throws Exception {
        if (dir == null) { log("no folder given"); return 2; }
        if (!check()) return 3;
        if (gate(dir, "before the start", false) != GO) { log("nothing sent"); return 4; }
        start();
        int g;
        for (int v = 1; v <= 3; v++) {
            if ((g = gate(dir, "before screen " + v, true)) != GO) return out(g);
            screen(v);
            if ((g = hold(dir, v)) != GO) return out(g);
        }
        if ((g = gate(dir, "after screen 3", true)) != GO) return out(g);
        end();
        if (endFailed > 0) { log("done, an end call failed"); return 6; }
        if (failed > 0) { log("done, " + failed + " call(s) failed"); return 5; }
        log("done");
        return 0;
    }
}
