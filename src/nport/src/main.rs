//! nport: `nport deodex <app.odex> <framework_dir> <out.dex>`, `nport port <rules> <app.odex> <framework_dir> <out.dex>
//! <report.json>`, `nport info <file>`; on the build machine also `nport mkrules ...` (feature `host`).
//! Exit 0 = done, 10 = cannot do this one (leave the app stock), 1 = tool error.
//!
//! Every failure comes here as an `Err` and leaves through the exit code; nothing below panics on purpose. Messages are
//! written with `write!` and the result dropped, because `println!` panics when the stream is closed.
#![forbid(unsafe_code)]
#![deny(
    clippy::unwrap_used,
    clippy::expect_used,
    clippy::panic,
    clippy::indexing_slicing,
    clippy::arithmetic_side_effects,
    clippy::cast_possible_truncation,
    clippy::print_stdout,
    clippy::print_stderr
)]

use nport::run::{cmd_check_deps, cmd_check_sha256, cmd_deodex, cmd_info, cmd_port, rss_kb, Report};
use std::io::Write;
use std::path::Path;
use std::process::ExitCode;

fn say(line: &str) {
    let mut e = std::io::stderr().lock();
    let _ = e.write_all(line.as_bytes());
    let _ = e.write_all(b"\n");
}

fn say_out(line: &str) {
    let mut o = std::io::stdout().lock();
    let _ = o.write_all(line.as_bytes());
    let _ = o.write_all(b"\n");
}

fn usage() -> ExitCode {
    say("usage: nport deodex <app.odex> <framework_dir> <out.dex>\n       nport port <rules> <app.odex> <framework_dir> <out.dex> <report.json>\n       nport info <file>\n       nport check sha256 <file> | deps <odex>");
    #[cfg(feature = "host")]
    say("       nport mkrules <pack> <ref app.odex> <framework_dir> <porter.dex> <porter report.json> <touched classes.txt> <out.jnp> [min|sig|body]\n       nport dedup <rules_root>\n       nport stock-check <target> [--fw <dir>] [--ref <path> ...] [--group-stats <json>] [--hook-classes <txt>]\n       nport fn-compare <ref> <tgt> --class <L..;> --method <name> [--tgt-class <L..;>] [--tgt-method <name>] [--fw-ref <dir>] [--fw-tgt <dir>] [--hook-site <pc>] [--read-regs <r,r>] [--write-regs <r,r>]\n       nport check-spec <invariants.toml> <module-spec>\n       nport find-verify <invariants.toml> <ref.dex> <ref.jnp> <target.dex> [--fw-ref <dir>] [--fw-tgt <dir>] [--fleet <json>] [--out-json <file>] [--out-jnp <file>]");
    ExitCode::from(1)
}

#[cfg(feature = "host")]
fn parse_reg_list(s: &str) -> Option<Vec<u16>> {
    if s.is_empty() {
        return Some(Vec::new());
    }
    let mut out = Vec::new();
    for part in s.split(',') {
        let p = part.trim().trim_start_matches('v');
        out.push(p.parse::<u16>().ok()?);
    }
    Some(out)
}

#[cfg(feature = "host")]
fn mkrules(args: &[std::ffi::OsString]) -> Option<ExitCode> {
    use nport::mkrules::Level;
    let sub = args.get(1).and_then(|s| s.to_str());
    if sub == Some("stock-check") {
        let target = args.get(2)?;
        let mut fw: Option<std::path::PathBuf> = None;
        let mut refs: Vec<std::path::PathBuf> = Vec::new();
        let mut stats: Option<std::path::PathBuf> = None;
        let mut hooks: Option<std::path::PathBuf> = None;
        let mut i: usize = 3;
        while i < args.len() {
            let flag = args.get(i).and_then(|s| s.to_str())?;
            let val = args.get(i.saturating_add(1))?;
            match flag {
                "--fw" => fw = Some(std::path::PathBuf::from(val)),
                "--ref" => refs.push(std::path::PathBuf::from(val)),
                "--group-stats" => stats = Some(std::path::PathBuf::from(val)),
                "--hook-classes" => hooks = Some(std::path::PathBuf::from(val)),
                _ => return None,
            }
            i = i.saturating_add(2);
        }
        return Some(match nport::run::cmd_stock_check(Path::new(target), fw.as_deref(), &refs, stats.as_deref(), hooks.as_deref()) {
            Ok((ok, json)) => {
                say_out(&json);
                if ok { ExitCode::SUCCESS } else { ExitCode::from(10) }
            }
            Err(e) => {
                say(&format!("nport stock-check result={} reason={}", e.exit_code(), e.msg.replace('\n', " ")));
                ExitCode::from(e.exit_code())
            }
        });
    }
    if sub == Some("fn-compare") {
        let ref_p = args.get(2)?;
        let tgt_p = args.get(3)?;
        let mut fw_ref: Option<std::path::PathBuf> = None;
        let mut fw_tgt: Option<std::path::PathBuf> = None;
        let mut ref_class: Option<String> = None;
        let mut ref_method: Option<String> = None;
        let mut tgt_class: Option<String> = None;
        let mut tgt_method: Option<String> = None;
        let mut hook_site: Option<u32> = None;
        let mut read_regs: Vec<u16> = Vec::new();
        let mut write_regs: Vec<u16> = Vec::new();
        let mut i: usize = 4;
        while i < args.len() {
            let flag = args.get(i).and_then(|s| s.to_str())?;
            let val = args.get(i.saturating_add(1))?;
            let vs = val.to_str()?;
            match flag {
                "--fw-ref" => fw_ref = Some(std::path::PathBuf::from(val)),
                "--fw-tgt" => fw_tgt = Some(std::path::PathBuf::from(val)),
                "--class" => ref_class = Some(vs.to_string()),
                "--method" => ref_method = Some(vs.to_string()),
                "--tgt-class" => tgt_class = Some(vs.to_string()),
                "--tgt-method" => tgt_method = Some(vs.to_string()),
                "--hook-site" => hook_site = Some(vs.parse::<u32>().ok()?),
                "--read-regs" => read_regs = parse_reg_list(vs)?,
                "--write-regs" => write_regs = parse_reg_list(vs)?,
                _ => return None,
            }
            i = i.saturating_add(2);
        }
        let rc = ref_class?;
        let rm = ref_method?;
        return Some(match nport::run::cmd_fn_compare(
            Path::new(ref_p),
            Path::new(tgt_p),
            fw_ref.as_deref(),
            fw_tgt.as_deref(),
            &rc,
            &rm,
            tgt_class.as_deref(),
            tgt_method.as_deref(),
            hook_site,
            &read_regs,
            &write_regs,
        ) {
            Ok((same, json)) => {
                say_out(&json);
                if same { ExitCode::SUCCESS } else { ExitCode::from(10) }
            }
            Err(e) => {
                say(&format!("nport fn-compare result={} reason={}", e.exit_code(), e.msg.replace('\n', " ")));
                ExitCode::from(e.exit_code())
            }
        });
    }
    if sub == Some("check-spec") && args.len() == 4 {
        let inv = args.get(2)?;
        let mspec = args.get(3)?;
        return Some(match nport::run::cmd_check_spec(Path::new(inv), Path::new(mspec)) {
            Ok(line) => {
                say_out(&line);
                ExitCode::SUCCESS
            }
            Err(e) => {
                say(&format!("nport check-spec result={} reason={}", e.exit_code(), e.msg.replace('\n', " ")));
                ExitCode::from(e.exit_code())
            }
        });
    }
    if sub == Some("find-verify") {
        let spec_p = args.get(2)?;
        let ref_p = args.get(3)?;
        let jnp_p = args.get(4)?;
        let tgt_p = args.get(5)?;
        let mut fw_ref: Option<std::path::PathBuf> = None;
        let mut fw_tgt: Option<std::path::PathBuf> = None;
        let mut fleet: Option<std::path::PathBuf> = None;
        let mut out_json: Option<std::path::PathBuf> = None;
        let mut out_jnp: Option<std::path::PathBuf> = None;
        let mut i: usize = 6;
        while i < args.len() {
            let flag = args.get(i).and_then(|s| s.to_str())?;
            let val = args.get(i.saturating_add(1))?;
            match flag {
                "--fw-ref" => fw_ref = Some(std::path::PathBuf::from(val)),
                "--fw-tgt" => fw_tgt = Some(std::path::PathBuf::from(val)),
                "--fleet" | "--group-stats" => fleet = Some(std::path::PathBuf::from(val)),
                "--out-json" => out_json = Some(std::path::PathBuf::from(val)),
                "--out-jnp" => out_jnp = Some(std::path::PathBuf::from(val)),
                _ => return None,
            }
            i = i.saturating_add(2);
        }
        return Some(match nport::run::cmd_find_verify(
            Path::new(spec_p),
            Path::new(ref_p),
            Path::new(jnp_p),
            Path::new(tgt_p),
            fw_ref.as_deref(),
            fw_tgt.as_deref(),
            fleet.as_deref(),
            out_json.as_deref(),
            out_jnp.as_deref(),
        ) {
            Ok((accepted, json)) => {
                say_out(&json);
                if accepted { ExitCode::SUCCESS } else { ExitCode::from(10) }
            }
            Err(e) => {
                say(&format!("nport find-verify result={} reason={}", e.exit_code(), e.msg.replace('\n', " ")));
                ExitCode::from(e.exit_code())
            }
        });
    }
    if sub == Some("dedup") && args.len() == 3 {
        let root = args.get(2)?;
        return Some(match nport::run::cmd_dedup(Path::new(root)) {
            Ok(line) => {
                say_out(&line);
                ExitCode::SUCCESS
            }
            Err(e) => {
                say(&format!("nport dedup result={} reason={}", e.exit_code(), e.msg.replace('\n', " ")));
                ExitCode::from(e.exit_code())
            }
        });
    }
    if args.get(1).and_then(|s| s.to_str()) != Some("mkrules") || !(args.len() == 9 || args.len() == 10) {
        return None;
    }
    let level = match args.get(9).and_then(|s| s.to_str()) {
        None | Some("body") => Level::Body,
        Some("sig") => Level::Sig,
        Some("min") => Level::Min,
        Some(_) => return None,
    };
    let (pack, app, fw, dex, rep, touched, out) = (args.get(2)?.to_str()?, args.get(3)?, args.get(4)?, args.get(5)?, args.get(6)?, args.get(7)?, args.get(8)?);
    Some(match nport::run::cmd_mkrules(pack, Path::new(app), Path::new(fw), Path::new(dex), Path::new(rep), Path::new(touched), Path::new(out), level) {
        Ok(line) => {
            say(&line);
            ExitCode::SUCCESS
        }
        Err(e) => {
            say(&format!("nport rules pack={} result={} reason={}", pack, e.exit_code(), e.msg.replace('\n', " ")));
            ExitCode::from(e.exit_code())
        }
    })
}

#[cfg(not(feature = "host"))]
fn mkrules(_: &[std::ffi::OsString]) -> Option<ExitCode> {
    None
}

fn port(rules: &Path, app: &Path, fw: &Path, out: &Path, report: &Path) -> ExitCode {
    let mut rep = Report::default();
    match cmd_port(rules, app, fw, out, report, &mut rep) {
        Ok(st) => {
            say(&format!(
                "nport app={} rules={} dex={} parse_ms={} hier_ms={} deodex_ms={} port_ms={} write_ms={} rss_kb={} restored={} pins={} merged={} added={} new_classes={}",
                rep.app,
                rep.rules_file,
                rep.dex,
                rep.parse_ms,
                rep.hier_ms,
                rep.deodex_ms,
                rep.port_ms,
                rep.write_ms,
                rss_kb(),
                rep.stats.restored,
                st.pins,
                st.merged,
                st.added_fields.saturating_add(st.added_methods),
                st.new_classes
            ));
            ExitCode::SUCCESS
        }
        Err(e) => {
            let code = e.exit_code();
            say(&format!("nport app={} result={} rss_kb={} reason={}", rep.app, code, rss_kb(), e.msg.replace('\n', " ")));
            ExitCode::from(code)
        }
    }
}

fn main() -> ExitCode {
    // arguments as the OS gives them: a path need not be UTF-8
    let args: Vec<std::ffi::OsString> = std::env::args_os().collect();
    let cmd = args.get(1).and_then(|s| s.to_str());
    if let Some(code) = mkrules(&args) {
        return code;
    }
    if let (Some("check"), Some(verb), Some(path), 4) = (cmd, args.get(2).and_then(|s| s.to_str()), args.get(3), args.len()) {
        let res = match verb {
            "sha256" => cmd_check_sha256(Path::new(path)),
            "deps" => cmd_check_deps(Path::new(path)),
            _ => return usage(),
        };
        return match res {
            Ok(line) => {
                say_out(&line);
                ExitCode::SUCCESS
            }
            Err(e) => {
                say(&format!("nport-check: FAIL {}", e.msg.replace('\n', " ")));
                ExitCode::from(e.exit_code())
            }
        };
    }
    if let (Some("port"), Some(rules), Some(app), Some(fw), Some(out), Some(report), 7) = (cmd, args.get(2), args.get(3), args.get(4), args.get(5), args.get(6), args.len()) {
        return port(Path::new(rules), Path::new(app), Path::new(fw), Path::new(out), Path::new(report));
    }
    match (cmd, args.get(2), args.get(3), args.get(4), args.len()) {
        (Some("deodex"), Some(app), Some(fw), Some(out), 5) => {
            let mut rep = Report::default();
            match cmd_deodex(Path::new(app), Path::new(fw), Path::new(out), &mut rep) {
                Ok(()) => {
                    let names = if std::env::var_os("NPORT_VERBOSE").is_some() && !rep.vt_unsettled_names.is_empty() {
                        format!(" vt_unsettled_classes={}", rep.vt_unsettled_names.join(","))
                    } else {
                        String::new()
                    };
                    say(&format!(
                        "nport app={} dex={} parse_ms={} hier_ms={} deodex_ms={} write_ms={} rss_kb={} restored={} throws={} vt_unsettled={}{}",
                        rep.app,
                        rep.dex,
                        rep.parse_ms,
                        rep.hier_ms,
                        rep.deodex_ms,
                        rep.write_ms,
                        rss_kb(),
                        rep.stats.restored,
                        rep.stats.throws,
                        rep.vt_unsettled,
                        names
                    ));
                    ExitCode::SUCCESS
                }
                Err(e) => {
                    let code = e.exit_code();
                    say(&format!("nport app={} result={} rss_kb={} reason={}", rep.app, code, rss_kb(), e.msg.replace('\n', " ")));
                    ExitCode::from(code)
                }
            }
        }
        (Some("info"), Some(file), None, None, 3) => match cmd_info(Path::new(file)) {
            Ok(s) => {
                let mut o = std::io::stdout().lock();
                let _ = o.write_all(s.as_bytes());
                match o.flush() {
                    Ok(()) => ExitCode::SUCCESS,
                    Err(_) => ExitCode::from(1),
                }
            }
            Err(e) => {
                say(&format!("nport: {}", e.msg));
                ExitCode::from(e.exit_code())
            }
        },
        _ => usage(),
    }
}
