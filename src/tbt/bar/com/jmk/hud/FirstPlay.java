package com.jmk.hud;

import android.content.Intent;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * 1.0.4 (2026-12-29; 154412 + 190936 audit fixes): "처음 연결 시 음악 재생 끄기" (root-cause, live ON/OFF, zero timers/threads/listeners).
 *
 * <p>Hooked directly at the stock decision sites:
 * <ul>
 *   <li>Android Auto ({@code HKMC_GPM}): {@code GalReceiverService.onStartMusicCommand(ZZ)} flips
 *       {@code play = false} ONLY on an auto-triggered initial mode transition of a connection so
 *       {@code SubHandler MSG_MUSIC_PLAY(4)} is never scheduled, while preserving {@code requestAudioFocus()}
 *       and {@code view} (screen switch).</li>
 *   <li>CarPlay ({@code HKMC_DiPO}): {@code DipoService.k(Z)} ({@code "play() isImmediatelyPlay : "})
 *       returns early on {@code immediate == true} ONLY on an auto-triggered initial mode transition
 *       (letting {@code k(false)} schedule {@code HANDLER_MESSAGE_PLAY(3)} 500ms later so shortcut/mode
 *       intents and play-status updates always arrive first).</li>
 * </ul>
 *
 * <p>Verified stock {@code ModeConstants$ShortcutReason} + {@code ModeConstants$RestoreModeReason} +
 * {@code ModeManagerService$ModeChanger.generateShortcutIntent} ({@code ModeManagerService$ModeChanger.smali:1997-2364}):
 * <ul>
 *   <li>Blocked (auto-triggered): {@code 1} ({@code BOOTLASTMODE}), {@code 2} ({@code MEDIAINSERTION}),
 *       {@code 4} ({@code RESTOREMODE}) when {@code restoreReason != 5} ({@code CALLEND}),
 *       {@code 5} ({@code RESTOREMODE_POWER}) ONLY when {@code restoreReason == 4} ({@code ACCON}, rewritten from {@code 0xd}),
 *       {@code 7} ({@code RESTOREMODE_DEFAULTSOUNDFINISH}), and raw {@code 0xd} ({@code RESTOREMODE_ACCON}).</li>
 *   <li>AutoPlay's own auto-enter / back-after-reverse ({@code SopsHost.enterScreen} -> {@code launchMode}):
 *       writes a monotonic one-shot token to volatile RAM property {@link #PROP_AP_ENTER} ({@code "aa:<seq>"} or
 *       {@code "cp:<seq>"}), consumed once on that single {@code NONE(0)}/{@code MEDIAGATE(9)} entry so AutoPlay's
 *       {@code s_enter} is suppressed while widget ({@code launchModeByWidget}) and user taps are NEVER blocked.</li>
 *   <li>Allowed + immediate disarm: user power key ({@code 0xc -> (5,3) POWERON}), MODE key / {@code handleAvOn}
 *       ({@code 0xb -> (5,2) AVON}), {@code 3} ({@code HWKEY}), {@code 6} ({@code HWKEY_MODE}),
 *       {@code 9} ({@code MEDIAGATE}, without AutoPlay enter token), {@code 0} ({@code NONE}, without AutoPlay token),
 *       {@code (4,5)} ({@code CALLEND}), CarPlay VR ({@code runVRMediaCommand -> cpUserPlay}), and every unknown reason.</li>
 * </ul>
 *
 * <p>Pure event/state disarm (zero timers): never arms when OFF at session start; disarms on first suppressed play,
 * any user/non-auto shortcut reason, any genuine mode change to a non-projection mode (even if user never entered
 * projection), leaving projection after entering, phone already playing / GAIN(1), explicit user/VR play, or disconnect.
 */
public final class FirstPlay {
    private FirstPlay() { }

    /** User switch set by lp-settings.sh from config first_play_off=1 (default OFF; 26B <= 31B KitKat limit). */
    public static final String PROP_ON = "persist.gen5w.ap.fplay.off";
    /** Server kill-switch set by lp-settings.sh when hud_first_play=0 (default ON; 27B <= 31B KitKat limit). */
    public static final String PROP_KILL = "persist.gen5w.hud.fplay.off";
    /** Volatile RAM-only one-shot token set by AutoPlay SopsHost.enterScreen right before launchMode ("aa:<seq>" / "cp:<seq>"; 16B <= 31B). */
    public static final String PROP_AP_ENTER = "sys.jmk.ap.enter";

    private static final String EXTRA_SHORTCUT_REASON = "com.hkmc.mode.EXTRA_SHORTCUT_REASON";
    private static final String EXTRA_RESTOREMODE_REASON = "com.hkmc.mode.EXTRA_RESTOREMODE_REASON";
    private static final String EXTRA_MODE_TYPE = "com.hkmc.mode.EXTRA_MODE_TYPE";
    private static final String EXTRA_PREV_MODE_TYPE = "com.hkmc.mode.EXTRA_PREV_MODE_TYPE";

    static final int MODE_CP = 0x73;   // 115 (DipoService.smali:4836)
    static final int MODE_AA = 0x74;   // 116 (GalReceiverService$4)

    // Exact ModeConstants$ShortcutReason constants (stock automotive/com/hkmc/mode/ModeConstants$ShortcutReason.smali)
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

    // Exact ModeConstants$RestoreModeReason constants (stock automotive/com/hkmc/mode/ModeConstants$RestoreModeReason.smali)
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

    // JVM unit-test harness fields (untouched on car when testMode == false; zero extra inner classes).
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

    /**
     * Exact auto-only blocklist from stock ModeConstants$ShortcutReason & ModeManagerService$ModeChanger.
     * Returns true ONLY for proven stock auto-triggered transitions; every user/ambiguous/unknown reason returns false.
     */
    static boolean isAutoShortcutReason(int reason, int restoreReason) {
        switch (reason) {
            case REASON_BOOTLASTMODE:                  // 1
            case REASON_MEDIAINSERTION:                // 2
            case REASON_RESTOREMODE_DEFAULTSOUNDFINISH: // 7
            case REASON_RESTOREMODE_ACCON:             // 0xd (restore mode)
                return true;
            case REASON_RESTOREMODE:                   // 4: auto EXCEPT restore==5 (rewritten 0xa CALLEND)
                return restoreReason != RESTORE_CALLEND;
            case REASON_RESTOREMODE_POWER:             // 5: ONLY restore==4 (ACCON, rewritten from 0xd) is auto; 3=POWERON (power key) & 2=AVON (MODE/handleAvOn) allow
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

    /** Live check on every transition (never cached): ON iff user enabled and server kill-switch is not 1. */
    public static boolean enabled() {
        return !"1".equals(prop(PROP_KILL)) && "1".equals(prop(PROP_ON));
    }

    // ---------------------------------------------------------------- Android Auto (HKMC_GPM)

    /** GalReceiverService.onConnected(): arm ONLY when enabled (190936 #7) and mark any leftover stale enter token consumed (211834 #3; SessionOps.enterScreen always runs after onConnected). */
    public static void aaSessionStart() {
        aaEntered = false;
        aaAutoEnter = false;
        aaReason = -1;
        aaRestoreReason = 0;
        String cur = prop(PROP_AP_ENTER);
        if (cur.startsWith("aa:")) aaConsumedEnter = cur;
        aaArmed = enabled();
    }

    /** GalReceiverService.onDisconnected / startSessionDisconnected: clear latch & consume any leftover enter token. */
    public static void aaSessionEnd() {
        aaArmed = false;
        aaEntered = false;
        aaAutoEnter = false;
        aaReason = -1;
        aaRestoreReason = 0;
        String cur = prop(PROP_AP_ENTER);
        if (cur.startsWith("aa:")) aaConsumedEnter = cur;
    }

    /** GalReceiverService.receiveShortcutFromModeManager(Intent): allow+disarm on any non-auto shortcut reason.
     *  Audit B7: stock GalReceiverService.smali:5509,5532 defaults missing EXTRA_SHORTCUT_REASON to 3 (HWKEY = user-initiated). */
    public static void aaShortcut(Intent intent) {
        if (intent == null || !aaArmed) return;
        try {
            int reason = intent.getIntExtra(EXTRA_SHORTCUT_REASON, REASON_HWKEY);
            int restore = intent.getIntExtra(EXTRA_RESTOREMODE_REASON, 0);
            aaShortcutReason(reason, restore);
        } catch (Throwable ignored) { }
    }

    /** Pure helper for JVM unit tests (same logic as aaShortcut(Intent)). */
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

    /** GalReceiverService$4.onModeChanged(I): tracks last mode even before connect; entering AA marks entered; leaving AA or genuinely switching between two different non-AA modes disarms (190936 #6 + 211834 #4, zero timer). */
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

    /** AudioFocusManager.onAudioFocusRequest(int): disarm when phone itself requests permanent GAIN (1). */
    public static void aaPhoneFocus(int req) {
        if (req == AA_FOCUS_GAIN && aaArmed) {
            aaArmed = false;
            log("FirstPlay: aa disarm (phone-gain)");
        }
    }

    /** GalReceiverService$RemoteCommandHandler.handleMessage: disarm on explicit user media key. */
    public static void aaUserMediaKey() {
        if (aaArmed) {
            aaArmed = false;
            log("FirstPlay: aa disarm (user-key)");
        }
    }

    /**
     * GalReceiverService.onStartMusicCommand(view, play) root hook: returns the effective {@code play} flag.
     * Flips {@code true -> false} ONLY on an auto-triggered first initial transition while armed and live-enabled,
     * preventing {@code SubHandler MSG_MUSIC_PLAY(4)} from ever being scheduled.
     */
    public static boolean aaPlay(boolean play) {
        if (!play) return false;
        if (!aaArmed) return true;
        aaArmed = false;
        boolean autoEnter = aaAutoEnter;
        aaAutoEnter = false;
        // Audit B7 (PROCESS-FLOWS 6z.13): -1 (no shortcut reason seen) and unknown reasons are ALLOWED so user-initiated IPC/shortcut paths are never blocked.
        if (!autoEnter && !isAutoShortcutReason(aaReason, aaRestoreReason)) return true;
        if (enabled()) {
            log("FirstPlay: aa suppress initial play=true -> false (reason=" + aaReason + ",r=" + aaRestoreReason + (autoEnter ? ",ap-enter" : "") + ")");
            return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- CarPlay (HKMC_DiPO)

    /** e/m.onSessionCreated(): arm ONLY when enabled (190936 #7) and mark any leftover stale enter token consumed (211834 #3; SessionOps.enterScreen always runs after onSessionCreated). */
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

    /** e/m.onSessionFailed / onSessionFinalized: clear latch & consume any leftover enter token. */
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

    /** DipoService.onStartCommand(Intent,int,int): record shortcut/restore reason; disarm on any non-auto reason.
     *  Audit B7: stock DipoService.smali:59258-59262 defaults missing EXTRA_SHORTCUT_REASON to 3 (HWKEY = user-initiated). */
    public static void cpStartCommand(Intent intent) {
        if (intent == null || !cpArmed) return;
        try {
            int reason = intent.getIntExtra(EXTRA_SHORTCUT_REASON, REASON_HWKEY);
            int restore = intent.getIntExtra(EXTRA_RESTOREMODE_REASON, 0);
            cpShortcutReason(reason, restore);
        } catch (Throwable ignored) { }
    }

    /**
     * DipoService onMode_changed(Intent) (a/d): 190936 #4/#6: check EXTRA_MODE_TYPE BEFORE applying shortcut reason
     * so another mode's (e.g. radio's) reason=0 never disarms CarPlay; genuine switch to another mode disarms.
     */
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

    /** Pure helper for JVM unit tests (same logic as cpModeChangedIntent(Intent)). 211834 #1: paired MODE_CHANGED(0x73) of the same entry does not overturn an onStartCommand judgment. */
    static void cpModeChangedWithMeta(int mode, int prev, int reason, int restore) {
        if (mode > 0) cpLastMode = mode;
        if (!cpArmed) return;
        if (mode == MODE_CP || mode == Integer.MIN_VALUE) {
            if (mode == MODE_CP) cpEntered = true;
            // Audit B7: stock DipoService onMode_changed (4871/23222) defaults missing EXTRA_SHORTCUT_REASON to 0 (REASON_NONE).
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

    /** Pure helper for JVM unit tests (same logic as cpStartCommand shortcut check). 211834 #1: preserves AutoPlay judgment if MODE_CHANGED(0x73) arrived first for this same entry; any new onStartCommand re-evaluates. */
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

    /** bb.onModeChanged(I): audit B8: tracks last mode even before connect; entering CP marks entered; leaving CP or genuinely switching between two different non-CP modes disarms (same as aaModeChanged, zero timer). */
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

    /** DipoService onMediaReceivePlayStatus(status, ...): disarm if iPhone is already playing (1). */
    public static void cpPlayStatus(int status) {
        if (status == CP_PLAY_STATUS_PLAYING && cpArmed) {
            cpArmed = false;
            log("FirstPlay: cp disarm (phone-playing)");
        }
    }

    /** DipoService user Play button & runVRMediaCommand (190936 #5): disarm on explicit user / VR Play. */
    public static void cpUserPlay() {
        if (cpArmed) {
            cpArmed = false;
            log("FirstPlay: cp disarm (user-key)");
        }
    }

    /**
     * DipoService.k(Z)V ("play() isImmediatelyPlay : ") root hook:
     * when {@code immediate == false}, returns {@code false} so the 500ms handler runs normally (letting
     * shortcut/mode intents and play-status updates settle first); when {@code immediate == true},
     * suppresses ONLY an armed auto-triggered initial play while live-enabled, and disarms one-shot.
     */
    public static boolean cpBlockPlay(boolean immediate) {
        if (!immediate) return false;
        if (!cpArmed) return false;
        cpArmed = false;
        cpSeenStart = false;
        cpSeenMode = false;
        boolean autoEnter = cpAutoEnter;
        cpAutoEnter = false;
        // Audit B7 (PROCESS-FLOWS 6z.13): -1 (no shortcut reason seen) and unknown reasons are ALLOWED so user-initiated paths are never blocked.
        if (!autoEnter && !isAutoShortcutReason(cpReason, cpRestoreReason)) return false;
        if (enabled()) {
            log("FirstPlay: cp suppress initial play (reason=" + cpReason + ",r=" + cpRestoreReason + (autoEnter ? ",ap-enter" : "") + ")");
            return true;
        }
        return false;
    }
}
