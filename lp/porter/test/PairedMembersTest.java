package porter;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * jmk patch 4 (Names.paired / Names.members, from NEMESIS 1.18.0): when ProGuard shifts sibling member names so target member b maps to ref a
 * while an unrelated target member a stays unpaired, members() must pick the paired member b regardless of whether a appears before or after b.
 */
public final class PairedMembersTest {
    static int fails, oks;

    static void check(String name, boolean c) {
        System.out.println((c ? "ok    " : "FAIL  ") + name);
        if (c) oks++; else fails++;
    }

    static Smali.Cls cls(String body) {
        return new Smali.Cls("a/X.smali", body);
    }

    public static void main(String[] a) {
        Map<String, String> cmap = new LinkedHashMap<String, String>();
        cmap.put("La/X;", "La/X;");
        Map<String, String> mmap = new LinkedHashMap<String, String>();
        mmap.put("La/X;->foo()V", "bar");
        mmap.put("La/X;->f1:I", "f2");
        Names n = new Names(cmap, mmap, new LinkedHashMap<String, String>());

        // Order 1: paired member bar comes BEFORE unpaired member foo (patch 3 overwrote bar with foo!)
        Smali.Cls c1 = cls(
                ".class public La/X;\n.super Ljava/lang/Object;\n\n" +
                ".field private f2:I\n\n" +
                ".field private f1:I\n\n" +
                ".method public bar()V\n    .registers 1\n    return-void\n.end method\n\n" +
                ".method public foo()V\n    .registers 1\n    return-void\n.end method\n");
        Map<String, Integer> m1 = n.members(c1, "La/X;");
        Integer mi1 = m1.get("method foo()V");
        Integer fi1 = m1.get("field f1:I");
        check("paired method before unpaired: picks paired bar", mi1 != null && c1.segs.get(mi1).lines.get(0).contains("bar()V"));
        check("paired field before unpaired: picks paired f2", fi1 != null && c1.segs.get(fi1).lines.get(0).contains("f2:I"));

        // Order 2: unpaired member foo comes BEFORE paired member bar
        Smali.Cls c2 = cls(
                ".class public La/X;\n.super Ljava/lang/Object;\n\n" +
                ".field private f1:I\n\n" +
                ".field private f2:I\n\n" +
                ".method public foo()V\n    .registers 1\n    return-void\n.end method\n\n" +
                ".method public bar()V\n    .registers 1\n    return-void\n.end method\n");
        Map<String, Integer> m2 = n.members(c2, "La/X;");
        Integer mi2 = m2.get("method foo()V");
        Integer fi2 = m2.get("field f1:I");
        check("unpaired method before paired: picks paired bar", mi2 != null && c2.segs.get(mi2).lines.get(0).contains("bar()V"));
        check("unpaired field before paired: picks paired f2", fi2 != null && c2.segs.get(fi2).lines.get(0).contains("f2:I"));

        // Unpaired only: still resolves normally
        Smali.Cls c3 = cls(
                ".class public La/X;\n.super Ljava/lang/Object;\n\n" +
                ".method public baz()V\n    .registers 1\n    return-void\n.end method\n");
        Map<String, Integer> m3 = n.members(c3, "La/X;");
        Integer mi3 = m3.get("method baz()V");
        check("unpaired method alone resolves", mi3 != null && c3.segs.get(mi3).lines.get(0).contains("baz()V"));
        check("paired() true for bar, false for foo", n.paired("La/X;", ".method public bar()V") && !n.paired("La/X;", ".method public foo()V"));

        System.out.println("---- " + oks + " passed, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
