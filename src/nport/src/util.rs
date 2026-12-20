//! Checked access and arithmetic, readers, LEB128, SHA-1, Adler-32, MUTF-8, output buffer.
//!
//! Nothing in this crate indexes a slice or adds two numbers directly (the clippy set in lib.rs denies it): an index out
//! of range or a number that does not fit is an error that travels up to main, never a panic.
use crate::bail;
use crate::err::{Error, Res};

pub const NO_INDEX: u32 = 0xffff_ffff;

fn range_err() -> Error {
    Error::cant("an index or a size is out of range".to_string())
}

/// Checked element access for slices and vectors.
pub trait Get<T> {
    fn at(&self, i: usize) -> Res<&T>;
    fn at_mut(&mut self, i: usize) -> Res<&mut T>;
    /// the `len` elements from `from`
    fn span(&self, from: usize, len: usize) -> Res<&[T]>;
    /// the elements from `from` to the end
    fn tail(&self, from: usize) -> Res<&[T]>;
    /// the value at `i`
    fn v(&self, i: usize) -> Res<T>
    where
        T: Copy,
    {
        self.at(i).copied()
    }
    fn put_at(&mut self, i: usize, val: T) -> Res<()> {
        *self.at_mut(i)? = val;
        Ok(())
    }
}

impl<T> Get<T> for [T] {
    fn at(&self, i: usize) -> Res<&T> {
        self.get(i).ok_or_else(range_err)
    }
    fn at_mut(&mut self, i: usize) -> Res<&mut T> {
        self.get_mut(i).ok_or_else(range_err)
    }
    fn span(&self, from: usize, len: usize) -> Res<&[T]> {
        from.checked_add(len).and_then(|e| self.get(from..e)).ok_or_else(range_err)
    }
    fn tail(&self, from: usize) -> Res<&[T]> {
        self.get(from..).ok_or_else(range_err)
    }
}

/// Checked arithmetic: `add(a, b)?` instead of `a + b`.
pub trait Num: Copy {
    fn cadd(self, o: Self) -> Option<Self>;
    fn csub(self, o: Self) -> Option<Self>;
    fn cmul(self, o: Self) -> Option<Self>;
}
macro_rules! num {
    ($($t:ty),*) => {$(
        impl Num for $t {
            fn cadd(self, o: Self) -> Option<Self> { self.checked_add(o) }
            fn csub(self, o: Self) -> Option<Self> { self.checked_sub(o) }
            fn cmul(self, o: Self) -> Option<Self> { self.checked_mul(o) }
        }
    )*};
}
num!(usize, u16, u32, u64, i32, i64);

pub fn add<T: Num>(a: T, b: T) -> Res<T> {
    a.cadd(b).ok_or_else(range_err)
}
pub fn sub<T: Num>(a: T, b: T) -> Res<T> {
    a.csub(b).ok_or_else(range_err)
}
pub fn mul<T: Num>(a: T, b: T) -> Res<T> {
    a.cmul(b).ok_or_else(range_err)
}

/// u32 -> usize (every target of this tool has at least 32-bit pointers)
#[inline]
pub fn us(v: u32) -> usize {
    v as usize
}
pub fn to_usize<T: TryInto<usize>>(v: T) -> Res<usize> {
    v.try_into().map_err(|_| range_err())
}
pub fn to_u32<T: TryInto<u32>>(v: T) -> Res<u32> {
    v.try_into().map_err(|_| range_err())
}
pub fn to_u16<T: TryInto<u16>>(v: T) -> Res<u16> {
    v.try_into().map_err(|_| range_err())
}
pub fn to_u8<T: TryInto<u8>>(v: T) -> Res<u8> {
    v.try_into().map_err(|_| range_err())
}

#[inline]
pub fn rd2(b: &[u8], off: usize) -> Res<u16> {
    match *b.span(off, 2)? {
        [x, y] => Ok(u16::from_le_bytes([x, y])),
        _ => Err(range_err()),
    }
}

#[inline]
pub fn rd4(b: &[u8], off: usize) -> Res<u32> {
    match *b.span(off, 4)? {
        [x, y, z, w] => Ok(u32::from_le_bytes([x, y, z, w])),
        _ => Err(range_err()),
    }
}

/// Cursor over a byte slice; every read fails (never panics) past the end.
pub struct Cur<'a> {
    pub b: &'a [u8],
    pub pos: usize,
    pub what: &'static str,
}

impl<'a> Cur<'a> {
    pub fn new(b: &'a [u8], pos: usize, what: &'static str) -> Res<Cur<'a>> {
        if pos > b.len() {
            bail!("{}: offset {} out of bounds", what, pos);
        }
        Ok(Cur { b, pos, what })
    }
    pub fn left(&self) -> usize {
        self.b.len().saturating_sub(self.pos)
    }
    pub fn bytes(&mut self, n: usize) -> Res<&'a [u8]> {
        let end = self.pos.checked_add(n);
        match end.and_then(|e| self.b.get(self.pos..e).map(|s| (s, e))) {
            Some((s, e)) => {
                self.pos = e;
                Ok(s)
            }
            None => bail!("{}: truncated", self.what),
        }
    }
    #[inline]
    pub fn u1(&mut self) -> Res<u8> {
        match *self.bytes(1)? {
            [x] => Ok(x),
            _ => bail!("{}: truncated", self.what),
        }
    }
    pub fn u2(&mut self) -> Res<u16> {
        match *self.bytes(2)? {
            [x, y] => Ok(u16::from_le_bytes([x, y])),
            _ => bail!("{}: truncated", self.what),
        }
    }
    pub fn u4(&mut self) -> Res<u32> {
        match *self.bytes(4)? {
            [x, y, z, w] => Ok(u32::from_le_bytes([x, y, z, w])),
            _ => bail!("{}: truncated", self.what),
        }
    }
    pub fn uleb(&mut self) -> Res<u32> {
        let mut r: u32 = 0;
        for shift in [0u32, 7, 14, 21, 28] {
            let b = self.u1()?;
            if shift == 28 && (b & 0xf0) != 0 {
                bail!("{}: uleb128 too large", self.what);
            }
            r |= u32::from(b & 0x7f) << shift;
            if b & 0x80 == 0 {
                return Ok(r);
            }
        }
        bail!("{}: uleb128 too long", self.what);
    }
    pub fn sleb(&mut self) -> Res<i32> {
        let mut r: u32 = 0;
        for shift in [0u32, 7, 14, 21, 28] {
            let b = self.u1()?;
            // bits past 32 of the fifth byte fall off, as in the VM's reader
            r |= u32::from(b & 0x7f).wrapping_shl(shift);
            if b & 0x80 == 0 {
                if shift < 25 && (b & 0x40) != 0 {
                    r |= u32::MAX.wrapping_shl(shift.saturating_add(7));
                }
                return Ok(i32::from_le_bytes(r.to_le_bytes()));
            }
        }
        bail!("{}: sleb128 too long", self.what);
    }
    /// uleb128p1: NO_INDEX when the stored value is 0
    pub fn ulebp1(&mut self) -> Res<u32> {
        Ok(self.uleb()?.wrapping_sub(1))
    }
}

/// Growable little-endian output buffer.
#[derive(Default)]
pub struct Buf {
    pub v: Vec<u8>,
}

impl Buf {
    pub fn new() -> Buf {
        Buf { v: Vec::new() }
    }
    pub fn len(&self) -> usize {
        self.v.len()
    }
    pub fn is_empty(&self) -> bool {
        self.v.is_empty()
    }
    /// the length as a file offset
    pub fn off(&self) -> Res<u32> {
        to_u32(self.v.len())
    }
    pub fn put(&mut self, b: &[u8]) {
        self.v.extend_from_slice(b);
    }
    pub fn u1(&mut self, x: u8) {
        self.v.push(x);
    }
    pub fn u2(&mut self, x: u16) {
        self.v.extend_from_slice(&x.to_le_bytes());
    }
    pub fn u4(&mut self, x: u32) {
        self.v.extend_from_slice(&x.to_le_bytes());
    }
    pub fn uleb(&mut self, mut x: u32) {
        loop {
            let c = x.to_le_bytes()[0] & 0x7f;
            x >>= 7;
            if x == 0 {
                self.v.push(c);
                return;
            }
            self.v.push(c | 0x80);
        }
    }
    pub fn ulebp1(&mut self, x: u32) {
        self.uleb(x.wrapping_add(1));
    }
    pub fn sleb(&mut self, mut x: i32) {
        loop {
            let c = x.to_le_bytes()[0] & 0x7f;
            x >>= 7;
            if (x == 0 && c & 0x40 == 0) || (x == -1 && c & 0x40 != 0) {
                self.v.push(c);
                return;
            }
            self.v.push(c | 0x80);
        }
    }
    pub fn align4(&mut self) {
        while self.v.len() % 4 != 0 {
            self.v.push(0);
        }
    }
    pub fn set4(&mut self, off: usize, x: u32) -> Res<()> {
        self.set_bytes(off, &x.to_le_bytes())
    }
    /// overwrites bytes that are already there
    pub fn set_bytes(&mut self, off: usize, b: &[u8]) -> Res<()> {
        let end = add(off, b.len())?;
        match self.v.get_mut(off..end) {
            Some(s) => {
                s.copy_from_slice(b); // the range has b.len() bytes
                Ok(())
            }
            None => Err(range_err()),
        }
    }
}

/// SHA-1 (FIPS 180-1)
pub fn sha1(data: &[u8]) -> [u8; 20] {
    // fixed-size arrays walked with constant loop bounds: every index below is in range by construction
    #[allow(clippy::indexing_slicing, clippy::arithmetic_side_effects)]
    fn block(h: &mut [u32; 5], p: &[u8]) {
        let mut w = [0u32; 80];
        for (wi, c) in w.iter_mut().zip(p.chunks_exact(4)) {
            if let [a, b, c, d] = *c {
                *wi = u32::from_be_bytes([a, b, c, d]);
            }
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }
        let (mut a, mut b, mut c, mut d, mut e) = (h[0], h[1], h[2], h[3], h[4]);
        for (i, wi) in w.iter().enumerate() {
            let (f, k) = if i < 20 {
                ((b & c) | (!b & d), 0x5a82_7999u32)
            } else if i < 40 {
                (b ^ c ^ d, 0x6ed9_eba1)
            } else if i < 60 {
                ((b & c) | (b & d) | (c & d), 0x8f1b_bcdc)
            } else {
                (b ^ c ^ d, 0xca62_c1d6)
            };
            let t = a.rotate_left(5).wrapping_add(f).wrapping_add(e).wrapping_add(k).wrapping_add(*wi);
            e = d;
            d = c;
            c = b.rotate_left(30);
            b = a;
            a = t;
        }
        h[0] = h[0].wrapping_add(a);
        h[1] = h[1].wrapping_add(b);
        h[2] = h[2].wrapping_add(c);
        h[3] = h[3].wrapping_add(d);
        h[4] = h[4].wrapping_add(e);
    }
    let mut h = [0x6745_2301u32, 0xefcd_ab89, 0x98ba_dcfe, 0x1032_5476, 0xc3d2_e1f0];
    let mut chunks = data.chunks_exact(64);
    for c in &mut chunks {
        block(&mut h, c);
    }
    // the rest, the 0x80 mark, zeros up to 56 mod 64, the bit length
    let mut tail = chunks.remainder().to_vec();
    tail.push(0x80);
    while tail.len() % 64 != 56 {
        tail.push(0);
    }
    let bits = u64::try_from(data.len()).unwrap_or(u64::MAX).wrapping_mul(8);
    tail.extend_from_slice(&bits.to_be_bytes());
    for c in tail.chunks_exact(64) {
        block(&mut h, c);
    }
    let mut out = [0u8; 20];
    for (o, x) in out.chunks_exact_mut(4).zip(h) {
        o.copy_from_slice(&x.to_be_bytes()); // both are 4 bytes long
    }
    out
}

/// SHA-256 (FIPS 180-4), fed in pieces.
pub struct Sha256 {
    h: [u32; 8],
    /// bytes not yet hashed (fewer than 64)
    buf: Vec<u8>,
    len: u64,
}

const K256: [u32; 64] = [
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe,
    0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da, 0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7,
    0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967, 0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85, 0xa2bfe8a1, 0xa81a664b,
    0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070, 0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
];

impl Default for Sha256 {
    fn default() -> Self {
        Sha256::new()
    }
}

impl Sha256 {
    pub fn new() -> Sha256 {
        Sha256 { h: [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19], buf: Vec::with_capacity(64), len: 0 }
    }
    // fixed-size arrays walked with constant loop bounds: every index below is in range by construction
    #[allow(clippy::indexing_slicing, clippy::arithmetic_side_effects)]
    fn block(h: &mut [u32; 8], p: &[u8]) {
        let mut w = [0u32; 64];
        for (wi, c) in w.iter_mut().zip(p.chunks_exact(4)) {
            if let [a, b, c, d] = *c {
                *wi = u32::from_be_bytes([a, b, c, d]);
            }
        }
        for i in 16..64 {
            let s0 = w[i - 15].rotate_right(7) ^ w[i - 15].rotate_right(18) ^ (w[i - 15] >> 3);
            let s1 = w[i - 2].rotate_right(17) ^ w[i - 2].rotate_right(19) ^ (w[i - 2] >> 10);
            w[i] = w[i - 16].wrapping_add(s0).wrapping_add(w[i - 7]).wrapping_add(s1);
        }
        let mut v = *h;
        for i in 0..64 {
            let s1 = v[4].rotate_right(6) ^ v[4].rotate_right(11) ^ v[4].rotate_right(25);
            let ch = (v[4] & v[5]) ^ (!v[4] & v[6]);
            let t1 = v[7].wrapping_add(s1).wrapping_add(ch).wrapping_add(K256[i]).wrapping_add(w[i]);
            let s0 = v[0].rotate_right(2) ^ v[0].rotate_right(13) ^ v[0].rotate_right(22);
            let maj = (v[0] & v[1]) ^ (v[0] & v[2]) ^ (v[1] & v[2]);
            let t2 = s0.wrapping_add(maj);
            v = [t1.wrapping_add(t2), v[0], v[1], v[2], v[3].wrapping_add(t1), v[4], v[5], v[6]];
        }
        for i in 0..8 {
            h[i] = h[i].wrapping_add(v[i]);
        }
    }
    pub fn put(&mut self, mut data: &[u8]) {
        self.len = self.len.wrapping_add(u64::try_from(data.len()).unwrap_or(u64::MAX));
        if !self.buf.is_empty() {
            let need = 64usize.saturating_sub(self.buf.len()).min(data.len());
            let (head, rest) = data.split_at(need); // need <= data.len()
            self.buf.extend_from_slice(head);
            data = rest;
            if self.buf.len() < 64 {
                return;
            }
            Self::block(&mut self.h, &self.buf);
            self.buf.clear();
        }
        let mut chunks = data.chunks_exact(64);
        for c in &mut chunks {
            Self::block(&mut self.h, c);
        }
        self.buf.extend_from_slice(chunks.remainder());
    }
    /// a number, little-endian
    pub fn n(&mut self, v: u32) {
        self.put(&v.to_le_bytes());
    }
    /// bytes with their length in front, so that two fields never run together
    pub fn bytes(&mut self, b: &[u8]) {
        self.n(u32::try_from(b.len()).unwrap_or(u32::MAX));
        self.put(b);
    }
    pub fn finish(mut self) -> [u8; 32] {
        let bits = self.len.wrapping_mul(8);
        let mut tail = std::mem::take(&mut self.buf);
        tail.push(0x80);
        while tail.len() % 64 != 56 {
            tail.push(0);
        }
        tail.extend_from_slice(&bits.to_be_bytes());
        for c in tail.chunks_exact(64) {
            Self::block(&mut self.h, c);
        }
        let mut out = [0u8; 32];
        for (o, x) in out.chunks_exact_mut(4).zip(self.h) {
            o.copy_from_slice(&x.to_be_bytes()); // both are 4 bytes long
        }
        out
    }
}

pub fn sha256(data: &[u8]) -> [u8; 32] {
    let mut s = Sha256::new();
    s.put(data);
    s.finish()
}

pub fn adler32(data: &[u8]) -> u32 {
    let (mut a, mut b) = (1u32, 0u32);
    // 5552 bytes are the most that cannot overflow 32 bits before the modulo (zlib's NMAX)
    for chunk in data.chunks(5552) {
        for &x in chunk {
            a = a.wrapping_add(u32::from(x));
            b = b.wrapping_add(a);
        }
        a %= 65521;
        b %= 65521;
    }
    (b << 16) | a
}

pub fn fnv(s: &[u8]) -> u32 {
    let mut h = 2166136261u32;
    for &c in s {
        h ^= u32::from(c);
        h = h.wrapping_mul(16777619);
    }
    h
}

pub fn hex(b: &[u8]) -> String {
    use std::fmt::Write;
    let mut s = String::new();
    for x in b {
        let _ = write!(s, "{:02x}", x);
    }
    s
}

/// One UTF-16 unit at the start of a MUTF-8 string (no NUL inside): (unit, the rest), None when malformed or empty.
fn mutf8_next(s: &[u8]) -> Option<(u32, &[u8])> {
    match *s {
        [c, ref rest @ ..] if c != 0 && c < 0x80 => Some((u32::from(c), rest)),
        [c, c1, ref rest @ ..] if c & 0xe0 == 0xc0 && c1 & 0xc0 == 0x80 => Some(((u32::from(c & 0x1f) << 6) | u32::from(c1 & 0x3f), rest)),
        [c, c1, c2, ref rest @ ..] if c & 0xf0 == 0xe0 && c1 & 0xc0 == 0x80 && c2 & 0xc0 == 0x80 => {
            Some(((u32::from(c & 0x0f) << 12) | (u32::from(c1 & 0x3f) << 6) | u32::from(c2 & 0x3f), rest))
        }
        _ => None,
    }
}

/// Number of UTF-16 units of a MUTF-8 string (given without its NUL), None when it is not valid MUTF-8.
pub fn mutf8_units(mut s: &[u8]) -> Option<u32> {
    let mut units = 0u32;
    while !s.is_empty() {
        let (_, rest) = mutf8_next(s)?;
        s = rest;
        units = units.checked_add(1)?;
    }
    Some(units)
}

/// The order of string_ids: by UTF-16 code unit.
pub fn mutf8_cmp(mut a: &[u8], mut b: &[u8]) -> std::cmp::Ordering {
    use std::cmp::Ordering::*;
    loop {
        match (mutf8_next(a), mutf8_next(b)) {
            (None, None) => return Equal,
            (None, Some(_)) => return Less,
            (Some(_), None) => return Greater,
            (Some((ua, ra)), Some((ub, rb))) => {
                if ua != ub {
                    return ua.cmp(&ub);
                }
                a = ra;
                b = rb;
            }
        }
    }
}

/// A field or value type descriptor: `[`* then a primitive letter or `L<name>;` (V only alone, as a return type).
pub fn valid_desc(d: &[u8]) -> bool {
    let dims = d.iter().take_while(|&&c| c == b'[').count();
    if dims > 255 {
        return false;
    }
    match d.get(dims..) {
        Some([b'L', name @ .., b';']) => !name.is_empty() && !name.iter().any(|&c| c == b';' || c == b'[' || c == b'.' || c == 0),
        Some([b'V']) => dims == 0,
        Some([c]) => b"ZBSCIJFD".contains(c),
        _ => false,
    }
}

/// Deterministic hasher for the tool's maps (no per-process seed; iteration order is never used for output anyway).
#[derive(Default, Clone, Copy)]
pub struct Fnv64(u64);
impl std::hash::Hasher for Fnv64 {
    fn finish(&self) -> u64 {
        self.0
    }
    fn write(&mut self, bytes: &[u8]) {
        let mut h = if self.0 == 0 { 0xcbf2_9ce4_8422_2325 } else { self.0 };
        for &b in bytes {
            h ^= u64::from(b);
            h = h.wrapping_mul(0x0000_0100_0000_01b3);
        }
        self.0 = h;
    }
}
pub type FnvBuild = std::hash::BuildHasherDefault<Fnv64>;
pub type Map<K, V> = std::collections::HashMap<K, V, FnvBuild>;

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::indexing_slicing, clippy::arithmetic_side_effects)]
mod tests {
    use super::*;
    #[test]
    fn sha1_vectors() {
        assert_eq!(hex(&sha1(b"abc")), "a9993e364706816aba3e25717850c26c9cd0d89d");
        assert_eq!(hex(&sha1(b"")), "da39a3ee5e6b4b0d3255bfef95601890afd80709");
        assert_eq!(hex(&sha1(b"abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq")), "84983e441c3bd26ebaae4aa1f95129e5e54670f1");
        assert_eq!(hex(&sha1(&[b'a'; 1000])), "291e9a6c66994949b57ba5e650361e98fc36b1ba");
        // lengths around the padding boundary, against the incremental definition (55, 56, 63, 64, 65 bytes)
        assert_eq!(hex(&sha1(&[b'a'; 55])), "c1c8bbdc22796e28c0e15163d20899b65621d65a");
        assert_eq!(hex(&sha1(&[b'a'; 56])), "c2db330f6083854c99d4b5bfb6e8f29f201be699");
        assert_eq!(hex(&sha1(&[b'a'; 64])), "0098ba824b5c16427bd7a1122a5a442a25ec644d");
    }
    #[test]
    fn sha256_vectors() {
        assert_eq!(hex(&sha256(b"abc")), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assert_eq!(hex(&sha256(b"")), "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
        assert_eq!(hex(&sha256(b"abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq")), "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1");
        // fed in uneven pieces, across the block boundary
        let data: Vec<u8> = (0..1000u32).map(|i| (i % 251) as u8).collect();
        let mut s = Sha256::new();
        for c in data.chunks(37) {
            s.put(c);
        }
        assert_eq!(s.finish(), sha256(&data));
        assert_eq!(hex(&sha256(&[b'a'; 1000])), "41edece42d63e8d9bf515a9ba6932e1c20cbc9f5a5d134645adb5db1b9737ea3");
    }
    #[test]
    fn adler_vector() {
        assert_eq!(adler32(b"Wikipedia"), 0x11e60398);
    }
    #[test]
    fn leb_round_trip() {
        for &v in &[0u32, 1, 127, 128, 16383, 16384, 0x0fff_ffff, 0x1000_0000, u32::MAX] {
            let mut b = Buf::new();
            b.uleb(v);
            let mut c = Cur::new(&b.v, 0, "t").unwrap();
            assert_eq!(c.uleb().unwrap(), v);
            assert_eq!(c.left(), 0);
        }
        for &v in &[0i32, 1, -1, 63, 64, -64, -65, 8191, -8192, 0x0800_0000, -0x0800_0001, i32::MAX, i32::MIN] {
            let mut b = Buf::new();
            b.sleb(v);
            let mut c = Cur::new(&b.v, 0, "t").unwrap();
            assert_eq!(c.sleb().unwrap(), v, "{}", v);
            assert_eq!(c.left(), 0);
        }
        assert!(Cur::new(&[0x80, 0x80, 0x80, 0x80, 0x80, 0x01], 0, "t").unwrap().uleb().is_err());
        assert!(Cur::new(&[0x80], 0, "t").unwrap().uleb().is_err());
        assert!(Cur::new(&[0xff, 0xff, 0xff, 0xff, 0x1f], 0, "t").unwrap().uleb().is_err());
    }
    #[test]
    fn mutf8_order() {
        use std::cmp::Ordering::*;
        assert_eq!(mutf8_cmp(b"a", b"b"), Less);
        assert_eq!(mutf8_cmp(b"ab", b"a"), Greater);
        assert_eq!(mutf8_cmp(&[0xc0, 0x80], b"\x01"), Less); // U+0000 sorts before U+0001
        assert_eq!(mutf8_cmp(&[0xed, 0xa0, 0x80], &[0xee, 0x80, 0x80]), Less); // a surrogate unit sorts below U+E000
        assert_eq!(mutf8_units(&[0xe3, 0x81, 0x82, b'x']), Some(2));
        assert_eq!(mutf8_units(&[0xe3, 0x81]), None);
        assert_eq!(mutf8_units(&[0xf0, 0x9f, 0x98, 0x80]), None);
    }
    #[test]
    fn descriptors() {
        for d in ["I", "V", "[I", "[[Ljava/lang/Object;", "La;"] {
            assert!(valid_desc(d.as_bytes()), "{}", d);
        }
        for d in ["", "L", "L;", "[V", "II", "Lfoo", "La;b;", "X", "[", "La.b;"] {
            assert!(!valid_desc(d.as_bytes()), "{}", d);
        }
    }
    #[test]
    fn checked_access() {
        let v = [1u8, 2, 3];
        assert_eq!(v.v(2).unwrap(), 3);
        assert!(v.v(3).is_err());
        assert_eq!(v.span(1, 2).unwrap(), &[2, 3]);
        assert!(v.span(2, 2).is_err());
        assert!(v.span(usize::MAX, 2).is_err());
        assert!(add(u32::MAX, 1).is_err());
        assert!(sub(0usize, 1).is_err());
        assert!(mul(1u64 << 40, 1 << 40).is_err());
        assert!(rd4(&v, 0).is_err());
        assert!(to_u16(65536u32).is_err());
    }
}
