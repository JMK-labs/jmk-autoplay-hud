package com.jmk.hud;

import java.util.HashMap;
import java.util.Map;

/**
 * JVM unit tests for {@link MainOwner}: commit receipts, multi-owner arbitration, same-role PID restart,
 * one-way retirement, unpublished-write tolerance, expiration, and off-switch preservation.
 */
public final class MainOwnerTest {
    static int ok, bad;

    static void check(String what, boolean good) {
        if (good) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    static final class FakeEnv implements MainOwner.Env {
        final Map<String, String> props = new HashMap<String, String>();
        long now = 10000L;
        int pid = 1001;
        boolean failSet;
        boolean failGet;

        @Override
        public String getProp(String key) {
            if (failGet) return null;
            String v = props.get(key);
            return v == null ? "" : v;
        }

        @Override
        public boolean setProp(String key, String value) {
            if (failSet) return false;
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

    static FakeEnv setup() {
        FakeEnv e = new FakeEnv();
        MainOwner.env = e;
        MainOwner.sink = new StringBuilder();
        MainOwner.resetForTest();
        return e;
    }

    public static void main(String[] args) {
        // 1. Property name length & format/parse invariants
        check("PROP_MAIN <= 31B", MainOwner.PROP_MAIN.length() <= 31);
        check("PROP_OFF <= 31B", MainOwner.PROP_OFF.length() <= 31);
        String tok = MainOwner.format(MainOwner.ROLE_AA, 1234, 7L, 55000L, true);
        check("format valid", "1;1;1234;7;55000;1".equals(tok) && tok.length() <= MainOwner.MAX_VALUE_BYTES);
        MainOwner.Receipt p = MainOwner.parse(tok);
        check("parse round-trip", p != null && p.version == 1 && p.role == MainOwner.ROLE_AA && p.pid == 1234 && p.serial == 7L && p.elapsedMs == 55000L && p.active);
        String[] badTokens = { null, "", "   ", "2;1;100;1;1000;1", "1;0;100;1;1000;1", "1;9;100;1;1000;1",
            "1;1;0;1;1000;1", "1;1;100;0;1000;1", "1;1;100;1;-1;1", "1;1;100;1;1000;2", "1;1;100;1;1000", "1;1;100;1;1000;1;0", "1;x;100;1;1000;1" };
        boolean allRejected = true;
        for (int i = 0; i < badTokens.length; i++) {
            if (MainOwner.parse(badTokens[i]) != null) {
                allRejected = false;
                System.out.println("FAIL parsed bad token: " + badTokens[i]);
            }
        }
        check("malformed tokens rejected", allRejected);

        // 2. Single owner lifecycle
        FakeEnv e = setup();
        check("no commitSent -> canClear false", !MainOwner.canClear(MainOwner.ROLE_AA));
        check("initial activeRole is NONE", MainOwner.activeRole() == MainOwner.ROLE_NONE && !MainOwner.hasActivePhoneOwner());
        MainOwner.Receipt aa1 = MainOwner.commitSent(MainOwner.ROLE_AA);
        check("commitSent AA returns active receipt", aa1 != null && aa1.active && aa1.role == MainOwner.ROLE_AA && aa1.pid == 1001 && aa1.serial == 1L);
        check("AA canClear true while owning", MainOwner.canClear(MainOwner.ROLE_AA));
        check("CP canClear false when AA owns", !MainOwner.canClear(MainOwner.ROLE_CP));
        check("activeRole is AA", MainOwner.activeRole() == MainOwner.ROLE_AA && MainOwner.hasActivePhoneOwner());
        MainOwner.Receipt aaClr = MainOwner.commitCleared(MainOwner.ROLE_AA);
        check("commitCleared writes active=0", aaClr != null && !aaClr.active && e.props.get(MainOwner.PROP_MAIN).endsWith(";0"));
        check("after clear canClear false", !MainOwner.canClear(MainOwner.ROLE_AA));
        check("after clear activeRole NONE", MainOwner.activeRole() == MainOwner.ROLE_NONE && !MainOwner.hasActivePhoneOwner());

        // 3. Multi-owner transition (AA -> CP at exact same millisecond) + permanent retirement
        e = setup();
        e.now = 20000L;
        e.pid = 2001;
        MainOwner.commitSent(MainOwner.ROLE_AA);
        check("AA initially owns", MainOwner.canClear(MainOwner.ROLE_AA));
        // Simulate CP process drawing at the exact same millisecond
        e.pid = 3002;
        MainOwner.Receipt cp1 = MainOwner.commitSent(MainOwner.ROLE_CP);
        check("CP took over at same ms", cp1 != null && MainOwner.activeRole() == MainOwner.ROLE_CP);
        // Delayed AA clear attempts to clear -> rejected & retired
        e.pid = 2001;
        check("delayed AA canClear rejected after CP takeover", !MainOwner.canClear(MainOwner.ROLE_AA));
        check("AA is permanently retired", MainOwner.isRetired(MainOwner.ROLE_AA));
        // Even if prop read later fails or clears, retired AA still cannot clear
        e.failGet = true;
        check("retired AA still rejected on transient read failure", !MainOwner.canClear(MainOwner.ROLE_AA));
        e.failGet = false;
        e.props.remove(MainOwner.PROP_MAIN);
        check("retired AA still rejected even if prop emptied", !MainOwner.canClear(MainOwner.ROLE_AA));
        // Fresh AA draw un-retires AA
        MainOwner.Receipt aa2 = MainOwner.commitSent(MainOwner.ROLE_AA);
        check("fresh AA commitSent un-retires AA", aa2 != null && !MainOwner.isRetired(MainOwner.ROLE_AA) && MainOwner.canClear(MainOwner.ROLE_AA));
        // Now CP's delayed clear is rejected
        e.pid = 3002;
        check("delayed CP canClear rejected after AA re-takeover", !MainOwner.canClear(MainOwner.ROLE_CP) && MainOwner.isRetired(MainOwner.ROLE_CP));

        // 4. Same-role process restart (AA pid 4001 superseded by AA pid 4002)
        e = setup();
        e.pid = 4001;
        e.now = 30000L;
        MainOwner.commitSent(MainOwner.ROLE_AA);
        // External newer AA process writes its own receipt with pid=4002
        e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_AA, 4002, 1L, 30001L, true));
        check("old AA pid rejected when newer AA pid wrote", !MainOwner.canClear(MainOwner.ROLE_AA) && MainOwner.isRetired(MainOwner.ROLE_AA));

        // 5. Same-role, same-pid stale serial (higher serial written externally)
        e = setup();
        e.pid = 5001;
        e.now = 40000L;
        MainOwner.commitSent(MainOwner.ROLE_AA);
        e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_AA, 5001, 99L, 40000L, true));
        check("stale serial rejected", !MainOwner.canClear(MainOwner.ROLE_AA));

        // 6. External active=0 cleared receipt rejects duplicate clear
        e = setup();
        e.pid = 6001;
        e.now = 50000L;
        MainOwner.commitSent(MainOwner.ROLE_CP);
        e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_CP, 6001, 2L, 50100L, false));
        check("external active=0 receipt rejects clear", !MainOwner.canClear(MainOwner.ROLE_CP) && MainOwner.isRetired(MainOwner.ROLE_CP));

        // 7. Expiration (TTL) & future skew
        e = setup();
        e.now = 100000L;
        MainOwner.expireMs = 5000L;
        MainOwner.commitSent(MainOwner.ROLE_AA);
        e.now = 105000L;
        check("at exact TTL boundary still valid", MainOwner.canClear(MainOwner.ROLE_AA) && MainOwner.activeRole() == MainOwner.ROLE_AA);
        e.now = 105001L;
        check("past TTL expired -> activeRole NONE", MainOwner.activeRole() == MainOwner.ROLE_NONE && !MainOwner.hasActivePhoneOwner());
        // audit D M8: our own token is still the one in the property: ours to clear at any age (a phone silent for more than three minutes, then its guidance ends)
        check("past TTL, own token in the property -> canClear", MainOwner.canClear(MainOwner.ROLE_AA) && !MainOwner.isRetired(MainOwner.ROLE_AA));
        e.now = 100000L + 7200000L;
        check("two hours later the same, and the clear is written down", MainOwner.canClear(MainOwner.ROLE_AA) && MainOwner.commitCleared(MainOwner.ROLE_AA) != null
                && !MainOwner.canClear(MainOwner.ROLE_AA));
        for (int k = 0; k < 5; k++) {
            e = setup();
            e.pid = 7100;
            e.now = 100000L;
            MainOwner.expireMs = 5000L;
            MainOwner.commitSent(MainOwner.ROLE_AA);
            e.now = 200000L;   // our token is old
            String what;
            if (k == 0) { what = "another owner's fresh token"; e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_CP, 7200, 1L, 199000L, true)); }
            else if (k == 1) { what = "another owner's old token"; e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_CP, 7200, 1L, 101000L, true)); }
            else if (k == 2) { what = "a newer process of our role"; e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_AA, 7300, 1L, 150000L, true)); }
            else if (k == 3) { what = "no property"; e.props.remove(MainOwner.PROP_MAIN); }
            else { what = "a property that cannot be read"; e.failGet = true; }
            check("own old token, " + what + " -> no clear", !MainOwner.canClear(MainOwner.ROLE_AA) && MainOwner.isRetired(MainOwner.ROLE_AA));
        }
        e = setup();
        e.now = 100000L;
        MainOwner.expireMs = 5000L;
        e.failSet = true;
        MainOwner.commitSent(MainOwner.ROLE_AA);
        e.now = 105001L;
        check("a token that was never published, past TTL -> no clear, as before", !MainOwner.canClear(MainOwner.ROLE_AA));
        // Future timestamp beyond FUTURE_SKEW_MS
        e = setup();
        e.now = 10000L;
        e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_CP, 7001, 1L, 20000L, true));
        check("future-skewed receipt treated as expired", MainOwner.activeRole() == MainOwner.ROLE_NONE);

        // 8. Unpublished write tolerance (setProp denied) vs foreign overwrite after failed publish
        e = setup();
        e.now = 70000L;
        e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_CP, 8001, 1L, 69000L, false));
        e.failSet = true;
        MainOwner.commitSent(MainOwner.ROLE_AA);
        check("unpublished write tolerates unchanged pre-write prop", MainOwner.canClear(MainOwner.ROLE_AA));
        // Now another process DOES write a new receipt -> must veto!
        e.failSet = false;
        e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_CP, 8002, 1L, 70100L, true));
        check("unpublished write vetoed once prop changes to new peer", !MainOwner.canClear(MainOwner.ROLE_AA) && MainOwner.isRetired(MainOwner.ROLE_AA));

        // 9. revokeLocal drops local ownership without touching shared prop
        e = setup();
        e.pid = 9001;
        MainOwner.commitSent(MainOwner.ROLE_AA);
        String saved = e.props.get(MainOwner.PROP_MAIN);
        MainOwner.revokeLocal(MainOwner.ROLE_AA);
        check("revokeLocal clears local ownership and keeps shared prop", !MainOwner.isLocallyOwned(MainOwner.ROLE_AA) && !MainOwner.canClear(MainOwner.ROLE_AA) && saved.equals(e.props.get(MainOwner.PROP_MAIN)));

        // 10. Off-switch preserves legacy unconditional behaviour
        e = setup();
        e.props.put(MainOwner.PROP_OFF, "1");
        check("off-switch detected", MainOwner.isOff());
        check("off-switch: commitSent is no-op", MainOwner.commitSent(MainOwner.ROLE_AA) == null && !e.props.containsKey(MainOwner.PROP_MAIN));
        check("off-switch: canClear unconditionally true (AA)", MainOwner.canClear(MainOwner.ROLE_AA));
        check("off-switch: canClear unconditionally true (CP)", MainOwner.canClear(MainOwner.ROLE_CP));
        e.props.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_CP, 9999, 1L, e.now, true));
        check("off-switch: canClear AA still true even with CP receipt", MainOwner.canClear(MainOwner.ROLE_AA));
        check("off-switch: activeRole returns NONE", MainOwner.activeRole() == MainOwner.ROLE_NONE);

        System.out.println("mainowner: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }
}
