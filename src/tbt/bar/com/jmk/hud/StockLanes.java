package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */




















public final class StockLanes {
    private static final String TAG = "JMKHUD";

    static final String KEY_CUR = "sys.jmk.hud.aacur";

    static final String KEY_NEXT = "sys.jmk.hud.aanext";

    public static final String PROP_ON = "persist.gen5w.hud.slanes.on";
    static final int FRAME_MIN = 81;
    static final int MAX_LANES = 8;
    static final long PHONE_LANES_MS = 120000L;

    public static final String PROP_REC = "persist.gen5w.hud.slanes.rec";

    public static final String PROP_NEAR = "persist.gen5w.hud.slnear";

    public static final String PROP_NEARX = "persist.gen5w.hud.slnearx";
    static final int NEAR_DEFAULT = 500, NEARX_DEFAULT = 1000;

    public static final String PROP_FAR = "persist.gen5w.hud.slfar";

    public static final String PROP_FARX = "persist.gen5w.hud.slfarx";
    static final int FAR_DEFAULT = 300, FARX_DEFAULT = 1000;




    public static final String PROP_DIST_OFF = "persist.gen5w.hud.sldist.off";


    public static final String PROP_DSAME = "persist.gen5w.hud.sldsame";

    public static final String PROP_DPASS = "persist.gen5w.hud.sldpass";

    public static final String PROP_DKM = "persist.gen5w.hud.sldkm";





    public static final String PROP_PAINT_OFF = "persist.gen5w.hud.slpaint.off";




    public static final String PROP_AGAIN_OFF = "persist.gen5w.hud.slagain.off";
    static final int DSAME_DEFAULT = 40, DPASS_DEFAULT = 70, DKM_DEFAULT = 150;

    static final int T_REMAIN = 0x17e6, JUMP_M = 30, KM = 1000;
    static final long PAIR_MS = 2000L;

    static final double V_MAX = 60.0;

    static final long AGE_MS = 15000L;
    private static final long PROP_MS = 1000L;
    private static final int LOGS_MAX = 60;
    private static final long LOG_WINDOW_MS = 300000L;


    static final class Hint {
        final String role;
        final int n;
        final long laneAgeMs;

        final int bt, bd;

        Hint(String role, int n, long laneAgeMs) {
            this(role, n, laneAgeMs, 0, 0);
        }

        Hint(String role, int n, long laneAgeMs, int bt, int bd) {
            this.role = role;
            this.n = n;
            this.laneAgeMs = laneAgeMs;
            this.bt = bt;
            this.bd = bd;
        }
    }

    interface Env {
        String getProp(String key);
        int role();
        Hint phone();

        long[] cur();

        long[] next();
        long nowMs();
        void log(String line);
    }

    private static final class AndroidEnv implements Env {
        private Method getM;
        private boolean resolved;
        private Method phoneM, nowM;
        private Field roleF, nF, ltF, btF, bdF;
        private boolean hintResolved;

        public String getProp(String key) {
            try {
                if (!resolved) {
                    resolved = true;
                    getM = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                }
                if (getM == null) return "";
                Object r = getM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return "";
            }
        }

        public int role() {
            return ownerOf(MainOwner.activeRole());
        }


        public Hint phone() {
            try {
                if (!hintResolved) {
                    hintResolved = true;
                    Class<?> g = Class.forName("com.leafia.kr.LeafiaGuide");
                    Class<?> h = Class.forName("com.leafia.kr.LeafiaGuide$Hint");
                    phoneM = g.getDeclaredMethod("phone");
                    nowM = g.getDeclaredMethod("now");
                    roleF = h.getDeclaredField("role");
                    nF = h.getDeclaredField("n");
                    ltF = h.getDeclaredField("lt");
                    phoneM.setAccessible(true);
                    nowM.setAccessible(true);
                    roleF.setAccessible(true);
                    nF.setAccessible(true);
                    ltF.setAccessible(true);
                    try {
                        btF = h.getDeclaredField("bt");
                        bdF = h.getDeclaredField("bd");
                        btF.setAccessible(true);
                        bdF.setAccessible(true);
                    } catch (Throwable t) {
                        btF = null;
                        bdF = null;
                    }
                }
                if (phoneM == null || nowM == null || roleF == null || nF == null || ltF == null) return null;
                Object x = phoneM.invoke(null);
                if (x == null) return null;
                long now = ((Long) nowM.invoke(null)).longValue();
                long lt = ltF.getLong(x);
                Object role = roleF.get(x);
                int bt = btF == null || bdF == null ? 0 : btF.getInt(x);
                int bd = btF == null || bdF == null ? 0 : bdF.getInt(x);
                return new Hint(role == null ? "" : String.valueOf(role), nF.getInt(x), lt > 0 && now >= lt ? now - lt : Long.MAX_VALUE, bt, bd);
            } catch (Throwable t) {
                return null;
            }
        }

        public long[] cur() {
            try {
                return parseRec(getProp(KEY_CUR), nowMs());
            } catch (Throwable t) {
                return null;
            }
        }

        public int curKmh() {
            try {
                return parseKmh(getProp(KEY_CUR));
            } catch (Throwable t) {
                return -1;
            }
        }

        public long[] next() {
            try {
                return parseRec(getProp(KEY_NEXT), nowMs());
            } catch (Throwable t) {
                return null;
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
            Log.i(TAG, line);
        }
    }

    private static Method winsM;
    private static boolean winsAsked;





    static int ownerOf(int role) {
        if (role == MainOwner.ROLE_NONE) return role;
        try {
            if (!winsAsked) {
                winsAsked = true;
                winsM = Class.forName("com.jmk.hud.NaviPri").getMethod("stockWins");
            }
            if (winsM != null && Boolean.TRUE.equals(winsM.invoke(null))) return MainOwner.ROLE_NONE;
        } catch (Throwable t) {

        }
        return role;
    }

    static Env env = new AndroidEnv();

    private static final ThreadLocal<byte[]> KEPT = new ThreadLocal<byte[]>();
    private static volatile boolean on;
    private static volatile boolean rec;
    private static volatile boolean v2On, v2Grey;
    private static volatile LaneEngineV2.Config v2Cfg = LaneEngineV2.Config.DEFAULT;
    private static final LaneEngineV2.Session V2_LIVE = new LaneEngineV2.Session();
    private static volatile int nearM = NEAR_DEFAULT, nearXM = NEARX_DEFAULT, farM = FAR_DEFAULT, farXM = FARX_DEFAULT;
    private static volatile boolean distOff;
    private static volatile int dSameM = DSAME_DEFAULT, dPassM = DPASS_DEFAULT, dKmM = DKM_DEFAULT;

    private static int dM = -1;
    private static long dAt = Long.MIN_VALUE;
    private static String dRaw = "";
    private static boolean dMetric, dJump;
    private static double dV;
    private static volatile long propAt = Long.MIN_VALUE;
    private static volatile boolean shown;
    private static volatile String lastBlock;
    private static int logs;
    private static long logWindow = Long.MIN_VALUE;
    private static long passed;

    private StockLanes() {
    }


    static boolean on() {
        try {
            long now = env.nowMs();
            if (propAt == Long.MIN_VALUE || now - propAt >= PROP_MS || now < propAt) {
                propAt = now;
                on = "1".equals(env.getProp(PROP_ON));
                if (on) {
                    LaneEngineV2.switches(env.getProp(PROP_PAINT_OFF), env.getProp(PROP_AGAIN_OFF), env.getProp(LaneEngineV2.PROP_AGAIN_CFG));
                    LaneEngineV2.rslip(env.getProp(LaneEngineV2.PROP_RSLIP_OFF), env.getProp(LaneEngineV2.PROP_RSLIP_M));
                    LaneEngineV2.ext(env.getProp(LaneEngineV2.PROP_EXT));
                    rec = "1".equals(env.getProp(PROP_REC));
                    nearM = near(env.getProp(PROP_NEAR), NEAR_DEFAULT);
                    nearXM = near(env.getProp(PROP_NEARX), NEARX_DEFAULT);
                    farM = near(env.getProp(PROP_FAR), FAR_DEFAULT);
                    farXM = near(env.getProp(PROP_FARX), FARX_DEFAULT);
                    distOff = "1".equals(env.getProp(PROP_DIST_OFF));
                    dSameM = near(env.getProp(PROP_DSAME), DSAME_DEFAULT);
                    dPassM = near(env.getProp(PROP_DPASS), DPASS_DEFAULT);
                    dKmM = near(env.getProp(PROP_DKM), DKM_DEFAULT);
                    StockHold.config(env.getProp(StockHold.PROP));
                    StockHold.configExt(env.getProp(StockHold.PROP_CFG));
                    StockHold.configTurn(env.getProp(StockHold.PROP_TURN_OFF));
                    StockHold.configTurnCfg(env.getProp(StockHold.PROP_TURN_CFG));
                    StockLaneDist.config(env.getProp(StockLaneDist.PROP_OFF));
                    StockLaneDist.configCfg(env.getProp(StockLaneDist.PROP_CFG));
                    v2On = "1".equals(env.getProp(LaneEngineV2.PROP_ON));
                    v2Grey = v2On && "1".equals(env.getProp(LaneEngineV2.PROP_GREY));
                    v2Cfg = v2On ? LaneEngineV2.Config.parse(env.getProp(LaneEngineV2.PROP_CFG)) : LaneEngineV2.Config.DEFAULT;
                }
            }
            return on;
        } catch (Throwable t) {
            return false;
        }
    }


    public static void keep(byte[] frame) {
        if (!on() && !shown && !CpShadow.isOn() && !StockHold.busy()) return;
        try {
            KEPT.set(frame);
        } catch (Throwable t) {

        }
    }





    public static void remain(int type, int[] v) {
        if (type != T_REMAIN) return;
        try {
            long now = env.nowMs();
            if ((on() && rec && !distOff) || CpShadow.isOn()) {
                remainAt(v, now);
            }
            if (on() && StockLaneDist.on()) {
                StockLaneDist.onStockRemain(StockHold.lastClusterObj(), stockMetres(v), now, StockHold.currentSlot());
            }
        } catch (Throwable t) {

        }
    }





    private static final int[][] UNIT_STEP = { { 1, 0 }, { KM, KM / 10 } };

    static final int WHOLE_TOP = 0xffff;





    static int stockMetres(int[] remainDis) {
        if (remainDis == null || remainDis.length < 4) return -1;
        int whole = remainDis[0], unit = remainDis[1], tenths = remainDis[2], tollMark = remainDis[3];
        if (unit < 0 || unit >= UNIT_STEP.length) return -1;
        int perWhole = UNIT_STEP[unit][0], perTenth = UNIT_STEP[unit][1];
        boolean tenthsFit = perTenth == 0 ? tenths == 0 : tenths >= 0 && tenths < 10;
        boolean plain = tollMark == 0 && whole >= 0 && whole < WHOLE_TOP;
        return tenthsFit && plain ? whole * perWhole + tenths * perTenth : -1;
    }

    static synchronized void remainAt(int[] v, long now) {
        int m = stockMetres(v);
        dRaw = v == null ? "null" : v.length >= 4 ? v[0] + "/" + v[1] + "/" + v[2] + "/" + v[3] : "len" + v.length;
        boolean metric = m >= 0 && v[1] == 0;
        if (m < 0) {
            dJump = false;
            dV = 0;
        } else if (dM >= 0 && m > dM + JUMP_M) {
            dJump = !LaneEngineV2.perPicture;
            dV = 0;
        } else {
            if (dM >= 0 && dMetric && metric && dAt != Long.MIN_VALUE) {
                long dt = now - dAt;
                if (dt >= 200 && dt <= 3000) {
                    double s = (dM - m) * 1000.0 / dt;
                    if (s >= 0 && s <= V_MAX) dV = s;
                }
            }
            dJump = false;
        }
        dM = m;
        dAt = now;
        dMetric = metric;
    }


    static synchronized int distAt(long now, StringBuilder log) {
        if (dAt == Long.MIN_VALUE) {
            log.append("none");
            return -1;
        }
        long age = now - dAt;
        log.append(dRaw).append(" age=").append(age).append("ms");
        if (age < 0 || age > PAIR_MS) {
            log.append(" old");
            return -1;
        }
        if (dM < 0) {
            log.append(" unk");
            return -1;
        }
        if (dJump) {
            log.append(" jump");
            return -1;
        }
        int c = (int) Math.max(0L, Math.round(dM - dV * age / 1000.0));
        log.append(" m=").append(dM).append(" v=").append(Math.round(dV * 10) / 10.0).append(" now=").append(c).append("(hyp)");
        return c;
    }


    public static byte[] gate(Object cluster, byte[] gated, boolean proj) {
        if (gated != null) StockHold.theirs();
        boolean on = on();
        boolean sh = CpShadow.isOn();
        boolean busy = StockHold.busy();
        if (!on && !shown && !sh && !busy) return gated;
        try {
            byte[] f = KEPT.get();
            KEPT.set(null);
            if (env.role() == MainOwner.ROLE_CP) StockLaneDist.onTheirs();
            if (busy || (StockHold.enabled() && (on || shown) && env.role() != MainOwner.ROLE_CP)) {
                try {
                    return StockHold.gate(cluster, gated, proj, on, f);
                } catch (Throwable t) {
                    StockHold.fail(t);
                }
            }
            byte[] r = answer(on, sh, gated, proj, f);
            if (on && !sh && gated == null && proj && f != null && isLaneFrame(f) && StockLaneDist.on()) {
                if (r != null && (r[1] & 0xff) > 0) {
                    Hint h = env.phone();
                    long nowMs = env.nowMs();
                    int dm = rec && !distOff ? distAt(nowMs, new StringBuilder()) : StockLaneDist.latestStockM(nowMs);
                    long dAtMs = rec && !distOff ? sectionSaid() : StockLaneDist.latestStockAt();
                    boolean early = lastEarly();
                    StockLaneDist.onPicture(cluster, f, h != null ? h.bd : -1, dm, dAtMs, isSameJunction(h, dm, early), early, nowMs);
                } else if (r != null && (r[1] & 0xff) == 0) {
                    StockLaneDist.onClear(cluster, StockHold.OURS);
                }
            }
            return r;
        } catch (Throwable t) {
            return gated;
        }
    }


    static byte[] answer(boolean on, boolean sh, byte[] gated, boolean proj, byte[] f) {
        return answer(on, sh, gated, proj, f, -1);
    }


    static byte[] answer(boolean on, boolean sh, byte[] gated, boolean proj, byte[] f, int prevCame) {
        try {


            if (sh && proj && env.role() == MainOwner.ROLE_CP) {
                StringBuilder sdl = new StringBuilder();
                int sdm = distAt(env.nowMs(), sdl);
                CpShadow.onStockFrameDuringCarPlay(f, sdm, nearM, nearXM, farM, farXM, dSameM, dPassM, dKmM);
                return gated;
            }
            if (!on && !shown) return gated;
            if (gated != null || f == null || !proj) return gated;
            int role = env.role();
            if (role != MainOwner.ROLE_AA) {
                if (on) block("role=" + role);
                return gated;
            }
            Hint h = env.phone();
            if (!phoneHasNoLanes(h)) {
                if (on) block(hintBlockWhy(h));
                return gated;
            }
            if (!isLaneFrame(f)) {
                if (on) block("frame=len" + f.length + ":h" + (f.length > 0 ? Integer.toHexString(f[0] & 0xff) : "-"));
                return gated;
            }
            return prevCame > 0 ? frame(f, on, h, MEASURED, prevCame, false) : frame(f, on, h);
        } catch (Throwable t) {
            return gated;
        }
    }


    static byte[] frame(byte[] f, boolean on, Hint h) {
        return frame(f, on, h, MEASURED);
    }


    static final int MEASURED = -1, NO_COLOUR = -2;


    static byte[] frame(byte[] f, boolean on, Hint h, int section) {
        return frame(f, on, h, section, -1);
    }


    static byte[] frame(byte[] f, boolean on, Hint h, int section, int cameM) {
        return frame(f, on, h, section, cameM, true);
    }


    static byte[] frame(byte[] f, boolean on, Hint h, int section, int cameM, boolean relook) {
        final byte[] gated = null;
        try {
            int n = f[1] & 0xff;
            if (n == 0) {
                if (!clearShown()) return gated;
                V2_LIVE.reset();
                lastBlock = null;
                line("SLanes: stock clear passed");
                return f;
            }
            if (!on) return gated;
            if (n > MAX_LANES) {
                block("frame=n" + n);
                return gated;
            }
            if (isToll(f)) {
                block("toll");
                return gated;
            }
            byte[] w = white(f);
            long[] cu = rec ? env.cur() : null;
            long[] nx = rec ? env.next() : null;
            int[] cm = matched(cu, h.bt);
            long[] nf = fresh(nx);
            int gap = gap(cu, nf, h.bd);
            StringBuilder dl = new StringBuilder();
            int dm = -1;
            if (!rec) dl.append("-");
            else if (section >= 0 || (relook && cameM >= 0)) {
                dm = section;
                dl.append(cameM < 0 ? "again now=" : "nearer came=" + cameM + " now=").append(dm).append("(hyp)");
            } else if (distOff) dl.append("off");
            else dm = distAt(env.nowMs(), dl);
            Rec r;
            if (!rec || section == NO_COLOUR) {
                r = new Rec(0, 0, 0, rec ? "again-dist-gap" : "off");
                paint(w, n, r);
            } else if (v2On) {
                int kmh = curKmh();
                LaneEngineV2.Out o2 = V2_LIVE.eval(w, n, cm, nf, gap, h.bd, kmh, dm, env.nowMs(), v2Cfg, cameM < 0 ? h.bd : cameM);
                r = o2.rec;
                LaneEngineV2.paintV2(w, n, r, o2.elimMask, v2Grey);
            } else {
                r = rule(w, n, cm, nf, gap, h.bd, nearM, nearXM, farM, farXM, dm, dSameM, dPassM, dKmM);
                paint(w, n, r);
            }
            EARLY.set(isEarly(r.why));
            SLIP.set(isRslip(r.why));
            RANK.set(rank(r));
            markShown();
            lastBlock = null;
            line("SLanes: stock lanes " + (r.pick == 0 ? "white" : "rec") + " n=" + n + " st=" + statuses(f, n) + " -> " + statuses(w, n)
                    + " cur=" + (cm == null ? "none" : cm[0] + "/" + cm[1]) + " far=" + h.bt + "/" + h.bd + "m"
                    + " next=" + (nf == null ? "none" : nf[0] + "/" + nf[1] + "/" + nf[2] + "m") + " gap=" + (gap < 0 ? "?" : gap + "m(hyp)")
                    + " dist=" + dl + " cand=" + lanes(r.cand) + " pick=" + lanes(r.pick) + " why=" + r.why + strange(f, n));
            return w;
        } catch (Throwable t) {
            return gated;
        }
    }


    private static String hintBlockWhy(Hint h) {
        if (h == null) return "hint=null";
        if (!"aa".equals(h.role)) return "hint=role:" + (h.role == null || h.role.length() == 0 ? "-" : h.role);
        if (h.n > 0) return "hint=n:" + h.n;
        return "hint=recent";
    }


    private static void block(String why) {
        if (why.equals(lastBlock)) return;
        lastBlock = why;
        line("SLanes: gate blocked " + why);
    }


    static boolean phoneHasNoLanes(Hint h) {
        return h != null && "aa".equals(h.role) && h.n <= 0 && h.laneAgeMs >= PHONE_LANES_MS;
    }


    static boolean isLaneFrame(byte[] f) {
        return f != null && f.length >= FRAME_MIN && (f[0] & 0xff) == 0xf1;
    }


    static boolean isToll(byte[] f) {
        for (int i = 75; i <= 79; i++) if (f[i] != 0) return true;
        return false;
    }




    static final class Rec {
        final int cand, pick, arrows;
        final String why;

        Rec(int cand, int pick, int arrows, String why) {
            this.cand = cand;
            this.pick = pick;
            this.arrows = arrows;
            this.why = why;
        }
    }


    static final int EV_NAME_CHANGE = 2, EV_SLIGHT = 3, EV_TURN = 4, EV_SHARP = 5, EV_UTURN = 6, EV_ON_RAMP = 7, EV_OFF_RAMP = 8, EV_FORK = 9, EV_MERGE = 10,
            EV_ROUND_ENTER = 11, EV_ROUND_EXIT = 12, EV_ROUND = 13, EV_STRAIGHT = 14, EV_DESTINATION = 19, LEFT = 1, RIGHT = 2;

    static final int A_ST = 1 << 1, A_SLR = 1 << 2, A_R = 1 << 3, A_SHR = 1 << 4, A_UT = 1 << 5, A_SHL = 1 << 6, A_L = 1 << 7, A_SLL = 1 << 8;


    static final int[] GLYPH_CLASS = {
        0, 1, 2, 3, 4, 5, 6, 7, 8,
        1, 5, 6, 7, 8, 7, 8, 1, 4, 3, 2,
        0, 2, 1, 0, 3, 4, 5, 6, 7, 0, 8,
        7, 3, 2,
    };

    static int glyph(int id) {
        return id >= 0 && id < GLYPH_CLASS.length ? GLYPH_CLASS[id] : 0;
    }


    static boolean candidate(byte[] f, int k, int arrows) {
        int st = f[3 + k] & 0xff;
        boolean hit = false;
        for (int j = 0; j < 3; j++) {
            int c = (st >> (2 * j)) & 3;
            if (c == 0 || c == 3) continue;
            int g = glyph(f[19 + 3 * k + j] & 0xff);
            if (g == 0) return false;
            if ((arrows & (1 << g)) != 0) hit = true;
        }
        return hit;
    }


    static int[] matched(long[] cu, int bt) {
        if (cu == null || cu.length < 4 || cu[3] < 0 || cu[3] > AGE_MS || cu[2] != bt) return null;
        return new int[] { (int) cu[0], (int) cu[1] };
    }


    static long[] fresh(long[] nx) {
        if (nx == null || nx.length < 4 || nx[3] < 0 || nx[3] > AGE_MS) return null;
        return new long[] { nx[0], nx[1], nx[2] };
    }






    static int gap(long[] cu, long[] nx, int bd) {
        if (nx == null || bd <= 0 || nx[2] <= 0 || nx[2] <= bd) return -1;
        long g = nx[2] - bd;
        return g > 100000L ? -1 : (int) g;
    }


    static boolean remains(byte[] f, int k, int gone) {
        int st = f[3 + k] & 0xff;
        boolean any = false, keep = false;
        for (int j = 0; j < 3; j++) {
            int c = (st >> (2 * j)) & 3;
            if (c == 0 || c == 3) continue;
            int g = glyph(f[19 + 3 * k + j] & 0xff);
            if (g == 0) return false;
            any = true;
            if ((gone & (1 << g)) == 0) keep = true;
        }
        return any && keep;
    }


    static int end(int lanes, int sd) {
        return sd == RIGHT ? 31 - Integer.numberOfLeadingZeros(lanes) : Integer.numberOfTrailingZeros(lanes);
    }


    static int lanesWith(byte[] f, int n, int within, int arrows) {
        int m = 0;
        for (int k = 0; k < n; k++) if ((within & (1 << k)) != 0 && candidate(f, k, arrows)) m |= 1 << k;
        return m;
    }

    static final int A_LEFT = A_SLL | A_L | A_SHL, A_RIGHT = A_SLR | A_R | A_SHR;


    static Rec rule(byte[] f, int n, int[] cur, long[] next, int gap, int near, int nearX) {
        return rule(f, n, cur, next, gap, 0, near, nearX, FAR_DEFAULT, FARX_DEFAULT);
    }





















    static Rec rule(byte[] f, int n, int[] cur, long[] next, int gap, int bd, int near, int nearX, int far, int farX) {
        if (cur == null) return new Rec(0, 0, 0, "cur-none");
        int ev = cur[0], sd = cur[1];
        boolean side = sd == LEFT || sd == RIGHT;
        int arrows, any = 0;
        boolean narrow;
        String kind;
        switch (ev) {
            case EV_SLIGHT: case EV_TURN: case EV_SHARP:
                if (!side) return new Rec(0, 0, 0, "turn-noside");
                any = sd == LEFT ? A_LEFT : A_RIGHT;
                arrows = ev == EV_SLIGHT ? (sd == LEFT ? A_SLL : A_SLR) : ev == EV_TURN ? (sd == LEFT ? A_L : A_R) : (sd == LEFT ? A_SHL : A_SHR);
                narrow = true;
                kind = "turn";
                break;
            case EV_STRAIGHT: case EV_NAME_CHANGE:
                arrows = A_ST;
                narrow = true;
                kind = "straight";
                break;
            case EV_UTURN:
                arrows = A_UT;
                narrow = false;
                kind = "uturn";
                break;
            case EV_OFF_RAMP:
                if (!side) return new Rec(0, 0, 0, "exit-noside");
                arrows = sd == LEFT ? A_SLL | A_L : A_SLR | A_R;
                narrow = false;
                kind = "exit";
                break;
            case EV_FORK:
                if (!side) return new Rec(0, 0, 0, "fork-noside");
                arrows = sd == LEFT ? A_SLL : A_SLR;
                narrow = true;
                kind = "fork";
                break;
            case EV_ON_RAMP: case EV_MERGE: case EV_ROUND_ENTER: case EV_ROUND_EXIT: case EV_ROUND:
                return new Rec(0, 0, 0, "white-kind");
            default:
                return new Rec(0, 0, 0, "not-lane");
        }
        int all = n >= 31 ? -1 : (1 << n) - 1;
        boolean sideKind = kind.equals("turn") || kind.equals("exit") || kind.equals("fork");
        int left = all, straight = 0;
        if (sideKind) {

            int gone = (sd == LEFT ? A_RIGHT : A_LEFT) | A_UT;
            left = 0;
            for (int k = 0; k < n; k++) if (remains(f, k, gone)) left |= 1 << k;
            if (left == 0) return new Rec(0, 0, 0, kind + "/elim-none");
            straight = lanesWith(f, n, left, A_ST);

            int lim = ev == EV_OFF_RAMP || ev == EV_FORK ? farX : far;
            if (bd > lim && straight != 0) return new Rec(straight, 1 << end(straight, sd), A_ST, "far-straight/" + kind);
        }
        int cand = lanesWith(f, n, all, arrows);
        if (cand == 0 && any != 0) {
            arrows = any;
            kind = "turn-any";
            cand = lanesWith(f, n, all, arrows);
        }
        if (cand == 0) {
            if (!sideKind) return new Rec(0, 0, 0, kind + "/no-cand");

            if (ev == EV_FORK && straight != 0) return new Rec(straight, 1 << end(straight, sd), A_ST, "fork-straight/fork");
            int keep = (sd == LEFT ? A_LEFT : A_RIGHT) | A_ST;
            return new Rec(left, 1 << end(left, sd), keep, "elim/" + (ev == EV_FORK ? "fork" : ev == EV_OFF_RAMP ? "exit" : "turn"));
        }
        if (!narrow) return new Rec(cand, cand, arrows, kind);
        if (next == null) return new Rec(cand, cand, arrows, kind + "/next-none");
        int nev = (int) next[0], nsd = (int) next[1];
        if (nev == EV_STRAIGHT || nev == EV_NAME_CHANGE) return new Rec(cand, cand, arrows, kind + "/next-straight");
        if (nsd != LEFT && nsd != RIGHT) return new Rec(cand, cand, arrows, kind + "/next-noside");
        if (nev == ev && nsd == sd) return new Rec(cand, cand, arrows, kind + "/next-same");
        if (gap < 0) return new Rec(cand, cand, arrows, kind + "/gap-unknown");
        int lim = ev == EV_OFF_RAMP || ev == EV_FORK || nev == EV_OFF_RAMP || nev == EV_FORK ? nearX : near;
        if (gap > lim) return new Rec(cand, cand, arrows, kind + "/next-far");
        int k = end(cand, nsd);
        return new Rec(cand, 1 << k, arrows, kind + (nsd == RIGHT ? "/next-right-near" : "/next-left-near"));
    }


    static final int AT_TURN = 1, BEFORE_TURN = 2, UNSURE = 3;







    static int sectionAt(int turnM, int laneM, int sameM, int passM, int slackM) {
        boolean usable = sameM < passM;
        int window = usable ? sameM : DSAME_DEFAULT, mark = usable ? passM : DPASS_DEFAULT;
        if (Math.max(turnM, laneM) >= KM) {
            window += slackM;
            mark += slackM;
        }
        int shortBy = turnM - laneM;
        if (shortBy > mark) return BEFORE_TURN;
        if (shortBy >= -window && shortBy <= window) return AT_TURN;
        return UNSURE;
    }










    static Rec rule(byte[] f, int n, int[] cur, long[] next, int gap, int bd, int near, int nearX, int far, int farX, int dm, int same, int pass, int km) {
        if (dm < 0 || bd <= 0 || cur == null) return rule(f, n, cur, next, gap, bd, near, nearX, far, farX);
        int ev = cur[0], sd = cur[1];
        String kind = ev == EV_SLIGHT || ev == EV_TURN || ev == EV_SHARP ? "turn" : ev == EV_OFF_RAMP ? "exit" : ev == EV_FORK ? "fork" : ev == EV_UTURN ? "uturn" : null;
        if (kind == null || (sd != LEFT && sd != RIGHT)) return rule(f, n, cur, next, gap, bd, near, nearX, far, farX);
        int where = sectionAt(bd, dm, same, pass, km);
        if (where == AT_TURN) {
            Rec r = rule(f, n, cur, next, gap, 0, near, nearX, far, farX);
            return new Rec(r.cand, r.pick, r.arrows, "dist-turn/" + r.why);
        }
        if (where == BEFORE_TURN) {
            int all = n >= 31 ? -1 : (1 << n) - 1;
            int straight = lanesWith(f, n, all, A_ST);
            if (!kind.equals("uturn")) {
                int gone = (sd == LEFT ? A_RIGHT : A_LEFT) | A_UT, left = 0;
                for (int j = 0; j < n; j++) if (remains(f, j, gone)) left |= 1 << j;
                if ((straight & left) != 0) straight &= left;
            }
            if (straight == 0) return new Rec(0, 0, 0, "dist-straight/" + kind + "-none");
            return new Rec(straight, 1 << end(straight, sd), A_ST, "dist-straight/" + kind);
        }
        return new Rec(0, 0, 0, "dist-gap/" + kind);
    }


    static void paint(byte[] w, int n, Rec r) {
        for (int k = 0; k < n; k++) {
            if ((r.pick & (1 << k)) == 0) continue;
            int st = w[3 + k] & 0xff;
            for (int j = 0; j < 3; j++) {
                int c = (st >> (2 * j)) & 3;
                if (c == 0 || c == 3) continue;
                if ((r.arrows & (1 << glyph(w[19 + 3 * k + j] & 0xff))) != 0) st = (st & ~(3 << (2 * j))) | (2 << (2 * j));
            }
            w[3 + k] = (byte) st;
        }
    }


    static int near(String v, int dflt) {
        try {
            int m = Integer.parseInt(v.trim());
            return m >= 1 && m <= 5000 ? m : dflt;
        } catch (Throwable t) {
            return dflt;
        }
    }


    static long[] parseRec(String v, long now) {
        if (v == null || v.length() == 0 || v.length() > 91) return null;
        String[] a = v.split(";", -1);
        if (a.length < 5 || !"1".equals(a[0])) return null;
        try {
            long at = Long.parseLong(a[1]);
            long age = now - at;
            if (at <= 0 || age < 0) return null;
            return new long[] { Integer.parseInt(a[2]), Integer.parseInt(a[3]), Integer.parseInt(a[4]), age };
        } catch (Throwable t) {
            return null;
        }
    }


    static int parseKmh(String v) {
        if (v == null || v.length() == 0 || v.length() > 91) return -1;
        String[] a = v.split(";", -1);
        if (a.length < 6 || !"1".equals(a[0])) return -1;
        try {
            int k = Integer.parseInt(a[5]);
            return k >= 0 && k <= 300 ? k : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String lanes(int mask) {
        if (mask == 0) return "-";
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < 32; k++) {
            if ((mask & (1 << k)) == 0) continue;
            if (b.length() > 0) b.append(',');
            b.append(k);
        }
        return b.toString();
    }


    static byte[] white(byte[] f) {
        byte[] w = f.clone();
        int n = f[1] & 0xff;
        for (int k = 0; k < n; k++) {
            int st = w[3 + k] & 0xff;
            for (int j = 0; j < 4; j++) {
                if (((st >> (2 * j)) & 3) == 2) st = (st & ~(3 << (2 * j))) | (1 << (2 * j));
            }
            w[3 + k] = (byte) st;
        }
        return w;
    }





    static String strange(byte[] f, int n) {
        StringBuilder b = new StringBuilder();
        int c = 0;
        for (int k = 0; k < n; k++) {
            int st = f[3 + k] & 0xff;
            for (int j = 0; j < 3 && c < 8; j++) {
                int s = (st >> (2 * j)) & 3, id = f[19 + 3 * k + j] & 0xff;
                if (s == 0 || s == 3 || glyph(id) != 0) continue;
                b.append(c++ == 0 ? " unk=" : ",").append(k).append(':').append(id);
            }
        }
        int p = f[2] & 0xff;
        if (p != 0) b.append(" pk=").append(p >> 4).append('/').append(p & 15);
        return b.toString();
    }

    private static String statuses(byte[] f, int n) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < n; k++) {
            if (k > 0) b.append(',');
            b.append(Integer.toHexString(f[3 + k] & 0xff));
        }
        return b.toString();
    }

    private static synchronized void markShown() {
        shown = true;
        passed++;
    }

    static boolean isShown() { return shown; }


    private static final ThreadLocal<Boolean> EARLY = new ThreadLocal<Boolean>();
    private static final ThreadLocal<Boolean> SLIP = new ThreadLocal<Boolean>();

    static boolean isEarly(String why) {
        for (String w : new String[] { "far-straight", "dist-straight", "dist-gap", "ttc-far", "ttc-before", "ttc-gap" }) if (why.contains(w)) return true;
        return false;
    }

    static boolean isRslip(String why) { return why != null && why.contains("/rslip"); }

    static boolean lastEarly() { return Boolean.TRUE.equals(EARLY.get()); }
    static boolean lastSlip() { return Boolean.TRUE.equals(SLIP.get()); }


    static boolean isOppositeLeft(Hint h) {
        if (h == null) return false;
        int[] cu = matched(env.cur(), h.bt);
        if (cu == null) return false;
        int ev = cu[0], sd = cu[1];
        if (ev == EV_UTURN) return true;
        return sd == LEFT && (ev == EV_SLIGHT || ev == EV_TURN || ev == EV_SHARP || ev == EV_OFF_RAMP || ev == EV_FORK);
    }


    static final int R_BEFORE = 0, R_WHITE = 1, R_TURN = 2;
    private static final ThreadLocal<Integer> RANK = new ThreadLocal<Integer>();

    static int rank(Rec r) {
        if (r.pick == 0) return R_WHITE;
        for (String w : new String[] { "far-straight", "dist-straight", "ttc-far", "ttc-before" }) if (r.why.contains(w)) return R_BEFORE;
        return R_TURN;
    }


    static int lastRank() {
        Integer r = RANK.get();
        return r == null ? R_WHITE : r.intValue();
    }


    static boolean looksAgain() { return paintsAgain() && LaneEngineV2.nearer; }


    static int curKmh() {
        return env instanceof AndroidEnv ? ((AndroidEnv) env).curKmh() : parseKmh(env.getProp(KEY_CUR));
    }


    static int rankNow(byte[] f, Hint h, int section, int cameM) {
        int n = f[1] & 0xff;
        long[] cu = env.cur();
        int[] cm = matched(cu, h.bt);
        long[] nf = fresh(env.next());
        int gap = gap(cu, nf, h.bd);
        byte[] w = white(f);
        if (!v2On) {
            SLIP.set(Boolean.FALSE);
            return rank(rule(w, n, cm, nf, gap, h.bd, nearM, nearXM, farM, farXM, section, dSameM, dPassM, dKmM));
        }
        int kmh = curKmh();
        LaneEngineV2.Out o2 = LaneEngineV2.evalOnce(w, n, cm, nf, gap, h.bd, kmh, section, v2Cfg, cameM);
        SLIP.set(isRslip(o2.rec.why));
        return rank(o2.rec);
    }


    static boolean isSameJunction(Hint h, int dm, boolean early) {
        if (h == null || h.bd < 0 || dm < 0) return false;
        int sameLim = dSameM + ((h.bd >= KM || dm >= KM) ? dKmM : 0);
        return Math.abs(h.bd - dm) <= sameLim;
    }


    static int sectionMetres(long now) { return rec && !distOff ? distAt(now, new StringBuilder()) : -1; }


    static synchronized long sectionSaid() { return dAt; }


    static boolean paintsAgain() { return on && rec && LaneEngineV2.perPicture; }


    static boolean told(Hint h) { return h != null && matched(env.cur(), h.bt) != null; }


    static void newTurn() { V2_LIVE.reset(); }


    static synchronized void markShownAgain() { shown = true; }


    static byte[] clearFrame() {
        clearShown();
        V2_LIVE.reset();
        byte[] c = new byte[FRAME_MIN];
        c[0] = (byte) 0xf1;
        return c;
    }

    private static synchronized boolean clearShown() {
        if (!shown) return false;
        shown = false;
        return true;
    }

    private static synchronized void line(String s) {
        try {
            long now = env.nowMs();
            if (logWindow == Long.MIN_VALUE || now - logWindow >= LOG_WINDOW_MS || now < logWindow) {
                logWindow = now;
                logs = 0;
            }
            if (logs >= LOGS_MAX) return;
            logs++;
            env.log(s + " n=" + passed);
        } catch (Throwable t) {

        }
    }


    static synchronized void reset(Env e) {
        env = e;
        on = false;
        rec = false;
        v2On = false;
        v2Grey = false;
        v2Cfg = LaneEngineV2.Config.DEFAULT;
        LaneEngineV2.switches("", "", "");
        LaneEngineV2.rslip("", "");
        LaneEngineV2.ext("");
        SLIP.set(null);
        StockHold.configExt("");
        StockHold.configTurnCfg("");
        StockLaneDist.configCfg("");
        V2_LIVE.reset();
        nearM = NEAR_DEFAULT;
        nearXM = NEARX_DEFAULT;
        farM = FAR_DEFAULT;
        farXM = FARX_DEFAULT;
        distOff = false;
        dSameM = DSAME_DEFAULT;
        dPassM = DPASS_DEFAULT;
        dKmM = DKM_DEFAULT;
        dM = -1;
        dAt = Long.MIN_VALUE;
        dRaw = "";
        dMetric = false;
        dJump = false;
        dV = 0;
        propAt = Long.MIN_VALUE;
        shown = false;
        lastBlock = null;
        logs = 0;
        logWindow = Long.MIN_VALUE;
        passed = 0;
        StockHold.reset(null);
        StockLaneDist.reset(null);
        KEPT.set(null);
    }
}
