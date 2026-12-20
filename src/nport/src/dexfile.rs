//! Read-only, bounds-checked views of a dex035 file and of the dey036 file around it.
//! Every offset and index is checked where it is used; nothing here can panic on bad input.
use crate::bail;
use crate::err::Res;
use crate::util::{add, adler32, mul, rd2, rd4, us, Cur, Get};
use std::rc::Rc;

pub const ACC_PUBLIC: u32 = 0x1;
pub const ACC_PRIVATE: u32 = 0x2;
pub const ACC_PROTECTED: u32 = 0x4;
pub const ACC_STATIC: u32 = 0x8;
pub const ACC_INTERFACE: u32 = 0x200;
pub const ACC_ABSTRACT: u32 = 0x400;
/// dexopt keeps its own marks in class_def.access_flags of an odex; a plain dex must not carry them
pub const CLASS_ISPREVERIFIED: u32 = 1 << 16;
pub const CLASS_ISOPTIMIZED: u32 = 1 << 17;

pub const DEX_MAGIC: &[u8; 8] = b"dex\n035\0";
pub const DEY_MAGIC: &[u8; 8] = b"dey\n036\0";
/// input cap
pub const MAX_FILE: u64 = 32 << 20;
const HEADER: usize = 0x70;

pub struct DexFile {
    pub name: String,
    buf: Rc<Vec<u8>>,
    base: usize,
    pub size: usize,
    pub nstr: u32,
    str_off: usize,
    pub ntype: u32,
    type_off: usize,
    pub nproto: u32,
    proto_off: usize,
    pub nfield: u32,
    field_off: usize,
    pub nmethod: u32,
    method_off: usize,
    pub nclass: u32,
    class_off: usize,
}

#[derive(Clone, Copy, Default, Debug)]
pub struct ClassDef {
    pub cls: u32,
    pub access: u32,
    pub sup: u32,
    pub ifaces_off: u32,
    pub source: u32,
    pub annotations_off: u32,
    pub class_data_off: u32,
    pub static_values_off: u32,
}

impl DexFile {
    /// Checks the header and that every id table lies inside the file.
    pub fn open(buf: Rc<Vec<u8>>, base: usize, size: usize, name: &str) -> Res<DexFile> {
        let b = match buf.span(base, size) {
            Ok(b) => b,
            Err(_) => bail!("{}: dex range out of bounds", name),
        };
        if size < HEADER {
            bail!("{}: dex header truncated", name);
        }
        if b.span(0, 8)? != DEX_MAGIC {
            bail!("{}: not a dex 035 file", name);
        }
        if us(rd4(b, 32)?) != size {
            bail!("{}: dex file_size {} does not match {}", name, rd4(b, 32)?, size);
        }
        if rd4(b, 36)? != 0x70 {
            bail!("{}: dex header_size is not 0x70", name);
        }
        if rd4(b, 40)? != 0x1234_5678 {
            bail!("{}: dex endian tag is not little-endian", name);
        }
        // (count, offset) of an id table: aligned, after the header, inside the file
        let table = |what: &str, at: usize, item: usize, max: usize| -> Res<(u32, usize)> {
            let n = rd4(b, at)?;
            let off = us(rd4(b, add(at, 4)?)?);
            if n == 0 {
                return Ok((0, 0));
            }
            if us(n) > max {
                bail!("{}: too many {} ({})", name, what, n);
            }
            let end = add(off, mul(us(n), item)?)?;
            if off % 4 != 0 || off < HEADER || end > size {
                bail!("{}: {} table out of bounds", name, what);
            }
            Ok((n, off))
        };
        let (nstr, str_off) = table("string_ids", 56, 4, size / 4)?;
        let (ntype, type_off) = table("type_ids", 64, 4, 65536)?;
        let (nproto, proto_off) = table("proto_ids", 72, 12, 65536)?;
        let (nfield, field_off) = table("field_ids", 80, 8, size / 8)?;
        let (nmethod, method_off) = table("method_ids", 88, 8, size / 8)?;
        let (nclass, class_off) = table("class_defs", 96, 32, size / 32)?;
        Ok(DexFile {
            name: name.to_string(),
            buf: buf.clone(),
            base,
            size,
            nstr,
            str_off,
            ntype,
            type_off,
            nproto,
            proto_off,
            nfield,
            field_off,
            nmethod,
            method_off,
            nclass,
            class_off,
        })
    }

    /// the bytes of the dex (the range was checked when the file was opened)
    #[inline]
    pub fn bytes(&self) -> &[u8] {
        self.buf.get(self.base..self.base.saturating_add(self.size)).unwrap_or(&[])
    }

    /// the 20 bytes of header.signature
    pub fn sig(&self) -> &[u8] {
        self.bytes().get(12..32).unwrap_or(&[])
    }

    pub fn checksum_ok(&self) -> bool {
        let b = self.bytes();
        match (rd4(b, 8), b.get(12..)) {
            (Ok(c), Some(rest)) => c == adler32(rest),
            _ => false,
        }
    }

    /// offset of item `idx` of a table of `item`-byte entries
    fn item(&self, table: usize, idx: u32, item: usize) -> Res<usize> {
        add(table, mul(us(idx), item)?)
    }

    /// MUTF-8 bytes (without the NUL, which must be inside the file) and the stored UTF-16 length
    pub fn str_ex(&self, idx: u32) -> Res<(&[u8], u32)> {
        if idx >= self.nstr {
            bail!("{}: string index {} out of range", self.name, idx);
        }
        let b = self.bytes();
        let off = us(rd4(b, self.item(self.str_off, idx, 4)?)?);
        if off < HEADER || off >= self.size {
            bail!("{}: string {} data out of bounds", self.name, idx);
        }
        let mut c = Cur::new(b, off, "string data")?;
        let utf16 = c.uleb()?;
        let rest = b.tail(c.pos)?;
        match rest.iter().position(|&x| x == 0).and_then(|n| rest.get(..n)) {
            Some(s) => Ok((s, utf16)),
            None => bail!("{}: string {} not terminated", self.name, idx),
        }
    }

    pub fn str(&self, idx: u32) -> Res<&[u8]> {
        Ok(self.str_ex(idx)?.0)
    }

    pub fn type_str(&self, t: u32) -> Res<u32> {
        if t >= self.ntype {
            bail!("{}: type index {} out of range", self.name, t);
        }
        rd4(self.bytes(), self.item(self.type_off, t, 4)?)
    }

    pub fn type_desc(&self, t: u32) -> Res<&[u8]> {
        self.str(self.type_str(t)?)
    }

    /// (class type, field type, name string)
    pub fn field(&self, i: u32) -> Res<(u32, u32, u32)> {
        if i >= self.nfield {
            bail!("{}: field index {} out of range", self.name, i);
        }
        let b = self.bytes();
        let p = self.item(self.field_off, i, 8)?;
        Ok((u32::from(rd2(b, p)?), u32::from(rd2(b, add(p, 2)?)?), rd4(b, add(p, 4)?)?))
    }

    /// (class type, proto, name string)
    pub fn method(&self, i: u32) -> Res<(u32, u32, u32)> {
        if i >= self.nmethod {
            bail!("{}: method index {} out of range", self.name, i);
        }
        let b = self.bytes();
        let p = self.item(self.method_off, i, 8)?;
        Ok((u32::from(rd2(b, p)?), u32::from(rd2(b, add(p, 2)?)?), rd4(b, add(p, 4)?)?))
    }

    /// (shorty string, return type, parameters_off)
    pub fn proto(&self, i: u32) -> Res<(u32, u32, u32)> {
        if i >= self.nproto {
            bail!("{}: proto index {} out of range", self.name, i);
        }
        let b = self.bytes();
        let p = self.item(self.proto_off, i, 12)?;
        Ok((rd4(b, p)?, rd4(b, add(p, 4)?)?, rd4(b, add(p, 8)?)?))
    }

    /// The u2 items of a type_list as raw bytes (2 per item); empty for offset 0.
    pub fn typelist(&self, off: u32) -> Res<&[u8]> {
        if off == 0 {
            return Ok(&[]);
        }
        let b = self.bytes();
        let o = us(off);
        if off % 4 != 0 || o < HEADER {
            bail!("{}: type list at {} out of bounds", self.name, off);
        }
        let items = match rd4(b, o).and_then(|n| b.span(add(o, 4)?, mul(us(n), 2)?)) {
            Ok(s) => s,
            Err(_) => bail!("{}: type list at {} out of bounds", self.name, off),
        };
        Ok(items)
    }

    pub fn class_def(&self, i: u32) -> Res<ClassDef> {
        if i >= self.nclass {
            bail!("{}: class_def index {} out of range", self.name, i);
        }
        let b = self.bytes();
        let p = self.item(self.class_off, i, 32)?;
        Ok(ClassDef {
            cls: rd4(b, p)?,
            access: rd4(b, add(p, 4)?)?,
            sup: rd4(b, add(p, 8)?)?,
            ifaces_off: rd4(b, add(p, 12)?)?,
            source: rd4(b, add(p, 16)?)?,
            annotations_off: rd4(b, add(p, 20)?)?,
            class_data_off: rd4(b, add(p, 24)?)?,
            static_values_off: rd4(b, add(p, 28)?)?,
        })
    }

    /// cursor from `off` to the end of the file
    pub fn cur(&self, off: u32, what: &'static str) -> Res<Cur<'_>> {
        if us(off) < HEADER || us(off) >= self.size {
            bail!("{}: {} offset {} out of bounds", self.name, what, off);
        }
        Cur::new(self.bytes(), us(off), what)
    }
}

/// items of a raw type list
pub fn tl_items(raw: &[u8]) -> impl Iterator<Item = u32> + '_ {
    raw.chunks_exact(2).map(|c| match *c {
        [a, b] => u32::from(u16::from_le_bytes([a, b])),
        _ => 0, // chunks_exact(2) gives two bytes
    })
}

pub struct OdexDep {
    /// as stored, e.g. /system/framework/core.odex
    pub name: String,
    pub sha1: [u8; 20],
}

pub struct Odex {
    pub dex_off: u32,
    pub dex_len: u32,
    pub deps_off: u32,
    pub deps_len: u32,
    pub opt_off: u32,
    pub opt_len: u32,
    pub flags: u32,
    pub checksum: u32,
    pub mod_when: u32,
    pub crc: u32,
    pub vm_build: u32,
    pub deps: Vec<OdexDep>,
}

impl Odex {
    /// does the adler32 over the dependency and opt data fit
    pub fn checksum_ok(&self, file: &[u8]) -> bool {
        file.get(us(self.deps_off)..).is_some_and(|rest| adler32(rest) == self.checksum)
    }

    /// check_sum: also verify the adler32 over deps + opt data
    pub fn parse(b: &[u8], name: &str, check_sum: bool) -> Res<Odex> {
        if b.len() < 40 {
            bail!("{}: odex header truncated", name);
        }
        if b.span(0, 8)? != DEY_MAGIC {
            bail!("{}: not a dey 036 file", name);
        }
        let size = b.len();
        let (dex_off, dex_len, deps_off, deps_len) = (rd4(b, 8)?, rd4(b, 12)?, rd4(b, 16)?, rd4(b, 20)?);
        let (opt_off, opt_len, flags, checksum) = (rd4(b, 24)?, rd4(b, 28)?, rd4(b, 32)?, rd4(b, 36)?);
        let dex_end = add(us(dex_off), us(dex_len))?;
        let deps_end = add(us(deps_off), us(deps_len))?;
        if dex_off < 40 || dex_end > size || us(dex_len) < HEADER {
            bail!("{}: odex dex range out of bounds", name);
        }
        if deps_off < 40 || deps_end > size || deps_len < 16 {
            bail!("{}: odex deps range out of bounds", name);
        }
        if add(us(opt_off), us(opt_len))? > size || (opt_len != 0 && opt_off < 40) {
            bail!("{}: odex opt range out of bounds", name);
        }
        if dex_end > us(deps_off) {
            bail!("{}: odex dex and deps overlap", name);
        }
        let mut c = Cur::new(b.span(0, deps_end)?, us(deps_off), "odex deps")?;
        let mod_when = c.u4()?;
        let crc = c.u4()?;
        let vm_build = c.u4()?;
        let ndeps = c.u4()?;
        if ndeps > 256 {
            bail!("{}: too many odex dependencies ({})", name, ndeps);
        }
        let mut deps = Vec::new();
        for _ in 0..ndeps {
            let len = us(c.u4()?);
            if len == 0 || len > 4096 {
                bail!("{}: bad dependency name length", name);
            }
            let dn = match c.bytes(len)? {
                [text @ .., 0] if !text.contains(&0) => match std::str::from_utf8(text) {
                    Ok(s) => s.to_string(),
                    Err(_) => bail!("{}: bad dependency name", name),
                },
                _ => bail!("{}: bad dependency name", name),
            };
            let sha1: [u8; 20] = match c.bytes(20)?.try_into() {
                Ok(a) => a,
                Err(_) => bail!("{}: bad dependency entry", name),
            };
            deps.push(OdexDep { name: dn, sha1 });
        }
        let o = Odex { dex_off, dex_len, deps_off, deps_len, opt_off, opt_len, flags, checksum, mod_when, crc, vm_build, deps };
        if check_sum && !o.checksum_ok(b) {
            bail!("{}: odex checksum mismatch", name);
        }
        Ok(o)
    }
}
