package com.jmk.hud;

import java.util.HashMap;

import android.util.Log;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */








public final class TextLog {
    private static final String TAG = "JMKHUD";
    private static final HashMap<String, String> LAST = new HashMap<String, String>();

    static final long PAIR_MS = 3000L;

    static final int FRAME_CAP = 78;

    static final int MAX_LINES = 400;


    interface Clock {
        long now();
    }

    static volatile Clock clock;
    private static String cross;
    private static long crossAt;
    private static boolean crossUsed;
    private static String lastCmp;
    private static int lines;

    private TextLog() { }

    public static void turn(String s) { one("turn", s, -1); }

    public static void dest(String s) { one("dest", s, -1); }

    public static void cross(String s) {
        one("cross", s, -1);
        pair(true, s, -1);
    }


    public static void hud(String s, int bytes16) {
        one("hud", s, bytes16);
        pair(false, s, bytes16);
    }

    private static long now() {
        Clock c = clock;
        return c != null ? c.now() : System.currentTimeMillis();
    }

    private static void one(String site, String s, int bytes16) {
        try {
            int chars = s == null ? -1 : s.length();
            int u8 = s == null ? -1 : s.getBytes("UTF-8").length;
            int u16 = bytes16 >= 0 ? bytes16 : (s == null ? -1 : 2 * chars);
            String now = chars + " " + u16 + " " + u8;
            synchronized (LAST) {
                if (now.equals(LAST.get(site))) return;
                LAST.put(site, now);
            }
            Log.i(TAG, "Text: " + site + " chars=" + chars + " utf16=" + u16 + " utf8=" + u8);
        } catch (Throwable t) {

        }
    }







    private static void pair(boolean isCross, String s, int bytes16) {
        try {
            if (s == null) return;
            String c, h;
            int b16;
            synchronized (LAST) {
                long t = now();
                if (isCross) {
                    cross = s;
                    crossAt = t;
                    crossUsed = false;
                    return;
                }
                if (cross == null || crossUsed) return;
                crossUsed = true;
                long gap = t - crossAt;
                if (gap < 0 || gap > PAIR_MS) return;
                c = cross;
                h = s;
                b16 = bytes16;
            }
            compare(c, h, b16);
        } catch (Throwable t) {

        }
    }


    static char kind(String s, int i) {
        char ch = s.charAt(i);
        if (ch == 0xFFFD || ch < 0x20 || (ch >= 0x7F && ch < 0xA0)) return 'R';
        if (Character.isHighSurrogate(ch)) return i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1)) ? 'X' : 'R';
        if (Character.isLowSurrogate(ch)) return i > 0 && Character.isHighSurrogate(s.charAt(i - 1)) ? 'X' : 'R';
        if (ch >= 0xAC00 && ch <= 0xD7A3) return 'H';
        if ((ch >= 0x1100 && ch <= 0x11FF) || (ch >= 0x3130 && ch <= 0x318F)) return 'J';
        if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) return 'L';
        if (ch >= '0' && ch <= '9') return 'D';
        if (ch == ' ') return 'S';
        if (ch < 0x7F) return 'P';
        return 'X';
    }


    static int bad(String s) {
        for (int i = 0; i < s.length(); i++) if (kind(s, i) == 'R') return 1;
        return 0;
    }


    static int rep(String s) {
        int n = s.length();
        for (int k = 2; k * 2 <= n; k++) {
            if (s.regionMatches(n - 2 * k, s, n - k, k)) return 1;
        }
        return 0;
    }


    static String describe(String c, String h, int b16) {
        int cl = c.length(), hl = h.length();
        int cap = b16 > FRAME_CAP ? 1 : 0;
        String res;
        int at = -1, d = 0, sfx = 0, dx = 0;
        char ka = '-', kb = '-';
        if (c.equals(h)) {
            res = "same";
        } else if (cl > hl && c.endsWith(h)) {
            res = "prefix";
        } else {
            res = "diff";
            int m = Math.min(cl, hl);
            for (int i = 0; i < m; i++) {
                if (c.charAt(i) != h.charAt(i)) {
                    if (at < 0) {
                        at = i;
                        dx = h.charAt(i) - c.charAt(i);
                        ka = kind(h, i);
                        kb = kind(c, i);
                    }
                    d++;
                }
            }
            if (at < 0) at = m;
            while (sfx < m && c.charAt(cl - 1 - sfx) == h.charAt(hl - 1 - sfx)) sfx++;
        }
        StringBuilder b = new StringBuilder("EVT text-cmp res=").append(res).append(" hl=").append(hl).append(" cl=").append(cl).append(" cap=").append(cap)
                .append(" hr=").append(rep(h)).append(" cr=").append(rep(c)).append(" hb=").append(bad(h)).append(" cb=").append(bad(c));
        if ("diff".equals(res)) {
            b.append(" at=").append(at).append(" sfx=").append(sfx).append(" d=").append(d).append(" dx=").append(dx).append(" ka=").append(ka).append(" kb=").append(kb);
        }
        return b.toString();
    }

    private static void compare(String c, String h, int b16) {
        String line = describe(c, h, b16);
        synchronized (LAST) {
            if (line.equals(lastCmp) || lines >= MAX_LINES) return;
            lastCmp = line;
            lines++;
        }
        Log.i(TAG, line + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
    }


    static void resetForTest() {
        synchronized (LAST) {
            LAST.clear();
            cross = null;
            crossAt = 0;
            crossUsed = false;
            lastCmp = null;
            lines = 0;
            clock = null;
        }
    }
}
