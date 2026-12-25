import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import jmkautoplay.ops.RepairGuard;
import jmkautoplay.sops.FwRepair;
import jmkautoplay.sops.KindsRepair;

/**
 * Wireless AutoPlay's daemon on hud-fw-test.sh's fake car: its real FwRepair and RepairGuard (marks, busy, the wait for the HUD) on the car's files, the fake NEMESIS as a child process, a clock of its own.
 * Args: root, looks (30 s each), p | d (the gear). Prints the reasons it waited for, then "looked".
 */
public final class FwJoint {
    static String rd(String p) { try { return new String(Files.readAllBytes(new File(p).toPath()), "UTF-8"); } catch (Exception e) { return null; } }
    static void wr(String p, String t) throws Exception { new File(p).getParentFile().mkdirs(); Files.write(new File(p).toPath(), t.getBytes("UTF-8")); }
    public static void main(String[] a) throws Exception {
        final String R = a[0], ST = R + "/data/nemesis/jmk-autoplay";
        final boolean park = a[2].equals("p");
        final RepairGuard.Park P = new RepairGuard.Park() { public String why() { return park ? "" : "gear d"; } };
        final RepairGuard.Log L = new RepairGuard.Log() { public void line(String s) { } };
        final File me = new File(R + "/proc/" + java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0]); me.mkdirs();
        FwRepair d = new FwRepair(new FwRepair.Env() {
            public boolean installed() { return true; }
            public boolean rebooted() { return !new File(ST + "/marked").exists(); }
            public boolean settled() { return true; }
            public String livepatch() { return "on"; }
            public String firmware() { return rd(R + "/fw"); }
            public String cfg() { return new File(R + "/ap.up").exists() ? "on" : "stock"; }
            public boolean applied(String c) { return "on".equals(c); }
            public int pending(String c) { return "stock".equals(c) ? 3 : 0; }
            public String facts(String c) { return "cfg=" + c; }
            public String missing() { return new File(R + "/ap.features").exists() ? "" : "carplay missing"; }
            public boolean on() { return true; }
            public String read(String f) { return rd(ST + "/" + f); }
            public boolean write(String f, String t) { try { wr(ST + "/" + f, t); return true; } catch (Exception e) { return false; } }
            public String held() { String w = P.why(); if (w.length() > 0) return "park: " + w; w = RepairGuard.busy(R); return w.length() > 0 ? "busy: " + w : ""; }
            public String first() { return RepairGuard.hudFirst(R); }
            public KindsRepair.Result repair() {
                RepairGuard.Result r = RepairGuard.run(R, R + "/system/xbin/nemesis", "jmk-autoplay", "firmware", P, R + "/ap.out", 20000, L);
                if (System.getenv("AP_CUT") != null) Runtime.getRuntime().halt(9);   // the unit goes off in the run
                return new KindsRepair.Result(r.rc, r.timeout, r.ms, r.last, r.why);
            }
            public void markNow() { try { wr(ST + "/marked", "1"); } catch (Exception e) { throw new RuntimeException(e); } }
            public String version() { return "9.9.9"; }
            public void log(String l) { System.out.println(l); }
            public void report(String m, String x) { }
            public void post(Runnable r) { r.run(); }
        });
        long now = 200;
        for (int i = Integer.parseInt(a[1]); i > 0; i--) { d.look(now); now += 30; }
        me.delete();
        System.out.println("looked");
    }
}
