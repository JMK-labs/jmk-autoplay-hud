package com.jmk.hud.porter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Inflater;

/**
 * jmk-autoplay-hud (AGPL-3.0): the checks hud-step runs on the car before a porter result is handed to LivePatch (PROCESS-FLOWS 6t). Java 7, API 19, run with the car's
 * dalvikvm from tools/porter/pcheck.jar.
 *
 *   PortCheck sha256 <file>                 "porter-check: sha256 <hex>": hud-step's pin of tools/porter/porter.jar (the tool shell has only md5)
 *   PortCheck dz <in.dz> <out.dex>          porter's NDZ1 file (magic, crc32, size, csize, raw deflate; NEMESIS native/livepatch.c dz_to_zip) to the plain dex; crc and size checked
 *   PortCheck verify <stock odex> <ported odex> <pack dir> <App>
 *       1. both are Dalvik odex files ("dey\n"); the odex version and the vm word equal
 *       2. the dependency list (every boot odex name and its 20-byte signature) equals the stock odex's: the port was optimised against this unit's own framework
 *       3. the class set is the stock odex's plus exactly the new classes of the pack (delta/<App>.delta "N" lines), nothing gone
 *       4. every stock class keeps the preverified flag (0x10000) it has in the stock odex
 *       5. every new class (ours) is preverified, except those jmk.meta's unverified= names (the table result itself leaves them unverified on the base build)
 *   PortCheck family <stock odex> <pack dir> <App>      (HUD 0.6.2) a pack with code families (<pack dir>/fam/<name>/, the same layout as the pack): the ONE family that fits
 *       this stock: every class the family's delta changes (its "C" lines) is a class of the stock odex. The pack itself is the family "base". "porter-check: family <name>"
 *       (exit 0); none or more than one fits: "porter-check: FAIL family …" (exit 1). hud-step ports with that family's directory.
 *   PortCheck deps <odex>                   (HUD 0.6.2, the port report's provenance) "porter-check: deps <12 hex>": AutoPlay's deps= rule (HudAsk.more, 1b33d549): the first 12 hex
 *       of the sha256 of "vm <word>\n" + "<boot odex name> <20-byte signature hex>\n" per entry (no time stamp, no crc): the framework set the car optimised against; the Mac
 *       (tools/jmk-autoplay-hud/porter/gen-table.py) computes the same from an uploaded odex
 *   PortCheck multi <dir> <verb> <args> [-- <verb> <args>]...   (HUD 0.7.1) the verbs above in ONE VM start: part n's answer line to <dir>/<n>.out, its exit code to <dir>/<n>.rc
 *       (exactly what the verb alone prints and returns), then "porter-check: multi <n> done" (exit 0); hud-step asks sha256, deps and family this way before porter
 *   Prints one line "porter-check: ok …" (exit 0) or "porter-check: FAIL <why>" (exit 1); exit 2 = usage / unreadable input.
 */
public final class PortCheck {
    private PortCheck() {}

    public static void main(String[] a) {
        if (a.length >= 1 && a[0].equals("multi")) {
            int rc = multi(a);
            System.exit(rc);
        }
        System.exit(run(a, System.out));
    }

    /** one verb: its one answer line to out, its exit code returned (the codes main has always given: 0 / 1 / 2) */
    static int run(String[] a, PrintStream out) {
        try {
            if (a.length == 3 && a[0].equals("dz")) {
                dz(new File(a[1]), new File(a[2]));
                out.println("porter-check: dz ok " + new File(a[2]).length() + " bytes");
                return 0;
            } else if (a.length == 2 && a[0].equals("sha256")) {
                java.security.MessageDigest d = java.security.MessageDigest.getInstance("SHA-256");
                d.update(read(new File(a[1])));
                StringBuilder h = new StringBuilder();
                for (byte x : d.digest())
                    h.append(String.format("%02x", x & 255));
                out.println("porter-check: sha256 " + h);
                return 0;
            } else if (a.length == 5 && a[0].equals("verify")) {
                String r = verify(read(new File(a[1])), read(new File(a[2])), new File(a[3]), a[4]);
                out.println("porter-check: " + r);
                return r.startsWith("ok") ? 0 : 1;
            } else if (a.length == 2 && a[0].equals("deps")) {
                out.println("porter-check: deps " + depsHash(read(new File(a[1]))));
                return 0;
            } else if (a.length == 4 && a[0].equals("family")) {
                String r = family(read(new File(a[1])), new File(a[2]), a[3]);
                out.println("porter-check: " + r);
                return r.startsWith("family ") ? 0 : 1;
            }
            out.println("porter-check: usage: sha256 <file> | dz <in.dz> <out.dex> | verify <stock odex> <ported odex> <pack dir> <App> | family <stock odex> <pack dir> <App> | deps <odex>");
            return 2;
        } catch (Throwable t) {
            out.println("porter-check: FAIL cannot read the input: " + t);
            return 2;
        }
    }

    /**
     * multi <dir> <verb> <args> [-- <verb> <args>]... (HUD 0.7.1: one dalvikvm start for the checks hud-step asks before porter): part n (from 1) runs as the verb alone
     * would, its one answer line goes to <dir>/<n>.out and its exit code (decimal) to <dir>/<n>.rc, written in that order; then "porter-check: multi <parts> done" (exit 0).
     * A part's code is written last, so a part with no .rc did not finish. No part, an empty one, a nested multi or a folder that cannot be written: exit 2.
     */
    static int multi(String[] a) {
        List<List<String>> parts = new ArrayList<List<String>>();
        List<String> cur = new ArrayList<String>();
        for (int i = 2; i < a.length; i++) {
            if (a[i].equals("--")) {
                parts.add(cur);
                cur = new ArrayList<String>();
            } else
                cur.add(a[i]);
        }
        parts.add(cur);
        File dir = a.length >= 2 ? new File(a[1]) : null;
        boolean bad = dir == null || !dir.isDirectory() || a.length < 3;
        for (List<String> p : parts)
            if (p.isEmpty() || p.get(0).equals("multi"))
                bad = true;
        if (bad) {
            System.out.println("porter-check: usage: multi <existing dir> <verb> <args> [-- <verb> <args>]... (no empty part, no nested multi)");
            return 2;
        }
        int n = 0;
        for (List<String> p : parts) {
            n++;
            try {
                PrintStream o = new PrintStream(new FileOutputStream(new File(dir, n + ".out")), true, "UTF-8");
                int rc;
                try {
                    rc = run(p.toArray(new String[p.size()]), o);
                } finally {
                    o.close();
                }
                FileOutputStream r = new FileOutputStream(new File(dir, n + ".rc"));
                try {
                    r.write((rc + "\n").getBytes("UTF-8"));
                } finally {
                    r.close();
                }
            } catch (Throwable t) {
                System.out.println("porter-check: FAIL multi part " + n + " could not be written: " + t);
                return 2;
            }
        }
        System.out.println("porter-check: multi " + n + " done");
        return 0;
    }

    static byte[] read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream((int) Math.max(16, f.length()));
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0)
                b.write(buf, 0, n);
            return b.toByteArray();
        } finally {
            in.close();
        }
    }

    static int u32(byte[] b, int o) {
        return (b[o] & 255) | (b[o + 1] & 255) << 8 | (b[o + 2] & 255) << 16 | (b[o + 3] & 255) << 24;
    }

    static void dz(File in, File out) throws Exception {
        byte[] b = read(in);
        if (b.length < 16 || b[0] != 'N' || b[1] != 'D' || b[2] != 'Z' || b[3] != '1')
            throw new IOException("not an NDZ1 file");
        int crc = u32(b, 4), size = u32(b, 8), csize = u32(b, 12);
        if (csize != b.length - 16 || size <= 0)
            throw new IOException("NDZ1 sizes do not fit the file");
        Inflater inf = new Inflater(true);
        byte[] src = new byte[csize + 1]; // raw deflate: one spare byte (Inflater with nowrap)
        System.arraycopy(b, 16, src, 0, csize);
        inf.setInput(src);
        byte[] dex = new byte[size];
        int got = 0;
        while (got < size && !inf.finished()) {
            int n = inf.inflate(dex, got, size - got);
            if (n == 0 && (inf.needsInput() || inf.needsDictionary()))
                break;
            got += n;
        }
        inf.end();
        CRC32 c = new CRC32();
        c.update(dex, 0, got);
        if (got != size || (int) c.getValue() != crc)
            throw new IOException("NDZ1 content does not match its crc / size");
        if (dex[0] != 'd' || dex[1] != 'e' || dex[2] != 'x')
            throw new IOException("NDZ1 content is not a dex");
        FileOutputStream o = new FileOutputStream(out);
        try {
            o.write(dex);
        } finally {
            o.close();
        }
    }

    /** odex header words: [ver as int, dexOff, dexLen, depsOff, depsLen] */
    static int[] head(byte[] o) throws IOException {
        if (o.length < 40 || o[0] != 'd' || o[1] != 'e' || o[2] != 'y' || o[3] != '\n')
            throw new IOException("not a Dalvik odex");
        return new int[] {u32(o, 4), u32(o, 8), u32(o, 12), u32(o, 16), u32(o, 20)};
    }

    /** the dependency list: vm word, then "name sig" per boot odex */
    static List<String> deps(byte[] o) throws IOException {
        int[] h = head(o);
        int d = h[3];
        List<String> r = new ArrayList<String>();
        r.add("vm " + u32(o, d + 8));
        int n = u32(o, d + 12), p = d + 16;
        for (int i = 0; i < n; i++) {
            int l = u32(o, p);
            int e = p + 4;
            while (e < p + 4 + l && o[e] != 0)
                e++;
            StringBuilder s = new StringBuilder(new String(o, p + 4, e - p - 4, "UTF-8")).append(' ');
            for (int k = 0; k < 20; k++)
                s.append(String.format("%02x", o[p + 4 + l + k] & 255));
            r.add(s.toString());
            p += 4 + l + 20;
        }
        return r;
    }

    static int uleb(byte[] b, int[] at) {
        int r = 0, s = 0, x;
        do {
            x = b[at[0]++] & 255;
            r |= (x & 127) << s;
            s += 7;
        } while ((x & 128) != 0);
        return r;
    }

    /** class descriptor -> preverified, of the dex inside the odex */
    static Map<String, Boolean> classes(byte[] o) throws IOException {
        int[] h = head(o);
        int base = h[1];
        int ssz = u32(o, base + 0x38), soff = u32(o, base + 0x3c), toff = u32(o, base + 0x44);
        int csz = u32(o, base + 0x60), coff = u32(o, base + 0x64);
        Map<String, Boolean> r = new LinkedHashMap<String, Boolean>();
        for (int i = 0; i < csz; i++) {
            int c = base + coff + 32 * i;
            int t = u32(o, c), af = u32(o, c + 4);
            int si = u32(o, base + toff + 4 * t);
            if (si < 0 || si >= ssz)
                throw new IOException("bad type index");
            int[] at = {base + u32(o, base + soff + 4 * si)};
            uleb(o, at);
            int e = at[0];
            while (o[e] != 0)
                e++;
            r.put(new String(o, at[0], e - at[0], "UTF-8"), (af & 0x10000) != 0);
        }
        return r;
    }

    /** the one code family of a pack that fits this stock odex (see the class comment) */
    static String family(byte[] stock, File pack, String app) throws IOException {
        Set<String> have = classes(stock).keySet();
        List<String> names = new ArrayList<String>();
        List<File> dirs = new ArrayList<File>();
        names.add("base");
        dirs.add(pack);
        String[] fs = new File(pack, "fam").list();
        if (fs != null) {
            java.util.Arrays.sort(fs);
            for (String f : fs)
                if (new File(pack, "fam/" + f + "/delta/" + app + ".delta").isFile()) {
                    names.add(f);
                    dirs.add(new File(pack, "fam/" + f));
                }
        }
        List<String> fit = new ArrayList<String>();
        StringBuilder why = new StringBuilder();
        for (int i = 0; i < dirs.size(); i++) {
            File d = new File(dirs.get(i), "delta/" + app + ".delta");
            if (!d.isFile()) {
                why.append(' ').append(names.get(i)).append(":no-delta");
                continue;
            }
            String miss = null;
            int n = 0;
            for (String l : lines(d))
                if (l.startsWith("C ")) {
                    n++;
                    String c = l.substring(2).trim();
                    if (!have.contains(c) && miss == null)
                        miss = c;
                }
            if (n > 0 && miss == null)
                fit.add(names.get(i));
            else
                why.append(' ').append(names.get(i)).append(n == 0 ? ":no-class" : ":lacks-" + miss);
        }
        if (fit.size() == 1)
            return "family " + fit.get(0);
        if (fit.isEmpty())
            return "FAIL family: none of the " + names.size() + " fits this stock (" + why.toString().trim() + ")";
        return "FAIL family: more than one fits this stock (" + fit + ")";
    }

    /** the dependency list's short hash (see the class comment) */
    static String depsHash(byte[] o) throws Exception {
        StringBuilder b = new StringBuilder();
        for (String l : deps(o))
            b.append(l).append('\n');
        java.security.MessageDigest d = java.security.MessageDigest.getInstance("SHA-256");
        d.update(b.toString().getBytes("UTF-8"));
        StringBuilder h = new StringBuilder();
        byte[] x = d.digest();
        for (int i = 0; i < 6; i++)
            h.append(String.format("%02x", x[i] & 255));
        return h.toString();
    }

    static List<String> lines(File f) throws IOException {
        List<String> r = new ArrayList<String>();
        BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
        try {
            String l;
            while ((l = in.readLine()) != null)
                r.add(l);
        } finally {
            in.close();
        }
        return r;
    }

    static String verify(byte[] stock, byte[] port, File pack, String app) throws IOException {
        int[] hs = head(stock), hp = head(port);
        if (hs[0] != hp[0])
            return "FAIL the odex version differs from the stock odex's";
        List<String> ds = deps(stock), dp = deps(port);
        if (!ds.equals(dp))
            return "FAIL the dependency list differs from the stock odex's (" + (dp.size() - 1) + " entries, stock " + (ds.size() - 1) + ")";
        Set<String> want = new HashSet<String>();
        for (String l : lines(new File(pack, "delta/" + app + ".delta")))
            if (l.startsWith("N ")) {
                String[] w = l.split(" ");
                want.add(w[1]);
            }
        Set<String> allowed = new HashSet<String>();
        File meta = new File(pack, "jmk.meta");
        if (meta.isFile())
            for (String l : lines(meta))
                if (l.startsWith("unverified="))
                    for (String x : l.substring(11).split(","))
                        if (x.length() > 0)
                            allowed.add(x);
        Map<String, Boolean> cs = classes(stock), cp = classes(port);
        int gone = 0, lost = 0, notPre = 0, known = 0;
        String first = null;
        for (Map.Entry<String, Boolean> e : cs.entrySet()) {
            Boolean v = cp.get(e.getKey());
            if (v == null) {
                gone++;
                if (first == null) first = "gone " + e.getKey();
            } else if (!v.equals(e.getValue())) {
                lost++;
                if (first == null) first = "flag changed " + e.getKey();
            }
        }
        Set<String> added = new HashSet<String>();
        for (Map.Entry<String, Boolean> e : cp.entrySet())
            if (!cs.containsKey(e.getKey())) {
                added.add(e.getKey());
                if (!e.getValue()) {
                    if (allowed.contains(e.getKey()))
                        known++;
                    else {
                        notPre++;
                        if (first == null) first = "not preverified " + e.getKey();
                    }
                }
            }
        if (gone > 0 || !added.equals(want))
            return "FAIL the class set is not the stock's plus the pack's " + want.size() + " new classes (new " + added.size() + ", gone " + gone + (first != null ? "; " + first : "") + ")";
        if (lost > 0)
            return "FAIL the preverified flag changed on " + lost + " stock classes (" + first + ")";
        if (notPre > 0)
            return "FAIL " + notPre + " of our classes are not preverified (" + first + ")";
        return "ok classes=" + cs.size() + "+" + added.size() + " deps=" + (ds.size() - 1) + " unverified_known=" + known;
    }
}
