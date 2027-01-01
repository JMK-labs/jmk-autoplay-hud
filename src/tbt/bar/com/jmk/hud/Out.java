package com.jmk.hud;

import android.util.Log;

import com.hkmc.cluster.NavigationCluster;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */

































public final class Out {
    private static final String TAG = "JMKHUD";

    static final int HUD_CHARS = 39;

    static final int TOL_M = 150;
    static final int TOL_PCT = 50;

    static final int ALIVE_N = 3;


    static final int PASS_NEAR = 50;

    static final long PASS_GAP_MS = 5000L;
    static final String P_PASS_OFF = "persist.gen5w.hud.rulec.off";

    static final String P_RULEC_CFG = "persist.gen5w.hud.rulec.cfg";

    static final String P_TURN_CFG = "persist.gen5w.hud.turn.cfg";
    static final long FCLR_WINDOW_MS = 5000L;
    static final int SUM_EVERY = 500;
    static final int LOGS_MAX = 200, REJ_LOGS_MAX = 60;
    static final long LOG_WINDOW_MS = 300000L;

    static final int[][] TWINS = { { 3, 112 } };


    static StringBuilder sink;

    private Out() { }


    static final class Track {
        int key = Integer.MIN_VALUE, m = -1, hits;

        int waitHits;
        long t;

        long mt;

        double trav;

        boolean pass;
        int firstSeq, lastSeq, prevSeq;

        boolean prov() { return pass && hits == 1; }

        boolean valid() { return m >= 0; }
    }


    private static final Track[] TR = { new Track(), new Track(), new Track() };
    private static int acc = -1, seqC;

    private static int verdict = -1;

    private static int curKey = Integer.MIN_VALUE;




    static final String P_PAIR_OFF = "persist.gen5w.hud.aapair.off";
    private static volatile boolean pairRead, pairOff;

    private static final TurnWait WAIT = new TurnWait();

    private static boolean turnMsg;

    private static boolean asked;

    private static boolean limitNow, limitVoid;

    private static boolean noDist;
    private static AaLimit limit;
    private static int waitCounted;

    private static final int EV_DEPART = 1;
    static int nWait;

    static boolean pairOff() {
        if (!pairRead) {
            pairOff = "1".equals(prop(P_PAIR_OFF));
            pairRead = true;
        }
        return pairOff;
    }






    static synchronized boolean aaOwn(int event, int side, int meters) {
        if (pairOff()) return true;
        asked = true;
        return ask(event * 16 + side, meters);
    }

    private static boolean ask(int key, int meters) {
        curKey = key;
        if (limitNow && WAIT.waiting() == 0) limitVoid = true;
        return WAIT.update(key, turnMsg ? (aaPendingId == null ? "" : aaPendingId) : null, meters, limitNow);
    }


    private static boolean limitFor(Object mgr) {
        int w = WAIT.waiting();
        if (limit != null && limit.wait == w) return true;
        if (limit != null) limit.off();
        limit = w != 0 ? AaLimit.begin(mgr, w) : null;
        return w == 0 || limit != null;
    }


    private static java.lang.ref.WeakReference<Object> mgrRef;





    public static boolean aaKeep(Object mgr) {
        boolean off = false;
        try {
            off = !pairOff() && PhoneGate.offNoClear();
        } catch (Throwable x) {

        }
        try {
            boolean alone = false;
            int key;
            synchronized (Out.class) {
                if (mgr != null && (mgrRef == null || mgrRef.get() != mgr)) mgrRef = new java.lang.ref.WeakReference<Object>(mgr);
                noDist = false;
                boolean was = asked;
                if (pairOff()) {
                    turnMsg = asked = false;
                    return true;
                }
                if (!was && mgr != null) {
                    key = intField(mgr, "mEvent") * 16 + intField(mgr, "mTurnSide");
                    java.lang.reflect.Field f = mgr.getClass().getDeclaredField("mChangedDistance");
                    f.setAccessible(true);
                    if (key >> 4 != EV_DEPART) ask(key, Math.round(Math.max(-1f, f.getFloat(mgr))));
                    else {
                        curKey = key;
                        if (limitNow) limitVoid = true;
                        WAIT.without();
                    }
                }
                turnMsg = asked = false;
                if (limitVoid) {
                    limitVoid = false;
                    WAIT.end();
                    limitFor(mgr);
                    verdict = 0;
                    return false;
                }
                if (curKey >> 4 != EV_DEPART) {
                    int st = WAIT.settle(verdict != 0);
                    if (st == TurnWait.WAIT && (limitNow || !limitFor(mgr))) {
                        st = WAIT.cannot();
                        if (st == TurnWait.GO) force(curKey);
                    }
                    if (st == TurnWait.WAIT) {
                        if (WAIT.waiting() != waitCounted) nWait++;
                        waitCounted = WAIT.waiting();
                        verdict = 0;
                    } else if (st == TurnWait.ALONE) {
                        noDist = alone = true;
                        verdict = -1;
                        clear();
                        acc = -1;
                    }
                }
                limitFor(mgr);
                key = curKey;
            }
            if (alone) {
                Near.aaAlone(key >> 4, key & 15);
                java.lang.reflect.Field f = mgr.getClass().getDeclaredField("mChangedDistance");
                f.setAccessible(true);
                f.setFloat(mgr, -1f);
            }
            synchronized (Out.class) { return verdict != 0 && !off; }
        } catch (Throwable x) {
            return true;
        }
    }


    static synchronized boolean aaWaiting() { return WAIT.waiting() != 0; }


    static synchronized int aaWaitNo() { return WAIT.waiting(); }

    private static int intField(Object o, String name) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(o);
    }





    private static final class AaLimit implements Runnable {
        final int wait;
        private final Object mgr, handler;

        private AaLimit(Object mgr, Object handler, int wait) {
            this.mgr = mgr;
            this.handler = handler;
            this.wait = wait;
        }

        static AaLimit begin(Object mgr, int wait) {
            try {
                java.lang.reflect.Field f = mgr.getClass().getDeclaredField("mClusterHandler");
                f.setAccessible(true);
                Object h = f.get(mgr);
                AaLimit l = new AaLimit(mgr, h, wait);
                return Boolean.TRUE.equals(h.getClass().getMethod("postDelayed", Runnable.class, long.class).invoke(h, l, TurnWait.LIMIT_MS)) ? l : null;
            } catch (Throwable x) {
                return null;
            }
        }

        void off() {
            try {
                handler.getClass().getMethod("removeCallbacks", Runnable.class).invoke(handler, this);
            } catch (Throwable x) {

            }
        }

        public void run() {
            synchronized (Out.class) {
                if (WAIT.waiting() != wait) return;
                limitNow = true;
            }
            try {
                Object m = handler.getClass().getMethod("obtainMessage", int.class, int.class, int.class).invoke(handler, 3, intField(mgr, "mEvent"), 0);
                handler.getClass().getMethod("dispatchMessage", m.getClass()).invoke(handler, m);
            } catch (Throwable x) {

            } finally {
                synchronized (Out.class) { limitNow = limitVoid = false; }
            }
        }
    }





    public static synchronized float aaDist(float d) { return noDist ? -1f : d; }

    public static synchronized int aaDistErr(int e) { return noDist ? -2 : e; }

    public static synchronized int aaDistBar(int b) { return noDist ? 0xfe : b; }
    private static boolean noSpeedLogged;
    static int nRej, nLate, nPass, nBack, nFclr;

    private static int cfgTolM = TOL_M, cfgTolPct = TOL_PCT, cfgAliveN = ALIVE_N, cfgPassNear = PASS_NEAR;
    private static long cfgPassGapMs = PASS_GAP_MS;

    private static int fclrKey = Integer.MIN_VALUE;
    private static long fclrAt = -1L;

    private static boolean passRead, passOff, cfgRead;

    static int clampInt(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }


    static void applyRuleCCfg(String raw) {
        cfgRead = true;
        cfgTolM = TOL_M; cfgTolPct = TOL_PCT; cfgAliveN = ALIVE_N; cfgPassNear = PASS_NEAR; cfgPassGapMs = PASS_GAP_MS;
        if (raw == null || raw.length() == 0 || raw.length() > 64) return;
        String[] p = raw.trim().split(";");
        if (p.length != 5) return;
        try {
            int tm = Integer.parseInt(p[0].trim());
            int tp = Integer.parseInt(p[1].trim());
            int an = Integer.parseInt(p[2].trim());
            int pn = Integer.parseInt(p[3].trim());
            int pg = Integer.parseInt(p[4].trim());
            cfgTolM = clampInt(tm, 30, 500);
            cfgTolPct = clampInt(tp, 10, 200);
            cfgAliveN = clampInt(an, 1, 10);
            cfgPassNear = clampInt(pn, 10, 200);
            cfgPassGapMs = clampInt(pg, 1000, 15000);
        } catch (NumberFormatException ignored) {
            cfgTolM = TOL_M; cfgTolPct = TOL_PCT; cfgAliveN = ALIVE_N; cfgPassNear = PASS_NEAR; cfgPassGapMs = PASS_GAP_MS;
        }
    }


    static int parseNostepNear(String raw) {
        if (raw == null || raw.length() == 0 || raw.length() > 64) return Release.NOSTEP_NEAR;
        String[] p = raw.trim().split(";");
        if (p.length != 6) return Release.NOSTEP_NEAR;
        try {
            int v = Integer.parseInt(p[5].trim());
            return clampInt(v, 10, 200);
        } catch (NumberFormatException ignored) {
            return Release.NOSTEP_NEAR;
        }
    }


    static synchronized void noteNostepClear() {
        fclrKey = (acc >= 0 && TR[acc].valid()) ? TR[acc].key : Integer.MIN_VALUE;
        fclrAt = fclrKey != Integer.MIN_VALUE ? Trig.now() : -1L;
    }


    static long[] fit(Track tr, int m, long t, double v) {
        long dt = Math.max(0L, t - tr.t);
        double trav = v * dt / 1000.0;
        long exp = Math.round(tr.m - trav);
        long dev = Math.abs(m - exp);
        long tol = Math.round(cfgTolM + trav * cfgTolPct / 100.0);
        return new long[] { exp, dev, tol };
    }


    static long passProj(Track tr, long t, double v) {
        return Math.round(tr.m - tr.trav - v * Math.min(cfgPassGapMs, Math.max(0L, t - tr.t)) / 1000.0);
    }

    private static void take(Track tr, int key, int m, long t, double v) {
        if (tr.key != key || !tr.valid()) { tr.hits = 0; tr.waitHits = 0; tr.firstSeq = seqC; tr.lastSeq = seqC; }
        if (tr.key != key || !tr.valid() || tr.m != m) { tr.mt = t; tr.trav = 0; }
        else tr.trav += v * Math.min(cfgPassGapMs, Math.max(0L, t - tr.t)) / 1000.0;
        tr.key = key;
        tr.m = m;
        tr.t = t;
        tr.hits++;
        tr.prevSeq = tr.lastSeq;
        tr.lastSeq = seqC;
    }

    private static void clear() {
        for (int i = 0; i < TR.length; i++) TR[i] = new Track();
    }





    public static synchronized boolean aaDecide(int event, int side, int meters, long t) {
        try {
            curKey = event * 16 + side;
            boolean ok = decide(curKey, meters, t, Trig.env.kmh());
            verdict = ok ? 1 : 0;
            return ok;
        } catch (Throwable x) {
            Trig.err("out-c", x);
            verdict = 1;
            return true;
        }
    }









    static synchronized boolean decide(int key, int m, long t, int kmh) {
        seqC++;
        ensureCfg();
        if (kmh < 0) {
            if (!noSpeedLogged) { noSpeedLogged = true; log("Out: no speed reading, rule C off for now"); }
            clear();
            acc = 0;
            take(TR[0], key, m, t, 0);
            return true;
        }
        if (noSpeedLogged) { noSpeedLogged = false; log("Out: speed reading back, rule C on"); }
        double v = kmh / 3.6;
        if (acc < 0 || !TR[acc].valid()) {
            clear();
            acc = 0;
            take(TR[0], key, m, t, 0);
            return true;
        }
        Track a = TR[acc];
        int best = -1;
        long bestDev = Long.MAX_VALUE;
        long[] bestFit = null;
        for (int i = 0; i < TR.length; i++) {
            Track tr = TR[i];
            if (!tr.valid() || tr.key != key) continue;
            long[] f = fit(tr, m, t, v);
            if (f[1] <= f[2] && (f[1] < bestDev || (f[1] == bestDev && i == acc))) { best = i; bestDev = f[1]; bestFit = f; }
        }
        if (best == acc) {
            if (fclrAt >= 0) {
                long fdt = Trig.now() - fclrAt;
                if (key == fclrKey && fdt >= 0 && fdt <= FCLR_WINDOW_MS && m <= a.m) nFclr++;
                fclrAt = -1L;
                fclrKey = Integer.MIN_VALUE;
            }
            take(a, key, m, t, v);
            a.waitHits = 0;
            return true;
        }
        if (fclrAt >= 0 && (key != fclrKey || Trig.now() - fclrAt > FCLR_WINDOW_MS)) {
            fclrAt = -1L;
            fclrKey = Integer.MIN_VALUE;
        }
        if (best >= 0) {
            Track o = TR[best];
            take(o, key, m, t, v);
            o.waitHits++;
            long[] now = fit(a, a.m, t, v);
            boolean pOn = !passOff();

            boolean coming = a.lastSeq > o.firstSeq && a.lastSeq >= seqC - cfgAliveN && now[0] > 0 && !(pOn && (a.prov() || passProj(a, t, v) <= 0));
            boolean both = o.lastSeq - o.prevSeq <= cfgAliveN;

            boolean oPassed = pOn && passProj(o, t, v) <= 0;


            boolean twice = !pairOff() && o.prevSeq > a.lastSeq;
            if (o.hits >= 2 && (twice || (!oPassed && (!coming || (both && m < now[0]))))) {
                boolean back = pOn && a.prov();
                if (back) {


                    if (bpName != null) { carry = bpName; carryId = bpId; carryRaw = bpRaw; carryText = bpText; carryKey = key; }
                    acc = best;
                    o.waitHits = 0;
                    nBack++;
                    rej("back", m, bestFit, kmh, 0);
                    return true;
                }
                int late = Math.max(0, o.waitHits - 1);
                nLate += late;
                acc = best;
                o.waitHits = 0;
                rej("late", m, bestFit, kmh, late);
                return true;
            }
            nRej++;
            rej("reject", m, bestFit, kmh, o.waitHits);
            return false;
        }

        int slot = -1;
        for (int i = 0; i < TR.length; i++) if (i != acc && (slot < 0 || !TR[i].valid() || (TR[slot].valid() && TR[i].lastSeq < TR[slot].lastSeq))) slot = i;
        Track n = new Track();
        TR[slot] = n;
        take(n, key, m, t, v);



        long proj = passProj(a, t, v);
        boolean burstNear = t - a.t >= 0 && t - a.t < 200L && a.m > 15 && proj > 0 && !a.prov();
        if (!passOff() && !burstNear && (a.m <= cfgPassNear || proj <= 0 || a.prov())) {
            n.pass = true;
            if (!a.prov()) { bpName = sentName; bpId = sentId; bpRaw = sentRaw; bpText = sentText; }
            acc = slot;
            n.waitHits = 0;
            nPass++;
            rej("pass", m, new long[] { proj, a.m, 0 }, kmh, 1);
            return true;
        }


        if (!pairOff() && (a.key != key || otherName(key))) {
            acc = slot;
            n.waitHits = 0;
            rej("pair", m, null, kmh, 1);
            return true;
        }
        n.waitHits = 1;
        nRej++;
        rej("reject", m, a.key == key ? fit(a, m, t, v) : null, kmh, 1);
        return false;
    }


    private static void force(int key) {
        for (int i = 0; i < TR.length; i++) {
            if (!TR[i].valid() || TR[i].key != key || TR[i].lastSeq != seqC) continue;
            acc = i;
            TR[i].waitHits = 0;
            verdict = 1;
        }
    }


    private static boolean otherName(int key) {
        String n = aaPendingId != null ? aaPendingId : carryId != null && carryKey == key ? carryId : null;
        return n != null && !n.equals(sentId);
    }


    public static boolean aaGo() {
        String n, nid, raw, text;
        int k;
        boolean keep;
        synchronized (Out.class) {
            keep = !pairOff();
            n = aaPending != null ? aaPending : carryKey == curKey ? carry : null;
            nid = aaPending != null ? aaPendingId : carryKey == curKey ? carryId : null;
            raw = aaPending != null ? pendRaw : carryRaw;
            text = aaPending != null ? pendText : carryText;
            k = curKey;
        }
        boolean phoneOff = PhoneGate.off();
        boolean go = aaGo(phoneOff);
        synchronized (Out.class) {
            if (phoneOff && keep && n != null && carry == null) { carry = n; carryId = nid; carryRaw = raw; carryText = text; carryKey = k; }
        }
        return go;
    }


    static synchronized boolean aaGo(boolean phoneOff) {
        int v = verdict;
        verdict = -1;
        if (v == 0 || phoneOff) {


            if (aaPending != null) { carry = aaPending; carryId = aaPendingId; carryRaw = pendRaw; carryText = pendText; carryKey = curKey; }
            aaPending = null;
            aaPendingId = null;
            dropped = true;
            EffectCheck.aaDrop();
            return false;
        }
        dropped = false;
        return true;
    }


    public static synchronized void aaReset() {
        synchronized (STEP_LOCK) {
            stepRead = false; lfRead = false; lastEv = -1; lastSide = -1; lastEvAt = -1L;
            mainStep0 = -1; mainStepOrig = -1; mainStepAt = -1L;
            nmSince = -1L; nmStep = -1; lastRealStepAt = -1L; lastAskAt = -1L;
        }
        clear();
        acc = -1;
        verdict = -1;
        passRead = false;
        pairRead = false;
        arrRead = false;
        turnMsg = false;
        asked = false;
        noDist = false;
        WAIT.end();
        if (limit != null) limit.off();
        limit = null;
        cfgRead = false;
        cfgTolM = TOL_M; cfgTolPct = TOL_PCT; cfgAliveN = ALIVE_N; cfgPassNear = PASS_NEAR; cfgPassGapMs = PASS_GAP_MS;
        fclrKey = Integer.MIN_VALUE; fclrAt = -1L;
        aaPending = null;
        aaPendingId = null;
        carry = null;
        carryId = null;
        pendRaw = null;
        pendText = null;
        pendId = null;
        sentName = null; sentId = null; sentRaw = null; sentText = null; bpName = null; bpId = null; bpRaw = null; bpText = null;
    }

    private static long rejWindow;
    private static int rejLogs;

    private static void rej(String res, int m, long[] f, int kmh, int n) {
        long now = Trig.now();
        if (now - rejWindow >= LOG_WINDOW_MS) { rejWindow = now; rejLogs = 0; }
        if (rejLogs >= REJ_LOGS_MAX) return;
        rejLogs++;
        if ("pass".equals(res)) { line("EVT out-c res=pass m=" + m + " exp=" + f[0] + " last=" + f[1] + " kmh=" + kmh + " n=" + n); return; }
        line("EVT out-c res=" + res + " m=" + m + (f != null ? " exp=" + f[0] + " dev=" + f[1] + " tol=" + f[2] : "") + " kmh=" + kmh + " n=" + n);
    }


    private static void ensureCfg() {
        if (!cfgRead) {
            cfgRead = true;
            applyRuleCCfg(prop(P_RULEC_CFG));
        }
    }


    private static boolean passOff() {
        ensureCfg();
        if (!passRead) {
            passRead = true;
            passOff = "1".equals(prop(P_PASS_OFF));
        }
        return passOff;
    }


    private static String aaPending, aaPendingId, pendRaw, pendText, pendId;

    private static String carry, carryId, carryRaw, carryText;
    private static int carryKey;

    private static boolean dropped;

    private static String sentName, sentId, sentRaw, sentText, bpName, bpId, bpRaw, bpText;


    public static synchronized void aaName(String text) {
        aaPending = text;
        aaPendingId = (pendId != null && text != null && text.equals(pendText)) ? pendId : text;
        turnMsg = true;
    }


    static final String P_ARR_OFF = "persist.gen5w.hud.aaarr.off";
    private static volatile boolean arrRead, arrOff;






    private static void arrival() {
        int ev, sd;
        String sent;
        synchronized (Out.class) {
            ev = curKey >> 4;
            sd = curKey & 15;
            if (dropped || aaPending != null || (ev != 19 && ev != 0) || (carry != null && carryKey == curKey)) return;
            if (!arrRead) {
                arrOff = "1".equals(prop(P_ARR_OFF));
                arrRead = true;
            }
            if (arrOff) return;
            sent = sentName;
        }
        String road;
        try {
            Object m;
            synchronized (Out.class) { m = mgrRef == null ? null : mgrRef.get(); }
            if (m == null) return;
            java.lang.reflect.Field f = m.getClass().getDeclaredField("mRoad");
            f.setAccessible(true);
            Object v = f.get(m);
            road = v == null ? "" : String.valueOf(v);
        } catch (Throwable x) {
            return;
        }
        String text = Word.aa(ev, sd, road);
        if (text == null || text.equals(sent)) return;
        synchronized (Out.class) { aaPending = text; aaPendingId = (pendId != null && text.equals(pendText)) ? pendId : text; }
    }


    public static void aaNameSend(Object cluster) {
        try {
            arrival();
        } catch (Throwable x) {
            Trig.err("out-arrive", x);
        }
        String s;
        boolean off;
        synchronized (Out.class) {
            s = aaPending;
            if (dropped) return;
            off = noDist;
            String sid = aaPendingId, raw = pendRaw, txt = pendText;
            aaPending = null;
            aaPendingId = null;
            if (s == null && carry != null && carryKey == curKey) { s = carry; sid = carryId; raw = carryRaw; txt = carryText; }
            carry = null;
            carryId = null;
            if (s != null) { clRaw = raw; clText = txt; sentName = s; sentId = sid; sentRaw = raw; sentText = txt; }
        }
        if (off && cluster instanceof NavigationCluster) {
            try {
                ((NavigationCluster) cluster).updateTBTSubInfo2C(0, 0, 0, 0, 0, 0, 0, 0, 0);
            } catch (Throwable x) {
                Trig.err("out-nodist", x);
            }
        }
        if (s == null || !(cluster instanceof NavigationCluster)) return;
        try {
            NavigationCluster.CrossroadName c = new NavigationCluster.CrossroadName();
            TextLog.cross(s);
            c.name = s;
            ((NavigationCluster) cluster).updateTPCrossroadName(c);
        } catch (Throwable x) {
            Trig.err("out-name", x);
        }
    }


    private static String clRaw, clText, hudLast;


    static synchronized String clTextAa(String raw, String text) {
        return clTextAa(raw, text, text);
    }


    static synchronized String clTextAa(String raw, String text, String id) {
        pendRaw = raw;
        pendText = text;
        pendId = id;
        return text;
    }


    static synchronized String clText(String raw, String text) {
        clRaw = raw;
        clText = text;
        return text;
    }


    static synchronized String cpNameKept(String name) {
        return clText != null ? clText : name;
    }


    public static synchronized String hudText(String raw) {
        try {
            if (raw != null && raw.equals(clRaw) && clText != null && clText.length() <= HUD_CHARS) return clText;
            return raw;
        } catch (Throwable x) {
            return raw;
        }
    }






    public static int hudPic(Object cluster, int far, int lastType) {
        try {
            if (far >= 64) return far;
            for (int[] tw : TWINS) if (tw[0] == far) { note("twin"); return tw[1]; }
            boolean wrote = false;
            if (lastType != -1 && cluster instanceof NavigationCluster) {
                byte[] list = new byte[2];
                list[0] = (byte) 0xf2;
                ((NavigationCluster) cluster).updateTPTurnListNew(list);
                ((NavigationCluster) cluster).updateTPTurnListNew(list);
                wrote = true;
            }
            HudList.blanked(wrote);
            note("blank");
            synchronized (Out.class) { hudLast = null; }
            return -1;
        } catch (Throwable x) {
            Trig.err("out-pic", x);
            return far >= 64 ? far : -1;
        }
    }


    static int twin(int far) {
        for (int[] tw : TWINS) if (tw[0] == far) return tw[1];
        return 0;
    }


    public static void hudSame() {
        note("same");
    }


    public static void hudSent(String text) {
        synchronized (Out.class) {
            hudLast = text;
            if (!"twin".equals(hudState)) hudState = "sent";
        }
        HudList.sent();
    }

    private static synchronized void note(String s) {
        hudState = s;
    }


    private static String fProj;
    private static int fIdx = -1, fFar, fNear, fM = -1;
    private static boolean fMSet;
    private static float fDir;
    private static String hudState = "none";
    private static boolean open;
    private static String lastKey = "";
    private static long logWindow;
    private static int logs;
    private static String dumpLast = "";

    private static final int[][] CNT = new int[2][5];


    static synchronized void metres(int m) {
        fM = m;
        fMSet = true;
    }


    static synchronized void cl(String proj, int idx, int far, int display, float dir) {
        try {
            fProj = proj;
            fIdx = idx;
            fFar = far;
            fNear = display;
            fDir = dir;
            hudState = "none";
            open = true;
            boolean hm = fMSet;
            int cm = fM;
            fMSet = false;
            EffectCheck.out(proj, far, display, hm, cm);
        } catch (Throwable x) {

        }
    }


    public static void close() {
        try {
            String l = null, dump = null;
            synchronized (Out.class) {
                if (!open) return;
                open = false;
                int p = "aa".equals(fProj) ? 0 : 1;
                boolean pic = fNear > 0 && fNear != 8;
                StringBuilder mis = new StringBuilder();
                if (dirMiss(fFar, fNear, fDir)) { CNT[p][1]++; mis.append("dir"); }
                if (pic && "none".equals(hudState)) { CNT[p][2]++; mis.append(mis.length() > 0 ? "," : "").append("hudpic"); }
                boolean hudHas = "sent".equals(hudState) || "same".equals(hudState) || "twin".equals(hudState);
                String shown = hudLast == null ? null : hudLast.length() > HUD_CHARS ? hudLast.substring(0, HUD_CHARS) : hudLast;
                if (hudHas && clText != null && shown != null && !shown.equals(clText)) { CNT[p][3]++; mis.append(mis.length() > 0 ? "," : "").append("text"); }
                CNT[p][0]++;
                String near = fNear < 64 && fNear != fFar && fNear > 0 ? fNear + "@" + num(fDir) : "none";
                String hudClass = "sent".equals(hudState) || "same".equals(hudState) ? "pic" : hudState;
                String key = fProj + fIdx + "|" + fFar + "|" + near + "|" + sum(clText) + "|" + sum(shown) + "|" + hudClass + "|" + mis;
                if (!key.equals(lastKey) || mis.length() > 0) {
                    lastKey = key;
                    l = "EVT out proj=" + fProj + " idx=" + (fIdx >= 0 ? String.valueOf(fIdx) : "-") + " far=" + fFar + " near=" + near + " m=" + fM + " txt=" + lenSum(clText)
                            + " hudtxt=" + lenSum(shown) + " cl=sent hud=" + hudState + " mis=" + (mis.length() > 0 ? mis.toString() : "-");
                }
                String d = "proj=" + fProj + " cl=" + clText + " hud=" + shown;
                if (!d.equals(dumpLast)) { dumpLast = d; dump = d; }
                if (CNT[p][0] >= SUM_EVERY) sum(p);
            }
            if (l != null) capped(l);
            if (dump != null && dumpOn()) {
                if (sink != null) sink.append("JMKTXT out ").append(dump).append('\n'); else Log.i("JMKTXT", "out " + dump + " hudbytes=" + (dumpHud() * 2));
            }
        } catch (Throwable x) {
            Trig.err("out-close", x);
        }
    }

    private static synchronized int dumpHud() {
        return hudLast == null ? 0 : Math.min(hudLast.length(), HUD_CHARS);
    }

    private static boolean dumpOn() {
        try {
            return "1".equals(String.valueOf(Trig.env.prop("persist.gen5w.hud.textdump")).trim());
        } catch (Throwable x) {
            return false;
        }
    }





    public static void end(String proj, String why, String cl, String hud, boolean live) {
        try {
            String l = null;
            synchronized (Out.class) {
                int p = "aa".equals(proj) ? 0 : 1;
                if (live) {
                    boolean miss = "kept".equals(cl) ? "blank".equals(hud) : "cleared".equals(cl) && !"blank".equals(hud);
                    if (miss) CNT[p][4]++;
                    l = "EVT out-end proj=" + proj + " why=" + plain(why) + " cl=" + cl + " hud=" + hud;
                }
                open = false;
                clRaw = null;
                clText = null;
                hudLast = null;
                lastKey = "";
                dumpLast = "";
                if ("aa".equals(proj)) aaReset();
                sum(p);
            }
            if (l != null) line(l);
            EffectCheck.end(proj);
            if ("aa".equals(proj)) aaStepEnd();
        } catch (Throwable x) {
            Trig.err("out-end", x);
        }
    }

    private static void sum(int p) {
        int[] c = CNT[p];
        if (c[0] == 0 && c[4] == 0 && (p == 1 || (nRej == 0 && nLate == 0 && nPass == 0 && nBack == 0 && nFclr == 0))) return;
        String s = "EVT out-sum proj=" + (p == 0 ? "aa" : "cp") + " frames=" + c[0] + " dir=" + c[1] + " hudpic=" + c[2] + " text=" + c[3] + " end=" + c[4]
                + (p == 0 ? " rej=" + nRej + " late=" + nLate + " pass=" + nPass + " back=" + nBack + " fclr=" + nFclr + " wait=" + nWait : " rej=0 late=0 pass=0 back=0 fclr=0");
        for (int i = 0; i < c.length; i++) c[i] = 0;
        if (p == 0) { nRej = 0; nLate = 0; nPass = 0; nBack = 0; nFclr = 0; nWait = 0; }
        line(s);
    }


    static final int LEFT = 1, RIGHT = 2, OTHER = 0;


    static int farClass(int far) {
        switch (far) {
            case 66: case 67: case 68: case 161: case 164: case 173: case 81: case 84: case 87: case 90: case 99: return RIGHT;
            case 69: case 70: case 71: case 162: case 165: case 174: case 82: case 85: case 88: case 91: case 105: return LEFT;
            default: return OTHER;
        }
    }


    static int nearClass(int display, float dir) {
        switch (display) {
            case 17: return RIGHT;
            case 18: return LEFT;

            case 43: case 44: case 45: case 46:
            case 13: case 25: case 33: {
                float a = ((dir % 360f) + 360f) % 360f;
                if (a > 5f && a < 175f) return RIGHT;
                if (a > 185f && a < 355f) return LEFT;
                return OTHER;
            }
            default: return OTHER;
        }
    }


    static boolean dirMiss(int far, int display, float dir) {
        if (display <= 0 || display >= 64 || display == far) return false;
        int a = farClass(far), b = nearClass(display, dir);
        return a != OTHER && b != OTHER && a != b;
    }


    static String lenSum(String s) {
        return s == null ? "-" : s.length() + "/" + sum(s);
    }

    static int sum(String s) {
        if (s == null) return -1;
        int h = 0;
        for (int i = 0; i < s.length(); i++) h = (h + s.charAt(i)) & 0xffff;
        return h;
    }

    private static String num(float f) {
        return f == (int) f ? String.valueOf((int) f) : String.valueOf(f);
    }

    private static String plain(String s) {
        return s != null && s.matches("[a-z0-9-]{1,24}") ? s : "other";
    }

    private static void capped(String s) {
        long now = Trig.now();
        synchronized (Out.class) {
            if (now - logWindow >= LOG_WINDOW_MS) { logWindow = now; logs = 0; }
            if (logs >= LOGS_MAX) return;
            logs++;
        }
        line(s);
    }

    private static void line(String s) {
        log(s + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
    }

    private static void log(String s) {
        try {
            if (sink != null) sink.append(s).append('\n'); else Log.i(TAG, s);
        } catch (Throwable x) {

        }
    }







    static final String P_STEP_OFF = "persist.gen5w.hud.aastep.off", P_STEP_N36 = "persist.gen5w.hud.aastep.n36";
    static final int STEP_LOGS_MAX = 100, STEP_SUM_EVERY = 500, FP_AFTER = 20, FP_GAPS = 64;

    static final long STEP_FRESH_MS = 2000L;

    static final long MAIN_STEP_FRESH_MS = 15000L;

    static final long EV_FRESH_MS = 10000L;
    private static final Object STEP_LOCK = new Object();
    private static boolean stepRead, stepOff, stepN36, blankOff;



    private static long nmSince = -1L;

    private static int nmStep = -1;
    private static long lastRealStepAt = -1L;
    static final long T2_BLIP_WINDOW_MS = 10000L;
    static final long T2_BLIP_BLANK_MS = 3500L;
    static final String P_BLANK_OFF = "persist.gen5w.hud.aablank.off", P_BLANK_MS = "persist.gen5w.hud.aablank.ms";

    static final long BLANK_MS_DEFAULT = 1000L, BLANK_MS_MAX = 10000L;
    private static long blankMs = BLANK_MS_DEFAULT;
    private static int nostepNear = Release.NOSTEP_NEAR;
    private static String stepKey = "";
    private static int lastOrig = -1, lastP = -1, lastEv = -1, lastSide = -1;

    private static int mainStep0 = -1, mainStepOrig = -1;
    private static long mainStepAt = -1L;
    private static long lastEvAt = -1L, seenAt = -1L;
    private static int seenKey = Integer.MIN_VALUE, seenA, seenB;

    static final long REPLAY_MS = 100L;






    static final String P_LFRPL_OFF = "persist.gen5w.hud.lfrpl.off";
    private static boolean lfRead, lfOff, lfTried;
    private static java.lang.reflect.Field lfReplay;


    static boolean leafiaReplay() {
        try {
            if (!lfRead) {
                lfRead = true;
                lfOff = "1".equals(prop(P_LFRPL_OFF));
            }
            if (lfOff) return false;
            if (!lfTried) {
                lfTried = true;
                java.lang.reflect.Field f = Class.forName("com.leafia.kr.LeafiaTurn", false, Out.class.getClassLoader()).getDeclaredField("REPLAY");
                f.setAccessible(true);
                lfReplay = f;
            }
            if (lfReplay == null) return false;
            Object tl = lfReplay.get(null);
            return tl instanceof ThreadLocal && Boolean.TRUE.equals(((ThreadLocal<?>) tl).get());
        } catch (Throwable x) {
            return false;
        }
    }
    private static long lastAskAt = -1L, stepWindow;
    private static int stepLogs;

    private static int sE2, sE14, sTurn, sD, sOpened, sHeld, sN;
    private static final int[] GAPD = new int[FP_GAPS];
    private static int nGapd, lastCur = -1;

    private static int fpN, fpU2, fpU3, fpUo, nGap, gapKey = Integer.MIN_VALUE;
    private static final int[] GAP = new int[FP_GAPS];
    private static long gapAt = -1L;
    private static boolean fpDone, fpNew;


    static int nativeEvent(int type) {
        return type == 2 ? 2 : type == 1 || type == 36 ? 14 : -1;
    }


    private static final int[] STEP_EVENT = {
        0, 14, 2, 3, 3, 3, 3, 4, 4, 5, 5, 6, 6, 3, 3, 7, 7, 7, 7, 7, 7, 3, 3, 8, 8, 9, 9, 10, 10, 10,
        13, 13, 13, 13, 13, 13, 14, 16, 16, 19, 19, 19, 19, 13, 13, 13, 13, 16, 16, 16, 16
    };
    private static final int[] STEP_SIDE = {
        3, 3, 3, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 3,
        3, 2, 2, 2, 1, 1, 3, 3, 3, 3, 3, 1, 2, 3, 2, 3, 2, 3, 3, 3, 3
    };


    static boolean nativeMatchesStep(int stepType, int ev, int side) {
        if (stepType <= 0 || stepType >= STEP_EVENT.length || ev <= 0 || side < 1 || side > 3) return false;
        int wantEv = STEP_EVENT[stepType];
        boolean evOk = ev == wantEv
                || ((stepType == 13 || stepType == 14) && ev == 7)
                || ((stepType == 21 || stepType == 22) && ev == 8);
        if (!evOk) return false;
        int wantSide = STEP_SIDE[stepType];
        return wantSide == 3 || side == wantSide || side == 3;
    }






    static int aaPick(int orig, boolean fresh, int[] types, boolean off, boolean n36, int ev) {
        return aaPick(orig, fresh, types, off, n36, ev, 3);
    }


    static int aaPick(int orig, boolean fresh, int[] types, boolean off, boolean n36, int ev, int side) {
        int origStepType = (types != null && orig > 0 && orig < types.length) ? types[orig] : -1;
        return aaPick(orig, fresh, types, origStepType, off, n36, ev, side);
    }


    static int aaPick(int orig, boolean fresh, int[] types, int origStepType, boolean off, boolean n36, int ev, int side) {
        if (orig == 0) return 0;
        if (!fresh || types == null || types.length == 0 || off) return orig;
        int t = types[0];
        boolean step = t == 1 || t == 2 || (t == 36 && !n36);
        if (!step) return orig;
        if (ev >= 0 && ev == nativeEvent(t) && side >= 1 && side <= 3) return 0;
        if (t == 2 && orig > 0 && origStepType > 0 && !(origStepType == 36 && n36) && nativeMatchesStep(origStepType, ev, side)) return 0;
        return orig;
    }

    static String stepWhy(int orig, int p, boolean fresh, int[] types, boolean off, boolean n36) {
        return stepWhy(orig, p, fresh, types, off, n36, -1);
    }

    static String stepWhy(int orig, int p, boolean fresh, int[] types, boolean off, boolean n36, int ev) {
        if (orig == 0) return "orig";
        if (!fresh || types == null || types.length == 0) return "stale";
        if (p == orig) {
            if (off) return "off";
            int t = types[0];
            return t == 1 || t == 2 || (t == 36 && !n36) ? "nomatch" : "orig";
        }
        if (types[0] == 2 && ev >= 0 && ev != 2) return "t2n";
        return types[0] == 36 ? "t36" : "t12";
    }






    static boolean aaMainMatches(int step0, int stepOrig, int ev, int side, boolean off, boolean n36) {
        if (off || step0 <= 0 || ev <= 0 || side < 1 || side > 3) return false;
        if (step0 == 36 && n36) return false;
        if (nativeMatchesStep(step0, ev, side)) return true;
        return step0 == 2 && stepOrig > 0 && !(stepOrig == 36 && n36) && nativeMatchesStep(stepOrig, ev, side);
    }








    public static boolean aaIsCurrentMain(int ev, int side) {
        try {
            if ((ev < 7 || ev > 10) && !pairOff()) return false;
            synchronized (STEP_LOCK) {
                if (mainStep0 <= 0 || mainStepAt < 0 || Trig.now() - mainStepAt > MAIN_STEP_FRESH_MS) return false;
                return aaMainMatches(mainStep0, mainStepOrig, ev, side, stepOff, stepN36);
            }
        } catch (Throwable x) {
            return false;
        }
    }


    public static void aaStepClear() {
        try {
            synchronized (STEP_LOCK) {
                mainStep0 = -1;
                mainStepOrig = -1;
                mainStepAt = -1L;
            }
        } catch (Throwable ignored) {
        }
    }


    public static boolean aaIsCurrentMainSig(int sig) {
        if ((sig & 0xff000000) != 0x7e000000) return false;
        return aaIsCurrentMain((sig >> 8) & 0xff, sig & 0xff);
    }






    public static boolean aaTurnMatches(Object snap, int event, int side, boolean origMatch) {
        if (origMatch) return true;
        try {
            com.leafia.kr.LeafiaNav.Snapshot s = (com.leafia.kr.LeafiaNav.Snapshot) snap;
            if (s == null || !s.fresh) return false;
            java.util.List<?> l = s.steps;
            int n = l == null ? 0 : l.size();
            if (n < 1) return false;
            int t0 = ((com.leafia.kr.LeafiaNav.Step) l.get(0)).type();
            int orig;
            boolean off, n36;
            synchronized (STEP_LOCK) {
                off = stepOff;
                n36 = stepN36;
                orig = lastOrig;
            }
            if (off) return false;
            if (!(t0 == 36 && n36) && nativeMatchesStep(t0, event, side)) return true;
            if (t0 != 2 || n < 2 || orig <= 0 || orig >= n) return false;
            int tOrig = ((com.leafia.kr.LeafiaNav.Step) l.get(orig)).type();
            if (tOrig == 36 && n36) return false;
            return nativeMatchesStep(tOrig, event, side);
        } catch (Throwable x) {
            return false;
        }
    }


    public static int aaPrimary(Object snap, int orig) {
        try {
            com.leafia.kr.LeafiaNav.Snapshot s = (com.leafia.kr.LeafiaNav.Snapshot) snap;
            boolean fresh = s.fresh;
            java.util.List<?> l = s.steps;
            int n = l == null ? 0 : l.size();
            int[] types = new int[Math.min(n, 4)];
            for (int i = 0; i < types.length; i++) types[i] = ((com.leafia.kr.LeafiaNav.Step) l.get(i)).type();
            int origStepType = (fresh && n > 0 && types[0] == 2 && orig > 0 && orig < n)
                    ? ((com.leafia.kr.LeafiaNav.Step) l.get(orig)).type() : -1;
            int cur = s.currentDistance;
            String line = null;
            int p;
            synchronized (STEP_LOCK) {
                if (!stepRead) {
                    stepRead = true;
                    stepOff = "1".equals(prop(P_STEP_OFF));
                    stepN36 = "1".equals(prop(P_STEP_N36));
                    blankOff = "1".equals(prop(P_BLANK_OFF));
                    blankMs = blankWait(prop(P_BLANK_MS));
                    nostepNear = parseNostepNear(prop(P_TURN_CFG));
                }
                long nowStep = Trig.now();
                int ev = lastEv >= 0 && nowStep - lastEvAt <= EV_FRESH_MS ? lastEv : -1;
                p = aaPick(orig, fresh, types, origStepType, stepOff, stepN36, ev, lastSide);
                lastOrig = orig;
                lastP = p;
                long prevAsk = lastAskAt;
                lastAskAt = nowStep;
                lastCur = fresh && n > 0 ? cur : -1;
                if (fresh && n > 0) {
                    fpNew = true;
                    mainStep0 = types[0];
                    mainStepOrig = origStepType;
                    mainStepAt = nowStep;
                } else {
                    mainStep0 = -1;
                    mainStepOrig = -1;
                    mainStepAt = -1L;
                }
                StringBuilder t = new StringBuilder();
                for (int i = 0; i < types.length; i++) t.append(i == 0 ? "" : ",").append(Math.max(0, Math.min(99, types[i])));
                String why = stepWhy(orig, p, fresh, types, stepOff, stepN36, ev);
                long after = -1L;
                int activeType = orig == 0 ? types[0] : (p == 0 ? origStepType : -1);
                if (fresh && n > 0 && activeType > 0 && activeType != 1 && activeType != 2 && activeType != 36) lastRealStepAt = nowStep;
                boolean held = fresh && n > 0 && p != 0;
                if (held) {
                    if (nmSince < 0 || prevAsk < 0 || nowStep - prevAsk > STEP_FRESH_MS) nmSince = nowStep;
                    nmStep = types[0];
                } else {
                    if (nmSince >= 0) after = Math.max(0L, nowStep - nmSince);
                    nmSince = -1L;
                    nmStep = -1;
                }
                String k = t + "/" + orig + "/" + p + "/" + why;
                if (!k.equals(stepKey)) {
                    stepKey = k;
                    long now = Trig.now();
                    if (now - stepWindow >= LOG_WINDOW_MS) { stepWindow = now; stepLogs = 0; }
                    if (stepLogs < STEP_LOGS_MAX) {
                        stepLogs++;
                        line = "EVT aastep proj=aa n=" + n + " t=" + (t.length() > 0 ? t : "-") + " orig=" + orig + " p=" + p + " why=" + why + (after >= 0 ? " after=" + after : "");
                    }
                }
            }
            if (line != null) {
                try { line(line); } catch (Throwable x) {  }
            }
            return p;
        } catch (Throwable x) {
            return orig;
        }
    }


    public static void aaSeenTurn(int side, int event, int a, int b) {
        try {
            String l = null;
            synchronized (STEP_LOCK) {
                if (event < 0 || event >= 0x20) return;
                long now = Trig.now();
                int key = event * 16 + side;
                boolean replay = leafiaReplay() || key == seenKey && a == seenA && b == seenB && seenAt >= 0 && now - seenAt >= 0 && now - seenAt < REPLAY_MS;
                seenKey = key; seenA = a; seenB = b; seenAt = now;
                if (!replay) {
                    if (event == 2) sE2++; else if (event == 14) sE14++; else sTurn++;
                    gate();
                }
                lastEv = event;
                lastSide = side;
                lastEvAt = now;
                if (replay) return;
                if (key == gapKey && gapAt >= 0 && now - gapAt > 0 && now - gapAt < 60000L) GAP[nGap++ % FP_GAPS] = (int) (now - gapAt);
                gapKey = key;
                gapAt = now;
                l = stepTick();
            }
            if (l != null) line(l);
        } catch (Throwable x) {

        }
    }


    public static void aaSeenDist(int meters, int shownE3, int unit) {
        try {
            String l = null, f = null;
            synchronized (STEP_LOCK) {
                sD++;
                gate();
                if (lastEv >= 0) lastEvAt = Trig.now();
                if (lastCur >= 0 && Trig.now() - lastAskAt <= STEP_FRESH_MS && meters >= 0) GAPD[nGapd++ % FP_GAPS] = meters - lastCur;
                if (meters >= 1000 && meters <= 10000) {
                    fpN++;
                    if (unit == 2) fpU2++; else if (unit == 3) fpU3++; else fpUo++;
                }
                if (!fpDone && fpN >= FP_AFTER) { fpDone = true; f = fpLine(); }
                l = stepTick();
            }
            if (f != null) line(f);
            if (l != null) line(l);
            EffectCheck.aaIn(meters, unit);
        } catch (Throwable x) {

        }
    }


    static long aaHeldMs() {
        long s = aaHeldSince();
        return s < 0 ? -1L : Math.max(0L, Trig.now() - s);
    }



    static long aaHeldSince() {
        synchronized (STEP_LOCK) {
            if (nmSince < 0 || lastAskAt < 0 || Trig.now() - lastAskAt > STEP_FRESH_MS) return -1L;
            return nmSince;
        }
    }


    static long aaBlankMs() {
        synchronized (STEP_LOCK) {
            return blankMs;
        }
    }


    static int aaNostepNear() {
        synchronized (STEP_LOCK) {
            if (!stepRead) {
                nostepNear = parseNostepNear(prop(P_TURN_CFG));
            }
            return nostepNear;
        }
    }


    static long aaHoldWaitMs() {
        synchronized (STEP_LOCK) {
            long now = Trig.now();
            boolean realEv = lastEv > 0 && lastEv != 2 && lastEv != 14 && lastEvAt >= 0 && now - lastEvAt <= EV_FRESH_MS;
            boolean recentRealStep = lastRealStepAt >= 0 && now - lastRealStepAt <= T2_BLIP_WINDOW_MS;
            if (nmStep == 2 && realEv && recentRealStep) return Math.max(blankMs, T2_BLIP_BLANK_MS);
            return blankMs;
        }
    }


    static long blankWait(String v) {
        if (v == null || v.length() == 0 || v.length() > 5) return BLANK_MS_DEFAULT;
        for (int i = 0; i < v.length(); i++) if (v.charAt(i) < '0' || v.charAt(i) > '9') return BLANK_MS_DEFAULT;
        long x = Long.parseLong(v);
        return x <= BLANK_MS_MAX ? x : BLANK_MS_DEFAULT;
    }


    static boolean aaBlankOff() {
        synchronized (STEP_LOCK) {
            return blankOff;
        }
    }


    private static void gate() {
        if (lastAskAt < 0 || Trig.now() - lastAskAt > STEP_FRESH_MS || lastOrig == 0) return;
        if (lastP == 0) sOpened++; else sHeld++;
    }

    private static String stepTick() {
        sN++;
        return sN % STEP_SUM_EVERY == 0 ? stepSum() : null;
    }

    private static String stepSum() {
        if (sN == 0) return null;
        String s = "EVT aastep-sum proj=aa n=" + sN + " e2=" + sE2 + " e14=" + sE14 + " turn=" + sTurn + " d=" + sD + " opened=" + sOpened + " held=" + sHeld
                + " gapd=" + median(GAPD, nGapd);
        sN = 0; sE2 = 0; sE14 = 0; sTurn = 0; sD = 0; sOpened = 0; sHeld = 0; nGapd = 0;
        return s;
    }

    private static String fpLine() {
        return "EVT aafp proj=aa api=" + (fpNew ? "N" : "L") + " n=" + fpN + " u2=" + fpU2 + " u3=" + fpU3 + " uo=" + fpUo + " gap=" + median(GAP, nGap);
    }


    static int median(int[] a, int n) {
        int k = Math.min(n, a.length);
        if (k == 0) return -1;
        int[] c = new int[k];
        System.arraycopy(a, 0, c, 0, k);
        java.util.Arrays.sort(c);
        return c[k / 2];
    }


    static void aaStepEnd() {
        try {
            String s, f = null;
            synchronized (STEP_LOCK) {
                s = stepSum();
                if (!fpDone && fpN > 0) f = fpLine();
                stepRead = false; lfRead = false;
                stepKey = "";
                nmSince = -1L;
                nmStep = -1;
                lastRealStepAt = -1L;
                lastEv = -1;
                lastSide = -1;
                lastEvAt = -1L;
                seenKey = Integer.MIN_VALUE;
                seenAt = -1L;
                lastOrig = -1;
                lastP = -1;
                mainStep0 = -1;
                mainStepOrig = -1;
                mainStepAt = -1L;
                lastAskAt = -1L;
                lastCur = -1;
                fpN = 0; fpU2 = 0; fpU3 = 0; fpUo = 0; nGap = 0; gapKey = Integer.MIN_VALUE; gapAt = -1L; fpDone = false; fpNew = false;
            }
            if (f != null) line(f);
            if (s != null) line(s);
        } catch (Throwable x) {

        }
    }

    private static String prop(String k) {
        try {
            return String.valueOf(Trig.env.prop(k)).trim();
        } catch (Throwable x) {
            return "";
        }
    }









    public static boolean aaRemainOwnedByNavi() {
        return "1".equals(prop("persist.gen5w.hud.slanes.on")) && !"1".equals(prop("persist.gen5w.hud.ldist.off"));
    }


    public static boolean cpLaneDistOn() {
        return "1".equals(prop("persist.gen5w.hud.cpldist.on"));
    }


    static synchronized void reset() {
        aaReset();
        aaStepEnd();
        synchronized (STEP_LOCK) { stepLogs = 0; stepWindow = 0; }
        seqC = 0;
        nRej = 0;
        nLate = 0;
        nPass = 0;
        nWait = 0;
        mgrRef = null;
        noSpeedLogged = false;
        clRaw = null;
        clText = null;
        hudLast = null;
        hudState = "none";
        open = false;
        lastKey = "";
        dumpLast = "";
        logs = 0;
        rejLogs = 0;
        logWindow = 0;
        rejWindow = 0;
        fM = -1;
        fMSet = false;
        EffectCheck.reset();
        for (int[] c : CNT) for (int i = 0; i < c.length; i++) c[i] = 0;
    }
}
