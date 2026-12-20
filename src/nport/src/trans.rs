//! Walks the items that hold pool indices outside the id tables and class data: instructions, encoded values (static
//! values, annotations) and debug info. Each index met goes through a `Remap`, and the item comes out again with the
//! index the `Remap` answered.
//!
//! Three users: the writer (model index -> index in the written file), the importer that brings classes of another dex
//! into a model (index of that dex -> model index, interning by name on the way), and the name hashes (index -> the name
//! fed into a hash, so that two files compare by what they name).
use crate::bail;
use crate::dexfile::DexFile;
use crate::err::Res;
use crate::opcodes::{self as op, info, insn_width, is_payload, Fmt};
use crate::util::{add, us, Buf, Cur, Get, NO_INDEX};

pub trait Remap {
    fn s(&mut self, old: u32, what: &str) -> Res<u32>;
    fn t(&mut self, old: u32, what: &str) -> Res<u32>;
    fn f(&mut self, old: u32, what: &str) -> Res<u32>;
    fn me(&mut self, old: u32, what: &str) -> Res<u32>;
    /// true when the answers are indices of a file being written: sorted lists must then stay sorted
    fn ordered(&self) -> bool {
        false
    }
}

fn src_count(c: &Cur, n: u32, what: &str) -> Res<usize> {
    if us(n) > c.left() {
        bail!("{}: count {} out of bounds", what, n);
    }
    Ok(us(n))
}

fn aligned4(off: u32, what: &str) -> Res<()> {
    if off & 3 != 0 {
        bail!("{} at {} is not aligned", what, off);
    }
    Ok(())
}

// ---- encoded values (static values, annotations) ----
pub fn enc_value<R: Remap>(r: &mut R, c: &mut Cur, out: &mut Buf, depth: u32) -> Res<()> {
    if depth > 32 {
        bail!("encoded value nested too deep");
    }
    let h = c.u1()?;
    let ty = h & 0x1f;
    let arg = usize::from(h >> 5);
    let max_arg = match ty {
        0x00 | 0x1c | 0x1d | 0x1e => 0,
        0x02 | 0x03 | 0x1f => 1,
        0x04 | 0x10 | 0x17 | 0x18 | 0x19 | 0x1a | 0x1b => 3,
        0x06 | 0x11 => 7,
        _ => bail!("unknown encoded value type 0x{:02x}", ty),
    };
    if arg > max_arg {
        bail!("bad encoded value size");
    }
    match ty {
        0x17..=0x1b => {
            // an index in 1 to 4 little-endian bytes
            let raw = c.bytes(add(arg, 1)?)?;
            let mut le = [0u8; 4];
            for (d, &s) in le.iter_mut().zip(raw) {
                *d = s;
            }
            let idx = u32::from_le_bytes(le);
            let n = match ty {
                0x17 => r.s(idx, "encoded value")?,
                0x18 => r.t(idx, "encoded value")?,
                0x19 | 0x1b => r.f(idx, "encoded value")?,
                _ => r.me(idx, "encoded value")?,
            };
            // the fewest bytes that hold the new index
            let extra: u8 = if n > 0xff_ffff {
                3
            } else if n > 0xffff {
                2
            } else if n > 0xff {
                1
            } else {
                0
            };
            out.u1((extra << 5) | ty);
            out.put(n.to_le_bytes().span(0, add(usize::from(extra), 1)?)?);
        }
        0x1c => {
            out.u1(h);
            enc_array(r, c, out, depth.saturating_add(1))?;
        }
        0x1d => {
            out.u1(h);
            enc_annotation(r, c, out, depth.saturating_add(1))?;
        }
        0x1e | 0x1f => out.u1(h),
        _ => {
            out.u1(h);
            out.put(c.bytes(add(arg, 1)?)?);
        }
    }
    Ok(())
}

pub fn enc_array<R: Remap>(r: &mut R, c: &mut Cur, out: &mut Buf, depth: u32) -> Res<()> {
    let n = c.uleb()?;
    src_count(c, n, "encoded array")?;
    out.uleb(n);
    for _ in 0..n {
        enc_value(r, c, out, depth)?;
    }
    Ok(())
}

/// The elements of an encoded array, each transcoded on its own.
pub fn enc_array_items<R: Remap>(r: &mut R, c: &mut Cur) -> Res<Vec<Vec<u8>>> {
    let n = c.uleb()?;
    src_count(c, n, "encoded array")?;
    let mut v = Vec::new();
    for _ in 0..n {
        let mut b = Buf::new();
        enc_value(r, c, &mut b, 0)?;
        v.push(b.v);
    }
    Ok(v)
}

/// True for an encoded value that is the zero of its type (what a static field holds when nothing is written for it).
pub fn enc_is_default(v: &[u8]) -> bool {
    match v.split_first() {
        Some((&h, rest)) => match h & 0x1f {
            0x1e => true,
            0x1f => h >> 5 == 0,
            0x00 | 0x02 | 0x03 | 0x04 | 0x06 | 0x10 | 0x11 => rest.iter().all(|&b| b == 0),
            _ => false,
        },
        None => false,
    }
}

/// The zero of a type, as an encoded value; `tc` is the first character of the type descriptor.
pub fn enc_default(tc: u8) -> Res<&'static [u8]> {
    Ok(match tc {
        b'Z' => &[0x1f],
        b'B' => &[0x00, 0],
        b'S' => &[0x02, 0],
        b'C' => &[0x03, 0],
        b'I' => &[0x04, 0],
        b'J' => &[0x06, 0],
        b'F' => &[0x10, 0],
        b'D' => &[0x11, 0],
        b'L' | b'[' => &[0x1e],
        _ => bail!("no default value for a field of type {:?}", char::from(tc)),
    })
}

pub fn enc_annotation<R: Remap>(r: &mut R, c: &mut Cur, out: &mut Buf, depth: u32) -> Res<()> {
    let ty = c.uleb()?;
    out.uleb(r.t(ty, "annotation")?);
    let n = c.uleb()?;
    src_count(c, n, "annotation")?;
    out.uleb(n);
    let mut prev: Option<u32> = None;
    for _ in 0..n {
        let name = r.s(c.uleb()?, "annotation")?;
        if r.ordered() && prev.is_some_and(|p| p >= name) {
            bail!("annotation elements not in order");
        }
        prev = Some(name);
        out.uleb(name);
        enc_value(r, c, out, depth)?;
    }
    Ok(())
}

/// One annotation_item: visibility and the annotation.
pub fn annotation_item<R: Remap>(r: &mut R, d: &DexFile, off: u32, out: &mut Buf) -> Res<()> {
    let mut c = d.cur(off, "annotation")?;
    let vis = c.u1()?;
    if vis > 2 {
        bail!("bad annotation visibility");
    }
    out.u1(vis);
    enc_annotation(r, &mut c, out, 0)
}

pub fn static_values<R: Remap>(r: &mut R, d: &DexFile, off: u32, out: &mut Buf) -> Res<()> {
    let mut c = d.cur(off, "static values")?;
    enc_array(r, &mut c, out, 0)
}

pub fn debug_info<R: Remap>(r: &mut R, d: &DexFile, off: u32, out: &mut Buf) -> Res<()> {
    let mut c = d.cur(off, "debug info")?;
    debug_item(r, &mut c, out)
}

/// One debug_info_item at the cursor.
pub fn debug_item<R: Remap>(r: &mut R, c: &mut Cur, out: &mut Buf) -> Res<()> {
    out.uleb(c.uleb()?); // line_start
    let np = c.uleb()?;
    src_count(c, np, "debug info")?;
    out.uleb(np);
    fn name<R: Remap>(r: &mut R, c: &mut Cur, out: &mut Buf, ty: bool) -> Res<()> {
        let v = c.ulebp1()?;
        if v == NO_INDEX {
            out.ulebp1(NO_INDEX);
        } else if ty {
            out.ulebp1(r.t(v, "debug info")?);
        } else {
            out.ulebp1(r.s(v, "debug info")?);
        }
        Ok(())
    }
    for _ in 0..np {
        name(r, c, out, false)?;
    }
    loop {
        let o = c.u1()?;
        out.u1(o);
        match o {
            0x00 => break,
            0x01 => out.uleb(c.uleb()?),
            0x02 => out.sleb(c.sleb()?),
            0x03 | 0x04 => {
                out.uleb(c.uleb()?);
                name(r, c, out, false)?;
                name(r, c, out, true)?;
                if o == 0x04 {
                    name(r, c, out, false)?;
                }
            }
            0x05 | 0x06 => out.uleb(c.uleb()?),
            0x09 => name(r, c, out, false)?,
            _ => {}
        }
    }
    Ok(())
}

// ---- a debug_info_item as positions: what the deodexer needs to move the positions of a method it lays out anew ----

/// What a position says.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum DbgEv {
    /// DBG_SET_PROLOGUE_END
    Prologue,
    /// a line number entry (a special opcode)
    Line(u32),
}

/// A debug_info_item that holds nothing but line numbers and the end of the prologue.
#[derive(Clone, PartialEq, Eq, Debug)]
pub struct DebugPlain {
    pub line_start: u32,
    /// the parameter names as they are stored (string index, NO_INDEX = none)
    pub params: Vec<u32>,
    /// (code address, what), in the order of the item
    pub events: Vec<(u32, DbgEv)>,
}

const DBG_FIRST_SPECIAL: u8 = 0x0a;
const DBG_LINE_BASE: i64 = -4;
const DBG_LINE_RANGE: u8 = 15;
/// line numbers are kept within what a Java int holds (the assembler's arithmetic)
const DBG_MAX_LINE: i64 = 0x7fff_ffff;

/// Reads the debug_info_item at the cursor. `None`: it holds something else than line numbers and the prologue end (a
/// local variable, a source file, the epilogue), or a number that does not fit; the cursor is then somewhere inside.
pub fn debug_plain(c: &mut Cur) -> Res<Option<DebugPlain>> {
    let line_start = c.uleb()?;
    let np = c.uleb()?;
    let np = src_count(c, np, "debug info")?;
    let mut params = Vec::new(); // grows as entries are read: a count alone reserves nothing
    for _ in 0..np {
        params.push(c.ulebp1()?);
    }
    let mut events = Vec::new();
    let mut addr: u32 = 0;
    let mut line = i64::from(line_start);
    loop {
        let o = c.u1()?;
        match o {
            0x00 => break,
            0x01 => {
                addr = match addr.checked_add(c.uleb()?) {
                    Some(a) => a,
                    None => return Ok(None),
                };
            }
            0x02 => line = line.saturating_add(i64::from(c.sleb()?)),
            0x07 => events.push((addr, DbgEv::Prologue)),
            0x03..=0x06 | 0x08 | 0x09 => return Ok(None),
            _ => {
                let adj = o.saturating_sub(DBG_FIRST_SPECIAL);
                line = line.saturating_add(DBG_LINE_BASE).saturating_add(i64::from(adj % DBG_LINE_RANGE));
                addr = match addr.checked_add(u32::from(adj / DBG_LINE_RANGE)) {
                    Some(a) => a,
                    None => return Ok(None),
                };
                match u32::try_from(line) {
                    Ok(l) if line <= DBG_MAX_LINE => events.push((addr, DbgEv::Line(l))),
                    _ => return Ok(None),
                }
            }
        }
    }
    Ok(Some(DebugPlain { line_start, params, events }))
}

/// Writes the item the way dexlib2's DebugWriter does (the assembler the VM porter uses): a line entry is one special
/// opcode, with DBG_ADVANCE_LINE before it when the line moves by less than -4 or more than 10, and DBG_ADVANCE_PC
/// before it when the address moves by more than 16 (15 when the line moves by 2 or more); the prologue end is
/// DBG_ADVANCE_PC, when the address moved, and its opcode. Addresses must not go back.
pub fn debug_plain_bytes(d: &DebugPlain) -> Res<Vec<u8>> {
    let mut out = Buf::new();
    out.uleb(d.line_start);
    out.uleb(crate::util::to_u32(d.params.len())?);
    for &p in &d.params {
        out.ulebp1(p);
    }
    let mut addr: u32 = 0;
    let mut line = i64::from(d.line_start);
    for &(a, ev) in &d.events {
        let mut ad = match a.checked_sub(addr) {
            Some(x) => x,
            None => bail!("debug info: the positions go back"),
        };
        match ev {
            DbgEv::Prologue => {
                if ad > 0 {
                    out.u1(0x01);
                    out.uleb(ad);
                }
                out.u1(0x07);
            }
            DbgEv::Line(l) => {
                let mut ld = i64::from(l).saturating_sub(line);
                if !(-4..=10).contains(&ld) {
                    out.u1(0x02);
                    match i32::try_from(ld) {
                        Ok(v) => out.sleb(v),
                        Err(_) => bail!("debug info: a line number out of range"),
                    }
                    ld = 0;
                }
                if (ld < 2 && ad > 16) || (ld > 1 && ad > 15) {
                    out.u1(0x01);
                    out.uleb(ad);
                    ad = 0;
                }
                // ld is -4..=10 and ad at most 16 (15 from ld 2 on): 10 + 14 + 15 * 15 and 10 + 5 + 15 * 16 fit a byte
                let special = i64::from(DBG_FIRST_SPECIAL).saturating_add(ld.saturating_sub(DBG_LINE_BASE)).saturating_add(i64::from(ad).saturating_mul(i64::from(DBG_LINE_RANGE)));
                match u8::try_from(special) {
                    Ok(b) => out.u1(b),
                    Err(_) => bail!("debug info: a position that does not fit an entry"),
                }
                line = i64::from(l);
            }
        }
        addr = a;
    }
    out.u1(0x00);
    Ok(out.v)
}

/// An annotations directory, read into offsets (all offsets of the file it was read from).
pub struct Dir {
    pub class_set: u32,
    pub fields: Vec<(u32, u32)>,
    pub methods: Vec<(u32, u32)>,
    pub params: Vec<(u32, u32)>,
}

pub fn read_dir(d: &DexFile, off: u32) -> Res<Dir> {
    aligned4(off, "annotations directory")?;
    let mut cu = d.cur(off, "annotations directory")?;
    let class_set = cu.u4()?;
    let (nfl, nme, npa) = (cu.u4()?, cu.u4()?, cu.u4()?);
    let (nfl, nme, npa) = (src_count(&cu, nfl, "annotations")?, src_count(&cu, nme, "annotations")?, src_count(&cu, npa, "annotations")?);
    let mut dir = Dir { class_set, fields: Vec::new(), methods: Vec::new(), params: Vec::new() };
    for _ in 0..nfl {
        dir.fields.push((cu.u4()?, cu.u4()?));
    }
    for _ in 0..nme {
        dir.methods.push((cu.u4()?, cu.u4()?));
    }
    for _ in 0..npa {
        dir.params.push((cu.u4()?, cu.u4()?));
    }
    Ok(dir)
}

/// An annotation set (offsets of items) or an annotation set reference list (offsets of sets, 0 = none).
pub fn read_offs(d: &DexFile, off: u32, what: &'static str) -> Res<Vec<u32>> {
    aligned4(off, what)?;
    let mut c = d.cur(off, what)?;
    let n = c.u4()?;
    let n = src_count(&c, n, what)?;
    let mut l = Vec::new(); // grows as entries are read: a count alone reserves nothing
    for _ in 0..n {
        l.push(c.u4()?);
    }
    Ok(l)
}

/// Everything an annotations directory reaches, in the order of the directory: members through `r`, items transcoded to
/// `out`. Used to bring the indices over (importer) and to compare two directories by name (hash); the writer lays the
/// same items out itself.
pub fn annotations<R: Remap>(r: &mut R, d: &DexFile, off: u32, out: &mut Buf) -> Res<()> {
    let dir = read_dir(d, off)?;
    fn set<R: Remap>(r: &mut R, d: &DexFile, off: u32, out: &mut Buf) -> Res<()> {
        let l = read_offs(d, off, "annotation set")?;
        out.u4(u32::try_from(l.len()).unwrap_or(u32::MAX));
        for io in l {
            annotation_item(r, d, io, out)?;
        }
        Ok(())
    }
    out.u4(u32::from(dir.class_set != 0));
    if dir.class_set != 0 {
        set(r, d, dir.class_set, out)?;
    }
    out.u4(u32::try_from(dir.fields.len()).unwrap_or(u32::MAX));
    for &(fi, so) in &dir.fields {
        out.u4(r.f(fi, "annotations")?);
        set(r, d, so, out)?;
    }
    out.u4(u32::try_from(dir.methods.len()).unwrap_or(u32::MAX));
    for &(mi, so) in &dir.methods {
        out.u4(r.me(mi, "annotations")?);
        set(r, d, so, out)?;
    }
    out.u4(u32::try_from(dir.params.len()).unwrap_or(u32::MAX));
    for &(mi, ro) in &dir.params {
        out.u4(r.me(mi, "annotations")?);
        let l = read_offs(d, ro, "annotation set reference list")?;
        out.u4(u32::try_from(l.len()).unwrap_or(u32::MAX));
        for so in l {
            out.u4(u32::from(so != 0));
            if so != 0 {
                set(r, d, so, out)?;
            }
        }
    }
    Ok(())
}

/// Rewrites the pool indices of a method's instructions in place. `allow_optimized`: let optimized opcodes through.
pub fn remap_units<R: Remap>(r: &mut R, ins: &mut [u16], allow_optimized: bool) -> Res<()> {
    let mut at = 0;
    while let Some(&u) = ins.get(at) {
        let w = insn_width(ins, at)?;
        let here = at;
        at = add(at, w)?;
        if is_payload(u) {
            continue;
        }
        let oi = info(u);
        if oi.flags & op::ODEX != 0 && !allow_optimized {
            bail!("an optimized instruction ({}) where only plain ones may be", oi.name);
        }
        if oi.rf == op::Ref::None {
            continue;
        }
        let (i1, i2) = (add(here, 1)?, add(here, 2)?);
        if oi.fmt == Fmt::F31c {
            let old = u32::from(ins.v(i1)?) | (u32::from(ins.v(i2)?) << 16);
            let n = r.s(old, "const-string/jumbo")?;
            ins.put_at(i1, u16::try_from(n & 0xffff).unwrap_or(0))?; // masked to 16 bits
            ins.put_at(i2, u16::try_from(n >> 16).unwrap_or(0))?; // the upper 16 bits of a u32
        } else {
            let old = u32::from(ins.v(i1)?);
            let n = match oi.rf {
                op::Ref::Str => r.s(old, oi.name)?,
                op::Ref::Type => r.t(old, oi.name)?,
                op::Ref::Field => r.f(old, oi.name)?,
                _ => r.me(old, oi.name)?,
            };
            match u16::try_from(n) {
                Ok(n) => ins.put_at(i1, n)?,
                Err(_) => bail!("{}: index {} does not fit the instruction", oi.name, n),
            }
        }
    }
    Ok(())
}
