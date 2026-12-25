package com.jmk.hud;

import com.broadcom.bt.hfdevice.BluetoothHfDevice;
import com.hkmc.mode.ModeKeyListener;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * JVM unit tests for h41 HKMC_GPM additions:
 *  (1) HudDist 4,095m saturation fix (>= 1000m -> unit=1 0.1km)
 *  (2) UsbFilter 0xE0 Wireless Controller exclusion
 *  (4) AaProto wireless AAC-LC (7 gates), startRfcommNego single-pass, WirelessExplorer v14 fix
 *  (5) PhoneKey 500ms steering wheel CALL key pair gate + HFP monitor check
 */
public final class GpmH41Test {
    static int ok, bad;
    static final Map<String, String> P = new HashMap<String, String>();
    static long nowNs;

    static void check(String what, boolean cond) {
        if (cond) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    static boolean arrEq(int[] got, int a, int b, int c) {
        return got != null && got.length == 3 && got[0] == a && got[1] == b && got[2] == c;
    }

    static final class FakeBt {
        @SuppressWarnings("unused")
        private final BluetoothHfDevice obfuscatedProxy;
        FakeBt(BluetoothHfDevice p) { obfuscatedProxy = p; }
    }

    static final class FakeConnMgr {
        int sentCount;
        int lastKey;
        public void sessionSendKeyEvent(int key) { sentCount++; lastKey = key; }
    }

    static final class FakeModeMgr {
        boolean rearView;
        public boolean isRearViewOn() { return rearView; }
    }

    static final class FakeListener extends ModeKeyListener {
        int origCalls;
        int otherCallbacks;
        public void onKeyForService(int a, int f, int d, int k, int s, int m, int r, boolean h) { origCalls++; }
        public void onAllKeyForService(int a, int f, int d, int k, int s, int m, int r, boolean h) { otherCallbacks++; }
        public void onKeyLock(boolean b) { otherCallbacks++; }
    }

    static final class FakeService {
        @SuppressWarnings("unused")
        private final Object mBluetoothExplorer;
        private ModeKeyListener mModeKeyListener;
        private final FakeConnMgr mConnectionManager;
        private final FakeModeMgr mModeManager;
        boolean notActivated;
        boolean gpmMode = true;
        boolean gsaTerminated = true;
        int btCallStatus = 0;

        FakeService(Object bt) {
            this(bt, null, null, null);
        }

        FakeService(Object bt, ModeKeyListener l, FakeConnMgr cm, FakeModeMgr mm) {
            mBluetoothExplorer = bt;
            mModeKeyListener = l;
            mConnectionManager = cm;
            mModeManager = mm;
        }

        public boolean isGpmNotActivated() { return notActivated; }
        public boolean isCurrentGpmMode(boolean log) { return gpmMode; }
        public boolean isGSATerminated() { return gsaTerminated; }
        public int getBtCallStatusFromBluetoothExplorer() { return btCallStatus; }
    }

    public static void main(String[] args) throws Exception {
        HudDist.prop = new HudDist.Prop() { public String get(String k) { String v = P.get(k); return v == null ? "" : v; } };
        UsbFilter.prop = new UsbFilter.Prop() { public String get(String k) { String v = P.get(k); return v == null ? "" : v; } };
        AaProto.prop = new AaProto.Prop() { public String get(String k) { String v = P.get(k); return v == null ? "" : v; } };
        PhoneKey.prop = new PhoneKey.Prop() { public String get(String k) { String v = P.get(k); return v == null ? "" : v; } };
        PhoneKey.clock = new PhoneKey.Clock() { public long nanoTime() { return nowNs; } };

        testPropLengths();
        testHudDist();
        testUsbFilter();
        testAaProto();
        testPhoneKey();

        System.out.println("gpm-h41: " + ok + " ok, " + bad + " bad");
        System.exit(bad == 0 ? 0 : 1);
    }

    static void testPropLengths() throws Exception {
        String[] props = {
            HudDist.P_OFF,
            UsbFilter.P_E0_OFF,
            AaConn.P_NW_DPI_OFF,
            AaProto.P_AAC_OFF,
            AaProto.P_RFCOMM_ON,
            AaProto.P_WVER_OFF,
            PhoneKey.P_OFF
        };
        for (int i = 0; i < props.length; i++) {
            int len = props[i].getBytes("UTF-8").length;
            check("prop <= 31B: " + props[i] + " (" + len + "B)", len > 0 && len <= 31);
        }
    }

    static void testHudDist() {
        P.clear();
        // Default ON: metric >= 1000m converts to unit=1 (0.1km)
        check("dist 0m stays m", arrEq(HudDist.pack(0.0f, 0), 0, 0, 0));
        check("dist 999m stays m", arrEq(HudDist.pack(999.0f, 0), 0, 0, 999));
        check("dist 999.9m stays m", arrEq(HudDist.pack(999.9f, 0), 0, 0, 999));
        check("dist 1000m -> 1.0km (unit=1)", arrEq(HudDist.pack(1000.0f, 0), 1, 0, 1));
        check("dist 1050m -> 1.1km", arrEq(HudDist.pack(1050.0f, 0), 1, 1, 1));
        check("dist 1950m -> 2.0km (tenths carry)", arrEq(HudDist.pack(1950.0f, 0), 1, 0, 2));
        check("dist 4095m -> 4.1km (no 4095 saturation)", arrEq(HudDist.pack(4095.0f, 0), 1, 1, 4));
        check("dist 10000m -> 10.0km", arrEq(HudDist.pack(10000.0f, 0), 1, 0, 10));
        check("dist 5000000m -> 4095.9km ceiling", arrEq(HudDist.pack(5000000.0f, 0), 1, 9, 4095));
        // Invalid inputs
        check("dist -1m -> null", HudDist.pack(-1.0f, 0) == null);
        check("dist -100m -> null", HudDist.pack(-100.0f, 0) == null);
        check("dist NaN -> null", HudDist.pack(Float.NaN, 0) == null);
        check("dist +Inf -> null", HudDist.pack(Float.POSITIVE_INFINITY, 0) == null);
        check("unit -1 -> null", HudDist.pack(500.0f, -1) == null);
        check("unit 5 -> null", HudDist.pack(500.0f, 5) == null);
        // Non-meter units preserved
        check("unit=1 km 4.095 -> 4.1", arrEq(HudDist.pack(4.095f, 1), 1, 1, 4));
        check("unit=2 mi 1.95 -> 2.0", arrEq(HudDist.pack(1.95f, 2), 2, 0, 2));
        check("unit=3 ft 500 -> 500", arrEq(HudDist.pack(500.0f, 3), 3, 0, 500));
        check("unit=4 yd 5000 -> 4095", arrEq(HudDist.pack(5000.0f, 4), 4, 0, 4095));

        // Off-switch: exact stock/previous behavior
        P.put(HudDist.P_OFF, "1");
        check("off: 999m stays 999m", arrEq(HudDist.pack(999.0f, 0), 0, 0, 999));
        check("off: 1000m stays 1000m (unit=0)", arrEq(HudDist.pack(1000.0f, 0), 0, 0, 1000));
        check("off: 4095m stays 4095m (unit=0)", arrEq(HudDist.pack(4095.0f, 0), 0, 0, 4095));
        check("off: 10000m saturates at 4095m (unit=0)", arrEq(HudDist.pack(10000.0f, 0), 0, 0, 4095));
        check("off: -1m -> null", HudDist.pack(-1.0f, 0) == null);
        P.clear();
    }

    static void testUsbFilter() {
        P.clear();
        // Default ON: 0x08, 0x09, 0xE0 excluded
        check("usb 0x08 excluded", UsbFilter.isExcludedClass(0x08));
        check("usb 0x09 excluded", UsbFilter.isExcludedClass(0x09));
        check("usb 0xE0 excluded", UsbFilter.isExcludedClass(0xE0));
        check("usb 0xFF (AOA/ADB) phone", !UsbFilter.isExcludedClass(0xFF));
        check("usb 0x06 (MTP) phone", !UsbFilter.isExcludedClass(0x06));
        check("usb 0x02 (CDC) phone", !UsbFilter.isExcludedClass(0x02));
        check("usb [0xE0] not phone", UsbFilter.isNotPhone(new int[] { 0xE0 }));
        check("usb [0x08, 0xE0] not phone", UsbFilter.isNotPhone(new int[] { 0x08, 0xE0 }));
        check("usb [0x08, 0x09, 0xE0] not phone", UsbFilter.isNotPhone(new int[] { 0x08, 0x09, 0xE0 }));
        check("usb [0xE0, 0xFF] is phone", !UsbFilter.isNotPhone(new int[] { 0xE0, 0xFF }));
        check("usb empty/null false", !UsbFilter.isNotPhone(new int[0]) && !UsbFilter.isNotPhone(null));

        // Off-switch: 0xE0 no longer excluded, 0x08/0x09 remain excluded
        P.put(UsbFilter.P_E0_OFF, "1");
        check("off: usb 0x08 excluded", UsbFilter.isExcludedClass(0x08));
        check("off: usb 0x09 excluded", UsbFilter.isExcludedClass(0x09));
        check("off: usb 0xE0 NOT excluded", !UsbFilter.isExcludedClass(0xE0));
        check("off: usb [0xE0] treated as stock", !UsbFilter.isNotPhone(new int[] { 0xE0 }));
        check("off: usb [0x08, 0xE0] treated as stock", !UsbFilter.isNotPhone(new int[] { 0x08, 0xE0 }));
        check("off: usb [0x08, 0x09] still excluded", UsbFilter.isNotPhone(new int[] { 0x08, 0x09 }));
        P.clear();
    }

    static void testAaProto() {
        P.clear();
        AaProto.reset();

        // Fail-closed before allocation
        check("aac before alloc stays 14", AaProto.aacVersion(14) == 14);
        // Gate 3 alloc latches ON
        check("aac alloc 14 -> 15", AaProto.aacAllocVersion(14) == 15);
        // Remaining 6 gates follow latch
        check("aac follow gates 14 -> 15", AaProto.aacVersion(14) == 15);
        // Mid-session off-switch flip keeps latched session consistent through teardown
        P.put(AaProto.P_AAC_OFF, "1");
        check("aac mid-session flip stays 15 for teardown", AaProto.aacVersion(14) == 15);
        // Next session allocates with off-switch -> 14 across all gates
        check("aac off next alloc -> 14", AaProto.aacAllocVersion(14) == 14);
        check("aac off follow gates -> 14", AaProto.aacVersion(14) == 14);
        // Mid-session clear keeps OFF session safe (no NPE on null mAudioSinks_AAC)
        P.clear();
        check("aac mid-session clear stays 14 until next alloc", AaProto.aacVersion(14) == 14);
        // Stock >= 15 passthrough
        check("aac stock 15 stays 15", AaProto.aacVersion(15) == 15);
        check("aac stock 16 stays 16", AaProto.aacVersion(16) == 16);

        // startRfcommNego status <= 2 single-pass: opt-in only (default OFF to preserve main-thread initSession(2))
        P.clear();
        check("rfcomm default off: 0 -> 0", AaProto.rfcommStatus(0) == 0);
        check("rfcomm default off: 1 -> 1", AaProto.rfcommStatus(1) == 1);
        check("rfcomm default off: 2 -> 2", AaProto.rfcommStatus(2) == 2);
        check("rfcomm default off: 3 -> 3", AaProto.rfcommStatus(3) == 3);
        check("rfcomm default off: 4 -> 4", AaProto.rfcommStatus(4) == 4);
        P.put(AaProto.P_RFCOMM_ON, "1");
        check("rfcomm opt-in on: 0 -> 3", AaProto.rfcommStatus(0) == 3);
        check("rfcomm opt-in on: 1 -> 3", AaProto.rfcommStatus(1) == 3);
        check("rfcomm opt-in on: 2 -> 3", AaProto.rfcommStatus(2) == 3);
        check("rfcomm opt-in on: 3 -> 3", AaProto.rfcommStatus(3) == 3);
        check("rfcomm opt-in on: 4 -> 4", AaProto.rfcommStatus(4) == 4);

        // WirelessExplorer sendVersionRequestMessage v14 -> v15 branch
        P.clear();
        check("wver 14 -> 15", AaProto.wirelessVersion(14) == 15);
        check("wver 15 -> 15", AaProto.wirelessVersion(15) == 15);
        check("wver 16 -> 16", AaProto.wirelessVersion(16) == 16);
        P.put(AaProto.P_WVER_OFF, "1");
        check("wver off: 14 -> 14", AaProto.wirelessVersion(14) == 14);
        check("wver off: 15 -> 15", AaProto.wirelessVersion(15) == 15);
        P.clear();
    }

    static void testPhoneKey() {
        P.clear();
        PhoneKey.reset();
        Object L1 = new Object();
        Object L2 = new Object();
        FakeService svcOk = new FakeService(new FakeBt(new BluetoothHfDevice()));
        FakeService svcNoHfp = new FakeService(new FakeBt(null));
        FakeService svcNoBt = new FakeService(null);

        // HFP reflection detection
        check("hfp present -> true", PhoneKey.hasCallMonitor(svcOk));
        check("hfp null -> false", !PhoneKey.hasCallMonitor(svcNoHfp));
        check("bt explorer null -> false", !PhoneKey.hasCallMonitor(svcNoBt));
        check("service null -> false", !PhoneKey.hasCallMonitor(null));

        // Normal short taps (150ms, 499.999999ms)
        nowNs = 1000000000L;
        check("tap 150ms: DOWN ignored", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_DOWN, 0) == PhoneKey.RESULT_IGNORE);
        nowNs += 150000000L;
        check("tap 150ms: UP sends once", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_SEND);
        check("duplicate UP ignored", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_IGNORE);

        nowNs = 2000000000L;
        check("tap 499ms: DOWN", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_DOWN, 0) == PhoneKey.RESULT_IGNORE);
        nowNs += 499999999L;
        check("tap 499.999999ms: UP sends", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_SEND);

        // Exact 500ms boundary and > 500ms rejected
        nowNs = 3000000000L;
        PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_DOWN, 0);
        nowNs += 500000000L;
        check("exact 500ms rejected", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_IGNORE);

        nowNs = 4000000000L;
        PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_DOWN, 0);
        nowNs += 600000000L;
        check("600ms rejected", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_IGNORE);

        // Standalone UP, mismatched listener
        check("standalone UP rejected", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_IGNORE);
        nowNs = 5000000000L;
        PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_DOWN, 0);
        nowNs += 100000000L;
        check("mismatched listener rejected", PhoneKey.onIdleCallKey(L2, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_IGNORE);

        // Non-zero flags (long press 0x80 / canceled 0x20)
        nowNs = 6000000000L;
        PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_DOWN, 0);
        PhoneKey.onFlags(0x80);
        nowNs += 100000000L;
        check("onFlags(0x80) clears pending DOWN", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_IGNORE);

        nowNs = 7000000000L;
        PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_DOWN, 0);
        nowNs += 100000000L;
        check("UP with flags=0x20 rejected", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0x20) == PhoneKey.RESULT_IGNORE);

        // Missing HFP proxy rejected
        nowNs = 8000000000L;
        PhoneKey.onIdleCallKey(L1, svcNoHfp, PhoneKey.ACTION_DOWN, 0);
        nowNs += 100000000L;
        check("missing HFP proxy rejected", PhoneKey.onIdleCallKey(L1, svcNoHfp, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_IGNORE);

        // Session disconnect clears pending DOWN
        nowNs = 9000000000L;
        PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_DOWN, 0);
        PhoneKey.clear();
        nowNs += 100000000L;
        check("disconnect clear() rejects UP", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_IGNORE);

        // Off-switch returns RESULT_STOCK (-1)
        P.put(PhoneKey.P_OFF, "1");
        nowNs = 10000000000L;
        check("off: returns RESULT_STOCK (-1) on DOWN", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_DOWN, 0) == PhoneKey.RESULT_STOCK);
        check("off: returns RESULT_STOCK (-1) on UP", PhoneKey.onIdleCallKey(L1, svcOk, PhoneKey.ACTION_UP, 0) == PhoneKey.RESULT_STOCK);
        P.clear();

        // End-to-end ModeKeyListener wrapper (firmware-portable V039 $6 / V040 $7)
        PhoneKey.reset();
        P.put("ro.product.opt.stepofspec", "110");
        FakeListener orig = new FakeListener();
        FakeConnMgr cm = new FakeConnMgr();
        FakeModeMgr mm = new FakeModeMgr();
        FakeService fullSvc = new FakeService(new FakeBt(new BluetoothHfDevice()), orig, cm, mm);
        PhoneKey.wrapListener(fullSvc);
        check("wrapListener replaces field with Wrap", fullSvc.mModeKeyListener instanceof PhoneKey.Wrap);
        ModeKeyListener wrapped = fullSvc.mModeKeyListener;
        PhoneKey.wrapListener(fullSvc);
        check("wrapListener is idempotent", fullSvc.mModeKeyListener == wrapped);

        // Non-CALL keys and other callbacks delegate cleanly
        wrapped.onKeyForService(0, 0, 0, 0x108, 0, 0, 0, false);
        wrapped.onAllKeyForService(0, 0, 0, 5, 0, 0, 0, false);
        wrapped.onKeyLock(true);
        check("non-CALL key and callbacks delegated", orig.origCalls == 1 && orig.otherCallbacks == 2 && cm.sentCount == 0);

        // Short tap CALL (< 500ms) sends 0x10004 once
        nowNs = 20000000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_DOWN, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        nowNs += 200000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_UP, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        check("wrap short tap sends 0x10004 once", cm.sentCount == 1 && cm.lastKey == PhoneKey.KEYCODE_TEL);

        // Long press (>= 500ms) does not send 0x10004
        nowNs = 21000000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_DOWN, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        nowNs += 500000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_UP, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        check("wrap 500ms tap does not send", cm.sentCount == 1);

        // Rear camera active blocks 0x10004
        mm.rearView = true;
        nowNs = 22000000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_DOWN, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        nowNs += 100000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_UP, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        check("wrap rear camera blocks 0x10004", cm.sentCount == 1);
        mm.rearView = false;

        // Active BT call blocks 0x10004
        fullSvc.btCallStatus = 1;
        nowNs = 23000000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_DOWN, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        nowNs += 100000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_UP, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        check("wrap active call blocks 0x10004", cm.sentCount == 1);
        fullSvc.btCallStatus = 0;

        // audit D-09: the assistant is open: the stock's alone, on both sides of stepofspec 31
        for (String spec : new String[] { "110", "19" }) {
            P.put("ro.product.opt.stepofspec", spec);
            fullSvc.gsaTerminated = false;
            int o = orig.origCalls, sent = cm.sentCount;
            nowNs += 5000000000L;
            wrapped.onKeyForService(PhoneKey.ACTION_DOWN, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
            nowNs += 100000000L;
            wrapped.onKeyForService(PhoneKey.ACTION_UP, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
            check("assistant open, spec " + spec + ": the stock gets both, we send nothing", orig.origCalls == o + 2 && cm.sentCount == sent);
            nowNs += 5000000000L;
            wrapped.onKeyForService(PhoneKey.ACTION_DOWN, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
            fullSvc.gsaTerminated = true;   // the key closed it
            nowNs += 100000000L;
            wrapped.onKeyForService(PhoneKey.ACTION_UP, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
            check("assistant closed between down and up, spec " + spec + ": no half tap", cm.sentCount == sent);
            nowNs += 5000000000L;
            wrapped.onKeyForService(PhoneKey.ACTION_DOWN, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
            nowNs += 100000000L;
            wrapped.onKeyForService(PhoneKey.ACTION_UP, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
            check("assistant closed, spec " + spec + ": the next tap sends once, as before", cm.sentCount == sent + 1);
            cm.sentCount = sent;
        }
        P.put("ro.product.opt.stepofspec", "110");

        // Off-switch bypasses wrapper gate (no 0x10004 sent, delegates to stock)
        P.put(PhoneKey.P_OFF, "1");
        int beforeOrig = orig.origCalls;
        nowNs = 24000000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_DOWN, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        nowNs += 100000000L;
        wrapped.onKeyForService(PhoneKey.ACTION_UP, 0, 0, PhoneKey.KEYCODE_CALL, 0, 0, 0, false);
        check("wrap off-switch delegates to stock only", cm.sentCount == 1 && orig.origCalls == beforeOrig + 2);
        P.clear();
    }
}
