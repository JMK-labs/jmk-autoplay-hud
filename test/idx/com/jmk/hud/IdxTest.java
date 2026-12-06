package com.jmk.hud;

import com.tcc.iap2.Iap2NotiMsg;

import java.util.ArrayList;
import java.util.List;

/**
 * jmk-autoplay-hud 0.3.20: the maneuver index rule (Idx) on the Mac JVM, with fake route guidance updates (0x5201: item 1 state, item 13 maneuver list) and maneuver messages (0x5202: item 1
 * index, item 3 type). Nothing of the stock code runs: only the rule, the forget and the counting lines.
 */
public final class IdxTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    static final class Item extends Iap2NotiMsg.Iap2ObjItem {
        final int id; final int[] v;
        Item(int id, int... v) { this.id = id; this.v = v; }
        public int getItemId() { return id; }
        public int[] getItemIntArray() { return v; }
    }

    static final class Group extends Iap2NotiMsg.Iap2ObjGroup {
        final List<Item> items = new ArrayList<Item>();
        public int getItemCnt() { return items.size(); }
        public Iap2NotiMsg.Iap2ObjItem getObjItem(int i) { return items.get(i); }
    }

    static final class Msg extends Iap2NotiMsg {
        final Group g = new Group();
        Msg add(int id, int... v) { g.items.add(new Item(id, v)); return this; }
        public Iap2ObjGroup getItemGroup() { return g; }
    }

    static Msg update(int state, int... list) {
        Msg m = new Msg();
        m.add(0, 0);
        if (state != Integer.MIN_VALUE) m.add(1, state);
        if (list.length > 0) m.add(13, list);
        m.add(10, 120);
        return m;
    }

    static Msg maneuver(int idx, int type) { return new Msg().add(0, 0).add(1, idx).add(2, 1).add(3, type).add(5, 300); }

    static String last(String p) {
        List<String> l = android.util.Log.LINES;
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).startsWith(p)) return l.get(i).replaceAll(" seq=.*", "");
        return null;
    }

    static int count(String p) {
        int n = 0;
        for (String s : android.util.Log.LINES) if (s.startsWith(p)) n++;
        return n;
    }

    public static void main(String[] a) {
        Idx.reset();
        // the field pattern: 9 with a lower index in between, again and again
        eq("first update of a route", false, Idx.skip(update(1, 9)));
        eq("the same index", false, Idx.skip(update(1, 9)));
        eq("a lower index, no maneuver message for it", true, Idx.skip(update(1, 0)));
        eq("back to the high one", false, Idx.skip(update(1, 9)));
        eq("the lower one again", true, Idx.skip(update(1, 0)));
        eq("an update without the list is not ignored", false, Idx.skip(update(1)));
        eq("an update without a state is judged by its list", true, Idx.skip(update(Integer.MIN_VALUE, 0)));
        eq("skip lines: the first three of a route", "EVT cp-idx skip idx=0 highest=9 n=3", last("EVT cp-idx skip"));
        eq("... and no more until the tenth", 3, count("EVT cp-idx skip"));
        for (int i = 0; i < 6; i++) { Idx.skip(update(1, 0)); Idx.skip(update(1, 9)); }   // skipped 4..9, the high one in between each time
        eq("the ninth is not written", 3, count("EVT cp-idx skip"));
        Idx.skip(update(1, 0));                                // 10
        eq("the tenth is", "EVT cp-idx skip idx=0 highest=9 n=10", last("EVT cp-idx skip"));
        // a forward index raises the highest
        eq("the next maneuver", false, Idx.skip(update(1, 10)));
        eq("the old one (9) is now lower", true, Idx.skip(update(1, 9)));
        // a maneuver message for the lower index arrives, then the update: a route that began again
        Idx.maneuver(9, 2, 43);
        eq("a maneuver message for 9 arrived: the lower index is real", false, Idx.skip(update(1, 9)));
        eq("restart line", "EVT cp-idx restart idx=9 highest=10 why=man", last("EVT cp-idx restart"));
        eq("the highest is 9 now: 10 goes through", false, Idx.skip(update(1, 10)));
        eq("... and 9 is ignored again (the maneuver messages are used up)", true, Idx.skip(update(1, 9)));
        eq("a message for a higher index changes nothing for the lower", true, Idx.skip(update(1, 8)));
        Idx.maneuver(11, 1, 1);
        eq("11 is higher: through, raises the highest", false, Idx.skip(update(1, 11)));
        eq("a message that came before the highest was raised is gone: 10 ignored", true, Idx.skip(update(1, 10)));
        // one stray higher index must not hide the route: a lower index that keeps coming is the real one (LOW_RUN_MAX in a row are ignored)
        Idx.reset();
        eq("route at 2", false, Idx.skip(update(1, 2)));
        eq("a stray 5 goes through (it is higher)", false, Idx.skip(update(1, 5)));
        eq("the real 2 is ignored once", true, Idx.skip(update(1, 2)));
        eq("... twice", true, Idx.skip(update(1, 2)));
        eq("... three times (the limit)", true, Idx.skip(update(1, 2)));
        eq("the fourth in a row is the real one", false, Idx.skip(update(1, 2)));
        eq("restart line says run", "EVT cp-idx restart idx=2 highest=5 why=run", last("EVT cp-idx restart"));
        eq("the route goes on from 2", false, Idx.skip(update(1, 3)));
        eq("a lower index after the high one again counts from zero (a stray, not a run)", true, Idx.skip(update(1, 2)));
        eq("... and the high one resets the run", false, Idx.skip(update(1, 3)));
        eq("a route that begins lower with no state item: ignored three times, then taken", true, Idx.skip(update(Integer.MIN_VALUE, 1)) && Idx.skip(update(Integer.MIN_VALUE, 1)) && Idx.skip(update(Integer.MIN_VALUE, 1)) && !Idx.skip(update(Integer.MIN_VALUE, 1)));
        // the forget lines
        android.util.Log.LINES.clear();
        Idx.skip(update(1, 4));
        Idx.skip(update(5, 0));
        eq("forget by state: a line", "EVT cp-idx forget why=state", last("EVT cp-idx forget"));
        Idx.skip(update(5, 0));
        eq("forget with nothing kept: no second line", 1, count("EVT cp-idx forget"));
        Idx.skip(update(1, 4));
        Idx.reset();
        eq("forget by the end", "EVT cp-idx forget why=end", last("EVT cp-idx forget"));
        // the state leaves active: forget
        eq("rerouting (5): not ignored", false, Idx.skip(update(5, 0)));
        eq("after it the lowest index is the first of a new route", false, Idx.skip(update(1, 0)));
        eq("... and goes on from there", false, Idx.skip(update(1, 3)));
        eq("loading (3) forgets too", false, Idx.skip(update(3)));
        eq("a lower index after it is the first of the next route", false, Idx.skip(update(1, 1)));
        Idx.skip(update(1, 7));
        Idx.reset();
        eq("the guidance ended: 0 is the first again", false, Idx.skip(update(1, 0)));
        // other objects and broken input never throw and never ignore
        eq("not a message", false, Idx.skip("x"));
        eq("null", false, Idx.skip(null));
        eq("negative index", false, Idx.skip(update(1, -1)));

        // the maneuver message lines
        Idx.reset();
        android.util.Log.LINES.clear();
        Idx.man(maneuver(4, 2));
        eq("man: first for an index", "EVT cp-man idx=4 new type=2 fields=47", last("EVT cp-man"));
        Idx.man(maneuver(4, 1));
        eq("man: the same index again is a merge", "EVT cp-man idx=4 merge type=1 fields=47", last("EVT cp-man"));
        Idx.man(new Msg().add(1, 6));
        eq("man: no type", "EVT cp-man idx=6 new type=-1 fields=2", last("EVT cp-man"));
        Idx.man(new Msg().add(3, 2));
        eq("man: no index: no line", 3, count("EVT cp-man"));
        Idx.reset();
        Idx.man(maneuver(4, 2));
        eq("man: after a reset it is new again", "EVT cp-man idx=4 new type=2 fields=47", last("EVT cp-man"));
        eq("man: a number line only", true, android.util.Log.LINES.get(android.util.Log.LINES.size() - 1).matches("EVT cp-man idx=\\d+ (new|merge) type=-?\\d+ fields=\\d+ seq=\\d+ pid=\\d+"));
        for (int i = 0; i < 400; i++) Idx.man(maneuver(i, 2));
        eq("man: at most 300 lines a route (3 before the reset)", 303, count("EVT cp-man"));

        if (bad == 0) System.out.println("idx: all " + ok + " passed");
        else System.out.println("idx: " + bad + " FAILED, " + ok + " passed");
        if (bad != 0) System.exit(1);
    }
}
