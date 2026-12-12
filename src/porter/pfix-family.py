#!/usr/bin/env python3
"""HUD porter path, code families (HUD 0.6.2, PROCESS-FLOWS 6t, design Z4): the porter source of a pack for ANOTHER family of stock builds, made from the same porter source as
the base pack (src/porter/pfix.py's output on the NEEV V039 table result), so both packs carry the same code of ours and the same hooks.

    src/porter/pfix-family.py <family> <variant> <base porter source tree> <family stock tree>

<base porter source tree>: baksmali of the base pack's porter source (pack.py's work-fixed/<pack>/fixed.dex). <family stock tree>: the family's stock code (porter deodex of its
stock odex); it is turned into the family's porter source in place. Every edit finds its place by what the renamed build keeps (a string constant, a framework call, an
Android callback name: design Z4 §3), names the lines it expects, and fails (exit 3) when they are not there exactly once. Every line it writes is logged ("pfix-family …").

Families:
  v040   Iap2ServerApp of the V040 firmware (code 9ce82b1e: ProGuard renamed it, the code is V039's; design Z4 §2 holds the name table)
         iap2-tbt     c.j() (the ()V method with "com.hkmc.software.connectivity.carplay_wireless" and 0x3e7): the wireless step check 0x3e7 -> 0x0 after c.i() (V039: checkSupportsFeatures)
         iap2-bridge  the same, and:
                      z.F (the method with " Route... GetComponet  mName "): CpDeclare.lanes(group) after the last addObject(II[I)V of the group (V039: getComponentInfo)
                      f.onReceive (the BroadcastReceiver whose outer is Iap2Service): Ev6BtTrigger.handle(outer, intent) at the head (V039: Iap2Service$1)
                      Iap2Service.aI (the method with "OnSendWifiInformation start"): LeafiaExistingAp.iap2Send(this) at the head (V039: OnSendWifiInformation)
                      Iap2Service.onCreate: attachIap2 after the super call, Ev6BtTrigger.register after the registerReceiver of its one BroadcastReceiver field;
                      onDestroy: detach at the head
                      the accessors our classes call, on the family's names: jmkSerial f(String), jmkConnect B(I), jmkDisconnect C(I), jmkLock ag(), jmkHandle ad(), jmkComponent aE();
                      each target's body is compared with the base build's member first (the same code up to own names, or exit 3)
                      our classes (com/ev6, com/jmk, com/leafia) copied from the base porter source; of the members the base Iap2Service declares they may name only those
                      accessors and isConnected (android.app.Service's own members are kept), and iap2Send's native Iap2WiFiAccessoryConfigInformation must be there (exit 3 otherwise)
"""
import difflib, os, re, shutil, sys

family, variant, base, root = sys.argv[1:5]


def say(s):
    print('pfix-family %s %s: %s' % (family, variant, s))


def die(s):
    sys.stderr.write('pfix-family %s %s: FAIL: %s\n' % (family, variant, s))
    sys.exit(3)


def path(cls, r=None):
    return os.path.join(r or root, cls + '.smali')


def read(cls, r=None):
    p = path(cls, r)
    if not os.path.exists(p):
        die('no class %s in %s' % (cls, 'the base' if r else 'the family stock'))
    return open(p, encoding='utf-8').read()


def write(cls, text):
    open(path(cls), 'w', encoding='utf-8').write(text)


def methods(text):
    """(head, start, end) of every method"""
    out = []
    for m in re.finditer(r'^\.method [^\n]*$', text, re.M):
        j = text.index('\n.end method', m.end())
        out.append((m.group(0), m.start(), j + len('\n.end method')))
    return out


def the_method(cls, pred, what):
    t = read(cls)
    hit = [x for x in methods(t) if pred(x[0], t[x[1]:x[2]])]
    if len(hit) != 1:
        die('%s: %d methods are %s, not one' % (cls, len(hit), what))
    return t, hit[0]


def edit_method(cls, pred, what, fn):
    t, (h, i, j) = the_method(cls, pred, what)
    m = fn(t[i:j])
    write(cls, t[:i] + m + t[j:])
    say('%s.%s: %s' % (cls, h.split()[-1].split('(')[0], what))


def after_registers(m, block):
    k = re.search(r'^    \.registers \d+\n', m, re.M)
    if not k:
        die('a method without .registers')
    return m[:k.end()] + '\n' + block + '\n' + m[k.end():]


def once(m, old, new, what):
    if m.count(old) != 1:
        die('%s: the expected lines are there %d times, not once' % (what, m.count(old)))
    return m.replace(old, new)


DEBUG = ('.line ', '.local ', '.end local', '.restart local', '.prologue', '.param ', '.end param', '.source ')
LABEL = re.compile(r':(?:cond|goto|try_start|try_end|catch|catchall|pswitch|pswitch_data|sswitch|sswitch_data|array)_[0-9a-z]+(?![A-Za-z0-9_])')
REG = re.compile(r'\b[vp]\d+\b')
OWN = re.compile(r'Lcom/tcc/iap2server/[A-Za-z0-9_$]+;(->[A-Za-z0-9_$<>]+)?')


def canon(body):
    names = {}
    out = []
    for l in body.split('\n')[1:]:
        s = l.strip()
        if not s or s.startswith('#') or s.startswith(DEBUG):
            continue
        s = LABEL.sub(lambda x: names.setdefault(x.group(0), ':L%d' % len(names)), s)
        out.append(REG.sub('r', OWN.sub('#', s)))   # registers too: ProGuard's optimiser allocates them again
    return out


def same_code(bcls, bhead, fcls, fhead):
    """the base member and the family member are the same code up to own names and registers (ProGuard renames, the bodies stay): difflib ratio >= 0.95 of the canonical lines
    (V040: the six accessor targets 0.98-1.00; receiveConnect against C, receiveDisconnect against B 0.81)"""
    def body(cls, head, r):
        t = read(cls, r)
        for h, i, j in methods(t):
            if h == head:
                return t[i:j]
        die('%s has no %s' % (cls, head))
    a, b = canon(body(bcls, bhead, base)), canon(body(fcls, fhead, None))
    r = difflib.SequenceMatcher(None, a, b, autojunk=False).ratio()
    if r < 0.95:
        die('%s %s is not the code of the base %s (ratio %.2f)' % (fcls, fhead, bhead, r))
    return r


S = 'com/tcc/iap2server/Iap2Service'
SD = 'Lcom/tcc/iap2server/Iap2Service;'
BASE_IIM = 'com/tcc/iap2server/Iap2InitInformationMsg'


def v040_wireless_step():
    # the class with the carplay_wireless feature check (V039 Iap2InitInformationMsg = V040 c)
    cls = 'com/tcc/iap2server/c'
    def fix(m):
        k = re.findall(r'(    invoke-virtual \{p0\}, Lcom/tcc/iap2server/c;->(\w+)\(\)I\n\n    move-result (v\d+)\n\n    const/16 (v\d+), )0x3e7\n', m)
        if len(k) != 1:
            die('c: the step check (invoke c.?()I, move-result, const/16 0x3e7) is there %d times, not once' % len(k))
        pre, getter = k[0][0], k[0][1]
        same_code(BASE_IIM, '.method public getStepOfSpec()I', cls, '.method public %s()I' % getter)
        return m.replace(pre + '0x3e7\n', pre + '0x0\n')
    edit_method(cls, lambda h, b: '"com.hkmc.software.connectivity.carplay_wireless"' in b and h.endswith('()V') and ', 0x3e7\n' in b, 'the wireless step check 0x3e7 -> 0x0 (V039 checkSupportsFeatures)', fix)


def v040_lanes():
    cls = 'com/tcc/iap2server/z'
    def fix(m):
        calls = list(re.finditer(r'^    invoke-virtual \{(v\d+), v\d+, v\d+, v\d+\}, Lcom/tcc/iap2/Iap2NotiMsg\$Iap2ObjGroup;->addObject\(II\[I\)V\n', m, re.M))
        if not calls:
            die('z.F has no addObject(II[I)V')
        g = calls[-1].group(1)
        if len(set(c.group(1) for c in calls)) != 1:
            die('z.F: the addObject calls name more than one group register')
        e = calls[-1].end()
        return m[:e] + '\n    invoke-static {%s}, Lcom/jmk/hud/CpDeclare;->lanes(Lcom/tcc/iap2/Iap2NotiMsg$Iap2ObjGroup;)V\n' % g + m[e:]
    edit_method(cls, lambda h, b: '" Route... GetComponet  mName "' in b and h.endswith('(Lcom/tcc/iap2/Iap2NotiMsg;)V'), 'CpDeclare.lanes(group) after the last addObject (V039 getComponentInfo)', fix)


def v040_receiver():
    # the BroadcastReceiver whose synthetic outer field is the Iap2Service (V039 Iap2Service$1)
    hits = []
    for f in os.listdir(os.path.join(root, 'com/tcc/iap2server')):
        t = open(os.path.join(root, 'com/tcc/iap2server', f), encoding='utf-8').read()
        o = re.findall(r'^\.field final synthetic (\w+):Lcom/tcc/iap2server/Iap2Service;$', t, re.M)
        if '\n.super Landroid/content/BroadcastReceiver;\n' in t and len(o) == 1:
            hits.append((f[:-6], o[0]))
    if len(hits) != 1:
        die('%d BroadcastReceivers have an Iap2Service outer, not one' % len(hits))
    cls, outer = 'com/tcc/iap2server/' + hits[0][0], hits[0][1]
    # the base body carries our hook and V039's access$ calls, so the strings are compared: the same intent actions and extras, nothing else
    def strings(c, r):
        t = read(c, r)
        for h, i, j in methods(t):
            if h == '.method public onReceive(Landroid/content/Context;Landroid/content/Intent;)V':
                return sorted(set(re.findall(r'const-string(?:/jumbo)? [vp]\d+, "([^"]*)"', t[i:j])))
        die('%s has no onReceive' % c)
    if strings(S + '$1', base) != strings(cls, None):
        die('%s.onReceive does not handle the strings of the base Iap2Service$1.onReceive' % cls)
    block = ('    :try_start_jmk0\n    iget-object v0, p0, L%s;->%s:Lcom/tcc/iap2server/Iap2Service;\n\n'
             '    invoke-static {v0, p2}, Lcom/ev6/cpwl/Ev6BtTrigger;->handle(Lcom/tcc/iap2server/Iap2Service;Landroid/content/Intent;)Z\n\n    move-result v0\n    :try_end_jmk0\n'
             '    .catchall {:try_start_jmk0 .. :try_end_jmk0} :catchall_jmk0\n\n    if-eqz v0, :cond_jmk0\n\n    return-void\n\n    :catchall_jmk0\n    :cond_jmk0\n') % (cls, outer)
    edit_method(cls, lambda h, b: h == '.method public onReceive(Landroid/content/Context;Landroid/content/Intent;)V', 'Ev6BtTrigger.handle(%s, intent) at the head (V039 Iap2Service$1)' % outer,
                lambda m: after_registers(m, block))


def v040_service():
    t = read(S)
    # the one BroadcastReceiver field (V039 mIap2ServiceReceiver)
    rf = re.findall(r'^\.field private (\w+):Landroid/content/BroadcastReceiver;$', t, re.M)
    if len(rf) != 1:
        die('Iap2Service has %d BroadcastReceiver fields, not one' % len(rf))
    rf = rf[0]
    edit_method(S, lambda h, b: h.startswith('.method private ') and h.endswith('()V') and '"OnSendWifiInformation start"' in b, 'LeafiaExistingAp.iap2Send(this) at the head (V039 OnSendWifiInformation)',
                lambda m: after_registers(m, '    invoke-static {p0}, Lcom/leafia/kr/usbexisting/LeafiaExistingAp;->iap2Send(Ljava/lang/Object;)Z\n\n    move-result v0\n\n'
                                             '    if-eqz v0, :cond_jmk0\n\n    return-void\n\n    :cond_jmk0'))

    def create(m):
        m = once(m, '    invoke-super {p0}, Landroid/app/Service;->onCreate()V\n',
                 '    invoke-super {p0}, Landroid/app/Service;->onCreate()V\n\n    invoke-static {p0}, Lcom/leafia/kr/usbexisting/LeafiaExistingAp;->attachIap2(Ljava/lang/Object;)V\n', 'onCreate: the super call')
        k = list(re.finditer(r'^    iget-object (v\d+), p0, Lcom/tcc/iap2server/Iap2Service;->%s:Landroid/content/BroadcastReceiver;\n\n'
                             r'    invoke-virtual \{p0, \1, v\d+\}, Lcom/tcc/iap2server/Iap2Service;->registerReceiver\(Landroid/content/BroadcastReceiver;Landroid/content/IntentFilter;\)Landroid/content/Intent;\n\n'
                             r'    (new-instance|const/4|const/16|const-string|sget-object) (v\d+),' % rf, m, re.M))
        if len(k) != 1:
            die('onCreate: the registerReceiver of %s followed by an instruction that writes a register is there %d times, not once' % (rf, len(k)))
        r = k[0].group(3)   # the next instruction writes it: free here
        at = k[0].start(2) - 4
        blk = ('    :try_start_jmk1\n    iget-object %s, p0, Lcom/tcc/iap2server/Iap2Service;->%s:Landroid/content/BroadcastReceiver;\n\n'
               '    invoke-static {p0, %s}, Lcom/ev6/cpwl/Ev6BtTrigger;->register(Lcom/tcc/iap2server/Iap2Service;Landroid/content/BroadcastReceiver;)V\n    :try_end_jmk1\n'
               '    .catchall {:try_start_jmk1 .. :try_end_jmk1} :catchall_jmk1\n\n    :catchall_jmk1\n') % (r, rf, r)
        return m[:at] + blk + m[at:]
    edit_method(S, lambda h, b: h == '.method public onCreate()V', 'attachIap2 after the super call, Ev6BtTrigger.register(this, %s) after its registerReceiver' % rf, create)
    edit_method(S, lambda h, b: h == '.method public onDestroy()V', 'LeafiaExistingAp.detach(this) at the head',
                lambda m: after_registers(m, '    invoke-static {p0}, Lcom/leafia/kr/usbexisting/LeafiaExistingAp;->detach(Ljava/lang/Object;)V'))
    # the accessors, on the family's names (Z4 §2), each target compared with the base member first
    acc = [('.method public static jmkSerial(%sLjava/lang/String;)V' % SD, '.method private setDeviceSerial(Ljava/lang/String;)V', '.method private f(Ljava/lang/String;)V',
            '    .registers 2\n\n    invoke-direct {p0, p1}, %s->f(Ljava/lang/String;)V\n\n    return-void' % SD),
           ('.method public static jmkConnect(%sI)V' % SD, '.method private receiveConnect(I)V', '.method private B(I)V', '    .registers 2\n\n    invoke-direct {p0, p1}, %s->B(I)V\n\n    return-void' % SD),
           ('.method public static jmkDisconnect(%sI)V' % SD, '.method private receiveDisconnect(I)V', '.method private C(I)V', '    .registers 2\n\n    invoke-direct {p0, p1}, %s->C(I)V\n\n    return-void' % SD),
           ('.method public static jmkLock(Ljava/lang/Object;)Ljava/lang/Object;', '.method public getmLock()Ljava/lang/Object;', '.method public ag()Ljava/lang/Object;',
            '    .registers 2\n\n    check-cast p0, %s\n\n    invoke-virtual {p0}, %s->ag()Ljava/lang/Object;\n\n    move-result-object v0\n\n    return-object v0' % (SD, SD)),
           ('.method public static jmkHandle(Ljava/lang/Object;)Ljava/lang/Object;', '.method public getmHandleIap2()J', '.method public ad()J',
            '    .registers 3\n\n    check-cast p0, %s\n\n    invoke-virtual {p0}, %s->ad()J\n\n    move-result-wide v0\n\n    invoke-static {v0, v1}, Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;\n\n'
            '    move-result-object v0\n\n    return-object v0' % (SD, SD)),
           ('.method public static jmkComponent()I', '.method public static getComponent()I', '.method public static aE()I', '    .registers 1\n\n    invoke-static {}, %s->aE()I\n\n    move-result v0\n\n    return v0' % SD)]
    for head, bm, fm, body in acc:
        r = same_code(S, bm, S, fm)
        t = read(S)
        name = head.split()[-1].split('(')[0]
        if re.search(r'^\.method .*\b%s\(' % re.escape(name), t, re.M):
            die('Iap2Service already has a method named %s' % name)
        k = t.find('\n# virtual methods\n')
        block = '\n' + head + '\n' + body + '\n.end method\n'
        write(S, t[:k] + block + t[k:] if k >= 0 else t.rstrip('\n') + '\n' + block)
        say('%s: added %s -> %s (the base %s, same code %.2f)' % (S, name, fm.split()[-1], bm.split()[-1], r))


ALLOWED = {'jmkSerial', 'jmkConnect', 'jmkDisconnect', 'jmkLock', 'jmkHandle', 'jmkComponent', 'isConnected'}


def v040_ours():
    n = 0
    # the members the base Iap2Service declares itself (ProGuard may rename them); the rest our classes call through it are android.app.Service's (registerReceiver …): kept
    own = set(re.findall(r'^\.(?:method|field) [^\n]*?([A-Za-z0-9_$<>]+)[(:]', read(S, base), re.M))
    for top in ('com/ev6', 'com/jmk', 'com/leafia'):
        src = os.path.join(base, top)
        if not os.path.isdir(src):
            continue
        if os.path.exists(os.path.join(root, top)):
            die('the family stock has %s already' % top)
        shutil.copytree(src, os.path.join(root, top))
        for d, _, fs in os.walk(os.path.join(root, top)):
            for f in fs:
                t = open(os.path.join(d, f), encoding='utf-8').read(); n += 1
                for m in re.finditer(r'Lcom/tcc/iap2server/([A-Za-z0-9_$]+);(?:->([A-Za-z0-9_$<>]+))?', t):
                    if m.group(1) != 'Iap2Service' or (m.group(2) in own and m.group(2) not in ALLOWED):
                        die('%s names %s: not one of the members the family keeps or our accessors' % (os.path.relpath(os.path.join(d, f), root), m.group(0)))
                for s in re.findall(r'const-string(?:/jumbo)? v\d+, "([^"]*)"', t):
                    if s in ('getmLock', 'getmHandleIap2', 'getComponent', 'receiveConnect', 'receiveDisconnect', 'setDeviceSerial', 'mIap2ServiceReceiver'):
                        die('%s still names the stock member %s by a string' % (f, s))
    if 'Iap2WiFiAccessoryConfigInformation(JLandroid/os/Parcel;)Z' not in read(S):
        die('Iap2Service has no native Iap2WiFiAccessoryConfigInformation (iap2Send calls it by name)')
    say('our classes copied from the base porter source: %d files, they name only %s of Iap2Service' % (n, ', '.join(sorted(ALLOWED))))


if family != 'v040':
    die('unknown family')
if variant == 'iap2-tbt':
    v040_wireless_step()
elif variant == 'iap2-bridge':
    v040_ours(); v040_wireless_step(); v040_lanes(); v040_receiver(); v040_service()
else:
    die('the family v040 has no %s pack' % variant)
