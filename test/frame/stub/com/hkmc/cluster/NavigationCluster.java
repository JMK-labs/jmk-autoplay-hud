package com.hkmc.cluster;

/** JVM stub (test/frame): records the calls Out and TbtClear make. */
public class NavigationCluster {
    public static final java.util.List<String> CALLS = new java.util.ArrayList<String>();

    public static class DestinationName { public int type; public String name; }

    public static class CrossroadName { public String name; }

    public NavigationCluster() { }

    public NavigationCluster(android.content.Context c) { }

    public void updateTBTInfo(int a, int b, float c, float d, int e, int f, int g, int h, int i) { CALLS.add("tbt " + a); }

    public void updateTBTSubInfo(float a, int b, int c, int d, int e, int f, int g, float h, int i, int j) { CALLS.add("sub"); }

    public void updateTBTSubInfo2C(int a, int b, int c, int d, int e, int f, int g, int h, int i) { CALLS.add("2c"); }

    public void updateLaneInfo(byte[] l) { CALLS.add("lanes"); }

    public void updateTPTurnListNew(byte[] l) { CALLS.add("list " + l.length + " " + (l[0] & 255) + (l.length > 1 ? " " + l[1] : "")); }

    public void updateTPCrossroadName(CrossroadName n) { CALLS.add("name " + n.name); }

    public void updateTPFlexibleDestinationName(DestinationName n) { CALLS.add("dest " + n.name); }
}
