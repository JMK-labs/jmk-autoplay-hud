package porter;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * jmk patch 1 (Names.refIds): a 0x7f+6 hex token that is not a resource id of the pack's ref apk is a constant, left as it is; a ref resource the target lacks still fails the port.
 * In the style of NEMESIS's porter/test (a main that prints ok / FAIL and exits 1 on a failure).
 */
public final class NonResTest {
    static int fails, oks;

    static void check(String name, boolean c) {
        System.out.println((c ? "ok    " : "FAIL  ") + name);
        if (c) oks++; else fails++;
    }

    public static void main(String[] a) {
        Map<String, String> res = new LinkedHashMap<String, String>();
        res.put("0x7f020001", "0x7f020005");   // ref id -> the target's id of the same resource name
        Names.refIds = new HashSet<String>(Arrays.asList("0x7f020001", "0x7f020002"));
        Names n = new Names(new LinkedHashMap<String, String>(), new LinkedHashMap<String, String>(), res);
        check("a ref resource id is translated to the target's", n.toTgt("const v0, 0x7f020001").equals("const v0, 0x7f020005"));
        check("Integer.MAX_VALUE (not a resource of the ref apk) is left as it is", n.toTgt("const v1, 0x7fffffff").equals("const v1, 0x7fffffff"));
        check("Float.MAX_VALUE (0x7f7fffff) is left as it is", n.toTgt("const v1, 0x7f7fffff").equals("const v1, 0x7f7fffff"));
        check("  neither is a missing resource", !n.missingRes.contains("0x7fffffff") && !n.missingRes.contains("0x7f7fffff"));
        n.toTgt("const v2, 0x7f020002");
        check("a ref resource the target does not have still fails (missingRes)", n.missingRes.contains("0x7f020002"));
        Names.refIds = null;
        Names u = new Names(new LinkedHashMap<String, String>(), new LinkedHashMap<String, String>(), res);
        u.toTgt("const v1, 0x7fffffff");
        check("without the ref id set (upstream behaviour) 0x7fffffff is a missing resource", u.missingRes.contains("0x7fffffff"));
        System.out.println("---- " + oks + " passed, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
