package com.jmk.hud;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */




























public final class CpDist {

    public static final String PROP_OFF = "persist.gen5w.hud.cpdist.off";


    static final int ROUTE_SET = 1;


    private static final int MAX_SEGS = 256;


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


    private static boolean hasTotal;
    private static int lastTotal = -1;


    private static int lastDirectIdx = -1;
    private static int lastDirectMeters = -1;
    private static int lastDirectTotal = -1;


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


    public static boolean isDestinationType(int type) {
        return type == 10 || type == 12 || type == 24 || type == 25 || type == 27;
    }





    static boolean isRoundedQuantization(int prevTotal, int total) {
        if (prevTotal <= total || total <= 0) return false;
        if ((total % 100) != 0 || (prevTotal % 100) == 0) return false;
        return (prevTotal - total) < 100 && (prevTotal / 100) == (total / 100);
    }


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


    public static synchronized int currentMeters(int idx) {
        if (idx < 0 || activeIdx != idx || activeLastMeters <= 0 || isOff()) return -1;
        if (hasTotal && activePrevTotal != lastTotal) return -1;
        return activeLastMeters;
    }


    static synchronized boolean isRoundedHold() {
        return roundedHold;
    }


    public static synchronized void onRouteReset() {
        resetRoute();
    }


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
