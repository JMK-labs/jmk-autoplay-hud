package com.jmk.hud;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.HashMap;

import com.tcc.iap2.Iap2NotiMsg;

/**
 * jmk-autoplay-hud 0.3.8: the lane index in RawLanes (the LaneGuidanceIndex of 0x5204 against the current maneuver's, 0x5201 item 16 / 0x5202 item 12), the log line "cp lane: idx= cur=
 * n= st= hl=", the lane-hold observation (the display stays as it was) and the real hold behind the switch persist.gen5w.hud.tr.lhold.on; java com.jmk.hud.LaneHoldTest
 */
public final class LaneHoldTest {
    /** slot l with arbitrary values (wait, stale on, far on, cur, index floor, hold off, lead); SLH: the hold on */
    static final String SL = "1;800;1;1;0;4;0;1100", SLH = "1;800;1;1;0;4;1;1100", SL_NOFAR = "1;800;1;0;0;4;0;1100", SL_NOSTALE = "1;800;0;1;0;4;0;1100";
    static int fails;
    static String log = "", lastHold = "", holdAll = "", allErr = "";
    static final HashMap<String, String> P = new HashMap<String, String>();

    static void check(String what, boolean ok) {
        if (!ok) { fails++; System.out.println("FAIL " + what); } else System.out.println("ok   " + what);
    }

    static byte[] tlv(int id, int... v) {
        byte[] b = new byte[4 + v.length];
        b[0] = (byte) ((b.length >> 8) & 255); b[1] = (byte) (b.length & 255); b[2] = (byte) (id >> 8); b[3] = (byte) id;
        for (int i = 0; i < v.length; i++) b[4 + i] = (byte) v[i];
        return b;
    }

    static byte[] i16(int id, int v) { return tlv(id, (v >> 8) & 255, v & 255); }

    static byte[] cat(byte[]... p) {
        int n = 0;
        for (byte[] x : p) n += x.length;
        byte[] r = new byte[n]; int o = 0;
        for (byte[] x : p) { System.arraycopy(x, 0, r, o, x.length); o += x.length; }
        return r;
    }

    static byte[] lane(int idx, int status, int[] angles, int hl) {
        byte[][] parts = new byte[angles.length + 3][];
        parts[0] = i16(0, idx);
        parts[1] = tlv(1, status);
        for (int i = 0; i < angles.length; i++) parts[2 + i] = i16(2, angles[i]);
        parts[2 + angles.length] = i16(3, hl);
        return cat(parts);
    }

    /** a 0x5204: component 0, LaneGuidanceIndex idx (item 1, two bytes), one lane (item 2) with the given status */
    static Iap2NotiMsg lanes(int idx, int status) {
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(0, 0xb, new byte[] { 0, 7 }));
        m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(1, 0xb, new byte[] { (byte) (idx >> 8), (byte) idx }));
        m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(2, 0xb, lane(0, status, new int[] { 0, 90 }, 90)));
        return m;
    }

    /** a route message with a LaneGuidanceIndex item: id 16 (0x5201) or 12 (0x5202), as an int array or two bytes */
    static Iap2NotiMsg cur(int id, int v, boolean asInt) {
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        Iap2NotiMsg.Iap2ObjItem it = new Iap2NotiMsg.Iap2ObjItem(id, asInt ? 5 : 0xb, asInt ? null : new byte[] { (byte) (v >> 8), (byte) v });
        if (asInt) it.ints = new int[] { v };
        m.group.items.add(it);
        return m;
    }

    static int run(final Object m) {
        PrintStream old = System.err;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        System.setErr(new PrintStream(b));
        int r;
        try { r = RawLanes.decode(m); } finally { System.setErr(old); }
        log = b.toString();
        for (String l : log.split("\n")) if (l.contains("cp lane: hold ")) { lastHold = l; holdAll += l + "\n"; }
        return r;
    }

    static int count(String s, String k) { int n = 0, i = 0; while ((i = s.indexOf(k, i)) >= 0) { n++; i += k.length(); } return n; }

    /** the stub Log writes to System.err: collect every "cp lane: hold" line a call produced */
    static void errHold() {
        final java.io.PrintStream real = System.err;
        System.setErr(new PrintStream(new java.io.OutputStream() {
            StringBuilder line = new StringBuilder();
            public void write(int c) {
                if (c == '\n') { String l = line.toString(); line.setLength(0); allErr += l + "\n"; if (l.contains("cp lane: hold ")) { lastHold = l; holdAll += l + "\n"; } real.println(l); } else line.append((char) c);
            }
        }, true));
    }

    public static void main(String[] x) {
        errHold();
        Vals.set(null, SL, null, null, null, null);
        Trig.env = new Trig.Env() {
            public int kmh() { return 50; }

            public String prop(String key) { String v = P.get(key); return v == null ? "" : v; }
        };
        StringBuilder sink = new StringBuilder();
        Trig.sink = sink; Trig.clock = 1000000L; Trig.reset();

        // the current lane index is unknown: the lanes are drawn as before, the log line says cur=-
        int n = run(lanes(5, 1));
        check("no current index: the lane is decoded (1)", n == 1);
        check("  the log line: idx=5 cur=- n=1 st=1 hl=90", log.contains("cp lane: idx=5 cur=- n=1 st=1 hl=90") && !log.contains("hold"));
        check("  no lane-hold line", count(sink.toString(), "code=lane-hold") == 0);

        // the current index comes from 0x5201 item 16 (an int or two bytes); 0.3.9: not from 0x5202 item 12; items 17 / 18 give count / shown
        RawLanes.cur(cur(16, 3, true), 1);
        check("0x5201 item 16 = 3 is the current index", Evt.curLane() == 3);
        RawLanes.cur(cur(12, 4, false), 2);
        check("0.3.9: 0x5202 item 12 (the linked lane of one maneuver) is NOT the current index", Evt.curLane() == 3);
        RawLanes.cur(cur(12, 4, false), 1);
        check("  an item 12 in a route update is not it either", Evt.curLane() == 3);
        RawLanes.cur(cur(16, 4, false), 1);
        check("0x5201 item 16 as two bytes = 4 is the current index", Evt.curLane() == 4);
        RawLanes.cur(cur(7, 9, true), 1);
        check("another item id is not taken", Evt.curLane() == 4);
        RawLanes.cur(null, 1);
        check("a null message changes nothing", Evt.curLane() == 4);
        check("count and shown: not seen yet (-1)", Evt.curInfo(1) == -1 && Evt.curInfo(2) == -1);
        RawLanes.cur(cur(17, 3, true), 1);
        RawLanes.cur(cur(18, 1, true), 1);
        check("0x5201 items 17 and 18: count 3, shown 1", Evt.curInfo(1) == 3 && Evt.curInfo(2) == 1);
        check("  the index is kept (an update with other items only)", Evt.curLane() == 4);
        RawLanes.cur(cur(18, 0, true), 1);
        check("item 18 = 0: shown 0, count kept", Evt.curInfo(2) == 0 && Evt.curInfo(1) == 3);
        RawLanes.cur(cur(18, 1, false), 1);
        check("item 18 as bytes also read", Evt.curInfo(2) == 1);
        RawLanes.cur(cur(17, 3, true), 2);
        RawLanes.cur(cur(18, 0, true), 2);
        check("items 17 and 18 of a maneuver update are not taken", Evt.curInfo(2) == 1 && Evt.curInfo(1) == 3);

        // the index of the lane message is the current one: nothing to observe
        Trig.clock += 100000L;
        n = run(lanes(4, 1));
        check("same index: decoded, no hold, 'cur=4' in the line", n == 1 && log.contains("idx=4 cur=4") && !log.contains("would-hold") && !log.contains("held"));

        // another index: observed (the display stays as it is today), one lane-hold line
        n = run(lanes(5, 0));
        check("other index, switch off: still decoded (1), the line says would-hold", n == 1 && log.contains("cp lane: idx=5 cur=4 n=1 st=0 hl=90 count=3 shown=1 would-hold"));
        check("  0.3.13: this normal pair (idx = cur + 1) is no longer a lane-hold capture (only the far shape is)", count(sink.toString(), "code=lane-hold") == 0);
        n = run(lanes(5, 0));
        check("  the same message again: still no lane-hold capture", count(sink.toString(), "code=lane-hold") == 0);
        check("  all lanes grey with no maneuver data: lane-grey does not fire without a near maneuver", count(sink.toString(), "code=lane-grey") == 0);

        // the switch on: the message is held (-1: nothing is sent), the line says held
        Vals.set(null, SLH, null, null, null, null);
        Trig.clock += 10000L;
        n = run(lanes(6, 1));
        check("switch on: a lane message of another index is held: 0 lanes (0.3.10: the stock side then sends the empty frame, which clears the old picture; 0.3.9 returned -1)", n == 0);
        check("  the line says held", log.contains("idx=6 cur=4") && log.contains("held"));
        n = run(lanes(4, 1));
        check("switch on: the current maneuver's own lane message is drawn", n == 1);
        Vals.set(null, SL, null, null, null, null);
        Trig.clock += 10000L;
        n = run(lanes(6, 1));
        check("switch back off: drawn again", n == 1);

        // 0.3.22: the lane message of the NEXT maneuver is kept while it is held, and drawn when the current index reaches it within the lead
        Trig.curReset(); P.clear();
        Vals.set(null, SLH, null, null, null, null);          // hold on, lead 1100 ms
        RawLanes.clock = 100000L; com.daudio.app.dipo.e.u.calls = 0;
        RawLanes.cur(cur(16, 4, true), 1);
        Iap2NotiMsg next = lanes(5, 1);
        n = run(next);
        check("lead: the next maneuver's lanes (idx 5, cur 4) are held (0)", n == 0 && log.contains("held") && count(log, "hold held idx=5 cur=4") == 1);
        RawLanes.clock = 100600L;
        allErr = "";
        RawLanes.cur(cur(16, 5, true), 1);
        check("  the index reaches 5 after 600 ms (inside the lead): the stock lane entry is called once with that message", com.daudio.app.dipo.e.u.calls == 1 && com.daudio.app.dipo.e.u.lastMsg == next);
        check("  it came out as one drawn lane (not held again)", com.daudio.app.dipo.e.u.lastLanes == 1);
        check("  the line: hold replay idx=5 cur=5 age=600", log.length() >= 0 && lastHold.contains("hold replay idx=5 cur=5 age=600"));
        check("  7: the replay is not counted again: no 'cp lane: idx=' line, no raw count line, one 'sent again'", count(allErr, "cp lane: idx=") == 0 && count(allErr, "sent again") == 1 && count(allErr, " layout=a held") == 0);
        RawLanes.cur(cur(16, 5, true), 1);
        check("  the same index again plays nothing more", com.daudio.app.dipo.e.u.calls == 1);
        // too late: the lead (1100 ms) has gone by
        RawLanes.cur(cur(16, 4, true), 1); RawLanes.clock = 200000L;
        n = run(lanes(5, 1));
        RawLanes.clock = 201600L; com.daudio.app.dipo.e.u.calls = 0;
        RawLanes.cur(cur(16, 5, true), 1);
        check("lead: the index reached idx 5 after 1600 ms (past the lead): nothing is played", com.daudio.app.dipo.e.u.calls == 0 && lastHold.contains("hold expire idx=5 cur=5 age=1600"));
        // a newer held message takes the place of the older one (the older never showed)
        RawLanes.cur(cur(16, 4, true), 1); RawLanes.clock = 300000L;
        n = run(lanes(5, 1));
        RawLanes.clock = 300200L;
        Iap2NotiMsg newer = lanes(6, 1);
        n = run(newer);
        check("lead: a newer held message (idx 6) replaces the older (idx 5): the older is counted as expire", lastHold.contains("hold held idx=6 cur=4") && holdAll.contains("hold expire idx=5 cur=4"));
        RawLanes.cur(cur(16, 5, true), 1);
        check("  the index 5 is not the kept one's (6): it waits, nothing is played", com.daudio.app.dipo.e.u.calls == 0);
        RawLanes.clock = 300400L;
        RawLanes.cur(cur(16, 6, true), 1);
        check("  the index reaches 6 inside the lead: the newer message is played", com.daudio.app.dipo.e.u.calls == 1 && com.daudio.app.dipo.e.u.lastMsg == newer);
        // a lane of an older maneuver is dropped at once, never kept
        RawLanes.cur(cur(16, 6, true), 1); com.daudio.app.dipo.e.u.calls = 0;
        n = run(lanes(5, 1));
        check("lead: a lane of an older maneuver (idx 5, cur 6) is dropped, never kept", n == 0 && lastHold.contains("hold drop idx=5 cur=6"));
        RawLanes.cur(cur(16, 7, true), 1);
        check("  nothing is played later", com.daudio.app.dipo.e.u.calls == 0);
        // the guidance ends: nothing is kept
        RawLanes.cur(cur(16, 7, true), 1); n = run(lanes(8, 1)); RawLanes.holdReset();
        com.daudio.app.dipo.e.u.calls = 0; RawLanes.cur(cur(16, 8, true), 1);
        check("lead: the end of the guidance forgets the kept message", com.daudio.app.dipo.e.u.calls == 0);
        // no slot hold: observed only, nothing kept
        Vals.set(null, SL, null, null, null, null);
        RawLanes.cur(cur(16, 4, true), 1); com.daudio.app.dipo.e.u.calls = 0;
        n = run(lanes(5, 1));
        RawLanes.cur(cur(16, 5, true), 1);
        check("lead: with the hold off nothing is held or played again (the lane is drawn as before)", n == 1 && com.daudio.app.dipo.e.u.calls == 0);
        // lead 0 (no slot l at all): nothing is played
        Vals.set(null, SLH, null, null, null, null);
        RawLanes.clock = -1L;
        P.clear(); Trig.curReset();
        RawLanes.cur(cur(16, 4, true), 1); RawLanes.cur(cur(17, 3, true), 1); RawLanes.cur(cur(18, 1, true), 1);   // the state the checks below expect again

        // a message without an index (an older phone, or no item 1): never held, whatever the switch says
        Vals.set(null, SLH, null, null, null, null);
        Trig.clock += 10000L;
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(2, 0xb, lane(0, 1, new int[] { 0 }, 0)));
        n = run(m);
        check("no LaneGuidanceIndex in the message: drawn, idx=- in the line", n == 1 && log.contains("idx=- cur=4"));
        RawLanes.cur(cur(16, 0xFFFF, true), 1);
        // the route ended: the current index is forgotten (Near does this with route state != set)
        Trig.curReset();
        n = run(lanes(9, 1));
        check("the route ended (cur reset): drawn, even with the switch on", n == 1 && log.contains("cur=-"));
        P.clear(); Vals.set(null, SL, null, null, null, null);

        // the lane pictures feed lane-grey and lane-flip (the triggers see what was decoded)
        Trig.reset(); sink.setLength(0); Trig.clock = 5000000L;
        Trig.update("cp", "right", 150, 2, 4, 2);
        n = run(lanes(1, 0));
        check("all lanes not good while the maneuver is near: lane-grey", count(sink.toString(), "code=lane-grey") == 1);
        n = run(lanes(1, 1));
        check("a good lane re-arms lane-grey (no new line)", count(sink.toString(), "code=lane-grey") == 1);

        Trig.sink = null; Trig.clock = -1L; Trig.reset();
        System.out.println(fails == 0 ? "lanehold: passed" : "lanehold: FAILED " + fails);
        if (fails > 0) System.exit(1);
    }
}
