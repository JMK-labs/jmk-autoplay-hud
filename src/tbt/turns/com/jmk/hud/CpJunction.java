package com.jmk.hud;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud h41 (AGPL-3.0, as this package; JMK clean-room implementation):
 * CarPlay highway junction picture selector (10 Korean Gen5W PE14 templates) for
 * {@code com.hkmc.cluster.NavigationCluster.updateCluDataNew_14(int, int, int, int, int)}.
 * Pure Java 7 (KitKat API 19 safe, zero Android compile-time links).
 *
 * <p>Selects one of the 10 verified highway split templates {@code (imageA, imageB)} only when ALL
 * strict evidence aligns:
 * <ol>
 *   <li>Kill switch {@link #PROP_OFF} ({@code "persist.gen5w.hud.cpjunc.off"}, 28 B &lt;= 31 B) is not enabled</li>
 *   <li>Active route ({@code routeState == 1}) and supported highway/branch maneuver type
 *       ({@code 8, 13, 14, 22, 23, 51, 52, 53})</li>
 *   <li>Distance inside {@code [MIN_START_M (30 m), windowMeters]} for opening a new picture
 *       (with {@code < 30 m} latch protection and {@code >= 30 m} re-evaluation for an already-shown maneuver)</li>
 *   <li>Explicit lane-link match when the maneuver carries {@code DV > 0}
 *       ({@code LinkedLaneGuidanceInfoIndex == laneSetIndex})</li>
 *   <li>Pure structural lane split: every lane is pure through ({@code 1}), pure right ({@code 2, 3}),
 *       or pure left ({@code 7, 8}) — no mixed/sharp/U-turn lanes — arranged as 1..2 edge exit lanes
 *       beside at least 1 through lane</li>
 *   <li>Explicit recommendation ({@code status == 2} AND at least one valid highlight angle in {@code -180..180},
 *       ignoring iAP2 sentinel {@code 1000}) consistent with exit vs pass-through mode</li>
 * </ol>
 *
 * <p><b>The 10 PE14 templates {@code (imageA, imageB)} sent as {@code (A, B, 65535, 0, 0)}:</b>
 * <pre>
 *   1) EXIT  RIGHT  e=1  n>=3  next != right-exit  -> (10193, 10194)
 *   2) EXIT  RIGHT  e=1  n>=3  next in {8,23,53}   -> (10168, 10170)
 *   3) EXIT  RIGHT  e=1  n==2  any                 -> (10046, 10047)
 *   4) EXIT  RIGHT  e=2  n>=4  any                 -> (10320, 10322)
 *   5) EXIT  LEFT   e=1  n>=3  any                 -> (10016, 10018)
 *   6) PAST  RIGHT  e=1  n>=3  (KeepLeft 13)       -> (10193, 10195)
 *   7) PAST  RIGHT  e=1  n==2  (KeepLeft 13)       -> (10046, 10048)
 *   8) PAST  RIGHT  e=2  n>=4  (KeepLeft 13)       -> (10320, 10323)
 *   9) PAST  LEFT   e=1  n>=3  (KeepRight 14)      -> (10016, 10017)
 *  10) PAST  LEFT   e=1  n==2  (KeepRight 14)      -> (10001, 10002)
 * </pre>
 *
 * <p><b>HKMC_DiPO.delta &amp; HKMC_Navi_ExSL.delta integration points (hook interface for merger;
 * do not edit delta in pure-module branch):</b>
 * <pre>
 *   1) com.daudio.app.dipo.e.u.applyLanes(Ljava/lang/Object;)V (after RawLanes.decode / laneOne):
 *      - Build CpJunction.Lane[n] via CpJunction.laneFromRaw(status, angles, hl) and cache current
 *        (laneSetIndex, lanes) for the active CarPlay route.
 *   2) com.daudio.app.dipo.e.u.a(Ljava/lang/Integer;Ljava/lang/Object;)V (after TBT update):
 *      - Extract maneuverKey (curIdx), routeState (c.aR), maneuverType (cur.DM),
 *        nextManeuverType (next != null ? next.DM : -1), meters (exact/guidance), windowMeters (Near.window()),
 *        linkedLaneIndex (cur.DV), laneSetIndex, lanes.
 *      - CpJunction.Action act = CpJunction.evaluate(key, state, type, nextType, meters, win, dv, setIdx, lanes);
 *      - If act.kind == ACTION_SHOW:
 *          u.Ak.updateCluDataNew_14(act.imageA, act.imageB, CpJunction.RESERVED_C, 0, 0);
 *          if (!CpJunction.markSent(act.epoch, key, act.imageA, act.imageB, setIdx, act.laneSignature, nextType)) {
 *              u.Ak.updateCluDataNew_14(CpJunction.CLEAR_VAL, CpJunction.CLEAR_VAL, CpJunction.RESERVED_C, 0, 0);
 *          }
 *        Else if act.kind == ACTION_CLEAR:
 *          u.Ak.updateCluDataNew_14(CpJunction.CLEAR_VAL, CpJunction.CLEAR_VAL, CpJunction.RESERVED_C, 0, 0);
 *   3) com.daudio.app.dipo.e.u.clearHudExtras()V / e/c.ad()V / e/m.onSessionFinalized(...):
 *      - if (CpJunction.clear()) u.Ak.updateCluDataNew_14(65535, 65535, 65535, 0, 0);
 *   4) HKMC_Navi_ExSL com.mnsoft.navi.message.a.b(I[I[D[Ljava/lang/String;)V (entry):
 *      - if (!CpJunction.stockKeep(p0, p1, projectionRouteActive)) return;
 * </pre>
 *
 * <p>Nothing in the public API throws into caller code.
 */
public final class CpJunction {
    /** Kill switch property (28 UTF-8 bytes &lt;= KitKat 31B PROP_NAME_MAX - 1). "1" or "true" disables selector. */
    public static final String PROP_OFF = "persist.gen5w.hud.cpjunc.off";

    /** Cluster PE14 (0x17e4) wire constants for updateCluDataNew_14(A, B, C, D, E). */
    public static final int MSG_PE14 = 0x17e4;
    public static final int RESERVED_C = 65535;
    public static final int CLEAR_VAL = 65535;

    /** Minimum remaining distance (m) to open a new highway junction picture. */
    public static final int MIN_START_M = 30;
    /** 0.8.4: signed server param hud_turn_cfg (26 B <= 31 B; 4th field = juncMinM 10..150) */
    public static final String P_TURN_CFG = "persist.gen5w.hud.turn.cfg";

    /** Runtime min-start distance from hud_turn_cfg (4th field, 10..150 m); default MIN_START_M (30). */
    static int minStartM() {
        try {
            PropSource ps = propSource;
            String raw = ps != null ? ps.get(P_TURN_CFG) : "";
            if (raw == null || raw.length() == 0 || raw.length() > 64) return MIN_START_M;
            String[] p = raw.trim().split(";");
            if (p.length != 6) return MIN_START_M;
            int v = Integer.parseInt(p[3].trim());
            return v < 10 ? 10 : (v > 150 ? 150 : v);
        } catch (Throwable ignored) {
            return MIN_START_M;
        }
    }
    /** Maximum lanes supported in a CarPlay/cluster lane set. */
    public static final int MAX_LANES = 8;

    /** iAP2 RouteGuidanceState active value. */
    public static final int ROUTE_ACTIVE = 1;
    /** iAP2 LaneStatus preferred value (blue arrow). */
    public static final int STATUS_PREFERRED = 2;

    /** Supported CarPlay ManeuverType (DM) constants. */
    public static final int MAN_OFF_RAMP = 8;
    public static final int MAN_KEEP_LEFT = 13;
    public static final int MAN_KEEP_RIGHT = 14;
    public static final int MAN_HWY_OFF_LEFT = 22;
    public static final int MAN_HWY_OFF_RIGHT = 23;
    public static final int MAN_CHG_HWY = 51;
    public static final int MAN_CHG_HWY_LEFT = 52;
    public static final int MAN_CHG_HWY_RIGHT = 53;

    /** Direction classes (same numbering as Lanes.laneIcon: 1 straight, 2-4 right, 5 U-turn, 6-8 left). */
    public static final int DIR_STRAIGHT = 1;
    public static final int DIR_SLIGHT_RIGHT = 2;
    public static final int DIR_RIGHT = 3;
    public static final int DIR_SHARP_RIGHT = 4;
    public static final int DIR_UTURN = 5;
    public static final int DIR_SHARP_LEFT = 6;
    public static final int DIR_LEFT = 7;
    public static final int DIR_SLIGHT_LEFT = 8;

    /** Pure lane structural categories. */
    public static final int LANE_OTHER = 0;
    public static final int LANE_THROUGH = 1;
    public static final int LANE_RIGHT = 2;
    public static final int LANE_LEFT = 3;

    /** Branch traversal mode and branch side. */
    public static final int MODE_NONE = 0;
    public static final int MODE_EXIT = 1;
    public static final int MODE_PAST = 2;

    public static final int SIDE_NONE = 0;
    public static final int SIDE_RIGHT = 1;
    public static final int SIDE_LEFT = 2;

    /** Selection / rejection reason codes (numeric only). */
    public static final int WHY_NONE = 0;
    public static final int WHY_OFF = 1;
    public static final int WHY_INACTIVE = 2;
    public static final int WHY_TYPE = 10;
    public static final int WHY_DISTANCE = 11;
    public static final int WHY_NOLANES = 12;
    public static final int WHY_LINK = 13;
    public static final int WHY_SHAPE = 14;
    public static final int WHY_RECOMMEND = 15;
    public static final int WHY_TEMPLATE = 16;
    public static final int WHY_BOTH = 17;

    /** Runtime evaluation actions for updateCluDataNew_14 hook. */
    public static final int ACTION_NONE = 0;
    public static final int ACTION_SHOW = 1;
    public static final int ACTION_KEEP = 2;
    public static final int ACTION_CLEAR = 3;

    private static final int MASK_THROUGH = 1 << DIR_STRAIGHT;
    private static final int MASK_RIGHT = (1 << DIR_SLIGHT_RIGHT) | (1 << DIR_RIGHT);
    private static final int MASK_LEFT = (1 << DIR_LEFT) | (1 << DIR_SLIGHT_LEFT);

    /** Pluggable system-property reader (tests override; production reads SystemProperties by reflection). */
    public interface PropSource {
        String get(String key);
    }

    private static final PropSource REAL_PROPS = new PropSource() {
        private Method getM;
        private boolean failed;

        public String get(String key) {
            if (failed) return "";
            try {
                if (getM == null) {
                    getM = Class.forName("android.os.SystemProperties")
                            .getMethod("get", String.class, String.class);
                }
                Object v = getM.invoke(null, key, "");
                return v == null ? "" : String.valueOf(v);
            } catch (Throwable t) {
                failed = true;
                return "";
            }
        }
    };

    private static volatile PropSource propSource = REAL_PROPS;

    /** Classified lane entry (pure structural class + explicit recommendation bit). */
    public static final class Lane {
        public final int laneClass;
        public final boolean recommended;

        public Lane(int laneClass, boolean recommended) {
            this.laneClass = laneClass;
            this.recommended = recommended;
        }
    }

    /** Immutable result of {@link #select} / {@link #decide}. {@code imageA == 0} means unselected. */
    public static final class Selection {
        public final int imageA;
        public final int imageB;
        public final int mode;
        public final int side;
        public final int exitLanes;
        public final int totalLanes;
        public final int why;

        private Selection(int imageA, int imageB, int mode, int side, int exitLanes, int totalLanes, int why) {
            this.imageA = imageA;
            this.imageB = imageB;
            this.mode = mode;
            this.side = side;
            this.exitLanes = exitLanes;
            this.totalLanes = totalLanes;
            this.why = why;
        }

        public boolean selected() {
            return why == WHY_NONE && imageA > 0 && imageB > 0;
        }

        static Selection hit(int a, int b, int mode, int side, int exitLanes, int totalLanes) {
            return new Selection(a, b, mode, side, exitLanes, totalLanes, WHY_NONE);
        }

        static Selection miss(int why) {
            return new Selection(0, 0, MODE_NONE, SIDE_NONE, 0, 0, why);
        }
    }

    /** Runtime action returned by {@link #evaluate} for {@code updateCluDataNew_14}. */
    public static final class Action {
        public final int kind;
        public final int imageA;
        public final int imageB;
        public final int why;
        public final int epoch;
        public final int laneSignature;

        private Action(int kind, int imageA, int imageB, int why, int epoch, int laneSignature) {
            this.kind = kind;
            this.imageA = imageA;
            this.imageB = imageB;
            this.why = why;
            this.epoch = epoch;
            this.laneSignature = laneSignature;
        }

        static Action none(int why, int epoch) {
            return new Action(ACTION_NONE, 0, 0, why, epoch, 0);
        }

        static Action show(Selection sel, int epoch, int laneSig) {
            return new Action(ACTION_SHOW, sel.imageA, sel.imageB, WHY_NONE, epoch, laneSig);
        }

        static Action keep(int a, int b, int epoch, int laneSig) {
            return new Action(ACTION_KEEP, a, b, WHY_NONE, epoch, laneSig);
        }

        static Action clear(int why, int epoch) {
            return new Action(ACTION_CLEAR, CLEAR_VAL, CLEAR_VAL, why, epoch, 0);
        }
    }

    // ------------------------------------------------------------------------------------------------ runtime latch state

    private static boolean shown;
    private static int shownKey = Integer.MIN_VALUE;
    private static int shownA;
    private static int shownB;
    private static int shownLaneSetIndex = -1;
    private static int shownLaneSig;
    private static int shownNextType = -1;
    private static int clearEpoch;

    private CpJunction() {
    }

    // ------------------------------------------------------------------------------------------------ kill switch

    /** Returns true when kill switch {@link #PROP_OFF} is active ("1" or "true"). */
    public static boolean isOff() {
        try {
            PropSource src = propSource;
            String raw = src == null ? "" : src.get(PROP_OFF);
            if (raw == null) return false;
            String v = raw.trim();
            return "1".equals(v) || "true".equalsIgnoreCase(v);
        } catch (Throwable t) {
            return false;
        }
    }

    static void setPropSource(PropSource source) {
        propSource = source == null ? REAL_PROPS : source;
    }

    // ------------------------------------------------------------------------------------------------ lane classification

    /** Maps a valid iAP2 lane angle in [-180, 180] to direction class 1..8 (0 if out of range, e.g. 1000 sentinel). */
    public static int angleToDirClass(int angle) {
        if (angle < -180 || angle > 180) return 0;
        if (angle >= 0) {
            if (angle <= 22) return DIR_STRAIGHT;
            if (angle <= 67) return DIR_SLIGHT_RIGHT;
            if (angle <= 112) return DIR_RIGHT;
            return angle <= 157 ? DIR_SHARP_RIGHT : DIR_UTURN;
        }
        int abs = -angle;
        if (abs <= 22) return DIR_STRAIGHT;
        if (abs <= 67) return DIR_SLIGHT_LEFT;
        if (abs <= 112) return DIR_LEFT;
        return abs <= 157 ? DIR_SHARP_LEFT : DIR_UTURN;
    }

    /**
     * Classifies one lane from its raw iAP2 angles and highlight angles (merging both sets, since TMAP/Kakao
     * may report straight arrows only in highlights). Returns {@link #LANE_THROUGH}, {@link #LANE_RIGHT},
     * {@link #LANE_LEFT}, or {@link #LANE_OTHER} for mixed/sharp/U-turn/empty lanes.
     */
    public static int classifyLane(int[] angles, int[] highlights) {
        int mask = 0;
        if (angles != null) {
            for (int i = 0; i < angles.length; i++) {
                int c = angleToDirClass(angles[i]);
                if (c != 0) mask |= 1 << c;
            }
        }
        if (highlights != null) {
            for (int i = 0; i < highlights.length; i++) {
                int c = angleToDirClass(highlights[i]);
                if (c != 0) mask |= 1 << c;
            }
        }
        return classifyMask(mask);
    }

    /** Classifies one lane from pre-decoded direction class ids (1..8). */
    public static int classifyDirClasses(int[] dirClasses) {
        if (dirClasses == null) return LANE_OTHER;
        int mask = 0;
        for (int i = 0; i < dirClasses.length; i++) {
            int c = dirClasses[i];
            if (c >= DIR_STRAIGHT && c <= DIR_SLIGHT_LEFT) {
                mask |= 1 << c;
            }
        }
        return classifyMask(mask);
    }

    private static int classifyMask(int mask) {
        if (mask == 0) return LANE_OTHER;
        if ((mask & ~MASK_THROUGH) == 0) return LANE_THROUGH;
        if ((mask & ~MASK_RIGHT) == 0) return LANE_RIGHT;
        if ((mask & ~MASK_LEFT) == 0) return LANE_LEFT;
        return LANE_OTHER;
    }

    /**
     * Explicit recommendation check: requires iAP2 {@code LaneStatus == 2 (preferred)} AND at least one valid
     * highlight angle in {@code [-180, 180]} (rejects sentinel {@code 1000} / empty highlights).
     */
    public static boolean isRecommended(int status, int[] highlights) {
        if (status != STATUS_PREFERRED || highlights == null) return false;
        for (int i = 0; i < highlights.length; i++) {
            if (highlights[i] >= -180 && highlights[i] <= 180) {
                return true;
            }
        }
        return false;
    }

    /** Builds a classified {@link Lane} from raw iAP2 0x5204 lane values ({@code RawLanes.status/angles/hl}). */
    public static Lane laneFromRaw(int status, int[] angles, int[] highlights) {
        return new Lane(classifyLane(angles, highlights), isRecommended(status, highlights));
    }

    // ------------------------------------------------------------------------------------------------ 0.7.1 (hud_aape14): lanes from a finished 0xF1 frame

    /**
     * The cluster's lane arrow image id (0..33) -> its direction class 1..8 (0: not a known id). Ids 1..8 are the plain arrows (the classes themselves); 9..33 are
     * the slot images of the multi-direction lanes, the inverse of {@code Lanes.SETS} (car-verified 2026-11-05; test/turnsout checks every row against Lanes.SETS).
     * Kept here because the Android Auto build (HKMC_GPM) ships CpJunction but not Lanes.
     */
    static final int[] GLYPH_CLASS = {
        0, 1, 2, 3, 4, 5, 6, 7, 8,        // 0 none, 1..8 plain
        1, 5, 6, 7, 8, 7, 8, 1, 4, 3, 2,  // 9 ST, 10 UT, 11 SHL, 12 L, 13 SLL, 14 L, 15 SLL, 16 ST, 17 SHR, 18 R, 19 SLR
        0, 2, 1, 0, 3, 4, 5, 6, 7, 0, 8,  // 20 -, 21 SLR, 22 ST, 23 -, 24 R, 25 SHR, 26 UT, 27 SHL, 28 L, 29 -, 30 SLL
        7, 3, 2,                          // 31 L, 32 R, 33 SLR
    };

    /** the direction class of one lane arrow image id (0: unknown) */
    static int glyphClass(int id) {
        return id >= 0 && id < GLYPH_CLASS.length ? GLYPH_CLASS[id] : 0;
    }

    /**
     * One lane of a finished 81-byte 0xF1 lane frame: its status byte (2 bits per arrow slot, slot 0 lowest: 0 not drawn, 1 white, 2 blue, 3 grey) and the image ids of its
     * three slots. The class is {@link #classifyDirClasses} of the drawn slots' directions ({@link #LANE_OTHER} when a drawn slot has an unknown id or none is drawn);
     * recommended = a drawn slot is blue (the lane the driver must use: the frame's form of iAP2 status 2 with a highlight).
     */
    public static Lane laneFromFrame(int status, int id0, int id1, int id2) {
        int[] ids = { id0 & 0xff, id1 & 0xff, id2 & 0xff };
        int[] cls = new int[3];
        boolean rec = false;
        boolean unknown = false;
        int n = 0;
        for (int j = 0; j < 3; j++) {
            int colour = (status >> (2 * j)) & 3;
            if (colour == 0) continue;
            int c = glyphClass(ids[j]);
            if (c == 0) unknown = true;
            cls[n++] = c;
            if (colour == 2) rec = true;
        }
        if (unknown || n == 0) return new Lane(LANE_OTHER, rec);
        int[] used = new int[n];
        System.arraycopy(cls, 0, used, 0, n);
        return new Lane(classifyDirClasses(used), rec);
    }

    /**
     * The lanes of a finished 0xF1 lane frame (byte 1 = lane count, byte 3 + k = lane k's status, bytes 19 + 3k .. 21 + 3k = its slot ids), or null: no frame, not 0xF1,
     * shorter than 81 bytes, no lane, or more than {@link #MAX_LANES}.
     */
    public static Lane[] lanesFromFrame(byte[] frame) {
        try {
            if (frame == null || frame.length < 81 || (frame[0] & 0xff) != 0xf1) return null;
            int n = frame[1] & 0xff;
            if (n == 0 || n > MAX_LANES) return null;
            Lane[] r = new Lane[n];
            for (int k = 0; k < n; k++) {
                r[k] = laneFromFrame(frame[3 + k] & 0xff, frame[19 + 3 * k], frame[20 + 3 * k], frame[21 + 3 * k]);
            }
            return r;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Returns true if {@code maneuverType} is one of the 8 supported highway/branch maneuver types. */
    public static boolean isSupportedType(int maneuverType) {
        switch (maneuverType) {
            case MAN_OFF_RAMP:
            case MAN_KEEP_LEFT:
            case MAN_KEEP_RIGHT:
            case MAN_HWY_OFF_LEFT:
            case MAN_HWY_OFF_RIGHT:
            case MAN_CHG_HWY:
            case MAN_CHG_HWY_LEFT:
            case MAN_CHG_HWY_RIGHT:
                return true;
            default:
                return false;
        }
    }

    /** Returns true if the following maneuver is a right highway exit (triggers continuous right-exit 10168/10170). */
    public static boolean isRightExitNext(int nextManeuverType) {
        return nextManeuverType == MAN_OFF_RAMP
                || nextManeuverType == MAN_HWY_OFF_RIGHT
                || nextManeuverType == MAN_CHG_HWY_RIGHT;
    }

    // ------------------------------------------------------------------------------------------------ pure 10-template selector

    /**
     * Pure structural + recommendation selector (without distance/link guards).
     * Returns unselected ({@code imageA == 0, imageB == 0}) when {@link #isOff()} is true or evidence is insufficient.
     */
    public static Selection select(int maneuverType, int nextManeuverType, Lane[] lanes) {
        try {
            if (isOff()) return Selection.miss(WHY_OFF);
            if (!isSupportedType(maneuverType)) return Selection.miss(WHY_TYPE);
            if (lanes == null || lanes.length == 0) return Selection.miss(WHY_NOLANES);
            int n = lanes.length;
            if (n < 2 || n > MAX_LANES) return Selection.miss(WHY_SHAPE);

            boolean hasLeft = false;
            boolean hasRight = false;
            for (int i = 0; i < n; i++) {
                Lane l = lanes[i];
                if (l == null || l.laneClass == LANE_OTHER) return Selection.miss(WHY_SHAPE);
                if (l.laneClass == LANE_LEFT) hasLeft = true;
                else if (l.laneClass == LANE_RIGHT) hasRight = true;
            }

            // Generic OffRamp(8) / ChangeHighway(51) cannot disambiguate a dual-sided split (both left & right branches).
            if ((maneuverType == MAN_OFF_RAMP || maneuverType == MAN_CHG_HWY) && hasLeft && hasRight) {
                return Selection.miss(WHY_BOTH);
            }

            // 0.6.9 (Naver Map CarPlay): directional branch maneuvers where all lanes carry 0-deg straight arrows (e.g. st=0,2,2 hl=-,0,0)
            // partition strictly by contiguous recommended edge lanes. Generic 8/51 are never guessed.
            if (!hasLeft && !hasRight) {
                return matchAllThrough(maneuverType, nextManeuverType, lanes);
            }

            switch (maneuverType) {
                case MAN_HWY_OFF_RIGHT:
                case MAN_CHG_HWY_RIGHT:
                    return matchCandidate(MODE_EXIT, SIDE_RIGHT, nextManeuverType, lanes);
                case MAN_HWY_OFF_LEFT:
                case MAN_CHG_HWY_LEFT:
                    return matchCandidate(MODE_EXIT, SIDE_LEFT, nextManeuverType, lanes);
                case MAN_KEEP_LEFT:
                    return pickBest(
                            matchCandidate(MODE_EXIT, SIDE_LEFT, nextManeuverType, lanes),
                            matchCandidate(MODE_PAST, SIDE_RIGHT, nextManeuverType, lanes),
                            false);
                case MAN_KEEP_RIGHT:
                    return pickBest(
                            matchCandidate(MODE_EXIT, SIDE_RIGHT, nextManeuverType, lanes),
                            matchCandidate(MODE_PAST, SIDE_LEFT, nextManeuverType, lanes),
                            false);
                case MAN_OFF_RAMP:
                case MAN_CHG_HWY:
                    return pickBest(
                            matchCandidate(MODE_EXIT, SIDE_RIGHT, nextManeuverType, lanes),
                            matchCandidate(MODE_EXIT, SIDE_LEFT, nextManeuverType, lanes),
                            true);
                default:
                    return Selection.miss(WHY_TYPE);
            }
        } catch (Throwable t) {
            return Selection.miss(WHY_SHAPE);
        }
    }

    /**
     * Full stateless decision with active-route, distance window ({@code [30 m, windowMeters]}),
     * and explicit lane-link ({@code DV > 0 -> DV == laneSetIndex}) guards in front of {@link #select}.
     */
    public static Selection decide(int routeState, int maneuverType, int nextManeuverType,
                                   int meters, int windowMeters, int linkedLaneIndex,
                                   int laneSetIndex, Lane[] lanes) {
        try {
            if (isOff()) return Selection.miss(WHY_OFF);
            if (routeState != ROUTE_ACTIVE) return Selection.miss(WHY_INACTIVE);
            if (!isSupportedType(maneuverType)) return Selection.miss(WHY_TYPE);
            int minStart = minStartM();
            if (windowMeters < minStart || meters < minStart || meters > windowMeters) {
                return Selection.miss(WHY_DISTANCE);
            }
            if (lanes == null || lanes.length == 0) return Selection.miss(WHY_NOLANES);
            if (linkedLaneIndex > 0 && linkedLaneIndex != laneSetIndex) {
                return Selection.miss(WHY_LINK);
            }
            return select(maneuverType, nextManeuverType, lanes);
        } catch (Throwable t) {
            return Selection.miss(WHY_SHAPE);
        }
    }

    /**
     * 0.6.9 (Naver Map CarPlay): handles directional highway branch maneuvers (13, 14, 22, 23, 52, 53) when all lanes
     * are pure {@link #LANE_THROUGH} (0 deg arrows) and recommendations form one strict contiguous edge block beside
     * one strict contiguous non-recommended block (zero interleaving). Ambiguous generic 8/51 always return WHY_SHAPE.
     */
    private static Selection matchAllThrough(int maneuverType, int nextManeuverType, Lane[] lanes) {
        if (maneuverType == MAN_OFF_RAMP || maneuverType == MAN_CHG_HWY) {
            return Selection.miss(WHY_SHAPE);
        }
        int n = lanes.length;
        boolean wantRightRec = (maneuverType == MAN_HWY_OFF_RIGHT || maneuverType == MAN_CHG_HWY_RIGHT || maneuverType == MAN_KEEP_RIGHT);
        boolean wantLeftRec = (maneuverType == MAN_HWY_OFF_LEFT || maneuverType == MAN_CHG_HWY_LEFT || maneuverType == MAN_KEEP_LEFT);
        if (!wantRightRec && !wantLeftRec) return Selection.miss(WHY_SHAPE);

        int recCount = 0;
        int nonRecCount = 0;
        if (wantRightRec) {
            // Must be [nonRec(1..), rec(1..)]
            int i = 0;
            while (i < n && !lanes[i].recommended) { nonRecCount++; i++; }
            while (i < n && lanes[i].recommended) { recCount++; i++; }
            if (i != n || recCount == 0 || nonRecCount == 0) return Selection.miss(WHY_SHAPE);
            if (maneuverType == MAN_HWY_OFF_RIGHT || maneuverType == MAN_CHG_HWY_RIGHT) {
                if (recCount > 2) return Selection.miss(WHY_SHAPE);
                return lookupTemplate(MODE_EXIT, SIDE_RIGHT, recCount, n, nextManeuverType);
            }
            // MAN_KEEP_RIGHT (14): [nonRec..., rec...] -> EXIT RIGHT when rec is the narrower/branch side (e=1..2), else PAST LEFT when nonRec==1
            if (recCount <= 2 && (recCount < nonRecCount || (n == 2 && recCount == 1) || (n == 4 && recCount == 2))) {
                return lookupTemplate(MODE_EXIT, SIDE_RIGHT, recCount, n, nextManeuverType);
            }
            if (nonRecCount == 1 && n >= 3) {
                return lookupTemplate(MODE_PAST, SIDE_LEFT, 1, n, nextManeuverType);
            }
            return Selection.miss(WHY_TEMPLATE);
        }
        // wantLeftRec: must be [rec(1..), nonRec(1..)]
        int i = 0;
        while (i < n && lanes[i].recommended) { recCount++; i++; }
        while (i < n && !lanes[i].recommended) { nonRecCount++; i++; }
        if (i != n || recCount == 0 || nonRecCount == 0) return Selection.miss(WHY_SHAPE);
        if (maneuverType == MAN_HWY_OFF_LEFT || maneuverType == MAN_CHG_HWY_LEFT) {
            if (recCount > 2) return Selection.miss(WHY_SHAPE);
            return lookupTemplate(MODE_EXIT, SIDE_LEFT, recCount, n, nextManeuverType);
        }
        // MAN_KEEP_LEFT (13): [rec..., nonRec...] -> PAST RIGHT when nonRec is the narrower/branch side (e=1..2), else EXIT LEFT when rec==1
        if (nonRecCount <= 2 && (nonRecCount < recCount || (n == 2 && nonRecCount == 1) || (n == 4 && nonRecCount == 2))) {
            return lookupTemplate(MODE_PAST, SIDE_RIGHT, nonRecCount, n, nextManeuverType);
        }
        if (recCount == 1 && n >= 3) {
            return lookupTemplate(MODE_EXIT, SIDE_LEFT, 1, n, nextManeuverType);
        }
        return Selection.miss(WHY_TEMPLATE);
    }

    private static Selection matchCandidate(int mode, int side, int nextManeuverType, Lane[] lanes) {
        int n = lanes.length;
        int exitCount = 0;
        int recExit = 0;
        int recThrough = 0;

        if (side == SIDE_RIGHT) {
            int i = n - 1;
            while (i >= 0 && lanes[i].laneClass == LANE_RIGHT) {
                exitCount++;
                if (lanes[i].recommended) recExit++;
                i--;
            }
            if (exitCount < 1 || exitCount > 2 || i < 0) return Selection.miss(WHY_SHAPE);
            for (int k = 0; k <= i; k++) {
                if (lanes[k].laneClass != LANE_THROUGH) return Selection.miss(WHY_SHAPE);
                if (lanes[k].recommended) recThrough++;
            }
        } else if (side == SIDE_LEFT) {
            int i = 0;
            while (i < n && lanes[i].laneClass == LANE_LEFT) {
                exitCount++;
                if (lanes[i].recommended) recExit++;
                i++;
            }
            if (exitCount < 1 || exitCount > 2 || i >= n) return Selection.miss(WHY_SHAPE);
            for (int k = i; k < n; k++) {
                if (lanes[k].laneClass != LANE_THROUGH) return Selection.miss(WHY_SHAPE);
                if (lanes[k].recommended) recThrough++;
            }
        } else {
            return Selection.miss(WHY_SHAPE);
        }

        if (mode == MODE_EXIT) {
            if (recExit == 0 || recThrough != 0) return Selection.miss(WHY_RECOMMEND);
        } else if (mode == MODE_PAST) {
            if (recThrough == 0 || recExit != 0) return Selection.miss(WHY_RECOMMEND);
        } else {
            return Selection.miss(WHY_SHAPE);
        }

        return lookupTemplate(mode, side, exitCount, n, nextManeuverType);
    }

    /** Looks up the 10 verified Korean Gen5W PE14 highway junction templates. */
    private static Selection lookupTemplate(int mode, int side, int e, int n, int nextManeuverType) {
        if (mode == MODE_EXIT) {
            if (side == SIDE_RIGHT) {
                if (e == 1 && n >= 3) {
                    if (isRightExitNext(nextManeuverType)) {
                        return Selection.hit(10168, 10170, mode, side, e, n);
                    }
                    return Selection.hit(10193, 10194, mode, side, e, n);
                }
                if (e == 1 && n == 2) {
                    return Selection.hit(10046, 10047, mode, side, e, n);
                }
                if (e == 2 && n >= 4) {
                    return Selection.hit(10320, 10322, mode, side, e, n);
                }
                return Selection.miss(WHY_TEMPLATE);
            }
            if (side == SIDE_LEFT) {
                if (e == 1 && n >= 3) {
                    return Selection.hit(10016, 10018, mode, side, e, n);
                }
                return Selection.miss(WHY_TEMPLATE);
            }
        } else if (mode == MODE_PAST) {
            if (side == SIDE_RIGHT) {
                if (e == 1 && n >= 3) {
                    return Selection.hit(10193, 10195, mode, side, e, n);
                }
                if (e == 1 && n == 2) {
                    return Selection.hit(10046, 10048, mode, side, e, n);
                }
                if (e == 2 && n >= 4) {
                    return Selection.hit(10320, 10323, mode, side, e, n);
                }
                return Selection.miss(WHY_TEMPLATE);
            }
            if (side == SIDE_LEFT) {
                if (e == 1 && n >= 3) {
                    return Selection.hit(10016, 10017, mode, side, e, n);
                }
                if (e == 1 && n == 2) {
                    return Selection.hit(10001, 10002, mode, side, e, n);
                }
                return Selection.miss(WHY_TEMPLATE);
            }
        }
        return Selection.miss(WHY_TEMPLATE);
    }

    private static Selection pickBest(Selection first, Selection second, boolean rejectBoth) {
        if (first.selected() && second.selected()) {
            return rejectBoth ? Selection.miss(WHY_BOTH) : first;
        }
        if (first.selected()) return first;
        if (second.selected()) return second;
        // Prefer the more specific diagnostic failure (WHY_TEMPLATE > WHY_RECOMMEND > WHY_SHAPE).
        return second.why > first.why ? second : first;
    }

    // ------------------------------------------------------------------------------------------------ stock Navi PE14 guard

    /**
     * Gate for stock {@code HKMC_Navi_ExSL} ({@code message/a.b}): blocks stock {@code 0x17e4} real
     * junction pictures while phone projection route guidance is active, while always allowing stock
     * clear ({@code 65535}), non-PE14 messages, and all messages when {@link #isOff()} is true.
     *
     * @return true to keep/allow the stock message, false to block it
     */
    public static boolean stockKeep(int msgType, int[] values, boolean projectionRouteActive) {
        try {
            if (isOff() || !projectionRouteActive || msgType != MSG_PE14) return true;
            if (values == null || values.length < 2) return true;
            int a = values[0];
            int b = values[1];
            if (a == CLEAR_VAL || (a == 0 && b == CLEAR_VAL)) return true;
            return false;
        } catch (Throwable t) {
            return true;
        }
    }

    // ------------------------------------------------------------------------------------------------ runtime latch / epoch tracker

    /**
     * Evaluates the cluster {@code updateCluDataNew_14} action for a guidance frame, applying:
     * <ul>
     *   <li>{@code < 30 m} latch protection for an already-shown maneuver (prevents next-maneuver flicker)</li>
     *   <li>{@code >= 30 m} re-evaluation when lane set or next maneuver changes on the same maneuver</li>
     *   <li>Duplicate-send suppression ({@link #ACTION_KEEP}) across identical templates</li>
     *   <li>Epoch capture for race-free post-send cleanup via {@link #markSent}</li>
     * </ul>
     */
    public static synchronized Action evaluate(int maneuverKey, int routeState, int maneuverType,
                                               int nextManeuverType, int meters, int windowMeters,
                                               int linkedLaneIndex, int laneSetIndex, Lane[] lanes) {
        try {
            if (isOff()) {
                if (shown) {
                    clearState();
                    return Action.clear(WHY_OFF, clearEpoch);
                }
                return Action.none(WHY_OFF, clearEpoch);
            }
            if (routeState != ROUTE_ACTIVE) {
                if (shown) {
                    clearState();
                    return Action.clear(WHY_INACTIVE, clearEpoch);
                }
                return Action.none(WHY_INACTIVE, clearEpoch);
            }

            int laneSig = laneSignature(lanes);
            int minStart = minStartM();
            boolean near = meters >= 0 && meters < minStart;
            boolean linkOk = linkedLaneIndex <= 0 || linkedLaneIndex == laneSetIndex;
            boolean withinWindow = meters >= 0 && windowMeters >= minStart && meters <= windowMeters;

            if (shown && maneuverKey == shownKey) {
                boolean setChanged = laneSetIndex != shownLaneSetIndex || laneSig != shownLaneSig;
                boolean nextChanged = nextManeuverType != shownNextType;
                if (isSupportedType(maneuverType) && withinWindow && linkOk && !setChanged && (!nextChanged || near)) {
                    return Action.keep(shownA, shownB, clearEpoch, laneSig);
                }
                Selection sel = decide(routeState, maneuverType, nextManeuverType, meters, windowMeters,
                        linkedLaneIndex, laneSetIndex, lanes);
                if (sel.selected()) {
                    if (sel.imageA == shownA && sel.imageB == shownB) {
                        shownLaneSetIndex = laneSetIndex;
                        shownLaneSig = laneSig;
                        shownNextType = nextManeuverType;
                        return Action.keep(shownA, shownB, clearEpoch, laneSig);
                    }
                    return Action.show(sel, clearEpoch, laneSig);
                }
                clearState();
                return Action.clear(sel.why, clearEpoch);
            }

            Selection sel = decide(routeState, maneuverType, nextManeuverType, meters, windowMeters,
                    linkedLaneIndex, laneSetIndex, lanes);
            if (sel.selected()) {
                if (shown && sel.imageA == shownA && sel.imageB == shownB) {
                    shownKey = maneuverKey;
                    shownLaneSetIndex = laneSetIndex;
                    shownLaneSig = laneSig;
                    shownNextType = nextManeuverType;
                    return Action.keep(shownA, shownB, clearEpoch, laneSig);
                }
                return Action.show(sel, clearEpoch, laneSig);
            }

            if (shown) {
                clearState();
                return Action.clear(sel.why, clearEpoch);
            }
            return Action.none(sel.why, clearEpoch);
        } catch (Throwable t) {
            return Action.none(WHY_SHAPE, clearEpoch);
        }
    }

    /**
     * Records that {@code updateCluDataNew_14(imageA, imageB, 65535, 0, 0)} finished.
     *
     * @return {@code true} if the epoch is still current; {@code false} if {@link #clear()} ran concurrently
     *         during the binder call (caller MUST immediately send clear {@code (65535, 65535, 65535, 0, 0)})
     */
    public static synchronized boolean markSent(int epoch, int maneuverKey, int imageA, int imageB,
                                                int laneSetIndex, int laneSig, int nextManeuverType) {
        if (epoch != clearEpoch || isOff()) {
            return false;
        }
        shown = true;
        shownKey = maneuverKey;
        shownA = imageA;
        shownB = imageB;
        shownLaneSetIndex = laneSetIndex;
        shownLaneSig = laneSig;
        shownNextType = nextManeuverType;
        return true;
    }

    /**
     * Clears latched state and increments {@code clearEpoch}.
     *
     * @return true if a picture was previously shown (caller should send PE14 clear), false otherwise
     */
    public static synchronized boolean clear() {
        boolean wasShown = shown;
        clearState();
        return wasShown;
    }

    /** Diagnostic accessor: whether a junction picture is currently latched as shown. */
    public static synchronized boolean isShown() {
        return shown;
    }

    /** Diagnostic accessor: current clear epoch counter. */
    public static synchronized int epoch() {
        return clearEpoch;
    }

    /** Tests only: resets latch state, epoch, and restores default property source. */
    static synchronized void resetForTest() {
        shown = false;
        shownKey = Integer.MIN_VALUE;
        shownA = 0;
        shownB = 0;
        shownLaneSetIndex = -1;
        shownLaneSig = 0;
        shownNextType = -1;
        clearEpoch = 0;
        propSource = REAL_PROPS;
    }

    private static void clearState() {
        shown = false;
        shownKey = Integer.MIN_VALUE;
        shownA = 0;
        shownB = 0;
        shownLaneSetIndex = -1;
        shownLaneSig = 0;
        shownNextType = -1;
        clearEpoch++;
    }

    static int laneSignature(Lane[] lanes) {
        if (lanes == null) return 0;
        int h = 17 * 31 + lanes.length;
        for (int i = 0; i < lanes.length; i++) {
            Lane l = lanes[i];
            int v = l == null ? -1 : ((l.laneClass << 1) | (l.recommended ? 1 : 0));
            h = h * 31 + v;
        }
        return h;
    }
}
