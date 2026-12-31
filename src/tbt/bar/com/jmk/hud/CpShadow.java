package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */




























public final class CpShadow {
    private static final String TAG = "JMKHUD";


    public static final String PROP_ON = "persist.gen5w.hud.slsh.on";

    public static final String PROP_LOG = "persist.gen5w.hud.slsh.log";

    public static final String KEY_CPCUR = "sys.jmk.hud.cpcur";

    public static final String KEY_CPNEXT = "sys.jmk.hud.cpnext";

    static final long PROP_MS = 1000L;
    static final long MIN_WRITE_MS = 250L;
    static final long AGE_MS = 10000L;

    interface Env {
        String getProp(String key);
        void setProp(String key, String value);
        long nowMs();
        void log(String line);
    }

    private static final class AndroidEnv implements Env {
        private Method getM, setM;
        private boolean resolved;

        private void resolve() {
            if (resolved) return;
            resolved = true;
            try {
                Class<?> c = Class.forName("android.os.SystemProperties");
                getM = c.getMethod("get", String.class, String.class);
                setM = c.getMethod("set", String.class, String.class);
            } catch (Throwable t) {
                getM = null; setM = null;
            }
        }

        public String getProp(String key) {
            try {
                resolve();
                if (getM == null) return "";
                Object r = getM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return "";
            }
        }

        public void setProp(String key, String value) {
            try {
                resolve();
                if (setM != null) setM.invoke(null, key, value);
            } catch (Throwable ignored) {
            }
        }

        public long nowMs() {
            try {
                return SystemClock.elapsedRealtime();
            } catch (Throwable t) {
                return 0L;
            }
        }

        public void log(String line) {
            try {
                Log.i(TAG, line);
            } catch (Throwable ignored) {
            }
        }
    }

    static Env env = new AndroidEnv();

    private static volatile boolean on;
    private static volatile boolean detailLog;
    private static volatile LaneEngineV2.Config v2Cfg = LaneEngineV2.Config.DEFAULT;
    private static volatile long propAt = Long.MIN_VALUE;

    private static long lastWriteAt = Long.MIN_VALUE;
    private static String lastCurBody, lastNextBody;
    private static boolean ipcWritten;


    static final class CpState {
        final String app;
        final int ev, sd, bd, kmh, cpN, cpBlue;

        final int cpUse;

        final int cpLaneM;
        final long[] next;

        CpState(String app, int ev, int sd, int bd, int kmh, int cpN, int cpBlue, int cpUse, int cpLaneM, long[] next) {
            this.cpUse = cpUse;
            this.cpLaneM = cpLaneM;
            this.app = app; this.ev = ev; this.sd = sd; this.bd = bd; this.kmh = kmh; this.cpN = cpN; this.cpBlue = cpBlue; this.next = next;
        }
    }


    static final class Deduper {
        int lastEv = -1, lastSd = -1, lastBd = -1;
        int emittedMask;

        synchronized boolean take(int ev, int sd, int bd, int bucket) {
            if (bucket <= 0) return false;
            if (ev != lastEv || sd != lastSd || (lastBd > 0 && bd > lastBd + 60)) {
                lastEv = ev; lastSd = sd; emittedMask = 0;
            }
            lastBd = bd;
            int bit = bucketBit(bucket);
            if ((emittedMask & bit) != 0) return false;
            emittedMask |= bit;
            return true;
        }

        synchronized void reset() {
            lastEv = -1; lastSd = -1; lastBd = -1; emittedMask = 0;
        }

        private static int bucketBit(int b) {
            return b == 40 ? 1 : b == 70 ? 2 : b == 150 ? 4 : 8;
        }
    }

    private static final Deduper DEDUP_A = new Deduper();
    private static final Deduper DEDUP_B = new Deduper();
    private static final LaneEngineV2.Session V2_A = new LaneEngineV2.Session();
    private static final LaneEngineV2.Session V2_B = new LaneEngineV2.Session();

    private CpShadow() {
    }

    static boolean refresh() {
        try {
            long now = env.nowMs();
            if (propAt == Long.MIN_VALUE || now - propAt >= PROP_MS || now < propAt) {
                propAt = now;
                boolean wasOn = on;
                on = "1".equals(env.getProp(PROP_ON));
                if (on) {
                    detailLog = "1".equals(env.getProp(PROP_LOG));
                    v2Cfg = LaneEngineV2.Config.parse(env.getProp(LaneEngineV2.PROP_CFG));
                    LaneEngineV2.switches(env.getProp(StockLanes.PROP_PAINT_OFF), env.getProp(StockLanes.PROP_AGAIN_OFF), env.getProp(LaneEngineV2.PROP_AGAIN_CFG));
                    LaneEngineV2.ext(env.getProp(LaneEngineV2.PROP_EXT));
                } else {
                    detailLog = false;
                    if (wasOn) clearIpc();
                }
            }
            return on;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean isOn() { return refresh(); }

    static boolean isDetailLog() { return detailLog; }

    static LaneEngineV2.Config config() { return v2Cfg; }


    public static boolean isTargetApp(String app) {
        return "tmap".equals(app) || "x51ada357".equals(app) || "x06e80903".equals(app) || "naver-maps".equals(app);
    }


    public static int bucket(int bd) {
        if (bd <= 0) return 0;
        if (bd <= 50) return 40;
        if (bd <= 95) return 70;
        if (bd <= 180) return 150;
        return 300;
    }


    public static int extractBlueMask(byte[] f, int n) {
        if (f == null || f.length < StockLanes.FRAME_MIN || n <= 0) return 0;
        int m = 0;
        int lim = Math.min(n, StockLanes.MAX_LANES);
        for (int k = 0; k < lim; k++) {
            int st = f[3 + k] & 0xff;
            for (int j = 0; j < 3; j++) {
                if (((st >> (2 * j)) & 3) == 2) {
                    m |= 1 << k;
                    break;
                }
            }
        }
        return m;
    }


    static int usableMask(byte[] f, int n) {
        int m = 0;
        for (int k = 0; k < n; k++) {
            int st = f[3 + k] & 0xff;
            for (int j = 0; j < 3; j++) {
                int c = (st >> (2 * j)) & 3;
                if (c == 1 || c == 2) m |= 1 << k;
            }
        }
        return m;
    }


    static int appRec(int blue, int usable, int n) {
        return blue != 0 ? blue : usable != (1 << n) - 1 ? usable : 0;
    }


    static byte[] allWhite(byte[] f, int n) {
        byte[] w = StockLanes.white(f);
        for (int k = 0; k < n; k++) {
            int st = w[3 + k] & 0xff;
            for (int j = 0; j < 3; j++) if (((st >> (2 * j)) & 3) == 3) st = (st & ~(3 << (2 * j))) | (1 << (2 * j));
            w[3 + k] = (byte) st;
        }
        return w;
    }





    static String score(int n, int use, int pick, int grey) {
        int all = (1 << n) - 1, not = all & ~use, g = grey & ~pick & all;
        return Integer.bitCount(use) + ";" + Integer.bitCount(use & g) + ";" + Integer.bitCount(not) + ";" + Integer.bitCount(not & ~g & ~pick)
                + ";" + ((pick & not) != 0 ? 1 : 0);
    }


    static String branch(String why) {
        String w = why == null ? "" : why.startsWith("v2/") ? why.substring(3) : why;
        String[] a = w.split("/");
        String b = a[0];
        if (b.equals("turn") || b.equals("turn-any") || b.equals("straight") || b.equals("uturn") || b.equals("exit") || b.equals("fork")) b = a.length > 1 ? a[1] : "all";
        else if (b.endsWith("-noside")) b = "noside";
        return b.length() == 0 || b.length() > 16 ? "other" : b;
    }





    public static String classify(int cpN, int ourN, int cpBlue, int ourPick) {
        if (cpN <= 0 || ourN <= 0 || cpN != ourN || cpBlue == 0) return "nocmp";
        if (ourPick == 0) return "none";
        if (ourPick == cpBlue) return "exact";
        int inter = ourPick & cpBlue;
        if (inter == 0) return "miss";
        if (inter == cpBlue) return "wide";
        if (inter == ourPick) return "narrow";
        return "part";
    }


    public static int[] cpTypeToAa(int cpType) {
        switch (cpType) {
            case 1: case 20: return new int[] { StockLanes.EV_TURN, StockLanes.LEFT };
            case 2: case 21: return new int[] { StockLanes.EV_TURN, StockLanes.RIGHT };
            case 47: return new int[] { StockLanes.EV_SHARP, StockLanes.LEFT };
            case 48: return new int[] { StockLanes.EV_SHARP, StockLanes.RIGHT };
            case 49: return new int[] { StockLanes.EV_SLIGHT, StockLanes.LEFT };
            case 50: return new int[] { StockLanes.EV_SLIGHT, StockLanes.RIGHT };
            case 13: case 52: return new int[] { StockLanes.EV_FORK, StockLanes.LEFT };
            case 14: case 53: return new int[] { StockLanes.EV_FORK, StockLanes.RIGHT };
            case 22: return new int[] { StockLanes.EV_OFF_RAMP, StockLanes.LEFT };
            case 23: return new int[] { StockLanes.EV_OFF_RAMP, StockLanes.RIGHT };
            case 3: return new int[] { StockLanes.EV_STRAIGHT, 0 };
            case 4: case 18: case 26: return new int[] { StockLanes.EV_UTURN, StockLanes.LEFT };
            case 6: return new int[] { StockLanes.EV_ROUND, 0 };
            case 9: return new int[] { StockLanes.EV_ON_RAMP, 0 };
            case 5: return new int[] { StockLanes.EV_MERGE, 0 };
            default: return null;
        }
    }


    static String compactArrows(byte[] f, int n) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < n && k < StockLanes.MAX_LANES; k++) {
            if (k > 0) b.append(',');
            int st = f[3 + k] & 0xff;
            boolean any = false;
            for (int j = 0; j < 3; j++) {
                int c = (st >> (2 * j)) & 3;
                if (c == 0 || c == 3) continue;
                int g = StockLanes.glyph(f[19 + 3 * k + j] & 0xff);
                b.append(g);
                any = true;
            }
            if (!any) b.append('0');
        }
        return b.toString();
    }


    public static synchronized void clearIpc() {
        try {
            DEDUP_A.reset();
            V2_A.reset();
            if (!ipcWritten) return;
            ipcWritten = false;
            lastCurBody = null;
            lastNextBody = null;
            lastWriteAt = Long.MIN_VALUE;
            env.setProp(KEY_CPCUR, "");
            env.setProp(KEY_CPNEXT, "");
        } catch (Throwable ignored) {
        }
    }





    public static void onCarPlayFrame(byte[] frame, String app, int curType, int bd, int nextType, int nextGap, int kmh) {
        onCarPlayFrame(frame, app, curType, bd, nextType, nextGap, kmh, -1);
    }


    public static void onCarPlayFrame(byte[] frame, String app, int curType, int bd, int nextType, int nextGap, int kmh, int cpLaneM) {
        try {
            if (!refresh()) return;
            if (!isTargetApp(app) || frame == null || frame.length < StockLanes.FRAME_MIN) return;
            int n = frame[1] & 0xff;
            if (n <= 0 || n > StockLanes.MAX_LANES) return;
            int use = usableMask(frame, n);
            int cpBlue = appRec(extractBlueMask(frame, n), use, n);
            if (cpBlue == 0) return;
            int[] cur = cpTypeToAa(curType);
            if (cur == null) return;
            int[] nxAa = nextType >= 0 ? cpTypeToAa(nextType) : null;
            long[] next = nxAa != null && nextGap >= 0 ? new long[] { nxAa[0], nxAa[1], (long) bd + nextGap } : null;
            int gap = nxAa != null && nextGap >= 0 ? nextGap : -1;
            int lm = (cpLaneM >= 0 && cpLaneM <= 50000) ? cpLaneM : -1;

            long now = env.nowMs();
            publishIpc(now, app, cur[0], cur[1], bd, kmh, n, cpBlue, use, lm, nxAa, gap);

            int b = bucket(bd);
            if (!DEDUP_A.take(cur[0], cur[1], bd, b)) return;

            byte[] white = allWhite(frame, n);
            StockLanes.Rec r1 = StockLanes.rule(white, n, cur, next, gap, bd,
                    StockLanes.NEAR_DEFAULT, StockLanes.NEARX_DEFAULT, StockLanes.FAR_DEFAULT, StockLanes.FARX_DEFAULT);
            LaneEngineV2.Out o2 = V2_A.eval(white, n, cur, next, gap, bd, kmh, -1, now, v2Cfg, 0);
            String v1Res = classify(n, n, cpBlue, r1.pick);
            String v2Res = classify(n, n, cpBlue, o2.rec.pick);

            emit("A", app, b, n, n, white, cur, bd, nxAa, gap, kmh, -1, cpBlue, use, lm, null, null, null, r1, o2, v1Res, v2Res);
        } catch (Throwable ignored) {
        }
    }

    private static synchronized void publishIpc(long now, String app, int ev, int sd, int bd, int kmh, int cpN, int cpBlue, int cpUse, int cpLaneM, int[] nxAa, int gap) {
        if (now <= 0) return;
        if (lastWriteAt != Long.MIN_VALUE && now >= lastWriteAt && now - lastWriteAt < MIN_WRITE_MS) return;
        String baseBody = app + ";" + ev + ";" + sd + ";" + bd + ";" + kmh + ";" + cpN + ";" + cpBlue + ";" + cpUse;
        String curBody = baseBody;
        if (cpLaneM >= 0) {
            String withLm = baseBody + ";" + cpLaneM;
            if (("1;" + now + ";" + withLm).length() <= 91) curBody = withLm;
        }
        String nextBody = nxAa != null && gap >= 0 ? (nxAa[0] + ";" + nxAa[1] + ";" + gap) : "";
        if (curBody.equals(lastCurBody) && nextBody.equals(lastNextBody) && lastWriteAt != Long.MIN_VALUE && now - lastWriteAt < 3000L) {
            return;
        }
        String curFull = "1;" + now + ";" + curBody;
        if (curFull.length() > 91) return;
        env.setProp(KEY_CPCUR, curFull);
        env.setProp(KEY_CPNEXT, nextBody.length() > 0 ? ("1;" + now + ";" + nextBody) : "");
        lastCurBody = curBody;
        lastNextBody = nextBody;
        lastWriteAt = now;
        ipcWritten = true;
    }


    static CpState readIpc(long now) {
        String raw = env.getProp(KEY_CPCUR);
        if (raw == null || raw.length() == 0 || raw.length() > 91) return null;
        String[] a = raw.split(";", -1);
        if (a.length < 9 || !"1".equals(a[0])) return null;
        try {
            long at = Long.parseLong(a[1]);
            long age = now - at;
            if (at <= 0 || age < 0 || age > AGE_MS) return null;
            String app = a[2];
            if (!isTargetApp(app)) return null;
            int ev = Integer.parseInt(a[3]);
            int sd = Integer.parseInt(a[4]);
            int bd = Integer.parseInt(a[5]);
            int kmh = Integer.parseInt(a[6]);
            int cpN = Integer.parseInt(a[7]);
            int cpBlue = Integer.parseInt(a[8]);
            int cpUse = a.length > 9 ? Integer.parseInt(a[9]) : -1;
            int cpLaneM = -1;
            if (a.length > 10 && a[10].length() > 0) {
                int v = Integer.parseInt(a[10]);
                if (v >= 0 && v <= 50000) cpLaneM = v;
            }
            long[] next = null;
            String nraw = env.getProp(KEY_CPNEXT);
            if (nraw != null && nraw.length() > 0 && nraw.length() <= 91) {
                String[] na = nraw.split(";", -1);
                if (na.length >= 5 && "1".equals(na[0])) {
                    long nat = Long.parseLong(na[1]);
                    long nage = now - nat;
                    if (nat > 0 && nage >= 0 && nage <= AGE_MS) {
                        int nev = Integer.parseInt(na[2]);
                        int nsd = Integer.parseInt(na[3]);
                        int gap = Integer.parseInt(na[4]);
                        if (gap >= 0) next = new long[] { nev, nsd, (long) bd + gap, gap };
                    }
                }
            }
            return new CpState(app, ev, sd, bd, kmh, cpN, cpBlue, cpUse, cpLaneM, next);
        } catch (Throwable t) {
            return null;
        }
    }


    public static String distErrBucket(int dm, int refM) {
        if (dm < 0 || refM < 0) return "nodm";
        int d = Math.abs(dm - refM);
        if (d <= 20) return "d20";
        if (d <= 50) return "d50";
        if (d <= 100) return "d100";
        return "dfar";
    }






    public static void onStockFrameDuringCarPlay(byte[] stockFrame, int dm, int nearM, int nearXM, int farM, int farXM, int dSameM, int dPassM, int dKmM) {
        try {
            if (!refresh()) return;
            long now = env.nowMs();
            CpState cp = readIpc(now);
            if (cp == null) return;
            int b = bucket(cp.bd);
            if (!DEDUP_B.take(cp.ev, cp.sd, cp.bd, b)) return;

            if (stockFrame == null || !StockLanes.isLaneFrame(stockFrame) || StockLanes.isToll(stockFrame)) {
                env.log("SLSH: path=B eng=v1 app=" + cp.app + " b=" + b + " r=nostock");
                env.log("SLSH: path=B eng=v2 app=" + cp.app + " b=" + b + " r=nostock");
                return;
            }
            int n = stockFrame[1] & 0xff;
            if (n <= 0 || n > StockLanes.MAX_LANES) {
                env.log("SLSH: path=B eng=v1 app=" + cp.app + " b=" + b + " r=nostock");
                env.log("SLSH: path=B eng=v2 app=" + cp.app + " b=" + b + " r=nostock");
                return;
            }
            byte[] white = StockLanes.white(stockFrame);
            int[] cur = new int[] { cp.ev, cp.sd };
            int gap = cp.next != null ? (int) cp.next[3] : -1;
            long[] next = cp.next != null ? new long[] { cp.next[0], cp.next[1], cp.next[2] } : null;

            StockLanes.Rec r1 = StockLanes.rule(white, n, cur, next, gap, cp.bd, nearM, nearXM, farM, farXM, dm, dSameM, dPassM, dKmM);
            LaneEngineV2.Out o2 = V2_B.eval(white, n, cur, next, gap, cp.bd, cp.kmh, dm, now, v2Cfg, Math.max(0, cp.bd));
            String v1Res = classify(cp.cpN, n, cp.cpBlue, r1.pick);
            String v2Res = classify(cp.cpN, n, cp.cpBlue, o2.rec.pick);


            int refM = cp.cpLaneM >= 0 ? cp.cpLaneM : cp.bd;
            String dSrc = cp.cpLaneM >= 0 ? "lane" : "turn";
            int sameLim = dSameM + ((refM >= StockLanes.KM || dm >= StockLanes.KM) ? dKmM : 0);
            boolean sameJ = dm >= 0 && refM >= 0 && Math.abs(refM - dm) <= sameLim;
            String dMode = dm < 0 ? "off" : sameJ ? "phone" : "stock";
            String dErr = distErrBucket(dm, refM);

            int[] nxArr = cp.next != null ? new int[] { (int) cp.next[0], (int) cp.next[1] } : null;
            emit("B", cp.app, b, n, cp.cpN, white, cur, cp.bd, nxArr, gap, cp.kmh, dm, cp.cpBlue, cp.cpUse, cp.cpLaneM, dSrc, dMode, dErr, r1, o2, v1Res, v2Res);
            env.log("SLSHD: app=" + cp.app + " b=" + b + " src=" + dSrc + " m=" + dMode + " err=" + dErr);
        } catch (Throwable ignored) {
        }
    }

    private static void emit(String path, String app, int b, int n, int cpN, byte[] white, int[] cur, int bd,
                             int[] nx, int gap, int kmh, int dm, int cpBlue, int cpUse, int cpLaneM,
                             String dSrc, String dMode, String dErr, StockLanes.Rec r1, LaneEngineV2.Out o2,
                             String v1Res, String v2Res) {
        StockLanes.Rec r2 = o2.rec;
        boolean same = n == cpN && cpUse >= 0;
        env.log("SLSH: path=" + path + " eng=v1 app=" + app + " b=" + b + " r=" + v1Res + (same ? " u=" + score(n, cpUse, r1.pick, 0) : "") + " br=" + branch(r1.why));
        env.log("SLSH: path=" + path + " eng=v2 app=" + app + " b=" + b + " r=" + v2Res + (same ? " u=" + score(n, cpUse, r2.pick, o2.elimMask) : "") + " br=" + branch(r2.why));
        if (detailLog) {
            String extra = (cpLaneM >= 0 ? " lm=" + cpLaneM : "") + (dSrc != null ? " d=" + dSrc + "/" + dMode + "/" + dErr : "");
            env.log("EVT sl-sh path=" + path + " app=" + app + " b=" + b
                    + " n=" + n + " cpn=" + cpN + " arrows=" + compactArrows(white, n)
                    + " cur=" + cur[0] + "/" + cur[1] + "/" + bd
                    + " next=" + (nx == null ? "none" : nx[0] + "/" + nx[1] + "/" + gap)
                    + " kmh=" + kmh + " dm=" + dm + " cp=" + cpBlue + "/" + cpUse
                    + " v1=" + r1.pick + "/" + r1.why + " v2=" + r2.pick + "/" + r2.why
                    + " r1=" + v1Res + " r2=" + v2Res + " g=" + o2.elimMask + extra);
        }
    }


    static void resetForTest() {
        propAt = Long.MIN_VALUE;
        on = false;
        detailLog = false;
        v2Cfg = LaneEngineV2.Config.DEFAULT;
        lastWriteAt = Long.MIN_VALUE;
        lastCurBody = null;
        lastNextBody = null;
        ipcWritten = false;
        DEDUP_A.reset();
        DEDUP_B.reset();
        V2_A.reset();
        V2_B.reset();
    }
}
