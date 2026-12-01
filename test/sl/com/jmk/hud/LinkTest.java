package com.jmk.hud;

import android.content.Intent;
import com.daudio.app.dipo.telechips.CarPlayService;

import java.util.ArrayList;
import java.util.List;

/**
 * jmk-autoplay-hud 0.3.14: the connector Link, on the JVM (stub classes) and on the emulator against the dex that was built (the stock CarPlayService is a recording double).
 *   java com.jmk.hud.LinkTest            all cases
 *   app_process / com.jmk.hud.LinkTest dev   the cases that need no Context (the receiver and the ops)
 */
public final class LinkTest {
    static int ok, bad;
    static final List<Runnable> POSTED = new ArrayList<Runnable>();
    static final List<Long> POSTED_MS = new ArrayList<Long>();

    static void check(String what, boolean good) {
        if (good) { ok++; } else { bad++; System.out.println("FAIL " + what); }
    }

    static String log() { return Link.sink.toString(); }

    static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) n++;
        return n;
    }

    static void fresh() {
        Link.forget();
        Link.sink = new StringBuilder();
        CarPlayService.CALLS.clear();
        CarPlayService.failTake = false;
        CarPlayService.failUntake = false;
        POSTED.clear();
        POSTED_MS.clear();
        Link.sched = new Link.Sched() {
            public void post(Runnable r, long ms) { POSTED.add(r); POSTED_MS.add(Long.valueOf(ms)); }
        };
    }

    static String calls() { return CarPlayService.CALLS.toString(); }

    public static void main(String[] args) throws Exception {
        boolean dev = args.length > 0 && args[0].equals("dev");
        Link.Rx rx = new Link.Rx();

        // no service object yet: nothing is called
        fresh();
        Link.handle("take", 0);
        check("take before the CarPlay service is known: SL w none, nothing called, flag off", log().equals("SL w none\n") && calls().equals("[]") && !Link.active());
        Link.handle("give", 0);
        check("give before the service is known: SL w none", count(log(), "SL w none") == 2 && calls().equals("[]"));

        // the three ops
        fresh();
        Link.seen(new CarPlayService());
        Link.handle("take", 0);
        check("take: the stock take call with user-initiated priority and constraints, SL t, flag on", calls().equals("[take UserInitiated UserInitiated AnyTime]") && log().equals("SL t\n") && Link.active());
        check("take without ms: nothing is scheduled", POSTED.isEmpty());
        Link.handle("take", 0);
        check("take while a take is on: nothing called, SL w busy", calls().equals("[take UserInitiated UserInitiated AnyTime]") && count(log(), "SL w busy") == 1);
        check("owner 2 (accessory) is rewritten to 1 (controller) while the flag is on, SL m", Link.owner(2) == 1 && count(log(), "SL m") == 1);
        check("other owners are not touched", Link.owner(1) == 1 && Link.owner(3) == 3 && Link.owner(0) == 0 && count(log(), "SL m") == 1);
        Link.handle("give", 0);
        check("give: untake, then requestUI with an empty string, SL g", calls().equals("[take UserInitiated UserInitiated AnyTime, untake, requestUI[]]") && count(log(), "SL g") == 1 && Link.active());
        Link.handle("end", 0);
        check("end: SL d, flag off, no stock call", count(log(), "SL d") == 1 && !Link.active() && CarPlayService.CALLS.size() == 3);
        check("after end the owner is as it came", Link.owner(2) == 2 && count(log(), "SL m") == 1);
        Link.handle("end", 0);
        check("end with nothing on: still SL d, nothing else", count(log(), "SL d") == 2 && CarPlayService.CALLS.size() == 3);
        Link.handle("give", 0);
        check("give with no take: SL w state, nothing called", count(log(), "SL w state") == 1 && CarPlayService.CALLS.size() == 3);

        // bad ops
        fresh();
        Link.seen(new CarPlayService());
        Link.handle(null, 0);
        Link.handle("", 0);
        Link.handle("TAKE", 0);
        Link.handle("take ", 0);
        check("a missing, empty or wrong-case op does nothing but SL w op", count(log(), "SL w op") == 4 && calls().equals("[]") && !Link.active());

        // a stock call that throws
        fresh();
        Link.seen(new CarPlayService());
        CarPlayService.failTake = true;
        Link.handle("take", 0);
        check("a take that throws: SL w t, no SL t, the flag is off again", log().equals("SL w t\n") && !Link.active() && Link.owner(2) == 2);
        CarPlayService.failTake = false;
        Link.handle("take", 0);
        check("... and a later take works", count(log(), "SL t") == 1 && Link.active());
        CarPlayService.failUntake = true;
        Link.handle("give", 0);
        check("a give whose untake throws: SL w g, requestUI not called, no SL g, the flag stays", count(log(), "SL w g") == 1 && count(log(), "SL g") == 0 && !calls().contains("requestUI") && Link.active());

        // the optional ms: the flag drops by itself, only for the take it belongs to
        fresh();
        Link.seen(new CarPlayService());
        Link.handle("take", 15);
        check("take with ms: one call is scheduled with that ms", POSTED.size() == 1 && POSTED_MS.get(0).longValue() == 15L && Link.active());
        POSTED.get(0).run();
        check("the ms ran out: SL x, flag off, no stock call but the take", count(log(), "SL x") == 1 && !Link.active() && CarPlayService.CALLS.size() == 1);
        Link.handle("take", 9);
        Link.handle("end", 0);
        POSTED.get(1).run();
        check("an expiry of a take that was ended: nothing", count(log(), "SL x") == 1);
        Link.handle("take", 7);
        POSTED.get(1).run();
        check("an expiry of an earlier take does not end a later one", Link.active() && count(log(), "SL x") == 1);
        POSTED.get(2).run();
        check("the later take's own expiry does", !Link.active() && count(log(), "SL x") == 2);

        // the receiver: extras as an authorised sender gives them
        fresh();
        Link.seen(new CarPlayService());
        rx.onReceive(null, new Intent().putExtra("op", "take").putExtra("ms", 20L));
        check("receiver: op take with a long ms", calls().equals("[take UserInitiated UserInitiated AnyTime]") && POSTED_MS.size() == 1 && POSTED_MS.get(0).longValue() == 20L);
        rx.onReceive(null, new Intent().putExtra("op", "give"));
        rx.onReceive(null, new Intent().putExtra("op", "end"));
        check("receiver: give and end", count(log(), "SL g") == 1 && count(log(), "SL d") == 1 && !Link.active());
        rx.onReceive(null, new Intent().putExtra("op", "take").putExtra("ms", "30"));
        check("receiver: ms as a string is read", POSTED_MS.size() == 2 && POSTED_MS.get(1).longValue() == 30L);
        Link.handle("end", 0);
        rx.onReceive(null, new Intent().putExtra("op", "take").putExtra("ms", "not a number"));
        check("receiver: an unreadable ms is a refusal, nothing called again", count(log(), "SL w op") == 1 && CarPlayService.CALLS.size() == 4);
        rx.onReceive(null, null);
        rx.onReceive(null, new Intent());
        rx.onReceive(null, new Intent().putExtra("op", "ending"));
        check("receiver: a null intent, no op, another op: SL w op each, nothing called", count(log(), "SL w op") == 4 && CarPlayService.CALLS.size() == 4);

        if (!dev) {
            // the registration (the JVM context double records it)
            fresh();
            android.content.Context c = new android.content.Context();
            android.content.Context.REG.clear();
            Link.register(c);
            Link.register(c);
            check("register: once, for the action, with the sender permission", android.content.Context.REG.size() == 1 && android.content.Context.REG.get(0).equals("com.jmk.hud.SL|android.permission.WRITE_SECURE_SETTINGS|true"));
            Link.register(null);
            check("register(null): nothing, no throw", android.content.Context.REG.size() == 1);
        }
        System.out.println("link: " + ok + " ok, " + bad + " bad");
        System.exit(bad == 0 ? 0 : 1);
    }
}
