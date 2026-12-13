package com.jmk.hud;

import java.util.HashMap;
import java.util.Map;

/**
 * JVM unit tests for {@link AaStopCleanup}: silent GpmNaviTBTManager.stop() cleanup, idempotency,
 * cross-process MainOwner veto (CarPlay takeover preservation), Option A smali entry, isManagerLive
 * field inspection, and off-switch preservation.
 */
public final class AaStopCleanupTest {
    static int ok, bad;

    static void check(String what, boolean good) {
        if (good) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    static final class FakeMgr {
        boolean mNavLive;
        int mDisplayType;
        float mChangedDistance;
        int statusCalls;
        int lastStatus;

        public void onStatus(int st) {
            statusCalls++;
            lastStatus = st;
            if (st == AaStopCleanup.STATUS_INACTIVE) {
                mNavLive = false;
                mDisplayType = 0;
                mChangedDistance = 0f;
            }
        }
    }

    static final class FakeIntLiveMgr {
        int mNavLive;
    }

    static final class SharedEnv implements MainOwner.Env {
        final Map<String, String> props = new HashMap<String, String>();
        long now = 50000L;
        int pid = 1111;

        @Override
        public String getProp(String key) {
            String v = props.get(key);
            return v == null ? "" : v;
        }

        @Override
        public boolean setProp(String key, String value) {
            props.put(key, value);
            return true;
        }

        @Override
        public long nowMs() {
            return now;
        }

        @Override
        public int pid() {
            return pid;
        }
    }

    static final class TestHooks implements AaStopCleanup.Hooks {
        final SharedEnv env;
        int localClears;
        int inactiveCalls;
        int commitClearedCalls;
        int revokeCalls;
        boolean invokeFail;

        TestHooks(SharedEnv env) {
            this.env = env;
        }

        @Override
        public String getProp(String key) {
            return env.getProp(key);
        }

        @Override
        public void clearLocalCaches(Object mgr) {
            localClears++;
        }

        @Override
        public boolean canClearMain() {
            return MainOwner.canClear(MainOwner.ROLE_AA);
        }

        @Override
        public void revokeLocalOwner() {
            revokeCalls++;
            MainOwner.revokeLocal(MainOwner.ROLE_AA);
        }

        @Override
        public boolean invokeInactiveStatus(Object mgr) {
            inactiveCalls++;
            if (invokeFail) return false;
            if (mgr instanceof FakeMgr) {
                ((FakeMgr) mgr).onStatus(AaStopCleanup.STATUS_INACTIVE);
            }
            return true;
        }

        @Override
        public void commitMainCleared() {
            commitClearedCalls++;
            MainOwner.commitCleared(MainOwner.ROLE_AA);
        }
    }

    static TestHooks setup() {
        SharedEnv env = new SharedEnv();
        MainOwner.env = env;
        MainOwner.sink = new StringBuilder();
        MainOwner.resetForTest();
        AaStopCleanup.resetForTest();
        AaStopCleanup.sink = new StringBuilder();
        TestHooks h = new TestHooks(env);
        AaStopCleanup.hooks = h;
        return h;
    }

    public static void main(String[] args) {
        check("PROP_OFF <= 31B", AaStopCleanup.PROP_OFF.length() <= 31);

        // 1. Silent stop while AA owns cluster -> cleans local caches + onStatus(2) + commits MainOwner cleared
        TestHooks h = setup();
        FakeMgr mgr = new FakeMgr();
        mgr.mNavLive = true;
        mgr.mDisplayType = 13;
        mgr.mChangedDistance = 120f;
        AaStopCleanup.onGuidanceActive(mgr);
        MainOwner.commitSent(MainOwner.ROLE_AA);

        int out = AaStopCleanup.onStop(mgr, AaStopCleanup.isManagerLive(mgr));
        check("silent stop while owning returns CLEANED", out == AaStopCleanup.OUTCOME_CLEANED);
        check("local caches cleared", h.localClears == 1);
        check("onStatus(2) invoked once", h.inactiveCalls == 1 && mgr.statusCalls == 1 && mgr.lastStatus == 2);
        check("MainOwner committed cleared (active=0)", h.commitClearedCalls == 1 && MainOwner.activeRole() == MainOwner.ROLE_NONE);

        // 2. Idempotency: second stop() on same manager does NOT emit a second blank
        int out2 = AaStopCleanup.onStop(mgr, true);
        check("duplicate stop returns ALREADY_INACTIVE without second onStatus(2)",
            out2 == AaStopCleanup.OUTCOME_ALREADY_INACTIVE && h.inactiveCalls == 1 && h.localClears == 2);

        // 3. Re-arming guidance on same manager allows next silent stop to clean again
        mgr.mNavLive = true;
        AaStopCleanup.onGuidanceActive(mgr);
        MainOwner.commitSent(MainOwner.ROLE_AA);
        int out3 = AaStopCleanup.onStop(mgr, true);
        check("re-armed guidance cleans again on next silent stop", out3 == AaStopCleanup.OUTCOME_CLEANED && h.inactiveCalls == 2);

        // 4. Normal onStatus(2) already ran (navLive == false) -> stop() is idempotent no-op for cluster
        h = setup();
        FakeMgr mgrNorm = new FakeMgr();
        AaStopCleanup.onNormalInactive(mgrNorm);
        int outNorm = AaStopCleanup.onStop(mgrNorm, false);
        check("normal inactive then stop -> ALREADY_INACTIVE, 0 cluster clears",
            outNorm == AaStopCleanup.OUTCOME_ALREADY_INACTIVE && h.inactiveCalls == 0 && h.localClears == 1);

        // 5. Cross-process MainOwner veto: CarPlay took over before delayed AA stop()
        h = setup();
        FakeMgr mgrVeto = new FakeMgr();
        mgrVeto.mNavLive = true;
        AaStopCleanup.onGuidanceActive(mgrVeto);
        MainOwner.commitSent(MainOwner.ROLE_AA);
        // CarPlay draws on cluster
        h.env.pid = 2222;
        MainOwner.commitSent(MainOwner.ROLE_CP);
        h.env.pid = 1111;
        // Now delayed AA stop() arrives
        int outVeto = AaStopCleanup.onStop(mgrVeto, true);
        check("CarPlay takeover vetoes AA stop cluster clear", outVeto == AaStopCleanup.OUTCOME_VETOED_BY_OWNER);
        check("vetoed stop still clears local caches and revokes local owner", h.localClears == 1 && h.revokeCalls == 1);
        check("vetoed stop does NOT call onStatus(2) and preserves CP ownership",
            h.inactiveCalls == 0 && mgrVeto.statusCalls == 0 && MainOwner.activeRole() == MainOwner.ROLE_CP);

        // 6. Option A smali entry (shouldInvokeInactive + afterInactive)
        h = setup();
        FakeMgr mgrSmali = new FakeMgr();
        mgrSmali.mNavLive = true;
        AaStopCleanup.onGuidanceActive(mgrSmali);
        MainOwner.commitSent(MainOwner.ROLE_AA);
        boolean go = AaStopCleanup.shouldInvokeInactive(mgrSmali, true);
        check("Option A shouldInvokeInactive true when owning", go);
        if (go) {
            mgrSmali.onStatus(AaStopCleanup.STATUS_INACTIVE);
            AaStopCleanup.afterInactive(mgrSmali);
        }
        check("Option A committed cleared and prevents duplicate",
            MainOwner.activeRole() == MainOwner.ROLE_NONE && !AaStopCleanup.shouldInvokeInactive(mgrSmali, true));

        // 7. isManagerLive field inspection
        FakeMgr fm = new FakeMgr();
        check("idle FakeMgr not live", !AaStopCleanup.isManagerLive(fm));
        fm.mChangedDistance = 15.5f;
        check("distance > 0 detected live", AaStopCleanup.isManagerLive(fm));
        fm.mChangedDistance = 0f;
        fm.mDisplayType = 3;
        check("displayType != 0 detected live", AaStopCleanup.isManagerLive(fm));
        FakeIntLiveMgr im = new FakeIntLiveMgr();
        check("int mNavLive=0 not live", !AaStopCleanup.isManagerLive(im));
        im.mNavLive = 1;
        check("int mNavLive=1 detected live", AaStopCleanup.isManagerLive(im));

        // 8. Off-switch preserves legacy stop() behaviour (local caches cleared, no synthetic onStatus(2))
        h = setup();
        h.env.props.put(AaStopCleanup.PROP_OFF, "1");
        FakeMgr mgrOff = new FakeMgr();
        mgrOff.mNavLive = true;
        MainOwner.commitSent(MainOwner.ROLE_AA);
        int outOff = AaStopCleanup.onStop(mgrOff, true);
        check("off-switch returns DISABLED", outOff == AaStopCleanup.OUTCOME_DISABLED);
        check("off-switch skips onStatus(2) and keeps legacy stop",
            h.inactiveCalls == 0 && mgrOff.statusCalls == 0 && h.localClears == 1 && !AaStopCleanup.shouldInvokeInactive(mgrOff, true));

        System.out.println("aastop: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }
}
