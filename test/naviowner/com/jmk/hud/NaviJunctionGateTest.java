package com.jmk.hud;

import java.util.HashMap;
import java.util.Map;

/**
 * JVM unit tests for {@link NaviJunctionGate}: blocking stock 0x17e4 junction image frames during projection,
 * allowing 0xFFFF clear frames and non-0x17e4 messages, MainOwner phone ownership integration, and off-switch
 * stock preservation.
 */
public final class NaviJunctionGateTest {
    static int ok, bad;

    static void check(String what, boolean good) {
        if (good) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    static final class SharedEnv implements MainOwner.Env, NaviJunctionGate.Env {
        final Map<String, String> props = new HashMap<String, String>();
        long now = 10000L;
        int pid = 3333;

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
        public boolean phoneOwnerActive() {
            return MainOwner.hasActivePhoneOwner();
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

    static SharedEnv setup() {
        SharedEnv e = new SharedEnv();
        MainOwner.env = e;
        MainOwner.sink = new StringBuilder();
        MainOwner.resetForTest();
        NaviJunctionGate.env = e;
        NaviJunctionGate.sink = new StringBuilder();
        NaviJunctionGate.resetForTest();
        return e;
    }

    public static void main(String[] args) {
        check("PROP_OFF <= 31B", NaviJunctionGate.PROP_OFF.length() <= 31);

        // 1. Pure predicate: clear frame recognition
        check("null is clear", NaviJunctionGate.isClearFrame(null));
        check("empty is clear", NaviJunctionGate.isClearFrame(new int[0]));
        check("a=0xFFFF is clear", NaviJunctionGate.isClearFrame(new int[] { 0xFFFF, 0, 0 }));
        check("a=0, b=0xFFFF is clear", NaviJunctionGate.isClearFrame(new int[] { 0, 0xFFFF, 0 }));
        check("a=101 is active image", !NaviJunctionGate.isClearFrame(new int[] { 101, 2, 3, 4, 5 }));
        check("a=0, b=42 is active image", !NaviJunctionGate.isClearFrame(new int[] { 0, 42, 0 }));
        check("a=0 single element is not clear", !NaviJunctionGate.isClearFrame(new int[] { 0 }));

        // 2. Non-0x17e4 messages always pass even during projection
        int[] otherTypes = { 0x17e5, 0x17e6, 0x17e9, 0x17ea, 0x17ec, 0 };
        boolean allOtherAllowed = true;
        for (int i = 0; i < otherTypes.length; i++) {
            if (!NaviJunctionGate.shouldAllow(otherTypes[i], new int[] { 10, 20, 30 }, true, true, false)) {
                allOtherAllowed = false;
            }
        }
        check("non-0x17e4 messages always allowed", allOtherAllowed);

        // 3. 0x17e4 when not projecting and no phone owner -> allowed
        check("0x17e4 allowed when idle", NaviJunctionGate.shouldAllow(0x17e4, new int[] { 55, 1, 2, 3, 4 }, false, false, false));

        // 4. 0x17e4 during projection -> image blocked, clear frames allowed
        SharedEnv e = setup();
        check("0x17e4 image blocked when projRoute=true",
            !NaviJunctionGate.allowStockMsg(true, 0x17e4, new int[] { 55, 1, 2, 3, 4 }));
        check("blockedCount incremented", NaviJunctionGate.blockedCount() == 1L);
        check("0x17e4 clear (0xFFFF) allowed during projRoute=true",
            NaviJunctionGate.allowStockMsg(true, 0x17e4, new int[] { 0xFFFF, 0, 0, 0, 0 }));
        check("0x17e4 clear (0, 0xFFFF) allowed during projRoute=true",
            NaviJunctionGate.allowStockMsg(true, 0x17e4, new int[] { 0, 0xFFFF, 0, 0, 0 }));
        check("blockedCount unchanged for clear frames", NaviJunctionGate.blockedCount() == 1L);

        // 5. Integration with MainOwner: phoneOwnerActive blocks 0x17e4 even if projRoute momentarily false
        e = setup();
        MainOwner.commitSent(MainOwner.ROLE_CP);
        check("0x17e4 image blocked when MainOwner CP active",
            !NaviJunctionGate.allowStockMsg(false, 0x17e4, new int[] { 77, 1, 0 }));
        check("0x17e4 clear still allowed when MainOwner CP active",
            NaviJunctionGate.allowStockMsg(false, 0x17e4, new int[] { 0xFFFF, 0, 0 }));
        MainOwner.commitCleared(MainOwner.ROLE_CP);
        check("0x17e4 image allowed again after CP cleared",
            NaviJunctionGate.allowStockMsg(false, 0x17e4, new int[] { 77, 1, 0 }));

        // 6. Off-switch preserves stock pass-through behaviour
        e = setup();
        e.props.put(NaviJunctionGate.PROP_OFF, "1");
        MainOwner.commitSent(MainOwner.ROLE_AA);
        check("off-switch detected", NaviJunctionGate.isOff());
        check("off-switch allows stock 0x17e4 image during projRoute + MainOwner",
            NaviJunctionGate.allowStockMsg(true, 0x17e4, new int[] { 88, 1, 2, 3, 4 }));
        check("off-switch increments 0 blocks", NaviJunctionGate.blockedCount() == 0L);

        System.out.println("navijunc: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }
}
