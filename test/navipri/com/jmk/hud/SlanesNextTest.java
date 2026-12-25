package com.jmk.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * jmk-autoplay-hud 0.8.0 (PROCESS-FLOWS 6y.4): SlanesNext, GPM's turn now and next turn for StockLanes, on sys.jmk.hud.aacur / sys.jmk.hud.aanext.
 * Nothing written unless persist.gen5w.hud.slanes.rec is "1"; no next turn (no ahead entry 0), a status other than ACTIVE and releaseGuidance clear both;
 * off clears what was written, once. The manager here is a plain object with the GPM field names.
 */
public final class SlanesNextTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    /** the GPM manager's fields that SlanesNext reads by name */
    static final class Mgr {
        int mEvent, mTurnSide, mDisplayType;
        int[] mAheadEv = new int[4], mAheadSide = new int[4], mAheadMeters = new int[4];
    }

    static final class Fake implements SlanesNext.Env {
        final HashMap<String, String> props = new HashMap<String, String>();
        final List<String> sets = new ArrayList<String>();
        long now = 10000L;
        int reads;

        public String get(String key) { reads++; String v = props.get(key); return v == null ? "" : v; }

        public void set(String key, String value) { sets.add(key + "=" + value); props.put(key, value); }

        public long nowMs() { return now; }

        public int field(Object mgr, String name, int index) throws Exception {
            java.lang.reflect.Field f = mgr.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return index < 0 ? f.getInt(mgr) : ((int[]) f.get(mgr))[index];
        }
    }

    static String cur(Fake f) { String v = f.props.get(SlanesNext.KEY_CUR); return v == null ? "(none)" : v; }

    static String next(Fake f) { String v = f.props.get(SlanesNext.KEY_NEXT); return v == null ? "(none)" : v; }

    static String turn(Fake f) { String v = f.props.get(SlanesNext.KEY_TURN); return v == null ? "(none)" : v; }

    static void say(Fake f, Mgr m, int ev, int sd, int bt, int metres) {
        m.mEvent = ev;
        m.mTurnSide = sd;
        m.mDisplayType = bt;
        f.props.put(SlanesNext.KEY_HINT, "1;5;1;0;0;" + bt + ";" + metres + ";0;0;-1;0;9");
        f.now += 1000;
        SlanesNext.cur(m);
    }

    /** next batch (6y.7): one number per turn, for StockHold; written with slanes.on, whatever slanes.rec says, not with slhold 0;0 */
    static void turnNumber() {
        Fake f = new Fake();
        SlanesNext.reset(f);
        Mgr m = new Mgr();
        eq("key length", true, SlanesNext.KEY_TURN.length() <= 31);
        say(f, m, 4, 2, 67, 100);
        eq("slanes.on not 1: no number", "(none)", turn(f));
        f.props.put(SlanesNext.PROP_ON, "1");
        f.props.put(SlanesNext.PROP_HOLD, "0;0");
        say(f, m, 4, 2, 67, 100);
        eq("slhold 0;0: no number, nothing written", "(none) 0", turn(f) + " " + f.sets.size());
        f.props.put(SlanesNext.PROP_HOLD, "");
        say(f, m, 4, 2, 67, 100);
        eq("on without slanes.rec: the number = when the turn began; the two other keys stay unwritten", "1;13000;13000 (none)", turn(f) + " " + cur(f));
        say(f, m, 4, 2, 67, 60);
        say(f, m, 4, 2, 67, 75);
        eq("nearer, a little farther: the same turn, nothing written within 5 s", "1;13000;13000", turn(f));
        for (int i = 0; i < 4; i++) say(f, m, 4, 2, 67, 30);
        eq("the same number again after 5 s", "1;18000;13000", turn(f));
        say(f, m, 4, 2, 67, 0);
        eq("no metres: the same turn", "1;18000;13000", turn(f));
        say(f, m, 4, 2, 67, 50);
        eq("20 m above the least: the same", "1;18000;13000", turn(f));
        say(f, m, 4, 2, 67, 51);
        eq("21 m above: the next right turn, told at once", "1;22000;22000", turn(f));
        f.now -= 900;
        say(f, m, 4, 1, 66, 51);
        eq("another turn 100 ms later: told at once too", "1;22100;22100", turn(f));
        SlanesNext.status(3);
        eq("rerouting: gone", "", turn(f));
        say(f, m, 4, 1, 66, 51);
        eq("the same words after a reroute: another number", "1;23100;23100", turn(f));
        SlanesNext.release();
        eq("released: gone", "", turn(f));
        say(f, m, 4, 1, 66, 51);
        f.props.put(SlanesNext.PROP_HOLD, "0;0");
        say(f, m, 4, 1, 66, 50);
        eq("switched off: gone", "", turn(f));
        eq("metres of a hint", "11000 0 0 0", SlanesNext.metres("1;6573087;1;0;0;65;11000;0;0;-1;0;2400") + " " + SlanesNext.metres("1;1;1;0;0;-1;-1;0;0;-1;0;1") + " " + SlanesNext.metres("") + " " + SlanesNext.metres(null));
    }

    public static void main(String[] args) {
        Fake f = new Fake();
        SlanesNext.reset(f);
        Mgr m = new Mgr();
        m.mEvent = 4;
        m.mTurnSide = 1;
        m.mDisplayType = 70;
        m.mAheadEv[0] = 4;
        m.mAheadSide[0] = 2;
        m.mAheadMeters[0] = 528;
        // off (slanes.rec absent): nothing written
        SlanesNext.cur(m);
        SlanesNext.ahead(m);
        eq("off: nothing written", 0, f.sets.size());
        f.props.put(SlanesNext.PROP_REC, "0");
        f.now += 1000;
        SlanesNext.cur(m);
        eq("off ('0'): nothing written", 0, f.sets.size());
        int r0 = f.reads;
        for (int i = 0; i < 20; i++) SlanesNext.cur(m);
        eq("off: no property read within the second", r0, f.reads);
        // on
        f.props.put(SlanesNext.PROP_REC, "1");
        f.now += 1000;
        SlanesNext.cur(m);
        SlanesNext.ahead(m);
        eq("on: the turn now", "1;12000;4;1;70", cur(f));
        eq("on: the next (ahead entry 0)", "1;12000;4;2;528", next(f));
        int n = f.sets.size();
        f.now += 100;
        SlanesNext.ahead(m);
        eq("on: the same within 5 s -> no write", n, f.sets.size());
        m.mAheadMeters[0] = 500;
        SlanesNext.ahead(m);
        eq("on: a change within 250 ms -> no write", n, f.sets.size());
        f.now += 200;
        SlanesNext.ahead(m);
        eq("on: a change after 250 ms -> written", "1;12300;4;2;500", next(f));
        f.now += 5000;
        n = f.sets.size();
        SlanesNext.ahead(m);
        eq("on: the same after 5 s -> written again (fresh for StockLanes' 15 s)", n + 1, f.sets.size());
        // no next turn: ahead entry 0 not ok -> the next cleared, nothing written for it
        SlanesNext.list(0);
        eq("no next turn -> the next cleared", "", next(f));
        n = f.sets.size();
        SlanesNext.list(0);
        eq("no next turn again -> no second write", n, f.sets.size());
        SlanesNext.list(1);
        eq("entry 0 ok -> list writes nothing (ahead does)", n, f.sets.size());
        eq("the turn now stays", "1;12000;4;1;70", cur(f));
        f.now += 1000;
        SlanesNext.ahead(m);
        eq("ahead again -> written", "1;18300;4;2;500", next(f));
        // re-audit 12-19 F2: onAheadEnd(0) and sendClusterAhead's early return (no ok entry) clear the next too: list(count), 0 or less = none
        f.now += 1000;
        SlanesNext.list(-1);
        eq("F2: a count below 0 (onAheadEnd) -> the next cleared", "", next(f));
        f.now += 1000;
        SlanesNext.ahead(m);
        eq("F2: ahead again after the clear -> written", "1;20300;4;2;500", next(f));
        n = f.sets.size();
        SlanesNext.list(3);
        eq("F2: a count of 3 -> nothing", n, f.sets.size());
        SlanesNext.list(0);
        eq("F2: a count of 0 (no ok entry) -> the next cleared", "", next(f));
        eq("F2: the turn now stays", "1;12000;4;1;70", cur(f));
        f.now += 1000;
        SlanesNext.ahead(m);
        // rerouting / inactive: both cleared; ACTIVE: nothing
        n = f.sets.size();
        SlanesNext.status(1);
        eq("status ACTIVE -> nothing", n, f.sets.size());
        SlanesNext.status(3);
        eq("status 3 (rerouting) -> both cleared", "|", cur(f) + "|" + next(f));
        f.now += 1000;
        SlanesNext.cur(m);
        SlanesNext.ahead(m);
        SlanesNext.status(2);
        eq("status 2 (inactive) -> both cleared", "|", cur(f) + "|" + next(f));
        f.now += 1000;
        SlanesNext.cur(m);
        SlanesNext.ahead(m);
        SlanesNext.release();
        eq("releaseGuidance -> both cleared", "|", cur(f) + "|" + next(f));
        n = f.sets.size();
        SlanesNext.release();
        eq("release again -> no write", n, f.sets.size());
        // off after on: what we wrote cleared once
        f.now += 1000;
        SlanesNext.cur(m);
        SlanesNext.ahead(m);
        f.props.put(SlanesNext.PROP_REC, "");
        f.now += 1000;
        SlanesNext.cur(m);
        eq("off after on -> both cleared", "|", cur(f) + "|" + next(f));
        n = f.sets.size();
        f.now += 1000;
        SlanesNext.ahead(m);
        eq("off: no further write", n, f.sets.size());
        // a manager without the fields, null, a short array: nothing, no throw
        f.props.put(SlanesNext.PROP_REC, "1");
        f.now += 1000;
        n = f.sets.size();
        SlanesNext.cur(new Object());
        SlanesNext.ahead(null);
        Mgr e = new Mgr();
        e.mAheadEv = new int[0];
        SlanesNext.ahead(e);
        eq("no fields / null / empty array -> nothing written", n, f.sets.size());
        eq("keys 31 bytes or fewer", true, SlanesNext.KEY_CUR.length() <= 31 && SlanesNext.KEY_NEXT.length() <= 31 && SlanesNext.PROP_REC.length() <= 31);
        eq("the same keys as StockLanes", true, SlanesNext.KEY_CUR.equals(StockLanes.KEY_CUR) && SlanesNext.KEY_NEXT.equals(StockLanes.KEY_NEXT)
                && SlanesNext.PROP_REC.equals(StockLanes.PROP_REC));
        // the record StockLanes reads back
        f.now += 1000;
        SlanesNext.ahead(m);
        long[] p = StockLanes.parseRec(next(f), f.now + 300);
        eq("StockLanes reads what SlanesNext writes", "4/2/500/300", p[0] + "/" + p[1] + "/" + p[2] + "/" + p[3]);
        // 0.8.3 audit #6: hud_slv2 OFF -> SlanesNext.cur writes exact 5-field 0.8.2 string and deduplicates within 5 s
        f.props.remove(SlanesNext.PROP_V2_ON);
        f.now += 1000;
        SlanesNext.cur(m);
        String cOff = cur(f);
        eq("audit #6: v2 OFF -> exact 5 fields (no kmh 6th field)", 5, cOff.split(";").length);
        int setsBefore = f.sets.size();
        for (int i = 0; i < 4; i++) {
            f.now += 500;
            SlanesNext.cur(m);
        }
        eq("audit #6: v2 OFF -> dedup holds within 5 s (zero extra setprop)", setsBefore, f.sets.size());
        eq("audit #6: PROP_V2_ON <= 31B and matches LaneEngineV2.PROP_ON", true,
                SlanesNext.PROP_V2_ON.length() <= 31 && SlanesNext.PROP_V2_ON.equals(LaneEngineV2.PROP_ON));
        turnNumber();
        System.out.println("SlanesNextTest: " + ok + " ok, " + bad + " bad");
    }
}
