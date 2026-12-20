//! Writes the model as a standalone DEX 035 file, and checks what it wrote.
//!
//! The id pools are sorted the way the format demands (strings by UTF-16 code unit, types by string, prototypes by return
//! type then parameters, fields and methods by class, name, type/prototype) and every index in the file is rewritten:
//! in the instructions, class data, catch handlers, debug info, annotations, static values and class definitions.
//!
//! Data section, in this order: type lists, string data, debug info, code, class data, static value arrays, annotation
//! items, annotation sets, annotation set reference lists, annotation directories, map. An item that several places of
//! the source point at is written once.
use crate::bail;
use crate::bail_tool;
use crate::dexfile::DexFile;
use crate::err::Res;
use crate::model::{tag_off, untag_off, MCode, Model, SvItem};
use crate::trans::{self, Dir, Remap};
use crate::opcodes::{self as op, info, insn_width, is_payload, Fmt};
use crate::util::{add, adler32, mul, mutf8_cmp, sha1, sub, to_u16, to_u32, us, Buf, Get, Map, NO_INDEX};
use std::rc::Rc;

/// index before -> index in the written file, per pool; NO_INDEX = no such entry
struct Maps {
    smap: Vec<u32>,
    tmap: Vec<u32>,
    fmap: Vec<u32>,
    mmap: Vec<u32>,
}

/// The maps of one source file, as the `Remap` of the transcoders.
struct Via<'a>(&'a Maps);

fn via(map: &[u32], old: u32, what: &str, pool: &str) -> Res<u32> {
    match map.get(us(old)) {
        Some(&n) if n != NO_INDEX => Ok(n),
        _ => bail!("{}: {} index {} out of range", what, pool, old),
    }
}

impl Remap for Via<'_> {
    fn s(&mut self, old: u32, what: &str) -> Res<u32> {
        via(&self.0.smap, old, what, "string")
    }
    fn t(&mut self, old: u32, what: &str) -> Res<u32> {
        via(&self.0.tmap, old, what, "type")
    }
    fn f(&mut self, old: u32, what: &str) -> Res<u32> {
        via(&self.0.fmap, old, what, "field")
    }
    fn me(&mut self, old: u32, what: &str) -> Res<u32> {
        via(&self.0.mmap, old, what, "method")
    }
    fn ordered(&self) -> bool {
        true
    }
}

struct W<'a> {
    /// let optimized opcodes through (only to build odex-like test inputs)
    allow_optimized: bool,
    m: &'a Model,
    /// model index -> index in the written file (also the maps of source file 0, whose indices the model kept)
    fin: Maps,
    pmap: Vec<u32>,
    /// the same for the indices of each further source file
    per: Vec<Maps>,
}

/// old -> new for a pool, given the new order (new -> old)
fn invert(order: &[u32]) -> Res<Vec<u32>> {
    let mut map = vec![0u32; order.len()];
    for (new, &old) in (0u32..).zip(order.iter()) {
        map.put_at(us(old), new)?;
    }
    Ok(map)
}

/// The new order (new -> old) of a pool whose entries have these sort keys; a key that is there twice is a tool error.
fn order_by<K: Ord>(keys: Vec<K>, what: &str) -> Res<Vec<u32>> {
    to_u32(keys.len())?;
    let mut v: Vec<(K, u32)> = keys.into_iter().zip(0u32..).collect();
    v.sort();
    for w in v.windows(2) {
        if let [a, b] = w {
            if a.0 == b.0 {
                bail_tool!("the {} pool has an entry twice", what);
            }
        }
    }
    Ok(v.into_iter().map(|(_, i)| i).collect())
}

impl<'a> W<'a> {
    fn s(&self, old: u32, what: &str) -> Res<u32> {
        via(&self.fin.smap, old, what, "string")
    }
    fn t(&self, old: u32, what: &str) -> Res<u32> {
        via(&self.fin.tmap, old, what, "type")
    }
    fn f(&self, old: u32, what: &str) -> Res<u32> {
        via(&self.fin.fmap, old, what, "field")
    }
    fn me(&self, old: u32, what: &str) -> Res<u32> {
        via(&self.fin.mmap, old, what, "method")
    }
    /// the file a tagged source offset points into, its maps, and the plain offset
    fn at(&self, tagged: u32) -> Res<(&'a DexFile, Via<'_>, usize, u32)> {
        let (si, off) = untag_off(tagged);
        Ok((self.m.src_dex(si)?, self.via_of(si)?, si, off))
    }
    fn via_of(&self, si: usize) -> Res<Via<'_>> {
        Ok(Via(match si.checked_sub(1) {
            None => &self.fin,
            Some(k) => self.per.at(k)?,
        }))
    }

    fn code(&self, code: &MCode, debug_off: u32, out: &mut Buf) -> Res<()> {
        out.u2(code.regs);
        out.u2(code.ins);
        out.u2(code.outs);
        match u16::try_from(code.tries.len()) {
            Ok(n) => out.u2(n),
            Err(_) => bail!("too many tries"),
        }
        out.u4(debug_off);
        out.u4(to_u32(code.insns.len())?);
        let ins = &code.insns;
        let mut at = 0;
        while let Some(&u) = ins.get(at) {
            let w = insn_width(ins, at)?;
            // the whole instruction or payload
            let body = ins.span(at, w)?;
            at = add(at, w)?;
            if is_payload(u) {
                for &x in body {
                    out.u2(x);
                }
                continue;
            }
            let oi = info(u);
            if oi.flags & op::ODEX != 0 && !self.allow_optimized {
                bail!("an optimized instruction ({}) cannot be written to a plain dex", oi.name);
            }
            out.u2(u);
            if oi.rf == op::Ref::None {
                for &x in body.tail(1)? {
                    out.u2(x);
                }
            } else if oi.fmt == Fmt::F31c {
                let old = u32::from(body.v(1)?) | (u32::from(body.v(2)?) << 16);
                out.u4(self.s(old, "const-string/jumbo")?); // low unit first
            } else {
                let old = u32::from(body.v(1)?);
                let n = match oi.rf {
                    op::Ref::Str => self.s(old, oi.name)?,
                    op::Ref::Type => self.t(old, oi.name)?,
                    op::Ref::Field => self.f(old, oi.name)?,
                    _ => self.me(old, oi.name)?,
                };
                match u16::try_from(n) {
                    Ok(n) => out.u2(n),
                    Err(_) => bail!("{}: index {} does not fit the instruction after the ids were added", oi.name, n),
                }
                for &x in body.tail(2)? {
                    out.u2(x);
                }
            }
        }
        if !code.tries.is_empty() {
            out.align4();
            let mut h = Buf::new();
            h.uleb(to_u32(code.lists.len())?);
            let mut loff = Vec::with_capacity(code.lists.len());
            for l in &code.lists {
                loff.push(h.len());
                let n = match i32::try_from(l.pairs.len()) {
                    Ok(n) => n,
                    Err(_) => bail!("too many catch handlers"),
                };
                h.sleb(if l.all.is_some() { n.saturating_neg() } else { n });
                for &(t, a) in &l.pairs {
                    h.uleb(self.t(t, "catch handler")?);
                    h.uleb(a);
                }
                if let Some(a) = l.all {
                    h.uleb(a);
                }
            }
            for t in &code.tries {
                out.u4(t.start);
                out.u2(to_u16(t.count)?);
                match u16::try_from(loff.v(t.list)?) {
                    Ok(o) => out.u2(o),
                    Err(_) => bail!("catch handlers too large"),
                }
            }
            out.put(&h.v);
        }
        Ok(())
    }
}

#[derive(Default)]
struct Uniq {
    order: Vec<u32>,
    at: Map<u32, u32>,
}

impl Uniq {
    /// notes a source offset; true when it is new
    fn add(&mut self, off: u32) -> bool {
        if self.at.contains_key(&off) {
            return false;
        }
        self.at.insert(off, 0);
        self.order.push(off);
        true
    }
    fn get(&self, off: u32) -> Res<u32> {
        match self.at.get(&off) {
            Some(&n) => Ok(n),
            None => bail_tool!("an item was not written"),
        }
    }
}

/// Serializes the model. Errors of the input are "cannot" (10); a model that cannot be right is a tool error (1).
pub fn write(m: &Model) -> Res<Vec<u8>> {
    write_opt(m, false)
}

/// As `write`, but lets optimized opcodes through: the dex of an odex file. Only the tests use it, to build inputs.
pub fn write_optimized(m: &Model) -> Res<Vec<u8>> {
    write_opt(m, true)
}

fn write_opt(m: &Model, allow_optimized: bool) -> Res<Vec<u8>> {
    // ---- sort the pools ----
    to_u32(m.strs.len())?;
    let mut so: Vec<u32> = (0u32..).zip(m.strs.iter()).map(|(i, _)| i).collect();
    let sdata = |i: u32| m.strs.get(us(i)).map_or(&[][..], |s| s.data.as_slice());
    so.sort_by(|&a, &b| mutf8_cmp(sdata(a), sdata(b)));
    for w in so.windows(2) {
        if let [a, b] = *w {
            if sdata(a) == sdata(b) {
                bail_tool!("the string pool has a string twice");
            }
        }
    }
    let smap = invert(&so)?;
    let mut keys = Vec::with_capacity(m.types.len());
    for &s in &m.types {
        keys.push(smap.v(us(s))?);
    }
    let to = order_by(keys, "type")?;
    let tmap = invert(&to)?;
    if m.types.len() > 65536 {
        bail!("too many types");
    }
    let mut keys = Vec::with_capacity(m.protos.len());
    for pr in &m.protos {
        let mut params = Vec::with_capacity(pr.params.len());
        for &t in &pr.params {
            params.push(tmap.v(us(t))?);
        }
        keys.push((tmap.v(us(pr.ret))?, params));
    }
    let po = order_by(keys, "prototype")?;
    let pmap = invert(&po)?;
    if m.protos.len() > 65536 {
        bail!("too many prototypes");
    }
    let mut keys = Vec::with_capacity(m.fields.len());
    for x in &m.fields {
        keys.push((tmap.v(us(x.cls))?, smap.v(us(x.name))?, tmap.v(us(x.typ))?));
    }
    let fo = order_by(keys, "field")?;
    let fmap = invert(&fo)?;
    let mut keys = Vec::with_capacity(m.methods.len());
    for y in &m.methods {
        keys.push((tmap.v(us(y.cls))?, smap.v(us(y.name))?, pmap.v(us(y.proto))?));
    }
    let mo = order_by(keys, "method")?;
    let mmap = invert(&mo)?;
    let fin = Maps { smap, tmap, fmap, mmap };
    // a further source file: its index -> model index (as far as it was brought over) -> index in the written file
    let through = |first: &[u32], then: &[u32]| -> Vec<u32> { first.iter().map(|&i| then.get(us(i)).copied().unwrap_or(NO_INDEX)).collect() };
    let per: Vec<Maps> = m
        .extra
        .iter()
        .map(|e| Maps { smap: through(&e.strs, &fin.smap), tmap: through(&e.types, &fin.tmap), fmap: through(&e.fields, &fin.fmap), mmap: through(&e.methods, &fin.mmap) })
        .collect();
    let w = W { allow_optimized, m, fin, pmap, per };

    let (ns, nt, np, nf, nm, nc) = (m.strs.len(), m.types.len(), m.protos.len(), m.fields.len(), m.methods.len(), m.classes.len());
    let str_ids = 0x70usize;
    let type_ids = add(str_ids, mul(4, ns)?)?;
    let proto_ids = add(type_ids, mul(4, nt)?)?;
    let field_ids = add(proto_ids, mul(12, np)?)?;
    let method_ids = add(field_ids, mul(8, nf)?)?;
    let class_defs = add(method_ids, mul(8, nm)?)?;
    let data_off = add(class_defs, mul(32, nc)?)?;
    let mut out = Buf::new();
    out.v.resize(data_off, 0);
    // (type code, count, offset) of the data items, in the order written
    let mut map: Vec<(u16, u32, u32)> = Vec::new();

    // ---- type lists ---- (the id tables end on a 4-byte boundary, so the first list starts here)
    let mut tl_at: Map<Vec<u32>, u32> = Map::default();
    let mut tl_n = 0u32;
    let tl_first = out.off()?;
    let mut type_list = |out: &mut Buf, olds: &[u32]| -> Res<u32> {
        if olds.is_empty() {
            return Ok(0);
        }
        let mut news = Vec::with_capacity(olds.len());
        for &t in olds {
            news.push(to_u16(w.t(t, "type list")?)?);
        }
        let key: Vec<u32> = news.iter().map(|&t| u32::from(t)).collect();
        if let Some(&o) = tl_at.get(&key) {
            return Ok(o);
        }
        out.align4();
        let o = out.off()?;
        out.u4(to_u32(news.len())?);
        for &t in &news {
            out.u2(t);
        }
        tl_at.insert(key, o);
        tl_n = add(tl_n, 1)?;
        Ok(o)
    };
    let mut proto_tl = Vec::with_capacity(np);
    for &old in &po {
        proto_tl.push(type_list(&mut out, &m.protos.at(us(old))?.params)?);
    }
    let mut class_tl = Vec::with_capacity(nc);
    for c in &m.classes {
        class_tl.push(type_list(&mut out, &c.ifaces)?);
    }
    if tl_n != 0 {
        map.push((0x1001, tl_n, tl_first));
    }

    // ---- string data ----
    let mut str_off = Vec::with_capacity(ns);
    if ns != 0 {
        map.push((0x2002, to_u32(ns)?, out.off()?));
    }
    for &old in &so {
        let s = m.strs.at(us(old))?;
        str_off.push(out.off()?);
        out.uleb(s.utf16);
        out.put(&s.data);
        out.u1(0);
    }

    // ---- the code items in the order a reader of the written file meets them: classes in order, direct then virtual
    // methods, each list by its new index. (A model as parsed holds them in this order already; members that were
    // added lie at the end of their lists until here.) An item no method points at is not written.
    let mut code_order: Vec<usize> = Vec::new();
    let mut code_seen = vec![false; m.codes.len()];
    for c in &m.classes {
        for l in [&c.dm, &c.vm] {
            let mut v: Vec<(u32, usize)> = Vec::with_capacity(l.len());
            for e in l.iter() {
                if let Some(ci) = e.code {
                    v.push((w.me(e.idx, "class data")?, ci));
                }
            }
            v.sort_unstable();
            for (_, ci) in v {
                let seen = code_seen.at_mut(ci)?;
                if !*seen {
                    *seen = true;
                    code_order.push(ci);
                }
            }
        }
    }

    // ---- debug info: one item per method that has one, in the order of the code items; an item of a source file that
    // several methods point at is written once, where the first of them stands. An item made here (`debug_own`)
    // belongs to its method alone and holds indices of source file 0. ----
    let mut dbg = Uniq::default();
    let mut dbg_own = vec![0u32; m.codes.len()];
    let mut ndbg = 0u32;
    let dbg_first = out.off()?;
    for &ci in &code_order {
        let c = m.codes.at(ci)?;
        if let Some(own) = &c.debug_own {
            if c.debug_off != 0 {
                bail_tool!("a method has two debug info items");
            }
            dbg_own.put_at(ci, out.off()?)?;
            let mut cur = crate::util::Cur::new(own, 0, "debug info")?;
            let mut r = w.via_of(0)?;
            trans::debug_item(&mut r, &mut cur, &mut out)?;
            if cur.left() != 0 {
                bail_tool!("a debug info item made here does not end where it should");
            }
            ndbg = add(ndbg, 1)?;
        } else if c.debug_off != 0 && dbg.add(c.debug_off) {
            let at = out.off()?;
            let (d, mut r, _, raw) = w.at(c.debug_off)?;
            trans::debug_info(&mut r, d, raw, &mut out)?;
            dbg.at.insert(c.debug_off, at);
            ndbg = add(ndbg, 1)?;
        }
    }
    if ndbg != 0 {
        map.push((0x2003, ndbg, dbg_first));
    }

    // ---- code ----
    let mut code_off = vec![0u32; m.codes.len()];
    if !code_order.is_empty() {
        out.align4();
        map.push((0x2001, to_u32(code_order.len())?, out.off()?));
    }
    for &ci in &code_order {
        let c = m.codes.at(ci)?;
        out.align4();
        code_off.put_at(ci, out.off()?)?;
        let d = if c.debug_own.is_some() {
            dbg_own.v(ci)?
        } else if c.debug_off != 0 {
            dbg.get(c.debug_off)?
        } else {
            0
        };
        w.code(c, d, &mut out)?;
    }

    // ---- class data ----
    let mut cdata_off = Vec::with_capacity(nc);
    let ncd = m.classes.iter().filter(|c| c.has_data).count();
    if ncd != 0 {
        map.push((0x2000, to_u32(ncd)?, out.off()?));
    }
    for c in &m.classes {
        if !c.has_data {
            if !(c.sf.is_empty() && c.ifl.is_empty() && c.dm.is_empty() && c.vm.is_empty()) {
                bail_tool!("a class has members but no class data");
            }
            cdata_off.push(0);
            continue;
        }
        cdata_off.push(out.off()?);
        out.uleb(to_u32(c.sf.len())?);
        out.uleb(to_u32(c.ifl.len())?);
        out.uleb(to_u32(c.dm.len())?);
        out.uleb(to_u32(c.vm.len())?);
        // members go out in the order of their new index, whatever order the model holds them in
        for l in [&c.sf, &c.ifl] {
            let mut v: Vec<(u32, u32)> = Vec::with_capacity(l.len());
            for f in l.iter() {
                v.push((w.f(f.idx, "class data")?, f.access));
            }
            v.sort_unstable();
            let mut prev = 0u32;
            for (k, &(n, access)) in v.iter().enumerate() {
                if k != 0 && n == prev {
                    bail_tool!("a class lists a field twice");
                }
                out.uleb(sub(n, prev)?);
                out.uleb(access);
                prev = n;
            }
        }
        for l in [&c.dm, &c.vm] {
            let mut v: Vec<(u32, u32, u32)> = Vec::with_capacity(l.len());
            for e in l.iter() {
                let co = match e.code {
                    Some(ci) => code_off.v(ci)?,
                    None => 0,
                };
                v.push((w.me(e.idx, "class data")?, e.access, co));
            }
            v.sort_unstable();
            let mut prev = 0u32;
            for (k, &(n, access, co)) in v.iter().enumerate() {
                if k != 0 && n == prev {
                    bail_tool!("a class lists a method twice");
                }
                out.uleb(sub(n, prev)?);
                out.uleb(access);
                out.uleb(co);
                prev = n;
            }
        }
    }

    // ---- static values ---- (in the order of the classes; an array several classes of the source share is written once)
    let mut sv: Map<u32, u32> = Map::default();
    // the array of a class whose array is put together from the elements of the source array and zeros (a class that
    // got static fields)
    let mut sv_planned: Map<usize, u32> = Map::default();
    let sv_first = out.off()?;
    let mut sv_n = 0u32;
    for (ci, c) in m.classes.iter().enumerate() {
        let plan = match &c.static_plan {
            Some(p) => p,
            None => {
                if c.static_values_off != 0 && !sv.contains_key(&c.static_values_off) {
                    let at = out.off()?;
                    let (d, mut r, _, raw) = w.at(c.static_values_off)?;
                    trans::static_values(&mut r, d, raw, &mut out)?;
                    sv.insert(c.static_values_off, at);
                    sv_n = add(sv_n, 1)?;
                }
                continue;
            }
        };
        let have = if c.static_values_off == 0 {
            Vec::new()
        } else {
            let (d, mut r, _, raw) = w.at(c.static_values_off)?;
            trans::enc_array_items(&mut r, &mut d.cur(raw, "static values")?)?
        };
        sv_planned.insert(ci, out.off()?);
        sv_n = add(sv_n, 1)?;
        out.uleb(to_u32(plan.len())?);
        for it in plan {
            match *it {
                SvItem::Src(k) => out.put(have.at(us(k))?),
                SvItem::Zero(tc) => out.put(trans::enc_default(tc)?),
            }
        }
    }
    if sv_n != 0 {
        map.push((0x2005, sv_n, sv_first));
    }

    // ---- annotations: read the directories, then write items, sets, reference lists, directories ----
    // dir_data, set_data and ref_data hold one entry per offset in dirs.order, sets.order and refs.order
    let mut dirs = Uniq::default();
    let mut dir_data: Vec<Dir> = Vec::new();
    // the source file of each directory (its member indices are that file's)
    let mut dir_src: Vec<usize> = Vec::new();
    let mut sets = Uniq::default();
    let mut set_data: Vec<Vec<u32>> = Vec::new();
    let mut refs = Uniq::default();
    let mut ref_data: Vec<Vec<u32>> = Vec::new();
    let mut items = Uniq::default();
    for c in &m.classes {
        if c.annotations_off == 0 || !dirs.add(c.annotations_off) {
            continue;
        }
        // offsets read from a source file are that file's: they are kept with its tag
        let (d, _, si, raw) = w.at(c.annotations_off)?;
        let mut dir = trans::read_dir(d, raw)?;
        dir.class_set = tag_off(si, dir.class_set)?;
        for x in dir.fields.iter_mut().chain(dir.methods.iter_mut()).chain(dir.params.iter_mut()) {
            x.1 = tag_off(si, x.1)?;
        }
        let mut need_sets: Vec<u32> = Vec::new();
        if dir.class_set != 0 {
            need_sets.push(dir.class_set);
        }
        need_sets.extend(dir.fields.iter().map(|x| x.1));
        need_sets.extend(dir.methods.iter().map(|x| x.1));
        for &(_, ro) in &dir.params {
            if refs.add(ro) {
                let mut l = trans::read_offs(d, untag_off(ro).1, "annotation set reference list")?;
                for so in l.iter_mut() {
                    *so = tag_off(si, *so)?;
                    if *so != 0 {
                        need_sets.push(*so);
                    }
                }
                ref_data.push(l);
            }
        }
        for so in need_sets {
            if sets.add(so) {
                let mut l = trans::read_offs(d, untag_off(so).1, "annotation set")?;
                for io in l.iter_mut() {
                    // an item at offset 0 cannot be; the tag keeps 0 as 0 and the item reader then refuses it
                    *io = tag_off(si, *io)?;
                    items.add(*io);
                }
                set_data.push(l);
            }
        }
        dir_src.push(si);
        dir_data.push(dir);
    }
    if !items.order.is_empty() {
        map.push((0x2004, to_u32(items.order.len())?, out.off()?));
    }
    for off in items.order.clone() {
        let at = out.off()?;
        let (d, mut r, _, raw) = w.at(off)?;
        trans::annotation_item(&mut r, d, raw, &mut out)?;
        items.at.insert(off, at);
    }
    if !sets.order.is_empty() {
        out.align4();
        map.push((0x1003, to_u32(sets.order.len())?, out.off()?));
    }
    for (off, l) in sets.order.clone().into_iter().zip(&set_data) {
        out.align4();
        let at = out.off()?;
        out.u4(to_u32(l.len())?);
        for &io in l {
            out.u4(items.get(io)?);
        }
        sets.at.insert(off, at);
    }
    if !refs.order.is_empty() {
        out.align4();
        map.push((0x1002, to_u32(refs.order.len())?, out.off()?));
    }
    for (off, l) in refs.order.clone().into_iter().zip(&ref_data) {
        out.align4();
        let at = out.off()?;
        out.u4(to_u32(l.len())?);
        for &so in l {
            out.u4(if so == 0 { 0 } else { sets.get(so)? });
        }
        refs.at.insert(off, at);
    }
    if !dirs.order.is_empty() {
        out.align4();
        map.push((0x2006, to_u32(dirs.order.len())?, out.off()?));
    }
    for ((off, d), &si) in dirs.order.clone().into_iter().zip(&dir_data).zip(&dir_src) {
        out.align4();
        let at = out.off()?;
        let mut r = w.via_of(si)?;
        out.u4(if d.class_set == 0 { 0 } else { sets.get(d.class_set)? });
        out.u4(to_u32(d.fields.len())?);
        out.u4(to_u32(d.methods.len())?);
        out.u4(to_u32(d.params.len())?);
        let mut prev: Option<u32> = None;
        for &(fi, so) in &d.fields {
            let n = r.f(fi, "annotations")?;
            if prev.is_some_and(|p| p >= n) {
                bail!("field annotations not in order");
            }
            prev = Some(n);
            out.u4(n);
            out.u4(sets.get(so)?);
        }
        prev = None;
        for &(mi, so) in &d.methods {
            let n = r.me(mi, "annotations")?;
            if prev.is_some_and(|p| p >= n) {
                bail!("method annotations not in order");
            }
            prev = Some(n);
            out.u4(n);
            out.u4(sets.get(so)?);
        }
        prev = None;
        for &(mi, ro) in &d.params {
            let n = r.me(mi, "annotations")?;
            if prev.is_some_and(|p| p >= n) {
                bail!("parameter annotations not in order");
            }
            prev = Some(n);
            out.u4(n);
            out.u4(refs.get(ro)?);
        }
        dirs.at.insert(off, at);
    }

    // ---- map ----
    out.align4();
    let map_off = out.off()?;
    let mut entries: Vec<(u16, u32, u32)> = vec![(0x0000, 1, 0)];
    let tables = [
        (0x0001u16, 56usize, ns, str_ids),
        (0x0002, 64, nt, type_ids),
        (0x0003, 72, np, proto_ids),
        (0x0004, 80, nf, field_ids),
        (0x0005, 88, nm, method_ids),
        (0x0006, 96, nc, class_defs),
    ];
    for (code, _, n, off) in tables {
        if n != 0 {
            entries.push((code, to_u32(n)?, to_u32(off)?));
        }
    }
    entries.extend(map.iter().copied());
    entries.push((0x1000, 1, map_off));
    out.u4(to_u32(entries.len())?);
    for &(code, n, off) in &entries {
        out.u2(code);
        out.u2(0);
        out.u4(n);
        out.u4(off);
    }
    if out.len() > 0x7fff_ffff {
        bail!("the output is too large");
    }
    let total = out.len();

    // ---- id tables ----
    let b = &mut out;
    for (new, &o) in str_off.iter().enumerate() {
        b.set4(add(str_ids, mul(4, new)?)?, o)?;
    }
    for (new, &old) in to.iter().enumerate() {
        b.set4(add(type_ids, mul(4, new)?)?, w.s(m.types.v(us(old))?, "type")?)?;
    }
    for ((new, &old), &tl) in po.iter().enumerate().zip(&proto_tl) {
        let p = m.protos.at(us(old))?;
        let at = add(proto_ids, mul(12, new)?)?;
        b.set4(at, w.s(p.shorty, "prototype")?)?;
        b.set4(add(at, 4)?, w.t(p.ret, "prototype")?)?;
        b.set4(add(at, 8)?, tl)?;
    }
    for (new, &old) in fo.iter().enumerate() {
        let f = m.fields.at(us(old))?;
        let at = add(field_ids, mul(8, new)?)?;
        // class_idx and type_idx are 16 bits each (there are at most 65536 types)
        b.set4(at, w.t(f.cls, "field")? | (w.t(f.typ, "field")? << 16))?;
        b.set4(add(at, 4)?, w.s(f.name, "field")?)?;
    }
    for (new, &old) in mo.iter().enumerate() {
        let f = m.methods.at(us(old))?;
        let at = add(method_ids, mul(8, new)?)?;
        let p = match w.pmap.get(us(f.proto)) {
            Some(&p) => p,
            None => bail_tool!("method prototype out of range"),
        };
        b.set4(at, w.t(f.cls, "method")? | (p << 16))?;
        b.set4(add(at, 4)?, w.s(f.name, "method")?)?;
    }
    for (i, ((c, &tl), &cd)) in m.classes.iter().zip(&class_tl).zip(&cdata_off).enumerate() {
        let at = add(class_defs, mul(32, i)?)?;
        b.set4(at, w.t(c.cls, "class")?)?;
        b.set4(add(at, 4)?, c.access)?;
        b.set4(add(at, 8)?, if c.sup == NO_INDEX { NO_INDEX } else { w.t(c.sup, "class")? })?;
        b.set4(add(at, 12)?, tl)?;
        b.set4(add(at, 16)?, if c.source == NO_INDEX { NO_INDEX } else { w.s(c.source, "class")? })?;
        b.set4(add(at, 20)?, if c.annotations_off == 0 { 0 } else { dirs.get(c.annotations_off)? })?;
        b.set4(add(at, 24)?, cd)?;
        let svo = match sv_planned.get(&i) {
            Some(&o) => o,
            None if c.static_values_off == 0 => 0,
            None => match sv.get(&c.static_values_off) {
                Some(&o) => o,
                None => bail_tool!("an item was not written"),
            },
        };
        b.set4(add(at, 28)?, svo)?;
    }

    // ---- header ----
    b.set_bytes(0, crate::dexfile::DEX_MAGIC)?;
    b.set4(32, to_u32(total)?)?;
    b.set4(36, 0x70)?;
    b.set4(40, 0x1234_5678)?;
    b.set4(52, map_off)?;
    for (_, at, n, off) in tables {
        b.set4(at, to_u32(n)?)?;
        b.set4(add(at, 4)?, if n == 0 { 0 } else { to_u32(off)? })?;
    }
    b.set4(104, to_u32(sub(total, data_off)?)?)?;
    b.set4(108, to_u32(data_off)?)?;
    let sig = sha1(b.v.tail(32)?);
    b.set_bytes(12, &sig)?;
    let sum = adler32(b.v.tail(12)?);
    b.set4(8, sum)?;
    Ok(out.v)
}

// ---- self-check ----

struct Hash(u64, u64);
impl Hash {
    fn put(&mut self, b: &[u8]) {
        for &x in b {
            self.0 = (self.0 ^ u64::from(x)).wrapping_mul(0x0000_0100_0000_01b3);
            self.1 = (self.1.rotate_left(5) ^ u64::from(x)).wrapping_mul(0x9e37_79b9_7f4a_7c15);
        }
        // a separator, so that ("ab","c") and ("a","bc") differ
        self.0 = (self.0 ^ 0xff).wrapping_mul(0x0000_0100_0000_01b3);
        self.1 = (self.1.rotate_left(5) ^ 0xff).wrapping_mul(0x9e37_79b9_7f4a_7c15);
    }
    fn n(&mut self, v: u32) {
        self.put(&v.to_le_bytes());
    }
    fn len(&mut self, v: usize) -> Res<()> {
        self.n(to_u32(v)?);
        Ok(())
    }
}

/// A digest of what the model means, with every index replaced by what it names: classes, members, code, handlers.
/// Two models with the same digest describe the same program, whatever their index numbering.
pub fn digest(m: &Model) -> Res<(u64, u64)> {
    let mut h = Hash(0xcbf2_9ce4_8422_2325, 0x1234_5678_9abc_def1);
    let ty = |h: &mut Hash, t: u32| -> Res<()> {
        h.put(m.type_desc(t)?);
        Ok(())
    };
    let st = |h: &mut Hash, s: u32| -> Res<()> {
        h.put(m.str_data(s)?);
        Ok(())
    };
    let field = |h: &mut Hash, f: u32| -> Res<()> {
        let x = m.fields.at(us(f))?;
        ty(h, x.cls)?;
        st(h, x.name)?;
        ty(h, x.typ)
    };
    let method = |h: &mut Hash, i: u32| -> Res<()> {
        let x = m.methods.at(us(i))?;
        ty(h, x.cls)?;
        st(h, x.name)?;
        let p = m.protos.at(us(x.proto))?;
        st(h, p.shorty)?;
        ty(h, p.ret)?;
        h.len(p.params.len())?;
        for &t in &p.params {
            ty(h, t)?;
        }
        Ok(())
    };
    let method_body = |h: &mut Hash, e: &crate::model::MEncMethod| -> Res<()> {
        method(h, e.idx)?;
        h.n(e.access);
        let code = match e.code {
            Some(ci) => m.codes.at(ci)?,
            None => {
                h.n(0);
                return Ok(());
            }
        };
        h.n(1);
        h.n(u32::from(code.regs));
        h.n(u32::from(code.ins));
        h.n(u32::from(code.outs));
        h.n(u32::from(code.has_debug()));
        let ins = &code.insns;
        let mut at = 0;
        while let Some(&u) = ins.get(at) {
            let wd = insn_width(ins, at)?;
            let body = ins.span(at, wd)?;
            at = add(at, wd)?;
            let oi = info(u);
            if is_payload(u) || oi.rf == op::Ref::None {
                for &x in body {
                    h.n(u32::from(x));
                }
                continue;
            }
            h.n(u32::from(u));
            let (idx, rest) = if oi.fmt == Fmt::F31c {
                (u32::from(body.v(1)?) | (u32::from(body.v(2)?) << 16), body.tail(3)?)
            } else {
                (u32::from(body.v(1)?), body.tail(2)?)
            };
            match oi.rf {
                op::Ref::Str => st(h, idx)?,
                op::Ref::Type => ty(h, idx)?,
                op::Ref::Field => field(h, idx)?,
                _ => method(h, idx)?,
            }
            for &x in rest {
                h.n(u32::from(x));
            }
        }
        h.len(code.tries.len())?;
        for t in &code.tries {
            h.n(t.start);
            h.n(t.count);
            let l = code.lists.at(t.list)?;
            h.len(l.pairs.len())?;
            for &(tt, a) in &l.pairs {
                ty(h, tt)?;
                h.n(a);
            }
            h.n(l.all.unwrap_or(NO_INDEX));
        }
        Ok(())
    };
    h.len(m.classes.len())?;
    for c in &m.classes {
        ty(&mut h, c.cls)?;
        h.n(c.access);
        if c.sup != NO_INDEX {
            ty(&mut h, c.sup)?;
        }
        h.n(u32::from(c.sup == NO_INDEX));
        if c.source != NO_INDEX {
            st(&mut h, c.source)?;
        }
        h.len(c.ifaces.len())?;
        for &t in &c.ifaces {
            ty(&mut h, t)?;
        }
        h.n(u32::from(c.annotations_off != 0));
        h.n(u32::from(c.static_values_off != 0 || c.static_plan.is_some()));
        // members count in the order of their names, whatever order the model holds them in (the writer sorts them):
        // each member is hashed on its own, and the hashes go in sorted
        for l in [&c.sf, &c.ifl] {
            h.len(l.len())?;
            let mut parts: Vec<(u64, u64)> = Vec::with_capacity(l.len());
            for f in l {
                let mut h = Hash(0xcbf2_9ce4_8422_2325, 0x1234_5678_9abc_def1);
                field(&mut h, f.idx)?;
                h.n(f.access);
                parts.push((h.0, h.1));
            }
            parts.sort_unstable();
            for (x, y) in parts {
                h.put(&x.to_le_bytes());
                h.put(&y.to_le_bytes());
            }
        }
        for l in [&c.dm, &c.vm] {
            h.len(l.len())?;
            let mut parts: Vec<(u64, u64)> = Vec::with_capacity(l.len());
            for e in l {
                let mut h = Hash(0xcbf2_9ce4_8422_2325, 0x1234_5678_9abc_def1);
                method_body(&mut h, e)?;
                parts.push((h.0, h.1));
            }
            parts.sort_unstable();
            for (x, y) in parts {
                h.put(&x.to_le_bytes());
                h.put(&y.to_le_bytes());
            }
        }
    }
    Ok((h.0, h.1))
}

/// Writes the model and proves the result: it parses as a strict dex, means the same as the model, and writing what was
/// parsed back gives the same bytes. Any failure here is a tool error (exit 1): the output must not be used.
pub fn write_checked(m: &Model) -> Res<Vec<u8>> {
    let bytes = write(m)?;
    let tool = |what: &str, e: crate::err::Error| crate::err::Error::tool(format!("self-check: {}: {}", what, e.msg));
    // the model was written, so every index in it is in range: a failure to digest it is the tool's own
    let want = digest(m).map_err(|e| tool("digest", e))?;
    let buf = Rc::new(bytes);
    let d = DexFile::open(buf.clone(), 0, buf.len(), "output").map_err(|e| tool("the output does not open", e))?;
    let back = Model::parse(Rc::new(d)).map_err(|e| tool("the output does not parse", e))?;
    if digest(&back).map_err(|e| tool("digest", e))? != want {
        bail_tool!("self-check: the output does not mean what the model means");
    }
    let again = write(&back).map_err(|e| tool("the output cannot be written again", e))?;
    if again != *buf {
        bail_tool!("self-check: writing the output again gives other bytes");
    }
    drop(back);
    match Rc::try_unwrap(buf) {
        Ok(v) => Ok(v),
        Err(rc) => Ok((*rc).clone()),
    }
}
