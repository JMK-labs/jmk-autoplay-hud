package com.jmk.hud;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;

/**
 * jmk-autoplay-hud 0.3.20 (AGPL-3.0, as this package; JMK's own code). CarPlay, a test aid for the maneuver wording of the phone's description (what the phone says about a maneuver, with every name taken out).
 *
 * The words that count are NOT in this code: they are one word a line in a file the tester puts on the head unit (WORDS, UTF-8, at most 31 lines). With no file nothing here does anything.
 *   - mask(text): a number with bit i set when line i of the file occurs in the text (the fleet line "EVT cp-desc ... w=<description> r=<road name>", numbers only)
 *   - strip(text): the text with every run of characters that is not one of the listed words, a digit, a space or a mark replaced by one "#" (names become "#", the listed words stay in their place)
 *   - with the property persist.gen5w.hud.textdump=1 (the tester's own car): one line to the log tag JMKTXT per change of the wording or of the maneuver: the stripped description and road name, the
 *     iAP2 type, side, junction and exit, and the far / near picture that was sent. The tag is not the one of the JMKHUD ring: nothing of it is uploaded.
 * Nothing here ever throws.
 */
final class Words {
    static String WORDS = "/data/local/tmp/jmk-hud-words.txt";
    private static final String TAG = "JMKTXT";
    private static final int MAX = 31;
    private static final long FILE_MAX = 4096L;   // a larger file is not read (the stock app's update thread reads it)
    private static final long RELOAD_MS = 5000L;

    private static String[] words = new String[0];
    private static long checkedAt = -100000L, mod = -1L;
    private static int dMask, rMask;
    private static boolean dump;
    private static String pDesc = "", pRoad = "", pFacts = "", lastKey = "";

    private Words() { }

    /** the word list is loaded again when the file changed (checked at most every few seconds); the list of an absent file is empty */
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
                        s = s.replace("\uFEFF", "").trim();   // 0.3.19.4: a byte order mark (an editor's) is not part of the first word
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

    /** true when a word list is loaded */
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

    /** Word.cp: the description and the road name of the maneuver being handled, its facts, and whether the tester switched the dump on */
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

    /**
     * Word.countDesc: the fleet line's tail for the description and road name of the message being counted: " w=<description mask> r=<road name mask>" when a word list is
     * loaded, else "". 0.3.19.4: the masks of these texts, not the ones note() kept (countDesc runs before note, so those were the previous message's).
     */
    static synchronized String tail(String desc, String road, long now) {
        try {
            load(now);
            return words.length > 0 ? " w=" + mask(desc) + " r=" + mask(road) : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /** TurnsOut.cpSent: the picture that went with the maneuver Word.cp has just noted */
    static synchronized void sent(int far, String farRule, int display, float dir, String nearRule) {
        try {
            if (!dump) return;
            String key = pFacts + " far=" + far + "(" + farRule + ") near=" + display + "@" + (int) dir + "(" + nearRule + ") desc=" + pDesc + " road=" + pRoad + " dm=" + dMask + " rm=" + rMask;
            if (key.equals(lastKey)) return;
            lastKey = key;
            Log.i(TAG, "t=" + System.currentTimeMillis() + " " + key);
        } catch (Throwable t) {
            // never worth a turn frame
        }
    }

    /** a new guidance: the next line is written whatever it holds */
    static synchronized void reset() {
        lastKey = "";
    }
}
