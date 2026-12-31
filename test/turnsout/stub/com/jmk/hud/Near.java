package com.jmk.hud;

public class Near {
    public static int idx = -1, len = -1;
    static int index(Object c) { return idx; }
    public static int window() { return 350; }

    public static boolean wait;
    public static boolean cpWaitTake() { boolean w = wait; wait = false; return w; }
    static int listLen(Object c) { return len; }
}
