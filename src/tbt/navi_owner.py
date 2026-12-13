#!/usr/bin/env python3
"""jmk-autoplay-hud (AGPL-3.0, JMK clean-room): hook HKMC_Navi_ExSL smali for:
  1. StockClusterRestore snapshot cache & 1-time post-projection restore:
     - com/mnsoft/navi/e/a.smali :: sendClusterData(I[I[D[Ljava/lang/String;[B)V
     - com/mnsoft/navi/NativeCall.smali :: sendClusterParser([BI)V (:sswitch_57 0xF2)
     - com/mnsoft/navi/message/a.smali :: b(I[I[D[Ljava/lang/String;)V
  2. NaviJunctionGate 0x17e4 stock junction image intrusion blocker:
     - com/mnsoft/navi/message/a.smali :: b(I[I[D[Ljava/lang/String;)V

Usage: python3 apps/jmk-autoplay-hud/src/tbt/navi_owner.py <smali tree>
"""
import os
import re
import sys


def die(msg):
    sys.exit('navi_owner: ' + msg)


def find_method(text, header):
    pat = re.compile(r'^' + re.escape(header) + r'\n.*?^\.end method\n', re.S | re.M)
    found = pat.findall(text)
    if len(found) != 1:
        die('%s found %d times (want 1)' % (header, len(found)))
    return found[0]


def patch_method(root, rel, header, fn):
    p = os.path.join(root, rel)
    if not os.path.isfile(p):
        die('missing %s' % rel)
    text = open(p, encoding='utf-8').read()
    old = find_method(text, header)
    new = fn(old)
    if new == old:
        die('%s %s: unchanged' % (rel, header))
    open(p, 'w', encoding='utf-8').write(text.replace(old, new, 1))


def main():
    if len(sys.argv) != 2:
        die('usage: navi_owner.py <smali tree>')
    root = sys.argv[1]
    for req in ('com/jmk/hud/MainOwner.smali', 'com/jmk/hud/StockClusterRestore.smali', 'com/jmk/hud/NaviJunctionGate.smali'):
        if not os.path.isfile(os.path.join(root, req)):
            die('missing %s in smali tree' % req)

    # 1. com/mnsoft/navi/e/a.smali :: sendClusterData
    def hook_send_data(body):
        if 'Lcom/jmk/hud/StockClusterRestore;' in body:
            die('e/a.sendClusterData already hooked')
        needle = '    invoke-static {}, Lcom/mnsoft/navi/b/i;->leafiaProjectionRoute()Z\n\n    move-result v0\n'
        if body.count(needle) != 1:
            die('e/a.sendClusterData: leafiaProjectionRoute() anchor found %d times (want 1)' % body.count(needle))
        ins = (
            '\n    const-class v1, Lcom/mnsoft/navi/e/a;\n\n'
            '    const-class v2, Lcom/mnsoft/navi/b/i;\n\n'
            '    invoke-static {v1, v2}, Lcom/jmk/hud/StockClusterRestore;->bind(Ljava/lang/Class;Ljava/lang/Class;)V\n\n'
            '    move/from16 v1, p0\n\n'
            '    move-object/from16 v2, p1\n\n'
            '    move-object/from16 v3, p3\n\n'
            '    move-object/from16 v4, p4\n\n'
            '    invoke-static {v0, v1, v2, v3, v4}, Lcom/jmk/hud/StockClusterRestore;->onData(ZI[I[Ljava/lang/String;[B)V\n'
        )
        return body.replace(needle, needle + ins, 1)

    patch_method(root, 'com/mnsoft/navi/e/a.smali', '.method public static sendClusterData(I[I[D[Ljava/lang/String;[B)V', hook_send_data)

    # 2. com/mnsoft/navi/NativeCall.smali :: sendClusterParser (:sswitch_57 0xF2)
    def hook_parser(body):
        if 'Lcom/jmk/hud/StockClusterRestore;' in body:
            die('NativeCall.sendClusterParser already hooked')
        # Match the 0xF2 early-return leafiaProjectionRoute() hook (returns void if proj)
        pat = re.compile(
            r'(    invoke-static \{\}, Lcom/mnsoft/navi/b/i;->leafiaProjectionRoute\(\)Z\n\n    move-result v0\n)(\n    if-eqz v0, :[A-Za-z0-9_]+\n\n    return-void\n)',
            re.M,
        )
        m = pat.findall(body)
        if len(m) != 1:
            die('NativeCall.sendClusterParser: 0xF2 leafiaProjectionRoute() anchor found %d times (want 1)' % len(m))
        ins = (
            '\n    const-class v1, Lcom/mnsoft/navi/NativeCall;\n\n'
            '    invoke-static {v1, v0, p0}, Lcom/jmk/hud/StockClusterRestore;->onParserTurnList(Ljava/lang/Class;Z[B)V\n'
        )
        return pat.sub(r'\1' + ins + r'\2', body, count=1)

    patch_method(root, 'com/mnsoft/navi/NativeCall.smali', '.method public static sendClusterParser([BI)V', hook_parser)

    # 3. com/mnsoft/navi/message/a.smali :: b(I[I[D[Ljava/lang/String;)V
    def hook_msg_b(body):
        if 'Lcom/jmk/hud/NaviJunctionGate;' in body or 'Lcom/jmk/hud/StockClusterRestore;' in body:
            die('message/a.b already hooked')
        pat = re.compile(r'^(\.method public static b\(I\[I\[D\[Ljava/lang/String;\)V\n    \.registers \d+\n)', re.M)
        if len(pat.findall(body)) != 1:
            die('message/a.b: method header/.registers not found once')
        ins = (
            '\n    invoke-static {}, Lcom/mnsoft/navi/b/i;->leafiaProjectionRoute()Z\n\n'
            '    move-result v0\n\n'
            '    sget-object v1, Lcom/mnsoft/navi/message/a;->bq:Lcom/hkmc/cluster/NavigationCluster;\n\n'
            '    invoke-static {v1, v0, p0, p1}, Lcom/jmk/hud/StockClusterRestore;->onMsg(Ljava/lang/Object;ZI[I)V\n\n'
            '    invoke-static {v0, p0, p1}, Lcom/jmk/hud/NaviJunctionGate;->allowStockMsg(ZI[I)Z\n\n'
            '    move-result v0\n\n'
            '    if-nez v0, :jmk_junc_ok\n\n'
            '    return-void\n\n'
            '    :jmk_junc_ok\n'
        )
        return pat.sub(r'\1' + ins, body, count=1)

    patch_method(root, 'com/mnsoft/navi/message/a.smali', '.method public static b(I[I[D[Ljava/lang/String;)V', hook_msg_b)

    print('navi_owner: 3 HKMC_Navi_ExSL hooks applied (e/a.sendClusterData, NativeCall.sendClusterParser, message/a.b)')


if __name__ == '__main__':
    main()
