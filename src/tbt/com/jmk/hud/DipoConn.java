package com.jmk.hud;

import java.lang.reflect.Method;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

/**
 * jmk-autoplay-hud (AGPL-3.0, as this package; JMK's own clean-room code).
 *
 * Connection resilience and audio-transition guards for the wireless CarPlay bridge:
 *   1. CP -> AA disconnect fallback: when disconnectCarPlay() returns 0x11 (NOT_INITIALIZED),
 *      dispatches STOP_DIPO (0x1c) at most once per session/generation with a 3000 ms deadline
 *      and never synthesizes a status=4 update (off-switch: persist.gen5w.hud.dipo.fb.off).
 *   2. comp=4 late disconnected(4) guard: epoch + 5000 ms post-attach protection window,
 *      idempotent BT_DETACHED on SPP drop, and BTCM-verified session restore on connected(4)
 *      (off-switch: persist.gen5w.hud.dipo.c4.off).
 *   3. Wireless CarPlay resetUSB() bypass: preserves wired (sUsb=true) behavior 100% and
 *      skips VBUS reset only while wireless CarPlay is active
 *      (off-switch: persist.gen5w.hud.dipo.ur.off).
 *   4. CarPlay switch-after silence guard: when MainAudio == 2 (Accessory), releases borrows
 *      (unborrowMainAudioAll) and untakes MainAudio (changeModeUntakeMainAudio), then triggers
 *      an explicit Play press/release (off-switch: persist.gen5w.hud.dipo.au.off).
 *
 * Every public entry point catches Throwable and falls back to stock behavior on any failure.
 */
public final class DipoConn {
    private static final String TAG = "JMKHUD";

    /** Off-switches (every name <= 31 UTF-8 bytes for Android 4.4 PROP_NAME_MAX). Value "1" disables. */
    public static final String P_FB_OFF = "persist.gen5w.hud.dipo.fb.off";
    public static final String P_C4_OFF = "persist.gen5w.hud.dipo.c4.off";
    public static final String P_UR_OFF = "persist.gen5w.hud.dipo.ur.off";
    public static final String P_AU_OFF = "persist.gen5w.hud.dipo.au.off";

    /** Item 1 constants: CarPlayReturn.NOT_INITIALIZED = 0x11, deadline = 3000 ms. */
    public static final int RC_NOT_INITIALIZED = 0x11;
    public static final long FB_TIMEOUT_MS = 3000L;

    public static final int FB_IDLE = 0;
    public static final int FB_PENDING = 1;
    public static final int FB_FINALIZED = 2;
    public static final int FB_TIMED_OUT = 3;
    public static final int FB_FAILED = 4;

    /** Item 2 constants: post-attach protection window = 5000 ms, in-flight cap = 10000 ms. */
    public static final long COMP4_GUARD_MS = 5000L;
    public static final long COMP4_INFLIGHT_MAX_MS = 10000L;

    /** Item 4 constants: CarPlayOwner.Accessory = 2, deferred Play arming window = 3000 ms. */
    public static final int MAIN_AUDIO_ACCESSORY = 2;
    public static final long AUDIO_PLAY_ARM_MS = 3000L;

    /** Item 4 action bitmask returned by {@link #audioPlay} / {@link #audioModeCheck}. */
    public static final int AUDIO_ACT_NONE = 0;
    public static final int AUDIO_ACT_RELEASE = 1;
    public static final int AUDIO_ACT_PLAY = 2;
    public static final int AUDIO_ACT_HANDLED = 4;

    /** Environment hook for clock and Android system properties (overridden in JVM tests). */
    interface Env {
        long now();
        String prop(String key);
    }

    /** Injectable hooks for Item 1 side effects (overridden in JVM tests). */
    interface FallbackOps {
        boolean dispatchStopDipo();
        boolean scheduleTimeout(Handler worker, long delayMs, Runnable task);
        void clearDisconnectRequested(Object target, long gen);
    }

    private static final Env REAL_ENV = new Env() {
        public long now() {
            return SystemClock.elapsedRealtime();
        }

        public String prop(String key) {
            try {
                Method m = Class.forName("android.os.SystemProperties").getMethod("get", String.class);
                Object v = m.invoke(null, key);
                return v == null ? "" : String.valueOf(v).trim();
            } catch (Throwable t) {
                return "";
            }
        }
    };

    private static final FallbackOps REAL_FB_OPS = new FallbackOps() {
        public boolean dispatchStopDipo() {
            try {
                Class<?> cls = Class.forName("com.daudio.app.dipo.service.DipoService");
                Method m = cls.getMethod("jmkStopDipo");
                Object res = m.invoke(null);
                return Boolean.TRUE.equals(res);
            } catch (Throwable t) {
                Log.w(TAG, "DipoConn: dipo-fb stopDipo invoke failed: " + t.getClass().getSimpleName());
                return false;
            }
        }

        public boolean scheduleTimeout(Handler worker, long delayMs, Runnable task) {
            if (worker == null || task == null) return false;
            try {
                return worker.postDelayed(task, delayMs);
            } catch (Throwable t) {
                Log.w(TAG, "DipoConn: dipo-fb timeout post failed: " + t.getClass().getSimpleName());
                return false;
            }
        }

        public void clearDisconnectRequested(Object target, long gen) {
            if (target == null) return;
            try {
                Method m = target.getClass().getMethod("jmkClearDisconnect", Long.TYPE);
                m.invoke(target, Long.valueOf(gen));
            } catch (Throwable t) {
                Log.w(TAG, "DipoConn: dipo-fb clearDisconnect failed: " + t.getClass().getSimpleName());
            }
        }
    };

    static Env env = REAL_ENV;
    static FallbackOps fbOps = REAL_FB_OPS;

    private static final Object LOCK = new Object();

    // ---- Item 1 state (CP -> AA 0x11 STOP_DIPO 1-shot fallback) ----
    private static int fbState = FB_IDLE;
    private static boolean fbAttempted;
    private static long fbGen = Long.MIN_VALUE;
    private static int fbSeq;
    private static long fbStartMs;

    // ---- Item 2 state (comp=4 late disconnected guard / epoch / idempotent detach) ----
    private static int c4Epoch;
    private static long c4AttachAtMs;
    private static boolean c4AttachInFlight;
    private static boolean c4BtAttached;
    private static int c4ConnectedEpoch;
    private static String c4AttachAddr;

    // ---- Item 4 state (CarPlay switch-after silence guard) ----
    private static boolean auPendingPlay;
    private static long auReleasedAtMs;

    private DipoConn() { }

    private static boolean isOff(String key) {
        try {
            return "1".equals(env.prop(key));
        } catch (Throwable t) {
            return false;
        }
    }

    private static long now() {
        try {
            return env.now();
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static void info(String msg) {
        try {
            Log.i(TAG, msg);
        } catch (Throwable t) {
            // ignore in headless stubs
        }
    }

    // =========================================================================
    // (1) CP -> AA disconnectCarPlay() == 0x11 (NOT_INITIALIZED) STOP_DIPO(0x1c)
    // =========================================================================

    /**
     * Called when disconnectCarPlay() returns a non-OK code.
     *
     * @return true if the 1-shot STOP_DIPO (0x1c) fallback was dispatched and the caller should
     *         keep disconnectRequested=true until either real onSessionFinalized arrives or the
     *         3000 ms deadline expires; false to run the legacy error path immediately.
     */
    public static boolean onDisconnectError(final long gen, int returnCode, Handler worker, final Object target) {
        try {
            if (isOff(P_FB_OFF)) return false;
            if (returnCode != RC_NOT_INITIALIZED) return false;

            final int mySeq;
            synchronized (LOCK) {
                if (fbAttempted && fbGen == gen) {
                    info("DipoConn: dipo-fb skip=already-tried gen=" + gen);
                    return false;
                }
                fbAttempted = true;
                fbGen = gen;
                fbSeq++;
                mySeq = fbSeq;
                fbState = FB_PENDING;
                fbStartMs = now();
            }

            boolean dispatched = false;
            try {
                dispatched = fbOps.dispatchStopDipo();
            } catch (Throwable t) {
                dispatched = false;
            }
            if (!dispatched) {
                synchronized (LOCK) {
                    if (fbSeq == mySeq && fbState == FB_PENDING) {
                        fbState = FB_FAILED;
                    }
                }
                info("DipoConn: dipo-fb rc=dispatch-fail gen=" + gen);
                return false;
            }

            Runnable timer = new Runnable() {
                public void run() {
                    boolean timedOut = false;
                    synchronized (LOCK) {
                        if (fbSeq == mySeq && fbGen == gen && fbState == FB_PENDING) {
                            fbState = FB_TIMED_OUT;
                            timedOut = true;
                        }
                    }
                    if (timedOut) {
                        info("DipoConn: dipo-fb timeout=" + FB_TIMEOUT_MS + "ms safe-exit gen=" + gen);
                        try {
                            fbOps.clearDisconnectRequested(target, gen);
                        } catch (Throwable t) {
                            // never propagate
                        }
                    }
                }
            };

            boolean scheduled = false;
            try {
                scheduled = fbOps.scheduleTimeout(worker, FB_TIMEOUT_MS, timer);
            } catch (Throwable t) {
                scheduled = false;
            }
            if (!scheduled) {
                synchronized (LOCK) {
                    if (fbSeq == mySeq && fbState == FB_PENDING) {
                        fbState = FB_FAILED;
                    }
                }
                info("DipoConn: dipo-fb rc=no-timer gen=" + gen);
                return false;
            }

            info("DipoConn: dipo-fb dispatched stop_dipo=0x1c gen=" + gen + " timeout=" + FB_TIMEOUT_MS + "ms");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Called when real native CarPlay onSessionFinalized arrives. */
    public static void onDisconnectFinalized() {
        try {
            long elapsed = -1L;
            synchronized (LOCK) {
                if (fbState == FB_PENDING) {
                    fbState = FB_FINALIZED;
                    elapsed = now() - fbStartMs;
                } else {
                    fbState = FB_IDLE;
                }
                fbAttempted = false;
                fbSeq++;
            }
            if (elapsed >= 0L) {
                info("DipoConn: dipo-fb finalized-ok ms=" + elapsed);
            }
        } catch (Throwable t) {
            // never fail
        }
    }

    /** Called when a new native session starts/creates or the projection manager stops. */
    public static void onDisconnectReset() {
        try {
            synchronized (LOCK) {
                fbState = FB_IDLE;
                fbAttempted = false;
                fbGen = Long.MIN_VALUE;
                fbSeq++;
            }
        } catch (Throwable t) {
            // never fail
        }
    }

    static int fallbackState() {
        synchronized (LOCK) {
            return fbState;
        }
    }

    // =========================================================================
    // (2) comp=4 late disconnected(4) guard + idempotent detach + connected(4)
    // =========================================================================

    /** Called in Bridge.onSppUp when sSession is raised to true. Returns the new epoch. */
    public static int onSppAttachStart(String addr) {
        try {
            synchronized (LOCK) {
                c4Epoch++;
                c4AttachAtMs = now();
                c4AttachInFlight = true;
                c4BtAttached = true;
                c4AttachAddr = addr;
                return c4Epoch;
            }
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Called in Bridge$2 right after broadcasting BT_ATTACHED. Refreshes the 5000 ms guard window. */
    public static void onBtAttachSent(String addr) {
        try {
            synchronized (LOCK) {
                if (addr == null || c4AttachAddr == null || addr.equals(c4AttachAddr)) {
                    c4AttachInFlight = false;
                    c4AttachAtMs = now();
                    c4BtAttached = true;
                }
            }
        } catch (Throwable t) {
            // never fail
        }
    }

    /** Called when Bridge$2 aborts before sending BT_ATTACHED (allowQueued=false, no context, error). */
    public static void onBtAttachAborted(String addr, boolean sessionCleared) {
        try {
            synchronized (LOCK) {
                if (addr == null || c4AttachAddr == null || addr.equals(c4AttachAddr)) {
                    c4AttachInFlight = false;
                    if (sessionCleared) {
                        c4BtAttached = false;
                    }
                }
            }
        } catch (Throwable t) {
            // never fail
        }
    }

    /** Called in Bridge.onSppDown when wireless CarPlay is already active (handover to comp=5). */
    public static void onSppDownWireless() {
        try {
            synchronized (LOCK) {
                c4AttachInFlight = false;
                c4BtAttached = false;
            }
        } catch (Throwable t) {
            // never fail
        }
    }

    /** Called when Bridge.sendDetach() is invoked directly (e.g., onCpSessionFinalized). */
    public static void onDetachSent() {
        try {
            synchronized (LOCK) {
                c4AttachInFlight = false;
                c4BtAttached = false;
            }
        } catch (Throwable t) {
            // never fail
        }
    }

    /**
     * Called in Bridge.onSppDown (non-wireless-CP path) after clearing sAddr and sSession.
     * Ensures BT_DETACHED is sent idempotently once even if a prior disconnected(4) already cleared sSession.
     */
    public static boolean shouldSendDetachOnSppDown(boolean wasSession, String addr) {
        try {
            boolean off = isOff(P_C4_OFF);
            boolean need;
            boolean viaIdempotent = false;
            synchronized (LOCK) {
                c4AttachInFlight = false;
                if (off) {
                    c4BtAttached = false;
                    return wasSession;
                }
                need = wasSession || c4BtAttached;
                viaIdempotent = !wasSession && c4BtAttached;
                c4BtAttached = false;
                c4AttachAddr = null;
            }
            if (viaIdempotent) {
                info("DipoConn: comp4 idempotent BT_DETACHED addr=" + addr);
            }
            return need;
        } catch (Throwable t) {
            return wasSession;
        }
    }

    /**
     * Called in TxListener.disconnected(4).
     *
     * @return true if Bridge.sSession should be cleared to false; false to ignore a stale/early
     *         disconnected(4) within the post-attach protection window.
     */
    public static boolean shouldAcceptComp4Disconnect(boolean curSession, String curAddr) {
        try {
            if (isOff(P_C4_OFF)) return true;
            if (!curSession) return true;

            long tNow = now();
            int ep;
            long age;
            boolean inFlight;
            synchronized (LOCK) {
                ep = c4Epoch;
                age = tNow - c4AttachAtMs;
                if (c4AttachInFlight && age >= COMP4_INFLIGHT_MAX_MS) {
                    c4AttachInFlight = false;
                }
                inFlight = c4AttachInFlight;
                boolean withinWindow = curAddr != null && ep > 0 && age >= 0L && age < COMP4_GUARD_MS;
                if (inFlight || withinWindow) {
                    info("DipoConn: comp4-disc guarded epoch=" + ep + " age=" + age + "ms inflight=" + inFlight);
                    return false;
                }
            }
            info("DipoConn: comp4-disc accepted epoch=" + ep + " age=" + age + "ms");
            return true;
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * Called in TxListener.connected(4, serial) via Bridge.onComp4Connected.
     * If Bridge.sSession is currently false and BTCM confirms SPP is still connected for candAddr,
     * returns candAddr so Bridge restores sAddr and sSession=true.
     */
    public static String onComp4Connected(
            String candAddr,
            boolean curSession,
            boolean usb,
            boolean cpWireless,
            boolean cpClient,
            boolean bridgeEnabled,
            boolean btcmSppUp) {
        try {
            if (isOff(P_C4_OFF)) return null;
            synchronized (LOCK) {
                c4ConnectedEpoch = c4Epoch;
                if (curSession) return null;
                if (usb || cpWireless || cpClient || !bridgeEnabled) return null;
                if (candAddr == null || candAddr.indexOf(':') < 0 || !btcmSppUp) {
                    info("DipoConn: comp4-conn no-restore sppUp=" + btcmSppUp);
                    return null;
                }
                c4Epoch++;
                c4AttachAtMs = now();
                c4AttachInFlight = false;
                c4BtAttached = true;
                c4ConnectedEpoch = c4Epoch;
                c4AttachAddr = candAddr;
                info("DipoConn: comp4-conn restored sSession=true epoch=" + c4Epoch + " addr=" + candAddr);
                return candAddr;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    static int comp4Epoch() {
        synchronized (LOCK) {
            return c4Epoch;
        }
    }

    static int comp4ConnectedEpoch() {
        synchronized (LOCK) {
            return c4ConnectedEpoch;
        }
    }

    // =========================================================================
    // (3) Wireless CarPlay active resetUSB() bypass
    // =========================================================================

    /**
     * Called at the entry of DipoService's resetUSB() methods (cv, cw, bP).
     * Wired CarPlay (usb=true) always returns false (100% stock behavior).
     * Returns true ONLY when wireless CarPlay is active (!usb && (cpWireless || cpClient)).
     */
    public static boolean shouldBypassResetUsb(boolean usb, boolean cpWireless, boolean cpClient) {
        try {
            if (isOff(P_UR_OFF)) return false;
            if (usb) return false;
            if (cpWireless || cpClient) {
                info("DipoConn: resetUSB bypassed (wireless=" + cpWireless + " client=" + cpClient + ")");
                return true;
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    // =========================================================================
    // (4) CarPlay switch-after silence guard (MainAudio == 2 Accessory)
    // =========================================================================

    /**
     * Called from DipoService.k(boolean isImmediatelyPlay) when fH != null and fM() != null.
     *
     * @return bitmask of {@link #AUDIO_ACT_RELEASE}, {@link #AUDIO_ACT_PLAY}, {@link #AUDIO_ACT_HANDLED}.
     */
    public static int audioPlay(
            boolean immediate,
            int mainAudio,
            boolean musicPlaying,
            boolean siri,
            boolean calling) {
        try {
            if (isOff(P_AU_OFF)) return AUDIO_ACT_NONE;
            if (siri || calling) return AUDIO_ACT_NONE;

            long tNow = now();
            synchronized (LOCK) {
                if (!immediate) {
                    if (mainAudio == MAIN_AUDIO_ACCESSORY) {
                        auPendingPlay = true;
                        auReleasedAtMs = tNow;
                        info("DipoConn: audio-fix defer release mainAudio=2");
                        return AUDIO_ACT_RELEASE;
                    }
                    return AUDIO_ACT_NONE;
                }

                if (mainAudio == MAIN_AUDIO_ACCESSORY) {
                    auPendingPlay = false;
                    info("DipoConn: audio-fix immediate release+play mainAudio=2");
                    return AUDIO_ACT_RELEASE | AUDIO_ACT_PLAY | AUDIO_ACT_HANDLED;
                }

                if (auPendingPlay) {
                    long age = tNow - auReleasedAtMs;
                    auPendingPlay = false;
                    if (age >= 0L && age <= AUDIO_PLAY_ARM_MS) {
                        info("DipoConn: audio-fix explicit play after release mainAudio=" + mainAudio
                                + " playing=" + musicPlaying);
                        return AUDIO_ACT_PLAY | AUDIO_ACT_HANDLED;
                    }
                }
                return AUDIO_ACT_NONE;
            }
        } catch (Throwable t) {
            return AUDIO_ACT_NONE;
        }
    }

    /**
     * Called from DipoService.bM() (play_Mode_Check) before sending CarPlayConsumer.Play.
     *
     * @return {@link #AUDIO_ACT_RELEASE} if MainAudio == 2 (Accessory) and switch is enabled.
     */
    public static int audioModeCheck(int mainAudio, boolean siri, boolean calling) {
        try {
            if (isOff(P_AU_OFF)) return AUDIO_ACT_NONE;
            if (siri || calling) return AUDIO_ACT_NONE;
            if (mainAudio == MAIN_AUDIO_ACCESSORY) {
                synchronized (LOCK) {
                    auPendingPlay = false;
                }
                info("DipoConn: audio-fix mode-check release mainAudio=2");
                return AUDIO_ACT_RELEASE;
            }
            return AUDIO_ACT_NONE;
        } catch (Throwable t) {
            return AUDIO_ACT_NONE;
        }
    }

    /** Called on CarPlay session end to clear any armed deferred audio Play flag. */
    public static void onAudioSessionEnd() {
        try {
            synchronized (LOCK) {
                auPendingPlay = false;
                auReleasedAtMs = 0L;
            }
        } catch (Throwable t) {
            // never fail
        }
    }

    /** Test-only reset of all internal state and injectable hooks. */
    static void resetForTest() {
        synchronized (LOCK) {
            fbState = FB_IDLE;
            fbAttempted = false;
            fbGen = Long.MIN_VALUE;
            fbSeq = 0;
            fbStartMs = 0L;

            c4Epoch = 0;
            c4AttachAtMs = 0L;
            c4AttachInFlight = false;
            c4BtAttached = false;
            c4ConnectedEpoch = 0;
            c4AttachAddr = null;

            auPendingPlay = false;
            auReleasedAtMs = 0L;
        }
        env = REAL_ENV;
        fbOps = REAL_FB_OPS;
    }
}
