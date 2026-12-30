package com.jmk.hud;

import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room): CarPlay smaller scaling controller inside HKMC_DiPO
 * (PROCESS-FLOWS 6z.12; 20261228-220908-cp-scale-design-ok-five-points.md, Audit B #1).
 *
 * <p>Architecture:
 * <ul>
 *   <li>Stock {@code e/a/i.nb()} (which sets {@code mX}/{@code mY}/{@code mZ}/{@code na}) is left 100% untouched,
 *       so {@code DipoService.useSSUpdateCPScreen()} compares stock physical widths and keeps split-screen
 *       ON -&gt; OFF -&gt; ON restart count identical to stock (req #3).</li>
 *   <li>Both {@code widthPhysical}/{@code heightPhysical} scaling and {@code viewAreas} injection happen inside
 *       {@code libCarPlayCore.so} ({@code AirPlayCopyServerInfo}, {@code carplay-core-scale.r2}) on every
 *       {@code GET /info} request, so changes take effect on the very next CarPlay connection with no reboot (req #4).</li>
 *   <li>This class syncs {@code /data/local/tmp/jmk-autoplay-hud/run/cp-scale} ({@code "<effPct> <split>\n"}) from
 *       system properties + live split state, consumes {@code cp-scale-hit} written by {@code libCarPlayCore.so},
 *       tracks per-scale end-to-end display success in {@code cp-scale-state}, and triggers count/outcome-only
 *       (zero timers) stock-probe + auto-revert (Audit B #1):
 *       if a scaled session ends before {@code onScreenStarted()}, the very next session runs at stock 100 once;
 *       if stock 100 reaches {@code onScreenStarted()}, a never-seen scale reverts immediately to stock 100 while a
 *       previously-seen scale gets one more try and reverts if that fails; if stock 100 also fails before
 *       {@code onScreenStarted()}, the failure is not caused by scaling so the chosen scale is restored.</li>
 *   <li>800-width head units are not blocked; every session emits an {@code EVT cp-scale} telemetry line carrying
 *       {@code w}, {@code h}, {@code pct}, {@code eff}, {@code split}, {@code res} (req #2).</li>
 * </ul>
 *
 * <p>Rule 14 hook properties:
 * (1) Looper: none required (synchronous property/file I/O only).
 * (2) Binder: none (all Throwables caught; never throws into DiPO callbacks).
 * (3) Transport: identical for wireless (USB dongle / stock Wi-Fi) and wired CarPlay — every session passes through
 *     {@code AirPlayCopyServerInfo} and {@code com.daudio.app.dipo.e.m} lifecycle callbacks.
 */
public final class CpScale {
    private static final String TAG = "JMKHUD";

    /** KitKat system property names (all <= 31 chars). */
    public static final String PROP_OFF = "persist.gen5w.hud.cpscl.off";   // 27 chars: "1" when hud_cp_scale=0
    public static final String PROP_PCT = "persist.gen5w.hud.cp.scale";    // 26 chars: "100" | "80" | "70" | "50"
    public static final String PROP_GEN = "persist.gen5w.hud.cpscl.gen";   // 27 chars: user selection generation

    /** Supported scale steps (req #5: centralized constants). */
    public static final int[] STEPS = {100, 80, 70, 50};
    public static final String[] LABELS = {"순정", "조금 작게", "작게", "더 작게"};

    public static final String RUN_DIR = "/data/local/tmp/jmk-autoplay-hud/run";
    public static final String FILE_CFG = RUN_DIR + "/cp-scale";
    public static final String FILE_HIT = RUN_DIR + "/cp-scale-hit";
    public static final String FILE_STATE = RUN_DIR + "/cp-scale-state";

    private static final AtomicInteger SEQ = new AtomicInteger(0);

    interface Env {
        String getProp(String key);
        String readFile(String path);
        boolean writeFile(String path, String content);
        boolean deleteFile(String path);
        void log(String line);
        int pid();
        String bootId();
    }

    private static final class AndroidEnv implements Env {
        private Method getM;
        private boolean resolved;

        @Override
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

        @Override
        public String readFile(String path) {
            FileInputStream in = null;
            try {
                File f = new File(path);
                if (!f.isFile()) return null;
                in = new FileInputStream(f);
                byte[] buf = new byte[512];
                int n = 0, r;
                while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
                return new String(buf, 0, n, "UTF-8");
            } catch (Throwable t) {
                return null;
            } finally {
                if (in != null) try { in.close(); } catch (Throwable ignored) { }
            }
        }

        @Override
        public boolean writeFile(String path, String content) {
            FileOutputStream out = null;
            try {
                File target = new File(path);
                File parent = target.getParentFile();
                if (parent != null && !parent.isDirectory()) parent.mkdirs();
                File tmp = new File(path + ".tmp." + Process.myPid());
                out = new FileOutputStream(tmp);
                out.write(content.getBytes("UTF-8"));
                out.flush();
                out.close();
                out = null;
                tmp.setReadable(true, false);
                if (!tmp.renameTo(target)) {
                    // Fallback direct write if rename across permissions fails
                    tmp.delete();
                    out = new FileOutputStream(target);
                    out.write(content.getBytes("UTF-8"));
                    out.flush();
                    out.close();
                    out = null;
                    target.setReadable(true, false);
                }
                return true;
            } catch (Throwable t) {
                return false;
            } finally {
                if (out != null) try { out.close(); } catch (Throwable ignored) { }
            }
        }

        @Override
        public boolean deleteFile(String path) {
            try { return new File(path).delete(); } catch (Throwable t) { return false; }
        }

        @Override
        public void log(String line) {
            try { Log.i(TAG, line); } catch (Throwable ignored) { }
        }

        @Override
        public int pid() {
            try { return Process.myPid(); } catch (Throwable t) { return 0; }
        }

        @Override
        public String bootId() {
            String s = readFile("/proc/sys/kernel/random/boot_id");
            return s == null ? "" : s.trim();
        }
    }

    static volatile Env env = new AndroidEnv();

    private static final Object LOCK = new Object();
    private static boolean bootChecked;
    private static boolean splitOn;
    private static boolean displayStarted;
    private static boolean sessionEnded;
    private static int lastScreenW;
    private static int lastScreenH;

    private CpScale() { }

    /** Normalize any configured scale percentage into {100, 80, 70, 50}; invalid/empty -> 100. */
    public static int normalizePct(String raw) {
        if (raw == null) return 100;
        String s = raw.trim();
        if ("80".equals(s)) return 80;
        if ("70".equals(s)) return 70;
        if ("50".equals(s)) return 50;
        return 100;
    }

    /** Parse non-negative generation integer; invalid/empty -> 0. */
    public static int parseGen(String raw) {
        if (raw == null) return 0;
        String s = raw.trim();
        if (s.length() == 0 || s.length() > 9) return 0;
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return 0;
            v = v * 10 + (c - '0');
        }
        return v;
    }

    static final class State {
        final Set<Integer> okPcts = new HashSet<Integer>();
        boolean reverted;
        int revPct;
        int revGen;
        // Audit B #1 (count/outcome-only, zero timers): next-connection stock probe and 1-shot retry for previously-seen scales
        int probePct;
        int probeGen;
        boolean probeSeen;
        int retryPct;
        int retryGen;
        int lastW;
        int lastH;
        int lastPct = 100;
        String lastRes = "none";
        /** 1.0.4 (audit B10): boot_id active when cp-scale-hit was armed; different boot discards stale hit without counting as failure. */
        String hitBoot = "";
        /** 1.0.4 (audit N3): consecutive finalized-without-display count at the same (pct, gen); 1st is forgiven (cable unplug), 2nd triggers probe/revert, any display success resets to 0. */
        int finCount;
        int finPct;
        int finGen;

        void clearStaleGen(int curGen) {
            if (reverted && revGen != curGen) { reverted = false; revPct = 0; }
            if (probePct != 0 && probeGen != curGen) { probePct = 0; probeSeen = false; }
            if (retryPct != 0 && retryGen != curGen) { retryPct = 0; }
            if (finCount > 0 && finGen != curGen) { finCount = 0; finPct = 0; }
        }

        static State parse(String text) {
            State st = new State();
            if (text == null) return st;
            String[] lines = text.split("\n");
            for (int i = 0; i < lines.length; i++) {
                String l = lines[i].trim();
                int eq = l.indexOf('=');
                if (eq <= 0) continue;
                String k = l.substring(0, eq).trim();
                String v = l.substring(eq + 1).trim();
                if ("ok_pcts".equals(k)) {
                    if (v.length() > 0) {
                        String[] ps = v.split(",");
                        for (int j = 0; j < ps.length; j++) {
                            int p = parseInt(ps[j].trim(), -1);
                            if (p == 100 || p == 80 || p == 70 || p == 50) st.okPcts.add(Integer.valueOf(p));
                        }
                    }
                } else if ("reverted".equals(k)) {
                    st.reverted = "1".equals(v);
                } else if ("rev_pct".equals(k)) {
                    st.revPct = parseInt(v, 0);
                } else if ("rev_gen".equals(k)) {
                    st.revGen = parseGen(v);
                } else if ("probe_pct".equals(k)) {
                    int p = parseInt(v, 0);
                    st.probePct = (p == 80 || p == 70 || p == 50) ? p : 0;
                } else if ("probe_gen".equals(k)) {
                    st.probeGen = parseGen(v);
                } else if ("probe_seen".equals(k)) {
                    st.probeSeen = "1".equals(v);
                } else if ("retry_pct".equals(k)) {
                    int p = parseInt(v, 0);
                    st.retryPct = (p == 80 || p == 70 || p == 50) ? p : 0;
                } else if ("retry_gen".equals(k)) {
                    st.retryGen = parseGen(v);
                } else if ("last_w".equals(k)) {
                    st.lastW = parseInt(v, 0);
                } else if ("last_h".equals(k)) {
                    st.lastH = parseInt(v, 0);
                } else if ("last_pct".equals(k)) {
                    st.lastPct = parseInt(v, 100);
                } else if ("last_res".equals(k)) {
                    if (v.length() > 0 && v.length() <= 32) st.lastRes = v;
                } else if ("hit_boot".equals(k)) {
                    if (v.length() > 0 && v.length() <= 64) st.hitBoot = v;
                } else if ("fin_cnt".equals(k)) {
                    st.finCount = Math.max(0, parseInt(v, 0));
                } else if ("fin_pct".equals(k)) {
                    int p = parseInt(v, 0);
                    st.finPct = (p == 80 || p == 70 || p == 50) ? p : 0;
                } else if ("fin_gen".equals(k)) {
                    st.finGen = parseGen(v);
                }
            }
            return st;
        }

        String format() {
            int[] arr = new int[okPcts.size()];
            int idx = 0;
            for (Integer x : okPcts) arr[idx++] = x.intValue();
            Arrays.sort(arr);
            StringBuilder ok = new StringBuilder();
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) ok.append(',');
                ok.append(arr[i]);
            }
            return "ok_pcts=" + ok
                    + "\nreverted=" + (reverted ? "1" : "0")
                    + "\nrev_pct=" + revPct
                    + "\nrev_gen=" + revGen
                    + "\nprobe_pct=" + probePct
                    + "\nprobe_gen=" + probeGen
                    + "\nprobe_seen=" + (probeSeen ? "1" : "0")
                    + "\nretry_pct=" + retryPct
                    + "\nretry_gen=" + retryGen
                    + "\nlast_w=" + lastW
                    + "\nlast_h=" + lastH
                    + "\nlast_pct=" + lastPct
                    + "\nlast_res=" + lastRes
                    + "\nhit_boot=" + hitBoot
                    + "\nfin_cnt=" + finCount
                    + "\nfin_pct=" + finPct
                    + "\nfin_gen=" + finGen
                    + "\n";
        }
    }

    static final class Hit {
        final int pct, wPx, hPx, wMm, hMm, newWMm, newHMm;
        final String bootId;

        Hit(int pct, int wPx, int hPx, int wMm, int hMm, int newWMm, int newHMm, String bootId) {
            this.pct = pct; this.wPx = wPx; this.hPx = hPx;
            this.wMm = wMm; this.hMm = hMm; this.newWMm = newWMm; this.newHMm = newHMm;
            this.bootId = bootId == null ? "" : bootId;
        }

        static Hit parse(String text) {
            if (text == null) return null;
            String s = text.trim();
            if (s.length() == 0) return null;
            String[] f = s.split("\\s+");
            if (f.length < 7) return null;
            int pct = parseInt(f[0], -1);
            if (pct != 80 && pct != 70 && pct != 50) return null;
            int wPx = parseInt(f[1], 0), hPx = parseInt(f[2], 0);
            int wMm = parseInt(f[3], 0), hMm = parseInt(f[4], 0);
            int nw = parseInt(f[5], 0), nh = parseInt(f[6], 0);
            if (wPx <= 0 || hPx <= 0 || wMm <= 0 || hMm <= 0 || nw <= 0 || nh <= 0) return null;
            String bid = f.length >= 8 ? f[7].trim() : "";
            return new Hit(pct, wPx, hPx, wMm, hMm, nw, nh, bid);
        }
    }

    private static int parseInt(String s, int def) {
        if (s == null || s.length() == 0 || s.length() > 9) return def;
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return def;
            v = v * 10 + (c - '0');
        }
        return v;
    }

    /** Compute effective scale percentage for libCarPlayCore.so given current properties, split state, and persisted state. */
    static int effectivePct(boolean killOff, int reqPct, int curGen, boolean split, State st) {
        if (killOff || split || reqPct == 100) return 100;
        if (st.reverted && st.revGen == curGen) return 100;
        if (st.probePct != 0 && st.probeGen == curGen) return 100;
        return reqPct;
    }

    /**
     * Called from {@code e/a/i.mU()} (and {@code useSSUpdateCPScreen} path) whenever DiPO evaluates display width /
     * split-screen state. On the first call of a fresh DiPO process (before this process sends any {@code /info}),
     * any leftover {@code cp-scale-hit} proves the previous DiPO process died after {@code /info} and before
     * {@code onScreenStarted()}, so we evaluate the same 4 auto-revert conditions with zero timers (audit R1 #1).
     */
    public static void syncSplit(boolean isSplit, int screenW, int screenH) {
        try {
            synchronized (LOCK) {
                splitOn = isSplit;
                if (screenW > 0) lastScreenW = screenW;
                if (screenH > 0) lastScreenH = screenH;
                if (!bootChecked) {
                    bootChecked = true;
                    checkCrashResidualLocked();
                }
                recordBootLocked(env);
                syncConfigLocked(false);
            }
        } catch (Throwable ignored) { }
    }

    private static void checkCrashResidualLocked() {
        Env e = env;
        if (e == null) return;
        Hit hit = Hit.parse(e.readFile(FILE_HIT));
        if (hit == null) return;
        e.deleteFile(FILE_HIT);
        // 1.0.4 (audit B10): power cut / reboot leaves cp-scale-hit on disk; compare boot_id (in hit or state) and discard if different boot.
        String curBoot = e.bootId();
        State st = State.parse(e.readFile(FILE_STATE));
        String hitBoot = hit.bootId.length() > 0 ? hit.bootId : st.hitBoot;
        if (curBoot != null && curBoot.length() > 0 && !curBoot.equals(hitBoot)) {
            st.hitBoot = curBoot;
            e.writeFile(FILE_STATE, st.format());
            e.log("cp-scale: discarded stale cp-scale-hit from previous boot (hitBoot=" + (hitBoot.length() > 0 ? hitBoot : "none") + ")");
            return;
        }
        evaluateFailureLocked(e, hit, "process_died");
    }

    private static void recordBootLocked(Env e) {
        if (e == null) return;
        String curBoot = e.bootId();
        if (curBoot == null || curBoot.length() == 0) return;
        State st = State.parse(e.readFile(FILE_STATE));
        if (!curBoot.equals(st.hitBoot)) {
            st.hitBoot = curBoot;
            e.writeFile(FILE_STATE, st.format());
        }
    }

    /** Called from {@code com.daudio.app.dipo.e.m.onSessionCreated()}. */
    public static void onSessionBegin() {
        try {
            synchronized (LOCK) {
                bootChecked = true;
                displayStarted = false;
                sessionEnded = false;
                recordBootLocked(env);
                syncConfigLocked(false);
            }
        } catch (Throwable ignored) { }
    }

    /**
     * Called from {@code com.daudio.app.dipo.e.m.onScreenStarted()} when the CarPlay video stream actually starts.
     * Records this scale once per session as proven-good in {@code ok_pcts}; subsequent {@code onScreenStarted()}
     * calls in the same session (e.g. returning from rear camera / stock screen after {@code onScreenStopped()})
     * are ignored unless a brand-new {@code cp-scale-hit} is present (audit R1 #2).
     * Audit B #1: if this session was a stock-100 probe after a scaled failure, stock succeeding proves the scale
     * caused the failure -> never-seen scale reverts immediately; previously-seen scale gets one retry.
     */
    public static void onScreenStarted() {
        try {
            synchronized (LOCK) {
                Env e = env;
                if (e == null) return;
                bootChecked = true;
                Hit hit = Hit.parse(e.readFile(FILE_HIT));
                if (displayStarted && hit == null) {
                    syncConfigLocked(false);
                    return;
                }
                displayStarted = true;
                boolean killOff = "1".equals(e.getProp(PROP_OFF));
                int reqPct = normalizePct(e.getProp(PROP_PCT));
                int curGen = parseGen(e.getProp(PROP_GEN));
                State st = State.parse(e.readFile(FILE_STATE));
                st.clearStaleGen(curGen);
                e.deleteFile(FILE_HIT);

                int eff = hit != null ? hit.pct : 100;
                int w = hit != null ? hit.wPx : lastScreenW;
                int h = hit != null ? hit.hPx : lastScreenH;
                st.okPcts.add(Integer.valueOf(eff));
                st.lastW = w;
                st.lastH = h;
                st.lastPct = eff;

                if (hit == null && !killOff && !splitOn && st.probePct != 0 && st.probeGen == curGen) {
                    int probed = st.probePct;
                    boolean seen = st.probeSeen;
                    st.probePct = 0;
                    st.probeSeen = false;
                    if (!seen) {
                        st.reverted = true;
                        st.revPct = probed;
                        st.revGen = curGen;
                        st.retryPct = 0;
                        st.lastRes = "reverted";
                        e.writeFile(FILE_STATE, st.format());
                        emitEvt(e, w, h, reqPct, probed, splitOn, "reverted", "stock_ok");
                        e.log("cp-scale: auto-reverted pct=" + probed + " -> 100 after stock probe succeeded (w=" + w + " h=" + h + " gen=" + curGen + ")");
                        syncConfigLocked(true);
                    } else {
                        st.retryPct = probed;
                        st.retryGen = curGen;
                        st.lastRes = "retry_scale";
                        e.writeFile(FILE_STATE, st.format());
                        emitEvt(e, w, h, reqPct, 100, splitOn, "retry_scale", "stock_ok");
                        e.log("cp-scale: stock probe succeeded for seen pct=" + probed + "; allowing one retry (gen=" + curGen + ")");
                        syncConfigLocked(true);
                    }
                    return;
                }

                if (hit != null) {
                    st.probePct = 0;
                    st.probeSeen = false;
                    st.retryPct = 0;
                }
                // 1.0.4 (audit N3): any successful display resets consecutive finalized-without-display counter to 0
                st.finCount = 0;
                st.finPct = 0;
                st.finGen = 0;
                st.lastRes = "ok";
                e.writeFile(FILE_STATE, st.format());

                emitEvt(e, w, h, reqPct, eff, splitOn, killOff ? "ok_kill" : "ok");
                syncConfigLocked(false);
            }
        } catch (Throwable ignored) { }
    }

    /** Zero-arg smali hook wrappers for {@code com.daudio.app.dipo.e.m}. */
    public static void onSessionFailed() { onSessionEnded("failed"); }
    public static void onSessionFinalized() { onSessionEnded("finalized"); }

    /**
     * Called from {@code com.daudio.app.dipo.e.m.onSessionFailed()} and {@code onSessionFinalized()}.
     * Audit B #1 (count/outcome-only, zero timers):
     * - Idempotent per session ({@code sessionEnded} avoids double-judging onSessionFailed + onSessionFinalized).
     * - Scaled failure before {@code onScreenStarted()}: enters stock-100 probe for next connection (or reverts
     *   immediately if this was already the 1-shot retry for a previously-seen scale).
     * - Stock-100 probe failure before {@code onScreenStarted()}: not caused by scaling -> clears probe and restores
     *   the user's chosen scale.
     */
    public static void onSessionEnded(String why) {
        try {
            synchronized (LOCK) {
                Env e = env;
                if (e == null) return;
                bootChecked = true;
                Hit hit = Hit.parse(e.readFile(FILE_HIT));
                e.deleteFile(FILE_HIT);

                if (sessionEnded && hit == null) {
                    syncConfigLocked(false);
                    return;
                }
                sessionEnded = true;

                boolean wasStarted = displayStarted;
                displayStarted = false;

                if (wasStarted) {
                    syncConfigLocked(false);
                    return;
                }

                if (hit != null) {
                    // 1.0.4 (audit B10 + N3): 1st clean finalized-without-display is forgiven (cable unplug/normal disconnect),
                    // but 2 consecutive finalized-without-display sessions at the same (pct, gen) enter stock-100 probe/auto-revert
                    // so an incompatible scale cannot stay stuck forever. Any onScreenStarted() resets finCount to 0.
                    if ("finalized".equals(why)) {
                        int curGen = parseGen(e.getProp(PROP_GEN));
                        State st = State.parse(e.readFile(FILE_STATE));
                        st.clearStaleGen(curGen);
                        if (st.finPct == hit.pct && st.finGen == curGen) {
                            st.finCount++;
                        } else {
                            st.finPct = hit.pct;
                            st.finGen = curGen;
                            st.finCount = 1;
                        }
                        if (st.finCount < 2) {
                            e.writeFile(FILE_STATE, st.format());
                            e.log("cp-scale: session finalized before display without failure (" + st.finCount + "/2, keeping pct=" + hit.pct + ")");
                            syncConfigLocked(false);
                            return;
                        }
                        st.finCount = 0;
                        st.finPct = 0;
                        st.finGen = 0;
                        e.writeFile(FILE_STATE, st.format());
                        evaluateFailureLocked(e, hit, "finalized_2x");
                        return;
                    }
                    evaluateFailureLocked(e, hit, why);
                    return;
                }

                // Stock-100 session ended before onScreenStarted(): if we were probing stock, stock also failed -> not scale's fault -> restore user's scale
                boolean killOff = "1".equals(e.getProp(PROP_OFF));
                int reqPct = normalizePct(e.getProp(PROP_PCT));
                int curGen = parseGen(e.getProp(PROP_GEN));
                State st = State.parse(e.readFile(FILE_STATE));
                st.clearStaleGen(curGen);
                if (!killOff && !splitOn && st.probePct != 0 && st.probeGen == curGen) {
                    int restore = st.probePct;
                    st.probePct = 0;
                    st.probeSeen = false;
                    st.lastPct = 100;
                    st.lastRes = "stock_failed";
                    e.writeFile(FILE_STATE, st.format());
                    emitEvt(e, lastScreenW, lastScreenH, reqPct, 100, splitOn, "stock_failed", why);
                    e.log("cp-scale: stock probe also failed -> restoring chosen pct=" + restore + " (gen=" + curGen + " why=" + why + ")");
                    syncConfigLocked(true);
                } else {
                    syncConfigLocked(false);
                }
            }
        } catch (Throwable ignored) { }
    }

    private static void evaluateFailureLocked(Env e, Hit hit, String why) {
        int reqPct = normalizePct(e.getProp(PROP_PCT));
        int curGen = parseGen(e.getProp(PROP_GEN));
        State st = State.parse(e.readFile(FILE_STATE));
        st.clearStaleGen(curGen);
        st.finCount = 0;
        st.finPct = 0;
        st.finGen = 0;

        st.lastW = hit.wPx;
        st.lastH = hit.hPx;
        st.lastPct = hit.pct;

        if (st.retryPct == hit.pct && st.retryGen == curGen) {
            st.reverted = true;
            st.revPct = hit.pct;
            st.revGen = curGen;
            st.probePct = 0;
            st.probeSeen = false;
            st.retryPct = 0;
            st.lastRes = "reverted";
            e.writeFile(FILE_STATE, st.format());
            emitEvt(e, hit.wPx, hit.hPx, reqPct, hit.pct, splitOn, "reverted", why);
            e.log("cp-scale: auto-reverted pct=" + hit.pct + " -> 100 after retry failed (w=" + hit.wPx + " h=" + hit.hPx
                    + " gen=" + curGen + " why=" + why + ")");
            syncConfigLocked(true);
        } else {
            st.probePct = hit.pct;
            st.probeGen = curGen;
            st.probeSeen = st.okPcts.contains(Integer.valueOf(hit.pct));
            st.retryPct = 0;
            st.lastRes = "probe_stock";
            e.writeFile(FILE_STATE, st.format());
            emitEvt(e, hit.wPx, hit.hPx, reqPct, hit.pct, splitOn, "probe_stock", why);
            e.log("cp-scale: pct=" + hit.pct + " ended before display -> next session probes stock 100 (seen=" + st.probeSeen
                    + " gen=" + curGen + " why=" + why + ")");
            syncConfigLocked(true);
        }
    }

    private static void syncConfigLocked(boolean force) {
        Env e = env;
        if (e == null) return;
        boolean killOff = "1".equals(e.getProp(PROP_OFF));
        int reqPct = normalizePct(e.getProp(PROP_PCT));
        int curGen = parseGen(e.getProp(PROP_GEN));
        State st = State.parse(e.readFile(FILE_STATE));
        int eff = effectivePct(killOff, reqPct, curGen, splitOn, st);
        String line = eff + " " + (splitOn ? "1" : "0") + "\n";
        if (eff == 100) {
            // Ensure no stale non-100 hit marker survives when running stock 100
            e.deleteFile(FILE_HIT);
        }
        // Audit R1 #3: compare against actual file contents (not an in-memory cache) so a concurrent
        // lp-settings.sh write with stale split=0 is immediately overwritten back to the live state.
        String cur = e.readFile(FILE_CFG);
        if (force || !line.equals(cur)) {
            e.writeFile(FILE_CFG, line);
        }
    }

    private static void emitEvt(Env e, int w, int h, int reqPct, int effPct, boolean split, String res) {
        emitEvt(e, w, h, reqPct, effPct, split, res, null);
    }

    private static void emitEvt(Env e, int w, int h, int reqPct, int effPct, boolean split, String res, String why) {
        String whyPart = (why != null && why.length() > 0) ? (" why=" + why) : "";
        e.log("EVT cp-scale w=" + w + " h=" + h + " pct=" + reqPct + " eff=" + effPct
                + " split=" + (split ? 1 : 0) + " res=" + res + whyPart
                + " seq=" + SEQ.incrementAndGet() + " pid=" + e.pid());
    }

    /** Package-private reset for unit tests. */
    static void resetForTest() {
        synchronized (LOCK) {
            bootChecked = false;
            splitOn = false;
            displayStarted = false;
            sessionEnded = false;
            lastScreenW = 0;
            lastScreenH = 0;
        }
    }
}
