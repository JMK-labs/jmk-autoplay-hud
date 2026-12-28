//! The two commands as library functions (the binary only parses arguments), so that tests drive the same code.
use crate::bail;
use crate::bail_tool;
use crate::deodex::{self, Stats};
use crate::dexfile::{DexFile, Odex, DEX_MAGIC, DEY_MAGIC, MAX_FILE};
use crate::err::{Error, Res};
use crate::hier::ClassPath;
#[cfg(feature = "host")]
use crate::mkrules;
use crate::model::Model;
use crate::opcodes::{self as op, insn_width, is_payload};
use crate::port::{self, PortStats, Rules, Seg};
use crate::util::{add, hex, sha256, us, Get};
use crate::writer;
use std::fmt::Write as _;
use std::fs;
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use std::time::Instant;

/// Reads a regular file of at most 32 MiB. `input`: a file that is the tool's input (missing or too large = cannot).
pub fn read_file(path: &Path) -> Res<Vec<u8>> {
    let md = match fs::metadata(path) {
        Ok(m) => m,
        Err(e) => bail!("{}: {}", path.display(), e),
    };
    if !md.is_file() {
        bail!("{}: not a regular file", path.display());
    }
    if md.len() > MAX_FILE {
        bail!("{}: larger than {} MiB", path.display(), MAX_FILE >> 20);
    }
    let f = match fs::File::open(path) {
        Ok(f) => f,
        Err(e) => bail!("{}: {}", path.display(), e),
    };
    // one byte more than the cap is read, to notice a file that grew past it
    let mut v = Vec::with_capacity(usize::try_from(md.len()).unwrap_or(0).saturating_add(1));
    if let Err(e) = f.take(MAX_FILE.saturating_add(1)).read_to_end(&mut v) {
        bail_tool!("{}: {}", path.display(), e);
    }
    if u64::try_from(v.len()).unwrap_or(u64::MAX) > MAX_FILE {
        bail!("{}: larger than {} MiB", path.display(), MAX_FILE >> 20);
    }
    Ok(v)
}

#[derive(Default, Debug)]
pub struct Report {
    pub app: String,
    /// first 8 hex digits of the SHA-1 signature of the dex that was written
    pub dex: String,
    pub parse_ms: u128,
    pub hier_ms: u128,
    pub deodex_ms: u128,
    pub write_ms: u128,
    pub port_ms: u128,
    /// the rule file that was applied (its name)
    pub rules_file: String,
    pub stats: Stats,
    pub out_len: usize,
    /// classes met whose vtable depends on an unsettled Dalvik rule (see hier.rs); 0 means the question never came up
    pub vt_unsettled: u32,
    pub vt_unsettled_names: Vec<String>,
}

/// The dex inside an odex file, or a plain dex. `check_sum`: the odex's adler32 over its dependency and opt data must fit.
fn open_dex(buf: Rc<Vec<u8>>, name: &str, check_sum: bool) -> Res<(DexFile, Option<Odex>)> {
    if buf.starts_with(DEY_MAGIC) {
        let o = Odex::parse(&buf, name, check_sum)?;
        let d = DexFile::open(buf.clone(), us(o.dex_off), us(o.dex_len), name)?;
        return Ok((d, Some(o)));
    }
    if buf.starts_with(DEX_MAGIC) {
        let n = buf.len();
        return Ok((DexFile::open(buf, 0, n, name)?, None));
    }
    bail!("{}: neither an odex (dey 036) nor a dex (035) file", name);
}

/// Deodexes in memory: the model of the plain dex, not yet written.
pub fn deodex_model(app: Vec<u8>, app_name: &str, framework: &Path, rep: &mut Report) -> Res<Model> {
    let t0 = Instant::now();
    let buf = Rc::new(app);
    let (d, odex) = open_dex(buf.clone(), app_name, true)?;
    let odex = match odex {
        Some(o) => o,
        None => bail!("{}: not an odex file", app_name),
    };
    // dexopt writes the dex checksum again after it has changed the instructions, so a file whose sum does not fit was
    // damaged afterwards (it fits in every stock app and framework file looked at)
    if !d.checksum_ok() {
        bail!("{}: dex checksum mismatch", app_name);
    }
    let (dex_off, dex_len) = (us(odex.dex_off), us(odex.dex_len));
    let mut model = Model::parse(Rc::new(d))?;
    rep.parse_ms = t0.elapsed().as_millis();

    // boot class path: the files the odex was optimized against, each proven to be that file
    let t1 = Instant::now();
    let mut cp = ClassPath::new();
    for dep in &odex.deps {
        let base = dep.name.rsplit('/').next().unwrap_or("");
        if base.is_empty() || base == "." || base == ".." || !dep.name.starts_with('/') {
            bail!("{}: bad dependency name {:?}", app_name, dep.name);
        }
        let path: PathBuf = framework.join(base);
        let bytes = Rc::new(read_file(&path)?);
        // A boot file must be whole (both adler32 sums fit its bytes) and must be the file the app was optimized against:
        // the SHA-1 signature in its dex header equals the app's dependency entry, the VM's own test.
        let (bd, bo) = open_dex(bytes, base, true)?;
        if bo.is_none() {
            bail!("{}: not an odex file", path.display());
        }
        if !bd.checksum_ok() {
            bail!("{}: dex checksum mismatch", path.display());
        }
        if bd.sig() != dep.sha1 {
            bail!(
                "{}: is not the file {} was optimized against (dex signature {} != {})",
                path.display(),
                app_name,
                hex(bd.sig()),
                hex(&dep.sha1)
            );
        }
        cp.add_dex(bd)?;
    }
    cp.add_dex(DexFile::open(buf.clone(), dex_off, dex_len, app_name)?)?;
    cp.object()?;
    rep.hier_ms = t1.elapsed().as_millis();

    let t2 = Instant::now();
    rep.stats = deodex::deodex(&mut model, &mut cp)?;
    rep.deodex_ms = t2.elapsed().as_millis();
    rep.vt_unsettled = cp.ndiv;
    rep.vt_unsettled_names = std::mem::take(&mut cp.div_names);
    drop(cp);
    Ok(model)
}

/// Deodexes in memory: the bytes of the plain dex.
pub fn deodex_bytes(app: Vec<u8>, app_name: &str, framework: &Path, rep: &mut Report) -> Res<Vec<u8>> {
    let model = deodex_model(app, app_name, framework, rep)?;
    let t3 = Instant::now();
    let out = writer::write_checked(&model)?;
    rep.write_ms = t3.elapsed().as_millis();
    rep.dex = hex(out.span(12, 4)?);
    rep.out_len = out.len();
    Ok(out)
}

/// Writes through a temporary file in the same directory: write, fsync, read back and compare, rename, fsync the directory.
pub fn write_atomic(out_path: &Path, bytes: &[u8]) -> Res<()> {
    let dir = match out_path.parent() {
        Some(p) if !p.as_os_str().is_empty() => p.to_path_buf(),
        _ => PathBuf::from("."),
    };
    let fname = match out_path.file_name() {
        Some(n) => n.to_string_lossy().into_owned(),
        None => bail_tool!("{}: not a file name", out_path.display()),
    };
    let tmp = dir.join(format!(".{}.nport-tmp-{}", fname, std::process::id()));
    let res = (|| -> Res<()> {
        let io = |e: std::io::Error| Error::tool(format!("{}: {}", tmp.display(), e));
        let mut f = fs::OpenOptions::new().write(true).create_new(true).open(&tmp).map_err(io)?;
        f.write_all(bytes).map_err(io)?;
        f.sync_all().map_err(io)?;
        drop(f);
        let back = fs::read(&tmp).map_err(io)?;
        if back != bytes {
            bail_tool!("{}: read back other bytes than were written", tmp.display());
        }
        fs::rename(&tmp, out_path).map_err(|e| Error::tool(format!("{}: {}", out_path.display(), e)))?;
        if let Ok(d) = fs::File::open(&dir) {
            let _ = d.sync_all();
        }
        Ok(())
    })();
    if res.is_err() {
        let _ = fs::remove_file(&tmp);
    }
    res
}

pub fn app_name(path: &Path) -> String {
    let s = path.file_stem().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default();
    s.chars().map(|c| if c.is_ascii_alphanumeric() || c == '_' || c == '-' || c == '.' { c } else { '_' }).collect()
}

/// `nport deodex <app.odex> <framework_dir> <out.dex>`
pub fn cmd_deodex(app: &Path, framework: &Path, out: &Path, rep: &mut Report) -> Res<()> {
    rep.app = app_name(app);
    let bytes = read_file(app)?;
    let name = app.file_name().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default();
    let dex = deodex_bytes(bytes, &name, framework, rep)?;
    let t = Instant::now();
    write_atomic(out, &dex)?;
    rep.write_ms = rep.write_ms.saturating_add(t.elapsed().as_millis());
    Ok(())
}

/// only letters, digits and `_ - .` (what goes into a report or a JSON string as it is)
fn plain(s: &str) -> String {
    s.chars().map(|c| if c.is_ascii_alphanumeric() || c == '_' || c == '-' || c == '.' { c } else { '_' }).collect()
}

/// The rule files to try: the file itself, or the `*.jnp` files of a directory in the order of their names.
fn rule_files(path: &Path) -> Res<Vec<PathBuf>> {
    let md = match fs::metadata(path) {
        Ok(m) => m,
        Err(e) => bail!("{}: {}", path.display(), e),
    };
    if !md.is_dir() {
        return Ok(vec![path.to_path_buf()]);
    }
    let rd = match fs::read_dir(path) {
        Ok(r) => r,
        Err(e) => bail!("{}: {}", path.display(), e),
    };
    let mut v: Vec<PathBuf> = Vec::new();
    for e in rd {
        let p = match e {
            Ok(e) => e.path(),
            Err(e) => bail!("{}: {}", path.display(), e),
        };
        if p.extension().and_then(|x| x.to_str()) == Some("jnp") && p.is_file() {
            v.push(p);
        }
        if v.len() > 256 {
            bail!("{}: too many rule files", path.display());
        }
    }
    v.sort();
    Ok(v)
}

/// Locate the shared JNP2 `dex/` directory relative to a rule path (`<rules>/<pack>` -> `<rules>/dex`, or `<dir>/dex`).
fn find_dex_dir(path: &Path) -> Option<PathBuf> {
    let mut candidates: Vec<PathBuf> = Vec::new();
    if path.is_dir() {
        candidates.push(path.join("dex"));
        if let Some(p) = path.parent() {
            candidates.push(p.join("dex"));
        }
    } else if let Some(p) = path.parent() {
        candidates.push(p.join("dex"));
        if let Some(gp) = p.parent() {
            candidates.push(gp.join("dex"));
        }
    }
    candidates.into_iter().find(|d| d.is_dir())
}

/// `nport port <rules> <app.odex> <framework_dir> <out.dex> <report.json>`: deodex, find the rule file whose every pin
/// fits this app (`<rules>` is one file, or a directory of `*.jnp` files made from several reference builds), apply
/// it, write. When none fits, or anything else is off, that is "cannot" (exit 10) and nothing is written.
pub fn cmd_port(rules_path: &Path, app: &Path, framework: &Path, out: &Path, report: &Path, rep: &mut Report) -> Res<PortStats> {
    rep.app = app_name(app);
    let files = rule_files(rules_path)?;
    let dex_dir = find_dex_dir(rules_path);
    let bytes = read_file(app)?;
    let name = app.file_name().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default();
    // a method with an instruction that cannot be restored comes out of the deodexer as the VM porter's assembler
    // writes it, or the deodexer has refused the app (deodex.rs `relayout`)
    let mut model = deodex_model(bytes, &name, framework, rep)?;
    let t = Instant::now();
    // the first rule file that is for this app and whose pins all fit; the reason of the first one that does not
    let mut chosen: Option<(port::Prepared, String, String)> = None;
    let mut why: Option<Error> = None;
    let mut tried = 0usize;
    for f in &files {
        let rule_bytes = read_file(f)?;
        let fit = port::prepare_with_dex_dir(&rule_bytes, dex_dir.as_deref()).and_then(|p| {
            if p.rules.app != rep.app {
                bail!("the rules are for {}, not for {}", plain(&p.rules.app), rep.app);
            }
            port::fits(&model, &p)?;
            Ok(p)
        });
        tried = add(tried, 1)?;
        match fit {
            Ok(p) => {
                let fname = f.file_name().map(|s| plain(&s.to_string_lossy())).unwrap_or_default();
                chosen = Some((p, hex(&sha256(&rule_bytes)), fname));
                break;
            }
            Err(e) if e.code == crate::err::Code::Cant => {
                if why.is_none() {
                    why = Some(e);
                }
            }
            Err(e) => return Err(e),
        }
    }
    let (prepared, rules_sha, rules_name) = match chosen {
        Some(c) => c,
        None => match why {
            Some(e) if tried == 1 => return Err(e),
            Some(e) => bail!("none of {} rule files fits this app; the first: {}", tried, e.msg),
            None => bail!("{}: no rule file (*.jnp) there", rules_path.display()),
        },
    };
    let st = port::apply(&mut model, &prepared)?;
    let rules = &prepared.rules;
    let port_ms = t.elapsed().as_millis();
    let t = Instant::now();
    let dex = writer::write_checked(&model)?;
    drop(model);
    rep.dex = hex(dex.span(12, 4)?);
    rep.out_len = dex.len();
    // one key a line: the caller's shell reads "head" and "ctx" line by line. They are the VM porter's own counts for
    // the reference app of the rules: this result is that result.
    let mut j = String::new();
    let _ = writeln!(j, "{{");
    let _ = writeln!(j, " \"engine\": \"nport\",");
    let _ = writeln!(j, " \"pack\": \"{}\",", plain(&rules.pack));
    let _ = writeln!(j, " \"app\": \"{}\",", rep.app);
    let _ = writeln!(j, " \"rules\": \"{}\",", rules_sha);
    let _ = writeln!(j, " \"rules_file\": \"{}\",", rules_name);
    let _ = writeln!(j, " \"merged\": {},", st.merged);
    let _ = writeln!(j, " \"overridden\": 0,");
    let _ = writeln!(j, " \"taken\": 0,");
    let _ = writeln!(j, " \"added\": {},", st.added_fields.saturating_add(st.added_methods));
    let _ = writeln!(j, " \"new_classes\": {},", st.new_classes);
    let _ = writeln!(j, " \"head\": {},", rules.head);
    let _ = writeln!(j, " \"ctx\": {},", rules.ctx);
    let _ = writeln!(j, " \"pins\": {},", st.pins);
    let _ = writeln!(j, " \"dex\": \"{}\",", rep.dex);
    let _ = writeln!(j, " \"dex_bytes\": {},", dex.len());
    let _ = writeln!(j, " \"ms\": [");
    let _ = writeln!(j, "  \"parse {}\",", rep.parse_ms);
    let _ = writeln!(j, "  \"hier {}\",", rep.hier_ms);
    let _ = writeln!(j, "  \"deodex {}\",", rep.deodex_ms);
    let _ = writeln!(j, "  \"port {}\",", port_ms);
    let _ = writeln!(j, "  \"write {}\"", t.elapsed().as_millis());
    let _ = writeln!(j, " ]");
    let _ = writeln!(j, "}}");
    rep.write_ms = t.elapsed().as_millis();
    rep.port_ms = port_ms;
    rep.rules_file = rules_name;
    write_atomic(report, j.as_bytes())?;
    if let Err(e) = write_atomic(out, &dex) {
        let _ = fs::remove_file(report);
        return Err(e);
    }
    Ok(st)
}

/// the number after `"key": ` in a porter report (the way the car's shell reads it), 0 when the key is not there
#[cfg(feature = "host")]
fn report_num(text: &str, key: &str) -> Res<u32> {
    let pat = format!("\"{}\": ", key);
    match text.find(&pat).and_then(|i| text.get(i.saturating_add(pat.len())..)) {
        Some(rest) => {
            let digits: String = rest.chars().take_while(|c| c.is_ascii_digit()).collect();
            match digits.parse() {
                Ok(n) => Ok(n),
                Err(_) => bail!("the porter report has no number for {}", key),
            }
        }
        None => bail!("the porter report has no {}", key),
    }
}

/// `nport mkrules <pack> <ref app.odex> <framework_dir> <porter.dex> <porter report.json> <touched classes.txt>
/// <out.jnp> [min|sig|body]` (build machine only): makes the rule file of a pack from a reference stock app and the VM
/// porter's result and report for it, and proves it by applying it to the reference again. `touched classes.txt`: the
/// stock classes the pack changes, one descriptor a line.
#[cfg(feature = "host")]
#[allow(clippy::too_many_arguments)]
pub fn cmd_mkrules(pack: &str, app: &Path, framework: &Path, porter_dex: &Path, porter_report: &Path, touched: &Path, out: &Path, level: mkrules::Level) -> Res<String> {
    let mut rep = Report { app: app_name(app), ..Default::default() };
    let name = app.file_name().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default();
    let a = deodex_model(read_file(app)?, &name, framework, &mut rep)?;
    let bbuf = Rc::new(read_file(porter_dex)?);
    let (bd, _) = open_dex(bbuf, "porter result", false)?;
    let b = Model::parse(Rc::new(bd))?;
    let report = String::from_utf8_lossy(&read_file(porter_report)?).into_owned();
    let (head, ctx) = (report_num(&report, "head")?, report_num(&report, "ctx")?);
    let note = format!("reference dex {} level {:?}", hex(a.src_dex(0)?.sig()), level);
    let touched: Vec<Vec<u8>> = read_file(touched)?.split(|&c| c == b'\n').map(|l| l.trim_ascii().to_vec()).filter(|l| !l.is_empty()).collect();
    let mut st = mkrules::MkStats::default();
    let about = mkrules::About { pack, app: &rep.app, note: &note, head, ctx, touched: &touched };
    let rules = mkrules::make(&about, &a, &b, level, &mut st)?;
    let file = rules.serialize()?;
    drop(a);
    // the proof: what was written, read back and applied to the reference stock, is the porter's result
    let back = port::prepare(&file)?;
    if back.rules != rules {
        bail_tool!("the rule file does not read back as it was written");
    }
    let mut a2 = deodex_model(read_file(app)?, &name, framework, &mut rep)?;
    port::apply(&mut a2, &back)?;
    mkrules::same_program(&a2, &b)?;
    writer::write_checked(&a2)?;
    write_atomic(out, &file)?;
    Ok(mkrules::describe(&rules, &file, &st))
}

/// `nport info <file>`: what the file is, as text.
pub fn cmd_info(path: &Path) -> Res<String> {
    let buf = Rc::new(read_file(path)?);
    let name = path.file_name().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default();
    if buf.starts_with(port::MAGIC) || buf.starts_with(port::MAGIC_V2) {
        let dex_dir = find_dex_dir(path);
        let r = Rules::parse_with_dex_dir(&buf, dex_dir.as_deref())?;
        let kind = if buf.starts_with(port::MAGIC_V2) { "JNP2" } else { "JNP1" };
        let mut s = String::new();
        let _ = writeln!(s, "file: {} ({} bytes), rule file {}, sha256 {}", name, buf.len(), kind, hex(&sha256(&buf)));
        let _ = writeln!(s, "pack: {} app: {} head: {} ctx: {}", plain(&r.pack), plain(&r.app), r.head, r.ctx);
        let _ = writeln!(s, "note: {}", r.note.chars().filter(|c| !c.is_control()).collect::<String>());
        let ours = r.templates.iter().flat_map(|t| t.segs.iter()).map(|x| if let Seg::Ours(v) = x { v.len() } else { 0 }).fold(0usize, usize::saturating_add);
        let _ = writeln!(s, "rule dex: {} bytes; classes that only add members: {}; pins: {}; templates: {} ({} code units of ours)", r.dex.len(), r.partial.len(), r.pins.len(), r.templates.len(), ours);
        return Ok(s);
    }
    let (d, odex) = open_dex(buf.clone(), &name, false)?;
    let mut s = String::new();
    let _ = writeln!(s, "file: {} ({} bytes)", name, buf.len());
    if let Some(o) = &odex {
        let _ = writeln!(s, "odex: dey 036, dex at {}+{}, deps at {}+{}, opt at {}+{}, flags 0x{:x}", o.dex_off, o.dex_len, o.deps_off, o.deps_len, o.opt_off, o.opt_len, o.flags);
        let _ = writeln!(s, "odex checksum: {}", if o.checksum_ok(&buf) { "ok" } else { "MISMATCH" });
        let _ = writeln!(s, "deps: mod_when {} crc 0x{:08x} vm_build {} count {}", o.mod_when, o.crc, o.vm_build, o.deps.len());
        for dep in &o.deps {
            let _ = writeln!(s, "  {} {}", hex(&dep.sha1), dep.name);
        }
    }
    let _ = writeln!(s, "dex: 035, {} bytes, signature {}, checksum {}", d.size, hex(d.sig()), if d.checksum_ok() { "ok" } else { "MISMATCH" });
    let _ = writeln!(
        s,
        "ids: strings {} types {} protos {} fields {} methods {} classes {}",
        d.nstr, d.ntype, d.nproto, d.nfield, d.nmethod, d.nclass
    );
    if !d.checksum_ok() {
        return Ok(s);
    }
    let m = Model::parse(Rc::new(d))?;
    let (mut insns, mut odex_insns, mut units) = (0u64, 0u64, 0u64);
    let mut by_op = [0u64; 256];
    for c in &m.codes {
        let mut at = 0;
        units = units.saturating_add(u64::try_from(c.insns.len()).unwrap_or(u64::MAX));
        while let Some(&u) = c.insns.get(at) {
            if !is_payload(u) {
                insns = insns.saturating_add(1);
                if op::info(u).flags & op::ODEX != 0 {
                    odex_insns = odex_insns.saturating_add(1);
                    let n = by_op.at_mut(usize::from(op::opcode(u)))?;
                    *n = n.saturating_add(1);
                }
            }
            at = add(at, insn_width(&c.insns, at)?)?;
        }
    }
    let _ = writeln!(s, "code: {} methods with code, {} code units, {} instructions, {} optimized", m.codes.len(), units, insns, odex_insns);
    for (o, &n) in (0u8..=255).zip(by_op.iter()) {
        if n != 0 {
            let _ = writeln!(s, "  {:6} {}", n, op::op_info(o).name);
        }
    }
    Ok(s)
}

/// `nport check sha256 <file>`: SHA-256 hex digest of a file (replaces PortCheck sha256 without dalvikvm).
pub fn cmd_check_sha256(path: &Path) -> Res<String> {
    let bytes = read_file(path)?;
    Ok(format!("nport-check: sha256 {}", hex(&sha256(&bytes))))
}

/// `nport check deps <odex>`: 12-hex dependency list hash, byte-identical to PortCheck.depsHash (replaces PortCheck deps without dalvikvm).
pub fn cmd_check_deps(odex_path: &Path) -> Res<String> {
    let bytes = read_file(odex_path)?;
    let name = odex_path.file_name().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default();
    let odex = Odex::parse(&bytes, &name, false)?;
    let mut text = String::new();
    let _ = writeln!(text, "vm {}", odex.vm_build);
    for dep in &odex.deps {
        let _ = writeln!(text, "{} {}", dep.name, hex(&dep.sha1));
    }
    let h = sha256(text.as_bytes());
    let short = hex(h.get(..6).unwrap_or(&[]));
    Ok(format!("nport-check: deps {}", short))
}

/// `nport dedup <rules_root>` (build machine only): converts every `*.jnp` under `<rules_root>/<pack>/` into JNP2
/// sharing deduplicated rule dexes in `<rules_root>/dex/<sha256[:16]>.dex`, verifying lossless round-trip per file.
#[cfg(feature = "host")]
pub fn cmd_dedup(rules_root: &Path) -> Res<String> {
    let dex_dir = rules_root.join("dex");
    if let Err(e) = fs::create_dir_all(&dex_dir) {
        bail_tool!("{}: {}", dex_dir.display(), e);
    }
    let rd = match fs::read_dir(rules_root) {
        Ok(r) => r,
        Err(e) => bail!("{}: {}", rules_root.display(), e),
    };
    let mut packs: Vec<PathBuf> = Vec::new();
    for entry in rd {
        let p = match entry {
            Ok(e) => e.path(),
            Err(e) => bail!("{}: {}", rules_root.display(), e),
        };
        if p.is_dir() && p.file_name().and_then(|s| s.to_str()) != Some("dex") {
            packs.push(p);
        }
    }
    packs.sort();
    let mut files_done = 0usize;
    let mut before_bytes = 0u64;
    let mut after_jnp_bytes = 0u64;
    let mut unique_dex: std::collections::BTreeMap<String, usize> = std::collections::BTreeMap::new();
    for pack_dir in &packs {
        let files = rule_files(pack_dir)?;
        for f in &files {
            let orig_bytes = read_file(f)?;
            before_bytes = before_bytes.saturating_add(u64::try_from(orig_bytes.len()).unwrap_or(0));
            let rules = Rules::parse_with_dex_dir(&orig_bytes, Some(&dex_dir))?;
            let (v2_bytes, dex_sha) = rules.serialize_v2()?;
            let dex_name = format!("{}.dex", hex(dex_sha.get(..8).unwrap_or(&[])));
            let dex_path = dex_dir.join(&dex_name);
            if let std::collections::btree_map::Entry::Vacant(e) = unique_dex.entry(dex_name) {
                write_atomic(&dex_path, &rules.dex)?;
                e.insert(rules.dex.len());
            }
            let back = Rules::parse_with_dex_dir(&v2_bytes, Some(&dex_dir))?;
            if back != rules {
                bail_tool!("{}: JNP2 round-trip mismatch", f.display());
            }
            write_atomic(f, &v2_bytes)?;
            after_jnp_bytes = after_jnp_bytes.saturating_add(u64::try_from(v2_bytes.len()).unwrap_or(0));
            files_done = add(files_done, 1)?;
        }
    }
    // Prune any stale dex files no longer referenced
    if let Ok(drd) = fs::read_dir(&dex_dir) {
        for entry in drd.flatten() {
            let p = entry.path();
            if let Some(name) = p.file_name().and_then(|s| s.to_str()) {
                if !unique_dex.contains_key(name) {
                    let _ = fs::remove_file(&p);
                }
            }
        }
    }
    let dex_total: u64 = unique_dex.values().fold(0u64, |acc, &v| acc.saturating_add(u64::try_from(v).unwrap_or(0)));
    let after_total = after_jnp_bytes.saturating_add(dex_total);
    Ok(format!(
        "dedup: {} files, {} unique dexes ({} B -> {} B = {} B jnp + {} B dex)",
        files_done,
        unique_dex.len(),
        before_bytes,
        after_total,
        after_jnp_bytes,
        dex_total
    ))
}

/// Phase 1 (host-only): `nport stock-check <target> [--fw <dir>] [--ref <path> ...] [--group-stats <json>] [--hook-classes <txt>]`
#[cfg(feature = "host")]
pub fn cmd_stock_check(
    target: &Path,
    fw: Option<&Path>,
    refs: &[PathBuf],
    group_stats_path: Option<&Path>,
    hook_classes_path: Option<&Path>,
) -> Res<(bool, String)> {
    use crate::stock::{check_stock, format_stock_json, FleetStats, StockVerdict};
    let fleet = match group_stats_path {
        Some(p) => {
            let txt = match fs::read_to_string(p) {
                Ok(s) => s,
                Err(e) => bail!("{}: {}", p.display(), e),
            };
            FleetStats::parse_json(&txt)?
        }
        None => FleetStats::default(),
    };
    let mut hook_classes = std::collections::BTreeSet::new();
    if let Some(hp) = hook_classes_path {
        let txt = match fs::read_to_string(hp) {
            Ok(s) => s,
            Err(e) => bail!("{}: {}", hp.display(), e),
        };
        for l in txt.lines() {
            let t = l.trim();
            if !t.is_empty() && !t.starts_with('#') {
                hook_classes.insert(t.to_string());
            }
        }
    }
    let ref_slices: Vec<&Path> = refs.iter().map(PathBuf::as_path).collect();
    let rep = check_stock(target, fw, &ref_slices, &fleet, &hook_classes)?;
    let is_stock = rep.verdict == StockVerdict::Stock;
    Ok((is_stock, format_stock_json(&rep)))
}

/// Resolve a method in `sum` by `class_desc` and `spec` (`name:(args)ret`, `name(args)ret`, or bare `name`).
/// Fails closed if zero or more than one overload matches (never silently picks the first overload).
#[cfg(feature = "host")]
pub fn resolve_method_spec<'a>(
    sum: &'a crate::canon::DexSummary,
    class_desc: &str,
    spec: &str,
    role: &str,
) -> Res<&'a crate::canon::MethodCanon> {
    let (want_name, want_proto) = if let Some(idx) = spec.find(":(") {
        (&spec[..idx], Some(&spec[idx.saturating_add(1)..]))
    } else if let Some(idx) = spec.find('(') {
        (&spec[..idx], Some(&spec[idx..]))
    } else {
        (spec, None)
    };
    let matches: Vec<&crate::canon::MethodCanon> = sum
        .methods
        .iter()
        .filter(|m| {
            m.class_desc == class_desc
                && m.method_name == want_name
                && want_proto.is_none_or(|p| m.proto_raw == p)
        })
        .collect();
    match matches.as_slice() {
        [] => bail!("{} method {}->{} not found", role, class_desc, spec),
        [one] => Ok(*one),
        many => {
            let overloads: Vec<String> = many
                .iter()
                .map(|m| format!("{}:{}", m.method_name, m.proto_raw))
                .collect();
            bail!(
                "{} method {}->{} is ambiguous ({} overloads: {}); specify name:(args)ret",
                role,
                class_desc,
                spec,
                many.len(),
                overloads.join(", ")
            )
        }
    }
}

/// Phase 1 (host-only): `nport fn-compare <ref> <tgt> ...`
#[cfg(feature = "host")]
#[allow(clippy::too_many_arguments)]
pub fn cmd_fn_compare(
    ref_path: &Path,
    tgt_path: &Path,
    fw_ref: Option<&Path>,
    fw_tgt: Option<&Path>,
    ref_class: &str,
    ref_method: &str,
    tgt_class: Option<&str>,
    tgt_method: Option<&str>,
    hook_site: Option<u32>,
    read_regs: &[u16],
    write_regs: &[u16],
) -> Res<(bool, String)> {
    use crate::canon::{compare_methods, format_compare_json, summarize_model};
    let load = |p: &Path, fw: Option<&Path>| -> Res<crate::canon::DexSummary> {
        let bytes = read_file(p)?;
        let name = p.file_name().and_then(|s| s.to_str()).unwrap_or("input");
        if bytes.starts_with(DEY_MAGIC) {
            if let Some(fdir) = fw {
                let mut rep = Report::default();
                let model = deodex_model(bytes, name, fdir, &mut rep)?;
                return summarize_model(&model);
            }
        }
        let dex = crate::stock::open_raw_dex(p)?;
        let model = Model::parse(dex)?;
        summarize_model(&model)
    };
    let rsum = load(ref_path, fw_ref)?;
    let tsum = load(tgt_path, fw_tgt)?;
    let ref_m = resolve_method_spec(&rsum, ref_class, ref_method, "reference")?;
    let tc = tgt_class.unwrap_or(ref_class);
    let tm = tgt_method.unwrap_or(ref_method);
    let tgt_m = resolve_method_spec(&tsum, tc, tm, "target")?;
    let ref_callers = rsum.caller_counts.get(&ref_m.method_id).copied().unwrap_or(0);
    let tgt_callers = tsum.caller_counts.get(&tgt_m.method_id).copied().unwrap_or(0);
    let ref_copies = crate::canon::count_copied_bodies(&rsum, ref_m);
    let tgt_copies = crate::canon::count_copied_bodies(&tsum, tgt_m);
    let rep = compare_methods(ref_m, tgt_m, ref_callers, tgt_callers, ref_copies, tgt_copies, hook_site, read_regs, write_regs);
    Ok((rep.same_function, format_compare_json(&rep)))
}

/// Phase 2 (host-only): `nport check-spec <invariants.toml> <module-spec>`
#[cfg(feature = "host")]
pub fn cmd_check_spec(invariants_path: &Path, module_spec_path: &Path) -> Res<String> {
    let spec = crate::spec::PackSpec::load(invariants_path)?;
    spec.check_against_module_spec(module_spec_path)?;
    Ok(format!(
        "check-spec: OK pack={} modules={} hooks={}",
        spec.id,
        spec.modules.len(),
        spec.hooks.len()
    ))
}

/// Phase 2 (host-only): `nport find-verify <invariants.toml> <ref.dex> <ref.jnp> <target.dex> [...]`
#[cfg(feature = "host")]
#[allow(clippy::too_many_arguments)]
pub fn cmd_find_verify(
    spec_path: &Path,
    ref_path: &Path,
    ref_jnp_path: &Path,
    tgt_path: &Path,
    fw_ref: Option<&Path>,
    fw_tgt: Option<&Path>,
    fleet_path: Option<&Path>,
    out_json: Option<&Path>,
    out_jnp: Option<&Path>,
) -> Res<(bool, String)> {
    let spec = crate::spec::PackSpec::load(spec_path)?;
    let fleet = match fleet_path {
        Some(p) => {
            let txt = match fs::read_to_string(p) {
                Ok(s) => s,
                Err(e) => bail!("{}: {}", p.display(), e),
            };
            crate::stock::FleetStats::parse_json(&txt)?
        }
        None => crate::stock::FleetStats::default(),
    };
    let (mut rep, ref_model, ref_sum, tgt_model, tgt_sum, ref_rules) =
        crate::verify::run_find_verify(&spec, ref_path, ref_jnp_path, tgt_path, fw_ref, fw_tgt, &fleet)?;
    let mut accepted = rep.verdict == "ACCEPT";
    if accepted {
        if let Some(op) = out_jnp {
            let patched_tgt = crate::verify::load_dex_model(tgt_path, fw_tgt)?;
            let proof_tgt = crate::verify::load_dex_model(tgt_path, fw_tgt)?;
            let note = format!("migrated from {} onto {}", ref_jnp_path.display(), tgt_path.display());
            match crate::migrate::migrate_rules(
                &rep,
                &ref_rules,
                &ref_model,
                &ref_sum,
                &tgt_model,
                patched_tgt,
                proof_tgt,
                &tgt_sum,
                &note,
            ) {
                Ok((_rules, bytes, _st)) => {
                    write_atomic(op, &bytes)?;
                }
                Err(e) => {
                    accepted = false;
                    rep.verdict = "REJECT";
                    rep.stop_reason = Some(e.msg);
                }
            }
        }
    }
    let json = crate::verify::format_find_verify_json(&rep);
    if let Some(jp) = out_json {
        write_atomic(jp, json.as_bytes())?;
    }
    Ok((accepted, json))
}

/// peak resident set size of this process in kB (Linux), 0 when it cannot be read
pub fn rss_kb() -> u64 {
    if let Ok(s) = fs::read_to_string("/proc/self/status") {
        for l in s.lines() {
            if let Some(r) = l.strip_prefix("VmHWM:") {
                return r.trim().trim_end_matches("kB").trim().parse().unwrap_or(0);
            }
        }
    }
    0
}
