package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.8.3 (AGPL-3.0, JMK clean-room original lane engine v2):
 * Four-stage recommended lane engine decoupled from static distance subtraction:
 *   1. TTC (Time-To-Maneuver) + topological arrow alignment + d(bd-dm)/dt lock-on
 *   2. Continuous minimum lane-change cost scoring (current maneuver + next-turn urgency + shared-lane cost)
 *   3. Junction lifecycle FSM (IDLE -> APPROACH -> LOCKED -> PASSING -> CLEARED) with hysteresis
 *   4. Optional 3-tier visualization (blue=2 / white=1 / grey=3 for eliminated impossible lanes)
 *
 * All tuning parameters come from {@link Config} (read from server-signed {@code params} via
 * {@code persist.gen5w.hud.slv2.cfg} with strict min/max clamping and built-in offline defaults).
 * Pure Java 7 (KitKat API 19 safe, zero Android dependencies). Nothing throws into callers.
 */
public final class LaneEngineV2 {
    private LaneEngineV2() {
    }

    /** Server-tunable parameter vector property (26 B <= KitKat 31 B). Format: 8..10 ints separated by ';'. */
    public static final String PROP_CFG = "persist.gen5w.hud.slv2.cfg";
    /** Extended online threshold vector (26 B <= KitKat 31 B; server param hud_slv2_ext): "minKmh;maxKmh;defKmh;beforeX10;hwyKmh;jumpM;rate10". */
    public static final String PROP_EXT = "persist.gen5w.hud.slv2.ext";
    static final String EXT_DEFAULT = "15;130;50;15;75;40;80";
    private static final int[][] EXT_BOUNDS = { { 5, 40 }, { 80, 200 }, { 20, 90 }, { 10, 30 }, { 50, 110 }, { 15, 120 }, { 20, 200 } };
    static final int EXT_MIN_KMH = 0, EXT_MAX_KMH = 1, EXT_DEF_KMH = 2, EXT_BEFORE_X10 = 3, EXT_HWY_KMH = 4, EXT_JUMP_M = 5, EXT_RATE_10 = 6;
    static volatile int[] extVals = parseExt(EXT_DEFAULT);

    static int[] parseExt(String v) {
        int[] out = new int[EXT_BOUNDS.length];
        try {
            String[] a = (v == null || v.length() == 0 ? EXT_DEFAULT : v).trim().split(";", -1);
            if (a.length != out.length) return parseExt(null);
            for (int i = 0; i < out.length; i++) {
                out[i] = Math.max(EXT_BOUNDS[i][0], Math.min(EXT_BOUNDS[i][1], Integer.parseInt(a[i])));
            }
            return out[EXT_MIN_KMH] <= out[EXT_MAX_KMH] ? out : parseExt(null);
        } catch (Throwable t) {
            return parseExt(null);
        }
    }

    static void ext(String v) { extVals = parseExt(v); }
    /** Opt-in live engine v2 switch (25 B <= 31 B; server flag hud_slv2, default OFF). */
    public static final String PROP_ON = "persist.gen5w.hud.slv2.on";
    /** Opt-in 3-tier grey dimming switch (27 B <= 31 B; server flag hud_slv2_grey, default OFF). */
    public static final String PROP_GREY = "persist.gen5w.hud.slv2.grey";

    /**
     * 0.8.5 (server flag hud_slpaint, ON as shipped; StockLanes sets it from its property): every picture is judged for itself. The stock sends one picture per junction (565,101 frames, 71 repeats),
     * so a lane section that lies BEHIND the phone's turn is another junction's (white), and a choice made on another picture is no reason to keep a lane on this one. false = 0.8.4.
     */
    static volatile boolean perPicture = true;

    /**
     * 1.0.1 (GitHub 79; server flag hud_slagain, ON as shipped; StockLanes sets it from its property): seconds alone say too soon that a picture is of a junction before the turn: at 30 km/h a phone
     * and a stock that are 28 m apart made the straight lane blue at the turn itself. The metres have their say too: a picture up to SAME short of the turn, or up to BEHIND past it, is the turn's own
     * junction's; short of it up to BEFORE nobody knows (white). Past the turn the room is small: what lies there is the next junction's more often than not, while the stock is usually early.
     * A picture that comes within NEW of the turn and whose distance is not known is the next junction's as likely as not (white). A later distance of the stock's that lies more than JUMP farther
     * than expected is another junction's (StockHold). false = 1.0.0, whatever the metres say.
     */
    static volatile boolean nearer = true;
    /** the metres of {@link #nearer} (29 B; signed server param hud_slagain_cfg "same;before;behind;new;jump"): not five numbers, or same more than before = the defaults; each is held in its bounds */
    public static final String PROP_AGAIN_CFG = "persist.gen5w.hud.slagain.cfg";
    static final String AGAIN_DEFAULT = "40;70;15;30;30";
    private static final int[][] AGAIN_BOUNDS = { { 10, 100 }, { 40, 300 }, { 0, 100 }, { 0, 100 }, { 10, 150 } };
    static final int SAME = 0, BEFORE = 1, BEHIND = 2, NEW = 3, JUMP = 4;
    /** one array for all of them, so that nobody reads half of a new value */
    static volatile int[] metres = again(AGAIN_DEFAULT);

    static int[] again(String v) {
        int[] m = new int[AGAIN_BOUNDS.length];
        try {
            String[] a = (v == null || v.length() == 0 ? AGAIN_DEFAULT : v).trim().split(";", -1);
            if (a.length != m.length) return again(null);
            for (int i = 0; i < m.length; i++) m[i] = Math.max(AGAIN_BOUNDS[i][0], Math.min(AGAIN_BOUNDS[i][1], Integer.parseInt(a[i])));
            return m[SAME] <= m[BEFORE] ? m : again(null);
        } catch (Throwable t) {
            return again(null);
        }
    }

    /** 1.0.4: right-turn slip lane kill-switch (27 B <= 31 B; server flag hud_rslip, default ON via flag_is_off) and max behind metres (27 B; param hud_slrslip_m, default 150, 0..500). */
    public static final String PROP_RSLIP_OFF = "persist.gen5w.hud.rslip.off";
    public static final String PROP_RSLIP_M = "persist.gen5w.hud.slrslip.m";
    static final int RSLIP_M_DEFAULT = 150, RSLIP_M_MAX = 500;
    static volatile boolean rslipOn = true;
    static volatile int rslipMaxM = RSLIP_M_DEFAULT;

    static void rslip(String off, String maxM) {
        rslipOn = !"1".equals(off);
        int m = RSLIP_M_DEFAULT;
        try {
            if (maxM != null && maxM.trim().length() > 0) {
                int v = Integer.parseInt(maxM.trim());
                if (v >= 0 && v <= RSLIP_M_MAX) m = v;
            }
        } catch (Throwable ignored) { }
        rslipMaxM = m;
    }

    /** True if the rightmost drawn (non-empty, non-grey) lane in frame {@code f} has a right-turn arrow ({@link StockLanes#A_RIGHT}). */
    static boolean rightmostHasRightArrow(byte[] f, int n) {
        if (f == null || n <= 0) return false;
        for (int k = n - 1; k >= 0; k--) {
            int st = f[3 + k] & 0xff;
            boolean drawn = false;
            for (int j = 0; j < 3; j++) {
                int c = (st >> (2 * j)) & 3;
                if (c == 1 || c == 2) { drawn = true; break; }
            }
            if (!drawn) continue;
            return StockLanes.candidate(f, k, StockLanes.A_RIGHT);
        }
        return false;
    }

    /** the switches of this class, for whoever asks the engine: StockLanes (Android Auto's lanes) and CpShadow (the CarPlay comparison, also when the lanes are off): slpaint.off, slagain.off, slagain.cfg */
    static void switches(String paintOff, String againOff, String againCfg) {
        perPicture = !"1".equals(paintOff);
        nearer = !"1".equals(againOff);
        metres = again(againCfg);
    }

    /** the arrows of all lanes, whatever their colour: another value = another picture */
    static int pictureSig(byte[] f, int n) {
        int h = n;
        for (int k = 0; k < n; k++) h = h * 31 + laneGlyphMask(f, k);
        return h;
    }

    static final int ST_IDLE = 0, ST_APPROACH = 1, ST_LOCKED = 2, ST_PASSING = 3, ST_CLEARED = 4;
    /** Sentinel high cost (never 0x7fffffff, which Android resource scanners treat as an R.* id). */
    static final int INF = 1000000;

    /** Tunable parameters with offline defaults and safe bounds. */
    public static final class Config {
        /** TTC window (tenths of a second) for town junctions (default 2.2 s). */
        public final int ttcTown10;
        /** TTC window (tenths of a second) for highway / exit / fork junctions (default 3.5 s). */
        public final int ttcHwy10;
        /** Next-turn urgency horizon in seconds (default 25 s). */
        public final int tGapMax;
        /** Extra cost for shared (multi-arrow) lane vs dedicated turn lane (default 15). */
        public final int cShared;
        /** Cost margin above minCost to allow multi-lane selection (default 20). */
        public final int cMargin;
        /** Passing-lock distance threshold in metres (default 30 m). */
        public final int passDistM;
        /** Passing-lock TTC threshold in tenths of a second (default 2.0 s). */
        public final int passTtc10;
        /** Minimum cost improvement to flip locked lane in a single frame (default 12). */
        public final int hystCost;
        /**
         * 3-tier grey dimming scope (0.8.4, optional 9th param; default 1):
         *   0 = legacy opposite-side / U-turn only
         *   1 = also dim non-straight turn-only lanes (e.g. premature same-side turn lane) on ttc-before / ttc-far
         *   2 = mode 1 plus dim all non-cand lanes during Stage 2 maneuver selection
         */
        public final int greyMode;
        /**
         * Pocket/extra lane FSM handling (#59, 0.8.4, optional 10th param; default 1):
         *   0 = legacy full FSM reset whenever lane count n changes
         *   1 = preserve TTC lock-on & FSM state when road widens by 1 pocket lane (n == lastN + 1) on same maneuver
         */
        public final int pocketMode;

        public static final Config DEFAULT = new Config(22, 35, 25, 15, 20, 30, 20, 12, 1, 1);

        public Config(int ttcTown10, int ttcHwy10, int tGapMax, int cShared, int cMargin, int passDistM, int passTtc10, int hystCost) {
            this(ttcTown10, ttcHwy10, tGapMax, cShared, cMargin, passDistM, passTtc10, hystCost, 1, 1);
        }

        public Config(int ttcTown10, int ttcHwy10, int tGapMax, int cShared, int cMargin, int passDistM, int passTtc10, int hystCost, int greyMode, int pocketMode) {
            this.ttcTown10 = clamp(ttcTown10, 5, 80);
            this.ttcHwy10 = clamp(ttcHwy10, 10, 120);
            this.tGapMax = clamp(tGapMax, 5, 90);
            this.cShared = clamp(cShared, 0, 100);
            this.cMargin = clamp(cMargin, 0, 100);
            this.passDistM = clamp(passDistM, 10, 80);
            this.passTtc10 = clamp(passTtc10, 5, 60);
            this.hystCost = clamp(hystCost, 0, 60);
            this.greyMode = clamp(greyMode, 0, 2);
            this.pocketMode = clamp(pocketMode, 0, 1);
        }

        public static Config parse(String s) {
            if (s == null || s.length() == 0) return DEFAULT;
            String[] a = s.trim().split(";");
            if (a.length < 8) return DEFAULT;
            try {
                int gm = a.length >= 9 ? Integer.parseInt(a[8].trim()) : 1;
                int pm = a.length >= 10 ? Integer.parseInt(a[9].trim()) : 1;
                return new Config(
                        Integer.parseInt(a[0].trim()),
                        Integer.parseInt(a[1].trim()),
                        Integer.parseInt(a[2].trim()),
                        Integer.parseInt(a[3].trim()),
                        Integer.parseInt(a[4].trim()),
                        Integer.parseInt(a[5].trim()),
                        Integer.parseInt(a[6].trim()),
                        Integer.parseInt(a[7].trim()),
                        gm,
                        pm);
            } catch (Throwable t) {
                return DEFAULT;
            }
        }

        private static int clamp(int v, int lo, int hi) {
            return v < lo ? lo : v > hi ? hi : v;
        }
    }

    /** Output of v2 evaluation: compatible StockLanes.Rec plus eliminated lane mask and FSM state. */
    public static final class Out {
        public final StockLanes.Rec rec;
        /** Bitmask of lanes eliminated because every non-grey arrow goes the opposite side or U-turn only. */
        public final int elimMask;
        /** Best cost of picked lane(s), or Integer.MAX_VALUE when none picked. */
        public final int bestCost;
        /** FSM state after this evaluation. */
        public final int state;

        Out(StockLanes.Rec rec, int elimMask, int bestCost, int state) {
            this.rec = rec;
            this.elimMask = elimMask;
            this.bestCost = bestCost;
            this.state = state;
        }
    }

    /** Pure geometric glyph bitmask of lane k (independent of blue/white/grey color). */
    static int laneGlyphMask(byte[] f, int k) {
        if (f == null || k < 0 || 19 + 3 * k + 2 >= f.length) return 0;
        int st = f[3 + k] & 0xff;
        int mask = 0;
        for (int j = 0; j < 3; j++) {
            int c = (st >> (2 * j)) & 3;
            if (c == 0) continue;
            int g = StockLanes.glyph(f[19 + 3 * k + j] & 0xff);
            if (g != 0) mask |= 1 << g;
        }
        return mask;
    }

    /** Per-path stateful session (one for live AA / Path B, one for Path A shadow). */
    public static final class Session {
        int state = ST_IDLE;
        int lastEv = -1, lastSd = -1, lastN = -1, lastBd = -1;
        int lastFirstSig = -1, lastLastSig = -1, lastPic;
        int lockedPick = 0, lockedArrows = 0, lockedCost = INF;
        int pendingPick = 0, pendingCount = 0;
        // d(bd - dm)/dt stability tracker
        int prevDiff = Integer.MIN_VALUE;
        long prevAt = Long.MIN_VALUE;
        boolean diffStable = false;
        /** the metres to the turn when this picture came */
        int came = -1;

        public synchronized void reset() {
            state = ST_IDLE;
            lastEv = -1; lastSd = -1; lastN = -1; lastBd = -1;
            lastFirstSig = -1; lastLastSig = -1;
            lockedPick = 0; lockedArrows = 0; lockedCost = INF;
            pendingPick = 0; pendingCount = 0;
            prevDiff = Integer.MIN_VALUE;
            prevAt = Long.MIN_VALUE;
            diffStable = false;
        }

        public synchronized Out eval(byte[] f, int n, int[] cur, long[] next, int gap, int bd, int kmh, int dm, long nowMs, Config cfg) {
            return eval(f, n, cur, next, gap, bd, kmh, dm, nowMs, cfg, -1);
        }

        /** cameM: the metres to the turn when the picture came; -1: this session's own memory (another picture or turn than the last = it comes now) */
        public synchronized Out eval(byte[] f, int n, int[] cur, long[] next, int gap, int bd, int kmh, int dm, long nowMs, Config cfg, int cameM) {
            Config c = cfg == null ? Config.DEFAULT : cfg;
            if (cur == null || f == null || n <= 0 || n > StockLanes.MAX_LANES) {
                reset();
                return new Out(new StockLanes.Rec(0, 0, 0, "v2/cur-none"), 0, INF, ST_IDLE);
            }
            int ev = cur[0], sd = cur[1];
            boolean pocketOpened = false;
            int pocketBit = 0;
            // Detect new junction: maneuver changed, distance jumped up > 40 m, or lane count changed
            // (#59 pocketMode: when road widens by 1 pocket lane on the same maneuver, preserve TTC lock-on & FSM state)
            boolean distJump = lastBd > 0 && bd > lastBd + extVals[EXT_JUMP_M];
            int firstSig = laneGlyphMask(f, 0);
            int lastSig = laneGlyphMask(f, n - 1);
            if (cameM >= 0) came = cameM;
            else if (ev != lastEv || sd != lastSd || distJump || n != lastN || pictureSig(f, n) != lastPic) came = bd;
            if (ev != lastEv || sd != lastSd || distJump) {
                reset();
                lastEv = ev; lastSd = sd; lastN = n; lastFirstSig = firstSig; lastLastSig = lastSig;
            } else if (n != lastN) {
                if (c.pocketMode >= 1 && lastN > 0 && n == lastN + 1) {
                    int all = (1 << n) - 1;
                    // Audit 12-22 (pocket FSM direction): compare previous edge lanes (0 and n-1) against shifted positions
                    // to distinguish left insertion (k=1 matches old k=0 & k=n-1 matches old last) vs right insertion (k=0 matches old k=0 & k=n-2 matches old last).
                    int secondSig = n >= 2 ? laneGlyphMask(f, 1) : -1;
                    int prevLastSig = n >= 2 ? laneGlyphMask(f, n - 2) : -1;
                    boolean leftMatch = lastFirstSig >= 0 && secondSig == lastFirstSig && lastSig == lastLastSig && firstSig != lastFirstSig;
                    boolean rightMatch = lastFirstSig >= 0 && firstSig == lastFirstSig && prevLastSig == lastLastSig && lastSig != lastLastSig;
                    boolean insertedLeft;
                    if (leftMatch && !rightMatch) insertedLeft = true;
                    else if (rightMatch && !leftMatch) insertedLeft = false;
                    else insertedLeft = !StockLanes.remains(f, 0, StockLanes.A_LEFT | StockLanes.A_UT);
                    if (insertedLeft) {
                        lockedPick = (lockedPick << 1) & all;
                        if (sd == StockLanes.LEFT && !StockLanes.remains(f, 0, StockLanes.A_LEFT | StockLanes.A_UT)) {
                            pocketOpened = true; pocketBit = 1;
                        }
                    } else {
                        lockedPick &= all;
                        if (sd == StockLanes.RIGHT && !StockLanes.remains(f, n - 1, StockLanes.A_RIGHT)) {
                            pocketOpened = true; pocketBit = 1 << (n - 1);
                        }
                    }
                    pendingPick = 0;
                    pendingCount = 0;
                    lastN = n;
                    lastFirstSig = firstSig;
                    lastLastSig = lastSig;
                } else {
                    reset();
                    lastEv = ev; lastSd = sd; lastN = n; lastFirstSig = firstSig; lastLastSig = lastSig;
                }
            } else {
                if (perPicture && pictureSig(f, n) != lastPic) {   // the next junction's picture for the same maneuver and as many lanes: its own choice
                    reset();
                    lastEv = ev; lastSd = sd; lastN = n;
                }
                lastFirstSig = firstSig;
                lastLastSig = lastSig;
            }
            lastPic = pictureSig(f, n);
            // Track d(bd - dm)/dt stability
            if (bd > 0 && dm >= 0) {
                int diff = bd - dm;
                if (prevDiff != Integer.MIN_VALUE && prevAt != Long.MIN_VALUE && nowMs > prevAt && nowMs - prevAt <= 4000L) {
                    double rate = Math.abs(diff - prevDiff) * 1000.0 / (double) (nowMs - prevAt);
                    diffStable = rate <= (extVals[EXT_RATE_10] / 10.0);
                } else {
                    diffStable = false;
                }
                prevDiff = diff;
                prevAt = nowMs;
            } else {
                diffStable = false;
            }

            double vMs = speedMs(kmh);
            double tTurn = bd > 0 ? bd / vMs : -1.0;

            // Compute raw stateless score
            Out raw = score(f, n, cur, next, gap, bd, kmh, dm, diffStable, c, came);
            int rawPick = raw.rec.pick;
            int rawCand = raw.rec.cand;

            // Passing lock: when very close to maneuver (<= passDistM or <= passTtc10/10 s) and already locked, hold valid locked lanes
            boolean inPassing = bd > 0 && (bd <= c.passDistM || (tTurn >= 0 && tTurn <= c.passTtc10 / 10.0));
            if (inPassing && !raw.rec.why.endsWith(CAME) && lockedPick != 0 && (state == ST_LOCKED || state == ST_PASSING)) {
                int validLocked = lockedPick & ((1 << n) - 1);
                if (validLocked != 0 && (rawCand == 0 || (validLocked & rawCand) != 0)) {
                    state = ST_PASSING;
                    lastBd = bd;
                    int kept = rawCand != 0 ? (validLocked & rawCand) : validLocked;
                    int arrows = raw.rec.arrows != 0 ? raw.rec.arrows : lockedArrows;
                    return new Out(new StockLanes.Rec(rawCand != 0 ? rawCand : kept, kept, arrows, "v2/pass-lock/" + raw.rec.why), raw.elimMask, lockedCost, state);
                }
            }

            if (rawPick == 0) {
                pendingPick = 0; pendingCount = 0;
                if (state == ST_PASSING) {
                    state = ST_CLEARED;
                    lockedPick = 0;
                } else if (state == ST_IDLE) {
                    state = ST_APPROACH;
                }
                lastBd = bd;
                return new Out(raw.rec, raw.elimMask, raw.bestCost, state);
            }

            // Hysteresis when switching from an already-locked pick during APPROACH / LOCKED
            // (#59 pocketMode: if a dedicated turn pocket just opened on the maneuver side and is in rawPick, accept immediately)
            boolean pocketImmediate = pocketOpened && (rawPick & pocketBit) != 0;
            if (!pocketImmediate && lockedPick != 0 && rawPick != lockedPick && (lockedPick & rawCand) == lockedPick) {
                int prevBest = laneSetMinCost(f, n, lockedPick, raw.rec.arrows, cur, next, gap, vMs, c);
                boolean bigGain = raw.bestCost + c.hystCost <= prevBest;
                if (!bigGain) {
                    if (pendingPick == rawPick) {
                        pendingCount++;
                    } else {
                        pendingPick = rawPick;
                        pendingCount = 1;
                    }
                    if (pendingCount < 2) {
                        lastBd = bd;
                        return new Out(new StockLanes.Rec(rawCand, lockedPick, lockedArrows, "v2/hyst-hold/" + raw.rec.why), raw.elimMask, prevBest, state);
                    }
                }
            }

            lockedPick = rawPick;
            lockedArrows = raw.rec.arrows;
            lockedCost = raw.bestCost;
            pendingPick = 0;
            pendingCount = 0;
            state = inPassing ? ST_PASSING : ST_LOCKED;
            lastBd = bd;
            return new Out(raw.rec, raw.elimMask, raw.bestCost, state);
        }
    }

    /** Stateless evaluation (for single-frame unit tests or A-path shadow without temporal state). */
    public static Out evalOnce(byte[] f, int n, int[] cur, long[] next, int gap, int bd, int kmh, int dm, Config cfg) {
        return evalOnce(f, n, cur, next, gap, bd, kmh, dm, cfg, bd);
    }

    /** the same for a picture that came {@code cameM} metres before the turn */
    static Out evalOnce(byte[] f, int n, int[] cur, long[] next, int gap, int bd, int kmh, int dm, Config cfg, int cameM) {
        return score(f, n, cur, next, gap, bd, kmh, dm, false, cfg == null ? Config.DEFAULT : cfg, cameM);
    }

    /** the end of the reason of a picture that came right before the turn without a distance */
    private static final String CAME = "-new";

    static double speedMs(int kmh) {
        int[] e = extVals;
        int k = kmh > 0 ? kmh : e[EXT_DEF_KMH];
        if (k < e[EXT_MIN_KMH]) k = e[EXT_MIN_KMH];
        if (k > e[EXT_MAX_KMH]) k = e[EXT_MAX_KMH];
        return k / 3.6;
    }

    /** Count non-grey arrow slots drawn in lane k. */
    private static int arrowCount(byte[] f, int k) {
        int st = f[3 + k] & 0xff;
        int cnt = 0;
        for (int j = 0; j < 3; j++) {
            int c = (st >> (2 * j)) & 3;
            if (c != 0 && c != 3) cnt++;
        }
        return cnt;
    }

    /** True when every non-grey drawn arrow in lane k belongs to {@code arrows}. */
    private static boolean isDedicated(byte[] f, int k, int arrows) {
        int st = f[3 + k] & 0xff;
        boolean any = false;
        for (int j = 0; j < 3; j++) {
            int c = (st >> (2 * j)) & 3;
            if (c == 0 || c == 3) continue;
            int g = StockLanes.glyph(f[19 + 3 * k + j] & 0xff);
            if (g == 0 || (arrows & (1 << g)) == 0) return false;
            any = true;
        }
        return any;
    }

    /** Per-lane cost = C_cur + C_next(t_gap) + C_conflict. */
    static int laneCost(byte[] f, int k, int candMask, int arrows, boolean isFallbackAny, int[] cur, long[] next, int gap, double vMs, Config cfg) {
        int cCur = isDedicated(f, k, arrows) ? 0 : cfg.cShared;
        if (isFallbackAny) cCur += 10;
        // Slight congestion penalty when a lane mixes 3 directions (straight+left+right)
        if (arrowCount(f, k) >= 3) cCur += 8;

        int cNext = 0;
        if (next != null && next.length >= 3 && gap >= 0) {
            int nev = (int) next[0], nsd = (int) next[1];
            boolean nextSide = nsd == StockLanes.LEFT || nsd == StockLanes.RIGHT;
            boolean sameAsCur = cur != null && nev == cur[0] && nsd == cur[1];
            boolean nextStraight = nev == StockLanes.EV_STRAIGHT || nev == StockLanes.EV_NAME_CHANGE;
            if (nextSide && !sameAsCur && !nextStraight) {
                double tGap = gap / vMs;
                double horizon = cfg.tGapMax;
                if (nev == StockLanes.EV_OFF_RAMP || nev == StockLanes.EV_FORK
                        || (cur != null && (cur[0] == StockLanes.EV_OFF_RAMP || cur[0] == StockLanes.EV_FORK))) {
                    horizon *= 1.5;
                }
                if (tGap < horizon) {
                    int endK = StockLanes.end(candMask, nsd);
                    int laneDist = Math.abs(k - endK);
                    double urgency = (horizon - tGap) / horizon;
                    cNext = (int) Math.round(45.0 * urgency * laneDist);
                }
            }
        }
        return cCur + cNext;
    }

    private static int laneSetMinCost(byte[] f, int n, int mask, int arrows, int[] cur, long[] next, int gap, double vMs, Config cfg) {
        int best = INF;
        for (int k = 0; k < n; k++) {
            if ((mask & (1 << k)) == 0) continue;
            int cost = laneCost(f, k, mask, arrows, false, cur, next, gap, vMs, cfg);
            if (cost < best) best = cost;
        }
        return best;
    }

    private static Out score(byte[] f, int n, int[] cur, long[] next, int gap, int bd, int kmh, int dm, boolean diffStable, Config cfg, int cameM) {
        if (cur == null || f == null || n <= 0 || n > StockLanes.MAX_LANES) {
            return new Out(new StockLanes.Rec(0, 0, 0, "v2/cur-none"), 0, INF, ST_IDLE);
        }
        int ev = cur[0], sd = cur[1];
        boolean side = sd == StockLanes.LEFT || sd == StockLanes.RIGHT;
        int arrows, any = 0;
        boolean narrow;
        String kind;
        switch (ev) {
            case StockLanes.EV_SLIGHT:
            case StockLanes.EV_TURN:
            case StockLanes.EV_SHARP:
                if (!side) return new Out(new StockLanes.Rec(0, 0, 0, "v2/turn-noside"), 0, INF, ST_APPROACH);
                any = sd == StockLanes.LEFT ? StockLanes.A_LEFT : StockLanes.A_RIGHT;
                arrows = ev == StockLanes.EV_SLIGHT ? (sd == StockLanes.LEFT ? StockLanes.A_SLL : StockLanes.A_SLR)
                        : ev == StockLanes.EV_TURN ? (sd == StockLanes.LEFT ? StockLanes.A_L : StockLanes.A_R)
                        : (sd == StockLanes.LEFT ? StockLanes.A_SHL : StockLanes.A_SHR);
                narrow = true;
                kind = "turn";
                break;
            case StockLanes.EV_STRAIGHT:
            case StockLanes.EV_NAME_CHANGE:
                arrows = StockLanes.A_ST;
                narrow = true;
                kind = "straight";
                break;
            case StockLanes.EV_UTURN:
                arrows = StockLanes.A_UT;
                narrow = false;
                kind = "uturn";
                break;
            case StockLanes.EV_OFF_RAMP:
                if (!side) return new Out(new StockLanes.Rec(0, 0, 0, "v2/exit-noside"), 0, INF, ST_APPROACH);
                arrows = sd == StockLanes.LEFT ? (StockLanes.A_SLL | StockLanes.A_L) : (StockLanes.A_SLR | StockLanes.A_R);
                narrow = false;
                kind = "exit";
                break;
            case StockLanes.EV_FORK:
                if (!side) return new Out(new StockLanes.Rec(0, 0, 0, "v2/fork-noside"), 0, INF, ST_APPROACH);
                arrows = sd == StockLanes.LEFT ? StockLanes.A_SLL : StockLanes.A_SLR;
                narrow = true;
                kind = "fork";
                break;
            case StockLanes.EV_ON_RAMP:
            case StockLanes.EV_MERGE:
            case StockLanes.EV_ROUND_ENTER:
            case StockLanes.EV_ROUND_EXIT:
            case StockLanes.EV_ROUND:
                return new Out(new StockLanes.Rec(0, 0, 0, "v2/white-kind"), 0, INF, ST_APPROACH);
            default:
                return new Out(new StockLanes.Rec(0, 0, 0, "v2/not-lane"), 0, INF, ST_APPROACH);
        }

        int[] m = metres;
        if (nearer && dm < 0 && bd > 0 && cameM > 0 && cameM <= m[NEW]) {   // the next junction's picture as likely as this one's
            return new Out(new StockLanes.Rec(0, 0, 0, "v2/ttc-gap/" + kind + CAME), 0, INF, ST_APPROACH);
        }

        int all = (1 << n) - 1;
        boolean sideKind = "turn".equals(kind) || "exit".equals(kind) || "fork".equals(kind);
        boolean isExitOrFork = ev == StockLanes.EV_OFF_RAMP || ev == StockLanes.EV_FORK;
        int left = all;
        int elimMask = 0;
        int straight = 0;

        if (sideKind) {
            int gone = (sd == StockLanes.LEFT ? StockLanes.A_RIGHT : StockLanes.A_LEFT) | StockLanes.A_UT;
            left = 0;
            for (int k = 0; k < n; k++) {
                if (StockLanes.remains(f, k, gone)) left |= 1 << k;
                else elimMask |= 1 << k;
            }
            if (left == 0) {
                return new Out(new StockLanes.Rec(0, 0, 0, "v2/" + kind + "/elim-none"), elimMask, INF, ST_APPROACH);
            }
            straight = StockLanes.lanesWith(f, n, left, StockLanes.A_ST);
        } else if ("uturn".equals(kind)) {
            straight = StockLanes.lanesWith(f, n, all, StockLanes.A_ST);
        }

        // Topological feasibility check on this frame
        int exactCand = StockLanes.lanesWith(f, n, all, arrows);
        int anyCand = exactCand == 0 && any != 0 ? StockLanes.lanesWith(f, n, all, any) : 0;
        boolean topoCanExec = (exactCand | anyCand) != 0;

        double vMs = speedMs(kmh);

        // Stage 1: TTC + topological alignment when dm (stock 0x17e6) is available
        boolean rslip = false;
        if ((sideKind || ("uturn".equals(kind) && side)) && bd > 0) {
            if (dm >= 0) {
                int[] e = extVals;
                double tTurn = bd / vMs;
                double tLane = dm / vMs;
                double dt = tTurn - tLane; // > 0 means stock lane section is BEFORE the turn
                double win = (isExitOrFork || kmh >= e[EXT_HWY_KMH]) ? (cfg.ttcHwy10 / 10.0) : (cfg.ttcTown10 / 10.0);
                // Widen slightly for >=1km rounding quantization
                if (Math.max(bd, dm) >= 1000) win += 150.0 / vMs;
                double effWin = (topoCanExec && diffStable) ? win * 1.25 : win;
                double beforeMul = e[EXT_BEFORE_X10] / 10.0;
                int shortBy = bd - dm;   // metres, as dt
                boolean near = nearer && shortBy <= m[SAME] && shortBy >= -m[BEHIND];
                boolean isRightTurn = (ev == StockLanes.EV_SLIGHT || ev == StockLanes.EV_TURN || ev == StockLanes.EV_SHARP) && sd == StockLanes.RIGHT;
                int arrivalM = cameM > 0 ? cameM : bd;
                boolean nextClaimsSection = next != null && gap > 0 && dm >= bd + gap - m[SAME];
                rslip = perPicture && nearer && rslipOn && rslipMaxM > 0 && isRightTurn && !near
                        && dm > bd && (dm - bd) <= rslipMaxM
                        && arrivalM > m[BEFORE] && !nextClaimsSection
                        && rightmostHasRightArrow(f, n);
                if (near || rslip) dt = 0;   // the turn's own junction (or right-turn slip lane up to rslipMaxM behind phone turn)
                if (dt > win * beforeMul && (!nearer || shortBy > m[BEFORE])) {
                    if (straight == 0) {
                        return new Out(new StockLanes.Rec(0, 0, 0, "v2/ttc-before/" + kind + "-none"), elimMask, INF, ST_APPROACH);
                    }
                    int pick = 1 << StockLanes.end(straight, sd);
                    int effElim = cfg.greyMode >= 1 ? (elimMask | (all & ~straight)) : elimMask;
                    return new Out(new StockLanes.Rec(straight, pick, StockLanes.A_ST, "v2/ttc-before/" + kind), effElim, 10, ST_APPROACH);
                }
                if (perPicture && dt < -effWin) {   // the lanes are of a junction behind the turn: white, as v1's sectionAt; StockHold paints them when the turn is passed
                    return new Out(new StockLanes.Rec(0, 0, 0, "v2/ttc-gap/" + kind + "-behind"), 0, INF, ST_APPROACH);
                }
                if (Math.abs(dt) > effWin) {
                    if (nearer && (dt > win * beforeMul || !(isExitOrFork || kmh >= e[EXT_HWY_KMH]))) {   // neither: nothing is said
                        return new Out(new StockLanes.Rec(0, 0, 0, "v2/ttc-gap/" + kind), 0, INF, ST_APPROACH);
                    }
                    // Between window and before-turn: only proceed if topology confirms and close enough, else white
                    double farM = isExitOrFork ? Math.min(1500.0, Math.max(400.0, vMs * 40.0)) : Math.min(450.0, Math.max(140.0, vMs * 16.0));
                    if (!topoCanExec || bd > farM) {
                        return new Out(new StockLanes.Rec(0, 0, 0, "v2/ttc-gap/" + kind), elimMask, INF, ST_APPROACH);
                    }
                }
            } else if (sideKind) {
                // No 0x17e6 dm: TTC-scaled far horizon instead of fixed 300m
                double farLim = isExitOrFork
                        ? Math.min(1500.0, Math.max(450.0, vMs * 42.0))
                        : Math.min(500.0, Math.max(150.0, vMs * 18.0));
                if (bd > farLim && straight != 0) {
                    int pick = 1 << StockLanes.end(straight, sd);
                    // Audit 12-22 (Opus D2): without 0x17e6 stock lane distance (dm < 0), do NOT grey out same-side turn lanes
                    // because this frame may already belong to the upcoming turn rather than a preceding intersection.
                    return new Out(new StockLanes.Rec(straight, pick, StockLanes.A_ST, "v2/ttc-far/" + kind), elimMask, 10, ST_APPROACH);
                }
            }
        }

        // Stage 2: Candidate selection + continuous minimum lane-change cost scoring
        boolean isFallbackAny = false;
        int cand = exactCand;
        int usedArrows = arrows;
        String usedKind = kind;
        if (cand == 0 && anyCand != 0) {
            cand = anyCand;
            usedArrows = any;
            usedKind = "turn-any";
            isFallbackAny = true;
        }
        if (cand == 0) {
            if (!sideKind) {
                return new Out(new StockLanes.Rec(0, 0, 0, "v2/" + kind + "/no-cand"), elimMask, INF, ST_APPROACH);
            }
            if (ev == StockLanes.EV_FORK && straight != 0) {
                int pick = 1 << StockLanes.end(straight, sd);
                return new Out(new StockLanes.Rec(straight, pick, StockLanes.A_ST, "v2/fork-straight"), elimMask, 15, ST_APPROACH);
            }
            int keep = (sd == StockLanes.LEFT ? StockLanes.A_LEFT : StockLanes.A_RIGHT) | StockLanes.A_ST;
            int pick = 1 << StockLanes.end(left, sd);
            return new Out(new StockLanes.Rec(left, pick, keep, "v2/elim/" + kind), elimMask, 20, ST_APPROACH);
        }

        int stage2Elim = (cfg.greyMode >= 2 && cand != 0) ? (elimMask | (all & ~cand)) : elimMask;
        String rslipTag = rslip ? "/rslip" : "";
        if (!narrow) {
            return new Out(new StockLanes.Rec(cand, cand, usedArrows, "v2/" + usedKind + rslipTag), stage2Elim, 0, ST_LOCKED);
        }

        int[] costs = new int[n];
        int minCost = INF;
        for (int k = 0; k < n; k++) {
            if ((cand & (1 << k)) == 0) {
                costs[k] = INF;
                continue;
            }
            costs[k] = laneCost(f, k, cand, usedArrows, isFallbackAny, cur, next, gap, vMs, cfg);
            if (costs[k] < minCost) minCost = costs[k];
        }
        int pick = 0;
        for (int k = 0; k < n; k++) {
            if (costs[k] < INF && costs[k] <= minCost + cfg.cMargin) {
                pick |= 1 << k;
            }
        }
        String why = "v2/" + usedKind + rslipTag + (pick != cand ? "/cost-narrow" : "/cost-all");
        return new Out(new StockLanes.Rec(cand, pick, usedArrows, why), stage2Elim, minCost, ST_LOCKED);
    }

    /** Stage 4: paint picked arrows blue (2), and optionally dim eliminated impossible lanes to grey (3). */
    public static void paintV2(byte[] w, int n, StockLanes.Rec r, int elimMask, boolean greyOn) {
        StockLanes.paint(w, n, r);
        if (!greyOn || elimMask == 0 || w == null) return;
        for (int k = 0; k < n; k++) {
            if ((elimMask & (1 << k)) == 0 || (r.pick & (1 << k)) != 0) continue;
            int st = w[3 + k] & 0xff;
            for (int j = 0; j < 3; j++) {
                int c = (st >> (2 * j)) & 3;
                if (c == 1) st = (st & ~(3 << (2 * j))) | (3 << (2 * j));
            }
            w[3 + k] = (byte) st;
        }
    }
}
