package com.jmk.hud;

import android.util.Log;

import com.hkmc.cluster.NavigationCluster;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */








public final class EndLog {
    private static final String TAG = "JMKHUD";
    private static volatile String mode;

    private static volatile boolean left;

    private EndLog() { }


    public static void blank() {
        blank(false, null, 0);
    }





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


        boolean keepCluster = cause == null && ("stock-ns".equals(word) || "source-change".equals(word));
        try {
            if (shown) {
                if (cluster instanceof NavigationCluster && !keepCluster) {
                    try {
                        BarOut.end();
                    } catch (Throwable t) {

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
            String why = "a clear from the other side (no end of this guidance named it)";
            if ("session-end".equals(word)) why = "the session ended (disconnected)";
            else if ("source-change".equals(word)) why = "the route source name changed";
            else if (stockName != null) why = "stock method " + stockName;
            String m = mode;
            if ("stock-ns".equals(word) && m != null) why += " (" + m + ")";
            Log.i(TAG, "Guide end: CarPlay turn-by-turn blanked by " + why + ", cluster " + cl + (live ? "" : ", nothing was showing: not counted"));
        } catch (Throwable t) {

        }
        if (!word.matches("[a-z0-9-]{1,24}")) word = "other";
        String why, trig = null;
        if (cause != null) { why = cause[0]; trig = cause[1]; }
        else if ("session-end".equals(word) || "source-change".equals(word)) why = word;
        else { why = "other"; trig = word; }
        Evt.end(why, "cp", trig, live);
        try {
            Out.end("cp", why, cl, "blank", live);
        } catch (Throwable t) {

        }
        if ("session-end".equals(why)) Evt.sessionEnd();
        Keep.ended(word);
    }





    public static boolean clusterLeft() {
        boolean l = left;
        left = false;
        return l;
    }





    public static void mode(Object au) {
        try {
            if (au == null) return;
            String st = "?";
            try {
                Object r = Stock.modeStatus(au);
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
