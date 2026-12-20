//! Build machine only (feature `host`): makes the rule file of a pack from its reference stock app.
//!
//! A = the reference stock, deodexed by this tool. B = what the VM porter made of the same stock with the pack. The
//! difference, class by class and method by method, becomes the rules (port.rs says what a rule file holds):
//!   * a class of B that A does not have is ours, and goes into the rule dex whole;
//!   * fields and methods a stock class has only in B go into the rule dex in a class of the same name;
//!   * a stock method that differs becomes a template: an alignment of the two instruction lists (longest common
//!     subsequence) says which ranges of B are A's; only the rest is carried.
//!
//! Anything else that differs (a class or member that is gone, another superclass, other annotations ...) is not a rule
//! this format has, and making the rules fails. The last step proves the result: the rules are applied to the reference
//! stock again and the outcome must be B, class by class, by name.
use crate::bail;
use crate::bail_tool;
use crate::dexfile::{tl_items, DexFile, ACC_STATIC};
use crate::err::Res;
use crate::model::{untag_off, MClass, MCode, MEncMethod, Model, SvItem};
use crate::opcodes::{self as op, info, insn_width, is_payload, opcode, Fmt};
use crate::port::{class_body_hash, class_sig_hash, is_direct, method_hash, Hash, Importer, Names, Pin, Rules, Seg, TCatch, Template, PIN_BODY, PIN_METHOD, PIN_SIG};
use crate::trans::{self, Remap};
use crate::util::{add, hex, mul, sha256, sub, to_u32, us, Buf, Get, Map, Sha256, NO_INDEX};
use crate::writer;
use std::rc::Rc;

/// How much of the stock classes our code names must be as in the reference.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Level {
    /// only the methods that change
    Min,
    /// and the shape of every stock class our code names or changes
    Sig,
    /// and the code of every method of those classes
    Body,
}

#[derive(Default, Debug, Clone, Copy)]
pub struct MkStats {
    pub new_classes: u32,
    pub added_fields: u32,
    pub added_methods: u32,
    pub templates: u32,
    pub ours_units: u64,
    pub copied_units: u64,
    pub fixes: u32,
    pub pins: u32,
}

fn lossy(b: &[u8]) -> String {
    String::from_utf8_lossy(b).into_owned()
}

/// (name, type descriptor) of a field
fn field_key(m: &Model, f: u32) -> Res<(Vec<u8>, Vec<u8>)> {
    let x = m.fields.at(us(f))?;
    Ok((m.str_data(x.name)?.to_vec(), m.type_desc(x.typ)?.to_vec()))
}

/// (name, "(params)ret") of a method
fn method_key(m: &Model, i: u32) -> Res<(Vec<u8>, Vec<u8>)> {
    let x = m.methods.at(us(i))?;
    let p = m.protos.at(us(x.proto))?;
    let mut sig = vec![b'('];
    for &t in &p.params {
        sig.extend_from_slice(m.type_desc(t)?);
    }
    sig.push(b')');
    sig.extend_from_slice(m.type_desc(p.ret)?);
    Ok((m.str_data(x.name)?.to_vec(), sig))
}

// ---- alignment of two methods ----

struct Ins {
    at: usize,
    w: usize,
    /// what the instruction is, by name, without where it branches to
    key: Vec<u8>,
}

fn decode(m: &Model, insns: &[u16]) -> Res<Vec<Ins>> {
    let mut v = Vec::new();
    let mut at = 0;
    while let Some(&u) = insns.get(at) {
        let w = insn_width(insns, at)?;
        let body = insns.span(at, w)?;
        let mut key: Vec<u8> = Vec::new();
        let units = |key: &mut Vec<u8>, us_: &[u16]| {
            for &x in us_ {
                key.extend_from_slice(&x.to_le_bytes());
            }
        };
        if is_payload(u) {
            match u {
                // packed switch: ident, size, first key; the targets are branches
                0x0100 => units(&mut key, body.span(0, 4)?),
                // sparse switch: ident, size, keys
                0x0200 => units(&mut key, body.span(0, add(2, mul(2, usize::from(body.v(1)?))?)?)?),
                _ => units(&mut key, body),
            }
        } else {
            let oi = info(u);
            match oi.fmt {
                Fmt::F10t => key.push(opcode(u)),
                Fmt::F20t | Fmt::F30t | Fmt::F21t | Fmt::F22t | Fmt::F31t => units(&mut key, body.span(0, 1)?),
                _ if oi.rf != op::Ref::None => {
                    units(&mut key, body.span(0, 1)?);
                    let mut n = Names::new(m);
                    let (idx, rest) = if oi.fmt == Fmt::F31c {
                        (u32::from(body.v(1)?) | (u32::from(body.v(2)?) << 16), body.tail(3)?)
                    } else {
                        (u32::from(body.v(1)?), body.tail(2)?)
                    };
                    match oi.rf {
                        op::Ref::Str => n.s(idx, "")?,
                        op::Ref::Type => n.t(idx, "")?,
                        op::Ref::Field => n.f(idx, "")?,
                        _ => n.me(idx, "")?,
                    };
                    key.extend_from_slice(&n.h.finish());
                    units(&mut key, rest);
                }
                _ => units(&mut key, body),
            }
        }
        v.push(Ins { at, w, key });
        at = add(at, w)?;
    }
    Ok(v)
}

/// For each instruction of `b`: the instruction of `a` it is, or None (longest common subsequence, in order).
fn align(a: &[Ins], b: &[Ins]) -> Res<Vec<Option<usize>>> {
    let mut out: Vec<Option<usize>> = vec![None; b.len()];
    // the common head and tail need no table
    let mut head = 0;
    while let (Some(x), Some(y)) = (a.get(head), b.get(head)) {
        if x.key != y.key {
            break;
        }
        out.put_at(head, Some(head))?;
        head = add(head, 1)?;
    }
    let mut tail = 0;
    loop {
        let (ia, ib) = (a.len().checked_sub(add(tail, 1)?), b.len().checked_sub(add(tail, 1)?));
        match (ia, ib) {
            (Some(ia), Some(ib)) if ia >= head && ib >= head && a.at(ia)?.key == b.at(ib)?.key => {
                out.put_at(ib, Some(ia))?;
                tail = add(tail, 1)?;
            }
            _ => break,
        }
    }
    let (n, m) = (sub(sub(a.len(), head)?, tail)?, sub(sub(b.len(), head)?, tail)?);
    if n == 0 || m == 0 {
        return Ok(out);
    }
    let (w, h) = (add(m, 1)?, add(n, 1)?);
    if mul(w, h)? > 200_000_000 {
        bail!("methods too long to align ({} x {} instructions)", n, m);
    }
    // l[i][j] = length of the longest common subsequence of a[head+i..] and b[head+j..]
    let mut l = vec![0u32; mul(w, h)?];
    for i in (0..n).rev() {
        for j in (0..m).rev() {
            let v = if a.at(add(head, i)?)?.key == b.at(add(head, j)?)?.key {
                add(l.v(add(mul(add(i, 1)?, w)?, add(j, 1)?)?)?, 1)?
            } else {
                l.v(add(mul(add(i, 1)?, w)?, j)?)?.max(l.v(add(mul(i, w)?, add(j, 1)?)?)?)
            };
            l.put_at(add(mul(i, w)?, j)?, v)?;
        }
    }
    let (mut i, mut j) = (0usize, 0usize);
    while i < n && j < m {
        if a.at(add(head, i)?)?.key == b.at(add(head, j)?)?.key {
            out.put_at(add(head, j)?, Some(add(head, i)?))?;
            i = add(i, 1)?;
            j = add(j, 1)?;
        } else if l.v(add(mul(add(i, 1)?, w)?, j)?)? >= l.v(add(mul(i, w)?, add(j, 1)?)?)? {
            i = add(i, 1)?;
        } else {
            j = add(j, 1)?;
        }
    }
    Ok(out)
}

/// The template of one changed method; indices in it are still B's.
fn template(a: &Model, b: &Model, ca: &MCode, eb: &MEncMethod, cb: &MCode, st: &mut MkStats) -> Res<Template> {
    let (ia, ib) = (decode(a, &ca.insns)?, decode(b, &cb.insns)?);
    let map = align(&ia, &ib)?;
    let mut segs: Vec<Seg> = Vec::new();
    let mut fixes = Vec::new();
    // the instruction of `a` a running copy would take next
    let mut next_a: Option<usize> = None;
    for (y, m) in ib.iter().zip(&map) {
        let units = cb.insns.span(y.at, y.w)?;
        match *m {
            Some(i) => {
                let x = ia.at(i)?;
                if x.w != y.w {
                    bail_tool!("aligned instructions of different width");
                }
                let stock = ca.insns.span(x.at, x.w)?;
                // units that are pool indices are equal by name (the key says so); any other unit that differs is a
                // branch distance, carried as a difference
                let u0 = units.v(0)?;
                let idx_units: &[usize] = if is_payload(u0) || info(u0).rf == op::Ref::None {
                    &[]
                } else if info(u0).fmt == Fmt::F31c {
                    &[1, 2]
                } else {
                    &[1]
                };
                for (k, (&sa, &sb)) in stock.iter().zip(units).enumerate() {
                    if sa != sb && !idx_units.contains(&k) {
                        fixes.push((to_u32(add(y.at, k)?)?, sb.wrapping_sub(sa)));
                    }
                }
                match (segs.last_mut(), next_a) {
                    (Some(Seg::Copy { len, .. }), Some(na)) if na == i => *len = add(*len, to_u32(x.w)?)?,
                    _ => segs.push(Seg::Copy { from: to_u32(x.at)?, len: to_u32(x.w)? }),
                }
                next_a = Some(add(i, 1)?);
                st.copied_units = st.copied_units.saturating_add(u64::from(to_u32(x.w)?));
            }
            None => {
                match segs.last_mut() {
                    Some(Seg::Ours(v)) if next_a.is_none() => v.extend_from_slice(units),
                    _ => segs.push(Seg::Ours(units.to_vec())),
                }
                next_a = None;
                st.ours_units = st.ours_units.saturating_add(u64::from(to_u32(y.w)?));
            }
        }
    }
    st.fixes = st.fixes.saturating_add(to_u32(fixes.len())?);
    let mut lists = Vec::new();
    for l in &cb.lists {
        lists.push(TCatch { pairs: l.pairs.clone(), all: l.all });
    }
    let mut tries = Vec::new();
    for t in &cb.tries {
        tries.push((t.start, t.count, to_u32(t.list)?));
    }
    Ok(Template { method: eb.idx, access: eb.access, regs: cb.regs, ins: cb.ins, outs: cb.outs, segs, fixes, tries, lists, result: method_hash(b, eb.access, Some(cb))? })
}

/// index of one model -> index of another model that has the same names (a tool error when it has not)
struct ByName<'a> {
    from: &'a Model,
    to: &'a Model,
}

impl Remap for ByName<'_> {
    fn s(&mut self, old: u32, _: &str) -> Res<u32> {
        match self.to.find_str(self.from.str_data(old)?) {
            Some(n) => Ok(n),
            None => bail_tool!("the rule dex lacks a string"),
        }
    }
    fn t(&mut self, old: u32, _: &str) -> Res<u32> {
        match self.to.find_type(self.from.type_desc(old)?) {
            Some(n) => Ok(n),
            None => bail_tool!("the rule dex lacks the type {}", lossy(self.from.type_desc(old)?)),
        }
    }
    fn f(&mut self, old: u32, _: &str) -> Res<u32> {
        let x = *self.from.fields.at(us(old))?;
        let (c, n, t) = (self.t(x.cls, "")?, self.s(x.name, "")?, self.t(x.typ, "")?);
        match self.to.find_field(c, n, t) {
            Some(n) => Ok(n),
            None => bail_tool!("the rule dex lacks a field"),
        }
    }
    fn me(&mut self, old: u32, _: &str) -> Res<u32> {
        let x = *self.from.methods.at(us(old))?;
        let p = self.from.protos.at(us(x.proto))?;
        let ret = self.t(p.ret, "")?;
        let mut params = Vec::with_capacity(p.params.len());
        for &t in &p.params {
            params.push(self.t(t, "")?);
        }
        let (c, n) = (self.t(x.cls, "")?, self.s(x.name, "")?);
        match self.to.find_proto(ret, &params).and_then(|p| self.to.find_method(c, n, p)) {
            Some(n) => Ok(n),
            None => bail_tool!("the rule dex lacks a method"),
        }
    }
}

/// What the rules are made for.
pub struct About<'a> {
    pub pack: &'a str,
    pub app: &'a str,
    /// where the rules came from, for people
    pub note: &'a str,
    /// the two counts of the porter's report for this run (kept in the rules)
    pub head: u32,
    pub ctx: u32,
    /// the stock classes the pack changes on some build (the pack's own list), by descriptor. Each is pinned with its
    /// code even when the porter changed nothing in it on this reference: on a build where it reads differently the
    /// porter may do something else.
    pub touched: &'a [Vec<u8>],
}

/// Makes the rules. `a`: the reference stock, deodexed. `b`: the VM porter's result for it.
pub fn make(about: &About, a: &Model, b: &Model, level: Level, st: &mut MkStats) -> Res<Rules> {
    let mut a_cls: Map<Vec<u8>, usize> = Map::default();
    for (i, k) in a.classes.iter().enumerate() {
        a_cls.insert(a.type_desc(k.cls)?.to_vec(), i);
    }
    let mut b_cls: Map<Vec<u8>, usize> = Map::default();
    for (i, k) in b.classes.iter().enumerate() {
        b_cls.insert(b.type_desc(k.cls)?.to_vec(), i);
    }
    for k in &a.classes {
        if !b_cls.contains_key(a.type_desc(k.cls)?) {
            bail!("{}: a stock class is gone in the porter's result", lossy(a.type_desc(k.cls)?));
        }
    }
    // the rule dex is built in `o`: only what is ours is brought over from B
    let mut o = Model::default();
    let slot = o.attach(b)?;
    let mut imp = Importer::new(&mut o, b, slot);
    let mut partial_o: Vec<u32> = Vec::new();
    // templates with B's indices, and the A method each one changes
    let mut templates: Vec<(Template, Hash)> = Vec::new();
    // the stock classes the porter changed on this reference (a method, or a member added)
    let mut changed: Map<Vec<u8>, ()> = Map::default();
    for kb in &b.classes {
        let name = b.type_desc(kb.cls)?;
        let ka = match a_cls.get(name) {
            Some(&i) => a.classes.at(i)?,
            None => {
                let c = imp.class(kb)?;
                imp.dst.classes.push(c);
                st.new_classes = st.new_classes.saturating_add(1);
                continue;
            }
        };
        let mut part = MClass { cls: NO_INDEX, access: 0, sup: NO_INDEX, source: NO_INDEX, has_data: true, ..Default::default() };
        let mut any = false;
        // fields
        let mut fa: Map<(Vec<u8>, Vec<u8>), (bool, u32)> = Map::default();
        for (stat, l) in [(true, &ka.sf), (false, &ka.ifl)] {
            for f in l {
                fa.insert(field_key(a, f.idx)?, (stat, f.access));
            }
        }
        let mut common = 0usize;
        for (stat, l) in [(true, &kb.sf), (false, &kb.ifl)] {
            for f in l {
                let key = field_key(b, f.idx)?;
                match fa.get(&key) {
                    Some(&(s, acc)) => {
                        if s != stat || acc != f.access {
                            bail!("{}: field {} changes its flags", lossy(name), lossy(&key.0));
                        }
                        common = add(common, 1)?;
                    }
                    None => {
                        if (f.access & ACC_STATIC != 0) != stat {
                            bail!("{}: field {} is in the wrong list", lossy(name), lossy(&key.0));
                        }
                        let e = imp.field_entry(f)?;
                        if stat {
                            part.sf.push(e);
                        } else {
                            part.ifl.push(e);
                        }
                        any = true;
                        st.added_fields = st.added_fields.saturating_add(1);
                    }
                }
            }
        }
        if common != fa.len() {
            bail!("{}: a stock field is gone in the porter's result", lossy(name));
        }
        // methods
        let mut ma: Map<(Vec<u8>, Vec<u8>), MEncMethod> = Map::default();
        for e in ka.dm.iter().chain(ka.vm.iter()) {
            ma.insert(method_key(a, e.idx)?, *e);
        }
        let mut common = 0usize;
        for e in kb.dm.iter().chain(kb.vm.iter()) {
            let key = method_key(b, e.idx)?;
            let ea = match ma.get(&key) {
                Some(ea) => ea,
                None => {
                    let n = imp.method_entry(e)?;
                    if is_direct(e.access) {
                        part.dm.push(n);
                    } else {
                        part.vm.push(n);
                    }
                    any = true;
                    st.added_methods = st.added_methods.saturating_add(1);
                    continue;
                }
            };
            common = add(common, 1)?;
            let code_a = match ea.code {
                Some(ci) => Some(a.codes.at(ci)?),
                None => None,
            };
            let code_b = match e.code {
                Some(ci) => Some(b.codes.at(ci)?),
                None => None,
            };
            let ha = method_hash(a, ea.access, code_a)?;
            if ha == method_hash(b, e.access, code_b)? {
                // the same code. The porter still wrote this method anew when only the debug info is gone (a stock
                // that already has what the pack changes): that is a template that copies everything.
                match (code_a, code_b) {
                    (Some(x), Some(y)) if x.has_debug() && !y.has_debug() => {}
                    _ => continue,
                }
            }
            let (ca, cb) = match (code_a, code_b) {
                (Some(x), Some(y)) => (x, y),
                _ => bail!("{}: method {} gains or loses its code", lossy(name), lossy(&key.0)),
            };
            if cb.has_debug() {
                bail!("{}: the changed method {} has debug info", lossy(name), lossy(&key.0));
            }
            let mut t = template(a, b, ca, e, cb, st)?;
            // bring over what the template names: its method, our instructions, the catch types
            t.method = imp.me(t.method, "template")?;
            for s in t.segs.iter_mut() {
                if let Seg::Ours(v) = s {
                    trans::remap_units(&mut imp, v, false)?;
                }
            }
            for l in t.lists.iter_mut() {
                for p in l.pairs.iter_mut() {
                    p.0 = imp.t(p.0, "catch handler")?;
                }
            }
            templates.push((t, ha));
            changed.insert(name.to_vec(), ());
            st.templates = st.templates.saturating_add(1);
        }
        if common != ma.len() {
            bail!("{}: a stock method is gone in the porter's result", lossy(name));
        }
        if any {
            changed.insert(name.to_vec(), ());
            part.cls = imp.t(kb.cls, "class")?;
            partial_o.push(part.cls);
            imp.dst.classes.push(part);
        }
    }
    drop(imp);

    // ---- pins: the stock classes the rule dex names (the classes of A among its types), and the stock classes those
    // inherit from: a member our code names through a class may be declared by one above it ----
    let mut pins_o: Vec<(u8, Vec<u8>, Hash)> = Vec::new();
    {
        let mut seen: Map<Vec<u8>, ()> = Map::default();
        let mut todo: Vec<usize> = Vec::new();
        // The pack's own list. A class of it that this build has under another name (the porter finds such a class by
        // what it looks like) cannot be pinned by the list. Then every class of the list must be one the porter changed
        // here: those are pinned below, with their code. That holds when the changed classes the list does not name are
        // as many as the listed classes this build does not have.
        let mut missing = 0usize;
        for d in about.touched {
            match a_cls.get(d.as_slice()) {
                Some(&i) => {
                    if seen.insert(d.clone(), ()).is_none() {
                        todo.push(i);
                    }
                }
                None => missing = add(missing, 1)?,
            }
        }
        if missing != 0 {
            let other = changed.keys().filter(|k| !seen.contains_key(k.as_slice())).count();
            if other < missing {
                bail!("the pack changes {} classes this build has under other names, and the porter changed only {} such here", missing, other);
            }
        }
        // a changed class is pinned with its code at every level
        let mut names: Vec<&Vec<u8>> = changed.keys().collect();
        names.sort();
        for d in names {
            if let Some(&i) = a_cls.get(d.as_slice()) {
                if seen.insert(d.clone(), ()).is_none() {
                    todo.push(i);
                }
            }
        }
        let strict = seen.clone();
        if level != Level::Min {
            for &s in &o.types {
                let d = o.str_data(s)?;
                let elem = d.iter().position(|&c| c != b'[').map_or(&[][..], |p| d.get(p..).unwrap_or(&[]));
                if let Some(&i) = a_cls.get(elem) {
                    if seen.insert(elem.to_vec(), ()).is_none() {
                        todo.push(i);
                    }
                }
            }
        }
        while let Some(i) = todo.pop() {
            let k = a.classes.at(i)?;
            let body = level == Level::Body || strict.contains_key(a.type_desc(k.cls)?);
            let (kind, h) = if body { (PIN_BODY, class_body_hash(a, k)?) } else { (PIN_SIG, class_sig_hash(a, k)?) };
            pins_o.push((kind, a.type_desc(k.cls)?.to_vec(), h));
            // the stock classes above a pinned one, except at the lowest level (there only the pack's own list is pinned)
            if level == Level::Min {
                continue;
            }
            let mut above: Vec<u32> = k.ifaces.clone();
            if k.sup != NO_INDEX {
                above.push(k.sup);
            }
            for t in above {
                let d = a.type_desc(t)?;
                if let Some(&j) = a_cls.get(d) {
                    if seen.insert(d.to_vec(), ()).is_none() {
                        todo.push(j);
                    }
                }
            }
        }
    }
    for (_, name, _) in &pins_o {
        o.intern_type(name)?;
    }

    // ---- the rule dex, and every index of the rules in its numbering ----
    let dex = writer::write_checked(&o)?;
    let buf = Rc::new(dex.clone());
    let n = buf.len();
    let p = Model::parse(Rc::new(DexFile::open(buf, 0, n, "rule dex")?))?;
    let mut by = ByName { from: &o, to: &p };
    let mut rules = Rules { pack: about.pack.to_string(), app: about.app.to_string(), note: about.note.to_string(), head: about.head, ctx: about.ctx, dex, ..Default::default() };
    for &t in &partial_o {
        rules.partial.push(by.t(t, "")?);
    }
    for (kind, name, hash) in pins_o {
        let idx = match p.find_type(&name) {
            Some(i) => i,
            None => bail_tool!("the rule dex lacks a pinned type"),
        };
        rules.pins.push(Pin { kind, idx, hash });
    }
    for (mut t, ha) in templates {
        t.method = by.me(t.method, "")?;
        for s in t.segs.iter_mut() {
            if let Seg::Ours(v) = s {
                trans::remap_units(&mut by, v, false)?;
            }
        }
        for l in t.lists.iter_mut() {
            for pr in l.pairs.iter_mut() {
                pr.0 = by.t(pr.0, "")?;
            }
        }
        rules.pins.push(Pin { kind: PIN_METHOD, idx: t.method, hash: ha });
        rules.templates.push(t);
    }
    rules.pins.sort_by_key(|p| (p.kind, p.idx));
    rules.templates.sort_by_key(|t| t.method);
    st.pins = to_u32(rules.pins.len())?;
    Ok(rules)
}

// ---- proof: two models are the same program, by name ----

/// Names straight from a dex file (for items that still lie in a source file, whose indices are that file's).
struct DexNames<'a> {
    d: &'a DexFile,
    h: Sha256,
}

impl DexNames<'_> {
    fn ty(&mut self, t: u32) -> Res<()> {
        self.h.bytes(self.d.type_desc(t)?);
        Ok(())
    }
}

impl Remap for DexNames<'_> {
    fn s(&mut self, old: u32, _: &str) -> Res<u32> {
        self.h.bytes(self.d.str(old)?);
        Ok(0)
    }
    fn t(&mut self, old: u32, _: &str) -> Res<u32> {
        self.ty(old)?;
        Ok(0)
    }
    fn f(&mut self, old: u32, _: &str) -> Res<u32> {
        let (cls, typ, name) = self.d.field(old)?;
        self.ty(cls)?;
        self.h.bytes(self.d.str(name)?);
        self.ty(typ)?;
        Ok(0)
    }
    fn me(&mut self, old: u32, _: &str) -> Res<u32> {
        let (cls, proto, name) = self.d.method(old)?;
        self.ty(cls)?;
        self.h.bytes(self.d.str(name)?);
        let (_, ret, po) = self.d.proto(proto)?;
        self.ty(ret)?;
        let params: Vec<u32> = tl_items(self.d.typelist(po)?).collect();
        self.h.n(to_u32(params.len())?);
        for t in params {
            self.ty(t)?;
        }
        Ok(0)
    }
}

/// hash of a source item by what it names
fn item_hash(m: &Model, tagged: u32, debug: bool) -> Res<Hash> {
    let (si, raw) = untag_off(tagged);
    let d = m.src_dex(si)?;
    let mut n = DexNames { d, h: Sha256::new() };
    let mut b = Buf::new();
    if debug {
        trans::debug_info(&mut n, d, raw, &mut b)?;
    } else {
        trans::annotations(&mut n, d, raw, &mut b)?;
    }
    n.h.bytes(&b.v);
    Ok(n.h.finish())
}

/// hash of a debug info item the deodexer made (its indices are those of source file 0), by what it names: the hash
/// `item_hash` gives for the same item lying in a file
fn own_debug_hash(m: &Model, own: &[u8]) -> Res<Hash> {
    let d = m.src_dex(0)?;
    let mut n = DexNames { d, h: Sha256::new() };
    let mut b = Buf::new();
    let mut c = crate::util::Cur::new(own, 0, "debug info")?;
    trans::debug_item(&mut n, &mut c, &mut b)?;
    if c.left() != 0 {
        bail_tool!("a debug info item made here does not end where it should");
    }
    n.h.bytes(&b.v);
    Ok(n.h.finish())
}

/// the static values of a class as they will be written, each by what it names
fn static_hashes(m: &Model, k: &MClass) -> Res<Vec<Hash>> {
    let mut have: Vec<Hash> = Vec::new();
    if k.static_values_off != 0 {
        let (si, raw) = untag_off(k.static_values_off);
        let d = m.src_dex(si)?;
        let mut c = d.cur(raw, "static values")?;
        let n = c.uleb()?;
        for _ in 0..n {
            let mut names = DexNames { d, h: Sha256::new() };
            let mut b = Buf::new();
            trans::enc_value(&mut names, &mut c, &mut b, 0)?;
            names.h.bytes(&b.v);
            have.push(names.h.finish());
        }
    }
    let plan = match &k.static_plan {
        Some(p) => p,
        None => return Ok(have),
    };
    let mut out = Vec::new();
    for it in plan {
        match *it {
            SvItem::Src(i) => out.push(*have.at(us(i))?),
            SvItem::Zero(tc) => {
                let mut h = Sha256::new();
                h.bytes(trans::enc_default(tc)?);
                out.push(h.finish());
            }
        }
    }
    Ok(out)
}

/// A class as comparable pieces: (what, hash), members sorted by name.
fn pieces(m: &Model, k: &MClass) -> Res<Vec<(String, Hash)>> {
    let mut v: Vec<(String, Hash)> = Vec::new();
    let mut n = Names::new(m);
    n.ty(k.cls)?;
    n.h.n(k.access);
    n.h.n(u32::from(k.sup != NO_INDEX));
    if k.sup != NO_INDEX {
        n.ty(k.sup)?;
    }
    n.h.n(to_u32(k.ifaces.len())?);
    for &t in &k.ifaces {
        n.ty(t)?;
    }
    n.h.n(u32::from(k.source != NO_INDEX));
    if k.source != NO_INDEX {
        n.st(k.source)?;
    }
    v.push(("class header".to_string(), n.h.finish()));
    v.push(("annotations".to_string(), if k.annotations_off == 0 { [0; 32] } else { item_hash(m, k.annotations_off, false)? }));
    let mut sh = Sha256::new();
    for h in static_hashes(m, k)? {
        sh.put(&h);
    }
    v.push(("static values".to_string(), sh.finish()));
    let mut members: Vec<(String, Hash)> = Vec::new();
    for (what, l) in [("static field", &k.sf), ("field", &k.ifl)] {
        for f in l {
            let (name, ty) = field_key(m, f.idx)?;
            let mut h = Sha256::new();
            h.n(f.access);
            members.push((format!("{} {}:{}", what, lossy(&name), lossy(&ty)), h.finish()));
        }
    }
    for (what, l) in [("direct method", &k.dm), ("virtual method", &k.vm)] {
        for e in l {
            let (name, sig) = method_key(m, e.idx)?;
            let code = match e.code {
                Some(ci) => Some(m.codes.at(ci)?),
                None => None,
            };
            let mut h = Sha256::new();
            h.put(&method_hash(m, e.access, code)?);
            match code {
                Some(c) if c.debug_off != 0 => h.put(&item_hash(m, c.debug_off, true)?),
                Some(MCode { debug_own: Some(own), .. }) => h.put(&own_debug_hash(m, own)?),
                _ => h.n(0),
            }
            members.push((format!("{} {}{}", what, lossy(&name), lossy(&sig)), h.finish()));
        }
    }
    members.sort();
    v.extend(members);
    Ok(v)
}

/// Proves that `r` (the reference stock with the rules applied) is the program `b` (the VM porter's result): the same
/// classes, and in each the same header, annotations, static values, fields and methods (code, handlers, debug info),
/// all by name.
pub fn same_program(r: &Model, b: &Model) -> Res<()> {
    let mut rc: Map<Vec<u8>, usize> = Map::default();
    for (i, k) in r.classes.iter().enumerate() {
        rc.insert(r.type_desc(k.cls)?.to_vec(), i);
    }
    if r.classes.len() != b.classes.len() {
        bail!("the rules give {} classes, the porter {}", r.classes.len(), b.classes.len());
    }
    for kb in &b.classes {
        let name = b.type_desc(kb.cls)?;
        let kr = match rc.get(name) {
            Some(&i) => r.classes.at(i)?,
            None => bail!("{}: the rules do not make this class", lossy(name)),
        };
        let (pr, pb) = (pieces(r, kr)?, pieces(b, kb)?);
        if pr == pb {
            continue;
        }
        for x in &pb {
            if !pr.contains(x) {
                bail!("{}: the rules do not reproduce the porter's {}", lossy(name), x.0);
            }
        }
        for x in &pr {
            if !pb.contains(x) {
                bail!("{}: the rules make a {} the porter's result has not", lossy(name), x.0);
            }
        }
        bail!("{}: the rules give the pieces in another order", lossy(name));
    }
    Ok(())
}

/// One line that says what the rule file holds.
pub fn describe(rules: &Rules, file: &[u8], st: &MkStats) -> String {
    format!(
        "nport rules pack={} app={} sha256={} bytes={} dex_bytes={} head={} ctx={} new_classes={} added_fields={} added_methods={} templates={} ours_units={} copied_units={} fixes={} pins={}",
        rules.pack,
        rules.app,
        hex(&sha256(file)),
        file.len(),
        rules.dex.len(),
        rules.head,
        rules.ctx,
        st.new_classes,
        st.added_fields,
        st.added_methods,
        st.templates,
        st.ours_units,
        st.copied_units,
        st.fixes,
        st.pins
    )
}
