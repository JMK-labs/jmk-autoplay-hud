package com.ev6.cpwl;


public final class Bridge {
    static boolean sSession;
    static String sAddr;
    static volatile boolean sUsb, sCpClient, sCpWireless;

    public static final java.util.List<String> UP = new java.util.ArrayList<String>();

    private Bridge() { }

    public static void set(boolean session, String addr) { sSession = session; sAddr = addr; sUsb = false; sCpClient = false; sCpWireless = false; UP.clear(); }

    public static void flags(boolean usb, boolean client, boolean wireless) { sUsb = usb; sCpClient = client; sCpWireless = wireless; }

    public static boolean session() { return sSession; }

    static void onSppUp(String a) { UP.add(a); }
}
