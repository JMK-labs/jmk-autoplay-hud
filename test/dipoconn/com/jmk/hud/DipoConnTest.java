package com.jmk.hud;

import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;

import android.os.Handler;

/**
 * JVM unit tests for {@link DipoConn} covering all 4 DiPO connection & audio fixes,
 * their off-switches (<= 31 UTF-8 bytes), and state-machine edge cases.
 */
public final class DipoConnTest {
    private static int ok;
    private static int bad;

    private static final class FakeEnv implements DipoConn.Env {
        long t;
        final Map<String, String> props = new HashMap<String, String>();

        public long now() { return t; }

        public String prop(String key) {
            String v = props.get(key);
            return v == null ? "" : v;
        }
    }

    private static final class FakeFbOps implements DipoConn.FallbackOps {
        boolean dispatchResult = true;
        boolean dispatchThrows;
        boolean scheduleResult = true;
        int stopCalls;
        int scheduleCalls;
        long lastDelayMs = -1L;
        Runnable scheduledTask;
        int clearCalls;
        Object lastClearTarget;
        long lastClearGen = Long.MIN_VALUE;
        int status4Calls; // must remain 0 in every test

        public boolean dispatchStopDipo() {
            stopCalls++;
            if (dispatchThrows) throw new RuntimeException("boom");
            return dispatchResult;
        }

        public boolean scheduleTimeout(Handler worker, long delayMs, Runnable task) {
            scheduleCalls++;
            lastDelayMs = delayMs;
            scheduledTask = task;
            return scheduleResult;
        }

        public void clearDisconnectRequested(Object target, long gen) {
            clearCalls++;
            lastClearTarget = target;
            lastClearGen = gen;
        }
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL  " + name);
        }
    }

    private static FakeEnv setup() {
        DipoConn.resetForTest();
        FakeEnv env = new FakeEnv();
        env.t = 10000L;
        DipoConn.env = env;
        return env;
    }

    private static void testPropLengths() {
        Charset utf8 = Charset.forName("UTF-8");
        String[] keys = { DipoConn.P_FB_OFF, DipoConn.P_C4_OFF, DipoConn.P_UR_OFF, DipoConn.P_AU_OFF };
        for (int i = 0; i < keys.length; i++) {
            int len = keys[i].getBytes(utf8).length;
            check("prop <= 31B: " + keys[i] + " (" + len + "B)", len <= 31 && keys[i].startsWith("persist.gen5w.hud."));
        }
    }

    private static void testItem1DisconnectFallback() {
        // 1a. Off-switch preserves legacy behavior
        FakeEnv env = setup();
        FakeFbOps ops = new FakeFbOps();
        DipoConn.fbOps = ops;
        env.props.put(DipoConn.P_FB_OFF, "1");
        check("fb off-switch ignores 0x11", !DipoConn.onDisconnectError(1L, 0x11, null, "owner"));
        check("fb off-switch no stopDipo", ops.stopCalls == 0 && ops.scheduleCalls == 0 && DipoConn.fallbackState() == DipoConn.FB_IDLE);

        // 1b. Strictly 0x11 (NOT_INITIALIZED) only
        env = setup();
        ops = new FakeFbOps();
        DipoConn.fbOps = ops;
        int[] others = { -1, 0x00, 0x01, 0x0f, 0x10, 0x12 };
        for (int i = 0; i < others.length; i++) {
            check("fb ignores rc=" + others[i], !DipoConn.onDisconnectError(1L, others[i], null, "owner"));
        }
        check("fb non-0x11 zero dispatches", ops.stopCalls == 0 && DipoConn.fallbackState() == DipoConn.FB_IDLE);

        // 1c. 0x11 happy path: STOP_DIPO dispatched once, finalized arrives before 3s timeout, late timer is no-op
        env = setup();
        ops = new FakeFbOps();
        DipoConn.fbOps = ops;
        check("fb 0x11 dispatches", DipoConn.onDisconnectError(7L, 0x11, null, "ownerA"));
        check("fb 0x11 state pending + 3000ms timer",
                ops.stopCalls == 1 && ops.scheduleCalls == 1 && ops.lastDelayMs == 3000L
                        && DipoConn.fallbackState() == DipoConn.FB_PENDING);
        // Duplicate 0x11 while pending does NOT retry
        check("fb duplicate while pending blocked", !DipoConn.onDisconnectError(7L, 0x11, null, "ownerA"));
        check("fb stopCalls still 1", ops.stopCalls == 1);
        env.t += 400L;
        DipoConn.onDisconnectFinalized();
        check("fb finalized transitions state", DipoConn.fallbackState() == DipoConn.FB_FINALIZED);
        // Firing stale timer after finalized must do nothing
        ops.scheduledTask.run();
        check("fb stale timer after finalized is no-op", ops.clearCalls == 0 && ops.status4Calls == 0);

        // 1d. 0x11 timeout path (3000ms): safe-exit clears disconnectRequested, NO fake status=4, 1-shot blocks retry on same gen
        env = setup();
        ops = new FakeFbOps();
        DipoConn.fbOps = ops;
        Object owner = new Object();
        check("fb timeout start", DipoConn.onDisconnectError(9L, 0x11, null, owner));
        env.t += 3000L;
        ops.scheduledTask.run();
        check("fb timed out clears disconnectRequested once without status=4",
                DipoConn.fallbackState() == DipoConn.FB_TIMED_OUT
                        && ops.clearCalls == 1 && ops.lastClearTarget == owner && ops.lastClearGen == 9L
                        && ops.status4Calls == 0);
        // Retry on same generation is refused (1-shot)
        check("fb 1-shot blocks second attempt on same gen", !DipoConn.onDisconnectError(9L, 0x11, null, owner));
        check("fb 1-shot stopCalls remains 1", ops.stopCalls == 1);
        // New generation / reset allows 1-shot again
        DipoConn.onDisconnectReset();
        check("fb after reset allows new gen", DipoConn.onDisconnectError(10L, 0x11, null, owner));
        check("fb stopCalls now 2", ops.stopCalls == 2);

        // 1e. Dispatch failure / exception -> safe exit, no timer, no retry on same gen
        env = setup();
        ops = new FakeFbOps();
        ops.dispatchResult = false;
        DipoConn.fbOps = ops;
        check("fb dispatch false returns false", !DipoConn.onDisconnectError(20L, 0x11, null, owner));
        check("fb dispatch false state failed, no timer",
                DipoConn.fallbackState() == DipoConn.FB_FAILED && ops.scheduleCalls == 0);
        ops.dispatchResult = true;
        check("fb dispatch fail still consumes 1-shot for same gen", !DipoConn.onDisconnectError(20L, 0x11, null, owner));

        env = setup();
        ops = new FakeFbOps();
        ops.dispatchThrows = true;
        DipoConn.fbOps = ops;
        check("fb dispatch throws returns false safely", !DipoConn.onDisconnectError(21L, 0x11, null, owner));
        check("fb dispatch throws state failed", DipoConn.fallbackState() == DipoConn.FB_FAILED && ops.scheduleCalls == 0);

        // 1f. Timer schedule failure -> safe exit
        env = setup();
        ops = new FakeFbOps();
        ops.scheduleResult = false;
        DipoConn.fbOps = ops;
        check("fb schedule fail returns false", !DipoConn.onDisconnectError(22L, 0x11, null, owner));
        check("fb schedule fail state failed", DipoConn.fallbackState() == DipoConn.FB_FAILED);
    }

    private static void testItem2Comp4Guard() {
        String mac = "AA:BB:CC:DD:EE:FF";

        // 2a. Off-switch preserves exact legacy behavior
        FakeEnv env = setup();
        env.props.put(DipoConn.P_C4_OFF, "1");
        DipoConn.onSppAttachStart(mac);
        env.t += 100L;
        check("c4 off-switch accepts early disconnected(4)", DipoConn.shouldAcceptComp4Disconnect(true, mac));
        check("c4 off-switch onSppDown skips detach when sSession=false", !DipoConn.shouldSendDetachOnSppDown(false, mac));
        check("c4 off-switch connected(4) does not restore",
                DipoConn.onComp4Connected(mac, false, false, false, false, true, true) == null);

        // 2b. Callout.openThen in-flight protection (even at t=6000ms before BT_ATTACHED is sent)
        env = setup();
        int ep1 = DipoConn.onSppAttachStart(mac);
        check("c4 epoch incremented", ep1 == 1 && DipoConn.comp4Epoch() == 1);
        env.t += 6000L;
        check("c4 late disconnected(4) guarded while attach in-flight", !DipoConn.shouldAcceptComp4Disconnect(true, mac));
        // Safety cap at 10000ms expires stale in-flight
        env.t += 4000L;
        check("c4 in-flight expires at 10000ms cap", DipoConn.shouldAcceptComp4Disconnect(true, mac));

        // 2c. 5-second post-attach protection window starts fresh when BT_ATTACHED is sent
        env = setup();
        DipoConn.onSppAttachStart(mac);
        env.t += 3000L;
        DipoConn.onBtAttachSent(mac);
        env.t += 4999L;
        check("c4 guarded at 4999ms after BT_ATTACHED", !DipoConn.shouldAcceptComp4Disconnect(true, mac));
        env.t += 1L; // 5000ms exact
        check("c4 accepted at 5000ms after BT_ATTACHED", DipoConn.shouldAcceptComp4Disconnect(true, mac));

        // 2d. Idempotent BT_DETACHED on onSppDown after disconnected(4) cleared sSession
        check("c4 idempotent BT_DETACHED fires once even when sSession=false",
                DipoConn.shouldSendDetachOnSppDown(false, mac));
        check("c4 second onSppDown does not double-send BT_DETACHED",
                !DipoConn.shouldSendDetachOnSppDown(false, mac));

        // 2e. Normal onSppDown with sSession=true sends detach once, second call does not
        env = setup();
        DipoConn.onSppAttachStart(mac);
        DipoConn.onBtAttachSent(mac);
        check("c4 normal onSppDown sends detach", DipoConn.shouldSendDetachOnSppDown(true, mac));
        check("c4 repeat onSppDown no-op", !DipoConn.shouldSendDetachOnSppDown(false, mac));

        // 2f. No attach started (e.g., USB active skipped attach) -> no spurious detach
        env = setup();
        check("c4 no attach -> no detach", !DipoConn.shouldSendDetachOnSppDown(false, mac));

        // 2g. connected(4) BTCM-verified restore when sSession=false
        env = setup();
        DipoConn.onSppAttachStart(mac);
        DipoConn.onBtAttachSent(mac);
        env.t += 6000L;
        check("c4 late disc after 6s accepted", DipoConn.shouldAcceptComp4Disconnect(true, mac));
        int beforeEp = DipoConn.comp4Epoch();
        String restored = DipoConn.onComp4Connected(mac, false, false, false, false, true, true);
        check("c4 connected(4) restores sSession via BTCM", mac.equals(restored));
        check("c4 connected(4) bumps epoch & marks connectedEpoch",
                DipoConn.comp4Epoch() == beforeEp + 1 && DipoConn.comp4ConnectedEpoch() == DipoConn.comp4Epoch());
        // Fresh 5s guard window protects restored session
        env.t += 1000L;
        check("c4 restored session protected for 5s", !DipoConn.shouldAcceptComp4Disconnect(true, mac));

        // 2h. connected(4) negative cases
        env = setup();
        check("c4 conn skip when btcmSppUp=false",
                DipoConn.onComp4Connected(mac, false, false, false, false, true, false) == null);
        check("c4 conn skip when curSession=true",
                DipoConn.onComp4Connected(mac, true, false, false, false, true, true) == null);
        check("c4 conn skip when usb=true",
                DipoConn.onComp4Connected(mac, false, true, false, false, true, true) == null);
        check("c4 conn skip when cpWireless=true",
                DipoConn.onComp4Connected(mac, false, false, true, false, true, true) == null);
        check("c4 conn skip when cpClient=true",
                DipoConn.onComp4Connected(mac, false, false, false, true, true, true) == null);
        check("c4 conn skip when bridge disabled",
                DipoConn.onComp4Connected(mac, false, false, false, false, false, true) == null);
        check("c4 conn skip when serial not MAC",
                DipoConn.onComp4Connected("NOT_A_MAC", false, false, false, false, true, true) == null);

        // 2i. onBtAttachAborted with sessionCleared=true prevents spurious detach
        env = setup();
        DipoConn.onSppAttachStart(mac);
        DipoConn.onBtAttachAborted(mac, true);
        check("c4 aborted attach clears btAttached", !DipoConn.shouldSendDetachOnSppDown(false, mac));
    }

    private static void testItem3ResetUsbBypass() {
        // 3a. Off-switch preserves stock resetUSB
        FakeEnv env = setup();
        env.props.put(DipoConn.P_UR_OFF, "1");
        check("ur off-switch never bypasses", !DipoConn.shouldBypassResetUsb(false, true, true));

        // 3b. Wired CarPlay (sUsb=true) ALWAYS preserved 100%
        env = setup();
        check("ur wired usb=true wireless=false -> stock", !DipoConn.shouldBypassResetUsb(true, false, false));
        check("ur wired usb=true wireless=true -> stock", !DipoConn.shouldBypassResetUsb(true, true, false));
        check("ur wired usb=true client=true -> stock", !DipoConn.shouldBypassResetUsb(true, false, true));

        // 3c. Wireless CarPlay active (sUsb=false) -> bypassed
        check("ur wireless cpWireless=true -> bypass", DipoConn.shouldBypassResetUsb(false, true, false));
        check("ur wireless cpClient=true -> bypass", DipoConn.shouldBypassResetUsb(false, false, true));
        check("ur wireless both true -> bypass", DipoConn.shouldBypassResetUsb(false, true, true));

        // 3d. Idle (neither wired nor wireless) -> stock
        check("ur idle -> stock", !DipoConn.shouldBypassResetUsb(false, false, false));
    }

    private static void testItem4AudioSilenceGuard() {
        // 4a. Off-switch preserves stock audio behavior
        FakeEnv env = setup();
        env.props.put(DipoConn.P_AU_OFF, "1");
        check("au off-switch defer -> none", DipoConn.audioPlay(false, 2, true, false, false) == DipoConn.AUDIO_ACT_NONE);
        check("au off-switch immediate -> none", DipoConn.audioPlay(true, 2, true, false, false) == DipoConn.AUDIO_ACT_NONE);
        check("au off-switch modeCheck -> none", DipoConn.audioModeCheck(2, false, false) == DipoConn.AUDIO_ACT_NONE);

        // 4b. Immediate Play with MainAudio=2 (Accessory) -> release + explicit play + handled
        env = setup();
        int act = DipoConn.audioPlay(true, 2, true, false, false);
        check("au immediate MainAudio=2 -> release+play+handled",
                act == (DipoConn.AUDIO_ACT_RELEASE | DipoConn.AUDIO_ACT_PLAY | DipoConn.AUDIO_ACT_HANDLED));

        // 4c. Deferred Play k(false) with MainAudio=2 -> release, then 500ms later k(true) with MainAudio=1 & stale musicPlaying=true -> explicit play!
        env = setup();
        check("au defer MainAudio=2 -> release",
                DipoConn.audioPlay(false, 2, true, false, false) == DipoConn.AUDIO_ACT_RELEASE);
        env.t += 500L;
        check("au follow-up k(true) MainAudio=1 stale playing=true -> explicit play",
                DipoConn.audioPlay(true, 1, true, false, false) == (DipoConn.AUDIO_ACT_PLAY | DipoConn.AUDIO_ACT_HANDLED));
        // Second k(true) after disarmed -> stock
        check("au disarmed next k(true) -> stock",
                DipoConn.audioPlay(true, 1, true, false, false) == DipoConn.AUDIO_ACT_NONE);

        // 4d. Deferred Play arm expires after 3000ms
        env = setup();
        check("au defer arm", DipoConn.audioPlay(false, 2, false, false, false) == DipoConn.AUDIO_ACT_RELEASE);
        env.t += 3001L;
        check("au expired arm -> stock", DipoConn.audioPlay(true, 1, true, false, false) == DipoConn.AUDIO_ACT_NONE);

        // 4e. onAudioSessionEnd clears armed flag
        env = setup();
        DipoConn.audioPlay(false, 2, false, false, false);
        DipoConn.onAudioSessionEnd();
        env.t += 500L;
        check("au session end disarms", DipoConn.audioPlay(true, 1, true, false, false) == DipoConn.AUDIO_ACT_NONE);

        // 4f. MainAudio != 2 without prior release -> stock
        env = setup();
        check("au defer MainAudio=1 -> stock", DipoConn.audioPlay(false, 1, false, false, false) == DipoConn.AUDIO_ACT_NONE);
        check("au immediate MainAudio=1 -> stock", DipoConn.audioPlay(true, 1, false, false, false) == DipoConn.AUDIO_ACT_NONE);
        check("au immediate MainAudio=0 -> stock", DipoConn.audioPlay(true, 0, false, false, false) == DipoConn.AUDIO_ACT_NONE);

        // 4g. Siri or phone call active -> never interfere
        env = setup();
        check("au siri active -> none", DipoConn.audioPlay(true, 2, false, true, false) == DipoConn.AUDIO_ACT_NONE);
        check("au calling active -> none", DipoConn.audioPlay(true, 2, false, false, true) == DipoConn.AUDIO_ACT_NONE);
        check("au modeCheck siri -> none", DipoConn.audioModeCheck(2, true, false) == DipoConn.AUDIO_ACT_NONE);
        check("au modeCheck calling -> none", DipoConn.audioModeCheck(2, false, true) == DipoConn.AUDIO_ACT_NONE);

        // 4h. audioModeCheck with MainAudio=2 -> release; MainAudio=1 -> none
        env = setup();
        check("au modeCheck MainAudio=2 -> release", DipoConn.audioModeCheck(2, false, false) == DipoConn.AUDIO_ACT_RELEASE);
        check("au modeCheck MainAudio=1 -> none", DipoConn.audioModeCheck(1, false, false) == DipoConn.AUDIO_ACT_NONE);
    }

    public static void main(String[] args) {
        testPropLengths();
        testItem1DisconnectFallback();
        testItem2Comp4Guard();
        testItem3ResetUsbBypass();
        testItem4AudioSilenceGuard();
        System.out.println("DipoConnTest: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }
}
