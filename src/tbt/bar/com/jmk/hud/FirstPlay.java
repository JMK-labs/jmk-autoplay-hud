package com.jmk.hud;

import android.content.Intent;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;





































public final class FirstPlay {
    private FirstPlay() { }


    public static final String PROP_ON = "persist.gen5w.ap.fplay.off";

    public static final String PROP_KILL = "persist.gen5w.hud.fplay.off";

    public static final String PROP_AP_ENTER = "sys.jmk.ap.enter";

    private static final String EXTRA_SHORTCUT_REASON = "com.hkmc.mode.EXTRA_SHORTCUT_REASON";
    private static final String EXTRA_RESTOREMODE_REASON = "com.hkmc.mode.EXTRA_RESTOREMODE_REASON";
    private static final String EXTRA_MODE_TYPE = "com.hkmc.mode.EXTRA_MODE_TYPE";
    private static final String EXTRA_PREV_MODE_TYPE = "com.hkmc.mode.EXTRA_PREV_MODE_TYPE";

    static final int MODE_CP = 0x73;
    static final int MODE_AA = 0x74;


    static final int REASON_NONE = 0;
    static final int REASON_BOOTLASTMODE = 1;
    static final int REASON_MEDIAINSERTION = 2;
    static final int REASON_HWKEY = 3;
    static final int REASON_RESTOREMODE = 4;
    static final int REASON_RESTOREMODE_POWER = 5;
    static final int REASON_HWKEY_MODE = 6;
    static final int REASON_RESTOREMODE_DEFAULTSOUNDFINISH = 7;
    static final int REASON_BACKKEY = 8;
    static final int REASON_MEDIAGATE = 9;
    static final int REASON_RESTOREMODE_CALLEND = 0xa;
    static final int REASON_RESTOREMODE_AVON = 0xb;
    static final int REASON_RESTOREMODE_POWERON = 0xc;
    static final int REASON_RESTOREMODE_ACCON = 0xd;


    static final int RESTORE_UNKNOWN = 0;
    static final int RESTORE_MODEUNAVAILABLE = 1;
    static final int RESTORE_AVON = 2;
    static final int RESTORE_POWERON = 3;
    static final int RESTORE_ACCON = 4;
    static final int RESTORE_CALLEND = 5;
    static final int RESTORE_DEFAULTSOUNDFINISH = 6;

    private static final int AA_FOCUS_GAIN = 1;
    private static final int CP_PLAY_STATUS_PLAYING = 1;

    private static volatile boolean aaArmed;
    private static volatile boolean aaEntered;
    private static volatile boolean aaAutoEnter;
    private static volatile int aaReason = -1;
    private static volatile int aaRestoreReason;
    private static volatile int aaLastMode = -1;
    private static volatile String aaConsumedEnter = "";

    private static volatile boolean cpArmed;
    private static volatile boolean cpEntered;
    private static volatile int cpLastMode = -1;
    private static volatile boolean cpAutoEnter;
    private static volatile boolean cpSeenStart;
    private static volatile boolean cpSeenMode;
    private static volatile int cpReason = -1;
    private static volatile int cpRestoreReason;
    private static volatile String cpConsumedEnter = "";

    private static volatile Method spGet;
    private static volatile boolean spTried;


    static volatile boolean testMode;
    static final HashMap<String, String> testProps = new HashMap<String, String>();
    static final ArrayList<String> testLogs = new ArrayList<String>();

    static void resetForTest() {
        aaArmed = false;
        aaEntered = false;
        aaAutoEnter = false;
        aaReason = -1;
        aaRestoreReason = 0;
        aaLastMode = -1;
        aaConsumedEnter = "";
        cpArmed = false;
        cpEntered = false;
        cpLastMode = -1;
        cpAutoEnter = false;
        cpSeenStart = false;
        cpSeenMode = false;
        cpReason = -1;
        cpRestoreReason = 0;
        cpConsumedEnter = "";
        testProps.clear();
        testLogs.clear();
    }





    static boolean isAutoShortcutReason(int reason, int restoreReason) {
        switch (reason) {
            case REASON_BOOTLASTMODE:
            case REASON_MEDIAINSERTION:
            case REASON_RESTOREMODE_DEFAULTSOUNDFINISH:
            case REASON_RESTOREMODE_ACCON:
                return true;
            case REASON_RESTOREMODE:
                return restoreReason != RESTORE_CALLEND;
            case REASON_RESTOREMODE_POWER:
                return restoreReason == RESTORE_ACCON;
            default:
                return false;
        }
    }

    private static String prop(String key) {
        if (testMode) {
            String v = testProps.get(key);
            return v == null ? "" : v;
        }
        try {
            if (!spTried) {
                spTried = true;
                Class<?> c = Class.forName("android.os.SystemProperties");
                spGet = c.getMethod("get", String.class, String.class);
            }
            Method m = spGet;
            if (m != null) {
                Object r = m.invoke(null, key, "");
                return r instanceof String ? ((String) r).trim() : "";
            }
        } catch (Throwable ignored) { }
        return "";
    }

    private static boolean consumeApEnter(String kind) {
        String v = prop(PROP_AP_ENTER);
        if (!v.startsWith(kind + ":")) return false;
        if ("aa".equals(kind)) {
            if (v.equals(aaConsumedEnter)) return false;
            aaConsumedEnter = v;
            return true;
        }
        if (v.equals(cpConsumedEnter)) return false;
        cpConsumedEnter = v;
        return true;
    }

    private static void log(String msg) {
        if (testMode) {
            testLogs.add(msg);
            return;
        }
        try {
            android.util.Log.i("JMKHUD", msg);
        } catch (Throwable ignored) { }
    }


    public static boolean enabled() {
        return !"1".equals(prop(PROP_KILL)) && "1".equals(prop(PROP_ON));
    }




    public static void aaSessionStart() {
        aaEntered = false;
        aaAutoEnter = false;
        aaReason = -1;
        aaRestoreReason = 0;
        String cur = prop(PROP_AP_ENTER);
        if (cur.startsWith("aa:")) aaConsumedEnter = cur;
        aaArmed = enabled();
    }


    public static void aaSessionEnd() {
        aaArmed = false;
        aaEntered = false;
        aaAutoEnter = false;
        aaReason = -1;
        aaRestoreReason = 0;
        try {
            Class.forName("com.jmk.hud.AaOemMuteHost")
                    .getMethod("onInactive", Object.class, String.class)
                    .invoke(null, null, "aa-disconnect");
        } catch (Throwable ignored) { }
        String cur = prop(PROP_AP_ENTER);
        if (cur.startsWith("aa:")) aaConsumedEnter = cur;
    }



    public static void aaShortcut(Intent intent) {
        if (intent == null || !aaArmed) return;
        try {
            int reason = intent.getIntExtra(EXTRA_SHORTCUT_REASON, REASON_HWKEY);
            int restore = intent.getIntExtra(EXTRA_RESTOREMODE_REASON, 0);
            aaShortcutReason(reason, restore);
        } catch (Throwable ignored) { }
    }


    static void aaShortcutReason(int reason, int restoreReason) {
        if (!aaArmed) return;
        aaReason = reason;
        aaRestoreReason = restoreReason;
        aaAutoEnter = false;
        boolean auto = isAutoShortcutReason(reason, restoreReason);
        if (!auto && (reason == REASON_NONE || reason == REASON_MEDIAGATE) && consumeApEnter("aa")) {
            auto = true;
            aaAutoEnter = true;
            log("FirstPlay: aa auto-enter token consumed (reason=" + reason + ")");
        }
        if (!auto) {
            aaArmed = false;
            log("FirstPlay: aa disarm (reason=" + reason + ",r=" + restoreReason + ")");
        }
    }


    public static void aaModeChanged(int modeType) {
        int prev = aaLastMode;
        if (modeType > 0) aaLastMode = modeType;
        if (!aaArmed) return;
        if (modeType == MODE_AA) {
            aaEntered = true;
        } else if (modeType > 0 && (aaEntered || (prev > 0 && prev != modeType))) {
            boolean was = aaEntered;
            aaArmed = false;
            aaEntered = false;
            log("FirstPlay: aa disarm (" + (was ? "left-aa" : "other-mode") + " mode=" + modeType + ")");
        }
    }


    public static void aaPhoneFocus(int req) {
        if (req == AA_FOCUS_GAIN && aaArmed) {
            aaArmed = false;
            log("FirstPlay: aa disarm (phone-gain)");
        }
    }


    public static void aaUserMediaKey() {
        if (aaArmed) {
            aaArmed = false;
            log("FirstPlay: aa disarm (user-key)");
        }
    }






    public static boolean aaPlay(boolean play) {
        if (!play) return false;
        if (!aaArmed) return true;
        aaArmed = false;
        boolean autoEnter = aaAutoEnter;
        aaAutoEnter = false;

        if (!autoEnter && !isAutoShortcutReason(aaReason, aaRestoreReason)) return true;
        if (enabled()) {
            log("FirstPlay: aa suppress initial play=true -> false (reason=" + aaReason + ",r=" + aaRestoreReason + (autoEnter ? ",ap-enter" : "") + ")");
            return false;
        }
        return true;
    }




    public static void cpSessionStart() {
        cpEntered = false;
        cpAutoEnter = false;
        cpSeenStart = false;
        cpSeenMode = false;
        cpReason = -1;
        cpRestoreReason = 0;
        String cur = prop(PROP_AP_ENTER);
        if (cur.startsWith("cp:")) cpConsumedEnter = cur;
        cpArmed = enabled();
    }


    public static void cpSessionEnd() {
        cpArmed = false;
        cpEntered = false;
        cpLastMode = -1;
        cpAutoEnter = false;
        cpSeenStart = false;
        cpSeenMode = false;
        cpReason = -1;
        cpRestoreReason = 0;
        String cur = prop(PROP_AP_ENTER);
        if (cur.startsWith("cp:")) cpConsumedEnter = cur;
    }



    public static void cpStartCommand(Intent intent) {
        if (intent == null || !cpArmed) return;
        try {
            int reason = intent.getIntExtra(EXTRA_SHORTCUT_REASON, REASON_HWKEY);
            int restore = intent.getIntExtra(EXTRA_RESTOREMODE_REASON, 0);
            cpShortcutReason(reason, restore);
        } catch (Throwable ignored) { }
    }





    public static void cpModeChangedIntent(Intent intent) {
        if (intent == null || !cpArmed) return;
        try {
            int mode = intent.getIntExtra(EXTRA_MODE_TYPE, Integer.MIN_VALUE);
            int prev = intent.getIntExtra(EXTRA_PREV_MODE_TYPE, Integer.MIN_VALUE);
            int reason = intent.getIntExtra(EXTRA_SHORTCUT_REASON, Integer.MIN_VALUE);
            int restore = intent.getIntExtra(EXTRA_RESTOREMODE_REASON, 0);
            cpModeChangedWithMeta(mode, prev, reason, restore);
        } catch (Throwable ignored) { }
    }


    static void cpModeChangedWithMeta(int mode, int prev, int reason, int restore) {
        if (mode > 0) cpLastMode = mode;
        if (!cpArmed) return;
        if (mode == MODE_CP || mode == Integer.MIN_VALUE) {
            if (mode == MODE_CP) cpEntered = true;

            int effReason = (reason == Integer.MIN_VALUE && mode == MODE_CP) ? REASON_NONE : reason;
            if (effReason != Integer.MIN_VALUE) {
                if (cpSeenStart && !cpSeenMode) {
                    cpSeenMode = true;
                } else {
                    cpSeenMode = true;
                    cpApplyShortcut(effReason, restore);
                }
            }
            return;
        }
        if (mode > 0 && (cpEntered || (prev > 0 && prev != mode))) {
            boolean was = cpEntered;
            cpArmed = false;
            cpEntered = false;
            cpSeenStart = false;
            cpSeenMode = false;
            log("FirstPlay: cp disarm (" + (was ? "left-cp" : "other-mode") + " mode=" + mode + ")");
        }
    }


    static void cpShortcutReason(int reason, int restoreReason) {
        if (!cpArmed) return;
        if (!cpSeenStart && cpSeenMode && cpAutoEnter
                && (reason == REASON_NONE || reason == REASON_MEDIAGATE)
                && prop(PROP_AP_ENTER).equals(cpConsumedEnter)) {
            cpSeenStart = true;
            return;
        }
        cpSeenStart = true;
        cpSeenMode = false;
        cpApplyShortcut(reason, restoreReason);
    }

    private static void cpApplyShortcut(int reason, int restoreReason) {
        if (!cpArmed) return;
        cpReason = reason;
        cpRestoreReason = restoreReason;
        cpAutoEnter = false;
        boolean auto = isAutoShortcutReason(reason, restoreReason);
        if (!auto && (reason == REASON_NONE || reason == REASON_MEDIAGATE) && consumeApEnter("cp")) {
            auto = true;
            cpAutoEnter = true;
            log("FirstPlay: cp auto-enter token consumed (reason=" + reason + ")");
        }
        if (!auto) {
            cpArmed = false;
            cpSeenStart = false;
            cpSeenMode = false;
            log("FirstPlay: cp disarm (reason=" + reason + ",r=" + restoreReason + ")");
        }
    }


    public static void cpModeChanged(int modeType) {
        int prev = cpLastMode;
        if (modeType > 0) cpLastMode = modeType;
        if (!cpArmed) return;
        if (modeType == MODE_CP) {
            cpEntered = true;
        } else if (modeType > 0 && (cpEntered || (prev > 0 && prev != modeType))) {
            boolean was = cpEntered;
            cpArmed = false;
            cpEntered = false;
            cpSeenStart = false;
            cpSeenMode = false;
            log("FirstPlay: cp disarm (" + (was ? "left-cp" : "other-mode") + " mode=" + modeType + ")");
        }
    }


    public static void cpPlayStatus(int status) {
        if (status == CP_PLAY_STATUS_PLAYING && cpArmed) {
            cpArmed = false;
            log("FirstPlay: cp disarm (phone-playing)");
        }
    }


    public static void cpUserPlay() {
        if (cpArmed) {
            cpArmed = false;
            log("FirstPlay: cp disarm (user-key)");
        }
    }







    public static boolean cpBlockPlay(boolean immediate) {
        if (!immediate) return false;
        if (!cpArmed) return false;
        cpArmed = false;
        cpSeenStart = false;
        cpSeenMode = false;
        boolean autoEnter = cpAutoEnter;
        cpAutoEnter = false;

        if (!autoEnter && !isAutoShortcutReason(cpReason, cpRestoreReason)) return false;
        if (enabled()) {
            log("FirstPlay: cp suppress initial play (reason=" + cpReason + ",r=" + cpRestoreReason + (autoEnter ? ",ap-enter" : "") + ")");
            return true;
        }
        return false;
    }
}
