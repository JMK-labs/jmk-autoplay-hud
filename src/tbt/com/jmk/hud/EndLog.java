package com.jmk.hud;

import android.util.Log;

import com.hkmc.cluster.NavigationCluster;

/**
 * jmk-autoplay-hud 0.3.2 (AGPL-3.0, as this package): one log line naming the caller; no text, no route data; one count line (Evt).
 *
 * 0.3.21 (the DiPO bridge build; the turn-by-turn-only DiPO builds keep the 0.3.2 class): the one end funnel (e/u.sendHudBlank) also ends the cluster's turn-by-turn
 * when our last cluster frame was a picture (u.jmkShown): the stock release calls of TbtClear.release (destination name "", turn frame "no icon", sub info cleared) and the
 * end of the bar broadcast, in the same call as the HUD blank, for every end reason (phone-stop, stock-ns, source-change, session-end, other). The "keep" cases never reach it.
 * The end is counted (EVT tbt-end) only when something was showing (a cluster picture or a HUD list frame): one disconnect that runs the funnel two to four times counts once.
 * {@link #mode}: the stock DiPO mode change (DipoService before e/b.N(), the stock-ns path) writes its mode values, so a later blank by that path can be read.
 */
public final class EndLog {
    private static final String TAG = "JMKHUD";
    private static volatile String mode;
    /** 0.3.22: the last blank left the cluster's picture on (see {@link #clusterLeft}) */
    private static volatile boolean left;

    private EndLog() { }

    /** 0.3.2 form (tests, and any caller that knows nothing of the display) */
    public static void blank() {
        blank(false, null, 0);   // the display state unknown: counted, the cluster not touched (cl=none)
    }

    /**
     * e/u.sendHudBlank, first: shown = u.jmkShown (the last cluster frame of ours was a picture), cluster = u's NavigationCluster (null: none), hudType = u.mHudType (-1: no HUD list
     * frame on the HUD).
     */
    public static void blank(boolean shown, Object cluster, int hudType) {
        String word = "other";
        boolean live = shown || hudType != -1;
        String cl = "none", stockName = null;
        String[] cause = Keep.takeCause();
        try {
            StackTraceElement[] st = new Throwable().getStackTrace();
            for (int i = 0; i + 1 < st.length; i++) {
                if (!"sendHudBlank".equals(st[i].getMethodName())) continue;
                String n = st[i + 1].getMethodName();
                if ("disconnected".equals(n)) word = "session-end";
                else if ("leafiaSourceCheck".equals(n)) word = "source-change";
                else if (n != null && n.length() <= 3) { word = "stock-" + n.toLowerCase(); stockName = n; }
                break;
            }
        } catch (Throwable t) {
            word = "other";
        }
        // 0.3.22: the stock-ns path (the mode service: the built-in navigation may be taking the cluster) and a changed route source name blank the HUD only; the cluster keeps what it shows.
        // The ends of the phone's guidance (a named cause) and of the session clear it as in 0.3.21.
        boolean keepCluster = cause == null && ("stock-ns".equals(word) || "source-change".equals(word));
        try {
            if (shown) {
                if (cluster instanceof NavigationCluster && !keepCluster) {
                    try {
                        BarOut.end();
                    } catch (Throwable t) {
                        // the bar's own end; the clear goes on
                    }
                    TbtClear.release((NavigationCluster) cluster);
                    cl = "cleared";
                } else {
                    boolean held = keepCluster && cluster instanceof NavigationCluster;
                    cl = held ? "held" : "kept";
                    left = held;
                }
            }
        } catch (Throwable t) {
            cl = "kept";
            Evt.err("endlog-clear", t);
        }
        try {
            String why = "a clear from the other side (no end of this guidance named it)";   // 0.6.4: was "an unnamed path" (T3KQ 12-08: the AA end reached the resting CarPlay side)
            if ("session-end".equals(word)) why = "the session ended (disconnected)";
            else if ("source-change".equals(word)) why = "the route source name changed";
            else if (stockName != null) why = "stock method " + stockName;
            String m = mode;
            if ("stock-ns".equals(word) && m != null) why += " (" + m + ")";
            Log.i(TAG, "Guide end: CarPlay turn-by-turn blanked by " + why + ", cluster " + cl + (live ? "" : ", nothing was showing: not counted"));
        } catch (Throwable t) {
            // a log line is never worth a failure
        }
        if (!word.matches("[a-z0-9-]{1,24}")) word = "other";
        String why, trig = null;
        if (cause != null) { why = cause[0]; trig = cause[1]; }
        else if ("session-end".equals(word) || "source-change".equals(word)) why = word;
        else { why = "other"; trig = word; }
        Evt.end(why, "cp", trig, live);
        try {
            Out.end("cp", why, cl, "blank", live);   // after the count line: the end's own line keeps its place in the sequence
        } catch (Throwable t) {
            // never worth a failure
        }
        if ("session-end".equals(why)) Evt.sessionEnd();
        Keep.ended(word);
    }

    /**
     * e/u.sendHudBlank, last: the new value of u.jmkShown. false as before, except after a blank that left the cluster's picture on (stock-ns, source-change): true, so the
     * end of the phone's guidance that follows still clears the cluster.
     */
    public static boolean clusterLeft() {
        boolean l = left;
        left = false;
        return l;
    }

    /**
     * DipoService, before e/b.N() (the stock "turn-by-turn mode changed" path that stops the route guidance updates and blanks): the mode service's own values. One line
     * "Route: stock mode change st=<SAME|ENABLE|DISABLE> tbt=<old>-><new>" (numbers and the stock names only); the next stock-ns blank's line carries them.
     */
    public static void mode(Object au) {
        try {
            if (au == null) return;
            String st = "?";
            try {
                Object r = Stock.modeStatus(au);   // 6t F2: service/au.mK() called directly (was reflection by the obfuscated name)
                if (r instanceof Enum) st = ((Enum<?>) r).name();
            } catch (Throwable t) {
                st = "?";
            }
            String s = "st=" + plainName(st) + " tbt=" + tbt(au, false) + "->" + tbt(au, true);
            mode = s;
            Log.i(TAG, "Route: stock mode change " + s);
        } catch (Throwable t) {
            Evt.err("endlog-mode", t);
        }
    }

    /** the old (wL) or new (wM) mode of service/au, through the accessors on the stock class (6t F2; was the obfuscated field names by reflection) */
    private static String tbt(Object au, boolean next) {
        try {
            Object d = next ? Stock.modeNew(au) : Stock.modeOld(au);
            if (d == null) return "none";
            Object v = d.getClass().getMethod("getTurnByTurn").invoke(d);
            return String.valueOf(v);
        } catch (Throwable t) {
            return "?";
        }
    }

    private static String plainName(String s) {
        return s != null && s.matches("[A-Za-z0-9_]{1,24}") ? s : "?";
    }
}
