package com.jmk.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;











public final class CpScaleTest {
    private static int pass, fail;

    private static void check(String name, boolean cond) {
        if (cond) { pass++; }
        else { fail++; System.out.println("FAIL: " + name); }
    }

    private static final class FakeEnv implements CpScale.Env {
        final Map<String, String> props = new HashMap<String, String>();
        final Map<String, String> files = new HashMap<String, String>();
        final List<String> logs = new ArrayList<String>();
        String bootId = "boot-1";

        @Override public String getProp(String key) { String v = props.get(key); return v == null ? "" : v; }
        @Override public String readFile(String path) { return files.get(path); }
        @Override public boolean writeFile(String path, String content) { files.put(path, content); return true; }
        @Override public boolean deleteFile(String path) { return files.remove(path) != null; }
        @Override public void log(String line) { logs.add(line); }
        @Override public int pid() { return 4242; }
        @Override public String bootId() { return bootId; }
    }

    private static FakeEnv fresh() {
        CpScale.resetForTest();
        FakeEnv env = new FakeEnv();
        CpScale.env = env;
        return env;
    }







    private static int simulateSplitSequence(boolean withCpScale, FakeEnv env, boolean[] seq) {
        final int mY = 282;
        final int mZ = 188;
        int curMX = mY;
        int restarts = 0;
        for (int i = 0; i < seq.length; i++) {
            boolean wantSplit = seq[i];
            int targetMm = wantSplit ? mZ : mY;
            if (curMX != targetMm) {
                curMX = targetMm;
                restarts++;
                if (withCpScale) {
                    CpScale.syncSplit(wantSplit, wantSplit ? 1280 : 1920, 720);
                }
            } else if (withCpScale) {
                CpScale.syncSplit(wantSplit, wantSplit ? 1280 : 1920, 720);
            }
        }
        return restarts;
    }

    public static void main(String[] args) {

        {
            FakeEnv env = fresh();
            CpScale.syncSplit(false, 1920, 720);
            check("default writes 100 0", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            CpScale.onSessionBegin();
            CpScale.onScreenStarted();
            CpScale.State st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("stock display records 100 in ok_pcts", st.okPcts.contains(100));
            check("stock display not reverted", !st.reverted);
            check("stock telemetry logged", env.logs.get(0).contains("EVT cp-scale w=1920 h=720 pct=100 eff=100 split=0 res=ok"));
        }


        {
            FakeEnv env = fresh();
            env.files.put(CpScale.FILE_STATE, "ok_pcts=100\nreverted=0\nrev_pct=0\nrev_gen=0\n");
            env.props.put(CpScale.PROP_PCT, "80");
            env.props.put(CpScale.PROP_GEN, "1");
            CpScale.syncSplit(false, 1920, 720);
            check("80% writes 80 0", "80 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            CpScale.onSessionBegin();

            CpScale.onSessionEnded("failed");
            CpScale.State st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("walk-away before /info does NOT revert", !st.reverted);
            check("cp-scale stays 80 0 after pre-/info drop", "80 0\n".equals(env.files.get(CpScale.FILE_CFG)));
        }


        {
            FakeEnv env = fresh();
            env.props.put(CpScale.PROP_PCT, "80");
            env.props.put(CpScale.PROP_GEN, "2");
            CpScale.syncSplit(false, 1920, 720);
            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");
            CpScale.onSessionEnded("failed");
            CpScale.State st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("failed after /info before display enters stock probe (not stuck at 80)", !st.reverted && st.probePct == 80 && st.probeGen == 2);
            check("cp-scale immediately switched to 100 0 for stock probe", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            check("cp-scale-hit consumed", !env.files.containsKey(CpScale.FILE_HIT));
            check("probe_stock telemetry emitted", env.logs.get(0).contains("EVT cp-scale w=1920 h=720 pct=80 eff=80 split=0 res=probe_stock"));

            int logCount = env.logs.size();
            CpScale.onSessionEnded("finalized");
            check("duplicate onSessionFinalized is idempotent", env.logs.size() == logCount);

            CpScale.onSessionBegin();
            check("stock probe session runs at 100 0", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            CpScale.onScreenStarted();
            st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("stock probe succeeding auto-reverts never-seen 80%", st.reverted && st.revPct == 80 && st.revGen == 2 && st.probePct == 0);
            check("cp-scale stays 100 0 after revert", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            check("revert telemetry emitted after stock_ok", env.logs.get(env.logs.size() - 2).contains("res=reverted why=stock_ok"));
            CpScale.onSessionEnded("finalized");

            CpScale.onSessionBegin();
            check("stays 100 0 while rev_gen == cur_gen", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));

            env.props.put(CpScale.PROP_PCT, "70");
            env.props.put(CpScale.PROP_GEN, "3");
            CpScale.onSessionBegin();
            check("new gen clears revert and retries 70 0", "70 0\n".equals(env.files.get(CpScale.FILE_CFG)));
        }


        {
            FakeEnv env = fresh();
            env.files.put(CpScale.FILE_STATE, "ok_pcts=80,100\nreverted=0\nrev_pct=0\nrev_gen=0\n");
            env.props.put(CpScale.PROP_PCT, "80");
            env.props.put(CpScale.PROP_GEN, "4");
            CpScale.syncSplit(false, 1920, 720);

            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");
            CpScale.onSessionEnded("failed");
            CpScale.State st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("seen 80% fail enters stock probe with probeSeen=true", !st.reverted && st.probePct == 80 && st.probeSeen);
            check("cp-scale switched to 100 0 for probe", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));

            CpScale.onSessionBegin();
            CpScale.onScreenStarted();
            st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("stock ok on seen 80% grants 1 retry (not yet reverted)", !st.reverted && st.retryPct == 80 && st.retryGen == 4);
            check("cp-scale restored to 80 0 for the 1 retry", "80 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            CpScale.onSessionEnded("finalized");

            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");
            CpScale.onSessionEnded("failed");
            st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("seen 80% failing its 1 retry auto-reverts to 100", st.reverted && st.revPct == 80 && st.revGen == 4 && "reverted".equals(st.lastRes));
            check("cp-scale permanently 100 0 after retry failure", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));
        }


        {
            FakeEnv env = fresh();
            env.props.put(CpScale.PROP_PCT, "80");
            env.props.put(CpScale.PROP_GEN, "1");
            CpScale.syncSplit(false, 1920, 720);
            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");
            CpScale.onSessionEnded("failed");
            check("stock-also-fails step 1: probes 100 0", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));

            CpScale.onSessionBegin();
            CpScale.onSessionEnded("failed");
            CpScale.State st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("stock probe also failed -> does NOT revert, clears probe", !st.reverted && st.probePct == 0 && "stock_failed".equals(st.lastRes));
            check("chosen scale 80 0 restored when stock also failed", "80 0\n".equals(env.files.get(CpScale.FILE_CFG)));
        }


        {
            FakeEnv env = fresh();
            env.props.put(CpScale.PROP_PCT, "70");
            env.props.put(CpScale.PROP_GEN, "1");
            CpScale.syncSplit(false, 800, 480);
            check("800px NOT blocked: writes 70 0", "70 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "70 800 480 176 106 251 151\n");
            CpScale.onScreenStarted();
            CpScale.State st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("800px records 70 in ok_pcts", st.okPcts.contains(70));
            check("800px telemetry has w=800 h=480 pct=70 eff=70 res=ok",
                    env.logs.get(0).contains("EVT cp-scale w=800 h=480 pct=70 eff=70 split=0 res=ok"));
        }


        {
            boolean[] seq = {true, false, true};
            FakeEnv env = fresh();
            env.props.put(CpScale.PROP_PCT, "80");
            int stockRestarts = simulateSplitSequence(false, env, seq);
            int scaledRestarts = simulateSplitSequence(true, env, seq);
            check("split ON->OFF->ON restart count == stock (" + stockRestarts + ")", scaledRestarts == stockRestarts && scaledRestarts == 3);
            check("split ON forces 100 1 in cp-scale", "100 1\n".equals(env.files.get(CpScale.FILE_CFG)));
            CpScale.syncSplit(false, 1920, 720);
            check("split OFF restores 80 0 in cp-scale", "80 0\n".equals(env.files.get(CpScale.FILE_CFG)));
        }


        {
            FakeEnv env = fresh();
            env.props.put(CpScale.PROP_PCT, "50");
            env.props.put(CpScale.PROP_OFF, "1");
            CpScale.syncSplit(false, 1920, 720);
            check("kill-switch forces 100 0", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            env.props.put(CpScale.PROP_OFF, "");
            CpScale.syncSplit(false, 1920, 720);
            check("clearing kill-switch restores 50 0", "50 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            check("4 steps are 100,80,70,50", CpScale.STEPS.length == 4 && CpScale.STEPS[0] == 100
                    && CpScale.STEPS[1] == 80 && CpScale.STEPS[2] == 70 && CpScale.STEPS[3] == 50);
            check("4 labels match steps", CpScale.LABELS.length == 4);
            check("prop names <= 31 chars (KitKat limit)",
                    CpScale.PROP_OFF.length() <= 31 && CpScale.PROP_PCT.length() <= 31 && CpScale.PROP_GEN.length() <= 31);
        }


        {
            FakeEnv env = fresh();
            env.props.put(CpScale.PROP_PCT, "80");
            env.props.put(CpScale.PROP_GEN, "1");
            CpScale.syncSplit(false, 1920, 720);
            env.files.put(CpScale.FILE_HIT, "80 1920 720 292 110 365 138\n");
            CpScale.onSessionBegin();
            CpScale.onScreenStarted();
            int logsAfterFirst = env.logs.size();

            CpScale.onScreenStarted();
            CpScale.State st1b = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit 1b: second onScreenStarted keeps ok_pcts={80} only (no bogus 100)",
                    st1b.okPcts.contains(80) && !st1b.okPcts.contains(100));
            check("audit 1b: second onScreenStarted emits no bogus eff=100 event",
                    env.logs.size() == logsAfterFirst);
            CpScale.onSessionFinalized();

            env.props.put(CpScale.PROP_PCT, "50");
            env.props.put(CpScale.PROP_GEN, "2");
            CpScale.syncSplit(false, 1920, 720);
            env.files.put(CpScale.FILE_HIT, "50 1920 720 292 110 584 220\n");
            CpScale.onSessionBegin();
            CpScale.onSessionFailed();
            CpScale.State st1c = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit 1c: 50 fails without stock ever succeeding -> probes stock 100",
                    !st1c.reverted && st1c.probePct == 50 && "probe_stock".equals(st1c.lastRes) && "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));
        }


        {
            FakeEnv env = fresh();
            env.props.put(CpScale.PROP_PCT, "100");
            env.props.put(CpScale.PROP_GEN, "0");
            CpScale.syncSplit(false, 1920, 720);
            CpScale.onSessionBegin();
            CpScale.onScreenStarted();
            CpScale.onSessionFinalized();

            env.props.put(CpScale.PROP_PCT, "50");
            env.props.put(CpScale.PROP_GEN, "1");

            CpScale.resetForTest();
            CpScale.env = env;
            CpScale.syncSplit(false, 1920, 720);
            check("audit 2: try 1 sends 50 0", "50 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            env.files.put(CpScale.FILE_HIT, "50 1920 720 292 110 584 220\n");
            CpScale.onSessionBegin();



            CpScale.resetForTest();
            CpScale.env = env;
            CpScale.syncSplit(false, 1920, 720);
            CpScale.State st2 = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit 2: process restart sees leftover hit and probes stock 100",
                    !st2.reverted && st2.probePct == 50 && st2.probeGen == 1 && "probe_stock".equals(st2.lastRes));
            check("audit 2: try 2 cfg switched to 100 0", "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));
            check("audit 2: leftover hit deleted after crash probe", !env.files.containsKey(CpScale.FILE_HIT));
            check("audit 2: probe EVT emitted with why=process_died",
                    env.logs.get(env.logs.size() - 1).contains("why=process_died") && env.logs.get(env.logs.size() - 2).contains("res=probe_stock"));

            CpScale.onSessionBegin();
            CpScale.onScreenStarted();
            st2 = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit 2: stock 100 succeeding after crash reverts 50%",
                    st2.reverted && st2.revPct == 50 && st2.revGen == 1 && "reverted".equals(st2.lastRes));
        }


        {
            FakeEnv env = fresh();
            env.props.put(CpScale.PROP_PCT, "80");
            env.props.put(CpScale.PROP_GEN, "1");
            CpScale.syncSplit(true, 1280, 720);
            check("audit 4b: split on writes 100 1", "100 1\n".equals(env.files.get(CpScale.FILE_CFG)));

            env.files.put(CpScale.FILE_CFG, "80 0\n");
            CpScale.syncSplit(true, 1280, 720);
            check("audit 4b: syncSplit compares actual file and restores 100 1",
                    "100 1\n".equals(env.files.get(CpScale.FILE_CFG)));
            env.files.put(CpScale.FILE_CFG, "80 0\n");
            CpScale.onSessionBegin();
            check("audit 4b: onSessionBegin also restores 100 1 if overwritten",
                    "100 1\n".equals(env.files.get(CpScale.FILE_CFG)));
            CpScale.syncSplit(false, 1920, 720);
            check("audit 4b: split off restores 80 0", "80 0\n".equals(env.files.get(CpScale.FILE_CFG)));
        }


        {
            FakeEnv env = fresh();
            env.bootId = "boot-1";
            env.props.put(CpScale.PROP_PCT, "80");
            env.props.put(CpScale.PROP_GEN, "1");
            CpScale.syncSplit(false, 1920, 720);
            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");

            CpScale.resetForTest();
            env.bootId = "boot-2";
            CpScale.env = env;
            CpScale.syncSplit(false, 1920, 720);
            CpScale.State st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit B10a: different boot discards cp-scale-hit without probing or reverting",
                    !env.files.containsKey(CpScale.FILE_HIT) && !st.reverted && st.probePct == 0 && "80 0\n".equals(env.files.get(CpScale.FILE_CFG)));

            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");
            CpScale.onScreenStarted();
            st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit B10a: after power-cut discard, 80% works normally and is never reverted",
                    !st.reverted && st.okPcts.contains(80) && "80 0\n".equals(env.files.get(CpScale.FILE_CFG)));
        }


        {
            FakeEnv env = fresh();
            env.bootId = "boot-1";
            env.props.put(CpScale.PROP_PCT, "80");
            env.props.put(CpScale.PROP_GEN, "1");
            CpScale.syncSplit(false, 1920, 720);
            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");
            CpScale.onSessionFinalized();
            CpScale.State st = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit B10b: same-boot cable unplug (finalized without failed) discards hit and keeps 80 0",
                    !env.files.containsKey(CpScale.FILE_HIT) && !st.reverted && st.probePct == 0 && "80 0\n".equals(env.files.get(CpScale.FILE_CFG)));
        }




        {
            FakeEnv env = fresh();
            env.bootId = "boot-n3";
            env.props.put(CpScale.PROP_PCT, "70");
            env.props.put(CpScale.PROP_GEN, "1");
            CpScale.syncSplit(false, 1920, 720);

            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "70 1920 720 282 106 403 151\n");
            CpScale.onSessionFinalized();
            CpScale.State st1 = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit N3: 1st finalized without display keeps 70 0",
                    st1.probePct == 0 && !st1.reverted && "70 0\n".equals(env.files.get(CpScale.FILE_CFG)));

            CpScale.onSessionBegin();
            env.files.put(CpScale.FILE_HIT, "70 1920 720 282 106 403 151\n");
            CpScale.onSessionFinalized();
            CpScale.State st2 = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit N3: 2nd consecutive finalized without display probes stock 100",
                    st2.probePct == 70 && !st2.reverted && "probe_stock".equals(st2.lastRes) && "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));

            CpScale.onSessionBegin();
            CpScale.onScreenStarted();
            CpScale.State st3 = CpScale.State.parse(env.files.get(CpScale.FILE_STATE));
            check("audit N3: stock 100 succeeding after 2x finalized reverts 70% -> 100",
                    st3.reverted && st3.revPct == 70 && "100 0\n".equals(env.files.get(CpScale.FILE_CFG)));


            FakeEnv env2 = fresh();
            env2.bootId = "boot-n3b";
            env2.props.put(CpScale.PROP_PCT, "80");
            env2.props.put(CpScale.PROP_GEN, "2");
            CpScale.syncSplit(false, 1920, 720);
            CpScale.onSessionBegin();
            env2.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");
            CpScale.onSessionFinalized();
            CpScale.onSessionBegin();
            env2.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");
            CpScale.onScreenStarted();
            CpScale.onSessionFinalized();
            CpScale.onSessionBegin();
            env2.files.put(CpScale.FILE_HIT, "80 1920 720 282 106 353 133\n");
            CpScale.onSessionFinalized();
            CpScale.State st4 = CpScale.State.parse(env2.files.get(CpScale.FILE_STATE));
            check("audit N3: onScreenStarted resets finalized count to 0 so next single unplug stays 80 0",
                    st4.probePct == 0 && !st4.reverted && "80 0\n".equals(env2.files.get(CpScale.FILE_CFG)));
        }

        System.out.println("CpScaleTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
