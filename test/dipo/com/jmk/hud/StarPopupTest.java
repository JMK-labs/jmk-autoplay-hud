package com.jmk.hud;














public final class StarPopupTest {
    private static int pass, fail;

    private static void check(String name, boolean cond) {
        if (cond) pass++;
        else { fail++; System.out.println("FAIL  " + name); }
    }


    private static boolean sendsGlobalPopup(boolean mKeyLongCheck, int keyState) {
        if (mKeyLongCheck) return false;
        if (keyState != 1) return false;
        if (StarPopup.skip(null)) return false;
        return true;
    }

    public static void main(String[] args) {
        StarPopup.testMode = true;


        check("prop length <= 31", StarPopup.PROP_OFF.length() <= 31);


        StarPopup.resetForTest();
        StarPopup.testAaState = 1; StarPopup.testCpState = 0;
        check("1. AA wireless active skips popup", !sendsGlobalPopup(false, 1));
        check("1. AA wireless log records skip(aa=1 cp=0)", StarPopup.testLogs.contains("StarPopup: skip (aa=1 cp=0)"));


        StarPopup.resetForTest();
        StarPopup.testAaState = 1; StarPopup.testCpState = 0;
        check("2. AA wired active skips popup", !sendsGlobalPopup(false, 1));


        StarPopup.resetForTest();
        StarPopup.testAaState = 0; StarPopup.testCpState = 1;
        check("3. CarPlay active skips popup", !sendsGlobalPopup(false, 1));
        check("3. CarPlay log records skip(aa=0 cp=1)", StarPopup.testLogs.contains("StarPopup: skip (aa=0 cp=1)"));


        StarPopup.resetForTest();
        StarPopup.testAaState = 0; StarPopup.testCpState = 0;
        check("4. Disconnected shows stock popup", sendsGlobalPopup(false, 1));
        check("4. Disconnected log records show(aa=0 cp=0)", StarPopup.testLogs.contains("StarPopup: show (aa=0 cp=0)"));


        StarPopup.resetForTest();
        StarPopup.testAaState = 0; StarPopup.testCpState = 0;
        check("5. Connecting/paired shows stock popup", sendsGlobalPopup(false, 1));


        StarPopup.resetForTest();
        StarPopup.testAaState = 1; StarPopup.testCpState = 0;
        check("6a. Active before disconnect skips popup", !sendsGlobalPopup(false, 1));
        StarPopup.testAaState = 0;
        check("6b. Immediately after disconnect shows stock popup", sendsGlobalPopup(false, 1));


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


        StarPopup.resetForTest();
        StarPopup.testFlagVal = "1";
        StarPopup.testAaState = 1; StarPopup.testCpState = 1;
        check("8a. Kill-switch OFF forces stock popup even when active", sendsGlobalPopup(false, 1));
        check("8a. Kill-switch log records flag=off", StarPopup.testLogs.contains("StarPopup: show (flag=off)"));
        StarPopup.testFlagVal = "0";
        check("8b. Kill-switch back ON skips immediately", !sendsGlobalPopup(false, 1));


        StarPopup.resetForTest();
        StarPopup.testAaState = 0; StarPopup.testCpState = 0;
        check("9a. Long press never sends popup and never calls StarPopup", !sendsGlobalPopup(true, 1) && StarPopup.testLogs.isEmpty());
        check("9b. Key-down (p1=0) never sends popup and never calls StarPopup", !sendsGlobalPopup(false, 0) && StarPopup.testLogs.isEmpty());


        StarPopup.testMode = false;
        check("10. Production mode null Context fails closed -> false", !StarPopup.skip(null));

        System.out.println("StarPopupTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
