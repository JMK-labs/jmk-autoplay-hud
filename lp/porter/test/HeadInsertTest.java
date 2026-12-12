package porter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * jmk patch 2 (the head-insert rule, Fp.headInsert): its unit cases, in the style of NEMESIS's porter/test (a main that prints ok / FAIL and exits 1 on a failure).
 *   javac -cp porter-host.jar:<libs> -d out HeadInsertTest.java && java -cp out:porter-host.jar:<libs> porter.HeadInsertTest
 */
public final class HeadInsertTest {
    static int fails, oks;

    static void check(String name, boolean c) {
        System.out.println((c ? "ok    " : "FAIL  ") + name);
        if (c) oks++; else fails++;
    }

    static Fp.Mod mod(String rd, int i1, int i2, String... repl) {
        Fp.Mod m = new Fp.Mod();
        m.rd = rd;
        m.hunks.add(new int[] {i1, i2, 0, 3});
        m.ctx.add("x");
        m.repl.add(new ArrayList<String>(Arrays.asList(repl)));
        return m;
    }

    static List<String> body(String def, String regs, String... code) {
        List<String> l = new ArrayList<String>();
        l.add(def);
        l.add("    .registers " + regs);
        for (String x : code) l.add("    " + x);
        l.add(".end method");
        return l;
    }

    public static void main(String[] a) {
        String vdef = ".method public onDestroy()V";
        List<String> stock = body(vdef, "3", "invoke-super {p0}, Landroid/app/Service;->onDestroy()V", "return-void");
        List<String> other = body(vdef, "5", "const/4 v0, 0x1", "iput-boolean v0, p0, LX;->a:Z", "invoke-super {p0}, Landroid/app/Service;->onDestroy()V", "return-void");
        String call = "invoke-static {p0}, Lcom/jmk/hud/H;->down(Ljava/lang/Object;)V";
        List<String> r = Fp.headInsert(mod("0", 1, 1, call), other, stock);
        check("a pure head insert lands on another body", r != null && r.get(2).equals(call) && r.get(3).equals("const/4 v0, 0x1"));
        check("  the target's own .registers is kept", r != null && r.get(1).equals(".registers 5"));
        check("  every target line follows unchanged", r != null && r.size() == Smali.canon(other).size() + 1);
        r = Fp.headInsert(mod("1", 1, 1, "const/4 v0, 0x0", "invoke-static {v0}, Lcom/jmk/hud/H;->n(I)V"), other, stock);
        check("a head insert that needs one more register: .registers raised by the delta", r != null && r.get(1).equals(".registers 6"));
        check("not at the head (index 2) -> refused", Fp.headInsert(mod("0", 2, 2, call), other, stock) == null);
        check("a replacement (i1 != i2) -> refused", Fp.headInsert(mod("0", 1, 2, call), other, stock) == null);
        check("two hunks -> refused", Fp.headInsert(two(), other, stock) == null);
        check("a label in the inserted lines -> refused", Fp.headInsert(mod("0", 1, 1, "if-eqz p0, :cond_3", call), other, stock) == null);
        check("a return in the inserted lines -> refused", Fp.headInsert(mod("0", 1, 1, call, "return-void"), other, stock) == null);
        check("a directive in the inserted lines -> refused", Fp.headInsert(mod("0", 1, 1, ".catchall {:a .. :b} :c"), other, stock) == null);
        check("a stock-line reference (MARK) -> refused", Fp.headInsert(mod("0", 1, 1, "goto \u00027\u0003"), other, stock) == null);
        check("a parameter register past the signature (p1 of onDestroy()) -> refused", Fp.headInsert(mod("0", 1, 1, "invoke-static {p1}, LH;->x(Ljava/lang/Object;)V"), other, stock) == null);
        List<String> small = body(vdef, "1", "invoke-super {p0}, Landroid/app/Service;->onDestroy()V", "return-void");
        check("a local past the result's locals (v0 with .registers 1 = only p0) -> refused", Fp.headInsert(mod("0", 1, 1, "const/4 v0, 0x0"), small, stock) == null);
        check("  the same with the delta that makes room -> placed", Fp.headInsert(mod("1", 1, 1, "const/4 v0, 0x0"), small, stock) != null);
        List<String> st = body(".method public static onDestroy()V", "3", "return-void");
        check("static in the target, not in the stock definition -> refused", Fp.headInsert(mod("0", 1, 1, call), st, stock) == null);
        String cdef = ".method public constructor <init>()V";
        check("a constructor -> refused (no use of an uninitialised this)", Fp.headInsert(mod("0", 1, 1, "invoke-static {}, LH;->x()V"), body(cdef, "2", "return-void"), body(cdef, "1", "return-void")) == null);
        List<String> noreg = new ArrayList<String>(Arrays.asList(vdef, "    return-void", ".end method"));
        check("a target without .registers -> refused", Fp.headInsert(mod("0", 1, 1, call), noreg, stock) == null);
        check("no register delta in the pack (rd -) -> refused", Fp.headInsert(mod("-", 1, 1, call), other, stock) == null);
        String wdef = ".method public static a(JLjava/lang/String;[J)V";
        check("ins of (JLjava/lang/String;[J) static = 4", Fp.insOf(wdef) == 4);
        check("ins of onDestroy()V = 1", Fp.insOf(vdef) == 1);
        check("p3 of a static (J String [J) method is a parameter -> placed", Fp.headInsert(mod("0", 1, 1, "invoke-static {p3}, LH;->x([J)V"), body(wdef, "6", "return-void"), body(wdef, "4", "return-void")) != null);
        System.out.println("---- " + oks + " passed, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    static Fp.Mod two() {
        Fp.Mod m = mod("0", 1, 1, "invoke-static {}, LH;->x()V");
        m.hunks.add(new int[] {3, 3, 0, 3});
        m.ctx.add("y");
        m.repl.add(new ArrayList<String>(Arrays.asList("invoke-static {}, LH;->y()V")));
        return m;
    }
}
