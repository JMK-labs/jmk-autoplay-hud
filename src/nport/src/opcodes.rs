//! The Dalvik opcode list of KitKat (API 19), with the optimized (odex only) opcodes.
//! optable.in holds the facts of that list (value, name, format, flags); it was produced from, and is checked against,
//! dexlib2 2.5.2's table by test/Oracle.java `opcodes` (test/check-opcodes.sh).
use crate::bail;
use crate::err::Res;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Fmt {
    None,
    F10x,
    F12x,
    F11n,
    F11x,
    F10t,
    F20t,
    F20bc,
    F22x,
    F21t,
    F21s,
    F21ih,
    F21lh,
    F21c,
    F23x,
    F22b,
    F22t,
    F22s,
    F22c,
    F22cs,
    F30t,
    F32x,
    F31i,
    F31t,
    F31c,
    F35c,
    F35ms,
    F35mi,
    F3rc,
    F3rms,
    F3rmi,
    F51l,
}

impl Fmt {
    /// code units
    pub fn width(self) -> usize {
        use Fmt::*;
        match self {
            None => 0,
            F10x | F12x | F11n | F11x | F10t => 1,
            F20t | F20bc | F22x | F21t | F21s | F21ih | F21lh | F21c | F23x | F22b | F22t | F22s | F22c | F22cs => 2,
            F30t | F32x | F31i | F31t | F31c | F35c | F35ms | F35mi | F3rc | F3rms | F3rmi => 3,
            F51l => 5,
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Ref {
    None,
    Str,
    Type,
    Field,
    Method,
}

/// can throw: its pre-state reaches the handlers of an enclosing try
pub const THROW: u8 = 1;
/// execution can continue to the next instruction
pub const CONT: u8 = 2;
/// a move-result may follow
pub const RESULT: u8 = 4;
/// writes register A
pub const REG: u8 = 8;
/// ... and A+1
pub const WIDE: u8 = 16;
/// optimized opcode, not valid in a plain dex
pub const ODEX: u8 = 32;
/// can initialize a new-instance reference (invoke-direct family)
pub const INIT: u8 = 64;

#[derive(Clone, Copy)]
pub struct OpInfo {
    pub name: &'static str,
    pub fmt: Fmt,
    pub flags: u8,
    pub rf: Ref,
}

const fn op(name: &'static str, fmt: Fmt, flags: u8, rf: Ref) -> OpInfo {
    OpInfo { name, fmt, flags, rf }
}

pub static OPS: [OpInfo; 256] = include!("optable.in");

pub const NOP: u8 = 0x00;
pub const MOVE_RESULT: u8 = 0x0a;
pub const MOVE_RESULT_WIDE: u8 = 0x0b;
pub const MOVE_RESULT_OBJECT: u8 = 0x0c;
pub const MOVE_EXCEPTION: u8 = 0x0d;
pub const RETURN_VOID: u8 = 0x0e;
pub const NEW_INSTANCE: u8 = 0x22;
pub const FILLED_NEW_ARRAY: u8 = 0x24;
pub const FILLED_NEW_ARRAY_RANGE: u8 = 0x25;
pub const FILL_ARRAY_DATA: u8 = 0x26;
pub const THROW_OP: u8 = 0x27;
pub const PACKED_SWITCH: u8 = 0x2b;
pub const SPARSE_SWITCH: u8 = 0x2c;
pub const INVOKE_VIRTUAL: u8 = 0x6e;
pub const INVOKE_SUPER: u8 = 0x6f;
pub const INVOKE_DIRECT: u8 = 0x70;
pub const INVOKE_STATIC: u8 = 0x71;
pub const INVOKE_VIRTUAL_RANGE: u8 = 0x74;
pub const INVOKE_SUPER_RANGE: u8 = 0x75;
pub const INVOKE_DIRECT_RANGE: u8 = 0x76;
pub const INVOKE_STATIC_RANGE: u8 = 0x77;
pub const THROW_VERIFICATION_ERROR: u8 = 0xed;
pub const EXECUTE_INLINE: u8 = 0xee;
pub const EXECUTE_INLINE_RANGE: u8 = 0xef;
pub const INVOKE_OBJECT_INIT_RANGE: u8 = 0xf0;
pub const RETURN_VOID_BARRIER: u8 = 0xf1;
pub const INVOKE_VIRTUAL_QUICK: u8 = 0xf8;
pub const INVOKE_VIRTUAL_QUICK_RANGE: u8 = 0xf9;
pub const INVOKE_SUPER_QUICK: u8 = 0xfa;
pub const INVOKE_SUPER_QUICK_RANGE: u8 = 0xfb;

/// the table entry of an opcode
#[inline]
pub fn op_info(opc: u8) -> &'static OpInfo {
    // the table has 256 entries and the index is a byte
    #[allow(clippy::indexing_slicing)]
    &OPS[opc as usize]
}

/// the opcode of a code unit (its low byte)
#[inline]
pub fn opcode(unit: u16) -> u8 {
    unit.to_le_bytes()[0]
}

#[inline]
pub fn info(unit: u16) -> &'static OpInfo {
    op_info(opcode(unit))
}

/// true when the code unit starts a switch or array payload
#[inline]
pub fn is_payload(unit: u16) -> bool {
    (unit & 0xff) == 0 && (1..=3).contains(&(unit >> 8))
}

/// Width in code units of the instruction (or payload) at insns[at]; fails when it is unknown or runs past the end.
pub fn insn_width(insns: &[u16], at: usize) -> Res<usize> {
    let unit = match insns.get(at) {
        Some(&u) => u,
        None => bail!("instruction offset {} out of range", at),
    };
    let left = insns.len().saturating_sub(at);
    let w: u64 = if is_payload(unit) {
        let size = match insns.get(at.saturating_add(1)) {
            Some(&s) => u64::from(s),
            None => bail!("payload truncated at {}", at),
        };
        match unit >> 8 {
            // packed-switch: ident, size, first_key(2), targets(2 each); all sums are far below 2^64
            1 => size.saturating_mul(2).saturating_add(4),
            // sparse-switch: ident, size, keys(2 each), targets(2 each)
            2 => size.saturating_mul(4).saturating_add(2),
            _ => {
                // fill-array-data: ident, element_width, size(2), data
                let (lo, hi) = match (insns.get(at.saturating_add(2)), insns.get(at.saturating_add(3))) {
                    (Some(&lo), Some(&hi)) => (u64::from(lo), u64::from(hi)),
                    _ => bail!("payload truncated at {}", at),
                };
                let count = lo | (hi << 16);
                (count.saturating_mul(size).saturating_add(1) / 2).saturating_add(4)
            }
        }
    } else {
        let w = info(unit).fmt.width();
        if w == 0 {
            bail!("unknown opcode 0x{:02x} at {}", unit & 0xff, at);
        }
        w as u64
    };
    match usize::try_from(w) {
        Ok(w) if w <= left => Ok(w),
        _ => bail!("instruction at {} runs past the end of the code", at),
    }
}
