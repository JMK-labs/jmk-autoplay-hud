package com.ev6.cpwl;

/** the flags of the real bridge the call-out reads (package-private / volatile statics there too) and its link-up entry; the setters are the test's */
public final class Bridge {
    static boolean sSession;
    static String sAddr;
    static volatile boolean sUsb, sCpClient, sCpWireless;
    /** the addresses the call-out judged again (onSppUp) */
    public static final java.util.List<String> UP = new java.util.ArrayList<String>();

    private Bridge() { }

    public static void set(boolean session, String addr) { sSession = session; sAddr = addr; sUsb = false; sCpClient = false; sCpWireless = false; UP.clear(); }

    public static void flags(boolean usb, boolean client, boolean wireless) { sUsb = usb; sCpClient = client; sCpWireless = wireless; }

    public static boolean session() { return sSession; }

    static void onSppUp(String a) { UP.add(a); }
}
