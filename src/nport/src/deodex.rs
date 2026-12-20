//! Deodexer: puts every optimized (odex only) instruction of the app back into its plain form.
//!
//! dexopt replaced field and method references by raw numbers: the byte offset of the field in the object, the slot of
//! the method in the receiver's vtable, an index into the VM's inline table. Taking them back needs the static type of
//! the receiver register, which is found by a type dataflow over each method that has such instructions:
//!
//!   - one type per register before and after every instruction; an instruction's "before" is the join of the "after"
//!     of its predecessors; registers an instruction does not write flow through it, even before it has been analyzed;
//!   - an instruction covered by a try gives its *predecessors* an edge to every handler (the state before it is what
//!     the handler sees);
//!   - an optimized instruction whose receiver is the null constant cannot be resolved; the instructions after it are
//!     reached only if another path leads there.
//!
//! The analysis is the one baksmali/dexlib2 does when it deodexes (the oracle this tool is checked against, class by
//! class): same edges, same join, same order of merging. That matters because the join of two classes decides which
//! class a restored `invoke-virtual` names.
//!
//! What cannot be proven is never guessed: any inconsistency ends the run with "cannot do this one" (exit 10).
//! One documented choice: an optimized instruction that stays unresolved at the end (receiver always null, or the
//! instruction is only reached through such an instruction) is replaced by `throw vReceiver`, as baksmali prints it.
//! The receiver is null there (or the code is dead), so the instruction could only ever have thrown
//! NullPointerException, which is what `throw null` does.
//!
//! `throw` is one code unit, the instruction it stands for was two or three. The VM porter sends a class with such an
//! instruction through text (baksmali, then the smali assembler), and the assembler writes the method as the text
//! says: shorter. So the method is laid out anew here as well (`relayout`): the units after each throw go, and the
//! branches, the tries, the handlers, `outs` and the positions of the debug info follow, by the assembler's rules.
//! What those rules were not measured on is refused (exit 10, the VM porter then does the app): see `relayout` and
//! `text_debug`. Before a method laid out anew is kept, `check_relayout` compares it with the method it came from by
//! instruction number, without the address map the layout was made with.
use crate::bail;
use crate::dexfile::{ACC_PRIVATE, ACC_PUBLIC, ACC_STATIC};
use crate::err::Res;
use crate::hier::{same_package, ClassPath, ClsId, IField, Kind, VEntry};
use crate::model::{untag_off, MCatch, MCode, MTry, Model};
use crate::opcodes::{self as op, info, insn_width, is_payload, op_info, opcode, Fmt};
use crate::trans::{self, DbgEv, DebugPlain};
use crate::util::{add, mul, sub, to_u16, to_u32, us, Get, NO_INDEX};

#[derive(Default, Debug, Clone, Copy)]
pub struct Stats {
    /// methods that had optimized instructions
    pub methods: u32,
    /// instructions put back
    pub restored: u32,
    /// unresolvable instructions replaced by throw
    pub throws: u32,
    /// methods laid out anew because of them
    pub relaid: u32,
    /// type-analysis steps (merges and instruction visits) of the costliest method
    pub max_work: u64,
}

// ---- register types, 4 bytes each ----
#[derive(Clone, Copy, PartialEq, Eq)]
struct T(u32);
const UNKNOWN: T = T(0);
/// never written, or two things that do not go together
const CONFLICT: T = T(1);
/// the constant 0: null, or the number
const NULL: T = T(2);
/// any 32-bit primitive
const PRIM: T = T(3);
const WLO: T = T(4);
const WHI: T = T(5);
const K_SHIFT: u32 = 28;
const K_REF: u32 = 1;
const K_UNINIT: u32 = 2;
const K_UTHIS: u32 = 3;
const CLS_MASK: u32 = (1 << K_SHIFT) - 1;

impl T {
    fn kind(self) -> u32 {
        self.0 >> K_SHIFT
    }
    fn reference(c: ClsId) -> T {
        T((K_REF << K_SHIFT) | (c & CLS_MASK))
    }
    fn uninit(c: ClsId) -> T {
        T((K_UNINIT << K_SHIFT) | (c & CLS_MASK))
    }
    fn uninit_this(c: ClsId) -> T {
        T((K_UTHIS << K_SHIFT) | (c & CLS_MASK))
    }
    fn is_ref(self) -> bool {
        self.kind() == K_REF
    }
    fn is_uninit(self) -> bool {
        self.kind() == K_UNINIT || self.kind() == K_UTHIS
    }
    fn cls(self) -> ClsId {
        self.0 & CLS_MASK
    }
}

struct Bits {
    w: Vec<u64>,
    cnt: usize,
}

impl Bits {
    fn new(n: usize) -> Bits {
        Bits { w: vec![0; (n / 64).saturating_add(1)], cnt: 0 }
    }
    fn get(&self, i: usize) -> bool {
        self.w.get(i / 64).is_some_and(|w| (w >> (i % 64)) & 1 != 0)
    }
    /// a bit past the end is not kept (callers only use bits below the size given to `new`)
    fn set(&mut self, i: usize) {
        if let Some(w) = self.w.get_mut(i / 64) {
            if (*w >> (i % 64)) & 1 == 0 {
                *w |= 1 << (i % 64);
                self.cnt = self.cnt.saturating_add(1);
            }
        }
    }
    fn clear(&mut self, i: usize) {
        if let Some(w) = self.w.get_mut(i / 64) {
            if (*w >> (i % 64)) & 1 != 0 {
                *w &= !(1 << (i % 64));
                self.cnt = self.cnt.saturating_sub(1);
            }
        }
    }
    fn is_empty(&self) -> bool {
        self.cnt == 0
    }
    /// the first set bit at or after `from`
    fn next(&self, from: usize) -> Option<usize> {
        let first = from / 64;
        let mut mask = u64::MAX << (from % 64);
        for (wi, &w) in self.w.iter().enumerate().skip(first) {
            let cur = w & mask;
            if cur != 0 {
                return wi.checked_mul(64)?.checked_add(usize::try_from(cur.trailing_zeros()).ok()?);
            }
            mask = u64::MAX;
        }
        None
    }
}

// ---- the VM's inline table (KitKat, dalvik/vm/InlineNative.cpp gDvmInlineOpsTable): execute-inline's index ----
const STATIC: u8 = 0;
const DIRECT: u8 = 1;
const VIRTUAL: u8 = 2;

struct Inl {
    cls: &'static [u8],
    name: &'static [u8],
    params: &'static [&'static [u8]],
    ret: &'static [u8],
    kind: u8,
}

const fn inl(kind: u8, cls: &'static [u8], name: &'static [u8], params: &'static [&'static [u8]], ret: &'static [u8]) -> Inl {
    Inl { cls, name, params, ret, kind }
}

const STR: &[u8] = b"Ljava/lang/String;";
const MATH: &[u8] = b"Ljava/lang/Math;";
const SMATH: &[u8] = b"Ljava/lang/StrictMath;";
const FLOAT: &[u8] = b"Ljava/lang/Float;";
const DOUBLE: &[u8] = b"Ljava/lang/Double;";

static INLINE: [Inl; 29] = [
    inl(STATIC, b"Lorg/apache/harmony/dalvik/NativeTestTarget;", b"emptyInlineMethod", &[], b"V"),
    inl(VIRTUAL, STR, b"charAt", &[b"I"], b"C"),
    inl(VIRTUAL, STR, b"compareTo", &[STR], b"I"),
    inl(VIRTUAL, STR, b"equals", &[b"Ljava/lang/Object;"], b"Z"),
    inl(DIRECT, STR, b"fastIndexOf", &[b"I", b"I"], b"I"),
    inl(VIRTUAL, STR, b"isEmpty", &[], b"Z"),
    inl(VIRTUAL, STR, b"length", &[], b"I"),
    inl(STATIC, MATH, b"abs", &[b"I"], b"I"),
    inl(STATIC, MATH, b"abs", &[b"J"], b"J"),
    inl(STATIC, MATH, b"abs", &[b"F"], b"F"),
    inl(STATIC, MATH, b"abs", &[b"D"], b"D"),
    inl(STATIC, MATH, b"min", &[b"I", b"I"], b"I"),
    inl(STATIC, MATH, b"max", &[b"I", b"I"], b"I"),
    inl(STATIC, MATH, b"sqrt", &[b"D"], b"D"),
    inl(STATIC, MATH, b"cos", &[b"D"], b"D"),
    inl(STATIC, MATH, b"sin", &[b"D"], b"D"),
    inl(STATIC, FLOAT, b"floatToIntBits", &[b"F"], b"I"),
    inl(STATIC, FLOAT, b"floatToRawIntBits", &[b"F"], b"I"),
    inl(STATIC, FLOAT, b"intBitsToFloat", &[b"I"], b"F"),
    inl(STATIC, DOUBLE, b"doubleToLongBits", &[b"D"], b"J"),
    inl(STATIC, DOUBLE, b"doubleToRawLongBits", &[b"D"], b"J"),
    inl(STATIC, DOUBLE, b"longBitsToDouble", &[b"J"], b"D"),
    inl(STATIC, SMATH, b"abs", &[b"I"], b"I"),
    inl(STATIC, SMATH, b"abs", &[b"J"], b"J"),
    inl(STATIC, SMATH, b"abs", &[b"F"], b"F"),
    inl(STATIC, SMATH, b"abs", &[b"D"], b"D"),
    inl(STATIC, SMATH, b"min", &[b"I", b"I"], b"I"),
    inl(STATIC, SMATH, b"max", &[b"I", b"I"], b"I"),
    inl(STATIC, SMATH, b"sqrt", &[b"D"], b"D"),
];

/// argument words of a method: the receiver if any, plus its parameters
fn arg_words<'x>(receiver: bool, params: impl Iterator<Item = &'x [u8]>) -> u32 {
    params.fold(u32::from(receiver), |n, p| n.saturating_add(desc_words(p)))
}

fn desc_words(d: &[u8]) -> u32 {
    match d.first() {
        Some(b'J') | Some(b'D') => 2,
        _ => 1,
    }
}

#[derive(Clone, Copy)]
enum Resolved {
    None,
    /// class the reference names, class that declares the field, the field
    Field(ClsId, ClsId, IField),
    /// class the reference names, the vtable entry (name and prototype)
    Method(ClsId, VEntry),
    Inline(usize),
    /// only the opcode changes
    Plain,
}

struct Node {
    addr: u32,
    /// current opcode: the original, or what it was restored to
    op: u8,
    orig: u8,
    payload: bool,
    /// an invoke-direct family instruction whose method is <init>
    init: bool,
    res: Resolved,
}

/// Everything shared by the methods of one run.
struct Ctx<'a> {
    m: &'a Model,
    cp: &'a mut ClassPath,
    /// model type index -> class id (+1; 0 = not looked up yet)
    tcls: Vec<u32>,
    /// inline table entries checked against the boot classes: 0 not yet, 1 ok
    inl_ok: [u8; 29],
}

impl Ctx<'_> {
    fn type_cls(&mut self, t: u32) -> Res<ClsId> {
        let c = match self.tcls.get(us(t)) {
            Some(&c) => c,
            None => bail!("type index {} out of range", t),
        };
        if let Some(id) = c.checked_sub(1) {
            return Ok(id);
        }
        let id = self.cp.get(self.m.type_desc(t)?)?;
        self.tcls.put_at(us(t), add(id, 1)?)?;
        Ok(id)
    }

    fn t_of_desc(&mut self, d: &[u8]) -> Res<T> {
        match d.first() {
            Some(b'Z') | Some(b'B') | Some(b'S') | Some(b'C') | Some(b'I') | Some(b'F') => Ok(PRIM),
            Some(b'J') | Some(b'D') => Ok(WLO),
            Some(b'L') | Some(b'[') => Ok(T::reference(self.cp.get(d)?)),
            _ => bail!("a value of type {} cannot be in a register", String::from_utf8_lossy(d)),
        }
    }

    fn t_of_type(&mut self, t: u32) -> Res<T> {
        let m = self.m;
        let d = m.type_desc(t)?;
        match d.first() {
            Some(b'L') | Some(b'[') => Ok(T::reference(self.type_cls(t)?)),
            _ => self.t_of_desc(d),
        }
    }

    /// this.merge(other)
    fn merge(&mut self, this: T, other: T) -> Res<T> {
        if this == other {
            return Ok(this);
        }
        if this == UNKNOWN {
            return Ok(other);
        }
        if other == UNKNOWN {
            return Ok(this);
        }
        if this == CONFLICT || other == CONFLICT {
            return Ok(CONFLICT);
        }
        if (this == NULL && other == PRIM) || (this == PRIM && other == NULL) {
            return Ok(PRIM);
        }
        if this == NULL && other.is_ref() {
            return Ok(other);
        }
        if this.is_ref() && other == NULL {
            return Ok(this);
        }
        if this.is_ref() && other.is_ref() {
            return Ok(T::reference(self.cp.common(this.cls(), other.cls())?));
        }
        Ok(CONFLICT)
    }

    fn name_of(&self, c: ClsId) -> String {
        match self.cp.c(c) {
            Ok(k) => String::from_utf8_lossy(&k.desc).into_owned(),
            Err(_) => "?".to_string(),
        }
    }

    /// a class can use a class that is public or in its package
    fn can_access(&mut self, accessor: ClsId, accessee: ClsId) -> Res<bool> {
        if self.cp.c(accessee)?.kind != Kind::Class {
            bail!("{} is not on the class path", self.name_of(accessee));
        }
        self.cp.load(accessee)?;
        if self.cp.c(accessee)?.access & ACC_PUBLIC != 0 {
            return Ok(true);
        }
        Ok(same_package(&self.cp.c(accessee)?.desc, &self.cp.c(accessor)?.desc))
    }

    fn check_inline(&mut self, idx: usize) -> Res<()> {
        if self.inl_ok.get(idx) == Some(&1) {
            return Ok(());
        }
        let e = INLINE.at(idx)?;
        let mut sig = vec![b'('];
        for p in e.params {
            sig.extend_from_slice(p);
        }
        sig.push(b')');
        sig.extend_from_slice(e.ret);
        let acc = match self.cp.find(e.cls) {
            Some(c) => self.cp.find_declared(c, e.name, &sig)?,
            None => None,
        };
        let kind = match acc {
            Some(a) if a & ACC_STATIC != 0 => STATIC,
            Some(a) if a & ACC_PRIVATE != 0 => DIRECT,
            Some(_) => VIRTUAL,
            None => bail!("inline method {} is not in the boot classes", idx),
        };
        if kind != e.kind {
            bail!("inline method {} is not of the expected kind in the boot classes", idx);
        }
        self.inl_ok.put_at(idx, 1)?;
        Ok(())
    }
}

/// One change to the code of a method, decided by the analysis and applied afterwards.
enum Edit {
    Field { addr: usize, op: u8, ref_cls: ClsId, dex: u32, fidx: u32 },
    Method { addr: usize, op: u8, ref_cls: ClsId, e: VEntry },
    Inline { addr: usize, op: u8, idx: usize },
    Op { addr: usize, op: u8 },
    ObjInit { addr: usize, start: u16 },
    Throw { addr: usize, width: usize, reg: u16 },
}

struct An<'a, 'b> {
    cx: &'a mut Ctx<'b>,
    code: &'a MCode,
    insns: &'a [u16],
    regs: usize,
    /// instructions; nodes are 1..=n, node 0 is the start of the method
    n: usize,
    nodes: Vec<Node>,
    idx_at: Vec<u32>,
    succ: Vec<Vec<u32>>,
    pred: Vec<Vec<u32>>,
    pre: Vec<T>,
    post: Vec<T>,
    analyzed: Bits,
    changed: Bits,
    this_cls: ClsId,
    work: u64,
}

const MAX_CELLS: usize = 8 << 20; // (instructions + 1) * registers: 64 MiB of register types at most
const MAX_WORK: u64 = 400_000_000;

fn is_odex(opc: u8) -> bool {
    op_info(opc).flags & op::ODEX != 0
}

/// the plain opcode for a field of this type, or None when the optimized opcode does not fit the type
fn field_opcode(odex: u8, tc: u8) -> Option<u8> {
    // class of the type: 0 = I/F, 1 = wide, 2 = object, 3 = boolean, 4 = byte, 5 = char, 6 = short (the opcode order)
    let k: u8 = match tc {
        b'I' | b'F' => 0,
        b'J' | b'D' => 1,
        b'L' | b'[' => 2,
        b'Z' => 3,
        b'B' => 4,
        b'C' => 5,
        b'S' => 6,
        _ => return None,
    };
    let cat = if k >= 3 { 0 } else { k }; // the optimized opcodes know 32-bit, wide, object
    let (base, want): (u8, u8) = match odex {
        0xf2 => (0x52, 0), // iget-quick
        0xf3 => (0x52, 1),
        0xf4 => (0x52, 2),
        0xf5 => (0x59, 0), // iput-quick
        0xf6 => (0x59, 1),
        0xf7 => (0x59, 2),
        0xe3 => (0x52, 0), // iget-volatile
        0xe8 => (0x52, 1),
        0xe7 => (0x52, 2),
        0xe4 => (0x59, 0), // iput-volatile
        0xe9 => (0x59, 1),
        0xfc => (0x59, 2),
        0xe5 => (0x60, 0), // sget-volatile
        0xea => (0x60, 1),
        0xfd => (0x60, 2),
        0xe6 => (0x67, 0), // sput-volatile
        0xeb => (0x67, 1),
        0xfe => (0x67, 2),
        _ => return None,
    };
    if cat != want {
        return None;
    }
    base.checked_add(k)
}

impl An<'_, '_> {
    fn node(&self, x: usize) -> Res<&Node> {
        self.nodes.at(x)
    }
    fn unit(&self, x: usize, k: usize) -> Res<u16> {
        self.insns.v(add(us(self.node(x)?.addr), k)?)
    }
    fn flags(&self, x: usize) -> Res<u8> {
        let nd = self.node(x)?;
        Ok(if nd.payload { 0 } else { op_info(nd.op).flags })
    }
    fn fmt(&self, x: usize) -> Res<Fmt> {
        Ok(op_info(self.node(x)?.op).fmt)
    }
    /// register A (the destination of every instruction that writes one)
    fn ra(&self, x: usize) -> Res<usize> {
        let u0 = self.unit(x, 0)?;
        Ok(match self.fmt(x)? {
            Fmt::F12x | Fmt::F11n | Fmt::F22t | Fmt::F22s | Fmt::F22c | Fmt::F22cs => usize::from((u0 >> 8) & 0xf),
            Fmt::F32x => usize::from(self.unit(x, 1)?),
            _ => usize::from(u0 >> 8),
        })
    }
    fn rb(&self, x: usize) -> Res<usize> {
        let u0 = self.unit(x, 0)?;
        Ok(match self.fmt(x)? {
            Fmt::F12x | Fmt::F22t | Fmt::F22s | Fmt::F22c | Fmt::F22cs => usize::from(u0 >> 12),
            Fmt::F22x => usize::from(self.unit(x, 1)?),
            Fmt::F23x | Fmt::F22b => usize::from(self.unit(x, 1)? & 0xff),
            Fmt::F32x => usize::from(self.unit(x, 2)?),
            _ => 0,
        })
    }
    /// (argument word count, first argument register) of an invoke-like instruction
    fn invoke_args(&self, x: usize) -> Res<(u32, usize)> {
        Ok(match self.fmt(x)? {
            Fmt::F35c | Fmt::F35ms | Fmt::F35mi => (u32::from(self.unit(x, 0)? >> 12), usize::from(self.unit(x, 2)? & 0xf)),
            _ => (u32::from(self.unit(x, 0)? >> 8), usize::from(self.unit(x, 2)?)),
        })
    }
    fn where_(&self, x: usize) -> String {
        match self.node(x) {
            Ok(nd) => format!("at code address {} ({})", nd.addr, op_info(nd.orig).name),
            Err(_) => String::new(),
        }
    }
    /// index of (instruction, register) in the type tables
    fn cell(&self, x: usize, r: usize) -> Res<usize> {
        if r >= self.regs {
            bail!("register v{} out of range {}", r, self.where_(x));
        }
        add(mul(x, self.regs)?, r)
    }
    fn pre_of(&self, x: usize, r: usize) -> Res<T> {
        self.pre.v(self.cell(x, r)?)
    }
    fn post_of(&self, x: usize, r: usize) -> Res<T> {
        self.post.v(self.cell(x, r)?)
    }

    // ---- control flow graph ----
    fn node_at(&self, addr: i64) -> Res<usize> {
        let x = usize::try_from(addr).ok().and_then(|a| self.idx_at.get(a)).copied().unwrap_or(0);
        if x == 0 {
            bail!("a branch or handler points at {} which is not an instruction", addr);
        }
        Ok(us(x))
    }

    fn add_edge(&mut self, handlers: &[Option<usize>], todo: &mut Bits, p0: usize, s0: usize) -> Res<()> {
        let p32 = to_u32(p0)?;
        let mut stack: Vec<(usize, bool)> = vec![(s0, false)];
        while let Some((s, is_handler)) = stack.pop() {
            let nd = self.node(s)?;
            if !is_handler && !nd.payload && nd.op == op::MOVE_EXCEPTION {
                bail!("execution can pass into a move-exception at {}", nd.addr);
            }
            let preds = self.pred.at_mut(s)?;
            match preds.binary_search(&p32) {
                Ok(_) => continue,
                Err(at) => preds.insert(at, p32), // binary_search gives a position within 0..=len
            }
            self.succ.at_mut(p0)?.push(to_u32(s)?);
            todo.set(s);
            if let Some(li) = handlers.v(s)? {
                // the state before a throwing instruction is what its handlers see
                let l = self.code.lists.at(li)?;
                let mut hs: Vec<usize> = Vec::with_capacity(l.pairs.len().saturating_add(1));
                for &(_, a) in &l.pairs {
                    hs.push(self.node_at(i64::from(a))?);
                }
                if let Some(a) = l.all {
                    hs.push(self.node_at(i64::from(a))?);
                }
                for h in hs.into_iter().rev() {
                    stack.push((h, true));
                }
            }
        }
        Ok(())
    }

    fn build_cfg(&mut self) -> Res<()> {
        let n = self.n;
        // handlers of each instruction that can throw inside a try
        let mut handlers: Vec<Option<usize>> = vec![None; add(n, 1)?];
        let mut tries = self.code.tries.iter().peekable();
        for x in 1..=n {
            let a = self.node(x)?.addr;
            while tries.peek().is_some_and(|t| t.start.saturating_add(t.count) <= a) {
                tries.next();
            }
            if let Some(t) = tries.peek() {
                if t.start <= a && self.flags(x)? & op::THROW != 0 {
                    handlers.put_at(x, Some(t.list))?;
                }
            }
        }
        let mut todo = Bits::new(add(n, 1)?);
        self.add_edge(&handlers, &mut todo, 0, 1)?;
        while let Some(x) = todo.next(0) {
            todo.clear(x);
            let addr = i64::from(self.node(x)?.addr);
            if self.flags(x)? & op::CONT != 0 {
                if x == n {
                    bail!("execution can continue past the last instruction");
                }
                self.add_edge(&handlers, &mut todo, x, add(x, 1)?)?;
            }
            if self.node(x)?.payload {
                continue;
            }
            let opc = self.node(x)?.op;
            let wide_off = |an: &Self| -> Res<i64> {
                let v = u32::from(an.unit(x, 1)?) | (u32::from(an.unit(x, 2)?) << 16);
                Ok(i64::from(i32::from_le_bytes(v.to_le_bytes())))
            };
            let off: i64 = match self.fmt(x)? {
                Fmt::F10t => i64::from(i8::from_le_bytes([self.unit(x, 0)?.to_le_bytes()[1]])),
                Fmt::F20t | Fmt::F21t | Fmt::F22t => i64::from(i16::from_le_bytes(self.unit(x, 1)?.to_le_bytes())),
                Fmt::F30t | Fmt::F31t => wide_off(self)?,
                _ => continue,
            };
            if opc == op::PACKED_SWITCH || opc == op::SPARSE_SWITCH {
                let p = self.node_at(add(addr, off)?)?;
                let pa = us(self.node(p)?.addr);
                let ident = self.insns.v(pa)?;
                let want = if opc == op::PACKED_SWITCH { 0x0100 } else { 0x0200 };
                if !self.node(p)?.payload || ident != want {
                    bail!("switch at {} has no matching payload", addr);
                }
                let size = usize::from(self.insns.v(add(pa, 1)?)?);
                // targets: after ident, size and first_key (packed), or after ident, size and the keys (sparse)
                let tbase = if opc == op::PACKED_SWITCH { add(pa, 4)? } else { add(add(pa, 2)?, mul(2, size)?)? };
                for i in 0..size {
                    let at = add(tbase, mul(2, i)?)?;
                    let v = u32::from(self.insns.v(at)?) | (u32::from(self.insns.v(add(at, 1)?)?) << 16);
                    let rel = i64::from(i32::from_le_bytes(v.to_le_bytes()));
                    let t = self.node_at(add(addr, rel)?)?;
                    self.add_edge(&handlers, &mut todo, x, t)?;
                }
            } else if opc != op::FILL_ARRAY_DATA {
                let t = self.node_at(add(addr, off)?)?;
                self.add_edge(&handlers, &mut todo, x, t)?;
            }
        }
        Ok(())
    }

    // ---- propagation ----
    fn is_invoke_init(&self, x: usize) -> Res<bool> {
        Ok(self.node(x)?.init && self.flags(x)? & op::INIT != 0)
    }

    /// does the instruction write this register (so that the type before it does not flow through)
    fn sets_register(&self, x: usize, r: usize) -> Res<bool> {
        if x == 0 || self.node(x)?.payload {
            return Ok(false);
        }
        if self.is_invoke_init(x)? {
            // a constructor call turns its uninitialized receiver, and every copy of it, into an initialized reference
            let (_, obj) = self.invoke_args(x)?;
            if obj >= self.regs {
                return Ok(false);
            }
            let pd = self.pre_of(x, obj)?;
            let pr = self.pre_of(x, r)?;
            if pd == UNKNOWN && pr.is_uninit() {
                // the receiver is not known yet: this could be a copy of it, so it does not pass for now
                return Ok(true);
            }
            if !pd.is_uninit() {
                return Ok(false);
            }
            if r == obj {
                return Ok(true);
            }
            return Ok(pd == pr);
        }
        let f = self.flags(x)?;
        if f & op::REG == 0 {
            return Ok(false);
        }
        let a = self.ra(x)?;
        Ok(r == a || (f & op::WIDE != 0 && Some(r) == a.checked_add(1)))
    }

    fn merge_register(&mut self, s: usize, r: usize) -> Res<bool> {
        self.work = self.work.saturating_add(self.pred.at(s)?.len() as u64).saturating_add(1);
        if self.work > MAX_WORK {
            bail!("type analysis of a method does not end");
        }
        let mut merged: Option<T> = None;
        for k in 0..self.pred.at(s)?.len() {
            let p = us(self.pred.at(s)?.v(k)?);
            let pt = self.post_of(p, r)?;
            merged = Some(match merged {
                None => pt,
                Some(mt) => self.cx.merge(pt, mt)?,
            });
        }
        let mt = match merged {
            Some(t) => t,
            None => return Ok(false),
        };
        let c = self.cell(s, r)?;
        if mt == self.pre.v(c)? {
            return Ok(false);
        }
        self.pre.put_at(c, mt)?;
        self.analyzed.clear(s);
        if !self.sets_register(s, r)? {
            self.post.put_at(c, mt)?;
            return Ok(true);
        }
        Ok(false)
    }

    fn prop_succ(&mut self, x: usize, r: usize) -> Res<()> {
        for k in 0..self.succ.at(x)?.len() {
            let s = us(self.succ.at(x)?.v(k)?);
            if self.merge_register(s, r)? {
                self.changed.set(s);
            }
        }
        Ok(())
    }

    /// Sets the type of a register after an instruction and carries the change forward.
    fn set_post(&mut self, x: usize, r: usize, t: T) -> Res<()> {
        let (mut r, mut t) = (r, t);
        loop {
            let c = self.cell(x, r)?;
            if self.post.v(c)? == t {
                return Ok(());
            }
            self.post.put_at(c, t)?;
            self.prop_succ(x, r)?;
            while !self.changed.is_empty() {
                let mut i = self.changed.next(0);
                while let Some(k) = i {
                    self.changed.clear(k);
                    self.prop_succ(k, r)?;
                    i = self.changed.next(add(k, 1)?);
                }
            }
            if t != WLO {
                return Ok(());
            }
            r = add(r, 1)?;
            t = WHI;
        }
    }

    fn set_dest(&mut self, x: usize, t: T) -> Res<()> {
        let a = self.ra(x)?;
        self.set_post(x, a, t)
    }

    // ---- references of the instruction as it is now ----
    fn ref_index(&self, x: usize) -> Res<u32> {
        Ok(u32::from(self.unit(x, 1)?))
    }

    /// the type a move-result after this instruction receives
    fn result_type(&mut self, x: usize) -> Res<T> {
        let m = self.cx.m;
        match self.node(x)?.res {
            Resolved::Method(_, e) => {
                let ret = self.cx.cp.ve_proto(&e)?.0.to_vec();
                self.cx.t_of_desc(&ret)
            }
            Resolved::Inline(i) => self.cx.t_of_desc(INLINE.at(i)?.ret),
            _ => match op_info(self.node(x)?.op).rf {
                op::Ref::Method => {
                    let me = match m.methods.get(us(self.ref_index(x)?)) {
                        Some(me) => me,
                        None => bail!("method index out of range {}", self.where_(x)),
                    };
                    let ret = m.protos.at(us(me.proto))?.ret;
                    self.cx.t_of_type(ret)
                }
                op::Ref::Type => self.cx.t_of_type(self.ref_index(x)?),
                _ => bail!("a move-result follows an instruction that could not be resolved {}", self.where_(x)),
            },
        }
    }

    fn field_type(&mut self, x: usize) -> Res<T> {
        let m = self.cx.m;
        if let Resolved::Field(_, decl, f) = self.node(x)?.res {
            let dex = self.cx.cp.c(decl)?.dex;
            let d = self.cx.cp.field_sig(dex, f.fidx)?.1.to_vec();
            return self.cx.t_of_desc(&d);
        }
        match m.fields.get(us(self.ref_index(x)?)) {
            Some(f) => self.cx.t_of_type(f.typ),
            None => bail!("field index out of range {}", self.where_(x)),
        }
    }

    /// a constructor call on an uninitialized receiver: the receiver and every copy of it become initialized
    fn init_call(&mut self, x: usize, obj: usize) -> Res<()> {
        let u = self.pre_of(x, obj)?;
        if !u.is_uninit() {
            return Ok(());
        }
        self.set_post(x, obj, T::reference(u.cls()))?;
        for i in 0..self.regs {
            if self.post_of(x, i)? == UNKNOWN {
                let p = self.pre_of(x, i)?;
                if p.is_uninit() {
                    let t = if p == u { self.post_of(x, obj)? } else { p };
                    self.set_post(x, i, t)?;
                }
            }
        }
        Ok(())
    }

    // ---- one instruction ----
    /// false: an optimized instruction that cannot be resolved (yet): its receiver is the null constant
    fn analyze(&mut self, x: usize) -> Res<bool> {
        if self.node(x)?.payload {
            return Ok(true);
        }
        let opc = self.node(x)?.op;
        match opc {
            0x01..=0x09 => {
                let t = self.pre_of(x, self.rb(x)?)?;
                self.set_dest(x, t)?;
            }
            0x0a..=0x0c => {
                let prev = match x.checked_sub(1) {
                    Some(p) if p >= 1 && self.flags(p)? & op::RESULT != 0 => p,
                    _ => bail!("move-result does not follow an invoke {}", self.where_(x)),
                };
                let t = self.result_type(prev)?;
                self.set_dest(x, t)?;
            }
            op::MOVE_EXCEPTION => {
                let addr = self.node(x)?.addr;
                let mut exc = UNKNOWN;
                let code = self.code;
                for tr in &code.tries {
                    let l = code.lists.at(tr.list)?;
                    for &(ty, a) in &l.pairs {
                        if a == addr {
                            let t = T::reference(self.cx.type_cls(ty)?);
                            exc = self.cx.merge(t, exc)?;
                        }
                    }
                    if l.all == Some(addr) {
                        exc = T::reference(self.cx.cp.get(b"Ljava/lang/Throwable;")?);
                    }
                }
                if exc == UNKNOWN {
                    bail!("move-exception is not the first instruction of a handler {}", self.where_(x));
                }
                self.set_dest(x, exc)?;
            }
            0x12..=0x15 => {
                let zero = match opc {
                    0x12 => self.unit(x, 0)? >> 12 == 0,
                    0x13 | 0x15 => self.unit(x, 1)? == 0,
                    _ => self.unit(x, 1)? == 0 && self.unit(x, 2)? == 0,
                };
                self.set_dest(x, if zero { NULL } else { PRIM })?;
            }
            0x16..=0x19 => self.set_dest(x, WLO)?,
            0x1a | 0x1b => {
                let c = self.cx.cp.get(b"Ljava/lang/String;")?;
                self.set_dest(x, T::reference(c))?;
            }
            0x1c => {
                let c = self.cx.cp.get(b"Ljava/lang/Class;")?;
                self.set_dest(x, T::reference(c))?;
            }
            0x1f | 0x23 => {
                // check-cast (register A), new-array
                let t = self.cx.t_of_type(self.ref_index(x)?)?;
                self.set_dest(x, t)?;
            }
            0x20 | 0x21 => self.set_dest(x, PRIM)?,
            op::NEW_INSTANCE => {
                let a = self.ra(x)?;
                if self.post_of(x, a)? == UNKNOWN {
                    let t = self.cx.t_of_type(self.ref_index(x)?)?;
                    if !t.is_ref() {
                        bail!("new-instance of a non-class {}", self.where_(x));
                    }
                    self.set_dest(x, T::uninit(t.cls()))?;
                }
            }
            0x2d..=0x31 => self.set_dest(x, PRIM)?,
            0x44 | 0x47..=0x4a => self.set_dest(x, PRIM)?,
            0x45 => {
                // aget-wide: a long[] or double[], or the null constant
                let at = self.pre_of(x, self.rb(x)?)?;
                if at != NULL {
                    let ok = at.is_ref() && {
                        let c = self.cx.cp.c(at.cls())?;
                        c.kind == Kind::Array && c.dims == 1 && matches!(self.cx.cp.c(c.elem)?.desc.first(), Some(b'J') | Some(b'D'))
                    };
                    if !ok {
                        bail!("aget-wide on something that is not a long or double array {}", self.where_(x));
                    }
                }
                self.set_dest(x, WLO)?;
            }
            0x46 => {
                // aget-object: the element type, or null from the null constant
                let at = self.pre_of(x, self.rb(x)?)?;
                if at == NULL {
                    self.set_dest(x, NULL)?;
                } else {
                    if !at.is_ref() || self.cx.cp.c(at.cls())?.kind != Kind::Array {
                        bail!("aget-object on something that is not an array {}", self.where_(x));
                    }
                    let e = self.cx.cp.elem(at.cls())?;
                    if self.cx.cp.c(e)?.kind == Kind::Prim {
                        bail!("aget-object on an array of primitives {}", self.where_(x));
                    }
                    self.set_dest(x, T::reference(e))?;
                }
            }
            0x52..=0x58 | 0x60..=0x66 => {
                let t = self.field_type(x)?;
                self.set_dest(x, t)?;
            }
            op::INVOKE_DIRECT | op::INVOKE_DIRECT_RANGE => {
                if self.is_invoke_init(x)? {
                    let (cnt, obj) = self.invoke_args(x)?;
                    if cnt == 0 {
                        bail!("constructor call without a receiver {}", self.where_(x));
                    }
                    self.init_call(x, obj)?;
                }
            }
            0x7b..=0xe2 => {
                let t = if self.flags(x)? & op::WIDE != 0 { WLO } else { PRIM };
                self.set_dest(x, t)?;
            }
            // everything else that is not optimized writes no register
            _ if !is_odex(opc) => {
                if op_info(opc).fmt == Fmt::None {
                    bail!("unknown opcode {}", self.where_(x));
                }
            }
            // ---- optimized instructions ----
            0xe3..=0xeb | 0xfc..=0xfe => {
                let m = self.cx.m;
                let tc = match m.fields.get(us(self.ref_index(x)?)) {
                    Some(f) => m.type_desc(f.typ)?.first().copied().unwrap_or(0),
                    None => bail!("field index out of range {}", self.where_(x)),
                };
                match field_opcode(opc, tc) {
                    Some(n) => {
                        let nd = self.nodes.at_mut(x)?;
                        nd.op = n;
                        nd.res = Resolved::Plain;
                    }
                    None => bail!("the field type does not fit the instruction {}", self.where_(x)),
                }
                // the plain instruction: a get writes its register with the field's type, a put writes nothing
                if op_info(self.node(x)?.op).flags & op::REG != 0 {
                    let t = self.field_type(x)?;
                    self.set_dest(x, t)?;
                }
            }
            op::RETURN_VOID_BARRIER => {
                let nd = self.nodes.at_mut(x)?;
                nd.op = op::RETURN_VOID;
                nd.res = Resolved::Plain;
            }
            op::INVOKE_OBJECT_INIT_RANGE => {
                let start = self.unit(x, 2)?;
                let is_init = self.node(x)?.init;
                let nd = self.nodes.at_mut(x)?;
                nd.op = if start < 16 { op::INVOKE_DIRECT } else { op::INVOKE_DIRECT_RANGE };
                nd.res = Resolved::Plain;
                // as invoke-direct {vStart}: the receiver is that register in either form
                if is_init {
                    self.init_call(x, usize::from(start))?;
                }
            }
            op::EXECUTE_INLINE | op::EXECUTE_INLINE_RANGE => {
                let idx = usize::from(self.unit(x, 1)?);
                let e = match INLINE.get(idx) {
                    Some(e) => e,
                    None => bail!("inline index {} is not in the table {}", idx, self.where_(x)),
                };
                let (cnt, _) = self.invoke_args(x)?;
                let want = arg_words(e.kind != STATIC, e.params.iter().copied());
                if cnt != want {
                    bail!("inline method {} called with {} argument words, it takes {} {}", idx, cnt, want, self.where_(x));
                }
                self.cx.check_inline(idx)?;
                let range = opc == op::EXECUTE_INLINE_RANGE;
                let nd = self.nodes.at_mut(x)?;
                nd.op = match (e.kind, range) {
                    (STATIC, false) => op::INVOKE_STATIC,
                    (STATIC, true) => op::INVOKE_STATIC_RANGE,
                    (DIRECT, false) => op::INVOKE_DIRECT,
                    (DIRECT, true) => op::INVOKE_DIRECT_RANGE,
                    (_, false) => op::INVOKE_VIRTUAL,
                    (_, true) => op::INVOKE_VIRTUAL_RANGE,
                };
                nd.res = Resolved::Inline(idx);
            }
            0xf2..=0xf7 => return self.quick_field(x),
            0xf8..=0xfb => return self.quick_invoke(x),
            _ => bail!("cannot restore this instruction {}", self.where_(x)),
        }
        Ok(true)
    }

    fn receiver(&mut self, x: usize, r: usize) -> Res<T> {
        let t = self.pre_of(x, r)?;
        if t != NULL && !t.is_ref() && !t.is_uninit() {
            bail!("the receiver v{} is not a reference {}", r, self.where_(x));
        }
        Ok(t)
    }

    fn quick_field(&mut self, x: usize) -> Res<bool> {
        let opc = self.node(x)?.op;
        let off = u32::from(self.unit(x, 1)?);
        let t = self.receiver(x, self.rb(x)?)?;
        if t == NULL {
            return Ok(false);
        }
        let rc = t.cls();
        let (mut decl, mut f) = match self.cx.cp.field_at(rc, off)? {
            Some(v) => v,
            None => bail!("no field at offset {} of {} {}", off, self.cx.name_of(rc), self.where_(x)),
        };
        let mut ref_cls = decl;
        if !self.cx.can_access(self.this_cls, decl)? {
            // the declaring class cannot be named from here: name the field through the first class, from the receiver's
            // type upwards, that can
            let mut fc = rc;
            while !self.cx.can_access(self.this_cls, fc)? {
                fc = match self.cx.cp.sup_of(fc)? {
                    Some(s) => s,
                    None => bail!("no accessible class for the field {}", self.where_(x)),
                };
            }
            match self.cx.cp.field_at(fc, off)? {
                Some((d2, f2)) => {
                    decl = d2;
                    f = f2;
                }
                None => bail!("no accessible class for the field {}", self.where_(x)),
            }
            ref_cls = fc;
        }
        match field_opcode(opc, f.tc) {
            Some(n) => {
                let nd = self.nodes.at_mut(x)?;
                nd.op = n;
                nd.res = Resolved::Field(ref_cls, decl, f);
            }
            None => bail!("the field at offset {} does not fit the instruction {}", off, self.where_(x)),
        }
        // the plain instruction: a get writes its register with the field's type
        if op_info(self.node(x)?.op).flags & op::REG != 0 {
            let t = self.field_type(x)?;
            self.set_dest(x, t)?;
        }
        Ok(true)
    }

    fn quick_invoke(&mut self, x: usize) -> Res<bool> {
        let opc = self.node(x)?.op;
        let is_super = opc == op::INVOKE_SUPER_QUICK || opc == op::INVOKE_SUPER_QUICK_RANGE;
        let range = opc == op::INVOKE_VIRTUAL_QUICK_RANGE || opc == op::INVOKE_SUPER_QUICK_RANGE;
        let vidx = u32::from(self.unit(x, 1)?);
        let (cnt, obj) = self.invoke_args(x)?;
        if cnt == 0 {
            bail!("call without a receiver {}", self.where_(x));
        }
        let t = self.receiver(x, obj)?;
        if t == NULL {
            return Ok(false);
        }
        let rc = t.cls();
        let from = if is_super {
            // invoke-super is about the superclass of the class the method is in
            self.cx.cp.sup_of(self.this_cls)?.unwrap_or(self.this_cls)
        } else {
            rc
        };
        let mut e = match self.cx.cp.vt(from, vidx)? {
            Some(e) => e,
            None => bail!("no method at vtable index {} of {} {}", vidx, self.cx.name_of(from), self.where_(x)),
        };
        let mut ref_cls = e.owner;
        if self.cx.cp.is_interface(e.owner)? == Some(true) {
            ref_cls = rc;
        } else if !is_super && !self.cx.can_access(self.this_cls, e.owner)? {
            let mut mc = rc;
            while !self.cx.can_access(self.this_cls, mc)? {
                mc = match self.cx.cp.sup_of(mc)? {
                    Some(s) => s,
                    None => bail!("no accessible class for the method {}", self.where_(x)),
                };
            }
            e = match self.cx.cp.vt(mc, vidx)? {
                Some(e) => e,
                None => bail!("no accessible class for the method {}", self.where_(x)),
            };
            ref_cls = mc;
        }
        if self.cx.cp.is_unknown(ref_cls) || self.cx.cp.c(ref_cls)?.kind == Kind::Prim {
            bail!("the method cannot be named {}", self.where_(x));
        }
        // the call must fit the method it was resolved to: same number of argument words
        let want = arg_words(true, self.cx.cp.ve_proto(&e)?.1.iter().copied());
        if want != cnt {
            bail!(
                "vtable index {} resolves to a method taking {} argument words, the call passes {} {}",
                vidx,
                want,
                cnt,
                self.where_(x)
            );
        }
        let nd = self.nodes.at_mut(x)?;
        nd.op = match (is_super, range) {
            (false, false) => op::INVOKE_VIRTUAL,
            (false, true) => op::INVOKE_VIRTUAL_RANGE,
            (true, false) => op::INVOKE_SUPER,
            (true, true) => op::INVOKE_SUPER_RANGE,
        };
        nd.res = Resolved::Method(ref_cls, e);
        Ok(true)
    }

    fn run(&mut self, is_static: bool, is_ctor: bool, params: &[u32]) -> Res<()> {
        let m = self.cx.m;
        let mut pwords = usize::from(!is_static);
        for &t in params {
            pwords = add(pwords, us(desc_words(m.type_desc(t)?)))?;
        }
        if pwords > self.regs || pwords != usize::from(self.code.ins) {
            bail!("the method's parameters do not fit its registers");
        }
        let non_param = self.regs.saturating_sub(pwords);
        let mut r = non_param;
        if !is_static {
            let t = if is_ctor { T::uninit_this(self.this_cls) } else { T::reference(self.this_cls) };
            self.set_post(0, r, t)?;
            r = add(r, 1)?;
        }
        for &p in params {
            let t = self.cx.t_of_type(p)?;
            self.set_post(0, r, t)?;
            r = add(r, if t == WLO { 2 } else { 1 })?;
        }
        for i in 0..non_param {
            self.set_post(0, i, CONFLICT)?;
        }
        let size = add(self.n, 1)?;
        let mut todo = Bits::new(size);
        for &s in self.succ.at(0)? {
            todo.set(us(s));
        }
        let mut undone = Bits::new(size);
        loop {
            let mut did = false;
            while !todo.is_empty() {
                let mut i = todo.next(0);
                while let Some(x) = i {
                    todo.clear(x);
                    if !self.analyzed.get(x) {
                        self.work = self.work.saturating_add(1);
                        if self.work > MAX_WORK {
                            bail!("type analysis of a method does not end");
                        }
                        let nd = self.nodes.at_mut(x)?;
                        if is_odex(nd.orig) {
                            // more may be known now than when it was resolved before
                            nd.op = nd.orig;
                            nd.res = Resolved::None;
                        }
                        if self.analyze(x)? {
                            did = true;
                            undone.clear(x);
                            self.analyzed.set(x);
                            for &s in self.succ.at(x)? {
                                todo.set(us(s));
                            }
                        } else {
                            undone.set(x);
                        }
                    }
                    i = todo.next(add(x, 1)?);
                }
            }
            if !did {
                break;
            }
            let mut i = undone.next(0);
            while let Some(x) = i {
                todo.set(x);
                i = undone.next(add(x, 1)?);
            }
        }
        Ok(())
    }

    /// The changes to make, after the analysis has ended.
    fn edits(&mut self, st: &mut Stats) -> Res<Vec<Edit>> {
        let m = self.cx.m;
        let mut out = Vec::new();
        for x in 1..=self.n {
            let (payload, orig, cur, res) = {
                let nd = self.node(x)?;
                (nd.payload, nd.orig, nd.op, nd.res)
            };
            if payload || !is_odex(orig) {
                continue;
            }
            let addr = us(self.node(x)?.addr);
            let ofmt = op_info(orig).fmt;
            if is_odex(cur) {
                // never resolved: the receiver is null on every path, or the instruction is not reached
                match ofmt {
                    Fmt::F10x => out.push(Edit::Op { addr, op: op::RETURN_VOID }),
                    Fmt::F21c | Fmt::F22c => {
                        let tc = match m.fields.get(usize::from(self.unit(x, 1)?)) {
                            Some(f) => m.type_desc(f.typ)?.first().copied().unwrap_or(0),
                            None => bail!("field index out of range {}", self.where_(x)),
                        };
                        match field_opcode(orig, tc) {
                            Some(n) => out.push(Edit::Op { addr, op: n }),
                            None => bail!("the field type does not fit the instruction {}", self.where_(x)),
                        }
                    }
                    Fmt::F3rc => out.push(self.obj_init(x)?),
                    Fmt::F22cs | Fmt::F35ms | Fmt::F35mi | Fmt::F3rms | Fmt::F3rmi => {
                        let reg = match ofmt {
                            Fmt::F22cs => self.unit(x, 0)? >> 12,
                            Fmt::F35ms | Fmt::F35mi => self.unit(x, 2)? & 0xf,
                            _ => self.unit(x, 2)?,
                        };
                        if reg > 255 || usize::from(reg) >= self.regs {
                            bail!("an unresolvable instruction has a receiver register that throw cannot name {}", self.where_(x));
                        }
                        st.throws = st.throws.saturating_add(1);
                        out.push(Edit::Throw { addr, width: ofmt.width(), reg });
                        continue;
                    }
                    _ => bail!("cannot restore this instruction {}", self.where_(x)),
                }
                st.restored = st.restored.saturating_add(1);
                continue;
            }
            match res {
                Resolved::Field(ref_cls, decl, f) => {
                    out.push(Edit::Field { addr, op: cur, ref_cls, dex: self.cx.cp.c(decl)?.dex, fidx: f.fidx });
                }
                Resolved::Method(ref_cls, e) => {
                    let ret = self.cx.cp.ve_proto(&e)?.0.to_vec();
                    self.check_result(x, &ret)?;
                    out.push(Edit::Method { addr, op: cur, ref_cls, e });
                }
                Resolved::Inline(idx) => {
                    self.check_result(x, INLINE.at(idx)?.ret)?;
                    out.push(Edit::Inline { addr, op: cur, idx });
                }
                Resolved::Plain => {
                    if orig == op::INVOKE_OBJECT_INIT_RANGE {
                        out.push(self.obj_init(x)?);
                    } else {
                        out.push(Edit::Op { addr, op: cur });
                    }
                }
                Resolved::None => bail!("cannot restore this instruction {}", self.where_(x)),
            }
            st.restored = st.restored.saturating_add(1);
        }
        Ok(out)
    }

    /// a move-result after a restored call must be of the kind the method returns
    fn check_result(&self, x: usize, ret: &[u8]) -> Res<()> {
        if let Some(next) = self.nodes.get(x.saturating_add(1)) {
            let ok = match (next.payload, next.orig) {
                (false, op::MOVE_RESULT) => matches!(ret.first(), Some(b'Z' | b'B' | b'S' | b'C' | b'I' | b'F')),
                (false, op::MOVE_RESULT_WIDE) => matches!(ret.first(), Some(b'J' | b'D')),
                (false, op::MOVE_RESULT_OBJECT) => matches!(ret.first(), Some(b'L' | b'[')),
                _ => true,
            };
            if !ok {
                bail!("the method resolved for the call does not return what the next instruction takes {}", self.where_(x));
            }
        }
        Ok(())
    }

    /// invoke-object-init/range is `invoke-direct {vC}, Object.<init>` whose opcode byte was replaced: read as a range
    /// instruction its count byte is 0x10 (from the 35c form, register in the low nibble of the third unit) or 1 (from the
    /// range form). Anything else is not something dexopt writes.
    fn obj_init(&self, x: usize) -> Res<Edit> {
        let cnt = self.unit(x, 0)? >> 8;
        let start = self.unit(x, 2)?;
        if !(cnt == 1 || (cnt == 0x10 && start < 16)) || !self.node(x)?.init {
            bail!("unexpected form of invoke-object-init {}", self.where_(x));
        }
        Ok(Edit::ObjInit { addr: us(self.node(x)?.addr), start })
    }
}

fn analyze_method(cx: &mut Ctx, code: &MCode, this_cls: ClsId, is_static: bool, is_ctor: bool, params: &[u32], st: &mut Stats) -> Res<Vec<Edit>> {
    let insns = code.insns.as_slice();
    let m = cx.m;
    // instruction list; node 0 stands for the start of the method
    let mut nodes: Vec<Node> = vec![Node { addr: 0, op: 0, orig: 0, payload: false, init: false, res: Resolved::None }];
    let mut idx_at = vec![0u32; insns.len()];
    let mut at = 0;
    while let Some(&u) = insns.get(at) {
        let w = insn_width(insns, at)?;
        let payload = is_payload(u);
        let o = if payload { 0 } else { opcode(u) };
        let mut init = false;
        if !payload && op_info(o).flags & op::INIT != 0 {
            let me = match insns.get(at.saturating_add(1)).and_then(|&mi| m.methods.get(usize::from(mi))) {
                Some(me) => me,
                None => bail!("method index out of range at {}", at),
            };
            init = m.str_data(me.name)? == b"<init>";
        }
        idx_at.put_at(at, to_u32(nodes.len())?)?;
        nodes.push(Node { addr: to_u32(at)?, op: o, orig: o, payload, init, res: Resolved::None });
        at = add(at, w)?;
    }
    let n = nodes.len().saturating_sub(1);
    let regs = usize::from(code.regs);
    if n == 0 {
        return Ok(Vec::new());
    }
    let size = add(n, 1)?;
    let cells = mul(size, regs)?;
    if cells > MAX_CELLS {
        bail!("a method is too large to analyze ({} instructions, {} registers)", n, regs);
    }
    let mut an = An {
        cx,
        code,
        insns,
        regs,
        n,
        nodes,
        idx_at,
        succ: vec![Vec::new(); size],
        pred: vec![Vec::new(); size],
        pre: vec![UNKNOWN; cells],
        post: vec![UNKNOWN; cells],
        analyzed: Bits::new(size),
        changed: Bits::new(size),
        this_cls,
        work: 0,
    };
    an.build_cfg()?;
    an.run(is_static, is_ctor, params)?;
    st.max_work = st.max_work.max(an.work);
    an.edits(st)
}

fn fit16(v: u32, what: &str) -> Res<u16> {
    match u16::try_from(v) {
        Ok(v) => Ok(v),
        Err(_) => bail!("too many {} to restore the references", what),
    }
}

/// replaces the opcode byte of a code unit
fn with_op(unit: u16, o: u8) -> u16 {
    (unit & 0xff00) | u16::from(o)
}

/// Makes the changes. Answers the instructions that became a throw, in the order of their addresses: (address, width).
fn apply(m: &mut Model, cp: &ClassPath, ci: usize, edits: Vec<Edit>) -> Res<Vec<(usize, usize)>> {
    let mut sites = Vec::new();
    for e in edits {
        // the reference to write, if any
        let (addr, o, idx): (usize, u8, Option<u16>) = match e {
            Edit::Field { addr, op: o, ref_cls, dex, fidx } => {
                let (name, ty) = {
                    let (n, t) = cp.field_sig(dex, fidx)?;
                    (n.to_vec(), t.to_vec())
                };
                let c = m.intern_type(&cp.c(ref_cls)?.desc)?;
                let n = m.intern_str(&name)?;
                let t = m.intern_type(&ty)?;
                (addr, o, Some(fit16(m.intern_field(c, n, t)?, "fields")?))
            }
            Edit::Method { addr, op: o, ref_cls, e } => {
                let name = cp.ve_name(&e)?.to_vec();
                let (ret, params) = {
                    let (r, p) = cp.ve_proto(&e)?;
                    (r.to_vec(), p.iter().map(|x| x.to_vec()).collect::<Vec<_>>())
                };
                let pr: Vec<&[u8]> = params.iter().map(|p| p.as_slice()).collect();
                let c = m.intern_type(&cp.c(ref_cls)?.desc)?;
                let n = m.intern_str(&name)?;
                let p = m.intern_proto(&ret, &pr)?;
                (addr, o, Some(fit16(m.intern_method(c, n, p)?, "methods")?))
            }
            Edit::Inline { addr, op: o, idx } => {
                let il = INLINE.at(idx)?;
                let c = m.intern_type(il.cls)?;
                let n = m.intern_str(il.name)?;
                let p = m.intern_proto(il.ret, il.params)?;
                (addr, o, Some(fit16(m.intern_method(c, n, p)?, "methods")?))
            }
            Edit::Op { addr, op: o } => {
                let ins = &mut m.codes.at_mut(ci)?.insns;
                let u = if o == op::RETURN_VOID { u16::from(o) } else { with_op(ins.v(addr)?, o) };
                ins.put_at(addr, u)?;
                continue;
            }
            Edit::ObjInit { addr, start } => {
                let ins = &mut m.codes.at_mut(ci)?.insns;
                // one argument: {vC} in the 35c form, a range of one otherwise
                let u = if start < 16 { 0x1000 | u16::from(op::INVOKE_DIRECT) } else { 0x0100 | u16::from(op::INVOKE_DIRECT_RANGE) };
                ins.put_at(addr, u)?;
                ins.put_at(add(addr, 2)?, start)?;
                continue;
            }
            Edit::Throw { addr, width, reg } => {
                let ins = &mut m.codes.at_mut(ci)?.insns;
                ins.put_at(addr, (reg << 8) | u16::from(op::THROW_OP))?;
                for k in 1..width {
                    ins.put_at(add(addr, k)?, u16::from(op::NOP))?;
                }
                sites.push((addr, width));
                continue;
            }
        };
        let ins = &mut m.codes.at_mut(ci)?.insns;
        let u = with_op(ins.v(addr)?, o);
        ins.put_at(addr, u)?;
        if let Some(i) = idx {
            ins.put_at(add(addr, 1)?, i)?;
        }
    }
    Ok(sites)
}

// ---- a method with an instruction that became a throw is laid out anew ----

const NO_ADDR: u32 = u32::MAX;

/// The branch offset of the instruction at `at` (not a payload), None when its format has none.
fn branch_off(insns: &[u16], at: usize) -> Res<Option<i64>> {
    let u = insns.v(at)?;
    Ok(match info(u).fmt {
        Fmt::F10t => Some(i64::from(i8::from_le_bytes([u.to_le_bytes()[1]]))),
        Fmt::F20t | Fmt::F21t | Fmt::F22t => Some(i64::from(i16::from_le_bytes(insns.v(add(at, 1)?)?.to_le_bytes()))),
        Fmt::F30t | Fmt::F31t => {
            let v = u32::from(insns.v(add(at, 1)?)?) | (u32::from(insns.v(add(at, 2)?)?) << 16);
            Some(i64::from(i32::from_le_bytes(v.to_le_bytes())))
        }
        _ => None,
    })
}

/// Writes the branch offset of the instruction at `at`; an offset its format cannot hold is refused.
fn set_branch_off(insns: &mut [u16], at: usize, off: i64) -> Res<()> {
    let u = insns.v(at)?;
    match info(u).fmt {
        Fmt::F10t => match i8::try_from(off) {
            Ok(o) => insns.put_at(at, u16::from_le_bytes([opcode(u), o.to_le_bytes()[0]])),
            Err(_) => bail!("a branch does not reach its target after the method is laid out anew"),
        },
        Fmt::F20t | Fmt::F21t | Fmt::F22t => match i16::try_from(off) {
            Ok(o) => insns.put_at(add(at, 1)?, u16::from_le_bytes(o.to_le_bytes())),
            Err(_) => bail!("a branch does not reach its target after the method is laid out anew"),
        },
        Fmt::F30t => match i32::try_from(off) {
            Ok(o) => {
                let [b0, b1, b2, b3] = o.to_le_bytes();
                insns.put_at(add(at, 1)?, u16::from_le_bytes([b0, b1]))?;
                insns.put_at(add(at, 2)?, u16::from_le_bytes([b2, b3]))
            }
            Err(_) => bail!("a branch does not reach its target after the method is laid out anew"),
        },
        _ => bail!("not a branch"),
    }
}

/// The new address of an old one, which must be the start of an instruction (`end`: or the end of the code).
fn moved(map: &[u32], addr: i64, end: bool, what: &str) -> Res<u32> {
    let last = map.len().saturating_sub(1);
    match usize::try_from(addr).ok().and_then(|a| map.get(a).map(|&n| (a, n))) {
        Some((a, n)) if n != NO_ADDR && (end || a < last) => Ok(n),
        _ => bail!("{} at {} is not the start of an instruction of a method that is laid out anew", what, addr),
    }
}

/// `outs` as dexlib2's DexWriter sets it: the most argument words of a method an instruction names (its parameters,
/// and the receiver unless the instruction is invoke-static or invoke-static/range).
fn outs_of(m: &Model, insns: &[u16]) -> Res<u16> {
    let mut best: u32 = 0;
    let mut at = 0;
    while let Some(&u) = insns.get(at) {
        let w = insn_width(insns, at)?;
        if !is_payload(u) && info(u).rf == op::Ref::Method {
            let me = match m.methods.get(usize::from(insns.v(add(at, 1)?)?)) {
                Some(me) => me,
                None => bail!("method index out of range at {}", at),
            };
            let o = opcode(u);
            let mut words = u32::from(!(o == op::INVOKE_STATIC || o == op::INVOKE_STATIC_RANGE));
            for &t in &m.protos.at(us(me.proto))?.params {
                words = add(words, desc_words(m.type_desc(t)?))?;
            }
            best = best.max(words);
        }
        at = add(at, w)?;
    }
    to_u16(best)
}

/// The debug info of a method of a class the VM porter sends through text, when the assembler writes it again as it
/// is: `None` when the method has none. Refused (the VM porter then does the app): an item with anything but line
/// numbers and the prologue end; one whose bytes are not what the assembler's rule gives for its own positions; a
/// header the assembler writes otherwise (the first line, one name slot per parameter); an item with nothing in it
/// (the assembler writes none); a line number before the prologue end at one address (the text has them the other way
/// round).
fn text_debug(m: &Model, code: &MCode, nparams: usize) -> Res<Option<DebugPlain>> {
    if code.debug_own.is_some() {
        bail!("a method was laid out twice");
    }
    if code.debug_off == 0 {
        return Ok(None);
    }
    let (si, raw) = untag_off(code.debug_off);
    if si != 0 {
        bail!("debug info outside the app's own file");
    }
    let mut c = m.src_dex(0)?.cur(raw, "debug info")?;
    let from = c.pos;
    let item = match trans::debug_plain(&mut c)? {
        Some(i) => i,
        None => bail!("debug info with more than line numbers in a class with an instruction that cannot be restored"),
    };
    if trans::debug_plain_bytes(&item)? != c.b.span(from, sub(c.pos, from)?)? {
        bail!("debug info an assembler writes otherwise in a class with an instruction that cannot be restored");
    }
    let first = item.events.iter().find_map(|&(_, e)| if let DbgEv::Line(l) = e { Some(l) } else { None }).unwrap_or(0);
    if item.line_start != first || item.params.len() != nparams {
        bail!("a debug info header an assembler writes otherwise in a class with an instruction that cannot be restored");
    }
    if item.events.is_empty() && item.params.iter().all(|&p| p == NO_INDEX) {
        bail!("empty debug info in a class with an instruction that cannot be restored");
    }
    for w in item.events.windows(2) {
        if let [(a, DbgEv::Line(_)), (b, DbgEv::Prologue)] = *w {
            if a == b {
                bail!("debug info an assembler orders otherwise in a class with an instruction that cannot be restored");
            }
        }
    }
    Ok(Some(item))
}

/// A method of such a class that keeps its code: the assembler keeps its debug info only when every position is the
/// start of an instruction.
fn text_debug_stays(m: &Model, code: &MCode, nparams: usize) -> Res<()> {
    let item = match text_debug(m, code, nparams)? {
        Some(i) => i,
        None => return Ok(()),
    };
    let mut starts = vec![false; code.insns.len()];
    let mut at = 0;
    while at < code.insns.len() {
        starts.put_at(at, true)?;
        at = add(at, insn_width(&code.insns, at)?)?;
    }
    for &(a, _) in &item.events {
        if starts.get(us(a)).copied() != Some(true) {
            bail!("a debug info position inside an instruction in a class with an instruction that cannot be restored");
        }
    }
    Ok(())
}

/// What `relayout` made of a method.
struct Relaid {
    insns: Vec<u16>,
    tries: Vec<MTry>,
    lists: Vec<MCatch>,
    outs: u16,
    debug: Option<DebugPlain>,
}

/// Lays a method out anew after `apply` wrote a throw and nop padding over each instruction of `sites`: the padding
/// goes, everything that holds an address follows. This is what the smali assembler makes of baksmali's text of the
/// method (the VM porter's way with such a class):
///   1. old address -> new address for every instruction start and for the end of the code;
///   2. branches (10t, 20t, 21t, 22t, 30t): the new offset is new[target] - new[self], within the format's range;
///   3. tries: start and end through the map, the handlers (typed and catch-all) through the map;
///   4. `outs` by the writer's rule (`outs_of`): the calls that became a throw no longer count;
///   5. debug info (`debug`: what `text_debug` read): each position through the map, one inside an instruction to the
///      next instruction start (where the text has it); the caller writes it again by the assembler's rule
///      (`trans::debug_plain_bytes`).
///
/// Refused, because no held app shows what the assembler does there, or because it does something else: a switch or
/// array payload, or a switch / fill-array-data instruction, in the method (the assembler aligns payloads anew); a
/// branch target, try bound or handler that is not an instruction start; two tries in a row with the same handlers (the
/// writer joins them); debug info `text_debug` refuses, or a position at or past the end of the code.
fn relayout(m: &Model, code: &MCode, sites: &[(usize, usize)], debug: Option<&DebugPlain>) -> Res<Relaid> {
    let old = code.insns.as_slice();
    let n = old.len();
    // 1. the address map; `slots`: (old address, new address, is a site)
    let mut map = vec![NO_ADDR; add(n, 1)?];
    let mut out: Vec<u16> = Vec::with_capacity(n);
    let mut slots: Vec<(usize, usize, bool)> = Vec::new();
    let mut next_site = sites.iter().copied().peekable();
    let mut at = 0;
    while at < n {
        let u = old.v(at)?;
        map.put_at(at, to_u32(out.len())?)?;
        let w = match next_site.peek() {
            Some(&(a, w)) if a == at => {
                next_site.next();
                // what `apply` wrote: the throw and the padding
                if w < 2 || is_payload(u) || opcode(u) != op::THROW_OP || old.span(add(at, 1)?, sub(w, 1)?)?.iter().any(|&x| x != u16::from(op::NOP)) {
                    bail!("an instruction that cannot be restored is not where it was written");
                }
                slots.push((at, out.len(), true));
                out.push(u);
                w
            }
            _ => {
                if is_payload(u) || info(u).fmt == Fmt::F31t {
                    bail!("a switch or an array payload in a method with an instruction that cannot be restored");
                }
                let w = insn_width(old, at)?;
                slots.push((at, out.len(), false));
                out.extend_from_slice(old.span(at, w)?);
                w
            }
        };
        at = add(at, w)?;
    }
    if at != n || next_site.next().is_some() {
        bail!("an instruction that cannot be restored is not where it was written");
    }
    map.put_at(n, to_u32(out.len())?)?;
    // 2. branches
    for &(oa, na, site) in &slots {
        if site {
            continue;
        }
        if let Some(off) = branch_off(old, oa)? {
            let target = moved(&map, add(i64::try_from(oa).unwrap_or(i64::MAX), off)?, false, "a branch target")?;
            set_branch_off(&mut out, na, sub(i64::from(target), i64::try_from(na).unwrap_or(i64::MAX))?)?;
        }
    }
    // 3. tries and handlers
    let mut lists = Vec::with_capacity(code.lists.len());
    for l in &code.lists {
        let mut pairs = Vec::with_capacity(l.pairs.len());
        for &(t, a) in &l.pairs {
            pairs.push((t, moved(&map, i64::from(a), false, "a catch handler")?));
        }
        let all = match l.all {
            Some(a) => Some(moved(&map, i64::from(a), false, "a catch handler")?),
            None => None,
        };
        lists.push(MCatch { src_off: l.src_off, pairs, all });
    }
    let mut tries: Vec<MTry> = Vec::with_capacity(code.tries.len());
    let mut prev: Option<(u32, usize)> = None;
    for t in &code.tries {
        let end = add(t.start, t.count)?;
        let (ns, ne) = (moved(&map, i64::from(t.start), false, "the start of a try")?, moved(&map, i64::from(end), true, "the end of a try")?);
        let count = sub(ne, ns)?;
        if count == 0 || count > 0xffff {
            bail!("a try of a method that is laid out anew has no length it can be written with");
        }
        if let Some((pend, plist)) = prev {
            let (a, b) = (code.lists.at(plist)?, code.lists.at(t.list)?);
            if pend == t.start && a.pairs == b.pairs && a.all == b.all {
                bail!("two tries in a row with the same handlers in a method with an instruction that cannot be restored");
            }
        }
        prev = Some((end, t.list));
        tries.push(MTry { start: ns, count, list: t.list });
    }
    // 4. outs
    let outs = outs_of(m, &out)?;
    // 5. debug info
    let debug = match debug.cloned() {
        Some(mut item) => {
            for ev in item.events.iter_mut() {
                // the next instruction start at or after the position
                let mut a = us(ev.0);
                if a >= n {
                    bail!("a debug info position past the code of a method with an instruction that cannot be restored");
                }
                while map.v(a)? == NO_ADDR {
                    a = add(a, 1)?;
                }
                ev.0 = map.v(a)?;
            }
            Some(item)
        }
        None => None,
    };
    Ok(Relaid { insns: out, tries, lists, outs, debug })
}

/// One instruction: (address, width).
fn insn_list(insns: &[u16], sites: &[(usize, usize)]) -> Res<Vec<(usize, usize)>> {
    let mut v = Vec::new();
    let mut k = 0;
    let mut at = 0;
    while at < insns.len() {
        let w = match sites.get(k) {
            Some(&(a, w)) if a == at => {
                k = add(k, 1)?;
                w
            }
            _ => insn_width(insns, at)?,
        };
        v.push((at, w));
        at = add(at, w)?;
    }
    Ok(v)
}

/// The number of the instruction that starts at `addr`; the number of instructions for the end of the code.
fn insn_no(list: &[(usize, usize)], len: usize, addr: i64) -> Res<usize> {
    let a = match usize::try_from(addr) {
        Ok(a) => a,
        Err(_) => bail!("the check of a method laid out anew failed: an address before the code"),
    };
    if a == len {
        return Ok(list.len());
    }
    match list.binary_search_by_key(&a, |&(at, _)| at) {
        Ok(i) => Ok(i),
        Err(_) => bail!("the check of a method laid out anew failed: {} is not an instruction", a),
    }
}

/// The check of `relayout`, by instruction number and without its address map: the new method is the old one,
/// instruction for instruction, but for the units behind each throw; every branch reaches the instruction of the same
/// number as before; tries and handlers stand at the same instruction numbers; every debug info position is the
/// instruction that started at or first after the old position, and says what it said. Any difference: the method is
/// not kept (exit 10).
fn check_relayout(m: &Model, code: &MCode, sites: &[(usize, usize)], old_debug: Option<&DebugPlain>, r: &Relaid) -> Res<()> {
    let fail = |what: &str| -> Res<()> { Err(crate::err::Error::cant(format!("the check of a method laid out anew failed: {}", what))) };
    let (old, new) = (code.insns.as_slice(), r.insns.as_slice());
    let (lo, ln) = (insn_list(old, sites)?, insn_list(new, &[])?);
    if lo.len() != ln.len() {
        return fail("another number of instructions");
    }
    let mut site_no = 0usize;
    for (&(oa, ow), &(na, nw)) in lo.iter().zip(ln.iter()) {
        let (ou, nu) = (old.span(oa, ow)?, new.span(na, nw)?);
        if sites.get(site_no).is_some_and(|s| s.0 == oa) {
            site_no = add(site_no, 1)?;
            if nw != 1 || opcode(new.v(na)?) != op::THROW_OP || ou.first() != nu.first() {
                return fail("an instruction that cannot be restored is not one throw");
            }
            continue;
        }
        if ow != nw || is_payload(old.v(oa)?) || is_payload(new.v(na)?) {
            return fail("an instruction changed its width");
        }
        match (branch_off(old, oa)?, branch_off(new, na)?) {
            (None, None) => {
                if ou != nu {
                    return fail("an instruction changed");
                }
            }
            (Some(x), Some(y)) => {
                // the opcode and registers are the same; the target is the same instruction
                let same_head = match info(old.v(oa)?).fmt {
                    Fmt::F10t => opcode(old.v(oa)?) == opcode(new.v(na)?),
                    _ => ou.first() == nu.first(),
                };
                let (ot, nt) = (insn_no(&lo, old.len(), add(i64::try_from(oa).unwrap_or(i64::MAX), x)?)?, insn_no(&ln, new.len(), add(i64::try_from(na).unwrap_or(i64::MAX), y)?)?);
                if !same_head || ot != nt || ot >= lo.len() {
                    return fail("a branch reaches another instruction");
                }
            }
            _ => return fail("an instruction changed"),
        }
    }
    if site_no != sites.len() {
        return fail("not every instruction that cannot be restored was met");
    }
    // tries and handlers
    if code.tries.len() != r.tries.len() {
        return fail("another number of tries");
    }
    for (a, b) in code.tries.iter().zip(r.tries.iter()) {
        let (as_, bs) = (insn_no(&lo, old.len(), i64::from(a.start))?, insn_no(&ln, new.len(), i64::from(b.start))?);
        let (ae, be) = (insn_no(&lo, old.len(), i64::from(add(a.start, a.count)?))?, insn_no(&ln, new.len(), i64::from(add(b.start, b.count)?))?);
        let (la, lb) = (code.lists.at(a.list)?, r.lists.at(b.list)?);
        if as_ != bs || ae != be || as_ >= ae || la.pairs.len() != lb.pairs.len() || la.all.is_some() != lb.all.is_some() {
            return fail("a try covers other instructions");
        }
        let hs = la.pairs.iter().zip(lb.pairs.iter()).map(|(x, y)| (x.0 == y.0, x.1, y.1)).chain(la.all.iter().zip(lb.all.iter()).map(|(&x, &y)| (true, x, y)));
        for (same_type, x, y) in hs {
            let (hx, hy) = (insn_no(&lo, old.len(), i64::from(x))?, insn_no(&ln, new.len(), i64::from(y))?);
            if !same_type || hx != hy || hx >= lo.len() {
                return fail("a handler stands at another instruction");
            }
        }
    }
    // registers: only `outs` may differ, and it is what the instructions of the new method say
    if r.outs != outs_of(m, new)? {
        return fail("outs");
    }
    // debug info
    match (old_debug, &r.debug) {
        (None, None) => {}
        (Some(a), Some(b)) => {
            if a.line_start != b.line_start || a.params != b.params || a.events.len() != b.events.len() {
                return fail("the debug info has another header or length");
            }
            for (&(oa, oe), &(na, ne)) in a.events.iter().zip(b.events.iter()) {
                // the first old instruction that starts at or after the old position
                let first = lo.partition_point(|&(at, _)| at < us(oa));
                if oe != ne || first >= lo.len() || insn_no(&ln, new.len(), i64::from(na))? != first {
                    return fail("a debug info position stands at another instruction");
                }
            }
        }
        _ => return fail("the debug info came or went"),
    }
    Ok(())
}

fn has_odex(insns: &[u16]) -> Res<bool> {
    let mut at = 0;
    while let Some(&u) = insns.get(at) {
        if !is_payload(u) && is_odex(opcode(u)) {
            return Ok(true);
        }
        at = add(at, insn_width(insns, at)?)?;
    }
    Ok(false)
}

/// the error with the class and the method it is about in front
fn named(m: &Model, cls_type: u32, method: u32, mut e: crate::err::Error) -> crate::err::Error {
    let cn = m.type_desc(cls_type).map(|d| String::from_utf8_lossy(d).into_owned()).unwrap_or_default();
    let mn = m.methods.get(us(method)).and_then(|me| m.str_data(me.name).ok()).map(|d| String::from_utf8_lossy(d).into_owned()).unwrap_or_default();
    e.msg = format!("{}->{}: {}", cn, mn, e.msg);
    e
}

/// Restores every optimized instruction of the model. `cp` holds the boot class path followed by the app's own dex.
pub fn deodex(m: &mut Model, cp: &mut ClassPath) -> Res<Stats> {
    let mut st = Stats::default();
    let mut tcls = vec![0u32; m.types.len()];
    let mut inl_ok = [0u8; 29];
    let mut done = vec![false; m.codes.len()];
    for k in 0..m.classes.len() {
        // the code items of this class that were laid out anew
        let mut relaid: Vec<usize> = Vec::new();
        for pass in 0..2 {
            let cnt = {
                let c = m.classes.at(k)?;
                if pass == 0 {
                    c.dm.len()
                } else {
                    c.vm.len()
                }
            };
            for j in 0..cnt {
                let (em, cls_type) = {
                    let c = m.classes.at(k)?;
                    (if pass == 0 { c.dm.v(j)? } else { c.vm.v(j)? }, c.cls)
                };
                let ci = match em.code {
                    Some(ci) => ci,
                    None => continue,
                };
                if done.v(ci)? || !has_odex(&m.codes.at(ci)?.insns)? {
                    continue;
                }
                if m.codes.at(ci)?.users != 1 {
                    bail!("two methods share one piece of optimized code");
                }
                done.put_at(ci, true)?;
                st.methods = st.methods.saturating_add(1);
                let edits = {
                    let mm: &Model = m;
                    let me = mm.methods.v(us(em.idx))?;
                    let mut cx = Ctx { m: mm, cp: &mut *cp, tcls: std::mem::take(&mut tcls), inl_ok };
                    let r = (|| -> Res<Vec<Edit>> {
                        let this_cls = cx.type_cls(cls_type)?;
                        let is_ctor = mm.str_data(me.name)? == b"<init>";
                        let params = &mm.protos.at(us(me.proto))?.params;
                        analyze_method(&mut cx, mm.codes.at(ci)?, this_cls, em.access & ACC_STATIC != 0, is_ctor, params, &mut st)
                    })();
                    tcls = std::mem::take(&mut cx.tcls);
                    inl_ok = cx.inl_ok;
                    match r {
                        Ok(e) => e,
                        Err(e) => return Err(named(mm, cls_type, em.idx, e)),
                    }
                };
                let sites = apply(m, cp, ci, edits)?;
                tcls.resize(m.types.len(), 0);
                if !sites.is_empty() {
                    // the assembler's form of the method (see `relayout`), kept only when the check agrees
                    let made = (|| -> Res<(Relaid, Option<Vec<u8>>)> {
                        let code = m.codes.at(ci)?;
                        let before = text_debug(m, code, m.protos.at(us(m.methods.at(us(em.idx))?.proto))?.params.len())?;
                        let r = relayout(m, code, &sites, before.as_ref())?;
                        check_relayout(m, code, &sites, before.as_ref(), &r)?;
                        let bytes = match &r.debug {
                            Some(d) => Some(trans::debug_plain_bytes(d)?),
                            None => None,
                        };
                        Ok((r, bytes))
                    })();
                    let (r, bytes) = match made {
                        Ok(x) => x,
                        Err(e) => return Err(named(m, cls_type, em.idx, e)),
                    };
                    let c = m.codes.at_mut(ci)?;
                    c.insns = r.insns;
                    c.tries = r.tries;
                    c.lists = r.lists;
                    c.outs = r.outs;
                    c.debug_off = 0;
                    c.debug_own = bytes;
                    st.relaid = st.relaid.saturating_add(1);
                    relaid.push(ci);
                }
            }
        }
        if relaid.is_empty() {
            continue;
        }
        // the VM porter sends the whole class through text: the methods that keep their code must have debug info the
        // assembler writes again as it is
        let c = m.classes.at(k)?;
        for em in c.dm.iter().chain(c.vm.iter()) {
            let ci = match em.code {
                Some(ci) if !relaid.contains(&ci) => ci,
                _ => continue,
            };
            let nparams = m.protos.at(us(m.methods.at(us(em.idx))?.proto))?.params.len();
            if let Err(e) = text_debug_stays(m, m.codes.at(ci)?, nparams) {
                return Err(named(m, c.cls, em.idx, e));
            }
        }
    }
    // nothing optimized may be left
    for c in &m.codes {
        if has_odex(&c.insns)? {
            bail!("an optimized instruction was left behind");
        }
    }
    Ok(st)
}
