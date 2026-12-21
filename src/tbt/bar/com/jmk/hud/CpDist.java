package com.jmk.hud;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * jmk-autoplay-hud 0.6.9 (AGPL-3.0, as this package; JMK clean-room implementation):
 * CarPlay missing maneuver distance restoration and rounded total-distance residual turn release.
 *
 * <p>When a CarPlay iAP2 {@code 0x5201} RouteGuidanceUpdate omits item 10 ({@code DistanceRemainingToNextManeuver},
 * so {@code LeafiaCpStandard.exactMeters} is {@code -1}), this helper restores a bounded remaining maneuver distance
 * for the primary turn / near bar using:
 * <ul>
 *   <li>Same-session, same-index {@code 0x5202} item 5 ({@code DistanceBetweenManeuver}) segment distance</li>
 *   <li>Same-session {@code 0x5201} item 7 ({@code DistanceRemaining}) total remaining distance decrease</li>
 * </ul>
 *
 * <p>Safety invariants:
 * <ul>
 *   <li>Kill switch {@link #PROP_OFF} ({@code "persist.gen5w.hud.cpdist.off"}, 28 B &lt;= 31 B) disables restoration.</li>
 *   <li>Destination maneuver types ({@code 10, 12, 24, 25, 27}) are never restored.</li>
 *   <li>Restoration is bounded to {@code [1, baseDist]} (never exceeds the {@code 0x5202} segment distance or a prior
 *       direct item 10 distance on the same maneuver).</li>
 *   <li>Immediately discarded (and not resurrected for that maneuver until a new {@code 0x5202} or route reset) on
 *       total remaining distance increase, segment exhaustion ({@code rem <= 0}), route state != {@code 1}, or session end.</li>
 *   <li>Immediately discarded when fresh direct item 10 distance arrives.</li>
 *   <li>Rounded total-distance residual turn handling: if a 100 m quantization step (e.g. {@code 3154 -> 3100}) would
 *       exhaust a maneuver solely within the same 100 m floor bucket, the residual turn may be held while that rounded
 *       value persists, and is immediately released as soon as a subsequent precise distance (e.g. {@code 3090}) or
 *       lower total distance arrives confirming passage.</li>
 * </ul>
 *
 * <p>Pure Java 7 (KitKat API 19 safe, zero obfuscated stock references). Nothing throws into callers.
 */
public final class CpDist {
    /** Kill switch property (28 UTF-8 bytes &lt;= KitKat 31B limit). "1" or "true" disables restoration. */
    public static final String PROP_OFF = "persist.gen5w.hud.cpdist.off";

    /** iAP2 RouteGuidanceState "route set" (active). */
    static final int ROUTE_SET = 1;

    /** Maximum cached 0x5202 maneuvers per route (LRU-bounded). */
    private static final int MAX_SEGS = 256;

    /** Pluggable property reader (tests override; production reads SystemProperties via reflection). */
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

    private static final class Seg {
        int dist = -1;
        int type = -1;
        boolean discarded;
    }

    private static final LinkedHashMap<Integer, Seg> SEGS = new LinkedHashMap<Integer, Seg>(32, 0.75f, false) {
        private static final long serialVersionUID = 1L;

        protected boolean removeEldestEntry(Map.Entry<Integer, Seg> eldest) {
            return size() > MAX_SEGS;
        }
    };

    /** Latest 0x5201 item 7 (DistanceRemaining) in meters for the current route. */
    private static boolean hasTotal;
    private static int lastTotal = -1;

    /** Latest direct 0x5201 item 10 distance for the current maneuver (upper bound if item 10 later drops). */
    private static int lastDirectIdx = -1;
    private static int lastDirectMeters = -1;
    private static int lastDirectTotal = -1;

    /** Active restoration state for a single maneuver index. */
    private static int activeIdx = -1;
    private static int activeBaseDist = -1;
    private static int activeBaseTotal = -1;
    private static int activePrevTotal = -1;
    private static int activeLastMeters = -1;
    private static boolean roundedHold;
    private static int roundedHoldTotal = -1;

    private CpDist() {
    }

    static void setPropSource(PropSource src) {
        propSource = src == null ? REAL_PROPS : src;
    }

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

    /** True for CarPlay iAP2 destination/end-of-route maneuver types that must never be restored. */
    public static boolean isDestinationType(int type) {
        return type == 10 || type == 12 || type == 24 || type == 25 || type == 27;
    }

    /**
     * True when {@code total} is a 100 m quantized floor step from a precise {@code prevTotal}
     * (e.g. {@code 3154 -> 3100}), where the drop may reflect display rounding rather than real travel.
     */
    static boolean isRoundedQuantization(int prevTotal, int total) {
        if (prevTotal <= total || total <= 0) return false;
        if ((total % 100) != 0 || (prevTotal % 100) == 0) return false;
        return (prevTotal - total) < 100 && (prevTotal / 100) == (total / 100);
    }

    /** 0x5202 RouteGuidanceManeuverUpdate hook: records per-index segment distance (item 5) and type (item 3). */
    public static synchronized void onManeuverUpdate(int idx, int type, int segDist) {
        try {
            if (idx < 0) return;
            Integer key = Integer.valueOf(idx);
            Seg seg = SEGS.get(key);
            if (seg == null) {
                seg = new Seg();
                SEGS.put(key, seg);
            }
            if (type >= 0) seg.type = type;
            if (segDist >= 0) {
                if (seg.dist != segDist || seg.discarded) {
                    seg.dist = segDist;
                    seg.discarded = false;
                    if (activeIdx == idx) clearActive();
                    if (lastDirectIdx == idx) {
                        lastDirectIdx = -1;
                        lastDirectMeters = -1;
                        lastDirectTotal = -1;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 0x5201 RouteGuidanceUpdate hook (called from {@link RawLanes#cur(Object, int)} before {@link Near#cp}):
     * {@code state} is item 1 ({@link Integer#MIN_VALUE} if absent), {@code totalRem} is item 7 ({@code -1} if absent),
     * {@code directDist} is item 10 ({@code -1} if absent), {@code curIdx} is item 13[0] ({@code -1} if absent).
     */
    public static synchronized void onRouteUpdate(int state, int totalRem, int directDist, int curIdx) {
        try {
            if (state != Integer.MIN_VALUE && state != ROUTE_SET) {
                resetRoute();
                return;
            }
            if (totalRem >= 0) {
                int prev = hasTotal ? lastTotal : -1;
                lastTotal = totalRem;
                hasTotal = true;
                if (activeIdx >= 0) {
                    if (prev >= 0 && totalRem > prev) {
                        markDiscarded(activeIdx);
                        clearActive();
                    } else if (roundedHold) {
                        if (totalRem > roundedHoldTotal) {
                            markDiscarded(activeIdx);
                            clearActive();
                        } else if (totalRem < roundedHoldTotal || (totalRem % 100) != 0) {
                            roundedHold = false;
                            roundedHoldTotal = -1;
                            int rawRem = activeBaseDist - (activeBaseTotal - totalRem);
                            activePrevTotal = totalRem;
                            if (rawRem <= 0) {
                                markDiscarded(activeIdx);
                                clearActive();
                            } else {
                                activeLastMeters = Math.min(activeBaseDist, rawRem);
                            }
                        }
                    }
                }
            }
            if (directDist >= 0) {
                clearActive();
                if (curIdx >= 0) {
                    lastDirectIdx = curIdx;
                    lastDirectMeters = directDist;
                    lastDirectTotal = hasTotal ? lastTotal : -1;
                } else {
                    lastDirectIdx = -1;
                    lastDirectMeters = -1;
                    lastDirectTotal = -1;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Direct item 10 distance observed in {@link Near#cp}: immediately discards any active restoration. */
    public static synchronized void onDirectMeters(int idx, int meters) {
        try {
            if (meters < 0) return;
            clearActive();
            if (idx >= 0) {
                lastDirectIdx = idx;
                lastDirectMeters = meters;
                lastDirectTotal = hasTotal ? lastTotal : -1;
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 0.7.1 late (hud_cpd0, Near): the direct distance just recorded for {@code idx} by {@link #onRouteUpdate} belongs to the previous maneuver (Near holds it):
     * forgotten, so a later restoration of {@code idx} is not capped by it.
     */
    public static synchronized void forgetDirect(int idx) {
        try {
            if (idx >= 0 && lastDirectIdx == idx) {
                lastDirectIdx = -1;
                lastDirectMeters = -1;
                lastDirectTotal = -1;
            }
            if (idx >= 0 && activeIdx == idx) clearActive();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Resolves a bounded restored maneuver distance when {@code 0x5201} omitted item 10 ({@code meters < 0}).
     * Returns restored meters {@code > 0}, or {@code -1} if restoration is disabled, unavailable, or discarded.
     */
    public static synchronized int resolve(int idx, int manType) {
        try {
            if (isOff() || idx < 0 || !hasTotal) {
                clearActive();
                return -1;
            }
            if (isDestinationType(manType)) {
                clearActive();
                return -1;
            }
            Seg seg = SEGS.get(Integer.valueOf(idx));
            if (seg == null || seg.dist <= 0 || seg.discarded || isDestinationType(seg.type)) {
                clearActive();
                return -1;
            }

            if (activeIdx != idx) {
                clearActive();
                int baseDist = seg.dist;
                int baseTotal = lastTotal;
                int prevTotal = lastTotal;
                if (lastDirectIdx == idx && lastDirectMeters >= 0) {
                    if (lastDirectMeters == 0) {
                        seg.discarded = true;
                        return -1;
                    }
                    if (lastDirectMeters < baseDist) baseDist = lastDirectMeters;
                    if (lastDirectTotal >= 0) {
                        if (lastTotal > lastDirectTotal) {
                            seg.discarded = true;
                            return -1;
                        }
                        baseTotal = lastDirectTotal;
                        prevTotal = lastDirectTotal;
                    }
                }
                activeIdx = idx;
                activeBaseDist = baseDist;
                activeBaseTotal = baseTotal;
                activePrevTotal = prevTotal;
                activeLastMeters = baseDist;
                roundedHold = false;
                roundedHoldTotal = -1;
            }

            int total = lastTotal;
            if (total > activePrevTotal) {
                seg.discarded = true;
                clearActive();
                return -1;
            }

            int delta = activeBaseTotal - total;
            int rawRem = activeBaseDist - delta;

            if (roundedHold) {
                if (total == roundedHoldTotal) {
                    return activeLastMeters;
                }
                // Precise distance or further drop below the held rounded value immediately releases the hold.
                roundedHold = false;
                roundedHoldTotal = -1;
                activePrevTotal = total;
                if (rawRem <= 0) {
                    seg.discarded = true;
                    clearActive();
                    return -1;
                }
                activeLastMeters = Math.min(activeBaseDist, rawRem);
                return activeLastMeters;
            }

            if (rawRem <= 0) {
                if (isRoundedQuantization(activePrevTotal, total)) {
                    roundedHold = true;
                    roundedHoldTotal = total;
                    activePrevTotal = total;
                    return activeLastMeters;
                }
                seg.discarded = true;
                clearActive();
                return -1;
            }

            activePrevTotal = total;
            activeLastMeters = Math.min(activeBaseDist, rawRem);
            return activeLastMeters;
        } catch (Throwable ignored) {
            clearActive();
            return -1;
        }
    }

    /** Returns the currently active restored meters for {@code idx} if up-to-date with {@code lastTotal}, or {@code -1}. */
    public static synchronized int currentMeters(int idx) {
        if (idx < 0 || activeIdx != idx || activeLastMeters <= 0 || isOff()) return -1;
        if (hasTotal && activePrevTotal != lastTotal) return -1;
        return activeLastMeters;
    }

    /** True while a residual turn is being held solely due to a 100 m rounded total distance. */
    static synchronized boolean isRoundedHold() {
        return roundedHold;
    }

    /** Route reset (state != 1 or e/c.ad()): forgets current route's segments and restoration state. */
    public static synchronized void onRouteReset() {
        resetRoute();
    }

    /** Session / guidance end: forgets everything. */
    public static synchronized void reset() {
        resetRoute();
    }

    private static void markDiscarded(int idx) {
        Seg seg = SEGS.get(Integer.valueOf(idx));
        if (seg != null) seg.discarded = true;
    }

    private static void clearActive() {
        activeIdx = -1;
        activeBaseDist = -1;
        activeBaseTotal = -1;
        activePrevTotal = -1;
        activeLastMeters = -1;
        roundedHold = false;
        roundedHoldTotal = -1;
    }

    /**
     * 0.8.3 read-only snapshot for CarPlay shadow recommended-lane comparison ({@link CpShadow}):
     * returns {@code {curIdx, curType, curDist, nextType, nextGap}} or {@code null} when no active maneuver is known.
     */
    public static synchronized int[] shadowSnapshot() {
        try {
            int idx = lastDirectIdx >= 0 ? lastDirectIdx : activeIdx;
            if (idx < 0) return null;
            Seg curSeg = SEGS.get(Integer.valueOf(idx));
            if (curSeg == null || curSeg.type < 0) return null;
            int curDist = (lastDirectIdx == idx && lastDirectMeters > 0) ? lastDirectMeters
                    : (activeIdx == idx && activeLastMeters > 0) ? activeLastMeters
                    : curSeg.dist;
            Seg nextSeg = SEGS.get(Integer.valueOf(idx + 1));
            int nextType = nextSeg != null ? nextSeg.type : -1;
            int nextGap = nextSeg != null ? nextSeg.dist : -1;
            return new int[] { idx, curSeg.type, curDist, nextType, nextGap };
        } catch (Throwable t) {
            return null;
        }
    }

    private static final String PROP_SLSH_ON = "persist.gen5w.hud.slsh.on";
    private static Method shPropGet;
    private static boolean shPropResolved;
    private static long shAt = Long.MIN_VALUE;
    private static boolean shOn;
    private static boolean shWasOn;

    /** 0.8.3 audit #6: check persist.gen5w.hud.slsh.on (1 s cache) BEFORE reflecting into CpShadow. */
    private static boolean shadowOn() {
        try {
            long now = System.nanoTime() / 1000000L;
            if (shAt == Long.MIN_VALUE || now - shAt >= 1000L || now < shAt) {
                shAt = now;
                if (!shPropResolved) {
                    shPropResolved = true;
                    shPropGet = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                }
                if (shPropGet == null) {
                    shOn = false;
                } else {
                    Object r = shPropGet.invoke(null, PROP_SLSH_ON, "");
                    shOn = "1".equals(r == null ? "" : String.valueOf(r).trim());
                }
            }
            return shOn;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void resetRoute() {
        SEGS.clear();
        hasTotal = false;
        lastTotal = -1;
        lastDirectIdx = -1;
        lastDirectMeters = -1;
        lastDirectTotal = -1;
        clearActive();
        boolean onNow = shadowOn();
        if (!onNow && !shWasOn) return;
        shWasOn = onNow;
        try {
            Method m = Class.forName("com.jmk.hud.CpShadow").getDeclaredMethod("clearIpc");
            m.setAccessible(true);
            m.invoke(null);
        } catch (Throwable ignored) {
        }
    }
}
