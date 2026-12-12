package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Field;

/**
 * jmk-autoplay-hud 0.3.4 (AGPL-3.0, as this package; JMK's own code). Counting only, no behaviour: how an Android Auto guidance really ends in the HKMC_GPM build. One line at each of the three
 * places that end it (the hooks are aaend.py's): GpmNaviTBTManager.onStatus (the phone's navigation status, st = its number), releaseGuidance (the blank frames go out) and stop; each
 * says whether a turn picture or a distance was still on the manager at that moment (had=1: a display type or a distance above 0). The settings service counts the lines per day
 * ("aa end: events", lines "where= st= had= n=") so the field shows which end paths are taken and whether anything is left behind when the blank goes out.
 *
 *   EVT aa-end where=<status|release|stop> st=<0..99|-> had=<0|1> seq=<n> pid=<p>
 *
 * 0.3.21: stop() is the end of the projection session (Guide.sessionEnd before Guide.end, as CarPlay's session end); release() ends the frame record (Out.end).
 * Nothing here ever throws; no route data is written.
 */
public final class AaEnd {
    private static final String TAG = "JMKHUD";

    private AaEnd() { }

    /** onStatus(I) of the manager: the status number */
    public static void status(Object mgr, int st) {
        line("status", st >= 0 && st <= 99 ? String.valueOf(st) : "-", mgr);
    }

    /** releaseGuidance(): the blank frames are about to go out */
    public static void release(Object mgr) {
        boolean had = had(mgr);
        line("release", "-", mgr);
        Out.end("aa", "release", had ? "cleared" : "none", "blank", had);   // 0.3.21: releaseGuidance clears the cluster frame, its sub info and the HUD in one call
        Guide.end();
    }

    /** stop() */
    public static void stop(Object mgr) {
        line("stop", "-", mgr);
        Guide.sessionEnd();   // 0.3.21: the projection session ended: an Android Auto drop gets its own capture label (drop-moving), not end-moving
        Guide.end();
        Out.aaStepEnd();      // 0.6.5: the primary step's sums and fingerprint, and the server switches read again at the next guidance (a session drop has no releaseGuidance)
    }

    private static void line(String where, String st, Object mgr) {
        try {
            Log.i(TAG, "EVT aa-end where=" + where + " st=" + st + " had=" + (had(mgr) ? 1 : 0) + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            Trig.err("aaend", t);
        }
    }

    /** a turn picture (mDisplayType) or a distance (mChangedDistance) is still set on the manager */
    static boolean had(Object mgr) {
        try {
            if (mgr == null) return false;
            Field t = mgr.getClass().getDeclaredField("mDisplayType");
            t.setAccessible(true);
            if (t.getInt(mgr) != 0) return true;
            Field d = mgr.getClass().getDeclaredField("mChangedDistance");
            d.setAccessible(true);
            return d.getFloat(mgr) > 0f;
        } catch (Throwable x) {
            return false;
        }
    }
}
