package com.jmk.hud;
/** the cluster owner: the test says whether Android Auto may clear, and counts the asks */
public final class MainOwner {
    public static final int ROLE_AA = 1;
    public static boolean aaMay = true;
    public static int asked;
    public static boolean canClear(int role) { asked++; return role == ROLE_AA && aaMay; }
}
