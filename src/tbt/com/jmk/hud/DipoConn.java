package com.jmk.hud;

import java.lang.reflect.Method;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */


















public final class DipoConn {
    private static final String TAG = "JMKHUD";


    public static final String P_FB_OFF = "persist.gen5w.hud.dipo.fb.off";
    public static final String P_C4_OFF = "persist.gen5w.hud.dipo.c4.off";
    public static final String P_UR_OFF = "persist.gen5w.hud.dipo.ur.off";
    public static final String P_AU_OFF = "persist.gen5w.hud.dipo.au.off";


    public static final int RC_NOT_INITIALIZED = 0x11;
    public static final long FB_TIMEOUT_MS = 3000L;

    public static final int FB_IDLE = 0;
    public static final int FB_PENDING = 1;
    public static final int FB_FINALIZED = 2;
    public static final int FB_TIMED_OUT = 3;
    public static final int FB_FAILED = 4;


    public static final long COMP4_GUARD_MS = 5000L;
    public static final long COMP4_INFLIGHT_MAX_MS = 10000L;


    public static final int MAIN_AUDIO_ACCESSORY = 2;
    public static final long AUDIO_PLAY_ARM_MS = 3000L;


    public static final int AUDIO_ACT_NONE = 0;
    public static final int AUDIO_ACT_RELEASE = 1;
    public static final int AUDIO_ACT_PLAY = 2;
    public static final int AUDIO_ACT_HANDLED = 4;


    interface Env {
        long now();
        String prop(String key);
    }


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


    private static int fbState = FB_IDLE;
    private static boolean fbAttempted;
    private static long fbGen = Long.MIN_VALUE;
    private static int fbSeq;
    private static long fbStartMs;


    private static int c4Epoch;
    private static long c4AttachAtMs;
    private static boolean c4AttachInFlight;
    private static boolean c4BtAttached;
    private static int c4ConnectedEpoch;
    private static String c4AttachAddr;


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

        }
    }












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

        }
    }


    public static void onDisconnectReset() {
        try {
            synchronized (LOCK) {
                fbState = FB_IDLE;
                fbAttempted = false;
                fbGen = Long.MIN_VALUE;
                fbSeq++;
            }
        } catch (Throwable t) {

        }
    }

    static int fallbackState() {
        synchronized (LOCK) {
            return fbState;
        }
    }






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

        }
    }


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

        }
    }


    public static void onSppDownWireless() {
        try {
            synchronized (LOCK) {
                c4AttachInFlight = false;
                c4BtAttached = false;
            }
        } catch (Throwable t) {

        }
    }


    public static void onDetachSent() {
        try {
            synchronized (LOCK) {
                c4AttachInFlight = false;
                c4BtAttached = false;
            }
        } catch (Throwable t) {

        }
    }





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


    public static void onAudioSessionEnd() {
        try {
            synchronized (LOCK) {
                auPendingPlay = false;
                auReleasedAtMs = 0L;
            }
        } catch (Throwable t) {

        }
    }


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
