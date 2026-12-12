#!/usr/bin/env python3
"""HUD porter path (PROCESS-FLOWS 6t): the smali part of the porter-source fixes, on the baksmali tree of one table result (after pfix.sh put the recompiled classes of ours in).

    src/porter/pfix.py <variant> <smali tree>

Each edit names the exact lines it expects and fails (exit 3) when the base is not the expected one; an edit is never applied twice. Variants and edits:
  gpm          F1 LeafiaTurn.m   F6 navigation/a.handleMessage: the stock switch table back, the unit tick (what 8) at the method head
  navi         F1 LeafiaTurn.m   F2 LeafiaLane.proj calls b/i.projectionRoute() directly (was Class.forName("com.mnsoft.navi.b.i") + getMethod)
  dipo-tbt     (Java only: Keep, Stock)  F2 accessors: none needed (e/u.nS is public)
  dipo-bridge  F1 LeafiaTurn.m   F2 accessors e/c.jmkBd, e/u.jmkAk, service/au.jmkWL / jmkWM   F4 e/LeafiaRgRestart -> com/leafia/kr/LeafiaRgRestart (public)
  iap2-bridge  F4 iap2server/Ev6BtTrigger -> com/ev6/cpwl/Ev6BtTrigger (public); its access$500 / $600 / $700 calls -> the accessors Iap2Service.jmkSerial / jmkConnect / jmkDisconnect
               A5 (0.6.2) the lane block -> com/jmk/hud/CpDeclare.lanes (one line left in getComponentInfo); accessors jmkLock / jmkHandle (iap2Send, was reflection) and jmkComponent
  iap2-tbt, pp-bridge   nothing: writes <tree>/.pfix-none (pfix.sh then copies the table result unchanged)
Every line it writes is logged on stdout ("pfix <variant>: …").
F1: LeafiaTurn.m's `const p0, 0x7fffffff` (int maximum when the metres are negative) becomes `const/high16 p0, -0x80000000` + `not-int p0, p0`: the same value, no 0x7f+6 hex token.
"""
import os, re, sys

variant, root = sys.argv[1], sys.argv[2]
done = []


def say(s):
    print('pfix %s: %s' % (variant, s))


def die(s):
    sys.stderr.write('pfix %s: FAIL: %s\n' % (variant, s))
    sys.exit(3)


def path(cls):
    return os.path.join(root, cls + '.smali')


def read(cls):
    p = path(cls)
    if not os.path.exists(p):
        die('the base has no %s' % cls)
    return open(p, encoding='utf-8').read()


def write(cls, text):
    open(path(cls), 'w', encoding='utf-8').write(text)


def method(text, head):
    i = text.find('\n' + head + '\n')
    if i < 0:
        return None
    j = text.index('\n.end method\n', i)
    return i + 1, j + len('\n.end method\n')


def replace_once(cls, old, new, what):
    t = read(cls)
    if t.count(old) != 1:
        die('%s: %s: the expected lines are there %d times, not once' % (cls, what, t.count(old)))
    write(cls, t.replace(old, new))
    say('%s: %s' % (cls, what))


def add_method(cls, head, body, what):
    t = read(cls)
    name = head.split()[-1]
    if re.search(r'^\.method .*\b' + re.escape(name.split('(')[0]) + r'\(', t, re.M):
        die('%s already has a method named %s' % (cls, name.split('(')[0]))
    k = t.find('\n# virtual methods\n')
    block = '\n' + head + '\n' + body.rstrip('\n') + '\n.end method\n'
    t = t[:k] + block + t[k:] if k >= 0 else t.rstrip('\n') + '\n' + block
    write(cls, t)
    say('%s: added %s (%s)' % (cls, name, what))


def f1_leafia_turn():
    cls = 'com/leafia/kr/LeafiaTurn'
    span = method(read(cls), '.method static m(Lcom/leafia/kr/LeafiaTurn$Entry;)I')
    if not span:
        die('%s has no m(Entry)' % cls)
    t = read(cls)
    m = t[span[0]:span[1]]
    old = '    const p0, 0x7fffffff\n'
    if m.count(old) != 1:
        die('%s.m: `const p0, 0x7fffffff` is there %d times' % (cls, m.count(old)))
    m2 = m.replace(old, '    const/high16 p0, -0x80000000\n\n    not-int p0, p0\n')
    write(cls, t[:span[0]] + m2 + t[span[1]:])
    say('%s.m(Entry): 0x7fffffff computed as not 0x80000000 (F1)' % cls)


def f6_gpm_tick():
    cls = 'com/google/android/projection/sink/navigation/a'
    A = 'Lcom/google/android/projection/sink/navigation/a;'
    G = 'Lcom/google/android/projection/sink/navigation/GpmNaviTBTManager;'
    t = read(cls)
    span = method(t, '.method public final handleMessage(Landroid/os/Message;)V')
    if not span:
        die('%s has no handleMessage' % cls)
    m = t[span[0]:span[1]]
    case = ('    :pswitch_d4\n    iget-object v0, p0, %s->ei:%s\n\n    invoke-virtual {v0}, %s->onUnitTick()V\n\n    goto/16 :goto_b\n\n    nop\n\n    :pswitch_data_dc\n' % (A, G, G))
    if m.count(case) != 1 or m.count('    packed-switch v1, :pswitch_data_dc\n') != 1 or m.count('        :pswitch_c8\n        :pswitch_d4\n    .end packed-switch') != 1:
        die('%s.handleMessage is not the table result with the tick case (pswitch_d4)' % cls)
    m = m.replace(case, '    :pswitch_data_d4\n')
    m = m.replace('    packed-switch v1, :pswitch_data_dc\n', '    packed-switch v1, :pswitch_data_d4\n')
    m = m.replace('        :pswitch_c8\n        :pswitch_d4\n    .end packed-switch', '        :pswitch_c8\n    .end packed-switch')
    head = '.method public final handleMessage(Landroid/os/Message;)V\n    .registers 6\n'
    if not m.startswith(head):
        die('%s.handleMessage does not start with .registers 6' % cls)
    tick = ('\n    if-eqz p1, :jmk_tick_no\n\n    iget v0, p1, Landroid/os/Message;->what:I\n\n    const/16 v1, 0x8\n\n    if-ne v0, v1, :jmk_tick_no\n\n'
            '    iget-object v0, p0, %s->ei:%s\n\n    invoke-virtual {v0}, %s->onUnitTick()V\n\n    return-void\n\n    :jmk_tick_no\n' % (A, G, G))
    m = head + tick + m[len(head):]
    write(cls, t[:span[0]] + m + t[span[1]:])
    say('%s.handleMessage: the stock switch table (8 cases) back; the unit tick (what 8 -> onUnitTick) at the method head (F6)' % cls)


def f2_navi_proj():
    cls = 'com/leafia/kr/LeafiaLane'
    old = ('    sget-object v1, Lcom/leafia/kr/LeafiaLane;->projM:Ljava/lang/reflect/Method;\n\n    if-nez v1, :cond_1e\n\n    const-string v1, "com.mnsoft.navi.b.i"\n\n'
           '    invoke-static {v1}, Ljava/lang/Class;->forName(Ljava/lang/String;)Ljava/lang/Class;\n\n    move-result-object v1\n\n    const-string v2, "projectionRoute"\n\n'
           '    new-array v3, v0, [Ljava/lang/Class;\n\n    invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;\n\n'
           '    move-result-object v1\n\n    sput-object v1, Lcom/leafia/kr/LeafiaLane;->projM:Ljava/lang/reflect/Method;\n\n    :cond_1e\n    sget-object v1, Lcom/leafia/kr/LeafiaLane;->projM:Ljava/lang/reflect/Method;\n\n'
           '    new-array v2, v0, [Ljava/lang/Object;\n\n    const/4 v3, 0x0\n\n    invoke-virtual {v1, v3, v2}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;\n\n'
           '    move-result-object v1\n\n    sget-object v2, Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;\n\n    invoke-virtual {v2, v1}, Ljava/lang/Boolean;->equals(Ljava/lang/Object;)Z\n\n    move-result v0\n')
    new = '    invoke-static {}, Lcom/mnsoft/navi/b/i;->projectionRoute()Z\n\n    move-result v0\n'
    replace_once(cls, old, new, 'proj(): b/i.projectionRoute() called directly, was Class.forName("com.mnsoft.navi.b.i") + getMethod (F2)')


def f2_dipo_accessors():
    add_method('com/daudio/app/dipo/e/c', '.method public static jmkBd(Lcom/daudio/app/dipo/e/c;)[I',
               '    .registers 2\n\n    iget-object v0, p0, Lcom/daudio/app/dipo/e/c;->bd:[I\n\n    return-object v0', 'F2: the private field bd for Stock.routeList')
    add_method('com/daudio/app/dipo/e/u', '.method public static jmkAk(Lcom/daudio/app/dipo/e/u;)Lcom/hkmc/cluster/NavigationCluster;',
               '    .registers 2\n\n    iget-object v0, p0, Lcom/daudio/app/dipo/e/u;->Ak:Lcom/hkmc/cluster/NavigationCluster;\n\n    return-object v0', 'F2: the private field Ak for Stock.cluster')
    for n in ('wL', 'wM'):
        add_method('com/daudio/app/dipo/service/au', '.method public static jmk%s(Lcom/daudio/app/dipo/service/au;)Landroid/dipo/DiPOMode;' % n.upper(),
                   '    .registers 2\n\n    iget-object v0, p0, Lcom/daudio/app/dipo/service/au;->%s:Landroid/dipo/DiPOMode;\n\n    return-object v0' % n, 'F2: the private field %s for Stock.mode%s' % (n, 'Old' if n == 'wL' else 'New'))


def move_class(old, new, fix_text):
    """F4: one class of ours out of a stock package: renamed in its own file and in every reference of the tree, made public"""
    t = read(old)
    os.makedirs(os.path.dirname(path(new)), exist_ok=True)
    t = fix_text(t.replace('L%s;' % old, 'L%s;' % new))
    write(new, t)
    os.remove(path(old))
    n = 0
    for d, _, fs in os.walk(root):
        for f in fs:
            p = os.path.join(d, f)
            if not f.endswith('.smali'):
                continue
            s = open(p, encoding='utf-8').read()
            if 'L%s;' % old in s:
                open(p, 'w', encoding='utf-8').write(s.replace('L%s;' % old, 'L%s;' % new)); n += 1
    say('%s -> %s (public; %d other files refer to it) (F4)' % (old, new, n))


def f4_rg_restart():
    def fix(t):
        for a, b in (('.class final Lcom/leafia/kr/LeafiaRgRestart;', '.class public final Lcom/leafia/kr/LeafiaRgRestart;'),
                     ('.method constructor <init>(Lcom/daudio/app/dipo/e/b;)V', '.method public constructor <init>(Lcom/daudio/app/dipo/e/b;)V')):
            if t.count(a) != 1:
                die('LeafiaRgRestart: %r is not there once' % a)
            t = t.replace(a, b)
        return t
    if os.path.exists(path('com/leafia/kr/LeafiaRgRestart')):
        die('com/leafia/kr/LeafiaRgRestart is there already')
    move_class('com/daudio/app/dipo/e/LeafiaRgRestart', 'com/leafia/kr/LeafiaRgRestart', fix)


def f4_ev6_trigger():
    S = 'Lcom/tcc/iap2server/Iap2Service;'
    acc = {'access$500(%sLjava/lang/String;)V' % S: ('jmkSerial', 'Ljava/lang/String;', 'setDeviceSerial'),
           'access$600(%sI)V' % S: ('jmkConnect', 'I', 'receiveConnect'),
           'access$700(%sI)V' % S: ('jmkDisconnect', 'I', 'receiveDisconnect')}
    svc = read('com/tcc/iap2server/Iap2Service')
    for k, (name, arg, target) in acc.items():
        if not re.search(r'^\.method private %s\(%s\)V$' % (re.escape(target), re.escape(arg)), svc, re.M):
            die('Iap2Service has no private %s(%s)V' % (target, arg))
        add_method('com/tcc/iap2server/Iap2Service', '.method public static %s(%s%s)V' % (name, S, arg),
                   '    .registers 2\n\n    invoke-direct {p0, p1}, %s->%s(%s)V\n\n    return-void' % (S, target, arg), 'F4: %s for the moved Ev6BtTrigger (it called %s)' % (target, k.split('(')[0]))

    def fix(t):
        for k, (name, arg, target) in acc.items():
            old = S + '->' + k
            if old not in t:
                die('Ev6BtTrigger does not call %s' % k)
            t = t.replace(old, '%s->%s(%s%s)V' % (S, name, S, arg))
        t = re.sub(r'^    # invokes: Lcom/tcc/iap2server/Iap2Service;->\S+\n', '', t, flags=re.M)
        if '.class public final Lcom/ev6/cpwl/Ev6BtTrigger;' not in t:
            die('Ev6BtTrigger is not a public final class')
        return t
    if os.path.exists(path('com/ev6/cpwl/Ev6BtTrigger')):
        die('com/ev6/cpwl/Ev6BtTrigger is there already')
    move_class('com/tcc/iap2server/Ev6BtTrigger', 'com/ev6/cpwl/Ev6BtTrigger', fix)


def a1_gpm_conn():
    """L1 anchor (HUD 0.6.1): the Android Auto connection hook AaConn.connect() leaves the head of GalConnectionSession.initGalReceiver (a body that differs
    on V035-V038: 10 of 16 held builds) for the head of GalReceiver.init()V, which only initGalReceiver calls (after it made the receiver) and whose body is the same on all 16 (anchors.py).
    AaConn.connect only reads this connection's settings and writes a log line; nothing between the two points reads them (the receiver's constructor has no hook of ours)."""
    S = 'com/google/android/projection/service/GalConnectionSession'
    G = 'com/google/android/projection/protocol/GalReceiver'
    call = '    invoke-static {}, Lcom/jmk/hud/AaConn;->connect()V\n'
    t = read(S)
    span = method(t, '.method private initGalReceiver()V') or method(t, '.method public initGalReceiver()V') or method(t, '.method initGalReceiver()V')
    if not span:
        die('%s has no initGalReceiver()V' % S)
    m = t[span[0]:span[1]]
    if m.count(call) != 1:
        die('initGalReceiver does not carry the AaConn.connect call once')
    m2 = m.replace(call + '\n', '', 1) if (call + '\n') in m else m.replace(call, '', 1)
    write(S, t[:span[0]] + m2 + t[span[1]:])
    g = read(G)
    span = method(g, '.method public init()V')
    if not span:
        die('%s has no public init()V' % G)
    m = g[span[0]:span[1]]
    head = '.method public init()V\n    .registers '
    if not m.startswith(head) or 'AaConn' in m:
        die('GalReceiver.init()V is not the stock method this anchor expects')
    k = m.index('\n', len(head)) + 1
    m = m[:k] + '\n' + call + m[k:]
    write(G, g[:span[0]] + m + g[span[1]:])
    say('%s.initGalReceiver -> %s.init()V head: AaConn.connect() (A1, the anchor of 16 of 16 held builds)' % (S, G))


def a2_dipo_tbtclear():
    """L1 (0.6.1): DipoService.onCreate's TbtClear.register(this, e/u.class) goes from after super.onCreate() to the method head (patch 2 places a head-only change on any body; the Service's base
    context is attached before onCreate runs, so registering a receiver there is valid). onCreate's body differs on V034 / V035 (DL3HEV, KA4) / V039 LX2PE."""
    S = 'com/daudio/app/dipo/service/DipoService'
    t = read(S)
    span = method(t, '.method public onCreate()V')
    if not span:
        die('%s has no onCreate()V' % S)
    m = t[span[0]:span[1]]
    ins = '    const-class v0, Lcom/daudio/app/dipo/e/u;\n\n    invoke-static {p0, v0}, Lcom/jmk/hud/TbtClear;->register(Landroid/content/Context;Ljava/lang/Class;)V\n'
    sup = '    invoke-super {p0}, Lcom/hkmc/app/HKMCService;->onCreate()V\n\n'
    if m.count(sup + ins) != 1:
        die('DipoService.onCreate is not the table result with TbtClear.register right after super.onCreate()')
    m = m.replace(sup + ins, sup, 1)
    link = '    invoke-static {p0}, Lcom/jmk/hud/Link;->register(Landroid/content/Context;)V\n'   # the bridge build's local-service link, registered at the same point
    head = ins
    if (sup + '\n' + link) in m or (sup + link) in m:
        m = m.replace(sup + '\n' + link, sup, 1) if (sup + '\n' + link) in m else m.replace(sup + link, sup, 1)
        head = ins + '\n' + link
    k = m.index('\n', m.index('    .registers ')) + 1
    m = m[:k] + '\n' + head + m[k:]
    write(S, t[:span[0]] + m + t[span[1]:])
    say('%s.onCreate: TbtClear.register%s moved to the method head (A2)' % (S, ' and Link.register' if head != ins else ''))


def a4_pp_attach():
    """L1 (0.6.1): WirelessPhoneProjectionService.onCreate's LeafiaExistingAp.attachPp(this) goes from after super.onCreate() to the method head (a head-only change patch 2 places on any
    body; it only keeps the service object; the base context is attached before onCreate). The body differs on LX2PE V039."""
    S = 'com/daudio/app/phoneprojection/wireless/service/WirelessPhoneProjectionService'
    t = read(S)
    span = method(t, '.method public onCreate()V')
    if not span:
        die('%s has no onCreate()V' % S)
    m = t[span[0]:span[1]]
    ins = '    invoke-static {p0}, Lcom/leafia/kr/usbexisting/LeafiaExistingAp;->attachPp(Ljava/lang/Object;)V\n'
    sup = '    invoke-super {p0}, Lcom/hkmc/app/HKMCService;->onCreate()V\n\n'
    if m.count(sup + ins) != 1:
        die('the PP service onCreate is not the table result with attachPp right after super.onCreate()')
    m = m.replace(sup + ins + '\n', sup, 1) if (sup + ins + '\n') in m else m.replace(sup + ins, sup, 1)
    k = m.index('\n', m.index('    .registers ')) + 1
    m = m[:k] + '\n' + ins + m[k:]
    write(S, t[:span[0]] + m + t[span[1]:])
    say('%s.onCreate: attachPp moved to the method head (A4)' % S)


LANE_START = '    const-string v2, "persist.leafia.cp.lanes"\n'
LANE_END = '    :cond_b6\n    :goto_b6\n'


def a5_iap2():
    """0.6.2 (V040, design Z4 §3): the Iap2 hooks carry no stock name a renamed build breaks.
    CpDeclare: the lane declaration (items 7 and 8 of the route guidance component) leaves the stock getComponentInfo for our class com/jmk/hud/CpDeclare.lanes(group);
      one line stays in the stock body, right after its last addObject. accessors: Iap2Service.jmkLock(Object) / jmkHandle(Object) (getmLock / getmHandleIap2): LeafiaExistingAp.iap2Send
      calls them directly instead of reflection by those names."""
    G = 'com/tcc/iap2server/Iap2InitInformationMsg$RouteGuidanceComponent$RouteGuidanceItem'
    t = read(G)
    span = method(t, '.method public getComponentInfo(Lcom/tcc/iap2/Iap2NotiMsg;)V')
    if not span:
        die('%s has no getComponentInfo' % G)
    m = t[span[0]:span[1]]
    i = m.find(LANE_START); j = m.find(LANE_END)
    if i < 0 or j < i or m.count(LANE_START) != 1:
        die('getComponentInfo is not the table result with the lane block')
    block = m[i:j]
    m = m[:i] + '    invoke-static {v0}, Lcom/jmk/hud/CpDeclare;->lanes(Lcom/tcc/iap2/Iap2NotiMsg$Iap2ObjGroup;)V\n\n' + m[j:]
    write(G, t[:span[0]] + m + t[span[1]:])
    # the block as a static method: the group v0 -> p0 (.registers 9: v0..v7 locals, p0 = v8), the constants it read from the stock method (v5 = 1, v6 = 0, v7 = 5) set first
    body = re.sub(r'\bv0\b', 'p0', block)
    cls = ('.class public final Lcom/jmk/hud/CpDeclare;\n.super Ljava/lang/Object;\n.source "CpDeclare"\n\n\n# the lane declaration of the CarPlay route guidance component (items 7, 8), moved out of the stock\n'
           '# getComponentInfo (HUD 0.6.2, PROCESS-FLOWS 6t): persist.leafia.cp.lanes on (default) adds them, a log line either way\n'
           '.method public static lanes(Lcom/tcc/iap2/Iap2NotiMsg$Iap2ObjGroup;)V\n    .registers 9\n\n    const/4 v7, 0x5\n\n    const/4 v6, 0x0\n\n    const/4 v5, 0x1\n\n'
           + body + '    :cond_b6\n    :goto_b6\n    return-void\n.end method\n')
    os.makedirs(os.path.join(root, 'com/jmk/hud'), exist_ok=True)
    write('com/jmk/hud/CpDeclare', cls)
    say('%s.getComponentInfo: the lane declaration moved to com/jmk/hud/CpDeclare.lanes (one line left) (A5)' % G)
    S = 'com/tcc/iap2server/Iap2Service'
    if 'getmLock()Ljava/lang/Object;' in read(S):
        add_method(S, '.method public static jmkLock(Ljava/lang/Object;)Ljava/lang/Object;',
                   '    .registers 2\n\n    check-cast p0, Lcom/tcc/iap2server/Iap2Service;\n\n    invoke-virtual {p0}, Lcom/tcc/iap2server/Iap2Service;->getmLock()Ljava/lang/Object;\n\n    move-result-object v0\n\n    return-object v0',
                   'A5: getmLock for LeafiaExistingAp.iap2Send')
        add_method(S, '.method public static jmkHandle(Ljava/lang/Object;)Ljava/lang/Object;',
                   '    .registers 3\n\n    check-cast p0, Lcom/tcc/iap2server/Iap2Service;\n\n    invoke-virtual {p0}, Lcom/tcc/iap2server/Iap2Service;->getmHandleIap2()J\n\n    move-result-wide v0\n\n'
                   '    invoke-static {v0, v1}, Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;\n\n    move-result-object v0\n\n    return-object v0', 'A5: getmHandleIap2 for LeafiaExistingAp.iap2Send')
        L = 'com/leafia/kr/usbexisting/LeafiaExistingAp'
        x = read(L)
        for name, acc in (('getmLock', 'jmkLock'), ('getmHandleIap2', 'jmkHandle')):
            pat = re.compile(r'    const-string (v\d+), "%s"\n\n    new-array (v\d+), v\d+, \[Ljava/lang/Class;\n\n    new-array (v\d+), v\d+, \[Ljava/lang/Object;\n\n'
                             r'    invoke-static \{v0, \1, \2, \3\}, Lcom/leafia/kr/usbexisting/LeafiaExistingAp;->call\(Ljava/lang/Object;Ljava/lang/String;\[Ljava/lang/Class;\[Ljava/lang/Object;\)Ljava/lang/Object;\n' % name)
            if len(pat.findall(x)) != 1:
                die('LeafiaExistingAp.iap2Send does not call %s by reflection once' % name)
            x = pat.sub('    invoke-static {v0}, Lcom/tcc/iap2server/Iap2Service;->%s(Ljava/lang/Object;)Ljava/lang/Object;\n' % acc, x)
        write(L, x)
        say('%s.iap2Send: getmLock / getmHandleIap2 through Iap2Service.jmkLock / jmkHandle (A5: no reflection by name)' % L)
    # Ev6BtTrigger reads the connected component through an accessor too (V040 renames getComponent): after this our classes name only jmk* accessors, isConnected and the native
    # Iap2WiFiAccessoryConfigInformation of Iap2Service (src/porter/pfix-family.py checks that list before it moves them to another family)
    if not re.search(r'^\.method public static getComponent\(\)I$', read(S), re.M):
        die('Iap2Service has no public static getComponent()I')
    add_method(S, '.method public static jmkComponent()I', '    .registers 1\n\n    invoke-static {}, Lcom/tcc/iap2server/Iap2Service;->getComponent()I\n\n    move-result v0\n\n    return v0',
               'A5: getComponent for Ev6BtTrigger')
    replace_once('com/ev6/cpwl/Ev6BtTrigger', 'Lcom/tcc/iap2server/Iap2Service;->getComponent()I', 'Lcom/tcc/iap2server/Iap2Service;->jmkComponent()I', 'getComponent through Iap2Service.jmkComponent (A5)')


def rename_added(cls, olds, new_of):
    """A3 (0.6.1): a method WE add to a stock class under a short / stock-like name collides on a build that has a method of that name (porter: "added method already exists in target"):
    static methods only (no override can depend on the name), renamed in the class and in every reference of the tree"""
    t = read(cls)
    for o in olds:
        name, sig = o.split('(', 1)
        if not re.search(r'^\.method [a-z ]*static [a-z ]*%s\(%s$' % (re.escape(name), re.escape(sig)), t, re.M):
            die('%s has no static %s' % (cls, o))
    n = 0
    for d, _, fs in os.walk(root):
        for f in fs:
            if not f.endswith('.smali'):
                continue
            p = os.path.join(d, f)
            x = open(p, encoding='utf-8').read(); y = x
            for o in olds:
                name, sig = o.split('(', 1)
                y = y.replace('L%s;->%s(%s' % (cls, name, sig), 'L%s;->%s(%s' % (cls, new_of(name), sig))
            if p == path(cls):
                for o in olds:
                    name, sig = o.split('(', 1)
                    y = re.sub(r'^(\.method [a-z ]*static [a-z ]*)%s\(%s$' % (re.escape(name), re.escape(sig)), lambda mm: mm.group(1) + new_of(name) + '(' + sig, y, flags=re.M)
            if y != x:
                open(p, 'w', encoding='utf-8').write(y); n += 1
    say('%s: %s renamed (%d files) (A3: no clash with a stock method of the same name on another build)' % (cls, ', '.join('%s -> %s' % (o.split('(')[0], new_of(o.split('(')[0])) for o in olds), n))


def a3_dipo_accessors():
    rename_added('com/daudio/app/dipo/e/c', ['g(Lcom/daudio/app/dipo/e/c;)I', 'h(Lcom/daudio/app/dipo/e/c;)J', 'i(Lcom/daudio/app/dipo/e/c;)I', 'j(Lcom/daudio/app/dipo/e/c;)J'], lambda n: 'jmk$' + n)
    rename_added('com/daudio/app/dipo/e/v', ['f(Lcom/daudio/app/dipo/e/v;)I'], lambda n: 'jmk$' + n)


def a3_navi_proj():
    rename_added('com/mnsoft/navi/b/i', ['projectionRoute()Z'], lambda n: 'leafiaProjectionRoute')


if variant == 'gpm':
    f1_leafia_turn(); f6_gpm_tick(); a1_gpm_conn()
elif variant == 'navi':
    f1_leafia_turn(); f2_navi_proj(); a3_navi_proj()
elif variant == 'dipo-bridge':
    f1_leafia_turn(); f2_dipo_accessors(); f4_rg_restart(); a2_dipo_tbtclear(); a3_dipo_accessors()
elif variant == 'iap2-bridge':
    f4_ev6_trigger(); a5_iap2()
elif variant in ('dipo-tbt',):
    a2_dipo_tbtclear(); a3_dipo_accessors()
elif variant == 'pp-bridge':
    a4_pp_attach()
elif variant in ('iap2-tbt',):
    open(os.path.join(root, '.pfix-none'), 'w').close()
    say('nothing to fix: the table result is the porter source as it is')
else:
    die('unknown variant')

# the rule the pack is checked with as well (pack.py): no class of ours may carry a 0x7f+6 hex token (porter's Names.TOK resource pattern)
TOK = re.compile(r'(?<![A-Za-z0-9_])(0x7f[0-9a-f]{6})(?![A-Za-z0-9_])')
OURS = ('com/jmk/', 'com/leafia/', 'jmkhud/', 'com/ev6/')
left = []
for d, _, fs in os.walk(root):
    for f in fs:
        if f.endswith('.smali'):
            rel = os.path.relpath(os.path.join(d, f), root)
            if rel.startswith(OURS):
                for i, l in enumerate(open(os.path.join(d, f), encoding='utf-8'), 1):
                    if TOK.search(l):
                        left.append('%s:%d: %s' % (rel, i, l.strip()))
if left:
    die('0x7f+6 hex constants left in our classes: %s' % left[:6])
say('no 0x7f+6 hex constant in our classes')
