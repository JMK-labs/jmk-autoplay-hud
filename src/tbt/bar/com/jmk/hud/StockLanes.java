package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room; PROCESS-FLOWS 6y.3): the stock navigation's lane picture (cluster message 0x17ef, an 0xF1 lane frame) on the cluster / HUD
 * while Android Auto guides and the phone sends no lanes, with every lane white ("no recommended lane").
 *
 * Where it runs: the two lane hunks of the HKMC_Navi_ExSL pack (e/a.sendClusterData and NativeCall.sendClusterParser, case 0x17ef). Each calls
 * {@link #keep(byte[])} with the stock frame just before the projection gate of that hunk, and passes the gate's answer through {@link #gate(Object, byte[], boolean)}
 * just after it (the answer's register, nothing else). The gate blocks every stock lane frame while a phone guides (answer null) or answers one clear frame.
 *
 * Switch: {@link #PROP_ON} ("persist.gen5w.hud.slanes.on"), written only by lp-settings.sh user_props when the server flag hud_slanes = 1 AND the menu's key slanes_on = 1.
 * Not "1" = OFF: {@link #keep} returns at once and {@link #gate} returns its {@code gated} argument (the same reference, null included), unless a white picture of
 * ours is still shown (turned off while it was shown): then only the stock's own 0-lane clear below may pass, once, and the picture goes as when ON.
 * A car that never turned it on (or whose last picture was cleared): nothing else is read, written or logged. The property is read at most once a second.
 *
 * ON, only when ALL hold (else the gate's answer as it came):
 *   the gate blocked (null) the frame of this thread's {@link #keep}; projection on; Android Auto owns the guidance (MainOwner role AA); the phone's lane hint says
 *   Android Auto and no lanes (n <= 0 and no lane in the last 120 s, the same test the gate uses for "the phone owns the lanes").
 *   Then: a lane frame (0xF1, at least 81 bytes, 1..8 lanes, bytes 75..79 zero: not a toll-plaza frame) -> a copy with every blue slot (2) white (1); a stock frame
 *   with 0 lanes after a picture of ours -> passed (the stock's own clear); anything else (a toll frame, a clear with nothing shown, not a lane frame) -> blocked as today.
 * {@link StockHold} (next batch, on as shipped, hud_slhold=0;0 off): a clear or the next junction's picture right before the phone's turn waits until the turn is passed.
 * Any Throwable -> the gate's answer. No thread, handler, timer or Binder call (StockHold, only while it holds: one queued check on NaviBar's thread, one late lane call; the property by reflection, the hint and the owner are property reads).
 */
public final class StockLanes {
    private static final String TAG = "JMKHUD";
    /** 6y.4 GPM's current Android Auto maneuver (SlanesNext.cur): "1;<elapsedRealtime ms>;<event>;<side>;<far icon>" (17 B) */
    static final String KEY_CUR = "sys.jmk.hud.aacur";
    /** 6y.4 GPM's next maneuver, ahead entry 0 (SlanesNext.ahead): "1;<elapsedRealtime ms>;<event>;<side>;<metres>"; empty = no next turn (18 B) */
    static final String KEY_NEXT = "sys.jmk.hud.aanext";
    /** The switch (27 bytes <= 31). "1" = on; anything else = off (today's behaviour). */
    public static final String PROP_ON = "persist.gen5w.hud.slanes.on";
    static final int FRAME_MIN = 81;
    static final int MAX_LANES = 8;
    static final long PHONE_LANES_MS = 120000L;
    /** 6y.4 the recommendation (28 B), written only by lp-settings.sh user_props: hud_slanes=1 AND slanes_on=1 AND slanes_rec=1 AND hud_slrec not 0. Not "1": every lane white (6y.3). */
    public static final String PROP_REC = "persist.gen5w.hud.slanes.rec";
    /** 6y.4 "near" between two turns, metres (server value hud_slnear*): absent / not 1..5000 = {@link #NEAR_DEFAULT} */
    public static final String PROP_NEAR = "persist.gen5w.hud.slnear";
    /** 6y.4 "near" when the turn now or the next is an expressway exit (8) or a fork (9) (server value hud_slnearx*): absent / not 1..5000 = {@link #NEARX_DEFAULT} */
    public static final String PROP_NEARX = "persist.gen5w.hud.slnearx";
    static final int NEAR_DEFAULT = 500, NEARX_DEFAULT = 1000;
    /** 0.8.1 6y.4 "far", the turn now's metres (the hint's bd) beyond which the turn side's straight lane is recommended (server value hud_slfar*; 가설): absent / not 1..5000 = {@link #FAR_DEFAULT} */
    public static final String PROP_FAR = "persist.gen5w.hud.slfar";
    /** 0.8.1 6y.4 "far" for an expressway exit (8) or a fork (9) (server value hud_slfarx*; 가설): absent / not 1..5000 = {@link #FARX_DEFAULT} */
    public static final String PROP_FARX = "persist.gen5w.hud.slfarx";
    static final int FAR_DEFAULT = 300, FARX_DEFAULT = 1000;
    /**
     * 0.8.1 6y.4: the stock's own distance to the lane section, cluster message 0x17e6 (RemainDis, int[4]: distance, unit, decimal,
     * toll), taken at message/a.b(I[I[D[String)'s entry ({@link #remain}). "1" = off (server hud_sldist=0): the 0.8.1 rule alone (28 B).
     */
    public static final String PROP_DIST_OFF = "persist.gen5w.hud.sldist.off";
    /** |phone turn metres - stock lane metres| within this = the same junction (server hud_sldsame*; 가설): absent / not 1..5000 = {@link #DSAME_DEFAULT};
     *  same >= pass (as read) = both back to their defaults (in {@link #rule}) */
    public static final String PROP_DSAME = "persist.gen5w.hud.sldsame";
    /** phone turn metres - stock lane metres beyond this = the lanes are of a junction before the turn (server hud_sldpass*; 가설): {@link #DPASS_DEFAULT} */
    public static final String PROP_DPASS = "persist.gen5w.hud.sldpass";
    /** the slack added to both when either distance is 1 km or more (server hud_sldkm*; 가설): {@link #DKM_DEFAULT} */
    public static final String PROP_DKM = "persist.gen5w.hud.sldkm";
    /** 가설: a stop line to the middle of a large junction 20..40 m, 0.5 s at 60 km/h about 8 m, town junctions 80 m or more apart; between same and pass: white */
    /**
     * 0.8.5 (30 B; server flag hud_slpaint, ON as shipped; "1" = 0.8.4): the blue lanes are those of the picture's own junction: LaneEngineV2.perPicture, the distance of a new section is used at
     * once (it is this picture's: it comes 3..10 ms before it), and StockHold paints the picture on the screen again when the phone's turn is passed.
     */
    public static final String PROP_PAINT_OFF = "persist.gen5w.hud.slpaint.off";
    /**
     * 1.0.1 (29 B; server flag hud_slagain, ON as shipped; "1" = 1.0.0; GitHub 79): the picture that is up is judged again while the car comes nearer (StockHold), and the metres count beside the
     * seconds (LaneEngineV2.nearer).
     */
    public static final String PROP_AGAIN_OFF = "persist.gen5w.hud.slagain.off";
    static final int DSAME_DEFAULT = 40, DPASS_DEFAULT = 70, DKM_DEFAULT = 150;
    /** the stock's RemainDis message; a distance pairs with a lane frame within PAIR_MS; a rise of more than JUMP_M = a new junction (the pair is dropped); 가설 */
    static final int T_REMAIN = 0x17e6, JUMP_M = 30, KM = 1000;
    static final long PAIR_MS = 2000L;
    /** the speed from two metre readings (가설: no speed reaches this class), m/s; above it: not a speed */
    static final double V_MAX = 60.0;
    /** a record of GPM's older than this is none (the Leafia hint's own 15 s, LeafiaGuide.parse) */
    static final long AGE_MS = 15000L;
    private static final long PROP_MS = 1000L;
    private static final int LOGS_MAX = 60;
    private static final long LOG_WINDOW_MS = 300000L;

    /** The phone's lane hint as the gate reads it: role ("aa" / "cp"), lanes now, ms since its last lane (Long.MAX_VALUE: never). */
    static final class Hint {
        final String role;
        final int n;
        final long laneAgeMs;
        /** the turn now: the cluster's far icon code (the hint's bt; 0: none) and its metres (bd) */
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
        /** GPM's current maneuver {event, side, far icon, age ms}, or null */
        long[] cur();
        /** GPM's next maneuver {event, side, metres, age ms}, or null: none */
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

        /** The projection gate's own hint (com.leafia.kr.LeafiaGuide.phone(), its fields role / n / lt and its clock now()), read by reflection: null when not there. */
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

    /**
     * Whose guidance is shown: MainOwner's word, but nobody's of the phone while the stock navigation has the display by the driver's choice (NaviPri: the stock first, its route on): it writes no
     * receipt, and the phone's, whose app lives on, stays the last one. By name: this class is also in the CarPlay pack, which has no NaviPri.
     */
    static int ownerOf(int role) {
        if (role == MainOwner.ROLE_NONE) return role;
        try {
            if (!winsAsked) {
                winsAsked = true;
                winsM = Class.forName("com.jmk.hud.NaviPri").getMethod("stockWins");
            }
            if (winsM != null && Boolean.TRUE.equals(winsM.invoke(null))) return MainOwner.ROLE_NONE;
        } catch (Throwable t) {
            // not in this pack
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
    // the latest RemainDis (under the class lock): metres (-1 unknown), when (Long.MIN_VALUE: never), its four raw values, metres unit, a rise > JUMP_M, the speed estimate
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

    /** The switch, read at most once a second. */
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

    /** The lane hunk, just before the projection gate: this thread's stock lane frame. OFF (and shadow OFF): nothing. */
    public static void keep(byte[] frame) {
        if (!on() && !shown && !CpShadow.isOn() && !StockHold.busy()) return;   // H9: OFF with a picture shown still keeps the frame for its clear; 0.8.3: Path B shadow during CarPlay
        try {
            KEPT.set(frame);
        } catch (Throwable t) {
            // nothing
        }
    }

    /**
     * 0.8.1: the hunk at message/a.b(I[I[D[String)'s entry, before its switch: every cluster message of 0x17e4..0x17ec passes, only 0x17e6
     * (RemainDis) is kept, and only when ON with the recommendation (or Path B shadow ON) and the distance not switched off. Reads the array, writes nothing of the stock's.
     */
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
            // nothing
        }
    }

    /**
     * The RemainDis unit word as an index into this table: {metres for one whole step, metres for one tenth}. A tenth of 0 metres means the unit
     * takes no tenths. 가설, no car log yet: word 0 counts metres, word 1 counts kilometres with tenths. A word outside the table is not a distance.
     */
    private static final int[][] UNIT_STEP = { { 1, 0 }, { KM, KM / 10 } };
    /** the top of the 16-bit whole field; a value there or above is not read as a distance */
    static final int WHOLE_TOP = 0xffff;

    /**
     * RemainDis {whole, unit word, tenths, toll mark} -> the stock lane section's metres, or -1 when it is not a plain distance: a toll mark, a whole
     * of {@link #WHOLE_TOP} or more (or below 0), a unit word outside {@link #UNIT_STEP}, tenths the unit does not take (or outside 0..9).
     */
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
            dJump = !LaneEngineV2.perPicture;   // a new junction; 0.8.4 gave no pair until the next distance, but there is only one per picture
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

    /** the stock lane metres paired with a lane frame now: the latest RemainDis within PAIR_MS, known, not a rise, moved on by its age x the speed; -1: no pair. {@code log} gets why. */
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

    /** The lane hunk, just after the projection gate: its answer, or (ON, see the class) a white copy / the stock's clear. OFF: {@code gated} itself. */
    public static byte[] gate(Object cluster, byte[] gated, boolean proj) {
        if (gated != null) StockHold.theirs();   // the stock's own frame goes out: whatever becomes of it below, no picture of ours is on the cluster any more
        boolean on = on();
        boolean sh = CpShadow.isOn();
        boolean busy = StockHold.busy();
        if (!on && !shown && !sh && !busy) return gated;
        try {
            byte[] f = KEPT.get();
            KEPT.set(null);
            if (env.role() == MainOwner.ROLE_CP) StockLaneDist.onTheirs();
            if (busy || (StockHold.enabled() && (on || shown) && env.role() != MainOwner.ROLE_CP)) {   // 6y.7, hud_slhold 0;0 = never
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

    /** The answer without a hold: the gate's own, a white / recommended copy, or the stock's clear. */
    static byte[] answer(boolean on, boolean sh, byte[] gated, boolean proj, byte[] f) {
        return answer(on, sh, gated, proj, f, -1);
    }

    /** {@link #answer(boolean, boolean, byte[], boolean, byte[])} with the turn distance when an identical picture first arrived ({@code prevCame} > 0, else -1). */
    static byte[] answer(boolean on, boolean sh, byte[] gated, boolean proj, byte[] f, int prevCame) {
        try {
            // 0.8.3 Path B shadow (ROLE_CP, hud_slshadow=1): evaluate our AA stock-based pipeline on real stock 0x17ef/0x17e6
            // against CarPlay app's 0x5204 blue; NEVER alters cluster/HUD output (always returns gated unchanged).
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

    /** A stock lane frame that may go out (the checks of {@link #answer} passed): the stock's clear itself, a copy of its picture, or null = not sent. */
    static byte[] frame(byte[] f, boolean on, Hint h) {
        return frame(f, on, h, MEASURED);
    }

    /** {@link #frame(byte[], boolean, Hint, int)}: the stock's own distance as it is now; no colour at all */
    static final int MEASURED = -1, NO_COLOUR = -2;

    /** section: the metres to the picture's junction when StockHold has worked them out (0 or more), else MEASURED / NO_COLOUR */
    static byte[] frame(byte[] f, boolean on, Hint h, int section) {
        return frame(f, on, h, section, -1);
    }

    /** cameM: the picture is up already, it came that many metres before the turn and is judged again with {@code section} as it is, -1 unknown (StockHold has judged with it); -1: it comes now */
    static byte[] frame(byte[] f, boolean on, Hint h, int section, int cameM) {
        return frame(f, on, h, section, cameM, true);
    }

    /** relook: true when StockHold re-judges an already-shown frame (logs nearer and uses section as dm); false when the stock re-sent the same frame with prevCame preserved */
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
            if (!on) return gated;   // H9: OFF, only the clear of a picture shown while ON passes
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

    /** Diagnostic reason when phoneHasNoLanes(h) is false (audit round2 #12, logged only on transition). */
    private static String hintBlockWhy(Hint h) {
        if (h == null) return "hint=null";
        if (!"aa".equals(h.role)) return "hint=role:" + (h.role == null || h.role.length() == 0 ? "-" : h.role);
        if (h.n > 0) return "hint=n:" + h.n;
        return "hint=recent";
    }

    /** Log gate() block reason once per state transition (audit round2 #12; rate-limited by line()). */
    private static void block(String why) {
        if (why.equals(lastBlock)) return;
        lastBlock = why;
        line("SLanes: gate blocked " + why);
    }

    /** Android Auto's hint, and the phone has no lanes now nor in the last 120 s. No hint = unknown = not passed. */
    static boolean phoneHasNoLanes(Hint h) {
        return h != null && "aa".equals(h.role) && h.n <= 0 && h.laneAgeMs >= PHONE_LANES_MS;
    }

    /** An 0xF1 lane frame of at least 81 bytes. */
    static boolean isLaneFrame(byte[] f) {
        return f != null && f.length >= FRAME_MIN && (f[0] & 0xff) == 0xf1;
    }

    /** A toll-plaza frame (bytes 75..79 not all zero): blocked as today. */
    static boolean isToll(byte[] f) {
        for (int i = 75; i <= 79; i++) if (f[i] != 0) return true;
        return false;
    }

    // ------------------------------------------------------------------------------------------------ the recommended lane

    /** The rule's answer: lanes (bit k = lane k) that are candidates, lanes that get blue, the arrow classes that get blue (bit c), and why (the log's words). */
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

    /** Android Auto's maneuver numbers (Protos$NavigationNextTurnEvent$NextTurnEnum.getNumber; Turns.java:52) and sides (1 left, 2 right) */
    static final int EV_NAME_CHANGE = 2, EV_SLIGHT = 3, EV_TURN = 4, EV_SHARP = 5, EV_UTURN = 6, EV_ON_RAMP = 7, EV_OFF_RAMP = 8, EV_FORK = 9, EV_MERGE = 10,
            EV_ROUND_ENTER = 11, EV_ROUND_EXIT = 12, EV_ROUND = 13, EV_STRAIGHT = 14, EV_DESTINATION = 19, LEFT = 1, RIGHT = 2;
    /** arrow classes (Lanes.SETS / CpJunction.GLYPH_CLASS): 1 straight, 2 slight right, 3 right, 4 sharp right, 5 U-turn, 6 sharp left, 7 left, 8 slight left */
    static final int A_ST = 1 << 1, A_SLR = 1 << 2, A_R = 1 << 3, A_SHR = 1 << 4, A_UT = 1 << 5, A_SHL = 1 << 6, A_L = 1 << 7, A_SLL = 1 << 8;

    /** The direction class of a lane arrow image id (CpJunction.GLYPH_CLASS, the same table; 0: unknown). */
    static final int[] GLYPH_CLASS = {
        0, 1, 2, 3, 4, 5, 6, 7, 8,
        1, 5, 6, 7, 8, 7, 8, 1, 4, 3, 2,
        0, 2, 1, 0, 3, 4, 5, 6, 7, 0, 8,
        7, 3, 2,
    };

    static int glyph(int id) {
        return id >= 0 && id < GLYPH_CLASS.length ? GLYPH_CLASS[id] : 0;
    }

    /** lane k is a candidate: a drawn arrow that is not grey (3) has a class in {@code arrows}, and no drawn arrow that is not grey has an unknown id; grey arrows count for nothing */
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

    /** the current maneuver of GPM's record when it is fresh and belongs to the hint's turn (the same far icon): {event, side}; else null */
    static int[] matched(long[] cu, int bt) {
        if (cu == null || cu.length < 4 || cu[3] < 0 || cu[3] > AGE_MS || cu[2] != bt) return null;
        return new int[] { (int) cu[0], (int) cu[1] };
    }

    /** the next maneuver when fresh: {event, side, metres}; else null */
    static long[] fresh(long[] nx) {
        if (nx == null || nx.length < 4 || nx[3] < 0 || nx[3] > AGE_MS) return null;
        return new long[] { nx[0], nx[1], nx[2] };
    }

    /**
     * The distance between the turn now and the next, metres, or -1: unknown. 가설 (from one photo): ahead entry 0's metres count from the car, as
     * Android Auto's big card (528 m there for the same right turn and road name as the HUD's second row), so the gap = the next's metres - the turn now's (the hint's bd):
     * 528 - 197 = 331. The next not beyond the turn now (<=), or either distance missing (<= 0): -1 (another base, or another app; no narrowing). The line logs all three.
     */
    static int gap(long[] cu, long[] nx, int bd) {
        if (nx == null || bd <= 0 || nx[2] <= 0 || nx[2] <= bd) return -1;
        long g = nx[2] - bd;
        return g > 100000L ? -1 : (int) g;   // past 100 km: not a lane matter
    }

    /** lane k is left after the elimination: every drawn arrow that is not grey is known, there is one, and not all of them are in {@code gone} */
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

    /** the lane at a side's end of a set of lanes: right the highest index, left the lowest */
    static int end(int lanes, int sd) {
        return sd == RIGHT ? 31 - Integer.numberOfLeadingZeros(lanes) : Integer.numberOfTrailingZeros(lanes);
    }

    /** the lanes of the frame for which {@code test} holds: candidate(f, k, arrows) within {@code within} */
    static int lanesWith(byte[] f, int n, int within, int arrows) {
        int m = 0;
        for (int k = 0; k < n; k++) if ((within & (1 << k)) != 0 && candidate(f, k, arrows)) m |= 1 << k;
        return m;
    }

    static final int A_LEFT = A_SLL | A_L | A_SHL, A_RIGHT = A_SLR | A_R | A_SHR;

    /** Before 0.8.1: the rule with the turn now's distance unknown (never far), the far values the defaults. Tests and the re-audit's cases. */
    static Rec rule(byte[] f, int n, int[] cur, long[] next, int gap, int near, int nearX) {
        return rule(f, n, cur, next, gap, 0, near, nearX, FAR_DEFAULT, FARX_DEFAULT);
    }

    /**
     * THE place of the lane rule: the frame's lanes (the white copy), the turn now {event, side} (null:
     * none), the next {event, side, metres} (null: none), the distance between them (-1: unknown), the turn now's metres (the hint's bd; 0: unknown), the two "near" and
     * the two "far" values. Every road kind is one case below.
     *   A side kind (slight / turn / sharp 3 / 4 / 5, expressway exit 8, fork 9) with a side (0.8.1, elimination first):
     *     1. elimination first: a lane whose arrows all go to the other side or are a U-turn is out ("elim"); none left -> white   why=<kind>/elim-none
     *     2. far (bd > far; far-x for 8 / 9; 가설): the straight lanes left, the one at the turn side's end   why=far-straight/<kind>   (no straight lane: as near)
     *     3. near: the kind's arrows (below); none -> fork: the straight lanes left at the side's end   why=fork-straight/fork; else (or no straight lane) the lane
     *        left at the side's end   why=elim/<kind>   (straight lanes only: the side's end straight lane)
     *   slight / turn / sharp + a side: lanes with the arrow of that kind on that side (slight: slight, turn: plain, sharp: sharp); only when no lane
     *     has it, lanes with any of the three on that side ("turn-any"); left + U-turn and straight + left in, U-turn only out
     *   straight / name change (14 / 2): lanes with a straight arrow (a turn-only lane is out)
     *   U-turn (6): lanes with a U-turn arrow (U-turn only, left + U-turn, straight + U-turn), all of them
     *   expressway exit (8) + a side: lanes with a slight or plain arrow on that side, all of them
     *   fork (9) + a side: lanes with a slight arrow on that side (straight + slight in)
     *   on-ramp (7), merge (10), roundabout (11..13): white; anything else (no side, depart, destination, unknown): white
     * No candidate -> white (the side kinds: 3 above). The next record the same maneuver as the turn now (event and side): no narrowing ("next-same").
     * Narrowed kinds (turn, straight, fork): the next turn near (0 <= gap <= near; near = the exit / fork value when either is 8 or 9) and on a side -> only the
     * candidate at that side's end; otherwise every candidate. Grey (3) arrows never count; the picked lanes' arrows of the kind's classes get blue.
     */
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
            // 1. elimination: lanes that only go the other way or only make a U-turn are out
            int gone = (sd == LEFT ? A_RIGHT : A_LEFT) | A_UT;
            left = 0;
            for (int k = 0; k < n; k++) if (remains(f, k, gone)) left |= 1 << k;
            if (left == 0) return new Rec(0, 0, 0, kind + "/elim-none");
            straight = lanesWith(f, n, left, A_ST);
            // 2. far: the turn side's straight lane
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
            // 3. near without the kind's arrow: a fork keeps straight on at the side's end; else the lane left at the side's end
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

    /** {@link #sectionAt}: the stock's lane section is the phone's turn; it lies before the turn; neither (between, or beyond the turn) */
    static final int AT_TURN = 1, BEFORE_TURN = 2, UNSURE = 3;

    /**
     * Where the stock's lane section ({@code laneM} metres ahead) lies against the phone's turn ({@code turnM} metres ahead). The window around
     * the turn is {@code sameM} wide on each side; the section counts as an earlier junction once it is more than {@code passM} short of the turn.
     * Both widen by {@code slackM} when the farther of the two distances is a kilometre or more (the stock and the phone round kilometres). A
     * window not narrower than the earlier-junction mark (a server pair such as 60 / 50) is not used: both fall back to 40 / 70.
     */
    static int sectionAt(int turnM, int laneM, int sameM, int passM, int slackM) {
        boolean usable = sameM < passM;
        int window = usable ? sameM : DSAME_DEFAULT, mark = usable ? passM : DPASS_DEFAULT;
        if (Math.max(turnM, laneM) >= KM) {
            window += slackM;
            mark += slackM;
        }
        int shortBy = turnM - laneM;   // > 0: the section comes before the turn
        if (shortBy > mark) return BEFORE_TURN;
        if (shortBy >= -window && shortBy <= window) return AT_TURN;
        return UNSURE;
    }

    /**
     * 0.8.1: the stock lane section's own distance first, for a side kind (turn / exit / fork) or a U-turn with a side: {@code dm} the stock lane
     * metres paired with this frame (-1: none, unknown, old or a rise) against the phone's turn metres (bd), placed by {@link #sectionAt}:
     *   AT_TURN: the 0.8.1 rule as near (never far)   why=dist-turn/<the rule's why>
     *   BEFORE_TURN: the straight lanes (a side kind: those left after the elimination, when any), the one at the turn side's end
     *     why=dist-straight/<kind> (no straight lane: white, dist-straight/<kind>-none)
     *   UNSURE: white   why=dist-gap/<kind>
     * No pair, another kind, no side, bd unknown: the 0.8.1 rule as it is (far 300 m / 1 km), so a wrong reading of the value is never worse than 0.8.1.
     */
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

    /** the picked lanes' arrows of the rule's classes blue (2) in the white copy; grey (3) arrows, the other arrows and the other lanes as they are */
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

    /** a metres value from a property: 1..5000, else the default */
    static int near(String v, int dflt) {
        try {
            int m = Integer.parseInt(v.trim());
            return m >= 1 && m <= 5000 ? m : dflt;
        } catch (Throwable t) {
            return dflt;
        }
    }

    /** GPM's record "1;<written, elapsedRealtime ms>;<a>;<b>;<c>" (more fields later are fine) -> {a, b, c, age ms}; null: absent, fewer fields, not version 1, not numbers, from the future */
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

    /** Optional 6th field of sys.jmk.hud.aacur: vehicle speed km/h (-1 when absent or invalid). */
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

    /** A copy with every blue slot (2 bits per slot of lane k's status byte 3 + k; 2 = blue, 1 = white) white; nothing else changed. */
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

    /**
     * 1.0.1, for the log alone (GitHub 79): " unk=<lane>:<id>,.." the drawn arrows that are not grey and whose id the table does not know (at most 8), " pk=<left>/<right>" the pocket lanes the frame
     * tells (byte 2: high nibble left, low nibble right). Nothing of either: "".
     */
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

    /** the picture last made was coloured (or left white) as one of a junction before the phone's turn: StockHold never keeps such advice up at the turn */
    private static final ThreadLocal<Boolean> EARLY = new ThreadLocal<Boolean>();   // per thread: the two hunks may be in here at once
    private static final ThreadLocal<Boolean> SLIP = new ThreadLocal<Boolean>();   // 1.0.4 (182223): right-turn slip lane matched behind phone turn

    static boolean isEarly(String why) {
        for (String w : new String[] { "far-straight", "dist-straight", "dist-gap", "ttc-far", "ttc-before", "ttc-gap" }) if (why.contains(w)) return true;
        return false;
    }

    static boolean isRslip(String why) { return why != null && why.contains("/rslip"); }

    static boolean lastEarly() { return Boolean.TRUE.equals(EARLY.get()); }
    static boolean lastSlip() { return Boolean.TRUE.equals(SLIP.get()); }

    /** True when the phone's current maneuver requires a left or U-turn side (opposite of a right-turn slip lane; 212327 #2). */
    static boolean isOppositeLeft(Hint h) {
        if (h == null) return false;
        int[] cu = matched(env.cur(), h.bt);
        if (cu == null) return false;
        int ev = cu[0], sd = cu[1];
        if (ev == EV_UTURN) return true;
        return sd == LEFT && (ev == EV_SLIGHT || ev == EV_TURN || ev == EV_SHARP || ev == EV_OFF_RAMP || ev == EV_FORK);
    }

    /** What an answer says, in the one order a picture that is up may go through: the straight lane on the way to the turn, nothing, the turn's own lanes. Never back: at most two changes a picture. */
    static final int R_BEFORE = 0, R_WHITE = 1, R_TURN = 2;
    private static final ThreadLocal<Integer> RANK = new ThreadLocal<Integer>();

    static int rank(Rec r) {
        if (r.pick == 0) return R_WHITE;
        for (String w : new String[] { "far-straight", "dist-straight", "ttc-far", "ttc-before" }) if (r.why.contains(w)) return R_BEFORE;
        return R_TURN;
    }

    /** the rank of the picture last made on this thread */
    static int lastRank() {
        Integer r = RANK.get();
        return r == null ? R_WHITE : r.intValue();
    }

    /** StockHold: a picture of ours that is up is judged again on the way to the turn (hud_slagain) */
    static boolean looksAgain() { return paintsAgain() && LaneEngineV2.nearer; }

    /** StockHold / V2: current vehicle speed in km/h (-1 if unknown). */
    static int curKmh() {
        return env instanceof AndroidEnv ? ((AndroidEnv) env).curKmh() : parseKmh(env.getProp(KEY_CUR));
    }

    /** StockHold: the rank {@link #frame} would give this stock frame now; nothing is painted, kept or logged */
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

    /** StockLaneDist: whether this lane picture is at the same junction as the phone's turn (Case 2a). Requires stock 0x17e6 (dm >= 0): never fabricates a distance when 0x17e6 is unknown. */
    static boolean isSameJunction(Hint h, int dm, boolean early) {
        if (h == null || h.bd < 0 || dm < 0) return false;
        int sameLim = dSameM + ((h.bd >= KM || dm >= KM) ? dKmM : 0);
        return Math.abs(h.bd - dm) <= sameLim;
    }

    /** StockHold: the stock's own metres to its lane section now, -1 unknown (no recommendation, sldist off, none within 2 s, a rise) */
    static int sectionMetres(long now) { return rec && !distOff ? distAt(now, new StringBuilder()) : -1; }

    /** when the stock last said its metres (elapsedRealtime; Long.MIN_VALUE: never) */
    static synchronized long sectionSaid() { return dAt; }

    /** StockHold: pictures are painted again after the turn (a recommendation is on, hud_slpaint) */
    static boolean paintsAgain() { return on && rec && LaneEngineV2.perPicture; }

    /** StockHold: GPM's record of the turn now is there and is the hint's turn */
    static boolean told(Hint h) { return h != null && matched(env.cur(), h.bt) != null; }

    /** StockHold: what the engine remembers is of the turn before */
    static void newTurn() { V2_LIVE.reset(); }

    /** StockHold.fail: our own call failed, what is up is not known: the stock's next clear passes */
    static synchronized void markShownAgain() { shown = true; }

    /** StockHold: an all-zero lane frame (as LeafiaLane.clearFrame and the stock clearHudExtras) and our picture forgotten */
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
            // nothing
        }
    }

    /** Tests only. */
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
