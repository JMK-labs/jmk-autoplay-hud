package com.jmk.hud;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */






















































public final class CpTurn {

    public static final String PROP_OFF = "persist.gen5w.hud.cpturn.off";


    public static final int ANGLE_ERROR = -1;
    public static final int ANGLE_MISSING = 0;
    public static final int ANGLE_PRESENT = 1;


    public static final int ROUTE_INACTIVE = 0;
    public static final int ROUTE_ACTIVE = 1;
    public static final int ROUTE_ARRIVED = 2;


    public static final int DRIVING_RIGHT = 0;
    public static final int DRIVING_LEFT = 1;


    public static final int JUNCTION_SINGLE = 0;
    public static final int JUNCTION_ROUNDABOUT = 1;


    public static final int ICON_NEUTRAL_STRAIGHT = 65;
    public static final int ICON_ROUNDABOUT_STRAIGHT = 96;
    public static final int ICON_ROUNDABOUT_UTURN = 102;
    public static final int NEAR_ROUNDABOUT_CCW = 32;
    public static final int NEAR_ROUNDABOUT_CW = 33;


    private static final int[] ROUNDABOUT_ICONS = { 96, 97, 99, 100, 102, 104, 105, 107 };


    public static final int WHY_OFF = 0;
    public static final int WHY_FRESH = 1;
    public static final int WHY_REUSED = 2;
    public static final int WHY_MISSING_NEUTRAL = 3;
    public static final int WHY_ROUNDABOUT_EXPLICIT = 4;
    public static final int WHY_RESET_MISMATCH = 5;
    public static final int WHY_INACTIVE = 6;
    public static final int WHY_DISABLED = 7;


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




    public static int normalizeAngle(int degrees) {
        int n = degrees % 360;
        return n < 0 ? n + 360 : n;
    }


    public static int signedAngle(int degrees) {
        int n = normalizeAngle(degrees);
        return n > 180 ? n - 360 : n;
    }


    public static boolean isValidAngle(int degrees) {
        return degrees >= -360 && degrees <= 360;
    }


    public static int roundaboutIcon(int degrees) {
        int norm = normalizeAngle(degrees);
        int sector = ((norm + 22) / 45) % 8;
        return ROUNDABOUT_ICONS[sector];
    }


    public static boolean isRoundabout(int type, int junctionType) {
        if (type == 6 || type == 7 || type == 19) return true;
        if (junctionType == JUNCTION_ROUNDABOUT) {
            return type == 1 || type == 2 || (type >= 28 && type <= 46);
        }
        return false;
    }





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







    public static boolean isRoundaboutNear(int type, int junctionType) {
        if (isRoundabout(type, junctionType)) return true;
        if (junctionType != JUNCTION_ROUNDABOUT) return false;
        if (type != 0 && type != 3 && (type < 47 || type > 50)) return false;
        return !isRingOff();
    }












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






    public static synchronized boolean mayReuse(Object owner, Facts f, boolean ownershipValid) {
        try {
            if (isOff() || guidanceDisabled || !ownershipValid) return false;
            if (f == null || f.anglePresence != ANGLE_MISSING || f.exitAngle != 0) return false;
            Snapshot s = committed;
            if (!sameOwner(s, owner)) return false;

            if (s != null && isRingOff() && !isRoundabout(s.type, s.junctionType) && s.near != null && s.near.length > 0
                    && (s.near[0] == NEAR_ROUNDABOUT_CCW || s.near[0] == NEAR_ROUNDABOUT_CW)) return false;
            return isSameManeuver(s, f);
        } catch (Throwable t) {
            return false;
        }
    }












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


    public static synchronized void onSessionEnd() {
        clearAll();
        guidanceDisabled = false;
    }


    public static synchronized void onOwnershipLost() {
        clearAll();
    }


    public static synchronized void setGuidanceDisabled(boolean disabled) {
        guidanceDisabled = disabled;
        if (disabled) {
            clearAll();
        }
    }


    public static synchronized boolean isGuidanceDisabled() {
        return guidanceDisabled;
    }


    public static synchronized int lastWhy() {
        return lastWhy;
    }


    public static synchronized boolean hasCommitted() {
        return committed != null && committed.reusable && committed.mainActive;
    }


    static synchronized void resetForTest() {
        clearAll();
        guidanceDisabled = false;
        lastWhy = WHY_FRESH;
        propSource = REAL_PROPS;
    }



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
