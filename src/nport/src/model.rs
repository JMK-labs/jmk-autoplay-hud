use crate::bail;
use crate::dexfile::{tl_items, DexFile, CLASS_ISOPTIMIZED, CLASS_ISPREVERIFIED};
use crate::err::Res;
use crate::opcodes::insn_width;
use crate::util::{add, mul, mutf8_cmp, mutf8_units, rd2, rd4, sub, to_u32, us, valid_desc, Cur, Get, Map, NO_INDEX};
use std::cmp::Ordering;
use std::rc::Rc;

pub struct MStr {

    pub data: Vec<u8>,

    pub utf16: u32,
}

#[derive(Clone, PartialEq, Eq, Hash)]
pub struct MProto {

    pub shorty: u32,

    pub ret: u32,

    pub params: Vec<u32>,
}

#[derive(Clone, Copy, PartialEq, Eq, Hash)]
pub struct MField {
    pub cls: u32,
    pub typ: u32,
    pub name: u32,
}

#[derive(Clone, Copy, PartialEq, Eq, Hash)]
pub struct MMethod {
    pub cls: u32,
    pub proto: u32,
    pub name: u32,
}

#[derive(Clone)]
pub struct MTry {

    pub start: u32,
    pub count: u32,

    pub list: usize,
}

#[derive(Clone)]
pub struct MCatch {

    pub src_off: u32,

    pub pairs: Vec<(u32, u32)>,
    pub all: Option<u32>,
}

pub struct MCode {

    pub src_off: u32,
    pub regs: u16,
    pub ins: u16,
    pub outs: u16,

    pub debug_off: u32,

    pub debug_own: Option<Vec<u8>>,

    pub insns: Vec<u16>,
    pub tries: Vec<MTry>,
    pub lists: Vec<MCatch>,

    pub users: u32,
}

impl MCode {

    pub fn has_debug(&self) -> bool {
        self.debug_off != 0 || self.debug_own.is_some()
    }
}

#[derive(Clone, Copy)]
pub struct MEncField {
    pub idx: u32,
    pub access: u32,
}

#[derive(Clone, Copy)]
pub struct MEncMethod {
    pub idx: u32,
    pub access: u32,

    pub code: Option<usize>,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum SvItem {

    Src(u32),

    Zero(u8),
}

pub struct Extra {
    pub dex: Rc<DexFile>,

    pub strs: Vec<u32>,
    pub types: Vec<u32>,
    pub protos: Vec<u32>,
    pub fields: Vec<u32>,
    pub methods: Vec<u32>,
}

const SRC_SHIFT: u32 = 28;

pub fn tag_off(src: usize, off: u32) -> Res<u32> {
    if off == 0 {
        return Ok(0);
    }
    match u32::try_from(src) {
        Ok(s) if s < 16 && off >> SRC_SHIFT == 0 => Ok(off | (s << SRC_SHIFT)),
        _ => bail!("source offset {} of file {} cannot be kept", off, src),
    }
}

pub fn untag_off(t: u32) -> (usize, u32) {
    (us(t >> SRC_SHIFT), t & 0x0fff_ffff)
}

#[derive(Default)]
pub struct MClass {
    pub cls: u32,
    pub access: u32,
    pub sup: u32,
    pub source: u32,
    pub ifaces: Vec<u32>,

    pub annotations_off: u32,
    pub static_values_off: u32,

    pub static_plan: Option<Vec<SvItem>>,
    pub has_data: bool,
    pub sf: Vec<MEncField>,
    pub ifl: Vec<MEncField>,
    pub dm: Vec<MEncMethod>,
    pub vm: Vec<MEncMethod>,
}

#[derive(Default)]
pub struct Model {

    pub src: Option<Rc<DexFile>>,

    pub extra: Vec<Extra>,
    pub strs: Vec<MStr>,

    pub types: Vec<u32>,
    pub protos: Vec<MProto>,
    pub fields: Vec<MField>,
    pub methods: Vec<MMethod>,
    pub classes: Vec<MClass>,
    pub codes: Vec<MCode>,
    ix_str: Map<Vec<u8>, u32>,
    ix_type: Map<u32, u32>,
    ix_proto: Map<MProto, u32>,
    ix_field: Map<MField, u32>,
    ix_method: Map<MMethod, u32>,

    pub nstr0: usize,
    pub ntype0: usize,
    pub nfield0: usize,
    pub nmethod0: usize,
}

impl Model {

    pub fn type_desc(&self, t: u32) -> Res<&[u8]> {
        self.str_data(self.types.v(us(t))?)
    }

    pub fn str_data(&self, s: u32) -> Res<&[u8]> {
        Ok(&self.strs.at(us(s))?.data)
    }

    pub fn src_dex(&self, src: usize) -> Res<&DexFile> {
        let d = match src.checked_sub(1) {
            None => self.src.as_deref(),
            Some(k) => self.extra.get(k).map(|e| &*e.dex),
        };
        match d {
            Some(d) => Ok(d),
            None => crate::bail_tool!("the model points into a source file it does not have"),
        }
    }

    pub fn find_str(&self, s: &[u8]) -> Option<u32> {
        self.ix_str.get(s).copied()
    }
    pub fn find_type(&self, desc: &[u8]) -> Option<u32> {
        self.ix_type.get(&self.find_str(desc)?).copied()
    }
    pub fn find_field(&self, cls: u32, name: u32, typ: u32) -> Option<u32> {
        self.ix_field.get(&MField { cls, typ, name }).copied()
    }
    pub fn find_proto(&self, ret: u32, params: &[u32]) -> Option<u32> {

        (0u32..).zip(self.protos.iter()).find(|(_, p)| p.ret == ret && p.params == params).map(|(i, _)| i)
    }
    pub fn find_method(&self, cls: u32, name: u32, proto: u32) -> Option<u32> {
        self.ix_method.get(&MMethod { cls, proto, name }).copied()
    }

    pub fn intern_str(&mut self, s: &[u8]) -> Res<u32> {
        if let Some(&i) = self.ix_str.get(s) {
            return Ok(i);
        }
        let utf16 = match mutf8_units(s) {
            Some(u) if !s.contains(&0) => u,
            _ => bail!("a string to add is not valid MUTF-8"),
        };
        let i = to_u32(self.strs.len())?;
        self.strs.push(MStr { data: s.to_vec(), utf16 });
        self.ix_str.insert(s.to_vec(), i);
        Ok(i)
    }

    pub fn intern_type(&mut self, desc: &[u8]) -> Res<u32> {
        if !valid_desc(desc) {
            bail!("{:?} is not a type descriptor", String::from_utf8_lossy(desc));
        }
        let s = self.intern_str(desc)?;
        if let Some(&i) = self.ix_type.get(&s) {
            return Ok(i);
        }
        if self.types.len() >= 65536 {
            bail!("too many types after adding references");
        }
        let i = to_u32(self.types.len())?;
        self.types.push(s);
        self.ix_type.insert(s, i);
        Ok(i)
    }

    pub fn intern_proto(&mut self, ret: &[u8], params: &[&[u8]]) -> Res<u32> {
        if params.len() > 255 {
            bail!("too many parameters");
        }
        let rt = self.intern_type(ret)?;
        let mut pt = Vec::with_capacity(params.len());
        for p in params {
            pt.push(self.intern_type(p)?);
        }
        let short = |d: &[u8]| match d.first() {
            Some(b'[') => b'L',
            Some(&c) => c,
            None => b'V',
        };
        let mut key = MProto { shorty: 0, ret: rt, params: pt };

        let mut sh = vec![short(ret)];
        sh.extend(params.iter().map(|p| short(p)));
        key.shorty = self.intern_str(&sh)?;
        if let Some(&i) = self.ix_proto.get(&key) {
            return Ok(i);
        }

        if let Some(i) = self.protos.iter().position(|p| p.ret == key.ret && p.params == key.params) {
            return to_u32(i);
        }
        if self.protos.len() >= 65536 {
            bail!("too many prototypes after adding references");
        }
        let i = to_u32(self.protos.len())?;
        self.protos.push(key.clone());
        self.ix_proto.insert(key, i);
        Ok(i)
    }

    pub fn intern_field(&mut self, cls: u32, name: u32, typ: u32) -> Res<u32> {
        let key = MField { cls, typ, name };
        if let Some(&i) = self.ix_field.get(&key) {
            return Ok(i);
        }
        let i = to_u32(self.fields.len())?;
        self.fields.push(key);
        self.ix_field.insert(key, i);
        Ok(i)
    }

    pub fn intern_method(&mut self, cls: u32, name: u32, proto: u32) -> Res<u32> {
        let key = MMethod { cls, proto, name };
        if let Some(&i) = self.ix_method.get(&key) {
            return Ok(i);
        }
        let i = to_u32(self.methods.len())?;
        self.methods.push(key);
        self.ix_method.insert(key, i);
        Ok(i)
    }

    pub fn reindex(&mut self) {

        self.ix_str = (0u32..).zip(self.strs.iter()).map(|(i, s)| (s.data.clone(), i)).collect();
        self.ix_type = (0u32..).zip(self.types.iter()).map(|(i, &s)| (s, i)).collect();
        self.ix_proto = (0u32..).zip(self.protos.iter()).map(|(i, p)| (p.clone(), i)).collect();
        self.ix_field = (0u32..).zip(self.fields.iter()).map(|(i, &f)| (f, i)).collect();
        self.ix_method = (0u32..).zip(self.methods.iter()).map(|(i, &f)| (f, i)).collect();
        self.nstr0 = self.strs.len();
        self.ntype0 = self.types.len();
        self.nfield0 = self.fields.len();
        self.nmethod0 = self.methods.len();
    }

    pub fn parse(d: Rc<DexFile>) -> Res<Model> {
        let name = d.name.clone();
        let mut m = Model::default();
        if !d.checksum_ok() {
            bail!("{}: dex checksum mismatch", name);
        }
        for i in 0..d.nstr {
            let (s, utf16) = d.str_ex(i)?;
            if mutf8_units(s) != Some(utf16) {
                bail!("{}: string {} is not valid MUTF-8 of its stated length", name, i);
            }
            if let Some(prev) = m.strs.last() {
                if mutf8_cmp(&prev.data, s) != Ordering::Less {
                    bail!("{}: string_ids not sorted at {}", name, i);
                }
            }
            m.strs.push(MStr { data: s.to_vec(), utf16 });
        }
        for i in 0..d.ntype {
            let s = d.type_str(i)?;
            if s >= d.nstr {
                bail!("{}: type {} names no string", name, i);
            }
            if let Some(&prev) = m.types.last() {
                if prev >= s {
                    bail!("{}: type_ids not sorted at {}", name, i);
                }
            }
            if !valid_desc(m.str_data(s)?) {
                bail!("{}: type {} is not a descriptor", name, i);
            }
            m.types.push(s);
        }
        for i in 0..d.nproto {
            let (shorty, ret, po) = d.proto(i)?;
            let raw = d.typelist(po)?;
            if shorty >= d.nstr || ret >= d.ntype || raw.len() / 2 > 255 {
                bail!("{}: proto {} out of range", name, i);
            }
            let params: Vec<u32> = tl_items(raw).collect();
            if params.iter().any(|&t| t >= d.ntype) {
                bail!("{}: proto {} parameter out of range", name, i);
            }
            if let Some(q) = m.protos.last() {
                if (q.ret, &q.params).cmp(&(ret, &params)) != Ordering::Less {
                    bail!("{}: proto_ids not sorted at {}", name, i);
                }
            }
            m.protos.push(MProto { shorty, ret, params });
        }
        for i in 0..d.nfield {
            let (cls, typ, fname) = d.field(i)?;
            if cls >= d.ntype || typ >= d.ntype || fname >= d.nstr {
                bail!("{}: field {} out of range", name, i);
            }
            if let Some(q) = m.fields.last() {
                if (q.cls, q.name, q.typ) >= (cls, fname, typ) {
                    bail!("{}: field_ids not sorted at {}", name, i);
                }
            }
            m.fields.push(MField { cls, typ, name: fname });
        }
        for i in 0..d.nmethod {
            let (cls, proto, mname) = d.method(i)?;
            if cls >= d.ntype || proto >= d.nproto || mname >= d.nstr {
                bail!("{}: method {} out of range", name, i);
            }
            if let Some(q) = m.methods.last() {
                if (q.cls, q.name, q.proto) >= (cls, mname, proto) {
                    bail!("{}: method_ids not sorted at {}", name, i);
                }
            }
            m.methods.push(MMethod { cls, proto, name: mname });
        }
        let mut code_at: Map<u32, usize> = Map::default();
        let mut seen_cls: Map<u32, ()> = Map::default();
        for i in 0..d.nclass {
            let cd = d.class_def(i)?;
            if cd.cls >= d.ntype || m.type_desc(cd.cls)?.first() != Some(&b'L') {
                bail!("{}: class_def {} is not a class type", name, i);
            }
            if seen_cls.insert(cd.cls, ()).is_some() {
                bail!("{}: class_def {} defines a class twice", name, i);
            }
            if cd.sup != NO_INDEX && cd.sup >= d.ntype {
                bail!("{}: class_def {} superclass out of range", name, i);
            }
            if cd.source != NO_INDEX && cd.source >= d.nstr {
                bail!("{}: class_def {} source file out of range", name, i);
            }
            let ifaces: Vec<u32> = tl_items(d.typelist(cd.ifaces_off)?).collect();
            if ifaces.iter().any(|&t| t >= d.ntype) {
                bail!("{}: class_def {} interface out of range", name, i);
            }

            if us(cd.annotations_off) >= d.size || us(cd.static_values_off) >= d.size {
                bail!("{}: class_def {} points outside the file", name, i);
            }
            let mut c = MClass {
                cls: cd.cls,
                access: cd.access & !(CLASS_ISPREVERIFIED | CLASS_ISOPTIMIZED),
                sup: cd.sup,
                source: cd.source,
                ifaces,
                annotations_off: cd.annotations_off,
                static_values_off: cd.static_values_off,
                ..Default::default()
            };
            if cd.class_data_off != 0 {
                parse_class_data(&mut m, &d, &mut c, cd.class_data_off, &mut code_at)?;
            }
            m.classes.push(c);
        }
        m.src = Some(d);
        m.reindex();
        Ok(m)
    }
}

fn parse_code(m: &Model, d: &DexFile, off: u32) -> Res<MCode> {
    let b = d.bytes();
    let o = us(off);
    if off % 4 != 0 || o < 0x70 {
        bail!("{}: code item at {} out of bounds", d.name, off);
    }
    let (regs, ins, outs, ntries) = (rd2(b, o)?, rd2(b, add(o, 2)?)?, rd2(b, add(o, 4)?)?, usize::from(rd2(b, add(o, 6)?)?));
    let debug_off = rd4(b, add(o, 8)?)?;
    if us(debug_off) >= d.size {
        bail!("{}: code item at {}: debug info outside the file", d.name, off);
    }
    let n = us(rd4(b, add(o, 12)?)?);
    let insns_at = add(o, 16)?;
    let raw = match mul(n, 2).and_then(|l| b.span(insns_at, l)) {
        Ok(r) => r,
        Err(_) => bail!("{}: code item at {}: instructions out of bounds", d.name, off),
    };
    if ins > regs {
        bail!("{}: code item at {}: ins_size larger than registers_size", d.name, off);
    }
    let insns: Vec<u16> = raw
        .chunks_exact(2)
        .map(|c| match *c {
            [x, y] => u16::from_le_bytes([x, y]),
            _ => 0,
        })
        .collect();
    let mut at = 0;
    while at < n {
        at = add(at, insn_width(&insns, at)?)?;
    }
    let mut tries = Vec::new();
    let mut lists = Vec::new();
    if ntries != 0 {

        let insns_end = add(insns_at, mul(n, 2)?)?;
        let toff = add(insns_end, insns_end % 4)?;
        let hoff = add(toff, mul(8, ntries)?)?;
        if hoff >= d.size {
            bail!("{}: code item at {}: tries out of bounds", d.name, off);
        }
        let mut h = Cur::new(b, hoff, "catch handlers")?;
        let nlists = us(h.uleb()?);
        if nlists == 0 || nlists > h.left() {
            bail!("{}: code item at {}: bad handler list count", d.name, off);
        }
        for _ in 0..nlists {
            let src_off = to_u32(sub(h.pos, hoff)?)?;
            let sz = h.sleb()?;
            let npairs = us(sz.unsigned_abs());
            if npairs > h.left() {
                bail!("{}: code item at {}: bad handler count", d.name, off);
            }
            let mut pairs = Vec::new();
            for _ in 0..npairs {
                let t = h.uleb()?;
                let a = h.uleb()?;
                if us(t) >= m.types.len() || us(a) >= n {
                    bail!("{}: code item at {}: bad catch handler", d.name, off);
                }
                pairs.push((t, a));
            }
            let all = if sz <= 0 {
                let a = h.uleb()?;
                if us(a) >= n {
                    bail!("{}: code item at {}: bad catch-all handler", d.name, off);
                }
                Some(a)
            } else {
                None
            };
            lists.push(MCatch { src_off, pairs, all });
        }
        let mut prev_end = 0u64;
        for i in 0..ntries {
            let t = add(toff, mul(8, i)?)?;
            let (start, cnt, ho) = (rd4(b, t)?, u32::from(rd2(b, add(t, 4)?)?), u32::from(rd2(b, add(t, 6)?)?));
            let end = u64::from(start).saturating_add(u64::from(cnt));
            if cnt == 0 || u64::from(start) < prev_end || end > n as u64 {
                bail!("{}: code item at {}: bad try range", d.name, off);
            }
            prev_end = end;
            let list = match lists.iter().position(|l| l.src_off == ho) {
                Some(k) => k,
                None => bail!("{}: code item at {}: try points at no handler list", d.name, off),
            };
            tries.push(MTry { start, count: cnt, list });
        }
    }
    Ok(MCode { src_off: off, regs, ins, outs, debug_off, debug_own: None, insns, tries, lists, users: 0 })
}

fn parse_class_data(m: &mut Model, d: &DexFile, k: &mut MClass, off: u32, code_at: &mut Map<u32, usize>) -> Res<()> {
    let mut c = d.cur(off, "class_data")?;
    k.has_data = true;
    let (nsf, nif, ndm, nvm) = (c.uleb()?, c.uleb()?, c.uleb()?, c.uleb()?);
    let left = c.left();
    if us(nsf) > left || us(nif) > left || us(ndm) > left || us(nvm) > left {
        bail!("{}: class_data counts out of bounds", d.name);
    }
    for pass in 0..2 {
        let n = if pass == 0 { nsf } else { nif };
        let mut idx: u32 = 0;
        let mut f = Vec::new();
        for i in 0..n {
            let diff = c.uleb()?;
            if i != 0 && diff == 0 {
                bail!("{}: class_data fields not in order", d.name);
            }
            idx = match idx.checked_add(diff) {
                Some(v) if us(v) < m.fields.len() => v,
                _ => bail!("{}: class_data field index out of range", d.name),
            };
            let access = c.uleb()?;
            if m.fields.at(us(idx))?.cls != k.cls {
                bail!("{}: class_data field of another class", d.name);
            }
            f.push(MEncField { idx, access });
        }
        if pass == 0 {
            k.sf = f;
        } else {
            k.ifl = f;
        }
    }
    for pass in 0..2 {
        let n = if pass == 0 { ndm } else { nvm };
        let mut idx: u32 = 0;
        let mut f = Vec::new();
        for i in 0..n {
            let diff = c.uleb()?;
            if i != 0 && diff == 0 {
                bail!("{}: class_data methods not in order", d.name);
            }
            idx = match idx.checked_add(diff) {
                Some(v) if us(v) < m.methods.len() => v,
                _ => bail!("{}: class_data method index out of range", d.name),
            };
            let access = c.uleb()?;
            let code_off = c.uleb()?;
            if m.methods.at(us(idx))?.cls != k.cls {
                bail!("{}: class_data method of another class", d.name);
            }
            let code = if code_off != 0 {
                let ci = match code_at.get(&code_off) {
                    Some(&ci) => ci,
                    None => {
                        let code = parse_code(m, d, code_off)?;
                        let ci = m.codes.len();
                        m.codes.push(code);
                        code_at.insert(code_off, ci);
                        ci
                    }
                };
                let cm = m.codes.at_mut(ci)?;
                cm.users = cm.users.saturating_add(1);
                Some(ci)
            } else {
                None
            };
            f.push(MEncMethod { idx, access, code });
        }
        if pass == 0 {
            k.dm = f;
        } else {
            k.vm = f;
        }
    }
    Ok(())
}
