package com.jmk.hud;

import java.util.ArrayList;
import java.util.List;

/**
 * JVM unit tests for {@link GpmBtRereg} (Issue #61 4b: idempotent BT HFP callback re-registration).
 * Covers both orchestration logic ({@link FakeOps}) AND real {@link GpmBtRereg.AndroidOps} reflection
 * against a stock-ordered fake {@code BluetoothHfDevice} (Audit H1, H2, M1, M2, M3, LOW).
 */
public final class GpmBtReregTest {
    private static int ok, bad;

    private static void eq(String name, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + name + ": want=" + want + " got=" + got); }
    }

    /** Fake IBinder with controllable liveness. */
    public static final class FakeBinder {
        final boolean alive;
        FakeBinder(boolean alive) { this.alive = alive; }
        public boolean isBinderAlive() { return alive; }
    }

    /** Fake AIDL stub/proxy carrying asBinder(). */
    public static final class FakeIInterface {
        final FakeBinder binder;
        FakeIInterface(boolean alive) { this.binder = new FakeBinder(alive); }
        public FakeBinder asBinder() { return binder; }
    }

    /** Fake Context recording unbindService calls. */
    public static final class FakeUnbindContext {
        final List<Object> unbound = new ArrayList<Object>();
        public void unbindService(Object conn) { unbound.add(conn); }
    }

    /**
     * Exact field declaration order of stock {@code com.broadcom.bt.hfdevice.BluetoothHfDevice}
     * (com.broadcom.bt.jar L469..485):
     *   mAdapter, mBluetoothStateChangeCallback (LOCAL binder — always alive!), mCallback,
     *   mCallbackBroadCast, mConnection, mContext, mHfDeviceCallback, mService, mServiceListener.
     * Also mirrors stock {@code closeProxy()} (L1975..2040): only unbinds mConnection when mService != null.
     */
    @SuppressWarnings("unused")
    public static final class StockOrderedHfDevice {
        private final Object mAdapter = new Object();
        private final FakeIInterface mBluetoothStateChangeCallback = new FakeIInterface(true); // ALWAYS ALIVE local binder!
        private final Object mCallback = null;
        private final Object mCallbackBroadCast = null;
        private final Object mConnection;
        private final FakeUnbindContext mContext;
        private final Object mHfDeviceCallback = null;
        private FakeIInterface mService;
        private Object mServiceListener = new Object();

        boolean closeProxyCalled;
        int closeProxyUnbinds;

        StockOrderedHfDevice(FakeUnbindContext ctx, Object conn, FakeIInterface service) {
            this.mContext = ctx;
            this.mConnection = conn;
            this.mService = service;
        }

        public void closeProxy() {
            closeProxyCalled = true;
            mServiceListener = null;
            if (mService != null) {
                mService = null;
                closeProxyUnbinds++;
                mContext.unbindService(mConnection);
            }
        }
    }

    private static final class FakeOps implements GpmBtRereg.Ops {
        String propVal = "";
        long now = 12345L;
        boolean gpmActive;
        Object hfDevice = new Object();
        Object handler = new Object();
        Object listener = new Object();
        boolean binderAlive = true;
        int btStatus = 0;
        boolean throwOnRereg;
        boolean throwOnBtStatus;
        final List<Runnable> mainQueue = new ArrayList<Runnable>();
        final List<String> calls = new ArrayList<String>();
        final List<String> logs = new ArrayList<String>();

        public String getProp(String key) {
            if (!GpmBtRereg.PROP_OFF.equals(key)) throw new AssertionError("unexpected prop: " + key);
            return propVal;
        }
        public long uptimeMs() { return now; }
        public void log(String line) { logs.add(line); }
        public boolean postMain(Runnable r) {
            calls.add("postMain");
            mainQueue.add(r);
            return true;
        }
        void drainMain() {
            while (!mainQueue.isEmpty()) {
                Runnable r = mainQueue.remove(0);
                r.run();
            }
        }
        public boolean isGpmActivated(Object btExplorer) { return gpmActive; }
        public Object getHfDevice(Object btExplorer) { return hfDevice; }
        public void clearHfDevice(Object btExplorer) { hfDevice = null; calls.add("clearHfDevice"); }
        public Object getHandler(Object btExplorer) { return handler; }
        public Object getServiceListener(Object btExplorer) { return listener; }
        public boolean isBinderAlive(Object hf) { return binderAlive; }
        public int getBtStatus(Object hf) {
            if (throwOnBtStatus) throw new RuntimeException("DeadObject");
            return btStatus;
        }
        public void registerHandler(Object hf, Object h) {
            if (throwOnRereg) throw new RuntimeException("binder fail");
            calls.add("registerHandler");
        }
        public void closeProxy(Object btExplorer, Object hf) { calls.add("closeProxy"); }
        public boolean requestProxy(Object ctx, Object l) { calls.add("getProxy"); return true; }
    }

    public static void main(String[] args) {
        Object exp = new Object();
        Object ctx = new Object();

        // 1. Idle + alive proxy + handler -> registerHandler directly, logs rereg-sent;
        //    real onCallStatus callback logs rereg-confirmed ONCE.
        GpmBtRereg.resetForTest();
        FakeOps o = new FakeOps();
        GpmBtRereg.ops = o;
        GpmBtRereg.handle(exp, ctx, "hfp");
        eq("alive+idle: calls registerHandler only", "[registerHandler]", o.calls);
        eq("alive+idle: not deferred", false, GpmBtRereg.isDeferredForTest());
        eq("alive+idle: awaitingCallback=true", true, GpmBtRereg.isAwaitingCallbackForTest());
        eq("alive+idle: logged rereg-sent", true,
                o.logs.size() == 1 && o.logs.get(0).contains("gpmActive=0 btStatus=0 action=rereg-sent"));
        GpmBtRereg.onCallStatus(0);
        eq("callback confirms rereg", true,
                o.logs.size() == 2 && o.logs.get(1).contains("callStatus=0 action=rereg-confirmed"));
        eq("awaitingCallback cleared", false, GpmBtRereg.isAwaitingCallbackForTest());
        GpmBtRereg.onCallStatus(0);
        eq("second callback does not duplicate confirm", 2, o.logs.size());

        // 2. Idle + hfDevice == null -> getProxy only (no closeProxy)
        GpmBtRereg.resetForTest();
        o = new FakeOps();
        o.hfDevice = null;
        GpmBtRereg.ops = o;
        GpmBtRereg.handle(exp, ctx, "hfp");
        eq("null proxy+idle: calls getProxy only", "[getProxy]", o.calls);
        eq("null proxy+idle: log action=rebind-requested", true,
                o.logs.size() == 1 && o.logs.get(0).contains("action=rebind-requested"));

        // 3. Idle + dead binder -> closeProxy FIRST, clearHfDevice, then getProxy
        GpmBtRereg.resetForTest();
        o = new FakeOps();
        o.binderAlive = false;
        GpmBtRereg.ops = o;
        GpmBtRereg.handle(exp, ctx, "hfp");
        eq("dead proxy+idle: closeProxy -> clearHfDevice -> getProxy",
                "[closeProxy, clearHfDevice, getProxy]", o.calls);
        eq("dead proxy+idle: hfDevice cleared", null, o.hfDevice);
        eq("dead proxy+idle: log action=rebind-requested", true,
                o.logs.size() == 1 && o.logs.get(0).contains("action=rebind-requested"));

        // 4. Active AA session (gpmActive=true) -> deferred; onGpmStatus(6) ignored; onGpmStatus(0) posts to main Looper!
        GpmBtRereg.resetForTest();
        o = new FakeOps();
        o.gpmActive = true;
        GpmBtRereg.ops = o;
        GpmBtRereg.handle(exp, ctx, "hfp");
        eq("active AA: zero calls", "[]", o.calls);
        eq("active AA: deferred=true", true, GpmBtRereg.isDeferredForTest());
        eq("active AA: log defer-active", true, o.logs.get(0).contains("gpmActive=1") && o.logs.get(0).contains("action=defer-active"));
        // State 6 (still active) does not even post
        GpmBtRereg.onGpmStatus(6);
        eq("onGpmStatus(6): no postMain", "[]", o.calls);
        // State 0 (ended) posts to main Looper rather than running synchronously (Audit M2)
        o.gpmActive = false;
        GpmBtRereg.onGpmStatus(0);
        eq("onGpmStatus(0): queued via postMain, NOT run inline", "[postMain]", o.calls);
        eq("onGpmStatus(0): duplicate trigger coalesced while queued", 1, o.mainQueue.size());
        GpmBtRereg.onIdleCheck();
        eq("coalesced idleCheck", 1, o.mainQueue.size());
        o.drainMain();
        eq("after main Looper runs: rereg executed", "[postMain, registerHandler]", o.calls);
        eq("after main Looper runs: deferred cleared", false, GpmBtRereg.isDeferredForTest());

        // 5. Active call (btStatus != 0) -> deferred; onCallStatus(1) stays deferred; onCallStatus(0) posts to main Looper
        GpmBtRereg.resetForTest();
        o = new FakeOps();
        o.btStatus = 1;
        GpmBtRereg.ops = o;
        GpmBtRereg.handle(exp, ctx, "hfp");
        eq("in call: zero calls", "[]", o.calls);
        eq("in call: deferred=true", true, GpmBtRereg.isDeferredForTest());
        GpmBtRereg.onCallStatus(1);
        eq("callStatus=1: no postMain", "[]", o.calls);
        o.btStatus = 0;
        GpmBtRereg.onCallStatus(0);
        eq("callStatus=0: posted to main", "[postMain]", o.calls);
        o.drainMain();
        eq("after call ends on main: rereg executed", "[postMain, registerHandler]", o.calls);
        eq("after call ends on main: deferred cleared", false, GpmBtRereg.isDeferredForTest());

        // 6. Kill-switch OFF (persist.gen5w.hud.gbtr.off=1) -> zero calls, clears deferred
        GpmBtRereg.resetForTest();
        o = new FakeOps();
        o.propVal = "1";
        GpmBtRereg.ops = o;
        GpmBtRereg.handle(exp, ctx, "hfp");
        eq("kill-switch OFF: zero calls", "[]", o.calls);
        eq("kill-switch OFF: log says action=off", true, o.logs.size() == 1 && o.logs.get(0).contains("action=off"));

        // 7. Exception during registerHandler -> caught, logged, never thrown
        GpmBtRereg.resetForTest();
        o = new FakeOps();
        o.throwOnRereg = true;
        GpmBtRereg.ops = o;
        GpmBtRereg.handle(exp, ctx, "hfp");
        eq("throw in registerHandler: caught and logged err", true,
                o.logs.size() == 1 && o.logs.get(0).contains("action=err:RuntimeException"));

        // 8. DeadObject during getBtStatus -> falls back to closeProxy + clearHfDevice + getProxy cleanly
        GpmBtRereg.resetForTest();
        o = new FakeOps();
        o.throwOnBtStatus = true;
        GpmBtRereg.ops = o;
        GpmBtRereg.handle(exp, ctx, "hfp");
        eq("throw in getBtStatus: treated as dead binder -> close + clear + getProxy",
                "[closeProxy, clearHfDevice, getProxy]", o.calls);

        // 9. Property name length check (KitKat <= 31B)
        eq("prop name <= 31 bytes", true, GpmBtRereg.PROP_OFF.length() <= 31);

        // 10. Audit H1 + M3: real AndroidOps.isBinderAlive inspects mService BY NAME,
        //     NOT the earlier always-alive local mBluetoothStateChangeCallback!
        GpmBtRereg.AndroidOps realOps = new GpmBtRereg.AndroidOps();
        FakeUnbindContext uctx = new FakeUnbindContext();
        Object conn = new Object();

        StockOrderedHfDevice hfNullSvc = new StockOrderedHfDevice(uctx, conn, null);
        eq("AndroidOps.isBinderAlive(mService=null, local cb alive) == false", false, realOps.isBinderAlive(hfNullSvc));

        StockOrderedHfDevice hfDeadSvc = new StockOrderedHfDevice(uctx, conn, new FakeIInterface(false));
        eq("AndroidOps.isBinderAlive(mService=dead, local cb alive) == false", false, realOps.isBinderAlive(hfDeadSvc));

        StockOrderedHfDevice hfAliveSvc = new StockOrderedHfDevice(uctx, conn, new FakeIInterface(true));
        eq("AndroidOps.isBinderAlive(mService=alive) == true", true, realOps.isBinderAlive(hfAliveSvc));

        // 11. Audit M1 + M3: real AndroidOps.closeProxy calls closeProxy() directly AND explicitly unbinds
        //     mConnection when mService was already null (avoiding ServiceConnection leak), without double-unbind
        //     when mService was non-null (stock closeProxy already unbinds).
        FakeUnbindContext uctxNull = new FakeUnbindContext();
        Object connNull = new Object();
        StockOrderedHfDevice hfForNullClose = new StockOrderedHfDevice(uctxNull, connNull, null);
        realOps.closeProxy(exp, hfForNullClose);
        eq("closeProxy(mService=null): invokes closeProxy()", true, hfForNullClose.closeProxyCalled);
        eq("closeProxy(mService=null): stock closeProxy skipped unbind", 0, hfForNullClose.closeProxyUnbinds);
        eq("closeProxy(mService=null): AndroidOps explicitly unbound mConnection once", 1, uctxNull.unbound.size());
        eq("closeProxy(mService=null): unbound exact mConnection", connNull, uctxNull.unbound.get(0));

        FakeUnbindContext uctxDead = new FakeUnbindContext();
        Object connDead = new Object();
        StockOrderedHfDevice hfForDeadClose = new StockOrderedHfDevice(uctxDead, connDead, new FakeIInterface(false));
        realOps.closeProxy(exp, hfForDeadClose);
        eq("closeProxy(mService=dead): invokes closeProxy()", true, hfForDeadClose.closeProxyCalled);
        eq("closeProxy(mService=dead): stock closeProxy unbound once", 1, hfForDeadClose.closeProxyUnbinds);
        eq("closeProxy(mService=dead): total unbinds == 1 (no double unbind)", 1, uctxDead.unbound.size());

        System.out.println("GpmBtReregTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}
