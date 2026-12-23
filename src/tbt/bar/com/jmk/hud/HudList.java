package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.20 (AGPL-3.0, as this package; JMK's own code). CarPlay: when the HUD list frame (the 0xF2 frame of the DiPO bridge's sendHud) goes out again.
 * 0.3.21: Android Auto the same (the HKMC_GPM build's sendHudList asks force() at its own "same as last" test; Near.aa tells the distance of each accepted update).
 *
 * The stock sendHud sends nothing when the maneuver type, the next picture and the road name are the same as in the last frame it sent. A phone that numbers its next
 * maneuver the same, or sends the new distance with the old maneuver, then leaves the HUD with the frame it has. 0.3.20: an update that carries a distance different from the
 * one the last frame went out with is sent again (the cluster service coalesces what comes within 10 ms); nothing else changes, and ids under 64 are still not sent
 * (sendHud's own first test). The DiPO bridge asks {@link #force()} at the place of the stock "same as last" test.
 *
 * 0.7.1 keepalive (opt-in: server flag hud_f2ka=1 -> {@link #PROP_KA}, default OFF): one lost frame (the cluster service keeps only the last write of a 10 ms window) is not
 * sent again while its content and distance stay the same, so the HUD can keep an old arrow. With the switch on, an update that reaches the stock "same as last" test
 * {@link #KA_MS} or more after the last frame went out sends that frame again. No thread and no timer: only the stock's own update calls (sendHud / sendHudList) ask, and
 * the stock code makes the send. Only a frame the stock itself still counts as shown (its "last frame" is not -1) can be sent again: every blank sets that to -1, and
 * {@link #reset()} (route reset / end) and {@link #blanked()} (Out.hudPic's blank) stop the keepalive until the next real frame ({@link #sent()}).
 * Android Auto also without an update: the GPM unit tick (the stock cluster handler's message 8, every 250 ms while the trip distance is known, the same thread as
 * updateTBTInfo / sendHudList) asks {@link #kaTick} with the stock mHudType; when the switch is on, a frame of ours is shown (mHudType >= 64, no blank / reset / Release
 * clear since) and KA_MS have passed, it gets the exact bytes of the last frame ({@link #frame} keeps them), sends them through HudF2Nul.padFrame and the manager's own
 * NavigationCluster, and calls {@link #kaSent}. The bytes are not rebuilt from the manager's fields: those can hold an update Out.aaGo dropped. CarPlay has no periodic
 * stock call in the guidance path, so it has only the update-driven keepalive.
 * Log-only: "HudF2: ..." counts the keepalive sends and the writes of this process that come within 10 ms of the one before (rate-limited, one line a minute at most).
 *
 * 0.7.1 third picture (opt-in: server flag hud_slot3=1 -> {@link #PROP_SLOT3}, default OFF): the stock frame is [F2, count 1|2, type, next, 0, road UTF-16LE]; with the
 * switch on and a third maneuver the phone gives (CarPlay: list[2] of the route guidance update with its DistanceBetweenManeuver > 0, the stock rule of the next picture;
 * Android Auto: the second ahead entry of the stock sendClusterAhead), a frame that has a next picture goes out as [F2, 3, type, next, third, road] ({@link #frame}).
 * Byte 4 as the third picture and count 3 are [가설]: no stock or other source writes either (the stock builders write 0 there and count 1 or 2); what a HUD does with
 * it is unknown until a car shows it. A change of the third picture alone sends the frame again (the stock "same as last" test does not look at it).
 *
 * 0.7.1 next distance in the HUD distance frame (opt-in: server flag hud_dist2=1 -> {@link #PROP_DIST2}, default OFF): the stock 0x2C frame
 * (NavigationCluster.updateTBTSubInfo2C(distToPoint1_unit, _F, _I, distToPoint2_unit, _F, _I, distToPoint3_unit, _F, _I) -> 9 bytes [u1<<4|f1, i1 hi, i1 lo, u2<<4|f2, ...])
 * has a field for the second point that sendHudDist fills with 0 0 0. With the switch on, a HUD list frame with a next picture on the HUD, a metric unit and the phone's
 * metres for that next maneuver (CarPlay: list[1]'s DistanceBetweenManeuver, the same entry the next picture comes from; Android Auto: ahead entry 0's metres, the same entry
 * as mHudNext), {@link #d2u} / {@link #d2f} / {@link #d2i} give point 2 as (0, 0, metres) under 1000 m, else (1, tenths, km). [가설] which distance a HUD wants there
 * (from the car, or between the two turns) and what it draws: no stock Java fills point 2 (the stock navi passes the native engine's numbers through).
 *
 * Near.cp tells the distance of each update ({@link #dist}); a route that is not set, or one that was reset, forgets it. Nothing here ever throws.
 */
public final class HudList {
    private static int noted = -1, taken = -2;

    /** 0.7.1: server flag hud_f2ka=1 (lp-settings.sh step_flags) -> the keepalive below; absent / 0 = off (25 B) */
    static final String PROP_KA = "persist.gen5w.hud.f2ka.on";
    /** 0.7.1: server flag hud_slot3=1 -> the third picture in the frame ({@link #frame}); absent / 0 = off (26 B) */
    static final String PROP_SLOT3 = "persist.gen5w.hud.slot3.on";
    /** 0.7.1: server flag hud_dist2=1 -> the next maneuver's distance as point 2 of the 0x2C frame ({@link #d2u}); absent / 0 = off (26 B) */
    static final String PROP_DIST2 = "persist.gen5w.hud.dist2.on";
    /** the keepalive: a frame is sent again at most once in this time (the owner's 2..3 s) */
    static final long KA_MS = 2500L;
    /** 0.8.4: signed server param hud_turn_cfg (26 B <= 31 B; 5th field = f2KaMs 500..10000) */
    static final String P_TURN_CFG = "persist.gen5w.hud.turn.cfg";
    private static long kaCfgAt = -1;
    private static long kaCfgMs = KA_MS;
    /** the switch is read again at most this often (TurnsOut.off's 3 s) */
    static final long PROP_MS = 3000L;
    /** the cluster service's coalescing window (ClusterService$NaviCluster.updateTPTurnListNew -> sendMessage(0x5a)) */
    static final long WIN_MS = 10L;
    /** the "HudF2:" line at most this often */
    static final long LOG_MS = 60000L;
    private static final String TAG = "JMKHUD";

    /** tests: the time and the switch; null = the device's */
    interface Env {
        long now();

        String prop(String key);
    }

    static Env env;

    private static boolean showing;        // a frame of ours went out and no blank / reset since
    private static long sentAt;            // when it went out
    private static boolean kaAsked;        // force() said yes for the keepalive; the next sent() is counted as one
    private static long writeAt = -1;      // the last 0xF2 write of this process that went through here
    private static String writeKind = "";
    private static int kaSends, wins;
    private static byte[] last;            // the last HUD list frame as it went out (after frame(), before padFrame); the unit tick sends it again
    private static boolean tickAsked;      // kaTick handed out the frame; the next kaSent() is counted as one
    private static int tickSends;
    private static String winLast = "";
    private static long logAt = -1;
    private static int logKa, logWins, logS3, logD2, logTick;
    private static final String[] KEYS = { PROP_KA, PROP_SLOT3, PROP_DIST2 };
    private static final long[] propAt = { -1, -1, -1 };
    private static final boolean[] propOn = new boolean[3];
    private static boolean propFailed;
    private static Method propM;
    private static int third;              // the third picture of this update (0: none)
    private static int thirdSent;          // `third` as it was when the last frame was built
    private static int s3Sends;
    private static int nextM = -1;         // the phone's metres for the next maneuver (-1: none)
    private static int shownNext;          // the next picture of the last HUD list frame sent (0: none; a blank clears it)
    private static int d2F, d2I, d2Sends;  // point 2 of the 0x2C frame being built (d2u computes, d2f / d2i read)

    private HudList() { }

    /** Near.cp: this update's distance to the maneuver (-1: the update carried none) */
    static synchronized void dist(int meters) {
        noted = meters;
    }

    /** the route was reset or is not set: the next distance counts as new; no keepalive until a frame goes out again */
    static synchronized void reset() {
        noted = -1;
        taken = -2;
        showing = false;
        kaAsked = false;
        tickAsked = false;
        last = null;
        third = 0;          // 0.7.1 hud_slot3: the guidance ended; no third picture from the old route
        thirdSent = 0;
        nextM = -1;         // 0.7.1 hud_dist2
        shownNext = 0;
    }

    /** true when the update being handled has a distance that the last forced frame did not carry (no side effect; for the log) */
    static synchronized boolean pending() {
        return noted >= 0 && noted != taken;
    }

    /** sendHud, at the stock "same as last" test: true = send the frame anyway (once per new distance; 0.7.1 with hud_f2ka: or the keepalive is due) */
    public static synchronized boolean force() {
        try {
            if (noted >= 0 && noted != taken) {
                taken = noted;
                return true;
            }
            if (third != thirdSent && on(1)) return true;   // 0.7.1 hud_slot3: only the third picture changed
            return kaDue();
        } catch (Throwable t) {
            return false;
        }
    }

    /** the keepalive (only when the switch is on): a frame is on the HUD and went out kaMs() or more ago */
    private static boolean kaDue() {
        if (!showing || !on(0)) return false;
        if (phoneOff()) { offSeen(); return false; }
        long d = now() - sentAt;
        if (d >= 0 && d < kaMs()) return false;
        kaAsked = true;
        return true;
    }

    /** 0.8.4: keepalive interval (ms) from hud_turn_cfg (5th field, 500..10000); default KA_MS (2500). */
    static long kaMs() {
        long t = now();
        if (kaCfgAt >= 0 && t - kaCfgAt >= 0 && t - kaCfgAt < PROP_MS) return kaCfgMs;
        kaCfgAt = t;
        kaCfgMs = KA_MS;
        String raw = readProp(P_TURN_CFG);
        if (raw.length() == 0 || raw.length() > 64) return kaCfgMs;
        String[] p = raw.split(";");
        if (p.length != 6) return kaCfgMs;
        try {
            long v = Long.parseLong(p[4].trim());
            kaCfgMs = v < 500L ? 500L : (v > 10000L ? 10000L : v);
        } catch (NumberFormatException ignored) {
            kaCfgMs = KA_MS;
        }
        return kaCfgMs;
    }

    /** 0.7.1: the phone side is switched off (the HUD switch, or the stock navigation wins, PhoneGate): the keepalive never sends the phone's
     *  last frame again over the stock picture. PhoneGate's readers lock only PhoneGate.class and call nothing of ours, so this nests in one order only. */
    private static boolean phoneOff() {
        try {
            return PhoneGate.offNoClear();
        } catch (Throwable t) {
            return false;
        }
    }

    /** the phone side was seen off (the stock picture is on the HUD, or the user switched it off): the phone frame shown before
     *  counts as gone, as after a blank: no keepalive, tick or update, until the phone's next real frame (sent()). Without this, the frame from before the off
     *  period went out again as soon as the side was back on (sentAt is old), and every KA_MS until the phone's next update. */
    private static void offSeen() {
        showing = false;
        kaAsked = false;
        tickAsked = false;
    }

    /** Out.hudSent (sendHud / sendHudList, right before the stock send): the frame goes out now */
    static synchronized void sent() {
        try {
            long t = now();
            wrote(t, "frame");
            showing = true;
            sentAt = t;
            if (kaAsked) {
                kaAsked = false;
                kaSends++;
            }
            logMaybe(t);
        } catch (Throwable x) {
            // log only
        }
    }

    /** Out.hudPic: the HUD list was blanked (wrote = the blank went out from here): no keepalive until the next frame */
    static synchronized void blanked(boolean wrote) {
        try {
            shownNext = 0;   // 0.7.1 hud_dist2: no next picture on the HUD after a blank
            showing = false;
            kaAsked = false;
            tickAsked = false;
            last = null;
            if (wrote) {
                long t = now();
                wrote(t, "blank");
                logMaybe(t);
            }
        } catch (Throwable x) {
            // log only
        }
    }

    /** DiPO bridge sendHud, first: no third picture and (0.7.1 hud_dist2) no next distance yet for this update */
    public static synchronized void cp3Begin() {
        try {
            third = 0;
            nextM = -1;
        } catch (Throwable x) {
            // never throws
        }
    }

    /** DiPO bridge sendHud, after the next picture: the picture of list[2] (the stock aheadIcon of it), only when its DistanceBetweenManeuver > 0 */
    public static synchronized void cp3(int pic) {
        try {
            third = pic >= 64 && pic <= 255 ? pic : 0;
        } catch (Throwable x) {
            // never throws
        }
    }

    /** GPM sendClusterAhead, where it sets the next picture: the picture of the second ahead entry (aheadType), 0 when the phone gave none; kept as the stock keeps its next */
    public static synchronized void aa3(int pic) {
        cp3(pic);
    }

    /**
     * sendHud / sendHudList, right before HudF2Nul.padFrame and the send: the frame as it goes out. Switch off, no third picture, or not a stock frame with a next picture:
     * the same array (byte for byte the stock frame). Never throws: a failure gives back the frame as it came.
     */
    public static synchronized byte[] frame(byte[] f) {
        try {
            thirdSent = third;
            if (f != null && f.length >= 4 && (f[0] & 0xff) == 0xf2) shownNext = f[1] >= 2 ? f[3] & 0xff : 0;   // hud_dist2: the next picture on the HUD
            if (f != null && f.length >= 2 && (f[0] & 0xff) == 0xf2 && f[1] != 0) last = f.clone();   // the unit tick's copy (hud_f2ka)
            if (third <= 0 || f == null || f.length < 5 || (f[0] & 0xff) != 0xf2 || f[1] != 2 || f[4] != 0 || !on(1)) return f;
            byte[] o = f.clone();
            o[1] = 3;
            o[4] = (byte) third;
            last = o.clone();
            s3Sends++;
            logMaybe(now());
            return o;
        } catch (Throwable x) {
            return f;
        }
    }

    /**
     * GPM onUnitTick (the stock cluster handler's 250 ms tick, the thread of sendHudList), with the stock mHudType: a copy of the last frame to send again now, or null.
     * Non-null only when the switch is on, mHudType >= 64 (the stock still counts a frame as shown), a frame of ours is shown (no blank / reset / Release clear since) and
     * KA_MS have passed since it went out. Never throws (null).
     */
    public static synchronized byte[] kaTick(int hudType) {
        try {
            if (hudType < 64 || !showing || last == null || !on(0)) return null;
            if (phoneOff()) { offSeen(); return null; }
            long d = now() - sentAt;
            if (d >= 0 && d < kaMs()) return null;
            tickAsked = true;
            return last.clone();
        } catch (Throwable x) {
            return null;
        }
    }

    /** GPM onUnitTick, right after the stock NavigationCluster.updateTPTurnListNew of kaTick's frame: the keepalive's clock starts again */
    public static synchronized void kaSent() {
        try {
            long t = now();
            wrote(t, "tick");
            sentAt = t;
            if (tickAsked) {
                tickAsked = false;
                tickSends++;
            }
            logMaybe(t);
        } catch (Throwable x) {
            // log only
        }
    }

    /** DiPO bridge sendHud, in the stock next-picture block: list[1]'s DistanceBetweenManeuver (> 0, metres), the entry the next picture comes from */
    public static synchronized void cpNext(int metres) {
        try {
            nextM = metres > 0 ? metres : -1;
        } catch (Throwable x) {
            // never throws
        }
    }

    /** GPM sendClusterAhead, where the stock sets mHudNext from ahead entry 0: that entry's metres; kept until the next ahead list, as mHudNext */
    public static synchronized void aaNext(int metres) {
        cpNext(metres);
    }

    /**
     * sendHudDist (DiPO bridge and GPM), at the 0x2C call: point 2's unit for the frame whose point 1 has unit u1. 0 (and d2f / d2i 0: the frame as it is) when the switch is
     * off, no next picture is on the HUD, the phone gave no metres for it, or u1 is not metric (0 m, 1 km). Never throws.
     */
    public static synchronized int d2u(int u1) {
        d2F = 0;
        d2I = 0;
        try {
            if (shownNext == 0 || nextM <= 0 || (u1 != 0 && u1 != 1) || !on(2)) return 0;
            int u = 0;
            if (nextM < 1000) {
                d2I = nextM;
            } else {
                int tenths = (int) ((nextM + 50L) / 100L);   // whole tenths of a km, rounded
                int km = tenths / 10;
                int f = tenths % 10;
                if (km > 0xfff) {
                    km = 0xfff;
                    f = 9;
                }
                u = 1;
                d2F = f;
                d2I = km;
            }
            d2Sends++;
            logMaybe(now());
            return u;
        } catch (Throwable x) {
            d2F = 0;
            d2I = 0;
            return 0;
        }
    }

    /** point 2's tenths for the frame d2u was asked for (0: none) */
    public static synchronized int d2f() {
        return d2F;
    }

    /** point 2's whole part (metres, or km) for the frame d2u was asked for (0: none) */
    public static synchronized int d2i() {
        return d2I;
    }

    /** a 0xF2 write of this process; one that comes within WIN_MS of the one before is counted (the earlier one may be lost in the cluster service's coalescing) */
    private static void wrote(long t, String kind) {
        if (writeAt >= 0 && t - writeAt >= 0 && t - writeAt < WIN_MS) {
            wins++;
            winLast = writeKind + ">" + kind + "@" + (t - writeAt);
        }
        writeAt = t;
        writeKind = kind;
    }

    /** one "HudF2:" line when a count changed, at most once a minute; the counts are since the process started */
    private static void logMaybe(long t) {
        if (kaSends == logKa && wins == logWins && s3Sends == logS3 && d2Sends == logD2 && tickSends == logTick) return;
        if (logAt >= 0 && t - logAt >= 0 && t - logAt < LOG_MS) return;
        logAt = t;
        logKa = kaSends;
        logWins = wins;
        logS3 = s3Sends;
        logD2 = d2Sends;
        logTick = tickSends;
        Log.i(TAG, "HudF2: ka=" + kaSends + (tickSends > 0 ? " tick=" + tickSends : "") + " win10=" + wins + (wins > 0 ? " last=" + winLast : "") + (s3Sends > 0 ? " s3=" + s3Sends : "")
                + (d2Sends > 0 ? " d2=" + d2Sends : ""));
    }

    private static long now() {
        Env e = env;
        return e != null ? e.now() : SystemClock.elapsedRealtime();
    }

    private static String readProp(String key) {
        String v = "";
        Env e = env;
        if (e != null) {
            v = e.prop(key);
        } else if (!propFailed) {
            try {
                Method m = propM;
                if (m == null) {
                    m = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                    propM = m;
                }
                Object r = m.invoke(null, key, "");
                v = r == null ? "" : String.valueOf(r);
            } catch (Throwable x) {
                propFailed = true;
            }
        }
        return v == null ? "" : v.trim();
    }

    /** switch i of KEYS, read at most every PROP_MS (SystemProperties by reflection; a failure is "off" for good) */
    private static boolean on(int i) {
        long t = now();
        if (propAt[i] >= 0 && t - propAt[i] >= 0 && t - propAt[i] < PROP_MS) return propOn[i];
        propAt[i] = t;
        String v = readProp(KEYS[i]);
        propOn[i] = "1".equals(v) || "true".equalsIgnoreCase(v);
        return propOn[i];
    }

    /** tests: everything back to the start */
    static synchronized void testReset() {
        noted = -1;
        taken = -2;
        showing = false;
        sentAt = 0;
        kaAsked = false;
        writeAt = -1;
        writeKind = "";
        kaSends = 0;
        wins = 0;
        winLast = "";
        logAt = -1;
        logKa = 0;
        logWins = 0;
        logS3 = 0;
        for (int i = 0; i < KEYS.length; i++) {
            propAt[i] = -1;
            propOn[i] = false;
        }
        propFailed = false;
        kaCfgAt = -1;
        kaCfgMs = KA_MS;
        third = 0;
        thirdSent = 0;
        s3Sends = 0;
        logD2 = 0;
        nextM = -1;
        shownNext = 0;
        d2F = 0;
        d2I = 0;
        d2Sends = 0;
        last = null;
        tickAsked = false;
        tickSends = 0;
        logTick = 0;
    }

    static synchronized int tickSends() {
        return tickSends;
    }

    static synchronized int d2Sends() {
        return d2Sends;
    }

    static synchronized int s3Sends() {
        return s3Sends;
    }

    static synchronized int kaSends() {
        return kaSends;
    }

    static synchronized int wins() {
        return wins;
    }
}
