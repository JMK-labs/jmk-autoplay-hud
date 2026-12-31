package com.jmk.hud;

import android.util.Log;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */












public final class EffectCheck {
    private static final String TAG = "JMKHUD";

    static final String P_OFF = "persist.gen5w.hud.effchk.off";

    static final int ZERO_MIN = 20;

    static final int BAD_PCT = 5;

    static final int SUM_EVERY = 500;

    private static final int AA = 0, CP = 1;


    static StringBuilder sink;

    private static final Object LOCK = new Object();
    private static boolean offRead, offVal;
    private static final int[] nIn = new int[2];
    private static final int[] nOut = new int[2];
    private static final int[] nSkip = new int[2];
    private static final int[] nBadTurn = new int[2];
    private static final int[] nDist = new int[2];
    private static final int[] nBadDist = new int[2];
    private static final int[] nUnit = new int[2];
    private static final int[] nBadUnit = new int[2];
    private static final boolean[] zeroFlushed = new boolean[2];
    private static boolean aaLastCounted;

    private EffectCheck() { }

    static boolean isOff() {
        synchronized (LOCK) {
            if (!offRead) {
                offRead = true;
                offVal = "1".equals(prop(P_OFF));
            }
            return offVal;
        }
    }


    static boolean validTurn(int id) {
        if (id >= 65 && id <= 73) return true;
        if (id >= 96 && id <= 107) return true;
        if (id >= 192 && id <= 203) return true;
        if (id >= 160 && id <= 165) return true;
        if (id >= 172 && id <= 176) return true;
        if (id >= 43 && id <= 46) return true;
        switch (id) {
            case 3:
            case 8:
            case 13:
            case 17: case 18:
            case 25:
            case 31:
            case 32: case 33:
            case 81: case 82: case 84: case 85:
            case 86:
            case 87: case 88: case 90: case 91:
            case 112:
            case 178:
            case 183:
                return true;
            default:
                return false;
        }
    }


    public static void aaIn(int meters, int unit) {
        try {
            if (isOff()) return;
            boolean gated = phoneOff();
            String emit = null;
            synchronized (LOCK) {
                if (gated) {
                    nSkip[AA]++;
                    aaLastCounted = false;
                    return;
                }
                nIn[AA]++;
                aaLastCounted = true;
                nDist[AA]++;
                if (meters < 0) nBadDist[AA]++;
                nUnit[AA]++;
                if (unit < 0 || unit > 7) nBadUnit[AA]++;
                if (nOut[AA] == 0 && !zeroFlushed[AA] && nIn[AA] >= ZERO_MIN) {
                    zeroFlushed[AA] = true;
                    emit = flushLocked(AA);
                } else if (nIn[AA] >= SUM_EVERY) {
                    emit = flushLocked(AA);
                }
            }
            if (emit != null) line(emit);
        } catch (Throwable ignored) {

        }
    }


    public static void aaDrop() {
        try {
            if (isOff()) return;
            synchronized (LOCK) {
                if (aaLastCounted) {
                    aaLastCounted = false;
                    if (nIn[AA] > 0) nIn[AA]--;
                    nSkip[AA]++;
                }
            }
        } catch (Throwable ignored) {

        }
    }


    public static void cpIn() {
        try {
            if (isOff()) return;
            boolean gated = phoneOff();
            String emit = null;
            synchronized (LOCK) {
                if (gated) {
                    nSkip[CP]++;
                    return;
                }
                nIn[CP]++;
                if (nOut[CP] == 0 && !zeroFlushed[CP] && nIn[CP] >= ZERO_MIN) {
                    zeroFlushed[CP] = true;
                    emit = flushLocked(CP);
                } else if (nIn[CP] >= SUM_EVERY) {
                    emit = flushLocked(CP);
                }
            }
            if (emit != null) line(emit);
        } catch (Throwable ignored) {

        }
    }


    public static void out(String proj, int far, int display, boolean hasMeters, int meters) {
        try {
            if (isOff()) return;
            int p = "aa".equals(proj) ? AA : CP;
            String emit = null;
            synchronized (LOCK) {
                nOut[p]++;
                zeroFlushed[p] = false;
                if (p == AA) aaLastCounted = false;
                if (!validTurn(far) || !validTurn(display)) nBadTurn[p]++;
                if (hasMeters && p == CP) {
                    nDist[p]++;
                    if (meters < 0) nBadDist[p]++;
                }
                if (nOut[p] >= SUM_EVERY) emit = flushLocked(p);
            }
            if (emit != null) line(emit);
        } catch (Throwable ignored) {

        }
    }


    public static void end(String proj) {
        try {
            int p = "aa".equals(proj) ? AA : CP;
            String emit = null;
            synchronized (LOCK) {
                if (!offRead || !offVal) emit = flushLocked(p);
                zeroFlushed[p] = false;
                if (p == AA) aaLastCounted = false;
                offRead = false;
            }
            if (emit != null) line(emit);
        } catch (Throwable ignored) {

        }
    }

    private static String flushLocked(int p) {
        int in = nIn[p], out = nOut[p], skip = nSkip[p];
        int bt = nBadTurn[p], dc = nDist[p], bd = nBadDist[p], uc = nUnit[p], bu = nBadUnit[p];
        nIn[p] = 0; nOut[p] = 0; nSkip[p] = 0;
        nBadTurn[p] = 0; nDist[p] = 0; nBadDist[p] = 0; nUnit[p] = 0; nBadUnit[p] = 0;
        if (in == 0 && out == 0 && skip == 0) return null;
        int zero = (in >= ZERO_MIN && out == 0) ? 1 : 0;
        boolean badTurn = out > 0 && (long) bt * 100L > (long) out * (long) BAD_PCT;
        boolean badDist = dc > 0 && (long) bd * 100L > (long) dc * (long) BAD_PCT;
        boolean badUnit = uc > 0 && (long) bu * 100L > (long) uc * (long) BAD_PCT;
        int bad = (badTurn || badDist || badUnit) ? 1 : 0;
        return "EVT eff-sum proj=" + (p == AA ? "aa" : "cp")
                + " in=" + in + " out=" + out + " skip=" + skip
                + " badturn=" + bt + " baddist=" + bd + " badunit=" + bu
                + " zero=" + zero + " bad=" + bad;
    }

    private static boolean phoneOff() {
        try {
            return PhoneGate.offNoClear();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String prop(String k) {
        try {
            String v = Trig.env.prop(k);
            return v == null ? "" : v.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void line(String s) {
        try {
            String full = s + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid();
            if (sink != null) sink.append(full).append('\n');
            else Log.i(TAG, full);
        } catch (Throwable ignored) {

        }
    }


    static void reset() {
        synchronized (LOCK) {
            offRead = false;
            offVal = false;
            aaLastCounted = false;
            for (int i = 0; i < 2; i++) {
                nIn[i] = 0; nOut[i] = 0; nSkip[i] = 0;
                nBadTurn[i] = 0; nDist[i] = 0; nBadDist[i] = 0; nUnit[i] = 0; nBadUnit[i] = 0;
                zeroFlushed[i] = false;
            }
        }
    }
}
