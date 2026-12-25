package com.jmk.hud;

import java.util.HashMap;
import java.util.Map;

/** JVM test of AaReady: the answer for every state of the stock's phone entry, and that nothing else is touched. The stand-ins keep the stock's shape and order of steps. */
public final class AaReadyTest {
    static int ok, bad;
    static int props;
    static String off = "";

    static void check(String what, boolean cond) {
        if (cond) ok++; else { bad++; System.out.println("FAIL " + what); }
    }

    static final class Entry { Object mDevice = "phone"; Object mDevice_Registry; }
    static final class OldEntry { Object mCthread; }

    /** The stock's connectWireless / setProjectionThread / handleStartRequest, with the guard where h41_wire puts it. */
    static final class Explorer {
        final HashMap<String, Object> mALConnectedThread = new HashMap<String, Object>();
        final StringBuilder did = new StringBuilder();
        void setProjectionThread(String a) {
            Entry e = (Entry) mALConnectedThread.get(a);
            if (e == null) { did.append("no-thread "); return; }
            did.append("registry=").append(e.mDevice_Registry.toString()).append(' ');   // the stock's unchecked read
        }
        void connectWireless(String a) {
            if (AaReady.unanswered(this, a)) return;
            setProjectionThread(a);
            did.append("connect ");
        }
        void handleStartRequest(String a) {
            if (!mALConnectedThread.containsKey(a)) return;
            if (AaReady.unanswered(this, a)) return;
            did.append("success ");
            setProjectionThread(a);
        }
    }
    static final class NoMap { int x; }
    static final class NullMap { final HashMap<String, Object> mALConnectedThread = null; }
    static final class OddMap { final String mALConnectedThread = "odd"; }
    static final class Throwing {
        final Map<String, Object> mALConnectedThread = new HashMap<String, Object>() {
            public Object get(Object k) { throw new IllegalStateException("x"); }
        };
    }

    public static void main(String[] args) {
        AaReady.sink = new StringBuilder();
        AaReady.prop = new AaReady.Prop() { public String get(String k) { props++; return AaReady.P_OFF.equals(k) ? off : null; } };

        Explorer x = new Explorer();
        x.connectWireless("A");
        check("no entry: the stock code runs (its own no-thread answer)", x.did.toString().equals("no-thread connect "));

        Entry e = new Entry();
        x = new Explorer(); x.mALConnectedThread.put("A", e);
        x.connectWireless("A"); x.handleStartRequest("A");
        check("not answered yet: neither path runs on, nothing is sent", x.did.length() == 0);
        check("not answered yet: the entry is as it was", x.mALConnectedThread.size() == 1 && x.mALConnectedThread.get("A") == e && e.mDevice_Registry == null);
        check("not answered yet: one line each, no address in it", AaReady.sink.toString().split("\n").length == 2 && AaReady.sink.indexOf(" A ") < 0);

        e.mDevice_Registry = "R"; props = 0; int said = AaReady.sink.length();
        x.connectWireless("A"); x.handleStartRequest("A");
        check("answered: both paths as the stock", x.did.toString().equals("registry=R connect success registry=R "));
        check("answered: no property read, no line", props == 0 && AaReady.sink.length() == said);

        e.mDevice_Registry = null; off = "1"; x.did.setLength(0);
        boolean npe = false;
        try { x.connectWireless("A"); } catch (NullPointerException n) { npe = true; }
        check("switch off: the stock's own crash is back (the same behaviour as without the hook)", npe && x.did.indexOf("connect") < 0);
        off = "";

        x = new Explorer(); x.mALConnectedThread.put("B", new Entry());
        check("another phone's empty entry does not count", !AaReady.unanswered(x, "A"));
        x.mALConnectedThread.put("A", new OldEntry());
        check("an entry without the field (older firmware): stock", !AaReady.unanswered(x, "A"));
        check("no map field: stock", !AaReady.unanswered(new NoMap(), "A"));
        check("a null map: stock", !AaReady.unanswered(new NullMap(), "A"));
        check("not a map: stock", !AaReady.unanswered(new OddMap(), "A"));
        check("a map that throws: stock", !AaReady.unanswered(new Throwing(), "A"));
        check("null arguments: stock", !AaReady.unanswered(null, "A") && !AaReady.unanswered(x, null));
        check("the property name fits KitKat (31)", AaReady.P_OFF.length() <= 31);

        System.out.println("AaReadyTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}
