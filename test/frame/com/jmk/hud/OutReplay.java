package com.jmk.hud;

import java.io.BufferedReader;
import java.io.FileReader;






public final class OutReplay {
    public static void main(String[] a) throws Exception {
        Out.sink = new StringBuilder();
        Trig.clock = 0;
        final boolean off = a.length > 1 && a[1].equals("pass-off");
        Trig.env = new Trig.Env() {
            public int kmh() { return -1; }
            public String prop(String k) { return off && k.equals(Out.P_PASS_OFF) ? "1" : null; }
        };
        BufferedReader r = new BufferedReader(new FileReader(a[0]));
        String l, cur = null;
        StringBuilder o = new StringBuilder();
        while ((l = r.readLine()) != null) {
            String[] f = l.split("\t");
            if (f.length < 5) continue;
            if (!f[0].equals(cur)) { cur = f[0]; Out.reset(); }
            boolean ok = Out.decide(Integer.parseInt(f[2]), Integer.parseInt(f[3]), Long.parseLong(f[1]), Integer.parseInt(f[4]));
            o.append(l).append('\t').append(ok ? 1 : 0).append('\n');
            if (Out.sink.length() > 100000) Out.sink.setLength(0);
        }
        System.out.print(o);
    }
}
