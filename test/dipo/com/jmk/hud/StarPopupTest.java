package com.jmk.hud;

/**
 * JVM unit tests for Issue #82 StarPopup (PROCESS-FLOWS 6z.14).
 * Covers all 9 required scenarios from 140133:
 *   1. AA wireless active
 *   2. AA wired active
 *   3. CarPlay active
 *   4. Neither connected
 *   5. Connecting (status < 6 / < 4 -> isGpmActivated/isDiPOActivated false)
 *   6. Right after disconnect (status 0 / 5 -> false)
 *   7. State read failure / exception (fail-closed -> show)
 *   8. Server kill-switch OFF (hud_star_popup=0 -> persist.gen5w.hud.starp.off=1 -> show)
 *   9. Long press (filtered by stock j.smali mKeyLongCheck before hook -> StarPopup.skip not entered)
 */
public final class StarPopupTest {
    private static int pass, fail;

    private static void check(String name, boolean cond) {
        if (cond) pass++;
        else { fail++; System.out.println("FAIL  " + name); }
    }

    /** Simulates stock wireless/service/j.smali:201-218 guard + StarPopup.skip hook. */
    private static boolean sendsGlobalPopup(boolean mKeyLongCheck, int keyState) {
        if (mKeyLongCheck) return false;
        if (keyState != 1) return false;
        if (StarPopup.skip(null)) return false;
        return true;
    }

    public static void main(String[] args) {
        StarPopup.testMode = true;

        // Property length <= 31 B KitKat limit
        check("prop length <= 31", StarPopup.PROP_OFF.length() <= 31);

        // 1. AA wireless active (isGpmActivated() == true, status == 6)
        StarPopup.resetForTest();
        StarPopup.testAaState = 1; StarPopup.testCpState = 0;
        check("1. AA wireless active skips popup", !sendsGlobalPopup(false, 1));
        check("1. AA wireless log records skip(aa=1 cp=0)", StarPopup.testLogs.contains("StarPopup: skip (aa=1 cp=0)"));

        // 2. AA wired active (mWiredSession -> same isGpmActivated() == true, status == 6)
        StarPopup.resetForTest();
        StarPopup.testAaState = 1; StarPopup.testCpState = 0;
        check("2. AA wired active skips popup", !sendsGlobalPopup(false, 1));

        // 3. CarPlay active (isDiPOActivated() == true, status == 4)
        StarPopup.resetForTest();
        StarPopup.testAaState = 0; StarPopup.testCpState = 1;
        check("3. CarPlay active skips popup", !sendsGlobalPopup(false, 1));
        check("3. CarPlay log records skip(aa=0 cp=1)", StarPopup.testLogs.contains("StarPopup: skip (aa=0 cp=1)"));

        // 4. Disconnected (neither active)
        StarPopup.resetForTest();
        StarPopup.testAaState = 0; StarPopup.testCpState = 0;
        check("4. Disconnected shows stock popup", sendsGlobalPopup(false, 1));
        check("4. Disconnected log records show(aa=0 cp=0)", StarPopup.testLogs.contains("StarPopup: show (aa=0 cp=0)"));

        // 5. Connecting / paired only (GPM status 1..5 / DiPO status 1..3 -> activated == false)
        StarPopup.resetForTest();
        StarPopup.testAaState = 0; StarPopup.testCpState = 0;
        check("5. Connecting/paired shows stock popup", sendsGlobalPopup(false, 1));

        // 6. Right after disconnect (GPM status reset to 0, DiPO status 0/5 -> activated == false)
        StarPopup.resetForTest();
        StarPopup.testAaState = 1; StarPopup.testCpState = 0;
        check("6a. Active before disconnect skips popup", !sendsGlobalPopup(false, 1));
        StarPopup.testAaState = 0; // disconnect clears status immediately (zero timers)
        check("6b. Immediately after disconnect shows stock popup", sendsGlobalPopup(false, 1));

        // 7. State read failure / exception -> fail-closed (shows stock popup)
        StarPopup.resetForTest();
        StarPopup.testAaState = -1; StarPopup.testCpState = -1;
        check("7a. Both read failures fail-closed -> show popup", sendsGlobalPopup(false, 1));
        check("7a. Failure log records show(aa=-1 cp=-1)", StarPopup.testLogs.contains("StarPopup: show (aa=-1 cp=-1)"));
        StarPopup.resetForTest();
        StarPopup.testAaState = 1; StarPopup.testCpState = -1;
        check("7b. AA active with DiPO unreadable still skips", !sendsGlobalPopup(false, 1));
        StarPopup.resetForTest();
        StarPopup.testAaState = -1; StarPopup.testCpState = 1;
        check("7c. CarPlay active with GPM unreadable still skips", !sendsGlobalPopup(false, 1));
        StarPopup.resetForTest();
        StarPopup.testAaState = -1; StarPopup.testCpState = 0;
        check("7d. AA unreadable + CarPlay inactive shows popup", sendsGlobalPopup(false, 1));

        // 8. Server kill-switch OFF (hud_star_popup=0 -> persist.gen5w.hud.starp.off=1)
        StarPopup.resetForTest();
        StarPopup.testFlagVal = "1";
        StarPopup.testAaState = 1; StarPopup.testCpState = 1;
        check("8a. Kill-switch OFF forces stock popup even when active", sendsGlobalPopup(false, 1));
        check("8a. Kill-switch log records flag=off", StarPopup.testLogs.contains("StarPopup: show (flag=off)"));
        StarPopup.testFlagVal = "0";
        check("8b. Kill-switch back ON skips immediately", !sendsGlobalPopup(false, 1));

        // 9. Long press / key-down: filtered before hook -> StarPopup never entered
        StarPopup.resetForTest();
        StarPopup.testAaState = 0; StarPopup.testCpState = 0;
        check("9a. Long press never sends popup and never calls StarPopup", !sendsGlobalPopup(true, 1) && StarPopup.testLogs.isEmpty());
        check("9b. Key-down (p1=0) never sends popup and never calls StarPopup", !sendsGlobalPopup(false, 0) && StarPopup.testLogs.isEmpty());

        // Real reflection fail-closed check with null Context (testMode=false)
        StarPopup.testMode = false;
        check("10. Production mode null Context fails closed -> false", !StarPopup.skip(null));

        System.out.println("StarPopupTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
