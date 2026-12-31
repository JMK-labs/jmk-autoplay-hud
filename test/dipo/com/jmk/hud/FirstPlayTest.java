package com.jmk.hud;






public final class FirstPlayTest {
    private static int pass, fail;

    private static void eq(String name, Object want, Object got) {
        if ((want == null && got == null) || (want != null && want.equals(got))) { pass++; }
        else { fail++; System.out.println("FAIL  " + name + ": want=" + want + " got=" + got); }
    }

    /* AGPL-3.0 (see LICENSE and NOTICE.md). */



    private static final Object[][] STOCK_SENDERS = {
        { -1,   0, 0, "invalid/negative" },
        { 0x0,  0, 0, "ModeManagerService.smali:49585 launchMode(non-mediagate) NONE -> user unless AutoPlay token" },
        { 0x1,  0, 1, "ModeConstants$ShortcutReason:20 BOOTLASTMODE (boot auto-restore)" },
        { 0x2,  0, 1, "ModeConstants$ShortcutReason:38 MEDIAINSERTION (USB/projection attach)" },
        { 0x3,  0, 0, "ModeManagerService.smali:7540 HWKEY (user hard key)" },
        { 0x4,  0, 1, "ModeConstants$ShortcutReason:42 RESTOREMODE (restore=0 UNKNOWN)" },
        { 0x4,  1, 1, "ModeChanger.smali:2351 RESTOREMODE -> restore=1 MODEUNAVAILABLE" },
        { 0x4,  5, 0, "ModeChanger.smali:2357 0xa CALLEND -> rewritten (4, restore=5 CALLEND)" },
        { 0x5,  0, 0, "ModeChanger.smali:2352 RESTOREMODE_POWER restore=0 UNKNOWN -> ambiguous, never block user" },
        { 0x5,  2, 0, "ModeManagerService.smali:14031 handleAvOn 0xb -> ModeChanger (5, restore=2 AVON) -> user/ambiguous, ALLOW" },
        { 0x5,  3, 0, "ModeManagerService.smali:59795 setAvPowerOnFromPowerKey 0xc -> ModeChanger (5, restore=3 POWERON) -> user power key, ALLOW" },
        { 0x5,  4, 1, "ModeManagerService.smali:14012 handleAvOn 0xd -> ModeChanger (5, restore=4 ACCON) -> ignition boot auto, BLOCK" },
        { 0x6,  0, 0, "ModeManagerService.smali:30166 HWKEY_MODE (user MODE key)" },
        { 0x7,  0, 1, "ModeConstants$ShortcutReason:50 RESTOREMODE_DEFAULTSOUNDFINISH" },
        { 0x7,  6, 1, "ModeChanger.smali:2354 RESTOREMODE_DEFAULTSOUNDFINISH -> restore=6" },
        { 0x8,  0, 0, "ModeConstants$ShortcutReason:18 BACKKEY_OR_FINISH" },
        { 0x9,  0, 0, "ModeManagerService.smali:49511,49666 MEDIAGATE / launchModeByWidget -> user unless AutoPlay token" },
        { 0xa,  0, 0, "ModeConstants$ShortcutReason:48 RESTOREMODE_CALLEND (raw)" },
        { 0xb,  0, 0, "ModeManagerService.smali:14031 RESTOREMODE_AVON (raw; handleAvOn/MODE key) -> ALLOW" },
        { 0xc,  0, 0, "ModeManagerService.smali:59795 RESTOREMODE_POWERON (raw; power key) -> ALLOW" },
        { 0xd,  0, 1, "ModeManagerService.smali:14012 RESTOREMODE_ACCON (raw; ignition ACCON) -> BLOCK" },
        { 0xe,  0, 0, "ModeConstants$ShortcutReason:34 HWLONGKEY" },
        { 0xf,  0, 0, "ModeConstants$ShortcutReason:30 HWKEY_MODE_MULTI" },
        { 0x10, 0, 0, "ModeConstants$ShortcutReason:56 UNKNOWN" },
        { 0x11, 0, 0, "ModeConstants$ShortcutReason:22 CHANNEL_CHANGE_MODE" },
        { 0x12, 0, 0, "ModeConstants$ShortcutReason:26 HWKEY_CUSTOM" },
        { 0x13, 0, 0, "ModeConstants$ShortcutReason:32 HWKEY_SWRC" },
        { 99,   0, 0, "out-of-range unknown" },
    };

    public static void main(String[] args) {
        FirstPlay.testMode = true;


        eq("PROP_ON <= 31B", true, FirstPlay.PROP_ON.length() <= 31);
        eq("PROP_KILL <= 31B", true, FirstPlay.PROP_KILL.length() <= 31);
        eq("PROP_AP_ENTER <= 31B", true, FirstPlay.PROP_AP_ENTER.length() <= 31);


        eq("REASON_RESTOREMODE=4", 4, FirstPlay.REASON_RESTOREMODE);
        eq("REASON_RESTOREMODE_POWER=5", 5, FirstPlay.REASON_RESTOREMODE_POWER);
        eq("REASON_RESTOREMODE_DEFAULTSOUNDFINISH=7", 7, FirstPlay.REASON_RESTOREMODE_DEFAULTSOUNDFINISH);
        eq("RESTORE_AVON=2", 2, FirstPlay.RESTORE_AVON);
        eq("RESTORE_POWERON=3", 3, FirstPlay.RESTORE_POWERON);
        eq("RESTORE_ACCON=4", 4, FirstPlay.RESTORE_ACCON);
        eq("RESTORE_CALLEND=5", 5, FirstPlay.RESTORE_CALLEND);


        FirstPlay.resetForTest();
        eq("default OFF", false, FirstPlay.enabled());
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        eq("live ON", true, FirstPlay.enabled());
        FirstPlay.testProps.put(FirstPlay.PROP_KILL, "1");
        eq("kill-switch overrides ON", false, FirstPlay.enabled());
        FirstPlay.testProps.remove(FirstPlay.PROP_KILL);
        eq("kill-switch cleared -> ON", true, FirstPlay.enabled());


        for (Object[] row : STOCK_SENDERS) {
            int r = (Integer) row[0], res = (Integer) row[1];
            boolean wantBlock = ((Integer) row[2]) == 1;
            String src = (String) row[3];
            eq("isAuto(" + r + "," + res + ") [" + src + "]", wantBlock, FirstPlay.isAutoShortcutReason(r, res));


            FirstPlay.resetForTest();
            FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
            FirstPlay.aaSessionStart();
            FirstPlay.aaShortcutReason(r, res);
            eq("AA first r=" + r + ",res=" + res, !wantBlock, FirstPlay.aaPlay(true));
            eq("AA second r=" + r + ",res=" + res, true, FirstPlay.aaPlay(true));


            FirstPlay.resetForTest();
            FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
            FirstPlay.aaSessionStart();
            FirstPlay.aaModeChanged(FirstPlay.MODE_AA);
            FirstPlay.aaModeChanged(0x01);
            FirstPlay.aaShortcutReason(r, res);
            eq("AA later after leave r=" + r + ",res=" + res, true, FirstPlay.aaPlay(true));


            FirstPlay.resetForTest();
            FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
            FirstPlay.cpSessionStart();
            FirstPlay.cpShortcutReason(r, res);
            eq("CP k(false) never blocks r=" + r + ",res=" + res, false, FirstPlay.cpBlockPlay(false));
            eq("CP first k(true) r=" + r + ",res=" + res, wantBlock, FirstPlay.cpBlockPlay(true));
            eq("CP second k(true) r=" + r + ",res=" + res, false, FirstPlay.cpBlockPlay(true));


            FirstPlay.resetForTest();
            FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
            FirstPlay.cpSessionStart();
            FirstPlay.cpModeChanged(FirstPlay.MODE_CP);
            FirstPlay.cpModeChanged(0x01);
            FirstPlay.cpShortcutReason(r, res);
            eq("CP later after leave r=" + r + ",res=" + res, false, FirstPlay.cpBlockPlay(true));
        }


        for (int reason : new int[]{ FirstPlay.REASON_NONE, FirstPlay.REASON_MEDIAGATE }) {

            FirstPlay.resetForTest();
            FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
            FirstPlay.aaSessionStart();
            FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "aa:1");
            FirstPlay.aaShortcutReason(reason, 0);
            eq("190936 #1 AA AutoPlay s_enter reason=" + reason + " SUPPRESSED", false, FirstPlay.aaPlay(true));

            FirstPlay.aaSessionStart();
            FirstPlay.aaShortcutReason(reason, 0);
            eq("190936 #1 AA widget/user tap (stale token) reason=" + reason + " ALLOWS", true, FirstPlay.aaPlay(true));


            FirstPlay.resetForTest();
            FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
            FirstPlay.cpSessionStart();
            FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "cp:1");
            FirstPlay.cpShortcutReason(reason, 0);
            eq("190936 #1 CP AutoPlay s_enter reason=" + reason + " SUPPRESSED", true, FirstPlay.cpBlockPlay(true));

            FirstPlay.cpSessionStart();
            FirstPlay.cpShortcutReason(reason, 0);
            eq("190936 #1 CP widget/user tap (stale token) reason=" + reason + " ALLOWS", false, FirstPlay.cpBlockPlay(true));
        }

        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.aaSessionStart();
        FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "aa:7");
        FirstPlay.aaSessionEnd();
        FirstPlay.aaSessionStart();
        FirstPlay.aaShortcutReason(FirstPlay.REASON_MEDIAGATE, 0);
        eq("190936 #1 dead-session token does not leak to next session", true, FirstPlay.aaPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.aaSessionStart();
        FirstPlay.aaShortcutReason(FirstPlay.REASON_RESTOREMODE_POWER, FirstPlay.RESTORE_POWERON);
        eq("190936 #2 AA power key (5,3) ALLOWS", true, FirstPlay.aaPlay(true));
        FirstPlay.aaSessionStart();
        FirstPlay.aaShortcutReason(FirstPlay.REASON_RESTOREMODE_POWER, FirstPlay.RESTORE_AVON);
        eq("190936 #2 AA MODE/handleAvOn (5,2) ALLOWS", true, FirstPlay.aaPlay(true));
        FirstPlay.aaSessionStart();
        FirstPlay.aaShortcutReason(FirstPlay.REASON_RESTOREMODE_POWER, FirstPlay.RESTORE_ACCON);
        eq("190936 #2 AA ignition ACCON (5,4) SUPPRESSED", false, FirstPlay.aaPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.cpSessionStart();

        FirstPlay.cpModeChangedWithMeta(0x01, 0x01, FirstPlay.REASON_NONE, 0);
        FirstPlay.cpModeChangedWithMeta(0x01, Integer.MIN_VALUE, FirstPlay.REASON_NONE, 0);

        FirstPlay.cpModeChangedWithMeta(FirstPlay.MODE_CP, 0x01, FirstPlay.REASON_MEDIAINSERTION, 0);
        eq("190936 #4 radio reason=0 does not break CP auto-suppress", true, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.cpSessionStart();
        FirstPlay.cpUserPlay();
        eq("190936 #5 CP VR k(false) allows", false, FirstPlay.cpBlockPlay(false));
        eq("190936 #5 CP VR k(true) ALLOWS", false, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.aaSessionStart();
        FirstPlay.aaModeChanged(0x01);
        FirstPlay.aaModeChanged(0x01);
        FirstPlay.aaShortcutReason(FirstPlay.REASON_MEDIAINSERTION, 0);
        eq("211834 #4 AA initial/same non-AA mode does not disarm auto-connect", false, FirstPlay.aaPlay(true));

        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.aaModeChanged(0x01);
        FirstPlay.aaSessionStart();
        FirstPlay.aaModeChanged(0x02);
        eq("190936 #6 + 211834 #4 AA never-entered disarms on genuine different mode", true, FirstPlay.aaPlay(true));

        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.cpSessionStart();
        FirstPlay.cpModeChangedWithMeta(0x02, 0x01, FirstPlay.REASON_NONE, 0);
        eq("190936 #6 CP never-entered disarms on genuine other mode switch", false, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.cpSessionStart();
        FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "cp:4123:89000:1");
        FirstPlay.cpShortcutReason(FirstPlay.REASON_MEDIAGATE, 0);
        FirstPlay.cpModeChangedWithMeta(FirstPlay.MODE_CP, 116, FirstPlay.REASON_MEDIAGATE, 0);
        eq("211834 #1 CP real-log k(false) passes", false, FirstPlay.cpBlockPlay(false));
        eq("211834 #1 CP real-log k(true) SUPPRESSED", true, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.cpSessionStart();
        FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "cp:4123:89050:2");
        FirstPlay.cpModeChangedWithMeta(FirstPlay.MODE_CP, 2, FirstPlay.REASON_MEDIAGATE, 0);
        FirstPlay.cpShortcutReason(FirstPlay.REASON_MEDIAGATE, 0);
        eq("211834 #1 CP reversed-order k(true) SUPPRESSED", true, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.cpSessionStart();
        FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "cp:4123:89100:3");
        FirstPlay.cpShortcutReason(FirstPlay.REASON_MEDIAGATE, 0);
        FirstPlay.cpModeChangedWithMeta(FirstPlay.MODE_CP, 2, FirstPlay.REASON_MEDIAGATE, 0);
        FirstPlay.cpShortcutReason(FirstPlay.REASON_MEDIAGATE, 0);
        eq("211834 #1 CP user widget tap after AutoPlay entry ALLOWS", false, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "aa:100:5000:1");
        FirstPlay.aaSessionStart();
        FirstPlay.aaShortcutReason(FirstPlay.REASON_MEDIAGATE, 0);
        eq("211834 #3 AA stock app restart stale token does not block user widget(9)", true, FirstPlay.aaPlay(true));

        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "cp:100:5000:1");
        FirstPlay.cpSessionStart();
        FirstPlay.cpShortcutReason(FirstPlay.REASON_MEDIAGATE, 0);
        FirstPlay.cpModeChangedWithMeta(FirstPlay.MODE_CP, 2, FirstPlay.REASON_MEDIAGATE, 0);
        eq("211834 #3 CP stock app restart stale token does not block user widget(9)", false, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.aaSessionStart();
        FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "aa:100:10000:1");
        FirstPlay.aaShortcutReason(FirstPlay.REASON_MEDIAGATE, 0);
        eq("211834 #2 daemon #1 first enter SUPPRESSED", false, FirstPlay.aaPlay(true));
        FirstPlay.aaSessionEnd();
        FirstPlay.aaSessionStart();
        FirstPlay.testProps.put(FirstPlay.PROP_AP_ENTER, "aa:200:25000:1");
        FirstPlay.aaShortcutReason(FirstPlay.REASON_MEDIAGATE, 0);
        eq("211834 #2 daemon #2 restart seq=1 still SUPPRESSED", false, FirstPlay.aaPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.aaSessionStart();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        eq("190936 #7 AA started OFF -> mid-session ON still allows", true, FirstPlay.aaPlay(true));

        FirstPlay.resetForTest();
        FirstPlay.cpSessionStart();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        eq("190936 #7 CP started OFF -> mid-session ON still allows", false, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.aaSessionStart();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "0");
        eq("AA toggled OFF before play -> allow", true, FirstPlay.aaPlay(true));

        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.aaSessionStart();
        FirstPlay.aaPhoneFocus(1);
        eq("AA phone GAIN disarms", true, FirstPlay.aaPlay(true));
        FirstPlay.aaSessionStart();
        FirstPlay.aaUserMediaKey();
        eq("AA user media key disarms", true, FirstPlay.aaPlay(true));
        FirstPlay.cpSessionStart();
        FirstPlay.cpPlayStatus(1);
        eq("CP phone playing disarms", false, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.aaSessionStart();
        eq("Audit B7: AA reason=-1 allowed (play=true)", true, FirstPlay.aaPlay(true));
        FirstPlay.cpSessionStart();
        eq("Audit B7: CP reason=-1 allowed (blocked=false)", false, FirstPlay.cpBlockPlay(true));


        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.cpSessionStart();
        FirstPlay.cpModeChanged(1);
        FirstPlay.cpModeChanged(1);
        FirstPlay.cpShortcutReason(2, 0);
        eq("Audit B8: CP repeated non-CP mode does not disarm -> auto play blocked", true, FirstPlay.cpBlockPlay(true));

        FirstPlay.resetForTest();
        FirstPlay.testProps.put(FirstPlay.PROP_ON, "1");
        FirstPlay.cpModeChanged(1);
        FirstPlay.cpSessionStart();
        FirstPlay.cpModeChanged(1);
        FirstPlay.cpModeChanged(5);
        FirstPlay.cpShortcutReason(2, 0);
        eq("Audit B8: CP genuine switch between two non-CP modes disarms", false, FirstPlay.cpBlockPlay(true));

        System.out.println("FirstPlayTest: " + pass + " passed, " + fail + " failed");
        if (fail != 0) System.exit(1);
    }
}
