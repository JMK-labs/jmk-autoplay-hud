package com.jmk.hud;

public final class MainOwner {
    public static final int ROLE_AA = 1;
    public static boolean aaMay = true;
    public static int asked;
    public static boolean canClear(int role) { asked++; return role == ROLE_AA && aaMay; }
}
