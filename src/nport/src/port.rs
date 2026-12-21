//! Step 2: applies a rule file (JNP1) to a deodexed app.
//!
//! A rule file is made on the build machine from one pack and its reference stock app (see mkrules.rs): the difference
//! between the deodexed stock and what the VM porter makes of it. It holds no stock code:
//!   * a dex with our own classes, whole, and for each stock class that gets members a class of the same name that holds
//!     only the members to add;
//!   * a template for each stock method that changes: which ranges of the stock method to copy, our instructions between
//!     them, and by how much single copied units change (branch distances that grew);
//!   * pins: hashes, by name, of the stock methods that change and of the stock classes our code touches or names.
//!
//! Here every pin is checked against the app at hand first. Only when all fit is anything changed, and then the result
//! of each template is checked against the hash of the method the VM porter made. Anything that does not fit is
//! "cannot" (exit 10): the caller falls back to the VM porter. Nothing is guessed.
use crate::bail;
use crate::dexfile::{DexFile, ACC_PRIVATE, ACC_STATIC};
use crate::err::Res;
use crate::model::{tag_off, untag_off, Extra, MCatch, MClass, MCode, MEncField, MEncMethod, MTry, Model, SvItem};
use crate::opcodes::insn_width;
use crate::trans::{self, Remap};
use crate::util::{add, hex, mutf8_cmp, sha256, to_u32, us, Buf, Cur, Get, Map, Sha256, NO_INDEX};
use std::path::Path;
use std::rc::Rc;

pub const ACC_CONSTRUCTOR: u32 = 0x10000;
pub const MAGIC: &[u8; 4] = b"JNP1";
pub const VERSION: u32 = 1;
/// JNP2: shared rule-dex format (stores 32-byte dex SHA-256 instead of inline dex bytes; resolves from rules/dex/<hex16>.dex).
pub const MAGIC_V2: &[u8; 4] = b"JNP2";
pub const VERSION_V2: u32 = 2;
/// the stock class has exactly this shape: flags, superclass, interfaces, and every field and method with its flags
pub const PIN_SIG: u8 = 1;
/// the shape and the code of every method of the stock class
pub const PIN_BODY: u8 = 2;
/// the stock method is exactly this method: flags, registers, every instruction and handler, references by name
pub const PIN_METHOD: u8 = 3;
/// longest method a template may make, in code units
const MAX_UNITS: usize = 1 << 20;

pub type Hash = [u8; 32];

// ---- hashes by name ----

/// Feeds what the indices of a model name into a hash; as a `Remap` it answers 0 for every index.
pub struct Names<'a> {
    pub m: &'a Model,
    pub h: Sha256,
}

impl<'a> Names<'a> {
    pub fn new(m: &'a Model) -> Names<'a> {
        Names { m, h: Sha256::new() }
    }
    pub fn st(&mut self, s: u32) -> Res<()> {
        self.h.bytes(self.m.str_data(s)?);
        Ok(())
    }
    pub fn ty(&mut self, t: u32) -> Res<()> {
        self.h.bytes(self.m.type_desc(t)?);
        Ok(())
    }
    pub fn proto(&mut self, p: u32) -> Res<()> {
        let p = self.m.protos.at(us(p))?;
        self.ty(p.ret)?;
        self.h.n(to_u32(p.params.len())?);
        for &t in &p.params {
            self.ty(t)?;
        }
        Ok(())
    }
    pub fn field(&mut self, f: u32) -> Res<()> {
        let x = *self.m.fields.at(us(f))?;
        self.ty(x.cls)?;
        self.st(x.name)?;
        self.ty(x.typ)
    }
    pub fn method(&mut self, i: u32) -> Res<()> {
        let x = *self.m.methods.at(us(i))?;
        self.ty(x.cls)?;
        self.st(x.name)?;
        self.proto(x.proto)
    }
}

impl Remap for Names<'_> {
    fn s(&mut self, old: u32, _: &str) -> Res<u32> {
        self.h.n(1);
        self.st(old)?;
        Ok(0)
    }
    fn t(&mut self, old: u32, _: &str) -> Res<u32> {
        self.h.n(2);
        self.ty(old)?;
        Ok(0)
    }
    fn f(&mut self, old: u32, _: &str) -> Res<u32> {
        self.h.n(3);
        self.field(old)?;
        Ok(0)
    }
    fn me(&mut self, old: u32, _: &str) -> Res<u32> {
        self.h.n(4);
        self.method(old)?;
        Ok(0)
    }
}

fn method_into(n: &mut Names, access: u32, code: Option<&MCode>) -> Res<()> {
    n.h.n(access);
    let code = match code {
        Some(c) => c,
        None => {
            n.h.n(0);
            return Ok(());
        }
    };
    n.h.n(1);
    n.h.n(u32::from(code.regs));
    n.h.n(u32::from(code.ins));
    n.h.n(u32::from(code.outs));
    // the names the instructions refer to, in order; then the instructions with those indices blanked
    let mut units = code.insns.clone();
    trans::remap_units(n, &mut units, false)?;
    n.h.n(to_u32(units.len())?);
    for &u in &units {
        n.h.put(&u.to_le_bytes());
    }
    n.h.n(to_u32(code.tries.len())?);
    for t in &code.tries {
        n.h.n(t.start);
        n.h.n(t.count);
        let l = code.lists.at(t.list)?;
        n.h.n(to_u32(l.pairs.len())?);
        for &(tt, a) in &l.pairs {
            n.ty(tt)?;
            n.h.n(a);
        }
        n.h.n(l.all.unwrap_or(NO_INDEX));
    }
    Ok(())
}

/// A method by what it is: flags, registers, instructions and handlers, with every reference by name. Debug info is not
/// part of it.
pub fn method_hash(m: &Model, access: u32, code: Option<&MCode>) -> Res<Hash> {
    let mut n = Names::new(m);
    method_into(&mut n, access, code)?;
    Ok(n.h.finish())
}

fn class_into(n: &mut Names, k: &MClass, bodies: bool) -> Res<()> {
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
    for l in [&k.sf, &k.ifl] {
        n.h.n(to_u32(l.len())?);
        for f in l {
            n.field(f.idx)?;
            n.h.n(f.access);
        }
    }
    for l in [&k.dm, &k.vm] {
        n.h.n(to_u32(l.len())?);
        for e in l {
            n.method(e.idx)?;
            n.h.n(e.access);
            n.h.n(u32::from(e.code.is_some()));
            if bodies {
                let code = match e.code {
                    Some(ci) => Some(n.m.codes.at(ci)?),
                    None => None,
                };
                method_into(n, e.access, code)?;
            }
        }
    }
    Ok(())
}

/// The shape of a class: flags, superclass, interfaces, and each field and method with its flags, by name.
pub fn class_sig_hash(m: &Model, k: &MClass) -> Res<Hash> {
    let mut n = Names::new(m);
    class_into(&mut n, k, false)?;
    Ok(n.h.finish())
}

/// The shape of a class and the code of its methods.
pub fn class_body_hash(m: &Model, k: &MClass) -> Res<Hash> {
    let mut n = Names::new(m);
    class_into(&mut n, k, true)?;
    Ok(n.h.finish())
}

// ---- the rule file ----

#[derive(Clone, PartialEq, Eq, Debug)]
pub enum Seg {
    /// code units [from, from+len) of the stock method
    Copy { from: u32, len: u32 },
    /// our instructions; their pool indices are those of the rule file's dex
    Ours(Vec<u16>),
}

#[derive(Clone, PartialEq, Eq, Debug)]
pub struct TCatch {
    pub pairs: Vec<(u32, u32)>,
    pub all: Option<u32>,
}

#[derive(Clone, PartialEq, Eq, Debug)]
pub struct Template {
    /// method index in the rule file's dex: names the stock method (class, name, prototype)
    pub method: u32,
    /// the flags it gets
    pub access: u32,
    pub regs: u16,
    pub ins: u16,
    pub outs: u16,
    pub segs: Vec<Seg>,
    /// (code unit of the result, what to add to it, wrapping): branch distances of copied instructions that changed
    pub fixes: Vec<(u32, u16)>,
    /// (start, count, handler list)
    pub tries: Vec<(u32, u32, u32)>,
    /// catch types are type indices of the rule file's dex
    pub lists: Vec<TCatch>,
    /// hash of the method this must give (`method_hash`)
    pub result: Hash,
}

#[derive(Clone, PartialEq, Eq, Debug)]
pub struct Pin {
    pub kind: u8,
    /// PIN_SIG, PIN_BODY: type index; PIN_METHOD: method index (of the rule file's dex)
    pub idx: u32,
    pub hash: Hash,
}

#[derive(Clone, PartialEq, Eq, Debug, Default)]
pub struct Rules {
    pub pack: String,
    pub app: String,
    /// where the rules came from, for people
    pub note: String,
    /// what the VM porter's report said for the reference app: methods it placed by its head-insert and context-hunk
    /// rules. This tool reproduces that result, so its own report says the same numbers.
    pub head: u32,
    pub ctx: u32,
    /// our classes, and the classes that only carry members to add
    pub dex: Vec<u8>,
    /// type indices (rule dex) of the classes that only carry members for a stock class
    pub partial: Vec<u32>,
    pub pins: Vec<Pin>,
    pub templates: Vec<Template>,
}

fn rd_str(c: &mut Cur) -> Res<String> {
    let n = us(c.u4()?);
    match std::str::from_utf8(c.bytes(n)?) {
        Ok(s) => Ok(s.to_string()),
        Err(_) => bail!("rule file: a name is not UTF-8"),
    }
}

fn rd_hash(c: &mut Cur) -> Res<Hash> {
    let mut h = [0u8; 32];
    h.copy_from_slice(c.bytes(32)?); // 32 bytes were asked for
    Ok(h)
}

/// A count read from the file: each entry takes at least `min` bytes, so more entries than bytes left cannot be.
fn rd_count(c: &mut Cur, min: usize) -> Res<usize> {
    let n = us(c.u4()?);
    if n > c.left().checked_div(min).unwrap_or(0) {
        bail!("rule file: a count is larger than the file");
    }
    Ok(n)
}

fn wr_str(b: &mut Buf, s: &str) -> Res<()> {
    b.u4(to_u32(s.len())?);
    b.put(s.as_bytes());
    Ok(())
}

impl Rules {
    /// Reads a JNP1 rule file (inline dex). Everything is bounds-checked; a file that is damaged, cut or of another version is "cannot".
    pub fn parse(file: &[u8]) -> Res<Rules> {
        Self::parse_with_dex_dir(file, None)
    }

    /// Reads a JNP1 (inline dex) or JNP2 (external shared dex in `dex_dir/<sha256[:16]>.dex`) rule file.
    pub fn parse_with_dex_dir(file: &[u8], dex_dir: Option<&Path>) -> Res<Rules> {
        let mut c = Cur::new(file, 0, "rule file")?;
        let magic = c.bytes(4)?;
        let is_v2 = if magic == MAGIC {
            false
        } else if magic == MAGIC_V2 {
            true
        } else {
            bail!("not a rule file (JNP1/JNP2)");
        };
        let ver = c.u4()?;
        let want_ver = if is_v2 { VERSION_V2 } else { VERSION };
        if ver != want_ver {
            bail!("rule file version {} is not the one this tool reads ({})", ver, want_ver);
        }
        let len = us(c.u4()?);
        let sum = rd_hash(&mut c)?;
        if c.left() != len {
            bail!("rule file: the body is {} bytes, the header says {}", c.left(), len);
        }
        let body = c.bytes(len)?;
        if sha256(body) != sum {
            bail!("rule file: SHA-256 of the body does not fit");
        }
        let mut c = Cur::new(body, 0, "rule file")?;
        let mut r = Rules { pack: rd_str(&mut c)?, app: rd_str(&mut c)?, note: rd_str(&mut c)?, head: c.u4()?, ctx: c.u4()?, ..Default::default() };
        if is_v2 {
            let dex_sha = rd_hash(&mut c)?;
            let dir = match dex_dir {
                Some(d) => d,
                None => bail!("rule file JNP2 requires shared dex directory"),
            };
            let p = dir.join(format!("{}.dex", hex(&dex_sha[..8])));
            let dex_bytes = crate::run::read_file(&p)?;
            if sha256(&dex_bytes) != dex_sha {
                bail!("rule file JNP2: shared dex {} SHA-256 mismatch", p.display());
            }
            r.dex = dex_bytes;
        } else {
            let n = us(c.u4()?);
            r.dex = c.bytes(n)?.to_vec();
        }
        for _ in 0..rd_count(&mut c, 4)? {
            r.partial.push(c.u4()?);
        }
        for _ in 0..rd_count(&mut c, 37)? {
            let kind = c.u1()?;
            if !matches!(kind, PIN_SIG | PIN_BODY | PIN_METHOD) {
                bail!("rule file: unknown pin kind {}", kind);
            }
            r.pins.push(Pin { kind, idx: c.u4()?, hash: rd_hash(&mut c)? });
        }
        for _ in 0..rd_count(&mut c, 62)? {
            let mut t = Template { method: c.u4()?, access: c.u4()?, regs: c.u2()?, ins: c.u2()?, outs: c.u2()?, segs: Vec::new(), fixes: Vec::new(), tries: Vec::new(), lists: Vec::new(), result: [0; 32] };
            for _ in 0..rd_count(&mut c, 5)? {
                match c.u1()? {
                    0 => t.segs.push(Seg::Copy { from: c.u4()?, len: c.u4()? }),
                    1 => {
                        let n = rd_count(&mut c, 2)?;
                        let mut v = Vec::new();
                        for _ in 0..n {
                            v.push(c.u2()?);
                        }
                        t.segs.push(Seg::Ours(v));
                    }
                    k => bail!("rule file: unknown segment kind {}", k),
                }
            }
            for _ in 0..rd_count(&mut c, 6)? {
                t.fixes.push((c.u4()?, c.u2()?));
            }
            for _ in 0..rd_count(&mut c, 12)? {
                t.tries.push((c.u4()?, c.u4()?, c.u4()?));
            }
            for _ in 0..rd_count(&mut c, 9)? {
                let mut l = TCatch { pairs: Vec::new(), all: None };
                for _ in 0..rd_count(&mut c, 8)? {
                    l.pairs.push((c.u4()?, c.u4()?));
                }
                let has = c.u1()?;
                let a = c.u4()?;
                l.all = match has {
                    0 => None,
                    1 => Some(a),
                    _ => bail!("rule file: bad catch-all mark"),
                };
                t.lists.push(l);
            }
            t.result = rd_hash(&mut c)?;
            r.templates.push(t);
        }
        if c.left() != 0 {
            bail!("rule file: {} bytes after the end", c.left());
        }
        Ok(r)
    }

    pub fn serialize(&self) -> Res<Vec<u8>> {
        self.serialize_inner(false).map(|(v, _)| v)
    }

    /// Serializes as JNP2 (32-byte dex SHA-256 instead of inline dex bytes); returns `(jnp2_bytes, dex_sha256)`.
    pub fn serialize_v2(&self) -> Res<(Vec<u8>, Hash)> {
        self.serialize_inner(true)
    }

    fn serialize_inner(&self, v2: bool) -> Res<(Vec<u8>, Hash)> {
        let dex_sha = sha256(&self.dex);
        let mut b = Buf::new();
        wr_str(&mut b, &self.pack)?;
        wr_str(&mut b, &self.app)?;
        wr_str(&mut b, &self.note)?;
        b.u4(self.head);
        b.u4(self.ctx);
        if v2 {
            b.put(&dex_sha);
        } else {
            b.u4(to_u32(self.dex.len())?);
            b.put(&self.dex);
        }
        b.u4(to_u32(self.partial.len())?);
        for &t in &self.partial {
            b.u4(t);
        }
        b.u4(to_u32(self.pins.len())?);
        for p in &self.pins {
            b.u1(p.kind);
            b.u4(p.idx);
            b.put(&p.hash);
        }
        b.u4(to_u32(self.templates.len())?);
        for t in &self.templates {
            b.u4(t.method);
            b.u4(t.access);
            b.u2(t.regs);
            b.u2(t.ins);
            b.u2(t.outs);
            b.u4(to_u32(t.segs.len())?);
            for s in &t.segs {
                match s {
                    Seg::Copy { from, len } => {
                        b.u1(0);
                        b.u4(*from);
                        b.u4(*len);
                    }
                    Seg::Ours(v) => {
                        b.u1(1);
                        b.u4(to_u32(v.len())?);
                        for &u in v {
                            b.u2(u);
                        }
                    }
                }
            }
            b.u4(to_u32(t.fixes.len())?);
            for &(p, d) in &t.fixes {
                b.u4(p);
                b.u2(d);
            }
            b.u4(to_u32(t.tries.len())?);
            for &(s, n, l) in &t.tries {
                b.u4(s);
                b.u4(n);
                b.u4(l);
            }
            b.u4(to_u32(t.lists.len())?);
            for l in &t.lists {
                b.u4(to_u32(l.pairs.len())?);
                for &(ty, a) in &l.pairs {
                    b.u4(ty);
                    b.u4(a);
                }
                b.u1(u8::from(l.all.is_some()));
                b.u4(l.all.unwrap_or(0));
            }
            b.put(&t.result);
        }
        let mut f = Buf::new();
        if v2 {
            f.put(MAGIC_V2);
            f.u4(VERSION_V2);
        } else {
            f.put(MAGIC);
            f.u4(VERSION);
        }
        f.u4(to_u32(b.len())?);
        f.put(&sha256(&b.v));
        f.put(&b.v);
        Ok((f.v, dex_sha))
    }
}

// ---- bringing classes of another dex into a model ----

impl Model {
    /// Makes `other` a further source file of this model; answers its slot. Nothing is brought over yet.
    pub fn attach(&mut self, other: &Model) -> Res<usize> {
        let dex = match &other.src {
            Some(d) => d.clone(),
            None => crate::bail_tool!("only a model that was parsed from a file can be attached"),
        };
        if self.extra.len() >= 14 {
            crate::bail_tool!("too many source files");
        }
        self.extra.push(Extra {
            dex,
            strs: vec![NO_INDEX; other.strs.len()],
            types: vec![NO_INDEX; other.types.len()],
            protos: vec![NO_INDEX; other.protos.len()],
            fields: vec![NO_INDEX; other.fields.len()],
            methods: vec![NO_INDEX; other.methods.len()],
        });
        Ok(self.extra.len().saturating_sub(1))
    }
}

/// Brings items of `src` (a model parsed from a dex that is attached to `dst` at `slot`) into `dst`: every index is
/// looked up by name in `dst`, or added there. As a `Remap`: index of `src` -> index of `dst`.
pub struct Importer<'a> {
    pub dst: &'a mut Model,
    pub src: &'a Model,
    pub slot: usize,
    /// code item of `src` -> code item of `dst`
    codes: Map<usize, usize>,
}

impl<'a> Importer<'a> {
    pub fn new(dst: &'a mut Model, src: &'a Model, slot: usize) -> Importer<'a> {
        Importer { dst, src, slot, codes: Map::default() }
    }
    fn ex(&mut self) -> Res<&mut Extra> {
        self.dst.extra.at_mut(self.slot)
    }
    pub fn proto(&mut self, old: u32) -> Res<u32> {
        let known = self.ex()?.protos.v(us(old))?;
        if known != NO_INDEX {
            return Ok(known);
        }
        let src = self.src;
        let p = src.protos.at(us(old))?;
        let ret = src.type_desc(p.ret)?;
        let mut params: Vec<&[u8]> = Vec::with_capacity(p.params.len());
        for &t in &p.params {
            params.push(src.type_desc(t)?);
        }
        let n = self.dst.intern_proto(ret, &params)?;
        self.ex()?.protos.put_at(us(old), n)?;
        Ok(n)
    }

    /// A code item: instructions and handlers re-indexed; its debug info stays in the source file.
    pub fn code(&mut self, ci: usize) -> Res<usize> {
        if let Some(&n) = self.codes.get(&ci) {
            return Ok(n);
        }
        let src = self.src;
        let c = src.codes.at(ci)?;
        let mut insns = c.insns.clone();
        trans::remap_units(self, &mut insns, false)?;
        let mut lists = Vec::with_capacity(c.lists.len());
        for l in &c.lists {
            let mut pairs = Vec::with_capacity(l.pairs.len());
            for &(t, a) in &l.pairs {
                pairs.push((self.t(t, "catch handler")?, a));
            }
            lists.push(MCatch { src_off: l.src_off, pairs, all: l.all });
        }
        if c.debug_own.is_some() {
            // only the deodexer makes such an item, and what is brought over here was parsed from a file
            crate::bail_tool!("a code item to bring over has debug info that is not in its file");
        }
        let debug_off = if c.debug_off == 0 { 0 } else { self.item(c.debug_off, trans::debug_info)? };
        let n = self.dst.codes.len();
        self.dst.codes.push(MCode { src_off: 0, regs: c.regs, ins: c.ins, outs: c.outs, debug_off, debug_own: None, insns, tries: c.tries.clone(), lists, users: 0 });
        self.codes.insert(ci, n);
        Ok(n)
    }

    /// Brings over the indices an item of the source file names, and answers the item's offset with the file's tag.
    fn item(&mut self, off: u32, walk: fn(&mut Self, &DexFile, u32, &mut Buf) -> Res<()>) -> Res<u32> {
        let (si, raw) = untag_off(off);
        if si != 0 {
            bail!("an item to bring over is not in its own file");
        }
        let src = self.src;
        let d = match &src.src {
            Some(d) => d.clone(),
            None => crate::bail_tool!("the source model has no file"),
        };
        let mut scratch = Buf::new();
        walk(self, &d, raw, &mut scratch)?;
        tag_off(add(self.slot, 1)?, raw)
    }

    pub fn field_entry(&mut self, f: &MEncField) -> Res<MEncField> {
        Ok(MEncField { idx: self.f(f.idx, "field")?, access: f.access })
    }

    pub fn method_entry(&mut self, e: &MEncMethod) -> Res<MEncMethod> {
        let idx = self.me(e.idx, "method")?;
        let code = match e.code {
            Some(ci) => {
                let n = self.code(ci)?;
                let c = self.dst.codes.at_mut(n)?;
                c.users = c.users.saturating_add(1);
                Some(n)
            }
            None => None,
        };
        Ok(MEncMethod { idx, access: e.access, code })
    }

    /// A whole class: definition, members, code; its annotations, static values and debug info stay in the source file.
    pub fn class(&mut self, k: &MClass) -> Res<MClass> {
        if k.static_plan.is_some() {
            crate::bail_tool!("a class to bring over has a planned static values array");
        }
        let mut c = MClass {
            cls: self.t(k.cls, "class")?,
            access: k.access,
            sup: if k.sup == NO_INDEX { NO_INDEX } else { self.t(k.sup, "class")? },
            source: if k.source == NO_INDEX { NO_INDEX } else { self.s(k.source, "class")? },
            has_data: k.has_data,
            ..Default::default()
        };
        for &t in &k.ifaces {
            c.ifaces.push(self.t(t, "class")?);
        }
        if k.annotations_off != 0 {
            c.annotations_off = self.item(k.annotations_off, trans::annotations)?;
        }
        if k.static_values_off != 0 {
            c.static_values_off = self.item(k.static_values_off, trans::static_values)?;
        }
        for f in &k.sf {
            c.sf.push(self.field_entry(f)?);
        }
        for f in &k.ifl {
            c.ifl.push(self.field_entry(f)?);
        }
        for e in &k.dm {
            c.dm.push(self.method_entry(e)?);
        }
        for e in &k.vm {
            c.vm.push(self.method_entry(e)?);
        }
        Ok(c)
    }
}

impl Remap for Importer<'_> {
    fn s(&mut self, old: u32, _: &str) -> Res<u32> {
        let known = self.ex()?.strs.v(us(old))?;
        if known != NO_INDEX {
            return Ok(known);
        }
        let src = self.src;
        let n = self.dst.intern_str(src.str_data(old)?)?;
        self.ex()?.strs.put_at(us(old), n)?;
        Ok(n)
    }
    fn t(&mut self, old: u32, _: &str) -> Res<u32> {
        let known = self.ex()?.types.v(us(old))?;
        if known != NO_INDEX {
            return Ok(known);
        }
        let src = self.src;
        let n = self.dst.intern_type(src.type_desc(old)?)?;
        // the descriptor is a string of the source file too: bring that index over with it
        let s = src.types.v(us(old))?;
        let ds = self.dst.types.v(us(n))?;
        self.ex()?.strs.put_at(us(s), ds)?;
        self.ex()?.types.put_at(us(old), n)?;
        Ok(n)
    }
    fn f(&mut self, old: u32, _: &str) -> Res<u32> {
        let known = self.ex()?.fields.v(us(old))?;
        if known != NO_INDEX {
            return Ok(known);
        }
        let x = *self.src.fields.at(us(old))?;
        let (cls, name, typ) = (self.t(x.cls, "field")?, self.s(x.name, "field")?, self.t(x.typ, "field")?);
        let n = self.dst.intern_field(cls, name, typ)?;
        self.ex()?.fields.put_at(us(old), n)?;
        Ok(n)
    }
    fn me(&mut self, old: u32, _: &str) -> Res<u32> {
        let known = self.ex()?.methods.v(us(old))?;
        if known != NO_INDEX {
            return Ok(known);
        }
        let x = *self.src.methods.at(us(old))?;
        let (cls, name, proto) = (self.t(x.cls, "method")?, self.s(x.name, "method")?, self.proto(x.proto)?);
        let n = self.dst.intern_method(cls, name, proto)?;
        self.ex()?.methods.put_at(us(old), n)?;
        Ok(n)
    }
}

// ---- applying the rules ----

#[derive(Default, Debug, Clone, Copy, PartialEq, Eq)]
pub struct PortStats {
    pub pins: u32,
    pub new_classes: u32,
    pub added_fields: u32,
    pub added_methods: u32,
    pub merged: u32,
}

pub fn is_direct(access: u32) -> bool {
    access & (ACC_STATIC | ACC_PRIVATE | ACC_CONSTRUCTOR) != 0
}

/// an index as a `Remap` that changes nothing (to split an encoded array into its elements)
struct Same;
impl Remap for Same {
    fn s(&mut self, old: u32, _: &str) -> Res<u32> {
        Ok(old)
    }
    fn t(&mut self, old: u32, _: &str) -> Res<u32> {
        Ok(old)
    }
    fn f(&mut self, old: u32, _: &str) -> Res<u32> {
        Ok(old)
    }
    fn me(&mut self, old: u32, _: &str) -> Res<u32> {
        Ok(old)
    }
}

/// The static values array of a class that got static fields. `stock` is how many of `k.sf` (at the front) the class had.
///
/// The array holds one element per static field in the order of the file (name, then type), up to the last one that is
/// not zero. The stock array stays as it is when every new field sorts behind its last element; otherwise a zero goes
/// in for each new field in between. (The new fields themselves have no value: the rule file may not give them one.)
fn static_plan(m: &Model, k: &MClass, stock: usize) -> Res<Option<Vec<SvItem>>> {
    if k.static_values_off == 0 {
        return Ok(None);
    }
    let (si, raw) = untag_off(k.static_values_off);
    let d = m.src_dex(si)?;
    let have = trans::enc_array_items(&mut Same, &mut d.cur(raw, "static values")?)?;
    let last = match have.last() {
        Some(l) => l,
        None => return Ok(None),
    };
    if have.len() > stock {
        bail!("{}: more static values than static fields", String::from_utf8_lossy(m.type_desc(k.cls)?));
    }
    if trans::enc_is_default(last) {
        // an assembler would cut such an array short, and every value behind the cut would read differently
        bail!("{}: the static values end with a zero", String::from_utf8_lossy(m.type_desc(k.cls)?));
    }
    // (name, type, position in k.sf)
    let mut order: Vec<(&[u8], &[u8], usize)> = Vec::with_capacity(k.sf.len());
    for (i, f) in k.sf.iter().enumerate() {
        let x = m.fields.at(us(f.idx))?;
        order.push((m.str_data(x.name)?, m.type_desc(x.typ)?, i));
    }
    order.sort_by(|a, b| mutf8_cmp(a.0, b.0).then(mutf8_cmp(a.1, b.1)));
    let mut plan = Vec::new();
    let mut next_stock = 0usize;
    let mut zeros = false;
    for &(_, ty, i) in &order {
        if next_stock >= have.len() {
            break;
        }
        if i < stock {
            if i != next_stock {
                bail!("{}: static fields are not in the order of their names", String::from_utf8_lossy(m.type_desc(k.cls)?));
            }
            plan.push(SvItem::Src(to_u32(i)?));
            next_stock = add(next_stock, 1)?;
        } else {
            plan.push(SvItem::Zero(ty.first().copied().unwrap_or(0)));
            zeros = true;
        }
    }
    Ok(if zeros { Some(plan) } else { None })
}

fn desc(m: &Model, t: u32) -> String {
    m.type_desc(t).map(|d| String::from_utf8_lossy(d).into_owned()).unwrap_or_default()
}

fn method_name(m: &Model, mi: u32) -> String {
    let name = |m: &Model| -> Res<String> {
        let x = m.methods.at(us(mi))?;
        Ok(format!("{}->{}", String::from_utf8_lossy(m.type_desc(x.cls)?), String::from_utf8_lossy(m.str_data(x.name)?)))
    };
    name(m).unwrap_or_default()
}

/// (direct?, position) of a method in a class
fn find_method(k: &MClass, mi: u32) -> Option<(bool, usize)> {
    if let Some(p) = k.dm.iter().position(|e| e.idx == mi) {
        return Some((true, p));
    }
    k.vm.iter().position(|e| e.idx == mi).map(|p| (false, p))
}

/// A rule file ready to use: the rules and the model of their dex.
pub struct Prepared {
    pub rules: Rules,
    pub ours: Model,
}

/// Reads a JNP1 rule file and the dex inside it.
pub fn prepare(file: &[u8]) -> Res<Prepared> {
    prepare_with_dex_dir(file, None)
}

/// Reads a JNP1 or JNP2 rule file (resolving shared dex from `dex_dir` when JNP2) and parses its rule dex.
pub fn prepare_with_dex_dir(file: &[u8], dex_dir: Option<&Path>) -> Res<Prepared> {
    let rules = Rules::parse_with_dex_dir(file, dex_dir)?;
    let buf = Rc::new(rules.dex.clone());
    let n = buf.len();
    let ours = Model::parse(Rc::new(DexFile::open(buf, 0, n, "rule dex")?))?;
    Ok(Prepared { rules, ours })
}

/// class definitions of an app by type
fn class_index(m: &Model) -> Map<u32, usize> {
    let mut cls_at: Map<u32, usize> = Map::default();
    for (i, k) in m.classes.iter().enumerate() {
        cls_at.insert(k.cls, i);
    }
    cls_at
}

fn ours_desc(ours: &Model, t: u32) -> String {
    desc(ours, t)
}

/// the method of the app that a method index of the rule dex names, if the app has every name it is made of
fn look_method(m: &Model, ours: &Model, mi: u32) -> Res<Option<u32>> {
    let x = ours.methods.at(us(mi))?;
    let p = ours.protos.at(us(x.proto))?;
    let (cls, name, ret) = match (m.find_type(ours.type_desc(x.cls)?), m.find_str(ours.str_data(x.name)?), m.find_type(ours.type_desc(p.ret)?)) {
        (Some(c), Some(n), Some(r)) => (c, n, r),
        _ => return Ok(None),
    };
    let mut params = Vec::with_capacity(p.params.len());
    for &t in &p.params {
        match m.find_type(ours.type_desc(t)?) {
            Some(t) => params.push(t),
            None => return Ok(None),
        }
    }
    Ok(m.find_proto(ret, &params).and_then(|pr| m.find_method(cls, name, pr)))
}

/// Checks every pin of the rules against the app and changes nothing: Ok(number of pins) when the app is one the rules
/// were made for.
pub fn fits(m: &Model, p: &Prepared) -> Res<u32> {
    let (rules, ours) = (&p.rules, &p.ours);
    if rules.pins.is_empty() {
        // rules that fit every app say nothing about what the porter does to this one
        bail!("rule file: no pins");
    }
    let cls_at = class_index(m);
    let mut n = 0u32;
    for pin in &rules.pins {
        match pin.kind {
            PIN_SIG | PIN_BODY => {
                let k = match m.find_type(ours.type_desc(pin.idx)?).and_then(|t| cls_at.get(&t)) {
                    Some(&ci) => m.classes.at(ci)?,
                    None => bail!("{}: the app has no such class", ours_desc(ours, pin.idx)),
                };
                let h = if pin.kind == PIN_SIG { class_sig_hash(m, k)? } else { class_body_hash(m, k)? };
                if h != pin.hash {
                    bail!("{}: not the class the rules were made for", ours_desc(ours, pin.idx));
                }
            }
            _ => {
                let mi = match look_method(m, ours, pin.idx)? {
                    Some(mi) => mi,
                    None => bail!("{}: the app has no such method", method_name(ours, pin.idx)),
                };
                let e = match cls_at.get(&m.methods.at(us(mi))?.cls) {
                    Some(&ci) => {
                        let k = m.classes.at(ci)?;
                        match find_method(k, mi) {
                            Some((true, pos)) => k.dm.at(pos)?,
                            Some((false, pos)) => k.vm.at(pos)?,
                            None => bail!("{}: the app has no such method", method_name(ours, pin.idx)),
                        }
                    }
                    None => bail!("{}: the app has no such method", method_name(ours, pin.idx)),
                };
                let code = match e.code {
                    Some(ci) => Some(m.codes.at(ci)?),
                    None => None,
                };
                if method_hash(m, e.access, code)? != pin.hash {
                    bail!("{}: not the method the rules were made for", method_name(ours, pin.idx));
                }
            }
        }
        n = n.saturating_add(1);
    }
    // a method that changes must be pinned: the template copies from it by position
    for t in &rules.templates {
        if !rules.pins.iter().any(|p| p.kind == PIN_METHOD && p.idx == t.method) {
            bail!("rule file: a template without a pin on its method");
        }
    }
    // none of our classes may be there already
    for k in &ours.classes {
        if rules.partial.contains(&k.cls) {
            continue;
        }
        if m.find_type(ours.type_desc(k.cls)?).is_some_and(|t| cls_at.contains_key(&t)) {
            bail!("{}: the app already has a class of this name", ours_desc(ours, k.cls));
        }
    }
    Ok(n)
}

/// Applies the rules to a deodexed app: every pin first (`fits`), then the changes. On an error after the pins the
/// model is left half changed and must not be written.
pub fn apply(m: &mut Model, p: &Prepared) -> Res<PortStats> {
    let mut st = PortStats { pins: fits(m, p)?, ..Default::default() };
    let (rules, ours) = (&p.rules, &p.ours);
    let slot = m.attach(ours)?;
    let cls_at = class_index(m);
    let stock_classes = m.classes.len();
    let mut partial: Map<u32, ()> = Map::default();
    for &t in &rules.partial {
        if us(t) >= ours.types.len() || partial.insert(t, ()).is_some() {
            bail!("rule file: bad list of classes to extend");
        }
    }
    let mut imp = Importer::new(m, ours, slot);

    // ---- 2. templates: the stock methods that change ----
    for t in &rules.templates {
        let mi = imp.me(t.method, "template")?;
        let cls = imp.dst.methods.at(us(mi))?.cls;
        let ci = match cls_at.get(&cls) {
            Some(&ci) => ci,
            None => bail!("{}: the app has no such class", desc(imp.dst, cls)),
        };
        let (direct, pos) = match find_method(imp.dst.classes.at(ci)?, mi) {
            Some(x) => x,
            None => bail!("{}: the app has no such method", method_name(imp.dst, mi)),
        };
        let entry = {
            let k = imp.dst.classes.at(ci)?;
            *(if direct { k.dm.at(pos)? } else { k.vm.at(pos)? })
        };
        let code_i = match entry.code {
            Some(c) => c,
            None => bail!("{}: has no code to change", method_name(imp.dst, mi)),
        };
        if imp.dst.codes.at(code_i)?.users != 1 {
            bail!("{}: shares its code with another method", method_name(imp.dst, mi));
        }
        let stock = imp.dst.codes.at(code_i)?.insns.clone();
        let mut out: Vec<u16> = Vec::new();
        for s in &t.segs {
            match s {
                Seg::Copy { from, len } => out.extend_from_slice(stock.span(us(*from), us(*len))?),
                Seg::Ours(units) => {
                    let mut v = units.clone();
                    trans::remap_units(&mut imp, &mut v, false)?;
                    out.extend_from_slice(&v);
                }
            }
            if out.len() > MAX_UNITS {
                bail!("{}: the changed method is too long", method_name(imp.dst, mi));
            }
        }
        for &(p, d) in &t.fixes {
            let u = out.at_mut(us(p))?;
            *u = u.wrapping_add(d);
        }
        // every instruction whole and inside (the hash below then says it is the right method)
        let mut at = 0;
        while at < out.len() {
            at = add(at, insn_width(&out, at)?)?;
        }
        let units = to_u32(out.len())?;
        let mut lists = Vec::with_capacity(t.lists.len());
        for l in &t.lists {
            let mut pairs = Vec::with_capacity(l.pairs.len());
            for &(ty, a) in &l.pairs {
                if a >= units {
                    bail!("rule file: a catch handler outside its method");
                }
                pairs.push((imp.t(ty, "catch handler")?, a));
            }
            if l.all.is_some_and(|a| a >= units) {
                bail!("rule file: a catch handler outside its method");
            }
            lists.push(MCatch { src_off: to_u32(lists.len())?, pairs, all: l.all });
        }
        let mut tries = Vec::with_capacity(t.tries.len());
        let mut prev_end = 0u64;
        for &(start, count, list) in &t.tries {
            let end = u64::from(start).saturating_add(u64::from(count));
            if count == 0 || count > 0xffff || u64::from(start) < prev_end || end > u64::from(units) || us(list) >= lists.len() {
                bail!("rule file: a bad try range");
            }
            prev_end = end;
            tries.push(MTry { start, count, list: us(list) });
        }
        if t.ins > t.regs {
            bail!("rule file: more argument registers than registers");
        }
        {
            let c = imp.dst.codes.at_mut(code_i)?;
            c.regs = t.regs;
            c.ins = t.ins;
            c.outs = t.outs;
            c.debug_off = 0;
            c.debug_own = None;
            c.insns = out;
            c.tries = tries;
            c.lists = lists;
        }
        if method_hash(imp.dst, t.access, Some(imp.dst.codes.at(code_i)?))? != t.result {
            bail!("{}: filling the template does not give the method the rules expect", method_name(imp.dst, mi));
        }
        let new = MEncMethod { idx: mi, access: t.access, code: Some(code_i) };
        let k = imp.dst.classes.at_mut(ci)?;
        if is_direct(t.access) == direct {
            *(if direct { k.dm.at_mut(pos)? } else { k.vm.at_mut(pos)? }) = new;
        } else {
            // it changes lists (a private method made public, say): out of the one, into the other
            let (from, to) = if direct { (&mut k.dm, &mut k.vm) } else { (&mut k.vm, &mut k.dm) };
            if pos < from.len() {
                from.remove(pos);
            }
            to.push(new);
        }
        st.merged = st.merged.saturating_add(1);
    }

    // ---- 3. members for stock classes, and our own classes ----
    let mut fresh: Vec<MClass> = Vec::new();
    for k in &ours.classes {
        if !partial.contains_key(&k.cls) {
            let t = imp.t(k.cls, "class")?;
            if cls_at.contains_key(&t) {
                bail!("{}: the app already has a class of this name", desc(imp.dst, t));
            }
            let c = imp.class(k)?;
            fresh.push(c);
            st.new_classes = st.new_classes.saturating_add(1);
            continue;
        }
        let t = imp.t(k.cls, "class")?;
        let ci = match cls_at.get(&t) {
            Some(&ci) => ci,
            None => bail!("{}: the app has no such class to extend", desc(imp.dst, t)),
        };
        if k.annotations_off != 0 || k.static_values_off != 0 {
            bail!("rule file: members to add carry annotations or values");
        }
        let stock_sf = imp.dst.classes.at(ci)?.sf.len();
        for (stat, l) in [(true, &k.sf), (false, &k.ifl)] {
            for f in l {
                let e = imp.field_entry(f)?;
                let c = imp.dst.classes.at_mut(ci)?;
                if c.sf.iter().chain(c.ifl.iter()).any(|x| x.idx == e.idx) {
                    bail!("{}: already has a field the rules add", desc(imp.dst, t));
                }
                if stat {
                    c.sf.push(e);
                } else {
                    c.ifl.push(e);
                }
                c.has_data = true;
                st.added_fields = st.added_fields.saturating_add(1);
            }
        }
        for (direct, l) in [(true, &k.dm), (false, &k.vm)] {
            for e in l {
                if is_direct(e.access) != direct {
                    bail!("rule file: a method in the wrong list");
                }
                let mi = imp.me(e.idx, "method")?;
                if find_method(imp.dst.classes.at(ci)?, mi).is_some() {
                    bail!("{}: the app already has a method the rules add", method_name(imp.dst, mi));
                }
                let e = imp.method_entry(e)?;
                let c = imp.dst.classes.at_mut(ci)?;
                if direct {
                    c.dm.push(e);
                } else {
                    c.vm.push(e);
                }
                c.has_data = true;
                st.added_methods = st.added_methods.saturating_add(1);
            }
        }
        if imp.dst.classes.at(ci)?.sf.len() != stock_sf {
            let plan = static_plan(imp.dst, imp.dst.classes.at(ci)?, stock_sf)?;
            imp.dst.classes.at_mut(ci)?.static_plan = plan;
        }
    }
    // our classes go behind the stock ones, in the order of the rule dex; a class must come after its superclass and
    // interfaces when those are in the file too
    let mut waiting: Map<u32, ()> = Map::default();
    for c in &fresh {
        waiting.insert(c.cls, ());
    }
    for c in fresh {
        if std::iter::once(c.sup).chain(c.ifaces.iter().copied()).any(|t| t != c.cls && waiting.contains_key(&t)) {
            bail!("rule file: {} comes before a class it extends", desc(imp.dst, c.cls));
        }
        waiting.remove(&c.cls);
        imp.dst.classes.push(c);
    }
    if imp.dst.classes.len() < stock_classes {
        crate::bail_tool!("classes were lost");
    }
    Ok(st)
}
