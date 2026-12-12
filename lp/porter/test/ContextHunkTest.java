package porter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

/**
 * jmk patch 3 (the context-hunk rule, Fp.contextHunks): its unit cases, in the style of NEMESIS's porter/test. The pack side's windows are made here the way methodOps makes them
 * (Merge.CTX lines each side, canon, labels shaped, hashed).
 */
public final class ContextHunkTest {
    static int fails, oks;

    static void check(String name, boolean c) {
        System.out.println((c ? "ok    " : "FAIL  ") + name);
        if (c) oks++; else fails++;
    }

    static String wh(List<String> l, int lo, int hi) {
        return Fp.h(Py.join("\n", Smali.shapeAll(l.subList(Math.max(0, lo), Math.min(l.size(), hi)))));
    }

    /** a stock body (canon, no .registers) with the hunk [i1, i2) replaced by repl: the Mod and the window line, as the pack writes them */
    static void setup(String key, List<String> a, int[][] hunks, String[][] repls, String rd) {
        Fp.CTX = new HashMap<String, List<String[]>>();
        List<String[]> v = new ArrayList<String[]>();
        for (int q = 0; q < hunks.length; q++) {
            int i1 = hunks[q][0], i2 = hunks[q][1];
            List<String> p = new ArrayList<String>(a.subList(0, i1));
            p.addAll(Arrays.asList(repls[q]));
            p.addAll(a.subList(i2, a.size()));
            int lo = Math.max(0, i1 - Merge.CTX), hi = Math.min(a.size(), i2 + Merge.CTX);
            int jlo = Math.max(0, i1 - Merge.CTX), jhi = Math.min(p.size(), i1 + repls[q].length + Merge.CTX);
            v.add(new String[] {String.valueOf(i1 - lo), String.valueOf(hi - lo), wh(a, lo, hi), String.valueOf(jhi - jlo), wh(p, jlo, jhi)});
        }
        Fp.CTX.put(key, v);
        MOD = new Fp.Mod();
        MOD.rd = rd;
        for (int q = 0; q < hunks.length; q++) {
            MOD.hunks.add(new int[] {hunks[q][0], hunks[q][1], 0, 0});
            MOD.ctx.add("x");
            MOD.repl.add(new ArrayList<String>(Arrays.asList(repls[q])));
        }
    }

    static Fp.Mod MOD;

    static List<String> m(String def, String regs, String... code) {
        List<String> l = new ArrayList<String>();
        l.add(def);
        l.add(".registers " + regs);
        l.addAll(Arrays.asList(code));
        l.add(".end method");
        return l;
    }

    public static void main(String[] a0) {
        String def = ".method public check()V";
        String[] code = {"invoke-virtual {p0}, LX;->step()I", "move-result v0", "const/16 v1, 0x3e7", "if-lt v0, v1, :cond_9", "sput v3, LX;->rg:I", ":cond_9", "return-void"};
        List<String> stock = new ArrayList<String>(Arrays.asList(def));
        stock.addAll(Arrays.asList(code));
        stock.add(".end method");
        // the hunk: stock index 3 (const/16 v1, 0x3e7) -> 0x0 (indices of the canon body without .registers: 0 is the .method line)
        int[][] one = {{3, 4}};
        String[][] r0 = {{"const/16 v1, 0x0"}};
        setup("LX; check()V", stock, one, r0, "0");
        List<String> other = m(def, "5", "const/4 v4, 0x1", "sput v4, LX;->a:I", "invoke-virtual {p0}, LX;->step()I", "move-result v0", "const/16 v1, 0x3e7", "if-lt v0, v1, :cond_c",
                "sput v3, LX;->rg:I", ":cond_c", "return-void");
        List<String> r = Fp.contextHunks("LX;", "check()V", MOD, other);
        check("one stock window in another body -> applied there", r != null && r.contains("const/16 v1, 0x0") && !r.contains("const/16 v1, 0x3e7"));
        check("  the other lines are kept, .registers the target's", r != null && r.contains("sput v4, LX;->a:I") && r.contains(".registers 5"));
        List<String> already = m(def, "5", "const/4 v4, 0x1", "invoke-virtual {p0}, LX;->step()I", "move-result v0", "const/16 v1, 0x0", "if-lt v0, v1, :cond_c", "sput v3, LX;->rg:I", ":cond_c", "return-void");
        r = Fp.contextHunks("LX;", "check()V", MOD, already);
        check("our window there, the stock one not -> already there: the body as it is", r != null && r.contains("const/16 v1, 0x0") && r.size() == Smali.canon(already).size());
        List<String> twice = m(def, "5", "invoke-virtual {p0}, LX;->step()I", "move-result v0", "const/16 v1, 0x3e7", "if-lt v0, v1, :cond_9", "sput v3, LX;->rg:I", ":cond_9",
                "invoke-virtual {p0}, LX;->step()I", "move-result v0", "const/16 v1, 0x3e7", "if-lt v0, v1, :cond_10", "sput v3, LX;->rg:I", ":cond_10", "return-void");
        check("the stock window twice -> refused", Fp.contextHunks("LX;", "check()V", MOD, twice) == null);
        List<String> both = m(def, "5", "invoke-virtual {p0}, LX;->step()I", "move-result v0", "const/16 v1, 0x3e7", "if-lt v0, v1, :cond_9", "sput v3, LX;->rg:I", ":cond_9",
                "invoke-virtual {p0}, LX;->step()I", "move-result v0", "const/16 v1, 0x0", "if-lt v0, v1, :cond_10", "sput v3, LX;->rg:I", ":cond_10", "return-void");
        check("an already-there lookalike: stock once AND ours once -> refused", Fp.contextHunks("LX;", "check()V", MOD, both) == null);
        List<String> none = m(def, "5", "invoke-virtual {p0}, LX;->step()I", "move-result v0", "const/16 v1, 0x3e8", "if-lt v0, v1, :cond_9", "return-void", ":cond_9", "return-void");
        check("neither window -> refused", Fp.contextHunks("LX;", "check()V", MOD, none) == null);
        // two hunks: one fits, one does not -> the method refuses (a partial set is never written)
        String[] code2 = {"const/4 v2, 0x2", "invoke-static {v2}, LY;->a(I)V", "const/4 v2, 0x3", "invoke-static {v2}, LY;->b(I)V", "const/4 v2, 0x4", "invoke-static {v2}, LY;->c(I)V",
                "const/4 v2, 0x5", "invoke-static {v2}, LY;->d(I)V", "return-void"};
        List<String> st2 = new ArrayList<String>(Arrays.asList(".method public static two()V"));
        st2.addAll(Arrays.asList(code2));
        st2.add(".end method");
        setup("LY; two()V", st2, new int[][] {{2, 3}, {8, 9}}, new String[][] {{"invoke-static {v2}, LY;->a2(I)V"}, {"invoke-static {v2}, LY;->d2(I)V"}}, "0");
        List<String> half = m(".method public static two()V", "3", "const/4 v2, 0x2", "invoke-static {v2}, LY;->a(I)V", "const/4 v2, 0x3", "invoke-static {v2}, LY;->b(I)V",
                "const/4 v2, 0x9", "invoke-static {v2}, LY;->z(I)V", "return-void");
        check("two hunks, the second's window is nowhere -> the method refuses (no partial set)", Fp.contextHunks("LY;", "two()V", MOD, half) == null);
        List<String> full = m(".method public static two()V", "3", "const/4 v2, 0x2", "invoke-static {v2}, LY;->a(I)V", "const/4 v2, 0x3", "invoke-static {v2}, LY;->b(I)V", "nop",
                "const/4 v2, 0x4", "invoke-static {v2}, LY;->c(I)V", "const/4 v2, 0x5", "invoke-static {v2}, LY;->d(I)V", "return-void");   // another body: a line between the windows
        r = Fp.contextHunks("LY;", "two()V", MOD, full);
        check("two hunks, both windows once -> both applied", r != null && r.contains("invoke-static {v2}, LY;->a2(I)V") && r.contains("invoke-static {v2}, LY;->d2(I)V") && r.contains("nop"));
        // the register proof
        setup("LX; check()V", stock, one, new String[][] {{"const/16 v7, 0x0"}}, "0");
        check("a local past the result's locals (v7, .registers 5, 1 in) -> refused", Fp.contextHunks("LX;", "check()V", MOD, other) == null);
        setup("LX; check()V", stock, one, new String[][] {{"invoke-static {p1}, LH;->x(I)V"}}, "0");
        check("a parameter past the signature (p1 of check()) -> refused", Fp.contextHunks("LX;", "check()V", MOD, other) == null);
        setup("LX; check()V", stock, one, new String[][] {{"const-string v1, \"v9 p7\""}}, "0");
        check("register names inside a string are not registers -> applied", Fp.contextHunks("LX;", "check()V", MOD, other) != null);
        // a MARK outside the window
        setup("LX; check()V", stock, one, new String[][] {{"goto \u00026\u0003"}}, "0");
        check("a stock line reference outside the window -> refused", Fp.contextHunks("LX;", "check()V", MOD, other) == null);
        setup("LX; check()V", stock, one, new String[][] {{"goto \u00024\u0003"}}, "0");
        r = Fp.contextHunks("LX;", "check()V", MOD, other);
        check("a stock line reference inside the window -> the target's own line there", r != null && r.contains("goto if-lt v0, v1, :cond_c"));
        Fp.CTX = null;
        check("patch 3 off (no ctx file / PORTER_JMK_CTX=0) -> refused", Fp.contextHunks("LX;", "check()V", MOD, other) == null);
        System.out.println("---- " + oks + " passed, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
