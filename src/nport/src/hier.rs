//! Class table of the boot class path plus the app: instance field offsets, vtables and the reference-type join.
//!
//! Layout rules are those of KitKat Dalvik's class linker (public AOSP, dalvik/vm/oo/Class.cpp, as dexopt runs it):
//!   - instance fields: an object starts with 8 header bytes; a class's own fields follow its superclass's object size;
//!     reference fields first, then one 32-bit field if needed to reach 8-byte alignment, then 64-bit fields, then the
//!     rest; fields move by the linker's swap-with-the-last-candidate rule, so the order is not simply "sorted".
//!   - vtable: the superclass's table, each own virtual method replacing the first slot with the same name and prototype
//!     or appended; then one appended "Miranda" slot per interface method the table does not have yet.
//!
//! Two points where Dalvik releases differ, and where no file on hand could settle which rule the car's dexopt used, are
//! not guessed: a class whose vtable would differ between the rules is marked `vt_div` and never used to resolve an index
//! (the caller gives up on the app, exit 10). See "package-private overrides" and "Miranda order" below.
use crate::bail;
use crate::dexfile::{tl_items, DexFile, ACC_ABSTRACT, ACC_INTERFACE, ACC_PROTECTED, ACC_PUBLIC};
use crate::err::Res;
use crate::util::{add, fnv, sub, to_u32, us, Cur, Get, Map, NO_INDEX};
use std::rc::Rc;

pub type ClsId = u32;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Kind {
    /// defined by a file of the class path
    Class,
    /// a class type no file of the class path defines
    Unres,
    Array,
    Prim,
}

#[derive(Clone, Copy, Debug)]
pub struct VEntry {
    /// where the method is declared (index into ClassPath.dex) and its method_ids index there
    pub dex: u32,
    pub midx: u32,
    /// the class a reference names: the declaring class, or for a Miranda slot the class that got the slot
    pub owner: ClsId,
    pub access: u32,
    nhash: u32,
}

#[derive(Clone, Copy, Debug)]
pub struct IField {
    /// field_ids index in the owner's dex
    pub fidx: u32,
    /// byte offset in an instance
    pub off: u32,
    /// first char of the type descriptor
    pub tc: u8,
}

#[derive(Clone, Copy)]
struct VMeth {
    midx: u32,
    access: u32,
    nhash: u32,
}

pub struct Cls {
    pub desc: Rc<[u8]>,
    pub kind: Kind,
    loaded: bool,
    /// 0 not yet, 1 in progress, 2 linked, 3 cannot be linked (an ancestor or interface is not on the class path)
    link: u8,
    /// interface closure: 0 not yet, 1 in progress, 2 done
    ifs: u8,
    ifs_full: bool,
    /// the vtable would differ under a Dalvik rule this tool could not settle: never used to resolve
    pub vt_div: bool,
    pub dex: u32,
    def: u32,
    pub access: u32,
    pub sup: Option<ClsId>,
    pub ifaces: Vec<ClsId>,
    /// arrays: the base element type and the dimensions
    pub elem: ClsId,
    pub dims: u32,
    /// own instance fields
    pub ifields: Vec<IField>,
    pub obj_size: u32,
    vms: Vec<VMeth>,
    pub vt: Rc<Vec<VEntry>>,
    allifs: Vec<ClsId>,
    iftable: Vec<ClsId>,
}

pub struct ClassPath {
    pub dex: Vec<DexFile>,
    cls: Vec<Cls>,
    map: Map<Rc<[u8]>, ClsId>,
    object: Option<ClsId>,
    unknown: Option<ClsId>,
    /// true: a method does not override a package-private one of another package (the other Dalvik rule; for experiments)
    pub pkgpriv_check: bool,
    /// classes laid out so far whose own vtable depends on an unsettled rule (they are refused when used to resolve)
    pub ndiv: u32,
    /// the first few of them, for the log
    pub div_names: Vec<String>,
}

/// the most classes that may wait on one another while a hierarchy is worked through
const MAX_DEPTH: usize = 400;
const MAX_CHAIN: usize = 512;
pub const UNKNOWN_DESC: &[u8] = b"Ujava/lang/Object;";

pub fn same_package(d1: &[u8], d2: &[u8]) -> bool {
    let p1 = d1.iter().rposition(|&c| c == b'/');
    let p2 = d2.iter().rposition(|&c| c == b'/');
    match (p1, p2) {
        (None, None) => true,
        (Some(a), Some(b)) => d1.get(..a) == d2.get(..b),
        _ => false,
    }
}

struct ClassData<'a> {
    nsf: u32,
    nif: u32,
    ndm: u32,
    nvm: u32,
    c: Cur<'a>,
}

fn class_data(d: &DexFile, def: u32) -> Res<Option<ClassData<'_>>> {
    let cd = d.class_def(def)?;
    if cd.class_data_off == 0 {
        return Ok(None);
    }
    let mut c = d.cur(cd.class_data_off, "class_data")?;
    let (nsf, nif, ndm, nvm) = (c.uleb()?, c.uleb()?, c.uleb()?, c.uleb()?);
    let left = c.left();
    if us(nsf) > left || us(nif) > left || us(ndm) > left || us(nvm) > left {
        bail!("{}: class_data counts out of bounds", d.name);
    }
    Ok(Some(ClassData { nsf, nif, ndm, nvm, c }))
}

fn is_ref(tc: u8) -> bool {
    tc == b'[' || tc == b'L'
}
fn is_wide(tc: u8) -> bool {
    tc == b'J' || tc == b'D'
}

/// Dalvik's computeFieldOffsets: f[] in class_data order on entry. Returns the object size.
/// `jj` is one past the next candidate to swap in from the back; `f.swap(i, jj)` is only reached with i < jj < f.len().
fn layout_fields(f: &mut [IField], start: u32) -> Res<u32> {
    let n = f.len();
    let mut off = start;
    let mut i = 0usize;
    let mut jj = n;
    // references first
    while i < n {
        let mut c = f.at(i)?.tc;
        if !is_ref(c) {
            while jj > i.saturating_add(1) {
                jj = sub(jj, 1)?;
                if is_ref(f.at(jj)?.tc) {
                    f.swap(i, jj);
                    c = f.at(i)?.tc;
                    break;
                }
            }
        }
        if !is_ref(c) {
            break;
        }
        f.at_mut(i)?.off = off;
        off = add(off, 4)?;
        i = add(i, 1)?;
    }
    // one 32-bit field, or padding, to reach 8-byte alignment before the 64-bit fields
    if i != n && (off & 4) != 0 {
        if !is_wide(f.at(i)?.tc) {
            f.at_mut(i)?.off = off;
            off = add(off, 4)?;
            i = add(i, 1)?;
        } else {
            let mut found = false;
            jj = n;
            while jj > i.saturating_add(1) {
                jj = sub(jj, 1)?;
                if !is_wide(f.at(jj)?.tc) {
                    f.swap(i, jj);
                    f.at_mut(i)?.off = off;
                    off = add(off, 4)?;
                    found = true;
                    i = add(i, 1)?;
                    break;
                }
            }
            if !found {
                off = add(off, 4)?; // padding
            }
        }
    }
    // 64-bit fields, then the rest
    jj = n;
    while i < n {
        let mut c = f.at(i)?.tc;
        if !is_wide(c) {
            while jj > i.saturating_add(1) {
                jj = sub(jj, 1)?;
                if is_wide(f.at(jj)?.tc) {
                    f.swap(i, jj);
                    c = f.at(i)?.tc;
                    break;
                }
            }
        }
        f.at_mut(i)?.off = off;
        off = add(off, if is_wide(c) { 8 } else { 4 })?;
        i = add(i, 1)?;
    }
    if off > (1 << 28) {
        bail!("object too large");
    }
    Ok(off)
}

impl Default for ClassPath {
    fn default() -> Self {
        Self::new()
    }
}

impl ClassPath {
    pub fn new() -> ClassPath {
        ClassPath { dex: Vec::new(), cls: Vec::new(), map: Map::default(), object: None, unknown: None, pkgpriv_check: false, ndiv: 0, div_names: Vec::new() }
    }

    pub fn count(&self) -> usize {
        self.cls.len()
    }

    #[inline]
    pub fn c(&self, id: ClsId) -> Res<&Cls> {
        self.cls.at(us(id))
    }

    #[inline]
    fn cm(&mut self, id: ClsId) -> Res<&mut Cls> {
        self.cls.at_mut(us(id))
    }

    #[inline]
    pub fn dexf(&self, di: u32) -> Res<&DexFile> {
        self.dex.at(us(di))
    }

    fn new_cls(&mut self, desc: &[u8], kind: Kind) -> Res<ClsId> {
        if self.cls.len() >= (1 << 26) {
            bail!("too many classes");
        }
        let d: Rc<[u8]> = Rc::from(desc);
        let id: ClsId = to_u32(self.cls.len())?;
        self.cls.push(Cls {
            desc: d.clone(),
            kind,
            loaded: false,
            link: 0,
            ifs: 0,
            ifs_full: false,
            vt_div: false,
            dex: 0,
            def: 0,
            access: 0,
            sup: None,
            ifaces: Vec::new(),
            elem: 0,
            dims: 0,
            ifields: Vec::new(),
            obj_size: 0,
            vms: Vec::new(),
            vt: Rc::new(Vec::new()),
            allifs: Vec::new(),
            iftable: Vec::new(),
        });
        self.map.insert(d, id);
        Ok(id)
    }

    /// Adds a file to the class path. Order matters: the first definition of a descriptor wins, as in the VM.
    pub fn add_dex(&mut self, d: DexFile) -> Res<u32> {
        let di = to_u32(self.dex.len())?;
        for i in 0..d.nclass {
            let cd = d.class_def(i)?;
            let desc = d.type_desc(cd.cls)?;
            if desc.first() != Some(&b'L') || desc.last() != Some(&b';') || desc.len() < 3 {
                bail!("{}: class_def {} is not a class type", d.name, i);
            }
            if let Some(&old) = self.map.get(desc) {
                if self.c(old)?.kind == Kind::Class {
                    continue; // an earlier class path entry defines it
                }
                bail!("class table used before it was complete");
            }
            let id = self.new_cls(desc, Kind::Class)?;
            let c = self.cm(id)?;
            c.dex = di;
            c.def = i;
            c.access = cd.access;
        }
        self.dex.push(d);
        Ok(di)
    }

    pub fn find(&self, desc: &[u8]) -> Option<ClsId> {
        self.map.get(desc).copied()
    }

    /// The type with this descriptor (interned).
    pub fn get(&mut self, desc: &[u8]) -> Res<ClsId> {
        if let Some(id) = self.find(desc) {
            return Ok(id);
        }
        match desc.first() {
            Some(b'[') => {
                let dims = desc.iter().take_while(|&&c| c == b'[').count();
                if dims > 255 || dims == desc.len() {
                    bail!("bad array descriptor");
                }
                let elem = self.get(desc.tail(dims)?)?;
                let id = self.new_cls(desc, Kind::Array)?;
                self.cm(id)?.elem = elem;
                self.cm(id)?.dims = to_u32(dims)?;
                Ok(id)
            }
            Some(b'L') => {
                if desc.len() < 3 || desc.last() != Some(&b';') {
                    bail!("bad class descriptor");
                }
                self.new_cls(desc, Kind::Unres) // not on the class path
            }
            Some(c) if desc.len() == 1 && b"ZBSCIJFDV".contains(c) => self.new_cls(desc, Kind::Prim),
            _ => bail!("bad type descriptor"),
        }
    }

    pub fn object(&mut self) -> Res<ClsId> {
        if let Some(o) = self.object {
            return Ok(o);
        }
        let o = match self.find(b"Ljava/lang/Object;") {
            Some(o) if self.c(o)?.kind == Kind::Class => o,
            _ => bail!("java.lang.Object is not on the class path"),
        };
        if !self.link(o)? {
            bail!("java.lang.Object cannot be linked");
        }
        if self.c(o)?.sup.is_some() {
            bail!("java.lang.Object has a superclass");
        }
        self.object = Some(o);
        Ok(o)
    }

    /// The join of classes whose relation cannot be known (one of them, or an ancestor, is not on the class path): a
    /// reference that answers for Object's methods only. Its descriptor is not a valid one, so it can never be written out.
    pub fn unknown(&mut self) -> Res<ClsId> {
        if let Some(u) = self.unknown {
            return Ok(u);
        }
        let u = self.new_cls(UNKNOWN_DESC, Kind::Unres)?;
        self.unknown = Some(u);
        Ok(u)
    }

    pub fn is_unknown(&self, id: ClsId) -> bool {
        self.unknown == Some(id)
    }

    /// the superclass of a class of the class path (None for Object)
    pub fn sup_of(&mut self, id: ClsId) -> Res<Option<ClsId>> {
        self.load(id)?;
        Ok(self.c(id)?.sup)
    }

    pub fn array_of(&mut self, base: ClsId, dims: u32) -> Res<ClsId> {
        let (base, dims) = {
            let b = self.c(base)?;
            if b.kind == Kind::Array {
                (b.elem, add(dims, b.dims)?)
            } else {
                (base, dims)
            }
        };
        if dims == 0 || dims > 255 {
            bail!("bad array dimensions");
        }
        let mut d = vec![b'['; us(dims)];
        d.extend_from_slice(&self.c(base)?.desc);
        self.get(&d)
    }

    /// immediate element type of an array type
    pub fn elem(&mut self, arr: ClsId) -> Res<ClsId> {
        let (e, dims) = (self.c(arr)?.elem, self.c(arr)?.dims);
        if dims > 1 {
            self.array_of(e, sub(dims, 1)?)
        } else {
            Ok(e)
        }
    }

    /// Reads the superclass and the declared interfaces of a class.
    pub fn load(&mut self, id: ClsId) -> Res<()> {
        let (di, def) = {
            let c = self.c(id)?;
            if c.loaded || c.kind != Kind::Class {
                return Ok(());
            }
            (c.dex, c.def)
        };
        let cd = self.dexf(di)?.class_def(def)?;
        let sup_desc: Option<Vec<u8>> = if cd.sup != NO_INDEX { Some(self.dexf(di)?.type_desc(cd.sup)?.to_vec()) } else { None };
        let mut if_descs: Vec<Vec<u8>> = Vec::new();
        {
            let d = self.dexf(di)?;
            let raw = d.typelist(cd.ifaces_off)?;
            if raw.len() / 2 > 4096 {
                bail!("too many interfaces");
            }
            for t in tl_items(raw) {
                if_descs.push(d.type_desc(t)?.to_vec());
            }
        }
        let sup = match sup_desc {
            Some(s) => {
                let sid = self.get(&s)?;
                if matches!(self.c(sid)?.kind, Kind::Array | Kind::Prim) {
                    bail!("a superclass is not a class");
                }
                Some(sid)
            }
            None => None,
        };
        let mut ifaces = Vec::with_capacity(if_descs.len());
        for s in &if_descs {
            let iid = self.get(s)?;
            if matches!(self.c(iid)?.kind, Kind::Array | Kind::Prim) {
                bail!("an interface is not a class");
            }
            ifaces.push(iid);
        }
        let c = self.cm(id)?;
        c.access = cd.access;
        c.sup = sup;
        c.ifaces = ifaces;
        c.loaded = true;
        Ok(())
    }

    /// Some(true/false), or None when the class is not on the class path
    pub fn is_interface(&mut self, id: ClsId) -> Res<Option<bool>> {
        match self.c(id)?.kind {
            Kind::Unres => Ok(None),
            Kind::Class => {
                self.load(id)?;
                Ok(Some(self.c(id)?.access & ACC_INTERFACE != 0))
            }
            _ => Ok(Some(false)),
        }
    }

    // ---- method signatures across dex files ----
    fn m_name(&self, dex: u32, midx: u32) -> Res<&[u8]> {
        let d = self.dexf(dex)?;
        let (_, _, n) = d.method(midx)?;
        d.str(n)
    }

    pub fn ve_name(&self, e: &VEntry) -> Res<&[u8]> {
        self.m_name(e.dex, e.midx)
    }

    /// (return type descriptor, parameter descriptors) of a vtable entry
    pub fn ve_proto(&self, e: &VEntry) -> Res<(&[u8], Vec<&[u8]>)> {
        let d = self.dexf(e.dex)?;
        let (_, p, _) = d.method(e.midx)?;
        let (_, rt, po) = d.proto(p)?;
        let mut params = Vec::new();
        for t in tl_items(d.typelist(po)?) {
            params.push(d.type_desc(t)?);
        }
        Ok((d.type_desc(rt)?, params))
    }

    /// (name, type descriptor) of a field of a dex
    pub fn field_sig(&self, dex: u32, fidx: u32) -> Res<(&[u8], &[u8])> {
        let d = self.dexf(dex)?;
        let (_, t, n) = d.field(fidx)?;
        Ok((d.str(n)?, d.type_desc(t)?))
    }

    fn proto_eq(&self, da: u32, pa: u32, db: u32, pb: u32) -> Res<bool> {
        let (a, b) = (self.dexf(da)?, self.dexf(db)?);
        let (_, ra, oa) = a.proto(pa)?;
        let (_, rb, ob) = b.proto(pb)?;
        let (la, lb) = (a.typelist(oa)?, b.typelist(ob)?);
        if la.len() != lb.len() || a.type_desc(ra)? != b.type_desc(rb)? {
            return Ok(false);
        }
        for (x, y) in tl_items(la).zip(tl_items(lb)) {
            if a.type_desc(x)? != b.type_desc(y)? {
                return Ok(false);
            }
        }
        Ok(true)
    }

    /// same name and prototype
    fn sig_eq(&self, da: u32, ma: u32, db: u32, mb: u32) -> Res<bool> {
        let (_, pa, na) = self.dexf(da)?.method(ma)?;
        let (_, pb, nb) = self.dexf(db)?.method(mb)?;
        if da == db {
            return Ok(na == nb && pa == pb); // the ids of one file are unique
        }
        if self.dexf(da)?.str(na)? != self.dexf(db)?.str(nb)? {
            return Ok(false);
        }
        self.proto_eq(da, pa, db, pb)
    }

    /// The Miranda methods of a class for the new interface entries `ift[from..]`: an interface method that is neither in
    /// the vtable (searched from the top) nor already a Miranda gets a slot.
    fn mirandas(&self, owner: ClsId, ift: &[ClsId], from: usize, base: &[VEntry]) -> Res<Vec<VEntry>> {
        let mut mir: Vec<VEntry> = Vec::new();
        for &inid in ift.tail(from)? {
            let inc = self.c(inid)?;
            for vm in &inc.vms {
                let mut found = false;
                for e in base.iter().rev() {
                    if e.nhash == vm.nhash && self.sig_eq(inc.dex, vm.midx, e.dex, e.midx)? {
                        found = true;
                        break;
                    }
                }
                if found {
                    continue;
                }
                for e in &mir {
                    if e.nhash == vm.nhash && self.sig_eq(inc.dex, vm.midx, e.dex, e.midx)? {
                        found = true;
                        break;
                    }
                }
                if found {
                    continue;
                }
                mir.push(VEntry { dex: inc.dex, midx: vm.midx, owner, access: ACC_PUBLIC | ACC_ABSTRACT, nhash: vm.nhash });
            }
        }
        Ok(mir)
    }

    /// Lays the class out: true when linked, false when it cannot be (an ancestor or interface is not on the class path).
    /// A class is laid out after its superclass and its interfaces. That order is worked through with a list, not by
    /// calling itself, so a long or damaged hierarchy cannot run the stack out.
    pub fn link(&mut self, id: ClsId) -> Res<bool> {
        let mut stack: Vec<ClsId> = vec![id];
        while let Some(&top) = stack.last() {
            if matches!(self.c(top)?.link, 2 | 3) {
                stack.pop();
                continue;
            }
            if self.c(top)?.kind != Kind::Class {
                self.cm(top)?.link = 3;
                stack.pop();
                continue;
            }
            self.load(top)?;
            // the first of superclass, then interfaces in order, that is not laid out yet
            let mut pending: Option<ClsId> = None;
            let mut blocked = false;
            {
                let c = self.c(top)?;
                for &d in c.sup.iter().chain(c.ifaces.iter()) {
                    let k = self.c(d)?;
                    match k.link {
                        2 => {}
                        3 => blocked = true,
                        // on the list below: the class is its own ancestor
                        1 => bail!("class hierarchy too deep or cyclic"),
                        _ if k.kind != Kind::Class => blocked = true,
                        _ => pending = Some(d),
                    }
                    if blocked || pending.is_some() {
                        break;
                    }
                }
            }
            if blocked {
                self.cm(top)?.link = 3;
                stack.pop();
            } else if let Some(d) = pending {
                if stack.len() >= MAX_DEPTH {
                    bail!("class hierarchy too deep or cyclic");
                }
                self.cm(top)?.link = 1;
                stack.push(d);
            } else {
                self.link_one(top)?;
                self.cm(top)?.link = 2;
                stack.pop();
            }
        }
        Ok(self.c(id)?.link == 2)
    }

    /// Lays out one class whose superclass and interfaces are laid out.
    fn link_one(&mut self, id: ClsId) -> Res<()> {
        let (di, def, sup, ifaces, access) = {
            let c = self.c(id)?;
            (c.dex, c.def, c.sup, c.ifaces.clone(), c.access)
        };

        // own members
        let mut ifields: Vec<IField> = Vec::new();
        let mut vms: Vec<VMeth> = Vec::new();
        {
            let d = self.dexf(di)?;
            if let Some(mut cd) = class_data(d, def)? {
                for _ in 0..cd.nsf {
                    cd.c.uleb()?;
                    cd.c.uleb()?;
                }
                let mut idx: u32 = 0;
                for _ in 0..cd.nif {
                    idx = idx.wrapping_add(cd.c.uleb()?);
                    cd.c.uleb()?;
                    let (_, tt, _) = d.field(idx)?;
                    let tc = *d.type_desc(tt)?.first().unwrap_or(&0);
                    ifields.push(IField { fidx: idx, off: 0, tc });
                }
                for _ in 0..cd.ndm {
                    cd.c.uleb()?;
                    cd.c.uleb()?;
                    cd.c.uleb()?;
                }
                idx = 0;
                for _ in 0..cd.nvm {
                    idx = idx.wrapping_add(cd.c.uleb()?);
                    let acc = cd.c.uleb()?;
                    cd.c.uleb()?;
                    let (_, _, n) = d.method(idx)?;
                    vms.push(VMeth { midx: idx, access: acc, nhash: fnv(d.str(n)?) });
                }
            }
        }
        let start = match sup {
            Some(s) => self.c(s)?.obj_size,
            None => 8,
        };
        let obj_size = layout_fields(&mut ifields, start)?;

        // flattened interface table, in the linker's order: the superclass's, then each declared interface followed by
        // those of its own table that are not there yet
        let mut ift: Vec<ClsId> = match sup {
            Some(s) => self.c(s)?.iftable.clone(),
            None => Vec::new(),
        };
        let nsuperif = ift.len();
        for &i in &ifaces {
            ift.push(i);
            for &k in &self.c(i)?.iftable {
                if !ift.contains(&k) {
                    ift.push(k);
                }
            }
        }
        if ift.len() > 65536 {
            bail!("too many interfaces");
        }

        // vtable
        let inherited_div = match sup {
            Some(s) => self.c(s)?.vt_div,
            None => false,
        };
        let mut vt_div = inherited_div;
        let mut div_why = "";
        let sup_vt: Rc<Vec<VEntry>> = match sup {
            Some(s) => self.c(s)?.vt.clone(),
            None => Rc::new(Vec::new()),
        };
        let vt: Rc<Vec<VEntry>> = if access & ACC_INTERFACE != 0 {
            sup_vt // an interface type answers only for Object's slots
        } else {
            let nsuper = sup_vt.len();
            let mut vt: Vec<VEntry> = (*sup_vt).clone();
            let my_desc = self.c(id)?.desc.clone();
            for vm in &vms {
                let mut slot: Option<usize> = None;
                for (si, &e) in vt.iter().enumerate().take(nsuper) {
                    if e.nhash != vm.nhash || !self.sig_eq(di, vm.midx, e.dex, e.midx)? {
                        continue;
                    }
                    // Package-private overrides. Dalvik 4.2.0 did not let a method override a package-private method of
                    // another package (it got a slot of its own); later source has the same test behind a target-SDK
                    // exemption. Which of the two the car's dexopt ran could not be read off the files on hand, so a
                    // class where it matters is marked and never used to resolve an index.
                    if e.access & (ACC_PUBLIC | ACC_PROTECTED) == 0 && !same_package(&my_desc, &self.c(e.owner)?.desc) {
                        vt_div = true;
                        div_why = "package-private override";
                        if self.pkgpriv_check {
                            continue;
                        }
                    }
                    slot = Some(si);
                    break;
                }
                let ne = VEntry { dex: di, midx: vm.midx, owner: id, access: vm.access, nhash: vm.nhash };
                match slot {
                    Some(si) => vt.put_at(si, ne)?,
                    None => vt.push(ne),
                }
                if vt.len() > 65536 {
                    bail!("vtable too large");
                }
            }
            let mir = self.mirandas(id, &ift, nsuperif, &vt)?;
            if mir.len() > 1 {
                // Miranda order. Older Dalvik sources built the new part of the interface table without the "already
                // there" test and then dropped the EARLIER of two equal entries; that can order Miranda slots
                // differently. If the two constructions disagree for this class, mark it.
                let mut old: Vec<ClsId> = ift.span(0, nsuperif)?.to_vec();
                for &i in &ifaces {
                    old.push(i);
                    old.extend_from_slice(&self.c(i)?.iftable);
                }
                let mut a = nsuperif;
                while a < old.len() {
                    let cur = old.v(a)?;
                    let dup = old.iter().enumerate().any(|(b, &o)| b != a && o == cur);
                    if dup {
                        old.remove(a); // a < old.len()
                    } else {
                        a = add(a, 1)?;
                    }
                }
                let mir2 = self.mirandas(id, &old, nsuperif, &vt)?;
                if mir2.len() != mir.len() || mir.iter().zip(mir2.iter()).any(|(x, y)| x.dex != y.dex || x.midx != y.midx) {
                    vt_div = true;
                    div_why = "Miranda order";
                }
            }
            vt.extend_from_slice(&mir);
            if vt.len() > 65536 {
                bail!("vtable too large");
            }
            Rc::new(vt)
        };
        if vt_div && !inherited_div {
            self.ndiv = self.ndiv.saturating_add(1);
            if self.div_names.len() < 8 {
                let n = String::from_utf8_lossy(&self.c(id)?.desc).into_owned();
                self.div_names.push(format!("{}({})", n, div_why));
            }
        }
        let c = self.cm(id)?;
        c.ifields = ifields;
        c.obj_size = obj_size;
        c.vms = vms;
        c.iftable = ift;
        c.vt = vt;
        c.vt_div = vt_div;
        Ok(())
    }

    /// The instance field at a byte offset of a class: (declaring class, field).
    pub fn field_at(&mut self, c: ClsId, off: u32) -> Res<Option<(ClsId, IField)>> {
        if self.c(c)?.kind != Kind::Class || !self.link(c)? {
            return Ok(None);
        }
        let mut cur = Some(c);
        while let Some(id) = cur {
            let k = self.c(id)?;
            let start = match k.sup {
                Some(s) => self.c(s)?.obj_size,
                None => 8,
            };
            if off >= start {
                return Ok(k.ifields.iter().find(|f| f.off == off).map(|f| (id, *f)));
            }
            cur = k.sup;
        }
        Ok(None)
    }

    /// The vtable slot of a type. Arrays, classes that are not on the class path and classes with such an ancestor
    /// answer for Object's slots only (every object has those).
    pub fn vt(&mut self, c: ClsId, idx: u32) -> Res<Option<VEntry>> {
        let obj = self.object()?;
        let nobj = self.c(obj)?.vt.len();
        if self.c(c)?.kind == Kind::Class && self.link(c)? {
            let k = self.c(c)?;
            let e = match k.vt.get(us(idx)) {
                Some(&e) => e,
                None => return Ok(None),
            };
            if k.vt_div && us(idx) >= nobj {
                bail!(
                    "{}: its vtable depends on an unsettled Dalvik rule (package-private override or Miranda order)",
                    String::from_utf8_lossy(&k.desc)
                );
            }
            return Ok(Some(e));
        }
        if self.c(c)?.kind == Kind::Prim {
            return Ok(None);
        }
        Ok(self.c(obj)?.vt.get(us(idx)).copied())
    }

    /// A method the class itself declares, by name and "(params)ret" signature: its access flags.
    pub fn find_declared(&self, c: ClsId, name: &[u8], sig: &[u8]) -> Res<Option<u32>> {
        let k = self.c(c)?;
        if k.kind != Kind::Class {
            return Ok(None);
        }
        let d = self.dexf(k.dex)?;
        let mut cd = match class_data(d, k.def)? {
            Some(cd) => cd,
            None => return Ok(None),
        };
        for _ in 0..(u64::from(cd.nsf).saturating_add(u64::from(cd.nif))) {
            cd.c.uleb()?;
            cd.c.uleb()?;
        }
        for pass in 0..2 {
            let cnt = if pass == 0 { cd.ndm } else { cd.nvm };
            let mut idx: u32 = 0;
            for _ in 0..cnt {
                idx = idx.wrapping_add(cd.c.uleb()?);
                let acc = cd.c.uleb()?;
                cd.c.uleb()?;
                let (_, pr, nm) = d.method(idx)?;
                if d.str(nm)? != name {
                    continue;
                }
                let (_, rt, po) = d.proto(pr)?;
                let mut s: Vec<u8> = vec![b'('];
                for t in tl_items(d.typelist(po)?) {
                    s.extend_from_slice(d.type_desc(t)?);
                }
                s.push(b')');
                s.extend_from_slice(d.type_desc(rt)?);
                if s == sig {
                    return Ok(Some(acc));
                }
            }
        }
        Ok(None)
    }

    // ---- the join of two reference types ----
    // The same lattice Dalvik's verifier uses (classes join at the nearest common superclass, an interface absorbs a class
    // that implements it, arrays join element-wise), in the exact shape dexlib2's analysis gives it, because the receiver
    // type decides which class a restored invoke-virtual names. A class that is not on the class path joins to Object.

    /// The interfaces a class implements, directly or through its interfaces and superclasses. Like `link`, worked
    /// through with a list: the interfaces it names and its superclass come first.
    fn closure(&mut self, id: ClsId) -> Res<()> {
        let mut stack: Vec<ClsId> = vec![id];
        while let Some(&top) = stack.last() {
            if self.c(top)?.ifs == 2 {
                stack.pop();
                continue;
            }
            self.load(top)?;
            let mut pending: Option<ClsId> = None;
            {
                let c = self.c(top)?;
                for &d in c.ifaces.iter().chain(c.sup.iter()) {
                    let k = self.c(d)?;
                    if k.kind != Kind::Class {
                        continue; // not on the class path: nothing to work out for it
                    }
                    match k.ifs {
                        2 => {}
                        // on the list below: the class is its own ancestor
                        1 => bail!("class hierarchy too deep or cyclic"),
                        _ => {
                            pending = Some(d);
                            break;
                        }
                    }
                }
            }
            if let Some(d) = pending {
                if stack.len() >= MAX_DEPTH {
                    bail!("class hierarchy too deep or cyclic");
                }
                self.cm(top)?.ifs = 1;
                stack.push(d);
            } else {
                self.closure_one(top)?;
                stack.pop();
            }
        }
        Ok(())
    }

    /// The closure of one class whose known interfaces and superclass have theirs.
    fn closure_one(&mut self, id: ClsId) -> Res<()> {
        let (ifaces, sup, access) = {
            let c = self.c(id)?;
            (c.ifaces.clone(), c.sup, c.access)
        };
        let mut l: Vec<ClsId> = Vec::new();
        let mut full = true;
        for &i in &ifaces {
            if l.contains(&i) {
                continue;
            }
            l.push(i);
            if self.c(i)?.kind != Kind::Class {
                full = false; // unknown interface: the walk stops here
                break;
            }
            for &k in &self.c(i)?.allifs {
                if !l.contains(&k) {
                    l.push(k);
                }
            }
            if !self.c(i)?.ifs_full {
                full = false;
            }
        }
        if access & ACC_INTERFACE != 0 && !l.contains(&id) {
            l.push(id);
        }
        if let Some(s) = sup {
            if self.c(s)?.kind != Kind::Class {
                full = false;
            } else {
                for &k in &self.c(s)?.allifs {
                    if !l.contains(&k) {
                        l.push(k);
                    }
                }
                if !self.c(s)?.ifs_full {
                    full = false;
                }
            }
        }
        let c = self.cm(id)?;
        c.allifs = l;
        c.ifs_full = full;
        c.ifs = 2;
        Ok(())
    }

    /// Some(yes/no), or None when it cannot be told (a class in the way is not on the class path)
    fn implements(&mut self, c: ClsId, iface: ClsId) -> Res<Option<bool>> {
        if self.c(c)?.kind != Kind::Class {
            return Ok(None);
        }
        self.closure(c)?;
        let k = self.c(c)?;
        if k.allifs.contains(&iface) {
            return Ok(Some(true));
        }
        Ok(if k.ifs_full { Some(false) } else { None })
    }

    fn array_common(&mut self, arr: ClsId, o: ClsId) -> Res<ClsId> {
        let obj = self.object()?;
        let (ae, ad) = (self.c(arr)?.elem, self.c(arr)?.dims);
        if self.c(o)?.kind == Kind::Array {
            let (oe, od) = (self.c(o)?.elem, self.c(o)?.dims);
            if self.c(ae)?.kind == Kind::Prim || self.c(oe)?.kind == Kind::Prim {
                return Ok(obj); // equal arrays were handled by the caller
            }
            if ad == od {
                let m = self.common(ae, oe)?;
                if m == ae {
                    return Ok(arr);
                }
                if m == oe {
                    return Ok(o);
                }
                return self.array_of(m, ad);
            }
            return self.array_of(obj, ad.min(od));
        }
        if self.is_interface(o)? == Some(true) {
            let d = &self.c(o)?.desc;
            if &d[..] == b"Ljava/lang/Cloneable;" || &d[..] == b"Ljava/io/Serializable;" {
                return Ok(o);
            }
        }
        Ok(obj)
    }

    /// superclass chain from the class up; None marks the unknown root above a class that is not on the class path
    fn chain(&mut self, c: ClsId) -> Res<Vec<Option<ClsId>>> {
        let mut out = Vec::new();
        let mut cur = Some(c);
        while let Some(id) = cur {
            if out.len() >= MAX_CHAIN {
                bail!("class hierarchy too deep or cyclic");
            }
            out.push(Some(id));
            if self.c(id)?.kind != Kind::Class {
                out.push(None);
                break;
            }
            self.load(id)?;
            cur = self.c(id)?.sup;
        }
        Ok(out)
    }

    /// Join of two reference types, `a.join(b)`. Not symmetric in corner cases, so callers keep the operand order.
    pub fn common(&mut self, a: ClsId, b: ClsId) -> Res<ClsId> {
        if a == b {
            return Ok(a);
        }
        let obj = self.object()?;
        let unk = self.unknown()?;
        if a == unk || b == unk {
            let o = if a == unk { b } else { a };
            if o == obj || self.c(o)?.kind == Kind::Array {
                return Ok(obj);
            }
            return Ok(unk);
        }
        if self.c(a)?.kind == Kind::Array {
            return self.array_common(a, b);
        }
        if self.c(b)?.kind == Kind::Array {
            return self.array_common(b, a);
        }
        if a == obj {
            return Ok(a);
        }
        if b == obj {
            return Ok(b);
        }
        let mut unknown = false;
        match self.is_interface(b)? {
            None => unknown = true,
            Some(true) => match self.implements(a, b)? {
                Some(true) => return Ok(b),
                None => unknown = true,
                _ => {}
            },
            _ => {}
        }
        match self.is_interface(a)? {
            None => unknown = true,
            Some(true) => match self.implements(b, a)? {
                Some(true) => return Ok(a),
                None => unknown = true,
                _ => {}
            },
            _ => {}
        }
        if unknown {
            return Ok(unk);
        }
        let ca = self.chain(a)?;
        let cb = self.chain(b)?;
        let m = ca.len().min(cb.len());
        for i in 0..m {
            // aligned at the root, from the deepest common depth towards the root
            let (x, y) = (ca.v(add(sub(ca.len(), m)?, i)?)?, cb.v(add(sub(cb.len(), m)?, i)?)?);
            if x == y {
                return Ok(x.unwrap_or(unk));
            }
        }
        Ok(unk)
    }
}
