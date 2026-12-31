package com.daudio.app.dipo.e;


public final class u {
    public static int calls;
    public static int lastLanes = -9;
    public static Object lastMsg;

    private u() { }

    public static void applyLanes(Object msg) {
        calls++;
        lastMsg = msg;
        lastLanes = com.jmk.hud.RawLanes.decode(msg);
    }
}
