/* jmk-autoplay-hud: CodeSum (0.1.3). Copyright JMK. AGPL-3.0, as the rest of this package (LICENSE). */




















package jmkhud;

import java.io.File;
import java.io.RandomAccessFile;
import java.security.MessageDigest;

public final class CodeSum {
    private CodeSum() { }

    public static void main(String[] args) {
        if (args.length == 2 && "apkdex".equals(args[0])) {
            String s = apkDex(args[1]);
            System.out.println("dex=" + (s == null ? "none" : s));
            return;
        }
        if (args.length == 3 && "extract".equals(args[0])) {
            String s = copy(args[1], args[2]);
            System.out.println("code=" + (s == null ? "none" : s));
            return;
        }
        StringBuilder b = new StringBuilder();
        for (String p : args) {
            String n = new File(p).getName();
            if (n.endsWith(".odex")) n = n.substring(0, n.length() - 5);
            String s = sum(p);
            if (b.length() > 0) b.append(' ');
            b.append(n).append(".code=").append(s == null ? "none" : s);
        }
        System.out.println(b);
    }

    static String sum(String path) { return copy(path, null); }


    static String copy(String path, String out) {
        RandomAccessFile f = null;
        java.io.FileOutputStream o = null;
        File outFile = out == null ? null : new File(out);
        if (outFile != null) outFile.delete();
        try {
            f = new RandomAccessFile(path, "r");
            byte[] h = new byte[40];
            f.readFully(h);
            if (h[0] != 'd' || h[1] != 'e' || h[2] != 'y' || h[3] != '\n' || h[4] != '0' || h[5] != '3' || h[7] != 0) return null;
            long off = u32(h, 8), len = u32(h, 12);
            if (off < 40 || len < 112 || off + len > f.length()) return null;
            f.seek(off);
            byte[] magic = new byte[4];
            f.readFully(magic);
            if (magic[0] != 'd' || magic[1] != 'e' || magic[2] != 'x' || magic[3] != '\n') return null;
            MessageDigest md = MessageDigest.getInstance("MD5");
            md.update(magic);
            if (outFile != null) { o = new java.io.FileOutputStream(outFile); o.write(magic); }
            byte[] buf = new byte[65536];
            long left = len - 4;
            while (left > 0) {
                int r = f.read(buf, 0, (int)Math.min(buf.length, left));
                if (r < 0) throw new java.io.EOFException(path);
                md.update(buf, 0, r);
                if (o != null) o.write(buf, 0, r);
                left -= r;
            }
            if (o != null) { o.close(); o = null; }
            StringBuilder s = new StringBuilder();
            for (byte x : md.digest()) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
            return s.toString();
        } catch (Exception e) {
            if (o != null) try { o.close(); } catch (Exception ignored) { }
            o = null;
            if (outFile != null) outFile.delete();
            return null;
        } finally {
            if (f != null) try { f.close(); } catch (Exception ignored) { }
            if (o != null) try { o.close(); } catch (Exception ignored) { }
        }
    }


    static String apkDex(String path) {
        java.util.zip.ZipFile z = null;
        try {
            z = new java.util.zip.ZipFile(path);
            java.util.zip.ZipEntry e = z.getEntry("classes.dex");
            if (e == null) return null;
            java.io.InputStream in = z.getInputStream(e);
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] buf = new byte[65536];
            for (int r; (r = in.read(buf)) > 0; ) md.update(buf, 0, r);
            in.close();
            StringBuilder s = new StringBuilder();
            for (byte x : md.digest()) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
            return s.toString();
        } catch (Exception ex) {
            return null;
        } finally {
            if (z != null) try { z.close(); } catch (Exception ignored) { }
        }
    }

    private static long u32(byte[] b, int o) {
        return (b[o] & 255L) | (b[o + 1] & 255L) << 8 | (b[o + 2] & 255L) << 16 | (b[o + 3] & 255L) << 24;
    }
}
