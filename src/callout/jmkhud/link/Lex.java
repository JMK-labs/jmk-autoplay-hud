package jmkhud.link;

/** Generated file; do not edit. */
public final class Lex {
    private Lex() {}

    public static final int HOTSPOT_ON = 0;
    public static final int BRIDGE_SPP = 1;
    public static final int SKIP = 2;
    public static final int GATE = 3;
    public static final int THREAD = 4;
    public static final int CALL_LINE = 5;
    public static final int HOLD = 6;
    public static final int GATE_LINE = 7;
    public static final int SERVICE = 8;
    public static final int CONNECT_FAILED = 9;
    public static final int HELLO_NOT_OK = 10;
    public static final int LATE = 11;
    public static final int NO_ANSWER = 12;
    public static final int OWN_START = 13;
    public static final int SERVER_UID = 14;
    public static final int NOT_ROOT = 15;
    public static final int UNSUPPORTED = 16;
    public static final int KEEP_ASK = 17;
    public static final int KEEP_NOTE = 18;
    public static final int NO_ANSWER_ANY = 19;
    public static final int MS = 20;

    private static final String[] C = {
        "hotspot.on",
        "bridge-spp",
        "skip",
        "gate",
        "jmk-helper",
        "Hotspot call: on via=service hc=",
        " hold=",
        "service: gate ",
        " (service)",
        "service: connect failed (",
        "service: hello not answered ok (",
        "service: late hotspot.on ms=",
        "service: no answer hotspot.on ",
        " ms -> own start",
        "service: server uid ",
        " not root",
        "service: unsupported by peer proto=",
        "keep.ask",
        "keep.note",
        "service: no answer ",
        " ms",
    };

    /** The text of an id, or null for an id that does not exist. */
    public static String get(int id) { return id < 0 || id >= C.length ? null : C[id]; }

    public static int count() { return C.length; }
}
