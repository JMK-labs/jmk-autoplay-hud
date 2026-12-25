package com.jmk.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * JVM tests of {@link NaviPri} (navigation side of navi_pri, PROCESS-FLOWS 6y) and of the value agreement with {@link PhoneGate}:
 * the switch off = today's answers and nothing written, the route events, the published line and its refresh, the take-back, a dead navigation,
 * a throwing environment, no thread of ours (the writes ride the hook calls, at most one per 2.5 s), and the NaviBar / NaviJunctionGate reads.
 */
public final class NaviPriTest {
    static int ok, bad;

    static void check(String what, boolean good) {
        if (good) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    /** one fake for the writer (NaviPri.Env) and the reader (PhoneGate.Env): the same "file" */
    static final class Fake implements NaviPri.Env, PhoneGate.Env {
        final Map<String, String> props = new HashMap<String, String>();
        String file;            // null = no file
        long now = 100000L;
        long boot = 1765000000L;   // this boot's start, wall-clock seconds (writer and reader read the same clock)
        int publishes, unpublishes, propReads, fileReads;
        final Map<String, Integer> readsOf = new HashMap<String, Integer>();

        int reads(String key) {
            Integer n = readsOf.get(key);
            return n == null ? 0 : n.intValue();
        }
        boolean throwProp, throwPublish, failPublish;
        final List<String> logs = new ArrayList<String>();
        Runnable duringPublish;

        @Override
        public String getProp(String key) {
            propReads++;
            readsOf.put(key, Integer.valueOf(reads(key) + 1));
            if (throwProp) throw new RuntimeException("prop");
            String v = props.get(key);
            return v == null ? "" : v;
        }

        @Override
        public long nowMs() {
            return now;
        }

        @Override
        public long bootSec() {
            return boot;
        }

        @Override
        public boolean publish(String line) {
            if (throwPublish) throw new RuntimeException("disk");
            publishes++;
            if (duringPublish != null) {
                Runnable r = duringPublish;
                duringPublish = null;
                r.run();
            }
            if (failPublish) return false;
            file = line;
            return true;
        }

        @Override
        public boolean publishWho(String line) {
            return true;   // 6z.6: test/ev looks at it
        }

        @Override
        public boolean unpublish() {
            unpublishes++;
            file = null;
            return true;
        }

        int routeEnds;
        boolean throwRouteEnd;

        @Override
        public void routeEnded() {
            routeEnds++;
            if (throwRouteEnd) throw new RuntimeException("restore");
        }

        @Override
        public void log(String line) {
            logs.add(line);
        }

        @Override
        public String readHead(String path, int max) {
            fileReads++;
            if (!NaviPri.FILE.equals(path) || file == null) return null;
            return file.length() > max ? file.substring(0, max) : file;
        }
    }

    static Fake setup() {
        Fake f = new Fake();
        NaviPri.env = f;
        PhoneGate.env = f;
        NaviPri.resetForTest();
        PhoneGate.resetForTest();
        return f;
    }

    static void stockOn(Fake f) {
        f.props.put(NaviPri.PROP_STOCK, "1");
    }

    static boolean readerSaysStock(Fake f) {
        return PhoneGate.naviLine(f.file, f.now, f.boot);
    }

    public static void main(String[] a) {
        // --- the switch off (the server flag off, no property): today's answers, nothing written, no thread
        Fake f = setup();
        f.file = "stock 99000 b" + f.boot + "\n";   // a value an earlier process left
        boolean same = true;
        int[][] evs = {{0x835, 1}, {0x838, 0}, {0x835, 0}, {0x33, 1}, {0x1d, 0}};
        for (int[] ev : evs) {
            NaviPri.onPost(ev[0], ev[1]);
            same &= NaviPri.route(true) && !NaviPri.route(false) && !NaviPri.stockWins();
            f.now += 300;
        }
        check("off: route(proj) == proj for every route event", same);
        check("off: nothing published", f.publishes == 0);
        check("off: a value left by an earlier process is taken away once", f.file == null && f.unpublishes == 1);
        check("off: no NaviPri log line", f.logs.isEmpty());
        for (int i = 0; i < 50; i++) {
            NaviPri.route(true);
            f.now += 100;
        }
        check("off: no further file work on later calls", f.unpublishes == 1 && f.publishes == 0);
        check("off: each property is read at most once a second (5 s of calls)", f.reads(NaviPri.PROP_STOCK) <= 7 && f.reads(NaviPri.PROP_STOCK_OFF) <= 7);
        // the false exits of leafiaProjectionRoute go through route(false) too (6y.2): with the switch off it answers false in every route state, for minutes of calls
        f = setup();
        boolean falseSame = !NaviPri.route(false);
        for (int[] ev : new int[][] {{0x835, 1}, {0x838, 0}, {0x835, 0}, {0x838, 7}}) {
            NaviPri.onPost(ev[0], ev[1]);
            for (int i = 0; i < 600; i++) {
                falseSame &= !NaviPri.route(false);
                f.now += 100;
            }
        }
        check("off (6y.2): route(false) == false for every route event over 4 min of calls", falseSame);
        check("off (6y.2): no file work, no log on the false path", f.publishes == 0 && f.unpublishes == 1 && f.logs.isEmpty());
        check("off (6y.2): the false path reads each property at most once a second", f.reads(NaviPri.PROP_STOCK_OFF) <= 250 && f.reads(NaviPri.PROP_STOCK) <= 250);
        f = setup();
        f.props.put(NaviPri.PROP_STOCK_OFF, "0");
        NaviPri.onPost(0x835, 1);
        check("off (6y.2): stock.off with any value but 1 = today", !NaviPri.route(false) && NaviPri.route(true));

        // --- on, no route event yet: the phone as today
        f = setup();
        stockOn(f);
        check("on, no stock route seen: route(true) stays true", NaviPri.route(true) && !NaviPri.stockWins());
        check("  nothing published", f.file == null && f.publishes == 0);

        // --- on + 0x835 arg 1: the stock wins, the line written at once by the hook call itself
        NaviPri.onPost(0x835, 1);
        check("on + route event 0x835 1: stockWins", NaviPri.stockWins());
        check("  the route event's own call writes \"stock <now> b<boot>\\n\" at once", f.publishes == 1 && ("stock " + f.now + " b" + f.boot + "\n").equals(f.file));
        check("  the reader takes it as stock", readerSaysStock(f));
        check("  leafiaProjectionRoute answers false (stock frames go out)", !NaviPri.route(true));
        check("  a log line for the route and one for the decision", f.logs.contains("NaviPri: stock route on (event 0x835 1)")
            && f.logs.contains("NaviPri: the stock navigation's guidance is shown (pri.stock=1, stock route on)"));
        long wrote = f.now;
        for (int i = 0; i < 24; i++) {   // 2.4 s of calls, 100 ms apart: no second write
            f.now += 100;
            NaviPri.route(true);
        }
        NaviPri.onPost(0x838, 0);
        check("  no second write inside REFRESH_MS, however many calls", f.publishes == 1 && NaviPri.writesForTest() == 1);
        f.now = wrote + NaviPri.REFRESH_MS;
        NaviPri.route(true);
        check("  the first call at REFRESH_MS (<= 3 s) writes again", NaviPri.REFRESH_MS <= 3000 && f.publishes == 2 && ("stock " + f.now + " b" + f.boot + "\n").equals(f.file));
        int before = f.publishes;
        long t = f.now;
        for (int i = 0; i < 600; i++) {   // 60 s of calls every 100 ms: one write per 2.5 s
            f.now += 100;
            NaviPri.route(true);
        }
        check("  60 s of calls every 100 ms: 24 writes (one per 2.5 s)", f.publishes - before == 24);
        check("  no delete while the stock wins", f.file != null && readerSaysStock(f));

        // --- no hook call for 8 s (the phone does not guide, or the navigation died): the reader falls back to phone
        t = f.now;
        f.now = t + PhoneGate.NAVI_STALE_MS + 2500 + 1;
        check("no hook call for 8 s after the last write: the reader says phone (today)", !readerSaysStock(f));
        NaviPri.route(true);
        check("  the next hook call writes at once (the last write is old)", readerSaysStock(f));

        // --- the stock route ends: one delete on the edge
        int del = f.unpublishes;
        NaviPri.onPost(0x835, 0);
        check("route event 0x835 0: the stock no longer wins", !NaviPri.stockWins() && NaviPri.route(true));
        check("  the value is taken back at once by one delete", f.file == null && f.unpublishes == del + 1);
        check("  the reader says phone", !readerSaysStock(f));
        for (int i = 0; i < 50; i++) {
            f.now += 100;
            NaviPri.route(true);
        }
        check("  no more file work while the phone wins", f.unpublishes == del + 1 && f.file == null);
        check("  a log line: the phone again", f.logs.contains("NaviPri: the phone's guidance is shown again"));

        // --- 0x838 alone is a route too; the rising edge writes at once even inside REFRESH_MS of the last write
        int pub = f.publishes;
        NaviPri.onPost(0x838, 7);
        check("route event 0x838: the stock wins again, written at once", NaviPri.stockWins() && !NaviPri.route(true) && f.publishes == pub + 1 && f.file != null);

        // --- other events change nothing
        NaviPri.onPost(0x33, 0);
        NaviPri.onPost(0x1d, 0);
        check("events other than 0x835 / 0x838 change nothing", NaviPri.stockWins() && f.file != null);

        // --- the user goes back to phone (the settings service clears the property)
        f.props.remove(NaviPri.PROP_STOCK);
        check("property cleared: within the 1 s cache the answer stays", !NaviPri.route(true));
        f.now += 1000;
        check("  after 1 s: today's answer", NaviPri.route(true));
        check("  the value taken back", f.file == null);

        // --- a dead navigation: the last line ages out at the reader
        f = setup();
        stockOn(f);
        NaviPri.onPost(0x835, 1);
        long t0 = f.now;
        f.now = t0 + PhoneGate.NAVI_STALE_MS;
        check("dead navigation: exactly 8 s old still stock", readerSaysStock(f));
        f.now = t0 + PhoneGate.NAVI_STALE_MS + 1;
        check("  8 s + 1 ms old: phone", !readerSaysStock(f));
        f.now = t0 - 1;
        check("  a time ahead of now (a file of an earlier boot): phone", !readerSaysStock(f));

        // --- the race: the stock stops winning (another thread) while this call writes; and a second thread during a write skips its own
        f = setup();
        stockOn(f);
        NaviPri.onPost(0x835, 1);
        f.now += NaviPri.REFRESH_MS;
        final Fake ff = f;
        final int[] inner = new int[1];
        f.duringPublish = new Runnable() {
            @Override
            public void run() {
                ff.now += NaviPri.REFRESH_MS;
                int p0 = ff.publishes;
                NaviPri.route(true);           // a second thread while the write is under way: no write of its own
                inner[0] = ff.publishes - p0;
                NaviPri.onPost(0x835, 0);   // the delete of the edge comes before this write lands
            }
        };
        NaviPri.route(true);
        check("race: a second thread during a write does not write", inner[0] == 0);
        check("race: a fall during the write is taken back by the writer (one more delete, no loop)", ff.file == null);

        // --- a write that fails: no retry, the reader sees nothing (phone), nothing thrown
        f = setup();
        stockOn(f);
        f.failPublish = true;
        NaviPri.onPost(0x835, 1);
        int tries = f.publishes;
        NaviPri.route(true);
        NaviPri.route(true);
        check("write fails: the navigation still draws (route false), the reader says phone", !NaviPri.route(true) && !readerSaysStock(f));
        check("  no retry inside REFRESH_MS", f.publishes == tries);

        // --- every Throwable = today's answer, or the write skipped
        f = setup();
        stockOn(f);
        f.throwProp = true;
        boolean threw = false;
        try {
            NaviPri.onPost(0x835, 1);
            check("throwing property read: route(true) stays true", NaviPri.route(true));
            check("  stockWins false", !NaviPri.stockWins());
        } catch (Throwable x) {
            threw = true;
        }
        f.throwProp = false;
        f.throwPublish = true;
        f.now += 1000;
        boolean ans = true;
        try {
            NaviPri.onPost(0x835, 1);
            ans = NaviPri.route(true);
        } catch (Throwable x) {
            threw = true;
        }
        check("nothing thrown into the stock code (property, write)", !threw);
        check("  a throwing write is skipped: the decision stands (route false), no file", !ans && f.file == null);
        f.throwPublish = false;
        f.now += NaviPri.REFRESH_MS;
        NaviPri.route(true);
        check("  the next due call writes", f.file != null);

        // --- the other navigation-side readers
        f = setup();
        check("NaviBar.phoneGuiding: false while the stock wins (no Context needed)", true);
        stockOn(f);
        NaviPri.onPost(0x835, 1);
        check("  NaviPri.stockWins true -> NaviBar.phoneGuiding false", !NaviBar.phoneGuiding());
        check("NaviJunctionGate: the stock's junction picture passes while the stock wins (no phone receipt asked)",
            NaviJunctionGate.allowStockMsg(NaviPri.route(true), NaviJunctionGate.MSG_JUNCTION, new int[] {5, 6}));

        // --- 6y.2 "1순위 폰 · 2순위 없음": stock.off=1 hides the stock navigation's guidance always
        f = setup();
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        check("stock.off, no route event seen yet: false stays false (the stock's idle frames go out)", !NaviPri.route(false));
        NaviPri.onPost(0x835, 1);
        check("stock.off + a stock route, no phone: route(false) -> true (held back as while a phone guides)", NaviPri.route(false));
        check("  a phone guiding as well: route(true) stays true", NaviPri.route(true));
        check("  stockWins false, nothing published", !NaviPri.stockWins() && f.publishes == 0 && f.file == null);
        int hid = 0;
        for (String l : f.logs) if (l.startsWith("NaviPri: the stock navigation's guidance is hidden")) hid++;
        for (int i = 0; i < 100; i++) {
            NaviPri.route(false);
            f.now += 50;
        }
        int hid2 = 0;
        for (String l : f.logs) if (l.startsWith("NaviPri: the stock navigation's guidance is hidden")) hid2++;
        check("  the hidden edge is logged once (" + hid + " / " + hid2 + ")", hid == 1 && hid2 == 1);
        check("  the route event is logged with stock.off alone", f.logs.contains("NaviPri: stock route on (event 0x835 1)"));
        check("  NaviJunctionGate holds the stock junction picture back (projRoute from route(false))",
            !NaviJunctionGate.shouldAllow(NaviJunctionGate.MSG_JUNCTION, new int[] {5, 6}, NaviPri.route(false), false, false));
        check("  NaviBar sees no stock win (phoneGuiding asks the phone apps, not NaviPri)", !NaviPri.stockWins());
        NaviPri.onPost(0x838, 0);
        check("stock.off, route selected (0x838): hidden", NaviPri.route(false));
        check("  no route end told to the restore while the route goes on", f.routeEnds == 0);
        NaviPri.onPost(0x835, 0);
        check("stock.off, the stock route ended: false again (its idle frames go out; the restore sees the falling edge)", !NaviPri.route(false));
        check("  the end is logged", f.logs.contains("NaviPri: the stock navigation's guidance is not hidden any more (its route ended; the restore forgets that route)"));
        check("  review M-a: the restore is told to forget the hidden route: at the route event and at the first frame after it (" + f.routeEnds + ")", f.routeEnds == 2);
        NaviPri.route(false);
        check("  no third tell", f.routeEnds == 2);
        NaviPri.onPost(0x835, 1);
        check("stock.off, a new route: hidden again", NaviPri.route(false));
        f.props.remove(NaviPri.PROP_STOCK_OFF);
        check("stock.off cleared: still hidden inside the 1 s cache", NaviPri.route(false));
        f.now += NaviPri.PROP_CACHE_MS;
        check("  after the cache: today's answer (false)", !NaviPri.route(false));
        check("  the clear is logged as such, the restore is not told (the route goes on: its frames are the live ones)",
            f.logs.contains("NaviPri: the stock navigation's guidance is not hidden any more (stock.off cleared)") && f.routeEnds == 2);
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        f.now += NaviPri.PROP_CACHE_MS;
        check("  stock.off set again in the same route: still shown (taken only when a route begins)", !NaviPri.route(false));

        // 6y.2 review M-b 재현: stock.off set mid-route must not freeze the guidance already shown (it waits for the next route)
        f = setup();
        NaviPri.onPost(0x835, 1);
        check("review M-b: a route with stock.off unset: shown", !NaviPri.route(false));
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        f.now += NaviPri.PROP_CACHE_MS;
        boolean midShown = true;
        for (int i = 0; i < 200; i++) {
            midShown &= !NaviPri.route(false);
            f.now += 50;
        }
        check("review M-b fixed: stock.off set mid-route: the stock guidance stays shown for the rest of the route (no frozen frame)", midShown);
        NaviPri.onPost(0x838, 0);
        check("  a route select (0x838) inside the route keeps it shown", !NaviPri.route(false));
        NaviPri.onPost(0x835, 0);
        NaviPri.route(false);
        check("  that route ends: nothing told to the restore (nothing was hidden)", f.routeEnds == 0);
        NaviPri.onPost(0x835, 1);
        check("  the next route begins with stock.off=1: hidden", NaviPri.route(false));
        // review L-b: a navigation process restarted mid-route (no route event yet) shows its guidance until the next route event
        f = setup();
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        check("review L-b: no route event in this process: shown (today's behaviour; taken at the next route event)", !NaviPri.route(false));
        // the restore throwing on the route end: the answer stays right, nothing thrown
        f = setup();
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        NaviPri.onPost(0x835, 1);
        NaviPri.route(false);
        f.throwRouteEnd = true;
        NaviPri.onPost(0x835, 0);
        boolean thr = false;
        boolean rr = true;
        try {
            rr = NaviPri.route(false);
        } catch (Throwable x) {
            thr = true;
        }
        check("a throwing restore at the route end: route(false) false, nothing thrown", !thr && !rr && f.routeEnds == 2);

        // attacker review 12-17 F2: a latched route that ends while a phone guides (hidden never rose) is forgotten too, at the route event
        f = setup();
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        NaviPri.onPost(0x835, 1);
        check("F2: a phone guides through the latched route: route(true) true", NaviPri.route(true));
        NaviPri.onPost(0x835, 0);
        check("F2 재현: the route ends under the phone: the restore is told at the event (" + f.routeEnds + ")", f.routeEnds == 1);
        check("  the phone stops: route(true) true, route(false) false, no second tell (hidden never rose)", NaviPri.route(true) && !NaviPri.route(false) && f.routeEnds == 1);
        f = setup();
        NaviPri.onPost(0x835, 1);
        NaviPri.route(true);
        NaviPri.onPost(0x835, 0);
        check("F2: a route that was not latched (stock.off unset) tells nothing (today)", f.routeEnds == 0);

        // attacker review 12-17 F3: stock.off set mid-route, then a re-route (0x835 0 / 1 with no frame between): the new route is not latched (the shown
        // stock guidance frame would be left frozen); after a frame with no route (idle) the next route is latched
        f = setup();
        NaviPri.onPost(0x835, 1);
        check("F3: a route with stock.off unset: shown", !NaviPri.route(false));
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        f.now += NaviPri.PROP_CACHE_MS;
        NaviPri.onPost(0x835, 0);
        NaviPri.onPost(0x835, 1);
        check("F3 재현: a re-route right after stock.off was set: still shown (not frozen)", !NaviPri.route(false));
        check("  logged", f.logs.contains("NaviPri: stock.off=1 but the stock guidance is on the cluster (no other frame since the last route): this route is shown"));
        NaviPri.onPost(0x835, 0);
        check("  the route ends: an idle frame goes out", !NaviPri.route(false));
        NaviPri.onPost(0x835, 1);
        check("  the next route (after that frame): hidden", NaviPri.route(false));
        f = setup();
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        NaviPri.onPost(0x835, 1);
        NaviPri.route(true);   // a phone guides through the route: its frames replace the stock's
        NaviPri.onPost(0x835, 0);
        NaviPri.onPost(0x835, 1);
        check("F3: a phone frame between the routes counts as replaced: the re-route stays latched", NaviPri.route(false));

        // stock.off beats pri.stock: the stock never wins and a published value is taken back
        f = setup();
        stockOn(f);
        NaviPri.onPost(0x835, 1);
        check("pri.stock + route: the stock wins and publishes (before stock.off)", !NaviPri.route(true) && f.file != null);
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        f.now += NaviPri.PROP_CACHE_MS;
        check("  stock.off set as well: route(true) true again (the stock does not win)", NaviPri.route(true));
        check("  the published value is taken back (the phone side reads phone)", f.file == null && !readerSaysStock(f));
        check("  route(false) not hidden: stock.off came mid-route (review M-b: taken at the next route)", !NaviPri.route(false));
        check("  stockWins false", !NaviPri.stockWins());
        NaviPri.onPost(0x835, 0);
        NaviPri.route(false);   // F3: a frame with no route goes out before the next route
        NaviPri.onPost(0x835, 1);
        check("  the next route: route(false) hidden, route(true) true, stockWins false", NaviPri.route(false) && NaviPri.route(true) && !NaviPri.stockWins());

        // a throwing property read on the false path: today's answer, nothing thrown
        f = setup();
        f.props.put(NaviPri.PROP_STOCK_OFF, "1");
        NaviPri.onPost(0x835, 1);
        f.now += NaviPri.PROP_CACHE_MS;
        f.throwProp = true;
        boolean thrown = false;
        boolean r0 = true;
        try {
            r0 = NaviPri.route(false);
        } catch (Throwable x) {
            thrown = true;
        }
        check("stock.off, a throwing property read: route(false) false, nothing thrown", !thrown && !r0);
        f.throwProp = false;

        // --- the agreement with the reader
        check("agreement: NaviPri.FILE == PhoneGate.NAVI_FILE", NaviPri.FILE.equals(PhoneGate.NAVI_FILE));
        boolean all = true;
        for (long k = 0; k <= PhoneGate.NAVI_STALE_MS; k += 250) all &= PhoneGate.naviLine(NaviPri.line(5000000L, 1765000000L), 5000000L + k, 1765000000L);
        check("agreement: every line NaviPri writes is stock for 8 s at the reader (same boot)", all);
        check("agreement: a line NaviPri wrote in the last boot is phone (review 12-16 #5)", !PhoneGate.naviLine(NaviPri.line(5000000L, 1765000000L), 5004000L, 1765009000L));
        check("agreement: the line fits the reader's 64 bytes", NaviPri.line(Long.MAX_VALUE, Long.MIN_VALUE).length() <= PhoneGate.NAVI_MAX_BYTES);

        System.out.println("NaviPriTest: " + ok + " ok, " + bad + " bad");
    }
}
