package com.hkmc.cluster;
import java.io.FileOutputStream;
/** test stand-in: every call is written to $FAKE_CALLS, one line each */
public class NavigationCluster {
    static Object mService = new Object();
    public static class CrossroadName { public String name; }
    static void rec(String s) {
        try { FileOutputStream o = new FileOutputStream(System.getenv("FAKE_CALLS"), true); o.write((s + "\n").getBytes("UTF-8")); o.close(); } catch (Exception e) { throw new RuntimeException(e); }
    }
    static String hex(byte[] b) { StringBuilder sb = new StringBuilder(); for (byte x : b) sb.append(String.format("%02x", x & 255)); return sb.toString(); }
    public NavigationCluster(android.content.Context c) { rec("new"); }
    public void responseNaviAliveStatus(boolean b) { rec("alive " + b); }
    static int ops;
    public void updateOperationStatus(int i) {   // $FAKE_FAIL_END names a flag file: while it is there, the second operation call of a process (the end's) fails once (the flag is taken)
        String f = System.getenv("FAKE_FAIL_END");
        if (++ops >= 2 && f != null && new java.io.File(f).delete()) { rec("op " + i + " FAILED"); throw new IllegalStateException("cluster refused"); }
        rec("op " + i);
    }
    public void updateTBTInfo(int a, int b, float c, float d, int e, int f, int g, int h, int i) { rec("tbt " + a + " " + b + " " + c + " " + d + " " + e + " " + f + " " + g + " " + h + " " + i); }
    public void updateTPCrossroadName(CrossroadName n) throws Exception { rec("cross " + hex(n.name.getBytes("UTF-16LE"))); }
    public void updateTPTurnListNew(byte[] b) { rec("list " + hex(b)); }
}
