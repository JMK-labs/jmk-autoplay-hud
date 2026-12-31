package com.jmk.hud;

final class Out {
    static final java.util.List<String> CL = new java.util.ArrayList<String>();
    static void cl(String proj, int idx, int far, int display, float dir) { CL.add(proj + " " + idx + " " + far + " " + display + " " + dir); }
    static int m = -7;
    static void metres(int v) { m = v; }
    static int twin(int far) { return far == 3 ? 112 : 0; }
}
