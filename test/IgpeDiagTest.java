package com.jmk.hud;

import com.hkmc.cluster.NavigationCluster;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;

public final class IgpeDiagTest {
    static int ok, bad;
    static void eq(String name, Object want, Object got) {
        if ((want == null && got == null) || (want != null && want.equals(got))) ok++;
        else { bad++; System.out.println("FAIL  " + name + ": want=" + want + " got=" + got); }
    }

    static String readAll(File f) throws Exception {
        byte[] buf = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        try {
            int off = 0;
            while (off < buf.length) {
                int r = in.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
            return new String(buf, 0, off, "UTF-8");
        } finally {
            in.close();
        }
    }

    static final class FakeCluster extends NavigationCluster {
        FakeCluster() { super(null); }
        int subCalls;
        float lastDist;
        int lastUnit, lastH, lastM, lastMin;
        @Override
        public void updateTBTSubInfo(float a, int b, int c, int d, int e, int f, int g, float h, int i, int j) {
            subCalls++;
            lastDist = a; lastUnit = b; lastH = c; lastM = d; lastMin = e;
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "--child-write".equals(args[0])) {
            IgpeDiag.resetForTest();
            IgpeDiag.testDiagProp = "1";
            IgpeDiag.testSink = new StringBuilder();
            IgpeDiag.testLogFile = new File(args[1]);
            IgpeDiag.logData(0x4b, new int[]{7, 8}, new byte[]{1});
            IgpeDiag.logMsg(0x17ee, new int[]{3, 4});
            IgpeDiag.logTbt("updateTBTInfo", 2, 1, 120f, 0f, 1);
            System.out.println("READY");
            System.out.flush();
            Thread.sleep(60000L);
            return;
        }
        eq("prop P_DIAG <= 31B", true, IgpeDiag.P_DIAG.length() <= 31);
        eq("prop P_SUB <= 31B", true, IgpeDiag.P_SUB.length() <= 31);

        // 1. Default OFF: 0 logs, 0 updateTBTSubInfo calls (byte-for-byte identical cluster output)
        IgpeDiag.resetForTest();
        IgpeDiag.testDiagProp = "";
        IgpeDiag.testSubProp = "";
        IgpeDiag.testSink = new StringBuilder();
        FakeCluster fc = new FakeCluster();
        IgpeDiag.logMsg(0x17ef, new int[]{1, 2, 3});
        IgpeDiag.logMsg(0x17e6, new int[]{100, 0, 12, 30});
        IgpeDiag.logTbt("updateTBTInfo", 1, 2, 3f, 4f, 5);
        boolean sentOff = IgpeDiag.sendTbtSubIfPhone(fc, 5.2f, 1, 14, 30, 15, true, true);
        eq("OFF: 0 logs", 0, IgpeDiag.testSink.length());
        eq("OFF: sendTbtSubIfPhone returns false", false, sentOff);
        eq("OFF: 0 cluster calls", 0, fc.subCalls);

        // 2. hud_igpe_diag=1: logs numeric 0x17e4-e6 & 0x17ed-ef & TBT, ignores other msgTypes
        IgpeDiag.resetForTest();
        IgpeDiag.testDiagProp = "1";
        IgpeDiag.testSubProp = "";
        IgpeDiag.testSink = new StringBuilder();
        IgpeDiag.logMsg(0x17e4, new int[]{10});
        IgpeDiag.logMsg(0x17e5, new int[]{20});
        IgpeDiag.logMsg(0x17e6, new int[]{30, 40});
        IgpeDiag.logMsg(0x17ed, new int[]{50});
        IgpeDiag.logMsg(0x17ee, new int[]{60});
        IgpeDiag.logMsg(0x17ef, new int[]{70, 80});
        IgpeDiag.logMsg(0x17ea, new int[]{99});   // not tracked
        IgpeDiag.logTbt("updateTBTInfo", 1, 2, 300f, 0f, 1);
        String out = IgpeDiag.testSink.toString();
        eq("DIAG ON: 0x17e4 logged", true, out.contains("msg=0x17e4 len=1 v=10"));
        eq("DIAG ON: 0x17ef logged", true, out.contains("msg=0x17ef len=2 v=70,80"));
        eq("DIAG ON: 0x17ea ignored", false, out.contains("0x17ea"));
        eq("DIAG ON: updateTBTInfo logged", true, out.contains("igpe_diag updateTBTInfo"));

        // 2b. 163945 #7-#8: sendClusterData 0x4b/0x4d/0x4e logged (numeric only) + dedup on unchanged values + MAX_LOGS >= 500
        eq("MAX_LOGS >= 500", true, IgpeDiag.MAX_LOGS >= 500);
        IgpeDiag.logData(0x4b, new int[]{1, 2, 3}, null);
        IgpeDiag.logData(0x4d, new int[]{10, 20}, new byte[]{1, 2});
        IgpeDiag.logData(0x4e, new int[]{30, 40}, null);
        IgpeDiag.logData(0x4f, new int[]{99}, null);   // untracked
        int lenAfterFirst = IgpeDiag.testSink.length();
        // Identical values repeated -> deduped (0 new bytes)
        IgpeDiag.logData(0x4d, new int[]{10, 20}, new byte[]{1, 2});
        IgpeDiag.logMsg(0x17ef, new int[]{70, 80});
        eq("dedup identical logData/logMsg -> 0 extra bytes", lenAfterFirst, IgpeDiag.testSink.length());
        String out2 = IgpeDiag.testSink.toString();
        eq("DATA ON: 0x4b logged", true, out2.contains("data=0x4b ilen=3 v=1,2,3 blen=0"));
        eq("DATA ON: 0x4d logged", true, out2.contains("data=0x4d ilen=2 v=10,20 blen=2"));
        eq("DATA ON: 0x4e logged", true, out2.contains("data=0x4e ilen=2 v=30,40 blen=0"));
        eq("DATA ON: 0x4f ignored", false, out2.contains("0x4f"));

        // 3. hud_tbt_sub=1: sends ONLY when phone provided distance or ETA
        IgpeDiag.resetForTest();
        IgpeDiag.testDiagProp = "1";
        IgpeDiag.testSubProp = "1";
        IgpeDiag.testSink = new StringBuilder();
        FakeCluster fc2 = new FakeCluster();
        eq("SUB ON no phone values -> false", false, IgpeDiag.sendTbtSubIfPhone(fc2, 0f, -1, -1, -1, -1, false, false));
        eq("SUB ON no phone values -> 0 cluster calls", 0, fc2.subCalls);
        eq("SUB ON with phone dist+eta -> true", true, IgpeDiag.sendTbtSubIfPhone(fc2, 12.5f, 1, 16, 45, 22, true, true));
        eq("SUB ON with phone dist+eta -> 1 cluster call", 1, fc2.subCalls);
        eq("SUB ON dist value", 12.5f, fc2.lastDist);
        eq("SUB ON etaH/etaM/remMin", "16:45:22", fc2.lastH + ":" + fc2.lastM + ":" + fc2.lastMin);

        // 4. End-to-end wiring via AaStopCleanup.onGuidanceActive(fakeMgr)
        FakeMgr mgr = new FakeMgr(fc2);
        IgpeDiag.resetForTest();
        IgpeDiag.testSubProp = "";
        int before = fc2.subCalls;
        AaStopCleanup.onGuidanceActive(mgr);
        eq("wired OFF -> 0 calls", before, fc2.subCalls);

        IgpeDiag.resetForTest();
        IgpeDiag.testSubProp = "1";
        mgr.mRemainOk = 1; mgr.mRemainWhole = 4; mgr.mRemainFrac = 7; mgr.mRemainUnit = 1;
        mgr.mSubReady = 1; mgr.mSubHour = 17; mgr.mSubMin = 10; mgr.mTripSeconds = 600;
        AaStopCleanup.onGuidanceActive(mgr);
        eq("wired ON with phone values -> +1 call", before + 1, fc2.subCalls);
        eq("wired ON dist 4.7", 4.7f, fc2.lastDist);
        eq("wired ON eta 17:10:10", "17:10:10", fc2.lastH + ":" + fc2.lastM + ":" + fc2.lastMin);

        mgr.mRemainOk = 0; mgr.mSubReady = 0; mgr.mTripSeconds = -1;
        AaStopCleanup.onGuidanceActive(mgr);
        eq("wired ON without phone values -> 0 extra calls", before + 1, fc2.subCalls);

        // 5. 174636 #1: OFF creates ZERO files on disk
        File tmpDir = new File(System.getProperty("java.io.tmpdir"), "igpe-diag-test-" + System.nanoTime());
        tmpDir.mkdirs();
        File offFile = new File(tmpDir, "leafia-lane.log");
        IgpeDiag.resetForTest();
        IgpeDiag.testDiagProp = "";
        IgpeDiag.testLogFile = offFile;
        IgpeDiag.logData(0x4b, new int[]{1}, null);
        IgpeDiag.logMsg(0x17ef, new int[]{2});
        IgpeDiag.logTbt("updateTBTInfo", 1, 2, 3f, 4f, 5);
        eq("OFF: file NOT created", false, offFile.exists());

        // 6. 174636 #1: ON appends immediately with size-cap rotation to .1
        File rotFile = new File(tmpDir, "rot-leafia-lane.log");
        File rotOld = new File(tmpDir, "rot-leafia-lane.log.1");
        IgpeDiag.resetForTest();
        IgpeDiag.testDiagProp = "1";
        IgpeDiag.testSink = new StringBuilder();
        IgpeDiag.testLogFile = rotFile;
        IgpeDiag.maxFileBytes = 90L;
        IgpeDiag.logData(0x4b, new int[]{1, 2, 3}, null);
        IgpeDiag.logData(0x4d, new int[]{4, 5, 6}, new byte[]{1, 2});
        IgpeDiag.logMsg(0x17ee, new int[]{9, 10});
        eq("ON: log file exists", true, rotFile.isFile());
        eq("ON: rotated .1 exists when cap exceeded", true, rotOld.isFile());
        String rotCombined = readAll(rotOld) + readAll(rotFile);
        eq("ON: file has 0x4b", true, rotCombined.contains("igpe_diag data=0x4b"));
        eq("ON: file has 0x4d", true, rotCombined.contains("igpe_diag data=0x4d"));
        eq("ON: file has 0x17ee", true, rotCombined.contains("igpe_diag msg=0x17ee"));

        // 6b. 180708: default cap 512 KiB (0x80000) does NOT rotate a 300 KB existing file
        eq("DEFAULT_MAX_FILE_BYTES == 512 KiB", 512L * 1024L, IgpeDiag.DEFAULT_MAX_FILE_BYTES);
        File f300 = new File(tmpDir, "f300-leafia-lane.log");
        File f300Old = new File(tmpDir, "f300-leafia-lane.log.1");
        java.io.FileOutputStream fos300 = new java.io.FileOutputStream(f300);
        try { fos300.write(new byte[300 * 1024]); } finally { fos300.close(); }
        IgpeDiag.resetForTest();
        IgpeDiag.testDiagProp = "1";
        IgpeDiag.testSink = new StringBuilder();
        IgpeDiag.testLogFile = f300;
        IgpeDiag.logData(0x4b, new int[]{5, 6}, null);
        eq("300 KB file: NOT rotated (.1 absent)", false, f300Old.exists());
        eq("300 KB file: appended in place (> 300 KB)", true, f300.length() > 300L * 1024L);
        f300.delete(); f300Old.delete();

        // 7. 174636 #1: child process writes when ON then is forcibly killed -> lines persist on disk
        File killFile = new File(tmpDir, "kill-leafia-lane.log");
        String javaBin = new File(System.getProperty("java.home"), "bin/java").getPath();
        String cp = System.getProperty("java.class.path");
        Process proc = new ProcessBuilder(javaBin, "-cp", cp, "com.jmk.hud.IgpeDiagTest", "--child-write", killFile.getPath()).start();
        BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), "UTF-8"));
        String ready = br.readLine();
        proc.destroy();
        proc.waitFor();
        eq("child signalled READY before kill", "READY", ready);
        eq("after kill: file exists", true, killFile.isFile());
        String afterKill = readAll(killFile);
        eq("after kill: 0x4b persisted", true, afterKill.contains("igpe_diag data=0x4b ilen=2 v=7,8 blen=1"));
        eq("after kill: 0x17ee persisted", true, afterKill.contains("igpe_diag msg=0x17ee len=2 v=3,4"));
        eq("after kill: updateTBTInfo persisted", true, afterKill.contains("igpe_diag updateTBTInfo a=2 b=1 c=120.0 d=0.0 e=1"));

        offFile.delete(); rotFile.delete(); rotOld.delete(); killFile.delete(); tmpDir.delete();

        System.out.println("IgpeDiagTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }

    static final class FakeMgr {
        NavigationCluster mClusterService;
        int mDisplayType = 1;
        float mChangedDistance = 100f;
        int mRemainOk, mRemainWhole, mRemainFrac, mRemainUnit = -1;
        int mSubReady, mSubHour = -1, mSubMin = -1, mTripSeconds = -1;
        FakeMgr(NavigationCluster c) { this.mClusterService = c; }
    }
}
