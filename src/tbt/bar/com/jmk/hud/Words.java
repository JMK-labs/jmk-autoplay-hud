package com.jmk.hud;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */









final class Words {
    static String WORDS = "/data/local/tmp/jmk-hud-words.txt";
    private static final String TAG = "JMKTXT";
    private static final int MAX = 31;
    private static final long FILE_MAX = 4096L;
    private static final long RELOAD_MS = 5000L;

    private static String[] words = new String[0];
    private static long checkedAt = -100000L, mod = -1L;
    private static int dMask, rMask;
    private static boolean dump;
    private static String pDesc = "", pRoad = "", pFacts = "", lastKey = "";

    private Words() { }


    static synchronized void load(long now) {
        try {
            if (now - checkedAt < RELOAD_MS) return;
            checkedAt = now;
            File f = new File(WORDS);
            long m = f.exists() ? f.lastModified() : -1L;
            if (m == mod) return;
            mod = m;
            ArrayList<String> l = new ArrayList<String>();
            if (m >= 0 && f.length() <= FILE_MAX) {
                BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                try {
                    String s;
                    while ((s = r.readLine()) != null && l.size() < MAX) {
                        s = s.replace("\uFEFF", "").trim();
                        if (s.length() > 0 && s.length() <= 24) l.add(s);
                    }
                } finally {
                    r.close();
                }
            }
            words = l.toArray(new String[l.size()]);
        } catch (Throwable t) {
            words = new String[0];
        }
    }


    static synchronized boolean active() {
        return words.length > 0;
    }

    static synchronized int mask(String s) {
        if (s == null) return 0;
        int m = 0;
        for (int i = 0; i < words.length; i++) if (s.indexOf(words[i]) >= 0) m |= 1 << i;
        return m;
    }

    private static boolean keep(char c) {
        return c == ' ' || c == '/' || c == ',' || c == '.' || c == '·' || c == '(' || c == ')' || c == '-' || (c >= '0' && c <= '9');
    }

    static synchronized String strip(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        int p = 0;
        boolean hash = false;
        while (p < s.length()) {
            int best = 0;
            for (int i = 0; i < words.length; i++) if (words[i].length() > best && s.startsWith(words[i], p)) best = words[i].length();
            if (best > 0) {
                b.append(s, p, p + best);
                p += best;
                hash = false;
                continue;
            }
            char c = s.charAt(p++);
            if (keep(c)) {
                b.append(c);
                hash = false;
            } else if (!hash) {
                b.append('#');
                hash = true;
            }
        }
        return b.toString();
    }


    static synchronized void note(int[] f, String desc, String road, boolean dumpOn, long now) {
        try {
            load(now);
            dump = dumpOn && words.length > 0;
            dMask = mask(desc);
            rMask = mask(road);
            if (dump && f != null && f.length >= 5) {
                pDesc = strip(desc);
                pRoad = strip(road);
                pFacts = "type=" + f[0] + " side=" + f[1] + " junction=" + f[2] + " exit=" + (f[4] != 0 ? String.valueOf(f[3]) : "none");
            }
        } catch (Throwable t) {
            dump = false;
        }
    }





    static synchronized String tail(String desc, String road, long now) {
        try {
            load(now);
            return words.length > 0 ? " w=" + mask(desc) + " r=" + mask(road) : "";
        } catch (Throwable t) {
            return "";
        }
    }


    static synchronized void sent(int far, String farRule, int display, float dir, String nearRule) {
        try {
            if (!dump) return;
            String key = pFacts + " far=" + far + "(" + farRule + ") near=" + display + "@" + (int) dir + "(" + nearRule + ") desc=" + pDesc + " road=" + pRoad + " dm=" + dMask + " rm=" + rMask;
            if (key.equals(lastKey)) return;
            lastKey = key;
            Log.i(TAG, "t=" + System.currentTimeMillis() + " " + key);
        } catch (Throwable t) {

        }
    }


    static synchronized void reset() {
        lastKey = "";
    }
}
