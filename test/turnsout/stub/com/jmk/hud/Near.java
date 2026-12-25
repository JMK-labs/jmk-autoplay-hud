package com.jmk.hud;
/** the route guidance list the test sets: first entry and length */
public class Near {
    public static int idx = -1, len = -1;
    static int index(Object c) { return idx; }
    public static int window() { return 350; }
    /** 0.8.5: the update waits for its own distance (CpWaitTest has the real one) */
    public static boolean wait;
    public static boolean cpWaitTake() { boolean w = wait; wait = false; return w; }
    static int listLen(Object c) { return len; }
}
