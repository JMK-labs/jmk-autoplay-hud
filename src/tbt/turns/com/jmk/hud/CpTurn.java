package com.jmk.hud;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud h41 (AGPL-3.0, as this package; JMK clean-room implementation):
 * CarPlay (iAP2 0x5201 / 0x5202) turn-geometry state machine and roundabout 0-degree vs missing-angle
 * disambiguation for HKMC_DiPO. Pure Java 7 (KitKat API 19 safe, zero Android compile-time links).
 *
 * <p>Two responsibilities:
 * <ol>
 *   <li><b>Explicit 0° (icon 96) vs missing angle (icon 65)</b>: iAP2 maneuver item 11 ({@code ExitAngle})
 *       defaults to Java {@code 0} when omitted by the phone app. Using explicit presence tracking
 *       ({@link #ANGLE_PRESENT}, {@link #ANGLE_MISSING}, {@link #ANGLE_ERROR}), a roundabout maneuver
 *       ({@code DM=6/7}, with {@code DS=0} or {@code 1}) with explicit {@code 0°} maps to straight
 *       roundabout exit icon {@code 96} ({@code 0x60}) and near layout {@code {32/33, 0}}, whereas a
 *       missing angle maps to neutral straight icon {@code 65} ({@code 0x41}) so DiPO's 0-icon guard does
 *       not freeze distance/text updates, while near layout returns {@code null} (no fabricated exit arrow).</li>
 *   <li><b>Partial-update geometry retention (7-way identity guard)</b>: When a subsequent iAP2 partial
 *       update omits item 11 ({@code presence == 0 && angle == 0}) for the exact same active maneuver, the
 *       previously committed projection icon and near-turn geometry are preserved (while the caller still
 *       computes fresh distance/bar values so distance never freezes). Reuse is strictly gated on:
 *       <ul>
 *         <li>Kill switch {@link #PROP_OFF} ({@code "persist.gen5w.hud.cpturn.off"}, 28 B &lt;= 31 B) not enabled</li>
 *         <li>Same DiPO handler instance ({@code owner} identity) and active main-owner flag</li>
 *         <li>External cluster ownership still valid and CarPlay guidance not disabled</li>
 *         <li>7-way maneuver identity match: (1) {@code maneuver} object reference identity ({@code ==}),
 *             (2) {@code component}, (3) {@code index}, (4) {@code type (DM)}, (5) {@code drivingSide (DR)},
 *             (6) {@code junctionType (DS)}, (7) {@code routeState (aR == 1)}</li>
 *         <li>Clean omission proof: {@code anglePresence == ANGLE_MISSING (0)} and {@code exitAngle == 0}</li>
 *         <li>Commit confirmation: geometry is only reusable after {@link #onSent} confirms the cluster
 *             {@code updateTBTInfo} call succeeded (with matching token reference on reuse)</li>
 *       </ul>
 *   </li>
 * </ol>
 *
 * <p><b>HKMC_DiPO.delta integration points (hook interface for merger; do not edit delta in pure-module branch):</b>
 * <pre>
 *   1) com.daudio.app.dipo.e.u.a(Ljava/lang/Integer;Ljava/lang/Object;)V
 *      - After LeafiaCpStandard.projection(u, id, route, tableIcon) -&gt; v1 (legacyIcon):
 *          Build Facts from LeafiaCpStandard.facts + maneuver ref (u.Am.get(id).get(route.bd[0])), component id, index bd[0].
 *          v1 = CpTurn.projection(p0, facts, tableIcon, v1, ownershipValid)
 *          (then pass v1 into TurnsOut.cpFar(p0, p1, p2, tableIcon, v1))
 *   2) com.leafia.kr.LeafiaCpStandard.format(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)[I
 *      - After nativeTurn(...) -&gt; v2 ([I {display, deg}):
 *          v2 = CpTurn.near(p0, facts, v2, ownershipValid)
 *          (then pass v2 into TurnsOut.cpNear(v2, factsArr), and keep v2 token for onSent)
 *          Distance/bar is ALWAYS recomputed from fresh guidance meters via LeafiaStandard.stock(...).
 *   3) com.daudio.app.dipo.e.u.a(...) immediately AFTER NavigationCluster.updateTBTInfo(...) returns normally:
 *          CpTurn.onSent(p0, reusedToken, sentProjection, sentNear)
 *   4) Route/session/ownership lifecycle hooks:
 *      - com.daudio.app.dipo.e.c.ad()V (routeReset):       CpTurn.onRouteReset(u)
 *      - com.daudio.app.dipo.e.m.onSessionFinalized(...):  CpTurn.onSessionEnd()
 *      - Guidance enable/disable callback:                 CpTurn.setGuidanceDisabled(disabled)
 *      - AA/other owner takeover:                          CpTurn.onOwnershipLost()
 * </pre>
 *
 * <p>Nothing in the public API throws into caller code.
 */
public final class CpTurn {
    /** Kill switch property (28 UTF-8 bytes &lt;= KitKat 31B PROP_NAME_MAX - 1). "1" or "true" restores legacy behavior. */
    public static final String PROP_OFF = "persist.gen5w.hud.cpturn.off";

    /** Angle tracking presence values from iAP2 item 11 (ExitAngle). */
    public static final int ANGLE_ERROR = -1;
    public static final int ANGLE_MISSING = 0;
    public static final int ANGLE_PRESENT = 1;

    /** iAP2 RouteGuidanceState values (route.aR). */
    public static final int ROUTE_INACTIVE = 0;
    public static final int ROUTE_ACTIVE = 1;
    public static final int ROUTE_ARRIVED = 2;

    /** iAP2 DrivingSide values (maneuver.DR). */
    public static final int DRIVING_RIGHT = 0;
    public static final int DRIVING_LEFT = 1;

    /** iAP2 JunctionType values (maneuver.DS). */
    public static final int JUNCTION_SINGLE = 0;
    public static final int JUNCTION_ROUNDABOUT = 1;

    /** Cluster icon / near-display constants (Korean Gen5W stock HKMC_DiPO table). */
    public static final int ICON_NEUTRAL_STRAIGHT = 65;       // 0x41: neutral straight when roundabout angle is missing
    public static final int ICON_ROUNDABOUT_STRAIGHT = 96;    // 0x60: explicit 0-degree roundabout exit
    public static final int ICON_ROUNDABOUT_UTURN = 102;      // 0x66: 180-degree roundabout exit (DM=19 default)
    public static final int NEAR_ROUNDABOUT_CCW = 32;         // 0x20: RHT counter-clockwise roundabout
    public static final int NEAR_ROUNDABOUT_CW = 33;          // 0x21: LHT clockwise roundabout

    /** 8-way Korean stock roundabout projection table indexed by ((normalize(deg) + 22) / 45) % 8. */
    private static final int[] ROUNDABOUT_ICONS = { 96, 97, 99, 100, 102, 104, 105, 107 };

    /** Diagnostic reason codes for the last decision (purely numeric, zero PII). */
    public static final int WHY_OFF = 0;
    public static final int WHY_FRESH = 1;
    public static final int WHY_REUSED = 2;
    public static final int WHY_MISSING_NEUTRAL = 3;
    public static final int WHY_ROUNDABOUT_EXPLICIT = 4;
    public static final int WHY_RESET_MISMATCH = 5;
    public static final int WHY_INACTIVE = 6;
    public static final int WHY_DISABLED = 7;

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

    /** Immutable maneuver facts snapshot for 7-way identity check and angle disambiguation. */
    public static final class Facts {
        public final Object maneuver;
        public final int component;
        public final int index;
        public final int type;
        public final int drivingSide;
        public final int junctionType;
        public final int routeState;
        public final int exitAngle;
        public final int anglePresence;

        public Facts(Object maneuver, int component, int index, int type, int drivingSide,
                     int junctionType, int routeState, int exitAngle, int anglePresence) {
            this.maneuver = maneuver;
            this.component = component;
            this.index = index;
            this.type = type;
            this.drivingSide = drivingSide;
            this.junctionType = junctionType;
            this.routeState = routeState;
            this.exitAngle = exitAngle;
            this.anglePresence = anglePresence;
        }
    }

    /** Committed state of the last successfully transmitted turn geometry. */
    private static final class Snapshot {
        final WeakReference<Object> ownerRef;
        final WeakReference<Object> maneuverRef;
        final int component;
        final int index;
        final int type;
        final int drivingSide;
        final int junctionType;
        final int routeState;
        final int projection;
        final int[] near;
        final boolean reusable;
        boolean mainActive;

        Snapshot(Object owner, Facts f, int projection, int[] near, boolean reusable, boolean mainActive) {
            this.ownerRef = new WeakReference<Object>(owner);
            this.maneuverRef = new WeakReference<Object>(f.maneuver);
            this.component = f.component;
            this.index = f.index;
            this.type = f.type;
            this.drivingSide = f.drivingSide;
            this.junctionType = f.junctionType;
            this.routeState = f.routeState;
            this.projection = projection;
            this.near = copyNear(near);
            this.reusable = reusable;
            this.mainActive = mainActive;
        }
    }

    private static Snapshot committed;
    private static Object pendingOwner;
    private static Facts pendingFacts;
    private static int pendingProjection;
    private static int[] pendingNear;
    private static boolean pendingReuse;
    private static boolean pendingReusable;
    private static Object pendingReusedToken;
    private static boolean guidanceDisabled;
    private static int lastWhy = WHY_FRESH;

    private CpTurn() {
    }

    // ------------------------------------------------------------------------------------------------ kill switch

    /** Returns true when the kill switch {@link #PROP_OFF} is active ("1" or "true"). */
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

    // ------------------------------------------------------------------------------------------------ pure angle/roundabout rules

    /** Normalizes any angle in degrees into [0, 359]. */
    public static int normalizeAngle(int degrees) {
        int n = degrees % 360;
        return n < 0 ? n + 360 : n;
    }

    /** Normalizes any angle in degrees into (-180, 180] (right positive, left negative). */
    public static int signedAngle(int degrees) {
        int n = normalizeAngle(degrees);
        return n > 180 ? n - 360 : n;
    }

    /** Valid iAP2 ExitAngle range: [-360, 360]. */
    public static boolean isValidAngle(int degrees) {
        return degrees >= -360 && degrees <= 360;
    }

    /** 8-way Korean stock roundabout projection icon from degrees (0° -> 96, -45° -> 107, 180° -> 102, ...). */
    public static int roundaboutIcon(int degrees) {
        int norm = normalizeAngle(degrees);
        int sector = ((norm + 22) / 45) % 8;
        return ROUNDABOUT_ICONS[sector];
    }

    /** Returns true when (type, junctionType) denotes a CarPlay roundabout maneuver. */
    public static boolean isRoundabout(int type, int junctionType) {
        if (type == 6 || type == 7 || type == 19) return true;
        if (junctionType == JUNCTION_ROUNDABOUT) {
            return type == 1 || type == 2 || (type >= 28 && type <= 46);
        }
        return false;
    }

    /**
     * 0.7.1 kill switch (28 UTF-8 bytes): "1" or "true" = the near layout of 0.7.0 for the types below (none). The server flag hud_cpring=0 sets it;
     * TurnsOut reads the same property for the far picture of types 0 / 3.
     */
    public static final String PROP_RING_OFF = "persist.gen5w.hud.cpring.off";

    static boolean isRingOff() {
        try {
            PropSource src = propSource;
            String raw = src == null ? "" : src.get(PROP_RING_OFF);
            if (raw == null) return false;
            String v = raw.trim();
            return "1".equals(v) || "true".equalsIgnoreCase(v);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 0.7.1: a roundabout for the NEAR layout: {@link #isRoundabout}, and at a roundabout junction (DS=1) also no turn (0), straight (3), sharp left / right (47 / 48)
     * and slight left / right (49 / 50): the field's CarPlay types at junction 1 that had no near layout (server reports 2026-11..12: 0 / 3 / 47..50 at junction 1 =
     * 70 report lines, 37 cars, 69 with an exit angle, every one "near none"). The far picture of these does not change here (types 47..50 already get the roundabout exit picture from
     * Turns.fallback, 0 / 3 from Turns.cpFar's "ring" rule). Other types at junction 1 (keep left / right, ramps, ends of road): never seen, not added.
     */
    public static boolean isRoundaboutNear(int type, int junctionType) {
        if (isRoundabout(type, junctionType)) return true;
        if (junctionType != JUNCTION_ROUNDABOUT) return false;
        if (type != 0 && type != 3 && (type < 47 || type > 50)) return false;
        return !isRingOff();
    }

    /**
     * Stateless roundabout projection disambiguation:
     * <ul>
     *   <li>Kill switch OFF ({@link #isOff()} == true): returns {@code originalIcon} unchanged.</li>
     *   <li>Already has a valid non-zero {@code originalIcon}: preserves {@code originalIcon}.</li>
     *   <li>Roundabout with explicit {@link #ANGLE_PRESENT} (including {@code 0°}): returns {@link #roundaboutIcon} ({@code 0° -> 96}).</li>
     *   <li>Roundabout {@code DM=6/7} with {@link #ANGLE_MISSING}: returns {@link #ICON_NEUTRAL_STRAIGHT} ({@code 65}), never {@code 96}.</li>
     *   <li>Roundabout {@code DM=19} (roundabout U-turn) with {@link #ANGLE_MISSING}: returns {@link #ICON_ROUNDABOUT_UTURN} ({@code 102}).</li>
     *   <li>{@link #ANGLE_ERROR} or invalid side/junction/angle: returns {@code originalIcon} (fail-closed).</li>
     * </ul>
     */
    public static int resolveRoundaboutProjection(int type, int drivingSide, int junctionType,
                                                  int exitAngle, int anglePresence, int originalIcon) {
        try {
            if (isOff()) return originalIcon;
            if (originalIcon != 0) return originalIcon;
            if (drivingSide != DRIVING_RIGHT && drivingSide != DRIVING_LEFT) return originalIcon;
            if (junctionType != JUNCTION_SINGLE && junctionType != JUNCTION_ROUNDABOUT) return originalIcon;
            if (anglePresence == ANGLE_ERROR) return originalIcon;
            if (!isRoundabout(type, junctionType)) return originalIcon;

            if (anglePresence == ANGLE_PRESENT) {
                if (!isValidAngle(exitAngle)) return originalIcon;
                return roundaboutIcon(exitAngle);
            }
            if (anglePresence == ANGLE_MISSING) {
                if (type == 19) return ICON_ROUNDABOUT_UTURN;
                if (type == 6 || type == 7) return ICON_NEUTRAL_STRAIGHT;
            }
            return originalIcon;
        } catch (Throwable t) {
            return originalIcon;
        }
    }

    /**
     * Stateless roundabout near-turn disambiguation:
     * <ul>
     *   <li>Kill switch OFF ({@link #isOff()} == true): returns {@code legacyNear} unchanged.</li>
     *   <li>Roundabout with explicit {@link #ANGLE_PRESENT} (including {@code 0°}): returns {@code {32 (RHT) / 33 (LHT), normalizeAngle(exitAngle)}}.</li>
     *   <li>Roundabout {@code DM=19} with {@link #ANGLE_MISSING}: returns {@code {32/33, 180}}.</li>
     *   <li>Roundabout {@code DM=6/7} (or {@code DS=1}) with {@link #ANGLE_MISSING}: returns {@code null} (holds geometry; never fabricates {@code (32, 0)}).</li>
     *   <li>Non-roundabout or {@link #ANGLE_ERROR}: returns {@code legacyNear}.</li>
     * </ul>
     */
    public static int[] resolveRoundaboutNear(int type, int drivingSide, int junctionType,
                                              int exitAngle, int anglePresence, int[] legacyNear) {
        try {
            if (isOff()) return legacyNear;
            if (drivingSide != DRIVING_RIGHT && drivingSide != DRIVING_LEFT) return legacyNear;
            if (junctionType != JUNCTION_SINGLE && junctionType != JUNCTION_ROUNDABOUT) return legacyNear;
            if (anglePresence == ANGLE_ERROR) return legacyNear;
            if (!isRoundaboutNear(type, junctionType)) return legacyNear;

            int display = drivingSide == DRIVING_LEFT ? NEAR_ROUNDABOUT_CW : NEAR_ROUNDABOUT_CCW;
            if (anglePresence == ANGLE_PRESENT) {
                if (!isValidAngle(exitAngle)) return null;
                return new int[] { display, normalizeAngle(exitAngle) };
            }
            if (anglePresence == ANGLE_MISSING) {
                if (type == 19) return new int[] { display, 180 };
                return null;
            }
            return legacyNear;
        } catch (Throwable t) {
            return legacyNear;
        }
    }

    // ------------------------------------------------------------------------------------------------ 7-way identity guard & partial-update state machine

    /**
     * Checks the 7-way maneuver identity guard between a committed snapshot and incoming facts:
     * (1) maneuver object reference identity (==), (2) component, (3) index, (4) type (DM),
     * (5) drivingSide (DR), (6) junctionType (DS), (7) routeState (aR == 1).
     */
    static boolean isSameManeuver(Snapshot s, Facts f) {
        if (s == null || f == null || !s.reusable) return false;
        Object prevManeuver = s.maneuverRef.get();
        if (prevManeuver == null || prevManeuver != f.maneuver) return false;
        if (s.component != f.component) return false;
        if (s.index != f.index) return false;
        if (s.type != f.type) return false;
        if (s.drivingSide != f.drivingSide) return false;
        if (s.junctionType != f.junctionType) return false;
        if (s.routeState != f.routeState || f.routeState != ROUTE_ACTIVE) return false;
        return true;
    }

    private static boolean sameOwner(Snapshot s, Object owner) {
        if (s == null || owner == null || !s.mainActive) return false;
        Object prevOwner = s.ownerRef.get();
        return prevOwner != null && prevOwner == owner;
    }

    /**
     * Evaluates whether a partial update may safely reuse previously committed turn geometry.
     * Fails closed on any mismatch, angle read error ({@link #ANGLE_ERROR}), non-zero angle on
     * missing presence, explicit new angle ({@link #ANGLE_PRESENT}), ownership loss, or guidance disable.
     */
    public static synchronized boolean mayReuse(Object owner, Facts f, boolean ownershipValid) {
        try {
            if (isOff() || guidanceDisabled || !ownershipValid) return false;
            if (f == null || f.anglePresence != ANGLE_MISSING || f.exitAngle != 0) return false;
            Snapshot s = committed;
            if (!sameOwner(s, owner)) return false;
            // 0.7.1: cpring.off turned on mid-maneuver: a roundabout near committed for a 0.7.1 junction-1 type is not reused (the switch acts on the next update)
            if (s != null && isRingOff() && !isRoundabout(s.type, s.junctionType) && s.near != null && s.near.length > 0
                    && (s.near[0] == NEAR_ROUNDABOUT_CCW || s.near[0] == NEAR_ROUNDABOUT_CW)) return false;
            return isSameManeuver(s, f);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Hook step 1 (called from {@code u.a} after {@code LeafiaCpStandard.projection}):
     * resolves the far projection icon with 0° vs missing-angle disambiguation and 7-way partial-update reuse.
     *
     * @param owner          the DiPO navigation handler instance ({@code u})
     * @param f              parsed maneuver facts (null -> returns {@code legacyIcon})
     * @param originalIcon   icon from stock table before {@code LeafiaCpStandard.projection} (0 = none)
     * @param legacyIcon     icon returned by existing {@code LeafiaCpStandard.projection}
     * @param ownershipValid true while CarPlay still owns the cluster display
     * @return resolved projection icon (when {@link #isOff()}, returns {@code legacyIcon} untouched)
     */
    public static synchronized int projection(Object owner, Facts f, int originalIcon,
                                              int legacyIcon, boolean ownershipValid) {
        try {
            if (isOff()) {
                lastWhy = WHY_OFF;
                return legacyIcon;
            }
            if (guidanceDisabled) {
                clearPending();
                lastWhy = WHY_DISABLED;
                return legacyIcon;
            }
            if (f == null || f.routeState == ROUTE_INACTIVE) {
                clearAll();
                lastWhy = WHY_INACTIVE;
                return legacyIcon;
            }

            // Partial-update reuse path (do not clear committed before near() runs)
            if (mayReuse(owner, f, ownershipValid)) {
                int icon = originalIcon != 0 ? originalIcon : committed.projection;
                pendingOwner = owner;
                pendingFacts = f;
                pendingProjection = icon;
                pendingNear = copyNear(committed.near);
                pendingReuse = true;
                pendingReusable = true;
                pendingReusedToken = null;
                lastWhy = WHY_REUSED;
                return icon;
            }

            // Guard mismatch, ownership change, or fresh explicit update: reset stale committed geometry
            boolean hadCommitted = committed != null;
            if (hadCommitted) {
                committed = null;
            }

            int icon;
            if (isRoundabout(f.type, f.junctionType) && originalIcon == 0) {
                int resolved = resolveRoundaboutProjection(
                        f.type, f.drivingSide, f.junctionType, f.exitAngle, f.anglePresence, 0);
                if (resolved != 0) {
                    icon = resolved;
                    lastWhy = (f.anglePresence == ANGLE_MISSING && (f.type == 6 || f.type == 7))
                            ? WHY_MISSING_NEUTRAL
                            : WHY_ROUNDABOUT_EXPLICIT;
                } else {
                    icon = legacyIcon;
                    lastWhy = hadCommitted ? WHY_RESET_MISMATCH : WHY_FRESH;
                }
            } else {
                icon = originalIcon != 0 ? originalIcon : legacyIcon;
                lastWhy = hadCommitted ? WHY_RESET_MISMATCH : WHY_FRESH;
            }

            pendingOwner = owner;
            pendingFacts = f;
            pendingProjection = icon;
            pendingNear = null;
            pendingReuse = false;
            pendingReusable = isGeometryReusable(f, icon);
            pendingReusedToken = null;
            return icon;
        } catch (Throwable t) {
            return legacyIcon;
        }
    }

    /**
     * Hook step 2 (called from {@code LeafiaCpStandard.format} after {@code nativeTurn}):
     * resolves the near-turn pair {@code {display, degrees}} with 0° vs missing-angle disambiguation
     * and 7-way partial-update reuse. The caller ALWAYS pairs this geometry with freshly read distance
     * so distance/bar never freezes.
     *
     * <p>When reusing committed geometry, the returned {@code int[]} instance doubles as the identity
     * token that {@link #onSent} verifies after {@code updateTBTInfo} succeeds.
     */
    public static synchronized int[] near(Object owner, Facts f, int[] legacyNear, boolean ownershipValid) {
        try {
            if (isOff()) {
                lastWhy = WHY_OFF;
                return legacyNear;
            }
            if (guidanceDisabled) {
                lastWhy = WHY_DISABLED;
                return legacyNear;
            }
            if (f == null || f.routeState == ROUTE_INACTIVE) {
                clearAll();
                lastWhy = WHY_INACTIVE;
                return legacyNear;
            }

            if (mayReuse(owner, f, ownershipValid)) {
                int[] reused = copyNear(committed.near);
                pendingOwner = owner;
                pendingFacts = f;
                pendingReuse = true;
                pendingReusedToken = reused;
                lastWhy = WHY_REUSED;
                return reused;
            }

            if (committed != null) {
                committed = null;
                lastWhy = WHY_RESET_MISMATCH;
            }

            int[] out;
            if (isRoundaboutNear(f.type, f.junctionType)) {
                out = resolveRoundaboutNear(
                        f.type, f.drivingSide, f.junctionType, f.exitAngle, f.anglePresence, legacyNear);
            } else {
                out = legacyNear;
            }

            pendingOwner = owner;
            pendingFacts = f;
            pendingNear = copyNear(out);
            pendingReuse = false;
            pendingReusedToken = null;
            if (pendingProjection != 0) {
                pendingReusable = isGeometryReusable(f, pendingProjection);
            }
            return out;
        } catch (Throwable t) {
            return legacyNear;
        }
    }

    /**
     * Hook step 3 (called immediately AFTER {@code NavigationCluster.updateTBTInfo} succeeds):
     * commits fresh reusable geometry or confirms that a reused geometry token actually reached the cluster.
     *
     * @param owner          DiPO handler instance ({@code u})
     * @param sentToken      exact {@code int[]} reference returned by {@link #near} (checked by {@code ==} on reuse)
     * @param sentProjection final far projection icon sent to the cluster
     * @param sentNear       final near pair {@code {display, degrees}} sent (or {@code null} if far-only)
     * @return true if state was committed/confirmed, false if rejected or switch is OFF
     */
    public static synchronized boolean onSent(Object owner, Object sentToken, int sentProjection, int[] sentNear) {
        try {
            if (isOff() || guidanceDisabled) {
                clearPending();
                return false;
            }
            if (owner == null || owner != pendingOwner) {
                clearPending();
                return false;
            }
            if (pendingReuse) {
                boolean tokenOk = pendingReusedToken == null || sentToken == pendingReusedToken;
                boolean ownerOk = sameOwner(committed, owner);
                clearPending();
                if (!tokenOk || !ownerOk) {
                    committed = null;
                    return false;
                }
                committed.mainActive = true;
                return true;
            }

            Facts f = pendingFacts;
            boolean reusable = pendingReusable && sentProjection != 0 && isGeometryReusable(f, sentProjection);
            int[] nearToStore = sentNear != null ? sentNear : pendingNear;
            clearPending();
            if (reusable) {
                committed = new Snapshot(owner, f, sentProjection, nearToStore, true, true);
                return true;
            }
            committed = null;
            return false;
        } catch (Throwable t) {
            clearAll();
            return false;
        }
    }

    /** Route reset ({@code e/c.ad}): clears committed and pending geometry for this owner. */
    public static synchronized void onRouteReset(Object owner) {
        try {
            if (owner == null || committed == null || committed.ownerRef.get() == owner) {
                clearAll();
            } else {
                clearPending();
            }
        } catch (Throwable t) {
            clearAll();
        }
    }

    /** CarPlay session finalized ({@code e/m.onSessionFinalized}): clears all state and resets disabled flag. */
    public static synchronized void onSessionEnd() {
        clearAll();
        guidanceDisabled = false;
    }

    /** Cluster ownership moved to another owner (e.g., Android Auto or stock Navi): invalidates committed geometry. */
    public static synchronized void onOwnershipLost() {
        clearAll();
    }

    /** Tracks CarPlay guidance enable/disable state so late updates after DISABLE cannot resurrect geometry. */
    public static synchronized void setGuidanceDisabled(boolean disabled) {
        guidanceDisabled = disabled;
        if (disabled) {
            clearAll();
        }
    }

    /** Returns whether CarPlay guidance is currently marked disabled. */
    public static synchronized boolean isGuidanceDisabled() {
        return guidanceDisabled;
    }

    /** Diagnostic accessor: reason code of the most recent decision. */
    public static synchronized int lastWhy() {
        return lastWhy;
    }

    /** Diagnostic accessor: whether reusable committed geometry is currently held. */
    public static synchronized boolean hasCommitted() {
        return committed != null && committed.reusable && committed.mainActive;
    }

    /** Tests only: resets all static state and restores the default property source. */
    static synchronized void resetForTest() {
        clearAll();
        guidanceDisabled = false;
        lastWhy = WHY_FRESH;
        propSource = REAL_PROPS;
    }

    // ------------------------------------------------------------------------------------------------ internals

    private static boolean isGeometryReusable(Facts f, int projection) {
        if (f == null || f.maneuver == null) return false;
        if (f.routeState != ROUTE_ACTIVE) return false;
        if (f.anglePresence != ANGLE_PRESENT) return false;
        if (!isValidAngle(f.exitAngle)) return false;
        return projection != 0;
    }

    private static int[] copyNear(int[] near) {
        if (near == null || near.length < 2) return null;
        return new int[] { near[0], near[1] };
    }

    private static void clearPending() {
        pendingOwner = null;
        pendingFacts = null;
        pendingProjection = 0;
        pendingNear = null;
        pendingReuse = false;
        pendingReusable = false;
        pendingReusedToken = null;
    }

    private static void clearAll() {
        committed = null;
        clearPending();
    }
}
