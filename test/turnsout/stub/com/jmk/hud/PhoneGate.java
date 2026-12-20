package com.jmk.hud;
/** test stub (test/turnsout): the HUD switch's gate; its own test is test/phonegate (PhoneGateTest) */
public final class PhoneGate {
    static boolean off;
    static int asked;
    public static boolean off() { asked++; return off; }
    public static boolean offNoClear() { return off; }
}
