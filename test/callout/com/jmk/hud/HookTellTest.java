package com.jmk.hud;

import java.io.IOException;
import java.util.LinkedList;
import jmkhud.link.Clock;
import jmkhud.link.Frame;
import jmkhud.link.HookClient;
import jmkhud.link.Log;
import jmkhud.link.Transport;
import jmkhud.link.Wire;

/**
 * audit 12-23: a one-way line arrives though the hook closed at once. The server here keeps the local service's rules:
 * what was written before the close is still read; a request without noreply=1 is answered; the first write to a closed end gives the connection up.
 */
public final class HookTellTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    static final class Pipe implements Transport.Conn {
        final LinkedList<String> up = new LinkedList<String>();
        boolean closed;
        public synchronized void writeLine(String l) { up.add(l); }
        public String readLine(int ms) throws IOException { throw new IOException("a one-way line reads nothing"); }
        public int peerUid() { return 0; }
        public int peerPid() { return 1; }
        public synchronized void close() { closed = true; notifyAll(); }

        /** the verbs the server handled after the hook had closed */
        synchronized String serve() throws Exception {
            while (!closed) wait(5000);
            StringBuilder b = new StringBuilder();
            for (String l : up) {
                Frame f = Wire.decode(l);
                b.append(b.length() > 0 ? " " : "").append(f.name).append("hello".equals(f.name) ? "" : ":" + f.get("n"));
                if (!"1".equals(f.get("noreply"))) return b + " (gave up: its answer met a closed end)";
            }
            return b.toString();
        }
    }

    public static void main(String[] a) throws Exception {
        final Pipe[] last = new Pipe[1];
        Clock clock = new Clock() { public long el() { return System.nanoTime() / 1000000L; } };
        HookClient h = new HookClient(new Transport.Connector() { public Transport.Conn open() { return last[0] = new Pipe(); } }, clock, new Log() { public void line(String s) { } }, "hud-dipo", "1");
        for (int i = 0; i < 3; i++) {
            h.tell("some.note", Frame.kv("n", String.valueOf(i)));
            eq("one-way line " + i, "hello some.note:" + i, last[0].serve());
        }
        System.out.println("HookTellTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}
