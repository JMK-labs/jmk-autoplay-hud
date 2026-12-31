package com.jmk.hud;

public final class PhoneGate {
    static boolean off;
    static int asked;
    public static boolean off() { asked++; return off; }
    public static boolean offNoClear() { return off; }
}
