package com.jmk.hud;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * jmk-autoplay-hud next batch (AGPL-3.0, JMK clean-room; PROCESS-FLOWS 6y.7): the stock lanes stay until the phone's turn is passed.
 *
 * The stock navigation clears or changes its lane picture by its own map, often a few seconds before the phone's guidance passes the turn. While the phone's turn
 * is within {@code metres} and is the very turn the picture on the screen went out for, a stock clear is kept here instead of going out, and so is another stock picture that is
 * not for this turn ({@link #waits}: one that may be is what the driver needs now and goes out at once); when the phone has passed the turn, or after {@code seconds} at the
 * latest, the LAST thing the stock sent goes out once.
 *
 * On as shipped (50;5). Switch: {@link #PROP} "metres;seconds" (lp-settings.sh: the server's hud_slhold; "0;0" for hud_slhold=0 or a file it cannot read); not two numbers,
 * out of 0..150 / 0..8 or either 0 = off: StockLanes never comes here and is the code of before. Inside StockLanes' own switch (persist.gen5w.hud.slanes.on).
 *
 * Which turn: one number per turn, made where every update of the phone is seen (SlanesNext.KEY_TURN, GPM): the same number = the same turn, no other test. No number = nothing is held.
 *
 * What of ours may be on the cluster, one rule ({@link #OURS}, {@link #THEIRS}, {@link #NOBODY}): the slot's owner is read again right before every call of ours and once more after a
 * picture. Theirs (CarPlay, or a phone that sends lanes itself): nothing goes out. Nobody's (the guidance over, switched off): only a clear. A picture of ours that finds the slot
 * no longer ours when its call is back is taken away at once. A stock clear always comes through: it is never dropped, whatever is switched off or over by then.
 * The rule is for what is ours. A frame the projection gate lets through ({@code gated}) is the stock's own: it goes out as it is, whoever has the slot, also when it had to wait
 * behind our call or that call threw, and nothing of ours takes it away again.
 *
 * Who puts a lane frame on the cluster: normally the stock's own call right after {@link StockLanes#gate}; a release outside a stock call is one updateLaneInfo from the
 * JMKBar thread that NaviBar already runs (never one of our own making: without it nothing is held). One owner at a time, {@link #LOCK}:
 *   held     a frame is kept; one check is queued, every {@link #STEP_MS}, at most seconds * 2 of them; {@link #gen} makes a check of an older hold do nothing
 *   sending  our call is out (no lock held): a stock frame that comes meanwhile is not passed on but goes out after it on the same thread, so an older picture never lands on a newer one
 *   neither  the stock's own calls
 * A call that throws, or anything else that throws: the hold is forgotten, no further one in this process ({@link #dead}), the stock's next frame passes as without this class.
 * Property reads and the Binder call are made without the lock.
 */
final class StockHold {
    /** "metres;seconds" (24 B) */
    static final String PROP = "persist.gen5w.hud.slhold";
    /** "picM;nextM;passM" (25 B <= KitKat 31 B; signed server param hud_slhold_cfg) */
    static final String PROP_CFG = "persist.gen5w.hud.slh.cfg";
    /** the property empty; tools/release/check_param_defaults.py reads it */
    static final String HOLD_DEFAULT = "50;5";
    static final String CFG_DEFAULT = "20;60;50";
    static final int M_MAX = 150, S_MAX = 8;
    static final long STEP_MS = 500L;
    /** without the stock's own distance: a new picture nearer to the turn than this is taken for the next junction's (CarPlay, 5,615 pictures: 62..80 % of them; 가설 here) */
    static final int PIC_M = 20;
    /** the phone's next turn this close behind this one: nothing is held, its lanes are needed at once (가설) */
    static final int NEXT_M = 60;
    private static final int[][] CFG_BOUNDS = { { 0, 80 }, { 0, 200 }, { 10, 150 } };
    private static volatile int[] cfgVals = parseCfg(CFG_DEFAULT);

    static int[] parseCfg(String v) {
        int[] out = new int[CFG_BOUNDS.length];
        try {
            String[] a = (v == null || v.length() == 0 ? CFG_DEFAULT : v).trim().split(";", -1);
            if (a.length != out.length) return parseCfg(null);
            for (int i = 0; i < out.length; i++) {
                out[i] = Math.max(CFG_BOUNDS[i][0], Math.min(CFG_BOUNDS[i][1], Integer.parseInt(a[i])));
            }
            return out;
        } catch (Throwable t) {
            return parseCfg(null);
        }
    }

    static void configExt(String v) { cfgVals = parseCfg(v); }
    static int picM() { return cfgVals[0]; }
    static int nextM() { return cfgVals[1]; }
    static int passM() { return cfgVals[2]; }

    /** the thread and the cluster call; the JVM tests put their own */
    interface Port {
        /** our thread is there */
        boolean ready();
        boolean post(Runnable r, long ms);
        void remove(Runnable r);
        /** the cluster object has the stock's lane call */
        boolean canSend(Object cluster);
        void send(Object cluster, byte[] frame) throws Throwable;
    }

    /** NaviBar by name: this class is also in packs without it (then not ready). */
    private static final class CarPort implements Port {
        private Method threadM, laneM;
        private boolean resolved;

        private synchronized android.os.Handler handler() {
            try {
                if (!resolved) {
                    resolved = true;
                    threadM = Class.forName("com.jmk.hud.NaviBar").getDeclaredMethod("thread");
                    threadM.setAccessible(true);
                }
                return threadM == null ? null : (android.os.Handler) threadM.invoke(null);
            } catch (Throwable t) {
                return null;
            }
        }

        public boolean ready() { return handler() != null; }

        public boolean post(Runnable r, long ms) {
            android.os.Handler h = handler();
            return h != null && h.postDelayed(r, ms);
        }

        public void remove(Runnable r) {
            android.os.Handler h = handler();
            if (h != null) h.removeCallbacks(r);
        }

        private synchronized Method lane(Object cluster) throws Exception {
            if (laneM == null || laneM.getDeclaringClass() != cluster.getClass()) laneM = cluster.getClass().getMethod("updateLaneInfo", byte[].class);
            return laneM;
        }

        public boolean canSend(Object cluster) {
            try {
                return cluster != null && lane(cluster) != null;
            } catch (Throwable t) {
                return false;
            }
        }

        public void send(Object cluster, byte[] frame) throws Throwable {
            try {
                lane(cluster).invoke(cluster, new Object[] { frame });
            } catch (InvocationTargetException e) {
                throw e.getCause() == null ? e : e.getCause();
            }
        }
    }

    private static final int OURS = 0, THEIRS = 1, NOBODY = 2;

    /** What the phone says now, read without the lock. */
    private static final class Now {
        final long ms;
        final boolean on;
        final int slot;
        /** the phone's hint, null: lost (none for 15 s, a tunnel) while Android Auto still owns the guidance */
        final StockLanes.Hint h;
        /** the turn's number, 0: none told */
        final long turn;
        /** metres from this turn to the phone's next (-1 unknown), and to the stock's own lane section (-1 unknown) */
        final int gap, lanes;
        /** when the stock said {@code lanes} */
        final long said;

        /** the same moment with the hold's hint, when the phone's is lost */
        Now(Now n, StockLanes.Hint h) {
            ms = n.ms;
            on = n.on;
            slot = n.slot;
            turn = n.turn;
            gap = n.gap;
            lanes = n.lanes;
            said = n.said;
            this.h = h;
        }

        Now(boolean on) {
            this.on = on;
            ms = StockLanes.env.nowMs();
            int role = StockLanes.env.role();
            h = StockLanes.env.phone();
            slot = role == MainOwner.ROLE_CP || (role == MainOwner.ROLE_AA && h != null && !StockLanes.phoneHasNoLanes(h)) ? THEIRS : on && role == MainOwner.ROLE_AA ? OURS : NOBODY;
            turn = turnOf(StockLanes.env.getProp(SlanesNext.KEY_TURN), ms);
            gap = h == null ? -1 : StockLanes.gap(null, StockLanes.fresh(StockLanes.env.next()), h.bd);
            lanes = StockLanes.sectionMetres(ms);
            said = StockLanes.sectionSaid();
        }

        /** a stock picture may be made and go out now */
        boolean mine() { return slot == OURS && h != null; }
    }

    /** SlanesNext's record "1;<written>;<the turn's number>", not older than its 15 s; 0: none */
    static long turnOf(String v, long now) {
        try {
            String[] a = v.split(";", -1);
            long age = now - Long.parseLong(a[1]);
            return a.length == 3 && "1".equals(a[0]) && age >= 0 && age <= StockLanes.AGE_MS ? Math.max(0L, Long.parseLong(a[2])) : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static final class Task implements Runnable {
        final int gen;

        Task(int gen) { this.gen = gen; }

        public void run() { check(this); }
    }

    /** 0.8.5: looks whether the phone's turn is passed while a picture of ours is up ({@link #watch}) */
    private static final class Watch implements Runnable {
        public void run() { watch(this); }
    }

    static Port port = new CarPort();
    private static final Object LOCK = new Object();
    private static volatile int metres, seconds;
    /** held or sending: gate and keep must come here whatever the switches say */
    private static volatile boolean busy;
    private static boolean held, sending, dead;
    private static int gen;
    // the hold
    private static Task task;
    private static Object cluster;
    private static byte[] raw;
    private static long turn;
    private static StockLanes.Hint hint;
    private static long since;
    private static int checks, max, startM, leastM, got;
    // the picture on the screen: the stock's frame and the turn it went out for; shownAt: which gate call it was (two hunks may be in here at once: the later call counts)
    private static volatile byte[] shownRaw;
    private static long shownTurn, shownAt, calls;
    private static boolean shownEarly;
    /** 0.8.5: the queued look (null: none), the cluster object of the last gate call; the picture as it went out; the metres to the turn and to its lane section then (-1 unknown), the least to the turn since */
    private static volatile Watch watch;
    private static Object lastCluster;
    private static byte[] shownOut;
    private static int shownM, shownSec, nearM;
    /** 1.0.1 (hud_slagain): the metres to the turn when the stock sent the picture, what it says now (StockLanes.rank); blind: painted white after a turn because its junction is not known */
    private static int cameM, shownRank;
    /** when the metres in shownSec were said, or the picture came */
    private static long secAt;
    private static boolean blind;
    /** a turn that ended nearer than this was passed; one that ended farther away was replaced (another route) */
    static final int PASS_M = 50;
    /** a turn that had its hold and ran into the cap (or could not be held): not held again */
    private static long spent;
    // what the stock sent while our call was out, the last of each: the gate's own frame (goes out as it is, first) and after it a lane frame still to be made
    private static byte[] pendGate, pendFrame;
    private static Object pendGateCluster, pendCluster;

    private StockHold() {
    }

    /** the server's value; anything that is not two numbers in range is off */
    static void config(String v) {
        int m = 0, s = 0;
        try {
            String[] a = (v == null || v.length() == 0 ? HOLD_DEFAULT : v).split(";", -1);
            if (a.length == 2) {
                m = Integer.parseInt(a[0]);
                s = Integer.parseInt(a[1]);
            }
        } catch (Throwable t) {
            m = 0;
        }
        boolean ok = m > 0 && m <= M_MAX && s > 0 && s <= S_MAX;
        seconds = ok ? s : 0;
        metres = ok ? m : 0;
    }

    static boolean enabled() { return metres > 0 && seconds > 0; }

    static boolean busy() { return busy; }

    /** StockLanes.gate with the switch on or a hold open: the frame for the stock's own call, null = none. {@code f}: this thread's stock frame (the stock uses the array again: copied). */
    static byte[] gate(Object clu, byte[] gated, boolean proj, boolean on, byte[] f) {
        Now n = new Now(on);
        boolean lane = gated == null && proj && StockLanes.isLaneFrame(f), clear = lane && (f[1] & 0xff) == 0;
        lane = clear || (lane && n.mine() && (f[1] & 0xff) <= StockLanes.MAX_LANES && !StockLanes.isToll(f));
        String end = null, line = null;
        byte[] last = null;
        long call;
        synchronized (LOCK) {
            call = ++calls;
            lastCluster = clu;
            if (sending) {   // after our call, on its thread; a clear in any case
                if (gated != null) {
                    pendGate = gated.clone();
                    pendGateCluster = clu;
                    pendFrame = null;   // older
                    pendCluster = null;
                } else if (lane) {
                    pendFrame = f.clone();
                    pendCluster = clu;
                }
                return null;
            }
            if (held) {
                end = gated != null || !proj ? "cleared" : ends(n);
                if (end == null && lane && !clear && !waits(f, n)) end = "new";
                if (n.h == null) n = new Now(n, hint);
                if (end == null) {
                    if (lane) {
                        raw = f.clone();
                        got++;
                    }
                    return null;
                }
                last = lane ? f.clone() : raw;
                line = finish(end, n);
            }
        }
        if (end != null) {
            log(line);
            if (gated != null) return shown(gated, null, n, call);
            return n.slot == THEIRS ? null : make(last, n, shows(end), call);
        }
        if (lane && n.mine() && begin(clu, f, n)) return null;
        int prevCame = -1;
        if (lane && !clear && n.mine() && n.lanes < 0 && StockLanes.looksAgain()) {
            synchronized (LOCK) {
                if (shownRaw != null && n.turn != 0 && n.turn == shownTurn && cameM > 0 && Arrays.equals(f, shownRaw)
                        && !(shownSec >= 0 && shownM > 0 && shownSec - (shownM - n.h.bd) < 0)) {
                    prevCame = cameM;
                }
            }
        }
        byte[] r = StockLanes.answer(on, false, gated, proj, f, prevCame);
        if (r == null && clear && n.slot == NOBODY && StockLanes.isShown()) return clear(call);   // our picture is up and nobody owns the slot: the stock's clear takes it away
        return lane ? (prevCame > 0 ? shown(r, f, n, call, n.lanes, prevCame, false) : shown(r, f, n, call)) : r;   // (a frame of the stock's own: theirs() has been here)
    }

    /**
     * A frame that is not ours goes out ({@link StockLanes#gate}, whatever way it takes there). The one rule (Gemini on 9bf4da69, M6; the owner's: the stock's own picture is never covered): after
     * it nothing of ours is painted until a stock picture comes that the phone's guidance owns again: the picture of ours is forgotten and its look is off. A hold open ends in {@link #gate}.
     */
    static void theirs() {
        if (shownRaw == null && watch == null) return;   // (volatile: nothing to forget costs nothing)
        synchronized (LOCK) {
            shownAt = ++calls;
            forgetPicture();
        }
    }

    /** under the lock: no picture of ours is known to be up */
    private static void forgetPicture() {
        shownRaw = null;
        shownOut = null;
        shownTurn = 0;
        shownEarly = false;
        Watch w = watch;
        watch = null;
        try {
            if (w != null) port.remove(w);
        } catch (Throwable x) {
            // it finds none
        }
    }

    /** ends that let the last stock frame out; the others clear, or leave the slot to its new owner */
    private static boolean shows(String end) {
        return end.equals("passed") || end.equals("turn") || end.equals("cap") || end.equals("new");
    }

    /**
     * Does this frame wait for the turn? A clear: yes. A picture: only when it is the next junction's: the stock's own distance puts its lanes well behind the turn, or, without
     * that distance, the turn is nearer than {@link #PIC_M}. One that may be this turn's is never held back.
     */
    private static boolean waits(byte[] f, Now n) {
        if ((f[1] & 0xff) == 0) return true;
        return n.lanes >= 0 ? n.lanes > n.h.bd + StockLanes.DSAME_DEFAULT : n.h.bd <= picM();
    }

    /** keep this frame? (nothing held, nothing out) */
    private static boolean begin(Object clu, byte[] f, Now n) {
        boolean thread;
        synchronized (LOCK) {
            if (!enabled() || dead || held || sending || shownRaw == null || shownEarly || !StockLanes.isShown() || n.turn == 0 || n.turn != shownTurn || n.turn == spent
                    || n.h.bd <= 0 || n.h.bd > metres || (n.gap >= 0 && n.gap <= nextM()) || Arrays.equals(f, shownRaw) || !waits(f, n)) return false;
        }
        thread = port.ready() && port.canSend(clu);
        synchronized (LOCK) {
            if (held || sending) return false;
            Task t = new Task(++gen);
            if (!thread || !port.post(t, STEP_MS)) {
                spent = n.turn;
                thread = false;
            } else {
                held = busy = true;
                task = t;
                cluster = clu;
                raw = f.clone();
                turn = n.turn;
                hint = n.h;
                since = n.ms;
                checks = 0;
                max = (int) (seconds * 1000L / STEP_MS);
                startM = leastM = n.h.bd;
                got = 1;
            }
        }
        if (!thread) log("SLanes: hold end=nothread ms=0 m=" + n.h.bd + "->" + n.h.bd + " got=0 last=-");
        return thread;
    }

    /** why the hold is over now, null: it goes on (under the lock) */
    private static String ends(Now n) {
        if (n.slot == THEIRS) return "owner";
        if (n.slot != OURS) return n.on ? "cleared" : "off";
        if (n.h != null) {   // null: the hint lost: wait on, at most to the cap
            if (n.turn == 0) return "turn";   // its record is gone: the route is being made again
            if (n.turn != turn) return "passed";
            if (n.h.bd > 0 && n.h.bd < leastM) leastM = n.h.bd;
        }
        if (!enabled()) return "cap";   // the value went to 0: as today from here on
        return checks >= max || n.ms - since >= seconds * 1000L || n.ms < since ? "cap" : null;
    }

    /** the hold is over (under the lock): nothing of it stays queued; the line for the log */
    private static String finish(String end, Now n) {
        String l = "SLanes: hold end=" + end + " ms=" + (n.ms - since) + " m=" + startM + "->" + leastM + " got=" + got + " last=" + ((raw[1] & 0xff) == 0 ? "clear" : "pic");
        if (end.equals("cap")) spent = turn;
        gen++;
        held = false;
        busy = sending;
        Task t = task;
        task = null;
        raw = null;
        cluster = null;
        if (t != null) port.remove(t);
        return l;
    }

    /** the queued check, on NaviBar's thread */
    private static void check(Task t) {
        try {
            Now n = new Now(StockLanes.on());
            Object clu;
            byte[] last;
            String end, line;
            long call;
            synchronized (LOCK) {
                if (!held || t.gen != gen) return;   // an older hold's
                checks++;
                end = ends(n);
                if (n.h == null) n = new Now(n, hint);
                if (end == null) {
                    if (port.post(t, STEP_MS)) return;
                    end = "cap";
                }
                clu = cluster;
                last = raw;
                call = ++calls;
                line = finish(end, n);
                busy = sending = true;
            }
            log(line);
            emit(clu, make(last, n, shows(end), call), call);
        } catch (Throwable x) {
            broken(x);
        }
    }

    /**
     * 0.8.5 (hud_slpaint; needs the hold's own switch: the turn's number is only told then): the stock sends a junction's picture once, coloured for the phone's turn of that moment. When that turn
     * is over and the picture is still up, it is painted once more for the turn now. Where its junction is, is known from the moment it came: its lane section shownSec metres ahead, the turn
     * shownM: after the turn the section is shownSec - shownM ahead. Not ahead any more: the passed junction's own picture, the stock takes it away. Unknown: white, not the passed turn's lanes.
     * 1.0.1 (hud_slagain, GitHub 79): on the way to the turn too: what was said when the picture came, often 300 m before, is judged again with the metres of now ({@link #nearer}).
     * One look every {@link #STEP_MS} on NaviBar's thread, only while a picture of ours is up and Android Auto owns the slot; nothing keeps the car awake (a handler message).
     */
    private static void watch(Watch w) {
        try {
            Now n = new Now(StockLanes.on());
            boolean told = n.h != null && StockLanes.told(n.h);
            Nearer near = told ? nearer(w, n) : null;
            Object clu;
            byte[] last, before;
            int section;
            long call;
            String line;
            boolean known;
            synchronized (LOCK) {
                if (watch != w) return;
                watch = null;
                if (dead || shownRaw == null || n.slot != OURS || !enabled() || !StockLanes.paintsAgain()) return;
                boolean same = n.turn == shownTurn;
                if (same && n.h != null && n.h.bd > 0 && (nearM <= 0 || n.h.bd < nearM)) nearM = n.h.bd;
                if (near != null && (held || sending || !same || near.at != shownAt)) near = null;
                if (held || sending || (same && near == null) || n.turn == 0 || !told) {
                    arm();
                    return;
                }
                if (near != null) {
                    clu = lastCluster;
                    last = shownRaw;
                    before = shownOut;
                    call = ++calls;
                    if (!port.canSend(clu)) return;
                    busy = sending = true;
                    known = false;
                    section = near.sec;
                    line = null;
                } else {
                    known = shownSec >= 0 && shownM > 0;
                    boolean passed = nearM > 0 && nearM <= passM();
                    int ahead = !known ? -1 : passed ? shownSec - shownM : shownSec - (shownM - Math.max(0, nearM));
                    if (known && ahead <= (passed ? StockLanes.DSAME_DEFAULT : 0)) return;
                    section = known ? ahead : StockLanes.NO_COLOUR;
                    clu = lastCluster;
                    last = shownRaw;
                    before = shownOut;
                    call = ++calls;
                    line = "SLanes: again " + (passed ? "passed" : "replaced") + " m=" + shownM + "->" + nearM + " lanes=" + shownSec + " now=" + (known ? String.valueOf(ahead) : "?");
                    if (!port.canSend(clu)) return;
                    busy = sending = true;
                }
            }
            log(line);
            StockLanes.newTurn();
            byte[] out = near == null ? StockLanes.frame(last, true, n.h, section) : StockLanes.frame(last, true, n.h, section, near.came);   // (its own line has both distances)
            if (out == null) throw new IllegalStateException();
            if (near != null) {
                int nr = StockLanes.lastRank();
                int[] mm = LaneEngineV2.metres;
                int shortBy = n.h.bd - section;
                boolean badTurn = nr >= StockLanes.R_TURN && (section < 0 || shortBy > mm[LaneEngineV2.SAME] || shortBy < -mm[LaneEngineV2.BEHIND]);
                if (nr <= near.rank || badTurn) {   // the phone's word changed in between, or outside [-behind..same]: what is up stays
                    emit(clu, null, call);
                    synchronized (LOCK) {
                        arm();
                    }
                    return;
                }
            }
            if (near != null) shown(out, last, n, call, section, near.came, false);
            else shown(out, last, n, call, known ? section : -1, n.h.bd, !known);
            emit(clu, Arrays.equals(out, before) ? null : out, call);
        } catch (Throwable x) {
            broken(x);
        }
    }

    /** another answer for the picture that is up: which picture (its call), the metres to its lane section now (-1 unknown), those to the turn when it came, and what it says until now */
    private static final class Nearer {
        final long at;
        final int sec, came, rank;

        Nearer(long at, int sec, int came, int rank) {
            this.rank = rank;
            this.at = at;
            this.sec = sec;
            this.came = came;
        }
    }

    /**
     * The picture that is up, for the turn it went out for: does it say more now than it did (StockLanes.rank: the straight lane, nothing, the turn's lanes; only upward)? The section's metres: what
     * they were less what the turn came nearer since. A later word of the stock's takes their place, once, at the look right after it (it stands still between two words), unless it lies farther
     * than this picture's junction can (another's). Null: no. (the properties are read without the lock)
     */
    private static Nearer nearer(Watch w, Now n) {
        if (n.slot != OURS || n.turn == 0 || n.h.bd <= 0 || !StockLanes.looksAgain()) return null;
        byte[] f;
        long at;
        int m, sec, came, rank;
        synchronized (LOCK) {
            if (watch != w || held || sending || shownRaw == null || n.turn != shownTurn || shownRank >= StockLanes.R_TURN) return null;
            if (blind) return null;   // nobody can say whose it is, and a later distance is another's as likely as not
            if (n.lanes >= 0 && n.said > secAt) {
                // where it is expected to be: by its own count, or, when nothing was said of it, at the turn at the farthest
                int most = shownSec >= 0 && shownM > 0 ? Math.max(0, shownSec - (shownM - n.h.bd)) : n.h.bd;
                secAt = n.said;
                if (n.lanes <= most + LaneEngineV2.metres[LaneEngineV2.JUMP]) {
                    shownSec = n.lanes;
                    shownM = n.h.bd;
                }
            }
            f = shownRaw;
            at = shownAt;
            m = shownM;
            sec = shownSec;
            came = cameM;
            rank = shownRank;
        }
        boolean known = sec >= 0 && m > 0;
        if (!known) return null;   // unknown section distance: never promote blindly on re-look (audit 12-26 S4)
        sec -= m - n.h.bd;
        if (sec < 0) return null;   // the junction is passed: the stock takes its picture away
        int nr = StockLanes.rankNow(f, n.h, sec, came);
        if (nr <= rank) return null;
        int[] mm = LaneEngineV2.metres;
        int shortBy = n.h.bd - sec;
        // Promoting to turn lanes (R_TURN) on re-look requires the metre window [-behind..same] itself, never speed/farM widening (audit 12-26 S1/S2/S3/S3x).
        if (nr >= StockLanes.R_TURN && (shortBy > mm[LaneEngineV2.SAME] || shortBy < -mm[LaneEngineV2.BEHIND])) {
            return null;
        }
        return new Nearer(at, sec, came, rank);
    }

    /** under the lock: the next look */
    private static void arm() {
        if (watch != null || shownRaw == null || shownTurn == 0 || dead) return;
        Watch w = new Watch();
        if (port.ready() && port.post(w, STEP_MS)) watch = w;
    }

    /** our call ({@code sending} is set) and after it what the stock sent meanwhile */
    private static void emit(Object clu, byte[] first, long at) throws Throwable {
            byte[] out = first;
            long call = at;
            Now n;
            boolean own = true;   // what is on the cluster may be ours
            while (true) {
                int did = out == null ? NOTHING : send(clu, out, own);
                if (out != null && (did == NOTHING || did == CLEARED)) shown(null, null, null, call);   // refused, or a clear: no picture of ours is up
                if (did == LOST) {   // taken away again
                    clear(call);
                    port.send(clu, StockLanes.clearFrame());
                }
                if (did != NOTHING) own = did == PICTURE;
                byte[] g, p;
                Object gc;
                synchronized (LOCK) {
                    g = pendGate;
                    gc = pendGateCluster;
                    p = pendFrame;
                    clu = pendCluster;
                    pendGate = pendFrame = null;
                    pendGateCluster = pendCluster = null;
                    if (g == null && p == null) {
                        sending = busy = false;
                        return;
                    }
                    call = ++calls;
                }
                if (g != null) {   // the stock's own: straight through, no owner asked
                    shown(null, null, null, call);
                    port.send(gc, g);
                    own = false;
                }
                n = p == null ? null : new Now(StockLanes.on());
                boolean blocked = n == null || (!own && (p[1] & 0xff) > 0 && !n.mine());   // blocked as by the gate: the stock's own frame stays
                out = blocked ? null : make(p, n, true, call);
            }
    }

    private static void broken(Throwable x) {
            while (true) {   // the stock's own frame that waited goes out all the same
                byte[] g;
                Object gc;
                boolean was = false;
                synchronized (LOCK) {
                    g = pendGate;
                    gc = pendGateCluster;
                    pendGate = null;
                    pendGateCluster = null;
                    if (g == null) was = forget();
                }
                if (g == null) {
                    failed(was, x);
                    return;
                }
                try {
                    port.send(gc, g);
                } catch (Throwable y) {
                    // the stock's own call would have thrown as well
                }
            }
    }

    /** what a call of ours did: LOST: a picture is up that may not stay, the slot changed hands meanwhile */
    private static final int NOTHING = 0, CLEARED = 1, PICTURE = 2, LOST = 3;

    /** Our call, the owner of the slot read right before it; {@code own}: what is on the cluster may be ours. */
    private static int send(Object clu, byte[] out, boolean own) throws Throwable {
        boolean pic = (out[1] & 0xff) > 0;
        int slot = new Now(StockLanes.on()).slot;
        if (slot == THEIRS) return NOTHING;
        if (slot != OURS && pic) {
            if (!own) return NOTHING;
            out = StockLanes.clearFrame();
            pic = false;
        }
        port.send(clu, out);
        return !pic ? CLEARED : new Now(StockLanes.on()).slot == OURS ? PICTURE : LOST;
    }

    /** Anything of ours threw: no hold again in this process. A stock frame of the gate's own that waits behind a call still out stays: that call's thread sends it. */
    static void fail(Throwable x) {
        boolean was;
        synchronized (LOCK) {
            was = forget();
        }
        failed(was, x);
    }

    /** under the lock; true: something was held or out */
    private static boolean forget() {
        boolean was = held || sending;
        dead = true;
        gen++;
        held = sending = busy = false;
        Task t = task;
        task = null;
        raw = null;
        cluster = null;
        pendFrame = null;
        pendCluster = null;
        shownRaw = null;
        Watch w = watch;
        watch = null;
        try {
            if (t != null) port.remove(t);
            if (w != null) port.remove(w);
        } catch (Throwable y) {
            // nothing
        }
        return was;
    }

    /** the picture may still be on the screen, so the stock's next clear must pass */
    private static void failed(boolean was, Throwable x) {
        if (was) StockLanes.markShownAgain();
        log("SLanes: hold end=err " + x.getClass().getSimpleName());
    }

    /** the stock's frame as StockLanes makes it now; {@code show} false, a clear, or a slot that is not ours: the clear frame */
    private static byte[] make(byte[] f, Now n, boolean show, long call) {
        return show && n.mine() && (f[1] & 0xff) > 0 ? shown(StockLanes.frame(f, true, n.h), f, n, call) : clear(call);
    }

    /** the all-zero lane frame */
    private static byte[] clear(long call) {
        shown(null, null, null, call);
        return StockLanes.clearFrame();
    }

    /** remember what goes out: {@code f} the stock's frame when {@code out} is a picture made from it (right after StockLanes.frame on this thread: lastEarly) */
    private static byte[] shown(byte[] out, byte[] f, Now n, long call) { return shown(out, f, n, call, n == null ? -1 : n.lanes); }

    /** sec: the metres to the picture's own lane section (-1 unknown) */
    private static byte[] shown(byte[] out, byte[] f, Now n, long call, int sec) { return shown(out, f, n, call, sec, n == null || n.h == null ? 0 : n.h.bd, false); }

    /** came: the metres to the turn when the picture came; unsure: {@link #blind} */
    private static byte[] shown(byte[] out, byte[] f, Now n, long call, int sec, int came, boolean unsure) {
        boolean pic = out != null && f != null && (f[1] & 0xff) > 0, early = pic && StockLanes.lastEarly();
        int rank = StockLanes.lastRank();
        synchronized (LOCK) {
            if (call < shownAt) return out;
            shownAt = call;
            if (!pic) {
                forgetPicture();
                return out;
            }
            shownRaw = f.clone();
            shownTurn = n.turn;
            shownEarly = early;
            shownOut = out;
            shownM = nearM = n.h != null ? n.h.bd : 0;
            shownSec = sec;
            cameM = came;
            secAt = n.ms;
            shownRank = rank;
            blind = unsure;
            if (StockLanes.paintsAgain()) arm();
        }
        return out;
    }

    private static void log(String s) {
        try {
            if (s != null) StockLanes.env.log(s);
        } catch (Throwable t) {
            // nothing
        }
    }

    /** Tests only. */
    static void reset(Port p) {
        synchronized (LOCK) {
            port = p == null ? new CarPort() : p;
            metres = seconds = 0;
            held = sending = busy = dead = false;
            task = null;
            raw = shownRaw = pendFrame = pendGate = null;
            cluster = pendCluster = pendGateCluster = null;
            watch = null;
            lastCluster = null;
            shownOut = null;
            shownM = shownSec = nearM = cameM = shownRank = 0;
            blind = false;
            turn = shownTurn = spent = 0;
            hint = null;
            gen++;
        }
    }

    /** tests: a picture of ours is known to be up */
    static boolean pictureUp() { return shownRaw != null; }

    /** Tests only: held, sending, what the port still has to run is the test's own list. */
    static String state() {
        synchronized (LOCK) {
            return (held ? "held" : "") + (sending ? "sending" : "") + (dead ? "dead" : "") + (busy ? "" : "idle");
        }
    }
}
