package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.17 (AGPL-3.0, as this package; JMK's own code). The values some of this add-on's rules work with are not kept in this source: the local JMK service
 * (Wireless AutoPlay) hands them over as six system properties, and this class reads them.
 *
 * Reading: slot a when an Android Auto connection is set up (AaConn.connect), slots l r s w x when a guidance starts (Trig.update, the first update of a guidance); a slot read before
 * that (a rule asked early) is read then. Each slot is read once and kept; no rule reads a property itself while it works. A slot that is empty, longer than the system allows, not
 * of format 1, with the wrong number of fields, with a field that is not a plain number or whose numbers do not make sense together (a size of nothing, a minimum above its maximum, ...)
 * is "not there": the rule it feeds does not run (the stock behaviour). No default value is kept here. Per slot and read one counting line
 * "EVT vals slot=<name> got=<0|1>" is written (numbers only, counted per day by the settings service).
 *
 * The slots, in the order of the property names persist.gen5w.hv.&lt;a l r s w x&gt;, all "fmt;field;field...":
 *   a  the Android Auto connection settings (AaConn)             l  the lane rules (LaneStale, Trig.holdFar)        r  the passed-maneuver rule (Release)
 *   s  the near-window ranges (SpeedWindow)                        w  the word tables (Word)                           x  the words (Word), UTF-16 hexadecimal
 * Every call is inside try / catch Throwable: a failure here is "not there".
 */
public final class Vals {
    private static final String TAG = "JMKHUD";
    static final String[] NAMES = { "persist.gen5w.hv.a", "persist.gen5w.hv.l", "persist.gen5w.hv.r", "persist.gen5w.hv.s", "persist.gen5w.hv.w", "persist.gen5w.hv.x" };
    /** the format this reader knows; the longest value a property can hold */
    static final int FMT = 1, MAX_VALUE = 91;

    /** a test puts its own reader of the properties here */
    interface Prop {
        String get(String key);
    }

    static volatile Prop prop;
    static StringBuilder sink;

    /** slot a: the connection settings (0 in a "use" field = leave as it is) */
    static final class A {
        int width, stockDpi, dpi, mode, ch0, ch1, floor, frames;
    }

    /** slot l: the lane rules; lead is the optional eighth field (the wait when it is not there) */
    static final class L {
        int wait, farCur, farIdx, lead;
        boolean stale, far, hold;
    }

    /** slot r: the passed-maneuver rule */
    static final class R {
        boolean on;
        int near, margin, maxDt;
    }

    /** slot s: the ranges of the near window and the defaults of the settings */
    static final class S {
        int fixed, min, max, step, lowKmh, lowM, highKmh, highM, maxKmh, kmhStep;
    }

    /** slots w and x together: the angle, the tables and the four words */
    static final class W {
        int angle, max;
        int[] cpType, cpCode, aaEvent, aaCode;
        String[] words;
    }

    private static volatile A a;
    private static volatile L l;
    private static volatile R r;
    private static volatile S s;
    private static volatile W w;
    private static boolean aDone, gDone;
    private static final Object LOCK = new Object();

    private Vals() { }

    // ------------------------------------------------------------------------------------------------ the readers
    /** an Android Auto connection is set up: slot a */
    public static void connect() {
        try {
            synchronized (LOCK) {
                readA();
            }
        } catch (Throwable t) {
            // not there
        }
    }

    /** a guidance starts: slots l r s w x */
    public static void guidance() {
        try {
            synchronized (LOCK) {
                readG();
            }
        } catch (Throwable t) {
            // not there
        }
    }

    static A a() {
        try {
            synchronized (LOCK) {
                if (!aDone) readA();
                return a;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    static L l() {
        ensure();
        return l;
    }

    static R r() {
        ensure();
        return r;
    }

    static S s() {
        ensure();
        return s;
    }

    static W w() {
        ensure();
        return w;
    }

    private static void ensure() {
        try {
            synchronized (LOCK) {
                if (!gDone) readG();
            }
        } catch (Throwable t) {
            // not there
        }
    }

    private static void readA() {
        aDone = true;
        String v = read(0);
        a = parseA(v);
        count("a", a != null);
    }

    private static void readG() {
        gDone = true;
        l = parseL(read(1));
        count("l", l != null);
        r = parseR(read(2));
        count("r", r != null);
        s = parseS(read(3));
        count("s", s != null);
        parseWx(read(4), read(5));
    }

    private static String read(int i) {
        String v;
        Prop p = prop;
        if (p != null) {
            v = p.get(NAMES[i]);
        } else {
            try {
                Method g = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                v = (String) g.invoke(null, NAMES[i], "");
            } catch (Throwable t) {
                v = "";
            }
        }
        return v == null || v.length() > MAX_VALUE ? "" : v;
    }

    private static void count(String slot, boolean got) {
        try {
            String s = "EVT vals slot=" + slot + " got=" + (got ? 1 : 0) + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid();
            if (sink != null) sink.append(s).append('\n'); else Log.i(TAG, s);
        } catch (Throwable t) {
            // never worth a failure
        }
    }

    // ------------------------------------------------------------------------------------------------ the shapes
    /** the fields of a slot of format 1 with n fields (or n..n+extra); null when it is not one */
    private static String[] fields(String v, int n, int extra) {
        if (v == null || v.length() == 0) return null;
        String[] f = v.split(";", -1);
        if (f.length < n || f.length > n + extra) return null;
        if (!"1".equals(f[0]) || FMT != 1) return null;
        return f;
    }

    /** a plain number of up to six digits, else -1 */
    static int num(String s) {
        if (s == null || s.length() == 0 || s.length() > 6) return -1;
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return -1;
            v = v * 10 + (c - '0');
        }
        return v;
    }

    private static int[] nums(String[] f, int from, int to) {
        int[] n = new int[to - from];
        for (int i = from; i < to; i++) {
            n[i - from] = num(f[i]);
            if (n[i - from] < 0) return null;
        }
        return n;
    }

    static A parseA(String v) {
        try {
            String[] f = fields(v, 8, 0);
            if (f == null) return null;
            String[] ch = f[5].split(",", -1);
            if (ch.length != 2) return null;
            int w = num(f[1]), sd = num(f[2]), d = num(f[3]), m = num(f[4]), c0 = num(ch[0]), c1 = num(ch[1]), fl = num(f[6]), fr = num(f[7]);
            if (w <= 0 || sd <= 0 || d < 0 || m < 0 || c0 < 0 || c1 < 0 || fl <= 0 || fr < 0) return null;
            if (d > sd || (fr > 0 && fr < fl)) return null;
            A x = new A();
            x.width = w;
            x.stockDpi = sd;
            x.dpi = d;
            x.mode = m;
            x.ch0 = c0;
            x.ch1 = c1;
            x.floor = fl;
            x.frames = fr;
            return x;
        } catch (Throwable t) {
            return null;
        }
    }

    static L parseL(String v) {
        try {
            String[] f = fields(v, 7, 1);
            if (f == null) return null;
            int[] n = nums(f, 1, f.length);
            if (n == null) return null;
            if (n[1] > 1 || n[2] > 1 || n[5] > 1) return null;
            L x = new L();
            x.wait = n[0];
            x.stale = n[1] == 1;
            x.far = n[2] == 1;
            x.farCur = n[3];
            x.farIdx = n[4];
            x.hold = n[5] == 1;
            x.lead = f.length > 7 ? n[6] : n[0];
            return x;
        } catch (Throwable t) {
            return null;
        }
    }

    static R parseR(String v) {
        try {
            String[] f = fields(v, 5, 0);
            if (f == null) return null;
            int[] n = nums(f, 1, 5);
            if (n == null || n[0] > 1 || n[3] <= 0) return null;
            R x = new R();
            x.on = n[0] == 1;
            x.near = n[1];
            x.margin = n[2];
            x.maxDt = n[3];
            return x;
        } catch (Throwable t) {
            return null;
        }
    }

    static S parseS(String v) {
        try {
            String[] f = fields(v, 11, 0);
            if (f == null) return null;
            int[] n = nums(f, 1, 11);
            if (n == null) return null;
            S x = new S();
            x.fixed = n[0];
            x.min = n[1];
            x.max = n[2];
            x.step = n[3];
            x.lowKmh = n[4];
            x.lowM = n[5];
            x.highKmh = n[6];
            x.highM = n[7];
            x.maxKmh = n[8];
            x.kmhStep = n[9];
            if (x.step <= 0 || x.kmhStep <= 0 || x.min > x.max || x.maxKmh <= 0) return null;
            if (x.fixed < x.min || x.fixed > x.max || x.lowM < x.min || x.lowM > x.max || x.highM < x.min || x.highM > x.max) return null;
            if (x.lowKmh > x.maxKmh || x.highKmh > x.maxKmh) return null;
            return x;
        } catch (Throwable t) {
            return null;
        }
    }

    /** "type:code,type:code" -> {types, codes} with every code in 0..limit; null when it is not that */
    private static int[][] pairs(String s, int limit) {
        if (s == null || s.length() == 0) return null;
        String[] p = s.split(",", -1);
        int[] t = new int[p.length], c = new int[p.length];
        for (int i = 0; i < p.length; i++) {
            String[] q = p[i].split(":", -1);
            if (q.length != 2) return null;
            t[i] = num(q[0]);
            c[i] = num(q[1]);
            if (t[i] < 0 || c[i] < 0 || c[i] > limit) return null;
        }
        return new int[][] { t, c };
    }

    /** four hexadecimal UTF-16 words; null when it is not that */
    private static String[] words(String[] f) {
        String[] out = new String[4];
        for (int i = 0; i < 4; i++) {
            String h = f[i + 1];
            if (h.length() < 4 || h.length() % 4 != 0) return null;
            StringBuilder b = new StringBuilder();
            for (int k = 0; k < h.length(); k += 4) {
                int c = 0;
                for (int j = 0; j < 4; j++) {
                    int d = Character.digit(h.charAt(k + j), 16);
                    if (d < 0 || Character.isUpperCase(h.charAt(k + j))) return null;
                    c = c * 16 + d;
                }
                b.append((char) c);
            }
            out[i] = b.toString();
        }
        return out;
    }

    /** slots w and x: the word feature needs both; counted per slot */
    private static void parseWx(String wv, String xv) {
        W x = null;
        boolean gw = false, gx = false;
        try {
            String[] f = fields(wv, 5, 0);
            int[][] cp = null, aa = null;
            int angle = -1, max = -1;
            if (f != null) {
                angle = num(f[1]);
                max = num(f[4]);
                cp = pairs(f[2], 5);
                aa = pairs(f[3], 1);
            }
            gw = f != null && angle >= 0 && max > 0 && cp != null && aa != null;
            String[] g = fields(xv, 5, 0);
            String[] wd = g == null ? null : words(g);
            gx = wd != null;
            if (gw && gx) {
                x = new W();
                x.angle = angle;
                x.max = max;
                x.cpType = cp[0];
                x.cpCode = cp[1];
                x.aaEvent = aa[0];
                x.aaCode = aa[1];
                x.words = wd;
            }
        } catch (Throwable t) {
            x = null;
        }
        w = x;
        count("w", gw);
        count("x", gx);
    }

    // ------------------------------------------------------------------------------------------------ tests
    /** tests: the six strings as the properties hold them (a null or empty one is "not there"): every later read gets them too */
    static void set(String av, String lv, String rv, String sv, String wv, String xv) {
        final String[] v = { av, lv, rv, sv, wv, xv };
        synchronized (LOCK) {
            prop = new Prop() {
                public String get(String key) {
                    for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(key)) return v[i] == null ? "" : v[i];
                    return "";
                }
            };
            readA();
            readG();
        }
    }

    /** tests: forget everything (the next read reads again) */
    static void forget() {
        synchronized (LOCK) {
            a = null;
            l = null;
            r = null;
            s = null;
            w = null;
            aDone = false;
            gDone = false;
        }
    }
}
