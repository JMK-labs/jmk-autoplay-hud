package com.jmk.hud;

import android.util.Log;

import com.tcc.iap2.Iap2NotiMsg;

/**
 * jmk-autoplay-hud 0.3.3 (AGPL-3.0, as this package; JMK's own code, after the field list of hmg-seogaemo
 * (github.com/seogaemo/hmg-seogaemo, commit fbaacf7, CpLaneDecoder.java.src and .agents/carplay-tbt-external/iap2-protocol.md, AGPL-3.0): ported, adapted).
 * CarPlay lane guidance (iAP2 message 0x5204) arrives from the patched libiap2session as raw blobs: one blob per lane (param 2, repeated), each a run of
 * sub-parameters "<length BE16, includes these 4 bytes> <id BE16> <value>": 0 LaneIndex u16, 1 LaneStatus u8 (0 not good, 1 good, 2 preferred),
 * 2 LaneAngle i16 (repeated: 0 straight, negative left, positive right), 3 LaneAngleHighlight i16 (1000 = none). Other ids are ignored.
 * decode() reads the blobs of one message; the lane frame is then built by the head unit's own code (the same path as the structured items).
 * Nothing here throws: a blob that does not parse gives one log line and no lanes (-1); the caller sends nothing.
 * Log (JMKHUD): "cp lanes: raw n=<top-level items> items=<lane blobs> lanes=<decoded> layout=<a|b|ab|-> sent" or "... bad <why>"; once per session, before anything is decoded,
 * "cp lanes: raw first n=<top-level items> <id>:<type>:<len>:<hex> ..." (the bytes of params 0, 1 and 2, 256 bytes at most; param 3, the description text, only as id:type:len).
 * layout a = the blob is the param's value (the parser skips the TLV header: iAP2SessionPacketGetParam returns TLV+4); layout b = the value with its own 4-byte header in front.
 */
public final class RawLanes {
    private static final String TAG = "JMKHUD";
    private static final int MAX = 8;
    private static final int RAW = 0x0b;
    private static final int HEX_MAX = 256;
    private static boolean la, lb;
    /** 0.3.8: the LaneGuidanceIndex of the message being decoded (-1 none) */
    private static int idx = -1;
    private static int lastSig = Integer.MIN_VALUE, lastIdx = -2, lastCur = -2, lastCnt = -2, lastShown = -2;
    private static long lastLogAt;

    // ------------------------------------------------------------------------------------------------ 0.3.22: the lane hold with a lead
    /**
     * The lanes of the maneuver AFTER the current one (the app sends them a moment before the current index moves): a held message (idx above the current index) is kept, one only. When the
     * current index reaches its idx within the lead (slot l; ms), the message is decoded again by the stock applyLanes (now it is the current maneuver's: drawn). Past the lead, a newer
     * lane message, the end of the guidance or an index that went by it: dropped (counted). Nothing is kept for a lane of an older maneuver (idx below the current index): dropped at once.
     * Log (counted by the settings service as lstale.<what>): "cp lane: hold <held|replay|expire|drop> idx=<n> cur=<n> age=<ms>", at most 300 a session.
     */
    private static Object pendMsg;
    private static int pendIdx = -1;
    private static long pendAt;
    private static volatile boolean replaying;
    /** the message played again was held once more (the far rule still says hold): it is no replay */
    private static volatile boolean replayHeld;
    private static int holdLogs;
    private static final String SIG_METHOD = "applyLanes";

    /** tests set the clock (ms; -1 = the real one) */
    static long clock = -1L;

    private static long nowMs() { return clock >= 0 ? clock : System.nanoTime() / 1000000L; }

    private static void holdLog(String what, int i, int cur, long age) {
        try {
            if (holdLogs >= 300) return;
            holdLogs++;
            Log.i(TAG, "cp lane: hold " + what + " idx=" + i + " cur=" + cur + " age=" + age);
        } catch (Throwable t) {
            // a log line is never worth a failure
        }
    }

    /** a lane message of another maneuver was held: keep the next maneuver's, drop the others */
    private static synchronized void pend(Object msg, int i, int cur) {
        if (replaying) return;   // the message being played again is not held again
        if (i < 0 || cur < 0) return;
        if (pendMsg != null) {
            holdLog("expire", pendIdx, cur, nowMs() - pendAt);   // a newer message takes its place, the older one never showed
            pendMsg = null;
        }
        if (i > cur) {
            pendMsg = msg;
            pendIdx = i;
            pendAt = nowMs();
            holdLog("held", i, cur, 0);
        } else {
            holdLog("drop", i, cur, 0);
        }
    }

    /** the current maneuver index is v (0x5201 item 16): play the kept message again when it is the one that is current now and still young */
    static void onCur(int v) {
        Object m;
        int pi;
        long age;
        synchronized (RawLanes.class) {
            if (pendMsg == null) return;
            if (v < pendIdx) return;   // not there yet: it waits (the lead counts from its arrival)
            m = pendMsg;
            pi = pendIdx;
            age = nowMs() - pendAt;
            pendMsg = null;
            pendIdx = -1;
        }
        int lead = Evt.laneLead();
        if (v != pi || lead <= 0 || age > lead) {
            holdLog("expire", pi, v, age);
            return;
        }
        try {
            replaying = true;
            replayHeld = false;
            Class<?> u = Class.forName("com.daudio.app.dipo.e.u");
            u.getMethod(SIG_METHOD, Object.class).invoke(null, m);
            holdLog(replayHeld ? "drop" : "replay", pi, v, age);
        } catch (Throwable t) {
            holdLog("expire", pi, v, age);
            Evt.err("lane-replay", t);
        } finally {
            replaying = false;
        }
    }

    /** the guidance ended or the route is not set: nothing is kept */
    static synchronized void holdReset() {
        if (pendMsg != null) holdLog("expire", pendIdx, -1, nowMs() - pendAt);
        pendMsg = null;
        pendIdx = -1;
        holdLogs = 0;
    }

    private static final int[] STATUS = new int[MAX];
    private static final int[][] ANGLES = new int[MAX][];
    private static final int[][] HL = new int[MAX][];

    private RawLanes() { }

    /**
     * 0.3.8 hook (put in front of the DiPO route guidance update, kind 1, and maneuver update, kind 2, analyzers); 0.3.9: only the route guidance update (0x5201, kind 1) counts.
     * It carries the phone's lane state of the CURRENT route: item 16 = LaneGuidanceIndex (the maneuver the lanes belong to), item 17 = the lane guidance count, item 18 = lane guidance
     * shown (a bool). Each one is taken only when the message has it (an update carries the changed items only; Trig keeps the last value). Nothing changes when an item is not there.
     * The maneuver update (0x5202, kind 2) is NOT used any more: its item 12 is the linked lane of that one maneuver (the current one and the ones listed after it send one each), not the
     * current index, so it overwrote the current index with another maneuver's (0.3.8 data: lane-hold lines can be that overwrite). The call in the bridge stays, as a no-op.
     * Which items mean what is from the AGPL-3.0 HMG_Phone_Projection_TBT (ch0iiih) CpTurns.java: 1195 (item 17), 1233 (item 18), 1368 (item 12 parsed and never used), 1194 (item 16);
     * the rules, not their code (JMK's own code).
     */
    public static void cur(Object msg, int kind) {
        try {
            if (kind == 2) {   // 0.3.20: the maneuver message (0x5202) is counted by Idx (nothing else happens with it)
                Idx.man(msg);
                return;
            }
            if (kind != 1 || !(msg instanceof Iap2NotiMsg)) return;
            Iap2NotiMsg.Iap2ObjGroup g = ((Iap2NotiMsg) msg).getItemGroup();
            if (g == null) return;
            int n = g.getItemCnt();
            for (int i = 0; i < n; i++) {
                Iap2NotiMsg.Iap2ObjItem it = g.getObjItem(i);
                if (it == null) continue;
                int id = it.getItemId();
                if (id != 16 && id != 17 && id != 18) continue;
                int v = num(it);
                if (v < 0) continue;
                Evt.laneEvent(id == 16 ? 4 : id == 17 ? 5 : 6, v, 0, false);
                if (id == 16) onCur(v);   // 0.3.22: the kept lane message of the next maneuver
            }
        } catch (Throwable t) {
            Evt.err("cur-hook", t);
        }
    }

    /** a small unsigned number of an item (an int array, or one or two bytes), -1 when it is not there */
    private static int num(Iap2NotiMsg.Iap2ObjItem it) {
        int[] a = it.getItemIntArray();
        if (a != null && a.length > 0) return a[0];
        byte[] b = it.getItemByteArray();
        if (b != null && b.length == 2) return u16(b, 0);
        if (b != null && b.length == 1) return b[0] & 255;
        return -1;
    }

    /** The lanes of one 0x5204 message: their number (0 = none in it), or -1 when it must not be used. */
    public static synchronized int decode(Object msg) {
        int top = 0, items = 0, lanes = 0;
        String bad = null;
        la = false; lb = false;
        try {
            Iap2NotiMsg.Iap2ObjGroup g = msg == null ? null : ((Iap2NotiMsg) msg).getItemGroup();
            if (g == null) {
                bad = "no params";
            } else {
                top = g.getItemCnt();
                first(g, top);
                idx = -1;
                for (int i = 0; i < top && bad == null; i++) {
                    Iap2NotiMsg.Iap2ObjItem it = g.getObjItem(i);
                    if (it != null && it.getItemId() == 1) {   // 0.3.8: LaneGuidanceIndex (u16), only for the log and the capture triggers
                        byte[] ib = it.getItemByteArray();
                        if (ib != null && ib.length == 2) idx = u16(ib, 0);
                    }
                    if (it == null || it.getItemId() != 2) continue;
                    items++;
                    if (it.getItemParamType() != RAW) { bad = "param 2 is not raw (type " + it.getItemParamType() + ")"; break; }
                    if (lanes >= MAX) continue;
                    bad = lane(it.getItemByteArray(), lanes);
                    if (bad == null) lanes++;
                }
            }
        } catch (Throwable t) {
            bad = "error " + t.getClass().getName();
        }
        try {
            String lay = la && lb ? "ab" : la ? "a" : lb ? "b" : "-";
            boolean rp = replaying;   // the kept message played again: its first pass was counted, only the hold decision is taken again
            if (bad != null) {
                Log.i(TAG, "cp lanes: raw n=" + top + " items=" + items + " lanes=" + lanes + " bad " + bad);
                Evt.raw(false, lay, code(bad));
                return -1;
            }
            if (lanes > 0 && observe(lanes, rp)) {
                if (rp) replayHeld = true;
                pend(msg, idx, Evt.curLane());   // 0.3.22: the next maneuver's lanes wait for the index (lead)
                // 0.3.10: a held lane message (the far-maneuver rule, or the broad hold when its switch is on) is "no lanes": the stock side then sends the empty frame, which clears any lane
                // picture still shown (before: -1 = nothing sent, the old picture stayed)
                if (!rp) {
                    Log.i(TAG, "cp lanes: raw n=" + top + " items=" + items + " lanes=" + lanes + " layout=" + lay + " held");
                    Evt.raw(true, lay, null);
                }
                Evt.laneCleared();
                return 0;
            }
            Log.i(TAG, "cp lanes: raw n=" + top + " items=" + items + " lanes=" + lanes + " layout=" + lay + (rp ? " sent again" : " sent"));
            if (!rp) Evt.raw(true, lay, null);
            if (lanes > 0) Evt.laneSent(idx);
        } catch (Throwable t) {
            // a log line is never worth a failure
        }
        return lanes;
    }

    /**
     * 0.3.8: the lane message as the capture triggers and the log see it. One line "cp lane: idx= cur= n= st=.. hl=.. count= shown=" (0.3.9: count and shown are 0x5201 items 17 and 18, - when not seen) (at most one per 5 s unless the lanes, the index or the
     * maneuver's changed): no route text. The hold of the display (the index is not the current maneuver's) is OBSERVED unless slot l of the local JMK service (Vals) says hold; true = hold it.
     */
    private static boolean observe(int lanes, boolean again) {
        try {
            int cur = Evt.curLane(), cnt = Evt.curInfo(1), shown = Evt.curInfo(2), sig = 17;
            boolean good = false, mismatch = idx >= 0 && cur >= 0 && idx != cur;
            StringBuilder st = new StringBuilder(), hl = new StringBuilder();
            for (int i = 0; i < lanes; i++) {
                int s = STATUS[i];
                if (s == 1 || s == 2) good = true;
                sig = sig * 31 + s;
                if (i > 0) { st.append(','); hl.append(','); }
                st.append(s);
                int[] a = ANGLES[i], h = HL[i];
                int na = a == null ? 0 : a.length, nh = h == null ? 0 : h.length;
                for (int k = 0; k < na; k++) sig = sig * 31 + a[k];
                for (int k = 0; k < nh; k++) { sig = sig * 31 + h[k]; hl.append(k > 0 ? "/" : "").append(h[k]); }
                if (nh == 0) hl.append('-');
            }
            long t = System.nanoTime() / 1000000L;
            boolean far = Evt.holdFar(idx, cur), hold = far || (mismatch && Evt.holdOn());
            if (again) return hold;   // played again: the lines and the counts of the first pass stand
            if (sig != lastSig || idx != lastIdx || cur != lastCur || cnt != lastCnt || shown != lastShown || t - lastLogAt >= 5000L) {
                lastSig = sig; lastIdx = idx; lastCur = cur; lastCnt = cnt; lastShown = shown; lastLogAt = t;
                Log.i(TAG, "cp lane: idx=" + (idx < 0 ? "-" : String.valueOf(idx)) + " cur=" + (cur < 0 ? "-" : String.valueOf(cur)) + " n=" + lanes + " st=" + st + " hl=" + hl + " count=" + (cnt < 0 ? "-" : String.valueOf(cnt)) + " shown=" + (shown < 0 ? "-" : String.valueOf(shown))
                        + (far ? " held-far" : hold ? " held" : mismatch ? " would-hold" : ""));
            }
            if (idx >= 0 && cur >= 0) Evt.laneEvent(mismatch ? 1 : 2, idx, cur, false);
            Evt.laneEvent(3, sig, 0, good);
            return hold;
        } catch (Throwable t) {
            return false;
        }
    }

    /** A plain code for the counting line: noparams, notraw, short, tlv, exc. */
    private static String code(String bad) {
        if (bad.startsWith("no params")) return "noparams";
        if (bad.startsWith("param 2 is not raw")) return "notraw";
        if (bad.startsWith("lane blob short")) return "short";
        if (bad.startsWith("lane blob does not parse")) return "tlv";
        return "exc";
    }

    /** Once per session: the raw bytes of the first lane message, for settling the layout from one drive (nothing is decoded here). */
    private static void first(Iap2NotiMsg.Iap2ObjGroup g, int top) {
        try {
            if (!Evt.firstRaw()) return;
            StringBuilder s = new StringBuilder("cp lanes: raw first n=" + top);
            int left = HEX_MAX;
            for (int i = 0; i < top; i++) {
                Iap2NotiMsg.Iap2ObjItem it = g.getObjItem(i);
                if (it == null) continue;
                byte[] b = it.getItemByteArray();
                int id = it.getItemId();
                s.append(' ').append(id).append(':').append(it.getItemParamType()).append(':').append(b == null ? -1 : b.length);
                if (b != null && id <= 2 && left > 0) {
                    int n = Math.min(b.length, left);
                    s.append(':');
                    for (int k = 0; k < n; k++) { s.append(Character.forDigit((b[k] >> 4) & 15, 16)).append(Character.forDigit(b[k] & 15, 16)); }
                    left -= n;
                }
            }
            Log.i(TAG, s.toString());
        } catch (Throwable t) {
            // a log line is never worth a failure
        }
    }

    public static synchronized int status(int i) { return i >= 0 && i < MAX ? STATUS[i] : -1; }

    public static synchronized int[] angles(int i) { return i >= 0 && i < MAX ? ANGLES[i] : null; }

    public static synchronized int[] hl(int i) { return i >= 0 && i < MAX ? HL[i] : null; }

    /** One lane's blob into slot idx; null = fine, else why not. */
    static String lane(byte[] b, int idx) {
        if (b == null || b.length < 4) return "lane blob short";
        Object[] r = parse(b, 0);
        if (r != null) la = true;
        if (r == null && b.length >= 8 && u16(b, 0) == b.length && u16(b, 2) == 2) { r = parse(b, 4); if (r != null) lb = true; }   // the param's own header in front of its value
        if (r == null) return "lane blob does not parse (" + b.length + " bytes)";
        STATUS[idx] = (Integer) r[0];
        ANGLES[idx] = (int[]) r[1];
        HL[idx] = (int[]) r[2];
        return null;
    }

    /** {status, angles, highlights} of the sub-parameters from off to the end, or null when they do not tile the blob exactly. */
    private static Object[] parse(byte[] b, int off) {
        int status = -1, na = 0, nh = 0;
        int[] a = new int[16], h = new int[16];
        int p = off;
        while (p < b.length) {
            if (p + 4 > b.length) return null;
            int l = u16(b, p), id = u16(b, p + 2);
            if (l < 4 || p + l > b.length) return null;
            int vl = l - 4;
            if (id == 1) {
                if (vl == 1) status = b[p + 4] & 0xff;
                else if (vl == 2) status = u16(b, p + 4);
                else return null;
            } else if (id == 2) {
                if (vl != 2) return null;
                if (na < a.length) a[na++] = (short) u16(b, p + 4);
            } else if (id == 3) {
                if (vl != 2) return null;
                if (nh < h.length) h[nh++] = (short) u16(b, p + 4);
            }
            p += l;
        }
        if (p != b.length) return null;
        return new Object[] { status, na == 0 ? null : java.util.Arrays.copyOf(a, na), nh == 0 ? null : java.util.Arrays.copyOf(h, nh) };
    }

    private static int u16(byte[] b, int p) { return ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff); }
}
