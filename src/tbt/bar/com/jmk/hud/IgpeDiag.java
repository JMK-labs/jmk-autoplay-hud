package com.jmk.hud;

import android.util.Log;

import com.hkmc.cluster.NavigationCluster;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */

/**
 * HUD 1.0.6: two default-OFF diagnostic/cluster switches:
 * 1) hud_igpe_diag (persist.gen5w.hud.igpediag.on, 29B, default OFF): numeric-only change-deduped diagnostic log
 *    for stock cluster messages 0x17e4-0x17e6 / 0x17ed-0x17ef, stock sendClusterData 0x4b/0x4d/0x4e,
 *    and GPM updateTBTInfo/updateTBTSubInfo. NEVER logs address, road, or destination names.
 *    When ON, also appends immediately to /data/data/<pkg>/files/leafia-lane.log (256 KiB cap + .1 rotation)
 *    so records survive IGN off/on and ring gaps, and are automatically collected by UploadBundle.
 *    When OFF, never creates or opens any file.
 * 2) hud_tbt_sub (persist.gen5w.hud.tbtsub.on, 27B, default OFF): sends NavigationCluster.updateTBTSubInfo
 *    ONLY when phone actually provided distance or ETA values AND the values changed since last send.
 * Both switches are default OFF -> byte-for-byte identical cluster output when OFF.
 */
public final class IgpeDiag {
    private static final String TAG = "JMKHUD";

    public static final String P_DIAG = "persist.gen5w.hud.igpediag.on";   // 29B <= 31B
    public static final String P_SUB  = "persist.gen5w.hud.tbtsub.on";     // 27B <= 31B

    static final int MAX_LOGS = 600;
    static final long DEFAULT_MAX_FILE_BYTES = 512L * 1024L;   // 0x80000, matches LeafiaLane cap
    private static final long PROP_TTL_MS = 5000L;

    /** Test hooks (null in production). */
    static String testDiagProp;
    static String testSubProp;
    static StringBuilder testSink;
    static File testLogFile;
    static long maxFileBytes = DEFAULT_MAX_FILE_BYTES;
    private static int logCount;
    private static final Map<String, String> lastByKey = new HashMap<String, String>();
    private static String lastSubSentKey = "";
    private static Method spGetMethod;
    private static boolean spInitDone;
    private static long diagCacheAt = -PROP_TTL_MS;
    private static boolean diagCached;
    private static long subCacheAt = -PROP_TTL_MS;
    private static boolean subCached;
    private static String cachedPkg;

    private IgpeDiag() { }

    static void resetForTest() {
        synchronized (IgpeDiag.class) {
            testDiagProp = null;
            testSubProp = null;
            testSink = null;
            testLogFile = null;
            maxFileBytes = DEFAULT_MAX_FILE_BYTES;
            logCount = 0;
            lastByKey.clear();
            lastSubSentKey = "";
            diagCacheAt = -PROP_TTL_MS;
            diagCached = false;
            subCacheAt = -PROP_TTL_MS;
            subCached = false;
            cachedPkg = null;
        }
    }

    private static String prop(String key, String override) {
        if (override != null) return override;
        try {
            Method m = spGetMethod;
            if (m == null && !spInitDone) {
                spInitDone = true;
                Class<?> sp = Class.forName("android.os.SystemProperties");
                m = sp.getMethod("get", String.class, String.class);
                spGetMethod = m;
            }
            if (m == null) return "";
            Object v = m.invoke(null, key, "");
            return v instanceof String ? (String) v : "";
        } catch (Throwable t) {
            return "";
        }
    }

    public static boolean diagOn() {
        if (testDiagProp != null) return "1".equals(testDiagProp);
        long now = System.currentTimeMillis();
        if (now - diagCacheAt >= PROP_TTL_MS || now < diagCacheAt) {
            diagCached = "1".equals(prop(P_DIAG, null));
            diagCacheAt = now;
        }
        return diagCached;
    }

    public static boolean subOn() {
        if (testSubProp != null) return "1".equals(testSubProp);
        long now = System.currentTimeMillis();
        if (now - subCacheAt >= PROP_TTL_MS || now < subCacheAt) {
            subCached = "1".equals(prop(P_SUB, null));
            subCacheAt = now;
        }
        return subCached;
    }

    public static boolean isTrackedMsg(int msgType) {
        return (msgType >= 0x17e4 && msgType <= 0x17e6) || (msgType >= 0x17ed && msgType <= 0x17ef);
    }

    public static boolean isTrackedData(int dataType) {
        return dataType == 0x4b || dataType == 0x4d || dataType == 0x4e;
    }

    private static String detectPkgLocked() {
        if (cachedPkg != null) return cachedPkg;
        String pkg = "";
        FileInputStream in = null;
        try {
            in = new FileInputStream("/proc/self/cmdline");
            byte[] buf = new byte[128];
            int n = in.read(buf);
            if (n > 0) {
                int end = 0;
                while (end < n && buf[end] != 0) end++;
                String raw = new String(buf, 0, end, "UTF-8").trim();
                int colon = raw.indexOf(':');
                if (colon > 0) raw = raw.substring(0, colon);
                if (raw.indexOf('/') < 0 && raw.indexOf("..") < 0 && raw.length() > 0) {
                    pkg = raw;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
        cachedPkg = pkg;
        return pkg;
    }

    private static File resolveLogFileLocked() {
        if (testLogFile != null) return testLogFile;
        String pkg = detectPkgLocked();
        if (pkg.length() == 0) return null;
        File dir = new File("/data/data/" + pkg + "/files");
        if (!dir.isDirectory()) return null;
        return new File(dir, "leafia-lane.log");
    }

    private static void appendFileLocked(String line) {
        File f = resolveLogFileLocked();
        if (f == null) return;
        FileOutputStream out = null;
        try {
            long cap = maxFileBytes > 0 ? maxFileBytes : DEFAULT_MAX_FILE_BYTES;
            if (f.isFile() && f.length() >= cap) {
                File old = new File(f.getPath() + ".1");
                if (old.exists()) old.delete();
                f.renameTo(old);
            }
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
            byte[] data = (ts + " " + line + "\n").getBytes("UTF-8");
            out = new FileOutputStream(f, true);
            out.write(data);
            out.flush();
        } catch (Throwable ignored) {
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) { }
        }
    }

    private static void emitChanged(String key, String line) {
        synchronized (IgpeDiag.class) {
            String prev = lastByKey.get(key);
            if (line.equals(prev)) return;
            if (logCount >= MAX_LOGS) return;
            lastByKey.put(key, line);
            logCount++;
            appendFileLocked(line);
        }
        if (testSink != null) {
            testSink.append(line).append('\n');
        } else {
            Log.i(TAG, line);
        }
    }

    /** Switch 1 (default OFF): logs numeric msgType & int values ONLY for 0x17e4-e6 / 0x17ed-ef when changed. */
    public static void logMsg(int msgType, int[] values) {
        if (!diagOn() || !isTrackedMsg(msgType)) return;
        StringBuilder sb = new StringBuilder(64);
        sb.append("igpe_diag msg=0x").append(Integer.toHexString(msgType));
        if (values == null) {
            sb.append(" len=0");
        } else {
            int n = Math.min(values.length, 16);
            sb.append(" len=").append(values.length).append(" v=");
            for (int i = 0; i < n; i++) {
                if (i > 0) sb.append(',');
                sb.append(values[i]);
            }
        }
        emitChanged("m:" + msgType, sb.toString());
    }

    /** Switch 1 (default OFF): logs numeric sendClusterData 0x4b/0x4d/0x4e ints & byte-len ONLY (never strings) when changed. */
    public static void logData(int dataType, int[] ints, byte[] bytes) {
        if (!diagOn() || !isTrackedData(dataType)) return;
        StringBuilder sb = new StringBuilder(64);
        sb.append("igpe_diag data=0x").append(Integer.toHexString(dataType));
        if (ints == null) {
            sb.append(" ilen=0");
        } else {
            int n = Math.min(ints.length, 16);
            sb.append(" ilen=").append(ints.length).append(" v=");
            for (int i = 0; i < n; i++) {
                if (i > 0) sb.append(',');
                sb.append(ints[i]);
            }
        }
        sb.append(" blen=").append(bytes == null ? 0 : bytes.length);
        emitChanged("d:" + dataType, sb.toString());
    }

    /** Switch 1 (default OFF): logs numeric-only updateTBTInfo / updateTBTSubInfo fields (never road/dest strings) when changed. */
    public static void logTbt(String kind, int a, int b, float c, float d, int e) {
        if (!diagOn()) return;
        String line = "igpe_diag " + kind + " a=" + a + " b=" + b + " c=" + c + " d=" + d + " e=" + e;
        emitChanged("t:" + kind, line);
    }

    /**
     * Switch 2 (default OFF): sends NavigationCluster.updateTBTSubInfo ONLY when phone provided distance or ETA
     * and the values differ from the last sent frame (prevents alternating/duplicate writes with GPM onTrip).
     * Returns true iff updateTBTSubInfo was actually invoked.
     */
    public static boolean sendTbtSubIfPhone(Object cluster, float remDist, int remUnit, int etaH, int etaM,
            int remMin, boolean hasDist, boolean hasEta) {
        if (!subOn() || !(cluster instanceof NavigationCluster)) return false;
        boolean okDist = hasDist && remDist > 0f;
        boolean okEta = hasEta && (etaH >= 0 || etaM >= 0 || remMin >= 0);
        if (!okDist && !okEta) return false;
        float distVal = okDist ? remDist : 0f;
        int unitVal = okDist ? remUnit : -1;
        int hVal = okEta && etaH >= 0 ? etaH : 0;
        int mVal = okEta && etaM >= 0 ? etaM : 0;
        int minVal = okEta && remMin >= 0 ? remMin : 0;
        String sig = distVal + ":" + unitVal + ":" + hVal + ":" + mVal + ":" + minVal;
        synchronized (IgpeDiag.class) {
            if (sig.equals(lastSubSentKey)) return false;
            lastSubSentKey = sig;
        }
        ((NavigationCluster) cluster).updateTBTSubInfo(distVal, unitVal, hVal, mVal, minVal, 0, 0, 0f, -1, 0);
        logTbt("updateTBTSubInfo", unitVal, minVal, distVal, 0f, hVal * 100 + mVal);
        return true;
    }
}
