package com.daudio.app.dipo.e;

/** the test double of the DiPO bridge's lane entry (the stock applyLanes): it decodes the message again through RawLanes and records what came out */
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
